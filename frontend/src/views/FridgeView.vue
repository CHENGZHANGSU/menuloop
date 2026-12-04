<!--
  UI04 - ingredient inventory / clearance board (route `/fridge`, requirements C01-C09).

  VISUAL SOURCES
    Screen 18  Fridge inventory ............ heading, tabs, use-soon section, add action
    Screen 19  Use-soon board .............. clearance tab, stat cards, unusable expired group
    Screen 20  Add ingredient sheet ........ the add form + its use-by-date hint
    Screen 21  Ingredient detail ........... one card per ingredient, one row per BATCH
    Screen 22  Edit batch drawer ........... quantity / unit / use-by / storage
    Screen 23  Discard batch dialog ........ confirmation + reason
    Screen 24  Search and filter ........... query / category / storageStatus filters
    Screen 25  Empty fridge ................ the contract's verbatim empty sentence
    Screen 66  Network error and Retry ..... error state, existing data is kept
    Screen 67  Loading skeleton ............ the loading state

  THE FOUR RULES BAKED INTO THIS FILE
  -----------------------------------
  1. THE SERVER OWNS THE NUMBERS. `storageStatus`, `remainingDays` and `category`
     are rendered exactly as received. This view never compares a date to
     `Date.now()`, never derives a status and never clamps a negative day count.
     The clearance board's ORDER is the server's order (`/inventory/expiring`
     already sorts `nearExpiry` ascending); the two groups are rendered as two
     groups, never merged or re-sorted here.
  2. `quantity` IS A STRING. It is interpolated verbatim next to its unit, with
     no `parseFloat`, no `Number` conversion and no `toFixed` (iron rule 5).
  3. ALL WRITES ARE ADMIN-ONLY (contract 02 sectionC / 05 section8 / A05). The
     buttons are hidden or disabled for a MEMBER as a courtesy; the backend still
     enforces 40302. `isAdmin` comes from the auth store, never from a local guess.
  4. AI ENTRIES ARE DISABLED, NOT HIDDEN (v1.7.0 ruling C-c). Both P1 entry
     buttons render with `disabled` and the tooltip copy lives in
     `t.fridge.aiUnavailableTooltip` = "AI feature unavailable, use manual mode".
     Clicking them cannot fire a request because the browser blocks it. The
     42201 fallback (ruling C-a) is therefore never reached from these buttons;
     the manual form stays available at all times.

  The markup keeps the prototype's class names (`.heading`, `.card`, `.lineitem`,
  `.iconbox`, `.badge`, `.action`, `.sheet`, `.dialog`, `.empty-art`) and every
  glyph is an inline SVG through `AppIcon` (or a local inline SVG for the few
  Phosphor names the 26-glyph registry does not carry).
-->

