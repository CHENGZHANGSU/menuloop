<!--
  UI10 - After-dinner feedback (route `/menu/feedback/:mealId`, requirements G01/G02/G08).

  VISUAL SOURCES
    Screen 52  After-dinner feedback ..... heading, "COOKED TONIGHT" hero, three rating
                                           cards (Make it again / It was okay /
                                           Skip it next time) and the Note field
    Screen 53  Record what didn't work ... reason pills (tired / salty / spicy / other)
    Screen 126 Feedback is for diners .... "can't rate" state, no submit button
    Screen 127 Choose feedback reasons ... the same pill set, with a note field
    Screen 128 Remove this pause ......... covered by UI12's remove dialog

  HARD RULES BAKED INTO THIS FILE
    1. ONLY A COMPLETED MEAL MAY BE RATED. A CANCELLED meal (or a 40930 from
       POST /feedback) renders an explicit "can't be rated" state with NO submit
       button. The detail line is the BACKEND message (contract 03: 409xx shows
       the server's English text), never a locally invented sentence.
    2. EXISTING FEEDBACK IS EDITED, NEVER DUPLICATED. The member history from
       GET /feedback/member/{me} is searched by (mealId, recipeId); a hit pre-fills
       the draft and submission goes through PUT /feedback/{feedbackId}.
    3. `note` is passed verbatim on both POST and PUT (v1.11.0 G-c). Nothing here
       derives a reason or a summary from it.
    4. All enums come from `constants/enums.js`. All labels live in i18n/en.js.
       Colours are CSS tokens only; the 690px / 375px breakpoints and the 44px
       touch floor are preserved. No component library is used.
    5. `familyId`/`memberId` are never sent — the server reads them from the token.

  DATA SOURCES (contract 02 §F + §G)
    1. stores/meal.currentMenu -> the meal with `id === route.params.mealId`
       supplies `recipeId` / `recipeName` / `status`. `/menus/current` is loaded
       when the store is empty (a deep link must still find the meal).
    2. stores/feedback.myHistory -> GET /feedback/member/{my id} supplies any
       existing rating for this meal. Loaded with the authenticated user's id.
    3. stores/feedback.submit / update -> POST /feedback or PUT /feedback/{id}.
-->

<template>
  <AppShell>
    <div class="feedback-view">
      <div class="heading">
        <div class="eyebrow">
          <AppIcon name="check-circle" />
          {{ copy.eyebrow }}
        </div>
        <h1>{{ copy.howWasDinner }}</h1>
        <p class="subtitle">{{ copy.dinnerHint }}</p>
      </div>

      <!-- Loading (contract 05 section5). -->
      <template v-if="phase === 'loading'">
        <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
          <span class="spinner large" aria-hidden="true"></span>
          <span class="small">{{ copy.loadingTitle }}</span>
        </div>
        <div class="skeleton-stack" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-card">
            <div class="skeleton-bar" :style="{ width: `${44 + n * 6}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- CANCELLED / 40930: explicit "cannot rate" state, no submit button. -->
      <div v-else-if="phase === 'cannot-rate'" class="cannot-state">
        <div class="empty-art">
          <AppIcon name="warning-circle" />
        </div>
        <div class="card state-card">
          <h3>{{ copy.cannotRateTitle }}</h3>
          <p class="sub">{{ cannotRateMessage }}</p>
        </div>
        <RouterLink class="action outline full" to="/">
          {{ copy.backToMeals }}
        </RouterLink>
      </div>

      <!-- Error / not found (server message + Retry). -->
      <div v-else-if="phase === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon name="wifi-slash" />
        </div>
        <div class="card state-card">
          <h3>{{ copy.failedTitle }}</h3>
          <p class="sub">{{ errorMessage }}</p>
        </div>
        <button type="button" class="action full" :disabled="loading" @click="load">
          <AppIcon name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
      </div>

      <!-- Ready: Screen 52. -->
      <template v-else>
        <!-- Hero: dish name + COOKED TONIGHT (server-owned fields only). -->
        <div class="card tint hero-card">
          <div class="row">
            <div class="left">
              <span class="iconbox">
                <AppIcon name="fork-knife" />
              </span>
              <div class="dish-text">
                <div class="small kicker">{{ copy.cookedTonight }}</div>
                <h2>{{ dishName }}</h2>
              </div>
            </div>
            <span v-if="existing" class="badge soft">{{ copy.editBadge }}</span>
          </div>
        </div>

        <div class="section-head">
          <h2>{{ copy.eatItAgain }}</h2>
        </div>

        <!-- Screen 52: three mutually exclusive rating cards. -->
        <div class="stack" role="group" :aria-label="copy.eatItAgain">
          <button
            v-for="option in ratingOptions"
            :key="option.value"
            type="button"
            class="card rate-card row"
            :class="{ selected: rating === option.value }"
            :disabled="saving"
            :aria-pressed="rating === option.value"
            @click="setRating(option.value)"
          >
            <span class="left">
              <span class="iconbox" :class="option.tone">
                <AppIcon :name="option.icon" />
              </span>
              <span class="option-label">{{ option.label }}</span>
            </span>
            <span class="check" :class="{ on: rating === option.value }">
              <AppIcon v-if="rating === option.value" name="check" />
            </span>
          </button>
        </div>

        <!-- Screen 53 / 127: optional reason pills. -->
        <div class="section-head">
          <h2>{{ copy.whatDidntWork }}</h2>
        </div>
        <div class="pillset" role="group" :aria-label="copy.whatDidntWork">
          <button
            v-for="option in reasonOptions"
            :key="option.value"
            type="button"
            class="pill"
            :class="{ on: reason === option.value }"
            :disabled="saving"
            :aria-pressed="reason === option.value"
            @click="setReason(option.value)"
          >
            {{ option.label }}
          </button>
        </div>

        <!-- Screen 52: Note (optional) — sent verbatim as `note`. -->
        <div class="field">
          <label class="fieldlabel" for="feedback-note">{{ copy.noteOptional }}</label>
          <input
            id="feedback-note"
            v-model="note"
            class="input"
            type="text"
            :placeholder="copy.notePlaceholder"
            :disabled="saving"
            maxlength="500"
          />
        </div>

        <div class="info">
          <AppIcon name="warning-circle" />
          <span>{{ copy.reasonInfo }}</span>
        </div>

        <!-- Footer: POST on a new rating, PUT when editing an existing one. -->
        <div class="footer-bar">
          <button
            type="button"
            class="action full"
            :disabled="!rating || saving"
            @click="save"
          >
            <span v-if="saving" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="check" />
            {{ saving ? copy.savingFeedback : (existing ? copy.updateFeedback : copy.saveFeedback) }}
          </button>
          <p v-if="!rating" class="small">{{ copy.chooseOne }}</p>
        </div>
      </template>

      <div v-if="toast" class="toast" :class="{ error: toastIsError }" role="status" aria-live="polite">
        {{ toast }}
      </div>
    </div>
  </AppShell>
</template>

<script setup>
/**
 * UI10 logic. The meal store owns the menu read; the feedback store owns both
 * writes and the member history. This view only holds the draft and maps the
 * enum values to i18n labels — it never computes a score or a memory.
 */

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { t, enumLabels } from '../i18n/en.js'
import { FeedbackReason, MealStatus, Rating } from '../constants/enums.js'
import { ErrorCode } from '../constants/errorCodes.js'
import { useAuthStore } from '../stores/auth.js'
import { useMealStore } from '../stores/meal.js'
import { useFeedbackStore } from '../stores/feedback.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

const copy = {
  ...t.feedback,
  retry: t.common.retry,
  editBadge: t.common.edit,
}

const route = useRoute()
const auth = useAuthStore()
const meal = useMealStore()
const feedback = useFeedbackStore()

const mealId = computed(() => String(route.params.mealId ?? ''))
const loading = ref(false)
const loadError = ref(null)
/** Set when POST/PUT answers 40930 — the server is authoritative. */
const blockedByServer = ref(false)

/** @type {import('vue').ComputedRef<object|null>} the meal this URL names */
const targetMeal = computed(
  () => (meal.currentMenu?.meals ?? []).find((m) => m.id === mealId.value) ?? null,
)

/** Find this member's prior rating for this meal. `feedbackId` makes PUT possible. */
const existing = computed(
  () =>
    (feedback.myHistory ?? []).find(
      (f) => f.mealId === mealId.value && f.recipeId === targetMeal.value?.recipeId,
    ) ?? null,
)

const dishName = computed(
  () => targetMeal.value?.recipeName || copy.unknownDish,
)

const ratingOptions = [
  { value: Rating.LOVE, label: copy.makeItAgain, icon: 'check-circle', tone: '' },
  { value: Rating.OKAY, label: copy.itWasOkay, icon: 'check', tone: 'soft' },
  { value: Rating.NEVER, label: copy.skipItNextTime, icon: 'warning-circle', tone: 'warm' },
]

const reasonOptions = [
  { value: FeedbackReason.TIRED_OF_IT, label: copy.reasonTired },
  { value: FeedbackReason.TOO_SALTY, label: copy.reasonTooSalt },
  { value: FeedbackReason.TOO_SPICY, label: copy.reasonTooSpicy },
  { value: FeedbackReason.HARD_TO_COOK, label: copy.reasonHardToCook },
  { value: FeedbackReason.PORTION, label: copy.reasonPortion },
  { value: FeedbackReason.OTHER, label: copy.reasonOther },
]

/** @type {import('vue').Ref<string>} one of Rating.* or '' */
const rating = ref('')
/** @type {import('vue').Ref<string|null>} one of FeedbackReason.* or null */
const reason = ref(null)
/** @type {import('vue').Ref<string>} the optional note, passed through verbatim */
const note = ref('')
/** True once the user touches a control, so a late history read cannot overwrite. */
let touched = false

function seedFrom(existingFeedback) {
  if (touched || !existingFeedback) return
  rating.value = existingFeedback.rating ?? ''
  reason.value = existingFeedback.reason ?? null
  note.value = existingFeedback.note ?? ''
}

function setRating(value) {
  if (saving.value) return
  touched = true
  rating.value = value
}

function setReason(value) {
  if (saving.value) return
  touched = true
  reason.value = reason.value === value ? null : value
}

// Seed the draft from history as soon as it is available, including on a hard
// refresh / SSR render where `onMounted` has not run yet.
watch(existing, (row) => seedFrom(row), { immediate: true })

/* ------------------------------------------------------------------ *
 * Load
 * ------------------------------------------------------------------ */

async function load() {
  const id = mealId.value
  loading.value = true
  loadError.value = null
  blockedByServer.value = false
  try {
    if (!targetMeal.value) {
      // A deep link starts with an empty store: `/menus/current` is the only
      // read that can find a meal by id without a menuId in the URL.
      await meal.loadCurrent()
    }
    const memberId = auth.user?.id
    if (memberId) await feedback.loadMine(memberId)
    seedFrom(existing.value)
    if (!targetMeal.value) {
      loadError.value = { message: copy.notFoundMessage ?? copy.genericError }
    }
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }
}

/**
 * Both local (onMounted) and store-seeded errors are consulted, so a reload
 * whose read already failed shows the same state as a failure on this render.
 */
const failure = computed(() => loadError.value ?? feedback.error ?? null)

const notRatableByState = computed(
  () =>
    Boolean(targetMeal.value) &&
    [MealStatus.CANCELLED, MealStatus.PENDING].includes(targetMeal.value.status),
)

/** A 40930 — from a load or a submit — means the meal cannot be rated. */
const blockedByError = computed(
  () => failure.value?.code === ErrorCode.FEEDBACK_NOT_ALLOWED,
)

const phase = computed(() => {
  // No meal and no error means the read has not answered yet.
  if (loading.value || meal.loading || (!targetMeal.value && !failure.value)) return 'loading'
  if (blockedByServer.value || blockedByError.value || notRatableByState.value) return 'cannot-rate'
  if (failure.value) return 'error'
  return 'ready'
})

const errorMessage = computed(() => failure.value?.message || copy.genericError)

/**
 * The "cannot rate" detail is the BACKEND message when one exists (40930),
 * otherwise the contract's own sentence. It is never a locally invented reason.
 */
const cannotRateMessage = computed(
  () => failure.value?.message || t.feedback.onlyCompletedDetail,
)

/* ------------------------------------------------------------------ *
 * Submit — POST for new, PUT for an existing rating (G-c / G-a)
 * ------------------------------------------------------------------ */

const saving = computed(() => feedback.submitting)

async function save() {
  if (!rating.value || saving.value || !targetMeal.value) return
  const body = {
    rating: rating.value,
    reason: reason.value,
    note: note.value || null,
  }
  try {
    if (existing.value) {
      // PUT takes only the three optional fields; feedbackId identifies the row.
      await feedback.update(existing.value.feedbackId, body)
      showToast(copy.editedToast)
    } else {
      // POST carries the meal/recipe identity plus the draft verbatim.
      await feedback.submit({
        mealId: mealId.value,
        recipeId: targetMeal.value.recipeId,
        ...body,
      })
      showToast(copy.submitted)
    }
    await feedback.loadMine(auth.user?.id)
    touched = false
    seedFrom(existing.value)
  } catch (e) {
    if (e?.code === ErrorCode.FEEDBACK_NOT_ALLOWED) {
      // Server says the meal is not completed — drop into the read-only state
      // rather than letting the member keep editing something that cannot save.
      blockedByServer.value = true
      showToast(e.message, true)
    } else {
      showToast(e?.message || copy.genericError, true)
    }
  }
}

/* ------------------------------------------------------------------ *
 * Toast
 * ------------------------------------------------------------------ */

const toast = ref('')
const toastIsError = ref(false)
let toastTimer = null

function showToast(message, isError = false) {
  if (!message) return
  toast.value = String(message)
  toastIsError.value = isError
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = null
  }, 3200)
}

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})

