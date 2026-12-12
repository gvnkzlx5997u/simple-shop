-- =============================================================================
-- simple-shop v1.8.0 · 商品 SKU 化（阶段五前置：商城侧商品重构）
--
-- 目标：商品从「一行一个可下单商品」改为两级——
--   simpleshop_goods_spu（款：名称/类别/描述/媒体/上下架）
--   simpleshop_goods_sku（变体：价格/规格/编码，可下单最小单位）
-- 价格、库存、规格、编码落到 SKU；上下架状态仍在 SPU（一款一个状态），
-- SKU 可售性 = SPU 在售 && 该 SKU 库存 > 0。
--
-- 迁移策略：SPU 与 SKU 都继承原商品 id（一个旧商品先变成一个单变体款），
--   因此购物车/收藏/订单项/库存/agent 两表的引用值不需要改写，历史订单零改写。
--   新发布的数据用 SPU / SKU 前缀区分；id 是不透明主键，任何代码不得按前缀判断类型。
--
-- 为什么不用「删表重建」：V1–V7 已发布不可改；且订单项、购物车、收藏、库存
--   都通过外键引用商品，删表会先破坏这些引用。继承 id 的迁移在任何数据量下都成立。
--
-- 收藏粒度与购物车一致（都按 SKU）：转收藏是「把这条购物车行变成收藏行」，
--   按 SPU 收藏会让同款多规格折叠成一条，转收藏的件数也会对不上。
-- =============================================================================


-- =============================================================================
-- 1 / 8　商品表改名为款表
--   InnoDB 会把子表的外键引用一并指向新表名；约束名沿用旧名，后面逐个 DROP。
-- =============================================================================
RENAME TABLE `simpleshop_goods` TO `simpleshop_goods_spu`;


