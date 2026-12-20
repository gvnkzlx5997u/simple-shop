# simple-shop 后端

> 单卖家在线购物系统的后端：商品两态、订单七态、购物车与收藏、地址簿、支付（Mock）、物流与售后。本文写**结构与业务口径**，接口清单与字段不在这里维护。
> **当前阶段：v2.1.3 商家智能体（规格细节 + 定制 + 售后）。** v2.0.0 商品发现（feed）、v2.0.1 智能体购物车（Cart）、v2.0.2 结算会话（Checkout）与 v2.0.3 手机号/验证码收尾均已实现；v2.1.0「规格细节」已合入并打 `v2.1.0` tag，部署机实测内存 108.1MiB、工具调用正常，平台接入测试通过；v2.1.1 新增「售后」只读查询（订单/物流/售后记录/政策）；v2.1.3 把商品款的定制说明与售后政策接入智能体，并修正 chat 误要求幂等头、补齐 feed 定制标注。

## 先看哪里

| 要找什么 | 去哪 |
| --- | --- |
| 接口清单、请求/响应字段、错误码枚举 | [openapi.json](../simple-shop-doc/阶段五/openapi.json)（v2.1.2 快照：55 路径 / 95 schema，含手机号验证码登录、改密与重置密码、商品编辑）+ 运行时的 `/swagger-ui/index.html`（可试调） |
| 前端字段契约 | [api-contract](../packages/api-contract/src/index.ts)（`schemas/`、`endpoints.ts`、`codes.ts`，唯一来源） |
| SKU 模型、可售性、迁移与前端交接 | [商品 SKU 化方案](../simple-shop-doc/阶段五/阶段五-前置任务-商品SKU化方案.md) |
| 阶段四的状态矩阵、字段语义、错误码含义 | [阶段四契约交接](../simple-shop-doc/阶段四/契约交接.md)（阶段四冻结基线，SKU 相关口径已由上文取代） |
| 阶段五范围、前置改造清单与版本节奏 | [`simple-shop-doc/阶段五/目录.md`](../simple-shop-doc/阶段五/目录.md) |
| 鉴权怎么改的（会话落库、默认拒绝、接入密钥） | [鉴权改造设计 §10–§11](../simple-shop-doc/阶段五/阶段五-前置任务-鉴权改造设计.md) |
| 阶段四范围与任务拆分 | [`simple-shop-doc/阶段四/目录.md`](../simple-shop-doc/阶段四/目录.md) |
| 代码里的码表 | `common/api/ErrorCode.java`（唯一来源，本文不复述） |

接口按调用方分四组，路径前缀即分组：`/api/public/**`（免登录）、`/api/buyer/**`、`/api/seller/**`，以及智能体命名空间 `/api/agent/**`（v1.7.3 起开放准入，v2.0.0 起有商品 feed，v2.0.1 起有 Cart，v2.0.2 起有结算会话 Checkout，v2.1.0 起有商家智能体 chat；智能体接口靠发现文档声明路径而不是占根路径）。`/api/internal/agent-tools/**` 是 backend 给商家智能体 Node 服务用的只读工具数据面，不是平台协议入口。业务码的具体编号与文案以 `ErrorCode` 枚举和《契约交接》为准，本文只在讲规则时引用必要的几个。

鉴权是**默认拒绝**：`SecurityConfig` 的路径规则决定谁能进，未登记的路径一律要身份（未登录时先 401，不会走到 404）。两类凭据都走 `Authorization: Bearer`——会话令牌 `ss_`（人）、接入密钥 `sk_live_`（平台智能体）。买家与卖家令牌不能互用，角色用错端返回 401 + `10002` 而不是 403。

## 技术基线

| 项 | 取值 |
| --- | --- |
| 构建 | Maven，可执行 war |
| Java | 编译目标 21，构建 JDK ≥ 21 |
| Spring Boot | 3.5.16 |
| 持久化 | Spring Data JPA + Hibernate，MySQL 8.0.16+ |
| 迁移 | Flyway + 手写 SQL |
| 会话 | 落库（`simpleshop_session`），只存令牌摘要；滑动 30m + 绝对 12h，可撤销、跨重启有效 |
| 鉴权 | Spring Security 过滤器链，默认拒绝 + 路径白名单；接入密钥 `sk_live_` 走同一条链 |
| 前端 | 前后端分离，后端只提供 REST 与媒体文件 |

## 目录结构

```text
src/main/java/com/simpleshop/
  common/      统一响应与错误码、鉴权（过滤器链、会话、接入密钥）、媒体落盘、限流、UTC 时间、主键生成、审计
  agent/       智能体命名空间：商品 feed、智能体 Cart（v2.0.1）、结算会话 Checkout（v2.0.2）、协议错误外壳、幂等过滤器、发现文档与探活
  account/     买家/卖家账号、卖家客户查询
  address/     收货地址簿
  category/    一级/二级类别
  goods/       商品款与变体（SPU + SKU）、图片、描述块、状态、检索文本
  inventory/   库存（独立聚合，按 SKU 一行；商品只存展示属性）
  order/       订单、订单项、七态流转、收货快照、物流
  cart/        购物车行（不含数量与勾选）
  favorite/    收藏
  payment/     支付端口、Mock 与支付宝沙箱网关、退款流水
  aftersale/   售后单、处理结果、售后退款
src/main/resources/
  application.yml      配置（全部可用环境变量覆盖）
  db/migration/        Flyway：V1 基线 → V2 种子 → V3 阶段三 → V4 阶段四 → V5 支付宝退款 → V6 会话与接入密钥 → V7 交易底座 → V8 商品 SKU 化 → V9 智能体买家身份 → V10 手机号唯一与验证码表 → V11 删除 platform-agent
db/阶段三/              阶段三迁移归档（不参与运行，仅供对照）
```

功能包内 `service/` 放接口、`service/impl/` 放实现，`controller/` 下按 `seller` / `buyer` / `publicapi` 分目录；跨功能只依赖对方的 `api/` 端口。

**依赖方向由 ArchUnit 守门**：`common` 保持隔离、Controller 不碰 Repository、功能包之间不允许循环依赖。阶段四三个新包的边界固定：`order` 可用 `address.api` / `payment.api` / `goods.api`；`payment` 是叶子（接真实渠道也不许反向 import 订单）；`aftersale` 只用 `order.api` 与 `order.enums`，不碰订单的实体、仓储、服务与 DTO。

## 构建与运行

在 `simple-shop-backend/` 目录执行：

```bash
mvn clean compile              # 仅编译，不需要数据库或 Docker
mvn test                       # 默认用 Testcontainers 启动一次性 MySQL；需要 Docker
mvn -Plocal-mysql test         # 改用本机 simple_shop_test；不需要 Docker
mvn clean verify               # 默认同上，含迁移测试与 ArchUnit
mvn -Plocal-mysql clean verify # 本机 MySQL 兜底路径
mvn spring-boot:run            # 启动，需要 MySQL；默认使用 simple_shop
```

