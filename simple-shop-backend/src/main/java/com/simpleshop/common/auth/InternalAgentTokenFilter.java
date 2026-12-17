package com.simpleshop.common.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.simpleshop.common.config.AppProperties;

/**
 * 商家智能体工具接口的服务间鉴权：只认 {@code X-Agent-Internal-Token}，不是平台接入密钥。
 *
 * <p>为什么不复用 AGENT Bearer：工具接口不该让平台拿到，也不该逼 Node 服务持有可调用
 * Cart/Checkout 的整把平台密钥。token 只在 backend 与 agent 两个容器里存在；为空时一律
 * 不认证（即接口不可用），不能因配置漏填而放行。比较用常量时间实现，避免按字节提前返回。
 */
@Component
public class InternalAgentTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Agent-Internal-Token";
    public static final String ROLE = "INTERNAL_AGENT";

    private final byte[] expectedToken;

    public InternalAgentTokenFilter(AppProperties properties) {
        this.expectedToken = properties.getAgent().getInternalToken().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !AgentPaths.isInternalAgentToolsPath(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(HEADER);
        if (expectedToken.length > 0 && presented != null) {
            byte[] actual = presented.getBytes(StandardCharsets.UTF_8);
            if (MessageDigest.isEqual(expectedToken, actual)) {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "agent-service",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + ROLE))));
                SecurityContextHolder.setContext(context);
            }
        }
        chain.doFilter(request, response);
    }
}
