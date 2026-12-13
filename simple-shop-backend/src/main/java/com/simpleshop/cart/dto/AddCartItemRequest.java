package com.simpleshop.cart.dto;

import jakarta.validation.constraints.NotBlank;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 加购：单位是 SKU（同款不同规格分别占一行）。 */
public record AddCartItemRequest(
        @JsonProperty("sku_id") @NotBlank String skuId) {
}