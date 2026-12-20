package com.simpleshop.goods.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.simpleshop.common.validation.CodePointLength;

/**
 * 发布商品：一次提交「一款 + N 个变体」。
 *
 * <p>价格与库存不再在款上：同一款的不同容量/颜色可以不同价，必须逐变体给。
 * 图片需先通过 /api/seller/media 上传，再提交返回的 URL。
 */
public record GoodsPublishRequest(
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
        String aftersalePolicy,

        @JsonProperty("skus")
        @NotEmpty(message = "must not be empty")
        @Valid
        @Size(max = 20, message = "must contain at most 20 items")
        List<GoodsSkuRequest> skus,

        @JsonProperty("main_image")
        @Size(max = 512, message = "must be at most 512 characters")
        String mainImage,

        @JsonProperty("gallery_images")
        List<@Size(max = 512, message = "must be at most 512 characters") String> galleryImages) {
}