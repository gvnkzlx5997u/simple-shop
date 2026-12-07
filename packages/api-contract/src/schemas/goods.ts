import { z } from 'zod'

import { categoryRefData } from './category'
import { contentBlockType, goodsStatus, offShelfReason } from './enums'

export const goodsImageData = z.object({
  url: z.string(),
  is_main: z.boolean(),
  sort_no: z.number().int(),
})
export type GoodsImageData = z.infer<typeof goodsImageData>

export const descriptionBlockData = z.object({
  type: contentBlockType,
  text: z.string().nullable(),
  url: z.string().nullable(),
})
export type DescriptionBlockData = z.infer<typeof descriptionBlockData>

export const descriptionBlockRequest = z.object({
  type: contentBlockType,
  text: z.string().nullable().optional(),
  url: z.string().nullable().optional(),
})
export type DescriptionBlockRequest = z.infer<typeof descriptionBlockRequest>

/** 列表项。主图可空；在售时下架原因与下架时间为 null。 */
export const goodsSummaryData = z.object({
  id: z.string(),
  name: z.string(),
  price: z.number(),
  stock: z.number().int(),
  status: goodsStatus,
  off_shelf_reason: offShelfReason.nullable(),
  off_shelf_at: z.string().nullable(),
  main_image_url: z.string().nullable(),
  category: categoryRefData,
  create_at: z.string(),
  update_at: z.string(),
})
export type GoodsSummaryData = z.infer<typeof goodsSummaryData>

/** 详情。purchasable 由后端判定（在售且有库存），前端不自行推断。 */
export const goodsDetailData = goodsSummaryData.extend({
  images: z.array(goodsImageData),
  description: z.array(descriptionBlockData),
  purchasable: z.boolean(),
})
export type GoodsDetailData = z.infer<typeof goodsDetailData>

export const goodsPublishRequest = z.object({
  name: z.string(),
  price: z.number(),
  stock: z.number().int(),
  category_id: z.string(),
  description: z.array(descriptionBlockRequest).optional(),
  main_image: z.string().nullable().optional(),
  gallery_images: z.array(z.string()).optional(),
})
export type GoodsPublishRequest = z.infer<typeof goodsPublishRequest>

export const goodsStockRequest = z.object({ stock: z.number().int() })
export type GoodsStockRequest = z.infer<typeof goodsStockRequest>

export const goodsCategoryRequest = z.object({ category_id: z.string() })
export type GoodsCategoryRequest = z.infer<typeof goodsCategoryRequest>

