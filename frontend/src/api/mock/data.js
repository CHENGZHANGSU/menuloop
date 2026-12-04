/**
 * Mock fixtures, transcribed field-by-field from `contracts/02-REST-API契约.md`
 * and `contracts/01-领域模型与枚举.md` (v1.1.0).
 *
 * Ground rules for anything added here:
 *   1. Never invent a field the contract does not define.
 *   2. Every value must be a legal member of its enum (see src/constants/enums.js).
 *   3. `quantity`-like fields are STRINGS ("6", "0.5"); `avgScore`/`matchScore`
 *      are NUMBERS with 2 decimals (contract 01 §2.8, v1.1 revision).
 *   4. `EXCLUDED_HARD` items carry `avgScore: 0.00` — not null, not omitted
 *      (contract 04 §7 constraint 2).
 *   5. Dates are ISO-8601 with offset; date-only fields are YYYY-MM-DD.
 *
 * Timestamps are computed relative to "now" at module load so the expiry badges
 * and vote countdown stay meaningful no matter when the app is opened.
 */

const NOW = new Date()

/** @param {number} days */
function dateOnly(offsetDays) {
  const d = new Date(NOW.getTime() + offsetDays * 86400000)
  return d.toISOString().slice(0, 10)
}

/** @param {number} hours */
function isoOffset(hours) {
  // Emit a real +08:00 offset the way the backend does, rather than 'Z'.
  const d = new Date(NOW.getTime() + hours * 3600000)
  const pad = (n) => String(Math.floor(Math.abs(n))).padStart(2, '0')
  const sign = '+'
  return (
    `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}` +
    `T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}${sign}08:00`
  )
}

export const DEMO_CREDENTIALS = Object.freeze({ username: 'demo', password: 'Demo1234' })

/**
 * The demo family id as actually issued by the running backend. Fixtures use the
 * real value so a mock session and a live session are interchangeable — a
 * hard-coded 'f_01' would make the two paths behave differently.
 */
export const DEMO_FAMILY_ID = 'f_01M8RGV0WENJ1H1Q3ECACHE60Z'

export const users = {
  admin: {
    id: 'u_01',
    username: 'demo',
    nickname: 'Demo Admin',
    email: 'demo@menuloop.app',
    familyId: DEMO_FAMILY_ID,
    role: 'ADMIN',
    createdAt: isoOffset(-720),
  },
  member1: {
    id: 'u_02',
    username: 'member1',
    nickname: 'Mia',
    email: 'member1@menuloop.app',
    familyId: DEMO_FAMILY_ID,
    role: 'MEMBER',
    createdAt: isoOffset(-700),
  },
  member2: {
    id: 'u_03',
    username: 'member2',
    nickname: 'Ken',
    email: 'member2@menuloop.app',
    familyId: DEMO_FAMILY_ID,
    role: 'MEMBER',
    createdAt: isoOffset(-680),
  },
  // A freshly registered user has no family yet. Contract 02 §A: familyId and
  // role are `null` (v1.1 removed global non_null inclusion), NOT undefined.
  newcomer: {
    id: 'u_09',
    username: 'newcomer',
    nickname: 'Newcomer',
    email: null,
    familyId: null,
    role: null,
    createdAt: isoOffset(0),
  },
}

export const family = {
  id: DEMO_FAMILY_ID,
  name: 'The Demo Family',
  inviteCode: 'DEMO01',
  isDemo: true,
  currentCycleId: 'c_09',
  createdAt: isoOffset(-720),
}

export const members = [
  { id: 'u_01', nickname: 'Demo Admin', role: 'ADMIN', joinedAt: isoOffset(-720) },
  { id: 'u_02', nickname: 'Mia', role: 'MEMBER', joinedAt: isoOffset(-700) },
  { id: 'u_03', nickname: 'Ken', role: 'MEMBER', joinedAt: isoOffset(-680) },
]

export const preferences = {
  memberId: 'u_01',
  tasteTags: ['MILD', 'LESS_OIL'],
  favoriteIngredients: ['i_egg', 'i_tomato'],
  allergies: [],
  longTermAvoids: ['i_coriander'],
}

