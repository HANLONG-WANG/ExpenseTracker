# 第 2 轮 · B（Gemini 4 Carbon）：交叉质询、自我修正与融合方案

> 代码路径缩写：`K = android/app/src/main/java/com/yohaku/expensetracker`。所有结论均基于当前仓库源码与文档静态核实，未修改业务代码、未运行 Gradle 或模拟器。

---

## 一、对 A（Opus 5.5）与 C（Astra）事实性陈述的代码核查

### 1.1 对 A（Claude Opus 5.5）的核查

#### （1）重点复核 A §2.2 / §4.1 推演：「按时记还款（保持默认待确认），第二天计划是否变 stale、时间线是否整体变未知？」
- **核查结论：完全成立，且底层代码的触发机制比 A 推演的更隐蔽、后果更严重。**
- **逐行代码链路还原**：
  1. **还款当日不报错（掩盖了隐患）**：假设账单扣款日为 `2026-06-27`，用户在 `06-27` 当天（或提前一天）记录还款，保持默认 `confirmed = false`（`K/ui/features/FinancialRepaymentEditor.kt:56`）。保存时 `commitFinancialLedger` → `writeFinancialPlanImpacts`（`K/data/repository/FinancialLedgerRepository.kt:181`、`K/data/repository/FinancialPlanImpacts.kt:20-35, 63`）会自动重算一次关联的预测计划，将计划内保存的快照基准日更新为 `savedFacts.asOf = "2026-06-27"`（`K/data/repository/FinancialPredictions.kt:139, 154`）。因此在 `06-27` 当天，`it.date < today` 为 `false`，计划不会变过期。
  2. **次日凌晨准时“爆雷”**：到了第二天（`today = "2026-06-28"`），`financialPredictionStale`（`K/data/repository/FinancialPredictions.kt:56-57`）检查：
     `finance.bills.any { it.planId == plan.id && it.active && it.date >= savedFacts.asOf && it.date < today && s.billOutstanding(it).totalMinor > 0 }`。
     由于 `"2026-06-27" >= "2026-06-27"` 且 `< "2026-06-28"`，而 `billOutstanding`（`K/data/repository/FinancialObligations.kt:8, 17`）**只扣减 `platformConfirmed == true` 的分配**，`totalMinor > 0` 必然成立，计划立刻翻转成 `stale = true`！
  3. **哪怕待备款已扣减为 `0`，时间线仍被强行置 `null` 熔断 90 天**：在 `K/data/repository/CashTimeline.kt:56-69` 中，即便这笔待确认还款的本息分配完全明确（`unknown == false`），第 62-63 行已算出 `remaining = 0L`（实际已无需再备款），但第 57 行 `if (outstanding.totalMinor <= 0) continue` **只看已确认清偿余额、没看 `remaining <= 0`**！紧接着第 67 行 `!b.confirmed && b.planId in stalePlanIds -> "STALE_PLAN"` 排在 `"PENDING_CLEARING"` 之前优先命中，第 69 行因 `"STALE_PLAN"` 不在放行白名单内，**把一笔 `remaining == 0` 的已付账单硬设为 `accountDeltaMinor = null`**，并经第 28 行 `maxOf(item.date, today)` 钉在今天（`06-28`）首行！随后第 89 行累加器遇到 `null`，将该付款银行未来 90 天的余额全部传染为 `null`（`K/data/repository/FinancialOutlook.kt:19` 缺口计算整体返回 `null`），首页同时弹出 `PENDING_CLEARING` 与 `STALE_PLAN` 两条警告（`FinancialOutlook.kt:36, 42`）！
  4. **唯一例外边界**：若用户此前曾点进该单期账单手动执行过「确认平台账单」（使 `b.confirmed == true`），则第 67 行 `!b.confirmed` 为假，当期落入 `PENDING_CLEARING` 不会置空；但只要它是分期/贷款/循环池等多期计划，**后续第 2、3 期未确认账单仍会因同属 `stalePlanIds` 在下个扣款日把时间线熔断为 `null`**。
  - **定性**：A 的推演精准命中了一个高杀伤力的逻辑缺陷，应列为 P0 第一批修复项。

