package com.simpleshop.account.service;

import org.springframework.stereotype.Service;

import com.simpleshop.account.api.BuyerAccountPort;

/**
 * 智能体隐式注册的账号端口实现：统一委托给 {@link BuyerPhoneAccountService}，
 * 与验证码登录共用同一套手机号唯一与建号规则。
 */
@Service
public class BuyerAccountAdapter implements BuyerAccountPort {

    private final BuyerPhoneAccountService accounts;

    public BuyerAccountAdapter(BuyerPhoneAccountService accounts) {
        this.accounts = accounts;
    }

    @Override
    public String resolveOrCreateByPhone(String phone) {
        return accounts.resolveOrCreate(phone).account().getId();
    }
}
