package com.simpleshop.agent.controller;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.agent.chat.AgentChatRequest;
import com.simpleshop.agent.chat.AgentChatResponse;
import com.simpleshop.agent.chat.AgentChatService;
import com.simpleshop.common.auth.AgentPaths;

/**
 * 商家智能体答疑入口。鉴权、版本头与错误外壳沿用既有 agent 过滤器链；chat 不属于交易类
 * POST，不走幂等缓存。本控制器只做协议入口并交给 Node 服务，不在 JVM 内跑模型或工具。
 */
@Hidden
@RestController
@RequestMapping(AgentPaths.CHAT)
public class AgentChatController {

    private final AgentChatService service;

    public AgentChatController(AgentChatService service) {
        this.service = service;
    }

    @PostMapping
    public AgentChatResponse chat(@RequestBody AgentChatRequest request) {
        return service.chat(request);
    }
}
