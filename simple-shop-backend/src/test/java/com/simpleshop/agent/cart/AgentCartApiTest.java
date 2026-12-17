package com.simpleshop.agent.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.simpleshop.common.auth.AgentKeyStore;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 智能体 Cart 的协议契约：四个端点、金额估算、过期与取消、幂等与两套购物车隔离。
 *
 * <p>这里不校验库存与上下架：Cart 是估算篮子，库存权威校验留给后续 Checkout。
 */
class AgentCartApiTest extends DataLayerTestBase {

    private static final String RAW_KEY = "sk_live_cart_api_test_0123456789";
    private static final String VERSION = "2026-11-19";
    private static final String EMAIL = "buyer@example.com";

    @Autowired
    private AgentKeyStore agentKeys;

    @Autowired
    private AgentCartCleanupJob cleanupJob;

    @Test
    @DisplayName("无密钥 401、缺版本头 400：按协议错误对象返回")
    void guardsCartEndpoints() throws Exception {
        MvcResult anonymous = mockMvc.perform(get("/api/agent/carts/cart_missing")).andReturn();
        assertError(anonymous, 401, "invalid_request", "UNAUTHORIZED", null);

        authorize();
        MvcResult noVersion = mockMvc.perform(get("/api/agent/carts/cart_missing")
                        .header("Authorization", "Bearer " + RAW_KEY))
                .andReturn();
        assertError(noVersion, 400, "invalid_request", "INVALID_PARAMS", "$.headers.API-Version");
    }

    @Test
    @DisplayName("创建 201：嵌套行项按 SKU 当前价转分，合计与 24h 过期时间正确")
    void createsCart() throws Exception {
        authorize();
        SkuFixture first = addSku("12.34", 5);
        SkuFixture second = addSku("99.99", 3);

        MvcResult result = mockMvc.perform(createRequest(
                        cartBody(List.of(line(first.skuId(), 2), line(second.skuId(), 1)), EMAIL),
                        newKey()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode cart = body(result);
        String cartId = cart.path("id").asText();
        assertThat(cartId).startsWith("cart_");
        assertThat(cart.path("currency").asText()).isEqualTo("CNY");
        assertThat(cart.path("buyer").path("email").asText()).isEqualTo(EMAIL);
        assertThat(cart.path("expires_at").asText()).endsWith("Z");
        assertThat(cart.path("continue_url").asText()).endsWith("/cart/" + cartId);
        assertThat(cart.path("line_items")).hasSize(2);

        JsonNode firstLine = lineOf(cart, first.skuId());
        assertThat(firstLine.path("id").asText()).startsWith("li_");
        assertThat(firstLine.path("item").path("name").asText()).isEqualTo(first.name());
        assertThat(firstLine.path("item").path("unit_amount").asInt()).isEqualTo(1234);
        assertThat(firstLine.path("quantity").asInt()).isEqualTo(2);
        assertThat(firstLine.path("totals").get(0).path("type").asText()).isEqualTo("subtotal");
        assertThat(firstLine.path("totals").get(0).path("amount").asLong()).isEqualTo(2468L);
        assertThat(firstLine.path("item").has("stock")).isFalse();

        assertThat(cart.path("totals").get(0).path("type").asText()).isEqualTo("subtotal");
        assertThat(cart.path("totals").get(0).path("amount").asLong()).isEqualTo(12467L);
        assertThat(cart.path("totals").get(1).path("type").asText()).isEqualTo("total");
        assertThat(cart.path("totals").get(1).path("amount").asLong()).isEqualTo(12467L);

        assertThat(count("select count(*) from simpleshop_agent_cart")).isEqualTo(1);
        assertThat(count("select count(*) from simpleshop_agent_cart_item")).isEqualTo(2);
        assertThat(count("select count(*) from simpleshop_cart_item")).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "select timestampdiff(second, create_at, expires_at) from simpleshop_agent_cart where id = ?",
                Long.class, cartId)).isEqualTo(86400L);
        assertThat(stockItems.findById(first.skuId()).orElseThrow().getAvailable()).isEqualTo(5);
    }

