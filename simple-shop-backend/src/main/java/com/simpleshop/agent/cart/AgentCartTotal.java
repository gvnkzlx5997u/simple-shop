package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 的合计项：协议这里用 {@code type} 而不是 Checkout 的 {@code label}。 */
public record AgentCartTotal(
        @JsonProperty("type") String type,
        @JsonProperty("amount") long amount) {
}