<template>
  <AppShell>
    <div class="fridge-view">
      <!-- ================================================================== *
       * Heading + the two tabs (Screen 18 / Screen 19)
       * ================================================================== -->
      <div class="heading">
        <h1>{{ copy.title }}</h1>
        <p class="subtitle">
          {{ activeTab === 'all' ? copy.subtitle : copy.clearanceSubtitle }}
        </p>
      </div>

      <div class="tabs" role="tablist" :aria-label="copy.title">
        <button
          id="fridge-tab-all"
          type="button"
          class="tab"
          :class="{ on: activeTab === 'all' }"
          role="tab"
          :aria-selected="activeTab === 'all'"
          aria-controls="fridge-panel-all"
          @click="selectTab('all')"
        >
          {{ copy.normalTab }}
        </button>
        <button
          id="fridge-tab-use-first"
          type="button"
          class="tab"
          :class="{ on: activeTab === 'useFirst' }"
          role="tab"
          :aria-selected="activeTab === 'useFirst'"
          aria-controls="fridge-panel-use-first"
          @click="selectTab('useFirst')"
        >
          {{ copy.clearanceTab }}
        </button>
      </div>

      <!-- ================================================================== *
       * Tab 1 - All items
       * ================================================================== -->
      <template v-if="activeTab === 'all'">
        <!-- C07 filters: query / category / storageStatus (Screen 24). -->
        <div class="filter-row">
          <div class="field">
            <label class="fieldlabel" for="fridge-query">{{ copy.search }}</label>
            <div style="position: relative">
              <input
                id="fridge-query"
                v-model="queryDraft"
                class="input"
                type="search"
                :placeholder="copy.searchPlaceholder"
                @keyup.enter="applyFilters"
              />
            </div>
          </div>
          <div class="filter-grid">
            <div class="field">
              <label class="fieldlabel" for="fridge-category">{{ copy.category }}</label>
              <select
                id="fridge-category"
                v-model="categoryDraft"
                class="input"
                @change="applyFilters"
              >
                <option value="">{{ copy.allCategories }}</option>
                <option v-for="label in categoryOptions" :key="label.value" :value="label.value">
                  {{ label.text }}
                </option>
              </select>
            </div>
            <div class="field">
              <label class="fieldlabel" for="fridge-status">{{ copy.storageStatusLabel }}</label>
              <select
                id="fridge-status"
                v-model="statusDraft"
                class="input"
                @change="applyFilters"
              >
                <option value="">{{ copy.allStatuses }}</option>
                <option v-for="label in statusOptions" :key="label.value" :value="label.value">
                  {{ label.text }}
                </option>
              </select>
            </div>
          </div>
          <div class="actions">
            <button type="button" class="action" :disabled="inventory.loading" @click="applyFilters">
              <svg class="ph ph-magnifying-glass" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.5 15.5 20 20" />
              </svg>
              {{ copy.search }}
            </button>
            <button type="button" class="action outline" :disabled="inventory.loading" @click="clearFilters">
              {{ copy.clearFilters }}
            </button>
          </div>
        </div>

        <!-- Loading - Screen 67. A real skeleton, not an empty shell. -->
        <template v-if="status === 'loading'">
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

        <!-- Error - Screen 66. Keep any cached list; Retry re-runs the same call. -->
        <div v-else-if="status === 'error'" class="errorstate">
          <div class="empty-art">
            <AppIcon name="wifi-slash" />
          </div>
          <div class="card state-card">
            <h3>{{ copy.failedTitle }}</h3>
            <p class="sub">{{ errorMessage }}</p>
          </div>
          <button type="button" class="action full" :disabled="inventory.loading" @click="loadAll">
            <AppIcon name="arrow-clockwise" />
            {{ copy.retry }}
          </button>
        </div>

        <template v-else>
          <!-- Empty - contract 05 section6, verbatim. -->
          <div v-if="!inventory.items.length" class="emptystate">
            <div class="empty-art">
              <AppIcon name="snowflake" />
            </div>
            <div class="card state-card">
              <p class="state-body">{{ copy.empty }}</p>
            </div>
            <button v-if="isAdmin" type="button" class="action full" @click="openAdd">
              <AppIcon name="plus" />
              {{ copy.addTitle }}
            </button>
            <button v-else type="button" class="action full" disabled :title="copy.adminOnly">
              <AppIcon name="plus" />
              {{ copy.addTitle }}
              <span class="ai-hint">{{ copy.adminHint }}</span>
            </button>
          </div>

          <template v-else>
            <!-- C05 teaser: "Use 2 ingredients soon" in the prototype. The count
                 is the size of the SERVER's clearance list, never a local date test. -->
            <div v-if="expiringCount > 0" class="card tint">
              <div class="row">
                <div class="left">
                  <span class="iconbox">
                    <AppIcon name="clock" />
                  </span>
                  <div>
                    <h3>{{ format(copy.useSoonTeaser, { count: expiringCount }) }}</h3>
                    <p class="sub">{{ copy.useSoonHint }}</p>
                  </div>
                </div>
                <RouterLink class="text-link" to="/menu/recommend">
                  {{ copy.findMeals }}
                  <AppIcon name="caret-right" />
                </RouterLink>
              </div>
              <div class="actions">
                <button type="button" class="action full" @click="selectTab('useFirst')">
                  <svg class="ph ph-sparkle" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z" />
                  </svg>
                  {{ copy.clearanceTab }}
                </button>
              </div>
            </div>

            <!-- C03: one card per ingredient, one ROW PER BATCH. Quantities and
                 use-by dates are the server's, shown verbatim. -->
            <template v-for="group in groupedItems" :key="group.key">
              <div class="section-head">
                <h2>{{ group.name }}</h2>
                <span class="badge ghost">{{ format(copy.batchCount, { count: group.batches.length }) }}</span>
              </div>

              <div class="card list ingredient-card">
                <div class="lineitem row">
                  <div class="left">
                    <span class="iconbox" :class="groupTone(group)">
                      <AppIcon :name="groupIcon(group)" />
                    </span>
                    <div>
                      <h3>{{ group.name }}</h3>
                      <p class="sub">
                        {{ categoryLabel(group.batches[0]) }} &middot; {{ locationLabel(group.batches[0]) }}
                      </p>
                    </div>
                  </div>
                </div>

                <div class="batches">
                  <div
                    v-for="batch in group.batches"
                    :key="batch.id"
                    class="batchrow"
                    :class="{ 'expired-line': isExpired(batch) }"
                  >
                    <div class="left">
                      <span class="iconbox" :class="badgeTone(batch)">
                        <AppIcon :name="statusIcon(batch)" />
                      </span>
                      <div>
                        <h3>{{ batch.quantity }} {{ batch.unit }}</h3>
                        <p class="sub">{{ expiryLabel(batch) }} &middot; {{ copy.useBy }} {{ batch.expiryDate }}</p>
                      </div>
                    </div>
                    <div class="row-actions">
                      <span class="badge" :class="badgeTone(batch)">{{ statusLabel(batch) }}</span>
                      <span v-if="isExpired(batch)" class="badge warm">{{ copy.unavailable }}</span>
                      <template v-if="isAdmin">
                        <button
                          type="button"
                          class="mini"
                          :aria-label="format(copy.editBatchOf, { name: batch.ingredientName })"
                          :title="copy.editBatch"
                          @click="openEdit(batch)"
                        >
                          <svg class="ph ph-pencil" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                            <path d="M4 20h4l10-10-4-4L4 16zM14 6l4 4" />
                          </svg>
                        </button>
                        <button
                          type="button"
                          class="mini danger"
                          :aria-label="format(copy.discardBatchOf, { name: batch.ingredientName })"
                          :title="copy.discardBatch"
                          @click="openRemove(batch)"
                        >
                          <svg class="ph ph-trash" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                            <path d="M4.6 7h14.8M9.5 7V4.8h5V7M6.6 7l1 12.2a2 2 0 0 0 2 1.8h4.8a2 2 0 0 0 2-1.8L17.4 7" />
                          </svg>
                        </button>
                      </template>
                    </div>
                  </div>
                </div>
              </div>
            </template>

            <p v-if="!isAdmin" class="small">{{ copy.adminHint }}</p>
          </template>
        </template>
      </template>

      <!-- ================================================================== *
       * Tab 2 - Use first / clearance board (C05)
       * ================================================================== -->
      <div v-else id="fridge-panel-use-first" role="tabpanel" aria-labelledby="fridge-tab-use-first">
        <template v-if="clearanceLoading && !clearanceLoaded">
          <div class="skeleton-lead" role="status" aria-live="polite" aria-busy="true">
            <span class="spinner large" aria-hidden="true"></span>
            <span class="small">{{ copy.loadingTitle }}</span>
          </div>
          <div class="skeleton-stack" aria-hidden="true">
            <div v-for="n in 2" :key="n" class="skeleton-card">
              <div class="skeleton-bar" :style="{ width: `${42 + n * 4}%` }"></div>
              <div class="skeleton-bar short"></div>
            </div>
          </div>
        </template>

        <div v-else-if="clearanceError && !clearanceLoaded" class="errorstate">
          <div class="empty-art">
            <AppIcon name="wifi-slash" />
          </div>
          <div class="card state-card">
            <h3>{{ copy.failedTitle }}</h3>
            <p class="sub">{{ clearanceErrorMessage }}</p>
          </div>
          <button type="button" class="action full" @click="loadClearance">
            <AppIcon name="arrow-clockwise" />
            {{ copy.retry }}
          </button>
        </div>

        <div v-else-if="!hasClearance" class="emptystate">
          <div class="empty-art">
            <AppIcon name="leaf" />
          </div>
          <div class="card state-card">
            <p class="state-body">{{ copy.emptyClearance }}</p>
          </div>
        </div>

        <template v-else>
          <div class="stat-grid">
            <div class="stat">
              <div class="metric">{{ inventory.clearanceBoard.length }}</div>
              <div class="small">{{ copy.nearExpiry }}</div>
            </div>
            <div class="stat">
              <div class="metric">{{ inventory.expiredBatches.length }}</div>
              <div class="small">{{ copy.expired }}</div>
            </div>
          </div>

          <!-- EXPIRED is its own group and is explicitly marked unusable. -->
          <template v-if="inventory.expiredBatches.length">
            <div class="section-head">
              <h2>{{ copy.needsAttention }}</h2>
            </div>
            <div class="info">
              <AppIcon name="warning-circle" />
              <span>{{ copy.expiredHint }}</span>
            </div>
            <div class="card list">
              <div
                v-for="batch in inventory.expiredBatches"
                :key="batch.id"
                class="lineitem expired-line"
              >
                <div class="left">
                  <span class="iconbox warm">
                    <AppIcon name="warning-circle" />
                  </span>
                  <div>
                    <h3>{{ batch.ingredientName }}</h3>
                    <p class="sub">
                      {{ batch.quantity }} {{ batch.unit }} &middot; {{ copy.useBy }} {{ batch.expiryDate }}
                    </p>
                  </div>
                </div>
                <div class="row-actions">
                  <span class="badge warm">{{ copy.expired }}</span>
                  <span class="badge ghost">{{ copy.unavailable }}</span>
                  <template v-if="isAdmin">
                    <button
                      type="button"
                      class="mini danger"
                      :aria-label="format(copy.discardBatchOf, { name: batch.ingredientName })"
                      :title="copy.discardBatch"
                      @click="openRemove(batch)"
                    >
                      <svg class="ph ph-trash" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                        <path d="M4.6 7h14.8M9.5 7V4.8h5V7M6.6 7l1 12.2a2 2 0 0 0 2 1.8h4.8a2 2 0 0 0 2-1.8L17.4 7" />
                      </svg>
                    </button>
                  </template>
                </div>
              </div>
            </div>
          </template>

          <!-- nearExpiry is ALREADY sorted by remainingDays ascending by the
               server. Rendering the array as-is keeps that order. -->
          <template v-if="inventory.clearanceBoard.length">
            <div class="section-head">
              <h2>{{ copy.useFirstHeading }}</h2>
            </div>
            <div class="card list">
              <div v-for="batch in inventory.clearanceBoard" :key="batch.id" class="lineitem">
                <div class="left">
                  <span class="iconbox soft">
                    <AppIcon name="clock" />
                  </span>
                  <div>
                    <h3>{{ batch.ingredientName }}</h3>
                    <p class="sub">
                      {{ batch.quantity }} {{ batch.unit }} &middot; {{ locationLabel(batch) }} &middot; {{ statusLabel(batch) }}
                    </p>
                  </div>
                </div>
                <div class="row-actions">
                  <span class="badge" :class="badgeTone(batch)">{{ expiryLabel(batch) }}</span>
                </div>
              </div>
            </div>
          </template>

          <div class="actions">
            <RouterLink class="action full" to="/menu/recommend">
              <svg class="ph ph-sparkle" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z" />
              </svg>
              {{ copy.planUsable }}
            </RouterLink>
          </div>
        </template>
      </div>

      <!-- ================================================================== *
       * Always-visible actions: manual add + the two disabled P1 entries.
       * Ruling C-c: render them DISABLED with a tooltip, never hide them.
       * ================================================================== -->
      <div class="section-head">
        <h2>{{ copy.quickAdd }}</h2>
      </div>
      <div class="actions">
        <button v-if="isAdmin" type="button" class="action" @click="openAdd">
          <AppIcon name="plus" />
          {{ copy.addTitle }}
        </button>
        <button v-else type="button" class="action" disabled :title="copy.adminOnly">
          <AppIcon name="plus" />
          {{ copy.addTitle }}
        </button>

        <button type="button" class="action outline" disabled :title="copy.aiUnavailableTooltip">
          <svg class="ph ph-microphone" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M9 4.5a3 3 0 0 1 6 0v6a3 3 0 0 1-6 0zM5.8 11a6.2 6.2 0 0 0 12.4 0M12 17.2V21" />
          </svg>
          {{ copy.voiceInput }}
        </button>
        <button type="button" class="action outline" disabled :title="copy.aiUnavailableTooltip">
          <svg class="ph ph-text-cursor" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M5 5h14M12 5v14M9 19h6" />
          </svg>
          {{ copy.naturalInput }}
        </button>
      </div>
      <p class="ai-hint">{{ copy.aiHint }}</p>
    </div>

    <!-- ==================================================================== *
     * Add / edit sheet (Screens 20 and 22). Rendered inside the shell slot so
     * SSR checks see it; `position: fixed` still covers the viewport.
     * ==================================================================== -->
    <div v-if="sheet === 'add' || sheet === 'edit'" class="fridge-overlay">
      <div class="sheetoverlay" @click="closeSheet"></div>
      <div
        class="sheet"
        role="dialog"
        aria-modal="true"
        aria-labelledby="fridge-sheet-title"
        aria-describedby="fridge-sheet-desc"
      >
        <div class="grip" aria-hidden="true"></div>
        <div class="sheet-head">
          <div>
            <h2 id="fridge-sheet-title">{{ sheet === 'add' ? copy.addTitle : copy.editTitle }}</h2>
            <p id="fridge-sheet-desc">{{ sheet === 'add' ? copy.addHint : editSubtitle }}</p>
          </div>
          <button type="button" class="close" :aria-label="copy.close" @click="closeSheet">
            <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M6 6l12 12M18 6 6 18" />
            </svg>
          </button>
        </div>

        <form class="form-stack" @submit.prevent="submitForm">
          <div v-if="sheet === 'add'" class="field">
            <label class="fieldlabel" for="fridge-form-name">{{ copy.name }}</label>
            <input
              id="fridge-form-name"
              v-model="form.ingredientName"
              class="input"
              type="text"
              :placeholder="copy.namePlaceholder"
              autocomplete="off"
            />
          </div>

          <div v-if="sheet === 'add'" class="field">
            <label class="fieldlabel" for="fridge-form-category">{{ copy.category }}</label>
            <select id="fridge-form-category" v-model="form.category" class="input">
              <option value="">{{ copy.selectCategory }}</option>
              <option v-for="label in categoryOptions" :key="label.value" :value="label.value">
                {{ label.text }}
              </option>
            </select>
          </div>

          <div class="form-grid">
            <div class="field">
              <label class="fieldlabel" for="fridge-form-quantity">{{ copy.quantity }}</label>
              <input
                id="fridge-form-quantity"
                v-model="form.quantity"
                class="input"
                type="text"
                inputmode="decimal"
                autocomplete="off"
              />
            </div>
            <div class="field">
              <label class="fieldlabel" for="fridge-form-unit">{{ copy.unit }}</label>
              <select id="fridge-form-unit" v-model="form.unit" class="input">
                <option value="">{{ copy.selectUnit }}</option>
                <option v-for="unit in units" :key="unit" :value="unit">{{ unit }}</option>
              </select>
            </div>
          </div>

          <div class="form-grid">
            <div class="field">
              <label class="fieldlabel" for="fridge-form-expiry">{{ copy.expiryDate }}</label>
              <input id="fridge-form-expiry" v-model="form.expiryDate" class="input" type="date" />
            </div>
            <div class="field">
              <label class="fieldlabel" for="fridge-form-storage">{{ copy.storageLocation }}</label>
              <select id="fridge-form-storage" v-model="form.storageLocation" class="input">
                <option v-for="label in locationOptions" :key="label.value" :value="label.value">
                  {{ label.text }}
                </option>
              </select>
            </div>
          </div>

          <div class="info">
            <AppIcon name="clock" />
            <span>{{ copy.expiryHint }}</span>
          </div>

          <p v-if="formError" class="field-error" role="alert">{{ formError }}</p>

          <button type="submit" class="action full" :disabled="inventory.saving">
            <span v-if="inventory.saving" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="check" />
            {{ sheet === 'add' ? copy.saveIngredient : copy.saveChanges }}
          </button>
        </form>
      </div>
    </div>

    <!-- ==================================================================== *
     * Discard confirmation (Screen 23). DELETE takes no body in contract 02,
     * so the reason select is presentation only and is never sent.
     * ==================================================================== -->
    <div v-if="sheet === 'remove'" class="fridge-overlay">
      <div class="sheetoverlay" @click="closeSheet"></div>
      <div class="dialog-layer">
        <div
          class="dialog"
          role="dialog"
          aria-modal="true"
          aria-labelledby="fridge-remove-title"
          aria-describedby="fridge-remove-desc"
        >
          <div class="dialog-top">
            <span class="iconbox warm">
              <svg class="ph ph-trash" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M4.6 7h14.8M9.5 7V4.8h5V7M6.6 7l1 12.2a2 2 0 0 0 2 1.8h4.8a2 2 0 0 0 2-1.8L17.4 7" />
              </svg>
            </span>
            <button type="button" class="close" :aria-label="copy.close" @click="closeSheet">
              <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M6 6l12 12M18 6 6 18" />
              </svg>
            </button>
          </div>
          <div class="dialog-heading">
            <h2 id="fridge-remove-title">{{ copy.confirmRemove }}</h2>
            <p id="fridge-remove-desc">{{ removeBody }}</p>
          </div>
          <div class="form-stack">
            <div class="field">
              <label class="fieldlabel" for="fridge-remove-reason">{{ copy.reason }}</label>
              <select id="fridge-remove-reason" v-model="removeReason" class="input">
                <option value="past">{{ copy.reasonPastDate }}</option>
                <option value="spoiled">{{ copy.reasonSpoiled }}</option>
                <option value="other">{{ copy.reasonOther }}</option>
              </select>
            </div>
            <p v-if="formError" class="field-error" role="alert">{{ formError }}</p>
            <div class="dialog-actions">
              <button type="button" class="action outline" :disabled="removing" @click="closeSheet">
                {{ copy.cancel }}
              </button>
              <button type="button" class="action danger" :disabled="removing" @click="confirmRemove">
                <span v-if="removing" class="spinner" aria-hidden="true"></span>
                {{ copy.discardBatch }}
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div v-if="toast" class="fridge-toast" :class="{ error: toastIsError }" role="status" aria-live="polite">
      {{ toast }}
    </div>
  </AppShell>
