package com.simpleshop.account.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.simpleshop.account.support.PhoneCodePurpose;
import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.auth.TokenHash;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.time.DatabaseTimeProvider;

/**
 * 手机验证码：发送（生成并落库）与一次性消费。
 *
 * <p>验证码只存 SHA-256 摘要，短时有效、限尝试次数、同用途重发有间隔；读改都在独立
 * 事务里完成，失败尝试次数不会因为业务层抛异常而回滚。库是单副本也能跨重启的凭证来源。
 *
 * <p>短信通道当前是“打印到后端终端日志”：由管理员查看后人工发送，接口响应不返回明文。
 * 部署机日志本身受主机权限保护；接入真实短信网关时替换发送动作即可。
 */
@Service
public class PhoneVerificationService {

    private static final Logger log = LoggerFactory.getLogger(PhoneVerificationService.class);

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int CODE_BOUND = 1_000_000;

    private static final String SQL_LATEST_ACTIVE_FOR_UPDATE = """
            select id, code_hash, expires_at, attempt_count, create_at
              from simpleshop_phone_verification_code
             where phone = ? and purpose = ? and consumed_at is null
             order by create_at desc, id desc
             limit 1 for update
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate newTransaction;
    private final Duration ttl;
    private final Duration resendInterval;
    private final int maxAttempts;
    private final String fixedCode;

    public PhoneVerificationService(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactions,
            AppProperties properties) {
        this.jdbc = jdbc;
        AppProperties.VerificationCode config = properties.getVerificationCode();
        this.ttl = config.getTtl();
        this.resendInterval = config.getResendInterval();
        this.maxAttempts = config.getMaxAttempts();
        String configuredCode = config.getFixedCode() == null ? "" : config.getFixedCode().trim();
        if (!configuredCode.isEmpty() && !configuredCode.matches("\\d{6}")) {
            throw new IllegalArgumentException("simple-shop.verification-code.fixed-code must be 6 digits");
        }
        this.fixedCode = configuredCode;
        this.newTransaction = new TransactionTemplate(transactions);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 一次发送的结果：明文只用于当前响应/模拟短信，不落库。 */
    public record IssuedCode(String code, LocalDateTime expiresAt, int resendAfterSeconds) {
    }

    /** 生成并作废旧验证码；同一手机号+用途在重发间隔内再次请求会被拒绝。 */
    public IssuedCode issue(String phone, PhoneCodePurpose purpose) {
        IssuedCode issued = newTransaction.execute(status -> issueInTransaction(phone, purpose));
        return Objects.requireNonNull(issued, "verification code transaction returned no result");
    }

    /** 校验并消费最近一条未消费验证码；失败统一报“验证码无效或已过期”。 */
    public void consume(String phone, PhoneCodePurpose purpose, String rawCode) {
        String code = rawCode == null ? "" : rawCode.trim();
        Boolean matched = newTransaction.execute(status -> consumeInTransaction(phone, purpose, code));
        if (!Boolean.TRUE.equals(matched)) {
            throw new BusinessException(ErrorCode.VERIFICATION_CODE_INVALID);
        }
    }

    private IssuedCode issueInTransaction(String phone, PhoneCodePurpose purpose) {
        LocalDateTime now = now();
        List<StoredCode> active = jdbc.query(
                SQL_LATEST_ACTIVE_FOR_UPDATE, PhoneVerificationService::mapRow,
                phone, purpose.name());
        if (!active.isEmpty() && now.isBefore(active.get(0).createAt().plus(resendInterval))) {
            throw new BusinessException(ErrorCode.VERIFICATION_CODE_TOO_FREQUENT);
        }
        // 新码发出即作废旧码，避免同时存在多个可用验证码。
        jdbc.update("""
                update simpleshop_phone_verification_code
                   set consumed_at = ?
                 where phone = ? and purpose = ? and consumed_at is null
                """, now, phone, purpose.name());

        String code = fixedCode.isEmpty() ? String.format("%06d", RANDOM.nextInt(CODE_BOUND)) : fixedCode;
        LocalDateTime expiresAt = now.plus(ttl);
        jdbc.update("""
                insert into simpleshop_phone_verification_code
                    (id, phone, purpose, code_hash, expires_at, consumed_at, attempt_count, create_at)
                values (?, ?, ?, ?, ?, null, 0, ?)
                """, Ids.next("VC"), phone, purpose.name(), codeHash(phone, purpose, code),
                expiresAt, now);
        log.info("手机验证码：phone={} purpose={} code={} expires_at={}（请人工发送）",
                phone, purpose, code, expiresAt);
        return new IssuedCode(code, expiresAt, (int) Math.max(0, resendInterval.toSeconds()));
    }

    private boolean consumeInTransaction(String phone, PhoneCodePurpose purpose, String code) {
        LocalDateTime now = now();
        List<StoredCode> active = jdbc.query(
                SQL_LATEST_ACTIVE_FOR_UPDATE, PhoneVerificationService::mapRow,
                phone, purpose.name());
        if (active.isEmpty()) {
            return false;
        }
        StoredCode stored = active.get(0);
        if (!now.isBefore(stored.expiresAt())) {
            jdbc.update("""
                    update simpleshop_phone_verification_code
                       set consumed_at = ?
                     where id = ? and consumed_at is null
                    """, now, stored.id());
            return false;
        }

        int attempts = stored.attemptCount() + 1;
        boolean matched = MessageDigest.isEqual(
                codeHash(phone, purpose, code).getBytes(StandardCharsets.UTF_8),
                stored.codeHash().getBytes(StandardCharsets.UTF_8));
        if (!matched) {
            if (attempts >= maxAttempts) {
                jdbc.update("""
                        update simpleshop_phone_verification_code
                           set attempt_count = ?, consumed_at = ?
                         where id = ?
                        """, attempts, now, stored.id());
            } else {
                jdbc.update("""
                        update simpleshop_phone_verification_code
                           set attempt_count = ?
                         where id = ?
                        """, attempts, stored.id());
            }
            return false;
        }
        if (attempts > maxAttempts) {
            jdbc.update("""
                    update simpleshop_phone_verification_code
                       set attempt_count = ?, consumed_at = ?
                     where id = ?
                    """, attempts, now, stored.id());
            return false;
        }
        jdbc.update("""
                update simpleshop_phone_verification_code
                   set attempt_count = ?, consumed_at = ?
                 where id = ?
                """, attempts, now, stored.id());
        return true;
    }

    private static String codeHash(String phone, PhoneCodePurpose purpose, String code) {
        return TokenHash.hex(phone + "|" + purpose.name() + "|" + code);
    }

    private static LocalDateTime now() {
        return DatabaseTimeProvider.utcNow().truncatedTo(ChronoUnit.SECONDS);
    }

    private static StoredCode mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new StoredCode(
                rs.getString("id"),
                rs.getString("code_hash"),
                rs.getObject("expires_at", LocalDateTime.class),
                rs.getInt("attempt_count"),
                rs.getObject("create_at", LocalDateTime.class));
    }

    private record StoredCode(
            String id,
            String codeHash,
            LocalDateTime expiresAt,
            int attemptCount,
            LocalDateTime createAt) {
    }
}
