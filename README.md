# simple-shop 在线购物系统

> 单卖家在线购物系统：买家注册登录后浏览在售商品，加入购物车或收藏，结算下单并支付，确认收货后可申请售后；卖家在后台维护商品与类别、确认备货发货、处理售后。系统不承载真实支付渠道与物流轨迹。

## 当前版本

**v2.1.3 商家智能体「定制 + 售后」收尾与 chat 协议修正：** 商品规格工具（详情与候选行）补 `customization_description` / `aftersale_policy`，内网搜索也匹配两项卖家说明；系统提示词按卖家原文回答并可引导回 Web，保修/退换先看商品专属政策、冲突时优先于店铺通用规则，**不能通过 ACP/Cart/Checkout 下定制单**；feed 的 `description` 有定制说明时追加原文与「如需定制，需回 Web 端下单」提示（原文已含 Web 不重复）。**`POST /api/agent/chat` 不再要求也不使用 `Idempotency-Key`**（平台测试连接不带该头；Cart/Checkout 仍严格幂等），`context.history` 缺失按空处理已由测试锁定；订单明细补 feed `product_id`，售后单补 `item_index`/`product_id`/`goods_name`/`sku_spec` 对应订单项。不加表/迁移、不新增工具、不改 `openapi.json` / `api-contract`。后端 **489 条**（78 类）、agent **20 条**全绿；本机真实 DeepSeek + 真实 HTTP 按教师报文 200（约 2.9s）。目标部署机内存与教师平台实网复测待做。
**v2.1.2 商品「定制描述 / 售后政策」与发布后编辑（Web 商城）：** 商品款（SPU）新增两个卖家自配文本字段 `customization_description`（定制描述）与 `aftersale_policy`（售后政策），各 ≤500 字、可空；发布时可填，发布后可用 `PUT /api/seller/goods/{id}` 编辑名称、类别、描述、属性与这两项说明（SKU、价格、库存仍不可改）；卖家端发布页 SKU 输入改为弹窗表单、商品详情加「编辑商品」弹窗；买家端与公开商品详情展示这两项说明（有填才显示）。新增 **V12 迁移**（只加两列，表仍 25 张）、业务码 20031；`openapi.json` 升至 **v2.1.2（55 路径 / 95 schema）**、`api-contract` 码表 **66 个**。后端 **484 条**（78 类）全绿、agent **17 条**（未改）、契约 **15 条**、买家 176 / 卖家 213 单测通过、E2E **158 条**全过；**agent 与 chat 接口在 v2.1.2 未改**（v2.1.3 已接入）。

**v2.1.1 商家智能体「售后」：** 在 v2.1.0「规格细节」之上新增三个只读工具（`get_order_info`、`get_aftersale_info`、`get_store_policy`）与两个内网只读接口（`/api/internal/agent-tools/orders/{orderNo}` 与 `.../aftersale`）：只按顾客给出的订单号查、只查 `source = AGENT` 的订单（Web 订单与不存在同样 404）、字段白名单不含收货人信息与买家标识；政策来自 `simple-shop-agent/src/store-policy.ts`（售后/物流/发票/订单四主题）。不加表、不加迁移、不动 `openapi.json` / `api-contract`、无写工具。后端 **479 条**（78 类）、agent **17 条**测试通过；真模型问答与部署机内存需复测、教师平台接入对售后的实际转接待确认。

**v2.1.0 商家智能体「规格细节」已合入 `main`（PR #52，tag `v2.1.0`）：** 在 v2.0.3（阶段五第一部分最终验收版）的 feed / Cart / Checkout 与 Web 配套之上，新增 Spring 网关 `POST /api/agent/chat`、Node/NestJS + Pi SDK + DeepSeek 服务与实时只读规格工具；不做向量 RAG。后端全量验证（77 个测试类 / 476 项）与 agent 单测（12 项）通过，本地真实 DeepSeek 链路已跑通；**目标部署机实测内存 108.1MiB，智能体能正常调用工具**；教师平台侧接入留到后续进行。**不能把 Windows Docker 的内存数字当作部署机结论**。

**v2.0.3 是阶段五第一部分最终验收版**：在 v1.8.0（商品 SPU + SKU 两级）之上完成智能体接入（feed / Cart / Checkout）与《补充澄清》Web 配套，并补齐手机号唯一、验证码登录/改密。后端 **467 条**测试、Web 单测（买家 176 / 卖家 206）、契约 **14 条**、E2E **16 spec / 158 条**均通过。

