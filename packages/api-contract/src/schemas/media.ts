import { z } from 'zod'

import { mediaKind } from './enums'

export const mediaUploadData = z.object({
  url: z.string(),
  kind: mediaKind,
  size_bytes: z.number().int(),
})
export type MediaUploadData = z.infer<typeof mediaUploadData>

