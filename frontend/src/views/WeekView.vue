<!--
  UI05-rework - "This week" meal landing page (route `/menu/recommend`, 2026-12).

  REPLACES the recommend flow as the Meals tab landing page; the D01-D10
  recommendation flow moved to /menu/plan, reachable from "Plan a meal >"
  and each empty slot's "Plan >" arrow (user decision 2026-12).

  VISUAL SOURCE: user-supplied screenshot - "This week" heading, date range
  subline, 7 day chips, "{date} meal schedule" with 3 fixed meal rows
  (Breakfast/Lunch/Dinner), each row arrow-linking to its detail, then a
  "Dish library" section with 4 dishes and a "Browse >" link.

  DATA (2026-12 week endpoint): GET /api/menus/week?startDate= - the server
  owns the 7x3 grouping (iron rule 4); empty slots have menu:null and render
  "No meal planned". Rows with voting:{decisionId} link to the ballot; rows
  with a menu link to /menu/detail/:menuId; empty rows link to /menu/plan.
  Cooking start times are NOT shown (no such backend field, user ruling).

  Dish library: GET /api/recipes?query= live search, first 4 results; Browse
  opens /menu/library (full searchable list). cookingMinutes now comes from
  RecipeView (backend added in the same change).
-->

<template>
  <AppShell>
    <div class="week-view">
      <!-- ================= heading ================= -->
      <div class="heading">
        <div class="title-row">
          <h1>{{ copy.title }}</h1>
          <!-- Shown only when browsing away from the current week; one tap
               snaps back to today's week without paging through. -->
          <button
            v-if="!isCurrentWeek"
            type="button"
            class="text-link"
            @click="goToCurrentWeek"
          >
            {{ copy.backToThisWeek }}
          </button>
        </div>
        <p class="subtitle">{{ rangeLabel }}</p>
      </div>

      <!-- ================= week pager ================= -->
      <div class="weekpager" role="group" :aria-label="copy.weekPagerLabel">
        <button
          type="button"
          class="pager-btn"
          :disabled="loading"
          :aria-label="copy.prevWeek"
          @click="shiftWeek(-1)"
        >
          <AppIcon name="arrow-left" />
        </button>
        <span class="pager-label" aria-hidden="true">{{ rangeLabel }}</span>
        <button
          type="button"
          class="pager-btn"
          :disabled="loading"
          :aria-label="copy.nextWeek"
          @click="shiftWeek(1)"
        >
          <AppIcon name="arrow-right" />
        </button>
      </div>

      <!-- ================= 7 day chips ================= -->
      <div class="daystrip" role="tablist" :aria-label="copy.daysLabel">
        <button
          v-for="(day, index) in week.days"
          :key="day.date"
          type="button"
          role="tab"
          class="daychip"
          :class="{ on: selected === index }"
          :aria-selected="selected === index"
          @click="selected = index"
        >
          <span class="dow">{{ weekdayShort(day.date) }}</span>
          <span class="dom">{{ dayOfMonth(day.date) }}</span>
        </button>
      </div>

      <!-- ================= meal schedule for the selected day ================= -->
      <div class="section-head">
        <h2>{{ scheduleTitle }}</h2>
        <RouterLink class="text-link" :to="planTarget">
          {{ copy.planMeal }}
          <AppIcon name="caret-right" />
        </RouterLink>
      </div>

      <p v-if="loading" class="state-note" role="status" aria-live="polite">{{ copy.loading }}</p>
      <p v-else-if="error" class="state-note error" role="alert">{{ error }}</p>

      <div v-else class="card list">
        <div v-for="meal in selectedDay.meals" :key="meal.mealType" class="lineitem mealrow">
          <div class="left">
            <span class="iconbox" aria-hidden="true">
              <AppIcon :name="mealIcon(meal.mealType)" />
            </span>
            <div class="meal-copy">
              <h3>{{ mealTypeLabel(meal.mealType) }}</h3>
              <p class="sub">{{ mealSubline(meal) }}</p>
            </div>
          </div>
          <RouterLink class="rowlink" :to="mealTarget(meal)">
            {{ mealAction(meal) }}
            <AppIcon name="caret-right" />
          </RouterLink>
        </div>
      </div>

      <!-- ================= dish library ================= -->
      <div class="section-head">
        <h2>{{ copy.libraryTitle }}</h2>
        <RouterLink class="text-link" to="/menu/library">
          {{ copy.browse }}
          <AppIcon name="caret-right" />
        </RouterLink>
      </div>

      <div class="searchbox">
        <AppIcon name="magnifying-glass" />
        <input
          v-model="dishQuery"
          type="search"
          :placeholder="copy.searchPlaceholder"
          :aria-label="copy.libraryTitle"
          @input="searchDishes"
        />
      </div>

      <p v-if="dishesLoading" class="state-note" role="status" aria-live="polite">{{ copy.loading }}</p>
      <p v-else-if="dishes.length === 0" class="state-note">{{ copy.dishesEmpty }}</p>

      <div v-else class="card list">
        <RouterLink
          v-for="dish in dishes"
          :key="dish.id"
          class="lineitem dishrow"
          :to="`/menu/library?open=${dish.id}`"
        >
          <div class="left">
            <img v-if="dish.imageUrl" class="dishimg" :src="dish.imageUrl" :alt="dish.name" />
            <span v-else class="dishimg placeholder" aria-hidden="true">
              <AppIcon name="fork-knife" />
            </span>
            <div class="meal-copy">
              <h3>{{ dish.name }}</h3>
              <p class="sub">{{ dishMinutes(dish) }}</p>
            </div>
          </div>
          <span class="rowlink">
            {{ copy.view }}
            <AppIcon name="caret-right" />
          </span>
        </RouterLink>
      </div>
    </div>
  </AppShell>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { format, t } from '../i18n/en.js'
