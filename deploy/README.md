# 部署（Docker Compose）

两套编排，同一套拓扑，区别只在镜像从哪来：

| 目录 | 用途 | 镜像来源 |
| --- | --- | --- |
| `deploy/` | 在目标机现场构建 | 用仓库内 Dockerfile 构建 backend 与 frontend |
| `deploy-cloud/` | 拉取已推送的版本化镜像 | `.env` 里的 `BACKEND_IMAGE` / `FRONTEND_IMAGE` |

> v1.7.2 起前端依赖由仓库根的 pnpm workspace 管理：一份 `pnpm-lock.yaml` 覆盖买家、卖家、E2E 与 `packages/api-contract`。组合镜像在同一个 build stage 安装一次依赖，先构建契约包，再构建两个 SPA；不要再进入单个前端目录执行 `npm ci`，也不要提交第二份锁文件。

## 拓扑

```
浏览器 :80
   │
   ▼
frontend(nginx) ── /                   → 买家 SPA
   │            ├─ /seller/           → 卖家 SPA
   │            ├─ /api              → backend:8080
   │            ├─ /media            → backend:8080
   │            └─ /.well-known/     → backend:8080（阶段五，发现文档）
   ▼
backend(Spring Boot, 不映射宿主端口)
   ▼
mysql:8.0 (不映射宿主端口)
```

- **只有 frontend 暴露宿主 80 端口**；backend 与 mysql 只在内网 `shop-net` 里。
- MySQL 容器只负责建库与账号，建表与种子数据由后端启动时的 Flyway 完成。
- nginx 的 `client_max_body_size` 必须与后端 multipart 上限（25MB）对齐，小于后端时上传会先收到 413，而不是业务错误码。
- 阶段五只多了一条根路径 `/.well-known/`（协议钉死了这个地址），必须显式转后端；漏配会落进 SPA 兜底返回 HTML 200。购物车与结算会话收在 `/api/agent/**` 下，复用 `/api/` 代理——这是有意选择：少一条根路径规则，就少一处「漏配返回 HTML」的事故点。

## 卷（三个都不能省）

| 卷 | 挂载点 | 丢失后果 |
| --- | --- | --- |
| `mysql-data` | `/var/lib/mysql` | 丢全部业务数据 |
| `backend-images` | `/app/data/images` | 丢商品图/描述媒体/售后凭证，**且不可恢复**（下架不搬迁文件） |
| `backend-logs` | `/var/log/simple-shop` | 丢审计日志（保留 90 天） |

## 用法

```bash
# 本地构建
cd deploy
cp .env.example .env      # 填 MYSQL_ROOT_PASSWORD 与 DB_PASSWORD
docker compose build --pull
docker compose up -d

# 云端镜像
cd deploy-cloud
cp .env.example .env      # 填口令，并把两个 IMAGE 改成同一 tag
docker compose pull
docker compose up -d
```

前置：Docker 23+（后端构建用 BuildKit 的 `RUN --mount=type=cache`）、Compose v2；构建机能访问 Docker Hub、Maven 源与 npmmirror（前端 pnpm 依赖）。

- 口令与应用数据库账号全部来自 `.env`，**`.env` 已被 `.gitignore` 排除，不要提交**；生产环境必须改掉种子卖家 `seller` 的初始口令。
- 应用连库用最小权限账号 `simpleshop`，root 口令只给初始化与备份用。
- 阶段五起多一个可选变量 `AGENT_API_KEY`（平台智能体的接入密钥，**整串包含 `sk_live_` 前缀**，后端不会自动补）：启动时幂等写入 `simpleshop_agent_api_key`，库里只留摘要。**不填也能正常启动**，只是智能体接口一律 401，商城不受影响。生成方式见 `.env.example`。
- 阶段五再加两个变量：`PUBLIC_BASE_URL`（出站绝对 URL 前缀，云端填 `http://<EIP>`；留空则出站给相对路径，只适合本地）与 `AGENT_MERCHANT_NAME`（发现文档里的商城名称）。换了 EIP 记得同步改这里与平台登记页。
- **v2.0.3 手机验证码**：不填新变量也能启动（默认随机 6 位、10 分钟有效、60 秒重发间隔、单码最多 5 次尝试）。验证码只打印到后端容器日志，部署后在宿主机执行 `docker compose logs -f backend` 查看并人工发送；接口响应不含明文。可选调优变量已透传：`PHONE_CODE_TTL`、`PHONE_CODE_RESEND_INTERVAL`、`PHONE_CODE_MAX_ATTEMPTS`、`RATE_LIMIT_PHONE_CODE_SEND`、`RATE_LIMIT_PHONE_CODE_VERIFY`。**生产不要设置 `PHONE_CODE_FIXED_CODE`**（仅自动化测试；两份 compose 都不声明它）。

