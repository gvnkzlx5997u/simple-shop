-- =============================================================================
-- simple-shop 阶段五前置 · 迁移 V6（会话与接入密钥）
--
-- 两张表，都是新增，不改任何既有表，因此没有数据回填、没有兼容窗口。
--
-- 为什么会话要落库：
--   原实现把会话放在进程内 ConcurrentHashMap 里，重启即全部掉线——本地开发时
--   每次改代码都要重新登录，云上一发布就把所有在线用户踢下线。阶段五之后平台
--   智能体会长期、跨部署地调用本服务，"会话活不过一次重启"不再是可接受的取舍。
--
-- 为什么只存 token_hash：
--   令牌是持有即可用的凭据，明文落库或落内存意味着"能读库/能读堆"就等于"能冒充
--   任何在线用户"。这里只存 SHA-256，校验时对请求令牌做同样摘要再查。
--   共享密钥熵足够高（32 字节随机），不需要 BCrypt 这类慢哈希——慢哈希是给低熵
--   口令用的，对随机串只会平白增加每次请求的开销。
--
-- 为什么需要 absolute_expires_at：
--   只有滑动过期时，只要客户端持续访问，令牌可以永远不过期；一旦泄漏就是永久后门。
--   绝对过期给出硬上限，滑动续期不能越过它。
--
-- 为什么 revoked_at 而不直接删行：
--   撤销要留痕（谁在什么时候被踢下线），排障时能回答"这个令牌为什么失效"。
--   撤销记录保留 7 天后由定时任务清理，避免表无限增长。
--
-- 为什么会话不建外键到账号表：
--   会话是鉴权基础设施，主体既可能是买家、卖家，后续还有接入密钥；建外键会把
--   鉴权耦合到业务表，且清理会话时还要迁就账号的删除顺序。principal_type +
--   principal_id 已足够定位主体，主体是否还存在由业务侧自己判断。
--
-- simpleshop_agent_api_key 在本版一并建表但暂未使用：它属于 v1.7.1 的接入密钥通道。
--   提前建表是为了让 V6 成为一次成型的新增迁移——迁移只增不改，等 v1.7.1 再回头
--   改 V6 就晚了（已发布的脚本改一个空格都会 checksum 失配）。
-- =============================================================================


-- -----------------------------------------------------------------------------
-- 1 / 2　会话
--   uk_session_token_hash 是校验入口，必须唯一且能走索引。
--   idx_session_principal 供"改密后踢掉该账号全部会话"按主体定位。
--   idx_session_absolute_expires 供定时清理按绝对过期扫描。
-- -----------------------------------------------------------------------------
CREATE TABLE `simpleshop_session` (
  `id`                  varchar(50)  NOT NULL COMMENT '会话 ID：S + UUID',
  `token_hash`          char(64)     NOT NULL COMMENT '令牌的 SHA-256 十六进制，禁止存明文',
  `principal_type`      varchar(10)  NOT NULL COMMENT '主体类型：BUYER / SELLER，后续可扩展',
  `principal_id`        varchar(50)  NOT NULL COMMENT '账号 ID 或接入密钥 ID',
  `display_name`        varchar(50)  NOT NULL COMMENT '用户名或密钥名，用于日志与排障',
  `client_ip`           varchar(45)  DEFAULT NULL COMMENT '签发时的客户端地址，仅作排查线索，不作身份依据',
  `user_agent`          varchar(200) DEFAULT NULL COMMENT '签发时的 User-Agent，仅作排查线索',
  `create_at`           datetime     NOT NULL COMMENT '签发时间（UTC）',
  `last_seen_at`        datetime     NOT NULL COMMENT '最后一次校验通过的时间（UTC），续期写库按它节流',
  `expires_at`          datetime     NOT NULL COMMENT '滑动过期时间（UTC），每次访问向后顺延',
  `absolute_expires_at` datetime     NOT NULL COMMENT '绝对过期时间（UTC），到点必失效，续期不可越过',
  `revoked_at`          datetime     DEFAULT NULL COMMENT '撤销时间（UTC）；为空表示仍然有效',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_session_token_hash` (`token_hash`),
  KEY `idx_session_principal` (`principal_type`, `principal_id`),
  KEY `idx_session_absolute_expires` (`absolute_expires_at`),
  CONSTRAINT `ck_session_absolute_expires` CHECK (`absolute_expires_at` >= `create_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='会话表：只存令牌摘要，支持绝对过期与撤销留痕';


-- -----------------------------------------------------------------------------
-- 2 / 2　接入密钥（v1.7.1 使用）
--   前缀用于定位与展示，本体只在生成时出现一次。
--   status 用字符串而不是布尔：将来看得懂"为什么失效"，也不必改列类型。
-- -----------------------------------------------------------------------------
CREATE TABLE `simpleshop_agent_api_key` (
  `id`           varchar(50)  NOT NULL COMMENT '密钥 ID：AK + UUID',
  `name`         varchar(50)  NOT NULL COMMENT '密钥名（如 platform），审计里显示',
  `key_prefix`   varchar(16)  NOT NULL COMMENT '密钥前 12 字符，用于定位与展示',
  `key_hash`     char(64)     NOT NULL COMMENT '完整密钥的 SHA-256 十六进制',
  `scopes`       varchar(200) NOT NULL DEFAULT 'agent' COMMENT '逗号分隔的能力范围，当前只有 agent',
  `status`       varchar(10)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / REVOKED',
  `create_at`    datetime     NOT NULL COMMENT '创建时间（UTC）',
  `last_used_at` datetime     DEFAULT NULL COMMENT '最后一次校验通过的时间（UTC），用于判断能否安全轮换',
  `expires_at`   datetime     DEFAULT NULL COMMENT '可空；为空表示长期有效',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_agent_key_hash` (`key_hash`),
  KEY `idx_agent_key_prefix` (`key_prefix`),
  CONSTRAINT `ck_agent_key_status` CHECK (`status` IN ('ACTIVE', 'REVOKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='接入密钥表：只存摘要，支持多把并存与停用';
