package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 行项里的商品摘要；name 是款名，不拼规格（规格只通过 SKU id 区分）。 */
public record AgentCartItemData(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("unit_amount") int unitAmount) {
}
