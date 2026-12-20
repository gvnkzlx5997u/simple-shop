package com.simpleshop.agent.tools;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 规格工具的候选行：字段足够让模型挑选要深入查看的 SKU，不带整段描述与图片。
 *
 * <p>{@code product_id} 是 feed 的 {@code id}（SKU id）；不是公开 Web 接口使用的 SPU id。
 * 候选行也带卖家说明，避免「有哪些可定制」时逐行再查详情；没有 product_id 问规格时仍要读详情。
 */
public record AgentSpecSearchItem(
        @JsonProperty("product_id") String productId,
        @JsonProperty("sku") String sku,
        @JsonProperty("name") String name,
        @JsonProperty("category") String category,
        @JsonProperty("customization_description") String customizationDescription,
        @JsonProperty("aftersale_policy") String aftersalePolicy,
        @JsonProperty("specs") Map<String, String> specs,
        @JsonProperty("price_cents") int priceCents,
        @JsonProperty("stock") int stock,
        @JsonProperty("purchasable") boolean purchasable) {
}
