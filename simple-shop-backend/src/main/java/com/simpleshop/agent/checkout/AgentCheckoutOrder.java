package com.simpleshop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 完成下单后返回的订单引用。
 *
 * <p>刻意不带订单状态：会话 completed 只表示订单已生成，订单仍从待支付起步，
 * 给了 status 就会有人把它当成「已支付」。
 */
public record AgentCheckoutOrder(
        @JsonProperty("id") String id,
        @JsonProperty("checkout_session_id") String checkoutSessionId,
        @JsonProperty("permalink_url") String permalinkUrl) {
}
