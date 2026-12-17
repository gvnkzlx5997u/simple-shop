# simple-shop 商家智能体镜像（v2.1.0）：pnpm workspace 构建，仅带生产依赖运行。
# 构建上下文是仓库根目录（deploy/docker-compose.yml 里 context: ..）。
FROM node:24-bookworm-slim AS build

RUN npm i -g pnpm@12.26.0 --registry=https://registry.npmmirror.com --no-audit --no-fund

WORKDIR /repo

# 锁文件同时覆盖所有 workspace 包；只装并构建 agent 及其依赖。
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml .npmrc ./
COPY packages/api-contract/package.json packages/api-contract/
COPY simple-shop-buyer-frontend/package.json simple-shop-buyer-frontend/
COPY simple-shop-seller-frontend/package.json simple-shop-seller-frontend/
COPY simple-shop-test-e2e/package.json simple-shop-test-e2e/
COPY simple-shop-agent/package.json simple-shop-agent/
COPY simple-shop-agent/tsconfig.json simple-shop-agent/tsconfig.build.json simple-shop-agent/

RUN pnpm install --frozen-lockfile --filter simple-shop-agent

COPY simple-shop-agent ./simple-shop-agent

RUN pnpm --filter simple-shop-agent build \
 && pnpm --filter simple-shop-agent deploy --prod --ignore-scripts /prod/agent \
 && rm -rf /prod/agent/src /prod/agent/test /prod/agent/tsconfig.json \
      /prod/agent/tsconfig.build.json /prod/agent/pnpm-lock.yaml \
      /prod/agent/pnpm-workspace.yaml

# ---------------------------------------------------------------------------
# 运行阶段：只保留 dist + 生产 node_modules；Node 24 与 Pi 的 engines 要求一致。
# ---------------------------------------------------------------------------
FROM node:24-bookworm-slim AS runtime

ENV NODE_ENV=production \
    TZ=UTC \
    NODE_OPTIONS="--max-old-space-size=192"

WORKDIR /app

COPY --from=build --chown=node:node /prod/agent /app

USER node

EXPOSE 3000

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD node -e "fetch('http://127.0.0.1:3000/internal/health').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"

ENTRYPOINT ["node", "dist/main.js"]
