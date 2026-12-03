package com.simpleshop.common.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 凭据摘要：会话令牌与接入密钥都只把 SHA-256 存进库。
 *
 * <p>用的是普通 SHA-256 而不是 BCrypt：两者都是高熵随机串，不存在字典攻击面，
 * 慢哈希只会给每个请求凭空加几十毫秒。BCrypt 留给用户口令（{@link PasswordHasher}）。
 */
public final class TokenHash {

    private TokenHash() {
    }

    public static String hex(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
