import { z } from 'zod'

export const buyerRegisterRequest = z.object({
  username: z.string(),
  password: z.string(),
  phone: z.string(),
})
export type BuyerRegisterRequest = z.infer<typeof buyerRegisterRequest>

export const buyerLoginRequest = z.object({
  username: z.string(),
  password: z.string(),
})
export type BuyerLoginRequest = z.infer<typeof buyerLoginRequest>

export const sellerLoginRequest = z.object({
  account: z.string(),
  password: z.string(),
})
export type SellerLoginRequest = z.infer<typeof sellerLoginRequest>

export const changePasswordRequest = z.object({
  old_password: z.string(),
  new_password: z.string(),
})
export type ChangePasswordRequest = z.infer<typeof changePasswordRequest>

export const authTokenData = z.object({
  token: z.string(),
  expire_at: z.string(),
})
export type AuthTokenData = z.infer<typeof authTokenData>

