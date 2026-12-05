<!--
  Dish library (route `/menu/library`, reworked 2026-12 per user decisions).

  TWO SECTIONS, ONE SEARCH BOX (user rulings 2026-12):
    1. "Cooked by your household" — /api/recipes/history ONLY (meals actually
       completed from confirmed menus). Self-created but never-cooked dishes
       are intentionally absent here (they remain in the recommendation pool).
       Local search filters THIS page's data client-side — history is small,
       and the backend endpoint stays untouched.
    2. "Online recipes" — GET /api/recipes/online (TheMealDB via backend proxy,
       user ruling: proxy not browser-direct). The backend NEVER 5xxs: network
       failure/timeout degrades to {online:false, items:[]} and this section
       hides itself with a note. When offline (or the request failed), only the
       local section remains — user ruling: "没网络时只显示本地做过的菜".
       A section badge marks these as external; they are NOT household data
       and cannot be planned/voted from here.

  AI recipe generation (/api/ai/recipe) is unaffected — the two features
  coexist per user decision.

  Server-owned data only (iron rule 4): cookingMinutes renders "25 min" from
  RecipeView; online rows render TheMealDB fields verbatim.
-->

<template>
  <AppShell>
    <div class="library-view">
      <div class="heading">
        <h1>{{ copy.title }}</h1>
        <p class="subtitle">{{ copy.subtitle }}</p>
      </div>

      <div class="searchbox">
        <AppIcon name="magnifying-glass" />
        <input
          ref="searchInput"
          v-model="query"
          type="search"
          :placeholder="copy.searchPlaceholder"
          :aria-label="copy.title"
          @input="onSearch"
        />
      </div>

      <!-- ===================== 1. Local: cooked dishes ===================== -->
      <div class="section-head">
        <h2>{{ copy.localTitle }}</h2>
        <span class="badge">{{ localFiltered.length }}</span>
      </div>

      <p v-if="loading" class="state-note" role="status" aria-live="polite">{{ copy.loading }}</p>
      <p v-else-if="error" class="state-note error" role="alert">{{ error }}</p>
      <p v-else-if="localFiltered.length === 0" class="state-note">
        {{ query ? copy.localEmptySearch : copy.localEmpty }}
      </p>

      <div v-else class="stack">
        <div v-for="dish in localFiltered" :key="dish.id" class="card dishcard">
          <button
            type="button"
            class="dishhead"
            :aria-expanded="opened === dish.id"
            @click="toggle(dish.id)"
          >
            <div class="left">
              <img v-if="dish.imageUrl" class="dishimg" :src="dish.imageUrl" :alt="dish.name" />
              <span v-else class="dishimg placeholder" aria-hidden="true">
                <AppIcon name="fork-knife" />
              </span>
              <div class="dishcopy">
                <h3>{{ dish.name }}</h3>
                <p class="sub">
                  {{ minutesLabel(dish) }}
                  <span v-if="dish.tags?.length"> · {{ dish.tags.join(', ') }}</span>
                </p>
              </div>
            </div>
            <span class="rowlink">
              {{ opened === dish.id ? copy.hide : copy.view }}
              <AppIcon name="caret-right" :class="{ flip: opened === dish.id }" />
            </span>
          </button>

          <div v-if="opened === dish.id" class="dishbody">
            <p v-if="dish.description" class="desc">{{ dish.description }}</p>
            <h4>{{ copy.ingredients }}</h4>
            <ul class="inglist">
              <li v-for="line in dish.ingredients ?? []" :key="line.ingredientId">
                <span>{{ line.ingredientName ?? line.ingredientId }}</span>
                <span class="qty">{{ line.quantity }} {{ line.unit }}</span>
              </li>
            </ul>
            <p v-if="!(dish.ingredients ?? []).length" class="state-note">{{ copy.noIngredients }}</p>
          </div>
        </div>
      </div>

      <!-- ===================== 2. Online recipes ===================== -->
      <div class="section-head">
        <h2>{{ copy.onlineTitle }}</h2>
        <span v-if="onlineAvailable" class="badge ghost">{{ copy.onlineBadge }}</span>
      </div>

      <p v-if="onlineChecking" class="state-note" role="status" aria-live="polite">{{ copy.loading }}</p>

      <!-- Offline / request failed: hide the section entirely, one note. -->
      <p v-else-if="!onlineAvailable && onlineSearched" class="state-note offline">
        {{ copy.onlineOffline }}
      </p>

      <template v-else-if="onlineAvailable">
        <p v-if="onlineRecipes.length === 0" class="state-note">
          {{ onlineQueryUsed ? copy.onlineEmptySearch : copy.onlineEmpty }}
        </p>

        <div v-else class="stack">
          <div v-for="dish in onlineRecipes" :key="dish.externalId" class="card dishcard online">
            <button
              type="button"
              class="dishhead"
              :aria-expanded="opened === dish.externalId"
              @click="toggle(dish.externalId)"
            >
              <div class="left">
                <img v-if="dish.imageUrl" class="dishimg" :src="dish.imageUrl" :alt="dish.name" />
                <span v-else class="dishimg placeholder" aria-hidden="true">
                  <AppIcon name="fork-knife" />
                </span>
                <div class="dishcopy">
                  <h3>{{ dish.name }}</h3>
                  <p class="sub">
                    {{ [dish.area, dish.category].filter(Boolean).join(' · ') }}
                  </p>
                </div>
              </div>
              <span class="rowlink">
                {{ opened === dish.externalId ? copy.hide : copy.view }}
                <AppIcon name="caret-right" :class="{ flip: opened === dish.externalId }" />
              </span>
            </button>

            <div v-if="opened === dish.externalId" class="dishbody">
              <p v-if="dish.instructions" class="desc clamp">{{ dish.instructions }}</p>
              <a
                v-if="dish.youtubeUrl"
                class="text-link"
                :href="dish.youtubeUrl"
                target="_blank"
                rel="noopener noreferrer"
              >
                {{ copy.watchVideo }}
              </a>
              <p class="fieldnote neutral">{{ copy.onlineSourceNote }}</p>
            </div>
          </div>
        </div>
      </template>

      <p v-if="onlineAvailable && total > recipes.length" class="fieldnote neutral">{{ countLine }}</p>
    </div>
  </AppShell>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { format, t } from '../i18n/en.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'
