# MenuLoop 契约与架构基准（Contract & Architecture Baseline）

> **本目录是后端 agent 与前端 agent 的唯一契约来源。**
> 任何一方需要改动接口、字段、枚举、错误码、状态机，必须先改本目录，再改代码。
> 需求真相源：[`../hackathon background/项目需求/00-原始需求/MenuLoop-V5.0-功能需求表.md`](../hackathon%20background/项目需求/00-原始需求/MenuLoop-V5.0-功能需求表.md)

## 版本

| 项 | 值 |
| --- | --- |
| 契约版本 | `1.14.0` |
| 需求版本 | V5.0 |
| 建立时间 | 2026-12-01 |
| 最近更新 | 2026-12-07（v1.14.0：采购清单只统计 PENDING 餐食） |
| 技术栈 | Vue 3 + Spring Boot 3.3.5 / Java 17 / 生产 Neon（本地仅测试用 H2） |

### 变更记录

| 版本 | 日期 | 变更 | 影响面 |
| --- | --- | --- | --- |
| 1.0.0 | 2026-12-01 | 契约首次建立 | — |
| **1.1.0** | 2026-12-01 | 修复 backend agent 报告的 10 项缺陷 | 见下 |
| **1.2.0** | 2026-12-01 | 修复 frontend agent 报告的 6 项契约缺口 | 见下 |
| **1.3.0** | 2026-12-01 | 补齐幂等策略实现细节与 401 细分语义 | 见下 |
| **1.4.0** | 2026-12-01 | `/api/health` 增加启动期 `503 / starting` 状态 | 见下 |
| **1.5.0** | 2026-12-03 | **P3 UI 解冻 + 三份新契约 + 两个共享衔接类** | 见下 |
| **1.6.0** | 2026-12-03 | 模块 B 首页聚合的三项裁定（`currentMenu` 形状 / `serverTime` / `EXPIRED` 范围） | 见下 |
| **1.7.0** | 2026-12-04 | 模块 C 库存三项裁定（AI 降级 / 内部库存能力 / P1 入口展示） | 见下 |
| **1.8.0** | 2026-12-04 | 模块 D 菜品与推荐八项裁定（请求字段 / excluded / 加权与 N / 旧公式作废 / AI 降级码 / 断点） | 见下 |
| **1.9.0** | 2026-12-04 | 模块 E 共识决策六项裁定（懒结算 / neededCount / requiredParticipants / 候选只读 / restart / confirm） | 见下 |
| **1.10.0** | 2026-12-04 | 模块 F 菜单执行与采购九项裁定（菜单详情 / 消耗量推导 / 缺省到期日 / 对账语义 / 去成本 / 内层幂等关闭） | 见下 |
| **1.11.0** | 2026-12-04 | 模块 G 口味记忆六项裁定（解除=DELETE / 反馈派生记忆 / note 透传 / AI 关闭直接返回规则文本 / 读权限本人或 ADMIN / 长期偏好统一走 A06） | 见下 |
| **1.12.0** | 2026-12-05 | 模块 H 统计六项裁定（临期窗口与消耗反查 / 分类取自主数据 / H02 统计专用聚合 / H03 全历史口径 / 复用 ConsensusEngine / UI13 无新增图表依赖） | 见下 |
| **1.13.0** | 2026-12-05 | 忘记密码：邮件验证码找回（真发 SMTP / 防枚举 / 60s 冷却 / 新旧密码不同 / 成功后回登录页） | 见下 |
| **1.14.0** | 2026-12-07 | 采购清单只统计 `PENDING` 餐食；`COMPLETED`/`CANCELLED` 不再产生采购需求 | 见下 |

**v1.14.0 变更**（2026-12-07，用户验收发现已完成餐食仍生成采购项）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **F-a** | `buildShoppingList` 合并 `menu.meals` 的全部食材，导致已 `COMPLETED`/`CANCELLED` 的餐食仍产生待购项并可入库 | 只统计 `PENDING` 餐食（`04 §10`）；对账 `§14` 复用同一结果，旧 PENDING 项自然收敛清空 | `04 §10/§14/§16` / `ShoppingService.calculate` |
| **F-b** | 契约缺少对应断言 | `§16` 新增不变式 4a：已完成/已取消餐食不得进入采购清单 | `04 §16` |
| **F-c** | 对账 §14③ 在 fresh 为空时一律保守跳过，导致菜单收尾后旧的 PENDING 项仍保留、仍可入库 | 改为上下文相关：仅当菜单仍有 PENDING 餐食却算空才跳过；无待做餐食时旧项按 ④ 取消 | `04 §14` / `ShoppingCalcEngine.planReconcile` |

**v1.13.0 变更**（2026-12-05，用户新增需求 + 三项裁定：真发邮件 / 防枚举 / 默认码参数）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **P-a** | 忘记密码链路与 SMTP 依赖 | 新增 3 个白名单端点：`POST /api/auth/password/send-code`、`POST /api/auth/password/reset`；SMTP 凭据走环境变量（`SMTP_*`），`MAIL_ENABLED=false` 时验证码降级打日志 | `02 §A-reset` / `application.yml` |
| **P-b** | 请求发码时邮箱不存在会暴露注册名单 | 统一返回 200（防枚举），未注册邮箱不发信；60s 冷却只对真实发过码的邮箱生效 | `02 §A-reset` |
| **P-c** | 验证码参数未定 | 6 位数字 / 10 分钟有效 / 连错 5 次作废 / 60s 重发冷却 / 新码作废旧码；码 BCrypt 摘要入库，一次性 | `02 §A-reset` |
| **P-d** | 新密码不得与当前密码相同 | 用现有 BCrypt `matches(newPassword, oldHash)` 校验，相同 → `40008` | `03` |
| **P-e** | 新增错误码 | `40008` 新旧密码相同、`40009` 码无效/过期、`42901` 重发过快 | `03` |
| **P-f** | 新表 | `password_reset_code`（每邮箱一行 active 码 + 尝试次数 + 冷却时间），新增 Repository | `01` |