</template>

<script setup>
/**
 * UI04 logic. The store owns the network state; this view owns only the form and
 * overlay state. One request per action, three honest states per list.
 */

import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { t, format, enumLabels } from '../i18n/en.js'
import { useAuthStore } from '../stores/auth.js'
import { useInventoryStore } from '../stores/inventory.js'
import AppShell from '../components/layout/AppShell.vue'
import AppIcon from '../components/common/AppIcon.vue'
import '../assets/styles/fridge.css'

const copy = {
  ...t.fridge,
  close: t.common.close,
  cancel: t.common.cancel,
  search: t.common.search,
  retry: t.common.retry,
  loading: t.common.loading,
  forbidden: t.error.forbidden,
  genericError: t.error.generic,
  adminOnly: t.family.onlyAdmin,
  expiresToday: t.home.expiresToday,
  expiresIn: t.home.expiresIn,
}

const auth = useAuthStore()
const inventory = useInventoryStore()

/** A05: the only source of truth for write access. */
const isAdmin = computed(() => auth.isAdmin)

/* ---------------- enum labels (presentation only) ---------------- */

const categoryOptions = Object.entries(enumLabels.ingredientCategory).map(([value, text]) => ({
  value,
  text,
}))
const statusOptions = Object.entries(enumLabels.storageStatus).map(([value, text]) => ({
  value,
  text,
}))
const locationOptions = Object.entries(enumLabels.storageLocation).map(([value, text]) => ({
  value,
  text,
}))

