# 开发计划第 2 轮（A · Claude Opus 5.5）：互评与修正

> 依据优先级：`user-answers.md` ＞ `final-plan.md` ＞ `10-devplan-brief.md` 项目约束 ＞ 代码。核对基准 `master` `497091e`。
> 路径缩写同第 1 轮：`K = android/app/src/main/java/com/yohaku/expensetracker/`，`R = K/data/repository/`，`U = K/ui/features/`，`D = K/domain/`，`C = K/data/command/`，`CL = K/data/cloud/`，`FP = K/data/files/FileProtocols.kt`，`HP = docs/mcp-implementation-handoff-package/reference/`，`JT`/`IT` 分别为 JVM / 仪器测试根目录。
> 本轮所有判定均重新打开代码核对，不沿用任何一份计划（包括我自己的）的引用。

---

## 0. 结论先行

1. **B 计划的五个决策点有四个定义错了**（U-11、D-13b、D-16、U-9），连带把 P1-4、P1-5、P1-10、P2-7 挂到了错误的决策上；另有 P0-1（缺“扣了吗？”）、P0-3（没有三类处理）、P1-1/P1-2（以手输总额为主入口、合计相等即批量确认）、P1-10、P2-5、P2-6、P2-8 与 `final-plan.md` 原意不符。B 的阶段骨架可参考，但**不能作为合并基础**。B 有三条事实核查是对的且我漏了：命令名是 `financialRule.addVersion`、`CommandUndoJournal.migratedRecord` 需随新列更新、`CommandCapabilitiesTest` 写死了 90 项能力。
2. **C 计划条目定义与决策点全部忠实**，代码引用抽查基本准确；C 发现了一个我漏掉的真实兼容缺陷——**流水指纹会因新增可选字段而变化**（见 §1.2 第 1 条）。我对 C 的主要异议在排期：把 P0-7、P0-13 推到 P1 主路径之后，以及阶段 4 体量过大。
3. **我自己的计划需修正 9 处**（§3），其中 3 处是事实错误（命令名、指纹兼容、匹配测试位置），其余是采纳 B/C 的更好做法（P1-6 持久化、撤销日志迁移、复用既有 `paymentDate` 还款通道与 `statementImportSeed`、P2-10 简化）。
4. 修正后我建议以 **A 的阶段骨架 + C 的 P1-11 兼容要求与测试节制 + B 指出的命令 / 撤销 / 能力计数细节**合并为第 3 轮草稿。

---

## 1. 事实核查

### 1.1 B 计划（`devplan-r1-B-carbon.md`）

