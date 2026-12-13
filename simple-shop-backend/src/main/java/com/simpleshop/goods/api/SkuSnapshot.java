package com.simpleshop.goods.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;

/**
 * SKU 快照：跨功能只读契约，不携带实体。
 *
 * <p>{@code id} 是 SKU（加购/下单/扣库存的单位）；{@code spuId} 是款，用来回商品详情页。
 * {@code status}/{@code offShelfReason} 来自款：上下架是款级状态，SKU 只看库存是否可售。
 *
 * <p>{@code stock} 是取快照那一刻的库存，只用于展示；下单校验必须另取库存聚合实时值
 * 并在同一事务里加锁，否则会放过超卖。
 */
public record SkuSnapshot(
        String id,
        String spuId,
        String name,
        String specText,
        BigDecimal price,
        GoodsStatus status,
        String categoryL1Name,
        String categoryL2Name,
        LocalDateTime createAt,
        String mainImageUrl,
        int stock,
        OffShelfReason offShelfReason) {
}