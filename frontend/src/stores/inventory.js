/**
 * Remaining Pinia store skeletons — contract 05 §3.
 *
 * These are intentionally thin: state shape and action names are fixed now so
 * pages can be written against a stable surface; the bodies land with each UI
 * screen. Every action already calls the real api module, so "implementing" a
 * screen is mostly wiring, not plumbing.
 *
 * Each store follows the same rules:
 *   - it never computes business values (scores, quantities, statuses)
 *   - it never sends familyId (iron rule 3)
 *   - it exposes `loading` / `error` so views can render skeletons and retries
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as inventoryApi from '../api/inventory.js'

/** inventory store — requirements C01–C07. */
export const useInventoryStore = defineStore('inventory', () => {
  const items = ref([])
  const expiring = ref({ expired: [], nearExpiry: [] })
  const filters = ref({ query: '', category: '', storageStatus: '' })
  const loading = ref(false)
  const saving = ref(false)
  const error = ref(null)
  const total = ref(0)

  /** Clearance board (C05): the server already sorted nearExpiry ascending. */
  const clearanceBoard = computed(() => [...expiring.value.nearExpiry])

  /** EXPIRED batches are display-only — they can never be recommended or used. */
  const expiredBatches = computed(() => [...expiring.value.expired])

  async function load(extra = {}) {
    loading.value = true
    error.value = null
    try {
      const params = { ...filters.value, ...extra }
      // Drop empty filters so the server does not receive `?category=`.
      Object.keys(params).forEach((k) => {
        if (params[k] === '' || params[k] == null) delete params[k]
      })
      const data = await inventoryApi.list(params)
      items.value = data.items ?? []
      total.value = data.total ?? items.value.length
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  async function add(body) {
    saving.value = true
    try {
      const data = await inventoryApi.add(body)
      items.value = [data.batch, ...items.value]
      return data.batch
    } finally {
      saving.value = false
    }
  }

  async function update(batchId, body) {
    saving.value = true
    try {
      const data = await inventoryApi.update(batchId, body)
      const i = items.value.findIndex((b) => b.id === batchId)
      if (i >= 0) items.value[i] = data.batch
      return data.batch
    } finally {
      saving.value = false
    }
  }

  async function remove(batchId) {
    await inventoryApi.remove(batchId)
    items.value = items.value.filter((b) => b.id !== batchId)
  }

  async function loadExpiring() {
    const data = await inventoryApi.expiring()
    expiring.value = { expired: data.expired ?? [], nearExpiry: data.nearExpiry ?? [] }
    return expiring.value
  }

  function setFilters(next) {
    filters.value = { ...filters.value, ...next }
  }

  return {
    items,
    expiring,
    filters,
    loading,
    saving,
    error,
    total,
    clearanceBoard,
    expiredBatches,
    load,
    add,
    update,
    remove,
    loadExpiring,
    setFilters,
  }
})
