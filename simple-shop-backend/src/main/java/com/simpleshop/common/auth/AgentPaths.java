package com.simpleshop.common.auth;

import java.util.List;

/**
 * 智能体接口的路径判定。
 *
 * <p>这些路径的响应体是接入协议的裸对象（{@code {type, code, message, param}}），
 * 与存量接口的 {@code {code, message, data}} 外壳不同。错误输出、后续的异常翻译
 * 都要按路径选格式，所以判定收敛在这一处，不要在调用点各写一遍 startsWith。
 */
public final class AgentPaths {

    private static final List<String> PREFIXES = List.of(
            "/api/agent", "/carts", "/checkout_sessions");

    private AgentPaths() {
    }

    public static boolean isAgentPath(String uri) {
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        for (String prefix : PREFIXES) {
            // 必须按段匹配：/carts 匹配 /carts 与 /carts/xx，不匹配 /cartsel
            if (uri.equals(prefix) || uri.startsWith(prefix + "/")) {
                return true;
            }
        }
        return false;
    }
}
