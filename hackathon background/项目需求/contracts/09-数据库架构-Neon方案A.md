# 09 · 数据库架构（方案 A：本地 H2 / 生产 Neon）

> 状态：已实施
> 日期：2026-12-01
> 关联：[`07-部署方案决策-ADR.md`](07-部署方案决策-ADR.md)、[`08-后端部署实施手册.md`](08-后端部署实施手册.md)

---

## 决策

采用**方案 A：双 profile**——本地开发用 H2 内存库，生产部署用 Neon PostgreSQL。

| 环境 | 数据库 | 配置方式 | 启动命令 |
| --- | --- | --- | --- |
| 本地开发 | H2 内存（`jdbc:h2:mem`） | `application.yml` 默认段 | `java -jar app.jar` |
| 生产 | Neon PostgreSQL | `application.yml` 的 `prod` profile | `--spring.profiles.active=prod` |

### 为什么不是「一刀切换成 Postgres」

1. **本地零依赖**：H2 内嵌，不需装数据库、不需连云端，改代码即时重启验证。
2. **Neon 的 scale-to-zero 会让本地开发变慢**：每次冷启动要等几百毫秒唤醒，反复调试体验差。
3. **生产用 Neon 解决关键问题**：数据持久化。这直接消除「H2 重启丢数据 → 评委看到空库」的验收风险。

---

## 已实施的改动

### 1. `backend/pom.xml`

```xml
<!-- 本地开发：H2 内存库 -->
<dependency><groupId>com.h2database</groupId><artifactId>h2</artifactId><scope>runtime</scope></dependency>
<!-- 生产环境：Neon PostgreSQL -->
<dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><scope>runtime</scope></dependency>
```

两个驱动都保留，由 profile 决定运行期使用哪个。

### 2. `application.yml`

结构为**两个 YAML 文档**（`---` 分隔）：

- **doc0（默认）**：H2 `jdbc:h2:mem:menuloop;DB_CLOSE_DELAY=-1;MODE=PostgreSQL`
  - 加 `MODE=PostgreSQL` 是为了让 H2 的 SQL 语法与 Postgres 更接近，减少环境差异导致的意外。
- **doc1（prod）**：`${DATABASE_URL}` + `${DB_USER}` + `${DB_PASSWORD}`

### 3. HikariCP 关键调优（仅 prod）

| 参数 | 值 | 原因 |
| --- | --- | --- |
| `maximum-pool-size` | 5 | Neon 免费层连接数有限 |
| `minimum-idle` | 1 | 允许收缩，不常驻占用 |
| **`max-lifetime`** | **240000（4 分钟）** | **必须小于 Neon 5 分钟挂起窗口** |
| `keepalive-time` | 120000 | 心跳保活 |
| `connection-timeout` | 30000 | 与契约默认一致 |

`max-lifetime` 是最容易踩的坑：HikariCP 默认 30 分钟，而 Neon 在 5 分钟无活动后挂起计算并断开连接。不改会导致：

```
Failed to validate connection... This connection has been closed.
Possibly consider using a shorter maxLifetime value.
```

以及连接池超时 `Connection is not available, request timed out`。

### 4. 新增代码结构

```
backend/src/main/java/com/menuloop/
├── MenuLoopApplication.java
├── common/
│   ├── ApiResponse.java              # 统一响应信封 {code,message,data}
│   ├── ErrorCode.java                # 31 个业务错误码（含 HTTP 映射）
│   ├── ApiException.java             # 业务异常
│   ├── GlobalExceptionHandler.java   # 全局异常 → 信封
│   ├── HealthController.java         # /api/health（云平台探针）
│   └── SpaForwardController.java     # SPA 路由回退
└── config/
    ├── DemoDataSeeder.java           # 演示数据（A07，待实现填充）
    └── WebConfig.java                # CORS 占位（同源部署不需要）
```

---

## 环境变量清单（生产必填）

| 变量 | 示例 | 说明 |
| --- | --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://ep-xxx.ap-southeast-5.aws.neon.tech/neondb?sslmode=require&channelBinding=require` | Neon 连接串 |
| `DB_USER` | `neondb_owner` | Neon 用户名 |
| `DB_PASSWORD` | `npg_xxx` | Neon 密码 |
| `PORT` | 平台自动注入 | 连接端口 |
| `DEMO_SEED` | `true` | 是否初始化演示数据 |
| `AI_ENABLED` | `false` | AI 能力开关（P1，默认关闭更稳） |
| `H2_CONSOLE` | prod 下建议 `false` | H2 控制台 |

