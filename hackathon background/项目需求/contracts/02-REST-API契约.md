# 02 · REST API 契约

> 请求/响应 JSON 以此为准。枚举取值见 [`01-领域模型与枚举.md`](01-领域模型与枚举.md)。
> 错误码见 [`03-错误码与校验契约.md`](03-错误码与校验契约.md)。

## 0. 通用

- Base：`/api`
- 认证：`Authorization: Bearer <token>`（`/api/auth/register`、`/api/auth/login`、`/api/health` 除外）
- 幂等：写操作可选 `Idempotency-Key: <uuid>`
- 响应信封（**所有接口统一**）：

```json
{ "code": 0, "message": "success", "data": { } }
```

失败：

```json
{ "code": 40302, "message": "Forbidden: admin only", "data": null }
```

- 分页：`?page=1&size=20`，返回 `{ "items": [], "page": 1, "size": 20, "total": 42 }`

---

## A · 认证与家庭

> ### ⚠️ v1.5.0 变更：登录/注册改用 Email
>
> **决策人：用户**（2026-12-03）。原型 `前端设计/MenuLoop.html` 第 1/2 屏的账号字段是
> **Email address**（占位 `you@example.com`），与本文档原写的 `username` 冲突。
> 用户裁定「**按原型用 Email，我来改后端**」。后端已实现，**两种通道并存**：
>
> | 请求体 | 行为 |
> | --- | --- |
> | `{"email":"mia@example.com","password":"..."}` | 按邮箱登录（原型路径） |
> | `{"username":"demo","password":"..."}` | 按用户名登录（**原有行为，保持不变**） |
> | 两者都给 | `email` 优先 |
>
> **为什么保留 `username`**：`verify-login.ps1` 与 `.buildcheck/verify-runtime.mjs`
> 都在用 `{"username":"demo",...}` 断言登录链路。纯增量才不会打断已通过的验证。
>
> **注册**：`email` 必填且唯一（忽略大小写）；`username` 变为**可选**，
> 缺省时由邮箱本地部分自动生成（`User.username` 是 NOT NULL + 唯一约束，
> 前端已不再采集它）；`nickname` 对应原型 Display name。
> `confirmPassword` 是**纯前端**一致性校验，后端不接收也不校验。
>
> **前端注意**：`i18n/en.js` 的 `auth.username`（"Username"）需改为邮箱语义，
> 并新增 `confirmPassword`。`stores/auth.js` 的 `login({username,password})`
> 需扩展为 `{email,password}`（保留 username 入参以兼容测试）。

### POST `/api/auth/register`
```json
// req（v1.5.0 主路径：邮箱注册）
{ "email": "mia@example.com", "password": "********", "nickname": "Mia Park" }
// req（兼容旧路径：用户名注册）
{ "username": "alice", "password": "******", "nickname": "Alice" }
// res.data
{ "token": "eyJ...", "user": { "id": "u_01", "nickname": "Alice", "familyId": null, "role": null } }
```

> 邮箱已存在 → `40001`，message `This email is already registered`。
> 邮箱格式非法 → `40001`，message `Please enter a valid email address`。

### POST `/api/auth/login`
```json
// req（v1.5.0 主路径）
{ "email": "mia@example.com", "password": "********" }
// req（兼容旧路径）
{ "username": "alice", "password": "******" }
→ { "token": "eyJ...", "user": { "id": "u_01", "nickname": "Alice", "familyId": "f_01", "role": "ADMIN" } }
```

> 两种通道失败一律 `40102`，不区分「账号不存在」与「密码错误」（避免枚举）。

### GET `/api/auth/me` → `{ "user": { ... } }`

### POST `/api/auth/logout` → `data: null`

### POST `/api/families`
```json
{ "name": "The Tan Family" }
→ { "family": { "id": "f_01", "name": "...", "inviteCode": "A7K2QX", "isDemo": false } }
```

### POST `/api/families/join`
```json
{ "inviteCode": "A7K2QX" }
→ { "family": { ... }, "user": { "familyId": "f_01", "role": "MEMBER" } }
```
> 已在家庭中 → `40910`；邀请码无效 → `40402`。

### GET `/api/families/current`
**新增 v1.2（2026-12-01）**：前端启动后需要展示家庭名称与邀请码（UI03/UI11），
原契约只有 `/members`，拿不到家庭本身。

```json
{ "family": { "id": "f_01", "name": "The Tan Family", "inviteCode": "A7K2QX",
              "isDemo": false, "currentCycleId": "c_09" } }
```

### GET `/api/families/members`
```json
{ "items": [ { "id": "u_01", "nickname": "Alice", "role": "ADMIN", "joinedAt": "..." } ] }
```

### DELETE `/api/families/members/{userId}` — ADMIN only
**错误码（修订 v1.1）**：
- 非管理员调用 → `40302 Forbidden: admin only`（**不是 40920**）
- 目标用户是家庭唯一管理员 → `40920 Cannot remove the only admin`
- 管理员尝试移除自己 → `40921 Owner cannot remove themselves`
- 目标用户不属于本家庭 → `40301`（不返回 404，避免枚举探测）

### POST `/api/families/invite-code/refresh` — ADMIN only
→ `{ "inviteCode": "NEW123" }`（旧码立即失效）

### GET `/api/users/me/preferences`
### PUT `/api/users/me/preferences`
```json
{ "tasteTags": ["MILD"], "favoriteIngredients": ["i_egg"], "allergies": ["i_peanut"], "longTermAvoids": ["i_coriander"] }
→ { "preferences": { ... } }
```

### POST `/api/demo/reset` → `{ "ok": true }`（重置演示家庭数据）

---

## A-reset · 忘记密码（v1.13.0）

> 三个端点均为**白名单**（未登录可访问）。用户裁定：真发邮件（SMTP）/ 防枚举 / 默认码参数。

### POST `/api/auth/password/send-code`
请求：
```json
{ "email": "you@example.com" }
```
响应：`{ "code": 0, "message": "ok", "data": null }`

- **无论邮箱是否注册都返回 200**（防枚举）；未注册邮箱不发信（后端日志记一条）。
- 60 秒内对**真实发过码的邮箱**重复请求 → `42901 Please wait before requesting another code`。
- 未在白名单邮箱格式（不含 `@`）→ `40001`。

### POST `/api/auth/password/reset`
请求：
```json
{ "email": "you@example.com", "code": "123456", "newPassword": "NewPassw0rd!" }
```
响应：`{ "code": 0, "message": "ok", "data": null }`（成功后前端跳回登录页）

错误码：
- `40001` 缺字段；`40003` 新密码 < 6 字符；
- `40009` 码无效 / 过期（10 分钟）/ 连错 5 次作废 / 已使用；未注册邮箱也归此码（继续防枚举）；
- `40008` 新密码与当前密码相同（用 BCrypt `matches` 校验）。

