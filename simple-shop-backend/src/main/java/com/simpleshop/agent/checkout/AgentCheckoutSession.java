package com.simpleshop.agent.checkout;

import java.time.LocalDateTime;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 智能体结算会话：只有智能体侧存在，独立于订单状态机。
 *
 * <p>为什么单独成表而不复用订单：会话有自己的三态、自己的行项价格快照与独立响应，
 * 它不是订单的视图。四条边界必须守住：
 * <ul>
 *   <li>会话状态机与订单状态机无关：completed 只表示订单已生成，不表示已支付或已完成；</li>
 *   <li>会话不回写：订单后续被支付、发货、确认收货甚至超时取消，会话都停在 completed；</li>
 *   <li>会话不设超时、没有清理任务：靠状态终结而不靠时间（与 Cart 的 24h 过期不同）；</li>
 *   <li>终态不可再改，状态只能经本类的方法从进行中流转出去。</li>
 * </ul>
 */
@Entity
@Table(name = "simpleshop_checkout_session")
public class AgentCheckoutSession {

    public static final String CURRENCY = "CNY";

    @Id
    @Column(length = 50)
    private String id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AgentCheckoutSessionStatus status;

    @Column(nullable = false, columnDefinition = "char(3)")
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    /** 平台 buyer.id，仅追溯；不建外键、不映射商城账号。 */
    @Column(name = "agent_buyer_ref", length = 50)
    private String agentBuyerRef;

    /** 平台 buyer.name，仅展示与追溯。 */
    @Column(name = "agent_buyer_name", length = 100)
    private String agentBuyerName;

    /** 平台 buyer.email，仅追溯。 */
    @Column(name = "agent_buyer_email", length = 254)
    private String agentBuyerEmail;

    /** 平台 buyer.phone：complete 时定位/自动注册商城账号的身份锚。 */
    @Column(name = "agent_buyer_phone", length = 20)
    private String agentBuyerPhone;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    /** 完成下单时间；未完成时为空，库层约束保证完成态必有值。 */
    @Column(name = "completed_at")
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime completedAt;

    protected AgentCheckoutSession() {
    }

    public static AgentCheckoutSession create(
            String id, String agentBuyerRef, String agentBuyerName,
            String agentBuyerEmail, String agentBuyerPhone, LocalDateTime now) {
        AgentCheckoutSession session = new AgentCheckoutSession();
        session.id = requireText(id, "session id");
        session.status = AgentCheckoutSessionStatus.IN_PROGRESS;
        session.currency = CURRENCY;
        session.agentBuyerRef = optionalText(agentBuyerRef);
        session.agentBuyerName = optionalText(agentBuyerName);
        session.agentBuyerEmail = optionalText(agentBuyerEmail);
        session.agentBuyerPhone = optionalText(agentBuyerPhone);
        session.createAt = Objects.requireNonNull(now, "create time");
        session.updateAt = now;
        return session;
    }

    /** 清单变化只刷新修改时间；会话不续期、也没有过期时间可改。 */
    public void touch(LocalDateTime now) {
        this.updateAt = Objects.requireNonNull(now, "update time");
    }

    /**
     * 创建时没记平台买家（或只记了部分字段）时，由 complete 请求逐字段补上空缺；
     * 会话里已有的值不被后续请求覆盖。
     */
    public void rememberBuyerIfAbsent(
            String buyerRef, String buyerName, String buyerEmail, String buyerPhone) {
        if (this.agentBuyerRef == null) {
            this.agentBuyerRef = optionalText(buyerRef);
        }
        if (this.agentBuyerName == null) {
            this.agentBuyerName = optionalText(buyerName);
        }
        if (this.agentBuyerEmail == null) {
            this.agentBuyerEmail = optionalText(buyerEmail);
        }
        if (this.agentBuyerPhone == null) {
            this.agentBuyerPhone = optionalText(buyerPhone);
        }
    }

    /** 完成下单：会话置 completed 并记录完成时间；订单仍按自己的待支付状态起步。 */
    public void complete(LocalDateTime now) {
        if (status != AgentCheckoutSessionStatus.IN_PROGRESS) {
            throw new IllegalStateException("checkout session is not in progress");
        }
        LocalDateTime at = Objects.requireNonNull(now, "completed time");
        this.status = AgentCheckoutSessionStatus.COMPLETED;
        this.completedAt = at;
        this.updateAt = at;
    }

    /** 取消：仅进行中可取消；终态的拒绝由调用方按协议返回 405。 */
    public void cancel(LocalDateTime now) {
        if (status != AgentCheckoutSessionStatus.IN_PROGRESS) {
            throw new IllegalStateException("checkout session is not in progress");
        }
        this.status = AgentCheckoutSessionStatus.CANCELED;
        this.updateAt = Objects.requireNonNull(now, "cancel time");
    }

    public boolean isInProgress() {
        return status == AgentCheckoutSessionStatus.IN_PROGRESS;
    }

    public boolean isCompleted() {
        return status == AgentCheckoutSessionStatus.COMPLETED;
    }

    public boolean isCanceled() {
        return status == AgentCheckoutSessionStatus.CANCELED;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String optionalText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public String getId() {
        return id;
    }

    public AgentCheckoutSessionStatus getStatus() {
        return status;
    }

    public String getCurrency() {
        return currency;
    }

    public String getAgentBuyerRef() {
        return agentBuyerRef;
    }

    public String getAgentBuyerName() {
        return agentBuyerName;
    }

    public String getAgentBuyerEmail() {
        return agentBuyerEmail;
    }

    public String getAgentBuyerPhone() {
        return agentBuyerPhone;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }
}
