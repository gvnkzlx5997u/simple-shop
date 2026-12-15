package com.simpleshop.goods.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.goods.api.SkuSnapshot;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.inventory.api.StockPort;

/**
 * SKU 只读端口实现：一次性取到款、类别链、主图与库存，避免调用方感知实体与懒加载。
 */
@Component
public class SkuQueryAdapter implements SkuQueryPort {

    private final GoodsSkuRepository skus;
    private final GoodsImageRepository images;
    private final StockPort stockPort;

    public SkuQueryAdapter(
            GoodsSkuRepository skus, GoodsImageRepository images, StockPort stockPort) {
        this.skus = skus;
        this.images = images;
        this.stockPort = stockPort;
    }

    @Override
    public SkuSnapshot require(String skuId) {
        String id = skuId == null ? "" : skuId.trim();
        if (id.isEmpty()) {
            throw new BusinessException(ErrorCode.GOODS_NOT_FOUND);
        }
        GoodsSku sku = skus.findDetailById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.GOODS_NOT_FOUND));
        String mainImage = images.findMainBySpuId(sku.getSpu().getId())
                .map(GoodsImage::getUrl)
                .orElse(null);
        return snapshot(sku, mainImage, stockPort.availableOf(id));
    }

    @Override
    public Map<String, SkuSnapshot> snapshotsOf(Collection<String> skuIds) {
        List<String> ids = normalizedSorted(skuIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<GoodsSku> rows = skus.findDetailsByIdIn(ids);
        if (rows.isEmpty()) {
            return Map.of();
        }
        Map<String, String> mainImages = mainImagesOf(rows.stream()
                .map(row -> row.getSpu().getId())
                .distinct()
                .toList());
        // 库存按实际查到的 SKU 读：入参里不存在的 id 本来就不该出现在结果里，也不能拿它
        // 去库存端口要行（那里会报「stock row missing」）。快照端口允许查不到，由调用方判定。
        Map<String, Integer> stocks = stockPort.availableAll(
                rows.stream().map(GoodsSku::getId).toList());
        Map<String, SkuSnapshot> result = new HashMap<>();
        for (GoodsSku sku : rows) {
            String id = sku.getId();
            result.put(id, snapshot(
                    sku, mainImages.get(sku.getSpu().getId()), stocks.getOrDefault(id, 0)));
        }
        return Map.copyOf(result);
    }

    @Override
    public List<SkuSnapshot> lockForOrder(Collection<String> skuIds) {
        List<String> ids = normalizedSorted(skuIds);
        if (ids.isEmpty()) {
            return List.of();
        }

        // 逐行按 SKU ID 升序加锁，而不是一条 IN 查询：IN 的加锁顺序由执行计划决定，
        // 升序逐行才能保证两笔交叉下单不会互相等待成环。
        List<GoodsSku> locked = new ArrayList<>(ids.size());
        for (String id : ids) {
            skus.findWithLockById(id).ifPresent(locked::add);
        }

        // 只回 SKU 与款自身字段：主图与库存都不查——成交路径紧接着要在库存行上加写锁，
        // 先把库存读进持久化上下文会让后续校验拿到旧数量，放过超卖。
        List<SkuSnapshot> snapshots = new ArrayList<>(locked.size());
        for (GoodsSku sku : locked) {
            snapshots.add(snapshot(sku, null, 0));
        }
        return snapshots;
    }

    @Override
    public List<String> skuIdsOfSpu(String spuId) {
        String id = spuId == null ? "" : spuId.trim();
        return id.isEmpty() ? List.of() : skus.findIdsBySpuId(id);
    }

    @Override
    public Map<String, String> spuIdsOf(Collection<String> skuIds) {
        List<String> ids = normalizedSorted(skuIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        for (GoodsSku sku : skus.findDetailsByIdIn(ids)) {
            result.put(sku.getId(), sku.getSpu().getId());
        }
        return Map.copyOf(result);
    }

    private Map<String, String> mainImagesOf(Collection<String> spuIds) {
        Map<String, String> mainImages = new HashMap<>();
        for (GoodsImage image : images.findBySpu_IdInOrderBySortNoAsc(spuIds)) {
            if (image.isMain()) {
                mainImages.putIfAbsent(image.getSpu().getId(), image.getUrl());
            }
        }
        return mainImages;
    }

    private static SkuSnapshot snapshot(GoodsSku sku, String spuMainImage, int stock) {
        String image = sku.getImageUrl() == null || sku.getImageUrl().isBlank()
                ? spuMainImage
                : sku.getImageUrl();
        return new SkuSnapshot(
                sku.getId(),
                sku.getSpu().getId(),
                sku.getSpu().getName(),
                sku.getSpecText(),
                sku.getPrice(),
                sku.getSpu().getStatus(),
                sku.getSpu().getCategory().getL1().getName(),
                sku.getSpu().getCategory().getName(),
                sku.getSpu().getCreateAt(),
                image,
                stock,
                sku.getSpu().getOffShelfReason());
    }

    /**
     * 去空、去重、按 ID 升序。批量读也用它，让加锁路径与只读路径共用同一套归一化，
     * 不会出现「加锁路径忘了排序」这种改错地方的隐患。
     */
    private static List<String> normalizedSorted(Collection<String> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return List.of();
        }
        TreeSet<String> ids = new TreeSet<>();
        for (String raw : skuIds) {
            if (raw == null) {
                continue;
            }
            String id = raw.trim();
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
    }
}
