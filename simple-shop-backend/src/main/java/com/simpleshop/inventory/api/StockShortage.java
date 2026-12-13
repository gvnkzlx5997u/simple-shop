package com.simpleshop.inventory.api;

/**
 * 一条库存缺口：某 SKU 需要多少、当前可用多少。下单/成交时整单拒绝，
 * 调用方把它拼进错误消息，前端据此提示缺货。
 */
public record StockShortage(String skuId, int required, int available) {
}