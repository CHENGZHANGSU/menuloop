<!--
  UI13 - Data overview (route `/family/stats`, requirements H01-H03, contract 02 §H v1.12.0).

  VISUAL SOURCES
    Screen 62  Weekly meal summary ..... section headings, summary cards
    Screen 134 Food waste breakdown .... category bars, consumed / expiring counts

  HARD RULES BAKED INTO THIS FILE
    1. ALL VALUES ARE SERVER-OWNED (iron rule 4). `utilizationRate`, per-category
       `rate`, `loveCount`, `neverCount`, `averageParticipationRate` and
       `highConsensusRate` are printed as received. This view never recomputes a
       rate from counts; it only formats a 0-1 number as a percentage for display.
    2. `periodDays` is a query parameter sent to the H01 endpoint (default 30).
       Switching 7/30/90 reloads the H01 slice; the server decides the window
       and the numbers that come back. The "last N days" label is display only.
    3. Every user-visible string comes from `t.family.stats` in i18n/en.js. The
       shell's page label keeps using the existing `t.family.statsTitle`.
    4. No chart / UI dependency: bars are CSS `div`s, rings are hand-drawn SVG.
       package.json is unchanged. Colours are tokens.css variables only; the
       690px / 375px breakpoints and the 44px touch floor are preserved.
    5. Loading / error / empty states are all reachable: a failed H01 slice
       still lets H02/H03 render (the store uses Promise.allSettled).

  DATA SOURCES (contract 02 §H)
    - GET /api/stats/ingredient-utilization?periodDays=N → H01
    - GET /api/stats/recipe-preference                   → H02
    - GET /api/stats/decision-completion                 → H03
-->