### 验证码规则（服务端强制）
| 项 | 值 |
| --- | --- |
| 码 | 6 位数字，BCrypt 摘要入库（`password_reset_code.code_hash`），不存明文 |
| 有效期 | 10 分钟 |
| 重发冷却 | 60 秒（`last_sent_at`，仅未消费且在有效期内的码触发） |
| 错误上限 | 连续 5 次作废 |
| 一次性 | 改密成功后 `consumed=true`，同码不可二次使用 |
| 存储 | 每邮箱一行 active 码（新码 upsert 覆盖旧码），Neon 持久库；H2 仅测试 |

### SMTP 配置（环境变量，全部可选；缺一项即降级为日志发码）
| 变量 | 用途 |
| --- | --- |
| `MAIL_ENABLED` | `true` 才真发；默认 `false` |
| `SMTP_HOST` / `SMTP_PORT` | 服务器地址与端口（默认 `localhost:587`） |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | 发件邮箱与授权码 |
| `SMTP_AUTH` / `SMTP_STARTTLS` / `SMTP_SSL` | 认证与加密开关 |

> **安全**：SMTP 授权码与 `DB_PASSWORD`、`MENULOOP_JWT_SECRET` 一样只存在部署平台环境变量，禁止写入被 git 跟踪的文件。验证码等价于一次性凭据，库内只存 BCrypt 摘要。

---

## B · 首页

> ### ⚠️ v1.6.0 变更（2026-12-03，用户裁定三项）
>
> 本模块在实现前审查中发现三处缺陷，逐条裁定如下，**实现直接照此执行**。
>
> | # | 问题 | 裁定 |
> | --- | --- | --- |
> | **B-a** | `currentMenu` 与 §F 的 `/menus/current` `menu` 是**同一个对象**，但字段名与结构不同（`menuId`/`date` vs `id`/`targetDate`，`recipes[].name` vs `meals[].recipeName`） | **统一为 §F 的 `menu` 形状**。首页直接复用 `/menus/current` 的序列化结果，前端只有一套类型，从 UI03 点进 UI08 无需二次转换 |
> | **B-b** | 本接口**没有 `serverTime`**，但 `05 §4` 要求倒计时以服务器时间为准、`12 §7` 明令禁止用本地时钟。首页 "Dinner vote · Closes at 5:30 PM" 无法合规渲染 | **补 `serverTime`**（顶层字段），与 `GET /decisions/{id}/progress` 同口径 |
> | **B-c** | 示例里 `expiringIngredients` 只有 `NEAR_EXPIRY`，但 A07 种子数据故意含 1 个 `EXPIRED` 批次，用来验证「过期不进推荐/抵扣」。按原契约评委在首页**看不到**这批过期菜，会以为种子数据没生效 | **包含 `EXPIRED`，排在最前**（`storageStatus` 降序 → `remainingDays` 升序）。前端据此标红 |

### GET `/api/home/dashboard`

```json
{
  "currentMenu": {
    "id": "mn_01",
    "cycleId": "c_09",
    "targetDate": "2026-12-02",
    "mealType": "DINNER",
    "meals": [
      { "id": "m_01", "recipeId": "r_01", "recipeName": "Tomato Egg Stir-fry",
        "status": "PENDING", "expectedDiners": 3 }
    ],
    "requiredIngredients": [ { "ingredientId": "i_egg", "quantity": "5", "unit": "pc" } ]
  },
  "expiringIngredients": [
    { "batchId": "b_00", "ingredientName": "Baby Spinach", "quantity": "200", "unit": "g",
      "expiryDate": "2026-11-30", "remainingDays": -1, "storageStatus": "EXPIRED" },
    { "batchId": "b_01", "ingredientName": "Egg", "quantity": "6", "unit": "pc",
      "expiryDate": "2026-12-04", "remainingDays": 3, "storageStatus": "NEAR_EXPIRY" }
  ],
  "todo": { "pendingVotes": 1, "pendingPurchases": 3, "pendingFeedbacks": 2 },
  "pendingVote": { "decisionId": "c_09", "deadline": "2026-12-01T21:00:00+08:00", "voted": false },
  "serverTime": "2026-12-01T18:00:00+08:00"
}
```

**字段规则**

| 字段 | 规则 |
| --- | --- |
| `currentMenu` | **与 `GET /api/menus/current` 的 `menu` 同构**，可为 `null`（无已确认菜单） |
| `expiringIngredients` | `storageStatus ∈ {EXPIRED, NEAR_EXPIRY}`。排序：`EXPIRED` 在前，同组内按 `remainingDays` 升序。**上限 5 条**（首页只做引导，完整列表在 `/fridge`） |
| `expiringIngredients[].remainingDays` | 由 `ExpiryCalculator.remainingDays()` 计算，**已过期为负数，不截断到 0** |
| `todo` | 三项均为**服务端计数**，前端只渲染不重算（铁律 4）。模块未上线时降级为 `0` 而非报错（见下）。**三项口径不同，见 §B.1** |
| `pendingVote` | 家庭存在**未截止的 `VOTING` 周期**时为对象，否则 `null`。**与调用者是否已投票无关**（见 §B.2 裁定） |
| `serverTime` | **新增 v1.6.0**。倒计时唯一合法基准（`05 §4`） |

> **降级语义（v1.6.0 明确）**：`todo` 的三项各自独立，任一来源模块（C/E/F/G）尚未实现时，
> 该项返回 `0` 且不阻塞其余字段。原因是本接口是首页首屏，**一个模块缺席不应让整页 500**。
> 但 `expiringIngredients`（模块 C 的 `ExpiryCalculator` 已在 lead 层落地）与
> `currentMenu`（直接查 `Menu` 表）不参与降级，查库失败即真实 500。

### §B.1 `todo` 三项的统计口径（v1.6.0 新定，实现已按此落地）

上一版只写了字段名，没写**按人还是按家庭**、**算不算已截止的周期**。三处歧义都会导致
角标与实际状态不符，现予钉死：

| 字段 | 口径 | 依据 |
| --- | --- | --- |
| `pendingVotes` | 家庭内**状态为 `VOTING` 且 `deadline` 未过**的周期数。**与调用者是否已投票无关** —— 已投票成员仍看到 `1` | 语义是「这个家庭还有没有投票在等我参与」，用 `MenuCycle.isVotingClosed()` 判定，**不由前端比对时间** |
| `pendingPurchases` | `ShoppingItem` 中 `state = PENDING` 的**行数**（一个维度一行，见 `04 §10`） | `F05` 的定义就是「待采购项」 |
| `pendingFeedbacks` | 家庭内 `status = COMPLETED` 的餐食中，**尚无任何成员评价过**的餐食数 | 见下方争议说明 |

> **`pendingFeedbacks` 按家庭级而非成员级的理由**：首页角标的用途是「有没有东西该去评价」。
> 若按「我自己还没评的」计算，3 人家庭的角标会在每人各自未评时虚高 3 倍，
> 且同一份数据对不同成员显示不同数字，用户无法互相沟通「还有 2 个待评」。
> 若将来需要「我的待评」，应**新增字段**（如 `myPendingFeedbacks`），不得改变本字段语义。

### §B.2 `pendingVote` 的可见性（v1.6.0 裁定，修正原自相矛盾）

