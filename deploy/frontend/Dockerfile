# =============================================================================
# simple-shop 前端组合镜像（v1.7.2 起：pnpm workspace）
# 构建上下文：仓库根目录（deploy/docker-compose.yml 的 context: ..）
#   · 买家 SPA 构建到 /（createWebHistory 根路径）
#   · 卖家 SPA 构建到 /seller/（vite --base=/seller/）
#   · nginx 同时托管两个 SPA，并把 /api、/media 反代到 backend
#
# 与 npm 时代的区别：依赖只装一次，两个 SPA 共享同一份 pnpm-lock.yaml；
# 契约包（packages/api-contract）作为 workspace 依赖先构建，再构建两个 SPA。
# =============================================================================
FROM node:24-bookworm-slim AS build

# 固定 pnpm 版本，避免镜像里 corepack 是否存在、拉到的版本是否漂移。
# 镜像内走 npmmirror，与仓库根 .npmrc 一致；构建机需能访问该镜像源。
RUN npm i -g pnpm@12.26.0 --registry=https://registry.npmmirror.com --no-audit --no-fund

WORKDIR /repo

# 先只拷清单，依赖层可缓存；源码后置，改页面不会让 pnpm install 重跑。
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml .npmrc ./
COPY packages/api-contract/package.json packages/api-contract/
COPY simple-shop-buyer-frontend/package.json simple-shop-buyer-frontend/
COPY simple-shop-seller-frontend/package.json simple-shop-seller-frontend/
# E2E 只为 workspace 锁文件完整性，不构建、不拷源码。
COPY simple-shop-test-e2e/package.json simple-shop-test-e2e/

RUN pnpm install --frozen-lockfile \
      --filter @simple-shop/api-contract \
      --filter simple-shop-buyer-frontend \
      --filter simple-shop-seller-frontend

COPY packages ./packages
COPY simple-shop-buyer-frontend ./simple-shop-buyer-frontend
COPY simple-shop-seller-frontend ./simple-shop-seller-frontend

RUN pnpm --filter @simple-shop/api-contract build \
 && pnpm --filter simple-shop-buyer-frontend build \
 && pnpm --filter simple-shop-seller-frontend type-check \
 && pnpm --filter simple-shop-seller-frontend exec vite build --base=/seller/

# ---------------------------------------------------------------------------
# 运行阶段：一个 nginx 同时托管 / 与 /seller/
# ---------------------------------------------------------------------------
# 稳定分支 1.30（当前 1.30.6）：1.27 已于 2025 年停止维护，
# 1.28/1.30 修了 SSL 上游注入（CVE-2026-1642）、dav/mp4 缓冲溢出等。
# 构建时加 --pull 才会取到分支内的最新补丁层。
FROM nginx:1.30-alpine

COPY deploy/frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /repo/simple-shop-buyer-frontend/dist /usr/share/nginx/html
COPY --from=build /repo/simple-shop-seller-frontend/dist /usr/share/nginx/html/seller

EXPOSE 80