<template>
  <AppShell>
    <div class="stats-view">
      <div class="heading">
        <div class="eyebrow">
          <AppIcon name="users-three" />
          {{ copy.eyebrow }}
        </div>
        <h1>{{ copy.title }}</h1>
        <p class="subtitle">{{ copy.subtitle }}</p>
      </div>

      <!-- Loading: skeleton lead + three placeholder cards. -->
      <template v-if="phase === 'loading'">
        <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
          <span class="spinner large" aria-hidden="true"></span>
          <span class="small">{{ copy.loading }}</span>
        </div>
        <div class="skeleton-stack" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-card">
            <div class="skeleton-bar" :style="{ width: `${44 + n * 6}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- Error: nothing loaded at all. Show the server message + Retry. -->
      <div v-else-if="phase === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon name="wifi-slash" />
        </div>
        <div class="card state-card">
          <h3>{{ copy.failed }}</h3>
          <p class="sub">{{ errorMessage }}</p>
        </div>
        <button type="button" class="action full" @click="reload">
          <AppIcon name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
      </div>

      <template v-else>
        <!-- Partial failure: keep the slices that did load, but say so and offer
             Retry rather than silently presenting an incomplete overview. -->
        <div v-if="hasError" class="card error-banner" role="alert">
          <AppIcon name="warning-circle" />
          <span>{{ errorMessage }}</span>
          <button type="button" class="text-link" @click="reload">{{ copy.retry }}</button>
        </div>

        <!-- ================= H01 · Ingredient utilization (Screen 134) ================= -->
        <section class="section" aria-labelledby="stats-h01-title">
          <div class="section-head">
            <div class="section-title">
              <span class="iconbox">
                <AppIcon name="leaf" />
              </span>
              <h2 id="stats-h01-title">{{ copy.ingredientUtilization }}</h2>
            </div>
            <div class="segmented" role="group" :aria-label="copy.period">
              <button
                v-for="option in periodOptions"
                :key="option"
                type="button"
                class="segment"
                :class="{ active: selectedPeriod === option }"
                :aria-pressed="selectedPeriod === option"
                @click="setPeriod(option)"
              >
                {{ periodLabel(option) }}
              </button>
            </div>
          </div>

          <div v-if="!utilization" class="card empty-line">
            {{ copy.noData }}
            <button type="button" class="text-link" @click="reload">{{ copy.retry }}</button>
          </div>

          <template v-else>
            <div class="card hero-card">
              <div class="hero-main">
                <span class="kicker">{{ copy.utilization }}</span>
                <span class="hero-number">{{ percent(utilization.utilizationRate) }}</span>
                <span class="small">{{ periodLabel(utilization.periodDays) }}</span>
              </div>
              <div class="hero-side">
                <div class="stat-line">
                  <span class="small">{{ copy.expiringBatches }}</span>
                  <strong>{{ utilization.totalExpiringBatches }}</strong>
                </div>
                <div class="stat-line">
                  <span class="small">{{ copy.consumedBatches }}</span>
                  <strong>{{ utilization.consumedExpiringBatches }}</strong>
                </div>
                <div class="stat-line accent">
                  <span class="small">{{ copy.utilization }}</span>
                  <strong>{{ countOf(utilization.consumedExpiringBatches, utilization.totalExpiringBatches) }}</strong>
                </div>
              </div>
            </div>

            <div class="card">
              <div class="card-head">
                <h3>{{ copy.byCategory }}</h3>
                <span class="small">{{ categoryCountLabel }}</span>
              </div>
              <p v-if="!categoryRows.length" class="empty-line">{{ copy.noData }}</p>
              <div v-else class="bar-list">
                <div v-for="row in categoryRows" :key="row.category" class="bar-row">
                  <div class="bar-meta">
                    <span class="bar-name">{{ categoryName(row.category) }}</span>
                    <span class="bar-value">
                      {{ countOf(row.consumed, row.total) }} · {{ percent(row.rate) }}
                    </span>
                  </div>
                  <div
                    class="bar-track"
                    role="img"
                    :aria-label="`${categoryName(row.category)}: ${percent(row.rate)}`"
                  >
                    <div class="bar-fill" :style="{ width: barWidth(row.rate) }"></div>
                  </div>
                </div>
              </div>
            </div>
          </template>
        </section>

        <!-- ================= H02 · Recipe preference (Screen 62) ================= -->
        <section class="section" aria-labelledby="stats-h02-title">
          <div class="section-head">
            <div class="section-title">
              <span class="iconbox warm">
                <AppIcon name="fork-knife" />
              </span>
              <h2 id="stats-h02-title">{{ copy.recipePreference }}</h2>
            </div>
          </div>

          <div class="card">
            <div class="card-head">
              <h3>{{ copy.topLoved }}</h3>
              <span class="small">{{ lovedCountLabel }}</span>
            </div>
            <p v-if="!topLoved.length" class="empty-line">{{ copy.noLoved }}</p>
            <div v-else class="bar-list">
              <div v-for="item in topLoved" :key="item.recipeId" class="bar-row">
                <div class="bar-meta">
                  <span class="bar-name">{{ item.name }}</span>
                  <span class="bar-value">{{ loveLabel(item.loveCount) }}</span>
                </div>
                <div
                  class="bar-track"
                  role="img"
                  :aria-label="`${item.name}: ${loveLabel(item.loveCount)}`"
                >
                  <div class="bar-fill strong" :style="{ width: countBarWidth(item.loveCount, maxLoveCount) }"></div>
                </div>
              </div>
            </div>
          </div>

          <div class="card">
            <div class="card-head">
              <h3>{{ copy.disputed }}</h3>
              <span class="small">{{ disputedCountLabel }}</span>
            </div>
            <p v-if="!disputed.length" class="empty-line">{{ copy.noDisputed }}</p>
            <div v-else class="bar-list">
              <div v-for="item in disputed" :key="item.recipeId" class="bar-row disputed-row">
                <div class="bar-meta">
                  <span class="bar-name">{{ item.name }}</span>
                  <span class="bar-value">
                    {{ loveLabel(item.loveCount) }} · {{ neverLabel(item.neverCount) }}
                  </span>
                </div>
                <div class="split-track" role="img" :aria-label="splitAria(item)">
                  <div class="split-love" :style="{ width: splitLoveWidth(item) }"></div>
                  <div class="split-never" :style="{ width: splitNeverWidth(item) }"></div>
                </div>
              </div>
            </div>
          </div>
        </section>

        <!-- ================= H03 · Decision completion ================= -->
        <section class="section" aria-labelledby="stats-h03-title">
          <div class="section-head">
            <div class="section-title">
              <span class="iconbox soft">
                <AppIcon name="check-circle" />
              </span>
              <h2 id="stats-h03-title">{{ copy.decisionCompletion }}</h2>
            </div>
          </div>

          <template v-if="!completion">
            <div class="card empty-line">{{ copy.noData }}</div>
          </template>
          <template v-else>
            <div class="number-grid">
              <div class="card number-card">
                <strong>{{ completion.totalCycles }}</strong>
                <span class="small">{{ copy.totalCycles }}</span>
              </div>
              <div class="card number-card">
                <strong>{{ completion.confirmedCycles }}</strong>
                <span class="small">{{ copy.confirmedCycles }}</span>
              </div>
              <div class="card number-card">
                <strong>{{ completion.restartedCycles }}</strong>
                <span class="small">{{ copy.restartedCycles }}</span>
              </div>
            </div>

            <div class="card rings-card">
              <div class="ring-item">
                <ProgressRing :value="completion.averageParticipationRate" :label="copy.averageParticipation" />
              </div>
              <div class="ring-item">
                <ProgressRing :value="completion.highConsensusRate" :label="copy.highConsensus" />
              </div>
            </div>
          </template>
        </section>
      </template>
    </div>
  </AppShell>
