package com.simpleshop.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.address.entity.Address;
import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.order.api.AgentReceiver;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderItem;
import com.simpleshop.order.entity.OrderLine;
import com.simpleshop.order.entity.ReceiverSnapshot;
import com.simpleshop.order.enums.OrderStatus;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.testing.ApiTestBase;

/**
 * 买家下单：快照、总额、校验与隔离。
 *
 * <p>与阶段三的差别：下单直接进入待支付，必须带存在且属于自己的收货地址；
 * 状态从六态改成七态后，「下单后是不是待确认」这类断言全部改写。
 */
class BuyerOrderApiTest extends ApiTestBase {

    private static final String PASSWORD = "Buyer@1234";

    @Test
    @DisplayName("下单成功：明细按下单快照落库，总额由服务端算，库存不预占")
    void placesOrderWithSnapshotsAndTotal() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        CategoryL2 category = createCategory();
        GoodsSpu first = createGoods(category);
        GoodsSpu second = createGoods(category);
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));

        MvcResult result = place(token, address.getId(),
                List.of(item(first, 2), item(second, 1)));

        assertApiCode(result, 0);
        JsonNode data = dataOf(result);
        assertThat(data.path("order_no").asText()).matches("SO\\d{14}");
        assertThat(data.path("total_amount").decimalValue())
                .isEqualByComparingTo(new BigDecimal("299.97"));
        assertThat(data.path("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(data.path("pay_deadline").asText()).endsWith("Z");

        Order order = orders.findById(data.path("order_id").asText()).orElseThrow();
        assertThat(order.getReceiverName()).isEqualTo("张三");
        assertThat(order.getReceiverAddress()).isEqualTo("北京市朝阳区某路 1 号");
        assertThat(stockItems.findById(first.getId()).orElseThrow().getAvailable()).isEqualTo(3);

        List<OrderItem> items = orderItems.findByOrder_IdOrderByGoodsNameAscIdAsc(order.getId());
        assertThat(items).hasSize(2);
        assertThat(items).extracting(OrderItem::getSkuId)
                .containsExactlyInAnyOrder(first.getId(), second.getId());
    }

    @Test
    @DisplayName("同一订单内重复商品按参数错误拒绝，不落单")
    void rejectsDuplicateGoods() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));

        // 重复商品属于「调用方把明细拼错了」，按参数错误返回 400 + 50002
        assertApiStatusAndCode(place(token, address.getId(),
                List.of(item(goods, 1), item(goods, 2))), 400, 50002);
        assertThat(orders.count()).isZero();
    }

    @Test
    @DisplayName("商品不存在、已下架、库存不足各自返回业务码，整单不落库")
    void rejectsUnavailableItems() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        CategoryL2 category = createCategory();
        GoodsSpu offShelfGoods = createGoods(category);
        offShelf(offShelfGoods, OffShelfReason.MANUAL);
        GoodsSpu shortStock = createGoods(category);
        setStock(shortStock, 1);
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));

        // 商品不存在是 404 + 20011，不是 200
        assertApiStatusAndCode(
                place(token, address.getId(), List.of(item("G-NOT-EXISTS", 1))), 404, 20011);
        assertApiCode(place(token, address.getId(), List.of(item(offShelfGoods, 1))), 20019);
        assertApiCode(place(token, address.getId(), List.of(item(shortStock, 2))), 20015);
        assertThat(orders.count()).isZero();
    }

    @Test
    @DisplayName("有问题的明细让整单失败：合法明细也不会被受理")
    void rejectsWholeOrder() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        CategoryL2 category = createCategory();
        GoodsSpu available = createGoods(category);
        GoodsSpu offShelfGoods = createGoods(category);
        offShelf(offShelfGoods, OffShelfReason.MANUAL);
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));

        assertApiCode(place(token, address.getId(),
                List.of(item(available, 1), item(offShelfGoods, 1))), 20019);
        assertThat(orders.count()).isZero();
    }

    @Test
    @DisplayName("请求体形状错误走参数校验：空明细、数量 0、缺地址都是 400")
    void validatesRequestShape() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));

        MvcResult emptyItems = mockMvc.perform(post("/api/buyer/orders")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address_id", address.getId(), "items", List.of()))))
                .andReturn();
        assertApiStatusAndCode(emptyItems, 400, 50002);

        MvcResult zeroQuantity = mockMvc.perform(post("/api/buyer/orders")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address_id", address.getId(),
                                "items", List.of(Map.of("sku_id", goods.getId(),
                                        "quantity", 0))))))
                .andReturn();
        assertApiStatusAndCode(zeroQuantity, 400, 50002);

        MvcResult noAddress = mockMvc.perform(post("/api/buyer/orders")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(item(goods, 1))))))
                .andReturn();
        assertApiFieldError(noAddress, "address_id");
    }

    @Test
    @DisplayName("下单必须买家令牌：匿名与卖家令牌都不放行")
    void requiresBuyerSession() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String body = json(Map.of("address_id", address.getId(),
                "items", List.of(item(goods, 1))));

        mockMvc.perform(post("/api/buyer/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/buyer/orders")
                        .header("Authorization", bearer(loginSeller("Abcd@1234")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("买家订单列表只返回自己的订单")
    void buyerSeesOnlyOwnOrders() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        String orderId = dataOf(place(token, address.getId(), List.of(item(goods, 1))))
                .path("order_id").asText();

        BuyerAccount other = createBuyer();
        String otherToken = bearer(loginBuyer(other.getUsername(), PASSWORD));
        Address otherAddress = createAddress(other);
        place(otherToken, otherAddress.getId(), List.of(item(goods, 1)));

        JsonNode mine = dataOf(mockMvc.perform(get("/api/buyer/orders")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(mine.path("total").asLong()).isEqualTo(1);
        assertThat(mine.path("items").get(0).path("order_id").asText()).isEqualTo(orderId);
        assertThat(mine.path("items").get(0).path("status").asText())
                .isEqualTo(OrderStatus.PENDING_PAYMENT.name());
    }

    @Test
    @DisplayName("未发货待支付订单可改地址：返回新快照、落库并反映到详情，状态与金额不动")
    void updatesAddressBeforeShip() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address first = createAddress(buyer);
        Address second = createExtraAddress(buyer, "李四", "13900002222", "上海市浦东新区某路 2 号");
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        String orderId = dataOf(place(token, first.getId(), List.of(item(goods, 1))))
                .path("order_id").asText();

        MvcResult result = updateAddress(token, orderId, second.getId());

        assertApiCode(result, 0);
        JsonNode data = dataOf(result);
        assertThat(data.path("order_id").asText()).isEqualTo(orderId);
        assertThat(data.path("receiver_name").asText()).isEqualTo("李四");
        assertThat(data.path("receiver_phone").asText()).isEqualTo("13900002222");
        assertThat(data.path("receiver_address").asText()).isEqualTo("上海市浦东新区某路 2 号");
        assertThat(data.path("update_at").asText()).endsWith("Z");

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                select status, receiver_name, receiver_phone, receiver_address, total_amount
                from simpleshop_order where id = ?
                """, orderId);
        assertThat(row.get("status")).isEqualTo("PENDING_PAYMENT");
        assertThat(row.get("receiver_name")).isEqualTo("李四");
        assertThat(row.get("receiver_phone")).isEqualTo("13900002222");
        assertThat(row.get("receiver_address")).isEqualTo("上海市浦东新区某路 2 号");
        assertThat((BigDecimal) row.get("total_amount"))
                .isEqualByComparingTo(new BigDecimal("99.99"));

        JsonNode detail = dataOf(mockMvc.perform(get("/api/buyer/orders/" + orderId)
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(detail.path("receiver_address").asText()).isEqualTo("上海市浦东新区某路 2 号");
    }

    @Test
    @DisplayName("已支付、已确认、备货完成三种未发货状态都能改地址")
    void updatesAddressInUnshippedStates() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Address target = createExtraAddress(buyer, "王五", "13700003333", "广州市天河区某路 3 号");

        for (OrderStatus advanceTo : List.of(
                OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                OrderStatus.CONFIRMED, OrderStatus.PREPARED)) {
            Order order = createOrder(buyer, goods, 1);
            advanceUnshipped(order, advanceTo);
            orders.saveAndFlush(order);

            assertApiCode(updateAddress(token, order.getId(), target.getId()), 0);
            assertThat(jdbcTemplate.queryForObject(
                    "select receiver_name from simpleshop_order where id = ?",
                    String.class, order.getId())).isEqualTo("王五");
            assertThat(jdbcTemplate.queryForObject(
                    "select status from simpleshop_order where id = ?",
                    String.class, order.getId())).isEqualTo(advanceTo.name());
        }
    }

    @Test
    @DisplayName("已发货、交易完成、已取消的订单不能改地址：返回 60002 且快照不变")
    void rejectsAddressChangeAfterShip() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Address target = createExtraAddress(buyer, "王五", "13700003333", "广州市天河区某路 3 号");

        for (OrderStatus end : List.of(
                OrderStatus.SHIPPED, OrderStatus.COMPLETED, OrderStatus.CANCELED)) {
            Order order = createOrder(buyer, goods, 1);
            advanceToEnd(order, end);
            orders.saveAndFlush(order);

            assertApiCode(updateAddress(token, order.getId(), target.getId()), 60002);
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "select receiver_name, receiver_address from simpleshop_order where id = ?",
                    order.getId());
            assertThat(row.get("receiver_name")).isEqualTo("张三");
            assertThat(row.get("receiver_address")).isEqualTo("北京市朝阳区某路 1 号");
        }
    }

    @Test
    @DisplayName("改地址的归属与参数边界：他人订单 60001、他人或不存在地址 80004、缺字段 400")
    void rejectsForeignOrderOrAddress() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address mine = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Order order = createOrder(buyer, goods, 1);
        orders.saveAndFlush(order);

        BuyerAccount other = createBuyer();
        Address otherAddress = createAddress(other);
        String otherToken = bearer(loginBuyer(other.getUsername(), PASSWORD));

        // 他人订单按不存在处理
        assertApiStatusAndCode(
                updateAddress(otherToken, order.getId(), mine.getId()), 404, 60001);
        // 自己的订单选了别人的地址或不存在地址，一律 80004
        assertApiCode(updateAddress(token, order.getId(), otherAddress.getId()), 80004);
        assertApiCode(updateAddress(token, order.getId(), "AD-NOT-EXISTS"), 80004);

        MvcResult missing = mockMvc.perform(put("/api/buyer/orders/" + order.getId() + "/address")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andReturn();
        assertApiFieldError(missing, "address_id");

        assertThat(jdbcTemplate.queryForObject(
                "select receiver_name from simpleshop_order where id = ?",
                String.class, order.getId())).isEqualTo("张三");
        mockMvc.perform(put("/api/buyer/orders/" + order.getId() + "/address")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address_id", mine.getId()))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/buyer/orders/" + order.getId() + "/address")
                        .header("Authorization", bearer(loginSeller("Abcd@1234")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address_id", mine.getId()))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("占位地址可被补成有效地址：改后 hasValidShippingAddress 变为 true")
    void replacesPendingAddress() throws Exception {
        BuyerAccount buyer = createBuyer();
        Address address = createAddress(buyer);
        GoodsSpu goods = createGoods(createCategory());
        String token = bearer(loginBuyer(buyer.getUsername(), PASSWORD));
        Order order = Order.placeForAgent(
                "SO20261217000001",
                buyer.getId(),
                new ReceiverSnapshot("顾客", "13800001234", AgentReceiver.PENDING_ADDRESS),
                List.of(new OrderLine(
                        goods.getId(), goods.getName(), "", new BigDecimal("99.99"), 1)),
                "cs_test_placeholder_address",
                "buyer-01");
        orders.saveAndFlush(order);
        assertThat(order.hasValidShippingAddress()).isFalse();

        assertApiCode(updateAddress(token, order.getId(), address.getId()), 0);

        Order updated = orders.findById(order.getId()).orElseThrow();
        assertThat(updated.hasValidShippingAddress()).isTrue();
        assertThat(updated.getReceiverName()).isEqualTo("张三");
        assertThat(updated.getReceiverAddress()).isEqualTo("北京市朝阳区某路 1 号");
    }

    private MvcResult updateAddress(String token, String orderId, String addressId)
            throws Exception {
        return mockMvc.perform(put("/api/buyer/orders/" + orderId + "/address")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address_id", addressId))))
                .andReturn();
    }

    private Address createExtraAddress(
            BuyerAccount buyer, String name, String phone, String detail) {
        return addresses.saveAndFlush(Address.create(buyer.getId(), name, phone, detail, false));
    }

    /** 把夹具订单推进到未发货的某个状态；调用方负责 saveAndFlush。 */
    private static void advanceUnshipped(Order order, OrderStatus target) {
        if (target == OrderStatus.PENDING_PAYMENT) return;
        order.pay(PaymentChannel.WECHAT, DatabaseTimeProvider.utcNow());
        if (target == OrderStatus.PAID) return;
        order.confirm();
        if (target == OrderStatus.CONFIRMED) return;
        order.prepare();
    }

    /** 把夹具订单推进到发货后或取消终态。 */
    private static void advanceToEnd(Order order, OrderStatus target) {
        if (target == OrderStatus.CANCELED) {
            order.cancelByBuyer();
            return;
        }
        advanceUnshipped(order, OrderStatus.PREPARED);
        order.ship("顺丰", "SF123", null);
        if (target == OrderStatus.COMPLETED) {
            order.confirmReceipt();
        }
    }

    private MvcResult place(String token, String addressId, List<Map<String, Object>> items)
            throws Exception {
        return mockMvc.perform(post("/api/buyer/orders")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address_id", addressId, "items", items))))
                .andReturn();
    }

    private static Map<String, Object> item(GoodsSpu goods, int quantity) {
        return Map.of("sku_id", goods.getId(), "quantity", quantity);
    }

    private static Map<String, Object> item(String goodsId, int quantity) {
        return Map.of("sku_id", goodsId, "quantity", quantity);
    }
}
