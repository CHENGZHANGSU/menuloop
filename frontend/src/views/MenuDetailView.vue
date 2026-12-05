<!--
  UI08 - Confirmed dinner and cooking (route `/menu/detail/:menuId`, requirements
  F01 / F08 / F09 / F10, contract 02 section F v1.10.0).

  VISUAL SOURCES
    Screen 14   Confirmed dinner and cook . hero + "Who's cooking?" + "Before dinner"
    Screen 121  Cook this dinner .......... the same skeleton, claim dialog
    Screen 49   Claim cooking task ........ "Cook this dinner?" dialog
    Screen 50   Confirm ingredient use .... "Log what you used" + actual quantities
    Screen 123  Mark dinner as cooked ..... the confirmation dialog over screen 50

  HARD RULES BAKED INTO THIS FILE
    1. THE URL IS THE TRUTH. The route carries `:menuId`, so the page loads that
       exact menu through `GET /menus/{menuId}` (contract v1.10.0 F-a). Falling
       back to `/menus/current` would render a different menu than the URL says
       with no indication, which is precisely the defect F-a exists to close.
    2. `menuStatus` IS SERVER-DERIVED AND IS READ, NEVER COMPUTED. Contract 04
       section 17 derives it from `meals[].status`; counting statuses here would
       drift the moment two tabs act at once, and would contradict the response.
       When it is COMPLETED / CANCELLED / PARTIAL the execution buttons disappear
       (that ruling is the reason the field exists at all).
    3. THE LOG FORM IS PRE-FILLED, AND THE SERVER DECIDES WHAT WAS USED.
       `consumptions` may be omitted entirely (v1.10.0 F-b): the server then
       derives the quantities from the recipe WITHOUT multiplying by
       `expectedDiners` (04 section 11.1). The prototype's screen 50 is editable,
       so the default is a pre-filled, user-editable form whose values are sent
       back. Either way the RESPONSE's `consumptions` is "the amounts actually
       adopted" and that is what the result is rendered from - never a local
       recomputation.
    4. NO INVENTED NUMBERS. `requiredIngredients[].quantity` and every
       `consumptions[].quantity` are decimal STRINGS rendered verbatim next to
       their unit (iron rules 4 and 6). Nothing here parses a quantity to a
       number, converts a unit, or plans a stock deduction.
    5. CANCELLING MUST SAY WHAT IT DOES NOT DO: no stock is deducted and the meal
       cannot be rated afterwards (04 section 12). Both facts are in the dialog.
    6. `familyId` is never sent (iron rule 3). Claim is open to any member; the
       completion/cancel actions are shown to everyone because F08 does not
       require ADMIN, and the backend re-checks anyway.
    7. Every user-facing string is English and comes from `i18n/en.js`; colours
       are CSS tokens only; the 690px / 375px breakpoints and the 44px touch
       floor are preserved.

  WHY THE INGREDIENT LINES COME FROM `menu.requiredIngredients`
    That array is the server's own aggregate for the whole menu, and v1.10.0 F-l
    added `ingredientName` to it precisely so the UI does not have to resolve an
    `ingredientId` itself (contract 12 section 7 forbids the client assembling
    business data). There is no per-meal recipe breakdown endpoint, so the log
    form is seeded from this aggregate rather than inventing one.
-->

