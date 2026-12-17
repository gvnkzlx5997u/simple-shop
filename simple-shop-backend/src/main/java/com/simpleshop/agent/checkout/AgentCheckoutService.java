package com.simpleshop.agent.checkout;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.account.api.BuyerAccountPort;
import com.simpleshop.address.api.AddressPort;
import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.money.Cents;
import com.simpleshop.agent.support.AgentBuyerFields;
import com.simpleshop.agent.support.PublicUrlBuilder;
import com.simpleshop.common.auth.AgentPaths;
import com.simpleshop.common.id.Ids;
import com.simpleshop.common.protocol.AgentErrorCodes;
import com.simpleshop.common.text.TextRules;
import com.simpleshop.common.time.DatabaseTimeProvider;
import com.simpleshop.goods.api.SkuQueryPort;
import com.simpleshop.goods.api.SkuSnapshot;
import com.simpleshop.order.api.AgentOrderLine;
import com.simpleshop.order.api.AgentOrderPort;
import com.simpleshop.order.api.AgentOrderRequest;
import com.simpleshop.order.api.AgentOrderSummary;
import com.simpleshop.order.api.AgentReceiver;

/**
 * 智能体结算会话的业务逻辑：开单、改单、查单、取消与确认下单。
 *
 * <p>会话只管结算定稿与状态；真正的库存校验扣减只在 complete 发生一次。
 * 修改路径都先锁会话行，再改内容；终态不再接受任何修改。complete 在同一事务里
 * 先扣库存、再经订单域端口落单，最后把会话冻结为 completed——任一步失败整体回滚。
 */
@Service
public class AgentCheckoutService {

    private static final String CURRENCY = "CNY";

    private final AgentCheckoutSessionRepository sessions;
    private final AgentCheckoutSessionItemRepository items;
    private final SkuQueryPort skus;
    private final AgentStockDeductor stockDeductor;
    private final AgentOrderPort orderPort;
    private final BuyerAccountPort buyerAccounts;
    private final AddressPort addresses;
    private final PublicUrlBuilder urls;

    public AgentCheckoutService(
            AgentCheckoutSessionRepository sessions,
            AgentCheckoutSessionItemRepository items,
            SkuQueryPort skus,
            AgentStockDeductor stockDeductor,
            AgentOrderPort orderPort,
            BuyerAccountPort buyerAccounts,
            AddressPort addresses,
            PublicUrlBuilder urls) {
        this.sessions = sessions;
        this.items = items;
        this.skus = skus;
        this.stockDeductor = stockDeductor;
        this.orderPort = orderPort;
        this.buyerAccounts = buyerAccounts;
        this.addresses = addresses;
        this.urls = urls;
    }

    @Transactional
    public AgentCheckoutSessionResponse create(AgentCheckoutCreateRequest request) {
        List<DesiredLine> desired = parseLines(request == null ? null : request.lineItems());
        parseCurrency(request == null ? null : request.currency());
        BuyerInfo buyer = parseBuyer(request == null ? null : request.buyer());
        Map<String, SkuSnapshot> snapshots = requireSnapshots(desired);

        LocalDateTime now = DatabaseTimeProvider.utcNow();
        String sessionId = newSessionId(now);
        AgentCheckoutSession session = AgentCheckoutSession.create(
                sessionId, buyer.id(), buyer.name(), buyer.email(), buyer.phone(), now);
        sessions.saveAndFlush(session);
        for (DesiredLine line : desired) {
            SkuSnapshot sku = snapshots.get(line.skuId());
            items.save(AgentCheckoutSessionItem.create(
                    Ids.next("SI"),
                    sessionId,
                    sku.id(),
                    sku.name(),
                    sku.specText(),
                    line.quantity(),
                    sku.price(),
                    now));
        }
        items.flush();
        return view(session);
    }

    @Transactional(readOnly = true)
    public AgentCheckoutSessionResponse get(String id) {
        if (id == null || id.isBlank()) {
            throw sessionNotFound();
        }
        AgentCheckoutSession session = sessions.findById(id)
                .filter(candidate -> !candidate.isCanceled())
                .orElseThrow(AgentCheckoutService::sessionNotFound);
        return view(session);
    }

