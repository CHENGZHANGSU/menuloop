/**
 * Inventory endpoints — contract 02 §C.
 *
 * Note what this module deliberately does NOT do: it never computes
 * `storageStatus`, `remainingDays`, or supply-vs-demand subtraction. Those are
 * server-computed fields (iron rule 4 / contract 04 §1–2); the client only reads
 * and renders them.
 */

import { request } from './http.js'

/**
 * @typedef {object} Batch
 * @property {string} id
 * @property {string} ingredientId
 * @property {string} ingredientName
 * @property {string} category
 * @property {string} quantity        decimal STRING, e.g. "6"
 * @property {string} unit
 * @property {string} expiryDate      YYYY-MM-DD
 * @property {'NORMAL'|'NEAR_EXPIRY'|'EXPIRED'} storageStatus  server-computed
 * @property {string} storageLocation
 * @property {'ACTIVE'|'CONSUMED'|'DISCARDED'} state
 * @property {'MANUAL'|'PURCHASE'} source
 * @property {number} remainingDays   server-computed
 * @property {string} [createdAt]
 */

/**
 * GET /api/inventory
 * @param {{ query?: string, category?: string, storageStatus?: string, page?: number, size?: number }} [params]
 * @returns {Promise<{ items: Batch[], page: number, size: number, total: number }>}
 */
export function list(params = {}) {
  return request.get('/inventory', { params })
}

/**
 * POST /api/inventory — record a new batch.
 * @param {{ ingredientName: string, category: string, quantity: string, unit: string, expiryDate: string, storageLocation?: string }} body
 * @returns {Promise<{ batch: Batch }>}
 */
export function add(body) {
  return request.post('/inventory', body)
}

/**
 * PUT /api/inventory/batch/{batchId}
 * @param {string} batchId
 * @param {{ quantity?: string, unit?: string, expiryDate?: string, storageLocation?: string }} body
 * @returns {Promise<{ batch: Batch }>}
 */
export function update(batchId, body) {
  return request.put(`/inventory/batch/${encodeURIComponent(batchId)}`, body)
}

/**
 * DELETE /api/inventory/batch/{batchId} — soft delete (state → DISCARDED).
 * @param {string} batchId
 * @returns {Promise<{ ok: boolean }>}
 */
export function remove(batchId) {
  return request.del(`/inventory/batch/${encodeURIComponent(batchId)}`)
}

/**
 * GET /api/inventory/expiring — the clearance board (C04/C05).
 * `nearExpiry` is already sorted by remainingDays ascending by the server.
 * @returns {Promise<{ expired: Batch[], nearExpiry: Batch[] }>}
 */
export function expiring() {
  return request.get('/inventory/expiring')
}

/**
 * POST /api/inventory/parse-natural (P1) — parse only, does NOT persist.
 * On 42201 the caller must fall back to the manual form (iron rule 7).
 * @param {{ text: string }} body
 * @returns {Promise<{ items: Array<{ ingredientName: string, quantity: string, unit: string, expiryDate: string, confidence: number }>, requiresConfirmation: boolean }>}
 */
export function parseNatural(body) {
  return request.post('/inventory/parse-natural', body)
}

/**
 * POST /api/inventory/voice-to-text (P1) — multipart upload.
 * @param {Blob|File} audio
 * @returns {Promise<{ text: string }>}
 */
export function voiceToText(audio) {
  const form = new FormData()
  form.append('audio', audio)
  return request.post('/inventory/voice-to-text', form)
}

export default { list, add, update, remove, expiring, parseNatural, voiceToText }
