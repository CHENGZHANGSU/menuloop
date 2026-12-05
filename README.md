# MenuLoop

**Household meal decision system** — Spring Boot 3.3.5 (Java 17) + Vue 3.
For [ILMUcode: Jom Bina Hackathon](https://hackathon.ilmu.ai/competitions/2) (YTL AI Labs).

> 中文版：[README.zh-CN.md](README.zh-CN.md)

MenuLoop answers one question a household asks every day: *what are we eating this week, and does everyone agree?*
It turns a pantry inventory, a dish library, and each member's tastes into a weekly menu — then settles
disagreement by structured vote instead of argument.

---

## Table of contents

1. [What this project is](#1-what-this-project-is)
2. [Repository structure](#2-repository-structure)
3. [File and directory reference](#3-file-and-directory-reference)
4. [Variables, codes and units](#4-variables-codes-and-units)
5. [Code and software: running it](#5-code-and-software-running-it)
6. [Access information](#6-access-information)
7. [Testing and what the numbers mean](#7-testing-and-what-the-numbers-mean)
8. [Conventions and where to read next](#8-conventions-and-where-to-read-next)

---

## 1. What this project is

### The problem

A family of three to six people, one kitchen, seven dinners a week. The hard part is not cooking —
it is **deciding**. Someone has to remember what is already in the fridge, who refuses which ingredient,
what was cooked too recently to repeat, and then get everyone to accept the answer.

### What the software does

| Capability | What it means in practice |
| --- | --- |
| **Pantry inventory** | Track batches with quantity, unit, storage location and expiry. First-expired-first-out deduction, so nothing silently rots. |
| **Dish library** | Dishes actually cooked before, plus an optional online recipe search (TheMealDB) that degrades silently when offline. |
| **Recommendation** | Scores candidate dishes against stock on hand, taste memory, recent repeats and hard dietary vetoes. |
| **Consensus voting** | When the household disagrees, a time-boxed ballot settles it; a safety veto (allergy) overrides the majority. |
| **Weekly menu** | A 7 × 3 grid (breakfast / lunch / dinner) with paging, per-slot menus, and open ballots surfaced inline. |
| **Shopping list** | Aggregates demand across the confirmed menu, nets off existing stock, one row per ingredient. |
| **Taste memory** | Post-meal ratings become durable preferences; repeated "never again" hardens into an avoid. |
| **Household statistics** | Ingredient utilisation, preference insights, waste indicators. |

### Design boundaries (deliberate, not missing features)

- **Single household per user.** `familyId` comes only from the session token, never from a request body.
- **No real-time collaboration.** Polling and explicit refresh; no WebSocket layer.
- **AI is opt-in and non-blocking.** `AI_ENABLED=false` by default. When an AI call is unavailable the
  endpoint returns `42201` and the UI degrades — AI never sits on a critical path.
- **All business computation is server-side.** The client renders; it does not compute scores, allocations
  or consensus outcomes.

### Scale, as built

| Metric | Count |
| --- | --- |
| REST endpoints | 72 |
| Database tables | 18 |
| Backend source | 147 files, ~14.8k lines (main) + 28 files, ~7.9k lines (test) |
| Frontend source | 59 files, ~25.0k lines |
| Routes (pages) | 17 |
| Contract documents | 16 |

---

## 2. Repository structure

```
menuloop/
├── backend/                  Spring Boot application (Java 17, Maven)
│   ├── src/main/java/com/menuloop/
│   │   ├── auth/ family/ user/      account, household, membership
│   │   ├── inventory/               pantry stock, batches, expiry
│   │   ├── recipe/ recommend/       dish library, scoring engine
│   │   ├── decision/ vote/          ballots, quorum, settlement
│   │   ├── execution/ shopping/     menu confirmation, meal log, shopping
│   │   ├── feedback/ taste/         ratings, derived preferences
│   │   ├── stats/                   household analytics
│   │   ├── home/                    dashboard aggregation
│   │   ├── common/ security/ config/  shared: errors, JWT, CORS, JSON
│   │   ├── domain/                  JPA entities and enums
│   │   ├── dto/                     request and response records
│   │   └── repository/              Spring Data interfaces
│   ├── src/main/resources/application.yml     (profiles: default / neondb / prod)
│   └── src/test/java/                         28 test classes, 293 cases
├── frontend/                 Vue 3 SPA (Vite)
│   ├── src/views/            17 screen-level components
│   ├── src/components/       AppShell (layout), AppNavItem, AppIcon
│   ├── src/api/              one module per backend domain + http client
│   ├── src/stores/           Pinia: auth, family
│   ├── src/i18n/en.js        all user-facing copy (single language pack)
│   ├── src/assets/styles/    tokens.css + per-screen stylesheets
│   └── src/router/index.js   route table + navigation guard
├── hackathon background/     requirement documents and contracts (see below)
│   └── 项目需求/
│       ├── 00-原始需求/       original V5.0 feature table (75 requirements)
│       ├── 01-后端需求-SpringBoot/   per-module backend specs (A–I)
│       ├── 02-前端需求-Vue/   screens, routes, interaction spec
│       ├── 03-业务规则与验收/ business rules, acceptance criteria
│       ├── 04-技术方案/       stack, architecture, data model, API design
│       ├── contracts/       01–15, the binding interface contracts
│       └── 交接记录.md       module-by-module delivery log
├── .prototype/               149-screen HTML prototype (reference only, not built)
├── README.md                 this file (English)
└── README.zh-CN.md           Chinese version
```

---

## 3. File and directory reference

### 3.1 Backend — where a behaviour lives

| Path | Responsibility | Notes |
| --- | --- | --- |
| `common/ErrorCode.java` | All 38 error codes with numeric ranges | 400xx params, 401xx auth, 403xx permission, 404xx missing, 409xx conflict, 422xx unprocessable, 429xx rate limit |
| `common/ApiResponse.java` | Envelope `{code, message, data}` | Every endpoint returns this shape, including errors |
| `common/EmailNormalizer.java` | The single definition of "same mailbox" | Case, `+tag`, trailing dot. Used by registration, login, password reset, and both entities |
| `common/ScoreSerializer.java` | Score fields as JSON numbers, quantities as strings | Mixing these up silently breaks client-side sorting |
| `domain/model/` | 18 JPA entities | `ddl-auto: update`; no migration tool |
| `domain/enums/` | 19 enums | Names are contract-frozen |
| `security/` | JWT issue/verify, request filter, `CurrentUserContext` | `familyId` is read from the token only |
| `inventory/ExpiryCalculator.java` | The single expiry comparison | Duplicating this comparison causes silent off-by-one errors |
| `inventory/InventoryService.java` | `replenish()` / `deductFifo()` | The only place stock moves |
| `config/` | CORS, Jackson, OpenAPI-ish wiring | — |

### 3.2 Frontend — where a screen lives

| Path | Screen | Backend domain |
| --- | --- | --- |
| `views/LoginView.vue` | `/login` — sign in, register, forgotten password | auth |
| `views/FamilySetupView.vue` | `/setup` — create or join a household | family |
| `views/HomeView.vue` | `/` — dashboard | home |
| `views/FridgeView.vue` | `/fridge` — pantry inventory | inventory |
| `views/WeekView.vue` | `/menu/recommend` — "This week" 7 × 3 grid, dish library | execution, recipe |
| `views/RecommendView.vue` | `/menu/plan` — recommendation flow D01–D10 | recommend |
| `views/DishLibraryView.vue` | `/menu/library` — cooked dishes + online recipes | recipe |
| `views/VoteView.vue` | `/menu/vote/:decisionId` — ballot | vote |
| `views/ResultView.vue` | `/menu/result/:decisionId` — consensus result | decision |
| `views/MenuDetailView.vue` | `/menu/detail/:menuId` — confirmed menu, cook claim | execution |
| `views/FeedbackView.vue` | `/menu/feedback/:mealId` — post-meal rating | feedback |
| `views/ShoppingView.vue` | `/shopping` — shopping list, purchase intake | shopping |
| `views/FamilyView.vue` | `/family` — household, members, invite code | family |
| `views/TasteMemoryView.vue` | `/family/taste` — taste memory | taste |
| `views/DietaryPreferencesView.vue` | `/family/dietary` — dietary editor | user |
| `views/StatsView.vue` | `/family/stats` — statistics | stats |
| `views/SettingsView.vue` | `/settings` — household name, username, avatar, password | settings |

### 3.3 Documents

| Path | Contents |
| --- | --- |
| `hackathon background/比赛要求.md` | Competition rules, timeline, submission requirements |
| `hackathon background/competition.json` | Raw competition API response (public metadata; signed URLs expired) |
| `hackathon background/terms-conditions.pdf` | Official terms |
| `hackathon background/项目需求/00-原始需求/` | The 75-row feature table this project is measured against |
| `hackathon background/项目需求/contracts/01-15` | **Binding contracts.** Changing an interface means changing these first |
| `hackathon background/项目需求/交接记录.md` | Delivery log: what each module shipped, what was verified, what was rejected |

> The 1.96 MB single-file prototype `前端设计/MenuLoop.html` is **not** committed. Its design
> decisions are transcribed clause by clause into `contracts/12-UI实现规格-原型对齐.md`
> (dimensions, breakpoints, component inventory), so no information is lost. `.prototype/`
> contains the same 149 screens as separate files.

---

## 4. Variables, codes and units

### 4.1 Identifiers

| Identifier | Shape | Example |
| --- | --- | --- |
| User | `u_` + ULID | `u_01M93E0PWSJKG48RKNSJXAHYKD` |
| Family | `f_` + ULID | `f_01M93E0P...` |
| Recipe / Menu / Meal / Batch / Ingredient | prefixed ULID | `i_01J...` |
| Decision vote round | `d_` + ULID | — |

IDs are opaque strings. Clients must not parse or order by them beyond the ULID's natural ordering.

### 4.2 Enumerations

| Enum | Values |
| --- | --- |
| `MealType` | `BREAKFAST`, `LUNCH`, `DINNER` |
| `Role` | `ADMIN`, `MEMBER` |
| `Unit` | `G`, `KG`, `ML`, `L`, `PC`, `PACK`, `BUNCH`, `TBSP`, `TSP` — each declares a dimension (mass / volume / count) and a factor to its dimension's base unit |
| `StorageLocation` | `FRIDGE`, `FREEZER`, `ROOM_TEMP` |
| `BatchState` | `ACTIVE`, `CONSUMED`, `DISCARDED` |
| `CycleStatus` | `DRAFT`, `VOTING`, `SETTLED`, `CONFIRMED`, `RESTARTED` |
| `VoteChoice` | `WANT` (2), `OKAY` (1), `NO` (-1) — the weights the consensus sum uses |
| `VetoType` | `NONE`, `HARD`, `SOFT` |
| `ConsensusLevel` | `HIGH_CONSENSUS`, `DISPUTED`, `NOT_RECOMMENDED`, `EXCLUDED_HARD` |
| `Rating` | `LOVE`, `OKAY`, `NEVER` |
| `MemoryType` | `TEMPORARY_DISLIKE`, `LONG_TERM_DISLIKE`, `PERMANENT_RESTRICTION` |
| `PurchaseState` | `PENDING`, `PURCHASED`, `CANCELLED` |
| `FeedbackReason` | `TOO_SPICY`, `TOO_SALTY`, `TIRED_OF_IT`, `HARD_TO_COOK`, `PORTION`, `OTHER` |

### 4.3 Numeric conventions

- **Decimal quantities travel as strings.** `"1.5"` not `1.5` — a quantity is exact, and JSON floats
  lose precision. `RecipeView.wire()` enforces this.
- **Scores travel as JSON numbers** with 2 decimal places (`97.50`). `ScoreSerializer` enforces this.
  This asymmetry is intentional: clients sort scores arithmetically, but must never sum quantities
  in floating point.
- **`familyId` is never a request parameter.** It is resolved server-side from the JWT. A client that
  sends one is ignored, not trusted.
- **Timestamps are ISO-8601 with offset** (`2026-12-01T10:00:00+08:00`), never epoch numbers.
- **Invite codes** are 6 uppercase letters (demo household: `DEMO01`).

### 4.4 Error codes (abridged)

| Range | Meaning | Representative |
| --- | --- | --- |
| `400xx` | Invalid parameters | `40001` validation, `40002` credentials missing, `40003` weak password |
| `401xx` | Authentication | `40101` no/invalid token, `40102` wrong credentials |
| `403xx` | Permission | `40301` cross-household access, `40302` admin required |
| `404xx` | Not found | `40402` invalid invite code |
| `409xx` | Conflict | `40903` quorum not reached, `40905` insufficient stock, `40910` already in a household |
| `422xx` | Unprocessable | `42201` AI unavailable (client degrades) |
| `429xx` | Rate limited | verification-code cooldown |

Full table: `contracts/03-错误码与校验契约.md`.

---

## 5. Code and software: running it

### 5.1 Prerequisites

| Requirement | Version / value | Why |
| --- | --- | --- |
| JDK | **17** (Temurin) | Java 21+ fails with `Unsupported class file major version 69` |
| Maven | 3.9+ | Must be on `PATH`, or use the `mvnw` wrapper if your checkout has one; see 5.2 |
| Node.js | 18+ | Frontend build and dev server |
| PostgreSQL | Neon (or compatible) | No local H2 runtime path; H2 is used for tests only |

### 5.2 Maven local repository

If your environment's default `~/.m2/repository/.locks` is writable, plain `mvn` works and you can
skip this section.

If it is **not** writable (common in sandboxes and CI), Maven fails with:

```
IllegalStateException: Could not open file channel for
'NamedLockKey{name='...repository/.locks/artifact~...lock'}' after 5 attempts
```

Fix it by pointing the local repository inside the project. This file is **not** committed — it
contains an absolute path, so create it yourself at the repository root:

```xml
<!-- .m2-settings.xml -->
<settings>
  <localRepository>/absolute/path/to/menuloop/.m2repo</localRepository>
</settings>
```

Then always pass `-s .m2-settings.xml` to every Maven command. `.m2repo/` is gitignored.

IntelliJ does not read the file by default; point it there via
`Settings → Build, Execution, Deployment → Build Tools → Maven → User settings file`.

### 5.3 Build and test

```powershell
# Run from the repository root.
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17"   # path to your JDK 17

# Backend only — the daily command. Does not touch the frontend build.
# Omit "-s .m2-settings.xml" if you did not need the workaround in 5.2.
mvn -s .m2-settings.xml -pl backend test "-Dskip.npm=true" "-Dskip.installnodenpm=true"
```

> **Why the two `-Dskip` flags are mandatory**
> `backend/pom.xml` configures `frontend-maven-plugin`, which by default runs `npm install` +
> `npm run build` during `generate-resources`. In a restricted environment (no write access to the
> npm cache, or no permission to spawn piped subprocesses) this fails with `EPERM` and takes the whole
> build down — **looking exactly like a Java compile error**. The flags make Maven skip the frontend
> step. Quote the flags: unquoted `-Dskip.npm=true` makes Maven report
> `Unknown lifecycle phase ".npm=true"`.

### 5.4 Start the backend

```powershell
$env:DB_PASSWORD = "npg_your_password"   # Neon password

mvn -s .m2-settings.xml -pl backend spring-boot:run "-Dskip.npm=true" "-Dskip.installnodenpm=true"
```

Health check: `http://localhost:8088/api/health`

Without `DB_PASSWORD` startup fails on SCRAM authentication. `DATABASE_URL` and `DB_USER` fall back
to the project's Neon defaults and can be overridden.

### 5.5 Start the frontend

```powershell
# Optional: only needed when the default npm cache directory is not writable.
$env:npm_config_cache = "$(Get-Location)\.npm-cache"
Set-Location frontend
npm install
npm run dev          # http://localhost:5173, /api proxied to :8088
```

### 5.6 Single-JAR packaging

```powershell
# Must be the repository root, not backend/
mvn -s .m2-settings.xml clean package "-DskipTests"
# → backend/target/backend-0.0.1-SNAPSHOT.jar
```

Packaging from inside `backend/` produces a JAR **without the frontend**; opening it gives a
Whitelabel 404.

### 5.7 Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `PORT` | `8088` | Listen port (cloud platforms inject this) |
| `DB_PASSWORD` | *none* | **Required.** Neon password |
| `DATABASE_URL` | Neon pooler URL | JDBC connection string |
| `DB_USER` | `neondb_owner` | Database user |
| `DEMO_SEED` | `true` | Seed the demo household at startup |
| `AI_ENABLED` | `false` | AI capability master switch |
| `MENULOOP_JWT_SECRET` | *empty* | ≥32 bytes. **Empty means a random key per boot — old tokens die on restart** |
| `MAIL_ENABLED` | `false` | Actually send verification-code email |
| `SMTP_HOST` / `SMTP_PORT` | `localhost` / `587` | Gmail: `smtp.gmail.com:587` |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | *empty* | Gmail needs a 16-character app password, spaces removed |
| `SMTP_AUTH` / `SMTP_STARTTLS` / `SMTP_SSL` | `true` / `true` / `false` | Transport security |
| `MAIL_FROM` | *falls back to SMTP_USERNAME* | Sender address |

Profiles: default and `neondb` require `DB_PASSWORD`. `prod`
(`--spring.profiles.active=prod`) has **no defaults** for `DATABASE_URL` / `DB_USER` / `DB_PASSWORD`
and fails fast if any is missing.

---

## 6. Access information

### 6.1 Demo accounts

Seeded automatically when `DEMO_SEED=true`.

| Account | Password | Role | Display name |
| --- | --- | --- | --- |
| `demo` | `Demo1234` | ADMIN | — |
| `demo_member1` | `Demo1234` | MEMBER | Mia |
| `demo_member2` | `Demo1234` | MEMBER | Ken |

Household invite code: **`DEMO01`**

### 6.2 Credentials and what is deliberately excluded from version control

| Item | Where it lives | Tracked? |
| --- | --- | --- |
| Neon database password | `DB_PASSWORD` env var; local copy in `backend/src/main/resources/application-local.yml` | **No** — gitignored |
| JWT signing secret | `MENULOOP_JWT_SECRET` env var | **No** |
| SMTP app password | `SMTP_PASSWORD` env var | **No** |
| Demo passwords (`Demo1234`) | Seeded by `DemoService` | Yes — intentional, public demo data |

`backend/src/main/resources/application.yml` **is** tracked and contains no secrets: every credential
is `${ENV_VAR}` interpolation.

### 6.3 Registration and account rules

- Registration is by **email** (username is derived automatically and is not user-visible).
- Email uniqueness is enforced in two layers: `EmailNormalizer` folds case, `+tag` sub-addresses and
  trailing domain dots; `uk_user_email` is a real database unique constraint.
  `a+tag@x.com`, `a@x.com.` and `A@X.COM` are therefore **one** account, not three.
- Password minimum: 6 characters.
- Password reset: 6-digit email code, one-time use, attempt- and cooldown-limited.
- Passwords are stored as BCrypt digests and never returned by any endpoint.

### 6.4 Data and licensing

- This is a hackathon submission, not a published dataset. If its data is ever deposited
  (e.g. with Dryad), note that Dryad requires **CC0** for all files; this repository's own
  source is not CC0 and would need a separate software archive (GitHub/Zenodo) instead.
- No human-subject data is collected. The `demo*` accounts and their meal history are fabricated
  seed data, not recordings of real people.

---

## 7. Testing and what the numbers mean

| Suite | Current result | What it covers |
| --- | --- | --- |
| Backend `mvn test` | **293 / 293** | Unit + HTTP integration against H2 (PostgreSQL mode) |
| `verify-sfc` | **76 / 76** | Every SFC compiles; global CSS stays scoped; no bare hex; every `var(--x)` exists in tokens |
| `verify-imports` | **59 modules, 239 imports** | Every relative import resolves; every named import exists |
| `verify-render` | **68 / 68** | Real render assertions, not just "it compiled" |

**Why there are separate static verifiers:** `vite build` and `vite dev` fail with `spawn EPERM`
in sandboxed environments that forbid spawning piped subprocesses, so the frontend cannot be
exercised through a bundler there. `.buildcheck/*.mjs` compensates by compiling SFCs with the
project's own `@vue/compiler-sfc` and mounting them. This is a workaround for an environment
restriction, not a preferred architecture.

A passing SFC compile is **not** evidence that a user sees correct copy — that is what
`verify-render` exists for.

---

## 8. Conventions and where to read next

### 8.1 Non-negotiable rules this codebase follows

| Rule | Consequence of breaking it |
| --- | --- |
| `familyId` comes only from the token | Cross-household data leak |
| Business computation on the server | Clients disagree with each other |
| Decimal quantities as strings | Silent precision loss in sums |
| Scores as JSON numbers | Client-side sorting breaks |
| One shared implementation per concern | Off-by-one bugs in expiry, stock, normalisation |
| External messages in English | Contract 05 §9 forbids other languages in components |

### 8.2 Reading order

1. **`contracts/README.md`** — contract index and change log.
2. **`contracts/12-UI实现规格-原型对齐.md`** — the single visual authority. Two breakpoints,
   fixed at 690 px and 375 px; do not change them.
3. **`contracts/02-REST-API契约.md`** — every endpoint's exact shape.
4. **`contracts/03-错误码与校验契约.md`** — error handling.
5. **`contracts/04-业务算法契约.md`** — executable pseudocode for scoring, allocation and consensus.
6. **`交接记录.md`** — what each module shipped and how it was verified.

### 8.3 Changing an interface

Change the contract first, register the change in `contracts/README.md`, then change both sides.
Version rule: new endpoint = MINOR, changed field or semantics = MAJOR.

### 8.4 Responsive behaviour

The layout is **two-state adaptive**, not fluid: at ≥690 px a 205 px sidebar plus a content column
capped at 750 px; below 690 px the same components with a fixed bottom tab bar. A second breakpoint
at 375 px only fine-tunes type and spacing. On a 1440 px display the app appears as a centred,
phone-proportioned column — that is the specified design, not a layout bug.

---

*Backend: Spring Boot 3.3.5, Java 17, Spring Data JPA, JWT, PostgreSQL (Neon).*
*Frontend: Vue 3, Vite, Vue Router, Pinia, hand-written CSS with design tokens — no component library.*
