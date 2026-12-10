package com.simpleshop.common.protocol;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 版本头准入：智能体命名空间的请求必须带 {@code API-Version}，且值必须在支持列表里。
 *
 * <p>为什么缺失也拒绝：协议把它写成「必带」，而这个头由平台侧发送、我们管不到；
 * 放行缺失会让「协议升级后旧客户端继续跑」这件事永远暴露不出来。这里与鉴权同级，
 * 在鉴权之后、业务之前拦一道，不合格直接 400，不进入业务层。
 *
 * <p>为什么排在鉴权之后：没有密钥的请求应当先得到 401。否则匿名请求会因为少一个版本头
 * 变成 400，把「你是谁」和「你发的请求合不合规」两件事混在一起。
 *
 * <p>由 {@code SecurityConfig} 挂到 Security 链上（而不是独立注册）：这样 MockMvc 与真实容器
 * 走的是同一条链，测试不必为过滤器单独搭架子。
 *
 * <p>放在 {@code common.protocol} 而不是 {@code agent} 包：它由 Security 链装配，而 Security 链
 * 归 common；若放在 agent 包，common 就要反向依赖 agent，包依赖门禁会直接报环。
 * 「准入」是基础设施，不是智能体的业务。
 */
@Component
public class ApiVersionFilter extends OncePerRequestFilter {

    public static final String HEADER = "API-Version";
    public static final String SUPPORTED_VERSION = "2026-11-19";
    /** 供后续审计与日志读取实际版本，避免各处重复取头。 */
    public static final String ATTR_VERSION = "agent.apiVersion";

    private static final Set<String> SUPPORTED = Set.of(SUPPORTED_VERSION);
    private static final String[] AGENT_PREFIXES = {"/api/agent", "/carts", "/checkout_sessions"};

    private final ObjectMapper objectMapper;

    public ApiVersionFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !isAgentPath(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String version = request.getHeader(HEADER);
        if (version == null || version.isBlank() || !SUPPORTED.contains(version.trim())) {
            reject(response, version);
            return;
        }
        request.setAttribute(ATTR_VERSION, version.trim());
        chain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response, String version) throws IOException {
        String message = version == null || version.isBlank()
                ? "API-Version header is required"
                : "API-Version is not supported";
        ApiError body = new ApiError(ApiError.INVALID_REQUEST, AgentErrorCodes.INVALID_PARAMS, message, HEADER);
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), body);
    }

    /**
     * 前缀匹配要带边界：否则 {@code /carts-export} 这类未来路径会被误当成 agent 资源。
     */
    public static boolean isAgentPath(String uri) {
        if (uri == null) {
            return false;
        }
        for (String prefix : AGENT_PREFIXES) {
            if (uri.equals(prefix) || uri.startsWith(prefix + "/")) {
                return true;
            }
        }
        return false;
    }
}