原契约同一句话里写了两件互斥的事：**「调用者未投票时为对象，否则 `null`」** 与
**「`voted` 是该成员的投票状态」**。若对象只在未投票时出现，则 `voted` 恒为 `false`，
字段失去意义，前端也无法渲染「你已投票，等待其他成员」这一态（原型 36/37 屏有该态）。

**裁定：只要家庭存在未截止的 `VOTING` 周期就输出对象，`voted` 反映调用者真实状态。**

| 调用者状态 | `pendingVote` | `pendingVote.voted` |
| --- | --- | --- |
| 有未截止 VOTING 周期，未投票 | 对象 | `false` |
| 有未截止 VOTING 周期，已投票 | **对象**（不是 null） | `true` |
| 无 VOTING 周期 / 已全部截止 | `null` | — |

> 前端据此决定卡片文案：`voted=false` → "Vote now"；`voted=true` → "Waiting for others"。
> 若按原文字面实现，后者永远不可达。

---

## C · 库存

> **v1.5.0 权限裁定**（backend-C 实现前审查发现，三处文档不一致）：
>
> | 来源 | 原文 |
> | --- | --- |
> | `03-业务规则与验收/核心业务规则.md` §1 家庭权限 | 「管理员负责成员管理、**库存修改**及菜单确认；普通成员参与投票及反馈」 |
> | `01-后端需求-SpringBoot/模块C` C02 | 「库存修改按规则『家庭权限』归管理员（ADMIN）；成员可查看」 |
> | `01-领域模型与枚举.md` §1.1 Role | `ADMIN` = 成员管理、**库存修改**、菜单确认 |
> | 本文件原 §C | **只给 PUT / DELETE 标了 ADMIN，POST 漏标** ← 缺陷 |
> | 原型 `MenuLoop.html` 使用手册 | 「**Mia** 是示例管理员，可以修改库存」「找不到库存编辑 → 点头像切回管理员 **Mia**」 |
>
> **裁定：库存的全部写操作都需要 `ADMIN`，包括 `POST /api/inventory`。**
> `GET` 类（列表、临期、食材主数据）对全体家庭成员开放。
>
> 这与 `05 §8` 的表述也一致：「管理员专属：`/fridge` 增删改」。
> 前端必须对非管理员**隐藏或禁用**新增按钮（后端仍会返回 `40302`）。

### GET `/api/inventory?query=&category=&storageStatus=&page=1&size=20`
```json
{ "items": [ /* Batch */ ], "page": 1, "size": 20, "total": 12 }
```

### POST `/api/inventory`
```json
{ "ingredientName": "Egg", "category": "OTHER", "quantity": "6", "unit": "pc",
  "expiryDate": "2026-12-04", "storageLocation": "FRIDGE" }
→ { "batch": { /* Batch */ } }
```

### PUT `/api/inventory/batch/{batchId}`
```json
{ "quantity": "5", "unit": "pc", "expiryDate": "2026-12-05", "storageLocation": "FRIDGE" }
→ { "batch": { ... } }
```

### DELETE `/api/inventory/batch/{batchId}` → `{ "ok": true }`（软删除 → `DISCARDED`）

### GET `/api/inventory/expiring`
→ `{ "expired": [Batch], "nearExpiry": [Batch] }`（`nearExpiry` 按 `remainingDays` 升序）

### POST `/api/inventory/parse-natural`（P1）
```json
{ "text": "3 eggs expiring next Monday and 2 tomatoes" }
→ { "items": [ { "ingredientName": "Egg", "quantity": "3", "unit": "pc", "expiryDate": "2026-12-07", "confidence": 0.9 } ],
    "requiresConfirmation": true }
```
> 仅解析，不落库。用户确认后再调 `POST /api/inventory`。

### POST `/api/inventory/voice-to-text`（P1，multipart）
→ `{ "text": "three eggs and two tomatoes" }`

> **v1.7.0 裁定 C-a（AI 降级）**：这两个端点是 P1，`menuloop.ai.enabled` 默认 `false`。
> 当 AI 关闭或未配置时，**返回 `42201 AI service unavailable, fallback applied`（HTTP 422）**，
> 不抛 500、不阻塞 P0 主流程。前端收到 42201 后降级为手动录入（见 `05 §5`）。
> 两个端点的请求/响应形状**照上文实现**，只是能力不可用时以 42201 表达。
> 项目当前**不接真实 LLM**，不新增 AI 依赖或 key（保证演示稳定）。

### C06 内部库存能力（v1.7.0 裁定 C-b，非 HTTP 端点）

采购入库（F06）与餐食完成扣减（F08）的 HTTP 端点属 F 模块，但其底层库存变更必须落在
`inventory/**`（`14 §1` 禁止 F 改本包）。因此 C 模块提供以下**公共内部方法**供 F 调用：

| 方法 | 语义 | 不变式 |
| --- | --- | --- |
| `InventoryService.replenish(familyId, ingredientId, quantity, unit, expiryDate, source, idemKey)` | 新建/合并入库批次，`source=PURCHASE` | 幂等（同 key 只入一次）；数量以 `BigDecimal` 传递 |
| `InventoryService.deductFifo(familyId, ingredientId, quantity, unit, idemKey)` | 按 FIFO（最早到期优先）从可用批次扣减 | ①`EXPIRED`/非 ACTIVE 批次永不参与 ②同一批次不重复抵扣 ③库存不足抛 `40905` ④幂等 ⑤全有或全无（先校验后扣减） |

> 两者都必须接入 `IdempotencyService`（策略 A：同 key 返回首次结果），
> 并提供单测覆盖上表五条不变式。F 模块落地时直接注入本服务，**不得自己写扣减/入库逻辑**。

---

## D · 菜品与推荐

### GET `/api/ingredients?query=&page=1&size=50`
**新增 v1.1（2026-12-01）**：食材主数据列表。
`allergies`、`recipe.ingredients`、`substitute` 都引用 `ingredientId`，但原契约没有接口能取到 ID，
前端做「过敏食材多选」「菜品配方编辑」时无数据可用。

```json
{
  "items": [
    { "id": "i_peanut", "name": "Peanut", "category": "OTHER", "defaultUnit": "g" },
    { "id": "i_tomato", "name": "Tomato", "category": "VEGETABLE", "defaultUnit": "pc" }
  ],
  "page": 1, "size": 50, "total": 2
}
```

> 食材主数据是**全局共享**（`familyId` 为空），非家庭私有；用户录入新食材时自动扩充主数据。

### GET `/api/recipes?query=&page=1&size=20` → `{ items: [Recipe], page, size, total }`
### POST `/api/recipes` — ADMIN
```json
{ "name": "Tomato Egg Stir-fry", "description": "...", "tags": ["MILD"],
  "imageUrl": "https://...", "cookingMinutes": 15,
  "ingredients": [ { "ingredientId": "i_tomato", "quantity": "2", "unit": "pc" } ] }
→ { "recipe": { ... } }
```
> **v1.8.0 D-a**：`imageUrl`/`cookingMinutes` 为可选字段。实体已有二者，且 `scene=QUICK`
> 强依赖 `cookingMinutes`；不补则用户无法通过 API 建带烹饪时长的菜。缺省 `cookingMinutes=null`。
> 预置菜（`familyId=null`）属全局共享，**禁止**通过本接口编辑，返回 `40301`。

