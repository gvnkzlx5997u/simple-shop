# 阶段四 安装与部署手册

> **文档性质**：从零部署与运维的**唯一口径**。
> **适用版本**：`v1.6.0-mockpay`（Mock 版）、`v1.6.1-alipay`（支付宝沙箱版）。
> **读者**：负责部署的人。默认你**不是**原开发者，也不需要读源码。
> **关联文档**：《契约交接》（接口口径）、《阶段四 D2 支付宝沙箱任务清单》（决策与任务）、《支付包设计》（退款语义）。

---

## 0. 十分钟版

如果你只想知道「要做什么」，看这一节；细节都在后面。

```bash
# 构建机（能访问 Docker Hub）
docker login --username=<账号> registry.cn-hangzhou.aliyuncs.com
docker compose build --pull
docker push --platform linux/amd64 <REG>/simple-shop-backend:v1.6.1-alipay
docker push --platform linux/amd64 <REG>/simple-shop-frontend:v1.6.1-alipay

# 服务器（/opt/simple-shop 下，三样文件已就位）
cd /opt/simple-shop && mkdir -p backups
docker compose pull && docker compose up -d
docker compose ps                                   # 三个容器 running，mysql healthy
docker compose logs backend | grep -i flyway        # 期望 to version "5"
curl -i http://<EIP>/api/public/health              # 期望 200 + {"code":0,...}
```

三条硬约束，违反任意一条都会卡住：

1. **服务器不构建**，只 `pull`；服务器也**访问不到 Docker Hub**，所有镜像（含 mysql）都要先进 ACR。
2. **推送必须带 `--platform linux/amd64`**，否则 ACR 直接拒收。
3. **`.env` 里四项必填**：`MYSQL_ROOT_PASSWORD`、`DB_PASSWORD`、`BACKEND_IMAGE`、`FRONTEND_IMAGE`；缺一个 `docker compose` 会当场报错，不会静默用默认值。`MYSQL_IMAGE` 事实上也必填——服务器拉不到 Docker Hub。

---

## 1. 系统边界与拓扑

```text
                公网 80（唯一对外端口）
                        │
                  ┌─────▼─────┐
                  │  frontend │  nginx：静态 SPA + 反向代理
                  └─────┬─────┘
          /api/  /media/ │（只有这两个前缀会转给后端）
                  ┌─────▼─────┐        ┌───────────┐
                  │  backend  │───────▶│   mysql   │
                  └─────┬─────┘  3306  └─────┬─────┘
                        │                    │
              backend-images          simple-shop_mysql-data
              backend-logs
```

| 容器 | 对外端口 | 说明 |
| --- | --- | --- |
| `frontend` | `80:80` | 买家 SPA 在 `/`，卖家 SPA 在 `/seller/`；`/api/`、`/media/` 反代到 backend |
| `backend` | 不映射 | Spring Boot（war，可执行），`appuser` uid 10001，非 root |
| `mysql` | 不映射 | MySQL 8.0，`utf8mb4_unicode_ci`，`TZ=UTC` |

**数据只有三个卷**，容器可以随便删，卷不能：

| 卷 | 内容 | 丢了会怎样 |
| --- | --- | --- |
| `simple-shop_mysql-data` | 全部业务数据 | 不可恢复，只能靠备份 |
| `simple-shop_backend-images` | 商品图、描述媒体、售后凭证 | 页面图全裂，订单里的快照 URL 失效 |
| `simple-shop_backend-logs` | 审计日志（保留 90 天） | 只是查不到历史操作 |

> nginx 只代理 `/api/` 与 `/media/`。所以 **`/v3/api-docs`、`/swagger-ui/**` 在公网打不开是正常的**，会落进 SPA 兜底返回页面 HTML——这不是故障。要排障就进容器问后端：
> `docker compose exec backend curl -s http://127.0.0.1:8080/v3/api-docs | head -c 300`

---

## 2. 服务器准备

### 2.1 规格

| 项 | 建议 | 说明 |
| --- | --- | --- |
| CPU/内存 | 2C4G 起 | 2C2G 能跑，但必须加 swap（§2.6），且**绝不能在机器上构建** |
| 系统盘 | 40G 起 | backend 574MB + frontend 74MB + mysql 1.1GB + 数据与备份 |
| 带宽 | 1~3Mbps | 课程项目够用；`/media` 走公网 |