**v1.12.0 变更**（2026-12-05，模块 H 实现前，用户确认推荐方案）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **H-a** | H01「临期批次」窗口与「已消耗」来源未定 | `periodDays=30` 为查询参数，批次到期日落在 `[today, today+periodDays]`；临期判定仍用 `ExpiryCalculator.nearExpiryDays()`（默认 3，仅标签）；已消耗从 `MealConsumption.batchBreakdown` 反查（F08 快照） | `02 §H` / `04 §20.1` |
| **H-b** | `Batch` 无 `category` 列，H01 分组需要类别 | 按 `Ingredient.category`，食材主数据 `findAllById` 批量取，禁 N+1 | `04 §20.1` |
| **H-c** | G04 的 `disputed` 只有 `detail` 文本，缺 `loveCount`/`neverCount` 数值字段，与 `02 §H` 的 H02 响应不一致 | H02 为统计专用聚合，直接读 `Feedback`；规则同源 `04 §19.2` 但 DTO 独立，不代理 G04 端点 | `02 §H` / `04 §20.2` |
| **H-d** | H03 周期范围未定 | 家庭全部 `MenuCycle` 历史，无时间窗；按状态计 `CONFIRMED`/`RESTARTED` | `04 §20.3` |
| **H-e** | H03 两个比率分母未定 | 参与率 = Σ周期去重投票人数 / Σ周期 `memberIds.size`；高共识率 = 非进行中周期中至少一道 `HIGH_CONSENSUS` 的周期占比 | `04 §20.3` |
| **H-f** | H03 高共识需要 E07 分类，但 `stats/**` 不得改 `decision/**` | 只读复用 `ConsensusEngine.computeItem`，不另写计分；UI13 用无依赖 CSS/SVG 图表，不引入新包 | `04 §20.3` |

**v1.1.0 详细修正**（由 backend agent 在实现前审查发现，均为真实缺陷）：

| # | 问题 | 修正 | 文件 |
| --- | --- | --- | --- |
| A1 | `EXCLUDED_HARD` 只在有人投 HARD 票时生效，导致**无人投票时过敏菜品会进最终菜单**，直接违反验收项 4 | 改为 `systemHard`（从成员偏好推导，与投票无关）∪ `voteHard`，并要求在候选生成阶段就执行 | `04 §7` |
| A2 | `avgScore`/`matchScore` 类型与铁律 6 冲突 | 明确为 JSON number + `BigDecimal.setScale(2, HALF_UP)`，禁止 double 中间运算 | `01 §2.8` |
| A3 | `EXCLUDED_HARD` 项是否带 `avgScore` 不一致 | 固定输出 `0.00`，不省略不为 null | `01 §2.8` / `04 §7` |
| A4 | 全局 `non_null` 吞掉契约要求的 `null` 字段，前端守卫语义错位 | 移除全局配置，改用 `@JsonInclude` 精确控制 | `application.yml` |
| A5 | `ShoppingItem` 缺 `unit` 字段，跨维度合并规则未定义 | 一维度一行，各带 `unit`，`unitNeedsConfirm` 语义明确 | `04 §10` |
| A6 | 扣减伪代码先扣后校验，且过期检查不可达 | 改为「校验前置 + 全有或全无」 | `04 §11` |
| A7 | 非管理员误用 `40920` | 非管理员 → `40302`；`40920` 仅用于移除最后一个管理员 | `02 §A` |
| A8 | `expiryDate` 边界自相矛盾，与种子器冲突 | 允许等于今天；种子器绕过 API 直写仓储 | `03` |
| A9 | 缺 `Scene` 枚举，违反铁律 1 | 新增 `01 §1.17`，未知值降级 `NORMAL` | `01 §1.17` |
| A10 | 缺食材主数据接口，前端拿不到 `ingredientId` | 新增 `GET /api/ingredients` | `02 §D` |

> **A1 是最严重的一条**：若不修复，验收项「硬性否决菜品不会进入最终菜单」会在无人投硬否决时失败。

**v1.2.0 详细修正**（由 frontend agent 在实现前审查发现，均为契约缺口而非实现缺陷）：

| # | 问题 | 修正 | 文件 |
| --- | --- | --- | --- |
| G1 | `GET /api/feedback/member/{id}` 不返回 `feedbackId`，导致 `PUT /api/feedback/{feedbackId}` **拿不到 ID，G08 功能调不通** | item 补 `feedbackId`（必填）+ `mealId` | `02 §G` |
| G2 | 无 `GET /api/decisions/{id}`，前端进 UI06/UI07 无法一次取到周期元信息 + 候选菜品 | 新增该接口 | `02 §E` |
| G3 | 无 `GET /api/families/current`，拿不到家庭名称与邀请码 | 新增该接口 | `02 §A` |
| S1 | 无「添加采购项」接口，F06 要求的手动添加无法实现 | 新增 `POST /api/shopping-lists/items`，含 `manual: true` 标记 | `02 §F` |
| S6 | 三个 `/api/stats/*` 无响应体定义 | 补齐完整 JSON 结构 | `02 §H` |

