# 智能体接入协议（Agent+ · ACP 兼容版）

> 本协议对齐 **OpenAI / Stripe 开源的 ACP（Agentic Commerce Protocol，agenticcommerce.dev）**，是「学生商城 ↔ 集中购物智能体」之间的接口契约，也是接入平台的准入标准。
> **对齐项**：checkout session 生命周期、Cart 购物车、Bearer 鉴权、Idempotency-Key 幂等、API-Version 头、发现文档、错误对象、金额整数最小单位、权威购物车状态。
> **课程化差异（有意简化）**：① 不做真支付，`complete` 只生成订单；② 砍掉履约选项/折扣/3DS/订阅；③ 状态机简化。
> 协议只约束 HTTP 接口，**不约束内部实现**（语言、框架、模型均自由）。

## 0. 通用约定

| 项 | 约定 |
|---|---|
| Base URL | 学生商城自定，登记到平台「商家注册表」 |
| 鉴权 | 所有接口请求头 `Authorization` 携带 Bearer token（key 由学生生成并登记） |
| 幂等 | 所有 POST 必带 `Idempotency-Key` 头（UUID v4，≤255 字符）；重复请求返回缓存响应 + 响应头 `Idempotent-Replayed: true` |
| 版本 | 请求头 `API-Version: 2026-11-19`（课程统一协议版本） |
| 金额 | 整数「分」（对齐 ACP minor units；1 元 = 100 分，如 89 元 = `8900`） |
| 货币 | ISO 4217，课程用 `CNY` |
| 时间 | ISO 8601 UTC |
| 错误对象 | `{ "type": "...", "code": "...", "message": "...", "param": "..." }`（见第 7 节） |
| 真实性 | feed 的价格/库存/描述必须真实，不得虚假（虚假信息会被平台智能体识别，影响商品可发现性与成交） |

## 1. 发现文档

学生商城暴露一个发现文档，平台据此了解能力与入口。

```
GET /.well-known/acp.json
```

```jsonc
{
  "name": "小组3·商城",
  "protocol": { "name": "acp", "supported_versions": ["2026-11-19"] },
  "transports": ["rest"],
  "capabilities": {
    "services": ["product_feed", "carts", "checkout"]
  },
  "endpoints": {
    "product_feed": "https://group3.example.com/api/agent/feed",
    "carts": "https://group3.example.com/carts",
    "checkout_sessions": "https://group3.example.com/checkout_sessions"
  }
}
```

## 2. 商品 feed 接口（必做）

平台智能体靠它检索、比价、推荐商品。

```
GET /api/agent/feed?page=1&size=50
```

**请求头**：`Authorization` 携带 Bearer token（key 由学生生成）

**查询参数**：`page`（默认 1）、`size`（默认 50，上限 100）

**响应**：
```jsonc
{
  "page": 1,
  "size": 50,
  "total": 120,
  "products": [
    {
      "id": "P-1002",                // 商品ID，全局唯一（必填，结算时用它）
      "sku": "SKU-CUP-500",          // 统一商品SKU（可选）
      "name": "不锈钢保温杯 500ml",    // 必填
      "price": 8900,                 // 售价，单位「分」（必填）
      "stock": 120,                  // 当前库存，≥0（必填）
      "category": "水具",
      "description": "316不锈钢，保温12小时",
      "images": ["https://..."],
      "attributes": { "颜色": ["黑","白"], "容量": "500ml" },
      "created_at": "2026-11-19T10:00:00Z",
      "updated_at": "2026-11-19T10:00:00Z"
    }
  ]
}
```

**要点**：
- `description` + `attributes` 是「商品能否被自然语言检索命中」的关键
- `id` 是结算会话里引用商品的标识
- **SKU 粒度**：可下单的最小单位是「变体」（颜色/尺寸/规格）。同一商品的不同变体必须拆成独立 `id`（如 `P-1001-BK` 黑色、`P-1001-WH` 白色），否则下单时无法指定规格。不要在 `attributes` 里放会改变商品实质的变体属性。

## 3. 购物车 Cart 接口（必做）

对齐 ACP 的 Cart 资源。Cart 是「结算前的购物篮」：用于逛、加购、估算价格、跨会话持久，**不触发支付、不扣库存、无状态机**。

