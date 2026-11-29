package com.simpleshop.payment.service.gateway;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.alipay.api.AlipayApiException;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradePagePayResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentRequest;
import com.simpleshop.payment.api.PaymentResult;
import com.simpleshop.payment.api.RefundRequest;
import com.simpleshop.payment.entity.PaymentRefund;
import com.simpleshop.payment.service.GatewayRefund;
import com.simpleshop.payment.config.AlipayProperties;
import com.simpleshop.payment.service.ChannelGateway;

/**
 * 支付宝沙箱网关：签名、验签、收银台链接全部交给官方 SDK，本类只做「翻译」。
 *
 * <p>电脑网站支付（{@code alipay.trade.page.pay}）不需要服务端调用：SDK 签好名拼出 URL，
 * 浏览器跳过去就是收银台。所以 {@code charge} 返回 {@link com.simpleshop.payment.api.PaymentStatus#PENDING}
 * 而不是 SUCCEEDED——钱还没付，订单必须停在待支付，等异步通知来推进。
 *
 * <p>幂等靠 {@code out_trade_no = orderNo}：同一订单重复点支付时支付宝会拒绝重复下单，
 * 而不是开出第二笔交易。金额一律取自 {@link PaymentRequest}（订单算好的总额），
 * 不从请求体取，避免改价。
 *
 * <p>{@code @Order(1)} 让它在渠道选择里排在 Mock 之前：{@code PaymentService} 取第一个
 * {@code supports} 命中的网关，没有这个顺序，支付宝可能被恒真的 Mock 抢走，表现为
 * 「点了支付宝直接成功」，极难排查。
 *
 * <p>时间戳不用管：SDK 内部固定按 GMT+8 生成，即使 JVM 跑在 UTC 也不会差 8 小时。
 */
@Component
@Order(1)
@ConditionalOnProperty(prefix = "simple-shop.payment.alipay", name = "enabled", havingValue = "true")
public class AlipaySandboxGateway implements ChannelGateway {

    static final String PRODUCT_CODE = "FAST_INSTANT_TRADE_PAY";

    private static final String CHARSET = "utf-8";
    private static final String FORMAT = "json";

    private static final Logger log = LoggerFactory.getLogger(AlipaySandboxGateway.class);

    private final AlipayProperties properties;
    private final DefaultAlipayClient client;

    public AlipaySandboxGateway(AlipayProperties properties) {
        this.properties = properties;
        requireConfigured(properties);
        requireUsablePrivateKey(properties.getPrivateKey(), signType());

        DefaultAlipayClient built;
        try {
            built = new DefaultAlipayClient(
                    properties.getGatewayUrl().trim(),
                    properties.getAppId().trim(),
                    key(properties.getPrivateKey()),
                    FORMAT,
                    CHARSET,
                    key(properties.getAlipayPublicKey()),
                    signType());
        } catch (RuntimeException exception) {
            // 构造失败最常见的原因是密钥不是裸 base64（粘了 PEM 头以外的内容、或换行没清干净）。
            throw new IllegalStateException(
                    "failed to build alipay client, check ALIPAY_PRIVATE_KEY / ALIPAY_PUBLIC_KEY "
                            + "(bare base64 of PKCS8 / X509, single line)", exception);
        }
        this.client = built;

        log.info("alipay sandbox gateway enabled: appId={}, gateway={}",
                properties.getAppId(), properties.getGatewayUrl());
        // 把两个地址打出来：收不到回调时，第一个要核对的就是它们（控制台配的不管用）
        log.info("alipay notify url = {}, return url base = {}",
                properties.getNotifyUrl().trim(), properties.getReturnUrlBase().trim());
    }

    @Override
    public boolean supports(PaymentChannel channel) {
        return channel == PaymentChannel.ALIPAY;
    }