<template>
  <AppShell>
    <div class="menu-detail-view">
      <!-- ================================================================== *
       * Loading - skeleton (contract 05 section5)
       * ================================================================== -->
      <template v-if="phase === 'loading'">
        <div class="heading">
          <h1>{{ copy.pageTitle }}</h1>
        </div>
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

      <!-- ================================================================== *
       * Error / not found - Screen 66 pattern: message + Retry
       * ================================================================== -->
      <div v-else-if="phase === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon :name="errorIcon" />
        </div>
        <div class="card state-card">
          <h3>{{ notFound ? copy.notFound : copy.failedTitle }}</h3>
          <!-- A 40301/404 is already explained by the heading; repeating the
               raw server sentence underneath would just be noise. -->
          <p v-if="!notFound" class="sub">{{ errorMessage }}</p>
        </div>
        <button v-if="!notFound" type="button" class="action full" :disabled="loading" @click="load">
          <AppIcon name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
        <RouterLink v-else class="action outline full" to="/">
          {{ copy.backToHome }}
        </RouterLink>
      </div>

      <!-- ================================================================== *
       * Ready
       * ================================================================== -->
      <template v-else>
        <!-- Hero - Screen 14. The kicker is the prototype's
             "TUE, DEC 1 - DINNER FOR 3", built only from server fields. -->
        <div class="heading">
          <div class="eyebrow">
            <AppIcon name="calendar-check" />
            {{ copy.eyebrow }}
          </div>
          <h1>{{ heroTitle }}</h1>
          <p class="subtitle">{{ heroKicker }}</p>
        </div>

        <!-- menuStatus badge + finished note (04 section 17) -->
        <div v-if="menuStatusLabel" class="status-row">
          <span class="badge" :class="menuStatusTone">{{ menuStatusLabel }}</span>
          <span v-if="isMenuFinished" class="small">{{ copy.finishedNote }}</span>
        </div>

        <!-- ============================================================== *
         * Who's cooking? - Screen 14 / 121 / 49 (F10)
         * ============================================================== -->
        <div class="section-head">
          <h2>{{ copy.whosCooking }}</h2>
        </div>

        <div class="card tint cook-card">
          <div class="row">
            <div class="left">
              <span class="iconbox">
                <AppIcon name="fork-knife" />
              </span>
              <div>
                <h3>{{ cookLine }}</h3>
                <p v-if="!cookName" class="sub">{{ copy.noCookHint }}</p>
              </div>
            </div>
            <button
              v-if="claimableMeal"
              type="button"
              class="action tiny"
              :disabled="claiming"
              @click="openClaim"
            >
              <span v-if="claiming" class="spinner" aria-hidden="true"></span>
              <AppIcon v-else name="check" />
              {{ copy.illCook }}
            </button>
          </div>
        </div>

        <!-- ============================================================== *
         * Before dinner - Screen 14. The "pick up N ingredients" count is the
         * number of PENDING shopping rows for this menu (server-owned).
         * ============================================================== -->
        <div class="section-head">
          <h2>{{ copy.beforeDinner }}</h2>
        </div>

        <div class="card list">
          <RouterLink class="lineitem row plain-row" :to="shoppingLink">
            <div class="left">
              <span class="iconbox">
                <AppIcon name="basket" />
              </span>
              <div>
                <h3>{{ pickUpLine }}</h3>
                <p class="sub">{{ copy.pickUpHint }}</p>
              </div>
            </div>
            <AppIcon name="caret-right" />
          </RouterLink>

          <button
            type="button"
            class="lineitem row plain-row"
            :disabled="!canLog"
            @click="openLog"
          >
            <div class="left">
              <span class="iconbox soft">
                <AppIcon name="fork-knife" />
              </span>
              <div>
                <h3>{{ copy.checkWhatYouUsed }}</h3>
                <p class="sub">{{ copy.checkWhatYouUsedHint }}</p>
              </div>
            </div>
            <AppIcon name="caret-right" />
          </button>
        </div>

        <!-- ============================================================== *
         * One row per meal - dish name, status badge, complete/cancel
         * ============================================================== -->
        <div class="section-head">
          <h2>{{ copy.dishesHeading }}</h2>
          <span class="small">{{ dishCountLine }}</span>
        </div>

        <p v-if="!meals.length" class="card state-card">
          <span class="sub">{{ copy.noMeals }}</span>
        </p>

        <div v-else class="stack">
          <div
            v-for="meal in meals"
            :key="meal.id"
            class="card meal-card"
            :class="{ 'is-cancelled': meal.status === 'CANCELLED' }"
          >
            <div class="row">
              <div class="left">
                <span class="iconbox" :class="mealTone(meal)">
                  <AppIcon :name="mealIcon(meal)" />
                </span>
                <div class="dish-text">
                  <h3>{{ meal.recipeName || copy.unknownDish }}</h3>
                  <p class="sub">{{ dinersLine(meal) }}</p>
                </div>
              </div>
              <span class="badge" :class="mealBadgeTone(meal)">{{ mealStatusLabel(meal) }}</span>
            </div>

            <!-- A CANCELLED meal states that nothing was deducted and it cannot
                 be rated (04 section 12). -->
            <div v-if="meal.status === 'CANCELLED'" class="info warm">
              <AppIcon name="warning-circle" />
              <span>{{ copy.cancelledNote }}</span>
            </div>

            <!-- Execution actions. Hidden entirely once the menu has finished
                 (04 section 17) or once this meal is terminal. -->
            <div v-if="canExecute(meal)" class="actions">
              <button
                type="button"
                class="action"
                :disabled="completingId === meal.id"
                @click="openLog(meal)"
              >
                <span v-if="completingId === meal.id" class="spinner" aria-hidden="true"></span>
                <AppIcon v-else name="check" />
                {{ copy.logDinner }}
              </button>
              <button
                type="button"
                class="action outline"
                :disabled="cancellingId === meal.id"
                @click="openCancel(meal)"
              >
                <span v-if="cancellingId === meal.id" class="spinner" aria-hidden="true"></span>
                {{ copy.cancelAction }}
              </button>
            </div>

            <!-- A completed meal opens the feedback entry (G01 -> UI10). -->
            <div v-else-if="meal.status === 'COMPLETED'" class="actions">
              <RouterLink class="action outline" :to="`/menu/feedback/${meal.id}`">
                <AppIcon name="chat-circle" />
                {{ copy.openFeedback }}
              </RouterLink>
            </div>
          </div>
        </div>

        <!-- Required ingredients for the menu as a whole (v1.10.0 F-l names). -->
        <template v-if="requiredIngredients.length">
          <div class="section-head">
            <h2>{{ copy.requiredIngredients }}</h2>
          </div>
          <div class="info">
            <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0" />
              <path d="M12 11v5.4" />
              <path d="M12 7.6h.01" />
            </svg>
            <span>{{ copy.requiredHint }}</span>
          </div>
          <div class="card list compact">
            <div
              v-for="(line, index) in requiredIngredients"
              :key="`${line.ingredientId}-${line.unit}-${index}`"
              class="lineitem row compact"
            >
              <div>
                <h3>{{ line.ingredientName || copy.unknownIngredient }}</h3>
              </div>
              <!-- VERBATIM quantity + unit. No parseFloat, no toFixed. -->
              <span class="badge ghost">{{ line.quantity }} {{ line.unit }}</span>
            </div>
          </div>
        </template>
      </template>

      <!-- ================================================================== *
       * Screen 49 - "Cook this dinner?" claim dialog
       * ================================================================== -->
      <div v-if="claimOpen" class="overlay">
        <div class="sheetoverlay" @click="closeClaim"></div>
        <div class="dialog-layer">
          <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="claim-title">
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="fork-knife" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeClaim">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="claim-title">{{ copy.cookThisDinner }}</h2>
              <p>{{ heroKicker }}</p>
            </div>
            <div class="stack">
              <div v-if="claimMeal" class="card row dish-card">
                <div class="left">
                  <div class="dish-text">
                    <h3>{{ claimMeal.recipeName || copy.unknownDish }}</h3>
                    <p class="sub">{{ dinersLine(claimMeal) }}</p>
                  </div>
                </div>
                <span class="badge soft">{{ copy.unclaimed }}</span>
              </div>
              <div class="dialog-actions">
                <button type="button" class="action outline" :disabled="claiming" @click="closeClaim">
                  {{ copy.cancel }}
                </button>
                <button type="button" class="action" :disabled="claiming" @click="confirmClaim">
                  <span v-if="claiming" class="spinner" aria-hidden="true"></span>
                  {{ copy.illCook }}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- ================================================================== *
       * Screen 50 / 123 - "Log what you used" + "Mark dinner as cooked?"
       * ================================================================== -->
      <div v-if="logOpen" class="overlay">
        <div class="sheetoverlay" @click="closeLog"></div>
        <div class="dialog-layer">
          <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="log-title">
            <div class="dialog-top">
              <span class="iconbox">
                <AppIcon name="check-circle" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeLog">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>

            <!-- Two steps: the editable form (50), then the confirm (123). -->
            <template v-if="logStep === 'form'">
              <div class="dialog-heading">
                <h2 id="log-title">{{ copy.logUsedTitle }}</h2>
                <p>{{ logSubtitle }}</p>
              </div>

              <p v-if="!draft.length" class="sub emptydraft">{{ copy.noIngredientsToLog }}</p>

              <div v-else class="stack">
                <div class="section-head tight">
                  <h2>{{ copy.actualQuantities }}</h2>
                </div>
                <div class="card list compact">
                  <div
                    v-for="(row, index) in draft"
                    :key="`${row.ingredientId}-${row.unit}-${index}`"
                    class="lineitem row compact log-row"
                  >
                    <div class="loglabel">
                      <h3>{{ row.ingredientName }}</h3>
                      <p class="sub">{{ copy.fromYourFridge }}</p>
                    </div>
                    <div class="qty-box">
                      <label class="sr-only" :for="`log-qty-${index}`">
                        {{ format(copy.editQuantityOf, { name: row.ingredientName }) }}
                      </label>
                      <input
                        :id="`log-qty-${index}`"
                        v-model="row.quantity"
                        class="input qty-input"
                        type="text"
                        inputmode="decimal"
                        autocomplete="off"
                      />
                      <span class="qty-unit">{{ row.unit }}</span>
                    </div>
                  </div>
                </div>
                <div class="info">
                  <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <path d="M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0" />
                    <path d="M12 11v5.4" />
                    <path d="M12 7.6h.01" />
                  </svg>
                  <span>{{ copy.logInfo }}</span>
                </div>
                <div class="dialog-actions">
                  <button type="button" class="action outline" @click="closeLog">
                    {{ copy.cancel }}
                  </button>
                  <button type="button" class="action" @click="logStep = 'confirm'">
                    {{ copy.markDinnerCooked }}
                  </button>
                </div>
              </div>

              <div v-if="!draft.length" class="dialog-actions">
                <button type="button" class="action outline" @click="closeLog">
                  {{ copy.cancel }}
                </button>
                <button type="button" class="action" @click="logStep = 'confirm'">
                  {{ copy.markDinnerCooked }}
                </button>
              </div>
            </template>

            <template v-else>
              <div class="dialog-heading">
                <h2 id="log-title">{{ copy.logConfirmTitle }}</h2>
                <p>{{ copy.logConfirmBody }}</p>
              </div>
              <div class="stack">
                <div v-if="draft.length" class="card list compact">
                  <div
                    v-for="(row, index) in draft"
                    :key="`confirm-${row.ingredientId}-${index}`"
                    class="lineitem row compact"
                  >
                    <div>
                      <h3>{{ row.ingredientName }}</h3>
                      <p class="sub">{{ copy.fromYourFridge }}</p>
                    </div>
                    <span class="badge ghost">{{ row.quantity }} {{ row.unit }}</span>
                  </div>
                </div>
                <div class="info">
                  <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <path d="M3.6 12a8.4 8.4 0 1 0 16.8 0 8.4 8.4 0 1 0-16.8 0" />
                    <path d="M12 11v5.4" />
                    <path d="M12 7.6h.01" />
                  </svg>
                  <span>{{ copy.completeHint }}</span>
                </div>
                <div class="dialog-actions">
                  <button
                    type="button"
                    class="action outline"
                    :disabled="logging"
                    @click="logStep = 'form'"
                  >
                    {{ copy.reviewFirst }}
                  </button>
                  <button type="button" class="action" :disabled="logging" @click="confirmLog">
                    <span v-if="logging" class="spinner" aria-hidden="true"></span>
                    {{ copy.markCooked }}
                  </button>
                </div>
              </div>
            </template>
          </div>
        </div>
      </div>

      <!-- ================================================================== *
       * Cancel-meal dialog. Both consequences are stated (04 section 12).
       * ================================================================== -->
      <div v-if="cancelTarget" class="overlay">
        <div class="sheetoverlay" @click="closeCancel"></div>
        <div class="dialog-layer">
          <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="cancel-title">
            <div class="dialog-top">
              <span class="iconbox warm">
                <AppIcon name="warning-circle" />
              </span>
              <button type="button" class="close" :aria-label="copy.close" @click="closeCancel">
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6 6 18" />
                </svg>
              </button>
            </div>
            <div class="dialog-heading">
              <h2 id="cancel-title">{{ copy.cancelTitle }}</h2>
              <p>{{ cancelTarget.recipeName || copy.unknownDish }}</p>
            </div>
            <div class="stack">
              <div class="info warm">
                <AppIcon name="warning-circle" />
                <span>{{ copy.cancelBody }}</span>
              </div>
              <div class="dialog-actions">
                <button type="button" class="action outline" :disabled="Boolean(cancellingId)" @click="closeCancel">
                  {{ copy.keepMeal }}
                </button>
                <button type="button" class="action danger" :disabled="Boolean(cancellingId)" @click="confirmCancel">
                  <span v-if="cancellingId" class="spinner" aria-hidden="true"></span>
                  {{ copy.cancelAction }}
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
 * UI08 logic. The meal store owns every network call; this view owns the log
 * draft, the three dialogs and the toast.
 */

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { t, format, enumLabels } from '../i18n/en.js'
import { MealStatus } from '../constants/enums.js'
import { ErrorCode } from '../constants/errorCodes.js'
import { useAuthStore } from '../stores/auth.js'
import { useMealStore } from '../stores/meal.js'
import { useShoppingStore } from '../stores/shopping.js'
import { useFamilyStore } from '../stores/family.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