</template>

<script setup>
/**
 * UI13 logic. The stats store owns all three reads; this view owns only the
 * selected H01 period, display formatting, and the H03 ring markup. Every rate
 * is rendered from the server value — `percent()` is a pure 0-1 → % formatter,
 * never a recomputation from counts.
 */

import { computed, defineComponent, h, onMounted, ref } from 'vue'
import { t } from '../i18n/en.js'
import * as statsApi from '../api/stats.js'
import { useStatsStore } from '../stores/stats.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

const copy = { ...t.family.stats, eyebrow: t.family.eyebrow }

const stats = useStatsStore()
const periodOptions = [7, 30, 90]
const selectedPeriod = ref(30)
const loadError = ref(null)
const loading = ref(false)

/* ------------------------------------------------------------------ *
 * Slice shortcuts (the store may hold a slice from a previous period while
 * the new one is in flight — that is fine, the numbers are always server-owned).
 * ------------------------------------------------------------------ */
const utilization = computed(() => stats.ingredientUtilization)
const topLoved = computed(() => stats.recipePreference?.topLoved ?? [])
const disputed = computed(() => stats.recipePreference?.disputed ?? [])
const completion = computed(() => stats.decisionCompletion)
const categoryRows = computed(() => utilization.value?.byCategory ?? [])
const maxLoveCount = computed(() =>
  topLoved.value.reduce((max, item) => Math.max(max, Number(item.loveCount) || 0), 0),
)

/* ------------------------------------------------------------------ *
 * Display formatting; no business calculation (iron rule 4).
 * ------------------------------------------------------------------ */

/** Server rate is a 0-1 JSON number; show a whole percentage. */
function percent(rate) {
  const value = Number(rate)
  if (!Number.isFinite(value)) return '0%'
  return `${Math.round(value * 100)}%`
}

/** Clamp a 0-1 rate to a CSS width string. Used only for bar geometry. */
function barWidth(rate) {
  const value = Number(rate)
  if (!Number.isFinite(value)) return '0%'
  return `${Math.max(0, Math.min(100, value * 100))}%`
}

/** A count bar is scaled against the largest server count in the same list. */
function countBarWidth(count, max) {
  const value = Number(count)
  if (!Number.isFinite(value) || !max) return '0%'
  return `${Math.max(0, Math.min(100, (value / max) * 100))}%`
}

function countOf(consumed, total) {
  return copy.of
    .replace('{consumed}', String(consumed ?? 0))
    .replace('{total}', String(total ?? 0))
}

