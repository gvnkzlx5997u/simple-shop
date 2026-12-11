package com.simpleshop.order.service;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.inventory.api.StockPort;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderItem;

/**
 * 取消/超时后的库存回补：三条取消路径共用一处，避免各写一遍漏掉分支。
 *
 * <p>只对「已扣减且未回补」的订单生效。**Web 订单在成交前从不扣库存**，所以
 * {@code stockDeductedAt} 恒为空，本方法对它们是空操作——改造前后行为一致。
 *
 * <p>不自动把下架商品重新上架：商品下架是卖家的决定，回补只把可售数量加回去，
 * 卖家复售时商品仍在架上（若因售罄下架，需要卖家重新上架），与本仓库既有口径一致。
 */
@Component
public class OrderStockRestorer {

    private final StockPort stockPort;

    public OrderStockRestorer(StockPort stockPort) {
        this.stockPort = stockPort;
    }

    public void restoreIfNeeded(Order order) {
        if (order.getStockDeductedAt() == null || order.getStockRestoredAt() != null) {
            return;
        }
        Map<String, Integer> quantities = new LinkedHashMap<>();
        for (OrderItem item : order.getItems()) {
            quantities.merge(item.getGoodsId(), item.getQuantity(), Integer::sum);
        }
        if (quantities.isEmpty()) {
            return;
        }
        stockPort.restoreAll(quantities);
        order.markStockRestoredAt(DatabaseTimeProvider.utcNow());
    }
}
