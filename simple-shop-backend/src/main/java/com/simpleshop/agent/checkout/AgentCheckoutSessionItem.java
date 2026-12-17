package com.simpleshop.agent.checkout;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 结算会话行项：固化名称、规格与单价快照，会话存活期间商品改价改名都不影响已建会话。
 *
 * <p>对外行项 id 直接用 SKU id（协议约定），这里的代理主键只为更新与定位；同一会话里
 * 同一 SKU 只有一行，由数据库唯一键兜底。
 */
@Entity
@Table(name = "simpleshop_checkout_session_item")
public class AgentCheckoutSessionItem {

    @Id
    @Column(length = 50)
    private String id;

    @Column(name = "fk_session_id", nullable = false, length = 50)
    private String sessionId;

    @Column(name = "fk_sku_id", nullable = false, length = 50)
    private String skuId;

    @Column(name = "goods_name", nullable = false, length = 50)
    private String goodsName;

    /** 建会话时的规格快照；下单时写进订单项，历史或单变体可能为空。 */
    @Column(name = "sku_spec", length = 255)
    private String skuSpec;

    @Column(nullable = false)
    private int quantity;

    /** 权威单价（元），建会话或加入时固化；之后不再随商品价变化。 */
    @Column(name = "unit_price", nullable = false, precision = 8, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    protected AgentCheckoutSessionItem() {
    }

    public static AgentCheckoutSessionItem create(
            String id,
            String sessionId,
            String skuId,
            String goodsName,
            String skuSpec,
            int quantity,
            BigDecimal unitPrice,
            LocalDateTime now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
        if (unitPrice == null || unitPrice.signum() <= 0) {
            throw new IllegalArgumentException("unit price must be positive");
        }
        if (unitPrice.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("unit price must have at most 2 decimals");
        }

        AgentCheckoutSessionItem item = new AgentCheckoutSessionItem();
        item.id = requireText(id, "item id");
        item.sessionId = requireText(sessionId, "session id");
        item.skuId = requireText(skuId, "sku id");
        item.goodsName = requireText(goodsName, "goods name");
        item.skuSpec = optionalText(skuSpec);
        item.quantity = quantity;
        item.unitPrice = unitPrice.setScale(2);
        item.createAt = Objects.requireNonNull(now, "create time");
        item.updateAt = now;
        return item;
    }

    /** 只允许改数量；名称、规格与单价是会话内的快照，不跟商品后续变化走。 */
    public void changeQuantity(int quantity, LocalDateTime now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
        this.quantity = quantity;
        this.updateAt = Objects.requireNonNull(now, "update time");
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

    public String getSessionId() {
        return sessionId;
    }

    public String getSkuId() {
        return skuId;
    }

    public String getGoodsName() {
        return goodsName;
    }

    public String getSkuSpec() {
        return skuSpec;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }
}
