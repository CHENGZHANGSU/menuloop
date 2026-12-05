<!--
  UI12 - Household taste memory (route `/family/taste`, requirements G03/G04/G08).

  VISUAL SOURCES
    Screen 54  Household taste memory ..... tabs, Household favorites ("2 members
                                           would make it again"), Taking a break
                                           ("Until Dec 15"), Dietary restrictions
    Screen 55  Household taste map ........ disputed dishes ("Mixed opinions")
    Screen 56  Personal feedback history .. dish / rating badge / note / at
    Screen 57  Edit preference drawer ..... edit / remove dialogs
    Screen 129 Long-term preference ....... routed to /family (ruling G-f)
    Screen 130 Member taste profile ....... memberName from the server aggregate
    Screen 131 Delete this rating? ........ DELETE /feedback/{feedbackId}

  HARD RULES BAKED INTO THIS FILE
    1. ALL NUMBERS AND VERDICTS ARE SERVER-OWNED (iron rule 4). `loveCount`,
       `disputed[].detail` and `takingABreak[].until` are printed as received.
       There is NO local 14-day computation: the "Until ..." line uses the
       backend's `until` field, formatted for display only. The active-window
       filter lives on the server (a break that expired is simply not returned).
    2. EVERY ROW IS KEYED BY `feedbackId` (contract v1.2 G1). Edit = PUT
       /feedback/{feedbackId}; remove = DELETE /feedback/{feedbackId}. There is
       no "missing id" workaround: a row without one is a backend defect.
    3. `note` is shown verbatim and passed through on edit (v1.11.0 G-c).
    4. Long-term dish-level preferences are NOT implemented here — ruling G-f
       routes them to the A06 ingredient-level settings on /family. The
       "Dietary restrictions" card links there; nothing is computed locally.
    5. All labels live in i18n/en.js, all enums in constants/enums.js. Colours
       are tokens only, 690px / 375px breakpoints and 44px touch floor preserved.
       No component library is used. No familyId/memberId is sent beyond the
       mandated path parameter (iron rule 3).

  DATA SOURCES (contract 02 §G)
    - GET /feedback/family/preferences → commonLikes / disputed / takingABreak
    - GET /feedback/member/{my id}    → personal history with feedbackId
    - PUT/DELETE /feedback/{feedbackId} → edit / remove a rating
-->

<template>
  <AppShell>
    <div class="taste-view">
      <div class="heading">
        <div class="eyebrow">
          <AppIcon name="users-three" />
          {{ copy.eyebrow }}
        </div>
        <h1>{{ copy.title }}</h1>
        <p class="subtitle">{{ copy.subtitle }}</p>
      </div>

      <!-- Screen 54: two tabs. -->
      <div class="segmented" role="tablist" :aria-label="copy.title">
        <button
          type="button"
          role="tab"
          class="segment"
          :class="{ active: activeTab === 'household' }"
          :aria-selected="activeTab === 'household'"
          @click="activeTab = 'household'"
        >
          {{ copy.tabHousehold }}
        </button>
        <button
          type="button"
          role="tab"
          class="segment"
          :class="{ active: activeTab === 'mine' }"
          :aria-selected="activeTab === 'mine'"
          @click="activeTab = 'mine'"
        >
          {{ copy.tabMyFeedback }}
        </button>
      </div>

      <!-- Loading. -->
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

      <!-- Error: server message + Retry. -->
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

      <!-- ================= HOUSEHOLD TAB (Screen 54 / 55) ================= -->
      <template v-else-if="activeTab === 'household'">
        <div class="section-head">
          <h2>{{ copy.householdFavorites }}</h2>
          <span class="small">{{ favoritesCountLabel }}</span>
        </div>

        <div v-if="!commonLikes.length" class="card empty-line">
          {{ copy.householdFavoritesEmpty }}
        </div>
        <div v-else class="stack">
          <div v-for="item in commonLikes" :key="item.recipeId" class="card favorite-card">
            <div class="row">
              <div class="left">
                <span class="iconbox">
                  <AppIcon name="check-circle" />
                </span>
                <div>
                  <h3>{{ nameOf(item.recipeId) }}</h3>
                  <!-- The count is the server's `loveCount`, never derived here. -->
                  <p class="sub">{{ loveCountLabel(item) }}</p>
                </div>
              </div>
              <span class="badge">{{ copy.makeItAgain }}</span>
            </div>
          </div>
        </div>

        <!-- Taking a break — `until` comes from the server (G-i). -->
        <div class="section-head">
          <h2>{{ copy.takingABreak }}</h2>
          <span class="small">{{ breakCountLabel }}</span>
        </div>

        <div v-if="!takingABreak.length" class="card empty-line">
          {{ copy.takingABreakEmpty }}
        </div>
        <div v-else class="stack">
          <div
            v-for="(item, index) in takingABreak"
            :key="`${item.recipeId}-${item.memberId}-${index}`"
            class="card break-card"
          >
            <div class="row">
              <div class="left">
                <span class="iconbox warm">
                  <AppIcon name="clock" />
                </span>
                <div>
                  <h3>{{ item.recipeName || nameOf(item.recipeId) }}</h3>
                  <p class="sub">{{ breakDetail(item) }}</p>
                </div>
              </div>
              <!-- Display-only formatting of the backend's date field. -->
              <span class="badge soft">{{ untilLabel(item.until) }}</span>
            </div>
          </div>
        </div>

        <!-- Mixed opinions — the server's human-readable `detail`. -->
        <template v-if="disputed.length">
          <div class="section-head">
            <h2>{{ copy.disputedDishes }}</h2>
          </div>
          <div class="card list">
            <div v-for="item in disputed" :key="item.recipeId" class="lineitem row">
              <div class="left">
                <span class="iconbox soft">
                  <AppIcon name="warning-circle" />
                </span>
                <div>
                  <h3>{{ nameOf(item.recipeId) }}</h3>
                  <p class="sub">{{ item.detail }}</p>
                </div>
              </div>
              <span class="badge soft">{{ copy.disputedBadge }}</span>
            </div>
          </div>
        </template>

        <!-- Ruling G-f: long-term preferences live in A06, now on /family/dietary. -->
        <div class="section-head">
          <h2>{{ copy.dietaryRestrictions }}</h2>
        </div>
        <RouterLink class="card row nav-card" to="/family/dietary">
          <div class="left">
            <span class="iconbox warm">
              <AppIcon name="warning-circle" />
            </span>
            <div>
              <h3>{{ copy.manageRestrictions }}</h3>
              <p class="sub">{{ copy.dietaryRestrictionsHint }}</p>
            </div>
          </div>
          <AppIcon name="arrow-right" />
        </RouterLink>
      </template>

      <!-- ================= MY FEEDBACK TAB (Screen 56 / 131) ================= -->
      <template v-else>
        <div class="section-head">
          <h2>{{ copy.myFeedbackHeading }}</h2>
          <span class="small">{{ historyCountLabel }}</span>
        </div>

        <div v-if="!myHistory.length" class="emptystate">
          <div class="empty-art">
            <AppIcon name="check-circle" />
          </div>
          <div class="card state-card">
            <p class="state-body">{{ copy.myFeedbackEmpty }}</p>
          </div>
        </div>

        <div v-else class="stack">
          <div v-for="item in myHistory" :key="item.feedbackId" class="card history-card">
            <div class="row">
              <div class="left">
                <span class="iconbox">
                  <AppIcon name="fork-knife" />
                </span>
                <div class="dish-text">
                  <h3>{{ item.recipeName || nameOf(item.recipeId) }}</h3>
                  <p class="sub">{{ historySubline(item) }}</p>
                  <p v-if="item.note" class="note-line">{{ item.note }}</p>
                </div>
              </div>
              <span class="badge" :class="ratingTone(item.rating)">
                {{ ratingLabel(item.rating) }}
              </span>
            </div>
            <!-- v1.2 G1: every row is addressable by feedbackId. -->
            <div class="row-actions">
              <button
                type="button"
                class="text-link"
                :disabled="busyId === item.feedbackId"
                @click="openEditor(item)"
              >
                <AppIcon name="check" />
                {{ copy.editRating }}
              </button>
              <button
                type="button"
                class="text-link danger-link"
                :disabled="busyId === item.feedbackId"
                @click="openDelete(item)"
              >
                <AppIcon name="warning-circle" />
                {{ copy.removeRating }}
              </button>
            </div>
          </div>
        </div>
      </template>

      <!-- ================= EDIT DRAWER (Screen 57) ================= -->
      <div v-if="editor" class="overlay">
        <div class="sheetoverlay" @click="closeEditor"></div>
        <div class="sheet-layer">
          <div class="sheet" role="dialog" aria-modal="true" :aria-label="copy.editPreference">
            <div class="row">
              <div class="heading inline">
                <h2>{{ copy.editPreference }}</h2>
                <p>{{ editor.recipeName || nameOf(editor.recipeId) }}</p>
              </div>
              <button type="button" class="circle" :aria-label="copy.close" @click="closeEditor">
                <AppIcon name="arrow-left" />
              </button>
            </div>
            <div class="stack">
              <div class="field">
                <span class="fieldlabel">{{ copy.ratingLabel }}</span>
                <div class="pillset" role="group" :aria-label="copy.ratingLabel">
                  <button
                    v-for="option in ratingOptions"
                    :key="option.value"
                    type="button"
                    class="pill"
                    :class="{ on: draft.rating === option.value }"
                    :aria-pressed="draft.rating === option.value"
                    @click="draft.rating = option.value"
                  >
                    {{ option.label }}
                  </button>
                </div>
              </div>
              <div class="field">
                <span class="fieldlabel">{{ copy.reasonLabel }}</span>
                <div class="pillset" role="group" :aria-label="copy.reasonLabel">
                  <button
                    v-for="option in reasonOptions"
                    :key="option.value"
                    type="button"
                    class="pill"
                    :class="{ on: draft.reason === option.value }"
                    :aria-pressed="draft.reason === option.value"
                    @click="draft.reason = draft.reason === option.value ? null : option.value"
                  >
                    {{ option.label }}
                  </button>
                </div>
              </div>
              <div class="field">
                <label class="fieldlabel" :for="noteId">{{ copy.noteLabel }}</label>
                <input :id="noteId" v-model="draft.note" class="input" type="text" maxlength="500" />
              </div>
              <button type="button" class="action full" :disabled="busyId === editor.feedbackId" @click="saveEdit">
                <span v-if="busyId === editor.feedbackId" class="spinner" aria-hidden="true"></span>
                {{ copy.saveChanges }}
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- ================= DELETE DIALOG (Screen 131) ================= -->
      <div v-if="deleteTarget" class="overlay">
        <div class="sheetoverlay" @click="closeDelete"></div>
        <div class="dialog-layer">
          <div
            class="dialog"
            role="dialog"
            aria-modal="true"
            :aria-label="copy.deleteRatingTitle"
          >
            <div class="dialog-top">
              <span class="iconbox warm">
                <AppIcon name="warning-circle" />
              </span>
              <button type="button" class="circle" :aria-label="copy.close" @click="closeDelete">
                <AppIcon name="arrow-left" />
              </button>
            </div>
            <div class="dialog-heading">
              <h2>{{ copy.deleteRatingTitle }}</h2>
              <p>{{ deleteBody }}</p>
            </div>
            <div class="info">
              <AppIcon name="warning-circle" />
              <span>{{ copy.deleteRatingInfo }}</span>
            </div>
            <div class="dialog-actions">
              <button type="button" class="action outline" @click="closeDelete">
                {{ copy.keepRating }}
              </button>
              <button type="button" class="action danger" :disabled="busyId === deleteTarget.feedbackId" @click="confirmDelete">
                <span v-if="busyId === deleteTarget.feedbackId" class="spinner" aria-hidden="true"></span>
                {{ copy.removeRatingAction }}
              </button>
            </div>
          </div>
        </div>
      </div>

      <div v-if="toast" class="toast" :class="{ error: toastIsError }" role="status" aria-live="polite">
        {{ toast }}
      </div>
    </div>
  </AppShell>
</template>

<script setup>
/**
 * UI12 logic. The feedback store owns both reads and both writes; this view
 * owns only the selected tab and the two dialog drafts. `until`, `loveCount`
 * and `detail` are rendered, never recomputed (iron rule 4).
 */

import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { t, enumLabels } from '../i18n/en.js'
import { FeedbackReason, Rating } from '../constants/enums.js'
import { useAuthStore } from '../stores/auth.js'
import { useFeedbackStore } from '../stores/feedback.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

const copy = {
  ...t.family,
  ...t.feedback,
  title: t.family.tasteTitle,
  subtitle: t.family.tasteSubtitle,
  retry: t.common.retry,
  close: t.common.close,
  makeItAgain: t.feedback.makeItAgain,
  genericError: t.error.generic,
}

const auth = useAuthStore()
const feedback = useFeedbackStore()
const route = useRoute()

/** The tab is deep-linkable (`?tab=mine`) so a reload keeps the same view. */
const activeTab = ref(route.query.tab === 'mine' ? 'mine' : 'household')
watch(
  () => route.query.tab,
  (value) => {
    activeTab.value = value === 'mine' ? 'mine' : 'household'
  },
)
const loading = ref(false)
const loadError = ref(null)

const commonLikes = computed(() => feedback.familyPreferences?.commonLikes ?? [])
const disputed = computed(() => feedback.familyPreferences?.disputed ?? [])
const takingABreak = computed(() => feedback.familyPreferences?.takingABreak ?? [])
const myHistory = computed(() => feedback.myHistory ?? [])

/**
 * Dish names: the family aggregate already carries `recipeName` on
 * `takingABreak[]`, and the personal history carries it on every row. The
 * favorites/disputed aggregates only carry `recipeId`, so the history is used
 * as a name lookup; there is no separate recipe store in this project.
 */
const recipeNames = computed(() => {
  const map = {}
  for (const item of myHistory.value) {
    if (item?.recipeId && item.recipeName) map[item.recipeId] = item.recipeName
  }
  return map
})

function nameOf(recipeId) {
  return recipeNames.value[recipeId] || t.feedback.unknownDish
}

const ratingOptions = [
  { value: Rating.LOVE, label: copy.makeItAgain },
  { value: Rating.OKAY, label: copy.itWasOkay },
  { value: Rating.NEVER, label: copy.skipItNextTime },
]

const reasonOptions = [
  { value: FeedbackReason.TIRED_OF_IT, label: copy.reasonTired },
  { value: FeedbackReason.TOO_SALTY, label: copy.reasonTooSalt },
  { value: FeedbackReason.TOO_SPICY, label: copy.reasonTooSpicy },
  { value: FeedbackReason.HARD_TO_COOK, label: copy.reasonHardToCook },
  { value: FeedbackReason.PORTION, label: copy.reasonPortion },
  { value: FeedbackReason.OTHER, label: copy.reasonOther },
]

/* ------------------------------------------------------------------ *
 * Display formatting — no business calculation (iron rule 4)
 * ------------------------------------------------------------------ */

function loveCountLabel(item) {
  const count = Number(item.loveCount ?? 0)
  return count === 1
    ? copy.wouldMakeAgainOne
    : t.family.wouldMakeAgain.replace('{count}', String(count))
}

/** `memberName` + reason are both server fields; only the join is local. */
function breakDetail(item) {
  const reason = item.reason ? enumLabels.feedbackReason[item.reason] || item.reason : ''
  return [item.memberName, reason].filter(Boolean).join(' · ')
}

/**
 * The "Until Dec 15" badge. `until` is YYYY-MM-DD from the server; this is a
 * DISPLAY-ONLY parse (month/day names), never a duration calculation. No local
 * "now + 14 days" appears anywhere in this file.
 */
function untilLabel(until) {
  if (!until) return ''
  const parts = String(until).split('-')
  if (parts.length !== 3) return String(until)
  const date = new Date(Date.UTC(Number(parts[0]), Number(parts[1]) - 1, Number(parts[2])))
  if (Number.isNaN(date.getTime())) return String(until)
  const month = date.toLocaleString('en-US', { month: 'short', timeZone: 'UTC' })
  const day = date.getUTCDate()
  return t.family.untilDate.replace('{date}', `${month} ${day}`)
}

function ratingLabel(value) {
  return enumLabels.rating[value] || value || ''
}

function ratingTone(value) {
  if (value === Rating.LOVE) return 'strong'
  if (value === Rating.NEVER) return 'warm'
  return 'ghost'
}

function historySubline(item) {
  const reason = item.reason ? enumLabels.feedbackReason[item.reason] || item.reason : copy.noReason
  const at = item.at ? formatAt(item.at) : ''
  return [at, reason].filter(Boolean).join(' · ')
}

/** Display-only ISO instant → short date; no business decision is made here. */
function formatAt(value) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleDateString('en-US', { month: 'short', day: 'numeric' })
}

