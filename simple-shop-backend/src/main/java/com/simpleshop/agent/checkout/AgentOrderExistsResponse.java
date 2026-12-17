package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** 409 ORDER_ALREADY_EXISTS 的响应体：协议错误对象四键 + 原订单引用。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AgentOrderExistsResponse(
        @JsonProperty("type") String type,
        @JsonProperty("code") String code,
        @JsonProperty("message") String message,
        @JsonProperty("param") String param,
        @JsonProperty("order") AgentCheckoutOrder order) {
}
