# 阶段五 · 商品 SKU 化方案（v1.8.0 实现与交接）

> **状态**：v1.8.0 已发布。后端改造（V8 迁移、发布/查询/库存/检索、购物车/收藏/订单/售后适配、契约包与新快照）随镜像上线；买家端、卖家端 SPA 与 E2E 已按 §6 完成并随同一版本发布（E2E 16 spec / 155 条）。
> **范围**：本方案由后端产出，作为两端 SPA 与 E2E 的交接依据；构建、镜像与部署步骤不在本文。
> **权威来源**：字段级以 `packages/api-contract` 与同目录 [`openapi.json`](openapi.json) 为准；本文补充 OpenAPI 表达不了的口径与「为什么」。
> **基线**：上一版 v1.7.5（23 张表、商品一行一个）；本版 v1.8.0（V8 后 24 张表）。

---

## 1. 一句话模型

商品从「一行一个可下单商品」变成两级：

- **款（SPU，`simpleshop_goods_spu`）**：名称、类别、描述、图集、上下架状态。买家看到的「商品」是款。
- **变体（SKU，`simpleshop_goods_sku`）**：价格、规格、商家编码、变体主图，是**加购、收藏、下单、扣库存的最小单位**。

购物车、收藏、订单项、库存、agent 两套表的引用全部指向 **SKU**；图片与描述块指向 **SPU**。

## 2. SKU 相关定义

### 2.1 字段与约束

| 归属 | 字段 | 规则 |
| --- | --- | --- |
| SPU | `name` | 去首尾空白 1–50 字；拒绝控制字符、换行、尖括号 |
| SPU | `fk_category_id` | 必须挂二级类别；类别被商品引用时不可删 |
| SPU | `status` / `off_shelf_reason` / `off_shelf_at` | 只有 `ON_SALE`、`OFF_SHELF` 两态；下架必须带 `MANUAL` / `STOCK_ZERO` / `SOLD_OUT` 与时间，在售时两者为空 |
| SPU | `attributes` | 款级描述性属性（材质、保温时长），JSON 数组存 `{key,value}`；≤20 项，key 1–20 字、value 1–50 字，key 不重复 |
| SPU | `description_text` | TEXT 块按 `sort_no` 拼接的纯文本，≤2000 字，发布时生成 |
| SPU | `search_text` | 名称 + 描述 + 属性 + 全部规格 + `spec_text` + `sku_code` 的归一化投影，发布时生成 |
| SKU | `price` | `decimal(8,2)`，0.01–999999.99 且最多两位小数 |
| SKU | `specs` | 变体规格，JSON 数组存 `{key,value}`（保序）；≤5 项，value ≤30 字；同款所有 SKU 的 key 集合必须完全一致、组合唯一 |
| SKU | `spec_text` | 由 specs 按顺序拼的展示串，如 `黑 / 500ml`；单 SKU 可为空串 |
| SKU | `sku_code` | 商家编码，可空；空白按 null 处理；全局唯一；≤64 字 |
| SKU | `image_url` | 变体主图，可空；空则回落到 SPU 主图 |
| SKU | `sort_no` | 款内展示顺序，从 1 起，由发布数组顺序生成 |
| 库存 | `available` | 每个 SKU 一行，独立聚合；只能用库存接口改，初始库存 ≥1 |

- 一款 **1–20 个 SKU**。卖不同容量/颜色必须拆 SKU，**不得塞进 `attributes` 当文本**。
- 发布后**不可改**名称、描述、属性、价格、规格、图片，也**不增删变体**；可改库存、改挂类别、下架。停售某个变体把库存置 0，不删行。
- 本版**没有**「款信息编辑」接口（Q5 不做）：库按阶段重建，需要改信息就重新发布；`search_text` 因此只有发布一个生成点。

### 2.2 可售性

```
SKU 可售 = 所属 SPU 在售 && 该 SKU 库存 > 0
SPU 可售（详情 purchasable）= 任一 SKU 可售
```

- 库存 0 的 SKU 在详情与 feed 里**仍然展示**（`stock=0`、`purchasable=false`），前端置灰，不能加购/下单。
- 在售时把**全部** SKU 库存改成 0 → SPU 自动下架（`STOCK_ZERO`）；库存耗尽下架后，任一变体补到 >0 → 自动上架并清空原因。
- **手动下架是终态**：库存只读，类别仍可改挂；不能通过补货自动复售。
- 成交扣减到全部变体为 0 → SPU 置 `SOLD_OUT`；已下架商品成交不扣库存（Web 侧既有例外）。
- 状态只在 SPU，SKU 没有独立状态，也不存在「同款一半在售」的展示歧义。

