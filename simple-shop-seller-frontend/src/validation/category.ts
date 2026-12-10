import { LIMITS, singleLineProblem } from '@simple-shop/api-contract/validation'

import { ApiCode } from '../api/types'
import { fail, ok, trimToNull } from './shared'
import type { Validated } from './shared'

export const CATEGORY_NAME_MAX_CHARS = LIMITS.categoryNameMax

/** 类别名：必填；≤50 码点；拒尖括号、换行与控制字符；返回 trim 后的值。违规 20003。 */
export function validateCategoryName(raw: string | null | undefined): Validated<string> {
  const value = trimToNull(raw)
  if (value === null) {
    return fail(ApiCode.PARAM_INVALID)
  }
  if (singleLineProblem(value, CATEGORY_NAME_MAX_CHARS) !== null) {
    return fail(ApiCode.CATEGORY_NAME_INVALID)
  }
  return ok(value)
}
