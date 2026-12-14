package com.simpleshop.goods.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.goods.api.FeedPage;
import com.simpleshop.goods.api.FeedQueryPort;
import com.simpleshop.goods.api.FeedSkuRow;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.support.SpecItem;
import com.simpleshop.inventory.api.StockPort;

/**
 * feed 端口实现：一次分页查询 + 两次批量补齐（图集、库存），不产生 N+1。
 *
 * <p>排序写在 JPQL 里（{@code create_at desc, id, sort_no}）：页码翻页必须靠确定性排序，
 * 只按创建时间会在同秒发布的商品之间漂移，翻页就会重复或漏行。
 */
@Component
public class FeedQueryAdapter implements FeedQueryPort {

    private final GoodsSkuRepository skus;
    private final GoodsImageRepository images;
    private final StockPort stockPort;

    public FeedQueryAdapter(
            GoodsSkuRepository skus, GoodsImageRepository images, StockPort stockPort) {
        this.skus = skus;
        this.images = images;
        this.stockPort = stockPort;
    }

    @Override
    @Transactional(readOnly = true)
    public FeedPage page(int page, int size) {
        Page<GoodsSku> result = skus.findPageBySpuStatus(
                GoodsStatus.ON_SALE, PageRequest.of(page - 1, size));
        List<GoodsSku> rows = result.getContent();
        if (rows.isEmpty()) {
            return new FeedPage(List.of(), result.getTotalElements());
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
        return new FeedPage(items, result.getTotalElements());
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
                latest(sku.getSpu().getUpdateAt(), sku.getUpdateAt()));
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
