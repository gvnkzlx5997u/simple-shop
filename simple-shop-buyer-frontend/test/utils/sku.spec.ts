import { describe, expect, it } from 'vitest'

import type { GoodsSkuData } from '../../src/api/types'
import { buildSkuAxes, defaultSelection, hasValue, resolveSku } from '../../src/utils/sku'

function sku(
  id: string,
  specs: Record<string, string>,
  over: Partial<GoodsSkuData> = {},
): GoodsSkuData {
  return {
    id,
    sku_code: null,
    specs,
    spec_text: Object.values(specs).join(' / '),
    price: 10,
    stock: 3,
    purchasable: true,
    image_url: null,
    ...over,
  }
}

/** 有「白/800ml」缺口的矩阵：黑 500、黑 800、白 500 有货，白 800 不存在。 */
const matrix: GoodsSkuData[] = [
  sku('K1', { 颜色: '黑', 容量: '500ml' }),
  sku('K2', { 颜色: '黑', 容量: '800ml' }),
  sku('K3', { 颜色: '白', 容量: '500ml' }),
]

describe('buildSkuAxes', () => {
  it('按第一个变体的规格顺序给出维度，值去重且保序', () => {
    expect(buildSkuAxes(matrix)).toEqual([
      { key: '颜色', values: ['黑', '白'] },
      { key: '容量', values: ['500ml', '800ml'] },
    ])
  })

  it('旧商品的单变体没有规格，维度为空', () => {
    expect(buildSkuAxes([sku('K1', {})])).toEqual([])
  })

  it('空列表不报错', () => {
    expect(buildSkuAxes([])).toEqual([])
  })
})

describe('resolveSku', () => {
  it('完整组合命中唯一变体', () => {
    expect(resolveSku(matrix, { 颜色: '白', 容量: '500ml' })?.id).toBe('K3')
  })

  it('不存在的组合返回 null', () => {
    expect(resolveSku(matrix, { 颜色: '白', 容量: '800ml' })).toBeNull()
  })

  it('只选了部分维度不算命中', () => {
    expect(resolveSku(matrix, { 颜色: '黑' })).toBeNull()
  })

  it('组合为空：单变体直接返回它，多规格返回 null', () => {
    const single = [sku('K1', {})]
    expect(resolveSku(single, {})?.id).toBe('K1')
    expect(resolveSku(matrix, {})).toBeNull()
  })

  it('空列表返回 null', () => {
    expect(resolveSku([], { 颜色: '黑' })).toBeNull()
  })
})

describe('hasValue', () => {
  it('值出现在任一变体里就可选，不看其他维度已选了什么', () => {
    expect(hasValue(matrix, '颜色', '白')).toBe(true)
    expect(hasValue(matrix, '容量', '800ml')).toBe(true)
    expect(hasValue(matrix, '容量', '1200ml')).toBe(false)
  })

  it('换了另一个维度之后，旧值仍然可选（不会把买家锁死）', () => {
    // 选中「黑/800ml」时，「白」仍必须可点，否则买家再也切不到白色
    const current = { 颜色: '黑', 容量: '800ml' }
    expect(resolveSku(matrix, current)?.id).toBe('K2')
    expect(hasValue(matrix, '颜色', '白')).toBe(true)
  })
})

describe('defaultSelection', () => {
  it('优先落在第一个可售变体', () => {
    const withSoldOutFirst = [
      sku('K1', { 颜色: '黑', 容量: '500ml' }, { purchasable: false, stock: 0 }),
      sku('K2', { 颜色: '黑', 容量: '800ml' }),
    ]
    expect(defaultSelection(withSoldOutFirst)).toEqual({ 颜色: '黑', 容量: '800ml' })
  })

  it('全部缺货时退回第一个', () => {
    const allSoldOut = matrix.map((s) => ({ ...s, purchasable: false, stock: 0 }))
    expect(defaultSelection(allSoldOut)).toEqual({ 颜色: '黑', 容量: '500ml' })
  })

  it('无规格商品返回空对象，空列表也是空对象', () => {
    expect(defaultSelection([sku('K1', {})])).toEqual({})
    expect(defaultSelection([])).toEqual({})
  })

  it('返回的是副本，改它不影响变体本身', () => {
    const selection = defaultSelection(matrix)
    selection['颜色'] = '白'
    expect(matrix[0]!.specs['颜色']).toBe('黑')
  })
})
