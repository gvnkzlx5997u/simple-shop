package com.simpleshop.goods.dto;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;

/**
 * 商品详情。{@code purchasable} 等价于「款在售且任一变体有库存」，前端不自行推断。
 * 价格是变体价的区间；只有一个变体时 min = max。
 *
 * <p>{@code description} 是 Web 富文本块，{@code description_text} 是同一份内容的纯文本，
 * 供检索与 agent feed 使用；两者同时给，前端按场景取。
 */
public record GoodsDetailData(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("price_min") BigDecimal priceMin,
        @JsonProperty("price_max") BigDecimal priceMax,
        @JsonProperty("stock") int stock,
        @JsonProperty("sku_count") int skuCount,
        @JsonProperty("status") GoodsStatus status,
        @JsonProperty("off_shelf_reason") OffShelfReason offShelfReason,
        @JsonProperty("off_shelf_at") String offShelfAt,
        @JsonProperty("category") CategoryRefData category,
        @JsonProperty("main_image_url") String mainImageUrl,
        @JsonProperty("images") List<GoodsImageData> images,
        @JsonProperty("description") List<DescriptionBlockData> description,
        @JsonProperty("description_text") String descriptionText,
        @JsonProperty("attributes") Map<String, String> attributes,
        @JsonProperty("customization_description") String customizationDescription,
        @JsonProperty("aftersale_policy") String aftersalePolicy,
        @JsonProperty("skus") List<GoodsSkuData> skus,
        @JsonProperty("create_at") String createAt,
        @JsonProperty("update_at") String updateAt,
        @JsonProperty("purchasable") boolean purchasable) {

    public GoodsDetailData {
        images = images == null ? List.of() : List.copyOf(images);
        description = description == null ? List.of() : List.copyOf(description);
        // 不能用 Map.copyOf：属性顺序要跟发布时一致，否则前端展示的规格/属性顺序会漂。
        attributes = attributes == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        skus = skus == null ? List.of() : List.copyOf(skus);
    }
}