#### （2）A 其余经代码核实成立的核心陈述
- **指定月一次付（`DEFERRED`）手续费未知时刚保存即永久 `stale`（`r1-A-opus.md:60`）**：核实成立。`K/data/repository/CardPayments.kt:106` 在手续费留空时写入 `additionalFeeUnknown = true`，`K/data/repository/FinancialPredictions.kt:53` 对 `!it.confirmed` 直接返回 `true`——用户刚记完一笔消费、任何资料都没变，首页就报「原预测资料已变化，请核查并重算」，且点重算也消除不掉。
- **流水补充资料 `StatementBillChooser` 对信用卡语义失灵（`r1-A-opus.md:99`）**：核实成立。`K/ui/features/StatementDifferenceSheets.kt:141-153` 列出该卡全部独立 `bills`（按钮仅显示 `日期 · 金额`）让用户**单选一张**套用整月 `statement_info.total`；一次付有 30 笔消费时就会出现 30 个同日按钮，套到哪一笔都会把单笔消费账单改错成全月总额。
- **定期流水核对提醒按账户逐期累积无开关（`r1-A-opus.md:180`）**：核实成立，且比 A 描述的更扰民——`K/data/repository/StatementDue.kt:29-35` 从 `account.openingDate` 起按月/账期循环累加所有未覆盖期间（期末 +2 天即上首页 `K/ui/features/HomeStatementDue.kt:54`），不导入就得每期手动点跳过。

#### （3）A 陈述中不成立或不准确的 3 处
1. **「网贷通过普通记账录入的『借入』，自动被当作未安排来源（`EntryDefaults.kt:6`）」（`r1-A-opus.md:91`，及 P1-5 `:175`）——不成立**：
   - 核查 `K/data/repository/LedgerRepository.kt:165`（`prepareEntry`）可见，代码硬性校验 `require(draft.kind in listOf(EntryKind.EXPENSE, EntryKind.INCOME))`；`K/ui/features/NativeApp.kt:157-158` 普通记账也只有支出、收入、转账三种模式；而 `LedgerRepository.kt:224` 的 `saveMovement` 全仓仅在 `androidTest` 中被调用。**用户根本无法从普通记账录入 `BORROWING`**。
   - `K/data/repository/EntryDefaults.kt:6` 之所以判断 `kind == EntryKind.BORROWING.name`，是因为**正式借入流程 `previewBorrowing`（`K/data/repository/FinancialLedgerRepository.kt:90`）本身就会写入一条 `BORROWING` 事件 + `DebtContractEntity`，却不创建任何 `FinancialPlanEntity`**——导致用户哪怕老老实实走完 6 层正式借入表单，保存瞬间依然落入 `summary.unplanned`（`K/data/repository/FinancialAccountSummary.kt:40`）触发 `UNPLANNED_DEBT`！
2. **「feature-backlog 里的『余额盘点锚点』还没做」（`r1-A-opus.md:100, 160`）——引用文档不存在**：
   - 遍历全仓（根目录、`docs/`、`docs/plans/`、`docs/reference/`）均不存在 `feature-backlog.md`，现有全部文档中也无“余额盘点锚点”一词。缺少余额校准能力这一现状成立，但并非既有 backlog 规划项。
3. **两处细节精度偏差**：
   - `K/ui/features/FinancialAccountScreen.kt:27-73` 实有 **39 个** `rememberSaveable` 状态（加上 `:135` 的 `scroll` 共 40 个，非 43 个）；
   - 总览下次金额显示「待核对」（`K/ui/features/FinancialAccountOverview.kt:105`）的精确条件是存在**未确认（`!it.bill.confirmed`）**的 `stale` 账单（若当期账单已全部手动确认则仍展示金额）。

---

### 1.2 对 C（GPT-6.2 Astra）的核查

#### （1）C 独到且经代码核实完全成立的 4 处重要发现
1. **信用卡总览上下两段文案自相矛盾，且「补齐扣款安排」按钮跳错空页签（`r1-C-astra.md:21`）**：核实成立！
   - 当本期账单均已记待确认还款（`cashRequiredMinor == 0L`）时，`summary.next` 为空（`K/data/repository/FinancialAccountSummary.kt:20`）。封面 `K/ui/features/FinancialOverviewDesign.kt:47` 正确显示「已付款，待平台确认」，但下方 `K/ui/features/FinancialAccountOverview.kt:54, 90` 因 `banks = summary.next.groupBy{...}` 为空，竟同时渲染「尚无已知扣款安排，请补齐账单与付款账户。」！
   - 若 `summary.next` 非空但漏配 `paymentAccountId`（`bank == null`），点击第 63 行「补齐扣款安排」触发 `onPlan`（`K/ui/features/FinancialAccountScreen.kt:150` `navigate("plans")`），跳去显式过滤掉全部 `SINGLE` 的「计划」页（`:218`），用户看到的是「暂无多期计划；一次付消费请在账单页查看」，根本改不了扣款银行！
