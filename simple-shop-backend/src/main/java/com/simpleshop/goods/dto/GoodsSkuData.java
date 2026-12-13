package com.simpleshop.goods.dto;

import java.math.BigDecimal;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 一个变体。{@code specs} 保持发布时的键序，供规格选择器渲染；
 * {@code purchasable} = 款在售 && 该变体有库存，前端不自行推断。
 */
public record GoodsSkuData(
        @JsonProperty("id") String id,
        @JsonProperty("sku_code") String skuCode,
        @JsonProperty("specs") Map<String, String> specs,
        @JsonProperty("spec_text") String specText,
        @JsonProperty("price") BigDecimal price,
        @JsonProperty("stock") int stock,
        @JsonProperty("purchasable") boolean purchasable,
        @JsonProperty("image_url") String imageUrl) {
}