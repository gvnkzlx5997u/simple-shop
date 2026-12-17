package com.simpleshop.account.support;

import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;

/**
 * 手机验证码用途。登录与重置密码的验证码互不通用。
 */
public enum PhoneCodePurpose {
    LOGIN,
    RESET_PASSWORD;

    public static PhoneCodePurpose parse(String raw) {
        if (raw == null) {
            throw new BusinessException(ErrorCode.VERIFICATION_CODE_PURPOSE_INVALID);
        }
        try {
            return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.VERIFICATION_CODE_PURPOSE_INVALID);
        }
    }
}