```
POST /carts                     创建购物车
GET  /carts/{id}                检索购物车
PUT  /carts/{id}                更新（全量替换 line_items）
POST /carts/{id}/cancel         取消购物车
```

### 3.1 创建 `POST /carts`

```jsonc
// 请求
{ "line_items": [ { "id": "P-1002", "quantity": 1 } ], "buyer": { "email": "buyer@example.com" } }
```
```jsonc
// 响应 201 Created（totals 是估算值）
{
  "id": "cart_abc123",
  "line_items": [
    { "id": "li_1", "item": { "id": "P-1002", "name": "不锈钢保温杯 500ml", "unit_amount": 8900 },
      "quantity": 1, "totals": [ { "type": "subtotal", "amount": 8900 } ] }
  ],
  "buyer": { "email": "buyer@example.com" },
  "currency": "CNY",
  "totals": [ { "type": "subtotal", "amount": 8900 }, { "type": "total", "amount": 8900 } ],
  "continue_url": "https://group3.example.com/cart/cart_abc123",
  "expires_at": "2026-12-10T12:00:00Z"
}
```

### 3.2 检索 `GET /carts/{id}`

```
// 响应 200：当前购物车状态；404：不存在/已过期/已取消
```

### 3.3 更新 `PUT /carts/{id}`

```jsonc
// 请求：全量替换（agent 发完整的期望 line_items）
{ "line_items": [ { "id": "P-1002", "quantity": 2 } ] }
// 响应 200：更新后的购物车
```

### 3.4 取消 `POST /carts/{id}/cancel`

```
// 响应 200：返回取消前的最终购物车状态；之后访问该 id 返回 404
```

### 3.5 Cart 与 Checkout Session 的区别（关键）

| | Cart（购物篮）| Checkout Session（结算）|
|---|---|---|
| 用途 | 结算前逛、加购、估算 | 结算定稿、下单 |
| 价格 | **估算**（可省略税等）| **权威** |
| 支付/状态机 | 无 | 有 |
| 扣库存 | 不扣 | `complete` 时校验并扣减 |

**关键点**：
- **购物车可源自你们已有的 Web storefront**：你们 Web 商城里的购物车，可以映射为这个 Cart 资源。人类买家在 Web 端建好的购物车，agent 通过 `GET /carts/{id}` 即可接手（混合流程：人在 Web 逛，agent 结算）。
- 下单时，agent 从 Cart 读内容，再创建 checkout session 完成结算。

## 4. 结算会话 checkout session（必做，核心）

对齐 ACP 的 5 个端点。会话是结算的权威状态载体，每次响应都返回完整最新状态。

### 4.1 创建 `POST /checkout_sessions`

```jsonc
// 请求
{
  "buyer": { "id": "buyer-01", "name": "顾客" },
  "line_items": [ { "id": "P-1002", "quantity": 1 } ],
  "currency": "CNY"
}
```
```jsonc
// 响应 201 Created
{
  "id": "cs_20261119_0001",
  "status": "in_progress",
  "currency": "CNY",
  "line_items": [
    { "id": "P-1002", "name": "不锈钢保温杯 500ml", "quantity": 1,
      "unit_price": 8900, "line_total": 8900 }
  ],
  "totals": [ { "label": "subtotal", "amount": 8900 } ],
  "messages": [],
  "links": [
    { "rel": "self", "href": "https://group3.example.com/checkout_sessions/cs_20261119_0001" },
    { "rel": "complete", "href": "https://group3.example.com/checkout_sessions/cs_20261119_0001/complete" }
  ]
}
```

### 4.2 更新 `POST /checkout_sessions/{id}`

```jsonc
// 请求：改数量 / 增删商品
{ "line_items": [ { "id": "P-1002", "quantity": 2 } ] }
// 响应 200：返回更新后的权威购物车状态（结构同 4.1）
```

### 4.3 检索 `GET /checkout_sessions/{id}`

```
// 响应 200：返回当前权威状态；404：会话不存在
```

### 4.4 完成下单 `POST /checkout_sessions/{id}/complete`

