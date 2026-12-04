# 账户与金融可用性改进：开发计划（第 1 轮 · B / Gemini 4 Carbon）

> **依据**：`docs/discussions/account-usability/final-plan.md`（用户已批准方案）、`user-answers.md`（用户拍板与未决项）、`10-devplan-brief.md` 及实际代码库只读核查（基准版本：`DATABASE_VERSION = 42`，命令注册表 90 项能力）。

---

## 一、实施总览：阶段划分、依赖顺序与全条目覆盖表

### 1.1 阶段划分与依赖关系

整体划分为 **7 个主线交付阶段 + 1 个低优暂缓阶段**。前 3 个阶段（共 18 个条目）**完全不依赖 5 个未决事项**，拍板开发计划后即可立即开工。

```
阶段 1：预测保鲜、现金流诚实度与确认隔离（零 DB 迁移，立即止血）
  [P0-1, P0-2, P0-3*, P0-4, P0-6, P2-10]
        │
        ├──► 阶段 2：规则改后联动、待办拆分、卡片默认方式与补记带入（DB 42→43）
        │      [P0-5, P0-7, P0-8, P0-9, P0-10, P0-11, P0-12]
        │            │
        │            ▼
        │    阶段 3：精算通用初值、账户共享账期、一屏建卡与循环池自动排期
        │      [P2-12, P2-1, P2-2, P2-3, P2-4]
        │            │
        │            ├──────────────────────────────────────┐
        ▼            ▼                                      ▼
阶段 4：流水协议扩展、消费级无费移期与差额快检   阶段 6：一步清偿、差额待查、后备抵扣与网贷共同还款
  [P1-11*, P1-12, P1-10, P2-8, CL-2]               [P0-13, P1-4, P1-5, P1-6, P1-7]
  （开工前需定 U-11；建议同步定 D-17）             （开工前需定 D-13b、D-16；复用阶段 3 账期与排期）
        │                                                   │
        ▼                                                   │
阶段 5：云端截图对账引导、领回双层衔接与整期核验            │
  [CL-4, CL-5*, P1-1*, P1-2, P1-3]                          │
  （开工前须定 D-17）                                       │
        │                                                   │
        └───────────────────────┬───────────────────────────┘
                                ▼
                阶段 7：首屏精简、5 项低频下沉、额度基准核实、提醒降噪与术语白话化
                  [P1-8, P1-9, P2-5, P2-6, P2-7, P2-9, CL-1 全量收口]
                  （开工前须定 U-9）
                                │
                                ▼
                阶段 8（明确建议暂缓 / 可按需独立开启）：[P2-11, CL-3]
```

**关键排序理由与硬约束校验**：
1. **硬约束链严格满足**：`P0-3`（阶段 1）→ `P1-11`（阶段 4）→ `CL-5 / P1-1`（阶段 5），顺序不可颠倒。
2. **阶段 3（`P2-1～P2-4, P2-12`）前置到阶段 6（`P1-7`）之前**：经核查 `FinancialRules.kt:161`，当前网贷 `CREDIT_LINE` 规则没有 `billing` 账期字段，且 `FinancialPoolEditor.kt:61,125` 强依赖手填逗号分隔日期列表。先把「账户级共享账期（`P2-1`）+ 循环池自动推算未来 N 期日期（`P2-4`）」建成底座，阶段 6 实现网贷共同还款循环池（`P1-7`）即可直接复用，避免同一套规则与池编辑器返工两次。
3. **阶段 7 收口信息架构与全局文案**：待阶段 2～6 把总览、还款、对账、额度入口调整完毕后，再统一做首屏三大卡片收拢、5 项低频能力折叠、术语白话化与最终六外观视觉验收，避免中期反复重拍整套截图。

### 1.2 `final-plan.md` 全量条目（42 项）覆盖对照表

| 分类 | 条目编号 | 简述 | 归属阶段 | 备注 |
|---|---|---|---|---|
| 2.1 P0 | `P0-1` | 过期预测不再整笔归零，保留滚动估算并标逾期 | 阶段 1 | 痛点 ②③ |
| 2.1 P0 | `P0-2` | 多问题并存按最严重处理；封面与时间线同口径 | 阶段 1 | 痛点 ③ |
| 2.1 P0 | `P0-3` | 账单确认只落在该笔义务上，不抑制同日未确认预测 | 阶段 1 | **硬约束起点** |
| 2.1 P0 | `P0-4` | 追加费用未知时本金照常参与备款，旁注「+ 费用待补」 | 阶段 1 | 痛点 ③ |
| 2.1 P0 | `P0-5` | 修改规则自动重算未确认未来预测（本机+云端） | 阶段 2 | 痛点 ②④ |
| 2.1 P0 | `P0-6` | 封面下次还款优先未来最近一期，逾期独立醒目提示 | 阶段 1 | 痛点 ③⑤ |
| 2.1 P0 | `P0-7` | 账单发起还款自动带入多笔目标、应还金额与计划日期 | 阶段 2 | 痛点 ②④ |
| 2.1 P0 | `P0-8` | 流水核对「去补记」补齐借入入口并带入日期/金额/摘要 | 阶段 2 | 痛点 ② |
| 2.1 P0 | `P0-9` | 橙色警告卡片拆分为独立原因行，直达各自处理页 | 阶段 2 | 痛点 ⑤ |
| 2.1 P0 | `P0-10` | 规则未配与历史消费未选付款方式拆成两条待办 | 阶段 2 | 痛点 ①⑤ |
| 2.1 P0 | `P0-11` | 信用卡支持默认付款方式，新建卡默认「一次付」 | 阶段 2 | 痛点 ① |
| 2.1 P0 | `P0-12` | 生效日在过去的规则版本追溯生成历史未安排消费预测 | 阶段 2 | 痛点 ①② |
| 2.1 P0 | `P0-13` | 账单发起的普通还款简化为预填+一步确认结清 | 阶段 6 | 与 `P1-4～P1-6` 合并 |
| 2.1 P0 | `P2-10` | 现金流风险卡并列展示已发生缺口、未来首缺口日与待补 | 阶段 1 | 痛点 ③ |
| 2.1 P0 | `CL-2` | 账单差额处一键直达「去云端导入账单对账」 | 阶段 4 | 痛点 ② |
| 2.2 P1-A | `P1-11` | 扩展 `statement.v1` 账期总计字段并新增 `statement.import` 命令 | 阶段 4 | **硬约束中枢** |
| 2.2 P1-A | `P1-12` | 单笔消费支持无手续费修改实际归属账期并联动重算 | 阶段 4 | 痛点 ② |
| 2.2 P1-A | `CL-5` | 云端对账领回提供「对账结果摘要 + 建议调整」双层视图 | 阶段 5 | **硬约束终点** |
| 2.2 P1-A | `P1-1` | 账期级「核对本期应付总额」快捷流程（受 `D-17` 控制） | 阶段 5 | **硬约束终点** |
| 2.2 P1-A | `P1-2` | 本地算准时「总额一致，直接确认」，有差额转排查 | 阶段 5 | 痛点 ② |
| 2.2 P1-A | `P1-3` | 已核对应付总额反哺银行扣款备款与现金流预测 | 阶段 5 | 痛点 ③ |
| 2.2 P1-A | `P1-10` | 账单页本地差额快检（未定方式/边界日消费）与差额优先展示 | 阶段 4 | 受 `U-11` 控制 |
| 2.3 P1-B | `P1-4` | 还款页按账单预填总额，微调实扣不清空本金 | 阶段 6 | 受 `D-16` 控制 |
| 2.3 P1-B | `P1-5` | 还款保存后现金流处理策略与后备抵扣语义优化 | 阶段 6 | 受 `D-13b` 控制 |
| 2.3 P1-B | `P1-6` | 实扣与账单不符时支持显式「差额待查」，不污染付款端手续费 | 阶段 6 | 痛点 ②④ |
| 2.3 P1-B | `P1-7` | 网贷循环额度支持账户级共同还款池及新增借入引导 | 阶段 6 | 痛点 ④ |
| 2.3 P1-B | `P1-8` | 信用卡与网贷详情首屏收敛为三大核心信息块 | 阶段 7 | 痛点 ⑤ |
| 2.3 P1-B | `P1-9` | 银行账户详情页内嵌未来待扣款列表与预测最低余额 | 阶段 7 | 痛点 ③ |
| 2.4 P1-C | `P2-1` | 结账日/还款日/扣款账户抽为账户级共享基础账期 | 阶段 3 | 痛点 ①④ |
| 2.4 P1-C | `P2-2` | 各模式规则默认继承账户账期，仅特殊时展开覆盖 | 阶段 3 | 痛点 ④ |
| 2.4 P1-C | `P2-3` | 新建信用卡一屏完成开卡、默认一次付、基础账期与可选额度 | 阶段 3 | 痛点 ① |
| 2.4 P1-C | `P2-4` | 建立/重算循环池按账期自动推算未来 N 期还款日 | 阶段 3 | 痛点 ④ |
| 2.5 P2 | `P2-5` | 额度管理提供「核实当前可用额度」自动反推占用基准 | 阶段 7 | 痛点 ⑥ |
| 2.5 P2 | `P2-6` | 5 项低频高门槛金融机制统一下沉至管理页二级折叠区 | 阶段 7 | 痛点 ⑤ |
| 2.5 P2 | `P2-7` | 流水核对提醒降噪与单账户开关 | 阶段 7 | 受 `U-9` 控制 |
| 2.5 P2 | `P2-8` | 同一账户分批导入重叠/分段流水顺畅合并去重 | 阶段 4 | 痛点 ② |
| 2.5 P2 | `P2-9` | 全局金融与核对晦涩术语替换为直白中日文日常表达 | 阶段 7 | 痛点 ⑤ |
| 2.6 边缘 | `P2-11` | 本地 CSV 转换送入流水核对通道 | **阶段 8（建议暂缓）** | 与云端转换重叠，低优 |
| 2.6 边缘 | `P2-12` | 分期与循环精算细项提供通用初值并收起至高级选项 | 阶段 3 | 痛点 ① |
| 2.7 云端 | `CL-1` | 同步新增/修改字段与命令能力到云端协议及交接包 | 阶段 2–6 随改 + 阶段 7 总检 | 贯穿门禁 |
| 2.7 云端 | `CL-3` | Web 工作台参考实现补充「账单截图对账」步骤卡片 | **阶段 8（建议暂缓）** | 仅参考 UI 文案，可随阶段 5 顺带做 |
| 2.7 云端 | `CL-4` | 从账单差额处发起云端对账时自动附带账户与本地摘要提示词 | 阶段 5 | 痛点 ② |

