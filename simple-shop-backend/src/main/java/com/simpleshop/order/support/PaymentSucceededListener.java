package com.simpleshop.order.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.common.audit.OperationLogService;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.enums.OrderStatus;
import com.simpleshop.order.repository.OrderRepository;
import com.simpleshop.payment.api.PaymentSucceededEvent;

/**
 * 真实渠道异步支付成功：把订单从待支付推进到已支付。
 *
 * <p>为什么由 order 监听而不是支付包直接改订单：payment 不能依赖任何业务包（ArchUnit 守门），
 * 「这笔钱到没到」是支付包的判断，「这单能不能算已支付」是订单的判断，两者用事件分开。
 *
 * <p>必须幂等：同一笔支付支付宝会重复通知，重试窗口以小时计。链条是
 * 「无锁快查 → 已支付直接返回 → 锁行 → 再判一次」，两次判断缺一不可：
 * 只有第一次会漏掉并发通知，只有第二次会在拿到锁前被超时任务改掉状态。
 *
 * <p>三类「不该改状态」的情况只记日志、不抛异常，也就是让回调回 {@code success}：
 * 订单不存在、金额不符、订单已取消。它们重试一万次也不会变好，
 * 回 {@code failure} 只会让支付宝反复重发并最终报警。<b>这些都需要人工跟进</b>，
 * 日志里带订单号与渠道流水号就是为了这件事。
 */
@Component
public class PaymentSucceededListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentSucceededListener.class);

    private final OrderRepository orders;
    private final OperationLogService audit;

    public PaymentSucceededListener(OrderRepository orders, OperationLogService audit) {
        this.orders = orders;
        this.audit = audit;
    }

    @EventListener
    @Transactional
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        Order found = orders.findByOrderNo(event.orderNo()).orElse(null);
        if (found == null) {
            log.error("payment succeeded for an unknown order: orderNo={} amount={} tradeNo={}",
                    event.orderNo(), event.amount(), event.tradeNo());
            return;
        }
        if (found.isPaid()) {
            // 重复通知的常态路径：已支付就什么都不做，也不重复写审计。
            return;
        }

        Order order = orders.findWithLockById(found.getId()).orElse(null);
        if (order == null) {
            log.error("order disappeared while applying payment: orderNo={} tradeNo={}",
                    event.orderNo(), event.tradeNo());
            return;
        }
        if (order.isPaid()) {
            return;
        }

        if (order.getStatus() == OrderStatus.CANCELED) {
            // D2-DEC-3：钱收了、订单已取消。自动退款不在本期范围，留给人工。
            log.error("payment succeeded after the order was canceled, manual refund required: "
                            + "orderNo={} amount={} tradeNo={}",
                    event.orderNo(), event.amount(), event.tradeNo());
            return;
        }
        if (order.getTotalAmount().compareTo(event.amount()) != 0) {
            log.error("payment amount mismatch, order untouched: orderNo={} orderAmount={} paidAmount={} tradeNo={}",
                    event.orderNo(), order.getTotalAmount(), event.amount(), event.tradeNo());
            return;
        }
        if (!order.canPay()) {
            log.error("payment succeeded for an order that cannot be paid: orderNo={} status={} tradeNo={}",
                    event.orderNo(), order.getStatus(), event.tradeNo());
            return;
        }

        order.pay(event.channel(), event.paidAt());
        orders.saveAndFlush(order);
        audit.log(OperationLogService.ORDER_PAY, OperationLogService.TARGET_ORDER, order.getId());
    }
}
