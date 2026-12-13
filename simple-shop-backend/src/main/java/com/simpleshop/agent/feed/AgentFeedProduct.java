package com.simpleshop.agent.feed;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * feed 里的一件商品：协议 §2 的十个字段，一个可下单变体一行。
 *
 * <p>协议示例把颜色写成数组（{@code "颜色": ["黑","白"]}），那是「一款多色挤一行」的写法，
 * 与本系统的 SKU 粒度冲突：这里一行就是一个变体，规格值是单值。
 *
 * <p>刻意不加 {@code purchasable} 之类协议外字段：阶段一的验收点是「字段符合协议」，
 * 缺货与否已经由 {@code stock = 0} 表达。
 */
public record AgentFeedProduct(
        @JsonProperty("id") String id,
        @JsonProperty("sku") String sku,
        @JsonProperty("name") String name,
        @JsonProperty("price") int price,
        @JsonProperty("stock") int stock,
        @JsonProperty("category") String category,
        @JsonProperty("description") String description,
        @JsonProperty("images") List<String> images,
        @JsonProperty("attributes") Map<String, String> attributes,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("updated_at") String updatedAt) {
}