> `manual: true` 的采购项在菜单变更联动（F07）时**不被自动取消**，只由用户手动处理。

**附：frontend agent 在实现中发现并规避的契约笔误**（已在代码中修正，契约原文本轮不改）

| # | 位置 | 问题 | 处理 |
| --- | --- | --- | --- |
| P1 | `05 §1` | `code / 100 === 4` 对 `40103` 得 `401.03`，判断恒 false，401 自动登出是**死代码** | 按真实意图实现 `code >= 40100 && code < 40200` |
| P2 | `05 §4` | 守卫/store 只读 `cycle.deadline`，但 UI06 只加载 `progress`（其自带 deadline），导致倒计时不动 | 改为优先取 `progress.deadline` |

**v1.3.0 详细修正**（frontend agent 自查发现，属实现缺口而非契约笔误，但需契约明确定义）：

| # | 问题 | 修正 | 文件 |
| --- | --- | --- | --- |
| **I1** | **幂等机制前后端均未实现**：前端拦截器每次请求生成新 key（重试失效）；后端 `IdempotencyRecord`/`IdempotencyRepository` 已定义但**无任何 service 使用**（幂等表空转）。超时重试会导致 **F06 入库 / F08 扣减重复执行**，直接踩验收项「数据一致性」 | 补「各端职责」+ 前端业务层持 key 的正确写法 + 后端 `withIdempotency` 伪代码 + 时间窗口语义（只缓存成功结果，TTL 24h） | `03 §幂等策略` |
| **I2** | **`40102` 会误杀有效会话**：`401xx` 被整体当作销毁信号，但 `40102` 是「登录密码错误」，与既有会话无关。用户在已登录标签页输错一次密码 → 有效会话被静默销毁 | 新增「401 细分」表，区分 `isAuthError`（分类）与 `shouldTeardownSession`（仅 40101/40103） | `03 §前端处理约定` |

> **I1 的教训**：契约写了「策略 A」，但没写**谁持有 key、失败是否缓存、TTL 多久**，导致前后端各自理解为「拦截器生成」和「以后再说」，两边都没生效。
> **I2 的教训**：`05 §1` 的死代码 `code/100 === 4` 让销毁逻辑**从未执行**，修复死代码反而激活了隐藏的语义错误——「修 bug 会激活休眠的 bug」。

**v1.4.0 详细修正**（交接前回归时发现，属**真实时序缺陷**而非笔误）：

| # | 问题 | 修正 | 文件 |
| --- | --- | --- | --- |
| **H1** | **`/api/health` 在演示数据种完之前就返回 200**：Spring Boot 先起 Tomcat 后跑 `CommandLineRunner`，中间约 0.9 秒窗口内端口已接受请求但 `demo` 账号还不存在，登录得到 `40102`。导致 `verify-login.ps1` 偶发「10 项挂 7 项」的**假故障**；云平台冷启动时评委也可能撞上 | `HealthController` 增加 `StartupReadiness` 闩锁：未就绪返回 **HTTP 503 + `status:"starting"`**，就绪后 200 + `"ok"`。`DemoDataSeeder` 显式 `HIGHEST_PRECEDENCE`，闩锁 `LOWEST_PRECEDENCE`，保证顺序 | `02 §I` |

> **H1 的教训**：「启动完成」不等于「可以服务」。健康检查若只反映进程存活，就会对探针说谎；
> 谎言被自动重试逻辑掩盖时表现为随机失败，排查成本远高于直接返回 503。
>
> 契约影响：调用方（前端、部署探针、验证脚本）**必须**把 503 当作「稍后重试」而非错误。

**v1.5.0 变更**（2026-12-03，用户提供交互原型后由 lead 主导）：

| # | 变更 | 影响面 |
| --- | --- | --- |
| **U1** | **P3 前端 UI 正式解冻**。用户提供 `前端设计/MenuLoop.html`（149 屏交互原型），一次性回答了 §4.2 三个阻塞问题 | 交接记录 §4.2 作废；前端可动 `index.html` / `views/` / CSS |
| **U2** | 新增 [`12-UI实现规格-原型对齐.md`](12-UI实现规格-原型对齐.md)：设计 token、字体、Shell、11 个基础组件、13 路由↔原型屏映射 | 前端全部页面 |
| **U3** | 新增 [`13-接口补全清单.md`](13-接口补全清单.md)：15 已实现 / 48 待实现，逐条归属 | 后端全部模块 |
| **U4** | 新增 [`14-并行开发与集成规程.md`](14-并行开发与集成规程.md)：目录归属、共享衔接点、集成顺序、回报格式 | 全体 agent |
| **U5** | 落地 `com.menuloop.inventory.ExpiryCalculator`（临期判定唯一实现，20 项单测） | C / D / F / B |
| **U6** | 落地 `com.menuloop.common.ScoreSerializer`（`avgScore`/`matchScore`/`rate` → JSON number，6 项单测） | E / D / H |
| **U7** | 补齐 `04 §3` 三个未定公式（`normalizeExpiringUsed` / `quicknessBonus` / `expiringUsedRatio`）与 `matchScore` 的 **百分制量纲**（×100） | D / 前端 |
| **U8** | 裁定 `04 §4` `tasteScoreOf` 的 `type` 与 `rating` 优先级（type 优先，避免同一记忆被 push 两次） | D / G |
| **U9** | 记录两个实体缺口：`Meal` 无日期（join `Menu.targetDate`）、`TasteMemory` 无反馈时间（用 `createdAt`） | D / G / 前端 |
| **U10** | **`ShoppingItem` 实体补 `manual` / `note`，`Allocation` 补 `expiryDate`**（backend-F 发现，F07 联动无法工作） | F |
| **U11** | 新增 [`15-测试有效性守则.md`](15-测试有效性守则.md)：**`VoteScoringTest` 的 #6/#7/#8 是假绿色**（测的是测试自己的副本，从未调用生产类）；`04 §16` 的 14 条断言真实只有 2 条成立 | 全体 |
| **U12** | **登录/注册改为 Email 主标识**（用户裁定「按原型用 Email，我来改后端」）。后端已实现并**实测通过**：`email` 与 `username` 双通道并存、大小写不敏感、`40102` 不区分账号是否存在。注册时 `username` 变为可选（由邮箱自动生成）。见 `02 §A` | A / 前端 |
| **U13** | 记录**密码长度前端 8 / 后端 6** 的有意不一致，以及 `Forgot password?` 无后端接口但保留链接的处理约定。见 `03`「密码长度」与「Forgot password」 | 前端 |
| **U14** | 库存全部写操作（含 `POST /api/inventory`）确认为 **ADMIN only**，修补原契约只给 PUT/DELETE 标权限的遗漏 | C |

