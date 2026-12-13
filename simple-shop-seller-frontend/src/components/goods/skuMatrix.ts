import type { SpecItem } from '@simple-shop/api-contract'

/**
 * 发布页「规格矩阵」的纯逻辑。
 *
 * 为什么单独抽出来：维度的增减、组合的展开、已填价格库存的保留，都是纯计算，
 * 放在组件里既难读也难测。组件只管渲染和交互。
 */

/** 一个规格维度：名称 + 候选值（按填写顺序）。 */
export interface SpecAxisInput {
  key: string
  values: string[]
}

/** 一个待发布的变体行。价格与库存先按字符串/空值存，提交前统一校验。 */
export interface SkuDraftRow {
  specs: SpecItem[]
  price: string
  stock: number | ''
  sku_code: string
}

/** 空行：没有任何规格维度时，一款就只有一个变体。 */
export function emptyRow(): SkuDraftRow {
  return { specs: [], price: '', stock: 1, sku_code: '' }
}

/** 过滤掉没填名称或没有值的维度——半成品维度不该参与组合计算。 */
function usableAxes(axes: SpecAxisInput[]): SpecAxisInput[] {
  return axes
    .map((axis) => ({ key: axis.key.trim(), values: axis.values.map((v) => v.trim()).filter(Boolean) }))
    .filter((axis) => axis.key !== '' && axis.values.length > 0)
}

/**
 * 展开所有变体组合（笛卡尔积，按维度顺序排）。
 *
 * 没有可用维度时返回一个空组合，即「单变体、无规格」。
 */
export function cartesianRows(axes: SpecAxisInput[]): SpecItem[][] {
  const usable = usableAxes(axes)
  if (usable.length === 0) return [[]]
  let acc: SpecItem[][] = [[]]
  for (const axis of usable) {
    const next: SpecItem[][] = []
    for (const combo of acc) {
      for (const value of axis.values) {
        next.push([...combo, { key: axis.key, value }])
      }
    }
    acc = next
  }
  return acc
}

/** 值指纹的分隔符：用不可见控制字符，避免规格值里出现同名分隔符时撞车。 */
const SEP = '\u0001'

/** 组合的「值指纹」：只按值序列匹配，改规格名不会把已填的价格库存清掉。 */
export function valuesKey(specs: SpecItem[]): string {
  return specs.map((spec) => spec.value).join(SEP)
}

/**
 * 把指纹里的某个值改名。
 *
 * 改错别字时，排除记录与快照的键里也含旧值，不同步改名的话，
 * 之前移除的组合会在改名后自己冒回来。
 */
export function renameInKey(key: string, oldValue: string, newValue: string): string {
  return key
    .split(SEP)
    .map((value) => (value === oldValue ? newValue : value))
    .join(SEP)
}

/**
 * 用新组合重建行列表，并保留仍存在的组合上已填的价格、库存与编码。
 *
 * `excluded` 是卖家手动移除的组合指纹。规格矩阵可能有缺口（例如黑色只有 500ml），
 * 笛卡尔积会算出并不存在的组合，只能由卖家按实际情况删掉，删掉的不再生成行。
 */
export function mergeRows(
  previous: SkuDraftRow[],
  combos: SpecItem[][],
  excluded: ReadonlySet<string> = new Set(),
): SkuDraftRow[] {
  const known = new Map(previous.map((row) => [valuesKey(row.specs), row]))
  return combos
    .filter((specs) => !excluded.has(valuesKey(specs)))
    .map((specs) => {
      const hit = known.get(valuesKey(specs))
      return hit ? { ...hit, specs } : { specs, price: '', stock: 1, sku_code: '' }
    })
}

/**
 * 只保留仍有变体在用的规格值。
 *
 * 某个值对应的组合全部被移除后，它一个变体都不剩，再挂在维度上会让人以为
 * 这个规格还能卖；加新颜色时还会凭空长出一行并不存在的组合。
 */
export function pruneAxes(axes: SpecAxisInput[], keptCombos: SpecItem[][]): SpecAxisInput[] {
  const used = new Map<string, Set<string>>()
  for (const combo of keptCombos) {
    for (const spec of combo) {
      const values = used.get(spec.key) ?? new Set<string>()
      values.add(spec.value)
      used.set(spec.key, values)
    }
  }
  return axes.map((axis) => {
    const values = used.get(axis.key)
    if (!values) return axis
    const rest = axis.values.filter((value) => values.has(value))
    return rest.length === axis.values.length ? axis : { ...axis, values: rest }
  })
}

/**
 * 剔除所有含某个值的组合指纹。
 *
 * 规格值被增删后，含它的旧组合已经不存在了，留着排除记录会让「加回这个值」
 * 变成加了也长不出行——买家明明填了值，表格却一动不动。
 */
export function withoutValue(keys: Iterable<string>, value: string): Set<string> {
  return new Set([...keys].filter((key) => !key.split(SEP).includes(value)))
}

/**
 * 把若干行里的某个规格值改名。
 *
 * 改错别字时，组合指纹会变，`mergeRows` 就找不到旧行了；
 * 先把旧行里的值换掉，价格库存才能跟着搬到新名字下。
 */
export function renameRows(
  rows: SkuDraftRow[],
  oldValue: string,
  newValue: string,
): SkuDraftRow[] {
  return rows.map((row) => ({
    ...row,
    specs: row.specs.map((spec) => (spec.value === oldValue ? { ...spec, value: newValue } : spec)),
  }))
}

/** 把被移除行的快照按值指纹补回列表。
 *
 * 行移除后父组件就不再持有它，恢复时只能靠组件先存下的快照取价格库存。
 */
export function applyStash(
  rows: SkuDraftRow[],
  stash: ReadonlyMap<string, SkuDraftRow>,
): SkuDraftRow[] {
  if (stash.size === 0) return rows
  return rows.map((row) => {
    const hit = stash.get(valuesKey(row.specs))
    return hit ? { ...row, price: hit.price, stock: hit.stock, sku_code: hit.sku_code } : row
  })
}

/** 从已有行反推维度定义，供重新进入页面或回填时使用。 */
export function axesFromRows(rows: SkuDraftRow[]): SpecAxisInput[] {
  const byKey = new Map<string, string[]>()
  for (const row of rows) {
    for (const spec of row.specs) {
      const values = byKey.get(spec.key) ?? []
      if (!values.includes(spec.value)) values.push(spec.value)
      byKey.set(spec.key, values)
    }
  }
  return [...byKey.entries()].map(([key, values]) => ({ key, values }))
}

/** 一份规格组合的展示串，如「黑 / 500ml」。 */
export function specText(specs: SpecItem[]): string {
  return specs.map((spec) => spec.value).join(' / ')
}
