package com.simpleshop.agent.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.common.auth.InternalAgentTokenFilter;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.support.SpecItem;
import com.simpleshop.inventory.entity.SkuStock;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 商家智能体工具数据面：按 feed SKU id 读实时规格、同款兄弟变体和只读范围。
 */
class AgentProductSpecToolApiTest extends DataLayerTestBase {

    private static final String TOKEN = "internal-tool-test-token";

    @DynamicPropertySource
    static void toolToken(DynamicPropertyRegistry registry) {
        registry.add("simple-shop.agent.internal-token", () -> TOKEN);
    }

    @Test
    @DisplayName("服务间 token 缺失或错误都 401；正确 token 才可读")
    void requiresInternalToken() throws Exception {
        Fixture fixture = fixture();

        mockMvc.perform(get("/api/internal/agent-tools/products/{id}", fixture.blue.skuId()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/internal/agent-tools/products/{id}", fixture.blue.skuId())
                        .header(InternalAgentTokenFilter.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/internal/agent-tools/products/{id}", fixture.blue.skuId())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("按 feed SKU id 返回当前规格、分价格、库存、款级属性和包含缺货变体的同款列表")
    void returnsLiveSkuAndSiblings() throws Exception {
        Fixture fixture = fixture();

        MvcResult result = mockMvc.perform(get("/api/internal/agent-tools/products/{id}", fixture.blue.skuId())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_id").value(fixture.blue.skuId()))
                .andExpect(jsonPath("$.sku").value("CUP-BLUE-500"))
                .andExpect(jsonPath("$.specs.颜色").value("雾蓝"))
                .andExpect(jsonPath("$.specs.容量").value("500ml"))
                .andExpect(jsonPath("$.attributes.材质").value("316不锈钢"))
                .andExpect(jsonPath("$.price_cents").value(6990))
                .andExpect(jsonPath("$.stock").value(12))
                .andExpect(jsonPath("$.purchasable").value(true))
                .andExpect(jsonPath("$.variants.length()").value(2))
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());
        assertThat(body.path("description").asText()).isEqualTo("316 不锈钢内胆");
        assertThat(body.path("variants").get(0).path("product_id").asText()).isEqualTo(fixture.blue.skuId());
        assertThat(body.path("variants").get(1).path("stock").asInt()).isZero();
        assertThat(body.path("variants").get(1).path("purchasable").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("检索沿用商城关键字匹配并限行；下架或不存在 SKU 404")
    void searchesAndHidesOffShelf() throws Exception {
        Fixture fixture = fixture();

        mockMvc.perform(get("/api/internal/agent-tools/products/search")
                        .param("keyword", "雾蓝")
                        .param("limit", "1")
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].product_id").value(fixture.blue.skuId()));

        GoodsSpu spu = goodsSpus.findById(fixture.spuId()).orElseThrow();
        spu.offShelf(OffShelfReason.MANUAL);
        goodsSpus.saveAndFlush(spu);
        flushAndClear();

        mockMvc.perform(get("/api/internal/agent-tools/products/{id}", fixture.blue.skuId())
                        .header(InternalAgentTokenFilter.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    private Fixture fixture() {
        CategoryL2 category = createCategory();
        GoodsSpu spu = GoodsSpu.publish("轻量随行保温杯", category);
        spu.applyContent(
                "316 不锈钢内胆",
                List.of(new SpecItem("材质", "316不锈钢")),
                "轻量随行保温杯 316不锈钢 雾蓝 奶白 350ml 500ml");
        goodsSpus.saveAndFlush(spu);
        SkuFixture blue = addSku(spu, "CUP-BLUE-500", "69.90",
                List.of(new SpecItem("颜色", "雾蓝"), new SpecItem("容量", "500ml")),
                "雾蓝 / 500ml", "CUP-BLUE-500", 1, 12);
        SkuFixture white = addSku(spu, "CUP-WHITE-500", "69.90",
                List.of(new SpecItem("颜色", "奶白"), new SpecItem("容量", "500ml")),
                "奶白 / 500ml", "CUP-WHITE-500", 2, 0);
        return new Fixture(spu.getId(), blue, white);
    }

    private SkuFixture addSku(
            GoodsSpu spu, String code, String price, List<SpecItem> specs,
            String specText, String skuCode, int sortNo, int stock) {
        GoodsSku sku = goodsSkus.saveAndFlush(GoodsSku.create(
                spu, skuCode, new BigDecimal(price), specs, specText, null, sortNo));
        SkuStock row = SkuStock.initialize(sku.getId(), Math.max(1, stock));
        row.setAvailable(stock);
        stockItems.saveAndFlush(row);
        return new SkuFixture(sku.getId(), skuCode, stock);
    }

    private record Fixture(String spuId, SkuFixture blue, SkuFixture white) {
    }

    private record SkuFixture(String skuId, String code, int stock) {
    }
}
