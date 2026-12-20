import { countChars } from './text'

/** 与后端各 Rules/DTO 对齐的字段上限；改这里之前先对 Java 源码。 */
export const LIMITS = {
  usernameMax: 50,
  passwordMin: 8,
  phoneDigitsMin: 7,
  phoneMax: 20,
  addressNameMax: 50,
  addressDetailMax: 200,
  aftersaleTitleMax: 100,
  aftersaleDescMax: 1000,
  aftersaleImagesMax: 9,
  aftersaleImageMaxBytes: 5 * 1024 * 1024,
  goodsNameMax: 50,
  goodsDescriptionTotalMax: 1000,
  goodsCustomTextMax: 500,
  goodsGalleryMax: 8,
  goodsImageTotalMax: 9,
  categoryNameMax: 50,
  carrierMax: 50,
  trackingNoMax: 500,
  logisticsRemarkMax: 500,
} as const

export type FieldProblem =
  | 'empty'
  | 'too-short'
  | 'too-long'
  | 'forbidden-char'
  | 'bad-format'
  | 'too-few-digits'

/** 买家注册用户名：非空、UTF-16 长度 ≤50、不含空白与尖括号（后端 AccountRules 口径）。 */
export function usernameProblem(raw: string): FieldProblem | null {
  const value = raw.trim()
  if (value.length === 0) {
    return 'empty'
  }
  if (value.length > LIMITS.usernameMax) {
    return 'too-long'
  }
  if (/[\s<>]/.test(value)) {
    return 'forbidden-char'
  }
  return null
}

/** 密码：必填；按 UTF-16 长度计下限（后端 String.length 口径）。 */
export function passwordProblem(raw: string): FieldProblem | null {
  if (raw.trim().length === 0) {
    return 'empty'
  }
  if (raw.length < LIMITS.passwordMin) {
    return 'too-short'
  }
  return null
}

const PHONE_PATTERN = /^[0-9-]{7,20}$/

/**
 * 电话/手机号：必填、≤20 位、只允许数字与短横、数字至少 7 位。
 * 最后一条比后端正则严：全短横等于没有电话，属于脏数据。
 */
export function phoneProblem(raw: string): FieldProblem | null {
  const value = raw.trim()
  if (value.length === 0) {
    return 'empty'
  }
  if (countChars(value) > LIMITS.phoneMax) {
    return 'too-long'
  }
  if (!PHONE_PATTERN.test(value)) {
    return 'bad-format'
  }
  if ((value.match(/[0-9]/g) ?? []).length < LIMITS.phoneDigitsMin) {
    return 'too-few-digits'
  }
  return null
}