```bash
cat /etc/os-release        # 后面安装命令分 CentOS 系与 Debian 系两条
```

### 2.2 安全组（云控制台）

| 方向 | 端口 | 来源 | 说明 |
| --- | --- | --- | --- |
| 入方向 | 22 | 你的出口 IP/32 | SSH，尽量别开 0.0.0.0/0 |
| 入方向 | 80 | 0.0.0.0/0 | 唯一对外端口 |
| 入方向 | 3306 / 8080 | **不要开** | 编排里本来就不映射，别为「临时调试」去开 |

出方向保持默认全通（拉镜像、NTP 都要用）。

### 2.3 系统防火墙

```bash
systemctl is-active firewalld 2>/dev/null; ufw status 2>/dev/null
```

若在跑，放行 22 与 80。**不要**直接 `systemctl stop firewalld` 了事——两层防护只留一层时，至少保证剩下那层完整。

### 2.4 时间同步（支付相关，必做）

验签对时间偏移敏感。机器时钟漂了会报「签名错误」，而你会以为是密钥不对。

```bash
timedatectl                        # 看 System clock synchronized: yes
sudo timedatectl set-ntp true      # 未同步时启用
```

容器内固定 `TZ=UTC`，宿主机时区不用改，**只要时钟准**。

### 2.5 Docker 与 Compose

需要 Docker 23+（BuildKit）与 Compose v2。国内直连 Docker 官方源很慢，走阿里云镜像站。

**CentOS / Alibaba Cloud Linux**

```bash
sudo dnf install -y dnf-plugins-core
sudo dnf config-manager --add-repo https://mirrors.aliyun.com/docker-ce/linux/centos/docker-ce.repo
sudo sed -i 's|download.docker.com|mirrors.aliyun.com/docker-ce|g' /etc/yum.repos.d/docker-ce.repo
sudo dnf install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
```

**Ubuntu / Debian**

```bash
sudo apt-get update && sudo apt-get install -y ca-certificates curl
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://mirrors.aliyun.com/docker-ce/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
https://mirrors.aliyun.com/docker-ce/linux/ubuntu $(. /etc/os-release && echo $VERSION_CODENAME) stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list
sudo apt-get update && sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
```

校验：

```bash
docker version --format '{{.Server.Version}}'
docker compose version
```

> 当前用户不在 `docker` 组时，要么 `sudo usermod -aG docker $USER` 后重新登录，要么全文加 `sudo`。别长期用 root 运维。

### 2.6 swap（2C2G 必做，4G 建议做）

内存不足时 Spring Boot 或 MySQL 会被 OOM killer 杀掉，由 `restart: unless-stopped` 反复拉起——现象很像「应用自己崩了」。

```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
free -h
```

### 2.7 目录约定

```bash
sudo mkdir -p /opt/simple-shop && sudo chown $USER:$USER /opt/simple-shop
```

服务器上只需要三样文件（下节），**不要把整个仓库 clone 上去**。

---

## 3. 镜像：构建、推送、获取

### 3.1 为什么服务器只 pull

服务器不装 JDK、不装 Node、不跑 Maven。构建发生在你的机器上（或 CI），产物是镜像。这样「部署」只剩一件事：把已经验证过的镜像搬过去。

### 3.2 ACR 准备（一次性）

1. 容器镜像服务 → 创建**个人版**实例 → 命名空间（记作 `<NS>`）。
2. 在该命名空间下建三个仓库：`simple-shop-backend`、`simple-shop-frontend`、`mysql`。
   > **仓库必须先建**。否则 push 报 `denied: requested access to the resource is denied`——看着像权限问题，其实是仓库不存在。
3. 构建机 `docker login --username=<阿里云账号> registry.cn-hangzhou.aliyuncs.com`。

### 3.3 构建

在**构建机**的仓库根目录：

```bash
cd deploy
docker compose build --pull          # --pull 必须带，原因见 §11 的 CVE 说明
```

产物：

| 镜像 | 大小 | 说明 |
| --- | --- | --- |
| `simple-shop-backend` | ~574MB | 三阶段构建，`eclipse-temurin:21-jre` 运行时，`appuser` |
| `simple-shop-frontend` | ~74MB | `nginx:1.30-alpine`，含买家与卖家两套 SPA |

