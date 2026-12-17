package com.simpleshop.agent.checkout;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 创建结算会话：行项必填非空，币种固定 CNY，平台买家可选。 */
public record AgentCheckoutCreateRequest(
        @JsonProperty("buyer") AgentCheckoutBuyerRequest buyer,
        @JsonProperty("line_items") List<AgentCheckoutLineItemRequest> lineItems,
        @JsonProperty("currency") String currency) {
}
