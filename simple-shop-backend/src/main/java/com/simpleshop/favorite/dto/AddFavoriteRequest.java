package com.simpleshop.favorite.dto;

import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 收藏：单位是 SKU，与购物车一致，转收藏一一对应。 */
public record AddFavoriteRequest(
        @JsonProperty("sku_id") @NotBlank String skuId) {
}