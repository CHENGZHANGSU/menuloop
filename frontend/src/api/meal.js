/**
 * Menu & meal execution endpoints — contract 02 §F, rules F01/F08/F09.
 *
 * Iron rule: stock deduction happens entirely on the server (contract 04 §11).
 * `complete()` sends the consumed quantities the user confirmed; the server
 * decides which batches to draw from (FIFO, never EXPIRED) and returns what it
 * actually deducted. The client never pre-computes a deduction plan.
 */

import { request } from './http.js'
import { withIdempotency } from './idempotency.js'

/**
 * @typedef {object} Meal
 * @property {string} id
 * @property {string} menuId
 * @property {string} recipeId
 * @property {string} recipeName
 * @property {'PENDING'|'COMPLETED'|'CANCELLED'} status
 * @property {number} expectedDiners
 * @property {string|null} assigneeId
 */

/**
 * @typedef {object} Menu
 * @property {string} id
 * @property {string} date              YYYY-MM-DD
 * @property {string} mealType
 * @property {Meal[]} meals
 * @property {Array<{ ingredientId: string, quantity: string, unit: string }>} requiredIngredients
 */

/**
 * GET /api/menus/current — the confirmed menu (F01).
 * @returns {Promise<{ menu: Menu }>}
 */
export function current() {
  return request.get('/menus/current')
}

/**
 * POST /api/meals/{id}/complete — mark done and deduct stock (F08).
 * The whole call fails atomically if any ingredient is short (40905).
 * @param {string} id
 * @param {Array<{ ingredientId: string, quantity: string, unit: string }>} consumptions
 * @returns {Promise<{ meal: Meal, inventoryUpdates: Array<{ batchId: string, deducted: string }> }>}
 */
export function complete(id, consumptions) {
  // DEDUCTS STOCK — must be idempotent across retries (contract v1.3).
  // The key is held per meal, so a timed-out request that the user retries is
  // recognised by the server instead of deducting twice.
  return withIdempotency(`meal:complete:${id}`, (config) =>
    request.post(`/meals/${encodeURIComponent(id)}/complete`, { consumptions }, config),
  )
}

/**
 * POST /api/meals/{id}/cancel — cancel a meal (F08).
 * Never touches stock and never opens a feedback entry.
 * @param {string} id
 * @returns {Promise<{ meal: Meal }>}
 */
export function cancel(id) {
  return request.post(`/meals/${encodeURIComponent(id)}/cancel`)
}

/**
 * GET /api/menus/history (F09)
 * @param {{ page?: number, size?: number }} [params]
 * @returns {Promise<{ items: Menu[], page: number, size: number, total: number }>}
 */
export function history(params = {}) {
  return request.get('/menus/history', { params })
}

/**
 * POST /api/tasks/{mealId}/claim (P1, F10)
 * @param {string} mealId
 * @returns {Promise<{ meal: Meal }>}
 */
export function claim(mealId) {
  return request.post(`/tasks/${encodeURIComponent(mealId)}/claim`)
}

export default { current, complete, cancel, history, claim }