2. **「下次扣款」未限定今日及以后，旧逾期会遮挡真正即将到来的新账单（`r1-C-astra.md:30`）**：核实成立！
   - `K/data/repository/FinancialAccountSummary.kt:19-23` 的 `nextCashPayment()` 直接取 `unpaid.minOfOrNull { it.bill.date }`，没有任何 `date >= asOf` 过滤。只要有一期旧账单忘点确认清偿，总览封面与下期组成就永远卡在旧月份，看不到本月即将发生的真实扣款。
3. **流水核对补记缺失「银行入账 → 借款到账」入口（`r1-C-astra.md:15`）**：核实成立！
   - `K/ui/features/StatementDifferenceSheets.kt:118` 在核对银行卡（`!debt`）流入行（`row.direction == "in"`）时，只列出「实际收入 / 账户转账 / 原消费退款」，完全没有 `BORROWING`（第 116 行仅在导入网贷账户流出流水时才出现）。
4. **待确认还款要求拆出本金/利息/费用才能抵消未来备款（`r1-C-astra.md:38`）**：核实成立！
   - `K/data/repository/RepaymentAllocationValidation.kt:25` 硬性要求分配行的 `principalMinor / interestMinor / feeMinor` 全部非 `null`，否则 `pendingRepaymentAmountKnown` 返回 `false`，`CashTimeline.kt:61, 67` 直接抛出 `PENDING_CLEARING_AMOUNT` 并将该笔扣款对银行余额的影响置 `null`。

#### （2）C 陈述中不准确或易造成误判的 2 处
1. **「若关注可用额度，已有带日期的平台观察值可复用」（`r1-C-astra.md:41`）——实际计算与展示均未接入**：
   - 核查 `K/data/repository/CreditLimits.kt:143-168`（`accountCreditLimit`）与 `K/ui/features/FinancialAccountOverview.kt:93`、`K/ui/features/FinancialOverviewDesign.kt:138` 可见：**`l.observations`（`CreditLimitObservationEntity`）在额度计算函数中完全没有被读取！** 即便将配置设为「仅记录平台值（`PLATFORM_ONLY`）」（`CreditLimits.kt:151-152`），代码也只是往 `issues` 塞入 `"limit.platformOnly"` 并令 `availableMinor = null`——信用卡和网贷总览上的可用额度永远显示「未知」，观察值仅仅作为静态文本躺在三级管理页底部（`K/ui/features/CreditLimitScreen.kt:135-143`：「历史平台观测值，不自动视为实时可用」）。若照搬这套“纯观察值”机制去处理银行余额差额，总览和时间线同样无法采信该数字。
2. **「高级计息已有折叠」（`r1-C-astra.md:10`）与「已知待确认分配能从未来备款中扣除」（`r1-C-astra.md:12`）——遗漏了阻断前提**：
   - `K/ui/features/FinancialRuleEditor.kt:128` 虽在视觉上折叠了「高级设置」，但里面的 `balanceBasis`、`yearDays`、`includeStart`、`includeEnd`、`firstCharge`、`rounding`、`roundingMode`、`principalRemainder`、`feeRemainder`、`allocation` 在 `K/domain/finance/FinancialRuleDraft.kt:18-30` 中默认全为 `null`，而在 `K/domain/finance/FinancialRules.kt:47-60, 84, 109-111` 中**全部是 `RuleReadiness.Complete` 的必填项**——不展开逐个填完，规则就处于未就绪态，拒绝生成任何分期/循环预测；
   - 待确认分配仅在 **`today <= bill.date`** 时能扣除备款；一旦过了扣款日零点，立刻被前述 `FinancialPredictions.kt:57` + `CashTimeline.kt:67` 的 `STALE_PLAN` 推翻置 `null`。

---

## 二、对 A 与 C 改进方案的逐项回应

### 2.1 对 A（Opus 5.5）方案的回应

