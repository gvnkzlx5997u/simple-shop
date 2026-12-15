package com.simpleshop.agent.cart;

/**
 * 智能体购物车的落库状态。
 *
 * <p>过期不写第三个值，由 {@code expires_at} 与当前时间比较派生；到期由清理任务删行。
 */
public enum AgentCartStatus {
    ACTIVE,
    CANCELED
}
