package com.simpleshop.agent.checkout;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentCheckoutSessionRepository extends JpaRepository<AgentCheckoutSession, String> {

    /**
     * 修改前锁住会话行：并发改清单、完成下单与取消按同一把锁串行，
     * 一个会话最多只会生成一张订单。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AgentCheckoutSession s where s.id = :id")
    Optional<AgentCheckoutSession> findByIdForUpdate(@Param("id") String id);
}
