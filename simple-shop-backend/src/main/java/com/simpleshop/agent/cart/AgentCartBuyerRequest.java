package com.simpleshop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 里的平台买家只是元数据，不映射商城账号。 */
public record AgentCartBuyerRequest(
        @JsonProperty("email") String email) {
}
