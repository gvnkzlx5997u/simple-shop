package com.simpleshop.agent.cart;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 智能体购物车：独立于商城购物车，有自己的 id、状态与绝对过期时间。
 *
 * <p>取消只改状态并保留到过期，方便按 id 返回 404 而不必判断两种原因：过期由时间派生，
 * 清理任务直接删行。更新不延长 {@code expiresAt}，否则反复读写就能让车永不过期。
 */
@Entity
@Table(name = "simpleshop_agent_cart")
public class AgentCart {

    public static final String CURRENCY = "CNY";

    @Id
    @Column(length = 50)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AgentCartStatus status;

    /** 平台买家的邮箱元数据，不映射商城买家账号。 */
    @Column(name = "buyer_email", length = 254)
    private String buyerEmail;

    @Column(nullable = false, columnDefinition = "char(3)")
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    @Column(name = "expires_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime expiresAt;

    protected AgentCart() {
    }

    public static AgentCart create(
            String id, String buyerEmail, LocalDateTime now, LocalDateTime expiresAt) {
        AgentCart cart = new AgentCart();
        cart.id = id;
        cart.status = AgentCartStatus.ACTIVE;
        cart.buyerEmail = buyerEmail;
        cart.currency = CURRENCY;
        cart.createAt = now;
        cart.updateAt = now;
        cart.expiresAt = expiresAt;
        return cart;
    }

    public void touch(LocalDateTime now) {
        this.updateAt = now;
    }

    public void cancel(LocalDateTime now) {
        this.status = AgentCartStatus.CANCELED;
        this.updateAt = now;
    }

    /** 到期即失效：到期时刻本身已不可访问，避免边界上多活一个时间片。 */
    public boolean isExpiredAt(LocalDateTime now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isActiveAt(LocalDateTime now) {
        return status == AgentCartStatus.ACTIVE && !isExpiredAt(now);
    }

    public String getId() {
        return id;
    }

    public AgentCartStatus getStatus() {
        return status;
    }

    public String getBuyerEmail() {
        return buyerEmail;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }
}
