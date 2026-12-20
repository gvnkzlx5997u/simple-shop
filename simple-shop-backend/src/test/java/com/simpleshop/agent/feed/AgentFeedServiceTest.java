package com.simpleshop.agent.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.support.PublicUrlBuilder;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.goods.api.FeedPage;
import com.simpleshop.goods.api.FeedQueryPort;
import com.simpleshop.goods.api.FeedSkuRow;

/**
 * feed 的翻译层：分页口径、金额换算、图片顺序与属性合并都不需要数据库，单独锁住。
 */
class AgentFeedServiceTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 13, 8, 0);

    @Test
    @DisplayName("默认分页按协议：第 1 页、每页 50")
    void defaultsToProtocolPaging() {
        AgentFeedResponse response = service(row("SKU-1")).feed(null, null);

        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(50);
        assertThat(response.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("显式页码原样回显")
    void echoesRequestedPaging() {
        AgentFeedResponse response = service(row("SKU-1")).feed("3", "100");

        assertThat(response.page()).isEqualTo(3);
        assertThat(response.size()).isEqualTo(100);
    }

    @Test
    @DisplayName("size 超过 100 直接拒绝，不静默截断")
    void rejectsOversizedPage() {
        AgentException error = errorOf(() -> service(row("SKU-1")).feed("1", "101"));

        assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(error.code()).isEqualTo("INVALID_PARAMS");
        assertThat(error.param()).isEqualTo("size");
    }

    @Test
    @DisplayName("page 小于 1、非整数一律 400 并指向该参数")
    void rejectsInvalidPaging() {
        AgentFeedService service = service(row("SKU-1"));

        assertThat(errorOf(() -> service.feed("0", null)).param()).isEqualTo("page");
        assertThat(errorOf(() -> service.feed("abc", null)).param()).isEqualTo("page");
        assertThat(errorOf(() -> service.feed(null, "many")).param()).isEqualTo("size");
    }

    @Test
    @DisplayName("价格元换分；描述为空给空串；空编码给 null")
    void mapsMoneyAndText() {
        AgentFeedResponse response = service(new FeedSkuRow(
                "SKU-1", "SPU-1", "  ", "保温杯",
                null, Map.of(), Map.of(), new BigDecimal("12.34"), 7,
                null, List.of(), "水具", "保温杯", CREATED, CREATED, null, null))
                .feed(null, null);

        AgentFeedProduct product = response.products().get(0);
        assertThat(product.price()).isEqualTo(1234);
        assertThat(product.description()).isEmpty();
        assertThat(product.sku()).isNull();
        assertThat(product.category()).isEqualTo("水具/保温杯");
        assertThat(product.createdAt()).isEqualTo("2026-12-13T08:00:00Z");
    }

    @Test
    @DisplayName("有定制说明：保留原描述并在末尾补上需回 Web 端下单的引导")
    void appendsCustomizationGuide() {
        AgentFeedProduct product = service(new FeedSkuRow(
                "SKU-1", "SPU-1", null, "保温杯", "316 不锈钢内胆",
                Map.of(), Map.of(), new BigDecimal("89.00"), 3,
                null, List.of(), "水具", "保温杯", CREATED, CREATED,
                "支持杯身刻字，最多 8 个字", "不支持无理由退换"))
                .feed(null, null).products().get(0);

        assertThat(product.description()).isEqualTo(
                "316 不锈钢内胆\n\n定制说明：支持杯身刻字，最多 8 个字。如需定制，需回 Web 端下单。");
    }

    @Test
    @DisplayName("定制说明为 null 时描述保持原文，不追加空标注")
    void leavesDescriptionWithoutNotes() {
        AgentFeedProduct product = service(row("SKU-1")).feed(null, null).products().get(0);
        assertThat(product.description()).isEqualTo("描述");
    }

    @Test
    @DisplayName("卖家原文已含 Web 下单提示时只追加一次，不重复")
    void keepsSingleWebGuide() {
        AgentFeedProduct product = service(new FeedSkuRow(
                "SKU-1", "SPU-1", null, "保温杯", "描述",
                Map.of(), Map.of(), new BigDecimal("89.00"), 3,
                null, List.of(), "水具", "保温杯", CREATED, CREATED,
                "支持杯身刻字，需回 Web 端下单", null))
                .feed(null, null).products().get(0);

        assertThat(product.description())
                .isEqualTo("描述\n\n定制说明：支持杯身刻字，需回 Web 端下单。");
    }

    @Test
    @DisplayName("变体主图排第一，其后款图集，按 URL 去重")
    void ordersAndDeduplicatesImages() {
        AgentFeedResponse response = service(new FeedSkuRow(
                "SKU-1", "SPU-1", null, "保温杯", "描述",
                Map.of(), Map.of(), new BigDecimal("89.00"), 3,
                "/media/sku.png", List.of("/media/main.png", "/media/sku.png", "/media/detail.png"),
                "水具", "保温杯", CREATED, CREATED, null, null))
                .feed(null, null);

        assertThat(response.products().get(0).images())
                .containsExactly(
                        "http://cdn.test/media/sku.png",
                        "http://cdn.test/media/main.png",
                        "http://cdn.test/media/detail.png");
    }

    @Test
    @DisplayName("属性：变体规格在前，款级属性补位，同 key 以规格为准")
    void mergesAttributes() throws Exception {
        FeedSkuRow row = new FeedSkuRow(
                "SKU-1", "SPU-1", null, "保温杯", "描述",
                ordered("材质", "316不锈钢", "颜色", "白色"),
                ordered("颜色", "黑", "容量", "500ml"),
                new BigDecimal("89.00"), 3,
                null, List.of(), "水具", "保温杯", CREATED, CREATED, null, null);

        AgentFeedProduct product = service(row).feed(null, null).products().get(0);

        assertThat(product.attributes()).containsExactly(
                Map.entry("颜色", "黑"),
                Map.entry("容量", "500ml"),
                Map.entry("材质", "316不锈钢"));
    }

    @Test
    @DisplayName("库存 0 的变体照常输出（stock=0）")
    void keepsZeroStockVariant() {
        AgentFeedProduct product = service(new FeedSkuRow(
                "SKU-1", "SPU-1", null, "保温杯", "描述",
                Map.of(), Map.of(), new BigDecimal("89.00"), 0,
                null, List.of(), "水具", "保温杯", CREATED, CREATED, null, null))
                .feed(null, null).products().get(0);

        assertThat(product.stock()).isZero();
    }

    private static AgentFeedService service(FeedSkuRow... rows) {
        return service((page, size) -> new FeedPage(List.of(rows), rows.length));
    }

    private static AgentFeedService service(FeedQueryPort port) {
        AppProperties properties = new AppProperties();
        properties.setPublicBaseUrl("http://cdn.test");
        return new AgentFeedService(port, new PublicUrlBuilder(properties));
    }

    private static FeedSkuRow row(String skuId) {
        return new FeedSkuRow(
                skuId, "SPU-1", null, "保温杯", "描述",
                Map.of(), Map.of(), new BigDecimal("89.00"), 3,
                null, List.of(), "水具", "保温杯", CREATED, CREATED, null, null);
    }

    private static AgentException errorOf(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(AgentException.class);
        return (AgentException) thrown;
    }

    /** 保序映射：真实链路里 {@code SpecItem.toMap} 给的就是 LinkedHashMap，Map.of 不保证顺序。 */
    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            map.put(pairs[index], pairs[index + 1]);
        }
        return map;
    }
}