/** Contract 03 §validation: the unit whitelist. */
const units = ['g', 'kg', 'ml', 'L', 'pc', 'pack', 'bunch', 'tbsp', 'tsp']

/* ---------------- tabs + filters ---------------- */

const activeTab = ref('all')

const queryDraft = ref('')
const categoryDraft = ref('')
const statusDraft = ref('')

const clearanceLoading = ref(false)
const clearanceError = ref(null)
const clearanceLoaded = ref(false)

/** True once the main list has completed at least one request (success or a
 *  failed refresh that kept cached data). Mirrors `clearanceLoaded`. */
const listLoaded = ref(false)

/** Only the server's two groups decide whether the board is empty. */
const hasClearance = computed(
  () =>
    (inventory.expiredBatches?.length ?? 0) > 0 ||
    (inventory.clearanceBoard?.length ?? 0) > 0,
)

/** The teaser count is the size of the server's list, not a local day test. */
const expiringCount = computed(() => inventory.clearanceBoard?.length ?? 0)

function selectTab(tab) {
  activeTab.value = tab
  if (tab === 'useFirst' && !clearanceLoaded.value) loadClearance()
}

async function applyFilters() {
  inventory.setFilters({
    query: queryDraft.value.trim(),
    category: categoryDraft.value,
    storageStatus: statusDraft.value,
  })
  try {
    await inventory.load()
  } catch {
    // `inventory.error` already carries the ApiError; its message is English.
    showToast(errorMessage.value, true)
  }
}

