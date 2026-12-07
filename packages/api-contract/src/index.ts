// 主入口保持无 zod、无框架依赖：买家/卖家 SPA 只从这里拿类型、路径与码表。
// export type * 在编译后为空，不会把 schemas 的运行时依赖带进 bundle。
export type * from './schemas/index'
export * from './endpoints'
export * from './codes'
