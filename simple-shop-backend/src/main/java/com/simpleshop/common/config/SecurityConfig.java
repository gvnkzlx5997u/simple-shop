package com.simpleshop.common.config;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.CacheControlHeadersWriter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;

import com.simpleshop.common.auth.AuthErrorWriter;
import com.simpleshop.common.auth.BearerAuthenticationFilter;
import com.simpleshop.common.auth.AgentPaths;
import com.simpleshop.common.auth.InternalAgentTokenFilter;
import com.simpleshop.common.protocol.ApiVersionFilter;

/**
 * 接口鉴权入口：默认拒绝 + 显式白名单。
 *
 * <p>改造前是「黑名单」：拦截器只挂在买卖两段前缀上，新增路径默认公开。阶段五要新增
 * 根路径的智能体接口，那种写法迟早漏一次，所以翻过来——没登记的路径一律要身份。
 *
 * <p>三条关闭项是必须的：默认的 formLogin 会把 401 变成 302 跳登录页，httpBasic 会弹认证框，
 * CSRF 会拦掉所有 POST。任何一个漏关，存量接口与 E2E 都会成片挂。
 *
 * <p>角色用路径规则表达（卖家段要 SELLER、买家段要 BUYER、智能体段要 AGENT），
 * 过滤器只负责「这是谁」。这样加接口时只要路径落在正确前缀下就自动受保护。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /**
     * 这个过滤器只应出现在 Security 链里。Boot 会把容器内所有 {@code Filter} bean
     * 自动再注册到 Servlet 容器一次，那会导致同一请求查两次库、且执行顺序脱离 Security 链，
     * 所以显式关掉自动注册。
     */
    @Bean
    FilterRegistrationBean<BearerAuthenticationFilter> bearerFilterRegistration(
            BearerAuthenticationFilter filter) {
        FilterRegistrationBean<BearerAuthenticationFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * 版本头过滤器同理：只挂在 Security 链上，关掉容器自动注册。
     */
    @Bean
    FilterRegistrationBean<ApiVersionFilter> apiVersionFilterRegistration(ApiVersionFilter filter) {
        FilterRegistrationBean<ApiVersionFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /** 服务间 token 过滤器只应出现在 Security 链里，不能被容器再注册一次。 */
    @Bean
    FilterRegistrationBean<InternalAgentTokenFilter> internalAgentTokenFilterRegistration(
            InternalAgentTokenFilter filter) {
        FilterRegistrationBean<InternalAgentTokenFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityFilterChain apiSecurity(
            HttpSecurity http,
            BearerAuthenticationFilter bearerFilter,
            ApiVersionFilter apiVersionFilter,
            InternalAgentTokenFilter internalAgentTokenFilter,
            AuthErrorWriter errorWriter) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        // 默认会给所有响应加 no-store。接口响应该如此，但 /media 是公开的商品图，
                        // 打上 no-store 会让浏览器每次导航都重下图片，所以按路径分开写。
                        .cacheControl(cacheControl -> cacheControl.disable())
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                                request -> !request.getRequestURI().startsWith("/media/"),
                                new CacheControlHeadersWriter())))
                .authorizeHttpRequests(auth -> auth
                        // 错误页与异步派发不参与鉴权，否则真实错误会被 401 盖掉
                        .dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC).permitAll()
                        // 公开读接口、媒体文件、发现文档
                        .requestMatchers("/api/public/**", "/media/**", "/error", "/.well-known/**").permitAll()
                        // 接口文档（nginx 未对外代理，只在容器内排障用）
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // 登录与注册：无身份时也必须可用
                        .requestMatchers("/api/buyer/auth/register", "/api/buyer/auth/session",
                                "/api/buyer/auth/session/phone-code",
                                "/api/buyer/auth/phone-code", "/api/buyer/auth/password/reset",
                                "/api/seller/auth/session").permitAll()
                        // 支付渠道的服务器回调：支付宝不会带我们的令牌，鉴权由它自己的 RSA2 验签承担。
                        // 这条漏了，真实支付的成功通知会被 401 挡掉，订单永远停在待支付。
                        .requestMatchers("/api/payments/alipay/notify").permitAll()
                        .requestMatchers("/api/seller/**").hasRole("SELLER")
                        .requestMatchers("/api/buyer/**").hasRole("BUYER")
                        .requestMatchers("/api/agent/**").hasRole("AGENT")
                        .requestMatchers(AgentPaths.INTERNAL_AGENT_TOOLS + "/**").hasRole("INTERNAL_AGENT")
                        .anyRequest().authenticated())
                .addFilterBefore(bearerFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(internalAgentTokenFilter, UsernamePasswordAuthenticationFilter.class)
                // 顺序有意：授权在前（无身份/无权限先 401/403），版本校验在授权之后、业务之前。
                // 若挂在 Bearer 之后就校验，匿名请求会因缺版本头得到 400，把「你是谁」和
                // 「请求合不合规」混在一起。
                .addFilterAfter(apiVersionFilter, AuthorizationFilter.class)
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(errorWriter)
                        .accessDeniedHandler(errorWriter));
        return http.build();
    }
}
