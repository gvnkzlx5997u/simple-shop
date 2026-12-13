import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import * as cartApi from '../../src/api/cart'
import { ApiError } from '../../src/api/http'
import { placeOrder } from '../../src/api/order'
import { ApiCode } from '../../src/api/types'
import type { CartItemData } from '../../src/api/types'
import { useAuthStore } from '../../src/stores/auth'
import { useCartStore } from '../../src/stores/cart'
import { loadCartLocal, saveCartLocal } from '../../src/utils/cartStorage'

vi.mock('../../src/api/cart', () => ({
  addToCart: vi.fn(),
  fetchCart: vi.fn(),
  removeCartItem: vi.fn(),
  moveToFavorites: vi.fn(),
}))
vi.mock('../../src/api/order', () => ({ placeOrder: vi.fn() }))

function item(over: Partial<CartItemData> = {}): CartItemData {
  return {
    sku_id: 'k1',
    spu_id: 's1',
    name: '商品1',
    spec_text: '黑 / 500ml',
    price: 10,
    stock: 5,
    status: 'ON_SALE',
    off_shelf_reason: null,
    main_image_url: '',
    selectable: true,
    added_at: '2026-11-11T10:00:00Z',
    ...over,
  }
}

/** 同款另一个规格：行键是 sku_id，spu_id 相同。 */
const sameSpuOtherSku = item({ sku_id: 'k9', spec_text: '白 / 800ml', price: 20 })
const offShelf = item({ sku_id: 'k3', selectable: false, status: 'OFF_SHELF', off_shelf_reason: 'MANUAL' })
const outOfStock = item({ sku_id: 'k2', stock: 0 })

let cart: ReturnType<typeof useCartStore>

beforeEach(() => {
  vi.clearAllMocks()
  setActivePinia(createPinia())
  // 直接写本地会话模拟已登录（auth store 不暴露 setSession，登录态靠 token/username 两个键）。
  localStorage.setItem('simple-shop.buyer.token', 'tok')
  localStorage.setItem('simple-shop.buyer.username', 'alice')
  cart = useCartStore()
  vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [] })
  vi.mocked(cartApi.addToCart).mockResolvedValue(null)
  vi.mocked(cartApi.removeCartItem).mockResolvedValue(null)
  vi.mocked(cartApi.moveToFavorites).mockResolvedValue({ moved_count: 0 })
  vi.mocked(placeOrder).mockResolvedValue({
    order_id: 'o1',
    order_no: 'SO1',
    total_amount: 0,
    status: 'PENDING_PAYMENT',
    create_at: '2026-11-11T10:00:00Z',
    pay_deadline: '2026-11-12T10:00:00Z',
  })
})

describe('load 与 syncLocal', () => {
  it('未登录直接清空，不发请求', async () => {
    useAuthStore().clearSession()
    await cart.load()
    expect(cart.items).toEqual([])
    expect(cart.loaded).toBe(false)
    expect(cartApi.fetchCart).not.toHaveBeenCalled()
  })

  it('孤儿丢弃、缺失补默认、下架强制取消勾选', async () => {
    saveCartLocal('alice', { k1: { quantity: 3, checked: true }, k99: { quantity: 1, checked: true } })
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item(), outOfStock, offShelf] })
    await cart.load()

    const byId = Object.fromEntries(cart.rows.map((r) => [r.sku_id, r]))
    expect(byId.k1!.quantity).toBe(3)
    expect(byId.k1!.checked).toBe(true)
    // 缺货但所属款在售：仍可勾选，能否下单交给结算判。
    expect(byId.k2!.checkable).toBe(true)
    expect(byId.k2!.checked).toBe(true)
    expect(byId.k2!.stockShort).toBe(true)
    // 已下架：不可勾选。
    expect(byId.k3!.checkable).toBe(false)
    expect(byId.k3!.checked).toBe(false)
    expect(byId.k3!.stockShort).toBe(false)
    // 孤儿 k99 被清掉
    expect(Object.keys(loadCartLocal('alice')).sort()).toEqual(['k1', 'k2', 'k3'])
  })

  it('同款两个规格各占一行，按 sku_id 分开记本地状态', async () => {
    saveCartLocal('alice', { k1: { quantity: 2, checked: true }, k9: { quantity: 1, checked: false } })
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item(), sameSpuOtherSku] })
    await cart.load()

    const byId = Object.fromEntries(cart.rows.map((r) => [r.sku_id, r]))
    expect(cart.rows).toHaveLength(2)
    expect(byId.k1!.quantity).toBe(2)
    expect(byId.k9!.checked).toBe(false)
    expect(byId.k1!.spu_id).toBe(byId.k9!.spu_id)
    // 只勾了 k1，合计只算 k1
    expect(cart.totalAmount).toBe(20)
  })
})

describe('数量夹取', () => {
  it('夹到 [1, 库存]，取整，非法回 1', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item()] })
    await cart.load()
    const qty = () => cart.rows.find((r) => r.sku_id === 'k1')!.quantity
    cart.setQuantity('k1', 99)
    expect(qty()).toBe(5)
    cart.setQuantity('k1', 0)
    expect(qty()).toBe(1)
    cart.setQuantity('k1', 2.7)
    expect(qty()).toBe(2)
    cart.setQuantity('k1', NaN)
    expect(qty()).toBe(1)
  })

  it('已下架行改数量/勾选均 no-op', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [offShelf] })
    await cart.load()
    cart.setQuantity('k3', 3)
    cart.toggleChecked('k3', true)
    const row = cart.rows.find((r) => r.sku_id === 'k3')!
    expect(row.quantity).toBe(1)
    expect(row.checked).toBe(false)
  })
})