### 3.4 推送（两处必须照抄）

```bash
REG=registry.cn-hangzhou.aliyuncs.com/<NS>
TAG=v1.6.1-alipay                     # 见 §3.6 的命名规范

docker tag simple-shop-backend:latest  $REG/simple-shop-backend:$TAG
docker tag simple-shop-frontend:latest $REG/simple-shop-frontend:$TAG

docker push --platform linux/amd64 $REG/simple-shop-backend:$TAG
docker push --platform linux/amd64 $REG/simple-shop-frontend:$TAG
```

- **`--platform linux/amd64` 不能省**。本机是 ARM（Apple Silicon）或 Buildx 新版会在镜像后挂一层 OCI 证明清单，ACR 直接拒收：
  `unknown manifest class for application/vnd.oci.empty.v1+json`。详见 §9 第 2 条。
- 两个镜像**必须同版本**。只换后端会出现前后端契约错版。

### 3.5 官方镜像也要进 ACR

服务器**访问不到 Docker Hub**，`mysql:8.0` 也一样。在构建机上搬一次：

```bash
docker pull --platform linux/amd64 mysql:8.0
docker tag mysql:8.0 $REG/mysql:8.0
docker push --platform linux/amd64 $REG/mysql:8.0
```

然后 `.env` 里写 `MYSQL_IMAGE=$REG/mysql:8.0`。同地域可用 `registry-vpc.cn-hangzhou.aliyuncs.com` 走内网，更快也更稳。

### 3.6 tag 规范

`v<版本>-<用途>`，每个**可回滚节点**一个不可变 tag：

| tag | 含义 |
| --- | --- |
| `v1.6.0-mockpay` | D1 基线：四渠道全 Mock |
| `v1.6.1-alipay` | D2：支付宝沙箱真实支付与退款 |

不要用 `latest` 覆盖——回滚能力全靠这些 tag。

---

## 4. 首次部署

### 4.1 上传三样

```text
/opt/simple-shop/
├── docker-compose.yml           # 来自 deploy-cloud/
├── mysql/init/01-database.sql   # 建库与排序规则
└── .env                         # 不入库，权限 600
```

`deploy-cloud/docker-compose.yml` 里没有 `build:`，全部走镜像。

### 4.2 写 .env

```bash
cd /opt/simple-shop
cp /path/to/.env.example .env
sed -i "s|^MYSQL_ROOT_PASSWORD=.*|MYSQL_ROOT_PASSWORD=$(openssl rand -base64 24)|" .env
sed -i "s|^DB_PASSWORD=.*|DB_PASSWORD=$(openssl rand -base64 24)|" .env
# 再手工改镜像地址，或用 sed 替换占位符
chmod 600 .env
```

完整变量见 §10。四条注意：

- `DB_USERNAME` 保持 `simpleshop`（最小权限账号），口令与 root 口令**必须不同**。
- **改了 `.env` 要 `docker compose up -d` 重建容器**，`docker compose restart` 不会重新加载环境变量。
- 用 Windows 编辑器改过 `.env` 会带 `\r`。用 `cat -A .env | grep -n '\^M'` 检查，有就 `sed -i 's/\r$//' .env`。
- `.env` 备份到密码管理器，不要进仓库。

### 4.3 启动

```bash
docker compose pull
docker compose up -d
docker compose ps        # 三个容器 running；mysql 显示 healthy
```

首次启动 MySQL 要初始化数据目录（30~60 秒），backend 会等 `mysql: healthy` 才开始，Spring Boot 冷启动再 30~60 秒。

### 4.4 启动校验（四条都要过）

```bash
# 1) 迁移跑完没（版本号随发布变化：D1 是 4，D2 是 5）
docker compose logs backend | grep -i flyway
#    期望：Migrating schema `simple_shop` to version "5" / Successfully applied

# 2) 容器内自检（不受安全组影响）
docker compose exec backend curl -fsS http://127.0.0.1:8080/api/public/health

# 3) 公网链路
curl -i http://<EIP>/api/public/health        # 200 + {"code":0,...}
curl -I http://<EIP>/                         # 200 + content-type: text/html

# 4) 浏览器打开 http://<EIP>/ 与 http://<EIP>/seller/，各刷新一次子路由（验证 history 回退）
```

