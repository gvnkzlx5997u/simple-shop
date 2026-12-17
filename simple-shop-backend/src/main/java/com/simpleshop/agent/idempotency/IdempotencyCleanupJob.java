package com.simpleshop.agent.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 幂等记录的到期清理：一小时一次，删掉已过保留期（30 天）的记录。
 *
 * <p>清理是表增长控制，不是业务语义：记录过期只表示「这个 key 不再参与回放」，
 * 与「会话/购物车过期」无关，不要把两者混在一起。
 */
@Component
public class IdempotencyCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJob.class);

    private final IdempotencyService service;

    public IdempotencyCleanupJob(IdempotencyService service) {
        this.service = service;
    }

    @Scheduled(fixedDelay = 3_600_000L, initialDelay = 600_000L)
    public void purge() {
        try {
            service.purgeExpired();
        } catch (RuntimeException failed) {
            // 清理失败不影响业务，下一轮再来。
            log.warn("idempotency purge failed", failed);
        }
    }
}
