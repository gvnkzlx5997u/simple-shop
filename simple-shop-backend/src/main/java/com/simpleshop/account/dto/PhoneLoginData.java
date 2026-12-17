package com.simpleshop.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 验证码登录结果。new_account 为真表示本次登录刚自动建号，前端据此引导设置密码。
 */
public record PhoneLoginData(
        @JsonProperty("token") String token,
        @JsonProperty("expire_at") String expireAt,
        @JsonProperty("new_account") boolean newAccount) {
}
