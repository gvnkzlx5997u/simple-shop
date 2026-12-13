package com.simpleshop.goods.api;

/**
 * 智能体商品目录的只读端口：按变体分页给出**在售款**的商品信息。
 *
 * <p>与 {@link SkuQueryPort} 的分工：后者按 id 取快照，服务于加购、下单与订单展示；
 * 本端口是整目录遍历，服务于商品发现。合在一起会让「按 id 查」背上分页与在售过滤。
 *
 * <p>调用方拿到的只有 {@link FeedSkuRow}，不感知实体、类别链与库存表——也就不会在
 * 智能体包里触发懒加载或误写商品数据。
 */
public interface FeedQueryPort {

    /**
     * 取第 {@code page} 页（从 1 起）、每页 {@code size} 行的在售变体。
     *
     * <p>分页参数由调用方校验：本端口不认识「默认 50」「上限 100」这类协议口径，
     * 越界只表现为空页。
     */
    FeedPage page(int page, int size);
}
