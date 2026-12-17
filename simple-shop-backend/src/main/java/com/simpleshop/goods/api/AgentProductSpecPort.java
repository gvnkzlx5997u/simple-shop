package com.simpleshop.goods.api;

import java.util.List;
import java.util.Optional;

/**
 * 商家智能体的只读规格查询端口。
 *
 * <p>feed 的 id 是 SKU id，而面向买家的商品详情接口按 SPU id 查询；这个端口把两者分开，
 * 让智能体只凭平台上下文里的 feed id 就能定位当前变体和同款兄弟变体。只返回在售款的
 * 实时库存/价格/规格，不暴露实体或可写操作。
 */
public interface AgentProductSpecPort {

    /** 按 SKU id 查在售变体；下架或不存在返回空。 */
    Optional<FeedSkuRow> findOnSaleSku(String skuId);

    /** 同一款的全部在售变体（包含当前变体）；款已下架返回空。 */
    List<FeedSkuRow> findOnSaleSiblings(String spuId);

    /** 按商城既有检索口径找在售 SKU，最多返回 limit 行；空关键词可列出当前在售商品。 */
    List<FeedSkuRow> searchOnSale(String keyword, int limit);
}
