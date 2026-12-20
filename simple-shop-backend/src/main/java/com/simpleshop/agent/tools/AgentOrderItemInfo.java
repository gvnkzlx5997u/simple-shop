package com.simpleshop.agent.tools;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 订单工具的一条明细快照：商品名、规格、feed SKU id、数量与单价/小计（分）。 */
public record AgentOrderItemInfo(
        @JsonProperty("goods_name") String goodsName,
        @JsonProperty("sku_spec") String skuSpec,
        @JsonProperty("product_id") String productId,
        @JsonProperty("quantity") int quantity,
        @JsonProperty("unit_price_cents") int unitPriceCents,
        @JsonProperty("subtotal_cents") int subtotalCents) {
}