export const memberPreferences = {
  // u_02 is allergic to peanut — this is what makes r_05 EXCLUDED_HARD even
  // though nobody has cast a HARD veto (contract 04 §7, v1.1 revision).
  u_02: {
    memberId: 'u_02',
    tasteTags: ['SPICY'],
    favoriteIngredients: ['i_chicken'],
    allergies: ['i_peanut'],
    longTermAvoids: [],
  },
}

/** GET /api/ingredients — master data (contract 02 §D, added in v1.1). */
export const ingredients = [
  { id: 'i_egg', name: 'Egg', category: 'OTHER', defaultUnit: 'pc' },
  { id: 'i_tomato', name: 'Tomato', category: 'VEGETABLE', defaultUnit: 'pc' },
  { id: 'i_chicken', name: 'Chicken Thigh', category: 'MEAT', defaultUnit: 'g' },
  { id: 'i_rice', name: 'Rice', category: 'STAPLE', defaultUnit: 'g' },
  { id: 'i_broccoli', name: 'Broccoli', category: 'VEGETABLE', defaultUnit: 'g' },
  { id: 'i_peanut', name: 'Peanut', category: 'OTHER', defaultUnit: 'g' },
  { id: 'i_coriander', name: 'Coriander', category: 'VEGETABLE', defaultUnit: 'bunch' },
  { id: 'i_milk', name: 'Milk', category: 'DAIRY', defaultUnit: 'ml' },
  { id: 'i_soy', name: 'Soy Sauce', category: 'CONDIMENT', defaultUnit: 'ml' },
  { id: 'i_spinach', name: 'Spinach', category: 'VEGETABLE', defaultUnit: 'g' },
]

/**
 * Inventory batches (contract 01 §2.4). Mix of NORMAL / NEAR_EXPIRY / EXPIRED so
 * the fridge board and the clearance tab both have content, and so the
 * "EXPIRED never participates" rule is visually demonstrable.
 */
export const batches = [
  {
    id: 'b_01',
    ingredientId: 'i_egg',
    ingredientName: 'Egg',
    category: 'OTHER',
    quantity: '6',
    unit: 'pc',
    expiryDate: dateOnly(3),
    storageStatus: 'NEAR_EXPIRY',
    storageLocation: 'FRIDGE',
    state: 'ACTIVE',
    source: 'MANUAL',
    remainingDays: 3,
    createdAt: isoOffset(-48),
  },
  {
    id: 'b_02',
    ingredientId: 'i_tomato',
    ingredientName: 'Tomato',
    category: 'VEGETABLE',
    quantity: '4',
    unit: 'pc',
    expiryDate: dateOnly(2),
    storageStatus: 'NEAR_EXPIRY',
    storageLocation: 'FRIDGE',
    state: 'ACTIVE',
    source: 'MANUAL',
    remainingDays: 2,
    createdAt: isoOffset(-48),
  },
  {
    id: 'b_03',
    ingredientId: 'i_milk',
    ingredientName: 'Milk',
    category: 'DAIRY',
    quantity: '500',
    unit: 'ml',
    expiryDate: dateOnly(1),
    storageStatus: 'NEAR_EXPIRY',
    storageLocation: 'FRIDGE',
    state: 'ACTIVE',
    source: 'PURCHASE',
    remainingDays: 1,
    createdAt: isoOffset(-72),
  },
  {
    id: 'b_04',
    ingredientId: 'i_rice',
    ingredientName: 'Rice',
    category: 'STAPLE',
    quantity: '2000',
    unit: 'g',
    expiryDate: dateOnly(120),
    storageStatus: 'NORMAL',
    storageLocation: 'ROOM_TEMP',
    state: 'ACTIVE',
    source: 'MANUAL',
    remainingDays: 120,
    createdAt: isoOffset(-200),
  },
  {
    id: 'b_05',
    ingredientId: 'i_soy',
    ingredientName: 'Soy Sauce',
    category: 'CONDIMENT',
    quantity: '300',
    unit: 'ml',
    expiryDate: dateOnly(90),
    storageStatus: 'NORMAL',
    storageLocation: 'ROOM_TEMP',
    state: 'ACTIVE',
    source: 'MANUAL',
    remainingDays: 90,
    createdAt: isoOffset(-200),
  },
  {
    id: 'b_06',
    ingredientId: 'i_broccoli',
    ingredientName: 'Broccoli',
    category: 'VEGETABLE',
    quantity: '300',
    unit: 'g',
    expiryDate: dateOnly(-1),
    storageStatus: 'EXPIRED',
    storageLocation: 'FRIDGE',
    state: 'ACTIVE',
    source: 'MANUAL',
    remainingDays: -1,
    createdAt: isoOffset(-96),
  },
  {
    id: 'b_07',
    ingredientId: 'i_spinach',
    ingredientName: 'Spinach',
    category: 'VEGETABLE',
    quantity: '200',
    unit: 'g',
    expiryDate: dateOnly(5),
    storageStatus: 'NORMAL',
    storageLocation: 'FREEZER',
    state: 'DISCARDED',
    source: 'MANUAL',
    remainingDays: 5,
    createdAt: isoOffset(-120),
  },
]

