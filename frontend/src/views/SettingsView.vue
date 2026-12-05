<!--
  Settings (route `/settings`, 2026-12 user request).

  Sections (per user's decisions):
    1. Household name   — ADMIN only; changes propagate to the family store.
    2. Account username — free-text with 3-32 [A-Za-z0-9_] validation.
    3. Avatar           — file picker, canvas-compressed to ~256px JPEG,
                          stored as a data URL in the database (no object store).
    4. Password         — reuses the EXACT forgot-password email-code flow:
                          sendResetCode(email) → resetPassword({email, code,
                          newPassword}). On success the app logs out and lands
                          on /login. No separate "current password" field:
                          the email code IS the verification (user ruling).

  Demo family: all four sections are read-only/disabled with an explanatory
  note — /demo/reset would otherwise overwrite the changes (user ruling).

  Entry points: the "Settings" link row on /family and the avatar in the
  AppShell toolbar (both go here).
-->

<template>
  <div class="settings-screen">
    <main class="settings-main">
      <div class="toolbar">
        <button type="button" class="circle" :aria-label="copy.back" @click="goBack">
          <svg class="ph ph-arrow-left" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M20 12H5" />
            <path d="M11 6l-6 6 6 6" />
          </svg>
        </button>
        <span class="toplabel page">{{ copy.title }}</span>
        <span class="toolbar-spacer" aria-hidden="true"></span>
      </div>

      <div class="heading">
        <h1>{{ copy.title }}</h1>
        <p>{{ copy.subtitle }}</p>
      </div>

      <p v-if="isDemo" class="fieldnote demo-note">{{ copy.demoReadOnly }}</p>

      <!-- ============================================================== *
        * 1. Household name (ADMIN only)
        * ============================================================== -->
      <div class="section-head">
        <h2>{{ copy.householdSection }}</h2>
      </div>

      <div class="card field-card">
        <label class="fieldlabel" for="settings-family-name">{{ copy.householdName }}</label>
        <div class="field-row">
          <input
            id="settings-family-name"
            v-model="familyNameDraft"
            type="text"
            :disabled="!canEditFamilyName"
            :placeholder="copy.householdNamePlaceholder"
            maxlength="64"
            autocomplete="off"
          />
          <button
            type="button"
            class="mini-action"
            :disabled="!canEditFamilyName || !familyNameDirty || busyFamilyName"
            @click="saveFamilyName"
          >
            <span v-if="busyFamilyName" class="spinner small" aria-hidden="true"></span>
            <template v-else>{{ copy.save }}</template>
          </button>
        </div>
        <p v-if="!canEditFamilyName" class="hintline">{{ copy.adminOnlyHint }}</p>
        <p v-else-if="familyNameDirty" class="hintline">{{ copy.unsavedHint }}</p>
      </div>

      <!-- ============================================================== *
        * 2. Username
        * ============================================================== -->
      <div class="section-head">
        <h2>{{ copy.accountSection }}</h2>
      </div>

      <div class="card field-card">
        <label class="fieldlabel" for="settings-username">{{ copy.username }}</label>
        <div class="field-row">
          <input
            id="settings-username"
            v-model="usernameDraft"
            type="text"
            :disabled="isDemo"
            :placeholder="copy.usernamePlaceholder"
            maxlength="32"
            autocomplete="off"
          />
          <button
            type="button"
            class="mini-action"
            :disabled="isDemo || !usernameDirty || busyUsername"
            @click="saveUsername"
          >
            <span v-if="busyUsername" class="spinner small" aria-hidden="true"></span>
            <template v-else>{{ copy.save }}</template>
          </button>
        </div>
        <p class="hintline">{{ copy.usernameHint }}</p>
      </div>

      <!-- ============================================================== *
        * 3. Avatar
        * ============================================================== -->
      <div class="section-head">
        <h2>{{ copy.avatarSection }}</h2>
      </div>

      <div class="card field-card avatar-card">
        <div class="avatar-preview">
          <img v-if="avatarUrl" :src="avatarUrl" :alt="copy.avatarPreviewAlt" />
          <span v-else class="avatar-placeholder" aria-hidden="true">{{ selfInitial }}</span>
        </div>
        <div class="avatar-actions">
          <label class="mini-action file-label" :class="{ disabled: isDemo }">
            {{ copy.chooseFile }}
            <input
              type="file"
              accept="image/jpeg,image/png"
              :disabled="isDemo"
              @change="onAvatarPicked"
            />
          </label>
          <button
            v-if="avatarUrl"
            type="button"
            class="mini-action outline"
            :disabled="isDemo || busyAvatar"
            @click="clearAvatar"
          >
            {{ copy.removeAvatar }}
          </button>
        </div>
        <p class="hintline">{{ copy.avatarHint }}</p>
      </div>

      <!-- ============================================================== *
        * 4. Password — the forgot-password email-code flow
        * ============================================================== -->
      <div class="section-head">
        <h2>{{ copy.passwordSection }}</h2>
      </div>

      <div class="card field-card">
        <p class="hintline">{{ copy.passwordHint }}</p>
        <button
          type="button"
          class="action"
          :disabled="isDemo || sendingCode"
          @click="openPasswordFlow"
        >
          <span v-if="sendingCode" class="spinner" aria-hidden="true"></span>
          <template v-else>{{ copy.changePassword }}</template>
        </button>
      </div>
    </main>

    <!-- ================================================================ *
     * Password flow modal — two steps, same copy as the LoginView
     * forgot-password flow, same endpoints, same 60s cooldown.
     * ================================================================ -->
    <div v-if="passwordMode" class="overlay center" role="presentation">
      <div class="sheetoverlay" @click="closePasswordFlow"></div>
      <div
        ref="dialogPanel"
        class="dialog"
        role="dialog"
        aria-modal="true"
        aria-labelledby="settings-password-title"
        @keydown="onDialogKeydown"
      >
        <div class="dialog-top">
          <h2 id="settings-password-title">{{ copy.passwordSection }}</h2>
          <button ref="cancelButton" type="button" class="circle" :aria-label="copy.cancel" @click="closePasswordFlow">
            <svg class="ph ph-x" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M6 6l12 12M18 6L6 18" />
            </svg>
          </button>
        </div>

        <template v-if="passwordStep === 'email'">
          <p class="dialog-body">{{ copy.passwordEmailHint }}</p>
          <label class="fieldlabel" for="pw-email">{{ copy.email }}</label>
          <input
            id="pw-email"
            v-model="passwordEmail"
            type="email"
            :placeholder="copy.emailPlaceholder"
            autocomplete="off"
            @keydown.enter.prevent="sendCode"
          />
          <button type="button" class="action spaced" :disabled="sendingCode || !passwordEmail" @click="sendCode">
            <span v-if="sendingCode" class="spinner" aria-hidden="true"></span>
            <template v-else>{{ copy.sendCode }}</template>
          </button>
        </template>

        <template v-else>
          <p class="dialog-body">{{ copy.passwordCodeHint }} {{ passwordEmail }}</p>
          <label class="fieldlabel" for="pw-code">{{ copy.verificationCode }}</label>
          <input
            id="pw-code"
            v-model="passwordCode"
            type="text"
            inputmode="numeric"
            maxlength="6"
            :placeholder="copy.codePlaceholder"
            autocomplete="off"
          />
          <button
            type="button"
            class="mini-action resend"
            :disabled="sendingCode || cooldown > 0"
            @click="resendCode"
          >
            {{ cooldown > 0 ? format(copy.resendIn, { seconds: cooldown }) : copy.resendCode }}
          </button>
          <label class="fieldlabel spaced-label" for="pw-new">{{ copy.newPassword }}</label>
          <input
            id="pw-new"
            v-model="newPassword"
            type="password"
            :placeholder="copy.newPasswordPlaceholder"
            autocomplete="new-password"
          />
          <label class="fieldlabel spaced-label" for="pw-confirm">{{ copy.confirmPassword }}</label>
          <input
            id="pw-confirm"
            v-model="confirmPassword"
            type="password"
            :placeholder="copy.confirmPasswordPlaceholder"
            autocomplete="new-password"
          />
          <button type="button" class="action spaced" :disabled="resetting || !canSubmitReset" @click="submitReset">
            <span v-if="resetting" class="spinner" aria-hidden="true"></span>
            <template v-else>{{ copy.confirmReset }}</template>
          </button>
        </template>
      </div>
    </div>

    <div v-if="toast" class="settings-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { format, t } from '../i18n/en.js'
import { ErrorCode } from '../constants/errorCodes.js'
import * as authApi from '../api/auth.js'
import * as settingsApi from '../api/settings.js'
import { useAuthStore } from '../stores/auth.js'
import { useFamilyStore } from '../stores/family.js'

const copy = {
  ...t.settings,
  back: t.common.back,
  cancel: t.common.cancel,
  save: t.common.save,
}

const auth = useAuthStore()
const familyStore = useFamilyStore()
const router = useRouter()

const isAdmin = computed(() => auth.isAdmin)
const isDemo = computed(() => familyStore.isDemoFamily || auth.user?.username === 'demo')

/**
 * Return to the page the user came from: the avatar on a normal screen, or
 * /family when they used the Settings link there. `router.back()` handles both
 * automatically; /family is the safe landing when Settings was deep-linked
 * or opened in a fresh tab with no history.
 */
function goBack() {
  if (typeof window !== 'undefined' && window.history.state?.back) {
    router.back()
    return
  }
  router.push('/family')
}

/* ---------------- household name ---------------- */

const familyNameDraft = ref(familyStore.family?.name ?? '')
const busyFamilyName = ref(false)

const canEditFamilyName = computed(() => isAdmin.value && !isDemo.value)
const familyNameDirty = computed(() =>
  familyNameDraft.value.trim() !== '' && familyNameDraft.value.trim() !== (familyStore.family?.name ?? ''),
)

watch(
  () => familyStore.family?.name,
  (name) => {
    if (!busyFamilyName.value) familyNameDraft.value = name ?? ''
  },
)

async function saveFamilyName() {
  if (busyFamilyName.value || !familyNameDirty.value) return
  busyFamilyName.value = true
  try {
    const data = await settingsApi.updateFamilyName({ name: familyNameDraft.value.trim() })
    familyStore.patchFamily(data.family)
    showToast(copy.saved)
  } catch (error) {
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    busyFamilyName.value = false
  }
}

/* ---------------- username ---------------- */

const usernameDraft = ref(auth.user?.username ?? '')
const busyUsername = ref(false)

const usernameDirty = computed(() =>
  usernameDraft.value.trim() !== '' && usernameDraft.value.trim() !== (auth.user?.username ?? ''),
)

watch(
  () => auth.user?.username,
  (username) => {
    if (!busyUsername.value) usernameDraft.value = username ?? ''
  },
)

async function saveUsername() {
  if (busyUsername.value || !usernameDirty.value) return
  busyUsername.value = true
  try {
    const data = await settingsApi.updateUsername({ username: usernameDraft.value.trim() })
    auth.patchUser(data.user)
    showToast(copy.saved)
  } catch (error) {
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    busyUsername.value = false
  }
}

/* ---------------- avatar ---------------- */

const avatarUrl = ref(auth.user?.avatarUrl ?? '')
const busyAvatar = ref(false)
const fileInput = ref(null)

watch(
  () => auth.user?.avatarUrl,
  (url) => {
    avatarUrl.value = url ?? ''
  },
)

const selfInitial = computed(() => {
  const text = (auth.displayName ?? '').trim()
  return text ? text.slice(0, 1).toUpperCase() : '?'
})

/**
 * Compress the picked file to a <=256px JPEG data URL, then PUT it.
 * Canvas compression keeps the DB row small (tens of KB, not megabytes).
 *
 * @param {Event} event
 */
async function onAvatarPicked(event) {
  const file = event.target?.files?.[0]
  if (!file) return
  if (file.type !== 'image/jpeg' && file.type !== 'image/png') {
    showToast(copy.avatarTypeError)
    return
  }
  busyAvatar.value = true
  try {
    const dataUrl = await compressImage(file)
    const data = await settingsApi.updateAvatar({ avatarUrl: dataUrl })
    auth.patchUser(data.user)
    avatarUrl.value = data.user?.avatarUrl ?? ''
    showToast(copy.saved)
  } catch (error) {
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    busyAvatar.value = false
    if (event.target) event.target.value = ''
  }
}

async function clearAvatar() {
  if (busyAvatar.value) return
  busyAvatar.value = true
  try {
    const data = await settingsApi.updateAvatar({ avatarUrl: null })
    auth.patchUser(data.user)
    avatarUrl.value = ''
    showToast(copy.saved)
  } catch (error) {
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    busyAvatar.value = false
  }
}

/**
 * @param {File} file
 * @returns {Promise<string>} data:image/jpeg;base64,...
 */
function compressImage(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('read failed'))
    reader.onload = () => {
      const image = new Image()
      image.onerror = () => reject(new Error('decode failed'))
      image.onload = () => {
        const MAX = 256
        const scale = Math.min(1, MAX / Math.max(image.width, image.height))
        const canvas = document.createElement('canvas')
        canvas.width = Math.max(1, Math.round(image.width * scale))
        canvas.height = Math.max(1, Math.round(image.height * scale))
        const ctx = canvas.getContext('2d')
        ctx.fillStyle = '#ffffff'
        ctx.fillRect(0, 0, canvas.width, canvas.height)
        ctx.drawImage(image, 0, 0, canvas.width, canvas.height)
        resolve(canvas.toDataURL('image/jpeg', 0.82))
      }
      image.src = reader.result
    }
    reader.readAsDataURL(file)
  })
}

