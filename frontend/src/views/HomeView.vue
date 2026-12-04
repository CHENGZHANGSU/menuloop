<!--
  UI03 - Household home (route `/`), the four blocks B01-B04.

  REQUIREMENT (the "pages and routes" spec, UI03, lines 37-43) defines exactly four
  blocks, and this screen renders exactly those:
    B01 Current menu    dish name(s), date, meal type
    B02 Expiring soon   batch list with a remaining-days badge
    B03 To-dos          pending votes / purchases / feedback, each with a count badge
    B04 Quick actions   Add ingredient / Generate menu / Vote

  VISUAL SOURCES
    Screen 10  Household home ............ the page skeleton, "Use it first", quick actions
    Screen 14  Confirmed dinner .......... the current-menu block (kicker, dish, diners)
    Screen 77  Welcome to MenuLoop ....... the first-run variant
    Screen 67  Loading household data .... the loading skeleton
    Screen 66  Network error and retry ... the error state + Retry

  THE FOUR RULES BAKED INTO THIS FILE
  -----------------------------------
  1. THE SERVER OWNS THE NUMBERS. `todo` counters, `remainingDays` and
     `storageStatus` are rendered exactly as received (contract 12 section7, iron rule
     4). This view never counts a collection, never subtracts dates, and never
     clamps a negative `remainingDays` - an expired batch keeps its negative
     value and is flagged from `storageStatus === 'EXPIRED'`, not from a
     comparison this file performs.
  2. `quantity` IS A STRING. It is interpolated verbatim next to its unit
     (`"200"` -> "200 g"). No `parseFloat`, no `toFixed` (iron rule 5).
  3. THE COUNTDOWN USES `serverTime`. Contract v1.6.0 ruling B-b added the
     top-level field, so `stores/home.js` builds a skewed clock and this view
     only formats what that clock reports. No `Date.now()` maths lives here.
  4. EMPTY STATES USE THE CONTRACT SENTENCES VERBATIM (`05` section6):
     "No menu yet. Generate one to get started." -> /menu/recommend
     "Your fridge is empty. Add your first ingredient." -> /fridge

  The markup keeps the prototype's class names (`.heading`, `.homeline`,
  `.section-head`, `.card`, `.lineitem`, `.iconbox`, `.badge`, `.action`,
  `.empty-art`) and every Phosphor name wraps an inline SVG through `AppIcon`,
  so a later `MLCard` / `MLBadge` swap replaces elements rather than the layout.
-->

