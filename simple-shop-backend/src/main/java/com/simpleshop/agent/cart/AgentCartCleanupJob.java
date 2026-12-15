package com.simpleshop.agent.cart;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.time.DatabaseTimeProvider;

/**
 * 购物车过期扫描：启动即扫一次，之后定时按批删除过期车。
 *
 * <p>每辆车的删除单独走事务，某辆失败不拖垮整批；扫描只读 id，真正的删除在
 * {@link AgentCartCleanupService} 里重新加锁判断，避免检查与删除之间的竞态。
 */
@Component
public class AgentCartCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AgentCartCleanupJob.class);

    private final AgentCartRepository carts;
    private final AgentCartCleanupService cleanup;
    private final AppProperties properties;

    public AgentCartCleanupJob(
            AgentCartRepository carts,
            AgentCartCleanupService cleanup,
            AppProperties properties) {
        this.carts = carts;
        this.cleanup = cleanup;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${simple-shop.agent.cart-cleanup-interval-ms:60000}",
            initialDelayString = "${simple-shop.agent.cart-cleanup-initial-delay-ms:0}")
    public void sweep() {
        int batchSize = properties.getAgent().getCartCleanupBatchSize();
        if (batchSize <= 0) {
            return;
        }
        List<String> expired = carts.findExpiredIds(
                DatabaseTimeProvider.utcNow(), PageRequest.of(0, batchSize));

        int deleted = 0;
        for (String cartId : expired) {
            try {
                if (cleanup.deleteExpired(cartId, DatabaseTimeProvider.utcNow())) {
                    deleted++;
                }
            } catch (RuntimeException exception) {
                // 单辆失败只记日志，下一轮重扫；不要拖垮整批。
                log.warn("agent cart cleanup failed: cartId={} reason={}", cartId, exception.toString());
            }
        }
        if (deleted > 0) {
            log.info("purged {} expired agent cart(s)", deleted);
        }
    }
}