/* ---------------- password flow (forgot-password endpoints) ---------------- */

const passwordMode = ref(false)
const passwordStep = ref('email')
const passwordEmail = ref(auth.user?.email ?? '')
const passwordCode = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const sendingCode = ref(false)
const resetting = ref(false)
const cooldown = ref(0)
const dialogPanel = ref(null)
const cancelButton = ref(null)

let cooldownTimer = null

const canSubmitReset = computed(() =>
  /^\d{6}$/.test(passwordCode.value) &&
  newPassword.value.length >= 6 &&
  newPassword.value === confirmPassword.value,
)

function openPasswordFlow() {
  if (isDemo.value) return
  passwordStep.value = 'email'
  passwordCode.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
  cooldown.value = 0
  passwordMode.value = true
}

function closePasswordFlow() {
  if (sendingCode.value || resetting.value) return
  passwordMode.value = false
}

async function sendCode() {
  if (sendingCode.value || !passwordEmail.value) return
  sendingCode.value = true
  try {
    await authApi.sendResetCode({ email: passwordEmail.value.trim() })
    passwordStep.value = 'code'
    startCooldown()
  } catch (error) {
    const code = error?.code
    if (code === ErrorCode.RESET_CODE_RESEND_TOO_SOON) {
      startCooldown(60)
    }
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    sendingCode.value = false
  }
}

