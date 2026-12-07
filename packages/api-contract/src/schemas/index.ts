// 唯一的 DTO schema 定义。类型由 z.infer 产出，运行时供 E2E/契约脚本使用；
// 两个 SPA 只从这里取 type，不会把 zod 打进业务 bundle。
export * from './envelope'
export * from './enums'
export * from './auth'
export * from './category'
export * from './media'
export * from './goods'
export * from './cart'
export * from './order'
export * from './address'
export * from './aftersale'
export * from './customer'