- 默认测试镜像为 `mysql:8.0`，与部署使用同一 tag；容器只存在于测试 JVM。首次运行需拉取 `mysql:8.0` 与 `testcontainers/ryuk`，之后走本机镜像缓存。
- `-Plocal-mysql` 用 `TEST_DB_URL`（默认 `jdbc:mysql://localhost:3306/simple_shop_test`），迁移测试会创建随机命名临时库并删除；账号取 `TEST_DB_USERNAME`/`TEST_DB_PASSWORD`，缺省回退 `DB_USERNAME`/`DB_PASSWORD`。
- Testcontainers/JUnit/ArchUnit 都是 `test` scope，不进 `target/simple-shop.war`，生产部署无需 Docker。
- 应用启动时 Flyway 依次执行 V1→V11，随后由 `ddl-auto=validate` 校验实体与表结构。
- 测试控制台只留结果与失败摘要：各测试类的 stdout / 日志在 `target/surefire-reports/*-output.txt`，失败堆栈已裁剪；排查失败先看同目录的 `*.txt` 报告，不要把整段启动日志贴回来。
- 构建产物为 `target/simple-shop.war`，可 `java -jar` 启动。镜像由本工程 `Dockerfile` 构建，编排见 [`deploy/`](../deploy/README.md)。

### 开发期启动脚本

本地启动需要 `DB_URL`、`DB_PASSWORD`、`AGENT_API_KEY`、验证码策略等多个环境变量，推荐用根目录的 `dev-run.ps1`（Windows 也可运行 `dev-run.cmd`）：

```powershell
cd simple-shop-backend
Copy-Item dev.env.example dev.env   # 第一次复制；按本机情况修改 dev.env（已 gitignore）
.\dev-run.ps1                       # 读取 dev.env 后执行 mvn -DskipTests spring-boot:run
```

- 模板 [`dev.env.example`](dev.env.example) 已带本地开发默认值：本地 `simple_shop` 库、Mock 支付、关闭限流、`PHONE_CODE` 默认随机等；不复制也能启动（脚本会回退到该模板并提示）。
- 优先级：当前终端已导出的环境变量 > `dev.env` > `application.yml` 默认值；不会用文件覆盖你临时 `$env:XXX=...` 的值。
- `.\dev-run.ps1 -EnvFile .\other.env` 可切换配置文件；脚本只打印端口/限流/验证码模式，不打印口令或密钥。
- v2.0.3 的验证码默认随机并打印到当前终端；只有自动化联调才在 `dev.env` 里临时写 `PHONE_CODE_FIXED_CODE=246810`（生产/部署不要设置）。

## 配置

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_URL` | 本机 `simple_shop` | JDBC 连接串，已带 UTC 与 utf8mb4 参数 |
| `DB_USERNAME` / `DB_PASSWORD` | `root` / `123456` | 数据库账号 |
| `MEDIA_DIR` | `./data/media` | 媒体根目录；兼容阶段一的 `IMAGE_DIR`，容器部署必须挂持久卷 |
| `AUDIT_LOG_PATH` | `logs` | 审计日志目录，保留 90 天 |
| `SPRINGDOC_ENABLED` | `true` | 是否开放 `/v3/api-docs` 与 Swagger UI；生产建议 `false` |
| `RATE_LIMIT_ENABLED` | `true` | 限流总开关；开发与测试设为 `false`，不要靠调大阈值绕过 |
| `RATE_LIMIT_REGISTER` / `RATE_LIMIT_LOGIN` | 50 / 50 | 每分钟上限；登录按「账号 + 客户端地址」计 |
| `RATE_LIMIT_ORDER` | 1000 | 提交订单的兜底阈值，不是业务规则 |
| `RATE_LIMIT_PHONE_CODE_SEND` / `RATE_LIMIT_PHONE_CODE_VERIFY` | 10 / 20 | 手机验证码发送与校验的每分钟上限，按「手机号 + 客户端地址」计 |
| `PHONE_CODE_TTL` | `10m` | 手机验证码有效期 |
| `PHONE_CODE_RESEND_INTERVAL` | `60s` | 同一手机号 + 用途的重发间隔；新码发出会作废旧码 |
| `PHONE_CODE_MAX_ATTEMPTS` | `5` | 单条验证码最多输错次数，达上限即作废 |
| `PHONE_CODE_FIXED_CODE` | 空 | **仅自动化测试**固定 6 位验证码；生产必须留空，走随机 6 位并打印后端终端日志 |
| `ORDER_PAYMENT_TIMEOUT` | `24h` | 下单未支付的自动取消时限 |
| `ORDER_TIMEOUT_SCAN_INTERVAL_MS` | `60000` | 超时扫描间隔（启动即扫一次） |
| `PAYMENT_MOCK_ENABLED` | `true` | Mock 网关开关；关闭且无真实渠道时支付一律拒绝 |
| `PAYMENT_MOCK_FAIL_CHANNELS` | 空 | 逗号分隔的渠道名，仅供测试注入支付失败 |
| `ALIPAY_ENABLED` | `false` | 开启后支付宝走真实沙箱，其余三渠道仍由 Mock 兜底 |
| `ALIPAY_APP_ID` / `ALIPAY_PRIVATE_KEY` / `ALIPAY_PUBLIC_KEY` | 空 | 沙箱应用凭据（PKCS8 / X509）；开启时缺任一项启动失败，不静默降级 |
| `ALIPAY_GATEWAY_URL` | 沙箱网关 | 换生产环境时必须改 |
| `ALIPAY_NOTIFY_URL` / `ALIPAY_RETURN_URL_BASE` | 空 | 公网完整 URL；回跳地址按订单拼成 `{base}/{orderId}?returned=1`，前端据此轮询结果 |
| `ALIPAY_SIGN_TYPE` | `RSA2` | 只有老应用用 `RSA` |
| `AGENT_API_KEY` | 空 | 平台智能体的接入密钥（`sk_live_` + 32 字节随机数 base64url）。启动时幂等写入 `simpleshop_agent_api_key`，库里只留摘要；空则智能体接口一律 401，商城不受影响 |
| `AGENT_CART_TTL` | `24h` | 智能体 Cart 的绝对有效期（`simple-shop.agent.cart-ttl`）；创建时写死，PUT 不续期 |
| `AGENT_CART_CLEANUP_INTERVAL_MS` / `AGENT_CART_CLEANUP_BATCH_SIZE` | `60000` / `200` | 过期 Cart 清理的扫描间隔与每轮上限；启动即扫一次 |
| `AGENT_CHAT_SERVICE_URL` | `http://localhost:3000` | `POST /api/agent/chat` 的 Node 商家智能体内网地址；Compose 用 `http://agent:3000` |
| `AGENT_INTERNAL_TOKEN` | 空 | backend ↔ agent 的独立服务间 token；空则工具接口一律 401。**不是 `AGENT_API_KEY`**，两边容器必须同值 |
| `AGENT_CHAT_CONNECT_TIMEOUT` / `AGENT_CHAT_READ_TIMEOUT` | `1s` / `9s` | Spring → Node 的建连与读取超时；读取预算是 chat ≤10 秒建议值之内的网关上限 |
| `SESSION_TIMEOUT` / `SESSION_ABSOLUTE_TIMEOUT` | `30m` / `12h` | 会话滑动过期与绝对过期；`SESSION_TOUCH_INTERVAL` 控制续期写库节流（默认 `60s`） |

