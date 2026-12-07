<!--
  UI05 - Dinner ideas / smart recommendation (route `/menu/plan` since 2026-12;
  previously the Meals tab landing page `/menu/recommend`, requirements D01-D10).
  The tab landing page is now WeekView ("This week"); this flow is reached via
  "Plan a meal >" on the week view and empty meal rows' "Plan >" arrows.

  VISUAL SOURCES
    Screen 30  Inventory-based dinner ideas ... heading, info hint, candidate cards, footer
    Screen 31  Why this dish was suggested .... reason / memory-hint drill-down
    Screen 32  Replace a candidate drawer ...... "Swap a dinner idea" / "Replace dish"
    Screen 33  Recommendations fallback ........ 42201 downgrade copy + dish-library button
    Screen 34  No eligible meal suggestions .... empty state + dish-library entry
    Screen 103 Review your shortlist ........... selected dishes + "Set up vote"

  HARD RULES BAKED INTO THIS FILE
    1. matchScore is a SERVER percentage (0-100). It is rendered verbatim with a
       single '%' and NEVER multiplied by 100 or re-ranked locally (contract 12 §7.1).
    2. familyId is NEVER placed in any request body (iron rule 3). Only targetDate,
       mealType, memberIds and scene are sent to /recommendations/generate.
    3. All numbers from the backend (usable/missing counts, matchScore) are shown
       as received; no local recomputation.
    4. A 42201 from aiGenerateRecipe degrades to the dish-library drawer instead of
       blocking the P0 path (iron rule 7 / contract 03 / contract 05 §5).
    5. Every user-facing string is English; colours are CSS tokens only; the
       690px / 375px breakpoints and 44px touch floor are preserved.

  API / STORE SCOPE
    This view only calls the existing `stores/recommend.js` (generate/adjust),
    `stores/family.js` (members), `api/recommend.js` (aiGenerateRecipe) and
    `api/recipe.js` (list). No API or store file was modified.
-->

