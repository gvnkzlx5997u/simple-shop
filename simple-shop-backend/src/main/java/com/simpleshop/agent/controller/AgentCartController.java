package com.simpleshop.agent.controller;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.agent.cart.AgentCartCreateRequest;
import com.simpleshop.agent.cart.AgentCartResponse;
import com.simpleshop.agent.cart.AgentCartService;
import com.simpleshop.agent.cart.AgentCartUpdateRequest;
import com.simpleshop.common.auth.AgentPaths;

/**
 * 智能体购物车端点：创建、检索、全量替换与取消。
 *
 * <p>这里没有列表端点：调用方只能持有 POST 返回的 id。鉴权、版本头与 POST 幂等由
 * 既有过滤器链统一处理，控制器不重复判断。{@code @Hidden} 让这组协议接口不进入
 * springdoc 快照（智能体命名空间不在 openapi 与共享契约包内）。
 */
@Hidden
@RestController
@RequestMapping(AgentPaths.CARTS)
public class AgentCartController {

    private final AgentCartService service;

    public AgentCartController(AgentCartService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AgentCartResponse> create(
            @RequestBody AgentCartCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @GetMapping("/{id}")
    public AgentCartResponse get(@PathVariable("id") String id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    public AgentCartResponse replace(
            @PathVariable("id") String id,
            @RequestBody AgentCartUpdateRequest request) {
        return service.replace(id, request);
    }

    @PostMapping("/{id}/cancel")
    public AgentCartResponse cancel(@PathVariable("id") String id) {
        return service.cancel(id);
    }
}
