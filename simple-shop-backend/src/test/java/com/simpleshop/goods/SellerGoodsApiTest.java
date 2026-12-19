package com.simpleshop.goods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.JsonNode;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.GoodsStatus;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.testing.ApiTestBase;

/**
 * 卖家商品接口：一次发布「一款 + N 个变体」、按变体改库存、按款下架与检索。
 */
class SellerGoodsApiTest extends ApiTestBase {

    private static final String SELLER_PASSWORD = "Abcd@1234";

    @Test
    @DisplayName("多规格发布：价格区间、总库存、属性、规格与描述纯文本都返回")
    void publishesMultiSkuProduct() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        String name = unique("保温杯-");
        Map<String, Object> body = multiSkuBody(name, category.getId());
        String mainImage = upload(token, "GOODS_IMAGE", jpeg());
        body.put("main_image", mainImage);

        MvcResult published = publish(token, body);
        assertApiCode(published, 0);
        JsonNode data = data(published);
        String spuId = data.path("id").asText();

        assertThat(data.path("name").asText()).isEqualTo(name);
        assertThat(data.path("price_min").decimalValue()).isEqualByComparingTo("89.00");
        assertThat(data.path("price_max").decimalValue()).isEqualByComparingTo("109.00");
        assertThat(data.path("stock").asInt()).isEqualTo(5);
        assertThat(data.path("sku_count").asInt()).isEqualTo(2);
        assertThat(data.path("purchasable").asBoolean()).isTrue();
        assertThat(data.path("attributes").path("材质").asText()).isEqualTo("316不锈钢");
        assertThat(data.path("description_text").asText()).contains("316 不锈钢");
        assertThat(data.path("main_image_url").asText()).isEqualTo(mainImage);
        assertThat(data.path("status").asText()).isEqualTo("ON_SALE");
        assertThat(data.path("create_at").isNull()).isFalse();
        assertThat(data.path("update_at").isNull()).isFalse();

        JsonNode first = data.path("skus").get(0);
        assertThat(first.path("specs").path("颜色").asText()).isEqualTo("黑");
        assertThat(first.path("specs").path("容量").asText()).isEqualTo("500ml");
        assertThat(first.path("spec_text").asText()).isEqualTo("黑 / 500ml");
        assertThat(first.path("price").decimalValue()).isEqualByComparingTo("89.00");
        assertThat(first.path("stock").asInt()).isEqualTo(3);
        assertThat(first.path("purchasable").asBoolean()).isTrue();
        assertThat(data.path("skus").get(1).path("spec_text").asText()).isEqualTo("白 / 500ml");

        MvcResult publicDetail = mockMvc.perform(get("/api/public/goods/{id}", spuId)).andReturn();
        assertApiCode(publicDetail, 0);
        assertThat(data(publicDetail).path("skus").size()).isEqualTo(2);
        assertThat(data(publicDetail).path("price_min").decimalValue())
                .isEqualByComparingTo("89.00");

        MvcResult byKeyword = mockMvc.perform(get("/api/public/goods").param("keyword", name))
                .andReturn();
        assertApiCode(byKeyword, 0);
        assertThat(data(byKeyword).path("total").asLong()).isEqualTo(1);
        assertThat(data(byKeyword).path("items").get(0).path("id").asText()).isEqualTo(spuId);
        assertThat(data(byKeyword).path("items").get(0).path("sku_count").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("检索命中名称、描述、属性、规格与编码，支持单位与颜色词归一化")
    void searchMatchesAllFields() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        Map<String, Object> body = multiSkuBody(unique("户外水具-"), category.getId());
        body.put("description", List.of(Map.of(
                "type", "TEXT", "text", "316 不锈钢内胆，12 小时保温，适合办公与户外。")));
        publish(token, body);

        assertThat(searchTotal("不锈钢")).isEqualTo(1);
        assertThat(searchTotal("黑色")).isEqualTo(1);
        assertThat(searchTotal("500毫升")).isEqualTo(1);
        assertThat(searchTotal("316 不锈钢")).isEqualTo(1);
        assertThat(searchTotal("12小时 户外")).isEqualTo(1);
        assertThat(searchTotal("CUP-500-BK")).isEqualTo(1);
        assertThat(searchTotal("陶瓷")).isZero();
    }

    @Test
    @DisplayName("发布校验：名称、变体价格、库存、类别与必需描述")
    void rejectsInvalidPublishFields() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();

        assertApiFieldError(publish(token, singleSkuBody("  ", "99.99", 1, category.getId())),
                "name");

        MvcResult zeroPrice = publish(token, singleSkuBody(
                unique("商品-"), "0", 1, category.getId()));
        assertApiStatusAndCode(zeroPrice, 400, 50002);
        assertThat(errorsOf(zeroPrice)).contains("skus[0].price");

        MvcResult zeroStock = publish(token, singleSkuBody(
                unique("商品-"), "99.99", 0, category.getId()));
        assertApiStatusAndCode(zeroStock, 400, 50002);
        assertThat(errorsOf(zeroStock)).contains("skus[0].stock");

