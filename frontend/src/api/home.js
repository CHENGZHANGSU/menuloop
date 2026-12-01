/**
 * Home dashboard endpoint — contract 02 §B, requirements B01–B04.
 *
 * The dashboard is a server-side aggregate; every count in `todo` and every
 * `remainingDays` / `storageStatus` in `expiringIngredients` is computed by the
 * backend. The client renders them and never recounts.
 */

import { request } from './http.js'

/**
 * @typedef {object} Dashboard
 * @property {{ menuId: string, date: string, mealType: string, recipes: Array<{ recipeId: string, name: string }> }|null} currentMenu
 * @property {Array<{ batchId: string, ingredientName: string, quantity: string, unit: string, expiryDate: string, remainingDays: number, storageStatus: string }>} expiringIngredients
 * @property {{ pendingVotes: number, pendingPurchases: number, pendingFeedbacks: number }} todo
 * @property {{ decisionId: string, deadline: string, voted: boolean }|null} pendingVote
 */

/**
 * GET /api/home/dashboard
 *
 * NOTE (reported as gap B5): `pendingVote.deadline` has no companion `serverTime`
 * on this payload, unlike MenuCycle and /decisions/{id}/progress. If the home
 * countdown needs to be server-authoritative, the contract must add it; until
 * then the home card should avoid a live clock rather than fall back to the
 * device clock (which rule "投票截止" forbids).
 *
 * @returns {Promise<Dashboard>}
 */
export function dashboard() {
  return request.get('/home/dashboard')
}

/** GET /api/health — used by the demo/health indicator. */
export function health() {
  return request.get('/health')
}

/**
 * GET /api/version — `dataVersion` lets a client detect that another family
 * member changed shared data (requirement I05).
 * @returns {Promise<{ dataVersion: number }>}
 */
export function version() {
  return request.get('/version')
}

export default { dashboard, health, version }
