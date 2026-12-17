package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 完成下单的请求体：buyer 四字段均可选，用于补齐追溯与身份锚；shipping_address 可选。 */
public record AgentCheckoutCompleteRequest(
        @JsonProperty("buyer") AgentCheckoutBuyerRequest buyer,
        @JsonProperty("shipping_address") AgentShippingAddressRequest shippingAddress) {
}
