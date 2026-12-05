import { describe, expect, it } from 'vitest'
import { PASSWORD_RULE_MESSAGE, passwordSchema } from './password'

describe('passwordSchema', () => {
  it.each(['abcdefghij1', '1234567890!', 'abcdefghi!', 'Admin1234!'])('accepts two kinds: %s', (pw) => {
    expect(passwordSchema.safeParse(pw).success).toBe(true)
  })

  it.each(['abcdefghijk', '12345678901', '!!!!!!!!!!!', 'Abc123!', 'a         '])(
    'rejects short or single kind: %s',
    (pw) => {
      const result = passwordSchema.safeParse(pw)
      expect(result.success).toBe(false)
      expect(result.error?.issues[0].message).toBe(PASSWORD_RULE_MESSAGE)
    },
  )

  it('limits to 72 UTF-8 bytes like bcrypt (Hangul counts 3)', () => {
    expect(passwordSchema.safeParse('a1'.repeat(36)).success).toBe(true)
    expect(passwordSchema.safeParse('가'.repeat(20) + 'a1').success).toBe(true)
    for (const pw of ['a1'.repeat(36) + 'b', '가'.repeat(24) + 'a1']) {
      const result = passwordSchema.safeParse(pw)
      expect(result.success).toBe(false)
      expect(result.error?.issues[0].message).toBe(PASSWORD_RULE_MESSAGE)
    }
  })
})