---

## 二、未决决策点影响分析与最晚拍板时点

以下 5 项在 `user-answers.md` 中尚未决定，计划对各选项均保留清晰分支，不预设结论：

| 决策项 | 可选方案 | 对范围、数据库、协议与工作量的具体影响 | 最晚决定时点 |
|---|---|---|---|
| **`U-11`**<br>流水匹配容差策略 | **(a) 维持精确匹配 + 疑似差额候选区**（同账户同方向，日期 ±5 天或金额接近排前供一键绑定）<br>**(b) 可选容差自动匹配开关**（如允许 ±3 天入账延迟匹配并标「日期差异已匹配」） | 影响 **阶段 4（`P1-10`）**：<br>• 选 **(a)**：`StatementMatching.kt:12-40` 核心精确算法零改动，完全符合 `docs/product-design.md:454`「不自动放宽日期匹配规则」，仅在未匹配列表加候选评分与一键关联，约 +80 行代码，零回归风险。<br>• 选 **(b)**：需改写贪心匹配两轮优先级（同日精确优先、±N 天次之）、增加批次或账本级开关、修订 `product-design.md:454` 并补充多笔碰撞边界单测，约 +180 行代码。 | **阶段 4 开工前** |
| **`D-17`**<br>账期级总额核对落地形态 | **(a) 独立持久化「平台请求总额」实体**（新表记录账期应付总额与确认状态）<br>**(b) 纯聚合视图与批量确认快捷入口**（不建新表，总额一致批量确认 `financial_bills`，有差额仅实时算差额引导排查）<br>**(c) 轻量折中账期核对表**（仅存 `(bookId, accountId, paymentDate, confirmedTotalMinor)` 供持久化显示与 `P1-3` 正差额兜底备款，不造新债务生命周期） | **对全计划工作量影响最大**，涉及 **阶段 4（`P1-11`）** 与 **阶段 5（`P1-1/P1-3/CL-5`）**：<br>• 选 **(a)**：需新增 Room 表、`FinancialGraph`、`CommandUndoJournal`（`deleteOrder`/`names`）、新云端命令及防双重计债去重逻辑，阶段 5 工作量约增加 50%，且产生额外迁移。<br>• 选 **(b)**：**零新表、零新金融命令**（直接发多条 `financialBill.confirm`），无双重计债风险，工作量最省；但明细未补齐前，`P1-3` 只能标「尚有未核清账单差额」而不能把未拆清差额计入银行确定扣款额。<br>• 选 **(c)**：1 张极简 5 列表 + 1 个轻量命令，既能让 `P1-3` 在明细未清时按 `max(confirmedTotal, knownBillsTotal)` 准确兜底银行备款，又无需维护复杂清偿分配。 | **阶段 4 开工前**<br>*(若希望全周期只做一次 DB 迁移 `42→43`，建议在阶段 2 前一并拍板)* |
| **`D-13b`**<br>已付未确认清偿对现金流影响 | **(a) 保存还款即默认扣减备款**（`platformConfirmed=false` 也减现金流缺口，旁注含待确认）<br>**(b) 维持保守口径仅改说明文案**<br>**(a′) 明确分配即扣减，仅未明差额待核对** | 影响 **阶段 6（`P1-5`）**，不涉及 DB 表结构或云端协议：<br>• **代码核查重要事实**：`FinancialPredictionFacts.kt:46-55` 现行代码对「同币种且本金/利息/费用均非空且合计 ≤ 实扣净额」的未确认还款**已经**返回 `pendingAllocationTrusted = true` 并扣减了 `cashRequiredMinor`；过去用户付款后仍报缺口，主因是旧编辑器改实扣清空了本金（`FinancialRepaymentState.kt:51`）导致拆分残缺。<br>• 选 **(a)** 放宽至未拆清也按同币种实扣抵扣；选 **(b)** 改为所有未确认均不抵扣或维持严苛条件；选 **(a′)** 配合 `P1-4/P1-6` 修好预填拆分后即天然消除假缺口，仅对跨币种未填实收保留待核对。 | **阶段 6 开工前** |
| **`D-16`**<br>一步还款中平台确认语义形式 | **(a) 保留显式勾选框，从账单进入且金额一致时默认勾选**（草稿恢复不自动勾选）<br>**(b) 同币种按账单全额还款隐藏勾选框，主按钮合为「确认已按账单结清」**，次级入口切「仅记扣款待确认」 | 影响 **阶段 6（`P0-13`、`P1-4`）** 的 `FinancialRepaymentEditor.kt:44-56,132-152` 与 `FinancialRepaymentFlowTest`：<br>• 选 **(a)**：保留 `repayment-confirmed` 标签与 `implementation-spec.md:65` 勾选模型，改动最小。<br>• 选 **(b)**：常规还款少看一个开关，但需区分单目标同币种全额态与展开态，并更新仪器测试交互路径。<br>• 无论选哪项，云端 `financialRepayment.save/.confirm` 的 `ConfirmationRequirement` 人工确认门禁保持不变。 | **阶段 6 开工前** |
| **`U-9`**<br>首页流水核对提醒去留 | **(a) 保留首页单行聚合提醒 + 单账户关闭开关**<br>**(b) 彻底移出首页，仅在账户页/账户详情静态显示**<br>**(c) 新增首页提醒总开关且默认关闭** | 影响 **阶段 7（`P2-7`）** 的 `HomeStatementDue.kt:31-78`、`AccountsScreen.kt` 及 `StatementDueFlowTest`：<br>• 阶段 2 做 DB `42→43` 时可先行在 `accounts` 表预留 `statementReminderEnabled INTEGER NOT NULL DEFAULT 1`（无副作用），阶段 7 按 `(a)/(b)/(c)` 任选其一仅需调整 UI 挂载点与 `AppPreferences`，半天内差异。 | **阶段 7 开工前** |

---

## 三、分阶段详细实施方案

> **统一数据库演进约定**：当前 `YohakuDatabase.kt:147` 为 `DATABASE_VERSION = 42`（`exportSchema = true`）。阶段 1 不改表；**阶段 2 集中执行 `MIGRATION_42_43`**，一次性合入各阶段确定需要的全部列（避免每阶段升版本号写多段碎片迁移）；若 `D-17` 选 `(a)` 或 `(c)` 且在阶段 2 后才拍板，再于阶段 5 增量执行 `MIGRATION_43_44`。所有新增表/列均须同步更新 `43.json`、`CommandUndoJournal.kt`、备份恢复测试。

---

### 阶段 1：预测保鲜、现金流诚实度与确认隔离（P0 止血 A）

- **目标与对应痛点**：覆盖 **`P0-1, P0-2, P0-3, P0-4, P0-6, P2-10`**。消除痛点 ②（确认一笔账单把同日其他未确认消费预测吞掉、过期一天预测直接归零）与痛点 ③（有已知缺口却因过期计划变成「暂未发现缺口」、未知附加费把本金也从备款里抹掉、封面下次还款卡在历史逾期日）。完成硬约束链起点 **`P0-3`**。
- **具体代码改动（已核实路径与行号）**：
  1. **`P0-1` 过期预测保留滚动估算**：
     - `android/app/src/main/java/com/yohaku/expensetracker/data/repository/FinancialPredictions.kt:55-63`：拆分 `stalePlanIds` 语义——因「规则变更、来源金额/期初变动、未接受迁移」导致的**数据失真**记入 `invalidatedPlanIds`；仅因 `it.date < today && !it.confirmed && s.billOutstanding(it).totalMinor > 0` 的账期记入独立的 `overdueUnconfirmedBillIds`，不再归入使整份计划失效的 `stalePlanIds`。
     - `android/app/src/main/java/com/yohaku/expensetracker/data/repository/CashTimeline.kt:28,55-76`：逾期未确认账期继续按 `maxOf(item.date, today)`（保留 `scheduledDate = item.date`）滚动计入今日备款并打上 `OVERDUE_UNCONFIRMED` 估算标记，不再将 `accountDeltaMinor` 置 `null`。
  2. **`P0-2` 多问题严重度优先级与封面/时间线同口径**：
     - `CashTimeline.kt:67-76`：重构 `issue` 判定顺序——先算确定性金额与已知本金下限，再叠加风险标签；即使同账户存在 `STALE_PLAN`（数据失真计划），其他正常账单与已知本金仍照常扣减余额，严禁因单条 `STALE_PLAN` 屏蔽已算出的真实缺口。
     - `FinancialAccountSummary.kt:29-36`：删除 `!b.confirmed && b.planId in stalePlanIds` 时直接令 `cashRequiredMinor = null` 的一刀切逻辑，与 `CashTimeline` 共用同一备款下限计算函数。
  3. **`P0-3` 账单确认隔离（硬约束起点）**：
     - `FinancialRepository.kt:159-181`（`previewFinancialBillConfirmation` / `commitFinancialBillConfirmation`）：确认单笔 `FinancialBillEntity` 仅更新该 `billId` 自身，核查并确保同账户同付款日其他 `CARD_ENTRY` / `POOL` 未确认账单保持活跃。
     - `FinancialPools.kt:155-160,178-187` 与 `ReconciledSchedule.kt:72-73,141-147`：核查循环池保留账单（`retained`）合并逻辑——某付款日保留了一笔已确认单笔账单时，同日尚未并入该账单的其他来源或池内新增消费仍须正常产出/保留各自待付额，不在同日聚合时静默吞并。
  4. **`P0-4` 追加费用未知时本金照常备款**：
     - `CardPayments.kt:106,111`、`FinancialObligations.kt:11-20`（`FinancialBillOutstanding`）、`FinancialAccountSummary.kt:9`、`CashTimeline.kt:67-69,88-90`：当 `additionalFeeUnknown`（如 `DEFERRED` 手续费留空）但 `principalMinor` 已知且 `> 0` 时，新增 `knownPrincipalFloorMinor` 参与 `cashRequiredMinor` 与 `CashTimeline` 扣款，同时置 `feePending = true`，界面金额旁显示「`+ 费用待补 / + 手数料未確定`」。
  5. **`P0-6` 封面下次还款聚焦未来最近一期**：
     - `FinancialAccountSummary.kt:19-23,44-46`：`nextCashPayment()` 拆为 `overdueRows`（`bill.date < asOf`）与 `upcomingRows`（`bill.date >= asOf`）。封面主日期/主金额优先取 `upcomingRows` 中最早付款日；`overdueRows` 汇总出逾期笔数与金额，在封面顶部渲染独立醒目逾期警示条（若无未来账期仅剩逾期，主区明确标「逾期未结清」而非伪装成下次计划）。
  6. **`P2-10` 现金流风险卡三要素并列展示**：
     - `FinancialOutlook.kt:11-28`：`AccountCashRisk` 实际上已算出 `currentGapMinor`、`firstRiskDate`、`firstGapMinor`、`incompleteDate`；问题出在 `FinancialOutlookViews.kt:49-60`（`CashRiskCards`）的 `when` 分支把 `risk.incompleteDate != null` 排在第一位，直接遮蔽了 `currentGapMinor` 和 `firstRiskDate`。改为多行并列：凡 `currentGapMinor > 0` 必显当前缺口；凡 `firstRiskDate != null` 必显首个预计缺口日与差额；若同时有 `incompleteDate != null` 追加「另有待补资料，实际缺口可能更大」副提示。
