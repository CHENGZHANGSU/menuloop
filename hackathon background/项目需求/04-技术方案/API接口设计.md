# API 接口设计（REST 清单）

> 基于各后端模块文档的「接口清单（建议）」汇总。真相源：[原文](../00-原始需求/MenuLoop-V5.0-功能需求表.md)
> 统一约定：HTTPS、JSON、Bearer Token；响应 `{ code, message, data }`，错误文案英文（I06/I03）。

## 通用约定

- 鉴权：除 `/api/auth/register`、`/api/auth/login` 外均需 `Authorization: Bearer <token>`。
- 家庭隔离：服务端从 token 解析 `familyId`，前端不得通过参数指定其他家庭。
- 幂等：写操作支持 `Idempotency-Key` 请求头（投票/入库/扣减）。
- 时间：API 返回 `serverTime` 字段用于倒计时校准（E08）。

## A 用户与家庭

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | 注册 | A01 |
| POST | `/api/auth/login` | 登录 | A01 |
| POST | `/api/auth/logout` | 登出 | A01 |
| GET | `/api/auth/me` | 当前用户 | A01 |
| POST | `/api/families` | 创建家庭 | A02 |
| POST | `/api/families/join` | 邀请码加入 | A03 |
| GET | `/api/families/{id}/members` | 成员列表 | A04 |
| DELETE | `/api/families/members/{userId}` | 移除成员（ADMIN） | A04 |
| POST | `/api/families/invite-code/refresh` | 重置邀请码（ADMIN） | A04 |
| PUT | `/api/users/me/preferences` | 更新饮食偏好 | A06 |
| POST | `/api/demo/reset` | 重置演示数据 | A07 |

## B 首页看板

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| GET | `/api/home/dashboard` | 聚合（当前菜单/临期/待办） | B01–B04 |

## C 库存

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| GET | `/api/inventory` | 食材/批次列表（可筛选） | C02/C07 |
| POST | `/api/inventory` | 录入食材（新批次） | C01/C03 |
| PUT | `/api/inventory/batch/{id}` | 修改批次 | C02/C03 |
| DELETE | `/api/inventory/batch/{id}` | 软删除批次 | C02 |
| GET | `/api/inventory/expiring` | 临期/到期看板 | C04/C05 |
| POST | `/api/inventory/voice-to-text` | 语音转文字（P1） | C08 |
| POST | `/api/inventory/parse-natural` | 自然语言解析（P1） | C09 |

## D 菜品与推荐

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| GET | `/api/recipes` | 菜品库列表 | D01 |
| POST | `/api/recipes` | 创建菜品（ADMIN） | D01 |
| PUT | `/api/recipes/{id}` | 编辑菜品（ADMIN） | D01 |
| GET | `/api/recipes/history` | 历史菜品复用 | D08 |
| POST | `/api/recommendations/generate` | 生成候选菜单（规则引擎） | D02–D06 |
| PUT | `/api/recommendations/candidates` | 手动调整候选集 | D07 |
| POST | `/api/ai/recipe-generate` | AI 菜品生成（P1） | D09 |
| POST | `/api/ai/substitute` | 食材替代建议（P1） | D10 |

## E 共识决策

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| POST | `/api/decisions` | 创建菜单周期（ADMIN） | E01 |
| POST | `/api/decisions/{id}/publish` | 发布投票（ADMIN） | E02 |
| POST | `/api/decisions/{id}/votes` | 提交/修改投票 | E03/E06 |
| GET | `/api/decisions/{id}/progress` | 投票进度 + serverTime | E06 |
| GET | `/api/decisions/{id}/results` | 共识统计 | E07 |
| POST | `/api/decisions/{id}/settle` | 结算（服务端触发） | E08 |
| POST | `/api/decisions/{id}/confirm` | 确认菜单（ADMIN） | E09 |
| POST | `/api/decisions/{id}/restart` | 重新发起 | E10 |

## F 执行与采购

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| GET | `/api/menus/current` | 当前确认菜单 | F01 |
| POST | `/api/shopping-lists/generate` | 生成采购清单 | F02–F04 |
| GET | `/api/shopping-lists` | 采购清单详情 | F05 |
| PUT | `/api/shopping-lists/items/{id}` | 修改采购项 | F05 |
| POST | `/api/shopping-lists/items/{id}/purchase` | 确认购买入库 | F06 |
| POST | `/api/decisions/{id}/menu-changed` | 菜单变更联动 | F07 |
| POST | `/api/meals/{id}/complete` | 餐食完成（扣库存） | F08 |
| POST | `/api/meals/{id}/cancel` | 餐食取消 | F08 |
| GET | `/api/menus/history` | 历史菜单 | F09 |
| POST | `/api/tasks/{id}/claim` | 认领任务（P1） | F10 |

## G 口味记忆

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| POST | `/api/feedback` | 提交餐后评价 | G01/G02 |
| PUT | `/api/feedback/{id}` | 修改/解除评价 | G08 |
| GET | `/api/feedback/member/{id}` | 个人口味记忆 | G03 |
| GET | `/api/feedback/family/preferences` | 家庭偏好聚合 | G04 |
| GET | `/api/feedback/hints/{recipeId}` | 菜品历史评价提示 | G07 |
| GET | `/api/feedback/visualization` | 偏好关系数据（P1） | G09 |
| POST | `/api/ai/taste-summary` | AI 口味总结（P1） | G10 |

## H 统计

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| GET | `/api/stats/ingredient-utilization` | 食材利用统计 | H01 |
| GET | `/api/stats/recipe-preference` | 菜品偏好统计 | H02 |
| GET | `/api/stats/decision-completion` | 决策完成统计 | H03 |

## I 基础

| Method | Path | 说明 | 需求 |
| --- | --- | --- | --- |
| GET | `/api/health` | 健康检查 | I08 |
| GET | `/api/version` | 数据版本（同步） | I05 |
| POST | `/api/ai/toggle` | AI 开关（演示） | I11 |

## 错误码建议（英文消息）

| Code | Message |
| --- | --- |
| 40001 | Invalid parameters |
| 40101 | Authentication required |
| 40301 | Forbidden: family data isolated |
| 40302 | Forbidden: admin only |
| 40401 | Resource not found |
| 40901 | Duplicate submission (idempotent) |
| 40902 | Voting deadline passed |
| 40903 | Insufficient participants |
| 42201 | AI service unavailable, fallback applied |
