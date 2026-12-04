/**
 * home store - requirements B01-B04, contract 02 sectionB (v1.6.0).
 *
 * WHAT THE SERVER OWNS, AND WHAT THIS STORE MUST NEVER DO
 * -------------------------------------------------------
 * The dashboard is a server-side aggregate. Every `todo` counter, every
 * `remainingDays` and every `storageStatus` arrives already computed (iron rule
 * 4), so this store is a projection: it names slices, it does not derive them.
 * In particular it never re-counts to-dos from other collections and never
 * recomputes "expires in N days" from a date - contract 12 section7 lists both as
 * forbidden.
 *
 * THE COUNTDOWN IS THE ONE PIECE OF ARITHMETIC, AND IT USES serverTime
 * ------------------------------------------------------------------
 * Contract 05 section4: `skew = Date.parse(serverTime) - Date.now()`, then
 * `remaining = Date.parse(deadline) - (Date.now() + skew)`. As of v1.6.0 the
 * dashboard carries a top-level `serverTime` (ruling B-b), so the home card can
 * show a live countdown without trusting the device clock. The skew is sampled
 * ONCE per payload via `createServerClock`, and `voteRemainingMs()` re-reads
 * `Date.now()` on each call so a view can tick it - exactly the contract
 * formula, no local deadline maths.
 *
 * `createServerClock(null)` degrades to "uncalibrated, skew 0" rather than
 * throwing, which is what a v1.5-era payload without `serverTime` looks like.
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as homeApi from '../api/home.js'
import { createServerClock } from '../utils/serverClock.js'

/** The zero shape, so a view never has to guard every counter. */
const EMPTY_TODO = Object.freeze({
  pendingVotes: 0,
  pendingPurchases: 0,
  pendingFeedbacks: 0,
})

export const useHomeStore = defineStore('home', () => {
  /* ---------------- state ---------------- */

  /** @type {import('vue').Ref<object|null>} */
  const dashboard = ref(null)
  const loading = ref(false)
  /** @type {import('vue').Ref<any|null>} an ApiError; kept for the view's copy */
  const error = ref(null)

  /* ---------------- slices ---------------- */

  /**
   * The current menu, in the `/menus/current` shape (ruling B-a):
   * `{ id, cycleId, targetDate, mealType, meals[], requiredIngredients[] }`.
   * `null` means the household has no confirmed menu yet.
   */
  const currentMenu = computed(() => dashboard.value?.currentMenu ?? null)

  /**
   * `storageStatus in {EXPIRED, NEAR_EXPIRY}`, server-sorted (EXPIRED first, then
   * by ascending `remainingDays`), capped at 5 by the backend (contract 02 sectionB).
   * `remainingDays` is NEGATIVE for expired batches - it is not clamped to 0,
   * and this store must not clamp it either.
   */
  const expiringIngredients = computed(() => dashboard.value?.expiringIngredients ?? [])

  /** Server counts. Rendered as-is, always. */
  const todo = computed(() => dashboard.value?.todo ?? EMPTY_TODO)

  /**
   * `{ decisionId, deadline, voted }` when the household is VOTING and the
   * caller has not voted; `null` otherwise. `voted` is this member's status,
   * not a household-wide one.
   */
  const pendingVote = computed(() => dashboard.value?.pendingVote ?? null)

  /** ISO-8601; the only legal countdown basis (v1.6.0 ruling B-b). */
  const serverTime = computed(() => dashboard.value?.serverTime ?? null)

  /** Clock built once per payload. `calibrated` is false on an older payload. */
  const clock = computed(() => createServerClock(serverTime.value))

  /* ---------------- derived flags (presentation only) ---------------- */

  const hasMenu = computed(() => Boolean(currentMenu.value))
  const hasExpiring = computed(() => expiringIngredients.value.length > 0)

  /** Total open items - the sum of the server's own numbers, not a re-count. */
  const todoCount = computed(
    () => todo.value.pendingVotes + todo.value.pendingPurchases + todo.value.pendingFeedbacks,
  )

  /**
   * A household with nothing at all yet: no menu, nothing expiring, nothing to
   * do. This is the Screen 77 "Welcome to MenuLoop" case from contract 12 section5,
   * and it is the only state in which the page shows guided first steps rather
   * than four (mostly empty) blocks.
   */
  const isFirstRun = computed(
    () => !hasMenu.value && !hasExpiring.value && todoCount.value === 0,
  )

  const meals = computed(() => currentMenu.value?.meals ?? [])
  const requiredIngredients = computed(() => currentMenu.value?.requiredIngredients ?? [])

  /* ---------------- countdown ---------------- */

  /**
   * Milliseconds until `pendingVote.deadline`, measured on the SERVER clock.
   * `null` when there is no open vote or the deadline cannot be parsed.
   *
   * The view is expected to call this from a computed that depends on a 1 Hz
   * tick, so the number advances; this store deliberately owns no interval (a
   * background tab would keep it alive for as long as the app is open).
   *
   * @returns {number|null}
   */
  function voteRemainingMs() {
    const vote = pendingVote.value
    if (!vote?.deadline) return null
    return clock.value.remainingMs(vote.deadline)
  }

  /** True when the server clock says the deadline has passed. */
  const voteClosed = computed(() => {
    const vote = pendingVote.value
    if (!vote?.deadline) return false
    return clock.value.isExpired(vote.deadline)
  })

  /* ---------------- actions ---------------- */

  /**
   * GET /api/home/dashboard.
   *
   * Rejects (and keeps `error` set) so the view can branch on the failure; it
   * does NOT clear `dashboard`, so a retry that fails leaves the previous render
   * intact instead of blanking the page.
   *
   * @returns {Promise<object>}
   */
  async function load() {
    loading.value = true
    error.value = null
    try {
      const data = await homeApi.dashboard()
      dashboard.value = data
      return data
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  /** Drop everything - used on sign-out by callers that want a clean slate. */
  function reset() {
    dashboard.value = null
    error.value = null
    loading.value = false
  }

  return {
    // state
    dashboard,
    loading,
    error,
    // slices
    currentMenu,
    expiringIngredients,
    todo,
    pendingVote,
    serverTime,
    clock,
    meals,
    requiredIngredients,
    // flags
    hasMenu,
    hasExpiring,
    todoCount,
    isFirstRun,
    voteClosed,
    voteRemainingMs,
    // actions
    load,
    reset,
  }
})

export default useHomeStore
