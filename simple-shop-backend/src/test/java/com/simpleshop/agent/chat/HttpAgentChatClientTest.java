package com.simpleshop.agent.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.common.auth.InternalAgentTokenFilter;
import com.simpleshop.common.config.AppProperties;

/** Spring→Node 的真实 HTTP 契约：snake_case、内部 token、响应解码。 */
class HttpAgentChatClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    @DisplayName("把协议体与 request_id 发给 /internal/chat，并解出 answer/products")
    void sendsInternalRequestAndParsesResponse() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> requestToken = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/chat", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            requestToken.set(exchange.getRequestHeaders().getFirst(InternalAgentTokenFilter.HEADER));
            byte[] response = MAPPER.writeValueAsBytes(
                    new AgentChatResponse("有货，69.90 元。", List.of("SKU-1")));
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            AppProperties properties = new AppProperties();
            properties.getAgent().setChatServiceUrl(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/");
            properties.getAgent().setInternalToken("service-token");
            properties.getAgent().setChatReadTimeout(Duration.ofSeconds(2));
            properties.getAgent().setChatConnectTimeout(Duration.ofSeconds(1));

            AgentChatResponse response = new HttpAgentChatClient(properties).chat(
                    "req-1",
                    new AgentChatRequest(
                            "s-1",
                            "有 500ml 吗？",
                            new AgentChatContext(
                                    "SKU-1",
                                    List.of(new AgentChatHistoryMessage("user", "我在看保温杯")))));

            assertThat(response.answer()).isEqualTo("有货，69.90 元。");
            assertThat(response.products()).containsExactly("SKU-1");
            assertThat(requestToken.get()).isEqualTo("service-token");
            JsonNode sent = MAPPER.readTree(requestBody.get());
            assertThat(sent.path("request_id").asText()).isEqualTo("req-1");
            assertThat(sent.path("session_id").asText()).isEqualTo("s-1");
            assertThat(sent.path("context").path("product_id").asText()).isEqualTo("SKU-1");
            assertThat(sent.path("context").path("history").get(0).path("role").asText())
                    .isEqualTo("user");
        } finally {
            server.stop(0);
        }
    }
}
