package com.simpleshop.testing;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.simpleshop.account.entity.BuyerAccount;
import com.simpleshop.address.entity.Address;
import com.simpleshop.address.repository.AddressRepository;
import com.simpleshop.account.repository.BuyerAccountRepository;
import com.simpleshop.account.repository.SellerAccountRepository;
import com.simpleshop.common.auth.PasswordHasher;
import com.simpleshop.common.auth.SessionStore;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.category.entity.CategoryL1;
import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.category.repository.CategoryL1Repository;
import com.simpleshop.category.repository.CategoryL2Repository;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.repository.GoodsContentBlockRepository;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.inventory.entity.SkuStock;
import com.simpleshop.inventory.repository.SkuStockRepository;
import com.simpleshop.order.entity.Order;
import com.simpleshop.order.entity.OrderLine;
import com.simpleshop.order.entity.ReceiverSnapshot;
import com.simpleshop.order.repository.OrderItemRepository;
import com.simpleshop.order.repository.OrderRepository;
import com.simpleshop.order.support.OrderNoGenerator;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public abstract class DataLayerTestBase {

    /** 夹具统一价：只在测试里用，价格规则本身由 GoodsDataTest 覆盖。 */
    protected static final BigDecimal DEFAULT_PRICE = new BigDecimal("99.99");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @Autowired protected SellerAccountRepository sellerAccounts;
    @Autowired protected BuyerAccountRepository buyerAccounts;
    @Autowired protected AddressRepository addresses;
    @Autowired protected CategoryL1Repository categoryL1s;
    @Autowired protected CategoryL2Repository categoryL2s;
    @Autowired protected GoodsSpuRepository goodsSpus;
    @Autowired protected GoodsSkuRepository goodsSkus;
    @Autowired protected GoodsImageRepository goodsImages;
    @Autowired protected GoodsContentBlockRepository contentBlocks;
    @Autowired protected SkuStockRepository stockItems;
    @Autowired protected OrderRepository orders;
    @Autowired protected OrderItemRepository orderItems;
    @Autowired protected OrderNoGenerator orderNoGenerator;
    @Autowired protected EntityManager entityManager;
    @Autowired protected JdbcTemplate jdbcTemplate;
    @Autowired protected MockMvc mockMvc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected SessionStore sessions;

    protected String unique(String prefix) {
        return prefix + UUID.randomUUID();
    }

    /** 手机号现在是账号唯一身份锚：每次造买家都要给新号码，不能共用一个常量。 */
    protected String uniqueBuyerPhone() {
        return "139" + String.format("%08d",
                Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000L));
    }

    /**
     * 测试类默认包在回滚事务里，afterCommit 不会自动触发；需要观察提交后副作用的用例
     * 显式调用本方法，模拟真实提交。测试结束仍会回滚业务数据。
     */
    protected void runAfterCommit() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
    }

    protected CategoryL2 createCategory() {
        CategoryL1 l1 = categoryL1s.saveAndFlush(CategoryL1.create(unique("L1-")));
        return categoryL2s.saveAndFlush(CategoryL2.create(l1, unique("L2-")));
    }

    protected BuyerAccount createBuyer() {
        BuyerAccount buyer = BuyerAccount.register(
                unique("buyer-"), PasswordHasher.hash("Buyer@1234"), uniqueBuyerPhone());
        return buyerAccounts.saveAndFlush(buyer);
    }

    /**
     * 下单要选地址：直接落一条，不走还没实现的地址接口。
     *
     * <p>只有该买家的第一条才是默认——同一买家建两条默认会撞唯一索引。
     */
    protected Address createAddress(BuyerAccount buyer) {
        boolean first = addresses.countByBuyerId(buyer.getId()) == 0;
        return addresses.saveAndFlush(Address.create(
                buyer.getId(), "张三", "13800000000", "北京市朝阳区某路 1 号", first));
    }

    /**
     * 单变体商品夹具：款 + 一个变体，库存 3。
     *
     * <p>变体 id 复用款 id，测试里一个 id 既能当款查详情、又能当 SKU 加购/下单；
     * 线上发布走 {@code SellerGoodsServiceImpl}，两条 id 由各自实体生成，不会重合。
     */
    protected GoodsSpu createGoods(CategoryL2 category) {
        GoodsSpu spu = goodsSpus.saveAndFlush(
                GoodsSpu.publish(unique("商品-"), category));
        insertSku(spu.getId(), spu.getId(), DEFAULT_PRICE, 3);
        return spu;
    }

    /** 直接落一个变体：id 与款 id 相同，测试用同一个 id 直接访问 SKU。 */
    protected GoodsSku insertSku(String spuId, String skuId, BigDecimal price, int stock) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        jdbcTemplate.update("""
                insert into simpleshop_goods_sku
                    (id, fk_spu_id, sku_code, price, specs, spec_text, image_url,
                     sort_no, create_at, update_at)
                values (?, ?, null, ?, null, '', null, 1, ?, ?)
                """, skuId, spuId, price, now, now);
        stockItems.saveAndFlush(SkuStock.initialize(skuId, stock));
        return goodsSkus.findById(skuId).orElseThrow();
    }

    protected void setStock(GoodsSpu goods, int available) {
        SkuStock stock = stockItems.findById(goods.getId())
                .orElseThrow(() -> new IllegalStateException("stock row missing"));
        stock.setAvailable(available);
        stockItems.saveAndFlush(stock);
    }

    /** 直接按领域方法改状态，用于准备「已下架」的夹具。 */
    protected GoodsSpu offShelf(GoodsSpu goods, OffShelfReason reason) {
        GoodsSpu managed = goodsSpus.findById(goods.getId()).orElseThrow();
        managed.offShelf(reason);
        return goodsSpus.saveAndFlush(managed);
    }

    protected void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    /** 建一笔待支付订单：单 SKU、指定数量，用于订单相关测试的夹具。 */
    protected Order createOrder(BuyerAccount buyer, GoodsSpu goods, int quantity) {
        Order order = Order.place(
                orderNoGenerator.next(),
                buyer.getId(),
                receiver(),
                List.of(new OrderLine(
                        goods.getId(), goods.getName(), "", DEFAULT_PRICE, quantity)));
        return orders.saveAndFlush(order);
    }

    /** 订单夹具用的收货快照：订单只认快照，与地址簿无关。 */
    protected ReceiverSnapshot receiver() {
        return new ReceiverSnapshot("张三", "13800000000", "北京市朝阳区某路 1 号");
    }
}
