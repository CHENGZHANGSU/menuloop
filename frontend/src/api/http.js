/**
 * The one and only axios instance.
 *
 * Responsibilities, and nothing else (contract 05 §1):
 *   - request  : inject `Authorization: Bearer`, mint `Idempotency-Key`, JSON content type
 *   - response : unwrap the `{code,message,data}` envelope, turn `code !== 0` into ApiError
 *   - 401xx    : terminate the session so the router guard can bounce to /login
 *
 * IRON RULE (contract 05 §1, "关键"): business code receives the **unwrapped
 * `data`**, never the envelope. So `await getDashboard()` resolves to the payload
 * object directly, and `catch` receives a typed ApiError.
 *
 * There is deliberately no store import in this file — see src/api/session.js for
 * why (circular-import avoidance).
 */

import axios from 'axios'
import { ApiError } from './ApiError.js'
import { getToken, clearSession } from './session.js'
import { newIdempotencyKey } from './uuid.js'
import { shouldTeardownSession } from '../constants/errorCodes.js'
import { mockAdapter, isMockEnabled } from './mock/index.js'

export const API_BASE_URL = (import.meta.env && import.meta.env.VITE_API_BASE_URL) || '/api'

export const http = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: { Accept: 'application/json' },
  // In mock mode the network is bypassed entirely by swapping the adapter.
  // A custom adapter must still return the envelope shape, so both paths run
  // through the exact same response interceptor below — the mock cannot
  // accidentally validate a shape the real backend would reject.
  ...(isMockEnabled() ? { adapter: mockAdapter } : {}),
})

/* ------------------------------------------------------------------ *
 * Request interceptor
 * ------------------------------------------------------------------ */

http.interceptors.request.use(
  (config) => {
    const token = getToken()
    if (token) {
      config.headers = config.headers || {}
      config.headers.Authorization = `Bearer ${token}`
    }

    const method = (config.method || 'get').toLowerCase()

    // Idempotency-Key only on writes (contract 02 §0). Callers may pre-set one
    // to make a retry reuse the original key; axios lowercases header names, so
    // we accept either casing rather than risking a silent duplicate.
    if (method !== 'get' && method !== 'head' && method !== 'options') {
      config.headers = config.headers || {}
      const existingKey =
        config.headers['Idempotency-Key'] || config.headers['idempotency-key']
      if (!existingKey) {
        config.headers['Idempotency-Key'] = newIdempotencyKey()
      }
    }

    // Let the browser set the multipart boundary when uploading blobs.
    const isFormData = typeof FormData !== 'undefined' && config.data instanceof FormData
    if (isFormData) {
      delete config.headers['Content-Type']
    } else if (!config.headers['Content-Type']) {
      config.headers['Content-Type'] = 'application/json'
    }

    return config
  },
  (error) => Promise.reject(ApiError.fromAxios(error)),
)

/* ------------------------------------------------------------------ *
 * Response interceptor
 * ------------------------------------------------------------------ */

http.interceptors.response.use(
  (response) => {
    const body = response.data

    // A non-envelope response means the server (or the SPA fallback, or a proxy
    // error page) returned something unexpected. Fail loudly rather than handing
    // `undefined` to a view that will then blow up on `.items`.
    if (body === null || typeof body !== 'object' || !('code' in body)) {
      return Promise.reject(
        new ApiError(50001, 'Unexpected response format from server'),
      )
    }

    const { code, message, data } = body

    if (code === 0) {
      // FORGIVING UNWRAP: return `data` as-is. Note `data: null` is a legitimate
      // success for endpoints like /auth/logout and /demo/reset, so we must not
      // treat null as falsy and fall back to the envelope.
      return data
    }

    const apiError = new ApiError(code, message)
    if (shouldTeardownSession(code)) {
      // 40101 / 40103 carry no recovery path inside a component; drop the session
      // and let the router guard redirect on the next navigation.
      // 40102 (wrong password on a login attempt) is deliberately excluded —
      // see shouldTeardownSession() in constants/errorCodes.js.
      clearSession('unauthorized')
    }
    return Promise.reject(apiError)
  },
  (error) => {
    // Transport-level failure (no HTTP response) vs. an envelope sent with a
    // failing status code — both are normalised into ApiError here.
    const apiError = ApiError.fromAxios(error)
    if (shouldTeardownSession(apiError.code)) {
      clearSession('unauthorized')
    }
    return Promise.reject(apiError)
  },
)

/**
 * Convenience wrappers. These exist so api modules read like a resource list
 * rather than axios plumbing, and so the unwrap behaviour has exactly one home.
 */
export const request = {
  /** @param {string} url @param {object} [config] */
  get: (url, config) => http.get(url, config),
  /** @param {string} url @param {object} [body] @param {object} [config] */
  post: (url, body, config) => http.post(url, body, config),
  /** @param {string} url @param {object} [body] @param {object} [config] */
  put: (url, body, config) => http.put(url, body, config),
  /** @param {string} url @param {object} [config] */
  del: (url, config) => http.delete(url, config),
}

export default http
