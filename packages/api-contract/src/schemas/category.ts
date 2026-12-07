import { z } from 'zod'

export const categoryRefData = z.object({
  l1_id: z.string(),
  l1_name: z.string(),
  l2_id: z.string(),
  l2_name: z.string(),
})
export type CategoryRefData = z.infer<typeof categoryRefData>

export type CategoryNodeData = {
  id: string
  name: string
  children: CategoryNodeData[]
}
export const categoryNodeData: z.ZodType<CategoryNodeData> = z.object({
  id: z.string(),
  name: z.string(),
  children: z.array(z.lazy(() => categoryNodeData)),
})

export const categoryData = z.object({
  id: z.string(),
  name: z.string(),
  parent_id: z.string().nullable(),
})
export type CategoryData = z.infer<typeof categoryData>

export const createCategoryL1Request = z.object({ name: z.string() })
export type CreateCategoryL1Request = z.infer<typeof createCategoryL1Request>

export const createCategoryL2Request = z.object({ l1_id: z.string(), name: z.string() })
export type CreateCategoryL2Request = z.infer<typeof createCategoryL2Request>

export const renameCategoryRequest = z.object({ name: z.string() })
export type RenameCategoryRequest = z.infer<typeof renameCategoryRequest>