const favoritesCountLabel = computed(() => {
  const count = commonLikes.value.length
  return count === 1 ? copy.oneFavorite : copy.favoritesCount.replace('{count}', String(count))
})
const breakCountLabel = computed(() => {
  const count = takingABreak.value.length
  return count === 1 ? copy.oneBreak : copy.breakCount.replace('{count}', String(count))
})
const historyCountLabel = computed(() => {
  const count = myHistory.value.length
  return count === 1 ? copy.oneRating : copy.ratingCount.replace('{count}', String(count))
})

/* ------------------------------------------------------------------ *
 * Load
 * ------------------------------------------------------------------ */

async function load() {
  loading.value = true
  loadError.value = null
  try {
    await Promise.all([feedback.loadFamilyPreferences(), feedback.loadMine(auth.user?.id)])
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }
}

const phase = computed(() => {
  if (loading.value || feedback.loading) return 'loading'
  if (loadError.value || feedback.error) return 'error'
  return 'ready'
})

const errorMessage = computed(() => loadError.value?.message || feedback.error?.message || copy.genericError)

/* ------------------------------------------------------------------ *
 * Edit (PUT /feedback/{feedbackId}) — Screen 57
 * ------------------------------------------------------------------ */

const editor = ref(null)
const draft = reactive({ rating: '', reason: null, note: '' })
const noteId = 'taste-edit-note'
const busyId = ref('')

