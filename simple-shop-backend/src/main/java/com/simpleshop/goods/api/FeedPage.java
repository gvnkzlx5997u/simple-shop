package com.simpleshop.goods.api;

import java.util.List;

/**
 * 一页 feed 行 + 总行数。
 *
 * <p>{@code total} 是**变体行数**而不是款数：调用方按 {@code page * size >= total}
 * 判断翻完，给成款数会让它提前停下，漏掉多规格款的其余变体。
 */
public record FeedPage(List<FeedSkuRow> items, long total) {

    public FeedPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
