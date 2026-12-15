package com.simpleshop.agent.cart;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 智能体购物车行项：不存价格快照，读取时按当前 SKU 价估算。
 *
 * <p>同一辆车里同一 SKU 只允许一行，由数据库唯一键兜底；全量替换时按 SKU 复用原行
 * 可以保持 {@code li_} id 稳定。
 */
@Entity
@Table(name = "simpleshop_agent_cart_item")
public class AgentCartItem {

    @Id
    @Column(length = 50)
    private String id;

    @Column(name = "fk_cart_id", nullable = false, length = 50)
    private String cartId;

    @Column(name = "fk_sku_id", nullable = false, length = 50)
    private String skuId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    protected AgentCartItem() {
    }

    public static AgentCartItem create(
            String id, String cartId, String skuId, int quantity, LocalDateTime now) {
        AgentCartItem item = new AgentCartItem();
        item.id = id;
        item.cartId = cartId;
        item.skuId = skuId;
        item.quantity = quantity;
        item.createAt = now;
        item.updateAt = now;
        return item;
    }

    public void changeQuantity(int quantity, LocalDateTime now) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
        this.quantity = quantity;
        this.updateAt = now;
    }

    public String getId() {
        return id;
    }

    public String getCartId() {
        return cartId;
    }

    public String getSkuId() {
        return skuId;
    }

    public int getQuantity() {
        return quantity;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }
}