function loveLabel(count) {
  return copy.loveCount.replace('{count}', String(count ?? 0))
}

function neverLabel(count) {
  return copy.neverCount.replace('{count}', String(count ?? 0))
}

function periodLabel(days) {
  return copy.days.replace('{count}', String(days))
}

/** The category value is server-owned; show it verbatim (no local relabelling). */
function categoryName(category) {
  return category || copy.noCategory
}

/** The disputed bar splits LOVE vs NEVER; both counts are server-owned. */
function splitParts(item) {
  const love = Math.max(0, Number(item.loveCount) || 0)
  const never = Math.max(0, Number(item.neverCount) || 0)
  return { love, never, total: love + never }
}
function splitLoveWidth(item) {
  const { love, total } = splitParts(item)
  return `${total ? (love / total) * 100 : 0}%`
}
function splitNeverWidth(item) {
  const { never, total } = splitParts(item)
  return `${total ? (never / total) * 100 : 0}%`
}
function splitAria(item) {
  return `${item.name}: ${loveLabel(item.loveCount)}, ${neverLabel(item.neverCount)}`
}

const categoryCountLabel = computed(() =>
  copy.countCategories.replace('{count}', String(categoryRows.value.length)),
)
const lovedCountLabel = computed(() =>
  copy.countDishes.replace('{count}', String(topLoved.value.length)),
)
const disputedCountLabel = computed(() =>
  copy.countDishes.replace('{count}', String(disputed.value.length)),
)

/* ------------------------------------------------------------------ *
 * Load / states
 * ------------------------------------------------------------------ */

async function load() {
  loading.value = true
  loadError.value = null
  try {
    await stats.loadAll(selectedPeriod.value)
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }
}

async function reload() {
  await load()
}

async function setPeriod(days) {
  if (days === selectedPeriod.value || loading.value) return
  selectedPeriod.value = days
  // Only H01 depends on the period. The other two slices are unchanged, so a
  // direct API read avoids re-fetching H02/H03 on every period switch.
  loading.value = true
  loadError.value = null
  try {
    const slice = await statsApiIngredientUtilization(days)
    stats.ingredientUtilization = slice
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }
}

/** Read only the H01 slice on a period switch; H02/H03 are period-independent. */
function statsApiIngredientUtilization(days) {
  return statsApi.ingredientUtilization({ periodDays: days })
}

const hasError = computed(() => Boolean(loadError.value || stats.error))

const phase = computed(() => {
  if (loading.value || stats.loading) return 'loading'
  // A fatal error is only shown on its own when nothing at all rendered.
  // Otherwise the loaded slices stay visible and a banner reports the failure.
  const nothingLoaded =
    !utilization.value && !topLoved.value.length && !disputed.value.length && !completion.value
  if (hasError.value && nothingLoaded) return 'error'
  return 'ready'
})

const errorMessage = computed(() => {
  const error = loadError.value || stats.error
  // An Error object carries `.message`; a plain string is already the message.
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  if (error?.message) return String(error.message)
  return t.error.generic
})

/* ------------------------------------------------------------------ *
 * H03 progress ring — a hand-drawn SVG, no chart dependency.
 * ------------------------------------------------------------------ */

const ProgressRing = defineComponent({
  name: 'ProgressRing',
  props: {
    value: { type: [Number, String], default: 0 },
    label: { type: String, required: true },
  },
  setup(props) {
    const radius = 34
    const circumference = 2 * Math.PI * radius
    const ratio = computed(() => {
      const n = Number(props.value)
      return Number.isFinite(n) ? Math.max(0, Math.min(1, n)) : 0
    })
    const dashOffset = computed(() => circumference * (1 - ratio.value))
    const text = computed(() => `${Math.round(ratio.value * 100)}%`)
    return { radius, circumference, dashOffset, text }
  },
  render() {
    return h('div', { class: 'ring-body' }, [
      h(
        'svg',
        {
          class: 'ring-svg',
          viewBox: '0 0 80 80',
          role: 'img',
          'aria-label': `${this.label}: ${this.text}`,
        },
        [
          h('circle', {
            class: 'ring-track',
            cx: 40,
            cy: 40,
            r: this.radius,
            fill: 'none',
            'stroke-width': 8,
          }),
          h('circle', {
            class: 'ring-fill',
            cx: 40,
            cy: 40,
            r: this.radius,
            fill: 'none',
            'stroke-width': 8,
            'stroke-linecap': 'round',
            'stroke-dasharray': String(this.circumference),
            'stroke-dashoffset': String(this.dashOffset),
            transform: 'rotate(-90 40 40)',
          }),
        ],
      ),
      h('span', { class: 'ring-text' }, this.text),
      h('span', { class: 'small ring-label' }, this.label),
    ])
  },
})