媒体限制（商品图 / 描述图 5MB、描述视频 20MB、multipart 上限 25MB）与分页默认值都在 `application.yml` 的 `simple-shop.*` 下，改前先读那几行。买家侧上传入口只开放售后凭证图，用途白名单写在服务里，不靠前端自觉。

## 业务口径

### 买家账号、验证码与改密（v2.0.3）

- **用户名与手机号都唯一**（`uk_buyer_username` / `uk_buyer_phone`）。手机号先按 7~20 位数字与 `-` 校验，再去掉短横以纯数字存库与比对；注册、手机验证码登录、智能体 `complete` 隐式建号都走 `AccountRules.phone` 同一口径。重复手机号注册返回业务码 `10011 PHONE_TAKEN`。
- 注册仍只收 `username / password / phone`（`POST /api/buyer/auth/register`）。用户名撞名仍是 `10005`；手机号撞号是 `10011`。隐式建号或验证码首次登录建号时用户名默认取手机号；若该用户名已被别的账号占用，只为新账号追加 `_` + 8 位随机后缀，不改原账号。
- **手机号 + 验证码登录**：`POST /api/buyer/auth/session/phone-code`，请求 `{phone, code}`，返回 `{token, expire_at, new_account}`。验证码校验通过后按手机号定位账号，未注册才新建；`new_account=true` 时前端引导去设置密码。新建账号的初始密码是随机生成、永不返回的占位口令，**不再有全站统一初始密码**；不知道占位口令的人只能先用手机验证码登录，再用验证码设置新密码。
- **验证码**：`POST /api/buyer/auth/phone-code`，请求 `{phone, purpose}`，`purpose` 取 `LOGIN` 或 `RESET_PASSWORD`，两种用途的验证码互不通用。随机 6 位，默认 10 分钟有效，同手机号 + 用途 60 秒内不能重发，新码发出会作废旧码；单码最多输错 5 次，验证通过即一次性消费，错误/过期/复用/超次统一 `10012 VERIFICATION_CODE_INVALID`。重发过频 `10013`，用途非法 `10014`。验证码表 `simpleshop_phone_verification_code` 只存 SHA-256 摘要，不存明文。
- **验证码发送是终端日志通道**：当前没有接短信网关，验证码以 `手机验证码：phone=... purpose=... code=... expires_at=...` 打印到后端日志（info），由管理员查看后人工发送。接口响应只有 `{expire_at, resend_after}`，**不返回明文验证码**；部署机日志权限即安全边界。自动化测试用 `PHONE_CODE_FIXED_CODE` 固定 6 位，默认留空走随机。
- **买家改密**：`PUT /api/buyer/auth/password`（需买家 Bearer），请求 `{old_password, new_password}`；原密码不符 `10003`，新密码不合规 `10004` 或 400 字段错误。**手机验证码设置/重置密码**：`POST /api/buyer/auth/password/reset`（公开），请求 `{phone, code, new_password}`；未注册手机号也可经 `RESET_PASSWORD` 验证码先建号再设密码。两种改密都要求新密码至少 8 字符且 UTF-8 不超过 72 字节，成功后通过 `AfterCommit` 吊销该买家**全部**会话并写 `CHANGE_PASSWORD` 审计（不记口令）；事务回滚不提前踢人。
- 上述四个新端点与 4 个新业务码已同步到 `packages/api-contract` 与 `阶段五/openapi.json`（55 路径 / 94 schema）；`OpenApiTest` 与 `AuthApiTest` 覆盖。新增限流 `Scope`：`PHONE_CODE_SEND` / `PHONE_CODE_VERIFY`（默认 10 / 20 次每分钟，测试关闭总开关）。

### 类别与商品（SPU + SKU）

- 类别只有两级；商品必须挂二级类别，一级只做分组。一级类别删除前必须没有二级子类，二级类别删除前必须没有当前商品引用。
- 商品是两级：**款（SPU）**承载名称、类别、描述、图集与上下架；**变体（SKU）**承载价格、库存、规格与商家编码，是加购/下单/扣库存的最小单位。同一款 1–20 个变体，卖不同容量/颜色必须拆 SKU，不得把变体塞进 `attributes`。
- 发布一次提交「一款 + N 个变体」：变体价格与初始库存逐行给；多变体时每行规格非空、`specs` 的 key 集合完全一致、规格组合唯一、`sku_code` 全局唯一。`attributes` 是款级描述性属性（材质、保温时长），与变体规格分开放。
- 发布后可用 `PUT /api/seller/goods/{id}` 编辑名称、类别、描述（整批替换）、属性与定制描述/售后政策（审计 `UPDATE_GOODS`）；价格、规格、库存与图片不可改，也不增删变体（库存走按变体接口，类别也可走原改挂接口）。停售某个变体用库存 0，而不是删除。
- 主图可选；图集最多 8 张且必须先有主图；主图 + 图集合计最多 9 张。变体可选自己的主图，空则回落到款主图。
- 描述是 TEXT / IMAGE / VIDEO 的有序内容块，不存 HTML；文本总长 1000 字符，单块同样最多 1000。发布时另存一份纯文本 `description_text`，与名称、属性、全部规格、编码一起投影成归一化 `search_text`，供检索与 agent feed 使用。
- 定制描述 `customization_description` 与售后政策 `aftersale_policy` 是 v2.1.2 新增的款级卖家说明文本：各 ≤500 码点、可空（空白存 NULL）、不含控制字符与 `< >`，违规回 `20031`；随卖家与公开详情返回，不进 `search_text`。v2.1.3 起 feed 的 `description` 会在有定制说明时追加卖家原文与「如需定制，需回 Web 端下单」的引导；内网 agent 检索也额外匹配这两项说明，不改公开检索投影或 feed 的 `id` 语义。
- 款只有 `ON_SALE`、`OFF_SHELF` 两态；已下架必须带原因 `MANUAL` / `STOCK_ZERO` / `SOLD_OUT` 与下架时间，在售时两者都为空。**状态只在款上**，变体没有独立状态。
- 变体可售 = 款在售 && 该变体库存 > 0。库存 0 的变体在详情里照常展示（前端置灰），但不能加购、下单。
- 库存是**独立聚合**：每个 SKU 一行，库存变更一律经 `inventory` 服务，不要绕过它直接改款表。全部变体库存为 0 → 自动下架（`STOCK_ZERO`）；库存耗尽下架且补货到任一变体大于 0 → 自动上架并清空原因。手动下架是终态：库存只读，类别仍可改挂。
- 没有「有未完成订单就不许下架 / 不许清零」的限制（阶段四删除该规则，`20020` 停用）：库存不预占、成交才扣减，卖家随时可下架或调库存；成交扣减到全部为 0 仍自动下架（`SOLD_OUT`）。
- 卖家列表可按状态与下架原因筛选；原因只能与 `OFF_SHELF` 组合，否则按参数错误拒绝。列表与详情给价格区间 `price_min`/`price_max`、库存合计 `stock` 与 `sku_count`。
- 公共列表按款展示，只放行 `ON_SALE`；详情返回全部变体及各自 `purchasable`，以前端拿到为准，不在前端重算。