### 4.5 启动失败对照

| 现象 | 大概率原因 | 处理 |
| --- | --- | --- |
| `docker compose` 报 `required variable ... is missing a value` | `.env` 缺必填项 | 补齐 `MYSQL_ROOT_PASSWORD` / `DB_PASSWORD` / `*_IMAGE` |
| backend 反复 `Restarting`，日志 `Communications link failure` | mysql 没起来 / 口令不一致 | `docker compose logs mysql`；确认 `.env` 的 `DB_PASSWORD` |
| backend 启动即退，`FlywayValidateException` 或 `Schema-validation` | 复用了旧数据卷，或 V4 在非空库上执行 | 备份后重建数据卷（§6.6 红线），**不要**关掉 Flyway 校验硬绕 |
| `exec format error` | 镜像架构不对 | 用 `--platform linux/amd64` 重新构建推送 |
| 容器反复被杀，`docker inspect` 显示 `OOMKilled` | 内存不足 | 加 swap（§2.6）；确认没在服务器上构建 |
| 公网打不开但容器内 curl 正常 | 安全组 / 系统防火墙 | 回查 §2.2、§2.3 |
| `UnsatisfiedDependencyException ... AlipaySandboxGateway` | `ALIPAY_ENABLED=true` 但配置没配齐 | 看最底层 `Caused by`：会一次列全缺哪些环境变量 |

---

## 5. 支付宝沙箱接入（`v1.6.1-alipay`）

### 5.1 沙箱侧要准备什么

| 项 | 是否需要 | 说明 |
| --- | --- | --- |
| 电脑网站支付能力 | 需要 | 沙箱应用默认可用；正式环境要单独签约 |
| 应用私钥 / **支付宝公钥** | 需要 | 见 §5.2，这两把最容易填反 |
| `notify_url`（接口参数） | 需要 | 收单类产品走接口参数传异步地址 |
| **消息服务 / 消息订阅** | **不需要** | 那是「应用网关 + From 蚂蚁消息」类产品用的（转账、分账），收单交易不涉及 |
| 退款结果通知 | 不需要 | `alipay.trade.refund` 同步返回结果 |

> 控制台上的两个框——**应用网关地址**与**授权回调地址**——对收单交易**都不生效**。填了也不会让通知发出来，别在那儿找问题。

### 5.2 取密钥（本手册里最容易出错的一步）

1. 开放平台 → 沙箱应用 → 开发设置 → 接口加签方式（密钥/证书）→ 密钥。
2. 用密钥工具生成 RSA2 密钥对：得到**应用私钥**与**应用公钥**。
3. 把**应用公钥**上传到平台，平台会给你**支付宝公钥**。

⚠️ **沙箱页面在 100% 缩放下，最下方的「支付宝公钥」会被遮住，必须往下滚动才能看到。** 只看到「应用公钥」就以为拿到了，是很常见的错误，表现为：

- 支付能正常唤起（签名只用应用私钥，跟公钥无关）；
- 支付完成后**订单停在待支付**，日志里是 `alipay notify rejected: invalid signature`。

两个公钥的区分办法：配置值的前 24 个字符与沙箱页面「支付宝公钥」一致，而不是「应用公钥」。

### 5.3 环境变量

```bash
ALIPAY_ENABLED=true
ALIPAY_APP_ID=2021xxxxxxxxxxxx
ALIPAY_PRIVATE_KEY=MIIEv...            # 应用私钥，PKCS8 单行 base64
ALIPAY_PUBLIC_KEY=MIIBIjANBgkq...      # 支付宝公钥，不是应用公钥
ALIPAY_NOTIFY_URL=http://<EIP>/api/payments/alipay/notify
ALIPAY_RETURN_URL_BASE=http://<EIP>/orders
# ALIPAY_GATEWAY_URL 默认就是沙箱网关，不用填
# ALIPAY_SIGN_TYPE 默认 RSA2，不用填
```

- 密钥必须**单行**（`.env` 不支持多行）。带 PEM 头也能解析，但换行会破坏 `.env` 的解析。
- 值不要有多余空格/引号；`docker compose exec backend env | grep ALIPAY` 看实际生效值。
- 缺任何一项后端**启动即失败**，且会一次列出全部缺失项——这是有意的，不静默降级成 Mock。

