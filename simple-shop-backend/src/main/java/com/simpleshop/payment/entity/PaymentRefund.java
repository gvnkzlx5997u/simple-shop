package com.simpleshop.payment.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.simpleshop.common.id.Ids;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.payment.api.PaymentChannel;

/**
 * 退款流水：取消已支付订单的整单退款，以及售后的按项退款。
 *
 * <p>两条来源分开记（{@code reason} + {@code ref_id}）：取消是一单一条，
 * 售后是一条售后单一条。订单详情的「已退款」由两处聚合，所以
 * {@code refundedTotal} 只统计取消退款，售后退款由售后单自己算——否则同一笔钱会算两遍。
 *
 * <p>order_no 是快照：支付包不读订单表，账要能独立看懂，对账时不必回查订单。
 *
 * <p>退款是异步的：真实渠道下钱要几十秒到账，订单状态却要立刻变成已取消。
 * 所以流水先落 {@code PENDING}，渠道回执后再 {@code settle} 成 {@code SUCCEEDED}；
 * 失败留 {@code FAILED} 痕迹，不自动重试、不回滚订单状态。
 */
@Entity
@Table(name = "simpleshop_payment_refund")
public class PaymentRefund {

    /** 整单取消。新增原因要同时改唯一键语义（reason + ref_id），不要随手复用。 */
    public static final String REASON_ORDER_CANCEL = "ORDER_CANCEL";

    /** 售后按订单项退款；ref_id 是售后单 ID，同一订单可以有多条。 */
    public static final String REASON_AFTERSALE = "AFTERSALE";

    private static final int ORDER_NO_MAX = 32;
    private static final int REF_ID_MAX = 50;
    private static final int GATEWAY_REFUND_NO_MAX = 64;

    @Id
    @Column(length = 50)
    private String id;

    @Column(name = "fk_order_id", nullable = false, length = 50)
    private String orderId;

    @Column(name = "order_no", nullable = false, length = ORDER_NO_MAX)
    private String orderNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentChannel channel;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 20)
    private String reason;

    /** 退款业务引用：取消退款用订单 ID，售后退款用售后单 ID。 */
    @Column(name = "ref_id", nullable = false, length = REF_ID_MAX)
    private String refId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RefundStatus status;

    /** 渠道退款单号；PENDING 时为空，回执后才有。 */
    @Column(name = "gateway_refund_no", length = GATEWAY_REFUND_NO_MAX)
    private String gatewayRefundNo;

    @Column(name = "refunded_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime refundedAt;

    protected PaymentRefund() {
    }

    /**
     * 取消退款：金额是订单总额，渠道是订单原支付渠道——「原路退回」就是把这两个值原样带回来。
     */
    public static PaymentRefund forOrderCancel(
            String orderId,
            String orderNo,
            PaymentChannel channel,
            BigDecimal amount,
            LocalDateTime createdAt) {
        return create(orderId, orderNo, channel, amount, REASON_ORDER_CANCEL, orderId, createdAt);
    }

    /** 售后退款：一条售后单一行，{@code refId} 用售后单 ID。 */
    public static PaymentRefund forAftersale(
            String orderId,
            String orderNo,
            PaymentChannel channel,
            BigDecimal amount,
            String aftersaleId,
            LocalDateTime createdAt) {
        return create(
                orderId, orderNo, channel, amount, REASON_AFTERSALE,
                requireText(aftersaleId, REF_ID_MAX, "aftersale id"), createdAt);
    }

    private static PaymentRefund create(
            String orderId,
            String orderNo,
            PaymentChannel channel,
            BigDecimal amount,
            String reason,
            String refId,
            LocalDateTime createdAt) {
        Objects.requireNonNull(channel, "payment channel");
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("refund amount must be positive");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("refund amount must have at most 2 decimals");
        }
        Objects.requireNonNull(createdAt, "refund created at");

        PaymentRefund refund = new PaymentRefund();
        refund.id = Ids.next("RF");
        refund.orderId = requireText(orderId, 50, "order id");
        refund.orderNo = requireText(orderNo, ORDER_NO_MAX, "order no");
        refund.channel = channel;
        refund.amount = amount.setScale(2);
        refund.reason = requireText(reason, 20, "refund reason");
        refund.refId = requireText(refId, REF_ID_MAX, "ref id");
        refund.status = RefundStatus.PENDING;
        refund.refundedAt = createdAt;
        return refund;
    }

    /** 渠道回执：退款成功，记下渠道单号与真实的退款时间。 */
    public void settle(String gatewayRefundNo, LocalDateTime refundedAt) {
        requirePending("settle");
        Objects.requireNonNull(refundedAt, "refunded at");
        this.gatewayRefundNo = requireText(gatewayRefundNo, GATEWAY_REFUND_NO_MAX, "gateway refund no");
        this.refundedAt = refundedAt;
        this.status = RefundStatus.SUCCEEDED;
    }

    private void requirePending(String action) {
        if (status != RefundStatus.PENDING) {
            throw new IllegalStateException("refund " + id + " is already " + status + ", cannot " + action);
        }
    }

    private static String requireText(String raw, int maxLength, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        String value = raw.trim();
        if (TextRules.charCount(value) > maxLength) {
            throw new IllegalArgumentException(
                    field + " must not exceed " + maxLength + " characters");
        }
        return value;
    }

    public String getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public PaymentChannel getChannel() {
        return channel;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public String getRefId() {
        return refId;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public String getGatewayRefundNo() {
        return gatewayRefundNo;
    }

    public LocalDateTime getRefundedAt() {
        return refundedAt;
    }
}
