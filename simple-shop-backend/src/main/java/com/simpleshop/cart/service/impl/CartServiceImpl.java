package com.simpleshop.cart.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.cart.dto.CartItemData;
import com.simpleshop.cart.dto.CartListData;
import com.simpleshop.cart.entity.CartItem;
import com.simpleshop.cart.repository.CartItemRepository;
import com.simpleshop.cart.service.CartService;
import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.text.UtcIso8601;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.goods.api.SkuSnapshot;
import com.simpleshop.goods.enums.GoodsStatus;

/**
 * 购物车服务：行按「买家 + SKU」唯一，失效与否由款状态在读取时派生，不落库。
 *
 * <p>加购/移出不写审计：这是高频浏览动作，没有可追责的业务后果，
 * 写进审计只会把下单、支付、售后这些真正要查的事件淹掉。
 */
@Service
public class CartServiceImpl implements CartService {

    private final CartItemRepository cartItems;
    private final SkuQueryPort skuQuery;

    public CartServiceImpl(CartItemRepository cartItems, SkuQueryPort skuQuery) {
        this.cartItems = cartItems;
        this.skuQuery = skuQuery;
    }

    @Override
    @Transactional
    public void add(String buyerId, String skuId) {
        String id = requireSkuId(skuId);
        SkuSnapshot sku = skuQuery.require(id);
        if (sku.status() != GoodsStatus.ON_SALE) {
            throw new BusinessException(ErrorCode.CART_GOODS_NOT_SELECTABLE);
        }
        // 重复加购靠唯一键幂等，不需要先查再插。
        cartItems.insertIfAbsent(Ids.next("CI"), buyerId, id, DatabaseTimeProvider.utcNow());
    }

    @Override
    @Transactional(readOnly = true)
    public CartListData list(String buyerId) {
        List<CartItem> rows = cartItems.findByBuyerIdOrderByCreateAtDescIdDesc(buyerId);
        if (rows.isEmpty()) {
            return new CartListData(List.of());
        }
        Map<String, SkuSnapshot> snapshots = skuQuery.snapshotsOf(
                rows.stream().map(CartItem::getSkuId).toList());
        List<CartItemData> items = new ArrayList<>(rows.size());
        for (CartItem row : rows) {
            SkuSnapshot sku = snapshots.get(row.getSkuId());
            if (sku == null) {
                // SKU 行永不物理删除，正常取不到说明数据被外部改坏，跳过而不是整页失败。
                continue;
            }
            items.add(new CartItemData(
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
        return new CartListData(items);
    }

    @Override
    @Transactional
    public void remove(String buyerId, String skuId) {
        String id = requireSkuId(skuId);
        // 行不存在时返回 0，同样算成功：重复移除必须幂等。
        cartItems.deleteByBuyerIdAndSkuId(buyerId, id);
    }

    private static String requireSkuId(String skuId) {
        String id = skuId == null ? "" : skuId.trim();
        if (id.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID);
        }
        return id;
    }
}