import { describe, expect, it } from 'vitest'

import { M10 } from '@/constants/messages'
import { validateAttributes, validatePublishForm, validateSkuRows } from '@/validation/goods'

const VALID = {
  name: ' 手机 ',
  categoryL1: '1',
  categoryL2: '42',
}

describe('validatePublishForm', () => {
  it('全部通过时返回归一化后的值', () => {
    const { errors, values } = validatePublishForm(VALID)
    expect(errors).toEqual({ name: undefined, category: undefined })
    expect(values).toEqual({ name: '手机', categoryId: '42' })
  })

  it('名称为空 → 请填写商品名称；名称违规 → 名称规则文案', () => {
    expect(validatePublishForm({ ...VALID, name: '  ' }).errors.name).toBe(M10.nameRequired)
    expect(validatePublishForm({ ...VALID, name: '<b>' }).errors.name).toBe(M10.nameInvalid)
    expect(validatePublishForm({ ...VALID, name: '' }).values).toBeNull()
  })

  it('缺一级 → 请填写一级类别；有一级缺二级 → 请选择二级类别', () => {
    expect(
      validatePublishForm({ ...VALID, categoryL1: null, categoryL2: null }).errors.category,
    ).toBe(M10.categoryL1Required)
    expect(validatePublishForm({ ...VALID, categoryL2: null }).errors.category).toBe(
      M10.categoryL2Required,
    )
  })
})

function row(over: Partial<Parameters<typeof validateSkuRows>[0][number]> = {}) {
  return { specs: [], price: '89', stock: 5, sku_code: '', ...over }
}

describe('validateSkuRows', () => {
  it('全部通过时按行转成发布结构', () => {
    const { errors, values } = validateSkuRows([
      row({ specs: [{ key: '颜色', value: '黑' }], price: '89.5', stock: 5, sku_code: 'BK-1' }),
      row({ specs: [{ key: '颜色', value: '白' }], price: '99', stock: 2 }),
    ])
    expect(errors).toEqual([])
    expect(values).toEqual([
      { price: 89.5, stock: 5, sku_code: 'BK-1', specs: [{ key: '颜色', value: '黑' }] },
      { price: 99, stock: 2, specs: [{ key: '颜色', value: '白' }] },
    ])
  })

  it('无规格的单变体不带 specs 字段', () => {
    const { values } = validateSkuRows([row()])
    expect(values).toEqual([{ price: 89, stock: 5 }])
  })

  it('价格为空 → 逐行报出该行的错误', () => {
    const { errors, values } = validateSkuRows([row({ price: '' })])
    expect(values).toBeNull()
    expect(errors[0]).toEqual({ index: 0, field: 'price', message: M10.priceRequired })
  })

  it('价格越界 → 价格规则文案', () => {
    const { errors } = validateSkuRows([row({ price: '0' })])
    expect(errors[0]!.message).toBe(M10.priceInvalid)
  })

  it('初始库存为 0 → 库存规则文案（发布口径要求 ≥1）', () => {
    const { errors, values } = validateSkuRows([row({ stock: 0 })])
    expect(values).toBeNull()
    expect(errors[0]).toEqual({ index: 0, field: 'stock', message: M10.stockInvalid })
  })

  it('商家编码重复 → 在第二行报错', () => {
    const { errors, values } = validateSkuRows([
      row({ sku_code: 'A-1' }),
      row({ sku_code: 'A-1' }),
    ])
    expect(values).toBeNull()
    expect(errors).toEqual([{ index: 1, field: 'code', message: '商家编码不能与前面的变体重复' }])
  })

  it('商家编码留空不算重复', () => {
    const { values } = validateSkuRows([row({ sku_code: '' }), row({ sku_code: '  ' })])
    expect(values).toHaveLength(2)
  })

  it('商家编码超长 → 报长度上限', () => {
    const { errors } = validateSkuRows([row({ sku_code: 'x'.repeat(65) })])
    expect(errors[0]!.message).toBe('商家编码最长 64 字')
  })

  it('规格值超过 30 字 → 发布前就报出来，不让后端回 20029', () => {
    const { errors, values } = validateSkuRows([
      row({ specs: [{ key: '颜色', value: 'x'.repeat(31) }] }),
    ])
    expect(values).toBeNull()
    expect(errors[0]).toEqual({ index: 0, field: 'spec', message: '规格值最长 30 字' })
  })

  it('规格名超过 20 字或含尖括号 → 报对应规则', () => {
    expect(validateSkuRows([row({ specs: [{ key: '颜'.repeat(21), value: '黑' }] })]).errors[0]!.message)
      .toBe('规格名最长 20 字')
    expect(validateSkuRows([row({ specs: [{ key: '颜色', value: '<黑>' }] })]).errors[0]!.message)
      .toBe('规格值不能包含 < > 或换行')
  })

  it('同一行里规格名重复 → 说清是哪个名字重了', () => {
    const { errors } = validateSkuRows([
      row({
        specs: [
          { key: '颜色', value: '黑' },
          { key: '颜色', value: '白' },
        ],
      }),
    ])
    expect(errors[0]!.message).toBe('规格名「颜色」重复了，同一款不能有两个同名规格')
  })

  it('一个变体超过 5 个规格 → 报条数上限', () => {
    const specs = ['a', 'b', 'c', 'd', 'e', 'f'].map((k) => ({ key: k, value: 'v' }))
    expect(validateSkuRows([row({ specs })]).errors[0]!.message).toBe('一个变体最多 5 个规格')
  })
})

describe('validateAttributes', () => {
  it('全空的行忽略，不填属性也能发布', () => {
    const { error, values } = validateAttributes([
      { key: '', value: '' },
      { key: '  ', value: ' ' },
    ])
    expect(error).toBeUndefined()
    expect(values).toEqual([])
  })

  it('按填写顺序转成 {key,value}', () => {
    const { error, values } = validateAttributes([
      { key: ' 材质 ', value: ' 316 不锈钢 ' },
      { key: '保温时长', value: '6 小时' },
    ])
    expect(error).toBeUndefined()
    expect(values).toEqual([
      { key: '材质', value: '316 不锈钢' },
      { key: '保温时长', value: '6 小时' },
    ])
  })

  it('只填一半 → 指出第几项没填全', () => {
    expect(validateAttributes([{ key: '材质', value: '' }]).error).toBe('第 1 项属性：名称和内容都要填')
  })

  it('名称重复 / 超长 / 含尖括号 → 各给一条能落地的说明', () => {
    expect(
      validateAttributes([
        { key: '材质', value: '钢' },
        { key: '材质', value: '塑料' },
      ]).error,
    ).toBe('属性名「材质」重复了')
    expect(validateAttributes([{ key: 'x'.repeat(21), value: 'v' }]).error).toBe(
      '第 1 项属性：名称最长 20 字',
    )
    expect(validateAttributes([{ key: '材质', value: 'x'.repeat(51) }]).error).toBe(
      '第 1 项属性：内容最长 50 字',
    )
    expect(validateAttributes([{ key: '材质', value: '<钢>' }]).error).toBe(
      '第 1 项属性：不能包含 < > 或换行',
    )
  })
})
