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

export default { register, login, me, logout, DEMO_ACCOUNT }
