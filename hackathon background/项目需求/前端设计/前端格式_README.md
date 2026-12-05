# MenuLoop 互动版使用手册

MenuLoop 用家庭库存、成员投票和餐后反馈来安排一顿饭。互动版提供示例家庭，可以完整演示从决定吃什么到更新库存的流程。界面是英文，本手册用粗体标出页面上的按钮和字段名。

## 1. 打开并准备演示

1. 双击当前文件夹里的 [MenuLoop.html](./MenuLoop.html)，用浏览器打开。看到 **Today** 和 **The Park household** 就可以开始。
2. 头像显示当前成员的首字母。点右上角头像可切换 **Mia、Alex、Sam**。**Mia** 是示例管理员，可以修改库存、发起和关闭投票、确认晚餐。投票和餐后反馈使用各成员自己的身份。
3. 如果别人已经用这个浏览器试玩过，想从头开始，可以打开 **Family**，找到 **Reset demo**，点旁边的 **Reset**，再在弹窗点 **Reset demo**。重置会清掉这个浏览器里的演示改动。

**可对照的初始状态**：示例日期是 **2026 年 12 月 1 日**，首页有一轮晚餐投票。**Alex** 已提交，进度显示 **1 of 3 voted**。以下步骤以这个初始状态为起点。

## 2. 跟着示例跑完一顿晚餐

### 第一步：给晚餐投票

1. 保持 **Mia** 身份，在首页点 **Vote now**。
2. 找到 **Tomato & chickpea orzo**，点 **Want it**。其余菜品可选 **Okay** 或 **Not for me**，也可以暂时跳过。
3. 点 **Save vote**。点 **Voting progress** 查看提交情况。此时应显示 **2 of 3 voted**，因为 Sam 还没提交。
4. 想演示同一个人修改投票时，在截止前重新选择并再次点 **Save vote**。想演示第三人参与时，点头像切到 **Sam**，为菜品选择偏好并保存，再切回 **Mia**。

如果要演示安全否决，可以在 **Sesame noodles** 下点 **Flag a safety concern**，把 **Reason** 设为 **Allergy**，在 **Ingredient or restriction** 填入 `Sesame`，再点 **Exclude dish**。这道菜会标为 **Safety exclusion**。截止前，提交者可点 **Withdraw your veto** 撤回本次否决。**Not for me** 是普通偏好，不会触发安全排除。

### 第二步：结束投票并确认菜单

1. 用 **Mia** 点 **Close voting**，再在弹窗里点一次 **Close voting**。不赶时间也可以等倒计时结束。如果首页已经显示 **See results**，直接查看结果即可。
2. 在 **Dinner results** 核对参与人数和各道菜的票数。未提交票的人单独显示，安全排除的菜会标为 **Excluded**。
3. 若按上面的示例投票，点 **Confirm suggested dinner** 确认建议的番茄鹰嘴豆意面，再点弹窗里的 **Confirm dinner**。也可以对其他符合条件的候选菜点 **Choose**。
4. 确认后会打开 **Dinner plan**。首页的晚餐卡片也会变成已确认的菜名。

### 第三步：采购并确认入库

1. 打开 **Shop**，在 **To buy** 查缺少的食材，在 **Already at home** 看已经由库存覆盖的数量。
2. 按初始库存确认番茄鹰嘴豆意面时，采购清单应该有 **Lemon 1 pc** 和 **Plain yogurt 150 g**。菜谱需要 200 g 酸奶，冰箱已有 50 g，所以只需要补买 150 g。
3. 对每项点 **Mark bought**，在抽屉里填写 **Actual amount**、**Use-by date** 和 **Storage**。演示时可以保留默认数量，把保质期设为晚餐当天或之后，再点 **Mark bought**。
4. 两项会移到 **Bought**。核对后点 **Confirm purchases → Add to inventory**。这一步才会实际增加库存。入库后可在 **Added to inventory** 或 **Fridge** 核对新增批次。

### 第四步：认领做饭并扣库存

1. 从 **Home** 点击已确认的晚餐卡片，或从 **Meals** 当日记录点 **View**。
2. 点 **I’ll cook**，在弹窗确认认领。计划页会显示当前成员负责做饭。
3. 点 **Log dinner**，在 **Actual quantities** 核对每种食材的实际用量，单位写在字段名里。示例可以保留预填数值，也可以把番茄从 250 g 改为 190 g，演示剩下的 60 g 继续留在库存里。
4. 点 **Mark dinner cooked**。实际用量不能超过该餐日期可用的库存。保存时会优先扣最早到期的可用批次，然后进入餐后反馈。

