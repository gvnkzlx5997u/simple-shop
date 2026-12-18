# simple-shop E2E

> **阶段进度：v2.0.3 阶段五第一部分最终验收版。** `tests/` 为 16 spec / 158 条：01–13 适配 SKU 粒度，`14-sku` 覆盖多规格发布、选规格、缺货、购物车分行、订单快照、库存联动、检索与规格矩阵；v2.0.3 在 `01-auth` 新增 3 条（手机验证码登录自动建号并引导设置密码、买家原密码改密、手机号唯一）。`CO-09`（支付失败）与 `CO-13`（超时取消）依赖非默认后端配置，单独成批跑。
> **智能体接口不在本套件范围内。** feed、Cart、Checkout 已在 v2.0.0–v2.0.2 实现，商家智能体 v2.1.0「规格细节」、v2.1.1「售后」已实现；它们是「服务对服务」的接口，用 [`simple-shop-acp-fixtures.sql`](simple-shop-acp-fixtures.sql) 起一个后端再 curl 自测，口径见[ACP 接口实现说明](../simple-shop-doc/阶段五/阶段五-v2.0.X-ACP接口实现说明.md) §6与[商家智能体实现说明](../simple-shop-doc/阶段五/阶段五-v2.1.X-商家智能体实现说明.md)。v1.7.x 的入口默认拒绝、会话落库与契约包改造已回归；v1.8.0 起加购、收藏、下单都按 `sku_id`。
> **v2.0.3 认证用例需要后端固定验证码**：启动 E2E 后端时加 `PHONE_CODE_FIXED_CODE=246810`（E2E 侧默认读 `E2E_PHONE_CODE=246810`）。`buyerFixture` 的手机号已按 RUN_ID 生成唯一号码（手机号现在是账号唯一身份锚），不再共用 `13800000000`。
> 用例清单以[阶段四 E2E 用例清单](../simple-shop-doc/阶段四/阶段四-E2E用例清单.md)为唯一口径，本文第三节是与实际套件的对照。
> 整体进度见[根 README](../README.md)。

Playwright 驱动**系统已装的 Edge**（不下载 Chromium），对真实运行中的前后端做端到端验收。

- 现状规模：**16 个 spec / 158 条用例**（v2.0.3 口径，全量约 **3.3 分钟**）
- 稳定性：`workers:1` 串行；空库重建后按批执行，`CO-09` / `CO-13` 因需改后端配置单独成批
- 历史套件都在 `archive/`，**不要放回 `tests/`**，否则会被 `playwright test` 误跑；对应关系见 `archive/目录.md`，注意旧套件的状态口径可能过时

---

## 一、跑之前要准备什么

### 0. 一次性配置：复制 `.env`

```bash
cp .env.example .env     # Windows: copy .env.example .env
# 然后编辑 .env，至少填 E2E_DB_PASSWORD
```

`.env` 已在 `.gitignore` 里，**不要提交**。优先级是「真实环境变量 > `.env` > 代码默认值」，
所以 CI 或临时切环境照旧可以 `E2E_DB_NAME=xxx pnpm --filter simple-shop-test-e2e test` 覆盖单项，其余仍从 `.env` 读。

| 变量 | 用途 | 默认 |
| --- | --- | --- |
| `E2E_DB_HOST` / `E2E_DB_PORT` / `E2E_DB_USER` | 数据库连接 | `127.0.0.1` / `3306` / `root` |
| `E2E_DB_PASSWORD` | 数据库口令 | 空 |
| `E2E_DB_NAME` | **E2E 主库**（`db:reset` / `db:probe`） | `simple_shop_e2e` |
| `E2E_FIXTURE_DB_NAME` | **手工联调夹具库**（阶段F 起测试不再连库），与主库分开 | `simple_shop_d1` |
| `API_URL` / `BUYER_URL` / `SELLER_URL` | 三个服务地址 | 8080 / 5174 / 5173 |
| `SELLER_ACCOUNT` / `SELLER_PASSWORD` | 种子卖家账号 | `seller` / `Abcd@1234` |
| `E2E_PHONE_CODE` | 验证码用例使用的固定验证码（需与后端 `PHONE_CODE_FIXED_CODE` 相同） | `246810` |

