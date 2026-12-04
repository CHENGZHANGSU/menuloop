/**
 * Taste-memory & feedback endpoints — contract 02 §G, rules G01–G10 (v1.11.0).
 *
 * SHAPE NOTES (v1.11.0 / README G-a … G-h)
 *   - every item uses `feedbackId` (never `id`); GET /member already carries it,
 *     so PUT / DELETE can be issued directly from a history row.
 *   - `note` is the optional custom text from prototype screen 52. It is part of
 *     the request/response on POST and PUT and is passed through verbatim.
 *   - "remove a rating" is a real DELETE, not a PUT with `rating: null`
 *     (ruling G-a). Repeating DELETE returns `{ ok: true }` (idempotent).
 *   - `takingABreak[]` is the server-owned answer to "Until Dec 15" (ruling G-i).
 *     The client renders `until` and never computes a 14-day window locally.
 *   - `familyId`/`memberId` are resolved from the token on the server; no caller
 *     supplies them as a parameter (iron rule 3).
 */

import { request } from './http.js'

/**
 * @typedef {object} Feedback
 * @property {string} feedbackId
 * @property {string} familyId
 * @property {string} mealId
 * @property {string} recipeId
 * @property {string} recipeName
 * @property {string} memberId
 * @property {'LOVE'|'OKAY'|'NEVER'} rating
 * @property {'TOO_SPICY'|'TOO_SALTY'|'TIRED_OF_IT'|'HARD_TO_COOK'|'PORTION'|'OTHER'|null} reason
 * @property {string|null} note
 * @property {string} at              ISO-8601 instant (`createdAt` on the server)
 * @property {string} updatedAt
 */

/**
 * POST /api/feedback — rate a completed meal (G01/G02).
 * Only COMPLETED meals may be rated; a CANCELLED meal returns 40930.
 * A repeat POST for the same `(mealId, memberId, recipeId)` is an upsert.
 *
 * @param {{ mealId: string, recipeId: string, rating: string,
 *           reason?: string|null, note?: string|null }} body
 * @returns {Promise<{ feedback: Feedback }>}
 */
export function submit(body) {
  return request.post('/feedback', body)
}

/**
 * PUT /api/feedback/{feedbackId} — modify an existing rating (G08).
 * All three fields are optional. `reason: null`/`note: null` clear them;
 * clearing a reason is NOT the same as removing the rating (use `remove`).
 *
 * @param {string} feedbackId
 * @param {{ rating?: string, reason?: string|null, note?: string|null }} body
 * @returns {Promise<{ feedback: Feedback }>}
 */
export function update(feedbackId, body) {
  return request.put(`/feedback/${encodeURIComponent(feedbackId)}`, body)
}

/**
 * DELETE /api/feedback/{feedbackId} — remove this rating (G-a / v1.11.0).
 * Hard-deletes the Feedback row and its derived TEMPORARY_DISLIKE;
 * idempotent (a repeated call answers `{ ok: true }`).
 *
 * @param {string} feedbackId
 * @returns {Promise<{ ok: true }>}
 */
export function remove(feedbackId) {
  return request.del(`/feedback/${encodeURIComponent(feedbackId)}`)
}

/**
 * GET /api/feedback/member/{memberId} — a member's taste history (G03).
 * Permission: caller is the member or an ADMIN; otherwise 40301.
 *
 * @param {string} memberId
 * @returns {Promise<{ items: Feedback[] }>}
 */
export function member(memberId) {
  return request.get(`/feedback/member/${encodeURIComponent(memberId)}`)
}

/**
 * GET /api/feedback/family/preferences — household aggregates (G04 / G-i).
 * `commonLikes[].loveCount`, `disputed[].detail` and `takingABreak[].until`
 * are all SERVER-COMPUTED. The client only renders them (iron rule 4).
 *
 * @returns {Promise<{
 *   commonLikes: Array<{ recipeId: string, loveCount: number }>,
 *   disputed: Array<{ recipeId: string, detail: string }>,
 *   takingABreak: Array<{ recipeId: string, recipeName: string, memberId: string,
 *     memberName: string, reason: string|null, until: string }>
 * }>}
 */
export function familyPreferences() {
  return request.get('/feedback/family/preferences')
}

/**
 * GET /api/feedback/hints/{recipeId} — memory hints shown on a candidate (G07).
 * `memberName` arrived with v1.11.0 (server-side batch lookup, no N+1).
 *
 * @param {string} recipeId
 * @returns {Promise<{ hints: Array<{ memberId: string, memberName: string,
 *   rating: string, reason: string|null, note: string|null, at: string }> }>}
 */
export function hints(recipeId) {
  return request.get(`/feedback/hints/${encodeURIComponent(recipeId)}`)
}

/**
 * GET /api/feedback/visualization (P1, G09) — member × recipe matrix.
 * `matrix` only carries cells that have a rating; no null placeholders.
 * @returns {Promise<{ members: Array<{memberId: string, name: string}>,
 *   recipes: Array<{recipeId: string, name: string}>,
 *   matrix: Array<{memberId: string, recipeId: string, rating: string,
 *     reason: string|null, at: string}> }>}
 */
export function visualization() {
  return request.get('/feedback/visualization')
}

/**
 * POST /api/ai/taste-summary (P1, G10).
 * `source` is `RULES` when AI is disabled (default: 200 with a rule-based
 * summary) and `AI` when a real client answered. On `enabled=true` with no
 * client the server returns 42201 and the caller falls back to `RULES`.
 * The SUMMARY TEXT IS ALWAYS SERVER-AUTHORED — never assemble one here.
 *
 * @returns {Promise<{ summary: string, source: 'RULES'|'AI' }>}
 */
export function aiTasteSummary() {
  return request.post('/ai/taste-summary')
}

export default {
  submit,
  update,
  remove,
  member,
  familyPreferences,
  hints,
  visualization,
  aiTasteSummary,
}
