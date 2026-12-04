<!--
  UI01 — Sign in / Create an account.

  DESIGN SOURCE: the project prototype `MenuLoop.html`, Screen 1 "Sign in" and
  Screen 2 "Create an account" (Account & household). Screen 1 supplies the
  splash art, the heading, the Email/Password fields, the Forgot-password link
  and the bottom switch line; Screen 2 supplies the register fields (Display
  name / Email / Password / Confirm password) and the lock note.

  WHY ONE ROUTE WITH AN INTERNAL TOGGLE
  -------------------------------------
  The page-and-route spec (UI01) defines a single page (login and registration
  together) at `/login`; the prototype splits it into two preview screens. The
  requirement wins on routing (one route), the prototype wins on appearance —
  so both modes render from this one component and the mode is local state,
  never a URL.

  THREE USER RULINGS BAKED IN (do not "improve" them):
    1. Email address, not username — contract 02 §A v1.5.0.
    2. A demo entry: the prototype has none, but the interaction spec requires
       the demo entry to be clearly visible on the login page, and acceptance
       item 13 depends on it.
    3. Prototype-exact on password hint "At least 8 characters" and on keeping
       the "Forgot password?" link, even though neither has a backend.

  SELF-CONTAINED ON PURPOSE
  -------------------------
  `src/components/` is still empty (FE-0 stopped before the design system), so
  no ML* component is imported. The markup deliberately mirrors the
  prototype's class names (`.field`, `.fieldlabel`, `.input`, `.action`,
  `.heading`, `.text-link`, `.info`) and the icons keep their Phosphor class
  names (`.ph.ph-envelope-simple` …) so a later `MLInput` / `MLButton` /
  `MLIcon` swap replaces elements, not the layout.
-->

