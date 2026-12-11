package com.simpleshop.agent.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.agent.support.PublicUrlBuilder;
import com.simpleshop.common.auth.AgentPaths;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.protocol.ApiVersionFilter;

/**
 * 接入发现文档 {@code GET /.well-known/acp.json}：平台据此知道我们支持什么、入口在哪。
 *
 * <p>**公开访问**：它不带密钥也能读，否则平台第一次连接就无从得知入口。SecurityConfig
 * 已把 {@code /.well-known/**} 放进白名单，所以这里不做鉴权，也不要求版本头——发现文档
 * 本来就是「在协商版本之前」拿的东西。
 *
 * <p>端点地址用 {@link PublicUrlBuilder} 绝对化：平台从服务器侧调用，相对路径拼不出来。
 * 未配置 {@code simple-shop.public-base-url} 时退化为相对路径（本地开发可用，线上必须配）。
 *
 * <p>{@code endpoints.merchant_agent} 是协议之外扩展字段：协议 §1 只列三个服务，但注册表
 * §8 有 {@code agent_url}，平台排障时也需要知道答疑入口，所以一并给出。
 *
 * <p>{@code @Hidden}：不能让 springdoc 收进文档，否则 {@code OpenApiTest} 的 50 条路径断言会挂。
 */
@Hidden
@RestController
public class AgentDiscoveryController {

    private final AppProperties properties;
    private final PublicUrlBuilder urls;

    public AgentDiscoveryController(AppProperties properties, PublicUrlBuilder urls) {
        this.properties = properties;
        this.urls = urls;
    }

    @GetMapping(value = "/.well-known/acp.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> document() {
        Map<String, Object> endpoints = new LinkedHashMap<>();
        endpoints.put("product_feed", urls.absolute(AgentPaths.feed()));
        endpoints.put("carts", urls.absolute(AgentPaths.carts()));
        endpoints.put("checkout_sessions", urls.absolute(AgentPaths.checkoutSessions()));
        endpoints.put("merchant_agent", urls.absolute(AgentPaths.chat()));

        Map<String, Object> protocol = new LinkedHashMap<>();
        protocol.put("name", "acp");
        protocol.put("supported_versions", List.of(ApiVersionFilter.SUPPORTED_VERSION));

        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("services", List.of("product_feed", "carts", "checkout"));

        Map<String, Object> document = new LinkedHashMap<>();
        document.put("name", properties.getAgent().getMerchantName());
        document.put("protocol", protocol);
        document.put("transports", List.of("rest"));
        document.put("capabilities", capabilities);
        document.put("endpoints", endpoints);
        return document;
    }
}