    @Override
    public PaymentResult charge(PaymentRequest request) {
        AlipayTradePagePayModel model = new AlipayTradePagePayModel();
        model.setOutTradeNo(request.orderNo());
        model.setTotalAmount(request.amount().toPlainString());
        model.setSubject("订单 " + request.orderNo());
        model.setProductCode(PRODUCT_CODE);

        AlipayTradePagePayRequest alipayRequest = new AlipayTradePagePayRequest();
        // 这里的 notify_url 才是真正的回调地址：控制台的「应用网关/授权回调」对收单交易不生效。
        // 必须 trim——.env 里手改的值经常带尾部空格或换行，带上去支付宝就投递不到。
        alipayRequest.setNotifyUrl(properties.getNotifyUrl().trim());
        alipayRequest.setReturnUrl(returnUrlFor(request.orderId()));
        alipayRequest.setBizModel(model);

        String url;
        try {
            AlipayTradePagePayResponse response = client.pageExecute(alipayRequest, "GET");
            url = response.getBody();
        } catch (AlipayApiException exception) {
            // pageExecute 不联网，失败基本等于凭据或配置有问题，属于服务端错误而非「这次没付成功」。
            throw new IllegalStateException("failed to build alipay page pay url", exception);
        }
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("alipay returned an empty page pay url");
        }

