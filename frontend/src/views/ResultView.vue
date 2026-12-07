<!--
  UI07 - Dinner results (route `/menu/result/:decisionId`, requirements E07-E10).

  VISUAL SOURCES
    Screen 40   Vote results and confirmation .. heading, suggested dish, other dishes
    Screen 41   No votes before the deadline ... "No votes yet" + "0 of 3 voted" + restart
    Screen 42   All candidates excluded ........ "No eligible dishes" + "Choose new dishes"
    Screen 43   Confirm menu dialog ............ "Confirm this dinner?" / "Confirm dinner"
    Screen 111  Two dishes are tied ............ the same list, without a tie-break action

  HARD RULES BAKED INTO THIS FILE
    1. `avgScore` IS A SCORE, NOT A PERCENTAGE. The backend sends the raw average of
       WANT(+2) / OKAY(+1) / NO(-1) on a -1..+2 scale, already rounded HALF_UP to two
       decimals (contract 01 section2.8). It is rendered as `1.50` / `-1.00` and is
       NEVER multiplied by 100, normalised to 0-100 or suffixed with '%'
       (contract 12 section7.1).
    2. The consensus badge is the SERVER's `consensus` enum. This file never tests an
       avgScore threshold, never counts votes to decide a level, and never re-sorts
       the items - the array order is the server's ranking (iron rule 4).
    3. `requiredParticipants` is read from the payload, never recomputed as
       `ceil(memberCount / 2)` (contract 01 section2.8, ruling E-e).
    4. `familyId` is never sent (iron rule 3). Confirm/Restart are ADMIN-only and are
       simply absent for a MEMBER; the backend still enforces 40302 (contract 05
       section8).
    5. Every user-facing string is English; colours are CSS tokens only; the 690px /
       375px breakpoints and the 44px touch floor are preserved.

  CONFIRM BODY
    `POST /decisions/{id}/confirm` is called WITHOUT `recipeIds`. Contract v1.9.0
    ruling E-c makes the field optional and falls back to the server's own
    `suggestMenu(results)`. Sending a client-chosen list would mean re-implementing
    the HIGH_CONSENSUS / DISPATCHED selection rule here, which iron rule 4 forbids.

  WHY THE EXCLUDED ROWS CARRY NO SCORE
    Contract 01 section2.8 pins `avgScore: 0.00` for `EXCLUDED_HARD` items, and
    04 section7 continues BEFORE the average is computed — an excluded dish has no
    score at all. That 0.00 exists so the client's sort never meets null/omitted
    (a pointer-safety rule, per 04 section7 constraint 2), NOT because the UI should
    print "0" next to an allergy exclusion. Printing it would read as "everybody
    hated this dish", which is the opposite of the truth. So an excluded row shows
    its server `excludeReason` and no number. (Ruling by the contract owner.)

  COPY SCOPE
    The `copy` object below is screen-local on purpose (the same pattern
    `RecommendView.vue` established). These strings are PENDING MIGRATION to
    `frontend/src/i18n/en.js`, which belongs to FE-0 and is outside this module's
    write scope; when FE-0 lands the `result` branch, delete the duplicates here and
    point the template at `t.result.*`.

  API / STORE SCOPE
    Calls the existing `stores/decision.js` (loadProgress / loadResults / confirm /
    restart). No API, store, i18n or style file was modified.
-->

