package com.simpleshop.goods.service;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;

import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;

/**
 * 商品列表查询条件。关键字是「每个词都要命中」的变长条件，用 Specification 拼比
 * 固定数量占位参数更直观；类别层级仍按一级/二级展开。
 */
public final class GoodsSpecifications {

    private static final char LIKE_ESCAPE = '\\';

    private GoodsSpecifications() {
    }

    public static Specification<GoodsSpu> search(
            GoodsStatus status,
            OffShelfReason reason,
            String categoryId,
            int categoryLevel,
            List<String> terms) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(builder.equal(root.get("status"), status));
            }
            if (reason != null) {
                predicates.add(builder.equal(root.get("offShelfReason"), reason));
            }
            if (categoryLevel == 1) {
                predicates.add(builder.equal(
                        root.get("category").get("l1").get("id"), categoryId));
            } else if (categoryLevel == 2) {
                predicates.add(builder.equal(root.get("category").get("id"), categoryId));
            }
            if (terms != null) {
                for (String term : terms) {
                    // 词内子串匹配；% _ \ 由用户在搜索框里输入时不能变成通配符。
                    predicates.add(builder.like(
                            builder.coalesce(root.<String>get("searchText"), ""),
                            "%" + escapeLike(term) + "%",
                            LIKE_ESCAPE));
                }
            }
            return builder.and(predicates.toArray(new Predicate[0]));
        };
    }

    private static String escapeLike(String term) {
        StringBuilder escaped = new StringBuilder(term.length() + 8);
        for (int index = 0; index < term.length(); index++) {
            char ch = term.charAt(index);
            if (ch == LIKE_ESCAPE || ch == '%' || ch == '_') {
                escaped.append(LIKE_ESCAPE);
            }
            escaped.append(ch);
        }
        return escaped.toString();
    }

    /**
     * 商家智能体工具专用的在售检索：除公开检索投影外，也匹配卖家的定制说明与商品售后政策。
     * 不把这两段说明写回 search_text，避免改商城 Web 搜索语义或要求重建历史检索投影。
     */
    public static Specification<GoodsSpu> agentSearch(List<String> terms) {
        return (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("status"), GoodsStatus.ON_SALE));
            if (terms != null) {
                for (String term : terms) {
                    String pattern = "%" + escapeLike(term) + "%";
                    predicates.add(builder.or(
                            builder.like(builder.coalesce(root.<String>get("searchText"), ""),
                                    pattern, LIKE_ESCAPE),
                            builder.like(builder.coalesce(
                                    root.<String>get("customizationDescription"), ""),
                                    pattern, LIKE_ESCAPE),
                            builder.like(builder.coalesce(root.<String>get("aftersalePolicy"), ""),
                                    pattern, LIKE_ESCAPE)));
                }
            }
            return builder.and(predicates.toArray(new Predicate[0]));
        };
    }
}
