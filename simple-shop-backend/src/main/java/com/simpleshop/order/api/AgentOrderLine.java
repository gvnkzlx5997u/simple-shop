package com.simpleshop.order.api;

import java.math.BigDecimal;

/**
 * 智能体下单的一条明细：SKU 引用与会话里固化的快照。
 *
 * <p>与商城下单的入参分开：这里名称、规格、单价都已在结算会话里定稿，
 * 订单域不再回查商品当前价，保证会话权威价格与订单金额一致。
 */
public record AgentOrderLine(
        String skuId,
        String goodsName,
        String specText,
        BigDecimal unitPrice,
        int quantity) {
}
