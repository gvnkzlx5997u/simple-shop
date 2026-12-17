package com.simpleshop.agent.controller;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.agent.checkout.AgentCheckoutCompleteRequest;
import com.simpleshop.agent.checkout.AgentCheckoutCreateRequest;
import com.simpleshop.agent.checkout.AgentCheckoutService;
import com.simpleshop.agent.checkout.AgentCheckoutSessionResponse;
import com.simpleshop.agent.checkout.AgentCheckoutUpdateRequest;
import com.simpleshop.common.auth.AgentPaths;

/**
 * 智能体结算会话端点：创建、更新、检索、完成下单与取消（共 5 个）。
 *
 * <p>鉴权、版本头与 POST 幂等由既有过滤器链统一处理；控制器不重复判断。
 * {@code @Hidden} 让协议接口不进 springdoc 快照与共享契约包。
 */
@Hidden
@RestController
@RequestMapping(AgentPaths.CHECKOUT_SESSIONS)
public class AgentCheckoutController {

    private final AgentCheckoutService service;

    public AgentCheckoutController(AgentCheckoutService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AgentCheckoutSessionResponse> create(
            @RequestBody AgentCheckoutCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PostMapping("/{id}")
    public AgentCheckoutSessionResponse update(
            @PathVariable("id") String id,
            @RequestBody AgentCheckoutUpdateRequest request) {
        return service.update(id, request);
    }

    @GetMapping("/{id}")
    public AgentCheckoutSessionResponse get(@PathVariable("id") String id) {
        return service.get(id);
    }

    @PostMapping("/{id}/complete")
    public AgentCheckoutSessionResponse complete(
            @PathVariable("id") String id,
            @RequestBody(required = false) AgentCheckoutCompleteRequest request) {
        return service.complete(id, request);
    }

    @PostMapping("/{id}/cancel")
    public AgentCheckoutSessionResponse cancel(@PathVariable("id") String id) {
        return service.cancel(id);
    }
}
