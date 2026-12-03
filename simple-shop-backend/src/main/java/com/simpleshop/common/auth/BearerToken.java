package com.simpleshop.common.auth;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 从 {@code Authorization: Bearer <token>} 取令牌。
 *
 * <p>只做提取，不判断令牌类型：会话令牌与接入密钥的区分靠前缀，在鉴权过滤器里做。
 */
public final class BearerToken {

    private static final String PREFIX = "Bearer ";

    private BearerToken() {
    }

    /** 没有 Authorization 头、不是 Bearer、或令牌为空时返回 {@code null}。 */
    public static String extract(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || header.length() <= PREFIX.length()) {
            return null;
        }
        if (!header.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            return null;
        }
        String token = header.substring(PREFIX.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
