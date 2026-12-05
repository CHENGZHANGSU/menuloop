/**
 * Mock adapter — a drop-in axios `adapter` that answers from local fixtures.
 *
 * WHY AN ADAPTER RATHER THAN STUBBING MODULES:
 * The adapter sits *below* the interceptors, so every mock response travels the
 * exact same path as a real one — envelope unwrapping, ApiError construction,
 * 401 session teardown, Idempotency-Key generation. If we mocked the api modules
 * instead, the interceptors would never execute and we would only discover their
 * bugs on the day the backend comes online.
 *
 * The handler returns the `{code, message, data}` envelope verbatim, so the mock
 * cannot accidentally "be nicer" than the real backend.
 */

import { ApiError } from '../ApiError.js'
import * as db from './data.js'

/** Simulated latency so loading/skeleton states are actually exercised. */
const LATENCY_MS = 140

/**
 * @param {string} method
 * @param {RegExp} pattern
 * @param {(ctx: {params: string[], query: URLSearchParams, body: any, config: any}) => any} handler
 */
function route(method, pattern, handler) {
  return { method: method.toUpperCase(), pattern, handler }
}

/** @param {any} data */
function ok(data) {
  return { code: 0, message: 'success', data }
}

/**
 * @param {number} code
 * @param {string} message
 */
function fail(code, message) {
  const err = new ApiError(code, message)
  // The envelope is what the real server returns; status mirrors contract 03 so
  // the axios error branch is reachable in mock mode too.
  err.envelope = { code, message, data: null }
  return err
}

function requireAdmin(config) {
  const user = db.users.admin // mock session is always the demo admin
  const isAdmin = user && user.role === 'ADMIN'
  if (!isAdmin) throw fail(40302, 'Forbidden: admin only')
  return user
}

/** Contract 02 §E: voting after the deadline is rejected with 40902. */
function assertVoteWindowOpen() {
  const deadline = Date.parse(db.state.cycle.deadline)
  if (Number.isFinite(deadline) && deadline <= Date.now()) {
    throw fail(40902, 'Voting deadline passed')
  }
}

