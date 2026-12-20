# simple-shop 在线购物系统

> 软件工程实践课程项目。单卖家在线购物系统：买家注册登录后浏览在售商品，加入购物车或收藏，结算下单并支付，确认收货后可申请售后；卖家在后台维护商品与类别、确认备货发货、处理售后。系统不承载真实支付渠道与物流轨迹。
> 详细内容见各个一级目录的`README.md`。

## 文档目录

- [项目文档总览](simple-shop-doc/README.md)
- [阶段五文档目录](simple-shop-doc/阶段五/目录.md)
- [阶段四文档目录](simple-shop-doc/阶段四/目录.md)
- [阶段三文档目录](simple-shop-doc/阶段三/目录.md)
- [阶段二文档目录](simple-shop-doc/阶段二/阶段二目录.md)
- [阶段一文档目录](simple-shop-doc/阶段一/阶段一目录.md)

## 项目索引

```
simple-shop/                     仓库根 = pnpm workspace 根
  package.json                   private、packageManager=pnpm@12.26.0、聚合脚本
  pnpm-workspace.yaml
  pnpm-lock.yaml                 唯一锁文件（三份 package-lock.json 已删除）
  .npmrc                         registry=npmmirror
  packages/api-contract/         @simple-shop/api-contract
    src/{endpoints,codes}.ts     路径常量、业务码表
    src/schemas/**               zod DTO（类型由 z.infer 产出）
    src/validation/**            校验原语与上限
    test/**                      endpoints / schemas / validation 三组测试
  simple-shop-buyer-frontend/    目录与包名不变
  simple-shop-seller-frontend/   同上
  simple-shop-test-e2e/          playwright测试，复用同一份类型
  simple-shop-agent/             agent微服务
  simple-shop-backend/           后端
```