async function clearFilters() {
  queryDraft.value = ''
  categoryDraft.value = ''
  statusDraft.value = ''
  await applyFilters()
}

/* ---------------- page state ---------------- */

/**
 * Derived, never mirrored. A failed REFRESH resolves to `ready` while the old
 * list is still rendered (contract 05 §5: error keeps existing data), so the
 * only way to see the full error page is a first load that produced no data.
 */
const status = computed(() => {
  // A successfully loaded but EMPTY fridge must render the empty state, not a
  // perpetual skeleton. `listLoaded` is the mirror of `clearanceLoaded` below:
  // without it, `items.length === 0` is indistinguishable from "first load in
  // flight" and the empty state is unreachable (contract 05 §6).
  // Non-empty data is always ready regardless of the flag (covers SSR and
  // pre-seeded stores where onMounted has not run).
  if (inventory.items.length) return 'ready'
  if (inventory.loading && !listLoaded.value) return 'loading'
  if (inventory.error && !listLoaded.value) return 'error'
  if (listLoaded.value) return 'ready'
  return 'loading'
})

const errorMessage = computed(() => {
  const message = inventory.error?.message
  return message ? String(message) : copy.genericError
})

const clearanceErrorMessage = computed(() => {
  const message = clearanceError.value?.message
  return message ? String(message) : copy.genericError
})