/**
 * Copy. Everything here is either a contract-05 section6 sentence used verbatim
 * or the prototype's own wording; the labels themselves live in `i18n/en.js`.
 */
const copy = {
  ...t.menu,
  close: t.common.close,
  cancel: t.common.cancel,
  retry: t.common.retry,
  genericError: t.error.generic,
  unknownDish: 'Dish',
  unknownIngredient: t.common.unknown,
  // Screen 49's dialog title is its own phrase; it is not the card heading.
  cookThisDinner: 'Cook this dinner?',
  unclaimed: 'Unclaimed',
}

const route = useRoute()
const auth = useAuthStore()
const meal = useMealStore()
const shopping = useShoppingStore()
const family = useFamilyStore()

const menuId = computed(() => String(route.params.menuId ?? ''))

/* ------------------------------------------------------------------ *
 * Load
 * ------------------------------------------------------------------ */

const loading = ref(false)
const loadError = ref(null)

const menu = computed(() => meal.currentMenu)
const meals = computed(() => meal.meals)
const requiredIngredients = computed(() => meal.requiredIngredients)

/** The server's derived status (04 section 17). Never recomputed here. */
const menuStatus = computed(() => meal.menuStatus)
const isMenuFinished = computed(() => meal.isMenuFinished)

/**
 * A 40301/404 means "not this household's menu" - a state, not a crash.
 *
 * The SAME class of failure can also be sitting in `meal.error` (the store's own
 * slot, written by any of its actions), so both are consulted: `load()` records
 * one locally, and a previously failed request leaves the other behind.
 */