| # | B 的陈述 | 判定 | 依据 |
|---|---|---|---|
| B-1 | 云端无 `financialRule.save`，实际为 `financialRule.addVersion`（`FinanceCommandAdapters.kt:60`，注册于 `CommandAdapters.kt:66`） | **命令名成立，位置不准** | 命令名见 `C/CommandAdapters.kt:20,27,34,66`（`RuleCommandAdapter.capability("financialRule.addVersion",…)`）；`FinanceCommandAdapters.kt:60` 不是它的定义处。全仓 `financialRule.save` 只出现在讨论文档（`final-plan.md` 1 处、A 9 处、C 2 处、B 1 处） |
| B-2 | 命令注册表 90 项能力；新增命令需改 `CommandCapabilitiesTest.kt:17,20` 计数 | **成立** | `JT/data/command/CommandCapabilitiesTest.kt:17,20` 均为 `assertEquals(90, …)` |
| B-3 | `CommandUndoJournal.migratedRecord`（`:103-140`）需为新列补默认值 | **结论成立，行号不准** | 实际在 `C/CommandUndoJournal.kt:221-243`；`:222` 有 `if(record.databaseVersion>=40)return record` 早退，`:224-227` 按版本为旧撤销记录补 `budgetExcluded` 等新列——新增 NOT NULL 列必须同样处理并调整早退阈值；新表需进 `deleteOrder`（`:14`） |
| B-4 | `account.create` / `account.update` 在 `PlanningCommandAdapters.kt` | **不成立** | 只有 `account.save`（`C/CommandAdapters.kt:42`，`AccountCommandAdapter`），无 create/update 两个命令 |
| B-5 | `financialRepayment.save/.confirm` 在 `LedgerCommandAdapters.kt:85-156` | **不成立** | 在 `C/FinanceCommandAdapters.kt:308`（`repaymentAdapter(cleared)`）；`LedgerCommandAdapters.kt` 无此命令 |
| B-6 | `FinancialPredictionFacts.kt:46-55` 中 `pendingAllocationTrusted` 已对组成齐全的未确认还款扣减备款 | **符号与位置不成立，语义大体成立** | 全仓无 `pendingAllocationTrusted`。实际逻辑是 `R/RepaymentAllocationValidation.kt:20-29` 的 `pendingRepaymentAmountKnown`：分配组成齐全且有已知上界（实收或同币种实扣减付款端费用）时可抵。B 的推论“假缺口主因是 `withPaid` 清空本金”合理（`U/FinancialRepaymentState.kt:51`） |
| B-7 | `FinancialAccountOverview.kt:53` 以 `summary.next.singleOrNull()?.bill?.id` 发起还款，同日多笔退化为 `null` | **成立** | `U/FinancialAccountOverview.kt:53` |
| B-8 | 改为传 `summary.next.map{…}.toSet()`，“直接命中既有 `repayBills` 多目标预填通道”（`FinancialAccountScreen.kt:155`） | **不成立** | 全仓无 `repayBills`。既有多目标通道是按**扣款日**：`U/FinancialAccountScreen.kt:152` 的 `onRepayDate` → `movement="repay-date"` → `:249` `FinancialRepaymentEditor(paymentDate=…)` → `U/FinancialRepaymentEditor.kt:35,44` 的 `dateTargets` + `repaymentDateDraft` |
| B-9 | `repaymentDateDraft` 应把付款日期预填为账单日而非 today | **问题成立，位置不准** | `repaymentDateDraft`（`U/FinancialRepaymentState.kt:68-76`）不设日期；日期与清偿日在 `U/FinancialRepaymentEditor.kt:28,39,42` 一律取 `initialDate`=今天。过期账单“已扣款”时应以扣款日预填——这一点我第 1 轮漏了，采纳 |
| B-10 | P2-10 的根因是 `CashRiskCards` 的 `when` 把 `incompleteDate` 排第一 | **成立（部分）** | `U/FinancialOutlookViews.kt:51` 的标题 `when` 确实先判 `incompleteDate`；且 `R/FinancialOutlook.kt:22-27` 已算出 `firstRiskDate` 与首个缺口额。另一半原因是 `gap()`（`:17-21`）遇任一 `null` 返回 `null`，使“基础最大缺口”空白。我第 1 轮只抓了后一半，采纳 B 的更省改法（§3 第 7 条） |
| B-11 | `FinancialPoolEditor.kt:61,125` 强依赖手填逗号分隔日期列表 | **不成立** | 编辑器是“期数 + 首期起止 / 首付日”（`U/FinancialPoolEditor.kt:37-41`），`:61` 是保留账单过滤、`:125` 是说明文字。P2-4 的必要性不受影响 |
| B-12 | 模拟器原尺寸见 `android/README.md:754` | **不成立** | 恢复命令在 `android/README.md:281`（及 `:838`）：`1170x2532` / density 480 |
| B-13 | `product-design.md:454` 写明“不自动放宽日期匹配规则” | **成立** | `docs/product-design.md:454` |
| B-14 | `StatementMatching.kt:12-40` 为精确匹配核心 | **行号偏** | `matchStatement` 在 `D/reconcile/StatementMatching.kt:23-48` |
| B-15 | `vm.statementImportSeed` 可扩展承载账户与期间 | **成立**，且是我漏掉的现成通道 | `U/HomeStatementDue.kt:65` 已用 `StatementImportSeed(bookId, accountId, note)` 带账户和期间备注进入流水导入，`U/CloudScreens.kt:456-459` 消费 |
| B-16 | P2-6 的“5 项低频能力”为：共享额度组、逐笔额度恢复、安排重核与版本、循环池份额手配、额度观测历史 | **不成立** | `final-plan.md` §3 五项为：转分期 / リボ试算、まとめてリボ、重核与版本树、共享额度组、逐笔额度恢复（`final-plan.md:172-178`）。B 漏了前两项，又加了两项清单外的 |
| B-17 | 新增列在备份恢复时由 `openYohakuDatabase` 自动迁移 | **成立** | `K/data/backup/BackupDatabase.kt:7-9` |
| B-18 | CL-2 属 “2.1 P0” | **不成立** | CL-2 在 `final-plan.md` §2.2（P1-A，`:108`） |

**决策点定义核查（B 计划 §二）**——对照 `final-plan.md:23,26,41-43,208-210`：

