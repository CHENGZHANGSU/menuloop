/**
 * Server-authoritative clock.
 *
 * Rule "Voting deadline" (contract 05 §4): the countdown MUST be derived from
 * the server's clock, never from the local one — otherwise a user can change
 * their device time and vote after the deadline. The API returns `serverTime`
 * alongside every deadline-bearing payload, so we compute a fixed skew once and
 * then advance with a monotonic local stopwatch.
 *
 * IMPORTANT: this module only does time arithmetic. It never decides whether
 * voting is allowed, whether a cycle is settled, or anything about consensus —
 * those are server-computed (iron rule 4). It answers exactly one question:
 * "how many milliseconds remain until deadline, according to the server?"
 */

/**
 * @typedef {object} ServerClock
 * @property {number} skewMs      serverTime - localTime, sampled once
 * @property {boolean} calibrated false when serverTime was missing/unparsable
 * @property {() => number} now   current server-side epoch millis
 * @property {(deadline: string) => (number|null)} remainingMs  null when unparsable
 * @property {(deadline: string) => boolean} isExpired
 */

/** In-memory clock used when the server gave us nothing. Skew 0 = trust device. */
const UNCALIBRATED = Object.freeze({ calibrated: false, skewMs: 0 })

/**
 * Build a clock from an API-provided `serverTime`.
 *
 * @param {string|number|undefined|null} serverTime ISO-8601 string from the API
 * @returns {ServerClock}
 */
export function createServerClock(serverTime) {
  const parsed = parseTime(serverTime)
  const base = parsed === null ? UNCALIBRATED : { calibrated: true, skewMs: parsed - Date.now() }

  return {
    skewMs: base.skewMs,
    calibrated: base.calibrated,
    now: () => Date.now() + base.skewMs,
    remainingMs: (deadline) => {
      const target = parseTime(deadline)
      if (target === null) return null
      return target - (Date.now() + base.skewMs)
    },
    isExpired: (deadline) => {
      const target = parseTime(deadline)
      if (target === null) return false
      return target - (Date.now() + base.skewMs) <= 0
    },
  }
}

/**
 * Tolerant ISO-8601 parsing. Returns null (never NaN) so callers can branch.
 * @param {unknown} value
 * @returns {number|null}
 */
export function parseTime(value) {
  if (typeof value === 'number' && Number.isFinite(value)) return value
  if (typeof value !== 'string' || value === '') return null
  const ms = Date.parse(value)
  return Number.isFinite(ms) ? ms : null
}

/**
 * Break a remaining-milliseconds value into display parts.
 *
 * This is formatting only — it does not decide whether the user may vote, it
 * just turns "3_723_000" into { hours: 1, minutes: 2, seconds: 3, expired: false }.
 * Overdue values are clamped to zero so the UI can never render "-0:00:05".
 *
 * @param {number|null} remainingMs
 * @returns {{ hours: number, minutes: number, seconds: number, expired: boolean, valid: boolean }}
 */
export function splitRemaining(remainingMs) {
  if (remainingMs === null) {
    return { hours: 0, minutes: 0, seconds: 0, expired: false, valid: false }
  }
  const clamped = Math.max(0, Math.floor(remainingMs / 1000))
  return {
    hours: Math.floor(clamped / 3600),
    minutes: Math.floor((clamped % 3600) / 60),
    seconds: clamped % 60,
    expired: remainingMs <= 0,
    valid: true,
  }
}
