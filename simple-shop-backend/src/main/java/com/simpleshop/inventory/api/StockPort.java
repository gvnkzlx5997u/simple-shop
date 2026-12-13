package com.simpleshop.inventory.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 库存端口：库存是独立聚合，商品与交易只通过本端口读写。
 *
 * <p>键是 SKU：一个可下单单位一行库存，加锁与扣减都按 SKU 进行。
 */
public interface StockPort {

    /** 发布变体时初始化库存；available 必须 >= 1。 */
    void initialize(String skuId, int available);

    int availableOf(String skuId);

    Map<String, Integer> availableAll(Collection<String> skuIds);

    void setAvailable(String skuId, int available);

    /**
     * 成交时按明细数量一次性扣减：先按 SKU ID 升序锁住全部库存行，再整体校验，最后统一扣减。
     *
     * <p>全成或全败：返回非空列表表示有缺口，此时一行都没扣，调用方整单拒绝；
     * 返回空列表表示全部扣减成功。不出现部分扣减与负库存。
     */
    List<StockShortage> deductAll(Map<String, Integer> quantities);

    /**
     * 回补库存：取消或超时把之前扣减的数量加回去。
     *
     * <p>与 {@link #deductAll} 用同一套「按 SKU ID 升序锁行」的顺序，避免与成交扣减交叉等待。
     * 只加不减、不校验上限；调用方必须自己保证「这一单确实扣过且没回补过」。
     */
    void restoreAll(Map<String, Integer> quantities);
}