| 决策 | `final-plan.md` 的定义 | B 的写法 | 判定 |
|---|---|---|---|
| U-9 | 差额早于最早可得流水时，对正页要不要给“改期初”建议（`:23`） | “首页流水核对提醒去留” | **错**：P2-7 的提醒行为已由 `final-plan.md:149` 定稿，不是决策点 |
| U-11 | 网贷月还计算方式（`:26`） | “流水匹配容差策略” | **错**：容差已由 P2-8 定稿为“4 天仅作排序、不自动确认”（`:115`） |
| D-13b | 同批多条不同事实能否用一个批次开关确认（`:41,208`） | “已付未确认清偿对现金流影响” | **错** |
| D-16 | 截图对账默认主链路（`:42,209`） | “一步还款中平台确认语义形式” | **错**：一步清偿的默认语义已由 U-2 与 P0-13 定稿 |
| D-17 | 平台请求凭据轻重 / 整期门槛 / 缺页替代（`:43,210`） | 账期级总额核对落地形态 (a)(b)(c) | **大体对**，但漏了“整期门槛”与“缺页替代”两个子问题 |

### 1.2 C 计划（`devplan-r1-C-astra.md`）

| # | C 的陈述 | 判定 | 依据 |
|---|---|---|---|
| C-1 | 流水指纹按序列化内容计算并去掉生成 ID，新增默认字段可能令历史同一文件换指纹被再次导入（`R/FileWorkflowRepository.kt:21,36,52`） | **成立，且是我第 1 轮漏掉的真实缺陷** | `FP:74` 为 `Json{ignoreUnknownKeys=true; encodeDefaults=true}`；`statementFingerprint`（`R/FileWorkflowRepository.kt:21-25`）对**解码后再编码**的对象求哈希。给 `StatementRow`/`StatementFile`/`StatementInfo` 加 `= null` 默认字段后，旧文件会被编码出 `"balance_after":null` 等新键，指纹改变；已存批次的指纹（`statement_batches.fingerprint`）是旧算法算的，`previewStatement` 的去重（`:41`）对“同一文件、新 `file_id`”将失效。修法见 §3 第 2 条 |
| C-2 | `R/FinancialRepository.kt:159,169` 为确认预览 / 提交；普通计划比较 `R/FinancialPredictionFacts.kt:36`，池比较 `R/FinancialPools.kt:155` | **成立** | `previewFinancialBillConfirmation`:159、`commitFinancialBillConfirmation`:169；`predictionFacts`:36；`financialPoolStale`:155 |
| C-3 | 普通收支保存要求有效分类（`R/LedgerRepository.kt:170`） | **成立**，并对 CL-5 第①类补记有实际约束 | `:170` 无分类即报错——对正页批量补记必须当场选分类或只处理已有分类建议的行 |
| C-4 | `linkedTransferEventId` 指换汇转入，不应用来标识复用的银行出账 | **成立** | `financial_repayments.linkedTransferEventId` 外键指向 `events`（`K/data/db/FinancialLedgerEntities.kt:25,30`）；复用既有出账走 `previewRepayment` 的 `eventId` 路径（`R/FinancialLedgerRepository.kt:118-123`） |
| C-5 | `C/CommandExports.kt:29,36`、`C/FileCommandAdapters.kt:21,161` | **成立** | `recordScopeSelector`:29、`commandExports`:36、`StatementAdapter`:21、`fileCommandAdapters()`:161 |
| C-6 | `W/lib/protocol.ts:27,53`、`W/lib/service.ts:68`、`W/app/mcp/route.ts:9,25` | **成立** | schema 校验:27、`statement_info` 金额校验:53；任务打包:68；`submit_analysis_result`:9,25 |
| C-7 | 能力样例生成命令见 `android/README.md:715`；S24 尺寸与恢复见 `:830` | **成立** | `:715` 为带 `--max-workers=2` 的生成命令；`:830-838` 为尺寸设置与恢复 |
| C-8 | 布局阈值 `U/AccountsScreen.kt:51,133` | **基本成立** | `:51` 起为密度/阈值计算，`:133` 为 `AccountCell` |
| C-9 | `C/CommandUndoJournal.kt:14,50` 快照与依赖顺序 | **成立** | `deleteOrder`:14，按其读取快照:50 |
| C-10 | 旧手机仅懂 v1 时应只发其能理解的资料，“不静默丢弃有账务含义的字段” | **担忧成立，但现有架构已基本化解** | 流水任务的字段要求来自**手机端**拼出的指令（`CL/CloudRepository.kt:228` `STATEMENT_TASK_RULES`，`:38-41`），旧手机发出的任务不会要求新字段；即使助手多给，旧手机按 `ignoreUnknownKeys` 忽略，且新字段只是证据、不直接写账。因此**不需要新文件版本号**，只需 v1 追加可选字段 + 指纹兼容（§2.2 第 1 条） |
| C-11 | 测试类名（`FinancialPoolAdoptionTest`、`FileWorkflowStorageTest`、`CommandMoneyFactsUiTest`、`RepaymentCardPresentationTest` 等） | **全部存在** | 已逐个 `find` 核对 |

B、C 引用的所有测试类我也逐个核对过，均存在；唯一不存在的是我自己第 1 轮写的“新增 `StatementMatchingTest`”——匹配逻辑的 JVM 测试已在 `JT/FileProtocolsTest.kt` 中（§3 第 6 条）。

