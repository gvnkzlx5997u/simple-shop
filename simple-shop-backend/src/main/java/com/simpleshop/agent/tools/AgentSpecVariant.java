package com.simpleshop.agent.tools;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 同款的一个变体：用于回答“还有哪些颜色/容量、哪个有货”。 */
public record AgentSpecVariant(
        @JsonProperty("product_id") String productId,
        @JsonProperty("sku") String sku,
        @JsonProperty("specs") Map<String, String> specs,
        @JsonProperty("price_cents") int priceCents,
        @JsonProperty("stock") int stock,
        @JsonProperty("purchasable") boolean purchasable) {
}