onMounted(load)
</script>

<style scoped>
/**
 * UI13 styles. Kept in the SFC because view authors may not touch
 * frontend/src/styles/**. Every colour is a tokens.css variable; the 690px /
 * 375px breakpoints and the 44px touch floor are preserved.
 */
.stats-view {
  width: 100%;
  padding-bottom: calc(96px + env(safe-area-inset-bottom, 0px));
}

.heading {
  margin: var(--space-18) 0 var(--space-13);
}

.heading h1 {
  font-family: var(--font-display);
  font-size: 43px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
}

.eyebrow {
  display: inline-flex;
  align-items: center;
  gap: var(--space-5);
  color: var(--gold);
  font-size: 11px;
  font-weight: 800;
  text-transform: uppercase;
}

.subtitle,
.small,
.kicker {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.subtitle {
  margin-top: var(--space-5);
}

.section {
  margin-top: var(--space-18);
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-11);
  margin: var(--space-18) 0 var(--space-9);
}

.section-title {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.section-title h2 {
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: var(--font-weight-display);
}

.iconbox {
  display: grid;
  place-items: center;
  width: 39px;
  height: 39px;
  flex: 0 0 39px;
  border-radius: var(--radius-iconbox);
  background: var(--mint);
  color: var(--green);
  font-size: 19px;
}

.iconbox.warm {
  background: var(--peach);
  color: var(--rust);
}

.iconbox.soft {
  background: var(--tan);
  color: var(--gold);
}

.segmented {
  display: flex;
  gap: var(--space-3);
  padding: var(--space-4);
  border-radius: var(--radius-pill);
  background: var(--surface-segments);
}

.segment {
  min-width: var(--tap-min);
  min-height: 38px;
  padding: 0 var(--space-9);
  border: 0;
  border-radius: var(--radius-pill);
  background: transparent;
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  cursor: pointer;
}

.segment.active {
  background: var(--white);
  color: var(--green);
  box-shadow: var(--shadow-segment);
}

.card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.card + .card {
  margin-top: var(--space-9);
}

.card-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
  margin-bottom: var(--space-13);
}

.card-head h3 {
  font-size: 14px;
  font-weight: 800;
}

.empty-line {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.error-banner {
  display: flex;
  align-items: center;
  gap: var(--space-9);
  margin-bottom: var(--space-9);
  border-color: var(--line-warm);
  color: var(--rust);
  font-size: 12px;
  font-weight: 700;
}

.error-banner span {
  flex: 1;
}

.text-link {
  display: inline-flex;
  align-items: center;
  min-height: var(--tap-min);
  padding: 0 var(--space-5);
  border: 0;
  background: none;
  color: var(--green);
  font-size: 11px;
  font-weight: 800;
  cursor: pointer;
  text-decoration: underline;
}

/* H01 hero. */
.hero-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-18);
  margin-bottom: var(--space-9);
}

.hero-main {
  display: grid;
  gap: var(--space-4);
}

.kicker {
  text-transform: uppercase;
  letter-spacing: 0.08em;
}

.hero-number {
  font-family: var(--font-display);
  font-size: 56px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  color: var(--green);
}

.hero-side {
  display: grid;
  gap: var(--space-7);
  min-width: 140px;
  padding-left: var(--space-18);
  border-left: 1px solid var(--line);
}

.stat-line {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
}

.stat-line strong {
  font-size: 15px;
  color: var(--ink);
}

