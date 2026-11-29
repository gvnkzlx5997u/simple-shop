package com.simpleshop.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付宝沙箱配置，前缀 {@code simple-shop.payment.alipay}。
 *
 * <p>单独一个类而不是挂进 {@code AppProperties}：支付包是叶子模块，它自己的渠道凭据
 * 放在自己包里更内聚；{@code AppProperties} 只留业务口径，不装第三方凭据。
 *
 * <p>密钥只走环境变量，默认空值；{@code enabled=true} 但缺项时网关构造失败，
 * 宁可起不来，也不要静默降级成 Mock 假装支付成功。
 */
@Component
@ConfigurationProperties(prefix = "simple-shop.payment.alipay")
public class AlipayProperties {

    /** 关掉时网关不注册，四个渠道全部回落到 Mock（D1 行为）。 */
    private boolean enabled = false;

    /** 沙箱应用 AppID。 */
    private String appId = "";

    /** 应用私钥（PKCS8，单行 base64，可带 PEM 头）。 */
    private String privateKey = "";

    /** 支付宝公钥（X509，单行 base64，可带 PEM 头）；注意不是应用公钥。 */
    private String alipayPublicKey = "";

    /** 沙箱网关地址；正式环境要换，不要把这里写死成生产。 */
    private String gatewayUrl = "https://openapi-sandbox.dl.alipaydev.com/gateway.do";

    /** 异步通知地址，必须是公网可达的完整 URL。 */
    private String notifyUrl = "";

    /**
     * 支付完成后浏览器回跳的**前缀**，实际拼成 {@code {base}/{orderId}?returned=1}。
     *
     * <p>按订单拼而不是配一个固定地址：回跳必须落在该订单的详情页，前端才能接着轮询结果；
     * 落在订单列表页的话，「确认支付结果中」这个状态根本不会出现。
     */
    private String returnUrlBase = "";

    /** RSA2 = SHA256withRSA；只有老应用才用 RSA。 */
    private String signType = "RSA2";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
    }

    public String getAlipayPublicKey() {
        return alipayPublicKey;
    }

    public void setAlipayPublicKey(String alipayPublicKey) {
        this.alipayPublicKey = alipayPublicKey;
    }

    public String getGatewayUrl() {
        return gatewayUrl;
    }

    public void setGatewayUrl(String gatewayUrl) {
        this.gatewayUrl = gatewayUrl;
    }

    public String getNotifyUrl() {
        return notifyUrl;
    }

    public void setNotifyUrl(String notifyUrl) {
        this.notifyUrl = notifyUrl;
    }

    public String getReturnUrlBase() {
        return returnUrlBase;
    }

    public void setReturnUrlBase(String returnUrlBase) {
        this.returnUrlBase = returnUrlBase;
    }

    public String getSignType() {
        return signType;
    }

    public void setSignType(String signType) {
        this.signType = signType;
    }
}