---

## 2. 对 B、C 计划的评判

### 2.1 对 B 计划

| 方面 | 立场 | 理由 |
|---|---|---|
| 决策点（§二） | **反对** | 四项定义错误（§1.1 表）。按 B 的写法向用户提问，会问出与 `final-plan.md` 无关的问题，并把已定稿的 P2-7、P2-8、P0-13 重新打开 |
| 阶段 1 覆盖 P0-1 | **反对** | `final-plan.md:87` 的核心是“扣了吗？”待办（已扣款 / 金额不同 / 还没扣）与已付直达原还款；B 只做了 `OVERDUE_UNCONFIRMED` 标签与滚动估算，验收也只写“标注逾期未确认” |
| 阶段 1 覆盖 P0-3 | **反对** | `final-plan.md:89` 要求三类处理（原值确认刷新快照 / 改值重算后续期 / 仅总额标待补拆分）；B 写成“确认只更新该 billId，核查同日其他账单保持活跃”，没有触及 stale 的真正根因（`R/FinancialPredictions.kt:56` 的事实比较、`R/FinancialPools.kt:155-158` 的池事实比较）。这是硬约束链起点，缺失会使后续批量确认继续误伤 |
| 阶段 1 P0-2 / P0-4 / P0-6 / P2-10 | **修改后同意** | 方向正确；P2-10 的“标题顺序”判断比我准（§1.1 B-10）。但 P0-2 须写明 `final-plan.md:88` 的“仅付足旧预测显示‘已付 ¥X，等实际请求额’”与真未知优先级 |
| 阶段 2 迁移集中（预留 `baseBillingJson`、`statementReminderEnabled`、`cardBillingPaymentDateOverride`、`unexplainedDiffMinor`） | **反对** | ①预留的列在阶段 3～7 之前无任何读写者，违反“每次修改后代码库一致、不留半成品”；②列的形态在对应阶段的决策与设计确定前就被锁死（例如 P1-12 存“扣款日覆盖”还是“归属账期”、P2-1 是否需要账户级列，都尚有更好选项）；③少几次迁移的收益很小——迁移只在门槛通过后才装到用户手机，每次都有 `DatabaseUpgradeTest` 与备份往返兜底。**按实际用到的阶段各升一次**（C 同此立场） |
| 阶段 2 P0-5 + P0-12 合并到规则保存预览 | **同意** | 与我和 C 一致；命令名按 B 的更正用 `financialRule.addVersion` |
| 阶段 2 P0-9 / P0-10 | **修改后同意** | 拆原因方向对；但 P0-9 的“零欠款 / 足额待确认 / 空账单不催补”与“等出账”在 B 中缺失 |
| 阶段 3 设置瘦身前置（P2-1～P2-4、P2-12 排在 P1-A 主路径之前） | **反对** | `final-plan.md` 把它们排在 P1-C（§2.4，在 P1-A/P1-B 之后），而用户在 U-6 补充中明确“真正重要的是校准流水和账单，以此推算下次要交多少”——主路径应先交付。B 的理由“为 P1-7 打底座”可以通过把 P2-1/P2-4 与 P1-7 放在同一阶段实现（我和 C 都这么做），无需提前 |
| 阶段 3 P2-1 用 `accounts.baseBillingJson` | **反对** | `final-plan.md:135` 要求“继承旧配置时保留生效版本”；账户上一列无版本，必须再同步写各模式规则版本，形成两处真源。规则 JSON 本身已版本化（`R/FinancialRepository.kt:80`），在各模式规则版本内加共享标记即可，无需迁移 |
| 阶段 3 P2-3 建卡一并建 `SINGLE` 规则与额度 | **同意** | 与我一致；云端沿用 `account.save` → `financialRule.addVersion` 多步，不必让 `account.save` 承载规则 |
| 阶段 4 P1-11 字段 | **反对** | 只加了期别起止、结账日、最低还款、`billing_date`，缺 `final-plan.md:109` 要求的状态（暂定 / 确定 / 未说明）、两种完整性分离、支付区分与分期期序、结构化页行定位、`balance_after` 与期初 / 期末余额；且把 `statement.import` 写成既定事项，等于替用户选了 D-16 的 B 方案 |
| 阶段 4 P1-10 | **反对** | B 写成“结账日 ±5 天边界消费快检”。`final-plan.md:116` 的 P1-10 是**余额**差额对照：流水 `balance_after` / 期初期末余额自动定位首个不一致行 + 次级手输观察值快检 |
| 阶段 4 P2-8 | **反对** | B 写成“重叠批次去重并跳过重复行”。`final-plan.md:115` 的 P2-8 是候选排序与行内确认。B 的“自动跳过重复行”还会碰到 `product-design.md:454` 与 CL-5“同日同额多笔保留在待处理区”的共识 |
| 阶段 4 P1-12 用扣款日覆盖列 | **修改后同意** | 能达到“无费移期”，但存“扣款日”在 P2-1 改账期后会与规则脱节；存“归属账期”由规则推算扣款日更稳（我的 `cardBillingMonth`） |
| 阶段 5 P1-1 / P1-2 | **反对** | ①以“用户输入卡 App 总额”为主入口，正是 U-6 推翻的旧方向（`final-plan.md:58` “手抄平台合计退居次级 / 后备”）；②“输入总额 == 本地预计 → 一键确认全部 N 笔”直接违反 P1-1③ 与 `D-7`（合计相等不给单笔盖章，防 `+300/−300` 互抵，`final-plan.md:112`）；③P1-2 被写成“一致直通确认”，而定稿的 P1-2 是废弃 `StatementBillChooser`、`statement_info` 默认关联整期（`:113`） |
| 阶段 5 CL-5 做成云端方案确认页上的“双层摘要” | **反对** | 这只在 D-16 选 B 时成立；`final-plan.md:111` 的 CL-5 是领回后的手机对正视图（五类分组）。应按 D-16 分支写 |
| 阶段 5 风险“`max(confirmedTotal, Σbills)` 防双重计入” | **同意（作为 D-17 = A/C 时的备款规则）** | 与 P1-1② 的“已反映实付不重复扣减”互补，第 3 轮应写入整期汇总层 |
| 阶段 6 P1-6 持久化 `unexplainedDiffMinor` | **同意**，推翻我第 1 轮“派生不落库” | `final-plan.md:124` 标题即“待查差额独立存放与导出”，且要“挂在该笔实际付款上待后续凭据解释”；派生值无法区分“用户声明的待查 ¥120”与“利息尚未填写” |
| 阶段 6 P0-13 推迟到 P1 之后 | **反对** | `final-plan.md` 把 P0-13 列在 §2.1 P0 批；它与 P1-6 改同一对文件，且是 U-2 用户直接拍板的高频诉求 |
| 阶段 7 P2-5“填可用额自动反推并写入占用基准” | **反对** | 违反 `final-plan.md:148`：采纳须用户主动选择并核对范围 / 恢复 / 共享；仅录总额不盲估；基准日前补记就地询问是否已含 |
| 阶段 7 P2-6 五项清单 | **反对** | 清单错（§1.1 B-16） |
| 阶段 7 P2-9 只替换术语 | **修改后同意** | 术语白话化有用，但 P2-9 定稿的重点是“免责长文收进 `?`、本机与云端同一状态用语”（`final-plan.md:150`） |
| 执行方式：Codex 写码 + Claude 串行构建 / 截图 / 复核；返工上限 2 轮 | **同意** | 三方一致 |
| 测试范围 | **修改后同意** | 列选总体克制；但门槛“零编译警告回归”在本项目无基线，不宜作为门槛；阶段 7 再跑一遍 `DatabaseUpgradeTest` / `BackupRoundTripTest` 无对应改动，属多余 |
| 提交：每阶段一次，或全部完成后一次 | **同意首选**，备选反对 | 跨 7 个阶段、含多次迁移与协议改动，不提交会让回退失去检查点 |