### PUT `/api/recipes/{recipeId}` — ADMIN → `{ "recipe": {...} }`
请求体同 POST（可部分字段）。预置菜不可编辑 → `40301`；非本家庭菜品 → `40301`（不返回 404，防枚举）。
### GET `/api/recipes/history` → `{ items: [Recipe] }`（历史 Menu→Meal 中出现的菜品，按家庭过滤并去重）

### POST `/api/recommendations/generate`
```json
// req
{ "targetDate": "2026-12-02", "mealType": "DINNER", "memberIds": ["u_01","u_02","u_03"], "scene": "CLEARANCE" }
// res.data
{ "candidates": [ /* RecommendationCandidate */ ], "generatedAt": "...", "usedAi": false }
```
> `scene` 可选值：`NORMAL` / `CLEARANCE`（清仓）/ `QUICK`（快手）/ `GATHERING`。
> **必须返回 3–8 道**；不足 3 道时返回实际数量并附 `shortfall: true`。

### PUT `/api/recommendations/candidates`
```json
{ "recipeIds": ["r_01","r_03","r_05"] }
→ { "candidates": [ ... ], "excluded": [ { "recipeId": "r_02", "reason": "Allergy: peanut" } ] }
```
> **v1.8.0 D-b**：服务端无状态重算（MenuCycle 无候选快照），必须完整重跑 `systemHard`
> 饮食限制 + 食材安全；被剔除的菜品进 `excluded`（不再静默丢弃）。若最终候选为空 → `40904`。
> `excluded` 形状 `{recipeId, reason}` 由本版钉死。

### POST `/api/ai/recipe-generate`（P1）→ `{ "recipe": {...}, "requiresConfirmation": true }`
### POST `/api/ai/substitute`（P1）
```json
{ "ingredientId": "i_broccoli" }
→ { "substitutes": [ { "ingredientId": "i_spinach", "name": "Spinach", "inStock": true } ] }
```

---

## E · 共识决策

### POST `/api/decisions` — ADMIN（创建周期）
```json
{ "recipeIds": ["r_01","r_03","r_05"], "memberIds": ["u_01","u_02","u_03"],
  "targetDate": "2026-12-02", "mealType": "DINNER", "deadline": "2026-12-01T21:00:00+08:00" }
→ { "cycle": { /* MenuCycle, status DRAFT */ } }
```
> **v1.9.0 E-a**：同一家庭已有非终态周期（`DRAFT`/`VOTING`/`SETTLED`）时创建 → `40911`。
> `deadline` 早于服务器当前时间 → `40007`。`memberIds` 必须是本家庭成员，否则 `40301`。
> **创建后候选集不可修改**（要换候选就 `restart`，避免投票中途统计口径漂移）。

### POST `/api/decisions/{id}/publish` — ADMIN
→ `{ "cycle": { ..., "status": "VOTING" } }`

### POST `/api/decisions/{id}/votes`
```json
{ "votes": [ { "recipeId": "r_01", "choice": "WANT" },
             { "recipeId": "r_03", "choice": "NO", "vetoType": "SOFT", "reason": "TIRED_OF_IT" } ] }
→ { "progress": { "participantCount": 2, "memberCount": 3, "voted": true } }
```
> 截止后 → `40902`。重复提交 = 更新（幂等）。
>
> **v1.9.0 E-i**：调用者必须是该周期的 `memberIds` 之一，否则 **`40301`**
> （「不在用餐成员里」与「跨家庭」同码，避免用响应差异枚举家庭结构）。
> `vetoType: "HARD"` 只允许来自**确实设置了过敏/长期忌口**的成员，否则 `40001`
> ——防止任何人用 HARD 票任意否决别人的菜。
> 软否决 `reason` 允许 `TIRED_OF_IT`（吃腻）与 `OTHER`（不喜欢）：
> `FeedbackReason` 枚举没有独立的「不喜欢」，`OTHER` 是钉死的替代值。

### GET `/api/decisions/{id}/progress`
```json
{ "memberCount": 3, "participantCount": 2, "votedMembers": ["u_01","u_02"],
  "notVoted": ["u_03"], "deadline": "...", "serverTime": "...", "myVotes": [ ... ] }
```

### GET `/api/decisions/{id}`
**新增 v1.2（2026-12-01）**：原契约只能通过 `/progress` 或 `/results` 间接拿到周期信息，
前端在 UI06/UI07 进入页面时无法一次取到「周期元信息 + 候选菜品」。

```json
{
  "cycle": {
    "id": "c_09", "status": "VOTING",
    "targetDate": "2026-12-02", "mealType": "DINNER",
    "memberIds": ["u_01","u_02","u_03"],
    "deadline": "2026-12-01T21:00:00+08:00",
    "serverTime": "2026-12-01T18:00:00+08:00",
    "candidates": [
      { "recipeId": "r_01", "name": "Tomato Egg Stir-fry", "imageUrl": "...",
        "ingredients": [ { "ingredientId": "i_egg", "ingredientName": "Egg" } ] }
    ]
  }
}
```

> `candidates[].ingredients` 供前端本地判断硬性否决展示（依据成员过敏清单），
> 但**权威判定仍以 `results` 中的 `EXCLUDED_HARD` 为准**。

### GET `/api/decisions/{id}/results` → `{ /* VoteResult */ }`

### POST `/api/decisions/{id}/settle`（服务端/定时触发，前端一般不用）
→ `{ "cycle": { "status": "SETTLED" }, "results": { ... } }`

> **v1.9.0 E-b（懒结算）**：`GET /progress`、`GET /results` 在发现「状态为 `VOTING` 且
> `deadline` 已过」时，**就地结算**（落 `SETTLED`）后再返回。这样演示环境不依赖任何
> 后台线程/定时任务，重启也不会漏结算。显式 `POST /settle` 保留（幂等：已 `SETTLED`
> 直接返回当前结果，不重复变更状态）。
>
> **v1.9.0 E-g（读路径豁免，修正 E-b）**：懒结算**仅在能成功结算时**才落 `SETTLED`。
> 若门槛不足或候选全被排除，`GET` 路径**不抛 `40903`/`40904`、也不改状态**，
> 照常返回 `quorumMet: false` 与全部 `EXCLUDED_HARD` 项——否则投票页会在截止瞬间
> 变成错误页，用户连「谁还没投票」都看不到。写路径 `POST /settle` 仍严格抛错。
> 详见 `04 §9.1`。

> **`publish` / `restart` 在不可迁移状态下的错误码（v1.9.0 E-h）**：
> 二者都复用 **`40904 NO_VALID_CANDIDATES`**，并在 `message` 写明真实原因
> （如 `"Cycle is not in DRAFT, cannot publish"`）。
> **不新增错误码**（契约 14 §2.1 红线），`409xx` 段内没有更贴切的语义：
> `40911` 是「已有进行中周期」，`40903` 是「人数不足」，都不表达「状态机不允许这次迁移」。
> `restart` 对 `CONFIRMED` 周期同样 `40904`——`01 §3` 规定 `CONFIRMED` 不可回退，
> 换菜单应走「新建周期」。
> 结算时门槛不足 → `40903`；全部候选被排除 → `40904`（见下表）。

