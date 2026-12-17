package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 结算会话的扁平行项，与 Cart 的嵌套行项刻意不共用 DTO。
 *
 * <p>对外行项 id 直接用 SKU id，金额为整数分；名称、单价在会话里已固化。
 */
public record AgentCheckoutLineItem(
        @JsonProperty("id") String id,
        @JsonProperty("name") String name,
        @JsonProperty("quantity") int quantity,
        @JsonProperty("unit_price") int unitPrice,
        @JsonProperty("line_total") long lineTotal) {
}