## 阶段五接入自检（公网）

部署后按顺序跑一遍，全绿才算入口收口完成。`<EIP>` 换成实际公网地址，`$KEY` 是登记到平台的 `sk_live_...`。

```bash
# 1. 发现文档：公开可达，JSON 200，端点地址是公网绝对地址
curl -i http://<EIP>/.well-known/acp.json

# 2. 智能体路径默认受保护：无密钥返回协议 401，而不是 HTML
curl -i http://<EIP>/api/agent/carts/cart_probe

# 3. 带密钥与版本头：探活端点可达
curl -i -H "Authorization: Bearer $KEY" -H "API-Version: 2026-11-19" \
     http://<EIP>/api/agent/health

# 4. 缺版本头：400 + INVALID_PARAMS（param 指向 API-Version）
curl -i -H "Authorization: Bearer $KEY" http://<EIP>/api/agent/health

# 5. 存量商城不受影响：首页与商品页仍是 HTML 200
curl -i http://<EIP>/goods
```

判据：第 1 条能直接看到 `endpoints` 里四个公网 URL；第 2 条是 JSON 而不是 `<!DOCTYPE html>`；第 3 条 `{"status":"ok"}`；第 4 条 400；第 5 条 HTML。

> `/api/agent/feed`、`/api/agent/carts`、`/api/agent/checkout_sessions` 均已落地真实控制器（v2.0.0–v2.0.3）；带密钥访问未定义路径或方法仍应得到 JSON 错误而不是 HTML——只要不是 HTML 就说明 `/api/agent/**` 已正确反代到后端。v2.0.3 的验证码打印在后端容器日志（`docker compose logs backend`），人工查看发送；`PHONE_CODE_FIXED_CODE` 仅自动化测试使用，部署不要设置。

## 平台「测试连接」返回 HTTP 400 时

验收期间 `/api/agent/feed` 返回 400 会在**后端容器控制台**额外打一行 WARN，前缀为 `agent feed 400 diagnostic:`。它由 `AgentFeedDiagnosticFilter` 在最外层按最终响应状态统一记录，覆盖版本头、参数解析与异常翻译等所有 400 分支，不改响应。平台点一次「测试连接」后，在部署机执行：

```bash
cd deploy   # 云端部署改为 deploy-cloud
docker compose logs --since 10m backend | grep 'agent feed 400 diagnostic:'
```

这行包含 `requestId`、方法、URI、原始查询串、请求头（`Authorization` / `Cookie` 等敏感头只留名字，值打码）、请求的 Content-Type/Length、响应 Content-Type 与后端错误 JSON。优先看：

- `query=`：有没有平台实际发出的 `page` / `size`，值是否为空、非整数或越界；
- `headers=` 中的 `API-Version=`：缺失会显示为没有这个键；值不是 `2026-11-19` 会被判为不支持；
- `responseBody=` 中的 `code` / `message` / `param`：直接指出后端哪一步拒绝（例如 `param="$.headers.API-Version"` 或 `param="size"`）。

如果一条都没有，说明该 400 不是后端产生的或没有到达后端，先确认登记地址确实是 `…/api/agent/feed`，再看 `docker compose logs frontend` 中的 nginx 访问记录。日志里的值是外部输入，可能被截断，不要把整行原样贴进公开群。

这行是**临时排障日志**；定位后删除 `AgentFeedDiagnosticFilter` 与 `AgentWebConfig` 中它的注册即可，避免长期把请求参数留在生产控制台。

## 构建与发布

`deploy/frontend/Dockerfile` 用仓库根上下文（`context: ..`）一次产出买家 `/` 与卖家 `/seller/`。发布时两个镜像必须使用同一个 tag：

```bash
cd deploy
docker compose build --pull

REG=registry.cn-hangzhou.aliyuncs.com/<命名空间>
TAG=v2.0.3
docker tag simple-shop-backend:latest  $REG/simple-shop-backend:$TAG
docker tag simple-shop-frontend:latest $REG/simple-shop-frontend:$TAG
docker push --platform linux/amd64 $REG/simple-shop-backend:$TAG
docker push --platform linux/amd64 $REG/simple-shop-frontend:$TAG
```

