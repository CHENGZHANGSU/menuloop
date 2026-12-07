## Project Title

MenuLoop

## One-line Summary

Turns pantry stock and family tastes into a weekly menu, settled by vote.

## Project Description

### Background

A family of three to six people, one kitchen, seven dinners a week. The hard part
is not cooking — it is **deciding**. Someone has to remember what is already in the
fridge, who refuses which ingredient, what was cooked too recently to repeat — and
then get everyone to actually accept the answer. MenuLoop turns that daily
negotiation into a structured flow: inventory → recommendation → consensus vote →
menu → shopping list.

### Features

- **Pantry inventory** — batches with quantity, unit, storage location and expiry;
  first-expired-first-out deduction, so nothing silently rots.
- **Dish library** — dishes you actually cooked, plus online recipe search
  (TheMealDB) that degrades silently when offline.
- **Recommendation engine** — scores candidate dishes against current stock, taste
  memory, recent repeats and hard dietary vetoes (allergies).
- **Consensus voting** — a time-boxed ballot settles disagreement; an allergy veto
  overrides the majority. Post-meal ratings harden into durable taste memory.
- **Weekly menu** — a 7 × 3 grid (breakfast / lunch / dinner) with open ballots
  surfaced inline.
- **Shopping list** — aggregates demand across the confirmed menu, nets off
  existing stock, one row per ingredient.
- **Household statistics** — ingredient utilisation, preference insights, waste
  indicators.

### Real User

Busy households and families (3–6 members) who cook at home and waste time and
food on the daily "what do we eat?" argument. The demo household (`DEMO01`) is
seeded with three members, real batch stock, meal history and taste memories so
the whole loop can be experienced in minutes.
- My family set-up dishes for dinner: https://github.com/CHENGZHANGSU/menuloop/tree/main/docs/real_user

### Used AI-Model

AI in MenuLoop is **opt-in and non-blocking by design**. The core decision logic —
recommendation scoring, FIFO stock allocation and consensus settlement — runs on
deterministic, fully testable server-side algorithms rather than an LLM, so every
outcome is explainable to a family member ("this was skipped because you vetoed
it twice") and covered by 296 automated tests.

An AI layer is reserved behind the `AI_ENABLED` master switch (off by default):
the `/api/ai/taste-summary` endpoint currently produces a rule-based taste summary
from real feedback data (`source: RULES`), and every AI-dependent endpoint defines
a graceful degradation path (HTTP 42201) so AI never sits on a critical path.

### Tech Stack

- **Backend:** Java 17, Spring Boot 3.3.5, Spring Data JPA, JWT auth,
  PostgreSQL (Neon). 72 REST endpoints, 18 tables, 296 backend tests passing.
- **Frontend:** Vue 3, Vite, Vue Router, Pinia; hand-written CSS with design
  tokens (no component library). 17 pages, responsive with a mobile bottom-nav.
- **Deployment:** single-JAR architecture — the Vue SPA is built into the Spring
  Boot JAR; one container on Railway, health-checked at `/api/health`.

### How Judge Can Test

1. Open the deployed app: **https://menuloop-production.up.railway.app/**
2. Log in with the demo account:
   - `demo@menuloop.app` / `Demo1234` (ADMIN) — or `mia@menuloop.app` / `Demo1234` (MEMBER, "Mia")
3. Suggested 3-minute path:
   - **Home** → dashboard with pending votes.
   - **Fridge** → see pantry batches and expiry countdown.
   - **This week** → 7 × 3 menu grid; pick a day and **Plan a meal** to walk the
     recommendation flow.
   - **Vote** on an open ballot as two different demo members (two browser tabs)
     and watch the consensus settle.
   - Confirm the menu → **Shopping** list is generated net of stock.
   - Rate a finished meal under **Feedback** → taste memory updates.
4. Source code and full docs: **https://github.com/CHENGZHANGSU/menuloop** 

### Submission Link

- **Deployed app:** https://menuloop-production.up.railway.app/
- **GitHub repository:** https://github.com/CHENGZHANGSU/menuloop
- **Real User Proof:** https://github.com/CHENGZHANGSU/menuloop/tree/main/docs/real_user
- **Demo video:** {{VIDEO_URL}}
