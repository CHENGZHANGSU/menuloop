/**
 * Shopping list endpoints — contract 02 §F (v1.10.0 rewrite), rules F02–F07.
 *
 * UNIT RULE: the server groups by `(ingredientId, dimension)` and emits one
 * ROW PER DIMENSION. A single ingredient can therefore appear twice (e.g. 500 g
 * and 2 pc), each row carrying its own `unit` and `unitNeedsConfirm: true`. The
 * client renders rows and must never merge them (contract 04 §10).
 *
 * `purchaseQuantity`, `allocatedQuantity`, `requiredQuantity` and every
 * `allocations[].quantity` are decimal STRINGS computed by the server; the client
 * never subtracts them, never converts a unit and never re-derives a quantity
 * (iron rule 4 / iron rule 6).
 *
 * v1.10.0 changes landing in this file:
 *   - `updateItem` accepts `note` (02 §F PUT body is fully optional);
 *   - `purchase` accepts an optional `expiryDate` (F-c: the server defaults to
 *     today + 7 and always reports the date it actually used);
 *   - `addItem` is a CONTRACTED endpoint since v1.2 (the old "not in the contract,
 *     will 404" note was stale and wrong);
 *   - `reconcile` wraps `POST /decisions/{id}/menu-changed`, which v1.10.0 F-d
 *     redefined from "menu change hook" to a reconciliation refresh that returns
 *     a `changed{updated,added,cancelled,untouched}` delta.
 */

import { request } from './http.js'
import { withIdempotency } from './idempotency.js'

/**
 * @typedef {object} ShoppingAllocation
 * @property {string} batchId
 * @property {string} quantity     decimal STRING, in the row's base unit
 * @property {string} expiryDate   YYYY-MM-DD snapshot (01 §2.9 F-c)
 */

/**
 * @typedef {object} ShoppingItem  (contract 01 §2.9)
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
 * @property {boolean} manual            true for user-added rows (never auto-cancelled)
 * @property {string|null} note
 * @property {ShoppingAllocation[]} allocations
 */

/**
 * @typedef {object} ShoppingList  the `list` object shared by GET and reconcile
 * @property {string} id
 * @property {string} menuId
 * @property {ShoppingItem[]} items
 * @property {Record<string, ShoppingItem[]>} groupedByCategory
 */

/**
 * @typedef {object} ReconcileDelta  "what the refresh changed" (02 §F, F-d)
 * @property {number} updated
 * @property {number} added
 * @property {number} cancelled
 * @property {number} untouched
 */

/**
 * POST /api/shopping-lists/generate
 *
 * Response shape NOTE (contract v1.10.0 F-g): this endpoint is FLAT
 * (`{listId, menuId, items, groupedByCategory}`) while `get()` is NESTED
 * (`{list:{...}}`). Both are normalised by the store so consumers see one form.
 * Generating twice for the same `menuId` reuses and recomputes the same list.
 *
 * @param {{ menuId: string }} body
 * @returns {Promise<{ listId: string, menuId: string, items: ShoppingItem[], groupedByCategory: Record<string, ShoppingItem[]> }>}
 */
export function generate(body) {
  return request.post('/shopping-lists/generate', body)
}

/**
 * GET /api/shopping-lists?menuId=…
 *
 * `menuId` is optional (contract v1.10.0 F-h): the server picks the family's
 * newest list when it is omitted. `list` is `null` when there is no list at all —
 * that is the empty state, not an error.
 *
 * @param {{ menuId?: string }} [params]
 * @returns {Promise<{ list: ShoppingList|null }>}
 */
export function get(params = {}) {
  const menuId = params?.menuId
  return request.get('/shopping-lists', menuId ? { params: { menuId } } : undefined)
}

/**
 * PUT /api/shopping-lists/items/{itemId}
 *
 * All three body fields are optional; only the ones present are updated.
 * Setting `state: PURCHASED` here does NOT create a batch — that is `/purchase`.
 *
 * @param {string} itemId
 * @param {{ purchaseQuantity?: string, state?: string, note?: string }} body
 * @returns {Promise<{ item: ShoppingItem }>}
 */
export function updateItem(itemId, body) {
  return request.put(`/shopping-lists/items/${encodeURIComponent(itemId)}`, body)
}

/**
 * POST /api/shopping-lists/items/{itemId}/purchase — confirm purchase & stock it (F06).
 *
 * Idempotent under strategy A: a repeat call returns the original result and
 * never creates a second batch. The server returns the batch it actually
 * created, including the `expiryDate` it settled on (F-c: `today + 7` when the
 * request omits it), so the UI can tell the user the real use-by date.
 *
 * @param {string} itemId
 * @param {{ actualQuantity?: string, expiryDate?: string }} body
 * @returns {Promise<{ item: ShoppingItem, batch: object }>}
 */
export function purchase(itemId, body) {
  // CREATES A BATCH (stock intake) — idempotent across retries (contract v1.3).
  return withIdempotency(`shopping:purchase:${itemId}`, (config) =>
    request.post(`/shopping-lists/items/${encodeURIComponent(itemId)}/purchase`, body, config),
  )
}

/**
 * POST /api/shopping-lists/items — add an item by hand (contract 02 §F, since v1.2).
 *
 * The row comes back with `manual: true`, which is what keeps F07's reconciliation
 * from cancelling or overwriting it (01 §2.9 F-a, 04 §14 invariant 2). A manual
 * row keeps the unit the user typed and always has `unitNeedsConfirm: false`.
 *
 * @param {{ ingredientId: string, purchaseQuantity: string, unit: string, category?: string, note?: string }} body
 * @returns {Promise<{ item: ShoppingItem }>}
 */
export function addItem(body) {
  return request.post('/shopping-lists/items', body)
}

/**
 * POST /api/decisions/{id}/menu-changed — reconciliation refresh (F07 / v1.10.0 F-d).
 *
 * Despite the URL it is NOT "the menu was edited". No endpoint in the system can
 * edit a confirmed menu, so v1.10.0 redefined it as: recompute the list from the
 * menu's current state plus current stock, and converge the difference onto
 * `PENDING` rows only. Rows that are PURCHASED/CANCELLED and manual rows are
 * never touched (04 §14 invariants 1 and 2).
 *
 * @param {string} decisionId
 * @param {string} [menuId] omitted → the cycle's confirmed menu
 * @returns {Promise<{ list: ShoppingList, changed: ReconcileDelta }>}
 */
export function reconcile(decisionId, menuId) {
  const body = menuId ? { menuId } : {}
  return request.post(`/decisions/${encodeURIComponent(decisionId)}/menu-changed`, body)
}

export default { generate, get, updateItem, purchase, addItem, reconcile }