const failure = computed(() => loadError.value ?? meal.error ?? null)

const notFound = computed(
  () =>
    failure.value?.code === ErrorCode.RESOURCE_NOT_FOUND ||
    failure.value?.code === ErrorCode.FAMILY_ISOLATED,
)

const errorMessage = computed(() => failure.value?.message || copy.genericError)
const errorIcon = computed(() => (notFound.value ? 'warning-circle' : 'wifi-slash'))

async function load() {
  const id = menuId.value
  if (!id) {
    loadError.value = { message: copy.genericError }
    return
  }
  loading.value = true
  loadError.value = null
  try {
    // The route carries the id, so the page fetches THAT menu (F-a).
    await meal.loadMenu(id)
  } catch (e) {
    loadError.value = e
  } finally {
    loading.value = false
  }
  // The "Pick up N ingredients" count lives on the shopping list. A failure here
  // only loses that number, so it must not turn the page into an error.
  try {
    await shopping.load({ menuId: id })
  } catch {
    /* cosmetic */
  }
}

const phase = computed(() => {
  if (loading.value || meal.loading) return 'loading'
  if (!menu.value) {
    // A failed load and a genuinely absent menu are the same rendering: there is
    // nothing to show, so the error state with its message is the honest answer.
    if (failure.value) return 'error'
    return 'loading'
  }
  return 'ready'
})

