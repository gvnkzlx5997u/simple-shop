package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 请求的一行：引用 SKU id，并给正整数数量。 */
public record AgentCartLineItemRequest(
        @JsonProperty("id") String id,
        @JsonProperty("quantity") Integer quantity) {
}
