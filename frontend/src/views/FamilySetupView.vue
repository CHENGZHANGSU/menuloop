<!--
  UI02 — Account setup: create or join a household.

  DESIGN SOURCE: the project prototype, screens 3–6 of the "Account & household"
  group.
    Screen 3  Create or join a household   → the page itself
    Screen 4  Create household drawer      → the bottom sheet behind "Create household"
    Screen 5  Accept household invitation  → the confirm dialog behind "Join household"
    Screen 6  Expired invitation           → the 40402 state of the join card

  WHY SCREEN 5 IS A CONFIRMATION, NOT A PREVIEW
  ---------------------------------------------
  The prototype's dialog repeats the household it is about to join ("The Park
  household · 3 members · Invited by Alex"). There is no endpoint that previews
  an invite code — `POST /api/families/join` either joins or fails (contract 02
  §A) — so the dialog confirms the code the user typed instead of inventing a
  household name and member count the server never sent.

  WHY SCREEN 6 IS A STATE, NOT A ROUTE
  ------------------------------------
  40402 ("Invalid invite code") means the code in front of the user is dead. The
  prototype renders that as its own screen with a "Try another code" exit, and
  that is exactly what happens here — but as component state, so the guard and
  the route table stay untouched and the back button cannot reopen a dead code.

  SELF-CONTAINED ON PURPOSE
  -------------------------
  `src/components/` is still empty (FE-0 stopped before the design system), so
  no ML* component is imported and no stylesheet outside this file is required.
  Markup keeps the prototype's class names (`.toolbar`, `.housecard`, `.field`,
  `.input`, `.action`, `.sheet`, `.dialog`, `.empty-art`) and its Phosphor icon
  names (`.ph ph-house-line` …) so a later ML* swap replaces elements, not the
  layout. Every colour comes from `assets/styles/tokens.css`; no hex lives here.
-->