> **U5 / U6 的动机**：两者都属「复制粘贴会静默出错」的逻辑。
> `ExpiryCalculator` 若被 4 个模块各写一遍，只需一处把 `<=` 写成 `<`，
> 就会让「某天之后推荐突然少一道菜」——不抛异常、不报错。
> `ScoreSerializer` 若不落地，`avgScore` 会被全局规则变成字符串，
> 前端表格出现 `"10.00" < "9.00"`，评分最高的菜排到最后。
>
> **U1 的裁定依据见 `12` §0**：原型是手写 CSS + token，无任何组件库痕迹，
> 且已用 `@media(max-width:690px)` 实现「移动底部 Tab / 桌面侧边栏」双形态。
> 因此「纯自定义 + 响应式双形态」不是新决策，而是**原型已经做完的决策**。

**v1.6.0 变更**（2026-12-03，模块 B 实现前审查，用户裁定）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **B-a** | `currentMenu` 与 `§F /menus/current` 是同一对象却两套字段名（`menuId`/`date`/`recipes[].name` vs `id`/`targetDate`/`meals[].recipeName`） | **统一为 §F 的 `menu` 形状**，前端一套类型，UI03→UI08 免转换 | `02 §B` |
| **B-b** | `dashboard` 缺 `serverTime`，但 `05 §4` 要求服务器时间为倒计时唯一基准、`12 §7` 禁止本地时钟 | **补顶层 `serverTime`**，与 `/decisions/{id}/progress` 同口径 | `02 §B` |
| **B-c** | `expiringIngredients` 示例只有 `NEAR_EXPIRY`，导致 A07 种下的 `EXPIRED` 批次在首页不可见，评委误判种子数据未生效 | **纳入 `EXPIRED` 并排最前**（`EXPIRED` 优先 → `remainingDays` 升序），上限 5 条 | `02 §B` |
| **B-d** | `pendingVote` 一句话里写了互斥的两件事（「未投票才是对象」+「`voted` 是成员状态」）。按字面实现则 `voted` 恒 false，「已投票等待他人」态（原型 36/37 屏）**永远不可达** | **有未截止 `VOTING` 周期就输出对象**，`voted` 反映真实状态。文案由前端按 `voted` 切换 | `02 §B.2` |
| **B-e** | `todo` 三项只写了字段名，没写**按人还是按家庭**、**算不算已截止周期**。三处歧义都会让角标与实际状态不符 | 见 `02 §B.1` 口径表。`pendingFeedbacks` 定为**家庭级**；若需「我的待评」应新增字段而非改语义 | `02 §B.1` |
| **B-f** | `12 §3.1` 写侧边栏"左边框"，原型实为 `border-right`。侧边栏在左侧，左边框会画到窗口外缘，两栏之间反而没有分隔线 | **按原型改为右边框**；同表 navitem `43px` 与「触控 ≥44px」的 1px 冲突一并裁定取 44px | `12 §3.1` |

> **同时裁定：模块 B 的前端范围包含 App Shell。** 契约 `14 §1` 原把 `components/**` 划给 FE-0，
> 但 FE-0 停在半路（`components/` 仍是 5 个空目录），而 UI03 的 B04 快捷操作与后续 9 个页面
> **全部依赖 5 入口导航**。继续等 FE-0 会让「五入口导航」验收项一直不达标，
> 因此用户裁定**Shell 随模块 B 一起交付**，`components/**` 归属改为「FE-0 或 B，先到先得」。

**v1.7.0 变更**（2026-12-04，模块 C 实现前审查，用户裁定）：

