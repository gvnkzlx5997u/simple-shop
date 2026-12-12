package com.simpleshop.goods.api;

import java.util.Collection;

/**
 * 成交后的商品状态联动：由 goods 实现，订单完成事务内调用。
 *
 * <p>库存是独立聚合，订单不直接改商品表；这里只负责把「整款所有变体都卖空」的款
 * 落到已下架（SOLD_OUT）。只卖空部分变体时款仍在售，其余变体照常可买。
 */
public interface SkuSalePort {

    /**
     * 成交扣减后把「所有变体库存都为 0」的在售款置为已下架（SOLD_OUT）。
     *
     * <p>参数是本次扣减涉及的 SKU；实现按款聚合判断。已下架的款保持原原因，
     * 不因为一次成交被改写。
     */
    void markSoldOut(Collection<String> skuIds);
}