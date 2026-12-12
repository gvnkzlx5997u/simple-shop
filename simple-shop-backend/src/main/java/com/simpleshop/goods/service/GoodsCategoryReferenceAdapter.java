package com.simpleshop.goods.service;

import org.springframework.stereotype.Component;

import com.simpleshop.category.api.CategoryGoodsReferencePort;
import com.simpleshop.goods.repository.GoodsSpuRepository;

/**
 * 类别删除前的商品引用检查，由 goods 功能实现。
 */
@Component
public class GoodsCategoryReferenceAdapter implements CategoryGoodsReferencePort {

    private final GoodsSpuRepository goods;

    public GoodsCategoryReferenceAdapter(GoodsSpuRepository goods) {
        this.goods = goods;
    }

    @Override
    public boolean existsByCategoryId(String categoryL2Id) {
        return categoryL2Id != null && goods.existsByCategory_Id(categoryL2Id);
    }
}
