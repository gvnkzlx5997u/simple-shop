import { z } from 'zod'

export const addressData = z.object({
  id: z.string(),
  receiver_name: z.string(),
  receiver_phone: z.string(),
  detail_address: z.string(),
  is_default: z.boolean(),
  create_at: z.string(),
  update_at: z.string(),
})
export type AddressData = z.infer<typeof addressData>

export const addressRequest = z.object({
  receiver_name: z.string(),
  receiver_phone: z.string(),
  detail_address: z.string(),
})
export type AddressRequest = z.infer<typeof addressRequest>

export const addressListData = z.object({ items: z.array(addressData) })
export type AddressListData = z.infer<typeof addressListData>

