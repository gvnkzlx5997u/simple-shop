package com.simpleshop.goods.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * SKU 只读查询端口：由 goods 实现，供订单、购物车、收藏取快照，调用方不感知实体与懒加载。
 *
 * <p>调用方只能拿到 {@link SkuSnapshot}。三个方法按用途分开，不要互相替代：单件操作走
 * {@link #require(String)}；列表展示走 {@link #snapshotsOf(Collection)}（不加锁）；下单这类
 * 需要与并发下架互斥的写路径走 {@link #lockForOrder(Collection)}（加写锁）。
 */
public interface SkuQueryPort {

    SkuSnapshot require(String skuId);

    /**
     * 批量取快照，返回以 SKU ID 为键的映射；入参里的空值与重复值会被忽略，不存在的 SKU
     * 不出现在结果中。
     *
     * <p>本方法不加锁，只用于读。列表类场景必须走本方法一次取回，不要循环调用
     * {@link #require(String)}；写路径若需保证「取到快照后商品不会被并发下架」，
     * 用 {@link #lockForOrder(Collection)}。
     */
    Map<String, SkuSnapshot> snapshotsOf(Collection<String> skuIds);

    /**
     * 下单前按 SKU 行加写锁并取下单快照。
     *
     * <p>加锁顺序固定为 SKU ID 升序：两笔订单交叉下单时不会互相等待成环。
     * 不存在的 SKU 不出现在返回列表里，由调用方判定为「商品不存在」。
     *
     * <p>返回的快照只保证 SKU 与款自身字段：{@code mainImageUrl} 恒为 {@code null}、
     * {@code stock} 恒为 {@code 0}。这不是实现偷懒——成交路径紧接着要在库存行上加写锁扣减，
     * 若本方法先把库存实体读进持久化上下文，后面的加锁查询会拿缓存里的旧数量校验，
     * 两笔订单会同时通过而超卖。下单要判断库存，请另取库存聚合的实时值。
     */
    List<SkuSnapshot> lockForOrder(Collection<String> skuIds);

    /** 卖家按款筛订单：把款展开成 SKU 集合，款下没有变体时返回空表。 */
    List<String> skuIdsOfSpu(String spuId);

    /**
     * 批量取 SKU 到款的归属。订单项只存 SKU，回详情页需要款 ID；
     * 单独一个轻量方法，不掺杂库存读取（历史订单展示不该因库存行缺失而失败）。
     */
    Map<String, String> spuIdsOf(Collection<String> skuIds);
}