package com.simpleshop.agent.idempotency;

/**
 * 幂等记录状态。只有两态：处理中与已完成。
 *
 * <p>没有「失败」态：一次请求失败后允许用同一个 key 重试，记录会被删掉而不是留一个终态。
 */
public enum IdempotencyStatus {

    IN_PROGRESS,

    COMPLETED
}
