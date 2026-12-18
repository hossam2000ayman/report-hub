import { describe, expect, it } from 'vitest'
import { generateTemporaryPassword } from '@/utils/temporaryPassword'

describe('temporary password generator (spec F1 §4 "generate")', () => {
  it('US01_meetsThePasswordPolicyAndAvoidsLookAlikes', () => {
    for (let i = 0; i < 200; i++) {
      const password = generateTemporaryPassword()
      expect(password).toHaveLength(16) // ≥ 10 characters, ≤ 72 bytes (ASCII)
      expect(password).toMatch(/^[A-HJ-NP-Za-km-z2-9]+$/) // no 0, O, 1, l, I
    }
  })

  it('US01_isDifferentEachTime', () => {
    const passwords = new Set(Array.from({ length: 100 }, () => generateTemporaryPassword()))
    expect(passwords.size).toBe(100)
  })
})