`scripts/db.js` 与 `helpers/config.ts` 各自在加载时读一次 `.env`，所以**不用在终端 export，也不用在 .bat 里 set**。

### 1. 三个服务都要先起来

| 服务 | 地址 | 说明 |
| --- | --- | --- |
| 后端 | `http://localhost:8080` | 连**独立 E2E 库**，不要连开发库 `simple_shop` |
| 买家 SPA | `http://localhost:5174` | 仓库根 `pnpm --filter simple-shop-buyer-frontend dev` |
| 卖家 SPA | `http://localhost:5173` | 仓库根 `pnpm --filter simple-shop-seller-frontend dev` |

后端启动示例（独立库 + 关闭限流，否则批量注册会被 50001 拒绝）：

```bash
cd simple-shop-backend
DB_PASSWORD=<你的 MySQL 口令> \
DB_URL="jdbc:mysql://localhost:3306/simple_shop_e2e?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_unicode_ci&connectionTimeZone=UTC&rewriteBatchedStatements=true" \
PHONE_CODE_FIXED_CODE=246810 \
java -Dserver.port=8080 \
     -DRATE_LIMIT_ENABLED=false \
     -jar target/simple-shop.war
```

后端添加了环境变量配置，可以通过环境变量一行启动：
```powershell
$env:RATE_LIMIT_ENABLED="false";$env:PHONE_CODE_FIXED_CODE="246810";$env:DB_PASSWORD=<你的 MySQL 口令>;$env:DB_URL="jdbc:mysql://localhost:3306/simple_shop_e2e?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_unicode_ci&connectionTimeZone=UTC&rewriteBatchedStatements=true";java -jar .\target\simple-shop.war
```

阶段四联调还要注意：`MEDIA_DIR=./target/test-media`（售后凭证图落盘，**每轮跑前清空**）、`PAYMENT_MOCK_ENABLED=true`（默认就开）；要复现「支付失败仍待支付」用 `PAYMENT_MOCK_FAIL_CHANNELS=ALIPAY` 重启后端，不要改请求参数。完整的环境清单与批次划分见[阶段四 E2E 用例清单](../simple-shop-doc/阶段四/阶段四-E2E用例清单.md) §1.1 与 §6。

#### ⚠️ 后端必须是「纯 Mock」模式，否则整套会连环失败

套件里的造数助手固定用 **`ALIPAY`** 渠道付款（`helpers/api.ts` 的 `shippedOrderViaApi`，注释写着「Mock 渠道恒成功」）。一旦后端带着支付宝沙箱配置启动，`ALIPAY` 会被真实网关接管，行为从「瞬时成功」变成「返回 PENDING、订单停在待支付」，于是：

- 造数里的 `advanceOrder(confirm)` 报 `60002 order ... is not paid`（售后、联调、订单生命周期多个 spec 同时红）；
- UI 用例点支付宝会被**跳到沙箱收银台**，`waitForURL(...?paid)` 30 秒超时。

沙箱调试留下的环境变量会一直挂在当前 PowerShell 会话里，只设 `$env:DB_URL` 是清不掉的。跑 E2E 前先清干净：

```powershell
Get-ChildItem Env: | Where-Object Name -like 'ALIPAY_*' | Remove-Item
$env:ALIPAY_ENABLED = "false"      # 显式写死更保险
```

两个判据，启动后立刻能确认是哪种模式：

| 判据 | 纯 Mock | 沙箱模式 |
| --- | --- | --- |
| 后端启动日志 | `payment gateways in order: [MockPaymentGateway]` | 列表里出现 `AlipaySandboxGateway` |
| `curl -X POST localhost:8080/api/payments/alipay/notify -d test=1` | `404`（端点未注册） | `200` + 纯文本 `failure` |

> 反过来说：**沙箱联调与 E2E 回归要用两个独立的后端进程**，别在同一个窗口里来回切——切一次忘一次，症状又都像业务 bug。

这道检查已经自动化：`global-setup.ts` 在跑第一个用例前探测一次后端（可达性 + 是否纯 Mock），环境不对会**直接报错退出**，并打印上面这段处置步骤。所以看到 `后端处于「支付宝沙箱」模式` 的报错，不是用例坏了，是环境没切回来。