- 商家智能体（`POST /api/agent/chat`）：v2.1.0 落地「规格细节」（只读规格/价格/库存工具），部署机实测内存 **108.1MiB**、工具调用正常、平台接入测试通过；v2.1.1 新增「售后」（订单/物流/售后记录/退款只读查询 + 四主题店铺政策，只认订单号且仅 `source = AGENT` 订单）与对应内网只读接口；v2.1.3 已补上定制与商品专属售后政策接入，并修正 chat 幂等误校验（见 §13）；技术方案与验收记录见[v2.1.X 实现说明](simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md)。上一验收版为 `v2.0.3`（更早可回滚 `v1.8.0` / `v1.7.5`）。
- v2.0.3 主要变化：手机号唯一（V10）、随机初始密码、手机验证码登录（未注册自动建号）、手机验证码设置/重置密码、原密码改密（改密后全部会话失效）；验证码随机 6 位、默认 10 分钟有效，只打印到后端终端日志供人工发送（`PHONE_CODE_FIXED_CODE` 仅供自动化测试）。
- **V10 迁移注意**：旧库存在重复手机号时会因唯一键冲突失败，需先清理/合并或重建库；重建后共 25 张表。其余升级口径见后端 README「数据库」。

## 阶段进度

> 阶段状态与完成进度只登记在这里和各端 README，`AGENTS.md` 不再记录。

| 阶段 | 范围 | 状态 |
| --- | --- | --- |
| 阶段五第二部分（v2.1.3） | 商家智能体定制/商品售后政策接入、feed 定制标注、chat 幂等例外、售后单-订单项关联 | ✅ 已实现并本地自测（2026-12-20）：后端 489 条 / agent 20 条全绿；真实 DeepSeek HTTP 200（约 2.9s）；目标部署机内存与平台实网待复测（[实现说明](simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md) §13） |
| 阶段五第二部分（v2.1.2） | Web 商城「定制描述」「售后政策」两字段（SPU）+ 发布后编辑（`PUT` 商品）+ 发布页 SKU 改弹窗 + 两端详情展示 | ✅ 已实现并本地自测（2026-12-19）：后端 484 条 / agent 17 条 / 契约 15 条 / 买家 176 / 卖家 213 单测通过，真实 HTTP 冒烟、真浏览器手工验收与 E2E 158 条全量重跑均通过（[实现说明](simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md) §12） |
| 阶段五第二部分（v2.1.1） | 商家智能体售后答疑：订单/物流/售后记录/退款只读查询（只按订单号、仅 `source=AGENT`）+ 店铺成文政策 | 🚧 已实现并本地自测（2026-12-18）：后端 479 条、agent 17 条；真模型与部署机复测待跟进（[实现说明](simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md) §11） |
| 阶段五第二部分（v2.1.0） | 商家智能体 `POST /api/agent/chat`，先做「规格细节」；Node/NestJS + Pi SDK + DeepSeek，实时只读工具，不做 RAG | ✅ PR #52 已合入 `main`（tag `v2.1.0`）：部署机内存 108.1MiB、工具调用通过、平台接入测试通过（[实现说明](simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md)） |
| 阶段五第一部分（v2.0.0–v2.0.3） | 商品 feed、智能体 Cart、Checkout（`/api/agent/**`，ACP 兼容）+《补充澄清》Web 配套（手机号唯一、验证码登录/改密） | ✅ v2.0.3 最终验收版：后端 467 条、E2E 16 spec / 158 条 |
| 阶段五前置 + v1.8.0（v1.7.0–v1.8.0） | 会话落库、默认拒绝与接入密钥、契约共享、协议外壳、交易底座；商品 SPU + SKU 两级（V8） | ✅ v1.7.5 收口（后端 393 / E2E 142）；v1.8.0 发布（后端 398 / E2E 155） |
| 阶段四（v1.6.1-alipay） | 支付、配送、售后升级 | ✅ 已交付 |

> 阶段一至阶段三已归档，只作追溯：见[文档目录](simple-shop-doc/README.md)。

### 阶段五记录（精简）

- **v1.7.0–v1.7.5 前置**：会话落库、入口默认拒绝 + 接入密钥、`api-contract` 契约共享、协议外壳（错误对象 / `API-Version` / `X-Request-Id`）、交易底座与幂等、`/.well-known/acp.json` 发现文档。
- **v1.8.0 商品 SKU 化**：`goods_spu` + `goods_sku` 两级，V8 原地迁移；加购/收藏/下单按 SKU，列表给价格区间与库存合计，检索落到 `search_text`。
- **v2.0.0–v2.0.2 智能体接口**：feed（一行一个 SKU）、Cart（独立车，24h 绝对过期）、Checkout（五端点、三态）；`/api/agent/**` 契约不进 `openapi.json` 与 `api-contract`；`complete` 生成 `source=AGENT`、`PENDING_PAYMENT` 的普通七态订单并走「下单即扣」独立库存路径。按《补充澄清》：按手机号定位/隐式建号，地址依次取 `shipping_address` → 账号默认地址 →「待补充收货地址」，Web 可在未发货订单详情补/改地址（只换快照）。
- **v2.0.3 收尾**：见上方「当前版本」；新增接口/错误码已同步 `packages/api-contract` 与 `阶段五/openapi.json`（55 路径 / 94 schema）；决策 D-10～D-40。
- **关键口径**：商城与智能体购物车/结算是两套；订单七态只有一套，会话 `completed` ≠ 订单已支付；两条库存扣减路径独立。详见[状态模型](simple-shop-doc/阶段五/阶段五-状态模型-商城与智能体边界.md)与[ACP 接口实现说明](simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md)。

