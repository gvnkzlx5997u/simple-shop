package com.simpleshop.goods.support;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.goods.dto.SpecItemRequest;

/**
 * 商品字段规则：名称、价格、库存、描述、属性与变体规格。
 */
public final class GoodsRules {

    public static final int MAX_NAME_LENGTH = 50;
    public static final int MAX_DESCRIPTION_TEXT_LENGTH = 1000;
    public static final int MAX_ATTRIBUTES = 20;
    /** 定制描述、售后政策各自的长度上限（按 Unicode 码点）。 */
    public static final int MAX_CUSTOM_TEXT_LENGTH = 500;
    public static final int MAX_SKUS = 20;
    public static final int MAX_SPECS = 5;
    public static final int MAX_ATTRIBUTE_KEY_LENGTH = 20;
    public static final int MAX_ATTRIBUTE_VALUE_LENGTH = 50;
    public static final int MAX_SPEC_VALUE_LENGTH = 30;
    public static final int MAX_SKU_CODE_LENGTH = 64;
    public static final int MAX_SPEC_TEXT_LENGTH = 255;
    public static final BigDecimal MAX_PRICE = new BigDecimal("999999.99");

    private GoodsRules() {
    }

    public static String name(String raw) {
        String value = TextRules.trimToNull(raw);
        if (value == null
                || TextRules.charCount(value) > MAX_NAME_LENGTH
                || TextRules.containsControlChar(value)
                || TextRules.containsAngleBracket(value)) {
            throw new BusinessException(ErrorCode.GOODS_NAME_INVALID);
        }
        return value;
    }

