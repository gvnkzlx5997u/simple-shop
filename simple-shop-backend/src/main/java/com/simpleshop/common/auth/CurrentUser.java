package com.simpleshop.common.auth;

import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;

/**
 * 从当前请求读取已认证的人。
 *
 * <p>只认 {@link AuthPrincipal}：接入密钥不是账号，拿它调买家接口应当先被授权规则拒掉，
 * 而不是在这里变出一个空主体。拿不到主体时按会话失效处理，避免调用方把 {@code null}
 * 继续当账号使用。
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static AuthPrincipal require(HttpServletRequest request) {
        return optional(request).orElseThrow(() -> new BusinessException(ErrorCode.SESSION_INVALID));
    }

    public static Optional<AuthPrincipal> optional(HttpServletRequest request) {
        return AuthAttributes.get(request)
                .filter(AuthPrincipal.class::isInstance)
                .map(AuthPrincipal.class::cast);
    }
}