<template>
  <div class="setup-screen">
    <!-- ==================================================================== *
     * Create success — reveal the invite code (UI02 requirement)
     *
     * `02-前端需求-Vue/页面与路由.md` UI02 requires showing the invite code after
     * a successful create and guiding the user to invite members.
     * The artwork and the dark code card follow prototype Screen 8 ("Generate and
     * share invitation"), which is where the product already shows a code.
     * ==================================================================== -->
    <main v-if="mode === 'created'" class="setup-main">
      <div class="toolbar">
        <div class="logo">
          <span class="mark">
            <svg class="ph ph-bowl-food" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M2.75 11.5h18.5a9.25 9.25 0 0 1-18.5 0z" />
              <path d="M6.5 21h11" />
              <path d="M8.75 8.5c0-1.6 1.75-1.6 1.75-3.2M12 8.5c0-1.6 1.75-1.6 1.75-3.2M15.25 8.5c0-1.6 1.75-1.6 1.75-3.2" />
            </svg>
          </span>
          {{ copy.appName }}
        </div>
        <span class="toplabel">{{ copy.accountSetup }}</span>
      </div>

      <div class="heading">
        <h1>{{ copy.createdTitle }}</h1>
        <p>{{ copy.createdSubtitle }}</p>
      </div>

      <div class="stack created-stack">
        <div class="card housecard">
          <div class="left">
            <span class="iconbox soft">
              <svg class="ph ph-ticket" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M3 9.5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v.6a2.4 2.4 0 0 0 0 3.8v.6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-.6a2.4 2.4 0 0 0 0-3.8z" />
                <path d="M14.5 8v1.6M14.5 11.2v1.6M14.5 14.4V16" />
              </svg>
            </span>
            <div>
              <h3>{{ createdFamily?.name }}</h3>
              <p class="sub">{{ copy.createdSubtitle }}</p>
            </div>
          </div>
        </div>

        <!-- The code itself. `select-all` on focus so a user whose clipboard is
             blocked can still copy it by hand. -->
        <div class="card dark row code-card">
          <div>
            <div class="kicker">{{ copy.createdKicker }}</div>
            <div class="metric code-value">{{ createdFamily?.inviteCode }}</div>
          </div>
          <svg class="ph ph-ticket" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M3 9.5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v.6a2.4 2.4 0 0 0 0 3.8v.6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-.6a2.4 2.4 0 0 0 0-3.8z" />
            <path d="M14.5 8v1.6M14.5 11.2v1.6M14.5 14.4V16" />
          </svg>
        </div>

        <p class="fieldnote">{{ copy.createdNote }}</p>

        <button type="button" class="action outline" @click="copyInviteCode">
          <svg class="ph ph-link" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M10 13.5a3.5 3.5 0 0 0 5 0l3-3a3.5 3.5 0 0 0-5-5l-1.2 1.2" />
            <path d="M14 10.5a3.5 3.5 0 0 0-5 0l-3 3a3.5 3.5 0 0 0 5 5l1.2-1.2" />
          </svg>
          {{ codeCopied ? copy.copied : copy.copyCode }}
        </button>
      </div>

      <div class="footer">
        <button type="button" class="action" @click="continueToHome">
          <svg class="ph ph-arrow-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M4 12h15" />
            <path d="M13 6l6 6-6 6" />
          </svg>
          {{ copy.continueToHome }}
        </button>
      </div>
    </main>

    <!-- ==================================================================== *
     * Screen 6 — the invite code cannot be used (40402)
     * ==================================================================== -->
    <main v-else-if="mode === 'expired'" class="setup-main">
      <div class="toolbar">
        <button type="button" class="circle" :aria-label="copy.backToJoin" @click="backToJoin">
          <svg class="ph ph-arrow-left" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M20 12H5" />
            <path d="M11 6l-6 6 6 6" />
          </svg>
        </button>
        <span class="toplabel page">{{ copy.joinTitle }}</span>
        <span class="toolbar-spacer" aria-hidden="true"></span>
      </div>

      <div class="heading">
        <h1>{{ copy.expiredTitle }}</h1>
        <p>{{ copy.expiredSubtitle }}</p>
      </div>

      <div class="stack expired-stack">
        <div class="empty-art" aria-hidden="true">
          <svg class="ph ph-ticket" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M3 9.5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v.6a2.4 2.4 0 0 0 0 3.8v.6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-.6a2.4 2.4 0 0 0 0-3.8z" />
            <path d="M14.5 8v1.6M14.5 11.2v1.6M14.5 14.4V16" />
          </svg>
        </div>

        <div class="card expired-card">
          <h3>{{ copy.expiredCardTitle }}</h3>
          <p class="sub">{{ copy.expiredCardBody }}</p>
        </div>

        <div class="field">
          <span id="setup-expired-label" class="fieldlabel">{{ copy.inviteCode }}</span>
          <div class="input">
            <input
              id="setup-expired-code"
              :value="expiredCode"
              type="text"
              readonly
              aria-labelledby="setup-expired-label"
            />
            <svg class="ph ph-warning-circle" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <circle cx="12" cy="12" r="9" />
              <path d="M12 7.5v5.5" />
              <path d="M12 16.4h.01" />
            </svg>
          </div>
        </div>

        <p class="fieldnote">{{ copy.expiredNote }}</p>
      </div>

      <div class="footer">
        <button ref="tryAnotherButton" type="button" class="action outline" @click="backToJoin">
          <svg class="ph ph-arrow-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M4 12h15" />
            <path d="M13 6l6 6-6 6" />
          </svg>
          {{ copy.tryAnotherCode }}
        </button>
      </div>
    </main>

    <!-- ==================================================================== *
     * Screen 3 — create or join a household
     * ==================================================================== -->
    <main v-else class="setup-main">
      <div class="toolbar">
        <div class="logo">
          <span class="mark">
            <svg class="ph ph-bowl-food" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M2.75 11.5h18.5a9.25 9.25 0 0 1-18.5 0z" />
              <path d="M6.5 21h11" />
              <path d="M8.75 8.5c0-1.6 1.75-1.6 1.75-3.2M12 8.5c0-1.6 1.75-1.6 1.75-3.2M15.25 8.5c0-1.6 1.75-1.6 1.75-3.2" />
            </svg>
          </span>
          {{ copy.appName }}
        </div>
        <span class="toplabel">{{ copy.accountSetup }}</span>
      </div>

      <!-- The prototype's photo is a base64 sprite that must not be re-inlined
           (contract 12 §2.1). The frame keeps the prototype geometry and the
           placeholder surface `--surface-photo` is literally `.photo`'s own
           background, so the block still reads as artwork, not as an empty box. -->
      <div class="photo hero-photo" role="presentation">
        <svg class="ph ph-bowl-food" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
          <path d="M2.75 11.5h18.5a9.25 9.25 0 0 1-18.5 0z" />
          <path d="M6.5 21h11" />
          <path d="M8.75 8.5c0-1.6 1.75-1.6 1.75-3.2M12 8.5c0-1.6 1.75-1.6 1.75-3.2M15.25 8.5c0-1.6 1.75-1.6 1.75-3.2" />
        </svg>
      </div>

      <div class="heading">
        <h1>{{ copy.headingLine1 }}<br />{{ copy.headingLine2 }}</h1>
        <p>{{ copy.subtitle }}</p>
      </div>

      <div class="stack">
        <!-- ---------- Create a household ---------- -->
        <div class="card housecard">
          <div class="left">
            <span class="iconbox" aria-hidden="true">
              <svg class="ph ph-house-line" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M3.5 10.5 12 3.5l8.5 7v9a1.5 1.5 0 0 1-1.5 1.5H5a1.5 1.5 0 0 1-1.5-1.5z" />
                <path d="M9.5 21v-6.5h5V21" />
              </svg>
            </span>
            <div>
              <h3>{{ copy.createTitle }}</h3>
              <p class="sub">{{ copy.createHint }}</p>
            </div>
          </div>
          <div class="spaced">
            <button type="button" class="action" @click="openSheet">
              <svg class="ph ph-plus" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 5v14" />
                <path d="M5 12h14" />
              </svg>
              {{ copy.create }}
            </button>
          </div>
        </div>

        <!-- ---------- Join a household ---------- -->
        <div class="card housecard">
          <div class="left">
            <span class="iconbox soft" aria-hidden="true">
              <svg class="ph ph-ticket" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M3 9.5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v.6a2.4 2.4 0 0 0 0 3.8v.6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-.6a2.4 2.4 0 0 0 0-3.8z" />
                <path d="M14.5 8v1.6M14.5 11.2v1.6M14.5 14.4V16" />
              </svg>
            </span>
            <div>
              <h3>{{ copy.joinTitle }}</h3>
              <p class="sub">{{ copy.joinHint }}</p>
            </div>
          </div>
          <form class="spaced stack" novalidate @submit.prevent="openConfirm">
            <div class="field">
              <label class="fieldlabel" for="setup-invite-code">{{ copy.inviteCode }}</label>
              <div class="input" :class="{ invalid: joinError }">
                <input
                  id="setup-invite-code"
                  ref="inviteInput"
                  v-model="inviteCode"
                  type="text"
                  name="inviteCode"
                  inputmode="text"
                  autocapitalize="characters"
                  autocomplete="off"
                  spellcheck="false"
                  maxlength="12"
                  :placeholder="copy.inviteCodePlaceholder"
                  :aria-invalid="Boolean(joinError)"
                  :aria-describedby="joinError ? 'setup-invite-error' : undefined"
                  @input="joinError = ''"
                />
              </div>
              <p v-if="joinError" id="setup-invite-error" class="fieldnote">{{ joinError }}</p>
            </div>
            <button type="submit" class="action outline" :disabled="submittingJoin">
              <span v-if="submittingJoin" class="spinner" aria-hidden="true"></span>
              <svg v-else class="ph ph-arrow-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M4 12h15" />
                <path d="M13 6l6 6-6 6" />
              </svg>
              {{ submittingJoin ? copy.joining : copy.join }}
            </button>
          </form>
        </div>
      </div>
    </main>

    <!-- ==================================================================== *
     * Screen 4 — create-household sheet
     * ==================================================================== -->
    <div v-if="sheetOpen" class="overlay">
      <div class="sheetoverlay" @click="closeSheet"></div>
      <div
        ref="sheetPanel"
        class="sheet"
        role="dialog"
        aria-modal="true"
        aria-labelledby="setup-sheet-title"
        @keydown="onSheetKeydown"
      >
        <div class="grip" aria-hidden="true"></div>
        <div class="row sheet-head">
          <div class="heading">
            <h2 id="setup-sheet-title">{{ copy.createTitle }}</h2>
            <p>{{ copy.sheetSubtitle }}</p>
          </div>
          <button type="button" class="circle" :aria-label="copy.close" @click="closeSheet">
            <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M6 6l12 12" />
              <path d="M18 6L6 18" />
            </svg>
          </button>
        </div>

        <div class="stack sheet-stack">
          <div class="field">
            <label class="fieldlabel" for="setup-household-name">{{ copy.familyName }}</label>
            <div class="input" :class="{ invalid: nameError }">
              <input
                id="setup-household-name"
                ref="nameInput"
                v-model="householdName"
                type="text"
                name="name"
                autocomplete="organization"
                maxlength="40"
                :placeholder="copy.familyNamePlaceholder"
                :aria-invalid="Boolean(nameError)"
                :aria-describedby="nameError ? 'setup-name-error' : undefined"
                @input="nameError = ''"
              />
              <svg class="ph ph-house-line" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M3.5 10.5 12 3.5l8.5 7v9a1.5 1.5 0 0 1-1.5 1.5H5a1.5 1.5 0 0 1-1.5-1.5z" />
                <path d="M9.5 21v-6.5h5V21" />
              </svg>
            </div>
            <p v-if="nameError" id="setup-name-error" class="fieldnote">{{ nameError }}</p>
          </div>

          <div class="info">
            <svg class="ph ph-users-three" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <circle cx="12" cy="9" r="3.25" />
              <path d="M6.5 19.6c0-3 2.46-5 5.5-5s5.5 2 5.5 5" />
              <circle cx="4.75" cy="11.5" r="2.1" />
              <path d="M1.9 18.6c0-2.2 1.5-3.6 3.6-3.9" />
              <circle cx="19.25" cy="11.5" r="2.1" />
              <path d="M22.1 18.6c0-2.2-1.5-3.6-3.6-3.9" />
            </svg>
            <span>{{ copy.sheetInfo }}</span>
          </div>

          <button type="button" class="action" :disabled="submittingCreate" @click="submitCreate">
            <span v-if="submittingCreate" class="spinner" aria-hidden="true"></span>
            <svg v-else class="ph ph-check" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M5 12.5l4.5 4.5L19 7.5" />
            </svg>
            {{ submittingCreate ? copy.creating : copy.create }}
          </button>
        </div>
      </div>
    </div>

    <!-- ==================================================================== *
     * Screen 5 — join confirmation
     * ==================================================================== -->
    <div v-if="confirmOpen" class="overlay center">
      <div class="sheetoverlay" @click="closeConfirm"></div>
      <div
        ref="dialogPanel"
        class="dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="setup-confirm-title"
        @keydown="onDialogKeydown"
      >
        <div class="row">
          <span class="iconbox" aria-hidden="true">
            <svg class="ph ph-users-three" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <circle cx="12" cy="9" r="3.25" />
              <path d="M6.5 19.6c0-3 2.46-5 5.5-5s5.5 2 5.5 5" />
              <circle cx="4.75" cy="11.5" r="2.1" />
              <path d="M1.9 18.6c0-2.2 1.5-3.6 3.6-3.9" />
              <circle cx="19.25" cy="11.5" r="2.1" />
              <path d="M22.1 18.6c0-2.2-1.5-3.6-3.6-3.9" />
            </svg>
          </span>
          <button type="button" class="circle" :aria-label="copy.close" @click="closeConfirm">
            <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M6 6l12 12" />
              <path d="M18 6L6 18" />
            </svg>
          </button>
        </div>

        <div class="heading">
          <h2 id="setup-confirm-title">{{ copy.confirmTitle }}</h2>
          <p>{{ copy.confirmSubtitle }}</p>
        </div>

        <div class="stack confirm-stack">
          <div class="card tint">
            <div class="left">
              <span class="iconbox" aria-hidden="true">
                <svg class="ph ph-ticket" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M3 9.5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v.6a2.4 2.4 0 0 0 0 3.8v.6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-.6a2.4 2.4 0 0 0 0-3.8z" />
                  <path d="M14.5 8v1.6M14.5 11.2v1.6M14.5 14.4V16" />
                </svg>
              </span>
              <div>
                <h3 class="code-value">{{ pendingCode }}</h3>
                <p class="sub">{{ copy.confirmCodeNote }}</p>
              </div>
            </div>
          </div>

          <div class="actions">
            <button type="button" class="action outline" :disabled="submittingJoin" @click="closeConfirm">
              {{ copy.cancel }}
            </button>
            <button ref="confirmButton" type="button" class="action" :disabled="submittingJoin" @click="submitJoin">
              <span v-if="submittingJoin" class="spinner" aria-hidden="true"></span>
              <svg v-else class="ph ph-check" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M5 12.5l4.5 4.5L19 7.5" />
              </svg>
              {{ submittingJoin ? copy.joining : copy.join }}
            </button>
          </div>
        </div>
      </div>
    </div>

    <!-- Minimal toast. `MLToast` does not exist yet; contract 12 §4.1 pins it to
         bottom-right, green, 3200ms — the same surface the login screen uses. -->
    <div v-if="toast" class="setup-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<script setup>
/**
 * UI02 logic.
 *
 * ERROR ROUTING (contract 03 processing table), verified against the running
 * backend before this view was written:
 *
 *   40001 → inline, on the field the message names
 *           ("Family name is required" for create, "Invite code …" for join)
 *   40402 → Screen 6: the code is dead, and that is a screen, not a toast
 *   40910 → the server says we are already in a family while the client still
 *           believes `familyId === null`: refresh the session, then go home
 *   401xx → handled by api/http.js (session teardown); nothing to map here
 *   409xx / 5xx / network → toast, sheet/dialog stays open for a retry
 *
 * SUCCESS: both paths end in `router.push('/')`. The family store patches the
 * auth user with the new `familyId`/`role` before resolving, so the guard sees
 * `hasFamily === true` and lets the navigation through — no reload, no second
 * `/auth/me` round-trip.
 */

import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { t } from '../i18n/en.js'
import { ErrorCode } from '../constants/errorCodes.js'
import { useAuthStore } from '../stores/auth.js'
import { useFamilyStore } from '../stores/family.js'

/**
 * One local alias so the template reads `copy.createTitle` instead of
 * `t.setup.createTitle`. `appName` lives under `t.app` and the two overlay
 * labels under `t.common`, so they are merged in explicitly.
 */
const copy = {
  ...t.setup,
  appName: t.app.name,
  cancel: t.common.cancel,
  close: t.common.close,
}

const auth = useAuthStore()
const family = useFamilyStore()
const router = useRouter()

/* ---------------- screen state ---------------- */

/** @type {import('vue').Ref<'choose'|'expired'|'created'>} Screen 3 / 6 / invite-reveal */
const mode = ref('choose')
const sheetOpen = ref(false)
const confirmOpen = ref(false)

const householdName = ref('')
const inviteCode = ref('')
/** The code that was rejected with 40402 — Screen 6 shows it back to the user. */
const expiredCode = ref('')
/** The code frozen at the moment the confirmation dialog opened. */
const pendingCode = ref('')

/**
 * The household just created, held so the success panel can show its invite code.
 *
 * REQUIRED BY `02-前端需求-Vue/页面与路由.md` UI02: show the invite code after a
 * successful create, and guide the user to invite members.
 * The join path can go straight to `/`, but the create path must not — a brand-new
 * admin who never sees the code has no way to invite anyone until they find the
 * household screen, which is exactly the step this requirement exists to remove.
 *
 * @type {import('vue').Ref<{ name: string, inviteCode: string, id: string }|null>}
 */
const createdFamily = ref(null)
/** Copy-to-clipboard confirmation for the reveal panel. */
const codeCopied = ref(false)

const nameError = ref('')
const joinError = ref('')
const submittingCreate = ref(false)
const submittingJoin = ref(false)

const inviteInput = ref(null)
const nameInput = ref(null)
const sheetPanel = ref(null)
const dialogPanel = ref(null)
const confirmButton = ref(null)
const tryAnotherButton = ref(null)

const overlayOpen = computed(() => sheetOpen.value || confirmOpen.value)

/* ---------------- toast ---------------- */

const toast = ref('')
let toastTimer = null

/**
 * @param {string} message
 */
function showToast(message) {
  if (!message) return
  toast.value = message
  if (toastTimer) clearTimeout(toastTimer)
  // 3200ms is contract 12 §4.1's auto-dismiss window.
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = null
  }, 3200)
}