import { enumLabels } from '../i18n/en.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'
import * as mealApi from '../api/meal.js'
import * as recipeApi from '../api/recipe.js'

const copy = {
  ...t.week,
  minutes: t.common.minutes,
}

const week = ref({ days: [] })
const selected = ref(0)
const loading = ref(true)
const error = ref('')

const dishes = ref([])
const dishQuery = ref('')
const dishesLoading = ref(false)
let searchTimer = null

/**
 * Monday-start week anchor. A ref, not a computed: the pager (prev/next week)
 * shifts it and each shift re-fetches from the server — the server owns all
 * schedule data (iron rule 4), so paging never filters locally.
 */
const weekStart = ref(mondayOf(new Date().toISOString().slice(0, 10)))

const currentWeekStart = mondayOf(new Date().toISOString().slice(0, 10))

const isCurrentWeek = computed(() => weekStart.value === currentWeekStart)

/** Monday of the ISO date string's week (display anchor only). */
function mondayOf(iso) {
  const d = new Date(`${iso}T00:00:00`)
  if (Number.isNaN(d.getTime())) return iso
  const dow = (d.getDay() + 6) % 7 // 0 = Monday
  d.setDate(d.getDate() - dow)
  return d.toISOString().slice(0, 10)
}

function shiftIsoDays(iso, days) {
  const d = new Date(`${iso}T00:00:00`)
  if (Number.isNaN(d.getTime())) return iso
  d.setDate(d.getDate() + days)
  return d.toISOString().slice(0, 10)
}

function shiftWeek(direction) {
  if (loading.value) return
  weekStart.value = shiftIsoDays(weekStart.value, direction * 7)
  loadWeek()
}

function goToCurrentWeek() {
  if (loading.value || isCurrentWeek.value) return
  weekStart.value = currentWeekStart
  loadWeek()
}

const rangeLabel = computed(() => {
  if (!week.value.days?.length) return ''
  return `${shortDate(week.value.days[0].date)} to ${shortDate(week.value.days[6].date)}`
})

const selectedDay = computed(() => week.value.days?.[selected.value] ?? { meals: [] })

/**
 * Carry the day the member is looking at into the planning screen. Without this
 * the planning form defaults to "today", so picking a future day in the week
 * strip and pressing "Plan a meal" silently plans for the wrong date.
 */
const planTarget = computed(() => {
  const date = selectedDay.value?.date
  return date ? { path: '/menu/plan', query: { date } } : '/menu/plan'
})

