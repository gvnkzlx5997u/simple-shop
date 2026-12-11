package com.simpleshop.agent.controller;

import java.util.Map;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能体命名空间的探活端点，**不入契约**。
 *
 * <p>它存在的唯一理由：在 feed / carts / checkout 还没有实现之前，也能在真实容器里验证
 * 协议外壳（错误对象只有四个键）、版本头准入、请求 ID 回带这三件事，而不是等到阶段一联调。
 *
 * <p>{@code @Hidden} 是必须的：springdoc 会把所有 {@code @RestController} 收进文档，
 * 探活端点一旦进去，{@code OpenApiTest} 硬断言的「50 条路径」立刻失败。v1.7.x 不产出新快照，
 * 所以这里排除而不是改断言。
 *
 * <p>路径落在 {@code /api/agent/**} 下，因此自动受鉴权保护（AGENT 角色）——探活也不该对公网裸奔。
 */
@Hidden
@RestController
@RequestMapping("/api/agent")
public class AgentProbeController {

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