import * as recipeApi from '../api/recipe.js'

const copy = {
  ...t.library,
  loading: t.common.loading,
}

const route = useRoute()

/* ---------------- local section ---------------- */

const recipes = ref([]) // cooked dishes from /recipes/history
const query = ref('')
const loading = ref(true)
const error = ref('')
const opened = ref(typeof route.query.open === 'string' ? route.query.open : '')
const searchInput = ref(null)

/**
 * Client-side filter (user ruling: history is small, backend untouched).
 * Name match is case-insensitive substring; no server round-trip on typing.
 */
const localFiltered = computed(() => {
  const q = query.value.trim().toLowerCase()
  if (!q) return recipes.value
  return recipes.value.filter((dish) => (dish.name ?? '').toLowerCase().includes(q))
})

function minutesLabel(dish) {
  return dish.cookingMinutes ? format(t.common.minutes, { count: dish.cookingMinutes }) : ''
}

function toggle(id) {
  opened.value = opened.value === id ? '' : id
}

async function loadLocal() {
  loading.value = true
  error.value = ''
  try {
    const data = await recipeApi.history()
    recipes.value = data.items ?? []
  } catch (e) {
    error.value = e?.message || copy.loading
  } finally {
    loading.value = false
  }
}

/* ---------------- online section ---------------- */

const onlineRecipes = ref([])
const onlineAvailable = ref(false) // last request's reachability verdict
const onlineChecking = ref(false)
const onlineSearched = ref(false) // has any online request completed
const onlineQueryUsed = ref(false)
let searchTimer = null

const countLine = computed(() =>
  format(copy.more, { shown: recipes.value.length, total: recipes.value.length }),
)

async function loadOnline() {
  onlineChecking.value = true
  const q = query.value.trim()
  onlineQueryUsed.value = q.length > 0
  try {
    const data = await recipeApi.searchOnline(q ? { query: q } : {})
    // The backend degrades to {online:false, items:[]} instead of 5xx.
    onlineAvailable.value = data.online === true
    onlineRecipes.value = onlineAvailable.value ? (data.items ?? []) : []
  } catch {
    // Transport-level failure (app offline): same visual contract.
    onlineAvailable.value = false
    onlineRecipes.value = []
  } finally {
    onlineSearched.value = true
    onlineChecking.value = false
  }
}

function onSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    loadOnline()
    // Local list is already in memory — filtering is reactive via localFiltered.
  }, 250)
}

onMounted(() => {
  loadLocal()
  loadOnline()
})
</script>

<style>
.library-view {
  max-width: 720px;
}

.library-view .heading h1 {
  font-family: var(--font-display);
  font-size: 40px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
}

.library-view .heading .subtitle {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

.library-view .searchbox {
  display: flex;
  align-items: center;
  gap: var(--space-9);
  height: 46px;
  padding: 0 var(--space-13);
  margin: var(--space-17) 0 var(--space-13);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--muted);
}

