package com.simpleshop.order.api;

import java.math.BigDecimal;

/** 智能体订单查询的一条明细快照：只给商品名、规格、单价、数量，不含 SKU id 与图片。 */
public record AgentOrderToolItem(
        String goodsName,
        String skuSpec,
        BigDecimal unitPrice,
        int quantity) {
}
