package com.simpleshop.agent.cart;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 创建 Cart：line_items 可省略（空车），buyer 只是可选的元数据。 */
public record AgentCartCreateRequest(
        @JsonProperty("line_items") List<AgentCartLineItemRequest> lineItems,
        @JsonProperty("buyer") AgentCartBuyerRequest buyer) {
}