| # | 事项 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **C-a** | C08 语音转文字 / C09 自然语言解析是 P1，`AI_ENABLED` 默认 `false`，项目无 AI 包或 key | **降级 stub**：AI 关闭时返回 `42201`，前端降级手动录入。API 形状照契约实现，只是能力不可用。不接真实 LLM，保证演示稳定 | `02 §C` / `11` |
| **C-b** | C06 的「采购入库 / 餐食完成扣减」属 F 的 HTTP 端点，但 `14 §1` 禁止 F 改 `inventory/**` | **C 提供内部能力**：`InventoryService.replenish()` / `deductFifo()`（FIFO、幂等、EXPIRED 排除）+ 单测。F 落地时直接调用，不回头改 inventory 包 | `02 §C` |
| **C-c** | UI04 的 Voice / Natural-language 两个 P1 入口，`12 §5` 说 P0 不实现 | **显示 disabled + tooltip** `AI feature unavailable, use manual mode`（符合 `05 §5` 的 422xx 展示与 I11）。不隐藏，让评委看到 P1 痕迹 | `12 §5` |

**v1.11.0 变更**（2026-12-04，模块 G 实现前审查，用户裁定）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **G-a** | G08「修改或**解除**评价」无可执行语义：只有 PUT，示例是改成 OKAY（不是解除），实体 `rating` 不允许 null | 新增 **`DELETE /feedback/{id}`** 做真正解除（幂等，重复返回 `{ok:true}`）；PUT 的 `reason:null` 只是清空原因 | `02 §G` |
| **G-b** | 反馈如何变成口味记忆**从未定义**：种子器同时写两张表只是测试数据，不是用户路径 → 验收 #13 只能靠种子过关 | POST/PUT/DELETE **自动维护派生 `TEMPORARY_DISLIKE`**（14 天，理由 `TIRED_OF_IT`）；普通差评不派生；绝不覆盖手动记忆 | `04 §19.1` |
| **G-c** | G02「枚举+自定义文本」的 `note`（原型 52 屏 Note 输入框）在 `02 §G` 契约里完全缺失 → 用户填了被静默丢弃 | 补进请求/响应全链路透传，落 `Feedback.note` 已有列，**不改实体** | `02 §G` |
| **G-d** | G10 AI 总结**没有 AI 客户端**（项目只有 `menuloop.ai.enabled` 开关） | AI 关闭（默认）→ 服务端**直接返回规则统计文本 200**（`source:"RULES"`），不抛 42201；开启但无客户端 → 42201。无数据用固定文案不虚构 | `04 §19.3` |
| **G-e** | `GET /feedback/member/{memberId}` 可传任意 ID，谁能读未定义 | **本人或 ADMIN**；他人 `40301`。家庭透明查看走聚合的 `/family/preferences`（不含个人明细） | `02 §G` |
| **G-f** | 「长期不喜欢」两套模型冲突：A06 食材级 `longTermAvoids` vs `TasteMemory.LONG_TERM_DISLIKE`（菜品级、无创建入口） | **统一为食材级，走 A06**；G 不新增菜品级长期偏好端点；菜品级临时降权仍由反馈派生 | `04 §19.1` |
| **G-g** | 前端 `api/feedback.js`/`stores/feedback.js` 与 mock 仍写着「member 历史没有 feedbackId」的过期 GAP 注释（v1.2 G1 已修） | 删除过期注释；mock 补 `feedbackId`/`mealId`；字段名统一 `feedbackId` | `02 §G` |
| **G-h** | `02 §G` 的 `POST/PUT` 响应用 `id`，`GET /member` 用 `feedbackId` —— 两份形状不一致 | 统一 `feedbackId`；`hints[]` 补 `memberName`（服务端批量取，禁 N+1）；`visualization`/`taste-summary` 补响应体 | `02 §G` |
| **G-i** | 我在写审计脚本时发现：原型 54 屏 *Taking a break → Until Dec 15* 需要 `activeUntil`，但**没有任何端点返回它** —— UI12 做不出那一屏 | `/feedback/family/preferences` 追加 `takingABreak[]`（读 `TasteMemory` 当前生效的 TEMPORARY_DISLIKE，`until=activeUntil`，前端不得自己算 14 天） | `02 §G` / `04 §19.2` |

> **G-b 是本轮最关键的一条**：它把「提交差评」与「推荐变化」真正连起来。
> 没有它，验收项 #13 只能靠种子数据演示，用户真实操作后系统行为与文档不符。

