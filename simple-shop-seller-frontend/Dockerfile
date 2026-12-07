# =============================================================================
# simple-shop 卖家前端**独立预览**镜像（Vite 构建 SPA + nginx 托管与反向代理）
# 正式部署使用 deploy/frontend 的组合镜像（同时托管买家 / 与卖家 /seller/）
# v1.7.2 起依赖由 pnpm workspace 统一管理，构建上下文必须是**仓库根**：
#   docker build -f simple-shop-seller-frontend/Dockerfile -t simple-shop-seller-preview .
#   · 构建期显式 --base=/seller/，只影响构建，不影响本地 pnpm dev
#   · 用 Debian 版 node（不用 alpine），避开 rolldown/lightningcss 等原生依赖的 musl 兼容问题
# =============================================================================

# ---------------------------------------------------------------------------
# 构建阶段：产出 dist/
# ---------------------------------------------------------------------------
FROM node:24-bookworm-slim AS build

RUN npm i -g pnpm@12.26.0 --registry=https://registry.npmmirror.com --no-audit --no-fund

WORKDIR /repo

# 先装依赖，利用层缓存；工作区需要三份清单才能校验 lockfile。
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml .npmrc ./
COPY packages/api-contract/package.json packages/api-contract/
COPY simple-shop-seller-frontend/package.json simple-shop-seller-frontend/
COPY simple-shop-test-e2e/package.json simple-shop-test-e2e/
RUN pnpm install --frozen-lockfile --filter @simple-shop/api-contract --filter simple-shop-seller-frontend

COPY packages ./packages
COPY simple-shop-seller-frontend ./simple-shop-seller-frontend
RUN pnpm --filter @simple-shop/api-contract build \
 && pnpm --filter simple-shop-seller-frontend type-check \
 && pnpm --filter simple-shop-seller-frontend exec vite build --base=/seller/

# ---------------------------------------------------------------------------
# 运行阶段：nginx 托管 SPA + 反向代理后端
# ---------------------------------------------------------------------------
# 与正式部署的 nginx 版本保持一致：1.27 已停止维护，统一到 1.30 稳定分支。
FROM nginx:1.30-alpine AS runtime

COPY --from=build /repo/simple-shop-seller-frontend/dist /usr/share/nginx/html/seller
COPY simple-shop-seller-frontend/nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80