## 项目定位

- **商品**：卖家发布，一款（SPU）下挂 1–20 个变体（SKU），价格、规格与库存都在变体上；款只有「在售」「已下架」两种状态。
- **交易与支付**：订单七态（待支付 → 已支付 → 已确认 → 备货完成 → 已发货 → 交易完成 / 已取消），成交由买家确认收货推进；24 小时未付自动取消；四渠道本期统一 Mock，已支付取消全额退款。
- **库存**：商城下单只校验、不预占，成交才扣；智能体 `complete` 即扣、取消回补；已下架商品商城成交不扣库存，智能体不可成交（见[状态模型](simple-shop-doc/阶段五/阶段五-状态模型-商城与智能体边界.md) §4）。
- **地址与售后**：地址簿上限 10、可设默认，下单写快照、未发货可补/改；交易完成的订单可按订单项申请售后，同一订单项只能退款一次；卖家可发货、改物流、线下协商处理售后。

## 仓库结构

| 目录 | 职责 | 说明 |
| --- | --- | --- |
| `simple-shop-backend/` | Spring Boot 后端，REST + 媒体文件 | 见 [README](simple-shop-backend/README.md) |
| `simple-shop-agent/` | v2.1.3 商家智能体 Node/NestJS 微服务（规格细节 + 定制 + 售后；Pi SDK + DeepSeek，仅内网） | 见 [README](simple-shop-agent/README.md) |
| `simple-shop-buyer-frontend/` | 买家端 SPA | 见 [README](simple-shop-buyer-frontend/README.md) |
| `simple-shop-seller-frontend/` | 卖家端 SPA | 见 [README](simple-shop-seller-frontend/README.md) |
| `simple-shop-test-e2e/` | Playwright 端到端测试 | 见 [README](simple-shop-test-e2e/README.md) |
| `packages/api-contract/` | 三端共享契约：路径、业务码、DTO schema 与校验原语 | 见 [目录说明](packages/api-contract/目录.md) |
| `simple-shop-doc/` | 分阶段项目文档 | 见 [文档目录](simple-shop-doc/README.md) |
| `deploy/`、`deploy-cloud/` | 本地构建 / 云端镜像两套 Compose 部署 | 见 [部署说明](deploy/README.md) |

跨模块硬约束（契约同步、错误码、迁移、时间、单副本等）写在 [AGENTS.md](AGENTS.md)。

## 文档

- 当前口径：[阶段五文档目录](simple-shop-doc/阶段五/目录.md)（需求、接入协议、状态模型、SKU 方案、[v2.0.X 实现说明](simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md)、[v2.1.X 商家智能体实现说明](simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md)）；接口快照 [openapi.json](simple-shop-doc/阶段五/openapi.json)（v2.1.2，55 路径 / 95 schema）。
- 实现与交接：[v2.0.3 变更与 D-36～D-40](simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md) §12；[商品 SKU 化方案](simple-shop-doc/阶段五/阶段五-前置任务-商品SKU化方案.md)。
- 历史：[阶段四文档目录](simple-shop-doc/阶段四/目录.md)已冻结、只作追溯；阶段一至三归档见[文档目录](simple-shop-doc/README.md)。

## 运行与部署

- **后端本地开发**：`cd simple-shop-backend` → `Copy-Item dev.env.example dev.env` → `.\dev-run.ps1`（或 `dev-run.cmd`）。脚本读取 `dev.env` 并执行 `mvn -DskipTests spring-boot:run`；环境变量优先级与可用变量见后端 README，模板默认本地 `simple_shop` 库、Mock 支付、关闭限流。
- **前端**：仓库根 `pnpm install`；`pnpm --filter simple-shop-buyer-frontend dev`、`pnpm --filter simple-shop-seller-frontend dev`；构建与单测 `pnpm run build` / `pnpm run test:unit`。
- **商家智能体**：仓库根 `pnpm install` 后 `pnpm --filter simple-shop-agent typecheck` / `test` / `build`；本地启动、必填的 `DEEPSEEK_API_KEY` / `AGENT_INTERNAL_TOKEN` 与内存闸门见[agent README](simple-shop-agent/README.md)。
- **部署**：[deploy/README.md](deploy/README.md)（本地构建与云端镜像编排、环境变量、V10 升级注意）；CI 见 [`.github/workflows/ci.yml`](.github/workflows/ci.yml)。E2E 需重建独立 `simple_shop_e2e` 并启动三端，不进 CI。