### 5.4 两个地址的约定

| 地址 | 值 | 谁用 |
| --- | --- | --- |
| `notify_url` | `http://<EIP>/api/payments/alipay/notify` | 支付宝服务器 POST 通知（纯文本 `success`/`failure`） |
| `return_url` | `{ALIPAY_RETURN_URL_BASE}/{orderId}?returned=1`，如 `http://<EIP>/orders/Oa0aea51...?returned=1` | 买家浏览器回跳，前端据此轮询结果 |

`notify_url` 三条硬要求：公网可达、**不能带自定义查询参数**、必须能接收 POST。`return_url` 是页面跳转，带参数没问题。

### 5.5 接入自检（三步）

```bash
# 1) 端点存在且不需要令牌：期望 200 + 纯文本 failure
curl -i -X POST http://<EIP>/api/payments/alipay/notify -d 'test=1'

# 2) 启动日志里两个地址对不对
docker compose logs backend | grep -E "alipay notify url|alipay sandbox gateway enabled"

# 3) 端到端：下一笔 0.01 元订单，点支付宝付款
```

第 1 条返回 `404 + JSON` 说明镜像里没有该端点（版本太旧）；返回 HTML 说明请求被 nginx 的 SPA 兜底接走了。

### 5.6 支付与退款验收

| # | 操作 | 期望 |
| --- | --- | --- |
| 1 | 支付宝付款 0.01 元 | 跳回 `/orders/{id}?returned=1`，前端「确认中」几秒后转「已支付」 |
| 2 | `docker compose logs backend \| grep "alipay notify accepted"` | 有一条带真实订单号的记录 |
| 3 | 取消这笔已支付订单 | 订单转已取消；退款流水一行、`status=SUCCEEDED`、带渠道退款单号 |
| 4 | 沙箱商家账单 | 能看到这笔退款（**这一步才算真退**） |
| 5 | 售后「仅退款」 | 流水一行 `AFTERSALE`，金额=订单项金额；订单「已退款」只增一次 |
| 6 | 同一订单项再申请退款 | 81004 拒绝，流水仍只有一条 |

第 4 条别省。我们记了 `SUCCEEDED` 只证明「接口受理成功」，钱到没到只有渠道账单说了算。

---

## 6. 日常运维

### 6.1 日志在哪

| 日志 | 位置 | 保留 |
| --- | --- | --- |
| 容器 stdout | `docker compose logs -f backend` | `json-file`，10MB × 3 个文件 |
| 审计日志 | `backend-logs` 卷（容器内 `/var/log/simple-shop/audit.log`） | 90 天，总量上限 1GB |
| MySQL 慢查询/错误 | `docker compose logs mysql` | 同上 |

审计只记**有业务后果**的动作：账号、商品与类别、订单状态流转、支付与退款、售后。加购、收藏、改物流这类高频动作不记——它们会把真正要查的事件淹掉。

### 6.2 备份与恢复

```bash
cd /opt/simple-shop && mkdir -p backups      # 目录必须先建，否则重定向直接失败

docker compose exec -T mysql sh -c \
  'exec mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers simple_shop' \
  | gzip > "backups/simple_shop_$(date +%F).sql.gz"

docker compose exec -T backend tar czf - -C /app/data/images . \
  > "backups/images_$(date +%F).tar.gz"

ls -lh backups/                              # 0 字节说明管道里某一步失败了
```

三个坑：

- `backups/` 必须先建。`> backups/xxx` 的重定向由 shell 完成，目录不存在时命令根本没启动，报错只有一句 `No such file or directory`。
- **不要用 `docker run ... alpine` 备份媒体**。服务器拉不到 Docker Hub，会卡在 `Unable to find image`。后端容器就挂着那个卷，镜像里也有 tar/gzip。
- `tar czf -` 已经压缩，**不要再接 `| gzip`**，否则得到二次压缩文件（后缀对、解不开）。

恢复：

```bash
cd /opt/simple-shop
docker compose stop backend

gunzip -c "backups/simple_shop_2026-11-29.sql.gz" \
  | docker compose exec -T mysql sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" simple_shop'
docker compose exec -T backend tar xzf - -C /app/data/images < "backups/images_2026-11-29.tar.gz"

docker compose start backend
```