- **`--platform linux/amd64` 不能省**：Buildx 新版会在镜像后挂 OCI 证明清单，ACR 会拒收。
- 推送后在 `deploy-cloud/.env` 里把 `BACKEND_IMAGE` 与 `FRONTEND_IMAGE` 同时改成这个 tag；只换一个会出现前后端契约错版。
- 卖家端不再维护独立 Dockerfile/nginx.conf，正式部署只用组合镜像；本地看卖家页面用 `pnpm --filter simple-shop-seller-frontend preview`。

## 升级与回滚

- **数据库按阶段重建**：旧数据卷不能跨阶段复用。先备份，再 `docker compose down -v`（或换项目名/卷名）后首次启动。**`down -v` 会删数据，执行前必须与人类确认。**
- **v2.0.3 的 V10 对手机号建唯一键**：脚本会先去掉历史手机号里的短横，若旧库仍存在同一手机号的多条买家账号，迁移会因 `uk_buyer_phone` 冲突失败（不会静默删号）。先备份并清理/合并重复账号，或按上一行重建数据库；干净库无此问题，Flyway 会自动追加 V10 并建验证码表（25 张表）。
- **v2.1.0 的 V11 删除旧 `platform-agent` 买家种子及默认地址**：新订单只挂按手机号定位/隐式创建的真实买家账号，遗留种子已无业务作用，还会占用占位手机号 `00000000000` 导致平台测试请求被误认成旧账号。本部署确认没有历史引用后可迁移；外键仍为 RESTRICT，若别的库有旧订单等引用，V11 会明确失败而不是静默删除，需先核对数据。
- **v1.6.1 → v1.8.0 不需要重建库**：V6 只新增 `simpleshop_session` 与 `simpleshop_agent_api_key` 两张表；V7 只新增表与可空列；V8 原地把 `goods` 改名 `goods_spu`、复制出 `goods_sku` 并改指引用。Flyway 启动时自动追加。下面这条「按 V4 重建」只属于阶段四那一次升级。
- 阶段四要求按 V4 重建：V4 给订单加的是 `NOT NULL` 无默认值的收货快照列，**订单表必须为空**才能执行；旧库会启动失败，不要关 Flyway 校验硬绕。
- 云端升级/回滚要**同时**改 `BACKEND_IMAGE` 与 `FRONTEND_IMAGE`，只换一个会出现前后端契约错版。

## 构建约定

- 基础镜像统一用 Docker Hub 官方源；不要再引入 `IMAGE_PREFIX` / `REGISTRY` 前缀机制。构建网络受限时配置 Docker 代理，而不是改镜像名前缀。
- **构建必须带 `--pull`**（`docker compose build --pull`）。JDK 用 `eclipse-temurin:21-jre`、nginx 用 `nginx:1.30-alpine`，都是分支滚动 tag；不加 `--pull` 会复用缓存层，继续跑带 CVE-2026-114938 的 21.0.13。发布前用 `docker run --rm --entrypoint java <镜像> -version` 复核（期望 ≥ 21.0.13.1+2），结果记进交付说明。版本现状、推送参数与升级口径见[阶段四 安装与部署手册](../simple-shop-doc/阶段四/阶段四-安装与部署手册.md) §3 与 §11；v2.0.3 只改业务与新增 V10 迁移，构建与推送口径不变。
- 前端唯一锁文件是根 `pnpm-lock.yaml`，镜像用 `--frozen-lockfile` 安装；改了任何 `package.json` 后必须先在仓库根 `pnpm install` 并提交锁文件，否则镜像构建会在安装阶段失败。
- 后端运行阶段的 apt 层是「基础镜像已带 curl 就跳过，缺失才安装」，不要改回无条件 `apt-get update`。
- 前端镜像由 `deploy/frontend/Dockerfile` 用仓库根上下文构建，同时产出买家 `/` 与卖家 `/seller/` 两个产物；卖家工程只保留 `pnpm preview`，不再有独立 Dockerfile/nginx.conf。

## 单副本限制

会话已落库（`simpleshop_session`，v1.7.0 起），重启不会掉线；但**限流窗口与订单编号仍在上游进程内**，所以 **backend 不能多副本或走负载均衡**。要让 backend 横向扩展，先换掉这两处，不要按「无状态服务」去改。
