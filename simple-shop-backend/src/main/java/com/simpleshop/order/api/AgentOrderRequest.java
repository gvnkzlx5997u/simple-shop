package com.simpleshop.order.api;

import java.util.List;

/**
 * 智能体落单请求：来源会话、平台买家追溯引用、归属的真实商城买家账号、收货快照与已定稿明细。
 *
 * <p>买家账号由 agent 侧按手机号定位或隐式注册后传入；收货地址若带了 shipping_address
 * 就用它，否则用账号默认地址，再否则由调用方传占位快照。订单域只负责落单。
 */
public record AgentOrderRequest(
        String checkoutSessionId,
        String agentBuyerRef,
        String buyerId,
        AgentReceiver receiver,
        List<AgentOrderLine> lines) {
}
