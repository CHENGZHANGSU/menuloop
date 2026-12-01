/**
 * home store — requirements B01–B04. Skeleton.
 *
 * The dashboard is a server aggregate; every counter here is displayed as-is.
 * The one caveat is the countdown: `pendingVote.deadline` arrives WITHOUT a
 * companion `serverTime` (reported as gap B5), so this store deliberately exposes
 * no live remaining-time helper for the home card. Falling back to the device
 * clock would violate the "投票截止" rule; views should show the deadline as a
 * static timestamp and let the vote screen own the live countdown.
 */

import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as homeApi from '../api/home.js'

export const useHomeStore = defineStore('home', () => {
  /** @type {import('vue').Ref<object|null>} */
  const dashboard = ref(null)
  const loading = ref(false)
  const error = ref(null)

  const currentMenu = computed(() => dashboard.value?.currentMenu ?? null)
  const expiringIngredients = computed(() => dashboard.value?.expiringIngredients ?? [])
  const todo = computed(
    () => dashboard.value?.todo ?? { pendingVotes: 0, pendingPurchases: 0, pendingFeedbacks: 0 },
  )
  const pendingVote = computed(() => dashboard.value?.pendingVote ?? null)

  const hasMenu = computed(() => Boolean(currentMenu.value))
  const hasExpiring = computed(() => expiringIngredients.value.length > 0)

  /** Total open items, used for the nav badge. */
  const todoCount = computed(
    () => todo.value.pendingVotes + todo.value.pendingPurchases + todo.value.pendingFeedbacks,
  )

  async function load() {
    loading.value = true
    error.value = null
    try {
      const data = await homeApi.dashboard()
      dashboard.value = data
      return data
    } catch (e) {
      error.value = e
      throw e
    } finally {
      loading.value = false
    }
  }

  return {
    dashboard,
    loading,
    error,
    currentMenu,
    expiringIngredients,
    todo,
    pendingVote,
    hasMenu,
    hasExpiring,
    todoCount,
    load,
  }
})
