package com.simpleshop.order.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.simpleshop.order.enums.OrderStatus;

/**
 * 商家智能体订单查询的投影：只含回答需要的字段。
 *
 * <p>刻意不带收货人姓名/电话/地址、买家 id、平台买家引用、结算会话与内部时间戳——chat
 * 接口没有买家身份，工具面在 Java 侧就先裁掉这些字段，不靠 Node 或模型自己避讳。
 *
 * <p>{@code orderId} 只做同域内查售后用的关联键，不出现在对外工具 JSON 中；
 * 金额是元，换算分在出站协议边界做。
 */
public record AgentOrderToolData(
        String orderId,
        String orderNo,
        OrderStatus status,
        BigDecimal totalAmount,
        LocalDateTime createAt,
        LocalDateTime paidAt,
        String carrier,
        String trackingNo,
        String logisticsRemark,
        List<AgentOrderToolItem> items) {

    public AgentOrderToolData {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
