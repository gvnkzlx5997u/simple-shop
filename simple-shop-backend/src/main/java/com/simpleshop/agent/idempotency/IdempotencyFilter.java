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
import org.springframework.web.util.ContentCachingResponseWrapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.simpleshop.agent.api.AgentException;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.protocol.ApiError;
import com.simpleshop.common.auth.AgentPaths;
import com.simpleshop.common.web.CachedBodyRequestWrapper;

/**
 * 幂等过滤器：只作用于智能体的交易类 POST；chat 是只读问答，不要求也不使用幂等缓存。
 *
 * <p>为什么是过滤器而不是拦截器/切面：要在控制器读请求体之前把 body 缓存下来算指纹，
 * 又要在响应写出前截住 body 存快照。拦截器拿到的请求对象已经无法替换，切面只能包方法、
 * 包不住 404 与序列化。请求体用 {@link CachedBodyRequestWrapper} 缓存副本，响应体用
 * {@code ContentCachingResponseWrapper} 回收。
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
                || !AgentPaths.isAgentPath(request.getRequestURI())
                // chat 是只读问答，不属于交易类 POST：平台不带幂等头，也不应回放旧答案。
                || AgentPaths.isChatPath(request.getRequestURI());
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

        // 不用 ContentCachingRequestWrapper：它缓存的是「下游读到的内容」，而指纹必须在
        // 下层业务读之前算，先读一遍就会占掉真实容器里唯一一次读取。这里自己缓存字节，
        // 下游读的是缓存副本。
        byte[] body = request.getInputStream().readAllBytes();
        CachedBodyRequestWrapper requestWrapper = new CachedBodyRequestWrapper(request, body);
        String endpoint = request.getMethod() + " " + request.getRequestURI();
        String fingerprint = fingerprint(request, body);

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
                service.complete(normalizedKey, endpoint, status,
                        new String(responseWrapper.getContentAsByteArray(), StandardCharsets.UTF_8));
            } else {
                service.release(normalizedKey, endpoint);
            }
        } catch (RuntimeException | IOException | ServletException failed) {
            service.release(normalizedKey, endpoint);
            throw failed;
        } finally {
            responseWrapper.copyBodyToResponse();
        }
    }

    private static String fingerprint(HttpServletRequest request, byte[] body) {
        MessageDigest digest = sha256();
        digest.update((request.getMethod() + "\n").getBytes(StandardCharsets.UTF_8));
        digest.update((request.getRequestURI() + "\n").getBytes(StandardCharsets.UTF_8));
        digest.update(body);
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
