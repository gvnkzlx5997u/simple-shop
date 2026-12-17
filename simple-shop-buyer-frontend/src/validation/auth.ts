import { passwordProblem, phoneProblem } from '@simple-shop/api-contract/validation'

/**
 * 登录/重置密码表单校验，与后端 AccountRules 的手机号、密码规则保持同一口径。
 * 返回空串表示通过，否则返回给用户看的具体原因。
 */
export function validatePhone(raw: string): string {
  const problem = phoneProblem(raw)
  if (problem === 'empty') return '请填手机号'
  if (problem === 'too-long' || problem === 'bad-format') {
    return '手机号请填 7~20 位，只能用数字和短横'
  }
  if (problem === 'too-few-digits') return '手机号里至少要有 7 位数字'
  return ''
}

export function validateCode(raw: string): string {
  const value = raw.trim()
  if (!value) return '请填验证码'
  if (!/^\d{6}$/.test(value)) return '验证码为 6 位数字'
  return ''
}

export function validateNewPassword(raw: string, confirm: string): string {
  const problem = passwordProblem(raw)
  if (problem === 'empty') return '请填新密码'
  if (problem !== null) return '新密码至少 8 位'
  if (raw !== confirm) return '两次输入的新密码不一致'
  return ''
}
