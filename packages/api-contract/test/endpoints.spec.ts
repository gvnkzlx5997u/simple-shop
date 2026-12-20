import { describe, expect, it } from 'vitest'

import { ApiCode, ENDPOINTS, ERROR_HTTP_STATUS } from '../src'

describe('endpoints', () => {
  it('55 条路径互不重复且都是根路径', () => {
    const paths = Object.values(ENDPOINTS).map((value) =>
      typeof value === 'function' ? value('ID', 'SKU') : value,
    )
    expect(paths).toHaveLength(55)
    expect(new Set(paths).size).toBe(55)
    for (const path of paths) {
      expect(path.startsWith('/api/')).toBe(true)
    }
  })

  it('带参构造器会编码参数', () => {
    expect(ENDPOINTS.buyerOrder('A 1')).toBe('/api/buyer/orders/A%201')
    expect(ENDPOINTS.buyerOrderAddress('A 1')).toBe('/api/buyer/orders/A%201/address')
    expect(ENDPOINTS.sellerGoodsSkuStock('G/1', 'S/1')).toBe(
      '/api/seller/goods/G%2F1/skus/S%2F1/stock',
    )
  })
})

describe('codes', () => {
  it('66 个码位唯一，且每个都有 HTTP 状态', () => {
    const values = Object.values(ApiCode)
    expect(values).toHaveLength(66)
    expect(new Set(values).size).toBe(66)
    for (const value of values) {
      expect(ERROR_HTTP_STATUS[value]).toBeTypeOf('number')
    }
  })
})
