package com.simpleshop.goods.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import com.simpleshop.common.api.PageQuery;
import com.simpleshop.common.api.PageResponse;
import com.simpleshop.goods.dto.GoodsDetailData;
import com.simpleshop.goods.dto.GoodsSummaryData;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.repository.GoodsContentBlockRepository;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.inventory.api.StockPort;

/**
 * 商品读模型的公共装配：款级分页 + 变体/库存/主图批量补齐 + 详情。
 * 买卖两端查询范围不同（买家只看在售），但装配逻辑一致，收在一处避免两套实现漂移。
 */
@Component
public class GoodsCatalogReader {

    private final GoodsSpuRepository spus;
    private final GoodsSkuRepository skus;
    private final GoodsImageRepository images;
    private final GoodsContentBlockRepository contentBlocks;
    private final StockPort stockPort;
    private final GoodsAssembler assembler;

    public GoodsCatalogReader(
            GoodsSpuRepository spus,
            GoodsSkuRepository skus,
            GoodsImageRepository images,
            GoodsContentBlockRepository contentBlocks,
            StockPort stockPort,
            GoodsAssembler assembler) {
        this.spus = spus;
        this.skus = skus;
        this.images = images;
        this.contentBlocks = contentBlocks;
        this.stockPort = stockPort;
        this.assembler = assembler;
    }

    public PageResponse<GoodsSummaryData> list(
            GoodsStatus status,
            OffShelfReason reason,
            GoodsQuerySupport.CategoryFilter category,
            List<String> terms,
            PageQuery pageQuery) {
        Page<GoodsSpu> page = spus.findAll(
                GoodsSpecifications.search(
                        status, reason, category.id(), category.level(), terms),
                pageQuery.pageable());
        List<GoodsSpu> content = page.getContent();
        if (content.isEmpty()) {
            return PageResponse.of(List.of(), pageQuery.page(), pageQuery.pageSize(),
                    page.getTotalElements());
        }

        List<String> spuIds = content.stream().map(GoodsSpu::getId).toList();
        Map<String, List<GoodsSku>> skusBySpu = skus.findBySpu_IdInOrderBySortNoAsc(spuIds)
                .stream()
                .collect(Collectors.groupingBy(sku -> sku.getSpu().getId()));
        Map<String, Integer> stocks = stocksOf(skusBySpu);
        Map<String, String> mainImages = mainImagesOf(spuIds);

        List<GoodsSummaryData> items = new ArrayList<>(content.size());
        for (GoodsSpu spu : content) {
            List<GoodsSku> variants = skusBySpu.getOrDefault(spu.getId(), List.of());
            int totalStock = variants.stream()
                    .mapToInt(sku -> stocks.getOrDefault(sku.getId(), 0))
                    .sum();
            items.add(assembler.summary(
                    spu, mainImages.get(spu.getId()), variants, totalStock));
        }
        return PageResponse.of(
                items, pageQuery.page(), pageQuery.pageSize(), page.getTotalElements());
    }

    public GoodsDetailData detail(GoodsSpu spu) {
        List<GoodsSku> variants = skus.findBySpu_IdOrderBySortNoAsc(spu.getId());
        Map<String, Integer> stocks = variants.isEmpty()
                ? Map.of()
                : stockPort.availableAll(variants.stream().map(GoodsSku::getId).toList());
        return assembler.detail(
                spu,
                variants,
                images.findBySpu_IdOrderBySortNoAsc(spu.getId()),
                contentBlocks.findBySpu_IdOrderBySortNoAsc(spu.getId()),
                stocks);
    }

    private Map<String, Integer> stocksOf(Map<String, List<GoodsSku>> skusBySpu) {
        List<String> skuIds = skusBySpu.values().stream()
                .flatMap(List::stream)
                .map(GoodsSku::getId)
                .toList();
        return skuIds.isEmpty() ? Map.of() : stockPort.availableAll(skuIds);
    }

    private Map<String, String> mainImagesOf(List<String> spuIds) {
        Map<String, String> result = new HashMap<>();
        for (GoodsImage image : images.findBySpu_IdInOrderBySortNoAsc(spuIds)) {
            if (image.isMain()) {
                result.putIfAbsent(image.getSpu().getId(), image.getUrl());
            }
        }
        return result;
    }
}