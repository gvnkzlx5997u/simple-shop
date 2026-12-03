package com.simpleshop.common.auth;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.simpleshop.common.api.ClientIp;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.id.Ids;

/**
 * 会话存储，落库。
 *
 * <p>令牌是不带业务含义的随机串，库里只存它的 SHA-256：能读库或读堆都拿不到可用凭据。
 * 校验一次查一行，撤销是一条 UPDATE，因此会话能跨重启、能精确踢人、能回答「谁在用」。
 *
 * <p>过期由两道时间共同决定：{@code expires_at} 每次访问向后顺延（滑动），
 * {@code absolute_expires_at} 到点必失效（绝对）。只有滑动过期时，持续访问的令牌永远不会
 * 过期，泄漏即等于永久后门；绝对过期是这条路径的硬上限。
 *
 * <p>续期写库按 {@code touch-interval} 节流：绝大多数请求只读一次，不产生写入。
 * 会话行不物理删除（撤销要留痕），由定时任务清理过期与已撤销记录。
 *
 * <p>本类不用 JPA：会话是鉴权基础设施而不是业务实体，调用点在控制器之前的拦截器里，
 * 没有外层事务；用 JDBC 直写可以避免把 Hibernate 的刷写与只读事务语义带进请求入口。
 */
@Component
public class SessionStore {

    private static final Logger log = LoggerFactory.getLogger(SessionStore.class);

    private static final long PURGE_INTERVAL_MS = 60_000L;
    private static final int TOKEN_BYTES = 32;
    private static final String TOKEN_PREFIX = "ss_";
    private static final int MAX_IP_LENGTH = 45;
    private static final int MAX_USER_AGENT_LENGTH = 200;

    /** 撤销记录保留 7 天：够回答「这个令牌为什么失效」，又不会让表无限增长。 */
    private static final Duration REVOKED_RETENTION = Duration.ofDays(7);

    private static final String SQL_INSERT = """
            insert into simpleshop_session
                (id, token_hash, principal_type, principal_id, display_name, client_ip, user_agent,
                 create_at, last_seen_at, expires_at, absolute_expires_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SQL_FIND_BY_TOKEN_HASH = """
            select id, principal_type, principal_id, display_name, last_seen_at,
                   expires_at, absolute_expires_at, revoked_at
            from simpleshop_session
            where token_hash = ?
            """;

    /** 续期只改两列；已撤销的行不再续期，避免「被踢下线后又被一次访问救活」。 */
    private static final String SQL_TOUCH = """
            update simpleshop_session
            set last_seen_at = ?, expires_at = ?
            where id = ? and revoked_at is null
            """;

    private static final String SQL_REVOKE_BY_TOKEN_HASH = """
            update simpleshop_session
            set revoked_at = ?
            where token_hash = ? and revoked_at is null
            """;

    private static final String SQL_REVOKE_BY_PRINCIPAL = """
            update simpleshop_session
            set revoked_at = ?
            where principal_type = ? and principal_id = ? and revoked_at is null
            """;

    private static final String SQL_REVOKE_BY_TYPE = """
            update simpleshop_session
            set revoked_at = ?
            where principal_type = ? and revoked_at is null
            """;

    /** 有效 = 未撤销，且两道过期时间都还没到。 */
    private static final String SQL_COUNT_ACTIVE = """
            select count(*) from simpleshop_session
            where revoked_at is null and expires_at > ? and absolute_expires_at > ?
            """;

    private static final String SQL_COUNT_ACTIVE_BY_TYPE = """
            select count(*) from simpleshop_session
            where principal_type = ? and revoked_at is null
              and expires_at > ? and absolute_expires_at > ?
            """;

    private static final String SQL_PURGE = """
            delete from simpleshop_session
            where absolute_expires_at < ? or (revoked_at is not null and revoked_at < ?)
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Duration timeout;
    private final Duration absoluteTimeout;
    private final Duration touchInterval;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public SessionStore(JdbcTemplate jdbc, AppProperties properties) {
        this(jdbc, properties, Clock.systemUTC());
    }

    /** 供测试固定时钟；生产只走 UTC 时钟。 */
    SessionStore(JdbcTemplate jdbc, AppProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
        AppProperties.Session session = properties.getSession();
        this.timeout = session.getTimeout();
        this.absoluteTimeout = session.getAbsoluteTimeout();
        this.touchInterval = session.getTouchInterval();
    }

    /**
     * 已签发的会话。
     *
     * @param token        明文令牌，只在签发时返回一次，不落库
     * @param principal    已认证主体
     * @param lastAccessAt 本次签发/访问时间
     * @param expireAt     滑动过期时间，不会晚于绝对过期时间
     */
    public record Session(String token, AuthPrincipal principal, Instant lastAccessAt, Instant expireAt) {
    }

    public Session create(AuthPrincipal principal) {
        Objects.requireNonNull(principal, "principal");
        String token = newToken();
        Instant now = now();
        Instant absolute = now.plus(absoluteTimeout);
        Instant expires = capped(now.plus(timeout), absolute);
        RequestMeta meta = currentRequestMeta();

        jdbc.update(SQL_INSERT,
                Ids.next("S"),
                TokenHash.hex(token),
                principal.role().name(),
                principal.subjectId(),
                principal.username(),
                meta.clientIp(),
                meta.userAgent(),
                toDb(now),
                toDb(now),
                toDb(expires),
                toDb(absolute));

        log.debug("session created: role={} subjectId={}", principal.role(), principal.subjectId());
        return new Session(token, principal, now, expires);
    }