/* ---------------- overlay plumbing ---------------- */

/** Remembered so focus goes back to the control that opened the overlay. */
let focusOrigin = null

function rememberFocus() {
  focusOrigin = typeof document !== 'undefined' ? document.activeElement : null
}

function restoreFocus() {
  if (focusOrigin && typeof focusOrigin.focus === 'function') focusOrigin.focus()
  focusOrigin = null
}

/**
 * Escape closes the topmost overlay. Bound on `window` because the panel may not
 * hold focus yet on the very first frame.
 *
 * @param {KeyboardEvent} event
 */
function onWindowKeydown(event) {
  if (event.key !== 'Escape') return
  if (confirmOpen.value) closeConfirm()
  else if (sheetOpen.value) closeSheet()
}

/**
 * Keep Tab inside the open panel — an aria-modal overlay that lets focus escape
 * to the page behind it is worse than no dialog at all.
 *
 * @param {KeyboardEvent} event
 * @param {HTMLElement|null} panel
 */
function trapTab(event, panel) {
  if (event.key !== 'Tab') return
  const selector =
    'button:not([disabled]), input:not([disabled]), select, textarea, [href], [tabindex]:not([tabindex="-1"])'
  const nodes = Array.from(panel?.querySelectorAll(selector) || [])
  if (nodes.length === 0) return
  const first = nodes[0]
  const last = nodes[nodes.length - 1]
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first.focus()
  }
}

