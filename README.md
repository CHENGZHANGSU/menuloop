# MenuLoop

家庭菜单决策中枢 · ILMUcode Jom Bina Hackathon（YTL AI Labs）

技术栈：Spring Boot 3.3.5 + Java 17 + Spring Data JPA / Vue 3

## 本地开发

### 前置

| 项 | 值 |
| --- | --- |
| JDK | `C:\Users\15014\.jdks\temurin-17`（**必须是 17**，用 25 会报 `Unsupported class file major version 69`） |
| Maven | 未在 PATH，用 wrapper 缓存路径（见下） |
| 后端端口 | `8088`（可用 `PORT` 环境变量覆盖） |
| 数据库 | 仅 Neon PostgreSQL（默认 / `neondb` / `prod`）；无本地 H2 连接方式，启动必须设 `DB_PASSWORD` |

### ⚠️ 关于 Maven 本地仓库（IDEA 报红必读）

项目根有 `.m2-settings.xml`，把 `localRepository` 指向工作区 `.m2repo/`。
**这是为绕过本机 `.m2/repository/.locks` 无写权限而设的**——直接用默认仓库会构建失败：

```
IllegalStateException: Could not open file channel for
'NamedLockKey{name='...repository/.locks/artifact~...lock'}' after 5 attempts
```

**IDEA 默认不读这个文件**，它用 `~/.m2/repository`。因此依赖需要**两边都有**：

```powershell
# 已执行过一次：把工作区仓库合并进默认仓库（只补缺失文件，不覆盖）
# 若重装依赖后 IDEA 又报红，重跑这个合并即可
$ws = "C:\Users\15014\Desktop\menuloop\.m2repo"
$def = "$env:USERPROFILE\.m2\repository"
Get-ChildItem $ws -Recurse -File |
  Where-Object { $_.FullName -notmatch '\\\.locks\\' -and $_.FullName -notmatch '\\\.meta\\' } |
  ForEach-Object {
    $dst = Join-Path $def $_.FullName.Substring($ws.Length).TrimStart('\')
    if (-not (Test-Path $dst)) {
      New-Item -ItemType Directory -Force -Path (Split-Path $dst -Parent) | Out-Null
      Copy-Item $_.FullName $dst -Force
    }
  }
```

或者更简单——**让 IDEA 直接指向项目的 settings**：
`Settings → Build, Execution, Deployment → Build Tools → Maven → User settings file`
填 `C:\Users\15014\Desktop\menuloop\.m2-settings.xml`。

> 两条路选一条即可。合并方式的好处是对所有工具生效、团队其他人不用额外配置。

### 构建与测试命令

```powershell
$env:JAVA_HOME = "C:\Users\15014\.jdks\temurin-17"
$mvn = "C:\Users\15014\.m2\wrapper\dists\apache-maven-3.10.1-bin\l3c9c5m756qjme56n7k20cfnr\apache-maven-3.10.1\bin\mvn.cmd"
Set-Location "C:\Users\15014\Desktop\menuloop"

# 只构建并测试后端（推荐日常使用，不触发前端构建）
& $mvn -s .m2-settings.xml -pl backend test -Dskip.npm=true -Dskip.installnodenpm=true
```

> **为什么必须带 `-Dskip.npm=true -Dskip.installnodenpm=true`**
>
> `backend/pom.xml` 挂了 `frontend-maven-plugin`，默认会在 `generate-resources` 阶段跑
> `npm install` + `npm run build`。在受限环境（无 `%LOCALAPPDATA%\npm-cache` 写权限、
> 或无管道子进程权限）下会以 `EPERM` 失败，把整个构建带崩，**看起来像是 Java 代码有问题**。
> 这两个参数让 Maven 跳过前端步骤，只做 Java 的编译与测试。

### 启动后端

```powershell
# 必须先设 Neon 密码（值从 Neon Console 或你自己的私密记录获取）
$env:DB_PASSWORD = "npg_你的密码"

# 方式一：Maven 直接跑（同样要跳过前端）
& $mvn -s .m2-settings.xml -pl backend spring-boot:run -Dskip.npm=true -Dskip.installnodenpm=true

# 方式二：先编译，再手工拉 classpath 用 java 启动（调试最快）
& $mvn -s .m2-settings.xml -pl backend dependency:build-classpath "-Dmdep.outputFile=classpath.txt"
$cp = (Get-Content classpath.txt -Raw).Trim() + ";" + (Resolve-Path backend\target\classes)
& "C:\Users\15014\.jdks\temurin-17\bin\java.exe" -cp $cp com.menuloop.MenuLoopApplication
```

默认启动连接 Neon PostgreSQL，**必须设置 `DB_PASSWORD` 环境变量**，否则报 SCRAM 认证错误（连接串/用户已有默认值，可用 `DATABASE_URL` / `DB_USER` 覆盖）。
已无本地 H2 连接方式；后端单测仍用 H2 内存库隔离运行，不连 Neon。

启动后：

- 接口 `http://localhost:8088/api/health`

### 启动前端

```powershell
$env:npm_config_cache = "C:\Users\15014\Desktop\menuloop\.npm-cache"
Set-Location frontend
npm install
npm run dev          # 默认 5173，已配好把 /api 代理到 8088
```

## 一键验证（推荐）

改了代码后跑这一条，会把前端静态检查、后端单测、登录链路全部走一遍：

```powershell
Set-Location "C:\Users\15014\Desktop\menuloop"
powershell -NoProfile -ExecutionPolicy Bypass -File .\verify-login.ps1
```

预期末尾输出：

