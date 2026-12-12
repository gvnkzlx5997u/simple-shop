package com.simpleshop.goods.service;

import java.util.List;

import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.support.SpecItem;

/**
 * 生成款级检索投影：名称 + 描述 + 款属性 + 全部变体规格 + 规格展示串 + SKU 编码。
 *
 * <p>为什么把变体规格也拼进款级检索列：买家搜「黑色 500ml 保温杯」时，命中的是款，
 * 列表再让他进入详情选规格；如果只搜款名或只搜单条 SKU，都会漏掉「同款另一规格」的命中。
 * 规格本身仍然结构化存在 SKU 上，这里只是检索用的冗余投影。
 */
public final class GoodsSearchTextBuilder {

    private static final int MAX_SEARCH_TEXT_LENGTH = 4000;

    private GoodsSearchTextBuilder() {
    }

    public static String build(
            String name,
            String descriptionText,
            List<SpecItem> attributes,
            List<GoodsSku> skus) {
        StringBuilder raw = new StringBuilder(512);
        append(raw, name);
        append(raw, descriptionText);
        appendItems(raw, attributes);
        if (skus != null) {
            for (GoodsSku sku : skus) {
                appendItems(raw, sku.getSpecs());
                append(raw, sku.getSpecText());
                append(raw, sku.getSkuCode());
            }
        }
        return truncate(SearchTextNormalizer.normalize(raw.toString()), MAX_SEARCH_TEXT_LENGTH);
    }

    /** 描述纯文本：只取 TEXT 块，按发布顺序拼接；块内换行保留，块间空一行。 */
    public static String descriptionText(List<String> textBlocks) {
        if (textBlocks == null || textBlocks.isEmpty()) {
            return null;
        }
        String joined = String.join("\n", textBlocks).trim();
        return joined.isEmpty() ? null : joined;
    }

    private static void appendItems(StringBuilder target, List<SpecItem> items) {
        if (items == null) {
            return;
        }
        for (SpecItem item : items) {
            append(target, item.getKey());
            append(target, item.getValue());
        }
    }

    private static void append(StringBuilder target, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (target.length() > 0) {
            target.append(' ');
        }
        target.append(value);
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value == null) {
            return "";
        }
        int count = value.codePointCount(0, value.length());
        if (count <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }
}