/**
 * Mock switch.
 *
 * The switch is a single env var so flipping to the real backend is a config
 * change, not a code change:
 *
 *   VITE_USE_MOCK=false  → always use the real backend
 *   VITE_USE_MOCK=true   → always use fixtures (offline UI demo, no server)
 *   (unset)              → REAL BACKEND by default
 *
 * DEFAULT IS REAL. The auth/family endpoints are live and verified, so the login
 * path must exercise the true network stack. Mocking by default would hide real
 * contract mismatches behind green fixtures — exactly the failure this layering
 * exists to prevent.
 *
 * The fixtures are still wired for the modules whose endpoints do not exist yet
 * (C/D/E/F): opt in with `VITE_USE_MOCK=true` to develop those screens offline.
 */

import { mockAdapter } from './adapter.js'

/**
 * @returns {boolean}
 */
export function isMockEnabled() {
  const flag = import.meta.env && import.meta.env.VITE_USE_MOCK
  return flag === 'true'
}

export { mockAdapter }
export * as mockData from './data.js'
