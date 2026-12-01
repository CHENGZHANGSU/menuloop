/**
 * recommend store — requirements D02–D08. Skeleton.
 *
 * `candidates` is stored in exactly the order the server returned; no client-side
 * re-sorting by `matchScore` (iron rule 4 — the ranking is the backend's).
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as recommendApi from '../api/recommend.js'

export const useRecommendStore = defineStore('recommend', () => {
  const candidates = ref([])
  const generating = ref(false)
  const error = ref(null)
  const generatedAt = ref(null)
  const usedAi = ref(false)
  /** true when the server could only produce fewer than 3 candidates (D02). */
  const shortfall = ref(false)
  const scene = ref('NORMAL')
  const excludedRecipeIds = ref([])

  const isEmpty = computed(() => candidates.value.length === 0)

  /**
   * @param {{ targetDate: string, mealType: string, memberIds: string[], scene?: string }} body
   */
  async function generate(body) {
    generating.value = true
    error.value = null
    try {
      const data = await recommendApi.generate(body)
      candidates.value = data.candidates ?? []
      generatedAt.value = data.generatedAt ?? null
      usedAi.value = Boolean(data.usedAi)
      shortfall.value = Boolean(data.shortfall)
      scene.value = body.scene ?? 'NORMAL'
      return candidates.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      generating.value = false
    }
  }

  /**
   * D07 — replace the candidate set. The server re-applies dietary restrictions,
   * so the response may be smaller than what was requested.
   * @param {string[]} recipeIds
   */
  async function adjust(recipeIds) {
    generating.value = true
    try {
      const data = await recommendApi.adjust({ recipeIds })
      const next = data.candidates ?? []
      // Recipes we asked for but did not get back were filtered out server-side.
      const returned = new Set(next.map((c) => c.recipeId))
      excludedRecipeIds.value = recipeIds.filter((id) => !returned.has(id))
      candidates.value = next
      return next
    } finally {
      generating.value = false
    }
  }

  function reset() {
    candidates.value = []
    generatedAt.value = null
    usedAi.value = false
    shortfall.value = false
    excludedRecipeIds.value = []
  }

  return {
    candidates,
    generating,
    error,
    generatedAt,
    usedAi,
    shortfall,
    scene,
    excludedRecipeIds,
    isEmpty,
    generate,
    adjust,
    reset,
  }
})
