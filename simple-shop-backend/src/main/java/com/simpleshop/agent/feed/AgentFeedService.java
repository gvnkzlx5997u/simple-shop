package com.simpleshop.agent.feed;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.simpleshop.agent.api.AgentException;
import com.simpleshop.agent.money.Cents;
import com.simpleshop.agent.support.PublicUrlBuilder;
import com.simpleshop.common.text.UtcIso8601;
import com.simpleshop.goods.api.FeedPage;
import com.simpleshop.goods.api.FeedQueryPort;
import com.simpleshop.goods.api.FeedSkuRow;

/**
 * 商品发现：把商品域的只读行翻译成协议对象。
 *
 * <p>三件事只发生在这里、不下沉到商品域：元换分、相对路径绝对化、款属性与变体规格合并。
 * 前两件是「谁对外谁负责」的边界，第三件是 feed 的展示决策。
 *
 * <p>分页参数自己解析而不是复用 {@code PageQuery}：协议默认 50（存量默认 10），
 * 越界要按协议回 400 {@code INVALID_PARAMS}，而 {@code PageQuery} 抛的是五位业务码。
 */
@Service
public class AgentFeedService {

    /** 协议 §2：{@code size} 默认 50、上限 100。 */
    static final int DEFAULT_SIZE = 50;
    static final int MAX_SIZE = 100;

    /** 主图 + 图集合计最多 9 张，与发布时的媒体上限一致；多出来的丢弃。 */
    private static final int MAX_IMAGES = 9;

    private final FeedQueryPort feed;
    private final PublicUrlBuilder urls;

    public AgentFeedService(FeedQueryPort feed, PublicUrlBuilder urls) {
        this.feed = feed;
        this.urls = urls;
    }

    public AgentFeedResponse feed(String rawPage, String rawSize) {
        int page = page(rawPage);
        int size = size(rawSize);
        FeedPage result = feed.page(page, size);
        List<AgentFeedProduct> products = result.items().stream().map(this::product).toList();
        return new AgentFeedResponse(page, size, result.total(), products);
    }

    private AgentFeedProduct product(FeedSkuRow row) {
        return new AgentFeedProduct(
                row.skuId(),
                blankToNull(row.skuCode()),
                row.name(),
                Cents.fromYuan(row.price()),
                row.stock(),
                row.categoryL1Name() + "/" + row.categoryL2Name(),
                feedDescription(row),
                images(row),
                attributes(row),
                UtcIso8601.of(row.createAt()),
                UtcIso8601.of(row.updateAt()));
    }

    /**
     * feed 描述保留商品原文；有定制说明时附上卖家原文与“回 Web 下单”的引导。
     * 不自动判断卖家说明是支持还是不支持，原文为空也不附加，避免虚报定制能力。
     */
    private static String feedDescription(FeedSkuRow row) {
        String description = row.descriptionText() == null ? "" : row.descriptionText();
        String customization = row.customizationDescription();
        if (customization == null || customization.isBlank()) {
            return description;
        }
        String note = customization.trim();
        String guide = "定制说明：" + note + (note.endsWith("。") ? "" : "。");
        if (!note.toUpperCase(Locale.ROOT).contains("WEB")) {
            guide += "如需定制，需回 Web 端下单。";
        }
        return description.isEmpty() ? guide : description + "\n\n" + guide;
    }

    /**
     * 变体主图排第一（它就是这一行的实物样子），其后是款图集；按 URL 去重。
     * 未配置公网前缀时保持相对路径——本地开发可用，线上由部署变量补齐。
     */
    private List<String> images(FeedSkuRow row) {
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        if (row.skuImageUrl() != null && !row.skuImageUrl().isBlank()) {
            urls.add(absolute(row.skuImageUrl()));
        }
        for (String gallery : row.galleryImageUrls()) {
            if (gallery != null && !gallery.isBlank()) {
                urls.add(absolute(gallery));
            }
        }
        return urls.stream().limit(MAX_IMAGES).toList();
    }

    private String absolute(String path) {
        return this.urls.absolute(path);
    }

    /**
     * 变体规格在前、款级属性补位：自然语言里「黑色 500ml」出现得比「316 不锈钢」更频繁，
     * 排前面的键更容易被读的人（或模型）先看到；同 key 以规格为准——规格才是这一行的身份。
     */
    private static Map<String, String> attributes(FeedSkuRow row) {
        Map<String, String> merged = new LinkedHashMap<>();
        merged.putAll(row.variantAttributes());
        row.productAttributes().forEach(merged::putIfAbsent);
        return merged;
    }

    private static int page(String raw) {
        if (raw == null || raw.isBlank()) {
            return 1;
        }
        int value = parse(raw, "page");
        if (value < 1) {
            throw AgentException.invalidParams("page must be at least 1", "page");
        }
        return value;
    }

    private static int size(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_SIZE;
        }
        int value = parse(raw, "size");
        if (value < 1 || value > MAX_SIZE) {
            throw AgentException.invalidParams("size must be between 1 and " + MAX_SIZE, "size");
        }
        return value;
    }

    private static int parse(String raw, String param) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException exception) {
            throw AgentException.invalidParams(param + " must be an integer", param);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
