package com.simpleshop.goods.entity;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.support.SpecItem;

/**
 * 商品款（SPU）：买家看到的「一款商品」，承载名称、类别、描述、媒体与上下架。
 *
 * <p>价格、库存与规格在变体（{@link GoodsSku}）上：同一款可以有多个可下单规格。
 * 上下架仍然只有款一个状态——手动下架是整款下架，库存耗尽售罄也是整款售罄；
 * 单个变体停售用库存 0 表达，不引入第二套状态机。
 *
 * <p>描述同时存两份：{@code content_block} 给 Web 富文本渲染，
 * {@code descriptionText} 是纯文本拼接，供 feed 与检索；两者在同一次发布里生成。
 */
@Entity
@Table(name = "simpleshop_goods_spu")
public class GoodsSpu {

    @Id
    @Column(length = 50)
    private String id;

    @Column(nullable = false, length = 50)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fk_category_id", nullable = false)
    private CategoryL2 category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GoodsStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "off_shelf_reason", length = 20)
    private OffShelfReason offShelfReason;

    @Column(name = "off_shelf_at")
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime offShelfAt;

    /** TEXT 块按顺序拼接的纯文本；没有文本块时为空。 */
    @Column(name = "description_text")
    private String descriptionText;

    /** 描述性属性（材质、保温时长……），全部变体共享；变体规格不放在这里。 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attributes")
    private List<SpecItem> attributes;

    /** 定制描述：卖家自配的刻字/定制口径；null 表示未配置。 */
    @Column(name = "customization_description", length = 500)
    private String customizationDescription;

    /** 售后政策：卖家自配的保修/退换口径；null 表示未配置。 */
    @Column(name = "aftersale_policy", length = 500)
    private String aftersalePolicy;

    /** 检索投影：名称 + 描述 + 属性 + 全部规格 + 编码，已归一化。 */
    @Column(name = "search_text")
    private String searchText;

    @Column(name = "create_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime createAt;

    @Column(name = "update_at", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
    private LocalDateTime updateAt;

    protected GoodsSpu() {
    }

    public static GoodsSpu publish(String name, CategoryL2 category) {
        GoodsSpu value = new GoodsSpu();
        value.id = Ids.next("SPU");
        value.name = name;
        value.category = category;
        value.status = GoodsStatus.ON_SALE;
        return value;
    }

    /**
     * 发布时一次性写入描述与检索投影。没有单独的 setter：这三列必须同批更新，
     * 留出单列入口就会出现「描述改了、检索文本还是旧的」。
     */
    public void applyContent(String descriptionText, List<SpecItem> attributes, String searchText) {
        this.descriptionText = descriptionText;
        this.attributes = attributes == null ? List.of() : List.copyOf(attributes);
        this.searchText = searchText;
    }

    /** 两项卖家自配说明：null 表示留空（不是空串）。 */
    public void applyNotes(String customizationDescription, String aftersalePolicy) {
        this.customizationDescription = customizationDescription;
        this.aftersalePolicy = aftersalePolicy;
    }

    /**
     * 发布后可改的款级字段：名称、类别、描述、属性与两项说明文本。
     * SKU、价格与库存不走这里：订单和购物车按 SKU 快照，价格与规格发布后不可改。
     */
    public void editBasics(
            String name,
            CategoryL2 category,
            String descriptionText,
            List<SpecItem> attributes,
            String searchText,
            String customizationDescription,
            String aftersalePolicy) {
        this.name = name;
        this.category = category;
        applyContent(descriptionText, attributes, searchText);
        applyNotes(customizationDescription, aftersalePolicy);
    }

    /**
     * 下架：状态、原因与时间同时写入。只在售款可以下架，调用方负责业务分支。
     */
    public void offShelf(OffShelfReason reason) {
        if (status != GoodsStatus.ON_SALE) {
            throw new IllegalStateException("only on-sale goods can go off shelf");
        }
        status = GoodsStatus.OFF_SHELF;
        offShelfReason = Objects.requireNonNull(reason, "reason");
        offShelfAt = DatabaseTimeProvider.utcNow();
    }

    /**
     * 自动上架：清空原因与下架时间。手动下架是终态，不允许借此恢复。
     */
    public void backOnSale() {
        if (status != GoodsStatus.OFF_SHELF || !offShelfReason.restockable()) {
            throw new IllegalStateException("goods cannot be put back on sale");
        }
        status = GoodsStatus.ON_SALE;
        offShelfReason = null;
        offShelfAt = null;
    }

    public void changeCategory(CategoryL2 category) {
        this.category = category;
    }

    public boolean isOnSale() {
        return status == GoodsStatus.ON_SALE;
    }

    /** 库存耗尽（非手动）下架的款，补货后可以自动复售。 */
    public boolean isRestockable() {
        return status == GoodsStatus.OFF_SHELF && offShelfReason.restockable();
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

    public String getName() {
        return name;
    }

    public CategoryL2 getCategory() {
        return category;
    }

    public GoodsStatus getStatus() {
        return status;
    }

    public OffShelfReason getOffShelfReason() {
        return offShelfReason;
    }

    public LocalDateTime getOffShelfAt() {
        return offShelfAt;
    }

    public String getDescriptionText() {
        return descriptionText;
    }

    public List<SpecItem> getAttributes() {
        return attributes == null ? List.of() : attributes;
    }

    public String getCustomizationDescription() {
        return customizationDescription;
    }

    public String getAftersalePolicy() {
        return aftersalePolicy;
    }

    public String getSearchText() {
        return searchText;
    }

    public LocalDateTime getCreateAt() {
        return createAt;
    }

    public LocalDateTime getUpdateAt() {
        return updateAt;
    }
}