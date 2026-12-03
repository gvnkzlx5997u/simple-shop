package com.simpleshop.common.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.common.config.AppProperties;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 接入密钥的落库、校验与轮换语义。用固定时钟推进时间，不靠 sleep。
 */
class AgentKeyStoreTest extends DataLayerTestBase {

    private static final Instant BASE = Instant.parse("2026-12-01T00:00:00Z");
    private static final Duration TOUCH = Duration.ofSeconds(60);
    private static final String RAW_KEY = "sk_live_verify_0123456789abcdefghij";
    private static final String KEY_NAME = "platform";

    @Test
    @DisplayName("引导写入只落一份摘要；同一把密钥重复引导不产生第二行")
    void bootstrapInsertsOnceAndStoresOnlyHash() {
        AgentKeyStore keys = store(BASE);

        assertThat(keys.ensureBootstrapKey(RAW_KEY, KEY_NAME)).isTrue();
        assertThat(keys.ensureBootstrapKey(RAW_KEY, KEY_NAME)).isFalse();

        assertThat(keys.resolve(RAW_KEY)).hasValueSatisfying(principal -> {
            assertThat(principal.keyName()).isEqualTo(KEY_NAME);
            assertThat(principal.scopes()).containsExactly("agent");
            assertThat(principal.auditName()).isEqualTo("AGENT:" + KEY_NAME);
        });

        String hash = textOf("key_hash");
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(hash).isNotEqualTo(RAW_KEY);
        assertThat(textOf("key_prefix")).isEqualTo(RAW_KEY.substring(0, 12));

        Integer plaintextRows = jdbcTemplate.queryForObject(
                "select count(*) from simpleshop_agent_api_key where key_hash = ?",
                Integer.class, RAW_KEY);
        assertThat(plaintextRows).isZero();
    }

    @Test
    @DisplayName("停用的密钥立即失效")
    void revokedKeyIsRejected() {
        AgentKeyStore keys = store(BASE);
        keys.ensureBootstrapKey(RAW_KEY, KEY_NAME);

        jdbcTemplate.update(
                "update simpleshop_agent_api_key set status = 'REVOKED' where name = ?", KEY_NAME);

        assertThat(keys.resolve(RAW_KEY)).isEmpty();
    }

    @Test
    @DisplayName("过期与格式不符的密钥都不通过")
    void expiredOrMalformedKeyIsRejected() {
        AgentKeyStore keys = store(BASE);
        keys.ensureBootstrapKey(RAW_KEY, KEY_NAME);

        assertThat(keys.resolve(null)).isEmpty();
        assertThat(keys.resolve("")).isEmpty();
        assertThat(keys.resolve("ss_this-is-a-session-token")).isEmpty();
        assertThat(keys.resolve("sk_live_not-registered")).isEmpty();

        jdbcTemplate.update(
                "update simpleshop_agent_api_key set expires_at = ? where name = ?",
                LocalDateTime.ofInstant(BASE.minusSeconds(1), ZoneOffset.UTC), KEY_NAME);

        assertThat(keys.resolve(RAW_KEY)).isEmpty();
    }

    @Test
    @DisplayName("last_used_at 按 touch-interval 节流")
    void lastUsedAtIsThrottled() {
        AgentKeyStore keys = store(BASE);
        keys.ensureBootstrapKey(RAW_KEY, KEY_NAME);

        keys.resolve(RAW_KEY);
        LocalDateTime firstUse = timeOf("last_used_at");
        assertThat(firstUse).isNotNull();

        store(BASE.plusSeconds(30)).resolve(RAW_KEY);
        assertThat(timeOf("last_used_at")).isEqualTo(firstUse);

        store(BASE.plusSeconds(90)).resolve(RAW_KEY);
        assertThat(timeOf("last_used_at")).isAfter(firstUse);
    }

    @Test
    @DisplayName("前缀不对的密钥不写库")
    void bootstrapRejectsKeyWithoutPrefix() {
        AgentKeyStore keys = store(BASE);

        assertThat(keys.ensureBootstrapKey("plain-secret-value", KEY_NAME)).isFalse();
        assertThat(keys.ensureBootstrapKey("sk_live_", KEY_NAME)).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from simpleshop_agent_api_key", Integer.class)).isZero();
    }

    private AgentKeyStore store(Instant instant) {
        AppProperties properties = new AppProperties();
        properties.getAgent().setTouchInterval(TOUCH);
        properties.getAgent().setApiKeyBootstrap(RAW_KEY);
        return new AgentKeyStore(jdbcTemplate, properties, Clock.fixed(instant, ZoneOffset.UTC));
    }

    private String textOf(String column) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from simpleshop_agent_api_key where name = ?",
                String.class, KEY_NAME);
    }

    private LocalDateTime timeOf(String column) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from simpleshop_agent_api_key where name = ?",
                LocalDateTime.class, KEY_NAME);
    }
}
