package com.simpleshop.order.api;

import java.math.BigDecimal;

/**
 * 智能体订单落库后的摘要：只回响应需要的订单标识与金额，不携带订单实体。
 */
public record AgentOrderSummary(
        String id,
        String orderNo,
        BigDecimal totalAmount) {
}
