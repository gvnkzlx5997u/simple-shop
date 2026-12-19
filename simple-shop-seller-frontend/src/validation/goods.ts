import { LIMITS, singleLineProblem } from '@simple-shop/api-contract/validation'

import { ApiCode } from '../api/types'
import type { DescriptionBlockRequest, GoodsSkuRequest, SpecItem } from '../api/types'
import { apiCodeMessage, M10 } from '../constants/messages'
import { countChars, fail, hasAngleBracket, ok, trimToNull } from './shared'
import type { Validated } from './shared'

export const GOODS_NAME_MAX_CHARS = LIMITS.goodsNameMax
/** 描述文本块的累计长度上限（各文本块合计，与后端口径一致）。 */
export const DESCRIPTION_TOTAL_MAX_CHARS = LIMITS.goodsDescriptionTotalMax
export const MAX_GALLERY_IMAGES = LIMITS.goodsGalleryMax
export const MAX_TOTAL_IMAGES = LIMITS.goodsImageTotalMax
/** 上传接口回填的媒体 URL 前缀；发布时的图片与描述媒体块都应指向它。 */
export const MEDIA_URL_PREFIX = '/media/'

/** 商品名称：必填；≤50 码点；拒尖括号与换行；返回 trim 后的值。违规 20012。 */
export function validateGoodsName(raw: string | null | undefined): Validated<string> {
  const value = trimToNull(raw)
  if (value === null) {
    return fail(ApiCode.PARAM_INVALID)
  }
  if (singleLineProblem(value, GOODS_NAME_MAX_CHARS) !== null) {
    return fail(ApiCode.GOODS_NAME_INVALID)
  }
  return ok(value)
}

/** 价格文本的形状：十进制或科学计数法（对应后端的 BigDecimal 构造口径）。 */
const PRICE_PATTERN = /^[+-]?([0-9]+([.][0-9]*)?|[.][0-9]+)([eE][+-]?[0-9]+)?$/

/** 上限 999999.99 对应的「分」值。 */
const PRICE_MAX_MINOR = 99999999n

/**
 * 价格：必填；0 < price ≤ 999999.99；最多两位小数（支持科学计数法书写）。
 * 缺失/非数字 → 50002；越界/小数位过多 → 20014。返回两位小数字符串。
 */
export function validatePrice(raw: string | null | undefined): Validated<string> {
  if (raw == null || raw.trim().length === 0) {
    return fail(ApiCode.PARAM_INVALID)
  }
  const text = raw.trim()
  if (!PRICE_PATTERN.test(text)) {
    return fail(ApiCode.PARAM_INVALID)
  }

  const negative = text.startsWith('-')
  const body = text.replace(/^[+-]/, '')
  const eIndex = body.search(/[eE]/)
  const mantissa = eIndex < 0 ? body : body.slice(0, eIndex)
  const exponent = eIndex < 0 ? 0 : Number(body.slice(eIndex + 1))
  const dotIndex = mantissa.indexOf('.')
  const intPart = dotIndex < 0 ? mantissa : mantissa.slice(0, dotIndex)
  const fracPart = dotIndex < 0 ? '' : mantissa.slice(dotIndex + 1)
  const digits = (intPart + fracPart).replace(/^0+/, '')

  const scale = fracPart.length - exponent
  if (scale > 2) {
    return fail(ApiCode.PRICE_INVALID)
  }
  if (digits.length === 0 || negative) {
    return fail(ApiCode.PRICE_INVALID)
  }
  // 先按数量级挡掉过大值，避免为超大指数构造巨大整数。
  if (digits.length - 1 - scale >= 6) {
    return fail(ApiCode.PRICE_INVALID)
  }
  const minor = BigInt(digits) * 10n ** BigInt(2 - scale)
  if (minor <= 0n || minor > PRICE_MAX_MINOR) {
    return fail(ApiCode.PRICE_INVALID)
  }
  return ok(formatMinor(minor))
}

/** 把「分」值格式化为两位小数的字符串。 */
function formatMinor(minor: bigint): string {
  const text = minor.toString().padStart(3, '0')
  return text.slice(0, -2) + '.' + text.slice(-2)
}