        log.info("alipay page pay prepared: orderNo={}, amount={}", request.orderNo(), request.amount());
        return PaymentResult.pending(PaymentChannel.ALIPAY, url);
    }

    /**
     * 退款：同步调用 {@code alipay.trade.refund}，成功才返回回执。
     *
     * <p>{@code out_request_no} 用我方流水 ID：支付宝按它做幂等，同一次退款重试不会退第二笔。
     * 沙箱下这个接口是同步返回的，所以这里直接给出结果；真实生产如果遇到异步退款的场景，
     * 需要再加查询或通知回写（流水已有 PENDING / FAILED 状态可用）。
     */
    @Override
    public GatewayRefund refund(RefundRequest request, String outRequestNo) {
        AlipayTradeRefundModel model = new AlipayTradeRefundModel();
        model.setOutTradeNo(request.orderNo());
        model.setRefundAmount(request.amount().toPlainString());
        model.setOutRequestNo(outRequestNo);
        model.setRefundReason(refundReason(request.reason()));

        AlipayTradeRefundRequest alipayRequest = new AlipayTradeRefundRequest();
        alipayRequest.setBizModel(model);

        AlipayTradeRefundResponse response;
        try {
            response = client.execute(alipayRequest);
        } catch (AlipayApiException exception) {
            log.error("alipay refund call failed: orderNo={} outRequestNo={}",
                    request.orderNo(), outRequestNo, exception);
            throw new BusinessException(ErrorCode.REFUND_FAILED,
                    "alipay refund call failed for order " + request.orderNo());
        }

        if (!response.isSuccess()) {
            log.error("alipay refund rejected: orderNo={} outRequestNo={} code={} subCode={} subMsg={}",
                    request.orderNo(), outRequestNo, response.getCode(),
                    response.getSubCode(), response.getSubMsg());
            throw new BusinessException(ErrorCode.REFUND_FAILED,
                    "alipay refund rejected: " + response.getSubCode());
        }

        log.info("alipay refund accepted: orderNo={} outRequestNo={} refundFee={}",
                request.orderNo(), outRequestNo, response.getRefundFee());
        // fund_change=N：接口受理了但资金没当场变动（多为退到银行卡等异步场景）。
        // 我们仍记为已退款——对用户来说「受理成功」就是退款中；这里留一条 warn 便于对账时解释。
        if (!"Y".equalsIgnoreCase(response.getFundChange())) {
            log.warn("alipay refund accepted but funds not changed in this call "
                    + "(async or pending): orderNo={} outRequestNo={} fundChange={}",
                    request.orderNo(), outRequestNo, response.getFundChange());
        }
        return new GatewayRefund(outRequestNo, DatabaseTimeProvider.utcNow());
    }

    /** 原因要翻成人能看懂的中文：它会出现在支付宝的退款记录里。 */
    private static String refundReason(String reason) {
        if (PaymentRefund.REASON_ORDER_CANCEL.equals(reason)) {
            return "订单取消退款";
        }
        if (PaymentRefund.REASON_AFTERSALE.equals(reason)) {
            return "售后退款";
        }
        return reason;
    }

    /** 异步通知验签（T5 使用）；签名缺失、被篡改、密钥不对都返回 false，不向回调抛异常。 */
    public boolean verifyNotify(Map<String, String> params) {
        try {
            // SDK 的 rsaCheckV1 会就地删除入参里的 sign / sign_type：
            // 传不可变 Map 会抛 UnsupportedOperationException，传调用方的 Map 又会把它改掉。
            return AlipaySignature.rsaCheckV1(
                    new HashMap<>(params), key(properties.getAlipayPublicKey()), CHARSET, signType());
        } catch (AlipayApiException exception) {
            log.warn("alipay notify signature check failed: {}", exception.getMessage());
            return false;
        }
    }

    /**
     * 回跳到该订单的详情页并带 {@code returned=1}：前端据此进入「确认支付结果中」并轮询。
     *
     * <p>这里是**唯一**产生 {@code returned=1} 的地方；改参数名要同步改
     * {@code OrderDetail.vue}，否则用户永远停在待支付页面。
     */
    private String returnUrlFor(String orderId) {
        String base = properties.getReturnUrlBase().trim();
        return (base.endsWith("/") ? base + orderId : base + "/" + orderId) + "?returned=1";
    }

    private String signType() {
        String type = properties.getSignType();
        return type == null || type.isBlank() ? "RSA2" : type.trim();
    }

    /** SDK 只接受裸 base64；允许从控制台直接粘贴带 PEM 头、带换行的密钥。 */
    private static String key(String value) {
        return value.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
    }

    /**
     * 一次性列出所有缺失的配置项，而不是撞到第一个就抛。
     *
     * <p>这些值只走环境变量，缺一个就起不来（不静默降级成 Mock）；
     * 报错里同时给环境变量名与配置键，省得再去翻 application.yml 对名字。
     */
    private static void requireConfigured(AlipayProperties properties) {
        List<String> missing = new ArrayList<>();
        collectMissing(missing, properties.getAppId(), "ALIPAY_APP_ID", "app-id");
        collectMissing(missing, properties.getPrivateKey(), "ALIPAY_PRIVATE_KEY", "private-key");
        collectMissing(missing, properties.getAlipayPublicKey(),
                "ALIPAY_PUBLIC_KEY", "alipay-public-key");
        collectMissing(missing, properties.getNotifyUrl(), "ALIPAY_NOTIFY_URL", "notify-url");
        collectMissing(missing, properties.getReturnUrlBase(),
                "ALIPAY_RETURN_URL_BASE", "return-url-base");
        collectMissing(missing, properties.getGatewayUrl(), "ALIPAY_GATEWAY_URL", "gateway-url");
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "alipay is enabled (ALIPAY_ENABLED=true) but required configuration is missing: "
                            + String.join(", ", missing)
                            + " — 要么补全，要么把 ALIPAY_ENABLED 改回 false 走 Mock");
        }
    }

    /**
     * 启动自检：拿私钥签一段探针内容。
     *
     * <p>SDK 的 {@code DefaultAlipayClient} 构造器不校验密钥，坏密钥要等到第一次点支付才炸——
     * 那时用户看到的是 500，日志里只有一句 {@code AlipayApiException}。
     * 这里用 SDK 自己的签名函数试一次，把问题提前到启动阶段。
     */
    private static void requireUsablePrivateKey(String privateKey, String signType) {
        try {
            AlipaySignature.rsaSign("{}", key(privateKey), CHARSET, signType);
        } catch (AlipayApiException exception) {
            throw new IllegalStateException(
                    "ALIPAY_PRIVATE_KEY is not a usable RSA private key "
                            + "(expect PKCS8 base64, single line, no PEM header)", exception);
        }
    }

    private static void collectMissing(
            List<String> missing, String value, String envName, String key) {
        if (value == null || value.isBlank()) {
            missing.add(envName + " (simple-shop.payment.alipay." + key + ")");
        }
    }
}