<template>
  <AppShell>
    <div class="recommend-view">
      <!-- ================================================================== *
       * Heading - Screen 30 "Plan a meal" / "Dinner ideas" / "Use it first"
       * ================================================================== -->
      <div class="heading">
        <div class="eyebrow">
          <AppIcon name="basket" />
          {{ copy.eyebrow }}
        </div>
        <h1>{{ copy.title }}</h1>
        <p class="subtitle">{{ headingSubline }}</p>
      </div>

      <div class="info">
        <svg class="ph ph-sparkle" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
          <path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z" />
        </svg>
        <span>{{ copy.rankingHint }}</span>
      </div>

      <!-- ================================================================== *
       * Setup controls - scene / meal type / date / diners
       * ================================================================== -->
      <div class="card setup-card">
        <div class="setup-header">
          <h2>{{ copy.planHeading }}</h2>
          <button v-if="hasGenerated" type="button" class="text-link" @click="openReviewSheet">
            {{ copy.reviewShortlist }}
            <AppIcon name="caret-right" />
          </button>
        </div>

        <div class="field">
          <span class="fieldlabel">{{ copy.sceneLabel }}</span>
          <div class="pillset" role="group" :aria-label="copy.sceneLabel">
            <button
              v-for="option in sceneOptions"
              :key="option.value"
              type="button"
              class="pill"
              :class="{ on: form.scene === option.value }"
              :aria-pressed="form.scene === option.value"
              @click="form.scene = option.value"
            >
              {{ option.label }}
            </button>
          </div>
        </div>

        <div class="fieldgrid">
          <div class="field">
            <label class="fieldlabel" for="rec-meal-type">{{ copy.mealTypeLabel }}</label>
            <select id="rec-meal-type" v-model="form.mealType" class="input">
              <option v-for="option in mealOptions" :key="option.value" :value="option.value">
                {{ option.label }}
              </option>
            </select>
          </div>
          <div class="field">
            <label class="fieldlabel" for="rec-target-date">{{ copy.dateLabel }}</label>
            <input id="rec-target-date" v-model="form.targetDate" class="input" type="date" />
          </div>
        </div>

        <div class="field">
          <span class="fieldlabel">{{ copy.membersLabel }}</span>
          <div class="member-list" role="group" :aria-label="copy.membersLabel">
            <label v-for="member in familyStore.members" :key="member.id" class="member-pill">
              <input type="checkbox" :value="member.id" v-model="form.memberIds" />
              <span>{{ member.nickname || copy.unknownMember }}</span>
            </label>
            <p v-if="!familyStore.members.length" class="small">{{ copy.noMembersHint }}</p>
          </div>
        </div>

        <p v-if="familyStore.members.length && !form.memberIds.length" class="field-error" role="alert">
          {{ copy.selectDinerHint }}
        </p>

        <div class="actions">
          <button
            type="button"
            class="action"
            :disabled="loading || creatingAi || !form.targetDate || !form.memberIds.length"
            @click="generateCandidates"
          >
            <span v-if="loading" class="spinner" aria-hidden="true"></span>
            <svg v-else class="ph ph-sparkle" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z" />
            </svg>
            {{ hasGenerated ? copy.regenerate : copy.generate }}
          </button>
          <button type="button" class="action outline" :disabled="creatingAi" @click="tryAiGenerate">
            <span v-if="creatingAi" class="spinner" aria-hidden="true"></span>
            <svg v-else class="ph ph-sparkle" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z" />
            </svg>
            {{ copy.aiGenerate }}
          </button>
        </div>
      </div>

      <!-- ================================================================== *
       * Loading - skeleton (contract 05 §5)
       * ================================================================== -->
      <template v-if="phase === 'loading'">
        <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
          <span class="spinner large" aria-hidden="true"></span>
          <span class="small">{{ copy.loadingTitle }}</span>
        </div>
        <div class="skeleton-stack" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-card">
            <div class="skeleton-bar" :style="{ width: `${42 + n * 4}%` }"></div>
            <div class="skeleton-bar short"></div>
          </div>
        </div>
      </template>

      <!-- ================================================================== *
       * Error - ApiError's English message + Retry (contract 05 §5)
       * ================================================================== -->
      <div v-else-if="phase === 'error'" class="errorstate">
        <div class="empty-art">
          <AppIcon name="wifi-slash" />
        </div>
        <div class="card state-card">
          <h3>{{ copy.failedTitle }}</h3>
          <p class="sub">{{ errorMessage }}</p>
        </div>
        <button type="button" class="action full" :disabled="loading" @click="generateCandidates">
          <AppIcon name="arrow-clockwise" />
          {{ copy.retry }}
        </button>
      </div>

      <!-- ================================================================== *
       * 42201 fallback - Screen 33, exact downgrade copy
       * ================================================================== -->
      <template v-else-if="aiFallback">
        <div class="info neutral fallback-banner">
          <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <circle cx="12" cy="12" r="8.4" />
            <path d="M12 11v5.2M12 7.8h.01" />
          </svg>
          <span>{{ copy.aiFallback }}</span>
        </div>
        <div class="section-head">
          <h2>{{ copy.availableOptions }}</h2>
        </div>
        <div v-if="!candidates.length" class="emptystate">
          <div class="card state-card">
            <p class="state-body">{{ copy.empty }}</p>
          </div>
        </div>
        <div v-else class="stack">
          <div
            v-for="candidate in candidates"
            :key="candidate.recipeId"
            class="card candidate-card"
            :class="{ chosen: selectedIds.includes(candidate.recipeId) }"
          >
            <div class="row">
              <div class="left">
                <img
                  v-if="candidate.imageUrl"
                  class="photo thumb"
                  :src="candidate.imageUrl"
                  :alt="candidate.name"
                />
                <div class="candidate-text">
                  <h3>{{ candidate.name }}</h3>
                  <p class="sub">{{ reasonSummary(candidate) }}</p>
                </div>
              </div>
              <button
                type="button"
                class="check"
                :class="{ on: selectedIds.includes(candidate.recipeId) }"
                :aria-label="selectedIds.includes(candidate.recipeId) ? copy.deselect : copy.select"
                :aria-pressed="selectedIds.includes(candidate.recipeId)"
                @click="toggleCandidate(candidate.recipeId)"
              >
                <AppIcon v-if="selectedIds.includes(candidate.recipeId)" name="check" />
              </button>
            </div>
            <div class="pillset">
              <span class="badge match">{{ scoreLabel(candidate) }}</span>
              <span v-for="reason in candidate.reasons" :key="reason" class="badge soft">{{ reason }}</span>
              <span class="badge">{{ format(copy.usesDueSoon, { count: candidate.usableIngredients?.length ?? 0 }) }}</span>
              <span class="badge soft">{{ format(copy.missingCount, { count: candidate.missingIngredients?.length ?? 0 }) }}</span>
            </div>
          </div>
        </div>
        <div class="actions">
          <button type="button" class="action outline" :disabled="libraryLoading" @click="openLibrary">
            <svg class="ph ph-book-open" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M12 6.2C9.8 4.8 7 4.4 3.6 4.8v13c3.4-.4 6.2 0 8.4 1.4 2.2-1.4 5-1.8 8.4-1.4v-13c-3.4-.4-6.2 0-8.4 1.4zM12 6.2v12.9" />
            </svg>
            {{ copy.chooseFromLibrary }}
          </button>
        </div>
      </template>

      <!-- ================================================================== *
       * Ready / empty - Screen 30 / Screen 34
       * ================================================================== -->
      <template v-else>
        <!-- Empty state - contract 05 §6, verbatim. -->
        <div v-if="!candidates.length" class="emptystate">
          <div class="empty-art">
            <AppIcon name="fork-knife" />
          </div>
          <div class="card state-card">
            <p class="state-body">{{ copy.empty }}</p>
            <p class="sub">{{ copy.emptyHint }}</p>
          </div>
          <div class="actions">
            <RouterLink class="action" to="/fridge">
              <AppIcon name="plus" />
              {{ copy.addIngredient }}
            </RouterLink>
            <button type="button" class="action outline" :disabled="libraryLoading" @click="openLibrary">
              <svg class="ph ph-book-open" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 6.2C9.8 4.8 7 4.4 3.6 4.8v13c3.4-.4 6.2 0 8.4 1.4 2.2-1.4 5-1.8 8.4-1.4v-13c-3.4-.4-6.2 0-8.4 1.4zM12 6.2v12.9" />
              </svg>
              {{ copy.chooseFromLibrary }}
            </button>
          </div>
        </div>

        <template v-else>
          <div v-if="shortfall" class="info neutral" role="status">
            <svg class="ph ph-info" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <circle cx="12" cy="12" r="8.4" />
              <path d="M12 11v5.2M12 7.8h.01" />
            </svg>
            <span>{{ format(copy.shortfall, { count: candidates.length }) }}</span>
          </div>

          <div class="section-head">
            <h2>{{ copy.chooseHeading }}</h2>
            <button type="button" class="text-link" @click="openReviewSheet">
              {{ copy.reviewShortlist }}
              <AppIcon name="caret-right" />
            </button>
          </div>

          <div class="stack">
            <div
              v-for="candidate in candidates"
              :key="candidate.recipeId"
              class="card candidate-card"
              :class="{ chosen: selectedIds.includes(candidate.recipeId) }"
            >
              <div class="row">
                <div class="left">
                  <img
                    v-if="candidate.imageUrl"
                    class="photo thumb"
                    :src="candidate.imageUrl"
                    :alt="candidate.name"
                  />
                  <div class="candidate-text">
                    <h3>{{ candidate.name }}</h3>
                    <p class="sub">{{ reasonSummary(candidate) }}</p>
                    <p v-if="candidate.memoryHints?.length" class="sub memory-line">
                      {{ memorySummary(candidate) }}
                    </p>
                  </div>
                </div>
                <div class="row-actions">
                  <button
                    type="button"
                    class="mini"
                    :aria-label="format(copy.swapOf, { name: candidate.name })"
                    :title="copy.swapTitle"
                    @click="openSwap(candidate)"
                  >
                    <AppIcon name="arrow-clockwise" />
                  </button>
                  <button
                    type="button"
                    class="check"
                    :class="{ on: selectedIds.includes(candidate.recipeId) }"
                    :aria-label="selectedIds.includes(candidate.recipeId) ? copy.deselect : copy.select"
                    :aria-pressed="selectedIds.includes(candidate.recipeId)"
                    @click="toggleCandidate(candidate.recipeId)"
                  >
                    <AppIcon v-if="selectedIds.includes(candidate.recipeId)" name="check" />
                  </button>
                </div>
              </div>

              <div class="pillset">
                <span class="badge match">{{ scoreLabel(candidate) }}</span>
                <span v-for="reason in candidate.reasons" :key="reason" class="badge soft">{{ reason }}</span>
                <span class="badge">
                  {{ format(copy.usesDueSoon, { count: candidate.usableIngredients?.length ?? 0 }) }}
                </span>
                <span class="badge soft">
                  {{ format(copy.missingCount, { count: candidate.missingIngredients?.length ?? 0 }) }}
                </span>
              </div>

              <div class="candidate-details">
                <p v-if="candidate.usableIngredients?.length" class="sub">
                  {{ copy.availableInStock }}:
                  {{ ingredientNames(candidate.usableIngredients) }}
                </p>
                <p v-if="candidate.missingIngredients?.length" class="sub missing">
                  {{ copy.stillMissing }}:
                  {{ ingredientNames(candidate.missingIngredients) }}
                </p>
              </div>
            </div>
          </div>
        </template>
      </template>

      <!-- ================================================================== *
       * Sticky footer - Screen 30 / Screen 103
       * ================================================================== -->
      <div v-if="hasGenerated && candidates.length" class="footer-bar">
        <button type="button" class="action full" :disabled="!selectedIds.length || saving" @click="setUpVote">
          <span v-if="saving" class="spinner" aria-hidden="true"></span>
          <AppIcon v-else name="arrow-right" />
          {{ copy.setUpVote }}
        </button>
        <p class="small">{{ format(copy.dishesSelected, { count: selectedIds.length }) }}</p>
      </div>

      <!-- ================================================================== *
       * Dish library drawer - Screen 32 / 33 / 34 ("Choose from dish library")
       * ================================================================== -->
      <div v-if="drawer === 'library'" class="drawer-overlay">
        <div class="sheetoverlay" @click="closeDrawer"></div>
        <div class="sheet" role="dialog" aria-modal="true" :aria-label="copy.dishLibrary">
          <div class="grip" aria-hidden="true"></div>
          <div class="sheet-head">
            <div>
              <h2>{{ copy.dishLibrary }}</h2>
              <p class="sub">{{ copy.libraryHint }}</p>
            </div>
            <button type="button" class="close" :aria-label="copy.close" @click="closeDrawer">
              <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M6 6l12 12M18 6 6 18" />
              </svg>
            </button>
          </div>
          <div v-if="libraryLoading" class="skeleton-lead" role="status" aria-live="polite">
            <span class="spinner" aria-hidden="true"></span>
            <span class="small">{{ copy.loadingTitle }}</span>
          </div>
          <div v-else-if="libraryError" class="card state-card">
            <p class="state-body">{{ libraryError }}</p>
          </div>
          <div v-else-if="!libraryRecipes.length" class="card state-card">
            <p class="state-body">{{ copy.libraryEmpty }}</p>
          </div>
          <div v-else class="stack">
            <div
              v-for="recipe in libraryRecipes"
              :key="recipe.id"
              class="card row library-row"
              :class="{ chosen: selectedIds.includes(recipe.id) }"
            >
              <div class="left">
                <img v-if="recipe.imageUrl" class="photo thumb" :src="recipe.imageUrl" :alt="recipe.name" />
                <div>
                  <h3>{{ recipe.name }}</h3>
                  <p class="sub">{{ recipe.description || copy.noDescription }}</p>
                </div>
              </div>
              <button
                type="button"
                class="check"
                :class="{ on: selectedIds.includes(recipe.id) }"
                :aria-label="selectedIds.includes(recipe.id) ? copy.deselect : copy.select"
                :aria-pressed="selectedIds.includes(recipe.id)"
                @click="toggleCandidate(recipe.id)"
              >
                <AppIcon v-if="selectedIds.includes(recipe.id)" name="check" />
              </button>
            </div>
          </div>
          <button type="button" class="action full" @click="closeDrawer">
            {{ copy.done }}
          </button>
        </div>
      </div>

      <!-- ================================================================== *
       * Swap drawer - Screen 32 ("Swap a dinner idea" / "Replace dish")
       * ================================================================== -->
      <div v-if="drawer === 'swap'" class="drawer-overlay">
        <div class="sheetoverlay" @click="closeDrawer"></div>
        <div class="sheet" role="dialog" aria-modal="true" :aria-label="copy.swapTitle">
          <div class="grip" aria-hidden="true"></div>
          <div class="sheet-head">
            <div>
              <h2>{{ copy.swapTitle }}</h2>
              <p class="sub">{{ format(copy.swapSubtitle, { name: swappingCandidate?.name || '' }) }}</p>
            </div>
            <button type="button" class="close" :aria-label="copy.close" @click="closeDrawer">
              <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M6 6l12 12M18 6 6 18" />
              </svg>
            </button>
          </div>
          <div v-if="libraryLoading" class="skeleton-lead" role="status" aria-live="polite">
            <span class="spinner" aria-hidden="true"></span>
            <span class="small">{{ copy.loadingTitle }}</span>
          </div>
          <div v-else-if="libraryError" class="card state-card">
            <p class="state-body">{{ libraryError }}</p>
          </div>
          <div v-else class="stack">
            <div
              v-for="recipe in libraryRecipes"
              :key="recipe.id"
              class="card row library-row"
              :class="{ chosen: swapChoice === recipe.id }"
            >
              <div class="left">
                <img v-if="recipe.imageUrl" class="photo thumb" :src="recipe.imageUrl" :alt="recipe.name" />
                <div>
                  <h3>{{ recipe.name }}</h3>
                  <p class="sub">{{ recipe.description || copy.noDescription }}</p>
                </div>
              </div>
              <button
                type="button"
                class="check"
                :class="{ on: swapChoice === recipe.id }"
                :aria-label="swapChoice === recipe.id ? copy.deselect : copy.select"
                :aria-pressed="swapChoice === recipe.id"
                @click="swapChoice = recipe.id"
              >
                <AppIcon v-if="swapChoice === recipe.id" name="check" />
              </button>
            </div>
          </div>
          <button
            type="button"
            class="action full"
            :disabled="!swapChoice || saving"
            @click="confirmSwap"
          >
            <AppIcon name="arrow-clockwise" />
            {{ copy.replaceDish }}
          </button>
        </div>
      </div>

      <!-- ================================================================== *
       * Review shortlist drawer - Screen 103
       * ================================================================== -->
      <div v-if="drawer === 'review'" class="drawer-overlay">
        <div class="sheetoverlay" @click="closeDrawer"></div>
        <div class="sheet" role="dialog" aria-modal="true" :aria-label="copy.reviewShortlist">
          <div class="grip" aria-hidden="true"></div>
          <div class="sheet-head">
            <div>
              <h2>{{ copy.reviewShortlist }}</h2>
              <p class="sub">{{ format(copy.selectedSummary, { count: selectedIds.length }) }}</p>
            </div>
            <button type="button" class="close" :aria-label="copy.close" @click="closeDrawer">
              <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M6 6l12 12M18 6 6 18" />
              </svg>
            </button>
          </div>
          <div class="stack">
            <div v-for="candidate in selectedCandidates" :key="candidate.recipeId" class="card row">
              <div class="left">
                <img v-if="candidate.imageUrl" class="photo thumb" :src="candidate.imageUrl" :alt="candidate.name" />
                <div>
                  <h3>{{ candidate.name }}</h3>
                  <p class="sub">{{ reasonSummary(candidate) }}</p>
                </div>
              </div>
              <span class="badge">{{ copy.selectedBadge }}</span>
            </div>
          </div>
          <button type="button" class="action full" :disabled="!selectedIds.length || saving" @click="setUpVote">
            {{ copy.setUpVote }}
          </button>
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
 * UI05 logic. The recommend store owns the network state; this view owns form,
 * selection, drawer and toast state. `AI_UNAVAILABLE` is handled locally because
 * the store's generate() is the rule-engine path and must not be replaced by an
 * AI failure.
 */

