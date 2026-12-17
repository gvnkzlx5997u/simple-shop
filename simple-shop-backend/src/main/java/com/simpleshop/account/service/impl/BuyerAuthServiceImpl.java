package com.simpleshop.account.service.impl;

import com.simpleshop.account.service.BuyerAuthService;
import com.simpleshop.account.service.BuyerPhoneAccountService;
import com.simpleshop.account.service.PhoneVerificationService;

import java.util.Locale;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.account.dto.BuyerLoginRequest;
import com.simpleshop.account.dto.BuyerRegisterRequest;
import com.simpleshop.account.dto.ChangePasswordRequest;
import com.simpleshop.account.dto.PhoneCodeData;
import com.simpleshop.account.dto.PhoneCodeSendRequest;
import com.simpleshop.account.dto.PhoneLoginRequest;
import com.simpleshop.account.dto.ResetPasswordByPhoneRequest;
import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.account.repository.BuyerAccountRepository;
import com.simpleshop.account.support.AccountRules;
import com.simpleshop.account.support.PhoneCodePurpose;
import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.audit.OperationLogService;
import com.simpleshop.common.auth.AuthPrincipal;
import com.simpleshop.common.auth.AuthRole;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.common.auth.SessionStore;
import com.simpleshop.common.security.RateLimiter;
import com.simpleshop.common.text.UtcIso8601;
import com.simpleshop.common.tx.AfterCommit;

/**
 * 买家注册、登录与账号读取。
 */
@Service
public class BuyerAuthServiceImpl implements BuyerAuthService {

    private final BuyerAccountRepository buyers;
    private final SessionStore sessions;
    private final RateLimiter rateLimiter;
    private final PhoneVerificationService phoneCodes;
    private final BuyerPhoneAccountService phoneAccounts;
    private final OperationLogService audit;

    public BuyerAuthServiceImpl(
            BuyerAccountRepository buyers,
            SessionStore sessions,
            RateLimiter rateLimiter,
            PhoneVerificationService phoneCodes,
            BuyerPhoneAccountService phoneAccounts,
            OperationLogService audit) {
        this.buyers = buyers;
        this.sessions = sessions;
        this.rateLimiter = rateLimiter;
        this.phoneCodes = phoneCodes;
        this.phoneAccounts = phoneAccounts;
        this.audit = audit;
    }

    @Transactional
    public void register(BuyerRegisterRequest request, String clientKey) {
        requireRateLimit(RateLimiter.Scope.REGISTER, clientKey);
        String username = AccountRules.username(request.username());
        String password = AccountRules.newPassword(request.password());
        String phone = AccountRules.phone(request.phone());

        if (buyers.existsByUsername(username)) {
            throw new BusinessException(ErrorCode.USERNAME_TAKEN);
        }
        if (buyers.existsByPhone(phone)) {
            throw new BusinessException(ErrorCode.PHONE_TAKEN);
        }
        try {
            buyers.saveAndFlush(BuyerAccount.register(
                    username, PasswordHasher.hash(password), phone));
        } catch (DataIntegrityViolationException exception) {
            if (isPhoneConflict(exception, phone)) {
                throw new BusinessException(ErrorCode.PHONE_TAKEN);
            }
            throw new BusinessException(ErrorCode.USERNAME_TAKEN);
        }
    }

