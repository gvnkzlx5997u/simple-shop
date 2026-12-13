package com.simpleshop.goods.support;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一个属性/规格项。库里存 JSON 数组而不是对象：MySQL 会重排 JSON 对象的 key，
 * 而规格选择器的选项顺序必须稳定。数组保持元素顺序。
 *
 * <p>刻意做成可变类而不是 record：Hibernate 的 JSON 映射走 Jackson 反序列化，
 * 无参构造 + setter 是最稳的形态，避免为框架能力付出调试成本。
 */
public class SpecItem {

    private String key;

    private String value;

    public SpecItem() {
    }

    public SpecItem(String key, String value) {
        this.key = key;
        this.value = value;
    }

    /** 转成保持顺序的映射，供响应 DTO 使用。 */
    public static Map<String, String> toMap(List<SpecItem> items) {
        if (items == null || items.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>(items.size());
        for (SpecItem item : items) {
            result.put(item.getKey(), item.getValue());
        }
        // 不能用 Map.copyOf：它不保证迭代顺序，规格渲染会随 JVM 变化。
        return Collections.unmodifiableMap(result);
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SpecItem item)) {
            return false;
        }
        return Objects.equals(key, item.key) && Objects.equals(value, item.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, value);
    }
}