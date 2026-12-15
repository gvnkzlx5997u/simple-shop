package com.simpleshop.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentRequest;
import com.simpleshop.payment.api.PaymentResult;
import com.simpleshop.payment.api.PaymentStatus;
import com.simpleshop.payment.repository.PaymentRefundRepository;
import com.simpleshop.payment.service.gateway.AlipaySandboxGateway;
import com.simpleshop.payment.testing.AlipayTestFixture;

/**
 * 渠道选择的优先级：真实网关必须先于 Mock 命中，否则「点支付宝直接成功」。
 *
 * <p>Spring 注入 {@code List<ChannelGateway>} 时按 {@code @Order} 排序，这里用同一个排序器
 * 复现，避免为了验证一行注解去起整个 Spring 上下文。
 */
class PaymentGatewaySelectionTest {

    private final PaymentRefundRepository refunds = mock(PaymentRefundRepository.class);
    private final MockPaymentGateway mockGateway = new MockPaymentGateway(new AppProperties());
    private final AlipaySandboxGateway alipayGateway =
            new AlipaySandboxGateway(AlipayTestFixture.properties());

    @Test
    @DisplayName("支付宝渠道优先命中真实网关，其余渠道仍走 Mock")
    void alipayPrefersGateway() {
        List<ChannelGateway> gateways = new ArrayList<>(List.of(mockGateway, alipayGateway));
        AnnotationAwareOrderComparator.sort(gateways);
        PaymentService payments = new PaymentService(gateways, refunds);

        PaymentResult alipay = payments.charge(request(PaymentChannel.ALIPAY));
        assertThat(alipay.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(alipay.redirectUrl()).startsWith(AlipayTestFixture.GATEWAY);

        // 其余三个渠道仍由 Mock 兜底：演示能点通，前端不必隐藏选项
        PaymentResult wechat = payments.charge(request(PaymentChannel.WECHAT));
        assertThat(wechat.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(wechat.reference()).startsWith("MOCK-");
    }

    @Test
    @DisplayName("只有 Mock 时支付宝仍由 Mock 成功")
    void mockAloneKeepsD1Behaviour() {
        PaymentService payments = new PaymentService(List.of(mockGateway), refunds);

        assertThat(payments.charge(request(PaymentChannel.ALIPAY)).status())
                .isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    @DisplayName("无可用网关时拒绝支付，不伪造成功")
    void noGatewayRejects() {
        PaymentService payments = new PaymentService(List.of(), refunds);

        assertThatThrownBy(() -> payments.charge(request(PaymentChannel.ALIPAY)))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.PAYMENT_FAILED);
    }

    private static PaymentRequest request(PaymentChannel channel) {
        return new PaymentRequest("ORD-1", "SO20261129001", new BigDecimal("12.34"), channel);
    }
}
