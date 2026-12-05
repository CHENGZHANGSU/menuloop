<!--
  UI11a — Dietary restrictions editor (route `/family/dietary`).

  SPLIT FROM FamilyView (UI11 restructure, 2026-12):
    The A06 preference editor used to render inline on /family. The household
    screen is now sectioned like the prototype's "Household" screen 7R
    (heading → switch row → members → preference LINKS), and "Dietary
    restrictions" is one of those links. The editor itself — the two group
    cards, the tag editors and the save flow — moved here unchanged in
    behaviour; only the surrounding screen shell is new.

  UNCHANGED RULES (copied from the FamilyView header, still binding here):
    1. The two groups are NOT the same kind of input. `tasteTags` /
       `favoriteIngredients` only shift ranking; `allergies` / `longTermAvoids`
       are hard filters — a dish containing one is dropped from the
       recommendation set, never merely down-ranked. The hard group keeps its
       warm/rust card, shield glyph and "Always applied" badge.
    2. Tags are free text on purpose: there is no "list ingredients" endpoint
       to back a dropdown, so this stays an add/remove tag editor.
    3. The sets are orderless. `PUT /users/me/preferences` takes Set<String>;
       the dirty check compares order-insensitively (see `signature()`).

  DATA (contract 02 §A06): GET/PUT /users/me/preferences via `familyStore`.
  No familyId is sent — the server derives it from the JWT (iron rule 3).
-->

<template>
  <div class="dietary-screen">
    <main class="dietary-main">
      <!-- Toolbar — back arrow returns to /family -->
      <div class="toolbar">
        <button type="button" class="circle" :aria-label="copy.back" @click="goBack">
          <svg class="ph ph-arrow-left" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M20 12H5" />
            <path d="M11 6l-6 6 6 6" />
          </svg>
        </button>
        <span class="toplabel page">{{ copy.dietaryHeading }}</span>
        <span class="toolbar-spacer" aria-hidden="true"></span>
      </div>

      <!-- Heading -->
      <div class="heading">
        <h1>{{ copy.dietaryHeading }}</h1>
        <p>{{ copy.dietarySubheading }}</p>
      </div>

      <p v-if="prefsStatus === 'loading'" class="state-note in-card">{{ copy.prefsLoading }}</p>
      <p v-else-if="prefsStatus === 'error'" class="state-note error in-card">{{ prefsError }}</p>

      <div
        v-for="group in prefGroups"
        :key="group.key"
        class="card pref-group"
        :class="group.key"
      >
        <div class="group-head">
          <span class="iconbox" :class="group.icon">
            <svg
              v-if="group.key === 'hard'"
              class="ph ph-shield-check"
              viewBox="0 0 24 24"
              aria-hidden="true"
              focusable="false"
            >
              <path d="M12 3.2 19 6v5.4c0 4.2-2.8 7.6-7 9.4-4.2-1.8-7-5.2-7-9.4V6z" />
              <path d="m9 12 2.2 2.2L15.4 10" />
            </svg>
            <svg v-else class="ph ph-leaf" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M4.5 19.5c0-8 5.5-13 15-13 0 9-4.6 14-11.4 14-1.5 0-3.6-.4-3.6-1z" />
              <path d="M4.5 19.5C8 16 12 13.4 16 12" />
            </svg>
          </span>
          <div class="group-copy">
            <h3>{{ group.title }}</h3>
            <p class="sub">{{ group.hint }}</p>
          </div>
          <span v-if="group.badge" class="badge warm">{{ group.badge }}</span>
        </div>

        <div v-for="field in group.fields" :key="field.key" class="tagfield">
          <span :id="`pref-label-${field.key}`" class="fieldlabel">{{ field.label }}</span>
          <p class="hintline">{{ field.hint }}</p>

          <div class="taglist">
            <span v-for="(tag, index) in form[field.key]" :key="`${field.key}-${index}-${tag}`" class="tag">
              <span class="tag-text">{{ tagLabel(tag) }}</span>
              <button
                type="button"
                class="tag-remove"
                :aria-label="format(copy.removeTag, { tag: tagLabel(tag) })"
                @click="removeTag(field.key, index)"
              >
                <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M6 6l12 12M18 6L6 18" />
                </svg>
              </button>
            </span>
            <span v-if="form[field.key].length === 0" class="tag-empty">{{ copy.tagEmpty }}</span>
          </div>

          <div class="tag-entry">
            <input
              v-model="drafts[field.key]"
              type="text"
              :placeholder="copy.tagPlaceholder"
              :aria-labelledby="`pref-label-${field.key}`"
              autocomplete="off"
              @keydown.enter.prevent="addTag(field.key)"
            />
            <button
              type="button"
              class="tag-add"
              :disabled="!drafts[field.key].trim()"
              :aria-label="format(copy.addTag, { label: field.label })"
              @click="addTag(field.key)"
            >
              <svg class="ph ph-plus" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 5v14M5 12h14" />
              </svg>
            </button>
          </div>
        </div>
      </div>

      <p v-if="isDirty" class="fieldnote neutral">{{ copy.unsavedHint }}</p>

      <button
        type="button"
        class="action spaced"
        :disabled="!isDirty || familyStore.saving"
        @click="savePrefs"
      >
        <svg v-if="!familyStore.saving" class="ph ph-check" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
          <path d="m5 12.5 4.5 4.5L19 7" />
        </svg>
        <span v-else class="spinner" aria-hidden="true"></span>
        {{ familyStore.saving ? copy.saving : copy.savePreferences }}
      </button>
    </main>

    <!-- Toast — contract 12 §4.1: fixed bottom-right, 3200ms auto-dismiss. -->
    <div v-if="toast" class="dietary-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { format, t } from '../i18n/en.js'