<template>
  <div class="auth-screen">
    <main class="auth-main">
      <!-- ============ splash (Screen 1) ============ -->
      <div class="splash-art">
        <div class="circlepic" aria-hidden="true">
          <svg class="ph ph-bowl-food" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M2.75 11.5h18.5a9.25 9.25 0 0 1-18.5 0z" />
            <path d="M6.5 21h11" />
            <path d="M8.75 8.5c0-1.6 1.75-1.6 1.75-3.2M12 8.5c0-1.6 1.75-1.6 1.75-3.2M15.25 8.5c0-1.6 1.75-1.6 1.75-3.2" />
          </svg>
        </div>
        <div class="brand">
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
          <div class="brandnote">{{ copy.brandTagline }}</div>
        </div>
      </div>

      <!-- ============ heading (Screen 1 / Screen 2) ============ -->
      <div v-if="!isForgot" class="heading">
        <h1>{{ isRegister ? copy.registerHeading : copy.signInHeading }}</h1>
        <p>{{ isRegister ? copy.registerSubheading : copy.signInSubheading }}</p>
      </div>

      <!-- ============ form ============ -->
      <form v-if="!isForgot" class="stack auth-form" novalidate @submit.prevent="submit">
        <!-- Display name — Screen 2 only. Maps to the API's `nickname`. -->
        <div v-if="isRegister" class="field">
          <label class="fieldlabel" for="auth-display-name">{{ copy.displayName }}</label>
          <div class="input" :class="{ invalid: fieldError.displayName }">
            <input
              id="auth-display-name"
              ref="displayNameInput"
              v-model="form.displayName"
              type="text"
              name="nickname"
              autocomplete="name"
              maxlength="32"
              :placeholder="copy.displayNamePlaceholder"
              :aria-invalid="Boolean(fieldError.displayName)"
              :aria-describedby="fieldError.displayName ? 'auth-display-name-error' : undefined"
              @input="clearFieldError('displayName')"
            />
          </div>
          <p v-if="fieldError.displayName" id="auth-display-name-error" class="fieldnote">
            {{ fieldError.displayName }}
          </p>
        </div>

        <!-- Email address — the prototype's account field (ruling #1). -->
        <div class="field">
          <label class="fieldlabel" for="auth-email">{{ copy.email }}</label>
          <div class="input" :class="{ invalid: fieldError.email }">
            <input
              id="auth-email"
              ref="emailInput"
              v-model="form.email"
              type="email"
              name="email"
              autocomplete="email"
              inputmode="email"
              autocapitalize="none"
              spellcheck="false"
              maxlength="128"
              :placeholder="copy.emailPlaceholder"
              :aria-invalid="Boolean(fieldError.email)"
              :aria-describedby="fieldError.email ? 'auth-email-error' : undefined"
              @input="clearFieldError('email')"
            />
            <svg class="ph ph-envelope-simple" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
              <path d="M2.5 6.5a2 2 0 0 1 2-2h15a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2z" />
              <path d="M2.5 7.5 12 13.5l9.5-6" />
            </svg>
          </div>
          <p v-if="fieldError.email" id="auth-email-error" class="fieldnote">
            {{ fieldError.email }}
          </p>
        </div>

        <!-- Password — hint text is the prototype's "At least 8 characters". -->
        <div class="field">
          <label class="fieldlabel" for="auth-password">{{ copy.password }}</label>
          <div class="input" :class="{ invalid: fieldError.password }">
            <input
              id="auth-password"
              ref="passwordInput"
              v-model="form.password"
              :type="showPassword ? 'text' : 'password'"
              name="password"
              :autocomplete="isRegister ? 'new-password' : 'current-password'"
              :placeholder="isRegister ? copy.passwordHint : copy.passwordPlaceholder"
              :aria-invalid="Boolean(fieldError.password)"
              :aria-describedby="fieldError.password ? 'auth-password-error' : undefined"
              @input="clearFieldError('password')"
            />
            <button
              type="button"
              class="input-eye"
              :aria-label="showPassword ? copy.hidePassword : copy.showPassword"
              :aria-pressed="showPassword"
              @click="showPassword = !showPassword"
            >
              <svg
                v-if="showPassword"
                class="ph ph-eye-slash"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
              >
                <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
                <circle cx="12" cy="12" r="2.75" />
                <path d="M3.5 3.5l17 17" />
              </svg>
              <svg v-else class="ph ph-eye" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
                <circle cx="12" cy="12" r="2.75" />
              </svg>
            </button>
          </div>
          <p v-if="fieldError.password" id="auth-password-error" class="fieldnote">
            {{ fieldError.password }}
          </p>
        </div>

        <!-- Confirm password — Screen 2. Frontend-only, never sent (contract 03). -->
        <div v-if="isRegister" class="field">
          <label class="fieldlabel" for="auth-confirm-password">{{ copy.confirmPassword }}</label>
          <div class="input" :class="{ invalid: fieldError.confirmPassword }">
            <input
              id="auth-confirm-password"
              v-model="form.confirmPassword"
              :type="showConfirmPassword ? 'text' : 'password'"
              name="confirmPassword"
              autocomplete="new-password"
              :placeholder="copy.confirmPasswordPlaceholder"
              :aria-invalid="Boolean(fieldError.confirmPassword)"
              :aria-describedby="
                fieldError.confirmPassword ? 'auth-confirm-password-error' : undefined
              "
              @input="clearFieldError('confirmPassword')"
            />
            <button
              type="button"
              class="input-eye"
              :aria-label="showConfirmPassword ? copy.hidePassword : copy.showPassword"
              :aria-pressed="showConfirmPassword"
              @click="showConfirmPassword = !showConfirmPassword"
            >
              <svg
                v-if="showConfirmPassword"
                class="ph ph-eye-slash"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
              >
                <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
                <circle cx="12" cy="12" r="2.75" />
                <path d="M3.5 3.5l17 17" />
              </svg>
              <svg v-else class="ph ph-eye" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
                <circle cx="12" cy="12" r="2.75" />
              </svg>
            </button>
          </div>
          <p v-if="fieldError.confirmPassword" id="auth-confirm-password-error" class="fieldnote">
            {{ fieldError.confirmPassword }}
          </p>
        </div>

        <!-- Forgot password? — v1.13.0: opens the in-view reset flow. -->
        <button v-if="!isRegister" type="button" class="text-link right" @click="startForgot">
          {{ copy.forgotPassword }}
        </button>

        <!-- Primary action — Screen 1 "Sign in" / Screen 2 "Create account". -->
        <button type="submit" class="action" :disabled="submitting">
          <span v-if="submitting" class="spinner" aria-hidden="true"></span>
          <svg v-else class="ph ph-arrow-right" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <path d="M4 12h15" />
            <path d="M13 6l6 6-6 6" />
          </svg>
          {{ submitLabel }}
        </button>

        <!-- A 40001 that names no field, or a 5xx: block-level, per prototype
             `.form-error` / `.info.warm`. -->
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>

        <!-- Screen 2's lock note. -->
        <div v-if="isRegister" class="info">
          <svg class="ph ph-lock-simple" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
            <rect x="4.5" y="10.5" width="15" height="10" rx="2" />
            <path d="M8 10.5V7a4 4 0 0 1 8 0v3.5" />
          </svg>
          <span>{{ copy.displayNameNote }}</span>
        </div>
      </form>

      <!-- ============ forgot-password flow (v1.13.0) ============ -->
      <!-- Two steps in one view: step 1 asks for the email and sends a code;
           step 2 collects the code + new password. Success returns to sign-in. -->
      <template v-if="isForgot">
        <div class="heading">
          <h1>{{ copy.forgotHeading }}</h1>
          <p>{{ copy.forgotSubheading }}</p>
        </div>

        <form class="stack auth-form" novalidate @submit.prevent="forgotSubmit">
          <!-- Step 1: email -->
          <div v-if="forgotStep === 1" class="field">
            <label class="fieldlabel" for="forgot-email">{{ copy.email }}</label>
            <div class="input" :class="{ invalid: fieldError.email }">
              <input
                id="forgot-email"
                ref="forgotEmailInput"
                v-model="forgot.email"
                type="email"
                name="email"
                autocomplete="email"
                inputmode="email"
                autocapitalize="none"
                spellcheck="false"
                maxlength="128"
                :placeholder="copy.emailPlaceholder"
                :aria-invalid="Boolean(fieldError.email)"
                @input="clearFieldError('email')"
              />
              <svg class="ph ph-envelope-simple" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                <path d="M2.5 6.5a2 2 0 0 1 2-2h15a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2z" />
                <path d="M2.5 7.5 12 13.5l9.5-6" />
              </svg>
            </div>
            <p v-if="fieldError.email" id="forgot-email-error" class="fieldnote">
              {{ fieldError.email }}
            </p>
          </div>

          <!-- Step 2: code + new password + confirm -->
          <template v-else>
            <div class="field">
              <label class="fieldlabel" for="forgot-code">{{ copy.verificationCode }}</label>
              <div class="input" :class="{ invalid: fieldError.code }">
                <input
                  id="forgot-code"
                  ref="forgotCodeInput"
                  v-model="forgot.code"
                  type="text"
                  name="code"
                  inputmode="numeric"
                  autocomplete="one-time-code"
                  maxlength="6"
                  :placeholder="copy.verificationCodePlaceholder"
                  :aria-invalid="Boolean(fieldError.code)"
                  @input="clearFieldError('code')"
                />
              </div>
              <p v-if="fieldError.code" id="forgot-code-error" class="fieldnote">
                {{ fieldError.code }}
              </p>
            </div>

            <div class="field">
              <label class="fieldlabel" for="forgot-new-password">{{ copy.newPassword }}</label>
              <div class="input" :class="{ invalid: fieldError.newPassword }">
                <input
                  id="forgot-new-password"
                  ref="forgotPasswordInput"
                  v-model="forgot.newPassword"
                  :type="showPassword ? 'text' : 'password'"
                  name="newPassword"
                  autocomplete="new-password"
                  :placeholder="copy.passwordHint"
                  :aria-invalid="Boolean(fieldError.newPassword)"
                  @input="clearFieldError('newPassword')"
                />
                <button
                  type="button"
                  class="input-eye"
                  :aria-label="showPassword ? copy.hidePassword : copy.showPassword"
                  :aria-pressed="showPassword"
                  @click="showPassword = !showPassword"
                >
                  <svg v-if="showPassword" class="ph ph-eye-slash" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
                    <circle cx="12" cy="12" r="2.75" />
                    <path d="M3.5 3.5l17 17" />
                  </svg>
                  <svg v-else class="ph ph-eye" viewBox="0 0 24 24" aria-hidden="true" focusable="false">
                    <path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12z" />
                    <circle cx="12" cy="12" r="2.75" />
                  </svg>
                </button>
              </div>
              <p v-if="fieldError.newPassword" id="forgot-new-password-error" class="fieldnote">
                {{ fieldError.newPassword }}
              </p>
            </div>

            <div class="field">
              <label class="fieldlabel" for="forgot-confirm">{{ copy.confirmPassword }}</label>
              <div class="input" :class="{ invalid: fieldError.confirmPassword }">
                <input
                  id="forgot-confirm"
                  v-model="forgot.confirmPassword"
                  :type="showConfirmPassword ? 'text' : 'password'"
                  name="confirmPassword"
                  autocomplete="new-password"
                  :placeholder="copy.confirmPasswordPlaceholder"
                  :aria-invalid="Boolean(fieldError.confirmPassword)"
                  @input="clearFieldError('confirmPassword')"
                />
              </div>
              <p v-if="fieldError.confirmPassword" id="forgot-confirm-error" class="fieldnote">
                {{ fieldError.confirmPassword }}
              </p>
            </div>
          </template>

          <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
          <button v-if="forgotStep === 1" type="submit" class="action" :disabled="submitting">
            {{ submitting ? copy.sendingCode : copy.sendCode }}
          </button>
          <button v-else type="submit" class="action" :disabled="submitting">
            {{ submitting ? copy.resetting : copy.resetAction }}
          </button>
        </form>

        <p v-if="codeSent" class="info" role="status">{{ copy.codeSent }}</p>

        <div class="personal">
          <button v-if="forgotStep === 2" type="button" class="text-link" @click="resendCode">
            {{ copy.resendCode }}
          </button>
          <button type="button" class="text-link" @click="backToLogin">
            {{ copy.backToSignIn }}
          </button>
        </div>
      </template>

      <!-- ============ demo entry (ruling #2) ============ -->
      <div v-if="!isRegister && !isForgot" class="demo-block">
        <button type="button" class="action outline" :disabled="submitting" @click="useDemo">
          {{ copy.tryDemo }}
        </button>
        <p class="demo-hint">{{ copy.tryDemoHint }}</p>
      </div>

      <!-- ============ bottom switch line — prototype `.personal` ============ -->
      <div v-if="!isForgot" class="personal">
        {{ isRegister ? copy.haveAccount : copy.newToMenuLoop }}
        <button type="button" class="text-link" @click="toggleMode">
          {{ isRegister ? copy.switchToLogin : copy.createAccount }}
        </button>
      </div>
    </main>

    <!-- Minimal toast. `MLToast` does not exist yet; contract 12 §4.1 pins it to
         bottom-right, green, 3200ms. Mirrored in auth.css as `.ml-toast`. -->
    <div v-if="toast" class="ml-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<script setup>
/**
 * UI01 logic.
 *
 * ERROR ROUTING (contract 03 processing table + the 401 subdivision):
 *   400xx → inline, attached to the field the message names
 *   40102 → toast, and the session is deliberately left alone: this code means
 *           "the credential you just typed is wrong", not "your session died".
 *           `shouldTeardownSession()` in api/http.js already excludes it.
 *   409xx / 5xx / network → toast with the backend's English message
 */

import { computed, nextTick, onBeforeUnmount, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { t } from '../i18n/en.js'
import { useAuthStore } from '../stores/auth.js'
import { sendResetCode, resetPassword } from '../api/auth.js'
import { ErrorCode } from '../constants/errorCodes.js'
import '../assets/styles/auth.css'

/**
 * One local alias so the template reads `copy.signIn` instead of `t.auth.signIn`.
 * `appName` lives under `t.app`, not `t.auth`, so it is merged in explicitly.
 */
const copy = { ...t.auth, appName: t.app.name }

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

/* ---------------- mode ---------------- */

/** @type {import('vue').Ref<'login'|'register'|'forgot'>} */
const mode = ref('login')
const isRegister = computed(() => mode.value === 'register')
const isForgot = computed(() => mode.value === 'forgot')

/* ---------------- form state ---------------- */

const form = reactive({
  displayName: '',
  email: '',
  password: '',
  confirmPassword: '',
})

/** v1.13.0 — forgot-password flow state. */
const forgot = reactive({
  email: '',
  code: '',
  newPassword: '',
  confirmPassword: '',
})
const forgotStep = ref(1) // 1 = ask email, 2 = code + new password
const codeSent = ref(false)

const fieldError = reactive({
  displayName: '',
  email: '',
  password: '',
  confirmPassword: '',
  code: '',
  newPassword: '',
})

const formError = ref('')
const showPassword = ref(false)
const showConfirmPassword = ref(false)
const submitting = ref(false)

const emailInput = ref(null)
const passwordInput = ref(null)
const displayNameInput = ref(null)
const forgotEmailInput = ref(null)
const forgotCodeInput = ref(null)
const forgotPasswordInput = ref(null)

const submitLabel = computed(() => {
  if (submitting.value) return isRegister.value ? copy.registering : copy.signingIn
  return isRegister.value ? copy.createAccountAction : copy.signIn
})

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

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})

