package com.simpleshop.agent.checkout;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 更新结算会话：全量替换 line_items；会话的币种与平台买家不再变更。 */
public record AgentCheckoutUpdateRequest(
        @JsonProperty("line_items") List<AgentCheckoutLineItemRequest> lineItems) {
}