| 条目 | 态度 | 理由与补充修正 |
|---|---|---|
| **P0-1** 拆分 `stale` 三状态、删 `DEFERRED` 未知费判过期、静默重算、时间线标 `≈` 不置空 | **修改后同意** | 核心逻辑与我方高度一致。需补两处细节：① 删掉 `FinancialPredictions.kt:53` 后，因 `DEFERRED` 未知手续费时 `bill.predictedTotalMinor` 仅含本金（`:164`），需同步让 `FinancialAccountSummary.kt:36` 与 `CashTimeline.kt:56-69` 按「本金 + `≈ 另含待定手续费`」输出而非回退 `null`；② 静默重算触发点除规则改版、退款外，必须包含单期账单确认（`commitFinancialBillConfirmation`，`FinancialRepository.kt:169`）。 |
| **P0-2** 信用卡新增「银行自动扣款（口座振替）」默认开（默认清偿确认）+ 按扣款日一键「按账单已扣款」 | **修改后同意** | 区分信用卡口座振替与网贷，比我方 R1 一刀切全部默认清偿更稳健；一键扣款按钮直击痛点。**修改点**：① 若该扣款日含“仅抄了总额、本息未拆分”的账单（`principalMinor == null`），不应硬凑本金强开 `confirmed = true`，而应走 C 的“先确认现金扣款抵消备款，本息待补”；② 回应 A §4.3：**赞同不自动记还款，保留一键确认**——日本口座振替若余额不足会发生扣款失败（引落不能），自动入账会制造假清偿并掩盖逾期。 |
| **P0-3** 拆分 `UNPLANNED_DEBT` 为具体原因与一键直达动作 | **完全同意** | 把「全部设为一次付」「去填结账日/扣款日（2项）」直接做成可点动作，能消灭 80% 的困惑。 |
| **P1-1** 内部保留逐笔结构，交互层以「按扣款日的一张请求」为操作对象，支持「与卡 App 对齐」及差额行；改造 `StatementBillChooser` | **完全同意** | 回应 A §4.4：完全赞同**不改底层逐笔 `CARD_ENTRY` 表结构、在聚合与账期层建模“月度请求”**，既保住退款/分期/转リボ能力，又彻底解决逐笔点 30 次确认的反人类体验。在差额处理上建议融合 C 的“覆盖范围（Envelope）”语义（见 §四 P1-4）。 |
| **P1-2** 欠款锚点（信用卡和网贷先做，生成不影响预算的调整记录） | **修改后同意** | **反对只给信用卡/网贷做，必须同步覆盖银行/现金/IC 资金账户**。银行储蓄卡漏记几笔日常开销同样会导致余额失真，直接令“扣款时钱够不够”判断出错；两类账户共用同一套 `budgetExcluded = true` 校准机制成本极低。 |
| **P1-3** 账户卡片直接显示三件事；点负债卡直达总览；收拢总览首屏 | **修改后同意** | 直达总览与首屏减负完全赞同。**修改点（宽度约束）**：按 `AGENTS.md` 基准机 S24 Ultra（`384dp` 宽）及 `K/ui/features/AccountsScreen.kt:52, 133` 的**两列并排卡片（`AccountCell`）**布局，半宽卡片放不下“欠款 + 日期 + 金额 + 扣款账户 + 够不够”全套文案。建议两列小卡片仅加**单行紧凑副标**（如 `12/27 ¥45,320 · 充足` 或 `⚠ 差 ¥8,000`），扣款银行名留给点进后的首屏。 |
| **P1-4** 新建卡一屏向导；基础账期账户级共用；周末顺延；新卡默认付款方式取卡片设置；循环高级项给带标记默认值 | **完全同意** | “新卡首笔消费取卡片设置的默认付款方式（一次付 / 自动リボ）”比我方 R1 写死 `SINGLE` 更严密，直接采纳。 |
| **P1-5** 借款一步完成（记录借入末尾附还款计划，同事务建合同+计划+关联） | **修改后同意** | 同事务一步完成完全赞同；但如前核查，不存在“普通记账录入的借入”，应改为**在网贷总览首屏顶部直接放主按钮「＋ 记录借入」**，同时支持固定分期与随借随还（并入循环池）。 |
| **P2 & 云端改动** 高级项降权、流水核对提醒按账户开启、免责收进 `?`、统一术语、云端对齐助手 | **完全同意** | 按账户开启定期核对提醒能一次性根治多卡用户的首页提醒轰炸。 |

---

### 2.2 对 C（Astra）方案的回应