/* ---------------- validation ---------------- */

/**
 * Deliberately loose, and identical to the backend's documented rule
 * (contract 03, `email` row: must contain "@" and a dot followed by 2+
 * characters, ≤128 chars). A stricter regex here would reject addresses the
 * API happily accepts.
 *
 * @param {string} value
 * @returns {boolean}
 */
function isValidEmail(value) {
  const v = value.trim()
  if (!v || v.length > 128) return false
  return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(v)
}

/**
 * Clear one field's error (called on input so the message disappears as soon
 * as the user starts fixing it — leaving a stale red note is worse than useless).
 *
 * @param {'displayName'|'email'|'password'|'confirmPassword'|'code'|'newPassword'} key
 */
function clearFieldError(key) {
  fieldError[key] = ''
  formError.value = ''
}

/**
 * Validate the form for the current mode.
 *
 * PASSWORD LENGTH — READ THIS BEFORE CHANGING IT
 * The prototype's "At least 8 characters" hint appears on Screen 2 (register)
 * only; Screen 1's login placeholder is "Enter your password". The 8-character
 * floor is therefore enforced on REGISTRATION only. Enforcing it on sign-in
 * would lock out every account whose password is 6–7 characters — passwords
 * the backend still accepts — with a client-side error and no way forward.
 *
 * @returns {boolean} true when the form may be submitted
 */
