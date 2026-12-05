<!--
  App shell - contract 12 section3, the ONLY layout the app renders inside.

      .app-shell
        aside.sidebar           >=690px   logo + 5 nav items + footer links
        .workspace
          header.toolbar        back-arrow (nested) or logo, page label, avatar
          main#main             <slot/>
      nav.mobile-nav            <690px   the same 5 items, fixed bottom

  WHY THIS STRUCTURE IS COPIED RATHER THAN REINVENTED
  --------------------------------------------------
  Contract 12 section3 calls the prototype's `render()` "the only correct structure"
  and the CSS in `home.css` is transcribed from the same prototype rules
  (`.app-shell` grid 205px + 1fr, `.sidebar` sticky with `gap: 32px`,
  `.mobile-nav` fixed with the iOS safe-area padding). Every measurement in
  section3.1 is asserted by a check in the delivery note; changing the nesting would
  invalidate them.

  TWO PLACES WHERE THE SHELL DELIBERATELY DIVERGES (both reported)
  ---------------------------------------------------------------
  1. The brand lockup lives ONCE per breakpoint: sidebar on desktop, toolbar on
     mobile. Rendering both put two "MenuLoop" logos on one screen.
  2. The sidebar divider is `border-right`, not the "left border" of section 3.1 - see the
     note inside `home.css` section4. The prototype's own rule is border-right and
     only that draws a divider between the two columns.

  NAVIGATION SCOPE
  ----------------
  The five entries are exactly the five from section3 / requirement I01:
  Home `/` - Fridge `/fridge` - Meals `/menu/recommend` - Shop `/shopping` -
  Family `/family`. "Meals" points at the recommendation screen because that is
  the only P0 entry of the menu family that is always reachable (vote and result
  need a `decisionId`); it stays highlighted for every `/menu/*` route.

  The shell owns NO data fetching. It reads `auth` for the avatar and the log-out
  action and nothing else, so a failed dashboard request can never break the
  navigation.
-->

<template>
  <div class="app-shell-root">
    <div class="app-shell">
      <!-- ================= sidebar (>=690px) ================= -->
      <aside class="sidebar">
        <RouterLink class="logo" to="/">
          <span class="mark">
            <AppIcon name="bowl-food" />
          </span>
          {{ copy.appName }}
        </RouterLink>

        <nav class="sidebar-home" :aria-label="copy.navLabel">
          <AppNavItem
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            :icon="item.icon"
            :label="item.label"
            :active="activeTo === item.to"
          />
        </nav>

        <div class="sidebar-footer">
          <RouterLink class="text-link" to="/family">
            <AppIcon name="users-three" />
            {{ copy.household }}
          </RouterLink>
          <button type="button" class="action outline" :disabled="loggingOut" @click="logOut">
            <span v-if="loggingOut" class="spinner" aria-hidden="true"></span>
            <AppIcon v-else name="sign-out" />
            {{ loggingOut ? copy.loggingOut : copy.logOut }}
          </button>
        </div>
      </aside>

      <!-- ================= workspace ================= -->
      <div class="workspace">
        <header class="toolbar mobile-toolbar">
          <button v-if="nested" type="button" class="circle" :aria-label="copy.back" @click="goBack">
            <AppIcon name="arrow-left" />
          </button>
          <RouterLink v-else class="logo" to="/">
            <span class="mark">
              <AppIcon name="bowl-food" />
            </span>
            {{ copy.appName }}
          </RouterLink>

          <span class="toplabel page">{{ pageLabel }}</span>

          <RouterLink
            class="avatar avatar-link"
            :class="avatarTone"
            :title="copy.settingsLink"
            :aria-label="copy.settingsLink"
            to="/settings"
          >
            <img v-if="avatarUrl" :src="avatarUrl" :alt="displayName" />
            <template v-else>{{ initial }}</template>
          </RouterLink>
        </header>

        <main id="main">
          <slot />
        </main>
      </div>
    </div>

    <!-- ================= bottom tabs (<690px) ================= -->
    <nav class="mobile-nav" :aria-label="copy.navLabel">
      <AppNavItem
        v-for="item in navItems"
        :key="item.to"
        :to="item.to"
        :icon="item.icon"
        :label="item.label"
        :active="activeTo === item.to"
      />
    </nav>

    <!-- Shell-level toast: a failed log-out is the only thing this component
         can fail at, and it must not be silent. -->
    <div v-if="toast" class="ml-toast" role="status" aria-live="polite">{{ toast }}</div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { t } from '../../i18n/en.js'
import { useAuthStore } from '../../stores/auth.js'
import AppNavItem from './AppNavItem.vue'
import AppIcon from '../common/AppIcon.vue'
import '../../assets/styles/home.css'

const copy = {
  ...t.shell,
  appName: t.app.name,
}

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

/**
 * The five primary destinations, in prototype order. `icon` is the Phosphor
 * name from contract 12 section2.2 (house / snowflake / fork-knife /
 * shopping-bag-open / users-three).
 */