function openEditor(item) {
  if (!item?.feedbackId) return
  editor.value = item
  draft.rating = item.rating ?? ''
  draft.reason = item.reason ?? null
  draft.note = item.note ?? ''
}

function closeEditor() {
  if (busyId.value) return
  editor.value = null
}

async function saveEdit() {
  if (!editor.value || !draft.rating || busyId.value) return
  busyId.value = editor.value.feedbackId
  try {
    // All three fields are optional on PUT; reason/note null clears them.
    await feedback.update(editor.value.feedbackId, {
      rating: draft.rating,
      reason: draft.reason,
      note: draft.note || null,
    })
    showToast(copy.changesSaved)
    editor.value = null
  } catch (e) {
    showToast(e?.message || copy.genericError, true)
  } finally {
    busyId.value = ''
  }
}

/* ------------------------------------------------------------------ *
 * Remove (DELETE /feedback/{feedbackId}) — Screen 131
 * ------------------------------------------------------------------ */

const deleteTarget = ref(null)
const deleteBody = computed(() =>
  deleteTarget.value
    ? copy.deleteRatingBody.replace('{name}', deleteTarget.value.recipeName || nameOf(deleteTarget.value.recipeId))
    : '',
)

function openDelete(item) {
  if (!item?.feedbackId) return
  deleteTarget.value = item
}