### 2. E2E 库跑前重建（保证可重复）

```bash
pnpm --filter simple-shop-test-e2e db:probe   # 只探活并打印目标库，不动数据
pnpm --filter simple-shop-test-e2e db:reset   # DROP + CREATE simple_shop_e2e
```

- 重建走 **node 直连**（`scripts/db.js`，mysql2），**不需要装 mysql 命令行、也不依赖它的安装路径**；
  `scripts\reset-e2e-db.bat` 保留为薄壳（内部还是调同一个 node 脚本），老命令照样能用。
- 参数都在 `.env` 里；临时指别的库用 `--db=库名`，或覆盖环境变量（优先级高于 `.env`）。
- 脚本只 `DROP/CREATE` 目标库，**不碰** `simple_shop` / `simple_shop_test`——这两个库名在 `db.js` 里有硬保护，传进去会直接拒绝。
- 重建后启动后端，Flyway 会自动建 12 张表并写入种子卖家。

### 2.5 为什么数据库操作走 node 而不是命令行

防止出现环境问题，node能保证跨系统兼容性。

**边界**：只有「重建库」与「手工联调夹具」用数据库连接；**测试（单元 / E2E）一律不连库**——
造数走接口、断言看接口返回与页面，避免用例跟着表结构漂移。

### 3. 依赖

```bash
# 在仓库根执行（三端共用一份 pnpm-lock.yaml）
pnpm install
```

---

## 二、怎么跑

```bash
# 以下命令在仓库根执行
pnpm e2e:clean                               # 清掉上一轮的 report/ evidence/ test-results/（只删生成物）
pnpm --filter simple-shop-test-e2e test:main   # A 批：156 条，约 3 分钟（脚本内已排除 CO-09/CO-13）
E2E_PAYMENT_FAIL_BATCH=1 pnpm --filter simple-shop-test-e2e exec playwright test -g "CO-09"   # B 批
E2E_TIMEOUT_BATCH=1 pnpm --filter simple-shop-test-e2e exec playwright test -g "CO-13"        # C 批
pnpm --filter simple-shop-test-e2e exec playwright test --headed         # 看着它点
pnpm --filter simple-shop-test-e2e exec playwright test tests/03-seller-goods.spec.ts   # 只跑某个 spec
pnpm --filter simple-shop-test-e2e report     # 看 HTML 报告
pnpm --filter simple-shop-test-e2e typecheck  # 类型检查（Playwright 只转译，不查类型）
```

> 不要用 `pnpm clean`：pnpm 12 会把它当内置命令并删除 `node_modules`；清理测试产物用 `pnpm e2e:clean`。
> Windows PowerShell 里临时环境变量要写 `$env:E2E_PAYMENT_FAIL_BATCH=1`，不要用 Bash 的 `NAME=1 命令` 形式。

### 低配机器注意事项（本机实测踩过）

| 项 | 做法 | 原因 |
| --- | --- | --- |
| 并发 | **固定 `workers: 1`**，不要加 `--workers` | 一个 Edge + 两个 Vite + 一个 JVM 已吃掉大部分内存，并发会把内存打满 |
| 失败即停 | `maxFailures: 5`（配置里），想跑全量时加 `--max-failures=0` | 环境没起时继续跑只会反复开浏览器、堆 trace |
| 缓存 | 每轮失败后 `pnpm e2e:clean` | trace + 截图单轮可达几十 MB，越攒越慢 |
| 跑完 | 关掉三个服务再开新的一轮 | 三个服务常驻比跑用例本身更占内存 |
| 证据 | 只在需要定位时保留 `evidence/`，确认后清理 | 报告与 trace 对下一轮没有价值 |
| 后台 | 关闭IDE等应用，用终端启动 | 节省内存 |

地址和账号写在 `.env` 里（改一次，Playwright 与对账脚本共用）；想临时换一组值就覆盖环境变量，不必改文件：

```bash
BUYER_URL=http://localhost:5174 \
SELLER_URL=http://localhost:5173 \
API_URL=http://localhost:8080 \
SELLER_PASSWORD=Abcd@1234 \
pnpm --filter simple-shop-test-e2e test
```

