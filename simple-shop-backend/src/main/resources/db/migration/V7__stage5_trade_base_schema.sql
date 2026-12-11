-- =============================================================================
-- simple-shop 阶段五前置 · 迁移 V7（交易底座）
--
-- 一次建齐：幂等记录、agent 购物车（2 表）、结算会话（2 表）、订单扩展列、
-- 系统 agent 买家账号与默认地址种子。全部是「新增」，不改既有列、不回填数据，
-- 因此没有兼容窗口；存量订单靠 source 的 DEFAULT 'WEB' 自然归位。
--
-- 为什么一次建齐：迁移只增不改，已发布的脚本改一个空格都会 checksum 失配。
-- v1.7.4 之后接口才会开放（阶段二、三），但这些表与列必须先落，否则后面每一步
-- 都要回头补一支迁移，且中间版本无法自测。
--
-- 三条与商城既有模型刻意不同的取舍（详见《阶段五 · 状态模型》）：
--   1) agent 购物车是独立资源，与商城购物车（无状态、数量在 localStorage）不共用表；
--   2) 结算会话有自己的三态，不复用订单七态，也不设过期；
--   3) 库存扣减有两条路径：WEB 成交才扣、AGENT complete 即扣；这里只存两个时间戳，
--      判断只看时间戳，不看 source。
--
-- 命名口径：可下单单位现在是「商品行」，v1.8 SKU 化后变成「SKU 行」。本迁移统一用
-- fk_goods_id，到 v1.8 由那一版的重构一次性改指向（那本来就是一次全量改造），
-- 不提前使用未来的表名，避免这一版出现「列名指向尚不存在的表」的错位。
-- =============================================================================


