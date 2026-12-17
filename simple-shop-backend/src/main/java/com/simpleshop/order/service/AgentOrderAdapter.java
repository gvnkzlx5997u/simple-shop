package com.simpleshop.order.service;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.common.audit.OperationLogService;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.order.api.AgentOrderLine;
import com.simpleshop.order.api.AgentOrderPort;
import com.simpleshop.order.api.AgentOrderRequest;
import com.simpleshop.order.api.AgentOrderSummary;
import com.simpleshop.order.api.AgentReceiver;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderLine;
import com.simpleshop.order.entity.ReceiverSnapshot;
import com.simpleshop.order.repository.OrderRepository;
import com.simpleshop.order.support.OrderNoGenerator;

/**
 * 智能体下单端口实现：复用订单实体的智能体落单入口，状态与金额规则都留在订单域。
 *
 * <p>账号与收货快照由调用方给定（按手机号定位/自动注册的买家账号；shipping_address 或
 * 默认地址或占位快照），这里不再固定挂系统账号。库存「下单即扣」由 agent 侧组件在
 * 同一事务里先完成，这里只记下扣减时点，订单后续被取消或超时时由既有回补逻辑处理。
 */
@Component
public class AgentOrderAdapter implements AgentOrderPort {

    private final OrderRepository orders;
    private final OrderNoGenerator orderNumbers;
    private final OperationLogService audit;

    public AgentOrderAdapter(
            OrderRepository orders,
            OrderNoGenerator orderNumbers,
            OperationLogService audit) {
        this.orders = orders;
        this.orderNumbers = orderNumbers;
        this.audit = audit;
    }

    @Override
    @Transactional
    public AgentOrderSummary placeAgentOrder(AgentOrderRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("agent order request is required");
        }
        AgentReceiver receiverValue = request.receiver();
        if (receiverValue == null) {
            throw new IllegalArgumentException("agent order receiver is required");
        }
        ReceiverSnapshot receiver = new ReceiverSnapshot(
                receiverValue.name(), receiverValue.phone(), receiverValue.address());

        List<OrderLine> lines = request.lines() == null
                ? List.of()
                : request.lines().stream()
                        .map(AgentOrderAdapter::toOrderLine)
                        .toList();
        Order order = Order.placeForAgent(
                orderNumbers.next(),
                request.buyerId(),
                receiver,
                lines,
                request.checkoutSessionId(),
                request.agentBuyerRef());
        order.markStockDeductedAt(DatabaseTimeProvider.utcNow());
        orders.saveAndFlush(order);
        audit.log(OperationLogService.CREATE_ORDER,
                OperationLogService.TARGET_ORDER, order.getId());
        return summary(order);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AgentOrderSummary> findByCheckoutSessionId(String checkoutSessionId) {
        if (checkoutSessionId == null || checkoutSessionId.isBlank()) {
            return Optional.empty();
        }
        return orders.findByCheckoutSessionId(checkoutSessionId.trim()).map(AgentOrderAdapter::summary);
    }

    private static OrderLine toOrderLine(AgentOrderLine line) {
        if (line == null) {
            throw new IllegalArgumentException("agent order line must not be null");
        }
        return new OrderLine(
                line.skuId(), line.goodsName(), line.specText(), line.unitPrice(), line.quantity());
    }

    private static AgentOrderSummary summary(Order order) {
        return new AgentOrderSummary(order.getId(), order.getOrderNo(), order.getTotalAmount());
    }
}