onMounted(load)
</script>

<style scoped>
/**
 * UI10 styles. Kept in the SFC because view authors may not touch
 * frontend/src/styles/**. Every colour is a tokens.css variable; the 690px /
 * 375px breakpoints and the 44px touch floor are preserved.
 */
.feedback-view {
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
.fieldlabel {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.subtitle {
  margin-top: var(--space-5);
}

.card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.card.tint,
.hero-card {
  border-color: var(--line-tint);
  background: var(--mint);
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-11);
}

.left {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.hero-card h2 {
  margin-top: var(--space-4);
  font-size: 18px;
  font-weight: 800;
}

.kicker {
  color: var(--gold);
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 0.08em;
}

.dish-text {
  min-width: 0;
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

.iconbox.soft {
  background: var(--tan);
  color: var(--gold);
}

.iconbox.warm {
  background: var(--peach);
  color: var(--rust);
}

.badge {
  display: inline-flex;
  align-items: center;
  align-self: flex-start;
  padding: var(--space-5) var(--space-8);
  border-radius: var(--radius-badge);
  background: var(--mint);
  color: var(--green);
  font-size: 10px;
  font-weight: 800;
}

.badge.soft {
  background: var(--tan);
  color: var(--gold);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
  margin: var(--space-18) 0 var(--space-9);
}

.section-head h2 {
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: var(--font-weight-display);
}

.stack {
  display: grid;
  gap: var(--space-9);
}

.rate-card {
  width: 100%;
  min-height: var(--tap-min);
  padding: var(--space-10) var(--space-12);
  text-align: left;
  cursor: pointer;
  font-family: inherit;
}

.rate-card.selected {
  border-color: var(--line-selected);
  background: var(--lime);
}

.rate-card:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.option-label {
  font-size: 14px;
  font-weight: 800;
  color: var(--ink);
}

.check {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  flex: 0 0 24px;
  border: 1px solid var(--line-check);
  border-radius: var(--radius-full);
  color: var(--green);
  font-size: 15px;
}

.check.on {
  border-color: var(--green);
  background: var(--white);
}

.pillset {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-7);
}

.pill {
  min-height: var(--tap-min);
  padding: 0 var(--space-15);
  border: 1px solid var(--line-outline);
  border-radius: var(--radius-pill);
  background: var(--white);
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  cursor: pointer;
}

.pill.on {
  border-color: var(--green);
  background: var(--green);
  color: var(--white);
}

.pill:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.field {
  display: grid;
  gap: var(--space-5);
  margin-top: var(--space-13);
}

.fieldlabel {
  color: var(--ink);
  font-weight: 800;
}

.input {
  width: 100%;
  min-height: 46px;
  padding: var(--space-11) var(--space-13);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-family: inherit;
  font-size: 13px;
  font-weight: 650;
}

.input::placeholder {
  color: var(--text-placeholder);
}

.info {
  display: flex;
  align-items: flex-start;
  gap: var(--space-11);
  margin-top: var(--space-13);
  padding: var(--space-13);
  border: 1px solid var(--line);
  border-radius: var(--radius-note);
  background: var(--surface-neutral);
  color: var(--ink);
  font-size: 12px;
  font-weight: 650;
  line-height: 1.45;
}

.footer-bar {
  position: sticky;
  bottom: 0;
  z-index: var(--z-footer);
  display: grid;
  gap: var(--space-5);
  margin-top: var(--space-18);
  padding: var(--space-13) 0 var(--space-6);
  border-top: 1px solid var(--line);
  background: var(--paper);
}

.footer-bar .small {
  text-align: center;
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

.action.outline {
  border-color: var(--line-outline);
  background: var(--white);
  color: var(--ink);
}

.action.full {
  width: 100%;
}

.action:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.cannot-state,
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
  font-size: 16px;
  font-weight: 800;
}

.state-card .sub {
  margin-top: var(--space-5);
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
  border-top-color: var(--green);
  border-radius: var(--radius-full);
  animation: feedback-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
}

@keyframes feedback-spin {
  to {
    transform: rotate(360deg);
  }
}

.toast {
  position: fixed;
  right: var(--space-20);
  bottom: var(--space-20);
  z-index: var(--z-toast);
  max-width: 320px;
  padding: var(--space-13) var(--space-18);
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-size: 12px;
  font-weight: 800;
  box-shadow: var(--shadow-toast);
}

.toast.error {
  background: var(--rust);
}

@media (max-width: 690px) {
  /* The shell renders a fixed bottom tab bar at this width (64px + iOS safe
     area, z-index 10). A 20px bottom offset puts the toast on top of it, so
     lift the toast clear of the bar - same geometry as .ml-toast in home.css. */
  .toast {
    right: 13px;
    bottom: calc(var(--mobile-nav-height) + env(safe-area-inset-bottom, 0px) + 13px);
    max-width: calc(100vw - 26px);
  }

  /* The fixed bottom tab bar (z-index 10) covers the bottom 64px + safe area.
     A sticky footer pinned to bottom:0 sits underneath it, so its action button
     centre is untappable. Lift the bar to rest just above the tabs. */
  .footer-bar {
    bottom: calc(var(--mobile-nav-height) + env(safe-area-inset-bottom, 0px));
  }

  .heading h1 {
    font-size: 36px;
  }

  .action {
    min-width: var(--tap-min);
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .rate-card {
    padding: var(--space-9);
  }

  .option-label {
    font-size: 12px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
