package com.simpleshop.goods.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.api.PageResponse;
import com.simpleshop.goods.dto.GoodsDetailData;
import com.simpleshop.goods.dto.GoodsSummaryData;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.goods.service.BuyerGoodsQueryService;
import com.simpleshop.goods.service.GoodsCatalogReader;
import com.simpleshop.goods.service.GoodsQuerySupport;

/**
 * 公共商品查询：列表/搜索与详情都只返回在售款，已下架款对买家不可见。
 */
@Service
public class BuyerGoodsQueryServiceImpl implements BuyerGoodsQueryService {

    private final GoodsSpuRepository spus;
    private final GoodsQuerySupport querySupport;
    private final GoodsCatalogReader catalog;

    public BuyerGoodsQueryServiceImpl(
            GoodsSpuRepository spus,
            GoodsQuerySupport querySupport,
            GoodsCatalogReader catalog) {
        this.spus = spus;
        this.querySupport = querySupport;
        this.catalog = catalog;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<GoodsSummaryData> list(
            String keyword, String categoryId, Integer page, Integer pageSize) {
        return catalog.list(
                GoodsStatus.ON_SALE,
                null,
                querySupport.category(categoryId),
                querySupport.terms(keyword),
                querySupport.page(page, pageSize));
    }

    @Override
    @Transactional(readOnly = true)
    public GoodsDetailData detail(String id) {
        GoodsSpu spu = spus.findDetailById(requireId(id))
                .orElseThrow(() -> new BusinessException(ErrorCode.GOODS_NOT_FOUND));
        if (!spu.isOnSale()) {
            throw new BusinessException(ErrorCode.GOODS_NOT_FOUND);
        }
        return catalog.detail(spu);
    }

    private static String requireId(String id) {
        if (id == null || id.isBlank()) {
            throw new BusinessException(ErrorCode.GOODS_NOT_FOUND);
        }
        return id.trim();
    }
}