`mysqldump` 默认带 `DROP TABLE IF EXISTS`，覆盖已有库是安全的；但别边跑边恢复——`flyway_schema_history` 也在 dump 里，恢复一半失败会留下版本号对不上的库。

### 6.3 升级

```bash
cd /opt/simple-shop
# 改 .env 里的两个镜像 tag
docker compose pull && docker compose up -d
docker compose logs backend | grep -i flyway     # 确认迁移版本
```

### 6.4 回滚

```bash
sed -i 's|:v1.6.1-alipay$|:v1.6.0-mockpay|' .env     # 或手工改两个 IMAGE
docker compose pull && docker compose up -d
```

**迁移不会跟着回滚**。V5 是纯增量（新列可空/有默认值），老代码照常读写，所以 D2 → D1 可以安全回退；但 V4 → 更早版本需要重建数据卷。

### 6.5 数据库迁移策略

| 版本 | 性质 | 回滚方式 |
| --- | --- | --- |
| V1–V3 | 建表与种子 | — |
| V4 | 阶段四新表（订单扩展、地址、售后、退款流水） | **要求空库**；已有数据时只能备份后重建卷 |
| V5 | 退款流水加 `status`/`gateway_refund_no`/`ref_id`，唯一键换维度 | 纯增量，镜像回滚无需动库 |

> V5 有一处顺序要求：V4 的外键借用了 `uk_payment_refund_order_reason` 作为索引，所以 V5 先加普通索引 `idx_payment_refund_order` 再删旧唯一键，否则报 `Cannot drop index needed in a foreign key constraint`。

### 6.6 红线

- `docker compose down -v` **会删数据卷**。执行前先备份，并确认卷名（`docker volume ls` 看 `simple-shop_` 前缀）。
- Flyway 校验失败时不要改 `ddl-auto`、不要关校验，按 §4.5 处理。
- 不要给 backend 起第二个副本：会话、限流、订单号都在进程内。
- 容器重启会掉全部登录态，这是已接受的设计。

---

## 7. 冒烟清单

不必在公网重跑 142 条 E2E，人工走一遍主链即可。**每条都要在真实浏览器里点**——相对路径、history 回退、`/media` 绝对地址这类问题只有真跑才暴露。

| # | 操作 | 期望 |
| --- | --- | --- |
| 1 | 买家注册 + 登录 | 拿到 token，刷新不掉登录 |
| 2 | 卖家登录 `seller` | 能进 `/seller/`，改掉初始口令后仍可登录 |
| 3 | 卖家发布商品（主图 + 图集 + 描述图） | 图片能显示（验证 `backend-images` 卷与 `/media` 代理） |
| 4 | 买家浏览 → 加购 → 下单 | 订单待支付，金额正确 |
| 5 | 四个渠道各支付一次 | 全部成功；`payment_channel` 与 `paid_at` 落库 |
| 6 | 取消一笔已支付订单 | 订单已取消，退款流水一条、金额=订单总额 |
| 7 | 卖家确认 → 备货 → 发货（多行单号） | 状态按序前进，物流可回显 |
| 8 | 买家确认收货 | 交易完成，库存按明细扣减；扣到 0 自动下架 |
| 9 | 对已完成订单申请售后（含凭证图） | 凭证图可查看；卖家「退货并退款」后金额按行写入 |
| 10 | 刷新 `/seller/orders`、`/orders/123` | 不 404（history 回退生效） |
| 11 | 连续登错密码若干次 | 限流生效（50001），不是 500 |
| 12 | 上传 >25MB 文件 | 得到业务错误码，不是 nginx 413 |
| 13 | 重启一次 `docker compose restart` | 账号、商品、订单、图片都还在（证明三个卷生效） |

第 12 条要复验：nginx 的 `client_max_body_size 25m` 与后端 multipart 上限是对齐的，换 nginx 版本后必查。

---

## 8. 安全收口（公网暴露前）