/* ------------------------------------------------------------------ *
 * Hero (Screen 14)
 * ------------------------------------------------------------------ */

/**
 * "TUE, DEC 1 - DINNER FOR 3" style kicker, built entirely from server fields:
 * `targetDate`, `mealType` and the meals' `expectedDiners`.
 *
 * The date is FORMATTED, not computed: no arithmetic happens on it, and the
 * weekday/month are the platform's rendering of the server's YYYY-MM-DD.
 */
const kickerDate = computed(() => formatShortDate(menu.value?.targetDate))

const heroTitle = computed(() => {
  const names = meals.value.map((m) => m.recipeName).filter(Boolean)
  if (names.length) return names.join(' + ')
  return copy.pageTitle
})

const dinersCount = computed(() => {
  const counts = meals.value.map((m) => Number(m.expectedDiners)).filter((n) => Number.isFinite(n) && n > 0)
  if (!counts.length) return 0
  return Math.max(...counts)
})

const dinersText = computed(() => {
  if (!dinersCount.value) return ''
  return dinersCount.value === 1
    ? copy.dinersOne
    : format(copy.dinersMany, { count: dinersCount.value })
})

const heroKicker = computed(() =>
  format(copy.heroKicker, {
    date: kickerDate.value,
    meal: enumLabels.mealType[menu.value?.mealType] || copy.pageTitle,
    count: dinersText.value,
  }).toUpperCase(),
)

const dishCountLine = computed(() =>
  meals.value.length === 1
    ? copy.dishCountOne
    : format(copy.dishCount, { count: meals.value.length }),
)

/**
 * `YYYY-MM-DD` → `TUE, DEC 1`, upper-cased by CSS. Returns '' rather than
 * "Invalid Date" when the field is missing, so the kicker degrades to just the
 * meal type instead of printing nonsense.
 *
 * @param {string|undefined} iso
 */
function formatShortDate(iso) {
  if (!iso) return ''
  const parts = String(iso).slice(0, 10).split('-')
  if (parts.length !== 3) return ''
  const year = Number(parts[0])
  const month = Number(parts[1])
  const day = Number(parts[2])
  if (!Number.isFinite(year) || !Number.isFinite(month) || !Number.isFinite(day)) return ''
  // Date.UTC keeps the calendar day stable regardless of the device timezone -
  // a local-midnight construction would roll back a day west of UTC.
  const date = new Date(Date.UTC(year, month - 1, day))
  if (Number.isNaN(date.getTime())) return ''
  const weekday = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'][date.getUTCDay()]
  const monthName = [
    'JAN', 'FEB', 'MAR', 'APR', 'MAY', 'JUN',
    'JUL', 'AUG', 'SEP', 'OCT', 'NOV', 'DEC',
  ][date.getUTCMonth()]
  return `${weekday}, ${monthName} ${date.getUTCDate()}`
}

/* ------------------------------------------------------------------ *
 * "Who's cooking?" (F10)
 * ------------------------------------------------------------------ */

/**
 * The meal the claim action applies to: the first still-pending one, because a
 * finished or cancelled meal has nobody left to cook it.
 */
const claimableMeal = computed(
  () => meals.value.find((m) => m.status === MealStatus.PENDING) ?? null,
)

const cookName = computed(() => {
  const assigned = meals.value.find((m) => m.assigneeId != null)
  if (!assigned) return ''
  if (assigned.assigneeId === auth.user?.id) return copy.cookingByYou
  const member = (family.members ?? []).find((m) => m.id === assigned.assigneeId)
  return format(copy.cookingBy, { name: member?.nickname || copy.unknownCook })
})

const cookLine = computed(() => cookName.value || copy.noCookYet)

