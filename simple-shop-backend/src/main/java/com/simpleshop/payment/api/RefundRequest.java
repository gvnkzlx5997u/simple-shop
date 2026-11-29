package com.simpleshop.payment.api;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 一次退款请求。
 *
 * <p>两种原因：{@code ORDER_CANCEL}（整单取消，金额是订单总额）与 {@code AFTERSALE}
 * （售后按订单项退，金额由订单项快照算出）。{@code reason} + {@code refId} 构成流水的唯一键：
 * 取消退款用订单 ID，售后退款用售后单 ID——同一条订单可以有多笔售后退款，所以不能只用订单 ID。
 */
public record RefundRequest(
        String orderId,
        String orderNo,
        BigDecimal amount,
        PaymentChannel channel,
        String reason,
        String refId) {

    public RefundRequest {
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("order id is required");
        }
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("order no is required");
        }
        Objects.requireNonNull(channel, "payment channel");
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("refund reason is required");
        }
        if (refId == null || refId.isBlank()) {
            throw new IllegalArgumentException("refund ref id is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("refund amount must be positive");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("refund amount must have at most 2 decimals");
        }
        orderId = orderId.trim();
        orderNo = orderNo.trim();
        reason = reason.trim();
        refId = refId.trim();
        amount = amount.setScale(2);
    }
}
