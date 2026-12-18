package com.simpleshop.order.api;

import java.util.Optional;

/**
 * 商家智能体的只读订单查询端口。
 *
 * <p>只按订单号查，且只返回 {@code source = AGENT} 的订单：chat 请求没有买家身份，而订单号
 * 是「SO + 日期 + 每日序列」可枚举；若放行 Web 订单，外部就能靠连号读出真人订单。Web 订单
 * 与非智能体单一律按不存在处理，不向调用方区分「没有」和「不是智能体单」。
 */
public interface AgentOrderToolPort {

    /** 按订单号查当前智能体订单的只读投影；不存在、非 AGENT 单或参数为空返回空。 */
    Optional<AgentOrderToolData> findAgentOrder(String orderNo);
}
