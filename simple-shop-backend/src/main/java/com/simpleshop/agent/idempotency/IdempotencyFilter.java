package com.simpleshop.agent.idempotency;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.protocol.ApiError;
import com.simpleshop.common.protocol.ApiVersionFilter;

/**
 * 幂等过滤器：只作用于智能体的 POST。
 *
 * <p>为什么是过滤器而不是拦截器/切面：要在控制器读请求体之前把 body 缓存下来算指纹，
 * 又要在响应写出前截住 body 存快照。拦截器拿到的请求对象已经无法替换，切面只能包方法、
 * 包不住 404 与序列化。ContentCaching 的两个 Wrapper 是标准做法。
 *
 * <p>顺序：鉴权（Security 链）→ 版本头（Security 链内）→ 本过滤器。所以「没身份」先 401、
 * 「没版本头」先 400，都不会走到这里。
 *
 * <p>失败不缓存：只写回 2xx 的快照，其余删记录，允许同 key 重试。
 */
public class IdempotencyFilter extends OncePerRequestFilter {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final Set<String> METHODS = Set.of("POST");

    private final IdempotencyService service;
    private final ObjectMapper objectMapper;

    public IdempotencyFilter(IdempotencyService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !METHODS.contains(request.getMethod())
                || !ApiVersionFilter.isAgentPath(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank()) {
            writeError(response, HttpStatus.BAD_REQUEST,
                    new ApiError(ApiError.INVALID_REQUEST, AgentErrorCodes.INVALID_PARAMS,
                            "Idempotency-Key header is required", HEADER));
            return;
        }
        String normalizedKey = key.trim();
        if (normalizedKey.length() > 255) {
            writeError(response, HttpStatus.BAD_REQUEST,
                    new ApiError(ApiError.INVALID_REQUEST, AgentErrorCodes.INVALID_PARAMS,
                            "Idempotency-Key must be at most 255 characters", HEADER));
            return;
        }

        ContentCachingRequestWrapper requestWrapper =
                new ContentCachingRequestWrapper(request, 64 * 1024);
        String endpoint = request.getMethod() + " " + request.getRequestURI();
        String fingerprint = fingerprint(request, requestWrapper);

        IdempotencyService.Claim claim;
        try {
            claim = service.claim(normalizedKey, endpoint, fingerprint);
        } catch (AgentException rejected) {
            writeError(response, rejected.status(), rejected.toApiError());
            return;
        }

        if (claim.outcome() == IdempotencyService.Outcome.REPLAYED) {
            response.setStatus(claim.responseStatus());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setHeader(REPLAYED_HEADER, "true");
            if (claim.responseBody() != null) {
                response.getWriter().write(claim.responseBody());
            }
            return;
        }

        ContentCachingResponseWrapper responseWrapper = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(requestWrapper, responseWrapper);
            int status = responseWrapper.getStatus();
            if (status >= 200 && status < 300) {
                service.complete(normalizedKey, status,
                        new String(responseWrapper.getContentAsByteArray(), StandardCharsets.UTF_8));
            } else {
                service.release(normalizedKey);
            }
        } catch (RuntimeException | IOException | ServletException failed) {
            service.release(normalizedKey);
            throw failed;
        } finally {
            responseWrapper.copyBodyToResponse();
        }
    }

    private static String fingerprint(
            HttpServletRequest request, ContentCachingRequestWrapper wrapper) throws IOException {
        MessageDigest digest = sha256();
        digest.update((request.getMethod() + "\n").getBytes(StandardCharsets.UTF_8));
        digest.update((request.getRequestURI() + "\n").getBytes(StandardCharsets.UTF_8));
        digest.update(wrapper.getInputStream().readAllBytes());
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the JVM", impossible);
        }
    }

    private void writeError(HttpServletResponse response, HttpStatus status, ApiError body)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
