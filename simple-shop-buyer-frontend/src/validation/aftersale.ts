import {
  LIMITS,
  multiLineProblem,
  singleLineProblem,
} from '@simple-shop/api-contract/validation'

/*
 * 售后申请字段规则照后端 BuyerAftersaleServiceImpl：
 *   标题：非空、≤100 字（码点）、一行文本
 *   描述：非空、≤1000 字（码点）、允许换行与制表符（买家会分几条写）
 *   图片：≤9 张，JPG/PNG，单张 ≤5MB
 * 两者都拒绝尖括号；控制字符按各自口径拒。
 */

export const MAX_AFTERSALE_IMAGES = LIMITS.aftersaleImagesMax
export const IMAGE_MAX_BYTES = LIMITS.aftersaleImageMaxBytes

export interface AftersaleForm {
  title: string
  description: string
}

/** 返回空串表示通过，否则返回给用户看的具体原因。 */
export function validateAftersale(form: AftersaleForm): string {
  const title = singleLineProblem(form.title, LIMITS.aftersaleTitleMax)
  if (title === 'empty') return '请填标题'
  if (title === 'too-long') return `标题最多 ${LIMITS.aftersaleTitleMax} 字`
  if (title !== null) return '标题不能含换行、控制字符或尖括号'

  const description = multiLineProblem(form.description, LIMITS.aftersaleDescMax)
  if (description === 'empty') return '请填描述'
  if (description === 'too-long') return `描述最多 ${LIMITS.aftersaleDescMax} 字`
  if (description !== null) return '描述不能含尖括号或异常控制字符'

  return ''
}

/**
 * 上传前的本地筛查。后端按魔数判定，这里只能看 MIME 与扩展名——
 * 目的是早点给出可读提示，真正的判定仍以后端为准。
 */
export function validateAftersaleImage(file: { name: string; type: string; size: number }): string {
  const byType = file.type === 'image/jpeg' || file.type === 'image/png'
  const byName = /\.(jpe?g|png)$/i.test(file.name)
  if (!byType && !(file.type === '' && byName)) return '图片只能是 JPG 或 PNG'
  if (file.size > IMAGE_MAX_BYTES) return '单张图片不能超过 5MB'
  return ''
}
