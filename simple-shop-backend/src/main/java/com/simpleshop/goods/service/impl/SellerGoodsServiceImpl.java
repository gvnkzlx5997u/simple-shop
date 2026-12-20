package com.simpleshop.goods.service.impl;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.simpleshop.category.entity.CategoryL2;
import com.simpleshop.category.service.CategoryService;
import com.simpleshop.common.api.BusinessException;
import com.simpleshop.common.api.ErrorCode;
import com.simpleshop.common.audit.OperationLogService;
import com.simpleshop.goods.dto.GoodsDetailData;
import com.simpleshop.goods.dto.GoodsPublishRequest;
import com.simpleshop.goods.dto.GoodsSkuRequest;
import com.simpleshop.goods.dto.GoodsUpdateRequest;
import com.simpleshop.goods.entity.GoodsContentBlock;
import com.simpleshop.goods.entity.GoodsImage;
import com.simpleshop.goods.entity.GoodsSku;
import com.simpleshop.goods.entity.GoodsSpu;
import com.simpleshop.goods.enums.ContentBlockType;
import com.simpleshop.goods.enums.OffShelfReason;
import com.simpleshop.goods.repository.GoodsContentBlockRepository;
import com.simpleshop.goods.repository.GoodsImageRepository;
import com.simpleshop.goods.repository.GoodsSkuRepository;
import com.simpleshop.goods.repository.GoodsSpuRepository;
import com.simpleshop.goods.service.GoodsCatalogReader;
import com.simpleshop.goods.service.GoodsPublishPreparer;
import com.simpleshop.goods.service.GoodsSearchTextBuilder;
import com.simpleshop.goods.service.SellerGoodsService;
import com.simpleshop.goods.support.GoodsRules;
import com.simpleshop.goods.support.SpecItem;
import com.simpleshop.inventory.api.StockPort;

/**
 * 卖家商品写操作：一次发布「一款 + N 个变体」，库存按变体独立加锁。
 *
 * <p>库存写入的三条口径：在售改某变体为 0 只让该变体不可售，全部变体为 0 才触发款下架；
 * 库存耗尽下架的款，任一变体补到大于 0 即自动上架；手动下架后库存只读。
 *
 * <p>价格与规格发布后不可改：订单项、购物车都按 SKU 快照，允许改价会让历史与在途数据
 * 出现两套价。停售某个变体用库存 0 表达，不引入第二套上下架状态。
 */
@Service
public class SellerGoodsServiceImpl implements SellerGoodsService {

    private final GoodsSpuRepository spus;
    private final GoodsSkuRepository skus;
    private final GoodsImageRepository images;
    private final GoodsContentBlockRepository contentBlocks;
    private final CategoryService categories;
    private final GoodsPublishPreparer preparer;
    private final GoodsCatalogReader catalog;
    private final StockPort stockPort;
    private final OperationLogService audit;

    public SellerGoodsServiceImpl(
            GoodsSpuRepository spus,
            GoodsSkuRepository skus,
            GoodsImageRepository images,
            GoodsContentBlockRepository contentBlocks,
            CategoryService categories,
            GoodsPublishPreparer preparer,
            GoodsCatalogReader catalog,
            StockPort stockPort,
            OperationLogService audit) {
        this.spus = spus;
        this.skus = skus;
        this.images = images;
        this.contentBlocks = contentBlocks;
        this.categories = categories;
        this.preparer = preparer;
        this.catalog = catalog;
        this.stockPort = stockPort;
        this.audit = audit;
    }

