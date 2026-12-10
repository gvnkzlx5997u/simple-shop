import { LIMITS, passwordProblem, phoneProblem, usernameProblem } from '@simple-shop/api-contract/validation'

/*
 * 注册字段规则与后端 AccountRules 保持一致：
 *   用户名：非空、≤50 字（UTF-16）、不含空格/换行/尖括号
 *   密码  ：≥8 字（后端另有 UTF-8 ≤72 字节的限制，正常使用不会碰到）
 *   电话  ：7~20 位、只能用数字和短横
 *
 * 电话额外要求数字至少 7 位：后端的 [0-9-]{7,20} 允许 "-------" 这种全短横的值，
 * 等于没有电话。前端比后端严是安全的；根治仍需后端正则加一条。
 */

export interface RegisterForm {
  username: string
  password: string
  phone: string
}

/** 返回空串表示通过，否则返回给用户看的具体原因。 */
export function validateRegister(form: RegisterForm): string {
  const username = usernameProblem(form.username)
  if (username === 'empty') return '请填用户名'
  if (username === 'too-long') return `用户名最多 ${LIMITS.usernameMax} 个字符`
  if (username !== null) return '用户名不能包含空格、换行或尖括号'

  const password = passwordProblem(form.password)
  if (password === 'empty') return '请填密码'
  if (password !== null) return `密码至少 ${LIMITS.passwordMin} 位`

  const phone = phoneProblem(form.phone)
  if (phone === 'empty') return '请填电话'
  if (phone === 'too-long' || phone === 'bad-format') {
    return `电话请填 ${LIMITS.phoneDigitsMin}~${LIMITS.phoneMax} 位，只能用数字和短横`
  }
  if (phone === 'too-few-digits') {
    return `电话里至少要有 ${LIMITS.phoneDigitsMin} 位数字`
  }

  return ''
}