const scheduleTitle = computed(() => {
  const date = week.value.days?.[selected.value]?.date
  return date ? `${shortDate(date)} meal schedule` : copy.title
})

const dateParser = typeof Intl !== 'undefined' ? null : null

function parseIso(iso) {
  const d = new Date(`${iso}T00:00:00`)
  return Number.isNaN(d.getTime()) ? null : d
}

const dowFormatter =
  typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function'
    ? new Intl.DateTimeFormat('en-US', { weekday: 'short' })
    : null

const monthDayFormatter =
  typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function'
    ? new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric' })
    : null

function weekdayShort(iso) {
  const d = parseIso(iso)
  return d && dowFormatter ? dowFormatter.format(d) : iso?.slice(5) ?? ''
}

function dayOfMonth(iso) {
  const d = parseIso(iso)
  return d ? String(d.getDate()) : ''
}

function shortDate(iso) {
  const d = parseIso(iso)
  return d && monthDayFormatter ? monthDayFormatter.format(d) : iso ?? ''
}

function mealTypeLabel(mealType) {
  return enumLabels.mealType[mealType] ?? mealType
}

function mealIcon(mealType) {
  if (mealType === 'BREAKFAST') return 'sunrise'
  if (mealType === 'LUNCH') return 'sun'
  return 'moon'
}

/**
 * Row subline: planned dish name, "Family vote" when the row's cycle is open
 * for voting, else the empty hint. No clock times (user ruling: no time field).
 */
function mealSubline(meal) {
  if (meal.voting) return copy.familyVote
  if (meal.menu?.meals?.length) {
    return meal.menu.meals.map((m) => m.recipeName ?? '').filter(Boolean).join(', ')
  }
  return copy.noMeal
}

function mealAction(meal) {
  if (meal.voting) return copy.vote
  if (meal.menu) return copy.dish
  return copy.plan
}

function mealTarget(meal) {
  if (meal.voting) return `/menu/vote/${meal.voting.decisionId}`
  if (meal.menu) return `/menu/detail/${meal.menu.id}`
  // Empty slot planned from a specific day: carry that day's date too.
  return planTarget.value
}

function dishMinutes(dish) {
  return dish.cookingMinutes ? format(copy.minutes, { count: dish.cookingMinutes }) : ''
}

/* ---------------- data ---------------- */

async function loadWeek() {
  loading.value = true
  error.value = ''
  try {
    const data = await mealApi.week({ startDate: weekStart.value })
    week.value = data
    // Preselect today when the loaded week contains it (first paint or snap
    // back); paged weeks keep the user's selected weekday position.
    const today = new Date().toISOString().slice(0, 10)
    const idx = (data.days ?? []).findIndex((d) => d.date === today)
    if (idx >= 0) {
      selected.value = idx
    } else if (selected.value > (data.days?.length ?? 1) - 1) {
      selected.value = 0
    }
  } catch (e) {
    error.value = e?.message || copy.loading
  } finally {
    loading.value = false
  }
}

async function loadDishes(query = '') {
  dishesLoading.value = true
  try {
    const data = await recipeApi.list(query ? { query } : {})
    dishes.value = (data.items ?? []).slice(0, 4)
  } catch {
    dishes.value = []
  } finally {
    dishesLoading.value = false
  }
}

function searchDishes() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadDishes(dishQuery.value.trim()), 250)
}

onMounted(() => {
  loadWeek()
  loadDishes()
})
</script>

<style>
.week-view {
  max-width: 720px;
}

.week-view .heading h1 {
  font-family: var(--font-display);
  font-size: 40px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
}

.week-view .heading .subtitle {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

/* Title row - "This week" plus the snap-back link while paging. */
.week-view .title-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-10);
  flex-wrap: wrap;
}

/* Week pager - prev/next arrows around the visible range. */
.week-view .weekpager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  margin-bottom: var(--space-13);
}

