package com.simpleshop.goods.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

import com.simpleshop.goods.api.SkuSalePort;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.inventory.api.StockPort;

/**
 * 成交后的款状态联动：整款所有变体库存都为 0 时置为已售下架。
 *
 * <p>由本包判断「款下是否还有货」，订单只需要把本单涉及的 SKU 交过来，
 * 不用关心库存聚合与款状态之间的换算。只卖空部分变体时款仍在售，其余变体照常可买。
 */
@Component
public class SkuSaleAdapter implements SkuSalePort {

    private final GoodsSpuRepository spus;
    private final GoodsSkuRepository skus;
    private final StockPort stockPort;

    public SkuSaleAdapter(
            GoodsSpuRepository spus, GoodsSkuRepository skus, StockPort stockPort) {
        this.spus = spus;
        this.skus = skus;
        this.stockPort = stockPort;
    }

    @Override
    public void markSoldOut(Collection<String> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return;
        }
        Set<String> normalized = new TreeSet<>();
        for (String raw : skuIds) {
            if (raw != null && !raw.isBlank()) {
                normalized.add(raw.trim());
            }
        }
        if (normalized.isEmpty()) {
            return;
        }

        Map<String, List<String>> skuIdsBySpu = skuIdsBySpu(normalized);
        for (Map.Entry<String, List<String>> entry : skuIdsBySpu.entrySet()) {
            GoodsSpu spu = spus.findWithLockById(entry.getKey()).orElse(null);
            if (spu == null || !spu.isOnSale()) {
                continue;
            }
            List<String> allSkuIds = skus.findIdsBySpuId(spu.getId());
            if (!allSoldOut(allSkuIds)) {
                continue;
            }
            spu.offShelf(OffShelfReason.SOLD_OUT);
            spus.saveAndFlush(spu);
        }
    }

    private Map<String, List<String>> skuIdsBySpu(Set<String> skuIds) {
        Map<String, List<String>> result = new TreeMap<>();
        for (GoodsSku sku : skus.findDetailsByIdIn(skuIds)) {
            result.computeIfAbsent(sku.getSpu().getId(), ignored -> new java.util.ArrayList<>())
                    .add(sku.getId());
        }
        return result;
    }

    private boolean allSoldOut(List<String> skuIds) {
        if (skuIds.isEmpty()) {
            return true;
        }
        Map<String, Integer> stocks = stockPort.availableAll(skuIds);
        for (Integer available : stocks.values()) {
            if (available != null && available > 0) {
                return false;
            }
        }
        return true;
    }
}