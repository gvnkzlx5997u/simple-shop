package com.simpleshop.common.config;

import java.io.File;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 层配置：映射媒体目录、启用定时任务。
 *
 * <p>鉴权不在这里：拦截器按前缀挂载是「黑名单」思路，新增路径默认公开；
 * 现在由 {@link SecurityConfig} 的过滤器链统一处理，默认拒绝。
 */
@Configuration
@EnableScheduling
public class WebMvcConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebMvcConfig.class);

    private final AppProperties properties;

    public WebMvcConfig(AppProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        AppProperties.Media media = properties.getMedia();
        String location = media.directoryPath().toString();
        if (!location.endsWith(File.separator)) {
            location = location + File.separator;
        }
        registry.addResourceHandler(media.getUrlPrefix() + "/**")
                .addResourceLocations("file:" + location);

        if (!media.directoryPath().toFile().isDirectory()) {
            log.warn("media directory does not exist yet: {} (url prefix: {})",
                    media.directoryPath(), media.getUrlPrefix());
        } else {
            log.info("serving media: {} -> {}", media.getUrlPrefix() + "/**", location);
        }
    }
}