### 第五步：评价这顿饭

1. 在 **How was dinner?** 选择 **Make it again**（还想做）、**It was okay**（还可以）、**Take a break**（暂时少推荐）或 **Skip long term**（长期跳过）。
2. 如果选 **Take a break**，设置 **Pause until**，例如 `2026-12-15`。可在 **Note (optional)** 写一句原因，例如 `Loved the lemon and basil`。
3. 点 **Save feedback**，在 **Taste memory** 查看结果。点 **My feedback** 只看当前成员的记录，再点 **Edit preference** 可以调整偏好或删除这条评价。下一轮推荐会结合库存、饮食限制和保存过的偏好。

## 3. 其他常用操作

### 添加食材和查看临期批次

用 **Mia** 打开 **Fridge → Add ingredient**。例如填写 **Ingredient** 为 `Baby spinach`，**Quantity** 为 `120`，**Unit** 为 `g`，**Use-by date** 为 `2026-12-04`，**Storage** 为 **Fridge**，再点 **Save ingredient**。同一种食材可以有多个保质期不同的批次。

- **Use soon** 看临期食材，**Expired** 看已过期食材。过期批次不会计入菜品推荐或该餐的可用库存。
- 找到某个批次后点 **Details**，可看数量、存放位置和保质期。**Mia** 可以点 **Edit batch** 或 **Discard batch**。
- 批量添加时点 **Add from a list**。每行写一种食材，先点 **Review ingredients** 核对，再点 **Add to inventory** 保存。例如：

  ```text
  Lemon, 2 pc, 2026-12-08, Fridge
  Baby spinach, 200 g, 2026-12-04, Fridge
  Chickpeas, 1 can, 2027-03-01, Pantry
  ```

### 从零发起下一轮投票

用 **Mia** 在 **Home** 点 **Plan a meal**，或在 **Meals** 先选日期再规划。若已有一顿确认但尚未完成的餐，先完成或取消它。

1. 填写 **Date**、**Time** 和 **Meal**。在 **Who’s eating?** 至少勾选一人。需要时选择 **Maximum cook time** 或勾选 **Vegetarian**。
2. 点 **Find dinner ideas**。候选卡片会显示缺几样食材、能否利用临期库存，以及是否有家庭偏好。
3. 勾选要发给大家的菜，点 **Set up vote**，选择 **Voting window**，再点 **Start vote**。如果已有一轮投票仍在进行，发起新投票会替换它。

### 看菜谱、饮食限制和原设计图

| 功能 | 操作路径 |
|---|---|
| 菜谱库 | 在 **Meals** 的 **Dish library** 区域点 **Browse**。用搜索框找菜名或食材，点菜品查看用量和缺料，也可点 **Add dish** 添加自己的菜。 |
| 饮食限制 | 在 **Family** 的 **Dietary restrictions** 项旁点 **Edit**。例如输入 `Sesame, Shellfish`，再点 **Save restrictions**。使用与配方一致的食材名称，限制应用于当前成员。 |
| 150 个设计状态 | 在 **Family** 的 **Screen library** 项旁点 **Open**。选择 **Module** 按模块筛选，点卡片查看详情，用 **Previous** 和 **Next** 切换。 |

## 4. 常见情况

- **首页只有 See results。** 投票已截止。可直接确认结果，也可通过 **Reset demo** 恢复初始示例。
- **找不到 Close voting、Confirm suggested dinner 或库存编辑。** 点头像切回管理员 **Mia**。投票结束后才能确认晚餐。
- **买过的食材还没出现在冰箱。** 检查它是否仍在 **Bought**。点 **Confirm purchases → Add to inventory** 后才会进库存。
- **填写用量后无法完成晚餐。** 检查用量是否超过页面显示的可用数量。先核对采购是否入库，再看食材保质期是否覆盖计划日期。
- **另一台电脑没有我的修改。** 数据保存在当前浏览器。用同一个浏览器、从同一个位置打开 HTML，通常可以继续上次进度。隐私窗口、清除网站数据或换设备时，会从相应浏览器的本地状态开始。
- **登录、邀请或语音界面的按钮点不动。** 这些是 **Screen library** 里的设计预览。可操作的原型流程从 **Home、Fridge、Meals、Shop、Family** 五个主页面进入。推荐在本地按规则计算。
