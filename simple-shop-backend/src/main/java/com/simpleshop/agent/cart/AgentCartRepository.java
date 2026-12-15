package com.simpleshop.agent.cart;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentCartRepository extends JpaRepository<AgentCart, String> {

    /** 修改前锁住车行：并发 PUT / cancel / 清理按同一把锁串行。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AgentCart c where c.id = :id")
    Optional<AgentCart> findByIdForUpdate(@Param("id") String id);

    /** 清理任务按过期索引取一批 id；过期与是否已取消无关，二者都删。 */
    @Query("select c.id from AgentCart c where c.expiresAt < :now order by c.expiresAt asc")
    List<String> findExpiredIds(@Param("now") LocalDateTime now, Pageable limit);
}
