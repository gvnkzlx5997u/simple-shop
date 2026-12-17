package com.simpleshop.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 手机号 + 验证码登录；未注册手机号在验证码校验通过后首次登录即自动建号。
 */
public record PhoneLoginRequest(
        @JsonProperty("phone")
        @NotBlank(message = "must not be blank")
        @Size(max = 20, message = "must be at most 20 characters")
        String phone,

        @JsonProperty("code")
        @NotBlank(message = "must not be blank")
        @Size(max = 10, message = "must be at most 10 characters")
        String code) {
}
