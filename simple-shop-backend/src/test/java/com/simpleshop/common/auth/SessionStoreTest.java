package com.simpleshop.common.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.common.config.AppProperties;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 会话落库后的行为。用固定时钟推进时间，靠库里的行列判断过期，不靠 sleep。
 */
class SessionStoreTest extends DataLayerTestBase {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final Duration TIMEOUT = Duration.ofMinutes(30);
    private static final Duration ABSOLUTE = Duration.ofHours(12);
    private static final Duration TOUCH = Duration.ofSeconds(60);

    @Test
    @DisplayName("签发后可用对应角色校验；库里只留摘要，查不到明文令牌")
    void createsThenValidatesAndStoresOnlyHash() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        SessionStore store = store(BASE, TIMEOUT, ABSOLUTE, TOUCH);

        SessionStore.Session session = store.create(seller);

        assertThat(session.token()).startsWith("ss_");
        assertThat(store.validate(session.token(), AuthRole.SELLER)).contains(seller);
        assertThat(store.activeCount()).isEqualTo(1);
        assertThat(store.activeCount(AuthRole.SELLER)).isEqualTo(1);

        String storedHash = jdbcTemplate.queryForObject(
                "select token_hash from simpleshop_session where principal_id = ?",
                String.class, seller.subjectId());
        assertThat(storedHash).matches("[0-9a-f]{64}");

