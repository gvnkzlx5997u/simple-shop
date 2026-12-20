package com.simpleshop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;

import com.simpleshop.testing.ApiTestBase;

class OpenApiTest extends ApiTestBase {

    @Test
    @DisplayName("springdoc 生成 OpenAPI，覆盖全部已实现接口，且不含已下线端点")
    void exposesImplementedEndpoints() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        JsonNode document = objectMapper.readTree(body);

        // 端点数量与 simple-shop-doc/阶段五/openapi.json 的快照一致；增删端点时同步改这里与快照
        assertThat(document.path("paths").size()).isEqualTo(55);
        assertThat(document.path("components").path("schemas").path("OrderData")
                .path("properties").has("pay_deadline")).isTrue();
        assertThat(document.path("components").path("schemas").path("OrderData")
                .path("properties").has("refunded_amount")).isTrue();
        assertThat(document.path("components").path("schemas").path("AftersaleData")
                .path("properties").has("aftersale_no")).isTrue();
        assertThat(document.path("components").path("schemas").path("GoodsDetailData")
                .path("properties").has("skus")).isTrue();
        assertThat(document.path("components").path("schemas").path("GoodsDetailData")
                .path("properties").has("price_min")).isTrue();
        assertThat(document.path("components").path("schemas").path("PlaceOrderItemRequest")
                .path("properties").has("sku_id")).isTrue();
        assertThat(document.path("components").path("schemas").path("UpdateOrderAddressRequest")
                .path("properties").has("address_id")).isTrue();
        assertThat(document.path("components").path("schemas").path("OrderAddressData")
                .path("properties").has("receiver_address")).isTrue();
        // v2.1.2：款级定制描述/售后政策与发布后编辑操作
        assertThat(document.path("components").path("schemas").path("GoodsDetailData")
                .path("properties").has("customization_description")).isTrue();
        assertThat(document.path("components").path("schemas").path("GoodsDetailData")
                .path("properties").has("aftersale_policy")).isTrue();
        assertThat(document.path("components").path("schemas").path("GoodsUpdateRequest")
                .path("properties").has("customization_description")).isTrue();
        assertThat(document.path("paths").path("/api/seller/goods/{id}").has("put")).isTrue();
        assertThat(body).contains(
                // 公共
                "/api/public/health",
                "/api/public/categories",
                "/api/public/goods",
                // 账号
                "/api/buyer/auth/register",
                "/api/buyer/auth/session",
                "/api/buyer/auth/session/phone-code",
                "/api/buyer/auth/phone-code",
                "/api/buyer/auth/password",
                "/api/buyer/auth/password/reset",
                "/api/seller/auth/session",
                "/api/seller/auth/password",
                // 媒体
                "/api/seller/media",
                // 类别
                "/api/seller/categories/l1",
                "/api/seller/categories/l2",
                // 商品
                "/api/seller/goods",
                "/api/seller/goods/{id}/skus/{skuId}/stock",
                "/api/seller/goods/{id}/off-shelf",
                "/api/seller/goods/{id}/category",
                // 客户
                "/api/seller/customers",
                "/api/seller/customers/{id}",
                // 订单
                "/api/buyer/aftersales",
                "/api/buyer/aftersales/{id}",
                "/api/buyer/media",
                "/api/buyer/addresses",
                "/api/buyer/addresses/{id}",
                "/api/buyer/addresses/{id}/default",
                "/api/buyer/orders",
                "/api/buyer/orders/{id}",
                "/api/buyer/orders/{id}/items",
                "/api/buyer/orders/{id}/pay",
                "/api/buyer/orders/{id}/confirm-receipt",
                "/api/buyer/orders/{id}/cancel",
                "/api/buyer/orders/{id}/address",
                "/api/seller/aftersales",
                "/api/seller/aftersales/{id}",
                "/api/seller/orders",
                "/api/seller/orders/{id}",
                "/api/seller/orders/{id}/items",
                "/api/seller/orders/{id}/confirm",
                "/api/seller/orders/{id}/prepare",
                "/api/seller/orders/{id}/ship",
                "/api/seller/orders/{id}/logistics",
                "/api/seller/orders/{id}/cancel",
                // 购物车与收藏
                "/api/buyer/cart",
                "/api/buyer/cart/{skuId}",
                "/api/buyer/cart/move-to-favorites",
                "/api/buyer/favorites",
                "/api/buyer/favorites/{skuId}");

        assertThat(body).doesNotContain(
                // 阶段四：卖家不再有「完成订单」，成交由买家确认收货推进
                "/api/seller/orders/{id}/complete",
                // 阶段四：注册不再收「默认交易地点」
                "default_location",
                "/api/seller/goods/{id}/re-list",
                "/api/buyer/intentions",
                "/api/buyer/history",
                "/api/seller/intentions",
                "/api/seller/history");
    }
}