| 条目 | 态度 | 理由与补充修正 |
|---|---|---|
| **P0-1** 首屏合并通用详情与金融总览；银行页提供付款方视角；逾期单列不挡未来 `nextDate`；「填卡 App 本期账单」用确认合计覆盖同组预测且不虚构本金/消费、支持改期指认原组 | **完全同意** | 两个设计极具含金量：① 修补 `nextCashPayment()` 让历史逾期不再挡住下月新账单；② **“账期合计覆盖（Override）同组明细”模型**——再次导入同一账单或事后补记漏掉的 3 笔消费时，备款仍锚定 ¥32,400 不重算翻倍，且不污染账面本金与消费预算，比单纯插一条死差额账单更干净。 |
| **P0-2** 删空账单/零欠款/已付款待确认催补提示；过期判断输出具体原因与受影响金额；仅缺失影响判断时提示 | **修改后同意** | 提示精细化完全同意；但**反对继续保留“从某日缺资料起把后续日期余额抹成未知”**（`r1-C-astra.md:34` 末句）。只要有上一次有效预测或本金下界，就应标 `≈` 继续算出后续 90 天曲线，否则用户最关心的“下次钱够不够”依然动辄断流。 |
| **P1-1** 还款支持「仅关联现金支付额以抵消备款，保留本息拆分待确认」；网贷首屏记借入同事务建计划与关联；银行入账行补「借款到账」 | **修改后同意** | “现金级分配抵消备款”精准解开了 `RepaymentAllocationValidation.kt:25` 的死结，银行入账补记借入也补齐了漏项。**修改点**：C 仍将“先记银行已扣、等平台入账”作为主路径；对占 90% 以上的**日本信用卡一次付/已知分期口座振替**，本息早已明确，必须按 A/B 方案默认**一步清偿**，仅在拆分未知、跨币种或网贷延迟入账时才启用 C 的“现金先抵备款、拆分后补”模式。 |
| **P1-2** 对账放回账户流水、补录带入原行字段；**但对银行余额差额主张“仅保留带日期观察值对照，避免记调整支出抹平差额”** | **前半同意，后半明确反对** | **反对仅做不改账面的“余额观察”**：① `CreditLimits.kt:143-168` 已证明不进入计算链路的 `Observation` 形同虚设——`CashTimeline.kt:79` 仍拿失真的 `cashBalanceAt` 当起点，银行真只剩 ¥40,000 而账面写 ¥45,000 时，面对 ¥42,000 扣款会漏报 ¥2,000 缺口导致真实扣款失败！② 唯一使用者漏记几百日元便利店消费极其正常，必须允许一键生成明确标记为「对账差额校准（`budgetExcluded = true`）」的分录真正拉平余额，而非逼用户逐笔翻流水。 |
| **P2 & 云端联动** 合并基础账期、**用一笔实际消费日→扣款日示例确认结账归属与偏移**、白话重命名池与额度、带上下文发起云端整理并在预览展示扣后余缺 | **完全同意** | “用示例消费日→扣款日反推确认 `closingDayInCurrentBill` 与 `paymentMonthOffset`”是极佳的交互巧思，把最拗口的两个工程参数变成了人人秒懂的日常核对，强烈建议纳入建卡向导！ |

---

## 三、B（我自己）在第 1 轮中需要修正的 5 处地方

结合代码复查与 A、C 第 1 轮发言，我主动修正第 1 轮（`r1-B-carbon.md`）中的以下问题：