const routes = [
  /* ---------------- A · auth & family ---------------- */
  route('POST', /^\/auth\/register$/, ({ body }) => {
    const exists = ['demo', 'member1', 'member2'].includes(String(body?.username || '').toLowerCase())
    if (exists) throw fail(40901, 'Username already exists')
    return ok({ token: 'mock-token-newcomer', user: { ...db.users.newcomer, nickname: body?.nickname || 'Newcomer' } })
  }),
  route('POST', /^\/auth\/login$/, ({ body }) => {
    const username = String(body?.username || '').toLowerCase()
    const isDemo = username === db.DEMO_CREDENTIALS.username
    const known = ['demo', 'member1', 'member2'].includes(username)
    if (!known) throw fail(40102, 'Invalid credentials')
    const user = isDemo ? db.users.admin : username === 'member1' ? db.users.member1 : db.users.member2
    return ok({ token: `mock-token-${user.id}`, user })
  }),
  route('GET', /^\/auth\/me$/, () => ok({ user: db.state.users.admin })),
  route('POST', /^\/auth\/logout$/, () => ok(null)),
  route('POST', /^\/families$/, ({ body }) => {
    if (db.state.users.admin.familyId) throw fail(40910, 'You already belong to a family')
    return ok({ family: { ...db.state.family, name: body?.name || 'New Family', inviteCode: 'NEW123', isDemo: false } })
  }),
  route('POST', /^\/families\/join$/, ({ body }) => {
    const code = String(body?.inviteCode || '').toUpperCase()
    if (code !== db.state.family.inviteCode) throw fail(40402, 'Invalid invite code')
    if (db.state.users.newcomer.familyId) throw fail(40910, 'You already belong to a family')
    return ok({ family: db.state.family, user: { ...db.users.newcomer, familyId: db.state.family.id, role: 'MEMBER' } })
  }),
  route('GET', /^\/families\/current$/, () => ok({ family: db.state.family })),
  route('GET', /^\/families\/members$/, () => ok({ items: db.state.members })),
  route('DELETE', /^\/families\/members\/([^/]+)$/, ({ params }) => {
    const admin = requireAdmin({})
    const target = db.state.members.find((m) => m.id === params[0])
    // v1.1: cross-family / unknown user → 40301, never 404 (enumeration probing).
    if (!target) throw fail(40301, 'Forbidden: family data isolated')
    if (target.id === admin.id) throw fail(40921, 'Owner cannot remove themselves')
    const admins = db.state.members.filter((m) => m.role === 'ADMIN')
    if (target.role === 'ADMIN' && admins.length <= 1) throw fail(40920, 'Cannot remove the only admin')
    return ok({ ok: true })
  }),
  route('POST', /^\/families\/invite-code\/refresh$/, () => {
    requireAdmin({})
    const code = Math.random().toString(36).slice(2, 8).toUpperCase()
    db.state.family.inviteCode = code
    return ok({ inviteCode: code })
  }),
  route('GET', /^\/users\/me\/preferences$/, () => ok({ preferences: db.state.preferences })),
  route('PUT', /^\/users\/me\/preferences$/, ({ body }) => {
    db.state.preferences = { ...db.state.preferences, ...(body || {}) }
    return ok({ preferences: db.state.preferences })
  }),

  /* ---------------- Settings (2026-12) ---------------- */
  route('PUT', /^\/settings\/family-name$/, ({ body }) => {
    db.state.family.name = String(body?.name || db.state.family.name)
    return ok({ family: db.state.family })
  }),
  route('PUT', /^\/settings\/username$/, ({ body }) => {
    const next = String(body?.username || '').trim()
    if (!/^[A-Za-z0-9_]{3,32}$/.test(next)) throw fail(40010, 'Username must be 3-32 letters, digits or underscore')
    db.state.users.admin.username = next
    return ok({ user: db.state.users.admin })
  }),
  route('PUT', /^\/settings\/avatar$/, ({ body }) => {
    db.state.users.admin.avatarUrl = body?.avatarUrl ?? null
    return ok({ user: db.state.users.admin })
  }),
  route('POST', /^\/demo\/reset$/, () => ok({ ok: true })),

  /* ---------------- B · home ---------------- */
  route('GET', /^\/home\/dashboard$/, () => ok(db.dashboard)),

  /* ---------------- C · inventory ---------------- */
  route('GET', /^\/inventory$/, ({ query }) => {
    let items = db.state.batches
    const q = (query.get('query') || '').toLowerCase()
    const category = query.get('category')
    const storageStatus = query.get('storageStatus')
    if (q) items = items.filter((b) => b.ingredientName.toLowerCase().includes(q))
    if (category) items = items.filter((b) => b.category === category)
    if (storageStatus) items = items.filter((b) => b.storageStatus === storageStatus)
    return ok({ items, page: 1, size: 20, total: items.length })
  }),
  route('POST', /^\/inventory$/, ({ body }) => {
    const ingredient = db.ingredients.find(
      (i) => i.name.toLowerCase() === String(body?.ingredientName || '').toLowerCase(),
    )
    const batch = {
      id: `b_mock_${db.state.batches.length + 1}`,
      ingredientId: ingredient ? ingredient.id : `i_new_${db.state.batches.length + 1}`,
      ingredientName: body?.ingredientName || 'Unknown',
      category: body?.category || 'OTHER',
      quantity: String(body?.quantity ?? '0'),
      unit: body?.unit || 'pc',
      expiryDate: body?.expiryDate || db.dateOnly(7),
      storageStatus: 'NORMAL',
      storageLocation: body?.storageLocation || 'FRIDGE',
      state: 'ACTIVE',
      source: 'MANUAL',
      remainingDays: 7,
      createdAt: db.isoOffset(0),
    }
    db.state.batches.unshift(batch)
    return ok({ batch })
  }),
  route('PUT', /^\/inventory\/batch\/([^/]+)$/, ({ params, body }) => {
    const batch = db.state.batches.find((b) => b.id === params[0])
    if (!batch) throw fail(40301, 'Forbidden: family data isolated')
    Object.assign(batch, {
      quantity: body?.quantity ?? batch.quantity,
      unit: body?.unit ?? batch.unit,
      expiryDate: body?.expiryDate ?? batch.expiryDate,
      storageLocation: body?.storageLocation ?? batch.storageLocation,
    })
    return ok({ batch })
  }),
  route('DELETE', /^\/inventory\/batch\/([^/]+)$/, ({ params }) => {
    const batch = db.state.batches.find((b) => b.id === params[0])
    if (!batch) throw fail(40301, 'Forbidden: family data isolated')
    batch.state = 'DISCARDED'
    return ok({ ok: true })
  }),
  route('GET', /^\/inventory\/expiring$/, () => ok(db.expiring)),
  route('POST', /^\/inventory\/parse-natural$/, ({ body }) => {
    const text = String(body?.text || '')
    if (!text.trim()) throw fail(40001, 'Invalid parameters')
    return ok({
      items: [{ ingredientName: 'Egg', quantity: '3', unit: 'pc', expiryDate: db.dateOnly(7), confidence: 0.9 }],
      requiresConfirmation: true,
    })
  }),
  route('POST', /^\/inventory\/voice-to-text$/, () => ok({ text: 'three eggs and two tomatoes' })),

  /* ---------------- D · ingredients, recipes, recommendations ---------------- */
  route('GET', /^\/ingredients$/, ({ query }) => {
    const q = (query.get('query') || '').toLowerCase()
    const items = q ? db.ingredients.filter((i) => i.name.toLowerCase().includes(q)) : db.ingredients
    return ok({ items, page: 1, size: 50, total: items.length })
  }),
  route('GET', /^\/recipes$/, ({ query }) => {
    const q = (query.get('query') || '').toLowerCase()
    const items = q ? db.state.recipes.filter((r) => r.name.toLowerCase().includes(q)) : db.state.recipes
    return ok({ items, page: 1, size: 20, total: items.length })
  }),
  route('POST', /^\/recipes$/, ({ body }) => {
    requireAdmin({})
    const recipe = {
      id: `r_mock_${db.state.recipes.length + 1}`,
      name: body?.name || 'New Recipe',
      imageUrl: null,
      description: body?.description || '',
      tags: body?.tags || [],
      ingredients: body?.ingredients || [],
    }
    db.state.recipes.push(recipe)
    return ok({ recipe })
  }),
  route('PUT', /^\/recipes\/([^/]+)$/, ({ params, body }) => {
    requireAdmin({})
    const recipe = db.state.recipes.find((r) => r.id === params[0])
    if (!recipe) throw fail(40401, 'Resource not found')
    Object.assign(recipe, body || {})
    return ok({ recipe })
  }),
  route('GET', /^\/recipes\/history$/, () => ok({ items: db.state.recipes.slice(0, 3) })),
  route('GET', /^\/recipes\/online$/, ({ query }) => {
    // 演示模式：有网时模拟 TheMealDB 返回 2 道线上菜；q=offline 可强制降级。
    if ((query.get('query') || '').toLowerCase() === 'offline') {
      return ok({ online: false, source: 'TheMealDB', items: [] })
    }
    return ok({
      online: true,
      source: 'TheMealDB',
      items: [
        {
          externalId: '52765',
          name: 'Chicken Handi',
          imageUrl: 'https://www.themealdb.com/images/media/meals/wyxwsp1486979827.jpg',
          category: 'Chicken',
          area: 'Indian',
          instructions: 'Heat oil in a pan and fry onions, ginger and garlic. Add chicken and spices, then simmer until cooked through. Serve with rice or flatbread.',
          youtubeUrl: 'https://www.youtube.com/watch?v=ZZt7TQK_f5M',
        },
        {
          externalId: '52959',
          name: 'Chocolate Gateau',
          imageUrl: 'https://www.themealdb.com/images/media/meals/yqtyqv1455319242.jpg',
          category: 'Dessert',
          area: 'British',
          instructions: 'Melt chocolate with butter, whisk eggs and sugar, fold in flour and bake at 180C for 25 minutes. Cool and dust with icing sugar.',
          youtubeUrl: 'https://www.youtube.com/watch?v=ZSEtBy-5mN4',
        },
      ],
    })
  }),

  route('POST', /^\/recommendations\/generate$/, ({ body }) => {
    // Contract 01 §1.17: unknown scene values are downgraded to NORMAL by the
    // server without a 400 — mirrored here so the UI cannot rely on an error.
    const scene = ['NORMAL', 'CLEARANCE', 'QUICK', 'GATHERING'].includes(body?.scene)
      ? body.scene
      : 'NORMAL'
    const candidates = db.state.candidates.map((c) => ({ ...c }))
    return ok({
      candidates,
      generatedAt: db.isoOffset(0),
      usedAi: false,
      scene,
      shortfall: candidates.length < 3,
    })
  }),
  route('PUT', /^\/recommendations\/candidates$/, ({ body }) => {
    const ids = body?.recipeIds || []
    const candidates = db.state.candidates.filter((c) => ids.includes(c.recipeId))
    return ok({ candidates })
  }),
  route('POST', /^\/ai\/recipe-generate$/, () => ok({ recipe: db.state.recipes[0], requiresConfirmation: true })),
  route('POST', /^\/ai\/substitute$/, ({ body }) =>
    ok({ substitutes: [{ ingredientId: 'i_spinach', name: 'Spinach', inStock: true }] }),
  ),

  /* ---------------- E · decisions ---------------- */
  route('POST', /^\/decisions$/, ({ body }) => {
    requireAdmin({})
    if (db.state.cycle && ['DRAFT', 'VOTING', 'SETTLED'].includes(db.state.cycle.status)) {
      throw fail(40911, 'Family already has an active cycle')
    }
    db.state.cycle = {
      ...db.state.cycle,
      id: db.state.cycle.id || 'c_09',
      status: 'DRAFT',
      targetDate: body?.targetDate || db.dateOnly(1),
      mealType: body?.mealType || 'DINNER',
      memberIds: body?.memberIds || db.members.map((m) => m.id),
      deadline: body?.deadline || db.isoOffset(4),
      serverTime: db.isoOffset(0),
    }
    return ok({ cycle: db.state.cycle })
  }),
  route('POST', /^\/decisions\/([^/]+)\/publish$/, ({ params }) => {
    requireAdmin({})
    db.state.cycle.status = 'VOTING'
    db.state.cycle.serverTime = db.isoOffset(0)
    return ok({ cycle: db.state.cycle })
  }),
  route('POST', /^\/decisions\/([^/]+)\/votes$/, ({ body }) => {
    assertVoteWindowOpen()
    const votes = body?.votes || []
    if (!Array.isArray(votes) || votes.length === 0) throw fail(40001, 'Invalid parameters')
    // Reject a HARD veto from a member with no matching restriction (contract 03).
    const prefs = db.state.memberPreferences['u_02']
    for (const v of votes) {
      if (v.vetoType === 'HARD' && !(prefs?.allergies || []).length) {
        throw fail(40001, 'Invalid parameters')
      }
    }
    return ok({ progress: { ...db.progress, serverTime: db.isoOffset(0) } })
  }),
  route('GET', /^\/decisions\/([^/]+)\/progress$/, () => ok({ ...db.progress, serverTime: db.isoOffset(0) })),
  route('GET', /^\/decisions\/([^/]+)\/results$/, () => ok(db.state.results)),
  route('POST', /^\/decisions\/([^/]+)\/settle$/, () => {
    db.state.cycle.status = 'SETTLED'
    return ok({ cycle: db.state.cycle, results: db.state.results })
  }),
  route('POST', /^\/decisions\/([^/]+)\/confirm$/, ({ body }) => {
    requireAdmin({})
    const ids = body?.recipeIds || []
    if (!ids.length) throw fail(40001, 'Invalid parameters')
    // A hard-excluded recipe can never be confirmed (contract 04 §9).
    const blocked = db.state.results.items.filter(
      (i) => i.consensus === 'EXCLUDED_HARD' && ids.includes(i.recipeId),
    )
    if (blocked.length && ids.length === blocked.length) throw fail(40904, 'No valid candidates')
    db.state.cycle.status = 'CONFIRMED'
    return ok({ menu: db.currentMenu, cycle: db.state.cycle })
  }),
  route('POST', /^\/decisions\/([^/]+)\/restart$/, () => {
    requireAdmin({})
    db.state.cycle.status = 'RESTARTED'
    return ok({ cycle: db.state.cycle, newCycleId: 'c_10' })
  }),
  route('POST', /^\/decisions\/([^/]+)\/menu-changed$/, () => ok({ list: db.shoppingList })),

  /* ---------------- F · menus, shopping, meals ---------------- */
  route('GET', /^\/menus\/current$/, () => ok({ menu: db.currentMenu })),
  route('GET', /^\/menus\/history$/, () => ok({ items: [db.currentMenu], page: 1, size: 20, total: 1 })),
  route('GET', /^\/menus\/week$/, ({ query }) => {
    // 7 天 × 3 餐骨架；mock 把 currentMenu（DINNER）放进明天的 DINNER 槽，
    // 其余槽位 menu=null（前端渲染 "No meal planned"）。
    const startParam = query.get('startDate')
    const start = startParam ? new Date(startParam + 'T00:00:00') : new Date()
    if (Number.isNaN(start.getTime())) throw fail(40001, 'startDate must be an ISO date (yyyy-MM-dd)')
    const dayMs = 24 * 60 * 60 * 1000
    const iso = (d) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10)
    const days = []
    for (let i = 0; i < 7; i++) {
      const date = new Date(start.getTime() + i * dayMs)
      const meals = ['BREAKFAST', 'LUNCH', 'DINNER'].map((mealType) => {
        const isTomorrowDinner = i === 1 && mealType === 'DINNER'
        return {
          mealType,
          menu: isTomorrowDinner ? { ...db.currentMenu, targetDate: iso(date) } : null,
          voting: null,
        }
      })
      days.push({ date: iso(date), meals })
    }
    return ok({
      startDate: iso(start),
      endDate: iso(new Date(start.getTime() + 6 * dayMs)),
      days,
    })
  }),
  route('POST', /^\/shopping-lists\/generate$/, () =>
    ok({ listId: db.shoppingList.id, items: db.state.shoppingItems }),
  ),
  route('GET', /^\/shopping-lists$/, () =>
    ok({ list: { ...db.shoppingList, items: db.state.shoppingItems } }),
  ),
  route('PUT', /^\/shopping-lists\/items\/([^/]+)$/, ({ params, body }) => {
    const item = db.state.shoppingItems.find((i) => i.id === params[0])
    if (!item) throw fail(40401, 'Resource not found')
    if (body?.purchaseQuantity !== undefined) item.purchaseQuantity = String(body.purchaseQuantity)
    if (body?.state !== undefined) item.state = body.state
    return ok({ item })
  }),
  route('POST', /^\/shopping-lists\/items\/([^/]+)\/purchase$/, ({ params, body }) => {
    const item = db.state.shoppingItems.find((i) => i.id === params[0])
    if (!item) throw fail(40401, 'Resource not found')
    // Strategy A idempotency: a repeat call returns the original result, code 0.
    if (item.state === 'PURCHASED') {
      return ok({ item, batch: db.state.batches.find((b) => b.source === 'PURCHASE') || null })
    }
    if (item.state !== 'PENDING') throw fail(40932, 'Batch is expired or discarded')
    item.state = 'PURCHASED'
    const batch = {
      id: `b_pur_${db.state.batches.length + 1}`,
      ingredientId: item.ingredientId,
      ingredientName: item.ingredientName,
      category: item.category,
      quantity: String(body?.actualQuantity ?? item.purchaseQuantity),
      unit: item.unit,
      expiryDate: db.dateOnly(7),
      storageStatus: 'NORMAL',
      storageLocation: 'FRIDGE',
      state: 'ACTIVE',
      source: 'PURCHASE',
      remainingDays: 7,
      createdAt: db.isoOffset(0),
    }
    db.state.batches.unshift(batch)
    return ok({ item, batch })
  }),
  route('POST', /^\/meals\/([^/]+)\/complete$/, ({ params, body }) => {
    const meal = db.state.currentMenu.meals.find((m) => m.id === params[0])
    if (!meal) throw fail(40401, 'Resource not found')
    if (meal.status === 'COMPLETED') {
      // Strategy A: idempotent replay returns the original result.
      return ok({ meal, inventoryUpdates: [] })
    }
    if (meal.status === 'CANCELLED') throw fail(40931, 'Meal already completed')
    const consumptions = body?.consumptions || []
    const updates = []
    for (const c of consumptions) {
      let remaining = Number(c.quantity)
      for (const batch of db.state.batches) {
        if (batch.ingredientId !== c.ingredientId) continue
        if (batch.state !== 'ACTIVE') continue
        if (batch.storageStatus === 'EXPIRED') throw fail(40932, 'Batch is expired or discarded')
        if (remaining <= 0) break
        const take = Math.min(Number(batch.quantity), remaining)
        batch.quantity = String(Number(batch.quantity) - take)
        updates.push({ batchId: batch.id, deducted: String(take) })
        remaining -= take
        if (Number(batch.quantity) === 0) batch.state = 'CONSUMED'
      }
      if (remaining > 0) throw fail(40905, 'Insufficient stock')
    }
    meal.status = 'COMPLETED'
    return ok({ meal, inventoryUpdates: updates })
  }),
  route('POST', /^\/meals\/([^/]+)\/cancel$/, ({ params }) => {
    const meal = db.state.currentMenu.meals.find((m) => m.id === params[0])
    if (!meal) throw fail(40401, 'Resource not found')
    if (meal.status !== 'PENDING') throw fail(40931, 'Meal already completed')
    meal.status = 'CANCELLED'
    return ok({ meal })
  }),
  route('POST', /^\/tasks\/([^/]+)\/claim$/, ({ params }) =>
    ok({ meal: { ...db.state.currentMenu.meals[0], assigneeId: 'u_02' } }),
  ),

  /* ---------------- G · feedback (contract 02 §G, v1.11.0) ---------------- */
  route('POST', /^\/feedback$/, ({ body }) => {
    const meal = db.state.currentMenu.meals.find((m) => m.id === body?.mealId)
    if (meal && meal.status === 'CANCELLED') {
      throw fail(40930, 'Feedback is only allowed for completed meals')
    }
    // POST is an upsert on (mealId, memberId, recipeId) — the mock holds one
    // demo member, so re-submitting the same key returns the same row.
    const recipe = db.state.recipes.find((r) => r.id === body?.recipeId)
    const key = { mealId: body?.mealId, recipeId: body?.recipeId }
    const existing = db.state.myFeedback.find(
      (f) => f.mealId === key.mealId && f.recipeId === key.recipeId,
    )
    const at = db.isoOffset(0)
    const feedback = existing
      ? Object.assign(existing, {
          rating: body?.rating || existing.rating,
          reason: body?.reason ?? null,
          note: body?.note ?? null,
          updatedAt: at,
        })
      : {
          feedbackId: `fb_mock_${db.state.myFeedback.length + 1}`,
          familyId: db.DEMO_FAMILY_ID,
          mealId: body?.mealId || null,
          recipeId: body?.recipeId || null,
          recipeName: recipe?.name || 'Unknown',
          memberId: db.users.admin.id,
          rating: body?.rating || 'OKAY',
          reason: body?.reason ?? null,
          note: body?.note ?? null,
          at,
          updatedAt: at,
        }
    if (!existing) db.state.myFeedback.unshift(feedback)
    return ok({ feedback: { ...feedback } })
  }),
  route('PUT', /^\/feedback\/([^/]+)$/, ({ params, body }) => {
    const feedback = db.state.myFeedback.find((f) => f.feedbackId === params[0])
    if (!feedback) throw fail(40301, 'Forbidden: family data isolated')
    if (body?.rating !== undefined) feedback.rating = body.rating
    if (body?.reason !== undefined) feedback.reason = body.reason
    if (body?.note !== undefined) feedback.note = body.note
    feedback.updatedAt = db.isoOffset(0)
    return ok({ feedback: { ...feedback } })
  }),
  route('DELETE', /^\/feedback\/([^/]+)$/, ({ params }) => {
    const i = db.state.myFeedback.findIndex((f) => f.feedbackId === params[0])
    if (i >= 0) db.state.myFeedback.splice(i, 1)
    // Idempotent: a repeat DELETE still answers ok (contract G-a).
    return ok({ ok: true })
  }),
  route('GET', /^\/feedback\/member\/([^/]+)$/, () => ok({ items: db.state.myFeedback })),
  route('GET', /^\/feedback\/family\/preferences$/, () => ok(db.familyPreferences)),
  route('GET', /^\/feedback\/hints\/([^/]+)$/, () => ok(db.feedbackHints)),
  route('GET', /^\/feedback\/visualization$/, () =>
    ok({ members: db.state.members, recipes: db.state.recipes.slice(0, 4), matrix: [] }),
  ),
  route('POST', /^\/ai\/taste-summary$/, () =>
    ok({ summary: 'The family prefers mild, home-style dishes.', source: 'RULES' }),
  ),

  /* ---------------- H · stats ---------------- */
  route('GET', /^\/stats\/ingredient-utilization$/, ({ query }) =>
    ok(db.statsForPeriod(query.get('periodDays')).ingredientUtilization),
  ),
  route('GET', /^\/stats\/recipe-preference$/, () => ok(db.stats.recipePreference)),
  route('GET', /^\/stats\/decision-completion$/, () => ok(db.stats.decisionCompletion)),

  /* ---------------- I · basics ---------------- */
  route('GET', /^\/health$/, () => ok(db.health)),
  route('GET', /^\/version$/, () => ok(db.version)),
  route('POST', /^\/ai\/toggle$/, ({ body }) => ok({ enabled: Boolean(body?.enabled) })),
]

