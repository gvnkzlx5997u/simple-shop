import { z } from 'zod'

import { orderStatus, paymentChannel } from './enums'

export const buyerRefData = z.object({ id: z.string(), username: z.string() })
export type BuyerRefData = z.infer<typeof buyerRefData>

/** 下单单位是 SKU：同款不同规格可以同时出现在一张订单里。 */
export const placeOrderItem = z.object({ sku_id: z.string(), quantity: z.number().int() })
export type PlaceOrderItem = z.infer<typeof placeOrderItem>

export const placeOrderRequest = z.object({
  address_id: z.string(),
  items: z.array(placeOrderItem),
})
export type PlaceOrderRequest = z.infer<typeof placeOrderRequest>

export const orderPlacedData = z.object({
  order_id: z.string(),
  order_no: z.string(),
  total_amount: z.number(),
  status: orderStatus,
  create_at: z.string(),
  pay_deadline: z.string(),
})
export type OrderPlacedData = z.infer<typeof orderPlacedData>

/**
 * 订单头。收货三项是下单快照，V4 起三列 NOT NULL，因此这里不是可空字段；
 * 支付/物流类字段按状态先后出现，未到那一步为 null。
 */
export const orderData = z.object({
  order_id: z.string(),
  order_no: z.string(),
  status: orderStatus,
  total_amount: z.number(),
  item_count: z.number().int(),
  create_at: z.string(),
  update_at: z.string(),
  buyer: buyerRefData,
  receiver_name: z.string(),
  receiver_phone: z.string(),
  receiver_address: z.string(),
  payment_channel: paymentChannel.nullable(),
  paid_at: z.string().nullable(),
  pay_deadline: z.string().nullable(),
  carrier: z.string().nullable(),
  tracking_no: z.string().nullable(),
  logistics_remark: z.string().nullable(),
  refunded_amount: z.number(),
  aftersale_count: z.number().int(),
})
export type OrderData = z.infer<typeof orderData>

/** 订单项：SKU 引用、下单快照与数量。spec_text 是下单时的规格快照，历史订单为 null。 */
export const orderItemData = z.object({
  order_item_id: z.string(),
  sku_id: z.string(),
  spu_id: z.string(),
  goods_name: z.string(),
  spec_text: z.string().nullable(),
  unit_price: z.number(),
  quantity: z.number().int(),
  amount: z.number(),
})
export type OrderItemData = z.infer<typeof orderItemData>

export const orderItemsData = z.object({ items: z.array(orderItemData) })
export type OrderItemsData = z.infer<typeof orderItemsData>

/**
 * 买家给未发货订单补/改收货地址。只传地址簿条目的 address_id，
 * 不是直接传收货三项；地址必须属于当前买家。
 */
export const updateOrderAddressRequest = z.object({ address_id: z.string() })
export type UpdateOrderAddressRequest = z.infer<typeof updateOrderAddressRequest>

/** 补/改地址后的收货快照与更新时间；订单状态、金额、明细不变。 */
export const orderAddressData = z.object({
  order_id: z.string(),
  receiver_name: z.string(),
  receiver_phone: z.string(),
  receiver_address: z.string(),
  update_at: z.string(),
})
export type OrderAddressData = z.infer<typeof orderAddressData>

export const orderStatusData = z.object({
  order_id: z.string(),
  order_no: z.string(),
  status: orderStatus,
  update_at: z.string(),
})
export type OrderStatusData = z.infer<typeof orderStatusData>

export const payOrderRequest = z.object({ payment_channel: paymentChannel })
export type PayOrderRequest = z.infer<typeof payOrderRequest>

export const orderPaymentData = z.object({
  order_id: z.string(),
  order_no: z.string(),
  status: orderStatus,
  payment_channel: paymentChannel,
  paid_at: z.string(),
  redirect_url: z.string().nullable(),
})
export type OrderPaymentData = z.infer<typeof orderPaymentData>

export const shipLogisticsRequest = z.object({
  carrier: z.string(),
  tracking_no: z.string(),
  logistics_remark: z.string().nullable().optional(),
})
export type ShipLogisticsRequest = z.infer<typeof shipLogisticsRequest>

