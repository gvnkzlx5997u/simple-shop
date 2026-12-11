package com.simpleshop.common.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.simpleshop.common.config.AppProperties;

/**
 * 启动引导：把 {@code AGENT_API_KEY} 环境变量里的接入密钥幂等写入库。
 *
 * <p>为什么要有这一步：部署时不该有人手工连库插一行密钥，也不该把密钥写进代码或镜像。
 * 环境变量进、库里只留摘要，重启多少次都只有一行。
 *
 * <p>已经存在同一把密钥时不做任何修改——尤其不能把手工停用（REVOKED）的密钥改回 ACTIVE，
 * 那等于「重启即复活」，会让轮换失去意义。
 */
@Component
public class AgentKeyBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentKeyBootstrap.class);

    private static final String PLATFORM_KEY_NAME = "platform";

    private final AgentKeyStore keys;
    private final AppProperties properties;

    public AgentKeyBootstrap(AgentKeyStore keys, AppProperties properties) {
        this.keys = keys;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        String rawKey = properties.getAgent().getApiKeyBootstrap();
        if (rawKey == null || rawKey.isBlank()) {
            log.info("agent api key bootstrap: not configured (AGENT_API_KEY empty)");
            return;
        }
        if (!rawKey.startsWith(AgentKeyStore.KEY_PREFIX)) {
            // 这是本地联调最常见的一处误配：只填了随机段，没带 sk_live_ 前缀。
            // 明确说清楚，否则后续只有 401，看不出根因。
            log.error("agent api key bootstrap rejected: AGENT_API_KEY must be the full key "
                    + "including the {} prefix; agent endpoints will answer 401 until this is fixed",
                    AgentKeyStore.KEY_PREFIX);
            return;
        }
        try {
            boolean inserted = keys.ensureBootstrapKey(rawKey, PLATFORM_KEY_NAME);
            // 只记录前缀与结果，绝不记录密钥本身
            log.info("agent api key bootstrap: name={} prefix={} inserted={}",
                    PLATFORM_KEY_NAME, rawKey.substring(0, Math.min(12, rawKey.length())), inserted);
        } catch (RuntimeException exception) {
            // 引导失败不该让服务起不来：没有密钥只是智能体接口用不了，商城照常营业
            log.error("agent api key bootstrap failed", exception);
        }
    }
}