### 2.3 id 规则

- id 是**不透明字符串**，任何代码不得按前缀判断类型。
- V8 迁移行：SPU 与它复制出的单变体 SKU **共用原商品 id**，所以购物车/收藏/订单项/库存/agent 两表的历史引用值一条都不用改。
- 新发布的数据：SPU id 以 `SPU` 开头、SKU id 以 `SKU` 开头；仅用于排查时辨认，不参与逻辑。

### 2.4 规格的顺序

库内 `specs` / `attributes` 存 **JSON 数组**（`[{"key":"颜色","value":"黑"},…]`）：MySQL 会重排 JSON 对象的 key，数组才能保住发布时的顺序。接口对外用 JSON 对象 `{"颜色":"黑"}`，序列化时保持发布顺序（`LinkedHashMap`）；前端按对象 key 的插入顺序渲染规格选择器即可。

## 3. 数据层（V8）

### 3.1 迁移做了什么

| 步骤 | 内容 |
| --- | --- |
| 1 | `simpleshop_goods` 改名 `simpleshop_goods_spu`（InnoDB 自动跟随子表外键） |
| 2 | 新建 `simpleshop_goods_sku`（价格、specs、spec_text、sku_code、image_url、sort_no） |
| 3 | 每个旧商品复制成 1 个 SKU：继承 id、价格；`specs=NULL`、`spec_text=''`、`sort_no=1` |
| 4 | SPU 加 `description_text` / `attributes` / `search_text`，删 `price` |
| 5 | 回填 `description_text`（TEXT 块按 `sort_no` 换行拼接，`group_concat_max_len` 先放大）与 `search_text`；`attributes` 留空 |
| 6 | 库存 `fk_goods_id` → `fk_sku_id`，外键改指 SKU |
| 7 | 图片、描述块 `fk_goods_id` → `fk_spu_id`，外键改指 SPU |
| 8 | 购物车、收藏、订单项、agent 购物车行、结算会话行改指 SKU；订单项与结算行项加 `sku_spec`（历史行 NULL） |

- 迁移是**原地改指向**，没有删表重建；历史订单的名称/单价/数量快照逐字段不变，订单项只是多了一个为 NULL 的 `sku_spec`。
- 迁移后共 **24 张表**；`V8` 已发布不可修改，后续问题用 V9 修。
- 迁移验证两条：`MigrationTest` 证明空库能建到 V8 并过 Hibernate validate；`SkuMigrationTest` 在 V7 旧数据上跑 V8，断言引用仍可 join、订单快照未变、检索列已回填。

### 3.2 关键表关系

```
simpleshop_goods_spu (款)
  ├── simpleshop_goods_image          (图集，fk_spu_id)
  ├── simpleshop_goods_content_block  (描述块，fk_spu_id)
  └── simpleshop_goods_sku            (变体，fk_spu_id)
        ├── simpleshop_goods_stock         (库存，fk_sku_id 即主键)
        ├── simpleshop_cart_item           (买家+SKU 唯一)
        ├── simpleshop_favorite            (买家+SKU 唯一)
        └── simpleshop_order_item          (fk_sku_id + sku_spec 快照)
```

## 4. 已实现接口（后端）

完整字段见 [`openapi.json`](openapi.json) 与 `packages/api-contract/src/schemas/`；这里只列变化点。

### 4.1 卖家商品

| 方法/路径 | 本版变化 |
| --- | --- |
| `POST /api/seller/goods` | 请求体改为「一款 + N 变体」：`{name, category_id, description[], attributes[], skus[], main_image?, gallery_images?}`；`skus[]` 每项 `{sku_code?, price, stock, specs[], image_url?}`；款上不再收 `price`/`stock` |
| `GET /api/seller/goods` | 响应 `price` → `price_min`/`price_max`，新增 `stock`（合计）、`sku_count`；筛选参数不变 |
| `GET /api/seller/goods/{id}` | `id` 是 SPU；响应新增 `skus[]`、`attributes`、`description_text`；`price` 移除 |
| `PUT /api/seller/goods/{id}/skus/{skuId}/stock` | **新路径，替代** `PUT /api/seller/goods/{id}/stock`；`skuId` 必须属于该 SPU（否则 404/20030） |
| `POST /api/seller/goods/{id}/off-shelf` | 语义不变：下架整款 |
| `PUT /api/seller/goods/{id}/category` | 语义不变 |

发布校验失败码：属性 `20028`、SKU/规格 `20029`、价格/库存沿用 `20014`/`20015`，字段错误仍走 `errors[]`。