async function resendCode() {
  if (cooldown.value > 0) return
  await sendCode()
}

function startCooldown(seconds = 60) {
  cooldown.value = seconds
  if (cooldownTimer) clearInterval(cooldownTimer)
  cooldownTimer = setInterval(() => {
    cooldown.value -= 1
    if (cooldown.value <= 0) {
      cooldown.value = 0
      if (cooldownTimer) clearInterval(cooldownTimer)
      cooldownTimer = null
    }
  }, 1000)
}

async function submitReset() {
  if (resetting.value || !canSubmitReset.value) return
  resetting.value = true
  try {
    await authApi.resetPassword({
      email: passwordEmail.value.trim(),
      code: passwordCode.value,
      newPassword: newPassword.value,
    })
    passwordMode.value = false
    showToast(copy.passwordChanged)
    // Per user ruling: a password change ends the session and returns to login.
    await auth.logout()
    await router.push('/login')
  } catch (error) {
    showToast(describeError(error, copy.errorGeneric))
  } finally {
    resetting.value = false
  }
}

/** Escape closes the dialog; Tab stays inside it. */
function onDialogKeydown(event) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    closePasswordFlow()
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

watch(passwordMode, async (open) => {
  if (typeof document !== 'undefined') document.body.style.overflow = open ? 'hidden' : ''
  if (!open || typeof window === 'undefined') return
  await nextTick()
  cancelButton.value?.focus()
})

