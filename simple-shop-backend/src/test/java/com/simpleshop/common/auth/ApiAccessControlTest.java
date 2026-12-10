package com.simpleshop.common.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.simpleshop.testing.DataLayerTestBase;

/**
 * 入口鉴权：默认拒绝、白名单、以及两类主体的错误格式。
 *
 * <p>智能体路径此刻还没有控制器，所以「带密钥」的用例只能断言「过了鉴权」——
 * 落到 404 说明请求已经到了 DispatcherServlet，而不是被 401 拦在门口。
 */
class ApiAccessControlTest extends DataLayerTestBase {

    private static final String RAW_KEY = "sk_live_access_control_0123456789";

    @Autowired
    private AgentKeyStore agentKeys;

    @Test
    @DisplayName("公开接口不需要身份")
    void publicEndpointsStayOpen() throws Exception {
        mockMvc.perform(get("/api/public/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("未登记的路径不再默认放行：匿名访问 401")
    void unknownPathRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/not-registered"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(10002));
    }

    @Test
    @DisplayName("存量接口匿名访问仍是 401 + 10002")
    void businessEndpointsRequireSession() throws Exception {
        mockMvc.perform(get("/api/buyer/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(10002))
                .andExpect(jsonPath("$.message").value("session invalid or expired"));
    }

    @Test
    @DisplayName("智能体路径无密钥：按协议输出 {type, code, message, param}")
    void agentPathWithoutKeyUsesProtocolBody() throws Exception {
        mockMvc.perform(post("/api/agent/carts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("invalid_request"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("智能体路径错误密钥：同样 401 且不泄露细节")
    void agentPathWithWrongKeyIsRejected() throws Exception {
        mockMvc.perform(get("/api/agent/feed")
                        .header("Authorization", "Bearer sk_live_wrong_key_000000"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("智能体路径带有效密钥：通过鉴权，落到没有控制器的 404")
    void agentPathWithValidKeyPassesAuthentication() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");

        mockMvc.perform(get("/api/agent/_probe")
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", "2026-11-19"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("带密钥且版本正确：探活端点可达，响应不是存量外壳")
    void probeReachableWithValidKeyAndVersion() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");

        mockMvc.perform(get("/api/agent/health")
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", "2026-11-19"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    @DisplayName("带密钥但缺版本头：400 + 协议错误对象，不进入业务层")
    void missingVersionHeaderIsRejected() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");

        mockMvc.perform(get("/api/agent/health")
                        .header("Authorization", "Bearer " + RAW_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("invalid_request"))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMS"))
                .andExpect(jsonPath("$.param").value("API-Version"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("版本头不在支持列表：同样 400")
    void unsupportedVersionHeaderIsRejected() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");

        mockMvc.perform(get("/api/agent/health")
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", "1999-01-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMS"));
    }

    @Test
    @DisplayName("智能体购物车与结算段同样受保护")
    void rootAgentPrefixesAreProtected() throws Exception {
        mockMvc.perform(get("/api/agent/checkout_sessions/cs_1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("支付渠道回调保持匿名可达（鉴权由验签承担）")
    void paymentNotifyStaysAnonymous() throws Exception {
        // 该控制器默认未启用（需 ALIPAY_ENABLED=true），因此这里只会落到 404；
        // 关键是它不能被鉴权挡在 401——否则真实支付的成功通知会被静默丢弃。
        mockMvc.perform(post("/api/payments/alipay/notify")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("out_trade_no", "SO-1"))
                .andExpect(status().isNotFound());
    }
}
