/**
 * shopping store — requirements F02–F06. Skeleton.
 *
 * v1.1 UNIT RULE: the server emits one row per (ingredient, dimension), so an
 * ingredient can legitimately appear twice with different units. This store keeps
 * rows flat and keyed by item id; `grouped` mirrors the server's
 * `groupedByCategory` when present. There is NO client-side merging — doing so
 * would break the `unitNeedsConfirm` contract (04 §10).
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as shoppingApi from '../api/shopping.js'

export const useShoppingStore = defineStore('shopping', () => {
  const list = ref(null)
  const grouped = ref({})
  const loading = ref(false)
  const generating = ref(false)
  const purchasing = ref(null)
  const error = ref(null)

  const items = computed(() => list.value?.items ?? [])

  const isEmpty = computed(() => items.value.length === 0)

  /** Rows the server flagged as needing a unit confirmation (40933 / F04). */
  const needsUnitConfirm = computed(() => items.value.filter((i) => i.unitNeedsConfirm))

  const pendingItems = computed(() => items.value.filter((i) => i.state === 'PENDING'))

  /**
   * Recompute `grouped` locally only as a presentation fallback for the generate
   * response, which is flat (contract gap S3). No quantities are touched.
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

  async function generate(menuId) {
    generating.value = true
    error.value = null
    try {
      // The generate response is FLAT ({listId, items}); normalise it into the
      // same shape as the fetch response so consumers see one form only.
      const data = await shoppingApi.generate({ menuId })
      list.value = { id: data.listId, items: data.items ?? [] }
      regroup(data.items ?? [])
      return list.value
    } catch (e) {
      error.value = e
      throw e
    } finally {
      generating.value = false
    }
  }

  async function load() {
    loading.value = true
    error.value = null
    try {
      const data = await shoppingApi.get()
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

  async function updateItem(itemId, body) {
    const data = await shoppingApi.updateItem(itemId, body)
    replaceItem(data.item)
    return data.item
  }

  async function purchase(itemId, actualQuantity) {
    purchasing.value = itemId
    try {
      const data = await shoppingApi.purchase(itemId, { actualQuantity })
      replaceItem(data.item)
      return data
    } finally {
      purchasing.value = null
    }
  }

  /** @param {object} next */
  function replaceItem(next) {
    if (!next || !list.value) return
    const rows = (list.value.items ?? []).map((i) => (i.id === next.id ? next : i))
    list.value = { ...list.value, items: rows }
    regroup(rows)
  }

  return {
    list,
    grouped,
    loading,
    generating,
    purchasing,
    error,
    items,
    isEmpty,
    needsUnitConfirm,
    pendingItems,
    generate,
    load,
    updateItem,
    purchase,
  }
})