- **数据库迁移与备份**：**无表结构变更**（保持 `DATABASE_VERSION = 42`），备份与恢复零改动。
- **云端工作台连带改动**：云端协议与 schema 不变；`CommandFinanceViews.kt` 中涉及方案比较资金缺口摘要沿用 `FinancialPlanImpacts` 修正后的缺口口径，无需改字段名。
- **中日文与三主题 UI 要点**：
  - 新增文案统一走 `word(zh, ja)`（如「`+ 费用待补` / `+ 手数料未確定`」「`另有 N 笔逾期未处理` / `ほかに期限経過の未処理 N 件`」）。
  - `FinancialAccountOverview.kt:44-66` 逾期警示条与 `FinancialOutlookViews.kt:49-60` 风险卡按三主题独立样式呈现：`magazine` 用 `t.warm` 上下细线与大写 `OVERDUE` 眉标；`journal` 用朱红印章框与手写旁注线；`objects` 用暖色圆角警示托盘。
- **测试**：
  - 单元测试：`FinancialOutlookTest`（新增过期未确认账期滚动计入、已知缺口+过期计划并存、追加费用未知本金保底、封面未来还款日与逾期分离断言）、`FinancialPoolCalculationTest`（同日单笔确认不吞并其他预测）。
  - 仪器测试：`FinancialPredictionTest`、`FinancialOutlookFlowTest`、`FinancialProductionOverviewTest`；因改了封面逾期条与风险卡布局，对 `FinancialOutlookFlowTest` 跑一次 `looks=all visual=true` 在 S24 Ultra 尺寸下核对三主题×中日文风险卡与封面。
- **文档更新**：更新 `docs/implementation-spec.md` §1.2/§1.3（过期未确认账单滚动估算、追加费用未知时本金保底备款、封面下次还款与逾期分离口径）。
- **验收标准（用户场景）**：
  1. 信用卡账单日已过 2 天仍未收到账单确认时，首页和银行卡备款预测不会突然清零，而是继续按预计金额提醒今日需备款并标注「逾期未确认」。
  2. 银行卡余额 ¥10,000、下周确定要扣 ¥30,000，哪怕另一张卡有一份待重算旧计划，首页仍明确报出 ¥20,000 缺口，绝不显示「暂未发现资金缺口」。
  3. 同一还款日有 10 笔消费预测，先确认其中 1 笔分期金额后，其余 9 笔一次付预测依然完好保留在当期账单中。
  4. 录了一笔手续费未知的指定月一次付（本金 ¥50,000），备款预测至少算入 ¥50,000 并标「+ 费用待补」。

---

### 阶段 2：规则改后联动、待办拆分、卡片默认方式与补记带入（P0 止血 B）

- **目标与对应痛点**：覆盖 **`P0-5, P0-7, P0-8, P0-9, P0-10, P0-11, P0-12`**（连带 `CL-1`）。解决痛点 ①（每次刷卡都要手动选一次付）、痛点 ②（改完规则旧消费预测完全不动、账单去还款丢目标或日期、流水核对补记借贷要重填一遍）、痛点 ⑤（橙色警告卡把所有原因糊成一团）。
- **具体代码改动（已核实路径与行号）**：
  1. **`P0-11` 信用卡默认付款方式**：
     - `Entities.kt:15-16`（`AccountEntity`）：新增 `val defaultCardPaymentChoice: String? = null`（信用卡新建默认 `"SINGLE"`，存量信用卡迁移按已有最近规则/消费习惯或默认设为 `"SINGLE"` 可改）。
     - `NativeApp.kt:711-755`（`AccountEditor`）：`type == AccountType.CREDIT_CARD` 时展示「默认付款方式 / 既定の支払方法」选择器（新建默认预选「一次付 / 一括払い」）。
     - `EntryDefaults.kt:23-28`（`withRememberedCardPayment`）：优先读取目标信用卡的 `defaultCardPaymentChoice`；未设时才回退上次记忆或留空。
  2. **`P0-5` & `P0-12` 保存规则自动重算未确认未来预测 + 过去生效日追溯生成**：
     - `FinancialRepository.kt:44-83`（`previewFinancialRule` / `commitFinancialRule`）：改变第 81 行「不动既有账单快照」的静态行为——在同一事务内扫描本账户所有 `effectiveFrom` 覆盖范围内、`confirmed == false`、无 `repaymentAllocations`、无 `billAdjustments` 且未逾期的 `CARD_ENTRY` 预测计划及「因历史缺规则而未生成预测的已定方式消费」，调用 `CardPayments.syncCardPaymentPlan` 批量重算/补建预测，并将受影响笔数与日期差额纳入 `FinancialRuleReview` 预览摘要。对有活动循环池（`POOL`）且未确认未来期的账户，若参数完备同步重算未来未确认池账期，否则在预览页明确提示一键重算池。
     - **修正 `final-plan.md` 命令名笔误**：云端注册表并无 `financialRule.save`，实际命令为 `FinanceCommandAdapters.kt:60` 的 **`financialRule.addVersion`**（注册于 `CommandAdapters.kt:66`）；该适配器直接复用 `previewFinancialRule` / `commitFinancialRule`，天然获得同一事务联动与前后快照。
  3. **`P0-7` 账单发起还款完整带入目标、金额与计划还款日**：
     - `FinancialAccountOverview.kt:53`：修复 `onRepay(summary.next.singleOrNull()?.bill?.id)` 在同日多笔账单时退化为 `null` 的缺陷，改为向 `FinancialAccountScreen.kt:155` 传入 `summary.next.map { it.bill.id }.toSet()`（直接命中既有 `repayBills` 多目标预填通道）。
     - `FinancialRepaymentState.kt:68-75`（`repaymentDateDraft`）：当目标账单集合非空且共享同一计划付款日 `billDate` 时，预填日期取 `billDate`（而非一律 `today`），同时保留用户手改能力。
  4. **`P0-8` 流水核对「去补记」补齐借入并带入流水字段**：
     - `StatementDifferenceSheets.kt:97-139`（`StatementSupplementSheet`）：修复两处断层——① 银行账户入账分支（`!out && !card`，第 118–121 行）新增 `SupplementKind.BORROWING`（「借入到账 / 借入入金」）选项及负债账户选择；② 金融分支确认按钮（第 126–128 行）改为传递完整 `(kind, debtAccount, row)`。
     - `StatementsScreen.kt:144,162-164` 與 `StatementEntryDrafts.kt:7-51`：新增 `borrowingSeedFromStatementRow` / `repaymentSeedFromStatementRow`，将 `row.date`、金额、`accountId`（银行账户自动填为借入到账账户或还款实际扣款账户）及 `row.summary`（填入备注）传入 `FinancialBorrowingEditor` 与 `FinancialRepaymentEditor`。
  5. **`P0-9` & `P0-10` 橙色待办卡按原因拆分直达**：
     - `FinancialAccountSummary.kt:38-46` 與 `FinancialOutlook.kt:30-49`：将笼统的 `unscheduledCount` 拆成结构化待办项列表：`MISSING_BILLING_RULE`（缺基础账期规则 → 点按进规则编辑）、`MISSING_PAYMENT_CHOICE`（N 笔历史消费未选付款方式 → 点按进带筛选的消费补选列表/批量设一次付弹层）、`UNALLOCATED_OPENING`（期初欠款未归属 → 点按进期初/计划引导）、`STALE_OR_UNCONFIRMED_POOL`（循环池待重核 → 点按进循环池预览）。
     - `FinancialAccountOverview.kt:63,89-90,129-139` 與 `FinancialOverviewDesign.kt:43-59`：移除全部跳往 `onPlan` 的单一合并警告框，按独立原因逐条展示可点击修复行。
