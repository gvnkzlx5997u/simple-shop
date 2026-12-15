package com.simpleshop.agent.cart;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Cart 的完整当前状态；协议示例里的 buyer 可不传，因此缺省不输出该键。 */
public record AgentCartResponse(
        @JsonProperty("id") String id,
        @JsonProperty("line_items") List<AgentCartLineItem> lineItems,
        @JsonProperty("buyer")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AgentCartBuyer buyer,
        @JsonProperty("currency") String currency,
        @JsonProperty("totals") List<AgentCartTotal> totals,
        @JsonProperty("continue_url") String continueUrl,
        @JsonProperty("expires_at") String expiresAt) {
}
