# AGENTS.md

> 面向接手 simple-shop 的 AI 协作者：先读本文件确认硬约束与去处，再按任务读对应目录的 README 与当期文档。
> 本文件只写跨模块约定与「去哪里找」；业务规则在当期文档与各端 README，工程细节在各目录 README，阶段进度在根 README。
> 修改日期：2026-12-20

## 1. 项目与入口

- 课程项目，单卖家在线购物系统：买家浏览在售商品、加购物车或收藏、结算下单、支付、确认收货、申请售后；卖家维护商品与类别、履约发货、处理售后。不承载真实支付与物流。
- 后端只提供 REST 与 `/media`；买家端与卖家端是两个互不依赖的 SPA，共用一套接口。
- **阶段状态与完成进度登记在根 `README.md` 与各端 README，本文件不记录。**
- 当前口径以当期文档目录为准（现为 `simple-shop-doc/阶段五/`：需求、接入协议、状态模型与需求澄清、鉴权与前端契约共享设计、v1.8.0 商品 SKU 化方案、v2.0.X ACP 接口实现说明、v2.1.X 商家智能体实现说明；阶段四是已交付基线，其 `openapi.json` 冻结）；更早阶段的文档已失去时效性，只作追溯。

| 目录 | 职责 | 先读 |
| --- | --- | --- |
| `simple-shop-backend/` | Spring Boot，REST + 媒体 | `README.md`：构建与配置、业务口径、数据库、代码约定；存量接口清单见 `simple-shop-doc/阶段五/openapi.json`（v1.8.0 SKU 快照），SKU 口径见《商品 SKU 化方案》，智能体接口见《ACP 接口实现说明》（不在快照里） |
| `simple-shop-agent/` | v2.1.0–2.1.3 商家智能体 Node/NestJS 微服务（规格细节 + 定制 + 售后；Pi SDK + DeepSeek，仅内网） | `README.md`：环境变量、本地跑法、只读工具与内存/安全边界；决策见《v2.1.X 商家智能体实现说明》 |
| `simple-shop-buyer-frontend/` | 买家 SPA（挂 `/`） | `README.md`：功能域、本地存储、订单与售后口径、样式约定；路由与接口见 `src/` |
| `simple-shop-seller-frontend/` | 卖家 SPA（挂 `/seller/`） | `README.md`：订单/售后/物流口径、发布流程、样式约定；路由与接口见 `src/` |
| `simple-shop-test-e2e/` | Playwright 端到端 | `README.md`：环境、跑法、用例清单与现状 |
| `packages/api-contract/` | 三端共享契约（路径/码表/schema） | `目录.md`；只放契约与纯函数，不放 Vue/Pinia/axios 实例 |
| `simple-shop-doc/` | 分阶段文档 | `阶段五/目录.md` |
| `deploy/`、`deploy-cloud/` | 四容器 Compose（mysql/backend/frontend/agent；本地构建 / 云端镜像） | `deploy/README.md` |

## 2. 跨模块硬约束

下面几条改任何一端都要同时满足，其余细节见各 README。