**换成部署形态（Compose）时**，只改 `.env` 里的这三个地址即可：

```bash
BUYER_URL=http://localhost            # nginx 托管买家 /
SELLER_URL=http://localhost/seller    # 卖家挂在 /seller/
API_URL=http://localhost
```

---

## 二·五、关于容器化（暂不做）

**结论：E2E 不做容器化，用「本地三服务 + 独立库」跑。**

| 原因 | 说明 |
| --- | --- |
| 要求Docker环境 | 不能保证开发机上有docker安装 |
| 调试成本 | 每轮要先构建 backend/frontend 镜像、等 mysql healthy，一轮从 20 秒变成几分钟 |
| 数据隔离用库解决就够 | 独立库 `simple_shop_e2e` + 跑前重建（`pnpm --filter simple-shop-test-e2e db:reset`），同样能保证可重复 |

**代价（必须知道）**：本地三端口形态**不等于部署形态**。部署时是 nginx 单容器同时托管买家 `/`、卖家 `/seller/`，并反代 `/api`、`/media`。这条链路 E2E 不覆盖。

**补救**：用例里没有任何硬编码地址，切部署形态改环境变量后运行（`.env`或临时变量）：

```bash
BUYER_URL=http://localhost        \
SELLER_URL=http://localhost/seller \
API_URL=http://localhost          \
pnpm --filter simple-shop-test-e2e test
```

---

## 三、用例清单（158 条）

> 下表是**现有套件**的实际覆盖，已按阶段四口径（七态、买家确认收货、结算选地址、地址/售后/物流）与 v1.8.0 SKU 口径（按规格加购、订单规格快照、按变体库存）改造。验收以[用例清单](../simple-shop-doc/阶段四/阶段四-E2E用例清单.md)为准；两者冲突时按清单改，不要把这里的简述当契约。

