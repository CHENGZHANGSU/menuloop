<!--
  UI11 — Family management (route `/family`).

  RESTRUCTURED (2026-12) to follow the prototype's sectioned "Household" screen:
  the screen is now laid out as
    1. heading          — household name + "{name} · N members" subline
    2. switch row       — the signed-in member + a "Switch" action that signs
                          out and returns to /login (the backend has no
                          session-switch endpoint; decision recorded 2026-12)
    3. Household members — the A04 member list; more than 5 rows collapse
                          behind a "View all N members" link
    4. Taste and preferences — LINK ROWS only now:
                          · Taste memory         → /family/taste (UI12)
                          · Dietary restrictions → /family/dietary (the A06
                            editor moved to its own screen)
                          · Household activity   → /family/stats (UI13)
    5. Invite code (A04, P0) — kept as its own block (decision 2026-12)
    6. Prototype utilities — ONLY in the demo family: Reset demo (A07).
                          The real household never sees this section
                          (decision 2026-12: no Screen library, demo-only reset).

  The A06 requirement ("personal dietary preferences reachable from this
  screen") is still satisfied: the entry point lives here, the editor is one
  tap away. Long-term dish-level preferences remain routed to the A06 settings
  per ruling G-f (TasteMemoryView deep-links to the Dietary restrictions row).

  DESIGN SOURCE (visual only; the copy comes from the requirement):
    Screen 7   Household members & roles      → the page + the member list
    Screen 8   Generate and share invitation  → the invite-code card
    Screen 9   Remove member confirmation     → the remove dialog

  DECISIONS PRESERVED FROM THE ORIGINAL BUILD (now on /family/dietary):
    the soft/hard preference groups are different kinds of input; tags are
    free text on purpose; the sets are orderless (order-insensitive dirty
    check). See DietaryPreferencesView.vue for the full rationale.

  SELF-CONTAINED: no component import. Markup keeps the prototype's class names
  (`.toolbar`, `.card`, `.lineitem`, `.avatar`, `.badge`, `.iconbox`, `.action`,
  `.dialog`) and its Phosphor icon names (`.ph ph-...) wrapping inline SVG, so a
  later ML* swap replaces elements rather than the layout. Every colour is a
  `assets/styles/tokens.css` variable — no hex lives in this file.
-->

<template>
  <div class="family-screen">
    <main class="family-main">
      <!-- ================================================================== *
       * Toolbar — Screen 8's back arrow + page label
       * ================================================================== -->
      <div class="toolbar">
        <button type="button" class="circle" :aria-label="copy.backHome" @click="goHome">
          <svg class="ph ph-arrow-left" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M20 12H5" />
            <path d="M11 6l-6 6 6 6" />
          </svg>
        </button>
        <span class="toplabel page">{{ copy.title }}</span>
        <span class="toolbar-spacer" aria-hidden="true"></span>
      </div>

      <!-- ================================================================== *
       * Heading
       * ================================================================== -->
      <div class="heading">
        <h1>{{ heading }}</h1>
        <p v-if="subtitle">{{ subtitle }}</p>
        <p v-else-if="familyName">{{ familyName }}</p>
      </div>

      <!-- ================================================================== *
       * Switch row (sign out to switch)
       * ================================================================== -->
      <!-- Switch row — the signed-in member + "Switch". There is no
           session-switch endpoint, so Switch signs out and lands on /login;
           the consequence is stated in the confirm dialog. -->
      <div class="card switch-card">
        <div class="left">
          <span class="avatar" :class="selfAvatarTone" aria-hidden="true">
            {{ selfInitial }}
          </span>
          <div class="member-id">
            <h3>{{ selfName }}</h3>
            <p class="sub">{{ isAdmin ? copy.roleAdmin : copy.roleMember }}</p>
          </div>
        </div>
        <button type="button" class="switch-btn" :disabled="switching" @click="askSwitch">
          <span v-if="switching" class="spinner dark" aria-hidden="true"></span>
          <template v-else>{{ copy.switchAction }}</template>
        </button>
      </div>

      <div class="section-head">
        <h2>{{ copy.membersHeading }}</h2>
      </div>

      <div class="card list">
        <p v-if="membersStatus === 'loading'" class="state-note">{{ copy.membersLoading }}</p>
        <p v-else-if="membersStatus === 'error'" class="state-note error">{{ membersError }}</p>
        <p v-else-if="visibleMembers.length === 0" class="state-note">{{ copy.membersEmpty }}</p>

        <div
          v-for="(member, index) in shownMembers"
          v-else
          :key="member.id"
          class="lineitem member"
        >
          <div class="left">
            <span class="avatar" :class="avatarTone(index)" aria-hidden="true">
              {{ initialOf(member.nickname) }}
            </span>
            <div class="member-id">
              <h3>{{ member.nickname || copy.unknownMember }}</h3>
              <p class="sub">
                {{ joinedLabel(member) }}<span v-if="isSelf(member)" class="youmark"> · {{ copy.you }}</span>
              </p>
              <p v-if="isAdmin && blockedReason(member)" class="member-note">
                {{ blockedReason(member) }}
              </p>
            </div>
          </div>

          <div class="member-meta">
            <span class="badge" :class="member.role === 'ADMIN' ? '' : 'ghost'">
              {{ roleLabel(member.role) }}
            </span>

            <!-- ADMIN only. A MEMBER never sees this control at all; the backend
                 would answer 40302 anyway (frontend hiding is a courtesy). -->
            <button
              v-if="isAdmin"
              type="button"
              class="remove-btn"
              :disabled="!familyStore.canRemoveMember(member.id)"
              :aria-label="removeLabel(member)"
              :title="blockedReason(member) || removeLabel(member)"
              @click="askRemove(member)"
            >
              <svg class="ph ph-user-minus" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <circle cx="9.5" cy="8" r="3.25" />
                <path d="M3.5 19.5c0-3.1 2.7-5 6-5 1.1 0 2.1.2 3 .6" />
                <path d="M15.5 16h5" />
              </svg>
            </button>
          </div>
        </div>
      </div>

      <!-- Collapsed overflow: a link-style expander, not a second card. -->
      <button
        v-if="!membersExpanded && hiddenMemberCount > 0"
        type="button"
        class="expander"
        @click="membersExpanded = true"
      >
        {{ format(copy.viewAllMembers, { count: visibleMembers.length }) }}
        <svg class="ph ph-caret-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
          <path d="m9 5 7 7-7 7" />
        </svg>
      </button>

      <p v-if="!isAdmin" class="fieldnote soft-note">{{ copy.onlyAdmin }}</p>

      <!-- ================================================================== *
       * b) Invite code (A04)
       * ================================================================== -->
      <div class="section-head">
        <h2>{{ copy.inviteCode }}</h2>
      </div>

      <div class="card dark code-card">
        <div class="code-main">
          <div class="kicker">{{ copy.inviteCode }}</div>
          <div v-if="inviteCode" class="metric code-value">{{ inviteCode }}</div>
          <div v-else class="metric code-value empty">{{ invitePlaceholder }}</div>
        </div>
        <svg class="ph ph-ticket" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
          <path d="M3 9.5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v.6a2.4 2.4 0 0 0 0 3.8v.6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-.6a2.4 2.4 0 0 0 0-3.8z" />
          <path d="M14.5 8v1.6M14.5 11.2v1.6M14.5 14.4V16" />
        </svg>
      </div>

      <p class="fieldnote neutral">{{ copy.inviteHelp }}</p>

      <template v-if="isAdmin">
        <button
          type="button"
          class="action outline spaced"
          :disabled="refreshing"
          @click="openRefresh"
        >
          <svg class="ph ph-arrows-clockwise" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M20 12a8 8 0 1 1-2.6-5.9" />
            <path d="M20 4v4.4h-4.4" />
          </svg>
          {{ refreshing ? copy.refreshing : copy.refreshInviteCode }}
        </button>
        <!-- The consequence is stated before the click, not only in the dialog. -->
        <p class="fieldnote neutral">{{ copy.inviteResetNote }}</p>
      </template>

      <!-- ================================================================== *
        * c) Taste and preferences — link rows only.
        * The tag editor itself lives on /family/dietary now.
        * ================================================================== -->
      <div class="section-head">
        <h2>{{ copy.prefsSection }}</h2>
      </div>

      <div class="card list linklist">
        <RouterLink class="lineitem linkrow" to="/family/taste">
          <div class="left">
            <span class="iconbox" aria-hidden="true">
              <svg class="ph ph-heart" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 20.2S4 15 4 9.6A4.6 4.6 0 0 1 12 6.7a4.6 4.6 0 0 1 8 2.9C20 15 12 20.2 12 20.2z" />
              </svg>
            </span>
            <div class="member-id">
              <h3>{{ copy.tasteMemoryRow }}</h3>
              <p class="sub">{{ copy.tasteMemoryRowHint }}</p>
            </div>
          </div>
          <span class="rowlink">
            {{ copy.openAction }}
            <svg class="ph ph-caret-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="m9 5 7 7-7 7" />
            </svg>
          </span>
        </RouterLink>

        <RouterLink class="lineitem linkrow" to="/family/dietary">
          <div class="left">
            <span class="iconbox" aria-hidden="true">
              <svg class="ph ph-shield-check" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M12 3.2 19 6v5.4c0 4.2-2.8 7.6-7 9.4-4.2-1.8-7-5.2-7-9.4V6z" />
                <path d="m9 12 2.2 2.2L15.4 10" />
              </svg>
            </span>
            <div class="member-id">
              <h3>{{ copy.dietaryRow }}</h3>
              <p class="sub">{{ copy.dietaryRowHint }}</p>
            </div>
          </div>
          <span class="rowlink">
            {{ copy.editAction }}
            <svg class="ph ph-caret-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="m9 5 7 7-7 7" />
            </svg>
          </span>
        </RouterLink>

        <RouterLink class="lineitem linkrow" to="/family/stats">
          <div class="left">
            <span class="iconbox" aria-hidden="true">
              <svg class="ph ph-clock-counter" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <circle cx="12" cy="12" r="8.4" />
                <path d="M12 7.6V12l3 2" />
              </svg>
            </span>
            <div class="member-id">
              <h3>{{ copy.activityRow }}</h3>
              <p class="sub">{{ copy.activityRowHint }}</p>
            </div>
          </div>
          <span class="rowlink">
            {{ copy.openAction }}
            <svg class="ph ph-caret-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="m9 5 7 7-7 7" />
            </svg>
          </span>
        </RouterLink>

        <RouterLink class="lineitem linkrow" to="/settings">
          <div class="left">
            <span class="iconbox" aria-hidden="true">
              <svg class="ph ph-gear" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <circle cx="12" cy="12" r="3.2" />
                <path d="M19.4 15a1.7 1.7 0 0 0 .3 1.9l.1.1-2.1 2.1-.1-.1a1.7 1.7 0 0 0-1.9-.3 1.7 1.7 0 0 0-1 1.6V21h-3v-.1a1.7 1.7 0 0 0-1.1-1.6 1.7 1.7 0 0 0-1.9.3l-.1.1L6.5 17l.1-.1a1.7 1.7 0 0 0 .3-1.9 1.7 1.7 0 0 0-1.6-1H5v-3h.1a1.7 1.7 0 0 0 1.6-1 1.7 1.7 0 0 0-.3-1.9L6.5 7l2.1-2.1.1.1a1.7 1.7 0 0 0 1.9.3 1.7 1.7 0 0 0 1-1.6V3h3v.1a1.7 1.7 0 0 0 1 1.6 1.7 1.7 0 0 0 1.9-.3l.1-.1L19.7 6.4l-.1.1a1.7 1.7 0 0 0-.3 1.9 1.7 1.7 0 0 0 1.6 1H22v3h-.1a1.7 1.7 0 0 0-1.5 1z" />
              </svg>
            </span>
            <div class="member-id">
              <h3>{{ copy.settingsRow }}</h3>
              <p class="sub">{{ copy.settingsRowHint }}</p>
            </div>
          </div>
          <span class="rowlink">
            {{ copy.openAction }}
            <svg class="ph ph-caret-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="m9 5 7 7-7 7" />
            </svg>
          </span>
        </RouterLink>
      </div>

      <!-- ================================================================== *
        * f) Prototype utilities — demo family only. The real household never
        * sees this section (no Screen library; Reset demo is demo-scoped A07).
        * ================================================================== -->
      <template v-if="familyStore.isDemoFamily">
        <div class="section-head">
          <h2>{{ copy.prototypeSection }}</h2>
        </div>

        <div class="card list linklist">
          <button
            type="button"
            class="lineitem linkrow as-button"
            :disabled="resettingDemo"
            @click="askResetDemo"
          >
            <div class="left">
              <span class="iconbox" aria-hidden="true">
                <svg class="ph ph-arrows-clockwise" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                  <path d="M20 12a8 8 0 1 1-2.6-5.9" />
                  <path d="M20 4v4.4h-4.4" />
                </svg>
              </span>
              <div class="member-id">
                <h3>{{ copy.resetDemoRow }}</h3>
                <p class="sub">{{ copy.resetDemoRowHint }}</p>
              </div>
            </div>
            <span class="rowlink">
              <span v-if="resettingDemo" class="spinner dark" aria-hidden="true"></span>
              <template v-else>{{ copy.resetAction }}</template>
              <svg class="ph ph-caret-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="m9 5 7 7-7 7" />
              </svg>
            </span>
          </button>
        </div>
      </template>    </main>

    <!-- ==================================================================== *
     * Confirmation dialog — states the consequence before it happens.
     * Screen 9 (remove) and the requirement's reset confirmation share it.
     * ==================================================================== -->
    <div v-if="dialog" class="overlay center" role="presentation">
      <div class="sheetoverlay" @click="closeDialog"></div>

      <div
        ref="dialogPanel"
        class="dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="family-dialog-title"
        aria-describedby="family-dialog-body"
        @keydown="onDialogKeydown"
      >
        <div class="dialog-top">
          <span
            class="iconbox"
            :class="dialog.kind === 'refresh' ? 'soft' : dialog.kind === 'switch' || dialog.kind === 'resetDemo' ? '' : 'warm'"
          >
            <svg
              v-if="dialog.kind === 'refresh' || dialog.kind === 'resetDemo'"
              class="ph ph-arrows-clockwise"
              viewBox="0 0 24 24"
              aria-hidden="true"
              focusable="false"
            >
              <path d="M20 12a8 8 0 1 1-2.6-5.9" />
              <path d="M20 4v4.4h-4.4" />
            </svg>
            <svg
              v-else-if="dialog.kind === 'switch'"
              class="ph ph-sign-out"
              viewBox="0 0 24 24"
              aria-hidden="true"
              focusable="false"
            >
              <path d="M14 4h4a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-4" />
              <path d="M4 12h10" />
              <path d="m10 8 4 4-4 4" />
            </svg>
            <svg v-else class="ph ph-user-minus" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <circle cx="9.5" cy="8" r="3.25" />
              <path d="M3.5 19.5c0-3.1 2.7-5 6-5 1.1 0 2.1.2 3 .6" />
              <path d="M15.5 16h5" />
            </svg>
          </span>

          <button ref="cancelButton" type="button" class="circle" :aria-label="copy.cancel" @click="closeDialog">
            <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M6 6l12 12M18 6L6 18" />
            </svg>
          </button>
        </div>

        <div class="dialog-heading">
          <h2 id="family-dialog-title">{{ dialogTitle }}</h2>
          <p id="family-dialog-body">{{ dialogBody }}</p>
        </div>

        <div class="actions">
          <button type="button" class="action outline" :disabled="dialogBusy" @click="closeDialog">
            {{ copy.cancel }}
          </button>
          <button
            type="button"
            class="action"
            :class="dialog.kind === 'refresh' ? '' : dialog.kind === 'switch' || dialog.kind === 'resetDemo' ? 'danger' : ''"
            :disabled="dialogBusy"
            @click="confirmDialog"
          >
            <span v-if="dialogBusy" class="spinner" aria-hidden="true"></span>
            {{ dialogActionLabel }}
          </button>
        </div>
      </div>
    </div>

    <!-- Toast — contract 12 §4.1: fixed bottom-right, 3200ms auto-dismiss. -->
    <div v-if="toast" class="family-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { format, t } from '../i18n/en.js'
import { ErrorCode } from '../constants/errorCodes.js'
import { useAuthStore } from '../stores/auth.js'
import { useFamilyStore } from '../stores/family.js'

/**
 * One local alias so the template reads `copy.members` instead of `t.family.members`.
 * The few labels that live in other branches are merged in explicitly rather than
 * duplicated into the `family` group (which is shared with UI12/UI13).
 */
const copy = {
  ...t.family,
  backHome: t.common.back,
  cancel: t.common.cancel,
  saving: t.common.saving,
  errorGeneric: t.error.generic,
}

const auth = useAuthStore()
const familyStore = useFamilyStore()
const router = useRouter()

const isAdmin = computed(() => auth.isAdmin)

/* ---------------- load state ---------------- */

/**
 * Each block owns its own status so one failed call cannot blank the others.
 *
 * The initial value is derived from the store rather than hard-coded to
 * 'loading': navigating back to /family keeps the store populated, and flashing
 * "Loading members— over a list that is already in memory looks like a reload.
 * Empty store →?genuinely loading.
 *
 * @type {import('vue').Ref<'loading'|'ready'|'error'>}
 */
const householdStatus = ref(familyStore.family ? 'ready' : 'loading')
const membersStatus = ref(familyStore.members?.length ? 'ready' : 'loading')

const membersError = ref('')

/* ---------------- household / members ---------------- */

const familyName = computed(() => familyStore.family?.name ?? '')

/** Store getter — the live code, patched in place by `refreshInviteCode()`. */
const inviteCode = computed(() => familyStore.inviteCode)

/**
 * What the dark card shows when there is no code yet. Distinguishing "still
 * loading" from "the fetch failed" matters: the first resolves itself, the second
 * is the only case where a retry (a page refresh) is the user's next step.
 */
const invitePlaceholder = computed(() => {
  if (householdStatus.value === 'loading') return copy.inviteLoading
  if (householdStatus.value === 'error') return copy.householdFailed
  return copy.inviteMissing
})

/**
 * The member list, with the signed-in user's own row first.
 *
 * Purely a presentation choice: "you" at the top is where a user looks first, and
 * the server's order (oldest first) puts an admin-founder there anyway in a fresh
 * household. The sort is stable and never reorders within a role.
 */
const visibleMembers = computed(() => {
  const list = familyStore.members ?? []
  const me = auth.user?.id
  if (!me) return list
  return [...list].sort((a, b) => (a.id === me ? -1 : 0) - (b.id === me ? -1 : 0))
})

const heading = computed(() => familyName.value || copy.pageTitle)

const subtitle = computed(() => {
  if (membersStatus.value !== 'ready') return ''
  const count = (familyStore.members ?? []).length
  if (count === 0) return ''
  const role = isAdmin.value ? copy.roleAdmin : copy.roleMember
  return format(count === 1 ? copy.subtitleOne : copy.subtitleMany, { count, role })
})

/** @param {'ADMIN'|'MEMBER'|null|undefined} role */
function roleLabel(role) {
  if (role === 'ADMIN') return copy.roleAdmin
  if (role === 'MEMBER') return copy.roleMember
  return copy.roleMember
}

/** @param {object} member */
function isSelf(member) {
  return Boolean(auth.user?.id) && member?.id === auth.user.id
}

const dateFormatter =
  typeof Intl !== 'undefined' && typeof Intl.DateTimeFormat === 'function'
    ? new Intl.DateTimeFormat('en-US', { month: 'short', day: 'numeric', year: 'numeric' })
    : null

/**
 * `joinedAt` is an ISO-8601 timestamp. This is display formatting of a value the
 * server already decided — contract 12 §7 forbids *computing* business values
 * (remaining days, thresholds) locally, not formatting a date for reading.
 *
 * @param {object} member
 * @returns {string}
 */
function joinedLabel(member) {
  const iso = member?.joinedAt
  if (!iso) return copy.joinedUnknown
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return copy.joinedUnknown
  const text = dateFormatter ? dateFormatter.format(date) : date.toISOString().slice(0, 10)
  return format(copy.joined, { date: text })
}

/** @param {string|undefined} nickname */
function initialOf(nickname) {
  const text = (nickname ?? '').trim()
  return text ? text.slice(0, 1).toUpperCase() : '?'
}

/** Deterministic avatar tone, the prototype's `.a1/.a2/.a3` cycle. */
function avatarTone(index) {
  return `a${(index % 3) + 1}`
}

/**
 * Why the remove button is disabled for this row, or '' when it is enabled.
 *
 * Mirrors the two rules the backend enforces, so the button explains itself
 * before the click instead of after a 40920/40921:
 *   40921 — an admin cannot remove themselves
 *   40920 — the last admin cannot be removed
 *
 * @param {object} member
 * @returns {string}
 */
function blockedReason(member) {
  if (!isAdmin.value) return ''
  if (!familyStore.canRemoveMember(member.id)) {
    if (isSelf(member)) return copy.removeSelfNote
    if (member.role === 'ADMIN' && familyStore.adminCount <= 1) return copy.removeLastAdminNote
    return copy.onlyAdmin
  }
  return ''
}

/** @param {object} member */
function removeLabel(member) {
  return format(copy.removeConfirm, { name: member?.nickname || copy.unknownMember })
}

/**
 * Map an ApiError to an English line. The server always sends an English
 * `message`, so that is the default; the three family codes get a friendlier
 * local sentence because they describe a rule, not a failure.
 *
 * @param {any} error
 * @param {string} fallback
 * @returns {string}
 */
function describeError(error, fallback) {
  const code = error?.code
  if (code === ErrorCode.ADMIN_ONLY) return copy.onlyAdmin
  if (code === ErrorCode.LAST_ADMIN) return copy.removeLastAdminNote
  if (code === ErrorCode.SELF_REMOVAL) return copy.removeSelfNote
  if (code === ErrorCode.FAMILY_ISOLATED) return fallback
  return error?.message || fallback
}

/* ---------------- collapsed member list ---------------- */

/**
 * More than MEMBER_COLLAPSE members collapse behind a "View all N members"
 * link (prototype sectioning: the household screen stays short). The signed-in
 * user's row is always inside the collapsed window because `visibleMembers`
 * sorts it first.
 */
const MEMBER_COLLAPSE = 5

const membersExpanded = ref(false)

const hiddenMemberCount = computed(() =>
  membersExpanded.value ? 0 : Math.max(0, visibleMembers.value.length - MEMBER_COLLAPSE),
)

const shownMembers = computed(() =>
  membersExpanded.value
    ? visibleMembers.value
    : visibleMembers.value.slice(0, MEMBER_COLLAPSE),
)

/* ---------------- switch row ---------------- */

const selfName = computed(() => auth.displayName || copy.unknownMember)

const selfInitial = computed(() => {
  const text = (auth.displayName ?? '').trim()
  return text ? text.slice(0, 1).toUpperCase() : '?'
})

/** Deterministic tone for the signed-in user's avatar (same cycle as rows). */
const selfAvatarTone = computed(() => {
  const initial = selfInitial.value.charCodeAt(0) || 63
  return `a${(initial % 3) + 1}`
})

const switching = ref(false)

/**
 * "Switch" = sign out and return to /login. There is no session-switch
 * endpoint (JWT binds one user), so switching accounts means signing out;
 * the confirm dialog states that before the click.
 */
function askSwitch() {
  if (switching.value) return
  openDialog({ kind: 'switch' })
}

async function switchAccount() {
  if (switching.value) return
  switching.value = true
  try {
    await auth.logout()
    await router.push('/login')
  } catch {
    showToast(copy.logOutFailed)
  } finally {
    switching.value = false
  }
}

/* ---------------- demo reset ---------------- */

const resettingDemo = ref(false)

/** Confirm before POST /demo/reset wipes the demo family's business data. */
function askResetDemo() {
  if (resettingDemo.value) return
  openDialog({ kind: 'resetDemo' })
}

async function resetDemoData() {
  if (resettingDemo.value) return
  resettingDemo.value = true
  try {
    await familyStore.resetDemo()
    showToast(copy.resetDemoDone)
  } catch (error) {
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    resettingDemo.value = false
  }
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

/* ---------------- dialog ---------------- */

/**
 * @type {import('vue').Ref<null|{kind:'refresh'}|{kind:'remove', member: object}|{kind:'switch'}|{kind:'resetDemo'}>}
 */
const dialog = ref(null)
const dialogBusy = ref(false)
const dialogPanel = ref(null)
const cancelButton = ref(null)

/** Remembered so focus returns to the control that opened the overlay. */
let focusOrigin = null

const dialogTitle = computed(() => {
  if (!dialog.value) return ''
  if (dialog.value.kind === 'refresh') return copy.refreshInviteCode
  if (dialog.value.kind === 'switch') return copy.switchTitle
  if (dialog.value.kind === 'resetDemo') return copy.resetDemoRow
  return format(copy.removeConfirm, {
    name: dialog.value.member?.nickname || copy.unknownMember,
  })
})

const dialogBody = computed(() => {
  if (!dialog.value) return ''
  if (dialog.value.kind === 'refresh') return copy.refreshConfirm
  if (dialog.value.kind === 'switch') return copy.switchConfirmBody
  if (dialog.value.kind === 'resetDemo') return copy.resetDemoConfirmBody
  return format(copy.removeMemberConfirmBody, {
    name: dialog.value.member?.nickname || copy.unknownMember,
  })
})

const dialogActionLabel = computed(() => {
  if (!dialog.value) return ''
  if (dialog.value.kind === 'refresh') return copy.refreshInviteCode
  if (dialog.value.kind === 'switch') return copy.switchConfirmAction
  if (dialog.value.kind === 'resetDemo') return copy.resetAction
  return copy.removeMember
})

/** @param {{kind:string, member?:object}} payload */
function openDialog(payload) {
  focusOrigin = typeof document !== 'undefined' ? document.activeElement : null
  dialog.value = payload
}

function openRefresh() {
  if (!isAdmin.value) return
  openDialog({ kind: 'refresh' })
}

/** @param {object} member */
function askRemove(member) {
  if (!familyStore.canRemoveMember(member.id)) return
  openDialog({ kind: 'remove', member })
}

function closeDialog() {
  if (dialogBusy.value) return
  dialog.value = null
  if (focusOrigin && typeof focusOrigin.focus === 'function') focusOrigin.focus()
  focusOrigin = null
}

/**
 * Escape closes the dialog. Bound on `window` because the panel may not hold
 * focus on the very first frame.
 * @param {KeyboardEvent} event
 */
function onWindowKeydown(event) {
  if (event.key === 'Escape') closeDialog()
}

/**
 * Keep Tab inside the panel — an `aria-modal` dialog that lets focus escape to
 * the page behind it is worse than no dialog at all.
 * @param {KeyboardEvent} event
 */
function onDialogKeydown(event) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    closeDialog()
    return
  }
  if (event.key !== 'Tab') return
  const selector =
    'button:not([disabled]), input:not([disabled]), [href], [tabindex]:not([tabindex="-1"])'
  const nodes = Array.from(dialogPanel.value?.querySelectorAll(selector) || [])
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

// Lock the page behind the dialog and wire Escape only while it is open. Focus
// lands on Cancel, not on the destructive button.
watch(dialog, async (open) => {
  if (typeof document !== 'undefined') document.body.style.overflow = open ? 'hidden' : ''
  if (typeof window === 'undefined') return
  if (open) {
    window.addEventListener('keydown', onWindowKeydown)
    await nextTick()
    cancelButton.value?.focus()
  } else {
    window.removeEventListener('keydown', onWindowKeydown)
  }
})

/** Apply whichever action the dialog is asking about. */
async function confirmDialog() {
  if (!dialog.value || dialogBusy.value) return
  const current = dialog.value
  dialogBusy.value = true
  try {
    if (current.kind === 'refresh') {
      await familyStore.refreshInviteCode()
      showToast(copy.refreshed)
    } else if (current.kind === 'switch') {
      dialogBusy.value = false
      dialog.value = null
      focusOrigin = null
      await switchAccount()
      return
    } else if (current.kind === 'resetDemo') {
      dialogBusy.value = false
      dialog.value = null
      focusOrigin = null
      await resetDemoData()
      return
    } else {
      await familyStore.removeMember(current.member.id)
      showToast(copy.removed)
    }
    dialog.value = null
    focusOrigin = null
  } catch (error) {
    // The pre-disabled button makes 40920/40921 unlikely, but a concurrent change
    // in another tab can still produce one — surface the rule, not a stack trace.
    showToast(describeError(error, copy.errorGeneric))
    dialog.value = null
    focusOrigin = null
  } finally {
    dialogBusy.value = false
  }
}

/* ---------------- lifecycle ---------------- */

/**
 * Household and members load independently: a failed member fetch must not
 * hide the invite code, and vice versa. Preference loading now happens on
 * /family/dietary, so this screen makes only two calls.
 */
async function loadHousehold() {
  householdStatus.value = 'loading'
  try {
    await familyStore.loadFamily()
    householdStatus.value = 'ready'
  } catch {
    // 40301 = authenticated but not in a family; the router guard normally
    // prevents this screen from rendering, so no toast — the card says it
    // could not load, which is all the user can act on from here.
    householdStatus.value = 'error'
  }
}

async function loadMembers() {
  membersStatus.value = 'loading'
  membersError.value = ''
  try {
    await familyStore.loadMembers()
    membersStatus.value = 'ready'
  } catch (error) {
    membersStatus.value = 'error'
    membersError.value = describeError(error, copy.membersFailed)
  }
}

onMounted(() => {
  // Fire both, then let each settle into its own state — sequential calls
  // would make the invite code wait for the member list for no reason.
  loadHousehold()
  loadMembers()
})

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
  if (typeof document !== 'undefined') document.body.style.overflow = ''
  if (typeof window !== 'undefined') window.removeEventListener('keydown', onWindowKeydown)
})

const refreshing = computed(() => dialogBusy.value && dialog.value?.kind === 'refresh')

function goHome() {
  router.push('/')
}
</script>

<style>
/* ------------------------------------------------------------------ *
 * UI11 — every selector is scoped under `.family-screen`.
 *
 * The block is NOT `scoped` (the overlay must escape the component root the
 * same way `setup-screen` does), so an unqualified `.card {}` here would restyle
 * the entire app. That is the failure mode `FamilySetupView` once had with a
 * bare `.setup-main`.
 *
 * Contract 12 §6: no UI library, no icon font, no bare hex, breakpoints only at
 * 690px / 375px, touch targets at least `--tap-min`.
 * ------------------------------------------------------------------ */

/* 1. Icon shim ------------------------------------------------------------
   In the prototype `.ph` is a Phosphor icon-font ligature slot. Here the class
   names wrap inline SVG, so this block lets every `font-size` below keep working
   as a size control. */

.family-screen .ph {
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

.family-screen {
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

.family-screen *,
.family-screen *::before,
.family-screen *::after {
  box-sizing: border-box;
}

.family-screen .family-main {
  flex: 1 1 auto;
  width: 100%;
  max-width: 430px;
  margin: 0 auto;
  padding: 0 var(--shell-gutter) var(--space-32);
}

/* Prototype global resets, re-declared scoped. */
.family-screen h1,
.family-screen h2,
.family-screen h3,
.family-screen p {
  margin: 0;
}

.family-screen button,
.family-screen input {
  font: inherit;
  color: inherit;
}

.family-screen button {
  padding: 0;
  border: 0;
  background: none;
  cursor: pointer;
}

.family-screen button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.family-screen :focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

/* 3. Toolbar ------------------------------------------------------------- */

.family-screen .toolbar {
  height: var(--toolbar-height);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
}

.family-screen .toplabel {
  color: var(--muted);
  font-size: 11px;
  font-weight: 800;
  letter-spacing: 0.25px;
}

.family-screen .toplabel.page {
  color: var(--ink);
  font-size: 13px;
}

/* The prototype's back circle is 38px; contract 05 §10 wants 44px, so the glyph
   keeps its size and the circle grows to --tap-min. */
.family-screen .circle {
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

.family-screen .circle:hover {
  background: var(--mint);
}

.family-screen .circle .ph {
  font-size: 18px;
}

.family-screen .toolbar-spacer {
  flex: none;
  width: var(--tap-min);
}

/* 4. Heading ------------------------------------------------------------- */

.family-screen .heading {
  margin: 16px 0 17px;
}

.family-screen .heading h1 {
  font-family: var(--font-display);
  font-size: 43px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
  overflow-wrap: anywhere;
}

.family-screen .heading p {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

/* 5. Section head -------------------------------------------------------- */

.family-screen .section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: var(--space-18) 0 var(--space-9);
}

.family-screen .section-head h2 {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: var(--font-weight-display);
  letter-spacing: -0.6px;
}

/* 6. Cards, list and rows ------------------------------------------------ */

.family-screen .card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.family-screen .card.list {
  padding: var(--space-2) var(--space-13);
}

/* Switch row — the signed-in member card with the Switch pill on the right. */
.family-screen .switch-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  background: var(--mint);
}

.family-screen .switch-btn {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-6);
  min-height: 38px;
  padding: 0 var(--space-15);
  border: 1px solid var(--line-outline);
  border-radius: var(--radius-pill);
  background: var(--white);
  color: var(--ink);
  font-size: 12px;
  font-weight: 800;
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.family-screen .switch-btn:hover:not(:disabled) {
  background: var(--surface-hover-outline);
}

/* Link rows — prototype's "Taste and preferences" section. The whole row is
   the tap target (min-height 57px like member rows, >=44px touch floor). */
.family-screen .linklist {
  padding: var(--space-2) var(--space-13);
}

.family-screen .linkrow {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
  color: inherit;
  text-decoration: none;
}

.family-screen .linkrow .iconbox {
  width: 39px;
  height: 39px;
}

.family-screen .linkrow .iconbox .ph {
  font-size: 20px;
}

.family-screen .rowlink {
  display: inline-flex;
  align-items: center;
  gap: var(--space-4);
  flex: none;
  color: var(--ink);
  font-size: 12px;
  font-weight: 800;
}

.family-screen .rowlink .ph {
  font-size: 14px;
  color: var(--muted);
}

.family-screen a.linkrow {
  text-decoration: none;
}

/* The demo-row expander under a collapsed member list: link-style, not a card. */
.family-screen .expander {
  display: flex;
  align-items: center;
  gap: var(--space-5);
  width: 100%;
  min-height: var(--tap-min);
  padding: 0 var(--space-13);
  color: var(--green);
  font-size: 12px;
  font-weight: 800;
}

.family-screen .expander .ph {
  font-size: 14px;
}

.family-screen .expander:hover {
  text-decoration: underline;
}

.family-screen .card.dark {
  background: var(--green);
  border-color: var(--green);
  color: var(--white);
}

.family-screen .card.dark .kicker {
  color: var(--kicker-on-dark);
}

.family-screen .lineitem {
  min-height: 57px;
  padding: var(--space-8) 0;
  border-bottom: 1px solid var(--line);
}

.family-screen .lineitem:last-child {
  border-bottom: 0;
}

.family-screen .lineitem.member {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
}

.family-screen .left {
  display: flex;
  align-items: center;
  gap: var(--space-11);
  min-width: 0;
}

.family-screen .lineitem .left {
  gap: var(--space-9);
  min-width: 0;
  overflow-wrap: anywhere;
}

.family-screen .member-id {
  min-width: 0;
}

.family-screen .lineitem h3 {
  font-size: 13px;
  font-weight: 800;
  line-height: 1.27;
  overflow-wrap: anywhere;
}

.family-screen .sub {
  margin-top: var(--space-4);
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.family-screen .lineitem .sub {
  margin-top: var(--space-3);
  font-size: 11px;
}

.family-screen .youmark {
  color: var(--green);
  font-weight: 800;
}

.family-screen .member-note {
  margin-top: var(--space-5);
  color: var(--rust);
  font-size: 10px;
  font-weight: 750;
  line-height: 1.35;
}

/* Avatars — the prototype's three deterministic tones. */
.family-screen .avatar {
  display: grid;
  place-items: center;
  flex: none;
  width: 33px;
  height: 33px;
  border-radius: var(--radius-full);
  background: var(--mint);
  color: var(--green);
  font-size: 12px;
  font-weight: 800;
}

.family-screen .avatar.a1 {
  background: var(--avatar-1-bg);
  color: var(--avatar-1-ink);
}

.family-screen .avatar.a2 {
  background: var(--avatar-2-bg);
  color: var(--avatar-2-ink);
}

.family-screen .avatar.a3 {
  background: var(--avatar-3-bg);
  color: var(--avatar-3-ink);
}

.family-screen .badge {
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

.family-screen .badge.ghost {
  background: var(--surface-ghost);
  color: var(--muted);
}

.family-screen .badge.warm {
  background: var(--peach);
  color: var(--rust);
}

.family-screen .member-meta {
  display: flex;
  align-items: center;
  gap: var(--space-8);
  flex: none;
}

/* The remove control. Contract 05 §10: at least --tap-min in both axes even
   though the glyph is small. */
.family-screen .remove-btn {
  display: grid;
  place-items: center;
  width: var(--tap-min);
  height: var(--tap-min);
  min-width: var(--tap-min);
  border: 1px solid var(--line);
  border-radius: var(--radius-full);
  background: var(--white);
  color: var(--rust);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

.family-screen .remove-btn:hover:not(:disabled) {
  background: var(--peach);
}

.family-screen .remove-btn:disabled {
  color: var(--muted);
  border-color: var(--line);
  background: var(--surface-ghost);
}

.family-screen .remove-btn .ph {
  font-size: 17px;
}

/* 7. State notes --------------------------------------------------------- */

.family-screen .state-note {
  padding: var(--space-13) 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 650;
}

.family-screen .state-note.in-card {
  padding: var(--space-13) var(--space-14);
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
}

.family-screen .state-note.error {
  color: var(--rust);
}

.family-screen .fieldnote {
  margin-top: var(--space-8);
  font-size: 11px;
  font-weight: 750;
  line-height: 1.4;
}

.family-screen .fieldnote.neutral {
  color: var(--muted);
}

.family-screen .fieldnote.soft-note {
  color: var(--gold);
}

/* 8. Invite code --------------------------------------------------------- */

.family-screen .code-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-13);
  padding: var(--space-17);
}

.family-screen .code-main {
  min-width: 0;
}

.family-screen .kicker {
  font-size: 10px;
  font-weight: 800;
  letter-spacing: 1.1px;
  text-transform: uppercase;
  color: var(--green);
}

/* The code is meant to be read aloud across a room, so it is large and the
   tracking is deliberately wide; tabular figures stop it shifting on re-render. */
.family-screen .code-value {
  margin-top: var(--space-7);
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: var(--font-weight-display);
  line-height: 1.05;
  letter-spacing: 6px;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
  color: var(--white);
}

.family-screen .code-value.empty {
  font-family: var(--font-body);
  font-size: 12px;
  font-weight: 650;
  letter-spacing: 0.2px;
  color: var(--text-on-dark);
}

.family-screen .code-card .ph {
  font-size: 26px;
  color: var(--kicker-on-dark);
}

/* 9. Actions ------------------------------------------------------------- */

.family-screen .action {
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

.family-screen .action:hover:not(:disabled) {
  filter: brightness(1.1);
}

.family-screen .action .ph {
  font-size: 17px;
}

.family-screen .action.outline {
  background: var(--white);
  color: var(--green);
  border-color: var(--line-outline);
}

.family-screen .action.outline:hover:not(:disabled) {
  background: var(--surface-hover-outline);
  filter: none;
}

.family-screen .action.danger {
  background: var(--rust);
  color: var(--white);
  border-color: var(--rust);
}

.family-screen .action.spaced {
  margin-top: var(--space-13);
}

.family-screen .spinner {
  width: 15px;
  height: 15px;
  border: 2px solid currentColor;
  border-top-color: transparent;
  border-radius: var(--radius-full);
  animation: family-spin 700ms linear infinite;
}

/* Spinner on light surfaces (switch pill, demo row) uses the green ink. */
.family-screen .spinner.dark {
  color: var(--green);
}

@keyframes family-spin {
  to {
    transform: rotate(360deg);
  }
}

/* 11. Dialog ------------------------------------------------------------- */

.family-screen .overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
  display: flex;
  flex-direction: column;
  justify-content: flex-end;
}

.family-screen .overlay.center {
  justify-content: center;
  align-items: center;
  padding: 27px;
}

.family-screen .sheetoverlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-sheet);
}

.family-screen .dialog {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 376px;
  padding: 20px;
  border-radius: var(--radius-dialog);
  background: var(--white);
  box-shadow: 0 20px 70px var(--shadow-dialog);
}

.family-screen .dialog-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-10);
}

.family-screen .dialog-top .iconbox {
  width: var(--tap-min);
  height: var(--tap-min);
  border-radius: var(--radius-dialog-iconbox);
}

.family-screen .dialog-top .circle {
  /* The prototype draws this at 34px, but contract 05 §10 requires a 44px touch
     target and this is the only way to dismiss a modal without reaching for the
     Cancel button. Keep --tap-min. */
  width: var(--tap-min);
  height: var(--tap-min);
  min-width: var(--tap-min);
}

.family-screen .dialog-heading {
  margin: var(--space-13) 0 16px;
}

.family-screen .dialog-heading h2 {
  font-family: var(--font-display);
  font-size: 33px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: -0.75px;
}

.family-screen .dialog-heading p {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

.family-screen .actions {
  display: flex;
  gap: var(--space-8);
}

.family-screen .actions > * {
  flex: 1;
}

.family-screen .actions > *:last-child {
  flex: 1.6;
}

/* 12. Toast -------------------------------------------------------------- */

.family-screen .family-toast {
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

/* 13. Responsive — contract 12 §3.1. 690px is the primary breakpoint, 375px the
   fine-tune one. Neither value may be changed. ---------------------------- */

@media (max-width: 690px) {
  .family-screen .family-main {
    max-width: none;
  }

  .family-screen .family-toast {
    right: 13px;
    max-width: calc(100vw - 26px);
  }
}

@media (max-width: 375px) {
  .family-screen .family-main {
    padding-left: var(--space-15);
    padding-right: var(--space-15);
  }

  .family-screen .heading h1 {
    font-size: 39px;
  }

  .family-screen .section-head h2 {
    font-size: 21px;
  }

  .family-screen .code-value {
    font-size: 26px;
    letter-spacing: 5px;
  }

  .family-screen .dialog-heading h2 {
    font-size: 29px;
  }

  .family-screen .overlay.center {
    padding: var(--space-18);
  }
}

@media (prefers-reduced-motion: reduce) {
  .family-screen *,
  .family-screen *::before,
  .family-screen *::after {
    transition: none !important;
    animation: none !important;
  }
}
</style>
