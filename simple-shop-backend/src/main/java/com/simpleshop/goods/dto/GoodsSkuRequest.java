package com.simpleshop.goods.dto;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 发布时的一个变体：价格、初始库存、规格与可选编码/主图。
 *
 * <p>{@code specs} 的 key 集合必须在同一款的所有变体间一致，由服务层校验；
 * Bean Validation 只挡长度与数量，跨行一致性放不进注解。
 */
public record GoodsSkuRequest(
        @JsonProperty("sku_code")
        @Size(max = 64, message = "must be at most 64 characters")
        String skuCode,

        @JsonProperty("price")
        @NotNull(message = "must not be null")
        @DecimalMin(value = "0.01", message = "must be at least 0.01")
        @DecimalMax(value = "999999.99", message = "must be at most 999999.99")
        BigDecimal price,

        @JsonProperty("stock")
        @NotNull(message = "must not be null")
        @Min(value = 1, message = "must be at least 1")
        Integer stock,

        @JsonProperty("specs")
        @Valid
        @Size(max = 5, message = "must contain at most 5 items")
        List<SpecItemRequest> specs,

        @JsonProperty("image_url")
        @Size(max = 512, message = "must be at most 512 characters")
        String imageUrl) {
}