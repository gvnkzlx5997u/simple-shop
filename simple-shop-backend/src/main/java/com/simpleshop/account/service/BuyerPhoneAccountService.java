package com.simpleshop.account.service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.account.repository.BuyerAccountRepository;
import com.simpleshop.account.support.AccountRules;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.time.DatabaseTimeProvider;

/**
 * 按手机号定位或隐式创建买家账号。
 *
 * <p>手机号是唯一身份锚：注册、验证码登录与智能体结算都从这里走同一套规则。
 * 未注册时用户名默认用手机号；用户名字符串已被别人占用时只为新账号追加随机后缀，
 * 不复用也不修改原账号。初始密码是随机生成、不会返回给任何调用方的占位口令，
 * 这类账号只能先用手机验证码登录，再通过验证码设置新密码。
 */
@Service
public class BuyerPhoneAccountService {

    private static final int MAX_USERNAME_ATTEMPTS = 5;

    private final BuyerAccountRepository buyers;
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public BuyerPhoneAccountService(BuyerAccountRepository buyers, JdbcTemplate jdbc) {
        this.buyers = buyers;
        this.jdbc = jdbc;
    }

    public record Resolved(BuyerAccount account, boolean created) {
    }

    /**
     * 定位已有账号，否则在同一事务里创建。
     *
     * <p>并发首登/并发下单时不能靠“先查再插”：两个事务都可能查不到再同时插入。
     * {@code insert ignore} 让数据库唯一键裁决，只有一个事务插入成功；被忽略的事务再用
     * 当前读拿到已提交的赢家。手机号冲突时绝不再试用户名后缀，只有用户名冲突才换名重试。
     */
    @Transactional
    public Resolved resolveOrCreate(String rawPhone) {
        String phone = AccountRules.phone(rawPhone);
        BuyerAccount existing = buyers.findByPhone(phone).orElse(null);
        if (existing != null) {
            return new Resolved(existing, false);
        }

        String username = phone;
        for (int attempt = 0; attempt < MAX_USERNAME_ATTEMPTS; attempt++) {
            if (buyers.existsByUsername(username)) {
                username = suffixedUsername(phone);
                continue;
            }
            int inserted = jdbc.update("""
                    insert ignore into simpleshop_buyer_account
                        (id, username, password, phone, create_at)
                    values (?, ?, ?, ?, ?)
                    """, Ids.next("BA"), username, PasswordHasher.hash(randomPassword()),
                    phone, DatabaseTimeProvider.utcNow());
            if (inserted == 1) {
                BuyerAccount account = buyers.findByPhone(phone)
                        .orElseThrow(() -> new IllegalStateException(
                                "created buyer account is not visible: " + phone));
                return new Resolved(account, true);
            }
            // 插入被忽略：要么并发事务抢先建了同一手机号，要么用户名撞了。
            BuyerAccount raced = buyers.findByPhoneForUpdate(phone).orElse(null);
            if (raced != null) {
                return new Resolved(raced, false);
            }
            username = suffixedUsername(phone);
        }
        throw new IllegalStateException("cannot allocate username for phone " + phone);
    }

    private String randomPassword() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 优先用手机号当用户名；已被占用时追加随机后缀。手机号≤20、后缀 9 位，总长≤50。 */
    private static String suffixedUsername(String phone) {
        return phone + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
