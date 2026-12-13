package com.simpleshop.agent.controller;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.agent.feed.AgentFeedResponse;
import com.simpleshop.agent.feed.AgentFeedService;
import com.simpleshop.common.auth.AgentPaths;

/**
 * 商品发现端点 {@code GET /api/agent/feed}（阶段一）。
 *
 * <p>分页参数用 {@code String} 接收后自己解析：声明成 {@code Integer} 时，{@code ?page=abc}
 * 会在参数绑定阶段抛 {@code MethodArgumentTypeMismatchException}，走不到协议错误对象的
 * {@code param} 上；自己解析才能稳定给出「哪个参数错了」。
 *
 * <p>{@code @Hidden}：智能体命名空间不入 springdoc，否则 {@code OpenApiTest} 的
 * 路径数断言会失败——这份契约由接入协议与《ACP 接口实现说明》承载，不在 openapi 快照里。
 *
 * <p>鉴权与版本头不在这里做：{@code /api/agent/**} 已由 Security 链要求 AGENT 角色，
 * 并由 {@code ApiVersionFilter} 前置校验版本头。
 */
@Hidden
@RestController
@RequestMapping(AgentPaths.FEED)
public class AgentFeedController {

    private final AgentFeedService service;

    public AgentFeedController(AgentFeedService service) {
        this.service = service;
    }

    @GetMapping
    public AgentFeedResponse feed(
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "size", required = false) String size) {
        return service.feed(page, size);
    }
}