**`40904 NO_VALID_CANDIDATES` 的触发条件（v1.5.0 裁定）**：

backend-E 指出该错误码已定义但 §2 的工单没给它分配端点。裁定如下：

| 场景 | 行为 |
| --- | --- |
| `settle` 时所有候选都被排除（`EXCLUDED_HARD` 或 `NOT_RECOMMENDED`） | **抛 `40904`**，不落 `SETTLED` 状态。前端据此展示「全部候选已排除，请重新发起」，对应原型 42 屏 *All candidates excluded* |
| `suggestMenu` 内部找不到可推荐的菜 | 同样 `40904`（这是 `settle` 的子步骤） |
| `GET .../results` 只是读取 | **永不抛 `40904`**，照常返回 `items`（含全部 `EXCLUDED_HARD`），由前端渲染 |

> 理由：`40904` 是**写操作失败信号**，不是查询结果的表达。
> 若 `results` 在无候选时抛错，前端就无法展示「为什么全被排除」——
> 而那恰恰是用户最需要看到的信息（原型 42 屏就是干这个的）。

### POST `/api/decisions/{id}/confirm` — ADMIN
```json
{ "recipeIds": ["r_01","r_03"] }
→ { "menu": { /* Menu */ }, "cycle": { "status": "CONFIRMED" } }
```
> **v1.9.0 E-c**：`recipeIds` 省略时取 `suggestMenu(results)` 的结果。
> 生成的 `Menu.meals[].expectedDiners` = `cycle.memberIds.size()`（与用餐成员数一致）。
> 周期须为 `SETTLED`，否则 `40904`；`recipeIds` 含 `EXCLUDED_HARD` 项 → `40904`。
> 幂等（策略 A）：重复 confirm 返回首次创建的同一 `menu`，不新建第二份。

### POST `/api/decisions/{id}/restart` — ADMIN → `{ "cycle": { "status": "RESTARTED" }, "newCycleId": "c_10" }`
> **v1.9.0 E-d**：新周期复制原 `candidateRecipeIds`/`memberIds`/`targetDate`/`mealType`，
> `deadline` 重置为 `now + 原时长`（原时长 = 原 `deadline - 原 createdAt`，下限 1 小时）。
> 新周期状态为 `DRAFT`。原周期置 `RESTARTED` 并记 `restartedToCycleId`。
> **原投票记录保留**（供 H03 统计），但**不复制**到新周期——新一轮从零开始投票。

---

## F · 菜单执行与采购

> **v1.10.0 全面重写**（原 §F 是草稿级示例，有多处与 `01` 冲突且缺响应体）。
> 五条裁定：F-a（`{menuId}` 详情）、F-b（`consumptions` 省略）、F-c（缺省到期日）、
> F-d（`menu-changed` 改为对账）、F-e（F09 去成本）—— 详见 `04 §11.1/§13.1/§14/§17`。

> ### 权限：§F 全部 12 个端点**都不要求 ADMIN**（v1.10.0 F-o，用户裁定）
>
> 对比：`§C` 的库存写、`§E` 的 confirm/restart 都明确标了 ADMIN，`§F` 一个都没标。
> 这是**有意为之**，不是漏标：
>
> - 需求 F08 原文写「管理员/**负责人**将餐食标记为 COMPLETED」——「负责人」即认领人（F10），
>   而认领是全家人可做的。若 `complete` 限定 ADMIN，普通成员认领了任务却完不成它，
>   P0 主链路直接断。
> - 原型 **47/48/49** 屏（确认采购、菜单变更、认领做饭）对所有成员可见，
>   采购与做饭本来就是全家人的动作。
>
> 因此全部端点只调 `CurrentUserContext.requireFamilyId()`，**不调 `requireAdmin()`**。
> 唯一例外是**跨家庭**，一律 `40301`。
>
> 若将来产品改为「只有管理员能确认入库」，改动点是 `ShoppingController` /
> `MenuController` 的写方法首行插入 `requireAdmin()`（**必须在 `requireFamilyId()` 之前**，
> 否则非管理员会被告知「无权访问家庭数据」而不是「需要管理员权限」）。

### 统一形状：`menu`

> **b1（F-j）**：原文示例第 475 行写 `"date"`，但同文件 `B-a` 裁定 §F 的菜单用
> `targetDate`（「统一为 §F 的 `menu` 形状」）。**以 `targetDate` 为准**，
> `date` 是笔误。`01 §2.10` 的 Meal 还要求 `menuId` + `assigneeId`，
> 而 B 的 `HomeDashboardView.MealView` 两个都没有、E 的 `DecisionViews.MealView`
> 只有 `assigneeId` —— **三份形状**。F 起统一为下面这一份，B/E 的差异记入 `13 §4`。

```json
{
  "id": "mn_01",
  "cycleId": "c_01",
  "targetDate": "2026-12-02",
  "mealType": "DINNER",
  "menuStatus": "PENDING",
  "meals": [
    { "id": "m_01", "menuId": "mn_01", "recipeId": "r_01", "recipeName": "Tomato Egg Stir-fry",
      "status": "PENDING", "expectedDiners": 3, "assigneeId": null }
  ],
  "requiredIngredients": [
    { "ingredientId": "i_egg", "ingredientName": "Egg", "quantity": "5", "unit": "pc" }
  ]
}
```

> `menuStatus` 是**派生字段**（`04 §17`），不是实体列。
> `requiredIngredients[].ingredientName` 为 v1.10.0 新增：原型 14/44 屏都要显示食材名，
> 只给 ID 会让前端拿不到名字又不敢自己查（`12 §7` 禁止前端自行拼装业务数据）。
> `quantity` 仍是十进制字符串（铁律 6），`unit` 用 `Unit#wire()`。

### GET `/api/menus/current`
返回家庭**最近一份**已确认菜单：`{ "menu": <menu> | null }`。
无已确认菜单时 `menu` 为**显式 `null`**（B 的 `currentMenu` 同源同构，`02 §B` B-a）。

### GET `/api/menus/{menuId}` · **v1.10.0 新增（F-a）**
返回指定菜单：`{ "menu": <menu> }`。不属于本家庭 → `40301`（不是 404，避免枚举）。

> **为什么必须补**：UI08 的路由是 `/menu/detail/:menuId`，而原来只有无参的
> `/menus/current`。用户从历史列表或收藏链接进 `/menu/detail/mn_OLD`，
> 只会看到「当前菜单」——**页面内容与 URL 不符且无任何提示**。
> F09 的历史列表（下面）本来就会给出多个 `menuId`，没有本端点就无法点进去。

### GET `/api/menus/history?page=1&size=20`
```json
{ "items": [ <menu> ], "page": 1, "size": 20, "total": 7 }
```
按 `targetDate` 降序。每项的 `menuStatus` 见 `04 §17`。
> **b3**：原契约只写了这一行 URL，**没有任何响应体**，前端无法建模。现补齐。

### POST `/api/shopping-lists/generate`
```json
{ "menuId": "mn_01" }
→ { "listId": "sl_01", "menuId": "mn_01",
    "items": [ /* ShoppingItem，见 01 §2.9 */ ],
    "groupedByCategory": { "VEGETABLE": [ /* 同上 */ ] } }
