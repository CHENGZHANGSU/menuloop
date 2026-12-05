<!--
  Dish library (route `/menu/library`, 2026-12).

  Reached from the "Browse >" link on the This-week landing page (WeekView).
  Full searchable recipe list: family dishes ∪ preset dishes via
  GET /api/recipes?query=, debounced 250ms, newest page size 50.

  `?open=<recipeId>` deep-link: WeekView's dish rows link here with the id so
  the library can highlight it; the detail is rendered inline as an expandable
  row (no separate recipe-detail route exists in the app).

  Server-owned data only (iron rule 4): cookingMinutes renders "25 min" from
  RecipeView; ingredients render verbatim with decimal-string quantities.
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

      <p v-if="loading" class="state-note" role="status" aria-live="polite">{{ copy.loading }}</p>
      <p v-else-if="error" class="state-note error" role="alert">{{ error }}</p>
      <p v-else-if="recipes.length === 0" class="state-note">{{ copy.dishesEmpty }}</p>

      <div v-else class="stack">
        <div v-for="dish in recipes" :key="dish.id" class="card dishcard">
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

      <p v-if="total > recipes.length" class="fieldnote neutral">{{ countLine }}</p>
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
  ...t.week,
  loading: t.common.loading,
}

const route = useRoute()

const recipes = ref([])
const total = ref(0)
const query = ref('')
const loading = ref(true)
const error = ref('')
const opened = ref(typeof route.query.open === 'string' ? route.query.open : '')
const searchInput = ref(null)
let searchTimer = null

const countLine = computed(() =>
  format(copy.more, { shown: recipes.value.length, total: total.value }),
)

function minutesLabel(dish) {
  return dish.cookingMinutes ? format(t.common.minutes, { count: dish.cookingMinutes }) : ''
}

function toggle(id) {
  opened.value = opened.value === id ? '' : id
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const data = await recipeApi.list(query.value.trim() ? { query: query.value.trim(), size: 50 } : { size: 50 })
    recipes.value = data.items ?? []
    total.value = data.total ?? recipes.value.length
  } catch (e) {
    error.value = e?.message || copy.loading
  } finally {
    loading.value = false
  }
}

function onSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(load, 250)
}

onMounted(load)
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

.library-view .stack {
  display: flex;
  flex-direction: column;
  gap: var(--space-10);
}

.library-view .dishcard {
  padding: var(--space-13);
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

.library-view .fieldnote {
  margin-top: var(--space-13);
  font-size: 11px;
  font-weight: 750;
}

.library-view .fieldnote.neutral {
  color: var(--muted);
}
</style>