<template>
  <AppShell>
    <div class="home-view">
      <!-- ================================================================== *
       * Heading - Screen 10 "Today" + the household line
       * ================================================================== -->
      <div class="heading">
        <h1>{{ copy.today }}</h1>
      </div>

      <div class="homeline">
        <div class="small">{{ todayLabel }}</div>
        <RouterLink v-if="householdName" class="text-link" to="/family">
          <AppIcon name="house-line" />
          {{ householdName }}
        </RouterLink>
      </div>

      <!-- ================================================================== *
       * Loading - Screen 67. A real skeleton, not an empty shell.
       * ================================================================== -->
      <template v-if="status === 'loading'">
        <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
          <span class="spinner large" aria-hidden="true"></span>
          <span class="small">{{ copy.loading }}</span>
        </div>
        <div class="skeleton-stack" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-card">
            <div class="skeleton-bar" :style="{ width: `${42 + n * 4}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- ================================================================== *
       * Error - Screen 66. The backend's English message is shown when there
       * is one; Retry re-runs the same request.
       * ================================================================== -->
      <div v-else-if="status === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon name="wifi-slash" />
        </div>
        <div class="card">
          <h3>{{ copy.failedTitle }}</h3>
          <p class="sub">{{ errorMessage }}</p>
        </div>
        <button type="button" class="action" :disabled="home.loading" @click="loadDashboard">
          <span v-if="home.loading" class="spinner" aria-hidden="true"></span>
          <AppIcon v-else name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
      </div>

      <!-- ================================================================== *
       * Ready
       * ================================================================== -->
      <template v-else>
        <!-- First run - Screen 77. Shown only when the household genuinely has
             nothing yet, so it never competes with real content. -->
        <div v-if="firstRun" class="emptystate">
          <div class="empty-art">
            <AppIcon name="house-line" />
          </div>
          <div class="card">
            <h3>{{ copy.welcomeTitle }}</h3>
            <p class="sub">{{ copy.welcomeBody }}</p>
          </div>
        </div>

        <!-- ============================== B01 ============================== -->
        <div class="section-head">
          <h2>{{ copy.currentMenu }}</h2>
          <RouterLink v-if="menu" class="text-link" :to="`/menu/detail/${menu.id}`">
            {{ copy.viewMenu }}
            <AppIcon name="caret-right" />
          </RouterLink>
        </div>

        <div v-if="menu" class="card list">
          <div class="lineitem">
            <div class="left">
              <span class="iconbox">
                <AppIcon name="fork-knife" />
              </span>
              <div>
                <div class="kicker">{{ menuWhen }}</div>
                <!-- One row per meal. A confirmed menu can hold several. -->
                <h3 v-for="meal in meals" :key="meal.id" class="mealname">
                  {{ meal.recipeName }}
                </h3>
              </div>
            </div>
            <span
              v-if="meals.length === 1"
              class="badge"
              :class="meals[0].status === 'PENDING' ? 'soft' : ''"
            >
              {{ mealStatusLabel(meals[0].status) }}
            </span>
            <span v-else class="badge ghost">{{ format(copy.mealCount, { count: meals.length }) }}</span>
          </div>
          <div v-if="dinersCount > 0" class="lineitem compact">
            <div class="left">
              <span class="iconbox soft">
                <AppIcon name="users-three" />
              </span>
              <div>
                <h3>{{ dinersLabel }}</h3>
                <p class="sub">{{ copy.dinersHint }}</p>
              </div>
            </div>
          </div>
        </div>

        <!-- B01 empty - contract 05 section6, verbatim. -->
        <div v-else class="emptystate">
          <div class="card">
            <p class="emptystate-body">{{ copy.emptyMenu }}</p>
          </div>
          <RouterLink class="action" to="/menu/recommend">
            <AppIcon name="calendar-plus" />
            {{ copy.generateMenu }}
          </RouterLink>
        </div>

        <!-- Pending vote - Screen 10's "Dinner vote" card, driven by the server
             clock so the countdown cannot be gamed by a device clock. -->
        <div v-if="pendingVote" class="card tint vote-card">
          <div class="row">
            <div class="left">
              <span class="iconbox">
                <AppIcon name="check-square" />
              </span>
              <div>
                <h3>{{ voteHeading }}</h3>
                <p class="sub">{{ voteSubline }}</p>
              </div>
            </div>
            <RouterLink
              v-if="!voteClosed"
              class="action tiny"
              :to="`/menu/vote/${pendingVote.decisionId}`"
            >
              {{ pendingVote.voted ? copy.changeVote : copy.voteNow }}
            </RouterLink>
            <span v-else class="badge ghost">{{ copy.voteClosedLabel }}</span>
          </div>
        </div>

        <!-- ============================== B02 ============================== -->
        <div class="section-head">
          <h2>{{ copy.expiringSoon }}</h2>
          <RouterLink v-if="expiring.length" class="text-link" to="/fridge">
            {{ copy.viewFridge }}
            <AppIcon name="caret-right" />
          </RouterLink>
        </div>

        <div v-if="expiring.length" class="card list">
          <div
            v-for="batch in expiring"
            :key="batch.batchId"
            class="lineitem"
            :class="{ expired: isExpired(batch) }"
          >
            <div class="left">
              <span class="iconbox" :class="isExpired(batch) ? 'warm' : 'soft'">
                <AppIcon :name="isExpired(batch) ? 'warning-circle' : 'leaf'" />
              </span>
              <div>
                <h3>{{ batch.ingredientName }}</h3>
                <!-- `quantity` is a STRING and stays one: no parse, no toFixed. -->
                <p class="sub">{{ batch.quantity }} {{ batch.unit }} &middot; {{ batch.expiryDate }}</p>
              </div>
            </div>
            <span class="badge" :class="isExpired(batch) ? 'warm' : 'soft'">
              {{ expiryLabel(batch) }}
            </span>
          </div>
        </div>

        <!-- B02 empty - contract 05 section6, verbatim. -->
        <div v-else class="emptystate">
          <div class="card">
            <p class="emptystate-body">{{ copy.emptyFridge }}</p>
          </div>
          <RouterLink class="action outline" to="/fridge">
            <AppIcon name="plus" />
            {{ copy.addIngredient }}
          </RouterLink>
        </div>

        <!-- ============================== B03 ============================== -->
        <!-- Hidden on a first run only: Screen 77 is a guided welcome, and three
             zero counters over an otherwise empty page is noise. An established
             household always sees the block, zeros included, because "nothing
             left to do" is a real answer. -->
        <template v-if="!firstRun">
          <div class="section-head">
            <h2>{{ copy.todo }}</h2>
          </div>

          <p v-if="todoCount === 0" class="caught-up">{{ copy.allCaughtUp }}</p>

          <div class="card list">
            <component
              :is="entry.to ? 'RouterLink' : 'div'"
              v-for="entry in todoEntries"
              :key="entry.key"
              :to="entry.to || undefined"
              class="todolink"
            >
              <div class="left">
                <span class="iconbox" :class="entry.count > 0 ? '' : 'soft'">
                  <AppIcon :name="entry.icon" />
                </span>
                <div>
                  <h3>{{ entry.label }}</h3>
                  <p class="sub">{{ entry.hint }}</p>
                </div>
              </div>
              <span class="badge count" :class="entry.count > 0 ? '' : 'ghost'">
                {{ entry.count }}
              </span>
            </component>
          </div>
        </template>

        <!-- ============================== B04 ============================== -->
        <div class="section-head">
          <h2>{{ copy.quickActions }}</h2>
        </div>

        <div class="actions">
          <!-- Inventory writes are ADMIN-only (contract 02 sectionC); hiding the action
               for a MEMBER is a courtesy and the backend still enforces 40302. -->
          <RouterLink v-if="isAdmin" class="action outline" to="/fridge">
            <AppIcon name="plus" />
            {{ copy.addIngredient }}
          </RouterLink>
          <button v-else type="button" class="action outline" disabled :title="copy.adminOnly">
            <AppIcon name="plus" />
            {{ copy.addIngredient }}
          </button>

          <RouterLink class="action outline" to="/menu/recommend">
            <AppIcon name="calendar-plus" />
            {{ copy.generateMenu }}
          </RouterLink>

          <RouterLink v-if="voteTarget" class="action outline" :to="voteTarget">
            <AppIcon name="check-square" />
            {{ pendingVote?.voted ? copy.changeVote : copy.voteNow }}
          </RouterLink>
          <button
            v-else
            type="button"
            class="action outline"
            disabled
            :title="copy.noActiveVote"
          >
            <AppIcon name="check-square" />
            {{ copy.voteNow }}
          </button>
        </div>
      </template>
    </div>
  </AppShell>