```
> 服务端执行 F02–F04：按 `(ingredientId, dimension)` 合并、同维度换算到基准单位、
> FIFO 库存抵扣（**不重复**）。`purchaseQuantity` 由服务端算，前端不得减。
>
> **b5**：原文 `generate` 返回扁平 `{listId, items}` 而 `get` 返回嵌套
> `{list:{items, groupedByCategory}}`，两条路径字段不一致（前端记为 gap S3）。
> 现给 `generate` **补上 `groupedByCategory` 与 `menuId`**，但**保留扁平外壳**——
> 嵌套化会破坏已交付的 `stores/shopping.js` 归一化逻辑，而字段补齐同样消除了
> 「同一份数据两种形状」的根因。
>
> **幂等**：同一 `menuId` 重复 generate **不新建第二份清单**，而是复用并就地重算
> （与 F07 对账同一条代码路径）。否则用户点两次「生成」就会有两份清单，
> UI09 的 `GET /api/shopping-lists` 只能取到一份，另一份变成孤儿。

### GET `/api/shopping-lists?menuId=mn_01`
```json
{ "list": { "id": "sl_01", "menuId": "mn_01",
            "items": [ /* ShoppingItem */ ],
            "groupedByCategory": { "VEGETABLE": [ /* ... */ ] } } }
```
`menuId` **可选**（v1.10.0 b6，F11 多日菜单下「哪一份」本来无法指定）；
缺省取家庭最新一份。无清单时 `list` 为 `null`。

### PUT `/api/shopping-lists/items/{itemId}`
```json
{ "purchaseQuantity": "3", "state": "PENDING", "note": "get the unsalted one" }
→ { "item": { /* ShoppingItem */ } }
```
三个字段**全部可选**，只更新出现的字段。

> **改 `purchaseQuantity` 不得反向改 `required/allocated`**：用户是在「我要买 3 个」
> 这个层面覆盖，`required − allocated` 是服务端的事实。改写它会让下次对账把
> 用户的覆盖**静默冲掉**（`04 §14` 会覆盖 `purchaseQuantity`，这是已知且接受的：
> 对账的语义就是「按最新菜单重算」）。
>
> 置 `state = PURCHASED` 走本端点**不建批次**；要入库必须走下面的 `/purchase`。
> 本端点是「我在店里买了」的勾选，`/purchase` 才是「加进冰箱」。

### POST `/api/shopping-lists/items`
```json
{ "ingredientId": "i_milk", "purchaseQuantity": "2", "unit": "L",
  "category": "DAIRY", "note": "for breakfast" }
→ { "item": { "id": "si_09", "ingredientId": "i_milk", "ingredientName": "Milk",
              "category": "DAIRY", "requiredQuantity": "2", "allocatedQuantity": "0",
              "purchaseQuantity": "2", "unit": "L", "unitNeedsConfirm": false,
              "state": "PENDING", "manual": true, "note": "for breakfast",
              "allocations": [] } }
```
> 手动项 `manual: true`，在 F07 对账时**不被自动取消、数量也不被覆盖**
> （`01 §2.9` F-a；`04 §14` 不变式 2）。
> 手动项的 `unit` 保留用户填的原单位，**不换算到基准单位**——
> 用户说「2 L」就该看到「2 L」，把它改成「2000 ml」是噪声。
> 因此手动项的 `unitNeedsConfirm` 恒为 `false`（它不来自配方合并，不存在跨维度歧义）。

### POST `/api/shopping-lists/items/{itemId}/purchase`
```json
{ "actualQuantity": "2", "expiryDate": "2026-12-11" }
→ { "item": { "state": "PURCHASED", "actualQuantity": "2" },
    "batch": { "id": "b_09", "ingredientId": "i_milk", "quantity": "2",
               "unit": "L", "expiryDate": "2026-12-11", "source": "PURCHASE" } }
```
- `actualQuantity` 缺省 = `item.purchaseQuantity`（用户直接确认「就买这些」）。
- `expiryDate` **可选**，缺省 `today + 7`（`04 §13.1` F-c）。不得是过去日期（`40006`）。
- 以**实际数量**入库并回写 `item.actualQuantity`（需求 F06）。
- 幂等：策略 A（`OP_PURCHASE_ITEM`），重复调用返回**首次结果**，不建第二个批次。
- 非 `PENDING` 项 → `40931`。
- **必须调 `InventoryService.replenish(..., idemKey=null)`**（`04 §13.2` F-i），
  绝不自行 `new Batch(...)`，否则绕过 C 的入库校验与软删除语义。

### POST `/api/decisions/{id}/menu-changed`
**v1.10.0 F-d 重新定义**：不再是「菜单被改之后的联动」（系统里根本没有改菜单的接口），
而是**对账 refresh** —— 按当前菜单 + 当前库存重算，把差异收敛到 `PENDING` 项。

```
{ "menuId": "mn_01" }          // 可选；省略则用该周期已确认的菜单
→ { "list": { "id": "sl_01", "menuId": "mn_01", "items": [...], "groupedByCategory": {...} },
    "changed": { "updated": 2, "added": 1, "cancelled": 1, "untouched": 3 } }
```
`changed` 让前端能说清「刷新改了什么」（原型 48 屏 *Menu changed*）。
规则与四条不变式见 `04 §14`。全 `PENDING` 项连续对账两次，第二次必须
`updated=0, added=0, cancelled=0`。

### POST `/api/meals/{id}/complete`
```json
{ "consumptions": [ { "ingredientId": "i_egg", "quantity": "3", "unit": "pc" } ] }
→ { "meal": { "id": "m_01", "status": "COMPLETED", "menuId": "mn_01", ... },
    "consumptions": [ { "ingredientId": "i_egg", "ingredientName": "Egg",
                        "quantity": "3", "unit": "pc" } ],
    "inventoryUpdates": [ { "batchId": "b_01", "ingredientId": "i_egg",
                            "deducted": "3", "remaining": "7" } ] }
