package com.simpleshop.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.alipay.api.AlipayApiException;
import com.alipay.api.internal.util.AlipaySignature;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import com.simpleshop.payment.api.PaymentSucceededEvent;
import com.simpleshop.payment.config.AlipayProperties;
import com.simpleshop.payment.service.gateway.AlipaySandboxGateway;
import com.simpleshop.payment.testing.AlipayTestFixture;

/**
 * 通知入口的协议行为：验签、商户校验、状态过滤、异常回 failure。
 *
 * <p>不启 Spring 上下文：这里验证的是「参数进来之后做什么」，路由与鉴权排除靠部署时的探测覆盖。
 */
class AlipayNotifyControllerTest {

    private final List<Object> published = new ArrayList<>();
    private final AlipayProperties properties = AlipayTestFixture.properties();
    private final AlipaySandboxGateway gateway = new AlipaySandboxGateway(properties);

    private AlipayNotifyController controller() {
        return controller(published::add);
    }

    private AlipayNotifyController controller(ApplicationEventPublisher publisher) {
        return new AlipayNotifyController(properties, gateway, publisher);
    }

    @Test
    @DisplayName("验签通过的成功通知：回 success 并发布支付成功事件")
    void acceptsSignedPaidNotification() throws Exception {
        String response = controller().notify(form(signed(notify("12.34", "TRADE_SUCCESS"))));

        assertThat(response).isEqualTo("success");
        assertThat(published).hasSize(1);

        PaymentSucceededEvent event = (PaymentSucceededEvent) published.get(0);
        assertThat(event.orderNo()).isEqualTo("SO20261129001");
        assertThat(event.amount()).isEqualByComparingTo("12.34");
        assertThat(event.tradeNo()).isEqualTo("2026112922001400000001");
        // 通知里的 gmt_payment 是北京时间，事件必须换算成 UTC
        assertThat(event.paidAt()).isEqualTo(LocalDateTime.parse("2026-11-29T04:30:00"));
    }

    @Test
    @DisplayName("金额被篡改：验签失败回 failure，不发布事件")
    void rejectsTamperedPayload() throws Exception {
        Map<String, String> params = signed(notify("12.34", "TRADE_SUCCESS"));
        params.put("total_amount", "0.01");

        assertThat(controller().notify(form(params))).isEqualTo("failure");
        assertThat(published).isEmpty();
    }

    @Test
    @DisplayName("签名有效但 app_id 不是本商户：拒绝")
    void rejectsAppIdMismatch() throws Exception {
        Map<String, String> params = notify("12.34", "TRADE_SUCCESS");
        params.put("app_id", "2021999999999999");
        // 签名对得上，但商户不是我们：仍然拒绝
        Map<String, String> signed = signed(params);

        assertThat(controller().notify(form(signed))).isEqualTo("failure");
        assertThat(published).isEmpty();
    }

    @Test
    @DisplayName("非成功状态通知：回 success 但不发布事件")
    void ignoresNonPaidNotify() throws Exception {
        String response = controller().notify(form(signed(notify("12.34", "WAIT_BUYER_PAY"))));

        // 回 success 让支付宝别再发，但不产生事件
        assertThat(response).isEqualTo("success");
        assertThat(published).isEmpty();
    }

    @Test
    @DisplayName("监听器异常：回 failure")
    void returnsFailureWhenListenerFails() throws Exception {
        AlipayNotifyController failing = controller(event -> {
            throw new IllegalStateException("db is down");
        });

        assertThat(failing.notify(form(signed(notify("12.34", "TRADE_SUCCESS")))))
                .isEqualTo("failure");
    }

    @Test
    @DisplayName("金额格式异常：回 failure，不发布事件")
    void returnsFailureOnMalformedAmount() throws Exception {
        Map<String, String> params = notify("12.34", "TRADE_SUCCESS");
        params.put("total_amount", "not-a-number");

        assertThat(controller().notify(form(signed(params)))).isEqualTo("failure");
        assertThat(published).isEmpty();
    }

    private static Map<String, String> notify(String amount, String tradeStatus) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", AlipayTestFixture.APP_ID);
        params.put("out_trade_no", "SO20261129001");
        params.put("total_amount", amount);
        params.put("trade_status", tradeStatus);
        params.put("trade_no", "2026112922001400000001");
        params.put("gmt_payment", "2026-11-29 12:30:00");
        return params;
    }

    /** 按支付宝通知的规则签名：待签名串不含 sign 与 sign_type。 */
    private static Map<String, String> signed(Map<String, String> params) throws AlipayApiException {
        params.put("sign", AlipaySignature.rsaSign(
                AlipaySignature.getSignCheckContentV1(params),
                AlipayTestFixture.privateKeyBase64(), "utf-8", "RSA2"));
        params.put("sign_type", "RSA2");
        return params;
    }

    private static MultiValueMap<String, String> form(Map<String, String> params) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        params.forEach(form::add);
        return form;
    }
}
