import { describe, expect, it } from 'vitest'

import {
  validateCode,
  validateNewPassword,
  validatePhone,
} from '../../src/validation/auth'

describe('validatePhone', () => {
  it('合法手机号通过，带短横也通过', () => {
    expect(validatePhone('13800138000')).toBe('')
    expect(validatePhone('138-0013-8000')).toBe('')
  })

  it('空、长度不对、字符非法与数字不足都给出原因', () => {
    expect(validatePhone('')).toBe('请填手机号')
    expect(validatePhone('12345')).toBe('手机号请填 7~20 位，只能用数字和短横')
    expect(validatePhone('1380013800a')).toBe('手机号请填 7~20 位，只能用数字和短横')
    expect(validatePhone('-------')).toBe('手机号里至少要有 7 位数字')
  })
})

describe('validateCode', () => {
  it('六位数字通过，空或格式不对给出原因', () => {
    expect(validateCode('123456')).toBe('')
    expect(validateCode('')).toBe('请填验证码')
    expect(validateCode('12345')).toBe('验证码为 6 位数字')
    expect(validateCode('12345a')).toBe('验证码为 6 位数字')
  })
})

describe('validateNewPassword', () => {
  it('至少 8 位且两次一致才通过', () => {
    expect(validateNewPassword('NewPass@1', 'NewPass@1')).toBe('')
    expect(validateNewPassword('', '')).toBe('请填新密码')
    expect(validateNewPassword('short', 'short')).toBe('新密码至少 8 位')
    expect(validateNewPassword('NewPass@1', 'NewPass@2')).toBe('两次输入的新密码不一致')
  })
})
