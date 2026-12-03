package com.simpleshop.common.auth;

import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 请求级的已认证主体。
 *
 * <p>同时写两处：Servlet 请求属性（给 {@link CurrentUser}、审计这类拿不到
 * SecurityContext 的代码用）与 Spring Security 的 SecurityContext（给授权规则用）。
 * 属性名收敛在这里，避免各处散落字符串。
 */
public final class AuthAttributes {

    private static final String PRINCIPAL = "com.simpleshop.auth.principal";

    private AuthAttributes() {
    }

    public static void set(HttpServletRequest request, AuthSubject subject) {
        request.setAttribute(PRINCIPAL, subject);
    }

    public static Optional<AuthSubject> get(HttpServletRequest request) {
        Object value = request.getAttribute(PRINCIPAL);
        return value instanceof AuthSubject subject ? Optional.of(subject) : Optional.empty();
    }
}
