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
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.goods.service.GoodsCatalogReader;
import com.simpleshop.goods.service.GoodsQuerySupport;
import com.simpleshop.goods.service.SellerGoodsQueryService;

/**
 * 卖家商品读操作：列表与详情。列表承担「历史商品」视图，按状态与下架原因筛选。
 */
@Service
public class SellerGoodsQueryServiceImpl implements SellerGoodsQueryService {

    private final GoodsSpuRepository spus;
    private final GoodsQuerySupport querySupport;
    private final GoodsCatalogReader catalog;

    public SellerGoodsQueryServiceImpl(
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
            String statusValue,
            String reasonValue,
            String categoryId,
            String keyword,
            Integer page,
            Integer pageSize) {
        GoodsStatus status = querySupport.status(statusValue);
        OffShelfReason reason = querySupport.offShelfReason(status, reasonValue);
        GoodsQuerySupport.CategoryFilter category = querySupport.category(categoryId);
        return catalog.list(
                status,
                reason,
                category,
                querySupport.terms(keyword),
                querySupport.page(page, pageSize));
    }

    @Override
    @Transactional(readOnly = true)
    public GoodsDetailData detail(String id) {
        GoodsSpu spu = spus.findDetailById(requireId(id))
                .orElseThrow(() -> new BusinessException(ErrorCode.GOODS_NOT_FOUND));
        return catalog.detail(spu);
    }

    private static String requireId(String id) {
        if (id == null || id.isBlank()) {
            throw new BusinessException(ErrorCode.GOODS_NOT_FOUND);
        }
        return id.trim();
    }
}