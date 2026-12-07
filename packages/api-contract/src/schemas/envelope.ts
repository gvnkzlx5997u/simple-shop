import { z } from 'zod'

export const fieldErrorData = z.object({
  field: z.string(),
  message: z.string(),
})
export type FieldErrorData = z.infer<typeof fieldErrorData>

/** 统一响应外壳：成功 code=0；业务拒绝多为 HTTP 200 + 非零码。errors 只在参数错误时出现。 */
export const apiResponse = <T extends z.ZodType>(data: T) =>
  z.object({
    code: z.number().int(),
    message: z.string(),
    data,
    errors: z.array(fieldErrorData).optional(),
  })
export type ApiResponse<T> = {
  code: number
  message: string
  data: T
  errors?: FieldErrorData[]
}

/** 分页响应：page 从 1 起，page_size 默认 10、上限 100。 */
export const pageResponse = <T extends z.ZodType>(item: T) =>
  z.object({
    items: z.array(item),
    page: z.number().int(),
    page_size: z.number().int(),
    total: z.number().int(),
  })
export type PageResponse<T> = {
  items: T[]
  page: number
  page_size: number
  total: number
}