function closeDelete() {
  if (busyId.value) return
  deleteTarget.value = null
}

async function confirmDelete() {
  if (!deleteTarget.value || busyId.value) return
  busyId.value = deleteTarget.value.feedbackId
  try {
    await feedback.remove(deleteTarget.value.feedbackId)
    showToast(copy.ratingRemoved)
    deleteTarget.value = null
  } catch (e) {
    showToast(e?.message || copy.genericError, true)
  } finally {
    busyId.value = ''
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
 * UI12 styles. Kept in the SFC because view authors may not touch
 * frontend/src/styles/**. Every colour is a tokens.css variable; the 690px /
 * 375px breakpoints and the 44px touch floor are preserved.
 */
.taste-view {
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

.heading.inline h2 {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: var(--font-weight-display);
}

.heading.inline p {
  margin-top: var(--space-4);
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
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
.fieldlabel,
.state-body {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.subtitle {
  margin-top: var(--space-5);
}

.segmented {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-4);
  padding: var(--space-4);
  border-radius: var(--radius-pill);
  background: var(--surface-segments);
}

.segment {
  min-height: var(--tap-min);
  padding: 0 var(--space-11);
  border: 0;
  border-radius: var(--radius-pill);
  background: transparent;
  color: var(--muted);
  font-size: 12px;
  font-weight: 800;
  cursor: pointer;
}

.segment.active {
  background: var(--white);
  color: var(--green);
  box-shadow: var(--shadow-segment);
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

.card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.card.list {
  padding: 0 var(--space-14);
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

.left h3,
.history-card h3 {
  font-size: 14px;
  font-weight: 800;
}

.left .sub,
.history-card .sub {
  margin-top: var(--space-4);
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
  gap: var(--space-4);
  align-self: flex-start;
  padding: var(--space-5) var(--space-8);
  border-radius: var(--radius-badge);
  background: var(--mint);
  color: var(--green);
  font-size: 10px;
  font-weight: 800;
  white-space: nowrap;
}

.badge.strong {
  background: var(--lime);
}

.badge.soft {
  background: var(--tan);
  color: var(--gold);
}

.badge.warm {
  background: var(--peach);
  color: var(--rust);
}

.badge.ghost {
  background: var(--surface-ghost);
  color: var(--muted);
}

.lineitem {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-11);
  min-height: 57px;
  padding: var(--space-9) 0;
  border-bottom: 1px solid var(--line);
}

.lineitem:last-child {
  border-bottom: 0;
}

.empty-line {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.nav-card {
  color: var(--ink);
  text-decoration: none;
}

.note-line {
  margin-top: var(--space-4);
  color: var(--gold);
  font-size: 11px;
  font-weight: 650;
}

.row-actions {
  display: flex;
  gap: var(--space-13);
  margin-top: var(--space-11);
  padding-top: var(--space-9);
  border-top: 1px solid var(--line);
}

.text-link {
  display: inline-flex;
  align-items: center;
  gap: var(--space-5);
  min-height: var(--tap-min);
  padding: 0;
  border: 0;
  background: none;
  color: var(--green);
  font-size: 11px;
  font-weight: 800;
  cursor: pointer;
  text-decoration: none;
}

.danger-link {
  color: var(--rust);
}

.text-link:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.emptystate,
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
  animation: taste-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
  border-top-color: var(--green);
}

@keyframes taste-spin {
  to {
    transform: rotate(360deg);
  }
}

/* Dialog / drawer. */
.overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
}

.sheetoverlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-sheet);
}

.sheet-layer,
.dialog-layer {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: var(--space-24);
}

.dialog-layer {
  align-items: center;
}

.sheet,
.dialog {
  width: 100%;
  max-width: 440px;
  max-height: 88vh;
  overflow-y: auto;
  padding: var(--space-18);
  border-radius: var(--radius-sheet);
  background: var(--white);
  box-shadow: var(--shadow-sheet);
}

.dialog {
  border-radius: var(--radius-dialog);
  box-shadow: var(--shadow-dialog);
}

.dialog-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-11);
}

