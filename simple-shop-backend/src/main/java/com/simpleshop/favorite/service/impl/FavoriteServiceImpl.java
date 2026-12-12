package com.simpleshop.favorite.service.impl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.api.PageQuery;
import com.simpleshop.common.api.PageResponse;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.text.UtcIso8601;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.favorite.api.FavoritePort;
import com.simpleshop.favorite.dto.FavoriteItemData;
import com.simpleshop.favorite.entity.Favorite;
import com.simpleshop.favorite.repository.FavoriteRepository;
import com.simpleshop.favorite.service.FavoriteService;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.goods.api.SkuSnapshot;
import com.simpleshop.goods.enums.GoodsStatus;

/**
 * 收藏服务。同时实现 {@link FavoritePort}，供购物车的转收藏调用；
 * 端口方法沿用调用方事务，不另开事务，否则「收藏写成功、购物车删失败」会留下半截状态。
 *
 * <p>收藏与购物车同粒度（SKU）：转收藏是「这条购物车行变成收藏行」，不会把同款多规格折叠成一条。
 * 收藏/取消收藏不写审计：与加购同属高频浏览动作，没有可追责的业务后果。
 */
@Service
public class FavoriteServiceImpl implements FavoriteService, FavoritePort {

    private final FavoriteRepository favorites;
    private final SkuQueryPort skuQuery;
    private final AppProperties properties;

    public FavoriteServiceImpl(
            FavoriteRepository favorites,
            SkuQueryPort skuQuery,
            AppProperties properties) {
        this.favorites = favorites;
        this.skuQuery = skuQuery;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void add(String buyerId, String skuId) {
        String id = requireSkuId(skuId);
        SkuSnapshot sku = skuQuery.require(id);
        if (sku.status() != GoodsStatus.ON_SALE) {
            throw new BusinessException(ErrorCode.FAVORITE_GOODS_NOT_SELECTABLE);
        }
        // 重复收藏靠唯一键幂等，不需要先查再插。
        favorites.insertIfAbsent(Ids.next("FV"), buyerId, id, DatabaseTimeProvider.utcNow());
    }

    @Override
    @Transactional
    public void remove(String buyerId, String skuId) {
        String id = requireSkuId(skuId);
        // 取消收藏不校验商品状态：失效行也必须能删。
        favorites.deleteByBuyerIdAndSkuId(buyerId, id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<FavoriteItemData> list(String buyerId, Integer page, Integer pageSize) {
        PageQuery query = PageQuery.of(page, pageSize, properties);
        Page<Favorite> rows = favorites.findByBuyerIdOrderByCreateAtDescIdDesc(buyerId, query.pageable());
        if (rows.isEmpty()) {
            return PageResponse.of(List.of(), query.page(), query.pageSize(), rows.getTotalElements());
        }
        Map<String, SkuSnapshot> snapshots = skuQuery.snapshotsOf(
                rows.stream().map(Favorite::getSkuId).toList());
        List<FavoriteItemData> items = new ArrayList<>(rows.getNumberOfElements());
        for (Favorite row : rows) {
            SkuSnapshot sku = snapshots.get(row.getSkuId());
            if (sku == null) {
                continue;
            }
            items.add(new FavoriteItemData(
                    sku.id(),
                    sku.spuId(),
                    sku.name(),
                    sku.specText(),
                    sku.price(),
                    sku.stock(),
                    sku.status(),
                    sku.offShelfReason(),
                    sku.mainImageUrl(),
                    sku.status() == GoodsStatus.ON_SALE,
                    UtcIso8601.of(row.getCreateAt())));
        }
        return PageResponse.of(items, query.page(), query.pageSize(), rows.getTotalElements());
    }

    @Override
    @Transactional
    public int addAll(String buyerId, Collection<String> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return 0;
        }
        int added = 0;
        for (String raw : skuIds) {
            String id = raw == null ? "" : raw.trim();
            if (id.isEmpty() || favorites.existsByBuyerIdAndSkuId(buyerId, id)) {
                continue;
            }
            favorites.insertIfAbsent(Ids.next("FV"), buyerId, id, DatabaseTimeProvider.utcNow());
            added++;
        }
        return added;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean favorited(String buyerId, String skuId) {
        // 只问「收藏行在不在」，不校验商品是否存在：商品没了收藏行也仍然存在。
        return favorites.existsByBuyerIdAndSkuId(buyerId, requireSkuId(skuId));
    }

    private static String requireSkuId(String skuId) {
        String id = skuId == null ? "" : skuId.trim();
        if (id.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID);
        }
        return id;
    }
}