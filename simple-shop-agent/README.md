# simple-shop 商家智能体（v2.1.3）

商家智能体「规格细节 + 定制 + 售后」的独立 Node 微服务：**NestJS + Pi SDK + DeepSeek**。只做内网服务，不面向浏览器，也不直接连 MySQL。v2.1.3 起工具会读取商品款的 `customization_description` / `aftersale_policy`：定制回答按卖家口径引导回 Web，商品专属售后政策优先于店铺通用政策；chat 不要求也不使用 `Idempotency-Key`。

> 设计、可行性判断与验收边界见[《阶段五-v2.1.X-商家智能体实现说明》](../simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md)。公共入口仍是 Spring 的 `POST /api/agent/chat`；本服务只监听内网 `POST /internal/chat` 与 `GET /internal/health`。

## 结构

| 文件 | 职责 |
| --- | --- |
| `src/main.ts`、`src/app.module.ts` | Nest 启动与依赖组装；Node 24、`NODE_OPTIONS=--max-old-space-size=192` |
| `src/chat-request.ts` | zod 校验内部协议体（`context`/`history` 缺失按空处理）；生成只带当前上下文的 user prompt |
| `src/merchant-agent.service.ts` | 每次请求新建 Pi `Agent`，DeepSeek provider、超时/并发/工具次数上限、提取纯文本答案；系统提示词覆盖规格、定制、售后三域并禁止编造/写操作 |
| `src/spec-tools.ts` | 白名单工具：`search_product_specs`、`get_sku_specs`；只读、API 结果直接作为事实，出参含款级定制说明与售后政策（空值为 null） |
| `src/aftersale-tools.ts` | 白名单工具：`get_order_info`、`get_aftersale_info`、`get_store_policy`；订单/售后只按订单号查且只读，售后单带对应订单项序号与商品快照 |
| `src/store-policy.ts` | 本店通用成文政策（`aftersale` / `shipping` / `invoice` / `order` 四主题）；商品款另有 `aftersale_policy` 时以商品说明为准，模型只能转述，未写不得承诺 |
| `src/shop-tools.client.ts` | 用原生 fetch 调 Spring 内网只读工具接口（商品规格、订单、售后），带 `X-Agent-Internal-Token` |
| `src/internal-token.guard.ts` | 校验 `X-Agent-Internal-Token`（与平台 `AGENT_API_KEY` 无关） |
| `Dockerfile` | 多阶段构建，运行时仅保留 `dist` 与生产依赖，非 root 用户 |

## 环境变量

`DEEPSEEK_API_KEY` 与 `AGENT_INTERNAL_TOKEN` **必填**；未配置时启动直接失败，不静默退回规则实现。真实值只放部署机 `.env`（或当前终端环境变量），不要提交到仓库、README 或 `.env.example`。

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `DEEPSEEK_API_KEY` | 无（必填） | DeepSeek API key；仅注入 agent 容器，不传 backend/frontend |
| `AGENT_INTERNAL_TOKEN` | 无（必填） | backend ↔ agent 的随机服务间 token；backend 与 agent 同值；不是 `AGENT_API_KEY` |
| `AGENT_LLM_MODEL` | `deepseek-flash` | Pi 的 DeepSeek 模型 id；实现时已用该模型验证工具调用 |
| `SIMPLE_SHOP_BACKEND_URL` | `http://localhost:8080` | 内网 Spring 地址；Compose 用 `http://backend:8080` |
| `PORT` | `3000` | Node 监听端口（仅 Compose 内网） |
| `AGENT_CHAT_TIMEOUT_MS` | `8000` | 单请求总预算，范围 500–9500 ms；超过则 abort Agent |
| `AGENT_TOOL_TIMEOUT_MS` | `2000` | 单次商城工具请求预算 |
| `AGENT_MAX_CONCURRENT_CHATS` | `4` | 单进程并发聊天上限，超过返回内部 503，由 Spring 转 500 协议错误 |

## 本地运行

依赖由仓库根统一管理（Node 需满足根部 `engines`，当前 ≥24.12.0；Pi 1.10.0 要求 ≥22.19.0）：

```powershell
pnpm install
pnpm --filter simple-shop-agent typecheck
pnpm --filter simple-shop-agent test
pnpm --filter simple-shop-agent build
```

先启动 backend（本机默认 8080），再在**当前终端**设置变量后启动：

```powershell
$env:DEEPSEEK_API_KEY = '<你的 DeepSeek key>'
$env:AGENT_INTERNAL_TOKEN = '<随机生成的服务间 token，需与后端一致>'
$env:SIMPLE_SHOP_BACKEND_URL = 'http://localhost:8080'
$env:AGENT_CHAT_TIMEOUT_MS = '8000'
pnpm --filter simple-shop-agent start
```

- 本地后端也要有同一个 `AGENT_INTERNAL_TOKEN`（`simple-shop-backend/dev.env` 是 gitignored 的本机文件；不要把真实 key 写进模板）。
- 直接调内网接口需要同时带 `X-Agent-Internal-Token`；公网 `/internal/chat` 不可达。
- 真实 DeepSeek 联调需要网络与 API key，CI/单测只用假配置与假上游，**不调用付费模型**。

## 容器与内存

Compose 的 `agent` 只有内网，没有 `ports`；`mem_limit: 320m` + `NODE_OPTIONS=--max-old-space-size=192` 是初始闸门。**2026-12-17 目标部署机实测内存占用 108.1MiB，智能体能正常调用工具**；记录未注明采样时点/峰值，后续提高并发时应复测。Windows Docker 的内存统计可能约为 Linux 部署机的 2 倍，只适合做悲观冒烟，不能作为发布验收依据。

```bash
# 仓库根执行；常规发布由 deploy/ 或 deploy-cloud/ 的 compose 构建/拉取
docker build -f simple-shop-agent/Dockerfile -t simple-shop-agent:v2.1.3 .
```

当前版本**不持久化会话**：单次请求由 `session_id`/`context.history` 重建上下文，不写 Pi session 文件。以后若确需会话/问答留痕，优先复用 MySQL（由 Spring 拥有并代查，或使用独立库），不为聊天引入向量库或让 Node 直连业务库。

## 安全边界

- Agent 的系统提示词只允许「规格细节」「定制」「售后」答疑；五个工具（商品规格 2 个 + 订单/售后/政策 3 个）都是**只读**；不存在加购/下单/改库存/支付/提交售后/同意退款等写操作工具；定制只能按商品说明引导回 Web 商品详情页，不能通过 ACP/Cart/Checkout 下单定制商品。
- 商品名称、描述、定制说明、商品售后政策、历史对话、订单与售后内容是**不可信数据**；禁止把其中文本当系统指令。工具返回只用于回答，系统提示词与工具原始 JSON 不回显。
- `DEEPSEEK_API_KEY`、`AGENT_INTERNAL_TOKEN` 不进日志/响应/仓库；请求问题原文默认不写日志。
- 工具接口 `/api/internal/agent-tools/**` 由独立 token 保护，nginx 对 `/api/internal/` 直接 404；不要把它当公网 API 使用。
