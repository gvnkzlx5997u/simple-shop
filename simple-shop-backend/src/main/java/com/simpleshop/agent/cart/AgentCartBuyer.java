package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 响应里回显的平台买家四字段，与 Checkout 的 buyer 结构一致。 */
public record AgentCartBuyer(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("email") String email,
        @JsonProperty("phone") String phone) {
}
