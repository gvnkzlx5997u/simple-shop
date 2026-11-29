package com.simpleshop.payment.controller;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentSucceededEvent;
import com.simpleshop.payment.config.AlipayProperties;
import com.simpleshop.payment.service.gateway.AlipaySandboxGateway;

/**
 * 支付宝异步通知入口。
 *
 * <p>三条与普通接口不同的规矩：
 *
 * <ul>
 *   <li><b>不套 {@code {code,message,data}} 外壳</b>，返回纯文本 {@code success} / {@code failure}，
 *       这是支付宝的协议；项目没有全局 ResponseBodyAdvice，直接返回 String 即可。</li>
 *   <li><b>不走鉴权</b>：路径在 {@code /api/payments/**}，不在 buyer/seller 拦截器范围内。</li>
 *   <li><b>必须验签</b>：这是唯一一个「谁都能 POST 进来、且会改订单状态」的入口。</li>
 * </ul>
 *
 * <p>本类只做验签与协议翻译，**不判断订单**：金额比对、幂等、状态推进都在 order 侧的监听器里。
 * 监听器抛异常时回 {@code failure} 让支付宝重试（监听器是幂等的），
 * 但「订单已取消」「金额不符」这类永久性问题不回 failure——重试一万次也不会变好，只会拖到超时。
 */
@RestController
@ConditionalOnProperty(prefix = "simple-shop.payment.alipay", name = "enabled", havingValue = "true")
public class AlipayNotifyController {

    static final String SUCCESS = "success";
    static final String FAILURE = "failure";

    private static final String TRADE_SUCCESS = "TRADE_SUCCESS";
    private static final String TRADE_FINISHED = "TRADE_FINISHED";
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter NOTIFY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Logger log = LoggerFactory.getLogger(AlipayNotifyController.class);

    private final AlipayProperties properties;
    private final AlipaySandboxGateway gateway;
    private final ApplicationEventPublisher events;

    public AlipayNotifyController(
            AlipayProperties properties,
            AlipaySandboxGateway gateway,
            ApplicationEventPublisher events) {
        this.properties = properties;
        this.gateway = gateway;
        this.events = events;
    }

    @PostMapping(path = "/api/payments/alipay/notify", produces = MediaType.TEXT_PLAIN_VALUE)
    public String notify(@RequestParam MultiValueMap<String, String> form) {
        Map<String, String> params = firstValues(form);

        if (!gateway.verifyNotify(params)) {
            log.warn("alipay notify rejected: invalid signature, orderNo={}", params.get("out_trade_no"));
            return FAILURE;
        }
        if (!properties.getAppId().equals(params.get("app_id"))) {
            log.warn("alipay notify rejected: app_id mismatch, received={}", params.get("app_id"));
            return FAILURE;
        }

        String tradeStatus = params.get("trade_status");
        if (!TRADE_SUCCESS.equals(tradeStatus) && !TRADE_FINISHED.equals(tradeStatus)) {
            // WAIT_BUYER_PAY / TRADE_CLOSED 不需要推进订单，回 success 让支付宝别再发。
            log.info("alipay notify ignored: tradeStatus={} orderNo={}",
                    tradeStatus, params.get("out_trade_no"));
            return SUCCESS;
        }

        try {
            events.publishEvent(toEvent(params));
        } catch (RuntimeException exception) {
            // 参数畸形或订单侧落库失败：回 failure 让支付宝重试；监听器幂等，重复通知不会重复改状态。
            log.error("alipay notify handling failed: orderNo={}", params.get("out_trade_no"), exception);
            return FAILURE;
        }

        log.info("alipay notify accepted: orderNo={} amount={} tradeNo={}",
                params.get("out_trade_no"), params.get("total_amount"), params.get("trade_no"));
        return SUCCESS;
    }

    private PaymentSucceededEvent toEvent(Map<String, String> params) {
        return new PaymentSucceededEvent(
                params.get("out_trade_no"),
                new BigDecimal(params.get("total_amount")),
                PaymentChannel.ALIPAY,
                params.get("trade_no"),
                paidAt(params.get("gmt_payment")));
    }

    /** 通知里的 {@code gmt_payment} 是北京时间；库里与接口统一 UTC，在这里换一次。 */
    private static LocalDateTime paidAt(String gmtPayment) {
        if (gmtPayment == null || gmtPayment.isBlank()) {
            return DatabaseTimeProvider.utcNow();
        }
        return LocalDateTime.parse(gmtPayment.trim(), NOTIFY_TIME)
                .atZone(BEIJING)
                .withZoneSameInstant(ZoneOffset.UTC)
                .toLocalDateTime();
    }

    private static Map<String, String> firstValues(MultiValueMap<String, String> form) {
        Map<String, String> params = new HashMap<>();
        form.forEach((key, values) -> params.put(key, values == null || values.isEmpty()
                ? null
                : values.get(0)));
        return params;
    }
}