- **数据库迁移与备份（集中落地 `MIGRATION_42_43`）**：
  - `YohakuDatabase.kt:147,460`：`DATABASE_VERSION` 升至 **`43`**，编写 `MIGRATION_42_43`，集中合入确定性列（一次迁移到位）：
    - `accounts` 表新增：`defaultCardPaymentChoice TEXT`（存量 `CREDIT_CARD` 初始化为 `'SINGLE'`）、`baseBillingJson TEXT`（供阶段 3 `P2-1` 使用）、`statementReminderEnabled INTEGER NOT NULL DEFAULT 1`（供阶段 7 `P2-7` 使用）。
    - `events` 表新增：`cardBillingPaymentDateOverride TEXT`（供阶段 4 `P1-12` 单笔消费移期使用）。
    - `financial_repayments` 表新增：`unexplainedDiffMinor INTEGER`（供阶段 6 `P1-6` 实扣待查差额使用）。
  - 导出 Room schema 文件 `android/app/schemas/com.yohaku.expensetracker.data.db.YohakuDatabase/43.json`。
  - `CommandUndoJournal.kt:103-140`（`migratedRecord`）：为升级前保存的 `accounts` / `events` / `financial_repayments` 撤销快照补齐上述新列默认值，确保跨版本撤销不崩溃。
  - `BackupArchive.kt` / `BackupDatabase.kt`：`prepareRestore` 通过 `openYohakuDatabase` 自动执行 `MIGRATION_42_43`，v42 旧备份包可直接恢复为 v43。
- **云端工作台连带改动（`CL-1`）**：
  - `PlanningCommandAdapters.kt`（`account.create` / `account.update`）：支持可选字段 `defaultCardPaymentChoice`；信用卡创建省略该字段时与本机一致默认 `"SINGLE"`。
  - `FinanceCommandAdapters.kt`（`financialRule.addVersion`）：`StepEffect.objects` 自动包含联动重算或追溯生成的 `plan` / `bill` 前后快照；同步更新三处协议文档（`assets/yohaku-command-protocol-v1.md`、`docs/formats/yohaku-command-protocol-v1.md`、`docs/android-cloud-handoff-package/formats/yohaku-command-protocol-v1.md`）并运行 `CommandCapabilitiesTest` 刷新 schema。
- **中日文与三主题 UI 要点**：
  - 拆分后的待办行在三主题保持独立视觉：`magazine` 为编号细线索引行配右向箭头 `→`；`journal` 为带手写方框的待办清单；`objects` 为分色小圆点胶囊条。全部新增文案提供中日双语。
- **测试**：
  - 单元测试：`StatementEntryDraftsTest`（借入/还款补记种子映射）、`FinancialRepaymentStateTest`（多目标与计划付款日预填）、`CommandProtocolTest` & `CommandCapabilitiesTest`（`account.create` 默认付款方式与 `financialRule.addVersion` 联动快照）。
  - 仪器测试：`DatabaseUpgradeTest`（新增 42→43 迁移与旧撤销快照兼容断言）、`BackupRoundTripTest`、`FinancialRetroactiveTest` & `FinancialRuleModesFlowTest`（改规则自动重算未确认预测、生效日在过去追溯建预测）、`StatementFileWorkflowTest`（流水去补记借入/还款预填）；对 `FinancialOverview` 待办拆分与 `AccountEditor` 跑 `looks=all visual=true` 核验截图。
- **文档更新**：更新 `docs/product-design.md` §9.2/§9.3/§10.2、`docs/implementation-spec.md` §1.2/§1.3/§1.6 及三份云端协议文档。
- **验收标准（用户场景）**：
  1. 新建信用卡后直接记消费，付款方式已自动选好「一次付」，无需每次手选；在卡片编辑页可随时改成「采用自动循环」或其他默认项。
  2. 先记了 5 笔一次付消费、后去补填或修改卡片结账日/还款日规则，保存规则后这 5 笔未确认消费的预计扣款日当场全部自动更新，无需逐笔点开重存。
  3. 银行流水核对发现一笔未记的网贷放款入账或信用卡扣款，点「去补记」可直接选「借入到账」或「记录还款」，日期、金额、银行卡和流水摘要已自动填好。
  4. 信用卡详情顶部的待办提醒清楚分列「未配置账期规则」「有 3 笔消费未定付款方式」等具体条目，点哪条就直接打开对应的处理页。

---

### 阶段 3：精算通用初值、账户共享账期、一屏建卡与循环池自动排期（P1-C + P2-12）

- **目标与对应痛点**：覆盖 **`P2-12, P2-1, P2-2, P2-3, P2-4`**（连带 `CL-1`）。彻底解决痛点 ①（新建卡片像填银行后台精算表）与痛点 ④（一次付/分期/循环重复填三遍结账日还款日、建循环池还要拿日历手算未来 12 个月日期）。同时为阶段 6 网贷共同还款池铺好账期与自动排期底座。
- **具体代码改动（已核实路径与行号）**：
  1. **`P2-1` & `P2-2` 账户级共享账期与模式继承**：
     - `FinancialRules.kt:47-63,161`：定义可复用的 `AccountBaseBilling`（`closingDay`, `closingBoundary`, `paymentMonthOffset`, `paymentDay`, `paymentAccountId`），存入 `AccountEntity.baseBillingJson`；并为 `CREDIT_LINE`（循环贷款）开放可选 `billing` 解析支持。
     - `FinancialRuleEditor.kt:78-87,115-135`：编辑 `SINGLE` / `INSTALLMENT` / `REVOLVING` / `CREDIT_LINE` 规则时，默认显示「继承本账户基础账期（每月 X 日结账 → 次月 Y 日从 Z 卡扣款）」，提供「单独覆盖本模式账期」折叠开关；修改账户级基础账期时，通过阶段 2 的重算管线自动同步继承该账期的各模式新版本及未确认未来预测。
  2. **`P2-3` 新建信用卡一屏极简建卡**：
     - `NativeApp.kt:711-755`（`AccountEditor`）：新建 `CREDIT_CARD` 时，在同一屏幕内分区集成：① 基本信息（名称、币种、期初欠款）；② 默认付款方式（默认「一次付」）；③ 基础账期（结账日、还款日、扣款银行账户，填完保存即在同一事务内写入 `AccountEntity` + 自动创建初始 `SINGLE` v1 规则版本！）；④ 可选「总额度」（填了即同步写入初始 `CreditLimitConfigEntity`，留空不阻断）。
  3. **`P2-12` 分期与循环精算细项提供通用初值并折叠**：
     - `FinancialRuleEditor.kt:136-200`：新建 `INSTALLMENT` 或 `REVOLVING` / `CREDIT_LINE` 规则草稿时，主视图仅保留核心必填项（分期：支持期数 + 费率/每百元手续费；循环：年率 + 每月还款方式与金额）；将其余精算项预填行业通用初值（按日计费 `DAILY`、逐日事件余额 `EVENT_BALANCE`、年度 `365` 天、含首不含尾或常规端点、账期合计舍去小数 `PERIOD_TOTAL + DOWN`、尾差归首期 `FIRST`、先费用后本金 `FEES_FIRST`）并收起至「高级计费与取整细则（已填通用初值，与账单有 1 円尾差时再调）」，并在预览页注明「含通用初值，可随时按实际账单微调」。
     - **合规核查**：通用初值按计算结构给默认项，**不按卡名或机构名推断任何费率或日期**，严守 `product-design.md:330` 无机构预设原则。
  4. **`P2-4` 循环池按账期自动推算未来 N 期还款日**：
     - `FinancialPoolEditor.kt:61,125-147` 与 `FinancialPools.kt`：新增 `generatePoolScheduleDates(billing, retainedDates, horizonMonths = 12, maxPeriods = 24)`——只要账户或规则已有 `billing`（结账日+还款日），打开循环池新建/重算页即自动推算未来 12 期（或至预计结清期）还款日并自动并入 `retainedDates`（满足 `pool.retainedDates` 校验），主界面显示「自动排期至 YYYY-MM（共 N 期）」，原有的逗号分隔手填日期框收进「手动微调各期实际扣款日（节假日顺延等）」折叠区。
- **数据库迁移与备份**：复用阶段 2 已在 `MIGRATION_42_43` 预留的 `accounts.baseBillingJson` 列，无需新增数据库版本。
- **云端工作台连带改动（`CL-1`）**：
  - `PlanningCommandAdapters.kt`（`account.create` / `account.update`）：支持可选结构化 `baseBilling` 與初始 `creditLimitMinor`，一条命令即可完成建卡+初始一次付规则；`FinanceCommandAdapters.kt`（`financialPool.save`）在 `paymentDates` 省略时支持 `autoGenerateMonths` 按账户账期自动推算。更新协议说明并跑 `CommandCapabilitiesTest`。
- **中日文与三主题 UI 要点**：
  - 一屏建卡与规则编辑的「高级计费细则」折叠栏按三主题设计：`magazine` 用细线栏配 `ADVANCED PARAMETERS` 小字与 `+ / −`；`journal` 用虚线折叠便签条；`objects` 用浅色圆角抽屉卡。在 S24 Ultra（384×832dp）核验建卡表单展开键盘时的滚动与底部固定保存栏避让。
- **测试**：
  - 单元测试：`FinancialRuleDraftTest`（通用初值填充、继承/覆盖账户共享账期）、`FinancialPoolCalculationTest`（自动生成未来期数日期且保留确认/逾期日期）。
  - 仪器测试：`UiShellFlowTest`（一屏建卡自动产出 `SINGLE` 规则与可选额度）、`FinancialPoolFlowTest`、`FinancialRuleModesFlowTest`；跑 `looks=all visual=true` 检查建卡页、精简后的规则编辑页与循环池自动排期页六外观截图。