- **契约变更三同步**：改接口或 DTO 时同批更新后端实现、`packages/api-contract`（DTO/路径/码表）与当期 `openapi.json`，以及受影响的接口测试。前端契约以 `api-contract` 为唯一来源，两端 `api/types.ts` 只是垫片，不再另存 DTO；《契约交接》只在阶段需要时另写。只改一端视为没做完。**智能体命名空间（`/api/agent/**`）例外**：控制器标 `@Hidden`、不进 `openapi.json`、不进 `api-contract`，契约以接入协议与《ACP 接口实现说明》为准——这是 v1.7.3 起的显式决定，不是漏同步。
- **业务码只增不改**：按域分段（1xxxx 账号、2xxxx 类别商品、5xxxx 通用、6xxxx 订单、7xxxx 购物车收藏、8xxxx 地址/售后/物流/支付），停用码位不复用（`3xxxx`、`4xxxx`、`10008`、`20020`）。
- **响应外壳**：`{code, message, data}`，`code=0` 成功；业务拒绝多为 HTTP 200 + 业务码，只有 401/400/404/500 用 HTTP 状态；参数校验错误带 `errors[]`。`message` 只给日志与排查，界面按码映射中文。
- **分页两套**：存量接口 `page` 从 1 起、`page_size` 默认 10、上限 100，响应 `{items, page, page_size, total}`；智能体接口按协议用 `page`/`size`，默认 50、上限 100，响应 `{page, size, total, products}`，`total` 是变体行数。两套互不复用。
- **状态与按钮**：唯一依据是当期文档的状态矩阵（阶段五见《状态模型》）与后端实现，不要从状态名自行推断，也不要沿用旧阶段的流程表。
- **前端不推断业务状态**：能否购买/加购看后端 `purchasable`，购物车行是否可选看 `selectable`；字段名保持 snake_case，不擅自转驼峰。
- **购物车两套，不合并**：商城购物车保持无状态（数量与勾选只在 localStorage，服务端只存行）；智能体购物车是独立表，24h 绝对过期、定时清理。不得给商城购物车加 `quantity`/id/状态列，也不实现「Web 车映射给 agent」的混合流程。口径见《阶段五 · 状态模型》。
- **状态机不共用**：订单七态只有一套，智能体 `complete` 只把**会话**置 completed、订单仍落「待支付」，不得跳态或新增状态；结算会话三态不复用 `OrderStatus`。
- **库存两条扣减路径**：商城「成交才扣」、智能体「`complete` 即扣」，各自成包，由 `PackageDependencyTest` 拦跨包合并；改这条要同时改门禁与状态模型，属显式决策。
- **商品以 SKU 为可下单单位**（v1.8.0 起）：`goods_spu` + `goods_sku` 两级，变体必须拆独立 SKU，不得塞进 `attributes`。
- **智能体路径统一收在 `/api/agent/**`**：feed、carts、checkout_sessions、chat 都在这一个前缀下（协议允许自定义路径，靠发现文档与平台登记页声明）；只有 `/.well-known/` 是协议钉死的根路径，需要 nginx 显式转后端。发现文档公开，其余要求 `AGENT` 密钥 + `API-Version`。
- **v2.1.0 商家智能体入口与数据面分开**：公网入口仍是 Spring 的 `POST /api/agent/chat`（复用 AGENT 鉴权、API-Version 与错误对象；**chat 不属于交易类 POST，不校验也不缓存 Idempotency-Key，平台测试连接不带该头**）；Node 服务只在 Compose 内网，Spring 调 Node 的 `/internal/chat`；Node 的只读工具走 `/api/internal/agent-tools/**`，只认与 `AGENT_API_KEY` 独立的 `X-Agent-Internal-Token`，nginx 对外拒绝 `/api/internal/`。v2.1.0 做「规格细节」，v2.1.1 增「售后」（订单/售后只按订单号查且只查 `source = AGENT` 的订单，字段白名单在 Java 侧，政策在 Node 本地 `store-policy.ts`），v2.1.3 把商品款 `customization_description`/`aftersale_policy` 接入工具与 prompt（商品专属售后政策优先；定制只谈口径并引导回 Web，feed 描述带需回 Web 端下单提示，不得通过 ACP/Cart/Checkout 下定制单）；必须真实调用国产大模型，不做向量 RAG，不提供写工具、不直连 MySQL；不持久化聊天会话，未来若需要优先复用 MySQL（由 Spring 拥有并代查或独立库）。
- **两端互不依赖**：买家端与卖家端不互相 import；共享契约只经 `@simple-shop/api-contract`，该包只放 DTO、路径、码表与纯函数，不放 Vue/Pinia/axios 实例。
- **时间**：库内、接口、日志统一 UTC；实体时间字段保留 `@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)`，连接串的 `connectionTimeZone=UTC` 不能删。
- **迁移只增不改**：已发布的 Flyway 脚本不可修改（改注释也会 checksum 失配）；`ddl-auto=validate` 不要改成 `update`/`create`，应用能启动本身就是实体与表结构一致的断言。
- **单副本**：限流与单号还在进程内，backend 不能多副本；会话已落库（阶段五 v1.7.0），不再因重启失会话，但仍受限流与单号约束。

## 3. 常用命令

| 目标 | 命令 | 说明 |
| --- | --- | --- |
| 全部 Node 依赖（一次） | 在仓库根执行 `pnpm install` | Web、E2E、v2.1.0 `simple-shop-agent/` 与 `packages/*` 共用一份 `pnpm-lock.yaml`；增删依赖后重跑 |
| 后端 | `cd simple-shop-backend && mvn spring-boot:run` | 默认连本机 `simple_shop` |
| 买家端 | 仓库根 `pnpm --filter simple-shop-buyer-frontend dev` | `localhost:5174` |
| 卖家端 | 仓库根 `pnpm --filter simple-shop-seller-frontend dev` | `localhost:5173` |
| 商家智能体 | 仓库根 `pnpm --filter simple-shop-agent typecheck` / `test` / `build` | Node 24；本地启动与必填环境变量见 `simple-shop-agent/README.md`（真实 key 不进仓库） |
| E2E | 仓库根 `pnpm --filter simple-shop-test-e2e test` | 需先起三个服务并连独立 E2E 库 |
| 本地部署 | `cd deploy && docker compose build --pull && docker compose up -d` | 云端镜像见 `deploy-cloud/` |