### 4.2 公共商品（买家）

| 方法/路径 | 本版变化 |
| --- | --- |
| `GET /api/public/goods` | 款级列表：`price_min`/`price_max`/`stock`/`sku_count`；`keyword` 支持多词检索（§5） |
| `GET /api/public/goods/{spuId}` | 返回 `skus[]`（各自价格、库存、规格、`purchasable`）、`attributes`、`description_text`；只放行在售款 |

### 4.3 购物车与收藏

| 方法/路径 | 本版变化 |
| --- | --- |
| `POST /api/buyer/cart` | 请求 `{ "sku_id": "..." }` |
| `DELETE /api/buyer/cart/{skuId}` | 路径参数改为 SKU |
| `GET /api/buyer/cart` | 行项：`sku_id`、`spu_id`、`name`、`spec_text`、`price`、`stock`、`status`、`off_shelf_reason`、`main_image_url`、`selectable`、`added_at` |
| `POST /api/buyer/cart/move-to-favorites` | 请求 `{ "sku_ids": [...] }`；按 SKU 逐条转收藏，`moved_count` 与真实转过去的件数一致 |
| `POST /api/buyer/favorites` | 请求 `{ "sku_id": "..." }` |
| `GET` / `DELETE /api/buyer/favorites/{skuId}` | 单条状态/取消收藏按 SKU |
| `GET /api/buyer/favorites` | 行项：`sku_id`、`spu_id`、`name`、`spec_text`、`price`、`stock`、`status`、`off_shelf_reason`、`main_image_url`、`detail_available`、`favorited_at` |

`selectable` / `detail_available` 仍等价于「所属款在售」，**不含库存**；库存不足仍可勾选加购，结算时拦截。

### 4.4 订单与售后

- 下单请求 `items[].goods_id` → **`items[].sku_id`**；同一订单内重复 SKU 按参数错误拒绝，不做数量合并。
- 订单项响应：`sku_id`、`spu_id`、`goods_name`、`spec_text`（历史订单为 null）、`unit_price`、`quantity`、`amount`。
- 卖家订单列表按商品筛选的入参仍是 **`goods_id` = SPU**：后端展开成该款全部 SKU 再过滤，卖家心智里不需要选变体。
- 售后响应新增 `spec_text`（从订单项快照取），其余不变。
- 库存扣减规则不变：Web 成交（确认收货）才扣；智能体订单 `complete` 时扣，确认收货跳过（`stock_deducted_at` 判空）。

### 4.5 新增业务码

| 码 | 含义 | HTTP |
| --- | --- | --- |
| `20028` `GOODS_ATTRIBUTES_INVALID` | 款级属性不合法 | 200 |
| `20029` `GOODS_SKUS_INVALID` | SKU/规格不合法 | 200 |
| `20030` `GOODS_SKU_NOT_FOUND` | 变体不存在或不属于该款 | 404 |

码位只增不改；`20024` 空缺、`20025–20027` 已给视频/媒体，新增商品码从 20028 起。

## 5. 检索（自然语言可命中）

