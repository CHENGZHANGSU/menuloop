/**
 * meal store — requirements F01/F08/F09/F10. Contract 02 §F v1.10.0.
 *
 * Completing a meal sends the quantities the user confirmed (or nothing, which
 * lets the server derive them from the recipe — F-b); the server decides which
 * batches to draw from and returns what it actually deducted (contract 04 §11).
 * This store never plans deductions and never mutates inventory locally — it just
 * records the server's answer.
 *
 * `menuStatus` is a SERVER-DERIVED field (04 §17, added in v1.10.0 because `Menu`
 * has no status column). It is read here and never recomputed: counting pending
 * meals locally would drift from the server the moment two tabs act at once.
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as mealApi from '../api/meal.js'
import { MealStatus } from '../constants/enums.js'

/**
 * `menuStatus` values that mean "this menu is finished — no execution buttons".
 * `PARTIAL` belongs here: every meal is terminal (some completed, some cancelled),
 * there is nothing left to do. `IN_PROGRESS` does NOT: pending meals remain.
 * `PENDING` obviously does not.
 */
const FINISHED_MENU_STATUSES = Object.freeze(['COMPLETED', 'CANCELLED', 'PARTIAL'])

export const useMealStore = defineStore('meal', () => {
  const currentMenu = ref(null)
  const history = ref([])
  const loading = ref(false)
  const completing = ref(false)
  const claiming = ref(false)
  const error = ref(null)

  /** The menu id this store currently holds — `null` means "whatever is current". */
  const loadedMenuId = ref(null)

  const meals = computed(() => currentMenu.value?.meals ?? [])

  const requiredIngredients = computed(() => currentMenu.value?.requiredIngredients ?? [])

  /**
   * The server's derived status (04 §17). Never computed from `meals[]` here.
   * @type {import('vue').ComputedRef<'PENDING'|'IN_PROGRESS'|'COMPLETED'|'CANCELLED'|'PARTIAL'|null>}
   */
  const menuStatus = computed(() => currentMenu.value?.menuStatus ?? null)

  /**
   * True when the menu has finished as a whole. Used to hide the execution
   * buttons (04 §17). An unknown/absent status is treated as "not finished", so a
   * backend that has not yet rolled out `menuStatus` does not lock the user out —
   * the per-meal `status` gate still prevents illegal actions.
   */
  const isMenuFinished = computed(
    () => menuStatus.value !== null && FINISHED_MENU_STATUSES.includes(menuStatus.value),
  )

  const pendingMeals = computed(() => meals.value.filter((m) => m.status === MealStatus.PENDING))

  const completedMeals = computed(() =>
    meals.value.filter((m) => m.status === MealStatus.COMPLETED),
  )

  const cancelledMeals = computed(() =>
    meals.value.filter((m) => m.status === MealStatus.CANCELLED),
  )

  /**
   * Meals that may still be rated (G01): completed and not cancelled.
   * Note a CANCELLED meal opens no feedback entry (rule "meal cancelled").
   */
  const ratableMeals = computed(() => completedMeals.value)

  /** Has any meal been claimed? Drives the "No cook yet" card on UI08. */
  const hasCook = computed(() => meals.value.some((m) => m.assigneeId != null))

  async function loadCurrent() {
    loading.value = true
    error.value = null
    try {
      const data = await mealApi.current()
      currentMenu.value = data.menu ?? null
      loadedMenuId.value = currentMenu.value?.id ?? null
      return currentMenu.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  /**
   * GET /menus/{menuId} — load ONE menu by id (contract v1.10.0 F-a).
   *
   * This is what makes `/menu/detail/:menuId` honest: the route carries an id, so
   * the page must fetch that id. Falling back to `/menus/current` would render a
   * different menu than the URL says with no indication.
   *
   * @param {string} menuId
   */
  async function loadMenu(menuId) {
    const id = String(menuId ?? '')
    if (!id) throw new Error('menuId is required')
    loading.value = true
    error.value = null
    try {
      const data = await mealApi.getMenu(id)
      currentMenu.value = data.menu ?? null
      loadedMenuId.value = currentMenu.value?.id ?? id
      return currentMenu.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  /** Re-read whichever menu is currently held (used after optimistic failures). */
  async function reload() {
    if (loadedMenuId.value) return loadMenu(loadedMenuId.value)
    return loadCurrent()
  }

  /**
   * @param {string} mealId
   * @param {Array<{ ingredientId: string, quantity: string, unit: string }>} [consumptions]
   *   Omit to let the server derive them from the recipe (F-b / 04 §11.1).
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
   * 40931 ("Meal already completed", or "Meal already finished" on the cancel
   * path — 02 §F b7) for anything already terminal. When that happens the user's
   * intent — "this meal should not be executed" — is already satisfied, so
   * surfacing an error would be confusing.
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
        await reload()
        const actual = meals.value.find((m) => m.id === mealId)
        return { ...(actual || { id: mealId }), alreadyHandled: true }
      }
      throw e
    }
  }

  /**
   * POST /tasks/{mealId}/claim (F10) — "I'll cook".
   * The server sets the assignee to the caller; the response's meal replaces the
   * cached row so the card flips immediately.
   *
   * @param {string} mealId
   */
  async function claim(mealId) {
    claiming.value = true
    try {
      const data = await mealApi.claim(mealId)
      applyMeal(data.meal)
      return data.meal
    } finally {
      claiming.value = false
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

  function reset() {
    currentMenu.value = null
    history.value = []
    loadedMenuId.value = null
    error.value = null
  }

  return {
    currentMenu,
    history,
    loading,
    completing,
    claiming,
    error,
    loadedMenuId,
    meals,
    requiredIngredients,
    menuStatus,
    isMenuFinished,
    pendingMeals,
    completedMeals,
    cancelledMeals,
    ratableMeals,
    hasCook,
    loadCurrent,
    loadMenu,
    reload,
    complete,
    cancel,
    claim,
    loadHistory,
    reset,
  }
})
