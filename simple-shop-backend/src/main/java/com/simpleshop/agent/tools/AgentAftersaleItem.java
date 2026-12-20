package com.simpleshop.agent.tools;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 售后工具的一条售后单：单号、状态与标签、处理结果与标签、退款金额分与时间。
 *
 * <p>未完成/已取消的单没有处理结果；退款金额与退款时间只在退款类已完成时存在，其余为 null。
 * {@code item_index} 是从 1 起、对应订单工具 items 数组的下标；同时带上该订单项的商品快照与
 * feed SKU id，便于多商品订单把售后记录和商品对应起来、读取该商品的专属售后政策。
 */
public record AgentAftersaleItem(
        @JsonProperty("aftersale_no") String aftersaleNo,
        @JsonProperty("status") String status,
        @JsonProperty("status_label") String statusLabel,
        @JsonProperty("result") String result,
        @JsonProperty("result_label") String resultLabel,
        @JsonProperty("refund_amount_cents") Integer refundAmountCents,
        @JsonProperty("refunded_at") LocalDateTime refundedAt,
        @JsonProperty("created_at") LocalDateTime createdAt,
        @JsonProperty("item_index") Integer itemIndex,
        @JsonProperty("product_id") String productId,
        @JsonProperty("goods_name") String goodsName,
        @JsonProperty("sku_spec") String skuSpec) {
}
