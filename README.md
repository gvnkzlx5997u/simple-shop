# simple-shop 在线购物系统

> 单卖家在线购物系统：买家注册登录后浏览在售商品，加入购物车或收藏，结算下单并支付，确认收货后可申请售后；卖家在后台维护商品与类别、确认备货发货、处理售后。系统不承载真实支付渠道与物流轨迹。

## 阶段进度

> 阶段状态与完成进度只登记在这里和各端 README，`AGENTS.md` 不再记录。

| 阶段 | 范围 | 后端 | 买家端 | 卖家端 | E2E |
| --- | --- | :---: | :---: | :---: | :---: |
| **阶段五 · 智能体接入（v2.0.0–v2.0.2）** | 商品发现 feed、智能体购物车 Cart、结算会话 Checkout（`/api/agent/**`，ACP 兼容）+《补充澄清》Web 配套 | ✅ 已实现并自测（v2.0.0–v2.0.2，462 条测试；真实链路 feed→Cart→Checkout→订单→Web 手机号账号登录支付→补地址→卖家发货通过） | ✅ 已跟进：订单详情未发货可从地址簿弹窗补/改收货地址 | ✅ 无需改动（智能体订单作普通客户订单展示） | ➖ 不覆盖智能体接口（仍 16 spec / 155 条） |
| **v1.8.0 商品 SKU 化**（阶段五依赖） | 商品拆 SPU + SKU 两级，库存/购物车/收藏/订单项改指 SKU，发布/查询/检索重写 | ✅ 已发布（V8 迁移、398 条测试、契约包与新快照） | ✅ 已发布（规格选择器、SKU 购物车与结算） | ✅ 已发布（规格矩阵发布、按变体改库存） | ✅ 已更新（16 spec / 155 条，v1.8.0 口径） |
| **阶段五（Agent+ 智能体升级）· 前置任务** | 鉴权改造、入口默认拒绝、前端契约共享、协议外壳、交易底座、入口收口 | ✅ 已完成（v1.7.5 收口，公网自检通过；后端 393 条、E2E 142 条） | ✅ 契约包与校验下沉完成 | ✅ 契约包与校验下沉完成 | ✅ 142 条（v1.7.0 全量回归通过；v1.7.2 未改断言） |
| **阶段四（挑战需求 C）** | 支付升级、配送升级、售后服务升级 | ✅ 已交付 | ✅ 已交付 | ✅ 已交付 | ✅ 142 条（阶段四收口） |

> 阶段一、阶段二、阶段三已归档，只作追溯，文档见 [`simple-shop-doc/`](simple-shop-doc/README.md)。

**阶段五前置改造（v1.7.0–v1.7.5）**：会话落库、入口默认拒绝与接入密钥、前端契约共享、协议外壳（错误对象 / `API-Version` / `X-Request-Id`）、交易底座（V7 迁移、两条库存路径、幂等）、`/.well-known/acp.json` 发现文档；收口时后端 393 条、E2E 142 条通过。细节见[阶段五文档](simple-shop-doc/阶段五/目录.md)。

**v1.8.0 商品 SKU 化已发布**：V8 迁移把商品拆成款（SPU）与变体（SKU）两级，每个旧商品复制成一个单变体并继承 id，库存、购物车、收藏、订单项、agent 两表改指 SKU；发布支持一款多变体，列表给价格区间与库存合计，详情返回全部变体，检索落到归一化 `search_text`；两端 SPA 已加规格选择器与规格矩阵发布，E2E 更新为 16 spec / 155 条。`packages/api-contract` 与[阶段五 openapi.json](simple-shop-doc/阶段五/openapi.json) 同批更新。实现口径与交接见[商品 SKU 化方案](simple-shop-doc/阶段五/阶段五-前置任务-商品SKU化方案.md)。