/* ---------------- helpers ---------------- */

function describeError(error, fallback) {
  if (error?.code === ErrorCode.ADMIN_ONLY) return copy.adminOnlyHint
  if (error?.code === ErrorCode.USERNAME_TAKEN) return copy.usernameTaken
  if (error?.code === ErrorCode.INVALID_USERNAME) return copy.usernameInvalid
  if (error?.code === ErrorCode.INVALID_AVATAR) return copy.avatarTypeError
  if (error?.code === ErrorCode.RESET_CODE_RESEND_TOO_SOON) return copy.resendTooSoon
  if (error?.code === ErrorCode.INVALID_RESET_CODE) return copy.invalidCode
  if (error?.code === ErrorCode.RESET_PASSWORD_SAME_AS_OLD) return copy.samePassword
  return error?.message || fallback
}

const toast = ref('')
let toastTimer = null

function showToast(message) {
  if (!message) return
  toast.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = null
  }, 3200)
}

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
  if (cooldownTimer) clearInterval(cooldownTimer)
  if (typeof document !== 'undefined') document.body.style.overflow = ''
})
</script>

<style>
/* UI14 — settings screen. All colours are tokens; no bare hex. */

.settings-screen .ph {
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

.settings-screen {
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

.settings-screen *,
.settings-screen *::before,
.settings-screen *::after {
  box-sizing: border-box;
}

.settings-screen .settings-main {
  flex: 1 1 auto;
  width: 100%;
  max-width: 430px;
  margin: 0 auto;
  padding: 0 var(--shell-gutter) var(--space-32);
}

.settings-screen h1,
.settings-screen h2,
.settings-screen p {
  margin: 0;
}

.settings-screen button,
.settings-screen input {
  font: inherit;
  color: inherit;
}

.settings-screen button {
  padding: 0;
  border: 0;
  background: none;
  cursor: pointer;
}

.settings-screen button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.settings-screen :focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 3px;
}

/* 4. Toolbar — the back arrow returns to wherever Settings was opened from. */
.settings-screen .toolbar {
  height: var(--toolbar-height);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-10);
}