**v1.10.0 变更**（2026-12-04，模块 F 实现前审查，用户裁定）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **F-a** | UI08 路由是 `/menu/detail/:menuId`，但只有无参 `GET /api/menus/current`。用户从历史菜单进 `menus/mn_OLD` 只会看到「当前菜单」，**页面内容与 URL 不符且无提示** | 补 `GET /api/menus/{menuId}`（MINOR） | `02 §F` |
| **F-b** | `04 §11` 的 `completeMeal` 只写「拿到 `consumptions` 之后怎么扣」，**从未定义它从哪来**；原型 50/123 屏的一键 Log dinner 是预填后直接提交 | 省略/空数组 → 按菜品配方用量推导，**不乘 `expectedDiners`**；推导结果回显在响应的 `consumptions` | `04 §11.1` |
| **F-c** | `04 §13` 写 `default(now + shelfLife)`，但 `Ingredient` **没有保质期字段**且域模型已冻结；原型 47 屏也只填数量 | `expiryDate` 可选，缺省 `today + 7`；**不加列**；实际到期日必须回传 | `04 §13.1` |
| **F-d** | F07 `menu-changed` **没有上游触发源**——系统里没有任何接口能修改已 `confirm` 的菜单，它不是「可能没被调用」而是「不可能被调用」 | 重定义为**对账 refresh**：按当前菜单+当前库存重算，只收敛 `PENDING` 项；返回 `changed{updated,added,cancelled,untouched}`。不重跑 D05/E07（对账不新增菜品） | `04 §14` |
| **F-e** | F09 要求「consumed quantity、**成本**等」，但 `Ingredient`/`Batch`/`MealConsumption` **都没有价格字段** | F09 只返回消耗量 + 执行状态，**去掉成本** | `02 §F` |
| **F-f** | `Menu` 无 status 列（已冻结），F09 的「已完成/已取消菜单」无处可查 | 新增派生枚举 `menuStatus`：`PENDING`/`IN_PROGRESS`/`COMPLETED`/`CANCELLED`/`PARTIAL`，**不落库**。`PARTIAL` 与 `IN_PROGRESS` 不可合并（前者无待办，后者有待办） | `04 §17` / `01 §2.11` |
| **F-g** | `POST /shopping-lists/generate` 返回扁平 `{listId,items}`，`GET` 返回嵌套 `{list:{items,groupedByCategory}}`（前端记 gap S3） | 给 `generate` 补 `groupedByCategory` + `menuId`，**保留扁平外壳**（嵌套化会破坏已交付的 store 归一化）；同 `menuId` generate **幂等复用**同一份清单 | `02 §F` |
| **F-h** | `GET /api/shopping-lists` 无参数，F11 多日菜单下无法指定「哪一份」 | 加可选 `?menuId=`，缺省取最新 | `02 §F` |
| **F-i** | **真实缺陷**：`replenish`/`deductFifo` 的内层幂等快照是 `REQUIRES_NEW`（独立提交），F 的外层业务事务回滚后**快照已落库** → 同 key 重试命中快照 → 返回「已扣减」但库存没动，**静默坏库存**。`complete` 表现为：食材 A 扣成功、食材 B 不足 `40905` 全回滚、重试后餐食 `COMPLETED` 而库存一份没扣 | F 调用这两个内部能力**一律传 `idemKey = null`**；防重由外层 `OP_PURCHASE_ITEM`/`OP_MEAL_COMPLETE` + 状态机闸门保证（同事务，无错位） | `04 §13.2` |
| **F-j** | `Meal` 有**三份不一致的对外形状**：`01 §2.10` 有 `menuId`+`assigneeId`；B 的 `MealView` 两个都没有；E 的只有 `assigneeId`。而 B-a 要求「首页与 §F 同构、前端只有一套类型」，三份形状使该裁定落空 | 统一为 `01 §2.10` 那一份；B/E 的 DTO 差异记入 `13 §4 #6/#7`（改跨模块 DTO 不在 F 范围） | `01 §2.10` |
| **F-k** | `40931` 文案 `Meal already completed` 被 `cancel` 复用 → 取消已取消的餐食会提示「已完成」 | 码值不变，`cancel` 侧 message 覆盖为 `Meal already finished`；前端仍只看 `code` | `02 §F` |
| **F-l** | `02 §F` 示例写 `"date"`，与同文件 B-a「统一用 `targetDate`」冲突 | 以 `targetDate` 为准；`requiredIngredients` 补 `ingredientName` | `02 §F` |
| **F-m** | **真实缺陷**：`04 §10` 伪代码把 `batch.remaining`（**批次自己的单位**，可能是 `kg`）与 `need`（**已换算到基准单位** `g`）直接 `MIN` 比较，且 `pool` 只按 `ingredientId` 过滤、**不按维度** | ① 抵扣前先筛同维度；② 批次量先 `× toBaseFactor` 再比大小；③ `allocations[].quantity` 统一用基准单位；④ `expiryDate` 进快照。见 `04 §10.1` | `04 §10.1` |
| **F-n** | **真实缺陷**：`deductFifo()` 返回的 `BatchView.quantity` 是**扣减后剩余量**，没有 `deducted` 字段，但 F08 的响应与 `MealConsumption.batchBreakdown` 都需要逐批扣减量 —— **F 根本拿不到这个数** | 扣减**前**在同一事务内对可用批次取量快照，与返回值做差。F 一次都不决定扣哪批，不复刻 FIFO；且必须同一事务，否则并发下差值为负 | `04 §13.3` |
| **F-o** | `02 §F` 的 12 个端点**没有一个标了 ADMIN**，而 `§C`/`§E` 的写端点都标了 —— 是漏标还是有意？需求 F08 原文写「管理员/负责人」 | **有意，全部不加 ADMIN**（用户裁定）。「负责人」= 认领人（F10），而认领全家可做；若 `complete` 限 ADMIN，成员认领了任务却完不成，P0 主链路断。原型 47/48/49 屏对所有成员可见 | `02 §F` |
| **F-p** | **同一个量纲错误在 `04 §10` 与 `§11` 各出现一次**：`§11` 的 `MIN(batch.quantity, remaining)` 与 §10 是同一个坑（批次单位 vs 调用方单位不同）。修 §10 时只盯着「采购量」，没意识到「扣减量」也会算错 | `§11.2` 记录缺陷与正确修法（属 C，F 未改）+ F 侧的 `alignToStockUnit` 临时对齐；同维度单位混存时抛 `40933` 而非猜。已记入 `13 §4 #11` 作为债务 | `04 §11.2` |

> **F-p 的方法论教训**：发现一个量纲 bug 后，**必须在全仓库搜同一模式的所有落点**。
> §10 与 §11 读起来是不同算法，却共用同一个未言明的假设（「数量可以直接比较」）。

> **F-i 是本轮最有价值的一条**：它不是文档笔误，而是会在演示中表现为
> 「点了完成、提示成功、冰箱没变」的静默数据损坏，且只有**部分失败后重试**才触发。
> 单看任一层代码都是对的，错在两层幂等的**事务边界不匹配**。

