package com.simpleshop.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import com.simpleshop.common.auth.AgentKeyStore;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.inventory.entity.SkuStock;
import com.simpleshop.testing.DataLayerTestBase;

/**
 * 智能体出站 URL 绝对化：feed 的图片与 Cart 的 continue_url 补上公网前缀。
 *
 * <p>单独一个上下文：{@code PublicUrlBuilder} 在构造时读配置，不能在一个已启动的上下文里改。
 */
@TestPropertySource(properties = "simple-shop.public-base-url=http://cdn.test")
class AgentPublicUrlTest extends DataLayerTestBase {

    private static final String RAW_KEY = "sk_live_feed_url_test_0123456789";

    @Autowired
    private AgentKeyStore agentKeys;

    @Test
    @DisplayName("配置公网前缀后 images[] 全是可直取的绝对地址，库内不变")
    void absolutizesImages() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");
        GoodsSku sku = seedSku();

        MvcResult result = mockMvc.perform(get("/api/agent/feed")
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", "2026-11-19"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode product = objectMapper
                .readTree(result.getResponse().getContentAsByteArray())
                .path("products").get(0);

        assertThat(product.path("images").get(0).asText())
                .isEqualTo("http://cdn.test/media/goods/a.png");
        // 库内仍是相对路径：绝对化只发生在出站 DTO
        assertThat(goodsSkus.findById(sku.getId()).orElseThrow().getImageUrl())
                .isEqualTo("/media/goods/a.png");
    }

    @Test
    @DisplayName("配置公网前缀后购物车的 continue_url 也是绝对地址")
    void absolutizesCartLink() throws Exception {
        agentKeys.ensureBootstrapKey(RAW_KEY, "platform");
        GoodsSku sku = seedSku();

        MvcResult result = mockMvc.perform(post("/api/agent/carts")
                        .header("Authorization", "Bearer " + RAW_KEY)
                        .header("API-Version", "2026-11-19")
                        .header("Idempotency-Key", unique("key-"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "line_items",
                                List.of(Map.of("id", sku.getId(), "quantity", 1))))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode cart = objectMapper.readTree(result.getResponse().getContentAsByteArray());

        assertThat(cart.path("continue_url").asText())
                .isEqualTo("http://cdn.test/cart/" + cart.path("id").asText());
    }

    private GoodsSku seedSku() {
        GoodsSpu spu = GoodsSpu.publish(unique("带图商品"), createCategory());
        spu.applyContent("描述", List.of(), "带图商品");
        goodsSpus.saveAndFlush(spu);
        GoodsSku sku = goodsSkus.saveAndFlush(GoodsSku.create(
                spu, null, new BigDecimal("9.90"), List.of(), "", "/media/goods/a.png", 1));
        stockItems.saveAndFlush(SkuStock.initialize(sku.getId(), 2));
        return sku;
    }
}
