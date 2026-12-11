package com.simpleshop.common.auth;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.id.Ids;

/**
 * 接入密钥存储。
 *
 * <p>密钥是发给平台的长期凭据，不复用会话：会话有滑动过期，密钥要能一直用；
 * 会话一人一条，密钥要能多把并存以便轮换。两者唯一的共同点是「库里只存摘要」。
 *
 * <p>校验按 {@code key_hash} 唯一索引直接命中，不做前缀扫描再逐条比对——
 * 摘要是随机的，等值查询本身就是一次索引查找，也不需要额外防时序攻击。
 *
 * <p>{@code last_used_at} 按 {@code touch-interval} 节流：它是「能不能安全停用旧密钥」
 * 的判断依据，不需要精确到每次请求。
 */
@Component
public class AgentKeyStore {

    private static final Logger log = LoggerFactory.getLogger(AgentKeyStore.class);

    /** 接入密钥的前缀，用于与会话令牌区分（会话是 ss_）。 */
    public static final String KEY_PREFIX = "sk_live_";

    private static final int PREFIX_LENGTH = 12;
    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String DEFAULT_SCOPES = "agent";

    private static final String SQL_FIND_BY_HASH = """
            select id, name, scopes, status, last_used_at, expires_at
            from simpleshop_agent_api_key
            where key_hash = ?
            """;

    private static final String SQL_TOUCH = """
            update simpleshop_agent_api_key
            set last_used_at = ?
            where id = ?
            """;

    /** 已存在同一把密钥时什么也不做：重复启动不能把已停用的密钥又救活。 */
    private static final String SQL_INSERT_IGNORE = """
            insert ignore into simpleshop_agent_api_key
                (id, name, key_prefix, key_hash, scopes, status, create_at)
            values (?, ?, ?, ?, ?, 'ACTIVE', ?)
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Duration touchInterval;

    @Autowired
    public AgentKeyStore(JdbcTemplate jdbc, AppProperties properties) {
        this(jdbc, properties, Clock.systemUTC());
    }

    /** 供测试固定时钟；生产只走 UTC 时钟。 */
    AgentKeyStore(JdbcTemplate jdbc, AppProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.touchInterval = properties.getAgent().getTouchInterval();
    }

    /**
     * 校验一把密钥。
     *
     * @param rawKey 请求头中取出的原始密钥
     * @return 通过时为密钥主体；不存在、已停用或已过期时为空
     */
    public Optional<AgentPrincipal> resolve(String rawKey) {
        if (rawKey == null || rawKey.isBlank() || !rawKey.startsWith(KEY_PREFIX)) {
            return Optional.empty();
        }
        List<StoredKey> rows = jdbc.query(
                SQL_FIND_BY_HASH, AgentKeyStore::mapRow, TokenHash.hex(rawKey));
        if (rows.isEmpty()) {
            return Optional.empty();
        }

        StoredKey key = rows.get(0);
        Instant now = now();
        if (!STATUS_ACTIVE.equals(key.status())
                || (key.expiresAt() != null && !now.isBefore(key.expiresAt()))) {
            return Optional.empty();
        }

        if (key.lastUsedAt() == null
                || Duration.between(key.lastUsedAt(), now).compareTo(touchInterval) >= 0) {
            jdbc.update(SQL_TOUCH, toDb(now), key.id());
        }
        return Optional.of(new AgentPrincipal(key.id(), key.name(), key.scopes()));
    }

    /**
     * 启动引导：把环境变量里的密钥写进库，已存在则跳过。
     *
     * <p>存在即跳过是刻意的：同一把密钥重复启动不该产生第二行，更不该把已停用的密钥改回 ACTIVE。
     * 轮换时由使用者显式停用旧行（{@code update ... set status='REVOKED'}），不做自动推测。
     *
     * @return 本次是否新插入
     */
    public boolean ensureBootstrapKey(String rawKey, String name) {
        if (rawKey == null || !rawKey.startsWith(KEY_PREFIX) || rawKey.length() <= KEY_PREFIX.length()) {
            // 前缀是整串密钥的一部分，后端不会自动补。少了它这里静默跳过，随后所有请求只会
            // 拿到 401——从调用方视角看是「密钥不对」，很难想到是配置只填了随机段。
            log.warn("agent api key bootstrap skipped: key must include the full {} prefix "
                    + "(got {} chars)", KEY_PREFIX, rawKey == null ? 0 : rawKey.length());
            return false;
        }
        int inserted = jdbc.update(SQL_INSERT_IGNORE,
                Ids.next("AK"),
                name,
                rawKey.substring(0, Math.min(PREFIX_LENGTH, rawKey.length())),
                TokenHash.hex(rawKey),
                DEFAULT_SCOPES,
                toDb(now()));
        return inserted > 0;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    private static LocalDateTime toDb(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static AgentKeyStore.StoredKey mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new StoredKey(
                rs.getString("id"),
                rs.getString("name"),
                parseScopes(rs.getString("scopes")),
                rs.getString("status"),
                toInstant(rs, "last_used_at"),
                toInstant(rs, "expires_at"));
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static Set<String> parseScopes(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> scopes = new LinkedHashSet<>();
        Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).forEach(scopes::add);
        return scopes;
    }

    private record StoredKey(
            String id,
            String name,
            Set<String> scopes,
            String status,
            Instant lastUsedAt,
            Instant expiresAt) {
    }
}
