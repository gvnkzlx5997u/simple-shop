package com.simpleshop.payment.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentPort;
import com.simpleshop.payment.api.PaymentRequest;
import com.simpleshop.payment.api.PaymentResult;
import com.simpleshop.payment.api.RefundReceipt;
import com.simpleshop.payment.api.RefundRequest;
import com.simpleshop.payment.entity.PaymentRefund;
import com.simpleshop.payment.repository.PaymentRefundRepository;

/**
 * 支付端口实现：按渠道选适配器，调用后统一记流水。
 *
 * <p>本类不判断订单状态、不读写订单表——「能不能付」是 order 的事。这里只做三件：
 * 找得到渠道、把结果翻成统一类型、把退款落成一条能独立看懂的账。
 *
 * <p>退款幂等走两层：先查同一订单同一原因是否已有流水，有就直接返回（正常重试路径）；
 * 订单侧在取消时还会锁订单行，两个并发取消会串行。数据库唯一键是最后一道保险，
 * 真撞上时按失败返回——事务已经不可继续，静默吞掉只会留下半截状态。
 */
@Service
public class PaymentService implements PaymentPort {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final List<ChannelGateway> gateways;
    private final PaymentRefundRepository refunds;

    public PaymentService(List<ChannelGateway> gateways, PaymentRefundRepository refunds) {
        // 顺序即优先级：gatewayFor 取第一个 supports 命中的，真实网关靠 @Order 排在 Mock 前面。
        this.gateways = List.copyOf(gateways);
        this.refunds = refunds;
        if (this.gateways.isEmpty()) {
            log.warn("no payment gateway available: mock is disabled and no real channel is wired, "
                    + "all payments will be rejected");
        } else {
            log.info("payment gateways in order: {}", this.gateways.stream()
                    .map(gateway -> gateway.getClass().getSimpleName())
                    .toList());
        }
    }

    @Override
    public PaymentResult charge(PaymentRequest request) {
        return gatewayFor(request.channel()).charge(request);
    }

    @Override
    @Transactional
    public RefundReceipt refund(RefundRequest request) {
        if (!PaymentRefund.REASON_ORDER_CANCEL.equals(request.reason())
                && !PaymentRefund.REASON_AFTERSALE.equals(request.reason())) {
            throw new IllegalArgumentException("unsupported refund reason: " + request.reason());
        }

        Optional<PaymentRefund> existing =
                refunds.findByReasonAndRefId(request.reason(), request.refId());
        if (existing.isPresent()) {
            return receiptOf(existing.get());
        }

        PaymentRefund ledger = newLedger(request);
        try {
            // 先落 PENDING 再调渠道：调用期间进程挂掉，账上还能看到「有一笔退款没结算」。
            refunds.saveAndFlush(ledger);
        } catch (DataIntegrityViolationException exception) {
            // 唯一键兜底：同一业务引用同一原因已经退过。订单侧有行锁，正常不会走到这里。
            log.warn("duplicate refund ledger rejected: reason={} refId={}",
                    request.reason(), request.refId());
            throw new BusinessException(ErrorCode.REFUND_FAILED,
                    "refund already recorded for order " + request.orderNo());
        }

        GatewayRefund receipt;
        try {
            receipt = gatewayFor(request.channel()).refund(request, ledger.getId());
        } catch (RuntimeException exception) {
            // 失败让整笔取消回滚：订单仍是已支付、可以重试；流水行随事务一起消失，
            // 所以这里必须把渠道给出的原因留在日志里，否则事后查不到。
            log.error("refund failed, the cancellation rolls back: orderNo={} reason={} refId={}",
                    request.orderNo(), request.reason(), request.refId(), exception);
            throw exception;
        }

        ledger.settle(receipt.gatewayRefundNo(), receipt.refundedAt());
        return receiptOf(refunds.saveAndFlush(ledger));
    }

    @Override
    public RefundReceipt refundForCancel(
            String orderId, String orderNo, BigDecimal amount, PaymentChannel channel) {
        return refund(new RefundRequest(
                orderId, orderNo, amount, channel, PaymentRefund.REASON_ORDER_CANCEL, orderId));
    }

    @Override
    public RefundReceipt refundForAftersale(
            String orderId,
            String orderNo,
            String aftersaleId,
            BigDecimal amount,
            PaymentChannel channel) {
        return refund(new RefundRequest(
                orderId, orderNo, amount, channel, PaymentRefund.REASON_AFTERSALE, aftersaleId));
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal refundedTotal(String orderId) {
        // 只算取消退款：售后退款由售后单自己聚合，这里再算一遍就是同一笔钱记两次。
        BigDecimal total = refunds.sumAmountByOrderIdAndReason(
                orderId, PaymentRefund.REASON_ORDER_CANCEL);
        return total == null ? BigDecimal.ZERO.setScale(2) : total;
    }

    private static PaymentRefund newLedger(RefundRequest request) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        return PaymentRefund.REASON_AFTERSALE.equals(request.reason())
                ? PaymentRefund.forAftersale(request.orderId(), request.orderNo(), request.channel(),
                        request.amount(), request.refId(), now)
                : PaymentRefund.forOrderCancel(request.orderId(), request.orderNo(), request.channel(),
                        request.amount(), now);
    }

    private ChannelGateway gatewayFor(PaymentChannel channel) {
        return gateways.stream()
                .filter(gateway -> gateway.supports(channel))
                .findFirst()
                .orElseThrow(() -> {
                    log.warn("no gateway supports channel {}", channel);
                    return new BusinessException(ErrorCode.PAYMENT_FAILED,
                            "payment channel is not available: " + channel);
                });
    }

    private static RefundReceipt receiptOf(PaymentRefund refund) {
        return new RefundReceipt(refund.getId(), refund.getAmount(), refund.getRefundedAt());
    }
}
