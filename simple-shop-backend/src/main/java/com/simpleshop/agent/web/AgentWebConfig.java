package com.simpleshop.agent.web;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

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
}