import * as recipeApi from '../api/recipe.js'
import { useFamilyStore } from '../stores/family.js'

const copy = {
  ...t.family,
  back: t.common.back,
  saving: t.common.saving,
  errorGeneric: t.error.generic,
}

const familyStore = useFamilyStore()
const router = useRouter()

/**
 * Return to /family (the screen's Settings-style entry row lives there).
 * History back keeps any nested entry intact; the push fallback covers
 * deep links opened in a fresh tab.
 */
function goBack() {
  if (typeof window !== 'undefined' && window.history.state?.back) {
    router.back()
    return
  }
  router.push('/family')
}

/* ---------------- load state ---------------- */

/**
 * Single status for the one call this screen makes. Unlike /family there is no
 * second block whose failure must be isolated, so a lone status is enough.
 *
 * @type {import('vue').Ref<'loading'|'ready'|'error'>}
 */
const prefsStatus = ref(familyStore.preferences ? 'ready' : 'loading')
const prefsError = ref('')

/* ---------------- preferences ---------------- */

const PREF_KEYS = ['tasteTags', 'favoriteIngredients', 'allergies', 'longTermAvoids']

/** Local draft — plain arrays so the template can v-for and splice by index. */
const form = reactive({
  tasteTags: [],
  favoriteIngredients: [],
  allergies: [],
  longTermAvoids: [],
})

/** Per-field "type then Enter" buffers. */
const drafts = reactive({
  tasteTags: '',
  favoriteIngredients: '',
  allergies: '',
  longTermAvoids: '',
})

/**
 * The two groups. `hard` is allergies + longTermAvoids — the pair the backend
 * treats as a veto — and is rendered in a visually distinct card.
 */
