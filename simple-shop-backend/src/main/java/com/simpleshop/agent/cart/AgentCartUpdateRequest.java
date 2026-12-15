package com.simpleshop.agent.cart;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** PUT 全量替换 line_items；其他字段不变。 */
public record AgentCartUpdateRequest(
        @JsonProperty("line_items") List<AgentCartLineItemRequest> lineItems) {
}
