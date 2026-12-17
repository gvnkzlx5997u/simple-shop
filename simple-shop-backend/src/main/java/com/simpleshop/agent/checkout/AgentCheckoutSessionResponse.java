package com.simpleshop.agent.checkout;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 结算会话的完整权威状态；每次响应都带齐行项、合计、消息与链接。
 *
 * <p>messages 恒为空数组（课程版没有会话消息），order 只在已完成时出现，
 * 其余状态不输出该键。
 */
public record AgentCheckoutSessionResponse(
        @JsonProperty("id") String id,
        @JsonProperty("status") String status,
        @JsonProperty("currency") String currency,
        @JsonProperty("line_items") List<AgentCheckoutLineItem> lineItems,
        @JsonProperty("totals") List<AgentCheckoutTotal> totals,
        @JsonProperty("messages") List<String> messages,
        @JsonProperty("links") List<AgentCheckoutLink> links,
        @JsonProperty("order")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AgentCheckoutOrder order) {
}
