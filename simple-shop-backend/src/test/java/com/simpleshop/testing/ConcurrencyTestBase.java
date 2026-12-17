package com.simpleshop.testing;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.IntFunction;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.address.entity.Address;
import com.simpleshop.address.repository.AddressRepository;
import com.simpleshop.aftersale.repository.AftersaleImageRepository;
import com.simpleshop.aftersale.repository.AftersaleRepository;
import com.simpleshop.account.repository.BuyerAccountRepository;
import com.simpleshop.cart.repository.CartItemRepository;
import com.simpleshop.cart.service.CartService;
import com.simpleshop.cart.service.CartToFavoriteService;
import com.simpleshop.category.entity.CategoryL1;
import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.category.repository.CategoryL1Repository;
import com.simpleshop.category.repository.CategoryL2Repository;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.favorite.repository.FavoriteRepository;
import com.simpleshop.favorite.service.FavoriteService;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.repository.GoodsContentBlockRepository;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.inventory.repository.SkuStockRepository;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderLine;
import com.simpleshop.order.entity.ReceiverSnapshot;
import com.simpleshop.order.enums.OrderStatus;
import com.simpleshop.payment.api.PaymentChannel;
import com.simpleshop.order.repository.OrderItemRepository;
import com.simpleshop.order.repository.OrderRepository;
import com.simpleshop.order.service.BuyerOrderService;
import com.simpleshop.order.service.OrderTimeoutService;
import com.simpleshop.order.service.SellerOrderService;
import com.simpleshop.order.support.OrderNoGenerator;
import com.simpleshop.payment.repository.PaymentRefundRepository;

