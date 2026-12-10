import { describe, expect, it } from 'vitest'

import {
  LIMITS,
  countChars,
  hasControlChar,
  multiLineProblem,
  passwordProblem,
  phoneProblem,
  singleLineProblem,
  trimToNull,
  usernameProblem,
} from '../src/validation'

describe('text primitives', () => {
  it('按码点计数', () => {
    expect(countChars('😀a')).toBe(2)
    expect(countChars('👨‍👩‍👧')).toBe(5)
  })

  it('控制字符：单行全拒，多行放行 \\n \\r \\t', () => {
    expect(hasControlChar('a\u0000b')).toBe(true)
    expect(hasControlChar('a\tb')).toBe(true)
    expect(hasControlChar('a\tb', { allowLineBreaks: true })).toBe(false)
    expect(hasControlChar('a\u0085b')).toBe(true)
  })

  it('单行/多行判定', () => {
    expect(singleLineProblem('  ', 50)).toBe('empty')
    expect(singleLineProblem('a'.repeat(51), 50)).toBe('too-long')
    expect(singleLineProblem('a\nb', 50)).toBe('forbidden-char')
    expect(multiLineProblem('a\nb\tc', 50)).toBeNull()
    expect(multiLineProblem('a\u0000b', 50)).toBe('forbidden-char')
    expect(trimToNull('   ')).toBeNull()
  })
})

describe('field rules', () => {
  it('密码按 UTF-16 计长', () => {
    expect(passwordProblem('')).toBe('empty')
    expect(passwordProblem('1234567')).toBe('too-short')
    expect(passwordProblem('12345678')).toBeNull()
    expect(passwordProblem('😀'.repeat(4))).toBeNull()
  })

  it('用户名与电话', () => {
    expect(usernameProblem('  ')).toBe('empty')
    expect(usernameProblem('a'.repeat(51))).toBe('too-long')
    expect(usernameProblem('has space')).toBe('forbidden-char')
    expect(phoneProblem('')).toBe('empty')
    expect(phoneProblem('abc1234')).toBe('bad-format')
    expect(phoneProblem('-------')).toBe('too-few-digits')
    expect(phoneProblem('1'.repeat(21))).toBe('too-long')
    expect(phoneProblem('138-0013-8000')).toBeNull()
  })

  it('上限集中在一处', () => {
    expect(LIMITS.phoneMax).toBe(20)
    expect(LIMITS.aftersaleImagesMax).toBe(9)
    expect(LIMITS.carrierMax).toBe(50)
  })
})