    @Transactional
    public AgentCheckoutSessionResponse update(String id, AgentCheckoutUpdateRequest request) {
        // 先校验请求形状，再锁会话；无效请求不该占着行锁等事务结束。
        List<DesiredLine> desired = parseLines(request == null ? null : request.lineItems());
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCheckoutSession session = lockEditable(id);
        Map<String, SkuSnapshot> snapshots = requireSnapshots(desired);

        List<AgentCheckoutSessionItem> current =
                items.findBySessionIdOrderByCreateAtAscIdAsc(session.getId());
        Map<String, AgentCheckoutSessionItem> bySku = new HashMap<>();
        for (AgentCheckoutSessionItem item : current) {
            bySku.put(item.getSkuId(), item);
        }
        Set<String> desiredSkus = new LinkedHashSet<>();
        for (DesiredLine line : desired) {
            desiredSkus.add(line.skuId());
            AgentCheckoutSessionItem existing = bySku.get(line.skuId());
            if (existing == null) {
                // 新加入的行按更新当下的商品名、规格与现价拍快照。
                SkuSnapshot sku = snapshots.get(line.skuId());
                items.save(AgentCheckoutSessionItem.create(
                        Ids.next("SI"),
                        session.getId(),
                        sku.id(),
                        sku.name(),
                        sku.specText(),
                        line.quantity(),
                        sku.price(),
                        now));
            } else if (existing.getQuantity() != line.quantity()) {
                // 老行只改数量：名称、规格与单价快照保持不变。
                existing.changeQuantity(line.quantity(), now);
            }
        }
        for (AgentCheckoutSessionItem item : current) {
            if (!desiredSkus.contains(item.getSkuId())) {
                items.delete(item);
            }
        }
        session.touch(now);
        items.flush();
        sessions.saveAndFlush(session);
        return view(session);
    }

    @Transactional
    public AgentCheckoutSessionResponse complete(String id, AgentCheckoutCompleteRequest request) {
        BuyerInfo requestBuyer = parseBuyer(request == null ? null : request.buyer());
        ShippingInfo shipping = parseShipping(
                request == null ? null : request.shippingAddress());
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCheckoutSession session = sessions.findByIdForUpdate(id == null ? "" : id)
                .orElseThrow(AgentCheckoutService::sessionNotFound);
        if (session.isCanceled()) {
            throw sessionNotFound();
        }
        if (session.isCompleted()) {
            throw orderExists(session);
        }

        List<AgentCheckoutSessionItem> rows =
                items.findBySessionIdOrderByCreateAtAscIdAsc(session.getId());
        if (rows.isEmpty()) {
            // 创建与更新都拒绝空清单，走到这里说明数据被绕过接口改坏了。
            throw new IllegalStateException("checkout session has no line items: " + session.getId());
        }
        session.rememberBuyerIfAbsent(
                requestBuyer.id(), requestBuyer.name(), requestBuyer.email(), requestBuyer.phone());

        // 手机号是隐式注册的身份锚，订单必须归属一个真实注册账号。
        String phone = session.getAgentBuyerPhone();
        if (phone == null) {
            throw AgentException.invalidParams(
                    "buyer.phone is required for checkout", "$.buyer.phone");
        }
        String buyerId = buyerAccounts.resolveOrCreateByPhone(phone);
        AgentReceiver receiver = resolveReceiver(shipping, buyerId, session, phone);

        // 先校验并扣减库存，再经订单域端口落单；同一事务，任一步失败全部回滚。
        stockDeductor.deductForComplete(rows);
        List<AgentOrderLine> lines = rows.stream()
                .map(row -> new AgentOrderLine(
                        row.getSkuId(), row.getGoodsName(), row.getSkuSpec(),
                        row.getUnitPrice(), row.getQuantity()))
                .toList();
        orderPort.placeAgentOrder(new AgentOrderRequest(
                session.getId(), session.getAgentBuyerRef(), buyerId, receiver, lines));

        session.complete(now);
        sessions.saveAndFlush(session);
        return view(session);
    }