    /** 登录要写一行会话，不能标 readOnly：只读事务在 Hibernate 下会跳过刷写。 */
    @Transactional
    public SessionStore.Session login(BuyerLoginRequest request, String clientKey) {
        requireRateLimit(RateLimiter.Scope.LOGIN,
                RateLimiter.loginKey(request.username(), clientKey));
        String username = AccountRules.username(request.username());
        String password = AccountRules.loginPassword(request.password());

        BuyerAccount buyer = buyers.findByUsername(username).orElse(null);
        if (buyer == null || !PasswordHasher.matches(password, buyer.getPassword())) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }
        return sessions.create(new AuthPrincipal(
                AuthRole.BUYER, buyer.getId(), buyer.getUsername()));
    }

    @Transactional
    public PhoneCodeData sendPhoneCode(PhoneCodeSendRequest request, String clientKey) {
        PhoneCodePurpose purpose = PhoneCodePurpose.parse(request.purpose());
        String phone = AccountRules.phone(request.phone());
        requireRateLimit(RateLimiter.Scope.PHONE_CODE_SEND, RateLimiter.loginKey(phone, clientKey));
        PhoneVerificationService.IssuedCode issued = phoneCodes.issue(phone, purpose);
        return new PhoneCodeData(UtcIso8601.of(issued.expiresAt()), issued.resendAfterSeconds());
    }

    @Transactional
    public PhoneLoginResult loginByPhone(PhoneLoginRequest request, String clientKey) {
        String phone = AccountRules.phone(request.phone());
        requireRateLimit(RateLimiter.Scope.PHONE_CODE_VERIFY, RateLimiter.loginKey(phone, clientKey));
        phoneCodes.consume(phone, PhoneCodePurpose.LOGIN, request.code());
        BuyerPhoneAccountService.Resolved resolved = phoneAccounts.resolveOrCreate(phone);
        BuyerAccount buyer = resolved.account();
        SessionStore.Session session = sessions.create(new AuthPrincipal(
                AuthRole.BUYER, buyer.getId(), buyer.getUsername()));
        return new PhoneLoginResult(session, resolved.created());
    }

    @Transactional
    public void changePassword(AuthPrincipal principal, ChangePasswordRequest request) {
        BuyerAccount buyer = buyers.findById(principal.subjectId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SESSION_INVALID));
        if (request.oldPassword() == null
                || request.oldPassword().isBlank()
                || !PasswordHasher.matches(request.oldPassword(), buyer.getPassword())) {
            throw new BusinessException(ErrorCode.OLD_PASSWORD_MISMATCH);
        }
        String newPassword = AccountRules.newPassword(request.newPassword());
        buyer.changePassword(PasswordHasher.hash(newPassword));
        buyers.saveAndFlush(buyer);
        AfterCommit.run(() -> sessions.removeAllFor(AuthRole.BUYER, buyer.getId()));
        audit.log(OperationLogService.CHANGE_PASSWORD,
                OperationLogService.TARGET_ACCOUNT, buyer.getId());
    }

    @Transactional
    public void resetPasswordByPhone(ResetPasswordByPhoneRequest request, String clientKey) {
        String phone = AccountRules.phone(request.phone());
        String newPassword = AccountRules.newPassword(request.newPassword());
        requireRateLimit(RateLimiter.Scope.PHONE_CODE_VERIFY, RateLimiter.loginKey(phone, clientKey));
        phoneCodes.consume(phone, PhoneCodePurpose.RESET_PASSWORD, request.code());
        BuyerAccount buyer = phoneAccounts.resolveOrCreate(phone).account();
        buyer.changePassword(PasswordHasher.hash(newPassword));
        buyers.saveAndFlush(buyer);
        AfterCommit.run(() -> sessions.removeAllFor(AuthRole.BUYER, buyer.getId()));
        audit.log(OperationLogService.CHANGE_PASSWORD,
                OperationLogService.TARGET_ACCOUNT, buyer.getId());
    }

    /** 按主键加载买家账号，供 account 之外的只读查询使用。 */
    @Transactional(readOnly = true)
    public BuyerAccount requireAccount(String id) {
        return buyers.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND));
    }

    private void requireRateLimit(RateLimiter.Scope scope, String clientKey) {
        if (!rateLimiter.tryAcquire(scope, clientKey)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }
    }

    private boolean isPhoneConflict(DataIntegrityViolationException exception, String phone) {
        Throwable cause = exception.getMostSpecificCause();
        String message = cause == null ? null : cause.getMessage();
        if (message != null && message.toLowerCase(Locale.ROOT).contains("uk_buyer_phone")) {
            return true;
        }
        return buyers.existsByPhone(phone);
    }
}