describe('合计与勾选', () => {
  it('按分累加避开浮点尾数', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({
      items: [item({ sku_id: 'a', price: 0.1 }), item({ sku_id: 'b', price: 0.2 })],
    })
    await cart.load()
    expect(cart.totalAmount).toBe(0.3)
  })

  it('下架行不计入，缺货行仍计入（由结算拦）', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item(), outOfStock, offShelf] })
    await cart.load()
    // k1 10 元 + k2 缺货但勾选 10 元；k3 已下架不计
    expect(cart.totalAmount).toBe(20)
    expect(cart.invalidRows.map((r) => r.sku_id)).toEqual(['k3'])

    cart.toggleChecked('k1', false)
    expect(cart.totalAmount).toBe(10)
    expect(cart.checkedRows.map((r) => r.sku_id)).toEqual(['k2'])
  })

  it('全选只作用于在售行', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item(), outOfStock, offShelf] })
    await cart.load()
    cart.toggleAll(true)
    expect(cart.rows.find((r) => r.sku_id === 'k1')!.checked).toBe(true)
    expect(cart.rows.find((r) => r.sku_id === 'k2')!.checked).toBe(true)
    expect(cart.rows.find((r) => r.sku_id === 'k3')!.checked).toBe(false)
    expect(cart.allChecked).toBe(true)
    cart.toggleAll(false)
    expect(cart.allChecked).toBe(false)
  })
})

describe('加购与移除', () => {
  it('已在车里返回 existed，且请求带的是 sku_id', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item()] })
    await cart.load()
    expect(await cart.add('k1')).toBe('existed')
    expect(cartApi.addToCart).toHaveBeenCalledWith('k1')
  })

  it('同款另一规格不算「已在车里」', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item()] })
    await cart.load()
    expect(await cart.add('k9')).toBe('added')
    expect(cartApi.addToCart).toHaveBeenCalledWith('k9')
  })

  it('不在车里返回 added', async () => {
    expect(await cart.add('k1')).toBe('added')
    expect(cartApi.addToCart).toHaveBeenCalledWith('k1')
  })

  it('移除删行并清本地', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item(), outOfStock] })
    await cart.load()
    await cart.remove('k1')
    expect(cart.items.map((i) => i.sku_id)).toEqual(['k2'])
    expect(Object.keys(loadCartLocal('alice'))).toEqual(['k2'])
  })
})

describe('submitOrder', () => {
  it('成功：带地址与明细（sku_id + 数量），成交后清行清本地', async () => {
    vi.mocked(cartApi.fetchCart)
      .mockResolvedValueOnce({ items: [item(), item({ sku_id: 'k2', price: 20 })] })
      .mockResolvedValue({ items: [] })
    await cart.load()
    cart.setQuantity('k1', 2)
    const placed = await cart.submitOrder('addr1')
    expect(placed.order_id).toBe('o1')
    expect(placeOrder).toHaveBeenCalledWith('addr1', [
      { sku_id: 'k1', quantity: 2 },
      { sku_id: 'k2', quantity: 1 },
    ])
    expect(cartApi.removeCartItem).toHaveBeenCalledWith('k1')
    expect(cartApi.removeCartItem).toHaveBeenCalledWith('k2')
    expect(loadCartLocal('alice')).toEqual({})
  })

  it('失败：勾选与数量原样保留，不删行', async () => {
    vi.mocked(cartApi.fetchCart)
      .mockResolvedValueOnce({ items: [item(), offShelf] })
      .mockResolvedValue({ items: [] })
    await cart.load()
    cart.setQuantity('k1', 2)
    vi.mocked(placeOrder).mockRejectedValueOnce(new ApiError(ApiCode.GOODS_NOT_ON_SALE, 'x'))
    await expect(cart.submitOrder('addr1')).rejects.toThrow()
    expect(loadCartLocal('alice').k1).toEqual({ quantity: 2, checked: true })
    expect(cartApi.removeCartItem).not.toHaveBeenCalled()
  })

  it('无勾选行拒绝提交', async () => {
    await cart.load()
    await expect(cart.submitOrder('addr1')).rejects.toThrow('empty selection')
  })
})

describe('moveCheckedToFavorites', () => {
  it('成功：返回 moved_count 并清本地', async () => {
    vi.mocked(cartApi.fetchCart)
      .mockResolvedValueOnce({ items: [item(), offShelf] })
      .mockResolvedValue({ items: [] })
    await cart.load()
    // 只勾选 k1（k3 已下架不可勾）
    vi.mocked(cartApi.moveToFavorites).mockResolvedValue({ moved_count: 1 })
    expect(await cart.moveCheckedToFavorites()).toBe(1)
    expect(cartApi.moveToFavorites).toHaveBeenCalledWith(['k1'])
    expect(loadCartLocal('alice')).toEqual({})
  })

  it('失败：购物车行保持原样', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item()] })
    await cart.load()
    cart.setQuantity('k1', 2)
    vi.mocked(cartApi.moveToFavorites).mockRejectedValueOnce(new ApiError(ApiCode.CART_TO_FAVORITE_REJECTED, 'x'))
    await expect(cart.moveCheckedToFavorites()).rejects.toThrow()
    expect(loadCartLocal('alice').k1).toEqual({ quantity: 2, checked: true })
  })
})

describe('reset', () => {
  it('清空状态与本地键', async () => {
    vi.mocked(cartApi.fetchCart).mockResolvedValue({ items: [item()] })
    await cart.load()
    cart.reset()
    expect(cart.items).toEqual([])
    expect(cart.loaded).toBe(false)
    expect(loadCartLocal('alice')).toEqual({})
  })
})
