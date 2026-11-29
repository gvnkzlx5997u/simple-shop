package com.simpleshop.payment.testing;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import com.simpleshop.payment.config.AlipayProperties;

/**
 * 支付宝测试夹具：运行时生成一对 RSA 密钥，仓库里不放任何凭据。
 *
 * <p>注意这里的「支付宝公钥」用的其实是应用密钥对的公钥——测试只验证签名与拼串机制，
 * 不模拟真实的密钥交换；真实沙箱用的是控制台上两把不同的密钥。
 */
public final class AlipayTestFixture {

    public static final String APP_ID = "2021000000000000";
    public static final String GATEWAY = "https://openapi-sandbox.dl.alipaydev.com/gateway.do";
    public static final String NOTIFY_URL = "http://203.0.113.10/api/payments/alipay/notify";
    public static final String RETURN_URL_BASE = "http://203.0.113.10/orders";
    public static final String RETURN_URL = RETURN_URL_BASE + "/ORD-1?returned=1";

    private static final KeyPair KEYS = generate();

    private AlipayTestFixture() {
    }

    public static KeyPair keys() {
        return KEYS;
    }

    public static String privateKeyBase64() {
        return Base64.getEncoder().encodeToString(KEYS.getPrivate().getEncoded());
    }

    public static String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded());
    }

    public static AlipayProperties properties() {
        AlipayProperties properties = new AlipayProperties();
        properties.setEnabled(true);
        properties.setAppId(APP_ID);
        properties.setPrivateKey(privateKeyBase64());
        properties.setAlipayPublicKey(publicKeyBase64());
        properties.setGatewayUrl(GATEWAY);
        properties.setNotifyUrl(NOTIFY_URL);
        properties.setReturnUrlBase(RETURN_URL_BASE);
        properties.setSignType("RSA2");
        return properties;
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("RSA is not available", exception);
        }
    }
}