<template>
  <AppShell>
    <div class="result-view">
      <!-- ================================================================== *
       * Heading - Screen 40 / 41 / 42
       * ================================================================== -->
      <div class="heading">
        <div class="eyebrow">
          <AppIcon name="check-circle" />
          {{ copy.eyebrow }}
        </div>
        <h1>{{ headingTitle }}</h1>
        <p class="subtitle">{{ headingSubline }}</p>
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
            <div class="skeleton-bar" :style="{ width: `${44 + n * 6}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- ================================================================== *
       * Fatal error - ApiError's English message + Retry
       * ================================================================== -->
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

      <!-- ================================================================== *
       * Quorum never reached - the lazy settle answered 40903 (contract E-b).
       * This is a decision STATE, so the restart path must stay reachable.
       * ================================================================== -->
      <template v-else-if="phase === 'quorum-blocked'">
        <!-- No numbers here on purpose: `/results` failed, so `requiredParticipants`
             is not in hand and inventing a threshold locally is forbidden. The
             vote tally that IS available comes from `/progress`. -->
        <div class="notice" role="alert">
          <AppIcon name="warning-circle" />
          <span>{{ votesLine }}</span>
        </div>
        <div class="card state-card">
          <h3>{{ copy.quorumTitle }}</h3>
          <p class="sub">{{ copy.quorumBlockedHint }}</p>
        </div>
        <div v-if="isAdmin" class="footer-bar">
          <button type="button" class="action full" :disabled="restarting" @click="restartVote">
            <span v-if="restarting" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="arrow-clockwise" />
            {{ copy.restart }}
          </button>
        </div>
      </template>

      <!-- ================================================================== *
       * Screen 42 - every candidate excluded (or a 40904 from confirm)
       * ================================================================== -->
      <template v-else-if="allExcluded">
        <div class="info warm">
          <AppIcon name="warning-circle" />
          <span>{{ copy.allExcludedHint }}</span>
        </div>
        <div class="section-head">
          <h2>{{ copy.excludedTitle }}</h2>
        </div>
        <div class="card list">
          <div v-for="item in excludedItems" :key="item.recipeId" class="lineitem row">
            <div class="left">
              <span class="iconbox warm">
                <AppIcon name="warning-circle" />
              </span>
              <div>
                <h3>{{ nameOf(item.recipeId) }}</h3>
                <!-- Deliberately NO score here: `avgScore: 0.00` on an excluded item
                     is the contract's null-safety placeholder for sorting, not a
                     real average (04 section7 continues before scoring). Showing it
                     would read as "everybody hated it". The reason is the truth. -->
                <p class="sub">{{ item.excludeReason || copy.excludedNoReason }}</p>
              </div>
            </div>
            <span class="badge warm">{{ consensusLabel(item) }}</span>
          </div>
        </div>
        <div class="footer-bar">
          <RouterLink class="action full" to="/menu/plan">
            <AppIcon name="arrow-right" />
            {{ copy.chooseNewDishes }}
          </RouterLink>
        </div>
      </template>

      <!-- ================================================================== *
       * Screen 41 - nobody voted
       * ================================================================== -->
      <template v-else-if="noVotes">
        <div class="empty-art center">
          <AppIcon name="clock" />
        </div>
        <div class="card state-card">
          <h3>{{ copy.noVotesYet }}</h3>
          <p class="sub">{{ votesLine }}</p>
        </div>
        <div class="info">
          <AppIcon name="clock" />
          <span>{{ copy.noVotesHint }}</span>
        </div>
        <div v-if="isAdmin" class="footer-bar">
          <button type="button" class="action full" :disabled="restarting" @click="restartVote">
            <span v-if="restarting" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="arrow-clockwise" />
            {{ copy.restart }}
          </button>
        </div>
      </template>

      <!-- ================================================================== *
       * Ready - Screen 40
       * ================================================================== -->
      <template v-else>
        <div v-if="!quorumMet" class="notice" role="alert">
          <AppIcon name="warning-circle" />
          <span>{{ quorumLine }}</span>
        </div>

        <!-- Suggested dish: the first item the server did not exclude, in the
             server's own order. Display only - no re-ranking happens here. -->
        <div v-if="topItem" class="card hero-card">
          <div class="row">
            <div class="left">
              <img v-if="imageOf(topItem.recipeId)" class="photo thumb" :src="imageOf(topItem.recipeId)" :alt="nameOf(topItem.recipeId)" />
              <div class="dish-text">
                <h3>{{ nameOf(topItem.recipeId) }}</h3>
                <p class="sub">{{ distributionLine(topItem) }}</p>
              </div>
            </div>
            <span class="badge" :class="badgeVariant(topItem)">{{ consensusLabel(topItem) }}</span>
          </div>
          <p class="score-line">
            <span class="score-label">{{ copy.avgScore }}</span>
            <b class="score-value">{{ scoreText(topItem) }}</b>
          </p>
        </div>

        <div class="section-head">
          <h2>{{ copy.otherDishes }}</h2>
          <span class="small">{{ votesLine }}</span>
        </div>
        <div class="stack">
          <div v-for="item in otherItems" :key="item.recipeId" class="card row dish-card">
            <div class="left">
              <img v-if="imageOf(item.recipeId)" class="photo thumb" :src="imageOf(item.recipeId)" :alt="nameOf(item.recipeId)" />
              <div class="dish-text">
                <h3>{{ nameOf(item.recipeId) }}</h3>
                <p class="sub">{{ distributionLine(item) }}</p>
              </div>
            </div>
            <div class="right-block">
              <span class="badge" :class="badgeVariant(item)">{{ consensusLabel(item) }}</span>
              <b class="score-value small-score">{{ scoreText(item) }}</b>
            </div>
          </div>
        </div>

        <!-- Excluded dishes block -->
        <template v-if="excludedItems.length">
          <div class="section-head">
            <h2>{{ copy.excludedTitle }}</h2>
          </div>
          <div class="card list">
            <div v-for="item in excludedItems" :key="item.recipeId" class="lineitem row">
              <div class="left">
                <span class="iconbox warm">
                  <AppIcon name="warning-circle" />
                </span>
                <div>
                  <h3>{{ nameOf(item.recipeId) }}</h3>
                  <p class="sub">{{ item.excludeReason || copy.excludedNoReason }}</p>
                </div>
              </div>
              <span class="badge warm">{{ consensusLabel(item) }}</span>
            </div>
          </div>
        </template>

        <div class="info">
          <AppIcon name="clock" />
          <span>{{ copy.onlySubmitted }}</span>
        </div>

        <!-- ADMIN actions. A MEMBER sees neither button (contract 05 section8). -->
        <div v-if="isAdmin" class="footer-bar">
          <button
            type="button"
            class="action full"
            :disabled="!canConfirm || confirming"
            @click="openConfirm"
          >
            <span v-if="confirming" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="check" />
            {{ copy.confirmDinner }}
          </button>
          <button type="button" class="action outline full" :disabled="restarting" @click="restartVote">
            <span v-if="restarting" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="arrow-clockwise" />
            {{ copy.restart }}
          </button>
          <p class="small">{{ copy.confirmHint }}</p>
        </div>
      </template>

      <!-- ================================================================== *
       * Screen 43 - confirm dialog
       * ================================================================== -->
      <div v-if="confirmOpen" class="overlay">
        <div class="sheetoverlay" @click="closeConfirm"></div>
        <div class="dialog-layer">
          <div
            class="dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="confirm-title"
            aria-describedby="confirm-body"
          >
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="calendar-check" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeConfirm">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="confirm-title">{{ copy.confirmTitle }}</h2>
              <p id="confirm-body">{{ cycleLine }}</p>
            </div>
            <div class="stack">
              <div v-if="topItem" class="card row dish-card">
                <div class="left">
                  <img v-if="imageOf(topItem.recipeId)" class="photo thumb" :src="imageOf(topItem.recipeId)" :alt="nameOf(topItem.recipeId)" />
                  <div class="dish-text">
                    <h3>{{ nameOf(topItem.recipeId) }}</h3>
                    <p class="sub">{{ distributionLine(topItem) }}</p>
                  </div>
                </div>
                <span class="badge" :class="badgeVariant(topItem)">{{ consensusLabel(topItem) }}</span>
              </div>
              <div class="info">
                <AppIcon name="basket" />
                <span>{{ copy.confirmInfo }}</span>
              </div>
              <div class="dialog-actions">
                <button type="button" class="action outline" :disabled="confirming" @click="closeConfirm">
                  {{ copy.back }}
                </button>
                <button type="button" class="action" :disabled="confirming" @click="confirmDinner">
                  <span v-if="confirming" class="spinner" aria-hidden="true"></span>
                  {{ copy.confirmDinner }}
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
 * UI07 logic. The decision store owns the results payload and the two admin
 * actions; this view only formats what the server computed.
 */

