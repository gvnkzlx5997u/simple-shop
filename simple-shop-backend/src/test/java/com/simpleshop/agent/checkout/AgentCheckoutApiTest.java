package com.simpleshop.agent.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.address.entity.Address;
import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.auth.AgentKeyStore;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.order.dto.ShipLogisticsRequest;
import com.simpleshop.order.service.OrderTimeoutService;
import com.simpleshop.order.service.SellerOrderService;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 智能体结算会话的协议契约：五个端点、三态流转、库存校验扣减、幂等与冲突。
 *
 * <p>用固定的公网前缀启动上下文，顺带覆盖 links 与 permalink_url 的绝对化。
 */
@TestPropertySource(properties = "simple-shop.public-base-url=http://cdn.test")
class AgentCheckoutApiTest extends DataLayerTestBase {

    private static final String RAW_KEY = "sk_live_checkout_api_test_0123456789";
    private static final String VERSION = "2026-11-19";
    private static final String BASE_URL = "http://cdn.test";
    /** application-test.yml 的固定验证码；正常环境走随机并打印终端日志。 */
    private static final String PHONE_CODE = "246810";

    @Autowired
    private AgentKeyStore agentKeys;

    @Autowired
    private OrderTimeoutService timeouts;

    @Autowired
    private SellerOrderService sellerOrders;

