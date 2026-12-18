package com.simpleshop.agent.tools;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商家智能体工具流使用的只读订单/售后查询接口。
 *
 * <p>只给同一 Compose 网络里的 agent 服务调用；由 {@code InternalAgentTokenFilter} 按独立
 * token 鉴权，不要求平台 AGENT key 与 API-Version，也不进 springdoc。只接受订单号，且只
 * 返回 {@code source = AGENT} 的订单；Web 订单与不存在一样 404。nginx 拒绝 {@code /api/internal/}。
 */
@Hidden
@RestController
@RequestMapping("/api/internal/agent-tools/orders")
public class AgentOrderToolController {

    private final AgentOrderToolService service;

    public AgentOrderToolController(AgentOrderToolService service) {
        this.service = service;
    }

    @GetMapping("/{orderNo}")
    public AgentOrderInfo order(@PathVariable("orderNo") String orderNo) {
        return service.getOrder(orderNo);
    }

    @GetMapping("/{orderNo}/aftersale")
    public AgentAftersaleList aftersale(@PathVariable("orderNo") String orderNo) {
        return service.getAftersale(orderNo);
    }
}
