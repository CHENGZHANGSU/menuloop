/**
 * Family & preference endpoints — contract 02 §A.
 *
 * Iron rule 3: `familyId` is NEVER accepted as a parameter here. The server
 * derives it from the bearer token, so any family id in a request body or query
 * would be both useless and a cross-family-leak risk.
 */

import { request } from './http.js'
import { withIdempotency } from './idempotency.js'

/**
 * @typedef {object} Family
 * @property {string} id
 * @property {string} name
 * @property {string} inviteCode
 * @property {boolean} isDemo
 * @property {string|null} [currentCycleId]
 * @property {string} [createdAt]
 */

/**
 * @typedef {object} FamilyMember
 * @property {string} id
 * @property {string} nickname
 * @property {'ADMIN'|'MEMBER'} role
 * @property {string} [joinedAt]
 */

/**
 * @typedef {object} UserPreferences
 * @property {string} memberId
 * @property {string[]} tasteTags
 * @property {string[]} favoriteIngredients  ingredient ids
 * @property {string[]} allergies            ingredient ids — hard filter input
 * @property {string[]} longTermAvoids       ingredient ids — hard filter input
 */

/**
 * POST /api/families — create a family (creator becomes ADMIN).
 * @param {{ name: string }} body
 * @returns {Promise<{ family: Family }>}
 */
export function create(body) {
  return request.post('/families', body)
}

/**
 * POST /api/families/join — join by invite code (joiner becomes MEMBER).
 * @param {{ inviteCode: string }} body
 * @returns {Promise<{ family: Family, user: { familyId: string, role: 'MEMBER' } }>}
 */
export function join(body) {
  return request.post('/families/join', body)
}

/**
 * GET /api/families/current — the caller's own family (contract v1.2, G3).
 *
 * This is the ONLY endpoint that carries `family.isDemo`, and the only way the
 * invite code survives a page reload (`/auth/me` returns a user, not a family).
 * It takes no parameters on purpose: the family is derived from the bearer
 * token, so a client-supplied id could never be trusted anyway (iron rule 3).
 *
 * @returns {Promise<{ family: Family }>}
 */
export function current() {
  return request.get('/families/current')
}

/**
 * GET /api/families/members
 * @returns {Promise<{ items: FamilyMember[] }>}
 */
export function members() {
  return request.get('/families/members')
}

/**
 * DELETE /api/families/members/{userId} — ADMIN only (contract 02 §A, v1.1):
 *   40302 not an admin | 40920 last admin | 40921 self-removal | 40301 not in family
 * @param {string} userId
 * @returns {Promise<{ ok: boolean }>}
 */
export function removeMember(userId) {
  return request.del(`/families/members/${encodeURIComponent(userId)}`)
}

/**
 * POST /api/families/invite-code/refresh — ADMIN only; the old code dies instantly.
 * @returns {Promise<{ inviteCode: string }>}
 */
export function refreshInviteCode() {
  return request.post('/families/invite-code/refresh')
}

/**
 * GET /api/users/me/preferences
 * @returns {Promise<{ preferences: UserPreferences }>}
 */
export function getPreferences() {
  return request.get('/users/me/preferences')
}

/**
 * PUT /api/users/me/preferences
 * Only the four fields the contract defines are forwarded — no familyId, no ids
 * the caller does not own.
 * @param {Partial<UserPreferences>} preferences
 * @returns {Promise<{ preferences: UserPreferences }>}
 */
export function savePreferences(preferences) {
  const body = {
    tasteTags: preferences.tasteTags ?? [],
    favoriteIngredients: preferences.favoriteIngredients ?? [],
    allergies: preferences.allergies ?? [],
    longTermAvoids: preferences.longTermAvoids ?? [],
  }
  return request.put('/users/me/preferences', body)
}

/**
 * POST /api/demo/reset — re-seed the demo family (requirement A07).
 * @returns {Promise<{ ok: boolean }>}
 */
export function resetDemo() {
  // Rebuilds the demo family. Idempotent so a double-click or a retry cannot
  // trigger two concurrent rebuilds of the seed data.
  return withIdempotency('demo:reset', (config) => request.post('/demo/reset', undefined, config))
}

export default {
  create,
  join,
  current,
  members,
  removeMember,
  refreshInviteCode,
  getPreferences,
  savePreferences,
  resetDemo,
}