.stat-line.accent strong {
  color: var(--green);
}

/* Bars. */
.bar-list {
  display: grid;
  gap: var(--space-13);
}

.bar-row {
  display: grid;
  gap: var(--space-5);
}

.bar-meta {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
}

.bar-name {
  font-size: 13px;
  font-weight: 800;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bar-value {
  font-size: 11px;
  font-weight: 700;
  color: var(--muted);
  white-space: nowrap;
}

.bar-track,
.split-track {
  height: 10px;
  border-radius: var(--radius-progress);
  background: var(--track-progress);
  overflow: hidden;
}

.bar-fill,
.split-love,
.split-never {
  height: 100%;
  border-radius: var(--radius-progress);
  background: var(--fill-progress);
}

.bar-fill.strong {
  background: var(--green);
}

.split-track {
  display: flex;
}

.split-love {
  background: var(--green);
}

.split-never {
  background: var(--rust);
}

/* H03 number cards + rings. */
.number-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: var(--space-9);
  margin-bottom: var(--space-9);
}

.number-card {
  display: grid;
  gap: var(--space-4);
  text-align: center;
}

.number-card strong {
  font-family: var(--font-display);
  font-size: 34px;
  font-weight: var(--font-weight-display);
  color: var(--green);
}

.rings-card {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-13);
}

.ring-item {
  display: grid;
  place-items: center;
}

.ring-body {
  position: relative;
  display: grid;
  justify-items: center;
  gap: var(--space-4);
}

.ring-svg {
  width: 104px;
  height: 104px;
}

.ring-track {
  stroke: var(--track-progress);
}

.ring-fill {
  stroke: var(--fill-progress);
  transition: stroke-dashoffset var(--duration-base) var(--ease-standard);
}

.ring-text {
  position: absolute;
  top: 36px;
  font-family: var(--font-display);
  font-size: 22px;
  font-weight: var(--font-weight-display);
  color: var(--ink);
}

.ring-label {
  text-align: center;
}

/* States. */
.errorstate {
  display: grid;
  gap: var(--space-13);
  justify-items: center;
  padding: var(--space-30) 0;
}

.empty-art {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 84px;
  height: 84px;
  border: 1px dashed var(--ring-empty-art);
  border-radius: var(--radius-empty-art);
  color: var(--ring-empty-art-alt);
}

.state-card {
  width: 100%;
  text-align: center;
}

.state-card h3 {
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: var(--font-weight-display);
}

.state-card .sub {
  margin-top: var(--space-5);
}

.action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-7);
  min-height: 46px;
  padding: 0 var(--space-18);
  border: 1px solid var(--green);
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-size: 13px;
  font-weight: 800;
  cursor: pointer;
  text-decoration: none;
}

.action.full {
  width: 100%;
}

.skeleton-lead {
  display: flex;
  align-items: center;
  gap: var(--space-9);
  padding: var(--space-13) 0;
}

.skeleton-stack {
  display: grid;
  gap: var(--space-9);
}

.skeleton-card {
  padding: var(--space-18);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
}

.skeleton-bar {
  height: 12px;
  border-radius: var(--radius-badge);
  background: var(--surface-neutral);
}

.skeleton-bar.short {
  width: 40%;
  margin-top: var(--space-9);
}

.spinner {
  width: 16px;
  height: 16px;
  border: 2px solid var(--line-outline);
  border-top-color: currentColor;
  border-radius: var(--radius-full);
  animation: stats-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
  border-top-color: var(--green);
}

@keyframes stats-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 690px) {
  .heading h1 {
    font-size: 36px;
  }

  .section-head {
    flex-wrap: wrap;
  }

  .hero-card {
    flex-direction: column;
    align-items: stretch;
  }

  .hero-side {
    padding-left: 0;
    padding-top: var(--space-13);
    border-left: 0;
    border-top: 1px solid var(--line);
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .card {
    padding: var(--space-11);
  }

  .number-grid {
    gap: var(--space-5);
  }

  .number-card strong {
    font-size: 27px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
