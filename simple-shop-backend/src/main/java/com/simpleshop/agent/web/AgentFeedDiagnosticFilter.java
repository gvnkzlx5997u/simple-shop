package com.simpleshop.agent.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.simpleshop.common.auth.AgentPaths;
import com.simpleshop.common.web.RequestIdFilter;

/**
 * 验收排障期的临时诊断：feed 返回 400 时，在控制台打出收到的请求与后端错误体。
 *
 * <p>平台「测试连接」只显示笼统的 400，且 400 可能由版本头过滤器、参数解析或异常翻译任一处
 * 产生；若逐个位置加日志，容易漏掉分支。这里放在最外层按最终响应状态统一捕获，定位后可整类删除。
 *
 * <p>只处理 feed，且只记录 400：查询串与响应体已经足够辨认 page/size 与 API-Version 问题，
 * 不读取请求体，也不输出 Authorization、Cookie 等敏感头的值。日志消费端仍应按不可信文本处理，
 * 所以所有值都做控制字符转义与长度截断。
 */
public class AgentFeedDiagnosticFilter extends OncePerRequestFilter {

    /** 固定前缀，部署后用 grep 只取排障行。 */
    static final String MARKER = "agent feed 400 diagnostic:";

    private static final Logger log = LoggerFactory.getLogger(AgentFeedDiagnosticFilter.class);

    private static final int MAX_QUERY_CHARS = 2_000;
    private static final int MAX_HEADER_VALUE_CHARS = 300;
    private static final int MAX_HEADERS_CHARS = 6_000;
    private static final int MAX_BODY_CHARS = 4_000;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !AgentPaths.FEED.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ContentCachingResponseWrapper cached = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(request, cached);
        } finally {
            try {
                if (cached.getStatus() == HttpServletResponse.SC_BAD_REQUEST) {
                    logRejected(request, cached);
                }
            } finally {
                // 包装器要先复制回原响应，否则 2xx 正常响应也会被留在这里。
                cached.copyBodyToResponse();
            }
        }
    }

    private static void logRejected(
            HttpServletRequest request, ContentCachingResponseWrapper response) {
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        log.warn(
                MARKER + " requestId={} method={} uri={} query={} headers={} "
                        + "requestContentType={} requestContentLength={} responseContentType={} responseBody={}",
                requestId == null ? "<none>" : clean(requestId, 64),
                clean(request.getMethod(), 16),
                clean(request.getRequestURI(), 256),
                query(request.getQueryString()),
                headers(request),
                clean(request.getContentType(), 128),
                request.getContentLengthLong(),
                clean(response.getContentType(), 128),
                body(response));
    }

    private static String query(String query) {
        return query == null ? "<absent>" : '"' + clean(query, MAX_QUERY_CHARS) + '"';
    }

    private static String headers(HttpServletRequest request) {
        Enumeration<String> names = request.getHeaderNames();
        if (names == null) {
            return "{}";
        }
        List<String> sorted = Collections.list(names);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);

        StringBuilder result = new StringBuilder("{");
        for (String name : sorted) {
            if (result.length() >= MAX_HEADERS_CHARS) {
                result.append("...<truncated>");
                break;
            }
            if (result.length() > 1) {
                result.append(", ");
            }
            result.append(clean(name, 80)).append('=');
            if (isSensitive(name)) {
                result.append("<redacted>");
                continue;
            }
            Enumeration<String> values = request.getHeaders(name);
            List<String> cleaned = new ArrayList<>();
            if (values != null) {
                while (values.hasMoreElements()) {
                    cleaned.add('"' + clean(values.nextElement(), MAX_HEADER_VALUE_CHARS) + '"');
                }
            }
            result.append('[').append(String.join(", ", cleaned)).append(']');
        }
        return result.append('}').toString();
    }

    private static boolean isSensitive(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.equals("authorization")
                || lower.equals("proxy-authorization")
                || lower.equals("cookie")
                || lower.equals("set-cookie")
                || lower.contains("token")
                || lower.contains("secret")
                || lower.contains("password")
                || lower.contains("api-key")
                || lower.contains("apikey");
    }

    private static String body(ContentCachingResponseWrapper response) {
        byte[] bytes = response.getContentAsByteArray();
        if (bytes.length == 0) {
            return "<empty>";
        }
        return '"' + clean(new String(bytes, StandardCharsets.UTF_8), MAX_BODY_CHARS) + '"';
    }

    /** 一行日志：转义 CR/LF、制表符与其他控制字符，避免外部输入伪造日志行。 */
    private static String clean(String value, int maxChars) {
        if (value == null) {
            return "<none>";
        }
        int limit = Math.min(value.length(), maxChars);
        StringBuilder result = new StringBuilder(limit + 16);
        for (int index = 0; index < limit; index++) {
            char current = value.charAt(index);
            switch (current) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\r' -> result.append("\\r");
                case '\n' -> result.append("\\n");
                case '\t' -> result.append("\\t");
                default -> {
                    if (Character.isISOControl(current) || current == '\u2028' || current == '\u2029') {
                        result.append(String.format("\\u%04x", (int) current));
                    } else {
                        result.append(current);
                    }
                }
            }
        }
        if (value.length() > maxChars) {
            result.append("...<truncated>");
        }
        return result.toString();
    }
}