const prefGroups = computed(() => [
  {
    key: 'soft',
    icon: '',
    title: copy.softGroup,
    hint: copy.softGroupHint,
    badge: '',
    fields: [
      { key: 'tasteTags', label: copy.tasteTags, hint: copy.tasteTagsHint },
      { key: 'favoriteIngredients', label: copy.favoriteIngredients, hint: copy.favoritesHint },
    ],
  },
  {
    key: 'hard',
    icon: 'warm',
    title: copy.hardGroup,
    hint: copy.hardGroupHint,
    badge: copy.hardBadge,
    fields: [
      { key: 'allergies', label: copy.allergies, hint: copy.allergiesHint },
      { key: 'longTermAvoids', label: copy.longTermAvoids, hint: copy.longTermAvoidsHint },
    ],
  },
])

/**
 * Order-insensitive fingerprint of a preference set.
 *
 * The endpoint takes `Set<String>`: it dedupes and does not promise order. A
 * naive `JSON.stringify` comparison would therefore report "unsaved changes"
 * on a set the server merely reordered.
 * @param {object} source
 * @returns {string}
 */
function signature(source) {
  return PREF_KEYS.map((key) => {
    const values = Array.isArray(source?.[key]) ? source[key] : []
    return [...new Set(values.map((v) => String(v)))].sort().join('\u0001')
  }).join('\u0002')
}

const savedSignature = ref(signature({}))

const isDirty = computed(() => signature(form) !== savedSignature.value)

/**
 * Replace the draft with what the server holds.
 * @param {object|null} prefs
 */
function applyPreferences(prefs) {
  for (const key of PREF_KEYS) {
    const values = Array.isArray(prefs?.[key]) ? prefs[key] : []
    form[key] = values.map((v) => String(v))
    drafts[key] = ''
  }
  savedSignature.value = signature(form)
}

/** Seed the draft from whatever the store already holds before the fetch lands. */
applyPreferences(familyStore.preferences)

/**
 * @param {string} key one of PREF_KEYS
 * @param {string} tag
 */
function addTag(key) {
  if (!PREF_KEYS.includes(key)) return
  const value = String(drafts[key] ?? '').trim()
  if (!value) return
  // Exact-match dedupe only: these values may be ingredient *ids*, and folding
  // case here could silently rewrite an id the server then fails to resolve.
  if (!form[key].includes(value)) form[key].push(value)
  drafts[key] = ''
}

/**
 * Ingredient-id → name map for DISPLAY ONLY.
 *
 * `favoriteIngredients` / `allergies` / `longTermAvoids` store ingredient IDs
 * (ULIDs) per contract 02 §A06 — rendering them verbatim looks like encrypted
 * strings. Master data is one global paginated call; loaded once on mount and
 * merged into this map. Values typed by hand (free text) are not IDs and pass
 * through unchanged. The draft/form still holds the raw IDs so save() keeps
 * submitting what the server gave us.
 *
 * @type {import('vue').Ref<Record<string, string>>}
 */
const ingredientNames = ref({})

/**
 * What a tag chip shows: the resolved ingredient name when the value is a
 * known id, otherwise the raw value (free-text tags like "MILD").
 * @param {string} tag
 */
function tagLabel(tag) {
  return ingredientNames.value[tag] ?? tag
}

async function loadIngredientNames() {
  try {
    // size=100 covers the preset master data; unknown ids simply keep the raw value.
    const data = await recipeApi.listIngredients({ size: 100 })
    const map = {}
    for (const item of data.items ?? []) {
      map[item.id] = item.name
    }
    ingredientNames.value = map
  } catch {
    // Master data is display sugar — a failure must not break the editor.
    ingredientNames.value = {}
  }
}

/**
 * @param {string} key
 * @param {number} index
 */
function removeTag(key, index) {
  if (!PREF_KEYS.includes(key)) return
  form[key].splice(index, 1)
}

/**
 * Map an ApiError to an English line — the server's message first, our generic
 * line when the error carries none.
 * @param {any} error
 * @param {string} fallback
 * @returns {string}
 */
function describeError(error, fallback) {
  return error?.message || fallback
}

/* ---------------- toast ---------------- */

const toast = ref('')
let toastTimer = null