```jsonc
// 请求（课程差异：ACP 此处传 payment_data 支付令牌；课程不碰真钱，省略，语义 = 生成订单）
{ "buyer": { "id": "buyer-01", "name": "顾客" } }
```
```jsonc
// 响应 200：生成订单，订单落在学生商城数据库
{
  "id": "cs_20261119_0001",
  "status": "completed",
  "line_items": [ { "id": "P-1002", "name": "不锈钢保温杯 500ml", "quantity": 1, "unit_price": 8900, "line_total": 8900 } ],
  "totals": [ { "label": "subtotal", "amount": 8900 } ],
  "order": {
    "id": "ORD-2026-001",
    "checkout_session_id": "cs_20261119_0001",
    "permalink_url": "https://group3.example.com/orders/ORD-2026-001"   // 买家回 Web 商城看订单/支付/物流
  }
}
```

### 4.5 取消 `POST /checkout_sessions/{id}/cancel`

```
// 响应 200：已取消；405：不可取消（已 completed / canceled）
```

**要点**：
- **幂等**：`Idempotency-Key` 重复时返回缓存响应（头 `Idempotent-Replayed: true`），不得重复创建会话/订单
- **库存**：创建会话时不强制扣库存，`complete` 时校验并扣减；库存不足返回 `STOCK_NOT_ENOUGH`
- **订单落点**：`complete` 生成的订单落在学生商城系统，买家登录 Web 商城支付、跟踪物流（后续流程仍走 Web 商城）

## 5. 状态机（课程简化版）

```
Cart（逛/加购）──▶ Checkout Session（结算）──complete──▶ completed（生成订单）
                        │
                        └──────cancel──────▶ canceled
```

> ACP 完整枚举含 `not_ready_for_payment` / `ready_for_payment`（涉及真支付），课程无真支付故简化。

## 6. 商家智能体接口（必做，课程扩展）

> ⚠️ 注意：**ACP 无对应端点**，本接口是课程扩展（对标 OpenAI Business Agent）。学生必做，回答 feed 覆盖不到的深度问题（定制、售后、规格细节）。模型与 API key 学生自理，**必须使用国产大模型，特别推荐 DeepSeek**。

```
POST /api/agent/chat
```

**请求头**：`Authorization` 携带 Bearer token（key 由学生生成）

```jsonc
{
  "session_id": "s-123",
  "question": "这个杯子能刻字吗？",
  "context": { "product_id": "P-1002", "history": [ {"role":"user","content":"..."} ] }
}
```
```jsonc
{ "answer": "可以，免费刻8字以内，加3天工期", "products": ["P-1002"] }
```

- 内部实现自由（LLM + RAG / 规则 / 检索均可），只要求对外符合本接口
- 超时建议 ≤ 10 秒

> 关于「收藏」：ACP 交易协议**不含收藏/愿望单**概念，收藏是 Web 端的用户功能，不在本协议范围。你们 Web 商城的收藏功能照常保留，只是智能体购物链路不经过它。

## 7. 错误对象

对齐 ACP 的 `type` 枚举，`code` 为具体错误：

| HTTP | type | code | 含义 |
|---|---|---|---|
| 401 | invalid_request | UNAUTHORIZED | 鉴权失败 |
| 400 | invalid_request | INVALID_PARAMS | 参数非法 |
| 404 | invalid_request | PRODUCT_NOT_FOUND | 商品不存在 |
| 409 | invalid_request | STOCK_NOT_ENOUGH | 库存不足 |
| 404 | invalid_request | SESSION_NOT_FOUND | 结算会话不存在 |
| 404 | invalid_request | CART_NOT_FOUND | 购物车不存在/已过期/已取消 |
| 409 | request_not_idempotent | ORDER_ALREADY_EXISTS | 幂等冲突（返回原订单） |
| 500 | processing_error | INTERNAL_ERROR | 服务器内部错误 |

```jsonc
{ "type": "invalid_request", "code": "STOCK_NOT_ENOUGH",
  "message": "商品 P-1002 库存不足", "param": "$.line_items[0].quantity" }
```

## 8. 商家注册表（平台侧登记）

学生在平台「商家接入」页面填写以下信息完成注册：

```jsonc
{
  "group": "group-3",
  "name": "小组3·商城",
  "api_key": "学生生成的key",                                  // 仅平台持有
  "feed_url": "https://group3.example.com/api/agent/feed",
  "cart_url": "https://group3.example.com/carts",
  "checkout_url": "https://group3.example.com/checkout_sessions",
  "agent_url": "https://group3.example.com/api/agent/chat",
  "capabilities": ["商品咨询", "定制", "售后"]
}
```
