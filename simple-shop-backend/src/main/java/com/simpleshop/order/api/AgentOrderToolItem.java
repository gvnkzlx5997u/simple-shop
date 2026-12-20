package com.simpleshop.order.api;

import java.math.BigDecimal;

/**
 * 智能体订单查询的一条明细快照：给订单项关联键、feed SKU id、商品名、规格、单价、数量。
 * 订单项 id 只在服务内用于把售后单指回对应明细，不出现在对外 JSON。
 */
public record AgentOrderToolItem(
        String orderItemId,
        String skuId,
        String goodsName,
        String skuSpec,
        BigDecimal unitPrice,
        int quantity) {
}
