package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 结算协议里的平台买家：四字段均可选，phone 是 complete 时隐式注册的身份锚。 */
public record AgentCheckoutBuyerRequest(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("email") String email,
        @JsonProperty("phone") String phone) {
}
