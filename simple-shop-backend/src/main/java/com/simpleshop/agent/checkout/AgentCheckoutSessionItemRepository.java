package com.simpleshop.agent.checkout;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentCheckoutSessionItemRepository
        extends JpaRepository<AgentCheckoutSessionItem, String> {

    /** 行项顺序必须可复现；同秒加入时用代理主键拆并列。 */
    List<AgentCheckoutSessionItem> findBySessionIdOrderByCreateAtAscIdAsc(String sessionId);
}
