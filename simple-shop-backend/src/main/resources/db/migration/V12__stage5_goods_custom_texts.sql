-- =============================================================================
-- V12：商品款（SPU）增加「定制描述」与「售后政策」两项卖家自配文本（v2.1.2）
--
-- 平台「测试连接」用 feed 首个商品问「支持刻字或定制吗？保修和售后政策是什么？」，
-- 这类口径只有卖家知道，不能写死在提示词里：按款落库，卖家发布或发布后编辑时自己填。
-- 仅加两列，不改旧列、不动其他表；NULL 表示卖家未配置（不存空串）。
-- =============================================================================

ALTER TABLE `simpleshop_goods_spu`
  ADD COLUMN `customization_description` varchar(500) DEFAULT NULL
      COMMENT '定制描述：是否支持刻字/定制及口径，卖家自配；NULL 为未配置' AFTER `attributes`,
  ADD COLUMN `aftersale_policy` varchar(500) DEFAULT NULL
      COMMENT '售后政策：保修/退换等口径，卖家自配；NULL 为未配置' AFTER `customization_description`;
