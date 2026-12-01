/**
 * Session bridge — the single owner of the auth token in client memory.
 *
 * Why this module exists instead of reading `useAuthStore()` inside the axios
 * interceptor (as contracts/05 §1 sketches):
 *
 *   http.js ──imports──> auth store ──imports──> auth.js ──imports──> http.js
 *
 * That is a circular import. In ESM it "works" until the day one module is
 * evaluated first and the store binding is still in the temporal dead zone —
 * then a 401 during boot throws `Cannot access 'x' before initialization`.
 *
 * So the token lives here, in a leaf module with no project imports except the
 * storage helper. The auth store becomes a thin reactive mirror on top of it,
 * and http.js depends only downward. Behaviour required by the contract is
 * unchanged: the interceptor still sees the current token and still terminates
 * the session on 401.
 */

import { STORAGE_KEYS, getJson, setJson, removeRaw } from '../utils/storage.js'
import { clearAllKeys } from './idempotency.js'

/** @type {string|null} */
let token = null

/** @type {object|null} */
let user = null

/** @type {Set<(payload: {reason: string}) => void>} */
const listeners = new Set()

/** @type {boolean} */
let hydrated = false

/**
 * Load the persisted session into memory. Idempotent and cheap; called on
 * import-time boot by the auth store and again defensively by getToken().
 */
export function hydrateSession() {
  if (hydrated) return
  hydrated = true
  try {
    token = getJson(STORAGE_KEYS.token, null)
    user = getJson(STORAGE_KEYS.user, null)
  } catch {
    token = null
    user = null
  }
}

/** @returns {string|null} */
export function getToken() {
  if (!hydrated) hydrateSession()
  return token
}

/** @returns {object|null} the cached user ({id,nickname,familyId,role,...}) */
export function getUser() {
  if (!hydrated) hydrateSession()
  return user
}

/**
 * Persist and publish a new session.
 * @param {{ token?: string|null, user?: object|null }} next
 */
export function setSession(next) {
  hydrated = true
  if (next.token !== undefined) token = next.token
  if (next.user !== undefined) user = next.user
  setJson(STORAGE_KEYS.token, token)
  setJson(STORAGE_KEYS.user, user)
  notify('login')
}

/**
 * Overwrite only the cached user (e.g. after /families/join returns a new
 * familyId/role, or after preferences are saved).
 * @param {object|null} nextUser
 */
export function setUser(nextUser) {
  hydrated = true
  user = nextUser
  setJson(STORAGE_KEYS.user, user)
  notify('user-updated')
}

/**
 * Drop the session from memory and storage. Safe to call repeatedly, and safe to
 * call from inside a response interceptor (no store dependency, no throw).
 * @param {string} [reason]
 */
export function clearSession(reason = 'logout') {
  hydrated = true
  token = null
  user = null
  removeRaw(STORAGE_KEYS.token)
  removeRaw(STORAGE_KEYS.user)
  // Retained idempotency keys belong to the ending session. Keeping them would
  // let the next user inherit a key minted for a different family's operation
  // (the backend scopes records by familyId, so the worst case is a useless
  // entry — but leaking them across users is still wrong).
  clearAllKeys()
  notify(reason)
}

/**
 * Subscribe to session transitions. The auth store uses this to keep its
 * reactive state in sync with 401-triggered logouts that happen deep inside the
 * axios layer, where no store instance is reachable.
 *
 * @param {(payload: {reason: string}) => void} fn
 * @returns {() => void} unsubscribe
 */
export function onSessionChange(fn) {
  listeners.add(fn)
  return () => listeners.delete(fn)
}

/** @param {string} reason */
function notify(reason) {
  for (const fn of listeners) {
    try {
      fn({ reason })
    } catch {
      // A misbehaving listener must never break the interceptor chain.
    }
  }
}

/** Test/HMR convenience: forget listeners and the hydration flag. */
export function resetSessionBridge() {
  token = null
  user = null
  hydrated = false
  listeners.clear()
}
