/**
 * Settings endpoints (2026-12).
 *
 * Iron rule 3: no familyId or userId is sent in any request. The server
 * derives both from the bearer token.
 *
 * Password changes do NOT live here: the settings screen reuses the
 * forgot-password email-code flow from `auth.js` (sendResetCode + resetPassword).
 */

import { request } from './http.js'

/**
 * PUT /api/settings/family-name — rename the household (ADMIN only).
 * @param {{ name: string }} body
 * @returns {Promise<{ family: object }>}
 */
export function updateFamilyName(body) {
  return request.put('/settings/family-name', body)
}

/**
 * PUT /api/settings/username — change the signed-in user's username.
 * @param {{ username: string }} body
 * @returns {Promise<{ user: object }>}
 */
export function updateUsername(body) {
  return request.put('/settings/username', body)
}

/**
 * PUT /api/settings/avatar — upload a compressed data URL (or null to clear).
 * @param {{ avatarUrl: string|null }} body
 * @returns {Promise<{ user: object }>}
 */
export function updateAvatar(body) {
  return request.put('/settings/avatar', body)
}

export default {
  updateFamilyName,
  updateUsername,
  updateAvatar,
}