async function loadAll() {
  try {
    await inventory.load()
    listLoaded.value = true
  } catch {
    // The store recorded it; the view renders the retry branch only when
    // nothing was ever loaded. A failed REFRESH with cached data keeps `ready`.
    if (!inventory.items.length) listLoaded.value = false
  }
}

async function loadClearance() {
  if (clearanceLoading.value) return
  clearanceLoading.value = true
  clearanceError.value = null
  try {
    await inventory.loadExpiring()
    clearanceLoaded.value = true
  } catch (e) {
    clearanceError.value = e
  } finally {
    clearanceLoading.value = false
  }
}

/* ---------------- grouping + display helpers ---------------- */

/**
 * C03: the API returns a FLAT list of batches, so group by ingredient for
 * display. This is presentation grouping only - it never sums quantities, never
 * derives a status and never sorts the server's batches.
 */
const groupedItems = computed(() => {
  const groups = new Map()
  for (const batch of inventory.items) {
    const key = batch.ingredientId || batch.ingredientName || batch.id
    if (!groups.has(key)) {
      groups.set(key, { key, name: batch.ingredientName || copy.unknown, batches: [] })
    }
    groups.get(key).batches.push(batch)
  }
  return [...groups.values()]
})

/** EXPIRED is decided by the server's field, never by a local date comparison. */
function isExpired(batch) {
  return batch?.storageStatus === 'EXPIRED'
}

