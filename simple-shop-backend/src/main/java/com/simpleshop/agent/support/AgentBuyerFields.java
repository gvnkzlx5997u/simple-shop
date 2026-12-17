package com.simpleshop.agent.support;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.text.TextRules;

/**
 * 智能体协议里 buyer 四字段的统一解析与校验：{id, name, email, phone} 均可选。
 *
 * <p>Cart 与 Checkout 共用这一处，避免两边对同一字段的长度、空白和手机号格式
 * 给出不同答案。所有字段去首尾空白后为空一律归为 null（视为未传）。
 *
 * <p>手机号沿用商城账号的手机号格式（7~20 位数字与 "-"，且数字至少 7 位）：
 * complete 时它就是隐式注册的用户名，格式不合法会直接变成建号失败。
 */
public final class AgentBuyerFields {

    private AgentBuyerFields() {
    }

    public record Values(String id, String name, String email, String phone) {
        public static final Values EMPTY = new Values(null, null, null, null);
    }

    public static Values parse(String rawId, String rawName, String rawEmail, String rawPhone) {
        String id = text(rawId, 50, "buyer.id", "$.buyer.id");
        String name = text(rawName, 100, "buyer.name", "$.buyer.name");
        String email = text(rawEmail, 254, "buyer.email", "$.buyer.email");
        String phone = phone(rawPhone);
        return new Values(id, name, email, phone);
    }

    private static String text(String raw, int max, String label, String path) {
        String value = TextRules.trimToNull(raw);
        if (value == null) {
            return null;
        }
        if (TextRules.charCount(value) > max) {
            throw AgentException.invalidParams(
                    label + " must be at most " + max + " characters", path);
        }
        if (TextRules.containsLineBreak(value)
                || TextRules.containsControlChar(value)
                || TextRules.containsAngleBracket(value)) {
            throw AgentException.invalidParams(label + " is invalid", path);
        }
        return value;
    }

    private static String phone(String raw) {
        String value = TextRules.trimToNull(raw);
        if (value == null) {
            return null;
        }
        if (!value.matches("[0-9-]{7,20}")
                || value.chars().filter(Character::isDigit).count() < 7) {
            throw AgentException.invalidParams("buyer.phone is invalid", "$.buyer.phone");
        }
        return value;
    }
}