/** @param {KeyboardEvent} event */
function onSheetKeydown(event) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    closeSheet()
    return
  }
  trapTab(event, sheetPanel.value)
}

/** @param {KeyboardEvent} event */
function onDialogKeydown(event) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    closeConfirm()
    return
  }
  trapTab(event, dialogPanel.value)
}

// Lock the page behind the overlay and keep Escape wired only while it matters.
watch(overlayOpen, (open) => {
  if (typeof document !== 'undefined') document.body.style.overflow = open ? 'hidden' : ''
  if (typeof window === 'undefined') return
  if (open) window.addEventListener('keydown', onWindowKeydown)
  else window.removeEventListener('keydown', onWindowKeydown)
})

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
  if (typeof document !== 'undefined') document.body.style.overflow = ''
  if (typeof window !== 'undefined') window.removeEventListener('keydown', onWindowKeydown)
})

/* ---------------- create (Screen 4) ---------------- */

async function openSheet() {
  rememberFocus()
  nameError.value = ''
  sheetOpen.value = true
  await nextTick()
  nameInput.value?.focus()
}

function closeSheet() {
  if (submittingCreate.value) return
  sheetOpen.value = false
  restoreFocus()
}

async function submitCreate() {
  if (submittingCreate.value) return

  const name = householdName.value.trim()
  nameError.value = ''

  if (!name) {
    // Cheaper than a round-trip, and identical to the 40001 the server would
    // return for a whitespace-only name (verified).
    nameError.value = copy.errNameRequired
    await nextTick()
    nameInput.value?.focus()
    return
  }

  submittingCreate.value = true
  try {
    const hub = await family.create(name)
    // `family.create` has already patched `auth.user`, so the guard is on our
    // side; no `/auth/me` refresh is needed or wanted here.
    sheetOpen.value = false

    // UI02 requires the invite code to be shown before leaving setup, so the
    // success panel is the destination — not `/`. See `createdFamily`.
    createdFamily.value = {
      id: hub?.id ?? '',
      name: hub?.name ?? name,
      inviteCode: hub?.inviteCode ?? '',
    }
    mode.value = 'created'
  } catch (error) {
    handleCreateError(error)
  } finally {
    submittingCreate.value = false
  }
}

