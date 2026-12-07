<!--
  UI06 - Vote on dinner (route `/menu/vote/:decisionId`, requirements E03-E06).

  VISUAL SOURCES
    Screen 36   Member voting ............. heading, progress card, three options per dish
    Screen 37   Voting progress by member . "1 of 3 voted" + progress bar + participants
    Screen 39   Safety veto dialog ........ "Exclude this dish?" / "Exclude dish"
    Screen 105  Review my ballot .......... per-dish choice summary + submit
    Screen 106  Your vote was submitted ... saved acknowledgement (rendered as a toast)
    Screen 112  Safety veto recorded ...... "Excluded from this dinner" notice
    Screen 113  Withdraw your veto ........ the same dialog slot, not wired here

  HARD RULES BAKED INTO THIS FILE
    1. COUNTDOWN = SERVER CLOCK ONLY. `progress.serverTime` is fed into
       `utils/serverClock.js#createServerClock` and `progress.deadline` is measured
       against it. Nothing here compares `deadline` to `Date.now()` directly
       (contract 05 section4, rule "voting deadline").
    2. `familyId` is NEVER sent (iron rule 3); this view only reads.
    3. Nothing is computed business-side: the progress counts, the deadline and the
       `EXCLUDED_HARD` classification all arrive from the server (iron rule 4). The
       only local arithmetic is a display percentage for the progress bar width.
    4. A `40902` from `POST /votes` lands the screen in the same read-only state as
       an expired countdown, so a client clock that is behind cannot offer a vote
       the server will reject.
    5. Every user-facing string is English; colours are CSS tokens only; the 690px /
       375px breakpoints and the 44px touch floor are preserved.

  DATA SOURCES (in priority order — contract 02 sectionE)
    1. GET /decisions/{id}        -> `cycle.candidates[]` is the PRIMARY source:
                                     `recipeId` / `name` / `imageUrl` / `ingredients`.
                                     This is the payload v1.2 added specifically for
                                     UI06, and it is what keeps a hard refresh showing
                                     real dish names instead of a "Dish" placeholder.
    2. GET /decisions/{id}/results -> the authoritative `EXCLUDED_HARD` verdict and
                                     the candidate id list. Contract 02 sectionE says
                                     this read never throws 40904, so it is safe to
                                     call from the voting screen; a failure only loses
                                     the exclusion display and never blocks voting.
    3. GET /decisions/{id}/progress -> participantCount / memberCount / deadline /
                                     serverTime / myVotes (this member's ballot).
    4. stores/recommend.candidates -> the UI05 shortlist, used only as a fallback
                                     when both server reads are unavailable.
    5. api/recipe.js#list          -> last-resort name lookup for ids that are still
                                     nameless after all of the above.
    `cycle.candidates[].ingredients` is rendered as the card's "Contains ..." line.
    It is DISPLAY ONLY — it never decides EXCLUDED_HARD (that is the server's call).

  COPY SCOPE
    The `copy` object below is screen-local on purpose (the same pattern
    `RecommendView.vue` established). These strings are PENDING MIGRATION to
    `frontend/src/i18n/en.js`, which belongs to FE-0 and is outside this module's
    write scope; when FE-0 lands the `vote` branch, delete the duplicates here and
    point the template at `t.vote.*`.

  API / STORE SCOPE
    Calls the existing `stores/decision.js` (loadProgress / loadResults / vote),
    `api/decision.js` (get), `stores/recommend.js` (read-only names) and
    `api/recipe.js#list` (read-only names). No API, store, i18n or style file was
    modified.
-->

<template>
  <AppShell>
    <div class="vote-view">
      <!-- ================================================================== *
       * Heading - Screen 36 / 37
       * ================================================================== -->
      <div class="heading">
        <div class="eyebrow">
          <AppIcon name="clock" />
          {{ copy.eyebrow }}
        </div>
        <h1>{{ copy.title }}</h1>
        <p class="subtitle" :class="{ closed: readOnly }">{{ countdownLabel }}</p>
      </div>

      <!-- ================================================================== *
       * Loading - skeleton (contract 05 section5)
       * ================================================================== -->
      <template v-if="phase === 'loading'">
        <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
          <span class="spinner large" aria-hidden="true"></span>
          <span class="small">{{ copy.loading }}</span>
        </div>
        <div class="skeleton-stack" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-card">
            <div class="skeleton-bar" :style="{ width: `${46 + n * 5}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- ================================================================== *
       * Error - ApiError's English message + Retry
       * ================================================================== -->
      <div v-else-if="phase === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon name="wifi-slash" />
        </div>
        <div class="card state-card">
          <h3>{{ failedTitle }}</h3>
          <p class="sub">{{ errorMessage }}</p>
        </div>
        <button type="button" class="action full" :disabled="loading" @click="load">
          <AppIcon name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
      </div>

      <!-- ================================================================== *
       * Empty - contract 05 section6 verbatim copy
       * ================================================================== -->
      <div v-else-if="phase === 'empty'" class="emptystate">
        <div class="empty-art">
          <AppIcon name="fork-knife" />
        </div>
        <div class="card state-card">
          <p class="state-body">{{ copy.empty }}</p>
          <p class="sub">{{ copy.emptyHint }}</p>
        </div>
        <div class="actions">
          <RouterLink class="action" to="/menu/plan">
            <AppIcon name="arrow-right" />
            {{ copy.planMeal }}
          </RouterLink>
        </div>
      </div>

      <!-- ================================================================== *
       * Ready - Screen 36 ballot
       * ================================================================== -->
      <template v-else>
        <div class="card tint progress-card">
          <div class="row">
            <div class="left-block">
              <h3>{{ votedLabel }}</h3>
              <p class="sub">{{ progressHint }}</p>
            </div>
            <span class="badge" :class="readOnly ? 'ghost' : ''">{{ stateLabel }}</span>
          </div>
          <div
            class="progress"
            role="progressbar"
            :aria-valuenow="votedCount"
            aria-valuemin="0"
            :aria-valuemax="memberCount"
          >
            <b :style="{ width: progressWidth }"></b>
          </div>
        </div>

        <div class="section-head">
          <h2>{{ copy.dishesHeading }}</h2>
          <span class="small">{{ dishCountLabel }}</span>
        </div>

        <div class="stack">
          <div
            v-for="dish in dishes"
            :key="dish.recipeId"
            class="card vote-card"
            :class="{ excluded: dish.excluded }"
          >
            <div class="left">
              <img v-if="dish.imageUrl" class="photo thumb" :src="dish.imageUrl" :alt="dish.name" />
              <div class="dish-text">
                <h3>{{ dish.name }}</h3>
                <p class="sub">{{ dishSubline(dish) }}</p>
              </div>
            </div>

            <!-- Screen 36: three mutually exclusive options per dish. -->
            <div class="voteoptions" role="group" :aria-label="dish.name">
              <button
                v-for="option in options"
                :key="option.choice"
                type="button"
                class="voteopt"
                :class="optionClass(dish, option.choice)"
                :disabled="readOnly || dish.excluded"
                :aria-pressed="!dish.excluded && choices[dish.recipeId] === option.choice"
                @click="setChoice(dish.recipeId, option.choice)"
              >
                {{ option.label }}
              </button>
            </div>

            <!-- A hard exclusion is decided by the server; the card is inert. -->
            <p v-if="dish.excluded" class="excluded-note">{{ copy.excluded }}</p>

            <!-- Screen 36 / 105: a soft veto carries an optional reason. -->
            <div v-if="needsReason(dish)" class="reason-block">
              <span class="fieldlabel">{{ copy.softReason }}</span>
              <div class="pillset" role="group" :aria-label="copy.softReason">
                <button
                  v-for="reason in reasonOptions"
                  :key="reason.value"
                  type="button"
                  class="pill"
                  :class="{ on: reasons[dish.recipeId] === reason.value }"
                  :aria-pressed="reasons[dish.recipeId] === reason.value"
                  :disabled="readOnly"
                  @click="setReason(dish.recipeId, reason.value)"
                >
                  {{ reason.label }}
                </button>
              </div>
            </div>

            <!-- Screen 39 entry point. A dish that already carries this member's
                 safety veto shows the recorded state instead (Screen 112), so the
                 action cannot be applied twice. -->
            <template v-if="!dish.excluded">
              <p v-if="hardVetoes[dish.recipeId]" class="safety-note">
                <AppIcon name="warning-circle" />
                {{ copy.safetyVetoNotice }}
              </p>
              <button
                v-else-if="!readOnly"
                type="button"
                class="text-link danger-link"
                @click="openSafety(dish)"
              >
                <AppIcon name="warning-circle" />
                {{ copy.flagSafety }}
              </button>
            </template>
          </div>
        </div>

        <!-- Screen 105 hint, reused as the "why is Save disabled" note. -->
        <div class="info">
          <AppIcon name="clock" />
          <span>{{ readOnly ? copy.closed : copy.ballotHint }}</span>
        </div>

        <!-- ================================================================== *
         * Footer - Screen 36. Hidden entirely once voting is closed.
         * ================================================================== -->
        <div class="footer-bar">
          <button
            v-if="!readOnly"
            type="button"
            class="action full"
            :disabled="!votesToSubmit.length || saving"
            @click="saveVote"
          >
            <span v-if="saving" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="check" />
            {{ saving ? copy.submitting : copy.saveVote }}
          </button>
          <p v-else class="small closed">{{ copy.closed }}</p>
          <p v-if="!readOnly && !votesToSubmit.length" class="small">{{ copy.chooseOne }}</p>
        </div>
      </template>

      <!-- ================================================================== *
       * Safety veto dialog - Screen 39 / 112
       * ================================================================== -->
      <div v-if="safetyTarget" class="overlay">
        <div class="sheetoverlay" @click="closeSafety"></div>
        <div class="dialog-layer">
          <div
            class="dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="safety-title"
            aria-describedby="safety-body"
          >
            <div class="dialog-top">
              <span class="iconbox warm">
                <AppIcon name="warning-circle" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeSafety">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="safety-title">{{ copy.safetyTitle }}</h2>
              <p id="safety-body">{{ safetyTarget.name }}</p>
            </div>
            <div class="stack">
              <div class="info warm">
                <AppIcon name="warning-circle" />
                <span>{{ copy.safetyInfo }}</span>
              </div>
              <div class="dialog-actions">
                <button type="button" class="action outline" @click="closeSafety">
                  {{ copy.cancel }}
                </button>
                <button type="button" class="action danger" @click="confirmSafety">
                  {{ copy.exclude }}
                </button>
              </div>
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
 * UI06 logic.
 *
 * The decision store owns every network call and the calibrated clock; this view
 * owns the ballot draft, the safety-veto dialog and the toast. Nothing about the
 * outcome (counts, quorum, classification) is derived here.
 */

import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { t, format } from '../i18n/en.js'
import { ConsensusLevel, FeedbackReason, VetoType, VoteChoice } from '../constants/enums.js'
import { ErrorCode } from '../constants/errorCodes.js'
import { useDecisionStore } from '../stores/decision.js'
import { useRecommendStore } from '../stores/recommend.js'
import * as decisionApi from '../api/decision.js'
import * as recipeApi from '../api/recipe.js'
import { createServerClock, splitRemaining } from '../utils/serverClock.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

/**
 * Copy. Shared branches come from `i18n/en.js` so the victory criteria strings
 * ("No active voting right now.", "Voting has closed.", "Excluded (allergy/diet
 * restriction)") exist in exactly one place; the screen-specific ones live here
 * the way `RecommendView.vue` does it.
 */
const copy = {
  eyebrow: 'Dinner vote',
  title: 'Vote on dinner',
  progress: t.vote.progress,
  empty: t.vote.empty,
  closed: 'Voting has closed.',
  excluded: t.vote.excluded,
  softReason: t.vote.softVetoReason,
  reasonTired: t.vote.reasonTired,
  reasonDislike: t.vote.reasonDislike,
  saveVote: 'Save vote',
  submitting: t.common.submitting,
  retry: t.common.retry,
  cancel: t.common.cancel,
  close: t.common.close,
  submitted: 'Vote saved',
  loading: 'Loading your ballot...',
  failedTitle: "Couldn't load this vote",
  failedListTitle: "Couldn't load the dishes",
  genericError: t.error.generic,
  emptyHint: 'Start a vote from a set of dinner ideas.',
  planMeal: 'Plan a meal',
  dishesHeading: 'Dinner ideas',
  dishCount: '{count} dishes',
  dishCountOne: '1 dish',
  ballotHint: 'You can change your choices until the deadline.',
  chooseOne: 'Choose at least one dish before saving.',
  stateOpen: 'Voting open',
  stateClosed: 'Voting closed',
  want: 'Want it',
  okay: 'Okay',
  no: 'Not for me',
  excludedBadge: 'Excluded from this vote',
  safetyBadge: 'Safety veto',
  flagSafety: 'Flag a safety concern',
  safetyVetoNotice: 'Safety veto - cannot be voted on',
  safetyTitle: 'Exclude this dish?',
  safetyInfo: 'A safety veto removes this dish from this vote.',
  exclude: 'Exclude dish',
  safetyRecorded: 'Safety veto recorded',
  unknownDish: 'Dish',
  noDetail: 'Ready to vote',
  contains: 'Contains {items}',
}

const route = useRoute()
const decision = useDecisionStore()
const recommend = useRecommendStore()

const decisionId = computed(() => String(route.params.decisionId ?? ''))

/* ------------------------------------------------------------------ *
 * Data load
 * ------------------------------------------------------------------ */

const loading = ref(false)
const loadError = ref(null)
/**
 * True when the advisory `/results` read failed. Recorded because that read is
 * where the candidate list comes from: without it "there is no vote" and "the
 * list could not be loaded" would be indistinguishable to the user.
 */
const resultsFailed = ref(false)

/**
 * Candidates from `GET /decisions/{id}` — the contract v1.2 source for UI06.
 *
 * Read through the store's `cycle` so the list is available the moment the payload
 * exists, without a second copy of the data. That matters in three cases: a hard
 * refresh (the read fills `cycle`), a navigation from `/menu/recommend` (the store
 * may already hold it), and an SSR render (setup runs before `onMounted`, so a
 * purely local ref written by `load()` would render nothing).
 *
 * This is the PRIMARY source: it is the only payload carrying names, images and
 * ingredients for the whole candidate set, so a hard refresh no longer degrades to
 * a "Dish" placeholder.
 */
const cycleCandidates = computed(() => decision.cycle?.candidates ?? [])

/**
 * recipeId -> display name, resolved from the two reactive sources.
 *
 * A computed rather than an imperative cache: `cycle` arrives after `load()`
 * resolves, and the recommend store can be replaced by a later generation. A
 * one-shot merge in `setup()` would freeze the names at whatever was available on
 * first render — which is exactly the "Dish" placeholder bug this replaced.
 */
const namesFromSources = computed(() => {
  const map = {}
  // Lower priority first, so the cycle payload overwrites the shortlist: the cycle
  // is the source of truth for THIS ballot, while the recommend store may hold a
  // different, later-adjusted shortlist.
  for (const candidate of recommend.candidates ?? []) {
    if (candidate?.recipeId && candidate.name) map[candidate.recipeId] = candidate.name
  }
  for (const candidate of cycleCandidates.value) {
    if (candidate?.recipeId && candidate.name) map[candidate.recipeId] = candidate.name
  }
  return map
})

/**
 * Last-resort names, only written by `loadNames()` when both server reads failed.
 * Kept separate so it cannot mask a live source.
 */
const recipeNames = ref({})

const candidateById = computed(() => {
  const map = {}
  for (const candidate of recommend.candidates ?? []) map[candidate.recipeId] = candidate
  for (const candidate of cycleCandidates.value) map[candidate.recipeId] = candidate
  return map
})

/**
 * The candidate list, in the server's order.
 *
 * SOURCE PRIORITY (contract 02 sectionE):
 *   1. `GET /decisions/{id}` -> `cycle.candidates` — the designated UI06 source.
 *   2. `results.items`      — same candidates plus the EXCLUDED_HARD verdict; used
 *                             when the cycle read failed but the results read worked.
 *   3. recommend store      — the UI05 shortlist, for a deployment where both
 *                             server reads are unavailable.
 * None of these is re-sorted: the server's order is the display order.
 */
const dishIds = computed(() => {
  const fromCycle = cycleCandidates.value.map((candidate) => candidate.recipeId)
  if (fromCycle.length) return fromCycle
  const fromResults = (decision.results?.items ?? []).map((item) => item.recipeId)
  if (fromResults.length) return fromResults
  return (recommend.candidates ?? []).map((candidate) => candidate.recipeId)
})

const itemsById = computed(() => {
  const map = {}
  for (const item of decision.results?.items ?? []) map[item.recipeId] = item
  return map
})

const dishes = computed(() =>
  dishIds.value.map((recipeId) => {
    const candidate = candidateById.value[recipeId]
    const result = itemsById.value[recipeId]
    return {
      recipeId,
      name:
        namesFromSources.value[recipeId] ||
        recipeNames.value[recipeId] ||
        candidate?.name ||
        copy.unknownDish,
      imageUrl: candidate?.imageUrl || '',
      // `ingredients` is DISPLAY ONLY: it explains what is in a dish. It never
      // decides EXCLUDED_HARD — that verdict arrives on `results` (contract 02 §E).
      ingredients: candidate?.ingredients ?? [],
      reasons: candidate?.reasons ?? [],
      excluded: result?.consensus === ConsensusLevel.EXCLUDED_HARD,
      excludeReason: result?.excludeReason || '',
    }
  }),
)

/**
 * The error this screen has to explain.
 *
 * `load()` records one locally, but the same class of failure can also sit in
 * `decision.error` — the store's own slot, written by any of its actions (notably
 * `loadResults`, whose failure the view tolerates but remembers). Both are
 * consulted so the state is reachable on a reload, not only while `load()` runs.
 */
const failure = computed(() => loadError.value ?? decision.error ?? null)

/**
 * The candidate list could not be built: either the `/results` read failed, or the
 * store is carrying an error and produced no items. Distinguished from "empty"
 * because telling a member "No active voting right now." while a vote is open
 * could make them miss the deadline.
 */
const listUnavailable = computed(
  () =>
    !dishIds.value.length &&
    (resultsFailed.value || Boolean(decision.error)),
)

const phase = computed(() => {
  if (loading.value || decision.loading) return 'loading'
  if (listUnavailable.value) return 'error'
  if (loadError.value) return 'error'
  if (!dishes.value.length) return 'empty'
  return 'ready'
})

const errorMessage = computed(() => {
  const message = failure.value?.message
  return message ? String(message) : copy.genericError
})

/** Heading for the error branch: a failed list is not "this vote does not exist". */
const failedTitle = computed(() =>
  loadError.value ? copy.failedTitle : copy.failedListTitle,
)

/**
 * Last-resort name lookup.
 *
 * The two server reads above are the real sources; `GET /recipes` only runs when
 * a dish id is still nameless, which means both the cycle read and the results
 * read failed. A failure here is not fatal (names are cosmetic) and never blocks
 * voting, so it is silently tolerated.
 */
async function loadNames() {
  const unknown = dishes.value
    .filter((dish) => !namesFromSources.value[dish.recipeId] && !recipeNames.value[dish.recipeId])
    .map((dish) => dish.recipeId)
  if (!unknown.length) return
  try {
    const data = await recipeApi.list({ page: 1, size: 100 })
    const next = { ...recipeNames.value }
    for (const recipe of data?.items ?? []) {
      if (recipe?.id && recipe.name) next[recipe.id] = recipe.name
    }
    recipeNames.value = next
  } catch {
    // Names stay at the neutral fallback label; the ballot is still usable.
  }
}

async function load() {
  const id = decisionId.value
  if (!id) {
    loadError.value = { message: copy.genericError }
    return
  }

  loading.value = true
  loadError.value = null
  closedByServer.value = false
  // Drop the previous cycle's payload: the same view instance is reused when the
  // route parameter changes, and stale counts would render as this cycle's.
  decision.cycle = null
  decision.progress = null
  decision.results = null

  try {
    await decision.loadProgress(id)
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }

  // PRIMARY candidate source (contract v1.2 / 02 sectionE). Tolerant: a failure
  // here falls through to `results.items`, then to the recommend store, so the
  // ballot is never blocked by one read.
  try {
    const data = await decisionApi.get(id)
    decision.cycle = data?.cycle ?? null
  } catch {
    decision.cycle = null
  }

  // Secondary: tells us which dishes the server has already excluded. A failure is
  // tolerated (the ballot still works) BUT must be remembered: without it, "no
  // candidates" and "the read failed" would both render the same empty state, and
  // the member would be told there is no vote when there is one.
  resultsFailed.value = false
  try {
    await decision.loadResults(id)
  } catch {
    resultsFailed.value = true
  }

  await loadNames()
}

/* ------------------------------------------------------------------ *
 * Server clock (contract 05 section4)
 * ------------------------------------------------------------------ */

/** 1 Hz tick so the countdown re-renders; the interval lives only while mounted. */
const tick = ref(0)
let tickTimer = null

onMounted(() => {
  tickTimer = setInterval(() => {
    tick.value += 1
  }, 1000)
})

onBeforeUnmount(() => {
  if (tickTimer) clearInterval(tickTimer)
  if (toastTimer) clearTimeout(toastTimer)
})

/**
 * The clock is built from `progress.serverTime` — the field the backend returns
 * next to the deadline for exactly this purpose. A payload without it degrades to
 * "uncalibrated, skew 0" inside `createServerClock`, which is still the server's
 * own deadline being compared, never a locally invented one.
 */
const serverClock = computed(() =>
  createServerClock(decision.progress?.serverTime ?? decision.cycle?.serverTime ?? null),
)

const deadline = computed(() => decision.deadline)

const remaining = computed(() => {
  tick.value // dependency: re-evaluate every second
  const value = deadline.value
  if (!value) return null
  return serverClock.value.remainingMs(value)
})

const expiredByClock = computed(() => {
  tick.value
  const value = deadline.value
  if (!value) return false
  return serverClock.value.isExpired(value)
})

/** Set when POST /votes answers 40902 (deadline passed while the page was open). */
const closedByServer = ref(false)

const readOnly = computed(() => expiredByClock.value || closedByServer.value)

const countdownLabel = computed(() => {
  if (readOnly.value) return copy.closed
  const parts = splitRemaining(remaining.value)
  if (!parts.valid) return copy.ballotHint
  const mm = String(parts.minutes).padStart(2, '0')
  const ss = String(parts.seconds).padStart(2, '0')
  const time = parts.hours > 0 ? `${parts.hours}:${mm}:${ss}` : `${parts.minutes}:${ss}`
  return format(t.vote.deadline, { time })
})

/* ------------------------------------------------------------------ *
 * Progress card (Screen 37) - every number comes from /progress
 * ------------------------------------------------------------------ */

const votedCount = computed(() => Number(decision.progress?.participantCount ?? 0))
const memberCount = computed(() => Number(decision.progress?.memberCount ?? 0))

const votedLabel = computed(() =>
  format(copy.progress, { voted: votedCount.value, total: memberCount.value }),
)

/** Display width only; the counts themselves are the server's. */
const progressWidth = computed(() => {
  if (!memberCount.value) return '0%'
  const ratio = Math.max(0, Math.min(1, votedCount.value / memberCount.value))
  return `${Math.round(ratio * 100)}%`
})

const progressHint = computed(() =>
  readOnly.value ? copy.closed : copy.ballotHint,
)

const stateLabel = computed(() => (readOnly.value ? copy.stateClosed : copy.stateOpen))

/** "3 dishes" / "1 dish" — pluralisation is display formatting, nothing else. */
const dishCountLabel = computed(() =>
  dishes.value.length === 1
    ? copy.dishCountOne
    : format(copy.dishCount, { count: dishes.value.length }),
)

/* ------------------------------------------------------------------ *
 * Ballot draft
 * ------------------------------------------------------------------ */

const options = [
  { choice: VoteChoice.WANT, label: copy.want },
  { choice: VoteChoice.OKAY, label: copy.okay },
  { choice: VoteChoice.NO, label: copy.no },
]

const reasonOptions = [
  // `TIRED_OF_IT` is the reason the contract's own vote example uses
  // (02 sectionE). "Don't like it" has no dedicated enum value, so it maps to the
  // established `OTHER` feedback reason rather than inventing one.
  { value: FeedbackReason.TIRED_OF_IT, label: copy.reasonTired },
  { value: FeedbackReason.OTHER, label: copy.reasonDislike },
]

/** @type {Record<string, string>} recipeId -> WANT | OKAY | NO */
const choices = reactive({})
/** @type {Record<string, string>} recipeId -> TIRED_OF_IT | OTHER */
const reasons = reactive({})
/** @type {Record<string, boolean>} recipeId -> submitted as a HARD veto */
const hardVetoes = reactive({})

/**
 * True once the member edits anything. Re-seeding from the server must never
 * overwrite a draft the user is still working on, so it is gated on this.
 */
let touched = false

/**
 * Restore the member's existing ballot (`myVotes`). Runs at setup with the value
 * already in the store, which is what makes a reload / SSR render show the saved
 * choices instead of a blank ballot (E06: voting is editable until the deadline).
 */
function seedFromProgress(myVotes) {
  if (touched) return
  for (const key of Object.keys(choices)) delete choices[key]
  for (const key of Object.keys(reasons)) delete reasons[key]
  for (const key of Object.keys(hardVetoes)) delete hardVetoes[key]
  for (const vote of myVotes ?? []) {
    const recipeId = vote?.recipeId
    if (!recipeId || !vote.choice) continue
    choices[recipeId] = vote.choice
    if (vote.vetoType === VetoType.HARD) hardVetoes[recipeId] = true
    else if (vote.vetoType === VetoType.SOFT && vote.reason) reasons[recipeId] = vote.reason
  }
}

watch(() => decision.progress?.myVotes, seedFromProgress, { immediate: true })

function setChoice(recipeId, choice) {
  if (readOnly.value) return
  touched = true
  choices[recipeId] = choice
  if (choice !== VoteChoice.NO) {
    // A softer answer cancels both veto flavours.
    delete reasons[recipeId]
    delete hardVetoes[recipeId]
  }
}

function setReason(recipeId, reason) {
  if (readOnly.value) return
  touched = true
  if (reasons[recipeId] === reason) delete reasons[recipeId]
  else reasons[recipeId] = reason
}

function needsReason(dish) {
  return !dish.excluded && choices[dish.recipeId] === VoteChoice.NO && !hardVetoes[dish.recipeId]
}

function optionClass(dish, choice) {
  if (dish.excluded) return ''
  const current = choices[dish.recipeId]
  if (current !== choice) return ''
  if (choice === VoteChoice.NO) return hardVetoes[dish.recipeId] ? 'skip hard' : 'skip'
  return 'selected'
}

/**
 * The card's secondary line.
 *
 * When state, a state label; otherwise the dish's own ingredients from
 * `cycle.candidates[].ingredients` (contract 02 sectionE: display only — the
 * EXCLUDED_HARD verdict is the server's, never derived from this list here).
 */
function dishSubline(dish) {
  if (dish.excluded) return copy.excludedBadge
  if (hardVetoes[dish.recipeId]) return copy.safetyBadge
  const ingredientNames = (dish.ingredients ?? [])
    .map((ingredient) => ingredient?.ingredientName)
    .filter(Boolean)
  if (ingredientNames.length) {
    return format(copy.contains, { items: ingredientNames.join(', ') })
  }
  const reasons = (dish.reasons ?? []).filter(Boolean)
  return reasons.length ? reasons.join(' · ') : copy.noDetail
}

/* ------------------------------------------------------------------ *
 * Safety veto dialog (Screen 39)
 * ------------------------------------------------------------------ */

const safetyTarget = ref(null)

function openSafety(dish) {
  if (readOnly.value || dish.excluded) return
  safetyTarget.value = dish
}

function closeSafety() {
  safetyTarget.value = null
}

function confirmSafety() {
  const dish = safetyTarget.value
  if (!dish) return
  touched = true
  choices[dish.recipeId] = VoteChoice.NO
  hardVetoes[dish.recipeId] = true
  delete reasons[dish.recipeId]
  safetyTarget.value = null
  showToast(copy.safetyRecorded)
}

/* ------------------------------------------------------------------ *
 * Submit
 * ------------------------------------------------------------------ */

/**
 * The exact body `POST /decisions/{id}/votes` expects (contract 02 sectionE):
 * `[{ recipeId, choice, vetoType?, reason? }]`. Hard-excluded dishes are never
 * submitted — the server already excluded them.
 */
const votesToSubmit = computed(() => {
  const votes = []
  for (const dish of dishes.value) {
    if (dish.excluded) continue
    const choice = choices[dish.recipeId]
    if (!choice) continue
    if (hardVetoes[dish.recipeId]) {
      votes.push({ recipeId: dish.recipeId, choice: VoteChoice.NO, vetoType: VetoType.HARD })
      continue
    }
    if (choice === VoteChoice.NO) {
      const reason = reasons[dish.recipeId]
      votes.push(
        reason
          ? { recipeId: dish.recipeId, choice, vetoType: VetoType.SOFT, reason }
          : { recipeId: dish.recipeId, choice },
      )
      continue
    }
    votes.push({ recipeId: dish.recipeId, choice })
  }
  return votes
})

const saving = computed(() => Boolean(decision.voting))

async function saveVote() {
  if (readOnly.value || saving.value || !votesToSubmit.value.length) return
  try {
    await decision.vote(decisionId.value, votesToSubmit.value)
    touched = false
    showToast(copy.submitted)
  } catch (e) {
    if (e?.code === ErrorCode.VOTING_DEADLINE_PASSED) {
      // The server is authoritative: drop into the read-only state instead of
      // letting the member keep editing a ballot that cannot be saved.
      closedByServer.value = true
      showToast(copy.closed, true)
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

onMounted(load)
</script>

<style scoped>
/**
 * UI06 styles. Kept in the SFC because view authors may not touch
 * frontend/src/styles/**. Every colour is a tokens.css variable; the 690px /
 * 375px breakpoints and the 44px touch floor are preserved.
 */
.vote-view {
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
.state-body,
.field-error {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.subtitle {
  margin-top: var(--space-5);
}

.subtitle.closed,
.small.closed {
  color: var(--rust);
}

.card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.card.tint {
  border-color: var(--line-tint);
  background: var(--mint);
}

.row {
  display: flex;
  align-items: flex-start;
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
.left-block h3 {
  font-size: 14px;
  font-weight: 800;
}

.left-block {
  min-width: 0;
}

.left .sub,
.left-block .sub {
  margin-top: var(--space-4);
}

.progress-card {
  margin-bottom: var(--space-14);
}

.progress {
  height: 5px;
  margin-top: var(--space-10);
  border-radius: var(--radius-progress);
  background: var(--track-progress);
  overflow: hidden;
}

.progress b {
  display: block;
  height: 100%;
  border-radius: var(--radius-progress);
  background: var(--fill-progress);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
  margin-bottom: var(--space-9);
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

.vote-card {
  padding: var(--space-11);
  display: grid;
  gap: var(--space-9);
}

.vote-card.excluded {
  border-color: var(--line-warm);
  background: var(--surface-warm-card);
}

.dish-text {
  min-width: 0;
}

.photo.thumb {
  width: 48px;
  height: 48px;
  flex: 0 0 48px;
  object-fit: cover;
  border-radius: var(--radius-thumb);
  background: var(--surface-photo);
}

.voteoptions {
  display: flex;
  gap: var(--space-5);
}

.voteopt {
  display: flex;
  align-items: center;
  justify-content: center;
  flex: 1;
  min-height: var(--tap-min);
  padding: var(--space-6) var(--space-1);
  border: 1px solid var(--line);
  border-radius: var(--radius-voteopt);
  background: var(--white);
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  cursor: pointer;
}

.voteopt.selected {
  border-color: var(--line-selected);
  background: var(--lime);
  color: var(--green);
}

.voteopt.skip {
  border-color: var(--line-skip);
  background: var(--tan);
  color: var(--gold);
}

.voteopt.skip.hard {
  border-color: var(--line-warm);
  background: var(--peach);
  color: var(--rust);
}

.voteopt:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.excluded-note,
.safety-note {
  display: flex;
  align-items: center;
  gap: var(--space-5);
  color: var(--rust);
  font-size: 11px;
  font-weight: 800;
}

.reason-block {
  display: grid;
  gap: var(--space-5);
}

.fieldlabel {
  color: var(--ink);
  font-size: 11px;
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

.pill:disabled {
  opacity: 0.55;
  cursor: not-allowed;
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
}

.badge.ghost {
  background: var(--surface-ghost);
  color: var(--muted);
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

.info.warm {
  border-color: var(--line-warm);
  background: var(--peach);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-9);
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
  color: var(--white);
}

.action.full {
  width: 100%;
}

.action:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.footer-bar {
  position: sticky;
  bottom: 0;
  z-index: var(--z-footer);
  margin-top: var(--space-18);
  padding: var(--space-13) 0 var(--space-6);
  border-top: 1px solid var(--line);
  background: var(--paper);
}

.footer-bar .small {
  margin-top: var(--space-6);
  text-align: center;
}

.state-card {
  text-align: center;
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
  animation: vote-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
}

@keyframes vote-spin {
  to {
    transform: rotate(360deg);
  }
}

/* Dialog (Screen 39) */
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

.dialog-layer {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: grid;
  place-items: center;
  padding: var(--space-24);
}

.dialog {
  width: 100%;
  max-width: 420px;
  padding: var(--space-18);
  border-radius: var(--radius-dialog);
  background: var(--white);
  box-shadow: 0 20px 70px var(--shadow-dialog);
}

.dialog-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-11);
}

.iconbox {
  display: grid;
  place-items: center;
  width: 43px;
  height: 43px;
  border-radius: var(--radius-dialog-iconbox);
  background: var(--mint);
  color: var(--green);
  font-size: 20px;
}

.iconbox.warm {
  background: var(--peach);
  color: var(--rust);
}

.close {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  min-width: var(--tap-min);
  min-height: var(--tap-min);
  position: relative;
  border: 1px solid var(--line-check);
  border-radius: var(--radius-full);
  background: var(--white);
  color: var(--ink);
  cursor: pointer;
}

.close::after {
  content: '';
  position: absolute;
  inset: calc((var(--tap-min) - 38px) / -2);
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

.dialog-actions {
  display: flex;
  gap: var(--space-9);
}

.dialog-actions > * {
  flex: 1;
}

.dialog-actions > *:last-child {
  flex: 1.6;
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

  .voteoptions {
    gap: var(--space-4);
  }

  .action {
    min-width: var(--tap-min);
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .vote-card {
    padding: var(--space-10);
  }

  .voteopt {
    font-size: 10px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