| Spec | 条数 | 覆盖 |
| --- | :---: | --- |
| `01-auth.spec.ts` | 12 | 卖家未登录跳转、登录成功/失败、买家注册即登录、买家登录、**买卖家令牌互调被拒**、错误口令、**买家退出登录入口消失可重登**、**手机验证码登录自动建号→引导设置密码→密码登录**、**买家原密码改密后旧密码失效**、**手机号重复注册被拒** |
| `02-buyer.spec.ts` | 5 | 匿名看列表、**搜索命中名称与描述**、两级类别筛选、详情价格（两位小数）/库存/描述、**搜索无结果空态** |
| `02b-buyer-cart.spec.ts` | 17 | 未登录拦截、重复加购仍一行、改数量/夹库存/合计、移除、**数量与勾选不落库/刷新保持**、失效行置灰不可结算、结算生成一笔两明细+回购物车空态、收藏与取消、收藏失效不可进详情、转收藏、**未登录加购/收藏回跳、空车引导、勾选全选合计、下单瞬间下架/缺货被拦并自动刷新、收藏刷新回显** |
| `02c-buyer-orders.spec.ts` | 4 | **单件经购物车下单跳详情、订单分页与翻页、切筛选回第 1 页+空态清筛选、订单头与明细独立请求+明细失败单独重试** |
| `03-seller-goods.spec.ts` | 12 | UI 发布商品（款信息 + 默认规格行）、**按变体改库存**改 0 自动下架（库存耗尽）/改回自动上架、手动下架终态（库存只读、无上架入口、可按原因筛出）、**有未完成订单也能下架 / 清零（20020 已停用）**、删被引用类别 20006、库存负数 400+50002、**状态+原因筛选**、类别改名/删空类别、类别管理页手工新增一级/二级 |
| `04-order-lifecycle.spec.ts` | 14 | 八 tab（全部 + 七态）、状态进 URL、行→详情、头+明细合计、只有一个推进按钮、四步推进、完成扣库存/扣到 0 自动下架、**完成缺货 60004**、卖家取消（含已发货）、终态无动作/60003、跳级 60002、重复取消幂等、空态、商品内嵌订单 |
| `05-contract.spec.ts` | 15 | 400+50002、`errors` 定位字段、名称 50/51 边界、价格 0/三位小数、发布库存 0、**非法查询参数（订单状态、无 status 的原因）**、未登录 401、分页默认值、媒体边界（图片 >5MB→20016、视频 20MB 边界可传、>20MB→20026、视频当商品图→20027、文本伪装图片→20016） |
| `06-security.spec.ts` | 3 | **有未完成订单也能下架与清零（反向断言 20020 不再出现）**、**已下架商品加购 70001 + 下单 20019（下单带地址）**、**改密后旧令牌失效**（用完恢复口令） |
| `07-customer.spec.ts` | 3 | 客户列表、**客户详情内嵌该客户订单且不再返回购买历史**、改密页前端校验 |
| `08-cross-end.spec.ts` | 9 | **买卖联调**：加购结算→卖家可见（含物流列「未发货」）、推进状态同步、买家收货后双方完成并扣库存、发货前买家取消、发货后不可取消、有未完成订单也能下架且取消订单后仍下架、下单不锁库存、买家订单列表筛选与倒序、**买家停留详情时卖家发货→取消被 60003 拦** |
| `09-buyer-address.spec.ts` | 10 | 地址簿：首条自动默认、新建/编辑、设默认、删除后补位、上限 10 条、未登录跳登录回跳、结算页选第二条地址、校验错误码（400/50002 与 80003 的分界） |
| `10-buyer-checkout-pay.spec.ts` | 13 | 结算预选与总额、两种空态、提交下单、倒计时与支付入口、四渠道支付、未选渠道禁用、已支付不可再付、**支付失败重试（B 批）**、已支付取消退款、待支付取消不退款、参数校验、**超时取消（C 批）** |
| `11-buyer-aftersale.spec.ts` | 11 | 售后入口只在交易完成出现、按订单项定位、标题描述必填、凭证图上传/删除、九张上限（前端 9 张 + 接口 81007）、提交进详情、三态筛选与空态、详情内容、换货后可再申请、非交易完成不可申请、订单详情的售后区块 |
| `12-seller-aftersale.spec.ts` | 9 | 三态 tab 与八列、按订单号搜索与未知单号空态、从订单详情带 `order_no` 进入、详情展示（原图链接）、完成换货（不选禁用、不退款）、完成仅退款（金额 = 单价 × 数量）、取消拒绝、已完成终态 81002、**重复退款 81004** |
| `13-seller-fulfillment.spec.ts` | 8 | 发货必填校验、预设承运商 + 多包裹单号（详情按行、列表首行 + title）、承运商「其他」填名称、改物流回填与状态不变、交易完成仍可改物流、未发货无物流、**「已退款」两种来源不串味**、订单详情的售后区块 |
| `14-sku.spec.ts` | 13 | **多规格专题**：发布两规格（款给区间价、库存合计）、买家选规格切换价格与库存、缺货变体禁用加购并可换回、同款两规格在购物车分成两行、订单项带规格快照、单个变体清零不影响款在售、全部变体清零整款自动下架 + 补货自动上架、搜规格值命中款、单变体商品不显示规格选择器；**界面侧**：规格矩阵删组合再「恢复全部」价格不丢、规格值改名价格跟着走、款级属性展示与属性词检索；**新码边界**：规格值 31 字 `20029`、属性重名 `20028`、别家变体改库存 `20030` |


### 数据策略

- 所有账号/商品名带 `RUN_ID` 后缀（时间戳+随机），同一台库反复跑不撞名；买家手机号也按 RUN_ID 生成唯一号码；
- **造数走接口、被测流程走 UI**；
- 用例之间不依赖上一次运行的残留；`06`（改密）与 `07`（客户订单）内部有状态依赖，用 `describe.serial` 固定顺序。

---

## 四、已知现象（不是用例写错）

