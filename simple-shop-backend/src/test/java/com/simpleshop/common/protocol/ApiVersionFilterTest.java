package com.simpleshop.common.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.simpleshop.common.auth.AgentPaths;

class ApiVersionFilterTest {

    private final ApiVersionFilter filter = new ApiVersionFilter(new ObjectMapper());

    @Test
    @DisplayName("受支持版本：放行，并把版本记到请求属性上")
    void passesSupportedVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agent/feed");
        request.addHeader(ApiVersionFilter.HEADER, ApiVersionFilter.SUPPORTED_VERSION);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(request.getAttribute(ApiVersionFilter.ATTR_VERSION))
                .isEqualTo(ApiVersionFilter.SUPPORTED_VERSION);
    }

    @Test
    @DisplayName("缺失版本头：400 + 协议错误对象，且不进入业务链")
    void rejectsMissingVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agent/feed");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"code\":\"INVALID_PARAMS\"")
                .contains("\"param\":\"$.headers.API-Version\"")
                .doesNotContain("\"data\"");
    }

    @Test
    @DisplayName("不受支持的版本：同样 400")
    void rejectsUnsupportedVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agent/carts/cart_1");
        request.addHeader(ApiVersionFilter.HEADER, "1999-01-01");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("not supported");
    }

    @Test
    @DisplayName("存量路径不受影响：版本头缺失也放行")
    void ignoresExistingEndpoints() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/buyer/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("前缀匹配带边界：/carts-export 这类未来路径不被误伤")
    void prefixMatchRequiresBoundary() {
        assertThat(AgentPaths.isAgentPath("/api/agent")).isTrue();
        assertThat(AgentPaths.isAgentPath("/api/agent/carts/cart_1")).isTrue();
        assertThat(AgentPaths.isAgentPath("/api/agentx")).isFalse();
        assertThat(AgentPaths.isAgentPath("/api/agent/health")).isTrue();
        assertThat(AgentPaths.isAgentPath("/api/buyer/orders")).isFalse();
        // 协议示例的根路径不再属于智能体命名空间：路径收在 /api/agent 下。
        assertThat(AgentPaths.isAgentPath("/carts")).isFalse();
    }
}
