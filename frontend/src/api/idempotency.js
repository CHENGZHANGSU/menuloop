/**
 * Idempotency key ownership — lives at the business layer, not in the interceptor.
 *
 * THE PROBLEM THIS SOLVES
 * The request interceptor mints a NEW key on every write. That makes the key
 * useless as an idempotency guarantee across a retry: "Complete meal" times out,
 * the user taps Retry, a second distinct key is sent, and the server sees two
 * independent requests. For stock-deducting operations (F06 purchase intake,
 * F08 meal completion) that means a double deduction — which breaks the
 * acceptance criterion "duplicate submission must not double-count".
 *
 * THE RULE (contract v1.3, strategy A)
 *   - ONE key per logical operation, reused across retries
 *   - keep the key on failure  → the retry can be recognised by the server
 *   - drop the key on success  → the next intentional call is a new operation
 *   - the interceptor still generates a fallback key when a caller passes none,
 *     so a write can never go out unprotected
 *
 * Keys are scoped by an operation string (e.g. `meal:complete:m_01`) so two
 * different entities never share a key, while repeated attempts at the same
 * entity do.
 */

import { newIdempotencyKey } from './uuid.js'

/**
 * Local TTL, matching the backend's 24h window (contract v1.3).
 * After this, the backend has evicted its record, so a retained key would no
 * longer dedupe anything and is simply dropped to avoid unbounded growth.
 */
const KEY_TTL_MS = 24 * 60 * 60 * 1000

/** @type {Map<string, { key: string, createdAt: number }>} */
const pending = new Map()

/**
 * Get the retained key for an operation, or mint one.
 * @param {string} operation stable identifier for the logical operation
 * @returns {string}
 */
export function getOrCreateKey(operation) {
  const existing = pending.get(operation)
  if (existing) {
    if (Date.now() - existing.createdAt < KEY_TTL_MS) return existing.key
    // Stale beyond the server window: treat as a new operation.
    pending.delete(operation)
  }
  const key = newIdempotencyKey()
  pending.set(operation, { key, createdAt: Date.now() })
  return key
}

/**
 * Forget the key for an operation. Called after a SUCCESSFUL request so that a
 * later, deliberate call is not mistaken for a retry of this one.
 * @param {string} operation
 */
export function clearKey(operation) {
  pending.delete(operation)
}

/** Drop every retained key (logout, tests). */
export function clearAllKeys() {
  pending.clear()
}

/** @returns {string[]} operations currently holding a key (diagnostics/tests) */
export function pendingOperations() {
  return [...pending.keys()]
}

/**
 * Run a write under a stable idempotency key.
 *
 * The key is resolved BEFORE the call so a retry reuses it. It is cleared only on
 * success; any rejection leaves it in place, which is exactly what lets the
 * server recognise the retry.
 *
 * @template T
 * @param {string} operation e.g. `meal:complete:m_01`
 * @param {(config: { headers: Record<string, string> }) => Promise<T>} fn
 * @returns {Promise<T>}
 */
export async function withIdempotency(operation, fn) {
  const key = getOrCreateKey(operation)
  const config = { headers: { 'Idempotency-Key': key } }
  const result = await fn(config)
  clearKey(operation)
  return result
}
