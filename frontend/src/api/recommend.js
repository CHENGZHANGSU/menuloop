/**
 * Recommendation endpoints — contract 02 §D.
 *
 * `matchScore` is a server-computed JSON number with 2 decimals (contract 01
 * §2.8, v1.1). The client must never recompute or re-rank it — it is rendered
 * as-is and the array is displayed in the order the server returned.
 */

import { request } from './http.js'

/**
 * @typedef {object} RecommendationCandidate
 * @property {string} recipeId
 * @property {string} name
 * @property {string|null} imageUrl
 * @property {number} matchScore               server-computed, 2dp
 * @property {string[]} reasons
 * @property {Array<{ ingredientId: string, ingredientName: string, coveredQuantity: string, unit: string }>} usableIngredients
 * @property {Array<{ ingredientId: string, ingredientName: string, missingQuantity: string, unit: string }>} missingIngredients
 * @property {Array<{ memberId: string, rating: string, reason: string|null, at: string }>} memoryHints
 */

/**
 * POST /api/recommendations/generate — rule engine, 3–8 candidates (D02–D06).
 *
 * `scene` accepts NORMAL | CLEARANCE | QUICK | GATHERING (contract 01 §1.17).
 * An unknown value is downgraded to NORMAL by the server with a warn log and
 * does NOT return 400, so a stale client can never break the P0 path.
 *
 * `shortfall: true` means fewer than 3 candidates were available.
 *
 * @param {{ targetDate: string, mealType: string, memberIds: string[], scene?: string }} body
 * @returns {Promise<{ candidates: RecommendationCandidate[], generatedAt: string, usedAi: boolean, shortfall?: boolean }>}
 */
export function generate(body) {
  return request.post('/recommendations/generate', body)
}

/**
 * PUT /api/recommendations/candidates — manual candidate adjustment (D07).
 * The server re-validates dietary restrictions, so a recipe may come back
 * filtered out even though the client asked for it.
 * @param {{ recipeIds: string[] }} body
 * @returns {Promise<{ candidates: RecommendationCandidate[] }>}
 */
export function adjust(body) {
  return request.put('/recommendations/candidates', body)
}

/**
 * POST /api/ai/recipe-generate (P1). Always fall back to manual creation on 42201.
 * @param {object} body
 * @returns {Promise<{ recipe: object, requiresConfirmation: boolean }>}
 */
export function aiGenerateRecipe(body) {
  return request.post('/ai/recipe-generate', body)
}

/**
 * POST /api/ai/substitute (P1). Hide or disable the suggestion on 42201.
 * @param {{ ingredientId: string }} body
 * @returns {Promise<{ substitutes: Array<{ ingredientId: string, name: string, inStock: boolean }> }>}
 */
export function aiSubstitute(body) {
  return request.post('/ai/substitute', body)
}

/**
 * POST /api/ai/toggle — flip the AI feature switch for a demo.
 * @param {{ enabled: boolean }} body
 * @returns {Promise<{ enabled: boolean }>}
 */
export function aiToggle(body) {
  return request.post('/ai/toggle', body)
}

export default { generate, adjust, aiGenerateRecipe, aiSubstitute, aiToggle }
