package com.simpleshop.agent.chat;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 商家智能体协议体；context 可省，product_id/history 各自可省。 */
public record AgentChatRequest(
        @JsonProperty("session_id") String sessionId,
        @JsonProperty("question") String question,
        @JsonProperty("context") AgentChatContext context) {
}
