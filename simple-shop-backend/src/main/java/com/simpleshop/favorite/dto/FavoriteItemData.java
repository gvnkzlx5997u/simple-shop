package com.simpleshop.favorite.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;

/**
 * 收藏一行。{@code detail_available} 等价于「款在售」：已下架款保留在列表里，
 * 但前端不提供详情跳转。收藏按 SKU，因此展示款名 + 规格，价格是该变体的价格。
 */
public record FavoriteItemData(
        @JsonProperty("sku_id") String skuId,
        @JsonProperty("spu_id") String spuId,
        @JsonProperty("name") String name,
        @JsonProperty("spec_text") String specText,
        @JsonProperty("price") BigDecimal price,
        @JsonProperty("stock") int stock,
        @JsonProperty("status") GoodsStatus status,
        @JsonProperty("off_shelf_reason") OffShelfReason offShelfReason,
        @JsonProperty("main_image_url") String mainImageUrl,
        @JsonProperty("detail_available") boolean detailAvailable,
        @JsonProperty("favorited_at") String favoritedAt) {
}