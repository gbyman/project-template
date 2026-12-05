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

  it('allows 100 chars and rejects 101', () => {
    expect(passwordSchema.safeParse('a1'.repeat(50)).success).toBe(true)
    const result = passwordSchema.safeParse('a1'.repeat(50) + 'b')
    expect(result.success).toBe(false)
    expect(result.error?.issues[0].message).toBe(PASSWORD_RULE_MESSAGE)
  })
})
