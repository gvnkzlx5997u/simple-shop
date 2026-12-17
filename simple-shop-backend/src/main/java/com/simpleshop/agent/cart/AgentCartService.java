package com.simpleshop.agent.cart;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.money.Cents;
import com.simpleshop.agent.support.AgentBuyerFields;
import com.simpleshop.agent.support.PublicUrlBuilder;
import com.simpleshop.common.config.AppProperties;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.text.UtcIso8601;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.goods.api.SkuSnapshot;

/**
 * 智能体 Cart 的读写与响应组装。
 *
 * <p>Cart 只管估算：不校验库存与上下架、不占库存，价格取当前 SKU 价；真正的库存与
 * 可售性由后续 Checkout 的 complete 权威校验。行项沿用请求里的 SKU id，line item id
 * 由本服务生成，全量替换时同一 SKU 复用原 id。
 *
 * <p>过期是绝对时间：创建时写死 expires_at，PUT 只刷新 update_at，不续期。过期与
 * 已取消一律对外表现为 404 CART_NOT_FOUND，不暴露两者区别。
 */
@Service
public class AgentCartService {

    private final AgentCartRepository carts;
    private final AgentCartItemRepository items;
    private final SkuQueryPort skus;
    private final PublicUrlBuilder urls;
    private final AppProperties properties;

    public AgentCartService(
            AgentCartRepository carts,
            AgentCartItemRepository items,
            SkuQueryPort skus,
            PublicUrlBuilder urls,
            AppProperties properties) {
        this.carts = carts;
        this.items = items;
        this.skus = skus;
        this.urls = urls;
        this.properties = properties;
    }

