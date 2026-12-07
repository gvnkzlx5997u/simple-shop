import { z } from 'zod'

import { goodsStatus, offShelfReason } from './enums'

export const addCartItemRequest = z.object({ goods_id: z.string() })
export type AddCartItemRequest = z.infer<typeof addCartItemRequest>

export const moveToFavoritesRequest = z.object({ goods_ids: z.array(z.string()) })
export type MoveToFavoritesRequest = z.infer<typeof moveToFavoritesRequest>

export const addFavoriteRequest = z.object({ goods_id: z.string() })
export type AddFavoriteRequest = z.infer<typeof addFavoriteRequest>

/** 购物车行没有数量：数量与勾选只存在前端 localStorage。 */
export const cartItemData = z.object({
  goods_id: z.string(),
  name: z.string(),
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

export const favoriteItemData = z.object({
  goods_id: z.string(),
  name: z.string(),
  price: z.number(),
  stock: z.number().int(),
  status: goodsStatus,
  off_shelf_reason: offShelfReason.nullable(),
  main_image_url: z.string().nullable(),
  detail_available: z.boolean(),
  favorited_at: z.string(),
})
export type FavoriteItemData = z.infer<typeof favoriteItemData>

export const favoriteStatusData = z.object({ favorited: z.boolean() })
export type FavoriteStatusData = z.infer<typeof favoriteStatusData>

