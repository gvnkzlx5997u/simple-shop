package com.simpleshop.payment.service;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 渠道退款回执：钱退了、渠道给了单号。
 *
 * <p>只有成功才有这个对象；失败由适配器抛 {@code REFUND_FAILED}。
 * 分开表达是为了让服务层能把「已发起」与「已到账」两件事记成流水上的两个状态，
 * 而不是把失败塞进回执里让调用方自己判断。
 */
public record GatewayRefund(String gatewayRefundNo, LocalDateTime refundedAt) {

    public GatewayRefund {
        if (gatewayRefundNo == null || gatewayRefundNo.isBlank()) {
            throw new IllegalArgumentException("gateway refund no is required");
        }
        gatewayRefundNo = gatewayRefundNo.trim();
        Objects.requireNonNull(refundedAt, "refunded at");
    }
}
