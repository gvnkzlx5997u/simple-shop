package com.simpleshop.order.service.impl;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.api.PageQuery;
import com.simpleshop.common.api.PageResponse;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.order.dto.OrderData;
import com.simpleshop.order.dto.OrderItemsData;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.repository.OrderRepository;
import com.simpleshop.order.service.OrderQuerySupport;
import com.simpleshop.order.service.SellerOrderQueryService;

/**
 * 卖家订单查询：订单管理、按客户、按商品共用同一套返回结构，只是筛选条件不同。
 *
 * <p>「按商品」的入参仍是款 ID：卖家心智里没有 SKU 概念，选一款就要看到含它任一变体的订单。
 * 查询前把款展开成 SKU 集合，款下没有变体时直接返回空页。
 */
@Service
public class SellerOrderQueryServiceImpl implements SellerOrderQueryService {

    private final OrderRepository orders;
    private final OrderQuerySupport support;
    private final SkuQueryPort skuQuery;

    public SellerOrderQueryServiceImpl(
            OrderRepository orders, OrderQuerySupport support, SkuQueryPort skuQuery) {
        this.orders = orders;
        this.support = support;
        this.skuQuery = skuQuery;
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderData> list(
            String status, String buyerId, String goodsId, Integer page, Integer pageSize) {
        PageQuery pageQuery = support.pageQuery(page, pageSize);
        String spuId = TextRules.trimToNull(goodsId);
        Page<Order> result;
        if (spuId == null) {
            result = orders.search(
                    support.status(status),
                    TextRules.trimToNull(buyerId),
                    pageQuery.pageable());
        } else {
            List<String> skuIds = skuQuery.skuIdsOfSpu(spuId);
            if (skuIds.isEmpty()) {
                return PageResponse.of(
                        List.of(), pageQuery.page(), pageQuery.pageSize(), 0);
            }
            result = orders.searchBySkuIds(
                    support.status(status),
                    TextRules.trimToNull(buyerId),
                    skuIds,
                    pageQuery.pageable());
        }
        return support.pageResponse(result, pageQuery);
    }

    @Transactional(readOnly = true)
    public OrderData detail(String orderId) {
        return support.data(require(orderId));
    }

    @Transactional(readOnly = true)
    public OrderItemsData items(String orderId) {
        Order order = require(orderId);
        return new OrderItemsData(support.items(order.getId()));
    }

    private Order require(String orderId) {
        String id = orderId == null ? "" : orderId.trim();
        return orders.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
    }
}