### 地址

- 三个字段：收货人、手机号、一行详细地址；不做省市区、邮编，也不允许换行。电话沿用账号口径（7~20 位数字与 `-`）。
- 每个买家最多 10 条地址，第一条创建即默认；之后只能通过「设为默认」切换，编辑不动默认标记。
- 同一买家最多一条默认由数据库唯一索引（生成列 `default_key`）兜底；设默认时先清旧默认再置新的，两次 flush 保证不撞索引。
- 删除默认地址后，由剩余里最新创建的一条补位；全部删光则没有默认。
- 订单只存下单时的地址快照，之后改、删地址簿都不影响历史订单；买家可在**未发货**订单详情通过 `PUT /api/buyer/orders/{id}/address`（弹窗从地址簿单选）主动补/改收货快照，地址必须属于本人，只替换收货三项，不改订单状态/金额/明细，可反复改（`D-34`）。
- 归属按令牌主体判定，他人地址一律按不存在返回。

### 订单

- 七态：`PENDING_PAYMENT` → `PAID` → `CONFIRMED` → `PREPARED` → `SHIPPED` → `COMPLETED`，另有终态 `CANCELED`；整单流转，只能按序前进一格，不可跳级或回退。
- 交易完成只由买家确认收货推进，卖家没有「完成订单」接口；成交时在售商品按明细数量扣减，任一不足整单拒绝、订单停在已发货，补货后可重试；已下架商品成交不扣库存（这是 Web 侧的唯一例外，智能体侧不适用，见下节）。
- 买家在进入「已发货」前可取消；卖家在「交易完成」前可取消（含已发货）。取消不改变库存，取消人与时间只记操作日志。
- 已支付订单取消即全额原路退款：先落一条 `ORDER_CANCEL` 流水（`PENDING`），渠道确认后转 `SUCCEEDED` 并记下渠道退款单号；待支付取消不退款。重复取消返回成功但不会重复退。
- 下单起 24 小时未支付由定时任务自动取消（启动即扫、按批处理、每笔独立事务），不改库存（已扣过的智能体订单会回补，见下节）、不退款。
- 发货后卖家可以改承运商、单号与备注，订单状态不变。这是高频修正动作，**不写审计**；只有已发货且未取消的订单允许。
- 下单必须选一个已存在的收货地址，订单存收货人/手机号/地址快照；下单只校验商品在售与库存，不锁库存行、不预占。
- 发货前买家可补/改订单收货地址：只有待支付/已支付/已确认/备货完成四态可改，已发货及终态回 60002；地址须为本人地址簿条目（否则 80004）；智能体订单的占位地址「待补充收货地址」补上后即可发货，仍为占位时卖家发货回 80004。改地址记 `ORDER_UPDATE_ADDRESS` 审计。
- 支付走 Mock 网关：四个渠道都成功，失败由 `mock.fail-channels` 注入给测试用；支付失败不写 `payment_channel` / `paid_at`，订单停在待支付。
- 下单只收明细与数量，同一订单内重复 SKU 按参数错误拒绝，不做数量合并。
- 列表与详情只回订单头，**不含订单项**；明细按订单 ID 单独查，列表分页、明细不分页，避免一层返回里出现两层分页。
- 订单头统一返回收货快照、支付（渠道、时间）、物流（承运商、多行单号、备注）与退款汇总：`refunded_amount` = 取消退款 + 售后退款，`aftersale_count` 为售后条数（售后列表按 `order_id` 单独查）。
- `pay_deadline` 只在待支付订单上有值，前端据此倒数，不要自己按 24 小时算；订单项带 `order_item_id`，售后按订单项而不是商品定位。
- 买家只能读自己的订单，他人订单按不存在处理；卖家可读全部订单。
- 「订单管理」「按客户」「按商品」三个入口在后端只是同一个列表的筛选条件（`status` / `buyer_id` / `goods_id` 可组合），进详情一律按订单主键查；按商品筛选经订单项反查订单 ID。

### 库存的两个扣减时点（阶段五起）

**同一份库存，两条扣减路径。改订单或库存相关代码前先读这一节，不要"顺手统一"。**

| | Web 订单（`source=WEB`） | 智能体订单（`source=AGENT`） |
| --- | --- | --- |
| 扣减时点 | 买家**确认收货**时（成交才扣） | `complete`（生成订单）时 |
| 确认收货 | 扣减 + 记录 `stock_deducted_at` | **跳过扣减**，只推进状态 |
| 取消 / 超时 | 不涉及回补（本来就没扣） | 已扣且未回补 → 回补并记 `stock_restored_at` |
| 已下架商品 | 仍可成交、不扣库存（历史例外） | **不可成交**，`complete` 直接 409 |

- **判断只看两个时间戳**：`stock_deducted_at` 是否为空决定"扣没扣"，`stock_restored_at` 决定"还没还"。`source` 只决定"谁在什么时点扣"，回补逻辑不看它。
- **Web 行为零变化**：`confirmReceipt` 只在 `stock_deducted_at` 为空时走原来的扣减块；三条取消路径统一调 `OrderStockRestorer.restoreIfNeeded`，该方法第一行就判空返回，Web 订单不产生任何额外查询或加锁。
- **为什么容忍两套时点**：协议要求 `complete` 校验并扣减，而存量口径是成交才扣；改任何一边都要动下单入参、取消回补与全部 E2E。代价是同一字段两种记账方式，所以用门禁 + 测试锁住，而不是靠注释提醒。
- **门禁**：`PackageDependencyTest` 有 `order → agent`、`agent → order 内部`、`common → agent` 三条规则。想合并两种时点，必须先改门禁，是一次显式决定。
- **代码位置**：Web 扣减在 `BuyerOrderServiceImpl#confirmReceipt`；回补在 `OrderStockRestorer`；`StockPort#restoreAll` 与 `deductAll` 用同一加锁顺序（按 SKU 升序）。智能体侧的扣减组件 `AgentStockDeductor` 随 v2.0.2 的 `complete` 落地，放在 `agent` 包，只经 `goods.api` / `inventory.api`。

