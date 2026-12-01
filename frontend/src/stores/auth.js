/**
 * auth store — the single source of truth for "who is logged in".
 *
 * DESIGN NOTE (why this is a mirror, not the owner):
 * The token physically lives in `src/api/session.js`, because the axios request
 * interceptor needs it and importing a Pinia store from inside http.js would
 * create a circular import (http → store → api/auth → http). So the bridge owns
 * the value and the persistence, and this store owns the *reactive* projection
 * of it plus the UI-facing actions.
 *
 * The consequence worth knowing: a session that dies deep inside axios (a 401 on
 * any request) updates `session.js` directly. This store subscribes via
 * `onSessionChange()` so `isAuthenticated` flips even when nobody called
 * `logout()` explicitly.
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as authApi from '../api/auth.js'
import {
  clearSession,
  getToken,
  getUser,
  setSession,
  setUser,
  onSessionChange,
} from '../api/session.js'

export const useAuthStore = defineStore('auth', () => {
  /* ---------------- state ---------------- */

  const token = ref(getToken())
  const user = ref(getUser())
  const loading = ref(false)

  /* ---------------- getters ---------------- */

  const isAuthenticated = computed(() => Boolean(token.value))

  /**
   * `familyId` is an explicit `null` when the user has not joined a family
   * (contract v1.1 removed global non_null inclusion). We test with `== null`
   * rather than `=== undefined` so both a genuine null and a missing field are
   * treated as "no family" — the check the router guard needs.
   */
  const hasFamily = computed(() => user.value?.familyId != null && user.value.familyId !== '')

  const isAdmin = computed(() => user.value?.role === 'ADMIN')

  /**
   * Is this the demo account (requirement A07)?
   *
   * IMPORTANT — corrected after checking the backend DTOs: `isDemo` lives on
   * `FamilyView` (the family), NOT on `UserView` (the user). `/auth/login` and
   * `/auth/me` return a user, so `user.isDemo` is ALWAYS undefined here, and a
   * getter reading it would silently answer `false` forever.
   *
   * Until `/families/current` (contract v1.2, G3) is loaded into the family
   * store, the only reliable client-side signal is the demo account's username.
   * `isDemoFamily` in the family store is the authoritative flag once available.
   */
  const isDemo = computed(
    () => user.value?.isDemo === true || user.value?.username === 'demo',
  )

  const displayName = computed(() => user.value?.nickname || user.value?.username || '')

  /* ---------------- internal helpers ---------------- */

  /**
   * Pull the new session out of the bridge and into reactive state.
   * @param {{ token?: string|null, user?: object|null }} payload
   */
  function syncFromPayload(payload) {
    if (payload.token !== undefined) token.value = payload.token
    if (payload.user !== undefined) user.value = payload.user
  }

  // A 401 anywhere in the app clears the bridge; mirror it here so the UI reacts.
  onSessionChange(({ reason }) => {
    if (reason === 'unauthorized' || reason === 'logout') {
      token.value = null
      user.value = null
    } else if (reason === 'login' || reason === 'user-updated') {
      token.value = getToken()
      user.value = getUser()
    }
  })

  /* ---------------- actions ---------------- */

  /**
   * POST /auth/login, then persist the session.
   * @param {{ username: string, password: string }} credentials
   * @returns {Promise<object>} the logged-in user
   */
  async function login(credentials) {
    loading.value = true
    try {
      const data = await authApi.login(credentials)
      setSession({ token: data.token, user: data.user })
      syncFromPayload({ token: data.token, user: data.user })
      return data.user
    } finally {
      loading.value = false
    }
  }

  /**
   * POST /auth/register. The backend returns a token immediately, so a freshly
   * registered user is logged in but has `familyId: null` and `role: null` —
   * the router guard will send them to /setup.
   * @param {{ username: string, password: string, nickname: string }} body
   * @returns {Promise<object>}
   */
  async function register(body) {
    loading.value = true
    try {
      const data = await authApi.register(body)
      setSession({ token: data.token, user: data.user })
      syncFromPayload({ token: data.token, user: data.user })
      return data.user
    } finally {
      loading.value = false
    }
  }

  /**
   * Requirement A07 — one-click demo access.
   * Delegates to the normal login path so there is exactly one place that can
   * mint a session (a separate code path would drift).
   * @returns {Promise<object>}
   */
  async function tryDemoLogin() {
    return login({
      username: authApi.DEMO_ACCOUNT.username,
      password: authApi.DEMO_ACCOUNT.password,
    })
  }

  /**
   * Clear the session locally and tell the server (best effort).
   *
   * The backend token is stateless, so a failed /auth/logout must NOT prevent a
   * local logout — otherwise an offline user could never sign out.
   */
  async function logout() {
    try {
      if (getToken()) await authApi.logout()
    } catch {
      // Intentionally swallowed: logout must always succeed locally.
    } finally {
      clearSession('logout')
      token.value = null
      user.value = null
    }
  }

  /**
   * Rebuild the session on app boot.
   *
   * Called once from the router (or main.js later). Behaviour:
   *  - no token            → nothing to do, stay logged out
   *  - token + /auth/me ok → refresh user (familyId/role may have changed since
   *                          the token was issued, e.g. joined a family on
   *                          another device — requirement I05)
   *  - token + 401         → the interceptor already cleared the session; report
   *                          'expired' so the caller can redirect to /login
   *  - token + other error → keep the stale session (offline grace) and report
   *                          'degraded'; the next real request will re-evaluate
   *
   * @returns {Promise<'anonymous'|'authenticated'|'expired'|'degraded'>}
   */
  async function restore() {
    const existing = getToken()
    if (!existing) {
      token.value = null
      user.value = null
      return 'anonymous'
    }

    token.value = existing
    user.value = getUser()

    try {
      const data = await authApi.me()
      const nextUser = data?.user ?? null
      setUser(nextUser)
      user.value = nextUser
      return 'authenticated'
    } catch (error) {
      if (error?.isAuth) {
        // The response interceptor has already dropped the token from storage.
        token.value = null
        user.value = null
        return 'expired'
      }
      // Network/server trouble: keep what we have rather than kicking the user
      // out over a transient blip. The guard will still allow navigation.
      return 'degraded'
    }
  }

  /**
   * Merge a partial user object (e.g. `/families` returns the new familyId+role)
   * without needing a full /auth/me round-trip.
   * @param {Partial<object>} patch
   */
  function patchUser(patch) {
    const next = { ...(user.value || {}), ...(patch || {}) }
    setUser(next)
    user.value = next
  }

  /** Local-only reset, used by tests and by /setup when a session is unusable. */
  function reset() {
    clearSession('logout')
    token.value = null
    user.value = null
  }

  return {
    // state
    token,
    user,
    loading,
    // getters
    isAuthenticated,
    hasFamily,
    isAdmin,
    isDemo,
    displayName,
    // actions
    login,
    register,
    tryDemoLogin,
    logout,
    restore,
    patchUser,
    reset,
  }
})

export default useAuthStore
