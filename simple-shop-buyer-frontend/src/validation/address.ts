import { LIMITS, phoneProblem, singleLineProblem } from '@simple-shop/api-contract/validation'

/*
 * 地址字段规则照后端 AddressRules + Bean Validation：
 *   收货人  ：非空、≤50 字（按码点）
 *   手机号  ：非空、≤20 字、只用数字与短横、7~20 位
 *   详细地址：非空、≤200 字（按码点）
 * 三项都是「一行文本」：拒绝换行、控制字符与尖括号。
 *
 * 手机号额外要求数字至少 7 位：后端的 [0-9-]{7,20} 允许 "-------" 这种全短横的值，
 * 等于没有电话。前端比后端严是安全的。
 */

export interface AddressForm {
  receiver_name: string
  receiver_phone: string
  detail_address: string
}

function singleLineError(raw: string, max: number, label: string): string {
  const problem = singleLineProblem(raw, max)
  if (problem === 'empty') return `请填${label}`
  if (problem === 'too-long') return `${label}最多 ${max} 字`
  if (problem === 'forbidden-char') return `${label}不能含换行、控制字符或尖括号`
  return ''
}

/** 返回空串表示通过，否则返回给用户看的具体原因。 */
export function validateAddress(form: AddressForm): string {
  const nameError = singleLineError(form.receiver_name, LIMITS.addressNameMax, '收货人')
  if (nameError) return nameError

  const phoneLine = singleLineProblem(form.receiver_phone, LIMITS.phoneMax)
  if (phoneLine === 'empty') return '请填手机号'
  if (phoneLine === 'too-long') return `手机号最多 ${LIMITS.phoneMax} 字`
  if (phoneLine === 'forbidden-char') return '手机号不能含换行、控制字符或尖括号'

  const phoneIssue = phoneProblem(form.receiver_phone)
  if (phoneIssue === 'bad-format') {
    return `手机号请填 ${LIMITS.phoneDigitsMin}~${LIMITS.phoneMax} 位，只能用数字和短横`
  }
  if (phoneIssue === 'too-few-digits') {
    return `手机号里至少要有 ${LIMITS.phoneDigitsMin} 位数字`
  }

  return singleLineError(form.detail_address, LIMITS.addressDetailMax, '详细地址')
}
