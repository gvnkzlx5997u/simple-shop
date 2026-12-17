package com.simpleshop.common.config;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * 业务配置，前缀 {@code simple-shop}。
 *
 * <p>所有值都可以用环境变量覆盖，便于容器部署。
 */
@Component
@ConfigurationProperties(prefix = "simple-shop")
public class AppProperties {

    private final Media media = new Media();
    private final Session session = new Session();
    private final Agent agent = new Agent();
    private final RateLimit rateLimit = new RateLimit();
    private final VerificationCode verificationCode = new VerificationCode();
    private final Pagination pagination = new Pagination();
    private final Payment payment = new Payment();
    private final Order order = new Order();

    /**
     * 出站绝对 URL 的前缀（如 {@code http://1.2.3.4}），只用于智能体响应里的
     * 图片、链接与 {@code permalink_url}。留空表示不绝对化，出站保持相对路径。
     */
    private String publicBaseUrl = "";

    public Media getMedia() {
        return media;
    }

    public Session getSession() {
        return session;
    }

    public Agent getAgent() {
        return agent;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public VerificationCode getVerificationCode() {
        return verificationCode;
    }

    public Pagination getPagination() {
        return pagination;
    }

    public Payment getPayment() {
        return payment;
    }

    public Order getOrder() {
        return order;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    /** 媒体存储与上传限制。 */
    public static class Media {

        private String directory = "./data/media";
        private String urlPrefix = "/media";

        /** 商品主图/图集：只允许图片。 */
        private DataSize goodsImageMaxSize = DataSize.ofMegabytes(5);

        /** 描述内容块中的图片。目前与商品图片同值，但保留独立配置。 */
        private DataSize descriptionImageMaxSize = DataSize.ofMegabytes(5);

        /** 描述内容块中的视频。 */
        private DataSize descriptionVideoMaxSize = DataSize.ofMegabytes(20);

        /** 售后凭证图：与商品图同样是 5MB，但独立配置，将来可以单独调。 */
        private DataSize aftersaleImageMaxSize = DataSize.ofMegabytes(5);

        public String getDirectory() {
            return directory;
        }

        public void setDirectory(String directory) {
            this.directory = directory;
        }

        public String getUrlPrefix() {
            return urlPrefix;
        }

        public void setUrlPrefix(String urlPrefix) {
            this.urlPrefix = urlPrefix;
        }

        public DataSize getGoodsImageMaxSize() {
            return goodsImageMaxSize;
        }

        public void setGoodsImageMaxSize(DataSize goodsImageMaxSize) {
            this.goodsImageMaxSize = goodsImageMaxSize;
        }

        public DataSize getDescriptionImageMaxSize() {
            return descriptionImageMaxSize;
        }

        public void setDescriptionImageMaxSize(DataSize descriptionImageMaxSize) {
            this.descriptionImageMaxSize = descriptionImageMaxSize;
        }

        public DataSize getDescriptionVideoMaxSize() {
            return descriptionVideoMaxSize;
        }

        public DataSize getAftersaleImageMaxSize() {
            return aftersaleImageMaxSize;
        }

        public void setAftersaleImageMaxSize(DataSize aftersaleImageMaxSize) {
            this.aftersaleImageMaxSize = aftersaleImageMaxSize;
        }

        public void setDescriptionVideoMaxSize(DataSize descriptionVideoMaxSize) {
            this.descriptionVideoMaxSize = descriptionVideoMaxSize;
        }

        /** 归一化后的媒体目录绝对路径，用于目录穿越校验。 */
        public Path directoryPath() {
            return Path.of(directory).toAbsolutePath().normalize();
        }
    }

    /** 会话策略。原会话在进程内，靠「容差」吸收并发续期竞态；落库后由行级更新保证，容差已移除。 */
    public static class Session {

        private Duration timeout = Duration.ofMinutes(30);
        private Duration absoluteTimeout = Duration.ofHours(12);
        private Duration touchInterval = Duration.ofSeconds(60);

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

        public Duration getAbsoluteTimeout() {
            return absoluteTimeout;
        }

        public void setAbsoluteTimeout(Duration absoluteTimeout) {
            this.absoluteTimeout = absoluteTimeout;
        }

        public Duration getTouchInterval() {
            return touchInterval;
        }

        public void setTouchInterval(Duration touchInterval) {
            this.touchInterval = touchInterval;
        }
    }

    /** 平台智能体的接入凭据。密钥只在启动时从环境变量读一次，库里只留摘要。 */
    public static class Agent {

        /** 启动引导写入的密钥；为空则不引导，智能体接口全部 401。 */
        private String apiKeyBootstrap = "";

        /** 密钥 last_used_at 的写库节流；它只用于判断「能否安全轮换旧密钥」，不必每次请求都写。 */
        private Duration touchInterval = Duration.ofSeconds(60);

        /** 发现文档里的商城名称；平台接页面上显示的也是它，部署时改成自己组的名字。 */
        private String merchantName = "simple-shop 商城";

        /** 购物车绝对有效期：创建时写死，之后不续期。 */
        private Duration cartTtl = Duration.ofHours(24);

        /** 过期购物车扫描间隔（毫秒）；测试里调大，避免定时任务抢数据。 */
        private long cartCleanupIntervalMs = 60_000;

        /** 每轮最多清理多少辆过期购物车。 */
        private int cartCleanupBatchSize = 200;

        /** 商家智能体 Node 服务的内网地址；chat 入口只转给它，不能由公网直达。 */
        private String chatServiceUrl = "http://localhost:3000";

        /** backend 与 agent 服务之间的独立共享密钥；只走环境变量，空值使工具接口不可用。 */
        private String internalToken = "";

        /** Spring → Node 的建连与整体等待上限；整体预算低于协议建议的 10 秒。 */
        private Duration chatConnectTimeout = Duration.ofSeconds(1);
        private Duration chatReadTimeout = Duration.ofSeconds(9);

        public String getApiKeyBootstrap() {
            return apiKeyBootstrap;
        }

        public void setApiKeyBootstrap(String apiKeyBootstrap) {
            this.apiKeyBootstrap = apiKeyBootstrap;
        }

        public Duration getTouchInterval() {
            return touchInterval;
        }

        public void setTouchInterval(Duration touchInterval) {
            this.touchInterval = touchInterval;
        }

        public String getMerchantName() {
            return merchantName;
        }

        public void setMerchantName(String merchantName) {
            this.merchantName = merchantName;
        }

        public Duration getCartTtl() {
            return cartTtl;
        }

        public void setCartTtl(Duration cartTtl) {
            this.cartTtl = cartTtl;
        }

        public long getCartCleanupIntervalMs() {
            return cartCleanupIntervalMs;
        }

        public void setCartCleanupIntervalMs(long cartCleanupIntervalMs) {
            this.cartCleanupIntervalMs = cartCleanupIntervalMs;
        }

        public int getCartCleanupBatchSize() {
            return cartCleanupBatchSize;
        }

        public void setCartCleanupBatchSize(int cartCleanupBatchSize) {
            this.cartCleanupBatchSize = cartCleanupBatchSize;
        }

        public String getChatServiceUrl() {
            return chatServiceUrl;
        }

        public void setChatServiceUrl(String chatServiceUrl) {
            this.chatServiceUrl = chatServiceUrl;
        }

        public String getInternalToken() {
            return internalToken;
        }

        public void setInternalToken(String internalToken) {
            this.internalToken = internalToken;
        }

        public Duration getChatConnectTimeout() {
            return chatConnectTimeout;
        }

        public void setChatConnectTimeout(Duration chatConnectTimeout) {
            this.chatConnectTimeout = chatConnectTimeout;
        }

        public Duration getChatReadTimeout() {
            return chatReadTimeout;
        }

        public void setChatReadTimeout(Duration chatReadTimeout) {
            this.chatReadTimeout = chatReadTimeout;
        }
    }

    /** 手机验证码策略：有效期、重发间隔与单码最大尝试次数。 */
    public static class VerificationCode {

        private Duration ttl = Duration.ofMinutes(10);
        private Duration resendInterval = Duration.ofSeconds(60);
        private int maxAttempts = 5;
        /** 仅自动化测试固定验证码用；生产留空，走随机 6 位并打印到终端日志。 */
        private String fixedCode = "";

        public Duration getTtl() {
            return ttl;
        }

        public void setTtl(Duration ttl) {
            this.ttl = ttl;
        }

        public Duration getResendInterval() {
            return resendInterval;
        }

        public void setResendInterval(Duration resendInterval) {
            this.resendInterval = resendInterval;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public String getFixedCode() {
            return fixedCode;
        }

        public void setFixedCode(String fixedCode) {
            this.fixedCode = fixedCode;
        }
    }

    public static class RateLimit {

        /** 保护性限流总开关：开发与测试直接关掉，而不是把阈值调大。 */
        private boolean enabled = true;
        private int registerPerMinute = 50;
        private int loginPerMinute = 50;
        private int orderPerMinute = 1000;
        private int phoneCodeSendPerMinute = 10;
        private int phoneCodeVerifyPerMinute = 20;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRegisterPerMinute() {
            return registerPerMinute;
        }

        public void setRegisterPerMinute(int registerPerMinute) {
            this.registerPerMinute = registerPerMinute;
        }

        public int getLoginPerMinute() {
            return loginPerMinute;
        }

        public void setLoginPerMinute(int loginPerMinute) {
            this.loginPerMinute = loginPerMinute;
        }

        public int getOrderPerMinute() {
            return orderPerMinute;
        }

        public void setOrderPerMinute(int orderPerMinute) {
            this.orderPerMinute = orderPerMinute;
        }

        public int getPhoneCodeSendPerMinute() {
            return phoneCodeSendPerMinute;
        }

        public void setPhoneCodeSendPerMinute(int phoneCodeSendPerMinute) {
            this.phoneCodeSendPerMinute = phoneCodeSendPerMinute;
        }

        public int getPhoneCodeVerifyPerMinute() {
            return phoneCodeVerifyPerMinute;
        }

        public void setPhoneCodeVerifyPerMinute(int phoneCodeVerifyPerMinute) {
            this.phoneCodeVerifyPerMinute = phoneCodeVerifyPerMinute;
        }
    }

    /** 支付包配置。Mock 是本阶段的默认实现，真实渠道接入时在这里加开关。 */
    public static class Payment {

        private final Mock mock = new Mock();

        public Mock getMock() {
            return mock;
        }

        public static class Mock {

            /** 关掉 Mock 又没有真实适配器时，启动会告警、支付一律拒绝，不静默装成功。 */
            private boolean enabled = true;

            /** 把这些渠道的支付强制置为失败；测试用来覆盖「失败仍待支付」的分支。 */
            private List<String> failChannels = List.of();

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public List<String> getFailChannels() {
                return failChannels;
            }

            public void setFailChannels(List<String> failChannels) {
                this.failChannels = failChannels;
            }
        }
    }

    /** 订单时序配置：支付时限由业务口径定死 24 小时，扫描间隔与批量留给超时任务。 */
    public static class Order {

        private Duration paymentTimeout = Duration.ofHours(24);

        /** 超时扫描间隔（毫秒）；测试里调大，避免定时任务干扰用例。 */
        private long timeoutScanIntervalMs = 60_000;

        /** 每轮最多处理多少笔，避免一次扫全表、长事务。 */
        private int timeoutBatchSize = 200;

        public Duration getPaymentTimeout() {
            return paymentTimeout;
        }

        public void setPaymentTimeout(Duration paymentTimeout) {
            this.paymentTimeout = paymentTimeout;
        }

        public long getTimeoutScanIntervalMs() {
            return timeoutScanIntervalMs;
        }

        public void setTimeoutScanIntervalMs(long timeoutScanIntervalMs) {
            this.timeoutScanIntervalMs = timeoutScanIntervalMs;
        }

        public int getTimeoutBatchSize() {
            return timeoutBatchSize;
        }

        public void setTimeoutBatchSize(int timeoutBatchSize) {
            this.timeoutBatchSize = timeoutBatchSize;
        }
    }

    public static class Pagination {

        private int defaultSize = 10;
        private int maxSize = 100;

        public int getDefaultSize() {
            return defaultSize;
        }

        public void setDefaultSize(int defaultSize) {
            this.defaultSize = defaultSize;
        }

        public int getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(int maxSize) {
            this.maxSize = maxSize;
        }
    }
}
