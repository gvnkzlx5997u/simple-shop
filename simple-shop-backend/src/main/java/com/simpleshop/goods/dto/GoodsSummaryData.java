package com.simpleshop.goods.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;

/**
 * 商品列表项。列表只返回主图，没有主图时 main_image_url 为 null。
 * 价格是变体价的区间，库存是全部变体的合计。
 */
public record GoodsSummaryData(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("price_min") BigDecimal priceMin,
        @JsonProperty("price_max") BigDecimal priceMax,
        @JsonProperty("stock") int stock,
        @JsonProperty("sku_count") int skuCount,
        @JsonProperty("status") GoodsStatus status,
        @JsonProperty("off_shelf_reason") OffShelfReason offShelfReason,
        @JsonProperty("off_shelf_at") String offShelfAt,
        @JsonProperty("main_image_url") String mainImageUrl,
        @JsonProperty("category") CategoryRefData category,
        @JsonProperty("create_at") String createAt,
        @JsonProperty("update_at") String updateAt) {
}