</template>

<script setup>
/**
 * UI03 logic.
 *
 * ONE REQUEST, THREE STATES. `/home/dashboard` is a single aggregate, so the
 * whole page shares one status. That is the opposite of `/family` (three
 * independent calls, three independent states) and is correct here: every block
 * on this page comes from the same payload, so a per-block status would only
 * produce three different failure messages for one failure.
 */

import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { t, format, enumLabels } from '../i18n/en.js'
import { useAuthStore } from '../stores/auth.js'
import { useFamilyStore } from '../stores/family.js'
import { useHomeStore } from '../stores/home.js'
import { splitRemaining } from '../utils/serverClock.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

/**
 * One local alias: the template reads `copy.currentMenu`, not `t.home.*`.
 * Keys that live in other branches are merged in explicitly so the page keeps a
 * single `copy` namespace.
 */
const copy = {
  ...t.home,
  today: t.common.today,
  retry: t.common.retry,
  loading: t.home.loading,
  adminOnly: t.family.onlyAdmin,
  voteClosedLabel: t.vote.closed,
  noActiveVote: t.vote.empty,
}

const auth = useAuthStore()
const familyStore = useFamilyStore()
const home = useHomeStore()

const isAdmin = computed(() => auth.isAdmin)

/* ---------------- load state ---------------- */

/**
 * The page status is DERIVED from the store, not mirrored in a local ref.
 *
 * A local `status` would have to be re-seeded on every mount and would drift the
 * moment two things can write it (mount, retry, a failed retry). Deriving gives
 * one rule with no desync:
 *
 *   loading   -> the request is in flight (first load, or an explicit retry)
 *   error     -> it failed AND there is nothing cached to show
 *   ready     -> there is a payload
 *
 * The `error && dashboard` case deliberately resolves to `ready`: a failed
 * REFRESH must not blank a page that is already rendering real data. `load()`
 * in the store keeps the previous dashboard for exactly this reason.
 *
 * @type {import('vue').ComputedRef<'loading'|'ready'|'error'>}
 */
const status = computed(() => {
  if (home.loading) return 'loading'
  if (home.error && !home.dashboard) return 'error'
  if (home.dashboard) return 'ready'
  return 'loading'
})