1. **【事实修正】网贷借入路径步数（被 C 纠正）**：我在 R1（`r1-B-carbon.md:58`）写必须走 `管理 → 借入与合同` 连点 6 次。复核 `K/ui/features/FinancialAccountOverview.kt:140` → `K/ui/features/FinancialPlanProgressView.kt:74` 可见，网贷总览页面最底部有「查看借还与合同明细」可跳至 `manage/contracts`（实为 5 步）。但该按钮深埋在长页面末尾且仍不直接打开借入表单，把「＋ 记录借入」提至网贷首屏顶部的改进结论不变。
2. **【事实收窄】确认单期账单触发 `STALE_PLAN` 的影响范围**：我在 R1（`r1-B-carbon.md:100-102`）指出 `commitFinancialBillConfirmation`（`K/data/repository/FinancialRepository.kt:169-181`）不更新 `savedFacts` 会使计划立刻变 `stale`。补充精确边界：对只有 1 期的 `SINGLE` 消费计划，确认后其唯一账单 `b.confirmed == true`，`CashTimeline.kt:67` 与 `FinancialAccountOverview.kt:105` 判断 `!b.confirmed` 为假，不会报错；**真正因此崩掉的是分期、固定贷款与循环池（`POOL`）等多期预测计划**——确认第 1 期后，后续所有未确认期次会瞬间变 `STALE_PLAN` 并熔断时间线。
3. **【方案修正】记账默认付款方式不应写死 `SINGLE`（采纳 A P1-4）**：我在 R1 P0-2（`r1-B-carbon.md:171`）提议无历史记忆时一律默认 `SINGLE`。若用户持有“マイ・ペイすリボ”等自动リボ卡，写死 `SINGLE` 会记错模式。修正为：信用卡设置含「默认付款方式（一次付 / 自动リボ，默认一次付）」，`K/data/repository/EntryDefaults.kt:27` 无历史记录（或上次为 `null`）时读取该卡片默认值。
4. **【方案修正】还款改金额时绝不能把多出的差额自动预填进「利息/手续费」，且拆分未知时不应硬凑 `利息=0`（综合 A、C 修正）**：
   - 我在 R1 P1-5（`r1-B-carbon.md:194-196`）建议当实扣金额 > 待付本金时自动把差额填进「利息/手续费」，且默认 `利息 = 0, 本金 = 实扣`。
   - **修正理由**：① 信用卡实扣比本地预测多 ¥1,500，最常见原因是**漏记了一笔小额消费或年费**，自动填进 `interest`（`FinancialLedgerRepository.kt:138-140` 会生成计入当月消费预算的利息费用）会污染预算与利息统计！应保留本金原值，提供轻量单选让用户点选差额性质（息费 / 漏记消费待补或归入校准）；② 对未拆分本息的月总账单（`feeMinor == null`），默认 `利息=0` 会虚减债务本金，此时应改走 C 的“先记现金实付抵扣备款、本息后补”。
5. **【方案与引用修正】可用额度改为“零配置回退 + 观察值直通锚点 + 旧账增量修正”，并订正两处引用细节**：
   - 我在 R1 P2-7（`r1-B-carbon.md:216`）主张彻底砍掉 `basisDate` 锚点、只算 `总额度 − 未结清本金`。但 `cashBalanceAt` 不含未入账授权与恢复延迟，且“按 App 可用额校准”本身就需要锚点。修正为：① 仅填总额度时默认按未清占用给出 `≈` 初值；② 填「平台当前可用额」直接更新占用锚点并在总览生效（修复 `CreditLimits.kt:143` 不读观察值的断头路）；③ 修改或补记 `basisDate` 前旧账（`CreditLimits.kt:134-136`）按净差额修正并标 `≈`，不再置 `null` 崩溃。
   - 另订正：`FinancialAccountScreen.kt:27-73` 状态变量精确数量为 39 个（R1 写“约 30 个”）；R1 `:145` 引用 `K/ui/features/AccountManagementSheet.kt:45` 实为空账户删除说明，缺失余额校准的准确代码依据应为 `AccountEditor`（`K/ui/features/NativeApp.kt:711-754`）与 `EntryKind`（`K/domain/model/Money.kt:33`）。

---

## 四、修正后的综合方案（按优先级排序）

### P0：止血修 Bug 与改造判定语义（让「下次扣多少、钱够不够」永远有数、无莫名警告）
1. **立刻修复 4 处代码级体验 Bug**：
   - **修复按时记待确认还款次日熔断时间线**：`K/data/repository/CashTimeline.kt:57` 在 `remaining <= 0 && !unknown` 时不再发出 `STALE_PLAN` 置空项；删除 `K/data/repository/FinancialPredictions.kt:57` 的“跨过扣款日未清偿即判 `stale`”，改为温和的到期扣款确认提示。
   - **修复总览「记录还款」多笔消费变空白表单**：`K/ui/features/FinancialAccountOverview.kt:53` 在 `summary.nextDate != null` 时改为按该扣款日整批预填（同 `repay-date`）。
   - **修复历史逾期遮挡下期扣款与总览文案自相矛盾**：`K/data/repository/FinancialAccountSummary.kt:19-23` 将逾期项单列，`nextDate` 取 `date >= today` 的最近待付日；删除零欠款、空账单、已足额付款待确认时的「请补齐已知付款安排」（`K/ui/features/FinancialOverviewDesign.kt:55`、`FinancialAccountOverview.kt:90`），修复第 63 行「补齐扣款安排」跳错空页签。
   - **修复流水核对补记断层**：`K/ui/features/StatementsScreen.kt:144, 162-164` 补记还款/借入时完整传入原流水的日期、金额与资金账户；`K/ui/features/StatementDifferenceSheets.kt:118` 为银行入账行补上「借款到账」。