    @Transactional
    public AgentCartResponse create(AgentCartCreateRequest request) {
        List<DesiredLine> desired = lines(request == null ? null : request.lineItems(), false);
        requireSkus(desired);
        AgentCartBuyerRequest rawBuyer = request == null ? null : request.buyer();
        AgentBuyerFields.Values buyer = rawBuyer == null
                ? AgentBuyerFields.Values.EMPTY
                : AgentBuyerFields.parse(
                        rawBuyer.id(), rawBuyer.name(), rawBuyer.email(), rawBuyer.phone());
        Duration ttl = properties.getAgent().getCartTtl();
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalStateException("simple-shop.agent.cart-ttl must be positive");
        }

        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCart cart = AgentCart.create(Ids.next("cart_"),
                buyer.id(), buyer.name(), buyer.email(), buyer.phone(), now, now.plus(ttl));
        carts.saveAndFlush(cart);
        for (DesiredLine line : desired) {
            items.save(AgentCartItem.create(
                    Ids.next("li_"), cart.getId(), line.skuId(), line.quantity(), now));
        }
        items.flush();
        return view(cart);
    }

    @Transactional(readOnly = true)
    public AgentCartResponse get(String id) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCart cart = carts.findById(id)
                .filter(candidate -> candidate.isActiveAt(now))
                .orElseThrow(AgentCartService::cartNotFound);
        return view(cart);
    }

    @Transactional
    public AgentCartResponse replace(String id, AgentCartUpdateRequest request) {
        // 先校验请求，再锁车；无效请求不该占着行锁等事务结束。
        List<DesiredLine> desired = lines(request == null ? null : request.lineItems(), true);
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCart cart = lockActive(id, now);
        requireSkus(desired);
        applyItems(cart, desired, now);
        cart.touch(now);
        carts.saveAndFlush(cart);
        return view(cart);
    }

    @Transactional
    public AgentCartResponse cancel(String id) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCart cart = lockActive(id, now);
        cart.cancel(now);
        carts.saveAndFlush(cart);
        // 返回取消前的最终购物车状态；响应里没有 status，取消动作本身不改变内容。
        return view(cart);
    }

    private AgentCart lockActive(String id, LocalDateTime now) {
        return carts.findByIdForUpdate(id)
                .filter(candidate -> candidate.isActiveAt(now))
                .orElseThrow(AgentCartService::cartNotFound);
    }

    private void applyItems(AgentCart cart, List<DesiredLine> desired, LocalDateTime now) {
        List<AgentCartItem> current = items.findByCartIdOrderByCreateAtAscIdAsc(cart.getId());
        Map<String, AgentCartItem> bySku = new HashMap<>();
        for (AgentCartItem item : current) {
            bySku.put(item.getSkuId(), item);
        }
        Set<String> desiredSkus = new LinkedHashSet<>();
        for (DesiredLine line : desired) {
            desiredSkus.add(line.skuId());
            AgentCartItem existing = bySku.get(line.skuId());
            if (existing == null) {
                items.save(AgentCartItem.create(
                        Ids.next("li_"), cart.getId(), line.skuId(), line.quantity(), now));
            } else if (existing.getQuantity() != line.quantity()) {
                existing.changeQuantity(line.quantity(), now);
            }
        }
        for (AgentCartItem item : current) {
            if (!desiredSkus.contains(item.getSkuId())) {
                items.delete(item);
            }
        }
        items.flush();
    }

    private void requireSkus(List<DesiredLine> desired) {
        if (desired.isEmpty()) {
            return;
        }
        Map<String, SkuSnapshot> found = skus.snapshotsOf(
                desired.stream().map(DesiredLine::skuId).toList());
        for (int index = 0; index < desired.size(); index++) {
            if (!found.containsKey(desired.get(index).skuId())) {
                throw productNotFound("$.line_items[" + index + "].id");
            }
        }
    }

    private AgentCartResponse view(AgentCart cart) {
        List<AgentCartItem> rows = items.findByCartIdOrderByCreateAtAscIdAsc(cart.getId());
        Map<String, SkuSnapshot> snapshots = skus.snapshotsOf(
                rows.stream().map(AgentCartItem::getSkuId).toList());
        long subtotal = 0;
        List<AgentCartLineItem> lineItems = new ArrayList<>(rows.size());
        for (AgentCartItem row : rows) {
            SkuSnapshot sku = snapshots.get(row.getSkuId());
            if (sku == null) {
                // 外键在，正常删不出这种状态；真出现时按商品不存在处理，不返回缺字段的坏响应。
                throw productNotFound(null);
            }
            int unitAmount = Cents.fromYuan(sku.price());
            long lineAmount = (long) unitAmount * row.getQuantity();
            subtotal += lineAmount;
            lineItems.add(new AgentCartLineItem(
                    row.getId(),
                    new AgentCartItemData(sku.id(), sku.name(), unitAmount),
                    row.getQuantity(),
                    List.of(new AgentCartTotal("subtotal", lineAmount))));
        }

        List<AgentCartTotal> totals = List.of(
                new AgentCartTotal("subtotal", subtotal),
                new AgentCartTotal("total", subtotal));
        AgentCartBuyer buyer = cart.getBuyerId() == null
                && cart.getBuyerName() == null
                && cart.getBuyerEmail() == null
                && cart.getBuyerPhone() == null
                ? null
                : new AgentCartBuyer(
                        cart.getBuyerId(), cart.getBuyerName(),
                        cart.getBuyerEmail(), cart.getBuyerPhone());
        return new AgentCartResponse(
                cart.getId(),
                lineItems,
                buyer,
                cart.getCurrency(),
                totals,
                urls.absolute("/cart/" + cart.getId()),
                UtcIso8601.of(cart.getExpiresAt()));
    }

    private static List<DesiredLine> lines(
            List<AgentCartLineItemRequest> raw, boolean lineItemsRequired) {
        if (raw == null) {
            if (lineItemsRequired) {
                throw AgentException.invalidParams("line_items is required", "$.line_items");
            }
            return List.of();
        }
        List<DesiredLine> lines = new ArrayList<>(raw.size());
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < raw.size(); index++) {
            AgentCartLineItemRequest line = raw.get(index);
            String path = "$.line_items[" + index + "]";
            if (line == null) {
                throw AgentException.invalidParams("line item must be an object", path);
            }
            String skuId = line.id() == null ? null : line.id().trim();
            if (skuId == null || skuId.isEmpty()) {
                throw AgentException.invalidParams("id must not be blank", path + ".id");
            }
            if (skuId.length() > 50) {
                throw AgentException.invalidParams(
                        "id must be at most 50 characters", path + ".id");
            }
            Integer quantity = line.quantity();
            if (quantity == null) {
                throw AgentException.invalidParams("quantity is required", path + ".quantity");
            }
            if (quantity < 1) {
                throw AgentException.invalidParams(
                        "quantity must be at least 1", path + ".quantity");
            }
            if (!seen.add(skuId)) {
                throw AgentException.invalidParams("duplicate sku id: " + skuId, path + ".id");
            }
            lines.add(new DesiredLine(skuId, quantity));
        }
        return List.copyOf(lines);
    }

    private static AgentException cartNotFound() {
        return AgentException.invalid(
                HttpStatus.NOT_FOUND, AgentErrorCodes.CART_NOT_FOUND, "cart not found", null);
    }

    private static AgentException productNotFound(String param) {
        return AgentException.invalid(
                HttpStatus.NOT_FOUND, AgentErrorCodes.PRODUCT_NOT_FOUND,
                "product not found", param);
    }

    private record DesiredLine(String skuId, int quantity) {
    }
}
