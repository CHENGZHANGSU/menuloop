# Agent 协作说明

> 本文件说明 lead（契约与架构）与下游 agent 的分工与调用方式。
> **最后更新：2026-12-05（契约 v1.13.0；模块 A–H 已交付；数据库仅 Neon；忘记密码已上线）**
> 完整进度、验证证据与放弃的方案见 [`交接记录.md`](交接记录.md)。

## 角色与当前状态

| Agent | 职责 | 产出 | 状态 |
| --- | --- | --- | --- |
| **lead**（契约与架构） | 需求解读、契约定义、算法基准、架构决策、跨端一致性仲裁、共享衔接类 | `项目需求/**`（尤其 `contracts/`）+ `common/` `security/` `config/` | **运行中** |
| backend-A | 认证 / 家庭 / 幂等 / 演示重置 | `auth/**` `family/**` `user/**` `demo/**` | ✅ 完成（15 端点） |
| backend-B | 首页聚合 B01–B04 | `backend/.../home/**` | ✅ 完成 |
| backend-C | 库存与食材主数据 C01–C09 | `backend/.../inventory/**` | ✅ 完成（含内部能力） |
| **backend-D** | 菜品库与推荐规则引擎 D01–D10 | `backend/.../recipe/**`、`recommend/**` | ✅ 完成（8 端点，审计 56/56） |
| backend-E | 共识投票与结算 E01–E10 | `backend/.../decision/**`、`vote/**` | ✅ 完成（9 端点，审计 72/72） |
| backend-F | 采购清单与餐食执行 F01–F11 | `backend/.../execution/**`、`shopping/**` | ✅ 完成（12 端点，审计 102/102，单测 236/236） |
| backend-G | 口味记忆 G01–G10 | `backend/.../feedback/**`、`taste/**` | ✅ 完成（8 端点，审计 68/68，单测 258/258） |
| backend-H | 统计 H01–H03 | `backend/.../stats/**` | ✅ 完成（3 端点，审计 30/30，单测 266/266） |
| FE-0 设计系统 | token/字体/组件/Shell | `frontend/src/styles/**`、`components/**` | 部分完成（Shell 随 B 交付） |
| FE-1 主链路 | `/login` `/setup` `/` `/fridge` | `frontend/src/views/**` | ✅ UI01–UI04 完成 |
| FE-2 决策采购 | `/menu/recommend` `/menu/vote` `/menu/result` `/menu/detail` `/shopping` | `frontend/src/views/**` | ✅ UI05–UI09 完成 |
| FE-3 家庭反馈 | `/menu/feedback` `/family` `/family/taste` `/family/stats` | `frontend/src/views/**` | ✅ UI10/UI11/UI12/UI13 全部完成 |

> 15 个 subagent 当前全部 **inactive**。8088 可能跑着用户自己的实例（勿杀）；验证用 8099。

## 当前环境状态（2026-12-04 实测）

| 项 | 状态 |
| --- | --- |
| 需求文档 | ✅ 完整（12 章 / 88 条） |
| 契约层 | ✅ `contracts/` 01–15 共 **17 个文件**，**v1.13.0** |
| Git | G 已提交 `25eb81a`；工作树含 H 改动（F 已提交 `63cf9d8`；契约/交接文档在 `.gitignore` 中） |
| 文档跟踪 | ⚠️ `hackathon background/` 在 `.gitignore` 中，契约/交接文档未被 git 跟踪 |
| JDK 17 | ✅ `C:\Users\15014\.jdks\temurin-17` |
| Maven | ⚠️ 不在 PATH；必须 `-s .m2-settings.xml`，参数必须加引号 |
| 数据库 | ✅ 仅 Neon PostgreSQL（默认 / `neondb` / `prod`）；本地 H2 已移除，仅单测用 H2 隔离；启动必须设 `DB_PASSWORD` |
| 后端单测 | ✅ **270/270**，`BUILD SUCCESS` |
| 后端业务模块 | ✅ B / C / D / E / F / G / H 全部完成 |
| 前端 UI | ✅ UI01–UI13 全部完成 + 忘记密码流程（v1.13.0） |
| 端到端验证 | ✅ 模块 H 审计 30/30、G 审计 68/68、F 审计 102/102、E 审计 72/72、D 审计 56/56、C 审计 105/105、B 回归 109/109、UI03–UI13 真渲染全绿、忘记密码 23/23 |

