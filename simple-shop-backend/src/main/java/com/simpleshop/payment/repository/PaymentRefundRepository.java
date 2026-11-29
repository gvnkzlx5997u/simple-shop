package com.simpleshop.payment.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.simpleshop.payment.entity.PaymentRefund;

/** 退款流水仓储：只按订单读，不分页；合计供订单详情聚合「已退款」。 */
public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, String> {

    List<PaymentRefund> findByOrderIdOrderByRefundedAtDesc(String orderId);

    /** 幂等键：同一业务引用 + 同一原因只退一次（唯一键 uk_payment_refund_ref 是最后一道保险）。 */
    Optional<PaymentRefund> findByReasonAndRefId(String reason, String refId);

    /**
     * 只统计指定原因的退款。取消退款与售后退款分开算：
     * 订单详情的「已退款」= 本方法（ORDER_CANCEL）+ 售后单自身的聚合。
     * 若不按原因过滤，同一笔售后退款会被算两遍。
     */
    @Query("""
            select coalesce(sum(r.amount), 0) from PaymentRefund r
            where r.orderId = :orderId and r.reason = :reason
            """)
    BigDecimal sumAmountByOrderIdAndReason(
            @Param("orderId") String orderId, @Param("reason") String reason);
}