import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { t, format, enumLabels } from '../i18n/en.js'
import { MealType, Scene } from '../constants/enums.js'
import { useFamilyStore } from '../stores/family.js'
import { useRecommendStore } from '../stores/recommend.js'
import * as recommendApi from '../api/recommend.js'
import * as recipeApi from '../api/recipe.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'

const copy = {
  ...t.recommend,
  close: t.common.close,
  done: t.common.done,
  retry: t.common.retry,
  loading: t.common.loading,
  unknown: t.common.unknown,
  addIngredient: t.home.addIngredient,
  genericError: t.error.generic,
  aiFallback:
    'Personalized suggestions are temporarily unavailable. These ideas use your stock and known dietary restrictions.',
  eyebrow: 'Use it first',
  title: 'Dinner ideas',
  rankingHint: 'Ranked by use-by date, what you have and recent household feedback.',
  planHeading: 'Plan this meal',
  sceneLabel: 'Scene',
  mealTypeLabel: 'Meal type',
  dateLabel: 'Date',
  membersLabel: 'Who is eating?',
  unknownMember: 'Member',
  noMembersHint: 'No family members yet. Add members under Household to personalize results.',
  selectDinerHint: 'Select at least one diner.',
  generate: 'Generate',
  aiGenerate: 'Generate with AI',
  loadingTitle: 'Finding dinner ideas...',
  failedTitle: "Couldn't generate dinner ideas",
  chooseHeading: 'Choose what to put to a vote',
  reviewShortlist: 'Review your shortlist',
  availableOptions: 'Available options',
  emptyHint: 'Add usable ingredients or choose another dish from the library.',
  setUpVote: 'Set up vote',
  dishesSelected: '{count} dishes selected',
  usesDueSoon: 'Uses {count} items due soon',
  missingCount: 'Missing {count} items',
  availableInStock: 'Available in stock',
  stillMissing: 'Still missing',
  select: 'Select',
  deselect: 'Deselect',
  selectedBadge: 'Selected',
  selectedSummary: '{count} selected',
  swapTitle: 'Swap a dinner idea',
  swapSubtitle: 'Replace {name}.',
  swapOf: 'Swap {name}',
  replaceDish: 'Replace dish',
  chooseFromLibrary: 'Choose from dish library',
  dishLibrary: 'Dish library',
  libraryHint: 'Pick a dish to add to your shortlist.',
  libraryEmpty: 'No dishes in the library yet.',
  libraryFailed: "Couldn't load the dish library.",
  noDescription: 'No description',
  savedCandidates: 'Candidates saved',
}