function statusLabel(batch) {
  return enumLabels.storageStatus[batch?.storageStatus] || copy.unknown
}

function badgeTone(batch) {
  if (isExpired(batch)) return 'warm'
  if (batch?.storageStatus === 'NEAR_EXPIRY') return 'soft'
  return ''
}

function statusIcon(batch) {
  if (isExpired(batch)) return 'warning-circle'
  if (batch?.storageStatus === 'NEAR_EXPIRY') return 'clock'
  return 'leaf'
}

function groupTone(group) {
  const first = group?.batches?.[0]
  return first ? badgeTone(first) : ''
}

function groupIcon(group) {
  const category = group?.batches?.[0]?.category
  if (category === 'VEGETABLE' || category === 'FRUIT') return 'leaf'
  if (category === 'STAPLE') return 'plant'
  return 'basket'
}

/**
 * Badge text for one batch. The NUMBER is the server's `remainingDays`; this
 * only picks which contract string wraps it. A negative value is never clamped
 * because EXPIRED is handled by `storageStatus` first.
 */
function expiryLabel(batch) {
  if (isExpired(batch)) return copy.expired
  const days = Number(batch?.remainingDays)
  if (!Number.isFinite(days)) return ''
  if (days === 0) return copy.expiresToday
  return format(copy.expiresIn, { count: days })
}

function categoryLabel(batch) {
  return enumLabels.ingredientCategory[batch?.category] || copy.unknown
}

function locationLabel(batch) {
  return enumLabels.storageLocation[batch?.storageLocation] || copy.unknown
}

/* ---------------- sheet + form state ---------------- */

const sheet = ref('')
const editingBatch = ref(null)
const formError = ref('')

const emptyForm = () => ({
  ingredientName: '',
  category: '',
  quantity: '',
  unit: '',
  expiryDate: '',
  storageLocation: 'FRIDGE',
})

const form = ref(emptyForm())

