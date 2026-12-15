package com.simpleshop.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;

/**
 * V8 数据迁移验证：在 V7 的旧库上造「商品 + 图片 + 描述块 + 库存 + 购物车 + 收藏 + 订单项」，
 * 再跑到 V8，断言引用仍有效、订单快照未被改写、检索列按描述块回填。
 *
 * <p>与 {@link MigrationTest} 的分工：后者只证明「空库能建到最新版并过 Hibernate 校验」，
 * 无法发现「迁移把旧行改坏」；本用例专门守这条。
 */
class SkuMigrationTest {

    private static final String BUYER_ID = "BALEGACY0001";
    private static final String GOODS_ID = "GLEGACY0001";
    private static final String OFF_SHELF_GOODS_ID = "GLEGACY0002";
    private static final String ORDER_ID = "OLEGACY0001";

    @Test
    @DisplayName("V7 旧商品数据迁到 SPU+SKU 后引用仍有效，订单快照不被改写")
    void legacyGoodsMigrateToSkuGraph() throws Exception {
        if (TestDatabase.usesContainer()) {
            MySQLContainer<?> mysql = TestDatabase.newMigrationContainer();
            try {
                mysql.start();
                verify(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            } finally {
                if (mysql.isRunning()) {
                    mysql.stop();
                }
            }
            return;
        }
        verifyOnScratchDatabase();
    }

    private static void verifyOnScratchDatabase() throws Exception {
        String testUrl = environment("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/simple_shop_test");
        String user = environment("TEST_DB_USERNAME", environment("DB_USERNAME", "root"));
        String password = environment("TEST_DB_PASSWORD", environment("DB_PASSWORD", "123456"));

        int query = testUrl.indexOf('?');
        String base = query >= 0 ? testUrl.substring(0, query) : testUrl;
        String parameters = query >= 0 ? testUrl.substring(query) : "";
        int slash = base.lastIndexOf('/');
        if (slash < "jdbc:mysql://".length()) {
            throw new IllegalStateException("TEST_DB_URL has no database path: " + testUrl);
        }
        String server = base.substring(0, slash + 1);
        String database = "simple_shop_sku_migration_"
                + UUID.randomUUID().toString().replace("-", "");
        String adminUrl = server + "mysql" + parameters;
        String targetUrl = server + database + parameters;

        try (Connection connection = DriverManager.getConnection(adminUrl, user, password);
                Statement statement = connection.createStatement()) {
            statement.execute("create database `" + database + "` "
                    + "character set utf8mb4 collate utf8mb4_unicode_ci");
        }
        try {
            verify(targetUrl, user, password);
        } finally {
            try (Connection connection = DriverManager.getConnection(adminUrl, user, password);
                    Statement statement = connection.createStatement()) {
                statement.execute("drop database if exists `" + database + "`");
            }
        }
    }

    private static void verify(String url, String user, String password) throws Exception {
        migrate(url, user, password, "7");
        try (Connection connection = DriverManager.getConnection(url, user, password);
                Statement statement = connection.createStatement()) {
            insertLegacyRows(statement);
        }
        migrate(url, user, password, null);

        try (Connection connection = DriverManager.getConnection(url, user, password);
                Statement statement = connection.createStatement()) {
            assertSkuGraph(statement);
            assertReferencesStillValid(statement);
            assertSearchColumnsBackfilled(statement);
        }
    }

    private static void migrate(String url, String user, String password, String target) {
        var configuration = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration");
        if (target != null) {
            configuration = configuration.target(MigrationVersion.fromVersion(target));
        }
        configuration.load().migrate();
    }

    private static void insertLegacyRows(Statement statement) throws Exception {
        statement.execute("""
                insert into simpleshop_category_l1 (id, name, create_at, update_at)
                values ('C1LEGACY', '水具', now(), now())
                """);
        statement.execute("""
                insert into simpleshop_category_l2 (id, fk_l1_id, name, create_at, update_at)
                values ('C2LEGACY', 'C1LEGACY', '保温杯', now(), now())
                """);
        statement.execute("""
                insert into simpleshop_buyer_account
                    (id, username, password, phone, create_at)
                values ('%s', 'legacy-buyer', 'x', '13800000000', now())
                """.formatted(BUYER_ID));
        statement.execute("""
                insert into simpleshop_goods
                    (id, name, price, fk_category_id, status, create_at, update_at)
                values ('%s', '旧保温杯', 12.30, 'C2LEGACY', 'ON_SALE', now(), now())
                """.formatted(GOODS_ID));
        statement.execute("""
                insert into simpleshop_goods
                    (id, name, price, fk_category_id, status, off_shelf_reason, off_shelf_at,
                     create_at, update_at)
                values ('%s', '旧下架商品', 99.00, 'C2LEGACY', 'OFF_SHELF', 'MANUAL', now(),
                        now(), now())
                """.formatted(OFF_SHELF_GOODS_ID));
        statement.execute("""
                insert into simpleshop_goods_image
                    (id, fk_goods_id, url, is_main, sort_no, create_at)
                values ('GILEGACY1', '%s', '/media/goods/legacy/main.jpg', 1, 1, now())
                """.formatted(GOODS_ID));
        statement.execute("""
                insert into simpleshop_goods_content_block
                    (id, fk_goods_id, block_type, sort_no, text_content, create_at)
                values ('GBLEGACY1', '%s', 'TEXT', 1, '316 不锈钢内胆', now())
                """.formatted(GOODS_ID));
        statement.execute("""
                insert into simpleshop_goods_content_block
                    (id, fk_goods_id, block_type, sort_no, text_content, create_at)
                values ('GBLEGACY2', '%s', 'TEXT', 2, '12 小时保温', now())
                """.formatted(GOODS_ID));
        statement.execute("""
                insert into simpleshop_goods_content_block
                    (id, fk_goods_id, block_type, sort_no, media_url, create_at)
                values ('GBLEGACY3', '%s', 'IMAGE', 3, '/media/goods/legacy/desc.jpg', now())
                """.formatted(GOODS_ID));
        statement.execute("""
                insert into simpleshop_goods_stock (fk_goods_id, available, update_at)
                values ('%s', 7, now()), ('%s', 0, now())
                """.formatted(GOODS_ID, OFF_SHELF_GOODS_ID));
        statement.execute("""
                insert into simpleshop_cart_item (id, fk_buyer_id, fk_goods_id, create_at)
                values ('CILEGACY1', '%s', '%s', now())
                """.formatted(BUYER_ID, GOODS_ID));
        statement.execute("""
                insert into simpleshop_favorite (id, fk_buyer_id, fk_goods_id, create_at)
                values ('FVLEGACY1', '%s', '%s', now())
                """.formatted(BUYER_ID, GOODS_ID));
        statement.execute("""
                insert into simpleshop_order
                    (id, order_no, fk_buyer_id, total_amount, status, create_at, update_at,
                     receiver_name, receiver_phone, receiver_address)
                values ('%s', 'SOLEGACY0001', '%s', 24.60, 'PENDING_PAYMENT', now(), now(),
                        '张三', '13800000000', '某市某路 1 号')
                """.formatted(ORDER_ID, BUYER_ID));
        statement.execute("""
                insert into simpleshop_order_item
                    (id, fk_order_id, fk_goods_id, goods_name, unit_price, quantity)
                values ('OILEGACY1', '%s', '%s', '旧保温杯', 12.30, 2)
                """.formatted(ORDER_ID, GOODS_ID));
    }

    private static void assertSkuGraph(Statement statement) throws Exception {
        assertThat(intOf(statement, "select count(*) from simpleshop_goods_spu"))
                .isEqualTo(2);
        assertThat(intOf(statement, "select count(*) from simpleshop_goods_sku"))
                .isEqualTo(2);
        assertThat(intOf(statement, "select count(*) from simpleshop_goods_stock"))
                .isEqualTo(2);
        // 迁移行沿用旧商品 id，一个旧商品变成一个单变体款
        assertThat(intOf(statement, """
                select count(*) from simpleshop_goods_sku sku
                join simpleshop_goods_spu spu on spu.id = sku.fk_spu_id
                where sku.id = spu.id and sku.spec_text = '' and sku.specs is null
                  and sku.sort_no = 1 and sku.sku_code is null
                """)).isEqualTo(2);
        assertThat(strOf(statement,
                "select price from simpleshop_goods_sku where id = '" + GOODS_ID + "'"))
                .isEqualTo("12.30");
    }

    private static void assertReferencesStillValid(Statement statement) throws Exception {
        assertThat(intOf(statement, """
                select count(*) from simpleshop_goods_stock
                where fk_sku_id = '%s' and available = 7
                """.formatted(GOODS_ID))).isEqualTo(1);
        assertThat(intOf(statement, """
                select count(*) from simpleshop_cart_item where fk_sku_id = '%s'
                """.formatted(GOODS_ID))).isEqualTo(1);
        assertThat(intOf(statement, """
                select count(*) from simpleshop_favorite where fk_sku_id = '%s'
                """.formatted(GOODS_ID))).isEqualTo(1);
        assertThat(intOf(statement, """
                select count(*) from simpleshop_goods_image where fk_spu_id = '%s'
                """.formatted(GOODS_ID))).isEqualTo(1);
        assertThat(intOf(statement, """
                select count(*) from simpleshop_goods_content_block where fk_spu_id = '%s'
                """.formatted(GOODS_ID))).isEqualTo(3);
        // 订单快照逐字段不变，规格快照列对历史行留空
        assertThat(intOf(statement, """
                select count(*) from simpleshop_order_item
                where fk_sku_id = '%s' and goods_name = '旧保温杯'
                  and unit_price = 12.30 and quantity = 2 and sku_spec is null
                """.formatted(GOODS_ID))).isEqualTo(1);
        assertThat(strOf(statement, """
                select total_amount from simpleshop_order where id = '%s'
                """.formatted(ORDER_ID))).isEqualTo("24.60");
    }

    private static void assertSearchColumnsBackfilled(Statement statement) throws Exception {
        assertThat(strOf(statement, """
                select description_text from simpleshop_goods_spu where id = '%s'
                """.formatted(GOODS_ID))).isEqualTo("316 不锈钢内胆\n12 小时保温");
        String searchText = strOf(statement, """
                select search_text from simpleshop_goods_spu where id = '%s'
                """.formatted(GOODS_ID));
        assertThat(searchText).contains("旧保温杯", "316 不锈钢内胆", "12 小时保温");
        // 没有 TEXT 块的款没有描述文本；存量商品的属性留空
        assertThat(intOf(statement,
                "select count(*) from simpleshop_goods_spu where attributes is null"))
                .isEqualTo(2);
        assertThat(intOf(statement, """
                select count(*) from simpleshop_goods_spu
                where id = '%s' and description_text is null
                """.formatted(OFF_SHELF_GOODS_ID))).isEqualTo(1);
    }

    private static int intOf(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }

    private static String strOf(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
