package com.simpleshop.payment.service.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TimeZone;

import com.alipay.api.internal.util.AlipaySignature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentRequest;
import com.simpleshop.payment.api.PaymentResult;
import com.simpleshop.payment.api.PaymentStatus;
import com.simpleshop.payment.api.RefundRequest;
import com.simpleshop.payment.config.AlipayProperties;
import com.simpleshop.payment.testing.AlipayTestFixture;

class AlipaySandboxGatewayTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final PaymentRequest REQUEST = new PaymentRequest(
            "ORD-1", "SO20261129001", new BigDecimal("12.34"), PaymentChannel.ALIPAY);

    private final AlipayProperties properties = AlipayTestFixture.properties();
    private final AlipaySandboxGateway gateway = new AlipaySandboxGateway(properties);

    @Test
    @DisplayName("只声明支持 ALIPAY 渠道")
    void onlyClaimsAlipay() {
        assertThat(gateway.supports(PaymentChannel.ALIPAY)).isTrue();
        assertThat(gateway.supports(PaymentChannel.WECHAT)).isFalse();
        assertThat(gateway.supports(PaymentChannel.BANK_CARD)).isFalse();
        assertThat(gateway.supports(PaymentChannel.CREDIT_CARD)).isFalse();
    }

    @Test
    @DisplayName("发起支付：返回 PENDING 与带签名的跳转地址，金额与订单号进 biz_content")
    void chargeReturnsPayUrl() throws Exception {
        PaymentResult result = gateway.charge(REQUEST);

        assertThat(result.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(result.channel()).isEqualTo(PaymentChannel.ALIPAY);
        assertThat(result.paidAt()).isNull();
        assertThat(result.redirectUrl()).startsWith(AlipayTestFixture.GATEWAY + "?");

        Map<String, String> params = queryOf(result.redirectUrl());
        assertThat(params.get("app_id")).isEqualTo(AlipayTestFixture.APP_ID);
        assertThat(params.get("method")).isEqualTo("alipay.trade.page.pay");
        assertThat(params.get("notify_url")).isEqualTo(AlipayTestFixture.NOTIFY_URL);
        assertThat(params.get("return_url")).isEqualTo(AlipayTestFixture.RETURN_URL);
        assertThat(params.get("sign")).isNotBlank();

        JsonNode biz = JSON.readTree(params.get("biz_content"));
        assertThat(biz.get("out_trade_no").asText()).isEqualTo("SO20261129001");
        assertThat(biz.get("total_amount").asText()).isEqualTo("12.34");
        assertThat(biz.get("product_code").asText()).isEqualTo(AlipaySandboxGateway.PRODUCT_CODE);
    }

    @Test
    @DisplayName("return_url 指向订单详情并带 returned=1，尾斜杠不产生双斜杠")
    void returnUrlHasFlag() {
        assertThat(queryOf(gateway.charge(REQUEST).redirectUrl()).get("return_url"))
                .isEqualTo(AlipayTestFixture.RETURN_URL);

        // 配置里多写一个尾斜杠也不能出现 //orderId
        AlipayProperties withSlash = AlipayTestFixture.properties();
        withSlash.setReturnUrlBase(AlipayTestFixture.RETURN_URL_BASE + "/");

        assertThat(queryOf(new AlipaySandboxGateway(withSlash).charge(REQUEST).redirectUrl())
                .get("return_url"))
                .isEqualTo(AlipayTestFixture.RETURN_URL);
    }

    /** 应用与容器都跑在 UTC；支付宝要的是北京时间，这条守住「不会差 8 小时」。 */
    @Test
    @DisplayName("timestamp 使用北京时间，不受 JVM 默认时区影响")
    void chargeUsesBeijingTime() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

            String timestamp = queryOf(gateway.charge(REQUEST).redirectUrl()).get("timestamp");
            LocalDateTime sent = LocalDateTime.parse(timestamp, TIMESTAMP);
            LocalDateTime beijingNow = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));

            assertThat(Duration.between(sent, beijingNow).abs()).isLessThan(Duration.ofMinutes(5));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    @DisplayName("启动校验一次列出所有缺失配置")
    void failsOnMissingSettings() {
        AlipayProperties incomplete = AlipayTestFixture.properties();
        incomplete.setNotifyUrl("");
        incomplete.setPrivateKey("");
        incomplete.setReturnUrlBase("");

        // 一次列全：改一个重启一次是最浪费时间的调试方式
        assertThatThrownBy(() -> new AlipaySandboxGateway(incomplete))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ALIPAY_PRIVATE_KEY (simple-shop.payment.alipay.private-key)")
                .hasMessageContaining("ALIPAY_NOTIFY_URL (simple-shop.payment.alipay.notify-url)")
                .hasMessageContaining("ALIPAY_RETURN_URL_BASE (simple-shop.payment.alipay.return-url-base)")
                .hasMessageNotContaining("ALIPAY_APP_ID");
    }

    @Test
    @DisplayName("私钥格式不可用时启动失败")
    void failsOnBadKeyFormat() {
        AlipayProperties brokenKey = AlipayTestFixture.properties();
        brokenKey.setPrivateKey("-----BEGIN PRIVATE KEY-----\nnot-a-real-key\n-----END PRIVATE KEY-----");

        assertThatThrownBy(() -> new AlipaySandboxGateway(brokenKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ALIPAY_PRIVATE_KEY");
    }

    /**
     * 渠道不可达时按 {@code REFUND_FAILED} 抛出，绝不返回一个「退成功」的假回执。
     *
     * <p>用本机一个必然拒绝连接的端口模拟网关故障：离线、快、结果确定。
     * 真实的退款调用只能对沙箱验证，不放进单元测试。
     */
    @Test
    @DisplayName("网关不可达时退款抛 REFUND_FAILED，不返回假回执")
    void refundFailsOnGatewayError() {
        AlipayProperties unreachable = AlipayTestFixture.properties();
        unreachable.setGatewayUrl("http://127.0.0.1:9/gateway.do");
        AlipaySandboxGateway offline = new AlipaySandboxGateway(unreachable);

        RefundRequest request = new RefundRequest(
                "ORD-1", "SO20261129001", new BigDecimal("12.34"),
                PaymentChannel.ALIPAY, "ORDER_CANCEL", "ORD-1");

        assertThatThrownBy(() -> offline.refund(request, "RF-1"))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.REFUND_FAILED);
    }

    @Test
    @DisplayName("SDK 签名的通知验签通过，篡改后不通过")
    void verifyAcceptsPayload() throws Exception {
        Map<String, String> notify = new LinkedHashMap<>();
        notify.put("out_trade_no", "SO20261129001");
        notify.put("total_amount", "12.34");
        notify.put("trade_status", "TRADE_SUCCESS");
        notify.put("sign", AlipaySignature.rsaSign(
                AlipaySignature.getSignCheckContentV1(notify),
                AlipayTestFixture.privateKeyBase64(), "utf-8", "RSA2"));
        notify.put("sign_type", "RSA2");

        assertThat(gateway.verifyNotify(notify)).isTrue();

        notify.put("total_amount", "0.01");
        assertThat(gateway.verifyNotify(notify)).isFalse();
    }

    @Test
    @DisplayName("没有签名的通知验签失败")
    void verifyRejectsNoSignature() {
        assertThat(gateway.verifyNotify(Map.of("out_trade_no", "SO20261129001"))).isFalse();
    }

    /** 解析 URL 查询串，按表单规则解码（{@code +} 还原成空格）。 */
    private static Map<String, String> queryOf(String url) {
        String query = url.substring(url.indexOf('?') + 1);
        Map<String, String> params = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            int split = pair.indexOf('=');
            params.put(
                    URLDecoder.decode(pair.substring(0, split), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(split + 1), StandardCharsets.UTF_8));
        }
        return params;
    }
}
