package com.simpleshop.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 发送手机验证码。用途：LOGIN（手机号+验证码登录）/ RESET_PASSWORD（设置或重置密码）。
 */
public record PhoneCodeSendRequest(
        @JsonProperty("phone")
        @NotBlank(message = "must not be blank")
        @Size(max = 20, message = "must be at most 20 characters")
        String phone,

        @JsonProperty("purpose")
        @NotBlank(message = "must not be blank")
        @Size(max = 20, message = "must be at most 20 characters")
        String purpose) {
}
