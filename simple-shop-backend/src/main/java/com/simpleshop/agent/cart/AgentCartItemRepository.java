package com.simpleshop.agent.cart;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AgentCartItemRepository extends JpaRepository<AgentCartItem, String> {

    /** 行项顺序必须可复现；同秒插入时用 id 拆并列。 */
    List<AgentCartItem> findByCartIdOrderByCreateAtAscIdAsc(String cartId);

    /** 清理时先删明细；批量 delete 避免逐条加载实体。 */
    @Modifying(flushAutomatically = true)
    @Query("delete from AgentCartItem i where i.cartId = :cartId")
    int deleteByCartId(@Param("cartId") String cartId);
}
