package com.simpleshop.account.controller.buyer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.account.dto.AuthTokenData;
import com.simpleshop.account.dto.BuyerLoginRequest;
import com.simpleshop.account.dto.BuyerRegisterRequest;
import com.simpleshop.account.dto.ChangePasswordRequest;
import com.simpleshop.account.dto.PhoneCodeData;
import com.simpleshop.account.dto.PhoneCodeSendRequest;
import com.simpleshop.account.dto.PhoneLoginData;
import com.simpleshop.account.dto.PhoneLoginRequest;
import com.simpleshop.account.dto.ResetPasswordByPhoneRequest;
import com.simpleshop.account.service.BuyerAuthService;
import com.simpleshop.common.api.ApiResponse;
import com.simpleshop.common.api.ClientIp;
import com.simpleshop.common.auth.AuthPrincipal;
import com.simpleshop.common.auth.BearerToken;
import com.simpleshop.common.auth.CurrentUser;
import com.simpleshop.common.auth.SessionStore;
import com.simpleshop.common.text.UtcIso8601;

/**
 * 买家注册、登录、退出、改密与手机验证码。
 */
@RestController
@RequestMapping("/api/buyer/auth")
@Tag(name = "买家认证")
public class BuyerAuthController {

    private final BuyerAuthService authService;
    private final SessionStore sessions;

    public BuyerAuthController(BuyerAuthService authService, SessionStore sessions) {
        this.authService = authService;
        this.sessions = sessions;
    }

    @PostMapping("/register")
    @Operation(summary = "买家注册")
    public ApiResponse<Void> register(
            @Valid @RequestBody BuyerRegisterRequest request, HttpServletRequest httpRequest) {
        authService.register(request, ClientIp.of(httpRequest));
        return ApiResponse.ok();
    }

    @PostMapping("/session")
    @Operation(summary = "买家登录")
    public ApiResponse<AuthTokenData> login(
            @Valid @RequestBody BuyerLoginRequest request, HttpServletRequest httpRequest) {
        SessionStore.Session session = authService.login(request, ClientIp.of(httpRequest));
        return ApiResponse.ok(token(session));
    }

    @PostMapping("/phone-code")
    @Operation(summary = "发送手机验证码：LOGIN 用于手机号登录，RESET_PASSWORD 用于设置/重置密码")
    public ApiResponse<PhoneCodeData> sendPhoneCode(
            @Valid @RequestBody PhoneCodeSendRequest request, HttpServletRequest httpRequest) {
        return ApiResponse.ok(authService.sendPhoneCode(request, ClientIp.of(httpRequest)));
    }

    @PostMapping("/session/phone-code")
    @Operation(summary = "手机号 + 验证码登录；未注册手机号验证通过后自动建号")
    public ApiResponse<PhoneLoginData> loginByPhone(
            @Valid @RequestBody PhoneLoginRequest request, HttpServletRequest httpRequest) {
        BuyerAuthService.PhoneLoginResult result =
                authService.loginByPhone(request, ClientIp.of(httpRequest));
        SessionStore.Session session = result.session();
        return ApiResponse.ok(new PhoneLoginData(
                session.token(), UtcIso8601.ofInstant(session.expireAt()), result.newAccount()));
    }

    @PutMapping("/password")
    @Operation(summary = "买家修改密码（校验原密码）；成功后全部买家会话失效")
    @SecurityRequirement(name = "bearerAuth")
    public ApiResponse<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest request, HttpServletRequest httpRequest) {
        AuthPrincipal principal = CurrentUser.require(httpRequest);
        authService.changePassword(principal, request);
        return ApiResponse.ok();
    }

    @PostMapping("/password/reset")
    @Operation(summary = "手机验证码设置/重置密码；成功后全部买家会话失效")
    public ApiResponse<Void> resetPasswordByPhone(
            @Valid @RequestBody ResetPasswordByPhoneRequest request,
            HttpServletRequest httpRequest) {
        authService.resetPasswordByPhone(request, ClientIp.of(httpRequest));
        return ApiResponse.ok();
    }

    @DeleteMapping("/session")
    @Operation(summary = "买家退出；无令牌或令牌无效时也返回成功")
    public ApiResponse<Void> logout(HttpServletRequest httpRequest) {
        String token = BearerToken.extract(httpRequest);
        if (token != null) {
            sessions.remove(token);
        }
        return ApiResponse.ok();
    }

    private AuthTokenData token(SessionStore.Session session) {
        return new AuthTokenData(session.token(), UtcIso8601.ofInstant(session.expireAt()));
    }
}
