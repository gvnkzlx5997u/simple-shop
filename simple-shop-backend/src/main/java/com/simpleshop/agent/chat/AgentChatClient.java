package com.simpleshop.agent.chat;

/** Spring → Node 商家智能体服务的内部调用；单测可替换实现，不依赖真实模型。 */
public interface AgentChatClient {

    AgentChatResponse chat(String requestId, AgentChatRequest request);
}