/** 发布库存：必填；整数且 ≥1。违规 20015。 */
export function validatePublishStock(raw: unknown): Validated<number> {
  if (typeof raw !== 'number' || !Number.isInteger(raw) || raw < 1) {
    return fail(ApiCode.STOCK_INVALID)
  }
  return ok(raw)
}

/** 调整库存：必填；整数且 ≥0（OFF_ZERO 商品改为 >0 提交即自动重新上架）。违规 20015。 */
export function validateAdjustStock(raw: unknown): Validated<number> {
  if (typeof raw !== 'number' || !Number.isInteger(raw) || raw < 0) {
    return fail(ApiCode.STOCK_INVALID)
  }
  return ok(raw)
}

/** 发布类别：必选二级类别；未选 → 50002（页面映射「请选择二级类别」）。 */
export function validateCategoryId(raw: string | null | undefined): Validated<string> {
  const value = trimToNull(raw)
  if (value === null) {
    return fail(ApiCode.PARAM_INVALID)
  }
  return ok(value)
}

/**
 * 描述块数组：可为空；逐块校验——TEXT 必须带文本（不含尖括号），IMAGE/VIDEO 必须带
 * 已上传的媒体 URL；所有文本块合计 ≤1000 码点。违规 20013。
 */
export function validateDescriptionBlocks(
  blocks: DescriptionBlockRequest[],
): Validated<DescriptionBlockRequest[]> {
  let total = 0
  for (const block of blocks) {
    if (block.type === 'TEXT') {
      const text = block.text
      if (text == null || text.trim().length === 0 || block.url != null) {
        return fail(ApiCode.GOODS_DESCRIPTION_INVALID)
      }
      if (hasAngleBracket(text)) {
        return fail(ApiCode.GOODS_DESCRIPTION_INVALID)
      }
      total += countChars(text)
      if (total > DESCRIPTION_TOTAL_MAX_CHARS) {
        return fail(ApiCode.GOODS_DESCRIPTION_INVALID)
      }
    } else {
      const url = trimToNull(block.url)
      if (url === null || block.text != null || !url.startsWith(MEDIA_URL_PREFIX)) {
        return fail(ApiCode.GOODS_DESCRIPTION_INVALID)
      }
    }
  }
  return ok(blocks)
}

/**
 * 图片选择：有图集必须先有主图（20018）；图集 ≤8 张（20017）；
 * 所有图片 URL 必须指向本服务媒体且不得重复（20016）。
 */
export function validateImageSelection(
  mainImage: string | null,
  gallery: string[],
): Validated<void> {
  const main = trimToNull(mainImage)
  if (main === null && gallery.length > 0) {
    return fail(ApiCode.MAIN_IMAGE_REQUIRED)
  }
  if (gallery.length > MAX_GALLERY_IMAGES) {
    return fail(ApiCode.IMAGE_LIMIT_EXCEEDED)
  }
  const seen = new Set<string>()
  for (const url of [main, ...gallery]) {
    if (url == null) {
      continue
    }
    if (!url.startsWith(MEDIA_URL_PREFIX) || seen.has(url)) {
      return fail(ApiCode.IMAGE_INVALID)
    }
    seen.add(url)
  }
  return ok(undefined)
}

export interface PublishFormInput {
  name: string
  categoryL1: string | null
  categoryL2: string | null
}

export interface PublishFormErrors {
  name?: string
  category?: string
}

export interface PublishFormValues {
  name: string
  categoryId: string
}

/**
 * 发布表单的款级字段：名称与类别。
 *
 * 价格与库存已经落到变体上，不再属于款；它们的校验见 `validateSkuRows`。
 */
