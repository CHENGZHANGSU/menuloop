/**
 * Business error codes, transcribed verbatim from
 * `contracts/03-错误码与校验契约.md`.
 *
 * The server always sends an English `message`; that message is what we show to
 * users (contract 03 "前端处理约定" — 409xx shows the backend message). This file
 * therefore maps codes to *behaviour*, and only supplies a local fallback text
 * for the rare case where a response carries a code but no message.
 */

/** HTTP status implied by each code, per contract 03. */
export const ErrorCode = Object.freeze({
  OK: 0,

  // 400 — validation, render inline next to the field
  INVALID_PARAMETERS: 40001,
  CREDENTIALS_REQUIRED: 40002,
  WEAK_PASSWORD: 40003,
  INVALID_QUANTITY: 40004,
  INVALID_UNIT: 40005,
  EXPIRY_IN_PAST: 40006,
  INVALID_DEADLINE: 40007,
  RESET_PASSWORD_SAME_AS_OLD: 40008,
  INVALID_RESET_CODE: 40009,

  // 401 — clear token, go to /login
  AUTHENTICATION_REQUIRED: 40101,
  INVALID_CREDENTIALS: 40102,
  SESSION_EXPIRED: 40103,

  // 403 — permission; hide the entry point
  FAMILY_ISOLATED: 40301,
  ADMIN_ONLY: 40302,

  // 404 — empty state
  RESOURCE_NOT_FOUND: 40401,
  INVALID_INVITE_CODE: 40402,

  // 409 — business conflict; toast the backend message
  DUPLICATE_SUBMISSION: 40901,
  VOTING_DEADLINE_PASSED: 40902,
  INSUFFICIENT_PARTICIPANTS: 40903,
  NO_VALID_CANDIDATES: 40904,
  INSUFFICIENT_STOCK: 40905,
  ALREADY_IN_FAMILY: 40910,
  ACTIVE_CYCLE_EXISTS: 40911,
  INVITE_CODE_CONFLICT: 40912,
  LAST_ADMIN: 40920,
  SELF_REMOVAL: 40921,
  FEEDBACK_NOT_ALLOWED: 40930,
  MEAL_ALREADY_COMPLETED: 40931,
  BATCH_UNAVAILABLE: 40932,
  UNIT_CONFIRM_REQUIRED: 40933,

  // 429 — rate limit; resend cooldown
  RESET_CODE_RESEND_TOO_SOON: 42901,

  // 422 — AI failed; degrade to manual/rule path (iron rule 7)
  AI_UNAVAILABLE: 42201,
  AI_VALIDATION_FAILED: 42202,

  // 500 — generic error + retry
  INTERNAL_ERROR: 50001,
})

/**
 * Client-synthesised code for transport failures (no HTTP response at all).
 *
 * Deliberately NOT a separate value from INTERNAL_ERROR: contract 05 §1 pins the
 * fallback to `?? 50001`, and both land in the same "error page + retry" bucket.
 * It is kept out of ERROR_FALLBACK_MESSAGES below so that a real server-side
 * 50001 still renders "Internal server error" rather than "Network error"; the
 * ApiError constructor is what distinguishes the two via its own message.
 */
export const NETWORK_ERROR_CODE = ErrorCode.INTERNAL_ERROR

