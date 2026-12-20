package com.simpleshop.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.account.entity.SellerAccount;
import com.simpleshop.address.entity.Address;
import com.simpleshop.aftersale.entity.Aftersale;
import com.simpleshop.aftersale.entity.AftersaleImage;
import com.simpleshop.cart.entity.CartItem;
import com.simpleshop.category.entity.CategoryL1;
import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.favorite.entity.Favorite;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.entity.GoodsContentBlock;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.inventory.entity.SkuStock;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderItem;
import com.simpleshop.payment.entity.PaymentRefund;

/**
 * 空库迁移验证：在一次性 MySQL 里跑 V1→V12，再用 Hibernate 的 validate 校验实体与表结构。
 *
 * <p>默认在 Testcontainers 容器里执行；{@code -Plocal-mysql} 时在本机 MySQL 上创建
 * 一个随机命名的临时库，验证完立即删除，不碰 {@code simple_shop} / {@code simple_shop_test}。
 */
class MigrationTest {

    private static final List<Class<?>> ENTITIES = List.of(
            CategoryL1.class, CategoryL2.class,
            GoodsSpu.class, GoodsSku.class, GoodsImage.class, GoodsContentBlock.class,
            SkuStock.class,
            SellerAccount.class, BuyerAccount.class,
            Order.class, OrderItem.class,
            CartItem.class, Favorite.class,
            Address.class, Aftersale.class, AftersaleImage.class, PaymentRefund.class);

    @Test
    @DisplayName("空库可从 V1 迁移到最新，并通过 Hibernate 全部校验")
    void migratesEmptyDatabase() throws Exception {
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
        verifyLocalDatabase();
    }

    private static void verifyLocalDatabase() throws Exception {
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
        String database = "simple_shop_migration_" + UUID.randomUUID().toString().replace("-", "");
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
        Flyway flyway = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .load();
        flyway.migrate();

        assertThat(flyway.info().applied()).hasSize(12);
        assertSchema(url, user, password);
        validateWithHibernate(url, user, password);
    }