import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { t, format, enumLabels } from '../i18n/en.js'
import { ConsensusLevel, VoteChoice } from '../constants/enums.js'
import { ErrorCode } from '../constants/errorCodes.js'
import { useAuthStore } from '../stores/auth.js'
import { useDecisionStore } from '../stores/decision.js'
import { useRecommendStore } from '../stores/recommend.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

const copy = {
  ...t.result,
  close: t.common.close,
  retry: t.common.retry,
  back: t.common.back,
  eyebrow: 'Voting closed',
  title: 'Dinner results',
  loading: 'Loading the results...',
  failedTitle: "Couldn't load the results",
  genericError: t.error.generic,
  avgScore: t.result.avgScore,
  otherDishes: 'Other dishes',
  excludedNoReason: 'Dietary restriction',
  excludedHint: 'Safety exclusions stay in place for this group of diners.',
  allExcludedHint: 'All candidates received a safety veto.',
  noVotesYet: 'No votes yet',
  noVotesHint: 'The deadline passed before anyone voted.',
  quorumTitle: 'Not enough members voted',
  quorumBlockedHint: 'Restart the vote or share it again to reach the quorum.',
  chooseNewDishes: 'Choose new dishes',
  confirmDinner: 'Confirm dinner',
  confirmTitle: 'Confirm this dinner?',
  confirmInfo: 'This adds dinner to the menu and creates the shopping list.',
  confirmHint: 'Confirming creates the shopping list.',
  onlySubmitted: 'Only submitted votes count toward the result.',
  restart: 'Restart',
  wantCount: '{count} want it',
  okayCount: '{count} okay',
  noCount: '{count} not for me',
  noVotesYetShort: 'Not voted yet',
  voteLine: '{voted} of {total} voted',
  quorumLine: t.result.quorumNotMet,
  confirmedToast: 'Dinner confirmed',
  restartedToast: 'Voting restarted',
  noEligible: 'No eligible dishes',
  unknownDish: 'Dish',
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const decision = useDecisionStore()
const recommend = useRecommendStore()

const decisionId = computed(() => String(route.params.decisionId ?? ''))
const isAdmin = computed(() => auth.isAdmin)

/* ------------------------------------------------------------------ *
 * Load
 * ------------------------------------------------------------------ */

const loading = ref(false)
const loadError = ref(null)
/** Set when `confirm` answers 40904 - every candidate is excluded. */
const noEligibleFromServer = ref(false)
/**
 * Set when the results read answers 40903 (contract v1.9.0 E-b lazy settle).
 * The decision exists but never reached its quorum; Screen 40 + restart is the
 * right rendering, not an error page.
 */
const quorumBlockedLocal = ref(false)

const results = computed(() => decision.results)

const items = computed(() => results.value?.items ?? [])

/**
 * The error this screen has to explain.
 *
 * `load()` records one locally, but the SAME class of failure can also be sitting
 * in `decision.error` — the store's own slot, written by any of its actions. Both
 * are consulted so the state is reachable on a reload (where a previous request
 * already failed) and not only while `load()` is on the stack.
 */
const failure = computed(() => {
  if (loadError.value) return loadError.value
  if (results.value) return null
  return decision.error ?? null
})

/** 40903 from the lazy settle: a state of the decision, not a broken page. */
const quorumBlocked = computed(
  () => quorumBlockedLocal.value || failure.value?.code === ErrorCode.INSUFFICIENT_PARTICIPANTS,
)

async function load() {
  const id = decisionId.value
  if (!id) {
    loadError.value = { message: copy.genericError }
    return
  }

  loading.value = true
  loadError.value = null
  noEligibleFromServer.value = false
  decision.results = null
  decision.progress = null

  try {
    await decision.loadResults(id)
  } catch (e) {
    if (e?.code === ErrorCode.NO_VALID_CANDIDATES) {
      // Contract 02 sectionE: `results` is a read and never reports 40904, but a
      // `confirm` attempt can. Screen 42 is the honest answer either way.
      noEligibleFromServer.value = true
    } else if (e?.code === ErrorCode.INSUFFICIENT_PARTICIPANTS) {
      // The lazy settle inside the read reports 40903 (contract v1.9.0 E-b) when
      // the quorum was never met. That is a STATE of this decision, not a broken
      // page: contract 04 section8 allows the ADMIN to restart it. A fatal error
      // screen would hide the only recovery action, so this gets its own branch.
      quorumBlockedLocal.value = true
    } else {
      loadError.value = e
    }
  } finally {
    loading.value = false
  }

  // `memberCount` for the "0 of 3 voted" line lives on /progress, not on results.
  try {
    await decision.loadProgress(id)
  } catch {
    // Cosmetic only: without it the line falls back to the results payload.
  }
}

/* ------------------------------------------------------------------ *
 * Derived display state
 * ------------------------------------------------------------------ */

const excludedItems = computed(() =>
  items.value.filter((item) => item.consensus === ConsensusLevel.EXCLUDED_HARD),
)

const eligibleItems = computed(() =>
  items.value.filter((item) => item.consensus !== ConsensusLevel.EXCLUDED_HARD),
)

const participantCount = computed(() => Number(results.value?.participantCount ?? 0))
const memberCount = computed(() => {
  const fromProgress = Number(decision.progress?.memberCount ?? 0)
  if (fromProgress) return fromProgress
  // results has no memberCount; the quorum floor is the closest server number,
  // and it must never be replaced by a locally computed ceil(n / 2).
  return Number(results.value?.requiredParticipants ?? 0)
})

const votesLine = computed(() => {
  if (!memberCount.value) return ''
  return format(copy.voteLine, { voted: participantCount.value, total: memberCount.value })
})

/** Verbatim contract threshold line - both numbers come from the server. */
const quorumLine = computed(() =>
  format(copy.quorumLine, {
    voted: participantCount.value,
    required: Number(results.value?.requiredParticipants ?? 0),
  }),
)

const quorumMet = computed(() => results.value?.quorumMet !== false)

const noVotes = computed(() => participantCount.value === 0)

const allExcluded = computed(
  () =>
    noEligibleFromServer.value ||
    (items.value.length > 0 && eligibleItems.value.length === 0) ||
    (items.value.length === 0 && !failure.value && results.value !== null),
)

const phase = computed(() => {
  if (loading.value || decision.loading) return 'loading'
  // A 40903 from the lazy settle is a decision STATE (quorum never reached), not a
  // broken page - it must render the restart path rather than a retry screen.
  if (quorumBlocked.value && !results.value) return 'quorum-blocked'
  if (failure.value && !results.value) return 'error'
  if (!results.value) return 'error'
  return 'ready'
})

const errorMessage = computed(() => {
  const message = failure.value?.message
  return message ? String(message) : copy.genericError
})

/**
 * The headline dish: first non-excluded item in the SERVER's order. No sorting,
 * no threshold test - just reading the payload's own ordering (iron rule 4).
 */
const topItem = computed(() => eligibleItems.value[0] ?? null)
const otherItems = computed(() => eligibleItems.value.slice(1))

const canConfirm = computed(
  () => quorumMet.value && !allExcluded.value && eligibleItems.value.length > 0,
)

/* ------------------------------------------------------------------ *
 * Names / images (presentation only)
 * ------------------------------------------------------------------ */

const candidateById = computed(() => {
  const map = {}
  for (const candidate of recommend.candidates ?? []) map[candidate.recipeId] = candidate
  return map
})

function nameOf(recipeId) {
  const candidate = candidateById.value[recipeId]
  return candidate?.name || copy.unknownDish
}

function imageOf(recipeId) {
  return candidateById.value[recipeId]?.imageUrl || ''
}

/** The server's own classification, translated - never derived from avgScore. */
function consensusLabel(item) {
  return enumLabels.consensus[item?.consensus] || ''
}

function badgeVariant(item) {
  switch (item?.consensus) {
    case ConsensusLevel.HIGH_CONSENSUS:
      return 'strong'
    case ConsensusLevel.DISPUTED:
      return 'soft'
    case ConsensusLevel.NOT_RECOMMENDED:
      return 'ghost'
    case ConsensusLevel.EXCLUDED_HARD:
      return 'warm'
    default:
      return ''
  }
}

/**
 * `avgScore` is a SCORE on the -1..+2 scale, already rounded by the server.
 * Two decimals are added for alignment only; it is never turned into a percent
 * and never multiplied (contract 12 section7.1).
 */
function scoreText(item) {
  const value = item?.avgScore
  if (value === null || value === undefined || value === '') return '-'
  const number = Number(value)
  if (!Number.isFinite(number)) return '-'
  return number.toFixed(2)
}

/** WANT / OKAY / NO counts straight out of `votes[]` (no consensus maths). */
function distributionLine(item) {
  const votes = item?.votes ?? []
  const want = votes.filter((vote) => vote.choice === VoteChoice.WANT).length
  const okay = votes.filter((vote) => vote.choice === VoteChoice.OKAY).length
  const no = votes.filter((vote) => vote.choice === VoteChoice.NO).length
  if (!votes.length) return copy.noVotesYetShort
  const parts = []
  if (want) parts.push(format(copy.wantCount, { count: want }))
  if (okay) parts.push(format(copy.okayCount, { count: okay }))
  if (no) parts.push(format(copy.noCount, { count: no }))
  return parts.join(' · ')
}

const cycleLine = computed(() => {
  const item = topItem.value
  return item ? nameOf(item.recipeId) : copy.noEligible
})

const headingSubline = computed(() => votesLine.value)

/**
 * The heading texts the prototype uses for the three screens (40 / 41 / 42).
 * Choosing between them is state selection, not business logic: `allExcluded`
 * and `noVotes` are both read off the server's own payload.
 */
const headingTitle = computed(() => {
  if (allExcluded.value) return copy.noEligible
  if (noVotes.value) return copy.noVotesYet
  return copy.title
})

/* ------------------------------------------------------------------ *
 * Admin actions (E09 / E10)
 * ------------------------------------------------------------------ */

const confirmOpen = ref(false)
const confirming = ref(false)
const restarting = ref(false)

function openConfirm() {
  if (!canConfirm.value || confirming.value) return
  confirmOpen.value = true
}

function closeConfirm() {
  confirmOpen.value = false
}

async function confirmDinner() {
  if (confirming.value) return
  confirming.value = true
  try {
    // No `recipeIds`: contract v1.9.0 ruling E-c makes it optional and lets the
    // server apply `suggestMenu(results)` (iron rule 4 - no local selection rule).
    const menu = await decision.confirm(decisionId.value)
    const menuId = menu?.id
    confirmOpen.value = false
    if (menuId) {
      showToast(copy.confirmedToast)
      await router.push(`/menu/detail/${menuId}`)
    } else {
      showToast(copy.confirmedToast)
    }
  } catch (e) {
    confirmOpen.value = false
    if (e?.code === ErrorCode.NO_VALID_CANDIDATES) {
      noEligibleFromServer.value = true
    } else {
      showToast(e?.message || copy.genericError, true)
    }
  } finally {
    confirming.value = false
  }
}

async function restartVote() {
  if (restarting.value) return
  restarting.value = true
  try {
    const newCycleId = await decision.restart(decisionId.value)
    showToast(copy.restartedToast)
    if (newCycleId) await router.push(`/menu/vote/${newCycleId}`)
    else await load()
  } catch (e) {
    showToast(e?.message || copy.genericError, true)
  } finally {
    restarting.value = false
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
 * UI07 styles. Kept in the SFC because view authors may not touch
 * frontend/src/styles/**. Every colour is a tokens.css variable; the 690px /
 * 375px breakpoints and the 44px touch floor are preserved.
 */
.result-view {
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
.state-body {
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

.card.list {
  padding: 0 var(--space-14);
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

.left h3 {
  font-size: 14px;
  font-weight: 800;
}

.left .sub {
  margin-top: var(--space-4);
}

.dish-text {
  min-width: 0;
}

.right-block {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: var(--space-5);
}

.hero-card {
  display: grid;
  gap: var(--space-11);
  border-color: var(--line-tint);
  background: var(--mint);
}

.dish-card {
  padding: var(--space-10) var(--space-11);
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

.photo.thumb {
  width: 48px;
  height: 48px;
  flex: 0 0 48px;
  object-fit: cover;
  border-radius: var(--radius-thumb);
  background: var(--surface-photo);
}

.score-line {
  display: flex;
  align-items: baseline;
  gap: var(--space-9);
}

.score-label {
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  text-transform: uppercase;
}

.score-value {
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: var(--font-weight-display);
  letter-spacing: var(--tracking-display);
}

.small-score {
  font-size: 17px;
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
  color: var(--green);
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

.info,
.notice {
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

.notice {
  margin: 0 0 var(--space-13);
  border-color: var(--line-warm);
  background: var(--peach);
  color: var(--rust);
}

.info.warm {
  margin: 0 0 var(--space-13);
  border-color: var(--line-warm);
  background: var(--peach);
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

.footer-bar {
  position: sticky;
  bottom: 0;
  z-index: var(--z-footer);
  display: grid;
  gap: var(--space-9);
  margin-top: var(--space-18);
  padding: var(--space-13) 0 var(--space-6);
  border-top: 1px solid var(--line);
  background: var(--paper);
}

.footer-bar .small {
  text-align: center;
}

.state-card {
  text-align: center;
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

.empty-art.center {
  margin: var(--space-13) auto var(--space-18);
}

.errorstate {
  display: grid;
  gap: var(--space-13);
  justify-items: center;
  padding: var(--space-30) 0;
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
  animation: result-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
  border-top-color: var(--green);
}

@keyframes result-spin {
  to {
    transform: rotate(360deg);
  }
}

/* Dialog (Screen 43) */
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
  max-height: 88vh;
  overflow-y: auto;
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

.dialog-top .iconbox {
  width: 43px;
  height: 43px;
  border-radius: var(--radius-dialog-iconbox);
  font-size: 20px;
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

  .action {
    min-width: var(--tap-min);
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .dish-card {
    padding: var(--space-9);
  }

  .score-value {
    font-size: 22px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