export const expiring = {
  expired: [batches.find((b) => b.storageStatus === 'EXPIRED')],
  // Contract 02 §C: nearExpiry sorted by remainingDays ascending.
  nearExpiry: batches
    .filter((b) => b.storageStatus === 'NEAR_EXPIRY')
    .sort((a, b) => a.remainingDays - b.remainingDays),
}

export const recipes = [
  {
    id: 'r_01',
    name: 'Tomato Egg Stir-fry',
    imageUrl: null,
    description: 'Classic home-style dish',
    tags: ['MILD'],
    ingredients: [
      { ingredientId: 'i_tomato', ingredientName: 'Tomato', quantity: '2', unit: 'pc' },
      { ingredientId: 'i_egg', ingredientName: 'Egg', quantity: '3', unit: 'pc' },
    ],
  },
  {
    id: 'r_02',
    name: 'Garlic Broccoli',
    imageUrl: null,
    description: 'Quick vegetable side',
    tags: ['MILD', 'QUICK'],
    ingredients: [
      { ingredientId: 'i_broccoli', ingredientName: 'Broccoli', quantity: '300', unit: 'g' },
    ],
  },
  {
    id: 'r_03',
    name: 'Chicken Rice Bowl',
    imageUrl: null,
    description: 'Filling one-bowl meal',
    tags: ['SAVORY'],
    ingredients: [
      { ingredientId: 'i_chicken', ingredientName: 'Chicken Thigh', quantity: '400', unit: 'g' },
      { ingredientId: 'i_rice', ingredientName: 'Rice', quantity: '300', unit: 'g' },
      { ingredientId: 'i_soy', ingredientName: 'Soy Sauce', quantity: '30', unit: 'ml' },
    ],
  },
  {
    id: 'r_04',
    name: 'Coriander Egg Drop Soup',
    imageUrl: null,
    description: 'Light soup',
    tags: ['MILD'],
    ingredients: [
      { ingredientId: 'i_egg', ingredientName: 'Egg', quantity: '2', unit: 'pc' },
      { ingredientId: 'i_coriander', ingredientName: 'Coriander', quantity: '1', unit: 'bunch' },
    ],
  },
  {
    id: 'r_05',
    name: 'Kung Pao Chicken',
    imageUrl: null,
    description: 'Spicy classic with peanuts',
    tags: ['SPICY'],
    ingredients: [
      { ingredientId: 'i_chicken', ingredientName: 'Chicken Thigh', quantity: '400', unit: 'g' },
      { ingredientId: 'i_peanut', ingredientName: 'Peanut', quantity: '50', unit: 'g' },
    ],
  },
  {
    id: 'r_06',
    name: 'Spinach with Garlic',
    imageUrl: null,
    description: 'Simple greens',
    tags: ['MILD', 'QUICK'],
    ingredients: [
      { ingredientId: 'i_spinach', ingredientName: 'Spinach', quantity: '200', unit: 'g' },
    ],
  },
]