const editSubtitle = computed(() => {
  const batch = editingBatch.value
  if (!batch) return ''
  return format(copy.editSubtitle, {
    name: batch.ingredientName || copy.unknown,
    date: batch.expiryDate || copy.unknown,
  })
})

function openAdd() {
  if (!isAdmin.value) return
  form.value = emptyForm()
  formError.value = ''
  sheet.value = 'add'
}

function openEdit(batch) {
  if (!isAdmin.value) return
  editingBatch.value = batch
  // `quantity` is copied as the STRING the server sent. Never converted.
  form.value = {
    ingredientName: batch.ingredientName,
    category: batch.category,
    quantity: batch.quantity,
    unit: batch.unit,
    expiryDate: batch.expiryDate,
    storageLocation: batch.storageLocation || 'FRIDGE',
  }
  formError.value = ''
  sheet.value = 'edit'
}

function closeSheet() {
  if (inventory.saving || removing.value) return
  sheet.value = ''
  editingBatch.value = null
  formError.value = ''
}

async function submitForm() {
  if (!isAdmin.value || inventory.saving) return
  formError.value = ''
  const current = form.value

  // Client-side presence checks only. The backend owns quantity / unit / date
  // validation (40004 / 40005 / 40006) and its English message wins when present.
  if (sheet.value === 'add' && !current.ingredientName.trim()) {
    formError.value = copy.nameRequired
    return
  }
  if (!String(current.quantity).trim()) {
    formError.value = t.error.quantityInvalid
    return
  }
  if (!current.unit) {
    formError.value = t.error.unitInvalid
    return
  }
  if (!current.expiryDate) {
    formError.value = t.error.expiryInvalid
    return
  }
  if (sheet.value === 'add' && !current.category) {
    formError.value = copy.categoryRequired
    return
  }

  try {
    if (sheet.value === 'add') {
      // Every field stays a string, exactly as typed. No parseFloat, no toFixed.
      await inventory.add({
        ingredientName: current.ingredientName.trim(),
        category: current.category,
        quantity: String(current.quantity),
        unit: current.unit,
        expiryDate: current.expiryDate,
        storageLocation: current.storageLocation,
      })
      showToast(copy.added)
    } else {
      await inventory.update(editingBatch.value.id, {
        quantity: String(current.quantity),
        unit: current.unit,
        expiryDate: current.expiryDate,
        storageLocation: current.storageLocation,
      })
      showToast(copy.updated)
    }
    sheet.value = ''
    editingBatch.value = null
    form.value = emptyForm()
    await refreshAll()
  } catch (e) {
    if (e?.code === 40302) {
      showToast(copy.forbidden, true)
    } else if (e?.category === 'VALIDATION' || (e?.code >= 40000 && e?.code < 40100)) {
      // 400xx belongs inline on the form, per contract 05 §5.
      formError.value = e?.message || copy.genericError
    } else {
      showToast(e?.message || copy.genericError, true)
    }
  }
}

/* ---------------- discard dialog ---------------- */

const removing = ref(false)
const removeReason = ref('past')

const removeBody = computed(() => {
  const batch = editingBatch.value
  if (!batch) return ''
  return format(copy.removeBody, {
    name: batch.ingredientName || copy.unknown,
    // `quantity` remains the server's string; no arithmetic, no rounding.
    quantity: batch.quantity,
    unit: batch.unit,
  })
})

function openRemove(batch) {
  if (!isAdmin.value) return
  editingBatch.value = batch
  removeReason.value = 'past'
  formError.value = ''
  sheet.value = 'remove'
}

async function confirmRemove() {
  if (!isAdmin.value || removing.value || !editingBatch.value) return
  removing.value = true
  formError.value = ''
  try {
    // Contract 02 §C: DELETE takes no request body - `removeReason` is local
    // presentation from Screen 23 only and is deliberately not sent.
    await inventory.remove(editingBatch.value.id)
    showToast(copy.removed)
    sheet.value = ''
    editingBatch.value = null
    await refreshAll()
  } catch (e) {
    if (e?.code === 40302) {
      showToast(copy.forbidden, true)
    } else {
      formError.value = e?.message || copy.genericError
    }
  } finally {
    removing.value = false
  }
}

/** After a write, refresh both lists so the two tabs cannot disagree. */
async function refreshAll() {
  await loadAll()
  if (clearanceLoaded.value) await loadClearance()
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

onMounted(() => {
  loadAll()
  loadClearance()
})

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})
</script>
