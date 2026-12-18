/**
 * Letters and digits without look-alikes (0/O, 1/l/I), so an admin can read the password to a
 * colleague without mistakes. 56 symbols × 16 characters ≈ 93 bits of randomness.
 */
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789'
export const TEMPORARY_PASSWORD_LENGTH = 16

/**
 * A random temporary password (spec F1 §4 "generate" button). Uses the browser's cryptographic
 * random source, never Math.random, and rejection sampling so every character is equally likely.
 */
export function generateTemporaryPassword(length = TEMPORARY_PASSWORD_LENGTH): string {
  const limit = 256 - (256 % ALPHABET.length) // bytes at or above this would favour some letters
  const result: string[] = []
  const bytes = new Uint8Array(length * 2)
  while (result.length < length) {
    crypto.getRandomValues(bytes)
    for (const byte of bytes) {
      if (byte < limit && result.length < length) {
        result.push(ALPHABET[byte % ALPHABET.length]!)
      }
    }
  }
  return result.join('')
}
