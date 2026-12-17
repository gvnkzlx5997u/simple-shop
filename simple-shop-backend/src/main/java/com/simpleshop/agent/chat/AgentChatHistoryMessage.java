package com.simpleshop.agent.chat;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 平台传入的一条历史消息；仅支持 user / assistant，不允许 system 越权改提示词。 */
public record AgentChatHistoryMessage(
        @JsonProperty("role") String role,
        @JsonProperty("content") String content) {
}
