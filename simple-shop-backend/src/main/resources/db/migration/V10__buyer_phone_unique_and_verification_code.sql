-- =============================================================================
-- V10：v2.0.3 手机号身份收口
--
--   1. 手机号成为账号唯一身份锚：先去掉历史数据里的短横，统一按纯数字比较，
--      再把普通索引升级为唯一索引。历史库里如果存在同一手机号的多条账号，
--      本脚本会因唯一键冲突而失败——v2.0.3 允许并需要重建开发/测试/E2E 库，
--      不能静默删除或合并既有账号。
--   2. 新增手机验证码表：验证码只存摘要，带用途、过期、消费与尝试次数；
--      登录与重置密码共用这一张表，由应用层按用途隔离。
-- =============================================================================

UPDATE `simpleshop_buyer_account`
   SET `phone` = REPLACE(`phone`, '-', '')
 WHERE `phone` LIKE '%-%';

ALTER TABLE `simpleshop_buyer_account`
  DROP KEY `idx_buyer_phone`,
  ADD UNIQUE KEY `uk_buyer_phone` (`phone`);

CREATE TABLE `simpleshop_phone_verification_code` (
  `id`            varchar(50) NOT NULL COMMENT '验证码记录 ID：VC + UUID',
  `phone`         varchar(20) NOT NULL COMMENT '手机号（纯数字，与买家账号 phone 同一口径）',
  `purpose`       varchar(20) NOT NULL COMMENT '用途：LOGIN / RESET_PASSWORD',
  `code_hash`     char(64)    NOT NULL COMMENT '验证码摘要：SHA-256(phone|purpose|code)，禁止存明文',
  `expires_at`    datetime    NOT NULL COMMENT '过期时间（UTC）',
  `consumed_at`   datetime    DEFAULT NULL COMMENT '消费/作废时间（UTC）；为空表示仍可使用',
  `attempt_count` int         NOT NULL DEFAULT 0 COMMENT '已尝试校验次数',
  `create_at`     datetime    NOT NULL COMMENT '发送时间（UTC）',
  PRIMARY KEY (`id`),
  KEY `idx_phone_code_lookup` (`phone`, `purpose`, `consumed_at`, `create_at`),
  KEY `idx_phone_code_expires` (`expires_at`),
  CONSTRAINT `ck_phone_code_purpose` CHECK (`purpose` IN ('LOGIN', 'RESET_PASSWORD')),
  CONSTRAINT `ck_phone_code_attempts` CHECK (`attempt_count` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='手机验证码：登录与重置密码一次性使用，短时有效';
