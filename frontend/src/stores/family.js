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

  /**
   * GET /families/current — the family itself, including the invite code.
   *
   * Needed because `create`/`join` only populate `family` in the tab where the
   * action happened: after a reload the store is empty and the invite-code panel
   * would render a blank code. `/auth/me` cannot fill this in either (it returns
   * a user, and the user carries no invite code), so this is its own call.
   *
   * A 40301 here means "authenticated but not in a family" — a legitimate state
   * on the way to /setup, not an error worth toasting, so the caller decides.
   */
  async function loadFamily() {
    const data = await familyApi.current()
    family.value = data.family ?? null
    return family.value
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
   * POST /demo/reset — rebuild the demo family's BUSINESS data (requirement A07).
   *
   * AUTHENTICATION IS REQUIRED. `DemoController.reset` calls
   * `CurrentUserContext.requireUserId()` + `requireFamilyId()`, so:
   *   - no token            → 40101
   *   - token but no family → 40301 (a brand-new account cannot reset)
   *   - any logged-in user  → allowed; the effect is scoped to the demo family
   * Everything this store sends therefore goes through the normal authenticated
   * axios instance — do not add a `skipAuth`-style path here.
   *
   * THE SESSION SURVIVES. Earlier versions of this comment claimed the reset
   * destroyed the demo user's id and invalidated the JWT. That is NOT what the
   * backend does: `DemoService.ensureUser()` looks the user up by username and
   * updates it in place ("不删除、不重建：ID 保持不变"), and `clearBusinessData()`
   * only deletes menus/meals/votes/batches/feedback — never `app_user`.
   * Verified by driving the real endpoint: `reset` → same userId, and the
   * pre-reset token still resolves through `/auth/me`.
   *
   * So there is no re-login and no logout here. Re-authenticating would be
   * actively worse: it silently rotates the user's token and would kick a
   * non-demo caller (a hackathon judge poking the button) out of their own
   * account for no reason.
   *
   * The caller must still refetch whatever it was showing — the family's
   * inventory, menus and votes are genuinely gone after a reset.
   *
   * @returns {Promise<{ ok: boolean }>}
   */
  async function resetDemo() {
    saving.value = true
    try {
      const data = await familyApi.resetDemo()
      // Business data under the demo family was deleted and re-seeded; every
      // cached slice that belongs to it is now stale.
      family.value = null
      members.value = []
      preferences.value = null
      return { ok: data?.ok ?? true }
    } finally {
      saving.value = false
    }
  }

  function reset() {
    family.value = null
    members.value = []
    preferences.value = null
  }

  /**
   * Patch the in-memory family from a settings write (e.g. rename), avoiding a
   * full /families/current round-trip.
   * @param {object|null} next
   */
  function patchFamily(next) {
    if (next) family.value = { ...(family.value || {}), ...next }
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
    loadFamily,
    loadMembers,
    removeMember,
    refreshInviteCode,
    loadPreferences,
    savePreferences,
    resetDemo,
    reset,
    patchFamily,
  }
})

export default useFamilyStore
