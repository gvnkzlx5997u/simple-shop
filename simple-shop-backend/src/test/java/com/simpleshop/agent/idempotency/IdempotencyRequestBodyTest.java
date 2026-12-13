package com.simpleshop.agent.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.simpleshop.common.auth.AgentKeyStore;
import com.simpleshop.testing.TestDatabase;

/**
 * 真实容器下的请求体可读性：幂等过滤器算完指纹后，下游控制器仍必须拿到完整 body。
 *
 * <p><b>为什么必须起真实 Tomcat</b>：MockMvc 的请求体是内存字节数组，消费一次还能再读；
 * 真实容器里 {@code ServletInputStream} 只能消费一次。只跑 MockMvc 会让「过滤器把请求体读空」
 * 这类问题一直绿着，等到联调才炸。
 *
 * <p>探针端点只存在于测试上下文，不入契约、不影响生产路由。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(IdempotencyRequestBodyTest.BodyProbe.class)
class IdempotencyRequestBodyTest {

    private static final String RAW_KEY = "sk_live_request_body_probe_0123456789";
    private static final String KEY_NAME = "request-body-probe";
    private static final String API_VERSION = "2026-11-19";
    private static final String BODY = "{\"a\":1}";

    private static final String AGENT_PROBE = "/api/agent/__bodyprobe";
    private static final String PUBLIC_PROBE = "/api/public/__bodyprobe";

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private AgentKeyStore agentKeys;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private String idempotencyKey;

    @BeforeEach
    void registerAgentKey() {
        agentKeys.ensureBootstrapKey(RAW_KEY, KEY_NAME);
        idempotencyKey = "probe-" + UUID.randomUUID();
    }

    @AfterEach
    void removeFixtures() {
        jdbcTemplate.update("delete from simpleshop_idempotency_record where idempotency_key = ?",
                idempotencyKey);
        jdbcTemplate.update("delete from simpleshop_agent_api_key where name = ?", KEY_NAME);
    }

    @Test
    @DisplayName("智能体 POST：下游控制器读到完整请求体")
    void agentPostKeepsRequestBody() throws Exception {
        JsonNode data = post(AGENT_PROBE, Map.of(
                "Authorization", "Bearer " + RAW_KEY,
                "API-Version", API_VERSION,
                "Idempotency-Key", idempotencyKey));

        assertThat(data.path("body").asText()).isEqualTo(BODY);
        assertThat(data.path("length").asInt()).isEqualTo(BODY.length());
    }

    @Test
    @DisplayName("非智能体 POST 不受幂等过滤器影响（对照）")
    void publicPostKeepsRequestBody() throws Exception {
        JsonNode data = post(PUBLIC_PROBE, Map.of());

        assertThat(data.path("body").asText()).isEqualTo(BODY);
        assertThat(data.path("length").asInt()).isEqualTo(BODY.length());
    }

    private JsonNode post(String path, Map<String, String> headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(BODY));
        headers.forEach(request::header);
        HttpResponse<String> response = http.send(
                request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode())
                .as("status=%s body=%s", response.statusCode(), response.body())
                .isEqualTo(200);
        return objectMapper.readTree(response.body());
    }

    /** 探针：把控制器实际读到的请求体原样回给测试，用来观察过滤器之后流是否还有内容。 */
    @RestController
    static class BodyProbe {

        @PostMapping({AGENT_PROBE, PUBLIC_PROBE})
        Map<String, Object> echo(@RequestBody(required = false) String body) {
            String value = body == null ? "" : body;
            return Map.of("body", value, "length", value.length());
        }
    }
}