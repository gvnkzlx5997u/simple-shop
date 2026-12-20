package com.simpleshop.agent.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.aftersale.entity.Aftersale;
import com.simpleshop.aftersale.enums.AftersaleResult;
import com.simpleshop.aftersale.repository.AftersaleRepository;
import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.common.auth.InternalAgentTokenFilter;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderItem;
import com.simpleshop.order.entity.OrderLine;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 商家智能体的订单/售后工具数据面：只按订单号查、只查 {@code source = AGENT}、字段白名单。
 *
 * <p>chat 请求没有买家身份，订单号又是连号可枚举的；这里守住「查不到别人的 Web 订单」
 * 与「响应里没有收货人信息/买家标识」，并验证一单多条售后按列表返回。
 */
class AgentOrderToolApiTest extends DataLayerTestBase {

    private static final String TOKEN = "internal-tool-test-token";

    @DynamicPropertySource
    static void toolToken(DynamicPropertyRegistry registry) {
        registry.add("simple-shop.agent.internal-token", () -> TOKEN);
    }

    @Autowired
    private AftersaleRepository aftersales;

    @Test
    @DisplayName("服务间 token 缺失或错误都 401；订单与售后查询都要带对 token")
    void requiresInternalToken() throws Exception {
        Fixture fixture = fixture();

        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}", fixture.agentOrderNo()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}", fixture.agentOrderNo())
                        .header(InternalAgentTokenFilter.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}/aftersale",
                        fixture.agentOrderNo()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}", fixture.agentOrderNo())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("按订单号回白名单字段；Web 订单与不存在同样 404；不含收货人信息")
    void returnsAgentOrderAndHidesOthers() throws Exception {
        Fixture fixture = fixture();

        MvcResult result = mockMvc.perform(
                        get("/api/internal/agent-tools/orders/{orderNo}", fixture.agentOrderNo())
                                .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_no").value(fixture.agentOrderNo()))
                .andExpect(jsonPath("$.status").value("SHIPPED"))
                .andExpect(jsonPath("$.status_label").value("已发货"))
                .andExpect(jsonPath("$.total_amount_cents").value(8990))
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andExpect(jsonPath("$.paid_at").isNotEmpty())
                .andExpect(jsonPath("$.carrier").value("顺丰速运"))
                .andExpect(jsonPath("$.tracking_no").value("SF123456"))
                .andExpect(jsonPath("$.logistics_remark").value("加急"))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        Map<String, JsonNode> items = new HashMap<>();
        for (JsonNode item : body.path("items")) {
            items.put(item.path("goods_name").asText(), item);
        }
        JsonNode cup = items.get(fixture.cupName());
        assertThat(cup).isNotNull();
        assertThat(cup.path("sku_spec").asText()).isEqualTo("雾蓝 / 500ml");
        assertThat(cup.path("product_id").asText()).isEqualTo(fixture.cupId());
        assertThat(cup.path("quantity").asInt()).isEqualTo(1);
        assertThat(cup.path("unit_price_cents").asInt()).isEqualTo(6990);
        assertThat(cup.path("subtotal_cents").asInt()).isEqualTo(6990);
        JsonNode box = items.get(fixture.boxName());
        assertThat(box).isNotNull();
        assertThat(box.path("product_id").asText()).isEqualTo(fixture.boxId());
        assertThat(box.path("quantity").asInt()).isEqualTo(2);
        assertThat(box.path("unit_price_cents").asInt()).isEqualTo(1000);
        assertThat(box.path("subtotal_cents").asInt()).isEqualTo(2000);

        // 白名单：响应里没有收货人、买家、会话或订单内部 id
        String raw = result.getResponse().getContentAsString();
        assertThat(raw)
                .doesNotContain("13800000000")
                .doesNotContain("北京市朝阳区某路 1 号")
                .doesNotContain("张三")
                .doesNotContain(fixture.buyerId())
                .doesNotContain("platform-buyer-1")
                .doesNotContain("cs-agent-1");
        assertThat(body.has("order_id")).isFalse();
        assertThat(body.has("buyer_id")).isFalse();
        assertThat(body.has("receiver_name")).isFalse();

        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}", fixture.webOrderNo())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("invalid_request"))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}", "SO9999999999999999")
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}", "S".repeat(33))
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMS"))
                .andExpect(jsonPath("$.param").value("orderNo"));
    }

    @Test
    @DisplayName("售后按订单返回多条列表；无售后为空数组；Web 订单 404")
    void listsAftersalesForAgentOrder() throws Exception {
        Fixture fixture = fixture();

        MvcResult result = mockMvc.perform(
                        get("/api/internal/agent-tools/orders/{orderNo}/aftersale",
                                fixture.agentOrderNo())
                                .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_no").value(fixture.agentOrderNo()))
                .andExpect(jsonPath("$.aftersales.length()").value(2))
                .andReturn();

        JsonNode rows = objectMapper.readTree(result.getResponse().getContentAsByteArray())
                .path("aftersales");
        Map<String, JsonNode> byNo = new HashMap<>();
        for (JsonNode row : rows) {
            byNo.put(row.path("aftersale_no").asText(), row);
        }

        JsonNode refunded = byNo.get(fixture.refundedAftersaleNo());
        assertThat(refunded).isNotNull();
        assertThat(refunded.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(refunded.path("status_label").asText()).isEqualTo("已完成");
        assertThat(refunded.path("result").asText()).isEqualTo("REFUND_ONLY");
        assertThat(refunded.path("result_label").asText()).isEqualTo("仅退款");
        assertThat(refunded.path("refund_amount_cents").asInt()).isEqualTo(6990);
        assertThat(refunded.path("refunded_at").asText()).isNotBlank();
        assertThat(refunded.path("created_at").asText()).isNotBlank();
        assertThat(refunded.path("item_index").asInt()).isBetween(1, 2);
        assertThat(refunded.path("product_id").asText()).isEqualTo(fixture.cupId());
        assertThat(refunded.path("goods_name").asText()).isEqualTo(fixture.cupName());
        assertThat(refunded.path("sku_spec").asText()).isEqualTo("雾蓝 / 500ml");
        assertThat(refunded.has("order_item_id")).isFalse();

        JsonNode pending = byNo.get(fixture.pendingAftersaleNo());
        assertThat(pending).isNotNull();
        assertThat(pending.path("status").asText()).isEqualTo("PENDING");
        assertThat(pending.path("status_label").asText()).isEqualTo("待处理");
        assertThat(pending.path("item_index").asInt()).isBetween(1, 2);
        assertThat(pending.path("item_index").asInt())
                .isNotEqualTo(refunded.path("item_index").asInt());
        assertThat(pending.path("product_id").asText()).isEqualTo(fixture.boxId());
        assertThat(pending.path("goods_name").asText()).isEqualTo(fixture.boxName());
        assertThat(pending.path("result").isMissingNode() || pending.path("result").isNull())
                .isTrue();
        assertThat(pending.path("refund_amount_cents").isMissingNode()
                || pending.path("refund_amount_cents").isNull()).isTrue();
        assertThat(pending.path("refunded_at").isMissingNode()
                || pending.path("refunded_at").isNull()).isTrue();

        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}/aftersale",
                        fixture.bareAgentOrderNo())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order_no").value(fixture.bareAgentOrderNo()))
                .andExpect(jsonPath("$.aftersales.length()").value(0));
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}/aftersale",
                        fixture.webOrderNo())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/internal/agent-tools/orders/{orderNo}/aftersale",
                        "SO9999999999999999")
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound());
    }

    private Fixture fixture() {
        CategoryL2 category = createCategory();
        GoodsSpu cup = createGoods(category);
        GoodsSpu box = createGoods(category);
        BuyerAccount buyer = createBuyer();

        Order agent = Order.placeForAgent(
                orderNoGenerator.next(),
                buyer.getId(),
                receiver(),
                List.of(
                        new OrderLine(cup.getId(), cup.getName(), "雾蓝 / 500ml",
                                new BigDecimal("69.90"), 1),
                        new OrderLine(box.getId(), box.getName(), "白色",
                                new BigDecimal("10.00"), 2)),
                "cs-agent-1",
                "platform-buyer-1");
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        agent.pay(PaymentChannel.ALIPAY, now);
        agent.confirm();
        agent.prepare();
        agent.ship("顺丰速运", "SF123456", "加急");
        orders.saveAndFlush(agent);

        Order web = Order.place(
                orderNoGenerator.next(),
                buyer.getId(),
                receiver(),
                List.of(new OrderLine(cup.getId(), cup.getName(), "", DEFAULT_PRICE, 1)));
        orders.saveAndFlush(web);

        Order bare = Order.placeForAgent(
                orderNoGenerator.next(),
                buyer.getId(),
                receiver(),
                List.of(new OrderLine(cup.getId(), cup.getName(), "",
                        new BigDecimal("69.90"), 1)),
                "cs-agent-2",
                "platform-buyer-2");
        orders.saveAndFlush(bare);
        flushAndClear();

        List<OrderItem> items = orderItems.findByOrder_IdOrderByGoodsNameAscIdAsc(agent.getId());
        OrderItem cupItem = items.stream()
                .filter(item -> item.getGoodsName().equals(cup.getName()))
                .findFirst()
                .orElseThrow();
        OrderItem boxItem = items.stream()
                .filter(item -> item.getGoodsName().equals(box.getName()))
                .findFirst()
                .orElseThrow();

        Aftersale refunded = Aftersale.apply(
                "AS-R-20261217A",
                agent.getId(),
                cupItem.getId(),
                buyer.getId(),
                "颜色不符",
                "收到的颜色和页面不一致");
        refunded.complete(
                AftersaleResult.REFUND_ONLY,
                new BigDecimal("69.90"),
                now.plusHours(2));
        Aftersale pending = Aftersale.apply(
                "AS-P-20261217B",
                agent.getId(),
                boxItem.getId(),
                buyer.getId(),
                "想换货",
                "尺寸不合适");
        aftersales.saveAllAndFlush(List.of(refunded, pending));
        flushAndClear();

        return new Fixture(
                buyer.getId(),
                cup.getName(),
                cup.getId(),
                box.getName(),
                box.getId(),
                agent.getOrderNo(),
                web.getOrderNo(),
                bare.getOrderNo(),
                refunded.getAftersaleNo(),
                pending.getAftersaleNo());
    }

    private record Fixture(
            String buyerId,
            String cupName,
            String cupId,
            String boxName,
            String boxId,
            String agentOrderNo,
            String webOrderNo,
            String bareAgentOrderNo,
            String refundedAftersaleNo,
            String pendingAftersaleNo) {
    }
}
