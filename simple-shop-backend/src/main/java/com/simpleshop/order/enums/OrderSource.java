package com.simpleshop.order.enums;

/**
 * 订单来源：谁下的单。
 *
 * <p>存量订单一律 {@code WEB}（迁移里 {@code DEFAULT 'WEB'} 直接归位）。加这个标记不是为了
 * 给 agent 单另开状态机——订单仍然只有一套七态；它只决定「库存在什么时候扣」：
 * WEB 成交才扣、AGENT 在 {@code complete} 时扣。判断扣没扣看的是时间戳列，不看本字段。
 */
public enum OrderSource {

    /** 商城页面下单。 */
    WEB,

    /** 平台智能体经结算会话下单。 */
    AGENT
}
