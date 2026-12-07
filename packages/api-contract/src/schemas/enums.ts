import { z } from 'zod'

export const goodsStatus = z.enum(['ON_SALE', 'OFF_SHELF'])
export type GoodsStatus = z.infer<typeof goodsStatus>

export const offShelfReason = z.enum(['MANUAL', 'STOCK_ZERO', 'SOLD_OUT'])
export type OffShelfReason = z.infer<typeof offShelfReason>

export const orderStatus = z.enum([
  'PENDING_PAYMENT',
  'PAID',
  'CONFIRMED',
  'PREPARED',
  'SHIPPED',
  'COMPLETED',
  'CANCELED',
])
export type OrderStatus = z.infer<typeof orderStatus>

export const paymentChannel = z.enum(['BANK_CARD', 'CREDIT_CARD', 'ALIPAY', 'WECHAT'])
export type PaymentChannel = z.infer<typeof paymentChannel>

export const aftersaleStatus = z.enum(['PENDING', 'COMPLETED', 'CANCELED'])
export type AftersaleStatus = z.infer<typeof aftersaleStatus>

export const aftersaleResult = z.enum(['RETURN_AND_REFUND', 'REFUND_ONLY', 'EXCHANGE'])
export type AftersaleResult = z.infer<typeof aftersaleResult>

export const contentBlockType = z.enum(['TEXT', 'IMAGE', 'VIDEO'])
export type ContentBlockType = z.infer<typeof contentBlockType>

export const mediaPurpose = z.enum(['GOODS_IMAGE', 'DESCRIPTION_MEDIA'])
export type MediaPurpose = z.infer<typeof mediaPurpose>

export const mediaKind = z.enum(['IMAGE', 'VIDEO'])
export type MediaKind = z.infer<typeof mediaKind>

