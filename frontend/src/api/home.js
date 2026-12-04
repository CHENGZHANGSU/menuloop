/**
 * Home dashboard endpoint - contract 02 sectionB, requirements B01-B04.
 *
 * The dashboard is a server-side aggregate; every count in `todo` and every
 * `remainingDays` / `storageStatus` in `expiringIngredients` is computed by the
 * backend. The client renders them and never recounts (contract 12 section7).
 */

import { request } from './http.js'

/**
 * @typedef {object} CurrentMenu
 * @property {string} id
 * @property {string|null} cycleId
 * @property {string} targetDate `YYYY-MM-DD`
 * @property {'BREAKFAST'|'LUNCH'|'DINNER'} mealType
 * @property {Array<{ id: string, recipeId: string, recipeName: string, status: string, expectedDiners: number }>} meals
 * @property {Array<{ ingredientId: string, quantity: string, unit: string }>} requiredIngredients
 */

/**
 * @typedef {object} ExpiringIngredient
 * @property {string} batchId
 * @property {string} ingredientName
 * @property {string} quantity decimal STRING, rendered verbatim (iron rule 5)
 * @property {string} unit
 * @property {string} expiryDate `YYYY-MM-DD`
 * @property {number} remainingDays NEGATIVE when already expired (ruling B-c)
 * @property {'EXPIRED'|'NEAR_EXPIRY'} storageStatus
 */

/**
 * @typedef {object} Dashboard
 * @property {CurrentMenu|null} currentMenu
 * @property {ExpiringIngredient[]} expiringIngredients EXPIRED first, max 5
 * @property {{ pendingVotes: number, pendingPurchases: number, pendingFeedbacks: number }} todo
 * @property {{ decisionId: string, deadline: string, voted: boolean }|null} pendingVote
 * @property {string|null} serverTime ISO-8601, the countdown basis
 */

/**
 * GET /api/home/dashboard
 *
 * UPDATED FOR CONTRACT v1.6.0 - the earlier note here said this payload had no
 * `serverTime` and that the home card therefore had to avoid a live countdown.
 * That gap (reported as B5, originally against `/decisions/{id}/progress`) was
 * closed by the user's ruling B-b: `serverTime` is now a top-level field with
 * the same semantics as the progress endpoint. `stores/home.js` builds a clock
 * from it with `createServerClock`, per contract 05 section4.
 *
 * Two other v1.6.0 rulings this shape reflects:
 *   B-a  `currentMenu` is the SAME object as `GET /menus/current`'s `menu`, so
 *        the home card and UI08 share one type (`id` / `targetDate` /
 *        `meals[].recipeName`, NOT the old `menuId` / `date` / `recipes[].name`).
 *   B-c  `expiringIngredients` includes `EXPIRED` batches, sorted first, with a
 *        negative `remainingDays` that is deliberately not clamped to 0.
 *
 * Degradation (also v1.6.0): each `todo` counter independently falls back to 0
 * when its source module is not live, so a partial backend never 500s a first
 * screen. `currentMenu` and `expiringIngredients` do NOT degrade.
 *
 * @returns {Promise<Dashboard>}
 */
export function dashboard() {
  return request.get('/home/dashboard')
}

/** GET /api/health - used by the demo/health indicator. */
export function health() {
  return request.get('/health')
}

/**
 * GET /api/version - `dataVersion` lets a client detect that another family
 * member changed shared data (requirement I05).
 * @returns {Promise<{ dataVersion: number }>}
 */
export function version() {
  return request.get('/version')
}

export default { dashboard, health, version }
