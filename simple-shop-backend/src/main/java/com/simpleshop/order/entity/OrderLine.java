package com.simpleshop.order.entity;

import java.math.BigDecimal;

/**
 * 一条待落库的订单明细：SKU 引用与下单快照。
 *
 * <p>由下单服务按 SKU 当前状态组装后交给 {@link Order#place}，订单只在构造时接收一次，
 * 之后不再修改明细，避免出现「先建空订单再补行」的半成品。
 *
 * <p>{@code specText} 是下单时的规格快照（黑 / 500ml）：SKU 行以后不删，但规格展示串
 * 可能因数据修正变化，历史订单仍按快照显示。
 */
public record OrderLine(
        String skuId,
        String goodsName,
        String specText,
        BigDecimal unitPrice,
        int quantity) {
}