2. **后台静默重算 + 时间线 `≈` 兜底不熔断**：
   - 在规则改版（`commitFinancialRule`）、单期账单确认（`commitFinancialBillConfirmation`）、消费/退款变更事务内，自动重算所有条件齐全的未确认预测计划（含 `CARD_ENTRY` 与 `POOL`）；删除 `DEFERRED` 手续费未知判过期（`FinancialPredictions.kt:53`）；
   - 确因缺项无法重算的账单，在 `CashTimeline.kt:69` 保留原预测金额并标 `≈` 参与 90 天余额滚动，彻底终结“一笔待核对让整张银行卡未来余额变未知”。
3. **根治「设置付款安排」噪音**：
   - 信用卡记账默认取卡片设置的默认付款方式（默认 `SINGLE`），不再默认 `null` 传染后续消费（`K/data/repository/EntryDefaults.kt:27`）；
   - 将 `UNPLANNED_DEBT` 拆成说清原因的一键待办（如「3 笔消费未选付款方式 →〔全部设为一次付〕」「未设结账日与扣款卡 →〔去设置〕」）。

### P1：核心工作流重塑（3 秒对齐卡/银行 App、一键还款、一步借入、首屏直达）
4. **「扣款日请求卡片」与卡 App 月账单总额覆盖对齐（融合 A P1-1 + B P1-4 + C P0-1）**：
   - 底层保留逐笔 `CARD_ENTRY`，账单页与总览以「某扣款日的一张请求」为主卡片，主操作 **「填卡 App 本期账单 / 对齐总额」**；
   - 输入卡 App 上的真实扣款日（顺延后日期）与出账总额：若与本地预测一致，一键批量确认当日全部账单；若有差额，建立关联原扣款组的**账期总额覆盖项（Envelope）**——现金流立即按平台总额备款，不虚构消费或篡改本金，日后补记漏项自动冲抵待解释差额；`StatementBillChooser` 同步改为按扣款日请求套用。
5. **全账户「余额 / 欠款校准锚点」（覆盖银行/现金/IC + 信用卡/网贷）**：
   - 在账户详情提供「按 App 校准余额 / 欠款」，输入真实余额展示差额，一键写入独立标记的「对账差额校准」记录（默认 `budgetExcluded = true` 不计入月预算，支持备注与后续冲销），即时拉准 `cashBalanceAt`。
6. **分级极简还款（融合 A P0-2 + B P1-5 + C P1-1）**：
   - 信用卡默认开启「银行自动扣款（口座振替）」：本息拆分已知时，在请求卡片与到期提醒上提供**一键「按账单已扣款」**（表单内默认开启清偿确认、自动令 `实收 = 实扣`）；
   - 本息拆分未知（如仅抄了リボ/贷款月总额）或跨币种在途时，采用 C 的**现金级抵扣分配**——先扣银行卡并抵消本期备款，保留本息待确认，不硬凑 `利息=0`；
   - 修改实扣金额不再清空本金（`K/ui/features/FinancialRepaymentState.kt:51`），改为轻量选择差额归属。
7. **网贷「借入 + 还款计划」一页同事务完成**：
   - 网贷首屏顶部设主按钮「＋ 记录借入」，同页顺手选填「已知每期金额与期数 / 按规则预测 / 并入循环额度池」，一次预览、同事务写入借入分录 + 合同 + 计划 + 关联（消除 3 段割裂与二次点选关联）。
8. **账户卡片与详情首屏收拢（适配 S24 Ultra 两列网格宽度）**：
   - 账户页两列负债卡片加单行紧凑副标（`12/27 ¥45,320 · 充足 / 差 ¥8,000`）；点负债卡直达合并后的总览（原 `AccountDetail` 流水并入页签或下方分区，去掉 `NativeApp.kt:920` 中转层）；银行账户详情首屏展示即将从本卡扣款的账单汇总。

