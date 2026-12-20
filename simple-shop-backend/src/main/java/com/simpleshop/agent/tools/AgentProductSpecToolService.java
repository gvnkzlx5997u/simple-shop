package com.simpleshop.agent.tools;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.money.Cents;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.goods.api.AgentProductSpecPort;
import com.simpleshop.goods.api.FeedSkuRow;

/**
 * 面向模型工具的只读规格查询：把商品域行翻译成稳定、无内部实体的 JSON 形状。
 *
 * <p>不缓存：每次工具调用都从 {@link AgentProductSpecPort} 读当前价/库存/上下架。
 * 只在售款可见；上下文里的旧 SKU 若已下架，按不存在处理而不是把旧数据喂给模型。
 */
@Service
public class AgentProductSpecToolService {

    static final int MAX_LIMIT = 20;
    private static final int MAX_KEYWORD_LENGTH = 100;

    private final AgentProductSpecPort products;

    public AgentProductSpecToolService(AgentProductSpecPort products) {
        this.products = products;
    }

    public List<AgentSpecSearchItem> search(String keyword, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw AgentException.invalidParams(
                    "limit must be between 1 and " + MAX_LIMIT, "limit");
        }
        String value = keyword == null ? "" : keyword.trim();
        if (TextRules.charCount(value) > MAX_KEYWORD_LENGTH) {
            throw AgentException.invalidParams(
                    "keyword must be at most " + MAX_KEYWORD_LENGTH + " characters", "keyword");
        }
        return products.searchOnSale(value, limit).stream().map(AgentProductSpecToolService::item).toList();
    }

    public AgentSkuSpecs getSku(String skuId) {
        FeedSkuRow row = products.findOnSaleSku(skuId).orElseThrow(() -> AgentException.invalid(
                HttpStatus.NOT_FOUND, AgentErrorCodes.PRODUCT_NOT_FOUND, "product not found", null));
        List<AgentSpecVariant> variants = products.findOnSaleSiblings(row.spuId()).stream()
                .map(AgentProductSpecToolService::variant)
                .toList();
        return new AgentSkuSpecs(
                row.skuId(),
                row.skuCode() == null || row.skuCode().isBlank() ? null : row.skuCode(),
                row.name(),
                row.categoryL1Name() + "/" + row.categoryL2Name(),
                row.descriptionText() == null ? "" : row.descriptionText(),
                row.customizationDescription(),
                row.aftersalePolicy(),
                Cents.fromYuan(row.price()),
                row.stock(),
                row.stock() > 0,
                row.variantAttributes(),
                row.productAttributes(),
                variants);
    }

    private static AgentSpecSearchItem item(FeedSkuRow row) {
        return new AgentSpecSearchItem(
                row.skuId(),
                row.skuCode() == null || row.skuCode().isBlank() ? null : row.skuCode(),
                row.name(),
                row.categoryL1Name() + "/" + row.categoryL2Name(),
                row.customizationDescription(),
                row.aftersalePolicy(),
                row.variantAttributes(),
                Cents.fromYuan(row.price()),
                row.stock(),
                row.stock() > 0);
    }

    private static AgentSpecVariant variant(FeedSkuRow row) {
        return new AgentSpecVariant(
                row.skuId(),
                row.skuCode() == null || row.skuCode().isBlank() ? null : row.skuCode(),
                row.variantAttributes(),
                Cents.fromYuan(row.price()),
                row.stock(),
                row.stock() > 0);
    }
}