/** RecommendationCandidate (contract 01 §2.6). matchScore is a NUMBER, 2dp. */
export const candidates = [
  {
    recipeId: 'r_01',
    name: 'Tomato Egg Stir-fry',
    imageUrl: null,
    matchScore: 82.5,
    reasons: ['Uses 2 expiring ingredients', 'Liked by family'],
    usableIngredients: [
      { ingredientId: 'i_tomato', ingredientName: 'Tomato', coveredQuantity: '2', unit: 'pc' },
      { ingredientId: 'i_egg', ingredientName: 'Egg', coveredQuantity: '2', unit: 'pc' },
    ],
    missingIngredients: [
      { ingredientId: 'i_egg', ingredientName: 'Egg', missingQuantity: '1', unit: 'pc' },
    ],
    memoryHints: [
      { memberId: 'u_03', rating: 'OKAY', reason: 'PORTION', at: isoOffset(-216) },
    ],
  },
  {
    recipeId: 'r_03',
    name: 'Chicken Rice Bowl',
    imageUrl: null,
    matchScore: 74.0,
    reasons: ['Matches family taste', 'Uses pantry staples'],
    usableIngredients: [
      { ingredientId: 'i_rice', ingredientName: 'Rice', coveredQuantity: '300', unit: 'g' },
      { ingredientId: 'i_soy', ingredientName: 'Soy Sauce', coveredQuantity: '30', unit: 'ml' },
    ],
    missingIngredients: [
      { ingredientId: 'i_chicken', ingredientName: 'Chicken Thigh', missingQuantity: '400', unit: 'g' },
    ],
    memoryHints: [
      { memberId: 'u_02', rating: 'NEVER', reason: 'TIRED_OF_IT', at: isoOffset(-72) },
    ],
  },
  {
    recipeId: 'r_02',
    name: 'Garlic Broccoli',
    imageUrl: null,
    matchScore: 61.25,
    reasons: ['Quick to cook'],
    usableIngredients: [],
    missingIngredients: [
      { ingredientId: 'i_broccoli', ingredientName: 'Broccoli', missingQuantity: '300', unit: 'g' },
    ],
    memoryHints: [],
  },
]

/** MenuCycle (contract 01 §2.7). `serverTime` is mandatory for the countdown. */
export const cycle = {
  id: 'c_09',
  status: 'VOTING',
  targetDate: dateOnly(1),
  mealType: 'DINNER',
  memberIds: ['u_01', 'u_02', 'u_03'],
  deadline: isoOffset(4),
  serverTime: isoOffset(0),
  candidates,
}

/** GET /api/decisions/{id}/progress (contract 02 §E). */
export const progress = {
  memberCount: 3,
  participantCount: 2,
  votedMembers: ['u_01', 'u_02'],
  notVoted: ['u_03'],
  deadline: isoOffset(4),
  serverTime: isoOffset(0),
  myVotes: [
    { recipeId: 'r_01', choice: 'WANT' },
    { recipeId: 'r_03', choice: 'OKAY' },
    { recipeId: 'r_02', choice: 'NO', vetoType: 'SOFT', reason: 'TIRED_OF_IT' },
  ],
}

/**
 * VoteResult (contract 01 §2.8, v1.1).
 * r_05 is EXCLUDED_HARD purely because u_02 is allergic to peanut — nobody cast
 * a HARD veto. `avgScore: 0` is present, not null/omitted.
 */