        Integer plaintextRows = jdbcTemplate.queryForObject(
                "select count(*) from simpleshop_session where token_hash = ?",
                Integer.class, session.token());
        assertThat(plaintextRows).isZero();
    }

    @Test
    @DisplayName("会话在实例之间共享：重启后旧令牌仍然有效")
    void sessionSurvivesRestart() {
        AuthPrincipal buyer = principal(AuthRole.BUYER);
        SessionStore.Session session = store(BASE, TIMEOUT, ABSOLUTE, TOUCH).create(buyer);

        // 新实例等价于新进程：内存里没有任何状态，只能靠库里的行
        SessionStore afterRestart = store(BASE, TIMEOUT, ABSOLUTE, TOUCH);

        assertThat(afterRestart.validate(session.token(), AuthRole.BUYER)).contains(buyer);
    }

    @Test
    @DisplayName("买家令牌不能用于卖家接口，反之亦然")
    void rejectsWrongRole() {
        SessionStore store = store(BASE, TIMEOUT, ABSOLUTE, TOUCH);
        SessionStore.Session buyerSession = store.create(principal(AuthRole.BUYER));

        assertThat(store.validate(buyerSession.token(), AuthRole.SELLER)).isEmpty();
        assertThat(store.validate(buyerSession.token(), AuthRole.BUYER)).isPresent();
    }

    @Test
    @DisplayName("退出后令牌立即失效，重复退出不报错")
    void removeInvalidatesToken() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        SessionStore store = store(BASE, TIMEOUT, ABSOLUTE, TOUCH);
        String token = store.create(seller).token();

        store.remove(token);
        assertThat(store.validate(token, AuthRole.SELLER)).isEmpty();
        assertThat(store.activeCount()).isZero();

        store.remove(token);
        assertThat(store.validate(token, AuthRole.SELLER)).isEmpty();
    }

    @Test
    @DisplayName("改密撤销该账号的全部会话，不影响他人")
    void removeAllForSubject() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        AuthPrincipal buyer = principal(AuthRole.BUYER);
        SessionStore store = store(BASE, TIMEOUT, ABSOLUTE, TOUCH);
        String first = store.create(seller).token();
        String second = store.create(seller).token();
        String other = store.create(buyer).token();

        assertThat(store.removeAllFor(AuthRole.SELLER, seller.subjectId())).isEqualTo(2);

        assertThat(store.validate(first, AuthRole.SELLER)).isEmpty();
        assertThat(store.validate(second, AuthRole.SELLER)).isEmpty();
        assertThat(store.validate(other, AuthRole.BUYER)).isPresent();
    }

    @Test
    @DisplayName("超过滑动时限即失效")
    void expiresAfterTimeout() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        SessionStore store = store(BASE, Duration.ZERO, ABSOLUTE, Duration.ZERO);

        String token = store.create(seller).token();

        assertThat(store.validate(token, AuthRole.SELLER)).isEmpty();
        assertThat(store.activeCount()).isZero();
    }

    @Test
    @DisplayName("持续访问向后顺延过期时间")
    void slidingRenewalExtendsExpiry() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        String token = store(BASE, TIMEOUT, ABSOLUTE, Duration.ZERO).create(seller).token();
        LocalDateTime issuedExpiry = columnOf("expires_at", seller.subjectId());

        SessionStore later = store(BASE.plus(Duration.ofMinutes(10)), TIMEOUT, ABSOLUTE, Duration.ZERO);

        assertThat(later.validate(token, AuthRole.SELLER)).isPresent();
        assertThat(columnOf("expires_at", seller.subjectId())).isAfter(issuedExpiry);
    }

    @Test
    @DisplayName("绝对过期到点必失效，滑动续期不能越过它")
    void absoluteTimeoutCapsRenewal() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        String token = store(BASE, TIMEOUT, ABSOLUTE, Duration.ZERO).create(seller).token();

        SessionStore afterDeadline = store(
                BASE.plus(Duration.ofHours(13)), TIMEOUT, ABSOLUTE, Duration.ZERO);

        assertThat(afterDeadline.validate(token, AuthRole.SELLER)).isEmpty();
    }

    @Test
    @DisplayName("滑动时限长于绝对时限时，过期时间以绝对时限为准")
    void timeoutLongerThanAbsoluteIsCapped() {
        SessionStore store = store(BASE, Duration.ofHours(24), ABSOLUTE, Duration.ZERO);

        SessionStore.Session session = store.create(principal(AuthRole.SELLER));

        assertThat(session.expireAt()).isEqualTo(BASE.plus(ABSOLUTE));
    }

    @Test
    @DisplayName("续期写库按 touch-interval 节流：窗口内只读不写")
    void renewalWritesAreThrottled() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        String token = store(BASE, TIMEOUT, ABSOLUTE, TOUCH).create(seller).token();
        LocalDateTime createdAt = columnOf("last_seen_at", seller.subjectId());

        store(BASE.plusSeconds(30), TIMEOUT, ABSOLUTE, TOUCH).validate(token, AuthRole.SELLER);
        assertThat(columnOf("last_seen_at", seller.subjectId())).isEqualTo(createdAt);

        store(BASE.plusSeconds(90), TIMEOUT, ABSOLUTE, TOUCH).validate(token, AuthRole.SELLER);
        assertThat(columnOf("last_seen_at", seller.subjectId())).isAfter(createdAt);
    }

    @Test
    @DisplayName("清理任务删除已过绝对期的会话")
    void purgeRemovesExpiredSessions() {
        AuthPrincipal seller = principal(AuthRole.SELLER);
        String token = store(BASE, TIMEOUT, ABSOLUTE, Duration.ZERO).create(seller).token();

        SessionStore afterDeadline = store(
                BASE.plus(Duration.ofHours(13)), TIMEOUT, ABSOLUTE, Duration.ZERO);

        assertThat(afterDeadline.purgeExpired()).isEqualTo(1);
        assertThat(afterDeadline.validate(token, AuthRole.SELLER)).isEmpty();
    }

    @Test
    @DisplayName("空白令牌直接判为无效")
    void rejectsBlankToken() {
        SessionStore store = store(BASE, TIMEOUT, ABSOLUTE, TOUCH);

        assertThat(store.validate(null, AuthRole.SELLER)).isEmpty();
        assertThat(store.validate("  ", AuthRole.SELLER)).isEmpty();
        assertThat(store.validate("ss_not-a-real-token", AuthRole.SELLER)).isEmpty();
    }

    /** 每个用例用独立主体，避免同一事务内的行互相干扰。 */
    private AuthPrincipal principal(AuthRole role) {
        return new AuthPrincipal(role, unique(role.name() + "-"),
                role.name().toLowerCase(Locale.ROOT));
    }

    private SessionStore store(Instant instant, Duration timeout, Duration absolute, Duration touch) {
        AppProperties properties = new AppProperties();
        properties.getSession().setTimeout(timeout);
        properties.getSession().setAbsoluteTimeout(absolute);
        properties.getSession().setTouchInterval(touch);
        return new SessionStore(jdbcTemplate, properties, Clock.fixed(instant, ZoneOffset.UTC));
    }

    private LocalDateTime columnOf(String column, String subjectId) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from simpleshop_session where principal_id = ?",
                LocalDateTime.class, subjectId);
    }
}
