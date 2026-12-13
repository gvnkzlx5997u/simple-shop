import { z } from 'zod'

import { aftersaleResult, aftersaleStatus } from './enums'

export const aftersaleData = z.object({
  aftersale_id: z.string(),
  aftersale_no: z.string(),
  order_id: z.string(),
  order_no: z.string(),
  order_item_id: z.string(),
  goods_name: z.string(),
  /** 下单时的规格快照，取自订单项；历史售后单为 null。 */
  spec_text: z.string().nullable(),
  title: z.string(),
  status: aftersaleStatus,
  result: aftersaleResult.nullable(),
  refund_amount: z.number().nullable(),
  refunded_at: z.string().nullable(),
  create_at: z.string(),
})
export type AftersaleData = z.infer<typeof aftersaleData>

export const aftersaleDetailData = aftersaleData.extend({
  description: z.string(),
  image_urls: z.array(z.string()),
  update_at: z.string(),
})
export type AftersaleDetailData = z.infer<typeof aftersaleDetailData>

/** 后端不强制 image_urls；前端申请时恒传数组，E2E 可省略。 */
export const aftersaleApplyRequest = z.object({
  order_item_id: z.string(),
  title: z.string(),
  description: z.string(),
  image_urls: z.array(z.string()).nullable().optional(),
})
export type AftersaleApplyRequest = z.infer<typeof aftersaleApplyRequest>

export const aftersaleAppliedData = z.object({
  aftersale_id: z.string(),
  aftersale_no: z.string(),
  status: aftersaleStatus,
  create_at: z.string(),
})
export type AftersaleAppliedData = z.infer<typeof aftersaleAppliedData>

export const aftersaleCompleteRequest = z.object({ result: aftersaleResult })
export type AftersaleCompleteRequest = z.infer<typeof aftersaleCompleteRequest>