    @Test
    @DisplayName("line_items 省略可建空车：不报错，合计为 0，未传 buyer 不回显")
    void createsEmptyCart() throws Exception {
        authorize();

        MvcResult result = mockMvc.perform(createRequest(Map.of(), newKey())).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode cart = body(result);
        assertThat(cart.path("line_items")).isEmpty();
        assertThat(cart.path("totals")).hasSize(2);
        assertThat(cart.path("totals").get(0).path("amount").asLong()).isZero();
        assertThat(cart.path("totals").get(1).path("amount").asLong()).isZero();
        assertThat(cart.has("buyer")).isFalse();
    }

    @Test
    @DisplayName("GET 返回与创建响应一致的当前状态")
    void getsCurrentCart() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);
        JsonNode created = createOk(cartBody(List.of(line(sku.skuId(), 2)), EMAIL));

        MvcResult result = mockMvc.perform(getRequest(created.path("id").asText())).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result)).isEqualTo(created);
    }

    @Test
    @DisplayName("PUT 全量替换：保留车 id、buyer 与过期时间，复用同一 SKU 的 li id 并清除旧行")
    void replacesLineItems() throws Exception {
        authorize();
        SkuFixture first = addSku("12.34", 5);
        SkuFixture second = addSku("99.99", 3);
        JsonNode created = createOk(cartBody(List.of(line(first.skuId(), 1)), EMAIL));
        String cartId = created.path("id").asText();
        String firstLineId = lineOf(created, first.skuId()).path("id").asText();

        JsonNode replaced = putOk(cartId, Map.of("line_items", List.of(
                line(first.skuId(), 3), line(second.skuId(), 1))));

        assertThat(replaced.path("id").asText()).isEqualTo(cartId);
        assertThat(replaced.path("buyer").path("email").asText()).isEqualTo(EMAIL);
        assertThat(replaced.path("expires_at").asText())
                .isEqualTo(created.path("expires_at").asText());
        assertThat(lineOf(replaced, first.skuId()).path("id").asText()).isEqualTo(firstLineId);
        assertThat(lineOf(replaced, first.skuId()).path("quantity").asInt()).isEqualTo(3);
        String secondLineId = lineOf(replaced, second.skuId()).path("id").asText();

        JsonNode narrowed = putOk(cartId, Map.of("line_items", List.of(line(second.skuId(), 2))));

        assertThat(narrowed.path("line_items")).hasSize(1);
        assertThat(lineOf(narrowed, second.skuId()).path("id").asText()).isEqualTo(secondLineId);
        assertThat(narrowed.path("expires_at").asText())
                .isEqualTo(created.path("expires_at").asText());

        JsonNode cleared = putOk(cartId, Map.of("line_items", List.of()));

        assertThat(cleared.path("line_items")).isEmpty();
        assertThat(cleared.path("totals").get(0).path("amount").asLong()).isZero();
        assertThat(count("select count(*) from simpleshop_agent_cart_item where fk_cart_id = ?", cartId))
                .isZero();
    }

    @Test
    @DisplayName("取消返回取消前状态；之后访问全是 404，同 key 重试仍回放原 200")
    void cancelsCart() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);
        JsonNode created = createOk(cartBody(List.of(line(sku.skuId(), 1)), EMAIL));
        String cartId = created.path("id").asText();
        JsonNode beforeCancel = body(mockMvc.perform(getRequest(cartId)).andReturn());
        String cancelKey = newKey();

        MvcResult cancel = mockMvc.perform(cancelRequest(cartId, cancelKey)).andReturn();

        assertThat(cancel.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(cancel)).isEqualTo(beforeCancel);
        assertThat(jdbcTemplate.queryForObject(
                "select status from simpleshop_agent_cart where id = ?", String.class, cartId))
                .isEqualTo("CANCELED");

        assertError(getRequest(cartId), 404, "invalid_request", "CART_NOT_FOUND", null);
        assertError(putRequest(cartId, Map.of("line_items", List.of(line(sku.skuId(), 1)))),
                404, "invalid_request", "CART_NOT_FOUND", null);
        assertError(cancelRequest(cartId, newKey()),
                404, "invalid_request", "CART_NOT_FOUND", null);

        MvcResult replay = mockMvc.perform(cancelRequest(cartId, cancelKey)).andReturn();
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(body(replay)).isEqualTo(beforeCancel);
    }

    @Test
    @DisplayName("不存在的购物车：GET / PUT / cancel 都是 404 CART_NOT_FOUND")
    void missingCartIs404() throws Exception {
        authorize();

        assertError(getRequest("cart_missing"), 404, "invalid_request", "CART_NOT_FOUND", null);
        assertError(putRequest("cart_missing", Map.of("line_items", List.of())),
                404, "invalid_request", "CART_NOT_FOUND", null);
        assertError(cancelRequest("cart_missing", newKey()),
                404, "invalid_request", "CART_NOT_FOUND", null);
    }

    @Test
    @DisplayName("过期即 404；清理只删过期车与明细，不动有效车")
    void expiresAndCleanup() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);
        String expiredId = createOk(cartBody(List.of(line(sku.skuId(), 1)), EMAIL))
                .path("id").asText();
        JsonNode active = createOk(cartBody(List.of(line(sku.skuId(), 2)), EMAIL));
        String activeId = active.path("id").asText();

        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1);
        jdbcTemplate.update("""
                        update simpleshop_agent_cart
                           set create_at = ?, update_at = ?, expires_at = ?
                         where id = ?
                        """, past.minusHours(24), past.minusHours(24), past, expiredId);
        flushAndClear();

        assertError(getRequest(expiredId), 404, "invalid_request", "CART_NOT_FOUND", null);
        assertError(putRequest(expiredId, Map.of("line_items", List.of())),
                404, "invalid_request", "CART_NOT_FOUND", null);
        assertError(cancelRequest(expiredId, newKey()),
                404, "invalid_request", "CART_NOT_FOUND", null);

        cleanupJob.sweep();
        flushAndClear();

        assertThat(count("select count(*) from simpleshop_agent_cart where id = ?", expiredId)).isZero();
        assertThat(count("select count(*) from simpleshop_agent_cart_item where fk_cart_id = ?", expiredId))
                .isZero();
        assertThat(count("select count(*) from simpleshop_agent_cart where id = ?", activeId)).isEqualTo(1);
        assertThat(body(mockMvc.perform(getRequest(activeId)).andReturn()).path("id").asText())
                .isEqualTo(activeId);
    }

    @Test
    @DisplayName("引用不存在的 SKU：404 PRODUCT_NOT_FOUND，param 指向该行；失败的 PUT 不改变原车")
    void rejectsUnknownSku() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);

        MvcResult created = mockMvc.perform(createRequest(cartBody(
                        List.of(line(sku.skuId(), 1), line("SKU-NOT-EXIST", 1)), EMAIL), newKey()))
                .andReturn();
        assertError(created, 404, "invalid_request", "PRODUCT_NOT_FOUND", "$.line_items[1].id");
        assertThat(count("select count(*) from simpleshop_agent_cart")).isZero();

        JsonNode cart = createOk(cartBody(List.of(line(sku.skuId(), 1)), EMAIL));
        String cartId = cart.path("id").asText();

        MvcResult badUpdate = mockMvc.perform(putRequest(cartId, Map.of(
                        "line_items", List.of(line("SKU-NOT-EXIST", 1)))))
                .andReturn();
        assertError(badUpdate, 404, "invalid_request", "PRODUCT_NOT_FOUND", "$.line_items[0].id");
        assertThat(body(mockMvc.perform(getRequest(cartId)).andReturn())).isEqualTo(cart);
    }

    @Test
    @DisplayName("行校验：空 id、缺数量、数量 ≤0、重复 SKU、超长 id、缺 line_items 都是 400")
    void rejectsInvalidLines() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);
        Map<String, Object> missingQuantity = new HashMap<>();
        missingQuantity.put("id", sku.skuId());

        assertBadCreate(Map.of("line_items", List.of(Map.of("id", " ", "quantity", 1))),
                "$.line_items[0].id");
        assertBadCreate(Map.of("line_items", List.of(missingQuantity)), "$.line_items[0].quantity");
        assertBadCreate(Map.of("line_items", List.of(Map.of("id", sku.skuId(), "quantity", 0))),
                "$.line_items[0].quantity");
        assertBadCreate(Map.of("line_items", List.of(
                        line(sku.skuId(), 1), line(sku.skuId(), 2))),
                "$.line_items[1].id");
        assertBadCreate(Map.of("line_items", List.of(
                        Map.of("id", "x".repeat(51), "quantity", 1))),
                "$.line_items[0].id");

        String cartId = createOk(cartBody(List.of(line(sku.skuId(), 1)), EMAIL)).path("id").asText();
        assertError(putRequest(cartId, Map.of()), 400, "invalid_request", "INVALID_PARAMS",
                "$.line_items");
    }

    @Test
    @DisplayName("buyer.email 超过 254 字符：400 且 param 指向字段")
    void rejectsBadBuyerEmail() throws Exception {
        authorize();

        assertError(createRequest(Map.of("buyer", Map.of("email", "a".repeat(255))), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "$.buyer.email");
    }

    @Test
    @DisplayName("buyer 四字段统一：id/name/email/phone 全部收下、落库并在响应回显")
    void acceptsUnifiedBuyerFields() throws Exception {
        authorize();

        MvcResult result = mockMvc.perform(createRequest(Map.of(
                        "line_items", List.of(),
                        "buyer", Map.of(
                                "id", "buyer-01",
                                "name", "顾客",
                                "email", EMAIL,
                                "phone", "13800000001")),
                        newKey()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode buyer = body(result).path("buyer");
        assertThat(buyer.path("id").asText()).isEqualTo("buyer-01");
        assertThat(buyer.path("name").asText()).isEqualTo("顾客");
        assertThat(buyer.path("email").asText()).isEqualTo(EMAIL);
        assertThat(buyer.path("phone").asText()).isEqualTo("13800000001");
        assertThat(jdbcTemplate.queryForObject("""
                select concat(ifnull(buyer_id, 'NULL'), '|', ifnull(buyer_name, 'NULL'), '|',
                              ifnull(buyer_email, 'NULL'), '|', ifnull(buyer_phone, 'NULL'))
                  from simpleshop_agent_cart
                """, String.class)).isEqualTo("buyer-01|顾客|buyer@example.com|13800000001");

        assertError(createRequest(Map.of("line_items", List.of(),
                        "buyer", Map.of("phone", "abc")), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "$.buyer.phone");
    }

    @Test
    @DisplayName("请求体出现协议外字段：400 INVALID_PARAMS")
    void rejectsUnknownField() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);
        Map<String, Object> request = cartBody(List.of(line(sku.skuId(), 1)), EMAIL);
        request.put("currency", "CNY");

        assertError(createRequest(request, newKey()),
                400, "invalid_request", "INVALID_PARAMS", "body");
    }

    @Test
    @DisplayName("缺 Idempotency-Key 的 POST：400，param 指向该头")
    void requiresIdempotencyKey() throws Exception {
        authorize();

        assertError(createRequest(Map.of(), null),
                400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key");
        assertError(cancelRequest("cart_missing", null),
                400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key");
    }

    @Test
    @DisplayName("同 key 重试创建回放 201 与原响应且只留一辆车；同 key 不同体重 409")
    void idempotentCreate() throws Exception {
        authorize();
        SkuFixture sku = addSku("12.34", 5);
        Object request = cartBody(List.of(line(sku.skuId(), 1)), EMAIL);
        String key = newKey();

        MvcResult first = mockMvc.perform(createRequest(request, key)).andReturn();
        MvcResult second = mockMvc.perform(createRequest(request, key)).andReturn();

        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(body(second)).isEqualTo(body(first));
        assertThat(count("select count(*) from simpleshop_agent_cart")).isEqualTo(1);

        MvcResult conflict = mockMvc.perform(createRequest(
                        cartBody(List.of(line(sku.skuId(), 2)), EMAIL), key))
                .andReturn();
        assertError(conflict, 409, "request_not_idempotent", "INVALID_PARAMS", "Idempotency-Key");
    }

    @Test
    @DisplayName("缺货与已下架 SKU 照常写入；Cart 不校验库存、不扣库存、不加 stock 字段")
    void allowsUnavailableSku() throws Exception {
        authorize();
        SkuFixture onSale = addSku("12.34", 5);
        GoodsSpu offShelfSpu = createGoods(createCategory());
        offShelf(offShelfSpu, OffShelfReason.MANUAL);
        GoodsSpu soldOutSpu = createGoods(createCategory());
        setStock(soldOutSpu, 0);
        flushAndClear();

        MvcResult result = mockMvc.perform(createRequest(cartBody(List.of(
                        line(onSale.skuId(), 99),
                        line(offShelfSpu.getId(), 1),
                        line(soldOutSpu.getId(), 1)), EMAIL), newKey()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode cart = body(result);
        assertThat(cart.path("line_items")).hasSize(3);
        assertThat(lineOf(cart, offShelfSpu.getId()).path("quantity").asInt()).isEqualTo(1);
        assertThat(lineOf(cart, soldOutSpu.getId()).path("quantity").asInt()).isEqualTo(1);
        assertThat(lineOf(cart, onSale.skuId()).path("quantity").asInt()).isEqualTo(99);

        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"stock\"");
        assertThat(stockItems.findById(onSale.skuId()).orElseThrow().getAvailable()).isEqualTo(5);
        assertThat(stockItems.findById(offShelfSpu.getId()).orElseThrow().getAvailable()).isEqualTo(3);
        assertThat(stockItems.findById(soldOutSpu.getId()).orElseThrow().getAvailable()).isZero();
        assertThat(body(mockMvc.perform(getRequest(cart.path("id").asText())).andReturn())
                .path("line_items")).hasSize(3);
    }

    private void authorize() {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");
    }

    private String newKey() {
        return unique("key-");
    }

    private SkuFixture addSku(String price, int stock) {
        String name = unique("商品-");
        GoodsSpu spu = goodsSpus.saveAndFlush(GoodsSpu.publish(name, createCategory()));
        spu.applyContent("描述", List.of(), name);
        goodsSpus.saveAndFlush(spu);
        GoodsSku sku = insertSku(spu.getId(), unique("SKU-"), new BigDecimal(price), stock);
        return new SkuFixture(sku.getId(), name);
    }

    private static Map<String, Object> line(String skuId, int quantity) {
        return Map.of("id", skuId, "quantity", quantity);
    }

    private static Map<String, Object> cartBody(
            List<Map<String, Object>> lineItems, String email) {
        Map<String, Object> body = new HashMap<>();
        body.put("line_items", lineItems);
        body.put("buyer", Map.of("email", email));
        return body;
    }

    private MockHttpServletRequestBuilder createRequest(Object body, String idempotencyKey)
            throws Exception {
        return withIdempotency(authorized(post("/api/agent/carts")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))), idempotencyKey);
    }

    private MockHttpServletRequestBuilder putRequest(String cartId, Object body) throws Exception {
        return authorized(put("/api/agent/carts/{id}", cartId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private MockHttpServletRequestBuilder getRequest(String cartId) {
        return authorized(get("/api/agent/carts/{id}", cartId));
    }

    private MockHttpServletRequestBuilder cancelRequest(String cartId, String idempotencyKey) {
        return withIdempotency(
                authorized(post("/api/agent/carts/{id}/cancel", cartId)), idempotencyKey);
    }

    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + RAW_KEY).header("API-Version", VERSION);
    }

    private static MockHttpServletRequestBuilder withIdempotency(
            MockHttpServletRequestBuilder request, String idempotencyKey) {
        return idempotencyKey == null ? request : request.header("Idempotency-Key", idempotencyKey);
    }

    private JsonNode createOk(Object body) throws Exception {
        MvcResult result = mockMvc.perform(createRequest(body, newKey())).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    private JsonNode putOk(String cartId, Object body) throws Exception {
        MvcResult result = mockMvc.perform(putRequest(cartId, body)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return body(result);
    }

    private JsonNode body(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private void assertError(
            MvcResult result, int httpStatus, String type, String code, String param)
            throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(httpStatus);
        JsonNode body = body(result);
        assertThat(body.path("type").asText()).isEqualTo(type);
        assertThat(body.path("code").asText()).isEqualTo(code);
        assertThat(body.has("data")).isFalse();
        if (param != null) {
            assertThat(body.path("param").asText()).isEqualTo(param);
        }
    }

    private void assertError(
            MockHttpServletRequestBuilder request, int httpStatus, String type, String code,
            String param) throws Exception {
        assertError(mockMvc.perform(request).andReturn(), httpStatus, type, code, param);
    }

    private void assertBadCreate(Object body, String param) throws Exception {
        // 行校验失败要先过幂等过滤器，所以必须带一个 key；失败不缓存，可继续复用。
        assertError(mockMvc.perform(createRequest(body, newKey())).andReturn(),
                400, "invalid_request", "INVALID_PARAMS", param);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static JsonNode lineOf(JsonNode cart, String skuId) {
        for (JsonNode line : cart.path("line_items")) {
            if (skuId.equals(line.path("item").path("id").asText())) {
                return line;
            }
        }
        throw new AssertionError("line not in cart: " + skuId);
    }

    private record SkuFixture(String skuId, String name) {
    }
}
