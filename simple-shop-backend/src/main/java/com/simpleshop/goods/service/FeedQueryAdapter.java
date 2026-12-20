package com.simpleshop.goods.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.goods.api.AgentProductSpecPort;
import com.simpleshop.goods.api.FeedPage;
import com.simpleshop.goods.api.FeedQueryPort;
import com.simpleshop.goods.api.FeedSkuRow;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.goods.support.SpecItem;
import com.simpleshop.inventory.api.StockPort;

/**
 * feed 端口实现：一次分页查询 + 两次批量补齐（图集、库存），不产生 N+1。
 *
 * <p>排序写在 JPQL 里（{@code create_at desc, id, sort_no}）：页码翻页必须靠确定性排序，
 * 只按创建时间会在同秒发布的商品之间漂移，翻页就会重复或漏行。
 */
@Component
public class FeedQueryAdapter implements FeedQueryPort, AgentProductSpecPort {

    private final GoodsSkuRepository skus;
    private final GoodsSpuRepository spus;
    private final GoodsImageRepository images;
    private final StockPort stockPort;

    public FeedQueryAdapter(
            GoodsSkuRepository skus,
            GoodsSpuRepository spus,
            GoodsImageRepository images,
            StockPort stockPort) {
        this.skus = skus;
        this.spus = spus;
        this.images = images;
        this.stockPort = stockPort;
    }

    @Override
    @Transactional(readOnly = true)
    public FeedPage page(int page, int size) {
        Page<GoodsSku> result = skus.findPageBySpuStatus(
                GoodsStatus.ON_SALE, PageRequest.of(page - 1, size));
        return new FeedPage(toRows(result.getContent()), result.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FeedSkuRow> findOnSaleSku(String skuId) {
        if (skuId == null || skuId.isBlank()) {
            return Optional.empty();
        }
        return skus.findDetailById(skuId.trim())
                .filter(sku -> sku.getSpu().isOnSale())
                .map(sku -> toRows(List.of(sku)).get(0));
    }

    @Override
    @Transactional(readOnly = true)
    public List<FeedSkuRow> findOnSaleSiblings(String spuId) {
        if (spuId == null || spuId.isBlank()) {
            return List.of();
        }
        List<String> ids = skus.findIdsBySpuId(spuId.trim());
        if (ids.isEmpty()) {
            return List.of();
        }
        List<GoodsSku> variants = skus.findDetailsByIdIn(ids).stream()
                .filter(sku -> sku.getSpu().isOnSale())
                .sorted(Comparator.comparingInt(GoodsSku::getSortNo).thenComparing(GoodsSku::getId))
                .toList();
        return toRows(variants);
    }

    @Override
    @Transactional(readOnly = true)
    public List<FeedSkuRow> searchOnSale(String keyword, int limit) {
        if (limit < 1) {
            return List.of();
        }
        List<String> terms;
        try {
            terms = SearchTextNormalizer.terms(keyword == null ? "" : keyword);
        } catch (IllegalArgumentException invalid) {
            return List.of();
        }
        Page<GoodsSpu> page = spus.findAll(
                GoodsSpecifications.agentSearch(terms),
                PageRequest.of(0, limit, Sort.by(Sort.Direction.DESC, "createAt")
                        .and(Sort.by(Sort.Direction.ASC, "id"))));
        if (page.getContent().isEmpty()) {
            return List.of();
        }
        Map<String, List<GoodsSku>> bySpu = skus.findBySpu_IdInOrderBySortNoAsc(
                        page.getContent().stream().map(GoodsSpu::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(sku -> sku.getSpu().getId()));
        List<GoodsSku> matches = new ArrayList<>();
        for (GoodsSpu spu : page.getContent()) {
            matches.addAll(bySpu.getOrDefault(spu.getId(), List.of()));
            if (matches.size() >= limit) {
                break;
            }
        }
        return toRows(matches.stream().limit(limit).toList());
    }

    private List<FeedSkuRow> toRows(List<GoodsSku> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<String> skuIds = rows.stream().map(GoodsSku::getId).toList();
        List<String> spuIds = rows.stream().map(row -> row.getSpu().getId()).distinct().toList();
        Map<String, Integer> stocks = stockPort.availableAll(skuIds);
        Map<String, List<String>> galleries = galleriesOf(spuIds);

        List<FeedSkuRow> items = new ArrayList<>(rows.size());
        for (GoodsSku sku : rows) {
            items.add(toRow(
                    sku,
                    stocks.getOrDefault(sku.getId(), 0),
                    galleries.getOrDefault(sku.getSpu().getId(), List.of())));
        }
        return List.copyOf(items);
    }

    private static FeedSkuRow toRow(GoodsSku sku, int stock, List<String> gallery) {
        return new FeedSkuRow(
                sku.getId(),
                sku.getSpu().getId(),
                sku.getSkuCode(),
                sku.getSpu().getName(),
                sku.getSpu().getDescriptionText(),
                SpecItem.toMap(sku.getSpu().getAttributes()),
                SpecItem.toMap(sku.getSpecs()),
                sku.getPrice(),
                stock,
                sku.getImageUrl(),
                gallery,
                sku.getSpu().getCategory().getL1().getName(),
                sku.getSpu().getCategory().getName(),
                sku.getSpu().getCreateAt(),
                latest(sku.getSpu().getUpdateAt(), sku.getUpdateAt()),
                sku.getSpu().getCustomizationDescription(),
                sku.getSpu().getAftersalePolicy());
    }

    /** 图集按 sort_no 保序；款的主图在 sort_no 里排第一，不需要额外标记。 */
    private Map<String, List<String>> galleriesOf(List<String> spuIds) {
        Map<String, List<String>> galleries = new HashMap<>();
        for (GoodsImage image : images.findBySpu_IdInOrderBySortNoAsc(spuIds)) {
            galleries.computeIfAbsent(image.getSpu().getId(), key -> new ArrayList<>())
                    .add(image.getUrl());
        }
        return galleries;
    }

    private static LocalDateTime latest(LocalDateTime first, LocalDateTime second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.isAfter(second) ? first : second;
    }
}