-- -----------------------------------------------------------------------------
-- 1 / 5　幂等记录
--
--   协议要求所有 POST 带 Idempotency-Key，重试回放原响应而不是重复执行。
--   以 key 作主键：天然唯一，命中即回放或冲突，不需要再查一遍。
--
--   为什么存 request_fingerprint：key 只标识「一次操作」，同一 key 配不同请求体
--   属于调用方错误（教师答疑问题 4 已确认重复只发生在重试）。指纹用来识别这种错误，
--   命中时返回 409 而不是拿旧响应糊弄过去。
--
--   为什么 response_body 用 mediumtext：Cart / Checkout 的响应是完整权威状态，
--   几百字节到几 KB；mediumtext 留足余量，且这张表 7 天就清，不会膨胀。
--
--   为什么 IN_PROGRESS 也可能过期：进程在「已插入、未写回」之间崩溃会留下僵尸记录，
--   后续重试只会一直 409。运行时的处理是「IN_PROGRESS 且 create_at 早于阈值」时
--   按失败处理并允许覆盖，schema 这边只提供 create_at 供判断。
-- -----------------------------------------------------------------------------
CREATE TABLE `simpleshop_idempotency_record` (
  `idempotency_key`     varchar(255) NOT NULL COMMENT '调用方生成的键（UUID v4，<=255 字符）',
  `endpoint`            varchar(100) NOT NULL COMMENT '规范化的「方法 + 路径模板」，回放前校验是否同一端点',
  `request_fingerprint` char(64)     NOT NULL COMMENT '方法 + 路径 + 请求体的 SHA-256 十六进制',
  `status`              varchar(20)  NOT NULL COMMENT 'IN_PROGRESS / COMPLETED',
  `response_status`     smallint     DEFAULT NULL COMMENT '回放用的 HTTP 状态码；未完成时为空',
  `response_body`       mediumtext   DEFAULT NULL COMMENT '回放用的响应体快照；只存协议响应，不含凭据',
  `create_at`           datetime     NOT NULL COMMENT '首次收到该 key 的时间（UTC）',
  `expires_at`          datetime     NOT NULL COMMENT '创建 + 7 天；到期由定时任务清理',
  PRIMARY KEY (`idempotency_key`),
  KEY `idx_idempotency_expires` (`expires_at`),
  KEY `idx_idempotency_endpoint_create` (`endpoint`, `create_at`),
  CONSTRAINT `ck_idempotency_status` CHECK (`status` IN ('IN_PROGRESS', 'COMPLETED')),
  CONSTRAINT `ck_idempotency_expires` CHECK (`expires_at` > `create_at`),
  -- 完成态必须能回放；只有 IN_PROGRESS 允许没有响应快照。
  CONSTRAINT `ck_idempotency_completed_has_response` CHECK (
      `status` <> 'COMPLETED'
   OR (`response_status` IS NOT NULL AND `response_body` IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='智能体 POST 幂等记录：key 唯一，完成态存响应快照用于回放';


-- -----------------------------------------------------------------------------
-- 2 / 5　智能体购物车
--
--   与商城购物车完全隔离：商城那张表只有「买家 + 商品 + 加购时间」，数量与勾选在
--   localStorage；这里是有 id、有数量、有状态、有过期的独立资源，买家用邮箱元数据
--   表示（协议里的 buyer 不映射商城账号）。
--
--   为什么过期是绝对时间且不续期：滑动续期会让一个被反复读写的车永不过期，等于
--   没有 TTL。到期后 GET / PUT 一律 404，由定时任务删行；不新增「expired」状态值，
--   因为对外唯一可观测的结果就是 404，多一个状态只会让每次查询多一个分支。
-- -----------------------------------------------------------------------------
CREATE TABLE `simpleshop_agent_cart` (
  `id`          varchar(50)  NOT NULL COMMENT '购物车 ID：cart_ + 随机串，协议里的 {id}',
  `status`      varchar(20)  NOT NULL COMMENT 'ACTIVE / CANCELED；过期不落状态，靠 expires_at 派生',
  `buyer_email` varchar(254) DEFAULT NULL COMMENT '平台传入的 buyer.email，仅元数据，不建账号关联',
  `currency`    char(3)      NOT NULL DEFAULT 'CNY' COMMENT 'ISO 4217 货币码，课程固定 CNY',
  `create_at`   datetime     NOT NULL COMMENT '创建时间（UTC）',
  `update_at`   datetime     NOT NULL COMMENT '最后一次全量替换的时间（UTC）',
  `expires_at`  datetime     NOT NULL COMMENT '过期时间（UTC）= create_at + 24h，更新不续期',
  PRIMARY KEY (`id`),
  KEY `idx_agent_cart_expires` (`expires_at`),
  KEY `idx_agent_cart_status_create` (`status`, `create_at`),
  CONSTRAINT `ck_agent_cart_status` CHECK (`status` IN ('ACTIVE', 'CANCELED')),
  CONSTRAINT `ck_agent_cart_time_order` CHECK (`update_at` >= `create_at`),
  CONSTRAINT `ck_agent_cart_expires` CHECK (`expires_at` > `create_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='智能体购物车：独立资源，24h 绝对过期，与商城购物车无关联';


-- 行项：唯一键 (车, 商品) 让「全量替换」可以简单地删旧增新而不会出现同商品两行。
-- 不存价格：Cart 的价格是估算值，读时按商品当前价计算；只有结算会话才固化快照。
CREATE TABLE `simpleshop_agent_cart_item` (
  `id`          varchar(50) NOT NULL COMMENT '行项 ID：li_ + 随机串，协议里的 line_item.id',
  `fk_cart_id`  varchar(50) NOT NULL COMMENT '所属购物车 ID',
  `fk_goods_id` varchar(50) NOT NULL COMMENT '商品 ID；v1.8 SKU 化后指 SKU',
  `quantity`    int         NOT NULL COMMENT '数量，>= 1',
  `create_at`   datetime    NOT NULL COMMENT '加入时间（UTC）',
  `update_at`   datetime    NOT NULL COMMENT '数量变更时间（UTC）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_cart_item_cart_goods` (`fk_cart_id`, `fk_goods_id`),
  KEY `idx_agent_cart_item_goods` (`fk_goods_id`),
  CONSTRAINT `ck_agent_cart_item_quantity` CHECK (`quantity` >= 1),
  CONSTRAINT `fk_agent_cart_item_cart` FOREIGN KEY (`fk_cart_id`)
      REFERENCES `simpleshop_agent_cart` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT,
  CONSTRAINT `fk_agent_cart_item_goods` FOREIGN KEY (`fk_goods_id`)
      REFERENCES `simpleshop_goods` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='智能体购物车行项：唯一键保证同车同商品只有一行；不存价格';


-- -----------------------------------------------------------------------------
-- 3 / 5　结算会话
--
--   独立实体，三态：IN_PROGRESS → COMPLETED / CANCELED。终态不可再改：
--   completed 上再 complete 返回 409，终态再 cancel 返回 405。
--
--   为什么不设过期：协议只给 Cart 过期，结算会话靠状态终结，不靠时间；
--   GET 的 404 只表示「会话不存在」。订单被 24h 超时取消属于订单域，
--   会话仍停在 completed，不回写、不回滚。
--
--   为什么不存 order 外键：订单侧已有唯一列 checkout_session_id 指向本表，
--   反向再存一份 order_id 会出现两个真相来源。要拿订单就按会话 id 反查。
-- -----------------------------------------------------------------------------
CREATE TABLE `simpleshop_checkout_session` (
  `id`               varchar(50) NOT NULL COMMENT '会话 ID：cs_ + 日期 + 随机串，协议里的 {id}',
  `status`           varchar(20) NOT NULL COMMENT 'IN_PROGRESS / COMPLETED / CANCELED',
  `currency`         char(3)     NOT NULL DEFAULT 'CNY' COMMENT 'ISO 4217，课程固定 CNY',
  `agent_buyer_ref`  varchar(50) DEFAULT NULL COMMENT '平台 buyer.id，仅追溯用，不建外键',
  `agent_buyer_name` varchar(100) DEFAULT NULL COMMENT '平台 buyer.name，仅展示/追溯',
  `create_at`        datetime    NOT NULL COMMENT '创建时间（UTC）',
  `update_at`        datetime    NOT NULL COMMENT '最后一次变更时间（UTC）',
  `completed_at`     datetime    DEFAULT NULL COMMENT '完成下单时间（UTC）；未完成时为空',
  PRIMARY KEY (`id`),
  KEY `idx_checkout_session_status_create` (`status`, `create_at`),
  CONSTRAINT `ck_checkout_session_status` CHECK (`status` IN ('IN_PROGRESS', 'COMPLETED', 'CANCELED')),
  CONSTRAINT `ck_checkout_session_time_order` CHECK (`update_at` >= `create_at`),
  CONSTRAINT `ck_checkout_session_completed_at` CHECK (
      `status` <> 'COMPLETED' OR `completed_at` IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='智能体结算会话：三态独立状态机，无过期，终态不可再改';


-- 行项固化单价与名称快照：会话是「权威价格」，商品在会话存活期间改价或改名
-- 都不能改变已建会话的应答，否则智能体看到的总价会自己变动。
-- 协议里 Checkout 的行项 id 就是商品 id，这里额外有代理主键只为便于定位与更新。
CREATE TABLE `simpleshop_checkout_session_item` (
  `id`           varchar(50)   NOT NULL COMMENT '行项代理主键：SI + UUID；对外仍用商品 id',
  `fk_session_id` varchar(50)  NOT NULL COMMENT '所属会话 ID',
  `fk_goods_id`  varchar(50)   NOT NULL COMMENT '商品 ID；v1.8 SKU 化后指 SKU',
  `goods_name`   varchar(50)   NOT NULL COMMENT '下单时的商品名称快照',
  `quantity`     int           NOT NULL COMMENT '数量，>= 1',
  `unit_price`   decimal(8,2)  NOT NULL COMMENT '会话内权威单价（元）；= 建会话时商品价',
  `create_at`    datetime      NOT NULL COMMENT '加入时间（UTC）',
  `update_at`    datetime      NOT NULL COMMENT '数量变更时间（UTC）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_checkout_item_session_goods` (`fk_session_id`, `fk_goods_id`),
  KEY `idx_checkout_item_goods` (`fk_goods_id`),
  CONSTRAINT `ck_checkout_item_quantity` CHECK (`quantity` >= 1),
  CONSTRAINT `ck_checkout_item_unit_price` CHECK (`unit_price` > 0),
  CONSTRAINT `fk_checkout_item_session` FOREIGN KEY (`fk_session_id`)
      REFERENCES `simpleshop_checkout_session` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT,
  CONSTRAINT `fk_checkout_item_goods` FOREIGN KEY (`fk_goods_id`)
      REFERENCES `simpleshop_goods` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='结算会话行项：固化单价与名称快照；行项 id 对外用商品 id';


-- -----------------------------------------------------------------------------
-- 4 / 5　订单扩展
--
--   source：谁下的单。存量订单由 DEFAULT 'WEB' 自动归位，不需要 UPDATE 回填。
--   checkout_session_id：agent 订单的来源会话，唯一索引兼作幂等的第二道闸
--     （一个会话最多一张单）；MySQL 唯一索引允许多个 NULL，Web 订单不受影响。
--   agent_buyer_ref：平台 buyer.id，只作追溯，不建外键、不参与任何查询条件。
--   stock_deducted_at / stock_restored_at：库存记账的两个时间戳。为什么不加
--     「是否已扣」布尔列——两个时间戳已经能表达状态，且能回答「什么时候扣的」。
--     判断只看这两列，不看 source；source 只决定「谁在什么时点扣」。
--
--   为什么不加 address_pending：地址由系统 agent 账号的默认地址提供（见第 5 节），
--   下单时照常写地址快照，不引入「待补填」这个中间态。
-- -----------------------------------------------------------------------------
ALTER TABLE `simpleshop_order`
  ADD COLUMN `source`              varchar(10) NOT NULL DEFAULT 'WEB'
      COMMENT '订单来源：WEB / AGENT；存量订单默认 WEB' AFTER `fk_buyer_id`,
  ADD COLUMN `agent_buyer_ref`     varchar(50) DEFAULT NULL
      COMMENT '平台 buyer.id，仅追溯；非 agent 订单为空' AFTER `source`,
  ADD COLUMN `checkout_session_id` varchar(50) DEFAULT NULL
      COMMENT '来源结算会话 ID；agent 订单必填，Web 订单为空' AFTER `agent_buyer_ref`,
  ADD COLUMN `stock_deducted_at`   datetime    DEFAULT NULL
      COMMENT '库存扣减时间（UTC）；为空表示尚未扣减' AFTER `status`,
  ADD COLUMN `stock_restored_at`   datetime    DEFAULT NULL
      COMMENT '库存回补时间（UTC）；为空表示未回补' AFTER `stock_deducted_at`;

ALTER TABLE `simpleshop_order`
  ADD UNIQUE KEY `uk_order_checkout_session` (`checkout_session_id`),
  ADD CONSTRAINT `ck_order_source` CHECK (`source` IN ('WEB', 'AGENT')),
  -- agent 订单必须来自某个会话；Web 订单不允许挂会话，两条都不留模糊地带。
  ADD CONSTRAINT `ck_order_agent_session` CHECK (
      (`source` <> 'AGENT' OR `checkout_session_id` IS NOT NULL)
  AND (`source` <> 'WEB'   OR `checkout_session_id` IS NULL)),
  -- 回补必须先扣减，否则会出现「没扣却回补」把库存凭空加多的账。
  ADD CONSTRAINT `ck_order_stock_restore_pair` CHECK (
      `stock_restored_at` IS NULL OR `stock_deducted_at` IS NOT NULL);


-- -----------------------------------------------------------------------------
-- 5 / 5　系统 agent 买家账号与默认地址（种子）
--
--   教师口径：agent 的购物车、会话、订单挂「平台智能体」名下，不关联任何商城买家。
--   用一个真实买家账号承载，是最小改动：订单的 fk_buyer_id NOT NULL 外键、
--   ck_order_receiver_complete、卖家端的客户/订单查询全部不用改，也不需要
--   agent_buyer 映射表或「未激活账号」概念。
--
--   口令只存 BCrypt 哈希（明文写在买家端 README，仅用于答辩演示「回 Web 支付」）。
--   账号 username 用 platform-agent：可正常登录、可在卖家端显示，不出现技术符号。
--   地址是一条占位默认地址：卖家能据此发货，agent 侧不接受真实地址。
--
--   ON DUPLICATE KEY UPDATE 保证重复执行幂等（Flyway 本身不会重跑，但手工补跑安全）。
-- -----------------------------------------------------------------------------
INSERT INTO `simpleshop_buyer_account` (`id`, `username`, `password`, `phone`, `create_at`)
VALUES (
  'BA0000000-0000-4000-8000-000000000001',
  'platform-agent',
  '$2b$10$WZbWw5BIoEZkaeAqEAyameMsbShKOW1Logal8aS8W9pcSWzdcxAT2',
  '00000000000',
  UTC_TIMESTAMP()
)
ON DUPLICATE KEY UPDATE `id` = `id`;

INSERT INTO `simpleshop_address`
    (`id`, `fk_buyer_id`, `receiver_name`, `receiver_phone`, `detail_address`, `is_default`, `create_at`, `update_at`)
VALUES (
  'AD0000000-0000-4000-8000-000000000001',
  'BA0000000-0000-4000-8000-000000000001',
  '平台智能体',
  '00000000000',
  '平台下单占位地址：具体收货信息以平台侧为准',
  1,
  UTC_TIMESTAMP(),
  UTC_TIMESTAMP()
)
ON DUPLICATE KEY UPDATE `id` = `id`;

-- 迁移结束。
