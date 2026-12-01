/**
 * decision store — requirements E01–E10. Skeleton.
 *
 * The countdown is the delicate part. Rule "投票截止" forbids trusting the device
 * clock, so this store keeps a `serverClock` built from the API's `serverTime`
 * and exposes `remainingMs()` / `isExpired()`. Views must read those and never
 * call `Date.now()` against `deadline` themselves.
 *
 * The store never classifies consensus or averages scores: `results` is rendered
 * exactly as received (iron rule 4).
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as decisionApi from '../api/decision.js'
import { createServerClock } from '../utils/serverClock.js'
import { CycleStatus, ACTIVE_CYCLE_STATUSES } from '../constants/enums.js'

export const useDecisionStore = defineStore('decision', () => {
  const cycle = ref(null)
  const progress = ref(null)
  const results = ref(null)
  const loading = ref(false)
  const voting = ref(false)
  const error = ref(null)

  /** @type {import('vue').Ref<ReturnType<typeof createServerClock>|null>} */
  const clock = ref(null)

  const hasActiveCycle = computed(
    () => Boolean(cycle.value) && ACTIVE_CYCLE_STATUSES.includes(cycle.value.status),
  )

  const isVoting = computed(() => cycle.value?.status === CycleStatus.VOTING)

  /**
   * The deadline the countdown should use.
   *
   * IMPORTANT: the vote screen (UI06) is driven by `/decisions/{id}/progress`,
   * which carries its own `deadline` + `serverTime` and does NOT populate
   * `cycle`. Reading only `cycle.deadline` would leave the countdown permanently
   * dead on the very screen that needs it, so the progress payload is consulted
   * as a fallback (and preferred when both are present, since it is fresher).
   *
   * @returns {string|null}
   */
  const deadline = computed(() => progress.value?.deadline ?? cycle.value?.deadline ?? null)

  /** True only when the server clock says so — never the local clock. */
  const isExpired = computed(() => {
    if (!clock.value || !deadline.value) return false
    return clock.value.isExpired(deadline.value)
  })

  /** @returns {number|null} milliseconds left per the server clock */
  function remainingMs() {
    if (!clock.value || !deadline.value) return null
    return clock.value.remainingMs(deadline.value)
  }

  /**
   * Rebuild the clock whenever a payload carrying `serverTime` arrives.
   * @param {string|undefined|null} serverTime
   */
  function calibrate(serverTime) {
    if (serverTime) clock.value = createServerClock(serverTime)
  }

  async function create(body) {
    loading.value = true
    try {
      const data = await decisionApi.create(body)
      cycle.value = data.cycle ?? null
      calibrate(data.cycle?.serverTime)
      return cycle.value
    } finally {
      loading.value = false
    }
  }

  async function publish(id) {
    const data = await decisionApi.publish(id)
    cycle.value = data.cycle ?? cycle.value
    calibrate(data.cycle?.serverTime)
    return cycle.value
  }

  /**
   * @param {string} id
   * @param {Array<{ recipeId: string, choice: string, vetoType?: string, reason?: string }>} votes
   */
  async function vote(id, votes) {
    voting.value = true
    error.value = null
    try {
      const data = await decisionApi.vote(id, votes)
      if (data?.progress) progress.value = { ...progress.value, ...data.progress }
      return data.progress
    } catch (e) {
      error.value = e
      throw e
    } finally {
      voting.value = false
    }
  }

  async function loadProgress(id) {
    loading.value = true
    try {
      const data = await decisionApi.progress(id)
      progress.value = data
      calibrate(data.serverTime)
      return data
    } finally {
      loading.value = false
    }
  }

  async function loadResults(id) {
    loading.value = true
    try {
      const data = await decisionApi.results(id)
      results.value = data
      return data
    } finally {
      loading.value = false
    }
  }

  async function confirm(id, recipeIds) {
    const data = await decisionApi.confirm(id, recipeIds)
    cycle.value = data.cycle ?? cycle.value
    return data.menu
  }

  async function restart(id) {
    const data = await decisionApi.restart(id)
    cycle.value = data.cycle ?? cycle.value
    return data.newCycleId
  }

  function reset() {
    cycle.value = null
    progress.value = null
    results.value = null
    clock.value = null
    error.value = null
  }

  return {
    cycle,
    progress,
    results,
    loading,
    voting,
    error,
    clock,
    deadline,
    hasActiveCycle,
    isVoting,
    isExpired,
    remainingMs,
    calibrate,
    create,
    publish,
    vote,
    loadProgress,
    loadResults,
    confirm,
    restart,
    reset,
  }
})
