package com.simpleshop.goods.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 属性/规格项。库里存数组以保持顺序；请求也按数组传，避免 JSON 对象 key 重排。
 */
public record SpecItemRequest(
        @JsonProperty("key")
        @NotBlank(message = "must not be blank")
        @Size(max = 20, message = "must be at most 20 characters")
        String key,

        @JsonProperty("value")
        @NotBlank(message = "must not be blank")
        @Size(max = 50, message = "must be at most 50 characters")
        String value) {
}