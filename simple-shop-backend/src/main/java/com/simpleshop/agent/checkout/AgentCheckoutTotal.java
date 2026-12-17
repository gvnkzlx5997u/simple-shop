package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 结算会话的合计项：协议这里用 {@code label} 而不是 Cart 的 {@code type}。 */
public record AgentCheckoutTotal(
        @JsonProperty("label") String label,
        @JsonProperty("amount") long amount) {
}
