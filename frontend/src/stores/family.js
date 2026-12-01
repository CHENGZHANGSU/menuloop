/**
 * family store — requirement A02–A06.
 *
 * Scope note: this store holds the family profile, the member list, and the
 * current user's dietary preferences. It does NOT hold auth state (see
 * stores/auth.js) and does NOT hold inventory.
 *
 * Both `create` and `join` patch the auth store's user, because the server
 * returns the new `familyId`/`role` in the same response — refetching /auth/me
 * afterwards would be a wasted round-trip and a window where the router guard
 * sees a stale `familyId` and bounces to /setup.
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as familyApi from '../api/family.js'
import { useAuthStore } from './auth.js'

export const useFamilyStore = defineStore('family', () => {
  /* ---------------- state ---------------- */

  /** @type {import('vue').Ref<object|null>} */
  const family = ref(null)
  /** @type {import('vue').Ref<Array<object>>} */
  const members = ref([])
  /** @type {import('vue').Ref<object|null>} */
  const preferences = ref(null)

  const loading = ref(false)
  const saving = ref(false)

  /* ---------------- getters ---------------- */

  const inviteCode = computed(() => family.value?.inviteCode ?? '')

  /**
   * Authoritative demo flag — `FamilyView.isDemo` (contract 01 §2.2).
   * Populated by `GET /families/current` (contract v1.2, G3) or by create/join.
   * Note this is the FAMILY flag; `auth.isDemo` can only infer from the username.
   */
  const isDemoFamily = computed(() => family.value?.isDemo === true)

  /** Contract 03: the only-admin rule needs this to pre-hide the remove button. */
  const adminCount = computed(
    () => members.value.filter((m) => m.role === 'ADMIN').length,
  )

  /**
   * @param {string} userId
   * @returns {boolean} true when removing this member would violate 40920/40921
   */
  function canRemoveMember(userId) {
    const auth = useAuthStore()
    if (!auth.isAdmin) return false
    const target = members.value.find((m) => m.id === userId)
    if (!target) return false
    // 40921 — an admin cannot remove themselves.
    if (target.id === auth.user?.id) return false
    // 40920 — the last admin must survive.
    if (target.role === 'ADMIN' && adminCount.value <= 1) return false
    return true
  }

  /* ---------------- actions ---------------- */

  /**
   * POST /families — the creator becomes ADMIN (A02).
   * @param {string} name
   */
  async function create(name) {
    saving.value = true
    try {
      const data = await familyApi.create({ name })
      family.value = data.family
      // Patch auth immediately so the guard stops redirecting to /setup.
      useAuthStore().patchUser({
        familyId: data.family?.id ?? null,
        role: 'ADMIN',
      })
      return data.family
    } finally {
      saving.value = false
    }
  }

  /**
   * POST /families/join — the joiner becomes MEMBER (A03).
   * @param {string} code
   */
  async function join(code) {
    saving.value = true
    try {
      const data = await familyApi.join({ inviteCode: code })
      family.value = data.family
      useAuthStore().patchUser({
        familyId: data.user?.familyId ?? data.family?.id ?? null,
        role: data.user?.role ?? 'MEMBER',
      })
      return data.family
    } finally {
      saving.value = false
    }
  }

  /** GET /families/members */
  async function loadMembers() {
    loading.value = true
    try {
      const data = await familyApi.members()
      members.value = data.items ?? []
      return members.value
    } finally {
      loading.value = false
    }
  }

  /**
   * DELETE /families/members/{userId} — ADMIN only (A04).
   * @param {string} userId
   */
  async function removeMember(userId) {
    await familyApi.removeMember(userId)
    members.value = members.value.filter((m) => m.id !== userId)
  }

  /** POST /families/invite-code/refresh — invalidates the old code instantly (A04). */
  async function refreshInviteCode() {
    const data = await familyApi.refreshInviteCode()
    if (family.value) family.value = { ...family.value, inviteCode: data.inviteCode }
    else family.value = { inviteCode: data.inviteCode }
    return data.inviteCode
  }

  /** GET /users/me/preferences (A06) */
  async function loadPreferences() {
    const data = await familyApi.getPreferences()
    preferences.value = data.preferences ?? null
    return preferences.value
  }

  /**
   * PUT /users/me/preferences (A06).
   * `allergies` and `longTermAvoids` are hard-filter inputs — after saving them,
   * any cached recommendation/decision data is stale and should be refetched.
   * @param {object} next
   */
  async function savePreferences(next) {
    saving.value = true
    try {
      const data = await familyApi.savePreferences(next)
      preferences.value = data.preferences ?? null
      return preferences.value
    } finally {
      saving.value = false
    }
  }

  /**
   * POST /demo/reset — rebuild the demo family (requirement A07).
   *
   * ⚠️ THIS INVALIDATES THE CURRENT TOKEN. Verified against the backend source:
   * `DemoService.reset()` deletes every member of the demo family and then
   * re-seeds them, so the demo user comes back with a NEW id. The JWT carries the
   * old id, AuthInterceptor looks up the user on every request, finds nothing,
   * and rejects with 40101 — the user appears to be silently kicked out.
   *
   * So the session must be re-established immediately after a successful reset.
   * We re-login with the demo account (rather than just logging out) because the
   * only caller of this endpoint is a demo-mode user and being dropped on the
   * login screen mid-demo is exactly the wrong outcome.
   *
   * @returns {Promise<{ ok: boolean, reauthenticated: boolean }>}
   */
  async function resetDemo() {
    saving.value = true
    try {
      const data = await familyApi.resetDemo()
      const auth = useAuthStore()

      // Only the demo account can be re-established without asking for a
      // password. A non-demo caller keeps their own credentials, so we simply
      // drop the dead session and let the guard route them to /login.
      if (auth.isDemo || auth.user?.username === 'demo') {
        try {
          await auth.tryDemoLogin()
          family.value = null
          members.value = []
          preferences.value = null
          return { ok: data?.ok ?? true, reauthenticated: true }
        } catch {
          // Re-login failed (offline, seed race): fall back to a clean logout so
          // the app cannot keep using a token that is guaranteed to 401.
          await auth.logout()
          return { ok: data?.ok ?? true, reauthenticated: false }
        }
      }

      await auth.logout()
      return { ok: data?.ok ?? true, reauthenticated: false }
    } finally {
      saving.value = false
    }
  }

  function reset() {
    family.value = null
    members.value = []
    preferences.value = null
  }

  return {
    // state
    family,
    members,
    preferences,
    loading,
    saving,
    // getters
    inviteCode,
    isDemoFamily,
    adminCount,
    canRemoveMember,
    // actions
    create,
    join,
    loadMembers,
    removeMember,
    refreshInviteCode,
    loadPreferences,
    savePreferences,
    resetDemo,
    reset,
  }
})

export default useFamilyStore
