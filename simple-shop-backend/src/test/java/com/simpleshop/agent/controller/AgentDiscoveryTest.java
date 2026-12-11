package com.simpleshop.agent.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.testing.DataLayerTestBase;

/**
 * 发现文档：公开可读、形状符合协议、不带存量响应外壳。
 *
 * <p>未配置 {@code public-base-url} 时端点给相对路径（本地开发）；绝对化由
 * {@link com.simpleshop.agent.support.PublicUrlBuilderTest} 单独覆盖。
 */
class AgentDiscoveryTest extends DataLayerTestBase {

    @Test
    @DisplayName("匿名的发现文档：200，协议版本、能力与四个入口都在")
    void discoveryIsPublic() throws Exception {
        mockMvc.perform(get("/.well-known/acp.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").isNotEmpty())
                .andExpect(jsonPath("$.protocol.name").value("acp"))
                .andExpect(jsonPath("$.protocol.supported_versions[0]").value("2026-11-19"))
                .andExpect(jsonPath("$.transports[0]").value("rest"))
                .andExpect(jsonPath("$.capabilities.services").isArray())
                .andExpect(jsonPath("$.endpoints.product_feed").value("/api/agent/feed"))
                .andExpect(jsonPath("$.endpoints.carts").value("/api/agent/carts"))
                .andExpect(jsonPath("$.endpoints.checkout_sessions").value("/api/agent/checkout_sessions"))
                .andExpect(jsonPath("$.endpoints.merchant_agent").value("/api/agent/chat"))
                // 不是存量外壳：没有 code / data 两个键
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("发现文档不要求版本头：缺 API-Version 也能读")
    void discoverySkipsVersionHeader() throws Exception {
        assertThat(mockMvc.perform(get("/.well-known/acp.json"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
