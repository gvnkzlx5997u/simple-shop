package com.simpleshop.payment.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 真实渠道的异步支付成功事件。
 *
 * <p>为什么用事件而不是让支付包反调订单：ArchUnit 规定 payment 不能依赖任何业务包，
 * 否则「支付包能被单独替换」就不成立。支付包只负责「渠道说这笔付成了」，
 * 订单能不能转已支付由 order 侧判断。
 *
 * <p>只带订单侧判断所需的最小信息：订单号用于定位（{@code out_trade_no} 就是订单号）、
 * 金额用于防篡改、渠道流水号用于对账与排查。不传订单实体，支付包不认识它。
 */
public record PaymentSucceededEvent(
        String orderNo,
        BigDecimal amount,
        PaymentChannel channel,
        String tradeNo,
        LocalDateTime paidAt) {

    public PaymentSucceededEvent {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("order no is required");
        }
        orderNo = orderNo.trim();
        Objects.requireNonNull(amount, "paid amount");
        Objects.requireNonNull(channel, "payment channel");
        Objects.requireNonNull(paidAt, "paid at");
    }
}
