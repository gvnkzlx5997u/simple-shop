package com.simpleshop;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.simpleshop.testing.DataLayerTestBase;

class SchemaDataTest extends DataLayerTestBase {

    @Test
    @DisplayName("迁移到 V10 后正好 25 张表：商品拆成款与变体两表，新增手机验证码表")
    void migratesToTwentyFourTables() {
        List<String> tables = jdbcTemplate.queryForList(
                "select table_name from information_schema.tables "
                        + "where table_schema = database() and table_name like 'simpleshop\\_%'",
                String.class);

        assertThat(tables).containsExactlyInAnyOrder(
                "simpleshop_category_l1",
                "simpleshop_category_l2",
                "simpleshop_seller_account",
                "simpleshop_buyer_account",
                "simpleshop_goods_spu",
                "simpleshop_goods_sku",
                "simpleshop_goods_stock",
                "simpleshop_goods_image",
                "simpleshop_goods_content_block",
                "simpleshop_order",
                "simpleshop_order_item",
                "simpleshop_cart_item",
                "simpleshop_favorite",
                "simpleshop_address",
                "simpleshop_aftersale",
                "simpleshop_aftersale_image",
                "simpleshop_payment_refund",
                "simpleshop_session",
                "simpleshop_agent_api_key",
                "simpleshop_idempotency_record",
                "simpleshop_agent_cart",
                "simpleshop_agent_cart_item",
                "simpleshop_checkout_session",
                "simpleshop_checkout_session_item",
                "simpleshop_phone_verification_code");
        assertThat(tables).doesNotContain(
                "simpleshop_intention",
                "simpleshop_intention_history",
                "simpleshop_goods_history",
                "simpleshop_goods_queue_sequence");
    }

    @Test
    @DisplayName("库存已拆到独立表并改指 SKU，款表不再有 stock 与 price")
    void stockIsSeparateTable() {
        Long spuColumns = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_goods_spu' "
                        + "and column_name in ('stock', 'price')",
                Long.class);
        assertThat(spuColumns).isZero();

