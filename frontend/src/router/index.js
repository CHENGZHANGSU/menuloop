/**
 * Router + guard — contract 05 §7, `02-前端需求-Vue/页面与路由.md`.
 *
 * GUARD SEMANTICS (the three rules the backend team asked for):
 *   1. no token                        → /login
 *   2. token but user.familyId === null → /setup
 *   3. already logged in + visiting /login or /setup → /
 *
 * On `familyId`: contract v1.1 removed global `non_null`, so the field is an
 * explicit `null` for a user without a family, NOT `undefined`. The auth store
 * exposes `hasFamily` which handles both, and that is what the guard uses — no
 * `=== undefined` checks anywhere.
 *
 * SESSION RESTORE: main.js is out of scope this round, so the guard itself
 * performs the one-time `/auth/me` restore on the first navigation. Without this,
 * a page refresh on a protected route would see an in-memory-empty store and
 * bounce a valid user to /login even though a token is persisted.
 */

import { createRouter, createWebHistory } from 'vue-router'
import { h } from 'vue'
import HomeView from '../views/HomeView.vue'
import LoginView from '../views/LoginView.vue'
import { useAuthStore } from '../stores/auth.js'

/**
 * PLACEHOLDER COMPONENT — deliberately inline.
 *
 * The setup screen is still in the UI planning stage, so no file is created
 * under `views/` and no styling is applied. This render function exists only so
 * the router table is complete and the guard is testable end to end; it is
 * replaced by a real view in the UI phase.
 *
 * It renders bare text (no classes), so it cannot be mistaken for a designed
 * page. NOTE: Vue 3 removed `this.$createElement`; the render option receives no
 * helper argument, so `h` is imported from 'vue' directly.
 *
 * (`/login` is no longer a placeholder — it renders views/LoginView.vue.)
 */
const PlaceholderSetup = {
  name: 'PlaceholderSetup',
  render() {
    return h('div', { 'data-placeholder': 'ui02-setup' }, 'UI02 Family setup (pending)')
  },
}

/**
 * Route table.
 *
 * UI01–UI13 are all listed so the navigation surface is settled, but only the
 * three P0 entry points the current milestone covers have a component. The other
 * ten point at the same placeholder and carry a TODO — wiring them to real views
 * is a one-line change each once the UI plan lands.
 */
export const routes = [
  {
    path: '/login',
    name: 'login',
    component: LoginView,
    meta: { public: true, layout: 'auth', ui: 'UI01' },
    // UI01 stays a single route: login and register are two modes of one screen
    // (the page-and-route spec lists one page, UI01, for both).
  },
  {
    path: '/setup',
    name: 'setup',
    component: PlaceholderSetup,
    meta: { layout: 'auth', ui: 'UI02' },
    // TODO(UI02): replace PlaceholderSetup with views/FamilySetupView.vue
  },
  {
    path: '/',
    name: 'home',
    component: HomeView,
    meta: { layout: 'main', ui: 'UI03' },
    // NOTE: HomeView is the pre-existing scaffold page; left untouched per scope.
  },

  // ---------------------------------------------------------------------
  // Remaining screens. Components are intentionally not created yet.
  // ---------------------------------------------------------------------
  {
    path: '/fridge',
    name: 'fridge',
    component: HomeView, // TODO(UI04): views/FridgeView.vue — inventory & clearance board
    meta: { layout: 'main', ui: 'UI04', adminEdit: true },
  },
  {
    path: '/menu/recommend',
    name: 'recommend',
    component: HomeView, // TODO(UI05): views/RecommendView.vue — candidates & reasons
    meta: { layout: 'main', ui: 'UI05' },
  },
  {
    path: '/menu/vote/:decisionId',
    name: 'vote',
    component: HomeView, // TODO(UI06): views/VoteView.vue — server-clock countdown
    meta: { layout: 'main', ui: 'UI06' },
  },
  {
    path: '/menu/result/:decisionId',
    name: 'result',
    component: HomeView, // TODO(UI07): views/ResultView.vue — consensus & confirm
    meta: { layout: 'main', ui: 'UI07', admin: true },
  },
  {
    path: '/menu/detail/:menuId',
    name: 'menuDetail',
    component: HomeView, // TODO(UI08): views/MenuDetailView.vue
    meta: { layout: 'main', ui: 'UI08' },
  },
  {
    path: '/menu/feedback/:mealId',
    name: 'feedback',
    component: HomeView, // TODO(UI10): views/FeedbackView.vue
    meta: { layout: 'main', ui: 'UI10' },
  },
  {
    path: '/shopping',
    name: 'shopping',
    component: HomeView, // TODO(UI09): views/ShoppingView.vue — one row per dimension
    meta: { layout: 'main', ui: 'UI09' },
  },
  {
    path: '/family',
    name: 'family',
    component: HomeView, // TODO(UI11): views/FamilyView.vue — members & invite code
    meta: { layout: 'main', ui: 'UI11' },
  },
  {
    path: '/family/taste',
    name: 'taste',
    component: HomeView, // TODO(UI12): views/TasteMemoryView.vue
    meta: { layout: 'main', ui: 'UI12' },
  },
  {
    path: '/family/stats',
    name: 'stats',
    component: HomeView, // TODO(UI13): views/StatsView.vue — P1, contract schema pending
    meta: { layout: 'main', ui: 'UI13' },
  },

  // Unknown paths fall back to home rather than rendering nothing.
  { path: '/:pathMatch(.*)*', redirect: '/' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior() {
    return { top: 0 }
  },
})

/** @type {Promise<string>|null} the one-time session restore, shared by all navigations */
let restorePromise = null

/**
 * Run `/auth/me` exactly once per page load.
 * Concurrent navigations await the same promise so boot cannot fire two requests.
 */
function ensureSessionReady() {
  if (!restorePromise) {
    const auth = useAuthStore()
    // Only worth calling when a token actually exists; otherwise the result is
    // already known and we avoid a pointless 401.
    restorePromise = auth.isAuthenticated ? auth.restore() : Promise.resolve('anonymous')
  }
  return restorePromise
}

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  await ensureSessionReady()

  // 1. Public routes are always reachable.
  if (to.meta.public) {
    // Rule 3: an authenticated visitor has no business on /login.
    if (to.name === 'login' && auth.isAuthenticated && auth.hasFamily) {
      return { path: '/' }
    }
    // A logged-in user without a family belongs in /setup, not /login.
    if (to.name === 'login' && auth.isAuthenticated && !auth.hasFamily) {
      return { path: '/setup' }
    }
    return true
  }

  // 2. No token → login.
  if (!auth.isAuthenticated) {
    return { path: '/login', query: to.fullPath !== '/' ? { redirect: to.fullPath } : undefined }
  }

  // 3. Authenticated but not in a family → setup.
  //    `hasFamily` treats both null and missing as "no family" (v1.1: explicit null).
  if (!auth.hasFamily && to.name !== 'setup') {
    return { path: '/setup' }
  }

  // 4. Already has a family → /setup is pointless.
  if (auth.hasFamily && to.name === 'setup') {
    return { path: '/' }
  }

  // 5. Role gate. Frontend hiding is a courtesy only — the backend still enforces
  //    40302 on every admin endpoint (contract 05 §8).
  if (to.meta.admin && !auth.isAdmin) {
    return { path: '/' }
  }

  return true
})

/**
 * Test/HMR hook: forget the cached restore so the next navigation re-runs it.
 * Exported so the verification script can exercise the guard deterministically.
 */
export function resetSessionRestore() {
  restorePromise = null
}

export default router