- **文档更新**：更新 `docs/product-design.md` §9.2、`docs/implementation-spec.md` §1.2、`docs/ui-implementation-map.md` UI16/账户编辑章节及云端协议文档。
- **验收标准（用户场景）**：
  1. 新建一张信用卡，在一屏内填好卡名、结账日 15 日、次月 10 日从三菱 UFJ 扣款并点保存，不用再进四层菜单配规则，立刻就能记账并看到准确的下次扣款预测。
  2. 给同一张卡补配分期或リボ规则时，结账日、还款日和扣款卡已自动继承，且只需填年率/每月还款额即可预览保存，不用面对十几个取整与计息端点下拉框。
  3. 新建或重算循环还款计划时，系统已按还款日自动排好未来各月账期，不再需要手敲一长串 `2026-12-10, 2027-01-10...`。

---

### 阶段 4：流水协议扩展、消费级无费移期与差额快检（P1-A 上半）

- **目标与对应痛点**：覆盖 **`P1-11, P1-12, P1-10, P2-8, CL-2`**（前置已完成阶段 1 `P0-3`；开工前需拍板 **`U-11`**，建议同步拍板 **`D-17`**）。解决痛点 ② 中「商户晚请款滑到下月却改不动」「120 笔账单差 ¥3,200 像大海捞针」「分多页截图导出重叠区间每次被拦」「账单对不上时找不到去哪传截图核对」。完成硬约束链中枢 **`P1-11`**。
- **具体代码改动（已核实路径与行号）**：
  1. **`P1-11` 扩展 `statement.v1` 协议并新增 `statement.import` 云端命令（硬约束中枢）**：
     - `FileProtocols.kt:12-26,33-65`：在 `StatementInfo`（第 19–20 行已有 `principal`, `fees`, `total`, `payment_date`）向后兼容地新增可选字段：`billing_period_start: String? = null`、`billing_period_end: String? = null`、`closing_date: String? = null`、`minimum_payment: FileMoney? = null`；在 `StatementRow` 新增可选 `billing_date: String? = null`（当消费发生日与入账计费日分离时同时保留两者）。校验日期格式与币种一致性，老格式 JSON 完全兼容。
     - `FileCommandAdapters.kt:23-78` 與 `CommandAdapters.kt:55`：新增 **`statement.import`** 命令适配器（允许云端在同一 `yohaku.command_plan.v1` 方案包内既导入转换好的 `StatementFile` 批次并自动执行 `StatementMatching` 生成核对差异，又在同一方案后续步骤附上建议确认/移期/补记命令！），写入 `CommandUndoJournal` 支持随云端方案整包撤销。
  2. **`P1-12` 单笔消费级无手续费归属账期调整**：
     - `Entities.kt:33-44`（使用阶段 2 已合入的 `events.cardBillingPaymentDateOverride`）、`CardPaymentFields.kt:22-31`、`CardPayments.kt:54-109`：对于信用卡消费（尤其 `SINGLE` 一次付因商户延迟请款跨过结账日滑入下一期，或提前入账），在消费详情/编辑及账单行快捷菜单提供「调整本期归属还款日 / 請求月を変更」（默认列出按规则推算的相邻上一期/下一期还款日及自定义日期，不收手续费、不创建复杂 `FinancialArrangement` 办理历史），保存后直接更新该消费的 `CARD_ENTRY` 未确认账单日期并刷新现金流。若原账单已确认或已关联还款，要求用户先解除确认或提示不可静默移期。
  3. **`P1-10` 账单页本地差额快检与逐行比对视图（结合 `U-11`）**：
     - `FinancialAccountScreen.kt`（账单页）与 `StatementsScreen.kt:42-135`：
       - 无外部流水时，在账单页顶部提供「账单金额对不上？快速排查」，自动高亮两类高频嫌疑项：① 本账期前后 ±5 天（结账日边界窗口）的消费（一键点「移到下期 / 移入本期」即调 `P1-12`）；② 尚未确认付款方式的消费。
       - 已导入外部流水时，核对页默认置顶全部差异行（「仅流水有」「仅本地记账有」「金额/日期待确认」），已匹配项默认折叠为单行「已匹配 N 笔（点击展开）」。若 `U-11` 选 `(a)`，在未匹配行下方计算同方向 ±5 天或同额疑似候选供一键配对；若选 `(b)`，在 `StatementMatching.kt:12-40` 增加可选容差匹配开关。
  4. **`P2-8` 重叠/分段流水顺畅合并去重**：
     - `FileWorkflowRepository.kt:31-76` 與 `StatementImportScreen.kt:57-60`：同一账户分多次导入同一账期的多张截图或分段流水时，自动按 `(date, direction, amountMinor, normalizedSummary, externalId)` 识别跨批次已存在且已匹配/已导入的重复流水行；预览页直接显示「新增 M 笔，自动跳过已导入重复 K 笔」，不再要求每次手动打开阻断式重叠开关才让点确认（仍保留「全部原样保留（同日同额真实多笔）」切回开关防误杀）。
  5. **`CL-2` 账单差额处直达云端对账入口**：
     - `FinancialAccountOverview.kt` 與 `FinancialAccountScreen.kt`（账单页差额提示区/核对弹层）：新增显式操作按钮「上传账单截图核对明细 / 請求スクショで明細照合」，点击写入扩展后的 `vm.statementImportSeed`（携带 `bookId`, `accountId`, `periodStart`, `periodEnd`, `paymentDate`, `localTotalMinor`）并跳转 `statement-import`。
- **数据库迁移与备份**：`events.cardBillingPaymentDateOverride` 已在阶段 2 `MIGRATION_42_43` 落库；若此时已拍板 `D-17` 选 `(a)` 或 `(c)`，可在本阶段或阶段 5 增加对应表迁移。
- **云端工作台连带改动（`CL-1` 重点阶段）**：
  - 同步更新 **3 份 `statement.v1.schema.json`**（`docs/formats/`、`docs/android-cloud-handoff-package/formats/`、`docs/mcp-implementation-handoff-package/reference/lib/formats/`）及 `docs/mcp-implementation-handoff-package/reference/lib/protocol.ts:48-55` 校验逻辑。
  - 新增 `statement.import`（及 `entry.update` 新增 `cardBillingPaymentDateOverride` 字段）后，更新 `CommandCapabilitiesTest.kt:17,20` 的能力总数断言，运行 `-Dyohaku.updateCapabilities=true` 重新生成两处 `capabilities.valid.json` 与 `command-plan.v1.schema.json`，同步三处 `yohaku-command-protocol-v1.md`，并跑通 `node docs/mcp-implementation-handoff-package/contract-test.mjs`。
- **中日文与三主题 UI 要点**：
  - 边界日消费快检卡、一键移期菜单及核对页「差异置顶 + 已匹配折叠」列表分别按 `magazine`（双栏对照表与细线折叠头）、`journal`（红笔批注签与虚线折叠栏）、`objects`（差额色块胶囊与圆角收纳夹）独立绘制。
- **测试**：
  - 单元测试：`FileProtocolsTest`（扩展 `statement_info` 与向后兼容）、`CommandCapabilitiesTest`、`CommandProtocolTest`（`statement.import` 预览/提交/整包撤销）、`CloudContractTest`、`node docs/mcp-implementation-handoff-package/contract-test.mjs`。
  - 仪器测试：`StatementFileWorkflowTest`、`StatementReviewStorageTest`、`FinancialFlowTest`（单笔消费移期联动账单与现金流）；跑 `looks=all visual=true` 核验账单快检区、移期弹层与流水差异置顶页截图。
- **文档更新**：更新 `docs/formats/README.md`、三处 `statement.v1.schema.json`、三处 `yohaku-command-protocol-v1.md`、`docs/product-design.md` §9.3/§10.2、`docs/plans/cloud-command-coverage.md`。
- **验收标准（用户场景）**：
  1. 月末 15 日结账日当天刷的一笔 ¥4,500 消费实际上滑到了下月账单，点开这笔消费或账单快检区的「移到下期」一键改归属期，本月预计账单立减 ¥4,500、下月立增 ¥4,500，无需走繁琐的变更手续。
  2. 长账单分 3 张截图导入时，系统自动识别交界处重叠的那 2 笔并默认跳过重复，一键即可并入核对。
  3. 核对 100 笔流水时，已对上的 97 笔自动收起，屏幕第一眼只列出那 3 笔漏记或金额不符的记录；在账单页看到总额对不上时，手边就有按钮直达云端传图对账。

---

### 阶段 5：云端截图对账引导、领回双层衔接与整期应付核验（P1-A 下半）

