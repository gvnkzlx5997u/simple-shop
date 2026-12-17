package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 结算会话请求的一行：引用 SKU id 并给正整数数量。 */
public record AgentCheckoutLineItemRequest(
        @JsonProperty("id") String id,
        @JsonProperty("quantity") Integer quantity) {
}
