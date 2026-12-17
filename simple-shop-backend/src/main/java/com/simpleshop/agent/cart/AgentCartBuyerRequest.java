package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 里的平台买家：与 Checkout 统一的四字段，全部可选，只是追溯元数据。 */
public record AgentCartBuyerRequest(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("email") String email,
        @JsonProperty("phone") String phone) {
}