/** @param {string} message */
function showToast(message) {
  if (!message) return
  toast.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = null
  }, 3200)
}

/* ---------------- save ---------------- */

async function savePrefs() {
  if (familyStore.saving) return
  prefsError.value = ''
  try {
    const saved = await familyStore.savePreferences({
      tasteTags: [...form.tasteTags],
      favoriteIngredients: [...form.favoriteIngredients],
      allergies: [...form.allergies],
      longTermAvoids: [...form.longTermAvoids],
    })
    // The server returns the canonical set (deduped, possibly reordered), so the
    // draft is re-read from it rather than assumed to match what was sent.
    applyPreferences(saved)
    prefsStatus.value = 'ready'
    showToast(copy.saved)
  } catch (error) {
    prefsError.value = describeError(error, copy.prefsFailed)
    prefsStatus.value = 'error'
    showToast(copy.errorGeneric)
  }
}

/* ---------------- lifecycle ---------------- */

onMounted(async () => {
  loadIngredientNames()
  if (prefsStatus.value === 'ready') return
  prefsStatus.value = 'loading'
  prefsError.value = ''
  try {
    await familyStore.loadPreferences()
    applyPreferences(familyStore.preferences)
    prefsStatus.value = 'ready'
  } catch (error) {
    prefsStatus.value = 'error'
    prefsError.value = describeError(error, copy.prefsFailed)
  }
})

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})
</script>

<style>
/* ------------------------------------------------------------------ *
 * UI11a — every selector is scoped under `.dietary-screen`.
 *
 * The block is NOT `scoped` (same convention as FamilyView), so an
 * unqualified `.card {}` here would restyle the entire app. Styles are the
 * preference-editor subset of FamilyView's, renamed to this root.
 * ------------------------------------------------------------------ */

/* 1. Icon shim ------------------------------------------------------------ */

.dietary-screen .ph {
  display: inline-block;
  flex: none;
  width: 1em;
  height: 1em;
  fill: none;
  stroke: currentColor;
  stroke-width: 1.7;
  stroke-linecap: round;
  stroke-linejoin: round;
  vertical-align: middle;
}

/* 2. Screen frame --------------------------------------------------------- */

.dietary-screen {
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
  background: var(--paper);
  color: var(--ink);
  font-family: var(--font-body);
  font-size: 13px;
  line-height: 1.4;
  letter-spacing: -0.1px;
}

.dietary-screen *,
.dietary-screen *::before,
.dietary-screen *::after {
  box-sizing: border-box;
}

.dietary-screen .dietary-main {
  flex: 1 1 auto;
  width: 100%;
  max-width: 430px;
  margin: 0 auto;
  padding: 0 var(--shell-gutter) var(--space-32);
}

.dietary-screen h1,
.dietary-screen h2,
.dietary-screen h3,
.dietary-screen p {
  margin: 0;
}

.dietary-screen button,
.dietary-screen input {
  font: inherit;
  color: inherit;
}

.dietary-screen button {
  padding: 0;
  border: 0;
  background: none;
  cursor: pointer;
}

.dietary-screen button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.dietary-screen :focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

/* Toolbar — the back arrow returns to /family. */
.dietary-screen .toolbar {
  height: var(--toolbar-height);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
}

.dietary-screen .toplabel {
  color: var(--ink);
  font-size: 13px;
  font-weight: 800;
}

.dietary-screen .toolbar-spacer {
  flex: none;
  width: var(--tap-min);
}

