-- =============================================================================
-- V5 · 阶段四 D2：退款流水支持异步状态与售后退款
--
-- 背景：接入支付宝沙箱后，退款不再是「本地写一条流水就完事」——
--   1) 真实渠道退款是异步的，需要记 PENDING / SUCCEEDED / FAILED；
--   2) 售后退款改为真退（D2-DEC-2），一条订单可能有多条售后退款。
--
-- 三条约束：
--   · 新列必须可空或带默认值：镜像回滚到旧版本时，旧代码仍要能往这张表插数据；
--   · 唯一键从 (fk_order_id, reason) 换成 (reason, ref_id)：
--     旧的键会让同一订单的第二笔售后退款直接撞键；
--   · 先补普通索引再删唯一键：V4 的外键没有自己的索引，
--     MySQL 可能拿唯一键当外键索引，直接删会报「Cannot drop index needed in a foreign key」。
--
-- 注：V4 表注释里的「售后退款记在售后单」已被 D2-DEC-2 推翻，
--     但已发布的迁移不可修改，口径以《阶段四 D2 支付宝沙箱任务清单》为准。
-- =============================================================================

ALTER TABLE `simpleshop_payment_refund`
  ADD COLUMN `status` varchar(20) NOT NULL DEFAULT 'SUCCEEDED'
      COMMENT 'PENDING / SUCCEEDED：真实渠道退款在调渠道前先落 PENDING，历史行按已成功处理',
  ADD COLUMN `gateway_refund_no` varchar(64) DEFAULT NULL
      COMMENT '渠道退款单号，PENDING 时为空',
  ADD COLUMN `ref_id` varchar(50) NOT NULL DEFAULT ''
      COMMENT '退款业务引用：ORDER_CANCEL 用订单 ID，AFTERSALE 用售后单 ID';

-- 历史行都是取消退款，ref_id 回填成订单 ID
UPDATE `simpleshop_payment_refund` SET `ref_id` = `fk_order_id` WHERE `ref_id` = '';

-- 订单详情按订单查流水，原来的唯一键顺带提供了这个索引，删之前先补上
ALTER TABLE `simpleshop_payment_refund`
  ADD KEY `idx_payment_refund_order` (`fk_order_id`);

ALTER TABLE `simpleshop_payment_refund`
  DROP INDEX `uk_payment_refund_order_reason`;

ALTER TABLE `simpleshop_payment_refund`
  ADD UNIQUE KEY `uk_payment_refund_ref` (`reason`, `ref_id`);
