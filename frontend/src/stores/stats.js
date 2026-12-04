/**
 * stats store — requirements H01–H03 (P1, contract 02 §H v1.12.0).
 *
 * Each slice mirrors one documented response body:
 *   - ingredientUtilization (H01): window counts + utilizationRate + byCategory[]
 *   - recipePreference      (H02): topLoved[] + disputed[] with numeric counts
 *   - decisionCompletion    (H03): cycle counts + participation / consensus rates
 * Every `rate` is server-owned; the store only holds values and never recomputes
 * them (iron rule 4). The view owns formatting and the periodDays control.
 */

import { defineStore } from 'pinia'
import { ref } from 'vue'
import * as statsApi from '../api/stats.js'

export const useStatsStore = defineStore('stats', () => {
  const ingredientUtilization = ref(null)
  const recipePreference = ref(null)
  const decisionCompletion = ref(null)
  const loading = ref(false)
  const error = ref(null)

  /**
   * Load all three slices; a failure in one does not block the others.
   * `periodDays` is passed through to the H01 query as the statistics window.
   */
  async function loadAll(periodDays) {
    loading.value = true
    error.value = null
    try {
      const [a, b, c] = await Promise.allSettled([
        statsApi.ingredientUtilization(periodDays === undefined ? undefined : { periodDays }),
        statsApi.recipePreference(),
        statsApi.decisionCompletion(),
      ])
      if (a.status === 'fulfilled') ingredientUtilization.value = a.value
      if (b.status === 'fulfilled') recipePreference.value = b.value
      if (c.status === 'fulfilled') decisionCompletion.value = c.value
      const firstFailure = [a, b, c].find((r) => r.status === 'rejected')
      if (firstFailure) error.value = firstFailure.reason
      return { ingredientUtilization, recipePreference, decisionCompletion }
    } finally {
      loading.value = false
    }
  }

  return { ingredientUtilization, recipePreference, decisionCompletion, loading, error, loadAll }
})
