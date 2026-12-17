package com.simpleshop.agent.checkout;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.goods.api.SkuSalePort;
import com.simpleshop.goods.api.SkuSnapshot;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.inventory.api.StockPort;
import com.simpleshop.inventory.api.StockShortage;

/**
 * 智能体下单时的库存扣减组件：智能体「complete 即扣」这条路径只在这里发生。
 *
 * <p>为什么单独成组件并放在 agent 包：商城是「成交才扣」，智能体是「下单即扣」，
 * 两条路径由包依赖门禁隔开，合并必须先改门禁。这里只经 goods.api / inventory.api 端口。
 *
 * <p>顺序固定：按 SKU 升序加锁（lockForOrder）→ 校验在售 → 批量校验并扣减库存
 * （deductAll 全成或全败）→ 扣减后把售罄的款下架。任何一步拒绝都整单拒绝、一行不扣。
 */
@Component
public class AgentStockDeductor {

    private final SkuQueryPort skus;
    private final StockPort stocks;
    private final SkuSalePort sale;

    public AgentStockDeductor(SkuQueryPort skus, StockPort stocks, SkuSalePort sale) {
        this.skus = skus;
        this.stocks = stocks;
        this.sale = sale;
    }

    /**
     * 校验并扣减会话行项对应的库存。
     *
     * @param rows 会话行项，顺序用于错误 param 定位
     * @throws AgentException 缺 SKU 404；已下架或库存不足 409 STOCK_NOT_ENOUGH
     */
    public void deductForComplete(List<AgentCheckoutSessionItem> rows) {
        if (rows == null || rows.isEmpty()) {
            throw AgentException.invalidParams("line_items must contain at least one item", "$.line_items");
        }
        List<String> skuIds = rows.stream().map(AgentCheckoutSessionItem::getSkuId).toList();
        Map<String, SkuSnapshot> locked = skus.lockForOrder(skuIds).stream()
                .collect(Collectors.toMap(SkuSnapshot::id, Function.identity()));

        for (int index = 0; index < rows.size(); index++) {
            AgentCheckoutSessionItem row = rows.get(index);
            SkuSnapshot snapshot = locked.get(row.getSkuId());
            if (snapshot == null) {
                throw AgentException.invalid(
                        HttpStatus.NOT_FOUND, AgentErrorCodes.PRODUCT_NOT_FOUND,
                        "product not found", "$.line_items[" + index + "].id");
            }
            if (snapshot.status() != GoodsStatus.ON_SALE) {
                throw stockNotEnough(
                        "sku " + row.getSkuId() + " is not on sale", index);
            }
        }

        Map<String, Integer> required = new LinkedHashMap<>();
        for (AgentCheckoutSessionItem row : rows) {
            required.put(row.getSkuId(), row.getQuantity());
        }
        List<StockShortage> shortages = stocks.deductAll(required);
        if (!shortages.isEmpty()) {
            // 库存端口按 SKU 升序返回缺口，这里改按会话行项顺序取第一条，
            // 让 param 指向调用方在 line_items 里最先看到的那条缺货行。
            StockShortage first = shortages.stream()
                    .min(Comparator.comparingInt(shortage -> indexOfSku(rows, shortage.skuId())))
                    .orElseThrow();
            throw stockNotEnough(
                    "insufficient stock for sku " + first.skuId()
                            + ": needs " + first.required() + ", has " + first.available(),
                    indexOfSku(rows, first.skuId()));
        }
        // 扣减后若某款全部变体归零，置为售罄下架，与商城成交扣减后的口径一致。
        sale.markSoldOut(skuIds);
    }

    private static int indexOfSku(List<AgentCheckoutSessionItem> rows, String skuId) {
        for (int index = 0; index < rows.size(); index++) {
            if (rows.get(index).getSkuId().equals(skuId)) {
                return index;
            }
        }
        return 0;
    }

    private static AgentException stockNotEnough(String message, int lineIndex) {
        return AgentException.invalid(
                HttpStatus.CONFLICT, AgentErrorCodes.STOCK_NOT_ENOUGH, message,
                "$.line_items[" + lineIndex + "].quantity");
    }
}
