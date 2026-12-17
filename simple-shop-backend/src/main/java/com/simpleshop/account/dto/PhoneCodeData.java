package com.simpleshop.account.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 验证码发送结果。验证码只打印到后端终端日志供人工发送，接口响应不返回明文。
 */
public record PhoneCodeData(
        @JsonProperty("expire_at") String expireAt,
        @JsonProperty("resend_after") int resendAfter) {
}