### 2.2 对 C 计划

| 方面 | 立场 | 理由 |
|---|---|---|
| 决策点（§二） | **同意** | 五项定义、选项与 `final-plan.md` 一致；“未定仍能做什么”一栏比我的更实用，第 3 轮应采纳这一栏 |
| 阶段 1 先做 P0-3 再做其他 | **同意** | 阶段内顺序更稳：P0-3 改的是事实刷新，P0-1/P0-2 改的是判定，先后颠倒会让测试期望值来回变 |
| P1-11 以“新增可协商的文件版本”承载 | **反对（保留 v1 追加可选字段）** | 新版本号意味着旧手机直接拒收（`FP` 的 `header(file.kind, file.version, …)` 校验）、服务端与两份交接包都要并存两套 schema，而收益（C-10 的担忧）已由“字段要求来自手机端指令”化解。指纹兼容是真问题，但用指纹规则修即可（§3 第 2 条） |
| P1-11 “交易行与本期应付组成分开表达” | **同意** | 与我的 `statement_info.components` 同构；`row.date ∈ [from,to]`（`FP:91`）决定了往期分期 / 结转不能进 `rows` |
| P1-11 原件持久关系（截图回看）可能需要附件归档与迁移 | **修改后同意** | 先核实现有上传原件在领取后是否仍可读；若不可读，只在阶段 3 增加“批次 → 原件附件”的最小关联，不扩到每个事实 |
| 阶段 2 不含 P0-7、P0-13（推到阶段 5） | **反对** | P0-7 在 `final-plan.md` 是无争议的 P0（`:93`，“纯本地 UI 预填”），P0-13 也在 §2.1 P0 批。两者改动小、直接回应 U-2，且既有 `paymentDate` 通道（§1.1 B-8）已具备，没有理由等阶段 4 的整期请求。C 的理由“依赖 4 的请求与来源定位”只适用于 P1-4 的整期多目标与复用已有出账，那部分我也放在后面 |
| 阶段 4 一次覆盖 CL-5、P1-1、P1-2、P1-3、P1-10、P1-12、P2-8、CL-4 | **修改后同意** | 依赖顺序与内容正确，但单阶段过大：同时引入对正视图、整期汇总、请求凭据（D-17）、余额定位、归期字段，复核与视觉验证都难以一次过门槛。建议按我的拆法：行级对正（含 P2-8、P1-12、P1-10、CL-4 行级）与整期汇总（P1-1～P1-3、CL-4 整期）分成两个阶段，各自迁移、各自提交 |
| 阶段 4 “单笔事实齐全可批量调用阶段 1 的确认逻辑，一次事务” | **同意** | 与我的“明细已核 → 批量确认”一致 |
| 阶段 5 P1-5“给每个明确目标保存有依据的可抵金额、币种与来源” | **修改后同意** | 方向对；但“为每个目标存可抵额”可能需要分配表加列。先评估能否由现有分配字段 + 新的 `unexplainedDiffMinor` 推出（已知部分 = 已填组成之和），推不出再加列，不预设 |
| 阶段 6 P2-1“账户级账期版本，遇到旧设置不同不得自动合并” | **同意**，与我的规则 JSON 共享标记兼容 | 我的实现提案满足该约束：只对用户勾选的模式写新版本，旧版本不动 |
| 阶段 6 U-11 “不一次实现所有算法” | **同意** | 与我一致 |
| 阶段 7 首屏、阶段 8 额度与提醒 | **同意（排期可接受）** | 我把 P2-7 放阶段 3 是因为它与 CL-2 改同一组文件并加截图按钮；C 先在阶段 3 接按钮、阶段 8 做降噪，也说得通。我保留自己的排法，但不坚持 |
| P0-10 “等出账”若需跨启动保留则持久化 | **反对预设持久化** | 先做会话内收起（`final-plan.md:96` 未要求持久）；用户实机验收觉得反复出现再加 |
| 每阶段 CL-1 核对清单 | **同意** | 比我的更强调“用不含真实账户的样例走创建 / 提交 / 发布 / 领取 / 重领”，第 3 轮采纳 |
| 测试节制 | **同意** | “表内测试名是选取相关方法的入口，优先改已有测试，仅在现有用例抓不到时新增小例”——最贴合项目约束 |
| 回退：“已升级用户库优先向前修复，不直接装旧 APK” | **同意** | 比我的“git revert + 备份恢复”更准确，第 3 轮采纳 |
| 提交方式交用户决定，建议按阶段提交、阶段 4 可拆 | **同意** | 与我一致 |

