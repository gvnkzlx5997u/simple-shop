package com.simpleshop.goods.service;

import com.simpleshop.goods.dto.GoodsDetailData;
import com.simpleshop.goods.dto.GoodsPublishRequest;
import com.simpleshop.goods.dto.GoodsUpdateRequest;

/**
 * 卖家商品写操作：发布、库存、下架与改挂。
 *
 * <p>手动下架是终态，没有重新上架接口；库存耗尽的商品补货后由库存写入自动上架。
 */
public interface SellerGoodsService {

    GoodsDetailData publish(GoodsPublishRequest request);

    /** 按变体改库存：id 是款，skuId 是变体。 */
    GoodsDetailData updateStock(String id, String skuId, Integer stockValue);

    GoodsDetailData offShelf(String id);

    GoodsDetailData changeCategory(String id, String categoryId);

    /** 发布后编辑款级字段（名称、类别、描述、属性、定制描述与售后政策）；不含 SKU、价格与库存。 */
    GoodsDetailData edit(String id, GoodsUpdateRequest request);
}
