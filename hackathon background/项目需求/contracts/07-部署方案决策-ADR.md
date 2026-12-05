# 07 · 部署方案决策（ADR-001）

> **状态**：已决策
> **日期**：2026-12-01
> **决策者**：契约与架构 agent
> **关联需求**：I01（响应式界面）、A07（演示账号）、13.13 已废弃 / 验收「评委体验」

---

## 问题澄清：这是一个伪二选一

用户提问「前端部署用 Vite 还是 Vercel」。这里存在两个概念混淆，先纠正：

### 1. Vite 不是部署平台，是构建工具

| | Vite | Vercel |
| --- | --- | --- |
| 本质 | **构建工具**（打包源码 → 静态产物） | **托管平台**（把产物放到公网） |
| 类比 | webpack / Rollup / esbuild | Netlify / Cloudflare Pages / Nginx |
| 能否直接对外提供生产服务 | ❌ `vite dev` / `vite preview` **仅供本地开发**，禁止用于线上演示 | ✅ 生产级 HTTPS + CDN |

**两者不是竞品，而是流水线的相邻环节**：用 Vite 构建，再部署到某个平台。
问「用 Vite 还是 Vercel」等价于问「用 Maven 还是用阿里云」。

### 2. iOS / Android 能否访问，与选哪个平台**无关**

用户把「移动端可访问」当成选型理由，但这是**代码层面**的事，不是托管层面的事：

- 任何提供 **HTTPS 的 URL**，iPhone Safari / Android Chrome 都能打开。
- 手机能不能「用得顺手」取决于**响应式 CSS**（需求 I01），不取决于 Vite 或 Vercel。
- 换句话说：选 Vercel 不会让界面对手机更友好；选 JAR 也不会让手机打不开。

> 真正影响移动端体验的清单见本文 §5，那是**必须单独做的事**。

---

## 决策：保持单 JAR 部署，不使用 Vercel

### 决定性依据：仓库架构已经定型

实测现有脚手架（详见 `06-现有代码现状与契约对齐.md`）：

```
frontend/vite.config.js:6
  build.outDir = ../backend/src/main/resources/static

backend/pom.xml:21-30
  frontend-maven-plugin → generate-resources 阶段执行 npm run build
```

含义：`mvn package` 会**自动构建前端并打进 Spring Boot 的 static 目录**，产出**唯一一个 JAR**。
运行 `java -jar backend.jar` 时，同一个 `8088` 端口同时提供：

- `/` → Vue SPA（静态资源）
- `/api/**` → REST 接口

**全仓库无 CORS 配置**——不是遗漏，而是同源架构下根本不需要。

### 如果改用 Vercel，需要付出的代价

| 变更 | 工作量 | 风险 |
| --- | --- | --- |
| 在 Spring Boot 增加 CORS 配置（`allowedOrigins` = Vercel 域名） | 中 | 忘记配 → 全部接口被浏览器拦截 |
| axios `baseURL` 从 `/api` 改为**完整后端域名**（走环境变量） | 低 | 本地/线上配置不一致 |
| 后端仍需独立公网托管（**Vercel 不能跑 Java**） | 高 | 等于多维护一套部署 |
| 两套部署流水线（前端 Vercel + 后端他处） | 中 | 版本不同步，演示时前端调旧后端 |
| 跨域下的 token 处理（Bearer + localStorage 可行，但需验证） | 中 | 若误用 Cookie 则需 `credentials` + `SameSite` 调试 |
| 静态资源与 API 域名分离，Safari 对第三方存储的限制 | 低 | iOS 无痕模式更易出问题 |

**结论**：Vercel 带来的收益（更好的 DX、免费 CDN）在 7 天 build week 内**抵不过**上述成本。
而且 Vercel **无法托管 Spring Boot**，后端无论如何都要另找地方，部署复杂度不降反升。

---

## 推荐部署路径

### 主方案：单 JAR 部署到 Java 托管平台

```bash
mvn clean package          # 自动 npm build → 产出 backend/target/backend-*.jar
java -jar backend/target/backend-*.jar
```

候选平台（按赛事「评委打开链接即可用」优先级排序）：

| 平台 | 免费额度 | 冷启动 | 适用性 |
| --- | --- | --- | --- |
| **Railway** | 试用额度 | 较快 | ✅ 对 Java 友好，配置简单 |
| **Render** | 免费层 | ⚠️ 闲置 15 分钟休眠，唤醒约 50s | ⚠️ 评委等待体验差，但可接受 |
| **Koyeb** | 免费层 | 中等 | ✅ 支持容器 |
| **Fly.io** | 需绑卡 | 快 | ✅ 可靠 |
| **云服务器**（阿里云/腾讯云轻量） | 付费（约 ¥24/月起） | 无 | ✅✅ 最稳，**决赛演示推荐** |
| Vercel | — | — | ❌ **不能运行 Java** |

**建议**：build week 期间用 Railway/Koyeb 快速拿到链接；**Top 10 决赛前迁移到一台常亮的轻量云服务器**，规避冷启动和休眠。

