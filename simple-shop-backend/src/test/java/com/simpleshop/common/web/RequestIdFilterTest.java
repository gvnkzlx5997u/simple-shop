package com.simpleshop.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @Test
    @DisplayName("透传调用方的请求 ID，并回带同值")
    void passesThroughIncomingId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agent/feed");
        request.addHeader(RequestIdFilter.HEADER, "req-abc.123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getHeader(RequestIdFilter.HEADER)).isEqualTo("req-abc.123");
    }

    @Test
    @DisplayName("缺失或非法值：生成新 ID，不把脏值写进日志与响应头")
    void generatesWhenMissingOrIllegal() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/api/agent/feed"), response, new MockFilterChain());
        assertThat(response.getHeader(RequestIdFilter.HEADER)).isNotBlank();

        MockHttpServletRequest illegal = new MockHttpServletRequest("GET", "/api/agent/feed");
        illegal.addHeader(RequestIdFilter.HEADER, "bad value with spaces");
        MockHttpServletResponse illegalResponse = new MockHttpServletResponse();
        filter.doFilter(illegal, illegalResponse, new MockFilterChain());

        assertThat(illegalResponse.getHeader(RequestIdFilter.HEADER))
                .isNotEqualTo("bad value with spaces")
                .isNotBlank();
    }

    @Test
    @DisplayName("请求结束后清理 MDC：容器复用线程时不能串日志")
    void clearsMdcAfterRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agent/feed");
        request.addHeader(RequestIdFilter.HEADER, "req-clean");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
    }
}