/**
 * 并发测试基类：无外层测试事务，被测服务在每个线程内开启并提交独立事务。
 * 造数即时提交；每个用例结束后按外键顺序清空业务表，不残留数据。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ConcurrencyTestBase {

    /**
     * V7 迁移种下的系统智能体账号：它是迁移契约，不是用例数据。
     * 清理时按 id 排除——删掉后 Flyway 不会重跑，种子就再也回不来。
     */
    private static final String SYSTEM_AGENT_BUYER_ID = "BA0000000-0000-4000-8000-000000000001";

    /** 夹具统一价。 */
    protected static final BigDecimal DEFAULT_PRICE = new BigDecimal("99.99");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @Autowired protected CategoryL1Repository categoryL1s;
    @Autowired protected CategoryL2Repository categoryL2s;
    @Autowired protected GoodsSpuRepository goodsSpus;
    @Autowired protected GoodsSkuRepository goodsSkus;
    @Autowired protected GoodsImageRepository goodsImages;
    @Autowired protected GoodsContentBlockRepository contentBlocks;
    @Autowired protected SkuStockRepository stockItems;
    @Autowired protected BuyerAccountRepository buyerAccounts;
    @Autowired protected AddressRepository addresses;
    @Autowired protected AftersaleRepository aftersales;
    @Autowired protected AftersaleImageRepository aftersaleImages;
    @Autowired protected OrderRepository orders;
    @Autowired protected OrderItemRepository orderItems;
    @Autowired protected OrderNoGenerator orderNoGenerator;
    @Autowired protected SellerOrderService sellerOrders;
    @Autowired protected BuyerOrderService buyerOrders;
    @Autowired protected OrderTimeoutService timeouts;
    @Autowired protected PaymentRefundRepository paymentRefunds;
    @Autowired protected JdbcTemplate jdbcTemplate;
    @Autowired protected CartItemRepository cartItems;
    @Autowired protected FavoriteRepository favorites;
    @Autowired protected CartService cart;
    @Autowired protected CartToFavoriteService cartToFavorites;
    @Autowired protected FavoriteService favoriteService;

    @AfterEach
    void cleanBusinessTables() {
        // 先删引用商品与买家的行：购物车、收藏、订单项、订单都通过外键 RESTRICT 指向它们。
        cartItems.deleteAllInBatch();
        favorites.deleteAllInBatch();
        // 系统 agent 的账号与默认地址属于 V7 种子：按 id 保留，避免后续用例随执行顺序变化。
        jdbcTemplate.update("delete from simpleshop_address where fk_buyer_id <> ?",
                SYSTEM_AGENT_BUYER_ID);
        // 售后单引用订单项与订单，必须先删，否则外键会拦住下面的删除
        aftersaleImages.deleteAllInBatch();
        aftersales.deleteAllInBatch();
        paymentRefunds.deleteAllInBatch();
        orderItems.deleteAllInBatch();
        orders.deleteAllInBatch();
        contentBlocks.deleteAllInBatch();
        goodsImages.deleteAllInBatch();
        stockItems.deleteAllInBatch();
        goodsSkus.deleteAllInBatch();
        goodsSpus.deleteAllInBatch();
        jdbcTemplate.update("delete from simpleshop_buyer_account where id <> ?",
                SYSTEM_AGENT_BUYER_ID);
        categoryL2s.deleteAllInBatch();
        categoryL1s.deleteAllInBatch();
    }

    protected String unique(String prefix) {
        return prefix + UUID.randomUUID();
    }

    protected String uniquePhone() {
        return "137" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }

    protected CategoryL2 createCategory() {
        CategoryL1 l1 = categoryL1s.saveAndFlush(CategoryL1.create(unique("L1-")));
        return categoryL2s.saveAndFlush(CategoryL2.create(l1, unique("L2-")));
    }

    protected BuyerAccount createBuyer() {
        BuyerAccount buyer = BuyerAccount.register(
                unique("buyer-"), PasswordHasher.hash("Buyer@1234"), uniquePhone());
        return buyerAccounts.saveAndFlush(buyer);
    }

    /** 下单需要选一个已有地址：直接落一条地址行，不走地址接口。 */
    protected Address createAddress(BuyerAccount buyer) {
        return addresses.saveAndFlush(Address.create(
                buyer.getId(), "张三", "13800000000", "北京市朝阳区某路 1 号", true));
    }

    /**
     * 单变体商品夹具：款 + 一个变体（id 复用款 id），库存由调用方指定。
     * 测试里同一个 id 既能当款查详情、又能当 SKU 加购/下单。
     */
    protected GoodsSpu publishedGoods(int stock) {
        GoodsSpu spu = goodsSpus.saveAndFlush(
                GoodsSpu.publish(unique("商品-"), createCategory()));
        insertSku(spu.getId(), DEFAULT_PRICE, stock);
        return spu;
    }

    /** 直接落一个变体：id 与款 id 相同。 */
    protected void insertSku(String id, BigDecimal price, int stock) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        jdbcTemplate.update("""
                insert into simpleshop_goods_sku
                    (id, fk_spu_id, sku_code, price, specs, spec_text, image_url,
                     sort_no, create_at, update_at)
                values (?, ?, null, ?, null, '', null, 1, ?, ?)
                """, id, id, price, now, now);
        stockItems.saveAndFlush(
                com.simpleshop.inventory.entity.SkuStock.initialize(id, stock));
    }

    protected void setStock(GoodsSpu goods, int available) {
        var stock = stockItems.findById(goods.getId())
                .orElseThrow(() -> new IllegalStateException("stock row missing"));
        stock.setAvailable(available);
        stockItems.saveAndFlush(stock);
    }

    protected Order createOrder(BuyerAccount buyer, GoodsSpu goods, int quantity) {
        return orders.saveAndFlush(Order.place(
                orderNoGenerator.next(),
                buyer.getId(),
                new ReceiverSnapshot("张三", "13800000000", "北京市朝阳区某路 1 号"),
                List.of(new OrderLine(
                        goods.getId(), goods.getName(), "", DEFAULT_PRICE, quantity))));
    }

    /** 建一笔已发货订单，用于完成/取消类并发用例。 */
    protected Order shippedOrder(BuyerAccount buyer, GoodsSpu goods, int quantity) {
        Order order = createOrder(buyer, goods, quantity);
        Order managed = orders.findById(order.getId()).orElseThrow();
        managed.pay(PaymentChannel.ALIPAY, LocalDateTime.now(ZoneOffset.UTC));
        managed.confirm();
        managed.prepare();
        managed.ship("顺丰速运", "SF" + order.getId(), null);
        return orders.saveAndFlush(managed);
    }

    protected GoodsSpu reload(GoodsSpu goods) {
        return goodsSpus.findById(goods.getId()).orElseThrow();
    }

    protected OrderStatus orderStatusOf(Order order) {
        return orders.findById(order.getId()).orElseThrow().getStatus();
    }

    /** 并发执行：所有线程在闩锁处同时起跑，返回按线程序的结果。 */
    protected static <T> List<T> runConcurrently(int threads, IntFunction<Callable<T>> taskFactory)
            throws InterruptedException, ExecutionException, TimeoutException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>(threads);
            for (int index = 0; index < threads; index++) {
                Callable<T> task = taskFactory.apply(index);
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>(threads);
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