export const results = {
  decisionId: 'c_09',
  settled: false,
  participantCount: 2,
  requiredParticipants: 2,
  quorumMet: true,
  items: [
    {
      recipeId: 'r_01',
      avgScore: 1.5,
      consensus: 'HIGH_CONSENSUS',
      votes: [
        { memberId: 'u_01', choice: 'WANT' },
        { memberId: 'u_02', choice: 'OKAY' },
      ],
    },
    {
      recipeId: 'r_03',
      avgScore: 0.5,
      consensus: 'DISPUTED',
      votes: [
        { memberId: 'u_01', choice: 'OKAY' },
        { memberId: 'u_02', choice: 'NO', vetoType: 'SOFT', reason: 'TIRED_OF_IT' },
      ],
    },
    {
      recipeId: 'r_02',
      avgScore: -1,
      consensus: 'NOT_RECOMMENDED',
      votes: [{ memberId: 'u_01', choice: 'NO', vetoType: 'SOFT' }],
    },
    {
      recipeId: 'r_05',
      avgScore: 0,
      consensus: 'EXCLUDED_HARD',
      excludedBy: ['u_02'],
      excludeReason: 'Allergy: Peanut',
    },
  ],
}

/** Menu (contract 02 §F, GET /api/menus/current). */
export const currentMenu = {
  id: 'mn_01',
  date: dateOnly(1),
  mealType: 'DINNER',
  meals: [
    {
      id: 'm_01',
      recipeId: 'r_01',
      recipeName: 'Tomato Egg Stir-fry',
      status: 'PENDING',
      expectedDiners: 3,
      assigneeId: null,
    },
    {
      id: 'm_02',
      recipeId: 'r_03',
      recipeName: 'Chicken Rice Bowl',
      status: 'PENDING',
      expectedDiners: 3,
      assigneeId: null,
    },
  ],
  requiredIngredients: [
    { ingredientId: 'i_egg', quantity: '3', unit: 'pc' },
    { ingredientId: 'i_tomato', quantity: '2', unit: 'pc' },
    { ingredientId: 'i_chicken', quantity: '400', unit: 'g' },
    { ingredientId: 'i_rice', quantity: '300', unit: 'g' },
    { ingredientId: 'i_soy', quantity: '30', unit: 'ml' },
  ],
}

/**
 * ShoppingItems (contract 01 §2.9 / 04 §10, v1.1).
 * Notice i_chicken appears TWICE — once per dimension — each with its own unit
 * and `unitNeedsConfirm: true`. The client must render two rows and must never
 * merge them.
 */
export const shoppingItems = [
  {
    id: 'si_01',
    ingredientId: 'i_egg',
    ingredientName: 'Egg',
    category: 'OTHER',
    requiredQuantity: '3',
    allocatedQuantity: '3',
    purchaseQuantity: '0',
    unit: 'pc',
    unitNeedsConfirm: false,
    state: 'PENDING',
    allocations: [{ batchId: 'b_01', quantity: '3', expiryDate: dateOnly(3) }],
  },
  {
    id: 'si_02',
    ingredientId: 'i_tomato',
    ingredientName: 'Tomato',
    category: 'VEGETABLE',
    requiredQuantity: '2',
    allocatedQuantity: '2',
    purchaseQuantity: '0',
    unit: 'pc',
    unitNeedsConfirm: false,
    state: 'PENDING',
    allocations: [{ batchId: 'b_02', quantity: '2', expiryDate: dateOnly(2) }],
  },
  {
    id: 'si_03',
    ingredientId: 'i_chicken',
    ingredientName: 'Chicken Thigh',
    category: 'MEAT',
    requiredQuantity: '400',
    allocatedQuantity: '0',
    purchaseQuantity: '400',
    unit: 'g',
    unitNeedsConfirm: true,
    state: 'PENDING',
    allocations: [],
  },
  {
    id: 'si_04',
    ingredientId: 'i_chicken',
    ingredientName: 'Chicken Thigh',
    category: 'MEAT',
    requiredQuantity: '2',
    allocatedQuantity: '0',
    purchaseQuantity: '2',
    unit: 'pc',
    unitNeedsConfirm: true,
    state: 'PENDING',
    allocations: [],
  },
  {
    id: 'si_05',
    ingredientId: 'i_rice',
    ingredientName: 'Rice',
    category: 'STAPLE',
    requiredQuantity: '300',
    allocatedQuantity: '300',
    purchaseQuantity: '0',
    unit: 'g',
    unitNeedsConfirm: false,
    state: 'PURCHASED',
    allocations: [{ batchId: 'b_04', quantity: '300', expiryDate: dateOnly(120) }],
  },
  {
    id: 'si_06',
    ingredientId: 'i_soy',
    ingredientName: 'Soy Sauce',
    category: 'CONDIMENT',
    requiredQuantity: '30',
    allocatedQuantity: '30',
    purchaseQuantity: '0',
    unit: 'ml',
    unitNeedsConfirm: false,
    state: 'CANCELLED',
    allocations: [{ batchId: 'b_05', quantity: '30', expiryDate: dateOnly(90) }],
  },
]

