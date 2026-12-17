package com.simpleshop.agent.tools;

import java.util.List;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 商家智能体工具流使用的只读规格接口。
 *
 * <p>只给同一 Compose 网络里的 agent 服务调用；由
 * {@code InternalAgentTokenFilter} 按独立 token 鉴权，不要求平台 AGENT key 与 API-Version，
 * 也不进 springdoc。路径虽然经 nginx 的 {@code /api/} 前缀可达，但 nginx 明确拒绝
 * {@code /api/internal/}，且没有正确 token 仍是 401。
 */
@Hidden
@RestController
@RequestMapping("/api/internal/agent-tools/products")
public class AgentProductSpecToolController {

    private final AgentProductSpecToolService service;

    public AgentProductSpecToolController(AgentProductSpecToolService service) {
        this.service = service;
    }

    @GetMapping("/search")
    public List<AgentSpecSearchItem> search(
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "limit", required = false) Integer limit) {
        return service.search(keyword, limit == null ? 10 : limit);
    }

    @GetMapping("/{skuId}")
    public AgentSkuSpecs detail(@PathVariable("skuId") String skuId) {
        return service.getSku(skuId);
    }
}