const menu = computed(() => home.currentMenu)
const meals = computed(() => home.meals)
const expiring = computed(() => home.expiringIngredients)
const pendingVote = computed(() => home.pendingVote)
const firstRun = computed(() => home.isFirstRun)
const todoCount = computed(() => home.todoCount)

const errorMessage = computed(() => {
  const message = home.error?.message
  return message ? String(message) : t.error.generic
})

/**
 * How many people this menu was planned for.
 *
 * `expectedDiners` is a per-meal PRESENTATION field (contract 04 section 10:
 * diners do NOT scale the required quantities), so the maximum - never a sum -
 * is the honest headline: two dishes for three people is still dinner for three.
 * The number itself is the server's; this only picks which one to show.
 */
const dinersCount = computed(() => {
  const counts = meals.value
    .map((m) => Number(m.expectedDiners))
    .filter((n) => Number.isFinite(n) && n > 0)
  return counts.length ? Math.max(...counts) : 0
})

const dinersLabel = computed(() =>
  dinersCount.value === 1 ? copy.dinersOne : format(copy.dinersMany, { count: dinersCount.value }),
)

/* ---------------- household name ---------------- */

/**
 * Screen 10 shows the household name next to the date. `auth.user` carries no
 * name, so this reads the family store - and only falls back to a best-effort
 * `/families/current` when the store is empty (a hard refresh lands here with
 * nothing cached). A failure is silent: the name is decoration, and the screen's
 * three states must not depend on it.
 */
const householdName = computed(() => familyStore.family?.name ?? '')

async function loadHouseholdName() {
  if (familyStore.family) return
  try {
    await familyStore.loadFamily()
  } catch {
    // 40301 (not in a family) or a network blip: the guard owns that state.
  }
}

/* ---------------- display helpers (formatting only, never computation) -------- */

/** `YYYY-MM-DD` -> a Date pinned to UTC so a negative-offset zone cannot shift it. */
function parseDateOnly(value) {
  if (typeof value !== 'string') return null
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value.trim())
  if (!match) return null
  const date = new Date(Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])))
  return Number.isNaN(date.getTime()) ? null : date
}

const hasIntl = typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function'

const longDate = hasIntl
  ? new Intl.DateTimeFormat('en-US', {
      weekday: 'long',
      month: 'long',
      day: 'numeric',
      timeZone: 'UTC',
    })
  : null

const shortDate = hasIntl
  ? new Intl.DateTimeFormat('en-US', {
      weekday: 'short',
      month: 'short',
      day: 'numeric',
      timeZone: 'UTC',
    })
  : null

/**
 * The heading's date line, taken from the SERVER clock (`serverTime`), not the
 * device clock. An older payload without the field simply renders no date.
 */
const todayLabel = computed(() => {
  const iso = home.serverTime
  if (!iso) return ''
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  return longDate
    ? longDate.format(date)
    : date.toISOString().slice(0, 10)
})

/** `DINNER - Tue, Dec 2` - meal type from the enum label map, date from `targetDate`. */
const menuWhen = computed(() => {
  if (!menu.value) return ''
  const type = enumLabels.mealType[menu.value.mealType] || ''
  const date = parseDateOnly(menu.value.targetDate)
  const when = date ? (shortDate ? shortDate.format(date) : menu.value.targetDate) : ''
  // U+00B7 MIDDLE DOT, spelled as an escape so the source file stays pure ASCII
  // (contract 12 section 6.6 checks the file, not just the rendered text).
  return [type, when].filter(Boolean).join(' \u00B7 ')
})

/** @param {string|undefined} value */
function mealStatusLabel(value) {
  return enumLabels.mealStatus[value] || ''
}

/**
 * EXPIRED is decided by the server's `storageStatus`, never by this file
 * comparing a date or testing `remainingDays < 0`.
 *
 * @param {object} batch
 * @returns {boolean}
 */
function isExpired(batch) {
  return batch?.storageStatus === 'EXPIRED'
}

/**
 * Badge text for one batch. The NUMBER is the server's; this only picks which of
 * the three contract strings wraps it.
 *
 * @param {object} batch
 * @returns {string}
 */
function expiryLabel(batch) {
  if (isExpired(batch)) return copy.expired
  const days = Number(batch?.remainingDays)
  if (!Number.isFinite(days)) return ''
  if (days === 0) return copy.expiresToday
  return format(copy.expiresIn, { count: days })
}

