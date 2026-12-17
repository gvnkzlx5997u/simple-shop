package com.simpleshop.agent.chat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.simpleshop.common.auth.InternalAgentTokenFilter;
import com.simpleshop.common.config.AppProperties;

/**
 * 商家智能体 Node 服务的 HTTP 客户端：请求只在 Compose 内网，不经过 nginx 或公网。
 *
 * <p>响应原样映射为协议对象；连接超时、读取超时与上游错误统一交给 AgentExceptionAdvice
 * 作为 500 INTERNAL_ERROR 处理。不得把上游错误正文直接回给平台。
 */
@Component
public class HttpAgentChatClient implements AgentChatClient {

    private final RestClient client;
    private final String internalToken;

    public HttpAgentChatClient(AppProperties properties) {
        AppProperties.Agent agent = properties.getAgent();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(agent.getChatConnectTimeout());
        requestFactory.setReadTimeout(agent.getChatReadTimeout());
        this.client = RestClient.builder()
                .baseUrl(trimTrailingSlash(agent.getChatServiceUrl()))
                .requestFactory(requestFactory)
                .build();
        this.internalToken = agent.getInternalToken();
    }

    @Override
    public AgentChatResponse chat(String requestId, AgentChatRequest request) {
        if (internalToken == null || internalToken.isBlank()) {
            throw new IllegalStateException("AGENT_INTERNAL_TOKEN is not configured");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request_id", requestId);
        body.put("session_id", request.sessionId());
        body.put("question", request.question());
        if (request.context() != null) {
            body.put("context", request.context());
        }
        return client.post()
                .uri("/internal/chat")
                .header(InternalAgentTokenFilter.HEADER, internalToken)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(AgentChatResponse.class);
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
