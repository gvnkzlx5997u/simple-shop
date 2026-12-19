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

/** 属性/规格项。请求用数组：JSON 对象的 key 在库内会被重排，顺序必须由数组承载。 */
export const specItem = z.object({
  key: z.string(),
  value: z.string(),
})
export type SpecItem = z.infer<typeof specItem>

/** 列表项。主图可空；在售时下架原因与下架时间为 null。价格与库存是变体的区间/合计。 */
export const goodsSummaryData = z.object({
  id: z.string(),
  name: z.string(),
  price_min: z.number(),
  price_max: z.number(),
  stock: z.number().int(),
  sku_count: z.number().int(),
  status: goodsStatus,
  off_shelf_reason: offShelfReason.nullable(),
  off_shelf_at: z.string().nullable(),
  main_image_url: z.string().nullable(),
  category: categoryRefData,
  create_at: z.string(),
  update_at: z.string(),
})
export type GoodsSummaryData = z.infer<typeof goodsSummaryData>

/** 一个变体：可下单的最小单位，可售性只由后端判定。 */
export const goodsSkuData = z.object({
  id: z.string(),
  sku_code: z.string().nullable(),
  specs: z.record(z.string(), z.string()),
  spec_text: z.string(),
  price: z.number(),
  stock: z.number().int(),
  purchasable: z.boolean(),
  image_url: z.string().nullable(),
})
export type GoodsSkuData = z.infer<typeof goodsSkuData>

/**
 * 详情。purchasable 等价于「款在售且任一变体有库存」，前端不自行推断。
 * description 是 Web 富文本块，description_text 是同一份内容的纯文本，供检索与 agent 使用。
 */
export const goodsDetailData = goodsSummaryData.extend({
  images: z.array(goodsImageData),
  description: z.array(descriptionBlockData),
  description_text: z.string().nullable(),
  attributes: z.record(z.string(), z.string()),
  /** 卖家自配的定制描述与售后政策：未配置时为 null（v2.1.2）。 */
  customization_description: z.string().nullable(),
  aftersale_policy: z.string().nullable(),
  skus: z.array(goodsSkuData),
  purchasable: z.boolean(),
})
export type GoodsDetailData = z.infer<typeof goodsDetailData>

/** 发布时的一个变体：价格与初始库存逐变体给，规格 key 集合在同一款内必须一致。 */
export const goodsSkuRequest = z.object({
  sku_code: z.string().optional(),
  price: z.number(),
  stock: z.number().int(),
  specs: z.array(specItem).optional(),
  image_url: z.string().optional(),
})
export type GoodsSkuRequest = z.infer<typeof goodsSkuRequest>

/** 发布：一次提交「一款 + N 个变体」。 */
export const goodsPublishRequest = z.object({
  name: z.string(),
  category_id: z.string(),
  description: z.array(descriptionBlockRequest).optional(),
  attributes: z.array(specItem).optional(),
  customization_description: z.string().nullable().optional(),
  aftersale_policy: z.string().nullable().optional(),
  skus: z.array(goodsSkuRequest),
  main_image: z.string().nullable().optional(),
  gallery_images: z.array(z.string()).optional(),
})
export type GoodsPublishRequest = z.infer<typeof goodsPublishRequest>

/**
 * 发布后编辑：款级可改字段的一次提交（PUT 全量替换这些字段）。
 * 不含 SKU、价格、库存与图片；名称与类别沿用发布时的规则。
 */
export const goodsUpdateRequest = z.object({
  name: z.string(),
  category_id: z.string(),
  description: z.array(descriptionBlockRequest).optional(),
  attributes: z.array(specItem).optional(),
  customization_description: z.string().nullable().optional(),
  aftersale_policy: z.string().nullable().optional(),
})
export type GoodsUpdateRequest = z.infer<typeof goodsUpdateRequest>

export const goodsStockRequest = z.object({ stock: z.number().int() })
export type GoodsStockRequest = z.infer<typeof goodsStockRequest>

export const goodsCategoryRequest = z.object({ category_id: z.string() })
export type GoodsCategoryRequest = z.infer<typeof goodsCategoryRequest>