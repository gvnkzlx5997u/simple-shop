import { z } from 'zod'

import { goodsStatus, offShelfReason } from './enums'

/** 加购：单位是 SKU（同款不同规格分别占一行）。 */
export const addCartItemRequest = z.object({ sku_id: z.string() })
export type AddCartItemRequest = z.infer<typeof addCartItemRequest>

export const moveToFavoritesRequest = z.object({ sku_ids: z.array(z.string()) })
export type MoveToFavoritesRequest = z.infer<typeof moveToFavoritesRequest>

/** 收藏：单位与购物车一致，也是 SKU。 */
export const addFavoriteRequest = z.object({ sku_id: z.string() })
export type AddFavoriteRequest = z.infer<typeof addFavoriteRequest>

/** 购物车行没有数量：数量与勾选只存在前端 localStorage。sku_id 用于移除与下单。 */
export const cartItemData = z.object({
  sku_id: z.string(),
  spu_id: z.string(),
  name: z.string(),
  spec_text: z.string(),
  price: z.number(),
  stock: z.number().int(),
  status: goodsStatus,
  off_shelf_reason: offShelfReason.nullable(),
  main_image_url: z.string().nullable(),
  selectable: z.boolean(),
  added_at: z.string(),
})
export type CartItemData = z.infer<typeof cartItemData>

export const cartListData = z.object({ items: z.array(cartItemData) })
export type CartListData = z.infer<typeof cartListData>

export const moveToFavoritesData = z.object({ moved_count: z.number().int() })
export type MoveToFavoritesData = z.infer<typeof moveToFavoritesData>

/** 收藏一行：按 SKU 收藏，展示款名 + 规格，价格是该变体的价格。 */
export const favoriteItemData = z.object({
  sku_id: z.string(),
  spu_id: z.string(),
  name: z.string(),
  spec_text: z.string(),
  price: z.number(),
  stock: z.number().int(),
  status: goodsStatus,
  off_shelf_reason: offShelfReason.nullable(),
  main_image_url: z.string().nullable(),
  detail_available: z.boolean(),
  favorited_at: z.string(),
})
export type FavoriteItemData = z.infer<typeof favoriteItemData>

/** 单件收藏状态也按 SKU 查询。 */
export const favoriteStatusData = z.object({ favorited: z.boolean() })
export type FavoriteStatusData = z.infer<typeof favoriteStatusData>