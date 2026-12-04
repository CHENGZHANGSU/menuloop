/**
 * Auth endpoints — contract 02 §A.
 *
 * Each function resolves to the unwrapped `data` payload (iron rule: the response
 * interceptor strips the `{code,message,data}` envelope), and rejects with an
 * ApiError on any non-zero code.
 *
 * All functions return the raw payload object; interpreting it (storing the token,
 * deciding where to navigate) is the auth store's job, not this layer's.
 */

import { request } from './http.js'

/**
 * @typedef {object} AuthUser
 * @property {string} id
 * @property {string} [username]
 * @property {string} nickname
 * @property {string|null} familyId  null when the user has not joined a family
 * @property {'ADMIN'|'MEMBER'|null} role
 */

/**
 * @typedef {object} AuthPayload
 * @property {string} token
 * @property {AuthUser} user
 */

/**
 * POST /api/auth/register
 * @param {{ username: string, password: string, nickname: string }} body
 * @returns {Promise<AuthPayload>}
 */
export function register(body) {
  return request.post('/auth/register', body)
}

/**
 * POST /api/auth/login
 * @param {{ username: string, password: string }} body
 * @returns {Promise<AuthPayload>}
 */
export function login(body) {
  return request.post('/auth/login', body)
}

/**
 * GET /api/auth/me
 * Used by the session-restore path on app boot.
 * @returns {Promise<{ user: AuthUser }>}
 */
export function me() {
  return request.get('/auth/me')
}

/**
 * POST /api/auth/logout
 * The backend token is stateless, so this call is best-effort: the client clears
 * its own session regardless of the outcome (see stores/auth.js logout()).
 * @returns {Promise<null>}
 */
export function logout() {
  return request.post('/auth/logout')
}

/**
 * v1.13.0 — send a password-reset verification code to an email address.
 * Always resolves (even for an unregistered email) to prevent account enumeration.
 * A 42901 (resend too soon) still rejects with ApiError.
 * @param {{ email: string }} body
 * @returns {Promise<null>}
 */
export function sendResetCode(body) {
  return request.post('/auth/password/send-code', body)
}

/**
 * v1.13.0 — complete the password reset with the emailed code.
 * @param {{ email: string, code: string, newPassword: string }} body
 * @returns {Promise<null>}
 */
export function resetPassword(body) {
  return request.post('/auth/password/reset', body)
}

/**
 * Demo credentials (requirement A07).
 *
 * Kept here rather than in the view so the login page and any future automated
 * smoke test share one source of truth. NOTE: this only *submits* the well-known
 * demo account; the account itself is created by the backend's DemoDataSeeder.
 */
export const DEMO_ACCOUNT = Object.freeze({
  username: 'demo',
  password: 'Demo1234',
})

/**
 * GET /api/demo/credentials — the server's copy of the demo account (A07).
 *
 * Public: the backend whitelists this path in WebConfig precisely because the
 * login page needs it BEFORE it has a token. It returns
 * `{ username, password, email, familyName, inviteCode }`.
 *
 * NOT consumed by LoginView on purpose — that screen (already accepted) reads
 * the hard-coded DEMO_ACCOUNT above, which works offline and cannot fail. This
 * function exists so a later screen or smoke test can show the seeded family
 * name / invite code without duplicating the constants.
 *
 * @returns {Promise<{ username: string, password: string, email?: string, familyName?: string, inviteCode?: string }>}
 */
export function demoCredentials() {
  return request.get('/demo/credentials')
}

export default {
  register, login, me, logout,
  sendResetCode, resetPassword,
  demoCredentials, DEMO_ACCOUNT,
}
