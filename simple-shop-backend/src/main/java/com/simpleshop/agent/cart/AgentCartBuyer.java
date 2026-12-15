package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AgentCartBuyer(
        @JsonProperty("email") String email) {
}