.library-view .searchbox input {
  flex: 1 1 auto;
  min-width: 0;
  border: 0;
  background: none;
  font: inherit;
  font-weight: 650;
  color: var(--ink);
}

.library-view .searchbox input:focus {
  outline: none;
}

.library-view .section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  margin: var(--space-18) 0 var(--space-10);
}

.library-view .section-head h2 {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: var(--font-weight-display);
  letter-spacing: -0.6px;
}

.library-view .badge {
  display: inline-flex;
  align-items: center;
  padding: var(--space-5) var(--space-10);
  border-radius: var(--radius-badge);
  background: var(--mint);
  color: var(--green);
  font-size: 11px;
  font-weight: 800;
}

.library-view .badge.ghost {
  background: var(--surface-ghost);
  color: var(--muted);
}

.library-view .stack {
  display: flex;
  flex-direction: column;
  gap: var(--space-10);
}

.library-view .dishcard {
  padding: var(--space-13);
}

/* Online cards get a subtle outline to mark them as external content. */
.library-view .dishcard.online {
  border-color: var(--line-tint);
  background: var(--paper);
}

.library-view .dishhead {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  width: 100%;
  min-height: 57px;
  color: inherit;
  text-align: left;
}

.library-view .left {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.library-view .dishcopy {
  min-width: 0;
}

.library-view .dishcopy h3 {
  font-size: 14px;
  font-weight: 800;
  overflow-wrap: anywhere;
}

.library-view .dishcopy .sub {
  margin-top: var(--space-3);
  color: var(--muted);
  font-size: 11px;
  font-weight: 650;
}

.library-view .dishimg {
  flex: none;
  width: 52px;
  height: 52px;
  border-radius: var(--radius-card);
  object-fit: cover;
}

.library-view .dishimg.placeholder {
  display: grid;
  place-items: center;
  background: var(--mint);
  color: var(--green);
  font-size: 20px;
}

.library-view .rowlink {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  flex: none;
  color: var(--ink);
  font-size: 12px;
  font-weight: 800;
}

.library-view .rowlink svg.flip {
  transform: rotate(90deg);
}

.library-view .dishbody {
  margin-top: var(--space-13);
  padding-top: var(--space-13);
  border-top: 1px solid var(--line);
}

.library-view .dishbody .desc {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
  line-height: 1.45;
}

/* Online instructions can be long; clamp to a readable block. */
.library-view .dishbody .desc.clamp {
  display: -webkit-box;
  -webkit-line-clamp: 8;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.library-view .dishbody h4 {
  margin: var(--space-13) 0 var(--space-8);
  font-size: 11px;
  font-weight: 800;
  text-transform: uppercase;
  letter-spacing: 0.6px;
  color: var(--muted);
}

.library-view .inglist {
  margin: 0;
  padding: 0;
  list-style: none;
}

.library-view .inglist li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  padding: var(--space-8) 0;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  font-weight: 650;
}

.library-view .inglist li:last-child {
  border-bottom: 0;
}

.library-view .inglist .qty {
  flex: none;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}

.library-view .state-note {
  padding: var(--space-13) 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.library-view .state-note.error {
  color: var(--rust);
}

.library-view .state-note.offline {
  padding: var(--space-11) var(--space-13);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--surface-ghost);
}

.library-view .fieldnote {
  margin-top: var(--space-13);
  font-size: 11px;
  font-weight: 750;
}

.library-view .fieldnote.neutral {
  color: var(--muted);
}

/* ------------------------------------------------------------------ *
 * Responsive - the two contract breakpoints (690px main, 375px fine-tune),
 * plus the reduced-motion opt-out. This view shipped without any of the
 * three, unlike every other screen in the app.
 * ------------------------------------------------------------------ */

@media (max-width: 690px) {
  .library-view {
    max-width: none;
  }

  .library-view .heading h1 {
    font-size: 36px;
  }

  .library-view .dishcard {
    padding: var(--space-11);
  }
}

@media (max-width: 375px) {
  .library-view .heading h1 {
    font-size: 32px;
  }

  .library-view .section-head h2 {
    font-size: 21px;
  }

  .library-view .dishcard {
    padding: var(--space-10);
  }

  /* 52px thumbnail + copy + "View" chevron no longer fit on one 320px row. */
  .library-view .dishimg {
    width: 44px;
    height: 44px;
  }

  .library-view .dishhead {
    gap: var(--space-8);
  }

  .library-view .left {
    gap: var(--space-9);
  }

  .library-view .inglist li {
    gap: var(--space-8);
    font-size: 11px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .library-view *,
  .library-view *::before,
  .library-view *::after {
    transition: none !important;
    animation: none !important;
  }
}
</style>