```
- `consumptions` **可省略**（v1.10.0 F-b）：省略/空数组 → 服务端按配方用量推导
  （`04 §11.1`），**不乘 `expectedDiners`**。
- 响应的 `consumptions` 是**实际采用的量**，前端据此展示，不得自己再算。
- 全有或全无：任一食材不足 → `40905`，**不做部分扣减**。
- 重复调用只扣一次（`OP_MEAL_COMPLETE`，策略 A）。
- 非 `PENDING` → `40931`。
- **必须调 `InventoryService.deductFifo(..., idemKey=null)`**（`04 §13.2` F-i）。
- 完成即开启反馈入口（G01）；`/menu/feedback/:mealId` 只在 `COMPLETED` 时可进。

### POST `/api/meals/{id}/cancel`
`→ { "meal": { "id": "m_01", "status": "CANCELLED", ... }, "inventoryUpdates": [] }`

> **b7**：`40931` 的文案是 `Meal already completed`，被 `cancel` 复用后会出现
> 「取消一个已取消的餐食 → 提示 already completed」，误导排查。
> 码值不变（不新增错误码，`14 §2.1`），但本端点抛的 `40931`
> **message 覆盖为** `Meal already finished`。前端仍按 `code` 分支，不看 message。
>
> `CANCELLED` **不扣库存、不产生 `MealConsumption`、不开反馈入口**（规则「餐食取消」）。

### POST `/api/tasks/{mealId}/claim`（P1）
`→ { "meal": { "id": "m_01", "assigneeId": "u_02", ... } }`
认领人 = 调用者本人（`familyId`/`userId` 均服务端取，请求体无参数）。
已认领给他人时再次 claim → 覆盖为当前调用者（原型 49 屏是「我来做」的抢单语义）。

---

## G · 口味记忆

> **v1.11.0 全面补齐**（原 §G 是草稿：解除评价无语义、评价→记忆的派生从未定义、
> `note` 缺失、AI 无客户端时的响应未定、读权限未定）。六项裁定见 `README.md` v1.11.0 表 G-a…G-f。

### 统一形状：`feedback`

```json
{
  "feedbackId": "fb_01",
  "familyId": "f_01",
  "mealId": "m_01",
  "recipeId": "r_01",
  "recipeName": "Tomato Egg Stir-fry",
  "memberId": "u_01",
  "rating": "NEVER",
  "reason": "TIRED_OF_IT",
  "note": "Too much chili",
  "at": "2026-11-28T19:00:00+08:00",
  "updatedAt": "2026-11-28T19:00:00+08:00"
}
```

> **字段名统一 `feedbackId`**（原 `02 §G` 的 `POST/PUT` 响应写 `id`，而 `GET /member` 写
> `feedbackId`，两份形状不一致）。前端 `api/feedback.js` 的 typedef 也随之改。
> `note` 是 G02 的自定义原因文本（原型 52 屏 `Note (optional)`），**全链路透传**
> （A3 裁定），落 `Feedback.note` 已有列，不改实体。
> `rating` 不可为 `null`；「解除」走 `DELETE`（A1 裁定），不靠 `rating:null`。

### POST `/api/feedback`
```json
{ "mealId": "m_01", "recipeId": "r_01", "rating": "NEVER",
  "reason": "TIRED_OF_IT", "note": "Too much chili" }
→ { "feedback": <feedback> }
```
- `reason` / `note` 均可省略（可为 `null`）。
- 仅 `COMPLETED` 的餐食可评价；`CANCELLED` → `40930`。
- 同一 `(mealId, memberId, recipeId)` 只一条 —— 重复 POST 是 **upsert**（返回并更新同一行），
  不是第二条。幂等策略 A 同时适用（同 `Idempotency-Key` 返回首次结果）。
- **副作用：自动派生口味记忆**（A2 裁定，见 `04 §19`）：`NEVER + TIRED_OF_IT` →
  创建/刷新 14 天 `TEMPORARY_DISLIKE`。这是「第二轮推荐体现第一轮 NEVER」（`04 §16` #13）
  能由真实用户操作触发的唯一路径。

### PUT `/api/feedback/{feedbackId}` → 修改
```json
{ "rating": "OKAY", "reason": null, "note": null }
→ { "feedback": <feedback> }
```
三个字段**全部可选**，只更新出现的字段。`reason:null` 表示清空原因，**不是解除评价**。
- 副作用：若从 `NEVER+TIRED_OF_IT` 改成别的评分/原因，**删除**对应的派生 `TEMPORARY_DISLIKE`；
  反向则创建/刷新（`04 §19`）。
- 只可改自己的评价；他人 → `40301`（与跨家庭同码，不泄漏存在性）。

### DELETE `/api/feedback/{feedbackId}` — **v1.11.0 新增（G-a / A1 裁定）**
`→ { "ok": true }`
- 硬删该 `Feedback` 行，并删除其派生的 `TEMPORARY_DISLIKE`（`04 §19`）。
- 「解除」就是删除，不是改成 OKAY —— 后者会让 `tasteScoreOf` 继续把这道菜当"有评价"。
- 幂等：重复 DELETE 同样返回 `{ok:true}`（不做 404，避免信息泄漏）。
- 他人/跨家庭 → `40301`。
- 审计：删除前用 `updatedAt` 记录修改痕迹；本项目无独立审计表（`I04` 的审计字段在实体上）。

### GET `/api/feedback/member/{memberId}`
```json
{ "items": [
  { "feedbackId": "fb_01", "recipeId": "r_01", "recipeName": "Tomato Egg Stir-fry",
    "rating": "NEVER", "reason": "TIRED_OF_IT", "note": "Too much chili",
    "at": "2026-11-28T19:00:00+08:00", "mealId": "m_07" }
] }
```
- **权限（A5 裁定）**：`memberId == 调用者本人` 或调用者是 `ADMIN`；否则 `40301`。
  家庭透明查看不在范围内 —— 原型 55 屏 *Household taste map* 走
  `GET /feedback/family/preferences`（聚合，不含个人明细）。
- `feedbackId` 必填，前端据它调用 `PUT`/`DELETE /feedback/{feedbackId}`。
- `at` = `createdAt`（`04 §3.3 #2`：`TasteMemory` 无独立反馈时间字段）。

### GET `/api/feedback/family/preferences`
```json
{ "commonLikes": [ { "recipeId": "r_01", "loveCount": 3 } ],
  "disputed":   [ { "recipeId": "r_05", "detail": "2 LOVE vs 1 NEVER" } ],
  "takingABreak": [
    { "recipeId": "r_06", "recipeName": "Lemon Chicken", "memberId": "u_02",
      "memberName": "Mia", "reason": "TIRED_OF_IT", "until": "2026-12-15" }
  ] }
```
判定规则见 `04 §19.2`。`disputed` 用可读文本 `detail` 描述分歧，不做数值阈值的前端判断。

> **`takingABreak` 为 v1.11.0 补漏（G-i）**：原型 54 屏 *Taking a break → Until Dec 15*
> 需要展示**当前生效的 `TEMPORARY_DISLIKE` 及其到期日**，但原 §G 没有任何端点返回
> `activeUntil` —— UI12 做不出那一屏。本端点补该数组：
> - 只含 `isActiveOn(today) == true` 的派生记忆（到期的不返回，但仍留在库里供 H 统计）；
> - `until` = `TasteMemory.activeUntil`（`YYYY-MM-DD`），**前端不得自己算 14 天**（铁律 4）；
> - `memberName` 服务端批量取（禁止 N+1）；
> - 空数组即没有正在"休息"的菜。
>
> 这条不改 `04 §19.2` 的 commonLikes/disputed 判定，只是追加一个只读数组。