| 现象 | 说明 |
| --- | --- |
| 改密用例会真改卖家口令 | T06-04 用 `try/finally` 保证恢复；若进程被强杀，需手动把口令改回 `Abcd@1234` |
| **`VIDEO_INVALID(20025)` 实际不可达** | 单文件上限（`max-file-size=20MB`）与视频业务上限（20MB）相同，>20MB 的视频在容器层就被拦成 `MEDIA_INVALID(20026)`，永远走不到业务层的 20025。T05-13 按实际行为断言 |
| 列表筛选项与商品卡没有稳定类名 | 卖家端换 daisyUI 后靠 `aria-label`（`按状态与下架原因筛选`、`搜索商品名称`）、`data-testid`（`status-tag`、`toast-item`）与 `role=link + 名称` 定位；改版时优先保住这几个钩子 |
| 买家端选择器已统一 testid | 阶段F 后买家靠 `data-testid`（`goods-card`/`cart-row`/`cart-qty`/`cart-check`/`cart-total`/`cart-checkout`/`fav-card`/`order-row`/`order-items`/`order-total`/`status-tag`/`notice`/`warn-bar`/`empty-state`）与 `role`/`aria-label`（`按状态筛选`、`一级类别`、`二级类别`）定位；不要再写 `.row-item`/`.total strong` 等旧类名 |
| 地址「删默认后补位」在同秒创建时不确定 | `create_at` 是秒级 DATETIME；同一秒内建的多条地址，补位退化成按 UUID 排序。`AD-06` 造数时用 1.1 秒间隔，不要为了快并到同一秒 |
| 超长详细地址不是 80003 | 201 字详细地址先被 DTO 的 `@Size` 拦成 HTTP 400 + 50002；`80003` 只覆盖收货人 / 电话里的换行与控制字符。`AD-08` 按实际行为断言 |
| 售后详情路由带 `AS` 前缀 | URL 形如 `/aftersales/AS<uuid>`，正则要写 `AS[0-9a-f-]{36}`，纯 UUID 会匹配不上 |
| 「请选择承运商」有两处同名 | 下拉占位项与错误文案文字相同，断言要限定 `span.text-error`，否则 strict mode 报「匹配到 2 个元素」 |
| `CO-09` / `CO-13` 必须换配置重启后端 | 两条要改后端环境变量（`PAYMENT_MOCK_FAIL_CHANNELS`、超时配置），而跑前会重建 E2E 库，账号与令牌一并清空，所以各自成批、批内重新登录；塞进 A 批会打掉整轮 token。**注意：会话自 v1.7.0 起已落库，单纯重启后端不会再让令牌失效** |
| **未登记路径的匿名请求返回401** | **引入Spring Security后的正常现象**，当前用例不涉及，但阶段五E2E可能出现此问题 |
| 商品列表接口没有排序 | `PageRequest.of` 未带 sort，MySQL 返回顺序近似主键序：库里的商品一多，**刚建的商品不保证落在第 1 页**。UI 用例打开详情一律按 URL 直开（`/goods/{spuId}`），列表断言用搜索或筛选定位，不要靠翻页找 |
| 12-SA-01 断言失败（已修） | 卖家列表换筛选时旧行仍在，请求返回前会被断言读到，看起来像「网络延迟」。v1.7.2 起卖家 `usePagedList.reloadFromFirstPage()` 先清空旧行并显示「加载中…」，换筛选/搜索不再保留上一筛选的行 |

---

## 五、目录

```
simple-shop-test-e2e/
├─ .env.example             # 本地配置模板（复制成 .env；.env 本身 git-ignore）
├─ playwright.config.ts     # workers:1 / Edge / 失败留 trace
├─ helpers/
│  ├─ config.ts             # 三个地址 + 账号（启动时读 .env）
│  ├─ api.ts                # 接口封装（造数 + 负向调用）
│  ├─ data.ts               # 唯一后缀 + 商品/买家/地址/售后工厂
│  ├─ ui.ts                 # 登录、确认弹窗、卡片/状态/提示定位
│  └─ files.ts              # 生成 1×1 PNG，供售后凭证上传用例
├─ tests/                   # 16 个 spec（158 条，阶段三/F 基线 + 阶段四 09–13 + v1.8.0 的 14 + v2.0.3 的 01 新增 3 条）
├─ scripts/
│  ├─ db.js                 # MySQL 访问层（仅重建库 + 手工联调夹具；测试不连库）
│  ├─ reset-e2e-db.js       # 重建独立 E2E 库（跨平台，pnpm --filter simple-shop-test-e2e db:reset）
│  ├─ dump-acp-fixtures.js  # 把 ACP 联调库的商品数据导出成幂等 SQL（db:dump-acp）
│  └─ reset-e2e-db.bat      # Windows 薄壳，内部调用上面的 .js
├─ simple-shop-d1-fixtures.sql  # 手工联调夹具造数（幂等；非测试依赖）
├─ simple-shop-acp-fixtures.sql # 智能体接口联调快照（22 款 / 61 变体，幂等）
├─ acp-media/                   # 上面快照引用的图片，作为 MEDIA_DIR 使用
├─ archive/                 # 历史用例（不参与执行）
│  ├─ 目录.md               # 两代归档的说明与「阶段二 → 阶段三」对应关系
│  ├─ 阶段一/               # 36 条 + 当年的一键脚本
│  └─ 阶段二/               # 57 条原件（改造前快照）
├─ report/                  # HTML + JSON 报告（git-ignore）
└─ evidence/                # 失败截图与 trace（git-ignore）
```

