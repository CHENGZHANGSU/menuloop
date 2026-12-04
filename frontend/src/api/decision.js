/**
 * Consensus decision endpoints — contract 02 §E.
 *
 * The countdown is the one place this layer touches time. Deadlines arrive with a
 * companion `serverTime`; callers should feed both into
 * `utils/serverClock.js#createServerClock` rather than reading `Date.now()`
 * directly (iron rule: rule "投票截止", contract 05 §4).
 */

import { request } from './http.js'
import { withIdempotency } from './idempotency.js'

/**
 * @typedef {object} MenuCycle
 * @property {string} id
 * @property {'DRAFT'|'VOTING'|'SETTLED'|'CONFIRMED'|'RESTARTED'} status
 * @property {string} targetDate
 * @property {string} mealType
 * @property {string[]} memberIds
 * @property {string} deadline     ISO-8601
 * @property {string} serverTime   ISO-8601 — countdown calibration source
 * @property {object[]} [candidates]
 */

/**
 * @typedef {object} VoteResult
 * @property {string} decisionId
 * @property {boolean} settled
 * @property {number} participantCount
 * @property {number} requiredParticipants
 * @property {boolean} quorumMet
 * @property {Array<{
 *   recipeId: string,
 *   avgScore: number,
 *   consensus: 'HIGH_CONSENSUS'|'DISPUTED'|'NOT_RECOMMENDED'|'EXCLUDED_HARD',
 *   votes?: Array<{ memberId: string, choice: string }>,
 *   excludedBy?: string[],
 *   excludeReason?: string
 * }>} items
 */

/**
 * POST /api/decisions — create a cycle (ADMIN, E01).
 * @param {{ recipeIds: string[], memberIds: string[], targetDate: string, mealType: string, deadline: string }} body
 * @returns {Promise<{ cycle: MenuCycle }>}
 */
export function create(body) {
  return request.post('/decisions', body)
}

/**
 * POST /api/decisions/{id}/publish — DRAFT → VOTING (ADMIN, E02).
 * @param {string} id
 * @returns {Promise<{ cycle: MenuCycle }>}
 */
export function publish(id) {
  return request.post(`/decisions/${encodeURIComponent(id)}/publish`)
}

/**
 * POST /api/decisions/{id}/votes — submit or update this member's votes (E03/E06).
 * Re-submitting updates in place (idempotent). After the deadline → 40902.
 *
 * @param {string} id
 * @param {Array<{ recipeId: string, choice: string, vetoType?: string, reason?: string }>} votes
 * @returns {Promise<{ progress: { participantCount: number, memberCount: number, voted: boolean } }>}
 */
export function vote(id, votes) {
  // Re-submitting already updates in place (strategy A), but a retry after a
  // timeout must carry the same key so the server can recognise it.
  return withIdempotency(`decision:vote:${id}`, (config) =>
    request.post(`/decisions/${encodeURIComponent(id)}/votes`, { votes }, config),
  )
}

/**
 * GET /api/decisions/{id} — cycle metadata + candidates in one read (contract v1.2).
 *
 * UI06 needs the candidate list to render the ballot. `/progress` deliberately
 * carries no candidate array (contract 02 §E), so without this endpoint the view
 * has to reconstruct names from the recommend store and fall back to the recipe
 * library — which degrades to "Dish" on a hard refresh. This is the contract's
 * intended source.
 *
 * `candidates[].ingredients` lets the client *display* why a dish is unsafe, but
 * the authoritative EXCLUDED_HARD verdict still comes from `/results` (02 §E).
 *
 * @param {string} id
 * @returns {Promise<{ cycle: MenuCycle }>}
 */
export function get(id) {
  return request.get(`/decisions/${encodeURIComponent(id)}`)
}

/**
 * GET /api/decisions/{id}/progress
 * Carries `serverTime`; the returned `notVoted`/`votedMembers` drive the progress
 * bar. `requiredParticipants` is NOT part of this payload — it only exists on the
 * results payload, so the UI must not derive a quorum threshold itself.
 *
 * @param {string} id
 * @returns {Promise<{ memberCount: number, participantCount: number, votedMembers: string[], notVoted: string[], deadline: string, serverTime: string, myVotes: object[] }>}
 */
export function progress(id) {
  return request.get(`/decisions/${encodeURIComponent(id)}/progress`)
}

/**
 * GET /api/decisions/{id}/results — consensus statistics (E07).
 * `EXCLUDED_HARD` items always carry `avgScore: 0` (never null/omitted), so
 * sorting is safe (contract 04 §7 constraint 2).
 * @param {string} id
 * @returns {Promise<VoteResult>}
 */
export function results(id) {
  return request.get(`/decisions/${encodeURIComponent(id)}/results`)
}

/**
 * POST /api/decisions/{id}/settle — normally server/timer triggered; the client
 * rarely calls it.
 * @param {string} id
 * @returns {Promise<{ cycle: MenuCycle, results: VoteResult }>}
 */
export function settle(id) {
  return request.post(`/decisions/${encodeURIComponent(id)}/settle`)
}

/**
 * POST /api/decisions/{id}/confirm — ADMIN confirms the final menu (E09).
 * @param {string} id
 * @param {string[]} recipeIds
 * @returns {Promise<{ menu: object, cycle: MenuCycle }>}
 */
export function confirm(id, recipeIds) {
  // Creates the official menu + meals. A retry must not mint a second menu.
  return withIdempotency(`decision:confirm:${id}`, (config) =>
    request.post(`/decisions/${encodeURIComponent(id)}/confirm`, { recipeIds }, config),
  )
}

/**
 * POST /api/decisions/{id}/restart — ADMIN restarts after an exception (E10).
 * @param {string} id
 * @returns {Promise<{ cycle: MenuCycle, newCycleId: string }>}
 */
export function restart(id) {
  return request.post(`/decisions/${encodeURIComponent(id)}/restart`)
}

/**
 * POST /api/decisions/{id}/menu-changed — propagate a menu change to the PENDING
 * shopping items only (F07).
 * @param {string} id
 * @returns {Promise<object>}
 */
export function menuChanged(id) {
  return request.post(`/decisions/${encodeURIComponent(id)}/menu-changed`)
}

export default {
  create,
  publish,
  vote,
  get,
  progress,
  results,
  settle,
  confirm,
  restart,
  menuChanged,
}
