package com.simpleshop.order.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.order.enums.OrderSource;
import com.simpleshop.order.enums.OrderStatus;

class OrderAgentOriginTest {

    private static final ReceiverSnapshot RECEIVER =
            new ReceiverSnapshot("平台智能体", "00000000000", "平台下单占位地址");

    private static OrderLine line() {
        return new OrderLine("G1", "保温杯", "", new BigDecimal("89.00"), 2);
    }

    @Test
    @DisplayName("网页下单：来源默认 WEB，没有会话与平台买家引用")
    void webOrderHasWebSource() {
        Order order = Order.place("SO-1", "BA-buyer", RECEIVER, List.of(line()));

        assertThat(order.getSource()).isEqualTo(OrderSource.WEB);
        assertThat(order.getCheckoutSessionId()).isNull();
        assertThat(order.getAgentBuyerRef()).isNull();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    @DisplayName("智能体下单：来源 AGENT，记录会话与平台 buyer，但状态仍是待支付")
    void agentOrderKeepsPendingPayment() {
        Order order = Order.placeForAgent(
                "SO-2", "BA-agent", RECEIVER, List.of(line()), "cs_20261210_1", "buyer-01");

        assertThat(order.getSource()).isEqualTo(OrderSource.AGENT);
        assertThat(order.getCheckoutSessionId()).isEqualTo("cs_20261210_1");
        assertThat(order.getAgentBuyerRef()).isEqualTo("buyer-01");
        // 关键断言：complete 只把会话置 completed，订单不许跳态到已支付/已完成。
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    @DisplayName("库存记账：重复标记不改写首次时间，未扣减不许记回补")
    void stockMarksAreGuarded() {
        Order order = Order.placeForAgent(
                "SO-3", "BA-agent", RECEIVER, List.of(line()), "cs_3", null);
        LocalDateTime first = LocalDateTime.of(2026, 12, 10, 10, 0);

        order.markStockRestoredAt(first.plusHours(1));
        assertThat(order.getStockRestoredAt()).isNull();

        order.markStockDeductedAt(first);
        order.markStockDeductedAt(first.plusHours(2));
        assertThat(order.getStockDeductedAt()).isEqualTo(first);

        order.markStockRestoredAt(first.plusHours(3));
        order.markStockRestoredAt(first.plusHours(4));
        assertThat(order.getStockRestoredAt()).isEqualTo(first.plusHours(3));
    }
}
