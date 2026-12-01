/**
 * Enum values, transcribed verbatim from `contracts/01-领域模型与枚举.md`.
 *
 * Iron rule 1: the frontend must never invent its own string literal for one of
 * these. Import from here instead of typing 'ADMIN' inline, so a contract change
 * is a one-line diff instead of a grep across 13 views.
 *
 * These are frozen objects used as constant bags (not TS enums — this project is
 * plain JS, see the note at the bottom of this file).
 */

/** 1.1 Role */
export const Role = Object.freeze({
  ADMIN: 'ADMIN',
  MEMBER: 'MEMBER',
})

/** 1.2 MealType */
export const MealType = Object.freeze({
  BREAKFAST: 'BREAKFAST',
  LUNCH: 'LUNCH',
  DINNER: 'DINNER',
})

/** 1.3 IngredientCategory */
export const IngredientCategory = Object.freeze({
  VEGETABLE: 'VEGETABLE',
  MEAT: 'MEAT',
  SEAFOOD: 'SEAFOOD',
  STAPLE: 'STAPLE',
  FRUIT: 'FRUIT',
  CONDIMENT: 'CONDIMENT',
  DAIRY: 'DAIRY',
  OTHER: 'OTHER',
})

/** 1.4 StorageStatus — computed server-side, read-only on the client. */
export const StorageStatus = Object.freeze({
  NORMAL: 'NORMAL',
  NEAR_EXPIRY: 'NEAR_EXPIRY',
  EXPIRED: 'EXPIRED',
})

/** 1.5 BatchState */
export const BatchState = Object.freeze({
  ACTIVE: 'ACTIVE',
  CONSUMED: 'CONSUMED',
  DISCARDED: 'DISCARDED',
})

/** 1.6 BatchSource */
export const BatchSource = Object.freeze({
  MANUAL: 'MANUAL',
  PURCHASE: 'PURCHASE',
})

/** 1.7 CycleStatus (state machine) */
export const CycleStatus = Object.freeze({
  DRAFT: 'DRAFT',
  VOTING: 'VOTING',
  SETTLED: 'SETTLED',
  CONFIRMED: 'CONFIRMED',
  RESTARTED: 'RESTARTED',
})

/** 1.8 VoteChoice. Scores live on the server (iron rule 4) — do not add them here. */
export const VoteChoice = Object.freeze({
  WANT: 'WANT',
  OKAY: 'OKAY',
  NO: 'NO',
})

/** 1.9 VetoType */
export const VetoType = Object.freeze({
  NONE: 'NONE',
  HARD: 'HARD',
  SOFT: 'SOFT',
})

/** 1.10 ConsensusLevel — computed server-side. */
export const ConsensusLevel = Object.freeze({
  HIGH_CONSENSUS: 'HIGH_CONSENSUS',
  DISPUTED: 'DISPUTED',
  NOT_RECOMMENDED: 'NOT_RECOMMENDED',
  EXCLUDED_HARD: 'EXCLUDED_HARD',
})

/** 1.11 PurchaseState */
export const PurchaseState = Object.freeze({
  PENDING: 'PENDING',
  PURCHASED: 'PURCHASED',
  CANCELLED: 'CANCELLED',
})

/** 1.12 MealStatus */
export const MealStatus = Object.freeze({
  PENDING: 'PENDING',
  COMPLETED: 'COMPLETED',
  CANCELLED: 'CANCELLED',
})

/** 1.13 Rating */
export const Rating = Object.freeze({
  LOVE: 'LOVE',
  OKAY: 'OKAY',
  NEVER: 'NEVER',
})

/** 1.14 FeedbackReason */
export const FeedbackReason = Object.freeze({
  TOO_SPICY: 'TOO_SPICY',
  TOO_SALTY: 'TOO_SALTY',
  TIRED_OF_IT: 'TIRED_OF_IT',
  HARD_TO_COOK: 'HARD_TO_COOK',
  PORTION: 'PORTION',
  OTHER: 'OTHER',
})

/** 1.15 MemoryType */
export const MemoryType = Object.freeze({
  TEMPORARY_DISLIKE: 'TEMPORARY_DISLIKE',
  LONG_TERM_DISLIKE: 'LONG_TERM_DISLIKE',
  PERMANENT_RESTRICTION: 'PERMANENT_RESTRICTION',
})

/** 1.16 StorageLocation */
export const StorageLocation = Object.freeze({
  FRIDGE: 'FRIDGE',
  FREEZER: 'FREEZER',
  ROOM_TEMP: 'ROOM_TEMP',
})

/**
 * 1.17 Scene — added in contract v1.1.
 * Unknown values are downgraded to NORMAL by the server (no 400), so sending a
 * stale value is safe; still, the UI should only ever offer these four.
 */
export const Scene = Object.freeze({
  NORMAL: 'NORMAL',
  CLEARANCE: 'CLEARANCE',
  QUICK: 'QUICK',
  GATHERING: 'GATHERING',
})

/** Unit whitelist — contract 03 "校验规则". Not an enum in 01, but equally fixed. */
export const Units = Object.freeze(['g', 'kg', 'ml', 'L', 'pc', 'pack', 'bunch', 'tbsp', 'tsp'])

/**
 * Unit dimensions — contract 03 "单位换算白名单".
 * Only same-dimension conversion is legal; conversion itself happens on the
 * SERVER (04 §10). This map exists solely so the UI can label/group rows, never
 * to convert quantities locally.
 */
export const UnitDimension = Object.freeze({
  g: 'MASS',
  kg: 'MASS',
  ml: 'VOLUME',
  L: 'VOLUME',
  pc: 'COUNT',
  pack: 'COUNT',
  bunch: 'COUNT',
  tbsp: 'COUNT',
  tsp: 'COUNT',
})

/** Ordered arrays, for rendering selects/filters without re-deriving order. */
export const RoleList = Object.values(Role)
export const MealTypeList = Object.values(MealType)
export const IngredientCategoryList = Object.values(IngredientCategory)
export const StorageStatusList = Object.values(StorageStatus)
export const CycleStatusList = Object.values(CycleStatus)
export const VoteChoiceList = Object.values(VoteChoice)
export const ConsensusLevelList = Object.values(ConsensusLevel)
export const PurchaseStateList = Object.values(PurchaseState)
export const MealStatusList = Object.values(MealStatus)
export const RatingList = Object.values(Rating)
export const FeedbackReasonList = Object.values(FeedbackReason)
export const StorageLocationList = Object.values(StorageLocation)
export const SceneList = Object.values(Scene)

/**
 * Terminal cycle states — no further transition is possible (01 §3).
 * Used by the router/store to decide whether an active decision exists.
 */
export const TERMINAL_CYCLE_STATUSES = Object.freeze([CycleStatus.CONFIRMED, CycleStatus.RESTARTED])

/** Non-terminal cycle states — at most one may exist per family (01 §3). */
export const ACTIVE_CYCLE_STATUSES = Object.freeze([
  CycleStatus.DRAFT,
  CycleStatus.VOTING,
  CycleStatus.SETTLED,
])

/**
 * NOTE ON FILE EXTENSION
 * This project ships plain JavaScript (package.json has no typescript or
 * tsconfig; adding .ts would break `npm run build` without new devDependencies).
 * `contracts/05` writes `en.ts` / `http.ts` as shorthand — the paths here are
 * the .js equivalents. Everything is JSDoc-typed so editors still autocomplete.
 */
