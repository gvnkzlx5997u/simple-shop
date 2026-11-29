package com.simpleshop.aftersale;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.order.entity.Order;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.payment.api.PaymentPort;
import com.simpleshop.payment.entity.PaymentRefund;
import com.simpleshop.payment.entity.RefundStatus;
import com.simpleshop.payment.repository.PaymentRefundRepository;

/**
 * 售后退款真退（D2-DEC-2）：售后完成时既落售后单，也落一条 {@code AFTERSALE} 退款流水。
 *
 * <p>关键不变量有两条：退款流水只记一条（幂等维度是售后单），
 * 且售后退款**不能**进取消退款的合计——否则订单详情的「已退款」会与售后单自身聚合重复计数。
 */
class AftersaleRefundLedgerTest extends AftersaleTestSupport {

    @Autowired
    private PaymentRefundRepository refunds;

    @Autowired
    private PaymentPort payments;

    @Test
    @DisplayName("完成仅退款：落一条 AFTERSALE 流水，金额与渠道来自订单")
    void completingRefundWritesLedger() throws Exception {
        BuyerAccount buyer = createBuyer();
        String buyerToken = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Order order = completedOrder(buyer);
        String aftersaleId = applyAndGetId(buyerToken, order, "仅退款", "商品有问题。", List.of());

        assertApiCode(complete(sellerToken(), aftersaleId, "REFUND_ONLY"), 0);

        flushAndClear();
        var ledger = refunds.findByOrderIdOrderByRefundedAtDesc(order.getId());
        assertThat(ledger).hasSize(1);

        PaymentRefund refund = ledger.get(0);
        assertThat(refund.getReason()).isEqualTo(PaymentRefund.REASON_AFTERSALE);
        assertThat(refund.getRefId()).isEqualTo(aftersaleId);
        assertThat(refund.getAmount()).isEqualByComparingTo(order.getTotalAmount());
        assertThat(refund.getChannel()).isEqualTo(PaymentChannel.ALIPAY);
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(refund.getGatewayRefundNo()).isNotBlank();
    }

    @Test
    @DisplayName("售后退款不计入取消退款口径：订单详情的「已退款」由售后单自己算")
    void aftersaleRefundIsExcludedFromCancelTotal() throws Exception {
        BuyerAccount buyer = createBuyer();
        String buyerToken = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Order order = completedOrder(buyer);
        String aftersaleId = applyAndGetId(buyerToken, order, "仅退款", "商品有问题。", List.of());

        complete(sellerToken(), aftersaleId, "REFUND_ONLY");
        flushAndClear();

        // 只统计 ORDER_CANCEL，所以这里是 0；订单详情的「已退款」= 0 + 售后单金额
        assertThat(payments.refundedTotal(order.getId())).isZero();
    }

    @Test
    @DisplayName("换货不退款：不产生流水")
    void exchangeWritesNoLedger() throws Exception {
        BuyerAccount buyer = createBuyer();
        String buyerToken = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Order order = completedOrder(buyer);
        String aftersaleId = applyAndGetId(buyerToken, order, "换货", "尺寸不合适。", List.of());

        assertApiCode(complete(sellerToken(), aftersaleId, "EXCHANGE"), 0);

        flushAndClear();
        assertThat(refunds.findByOrderIdOrderByRefundedAtDesc(order.getId())).isEmpty();
    }

    @Test
    @DisplayName("同一订单项第二笔退款被拒：仍只有一条流水")
    void duplicateRefundKeepsSingleLedger() throws Exception {
        BuyerAccount buyer = createBuyer();
        String buyerToken = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Order order = completedOrder(buyer);

        String first = applyAndGetId(buyerToken, order, "仅退款", "第一次。", List.of());
        assertApiCode(complete(sellerToken(), first, "REFUND_ONLY"), 0);

        String second = applyAndGetId(buyerToken, order, "仅退款", "第二次。", List.of());
        assertApiCode(complete(sellerToken(), second, "REFUND_ONLY"), 81004);

        flushAndClear();
        var ledger = refunds.findByOrderIdOrderByRefundedAtDesc(order.getId());
        assertThat(ledger).hasSize(1);
        assertThat(ledger.get(0).getRefId()).isEqualTo(first);
    }
}