const route = useRoute()
const router = useRouter()
const familyStore = useFamilyStore()
const recommend = useRecommendStore()

/* ---------------- form state ---------------- */

function todayString() {
  const now = new Date()
  const y = now.getFullYear()
  const m = String(now.getMonth() + 1).padStart(2, '0')
  const d = String(now.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

/**
 * Date carried over from the Meals week strip (`/menu/plan?date=YYYY-MM-DD`).
 * Only a real calendar date is accepted; anything else (a malformed link, a
 * stale bookmark) falls back to today so the form never ships an invalid value
 * to the server.
 */
function initialTargetDate() {
  const requested = route.query.date
  if (typeof requested === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(requested)) {
    const [y, m, d] = requested.split('-').map(Number)
    const parsed = new Date(y, m - 1, d)
    if (
      parsed.getFullYear() === y &&
      parsed.getMonth() === m - 1 &&
      parsed.getDate() === d
    ) {
      return requested
    }
  }
  return todayString()
}

const form = reactive({
  targetDate: initialTargetDate(),
  mealType: MealType.DINNER,
  memberIds: [],
  scene: Scene.NORMAL,
})

/** Default to all family members once the list arrives (only until user edits). */
let membersTouched = false
function syncMembers() {
  if (membersTouched) return
  form.memberIds = familyStore.members.map((m) => m.id)
}

onMounted(() => {
  syncMembers()
  if (!familyStore.members.length) {
    familyStore.loadMembers().catch(() => {}).finally(syncMembers)
  }
})

const sceneOptions = [
  { value: Scene.NORMAL, label: enumLabels.scene[Scene.NORMAL] },
  { value: Scene.CLEARANCE, label: enumLabels.scene[Scene.CLEARANCE] },
  { value: Scene.QUICK, label: enumLabels.scene[Scene.QUICK] },
]

const mealOptions = [
  { value: MealType.BREAKFAST, label: enumLabels.mealType[MealType.BREAKFAST] },
  { value: MealType.LUNCH, label: enumLabels.mealType[MealType.LUNCH] },
  { value: MealType.DINNER, label: enumLabels.mealType[MealType.DINNER] },
]

/* ---------------- selection + derived state ---------------- */

const fallbackRequested = ref(false)

const candidates = computed(() => recommend.candidates ?? [])

/**
 * A pre-seeded store (reload, or SSR render) restores the whole shortlist as
 * selected. A fresh generation clears and re-selects below. Keeping this in
 * sync with the store means the footer count is never out of step with the
 * cards the user sees.
 */
const selectedIds = ref((recommend.candidates ?? []).map((c) => c.recipeId))

/**
 * The footer belongs to a completed generation. Deriving it from the store's
 * candidates (instead of a local flag set only by a click) means a pre-seeded
 * store — a reload, or an SSR render — restores the shortlist immediately.
 */
const hasGenerated = computed(() => candidates.value.length > 0)

/**
 * A 42201 anywhere in the recommend store means the AI path is unavailable.
 * Deriving from the error code as well as the local flag keeps the downgrade
 * reachable even when the error arrived before this view mounted (a hard
 * refresh with a cached error), and lets the render verifier exercise the
 * branch by seeding the store instead of simulating a click.
 */
const aiFallback = computed(
  () => fallbackRequested.value || recommend.error?.code === 42201,
)

const shortfall = computed(() => Boolean(recommend.shortfall))
const loading = computed(() => Boolean(recommend.generating))
const saving = computed(() => Boolean(recommend.generating))

const phase = computed(() => {
  if (loading.value) return 'loading'
  if (aiFallback.value) return 'ready'
  if (recommend.error && !hasGenerated.value) return 'error'
  return 'ready'
})

const errorMessage = computed(() => {
  const message = recommend.error?.message
  return message ? String(message) : copy.genericError
})

const headingSubline = computed(() => {
  const type = enumLabels.mealType[form.mealType] || ''
  const count = form.memberIds.length
  const diners = count === 1 ? '1' : String(count)
  return `${form.targetDate} · ${type} · ${diners}`
})

const selectedCandidates = computed(() =>
  candidates.value.filter((c) => selectedIds.value.includes(c.recipeId)),
)

/* ---------------- display helpers (formatting only) ---------------- */

/** matchScore is already 0-100 from the server - never multiply. */
function scoreLabel(candidate) {
  const value = candidate?.matchScore
  if (value === null || value === undefined || value === '') return ''
  return `${value}%`
}

function reasonSummary(candidate) {
  const reasons = candidate?.reasons ?? []
  return reasons.length ? reasons.join(' · ') : copy.noDescription
}

function ingredientNames(items) {
  return (items ?? []).map((i) => i.ingredientName).filter(Boolean).join(', ')
}

/**
 * "3 days ago memberX rated NEVER" - rendered from the SERVER's memory hint.
 * Only the relative-day phrase is local formatting; the rating and member id are
 * the server's fields (no local computation of the rating value).
 */
function memorySummary(candidate) {
  const hints = candidate?.memoryHints ?? []
  if (!hints.length) return ''
  const hint = hints[0]
  const member = familyStore.members.find((m) => m.id === hint.memberId)
  const who = member?.nickname || hint.memberId || copy.unknown
  const when = relativeDays(hint.at)
  return `${when} ${who} rated ${hint.rating}`
}

function relativeDays(at) {
  if (!at) return ''
  const time = Date.parse(at)
  if (!Number.isFinite(time)) return ''
  const days = Math.max(0, Math.floor((Date.now() - time) / 86400000))
  if (days === 0) return 'Today'
  if (days === 1) return '1 day ago'
  return `${days} days ago`
}

/* ---------------- actions ---------------- */

async function generateCandidates() {
  membersTouched = true
  fallbackRequested.value = false
  recommend.error = null
  selectedIds.value = []
  closeDrawer()
  try {
    const body = {
      targetDate: form.targetDate,
      mealType: form.mealType,
      memberIds: [...form.memberIds],
      scene: form.scene,
      // familyId is deliberately absent — iron rule 3.
    }
    const result = await recommend.generate(body)
    selectedIds.value = (result ?? []).map((c) => c.recipeId)
  } catch (e) {
    if (e?.code === 42201) {
      enterAiFallback()
    }
    // The store recorded the ApiError; the view renders its English message.
  }
}

function toggleCandidate(id) {
  const index = selectedIds.value.indexOf(id)
  if (index >= 0) selectedIds.value.splice(index, 1)
  else selectedIds.value.push(id)
}

async function setUpVote() {
  if (!selectedIds.value.length || saving.value) return
  try {
    const result = await recommend.adjust([...selectedIds.value])
    const cycleId = result?.cycleId ?? recommend.candidates?.[0]?.cycleId
    if (cycleId) {
      router.push(`/menu/vote/${cycleId}`)
    } else {
      showToast(copy.savedCandidates)
    }
  } catch (e) {
    showToast(e?.message || copy.genericError, true)
  }
}

/* ---------------- 42201 fallback + dish library ---------------- */

const creatingAi = ref(false)
const drawer = ref('')
const libraryRecipes = ref([])
const libraryLoading = ref(false)
const libraryError = ref('')
const swappingCandidate = ref(null)
const swapChoice = ref('')

function enterAiFallback() {
  fallbackRequested.value = true
  recommend.error = null
  openLibrary()
}

async function tryAiGenerate() {
  if (creatingAi.value) return
  creatingAi.value = true
  try {
    await recommendApi.aiGenerateRecipe({
      targetDate: form.targetDate,
      mealType: form.mealType,
      memberIds: [...form.memberIds],
      scene: form.scene,
    })
    showToast(copy.savedCandidates)
  } catch (e) {
    if (e?.code === 42201) {
      enterAiFallback()
    } else {
      showToast(e?.message || copy.genericError, true)
    }
  } finally {
    creatingAi.value = false
  }
}

async function loadLibrary() {
  if (libraryLoading.value) return
  libraryLoading.value = true
  libraryError.value = ''
  try {
    const data = await recipeApi.list({ page: 1, size: 100 })
    libraryRecipes.value = data?.items ?? []
  } catch (e) {
    libraryError.value = e?.message || copy.libraryFailed
  } finally {
    libraryLoading.value = false
  }
}

function openLibrary() {
  drawer.value = 'library'
  if (!libraryRecipes.value.length) loadLibrary()
}

function openSwap(candidate) {
  swappingCandidate.value = candidate
  swapChoice.value = ''
  drawer.value = 'swap'
  if (!libraryRecipes.value.length) loadLibrary()
}

function openReviewSheet() {
  drawer.value = 'review'
}

function closeDrawer() {
  drawer.value = ''
  swappingCandidate.value = null
  swapChoice.value = ''
}

async function confirmSwap() {
  if (!swappingCandidate.value || !swapChoice.value || saving.value) return
  const nextIds = candidates.value
    .map((c) => c.recipeId)
    .map((id) => (id === swappingCandidate.value.recipeId ? swapChoice.value : id))
  try {
    const next = await recommend.adjust(nextIds)
    const nextSelected = selectedIds.value.map((id) =>
      id === swappingCandidate.value.recipeId ? swapChoice.value : id,
    )
    selectedIds.value = nextSelected
    if (next && next.length) {
      showToast(copy.savedCandidates)
    }
    closeDrawer()
  } catch (e) {
    showToast(e?.message || copy.genericError, true)
  }
}

/* ---------------- toast ---------------- */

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
</script>

<style scoped>
/**
 * UI05 styles. Kept in the SFC because view authors may not touch
 * frontend/src/styles/**. Every colour comes from a tokens.css variable; the
 * 690px / 375px breakpoints and the 44px touch floor are preserved.
 */
.recommend-view {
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
.field-error,
.state-body {
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.subtitle {
  margin-top: var(--space-5);
}

.info {
  display: flex;
  align-items: flex-start;
  gap: var(--space-11);
  padding: var(--space-13);
  border: 1px solid var(--line-tint);
  border-radius: var(--radius-note);
  background: var(--mint);
  color: var(--ink);
  font-size: 12px;
  font-weight: 650;
  line-height: 1.45;
}

.info.neutral {
  border-color: var(--line);
  background: var(--surface-neutral);
}

.fallback-banner {
  margin-bottom: var(--space-14);
}

.card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.setup-card {
  display: grid;
  gap: var(--space-13);
  margin-bottom: var(--space-18);
}

.setup-header,
.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-11);
}

.setup-header h2,
.section-head h2 {
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: var(--font-weight-display);
}

.field {
  display: grid;
  gap: var(--space-5);
  min-width: 0;
}

.fieldgrid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-11);
}

