package com.simpleshop.agent.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.simpleshop.common.config.AppProperties;

/**
 * 出站 URL 绝对化：feed 的 {@code images[]}、{@code continue_url}、{@code links}、
 * {@code permalink_url} 都要是调用方能直接取用的绝对地址。
 *
 * <p>只在出站 DTO 里拼，不改库、也不动媒体上传的入站校验（库里仍是 {@code /media/...} 相对串）。
 * 为什么不改库：存量接口与 E2E 都按相对路径断言，把库和接口一起改属于重构，
 * 而 agent 需要的只是「输出时补上前缀」。
 *
 * <p>未配置 {@code simple-shop.public-base-url} 时原样返回相对路径并告警一次：
 * 本地开发不需要它；线上漏配时宁可给出相对路径（明显不可用），也不在启动时直接失败，
 * 以免整站因为一个展示字段起不来。
 */
@Component
public class PublicUrlBuilder {

    private static final Logger log = LoggerFactory.getLogger(PublicUrlBuilder.class);

    private final String baseUrl;

    public PublicUrlBuilder(AppProperties properties) {
        this.baseUrl = normalize(properties.getPublicBaseUrl());
        if (this.baseUrl.isEmpty()) {
            log.warn("simple-shop.public-base-url is empty; agent responses will carry relative URLs");
        }
    }

    public boolean isConfigured() {
        return !baseUrl.isEmpty();
    }

    public String absolute(String path) {
        if (path == null || path.isEmpty() || !isConfigured()) {
            return path;
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        return path.startsWith("/") ? baseUrl + path : baseUrl + "/" + path;
    }

    private static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