    /** complete 带了 shipping_address 就用它；没带则用买家账号默认地址；都没有则落占位地址。 */
    private AgentReceiver resolveReceiver(
            ShippingInfo shipping, String buyerId, AgentCheckoutSession session, String phone) {
        if (shipping != null) {
            return new AgentReceiver(shipping.recipient(), shipping.phone(), shipping.address());
        }
        return addresses.findDefault(buyerId)
                .map(address -> new AgentReceiver(
                        address.receiverName(), address.receiverPhone(), address.detailAddress()))
                .orElseGet(() -> AgentReceiver.pending(session.getAgentBuyerName(), phone));
    }

    @Transactional
    public AgentCheckoutSessionResponse cancel(String id) {
        LocalDateTime now = DatabaseTimeProvider.utcNow();
        AgentCheckoutSession session = sessions.findByIdForUpdate(id == null ? "" : id)
                .orElseThrow(AgentCheckoutService::sessionNotFound);
        if (!session.isInProgress()) {
            throw AgentException.invalid(
                    HttpStatus.METHOD_NOT_ALLOWED, AgentErrorCodes.SESSION_NOT_CANCELABLE,
                    "会话已不可取消", null);
        }
        session.cancel(now);
        sessions.saveAndFlush(session);
        return view(session);
    }

    /**
     * 锁住仍处于进行中的会话；不存在或已取消都按不存在处理，已完成则回 409 带原订单。
     */
    private AgentCheckoutSession lockEditable(String id) {
        AgentCheckoutSession session = sessions.findByIdForUpdate(id == null ? "" : id)
                .orElseThrow(AgentCheckoutService::sessionNotFound);
        if (session.isCanceled()) {
            throw sessionNotFound();
        }
        if (session.isCompleted()) {
            throw orderExists(session);
        }
        return session;
    }

    private Map<String, SkuSnapshot> requireSnapshots(List<DesiredLine> desired) {
        List<String> ids = desired.stream().map(DesiredLine::skuId).toList();
        Map<String, SkuSnapshot> found = skus.snapshotsOf(ids);
        for (int index = 0; index < desired.size(); index++) {
            if (!found.containsKey(desired.get(index).skuId())) {
                throw AgentException.invalid(
                        HttpStatus.NOT_FOUND, AgentErrorCodes.PRODUCT_NOT_FOUND,
                        "product not found", "$.line_items[" + index + "].id");
            }
        }
        return found;
    }