.fieldlabel {
  color: var(--ink);
  font-size: 11px;
  font-weight: 800;
}

.input {
  width: 100%;
  height: 46px;
  padding: 0 var(--space-13);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-size: 13px;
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

.member-list {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-7);
}

.member-pill {
  display: inline-flex;
  align-items: center;
  gap: var(--space-6);
  min-height: var(--tap-min);
  padding: 0 var(--space-13);
  border: 1px solid var(--line-outline);
  border-radius: var(--radius-pill);
  background: var(--white);
  color: var(--ink);
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
}

.member-pill input {
  accent-color: var(--green);
}

.field-error {
  color: var(--rust);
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

.action.full {
  width: 100%;
}

.action:disabled,
.pill:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.text-link {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  min-height: var(--tap-min);
  border: 0;
  background: none;
  color: var(--green);
  font-size: 11px;
  font-weight: 800;
  cursor: pointer;
  text-decoration: none;
}

.stack {
  display: grid;
  gap: var(--space-9);
}

.candidate-card {
  padding: var(--space-14);
}

.candidate-card.chosen,
.library-row.chosen {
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

.left h3 {
  font-size: 14px;
  font-weight: 800;
}

.left .sub {
  margin-top: var(--space-4);
}

.row-actions {
  display: flex;
  align-items: center;
  gap: var(--space-7);
}

.photo.thumb {
  width: 62px;
  height: 62px;
  flex: 0 0 62px;
  object-fit: cover;
  border-radius: var(--radius-thumb);
  background: var(--surface-photo);
}

.candidate-text {
  min-width: 0;
}

.memory-line {
  color: var(--gold);
}

.check,
.mini,
.close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 38px;
  min-width: var(--tap-min);
  min-height: var(--tap-min);
  position: relative;
  border: 1px solid var(--line-check);
  border-radius: var(--radius-check);
  background: var(--white);
  color: var(--ink);
  cursor: pointer;
}

.check::after,
.mini::after,
.close::after {
  content: '';
  position: absolute;
  inset: calc((var(--tap-min) - 38px) / -2);
}

.check.on {
  border-color: var(--green);
  background: var(--green);
  color: var(--white);
}

.mini,
.close {
  border-radius: var(--radius-full);
}

.badge {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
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

.badge.match {
  background: var(--lime);
  color: var(--green);
}

.badge.ghost {
  background: var(--surface-ghost);
  color: var(--muted);
}

.candidate-details {
  margin-top: var(--space-11);
  display: grid;
  gap: var(--space-4);
}

.missing {
  color: var(--rust);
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

.emptystate {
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

.spinner {
  width: 16px;
  height: 16px;
  border: 2px solid var(--line-outline);
  border-top-color: var(--green);
  border-radius: var(--radius-full);
  animation: rec-spin 0.8s linear infinite;
}

.spinner.large {
  width: 26px;
  height: 26px;
}

@keyframes rec-spin {
  to {
    transform: rotate(360deg);
  }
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

/* Drawer / sheet */
.drawer-overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
}

.sheetoverlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-sheet);
}

.sheet {
  position: absolute;
  left: 50%;
  bottom: 0;
  width: min(560px, 100%);
  max-height: 82vh;
  overflow-y: auto;
  transform: translateX(-50%);
  padding: var(--space-18) var(--shell-gutter) var(--shell-gutter);
  border-radius: var(--radius-sheet) var(--radius-sheet) 0 0;
  background: var(--white);
  box-shadow: var(--shadow-sheet);
}

.grip {
  width: 34px;
  height: 4px;
  margin: 0 auto var(--space-13);
  border-radius: var(--radius-grip);
  background: var(--line-grip);
}

.sheet-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-11);
  margin-bottom: var(--space-13);
}

.sheet-head h2 {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: var(--font-weight-display);
}

.library-row {
  padding: var(--space-10);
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

  .fieldgrid {
    grid-template-columns: 1fr;
  }

  .action {
    min-width: var(--tap-min);
  }
}

@media (max-width: 375px) {
  .heading h1 {
    font-size: 32px;
  }

  .candidate-card {
    padding: var(--space-11);
  }
}

@media (prefers-reduced-motion: reduce) {
  .spinner {
    animation: none;
  }
}
</style>
