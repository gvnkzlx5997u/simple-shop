package com.simpleshop.common.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import com.simpleshop.common.api.ApiResponse;
import com.simpleshop.common.api.ErrorCode;

/**
 * 鉴权失败时的响应输出。
 *
 * <p>两种路径两种格式：存量接口必须保持 {@code {code, message, data}} 与 {@code 10002}
 * （前端靠它清令牌、跳登录），智能体接口按接入协议输出 {@code {type, code, message, param}}。
 * 判定只看路径，不看 {@code Accept}——后者不可靠，客户端随手就能改。
 *
 * <p>角色不匹配也按 401 + {@code 10002} 输出，而不是 403：本系统从来不用 403 表达
 * 「令牌用错了端」，买家令牌打卖家接口在存量契约里就是会话无效。改成 403 会直接
 * 打破前端与 E2E 的判断。
 */
@Component
public class AuthErrorWriter implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final String AGENT_TYPE = "invalid_request";
    private static final String AGENT_CODE = "UNAUTHORIZED";
    private static final String AGENT_MESSAGE = "missing or invalid access token";

    private final ObjectMapper objectMapper;

    public AuthErrorWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        write(request, response);
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException exception) throws IOException {
        write(request, response);
    }

    private void write(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (AgentPaths.isAgentPath(request.getRequestURI())) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("type", AGENT_TYPE);
            body.put("code", AGENT_CODE);
            body.put("message", AGENT_MESSAGE);
            body.put("param", null);
            objectMapper.writeValue(response.getWriter(), body);
        } else {
            objectMapper.writeValue(
                    response.getWriter(), ApiResponse.error(ErrorCode.SESSION_INVALID));
        }
        response.flushBuffer();
    }
}