/* ---------------- countdown (server clock, contract 05 section4) ---------------- */

/**
 * A 1 Hz tick that exists only while the screen is mounted. The store owns the
 * skew maths; this ref exists so Vue re-evaluates the computed below every
 * second. Keeping the interval in the view means a backgrounded tab cannot pin
 * a store-wide timer for the life of the app.
 */
const tick = ref(0)
let tickTimer = null

const voteRemaining = computed(() => {
  // eslint-disable-next-line no-unused-expressions -- the dependency is the point
  tick.value
  return home.voteRemainingMs()
})

const voteClosed = computed(() => {
  tick.value
  return home.voteClosed
})

/**
 * "Voting closes in 12:04" / "... in 1:02:33". Formatting only - `splitRemaining`
 * clamps an overdue value so the label can never read "-0:01".
 *
 * Contract 02 sectionB.2: `pendingVote` is present while a cycle is open even
 * after this member has voted, and `voted` distinguishes the two states. If the
 * countdown were shown unconditionally, a member who just voted would read
 * "Voting closes in 5:59:12" with no acknowledgement that their vote landed.
 */
const voteSubline = computed(() => {
  if (voteClosed.value) return copy.voteClosedLabel
  if (pendingVote.value?.voted) return copy.voteDoneHint
  const parts = splitRemaining(voteRemaining.value)
  if (!parts.valid) return copy.voteHint
  const mm = String(parts.minutes).padStart(2, '0')
  const ss = String(parts.seconds).padStart(2, '0')
  const time = parts.hours > 0 ? `${parts.hours}:${mm}:${ss}` : `${parts.minutes}:${ss}`
  return format(t.vote.deadline, { time })
})

/** Card heading: "Dinner vote" flips to "Your vote is in" once this member voted. */
const voteHeading = computed(() => (pendingVote.value?.voted ? copy.voteDone : copy.dinnerVote))

/* ---------------- B03 entries ---------------- */

/**
 * The three to-do entries. Every `count` is the server's own number; the targets
 * are the only thing chosen here.
 *
 * `pendingFeedbacks` has no per-meal id on this payload (feedback is rated per
 * meal), so it points at the confirmed menu when there is one - that is where
 * "Rate this meal" lives (contract 02 sectionF) - and at the taste history otherwise.
 * Rows with a zero count become plain text: sending someone to an empty
 * shopping list is worse than showing "0".
 */
const todoEntries = computed(() => {
  const counts = home.todo
  const vote = pendingVote.value
  const menuId = menu.value?.id

  return [
    {
      key: 'votes',
      label: copy.pendingVotes,
      hint: copy.pendingVotesHint,
      icon: 'check-square',
      count: counts.pendingVotes ?? 0,
      to: vote && !voteClosed.value ? `/menu/vote/${vote.decisionId}` : null,
    },
    {
      key: 'purchases',
      label: copy.pendingPurchases,
      hint: copy.pendingPurchasesHint,
      icon: 'basket',
      count: counts.pendingPurchases ?? 0,
      to: '/shopping',
    },
    {
      key: 'feedback',
      label: copy.pendingFeedbacks,
      hint: copy.pendingFeedbacksHint,
      icon: 'chat-circle',
      count: counts.pendingFeedbacks ?? 0,
      to: menuId ? `/menu/detail/${menuId}` : '/family/taste',
    },
  ].map((entry) => ({ ...entry, to: entry.count > 0 ? entry.to : null }))
})

/** Where the B04 "Vote" action goes, or `null` when voting is not open to us. */
const voteTarget = computed(() => {
  const vote = pendingVote.value
  if (!vote || voteClosed.value) return null
  return `/menu/vote/${vote.decisionId}`
})

/* ---------------- lifecycle ---------------- */

/**
 * Load (or retry). The store owns `loading`/`error`, so this only has to make
 * the call and swallow the rejection the store already recorded - an unhandled
 * rejection would surface as a console error on every offline visit.
 */
async function loadDashboard() {
  try {
    await home.load()
  } catch {
    // `home.error` holds the ApiError; its message is already English.
  }
}

onMounted(() => {
  loadDashboard()
  loadHouseholdName()

  if (typeof window !== 'undefined') {
    tickTimer = window.setInterval(() => {
      tick.value += 1
    }, 1000)
  }
})

onBeforeUnmount(() => {
  if (tickTimer !== null) {
    clearInterval(tickTimer)
    tickTimer = null
  }
})
</script>