| 项 | 动作 |
| --- | --- |
| 种子卖家口令 | 首次登录即改，`seller` 是公开的初始账号 |
| Swagger | 交付前 `SPRINGDOC_ENABLED=false`（编排默认已关） |
| 限流 | 保持 `RATE_LIMIT_ENABLED=true`，别靠调大阈值绕过 |
| `.env` | `chmod 600`；口令用 `openssl rand -base64 24`；不进仓库、不进镜像 |
| SSH | 优先密钥；22 端口限定来源 IP |
| 容器用户 | backend 已是 `appuser`（uid 10001），不要改成 root |
| 磁盘 | 定期 `df -h`；`docker system prune` 只清 dangling，别加 `-a` 误删基线镜像 |

---

## 9. 踩坑索引

按「看到什么 → 其实是什么 → 怎么修」组织。这条目录是本文档最该先查的部分。

| # | 现象 | 真正原因 | 处置 |
| --- | --- | --- | --- |
| 1 | `Get https://registry-1.docker.io/v2/: Client.Timeout` | 服务器访问不到 Docker Hub | 所有镜像（含 mysql）先进 ACR，服务器只 pull；见 §3.5 |
| 2 | push 报 `unknown manifest class for application/vnd.oci.empty.v1+json` | Buildx 给本地构建的镜像挂了 OCI 证明清单，ACR 不认 | push 加 `--platform linux/amd64`；或 `BUILDX_NO_DEFAULT_ATTESTATIONS=1` |
| 3 | `Unable to find image 'alpine:latest' locally` | 同上，拉不到 Docker Hub | 别用临时容器做备份，改用 `docker compose exec backend` |
| 4 | 忘了填镜像变量，却部署上了旧版本 | 编排里原来有默认 tag | 已是必填 `${BACKEND_IMAGE:?...}`，缺了直接报错 |
| 5 | 公网打不开 Swagger | nginx 只代理 `/api` 与 `/media` | 正常现象；进容器 `curl 127.0.0.1:8080/v3/api-docs` |
| 6 | 后台备份报 `backups/...: No such file or directory` | 目录不存在，重定向先失败 | `mkdir -p backups`；见 §6.2 |
| 7 | 备份文件后缀是 .gz 但解不开 | `tar czf - \| gzip` 二次压缩 | 只保留一次压缩 |
| 8 | 改了 `.env` 但行为没变 | `docker compose restart` 不重载环境变量 | 用 `docker compose up -d` 重建容器 |
| 9 | 环境变量看着对，值里却有 `\r` 或尾部空格 | Windows 编辑器/复制粘贴 | `cat -A .env` 查 `^M`；`sed -i 's/\r$//'` |
| 10 | 启动报 `UnsatisfiedDependencyException ... AlipaySandboxGateway` | `ALIPAY_ENABLED=true` 但变量没配齐 | 看最底层 `Caused by`，会一次列全缺哪些键 |
| 11 | 支付能唤起，付完订单仍待支付 | `ALIPAY_PUBLIC_KEY` 填成了**应用公钥** | 换成支付宝公钥；见 §5.2 |
| 12 | 以为在开放平台配了「应用网关」就会收到通知 | 该字段只对 From 蚂蚁消息类产品生效 | 收单交易只认接口参数 `notify_url` |
| 13 | 同一订单反复试，通知一直不来 | `out_trade_no` 相同的交易沿用**首次创建**时的 notify_url | 用一笔全新订单测 |
| 14 | 退款记了 `SUCCEEDED`，但账单里看不到 | 接口只表示「受理成功」；异步到账看 `fund_change` | 日志里找 `fund_change=N`；以渠道账单为准 |
| 15 | `exec format error` | 镜像架构与服务器不符 | `--platform linux/amd64` 重新构建 |
| 16 | 容器反复重启，`OOMKilled` | 内存不足 | 加 swap；别在服务器上构建 |
| 17 | Flyway 报 `Cannot drop index needed in a foreign key constraint` | V4 外键借用了唯一键做索引 | V5 先加普通索引再删；见 §6.5 |

---

## 10. 环境变量全表

