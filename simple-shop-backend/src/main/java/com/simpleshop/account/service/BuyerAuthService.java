package com.simpleshop.account.service;

import com.simpleshop.account.dto.BuyerLoginRequest;
import com.simpleshop.account.dto.BuyerRegisterRequest;
import com.simpleshop.account.dto.ChangePasswordRequest;
import com.simpleshop.account.dto.PhoneCodeData;
import com.simpleshop.account.dto.PhoneCodeSendRequest;
import com.simpleshop.account.dto.PhoneLoginRequest;
import com.simpleshop.account.dto.ResetPasswordByPhoneRequest;
import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.common.auth.AuthPrincipal;
import com.simpleshop.common.auth.SessionStore;

/**
 * 买家注册、登录与账号读取。
 */
public interface BuyerAuthService {

    void register(BuyerRegisterRequest request, String clientKey);

    SessionStore.Session login(BuyerLoginRequest request, String clientKey);

    PhoneCodeData sendPhoneCode(PhoneCodeSendRequest request, String clientKey);

    PhoneLoginResult loginByPhone(PhoneLoginRequest request, String clientKey);

    void changePassword(AuthPrincipal principal, ChangePasswordRequest request);

    void resetPasswordByPhone(ResetPasswordByPhoneRequest request, String clientKey);

    /** 过渡方法：S3 改为 AccountQueryPort 后删除。 */
    BuyerAccount requireAccount(String id);

    record PhoneLoginResult(SessionStore.Session session, boolean newAccount) {
    }
}