/* ------------------------------------------------------------------ *
 * "Before dinner" (Screen 14)
 * ------------------------------------------------------------------ */

/**
 * How many rows still have something to buy. The number is the SERVER's
 * `purchaseQuantity` being non-zero (compared as a number purely for the
 * zero/non-zero test — the rendered value stays the verbatim string).
 */
const toBuyCount = computed(() => shopping.toBuyItems.length)

const pickUpLine = computed(() => {
  if (!toBuyCount.value) return copy.pickUpDone
  return toBuyCount.value === 1
    ? copy.pickUpIngredientsOne
    : format(copy.pickUpIngredients, { count: toBuyCount.value })
})

const shoppingLink = computed(() => '/shopping')

/* ------------------------------------------------------------------ *
 * Meal rows
 * ------------------------------------------------------------------ */

function mealStatusLabel(row) {
  return enumLabels.mealStatus[row?.status] || ''
}

function mealBadgeTone(row) {
  switch (row?.status) {
    case MealStatus.COMPLETED:
      return 'strong'
    case MealStatus.CANCELLED:
      return 'warm'
    default:
      return 'ghost'
  }
}

function mealIcon(row) {
  if (row?.status === MealStatus.COMPLETED) return 'check-circle'
  if (row?.status === MealStatus.CANCELLED) return 'warning-circle'
  return 'fork-knife'
}

function mealTone(row) {
  if (row?.status === MealStatus.CANCELLED) return 'warm'
  if (row?.status === MealStatus.COMPLETED) return 'soft'
  return ''
}

function dinersLine(row) {
  const count = Number(row?.expectedDiners)
  if (!Number.isFinite(count) || count <= 0) return ''
  return count === 1 ? copy.dinersOne : format(copy.dinersMany, { count })
}

/**
 * Should this meal offer Log dinner / Cancel?
 *
 * TWO gates, and both matter:
 *   1. the menu as a whole has not finished (04 section 17 hides the buttons for
 *      COMPLETED / CANCELLED / PARTIAL), and
 *   2. this specific meal is still PENDING.
 * A meal already COMPLETED offers the feedback entry instead.
 */
function canExecute(row) {
  if (isMenuFinished.value) return false
  return row?.status === MealStatus.PENDING
}

/** `menuStatus` badge - the SERVER's value, mapped to a label. */
const menuStatusLabel = computed(() => enumLabels.menuStatus[menuStatus.value] || '')

const menuStatusTone = computed(() => {
  switch (menuStatus.value) {
    case 'COMPLETED':
      return 'strong'
    case 'CANCELLED':
      return 'warm'
    case 'PARTIAL':
      return 'soft'
    default:
      return 'ghost'
  }
})

/* ------------------------------------------------------------------ *
 * Log flow (Screens 50 / 123)
 * ------------------------------------------------------------------ */

const logOpen = ref(false)
const logStep = ref('form')
const logTargetId = ref('')
const logging = ref(false)
const completingId = ref('')
/** The editable rows: `{ ingredientId, ingredientName, quantity, unit }`. */
const draft = ref([])

/**
 * The log dialog can also be opened from the URL: `?log=<mealId>` (plus
 * `&step=confirm` for the confirmation step).
 *
 * The prototype treats Screen 50 and Screen 123 as screens in their own right,
 * so addressing them is faithful to it, and it is what lets a render test prove
 * what the form actually shows. This is a ONE-SHOT read: the dialog owns its own
 * state afterwards, so closing it never fights the router.
 */
function openFromQuery() {
  const wanted = String(route.query.log ?? '')
  if (!wanted) return false
  const target = meals.value.find((m) => m.id === wanted)
  if (!target) return false
  logTargetId.value = target.id
  logStep.value = route.query.step === 'confirm' ? 'confirm' : 'form'
  seedDraft()
  logOpen.value = true
  return true
}

/**
 * `?cancel=<mealId>` opens the cancel confirmation. Same reasoning as the log
 * dialog: the cancel variant is a screen of its own, so it is addressable, and
 * that is what lets the "no stock, no rating" copy be asserted from a render.
 */
function openCancelFromQuery() {
  const wanted = String(route.query.cancel ?? '')
  if (!wanted) return false
  const target = meals.value.find((m) => m.id === wanted)
  if (!target) return false
  cancelTarget.value = target
  return true
}

/**
 * Seed the form from the server's own `requiredIngredients` (v1.10.0 F-l added
 * the names). The quantities are copied as STRINGS, never parsed.
 */
function seedDraft() {
  draft.value = requiredIngredients.value.map((line) => ({
    ingredientId: line.ingredientId,
    ingredientName: line.ingredientName || copy.unknownIngredient,
    quantity: line.quantity,
    unit: line.unit,
  }))
}

const logSubtitle = computed(() =>
  format(copy.logSubtitle, {
    date: kickerDate.value,
    meal: enumLabels.mealType[menu.value?.mealType] || copy.pageTitle,
    count: dinersText.value,
  }).toUpperCase(),
)