### ⚠️ JDBC 连接串参数写法

Neon 控制台给出的连接串是 **psql 格式**，JDBC 需要调整：

| psql 写法 | JDBC 写法 |
| --- | --- |
| `channel_binding=require` | `channelBinding=require`（**驼峰**） |
| `sslmode=require` | `sslmode=require`（相同） |

写错会导致连接失败，且错误信息不直观。

---

## 验证结果（2026-12-01 实测）

| 项 | 结果 |
| --- | --- |
| Java 代码编译（`--release 17`） | ✅ 9 个文件全部通过 |
| `application.yml` 解析 | ✅ 2 个文档，profile 切换正确 |
| `postgresql` 依赖解析 | ✅ 已从中央仓库下载成功 |
| 应用启动（H2 profile） | ✅ 正常启动 |
| `GET /api/health` | ✅ `200 {"code":0,"message":"success","data":{"status":"ok",...}}` |
| `GET /api/nope` | ✅ `404`（JSON 信封，非 500） |
| `GET /menu/recommend` | ✅ `404`（前端产物缺失时正确降级，非 500） |

> 验证中发现并修复了一个真实缺陷：`NoResourceFoundException` 原本会落到兜底分支被误报为 **500**，
> 已新增专用处理器返回 **404**。这对生产很重要——否则监控会把正常的前端路由访问计为服务端错误。

---

## ⚠️ 已发现的环境阻塞：JDK 版本不匹配

**现象**：

```
ASM ClassReader failed to parse class file - probably due to a new Java class file version
java.lang.IllegalArgumentException: Unsupported class file major version 69
```

**原因**：本机只有 JDK 25（`.jdks/openjdk-25`），编译出的字节码是 major version 69；
而 Spring Boot 3.3.5 内嵌的 ASM 只支持到 Java 21 级别（major 65）。
项目声明 `<java.version>17</java.version>`，但 Maven 实际用的是 JDK 25 的 javac。

**影响**：`mvn package` 产出的 JAR **无法启动**，除非显式指定 `--release 17`。

**解决方案（三选一，优先级从高到低）**：

1. **安装 JDK 17 并用它作为 `JAVA_HOME`**（推荐）
   下载 Temurin 17 或使用 IDE 内置下载，然后：
   ```powershell
   $env:JAVA_HOME = "C:\Users\15014\.jdks\temurin-17"
   ```

2. **在 `pom.xml` 强制指定 release**
   ```xml
   <properties><java.version>17</java.version><maven.compiler.release>17</maven.compiler.release></properties>
   ```
   Spring Boot parent 已管理 `maven.compiler.release`，显式声明可避免被 JDK 25 覆盖。

3. **升级 Spring Boot 到 3.4+**（支持更新的字节码）
   代价是可能引入其他依赖不兼容，build week 内不建议动。

**建议**：优先方案 1。若来不及装 JDK 17，务必采用方案 2，否则部署到云端会启动失败——这类问题在本地不易发现，因为 IDE 可能用了不同的 JDK。

---

## 后续实现顺序

数据库层已就绪，但**尚无任何实体类**。建议按此顺序：

```
[ ] 1. user 模块：User / Family / FamilyMember 实体 + Repository
[ ] 2. 认证：Spring Security + JWT（或自写 Interceptor）
[ ] 3. inventory 模块：Ingredient / Batch 实体（含 storageStatus 计算）
[ ] 4. recipe 模块：Recipe / RecipeIngredient 实体
[ ] 5. DemoDataSeeder 填充实际数据（依赖 1/3/4 完成）
[ ] 6. decision 模块：MenuCycle / Vote 实体
[ ] 7. execution 模块：ShoppingList / Meal 实体
[ ] 8. feedback 模块：Feedback / TasteMemory 实体
```

> 每步完成后立即可用 H2 启动验证，无需等 Neon 配置。
> Neon 的配置可与实现并行推进——只在部署时验证即可。
