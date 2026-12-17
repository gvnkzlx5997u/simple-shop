package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/** complete 请求里可选的收货地址；平台智能体在对话中采集后随下单一起传入。 */
public record AgentShippingAddressRequest(
        @JsonProperty("recipient") String recipient,
        @JsonProperty("phone") String phone,
        @JsonProperty("address") String address) {
}
