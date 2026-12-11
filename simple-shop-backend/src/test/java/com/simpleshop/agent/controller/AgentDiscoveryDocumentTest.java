package com.simpleshop.agent.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.agent.support.PublicUrlBuilder;
import com.simpleshop.common.config.AppProperties;

class AgentDiscoveryDocumentTest {

    @SuppressWarnings("unchecked")
    private static Map<String, Object> endpoints(Map<String, Object> document) {
        return (Map<String, Object>) document.get("endpoints");
    }

    @Test
    @DisplayName("配置了公网前缀：四个入口都是绝对地址")
    void absolutizesEndpoints() {
        AppProperties properties = new AppProperties();
        properties.getAgent().setMerchantName("小组3·商城");
        properties.setPublicBaseUrl("http://1.2.3.4");
        PublicUrlBuilder urls = new PublicUrlBuilder(properties);

        Map<String, Object> document = new AgentDiscoveryController(properties, urls).document();

        assertThat(document.get("name")).isEqualTo("小组3·商城");
        assertThat(endpoints(document))
                .containsEntry("product_feed", "http://1.2.3.4/api/agent/feed")
                .containsEntry("carts", "http://1.2.3.4/api/agent/carts")
                .containsEntry("checkout_sessions", "http://1.2.3.4/api/agent/checkout_sessions")
                .containsEntry("merchant_agent", "http://1.2.3.4/api/agent/chat");
    }

    @Test
    @DisplayName("未配置前缀：退化相对路径，不影响结构")
    void fallsBackToRelative() {
        AppProperties properties = new AppProperties();
        Map<String, Object> document =
                new AgentDiscoveryController(properties, new PublicUrlBuilder(properties)).document();

        assertThat(endpoints(document).get("carts")).isEqualTo("/api/agent/carts");
        assertThat(document.get("transports")).isEqualTo(List.of("rest"));
    }
}