.week-view .pager-btn {
  display: grid;
  place-items: center;
  flex: none;
  width: var(--tap-min);
  height: var(--tap-min);
  border: 1px solid var(--line);
  border-radius: var(--radius-full);
  background: var(--white);
  color: var(--ink);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.week-view .pager-btn:hover:not(:disabled) {
  background: var(--mint);
}

.week-view .pager-btn svg {
  width: 17px;
  height: 17px;
}

.week-view .pager-label {
  color: var(--muted);
  font-size: 12px;
  font-weight: 750;
  text-align: center;
}

/* Day chips - 7 equal buttons; the selected one fills dark green. */
.week-view .daystrip {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: var(--space-8);
  margin: var(--space-18) 0;
}

.week-view .daychip {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-5);
  min-height: 62px;
  padding: var(--space-10) var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  color: var(--ink);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.week-view .daychip .dow {
  font-size: 12px;
  font-weight: 700;
}

.week-view .daychip .dom {
  font-size: 16px;
  font-weight: 800;
}

.week-view .daychip.on {
  background: var(--green);
  border-color: var(--green);
  color: var(--white);
}

.week-view .section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  margin: var(--space-24) 0 var(--space-10);
}

.week-view .section-head h2 {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: var(--font-weight-display);
  letter-spacing: -0.6px;
}

.week-view .card.list {
  padding: var(--space-2) var(--space-13);
}

.week-view .lineitem {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  min-height: 57px;
  padding: var(--space-8) 0;
  border-bottom: 1px solid var(--line);
  color: inherit;
  text-decoration: none;
}

.week-view .lineitem:last-child {
  border-bottom: 0;
}

.week-view .left {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.week-view .meal-copy {
  min-width: 0;
}

.week-view .lineitem h3 {
  font-size: 14px;
  font-weight: 800;
}

.week-view .lineitem .sub {
  margin-top: var(--space-3);
  color: var(--muted);
  font-size: 11px;
  font-weight: 650;
  overflow-wrap: anywhere;
}

.week-view .iconbox {
  display: grid;
  place-items: center;
  flex: none;
  width: 39px;
  height: 39px;
  border-radius: var(--radius-iconbox);
  background: var(--mint);
  color: var(--green);
  font-size: 19px;
}

.week-view .rowlink {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  flex: none;
  color: var(--ink);
  font-size: 12px;
  font-weight: 800;
  text-decoration: none;
}

.week-view .rowlink .ph,
.week-view .rowlink svg {
  width: 14px;
  height: 14px;
  color: var(--muted);
}

.week-view .searchbox {
  display: flex;
  align-items: center;
  gap: var(--space-9);
  height: 46px;
  padding: 0 var(--space-13);
  margin-bottom: var(--space-10);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--muted);
}

.week-view .searchbox input {
  flex: 1 1 auto;
  min-width: 0;
  border: 0;
  background: none;
  font: inherit;
  font-weight: 650;
  color: var(--ink);
}

.week-view .searchbox input:focus {
  outline: none;
}

.week-view .dishimg {
  flex: none;
  width: 52px;
  height: 52px;
  border-radius: var(--radius-card);
  object-fit: cover;
}

.week-view .dishimg.placeholder {
  display: grid;
  place-items: center;
  background: var(--mint);
  color: var(--green);
  font-size: 20px;
}

.week-view .state-note {
  padding: var(--space-13) 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.week-view .state-note.error {
  color: var(--rust);
}

/* ------------------------------------------------------------------ *
 * Responsive - the two contract breakpoints (690px main, 375px fine-tune).
 * Every other screen in the app carries the same trio; this view originally
 * had a one-off 480px block, which is not a sanctioned breakpoint.
 * ------------------------------------------------------------------ */

@media (max-width: 690px) {
  .week-view {
    max-width: none;
  }

  .week-view .heading h1 {
    font-size: 36px;
  }

  .week-view .daystrip {
    gap: var(--space-5);
  }
}

@media (max-width: 375px) {
  .week-view .heading h1 {
    font-size: 32px;
  }

  .week-view .section-head h2 {
    font-size: 22px;
  }

  .week-view .daychip {
    padding: var(--space-8) var(--space-2);
  }

  .week-view .daychip .dow {
    font-size: 10px;
  }

  .week-view .daychip .dom {
    font-size: 14px;
  }

  .week-view .card.list {
    padding: var(--space-2) var(--space-11);
  }
}

@media (prefers-reduced-motion: reduce) {
  .week-view *,
  .week-view *::before,
  .week-view *::after {
    transition: none !important;
    animation: none !important;
  }
}
</style>
