package com.simpleshop.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.simpleshop.common.validation.CodePointLength;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 手机验证码重置/首次设置密码。适用于智能体链路由手机号隐式建号、不知道原密码的用户。
 */
public record ResetPasswordByPhoneRequest(
        @JsonProperty("phone")
        @NotBlank(message = "must not be blank")
        @Size(max = 20, message = "must be at most 20 characters")
        String phone,

        @JsonProperty("code")
        @NotBlank(message = "must not be blank")
        @Size(max = 10, message = "must be at most 10 characters")
        String code,

        @JsonProperty("new_password")
        @NotBlank(message = "must not be blank")
        @CodePointLength(min = 8, max = 72, message = "must be between 8 and 72 characters")
        String newPassword) {
}