- **目标与对应痛点**：覆盖 **`CL-4, CL-5, P1-1, P1-2, P1-3`**（前置已完成阶段 4 `P1-11`；开工前须拍板 **`D-17`**）。完成硬约束链终点 **`CL-5 / P1-1`**，彻底打通痛点 ②「出账后总额核对 → 差额传图给云端 → 领回人话摘要一键确认」与痛点 ③「确认后的整期总额反哺银行备款预测」。
- **具体代码改动（已核实路径与行号）**：
  1. **`CL-4` 差额处发起云端对账自动拼装本地上下文提示词**：
     - `CloudScreens.kt:250-360`（`CloudStatementHandoff` / 云端任务创建）与 `CloudRepository.kt:240-290`：消费阶段 4 传入的扩展 `StatementImportSeed`，当从某账户某账期发起对账时，自动为云端任务预填结构化上下文摘要（目标账户 ID 与名称、账期起止日、还款日、本地已记笔数与预计总额、用户刚填写的平台账单总额差额）及推荐指令模板（「请识别附件账单截图，输出 `statement.import` 核对文件并对比本地账目给出漏记补录、跨期移期或账单确认方案」），用户只需选截图点发送。
  2. **`CL-5` 云端对账领回「对账结果摘要 + 建议调整清单」双层衔接视图（硬约束终点）**：
     - `CommandScreens.kt:120-290` 與 `CommandEffectViews.kt` / `CommandFinanceViews.kt`：当领回的 `yohaku.command_plan.v1` 含 `statement.import` 或账单核对组合步骤时，不再一上来平铺底层 JSON 前后对象 diff，而是顶层先渲染**第一层「对账结果摘要卡」**（账单总额 vs 本地原总额、已自动匹配 N 笔、发现漏记 X 笔 / 跨期 Y 笔 / 手续费差异 Z 笔、执行后预计账单差额是否归零），紧接**第二层「待确认调整清单」**（按人话分列「补记消费」「移至下期」「确认账单金额」），底部保留「展开逐项底层完整前后快照」入口与既有 `ConfirmationRequirement` 事实确认勾选，严守整包原子执行与可撤销底线。
  3. **`P1-1`、`P1-2`、`P1-3` 账期级应付总额核对、一致直通确认与银行备款联动（按 `D-17` 分支落地）**：
     - `FinancialAccountOverview.kt` 與 `FinancialAccountScreen.kt`（账单页当期汇总头）：新增「核对本期账单总额 / 当期の請求総額を確認」主操作弹层，展示本地推算的当期合计（本金 + 费用）并供用户输入发卡行 App 显示的真实应付总额：
       - **当输入总额 == 本地预计总额（`P1-2`）**：显示绿色「金额完全一致！」，主按钮「直接确认本期全部 N 笔账单」，点按即在同一事务内批量确认该付款日全部未确认账单（无需逐笔点 40 次确认）。
       - **当输入总额 != 本地预计总额（`P1-1`）**：立即醒目算出差额（如 `相差 +¥3,200`），同屏并列三个动作：① 本地快检边界日/未定方式消费（跳 `P1-10`）；② 上传账单截图交给云端逐笔找差额（跳 `CL-2 / CL-4`）；③ 暂存平台应付总额供备款参考（若 `D-17` 选 `(a)` 或 `(c)`）。
       - **银行备款与现金流反哺（`P1-3`）**：已批量确认的账单直接作为确定性扣款进入 `CashTimeline` 与 `FinancialAccountSummary`；若 `D-17` 选 `(a)/(c)` 且平台已确认总额大于本地当前已列明细合计，将正差额作为「已核实账单待拆差额」计入该还款日扣款银行的备款需求（防止银行卡少备钱），一旦后续补记或移期使明细追平，差额自动消退不重复计入；若 `D-17` 选 `(b)`，在银行备款卡与封面明确标注「本地已列 ¥X（与你核对的账单总额尚差 ¥Y 待排查）」。
- **数据库迁移与备份**：
  - 若 `D-17` 选 `(b)`：**无 DB 变更**。
  - 若 `D-17` 选 `(c)` 或 `(a)`（且未在阶段 2 合并）：执行 `MIGRATION_43_44` 新增对应账期核对表（含 `bookId` 外键级联删除），同步加入 `YohakuDatabase.kt`、`FinancialDao.kt`（`FinancialGraph`）、`CommandUndoJournal.kt`（`deleteOrder` 与 `names`），导出 `44.json` 并补齐 `DatabaseUpgradeTest` 与 `BackupRoundTripTest`。
- **云端工作台连带改动（`CL-1`）**：
  - 更新 `android/app/src/main/assets/yohaku-command-protocol-v1.md`（及 `docs/formats/`、`docs/android-cloud-handoff-package/formats/` 副本）中的「账单截图对账组合方案规范」，指导云端 AI 在一次 `command_plan` 中组合输出 `statement.import` + 差异修正步骤。若 `D-17` 选 `(a)/(c)` 新增了账期总额确认命令，同步注册并刷新 `CommandCapabilitiesTest`。
- **中日文与三主题 UI 要点**：
  - 领回页的「对账结果摘要卡」与「账期总额核对弹层」在三主题差异化表达：`magazine` 用对账单式双栏合计线与 `STATEMENT CHECK` 刊头；`journal` 用手账对勾印章与双横线红蓝差额批注；`objects` 用票根式上下分格卡片。
- **测试**：
  - 单元测试：`FinancialOutlookTest`（`P1-3` 确认总额对银行备款与现金流缺口的联动，验证绝不与逐笔账单双重扣减）、`CloudContractTest`、`CommandProtocolTest`。
  - 仪器测试：`FinancialReconciliationFlowTest`、`StatementFileWorkflowTest`、新增或扩展云端对账领回双层视图 UI 测试；跑 `looks=all visual=true` 检查总额核对弹层与云端领回摘要页六外观截图。
- **文档更新**：更新 `docs/product-design.md` §9.3/§10.1–10.2、`docs/implementation-spec.md` §1.3、三处云端协议文档及 `docs/mcp-implementation-handoff-package/README.md`。
- **验收标准（用户场景）**：
  1. 出账日打开信用卡，点「核对本期账单总额」输入银行 App 上的 ¥86,400：若和本地算的一分不差，点一下就能把当期几十笔消费账单全部标为已确认。
  2. 若差了 ¥3,200，点「上传账单截图核对」发给云端，领回方案时第一眼看到的是「核对 42 笔：39 笔一致、漏记 2 笔便利店消费、1 笔亚马逊跨期顺延，采纳后账单完全吻合」的清晰清单，确认执行后账单与银行备款全部对齐。

---

### 阶段 6：一步清偿、实扣待查差额、后备抵扣与网贷共同还款（P1-B 上半）

- **目标与对应痛点**：覆盖 **`P0-13, P1-4, P1-5, P1-6, P1-7`**（前置已完成阶段 3 `P2-1/P2-4`；开工前须拍板 **`D-13b`** 与 **`D-16`**）。解决痛点 ② & ④ 中「去还款点进去还要手填一遍、微调实扣金额直接把本金清空」「扣款差几块钱只能硬塞进手续费」「国内网贷多笔借入合并月供却被迫按单笔建多套计划」。
- **具体代码改动（已核实路径与行号）**：
  1. **`P0-13` & `P1-4` 账单发起一步清偿与实扣微调不清空本金**：
     - `FinancialRepaymentState.kt:17-36,49-65`：改造 `withPaid`（第 49–65 行）——彻底移除第 51 行「同币种实扣偏离建议值时将 `principal = ""` 清空」的惩罚性逻辑！保留预填的已知待付本金与平台费用：当用户微调同币种实扣金额时，不要抹掉本金，而是实时算出 `diffMinor = paidNetMinor - (principalMinor + interestMinor + feeMinor)`，供用户在下方一键选择差额归属（归入利息/手续费、改为部分还本金、或记为「差额待查」）。
     - `FinancialRepaymentEditor.kt:38-56,88-152`：当从已确定金额的同币种账单进入还款时，首屏精简为「付款账户 + 预填实扣总额 + 扣款日期 + 结清状态（按 `D-16` 选 `(a)` 默认勾选框或 `(b)` 直通结清主按钮）」，隐藏跨币种、已有转账关联、手拆本息费等折叠面板；只有用户点「金额与账单不同 / 跨币种还款 / 展开明细」或修改了实扣金额出现差额时才自动滑开差额处理区。草稿恢复仍遵守不静默恢复已结清勾选的防误触规则。
  2. **`P1-6` 实扣不符显式支持「差额待查」（不污染 `sourceFeeMinor`）**：
     - `FinancialLedgerEntities.kt:27-32`（使用阶段 2 `MIGRATION_42_43` 已合入的 `financial_repayments.unexplainedDiffMinor: Long? = null`）、`FinancialLedgerRepository.kt:110-175`、`RepaymentAllocationValidation.kt:17-29`：当同币种实扣金额与已填本息费合计不一致且用户选择「暂记为待查差额」时，将差额存入 `unexplainedDiffMinor`（严禁塞入 `sourceFeeMinor` 伪造银行转账手续费），允许保存实际扣款（此时强制 `platformConfirmed = false` 标为「已扣款 · 含 ¥X 差额待查」），并在还款记录与管理待办中提供后续补拆清的入口。
  3. **`P1-5` 未确认还款对现金流与备款的抵扣优化（按 `D-13b` 落地）**：
     - `FinancialPredictionFacts.kt:45-55`、`FinancialObligations.kt:11-20`、`FinancialAccountSummary.kt:12-36`：按拍板的 `D-13b` 调整 `pendingAllocationTrusted` 与 `cashRequiredMinor` 扣减规则，并在账单行与封面清楚区分「仍需从银行备款 ¥0（已扣款 ¥X 待平台入账确认）」，消除「明明扣完钱了还报银行卡缺钱」。
  4. **`P1-7` 网贷循环额度共同还款池及新增借入引导**：
     - `FinancialLedgerEditor.kt:22,35`（`BorrowingDraft`）：在循环额度为主的网贷账户（已有 `CREDIT_LINE` 规则或已有循环池）点「记录借入」时，默认选中 `CREDIT_LINE`（「循环额度借入」）而非一律默认 `FIXED_LOAN`；保存 `CREDIT_LINE` 借入后，若本账户已有活动循环池，自动将该笔借入纳入池本金并提示一键重算池月供（若尚未建池，引导「建立本平台共同月供计划」，直接复用阶段 3 的账户账期与自动排期 `P2-1/P2-4`）。
     - `FinancialAccountScreen.kt:180-205`：在网贷账户计划页与引导层用直白语言区分「多笔借入合并每月还一笔（循环额度共同还款）」与「每笔借条单独算期数（独立固定分期）」。
