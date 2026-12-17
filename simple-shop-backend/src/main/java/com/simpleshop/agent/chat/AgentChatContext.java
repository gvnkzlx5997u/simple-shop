package com.simpleshop.agent.chat;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 平台给商家智能体的上下文；历史消息只作为本轮提示的文本数据，不落业务库。 */
public record AgentChatContext(
        @JsonProperty("product_id") String productId,
        @JsonProperty("history") List<AgentChatHistoryMessage> history) {
}
