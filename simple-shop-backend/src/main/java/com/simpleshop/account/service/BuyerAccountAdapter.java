package com.simpleshop.account.service;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.account.api.BuyerAccountPort;
import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.account.repository.BuyerAccountRepository;
import com.simpleshop.account.support.AccountRules;
import com.simpleshop.common.auth.PasswordHasher;

/**
 * 智能体隐式注册的账号端口实现。
 *
 * <p>只按手机号列认人：取该手机号下最早注册的账号，不再用「用户名刚好等于手机号」
 * 兜底——用户名可被别人先注册，按用户名命中会把陌生人的账号错归给下单顾客。
 * 手机号列没有唯一约束，同一手机号历史上可能有多条，取最早那条保证后续都落到同一个账号。
 *
 * <p>新账号的用户名默认就是手机号；若该用户名已被别的账号占用（例如有人手工注册时
 * 恰好填了这串数字），仍要为新买家另建账号，只给新账号的用户名追加随机后缀，
 * 不去复用、也不改动原来的账号。密码是开发期统一的初始密码（配置项
 * {@code simple-shop.agent.default-buyer-password}）的 BCrypt 哈希，
 * 明文不落库也不返回给调用方；后续接入验证码登录后应停用这套临时办法。
 */
@Service
public class BuyerAccountAdapter implements BuyerAccountPort {

    private final BuyerAccountRepository buyers;
    private final String defaultPassword;

    public BuyerAccountAdapter(
            BuyerAccountRepository buyers,
            @Value("${simple-shop.agent.default-buyer-password:12345678}")
            String defaultPassword) {
        this.buyers = buyers;
        // 启动时校验配置：太短或为空会在第一次建号时才失败，不如启动即报错。
        this.defaultPassword = AccountRules.newPassword(defaultPassword);
    }

    @Override
    @Transactional
    public String resolveOrCreateByPhone(String phone) {
        String normalized = phone == null ? "" : phone.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("phone is required");
        }
        return buyers.findFirstByPhoneOrderByCreateAtAscIdAsc(normalized)
                .map(BuyerAccount::getId)
                .orElseGet(() -> register(normalized));
    }

    private String register(String phone) {
        BuyerAccount account = BuyerAccount.register(
                availableUsername(phone), PasswordHasher.hash(defaultPassword), phone);
        buyers.saveAndFlush(account);
        return account.getId();
    }

    /**
     * 优先用手机号当用户名；已被占用时追加随机后缀，保证唯一又不覆盖原账号。
     * 手机号最长 20 位，后缀固定 9 位，总长仍在用户名 50 位上限内。
     */
    private String availableUsername(String phone) {
        if (!buyers.existsByUsername(phone)) {
            return phone;
        }
        for (int attempt = 0; attempt < 5; attempt++) {
            String candidate = phone + "_"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
            if (!buyers.existsByUsername(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("cannot allocate username for phone " + phone);
    }
}
