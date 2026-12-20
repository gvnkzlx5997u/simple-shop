package com.simpleshop.agent.tools;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 给规格工具按 feed SKU id 取的实时详情。
 *
 * <p>{@code specs} 只放该变体的规格；{@code attributes} 是款级描述性属性。两者分开，
 * 模型才不会把颜色/容量当成全款通用的描述。{@code variants} 包含当前 SKU。
 * 定制说明与商品售后政策是卖家按款配置的原文；null 表示未配置，不能由模型补写。
 */
public record AgentSkuSpecs(
        @JsonProperty("product_id") String productId,
        @JsonProperty("sku") String sku,
        @JsonProperty("name") String name,
        @JsonProperty("category") String category,
        @JsonProperty("description") String description,
        @JsonProperty("customization_description") String customizationDescription,
        @JsonProperty("aftersale_policy") String aftersalePolicy,
        @JsonProperty("price_cents") int priceCents,
        @JsonProperty("stock") int stock,
        @JsonProperty("purchasable") boolean purchasable,
        @JsonProperty("specs") Map<String, String> specs,
        @JsonProperty("attributes") Map<String, String> attributes,
        @JsonProperty("variants") List<AgentSpecVariant> variants) {
}