    private static void assertSchema(String url, String user, String password) throws Exception {
        try (Connection connection = DriverManager.getConnection(url, user, password);
                Statement statement = connection.createStatement()) {
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() and table_name like 'simpleshop_%'"))
                    .isEqualTo(25);
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_intention', 'simpleshop_intention_history', "
                            + "'simpleshop_goods_history', 'simpleshop_goods_queue_sequence')"))
                    .isZero();
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_order', 'simpleshop_order_item', "
                            + "'simpleshop_cart_item', 'simpleshop_favorite')"))
                    .isEqualTo(4);
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_address', 'simpleshop_aftersale', "
                            + "'simpleshop_aftersale_image', 'simpleshop_payment_refund')"))
                    .isEqualTo(4);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_goods_spu' "
                            + "and column_name in ('off_shelf_reason', 'off_shelf_at', 'description_text', 'attributes', 'search_text')"))
                    .isEqualTo(5);
            // V12：商品款的定制描述与售后政策两个卖家自配文本列
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_goods_spu' "
                            + "and column_name in ('customization_description', 'aftersale_policy')"))
                    .isEqualTo(2);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_order' "
                            + "and column_name in ('receiver_name', 'receiver_phone', "
                            + "'receiver_address', 'payment_channel', 'paid_at', 'carrier', "
                            + "'tracking_no', 'logistics_remark')"))
                    .isEqualTo(8);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_buyer_account' "
                            + "and column_name = 'default_location'"))
                    .isZero();
            assertThat(count(statement,
                    "select count(*) from simpleshop_seller_account where account = 'seller'"))
                    .isEqualTo(1);
            // V5：退款流水支持异步状态与售后退款
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_payment_refund' "
                            + "and column_name in ('status', 'gateway_refund_no', 'ref_id')"))
                    .isEqualTo(3);
            // V6：会话落库与接入密钥。会话只存令牌摘要，且有绝对过期与撤销时间。
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_session' "
                            + "and column_name in ('token_hash', 'principal_type', "
                            + "'absolute_expires_at', 'revoked_at')"))
                    .isEqualTo(4);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_session' "
                            + "and column_name in ('token', 'password')"))
                    .isZero();
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_agent_api_key'"))
                    .isEqualTo(1);
            // V7：交易底座。5 张新表、订单 5 个新列，以及系统 agent 账号与它的默认地址。
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_idempotency_record', 'simpleshop_agent_cart', "
                            + "'simpleshop_agent_cart_item', 'simpleshop_checkout_session', "
                            + "'simpleshop_checkout_session_item')"))
                    .isEqualTo(5);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_order' "
                            + "and column_name in ('source', 'agent_buyer_ref', "
                            + "'checkout_session_id', 'stock_deducted_at', 'stock_restored_at')"))
                    .isEqualTo(5);
            // 存量订单由 DEFAULT 'WEB' 归位，不允许出现「既不是 WEB 也不是 AGENT」的来源。
            assertThat(count(statement,
                    "select count(*) from simpleshop_order where source not in ('WEB', 'AGENT')"))
                    .isZero();
            // V11：V7 旧口径的 platform-agent 与默认地址已删除；新口径只挂真实买家。
            assertThat(count(statement,
                    "select count(*) from simpleshop_buyer_account where username = 'platform-agent'"))
                    .isZero();
            assertThat(count(statement,
                    "select count(*) from simpleshop_address "
                            + "where fk_buyer_id = 'BA0000000-0000-4000-8000-000000000001'"))
                    .isZero();
            assertThat(count(statement,
                    "select count(*) from flyway_schema_history where success = 1"))
                    .isEqualTo(12);
            // V8：商品两级化。款表、变体表、SKU 价格与规格、订单项规格快照。
            assertThat(count(statement,
                    "select count(*) from information_schema.tables "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_goods_spu', 'simpleshop_goods_sku')"))
                    .isEqualTo(2);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_goods_sku' "
                            + "and column_name in ('price', 'specs', 'spec_text', 'sku_code', 'image_url', 'sort_no')"))
                    .isEqualTo(6);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_goods_spu' "
                            + "and column_name = 'price'"))
                    .isZero();

            // V9：买家身份与隐式注册。会话补记 email/phone，购物车 buyer 四字段，手机号可查。
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_checkout_session' "
                            + "and column_name in ('agent_buyer_email', 'agent_buyer_phone')"))
                    .isEqualTo(2);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_agent_cart' "
                            + "and column_name in ('buyer_id', 'buyer_name', 'buyer_phone')"))
                    .isEqualTo(3);
            assertThat(count(statement,
                    "select count(*) from information_schema.statistics "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_buyer_account' "
                            + "and index_name = 'idx_buyer_phone' and non_unique = 1"))
                    .isZero();
            // V10：手机号唯一（先去掉历史短横）并新增验证码表。
            assertThat(count(statement,
                    "select count(*) from information_schema.statistics "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_buyer_account' "
                            + "and index_name = 'uk_buyer_phone' and non_unique = 0"))
                    .isEqualTo(1);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_phone_verification_code' "
                            + "and column_name in ('phone', 'purpose', 'code_hash', 'expires_at', "
                            + "'consumed_at', 'attempt_count', 'create_at')"))
                    .isEqualTo(7);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() "
                            + "and table_name = 'simpleshop_phone_verification_code' "
                            + "and column_name = 'code'"))
                    .isZero();
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name = 'simpleshop_order_item' "
                            + "and column_name in ('fk_sku_id', 'sku_spec')"))
                    .isEqualTo(2);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_goods_stock', 'simpleshop_cart_item', "
                            + "'simpleshop_favorite', 'simpleshop_agent_cart_item', "
                            + "'simpleshop_checkout_session_item') "
                            + "and column_name = 'fk_sku_id'"))
                    .isEqualTo(5);
            assertThat(count(statement,
                    "select count(*) from information_schema.columns "
                            + "where table_schema = database() and table_name in ("
                            + "'simpleshop_goods_image', 'simpleshop_goods_content_block') "
                            + "and column_name = 'fk_spu_id'"))
                    .isEqualTo(2);
        }
    }

    private static int count(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }

    private static void validateWithHibernate(String url, String user, String password) {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.driver_class", "com.mysql.cj.jdbc.Driver")
                .applySetting("hibernate.connection.url", url)
                .applySetting("hibernate.connection.username", user)
                .applySetting("hibernate.connection.password", password)
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.hbm2ddl.auto", "validate")
                .build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            ENTITIES.forEach(sources::addAnnotatedClass);
            SessionFactory factory = sources.buildMetadata().buildSessionFactory();
            factory.close();
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