    @Override
    @Transactional
    public GoodsDetailData publish(GoodsPublishRequest request) {
        String name = GoodsRules.name(request.name());
        CategoryL2 category = requireLeafCategory(request.categoryId());
        GoodsPublishPreparer.Prepared prepared = preparer.prepare(
                request.mainImage(), request.galleryImages(), request.description());
        List<String> textBlocks = textBlocksOf(prepared.blocks());
        if (textBlocks.isEmpty()) {
            // feed 的 description 来自这段文本；没有文本块的商品在智能体侧等于「不可发现」。
            throw new BusinessException(ErrorCode.GOODS_DESCRIPTION_INVALID,
                    "at least one text description block is required");
        }
        String descriptionText = GoodsSearchTextBuilder.descriptionText(textBlocks);
        List<SpecItem> attributes = GoodsRules.attributes(request.attributes());

        GoodsSpu spu = GoodsSpu.publish(name, category);
        SkuPlan plan = planSkus(spu, request.skus());
        spu.applyContent(
                descriptionText, attributes,
                GoodsSearchTextBuilder.build(name, descriptionText, attributes, plan.skus()));
        spu.applyNotes(
                GoodsRules.customText(request.customizationDescription()),
                GoodsRules.customText(request.aftersalePolicy()));

        // 主键是应用分配的，Spring Data 会走 merge：必须接住返回的受管实例，
        // 否则 @PrePersist 写入的 create_at/update_at 留在副本上，响应里会是 null。
        spu = spus.saveAndFlush(spu);
        skus.saveAllAndFlush(plan.skus());
        for (int index = 0; index < plan.skus().size(); index++) {
            stockPort.initialize(plan.skus().get(index).getId(), plan.stocks().get(index));
        }

        List<GoodsImage> imageRows = imageRows(spu, prepared.images());
        List<GoodsContentBlock> blockRows = blockRows(spu, prepared.blocks());
        if (!imageRows.isEmpty()) {
            images.saveAllAndFlush(imageRows);
        }
        if (!blockRows.isEmpty()) {
            contentBlocks.saveAllAndFlush(blockRows);
        }

        audit.log(OperationLogService.PUBLISH_GOODS,
                OperationLogService.TARGET_GOODS, spu.getId());
        return catalog.detail(spu);
    }

    /**
     * 发布后编辑款级字段。SKU、价格与库存不变：价格与规格是订单、购物车的快照来源，
     * 发布后改价会让在途数据出现两套价；描述块整批替换，其余字段按提交值覆盖。
     */
    @Override
    @Transactional
    public GoodsDetailData edit(String id, GoodsUpdateRequest request) {
        String name = GoodsRules.name(request.name());
        CategoryL2 category = requireLeafCategory(request.categoryId());
        GoodsPublishPreparer.Prepared prepared = preparer.prepare(
                null, List.of(), request.description());
        List<String> textBlocks = textBlocksOf(prepared.blocks());
        if (textBlocks.isEmpty()) {
            throw new BusinessException(ErrorCode.GOODS_DESCRIPTION_INVALID,
                    "at least one text description block is required");
        }
        String descriptionText = GoodsSearchTextBuilder.descriptionText(textBlocks);
        List<SpecItem> attributes = GoodsRules.attributes(request.attributes());
        String customizationDescription =
                GoodsRules.customText(request.customizationDescription());
        String aftersalePolicy = GoodsRules.customText(request.aftersalePolicy());

        GoodsSpu spu = lockSpu(id);
        List<GoodsSku> variants = skus.findBySpu_IdOrderBySortNoAsc(spu.getId());
        spu.editBasics(
                name, category, descriptionText, attributes,
                GoodsSearchTextBuilder.build(name, descriptionText, attributes, variants),
                customizationDescription, aftersalePolicy);
        spus.saveAndFlush(spu);

        // 描述块整体替换：先删并落库，再插新块，避免同一 (款, sort_no) 撞唯一键。
        List<GoodsContentBlock> oldBlocks =
                contentBlocks.findBySpu_IdOrderBySortNoAsc(spu.getId());
        if (!oldBlocks.isEmpty()) {
            contentBlocks.deleteAll(oldBlocks);
            contentBlocks.flush();
        }
        List<GoodsContentBlock> freshBlocks = blockRows(spu, prepared.blocks());
        if (!freshBlocks.isEmpty()) {
            contentBlocks.saveAllAndFlush(freshBlocks);
        }

        audit.log(OperationLogService.UPDATE_GOODS,
                OperationLogService.TARGET_GOODS, spu.getId());
        return catalog.detail(spu);
    }