.dietary-screen .circle {
  display: grid;
  place-items: center;
  width: var(--tap-min);
  height: var(--tap-min);
  min-width: var(--tap-min);
  border: 1px solid var(--line);
  border-radius: var(--radius-full);
  background: var(--white);
  color: var(--ink);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.dietary-screen .circle:hover {
  background: var(--mint);
}

.dietary-screen .circle .ph {
  font-size: 18px;
}

/* 3. Heading -------------------------------------------------------------- */

.dietary-screen .heading {
  margin: 16px 0 17px;
}

.dietary-screen .heading h1 {
  font-family: var(--font-display);
  font-size: 43px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
  overflow-wrap: anywhere;
}

.dietary-screen .heading p {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

/* 4. Cards, groups and notes ---------------------------------------------- */

.dietary-screen .card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.dietary-screen .pref-group {
  margin-bottom: var(--space-10);
  border-color: var(--line-tint);
}

.dietary-screen .pref-group.hard {
  background: var(--surface-warm-card);
  border-color: var(--line-warm);
}

.dietary-screen .state-note {
  padding: var(--space-13) 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.dietary-screen .state-note.in-card {
  padding: var(--space-13) var(--space-14);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
}

.dietary-screen .state-note.error {
  color: var(--rust);
}

.dietary-screen .fieldnote {
  margin-top: var(--space-8);
  font-size: 11px;
  font-weight: 750;
  line-height: 1.4;
}

.dietary-screen .fieldnote.neutral {
  color: var(--muted);
}

.dietary-screen .group-head {
  display: flex;
  align-items: flex-start;
  gap: var(--space-11);
}

.dietary-screen .group-copy {
  flex: 1 1 auto;
  min-width: 0;
}

.dietary-screen .group-head h3 {
  font-size: 14px;
  font-weight: 800;
  line-height: 1.27;
}

.dietary-screen .group-head .sub {
  margin-top: var(--space-4);
  font-size: 11px;
  line-height: 1.4;
}

.dietary-screen .pref-group.hard .group-copy .sub {
  color: var(--gold);
}

.dietary-screen .group-head .badge {
  flex: none;
}

.dietary-screen .badge {
  display: inline-flex;
  align-items: center;
  gap: var(--space-5);
  white-space: nowrap;
  padding: var(--space-5) var(--space-8);
  border-radius: var(--radius-badge);
  background: var(--mint);
  color: var(--green);
  font-size: 10px;
  font-weight: 800;
}

.dietary-screen .badge.warm {
  background: var(--peach);
  color: var(--rust);
}

.dietary-screen .iconbox {
  display: grid;
  place-items: center;
  flex: none;
  width: 39px;
  height: 39px;
  border-radius: var(--radius-iconbox);
  background: var(--mint);
  color: var(--green);
}

.dietary-screen .iconbox.warm {
  background: var(--peach);
  color: var(--rust);
}

.dietary-screen .iconbox .ph {
  font-size: 20px;
}

/* 5. Tag fields ------------------------------------------------------------ */

.dietary-screen .tagfield {
  margin-top: var(--space-14);
  padding-top: var(--space-13);
  border-top: 1px solid var(--line);
}

.dietary-screen .pref-group.hard .tagfield {
  border-top-color: var(--line-warm);
}

.dietary-screen .fieldlabel {
  display: block;
  color: var(--ink);
  font-size: 11px;
  font-weight: 800;
}

.dietary-screen .hintline {
  margin-top: var(--space-4);
  color: var(--muted);
  font-size: 11px;
  font-weight: 650;
  line-height: 1.4;
}

.dietary-screen .pref-group.hard .hintline {
  color: var(--gold);
}

.dietary-screen .taglist {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  /* Column/row gaps are deliberately larger than the chip's 5px of hit-area
     overflow (see .tag-remove), so no two controls' 44px targets can overlap
     when a long list wraps. */
  gap: var(--space-13);
  margin-top: var(--space-9);
  min-height: var(--space-24);
}

.dietary-screen .tag {
  display: inline-flex;
  align-items: center;
  max-width: 100%;
  min-height: 34px;
  padding: 0 var(--space-6) 0 var(--space-11);
  border-radius: var(--radius-pill);
  background: var(--mint);
  color: var(--green);
  font-size: 11px;
  font-weight: 800;
}

.dietary-screen .pref-group.hard .tag {
  background: var(--peach);
  color: var(--rust);
}

.dietary-screen .tag-text {
  overflow-wrap: anywhere;
}

/* The glyph stays 12px, but the hit area is a full 44px. `-5px` margins pull the
   overflow back out of the chip's 34px box, so the pill keeps its shape while the
   button remains measurable at --tap-min in both axes. */
.dietary-screen .tag-remove {
  display: grid;
  place-items: center;
  flex: none;
  width: var(--tap-min);
  height: var(--tap-min);
  min-width: var(--tap-min);
  margin: calc(var(--space-5) * -1);
  border-radius: var(--radius-full);
  color: currentColor;
}

.dietary-screen .tag-remove:hover {
  background: var(--white);
}

.dietary-screen .tag-remove .ph {
  font-size: 12px;
  stroke-width: 2.2;
}

.dietary-screen .tag-empty {
  color: var(--text-placeholder);
  font-size: 11px;
  font-weight: 650;
}

.dietary-screen .tag-entry {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  margin-top: var(--space-9);
}

.dietary-screen .tag-entry input {
  flex: 1 1 auto;
  min-width: 0;
  height: 46px;
  padding: 0 var(--space-13);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-size: 13px;
  font-weight: 650;
}

.dietary-screen .tag-entry input::placeholder {
  color: var(--text-placeholder);
  opacity: 1;
}

.dietary-screen .tag-entry input:focus {
  outline: none;
}

.dietary-screen .tag-entry input:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 0;
}

.dietary-screen .tag-add {
  display: grid;
  place-items: center;
  flex: none;
  width: var(--tap-min);
  height: var(--tap-min);
  min-width: var(--tap-min);
  border: 1px solid var(--green);
  border-radius: var(--radius-input);
  background: var(--green);
  color: var(--white);
}

.dietary-screen .tag-add:hover:not(:disabled) {
  filter: brightness(1.1);
}

.dietary-screen .pref-group.hard .tag-add {
  border-color: var(--rust);
  background: var(--rust);
}

.dietary-screen .tag-add .ph {
  font-size: 16px;
  stroke-width: 2.2;
}

/* 6. Actions --------------------------------------------------------------- */

.dietary-screen .action {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-8);
  width: 100%;
  min-height: 46px;
  padding: 0 var(--space-14);
  border: 1px solid transparent;
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-size: 13px;
  font-weight: 800;
  text-align: center;
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.dietary-screen .action:hover:not(:disabled) {
  filter: brightness(1.1);
}

.dietary-screen .action .ph {
  font-size: 17px;
}

.dietary-screen .action.spaced {
  margin-top: var(--space-13);
}

.dietary-screen .spinner {
  width: 15px;
  height: 15px;
  border: 2px solid currentColor;
  border-top-color: transparent;
  border-radius: var(--radius-full);
  animation: dietary-spin 700ms linear infinite;
}

@keyframes dietary-spin {
  to {
    transform: rotate(360deg);
  }
}

/* 7. Toast ----------------------------------------------------------------- */

.dietary-screen .dietary-toast {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: var(--z-toast);
  max-width: calc(100vw - 40px);
  padding: var(--space-13) var(--space-15);
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-weight: 800;
  box-shadow: 0 6px 26px var(--shadow-toast);
}

/* 8. Responsive — contract 12 §3.1: 690px primary, 375px fine-tune. --------- */

@media (max-width: 690px) {
  .dietary-screen .dietary-main {
    max-width: none;
  }

  .dietary-screen .dietary-toast {
    right: 13px;
    max-width: calc(100vw - 26px);
  }
}

@media (max-width: 375px) {
  .dietary-screen .dietary-main {
    padding-left: var(--space-15);
    padding-right: var(--space-15);
  }

  .dietary-screen .heading h1 {
    font-size: 39px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .dietary-screen *,
  .dietary-screen *::before,
  .dietary-screen *::after {
    transition: none !important;
    animation: none !important;
  }
}
</style>