export function validatePublishForm(form: PublishFormInput): {
  errors: PublishFormErrors
  values: PublishFormValues | null
} {
  const nameResult = validateGoodsName(form.name)
  const errors: PublishFormErrors = {
    name: nameResult.ok
      ? undefined
      : nameResult.code === ApiCode.PARAM_INVALID
        ? M10.nameRequired
        : apiCodeMessage(nameResult.code),
    category: form.categoryL1
      ? form.categoryL2
        ? undefined
        : M10.categoryL2Required
      : M10.categoryL1Required,
  }
  if (!nameResult.ok || !form.categoryL2) {
    return { errors, values: null }
  }
  return {
    errors,
    values: { name: nameResult.value, categoryId: form.categoryL2 },
  }
}

/** 商家编码最长 64 字（与库列宽一致）。 */
export const SKU_CODE_MAX_CHARS = 64

/** 一款最多 20 个变体。 */
export const MAX_SKUS_PER_GOODS = 20

/**
 * 规格与款级属性的上限，逐条对齐后端 `GoodsRules`。
 *
 * 前端先拦一遍：这些值超限时后端只回一个 20029/50002，不说是哪一行哪个字段，
 * 卖家对着「操作失败」找不出要改哪里。
 */
/** 定制描述与售后政策各自的上限（与后端 GoodsRules.MAX_CUSTOM_TEXT_LENGTH 一致）。 */
export const CUSTOM_TEXT_MAX_CHARS = LIMITS.goodsCustomTextMax

/**
 * 定制描述 / 售后政策：可选（留空返回 null）；≤500 码点、不含 < >。违规 20031。
 * 多行文案允许换行，所以不用 singleLineProblem。
 */
export function validateCustomText(raw: string | null | undefined): Validated<string | null> {
  const value = trimToNull(raw)
  if (value === null) {
    return ok(null)
  }
  if (countChars(value) > CUSTOM_TEXT_MAX_CHARS || hasAngleBracket(value)) {
    return fail(ApiCode.GOODS_CUSTOM_TEXT_INVALID)
  }
  return ok(value)
}

export const MAX_SPECS_PER_SKU = 5
export const SPEC_KEY_MAX_CHARS = 20
export const SPEC_VALUE_MAX_CHARS = 30
export const MAX_ATTRIBUTES = 20
export const ATTRIBUTE_KEY_MAX_CHARS = 20
export const ATTRIBUTE_VALUE_MAX_CHARS = 50

/** 一条规格的违规说明；合规返回 null。 */
function specProblem(spec: SpecItem): string | null {
  const keyProblem = singleLineProblem(spec.key, SPEC_KEY_MAX_CHARS)
  if (keyProblem === 'empty') {
    return '规格名不能为空'
  }
  if (keyProblem === 'too-long') {
    return `规格名最长 ${SPEC_KEY_MAX_CHARS} 字`
  }
  if (keyProblem === 'forbidden-char') {
    return '规格名不能包含 < > 或换行'
  }
  const valueProblem = singleLineProblem(spec.value, SPEC_VALUE_MAX_CHARS)
  if (valueProblem === 'empty') {
    return '规格值不能为空'
  }
  if (valueProblem === 'too-long') {
    return `规格值最长 ${SPEC_VALUE_MAX_CHARS} 字`
  }
  if (valueProblem === 'forbidden-char') {
    return '规格值不能包含 < > 或换行'
  }
  return null
}

/** 一行变体的规格是否合规：条数、单条规则、规格名不重复。 */
function specsProblem(specs: SpecItem[]): string | null {
  if (specs.length > MAX_SPECS_PER_SKU) {
    return `一个变体最多 ${MAX_SPECS_PER_SKU} 个规格`
  }
  const keys = new Set<string>()
  for (const spec of specs) {
    const problem = specProblem(spec)
    if (problem !== null) {
      return problem
    }
    const key = spec.key.trim()
    if (keys.has(key)) {
      return `规格名「${key}」重复了，同一款不能有两个同名规格`
    }
    keys.add(key)
  }
  return null
}

/** 发布页的一行款级属性。 */
export interface AttributeRowInput {
  key: string
  value: string
}

/**
 * 款级属性：可选；最多 20 项，名称 ≤20 字、内容 ≤50 字，名称不重复。
 *
 * 全空的行视为「还没填」直接忽略，只填一半才报错——免得卖家点开一行又放弃时发布不了。
 */
