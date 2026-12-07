# MenuLoop

**家庭菜单决策系统** —— Spring Boot 3.3.5（Java 17）+ Vue 3。
[ILMUcode: Jom Bina Hackathon](https://hackathon.ilmu.ai/competitions/2)（YTL AI Labs）。

> English version: [README.md](README.md)

MenuLoop 只回答一个家庭每天都在问的问题：**这周吃什么，而且每个人都同意吗？**
它把现有库存、菜品库和每位成员的口味合成为一张周菜单，再用结构化投票解决分歧，而不是靠争论。

---

## 目录

1. [项目是什么](#1-项目是什么)
2. [仓库结构](#2-仓库结构)
3. [文件与目录说明](#3-文件与目录说明)
4. [变量、编码与单位](#4-变量编码与单位)
5. [代码与软件：如何跑起来](#5-代码与软件如何跑起来)
6. [访问信息](#6-访问信息)
7. [测试与这些数字的含义](#7-测试与这些数字的含义)
8. [约定与延伸阅读](#8-约定与延伸阅读)

---

## 1. 项目是什么

### 要解决的问题

三到六个人的家庭，一个厨房，一周七顿晚饭。难的不是做饭，是**决定吃什么**。
得有人记得冰箱里还剩什么、谁不吃哪样、哪道菜刚做过不该重复，然后让所有人都接受这个结论。

### 软件提供的能力

| 能力 | 实际表现 |
| --- | --- |
| **库存管理** | 按批次记录数量、单位、存放位置与保质期。先进先出扣减，东西不会悄悄坏在冰箱里 |
| **菜品库** | 只收真正做过的菜；另可搜索在线菜谱（TheMealDB），离线时静默降级 |
| **智能推荐** | 综合现有库存、口味记忆、近期重复与硬性忌口，为候选菜打分 |
| **共识投票** | 家庭内意见不一致时，限时投票裁决；安全否决（过敏）优先于多数意见 |
| **周菜单** | 7 × 3 网格（早/午/晚），可翻周，每格挂菜单或进行中的投票 |
| **采购清单** | 汇总已确认菜单的需求，抵掉现有库存，每样食材一行 |
| **口味记忆** | 餐后评价沉淀为长期偏好；反复「不想再做」会升级为避开项 |
| **家庭统计** | 食材利用率、偏好洞察、浪费指标 |

### 刻意设定的边界（是设计选择，不是功能缺失）

- **一个用户只属于一个家庭。** `familyId` 只来自会话 token，从不接受请求体传入。
- **无实时协同。** 靠轮询与手动刷新，没有 WebSocket 层。
- **AI 默认关闭且不阻塞主链路。** `AI_ENABLED=false`。AI 不可用时接口返回 `42201`，
  前端降级；AI 永不坐在关键路径上。
- **所有业务计算在服务端。** 客户端只负责渲染，不计算分数、配给或共识结果。

### 实际规模

| 指标 | 数量 |
| --- | --- |
| REST 接口 | 72 个 |
| 数据库表 | 18 张 |
| 后端源码 | 主代码 147 文件约 1.48 万行；测试 28 文件约 0.79 万行 |
| 前端源码 | 59 文件约 2.50 万行 |
| 页面路由 | 17 个 |
| 契约文档 | 16 份 |

---

## 2. 仓库结构

```
menuloop/
├── backend/                  Spring Boot 应用（Java 17，Maven）
│   ├── src/main/java/com/menuloop/
│   │   ├── auth/ family/ user/      账号、家庭、成员关系
│   │   ├── inventory/               食材库存、批次、保质期
│   │   ├── recipe/ recommend/       菜品库、评分引擎
│   │   ├── decision/ vote/          投票、门槛、结算
│   │   ├── execution/ shopping/     菜单确认、用餐记录、采购
│   │   ├── feedback/ taste/         评价、派生的偏好
│   │   ├── stats/                   家庭统计
│   │   ├── home/                    首页聚合
│   │   ├── common/ security/ config/  共享：错误码、JWT、CORS、JSON
│   │   ├── domain/                  JPA 实体与枚举
│   │   ├── dto/                     请求与响应 record
│   │   └── repository/              Spring Data 接口
│   ├── src/main/resources/application.yml     （profile：default / neondb / prod）
│   └── src/test/java/                         28 个测试类，296 个用例
├── frontend/                 Vue 3 单页应用（Vite）
│   ├── src/views/            17 个页面级组件
│   ├── src/components/       AppShell（外壳）、AppNavItem、AppIcon
│   ├── src/api/              按后端领域拆分 + HTTP 客户端
│   ├── src/stores/           Pinia：auth、family
│   ├── src/i18n/en.js        全部面向用户的文案（唯一语言包）
│   ├── src/assets/styles/    tokens.css + 各页样式
│   └── src/router/index.js   路由表与导航守卫
├── hackathon background/     需求文档与契约（见下）
│   └── 项目需求/
│       ├── 00-原始需求/       V5.0 原始功能需求表（75 条）
│       ├── 01-后端需求-SpringBoot/   按模块拆分的后端规格（A–I）
│       ├── 02-前端需求-Vue/   页面、路由、交互规格
│       ├── 03-业务规则与验收/ 业务规则与验收标准
│       ├── 04-技术方案/       技术栈、架构、数据模型、接口设计
│       ├── contracts/       01–15，具有约束力的接口契约
│       └── 交接记录.md       逐模块的交付记录
├── .prototype/               149 屏 HTML 原型（仅供参照，不参与构建）
├── README.md                 英文版
└── README.zh-CN.md           本文件（中文）
```

---

## 3. 文件与目录说明

### 3.1 后端 —— 某个行为在哪里

| 路径 | 职责 | 说明 |
| --- | --- | --- |
| `common/ErrorCode.java` | 38 个错误码及其号段 | 400xx 参数、401xx 认证、403xx 权限、404xx 不存在、409xx 冲突、422xx 无法处理、429xx 限流 |
| `common/ApiResponse.java` | 统一信封 `{code, message, data}` | 所有接口（含错误）都返回此结构 |
| `common/EmailNormalizer.java` | 「同一个信箱」的唯一判定 | 大小写、`+tag`、域名末尾点。注册、登录、重置密码与两处实体写入共用 |
| `common/ScoreSerializer.java` | 评分输出为 JSON number，数量输出为字符串 | 弄反会让前端排序静默出错 |
| `domain/model/` | 18 个 JPA 实体 | `ddl-auto: update`，无迁移工具 |
| `domain/enums/` | 19 个枚举 | 名称已被契约冻结 |
| `security/` | JWT 签发与校验、请求过滤器、`CurrentUserContext` | `familyId` 只从 token 读取 |
| `inventory/ExpiryCalculator.java` | 保质期比较的唯一实现 | 重复实现会造成静默差一错误 |
| `inventory/InventoryService.java` | `replenish()` / `deductFifo()` | 库存变动的唯一入口 |
| `config/` | CORS、Jackson 等装配 | — |

### 3.2 前端 —— 某个页面在哪里

| 路径 | 页面 | 对应后端领域 |
| --- | --- | --- |
| `views/LoginView.vue` | `/login` —— 登录、注册、忘记密码 | auth |
| `views/FamilySetupView.vue` | `/setup` —— 创建或加入家庭 | family |
| `views/HomeView.vue` | `/` —— 仪表盘 | home |
| `views/FridgeView.vue` | `/fridge` —— 食材库存 | inventory |
| `views/WeekView.vue` | `/menu/recommend` ——「本周」7 × 3 网格、菜品库 | execution、recipe |
| `views/RecommendView.vue` | `/menu/plan` —— 推荐流程 D01–D10 | recommend |
| `views/DishLibraryView.vue` | `/menu/library` —— 做过的菜 + 在线菜谱 | recipe |
| `views/VoteView.vue` | `/menu/vote/:decisionId` —— 投票页 | vote |
| `views/ResultView.vue` | `/menu/result/:decisionId` —— 共识结果 | decision |
| `views/MenuDetailView.vue` | `/menu/detail/:menuId` —— 已确认菜单、认领下厨 | execution |
| `views/FeedbackView.vue` | `/menu/feedback/:mealId` —— 餐后评价 | feedback |
| `views/ShoppingView.vue` | `/shopping` —— 采购清单与入库 | shopping |
| `views/FamilyView.vue` | `/family` —— 家庭、成员、邀请码 | family |
| `views/TasteMemoryView.vue` | `/family/taste` —— 口味记忆 | taste |
| `views/DietaryPreferencesView.vue` | `/family/dietary` —— 忌口编辑 | user |
| `views/StatsView.vue` | `/family/stats` —— 家庭统计 | stats |
| `views/SettingsView.vue` | `/settings` —— 家庭名、用户名、头像、密码 | settings |

### 3.3 文档

| 路径 | 内容 |
| --- | --- |
| `hackathon background/比赛要求.md` | 比赛规则、时间线、提交要求 |
| `hackathon background/competition.json` | 赛事接口原始返回（公开元信息；预签名链接已过期） |
| `hackathon background/terms-conditions.pdf` | 官方条款原文 |
| `hackathon background/项目需求/00-原始需求/` | 本项目的 75 条功能需求表 |
| `hackathon background/项目需求/contracts/01-15` | **有约束力的契约。** 改接口必须先改契约 |
| `hackathon background/项目需求/交接记录.md` | 交付记录：每个模块做了什么、验证了什么、否决了什么 |

> 1.96 MB 的单文件原型 `前端设计/MenuLoop.html` **没有入库**。它的设计决定已逐条转录进
> `contracts/12-UI实现规格-原型对齐.md`（尺寸、断点、组件清单），因此不丢失信息。
> `.prototype/` 里是同样 149 屏的拆分版本。

---

## 4. 变量、编码与单位

### 4.1 标识符

| 标识 | 形态 | 示例 |
| --- | --- | --- |
| 用户 | `u_` + ULID | `u_01M93E0PWSJKG48RKNSJXAHYKD` |
| 家庭 | `f_` + ULID | `f_01M93E0P...` |
| 菜品 / 菜单 / 用餐 / 批次 / 食材 | 前缀 + ULID | `i_01J...` |
| 投票轮次 | `d_` + ULID | — |

ID 是不透明字符串。除 ULID 自身的时间序外，客户端不应解析或据此排序。

### 4.2 枚举

| 枚举 | 取值 |
| --- | --- |
| `MealType` | `BREAKFAST`、`LUNCH`、`DINNER` |
| `Role` | `ADMIN`、`MEMBER` |
| `Unit` | `G`、`KG`、`ML`、`L`、`PC`、`PACK`、`BUNCH`、`TBSP`、`TSP` —— 每个值声明所属维度（质量/体积/计数）以及到该维度基准单位的换算系数 |
| `StorageLocation` | `FRIDGE`、`FREEZER`、`ROOM_TEMP` |
| `BatchState` | `ACTIVE`、`CONSUMED`、`DISCARDED` |
| `CycleStatus` | `DRAFT`、`VOTING`、`SETTLED`、`CONFIRMED`、`RESTARTED` |
| `VoteChoice` | `WANT`（2）、`OKAY`（1）、`NO`（-1）—— 共识算法累加的权重 |
| `VetoType` | `NONE`、`HARD`、`SOFT` |
| `ConsensusLevel` | `HIGH_CONSENSUS`、`DISPUTED`、`NOT_RECOMMENDED`、`EXCLUDED_HARD` |
| `Rating` | `LOVE`、`OKAY`、`NEVER` |
| `MemoryType` | `TEMPORARY_DISLIKE`、`LONG_TERM_DISLIKE`、`PERMANENT_RESTRICTION` |
| `PurchaseState` | `PENDING`、`PURCHASED`、`CANCELLED` |
| `FeedbackReason` | `TOO_SPICY`、`TOO_SALTY`、`TIRED_OF_IT`、`HARD_TO_COOK`、`PORTION`、`OTHER` |

### 4.3 数值约定

- **十进制数量以字符串传输。** 是 `"1.5"` 而不是 `1.5` —— 数量是精确值，JSON 浮点会丢精度。
  由 `RecipeView.wire()` 保证。
- **评分以 JSON number 传输**，保留 2 位小数（`97.50`）。由 `ScoreSerializer` 保证。
  这种不对称是刻意的：客户端要对分数做算术排序，但绝不能用浮点累加数量。
- **`familyId` 永远不是请求参数。** 它在服务端从 JWT 解析。客户端传了也会被忽略，而不是被信任。
- **时间戳为带时区的 ISO-8601**（`2026-12-01T10:00:00+08:00`），不用 epoch 数字。
- **邀请码**为 6 位大写字母（演示家庭：`DEMO01`）。

### 4.4 错误码（节选）

| 号段 | 含义 | 代表 |
| --- | --- | --- |
| `400xx` | 参数非法 | `40001` 校验失败、`40002` 缺少凭据、`40003` 密码过弱 |
| `401xx` | 认证 | `40101` 无/无效 token、`40102` 凭据错误 |
| `403xx` | 权限 | `40301` 跨家庭访问、`40302` 需要管理员 |
| `404xx` | 不存在 | `40402` 邀请码无效 |
| `409xx` | 冲突 | `40903` 未达投票门槛、`40905` 库存不足、`40910` 已在该家庭 |
| `422xx` | 无法处理 | `42201` AI 不可用（前端降级） |
| `429xx` | 限流 | 验证码冷却中 |

完整表见 `contracts/03-错误码与校验契约.md`。

---

## 5. 代码与软件：如何跑起来

### 5.1 前置条件

| 要求 | 版本 / 值 | 原因 |
| --- | --- | --- |
| JDK | **17**（Temurin） | Java 21+ 会报 `Unsupported class file major version 69` |
| Maven | 3.9+ | 需在 `PATH` 中，或使用 `mvnw` wrapper（如果你的检出包含）；见 5.2 |
| Node.js | 18+ | 前端构建与开发服务器 |
| PostgreSQL | Neon（或兼容） | 无本地 H2 运行通道；H2 仅用于测试 |

### 5.2 Maven 本地仓库

如果你的环境里默认的 `~/.m2/repository/.locks` 可写，直接用 `mvn` 即可，可跳过本节。

若**不可写**（沙箱与 CI 环境常见），Maven 会报：

```
IllegalStateException: Could not open file channel for
'NamedLockKey{name='...repository/.locks/artifact~...lock'}' after 5 attempts
```

解决办法是把本地仓库指到项目目录内。该文件**不入库**（含绝对路径），请自行在仓库根目录创建：

```xml
<!-- .m2-settings.xml -->
<settings>
  <localRepository>/你本机的绝对路径/menuloop/.m2repo</localRepository>
</settings>
```

之后每条 Maven 命令都要带 `-s .m2-settings.xml`。`.m2repo/` 已被 gitignore。

IDEA 默认不读它，需在
`Settings → Build, Execution, Deployment → Build Tools → Maven → User settings file` 指过去。

### 5.3 构建与测试

```powershell
# 在仓库根目录执行
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17"   # 你的 JDK 17 路径

# 只构建并测试后端 —— 日常命令，不触发前端构建
# 若 5.2 的变通方案对你不必要，去掉 "-s .m2-settings.xml"
mvn -s .m2-settings.xml -pl backend test "-Dskip.npm=true" "-Dskip.installnodenpm=true"
```

> **为什么这两个 `-Dskip` 参数是必须的**
> `backend/pom.xml` 挂了 `frontend-maven-plugin`，默认会在 `generate-resources` 阶段跑
> `npm install` + `npm run build`。在受限环境（npm 缓存不可写，或无管道子进程权限）下会以
> `EPERM` 失败，把整个构建带崩 —— **看起来完全像是 Java 编译出错**。这两个参数让 Maven
> 跳过前端步骤。参数必须加引号：不加引号的 `-Dskip.npm=true` 会让 Maven 报
> `Unknown lifecycle phase ".npm=true"`。

### 5.4 启动后端

```powershell
$env:DB_PASSWORD = "npg_你的密码"   # Neon 密码

mvn -s .m2-settings.xml -pl backend spring-boot:run "-Dskip.npm=true" "-Dskip.installnodenpm=true"
```

健康检查：`http://localhost:8088/api/health`

不设 `DB_PASSWORD` 会因 SCRAM 认证失败而启动不了。`DATABASE_URL` 与 `DB_USER`
会回退到本项目的 Neon 默认值，也可覆盖。

### 5.5 启动前端

```powershell
# 可选：仅当默认 npm 缓存目录不可写时才需要
$env:npm_config_cache = "$(Get-Location)\.npm-cache"
Set-Location frontend
npm install
npm run dev          # http://localhost:5173，/api 已代理到 :8088
```

### 5.6 打成单个 JAR

```powershell
# 必须是仓库根目录，不能在 backend/
mvn -s .m2-settings.xml clean package "-DskipTests"
# 产物：backend/target/backend-0.0.1-SNAPSHOT.jar
```

在 `backend/` 里打包得到的 JAR **不含前端**，打开会是 Whitelabel 404。

### 5.7 环境变量

| 变量 | 默认 | 用途 |
| --- | --- | --- |
| `PORT` | `8088` | 监听端口（云平台会自动注入） |
| `DB_PASSWORD` | *无* | **必填。** Neon 密码 |
| `DATABASE_URL` | Neon pooler 连接串 | JDBC 连接串 |
| `DB_USER` | `neondb_owner` | 数据库用户 |
| `DEMO_SEED` | `true` | 启动时初始化演示家庭 |
| `AI_ENABLED` | `false` | AI 能力总开关 |
| `MENULOOP_JWT_SECRET` | *空* | ≥32 字节。**留空则每次启动随机生成，重启后旧 token 失效** |
| `MAIL_ENABLED` | `false` | 是否真的发送验证码邮件 |
| `SMTP_HOST` / `SMTP_PORT` | `localhost` / `587` | Gmail 用 `smtp.gmail.com:587` |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | *空* | Gmail 需 16 位应用专用密码，**去掉空格** |
| `SMTP_AUTH` / `SMTP_STARTTLS` / `SMTP_SSL` | `true` / `true` / `false` | 传输加密开关 |
| `MAIL_FROM` | *回退到 SMTP_USERNAME* | 发件地址 |

Profile：默认与 `neondb` 需要 `DB_PASSWORD`。`prod`
（`--spring.profiles.active=prod`）对 `DATABASE_URL` / `DB_USER` / `DB_PASSWORD`
**没有默认值**，缺失即启动失败。

---

## 6. 访问信息

### 6.1 演示账号

`DEMO_SEED=true` 时自动写入。

| 账号 | 密码 | 角色 | 显示名 |
| --- | --- | --- | --- |
| `demo` | `Demo1234` | ADMIN | — |
| `demo_member1` | `Demo1234` | MEMBER | Mia |
| `demo_member2` | `Demo1234` | MEMBER | Ken |

家庭邀请码：**`DEMO01`**

### 6.2 凭据与刻意排除在版本控制之外的内容

| 项 | 存放位置 | 是否入库 |
| --- | --- | --- |
| Neon 数据库密码 | `DB_PASSWORD` 环境变量；本机副本在 `backend/src/main/resources/application-local.yml` | **否** —— 已 gitignore |
| JWT 签名密钥 | `MENULOOP_JWT_SECRET` 环境变量 | **否** |
| SMTP 授权码 | `SMTP_PASSWORD` 环境变量 | **否** |
| 演示账号密码（`Demo1234`） | 由 `DemoService` 写入 | 是 —— 刻意如此，属公开演示数据 |

`backend/src/main/resources/application.yml` **确实**入库，且不含任何密钥：
所有凭据都是 `${ENV_VAR}` 插值。

### 6.3 注册与账号规则

- 注册以**邮箱**为主标识（用户名自动生成，用户不可见）。
- 邮箱唯一性有两层保障：`EmailNormalizer` 折叠大小写、`+tag` 子地址与域名末尾点；
  `uk_user_email` 是真实的数据库唯一约束。
  因此 `a+tag@x.com`、`a@x.com.`、`A@X.COM` 是**同一个**账号，而不是三个。
- 密码最短 6 位。
- 忘记密码：6 位邮箱验证码，一次性使用，有尝试次数与冷却限制。
- 密码以 BCrypt 摘要存储，任何接口都不会返回。

### 6.4 数据与授权

- 这是参赛作品，不是已发布的数据集。若将来要把数据存入 Dryad 之类的仓库，请注意 Dryad
  要求全部文件采用 **CC0**；本仓库的源码不是 CC0，应作为软件归档（GitHub/Zenodo）单独链接。
- 不收集任何人类受试者数据。`demo*` 账号及其用餐历史是构造的种子数据，不是真人的记录。

---

## 7. 测试与这些数字的含义

| 套件 | 当前结果 | 覆盖内容 |
| --- | --- | --- |
| 后端 `mvn test` | **296 / 296** | 单元测试 + 基于 H2（PostgreSQL 模式）的 HTTP 集成测试 |
| `verify-sfc` | **76 / 76** | 每个 SFC 能编译；全局 CSS 不越界；无裸色值；每个 `var(--x)` 都在 tokens 中声明 |
| `verify-imports` | **59 模块 / 239 import** | 每个相对 import 都能解析；每个具名 import 都存在 |
| `verify-render` | **68 / 68** | 真实渲染断言，而不只是「能编译」 |

**为什么另做静态校验器：** 在禁止创建管道子进程的沙箱环境中，`vite build` 与 `vite dev`
会以 `spawn EPERM` 失败，前端无法经打包器运行。`.buildcheck/*.mjs` 用项目自带的
`@vue/compiler-sfc` 编译 SFC 并挂载，以此补偿。这是对环境限制的绕行方案，不是首选架构。

SFC 编译通过**不等于**用户看到正确文案 —— 这正是 `verify-render` 存在的理由。

---

## 8. 约定与延伸阅读

### 8.1 本项目遵守的硬性规则

| 规则 | 破坏后的后果 |
| --- | --- |
| `familyId` 只从 token 读取 | 跨家庭数据泄露 |
| 业务计算在服务端 | 各客户端结论互相矛盾 |
| 十进制数量用字符串 | 求和时静默丢精度 |
| 评分用 JSON number | 前端排序错乱 |
| 每项能力只有一个共享实现 | 保质期、库存、归一化上出现差一错误 |
| 对外文案使用英文 | 契约 05 §9 禁止组件内出现其他语言 |

### 8.2 阅读顺序

1. **`contracts/README.md`** —— 契约索引与变更记录。
2. **`contracts/12-UI实现规格-原型对齐.md`** —— 视觉唯一基准。只有两个断点，
   固定在 690 px 与 375 px，不得更改。
3. **`contracts/02-REST-API契约.md`** —— 每个接口的确切形状。
4. **`contracts/03-错误码与校验契约.md`** —— 错误处理。
5. **`contracts/04-业务算法契约.md`** —— 评分、配给、共识的可执行伪代码。
6. **`交接记录.md`** —— 每个模块交付了什么、如何验证。

### 8.3 修改接口的流程

先改契约，在 `contracts/README.md` 登记变更，然后两端同步修改。
版本规则：新增接口 = MINOR，改动字段或语义 = MAJOR。

### 8.4 响应式行为

布局是**两态自适应**，不是流式排版：≥690 px 时是 205 px 侧边栏加一个上限 750 px 的内容列；
<690 px 时同样的组件改为固定底部标签栏。第二个断点 375 px 只做字号与间距的微调。
在 1440 px 显示器上，应用呈现为居中的、手机比例的窄栏 —— 这是既定设计，不是布局缺陷。

---

*后端：Spring Boot 3.3.5、Java 17、Spring Data JPA、JWT、PostgreSQL（Neon）。*
*前端：Vue 3、Vite、Vue Router、Pinia，手写 CSS 加设计令牌 —— 零组件库。*
