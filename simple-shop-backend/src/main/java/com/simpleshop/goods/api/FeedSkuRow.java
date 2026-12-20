package com.simpleshop.goods.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 智能体 feed 的一行：一个可下单变体，外加它所属款的可发现性信息。
 *
 * <p>字段停在商品域的口径上——价格是**元**、媒体是库内的**相对路径**。
 * 元转分与 URL 绝对化属于出站协议（谁对外谁换算），商品域不该认识它们。
 *
 * <p>{@code productAttributes}（款级描述性属性）与 {@code variantAttributes}（变体规格）
 * 分开给：合并成一个对象的优先级是 feed 的展示决策，不在这里定。
 * 两项卖家说明随款级行带出，只供商家智能体工具读取；feed 是否展示由出站层决定。
 */
public record FeedSkuRow(
        String skuId,
        String spuId,
        String skuCode,
        String name,
        String descriptionText,
        Map<String, String> productAttributes,
        Map<String, String> variantAttributes,
        BigDecimal price,
        int stock,
        String skuImageUrl,
        List<String> galleryImageUrls,
        String categoryL1Name,
        String categoryL2Name,
        LocalDateTime createAt,
        LocalDateTime updateAt,
        String customizationDescription,
        String aftersalePolicy) {

    public FeedSkuRow {
        galleryImageUrls = galleryImageUrls == null ? List.of() : List.copyOf(galleryImageUrls);
    }
}
