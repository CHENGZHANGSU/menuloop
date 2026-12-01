/**
 * feedback store — requirements G01–G08. Skeleton.
 *
 * KNOWN CONTRACT GAP (reported as B6): the member-history payload carries no
 * feedback `id`, but `PUT /feedback/{feedbackId}` needs one. So `canEdit` is
 * false until the server supplies an id; the UI must hide the edit control rather
 * than issue a request to /feedback/undefined.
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
   * True when the history rows actually carry an id, i.e. when G08 editing is
   * reachable through the documented API.
   */
  const canEdit = computed(() => myHistory.value.some((f) => Boolean(f.id)))

  /**
   * @param {{ mealId: string, recipeId: string, rating: string, reason?: string }} body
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
   * @param {string} feedbackId
   * @param {{ rating?: string, reason?: string }} body
   */
  async function update(feedbackId, body) {
    if (!feedbackId) {
      // Guard rail: never issue /feedback/undefined (see the B6 gap).
      throw new Error('Feedback id is required to edit a rating')
    }
    const data = await feedbackApi.update(feedbackId, body)
    const i = myHistory.value.findIndex((f) => f.id === feedbackId)
    if (i >= 0) myHistory.value[i] = { ...myHistory.value[i], ...data.feedback }
    return data.feedback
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
    const data = await feedbackApi.familyPreferences()
    familyPreferences.value = data
    return data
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
    loadMine,
    loadFamilyPreferences,
    loadHints,
  }
})
