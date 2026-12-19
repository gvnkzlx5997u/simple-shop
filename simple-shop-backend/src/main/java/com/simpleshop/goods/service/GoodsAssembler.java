package com.simpleshop.goods.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.simpleshop.common.text.UtcIso8601;
import com.simpleshop.goods.dto.CategoryRefData;
import com.simpleshop.goods.dto.DescriptionBlockData;
import com.simpleshop.goods.dto.GoodsDetailData;
import com.simpleshop.goods.dto.GoodsImageData;
import com.simpleshop.goods.dto.GoodsSkuData;
import com.simpleshop.goods.dto.GoodsSummaryData;
import com.simpleshop.goods.entity.GoodsContentBlock;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.support.SpecItem;

/**
 * 商品实体到响应 DTO 的映射：列表只取主图与价格区间，详情取全部图片、描述块与变体。
 */
@Component
public class GoodsAssembler {

    public CategoryRefData category(GoodsSpu spu) {
        return new CategoryRefData(
                spu.getCategory().getL1().getId(),
                spu.getCategory().getL1().getName(),
                spu.getCategory().getId(),
                spu.getCategory().getName());
    }

    public GoodsSummaryData summary(
            GoodsSpu spu, String mainImageUrl, List<GoodsSku> skus, int totalStock) {
        PriceRange price = priceRange(skus);
        return new GoodsSummaryData(
                spu.getId(),
                spu.getName(),
                price.min(),
                price.max(),
                totalStock,
                skus == null ? 0 : skus.size(),
                spu.getStatus(),
                spu.getOffShelfReason(),
                UtcIso8601.of(spu.getOffShelfAt()),
                mainImageUrl,
                category(spu),
                UtcIso8601.of(spu.getCreateAt()),
                UtcIso8601.of(spu.getUpdateAt()));
    }

    public GoodsDetailData detail(
            GoodsSpu spu,
            List<GoodsSku> skus,
            List<GoodsImage> images,
            List<GoodsContentBlock> blocks,
            Map<String, Integer> stocks) {
        List<GoodsImage> safeImages = images == null ? List.of() : images;
        List<GoodsContentBlock> safeBlocks = blocks == null ? List.of() : blocks;
        List<GoodsSku> safeSkus = skus == null ? List.of() : skus;

        List<GoodsImageData> imageData = new ArrayList<>(safeImages.size());
        String mainImageUrl = null;
        for (GoodsImage image : safeImages) {
            imageData.add(new GoodsImageData(image.getUrl(), image.isMain(), image.getSortNo()));
            if (image.isMain() && mainImageUrl == null) {
                mainImageUrl = image.getUrl();
            }
        }

        List<DescriptionBlockData> description = new ArrayList<>(safeBlocks.size());
        for (GoodsContentBlock block : safeBlocks) {
            description.add(new DescriptionBlockData(
                    block.getBlockType().name(),
                    block.getTextContent(),
                    block.getMediaUrl()));
        }

        List<GoodsSkuData> skuData = new ArrayList<>(safeSkus.size());
        int totalStock = 0;
        boolean anyPurchasable = false;
        for (GoodsSku sku : safeSkus) {
            int stock = stockOf(stocks, sku.getId());
            boolean purchasable = sku.getSpu().isOnSale() && stock > 0;
            anyPurchasable |= purchasable;
            totalStock += stock;
            skuData.add(new GoodsSkuData(
                    sku.getId(),
                    sku.getSkuCode(),
                    SpecItem.toMap(sku.getSpecs()),
                    sku.getSpecText(),
                    sku.getPrice(),
                    stock,
                    purchasable,
                    sku.getImageUrl()));
        }

        PriceRange price = priceRange(safeSkus);
        return new GoodsDetailData(
                spu.getId(),
                spu.getName(),
                price.min(),
                price.max(),
                totalStock,
                safeSkus.size(),
                spu.getStatus(),
                spu.getOffShelfReason(),
                UtcIso8601.of(spu.getOffShelfAt()),
                category(spu),
                mainImageUrl,
                imageData,
                description,
                spu.getDescriptionText(),
                SpecItem.toMap(spu.getAttributes()),
                spu.getCustomizationDescription(),
                spu.getAftersalePolicy(),
                skuData,
                UtcIso8601.of(spu.getCreateAt()),
                UtcIso8601.of(spu.getUpdateAt()),
                spu.isOnSale() && anyPurchasable);
    }

    private static int stockOf(Map<String, Integer> stocks, String skuId) {
        if (stocks == null) {
            return 0;
        }
        Integer value = stocks.get(skuId);
        return value == null ? 0 : value;
    }

    private static PriceRange priceRange(List<GoodsSku> skus) {
        if (skus == null || skus.isEmpty()) {
            return new PriceRange(null, null);
        }
        BigDecimal min = null;
        BigDecimal max = null;
        for (GoodsSku sku : skus) {
            BigDecimal price = sku.getPrice();
            if (min == null || price.compareTo(min) < 0) {
                min = price;
            }
            if (max == null || price.compareTo(max) > 0) {
                max = price;
            }
        }
        return new PriceRange(min, max);
    }

    private record PriceRange(BigDecimal min, BigDecimal max) {
    }
}