- **数据库迁移与备份**：`financial_repayments.unexplainedDiffMinor` 已在阶段 2 `MIGRATION_42_43` 合入；补充 `BackupRoundTripTest` 含 `unexplainedDiffMinor` 记录的备份恢复验证。
- **云端工作台连带改动（`CL-1`）**：
  - `LedgerCommandAdapters.kt:85-156`（`financialRepayment.save` / `financialRepayment.confirm`）与 `CommandFinanceViews.kt:27-72`：支持可选 `unexplainedDiff` 字段并在 `financeFieldLabels` 增加 `("待查差额" to "要確認の差額")` 双语展示；云端命令仍保持原有 `ConfirmationRequirement` 不放宽。更新三处协议文档并跑 `CommandCapabilitiesTest`。
- **中日文与三主题 UI 要点**：
  - 精简后的一步还款首屏与「差额归属三选一」选择器按三主题独立构图（`magazine` 紧凑票据行、`journal` 账簿核销签、`objects` 圆角收纳面板），在 S24 Ultra 实测软键盘弹起修改实扣金额时不遮挡差额提示与底部预览按钮。
- **测试**：
  - 单元测试：`FinancialRepaymentStateTest`（预填、改实扣保留本金并算 `unexplainedDiff`、`D-16` 状态切换）、`FinancialPoolCalculationTest`（`CREDIT_LINE` 多笔借入并池按账期排期）、`FinancialOutlookTest`（`P1-5` 备款抵扣）。
  - 仪器测试：`FinancialRepaymentFlowTest`、`FinancialLedgerTest`、`FinancialPoolPaymentFlowTest`；跑 `looks=all visual=true` 检查一步还款页、差额待查态与网贷借入并池引导页六外观截图。
- **文档更新**：更新 `docs/product-design.md` §9.5、`docs/implementation-spec.md` §1.2/§1.3（第 68–70 行还款编辑器与 `withPaid` 规则更新为保留本金+显式差额待查）及云端协议文档。
- **验收标准（用户场景）**：
  1. 账单日扣款后点本期账单的「去还款」，账户、金额、日期和结清状态已全部填好，点「预览 → 确认保存」两下即完成销账，银行余额减少、账单标为已结清、备款归零。
  2. 若银行实际扣了 ¥50,120（比账单多 ¥120 暂不知是利息还是手续费），改完实扣金额后原 ¥50,000 本金不会被清空，点选「¥120 暂记差额待查」即可先把真实扣款存下，不虚增转账手续费。
  3. 在某国内网贷平台先后借了 3 笔钱且每月 20 日合并扣一笔月供，新借一笔循环额度借款后直接并入该平台共同还款计划自动刷新未来月供，无需维护 3 份独立还款表。

---

### 阶段 7：首屏精简、5 项低频下沉、额度基准核实、提醒降噪与术语白话化（P1-B 下半 + P2 收口）

- **目标与对应痛点**：覆盖 **`P1-8, P1-9, P2-5, P2-6, P2-7, P2-9, CL-1（全量收口审计）`**（开工前须拍板 **`U-9`**）。解决痛点 ⑤（一屏塞太多按钮与专业黑话、首页核对提醒烦人）、痛点 ③（银行卡详情看不到未来有哪些卡要来扣钱及扣完剩多少）、痛点 ⑥（中途开始记账导致卡片已用额度对不上真实卡面）。
- **具体代码改动（已核实路径与行号）**：
  1. **`P1-8` 负债账户总览收敛为三大核心块 + `P2-6` 5 项低频高门槛机制下沉**：
     - `FinancialAccountOverview.kt:35-175`：将信用卡与网贷「总览」严格收拢为三块：① **本期/下次应付卡**（日期、金额、扣款卡、核对总额/去还款主按钮及逾期条）；② **扣款账户备款状态行**（够不够扣、缺多少，点按跳对应银行卡详情）；③ **可用额度与待办摘要**（总额度/可用额进度及阶段 2 拆分后的待办行，无待办不占高）。把首屏原有的次级操作收进右上或卡片次级菜单。
     - `FinancialAccountScreen.kt:206-227`、`CreditLimitScreen.kt:63-105,211-253`、`FinancialPlanPages.kt:92-98`、`FinancialPoolEditor.kt:70-78`：将 `user-answers.md` 已拍板的 **5 项低频能力**（① 跨卡共享额度组、② 逐笔额度恢复确认、③ 已办理安排重核与版本历史、④ 未分配清偿的循环池份额手配、⑤ 额度与观测历史列表）统一移入「管理」页底部的折叠区「高级与低频维护 / 詳細・低頻度の管理」（默认收起；当某账户已启用共享额度或存在待重核记录时自动显示状态徽记，功能与数据零删减）。
  2. **`P1-9` 银行账户详情页内嵌未来待扣款与预测最低余额**：
     - `AccountsScreen.kt:155-260`（资金账户详情区 / `AccountDetailScreen`）：当查看 `BANK`（或被设为扣款源的资金账户）时，直接从 `CashTimeline`（默认未来 30 天，可切 60 天）提取绑定到该账户的待扣款日程（信用卡账单、网贷还款、周期固定支出），按日期列出每笔扣款后的预计余额及区间内**预测最低余额**；存在负值缺口时高亮首缺口日。
  3. **`P2-5` 额度管理「核实当前可用额度」一键反推占用基准**：
     - `CreditLimits.kt:131-168` 與 `CreditLimitScreen.kt:134-185`：在额度页顶部提供主操作「按银行 App 核实当前可用额度 / 現在の利用可能額で基準を合わせる」——用户只需输入银行 App 当前显示的真实可用额度（如总额度 ¥500,000，当前可用 ¥320,000），系统自动算出此刻真实占用基准 `¥180,000` 并同时写入 `CreditLimitConfigEntity` 的 `occupiedBaselineMinor`（基准日设为今日并打快照）与一条 `CreditLimitObservationEntity`，无需用户手算历史未清本金。
  4. **`P2-7` 流水核对提醒降噪与单账户开关（按 `U-9` 落地）**：
     - `StatementDue.kt:26-50`、`HomeStatementDue.kt:31-78`、`NativeApp.kt:711-755`（账户编辑页增加「到期提醒核对流水 / 明細照合のリマインド」开关，读写 `AccountEntity.statementReminderEnabled`）：按 `U-9` 拍板结果执行首页保留单行克制聚合 `(a)`、移至账户页静态角标 `(b)` 或新增默认关闭的首页总开关 `(c)`。
  5. **`P2-9` 全局金融与核对术语白话化**：
     - 全面梳理 `FinancialLabels.kt:6-160`、`CardPaymentFields.kt:13-39`、`FinancialAccountOverview.kt`、`StatementsScreen.kt`、`CommandFinanceViews.kt:20-41` 的中日文展示词（不改枚举值、数据库列名与 JSON 协议键名！）：例如中文彻底清理残留的未解释日文词（`締め日` → `结账日`，`ボーナス` → `奖金月`，`采用本卡自动循环还款设置` → `按卡片默认自动分期/循环`、`独立账单补充资料` → `账单汇总信息`、`未分配清偿` → `尚未指定去向的还款`、`平台已确认清偿` → `账单已结清`），日文同步检查自然日常表达。
  6. **`CL-1` 云端协议、命令覆盖率与交接包总收口审计**：
     - 核查阶段 2～6 所有新增字段（`defaultCardPaymentChoice`, `baseBilling`, `statementReminderEnabled`, `cardBillingPaymentDateOverride`, `unexplainedDiff` 等）及 `statement.import` 命令在 `CommandRegistry`、`CommandExports.kt`、三处 `yohaku-command-protocol-v1.md`、两处 `capabilities.valid.json` / `command-plan.v1.schema.json`、三处 `statement.v1.schema.json` 及 `docs/mcp-implementation-handoff-package/` 完全一致。
- **数据库迁移与备份**：`accounts.statementReminderEnabled` 已在阶段 2 `MIGRATION_42_43` 合入，无需额外迁移。
- **云端工作台连带改动**：`PlanningCommandAdapters.kt`（`account.update` 支持切换 `statementReminderEnabled`）；`FinanceCommandAdapters.kt`（`creditLimit.save` 支持传入 `currentAvailableMinor` 自动折算基准）；`CommandFinanceViews.kt` 同步白话化标签（保持「撤销这次批量转换记录」与「撤销整份云端方案」严格区分，遵守 `product-design.md:418`）。
- **中日文与三主题 UI 要点**：
  - 本阶段是全应用视觉收口关：银行详情「未来扣款日程」在 `magazine` 为编辑时间轴表格、在 `journal` 为手账日程横线页、在 `objects` 为带余额胶囊的收纳时间卡；在 S24 Ultra（`1080×2340 / density 450`）与窄屏（`320dp / fontScale 1.3`）全面检查首屏留白、折叠区层级与中日文折行。
- **测试**：
  - 单元测试：`StatementDueTest`（单账户开关过滤）、`FinancialDisplayFactsTest`、`FinancialNavigationTest`、`CommandCapabilitiesTest`、`CloudContractTest`、`node docs/mcp-implementation-handoff-package/contract-test.mjs`。
  - 仪器测试：`StatementDueFlowTest`、`FinancialScaleFlowTest`、`FinancialPlanPagesTest`、`UiShellFlowTest`、`DatabaseUpgradeTest`、`BackupRoundTripTest`；跑完整相关页面的 `looks=all visual=true` 六外观截图核验。
