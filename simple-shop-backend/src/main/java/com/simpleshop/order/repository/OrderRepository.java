package com.simpleshop.order.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.order.entity.Order;
import com.simpleshop.order.enums.OrderStatus;

/**
 * 订单仓储。列表查询一律按下单时间倒序并用 id 兜底，保证翻页稳定；
 * 排序写进查询而不依赖调用方传 Sort，避免同一时间戳的订单在页间抖动。
 *
 * <p>明细不在订单上加载：订单列表与详情只回订单头，明细由订单项仓储按订单 ID 单独查。
 */
public interface OrderRepository extends JpaRepository<Order, String> {

    Optional<Order> findByOrderNo(String orderNo);

    /** 按来源结算会话反查智能体订单；checkout_session_id 有唯一索引，一个会话最多一张单。 */
    Optional<Order> findByCheckoutSessionId(String checkoutSessionId);

    /** 状态推进与完成扣减先锁订单行，重复推进与重复完成都在拿到锁后再判断。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findWithLockById(@Param("id") String id);

    /**
     * 订单列表：买家「我的订单」传 buyerId，卖家订单管理可再按状态筛选。
     * 参数为 null 表示该条件不参与筛选。
     */
    @Query(value = """
            select o from Order o
            where (:status is null or o.status = :status)
              and (:buyerId is null or o.buyerId = :buyerId)
            order by o.createAt desc, o.id desc
            """,
            countQuery = """
            select count(o) from Order o
            where (:status is null or o.status = :status)
              and (:buyerId is null or o.buyerId = :buyerId)
            """)
    Page<Order> search(
            @Param("status") OrderStatus status,
            @Param("buyerId") String buyerId,
            Pageable pageable);

    /**
     * 卖家「按商品」查订单：入参是款，调用方先把款展开成 SKU 集合。
     * 单独一条查询而不是给 {@link #search} 加可空集合参数：JPQL 对空 IN 列表的行为
     * 在不同 Hibernate 版本上不一致，调用方在款下没有变体时直接返回空页更明确。
     */
    @Query(value = """
            select o from Order o
            where (:status is null or o.status = :status)
              and (:buyerId is null or o.buyerId = :buyerId)
              and exists (
                    select i.id from OrderItem i where i.order = o and i.skuId in :skuIds)
            order by o.createAt desc, o.id desc
            """,
            countQuery = """
            select count(o) from Order o
            where (:status is null or o.status = :status)
              and (:buyerId is null or o.buyerId = :buyerId)
              and exists (
                    select i.id from OrderItem i where i.order = o and i.skuId in :skuIds)
            """)
    Page<Order> searchBySkuIds(
            @Param("status") OrderStatus status,
            @Param("buyerId") String buyerId,
            @Param("skuIds") Collection<String> skuIds,
            Pageable pageable);

    /**
     * 超时任务扫到的订单 ID：只取待支付且已过截止时间的，按最旧优先，限量由调用方给。
     *
     * <p>命中 idx_order_status_create；返回 ID 而不是实体，避免把一批订单装进持久化上下文。
     */
    @Query("""
            select o.id from Order o
            where o.status = :status and o.createAt < :deadline
            order by o.createAt asc
            """)
    List<String> findIdsByStatusAndCreateAtBefore(
            @Param("status") OrderStatus status,
            @Param("deadline") LocalDateTime deadline,
            Pageable pageable);

    /**
     * 当日订单号已用的最大序列。订单号由「前缀 + 日期 + 补零序列」构成，
     * 取后缀的数值最大值而不是字符串最大值，序列超过补零位数时也不会算错。
     */
    @Query(value = """
            select coalesce(max(cast(substring(order_no, char_length(:prefix) + 1) as unsigned)), 0)
            from simpleshop_order
            where order_no like concat(:prefix, '%')
            """,
            nativeQuery = true)
    long maxSequenceOfDay(@Param("prefix") String prefix);
}