const navItems = computed(() => [
  { to: '/', icon: 'house', label: copy.nav.home },
  { to: '/fridge', icon: 'snowflake', label: copy.nav.fridge },
  { to: '/menu/recommend', icon: 'fork-knife', label: copy.nav.meals },
  { to: '/shopping', icon: 'shopping-bag-open', label: copy.nav.shop },
  { to: '/family', icon: 'users-three', label: copy.nav.family },
])

/**
 * Which tab is highlighted.
 *
 * A tab owns a whole ROUTE FAMILY, not just its own path: voting, results, the
 * confirmed menu and per-meal feedback are all "Meals" (contract 12 section5 maps
 * UI05-UI08 + UI10 to the menu family), and taste memory / stats are "Family".
 * `ownerOf` states that mapping explicitly instead of relying on string
 * prefixes - a prefix test on `/menu` would be right today and wrong as soon as
 * a route such as `/menus` appears, and it silently makes Home active (the
 * fallback) for every nested path it misses.
 *
 * @type {Array<[RegExp, string]>} [route-family pattern, owning tab]
 */
const OWNERS = [
  [/^\/fridge(\/|$)/, '/fridge'],
  [/^\/menu(\/|$)/, '/menu/recommend'],
  [/^\/shopping(\/|$)/, '/shopping'],
  [/^\/family(\/|$)/, '/family'],
]

const activeTo = computed(() => {
  const path = route.path
  const owner = OWNERS.find(([pattern]) => pattern.test(path))
  return owner ? owner[1] : '/'
})

/**
 * A nested route is one that its tab owns but is not the tab's own landing page
 * (contract 12 section3: the toolbar shows a back arrow when `nested`, else the
 * brand). `/menu/recommend` is a tab, so it is not nested; `/menu/vote/1` is.
 */
const nested = computed(() => route.path !== activeTo.value)

/**
 * Page label for the mobile toolbar.
 *
 * Nested screens are titled by their own name from `i18n/en.js`; a top-level
 * screen is titled by its tab. Nothing here is invented copy - every string is
 * re-used from an existing branch so UI06/UI07/UI10 keep one source of truth.
 */
const pageLabel = computed(() => {
  const byName = {
    vote: t.vote.title,
    result: t.result.title,
    menuDetail: t.menu.title,
    feedback: t.feedback.title,
    menuWeek: t.week.title,
    dishLibrary: t.week.libraryTitle,
    taste: t.family.tasteTitle,
    dietary: t.family.dietaryHeading,
    stats: t.family.statsTitle,
    settings: t.settings.title,
  }
  const named = byName[String(route.name ?? '')]
  if (named) return named
  const active = navItems.value.find((item) => item.to === activeTo.value)
  return active ? active.label : copy.household
})

/* ---------------- identity ---------------- */

const displayName = computed(() => auth.displayName || '')

/** Uploaded avatar (data URL) falls back to the deterministic initial. */
const avatarUrl = computed(() => auth.user?.avatarUrl || '')

const initial = computed(() => {
  const name = displayName.value.trim()
  return name ? name.slice(0, 1).toUpperCase() : '?'
})

/**
 * Deterministic avatar tone. The prototype cycles `.a1/.a2/.a3` by member
 * index; there is no index here, so the initial is hashed. Stable per user,
 * which is what "the same person always has the same colour" requires.
 */
const avatarTone = computed(() => `a${(initial.value.charCodeAt(0) % 3) + 1}`)

/* ---------------- actions ---------------- */

const loggingOut = ref(false)
const toast = ref('')
let toastTimer = null

/**
 * @param {string} message
 */
function showToast(message) {
  if (!message) return
  toast.value = message
  if (toastTimer) clearTimeout(toastTimer)
  // 3200ms is contract 12 section4.1's auto-dismiss window.
  toastTimer = setTimeout(() => {
    toast.value = ''
    toastTimer = null
  }, 3200)
}

onBeforeUnmount(() => {
  if (toastTimer) clearTimeout(toastTimer)
})

/**
 * Sign out. The store's `logout()` already swallows a failing `/auth/logout`
 * (the token is stateless, so a network blip must not trap the user), so there
 * is nothing to catch here; the navigation happens unconditionally and the
 * router guard sends us to /login.
 */
async function logOut() {
  if (loggingOut.value) return
  loggingOut.value = true
  try {
    await auth.logout()
    await router.push('/login')
  } catch {
    showToast(copy.logOutFailed)
  } finally {
    loggingOut.value = false
  }
}

/**
 * Back from a nested screen to its owning tab. `router.back()` alone is not
 * enough: a deep link opened in a fresh tab has no history, and the button would
 * be a no-op.
 */
function goBack() {
  const parent = activeTo.value
  if (typeof window !== 'undefined' && window.history.state?.back) {
    router.back()
    return
  }
  router.push(parent)
}
</script>