.settings-screen .toplabel {
  color: var(--ink);
  font-size: 13px;
  font-weight: 800;
}

.settings-screen .toolbar-spacer {
  flex: none;
  width: var(--tap-min);
}

.settings-screen .circle {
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

.settings-screen .circle:hover {
  background: var(--mint);
}

.settings-screen .circle .ph {
  font-size: 18px;
}

.settings-screen .heading {
  margin: 16px 0 17px;
}

.settings-screen .heading h1 {
  font-family: var(--font-display);
  font-size: 43px;
  font-weight: var(--font-weight-display);
  line-height: var(--line-height-display);
  letter-spacing: var(--tracking-display);
  overflow-wrap: anywhere;
}

.settings-screen .heading p {
  margin-top: var(--space-9);
  color: var(--muted);
  font-weight: 600;
}

.settings-screen .section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: var(--space-18) 0 var(--space-9);
}

.settings-screen .section-head h2 {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: var(--font-weight-display);
  letter-spacing: -0.6px;
}

.settings-screen .card {
  border: 1px solid var(--line);
  border-radius: var(--radius-card);
  background: var(--white);
  padding: var(--space-14);
}

.settings-screen .field-card {
  margin-bottom: var(--space-10);
}

.settings-screen .fieldlabel {
  display: block;
  color: var(--ink);
  font-size: 11px;
  font-weight: 800;
  margin-bottom: var(--space-6);
}

.settings-screen .field-row {
  display: flex;
  align-items: center;
  gap: var(--space-8);
}

.settings-screen input[type='text'],
.settings-screen input[type='email'],
.settings-screen input[type='password'] {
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

.settings-screen input:disabled {
  background: var(--surface-ghost);
  color: var(--muted);
}

.settings-screen input:focus {
  outline: none;
}

.settings-screen input:focus-visible {
  outline: 3px solid var(--focus-ring);
  outline-offset: 0;
}

.settings-screen .mini-action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  min-height: 46px;
  padding: 0 var(--space-15);
  border: 1px solid var(--green);
  border-radius: var(--radius-button);
  background: var(--green);
  color: var(--white);
  font-size: 12px;
  font-weight: 800;
}

