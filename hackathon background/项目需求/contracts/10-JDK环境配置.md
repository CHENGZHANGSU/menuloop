# 10 · JDK 环境配置（已解决）

> 状态：✅ 已解决并验证
> 日期：2026-12-01
> 关联：[`09-数据库架构-Neon方案A.md`](09-数据库架构-Neon方案A.md) §「已发现的环境阻塞」

---

## 问题回顾

**症状**：应用启动即失败

```
java.lang.IllegalArgumentException: Unsupported class file major version 69
org.springframework.core.type.classreading.ClassFormatException:
  ASM ClassReader failed to parse class file - probably due to a new Java class file version
```

**根因**：本机只有 JDK 24 与 JDK 25，无 JDK 17。

| JDK | 字节码 major | Spring Boot 3.3.5 能否解析 |
| --- | --- | --- |
| JDK 17 | 61 | ✅ |
| JDK 21 | 65 | ✅（上限） |
| JDK 24 | 68 | ❌ |
| JDK 25 | 69 | ❌ |

Maven 用 `JAVA_HOME` 指向的 JDK 编译，产出 major 69 的字节码。项目虽声明 `<java.version>17</java.version>`，但该属性只影响 Spring Boot 的依赖管理，**不强制编译目标**。

---

## 解决方案（已实施）

### 步骤 1：安装 Temurin JDK 17

从 Adoptium 官方 API 获取最新 17 LTS（免安装 zip 包，不污染系统）：

```
版本：17.0.21.1+2
来源：https://api.adoptium.net/v3/assets/latest/17/hotspot?os=windows&architecture=x64&image_type=jdk
文件：OpenJDK17U-jdk_x64_windows_hotspot_17.0.21.1_2.zip（182 MB）
SHA256：eafba0944f777abdc74d5aad16049c9b5a1275b6ce99e2939ba9f7f3e6f08c87
```

**已校验**：下载后 SHA256 与官方公布值一致。

**安装位置**：`C:\Users\15014\.jdks\temurin-17`

```
C:\Users\15014\.jdks\temurin-17\
├── bin\java.exe      → 17.0.21.1
├── bin\javac.exe     → 17.0.21.1
└── release
```

> 选择放在 `~/.jdks` 是为了与 IDEA 的 JDK 管理目录保持一致，IDE 可直接识别。

### 步骤 2：修正环境变量

**发现的额外问题**：机器级 `JAVA_HOME` 原本写错了路径

```
C:\Users\15014\.jdks\openjdk-25\bin     ← 指向了 bin 子目录，而非 JDK 根目录
```

这会导致 `%JAVA_HOME%\bin\java.exe` 解析成 `...\bin\bin\java.exe`，某些工具链会失败。

**已设置用户级变量**（优先级高于机器级）：

| 变量 | 值 |
| --- | --- |
| `JAVA_HOME`（User） | `C:\Users\15014\.jdks\temurin-17` |
| `Path`（User） | 前置加入 `C:\Users\15014\.jdks\temurin-17\bin` |

> 机器级变量需要管理员权限才能修改，当前会话无权写注册表。
> **不影响使用**：Windows 加载环境变量时用户级覆盖机器级。
> 若将来需要彻底清理，以管理员身份运行：
> ```
> setx /M JAVA_HOME "C:\Users\15014\.jdks\temurin-17"
> ```

### 步骤 3：pom.xml 双重锁定

即使环境变量被改回，构建也不会再产出错误字节码：

```xml
<properties>
    <java.version>17</java.version>
    <maven.compiler.release>17</maven.compiler.release>
    <maven.compiler.source>17</maven.compiler.source>
    <maven.compiler.target>17</maven.compiler.target>
</properties>
```

**为什么三个都要写**：

- `maven.compiler.release` —— 最严格，同时约束 API 与字节码版本
- `maven.compiler.source/target` —— 部分插件（含 IDE 内置编译）只认这两个

---

## 验证结果

| 检查项 | 结果 |
| --- | --- |
| `java -version` | ✅ `openjdk version "17.0.21.1"` |
| `javac -version` | ✅ `javac 17.0.21.1` |
| 编译后字节码 major version | ✅ **61**（修复前为 69） |
| `maven.compiler.release` 解析值 | ✅ `17` |
| 应用启动 | ✅ `Started MenuLoopApplication in 5.951 seconds` |
| 启动日志 JDK 标识 | ✅ `using Java 17.0.21.1` |
| `GET /api/health` | ✅ `200` |
| `GET /api/nope` | ✅ `404`（JSON 信封） |

启动日志关键行：

```
Starting MenuLoopApplication using Java 17.0.21.1 with PID 45844
Tomcat started on port 8088 (http) with context path '/'
Started MenuLoopApplication in 5.951 seconds
```

---

## 日常使用

### 新开终端即可直接使用

环境变量已持久化，新终端无需手动设置：

```powershell
java -version     # → 17.0.21.1
mvn clean package -DskipTests
```

### 当前会话需显式指定

如果终端是**本次修改之前**打开的，环境变量不会自动刷新：

```powershell
$env:JAVA_HOME = "C:\Users\15014\.jdks\temurin-17"
```

### 本机 Maven 位置

Maven 未安装到 PATH，但 wrapper 缓存中有 3.10.1：

```powershell
$mvn = "C:\Users\15014\.m2\wrapper\dists\apache-maven-3.10.1-bin\l3c9c5m756qjme56n7k20cfnr\apache-maven-3.10.1\bin\mvn.cmd"
& $mvn clean package -DskipTests
```

### 若遇到 `.locks` 权限错误

在项目根建 `.m2-settings.xml` 把本地仓库指向工作区（详见 [`08-后端部署实施手册.md`](08-后端部署实施手册.md) §2）。

---

## 遗留事项

| 事项 | 说明 |
| --- | --- |
| 机器级 `JAVA_HOME` 仍指向 JDK 25 | 用户级已覆盖，不影响构建。如需清理需管理员权限 |
| IDEA 项目 JDK 配置 | 建议在 IDEA 中把 Project SDK 设为 `temurin-17`，与命令行保持一致，避免 IDE 内构建与命令行构建产物不同 |
| `vite build` 的 `spawn EPERM` | 与 JDK 无关，是本 agent 沙箱限制。你在普通终端运行应正常 |

---

## 对其他模块的影响

- **backend agent**：无需关心 JDK 版本问题，直接 `mvn` 构建即可
- **frontend agent**：不受影响（Node 与 Java 独立）
- **部署**：Dockerfile 中已固定 `eclipse-temurin:17`，与本地环境一致，不存在版本漂移
