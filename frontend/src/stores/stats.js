/**
 * stats store — requirements H01–H03 (P1). Skeleton.
 *
 * The three endpoints have no response schema in the contract yet (reported as
 * gap S6), so each slice is stored as an opaque object. The `provisional` flag on
 * the mock fixtures is carried through so a view can label the data as unconfirmed
 * instead of presenting invented numbers as fact.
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

  /** Load all three slices; a failure in one does not block the others. */
  async function loadAll() {
    loading.value = true
    error.value = null
    try {
      const [a, b, c] = await Promise.allSettled([
        statsApi.ingredientUtilization(),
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