### 验证基线（当前，勿用旧文档里的 42/84/68）

| 套件 | 结果 |
| --- | --- |
| 后端 `mvn test` | **270/270** |
| `.buildcheck/verify-moduleH-live.mjs` | **30/30**（需后端在线） |
| `.buildcheck/verify-moduleG-live.mjs` | **68/68**（需后端在线） |
| `.buildcheck/verify-moduleF-live.mjs` | **102/102**（需后端在线） |
| `.buildcheck/verify-moduleE-live.mjs` | **72/72**（需后端在线） |
| `.buildcheck/verify-moduleD-live.mjs` | **56/56**（需后端在线） |
| `.buildcheck/verify-moduleC.mjs` | **105/105** |
| `.buildcheck/verify-moduleB.mjs` | **109/109** |
| `.buildcheck/verify-ui13-live.mjs` | **45/45**（fixture，可离线） |
| `.buildcheck/verify-ui12-live.mjs` | **79/79**（fixture，可离线） |
| `.buildcheck/verify-ui10-live.mjs` | **85/85**（fixture，可离线） |
| `.buildcheck/verify-ui09-live.mjs` | **139/139**（fixture，可离线） |
| `.buildcheck/verify-ui08-live.mjs` | **161/161**（fixture，可离线） |
| `.buildcheck/verify-ui07-live.mjs` | **107/107**（fixture，可离线） |
| `.buildcheck/verify-ui06-live.mjs` | **97/97**（fixture，可离线） |
| `.buildcheck/verify-ui05-live.mjs` | **46/46**（fixture，可离线） |
| `.buildcheck/verify-ui04-live.mjs` | **27/27**（需后端在线） |
| `.buildcheck/verify-ui03-live.mjs` | **25/25**（需后端在线） |
| `.buildcheck/verify-forgot-live.mjs` | **23/23**（fixture，可离线） |
| `verify-imports` / `runtime` / `boot` / `sfc` / `render` | 54 模块 207 import / 全绿 / 5/5 / 48/48 / 67/67 |

> ⚠️ `verify-sfc` / `verify-render` / `verify-ui0x-live` **必须**用 `register-sfc-loader.mjs`。
> 用 `register-loader.mjs` 会把 `.vue` 换成 7 字节 stub，`verify-render` 假报 23/67。

### 后端 agent 的环境坑（必须遵守）

1. `.m2/repository/.locks` 无写权限 → **必须** `-s .m2-settings.xml`
2. npm 缓存无权限 → 设 `npm_config_cache`
3. `vite build` 报 `spawn EPERM` → **agent 沙箱限制**，用 `.buildcheck/` 静态检查或 javac
4. JDK 必须 temurin-17，否则报 `major version 69`
5. `-Dskip.npm=true` **必须加引号**，否则 Maven 报 `Unknown lifecycle phase ".npm=true"`

### 前端 agent 的约束

1. 后端接口**全部可用**：A / B / C / D / E / F / G / H 已上线
2. 未上线的接口继续用 `src/api/mock/`，但 **mock 必须逐字段对齐 `contracts/02`**
3. `vite dev` / `vite build` 同样受 `spawn EPERM` 限制，只做静态编写与检查
4. **P3 已解冻**：`index.html` / `views/` / CSS 全部可动，基准是 `contracts/12` + 原型
5. **SFC 编译通过 ≠ 用户看到正确文案**：新页面必须补真渲染断言（参照 `verify-ui03-live.mjs` / `verify-ui04-live.mjs`）

## 调用关系

```
需求（V5.0 原文）
      ↓
契约与架构 agent（lead）  ── 产出/维护 ──>  contracts/（v1.13.0）
      ↓                                          ↑
      ├──> backend D/E/F/G/H ── 实现 ──> backend/     │
      └──> FE-0/1/2/3          ── 实现 ──> frontend/  │
                                            （冲突时回到契约层仲裁）
```

## 下游 agent 必读顺序

