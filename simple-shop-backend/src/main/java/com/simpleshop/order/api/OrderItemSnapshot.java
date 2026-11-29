package com.simpleshop.order.api;

import java.math.BigDecimal;

import com.simpleshop.payment.api.PaymentChannel;

/**
 * 订单项快照：售后算退款金额时要「这行值多少钱、几件」，
 * 发起原路退回时还要「属于哪个订单、订单号是什么、原来走的哪个渠道」。
 *
 * <p>售后拿不到订单实体，也不该拿：它只需要这几项，以及一个能加锁的锚点。
 * 快照在锁住订单项时一并取出，避免售后为了退款再查一次订单。
 */
public record OrderItemSnapshot(
        String orderItemId,
        String orderId,
        String orderNo,
        BigDecimal unitPrice,
        int quantity,
        PaymentChannel paymentChannel) {

    /** 该行的应退金额：单价 × 数量，两位小数。 */
    public BigDecimal amount() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2);
    }
}