export const shoppingList = {
  id: 'sl_01',
  items: shoppingItems,
  groupedByCategory: {
    OTHER: [shoppingItems[0]],
    VEGETABLE: [shoppingItems[1]],
    MEAT: [shoppingItems[2], shoppingItems[3]],
    STAPLE: [shoppingItems[4]],
    CONDIMENT: [shoppingItems[5]],
  },
}

/** GET /api/home/dashboard (contract 02 §B). */
export const dashboard = {
  currentMenu: {
    menuId: 'mn_01',
    date: dateOnly(1),
    mealType: 'DINNER',
    recipes: [
      { recipeId: 'r_01', name: 'Tomato Egg Stir-fry' },
      { recipeId: 'r_03', name: 'Chicken Rice Bowl' },
    ],
  },
  expiringIngredients: expiring.nearExpiry.map((b) => ({
    batchId: b.id,
    ingredientName: b.ingredientName,
    quantity: b.quantity,
    unit: b.unit,
    expiryDate: b.expiryDate,
    remainingDays: b.remainingDays,
    storageStatus: b.storageStatus,
  })),
  todo: { pendingVotes: 1, pendingPurchases: 2, pendingFeedbacks: 1 },
  pendingVote: { decisionId: 'c_09', deadline: isoOffset(4), voted: false },
}

/**
 * GET /api/feedback/member/{memberId} (contract 02 §G, v1.11.0).
 * `feedbackId` is mandatory (v1.2 G1) — it is what makes PUT/DELETE reachable.
 * `mealId`, `note` and `updatedAt` are part of the unified feedback shape.
 */
export const myFeedback = [
  {
    feedbackId: 'fb_01',
    mealId: 'm_01',
    recipeId: 'r_01',
    recipeName: 'Tomato Egg Stir-fry',
    rating: 'LOVE',
    reason: null,
    note: 'Loved the lemon and basil.',
    at: isoOffset(-216),
    updatedAt: isoOffset(-216),
  },
  {
    feedbackId: 'fb_02',
    mealId: 'm_02',
    recipeId: 'r_03',
    recipeName: 'Chicken Rice Bowl',
    rating: 'NEVER',
    reason: 'TIRED_OF_IT',
    note: 'Had it too often.',
    at: isoOffset(-72),
    updatedAt: isoOffset(-72),
  },
]

/**
 * GET /api/feedback/family/preferences (contract 02 §G, v1.11.0 G-i).
 * `takingABreak[].until` is a server date-only field — the client renders it
 * verbatim and never computes a 14-day window (iron rule 4).
 */
export const familyPreferences = {
  commonLikes: [
    { recipeId: 'r_01', loveCount: 2 },
    { recipeId: 'r_06', loveCount: 1 },
  ],
  disputed: [{ recipeId: 'r_03', detail: '1 LOVE vs 1 NEVER' }],
  takingABreak: [
    {
      recipeId: 'r_05',
      recipeName: 'Kung Pao Chicken',
      memberId: 'u_02',
      memberName: 'Mia',
      reason: 'TIRED_OF_IT',
      until: dateOnly(14),
    },
  ],
}

/** GET /api/feedback/hints/{recipeId} */
export const feedbackHints = {
  hints: [
    {
      memberId: 'u_02',
      memberName: 'Mia',
      rating: 'NEVER',
      reason: 'TIRED_OF_IT',
      note: 'Had it too often.',
      at: isoOffset(-72),
    },
  ],
}

