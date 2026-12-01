/**
 * Safe localStorage wrapper.
 *
 * Why this exists: iOS Safari in Private Browsing mode exposes `localStorage`
 * but THROWS on `setItem` (QuotaExceededError). Reading can also throw in some
 * embedded webviews. Contract 07 §5 item 7 requires graceful degradation to an
 * in-memory store, otherwise the whole app crashes on first render.
 *
 * Degradation semantics: if persistence fails, the session still works for the
 * current tab; the user simply has to log in again after closing it.
 */

let available = null
const memory = new Map()

function probe() {
  if (available !== null) return available
  try {
    if (typeof localStorage === 'undefined') {
      available = false
      return available
    }
    const key = '__menuloop_probe__'
    localStorage.setItem(key, '1')
    localStorage.removeItem(key)
    available = true
  } catch {
    available = false
  }
  return available
}

/** @returns {boolean} true when writes are actually persisted. */
export function isPersistent() {
  return probe()
}

/**
 * @param {string} key
 * @param {string|null|undefined} fallback
 * @returns {string|null}
 */
export function getRaw(key, fallback = null) {
  if (probe()) {
    try {
      const value = localStorage.getItem(key)
      return value === null ? fallback : value
    } catch {
      // fall through to memory
    }
  }
  return memory.has(key) ? memory.get(key) : fallback
}

/**
 * @param {string} key
 * @param {string} value
 * @returns {boolean} whether the value was persisted to localStorage
 */
export function setRaw(key, value) {
  memory.set(key, value)
  if (!probe()) return false
  try {
    localStorage.setItem(key, value)
    return true
  } catch {
    return false
  }
}

/** @param {string} key */
export function removeRaw(key) {
  memory.delete(key)
  if (!probe()) return
  try {
    localStorage.removeItem(key)
  } catch {
    // ignore: memory copy already removed
  }
}

/**
 * Read and JSON-parse a value. Corrupt or unparsable content yields the fallback
 * instead of throwing, so a stale/hand-edited entry can never brick the app.
 *
 * @param {string} key
 * @param {*} fallback
 */
export function getJson(key, fallback = null) {
  const raw = getRaw(key, null)
  if (raw === null) return fallback
  try {
    return JSON.parse(raw)
  } catch {
    removeRaw(key)
    return fallback
  }
}

/**
 * @param {string} key
 * @param {*} value
 * @returns {boolean}
 */
export function setJson(key, value) {
  try {
    return setRaw(key, JSON.stringify(value))
  } catch {
    return false
  }
}

/** Storage keys used across the app. Kept here so they cannot drift. */
export const STORAGE_KEYS = Object.freeze({
  token: 'menuloop.token',
  user: 'menuloop.user',
})