.settings-screen .mini-action:hover:not(:disabled) {
  filter: brightness(1.1);
}

.settings-screen .mini-action.outline {
  background: var(--white);
  color: var(--ink);
  border-color: var(--line-outline);
}

.settings-screen .mini-action.file-label {
  position: relative;
  overflow: hidden;
}

.settings-screen .mini-action.file-label input {
  position: absolute;
  inset: 0;
  opacity: 0;
  width: 100%;
  cursor: pointer;
}

.settings-screen .mini-action.resend {
  min-height: 40px;
  margin-top: var(--space-8);
  background: var(--white);
  color: var(--green);
  border-color: var(--line-outline);
}

.settings-screen .hintline {
  margin-top: var(--space-8);
  color: var(--muted);
  font-size: 11px;
  font-weight: 650;
  line-height: 1.4;
}

.settings-screen .fieldnote {
  font-size: 11px;
  font-weight: 750;
  line-height: 1.4;
}

.settings-screen .demo-note {
  padding: var(--space-11) var(--space-13);
  border: 1px solid var(--line-warm);
  border-radius: var(--radius-card);
  background: var(--surface-warm-card);
  color: var(--rust);
}

.settings-screen .avatar-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-11);
}

.settings-screen .avatar-preview {
  display: grid;
  place-items: center;
  width: 72px;
  height: 72px;
  border-radius: var(--radius-full);
  background: var(--mint);
  overflow: hidden;
}

.settings-screen .avatar-preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.settings-screen .avatar-placeholder {
  color: var(--green);
  font-family: var(--font-display);
  font-size: 30px;
  font-weight: var(--font-weight-display);
}

.settings-screen .avatar-actions {
  display: flex;
  gap: var(--space-8);
  flex-wrap: wrap;
}

.settings-screen .action {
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

.settings-screen .action:hover:not(:disabled) {
  filter: brightness(1.1);
}

.settings-screen .action.spaced {
  margin-top: var(--space-13);
}

.settings-screen .spinner {
  width: 15px;
  height: 15px;
  border: 2px solid currentColor;
  border-top-color: transparent;
  border-radius: var(--radius-full);
  animation: settings-spin 700ms linear infinite;
}

.settings-screen .spinner.small {
  width: 13px;
  height: 13px;
}

@keyframes settings-spin {
  to {
    transform: rotate(360deg);
  }
}

.settings-screen .overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  padding: 27px;
}

.settings-screen .sheetoverlay {
  position: absolute;
  inset: 0;
  background: var(--scrim-sheet);
}

.settings-screen .dialog {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 376px;
  padding: 20px;
  border-radius: var(--radius-dialog);
  background: var(--white);
  box-shadow: 0 20px 70px var(--shadow-dialog);
}

.settings-screen .dialog-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-10);
}

.settings-screen .dialog-top h2 {
  font-family: var(--font-display);
  font-size: 24px;
  font-weight: var(--font-weight-display);
}

.settings-screen .dialog-top .circle {
  display: grid;
  place-items: center;
  flex: none;
  width: var(--tap-min);
  height: var(--tap-min);
  border: 1px solid var(--line);
  border-radius: var(--radius-full);
  background: var(--white);
}

.settings-screen .dialog-top .circle .ph {
  font-size: 17px;
}

.settings-screen .dialog-body {
  margin: var(--space-9) 0 var(--space-13);
  color: var(--muted);
  font-size: 12px;
}

.settings-screen .spaced-label {
  margin-top: var(--space-13);
}

.settings-screen .settings-toast {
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

@media (max-width: 690px) {
  .settings-screen .settings-main {
    max-width: none;
  }

  .settings-screen .settings-toast {
    right: 13px;
    max-width: calc(100vw - 26px);
  }
}

@media (max-width: 375px) {
  .settings-screen .settings-main {
    padding-left: var(--space-15);
    padding-right: var(--space-15);
  }

  .settings-screen .heading h1 {
    font-size: 39px;
  }

  .settings-screen .section-head h2 {
    font-size: 21px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .settings-screen *,
  .settings-screen *::before,
  .settings-screen *::after {
    transition: none !important;
    animation: none !important;
  }
}
</style>