### 备选方案：仅在前端需要独立 CDN 时才用 Vercel

仅当出现以下情况才值得拆分：

- 后端已稳定托管在独立域名，且
- 前端需要频繁改动而避免重新打包 JAR

此时按 §「如果改用 Vercel」的表格补齐 CORS 与 baseURL 改造。
**这不属于当前阶段**。

---

## 必须配套的前置条件（否则部署了也是空壳）

### 1. 持久化库 → 必须有启动种子器 ⚠️

`backend/src/main/resources/application.yml` 唯一连接方式为 Neon PostgreSQL（默认 / `neondb` / `prod`，数据持久化）。本地 H2 连接方式已移除，仅后端单测仍用 H2 内存库做隔离（不连 Neon）。

首次部署时 Neon 库是空的，若无种子器，评委打开链接看到的是**空数据库**，直接触发验收项 13 失败（「评委无需安装软件，通过演示账号即可体验核心流程」）。

**强制要求**（backend agent 实现）：

```java
@Component
public class DemoDataSeeder implements CommandLineRunner {
    // 启动时若检测到演示家庭不存在，则重建：
    //   demo 账号 + 预置家庭 + 3 名成员
    //   + 含临期批次的库存 + 菜品库 + 历史菜单 + 历史评价
}
```

同时提供 `POST /api/demo/reset`（契约 `02`）供评委随时重置。

> 副作用是正面的：Neon 库因数据持久化，种子器按幂等判断避免重复写入；需要干净演示数据时调 `POST /api/demo/reset`。

### 2. 端口必须读环境变量

免费平台通过 `PORT` 注入端口，而当前硬编码 `8088`：

```yaml
server:
  port: ${PORT:8088}
```

### 3. 单 JAR 下的 SPA 路由回退

Vue Router history 模式下，直接访问 `/menu/recommend` 会被 Spring 当作未知路径 → 404。
必须配置控制器把非 `/api/**` 的未知路径回退到 `index.html`：

```java
@Controller
public class SpaForwardController {
    @GetMapping({"/", "/{path:^(?!api).*}", "/{path:^(?!api).*}/**"})
    public String forward() { return "forward:/index.html"; }
}
```

---

## §5 真正决定移动端体验的清单（与选型无关，但必须做）

需求 I01 要求「适配 Android、iOS 手机浏览器及桌面浏览器」。以下是 iOS Safari 特有的坑：

| # | 问题 | 处理 |
| --- | --- | --- |
| 1 | `100vh` 在 iOS Safari 含地址栏，导致底部被裁 | 改用 `100dvh`，或 `min-height: 100vh` + `env(safe-area-inset-bottom)` |
| 2 | 输入框 `font-size < 16px` 时，聚焦会自动放大页面 | 表单 `input`/`select`/`textarea` 至少 `16px` |
| 3 | 刘海屏 / 底部 Home 指示条遮挡底部 Tab 栏 | `padding-bottom: env(safe-area-inset-bottom)`；`index.html` 加 `viewport-fit=cover` |
| 4 | 点击 300ms 延迟 / 灰色高亮 | `touch-action: manipulation`；`-webkit-tap-highlight-color: transparent` |
| 5 | 日期选择器（`expiryDate`、`deadline`）各端样式差异大 | 用原生 `<input type="date">`/`datetime-local`，iOS 会弹出滚轮，**必须真机验证** |
| 6 | 下拉刷新误触导致表单丢失 | 关键表单页 `overscroll-behavior-y: contain` |
| 7 | **iOS 无痕模式 localStorage 可能抛异常** | token 读写包 `try/catch`，失败降级为内存态（用户需重新登录） |
| 8 | Safari 缓存激进，更新后仍是旧版 | Vite 产物带 hash，配合 `Cache-Control: no-cache` 给 `index.html` |
| 9 | 软键盘弹出遮挡按钮 | 表单页允许滚动，避免 `position: fixed` 定位提交按钮 |
| 10 | 长按弹出系统菜单/选中文字 | 可交互非文本元素加 `user-select: none` |

> 另：`frontend/index.html:2` 当前是 `lang="zh-CN"`，但需求 I03 要求**全英文界面**，应改为 `lang="en"`。

---

## 结论摘要

1. **Vite 是构建工具，Vercel 是托管平台，不构成二选一**；你的项目已在用 Vite 构建。
2. **移动端能否访问与选型无关**，取决于响应式 CSS 与 HTTPS，二者都可独立保证。
3. **保持现有单 JAR 架构**：`mvn package` → 部署 JAR，同源无 CORS，一次部署。
4. **不要用 Vercel 单独托管前端**：它跑不了 Java，会强制引入 CORS + 双流水线，收益不抵成本。
5. **数据库仅 Neon**：`application.yml` 唯一连接方式为 Neon PostgreSQL（默认 / `neondb` / `prod`），本地 H2 已移除（仅测试隔离保留）；启动必须注入 `DB_PASSWORD`，否则 SCRAM 认证失败。
6. **上线前必须补齐**：`${PORT:8088}`、SPA 路由回退、Neon 种子器——否则链接打开是空壳或 404。