    @Test
    @DisplayName("无密钥 401、缺版本头 400、各 POST 缺幂等键 400：都按协议错误对象返回")
    void guardsEndpoints() throws Exception {
        MvcResult anonymous = mockMvc.perform(
                get("/api/agent/checkout_sessions/cs_missing")).andReturn();
        assertError(anonymous, 401, "invalid_request", "UNAUTHORIZED", null);

        authorize();
        MvcResult noVersion = mockMvc.perform(get("/api/agent/checkout_sessions/cs_missing")
                        .header("Authorization", "Bearer " + RAW_KEY))
                .andReturn();
        assertError(noVersion, 400, "invalid_request", "INVALID_PARAMS", "$.headers.API-Version");

        assertError(authorized(post("/api/agent/checkout_sessions")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key");
        assertError(authorized(post("/api/agent/checkout_sessions/{id}", "cs_missing")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")),
                400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key");
        assertError(authorized(post("/api/agent/checkout_sessions/{id}/complete", "cs_missing")),
                400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key");
        assertError(authorized(post("/api/agent/checkout_sessions/{id}/cancel", "cs_missing")),
                400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key");
    }

    @Test
    @DisplayName("创建 201：扁平行项按分计价、快照入库、合计与 links 正确，不扣库存不回显 buyer")
    void createsSession() throws Exception {
        authorize();
        SkuFixture black = addSku("商品-", "黑色 500ml", "12.34", 5);
        SkuFixture white = addSku("商品-", "白色 500ml", "99.99", 3);

        MvcResult result = mockMvc.perform(createRequest(
                        createBody(List.of(line(black.skuId(), 2), line(white.skuId(), 1)),
                                buyer("buyer-01", "顾客", "buyer@example.com", "13800000001")),
                        newKey()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode session = body(result);
        String sessionId = session.path("id").asText();
        assertThat(sessionId).matches("cs_\\d{8}_[0-9a-f-]{36}");
        assertThat(sessionId.length()).isLessThanOrEqualTo(50);
        assertThat(session.path("status").asText()).isEqualTo("in_progress");
        assertThat(session.path("currency").asText()).isEqualTo("CNY");
        assertThat(session.has("order")).isFalse();
        assertThat(session.has("buyer")).isFalse();
        assertThat(session.path("messages").isArray()).isTrue();
        assertThat(session.path("messages")).isEmpty();

        assertThat(session.path("totals")).hasSize(1);
        assertThat(session.path("totals").get(0).path("label").asText()).isEqualTo("subtotal");
        assertThat(session.path("totals").get(0).path("amount").asLong()).isEqualTo(12467L);

        assertThat(session.path("links")).hasSize(2);
        assertThat(session.path("links").get(0).path("rel").asText()).isEqualTo("self");
        assertThat(session.path("links").get(0).path("href").asText())
                .isEqualTo(BASE_URL + "/api/agent/checkout_sessions/" + sessionId);
        assertThat(session.path("links").get(1).path("rel").asText()).isEqualTo("complete");
        assertThat(session.path("links").get(1).path("href").asText())
                .isEqualTo(BASE_URL + "/api/agent/checkout_sessions/" + sessionId + "/complete");

        assertThat(session.path("line_items")).hasSize(2);
        JsonNode firstLine = lineOf(session, black.skuId());
        assertThat(firstLine.size()).isEqualTo(5);
        assertThat(firstLine.path("id").asText()).isEqualTo(black.skuId());
        assertThat(firstLine.path("name").asText()).isEqualTo(black.name());
        assertThat(firstLine.path("quantity").asInt()).isEqualTo(2);
        assertThat(firstLine.path("unit_price").asInt()).isEqualTo(1234);
        assertThat(firstLine.path("line_total").asLong()).isEqualTo(2468L);
        assertThat(firstLine.has("item")).isFalse();
        assertThat(firstLine.has("totals")).isFalse();
        assertThat(lineOf(session, white.skuId()).path("unit_price").asInt()).isEqualTo(9999);

        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", sessionId))
                .isEqualTo("IN_PROGRESS");
        assertThat(queryString("""
                select concat(currency, '|', agent_buyer_ref, '|', agent_buyer_name, '|',
                              agent_buyer_email, '|', agent_buyer_phone, '|', completed_at is null)
                  from simpleshop_checkout_session where id = ?
                """, sessionId)).isEqualTo("CNY|buyer-01|顾客|buyer@example.com|13800000001|1");
        assertThat(count("select count(*) from simpleshop_checkout_session_item where fk_session_id = ?",
                sessionId)).isEqualTo(2);
        assertThat(queryString("""
                select concat(goods_name, '|', sku_spec)
                  from simpleshop_checkout_session_item
                 where fk_session_id = ? and fk_sku_id = ?
                """, sessionId, black.skuId())).isEqualTo(black.name() + "|黑色 500ml");
        assertThat(jdbcTemplate.queryForObject("""
                select unit_price from simpleshop_checkout_session_item
                 where fk_session_id = ? and fk_sku_id = ?
                """, BigDecimal.class, sessionId, black.skuId()))
                .isEqualByComparingTo("12.34");
        assertThat(stockOf(black.skuId())).isEqualTo(5);
        assertThat(stockOf(white.skuId())).isEqualTo(3);
        assertThat(count("select count(*) from simpleshop_order")).isZero();
    }

    @Test
    @DisplayName("创建校验：空清单、缺字段、数量非正、重复 SKU、超长、非 CNY、超长 buyer 都是 400")
    void rejectsInvalidCreate() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        List<Object> withNull = new ArrayList<>();
        withNull.add(line(sku.skuId(), 1));
        withNull.add(null);

        assertBadCreate(Map.of(), "$.line_items");
        assertBadCreate(Map.of("line_items", List.of()), "$.line_items");
        assertBadCreate(Map.of("line_items", withNull), "$.line_items[1]");
        assertBadCreate(Map.of("line_items", List.of(Map.of("id", " ", "quantity", 1))),
                "$.line_items[0].id");
        assertBadCreate(Map.of("line_items", List.of(Map.of("id", sku.skuId()))),
                "$.line_items[0].quantity");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 0))),
                "$.line_items[0].quantity");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), -1))),
                "$.line_items[0].quantity");
        assertBadCreate(Map.of("line_items", List.of(
                        line(sku.skuId(), 1), line(sku.skuId(), 2))),
                "$.line_items[1].id");
        assertBadCreate(Map.of("line_items", List.of(Map.of("id", "x".repeat(51), "quantity", 1))),
                "$.line_items[0].id");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)), "currency", "USD"),
                "$.currency");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "buyer", Map.of("id", "b".repeat(51))),
                "$.buyer.id");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "buyer", Map.of("name", "n".repeat(101))),
                "$.buyer.name");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "buyer", Map.of("email", "e".repeat(255))),
                "$.buyer.email");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "buyer", Map.of("phone", "abc")),
                "$.buyer.phone");
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "buyer", Map.of("phone", "123456")),
                "$.buyer.phone");
        // 协议外字段、数量类型不对：Jackson 拒绝后按 body 报 400
        assertBadCreate(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "extra", "x"),
                "body");
        assertBadCreate(Map.of("line_items", List.of(Map.of("id", sku.skuId(), "quantity", "abc"))),
                "body");

        MvcResult unknownSku = mockMvc.perform(createRequest(
                        Map.of("line_items", List.of(
                                line(sku.skuId(), 1), line("SKU-NOT-EXIST", 1))),
                        newKey()))
                .andReturn();
        assertError(unknownSku, 404, "invalid_request", "PRODUCT_NOT_FOUND", "$.line_items[1].id");
        assertThat(count("select count(*) from simpleshop_checkout_session")).isZero();
        assertThat(count("select count(*) from simpleshop_checkout_session_item")).isZero();
    }

    @Test
    @DisplayName("GET 返回与创建一致的当前状态；不存在的会话是 404 SESSION_NOT_FOUND")
    void getsSession() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        JsonNode created = createOk(createBody(List.of(line(sku.skuId(), 2)), null));

        MvcResult result = mockMvc.perform(getRequest(created.path("id").asText())).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result)).isEqualTo(created);
        assertError(getRequest("cs_missing"), 404, "invalid_request", "SESSION_NOT_FOUND", null);
    }

    @Test
    @DisplayName("改单：老行保原价快照、新行拍现价、删多余行；重放同 key 不重复执行")
    void updatesSession() throws Exception {
        authorize();
        SkuFixture black = addSku("商品-", "黑色", "12.34", 5);
        SkuFixture white = addSku("商品-", "白色", "99.99", 3);
        SkuFixture blue = addSku("商品-", "蓝色", "55.50", 4);
        JsonNode created = createOk(createBody(
                List.of(line(black.skuId(), 1), line(white.skuId(), 1)),
                buyer("buyer-01", "顾客")));
        String sessionId = created.path("id").asText();

        // 建单之后商品改价改名，不应影响已固化的快照
        jdbcTemplate.update("update simpleshop_goods_sku set price = ? where id = ?",
                new BigDecimal("88.88"), black.skuId());
        jdbcTemplate.update("update simpleshop_goods_spu set name = ? where id = ?",
                "改名后的商品", black.spuId());
        flushAndClear();

        MvcResult result = mockMvc.perform(updateRequest(sessionId,
                        Map.of("line_items", List.of(
                                line(black.skuId(), 3), line(blue.skuId(), 1))),
                        newKey()))
                .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode updated = body(result);
        assertThat(updated.path("id").asText()).isEqualTo(sessionId);
        assertThat(updated.path("status").asText()).isEqualTo("in_progress");
        assertThat(updated.path("line_items")).hasSize(2);
        assertThat(updated.has("order")).isFalse();
        JsonNode kept = lineOf(updated, black.skuId());
        assertThat(kept.path("name").asText()).isEqualTo(black.name());
        assertThat(kept.path("quantity").asInt()).isEqualTo(3);
        assertThat(kept.path("unit_price").asInt()).isEqualTo(1234);
        assertThat(kept.path("line_total").asLong()).isEqualTo(3702L);
        JsonNode added = lineOf(updated, blue.skuId());
        assertThat(added.path("unit_price").asInt()).isEqualTo(5550);
        assertThat(added.path("line_total").asLong()).isEqualTo(5550L);
        assertThat(updated.path("totals").get(0).path("amount").asLong()).isEqualTo(9252L);
        assertThat(updated.path("links")).isEqualTo(created.path("links"));
        assertThat(count("select count(*) from simpleshop_checkout_session_item where fk_session_id = ?",
                sessionId)).isEqualTo(2);
        assertThat(count("""
                select count(*) from simpleshop_checkout_session_item
                 where fk_session_id = ? and fk_sku_id = ?
                """, sessionId, white.skuId())).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                select unit_price from simpleshop_checkout_session_item
                 where fk_session_id = ? and fk_sku_id = ?
                """, BigDecimal.class, sessionId, black.skuId()))
                .isEqualByComparingTo("12.34");

        // 再改一次只留蓝：同一 SKU 的行项代理主键与加入时间不变（不是删了重插）
        String blueRowId = queryString("""
                select id from simpleshop_checkout_session_item
                 where fk_session_id = ? and fk_sku_id = ?
                """, sessionId, blue.skuId());
        LocalDateTime blueCreatedAt = jdbcTemplate.queryForObject("""
                select create_at from simpleshop_checkout_session_item
                 where fk_session_id = ? and fk_sku_id = ?
                """, LocalDateTime.class, sessionId, blue.skuId());
        MvcResult narrowed = mockMvc.perform(updateRequest(sessionId,
                        Map.of("line_items", List.of(line(blue.skuId(), 2))), newKey()))
                .andReturn();
        assertThat(narrowed.getResponse().getStatus()).isEqualTo(200);
        JsonNode narrowedBody = body(narrowed);
        assertThat(narrowedBody.path("line_items")).hasSize(1);
        assertThat(lineOf(narrowedBody, blue.skuId()).path("quantity").asInt()).isEqualTo(2);
        assertThat(narrowedBody.path("totals").get(0).path("amount").asLong()).isEqualTo(11100L);
        assertThat(count("""
                select count(*) from simpleshop_checkout_session_item
                 where fk_session_id = ? and id = ? and create_at = ?
                """, sessionId, blueRowId, blueCreatedAt)).isEqualTo(1);

        // 同 key 同体重放：回放 200，不重复改
        Map<String, Object> replayBody = new LinkedHashMap<>();
        replayBody.put("line_items", List.of(line(black.skuId(), 1)));
        String replayKey = newKey();
        MvcResult first = mockMvc.perform(updateRequest(sessionId, replayBody, replayKey)).andReturn();
        MvcResult replay = mockMvc.perform(updateRequest(sessionId, replayBody, replayKey)).andReturn();
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(body(replay)).isEqualTo(body(first));
    }

    @Test
    @DisplayName("改单校验：空清单 400、未知 SKU 404 且原单不变、不存在 404、协议外字段 400")
    void rejectsInvalidUpdate() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        JsonNode created = createOk(createBody(List.of(line(sku.skuId(), 2)), null));
        String sessionId = created.path("id").asText();

        assertError(updateRequest(sessionId, Map.of("line_items", List.of()), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "$.line_items");
        assertError(updateRequest(sessionId, Map.of(), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "$.line_items");
        assertError(updateRequest(sessionId,
                        Map.of("line_items", List.of(line("SKU-NOT-EXIST", 1))), newKey()),
                404, "invalid_request", "PRODUCT_NOT_FOUND", "$.line_items[0].id");
        assertError(updateRequest("cs_missing",
                        Map.of("line_items", List.of(line(sku.skuId(), 1))), newKey()),
                404, "invalid_request", "SESSION_NOT_FOUND", null);
        assertError(updateRequest(sessionId,
                        Map.of("line_items", List.of(line(sku.skuId(), 1)),
                                "buyer", Map.of("id", "x")), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "body");

        assertThat(body(mockMvc.perform(getRequest(sessionId)).andReturn())).isEqualTo(created);
    }

    @Test
    @DisplayName("complete 200：扣库存、按手机号归属账号、写收货地址并冻结会话")
    void completesOrder() throws Exception {
        authorize();
        SkuFixture black = addSku("商品-", "黑色 500ml", "12.34", 5);
        SkuFixture white = addSku("商品-", "白色 500ml", "99.99", 3);
        JsonNode created = createOk(createBody(
                List.of(line(black.skuId(), 2), line(white.skuId(), 1)),
                buyer("buyer-01", "顾客")));
        String sessionId = created.path("id").asText();
        String phone = uniquePhone();
        Map<String, Object> completeBody = Map.of(
                "buyer", buyer("buyer-02", "别人", "other@example.com", phone),
                "shipping_address", Map.of(
                        "recipient", "张三",
                        "phone", "13900001234",
                        "address", "浙江省杭州市西湖区文三路 100 号"));
        String completeKey = newKey();

        MvcResult result = mockMvc.perform(
                completeRequest(sessionId, completeBody, completeKey)).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode completed = body(result);
        assertThat(completed.path("id").asText()).isEqualTo(sessionId);
        assertThat(completed.path("status").asText()).isEqualTo("completed");
        assertThat(completed.path("currency").asText()).isEqualTo("CNY");
        assertThat(completed.path("messages")).isEmpty();
        assertThat(completed.path("line_items")).hasSize(2);
        assertThat(completed.path("totals").get(0).path("amount").asLong()).isEqualTo(12467L);
        assertThat(completed.path("links")).isEqualTo(created.path("links"));

        JsonNode order = completed.path("order");
        String orderId = order.path("id").asText();
        assertThat(orderId).isNotBlank();
        assertThat(order.size()).isEqualTo(3);
        assertThat(order.has("status")).isFalse();
        assertThat(order.path("checkout_session_id").asText()).isEqualTo(sessionId);
        assertThat(order.path("permalink_url").asText())
                .isEqualTo(BASE_URL + "/orders/" + orderId);

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                select source, status, fk_buyer_id, agent_buyer_ref, checkout_session_id,
                       receiver_name, receiver_phone, receiver_address, total_amount,
                       paid_at, stock_deducted_at, stock_restored_at
                  from simpleshop_order where id = ?
                """, orderId);
        assertThat(row.get("source")).isEqualTo("AGENT");
        assertThat(row.get("status")).isEqualTo("PENDING_PAYMENT");
        Map<String, Object> account = jdbcTemplate.queryForMap(
                "select id, password, phone from simpleshop_buyer_account where username = ?",
                phone);
        assertThat(row.get("fk_buyer_id")).isEqualTo(account.get("id"));
        // 会话已记 buyer-01，complete 请求里的 buyer-02 不覆盖它；phone 会话没有，由 complete 补上
        assertThat(row.get("agent_buyer_ref")).isEqualTo("buyer-01");
        assertThat(row.get("checkout_session_id")).isEqualTo(sessionId);
        assertThat(row.get("receiver_name")).isEqualTo("张三");
        assertThat(row.get("receiver_phone")).isEqualTo("13900001234");
        assertThat(row.get("receiver_address")).isEqualTo("浙江省杭州市西湖区文三路 100 号");
        // 未注册手机号自动建号：用户名 = 手机号，密码是 BCrypt 哈希
        assertThat(account.get("phone")).isEqualTo(phone);
        assertThat((String) account.get("password")).startsWith("$2").isNotEqualTo(phone);
        assertThat((BigDecimal) row.get("total_amount")).isEqualByComparingTo("124.67");
        assertThat(row.get("paid_at")).isNull();
        assertThat(row.get("stock_deducted_at")).isNotNull();
        assertThat(row.get("stock_restored_at")).isNull();

        assertThat(count("select count(*) from simpleshop_order_item where fk_order_id = ?", orderId))
                .isEqualTo(2);
        Map<String, Object> orderItem = jdbcTemplate.queryForMap("""
                select goods_name, sku_spec, unit_price, quantity
                  from simpleshop_order_item
                 where fk_order_id = ? and fk_sku_id = ?
                """, orderId, black.skuId());
        assertThat(orderItem.get("goods_name")).isEqualTo(black.name());
        assertThat(orderItem.get("sku_spec")).isEqualTo("黑色 500ml");
        assertThat((BigDecimal) orderItem.get("unit_price")).isEqualByComparingTo("12.34");
        assertThat(((Number) orderItem.get("quantity")).intValue()).isEqualTo(2);

        assertThat(stockOf(black.skuId())).isEqualTo(3);
        assertThat(stockOf(white.skuId())).isEqualTo(2);
        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", sessionId))
                .isEqualTo("COMPLETED");
        assertThat(count("""
                select count(*) from simpleshop_checkout_session
                 where id = ? and completed_at is not null and update_at >= create_at
                """, sessionId)).isEqualTo(1);

        // 已完成会话 GET 回完全相同的内容（含 order）
        MvcResult afterGet = mockMvc.perform(getRequest(sessionId)).andReturn();
        assertThat(afterGet.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(afterGet)).isEqualTo(completed);

        // 同 key 重放 complete：回放原响应，不重复下单、不重复扣库存
        MvcResult replay = mockMvc.perform(
                completeRequest(sessionId, completeBody, completeKey)).andReturn();
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(body(replay)).isEqualTo(completed);
        assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
        assertThat(stockOf(black.skuId())).isEqualTo(3);
        assertThat(stockOf(white.skuId())).isEqualTo(2);

        // 新 key 再 complete：409 ORDER_ALREADY_EXISTS，四键之外带原订单
        MvcResult again = mockMvc.perform(
                completeRequest(sessionId, Map.of(), newKey())).andReturn();
        assertOrderExists(again, sessionId, orderId);

        // 已完成会话再改清单：同样 409 ORDER_ALREADY_EXISTS
        MvcResult updateCompleted = mockMvc.perform(updateRequest(sessionId,
                        Map.of("line_items", List.of(line(black.skuId(), 1))), newKey()))
                .andReturn();
        assertOrderExists(updateCompleted, sessionId, orderId);

        // 已完成会话取消：405 SESSION_NOT_CANCELABLE
        MvcResult cancelCompleted = mockMvc.perform(
                cancelRequest(sessionId, newKey())).andReturn();
        assertError(cancelCompleted, 405, "invalid_request", "SESSION_NOT_CANCELABLE", null);
        assertThat(body(cancelCompleted).path("message").asText()).contains("会话已不可取消");

        assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
        assertThat(stockOf(black.skuId())).isEqualTo(3);
        assertThat(stockOf(white.skuId())).isEqualTo(2);
        assertThat(body(mockMvc.perform(getRequest(sessionId)).andReturn())).isEqualTo(completed);
    }

    @Test
    @DisplayName("complete 缺手机号 400；带手机号自动建号补记四字段并落占位地址")
    void completesWithoutBuyer() throws Exception {
        authorize();
        SkuFixture first = addSku("商品-", null, "12.34", 5);
        SkuFixture second = addSku("商品-", null, "20.00", 5);
        String noBuyerId = createOk(createBody(List.of(line(first.skuId(), 1)), null))
                .path("id").asText();
        String filledId = createOk(createBody(List.of(line(second.skuId(), 1)), null))
                .path("id").asText();

        MvcResult noPhone = mockMvc.perform(completeRequest(noBuyerId, null, newKey())).andReturn();
        assertError(noPhone, 400, "invalid_request", "INVALID_PARAMS", "$.buyer.phone");
        assertThat(count("select count(*) from simpleshop_order")).isZero();
        assertThat(stockOf(first.skuId())).isEqualTo(5);

        String phone = uniquePhone();
        MvcResult filled = mockMvc.perform(completeRequest(filledId,
                        Map.of("buyer", buyer(
                                "  buyer-77  ", " 补录买家 ", "fill@example.com", phone)),
                        newKey()))
                .andReturn();
        assertThat(filled.getResponse().getStatus()).isEqualTo(200);
        String secondOrderId = body(filled).path("order").path("id").asText();
        assertThat(queryString("""
                select concat(agent_buyer_ref, '|', agent_buyer_name, '|',
                              agent_buyer_email, '|', agent_buyer_phone)
                  from simpleshop_checkout_session where id = ?
                """, filledId)).isEqualTo("buyer-77|补录买家|fill@example.com|" + phone);
        Map<String, Object> orderRow = jdbcTemplate.queryForMap("""
                select agent_buyer_ref, receiver_name, receiver_phone, receiver_address
                  from simpleshop_order where id = ?
                """, secondOrderId);
        assertThat(orderRow.get("agent_buyer_ref")).isEqualTo("buyer-77");
        assertThat(orderRow.get("receiver_name")).isEqualTo("补录买家");
        assertThat(orderRow.get("receiver_phone")).isEqualTo(phone);
        assertThat(orderRow.get("receiver_address")).isEqualTo("待补充收货地址");
        assertThat(count(
                "select count(*) from simpleshop_buyer_account where username = ?", phone))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("取消返回取消后的权威状态；之后 GET/改单/完成 404、再取消 405、同 key 重放 200")
    void cancelsSession() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        JsonNode created = createOk(createBody(List.of(line(sku.skuId(), 2)), null));
        String sessionId = created.path("id").asText();
        String cancelKey = newKey();

        MvcResult cancel = mockMvc.perform(cancelRequest(sessionId, cancelKey)).andReturn();

        assertThat(cancel.getResponse().getStatus()).isEqualTo(200);
        JsonNode canceled = body(cancel);
        assertThat(canceled.path("id").asText()).isEqualTo(sessionId);
        assertThat(canceled.path("status").asText()).isEqualTo("canceled");
        assertThat(canceled.path("line_items")).hasSize(1);
        assertThat(canceled.path("totals").get(0).path("amount").asLong()).isEqualTo(2468L);
        assertThat(canceled.path("messages")).isEmpty();
        assertThat(canceled.path("links")).isEqualTo(created.path("links"));
        assertThat(canceled.has("order")).isFalse();
        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", sessionId))
                .isEqualTo("CANCELED");
        assertThat(count("""
                select count(*) from simpleshop_checkout_session
                 where id = ? and completed_at is null
                """, sessionId)).isEqualTo(1);

        assertError(getRequest(sessionId), 404, "invalid_request", "SESSION_NOT_FOUND", null);
        assertError(updateRequest(sessionId,
                        Map.of("line_items", List.of(line(sku.skuId(), 1))), newKey()),
                404, "invalid_request", "SESSION_NOT_FOUND", null);
        assertError(completeWithPhone(sessionId, newKey()),
                404, "invalid_request", "SESSION_NOT_FOUND", null);
        assertError(cancelRequest(sessionId, newKey()),
                405, "invalid_request", "SESSION_NOT_CANCELABLE", null);
        assertError(cancelRequest("cs_missing", newKey()),
                404, "invalid_request", "SESSION_NOT_FOUND", null);

        MvcResult replay = mockMvc.perform(cancelRequest(sessionId, cancelKey)).andReturn();
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(body(replay)).isEqualTo(canceled);
        assertThat(count("select count(*) from simpleshop_order")).isZero();
        assertThat(stockOf(sku.skuId())).isEqualTo(5);
    }

    @Test
    @DisplayName("库存不足整单拒绝：409 STOCK_NOT_ENOUGH 且一行不扣，补货后新 key 可重试成功")
    void rejectsShortageAtomically() throws Exception {
        authorize();
        SkuFixture plenty = addSku("商品-", null, "12.34", 5);
        SkuFixture scarce = addSku("商品-", null, "99.99", 1);
        JsonNode created = createOk(createBody(
                List.of(line(plenty.skuId(), 2), line(scarce.skuId(), 2)), null));
        String sessionId = created.path("id").asText();
        int scarceIndex = indexOfLine(created, scarce.skuId());

        MvcResult failed = mockMvc.perform(completeWithPhone(sessionId, newKey())).andReturn();

        assertError(failed, 409, "invalid_request", "STOCK_NOT_ENOUGH",
                "$.line_items[" + scarceIndex + "].quantity");
        assertThat(body(failed).path("message").asText())
                .contains("insufficient stock")
                .contains("needs 2, has 1");
        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", sessionId))
                .isEqualTo("IN_PROGRESS");
        assertThat(count("""
                select count(*) from simpleshop_checkout_session
                 where id = ? and completed_at is null
                """, sessionId)).isEqualTo(1);
        assertThat(count("select count(*) from simpleshop_order")).isZero();
        assertThat(count("select count(*) from simpleshop_order_item")).isZero();
        assertThat(stockOf(plenty.skuId())).isEqualTo(5);
        assertThat(stockOf(scarce.skuId())).isEqualTo(1);

        // 补货后重试：失败请求不留幂等记录，用新 key 正常下单
        jdbcTemplate.update("update simpleshop_goods_stock set available = 2 where fk_sku_id = ?",
                scarce.skuId());
        flushAndClear();
        MvcResult retried = mockMvc.perform(completeWithPhone(sessionId, newKey())).andReturn();

        assertThat(retried.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(retried).path("status").asText()).isEqualTo("completed");
        assertThat(stockOf(plenty.skuId())).isEqualTo(3);
        assertThat(stockOf(scarce.skuId())).isZero();
        assertThat(count("select count(*) from simpleshop_order")).isEqualTo(1);
        assertThat(count("select count(*) from simpleshop_order_item")).isEqualTo(2);
    }

    @Test
    @DisplayName("已下架与零库存 SKU 可建会话；complete 时 409 STOCK_NOT_ENOUGH 并按行定位")
    void rejectsOffShelfSku() throws Exception {
        authorize();
        SkuFixture onSale = addSku("商品-", null, "12.34", 5);
        SkuFixture manual = addSku("商品-", null, "20.00", 3);
        SkuFixture empty = addSku("商品-", null, "30.00", 0);
        GoodsSpu manualSpu = goodsSpus.findById(manual.spuId()).orElseThrow();
        offShelf(manualSpu, OffShelfReason.MANUAL);
        flushAndClear();

        JsonNode offShelfSession = createOk(createBody(
                List.of(line(manual.skuId(), 1), line(empty.skuId(), 1)), null));
        String offShelfId = offShelfSession.path("id").asText();
        assertThat(offShelfSession.path("line_items")).hasSize(2);
        assertThat(indexOfLine(offShelfSession, manual.skuId()))
                .isNotEqualTo(indexOfLine(offShelfSession, empty.skuId()));

        // 每款单独建一个会话，确保错误 param 指向的就是被拒的那一行
        String manualOnlyId = createOk(createBody(List.of(line(manual.skuId(), 1)), null))
                .path("id").asText();
        MvcResult manualFailed = mockMvc.perform(
                completeWithPhone(manualOnlyId, newKey())).andReturn();
        assertError(manualFailed, 409, "invalid_request", "STOCK_NOT_ENOUGH",
                "$.line_items[0].quantity");
        assertThat(body(manualFailed).path("message").asText()).contains("not on sale");

        String emptyOnlyId = createOk(createBody(List.of(line(empty.skuId(), 1)), null))
                .path("id").asText();
        MvcResult emptyFailed = mockMvc.perform(
                completeWithPhone(emptyOnlyId, newKey())).andReturn();
        assertError(emptyFailed, 409, "invalid_request", "STOCK_NOT_ENOUGH",
                "$.line_items[0].quantity");
        assertThat(body(emptyFailed).path("message").asText()).contains("insufficient stock");

        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", offShelfId))
                .isEqualTo("IN_PROGRESS");
        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", manualOnlyId))
                .isEqualTo("IN_PROGRESS");
        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", emptyOnlyId))
                .isEqualTo("IN_PROGRESS");
        assertThat(count("select count(*) from simpleshop_order")).isZero();
        assertThat(stockOf(onSale.skuId())).isEqualTo(5);
        assertThat(stockOf(manual.skuId())).isEqualTo(3);
        assertThat(stockOf(empty.skuId())).isZero();
    }

    @Test
    @DisplayName("下单扣完后整款售罄自动下架（SOLD_OUT）；仍有货的款保持上架")
    void sellsOutAndOffShelves() throws Exception {
        authorize();
        SkuFixture soldOut = addSku("商品-", null, "12.34", 2);
        SkuFixture stillOn = addSku("商品-", null, "99.99", 3);
        String sessionId = createOk(createBody(
                List.of(line(soldOut.skuId(), 2), line(stillOn.skuId(), 1)), null))
                .path("id").asText();

        MvcResult result = mockMvc.perform(completeWithPhone(sessionId, newKey())).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(stockOf(soldOut.skuId())).isZero();
        assertThat(stockOf(stillOn.skuId())).isEqualTo(2);
        Map<String, Object> soldOutRow = jdbcTemplate.queryForMap(
                "select status, off_shelf_reason, off_shelf_at from simpleshop_goods_spu where id = ?",
                soldOut.spuId());
        assertThat(soldOutRow.get("status")).isEqualTo("OFF_SHELF");
        assertThat(soldOutRow.get("off_shelf_reason")).isEqualTo("SOLD_OUT");
        assertThat(soldOutRow.get("off_shelf_at")).isNotNull();
        Map<String, Object> stillOnRow = jdbcTemplate.queryForMap(
                "select status, off_shelf_reason from simpleshop_goods_spu where id = ?",
                stillOn.spuId());
        assertThat(stillOnRow.get("status")).isEqualTo("ON_SALE");
        assertThat(stillOnRow.get("off_shelf_reason")).isNull();
    }

    @Test
    @DisplayName("请求体出现协议外字段：create / update / complete 都是 400 且 param 为 body")
    void rejectsUnknownFields() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String sessionId = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();

        assertError(createRequest(Map.of("line_items", List.of(line(sku.skuId(), 1)),
                        "currency_code", "CNY"), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "body");
        assertError(updateRequest(sessionId,
                        Map.of("line_items", List.of(line(sku.skuId(), 1)),
                                "buyer", buyer("x", "y")), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "body");
        assertError(completeRequest(sessionId,
                        Map.of("line_items", List.of(line(sku.skuId(), 1))), newKey()),
                400, "invalid_request", "INVALID_PARAMS", "body");
        assertThat(queryString(
                "select status from simpleshop_checkout_session where id = ?", sessionId))
                .isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("订单超时取消：库存按原量回补、不重复回补，会话仍冻结在 completed 且内容不变")
    void timeoutRestoresStock() throws Exception {
        authorize();
        SkuFixture black = addSku("商品-", null, "12.34", 5);
        SkuFixture white = addSku("商品-", null, "99.99", 3);
        String sessionId = createOk(createBody(
                List.of(line(black.skuId(), 2), line(white.skuId(), 1)), null))
                .path("id").asText();
        MvcResult done = mockMvc.perform(completeWithPhone(sessionId, newKey())).andReturn();
        assertThat(done.getResponse().getStatus()).isEqualTo(200);
        JsonNode completed = body(done);
        String orderId = completed.path("order").path("id").asText();
        assertThat(stockOf(black.skuId())).isEqualTo(3);
        assertThat(stockOf(white.skuId())).isEqualTo(2);

        LocalDateTime expired = LocalDateTime.now(ZoneOffset.UTC).minusHours(25);
        jdbcTemplate.update(
                "update simpleshop_order set create_at = ?, update_at = ? where id = ?",
                expired, expired, orderId);
        flushAndClear();
        assertThat(timeouts.cancelExpired(orderId)).isTrue();
        flushAndClear();

        assertThat(queryString("select status from simpleshop_order where id = ?", orderId))
                .isEqualTo("CANCELED");
        assertThat(queryString(
                "select concat(paid_at is null, '|', stock_restored_at is not null)"
                        + " from simpleshop_order where id = ?", orderId))
                .isEqualTo("1|1");
        assertThat(stockOf(black.skuId())).isEqualTo(5);
        assertThat(stockOf(white.skuId())).isEqualTo(3);

        // 再次取消不重复回补
        assertThat(timeouts.cancelExpired(orderId)).isFalse();
        flushAndClear();
        assertThat(stockOf(black.skuId())).isEqualTo(5);
        assertThat(stockOf(white.skuId())).isEqualTo(3);

        // 订单状态变化不回写会话：GET 仍与 complete 当时完全一致
        MvcResult after = mockMvc.perform(getRequest(sessionId)).andReturn();
        assertThat(after.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(after)).isEqualTo(completed);
    }

    @Test
    @DisplayName("多行同时库存不足：param 指向 line_items 顺序里第一条缺货的行")
    void reportsFirstShortageByLine() throws Exception {
        authorize();
        // 固定 SKU id 前后顺序，并强制行项顺序与 SKU 升序相反，验证不是按 SKU 排序取第一条
        String lowSku = addSkuWithId(unique("SKU-A-"), "12.34", 0);
        String highSku = addSkuWithId(unique("SKU-B-"), "99.99", 0);
        String sessionId = createOk(createBody(
                List.of(line(highSku, 1), line(lowSku, 1)), null))
                .path("id").asText();
        jdbcTemplate.update("""
                update simpleshop_checkout_session_item set id = ?
                 where fk_session_id = ? and fk_sku_id = ?
                """, "SI-00000000-0000-0000-0000-000000000001", sessionId, highSku);
        jdbcTemplate.update("""
                update simpleshop_checkout_session_item set id = ?
                 where fk_session_id = ? and fk_sku_id = ?
                """, "SI-00000000-0000-0000-0000-000000000002", sessionId, lowSku);
        flushAndClear();

        MvcResult failed = mockMvc.perform(completeWithPhone(sessionId, newKey())).andReturn();

        assertError(failed, 409, "invalid_request", "STOCK_NOT_ENOUGH",
                "$.line_items[0].quantity");
        assertThat(body(failed).path("message").asText()).contains(highSku);
        assertThat(body(mockMvc.perform(getRequest(sessionId)).andReturn())
                .path("line_items").get(0).path("id").asText()).isEqualTo(highSku);
    }

    @Test
    @DisplayName("手机号已注册：订单归属原账号，不重复建号；未传地址时用账号默认地址")
    void reusesAccountAndDefaultAddress() throws Exception {
        authorize();
        String phone = uniquePhone();
        BuyerAccount existing = buyerAccounts.saveAndFlush(BuyerAccount.register(
                unique("老用户-"), PasswordHasher.hash("Password1"), phone));
        addresses.saveAndFlush(Address.create(
                existing.getId(), "老王", "13900009999", "上海市浦东新区张江路 1 号", true));
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String sessionId = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();

        MvcResult result = mockMvc.perform(completeRequest(sessionId,
                Map.of("buyer", buyer(null, null, null, phone)), newKey())).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String orderId = body(result).path("order").path("id").asText();
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                select fk_buyer_id, receiver_name, receiver_phone, receiver_address
                  from simpleshop_order where id = ?
                """, orderId);
        assertThat(row.get("fk_buyer_id")).isEqualTo(existing.getId());
        assertThat(row.get("receiver_name")).isEqualTo("老王");
        assertThat(row.get("receiver_phone")).isEqualTo("13900009999");
        assertThat(row.get("receiver_address")).isEqualTo("上海市浦东新区张江路 1 号");
        assertThat(count("select count(*) from simpleshop_buyer_account where username = ?", phone))
                .isZero();
        assertThat(count("select count(*) from simpleshop_buyer_account where phone = ?", phone))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("未注册手机号建号：初始密码随机不可猜，验证码登录后可改密并查看订单")
    void autoAccountCanLoginByPhoneAndResetPassword() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String sessionId = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();
        String phone = uniquePhone();
        MvcResult completed = mockMvc.perform(completeRequest(sessionId,
                        Map.of("buyer", buyer(null, null, null, phone)), newKey()))
                .andReturn();
        assertThat(completed.getResponse().getStatus()).isEqualTo(200);
        String orderId = body(completed).path("order").path("id").asText();

        Map<String, Object> account = jdbcTemplate.queryForMap("""
                select username, password from simpleshop_buyer_account where phone = ?
                """, phone);
        assertThat(account.get("username")).isEqualTo(phone);
        String passwordHash = (String) account.get("password");
        assertThat(PasswordHasher.matches("12345678", passwordHash)).isFalse();
        assertThat(PasswordHasher.matches(phone, passwordHash)).isFalse();

        // 统一初始密码已经停用：不知道随机占位口令，只能走手机验证码。
        MvcResult passwordLogin = mockMvc.perform(post("/api/buyer/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("username", phone, "password", "12345678"))))
                .andReturn();
        assertThat(body(passwordLogin).path("code").asInt()).isEqualTo(10001);

        MvcResult sent = mockMvc.perform(post("/api/buyer/auth/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("phone", phone, "purpose", "LOGIN"))))
                .andReturn();
        assertThat(body(sent).path("code").asInt()).isZero();
        String code = PHONE_CODE;
        MvcResult login = mockMvc.perform(post("/api/buyer/auth/session/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("phone", phone, "code", code))))
                .andReturn();
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        JsonNode loginBody = body(login);
        assertThat(loginBody.path("code").asInt()).isZero();
        assertThat(loginBody.path("data").path("new_account").asBoolean()).isFalse();
        String token = loginBody.path("data").path("token").asText();

        MvcResult detail = mockMvc.perform(get("/api/buyer/orders/" + orderId)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(body(detail).path("code").asInt()).isZero();
        assertThat(body(detail).path("data").path("order_id").asText()).isEqualTo(orderId);

        // 智能体隐式建号的用户通过手机验证码设置新密码，随后可用用户名+新密码登录。
        MvcResult resetSent = mockMvc.perform(post("/api/buyer/auth/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("phone", phone, "purpose", "RESET_PASSWORD"))))
                .andReturn();
        String resetCode = PHONE_CODE;
        MvcResult reset = mockMvc.perform(post("/api/buyer/auth/password/reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", phone, "code", resetCode,
                                "new_password", "Changed@1234"))))
                .andReturn();
        assertThat(body(reset).path("code").asInt()).isZero();
        runAfterCommit();
        assertThat(mockMvc.perform(get("/api/buyer/orders/" + orderId)
                        .header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus()).isEqualTo(401);

        MvcResult relogin = mockMvc.perform(post("/api/buyer/auth/session")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("username", phone, "password", "Changed@1234"))))
                .andReturn();
        assertThat(body(relogin).path("code").asInt()).isZero();
        String newToken = body(relogin).path("data").path("token").asText();
        MvcResult reloginDetail = mockMvc.perform(get("/api/buyer/orders/" + orderId)
                        .header("Authorization", "Bearer " + newToken))
                .andReturn();
        assertThat(body(reloginDetail).path("data").path("order_id").asText()).isEqualTo(orderId);
    }

    @Test
    @DisplayName("用户名已被占用时另建新账号：用户名加后缀，不误认原账号")
    void usernameCollisionCreatesAccount() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String phone = uniquePhone();
        BuyerAccount squatter = buyerAccounts.saveAndFlush(BuyerAccount.register(
                phone, PasswordHasher.hash("Password1"), uniquePhone()));
        String sessionId = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();

        MvcResult completed = mockMvc.perform(completeRequest(sessionId,
                        Map.of("buyer", buyer(null, null, null, phone)), newKey()))
                .andReturn();

        assertThat(completed.getResponse().getStatus()).isEqualTo(200);
        String orderId = body(completed).path("order").path("id").asText();
        String newBuyerId = queryString(
                "select fk_buyer_id from simpleshop_order where id = ?", orderId);
        assertThat(newBuyerId).isNotEqualTo(squatter.getId());
        Map<String, Object> account = jdbcTemplate.queryForMap(
                "select username, phone from simpleshop_buyer_account where id = ?", newBuyerId);
        assertThat(account.get("phone")).isEqualTo(phone);
        String username = (String) account.get("username");
        assertThat(username).startsWith(phone + "_").isNotEqualTo(phone);
        // 原账号不被复用、也不被改动
        assertThat(queryString(
                "select username from simpleshop_buyer_account where id = ?", squatter.getId()))
                .isEqualTo(phone);
        assertThat(queryString(
                "select phone from simpleshop_buyer_account where id = ?", squatter.getId()))
                .isNotEqualTo(phone);

        assertThat(PasswordHasher.matches("12345678", queryString(
                "select password from simpleshop_buyer_account where id = ?", newBuyerId)))
                .isFalse();
        MvcResult sent = mockMvc.perform(post("/api/buyer/auth/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("phone", phone, "purpose", "LOGIN"))))
                .andReturn();
        assertThat(body(sent).path("code").asInt()).isZero();
        String code = PHONE_CODE;
        MvcResult login = mockMvc.perform(post("/api/buyer/auth/session/phone-code")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("phone", phone, "code", code))))
                .andReturn();
        assertThat(body(login).path("code").asInt()).isZero();
        String token = body(login).path("data").path("token").asText();
        MvcResult detail = mockMvc.perform(get("/api/buyer/orders/" + orderId)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(body(detail).path("data").path("order_id").asText()).isEqualTo(orderId);
    }

    @Test
    @DisplayName("shipping_address 字段校验：缺字段或格式不对都是 400，param 指向具体路径")
    void validatesShippingAddress() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String sessionId = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();
        String phone = uniquePhone();

        assertCompleteError(sessionId, Map.of(
                        "buyer", buyer(null, null, null, phone),
                        "shipping_address", Map.of("phone", "13900001234", "address", "某地")),
                400, "$.shipping_address.recipient");
        assertCompleteError(sessionId, Map.of(
                        "buyer", buyer(null, null, null, phone),
                        "shipping_address", Map.of("recipient", "张三", "address", "某地")),
                400, "$.shipping_address.phone");
        assertCompleteError(sessionId, Map.of(
                        "buyer", buyer(null, null, null, phone),
                        "shipping_address", Map.of(
                                "recipient", "张三", "phone", "abc", "address", "某地")),
                400, "$.shipping_address.phone");
        assertCompleteError(sessionId, Map.of(
                        "buyer", buyer(null, null, null, phone),
                        "shipping_address", Map.of(
                                "recipient", "张三", "phone", "13900001234")),
                400, "$.shipping_address.address");
        assertThat(count("select count(*) from simpleshop_order")).isZero();
    }

    @Test
    @DisplayName("未传地址的占位订单禁止发货（ADDRESS_REQUIRED），带有效地址的可正常发货")
    void shipRequiresValidAddress() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String placeholderSession = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();
        MvcResult placeholder = mockMvc.perform(
                completeWithPhone(placeholderSession, newKey())).andReturn();
        assertThat(placeholder.getResponse().getStatus()).isEqualTo(200);
        String placeholderOrderId = body(placeholder).path("order").path("id").asText();
        assertThat(queryString(
                "select receiver_address from simpleshop_order where id = ?", placeholderOrderId))
                .isEqualTo("待补充收货地址");

        String validSession = createOk(createBody(List.of(line(sku.skuId(), 1)), null))
                .path("id").asText();
        MvcResult valid = mockMvc.perform(completeRequest(validSession, Map.of(
                        "buyer", buyer(null, null, null, uniquePhone()),
                        "shipping_address", Map.of(
                                "recipient", "张三",
                                "phone", "13900001234",
                                "address", "浙江省杭州市西湖区文三路 100 号")),
                newKey())).andReturn();
        assertThat(valid.getResponse().getStatus()).isEqualTo(200);
        String validOrderId = body(valid).path("order").path("id").asText();

        jdbcTemplate.update(
                "update simpleshop_order set status = 'PREPARED' where id in (?, ?)",
                placeholderOrderId, validOrderId);
        flushAndClear();

        assertThatThrownBy(() -> sellerOrders.ship(
                placeholderOrderId, new ShipLogisticsRequest("顺丰", "SF-PLACEHOLDER", null)))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ADDRESS_REQUIRED);
                    assertThat(ex.getMessage()).contains("valid shipping address");
                });
        flushAndClear();
        assertThat(queryString(
                "select status from simpleshop_order where id = ?", placeholderOrderId))
                .isEqualTo("PREPARED");

        sellerOrders.ship(
                validOrderId, new ShipLogisticsRequest("顺丰", "SF-VALID", null));
        flushAndClear();
        assertThat(queryString("select status from simpleshop_order where id = ?", validOrderId))
                .isEqualTo("SHIPPED");
    }

    @Test
    @DisplayName("幂等 key 作用域为商户级：同一把 key 用在两个不同 POST 接口互不干扰")
    void idempotencyKeyScopedPerEndpoint() throws Exception {
        authorize();
        SkuFixture sku = addSku("商品-", null, "12.34", 5);
        String sharedKey = newKey();

        MvcResult cart = mockMvc.perform(authorized(post("/api/agent/carts"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .header("Idempotency-Key", sharedKey))
                .andReturn();
        MvcResult checkout = mockMvc.perform(createRequest(
                        createBody(List.of(line(sku.skuId(), 1)), null), sharedKey))
                .andReturn();

        assertThat(cart.getResponse().getStatus()).isEqualTo(201);
        assertThat(checkout.getResponse().getStatus()).isEqualTo(201);
        assertThat(checkout.getResponse().getHeader("Idempotent-Replayed")).isNull();
    }

    private void assertCompleteError(
            String sessionId, Object body, int status, String param) throws Exception {
        assertError(mockMvc.perform(completeRequest(sessionId, body, newKey())).andReturn(),
                status, "invalid_request", "INVALID_PARAMS", param);
    }

    private void authorize() {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");
    }

    private String newKey() {
        return unique("key-");
    }

    private String addSkuWithId(String skuId, String price, int stock) {
        String name = unique("商品-");
        GoodsSpu spu = goodsSpus.saveAndFlush(GoodsSpu.publish(name, createCategory()));
        spu.applyContent("描述", List.of(), name);
        goodsSpus.saveAndFlush(spu);
        insertSku(spu.getId(), skuId, new BigDecimal(price), Math.max(stock, 1));
        if (stock == 0) {
            jdbcTemplate.update(
                    "update simpleshop_goods_stock set available = 0 where fk_sku_id = ?", skuId);
        }
        flushAndClear();
        return skuId;
    }

    private SkuFixture addSku(String prefix, String specText, String price, int stock) {
        String name = unique(prefix);
        GoodsSpu spu = goodsSpus.saveAndFlush(GoodsSpu.publish(name, createCategory()));
        spu.applyContent("描述", List.of(), name);
        goodsSpus.saveAndFlush(spu);
        // SkuStock.initialize 要求初始库存 >= 1；要造零库存就落库后再把可用量改成 0。
        GoodsSku sku = insertSku(
                spu.getId(), unique("SKU-"), new BigDecimal(price), Math.max(stock, 1));
        if (stock == 0) {
            jdbcTemplate.update("update simpleshop_goods_stock set available = 0 where fk_sku_id = ?",
                    sku.getId());
        }
        if (specText != null) {
            jdbcTemplate.update("update simpleshop_goods_sku set spec_text = ? where id = ?",
                    specText, sku.getId());
        }
        flushAndClear();
        return new SkuFixture(spu.getId(), sku.getId(), name);
    }

    private static Map<String, Object> line(String skuId, int quantity) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("id", skuId);
        line.put("quantity", quantity);
        return line;
    }

    private static Map<String, Object> buyer(String id, String name) {
        return buyer(id, name, null, null);
    }

    private static Map<String, Object> buyer(String id, String name, String email, String phone) {
        Map<String, Object> buyer = new LinkedHashMap<>();
        if (id != null) {
            buyer.put("id", id);
        }
        if (name != null) {
            buyer.put("name", name);
        }
        if (email != null) {
            buyer.put("email", email);
        }
        if (phone != null) {
            buyer.put("phone", phone);
        }
        return buyer;
    }

    private static String uniquePhone() {
        return "138" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100000000L));
    }

    private MockHttpServletRequestBuilder completeWithPhone(String sessionId, String key)
            throws Exception {
        return completeRequest(sessionId, Map.of("buyer", buyer(null, null, null, uniquePhone())), key);
    }

    private static Map<String, Object> createBody(
            List<Map<String, Object>> lineItems, Map<String, Object> buyer) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("line_items", lineItems);
        if (buyer != null) {
            body.put("buyer", buyer);
        }
        return body;
    }

    private MockHttpServletRequestBuilder createRequest(Object body, String idempotencyKey)
            throws Exception {
        return withIdempotency(authorized(post("/api/agent/checkout_sessions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))), idempotencyKey);
    }

    private MockHttpServletRequestBuilder updateRequest(
            String sessionId, Object body, String idempotencyKey) throws Exception {
        return withIdempotency(authorized(post("/api/agent/checkout_sessions/{id}", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))), idempotencyKey);
    }

    private MockHttpServletRequestBuilder getRequest(String sessionId) {
        return authorized(get("/api/agent/checkout_sessions/{id}", sessionId));
    }

    private MockHttpServletRequestBuilder completeRequest(
            String sessionId, Object body, String idempotencyKey) throws Exception {
        MockHttpServletRequestBuilder request = authorized(
                post("/api/agent/checkout_sessions/{id}/complete", sessionId));
        if (body != null) {
            request = request.contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body));
        }
        return withIdempotency(request, idempotencyKey);
    }

    private MockHttpServletRequestBuilder cancelRequest(String sessionId, String idempotencyKey) {
        return withIdempotency(
                authorized(post("/api/agent/checkout_sessions/{id}/cancel", sessionId)),
                idempotencyKey);
    }

    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + RAW_KEY)
                .header("API-Version", VERSION);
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
        List<String> keys = new ArrayList<>();
        body.fieldNames().forEachRemaining(keys::add);
        assertThat(keys).isSubsetOf("type", "code", "message", "param");
        if (param != null) {
            assertThat(body.path("param").asText()).isEqualTo(param);
        }
    }

    private void assertError(
            MockHttpServletRequestBuilder request, int httpStatus, String type, String code,
            String param) throws Exception {
        assertError(mockMvc.perform(request).andReturn(), httpStatus, type, code, param);
    }

    private void assertOrderExists(MvcResult result, String sessionId, String orderId)
            throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(result.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        JsonNode body = body(result);
        assertThat(body.path("type").asText()).isEqualTo("request_not_idempotent");
        assertThat(body.path("code").asText()).isEqualTo("ORDER_ALREADY_EXISTS");
        assertThat(body.path("message").asText()).contains(orderId);
        assertThat(body.has("param")).isFalse();
        assertThat(body.has("data")).isFalse();
        assertThat(body.size()).isEqualTo(4);
        JsonNode order = body.path("order");
        assertThat(order.path("id").asText()).isEqualTo(orderId);
        assertThat(order.path("checkout_session_id").asText()).isEqualTo(sessionId);
        assertThat(order.path("permalink_url").asText())
                .isEqualTo(BASE_URL + "/orders/" + orderId);
        assertThat(order.size()).isEqualTo(3);
    }

    private void assertBadCreate(Object body, String param) throws Exception {
        assertError(mockMvc.perform(createRequest(body, newKey())).andReturn(),
                400, "invalid_request", "INVALID_PARAMS", param);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String queryString(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int stockOf(String skuId) {
        Integer value = jdbcTemplate.queryForObject(
                "select available from simpleshop_goods_stock where fk_sku_id = ?",
                Integer.class, skuId);
        return value == null ? 0 : value;
    }

    private static JsonNode lineOf(JsonNode session, String skuId) {
        for (JsonNode line : session.path("line_items")) {
            if (skuId.equals(line.path("id").asText())) {
                return line;
            }
        }
        throw new AssertionError("line not in session: " + skuId);
    }

    private static int indexOfLine(JsonNode session, String skuId) {
        int index = 0;
        for (JsonNode line : session.path("line_items")) {
            if (skuId.equals(line.path("id").asText())) {
                return index;
            }
            index++;
        }
        throw new AssertionError("line not in session: " + skuId);
    }

    private record SkuFixture(String spuId, String skuId, String name) {
    }
}
