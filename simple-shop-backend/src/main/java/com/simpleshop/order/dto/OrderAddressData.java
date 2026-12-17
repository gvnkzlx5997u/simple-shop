package com.simpleshop.order.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 补/改收货地址后的订单收货快照。只回收货三项与最近更新时间，
 * 订单状态、金额、明细都不受影响，前端按需重拉订单头即可。
 */
public record OrderAddressData(
        @JsonProperty("order_id") String orderId,
        @JsonProperty("receiver_name") String receiverName,
        @JsonProperty("receiver_phone") String receiverPhone,
        @JsonProperty("receiver_address") String receiverAddress,
        @JsonProperty("update_at") String updateAt) {
}
