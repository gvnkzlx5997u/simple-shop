package com.simpleshop.agent.chat;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 商家智能体的协议响应：只回答案与引用的 feed SKU id，不暴露模型/工具内部过程。 */
public record AgentChatResponse(
        @JsonProperty("answer") String answer,
        @JsonProperty("products") List<String> products) {

    public AgentChatResponse {
        products = products == null ? List.of() : List.copyOf(products);
    }
}