/**
 * @param {any} error an ApiError (see api/ApiError.js)
 */
function handleCreateError(error) {
  const code = Number(error?.code)
  const message = String(error?.message || '')

  if (code === ErrorCode.INVALID_PARAMETERS) {
    nameError.value = message || copy.errNameRequired
    return
  }
  if (code === ErrorCode.ALREADY_IN_FAMILY) {
    sheetOpen.value = false
    recoverIntoExistingFamily(message)
    return
  }
  if (error?.isNetwork) {
    showToast(t.error.network)
    return
  }
  showToast(message || t.toast.familyCreateFailed)
}

/* ---------------- join (Screen 5) ---------------- */

async function openConfirm() {
  joinError.value = ''
  const code = inviteCode.value.trim()

  if (!code) {
    joinError.value = copy.errCodeRequired
    await nextTick()
    inviteInput.value?.focus()
    return
  }

  inviteCode.value = code
  pendingCode.value = code
  rememberFocus()
  confirmOpen.value = true
  await nextTick()
  confirmButton.value?.focus()
}

function closeConfirm() {
  if (submittingJoin.value) return
  confirmOpen.value = false
  restoreFocus()
}

async function submitJoin() {
  if (submittingJoin.value) return
  submittingJoin.value = true
  try {
    await family.join(pendingCode.value)
    confirmOpen.value = false
    await router.push('/')
  } catch (error) {
    handleJoinError(error)
  } finally {
    submittingJoin.value = false
  }
}

/**
 * @param {any} error
 */
function handleJoinError(error) {
  const code = Number(error?.code)
  const message = String(error?.message || '')

  // 40402 — the code is unusable. Screen 6 is the prototype's dedicated answer.
  if (code === ErrorCode.INVALID_INVITE_CODE) {
    confirmOpen.value = false
    showExpired(pendingCode.value)
    return
  }

  if (code === ErrorCode.INVALID_PARAMETERS) {
    confirmOpen.value = false
    joinError.value = message || copy.errCodeRequired
    nextTick(() => inviteInput.value?.focus())
    return
  }

  if (code === ErrorCode.ALREADY_IN_FAMILY) {
    confirmOpen.value = false
    recoverIntoExistingFamily(message)
    return
  }

  if (error?.isNetwork) {
    showToast(t.error.network)
    return
  }
  // The dialog stays open: the code itself was fine enough to submit, so a
  // 409xx/5xx is worth one more tap rather than a retype.
  showToast(message || t.toast.familyJoinFailed)
}

/* ---------------- Screen 6 ---------------- */

/**
 * @param {string} code the rejected code
 */
async function showExpired(code) {
  expiredCode.value = code
  joinError.value = ''
  inviteCode.value = ''
  mode.value = 'expired'
  rememberFocus()
  await nextTick()
  tryAnotherButton.value?.focus()
}

