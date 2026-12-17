-- =============================================================================
-- V9：Agent+ 补充澄清（2026-12-15）——买家身份与隐式注册
--
--   1. Checkout 会话补记平台买家的 email / phone：
--      complete 时以 phone 为身份锚定位商城账号，未注册则自动建号；
--      会话在创建时可能先带入部分字段，complete 时再补全，因此独立成列。
--   2. 智能体 Cart 的 buyer 与 Checkout 统一为 {id, name, email, phone} 四字段；
--      原来只有 buyer_email，其余三列补上（均为可选元数据，不建外键）。
--   3. 手机号成为查找买家账号的入口，补一个普通索引；phone 仍保持非唯一，
--      兼容挑战 C 既有「同一手机号可有多个账号」的约定，多账号时取最早注册。
-- =============================================================================

ALTER TABLE `simpleshop_checkout_session`
  ADD COLUMN `agent_buyer_email` varchar(254) DEFAULT NULL
      COMMENT '平台 buyer.email，仅追溯；非 agent 会话为空' AFTER `agent_buyer_name`,
  ADD COLUMN `agent_buyer_phone` varchar(20) DEFAULT NULL
      COMMENT '平台 buyer.phone；complete 时用它定位/自动注册商城账号' AFTER `agent_buyer_email`;

ALTER TABLE `simpleshop_agent_cart`
  ADD COLUMN `buyer_id` varchar(50) DEFAULT NULL
      COMMENT '平台 buyer.id，仅元数据，不建账号关联' AFTER `buyer_email`,
  ADD COLUMN `buyer_name` varchar(100) DEFAULT NULL
      COMMENT '平台 buyer.name，仅元数据' AFTER `buyer_id`,
  ADD COLUMN `buyer_phone` varchar(20) DEFAULT NULL
      COMMENT '平台 buyer.phone，仅元数据' AFTER `buyer_name`;

ALTER TABLE `simpleshop_buyer_account`
  ADD KEY `idx_buyer_phone` (`phone`);