- **文档更新**：全面巡检并更新 `android/README.md`、`docs/product-design.md`、`docs/implementation-spec.md`、`docs/ui-implementation-map.md`、`docs/plans/cloud-command-coverage.md`、`docs/formats/README.md` 及两个 handoff package 的 README。
- **验收标准（用户场景）**：
  1. 点进信用卡或网贷详情，第一屏清爽只有「下次还多少、扣款卡够不够钱、还剩多少可用额度」，5 个平时用不到的复杂设置整齐收在「管理 → 高级维护」里。
  2. 点进工资卡/还款银行卡详情，直接看到未来一个月哪天哪张信用卡要扣多少钱、扣完卡里最低还剩多少，发薪前转钱一目了然。
  3. 信用卡之前已有旧欠款导致可用额度不准，进额度页填一下银行 App 当前显示的可用额，立刻对齐，之后每次刷卡和还款都在这个真实基准上自动增减。
  4. 全程看不到半中半日的生僻金融黑话，不需要核对流水的账户关掉开关后再也不会弹提醒。

---

### 阶段 8（明确建议暂缓 / 可按需独立开启）：本地 CSV 转核对与参考工作台卡片

- **覆盖条目**：**`P2-11`**（本地 CSV 文件转换送入流水核对通道）、**`CL-3`**（`docs/mcp-implementation-handoff-package/reference/app/workbench.tsx` 补充「账单截图对账」步骤卡片）。
- **建议暂缓理由**：
  1. `P2-11` 在 `final-plan.md` §2.6 标为低优边缘项，且 `docs/product-design.md:429` 原设计特意将本地 CSV 历史账目迁入与流水核对隔离；阶段 4–5 已打通云端转换流水/截图（含 CSV 原件上传云端转 `statement.v1`），纯离线本地手配 CSV 列转 `StatementFile` 收益极低却要复刻一套列映射 UI。若后续确需开启，可复用 `CsvImport.kt` 解码器在 `StatementImportScreen.kt` 增加次级入口生成内存 `StatementFile` 送入既有 `previewStatement()`，不影响任何前序阶段。
  2. `CL-3` 仅涉及 `docs/mcp-implementation-handoff-package/reference/app/workbench.tsx` 参考演示界面的静态引导文案，不影响 Android 客户端或 MCP 工具契约；若用户在阶段 5 需要顺带更新交接包参考 UI，仅需在该文件增加一张约 30 行的步骤说明卡并跑 `contract-test.mjs` 即可。

---

## 四、执行方式：分工、阶段门槛与提交建议

### 4.1 实施者与复核验证分工

针对已知运行约束（Codex CLI 沙箱 `~/.gradle` 只读无法跑 Gradle；并行 Gradle 会导致机器内存爆满死机），采用**「Codex 独立会话写码 + Claude 主会话串行构建/真机尺寸截图/独立复核」**流水线：

1. **实施者（Codex CLI，每阶段新开干净会话）**：
   - 输入：本计划对应阶段章节 + 已拍板决策点结论 + 涉及的源文件列表。
   - 职责：完成该阶段全部业务代码、Room 迁移与 schema JSON、云端命令/协议三处副本同步、JVM 单测与仪器测试代码编写、阶段相关文档更新；可运行无需 Gradle 的校验（如 `node docs/mcp-implementation-handoff-package/contract-test.mjs`、JSON schema 语法校验）。严禁尝试绕过沙箱跑 Gradle。
2. **复核与验证者（Claude 主会话）**：
   - **第一步：串行编译与 JVM 单测**（严格单进程串行，统一带 `--max-workers=2`，严禁后台挂并行 Gradle 任务）：运行 `./gradlew :app:testDebugUnitTest --tests <本阶段单测类> --max-workers=2`（涉及命令变更时先跑 `-Dyohaku.updateCapabilities=true` 并核对生成的 schema diff）。
   - **第二步：串行安装与针对性仪器测试**：运行 `./gradlew :app:installDebug :app:installDebugAndroidTest --max-workers=2`，再用 `adb shell am instrument -w -e class <测试类名> com.yohaku.expensetracker.test/androidx.test.runner.AndroidJUnitRunner` 跑本阶段数据/逻辑/流程测试。
   - **第三步：S24 Ultra 基准尺寸六外观视觉核验**（阶段 1～7 凡改 UI 必做）：
     1. 设为用户手机尺寸：`adb shell wm size 1080x2340 && adb shell wm density 450`；
     2. 运行带 `-e looks all -e visual true` 的本阶段视觉测试，拉取截图逐张审阅 `magazine` / `journal` / `objects` × `zh` / `ja` 共 6 套外观（检查三主题独立设计元素、拥挤/留白、长文本折行、弹层与键盘避让）；
     3. **核验完毕立即恢复模拟器默认尺寸**：`adb shell wm size 1170x2532 && adb shell wm density 480`（对照 `android/README.md:754`，防止污染 390dp 原稿几何断言）。
   - **第四步：独立代码与规格复核**：逐行审阅 `git diff`，发现缺陷列出精确文件行号与失败日志退回新 Codex 会话返工；**单阶段返工上限 2 轮**，超 2 轮仍未收敛由 Claude 主会话直接修完收口。

### 4.2 每阶段完成门槛（Definition of Done）

1. 本阶段涉及的 JVM 单元测试与默认参数仪器测试 100% 通过，零编译警告回归。
2. 含数据库改动的阶段：`DatabaseUpgradeTest`（含 `42 → 43` 及历史全路径）与 `BackupRoundTripTest` 通过，导出的 Room schema JSON 与实体完全一致。
3. 含云端/文件协议改动的阶段：三处 `yohaku-command-protocol-v1.md`、两处 `capabilities.valid.json` / `command-plan.v1.schema.json`、三处 `statement.v1.schema.json` 完全同步，`CommandCapabilitiesTest`、`CloudContractTest` 与 `contract-test.mjs` 全部通过。
4. 含 UI 改动的阶段：S24 Ultra 尺寸下三主题×中日文 6 套截图全部经人工目视审查通过（三主题构图独立、无单语种硬编码、无截断重叠），且模拟器已恢复 `1170×2532 / density 480`。
5. 本阶段修改导致的过时文档（`product-design.md`、`implementation-spec.md`、`ui-implementation-map.md`、`android/README.md` 等）已同步更新。
6. 阶段 7 全部收口后额外跑一轮整合验证（`./gradlew :app:testDebugUnitTest --max-workers=2` 全量单测 + 核心金融/核对流程回归集 + 320dp `fontScale 1.3` 窄屏抽检）。

### 4.3 Git 提交方式建议（供用户拍板）

- **推荐方式**：**每完成并通过一个阶段的验收门槛后，做 1 次本地阶段提交（共 7 个清晰 commit）**。理由：本次横跨 40 个功能点、数据库迁移与云端协议扩展，按阶段提交能在后续阶段需要调整时精准对比或回退到上一稳定检查点，不会让几千行未提交 diff 混成一团。
- **备选方式**：开发期间不 commit（仅在每阶段验收后保留干净工作区快照说明），待阶段 7 全部验收后按模块或整包一次性 commit。
- **铁律**：无论哪种方式，未获用户明确指令前不自动 commit、绝不 `git push`；所有 commit message 使用清晰的中文阶段概述，**绝不添加 `Co-Authored-By` 等任何协作者标记**。

---

## 五、风险识别与回退预案

1. **规则/账期联动重算误伤已确认账单或已还款记录（高危 · 阶段 2/3/4）**
   - **防护**：在 `CardPayments.syncCardPaymentPlan` 与 `commitFinancialRule` 入口写死不可逾越的守卫断言——凡 `bill.confirmed == true`、存在任意 `repaymentAllocations`、存在 `billAdjustments`、处于 `FinancialArrangement` 保留集或 `bill.date < today` 的账单，一律跳过重算与软删除，并由单测专门构造「半确认半预测」混合账期做破坏性断言。
   - **回退**：所有写入均包裹在 Room `withTransaction` 与 `CommandUndoJournal` 快照中；一旦预览或校验异常整事务回滚。

2. **账期确认总额（`P1-3`）与逐笔账单双重计入银行备款（高危 · 阶段 5）**
   - **防护**：无论 `D-17` 选哪种形态，`CashTimeline` 同一账户同一还款日的扣款额严格遵循 `max(confirmedPeriodTotal, sumOfKnownBillOutstandings)`（差额封顶叠加）而非简单相加；当明细补齐使 `sumOfKnownBillOutstandings >= confirmedPeriodTotal` 时，账期差额项自动归零。

3. **数据库迁移（`42 → 43`）与旧版撤销日志/旧备份兼容性（中危 · 阶段 2/5/6）**
   - **防护**：所有新增列均设为可空（`TEXT` / `INTEGER`）或带安全字面量 `DEFAULT`（如 `statementReminderEnabled INTEGER NOT NULL DEFAULT 1`），不重命名或删除既有列；在 `CommandUndoJournal.migratedRecord` 同步补齐新列回填逻辑，防止升级前录制的云端方案在升级后点「撤销」时报错。
   - **回退**：开始阶段 2 实机/模拟器测试前先导出一份 v42 备份包留档；因新增列均为向后兼容扩展列，若某阶段业务代码需回退，只需 `git checkout` / `revert` 业务层逻辑而无需删库重建。

4. **云端协议与三处交接包副本失步导致云端方案被客户端拒收（中危 · 阶段 2/4/5/6）**
   - **防护**：将 `CommandCapabilitiesTest`、`CloudContractTest` 与 `node docs/mcp-implementation-handoff-package/contract-test.mjs` 列为每次改动 `data/command/` 或 `data/files/` 后的必跑门禁；新增三份 `yohaku-command-protocol-v1.md` 与三份 `statement.v1.schema.json` 的 `diff` 一致性检查。

5. **Gradle 内存溢出死机与模拟器分辨率残留（环境风险 · 全阶段）**
   - **防护**：每次跑 Gradle 前先确认无残留并行任务，强制带 `--max-workers=2` 串行执行；视觉核验脚本将 `wm size 1080x2340 / density 450` 与核验后的 `wm size 1170x2532 / density 480` 成对绑定执行，并在阶段门槛第 4 条复查 `adb shell wm size` 输出。