function validate() {
  fieldError.displayName = ''
  fieldError.email = ''
  fieldError.password = ''
  fieldError.confirmPassword = ''
  formError.value = ''

  let ok = true

  if (isRegister.value && !form.displayName.trim()) {
    fieldError.displayName = copy.errDisplayNameRequired
    ok = false
  }

  if (!form.email.trim()) {
    fieldError.email = copy.errEmailRequired
    ok = false
  } else if (!isValidEmail(form.email)) {
    fieldError.email = copy.errEmailInvalid
    ok = false
  }

  if (!form.password) {
    fieldError.password = copy.errPasswordRequired
    ok = false
  } else if (isRegister.value && form.password.length < 8) {
    // Frontend-only floor chosen by the user (contract 03, password-length
    // section). The API's own minimum is 6, so 6–7 characters are blocked here
    // and nowhere else. Do not lower this without the user's say-so.
    fieldError.password = copy.errPasswordMin8
    ok = false
  }

  if (isRegister.value) {
    if (!form.confirmPassword) {
      fieldError.confirmPassword = copy.errConfirmRequired
      ok = false
    } else if (form.confirmPassword !== form.password) {
      fieldError.confirmPassword = copy.errConfirmMismatch
      ok = false
    }
  }

  return ok
}

/** Focus the first invalid control so keyboard/screen-reader users land on it. */
async function focusFirstError() {
  await nextTick()
  if (fieldError.displayName) displayNameInput.value?.focus()
  else if (fieldError.email) emailInput.value?.focus()
  else if (fieldError.password || fieldError.confirmPassword) passwordInput.value?.focus()
}

