package com.simpleshop.goods.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 检索文本归一化：建索引与解析查询共用同一套规则，保证「写进去的词」和「搜出来的词」同形。
 *
 * <p>规则刻意保持小而可解释：
 * <ul>
 *   <li>全角字母数字转半角、去控制字符；</li>
 *   <li>单位别名统一（毫升→ml、千克/公斤→kg、升→l、克→g、厘米→cm、毫米→mm），
 *       但只替换紧跟在数字后面的单位，避免把「升级」改成「l级」；</li>
 *   <li>颜色词尾「色」省略（黑色→黑），避免卖家写「黑」、买家搜「黑色」搜不到；</li>
 *   <li>标点转空格、空白折叠、转小写。</li>
 * </ul>
 */
public final class SearchTextNormalizer {

    private static final int MAX_TERMS = 8;
    private static final int MAX_TERM_LENGTH = 50;

    /** 长的单位写在前面：千克必须先于克匹配，毫升必须先于升。 */
    private static final Pattern UNIT_AFTER_NUMBER = Pattern.compile(
            "(?<=\\d)\\s*(毫升|千克|公斤|厘米|毫米|升|克)");

    private static final Pattern COLOR_SUFFIX = Pattern.compile(
            "([黑白红蓝绿黄灰紫粉橙棕金银])色");

    private static final Pattern PUNCTUATION = Pattern.compile("[,，、;；/+]+");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private SearchTextNormalizer() {
    }

    /** 归一化一段文本；null 视为空串。 */
    public static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String value = toHalfWidth(raw);
        value = UNIT_AFTER_NUMBER.matcher(value).replaceAll(match -> unitAlias(match.group(1)));
        value = COLOR_SUFFIX.matcher(value).replaceAll("$1");
        value = PUNCTUATION.matcher(value).replaceAll(" ");
        value = WHITESPACE.matcher(value).replaceAll(" ").trim();
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * 把关键词拆成检索词：归一化后按空白切分、去重，最多 {@value #MAX_TERMS} 个。
     * 超过上限属于调用方拼错，抛参数错误而不是静默截断。
     */
    public static List<String> terms(String raw) {
        String normalized = normalize(raw);
        if (normalized.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String term : normalized.split(" ")) {
            if (term.isEmpty()) {
                continue;
            }
            if (term.codePointCount(0, term.length()) > MAX_TERM_LENGTH) {
                throw new IllegalArgumentException("search term too long");
            }
            unique.add(term);
        }
        if (unique.size() > MAX_TERMS) {
            throw new IllegalArgumentException("too many search terms");
        }
        return List.copyOf(unique);
    }

    private static String unitAlias(String unit) {
        String replacement = switch (unit) {
            case "毫升" -> "ml";
            case "千克", "公斤" -> "kg";
            case "厘米" -> "cm";
            case "毫米" -> "mm";
            case "升" -> "l";
            case "克" -> "g";
            default -> unit;
        };
        // 保留数字与原单位之间的空格形态无所谓，统一去掉空格拼成 500ml。
        return replacement;
    }

    /** 全角 ASCII（FF01–FF5E）转半角，全角空格转普通空格；控制字符替换为空格。 */
    private static String toHalfWidth(String raw) {
        StringBuilder result = new StringBuilder(raw.length());
        for (int index = 0; index < raw.length(); index++) {
            char ch = raw.charAt(index);
            if (ch == '\u3000') {
                result.append(' ');
            } else if (ch >= '\uFF01' && ch <= '\uFF5E') {
                result.append((char) (ch - 0xFEE0));
            } else if (Character.isISOControl(ch)) {
                result.append(' ');
            } else {
                result.append(ch);
            }
        }
        return result.toString();
    }
}