---

## 六、未覆盖（如实标注）

- **真实支付渠道**（签名、回调、渠道错误码）：本期只有 Mock，支付宝沙箱不在本轮；
- **物流轨迹节点、结构化省市区地址**：契约 §8 已列为未做；
- **退款失败与重试**：后端无失败态、无补偿任务；
- **导航栏购物车角标**：功能未实现。
- **同一款多个规格的购物车行**：v1.8.0 起同款不同规格是不同 SKU，`14-sku` 的 SKU-04 覆盖「两行 + 各自规格文字」；但「其中一行缺货时能否单独结算」仍只验到下单接口层（前端按文档不再用库存过滤勾选，缺货由结算报错）；
- 媒体上传的 **UI 流程**（接口层的图片/视频各类边界已覆盖，但没走完整发布链路的界面操作）；
- 浏览器返回/多标签页并发（刷新保持已由 02b-14 / 02b-17 覆盖，返回与多标签未覆盖）；
- 移动端适配（本轮不做，仅基础响应式）。

---

## 七、性能测量（`perf` 脚本）

E2E 工程里带了一个首屏测量脚本，量的是**构建产物**（`preview` 启动的服务），不是 dev server：

```bash
# 前置：后端 8080；仓库根先构建并 preview 卖家端（预览已配 /api 代理）
pnpm --filter simple-shop-seller-frontend build
pnpm --filter simple-shop-seller-frontend preview
# 另开终端：
pnpm --filter simple-shop-test-e2e perf --url=http://localhost:4173/login --name=卖家登录
pnpm --filter simple-shop-test-e2e perf --url=http://localhost:4173/ --auth=seller --name=卖家首页
pnpm --filter simple-shop-test-e2e perf --url=... --runs=7 --settle=1500 --budget-lcp=2.5
```

默认条件：**CPU 4× 降速 + Slow 4G（150ms RTT / 1.6Mbps）· 冷缓存 · 5 次**，
输出每次的 TTFB/FCP/LCP/CLS/TBT/请求数/传输量，再给中位数、p75、极差与 **LCP 元素**。
`--auth=seller` 会先调接口拿令牌写进 localStorage，用来测登录后的页面。

不能使用DevTool手动测试，读数不准。

买家端暂未适配，如需测量买家端，先改代码适配（`scripts/perf.mjs`）。

如果某次运行 FCP/LCP 为 0，脚本会提示：多半是**首屏被整页淡入/白屏包住**（合成器动画不产生 paint，
Chromium 就不报 FCP），可以用 `--motion=reduce` 复测确认。卖家端就踩过这个坑，已在 `main.ts`
改成 `router.isReady()` 后再挂载，详见卖家端 README §7.1。

### 与 Lighthouse 的关系

- 本脚本是「真实加载 + 应用限速」，测的是**这台机器上这个构建**的实际表现，适合改完代码立刻对比；
- Lighthouse 的 `--throttling-method=simulate` 用 Lantern 模拟，跨机器可比性更好，适合对外汇报；
  想跑就 `npx lighthouse http://localhost:4173/login --preset=desktop --view`（不装依赖，临时下载）。
- 两者都只能代表实验室数据；有真实用户后应该上 `web-vitals` 上报，看字段数据（p75）。