/* ---------------- error mapping ---------------- */

/**
 * Turn an ApiError into the right surface: field, block, or toast.
 *
 * @param {any} error
 */
function handleError(error) {
  const code = Number(error?.code)
  const message = String(error?.message || '')

  // 400xx — validation. Attach to the field the message names when it names one.
  if (code >= 40000 && code < 40100) {
    if (code === ErrorCode.WEAK_PASSWORD) {
      fieldError.password = message || copy.errPasswordMin8
      return
    }
    if (/email/i.test(message)) {
      fieldError.email = message
      return
    }
    if (/password/i.test(message)) {
      fieldError.password = message
      return
    }
    if (/nickname|display name/i.test(message)) {
      fieldError.displayName = message
      return
    }
    formError.value = message || t.error.generic
    return
  }

  // Everything else is a toast. 40102 (invalid credentials) belongs here AND
  // must not touch the session — see the header note.
  if (error?.isNetwork) {
    showToast(t.error.network)
    return
  }
  showToast(message || (isRegister.value ? t.toast.registerFailed : t.toast.loginFailed))
}

/* ---------------- submit ---------------- */

/**
 * Where to go after a successful sign-in.
 *
 * The router guard already encodes the real rule (no family → /setup, family →
 * /), so this only picks the *requested* destination and lets `beforeEach`
 * decide. A `?redirect=` value is honoured only when it is a plain in-app path
 * — a value like `//evil.example` or an absolute URL would otherwise be a
 * ready-made open redirect.
 *
 * @returns {string}
 */