### 智能体接口的幂等（阶段五起）

- 只作用于智能体命名空间的交易类 **POST**（`/api/agent/**` 中除 `POST /api/agent/chat` 外的接口）；存量 POST 与 chat 一个字段都不受影响。chat 是只读问答，平台测试连接不带幂等头，带同一 `Idempotency-Key` 也不回放旧答案。
- 顺序是「鉴权 → 版本头 → 幂等」：没身份先 401、没版本头先 400，最后才认领幂等键。缺 `Idempotency-Key` 直接 400 `INVALID_PARAMS`（`param` 指向该头）。
- 同 key 同请求体（重试）：回放缓存的状态码与响应体，响应头 `Idempotent-Replayed: true`，业务代码不会再执行一次。
- 同 key 不同请求体：409，不执行、不覆盖；同一请求仍在处理中：409，等它完成后再重试。
- 只缓存 **2xx**：失败（4xx/5xx/异常）会删掉记录，允许同一个 key 重试。处理中超过 5 分钟视为上次已崩溃，重新接管；记录保留 **30 天**，由定时任务清理。幂等键按**商户级 + 接口路径**分作用域：库内键为 `SHA-256(endpoint + "\n" + key)`，同一把 key 用在两个不同 POST 接口互不干扰。
- 指纹 = 方法 + 路径 + 请求体的 SHA-256；实现是 `agent/idempotency` 下的过滤器，用 `ContentCaching` 两个 Wrapper 在控制器读写前后截住 body。409 `ORDER_ALREADY_EXISTS` 也带 `Idempotent-Replayed: true`。

### 智能体接入入口（阶段五起）

| 路径 | 鉴权 | 说明 |
| --- | --- | --- |
| `GET /.well-known/acp.json` | **公开** | 发现文档：协议版本、能力、四个入口地址。平台在带密钥之前就要读它，所以不要求令牌与版本头 |
| `GET /api/agent/feed` | AGENT 密钥 + `API-Version` | 商品发现，**v2.0.0 已实现**（见下节） |
| `/api/agent/carts`、`/api/agent/carts/{id}` | AGENT 密钥 + `API-Version` | 智能体购物车，**v2.0.1 已实现**（见下节） |
| `/api/agent/checkout_sessions`… | AGENT 密钥 + `API-Version` | 智能体结算会话，**v2.0.2 已实现**（见下节） |
| `POST /api/agent/chat` | AGENT 密钥 + `API-Version` | 商家智能体，**v2.1.0 规格细节 / v2.1.1 售后 / v2.1.3 定制**（见下节；不走交易类幂等） |

- 只有 `/.well-known/` 需要 nginx 显式转后端（协议钉死的地址）；其余智能体路径都在 `/api/agent/**` 下，复用 `/api/` 代理。协议允许自定义资源路径，代价是与示例里的 `/carts` 不同名，靠发现文档与平台登记页消除歧义。
- 发现文档的入口地址与出站媒体地址都由 `simple-shop.public-base-url` 绝对化；未配置时给相对路径，只适合本地。
- **智能体命名空间不参与限流**：保护性限流覆盖注册、登录、手机验证码发送/校验与下单，按 IP/账号/手机号计数。平台从固定出口调用，给它加限流容易在演示时误伤；要加需新增 `RateLimiter.Scope` 并评估单副本约束。

### 商品发现（feed，v2.0.0）

- **一行一个变体（SKU）**：一款多规格在 feed 里是多行，`id` 就是结算时引用的 SKU id；不按款聚合、不把变体塞进 `attributes`。
- **只出在售款**；库存 0 的变体仍然输出（`stock: 0`），但已下架款整款不出现。
- **分页按协议**：`page` 从 1、`size` 默认 50、上限 100，超过直接 400 而不是截断；`total` 是**变体行数**。这是智能体命名空间的分页口径，**不要**复用存量 `page/page_size`（默认 10 的那套）。
- 排序是 `create_at desc, spu.id, sort_no, sku.id`：`create_at` 只到秒，后面两个键拆同秒与同款的并列；只按创建时间翻页会重复或漏行。
- `attributes` = 该变体规格在前 + 款级描述属性补位，同 key 以规格为准；`price` 是整数分；`images` 是绝对地址（变体主图在前）。
- 契约不在 springdoc 与 `packages/api-contract` 里：控制器标 `@Hidden`，`OpenApiTest` 的路径数不变；字段口径见[《ACP 接口实现说明》](../simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md) §2。
- 错误形状只由 `AgentExceptionAdvice` 决定（`@Order(HIGHEST_PRECEDENCE)`）：未预期异常是 500 `INTERNAL_ERROR`，参数错误是 400 `INVALID_PARAMS`，不混入 `{code, message, data}` 外壳。

### 智能体购物车（Cart，v2.0.1）

- 独立资源，四个端点：`POST /api/agent/carts`（201）、`GET /api/agent/carts/{id}`、`PUT /api/agent/carts/{id}`、`POST /api/agent/carts/{id}/cancel`（均 200）。**没有 `GET /api/agent/carts` 列表**，只认自己 POST 得到的 id。
- 与商城购物车完全隔离：只读写 `simpleshop_agent_cart` / `simpleshop_agent_cart_item`，不读 `simpleshop_cart_item`；不做 Web 车映射的混合流程（Web 车没有数量/勾选/id，硬映射只能编造 quantity=0，也过不了 `ck_agent_cart_item_quantity`）。`PackageDependencyTest` 新增 agent 不得依赖商城 cart 包的门禁。
- 响应按协议走**嵌套行项**与 `{type, amount}` 合计（区别 Checkout 的扁平行与 `{label, amount}`）；`unit_amount` 由当前 SKU 价转分，`total` 等于 `subtotal`，不输出 stock/status 等协议外字段。`item.name` 只取款名；`continue_url` 是 `{public-base-url}/cart/{id}` 的占位链接。
- 请求只校验 SKU 存在（`id` 非空 ≤50、`quantity` 整数 ≥1、同请求 SKU 不重复；缺 SKU → 404 `PRODUCT_NOT_FOUND`，`param` 指向该行）。**不校验库存与上下架**——缺货/已下架的 SKU 照常写入，权威校验留给 Checkout 的 `complete`。`line_items` 可空，PUT 可传 `[]` 清空。
- 24h **绝对过期**（`simple-shop.agent.cart-ttl`，PUT 不续期）；不存在/已取消/已过期的 GET、PUT、cancel 一律 404 `CART_NOT_FOUND`。取消返回取消前内容并把状态置 `CANCELED`，之后 404；过期不写状态，由清理任务按批锁行后先删明细再删车。`POST`（建车/取消）走既有幂等过滤器，重放与冲突口径同其它 agent POST；PUT 是全量替换，同 SKU 复用原行项 id，车 id/buyer/expires_at 不变。
- 控制器 `@Hidden`，不进 springdoc 与 api-contract；`AgentPaths.CARTS` 与发现文档同源。本版不新增迁移，口径、测试与决策见[《ACP 接口实现说明》](../simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md) §3。

