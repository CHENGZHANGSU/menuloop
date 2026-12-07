# MenuLoop 部署指南 / Deployment Guide

本文件说明如何把 MenuLoop 部署到公网，让评委用手机或电脑打开链接即可体验。
部署架构由 [`hackathon background/项目需求/contracts/07-部署方案决策-ADR.md`](hackathon background/项目需求/contracts/07-部署方案决策-ADR.md) 决定：**单 JAR**，前端构建后打进 Spring Boot，同一个端口同时提供页面与 API。

> 中文为主；关键命令与平台操作保留英文术语。

---

## 0. 部署前已就绪的部分（无需你再做）

这些前置条件已在代码中实现并核验：

| 项 | 状态 | 位置 |
| --- | --- | --- |
| 端口读 `PORT` 环境变量 | ✅ | `application.yml:18` → `${PORT:8088}` |
| SPA 路由回退（子页刷新不 404） | ✅ | `SpaForwardController.java` |
| 演示数据种子器（首次启动自动建库） | ✅ | `DemoDataSeeder.java`，幂等 |
| 健康检查端点 | ✅ | `/api/health`，启动期 503、就绪 200 |
| 前端同源 API（默认 `/api`，无 CORS） | ✅ | `api/http.js` |
| 多模块构建 + 前端自动打包 | ✅ | 根 `pom.xml` + `frontend-maven-plugin`（自动下载 Node v22） |
| 采购清单只统计待做餐食（v1.14.0） | ✅ | `ShoppingService.calculate` + `ShoppingCalcEngine`（已完成/已取消餐食不产生待购项） |
| 投票/采购等页面的移动端底栏避让 | ✅ | 各 view 的 `@media (max-width:690px)` 提升 sticky footer |

---

## 1. 本次新增的部署文件

| 文件 | 用途 |
| --- | --- |
| [`Dockerfile`](Dockerfile) | 多阶段构建：Maven 打完整 JAR → JRE 运行 |
| [`.dockerignore`](.dockerignore) | 排除 node_modules / 缓存 / 私密配置，加速构建 |
| [`railway.json`](railway.json) | Railway 部署配置（Dockerfile builder + 健康检查） |
| [`render.yaml`](render.yaml) | Render Blueprint 配置 |

---

## 2. 你需要准备的三个环境变量（都不入库）

| 变量 | 说明 | 是否必填 |
| --- | --- | --- |
| `DB_PASSWORD` | Neon 数据库密码（Neon Console 获取） | **必填**，否则启动即 SCRAM 认证失败 |
| `MENULOOP_JWT_SECRET` | JWT 签名密钥，≥32 字节，固定值 | **强烈建议**，否则每次重启旧 token 全失效 |
| `DATABASE_URL` / `DB_USER` | 连接串与用户 | 可选，`application.yml` 已有可默认的 Neon pooler 值 |

可选（密码重置邮件功能）：`MAIL_ENABLED=true` + `SMTP_*` 全套。不配也能用，验证码只打印到日志。

> 这几个值只填在平台的 Variables/Dashboard 里，**不要写进仓库**。

---

## 3. 部署步骤（按平台）

### 方案 A：Railway（最快，推荐 build week）