---

## 3. 我自己计划的修正

| # | 原写法（`devplan-r1-A-opus.md`） | 修正 | 来源 |
|---|---|---|---|
| 1 | 全文 9 处 `financialRule.save` | 改为 **`financialRule.addVersion`**（`C/CommandAdapters.kt:66`）。阶段 1 的 P0-5 预览输出、阶段 2 的 P0-12 回填参数（`backfill`）、阶段 7 的 `applyBillingTo` 与 `CREDIT_LINE` billing 都挂在这个命令上；协议文档与能力清单同名更新 | B-1 |
| 2 | §0 第 1 点“P1-11 不需要数据库迁移，旧手机读新文件只是忽略新字段” | 结论保留，**补一条兼容要求**：`statementFingerprint`（`R/FileWorkflowRepository.kt:21-25`）在求哈希前**删除本轮新增且值为 `null` 的键**（只删新键；旧可空键如 `statement_info:null` 原本就参与旧指纹，不能动），保证旧文件在新版本上的指纹与库中已存值一致；`JT/FileProtocolsTest.kt` 加一例“旧样例指纹在新代码下不变”。这是本阶段唯一必须新增的回归用例 | C-1 |
| 3 | 阶段 2 P1-6：待查差额“派生值，不落库、不写 `sourceFee`” | 改为 **`financial_repayments.unexplainedDiffMinor INTEGER NULL`**，并入阶段 2 的同一次迁移（与 `defaultCardPaymentChoice` 同为 42→43）；`previewRepayment` 校验改为“实收 + 付款端费用 + 待查差额 = 实扣”（同币种）；`C/CommandExports.kt:121-126` 导出该字段；仍不写 `sourceFee` | B 阶段 6、C 阶段 5、`final-plan.md:124` |
| 4 | §3.1 迁移约定只写了 `DatabaseUpgradeTest` 与 `BackupRoundTripTest` | 增补：每个迁移阶段同步检查 `C/CommandUndoJournal.kt:221-243` `migratedRecord`（调整 `:222` 的版本早退阈值，为旧撤销记录补新 NOT NULL 列默认值）；新业务表若可被命令写入则加入 `deleteOrder`（`:14`）与 `names()`；`DatabaseUpgradeTest` 加一例“旧版本撤销记录在新库上可撤销” | B-3、C 第四部分 |
| 5 | §3.2 能力清单只写“重新生成” | 增补：新增命令时同步改 `JT/data/command/CommandCapabilitiesTest.kt:17,20` 的 90 计数 | B-2 |
| 6 | 阶段 4 测试“`StatementMatching` 当前在仪器侧，新增 `JT/domain/reconcile/StatementMatchingTest.kt`” | 改为在已有的 **`JT/FileProtocolsTest.kt`** 中扩展匹配用例（4 天排序、同日同额歧义），不新建测试类 | 自查 |
| 7 | 阶段 1 P2-10：“`gap()` 取第一个 `null` 之前最小余额作为已知至少差” | 简化为：①`U/FinancialOutlookViews.kt:51` 标题顺序改为“当前缺口 > 首个已知缺口（`firstRiskDate`，`R/FinancialOutlook.kt:22-27` 已有）> 资料待补”；②“已知至少差 ¥X”直接用已算出的首个缺口额，仅在其早于首个未知项时显示；③`gap()` 仅在需要显示“最大缺口”时补前缀下界。改动更小，避免重复计算 | B-10 |
| 8 | 阶段 2 P0-7：“单组直接用 `repaymentDateDraft` 预填”；阶段 1“已扣款”打开还款编辑器 | 明确**复用既有 `paymentDate` 通道**：总览按钮与“扣了吗？→ 已扣款”都走 `U/FinancialAccountScreen.kt:249` 的 `FinancialRepaymentEditor(paymentDate=…)`；并在 `U/FinancialRepaymentEditor.kt:39,42` 增加：`paymentDate ≤ 今天` 时付款日与清偿日以该扣款日预填（否则仍为今天） | B-8、B-9 |
| 9 | 阶段 3 CL-2：新建 `StatementScreenshotLauncher` | 改为**扩展既有 `StatementImportSeed` / `vm.statementImportSeed`**（`U/HomeStatementDue.kt:65`、`U/CloudScreens.kt:456-459`）：加期间、扣款日、待查差额字段，各入口只负责构造种子；任务说明仍由 `CL/CloudRepository.kt:228` 拼装 | B-15 |

