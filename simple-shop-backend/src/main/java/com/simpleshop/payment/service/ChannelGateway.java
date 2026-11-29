package com.simpleshop.payment.service;

import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentRequest;
import com.simpleshop.payment.api.PaymentResult;
import com.simpleshop.payment.api.RefundRequest;

/**
 * 渠道适配器：一个实现对应一类接入方式（Mock、支付宝沙箱、微信……）。
 *
 * <p>适配器只做「翻译」：把统一的请求翻成渠道调用，把渠道结果翻回
 * {@link PaymentResult} 或 {@link GatewayRefund}；不读写流水、不判断订单。
 * 流水由 {@link PaymentService} 统一记，换渠道不影响账。
 *
 * <p>退款必须成功才有回执：失败时抛
 * {@link com.simpleshop.common.api.BusinessException}（{@code REFUND_FAILED}），
 * 不返回「半个结果」——调用方要么拿到回执，要么知道失败。
 */
public interface ChannelGateway {

    boolean supports(PaymentChannel channel);

    PaymentResult charge(PaymentRequest request);

    /**
     * 发起退款。
     *
     * @param outRequestNo 我方退款单号（即流水 ID）。真实渠道按它做幂等，
     *                     同一次退款重试不会退第二笔；Mock 渠道忽略。
     */
    GatewayRefund refund(RefundRequest request, String outRequestNo);
}
