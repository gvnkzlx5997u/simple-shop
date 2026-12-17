package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 结算会话的链接项：self 指向会话本身，complete 指向完成下单端点。 */
public record AgentCheckoutLink(
        @JsonProperty("rel") String rel,
        @JsonProperty("href") String href) {
}