function afterLoginTarget() {
  const requested = route.query.redirect
  if (typeof requested === 'string' && requested.startsWith('/') && !requested.startsWith('//') && requested !== '/login') {
    return requested
  }
  return '/'
}

async function submit() {
  if (submitting.value) return
  if (!validate()) {
    await focusFirstError()
    return
  }

  submitting.value = true
  try {
    if (isRegister.value) {
      // `confirmPassword` is intentionally absent: contract 03 marks it as a
      // frontend-only field. The store strips it again as a second line of
      // defence, so it can never reach the wire.
      await auth.register({
        email: form.email.trim(),
        password: form.password,
        nickname: form.displayName.trim(),
      })
    } else {
      await auth.login({ email: form.email.trim(), password: form.password })
    }

    // Success: hand navigation to the guard. It reads `isAuthenticated` and
    // `hasFamily` from the store we just populated, so a brand-new account is
    // routed to /setup without this view knowing that /setup exists.
    await router.push(afterLoginTarget())
  } catch (error) {
    handleError(error)
  } finally {
    submitting.value = false
  }
}

/* ---------------- demo entry ---------------- */

/**
 * Requirement A07 / acceptance item 13 — one-click demo access.
 * Delegates to the store's single-session-minting path.
 */
async function useDemo() {
  if (submitting.value) return
  submitting.value = true
  try {
    await auth.tryDemoLogin()
    await router.push(afterLoginTarget())
  } catch (error) {
    handleError(error)
  } finally {
    submitting.value = false
  }
}

/* ---------------- forgot password (v1.13.0) ---------------- */

