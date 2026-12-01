/**
 * Statistics endpoints — contract 02 §H (P1).
 *
 * ⚠️ The contract defines the three paths but NOT their response bodies
 * (reported as gap S6). Each function resolves to `object` on purpose rather than
 * to an invented type: when the schema lands, add a JSDoc typedef here and the
 * store/UI swap is a single file.
 */

import { request } from './http.js'

/**
 * GET /api/stats/ingredient-utilization — expiring-batch consumption rate (H01).
 * @returns {Promise<object>}
 */
export function ingredientUtilization() {
  return request.get('/stats/ingredient-utilization')
}

/**
 * GET /api/stats/recipe-preference — most loved / most disputed dishes (H02).
 * @returns {Promise<object>}
 */
export function recipePreference() {
  return request.get('/stats/recipe-preference')
}

/**
 * GET /api/stats/decision-completion — cycles, participation, consensus rate (H03).
 * @returns {Promise<object>}
 */
export function decisionCompletion() {
  return request.get('/stats/decision-completion')
}

export default { ingredientUtilization, recipePreference, decisionCompletion }