```
=== Summary ===
  passed 10 / failed 0
  LOGIN CHAIN VERIFIED
```

它做三件事：

| 步骤 | 内容 |
| --- | --- |
| 1 | 前端静态验证（import 解析 / 运行时行为 / 启动顺序）—— 不需要起服务 |
| 2 | 后端单元测试（42 个） |
| 3 | 启动后端，真实 HTTP 验证登录：demo 登录、`/auth/me`、无 token 401、成员数、错误密码 40102、reset 幂等、reset 后 token 仍有效、三个演示账号 |

> **注意**：Windows 默认禁止运行 `.ps1`，必须带 `-ExecutionPolicy Bypass`。
> 脚本是纯 ASCII 的，因为 Windows PowerShell 5.1 会把无 BOM 的 UTF-8 文件按 GBK 读，中文会破坏语法。

### 单独跑某一部分

```powershell
# 只跑前端静态验证
Set-Location frontend
node --import ../.buildcheck/register-loader.mjs ../.buildcheck/verify-imports.mjs
node --import ../.buildcheck/register-loader.mjs ../.buildcheck/verify-runtime.mjs   # 76 项
node --import ../.buildcheck/register-loader.mjs ../.buildcheck/verify-boot.mjs

# 只跑后端测试
& $mvn -s .m2-settings.xml -pl backend -am test -Dskip.npm=true -Dskip.installnodenpm=true
```

> `--import ../.buildcheck/register-loader.mjs` 不能省：它让 Node 能加载 `.vue` 文件（用空组件替换）。

## 手动验证登录（不用脚本）

```powershell
# 终端 1：起后端
& $mvn -s .m2-settings.xml -pl backend spring-boot:run -Dskip.npm=true -Dskip.installnodenpm=true

# 终端 2：验证
curl.exe -s -X POST http://localhost:8088/api/auth/login -H "Content-Type: application/json" -d '{\"username\":\"demo\",\"password\":\"Demo1234\"}'
# 期望：{"code":0,...,"user":{...,"role":"ADMIN","familyId":"f_..."}}
```

### 浏览器里验证

```powershell
Set-Location frontend
npm run dev        # → http://localhost:5173，/api 已代理到 8088
```

打开后应用会自动跳 `/login` 占位页（UI 尚未实现），但你可以在浏览器控制台确认：

```js
// 真实登录（VITE_USE_MOCK 默认 false，走真实后端）
await fetch('/api/auth/login', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ username: 'demo', password: 'Demo1234' })
}).then(r => r.json())
```

## 演示账号

| 账号 | 密码 | 角色 |
| --- | --- | --- |
| `demo` | `Demo1234` | ADMIN |
| `demo_member1` | `Demo1234` | MEMBER（Mia） |
| `demo_member2` | `Demo1234` | MEMBER（Ken） |

邀请码：`DEMO01`

## 完整打包（单 JAR）

`mvn package` 会先构建前端再打进 Spring Boot 静态资源，产出**一个 JAR**（页面与 `/api` 同端口）。
这需要能正常执行 `npm`，**必须在项目根目录执行**：

```powershell
Set-Location "C:\Users\15014\Desktop\menuloop"      # 不要在 backend/ 里跑
& $mvn -s .m2-settings.xml clean package -DskipTests
# 产物：backend/target/backend-0.0.1-SNAPSHOT.jar
```

> 在 `backend/` 子目录单独打包，JAR 里**没有前端页面**，打开是 Whitelabel 404。

## 配置开关

| 环境变量 | 默认 | 说明 |
| --- | --- | --- |
| `PORT` | `8088` | 监听端口（云平台自动注入） |
| `DB_PASSWORD` | **无** | Neon 密码，**必须设置**，否则 SCRAM 认证失败 |
| `DATABASE_URL` | Neon pooler 连接串 | 可用环境变量覆盖 |
| `DB_USER` | `neondb_owner` | 可用环境变量覆盖 |
| `DEMO_SEED` | `true` | 启动时初始化演示数据（A07） |
| `AI_ENABLED` | `false` | AI 能力总开关（P1，默认关闭保证演示稳定） |
| `MENULOOP_JWT_SECRET` | 空 | JWT 签名密钥（≥32 字节）。**未配置时每次启动生成随机密钥，重启后旧 token 失效** |
| `MAIL_ENABLED` | `false` | 忘记密码验证码邮件；`true` 才真发（已用 Gmail 587+STARTTLS 实测通过） |
| `SMTP_HOST` / `SMTP_PORT` | `localhost:587` | SMTP 服务器；Gmail=`smtp.gmail.com:587` |
| `SMTP_USERNAME` / `SMTP_PASSWORD` | 空 | 发件邮箱与授权码（Gmail 用 16 位应用专用密码，**去掉空格**） |
| `SMTP_AUTH` / `SMTP_STARTTLS` / `SMTP_SSL` | `true`/`true`/`false` | 认证与加密开关 |
| `MAIL_FROM` | 空 | 发件人；留空回退到 `SMTP_USERNAME` |

默认 / `neondb`：必须设 `DB_PASSWORD`，连接串/用户有默认值可用 `DATABASE_URL` / `DB_USER` 覆盖。
生产：`java -jar app.jar --spring.profiles.active=prod`，并配置 `DATABASE_URL` / `DB_USER` / `DB_PASSWORD`（无默认值，缺失即启动失败）。
无本地 H2 连接方式；测试仍用 H2 内存库隔离，不连 Neon。

## 契约

后端与前端以 `hackathon background/项目需求/contracts/` 为唯一契约来源。
改接口必须先改契约，再改代码。