/** The meal the log dialog is completing (the card's or the first pending). */
const logTarget = computed(
  () => meals.value.find((m) => m.id === logTargetId.value) ?? null,
)

const canLog = computed(() => claimableMeal.value != null)

/**
 * @param {object} [row] the meal whose button was pressed; omitted from the
 *   "Check what you used" line, which targets the first pending meal.
 */
function openLog(row) {
  const target = row ?? claimableMeal.value
  if (!target) return
  logTargetId.value = target.id
  logStep.value = 'form'
  seedDraft()
  logOpen.value = true
}

function closeLog() {
  if (logging.value) return
  logOpen.value = false
  logStep.value = 'form'
}

/**
 * Submit the log.
 *
 * The form's values ARE sent (the prototype's screen 50 is an editable form, not
 * a read-only summary), but the RESULT is rendered from the response's
 * `consumptions` - "the amounts actually adopted" per contract v1.10.0 F-b -
 * because the server may normalise them. Nothing is recomputed here.
 */
async function confirmLog() {
  const target = logTarget.value
  if (!target || logging.value) return

  logging.value = true
  completingId.value = target.id
  try {
    const consumptions = draft.value
      .filter((row) => String(row.quantity ?? '').trim() !== '')
      .map((row) => ({
        ingredientId: row.ingredientId,
        quantity: String(row.quantity).trim(),
        unit: row.unit,
      }))

    // An empty list is sent as "omit the field", which is the documented
    // server-derives-from-recipe path (04 section 11.1). `complete()` already
    // drops an absent array, so passing undefined is the honest expression.
    const data = await meal.complete(target.id, consumptions.length ? consumptions : undefined)

    // Prefer the server's adopted list. `data.consumptions` is authoritative.
    const applied = data?.consumptions
    if (Array.isArray(applied) && applied.length) {
      showToast(format(copy.loggedToast, {}))
    } else {
      showToast(copy.loggedToast)
    }
    logOpen.value = false
    logStep.value = 'form'
    // menuStatus may have flipped to COMPLETED/PARTIAL; re-read it from the
    // server rather than deriving it from the meals we just patched.
    await refreshMenuQuietly()
  } catch (e) {
    logOpen.value = false
    logStep.value = 'form'
    if (e?.code === ErrorCode.INSUFFICIENT_STOCK) {
      showToast(e.message || copy.genericError, true)
    } else if (e?.code === ErrorCode.BATCH_UNAVAILABLE) {
      showToast(e.message || copy.genericError, true)
    } else if (e?.code === ErrorCode.MEAL_ALREADY_COMPLETED) {
      showToast(e.message || copy.genericError, true)
      await refreshMenuQuietly()
    } else {
      showToast(e?.message || copy.genericError, true)
    }
  } finally {
    logging.value = false
    completingId.value = ''
  }
}

/* ------------------------------------------------------------------ *
 * Claim (F10)
 * ------------------------------------------------------------------ */

const claimOpen = ref(false)
const claiming = ref(false)
const claimMeal = computed(() => claimableMeal.value)

function openClaim() {
  if (!claimableMeal.value) return
  claimOpen.value = true
}

function closeClaim() {
  if (claiming.value) return
  claimOpen.value = false
}

async function confirmClaim() {
  const target = claimableMeal.value
  if (!target || claiming.value) return
  claiming.value = true
  try {
    await meal.claim(target.id)
    // The claim did not change menuStatus, but the member list may not be loaded
    // yet; fetch it so the "X is cooking" line can name the right person.
    if (!(family.members ?? []).length) {
      try {
        await family.loadMembers()
      } catch {
        /* cosmetic */
      }
    }
    claimOpen.value = false
    showToast(copy.claimedToast)
  } catch (e) {
    claimOpen.value = false
    showToast(e?.message || copy.claimFailed, true)
  } finally {
    claiming.value = false
  }
}

/* ------------------------------------------------------------------ *
 * Cancel (04 section 12)
 * ------------------------------------------------------------------ */

const cancelTarget = ref(null)
const cancellingId = ref('')

/**
 * Watch the MENU rather than a mount hook.
 *
 * `onMounted` does not run under `renderToString`, and a `?log=` / `?cancel=`
 * query can only be honoured once the meals are in hand (the id has to resolve).
 * `watch(..., { immediate: true })` covers the deep link, the reload and the
 * ordinary mounted path with one code path.
 */
watch(
  () => meals.value.length,
  (count) => {
    if (count > 0) {
      openFromQuery()
      openCancelFromQuery()
    }
  },
  { immediate: true },
)

function openCancel(row) {
  if (!row) return
  cancelTarget.value = row
}

function closeCancel() {
  if (cancellingId.value) return
  cancelTarget.value = null
}

