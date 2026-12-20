package com.simpleshop.order.service;

import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.order.api.AgentOrderToolData;
import com.simpleshop.order.api.AgentOrderToolItem;
import com.simpleshop.order.api.AgentOrderToolPort;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.enums.OrderSource;
import com.simpleshop.order.repository.OrderRepository;

/**
 * 商家智能体订单查询端口实现（订单域内）：按订单号读订单与明细快照。
 *
 * <p>只投影 {@code source = AGENT} 的订单；明细在事务内读懒加载集合，读完即出参，
 * 不把实体带出领域。
 */
@Component
public class AgentOrderToolAdapter implements AgentOrderToolPort {

    private final OrderRepository orders;

    public AgentOrderToolAdapter(OrderRepository orders) {
        this.orders = orders;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AgentOrderToolData> findAgentOrder(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            return Optional.empty();
        }
        return orders.findByOrderNo(orderNo.trim())
                .filter(order -> order.getSource() == OrderSource.AGENT)
                .map(AgentOrderToolAdapter::snapshot);
    }

    private static AgentOrderToolData snapshot(Order order) {
        return new AgentOrderToolData(
                order.getId(),
                order.getOrderNo(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreateAt(),
                order.getPaidAt(),
                order.getCarrier(),
                order.getTrackingNo(),
                order.getLogisticsRemark(),
                order.getItems().stream()
                        .map(item -> new AgentOrderToolItem(
                                item.getId(),
                                item.getSkuId(),
                                item.getGoodsName(),
                                item.getSkuSpec(),
                                item.getUnitPrice(),
                                item.getQuantity()))
                        .toList());
    }
}
