package com.simpleshop.agent.checkout;

/**
 * 结算会话的落库状态。
 *
 * <p>三态独立于订单状态机：{@code COMPLETED} 只表示订单已生成，不表示已支付或已完成。
 * 会话不设过期，终态只能保持，不存在第三种中间状态。
 */
public enum AgentCheckoutSessionStatus {
    IN_PROGRESS,
    COMPLETED,
    CANCELED
}
