/** 文本原语：与后端 TextRules / 各 Service 的判定口径保持一致。 */

/** 按码点计数（emoji 算 1），与后端 charCount、数据库字符数口径一致。 */
export function countChars(value: string): number {
  return Array.from(value).length
}

export function hasAngleBracket(value: string): boolean {
  return value.includes('<') || value.includes('>')
}

/** \\n 与 \\r 都算换行，避免 \\r\\n 漏网。 */
export function hasLineBreak(value: string): boolean {
  return value.includes('\n') || value.includes('\r')
}

/** 首尾 trim；空串收敛为 null（可选字段统一收敛为 null）。 */
export function trimToNull(raw: string | null | undefined): string | null {
  if (raw == null) {
    return null
  }
  const trimmed = raw.trim()
  return trimmed.length === 0 ? null : trimmed
}

export interface ControlCharOptions {
  /** 放行 \\n / \\r / \\t（多行字段），默认全部拒绝。 */
  allowLineBreaks?: boolean
}

/**
 * 是否含 ISO 控制字符（C0 与 C1，与 Java Character.isISOControl 同范围）。
 * 多行字段只放行换行、回车与制表符。
 */
export function hasControlChar(value: string, options: ControlCharOptions = {}): boolean {
  const allowLineBreaks = options.allowLineBreaks === true
  for (const char of value) {
    const code = char.codePointAt(0) ?? 0
    const isControl = code <= 0x1f || (code >= 0x7f && code <= 0x9f)
    if (!isControl) {
      continue
    }
    if (allowLineBreaks && (code === 0x0a || code === 0x0d || code === 0x09)) {
      continue
    }
    return true
  }
  return false
}

export type TextProblem = 'empty' | 'too-long' | 'forbidden-char'

/** 单行文本：必填、码点上限、拒控制字符与尖括号。 */
export function singleLineProblem(raw: string, max: number): TextProblem | null {
  const value = raw.trim()
  if (value.length === 0) {
    return 'empty'
  }
  if (countChars(value) > max) {
    return 'too-long'
  }
  if (hasControlChar(value) || hasAngleBracket(value)) {
    return 'forbidden-char'
  }
  return null
}

/** 多行文本：必填、码点上限、允许换行/回车/制表符，其余控制字符与尖括号拒绝。 */
export function multiLineProblem(raw: string, max: number): TextProblem | null {
  const value = raw.trim()
  if (value.length === 0) {
    return 'empty'
  }
  if (countChars(value) > max) {
    return 'too-long'
  }
  if (hasControlChar(value, { allowLineBreaks: true }) || hasAngleBracket(value)) {
    return 'forbidden-char'
  }
  return null
}
