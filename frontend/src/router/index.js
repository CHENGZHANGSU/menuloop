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
import HomeView from '../views/HomeView.vue'
import LoginView from '../views/LoginView.vue'
import FamilySetupView from '../views/FamilySetupView.vue'
import FamilyView from '../views/FamilyView.vue'
import FridgeView from '../views/FridgeView.vue'
import RecommendView from '../views/RecommendView.vue'
import WeekView from '../views/WeekView.vue'
import DishLibraryView from '../views/DishLibraryView.vue'
import VoteView from '../views/VoteView.vue'
import ResultView from '../views/ResultView.vue'
import MenuDetailView from '../views/MenuDetailView.vue'
import ShoppingView from '../views/ShoppingView.vue'
import FeedbackView from '../views/FeedbackView.vue'
import TasteMemoryView from '../views/TasteMemoryView.vue'
import DietaryPreferencesView from '../views/DietaryPreferencesView.vue'
import SettingsView from '../views/SettingsView.vue'
import StatsView from '../views/StatsView.vue'
import { useAuthStore } from '../stores/auth.js'

/**
 * Route table — UI01–UI13 all have real views (contract 02 §H for UI13).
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
    component: FamilySetupView,
    meta: { layout: 'auth', ui: 'UI02' },
    // Not `public`: the guard must know whether the visitor is authenticated
    // before deciding between /setup and /login. A user who already has a
    // family is bounced to / by rule 4 below.
  },
  {
    path: '/',
    name: 'home',
    component: HomeView,
    meta: { layout: 'main', ui: 'UI03' },
    // UI03 is real: HomeView renders the B01-B04 dashboard inside `AppShell`
    // (the shell owns the 5-entry navigation for every `layout: 'main'` route,
    // so the screens below still render it because they currently point here).
  },

  // ---------------------------------------------------------------------
  // Remaining screens. Components are intentionally not created yet.
  // ---------------------------------------------------------------------
  {
    path: '/fridge',
    name: 'fridge',
    component: FridgeView, // UI04: real inventory & clearance board
    meta: { layout: 'main', ui: 'UI04', adminEdit: true },
  },
  {
    // Meals tab landing page (2026-12): the "This week" schedule + dish library.
    // The tab path is unchanged so AppShell's highlight rule keeps working.
    path: '/menu/recommend',
    name: 'menuWeek',
    component: WeekView,
    meta: { layout: 'main', ui: 'UI05' },
  },
  {
    // D01-D10 recommendation flow moved here from the tab landing page;
    // reached via "Plan a meal >" and empty meal rows' "Plan >".
    path: '/menu/plan',
    name: 'recommend',
    component: RecommendView,
    meta: { layout: 'main', ui: 'UI05' },
  },
  {
    // Full dish library behind "Browse >" on the week view.
    path: '/menu/library',
    name: 'dishLibrary',
    component: DishLibraryView,
    meta: { layout: 'main', ui: 'UI05' },
  },
  {
    path: '/menu/vote/:decisionId',
    name: 'vote',
    component: VoteView, // UI06: ballot + server-clock countdown (module E)
    meta: { layout: 'main', ui: 'UI06' },
  },
  {
    path: '/menu/result/:decisionId',
    name: 'result',
    component: ResultView, // UI07: consensus results, confirm / restart (module E)
    meta: { layout: 'main', ui: 'UI07', admin: true },
  },
  {
    path: '/menu/detail/:menuId',
    name: 'menuDetail',
    component: MenuDetailView, // UI08: confirmed menu, cook claim, log dinner (module F)
    meta: { layout: 'main', ui: 'UI08' },
  },
  {
    path: '/menu/feedback/:mealId',
    name: 'feedback',
    component: FeedbackView, // UI10: after-dinner rating (module G)
    meta: { layout: 'main', ui: 'UI10' },
  },
  {
    path: '/shopping',
    name: 'shopping',
    component: ShoppingView, // UI09: one row per dimension, purchase intake (module F)
    meta: { layout: 'main', ui: 'UI09' },
  },
  {
    path: '/family',
    name: 'family',
    component: FamilyView,
    meta: { layout: 'main', ui: 'UI11' },
  },
  {
    path: '/family/taste',
    name: 'taste',
    component: TasteMemoryView, // UI12: household taste memory (module G)
    meta: { layout: 'main', ui: 'UI12' },
  },
  {
    path: '/family/dietary',
    name: 'dietary',
    component: DietaryPreferencesView, // UI11 restructure: A06 preference editor
    meta: { layout: 'main', ui: 'UI11' },
  },
  {
    path: '/family/stats',
    name: 'stats',
    component: StatsView, // UI13: data overview (module H, H01-H03)
    meta: { layout: 'main', ui: 'UI13' },
  },
  {
    path: '/settings',
    name: 'settings',
    component: SettingsView, // UI14: household name / account / avatar / password
    meta: { layout: 'main', ui: 'UI14' },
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
