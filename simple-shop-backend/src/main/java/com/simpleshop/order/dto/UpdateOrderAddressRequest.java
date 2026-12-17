package com.simpleshop.order.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;

/**
 * 买家给未发货订单补/改收货地址。只收地址簿里已有条目的 ID：
 * 地址格式与归属校验复用地址域，订单侧只负责在发货前把新快照写进订单。
 */
public record UpdateOrderAddressRequest(
        @JsonProperty("address_id")
        @NotBlank(message = "must not be blank")
        String addressId) {
}
