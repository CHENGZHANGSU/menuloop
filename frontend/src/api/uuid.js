/**
 * RFC 4122 v4 UUID with a fallback that does not require a secure context.
 *
 * WHY THE FALLBACK MATTERS (this is a real deployment bug, not defensive noise):
 * `crypto.randomUUID()` is only available in a *secure context* — HTTPS or
 * localhost. Testing on a real phone against `vite dev` means loading
 * `http://192.168.x.x:5173`, which is NOT a secure context, so
 * `crypto.randomUUID` is `undefined` and every write request would throw before
 * it ever left the device. Contract 05 §1 uses it unconditionally; requirement
 * I01/verification demands the core flow work on Android and iOS phones, so a
 * fallback is mandatory here.
 *
 * `crypto.getRandomValues` IS available in insecure contexts, so we build v4 by
 * hand from 16 random bytes.
 */

/**
 * @returns {string} a v4 UUID, e.g. '3f2a...-...-4...-a...-...'
 */
export function newIdempotencyKey() {
  const c = typeof globalThis !== 'undefined' ? globalThis.crypto : undefined

  if (c && typeof c.randomUUID === 'function') {
    try {
      return c.randomUUID()
    } catch {
      // Fall through to the manual implementation below.
    }
  }

  const bytes = new Uint8Array(16)
  if (c && typeof c.getRandomValues === 'function') {
    c.getRandomValues(bytes)
  } else {
    // Last resort: Math.random is not cryptographically strong, but an
    // Idempotency-Key only needs to be unique per device session, not secret.
    for (let i = 0; i < 16; i += 1) bytes[i] = Math.floor(Math.random() * 256)
  }

  // Set version (4) and variant (10xx) bits, per RFC 4122 §4.4.
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80

  const hex = []
  for (let i = 0; i < 16; i += 1) hex.push(bytes[i].toString(16).padStart(2, '0'))

  return (
    hex.slice(0, 4).join('') +
    '-' +
    hex.slice(4, 6).join('') +
    '-' +
    hex.slice(6, 8).join('') +
    '-' +
    hex.slice(8, 10).join('') +
    '-' +
    hex.slice(10, 16).join('')
  )
}