export function validateAttributes(rows: AttributeRowInput[]): {
  error?: string
  values: SpecItem[] | null
} {
  const filled = rows.filter((row) => row.key.trim() !== '' || row.value.trim() !== '')
  if (filled.length > MAX_ATTRIBUTES) {
    return { error: `商品属性最多 ${MAX_ATTRIBUTES} 项`, values: null }
  }
  const seen = new Set<string>()
  const values: SpecItem[] = []
  for (const [index, row] of filled.entries()) {
    const key = row.key.trim()
    const value = row.value.trim()
    if (key === '' || value === '') {
      return { error: `第 ${index + 1} 项属性：名称和内容都要填`, values: null }
    }
    if (countChars(key) > ATTRIBUTE_KEY_MAX_CHARS) {
      return { error: `第 ${index + 1} 项属性：名称最长 ${ATTRIBUTE_KEY_MAX_CHARS} 字`, values: null }
    }
    if (countChars(value) > ATTRIBUTE_VALUE_MAX_CHARS) {
      return { error: `第 ${index + 1} 项属性：内容最长 ${ATTRIBUTE_VALUE_MAX_CHARS} 字`, values: null }
    }
    if (hasAngleBracket(key) || hasAngleBracket(value)) {
      return { error: `第 ${index + 1} 项属性：不能包含 < > 或换行`, values: null }
    }
    if (seen.has(key)) {
      return { error: `属性名「${key}」重复了`, values: null }
    }
    seen.add(key)
    values.push({ key, value })
  }
  return { values }
}

/** 一个变体行：规格 + 价格 + 初始库存 + 可选编码。 */
export interface SkuRowInput {
  specs: SpecItem[]
  price: string
  stock: number | ''
  sku_code: string
}

export interface SkuRowError {
  index: number
  field: 'price' | 'stock' | 'code' | 'spec'
  message: string
}

/**
 * 逐行校验变体：价格、初始库存、编码唯一性。
 *
 * 规格的合法性（维度一致、组合唯一）由组合展开保证——页面上每一行都来自笛卡尔积，
 * 不会出现两行同规格或缺规格的半成品。
 */
export function validateSkuRows(rows: SkuRowInput[]): {
  errors: SkuRowError[]
  values: GoodsSkuRequest[] | null
} {
  const errors: SkuRowError[] = []
  const seenCodes = new Map<string, number>()
  const values: GoodsSkuRequest[] = []

  rows.forEach((row, index) => {
    // 规格先查：它不合法时后端整次请求回 20029，价格库存填得再对也没用。
    const specsMessage = specsProblem(row.specs)
    if (specsMessage !== null) {
      errors.push({ index, field: 'spec', message: specsMessage })
    }
    const priceResult = validatePrice(row.price)
    if (!priceResult.ok) {
      errors.push({
        index,
        field: 'price',
        message:
          priceResult.code === ApiCode.PARAM_INVALID
            ? M10.priceRequired
            : apiCodeMessage(priceResult.code),
      })
    }
    const stockResult = validatePublishStock(row.stock)
    if (!stockResult.ok) {
      errors.push({ index, field: 'stock', message: apiCodeMessage(stockResult.code) })
    }

    const code = trimToNull(row.sku_code)
    if (code !== null) {
      if (countChars(code) > SKU_CODE_MAX_CHARS) {
        errors.push({ index, field: 'code', message: `商家编码最长 ${SKU_CODE_MAX_CHARS} 字` })
      } else if (seenCodes.has(code)) {
        errors.push({ index, field: 'code', message: '商家编码不能与前面的变体重复' })
      } else {
        seenCodes.set(code, index)
      }
    }

    if (priceResult.ok && stockResult.ok) {
      values.push({
        price: Number(priceResult.value),
        stock: stockResult.value,
        ...(code === null ? {} : { sku_code: code }),
        ...(row.specs.length > 0 ? { specs: row.specs } : {}),
      })
    }
  })

  return errors.length > 0 ? { errors, values: null } : { errors, values }
}