-- =============================================================================
-- 2 / 8　变体表
--   specs 用 JSON 数组而不是对象：MySQL 会重排 JSON 对象的 key，
--   而规格选择器的选项顺序必须稳定；数组保持元素顺序。
-- =============================================================================
CREATE TABLE `simpleshop_goods_sku` (
  `id`         varchar(50)  NOT NULL COMMENT 'SKU ID：SKU+UUID；迁移行沿用原商品 id',
  `fk_spu_id`  varchar(50)  NOT NULL COMMENT '所属款 ID',
  `sku_code`   varchar(64)  DEFAULT NULL COMMENT '商家编码，可空；全局唯一',
  `price`      decimal(8,2) NOT NULL COMMENT '售价，0 < price <= 999999.99',
  `specs`      json         DEFAULT NULL
      COMMENT '变体规格：[{"key":"颜色","value":"黑"}]，键序即展示顺序，最多 5 项',
  `spec_text`  varchar(255) NOT NULL DEFAULT '' COMMENT '规格展示串：黑 / 500ml',
  `image_url`  varchar(512) DEFAULT NULL COMMENT '变体主图；空则回落到 SPU 主图',
  `sort_no`    int          NOT NULL DEFAULT 1 COMMENT '款内展示顺序，从 1 起',
  `create_at`  datetime     NOT NULL COMMENT '创建时间（UTC）',
  `update_at`  datetime     NOT NULL COMMENT '最后修改时间（UTC）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_goods_sku_code` (`sku_code`),
  UNIQUE KEY `uk_goods_sku_spu_sort` (`fk_spu_id`, `sort_no`),
  KEY `idx_goods_sku_spu` (`fk_spu_id`),
  CONSTRAINT `ck_goods_sku_price` CHECK (`price` > 0),
  CONSTRAINT `ck_goods_sku_sort` CHECK (`sort_no` >= 1),
  CONSTRAINT `ck_goods_sku_code` CHECK (`sku_code` IS NULL OR `sku_code` <> ''),
  CONSTRAINT `fkey_goods_sku_spu` FOREIGN KEY (`fk_spu_id`)
      REFERENCES `simpleshop_goods_spu` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='商品变体：价格、规格、编码与排序；库存见 simpleshop_goods_stock';


-- =============================================================================
-- 3 / 8　每个旧商品复制成一个单变体
--   在删 price 之前复制；specs 留空、spec_text 空串，代表「无规格变体」。
-- =============================================================================
INSERT INTO `simpleshop_goods_sku`
    (`id`, `fk_spu_id`, `sku_code`, `price`, `specs`, `spec_text`, `image_url`,
     `sort_no`, `create_at`, `update_at`)
SELECT `id`, `id`, NULL, `price`, NULL, '', NULL, 1, `create_at`, `update_at`
FROM `simpleshop_goods_spu`;


-- =============================================================================
-- 4 / 8　款表加检索列，删价格
--   description_text：TEXT 块按顺序拼接，供 agent feed 与检索；
--   attributes：款级描述性属性（材质、保温时长…），与 SKU 的变体规格分开放；
--   search_text：名称 + 描述 + 属性 + 全部规格 + 编码的归一化投影（应用侧写入）。
--   旧 CHECK 引用 price，必须先删才能删列。
-- =============================================================================
ALTER TABLE `simpleshop_goods_spu`
  ADD COLUMN `description_text` text
      COMMENT '描述纯文本：TEXT 块按顺序拼接，供 feed 与检索' AFTER `off_shelf_at`,
  ADD COLUMN `attributes` json DEFAULT NULL
      COMMENT '描述性属性（款级）：[{"key":"材质","value":"316不锈钢"}]' AFTER `description_text`,
  ADD COLUMN `search_text` text
      COMMENT '检索投影：名称+描述+属性+全部规格+SKU 编码，归一化后的小写文本' AFTER `attributes`;

ALTER TABLE `simpleshop_goods_spu` DROP CHECK `ck_goods_price`;
ALTER TABLE `simpleshop_goods_spu` DROP COLUMN `price`;

ALTER TABLE `simpleshop_goods_spu`
  COMMENT = '商品款：名称/类别/描述/媒体/上下架；价格、规格与库存见 simpleshop_goods_sku';


-- =============================================================================
-- 5 / 8　回填旧商品的描述纯文本与检索文本
--   group_concat_max_len 默认 1024 字节，会截断长描述，先放大。
--   类别名不进检索列：类别改名会让检索文本陈旧，类别筛选本来就有 category_id 参数。
-- =============================================================================
SET SESSION group_concat_max_len = 1000000;

UPDATE `simpleshop_goods_spu` spu
LEFT JOIN (
    SELECT `fk_goods_id`,
           LEFT(GROUP_CONCAT(`text_content` ORDER BY `sort_no` SEPARATOR '\n'), 2000) AS txt
    FROM `simpleshop_goods_content_block`
    WHERE `block_type` = 'TEXT'
    GROUP BY `fk_goods_id`
) blocks ON blocks.`fk_goods_id` = spu.`id`
SET spu.`description_text` = blocks.txt,
    spu.`search_text` = LOWER(CONCAT_WS(' ', spu.`name`, COALESCE(blocks.txt, '')));


-- =============================================================================
-- 6 / 8　库存改指 SKU
--   库存仍是独立聚合：保留主键与行锁语义，只换指向；表名保留以减少波及面。
-- =============================================================================
ALTER TABLE `simpleshop_goods_stock` DROP FOREIGN KEY `fkey_goods_stock_goods`;
ALTER TABLE `simpleshop_goods_stock`
    CHANGE COLUMN `fk_goods_id` `fk_sku_id` varchar(50) NOT NULL COMMENT 'SKU ID',
    ADD CONSTRAINT `fkey_goods_stock_sku` FOREIGN KEY (`fk_sku_id`)
        REFERENCES `simpleshop_goods_sku` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT;
ALTER TABLE `simpleshop_goods_stock`
  COMMENT = '变体库存表：与 SKU 一对一，独立行锁；库存归零由应用触发上下架联动';


-- =============================================================================
-- 7 / 8　图片与描述块改指款
--   页面上的图集与富文本是「这款商品」的，不按变体拆。
-- =============================================================================
ALTER TABLE `simpleshop_goods_image` DROP FOREIGN KEY `fkey_goods_image_goods`;
ALTER TABLE `simpleshop_goods_image`
    CHANGE COLUMN `fk_goods_id` `fk_spu_id` varchar(50) NOT NULL COMMENT '所属款 ID',
    ADD CONSTRAINT `fkey_goods_image_spu` FOREIGN KEY (`fk_spu_id`)
        REFERENCES `simpleshop_goods_spu` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT;

ALTER TABLE `simpleshop_goods_content_block` DROP FOREIGN KEY `fkey_goods_content_block_goods`;
ALTER TABLE `simpleshop_goods_content_block`
    CHANGE COLUMN `fk_goods_id` `fk_spu_id` varchar(50) NOT NULL COMMENT '所属款 ID',
    ADD CONSTRAINT `fkey_goods_content_block_spu` FOREIGN KEY (`fk_spu_id`)
        REFERENCES `simpleshop_goods_spu` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT;


-- =============================================================================
-- 8 / 8　交易与 agent 表改指 SKU
--
--   购物车：唯一键仍是「买家 + 变体」，重复加购不新增行。
--   收藏：与购物车同粒度（SKU），转收藏一一对应。
--   订单项：唯一键改「订单 + SKU」；sku_spec 存下单时的规格快照，
--     历史行留 NULL，展示时回落为空。
--   agent 两表：V7 建表时已写明 v1.8 后指 SKU；表内暂无代码引用，安全。
-- =============================================================================
ALTER TABLE `simpleshop_cart_item` DROP FOREIGN KEY `fkey_cart_item_goods`;
ALTER TABLE `simpleshop_cart_item`
    CHANGE COLUMN `fk_goods_id` `fk_sku_id` varchar(50) NOT NULL COMMENT 'SKU ID',
    ADD CONSTRAINT `fkey_cart_item_sku` FOREIGN KEY (`fk_sku_id`)
        REFERENCES `simpleshop_goods_sku` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE `simpleshop_cart_item`
  COMMENT = '购物车表：只存买家与 SKU，数量与勾选在前端，不落库';

ALTER TABLE `simpleshop_favorite` DROP FOREIGN KEY `fkey_favorite_goods`;
ALTER TABLE `simpleshop_favorite`
    CHANGE COLUMN `fk_goods_id` `fk_sku_id` varchar(50) NOT NULL COMMENT 'SKU ID',
    ADD CONSTRAINT `fkey_favorite_sku` FOREIGN KEY (`fk_sku_id`)
        REFERENCES `simpleshop_goods_sku` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE `simpleshop_favorite`
  COMMENT = '收藏表：只存买家、SKU 与收藏时间，不做商品快照';

ALTER TABLE `simpleshop_order_item` DROP FOREIGN KEY `fkey_order_item_goods`;
ALTER TABLE `simpleshop_order_item`
    CHANGE COLUMN `fk_goods_id` `fk_sku_id` varchar(50) NOT NULL COMMENT 'SKU ID；变体行不删除，引用长期有效',
    ADD COLUMN `sku_spec` varchar(255) DEFAULT NULL
        COMMENT '下单时的规格快照（黑 / 500ml）；历史订单为 NULL' AFTER `goods_name`,
    ADD CONSTRAINT `fkey_order_item_sku` FOREIGN KEY (`fk_sku_id`)
        REFERENCES `simpleshop_goods_sku` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT;
ALTER TABLE `simpleshop_order_item`
  COMMENT = '订单项表：只存 SKU 引用、款名/规格/单价快照与数量，没有独立状态';

ALTER TABLE `simpleshop_agent_cart_item` DROP FOREIGN KEY `fk_agent_cart_item_goods`;
ALTER TABLE `simpleshop_agent_cart_item`
    CHANGE COLUMN `fk_goods_id` `fk_sku_id` varchar(50) NOT NULL COMMENT 'SKU ID',
    ADD CONSTRAINT `fk_agent_cart_item_sku` FOREIGN KEY (`fk_sku_id`)
        REFERENCES `simpleshop_goods_sku` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT;

ALTER TABLE `simpleshop_checkout_session_item` DROP FOREIGN KEY `fk_checkout_item_goods`;
ALTER TABLE `simpleshop_checkout_session_item`
    CHANGE COLUMN `fk_goods_id` `fk_sku_id` varchar(50) NOT NULL COMMENT 'SKU ID',
    ADD COLUMN `sku_spec` varchar(255) DEFAULT NULL
        COMMENT '建会话时的规格快照；v2.0 会话应答直接使用' AFTER `goods_name`,
    ADD CONSTRAINT `fk_checkout_item_sku` FOREIGN KEY (`fk_sku_id`)
        REFERENCES `simpleshop_goods_sku` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT;
