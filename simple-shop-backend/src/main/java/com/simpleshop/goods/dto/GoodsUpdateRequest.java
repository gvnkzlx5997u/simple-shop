package com.simpleshop.goods.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.simpleshop.common.validation.CodePointLength;

/**
 * 发布后编辑商品：款级可改字段的一次提交（PUT 全量替换这些字段）。
 *
 * <p>不含 SKU、价格、库存与图片：价格与规格是订单与购物车的快照来源，发布后不可改；
 * 库存走 {@code /skus/{skuId}/stock}，图片是独立媒体资源。名称与类别沿用发布时的规则。
 */
public record GoodsUpdateRequest(
        @JsonProperty("name")
        @NotBlank(message = "must not be blank")
        @CodePointLength(max = 50)
        String name,

        @JsonProperty("category_id")
        @NotBlank(message = "must not be blank")
        @Size(max = 50, message = "must be at most 50 characters")
        String categoryId,

        @JsonProperty("description")
        @Valid
        List<DescriptionBlockRequest> description,

        @JsonProperty("attributes")
        @Valid
        @Size(max = 20, message = "must contain at most 20 items")
        List<SpecItemRequest> attributes,

        @JsonProperty("customization_description")
        String customizationDescription,

        @JsonProperty("aftersale_policy")
        String aftersalePolicy) {
}
