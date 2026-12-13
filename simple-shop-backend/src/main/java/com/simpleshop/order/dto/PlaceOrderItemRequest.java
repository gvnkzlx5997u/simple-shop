package com.simpleshop.order.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 订单中的一条明细。数量由前端按购物车勾选提交，后端不校验商品是否在购物车中。
 *
 * <p>下单单位是 SKU：同款不同规格可以同时出现在一张订单里。
 */
public record PlaceOrderItemRequest(
        @JsonProperty("sku_id")
        @NotBlank(message = "must not be blank")
        @Size(max = 50, message = "must be at most 50 characters")
        String skuId,

        @JsonProperty("quantity")
        @NotNull(message = "must not be null")
        @Min(value = 1, message = "must be at least 1")
        Integer quantity) {
}