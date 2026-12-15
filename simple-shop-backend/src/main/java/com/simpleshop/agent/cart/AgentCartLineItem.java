package com.simpleshop.agent.cart;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 行项是嵌套形状，与 Checkout 的扁平行项刻意不共用 DTO。 */
public record AgentCartLineItem(
        @JsonProperty("id") String id,
        @JsonProperty("item") AgentCartItemData item,
        @JsonProperty("quantity") int quantity,
        @JsonProperty("totals") List<AgentCartTotal> totals) {
}
