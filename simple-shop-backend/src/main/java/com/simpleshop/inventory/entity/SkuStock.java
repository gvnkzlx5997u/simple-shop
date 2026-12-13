package com.simpleshop.inventory.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.simpleshop.common.time.DatabaseTimeProvider;

/**
 * 变体库存。主键即 SKU ID，与 SKU 一对一并独立加锁，库存变更不更新商品行。
 *
 * <p>库存是独立聚合：商品/订单只经 {@code StockPort} 读写，不直接改商品表字段。
 */
@Entity
@Table(name = "simpleshop_goods_stock")
public class SkuStock {

    @Id
    @Column(name = "fk_sku_id", length = 50)
    private String skuId;

    @Column(nullable = false)
    private int available;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    protected SkuStock() {
    }

    public static SkuStock initialize(String skuId, int available) {
        if (available < 1) {
            throw new IllegalArgumentException("initial stock must be at least 1");
        }
        SkuStock value = new SkuStock();
        value.skuId = skuId;
        value.available = available;
        return value;
    }

    public void setAvailable(int available) {
        if (available < 0) {
            throw new IllegalArgumentException("stock must not be negative");
        }
        this.available = available;
    }

    /** 成交扣减指定数量。调用方已在同一事务里加锁并校验过，这里的判断只是兜底。 */
    public void deduct(int quantity) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
        if (available < quantity) {
            throw new IllegalStateException("insufficient stock for sku " + skuId);
        }
        available -= quantity;
    }

    /**
     * 回补库存。只加不减，负数没有意义；上限由 int 兜底，实际订单量达不到。
     *
     * <p>调用方必须保证「扣过且未回补」，实体不记录这件事——那是订单上的时间戳。
     */
    public void restore(int quantity) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1");
        }
        available += quantity;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        updateAt = DatabaseTimeProvider.utcNow();
    }

    public String getSkuId() {
        return skuId;
    }

    public int getAvailable() {
        return available;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }
}