    private AgentCheckoutSessionResponse view(AgentCheckoutSession session) {
        List<AgentCheckoutSessionItem> rows =
                items.findBySessionIdOrderByCreateAtAscIdAsc(session.getId());
        long subtotal = 0;
        List<AgentCheckoutLineItem> lineItems = new ArrayList<>(rows.size());
        for (AgentCheckoutSessionItem row : rows) {
            int unitPrice = Cents.fromYuan(row.getUnitPrice());
            long lineTotal = (long) unitPrice * row.getQuantity();
            subtotal += lineTotal;
            lineItems.add(new AgentCheckoutLineItem(
                    row.getSkuId(), row.getGoodsName(), row.getQuantity(), unitPrice, lineTotal));
        }

        List<AgentCheckoutLink> links = List.of(
                new AgentCheckoutLink("self", urls.absolute(sessionPath(session.getId()))),
                new AgentCheckoutLink("complete", urls.absolute(sessionPath(session.getId()) + "/complete")));

        AgentCheckoutOrder order = null;
        if (session.isCompleted()) {
            AgentOrderSummary summary = orderPort.findByCheckoutSessionId(session.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "completed checkout session has no order: " + session.getId()));
            order = toOrderView(session.getId(), summary);
        }
        return new AgentCheckoutSessionResponse(
                session.getId(),
                statusValue(session.getStatus()),
                session.getCurrency(),
                lineItems,
                List.of(new AgentCheckoutTotal("subtotal", subtotal)),
                List.of(),
                links,
                order);
    }

    private AgentOrderExistsException orderExists(AgentCheckoutSession session) {
        AgentOrderSummary summary = orderPort.findByCheckoutSessionId(session.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "completed checkout session has no order: " + session.getId()));
        return new AgentOrderExistsException(toOrderView(session.getId(), summary));
    }

    private AgentCheckoutOrder toOrderView(String sessionId, AgentOrderSummary summary) {
        return new AgentCheckoutOrder(
                summary.id(), sessionId, urls.absolute("/orders/" + summary.id()));
    }

    private static String sessionPath(String sessionId) {
        return AgentPaths.checkoutSessions() + "/" + sessionId;
    }

    private static String statusValue(AgentCheckoutSessionStatus status) {
        return switch (status) {
            case IN_PROGRESS -> "in_progress";
            case COMPLETED -> "completed";
            case CANCELED -> "canceled";
        };
    }

    private static String newSessionId(LocalDateTime now) {
        return "cs_" + now.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE)
                + "_" + UUID.randomUUID();
    }

    private static List<DesiredLine> parseLines(List<AgentCheckoutLineItemRequest> raw) {
        if (raw == null || raw.isEmpty()) {
            throw AgentException.invalidParams(
                    "line_items must contain at least one item", "$.line_items");
        }
        List<DesiredLine> lines = new ArrayList<>(raw.size());
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < raw.size(); index++) {
            AgentCheckoutLineItemRequest line = raw.get(index);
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

    private static String parseCurrency(String raw) {
        if (raw == null) {
            return CURRENCY;
        }
        String value = raw.trim();
        if (!CURRENCY.equals(value)) {
            throw AgentException.invalidParams("currency must be CNY", "$.currency");
        }
        return value;
    }

    private static BuyerInfo parseBuyer(AgentCheckoutBuyerRequest buyer) {
        if (buyer == null) {
            return BuyerInfo.EMPTY;
        }
        AgentBuyerFields.Values values = AgentBuyerFields.parse(
                buyer.id(), buyer.name(), buyer.email(), buyer.phone());
        return new BuyerInfo(values.id(), values.name(), values.email(), values.phone());
    }

    private static ShippingInfo parseShipping(AgentShippingAddressRequest shipping) {
        if (shipping == null) {
            return null;
        }
        String recipient = requiredLine(shipping.recipient(), 50,
                "shipping_address.recipient is invalid", "$.shipping_address.recipient");
        String phone = requiredPhone(shipping.phone(), "$.shipping_address.phone");
        String address = requiredLine(shipping.address(), 200,
                "shipping_address.address is invalid", "$.shipping_address.address");
        return new ShippingInfo(recipient, phone, address);
    }

    private static String requiredLine(String raw, int max, String message, String path) {
        String value = TextRules.trimToNull(raw);
        if (value == null
                || TextRules.charCount(value) > max
                || TextRules.containsLineBreak(value)
                || TextRules.containsControlChar(value)
                || TextRules.containsAngleBracket(value)) {
            throw AgentException.invalidParams(message, path);
        }
        return value;
    }

    private static String requiredPhone(String raw, String path) {
        String value = TextRules.trimToNull(raw);
        if (value == null
                || !value.matches("[0-9-]{7,20}")
                || value.chars().filter(Character::isDigit).count() < 7) {
            throw AgentException.invalidParams("shipping_address.phone is invalid", path);
        }
        return value;
    }

    private static AgentException sessionNotFound() {
        return AgentException.invalid(
                HttpStatus.NOT_FOUND, AgentErrorCodes.SESSION_NOT_FOUND,
                "checkout session not found", null);
    }

    private record DesiredLine(String skuId, int quantity) {
    }

    private record BuyerInfo(String id, String name, String email, String phone) {
        private static final BuyerInfo EMPTY = new BuyerInfo(null, null, null, null);
    }

    private record ShippingInfo(String recipient, String phone, String address) {
    }
}