async function backToJoin() {
  mode.value = 'choose'
  expiredCode.value = ''
  joinError.value = ''
  inviteCode.value = ''
  await nextTick()
  inviteInput.value?.focus()
}

/* ---------------- create success (invite-code reveal) ---------------- */

/**
 * Copy the invite code to the clipboard.
 *
 * `navigator.clipboard` is unavailable on http:// origins other than localhost
 * (and in some embedded webviews), so the failure path is a real path here, not
 * defensive noise: the code stays visible and selectable on screen either way.
 */
async function copyInviteCode() {
  const code = createdFamily.value?.inviteCode
  if (!code) return
  try {
    await navigator.clipboard.writeText(code)
    codeCopied.value = true
    showToast(copy.copied)
    window.setTimeout(() => {
      codeCopied.value = false
    }, 2200)
  } catch {
    // The reveal panel still shows the code — say so instead of pretending.
    showToast(copy.copyFailed)
  }
}

/** Leave setup for the app proper. The guard already treats us as having a family. */
async function continueToHome() {
  await router.push('/')
}

/* ---------------- shared recovery ---------------- */

/**
 * 40910 means the server already has a family for this account while the client
 * still holds `familyId: null`. Pushing '/' alone would bounce straight back to
 * /setup (the guard reads the stale store), so the session is refreshed first —
 * then the guard has the familyId it needs. If the refresh fails the user stays
 * here with an explanation, which is still better than a redirect loop.
 *
 * @param {string} message the backend's message
 */
async function recoverIntoExistingFamily(message) {
  showToast(message || t.error.generic)
  try {
    await auth.restore()
  } catch {
    // Offline: keep the current screen, the toast already explained why.
    return
  }
  if (auth.hasFamily) await router.push('/')
}
</script>

<style>
/* ------------------------------------------------------------------ *
 * UI02 — scoped by the `.setup-screen` root, in the same spirit as
 * `auth.css`: the app shell (`main.css`) belongs to another file-owner,
 * so nothing here may restyle `body` or `:root`.
 *
 * Contract 12 §6 rules honoured: no UI library, no icon font, no bare
 * hex (every colour is a `tokens.css` variable), breakpoints only at
 * 690px / 375px, touch targets at least `--tap-min`.
 * ------------------------------------------------------------------ */

/* 1. Icon shim ------------------------------------------------------------
   In the prototype `.ph` is a Phosphor *icon-font* ligature slot. Here the
   class names wrap inline SVG (contract 12 §2.1: no 196 KB icon font), so this
   block lets every `font-size` below keep working as a size control. */

