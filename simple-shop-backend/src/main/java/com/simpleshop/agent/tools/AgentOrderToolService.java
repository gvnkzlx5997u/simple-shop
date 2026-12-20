package com.simpleshop.agent.tools;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.simpleshop.aftersale.api.AgentAftersaleToolPort;
import com.simpleshop.aftersale.api.AgentAftersaleToolRow;
import com.simpleshop.aftersale.enums.AftersaleResult;
import com.simpleshop.aftersale.enums.AftersaleStatus;
import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.money.Cents;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.order.api.AgentOrderToolData;
import com.simpleshop.order.api.AgentOrderToolItem;
import com.simpleshop.order.api.AgentOrderToolPort;
import com.simpleshop.order.enums.OrderStatus;

/**
 * 商家智能体的订单/售后只读工具数据面：按订单号查当前智能体订单与售后列表。
 *
 * <p>只查 {@code source = AGENT} 的订单（chat 无买家身份，订单号连号可枚举；Web 订单与
 * 不存在的订单一样回 404，不泄露存在性）。每次调用都现查，不缓存；字段已在领域端口裁成
 * 白名单，不含收货人信息与买家标识。
 */
@Service
public class AgentOrderToolService {

    private static final int MAX_ORDER_NO_LENGTH = 32;

    private final AgentOrderToolPort orders;
    private final AgentAftersaleToolPort aftersales;

    public AgentOrderToolService(AgentOrderToolPort orders, AgentAftersaleToolPort aftersales) {
        this.orders = orders;
        this.aftersales = aftersales;
    }

    public AgentOrderInfo getOrder(String orderNo) {
        AgentOrderToolData order = requireAgentOrder(orderNo);
        return new AgentOrderInfo(
                order.orderNo(),
                order.status().name(),
                orderStatusLabel(order.status()),
                Cents.fromYuan(order.totalAmount()),
                order.createAt(),
                order.paidAt(),
                order.carrier(),
                order.trackingNo(),
                order.logisticsRemark(),
                order.items().stream().map(AgentOrderToolService::item).toList());
    }

    public AgentAftersaleList getAftersale(String orderNo) {
        AgentOrderToolData order = requireAgentOrder(orderNo);
        List<AgentOrderToolItem> items = order.items();
        List<AgentAftersaleItem> rows = aftersales.findByOrderId(order.orderId()).stream()
                .map(row -> aftersale(row, items))
                .toList();
        return new AgentAftersaleList(order.orderNo(), rows);
    }

    private AgentOrderToolData requireAgentOrder(String orderNo) {
        String value = orderNo == null ? "" : orderNo.trim();
        if (value.isEmpty() || TextRules.charCount(value) > MAX_ORDER_NO_LENGTH) {
            throw AgentException.invalidParams(
                    "order_no must be at most " + MAX_ORDER_NO_LENGTH + " characters", "orderNo");
        }
        return orders.findAgentOrder(value).orElseThrow(() -> AgentException.invalid(
                HttpStatus.NOT_FOUND, AgentErrorCodes.ORDER_NOT_FOUND, "order not found", null));
    }

    private static AgentOrderItemInfo item(AgentOrderToolItem item) {
        int unitPrice = Cents.fromYuan(item.unitPrice());
        int subtotal = Cents.fromYuan(
                item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())));
        return new AgentOrderItemInfo(
                item.goodsName(), item.skuSpec(), item.skuId(), item.quantity(), unitPrice, subtotal);
    }

    private static AgentAftersaleItem aftersale(
            AgentAftersaleToolRow row, List<AgentOrderToolItem> items) {
        AftersaleResult result = row.result();
        int index = -1;
        for (int candidate = 0; candidate < items.size(); candidate++) {
            if (items.get(candidate).orderItemId().equals(row.orderItemId())) {
                index = candidate;
                break;
            }
        }
        AgentOrderToolItem item = index < 0 ? null : items.get(index);
        return new AgentAftersaleItem(
                row.aftersaleNo(),
                row.status().name(),
                aftersaleStatusLabel(row.status()),
                result == null ? null : result.name(),
                result == null ? null : aftersaleResultLabel(result),
                row.refundAmount() == null ? null : Cents.fromYuan(row.refundAmount()),
                row.refundedAt(),
                row.createAt(),
                item == null ? null : index + 1,
                item == null ? null : item.skuId(),
                item == null ? null : item.goodsName(),
                item == null ? null : item.skuSpec());
    }

    /** 与买家端展示文案同口径；放在后端，模型不必自行猜状态含义。 */
    static String orderStatusLabel(OrderStatus status) {
        return switch (status) {
            case PENDING_PAYMENT -> "待支付";
            case PAID -> "已支付";
            case CONFIRMED -> "已确认";
            case PREPARED -> "备货完成";
            case SHIPPED -> "已发货";
            case COMPLETED -> "交易完成";
            case CANCELED -> "已取消";
        };
    }

    static String aftersaleStatusLabel(AftersaleStatus status) {
        return switch (status) {
            case PENDING -> "待处理";
            case COMPLETED -> "已完成";
            case CANCELED -> "已取消";
        };
    }

    static String aftersaleResultLabel(AftersaleResult result) {
        return switch (result) {
            case RETURN_AND_REFUND -> "退货并退款";
            case REFUND_ONLY -> "仅退款";
            case EXCHANGE -> "换货";
        };
    }
}
