package com.simpleshop.goods.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.simpleshop.common.id.Ids;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.support.SpecItem;

/**
 * 商品变体（SKU）：可下单、可加购、可扣库存的最小单位。
 *
 * <p>价格和规格在变体上，名称与类别在款上——同一款的不同容量可以不同价。
 * 规格（颜色/容量）必须是结构化数组，不能塞进款的描述性属性里：下单时要靠它指定规格。
 * 库存不在本行，由独立聚合 {@code simpleshop_goods_stock} 持有并单独加锁。
 */
@Entity
@Table(name = "simpleshop_goods_sku")
public class GoodsSku {

    @Id
    @Column(length = 50)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_spu_id", nullable = false)
    private GoodsSpu spu;

    /** 商家编码，可空；非空时全局唯一。 */
    @Column(name = "sku_code", length = 64)
    private String skuCode;

    @Column(nullable = false, precision = 8, scale = 2)
    private BigDecimal price;

    /** 变体规格，键序即展示顺序。 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "specs")
    private List<SpecItem> specs;

    /** 规格展示串（黑 / 500ml），下单时会再快照一份到订单项。 */
    @Column(name = "spec_text", nullable = false, length = 255)
    private String specText;

    /** 变体主图；为空时展示款的主图。 */
    @Column(name = "image_url", length = 512)
    private String imageUrl;

    @Column(name = "sort_no", nullable = false)
    private int sortNo;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    protected GoodsSku() {
    }

    public static GoodsSku create(
            GoodsSpu spu,
            String skuCode,
            BigDecimal price,
            List<SpecItem> specs,
            String specText,
            String imageUrl,
            int sortNo) {
        if (sortNo < 1) {
            throw new IllegalArgumentException("sort_no must be at least 1");
        }
        GoodsSku value = new GoodsSku();
        value.id = Ids.next("SKU");
        value.spu = spu;
        value.skuCode = skuCode;
        value.price = price;
        value.specs = specs == null ? List.of() : List.copyOf(specs);
        value.specText = specText == null ? "" : specText;
        value.imageUrl = imageUrl;
        value.sortNo = sortNo;
        return value;
    }

    @PrePersist
    void prePersist() {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        if (createAt == null) {
            createAt = now;
        }
        if (updateAt == null) {
            updateAt = now;
        }
    }

    @PreUpdate
    void preUpdate() {
        updateAt = DatabaseTimeProvider.utcNow();
    }

    public String getId() {
        return id;
    }

    public GoodsSpu getSpu() {
        return spu;
    }

    public String getSkuCode() {
        return skuCode;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public List<SpecItem> getSpecs() {
        return specs == null ? List.of() : specs;
    }

    public String getSpecText() {
        return specText;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public int getSortNo() {
        return sortNo;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }
}