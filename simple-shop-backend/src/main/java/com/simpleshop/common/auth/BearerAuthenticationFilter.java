package com.simpleshop.common.auth;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bearer 鉴权：识别会话令牌与接入密钥，成功则把主体放进 SecurityContext。
 *
 * <p>只负责「这是谁」，不负责「能不能访问」——权限由 {@link com.simpleshop.common.config.SecurityConfig}
 * 的路径规则判定。这样新增接口时只要路径落在正确前缀下就自动受保护，不用再改过滤器。
 *
 * <p>令牌类型按前缀区分（会话 {@code ss_}、密钥 {@code sk_live_}），因此一次请求最多一次查库；
 * 校验失败不在这里直接拒绝，而是留空让授权环节统一输出 401，保证错误格式只有一处。
 */
@Component
public class BearerAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(BearerAuthenticationFilter.class);

    private static final String ROLE_PREFIX = "ROLE_";
    private static final String SCOPE_PREFIX = "SCOPE_";
    private static final String AGENT_ROLE = "AGENT";

    private final SessionStore sessions;
    private final AgentKeyStore agentKeys;

    public BearerAuthenticationFilter(SessionStore sessions, AgentKeyStore agentKeys) {
        this.sessions = sessions;
        this.agentKeys = agentKeys;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String token = BearerToken.extract(request);
        if (token != null) {
            if (token.startsWith(AgentKeyStore.KEY_PREFIX)) {
                agentKeys.resolve(token).ifPresentOrElse(
                        key -> authenticate(request, key),
                        () -> log.warn("agent api called with invalid key: method={} path={}",
                                request.getMethod(), request.getRequestURI()));
            } else {
                sessions.validate(token).ifPresentOrElse(
                        principal -> authenticate(request, principal),
                        () -> log.warn("api called with invalid or expired token: method={} path={}",
                                request.getMethod(), request.getRequestURI()));
            }
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request, AuthSubject subject) {
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(subject, null, authorities(subject));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        // 审计与 CurrentUser 拿不到 SecurityContext 的场景走请求属性
        AuthAttributes.set(request, subject);
    }

    private static List<GrantedAuthority> authorities(AuthSubject subject) {
        List<GrantedAuthority> authorities = new ArrayList<>(2);
        if (subject instanceof AuthPrincipal principal) {
            authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + principal.role().name()));
        } else if (subject instanceof AgentPrincipal agent) {
            authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + AGENT_ROLE));
            for (String scope : agent.scopes()) {
                authorities.add(new SimpleGrantedAuthority(SCOPE_PREFIX + scope));
            }
        }
        return authorities;
    }
}