**v1.9.0 变更**（2026-12-04，模块 E 实现前审查，用户裁定）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **E-a** | E01 创建周期未定义「已有进行中周期」与候选集可变性 | 已有非终态周期 → `40911`；`deadline` 早于当前 → `40007`；**候选集创建后只读** | `02 §E` |
| **E-b** | E08 结算「定时任务或懒结算」未选型 | **懒结算**：`progress`/`results` 查询时就地结算；显式 `settle` 保留且幂等。门槛不足 `40903` 先于 `40904` 判定 | `02 §E` / `04 §9` |
| **E-c** | E09 `confirm` 的 `recipeIds` 省略行为与 `expectedDiners` 未定 | 省略时取 `suggestMenu`；`expectedDiners = memberIds.size()`；重复 confirm 幂等返回同一 menu | `02 §E` |
| **E-d** | E10 `restart` 新周期内容与投票是否复制未定 | 复制候选/成员/日期/餐次，`deadline` 重置为 `now + 原时长`；**投票不复制**，原记录保留供 H03 | `02 §E` |
| **E-e** | `requiredParticipants` 若只输出 `ceil(memberCount/2)` 会与 `quorumMet` 自相矛盾（1 人家庭显示"需要 1 人"但实际要 2 人） | 钉死 `requiredParticipants = max(2, ceil(memberCount/2))`，与 `quorumMet` 同源 | `01 §2.8` |
| **E-f** | `04 §9` 的 `neededCount` 从未定义来源 | 钉死 `neededCount = min(items.size, max(1, memberCount))`，与 D 的 `n` 口径一致 | `04 §9` |
| **E-g** | **E-b 与 `04 §9` 自相矛盾**：懒结算若在门槛不足时抛 `40903`，截止瞬间打开投票页会变错误页，而「谁还没投票」只能在 `progress` 看到——一过点就关掉唯一出路 | 读/写路径分离：`GET` 懒结算**门槛不足/候选全排除时不抛错、不改状态**，照常返回 `quorumMet:false`；`POST /settle` 仍严格抛 `40903`/`40904`。见 `04 §9.1` | `04 §9.1` / `02 §E` |
| **E-h** | `publish`/`restart` 在不可迁移状态下的错误码未定义 | 都复用 **`40904`** 并在 `message` 写明原因；**不新增错误码**（14 §2.1 红线）。`restart` 对 `CONFIRMED` 同样 `40904`（`01 §3` 禁止回退） | `02 §E` |
| **E-i** | 投票者不在 `cycle.memberIds` 里时用什么码；软否决「不喜欢」无对应枚举 | 非参与者 → **`40301`**（与跨家庭同码，避免枚举）；`HARD` 票仅限真有过敏/忌口的成员，否则 `40001`；软否决 `reason` 允许 `TIRED_OF_IT` / `OTHER` | `02 §E` |

> **E 的额外硬要求（来自 `15` §4）**：`VoteScoringTest` 的 `quorumMet()` / `classify()` 是
> **测试内副本**，从未调用生产类。E 必须新建 `ConsensusEngine` 并把这两条改为真实 import，
> 删除副本。契约 `04 §16` 的 #6/#7/#8 只有在这次重写后才算真正成立。

**v1.8.0 变更**（2026-12-04，模块 D 实现前审查，用户裁定）：

| # | 问题 | 裁定 | 文件 |
| --- | --- | --- | --- |
| **D-a** | `POST/PUT /api/recipes` 请求体缺 `imageUrl`/`cookingMinutes`，但 QUICK 场景强依赖后者 | 补两个**可选**字段，缺省 `cookingMinutes=null`；预置菜禁止编辑 → `40301` | `02 §D` |
| **D-b** | `PUT /recommendations/candidates` 注释说「被剔除的进 excluded」但无字段结构 | 补 `excluded:[{recipeId,reason}]`；最终候选为空 → `40904` | `02 §D` |
| **D-c** | `04 §4` `tasteScoreOf` 旧伪代码与 `§3.2` v1.5 裁定冲突 | `§4` 作废；唯一权威 `§3.2`（type 优先） | `04 §3` |
| **D-d** | `GATHERING` 场景无加权公式 | 默认**无加权**（仅 warn 日志） | `04 §3` |
| **D-e** | `n=clamp(ceil(mealSizeEstimate),3,8)` 的 `mealSizeEstimate` 无定义 | 钉死为 `memberIds.size` | `04 §3` |
| **D-f** | D09/D10 AI 失败码 `42201` vs `42202` 边界不清 | D 模块按 `04 §15` 统一 `42201` | `04 §15` |
| **D-g** | UI05 归属冲突（AGENTS.md=FE-2 / `14 §6`=FE-1） | lead 统一实现 | `AGENTS.md` |
| **D-h** | 前端断点冲突（05 §10=768px / 12+原型=690px） | UI05 按 `12` 的 690px | `12 §3.1` |

**v1.4.0 附：`backend/pom.xml` 回归修复**（非契约项，但交接时必须记录）
提交 `f1ceebd` 里 `backend/pom.xml` 曾显式钉住两个 Boot 4 / Spring 7 版本：

```xml
<dependency><groupId>org.springframework</groupId><artifactId>spring-webmvc</artifactId><version>7.1.0</version></dependency>
<dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot</artifactId><version>4.2.0</version></dependency>
```

