package com.simpleshop.agent.web;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.simpleshop.agent.idempotency.IdempotencyFilter;
import com.simpleshop.agent.idempotency.IdempotencyService;
import com.simpleshop.common.web.RequestIdFilter;

/**
 * 请求 ID 过滤器的注册与顺序。
 *
 * <p>不标 {@code @Component}：Boot 会把容器里所有 Filter bean 自动再注册进 Servlet 容器，
 * 与这里的显式注册打架（{@code BearerAuthenticationFilter} 踩过一次，见 SecurityConfig）。
 *
 * <p>版本头过滤器不在这里——它挂在 Security 链上（因为必须先于业务、后于鉴权），
 * 由 {@code SecurityConfig} 统一安排顺序。
 */
@Configuration
public class AgentWebConfig {

    @Bean
    FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
        FilterRegistrationBean<RequestIdFilter> registration =
                new FilterRegistrationBean<>(new RequestIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setName("requestIdFilter");
        return registration;
    }

    /**
     * 验收排障用，位于 RequestIdFilter 之后、Security 链之前，才能看到最终 400 与响应体。
     * 定位平台「测试连接」的 400 后，连同 AgentFeedDiagnosticFilter 一起删除。
     */
    @Bean
    FilterRegistrationBean<AgentFeedDiagnosticFilter> agentFeedDiagnosticFilter() {
        FilterRegistrationBean<AgentFeedDiagnosticFilter> registration =
                new FilterRegistrationBean<>(new AgentFeedDiagnosticFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registration.setName("agentFeedDiagnosticFilter");
        return registration;
    }

    /**
     * 幂等过滤器排在版本头之后：Security 链（含鉴权与版本校验）默认 order = -100，
     * 这里用 0 就能保证「先 401、再 400、最后才认领幂等键」。
     */
    @Bean
    FilterRegistrationBean<IdempotencyFilter> idempotencyFilter(
            IdempotencyService service, ObjectMapper objectMapper) {
        FilterRegistrationBean<IdempotencyFilter> registration =
                new FilterRegistrationBean<>(new IdempotencyFilter(service, objectMapper));
        registration.setOrder(0);
        registration.setName("idempotencyFilter");
        return registration;
    }
}