| 变量 | 默认 | 必填 | 说明 |
| --- | --- | --- | --- |
| `MYSQL_ROOT_PASSWORD` | — | ✅ | MySQL root 口令，仅初始化与备份用 |
| `DB_USERNAME` | `simpleshop` | | 应用账号，最小权限 |
| `DB_PASSWORD` | — | ✅ | 应用账号口令，**必须与 root 不同** |
| `BACKEND_IMAGE` | — | ✅ | 后端镜像完整地址（含 tag） |
| `FRONTEND_IMAGE` | — | ✅ | 前端镜像完整地址（含 tag） |
| `MYSQL_IMAGE` | `mysql:8.0` | | 服务器拉不到 Docker Hub，务必填 ACR 地址 |
| `ALIPAY_ENABLED` | `false` | | 开启后支付宝走沙箱，其余三渠道仍 Mock |
| `ALIPAY_APP_ID` | 空 | 开启时✅ | 沙箱 AppID |
| `ALIPAY_PRIVATE_KEY` | 空 | 开启时✅ | 应用私钥（PKCS8 单行 base64） |
| `ALIPAY_PUBLIC_KEY` | 空 | 开启时✅ | **支付宝公钥**（X509 单行 base64） |
| `ALIPAY_NOTIFY_URL` | 空 | 开启时✅ | 公网可达、不带自定义查询参数 |
| `ALIPAY_RETURN_URL_BASE` | 空 | 开启时✅ | 回跳前缀，实际拼成 `{base}/{orderId}?returned=1` |
| `ALIPAY_GATEWAY_URL` | 沙箱网关 | | 换生产环境必须改 |
| `ALIPAY_SIGN_TYPE` | `RSA2` | | 只有老应用用 `RSA` |
| `SPRINGDOC_ENABLED` | `false` | | 接口文档开关，排障时临时开 |
| `PAYMENT_MOCK_ENABLED` | `true` | | 关掉且无真实渠道时，支付一律拒绝 |
| `PAYMENT_MOCK_FAIL_CHANNELS` | 空 | | **测试注入用，部署不要设** |
| `RATE_LIMIT_ENABLED` | `true` | | 登录按「账号 + 客户端地址」限流 |
| `JAVA_OPTS` | 空 | | JVM 参数；配 `mem_limit` 时按比例限堆 |

---

## 11. 基础镜像与 CVE

| 组件 | 当前 | 备注 |
| --- | --- | --- |
| JDK | `eclipse-temurin:21-jre` | 需 ≥ 21.0.13.1（CVE-2026-114938，Base64 解码堆越界）。**构建必须 `--pull`**；应急可加 `JAVA_OPTS=-XX:-UseBASE64Intrinsics` |
| nginx | `nginx:1.30-alpine` | 1.27 已 EOL。1.30 默认 HTTP/1.1 + upstream keep-alive，出现偶发 502 先怀疑连接复用 |
| MySQL | `mysql:8.0` | 8.0 已于 2026-04 EOL；迁移 8.4 LTS 列为独立任务，不与首次上云混做 |

验证 JDK 版本不要猜 tag：

```bash
docker run --rm --entrypoint java <backend 镜像> -version
```

---

## 12. 不做的事与遗留

**本期不做**：HTTPS 与证书、域名与备案、CI/CD、监控告警、日志采集、外部托管 MySQL、多副本与负载均衡。

| 遗留任务 | 触发时机 | 说明 |
| --- | --- | --- |
| 退款「主动查询」兜底 | D2 验收后 | 通知丢失时用 `alipay.trade.query` 补偿，生产必需 |
| MySQL 8.4 LTS 迁移 | D2 之后 | 空库重建 + E2E 复跑 |
| 域名 + HTTPS + 备案 | 需要对外演示时 | 备案周期长，提前规划 |
| 备份自动化 | 有真实数据后 | 现在是手工备份，够用但不该长期如此 |
| 监控/告警 | 同上 | 至少要有磁盘与容器重启提醒 |

---

## 附：部署登记表

每次上线填一次，回滚时照着查。下表是 2026-11-29 的 D2 记录，公网地址由维护者填写。

| 项 | 值 |
| --- | --- |
| 公网地址 | `http://<EIP>` |
| 当前后端镜像 | `v1.6.1-alipay` |
| 当前前端镜像 | `v1.6.1-alipay` |
| 数据库迁移版本 | `5` |
| 部署日期 | 2026-11-29 |
| 备份位置 | `/opt/simple-shop/backups/` |
| 上一版（可回滚） | `v1.6.0-mockpay` |

---

**文档结束**
