import { z } from 'zod'

export const customerSummaryData = z.object({
  id: z.string(),
  username: z.string(),
  phone: z.string(),
  create_at: z.string(),
})
export type CustomerSummaryData = z.infer<typeof customerSummaryData>

export const customerDetailData = customerSummaryData
export type CustomerDetailData = z.infer<typeof customerDetailData>

