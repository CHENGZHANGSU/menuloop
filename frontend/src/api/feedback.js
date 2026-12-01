/**
 * Taste-memory & feedback endpoints — contract 02 §G, rules G01–G08.
 *
 * KNOWN CONTRACT GAP (reported as S/B6): `GET /feedback/member/{memberId}` items
 * carry `{recipeId, recipeName, rating, reason, at}` but NO `id`, while
 * `PUT /feedback/{feedbackId}` requires a feedback id. So G08 "modify or clear my
 * own feedback" (UI12, P0) is not reachable through the documented API.
 * `update()` is implemented against the documented path anyway; the store must
 * treat a missing id as "cannot edit yet" and hide the control rather than call
 * with `undefined`.
 */

import { request } from './http.js'

/**
 * @typedef {object} Feedback
 * @property {string} id
 * @property {'LOVE'|'OKAY'|'NEVER'} rating
 * @property {string|null} reason
 */

/**
 * POST /api/feedback — rate a completed meal (G01/G02).
 * Only COMPLETED meals may be rated; a CANCELLED meal returns 40930.
 * @param {{ mealId: string, recipeId: string, rating: string, reason?: string }} body
 * @returns {Promise<{ feedback: Feedback }>}
 */
export function submit(body) {
  return request.post('/feedback', body)
}

/**
 * PUT /api/feedback/{feedbackId} — modify or clear an existing rating (G08).
 * @param {string} feedbackId
 * @param {{ rating?: string, reason?: string }} body
 * @returns {Promise<{ feedback: Feedback }>}
 */
export function update(feedbackId, body) {
  return request.put(`/feedback/${encodeURIComponent(feedbackId)}`, body)
}

/**
 * GET /api/feedback/member/{memberId} — a member's taste history (G03).
 * @param {string} memberId
 * @returns {Promise<{ items: Array<{ recipeId: string, recipeName: string, rating: string, reason: string|null, at: string }> }>}
 */
export function member(memberId) {
  return request.get(`/feedback/member/${encodeURIComponent(memberId)}`)
}

/**
 * GET /api/feedback/family/preferences — aggregated family preferences (G04).
 * @returns {Promise<{ commonLikes: Array<{ recipeId: string, loveCount: number }>, disputed: Array<{ recipeId: string, detail: string }> }>}
 */
export function familyPreferences() {
  return request.get('/feedback/family/preferences')
}

/**
 * GET /api/feedback/hints/{recipeId} — memory hints shown on a candidate (G07).
 * @param {string} recipeId
 * @returns {Promise<{ hints: Array<{ memberId: string, rating: string, reason: string|null, at: string }> }>}
 */
export function hints(recipeId) {
  return request.get(`/feedback/hints/${encodeURIComponent(recipeId)}`)
}

/**
 * GET /api/feedback/visualization (P1, G09) — member × recipe matrix.
 * @returns {Promise<object>}
 */
export function visualization() {
  return request.get('/feedback/visualization')
}

/**
 * POST /api/ai/taste-summary (P1, G10) — on 42201 fall back to rule-based text.
 * @returns {Promise<{ summary: string }>}
 */
export function aiTasteSummary() {
  return request.post('/ai/taste-summary')
}

export default { submit, update, member, familyPreferences, hints, visualization, aiTasteSummary }
