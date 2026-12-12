package com.simpleshop.inventory.service.impl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.inventory.api.StockPort;
import com.simpleshop.inventory.api.StockShortage;
import com.simpleshop.inventory.entity.SkuStock;
import com.simpleshop.inventory.repository.SkuStockRepository;

/**
 * 库存端口实现：库存行独立加锁，商品行不参与库存读写。
 */
@Service
public class StockServiceImpl implements StockPort {

    private final SkuStockRepository stocks;

    public StockServiceImpl(SkuStockRepository stocks) {
        this.stocks = stocks;
    }

    @Override
    @Transactional
    public void initialize(String skuId, int available) {
        stocks.saveAndFlush(SkuStock.initialize(skuId, available));
    }

    @Override
    @Transactional(readOnly = true)
    public int availableOf(String skuId) {
        return require(skuId).getAvailable();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Integer> availableAll(Collection<String> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return Map.of();
        }
        Collection<String> ids = new LinkedHashSet<>(skuIds);
        List<SkuStock> rows = stocks.findBySkuIdIn(ids);
        Map<String, Integer> result = new HashMap<>(rows.size());
        for (SkuStock row : rows) {
            result.put(row.getSkuId(), row.getAvailable());
        }
        for (String id : ids) {
            if (!result.containsKey(id)) {
                throw new IllegalStateException("stock row missing for sku " + id);
            }
        }
        return Map.copyOf(result);
    }

    @Override
    @Transactional
    public void setAvailable(String skuId, int available) {
        SkuStock stock = lock(skuId);
        stock.setAvailable(available);
        stocks.saveAndFlush(stock);
    }

    @Override
    @Transactional
    public List<StockShortage> deductAll(Map<String, Integer> quantities) {
        Map<String, Integer> required = normalize(quantities);
        if (required.isEmpty()) {
            return List.of();
        }

        // 先按 ID 升序把库存行全部锁住，再统一校验、统一扣减：
        // 顺序固定才不会与另一笔成交交叉等待，也不会出现扣了一半才发现不够。
        Map<String, SkuStock> locked = new HashMap<>(required.size());
        for (String skuId : required.keySet()) {
            locked.put(skuId, lock(skuId));
        }

        List<StockShortage> shortages = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : required.entrySet()) {
            SkuStock stock = locked.get(entry.getKey());
            if (stock.getAvailable() < entry.getValue()) {
                shortages.add(new StockShortage(
                        entry.getKey(), entry.getValue(), stock.getAvailable()));
            }
        }
        if (!shortages.isEmpty()) {
            return List.copyOf(shortages);
        }

        for (Map.Entry<String, Integer> entry : required.entrySet()) {
            locked.get(entry.getKey()).deduct(entry.getValue());
        }
        stocks.saveAllAndFlush(locked.values());
        return List.of();
    }

    @Override
    @Transactional
    public void restoreAll(Map<String, Integer> quantities) {
        Map<String, Integer> required = normalize(quantities);
        if (required.isEmpty()) {
            return;
        }
        // 与 deductAll 相同的加锁顺序：混合两种操作时也不会形成环。
        Map<String, SkuStock> locked = new HashMap<>(required.size());
        for (String skuId : required.keySet()) {
            locked.put(skuId, lock(skuId));
        }
        for (Map.Entry<String, Integer> entry : required.entrySet()) {
            locked.get(entry.getKey()).restore(entry.getValue());
        }
        stocks.saveAllAndFlush(locked.values());
    }

    /** 归一化数量表：去掉空 ID、按 ID 升序，数量必须为正。 */
    private static Map<String, Integer> normalize(Map<String, Integer> quantities) {
        Map<String, Integer> required = new TreeMap<>();
        if (quantities == null) {
            return required;
        }
        for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
            String skuId = normalize(entry.getKey());
            int quantity = entry.getValue() == null ? 0 : entry.getValue();
            if (quantity < 1) {
                throw new IllegalArgumentException("quantity must be at least 1 for sku " + skuId);
            }
            required.put(skuId, quantity);
        }
        return required;
    }

    private SkuStock require(String skuId) {
        String id = normalize(skuId);
        return stocks.findById(id)
                .orElseThrow(() -> new IllegalStateException("stock row missing for sku " + id));
    }

    private SkuStock lock(String skuId) {
        String id = normalize(skuId);
        return stocks.findWithLockBySkuId(id)
                .orElseThrow(() -> new IllegalStateException("stock row missing for sku " + id));
    }

    private static String normalize(String skuId) {
        String id = skuId == null ? "" : skuId.trim();
        if (id.isEmpty()) {
            throw new IllegalStateException("sku id is required for stock access");
        }
        return id;
    }
}