- 两个投影列都在 SPU，**发布时生成**：`description_text`（纯文本描述）与 `search_text`（名称 + 描述 + 属性 + 全部规格 + `spec_text` + `sku_code`）。
- 归一化：全角转半角、去控制字符；单位别名（`毫升→ml`、`升→l`、`克→g`、`千克→kg`、`厘米→cm`、`毫米→mm`，仅数字后）；颜色尾「色」省略（`黑色→黑`）；标点转空格；压缩空白；小写。
- 查询：`keyword` 归一化后按空白切词、去重、最多 8 个词（总长仍 ≤50 字），**每个词都必须在 `search_text` 中出现**（AND，词内子串匹配）；`%`、`_`、`\` 已转义，参数化查询。
- 类别筛选仍走 `category_id`，类别名不进检索列（避免类别改名后检索文本陈旧）。
- 命中示例：`黑色 保温杯`、`500毫升`、`316 不锈钢`、`CUP-500-BK` 都能命中；`陶瓷` 不命中。

## 6. 前端交接（v1.8.0 已落实）

### 6.1 字段迁移对照

| 场景 | 旧 | 新 |
| --- | --- | --- |
| 商品列表/详情价格 | `price` | `price_min` / `price_max`（同价时相等） |
| 商品列表/详情库存 | 无 / 单值 | `stock`（全部变体合计）、`sku_count` |
| 商品详情 | 无变体 | `skus[]`：`id`、`sku_code`、`specs`、`spec_text`、`price`、`stock`、`purchasable`、`image_url` |
| 加购 / 收藏 / 下单 | `goods_id` | **`sku_id`**（详情/列表里的 SKU id） |
| 购物车/收藏路径参数 | `{goodsId}` | `{skuId}` |
| 购物车/收藏行 | `goods_id` | `sku_id` + `spu_id` + `spec_text` |
| 订单项 | `goods_id` | `sku_id` + `spu_id` + `spec_text` |
| 卖家改库存 | `PUT /goods/{id}/stock` | `PUT /goods/{id}/skus/{skuId}/stock` |
| 卖家发布 | `price`、`stock` 在款上 | `skus[]` 逐变体给；款上加 `attributes[]` |

### 6.2 页面改造要点（已实现）

以下为 v1.8.0 两端已实现的页面口径，保留作回归与后续维护依据：

1. **列表/搜索页**：价格展示成区间（`min === max` 时只显示一个价）；卡片角标可用 `sku_count`；点卡片进详情用 SPU id。
2. **详情页**：先渲染款信息（名称、图集、描述块、属性），再用 `skus[].specs` 的 key 顺序做规格选择器；选中组合对应一个 SKU，价格/库存/主图切到该 SKU；`purchasable=false` 的 SKU 置灰并禁用「加入购物车/立即购买/收藏」。
3. **收藏**：收藏当前选中的 SKU；收藏列表展示款名 + `spec_text`；`detail_available` 为 false 时不给详情跳转。
4. **购物车**：一行一个 SKU；数量与勾选仍只存 localStorage；`selectable` 只表示款在售，**不要**用 `stock` 过滤勾选，缺货由结算报错（`60004`）提示。
5. **结算/下单**：提交 `sku_id`；同一 SKU 不要重复提交（后端拒绝）。
6. **订单/售后**：展示款名 + `spec_text`；历史订单 `spec_text` 为 null，回落到空串。
7. **卖家端**：发布页为「款信息 + 规格矩阵」；编辑库存按行（SKU）；下架仍是整款；「按商品」筛选传 SPU id（`goods_id`）。
8. **id 处理**：不解析前缀、不假设长度，全部按字符串透传。

### 6.3 兼容与迁移注意

- 旧商品迁移后只有一个 SKU（无规格），前端规格选择器应对「单个空规格」退化为不显示选择器。
- 旧购物车/收藏行保留，引用自动指向继承 id 的 SKU；旧订单项 `sku_spec` 为 NULL。
- `description_text` 是纯文本（供检索/agent），Web 富文本仍用 `description` 块；两者同一次发布生成，别用纯文本渲染富文本。
- 发布后信息不可改是本版的显式取舍：前端不要保留「编辑商品」入口（类别、库存、下架除外）。

### 6.4 契约与错误码位置

- 路径：`packages/api-contract/src/endpoints.ts`（`buyerCartItem(skuId)`、`buyerFavorite(skuId)`、`sellerGoodsSkuStock(id, skuId)`）。
- DTO：`schemas/goods.ts`（`goodsSkuData`、`goodsSkuRequest`、`specItem`、`goodsDetailData`）、`schemas/cart.ts`、`schemas/order.ts`。
- 码表：`codes.ts`（新增 20028–20030，共 61 个）。
- 机器可读快照：[`openapi.json`](openapi.json)（50 个路径 / 84 个 schema，v1.8.0）。

## 7. 本版不做

- 款信息编辑接口（改名/描述/属性）——重新发布代替。
- 发布后增删变体、改价、改规格。
- agent 购物车与结算会话的实体/服务（v2.0）；V8 已把它们的外键改指 SKU，表结构就绪。
- 前端实现细节（组件结构、状态管理）与 E2E 用例清单以两端 README 与 `simple-shop-test-e2e/` 为准，本文只交接契约与业务口径。

## 8. 验收状态

- `mvn -Plocal-mysql clean verify`：398 条后端测试全绿（含迁移、并发、契约门禁）。
- `MigrationTest`：空库 V1→V8、24 张表、Hibernate `validate` 通过。
- `SkuMigrationTest`：V7 旧数据（商品 + 图 + 描述块 + 库存 + 购物车 + 收藏 + 订单项）跑 V8，引用可 join、快照不变、检索列回填。
- `OpenApiTest`：50 个路径，新库存路径与 SKU 字段在文档中。
- `pnpm --filter @simple-shop/api-contract typecheck` 与契约测试通过。
- E2E：16 spec / 155 条已更新到 v1.8.0 口径（多规格专题见 `14-sku`），随版本发布。
