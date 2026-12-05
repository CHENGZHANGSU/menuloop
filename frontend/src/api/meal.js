/**
 * Menu & meal execution endpoints — contract 02 §F (v1.10.0 rewrite), rules
 * F01/F08/F09/F10.
 *
 * Iron rule: stock deduction happens entirely on the server (contract 04 §11).
 * `complete()` sends the consumed quantities the user confirmed (or nothing at
 * all, which makes the server derive them from the recipe — F-b); the server
 * decides which batches to draw from (FIFO, never EXPIRED) and returns what it
 * actually deducted. The client never pre-computes a deduction plan.
 *
 * v1.10.0 changes landing in this file:
 *   - `getMenu(menuId)` wraps the NEW `GET /api/menus/{menuId}` (F-a). Without it
 *     `/menu/detail/:menuId` could only ever show the *current* menu, so a
 *     historical menu link rendered content that disagreed with the URL;
 *   - the `Menu` typedef uses `targetDate`, not the contract's `"date"` typo
 *     (F-l), and carries the derived `menuStatus` (F-f);
 *   - the `Meal` typedef matches `01 §2.10` exactly — `menuId` and `assigneeId`
 *     are BOTH present (F-j), so the home dashboard and this screen share one type;
 *   - `complete()` may be called with no `consumptions` at all (F-b).
 */

import { request } from './http.js'
import { withIdempotency } from './idempotency.js'

/**
 * @typedef {object} Consumption
 * @property {string} ingredientId
 * @property {string} quantity   decimal STRING
 * @property {string} unit
 */

/**
 * @typedef {object} Meal  (contract 01 §2.10 — the single agreed shape, F-j)
 * @property {string} id
 * @property {string} menuId
 * @property {string} recipeId
 * @property {string} recipeName
 * @property {'PENDING'|'COMPLETED'|'CANCELLED'} status
 * @property {number} expectedDiners
 * @property {string|null} assigneeId
 */

/**
 * @typedef {object} RequiredIngredient
 * @property {string} ingredientId
 * @property {string} ingredientName   added in v1.10.0 (F-l)
 * @property {string} quantity         decimal STRING
 * @property {string} unit
 */

/**
 * @typedef {object} Menu  (contract 02 §F "统一形状：menu")
 * @property {string} id
 * @property {string} cycleId
 * @property {string} targetDate       YYYY-MM-DD  (NOT `date` — see F-l)
 * @property {'BREAKFAST'|'LUNCH'|'DINNER'} mealType
 * @property {'PENDING'|'IN_PROGRESS'|'COMPLETED'|'CANCELLED'|'PARTIAL'} menuStatus
 *                                     derived server-side, never stored (04 §17)
 * @property {Meal[]} meals
 * @property {RequiredIngredient[]} requiredIngredients
 */

/**
 * @typedef {object} InventoryUpdate  what the deduction actually took
 * @property {string} batchId
 * @property {string} ingredientId
 * @property {string} deducted    decimal STRING
 * @property {string} remaining   decimal STRING
 */

/**
 * GET /api/menus/current — the family's most recent confirmed menu (F01).
 * `menu` is an explicit `null` when there is none (same source as the home card).
 * @returns {Promise<{ menu: Menu|null }>}
 */
export function current() {
  return request.get('/menus/current')
}

/**
 * GET /api/menus/{menuId} — one specific menu (contract v1.10.0 F-a, NEW).
 *
 * UI08's route is `/menu/detail/:menuId`, so this is the only call that can make
 * the page agree with its URL: a historical menu id, a deep link or a reload all
 * land on the right menu instead of silently falling back to "the current one".
 * A menu belonging to another family answers 40301 (not 404 — no enumeration).
 *
 * @param {string} menuId
 * @returns {Promise<{ menu: Menu }>}
 */
export function getMenu(menuId) {
  return request.get(`/menus/${encodeURIComponent(menuId)}`)
}

/**
 * POST /api/meals/{id}/complete — mark done and deduct stock (F08).
 *
 * `consumptions` is OPTIONAL (contract v1.10.0 F-b): omit it (or pass an empty
 * array) and the server derives the quantities from the recipe, WITHOUT
 * multiplying by `expectedDiners` (04 §11.1). The response's `consumptions` is
 * the list actually used — render that, never a locally recomputed one.
 *
 * The whole call fails atomically if any ingredient is short (40905) and does no
 * partial deduction.
 *
 * @param {string} id
 * @param {Consumption[]} [consumptions]
 * @returns {Promise<{ meal: Meal, consumptions: Consumption[], inventoryUpdates: InventoryUpdate[] }>}
 */
export function complete(id, consumptions) {
  // DEDUCTS STOCK — must be idempotent across retries (contract v1.3).
  // The key is held per meal, so a timed-out request that the user retries is
  // recognised by the server instead of deducting twice.
  //
  // `consumptions` is omitted from the body entirely when the caller passed
  // nothing: sending `{consumptions: undefined}` serialises away anyway, but
  // being explicit keeps the "server derives it" path obvious.
  const body = Array.isArray(consumptions) ? { consumptions } : {}
  return withIdempotency(`meal:complete:${id}`, (config) =>
    request.post(`/meals/${encodeURIComponent(id)}/complete`, body, config),
  )
}

/**
 * POST /api/meals/{id}/cancel — cancel a meal (F08).
 *
 * Never touches stock, never records a `MealConsumption` and never opens a
 * feedback entry (04 §12). A meal that is already terminal answers 40931 whose
 * message is overridden to `Meal already finished` (02 §F b7); the client still
 * branches on the code, never on the message.
 *
 * @param {string} id
 * @returns {Promise<{ meal: Meal, inventoryUpdates: InventoryUpdate[] }>}
 */
export function cancel(id) {
  return request.post(`/meals/${encodeURIComponent(id)}/cancel`)
}

/**
 * GET /api/menus/history (F09) — newest `targetDate` first.
 * @param {{ page?: number, size?: number }} [params]
 * @returns {Promise<{ items: Menu[], page: number, size: number, total: number }>}
 */
export function history(params = {}) {
  return request.get('/menus/history', { params })
}

/**
 * POST /api/tasks/{mealId}/claim (P1, F10)
 * The claimer is the caller — no body, and `familyId`/`userId` stay server-side
 * (iron rule 3). Re-claiming a meal already claimed by someone else overwrites
 * it with the caller, which is the prototype's "I'll cook" grab-the-task action.
 *
 * @param {string} mealId
 * @returns {Promise<{ meal: Meal }>}
 */
export function claim(mealId) {
  return request.post(`/tasks/${encodeURIComponent(mealId)}/claim`)
}

/**
 * GET /api/menus/week?startDate=YYYY-MM-DD (2026-12, "This week" landing page).
 * Always returns 7 days × 3 meals (BREAKFAST/LUNCH/DINNER, fixed order); a slot
 * with no confirmed menu has `menu: null` → the UI shows "No meal planned".
 * `voting` is non-null only when the slot's menu comes from a cycle that is
 * currently open for voting — that row's arrow links to /menu/vote/:id.
 *
 * @param {{ startDate?: string }} [params] startDate omitted = today
 * @returns {Promise<{ startDate: string, endDate: string, days: Array<{ date: string, meals: Array<{ mealType: string, menu: object|null, voting: { decisionId: string, deadline: string, voted: boolean }|null }> }> }>}
 */
export function week(params = {}) {
  return request.get('/menus/week', { params })
}

export default { current, getMenu, complete, cancel, history, claim, week }
