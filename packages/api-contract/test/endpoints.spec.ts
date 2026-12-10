import { describe, expect, it } from 'vitest'

import { ApiCode, ENDPOINTS, ERROR_HTTP_STATUS } from '../src'

describe('endpoints', () => {
  it('50 条路径互不重复且都是根路径', () => {
    const paths = Object.values(ENDPOINTS).map((value) =>
      typeof value === 'function' ? value('ID') : value,
    )
    expect(paths).toHaveLength(50)
    expect(new Set(paths).size).toBe(50)
    for (const path of paths) {
      expect(path.startsWith('/api/')).toBe(true)
    }
  })

  it('带参构造器会编码参数', () => {
    expect(ENDPOINTS.buyerOrder('A 1')).toBe('/api/buyer/orders/A%201')
    expect(ENDPOINTS.sellerGoodsStock('G/1')).toBe('/api/seller/goods/G%2F1/stock')
  })
})

describe('codes', () => {
  it('58 个码位唯一，且每个都有 HTTP 状态', () => {
    const values = Object.values(ApiCode)
    expect(values).toHaveLength(58)
    expect(new Set(values).size).toBe(58)
    for (const value of values) {
      expect(ERROR_HTTP_STATUS[value]).toBeTypeOf('number')
    }
  })
})