构建、测试、环境变量的完整命令在各目录 README，不在这里重复。

## 4. 测试与验收

- **后端**：提交前跑一次后端测试，`mvn clean verify`（有 Docker）或 `mvn -Plocal-mysql clean verify`（无 Docker）**任选一条**，并在交付说明里写清用了哪条。不必为「保险」两条都跑。完整测试日志记录见`target/surefire-reports`，终端结果建议只确认最后几十行防止污染上下文。
- **后端测试命名**：`@Test` 方法名只写被测动作或条件（短 camelCase，不超过 32 个字符，最多 3–4 个英文词），不要把完整场景、输入与预期写成句子；场景与预期写在 `@DisplayName`（每个 `@Test` 必填），必要背景写注释。测试套件按被测域聚合，不为单条规则或单次修复另起小套件；同一断言已在接口层覆盖时，数据层不再重复。
- **CI**：`.github/workflows/ci.yml` 在 PR、`main` 推送与 `v*` tag 上跑后端 verify 与 Web/agent 的 typecheck / 契约测试 / 单测 / 构建；E2E 要重建库并起三端，保持手动，不进 CI。合并前以 CI 结果为准，不要只看本地。
- **不断言日志**：不用 appender 抓日志，也不断言条数或文案。日志是排查手段，不是契约；要验证副作用就断言业务状态、返回码与库内数据。
- **前端测试（单元 / E2E）一律不直连数据库**：造数走接口、断言看接口返回与页面。`simple-shop-test-e2e/scripts/db.js` 只用于重建 E2E 库与手工联调夹具，不被任何测试脚本引用。
- **前端**：仓库根跑 `pnpm run build`（两端）；涉及逻辑再跑 `pnpm run test:unit`。**包管理器统一 pnpm**（版本见根 `package.json` 的 `packageManager`），不要再用 `npm ci`，也不要提交 `package-lock.json`。
- **契约包**：改 `packages/api-contract` 的端点、码表或 schema 后跑 `pnpm run test:contract`；它不依赖后端。
- **商家智能体**：`pnpm --filter simple-shop-agent typecheck && pnpm --filter simple-shop-agent test && pnpm --filter simple-shop-agent build`。单测不调用真实模型/不持有 API key；真实 DeepSeek 只在部署联调时用当前环境密钥验证。内存以目标部署机实测为准（v2.1.0 已记录 108.1MiB 与工具调用通过），Windows Docker 的数字只当悲观估计；增加并发或能力后应复测，不能把一次实测外推成长期保证。
- **E2E**：`workers: 1` 串行、默认系统 Edge；跑测试前用 `pnpm --filter simple-shop-test-e2e typecheck` 过类型（Playwright 只转译不查类型）；准备步骤、批次与用例清单见 `simple-shop-test-e2e/README.md`。
- 历史用例在 `archive/`，**不要移回 `tests/`**（会被 Playwright 误跑）；归档里的选择器与接口都已失效，只作追溯。
- 不要声称「测试通过」而没有实际执行；环境不具备时，说明哪些没跑、原因是什么。

## 5. 协作规则

- 除根 `README.md` 与一级目录下的 `README.md` 外，不新建 `README.md`；目录说明用 `目录.md`。
- 关键业务规则写注释说明「为什么」，简洁即可；注释里不引用文档，不写成长篇说明。
- 多人协作：不假设他人的 OS / 路径 / JDK / Node / Docker 版本一致；环境问题先与人类确认，不擅自改全局配置。
- 改动前看 `git status`：工作区可能已有他人未提交的改动，不要回滚、覆盖或重排，也不要改写历史。
- 不提交 `.env`、密钥、`target/`、`node_modules/`、`dist/` 等生成物。
- 破坏性操作（`docker compose down -v`、删库、批量删改文件、重写提交）先确认目标与影响。
- 不直接向 `main` 推送；分支与提交信息无强制约定。
- 文档时效：只以当前阶段文档为准，旧文档标注「已失去时效性」，不逐段加注。
- **维护本文件**：只增删跨模块硬约束与入口。业务规则写进对应目录 README 或当期文档，阶段进度写进 README，都不写在这里。
