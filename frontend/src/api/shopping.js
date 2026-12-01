/**
 * Shopping list endpoints — contract 02 §F, rules F02–F07.
 *
 * v1.1 UNIT RULE: the server groups by `(ingredientId, dimension)` and emits one
 * ROW PER DIMENSION. A single ingredient can therefore appear twice (e.g. 500 g
 * and 2 pc), each row carrying its own `unit` and `unitNeedsConfirm: true`. The
 * client renders rows and must never merge them (contract 04 §10).
 *
 * `purchaseQuantity`, `allocatedQuantity` and `requiredQuantity` are decimal
 * STRINGS computed by the server; do not subtract them locally.
 */

import { request } from './http.js'
import { withIdempotency } from './idempotency.js'

/**
 * @typedef {object} ShoppingItem
 * @property {string} id
 * @property {string} ingredientId
 * @property {string} ingredientName
 * @property {string} category
 * @property {string} requiredQuantity   decimal STRING
 * @property {string} allocatedQuantity  decimal STRING
 * @property {string} purchaseQuantity   decimal STRING, server-computed, >= 0
 * @property {string} unit               always present since v1.1
 * @property {boolean} unitNeedsConfirm  true when another dimension also exists
 * @property {'PENDING'|'PURCHASED'|'CANCELLED'} state
 * @property {Array<{ batchId: string, quantity: string, expiryDate: string }>} allocations
 */

/**
 * POST /api/shopping-lists/generate
 * NOTE the response shape differs from `get()`: this one is FLAT
 * (`{listId, items}`) while the fetch is NESTED (`{list:{items,...}}`).
 * Both are handled here so the store never has to care (reported as gap S3).
 *
 * @param {{ menuId: string }} body
 * @returns {Promise<{ listId: string, items: ShoppingItem[] }>}
 */
export function generate(body) {
  return request.post('/shopping-lists/generate', body)
}

/**
 * GET /api/shopping-lists
 * @returns {Promise<{ list: { id: string, items: ShoppingItem[], groupedByCategory: Record<string, ShoppingItem[]> } }>}
 */
export function get() {
  return request.get('/shopping-lists')
}

/**
 * PUT /api/shopping-lists/items/{itemId}
 * @param {string} itemId
 * @param {{ purchaseQuantity?: string, state?: string }} body
 * @returns {Promise<{ item: ShoppingItem }>}
 */
export function updateItem(itemId, body) {
  return request.put(`/shopping-lists/items/${encodeURIComponent(itemId)}`, body)
}

/**
 * POST /api/shopping-lists/items/{itemId}/purchase — confirm purchase & stock it (F06).
 * Idempotent under strategy A: a repeat call returns the original result.
 * @param {string} itemId
 * @param {{ actualQuantity: string }} body
 * @returns {Promise<{ item: ShoppingItem, batch: object }>}
 */
export function purchase(itemId, body) {
  // CREATES A BATCH (stock intake) — idempotent across retries (contract v1.3).
  // A retried purchase must not create a second batch for the same item.
  return withIdempotency(`shopping:purchase:${itemId}`, (config) =>
    request.post(`/shopping-lists/items/${encodeURIComponent(itemId)}/purchase`, body, config),
  )
}

/**
 * POST /api/shopping-lists — ADDING A NEW ITEM.
 *
 * ⚠️ NOT YET IN THE CONTRACT. `页面与路由.md` UI09 lists "add item" as a P0
 * action, but contract 02 §F defines no create-item endpoint (reported as gap S1).
 * The function is defined here against the most obvious REST shape so the store
 * API is stable, but it will 404 until the contract owner rules on it. It is
 * exported separately (not in the default export) to make the provisional status
 * obvious at every call site.
 *
 * @param {{ ingredientId: string, purchaseQuantity: string, unit: string }} body
 * @returns {Promise<{ item: ShoppingItem }>}
 */
export function addItem(body) {
  return request.post('/shopping-lists/items', body)
}

export default { generate, get, updateItem, purchase }
