package com.simpleshop.common.web;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 请求追踪 ID：透传调用方的 {@code X-Request-Id}，没有就生成一个，写进 MDC 与响应头。
 *
 * <p>为什么全局而不是只给 agent：一次「下单失败」会同时牵动幂等、库存、订单三处日志，
 * 没有统一标识时只能按时间戳猜；存量接口同样受益，成本只是一次头读写。
 *
 * <p>对外部传入的值做白名单清洗（长度与字符集），避免把它当日志注入的载体直接拼进日志。
 */
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";

    private static final Pattern ALLOWED = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = sanitize(request.getHeader(HEADER));
        if (requestId == null) {
            requestId = UUID.randomUUID().toString();
        }
        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 线程会被容器复用，不清理会把上一个请求的 id 带到下一个请求的日志里。
            MDC.remove(MDC_KEY);
        }
    }

    static String sanitize(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return ALLOWED.matcher(trimmed).matches() ? trimmed : null;
    }
}