        assertApiCode(publish(token, singleSkuBody(
                unique("商品-"), "99.99", 1, category.getL1().getId())), 20002);
        assertApiStatusAndCode(publish(token, singleSkuBody(
                unique("商品-"), "99.99", 1, "C2-not-exist")), 404, 20001);

        Map<String, Object> noDescription = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        noDescription.put("description", List.of());
        assertApiCode(publish(token, noDescription), 20013);

        Map<String, Object> noSkus = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        noSkus.remove("skus");
        assertApiStatusAndCode(publish(token, noSkus), 400, 50002);
        assertThat(errorsOf(publish(token, noSkus))).contains("skus");
    }

    @Test
    @DisplayName("属性与规格校验：重复 key、规格不一致、组合重复、编码重复")
    void validatesAttributesAndSpecs() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();

        Map<String, Object> duplicateAttr = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        duplicateAttr.put("attributes", List.of(
                Map.of("key", "材质", "value", "不锈钢"),
                Map.of("key", "材质", "value", "陶瓷")));
        assertApiCode(publish(token, duplicateAttr), 20028);

        Map<String, Object> multiWithoutSpecs = multiSkuBody(
                unique("商品-"), category.getId());
        multiWithoutSpecs.put("skus", List.of(
                sku("89", 1, "CUP-A", List.of()),
                sku("89", 1, "CUP-B", List.of())));
        assertApiCode(publish(token, multiWithoutSpecs), 20029);

        Map<String, Object> inconsistentKeys = multiSkuBody(
                unique("商品-"), category.getId());
        inconsistentKeys.put("skus", List.of(
                sku("89", 1, "CUP-A", List.of(Map.of("key", "颜色", "value", "黑"))),
                sku("89", 1, "CUP-B", List.of(Map.of("key", "容量", "value", "500ml")))));
        assertApiCode(publish(token, inconsistentKeys), 20029);

        Map<String, Object> duplicateCombination = multiSkuBody(
                unique("商品-"), category.getId());
        duplicateCombination.put("skus", List.of(
                sku("89", 1, "CUP-A", List.of(Map.of("key", "颜色", "value", "黑"))),
                sku("89", 1, "CUP-B", List.of(Map.of("key", "颜色", "value", "黑")))));
        assertApiCode(publish(token, duplicateCombination), 20029);

        Map<String, Object> duplicateCode = multiSkuBody(
                unique("商品-"), category.getId());
        duplicateCode.put("skus", List.of(
                sku("89", 1, "SAME", List.of(Map.of("key", "颜色", "value", "黑"))),
                sku("89", 1, "SAME", List.of(Map.of("key", "颜色", "value", "白")))));
        assertApiCode(publish(token, duplicateCode), 20029);

        // 单变体允许没有规格
        assertApiCode(publish(token, singleSkuBody(
                unique("单规格-"), "10", 1, category.getId())), 0);
    }

    @Test
    @DisplayName("主图、图集规则：无主图禁止图集，图集最多 8 张，URL 不得重复")
    void enforcesImageRules() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();

        String galleryOnly = upload(token, "GOODS_IMAGE", jpeg());
        Map<String, Object> noMain = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        noMain.put("gallery_images", List.of(galleryOnly));
        assertApiCode(publish(token, noMain), 20018);

        String main = upload(token, "GOODS_IMAGE", jpeg());
        Map<String, Object> duplicate = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        duplicate.put("main_image", main);
        duplicate.put("gallery_images", List.of(main));
        assertApiCode(publish(token, duplicate), 20016);

        Map<String, Object> external = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        external.put("main_image", "https://example.com/goods.jpg");
        assertApiCode(publish(token, external), 20016);

        String descriptionImage = upload(token, "DESCRIPTION_MEDIA", jpeg());
        Map<String, Object> wrongPurpose = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        wrongPurpose.put("main_image", descriptionImage);
        assertApiCode(publish(token, wrongPurpose), 20016);

        List<String> nineGallery = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            nineGallery.add(upload(token, "GOODS_IMAGE", jpeg()));
        }
        Map<String, Object> tooMany = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        tooMany.put("main_image", main);
        tooMany.put("gallery_images", nineGallery);
        assertApiCode(publish(token, tooMany), 20017);
    }

    @Test
    @DisplayName("描述规则：文本总长 1000、拒绝空文本和错误媒体类型")
    void enforcesDescriptionRules() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();

        Map<String, Object> tooLong = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        tooLong.put("description", List.of(Map.of("type", "TEXT", "text", "字".repeat(1001))));
        assertApiCode(publish(token, tooLong), 20013);

        Map<String, Object> totalTooLong = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        totalTooLong.put("description", List.of(
                Map.of("type", "TEXT", "text", "字".repeat(501)),
                Map.of("type", "TEXT", "text", "字".repeat(500))));
        assertApiCode(publish(token, totalTooLong), 20013);

        Map<String, Object> exactlyOneThousand = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        exactlyOneThousand.put("description", List.of(
                Map.of("type", "TEXT", "text", "字".repeat(500)),
                Map.of("type", "TEXT", "text", "字".repeat(500))));
        assertApiCode(publish(token, exactlyOneThousand), 0);

        Map<String, Object> blankText = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        blankText.put("description", List.of(Map.of("type", "TEXT", "text", "  ")));
        assertApiCode(publish(token, blankText), 20013);

        Map<String, Object> missingMedia = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        missingMedia.put("description", List.of(
                Map.of("type", "IMAGE", "url", "/media/description/2026/10/not-found.jpg")));
        assertApiCode(publish(token, missingMedia), 20026);

        String video = upload(token, "DESCRIPTION_MEDIA", mp4());
        Map<String, Object> videoAsImage = singleSkuBody(
                unique("商品-"), "99.99", 1, category.getId());
        videoAsImage.put("description", List.of(Map.of("type", "IMAGE", "url", video)));
        assertApiCode(publish(token, videoAsImage), 20013);
    }

    @Test
    @DisplayName("变体库存：改 0 只让该变体不可售，全部为 0 才整款下架，补货自动上架")
    void updatesStockPerVariant() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        JsonNode published = data(publish(
                token, multiSkuBody(unique("库存-"), category.getId())));
        String spuId = published.path("id").asText();
        String firstSku = published.path("skus").get(0).path("id").asText();
        String secondSku = published.path("skus").get(1).path("id").asText();

        MvcResult firstZero = updateStock(token, spuId, firstSku, 0);
        assertApiCode(firstZero, 0);
        assertThat(data(firstZero).path("status").asText()).isEqualTo("ON_SALE");
        assertThat(skuOf(data(firstZero), firstSku).path("purchasable").asBoolean()).isFalse();
        assertThat(skuOf(data(firstZero), secondSku).path("purchasable").asBoolean()).isTrue();

        MvcResult allZero = updateStock(token, spuId, secondSku, 0);
        assertApiCode(allZero, 0);
        assertThat(data(allZero).path("status").asText()).isEqualTo("OFF_SHELF");
        assertThat(data(allZero).path("off_shelf_reason").asText()).isEqualTo("STOCK_ZERO");
        assertThat(data(allZero).path("purchasable").asBoolean()).isFalse();
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/public/goods/{id}", spuId)).andReturn(), 404, 20011);

        MvcResult restocked = updateStock(token, spuId, firstSku, 2);
        assertApiCode(restocked, 0);
        assertThat(data(restocked).path("status").asText()).isEqualTo("ON_SALE");
        assertThat(data(restocked).path("off_shelf_reason").isNull()).isTrue();
        assertThat(skuOf(data(restocked), firstSku).path("stock").asInt()).isEqualTo(2);

        assertApiFieldError(updateStock(token, spuId, firstSku, -1), "stock");
        assertApiStatusAndCode(
                updateStock(token, spuId, "SKU-not-exist", 1), 404, 20030);
    }

    @Test
    @DisplayName("手动下架是终态：整款下架、库存只读、没有重新上架接口")
    void manualOffShelfIsTerminal() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        JsonNode published = data(publish(
                token, multiSkuBody(unique("下架-"), category.getId())));
        String spuId = published.path("id").asText();
        String firstSku = published.path("skus").get(0).path("id").asText();

        MvcResult offShelf = postWithoutBody(
                "/api/seller/goods/" + spuId + "/off-shelf", token);
        assertApiCode(offShelf, 0);
        assertThat(data(offShelf).path("status").asText()).isEqualTo("OFF_SHELF");
        assertThat(data(offShelf).path("off_shelf_reason").asText()).isEqualTo("MANUAL");
        assertThat(data(offShelf).path("stock").asInt()).isEqualTo(5);

        assertApiStatusAndCode(
                mockMvc.perform(get("/api/public/goods/{id}", spuId)).andReturn(), 404, 20011);
        assertApiCode(postWithoutBody(
                "/api/seller/goods/" + spuId + "/off-shelf", token), 20019);
        assertApiCode(updateStock(token, spuId, firstSku, 3), 20023);

        MvcResult reList = mockMvc.perform(post("/api/seller/goods/{id}/re-list", spuId)
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertThat(reList.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("商品在所有状态下都能改挂类别，手动下架也不例外")
    void changesCategoryInEveryStatus() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 first = createCategory();
        CategoryL2 second = createCategory();
        JsonNode published = data(publish(
                token, multiSkuBody(unique("改挂-"), first.getId())));
        String spuId = published.path("id").asText();
        String firstSku = published.path("skus").get(0).path("id").asText();
        String secondSku = published.path("skus").get(1).path("id").asText();

        MvcResult changed = changeCategory(token, spuId, second.getId());
        assertApiCode(changed, 0);
        assertThat(data(changed).path("category").path("l2_id").asText())
                .isEqualTo(second.getId());

        assertApiCode(updateStock(token, spuId, firstSku, 0), 0);
        assertApiCode(updateStock(token, spuId, secondSku, 0), 0);
        MvcResult fromStockZero = changeCategory(token, spuId, first.getId());
        assertApiCode(fromStockZero, 0);
        assertThat(data(fromStockZero).path("category").path("l2_id").asText())
                .isEqualTo(first.getId());

        assertApiCode(updateStock(token, spuId, firstSku, 1), 0);
        assertApiCode(postWithoutBody("/api/seller/goods/" + spuId + "/off-shelf", token), 0);
        MvcResult fromManual = changeCategory(token, spuId, second.getId());
        assertApiCode(fromManual, 0);
        assertThat(data(fromManual).path("category").path("l2_id").asText())
                .isEqualTo(second.getId());

        assertApiStatusAndCode(changeCategory(token, spuId, "C2-not-exist"), 404, 20001);
        assertApiCode(changeCategory(token, spuId, first.getL1().getId()), 20002);
    }

    @Test
    @DisplayName("卖家列表按状态、下架原因、类别筛选；原因只能与已下架组合")
    void sellerListFilters() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 categoryA = createCategory();
        CategoryL2 categoryB = createCategory();

        String a1 = data(publish(token, singleSkuBody(
                unique("A1-"), "10", 1, categoryA.getId()))).path("id").asText();
        JsonNode a2Published = data(publish(token, singleSkuBody(
                unique("A2-"), "10", 2, categoryA.getId())));
        String a2 = a2Published.path("id").asText();
        JsonNode b1Published = data(publish(token, singleSkuBody(
                unique("B1-"), "10", 1, categoryB.getId())));
        String b1 = b1Published.path("id").asText();

        assertApiCode(postWithoutBody("/api/seller/goods/" + a2 + "/off-shelf", token), 0);
        String b1Sku = b1Published.path("skus").get(0).path("id").asText();
        assertApiCode(updateStock(token, b1, b1Sku, 0), 0);

        MvcResult onSaleUnderL1 = mockMvc.perform(get("/api/seller/goods")
                        .param("status", "ON_SALE")
                        .param("category_id", categoryA.getL1().getId())
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(onSaleUnderL1, 0);
        assertThat(data(onSaleUnderL1).path("total").asLong()).isEqualTo(1);
        assertThat(data(onSaleUnderL1).path("items").get(0).path("id").asText()).isEqualTo(a1);

        MvcResult manual = mockMvc.perform(get("/api/seller/goods")
                        .param("status", "OFF_SHELF")
                        .param("off_shelf_reason", "MANUAL")
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(manual, 0);
        assertThat(data(manual).path("total").asLong()).isEqualTo(1);
        assertThat(data(manual).path("items").get(0).path("id").asText()).isEqualTo(a2);
        assertThat(data(manual).path("items").get(0).path("off_shelf_reason").asText())
                .isEqualTo("MANUAL");
        assertThat(data(manual).path("items").get(0).path("off_shelf_at").asText()).endsWith("Z");

        MvcResult offShelfAll = mockMvc.perform(get("/api/seller/goods")
                        .param("status", "OFF_SHELF")
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(offShelfAll, 0);
        assertThat(data(offShelfAll).path("total").asLong()).isEqualTo(2);

        MvcResult underL2 = mockMvc.perform(get("/api/seller/goods")
                        .param("category_id", categoryB.getId())
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(underL2, 0);
        assertThat(data(underL2).path("total").asLong()).isEqualTo(1);
        assertThat(data(underL2).path("items").get(0).path("id").asText()).isEqualTo(b1);

        MvcResult all = mockMvc.perform(get("/api/seller/goods")
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(all, 0);
        assertThat(data(all).path("total").asLong()).isEqualTo(3);

        assertApiStatusAndCode(
                mockMvc.perform(get("/api/seller/goods")
                        .param("off_shelf_reason", "MANUAL")
                        .header("Authorization", bearer(token)))
                        .andReturn(),
                400, 50002);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/seller/goods")
                        .param("status", "ON_SALE")
                        .param("off_shelf_reason", "MANUAL")
                        .header("Authorization", bearer(token)))
                        .andReturn(),
                400, 50002);
    }

    @Test
    @DisplayName("公共列表与详情只放行在售商品，已下架对买家不可见")
    void enforcesPublicVisibilityMatrix() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        JsonNode published = data(publish(token, singleSkuBody(
                unique("可见性-"), "10", 1, category.getId())));
        String spuId = published.path("id").asText();
        String skuId = published.path("skus").get(0).path("id").asText();

        MvcResult listOnSale = mockMvc.perform(get("/api/public/goods").param("page_size", "100"))
                .andReturn();
        assertApiCode(listOnSale, 0);
        assertThat(containsGoods(data(listOnSale), spuId)).isTrue();

        // 把唯一的变体库存改成 0：整款自动 STOCK_ZERO 下架，公共侧不可见
        assertApiCode(updateStock(token, spuId, skuId, 0), 0);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/public/goods/{id}", spuId)).andReturn(), 404, 20011);
        MvcResult listOffShelf = mockMvc.perform(
                get("/api/public/goods").param("page_size", "100")).andReturn();
        assertApiCode(listOffShelf, 0);
        assertThat(containsGoods(data(listOffShelf), spuId)).isFalse();

        MvcResult sellerDetail = mockMvc.perform(get("/api/seller/goods/{id}", spuId)
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(sellerDetail, 0);
        assertThat(data(sellerDetail).path("status").asText()).isEqualTo("OFF_SHELF");
        assertThat(data(sellerDetail).path("off_shelf_reason").asText()).isEqualTo("STOCK_ZERO");
        assertThat(data(sellerDetail).path("purchasable").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("公共搜索与分页、一级类别包含其下二级商品")
    void publicSearchByL1() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 first = createCategory();
        CategoryL2 second = categoryL2s.saveAndFlush(
                CategoryL2.create(first.getL1(), unique("二级-")));
        String keyword = unique("搜索-");
        String one = data(publish(token, singleSkuBody(
                keyword + "-1", "10", 1, first.getId()))).path("id").asText();
        data(publish(token, singleSkuBody(keyword + "-2", "10", 1, first.getId())));
        data(publish(token, singleSkuBody(keyword + "-3", "10", 1, second.getId())));

        MvcResult pageOne = mockMvc.perform(get("/api/public/goods")
                        .param("keyword", keyword)
                        .param("page", "1")
                        .param("page_size", "2"))
                .andReturn();
        assertApiCode(pageOne, 0);
        assertThat(data(pageOne).path("total").asLong()).isEqualTo(3);
        assertThat(data(pageOne).path("items").size()).isEqualTo(2);

        MvcResult pageTwo = mockMvc.perform(get("/api/public/goods")
                        .param("keyword", keyword)
                        .param("page", "2")
                        .param("page_size", "2"))
                .andReturn();
        assertApiCode(pageTwo, 0);
        assertThat(data(pageTwo).path("items").size()).isEqualTo(1);

        MvcResult l1Filter = mockMvc.perform(get("/api/public/goods")
                        .param("keyword", keyword)
                        .param("category_id", first.getL1().getId())
                        .param("page_size", "100"))
                .andReturn();
        assertApiCode(l1Filter, 0);
        assertThat(data(l1Filter).path("total").asLong()).isEqualTo(3);

        MvcResult l2Filter = mockMvc.perform(get("/api/public/goods")
                        .param("keyword", keyword)
                        .param("category_id", second.getId())
                        .param("page_size", "100"))
                .andReturn();
        assertApiCode(l2Filter, 0);
        assertThat(data(l2Filter).path("total").asLong()).isEqualTo(1);

        MvcResult byKeyword = mockMvc.perform(get("/api/public/goods")
                        .param("keyword", keyword + "-1"))
                .andReturn();
        assertApiCode(byKeyword, 0);
        assertThat(data(byKeyword).path("total").asLong()).isEqualTo(1);
        assertThat(data(byKeyword).path("items").get(0).path("id").asText()).isEqualTo(one);

        MvcResult badPageSize = mockMvc.perform(get("/api/public/goods")
                        .param("page_size", "101"))
                .andReturn();
        assertApiStatusAndCode(badPageSize, 400, 50002);
    }

    @Test
    @DisplayName("卖家接口要求卖家令牌，未知商品返回 404")
    void sellerEndpointsRequireRole() throws Exception {
        String sellerToken = loginSeller(SELLER_PASSWORD);

        MvcResult anonymous = mockMvc.perform(get("/api/seller/goods")).andReturn();
        assertApiStatusAndCode(anonymous, 401, 10002);

        String buyer = unique("buyer-");
        registerBuyer(buyer, "Buyer@1234", uniqueBuyerPhone());
        String buyerToken = loginBuyer(buyer, "Buyer@1234");
        MvcResult buyerAttempt = mockMvc.perform(get("/api/seller/goods")
                        .header("Authorization", bearer(buyerToken)))
                .andReturn();
        assertApiStatusAndCode(buyerAttempt, 401, 10002);

        assertApiCode(mockMvc.perform(get("/api/public/goods")).andReturn(), 0);

        assertApiStatusAndCode(
                mockMvc.perform(get("/api/seller/goods/{id}", "SPU-not-exist")).andReturn(),
                401, 10002);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/seller/goods/{id}", "SPU-not-exist")
                        .header("Authorization", bearer(sellerToken))).andReturn(),
                404, 20011);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/public/goods/{id}", "SPU-not-exist")).andReturn(),
                404, 20011);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/seller/goods")
                        .param("status", "UNKNOWN")
                        .header("Authorization", bearer(sellerToken)))
                        .andReturn(),
                400, 50002);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/public/goods")
                        .param("category_id", "C2-not-exist"))
                        .andReturn(),
                404, 20001);
        assertApiStatusAndCode(
                mockMvc.perform(get("/api/public/goods").param("page", "0")).andReturn(),
                400, 50002);
    }

    // ------------------------------------------------------------------ helpers

    private int searchTotal(String keyword) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/public/goods")
                        .param("keyword", keyword)
                        .param("page_size", "100"))
                .andReturn();
        assertApiCode(result, 0);
        return data(result).path("total").asInt();
    }

    @Test
    @DisplayName("有未完成订单时仍可手动下架，商品进入手动下架终态")
    void offShelfWithOpenOrder() throws Exception {
        BuyerAccount buyer = createBuyer();
        CategoryL2 category = createCategory();
        GoodsSpu goods = createGoods(category);
        createOrder(buyer, goods, 1);

        mockMvc.perform(post("/api/seller/goods/{id}/off-shelf", goods.getId())
                        .header("Authorization", bearer(loginSeller(SELLER_PASSWORD))))
                .andExpect(status().isOk());

        flushAndClear();
        GoodsSpu after = goodsSpus.findById(goods.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(GoodsStatus.OFF_SHELF);
        assertThat(after.getOffShelfReason()).isEqualTo(OffShelfReason.MANUAL);
    }

    @Test
    @DisplayName("有未完成订单时仍可把库存改成 0，触发库存耗尽下架")
    void zeroStockWithOpenOrder() throws Exception {
        BuyerAccount buyer = createBuyer();
        CategoryL2 category = createCategory();
        GoodsSpu goods = createGoods(category);
        createOrder(buyer, goods, 1);

        updateStock(loginSeller(SELLER_PASSWORD), goods.getId(), goods.getId(), 0);

        // 改库存接口是 200；状态与库存从库里回读，避免只看响应漏掉联动。
        flushAndClear();
        GoodsSpu after = goodsSpus.findById(goods.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(GoodsStatus.OFF_SHELF);
        assertThat(after.getOffShelfReason()).isEqualTo(OffShelfReason.STOCK_ZERO);
        assertThat(stockItems.findById(goods.getId()).orElseThrow().getAvailable()).isZero();
    }

    @Test
    @DisplayName("发布可填定制描述与售后政策；卖家与公开详情原样返回，空白存 null")
    void publishesCustomTexts() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        Map<String, Object> body = multiSkuBody(unique("定制款-"), category.getId());
        body.put("customization_description", " 支持杯身刻字，最多 8 个字；需回 Web 端下单。 ");
        body.put("aftersale_policy", "7 天内可申请退换，运费线下协商。");
        MvcResult published = publish(token, body);
        assertApiCode(published, 0);
        JsonNode data = data(published);
        String spuId = data.path("id").asText();
        assertThat(data.path("customization_description").asText())
                .isEqualTo("支持杯身刻字，最多 8 个字；需回 Web 端下单。");
        assertThat(data.path("aftersale_policy").asText())
                .isEqualTo("7 天内可申请退换，运费线下协商。");

        MvcResult publicDetail = mockMvc.perform(get("/api/public/goods/{id}", spuId)).andReturn();
        assertApiCode(publicDetail, 0);
        assertThat(data(publicDetail).path("customization_description").asText())
                .isEqualTo("支持杯身刻字，最多 8 个字；需回 Web 端下单。");
        assertThat(data(publicDetail).path("aftersale_policy").asText())
                .isEqualTo("7 天内可申请退换，运费线下协商。");

        Map<String, Object> blank = withoutSkuCodes(multiSkuBody(unique("未填说明-"), category.getId()));
        blank.put("customization_description", "   ");
        blank.put("aftersale_policy", "");
        MvcResult blankPublished = publish(token, blank);
        assertApiCode(blankPublished, 0);
        assertThat(data(blankPublished).path("customization_description").isNull()).isTrue();
        assertThat(data(blankPublished).path("aftersale_policy").isNull()).isTrue();
    }

    @Test
    @DisplayName("定制描述与售后政策校验：500 码点可过，超长或含尖括号回 20031")
    void validatesCustomTexts() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();

        Map<String, Object> max = withoutSkuCodes(multiSkuBody(unique("满额说明-"), category.getId()));
        max.put("customization_description", "定".repeat(500));
        max.put("aftersale_policy", "售".repeat(500));
        assertApiCode(publish(token, max), 0);

        Map<String, Object> tooLong = withoutSkuCodes(multiSkuBody(unique("超长说明-"), category.getId()));
        tooLong.put("customization_description", "定".repeat(501));
        assertApiCode(publish(token, tooLong), 20031);

        Map<String, Object> policyTooLong = withoutSkuCodes(multiSkuBody(unique("超长政策-"), category.getId()));
        policyTooLong.put("aftersale_policy", "售".repeat(501));
        assertApiCode(publish(token, policyTooLong), 20031);

        Map<String, Object> angle = withoutSkuCodes(multiSkuBody(unique("尖括号说明-"), category.getId()));
        angle.put("aftersale_policy", "支持<b>换货</b>");
        assertApiCode(publish(token, angle), 20031);
    }

    @Test
    @DisplayName("发布后编辑：改名、类别、描述、属性与两项说明；SKU 价格库存不变、检索同步")
    void editsGoodsBasics() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 first = createCategory();
        CategoryL2 second = createCategory();
        String oldWord = unique("旧描");
        String newWord = unique("新描");
        Map<String, Object> body = multiSkuBody(unique("待编辑-"), first.getId());
        body.put("description", List.of(Map.of("type", "TEXT", "text", "含 " + oldWord + " 的旧描述")));
        JsonNode published = data(publish(token, body));
        String spuId = published.path("id").asText();
        String sku0 = published.path("skus").get(0).path("id").asText();

        String newName = unique("已编辑-");
        Map<String, Object> edit = validEditBody(newName, second.getId());
        edit.put("description", List.of(
                Map.of("type", "TEXT", "text", "含 " + newWord + " 的新描述"),
                Map.of("type", "TEXT", "text", "售后：7 天无理由。")));
        edit.put("attributes", List.of(Map.of("key", "杯型", "value", "直身")));
        edit.put("customization_description", "可刻名字，最多 8 字。");
        edit.put("aftersale_policy", "7 天可退换。");

        MvcResult edited = edit(token, spuId, edit);
        assertApiCode(edited, 0);
        JsonNode data = data(edited);
        assertThat(data.path("name").asText()).isEqualTo(newName);
        assertThat(data.path("category").path("l2_id").asText()).isEqualTo(second.getId());
        assertThat(data.path("description_text").asText()).contains(newWord).contains("7 天无理由");
        assertThat(data.path("description").size()).isEqualTo(2);
        assertThat(data.path("attributes").path("杯型").asText()).isEqualTo("直身");
        assertThat(data.path("customization_description").asText()).isEqualTo("可刻名字，最多 8 字。");
        assertThat(data.path("aftersale_policy").asText()).isEqualTo("7 天可退换。");
        assertThat(data.path("skus").size()).isEqualTo(2);
        assertThat(data.path("skus").get(0).path("id").asText()).isEqualTo(sku0);
        assertThat(data.path("skus").get(0).path("price").decimalValue())
                .isEqualByComparingTo("89.00");
        assertThat(data.path("skus").get(0).path("stock").asInt()).isEqualTo(3);
        assertThat(data.path("price_min").decimalValue()).isEqualByComparingTo("89.00");

        // 检索投影跟随编辑重建：新描述可命中、旧描述不再命中。
        MvcResult hitNew = mockMvc.perform(get("/api/public/goods").param("keyword", newWord))
                .andReturn();
        assertApiCode(hitNew, 0);
        assertThat(containsGoods(data(hitNew), spuId)).isTrue();
        MvcResult hitOld = mockMvc.perform(get("/api/public/goods").param("keyword", oldWord))
                .andReturn();
        assertApiCode(hitOld, 0);
        assertThat(containsGoods(data(hitOld), spuId)).isFalse();

        // 卖家详情同样带出新值；公开详情同步。
        MvcResult sellerDetail = mockMvc.perform(get("/api/seller/goods/{id}", spuId)
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(sellerDetail, 0);
        assertThat(data(sellerDetail).path("customization_description").asText())
                .isEqualTo("可刻名字，最多 8 字。");
    }

    @Test
    @DisplayName("编辑校验：未知商品 404、非二级类别 20002、描述无文本 20013、说明超限 20031")
    void rejectsInvalidEdits() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        JsonNode published = data(publish(token, multiSkuBody(unique("编辑校验-"), category.getId())));
        String spuId = published.path("id").asText();

        assertApiStatusAndCode(edit(token, "SPU-not-exist", validEditBody(unique("改-"), category.getId())),
                404, 20011);
        assertApiCode(edit(token, spuId,
                validEditBody(unique("改-"), category.getL1().getId())), 20002);

        Map<String, Object> noText = validEditBody(unique("改-"), category.getId());
        noText.put("description", List.of(Map.of("type", "TEXT", "text", "   ")));
        assertApiCode(edit(token, spuId, noText), 20013);

        Map<String, Object> over = validEditBody(unique("改-"), category.getId());
        over.put("customization_description", "刻".repeat(501));
        assertApiCode(edit(token, spuId, over), 20031);

        assertApiStatusAndCode(edit(token, spuId, Map.of("name", "缺类别")), 400, 50002);
    }

    @Test
    @DisplayName("手动下架的商品也能编辑款级字段")
    void editsManualOffShelfGoods() throws Exception {
        String token = loginSeller(SELLER_PASSWORD);
        CategoryL2 category = createCategory();
        JsonNode published = data(publish(token, multiSkuBody(unique("下架后编辑-"), category.getId())));
        String spuId = published.path("id").asText();
        assertApiCode(postWithoutBody("/api/seller/goods/" + spuId + "/off-shelf", token), 0);

        String newName = unique("下架已编辑-");
        MvcResult edited = edit(token, spuId, validEditBody(newName, category.getId()));
        assertApiCode(edited, 0);
        JsonNode data = data(edited);
        assertThat(data.path("name").asText()).isEqualTo(newName);
        assertThat(data.path("status").asText()).isEqualTo("OFF_SHELF");
        assertThat(data.path("off_shelf_reason").asText()).isEqualTo("MANUAL");
    }

    private JsonNode skuOf(JsonNode detail, String skuId) {
        for (JsonNode sku : detail.path("skus")) {
            if (skuId.equals(sku.path("id").asText())) {
                return sku;
            }
        }
        throw new IllegalStateException("sku not found: " + skuId);
    }

    private static Map<String, Object> sku(
            String price, int stock, String code, List<Map<String, Object>> specs) {
        Map<String, Object> value = new HashMap<>();
        value.put("price", new BigDecimal(price));
        value.put("stock", stock);
        value.put("sku_code", code);
        value.put("specs", specs);
        return value;
    }

    private Map<String, Object> singleSkuBody(
            String name, String price, int stock, String categoryId) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("category_id", categoryId);
        body.put("description", List.of(Map.of("type", "TEXT", "text", "测试商品描述")));
        body.put("attributes", List.of());
        body.put("skus", List.of(sku(price, stock, null, List.of())));
        body.put("main_image", null);
        body.put("gallery_images", List.of());
        return body;
    }

    private Map<String, Object> multiSkuBody(String name, String categoryId) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("category_id", categoryId);
        body.put("description", List.of(Map.of(
                "type", "TEXT", "text", "316 不锈钢内胆，12 小时保温，适合办公与户外。")));
        body.put("attributes", List.of(
                Map.of("key", "材质", "value", "316不锈钢"),
                Map.of("key", "保温时长", "value", "12小时")));
        body.put("skus", List.of(
                sku("89", 3, "CUP-500-BK", List.of(
                        Map.of("key", "颜色", "value", "黑"),
                        Map.of("key", "容量", "value", "500ml"))),
                sku("109", 2, "CUP-750-BK", List.of(
                        Map.of("key", "颜色", "value", "白"),
                        Map.of("key", "容量", "value", "500ml")))));
        body.put("main_image", null);
        body.put("gallery_images", List.of());
        return body;
    }

    private MvcResult publish(String token, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/seller/goods")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andReturn();
    }

    private MvcResult updateStock(String token, String spuId, String skuId, int stock)
            throws Exception {
        return mockMvc.perform(put("/api/seller/goods/{id}/skus/{skuId}/stock", spuId, skuId)
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("stock", stock))))
                .andReturn();
    }

    private MvcResult changeCategory(String token, String spuId, String categoryId)
            throws Exception {
        return mockMvc.perform(put("/api/seller/goods/{id}/category", spuId)
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("category_id", categoryId))))
                .andReturn();
    }

    private MvcResult edit(String token, String spuId, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/seller/goods/{id}", spuId)
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andReturn();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> withoutSkuCodes(Map<String, Object> body) {
        for (Object raw : (List<?>) body.get("skus")) {
            ((Map<String, Object>) raw).remove("sku_code");
        }
        return body;
    }

    private Map<String, Object> validEditBody(String name, String categoryId) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("category_id", categoryId);
        body.put("description", List.of(Map.of("type", "TEXT", "text", "编辑后的商品描述")));
        body.put("attributes", List.of());
        return body;
    }

    private MvcResult postWithoutBody(String path, String token) throws Exception {
        return mockMvc.perform(post(path).header("Authorization", bearer(token))).andReturn();
    }

    private String upload(String token, String purpose, MockMultipartFile file) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/seller/media")
                        .file(file)
                        .param("purpose", purpose)
                        .header("Authorization", bearer(token)))
                .andReturn();
        assertApiCode(result, 0);
        return data(result).path("url").asText();
    }

    private List<String> errorsOf(MvcResult result) throws Exception {
        List<String> fields = new ArrayList<>();
        for (JsonNode error : objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("errors")) {
            fields.add(error.path("field").asText());
        }
        return fields;
    }

    private JsonNode data(MvcResult result) throws Exception {
        return objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private boolean containsGoods(JsonNode page, String spuId) {
        for (JsonNode item : page.path("items")) {
            if (spuId.equals(item.path("id").asText())) {
                return true;
            }
        }
        return false;
    }

    private static MockMultipartFile jpeg() {
        return new MockMultipartFile("file", "a.jpg", "image/jpeg",
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
                        0, 0, 0, 0, 0, 0, 0, 0});
    }

    private static MockMultipartFile mp4() {
        return new MockMultipartFile("file", "a.mp4", "video/mp4",
                new byte[]{0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'});
    }
}