### 智能体结算会话（Checkout，v2.0.2）

- 五个端点都在 `/api/agent/checkout_sessions` 下：`POST`（201 创建）、`POST /{id}`（200 改单）、`GET /{id}`（200 检索）、`POST /{id}/complete`（200 确认下单）、`POST /{id}/cancel`（200 取消）。**没有列表端点，也没有过期与清理任务**——会话靠三态终结，与 Cart 的 24h 绝对过期刻意不同。
- 响应是完整权威状态：`id, status, currency, line_items, totals, messages, links`，已完成时另带 `order`。行项是**扁平** `{id, name, quantity, unit_price, line_total}`（`id` 即 SKU id），合计 `{label:"subtotal", amount}`；**不要与 Cart 的嵌套行项 / `{type, amount}` 共用 DTO**。`order` 仅 `{id, checkout_session_id, permalink_url}`，不带 status；会话 `completed` 只表示订单已生成，不是已支付。
- 创建与改单：`line_items` 必填非空（缺或 `[]` → 400）；每行 `id` ≤50、`quantity` ≥1、同请求不重复；缺 SKU → 404 `PRODUCT_NOT_FOUND`；**不校验库存与上下架**（留给 `complete`）。创建时固化名称、规格、单价快照；改单只改数量并保留老行快照，新 SKU 按当下现价拍快照，请求中多余行删除、同 SKU 复用原行项。`currency` 可省固定 `CNY`；`buyer` 四字段均可选（id ≤50 / name ≤100 / email ≤254 / phone 7~20 位数字与 `-` 且至少 7 位数字，空值归 null，格式错 400 指到 `$.buyer.<field>`），存会话追溯且 `phone` 在 `complete` 作身份锚，响应不回显。
- 状态与错误：`in_progress → completed / canceled`；不存在或已取消 → 404 `SESSION_NOT_FOUND`；终态再取消 → 405 `SESSION_NOT_CANCELABLE`；已完成会话再 `complete` / 再改单 → 409 `ORDER_ALREADY_EXISTS`，在四键错误对象之外额外带原 `order` 并带响应头 `Idempotent-Replayed: true`，其余错误仍严格四键。同 key 重放走既有幂等过滤器（只有 2xx 才缓存）。
- `complete` 在同一事务内：锁会话行 → 校验 buyer/shipping 并补记 buyer（不覆盖已有）→ 必须取到 `phone`（缺则 400 `$.buyer.phone`）→ 按手机号定位/隐式注册账号（v2.0.3 起手机号唯一，只按 `phone` 列定位；未注册新建，用户名默认=手机号，撞用户名时为新账号加 `_`+8 位随机后缀、原账号不动；初始密码随机生成且不返回，用户用手机验证码登录后再设置密码）→ 解析收货快照（`shipping_address` 优先 → 账号默认地址 → 占位「待补充收货地址」）→ 按行校验在售并 `StockPort.deductAll` 整单扣减（缺货/已下架 409 `STOCK_NOT_ENOUGH`，`param` 指向该行 quantity，一行不扣）→ 售罄整款自动下架（`SOLD_OUT`）→ 经 `order.api.AgentOrderPort` 落单 → 会话置 `completed`。订单 `source=AGENT`、`status=PENDING_PAYMENT`、`fk_buyer_id` 为真实买家账号、`agent_buyer_ref` 取会话平台买家、`checkout_session_id` 指向会话、写 `stock_deducted_at`；失败整体回滚，会话仍 `in_progress`。订单后续被取消或超时由 `OrderStockRestorer` 按 `stock_deducted_at` 回补库存。
- 并发：改单、`complete`、取消都在会话行锁（`findByIdForUpdate`）上串行；同会话并发 `complete` 只成功一次、多个会话抢最后一件不超卖。并发首次建号用 `insert ignore` 让手机号唯一键裁决，被忽略的事务再当前读赢家，不用会与插入互锁的间隙锁。控制器 `@Hidden`，不进 springdoc 与 api-contract。**V9 迁移**新增会话 `agent_buyer_email`/`agent_buyer_phone`、Cart `buyer_id/buyer_name/buyer_phone`；**V10 迁移**把买家手机号规范为纯数字并升级为 `uk_buyer_phone` 唯一键、新建 `simpleshop_phone_verification_code`（表数 25）；口径、测试与 D-10～D-40 决策见[《ACP 接口实现说明》](../simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md) §4、§12。

### 商家智能体（v2.1.0 规格细节 / v2.1.1 售后 / v2.1.3 定制）

