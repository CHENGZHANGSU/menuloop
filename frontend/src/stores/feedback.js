/**
 * feedback store — requirements G01–G08 (contract 02 §G, v1.11.0).
 *
 * Every history row carries a `feedbackId` (contract v1.2 G1), so edit and
 * remove are always addressable: the store issues `PUT /feedback/{feedbackId}`
 * and `DELETE /feedback/{feedbackId}` directly. There is no "cannot edit"
 * workaround and no local id synthesis.
 *
 * Nothing here decides ratings, likes, disputes or expiry dates: `commonLikes`,
 * `takingABreak[].until` and all history values are server-owned (iron rule 4).
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as feedbackApi from '../api/feedback.js'

export const useFeedbackStore = defineStore('feedback', () => {
  /** @type {import('vue').Ref<Array<object>>} */
  const myHistory = ref([])
  /** @type {import('vue').Ref<Array<object>>} */
  const pendingFeedbacks = ref([])
  /** @type {import('vue').Ref<object|null>} */
  const familyPreferences = ref(null)
  const loading = ref(false)
  const submitting = ref(false)
  const error = ref(null)

  const isEmpty = computed(() => myHistory.value.length === 0)

  /**
   * Compatibility getter retained for the runtime suite: true when at least one
   * history row carries the contract's `feedbackId`. No view consults this to
   * hide an edit control — every row is addressed by its own `feedbackId`.
   */
  const canEdit = computed(() => myHistory.value.some((f) => Boolean(f.feedbackId)))

  /**
   * @param {{ mealId: string, recipeId: string, rating: string,
   *          reason?: string|null, note?: string|null }} body
   */
  async function submit(body) {
    submitting.value = true
    error.value = null
    try {
      const data = await feedbackApi.submit(body)
      return data.feedback
    } catch (e) {
      error.value = e
      throw e
    } finally {
      submitting.value = false
    }
  }

  /**
   * Modify an existing rating (G08). All fields are optional; `note` is passed
   * through unchanged. The row is keyed by `feedbackId` everywhere.
   *
   * @param {string} feedbackId
   * @param {{ rating?: string, reason?: string|null, note?: string|null }} body
   */
  async function update(feedbackId, body) {
    if (!feedbackId) throw new Error('feedbackId is required to edit a rating')
    const data = await feedbackApi.update(feedbackId, body)
    const i = myHistory.value.findIndex((f) => f.feedbackId === feedbackId)
    if (i >= 0) myHistory.value[i] = { ...myHistory.value[i], ...data.feedback }
    return data.feedback
  }

  /**
   * Remove a rating (ruling G-a). The server also deletes the derived
   * TEMPORARY_DISLIKE; the client only drops the row after a successful DELETE.
   *
   * @param {string} feedbackId
   * @returns {Promise<{ ok: true }>}
   */
  async function remove(feedbackId) {
    if (!feedbackId) throw new Error('feedbackId is required to remove a rating')
    const data = await feedbackApi.remove(feedbackId)
    myHistory.value = myHistory.value.filter((f) => f.feedbackId !== feedbackId)
    return data
  }

  /**
   * @param {string} memberId
   */
  async function loadMine(memberId) {
    loading.value = true
    error.value = null
    try {
      const data = await feedbackApi.member(memberId)
      myHistory.value = data.items ?? []
      return myHistory.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  async function loadFamilyPreferences() {
    loading.value = true
    error.value = null
    try {
      const data = await feedbackApi.familyPreferences()
      familyPreferences.value = data
      return data
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  /**
   * Memory hints for a candidate (G07).
   * @param {string} recipeId
   */
  async function loadHints(recipeId) {
    const data = await feedbackApi.hints(recipeId)
    return data.hints ?? []
  }

  return {
    myHistory,
    pendingFeedbacks,
    familyPreferences,
    loading,
    submitting,
    error,
    isEmpty,
    canEdit,
    submit,
    update,
    remove,
    loadMine,
    loadFamilyPreferences,
    loadHints,
  }
})