/**
 * axios custom adapter.
 * @param {import('axios').InternalAxiosRequestConfig} config
 * @returns {Promise<any>}
 */
export async function mockAdapter(config) {
  const method = (config.method || 'get').toUpperCase()
  const raw = config.url || ''
  // Strip the baseURL prefix and the query string; keep the path for matching.
  const withoutBase = raw.startsWith('/api') ? raw.slice(4) : raw
  const [path, queryString = ''] = withoutBase.split('?')
  const query = new URLSearchParams(queryString)

  let body = config.data
  if (typeof body === 'string') {
    try {
      body = JSON.parse(body)
    } catch {
      body = null
    }
  }

  await new Promise((resolve) => setTimeout(resolve, LATENCY_MS))

  const match = routes.find((r) => r.method === method && r.pattern.test(path))

  const respond = (envelope) => ({
    data: envelope,
    status: 200,
    statusText: 'OK',
    headers: {},
    config,
    request: { responseURL: raw },
  })

  if (!match) {
    // Mirror the backend's SPA/404 behaviour: an unknown /api path is 404 with
    // an envelope, never a 500 and never a bare HTML page.
    return respond({ code: 40401, message: 'Resource not found', data: null })
  }

  const params = []
  const m = path.match(match.pattern)
  if (m) params.push(...m.slice(1))

  try {
    const data = match.handler({ params, query, body, config })
    return respond(data)
  } catch (error) {
    if (error instanceof ApiError) {
      // Resolve-with-envelope so the *success* interceptor converts it, proving
      // that branch is exercised (it is the one production uses most).
      return respond({ code: error.code, message: error.message, data: null })
    }
    return respond({ code: 50001, message: 'Internal server error', data: null })
  }
}

export default mockAdapter