- `POST /api/agent/chat` 是唯一公网入口，仍由既有 agent 过滤器负责 AGENT Bearer、`API-Version` 与协议错误外壳；**chat 不走交易类 POST 的 `Idempotency-Key` 校验/缓存**（平台测试连接不带该头，带同一 key 也不回放旧答案）。Spring 只做校验/网关：`AgentChatService` 把 `{session_id, question, context}`（可带 `product_id`/`history`）经内网发给 Node `POST /internal/chat`，返回 `{answer, products}`；Node 服务、Pi SDK、DeepSeek 与工具白名单见 [`simple-shop-agent/README.md`](../simple-shop-agent/README.md)。
- 请求校验在上游先做：`session_id` ≤100、`question` ≤2000、`product_id` ≤50、`history` ≤20 条且只能是 `user/assistant`、单条 ≤2000；**`context`、`context.product_id`、`history` 缺失都按空处理（平台测试只发 `context.product_id`）**，未知字段/非法类型仍走 `INVALID_PARAMS`。Node 返回的 `products` 是本次工具实际读到的 feed SKU id（最多 20 个）；空答案或 Node 故障统一是 `500 processing_error / INTERNAL_ERROR`，不向平台回传上游细节。
- Node 的只读工具分两组，均从 Spring 数据面读当前值、不查 Node 自身库：v2.1.0 的商品规格两个——`GET /api/internal/agent-tools/products/search?keyword=&limit=`（在售 SKU 关键字检索，limit 1–20）与 `GET /api/internal/agent-tools/products/{skuId}`（按 feed SKU id 返回规格、款级属性、描述纯文本、**款级 `customization_description`/`aftersale_policy`（未配置为 null）**、分价格、库存、可购买性及同款全部变体）；搜索命中也匹配两项卖家说明，候选行同样带出。v2.1.1 的订单/售后两个见下条。内部路径只认 `X-Agent-Internal-Token`（`InternalAgentTokenFilter` + `ROLE_INTERNAL_AGENT`），nginx 对 `/api/internal/` 直接 404；它们不进 Web `openapi.json`/`api-contract`。
- 数据经 `goods.api.AgentProductSpecPort` 的只读实现读取；`FeedQueryAdapter` 扩展为按 feed SKU id 查当前在售款/兄弟变体，并在内网检索里同时匹配 `search_text` 分词与两项卖家说明（不改 `search_text` 投影）。**不修改 feed 的 `id` 语义、不新增表、不新增迁移**。Node 不直连 MySQL；v2.1.0 不持久化 chat 会话（单次请求由 `session_id`/`context.history` 重建）。如果后续确需会话/问答存储，优先复用 MySQL（由 Spring 拥有并代查，或使用独立库），不要为此引入 Redis/向量库。
- 系统提示词涵盖「规格细节」「定制」「售后」；不提供加购/下单/支付/改库存/提交售后/同意退款等写工具，也**不能通过 ACP/Cart/Checkout 下单定制商品**——符合条件的回答只按商品 `customization_description` 说明并引导回 Web 商品详情页。商品自家 `aftersale_policy` 优先于店铺通用售后政策，政策没有写到的不得承诺。工具结果/商品描述/订单与售后字段是事实源，无数据不能编造；工具调用上限 6、默认总预算 8 秒、单请求并发上限 4。设计和验收边界见[《v2.1.X 商家智能体实现说明》](../simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md)。
- 测试不调付费模型：`AgentChatApiTest` 用 mock Node 客户端覆盖协议/校验/上游失败与「无幂等头、无 history 的测试连接报文」，`HttpAgentChatClientTest` 用本机 HTTP stub 覆盖 Spring→Node JSON/token 契约，`AgentProductSpecToolApiTest` 覆盖 token/规格详情/搜索/下架/缺货变体与两项卖家说明的检索；v2.1.1 的 `AgentOrderToolApiTest` 覆盖 token、字段白名单、Web 订单 404、空售后、一单多条及售后单对应订单项；真实 DeepSeek 链路在部署联调时另验，不把 key 带进 CI。
- **v2.1.1 售后**：新增三个只读工具——`get_order_info` / `get_aftersale_info`（只接受订单号，且只查 `source = AGENT` 的订单；Web 订单与不存在同样 404）与 `get_store_policy`（Node 本地 `store-policy.ts`，四主题：`aftersale` / `shipping` / `invoice` / `order`）。对应内部接口 `GET /api/internal/agent-tools/orders/{orderNo}` 与 `.../orders/{orderNo}/aftersale`（仍只认 `X-Agent-Internal-Token`、`@Hidden`，不进 openapi/api-contract）；出参白名单不含收货人姓名/电话/地址、买家标识、售后申请文案。`AgentOrderToolPort`（`order.api`，由 `order.service.AgentOrderToolAdapter` 实现）与 `AgentAftersaleToolPort`（`aftersale.api`，由 `aftersale.service.AgentAftersaleToolAdapter` 实现）隔离领域内部，agent 只依赖两份 api；`AftersaleRepository.findByOrderIdOrderByCreateAtDescIdDesc` 为唯一新增查询方法。时间仍 UTC（无时区后缀，模型按提示词换算北京时间），订单/售后状态与结果的中文标签由后端给出；不新增表与迁移。
- **v2.1.3 定制接入与售后完善**：商品详情/搜索出参补 `customization_description` 与 `aftersale_policy`；节点提示词增加定制原文、回 Web 下单、商品专属政策优先等规则。订单明细补 `product_id`（feed SKU id），售后单补 `item_index`（从 1 起，对应订单 items 顺序）、`product_id`、`goods_name`、`sku_spec`，仍不暴露订单项内部 id、买家与收货人信息。feed 描述在有定制说明时追加定制原文与回 Web 端下单提示；只读、不新增工具或迁移。

### 售后

- 只有**交易完成**的订单可以按订单项申请售后；同一订单项可以多次申请（换货之后仍可再申请），是否受理由卖家线下判断，申请阶段不拦。
- 申请只填标题、描述与图片。售后类型（退货退款 / 仅退款 / 换货）由卖家处理时登记，买家申请时不选。
- 图片先走买家上传接口（只接受售后凭证用途，单张 5MB、JPG/PNG），申请时只传返回的 URL；外链与跨用途地址都会被媒体服务拒绝。
- 列表按申请时间倒序分页，可按状态、订单 ID 筛选；详情只能看自己的。单号形如 `AS202611260001`。
- 卖家登记结果时三选一：`RETURN_AND_REFUND` / `REFUND_ONLY` / `EXCHANGE`。退款类结果由后端按订单项「单价 × 数量」算金额，不接受前端传值；换货不产生退款。
- **同一订单项只能退款一次**：完成并退款前锁订单项行再判额度，第二次拒绝；额度同时由数据库唯一索引兜底（同一订单项最多一条「已完成 + 退款类」）。换货不占额度。
- **售后退款也真退**：完成退款类售后时按订单项金额原路退回，并落一条 `AFTERSALE` 流水（`ref_id` 是售后单 ID，一条订单可以有多条）。`refunded_amount` = 取消退款流水 + 售后单金额，两处不重叠——支付包的合计只统计 `ORDER_CANCEL`，否则同一笔钱会算两遍。
- 完成是终态：已完成不能再取消或改结果；取消只对未处理的单有效，重复取消按成功返回。取消后可以重新申请，生成新单号；「取消」与「拒绝」是同一个动作，没有独立的已拒绝态。

### 购物车与收藏

- 购物车行只存「买家 + SKU + 加购时间」；数量与勾选由前端 localStorage 维护，不落库、也不产生接口。
- 「买家 + SKU」由唯一键保证唯一：重复加购不新增行，也不刷新加购时间。移除与取消收藏幂等，行不存在同样返回成功。
- 收藏与购物车同粒度（都按 SKU）：详情页收藏的是当前选中的变体，转收藏是「把这条购物车行变成收藏行」，`moved_count` 与购物车勾选件数一致。
- 是否可选在读取时由款状态派生，不落库：`selectable` 与 `detail_available` 都等价于「所属款在售」。**库存不足仍可选中**，缺货由结算时校验拦截。已下架行保留展示并带下架原因，复售自动恢复。
- 购物车列表不分页：前端要算总价与角标，翻页会漏行。收藏列表分页。
- 转收藏整批成功或整批拒绝：入参里有一件不可选就整单拒绝、一行不动；只转本购物车真实存在的行，`moved_count` 恒等于真正转过去的件数。写收藏与删购物车行在同一事务。
- 详情页的「收藏 / 已收藏」按 SKU 查单条状态，不要靠翻收藏列表判断——列表分页，超过一页就会漏。

### 客户

