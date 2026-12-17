package com.simpleshop.agent.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.support.SpecItem;
import com.simpleshop.inventory.entity.SkuStock;
import com.simpleshop.common.auth.AgentKeyStore;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * {@code GET /api/agent/feed} 的接口契约：鉴权、版本头、分页边界与按变体展开。
 *
 * <p>这里断言的是协议形状（裸对象、整数分、绝对/相对图片、合并后的属性），
 * 单条映射规则由 {@link AgentFeedServiceTest} 覆盖，不去重。
 */
class AgentFeedApiTest extends DataLayerTestBase {

    private static final String RAW_KEY = "sk_live_feed_api_test_0123456789";
    private static final String VERSION = "2026-11-19";

    @Autowired
    private AgentKeyStore agentKeys;

    @Test
    @DisplayName("无密钥：401 + 协议错误对象，不带存量外壳")
    void requiresAgentKey() throws Exception {
        mockMvc.perform(get("/api/agent/feed"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("invalid_request"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("有密钥缺版本头：400 且 param 指向 API-Version")
    void requiresApiVersion() throws Exception {
        authorize();

        mockMvc.perform(get("/api/agent/feed").header("Authorization", "Bearer " + RAW_KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMS"))
                .andExpect(jsonPath("$.param").value("$.headers.API-Version"));
    }

    @Test
    @DisplayName("默认分页 1/50；一行一个变体，字段按协议映射")
    void returnsOneRowPerSku() throws Exception {
        authorize();
        CategoryL2 category = createCategory();
        GoodsSpu spu = publish(category,
                "不锈钢保温杯 500ml", "316不锈钢，保温12小时",
                List.of(new SpecItem("材质", "316不锈钢"), new SpecItem("颜色", "白色")));
        GoodsSku black = addSku(spu, "CUP-500-BK", "12.34",
                List.of(new SpecItem("颜色", "黑"), new SpecItem("容量", "500ml")), "黑 / 500ml",
                "/media/goods/2026/12/sku-black.png", 1, 5);
        addImage(spu, "/media/goods/2026/12/main.png", true, 1);
        addImage(spu, "/media/goods/2026/12/detail.png", 2);

        JsonNode body = feed("");

        assertThat(body.path("page").asInt()).isEqualTo(1);
        assertThat(body.path("size").asInt()).isEqualTo(50);
        assertThat(body.path("total").asLong()).isEqualTo(1);

        JsonNode product = body.path("products").get(0);
        assertThat(product.path("id").asText()).isEqualTo(black.getId());
        assertThat(product.path("sku").asText()).isEqualTo("CUP-500-BK");
        assertThat(product.path("name").asText()).isEqualTo("不锈钢保温杯 500ml");
        assertThat(product.path("price").asInt()).isEqualTo(1234);
        assertThat(product.path("stock").asInt()).isEqualTo(5);
        assertThat(product.path("category").asText())
                .isEqualTo(category.getL1().getName() + "/" + category.getName());
        assertThat(product.path("description").asText()).isEqualTo("316不锈钢，保温12小时");
        assertThat(product.path("created_at").asText()).endsWith("Z");
        // 变体主图在前，其后是款图集
        assertThat(product.path("images")).hasSize(3);
        assertThat(product.path("images").get(0).asText())
                .isEqualTo("/media/goods/2026/12/sku-black.png");
        assertThat(product.path("images").get(1).asText())
                .isEqualTo("/media/goods/2026/12/main.png");
        // 规格在前、款属性补位，同 key 以规格为准
        assertThat(product.path("attributes").path("颜色").asText()).isEqualTo("黑");
        assertThat(product.path("attributes").path("容量").asText()).isEqualTo("500ml");
        assertThat(product.path("attributes").path("材质").asText()).isEqualTo("316不锈钢");
    }

    @Test
    @DisplayName("同款多变体各占一行：价格、库存、编码互不串")
    void expandsVariants() throws Exception {
        authorize();
        GoodsSpu spu = publish(createCategory(), "多规格杯", "描述", List.of());
        GoodsSku black = addSku(spu, "BK", "89.00",
                List.of(new SpecItem("颜色", "黑")), "黑 / 500ml", null, 1, 5);
        GoodsSku white = addSku(spu, "WH", "99.50",
                List.of(new SpecItem("颜色", "白")), "白 / 500ml", null, 2, 0);

        JsonNode body = feed("");

        assertThat(body.path("total").asLong()).isEqualTo(2);
        JsonNode first = productOf(body, black.getId());
        JsonNode second = productOf(body, white.getId());
        assertThat(first.path("price").asInt()).isEqualTo(8900);
        assertThat(first.path("stock").asInt()).isEqualTo(5);
        assertThat(first.path("sku").asText()).isEqualTo("BK");
        assertThat(second.path("price").asInt()).isEqualTo(9950);
        // 库存 0 的变体照常出现，只是 stock=0
        assertThat(second.path("stock").asInt()).isZero();
    }

    @Test
    @DisplayName("已下架款整款不进 feed")
    void skipsOffShelfGoods() throws Exception {
        authorize();
        CategoryL2 category = createCategory();
        GoodsSpu onSale = publish(category, "在售款", "描述", List.of());
        GoodsSku visible = addSku(onSale, null, "10.00", List.of(), "", null, 1, 2);
        GoodsSpu offShelf = publish(category, "已下架款", "描述", List.of());
        GoodsSku hidden = addSku(offShelf, null, "20.00", List.of(), "", null, 1, 2);
        offShelf(offShelf, OffShelfReason.MANUAL);

        JsonNode body = feed("");

        assertThat(body.path("total").asLong()).isEqualTo(1);
        assertThat(ids(body)).containsExactly(visible.getId());
        assertThat(ids(body)).doesNotContain(hidden.getId());
    }

    @Test
    @DisplayName("翻页稳定：两页无重复、无遗漏，total 是变体行数")
    void pagesWithoutDuplicates() throws Exception {
        authorize();
        CategoryL2 category = createCategory();
        GoodsSpu first = publish(category, "款一", "描述", List.of());
        addSku(first, null, "10.00", List.of(), "", null, 1, 2);
        addSku(first, null, "11.00", List.of(), "", null, 2, 2);
        GoodsSpu second = publish(category, "款二", "描述", List.of());
        addSku(second, null, "12.00", List.of(), "", null, 1, 2);

        JsonNode pageOne = feed("?page=1&size=2");
        JsonNode pageTwo = feed("?page=2&size=2");

        assertThat(pageOne.path("total").asLong()).isEqualTo(3);
        assertThat(pageTwo.path("total").asLong()).isEqualTo(3);
        assertThat(pageOne.path("products")).hasSize(2);
        assertThat(pageTwo.path("products")).hasSize(1);
        List<String> all = new ArrayList<>(ids(pageOne));
        all.addAll(ids(pageTwo));
        assertThat(all).doesNotHaveDuplicates().hasSize(3);
    }

    @Test
    @DisplayName("越界页给空数组；size=100 可用")
    void handlesPagingBoundaries() throws Exception {
        authorize();
        GoodsSpu spu = publish(createCategory(), "只有一款", "描述", List.of());
        addSku(spu, null, "10.00", List.of(), "", null, 1, 2);

        JsonNode beyond = feed("?page=9&size=100");

        assertThat(beyond.path("size").asInt()).isEqualTo(100);
        assertThat(beyond.path("total").asLong()).isEqualTo(1);
        assertThat(beyond.path("products")).isEmpty();
    }

    @Test
    @DisplayName("size>100、page<1、非数字：400 + INVALID_PARAMS + param 指对该参数")
    void rejectsInvalidPaging() throws Exception {
        authorize();

        assertBadRequest("?size=101", "size");
        assertBadRequest("?page=0", "page");
        assertBadRequest("?page=abc", "page");
    }

    private void assertBadRequest(String query, String param) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/agent/feed" + query)
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", VERSION))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("invalid_request"))
                .andExpect(jsonPath("$.code").value("INVALID_PARAMS"))
                .andExpect(jsonPath("$.param").value(param))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andReturn();
        assertThat(result.getResponse().getContentType()).contains("application/json");
    }

    private void authorize() {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");
    }

    private JsonNode feed(String query) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/agent/feed" + query)
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", VERSION))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private GoodsSpu publish(
            CategoryL2 category, String name, String description, List<SpecItem> attributes) {
        GoodsSpu spu = GoodsSpu.publish(name, category);
        spu.applyContent(description, attributes, name + " " + description);
        return goodsSpus.saveAndFlush(spu);
    }

    private GoodsSku addSku(
            GoodsSpu spu, String skuCode, String price, List<SpecItem> specs, String specText,
            String imageUrl, int sortNo, int stock) {
        GoodsSku sku = goodsSkus.saveAndFlush(GoodsSku.create(
                spu, skuCode, new BigDecimal(price), specs, specText, imageUrl, sortNo));
        SkuStock row = SkuStock.initialize(sku.getId(), Math.max(1, stock));
        row.setAvailable(stock);
        stockItems.saveAndFlush(row);
        return sku;
    }

    private void addImage(GoodsSpu spu, String url, boolean main, int sortNo) {
        goodsImages.saveAndFlush(GoodsImage.add(spu, url, main, sortNo));
    }

    private void addImage(GoodsSpu spu, String url, int sortNo) {
        addImage(spu, url, false, sortNo);
    }

    private static List<String> ids(JsonNode body) {
        List<String> ids = new ArrayList<>();
        body.path("products").forEach(product -> ids.add(product.path("id").asText()));
        return ids;
    }

    private static JsonNode productOf(JsonNode body, String skuId) {
        for (JsonNode product : body.path("products")) {
            if (skuId.equals(product.path("id").asText())) {
                return product;
            }
        }
        throw new AssertionError("product not in feed: " + skuId);
    }
}
