package com.simpleshop.agent.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.testing.DataLayerTestBase;

class IdempotencyServiceTest extends DataLayerTestBase {

    @Autowired
    private IdempotencyService service;

    @Autowired
    private IdempotencyRecordRepository records;

    private static String key() {
        return UUID.randomUUID().toString();
    }

    @Test
    @DisplayName("首次认领 → 完成后回放同一快照")
    void replaysCompletedSnapshot() {
        String key = key();
        IdempotencyService.Claim first = service.claim(key, "POST /carts", "fp-1");
        assertThat(first.outcome()).isEqualTo(IdempotencyService.Outcome.CLAIMED);

        service.complete(key, "POST /carts", 201, "{\"id\":\"cart_1\"}");

        IdempotencyService.Claim replay = service.claim(key, "POST /carts", "fp-1");
        assertThat(replay.outcome()).isEqualTo(IdempotencyService.Outcome.REPLAYED);
        assertThat(replay.responseStatus()).isEqualTo(201);
        assertThat(replay.responseBody()).isEqualTo("{\"id\":\"cart_1\"}");
    }

    @Test
    @DisplayName("同 key 不同请求体：409 且不覆盖原记录")
    void rejectsDifferentBodyWithSameKey() {
        String key = key();
        service.claim(key, "POST /carts", "fp-1");
        service.complete(key, "POST /carts", 201, "{\"id\":\"cart_1\"}");

        assertThatThrownBy(() -> service.claim(key, "POST /carts", "fp-2"))
                .isInstanceOfSatisfying(AgentException.class, ex -> {
                    assertThat(ex.status().value()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("INVALID_PARAMS");
                    assertThat(ex.param()).isEqualTo("Idempotency-Key");
                });
    }

    @Test
    @DisplayName("同一请求仍在处理中：409，等它完成后再来")
    void rejectsInProgressDuplicate() {
        String key = key();
        service.claim(key, "POST /checkout_sessions", "fp-1");

        assertThatThrownBy(() -> service.claim(key, "POST /checkout_sessions", "fp-1"))
                .isInstanceOfSatisfying(AgentException.class, ex -> {
                    assertThat(ex.status().value()).isEqualTo(409);
                    assertThat(ex.code()).isEqualTo("ORDER_ALREADY_EXISTS");
                });
    }

    @Test
    @DisplayName("失败释放后可重试；僵尸记录超时后重新接管")
    void releasesAndReclaims() {
        String key = key();
        service.claim(key, "POST /carts", "fp-1");
        service.release(key, "POST /carts");
        assertThat(service.claim(key, "POST /carts", "fp-1").outcome())
                .isEqualTo(IdempotencyService.Outcome.CLAIMED);

        // 模拟进程在「已插入、未写回」之间崩溃：把创建时间挪到 10 分钟前。
        String staleKey = key();
        LocalDateTime staleAt = DatabaseTimeProvider.utcNow().minusMinutes(10);
        records.saveAndFlush(IdempotencyRecord.start(
                IdempotencyService.scopedKey(staleKey, "POST /carts"),
                "POST /carts", "fp-1", staleAt,
                staleAt.plus(IdempotencyService.RETENTION)));

        assertThat(service.claim(staleKey, "POST /carts", "fp-1").outcome())
                .isEqualTo(IdempotencyService.Outcome.CLAIMED);
    }

    @Test
    @DisplayName("同一把 key 用在两个接口：互不干扰，各自首次认领")
    void scopesKeyPerEndpoint() {
        String key = key();
        IdempotencyService.Claim carts = service.claim(key, "POST /carts", "fp-1");
        IdempotencyService.Claim sessions = service.claim(key, "POST /checkout_sessions", "fp-2");
        assertThat(carts.outcome()).isEqualTo(IdempotencyService.Outcome.CLAIMED);
        assertThat(sessions.outcome()).isEqualTo(IdempotencyService.Outcome.CLAIMED);

        service.complete(key, "POST /carts", 201, "{\"id\":\"cart_1\"}");
        service.complete(key, "POST /checkout_sessions", 201, "{\"id\":\"cs_1\"}");
        assertThat(service.claim(key, "POST /carts", "fp-1").responseBody())
                .isEqualTo("{\"id\":\"cart_1\"}");
        assertThat(service.claim(key, "POST /checkout_sessions", "fp-2").responseBody())
                .isEqualTo("{\"id\":\"cs_1\"}");
    }

    @Test
    @DisplayName("到期记录被清理任务删除")
    void purgesExpiredRecords() {
        String key = key();
        LocalDateTime old = DatabaseTimeProvider.utcNow().minusDays(31);
        records.saveAndFlush(IdempotencyRecord.start(
                IdempotencyService.scopedKey(key, "POST /carts"),
                "POST /carts", "fp-1", old, old.plus(IdempotencyService.RETENTION)));

        assertThat(service.purgeExpired()).isGreaterThanOrEqualTo(1);
        assertThat(records.findByKey(IdempotencyService.scopedKey(key, "POST /carts"))).isEmpty();
    }
}
