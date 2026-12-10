package com.simpleshop.agent.money;

import java.math.BigDecimal;

/**
 * 元 / 分换算的唯一入口：智能体协议要求金额是整数分，商城库内是两位小数的元。
 *
 * <p>换算只发生在边界（agent DTO），库与存量接口不动。为什么不改库：改金额类型会牵动
 * 订单快照、支付、售后退款与全部 E2E，收益只是省一次换算。
 *
 * <p>为什么用 {@code intValueExact} 而不是 {@code intValue}：后者对非整分是静默截断，
 * 少一分钱不会报错，只会在对账时变成一个查不出来的差异。非整分直接抛，把错误暴露在
 * 造数的那一步，而不是成交之后。
 *
 * <p>上限：{@code decimal(8,2)} 的最大值是 999999.99 元 = 99_999_999 分，{@code int} 装得下。
 */
public final class Cents {

    private Cents() {
    }

    /**
     * 元 → 分。传入 null、负数或超过两位小数时抛 {@link IllegalArgumentException}。
     */
    public static int fromYuan(BigDecimal yuan) {
        if (yuan == null) {
            throw new IllegalArgumentException("amount must not be null");
        }
        if (yuan.signum() < 0) {
            throw new IllegalArgumentException("amount must not be negative: " + yuan.toPlainString());
        }
        try {
            return yuan.movePointRight(2).intValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("amount must be a whole number of cents: " + yuan.toPlainString(), ex);
        }
    }

    /**
     * 分 → 元，保留两位小数；用于把 agent 的整数分写回商城的 {@code BigDecimal} 字段。
     */
    public static BigDecimal toYuan(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }
}
