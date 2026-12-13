import { describe, expect, it } from 'vitest'

import type { SpecItem } from '@simple-shop/api-contract'

import {
  applyStash,
  cartesianRows,
  mergeRows,
  pruneAxes,
  renameInKey,
  renameRows,
  valuesKey,
  withoutValue,
} from '@/components/goods/skuMatrix'
import type { SkuDraftRow, SpecAxisInput } from '@/components/goods/skuMatrix'

const color: SpecAxisInput = { key: '颜色', values: ['黑', '白'] }
const size: SpecAxisInput = { key: '容量', values: ['500ml', '800ml'] }

function row(值: string[], price: string): SkuDraftRow {
  return {
    specs: 值.map((v) => ({ key: '', value: v })),
    price,
    stock: 1,
    sku_code: '',
  }
}

describe('cartesianRows', () => {
  it('两个维度展开成四组，按维度顺序排', () => {
    const combos = cartesianRows([color, size])
    expect(combos.map((c) => c.map((s) => s.value).join(' / '))).toEqual([
      '黑 / 500ml',
      '黑 / 800ml',
      '白 / 500ml',
      '白 / 800ml',
    ])
  })

  it('没有可用维度时返回单个空组合（单变体商品）', () => {
    expect(cartesianRows([])).toEqual([[]])
    expect(cartesianRows([{ key: '颜色', values: [] }])).toEqual([[]])
  })
})

describe('mergeRows', () => {
  const combos = cartesianRows([color, size])

  it('已填过的组合保留价格', () => {
    const previous = [row(['黑', '500ml'], '89')]
    const merged = mergeRows(previous, combos)
    expect(merged).toHaveLength(4)
    expect(merged[0]!.price).toBe('89')
    expect(merged[1]!.price).toBe('')
  })

  it('排除掉的组合不生成行', () => {
    const excluded = new Set([valuesKey(row(['黑', '800ml'], '').specs)])
    const merged = mergeRows([], combos, excluded)
    expect(merged.map((r) => r.specs.map((s) => s.value).join(' / '))).toEqual([
      '黑 / 500ml',
      '白 / 500ml',
      '白 / 800ml',
    ])
  })

  it('恢复后价格按值指纹带回（靠移除时的快照）', () => {
    const filled = combos.map((specs, i) => ({ specs, price: String(i + 1), stock: 1, sku_code: '' }))
    const removedKey = valuesKey(filled[1]!.specs)
    const excluded = new Set([removedKey])

    const removed = mergeRows(filled, combos, excluded)
    expect(removed).toHaveLength(3)
    expect(removed.map((r) => r.price)).toEqual(['1', '3', '4'])

    const stash = new Map([[removedKey, filled[1]!]])
    const restored = applyStash(mergeRows(removed, combos), stash)
    expect(restored).toHaveLength(4)
    expect(restored.map((r) => r.price)).toEqual(['1', '2', '3', '4'])
  })

  it('快照为空时恢复只补空白，不动已填的行', () => {
    const rows = [row(['黑', '500ml'], '1')]
    expect(applyStash(rows, new Map())).toEqual(rows)
  })

  it('全部排除时返回空列表', () => {
    const excluded = new Set(combos.map((c) => valuesKey(c)))
    expect(mergeRows([], combos, excluded)).toEqual([])
  })

  it('单个空组合被排除时也返回空列表', () => {
    const single: SpecItem[][] = [[]]
    const excluded = new Set([valuesKey([])])
    expect(mergeRows([row([], '10')], single, excluded)).toEqual([])
  })
})

describe('pruneAxes', () => {
  it('值在剩下的变体里全都不出现时，从维度里清掉', () => {
    const combos = cartesianRows([color, size])
    // 只留下 800ml 的两行：500ml 应该消失，颜色两个值都还在
    const kept = combos.filter((c) => c[1]!.value === '800ml')
    const out = pruneAxes([color, size], kept)
    expect(out[0]!.values).toEqual(['黑', '白'])
    expect(out[1]!.values).toEqual(['800ml'])
  })

  it('只删掉一个颜色时，容量两个值都保留', () => {
    const combos = cartesianRows([color, size])
    const kept = combos.filter((c) => c[0]!.value === '白')
    const out = pruneAxes([color, size], kept)
    expect(out[0]!.values).toEqual(['白'])
    expect(out[1]!.values).toEqual(['500ml', '800ml'])
  })

  it('没有变化时返回同一个对象（不触发多余重渲染）', () => {
    const combos = cartesianRows([color, size])
    const axes = [color, size]
    const out = pruneAxes(axes, combos)
    expect(out[0]).toBe(axes[0])
    expect(out[1]).toBe(axes[1])
  })

  it('维度没有出现在组合里时原样保留（半成品维度）', () => {
    const draft = { key: '材质', values: ['钢'] }
    const out = pruneAxes([color, draft], cartesianRows([color]))
    expect(out[1]).toBe(draft)
  })
})

describe('withoutValue', () => {
  it('只剔掉含该值的指纹，其他保留', () => {
    const keys = [
      valuesKey([{ key: '颜色', value: '黑' }, { key: '容量', value: '500ml' }]),
      valuesKey([{ key: '颜色', value: '黑' }, { key: '容量', value: '800ml' }]),
      valuesKey([{ key: '颜色', value: '白' }, { key: '容量', value: '500ml' }]),
    ]
    const out = withoutValue(keys, '500ml')
    expect(out.size).toBe(1)
    expect([...out][0]).toBe(keys[1])
  })

  it('加回同名值后组合能重新生成', () => {
    const combos = cartesianRows([color, size])
    const excluded = withoutValue([valuesKey([
      { key: '颜色', value: '黑' },
      { key: '容量', value: '500ml' },
    ])], '500ml')
    expect(mergeRows([], combos, excluded)).toHaveLength(4)
  })
})

describe('renameRows / renameInKey', () => {
  it('只替换同名值，其他维度不动', () => {
    const key = valuesKey([
      { key: '颜色', value: '黑' },
      { key: '容量', value: '500ml' },
    ])
    expect(renameInKey(key, '黑', '黑色')).toBe(
      valuesKey([
        { key: '颜色', value: '黑色' },
        { key: '容量', value: '500ml' },
      ]),
    )
  })

  it('改名后已填的价格跟到新名字下', () => {
    const combos = cartesianRows([{ key: '颜色', values: ['黑色', '白'] }, size])
    const previous = renameRows([row(['黑', '500ml'], '89')], '黑', '黑色')
    const merged = mergeRows(previous, combos)
    expect(merged[0]!.specs[0]!.value).toBe('黑色')
    expect(merged[0]!.price).toBe('89')
    expect(merged[1]!.price).toBe('')
  })

  it('同名的值全部一起改名', () => {
    const rows = [row(['黑', '500ml'], '1'), row(['黑', '800ml'], '2'), row(['白', '500ml'], '3')]
    const out = renameRows(rows, '黑', '黑色')
    expect(out.map((r) => r.specs[0]!.value)).toEqual(['黑色', '黑色', '白'])
    expect(out.map((r) => r.price)).toEqual(['1', '2', '3'])
  })
})