### P2：设置瘦身、轻量额度与低频降权
9. **一屏建卡向导 + 消费日→扣款日实时示例 + 精算默认化**：
   - 新建/编辑信用卡一页填完：卡名、结账日、扣款日、扣款银行、默认付款方式、周末顺延开关、选填总额度（底层同步写三模式 `BillingRule`），并用 C 的「例：12/15 消费 → 1/10 扣款」实时预览帮助确认结账归属与月份偏移；
   - 分期/リボ按需展开，10 余项底层精算参数预填带「默认值」标记的通用初值并收进高级微调；循环池默认按卡片账期自动生成滚动日期。
10. **可用额度打通**：只填总额度即可按未清占用估算 `≈ 可用`；录入「平台当前可用额」直接更新占用基准并在总览显示；修改旧账按净差额修正并标 `≈`，不再置空。
11. **低频功能降权与流水减负**：版本历史、方案比较、批量转リボ撤销、多级重核、跨卡共享组、变更截止、免责长文收进「更多/高级」或 `?`；定期流水核对提醒改为按账户开关；支持本地 CSV 直导核对与 ±4 天入账容差一键确认匹配。

### P3：云端工作台与云端办理同步升级
12. 同步扩展协议与适配器（按扣款日对齐请求、余额/欠款校准、借入含计划一步提交、`account.save` 账期参数）；在请求卡与对账页提供带账户/期间上下文的「截图交给云端对齐」入口，云端预览直接呈现扣款日余缺变化；Web 工作台补齐 `command-plan` 可读卡片与校验通过直达 `ready` 选项。

---

## 五、三方目前仍存在的分歧点与需要用户拍板的 6 个问题

1. **【分歧 1：A+B vs C】出现余额/欠款差额（Gap）时，「生成平账校准记录」还是「仅保存不改账面的观察值」？**
   - **A 与 B** 主张一键生成默认不计入预算（`budgetExcluded = true`）的「对账差额校准」记录，直接修正账面余额，确保未来扣款够不够算得准；**C** 主张只存带日期的“观察值”与账面并排对照，不改账面余额（`r1-C-astra.md:41, 56`）。请拍板你更倾向哪种？
2. **【分歧 2：A+B vs C】信用卡日常还款默认「一步清偿（同时扣银行卡+减欠款）」还是「两阶段（先记银行扣款、后补平台清偿）」？**
   - **A 与 B（修正后）** 主张对日本信用卡（口座振替）在本息已知时默认一键一步清偿，仅在拆分未知/跨币种/网贷延迟时退回两阶段；**C** 倾向维持两阶段分离、靠“现金级分配”消除备款催促。请问你的 5 张信用卡与常用网贷，日常是否希望默认点一次就彻底结清？
3. **【分歧 3：A+B vs C】部分资料缺失或待重算时，未来 90 天资金时间线显示「`≈` 估算余额」还是「从该日起全部显示未知」？**
   - **A 与 B** 主张沿用原预测金额标 `≈` 保持曲线不断流；**C** 主张在缺失影响判断时说明从哪天起无法计算。请确认你的偏好。
4. **【产品原则拍板】是否同意放宽 `docs/product-design.md` 9.2「绝不预设默认计算参数」的限制？**
   - 即在配置分期/リボ/贷款时，允许为计息天数、取整方式、分配顺序等 10 余项底层精算字段预填**带「默认值」标记的常见默认**（可随时展开修改），让你只填利率和月付额即可先算出预测？
5. **【裁剪尺度拍板】低频重型模块（事后转分期/リボ模拟比较、多级历史重核、跨卡共享额度组、逐笔恢复确认）的处理方式？**
   - **A 与 C** 主张完整保留、仅下沉到二级/高级入口；**B** 想请教：这些功能你平时哪些真正在用？对于完全不用的模块（例如都在卡公司官方 App 里看试算、回本软件只记结果），你希望**仅折叠收纳**，还是**直接精简掉复杂的多级重核流程**？
6. **【高频习惯拍板】你最顺手的「与银行 / 信用卡 App 对齐」方式是哪一种？**
   - **(a)** 看着卡/银行 App 手输一个本期扣款总额或当前余额（3 秒完成）；**(b)** 截一张卡 App 首页/账单图发给云端工作台自动生成对齐方案；**(c)** 下载 CSV 明细本地导入逐笔核对？这将决定 P1 最优先打磨的主入口。