- 客户列表与详情只读：字段仅限用户名、电话与注册时间，不提供搜索、统计或导出。客户资料里**没有收货地址**——地址属买家侧地址簿，订单只存下单时的快照。
- 购买历史不在客户详情里内嵌：卖家订单列表支持按 `buyer_id` 筛选，直接按订单粒度查该客户的订单即可。

## 数据库

- 开发库 `simple_shop`、测试库 `simple_shop_test`、E2E 库 `simple_shop_e2e` 互相隔离，不要混用。
- 活动迁移脚本：V1 基线（12 张表）、V2 种子（卖家账号）、V3 阶段三（删意向与归档四表、商品加下架原因与时间、建订单/订单项/购物车/收藏）、V4 阶段四（订单加收货/支付/物流字段并转七态、删买家默认交易地点、建地址与售后四表）、V5 支付宝退款状态、V6 会话与接入密钥（`simpleshop_session` + `simpleshop_agent_api_key`）、V7 交易底座（幂等记录、agent 购物车两表、结算会话两表、订单加来源与库存时间戳、系统 agent 账号与默认地址种子）、V8 商品 SKU 化（`goods` 改名 `goods_spu`、新建 `goods_sku`、每个旧商品复制成一个单变体、加 `description_text`/`attributes`/`search_text` 并删款上价格、库存与图片/描述块/购物车/收藏/订单项/agent 两表改指）、V9 智能体买家身份（2026-12-17 补充澄清：会话加 `agent_buyer_email/phone`，Cart 加 `buyer_id/name/phone`，买家表加 `idx_buyer_phone` 普通索引）、V10 手机号唯一与验证码（2026-12-17 v2.0.3：历史手机号去短横后加 `uk_buyer_phone` 唯一键并删旧普通索引，新建 `simpleshop_phone_verification_code`）、V11 删除旧口径的 `platform-agent` 买家种子及默认地址（新订单只挂真实买家账号，遗留占位手机号会与隐式注册冲突）。迁移后共 **25 张表**。
- `V3` 归档在 `db/阶段三/`，与执行版本保持一致；**已发布的迁移脚本不得修改**，只能追加新版本。
- `V4` 要求订单表为空：开发库与 E2E 库按「备份 → 删库 → 启动由 Flyway 跑到当前版本」重建，旧订单不迁移。**V6/V7 只新增表与可空列，从 v1.6.1 升级不需要重建库。**
- `V8` 用「继承旧商品 id」的原地迁移，购物车/收藏/订单项/库存/agent 两表的引用值一条都不用改，历史订单零改写；SPU 与迁移行 SKU 的 id 相同，新发布的数据用 `SPU`/`SKU` 前缀区分。id 是不透明主键，任何代码不得按前缀判断类型。
- **v2.0.3 的 V10 要求手机号唯一**：脚本先把历史手机号去掉短横再加唯一键；如果旧库里仍有同一手机号的多条账号，迁移会因 `uk_buyer_phone` 冲突失败（不静默删除/合并账号）。本次允许并需要重建开发、测试与 E2E 库（至少清理重复手机号后再迁移），旧数据卷不能直接跨到 v2.0.3。
- 数据库按阶段重建，旧数据卷不能跨阶段复用。种子账号只有卖家 `seller`（口令 `Abcd@1234`，首次登录后请修改）；V7 曾种下的智能体 `platform-agent` 买家账号及默认地址已由 V11 删除，不再有可用旧账号承接新订单。
- v2.0.1 已落地 `simpleshop_agent_cart` / `_item` 的实体、服务与过期清理（V7 建表、V8 改指 SKU，无新迁移）；v2.0.2 已落地 `simpleshop_checkout_session` / `_item` 的实体、服务与五个 Checkout 端点（同为 V7 建表、V8 改指 SKU，无新迁移）。v2.0.3 的 V10 建验证码表并收紧手机号唯一，账号与验证码逻辑仍在 `account/`。

## 代码约定

- 时间写入统一使用 `DatabaseTimeProvider`，库内一律 UTC；实体时间字段保留 `@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)`。
- 会话落库、只存令牌摘要；区分买家与卖家角色，令牌不能互用。改密与登出写 `revoked_at`，行保留 7 天后由定时任务清理。
- 请求 DTO 在边界做存在性、长度与上下界校验（`@Valid` + Bean Validation），失败返回 HTTP 400 + 参数错误码并附 `errors: [{field, message}]`，字段名使用请求体 JSON 键。
- 账号字段的语义校验仍在 Service 层：用户名/账号 1~50 字符且不含空白/控制字符/尖括号；密码至少 8 字符且 UTF-8 不超过 72 字节；电话为 7~20 位数字与 `-`，**买家账号的身份手机号校验后去掉短横按纯数字存与比对**（地址簿/收货快照的手机号仍按原格式保存）。注册只收用户名、口令、电话，多传未定义字段会 400。
- 类别名、商品名去首尾空白后 1~50 字符，拒绝控制字符、换行与尖括号；变体价格必须大于 0、不超过 999999.99 且最多两位小数；变体初始库存至少为 1。
- 属性/规格项 key 1–20 字符、value 1–50 字符（规格 value 上限 30），拒绝控制字符与尖括号；款级属性最多 20 项，每个变体最多 5 项规格，一款最多 20 个变体。
- 描述内容块按 `sort_no` 保存纯文本、图片、视频的混排顺序；纯文本整段 1000 字符上限由应用层校验。
- 媒体 URL 必须指向对应用途目录下已落盘的文件；发布时按用途、扩展名和文件存在性回验，拒绝外链和目录穿越。文件名由服务端生成，数据库只存相对 URL。
- 商品状态与下架原因只经实体的 `offShelf(reason)` / `backOnSale()` 变化，不提供单独写状态或原因的方法。
- 控制器只调用本功能 Service，跨功能读取走 Service 或只读端口。
- 事务内不可回滚的副作用（审计日志、改密后的会话撤销）统一经 `AfterCommit` 推迟到提交成功之后。
- 审计只收**有业务后果**的动作：账号、商品与类别、订单状态流转、支付与退款、售后。加购、收藏、改物流这类高频且无后果的动作不写审计——它们会把真正要查的事件淹掉，也白占 90 天保留空间。
- 注释只保留职责与非显然约束，写清「为什么」，不引用文档编号。
- 测试不断言审计日志与运行日志：日志是排查手段，不是契约；测试只断言业务状态、返回码与库内数据。

### 改商品/订单状态或迁移时的检查清单

只改表或只改一处实现最容易留下不一致，涉及状态或表结构时逐项过一遍：

1. 枚举定义与查询条件（筛选、校验、DTO 序列化）；
2. Flyway 新迁移（不改已发布脚本），必要时带旧状态值换算；
3. 状态迁移与并发测试（跳级、回退、重复提交、并发扣减）；
4. 买家端与卖家端的文案、筛选项与按钮显隐；
5. 状态与库存的一致性（在售无原因、已下架有原因；`MANUAL` 库存大于 0，另两类为 0）。
