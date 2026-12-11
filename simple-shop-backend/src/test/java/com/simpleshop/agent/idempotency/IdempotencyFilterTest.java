package com.simpleshop.agent.idempotency;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.simpleshop.common.auth.AgentKeyStore;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 幂等过滤器的入口行为：缺头即 400。
 *
 * <p>用真实的 MockMvc 链路（含 Security 与版本头）验证「过滤器确实挂上了」——
 * 只测过滤器本身证明不了装配正确。
 */
class IdempotencyFilterTest extends DataLayerTestBase {

    private static final String RAW_KEY = "sk_live_idempotency_0123456789";

    @Autowired
    private AgentKeyStore agentKeys;

    @Test
    @DisplayName("智能体 POST 缺 Idempotency-Key：400 + 协议错误对象")
    void missingKeyIsRejected() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");

        mockMvc.perform(post("/api/agent/carts")
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", "2026-11-19")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"line_items\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("invalid_request"))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMS"))
                .andExpect(jsonPath("$.param").value("Idempotency-Key"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("存量 POST 不受影响：缺该头仍然走原逻辑")
    void webPostIsNotAffected() throws Exception {
        mockMvc.perform(post("/api/buyer/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody\",\"password\":\"whatever1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").isNumber());
    }
}
