/**
 * shopping store — requirements F02–F07. Contract 02 §F v1.10.0.
 *
 * UNIT RULE: the server emits one row per (ingredient, dimension), so an
 * ingredient can legitimately appear twice with different units. This store keeps
 * rows flat and keyed by item id; `grouped` mirrors the server's
 * `groupedByCategory` when present. There is NO client-side merging — doing so
 * would break the `unitNeedsConfirm` contract (04 §10) and silently under-buy.
 *
 * NO QUANTITY ARITHMETIC. `requiredQuantity` / `allocatedQuantity` /
 * `purchaseQuantity` are server-computed decimal strings; this store only ever
 * stores and replaces them verbatim (iron rules 4 and 6).
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as shoppingApi from '../api/shopping.js'
import { PurchaseState } from '../constants/enums.js'

export const useShoppingStore = defineStore('shopping', () => {
  const list = ref(null)
  const grouped = ref({})
  const loading = ref(false)
  const generating = ref(false)
  const purchasing = ref(null)
  const reconciling = ref(false)
  const error = ref(null)

  /** The `changed{updated,added,cancelled,untouched}` delta of the last reconcile. */
  const lastReconcile = ref(null)

  const items = computed(() => list.value?.items ?? [])

  const menuId = computed(() => list.value?.menuId ?? null)

  const isEmpty = computed(() => items.value.length === 0)

  /** Rows the server flagged as needing a unit confirmation (40933 / F04). */
  const needsUnitConfirm = computed(() => items.value.filter((i) => i.unitNeedsConfirm))

  const pendingItems = computed(() =>
    items.value.filter((i) => i.state === PurchaseState.PENDING),
  )

  const purchasedItems = computed(() =>
    items.value.filter((i) => i.state === PurchaseState.PURCHASED),
  )

  const cancelledItems = computed(() =>
    items.value.filter((i) => i.state === PurchaseState.CANCELLED),
  )

  /**
   * Rows still to buy: PENDING with something left to buy. `purchaseQuantity` may
   * be the string "0" when stock covers the need, and a zero row is not a chore.
   * Compared as a NUMBER only for this "is it zero" test — the value itself is
   * still rendered verbatim.
   */
  const toBuyItems = computed(() =>
    pendingItems.value.filter((i) => Number(i.purchaseQuantity) > 0),
  )

  /** Rows already covered by stock (prototype 44's "Already at home"). */
  const atHomeItems = computed(() =>
    items.value.filter((i) => Number(i.purchaseQuantity) <= 0 && i.state === PurchaseState.PENDING),
  )

  /**
   * Recompute `grouped` locally only as a presentation fallback, when the server
   * sent a flat payload or an empty `groupedByCategory`. No quantities are touched.
   * @param {object[]} rows
   */
  function regroup(rows) {
    const out = {}
    for (const row of rows) {
      const key = row.category || 'OTHER'
      if (!out[key]) out[key] = []
      out[key].push(row)
    }
    grouped.value = out
  }

  async function generate(targetMenuId) {
    generating.value = true
    error.value = null
    try {
      // The generate response is FLAT ({listId, menuId, items, groupedByCategory});
      // normalise it into the same shape as the fetch response ({list:{...}}) so
      // consumers only ever see one form.
      const data = await shoppingApi.generate({ menuId: targetMenuId })
      const rows = data.items ?? []
      list.value = { id: data.listId, menuId: data.menuId ?? targetMenuId ?? null, items: rows }
      grouped.value = data.groupedByCategory ?? {}
      if (!Object.keys(grouped.value).length) regroup(rows)
      return list.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      generating.value = false
    }
  }

  /**
   * @param {{ menuId?: string }} [params]
   */
  async function load(params = {}) {
    loading.value = true
    error.value = null
    try {
      const data = await shoppingApi.get(params)
      list.value = data.list ?? null
      grouped.value = data.list?.groupedByCategory ?? {}
      if (!Object.keys(grouped.value).length) regroup(items.value)
      return list.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  /**
   * PUT /shopping-lists/items/{id} — quantity, state or note, all optional.
   * @param {string} itemId
   * @param {{ purchaseQuantity?: string, state?: string, note?: string }} body
   */
  async function updateItem(itemId, body) {
    const data = await shoppingApi.updateItem(itemId, body)
    replaceItem(data.item)
    return data.item
  }

  /**
   * Toggle the "I bought this in the shop" checkbox.
   *
   * This is a CHECK, not a stock intake: it flips `state` between PENDING and
   * PURCHASED and creates no batch (02 §F). Stocking happens in `purchase`.
   *
   * @param {string} itemId
   * @param {boolean} bought
   */
  async function setBought(itemId, bought) {
    return updateItem(itemId, {
      state: bought ? PurchaseState.PURCHASED : PurchaseState.PENDING,
    })
  }

  /**
   * POST /shopping-lists/items/{id}/purchase — add to the fridge (F06).
   *
   * @param {string} itemId
   * @param {{ actualQuantity?: string, expiryDate?: string }} [options]
   *   `expiryDate` is optional; the server falls back to today + 7 (04 §13.1) and
   *   returns the date it actually used in `batch.expiryDate`.
   * @returns {Promise<{ item: object, batch: object }>}
   */
  async function purchase(itemId, options = {}) {
    purchasing.value = itemId
    try {
      const body = {}
      if (options.actualQuantity !== undefined && options.actualQuantity !== '') {
        body.actualQuantity = options.actualQuantity
      }
      if (options.expiryDate) body.expiryDate = options.expiryDate
      const data = await shoppingApi.purchase(itemId, body)
      replaceItem(data.item)
      return data
    } finally {
      purchasing.value = null
    }
  }

  /**
   * POST /shopping-lists/items — a hand-added row (manual: true).
   * @param {{ ingredientId: string, purchaseQuantity: string, unit: string, category?: string, note?: string }} body
   */
  async function addItem(body) {
    const data = await shoppingApi.addItem(body)
    if (data?.item && list.value) {
      const rows = [...(list.value.items ?? []), data.item]
      list.value = { ...list.value, items: rows }
      regroup(rows)
    }
    return data.item
  }

  /**
   * POST /decisions/{id}/menu-changed — reconciliation refresh (F07 / v1.10.0 F-d).
   *
   * The response replaces the whole list AND reports what moved in `changed`, so
   * the view can say "2 updated, 1 added, 1 removed, 3 unchanged" instead of
   * silently re-rendering. Rows that are purchased/cancelled or manual are never
   * touched by the server (04 §14).
   *
   * @param {string} decisionId
   * @param {string} [targetMenuId]
   */
  async function reconcile(decisionId, targetMenuId) {
    reconciling.value = true
    error.value = null
    try {
      const data = await shoppingApi.reconcile(decisionId, targetMenuId)
      if (data?.list) {
        list.value = data.list
        grouped.value = data.list.groupedByCategory ?? {}
        if (!Object.keys(grouped.value).length) regroup(items.value)
      }
      lastReconcile.value = data?.changed ?? null
      return { list: list.value, changed: lastReconcile.value }
    } catch (e) {
      error.value = e
      throw e
    } finally {
      reconciling.value = false
    }
  }

  /** @param {object} next */
  function replaceItem(next) {
    if (!next || !list.value) return
    const rows = (list.value.items ?? []).map((i) => (i.id === next.id ? next : i))
    list.value = { ...list.value, items: rows }
    regroup(rows)
  }

  /** Drop the cached list (menu switch, or the route changed). */
  function reset() {
    list.value = null
    grouped.value = {}
    error.value = null
    lastReconcile.value = null
  }

  return {
    list,
    grouped,
    loading,
    generating,
    purchasing,
    reconciling,
    error,
    lastReconcile,
    items,
    menuId,
    isEmpty,
    needsUnitConfirm,
    pendingItems,
    purchasedItems,
    cancelledItems,
    toBuyItems,
    atHomeItems,
    generate,
    load,
    updateItem,
    setBought,
    purchase,
    addItem,
    reconcile,
    reset,
  }
})
