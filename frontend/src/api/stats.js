/**
 * Statistics endpoints — contract 02 §H (P1, v1.12.0).
 *
 * The three response bodies are defined in `02 §H` (H01 ingredient utilization,
 * H02 recipe preference, H03 decision completion). All `rate` fields are JSON
 * numbers in 0–1 rounded to 2 decimals by the server; the client only formats
 * them as percentages and never recomputes them (iron rule 4).
 */

import { request } from './http.js'

/**
 * GET /api/stats/ingredient-utilization — expiring-batch consumption rate (H01).
 * `periodDays` (default 30) is the statistics window sent as a query parameter.
 * @param {{ periodDays?: number }} [options]
 * @returns {Promise<object>}
 */
export function ingredientUtilization(options = {}) {
  const params =
    options.periodDays === undefined ? undefined : { periodDays: options.periodDays }
  return request.get('/stats/ingredient-utilization', params ? { params } : undefined)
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
