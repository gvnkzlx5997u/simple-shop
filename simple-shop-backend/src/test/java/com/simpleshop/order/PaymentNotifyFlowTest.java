package com.simpleshop.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.enums.OrderStatus;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentSucceededEvent;

/**
 * 异步支付成功落状态：幂等、金额比对、已取消订单的处理。
 *
 * <p>这里直接发事件而不走 HTTP：通知入口的验签与协议行为由
 * {@code AlipayNotifyControllerTest} 覆盖，这一段只验证「订单侧怎么响应」。
 */
class PaymentNotifyFlowTest extends PaymentTestSupport {

    private static final String TRADE_NO = "2026112922001400000001";

    @Autowired
    private ApplicationEventPublisher events;

    @Test
    @DisplayName("收到支付成功事件：订单转已支付，渠道与支付时间落库")
    void appliesSuccessEvent() throws Exception {
        BuyerAccount buyer = createBuyer();
        Order order = placeOrder(buyer);
        LocalDateTime paidAt = LocalDateTime.of(2026, 11, 29, 4, 30);

        events.publishEvent(event(order, order.getTotalAmount(), paidAt));

        Order after = reload(order);
        assertThat(after.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(after.getPaymentChannel()).isEqualTo(PaymentChannel.ALIPAY);
        assertThat(after.getPaidAt()).isEqualTo(paidAt);
    }

    @Test
    @DisplayName("重复通知不重复落状态：支付时间保持第一次的值")
    void repeatedNotificationIsIdempotent() throws Exception {
        BuyerAccount buyer = createBuyer();
        Order order = placeOrder(buyer);
        LocalDateTime first = LocalDateTime.of(2026, 11, 29, 4, 30);

        events.publishEvent(event(order, order.getTotalAmount(), first));
        events.publishEvent(event(order, order.getTotalAmount(), first.plusHours(1)));

        Order after = reload(order);
        assertThat(after.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(after.getPaidAt()).isEqualTo(first);
    }

    @Test
    @DisplayName("金额不符不改订单：停在待支付，等人工核对")
    void amountMismatchLeavesOrderPending() throws Exception {
        BuyerAccount buyer = createBuyer();
        Order order = placeOrder(buyer);

        events.publishEvent(event(order, order.getTotalAmount().add(BigDecimal.ONE),
                LocalDateTime.of(2026, 11, 29, 4, 30)));

        Order after = reload(order);
        assertThat(after.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(after.getPaidAt()).isNull();
        assertThat(after.getPaymentChannel()).isNull();
    }

    @Test
    @DisplayName("订单已取消后收到支付成功：不复活订单，留给人工退款")
    void canceledOrderKeepsCanceled() throws Exception {
        BuyerAccount buyer = createBuyer();
        Order order = placeOrder(buyer);
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));

        mockMvc.perform(post("/api/buyer/orders/{id}/cancel", order.getId())
                        .header("Authorization", token))
                .andExpect(status().isOk());
        assertThat(reload(order).getStatus()).isEqualTo(OrderStatus.CANCELED);

        events.publishEvent(event(order, order.getTotalAmount(),
                LocalDateTime.of(2026, 11, 29, 4, 30)));

        Order after = reload(order);
        assertThat(after.getStatus()).isEqualTo(OrderStatus.CANCELED);
        assertThat(after.getPaidAt()).isNull();
    }

    private static PaymentSucceededEvent event(Order order, BigDecimal amount, LocalDateTime paidAt) {
        return new PaymentSucceededEvent(
                order.getOrderNo(), amount, PaymentChannel.ALIPAY, TRADE_NO, paidAt);
    }
}