.setup-screen .ph {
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

.setup-screen {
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

.setup-screen *,
.setup-screen *::before,
.setup-screen *::after {
  box-sizing: border-box;
}

/* Scoped under `.setup-screen` like every other rule in this block. A bare
   `.setup-main` would be a global class name that any future screen could
   collide with, and this stylesheet is not `scoped` (it must reach the
   dialog/sheet portals that render outside the component root). */
.setup-screen .setup-main {
  flex: 1 1 auto;
  display: flex;
  flex-direction: column;
  width: 100%;
  max-width: 430px;
  margin: 0 auto;
  padding: 0 var(--shell-gutter) var(--space-24);
}

/* Prototype global resets, re-declared scoped. */
.setup-screen h1,
.setup-screen h2,
.setup-screen h3,
.setup-screen p {
  margin: 0;
}

.setup-screen button,
.setup-screen input {
  font: inherit;
  color: inherit;
}

.setup-screen button {
  padding: 0;
  border: 0;
  background: none;
  cursor: pointer;
}

.setup-screen button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.setup-screen :focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

/* 3. Toolbar ------------------------------------------------------------- */

.setup-screen .toolbar {
  height: var(--toolbar-height);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
}

.setup-screen .logo {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  font-family: var(--font-display);
  font-size: 22px;
  font-weight: var(--font-weight-display-strong);
  letter-spacing: -0.9px;
}

.setup-screen .mark {
  display: grid;
  place-items: center;
  flex: none;
  width: 32px;
  height: 32px;
  border-radius: var(--radius-mark);
  background: var(--green);
  color: var(--on-mark);
}

.setup-screen .mark .ph {
  font-size: 20px;
}

.setup-screen .toplabel {
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.25px;
}

.setup-screen .toplabel.page {
  color: var(--ink);
  font-size: 13px;
}

/* The prototype's back circle is 38px; contract 05 §10 wants a 44px touch
   target, so the glyph keeps its size and the circle grows to --tap-min. */
.setup-screen .circle {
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

.setup-screen .circle:hover {
  background: var(--mint);
}

.setup-screen .circle .ph {
  font-size: 19px;
}

/* Holds the title centred on Screen 6 without the prototype's magic `38px`. */
.setup-screen .toolbar-spacer {
  flex: none;
  width: var(--tap-min);
}

/* 4. Hero photo ----------------------------------------------------------
   DEVIATION: the prototype fills this frame with a base64 WebP sprite
   (~670 KB of the 2 MB file). That asset is not in the repo and must not be
   re-inlined (contract 12 §2.1). The frame keeps the prototype's height, radius
   and placeholder surface and carries a token-only wash plus the brand glyph. */

.setup-screen .photo {
  display: block;
  position: relative;
  overflow: hidden;
  isolation: isolate;
  background: var(--surface-photo);
}

.setup-screen .hero-photo {
  height: 156px;
  margin-top: var(--space-11);
  border-radius: var(--radius-hero);
}

.setup-screen .hero-photo::before {
  content: '';
  position: absolute;
  inset: 0;
  background:
    radial-gradient(circle at 82% 8%, var(--lime) 0%, transparent 54%),
    radial-gradient(circle at 8% 92%, var(--mint) 0%, transparent 58%);
  opacity: 0.85;
}

.setup-screen .hero-photo .ph {
  position: absolute;
  right: var(--space-14);
  bottom: -18px;
  font-size: 132px;
  color: var(--green);
  opacity: 0.16;
}

/* 5. Heading ------------------------------------------------------------- */

.setup-screen .heading {
  margin: 16px 0 17px;
}

.setup-screen .heading h1,
.setup-screen .heading h2 {
  font-family: var(--font-display);
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
}

.setup-screen .heading h1 {
  font-size: 43px;
  letter-spacing: var(--tracking-display);
}

/* `.sheet h2` / `.dialog h2` in the prototype are 33px, not the 28px base. */
.setup-screen .heading h2 {
  font-size: 33px;
  letter-spacing: -0.75px;
}

.setup-screen .heading p {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

/* 6. Layout primitives --------------------------------------------------- */

.setup-screen .stack {
  display: grid;
  gap: var(--space-10);
}

.setup-screen .row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
}

.setup-screen .left {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.setup-screen .spaced {
  margin-top: 17px;
}

.setup-screen .card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.setup-screen .card.housecard {
  padding: 17px;
}

.setup-screen .card.tint {
  background: var(--mint);
  border-color: var(--line-tint);
}

/* Dark card — prototype `.card.dark` (used by Screen 8's invite-code panel, and
   by the create-success reveal). Values are the prototype's, via tokens. */
.setup-screen .card.dark {
  background: var(--green);
  border-color: var(--green);
  color: var(--white);
}

.setup-screen .card.dark p,
.setup-screen .card.dark .small {
  color: var(--text-on-dark);
}

.setup-screen .card.dark .kicker {
  color: var(--kicker-on-dark);
}

/* The tiny uppercase label above the code ("Invite code"). */
.setup-screen .kicker {
  font-size: 10px;
  letter-spacing: 1.1px;
  text-transform: uppercase;
  font-weight: 800;
  color: var(--green);
}

/* Display-sized figure — prototype `.metric`, tuned to the code length. */
.setup-screen .metric {
  font-family: var(--font-display);
  font-size: 29px;
  font-weight: var(--font-weight-display);
  line-height: 1;
}

/* The success panel's code row: text on the left, glyph on the right. */
.setup-screen .code-card {
  align-items: center;
}

.setup-screen .code-card .code-value {
  margin-top: var(--space-8);
  letter-spacing: 4px;
  color: var(--white);
}

/* One clear visual step between the "household is ready" card and the code. */
.setup-screen .created-stack {
  gap: var(--space-13);
}

.setup-screen .card h3 {
  font-size: 14px;
  font-weight: 800;
  line-height: 1.27;
}

.setup-screen .sub {
  margin-top: var(--space-4);
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

/* The invite code is an opaque token: letterspacing keeps it readable and
   tabular figures stop it from dancing when it is re-rendered. */
.setup-screen .code-value {
  font-family: var(--font-body);
  letter-spacing: 1.4px;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.setup-screen .iconbox {
  display: grid;
  place-items: center;
  flex: none;
  width: 39px;
  height: 39px;
  border-radius: var(--radius-iconbox);
  background: var(--mint);
  color: var(--green);
}

.setup-screen .iconbox.soft {
  background: var(--tan);
  color: var(--gold);
}

.setup-screen .iconbox .ph {
  font-size: 20px;
}

.setup-screen .housecard .iconbox {
  width: 47px;
  height: 47px;
  border-radius: var(--radius-card-lg);
}

.setup-screen .dialog .iconbox {
  width: var(--tap-min);
  height: var(--tap-min);
  border-radius: var(--radius-dialog-iconbox);
}

/* 7. Fields -------------------------------------------------------------- */

.setup-screen .field {
  display: grid;
  gap: var(--space-5);
  min-width: 0;
}

.setup-screen .fieldlabel {
  color: var(--ink);
  font-size: 11px;
  font-weight: 800;
}

/* The prototype's `.input` is a div holding text. Here a real <input> sits
   inside it so the control is keyboard reachable and autofill works; height,
   radius, border and typography stay prototype-exact. */
.setup-screen .input {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-8);
  height: 46px;
  /* The prototype pads this control by 12px; the ladder has 11 and 13, so 13 is
     used rather than a bare literal (contract 12 §1 forbids invented values). */
  padding: 0 var(--space-13);
  border: 1px solid var(--line-input);
  border-radius: var(--radius-input);
  background: var(--white);
  color: var(--ink);
  font-size: 13px;
  font-weight: 650;
}

.setup-screen .input input {
  flex: 1 1 auto;
  width: 100%;
  min-width: 0;
  height: 100%;
  padding: 0;
  border: 0;
  background: transparent;
  font: inherit;
  line-height: 1.3;
}

.setup-screen .input input::placeholder {
  color: var(--text-placeholder);
  opacity: 1;
}

.setup-screen .input input:focus {
  outline: none;
}

/* Keyboard focus must stay visible: the wrapper draws the ring so the 46px
   shell reads as one control. */
.setup-screen .input:focus-within {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

.setup-screen .input.invalid {
  border-color: var(--rust);
}

.setup-screen .input .ph {
  flex: none;
  color: var(--muted);
  font-size: 16px;
}

.setup-screen .fieldnote {
  color: var(--rust);
  font-size: 11px;
  font-weight: 750;
}

/* 8. Info note ----------------------------------------------------------- */

.setup-screen .info {
  display: flex;
  align-items: flex-start;
  gap: var(--space-9);
  padding: var(--space-11) var(--space-13);
  border-radius: var(--radius-input);
  background: var(--mint);
  color: var(--green);
  font-size: 11px;
  font-weight: 700;
}

.setup-screen .info .ph {
  flex: none;
  font-size: 16px;
}

/* 9. Actions ------------------------------------------------------------- */

.setup-screen .action {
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
}

.setup-screen .action:hover:not(:disabled) {
  filter: brightness(1.1);
}

.setup-screen .action .ph {
  font-size: 17px;
}

.setup-screen .action.outline {
  background: var(--white);
  color: var(--green);
  border-color: var(--line-outline);
}

.setup-screen .action.outline:hover:not(:disabled) {
  background: var(--surface-hover-outline);
  filter: none;
}

/* Loading: the label and icon swap, the box keeps its height (requirement I06). */
.setup-screen .action .spinner {
  width: 15px;
  height: 15px;
  border: 2px solid currentColor;
  border-top-color: transparent;
  border-radius: var(--radius-full);
  animation: setup-spin 700ms linear infinite;
}

@keyframes setup-spin {
  to {
    transform: rotate(360deg);
  }
}

/* 10. Empty art (Screen 6) ---------------------------------------------- */

.setup-screen .empty-art {
  position: relative;
  height: 122px;
  display: grid;
  place-items: center;
  margin: var(--space-13) 0 var(--space-20);
  border-radius: var(--radius-empty-art);
  background: var(--mint);
  color: var(--green);
  isolation: isolate;
  overflow: hidden;
}

.setup-screen .empty-art::before,
.setup-screen .empty-art::after {
  content: '';
  position: absolute;
  width: 185px;
  height: 185px;
  border: 1px solid var(--ring-empty-art);
  border-radius: var(--radius-full);
  transform: translate(-66px, 68px);
  z-index: -1;
}

.setup-screen .empty-art::after {
  transform: translate(72px, -80px);
  border-color: var(--ring-empty-art-alt);
}

.setup-screen .empty-art .ph {
  font-size: 53px;
}

.setup-screen .expired-stack {
  gap: var(--space-13);
}

.setup-screen .expired-card {
  padding: 20px;
  text-align: center;
}

/* 11. Bottom action bar (Screen 6) -------------------------------------- */

.setup-screen .footer {
  margin-top: auto;
  padding: var(--space-10) 0 var(--space-23);
  padding-bottom: max(23px, env(safe-area-inset-bottom));
}

/* 12. Overlays ----------------------------------------------------------- */

.setup-screen .overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
}

.setup-screen .overlay.center {
  justify-content: center;
  align-items: center;
  padding: 27px;
}

.setup-screen .sheetoverlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-sheet);
}

.setup-screen .sheet {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 430px;
  max-height: calc(100dvh - 32px);
  margin: 0 auto;
  padding: var(--space-11) var(--shell-gutter) var(--space-24);
  border-radius: var(--radius-sheet) var(--radius-sheet) 0 0;
  background: var(--paper);
  box-shadow: 0 -12px 50px var(--shadow-sheet);
  overflow-y: auto;
}

.setup-screen .grip {
  width: 34px;
  height: 4px;
  margin: 0 auto var(--space-13);
  border-radius: var(--radius-grip);
  background: var(--line-grip);
}

.setup-screen .sheet-head {
  align-items: flex-start;
}

.setup-screen .sheet .heading {
  margin: 0 0 var(--space-14);
}

.setup-screen .sheet-stack {
  gap: var(--space-13);
}

.setup-screen .dialog {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 376px;
  padding: 20px;
  border-radius: var(--radius-dialog);
  background: var(--white);
  box-shadow: 0 20px 70px var(--shadow-dialog);
}

.setup-screen .dialog .heading {
  margin: var(--space-13) 0 16px;
}

.setup-screen .confirm-stack {
  gap: var(--space-13);
}

.setup-screen .actions {
  display: flex;
  gap: var(--space-8);
}

.setup-screen .actions > * {
  flex: 1;
}

.setup-screen .actions > *:last-child {
  flex: 1.6;
}

/* 13. Toast — contract 12 §4.1 ------------------------------------------ */

.setup-screen .setup-toast {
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

/* 14. Responsive — contract 12 §3.1: 690px is the primary breakpoint, 375px
   the fine-tune breakpoint. Neither may be changed. --------------------- */

@media (max-width: 690px) {
  .setup-screen .setup-main {
    max-width: none;
  }

  .setup-screen .sheet {
    max-width: none;
  }

  .setup-screen .setup-toast {
    right: 13px;
    max-width: calc(100vw - 26px);
  }
}

@media (max-width: 375px) {
  .setup-screen .setup-main {
    padding-left: var(--space-15);
    padding-right: var(--space-15);
  }

  .setup-screen .sheet {
    padding-left: var(--space-15);
    padding-right: var(--space-15);
  }

  .setup-screen .heading h1 {
    font-size: 39px;
  }

  .setup-screen .heading h2 {
    font-size: 29px;
  }

  .setup-screen .hero-photo {
    height: 132px;
  }

  .setup-screen .hero-photo .ph {
    font-size: 108px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .setup-screen *,
  .setup-screen *::before,
  .setup-screen *::after {
    transition: none !important;
    animation: none !important;
  }
}
</style>
