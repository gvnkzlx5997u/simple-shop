import type { GoodsSkuData } from '../api/types'

/**
 * 规格选择器的纯逻辑。
 *
 * 为什么单独抽出来：详情页要「维度 → 值 → 命中哪个变体」，E2E 与单测也要同一套规则。
 * 放在页面里会变成两处各写一遍，改了一处另一处悄悄错。
 */

/** 一个规格维度（颜色、容量……）；值按首次出现顺序排列，与发布时的顺序一致。 */
export interface SkuAxis {
  key: string
  values: string[]
}

/** 规格组合：规格名 → 值。 */
export type SkuSelection = Record<string, string>

/** 从变体列表里提取维度与候选值。没有规格的旧商品返回空数组。 */
export function buildSkuAxes(skus: GoodsSkuData[]): SkuAxis[] {
  const axes: SkuAxis[] = []
  const byKey = new Map<string, SkuAxis>()
  for (const sku of skus) {
    for (const [key, value] of Object.entries(sku.specs ?? {})) {
      let axis = byKey.get(key)
      if (!axis) {
        axis = { key, values: [] }
        byKey.set(key, axis)
        axes.push(axis)
      }
      if (!axis.values.includes(value)) axis.values.push(value)
    }
  }
  return axes
}

/**
 * 变体是否与组合完全一致。
 *
 * 规格项个数也要相等：只选了颜色时不能把同色的任一变体当成命中。
 */
function fits(sku: GoodsSkuData, selection: SkuSelection): boolean {
  const specs = sku.specs ?? {}
  const picked = Object.entries(selection)
  if (Object.keys(specs).length !== picked.length) return false
  return picked.every(([key, value]) => specs[key] === value)
}

/**
 * 当前该展示哪个变体。
 *
 * - 有选中组合：找完全命中的那个；
 * - 组合为空且只有一个变体：就是它（旧商品迁移后只有一个无规格变体）；
 * - 其余（多规格但还没选全）：null。
 */
export function resolveSku(skus: GoodsSkuData[], selection: SkuSelection): GoodsSkuData | null {
  if (skus.length === 0) return null
  if (Object.keys(selection).length === 0) {
    return skus.length === 1 ? (skus[0] ?? null) : null
  }
  return skus.find((sku) => fits(sku, selection)) ?? null
}

/**
 * 该维度下是否有任何变体带这个值。
 *
 * 只回答「这个值存不存在」，不看其他维度已选了什么——
 * 否则选了「黑/800ml」之后「白」会被禁掉（白/800ml 不存在），
 * 买家就再也切不到白色，只能猜到要先点容量。
 */
export function hasValue(skus: GoodsSkuData[], key: string, value: string): boolean {
  return skus.some((sku) => (sku.specs ?? {})[key] === value)
}

/**
 * 初始选中组合。
 *
 * 优先落在第一个可售变体：默认落在缺货变体上，买家一进页面会以为整款没货。
 * 全部缺货时退回第一个，由页面把缺货说清楚。
 */
export function defaultSelection(skus: GoodsSkuData[]): SkuSelection {
  const first = skus.find((sku) => sku.purchasable) ?? skus[0]
  if (!first) return {}
  return { ...(first.specs ?? {}) }
}