**阶段五智能体接入（v2.0.0–v2.0.2）已实现并自测**：`GET /api/agent/feed`（商品发现，一行一个 SKU）、`/api/agent/carts`（独立购物车，24h 绝对过期）、`/api/agent/checkout_sessions`（结算会话五端点：开单/改单/查单/确认下单/取消）全部落在 `/api/agent/**` 下，契约不进 `openapi.json` 与 `api-contract`；`complete` 是智能体「下单即扣」的第二条库存扣减路径，生成 `source=AGENT`、`PENDING_PAYMENT` 的普通七态订单。按 2026-12-15《补充澄清》及 12-17 Web 配套：`complete` 以手机号定位/隐式注册真实买家账号（只认 phone 列、撞用户名给新账号加后缀、开发期统一初始密码 `12345678` 供 Web 登录；验证码登录本轮不做），收货快照取 `shipping_address`→账号默认地址→占位「待补充收货地址」（占位可支付但卖家发货回 80004）；买家可在 Web 订单详情未发货时通过 `PUT /api/buyer/orders/{id}/address` 弹窗补/改地址（只换快照，不改状态/金额），补后卖家可发货。后端 462 条测试全绿；真实链路（独立库 + 独立后端 + 真实买家端浏览器）跑通「智能体下单（无地址）→ 手机号+统一密码登录 Web → 支付/确认/备货 → 占位拦截发货 → 补地址 → 卖家发货 → 详情入口隐藏」。口径、测试与 D-10～D-35 决策见[v2.0.X ACP 接口实现说明](simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md)；商家智能体（`POST /api/agent/chat`，v2.1.0）尚未开始。

**2026-12-10 口径定稿**：教师答疑已把购物车、结算会话、订单状态、库存时点、版本头结清——**商城与智能体在购物车、结算上就是割裂的两套**，订单只有一套七态且 agent 订单不跳态。权威表述见[阶段五 · 状态模型](simple-shop-doc/阶段五/阶段五-状态模型-商城与智能体边界.md)，问答原文见[需求澄清记录](simple-shop-doc/阶段五/需求澄清记录.md)。商品 **SKU 化按商城侧大重构单独立项（v1.8.0，两级表 + 重写发布逻辑）**，v2.0.0 的 feed 依赖它先落地。

阶段五的范围、版本节奏与实现口径见[阶段五文档目录](simple-shop-doc/阶段五/目录.md)与[v2.0.X ACP 接口实现说明](simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md)；鉴权与会话的现行行为见[鉴权改造设计](simple-shop-doc/阶段五/阶段五-前置任务-鉴权改造设计.md)。

**当前线上基线是 `v1.8.0`**：商品按款（SPU）与变体（SKU）两级、按规格加购与下单，V8 迁移随镜像上线，部署后实测功能正常；上一版 `v1.7.5` 与阶段四交付版本 `v1.6.1-alipay`（支付宝沙箱真实支付与退款，其余三渠道 Mock）仍可回滚。接口契约见[阶段五 openapi.json](simple-shop-doc/阶段五/openapi.json)（v1.8.0 快照）、[`@simple-shop/api-contract`](packages/api-contract/src/index.ts) 与[商品 SKU 化方案](simple-shop-doc/阶段五/阶段五-前置任务-商品SKU化方案.md)；阶段四的 [openapi.json](simple-shop-doc/阶段四/openapi.json) 与[契约交接](simple-shop-doc/阶段四/契约交接.md) 已冻结，只作追溯；**部署与运维照[阶段四 安装与部署手册](simple-shop-doc/阶段四/阶段四-安装与部署手册.md)**。

阶段四已实现：V4 迁移、订单七态、支付（Mock 四渠道）、收货地址簿、物流（承运商 + 多行单号）、售后（按订单项申请与处理）、取消与超时退款。

## 项目定位