**所有 backend agent（共同部分）**：
1. [`contracts/11-开发阶段与范围控制.md`](contracts/11-开发阶段与范围控制.md) —— **你的范围边界**
2. [`contracts/14-并行开发与集成规程.md`](contracts/14-并行开发与集成规程.md) —— **哪些文件你不能碰**
3. [`contracts/13-接口补全清单.md`](contracts/13-接口补全清单.md) —— **你的工单**
4. [`contracts/01-领域模型与枚举.md`](contracts/01-领域模型与枚举.md) —— 实体与枚举（**已冻结**）
5. [`contracts/04-业务算法契约.md`](contracts/04-业务算法契约.md) —— **核心，可执行伪代码**
6. [`contracts/15-测试有效性守则.md`](contracts/15-测试有效性守则.md) —— **别写假绿测试**
7. [`contracts/02-REST-API契约.md`](contracts/02-REST-API契约.md) + [`03-错误码与校验契约.md`](contracts/03-错误码与校验契约.md)
8. `01-后端需求-SpringBoot/` 对应模块细节

**所有 frontend agent（共同部分）**：
1. [`contracts/12-UI实现规格-原型对齐.md`](contracts/12-UI实现规格-原型对齐.md) —— **视觉与结构唯一基准**
2. [`contracts/14-并行开发与集成规程.md`](contracts/14-并行开发与集成规程.md) —— 前端分组与组件归属
3. [`contracts/05-前端接口适配层.md`](contracts/05-前端接口适配层.md) —— axios / store / 守卫
4. [`contracts/02-REST-API契约.md`](contracts/02-REST-API契约.md) —— 接口形状
5. [`contracts/03-错误码与校验契约.md`](contracts/03-错误码与校验契约.md) —— 错误处理与 401 细分
6. `02-前端需求-Vue/` 页面与交互细节
7. **原型** `前端设计/MenuLoop.html`（可直接用浏览器打开对照）

## 变更流程（必须遵守）

1. 任一方发现契约缺陷 → **先在本目录提出修改**，不得直接改代码绕过。
2. 契约修改后，在 `contracts/README.md` 变更记录表登记（版本 + 日期 + 影响面）。
3. 前后端同步更新，跑通对应断言（`04 §16` 的 14 条——**注意其中只有 #5/#12 真实成立，见 §15**）。
4. 版本递增规则：新增接口 = MINOR；改字段/语义 = MAJOR。
5. **用户明确要求：模块之间有依赖或冲突，先汇总报告给用户，不要自己解决。**

## 并行开发时的接口先行

- 前端可先按 `02-REST-API契约.md` 用 **mock 数据**开发，后端并行实现。
- 联调时以 `contracts/` 为验收基准，不以后端实际返回为准。
- 若后端无法按契约返回，视为后端缺陷。
- **F 模块必须调用 C 的 `InventoryService.replenish()` / `deductFifo()`，不得重写扣减逻辑**（v1.7.0 C-b 裁定）。

## 不可绕过的共享单点

| 能力 | 唯一实现 | 禁止行为 |
| --- | --- | --- |
| 临期判定 | `com.menuloop.inventory.ExpiryCalculator` | 各模块自己写日期比较（`<=` 写错会静默算错） |
| 评分类型 | `com.menuloop.common.ScoreSerializer` | 让 `avgScore` 变字符串（前端排序会错） |
| 库存入库/扣减 | `InventoryService.replenish()` / `deductFifo()` | F 模块重写 FIFO/幂等逻辑 |
| AI 不可用时 | 返回 `42201` + 前端降级 | 接真实 LLM 或让 AI 阻塞 P0 链路 |

## 冲突仲裁原则

| 冲突 | 裁决依据 |
| --- | --- |
| 字段名不一致 | `01-领域模型与枚举.md` |
| 枚举值不一致 | `01-领域模型与枚举.md` |
| 计算结果不一致 | `04-业务算法契约.md`（服务端为准） |
| 错误提示不一致 | `03-错误码与校验契约.md` |
| 视觉/结构不一致 | **`12-UI实现规格-原型对齐.md`** |
| 交互流程不一致 | `02-前端需求-Vue/页面与路由.md` + `05` |
| 文件归属冲突 | **`14-并行开发与集成规程.md`** |
| 模块间依赖 / 跨端决策 | **先上报用户，不要自行裁定** |

## 需求追溯

任何实现都能追到需求编号：

```
代码 → contracts 条目 → 项目需求/01-后端 或 02-前端 → 00-原始需求（V5.0）
```

提交信息格式：`feat(E03): vote upsert with idempotency` —— 带需求编号便于追溯与赛事验收。
