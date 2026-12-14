package com.simpleshop.agent.feed;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * feed 响应：{@code {page, size, total, products}}。
 *
 * <p>键名照协议写（{@code size} 而不是存量分页的 {@code page_size}），所以不能复用
 * {@code PageResponse}——它同时带 {@code items} 与 {@code page_size} 两个不兼容的键。
 *
 * <p>{@code total} 是变体行数：调用方靠它判断何时翻完。
 */
public record AgentFeedResponse(
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total,
        @JsonProperty("products") List<AgentFeedProduct> products) {

    public AgentFeedResponse {
        products = products == null ? List.of() : List.copyOf(products);
    }
}
