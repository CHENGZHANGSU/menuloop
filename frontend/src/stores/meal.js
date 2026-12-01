/**
 * meal store — requirements F01/F08/F09. Skeleton.
 *
 * Completing a meal sends the quantities the user confirmed; the server decides
 * which batches to draw from and returns what it actually deducted (contract 04
 * §11). This store never plans deductions and never mutates inventory locally —
 * it just records the server's answer.
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as mealApi from '../api/meal.js'
import { MealStatus } from '../constants/enums.js'

export const useMealStore = defineStore('meal', () => {
  const currentMenu = ref(null)
  const history = ref([])
  const loading = ref(false)
  const completing = ref(false)
  const error = ref(null)

  const meals = computed(() => currentMenu.value?.meals ?? [])

  const pendingMeals = computed(() => meals.value.filter((m) => m.status === MealStatus.PENDING))

  const completedMeals = computed(() =>
    meals.value.filter((m) => m.status === MealStatus.COMPLETED),
  )

  /**
   * Meals that may still be rated (G01): completed and not cancelled.
   * Note a CANCELLED meal opens no feedback entry (rule "餐食取消").
   */
  const ratableMeals = computed(() => completedMeals.value)

  async function loadCurrent() {
    loading.value = true
    error.value = null
    try {
      const data = await mealApi.current()
      currentMenu.value = data.menu ?? null
      return currentMenu.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  /**
   * @param {string} mealId
   * @param {Array<{ ingredientId: string, quantity: string, unit: string }>} consumptions
   */
  async function complete(mealId, consumptions) {
    completing.value = true
    try {
      const data = await mealApi.complete(mealId, consumptions)
      applyMeal(data.meal)
      return data
    } finally {
      completing.value = false
    }
  }

  /**
   * Cancel a meal (F08). Never deducts stock.
   *
   * TOLERANCE FOR 40931: the backend asserts `status === PENDING` and returns
   * 40931 ("Meal already completed") for anything already terminal. When that
   * happens the user's intent — "this meal should not be executed" — is already
   * satisfied, so surfacing an error would be confusing.
   *
   * But 40931 does NOT say WHICH terminal state it is: it covers both CANCELLED
   * and COMPLETED, and a COMPLETED meal has ALREADY deducted stock. Guessing
   * "cancelled" locally would therefore be a lie that hides a real deduction.
   * So instead of inventing a state, we re-read the truth from the server.
   *
   * @param {string} mealId
   */
  async function cancel(mealId) {
    try {
      const data = await mealApi.cancel(mealId)
      applyMeal(data.meal)
      return data.meal
    } catch (e) {
      if (e?.code === 40931) {
        // Already terminal — fetch what it actually became rather than assume.
        await loadCurrent()
        const actual = meals.value.find((m) => m.id === mealId)
        return { ...(actual || { id: mealId }), alreadyHandled: true }
      }
      throw e
    }
  }

  async function loadHistory(params = {}) {
    const data = await mealApi.history(params)
    history.value = data.items ?? []
    return history.value
  }

  /** @param {object|undefined} next */
  function applyMeal(next) {
    if (!next || !currentMenu.value) return
    const rows = (currentMenu.value.meals ?? []).map((m) => (m.id === next.id ? next : m))
    currentMenu.value = { ...currentMenu.value, meals: rows }
  }

  return {
    currentMenu,
    history,
    loading,
    completing,
    error,
    meals,
    pendingMeals,
    completedMeals,
    ratableMeals,
    loadCurrent,
    complete,
    cancel,
    loadHistory,
  }
})
