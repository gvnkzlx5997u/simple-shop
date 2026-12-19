import { describe, expect, it } from 'vitest'
import { z } from 'zod'

import {
  aftersaleApplyRequest,
  cartItemData,
  goodsDetailData,
  goodsSummaryData,
  goodsUpdateRequest,
  orderAddressData,
  orderData,
  pageResponse,
  updateOrderAddressRequest,
} from '../src/schemas'

const orderFixture = {
  order_id: 'ORD-1',
  order_no: '202612070001',
  status: 'PENDING_PAYMENT',
  total_amount: 89,
  item_count: 1,
  create_at: '2026-12-07 10:00:00',
  update_at: '2026-12-07 10:00:00',
  buyer: { id: 'B1', username: 'buyer' },
  receiver_name: '收货人',
  receiver_phone: '13900000000',
  receiver_address: '某省某市某路 1 号',
  payment_channel: null,
  paid_at: null,
  pay_deadline: '2026-12-08 10:00:00',
  carrier: null,
  tracking_no: null,
  logistics_remark: null,
  refunded_amount: 0,
  aftersale_count: 0,
}

describe('web schemas', () => {
  it('订单头按真实形状解析（收货三项非空）', () => {
    expect(orderData.safeParse(orderFixture).success).toBe(true)
    expect(
      orderData.safeParse({ ...orderFixture, receiver_name: null }).success,
    ).toBe(false)
  })

  it('补/改订单地址：请求只带 address_id，响应是收货快照', () => {
    expect(updateOrderAddressRequest.safeParse({ address_id: 'AD-1' }).success).toBe(true)
    expect(updateOrderAddressRequest.safeParse({}).success).toBe(false)
    expect(
      orderAddressData.safeParse({
        order_id: 'ORD-1',
        receiver_name: '张三',
        receiver_phone: '13800000000',
        receiver_address: '某路 1 号',
        update_at: '2026-12-17T00:00:00Z',
      }).success,
    ).toBe(true)
    expect(
      orderAddressData.safeParse({ order_id: 'ORD-1', receiver_name: null }).success,
    ).toBe(false)
  })

  it('主图与购物车行允许 null', () => {
    const goods = {
      id: 'G1',
      name: '商品',
      price_min: 10,
      price_max: 12,
      stock: 1,
      sku_count: 2,
      status: 'ON_SALE',
      off_shelf_reason: null,
      off_shelf_at: null,
      main_image_url: null,
      category: { l1_id: 'L1', l1_name: '一级', l2_id: 'L2', l2_name: '二级' },
      create_at: '2026-12-07 10:00:00',
      update_at: '2026-12-07 10:00:00',
    }
    expect(goodsSummaryData.safeParse(goods).success).toBe(true)
    expect(
      cartItemData.safeParse({
        sku_id: 'S1',
        spu_id: 'G1',
        name: '商品',
        spec_text: '黑 / 500ml',
        price: 10,
        stock: 1,
        status: 'ON_SALE',
        off_shelf_reason: null,
        main_image_url: null,
        selectable: true,
        added_at: '2026-12-07 10:00:00',
      }).success,
    ).toBe(true)
  })

  it('售后申请允许省略 image_urls', () => {
    expect(
      aftersaleApplyRequest.safeParse({
        order_item_id: 'OI1',
        title: '标题',
        description: '描述',
      }).success,
    ).toBe(true)
  })

  it('商品详情带定制描述与售后政策；编辑请求只含款级可改字段', () => {
    const detail = {
      id: 'G1',
      name: '商品',
      price_min: 10,
      price_max: 12,
      stock: 1,
      sku_count: 2,
      status: 'ON_SALE',
      off_shelf_reason: null,
      off_shelf_at: null,
      main_image_url: null,
      category: { l1_id: 'L1', l1_name: '一级', l2_id: 'L2', l2_name: '二级' },
      create_at: '2026-12-07 10:00:00',
      update_at: '2026-12-07 10:00:00',
      images: [],
      description: [],
      description_text: null,
      attributes: {},
      customization_description: null,
      aftersale_policy: '7 天可退换',
      skus: [],
      purchasable: false,
    }
    expect(goodsDetailData.safeParse(detail).success).toBe(true)
    expect(goodsDetailData.safeParse({ ...detail, aftersale_policy: undefined }).success).toBe(false)
    expect(
      goodsUpdateRequest.safeParse({
        name: '商品',
        category_id: 'L2',
        description: [{ type: 'TEXT', text: '描述' }],
        attributes: [],
        customization_description: '支持刻字',
        aftersale_policy: null,
      }).success,
    ).toBe(true)
    expect(goodsUpdateRequest.safeParse({ name: '商品' }).success).toBe(false)
  })

  it('分页与 JSON Schema 可生成', () => {
    const page = pageResponse(orderData)
    expect(page.safeParse({ items: [orderFixture], page: 1, page_size: 10, total: 1 }).success).toBe(true)
    const json = z.toJSONSchema(orderData)
    expect(json).toMatchObject({ type: 'object' })
  })
})
