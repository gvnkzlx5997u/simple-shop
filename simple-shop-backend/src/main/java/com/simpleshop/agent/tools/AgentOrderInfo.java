package com.simpleshop.agent.tools;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 订单工具的出参：只给回答需要的订单事实。
 *
 * <p>没有收货人姓名/电话/地址、买家标识、平台引用或订单内部 id；时间沿用全仓口径为
 * UTC（无时区后缀），由系统提示词要求模型换算成北京时间表述。
 */
public record AgentOrderInfo(
        @JsonProperty("order_no") String orderNo,
        @JsonProperty("status") String status,
        @JsonProperty("status_label") String statusLabel,
        @JsonProperty("total_amount_cents") int totalAmountCents,
        @JsonProperty("created_at") LocalDateTime createdAt,
        @JsonProperty("paid_at") LocalDateTime paidAt,
        @JsonProperty("carrier") String carrier,
        @JsonProperty("tracking_no") String trackingNo,
        @JsonProperty("logistics_remark") String logisticsRemark,
        @JsonProperty("items") List<AgentOrderItemInfo> items) {

    public AgentOrderInfo {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