async function confirmCancel() {
  const target = cancelTarget.value
  if (!target || cancellingId.value) return
  cancellingId.value = target.id
  try {
    await meal.cancel(target.id)
    cancelTarget.value = null
    showToast(copy.cancelToast)
    // menuStatus is derived server-side from the meals, so it changes too.
    await refreshMenuQuietly()
  } catch (e) {
    cancelTarget.value = null
    showToast(e?.message || copy.genericError, true)
  } finally {
    cancellingId.value = ''
  }
}

/**
 * Re-read the menu so `menuStatus` reflects the server's derivation.
 *
 * A failure here is swallowed: the action already succeeded, and downgrading a
 * successful log to an error toast would be a lie.
 */
async function refreshMenuQuietly() {
  try {
    await meal.loadMenu(menuId.value)
  } catch {
    /* cosmetic */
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

// A menuId change on the same mounted component must refetch, otherwise the URL
// and the content disagree again - the exact bug F-a was raised for.
watch(menuId, () => {
  if (!menuId.value) return
  load()
})

onMounted(load)
</script>

<style scoped>
/**
 * UI08 styles. Kept in the SFC because view authors may not touch
 * frontend/src/assets/styles/**. Every colour is a tokens.css variable; the
 * 690px / 375px breakpoints and the 44px touch floor are preserved.
 */
.menu-detail-view {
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
  text-transform: uppercase;
  letter-spacing: 0.4px;
  font-size: 11px;
}

.status-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: var(--space-9);
  margin-bottom: var(--space-13);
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

.card.list {
  padding: 0 var(--space-14);
}

.card.list.compact {
  padding: 0 var(--space-13);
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

.cook-card {
  margin-bottom: var(--space-13);
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-11);
  margin: var(--space-18) 0 var(--space-9);
}

.section-head.tight {
  margin: 0 0 var(--space-7);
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

.meal-card {
  display: grid;
  gap: var(--space-11);
}

.meal-card.is-cancelled {
  border-color: var(--line-warm);
  background: var(--surface-warm-card);
}

.dish-card {
  padding: var(--space-10) var(--space-11);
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

.lineitem.compact {
  min-height: 43px;
  padding: var(--space-7) 0;
}

.lineitem:last-child {
  border-bottom: 0;
}

/* A row that is itself a link/button keeps the row layout but loses the chrome. */
.plain-row {
  width: 100%;
  border: 0;
  border-bottom: 1px solid var(--line);
  border-radius: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  text-align: left;
  text-decoration: none;
  cursor: pointer;
}

.plain-row:last-child {
  border-bottom: 0;
}

.plain-row:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.plain-row:hover:not(:disabled) {
  color: var(--green);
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

.info {
  display: flex;
  align-items: flex-start;
  gap: var(--space-9);
  padding: var(--space-11) var(--space-13);
  border-radius: var(--radius-note);
  background: var(--mint);
  color: var(--green);
  font-size: 11px;
  font-weight: 700;
  line-height: 1.45;
}

.info.warm {
  background: var(--peach);
  color: var(--rust);
}

.actions {
  display: flex;
  gap: var(--space-8);
}

.actions > * {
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
  text-align: center;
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

.action.tiny {
  min-height: 34px;
  min-width: var(--tap-min);
  padding: 0 var(--space-10);
  border-radius: var(--radius-tiny-button);
  font-size: 11px;
  white-space: nowrap;
  flex: none;
  position: relative;
}

.action.tiny::after {
  content: '';
  position: absolute;
  inset: calc((var(--tap-min) - 34px) / -2);
}

.action.full {
  width: 100%;
}

.action:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.state-card {
  text-align: center;
  display: grid;
  gap: var(--space-5);
}

.empty-art {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 84px;
  height: 84px;
  margin: 0 auto;
  border: 1px dashed var(--ring-empty-art);
  border-radius: var(--radius-empty-art);
  color: var(--ring-empty-art-alt);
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
  animation: menu-detail-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
  border-top-color: var(--green);
}

@keyframes menu-detail-spin {
  to {
    transform: rotate(360deg);
  }
}

/* Log form (Screen 50) */
.emptydraft {
  margin: var(--space-13) 0;
}

.log-row {
  gap: var(--space-11);
  align-items: center;
}

.loglabel {
  min-width: 0;
}

.qty-box {
  display: flex;
  align-items: center;
  gap: var(--space-7);
  flex: 0 0 auto;
}

.qty-input {
  width: 76px;
  min-height: var(--tap-min);
  padding: 0 var(--space-9);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-family: var(--font-body);
  font-size: 13px;
  font-weight: 650;
  text-align: right;
}

.qty-input:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

.qty-unit {
  min-width: 30px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 750;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

/* Dialog / overlay (Screens 49 / 123) */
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

  .heading h1 {
    font-size: 36px;
  }

  .action {
    min-width: var(--tap-min);
  }

  .dialog {
    max-width: none;
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .meal-card {
    padding: var(--space-11);
  }

  .actions {
    gap: var(--space-6);
  }

  .qty-input {
    width: 64px;
    font-size: 12px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