.circle {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  min-width: var(--tap-min);
  min-height: var(--tap-min);
  border: 1px solid var(--line-check);
  border-radius: var(--radius-full);
  background: var(--white);
  color: var(--ink);
  cursor: pointer;
}

.dialog-heading {
  margin: var(--space-13) 0 var(--space-14);
}

.dialog-heading h2 {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: var(--font-weight-display);
}

.dialog-heading p {
  margin-top: var(--space-5);
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.field {
  display: grid;
  gap: var(--space-5);
}

.fieldlabel {
  color: var(--ink);
  font-weight: 800;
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

.info {
  display: flex;
  align-items: flex-start;
  gap: var(--space-11);
  padding: var(--space-13);
  border: 1px solid var(--line);
  border-radius: var(--radius-note);
  background: var(--surface-neutral);
  color: var(--ink);
  font-size: 12px;
  font-weight: 650;
  line-height: 1.45;
}

.dialog-actions {
  display: flex;
  gap: var(--space-9);
  margin-top: var(--space-13);
}

.dialog-actions > * {
  flex: 1;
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

.action.danger {
  border-color: var(--rust);
  background: var(--rust);
}

.action.full {
  width: 100%;
}

.action:disabled {
  opacity: 0.55;
  cursor: not-allowed;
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

  .heading h1 {
    font-size: 36px;
  }

  .action {
    min-width: var(--tap-min);
  }

  .sheet-layer,
  .dialog-layer {
    padding: 0;
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .card {
    padding: var(--space-11);
  }

  .row-actions {
    gap: var(--space-9);
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