它们覆盖了 starter 带来的 `spring-webmvc 6.1.14` / `spring-boot 3.3.5`，导致 **Spring Boot 3.3.5 启动即崩**：

```
java.lang.NoSuchFieldError: ESCAPE_CHARACTER
  at PropertySourcesPlaceholdersResolver.<init>(...:42)
```

**症状具有强欺骗性**：32 个纯 POJO 单测（`VoteScoringTest` / `ExpiryAndMemoryTest`）照常通过，
只有 10 个 `@SpringBootTest` 上下文测试全 ERROR；`mvn test` 报的是 `Failed to load ApplicationContext`，
容易误判成 Mockito/沙箱问题。**已移除，版本交回 `spring-boot-starter-parent` 统一管理。**

## 文件索引

| 文件 | 内容 | 主要读者 |
| --- | --- | --- |
| [01-领域模型与枚举.md](01-领域模型与枚举.md) | 实体、字段、**全部枚举值**、状态机 | 双方 |
| [02-REST-API契约.md](02-REST-API契约.md) | 每个接口的**请求/响应 JSON 契约** | 双方 |
| [03-错误码与校验契约.md](03-错误码与校验契约.md) | 错误码表、HTTP 映射、校验规则 | 双方 |
| [04-业务算法契约.md](04-业务算法契约.md) | 投票/共识/采购/库存的**可执行伪代码** | 后端为主 |
| [05-前端接口适配层.md](05-前端接口适配层.md) | api 模块、Pinia store 字段映射 | 前端为主 |
| [06-现有代码现状与契约对齐.md](06-现有代码现状与契约对齐.md) | **实测脚手架实况 + 5 点校正** | **双方必读（先读这个）** |
| [07-部署方案决策-ADR.md](07-部署方案决策-ADR.md) | 单 JAR vs Vercel、上线前置条件、iOS 适配清单 | 双方 + 部署 |
| [08-后端部署实施手册.md](08-后端部署实施手册.md) | **构建实测 + 4 处必改 + Dockerfile + 验收清单** | 双方 + 部署 |
| [09-数据库架构-Neon方案A.md](09-数据库架构-Neon方案A.md) | **本地 H2 / 生产 Neon 双 profile + 已验证的代码结构** | **双方必读** |
| [10-JDK环境配置.md](10-JDK环境配置.md) | **JDK 17 安装与验证（已解决 major version 69 问题）** | backend + 部署 |
| [11-开发阶段与范围控制.md](11-开发阶段与范围控制.md) | **各 agent 当前范围边界，防越界实现** | **双方必读** |
| [12-UI实现规格-原型对齐.md](12-UI实现规格-原型对齐.md) | **设计 token、Shell、11 个组件、13 路由↔原型屏**（v1.5.0 新增） | **前端必读，后端了解** |
| [13-接口补全清单.md](13-接口补全清单.md) | **15 已实现 / 48 待实现，逐条归属**（v1.5.0 新增） | **后端必读** |
| [14-并行开发与集成规程.md](14-并行开发与集成规程.md) | **目录归属、共享衔接点、集成顺序、回报格式**（v1.5.0 新增） | **双方必读** |

> ⚠️ **先读 `06`**：仓库已有 H2 + 8088 端口 + 前后端一体打包的脚手架，与 `04-技术方案/` 的理想化描述有差异，以 `06` 为准。
>
> ⚠️ **v1.5.0 起再加一条**：**动手前先读 `11` 和 `14`**。
> `11` 说明你的范围边界，`14` 说明哪些文件你不能碰、哪些共享类是必须注入而不是自己写的。
> 越界修改别人的模块会绕过别人的测试，是这一阶段最大的返工来源。

## 铁律（违反即返工）

1. **枚举值以 `01-领域模型与枚举.md` 为准**，前后端不得各自发明字符串字面量（尤其 `WANT`/`OKAY`/`NO`、`ADMIN`/`MEMBER`、状态机值）。
2. **响应信封固定**为 `{ code, message, data }`；HTTP 状态码与 `code` 的对应见 `03`。
3. **`familyId` 由服务端从 token 解析**，前端一律不得传 `familyId` 作为查询/写入参数。
4. **所有计算在服务端完成**：前端不得自行计分、判定共识、计算采购量、判断临期。
5. **金额/数量用字符串或整数最小单位**传输，禁止 `float` 往返（避免 `0.1+0.2` 事故）；统一 `BigDecimal` ↔ `string`。
6. **接口变更必须双写**：先更新本目录，再同步前后端。
7. **AI 接口一律可失败**：前端必须处理 `42201` 并降级到手动/规则路径，后端不得让 AI 阻塞 P0 链路。

## 一份最小可跑通的核心链路

```
POST /api/auth/login                      → token + familyId + role
GET  /api/inventory/expiring              → 临期批次（C05/B02）
POST /api/recommendations/generate        → 3–8 道候选 + 理由（D02–D06）
POST /api/decisions                       → 创建周期（E01）
POST /api/decisions/{id}/publish          → 发布投票（E02）
POST /api/decisions/{id}/votes            → 投票（E03）
GET  /api/decisions/{id}/results          → 共识统计（E07）
POST /api/decisions/{id}/confirm          → 管理员确认（E09）
POST /api/shopping-lists/generate         → 采购清单（F02–F04）
POST /api/shopping-lists/items/{id}/purchase → 入库（F06）
POST /api/meals/{id}/complete             → 完成 + 扣库存（F08）
POST /api/feedback                        → 评价（G01）
```