    public static BigDecimal price(BigDecimal raw) {
        if (raw == null) {
            throw new BusinessException(ErrorCode.PRICE_INVALID);
        }
        BigDecimal value = raw.stripTrailingZeros();
        if (value.compareTo(BigDecimal.ZERO) <= 0
                || value.compareTo(MAX_PRICE) > 0
                || value.scale() > 2) {
            throw new BusinessException(ErrorCode.PRICE_INVALID);
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    public static int publishStock(Integer raw) {
        if (raw == null || raw < 1) {
            throw new BusinessException(ErrorCode.STOCK_INVALID);
        }
        return raw;
    }

    public static int adjustStock(Integer raw) {
        if (raw == null || raw < 0) {
            throw new BusinessException(ErrorCode.STOCK_INVALID);
        }
        return raw;
    }

    public static String categoryId(String raw) {
        String value = TextRules.trimToNull(raw);
        if (value == null) {
            throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
        }
        return value;
    }

    public static String descriptionText(String raw) {
        if (raw == null
                || raw.isBlank()
                || TextRules.charCount(raw) > MAX_DESCRIPTION_TEXT_LENGTH
                || TextRules.containsDisallowedControlChar(raw)
                || TextRules.containsAngleBracket(raw)) {
            throw new BusinessException(ErrorCode.GOODS_DESCRIPTION_INVALID);
        }
        return raw;
    }

    /** 定制描述 / 售后政策：可选，留空存 null；≤500 码点，不含控制字符与尖括号。 */
    public static String customText(String raw) {
        String value = TextRules.trimToNull(raw);
        if (value == null) {
            return null;
        }
        if (TextRules.charCount(value) > MAX_CUSTOM_TEXT_LENGTH
                || TextRules.containsDisallowedControlChar(value)
                || TextRules.containsAngleBracket(value)) {
            throw new BusinessException(ErrorCode.GOODS_CUSTOM_TEXT_INVALID);
        }
        return value;
    }

    /** 款级描述性属性：key 不重复，顺序保留。空列表合法。 */
    public static List<SpecItem> attributes(List<SpecItemRequest> raw) {
        List<SpecItem> items = specItems(
                raw, MAX_ATTRIBUTES, MAX_ATTRIBUTE_VALUE_LENGTH,
                ErrorCode.GOODS_ATTRIBUTES_INVALID);
        return List.copyOf(items);
    }

    /** 变体规格：单变体允许为空，多变体由 {@link #requireConsistentSpecs} 再约束。 */
    public static List<SpecItem> specs(List<SpecItemRequest> raw) {
        List<SpecItem> items = specItems(
                raw, MAX_SPECS, MAX_SPEC_VALUE_LENGTH, ErrorCode.GOODS_SKUS_INVALID);
        return List.copyOf(items);
    }

    /**
     * 同款多规格必须形成一张规格矩阵：
     * <ul>
     *   <li>每个变体都有规格；</li>
     *   <li>所有变体的 key 集合完全一致（顺序可不同）；</li>
     *   <li>规格组合不重复。</li>
     * </ul>
     * 单变体的款允许没有规格（例如只有一种包装）。
     */
    public static void requireConsistentSpecs(List<List<SpecItem>> specsPerSku) {
        if (specsPerSku == null || specsPerSku.size() <= 1) {
            return;
        }
        Set<String> expectedKeys = null;
        Set<String> combinations = new HashSet<>();
        for (List<SpecItem> specs : specsPerSku) {
            if (specs == null || specs.isEmpty()) {
                throw new BusinessException(ErrorCode.GOODS_SKUS_INVALID,
                        "every variant of a multi-variant product must have specs");
            }
            Set<String> keys = new TreeSet<>();
            for (SpecItem spec : specs) {
                keys.add(spec.getKey());
            }
            if (expectedKeys == null) {
                expectedKeys = keys;
            } else if (!expectedKeys.equals(keys)) {
                throw new BusinessException(ErrorCode.GOODS_SKUS_INVALID,
                        "all variants must share the same spec keys");
            }
            StringBuilder combination = new StringBuilder();
            for (SpecItem spec : specs) {
                combination.append(spec.getKey()).append('=').append(spec.getValue()).append(';');
            }
            if (!combinations.add(combination.toString())) {
                throw new BusinessException(ErrorCode.GOODS_SKUS_INVALID,
                        "duplicate variant specs");
            }
        }
    }

    /** 规格展示串：按规格顺序拼值，空规格返回空串。 */
    public static String specText(List<SpecItem> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (SpecItem spec : specs) {
            if (text.length() > 0) {
                text.append(" / ");
            }
            text.append(spec.getValue());
        }
        String value = text.toString();
        return value.length() > MAX_SPEC_TEXT_LENGTH
                ? value.substring(0, MAX_SPEC_TEXT_LENGTH)
                : value;
    }

    public static String skuCode(String raw) {
        String value = TextRules.trimToNull(raw);
        if (value == null) {
            return null;
        }
        if (TextRules.charCount(value) > MAX_SKU_CODE_LENGTH
                || TextRules.containsControlChar(value)
                || TextRules.containsAngleBracket(value)) {
            throw new BusinessException(ErrorCode.GOODS_SKUS_INVALID);
        }
        return value;
    }

    private static List<SpecItem> specItems(
            List<SpecItemRequest> raw, int maxItems, int maxValueLength, ErrorCode error) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        if (raw.size() > maxItems) {
            throw new BusinessException(error);
        }
        List<SpecItem> items = new ArrayList<>(raw.size());
        Set<String> keys = new LinkedHashSet<>();
        for (SpecItemRequest request : raw) {
            if (request == null) {
                throw new BusinessException(error);
            }
            String key = TextRules.trimToNull(request.key());
            String value = TextRules.trimToNull(request.value());
            if (key == null || value == null
                    || TextRules.charCount(key) > MAX_ATTRIBUTE_KEY_LENGTH
                    || TextRules.charCount(value) > maxValueLength
                    || TextRules.containsControlChar(key)
                    || TextRules.containsControlChar(value)
                    || TextRules.containsAngleBracket(key)
                    || TextRules.containsAngleBracket(value)
                    || !keys.add(key)) {
                throw new BusinessException(error);
            }
            items.add(new SpecItem(key, value));
        }
        return items;
    }
}