    /**
     * 校验令牌并滑动续期，不限角色。
     *
     * <p>过滤器走这个重载：请求该给哪个角色，由 Spring Security 的路径规则判定，
     * 存储层只回答「这个令牌属于谁、还有效吗」。
     *
     * @param token 请求头中解析出的令牌
     * @return 已认证主体；无效、过期或已撤销时为空
     */
    public Optional<AuthPrincipal> validate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        List<StoredSession> rows = jdbc.query(
                SQL_FIND_BY_TOKEN_HASH, SessionStore::mapRow, TokenHash.hex(token));
        if (rows.isEmpty()) {
            return Optional.empty();
        }

        StoredSession row = rows.get(0);
        Instant now = now();
        if (row.revokedAt() != null
                || !now.isBefore(capped(row.expiresAt(), row.absoluteExpiresAt()))) {
            return Optional.empty();
        }

        // 节流：距上次写入不足 touch-interval 时只读不写，避免每个请求一次 UPDATE。
        if (Duration.between(row.lastSeenAt(), now).compareTo(touchInterval) >= 0) {
            Instant renewed = capped(now.plus(timeout), row.absoluteExpiresAt());
            jdbc.update(SQL_TOUCH, toDb(now), toDb(renewed), row.id());
        }
        return Optional.of(new AuthPrincipal(row.role(), row.principalId(), row.displayName()));
    }

    /**
     * 校验令牌并要求角色匹配。
     *
     * @param expectedRole 期望的角色；为空或不匹配时返回空
     */
    public Optional<AuthPrincipal> validate(String token, AuthRole expectedRole) {
        if (expectedRole == null) {
            return Optional.empty();
        }
        return validate(token).filter(principal -> principal.role() == expectedRole);
    }

    /** 退出登录，幂等：令牌不存在或已撤销都按成功处理。 */
    public void remove(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        jdbc.update(SQL_REVOKE_BY_TOKEN_HASH, toDb(now()), TokenHash.hex(token));
    }

    /** 使某个账号的全部会话失效，用于改密。返回本次新撤销的条数。 */
    public int removeAllFor(AuthRole role, String subjectId) {
        if (role == null || subjectId == null || subjectId.isBlank()) {
            return 0;
        }
        int revoked = jdbc.update(SQL_REVOKE_BY_PRINCIPAL, toDb(now()), role.name(), subjectId);
        log.info("sessions revoked for {}:{}: {}", role, subjectId, revoked);
        return revoked;
    }

    /** 使某角色的全部会话失效。 */
    public int removeAllFor(AuthRole role) {
        if (role == null) {
            return 0;
        }
        int revoked = jdbc.update(SQL_REVOKE_BY_TYPE, toDb(now()), role.name());
        log.info("sessions revoked for role {}: {}", role, revoked);
        return revoked;
    }

    public int activeCount() {
        LocalDateTime now = toDb(now());
        Integer count = jdbc.queryForObject(SQL_COUNT_ACTIVE, Integer.class, now, now);
        return count == null ? 0 : count;
    }

    public int activeCount(AuthRole role) {
        if (role == null) {
            return 0;
        }
        LocalDateTime now = toDb(now());
        Integer count = jdbc.queryForObject(
                SQL_COUNT_ACTIVE_BY_TYPE, Integer.class, role.name(), now, now);
        return count == null ? 0 : count;
    }

    @Scheduled(fixedDelay = PURGE_INTERVAL_MS)
    public int purgeExpired() {
        Instant now = now();
        int purged = jdbc.update(SQL_PURGE, toDb(now), toDb(now.minus(REVOKED_RETENTION)));
        if (purged > 0) {
            log.debug("purged {} expired session(s)", purged);
        }
        return purged;
    }

    /** 当前时刻截到秒：库列是秒精度，不截会让「刚签发就过期」这类边界随毫秒抖动。 */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    private static Instant capped(Instant candidate, Instant ceiling) {
        return candidate.isAfter(ceiling) ? ceiling : candidate;
    }

    private static LocalDateTime toDb(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant fromDb(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static StoredSession mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new StoredSession(
                rs.getString("id"),
                AuthRole.valueOf(rs.getString("principal_type")),
                rs.getString("principal_id"),
                rs.getString("display_name"),
                fromDb(rs, "last_seen_at"),
                fromDb(rs, "expires_at"),
                fromDb(rs, "absolute_expires_at"),
                fromDb(rs, "revoked_at"));
    }

    private record StoredSession(
            String id,
            AuthRole role,
            String principalId,
            String displayName,
            Instant lastSeenAt,
            Instant expiresAt,
            Instant absoluteExpiresAt,
            Instant revokedAt) {
    }

    /** 签发时的请求线索。脱离请求上下文（定时任务、单测）时留空，不影响会话本身。 */
    private record RequestMeta(String clientIp, String userAgent) {
    }

    private static RequestMeta currentRequestMeta() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                HttpServletRequest request = attributes.getRequest();
                return new RequestMeta(
                        truncate(ClientIp.of(request), MAX_IP_LENGTH),
                        truncate(request.getHeader("User-Agent"), MAX_USER_AGENT_LENGTH));
            }
        } catch (RuntimeException ignored) {
            // 取不到线索不该让登录失败
        }
        return new RequestMeta(null, null);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