- **商品**：卖家发布，一款（SPU）下挂 1–20 个变体（SKU），价格、规格与库存都在变体上；款只有「在售」「已下架」两种状态，已下架分手动下架、库存耗尽、已售三类来源。
- **交易**：订单取代购买意向，一笔订单含多件商品，按「待支付 → 已支付 → 已确认 → 备货完成 → 已发货 → 交易完成」整单流转。
- **支付**：下单即待支付，24 小时未付自动取消；四个渠道（银行卡、信用卡、支付宝、微信）本期统一走 Mock；已支付订单取消即全额原路退款。
- **取消**：买家在发货前可取消，卖家在完成前可取消；取消不影响库存，已支付的取消会退款。
- **库存**：按下单的 SKU 只校验、不预占，买家确认收货（成交）时才扣减；某变体扣到 0 只是该变体不可售，全部变体为 0 才整款下架；已下架商品成交不扣库存。**智能体订单是另一条路径**：`complete` 时即扣减、取消回补，且下架商品不可成交（见[状态模型](simple-shop-doc/阶段五/阶段五-状态模型-商城与智能体边界.md) §4）。
- **配送**：买家维护收货地址簿（上限 10、可设默认），下单写地址快照；卖家发货填承运商与物流单号，发货后仍可修改。
- **售后**：交易完成的订单可按订单项申请售后，卖家线下协商后登记结果（退货并退款 / 仅退款 / 换货），退款按整行金额自动写入；同一订单项只能退款一次。
- **订单状态**：七态（待支付 → 已支付 → 已确认 → 备货完成 → 已发货 → 交易完成 / 已取消），交易完成由**买家确认收货**推进，卖家没有「完成订单」入口。

## 仓库结构

| 目录 | 职责 | 说明 |
| --- | --- | --- |
| `simple-shop-backend/` | Spring Boot 后端，REST + 媒体文件 | 见 [README](simple-shop-backend/README.md) |
| `simple-shop-buyer-frontend/` | 买家端 SPA | 见 [README](simple-shop-buyer-frontend/README.md) |
| `simple-shop-seller-frontend/` | 卖家端 SPA | 见 [README](simple-shop-seller-frontend/README.md) |
| `simple-shop-test-e2e/` | Playwright 端到端测试 | 见 [README](simple-shop-test-e2e/README.md) |
| `packages/api-contract/` | 三端共享的后端契约包：路径、业务码、DTO schema 与校验原语 | 见 [目录说明](packages/api-contract/目录.md) |
| `simple-shop-doc/` | 分阶段项目文档 | 见 [文档目录](simple-shop-doc/README.md) |
| `deploy/` | 本地构建的三容器 Compose 部署 | 见 [部署说明](deploy/README.md) |
| `deploy-cloud/` | 使用云端镜像的三容器 Compose 部署 | 同上 |

跨模块的硬约束（契约同步、错误码、迁移、时间、单副本等）写在 [AGENTS.md](AGENTS.md)。

## 文档

- 当前口径：[阶段五文档](simple-shop-doc/阶段五/目录.md) —— 教师发布的升级需求、接入协议（ACP 兼容）、前置任务检查与改造建议、鉴权改造设计、[商品 SKU 化方案与前端交接](simple-shop-doc/阶段五/阶段五-前置任务-商品SKU化方案.md)。
- 已交付基线：[阶段四文档](simple-shop-doc/阶段四/目录.md) —— 契约交接与 `openapi.json` 冻结，只作追溯与现网依据。
- 阶段一至阶段三文档已失去时效性，仅作追溯；入口见 [文档目录](simple-shop-doc/README.md)。

## 运行与部署

前端依赖与构建由仓库根的 pnpm workspace 统一管理（`pnpm install` 装三端，`pnpm run build` 构建两端；命令表见 [AGENTS.md](AGENTS.md) §3），后端仍用 Maven。容器部署（本地构建与云端镜像两套编排）见 [deploy/README.md](deploy/README.md)。

持续集成见 [`.github/workflows/ci.yml`](.github/workflows/ci.yml)：PR、`main` 推送与 `v*` tag 会并行跑后端 `mvn -Plocal-mysql clean verify`（MySQL 8 service）和 Web 的 `typecheck`、契约测试、前端单测与构建；E2E 需要重建库并起三端，仍手动执行，不进 CI。

> 数据库：**v1.6.1 → v1.8.0 不需要重建库**。V6 只新增 `simpleshop_session` 与 `simpleshop_agent_api_key` 两张表；V7 只新增表与可空列；V8 原地把 `goods` 改名 `goods_spu`、复制出 `goods_sku` 并改指引用，历史订单快照不改写。Flyway 启动时自动追加。需要「订单表必须为空」的重建流程只属于阶段四升 V4 那一次，详见后端 README「数据库」一节。
