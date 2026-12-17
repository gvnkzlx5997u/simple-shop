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

export const phoneCodeSendRequest = z.object({
  phone: z.string(),
  purpose: z.enum(['LOGIN', 'RESET_PASSWORD']),
})
export type PhoneCodeSendRequest = z.infer<typeof phoneCodeSendRequest>

export const phoneCodeData = z.object({
  expire_at: z.string(),
  resend_after: z.number(),
})
export type PhoneCodeData = z.infer<typeof phoneCodeData>

export const phoneLoginRequest = z.object({
  phone: z.string(),
  code: z.string(),
})
export type PhoneLoginRequest = z.infer<typeof phoneLoginRequest>

export const phoneLoginData = z.object({
  token: z.string(),
  expire_at: z.string(),
  new_account: z.boolean(),
})
export type PhoneLoginData = z.infer<typeof phoneLoginData>

export const resetPasswordByPhoneRequest = z.object({
  phone: z.string(),
  code: z.string(),
  new_password: z.string(),
})
export type ResetPasswordByPhoneRequest = z.infer<typeof resetPasswordByPhoneRequest>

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