/** Open the in-view reset flow, seeded with the email already on the form. */
function startForgot() {
  mode.value = 'forgot'
  forgotStep.value = 1
  codeSent.value = false
  forgot.email = form.email.trim()
  forgot.code = ''
  forgot.newPassword = ''
  forgot.confirmPassword = ''
  formError.value = ''
  fieldError.email = ''
  fieldError.code = ''
  fieldError.newPassword = ''
  fieldError.confirmPassword = ''
  nextTick(() => forgotEmailInput.value?.focus())
}

/** Return to the sign-in form. */
function backToLogin() {
  mode.value = 'login'
  form.email = forgot.email
  formError.value = ''
  nextTick(() => emailInput.value?.focus())
}

/** Resend from step 2: go back to step 1 so the email can be re-verified. */
function resendCode() {
  forgotStep.value = 1
  codeSent.value = false
  forgot.code = ''
  formError.value = ''
  nextTick(() => forgotEmailInput.value?.focus())
}

/** Validate + submit whichever step of the reset flow is visible. */
async function forgotSubmit() {
  if (submitting.value) return
  formError.value = ''
  fieldError.email = ''
  fieldError.code = ''
  fieldError.newPassword = ''
  fieldError.confirmPassword = ''

  if (!isValidEmail(forgot.email)) {
    fieldError.email = copy.errEmailInvalid
    return
  }

  if (forgotStep.value === 1) {
    submitting.value = true
    try {
      await sendResetCode({ email: forgot.email.trim() })
      // Unified success: no enumeration. Advance to the code entry step.
      codeSent.value = true
      forgotStep.value = 2
      nextTick(() => forgotCodeInput.value?.focus())
    } catch (error) {
      // 42901 (resend too soon) is surfaced as a toast via handleForgotError.
      handleForgotError(error)
    } finally {
      submitting.value = false
    }
    return
  }

  // Step 2: validate code + passwords.
  if (!/^\d{6}$/.test(forgot.code.trim())) {
    fieldError.code = copy.errCodeRequired
  }
  if (!forgot.newPassword) {
    fieldError.newPassword = copy.errNewPasswordRequired
  } else if (forgot.newPassword.length < 8) {
    fieldError.newPassword = copy.errNewPasswordMin8
  }
  if (!forgot.confirmPassword) {
    fieldError.confirmPassword = copy.errConfirmRequired
  } else if (forgot.confirmPassword !== forgot.newPassword) {
    fieldError.confirmPassword = copy.errConfirmMismatch
  }
  if (fieldError.code || fieldError.newPassword || fieldError.confirmPassword) return

  submitting.value = true
  try {
    await resetPassword({
      email: forgot.email.trim(),
      code: forgot.code.trim(),
      newPassword: forgot.newPassword,
    })
    // Requirement: success navigates back to the login page.
    showToast(copy.resetSuccess)
    backToLogin()
  } catch (error) {
    handleForgotError(error)
  } finally {
    submitting.value = false
  }
}

/** Error mapping for the reset flow (400xx → inline field, else toast). */
function handleForgotError(error) {
  const code = Number(error?.code)
  const message = String(error?.message || '')
  if (code === ErrorCode.RESET_CODE_RESEND_TOO_SOON) {
    showToast(message)
    return
  }
  if (code === ErrorCode.INVALID_RESET_CODE) {
    fieldError.code = message || copy.errCodeRequired
    return
  }
  if (code === ErrorCode.RESET_PASSWORD_SAME_AS_OLD) {
    fieldError.newPassword = message
    return
  }
  if (code === ErrorCode.WEAK_PASSWORD) {
    fieldError.newPassword = message || copy.errNewPasswordMin8
    return
  }
  if (error?.isNetwork) {
    showToast(t.error.network)
    return
  }
  showToast(message || t.error.generic)
}

/** Flip between the two modes, keeping what the user already typed. */
function toggleMode() {
  mode.value = isRegister.value ? 'login' : 'register'
  formError.value = ''
  fieldError.displayName = ''
  fieldError.email = ''
  fieldError.password = ''
  fieldError.confirmPassword = ''
  showPassword.value = false
  showConfirmPassword.value = false
}
</script>
