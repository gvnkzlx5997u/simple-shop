package com.simpleshop.agent.checkout;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.testing.ConcurrencyTestBase;

/**
 * 结算会话并发：改量、完成下单与取消都在会话行锁上串行，库存与订单各只落一次。
 *
 * <p>直接调用服务而不走 HTTP：幂等过滤器的语义已在接口层覆盖，这里要验证的是
 * 「两个线程同时认定自己能改」时事务隔离与行锁是否把结果收在唯一一致的终态上。
 */
class AgentCheckoutConcurrencyTest extends ConcurrencyTestBase {

    @Autowired
    private AgentCheckoutService checkout;

    @AfterEach
    void cleanCheckoutTables() {
        // 会话行项外键 RESTRICT 指向 SKU，必须在基类删商品之前先清理结算会话。
        jdbcTemplate.update("delete from simpleshop_checkout_session_item");
        jdbcTemplate.update("delete from simpleshop_checkout_session");
    }

    @Test
    @DisplayName("同一会话并发 complete：只成功一次、只落一张订单、库存只扣一次")
    void concurrentComplete() throws Exception {
        GoodsSpu goods = publishedGoods(5);
        String sessionId = createSession(goods.getId(), 2);

        List<Object> outcomes = runConcurrently(5, index -> () -> completeOutcome(sessionId));

        assertThat(outcomes)
                .allMatch(outcome -> outcome instanceof AgentCheckoutSessionResponse
                        || outcome instanceof AgentOrderExistsException);
        List<AgentCheckoutSessionResponse> won = outcomes.stream()
                .filter(AgentCheckoutSessionResponse.class::isInstance)
                .map(AgentCheckoutSessionResponse.class::cast)
                .toList();
        assertThat(won).hasSize(1);
        assertThat(won.get(0).status()).isEqualTo("completed");
        String orderId = won.get(0).order().id();
        assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
        assertThat(queryString("select checkout_session_id from simpleshop_order")).isEqualTo(sessionId);
        assertThat(count(
                "select count(*) from simpleshop_order_item where fk_order_id = ? and quantity = 2",
                orderId)).isEqualTo(1);
        assertThat(stockOf(goods.getId())).isEqualTo(3);
        assertThat(sessionStatus(sessionId)).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("两个会话抢最后一件：一个成功一个 409 STOCK_NOT_ENOUGH，不超卖")
    void concurrentLastUnit() throws Exception {
        GoodsSpu goods = publishedGoods(1);
        String first = createSession(goods.getId(), 1);
        String second = createSession(goods.getId(), 1);

        List<Object> outcomes = runConcurrently(2, index ->
                () -> completeOutcome(index == 0 ? first : second));

        assertThat(outcomes.stream()
                .filter(AgentCheckoutSessionResponse.class::isInstance).count()).isEqualTo(1);
        List<AgentException> rejected = outcomes.stream()
                .filter(AgentException.class::isInstance)
                .map(AgentException.class::cast)
                .toList();
        assertThat(rejected).hasSize(1);
        assertThat(rejected.get(0).status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rejected.get(0).code()).isEqualTo("STOCK_NOT_ENOUGH");
        assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
        assertThat(count("select count(*) from simpleshop_order_item")).isEqualTo(1);
        assertThat(stockOf(goods.getId())).isZero();
        assertThat(List.of(sessionStatus(first), sessionStatus(second)))
                .containsExactlyInAnyOrder("COMPLETED", "IN_PROGRESS");

        GoodsSpu soldOut = goodsSpus.findById(goods.getId()).orElseThrow();
        assertThat(soldOut.getStatus()).isEqualTo(GoodsStatus.OFF_SHELF);
        assertThat(soldOut.getOffShelfReason()).isEqualTo(OffShelfReason.SOLD_OUT);
    }

    @Test
    @DisplayName("complete 与取消并发：只有一个生效，结果与订单、库存一致")
    void completeVsCancel() throws Exception {
        GoodsSpu goods = publishedGoods(3);
        String sessionId = createSession(goods.getId(), 1);

        List<Object> outcomes = runConcurrently(2, index -> index == 0
                ? () -> completeOutcome(sessionId)
                : () -> cancelOutcome(sessionId));

        Object completeResult = outcomes.get(0);
        Object cancelResult = outcomes.get(1);
        if (completeResult instanceof AgentCheckoutSessionResponse completed) {
            assertThat(completed.status()).isEqualTo("completed");
            assertThat(cancelResult).isInstanceOf(AgentException.class);
            AgentException rejected = (AgentException) cancelResult;
            assertThat(rejected.status()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
            assertThat(rejected.code()).isEqualTo("SESSION_NOT_CANCELABLE");
            assertThat(sessionStatus(sessionId)).isEqualTo("COMPLETED");
            assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
            assertThat(stockOf(goods.getId())).isEqualTo(2);
        } else {
            assertThat(completeResult).isInstanceOf(AgentException.class);
            assertThat(cancelResult).isInstanceOf(AgentCheckoutSessionResponse.class);
            assertThat(((AgentCheckoutSessionResponse) cancelResult).status()).isEqualTo("canceled");
            AgentException rejected = (AgentException) completeResult;
            assertThat(rejected.status()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(rejected.code()).isEqualTo("SESSION_NOT_FOUND");
            assertThat(sessionStatus(sessionId)).isEqualTo("CANCELED");
            assertThat(count("select count(*) from simpleshop_order")).isZero();
            assertThat(stockOf(goods.getId())).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("改量与 complete 并发：订单数量与最终会话、扣减库存三者一致")
    void updateVsComplete() throws Exception {
        GoodsSpu goods = publishedGoods(5);
        String sessionId = createSession(goods.getId(), 2);

        List<Object> outcomes = runConcurrently(2, index -> index == 0
                ? () -> updateOutcome(sessionId, goods.getId(), 3)
                : () -> completeOutcome(sessionId));

        Object updateResult = outcomes.get(0);
        assertThat(outcomes.get(1)).isInstanceOf(AgentCheckoutSessionResponse.class);
        AgentCheckoutSessionResponse completed = (AgentCheckoutSessionResponse) outcomes.get(1);
        assertThat(completed.status()).isEqualTo("completed");
        int quantity = completed.lineItems().get(0).quantity();
        if (updateResult instanceof AgentCheckoutSessionResponse) {
            assertThat(quantity).isEqualTo(3);
        } else {
            assertThat(updateResult).isInstanceOf(AgentOrderExistsException.class);
            assertThat(quantity).isEqualTo(2);
        }
        assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
        assertThat(count(
                "select count(*) from simpleshop_order_item where quantity = ?", quantity))
                .isEqualTo(1);
        assertThat(count("""
                select count(*) from simpleshop_checkout_session_item
                 where fk_session_id = ? and quantity = ?
                """, sessionId, quantity)).isEqualTo(1);
        assertThat(stockOf(goods.getId())).isEqualTo(5 - quantity);
    }

    private String createSession(String skuId, int quantity) {
        String phone = "137" + String.format("%08d",
                Math.abs(java.util.UUID.randomUUID().getLeastSignificantBits() % 100000000L));
        return checkout.create(new AgentCheckoutCreateRequest(
                new AgentCheckoutBuyerRequest(null, null, null, phone),
                List.of(new AgentCheckoutLineItemRequest(skuId, quantity)),
                null)).id();
    }

    private Object completeOutcome(String sessionId) {
        try {
            return checkout.complete(sessionId, null);
        } catch (RuntimeException rejected) {
            return rejected;
        }
    }

    private Object cancelOutcome(String sessionId) {
        try {
            return checkout.cancel(sessionId);
        } catch (RuntimeException rejected) {
            return rejected;
        }
    }

    private Object updateOutcome(String sessionId, String skuId, int quantity) {
        try {
            return checkout.update(sessionId, new AgentCheckoutUpdateRequest(
                    List.of(new AgentCheckoutLineItemRequest(skuId, quantity))));
        } catch (RuntimeException rejected) {
            return rejected;
        }
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String queryString(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int stockOf(String skuId) {
        Integer value = jdbcTemplate.queryForObject(
                "select available from simpleshop_goods_stock where fk_sku_id = ?",
                Integer.class, skuId);
        return value == null ? 0 : value;
    }

    private String sessionStatus(String sessionId) {
        return queryString("select status from simpleshop_checkout_session where id = ?", sessionId);
    }
}