/**
 * GET /api/stats/* — contract 02 §H (v1.12.0, H01-H03).
 *
 * All `rate` fields are server-owned JSON numbers in 0-1 rounded to 2 decimals;
 * the fixtures below are self-consistent (rate = consumed / total, 2dp) so a
 * mock session and a live session have the same shape and semantics.
 * `periodDays` is the statistics window, not the near-expiry threshold.
 */
export const stats = {
  ingredientUtilization: {
    periodDays: 30,
    totalExpiringBatches: 8,
    consumedExpiringBatches: 6,
    utilizationRate: 0.75,
    byCategory: [
      { category: 'VEGETABLE', total: 5, consumed: 4, rate: 0.8 },
      { category: 'MEAT', total: 3, consumed: 2, rate: 0.67 },
    ],
  },
  recipePreference: {
    topLoved: [
      { recipeId: 'r_01', name: 'Tomato Egg Stir-fry', loveCount: 5 },
      { recipeId: 'r_03', name: 'Chicken Rice Bowl', loveCount: 4 },
      { recipeId: 'r_06', name: 'Spinach with Garlic', loveCount: 3 },
      { recipeId: 'r_02', name: 'Garlic Broccoli', loveCount: 2 },
    ],
    disputed: [
      { recipeId: 'r_05', name: 'Kung Pao Chicken', loveCount: 2, neverCount: 1 },
      { recipeId: 'r_04', name: 'Coriander Egg Drop Soup', loveCount: 1, neverCount: 3 },
    ],
  },
  decisionCompletion: {
    totalCycles: 8,
    confirmedCycles: 6,
    restartedCycles: 2,
    averageParticipationRate: 0.83,
    highConsensusRate: 0.71,
  },
}

/**
 * The `periodDays` control (7/30/90) is a query parameter. The backend returns a
 * different window for each value, so the mock must too — otherwise the view
 * would always display "Last 30 days" no matter what the user selects. Each
 * variant keeps the contract shape and self-consistent counts/rates (2dp).
 */
const STATS_BY_PERIOD = {
  7: {
    periodDays: 7,
    totalExpiringBatches: 5,
    consumedExpiringBatches: 4,
    utilizationRate: 0.8,
    byCategory: [
      { category: 'VEGETABLE', total: 3, consumed: 3, rate: 1 },
      { category: 'DAIRY', total: 1, consumed: 1, rate: 1 },
      { category: 'MEAT', total: 1, consumed: 0, rate: 0 },
    ],
  },
  90: {
    periodDays: 90,
    totalExpiringBatches: 20,
    consumedExpiringBatches: 15,
    utilizationRate: 0.75,
    byCategory: [
      { category: 'VEGETABLE', total: 10, consumed: 8, rate: 0.8 },
      { category: 'DAIRY', total: 6, consumed: 5, rate: 0.83 },
      { category: 'MEAT', total: 4, consumed: 2, rate: 0.5 },
    ],
  },
}

/** @param {number|string} [periodDays] */
export function statsForPeriod(periodDays) {
  const days = Number(periodDays)
  const variant = STATS_BY_PERIOD[days]
  return {
    ...stats,
    ingredientUtilization: variant || stats.ingredientUtilization,
  }
}

export const health = { status: 'ok', time: isoOffset(0) }
export const version = { dataVersion: 7 }

/** Mutable copy of batches so mock writes are visible within a session. */
export const state = {
  batches: batches.map((b) => ({ ...b })),
  recipes: recipes.map((r) => ({ ...r })),
  candidates: candidates.map((c) => ({ ...c })),
  cycle: { ...cycle },
  results,
  currentMenu,
  shoppingItems: shoppingItems.map((i) => ({ ...i })),
  preferences: { ...preferences },
  memberPreferences: { ...memberPreferences },
  myFeedback: myFeedback.map((f) => ({ ...f })),
  users,
  family,
  members,
}

export { dateOnly, isoOffset }