### GET `/api/feedback/hints/{recipeId}`
`→ { hints: [ { memberId, memberName, rating, reason, note, at } ] }`
- `memberName` 为 v1.11.0 新增：原型/UI05 要显示 "Mia rated NEVER 3 days ago"，
  只给 ID 会让前端拿不到名字又不敢自己查（`12 §7`）。服务端批量取成员名，禁止逐条查（N+1）。
- `at` = `Feedback.createdAt`。

### GET `/api/feedback/visualization`（P1，G09）
**v1.11.0 补齐响应体**（原文只有"成员×菜品矩阵"五个字，前端无法建模）：
```json
{ "members": [ { "memberId": "u_01", "name": "Alex" } ],
  "recipes": [ { "recipeId": "r_01", "name": "Tomato Egg Stir-fry" } ],
  "matrix": [ { "memberId": "u_01", "recipeId": "r_01", "rating": "LOVE",
                "reason": null, "at": "..." } ] }
```
`matrix` 只含**已有评价**的单元格，未评价的不输出 `null` 占位（前端按空处理）。

### POST `/api/ai/taste-summary`（P1，G10）
`→ { "summary": "...", "source": "RULES" | "AI" }`
- **`menuloop.ai.enabled=false`（默认）**：服务端**直接返回规则统计文本**（200，`source:"RULES"`），
  **不抛 42201**（A4 裁定）。文本必须基于真实评价数据生成，不得虚构；
  无数据时返回固定提示 `Not enough feedback yet.`，不能编造偏好。
- **AI 已开启但调用失败/超时/校验不过**：`42201` + 前端降级。
  当前项目**没有 AI 客户端**（只有开关），因此 `enabled=true` 时固定返回 `42201`，
  并在 `message` 写明 `AI service unavailable, fallback applied`。
- 计算**只在服务端**（铁律 4）；前端不得自己拼统计文本。

---

## H · 统计（P1）

> **修订 v1.2（2026-12-01）**：原契约三个统计接口只写了中文描述、**没有响应体**，前端无法据此建模。现补齐。
>
> **修订 v1.12.0（2026-12-05，模块 H 六项裁定 H-a…H-f）**：补齐统计口径与数据来源，
> 均只新增/明确读逻辑，不改字段名、不新增错误码（见 `README.md` 变更表、`04 §20`）。

### GET `/api/stats/ingredient-utilization`

**口径（H-a/H-b）**：`periodDays`（默认 30）是查询参数，表示「到期日落在
`[today, today + periodDays]`」的批次窗口；`临期` 的判定仍以共享单点
`ExpiryCalculator.nearExpiryDays()`（默认 3 天）为准，H01 只在此窗口内统计「即将到期」批次。
「已消耗」= 该批次 ID 出现在家庭内 `MealConsumption.batchBreakdown` 中（餐食完成时的扣减快照），
且该消耗记录创建于 `[today - periodDays, today]`；`Batch` 本身没有消耗时间戳，故只能反查消耗记录。
按 `Ingredient.category` 分组（食材主数据批量取，禁 N+1）。

```json
{
  "periodDays": 30,
  "totalExpiringBatches": 12,
  "consumedExpiringBatches": 9,
  "utilizationRate": 0.75,
  "byCategory": [
    { "category": "VEGETABLE", "total": 7, "consumed": 6, "rate": 0.86 }
  ]
}
```

### GET `/api/stats/recipe-preference`

**口径（H-c）**：统计专用聚合，直接读家庭内 `Feedback`，不复用 G04 的 `disputed` DTO
（后者只有 `detail` 文本，没有 `loveCount`/`neverCount` 数值字段）。`topLoved` =
`loveCount >= 2` 的菜品按 `loveCount` 降序；`disputed` = 同时存在 LOVE 与 NEVER 的菜品，
输出真实计数字段。`name` 按 `recipeId` 批量取（禁 N+1）。

```json
{
  "topLoved": [ { "recipeId": "r_01", "name": "Tomato Egg Stir-fry", "loveCount": 5 } ],
  "disputed": [ { "recipeId": "r_05", "name": "Mapo Tofu", "loveCount": 1, "neverCount": 2 } ]
}
```

### GET `/api/stats/decision-completion`

**口径（H-d/H-e/H-f）**：统计家庭全部 `MenuCycle` 历史（无时间窗）：
`confirmedCycles` = `CONFIRMED` 数量，`restartedCycles` = `RESTARTED` 数量。
`averageParticipationRate` = `Σ已投票人数 / Σ周期内成员数`（成员数取 `MenuCycle.memberIds`，
已投票人数取该周期 `Vote` 去重 `memberId`；分母为 0 时输出 `0.00`）。
`highConsensusRate` = 「有至少一道 `HIGH_CONSENSUS` 候选的非进行中周期数 / 非进行中周期数」，
「非进行中」= 状态在 `SETTLED/CONFIRMED/RESTARTED`；候选分类复用共享单点
`ConsensusEngine.computeItem`（只读输出，不改 `decision/**`），不另写一套计分。

```json
{
  "totalCycles": 8,
  "confirmedCycles": 6,
  "restartedCycles": 2,
  "averageParticipationRate": 0.83,
  "highConsensusRate": 0.71
}
```

> 所有 `rate` 字段为 0–1 的小数（JSON number，2 位小数，`ScoreSerializer`），前端按百分比展示。

---

## I · 基础

### GET `/api/health` → `{ "status": "ok", "time": "..." }`

**v1.4.0 补充：启动期语义（HTTP 503 + `status: "starting"`）**

有两个状态，调用方必须都处理：

| 阶段 | HTTP | `data.status` | 含义 |
| --- | --- | --- | --- |
| 启动中 | **503** | `"starting"` | 演示数据种子尚未完成，演示账号还不可登录 |
| 已就绪 | 200 | `"ok"` | 可以对外提供完整服务 |

```json
// 启动中（HTTP 503）
{ "code": 0, "message": "success", "data": { "status": "starting", "time": "2026-12-01T23:41:20.100+08:00" } }
```

> **为什么必须这样设计**：Spring Boot 先启动 Tomcat、后执行 `CommandLineRunner`，
> 中间约 0.9 秒的窗口里端口已接受请求但演示账号尚未建好，登录会返回 `40102`。
> 实测日志：
> ```
> 23:40:50.024  Tomcat started on port 8088
> 23:40:50.914  [DemoDataSeeder] 演示数据已就绪   ← 晚了 0.89 秒
> ```
> 若启动期直接返回 200，健康探针与 `verify-login.ps1` 会误判「可以测了」，
> 表现为「10 项检查偶发挂 7 项」的假故障。云平台冷启动时评委也可能撞上这个窗口。
>
> 前端/脚本约定：**未就绪时按「稍后重试」处理，不当作错误弹窗**；轮询到 200 再继续。

### GET `/api/version` → `{ "dataVersion": 7 }`
### POST `/api/ai/toggle` → `{ "enabled": false }`

---

## 前端不得依赖的实现细节

- 不得解析 ID 内部结构。
- 不得假设数组顺序（除明确标注「按 X 升序」的字段）。
- 不得在本地重算 `matchScore` / `avgScore` / `purchaseQuantity`，只展示服务端值。