/** Local fallback messages, keyed by code. Server message always wins. */
export const ERROR_FALLBACK_MESSAGES = Object.freeze({
  [ErrorCode.INVALID_PARAMETERS]: 'Invalid parameters',
  [ErrorCode.CREDENTIALS_REQUIRED]: 'Username and password are required',
  [ErrorCode.WEAK_PASSWORD]: 'Password must be at least 6 characters',
  [ErrorCode.INVALID_QUANTITY]: 'Invalid quantity',
  [ErrorCode.INVALID_UNIT]: 'Invalid unit',
  [ErrorCode.EXPIRY_IN_PAST]: 'Expiry date must be in the future',
  [ErrorCode.INVALID_DEADLINE]: 'Invalid deadline',
  [ErrorCode.RESET_PASSWORD_SAME_AS_OLD]: 'New password must be different from the current password',
  [ErrorCode.INVALID_RESET_CODE]: 'Verification code is invalid or expired',
  [ErrorCode.RESET_CODE_RESEND_TOO_SOON]: 'Please wait before requesting another code',
  [ErrorCode.AUTHENTICATION_REQUIRED]: 'Authentication required',
  [ErrorCode.INVALID_CREDENTIALS]: 'Invalid credentials',
  [ErrorCode.SESSION_EXPIRED]: 'Session expired',
  [ErrorCode.FAMILY_ISOLATED]: 'Forbidden: family data isolated',
  [ErrorCode.ADMIN_ONLY]: 'Forbidden: admin only',
  [ErrorCode.RESOURCE_NOT_FOUND]: 'Resource not found',
  [ErrorCode.INVALID_INVITE_CODE]: 'Invalid invite code',
  [ErrorCode.DUPLICATE_SUBMISSION]: 'Duplicate submission',
  [ErrorCode.VOTING_DEADLINE_PASSED]: 'Voting deadline passed',
  [ErrorCode.INSUFFICIENT_PARTICIPANTS]: 'Insufficient participants',
  [ErrorCode.NO_VALID_CANDIDATES]: 'No valid candidates',
  [ErrorCode.INSUFFICIENT_STOCK]: 'Insufficient stock',
  [ErrorCode.ALREADY_IN_FAMILY]: 'You already belong to a family',
  [ErrorCode.ACTIVE_CYCLE_EXISTS]: 'Family already has an active cycle',
  [ErrorCode.INVITE_CODE_CONFLICT]: 'This invite code already exists',
  [ErrorCode.LAST_ADMIN]: 'Cannot remove the only admin',
  [ErrorCode.SELF_REMOVAL]: 'Owner cannot remove themselves',
  [ErrorCode.FEEDBACK_NOT_ALLOWED]: 'Feedback is only allowed for completed meals',
  [ErrorCode.MEAL_ALREADY_COMPLETED]: 'Meal already completed',
  [ErrorCode.BATCH_UNAVAILABLE]: 'Batch is expired or discarded',
  [ErrorCode.UNIT_CONFIRM_REQUIRED]: 'Unit conversion not supported, please confirm',
  [ErrorCode.AI_UNAVAILABLE]: 'AI service unavailable, fallback applied',
  [ErrorCode.AI_VALIDATION_FAILED]: 'AI output failed validation',
  [ErrorCode.INTERNAL_ERROR]: 'Internal server error',
})

/**
 * How the UI should react to a code. Mirrors contract 05 §5 / 03 "前端处理约定".
 * Views branch on this instead of re-deriving `code / 100`.
 */
export const ErrorCategory = Object.freeze({
  VALIDATION: 'VALIDATION', // 400xx → inline field error
  AUTH: 'AUTH', // 401xx → clear token, redirect /login
  FORBIDDEN: 'FORBIDDEN', // 403xx → permission toast, hide entry
  NOT_FOUND: 'NOT_FOUND', // 404xx → empty state
  CONFLICT: 'CONFLICT', // 409xx → toast backend message
  AI_UNAVAILABLE: 'AI_UNAVAILABLE', // 422xx → degrade to manual
  SERVER: 'SERVER', // 500xx → error page + retry
})

/**
 * @param {number} code
 * @returns {string} one of ErrorCategory
 */
export function categorize(code) {
  if (code >= 40000 && code < 40100) return ErrorCategory.VALIDATION
  if (code >= 40100 && code < 40200) return ErrorCategory.AUTH
  if (code >= 40300 && code < 40400) return ErrorCategory.FORBIDDEN
  if (code >= 40400 && code < 40500) return ErrorCategory.NOT_FOUND
  if (code >= 40900 && code < 41000) return ErrorCategory.CONFLICT
  if (code >= 42200 && code < 42300) return ErrorCategory.AI_UNAVAILABLE
  return ErrorCategory.SERVER
}

/** True for 401xx — the class of error that concerns authentication. */
export function isAuthError(code) {
  // NOTE: contracts/05 §1 writes `code / 100 === 4 && code >= 40100 && ...`,
  // which is dead code (40103 / 100 === 401.03, never === 4) and would silently
  // never log the user out. Implemented with the intended semantics; reported to
  // the contract owner rather than copied verbatim.
  return code >= 40100 && code < 40200
}

/**
 * Should this error destroy the current session?
 *
 * NOT the same question as `isAuthError`. The 401xx band mixes two very
 * different situations:
 *
 *   40101 AUTHENTICATION_REQUIRED — no/invalid token        → tear down
 *   40103 SESSION_EXPIRED         — token expired           → tear down
 *   40102 INVALID_CREDENTIALS     — a LOGIN ATTEMPT failed   → do NOT tear down
 *
 * 40102 is about the credentials just typed, not about the session in hand.
 * Tearing down on it means: a failed "log in with the wrong password" silently
 * destroys a perfectly valid existing session (and fires an `unauthorized`
 * notice to every listener). Harmless-looking on the login screen, wrong
 * everywhere else — and the kind of bug that only shows up as "why was I logged
 * out?" in a multi-tab or demo scenario.
 *
 * @param {number} code
 * @returns {boolean}
 */
export function shouldTeardownSession(code) {
  if (!isAuthError(code)) return false
  return code !== ErrorCode.INVALID_CREDENTIALS
}

/** True for 422xx — AI failed, caller must fall back to the manual/rule path. */
export function isAiError(code) {
  return code >= 42200 && code < 42300
}

/** True for 404xx — render an empty state rather than an error. */
export function isNotFound(code) {
  return code >= 40400 && code < 40500
}