另外两处措辞收紧：
- 阶段 4 CL-5 第①类补记：写明“普通收支必须有分类（`R/LedgerRepository.kt:170`），对正页批量补记只对已有分类建议或用户当场选择的行执行”（C-3）。
- §6 回退一行改为 C 的表述：“已升级的用户库优先向前修复；只有用户明确接受备份时点后记录会丢失时，才从升级前备份恢复。”

**阶段迁移数修正后**：阶段 2（`defaultCardPaymentChoice` + `unexplainedDiffMinor`）、阶段 3（`statementReminder`）、阶段 4（`cardBillingMonth` + 余额观察表）、阶段 5（按 D-17）——共 4 次，均为“本阶段即读写”的列 / 表，不预留。

---

## 4. 三份计划主要差异与修正后立场

| 差异 | A（第 1 轮） | B | C | **A 修正后立场** |
|---|---|---|---|---|
| 阶段数与切分 | 9 阶段，阶段 4 建议拆 4a/4b | 7 + 1 暂缓 | 9 阶段 | 保持 9 阶段；**行级对正与整期汇总分为两个阶段**（我的 4 / 5），反对 C 合并为一个 |
| P1-A 主路径与设置瘦身谁先 | 主路径（3→6）先，设置瘦身在 7 | 设置瘦身（阶段 3）先 | 主路径（3→5）先，设置在 6 | **主路径先**（U-6 补充 + `final-plan.md` 批次顺序）；P2-1/P2-4 与 P1-7 同阶段 |
| P0-7、P0-13 位置 | 阶段 2 | P0-7 阶段 2，P0-13 阶段 6 | 都在阶段 5 | **都在阶段 2**（P0 批、改动小、既有 `paymentDate` 通道可用）；整期多目标与复用已有出账（P1-4）留到整期汇总之后 |
| 迁移集中与否 | 按阶段，4 次 | 阶段 2 集中一次并预留未来列，D-17 另加 | 按阶段，不预分配 | **按阶段、只为本阶段读写的列升版本**（4 次）；反对预留 |
| P1-11 兼容方式 | v1 追加可选字段，组成放 `statement_info.components` | v1 追加少量字段 + 既定 `statement.import` | 新增可协商文件版本 | **v1 追加可选字段 + 指纹只忽略新增空键**；`statement.import` 按 D-16 |
| P1-1 主入口 | 自底向上整期汇总，明细已核才批量确认 | 手输总额，相等即批量确认 | 自底向上，明细已核才批量确认 | 维持 A/C；B 方案违反 `D-7` |
| P1-6 待查差额 | 派生不落库 | 持久列 | 持久记录 | **改为持久列**（§3 第 3 条） |
| P1-12 字段 | `events.cardBillingMonth` | `events.cardBillingPaymentDateOverride` | 消费级实际归属（未定名） | 维持“归属账期”，理由见 §2.1 |
| P2-1 承载 | 规则 JSON 共享标记，无迁移 | `accounts.baseBillingJson` | 账户级账期版本（形式未定） | 维持规则 JSON；满足 C 的“版本保留、不自动合并” |
| P2-7 位置 | 阶段 3（随 CL-2） | 阶段 7 | 按钮阶段 3、降噪阶段 8 | 保留阶段 3，可接受 C 的拆法 |
| D-16 最晚时点 | 阶段 3 开工前 | （定义错误） | 阶段 3 开始前 | 一致：**阶段 3 开工前** |
| D-17 最晚时点 | 阶段 5（整期汇总）开工前 | 阶段 4 前，或阶段 2 前以合并迁移 | 阶段 4（含整期）开始前 | 一致于“**整期汇总阶段开工前**”；阶段 3 只需保存原件头与覆盖证据，不受影响。反对为了合并迁移把它提前到阶段 2 |
| D-13b 最晚时点 | 阶段 4 前（D-16 = B 时提前到 3） | （定义错误） | 阶段 4 前 | 维持我的写法 |
| U-9 最晚时点 | 阶段 4 前 | （定义错误） | 阶段 4 期初引导前 | 一致；采纳 C 的“未定时只交付共识部分，不主动建议改期初” |
| U-11 最晚时点 | 阶段 7 前，未答则只做与算法无关部分 | （定义错误） | 阶段 6 实现该账户算法前 | 一致 |
| 何时问用户 | 批准计划时一次问齐五项 | 分阶段 | 各自最晚时点前，未定可先做共识部分 | **批准时一次询问，但不阻塞**：采纳 C 的“未定仍能做什么”，任何一项未答只影响其分支部分 |
| 执行分工 | Codex 每阶段新会话实施，Claude 构建 / 测试 / 截图 / 复核，2 轮不收敛接手；难 UI 先出三主题草图 | 同，返工上限 2 轮 | 同 | 三方一致；保留“阶段 4 对正视图与阶段 8 首屏由 Claude 先给三主题结构草图” |
| 用户实机验收节点 | 阶段 2、5、8 后 | 未写 | 未写 | 保留 |
| 提交方式 | 每阶段一次（不加 Co-Authored-By），由用户决定 | 每阶段一次；备选全部完成后一次 | 用户决定，建议按阶段 | **每阶段一次**；反对“全部完成后一次” |
| 测试规模 | 每修复至少一例可在修复前失败，改断言不删测试 | 较全，含额外门槛 | 最节制，优先改已有测试 | 采纳 C 的表述作为 §3.4 原则；保留“被推翻的旧断言改写、不跳过” |

---

## 5. 建议第 3 轮合并稿的基础

- **骨架**：A 的 9 阶段（行级对正 / 整期汇总分开），P0 全部在阶段 1～2。
- **从 C 吸收**：决策点“未定仍能做什么”栏；P1-11 指纹兼容与“交易行 / 组成分开”的表述；CL-1 端到端样例走查；测试节制原则；向前修复的回退口径；P0-3 在阶段 1 内先行。
- **从 B 吸收**：`financialRule.addVersion` 命令名；`migratedRecord` 与 `deleteOrder` 的迁移连带；`CommandCapabilitiesTest` 计数；P2-10 标题顺序的简化修法；过期扣款按扣款日预填；`statementImportSeed` 复用；整期备款 `max(平台确认额, 明细合计)` 防重复的规则（D-17 = A/C 分支）。
- **不吸收**：B 的决策点定义、集中预留迁移、手输总额主入口与合计相等批量确认、P2-5 自动写基准、P2-6 清单、P2-8 去重改写；C 的新文件版本号、阶段 4 合并、P0-7/P0-13 后移。
