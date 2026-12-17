package com.simpleshop.order.api;

import java.util.Optional;

/**
 * 智能体下单端口：由订单域实现，agent 包只经本接口落单与反查。
 *
 * <p>为什么单独成一个端口而不是让 agent 直接建订单：订单明细不可变、状态只能按序前进，
 * 这些约束都在订单域内部；买家账号与收货快照由 agent 侧解析好后随请求传入，
 * 端口只负责落单与记下扣库存时点。
 *
 * <p>库存扣减不在这里做：智能体「complete 即扣」的扣减组件在 agent 包内，
 * 本端口只负责落单并记下「这单下单时已扣库存」的时间戳。
 */
public interface AgentOrderPort {

    /**
     * 落一笔智能体订单：来源 AGENT、状态待支付、挂调用方给定的买家账号与收货快照，
     * 并记录库存已扣时点。调用方必须在同一事务内先完成库存校验与扣减。
     */
    AgentOrderSummary placeAgentOrder(AgentOrderRequest request);

    /** 按来源结算会话反查已生成的订单；一个会话最多一张单。 */
    Optional<AgentOrderSummary> findByCheckoutSessionId(String checkoutSessionId);
}