1. 先把代码推到 GitHub（`git push`，确保 `main` 是最新的）。
2. 打开 [railway.app](https://railway.app) → **New Project → Deploy from GitHub repo**，选择本仓库。
3. Railway 会自动读取根目录的 `railway.json`，用 Dockerfile 构建。
4. 在服务的 **Variables** 页添加第 2 节的三个环境变量。
5. 生成公开域名：Settings → **Generate Domain**，得到 `https://xxx.up.railway.app`。
6. 等待部署完成，Healthcheck 走 `/api/health`。

> 注意：Railway 免费层是按量计费（有试用额度），可能需要在账单页验证身份。

### 方案 B：Render

1. 推代码到 GitHub。
2. [Render Dashboard](https://dashboard.render.com) → **New → Blueprint**，选择本仓库。
3. Render 自动识别 `render.yaml`，创建 Docker Web Service。
4. 在服务的 **Environment** 页填 `DB_PASSWORD`、`MENULOOP_JWT_SECRET`（Blueprint 里标了 `sync: false` 的变量需要手动填）。
5. ⚠️ Render 免费层闲置约 15 分钟后休眠，首次唤醒约 50 秒。评委等待体验一般，但可用；决赛前建议迁常亮主机。

### 方案 C：Koyeb

1. 推代码到 GitHub。
2. [Koyeb](https://www.koyeb.com) → **Create App → Deploy from GitHub**。
3. 构建方式选 **Dockerfile**（根目录的 `Dockerfile`）。
4. 在 **Environment variables** 填第 2 节三个变量。
5. 端口填 `8080`，健康检查路径 `/api/health`。
6. 生成 `https://xxx.koyeb.app` 域名。

> Koyeb 免费层有常驻实例，比 Render 的休眠策略友好，是免费平台里较稳的选择。

---

## 4. 本地验证 Docker 镜像（可选但强烈建议）

在**装了 Docker 的普通终端**（不是此沙箱）执行：

```bash
# 1. 构建镜像（会跑 Maven 完整构建，首次较慢）
docker build -t menuloop .

# 2. 本地运行（替换成你自己的值）
docker run -p 8080:8080 \
  -e DB_PASSWORD="你的Neon密码" \
  -e MENULOOP_JWT_SECRET="一个至少32字节的固定密钥" \
  menuloop

# 3. 验证
curl http://localhost:8080/api/health     # 期望 {"data":{"status":"ok",...},"code":0,...}
# 浏览器打开 http://localhost:8080        # 应显示登录页
```

构建成功的标志：日志里出现 `vite build` 完成，且最终 `BUILD SUCCESS`。

> 若 `docker build` 里 npm 下载慢，可在 Dockerfile 的 build 阶段利用层缓存（已处理：POM 单独先 COPY）。

---

## 5. 部署后验收清单（手机 + 电脑各测一遍）

按顺序执行，任一项失败按第 6 节排查：

| # | 检查项 | 预期 |
| --- | --- | --- |
| 1 | 打开根路径 `/` | 显示登录页（**不是** Whitelabel Error Page） |
| 2 | 点「Try Demo Account」 | 直接进入首页，有菜单/临期食材/待办 |
| 3 | 在 `/menu/recommend` 按 F5 刷新 | 页面正常（**不是** 404）← 验证 SPA 回退 |
| 4 | 手机浏览器打开同一链接 | 布局正常，底部导航可点 |
| 5 | `GET /api/health` | 返回 `{"code":0,...,"data":{"status":"ok",...}}` |
| 6 | 走一遍 投票 → 确认 → 采购 → 完成 → 评价 | 全流程可用 |
| 7 | 服务重启后再访问 | 演示数据仍在（种子器幂等，Neon 持久化） |
| 8 | 两个不同浏览器用邀请码加入同一家庭 | 数据互通 |
| 9 | 首页投票卡片（已投票状态） | 标题/倒计时横排一行，右侧「Change vote」小按钮，文字不被挤成竖排 |
| 10 | Meals 页选 12/8 →「Plan a meal」 | 规划页日期字段预填 **12/8**，不是今天 |
| 11 | 手机宽度打开 Recommend / Vote / Result / Shopping | 底部操作按钮在导航栏**上方**可点，不被覆盖；不会误触底栏跳转 |
| 12 | 已完成/已取消的晚餐 → 打开采购页生成清单 | **不再**出现该餐食材的待购项，也无法入库（v1.14.0 契约） |

---

## 6. 常见故障排查

| 现象 | 原因 | 修复 |
| --- | --- | --- |
| Whitelabel Error Page | 前端产物没进 JAR | 确认在**仓库根目录**构建；`Dockerfile` 已保证，不要用 `backend/` 子目录构建 |
| 子页刷新 404 | SPA 回退失效 | 确认 `SpaForwardController` 生效；`/menu/...` 应转发到 index.html |
| 页面空白、控制台 404 找 js | assets 被回退拦截 | 回退正则已排除 `assets`，勿改 |
| 接口全 404 | 回退吞了 `/api/**` | 回退正则含 `(?!api)` 负向断言，勿改 |
| 启动即退出 | `DB_PASSWORD` 未设 | 在平台 Variables 补上 |
| 重启后 token 全失效 | 未设固定 `MENULOOP_JWT_SECRET` | 设一个固定 ≥32 字节密钥 |
| 打开是空数据 | 种子器未跑或 `DEMO_SEED=false` | 确认 `DEMO_SEED=true`（默认），看启动日志 `[DemoDataSeeder]` |
| `/api/health` 一直 503 | 种子器未完成或异常 | 看日志种子器堆栈；种子失败不阻断启动但演示账号不可用 |
| 构建报 `spawn EPERM` | 构建环境禁止管道子进程 | 用本地普通终端或 PaaS/Docker 构建，不要在受限沙箱里构建 |
| npm 缓存 EPERM | 默认缓存不可写 | Docker / PaaS 环境无此问题；本地可设 `npm_config_cache` |

---

## 7. 从免费平台迁移到常亮主机（决赛前建议）

免费 PaaS 的冷启动/休眠会拖慢评委体验。决赛前推荐迁到一台常亮轻量云服务器（约 ¥24/月）：

```bash
# 服务器上装 Java 17
sudo apt install -y openjdk-17-jre

# 上传 JAR（从本地普通终端 scp）
scp backend/target/backend-0.0.1-SNAPSHOT.jar user@server:/opt/menuloop/

# 用 systemd 常驻（/etc/systemd/system/menuloop.service）
# [Service]
# ExecStart=java -jar /opt/menuloop/backend-0.0.1-SNAPSHOT.jar
# Environment=DB_PASSWORD=...
# Environment=MENULOOP_JWT_SECRET=...
# Restart=always

# Nginx 反代 80/443 + Let's Encrypt HTTPS 证书
```

HTTPS 是必需的：手机浏览器对 http 站点的部分 API 有限制，赛事也要求正式链接。

---

## 8. 提交要求提醒（来自 `比赛要求.md`）

- 提交内容：可用线上链接 + GitHub 仓库 + 2 分钟 demo 视频 + 「产品给谁用」的真实使用证据。
- **commit 必须产生于 build week（12/1–12/7）之间**——确保 GitHub 上有这段时间内的真实提交记录。
- 线上链接必须长期可访问，不能只在本机 localhost 演示。
