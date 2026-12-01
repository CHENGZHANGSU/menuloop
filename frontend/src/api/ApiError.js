/**
 * The single error type the whole app catches.
 *
 * Every rejection that leaves src/api/http.js is an ApiError, so no view ever has
 * to inspect `error.response`, `error.code`, or guess whether a failure was HTTP
 * or business level. `code` is always the business code (contract 03), never an
 * HTTP status.
 *
 * Note on `code` for transport failures: contract 05 §1 pins the fallback to
 * `?? 50001`, so a network failure and a server exception share the 500xx bucket
 * ("error page + Retry"). They stay distinguishable through `isNetworkError`.
 */

import { ERROR_FALLBACK_MESSAGES, categorize } from '../constants/errorCodes.js'

export class ApiError extends Error {
  /**
   * @param {number} code business code (0 means success, so never constructed with 0)
   * @param {string} [message] server-supplied English message
   * @param {{ status?: number|null, isNetwork?: boolean, url?: string, method?: string }} [meta]
   */
  constructor(code, message, meta = {}) {
    const fallback = ERROR_FALLBACK_MESSAGES[code] || 'Something went wrong'
    super(message || fallback)
    this.name = 'ApiError'

    /** @type {number} business code */
    this.code = code
    /** @type {string} the message to display; always English (need I03) */
    this.message = message || fallback
    /** @type {string} coarse bucket from contract 05 §5 */
    this.category = categorize(code)
    /** @type {number|null} HTTP status when there was a response */
    this.status = meta.status ?? null
    /** @type {boolean} true when the request never reached the server */
    this.isNetwork = meta.isNetwork ?? false
    /** @type {string|undefined} */
    this.url = meta.url
    /** @type {string|undefined} */
    this.method = meta.method

    // Preserve the stack in V8 without leaking the constructor frame.
    if (typeof Error.captureStackTrace === 'function') {
      Error.captureStackTrace(this, ApiError)
    }
  }

  /**
   * Normalise anything axios throws into an ApiError.
   *
   * Three cases:
   *   1. Already an ApiError (re-thrown from the success interceptor) → passthrough.
   *   2. Server responded with a non-2xx status and an envelope → use its code/message.
   *   3. No response at all (timeout, DNS, offline, CORS) → 50001 + isNetwork.
   *
   * @param {any} error
   * @returns {ApiError}
   */
  static fromAxios(error) {
    if (error instanceof ApiError) return error

    const response = error && error.response
    const config = (error && error.config) || {}
    const meta = {
      status: response ? response.status : null,
      url: config.url,
      method: (config.method || '').toUpperCase() || undefined,
    }

    if (response) {
      const body = response.data
      const code =
        body && typeof body === 'object' && typeof body.code === 'number'
          ? body.code
          : mapHttpStatusToCode(response.status)
      const message =
        body && typeof body === 'object' && typeof body.message === 'string'
          ? body.message
          : undefined
      return new ApiError(code, message, meta)
    }

    const isTimeout = error && error.code === 'ECONNABORTED'
    const message = isTimeout
      ? 'Request timed out, please retry'
      : 'Network error, please check your connection'
    return new ApiError(50001, message, { ...meta, isNetwork: true })
  }

  /** @returns {boolean} the token is gone/invalid; caller should not retry */
  get isAuth() {
    return this.category === 'AUTH'
  }

  /** @returns {boolean} the user lacks permission (403xx) */
  get isForbidden() {
    return this.category === 'FORBIDDEN'
  }

  /** @returns {boolean} render an empty state instead of an error (404xx) */
  get isNotFound() {
    return this.category === 'NOT_FOUND'
  }

  /** @returns {boolean} a business-rule conflict; show the backend message */
  get isConflict() {
    return this.category === 'CONFLICT'
  }

  /** @returns {boolean} AI failed; degrade to the manual/rule path (iron rule 7) */
  get isAiUnavailable() {
    return this.category === 'AI_UNAVAILABLE'
  }

  /** @returns {boolean} worth offering a Retry button */
  get isServerError() {
    return this.category === 'SERVER'
  }
}

/**
 * Safety net for the rare case where a failure arrives with an HTTP status but
 * no parseable envelope (a proxy 502, a servlet error page, ...). Keeps the
 * business-code contract intact instead of leaking a raw 502 to the UI.
 *
 * @param {number|undefined} status
 * @returns {number}
 */
function mapHttpStatusToCode(status) {
  if (status === 400) return 40001
  if (status === 401) return 40101
  if (status === 403) return 40302
  if (status === 404) return 40401
  if (status === 409) return 40901
  if (status === 422) return 42201
  return 50001
}

export default ApiError