    @Override
    @Transactional
    public GoodsDetailData updateStock(String id, String skuId, Integer stockValue) {
        int stock = GoodsRules.adjustStock(stockValue);
        GoodsSpu spu = lockSpu(id);
        GoodsSku sku = skus.findByIdAndSpu_Id(requireId(skuId), spu.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.GOODS_SKU_NOT_FOUND));

        if (spu.isOnSale()) {
            applyOnSaleStock(spu, sku, stock);
        } else if (spu.isRestockable()) {
            restock(spu, sku, stock);
        } else {
            throw new BusinessException(ErrorCode.GOODS_STATUS_MISMATCH);
        }
        spus.saveAndFlush(spu);
        audit.log(OperationLogService.UPDATE_STOCK,
                OperationLogService.TARGET_GOODS, spu.getId());
        return catalog.detail(spu);
    }

    @Override
    @Transactional
    public GoodsDetailData offShelf(String id) {
        GoodsSpu spu = lockSpu(id);
        if (!spu.isOnSale()) {
            throw new BusinessException(ErrorCode.GOODS_NOT_ON_SALE);
        }
        spu.offShelf(OffShelfReason.MANUAL);
        spus.saveAndFlush(spu);
        audit.log(OperationLogService.OFF_SHELF_GOODS,
                OperationLogService.TARGET_GOODS, spu.getId());
        return catalog.detail(spu);
    }

    /** 所有状态都允许改挂类别：手动下架的款否则会永久引用类别，导致类别删不掉。 */
    @Override
    @Transactional
    public GoodsDetailData changeCategory(String id, String categoryId) {
        GoodsSpu spu = lockSpu(id);
        CategoryL2 category = requireLeafCategory(categoryId);
        if (!spu.getCategory().getId().equals(category.getId())) {
            spu.changeCategory(category);
            spus.saveAndFlush(spu);
            audit.log(OperationLogService.UPDATE_GOODS_CATEGORY,
                    OperationLogService.TARGET_GOODS, spu.getId());
        }
        return catalog.detail(spu);
    }

    /** 在售款：改 0 只让该变体不可售；所有变体都为 0 才整款下架。 */
    private void applyOnSaleStock(GoodsSpu spu, GoodsSku sku, int stock) {
        stockPort.setAvailable(sku.getId(), stock);
        if (stock == 0 && allSoldOut(spu.getId())) {
            spu.offShelf(OffShelfReason.STOCK_ZERO);
        }
    }

    /** 库存耗尽下架的款：补货即自动上架，原因与下架时间一起清空。 */
    private void restock(GoodsSpu spu, GoodsSku sku, int stock) {
        if (stock == 0) {
            throw new BusinessException(
                    ErrorCode.STOCK_INVALID, "stock must be greater than 0 to go back on sale");
        }
        stockPort.setAvailable(sku.getId(), stock);
        spu.backOnSale();
    }

    private boolean allSoldOut(String spuId) {
        List<String> skuIds = skus.findIdsBySpuId(spuId);
        if (skuIds.isEmpty()) {
            return true;
        }
        for (Integer available : stockPort.availableAll(skuIds).values()) {
            if (available != null && available > 0) {
                return false;
            }
        }
        return true;
    }

    private SkuPlan planSkus(GoodsSpu spu, List<GoodsSkuRequest> requests) {
        if (requests == null || requests.isEmpty() || requests.size() > GoodsRules.MAX_SKUS) {
            throw new BusinessException(ErrorCode.GOODS_SKUS_INVALID);
        }
        List<List<SpecItem>> specsPerSku = new ArrayList<>(requests.size());
        List<GoodsSku> rows = new ArrayList<>(requests.size());
        List<Integer> stocks = new ArrayList<>(requests.size());
        Set<String> codes = new HashSet<>();
        for (int index = 0; index < requests.size(); index++) {
            GoodsSkuRequest request = requests.get(index);
            if (request == null) {
                throw new BusinessException(ErrorCode.GOODS_SKUS_INVALID);
            }
            String code = GoodsRules.skuCode(request.skuCode());
            if (code != null
                    && (!codes.add(code) || skus.existsBySkuCode(code))) {
                throw new BusinessException(
                        ErrorCode.GOODS_SKUS_INVALID, "sku code already exists: " + code);
            }
            String imageUrl = textOrNull(request.imageUrl());
            preparer.verifySkuImage(imageUrl);
            List<SpecItem> specs = GoodsRules.specs(request.specs());
            specsPerSku.add(specs);
            stocks.add(GoodsRules.publishStock(request.stock()));
            rows.add(GoodsSku.create(
                    spu,
                    code,
                    GoodsRules.price(request.price()),
                    specs,
                    GoodsRules.specText(specs),
                    imageUrl,
                    index + 1));
        }
        GoodsRules.requireConsistentSpecs(specsPerSku);
        return new SkuPlan(rows, stocks);
    }

    private static List<GoodsImage> imageRows(
            GoodsSpu spu, List<GoodsPublishPreparer.ImageInput> inputs) {
        List<GoodsImage> rows = new ArrayList<>(inputs.size());
        for (int index = 0; index < inputs.size(); index++) {
            GoodsPublishPreparer.ImageInput input = inputs.get(index);
            rows.add(GoodsImage.add(spu, input.url(), input.main(), index + 1));
        }
        return rows;
    }

    private static List<GoodsContentBlock> blockRows(
            GoodsSpu spu, List<GoodsPublishPreparer.BlockInput> inputs) {
        List<GoodsContentBlock> rows = new ArrayList<>(inputs.size());
        for (int index = 0; index < inputs.size(); index++) {
            GoodsPublishPreparer.BlockInput input = inputs.get(index);
            int sortNo = index + 1;
            rows.add(switch (input.type()) {
                case TEXT -> GoodsContentBlock.text(spu, input.text(), sortNo);
                case IMAGE -> GoodsContentBlock.image(spu, input.url(), sortNo);
                case VIDEO -> GoodsContentBlock.video(spu, input.url(), sortNo);
            });
        }
        return rows;
    }

    private static List<String> textBlocksOf(List<GoodsPublishPreparer.BlockInput> blocks) {
        List<String> texts = new ArrayList<>();
        for (GoodsPublishPreparer.BlockInput block : blocks) {
            if (block.type() == ContentBlockType.TEXT && block.text() != null
                    && !block.text().isBlank()) {
                texts.add(block.text());
            }
        }
        return texts;
    }

    private static Integer stockOf(List<GoodsSkuRequest> requests, int index) {
        return requests.get(index).stock();
    }

    private GoodsSpu lockSpu(String id) {
        return spus.findWithLockById(requireId(id))
                .orElseThrow(() -> new BusinessException(ErrorCode.GOODS_NOT_FOUND));
    }

    private CategoryL2 requireLeafCategory(String rawCategoryId) {
        return categories.requireLeaf(GoodsRules.categoryId(rawCategoryId));
    }

    private static String requireId(String id) {
        if (id == null || id.isBlank()) {
            throw new BusinessException(ErrorCode.GOODS_NOT_FOUND);
        }
        return id.trim();
    }

    private static String textOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }

    /** 发布时的变体与初始库存一一对应：库存要逐条初始化，不能从请求里再查一遍。 */
    private record SkuPlan(List<GoodsSku> skus, List<Integer> stocks) {
    }
}