        List<String> stockColumns = jdbcTemplate.queryForList(
                "select concat(column_name, ':', is_nullable) from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_goods_stock' "
                        + "and column_name in ('fk_sku_id', 'available')",
                String.class);
        assertThat(stockColumns).containsExactlyInAnyOrder(
                "fk_sku_id:NO", "available:NO");
    }

    @Test
    @DisplayName("变体表承载价格、规格与编码，款内排序唯一")
    void skuTableCarriesPriceSpecsAndCode() {
        String price = jdbcTemplate.queryForObject(
                "select concat(data_type, '(', numeric_precision, ',', numeric_scale, ')') "
                        + "from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_goods_sku' and column_name = 'price'",
                String.class);
        assertThat(price).isEqualTo("decimal(8,2)");

        List<String> keys = jdbcTemplate.queryForList(
                "select distinct index_name from information_schema.statistics "
                        + "where table_schema = database() and non_unique = 0 "
                        + "and table_name = 'simpleshop_goods_sku' "
                        + "and index_name in ('uk_goods_sku_code', 'uk_goods_sku_spu_sort')",
                String.class);
        assertThat(keys).containsExactlyInAnyOrder(
                "uk_goods_sku_code", "uk_goods_sku_spu_sort");
    }

    @Test
    @DisplayName("购物车、收藏、订单项都按 SKU 引用，订单项保留规格快照列")
    void tradeTablesReferenceSku() {
        List<String> legacyColumns = jdbcTemplate.queryForList(
                "select concat(table_name, '.', column_name) from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name in ('simpleshop_cart_item', 'simpleshop_favorite', "
                        + "'simpleshop_order_item', 'simpleshop_agent_cart_item', "
                        + "'simpleshop_checkout_session_item') "
                        + "and column_name in ('fk_goods_id', 'fk_sku_id') "
                        + "order by table_name",
                String.class);
        assertThat(legacyColumns).containsExactly(
                "simpleshop_agent_cart_item.fk_sku_id",
                "simpleshop_cart_item.fk_sku_id",
                "simpleshop_checkout_session_item.fk_sku_id",
                "simpleshop_favorite.fk_sku_id",
                "simpleshop_order_item.fk_sku_id");

        Long specColumns = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name in ('simpleshop_order_item', 'simpleshop_checkout_session_item') "
                        + "and column_name = 'sku_spec'",
                Long.class);
        assertThat(specColumns).isEqualTo(2);
    }

    @Test
    @DisplayName("商品表的下架原因与时间可空，状态仍有取值约束")
    void goodsOffShelfColumnsAreNullable() {
        List<String> nullable = jdbcTemplate.queryForList(
                "select concat(column_name, ':', is_nullable) from information_schema.columns "
                        + "where table_schema = database() and table_name = 'simpleshop_goods_spu' "
                        + "and column_name in ('off_shelf_reason', 'off_shelf_at')",
                String.class);
        assertThat(nullable).containsExactlyInAnyOrder(
                "off_shelf_reason:YES", "off_shelf_at:YES");

        Long checks = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.table_constraints "
                        + "where table_schema = database() and table_name = 'simpleshop_goods_spu' "
                        + "and constraint_type = 'CHECK' "
                        + "and constraint_name in ('ck_goods_status', 'ck_goods_off_shelf')",
                Long.class);
        assertThat(checks).isEqualTo(2);
    }

    @Test
    @DisplayName("描述块文本列宽 1000，主图唯一辅助列为生成列")
    void contentBlockColumns() {
        Long textLength = jdbcTemplate.queryForObject(
                "select character_maximum_length from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_goods_content_block' "
                        + "and column_name = 'text_content'",
                Long.class);
        assertThat(textLength).isEqualTo(1000);

        String extra = jdbcTemplate.queryForObject(
                "select extra from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_goods_image' "
                        + "and column_name = 'main_flag'",
                String.class);
        assertThat(extra).containsIgnoringCase("GENERATED");
    }

    @Test
    @DisplayName("订单金额两位小数，订单号列宽 32")
    void orderMoneyAndNumberColumns() {
        String amount = jdbcTemplate.queryForObject(
                "select concat(data_type, '(', numeric_precision, ',', numeric_scale, ')') "
                        + "from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_order' and column_name = 'total_amount'",
                String.class);
        assertThat(amount).isEqualTo("decimal(12,2)");

        String unitPrice = jdbcTemplate.queryForObject(
                "select concat(data_type, '(', numeric_precision, ',', numeric_scale, ')') "
                        + "from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_order_item' and column_name = 'unit_price'",
                String.class);
        assertThat(unitPrice).isEqualTo("decimal(8,2)");

        Long orderNoLength = jdbcTemplate.queryForObject(
                "select character_maximum_length from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_order' and column_name = 'order_no'",
                Long.class);
        assertThat(orderNoLength).isEqualTo(32);
    }

    @Test
    @DisplayName("订单号与「订单内商品」各有唯一键兜底")
    void orderUniqueKeysGuardDuplicates() {
        List<String> keys = jdbcTemplate.queryForList(
                "select distinct concat(table_name, '.', index_name) "
                        + "from information_schema.statistics "
                        + "where table_schema = database() and non_unique = 0 "
                        + "and ((table_name = 'simpleshop_order' and index_name = 'uk_order_no') "
                        + "or (table_name = 'simpleshop_order_item' "
                        + "and index_name = 'uk_order_item_order_goods'))",
                String.class);

        assertThat(keys).containsExactlyInAnyOrder(
                "simpleshop_order.uk_order_no",
                "simpleshop_order_item.uk_order_item_order_goods");
    }

    @Test
    @DisplayName("阶段四结构：订单七态与收货快照、地址默认唯一、售后退款唯一、买家不再有默认交易地点")
    void stageFourSchemaGuardsInvariants() {
        List<String> orderColumns = jdbcTemplate.queryForList(
                "select column_name from information_schema.columns "
                        + "where table_schema = database() and table_name = 'simpleshop_order' "
                        + "and is_nullable = 'NO' and column_name like 'receiver\\_%'",
                String.class);
        assertThat(orderColumns).containsExactlyInAnyOrder(
                "receiver_name", "receiver_phone", "receiver_address");

        List<String> generated = jdbcTemplate.queryForList(
                "select concat(table_name, '.', column_name, ':', extra) "
                        + "from information_schema.columns "
                        + "where table_schema = database() "
                        + "and ((table_name = 'simpleshop_address' and column_name = 'default_key') "
                        + "or (table_name = 'simpleshop_aftersale' and column_name = 'refund_key'))",
                String.class);
        assertThat(generated).hasSize(2)
                .allSatisfy(row -> assertThat(row).containsIgnoringCase("GENERATED"));

        List<String> uniqueKeys = jdbcTemplate.queryForList(
                "select distinct concat(table_name, '.', index_name) "
                        + "from information_schema.statistics "
                        + "where table_schema = database() and non_unique = 0 "
                        + "and ((table_name = 'simpleshop_address' "
                        + "and index_name = 'uk_address_buyer_default') "
                        + "or (table_name = 'simpleshop_aftersale' "
                        + "and index_name = 'uk_aftersale_item_refund') "
                        + "or (table_name = 'simpleshop_payment_refund' "
                        + "and index_name = 'uk_payment_refund_ref'))",
                String.class);
        assertThat(uniqueKeys).containsExactlyInAnyOrder(
                "simpleshop_address.uk_address_buyer_default",
                "simpleshop_aftersale.uk_aftersale_item_refund",
                "simpleshop_payment_refund.uk_payment_refund_ref");

        Long legacyColumn = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.columns "
                        + "where table_schema = database() "
                        + "and table_name = 'simpleshop_buyer_account' "
                        + "and column_name = 'default_location'",
                Long.class);
        assertThat(legacyColumn).isZero();
    }

    @Test
    @DisplayName("种子数据只有一条卖家账号")
    void seedContainsSingleSeller() {
        Integer sellers = jdbcTemplate.queryForObject(
                "select count(*) from simpleshop_seller_account", Integer.class);

        assertThat(sellers).isEqualTo(1);
    }
}
