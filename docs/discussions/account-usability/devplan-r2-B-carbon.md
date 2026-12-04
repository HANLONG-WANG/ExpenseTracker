# 开发计划第 2 轮互评与修正（B · Gemini 4 Carbon）

> 核查基线：`master`（`497091e`），遵循 `10-devplan-brief.md` 只读核实源码与文档。
> 最高依据：`user-answers.md`（U-1～U-8）＞ `final-plan.md`（用户已批准定稿）＞ `10-devplan-brief.md` 项目约束。
> 路径缩写沿用定稿：`K = android/app/src/main/java/com/yohaku/expensetracker/`，`R = K/data/repository/`，`U = K/ui/features/`，`D = K/domain/`，`C = K/data/command/`，`CL = K/data/cloud/`，`FP = K/data/files/FileProtocols.kt`，`HP = docs/mcp-implementation-handoff-package/reference/`，`JT = android/app/src/test/java/com/yohaku/expensetracker/`，`IT = android/app/src/androidTest/java/com/yohaku/expensetracker/`。

---

## 一、对 A、C 第 1 轮计划中事实陈述的逐项核查

### 1.1 对 A 计划（`devplan-r1-A-opus.md`）的事实核查

| 序号 | A 的事实陈述 | 核查结论 | 源码核实依据（`路径:行号`）与技术后果 |
|---|---|---|---|
| A-F1 | 规则保存云端命令为 `financialRule.save`（`:176, 180, 219, 221, 415, 418, 426`） | **不成立** | 沿用了 `final-plan.md:91` 的笔误。`CommandRegistry` 注册的真实命令名是 **`financialRule.addVersion`**（`C/CommandAdapters.kt:20, 66`；协议文档 `docs/formats/yohaku-command-protocol-v1.md:160`），代码库不存在 `financialRule.save`。 |
| A-F2 | `P1-11` 以 v1 追加可选字段（含 `balance_after: FileMoney?`、`opening/closing_balance: {date, amount: FileMoney}?`）天然兼容旧文件、无需改指纹与金额类型（`:14, 249-253`） | **部分成立（漏 2 个破坏性陷阱）** | **成立部分**：`FP:74` 确为 `ignoreUnknownKeys = true`；`docs/formats/statement.v1.schema.json:1-685` 无 `additionalProperties: false`；`HP/lib/protocol.ts:24-57` 仅校验已知字段；`FP:91` 与 `HP/lib/protocol.ts:52` 均强制 `row.date ∈ [from, to]`，将区间外往期分期/循环结转放入 `statement_info.components` 规避区间报错的判断完全正确。<br>**不成立/遗漏陷阱 ①（历史批次指纹漂移）**：`FP:74` 同时配置了 **`encodeDefaults = true`**！而 `statementFingerprint(file)`（`R/FileWorkflowRepository.kt:21-25`）直接对 `FileProtocols.json.encodeToJsonElement(file)` 计算 SHA-256。一旦给 `StatementFile / StatementRow / StatementInfo` 新增默认 `= null` 的可选属性，旧 v1 文件解码再编码会多出 `"balance_after":null` 等键，导致同一份历史 v1 文件（若换 `file_id` 重导）指纹改变、穿透 `R/FileWorkflowRepository.kt:43` 判重。<br>**不成立/遗漏陷阱 ②（负余额被拒收）**：`FileProtocols.Validation.money`（`FP:176-181`）与 `HP/lib/protocol.ts:29` 均写死非负正则 `(0\|[1-9][0-9]*)(\.[0-9]+)?`。银行当座贷越（负余额）或信用卡溢缴款/退款贷方余额用 `FileMoney` 会直接校验报错，须单独定义允许负号（禁 `-0`）的有符号余额类型。 |
| A-F3 | 数据库迁移只需改 `YohakuDatabase.kt`、`DatabaseUpgradeTest`、`BackupRoundTripTest`（`:115-118`） | **不成立（漏掉 `CommandUndoJournal` 硬校验）** | ① 新建业务表（如阶段 4 `account_balance_observations`、阶段 5 `financial_requests`）若被命令触碰但未加入 `C/CommandUndoJournal.kt:14-19` 的 `deleteOrder`，撤销时会在 `:364` `check(change.table in deleteOrder)` 崩溃，且需同步 `:93-102` `names()` 与 `U/command/CommandScreens.kt:293-300` `undoObjectType`。<br>② 给既有表加列（`accounts.defaultCardPaymentChoice`、`accounts.statementReminder`、`events.cardBillingMonth`）后，`CommandUndoJournal.conflicts()`（`C/CommandUndoJournal.kt:281-284`）严格计算 `columns - change.after.keys`，注释明写 *“Unknown/missing columns cannot be silently treated as null”*。若不在 `migratedRecord()`（`C/CommandUndoJournal.kt:221-243`，现仅处理 `<40`）补齐旧版本日志的新列确定性默认值，升级前执行过的相关云端方案在升级后将全部报“日志缺少字段”而无法撤销。 |
| A-F4 | `P1-12` 在 `R/CardPayments.kt:44-48` 读取 `events.cardBillingMonth` 即可改扣款日重建（`:306-308`） | **部分成立（漏 `:86` 过去日期保护阻断）** | `recordedSinglePaymentDate`（`R/CardPayments.kt:45-49`）确是计算入口，但 `refreshCardEntryPrediction`（`R/CardPayments.kt:86-87`）有硬守卫：`val protected = bills.any { it.confirmed || it.date < LocalDate.now(clock).toString() } || ...; if (protected) return`。用户往往在原预计扣款日过后对账时才发现“月末刷卡滑到下期”；若不对未确认、无还款分配、未办理的 `CARD_ENTRY` 显式移期放行 `it.date < today`，保存归期后旧账单将卡死在过去日期不更新。 |
| A-F5 | `P1-6` 待查差额仅作前端派生值 `实扣 − 实收 − 付款端费用`，无需落库或改仓库校验（`:206`） | **不成立** | 核查 `R/FinancialLedgerRepository.kt:130-131`：当同币种 `received != null && sourceFee != null`（例如已知银行手续费为 `0`、平台实收 `¥10,000`、银行实扣 `¥10,120`）时，现有代码强制 `require(received + sourceFee == paid)`，会直接抛异常阻断保存！而在 `received == null`（仅知建议本息费合计 `¥10,000`、实扣 `¥10,120`）时，A 的公式因 `received` 为空根本算不出差额。且 `final-plan.md:124`（`D-15` 收敛）明确要求“待查差额挂在该笔实际付款上待后续凭据解释，同步进入还款预览和导出”。 |
| A-F6 | 还款编辑器 `update()` 在 `:47` 复位 `confirmed`，改 `:56` 初值即可（`:21, 205`） | **行号微偏 + 状态双轨需注意** | `update()` 实际在 `U/FinancialRepaymentEditor.kt:49-52`，且 `:51` `v.copy(confirmed=false)` 复位的是 `RepaymentDraft.confirmed`（序列化字段，未绑定控件），真正控制开关（`:113`）和提交 `platformConfirmed`（`:89`）的是 `:56` 的独立 `var confirmed by remember(session)`。实施 `P0-13` 时必须在 `update()` 内联动重评 `:56` 的 `confirmed`，否则初值设为 `true` 后用户改金额不会自动回落 `false`。 |
| A-F7 | 其余核心定位与仓库事实（`:13-26`） | **成立（含 3 处 1～12 行微偏）** | `K/data/db/FileWorkflowEntities.kt:10-11`、`K/data/backup/BackupArchive.kt:30-45`、`D/finance/FinancialRules.kt:130-146,161`、`R/FinancialPredictions.kt:53,57`（注：`predictionFacts != savedFacts` 在 **`:55`**，非 `:56`）、`R/FinancialPools.kt:155-158`、`R/CashTimeline.kt:28,67-69`、`R/FinancialAccountSummary.kt:19-23`（注：置空 `cashRequiredMinor` 在 **`:36`**，非 `:34`）、`U/CashTimelineView.kt:76`、`U/command/CommandScreens.kt:260-266,364`、`IT/EntryLifecycleStorageTest.kt:120`、`U/StatementDifferenceSheets.kt:117-121,141-154`、`U/StatementsScreen.kt:149-156,163-164`、`D/reconcile/StatementMatching.kt:27,32,41-46`、`U/AccountsScreen.kt:50-62`、`K/ui/theme/YohakuTheme.kt:25-27`、`K/data/db/YohakuDatabase.kt:147,447,460-462`、`android/README.md:259-283`（注：`-Dyohaku.updateCapabilities=true` 在 **`:247`** 和 **`:715`**，非 `:233-235`）均核对属实。 |

---

### 1.2 对 C 计划（`devplan-r1-C-astra.md`）的事实核查

| 序号 | C 的事实陈述 | 核查结论 | 源码核实依据（`路径:行号`）与技术后果 |
|---|---|---|---|
| C-F1 | 规则保存命令写为 `financialRule.save`（`:51, 99`） | **不成立** | 与 A 相同，沿用了 `final-plan.md:91` 笔误；实际命令名为 **`financialRule.addVersion`**（`C/CommandAdapters.kt:66`）。C 引用的其余命令名（`account.save` `:42`、`financialPool.save` `C/FinanceCommandAdapters.kt:173`、`financialBorrowing.save` `:298`、`creditLimit.save / creditLimitGroup.save / creditLimitRecovery.confirm` `:318,328,341`）全部**成立**。 |
| C-F2 | `P1-11` 建议“以新增可协商的文件版本承载新语义，保持 v1 解码与验证”（`:58, 60`） | **部分成立（顶层升 `version:2` 有线上部署硬阻断）** | 核查 `FP:167`（`check("$.version", version == 1)`）、`docs/formats/statement.v1.schema.json:10`（`"const": 1`）、`HP/lib/protocol.ts:27`、`HP/lib/service.ts:58, 68`：参考服务端对 `type="statement"` 强绑 `statement.v1.schema.json`，且 `CL/CloudRepository.kt:226-240` 的 `prepareStatementTask` 只上传源文件与 `ImportIdentifiers`（`FP:65-66`，无能力清单或版本协商字段）。若直接将顶层改为 `version: 2`，未同步重部署的线上工作台会在 `submitResult` 报 422 拒收，旧手机也会整包报错。更优解是：**电文保持 `version: 1` 追加可选字段 + 在 `ImportIdentifiers`（`FP:65`）与 `taskContext`（`CL/CloudRepository.kt:230`）新增客户端扩展能力声明**，既满足 C“旧手机不静默丢弃账务字段”的安全要求，又不触发线上 schema 硬拒收。 |
| C-F3 | “若现有上传临时文件在导出／恢复后不可读，把实际需要回看的原件纳入现有附件归档与备份”（`:59`） | **事实成立，但改归档有媒体 GC 副作用** | 核查 `CL/CloudRepository.kt:87, 166, 208`（云源文件存于 `filesDir/cloud/<localId>/`）与 `K/data/backup/BackupService.kt:49`（仅备份 `repository.mediaRoot` 至 `attachments/`）：云任务源图确实不进备份。但 `K/data/db/YohakuDatabase.kt:139-140` 的 `fileReferenced` 仅检查 `attachment_links`、`receipt_images`、`draft_media` 三张表——若把对账截图拷进 `mediaRoot` 却不加新引用表并改写 `fileReferenced` SQL，会被媒体清理误删或永久堆积备份体积。阶段 3 不宜暗扩备份范围，维持 `statement_batches.originalJson` 随库备份即可。 |
| C-F4 | `P1-12` 在 `R/CardPayments.kt:45, 76` 重建时读取确认的实际归属（`:75`） | **部分成立（同 A-F4）** | 行号准确，但同样须放开 `R/CardPayments.kt:86` 对未确认且无清偿关联的 `CARD_ENTRY` 在 `it.date < today` 时的显式移期重算。 |
| C-F5 | 指纹去 ID 规范化、负余额、撤销日志新列、换汇关联、可抵校验、逻辑快照备份等底层事实（`:58-59, 79, 86-89, 136-138`） | **全部成立（精准度极高）** | 逐一核实：`R/FileWorkflowRepository.kt:21-25, 36, 52` 指纹计算；`FP:176-181` 非负金额限制导致负余额需扩展；`C/CommandUndoJournal.kt:14, 50, 221-243, 281-284` 快照表顺序与跨版本列检查；`R/FinancialLedgerRepository.kt:125` `linkedTransferEventId` 确指转入付款账户的换汇而非银行已扣款分录；`R/RepaymentAllocationValidation.kt:20-29` 任一分配缺拆分即整笔不抵扣；`K/data/backup/BackupDatabase.kt:7` 与 `K/data/backup/BackupService.kt:42, 84, 122` 逻辑快照与暂存库迁移；`android/README.md:715, 830` 命令与分辨率恢复——全部准确。 |

---

## 二、对 A、C 第 1 轮计划的逐项评判

### 2.1 对 A 计划（`devplan-r1-A-opus.md`）的评判

1. **阶段划分与依赖：修改后同意**
   - **同意之处**：① 严格满足 `P0-3`（阶段 1）→ `P1-11`（阶段 3）→ `CL-5`（阶段 4）→ `P1-1`（阶段 5）硬约束；② **将阶段 4（行级对正，且进一步拆为 `4a / 4b`）与阶段 5（整期应付汇总与平台请求）分开**是三份计划中最务实的切分——既控制了单次无 Gradle 盲写会话的规模，又使 `D-17` 推迟到阶段 5 前才阻塞；③ 将 `P2-7` 提至阶段 3 与 `CL-2` 同批改 `U/HomeStatementDue.kt:43-77`，避免同一弹层改两遍、拍两次六外观截图；④ 将设置瘦身与网贷池（`P2-1～P2-4, P2-12, P1-7`）放在对正与还款之后（阶段 7），让存量账户高频痛点先落地，且 `P2-12` 可直接消费阶段 5 的连续两期偏差数据。
   - **需修改之处**：① **`P0-5` 应从阶段 1 移入阶段 2 与 `P0-12` 合并**：两者改的是同一对函数 `previewFinancialRule / commitFinancialRule`（`R/FinancialRepository.kt:44-83`）与同一个 `financialRule.addVersion` 适配器，分两阶段会返工同一预览页；② **还款模块不宜拆成阶段 2（`P0-7, P0-13, P1-6`）与阶段 6（`P1-4, P1-5`）两次大改**：尤其 `P1-6` 并非纯 UI 派生（见 A-F5），拆开会导致 `FinancialRepaymentEditor`、`FinancialLedgerRepository` 与六外观截图重复做两轮，建议学 C 在阶段 6 一次性交付完整还款链路（若用户急需 P0 单目标一步清偿，阶段 2 最多只做零迁移、零仓库改动的 `P0-7 + P0-13` 初值预填，`P1-6` 仍归阶段 6）。
2. **条目覆盖完整性：同意**
   - `final-plan.md` 全部 42 项（含 §3 五项低频功能与“附”，以及 `P2-11` 暂缓、`CL-1` 阶段门槛）逐条有明确落点，无遗漏。
3. **忠实于 `user-answers.md` 与 `final-plan.md`：同意**
   - 五个未决项（`D-16, U-9, D-13b, D-17, U-11`）均单列决策分支，未预设结论；严格遵守 `U-1(a)` 不做校准分录、`U-6` 自底向上对正、`D-7` 区分“合计相符”与“明细已核”、`U-7` 不新增任何借款入口、`U-5(a)` 五项功能保留能力并下沉。
4. **测试范围合理性：修改后同意**
   - **同意之处**：§3.4 明确“不为几乎不会发生的组合写专门用例、被推翻的旧断言改写而非 `@Ignore`”，且精准点出了会被 `P0-1/P0-2` 推翻的 `IT/EntryLifecycleStorageTest.kt:120` 与需新增纯函数单测的 `StatementMatchingTest`。
   - **需修改之处**：阶段 8 末尾（`:468`）和阶段 9 末尾（`:491`）**连续跑了两次“完整外观矩阵”**。阶段 9 仅有 `P2-5`（及纯 Web 的 `CL-3`），按 `10-devplan-brief.md:24`“完整外观矩阵、系统和性能专项只在发版前或大改后运行”，阶段 8 跑改动集 `looks=all visual=true` + 320dp 窄屏即可，完整外观矩阵与系统/性能专项只在阶段 9 全部收尾时跑 **1 次**。
5. **可执行性与风险控制：修改后同意**
   - §5.1 提出“阶段 4 对正视图、阶段 8 首屏合并由 Claude 先给三主题结构草图再交 Codex”非常切中要害；但必须补上 **A-F1～A-F5**（`financialRule.addVersion` 命令名、`statementFingerprint` 纯 v1 指纹兼容、`SignedFileMoney` 负余额、`CommandUndoJournal` 跨版本列与 `deleteOrder`、`CardPayments.kt:86` 移期守卫、`FinancialLedgerRepository.kt:131` 待查差额持久化），否则阶段 2～5 会在编译或撤销测试中直接踩坑。

---

### 2.2 对 C 计划（`devplan-r1-C-astra.md`）的评判

1. **阶段划分与依赖：修改后同意**
   - **同意之处**：① 阶段 1 先做 `P0-3` 再做现金流判定，把 `P0-5` 与 `P0-12` 合并在阶段 2 一次改完规则预览；② 阶段 5 集中交付全部还款改造（`P0-7, P0-13, P1-4～P1-6`），阶段 6 集中交付建卡、共享账期、默认参数与网贷共同月还池（`P2-1～P2-4, P2-12, P1-7`），模块内聚度极高，不反复触碰同一编辑器。
   - **反对/需修改之处**：**反对将行级对正（`CL-5, P1-10, P1-12, P2-8, CL-4`）与整期应付/请求（`P1-1, P1-2, P1-3`）全部塞进同一个阶段 4**（`:14, 66-81`）。该阶段横跨匹配引擎、消费归期、行后余额定位、观察表、整期组成归集、防二次抵扣算式、持久请求实体、云端导出/适配器/撤销日志与三主题新大页，在 Codex 无法运行 Gradle 的约束下，单会话盲写体量过大（C 自己在 `:135` 也承认需拆提交），且导致 `D-17` 提前卡死整个阶段 4。**应按 A 拆成独立的阶段 4（行级对正，再分 `4a/4b`）与阶段 5（整期汇总与请求）**。另外，`P2-7`（提醒只留最近一期+可关）建议随阶段 3 改 `HomeStatementDue.kt` 一并完成，不必拖到阶段 8 二次改同一组件。
2. **条目覆盖完整性：同意**
   - 42 个条目完整覆盖，阶段 7 表格对 `final-plan.md` §3 五项低频功能的落点与浮出条件逐一对齐。
3. **忠实于 `user-answers.md` 与 `final-plan.md`：同意**
   - 对金额证据边界（确定额 / 可比旧估值 / 已知下界 / 真未知、已抵实付防二次扣减、外部流水行 vs 已记银行出账分录、初始零占用确知前提）的把握最为严密，五个决策点均诚实保留选项边界。
4. **测试范围合理性：同意**
   - 明确“优先改已有测试，仅在现有用例抓不到时新增小例；窄屏与完整矩阵留发版/大改门控”（`:138`），完全符合项目测试约束；补充 A 指出的 `EntryLifecycleStorageTest:120` 旧断言更新与 `StatementMatchingTest` 纯函数单测即可。
5. **可执行性与风险控制：修改后同意**
   - 对数据库快照恢复、`CommandUndoJournal` 旧日志兼容、四数同屏核对（银行分录数、剩余本金、本期应付、仍需备款）的风险把控极佳；需修正 **C-F1**（`financialRule.addVersion`）、**C-F2**（改用 v1 可选扩展 + `ImportIdentifiers` 能力声明替代顶层升 `version:2`）、**C-F3**（不暗扩 `mediaRoot` 附件备份以免撞上 `fileReferenced` GC）与 **C-F4**（`CardPayments.kt:86` 守卫）。

---

## 三、B 第 1 轮计划（`devplan-r1-B-carbon.md`）的自查推翻与修正清单

经本轮回读 `user-answers.md`、`final-plan.md` 全文及核查源码，我自己第 1 轮计划存在以下严重偏差，**在此明确推翻并彻底修正**：

1. **【重大推翻】5 个未决决策点中有 4 个编号张冠李戴（B1 `:103-109`）**
   - B1 误将 `U-11` 写成“流水匹配容差”、`U-9` 写成“首页核对提醒去留”、`D-13b` 写成“未确认还款现金流影响”、`D-16` 写成“一步还款勾选框形式”。
   - **修正**：全部恢复 `final-plan.md` §0.2/§0.3 的真实定义——**`D-16`**（云端截图对账默认主链路）、**`D-17`**（平台请求凭据轻重、整期门槛与缺页替代）、**`D-13b`**（云端方案确认页同批次跨事实单开关 vs 逐事实确认）、**`U-9`**（差额早于最早流水时是否给改期初建议）、**`U-11`**（网贷月还计算方式）。
2. **【重大推翻】`P1-1 / P1-2 / P1-3` 背离了 `U-6` 补充与 `D-7` 底线（B1 `:273-276, 289`）**
   - B1 把“手抄平台总额 == 本地预计总额时一键把当期全部账单标为已确认”写成主流程，直接违反 `U-6` 补充（手抄退居次级后备，核心是对正流水与账单）与 `D-7`（严禁仅因总额相等给未核单笔盖章，防 `+¥300/−¥300` 互抵）；且漏掉了 `P1-2` 废弃 `StatementBillChooser` 与 `P1-3` 实际 `payment_date` 优先于周末推算的本义。
   - **修正**：完全按 A/C 与 `final-plan.md:112-114` 重写为自底向上整期组成归集、防重复扣减备款算式、严格区分“合计相符”与“明细已核”（仅明细全核无差才可批量走 `P0-3` 确认）。
3. **【重大推翻】`P1-10`、`P1-11`、`P2-5`、`P2-6`、`P2-8` 偏离定稿要求**
   - `P1-10`：删除 B1 自造的“±5天边界消费快检”，恢复为 **`balance_after` / 期初期末余额自动定位首个连续可证不一致行 + 次级手输同口径观察值快检**（`final-plan.md:116`）。
   - `P1-11`：补齐 `statement_info` 状态（含未说明）、交易区间完整性与本期应付组成完整性分离、`components` 承载区间外分期/结转、多原件页行定位、有符号余额字段、`STATEMENT_TASK_RULES` 与 Web 预览；且不再把受 `D-16` 控制的 `statement.import` 预设为必做主链路。
   - `P2-8`：恢复为 **`StatementMatching` 4 天排序窗口候选排序、同日同额多笔歧义可选、行内分别确认关联与改额**（`final-plan.md:115`）。
   - `P2-5`：删除 B1“输入可用额反推 `occupiedBaselineMinor`”（库内真实字段为 `CreditLimitConfigEntity.usedTotalMinor` + `basisJson`，`R/CreditLimits.kt:148-156`），恢复 `D-10` 收敛的**展示带日期观察值、仅填总额度不盲估、基准日前补记不按净差扣减而就地询问是否已含**（`final-plan.md:148`）。
   - `P2-6` & `P1-8`：修正 B1 `:330` 漏掉的 §3 前两项（**事后转分期/リボ试算** `U/FinancialAccountOverview.kt:96-99,116-127`、**まとめてリボ** `:110,171`），并补齐去掉 `U/NativeApp.kt:920`“账单、计划与金融规则”中转层与账户卡片双列单行副标。
4. **【重大修正】放弃阶段 2“集中预埋未来阶段空列”的做法，修正 `accounts.baseBillingJson` 设计**
   - 核查 `C/CommandConfirmation.kt:94, 110, 149` 发现：命令试运行直接序列化整行实体（`encoded(a)`、`encoded(e)`、`encoded(r)`）进入前后对比快照。若阶段 2 提前给阶段 4/6/7 预埋死列，未实现功能的裸字段会立刻污染阶段 2～5 的云端方案 diff；且 B1 用无版本 `accounts.baseBillingJson` 存共享账期会丢失 `effectiveFrom` 历史版本，违反 `final-plan.md:135`。
   - **修正**：改为**按实际改表阶段递增版本号**；`P2-1` 共享账期采纳 A/C 方案，保存在版本化的 `FinancialRuleEntity.json` 内（零改表、完整保留生效版本）。
5. **【代码细节勘误】修正 B1 的 6 处符号与行号错误**
   - 信用卡类型枚举与存库值是 **`AccountType.CREDIT`**（`K/ui/features/NativeApp.kt:812`、`R/FinancialPools.kt:167`），绝非 `CREDIT_CARD`（B1 `:161, 177` 迁移 SQL 若写 `'CREDIT_CARD'` 会 0 行命中！）。
   - 账户命令为 **`account.save`**（`C/CommandAdapters.kt:42`），无 `PlanningCommandAdapters` 的 `account.create/update`；还款命令在 **`C/FinanceCommandAdapters.kt:308`**，不在 `LedgerCommandAdapters.kt`；`financialRule.addVersion` 在 **`C/CommandAdapters.kt:66`**。
   - `CommandUndoJournal.migratedRecord` 位于 **`C/CommandUndoJournal.kt:221-243`**（非 `:103-140`）。
   - 待确认还款可抵判定位于 **`R/RepaymentAllocationValidation.kt:20-29`** `pendingRepaymentAmountKnown`（`FinancialPredictionFacts.kt` 无 `pendingAllocationTrusted`）。
   - 按扣款日多目标还款入口为 `U/FinancialAccountScreen.kt:152` `movement = "repay-date"` 传 `paymentDate` 入 `U/FinancialRepaymentEditor.kt:22, 35, 45`（无 `repayBills` 参数）。
   - 仪器测试 Runner 包名为 **`com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner`**（`android/README.md:265`，B1 `:377` 漏了 `.dev`）。

---

## 四、三份计划主要差异清单与 B 修正后立场

| 差异维度 | A（Opus 5.5） | B 第 1 轮（原案） | C（Astra 6.2） | **B 第 2 轮修正后立场与理由** |
|---|---|---|---|---|
| **1. `P0-5`（规则改版汇总重算）放阶段 1 还是阶段 2** | 放**阶段 1**；阶段 2 再做 `P0-12`（规则补齐批量回填） | 放**阶段 2**（与 `P0-12` 同批） | 放**阶段 2**（与 `P0-12` 同批） | **支持 B/C（放阶段 2）**。`P0-5` 与 `P0-12` 修改同一对函数 `previewFinancialRule / commitFinancialRule`（`R/FinancialRepository.kt:44-83`）和同一个 `financialRule.addVersion` 适配器，合在阶段 2 一次做成，阶段 1 专注修 `commitFinancialBillConfirmation` 与时间线读语义。 |
| **2. 行级对正（`CL-5`）与整期应付/请求（`P1-1～P1-3`）合还是拆** | **拆为阶段 4（且分 `4a / 4b`）+ 阶段 5** | 拆为阶段 4（协议+快检）+ 阶段 5（领回+整期） | **合并在同一个阶段 4**（`:135` 建议内部拆提交） | **支持 A（拆为阶段 4［`4a` 对正视图+候选排序+归期 / `4b` 余额定位+确认去重］与阶段 5［整期汇总与请求］）**。C 的单阶段跨度太大，Codex 无 Gradle 盲写极易超 2 轮返工；拆开后 `D-17` 推迟至阶段 5 前才阻塞，阶段 4 可独立验收落袋。 |
| **3. 还款条目（`P0-7, P0-13, P1-4, P1-5, P1-6`）拆两批还是集中一批** | 拆为**阶段 2**（`P0-7, P0-13, P1-6`）+ **阶段 6**（`P1-4, P1-5`） | 拆为阶段 2（`P0-7`）+ 阶段 6（其余） | **集中在阶段 5 一次交付** | **主支持 C（集中在阶段 6 一次交付全部 5 项还款改造）**。`P1-6` 需改 `R/FinancialLedgerRepository.kt:130-131` 并持久化待查差额，集中交付避免两次修改还款状态机、命令与重拍六外观截图。（备选弹性：若用户希望 P0 立即获得一步清偿体验，仅把纯前端零迁移的 `P0-7 + P0-13` 留在阶段 2，`P1-4～P1-6` 仍在阶段 6。） |
| **4. 设置瘦身与网贷共同月还池（`P2-1～P2-4, P2-12, P1-7`）的前后位置** | **放阶段 7**（对正与还款之后），6 项同批，规则 JSON 零迁移 | 拆在阶段 3（设置）与阶段 6（网贷池） | **放阶段 6**（对正与还款之后），6 项同批，规则 JSON 零迁移 | **支持 A/C（放在对正与一步清偿之后的阶段 7，6 项合批、存版本化规则 JSON 零改表）**。先解决存量账户高频对账与还款痛点，`P2-12` 还能直接复用阶段 5 确认数据的连续两期偏差提示，且把 `U-11` 最晚拍板时点推后到阶段 7。 |
| **5. `P2-7`（核对提醒去扰民）放阶段 3 还是阶段 8/9** | **放阶段 3**（与 `CL-2` 同改 `HomeStatementDue.kt`） | 放阶段 7 | **放阶段 8**（阶段 3 先接按钮） | **支持 A（放阶段 3）**。`P2-7` 代码极小（`R/StatementDue.kt:22-38` + `U/HomeStatementDue.kt:43-77`），与 `CL-2` 改同一弹层，一次改完免拍两轮截图，且立即消除“从开户日起逐期堆叠提醒”的噪音。 |
| **6. 数据库迁移策略：集中预埋 vs 按阶段递增** | **按改表阶段每次 `+1`**（漏了 `CommandUndoJournal`） | 阶段 2 集中预埋多表新列 | **按实际改表阶段递增 + 同步 `CommandUndoJournal`** | **支持 A+C 结合：严格按实际改表阶段每次 `+1` 递增（绝不预埋未实现阶段的死列），且每处改表强制补齐 C 指出的 `CommandUndoJournal`（`deleteOrder`、`migratedRecord`、`names`）+ `DatabaseUpgradeTest` + `BackupRoundTripTest`**。 |
| **7. `P1-11` 协议扩展承载方式** | **保持 `statement v1` 追加可选字段**（漏指纹与负余额问题） | 保持 `v1` 追加字段 + 强绑 `statement.import` | 建议**新增可协商文件版本** + 保纯 v1 指纹 + 负余额 | **折中优选（A 外壳 + C 内核）**：保持顶层 `version: 1` 追加可选字段与 `statement_info.components`（避免线上 `HP/lib/service.ts:58` 422 硬拒收），同时合入 C 的三项硬保障：① `statementFingerprint` 剥离新增空默认字段保旧 v1 指纹不变；② 余额采用允许负数的 `SignedFileMoney`；③ `ImportIdentifiers` 附客户端扩展能力标记防旧端静默丢弃。 |
| **8. 五个决策点的最晚决定时点与对 `D-16 / D-17` 的建议** | 批准计划时一次问齐；最晚：`D-16` 阶段 3 前，`U-9 / D-13b` 阶段 4 前，`D-17` 阶段 5 前，`U-11` 阶段 7 前 | （B1 映射错误已作废） | `D-16` 阶段 3 前，`D-17 / D-13b / U-9` 阶段 4 前，`U-11` 阶段 6 算法前；未答不阻塞其余部分 | **完全采纳 A 的最晚时点表 + C 的“未答不阻塞非依赖部分”兜底**：批准计划时一次性请用户拍板 5 项；阶段 1、2 零依赖可先行。同时作为 B 本人表态：经核查 `CommandRegistry.kt:66-67` 摘要锁与 `mode="none"` 隐私默认，**在 `D-16` 上我主动向 A/C 靠拢，建议默认主走扩展 `statement` + 手机对正页（`statement.import` 作阶段 4 可选次级能力）；在 `D-17` 上接受 C 的轻量持久请求凭据与“合计相符 / 明细已核”双门槛**（最终仍由用户拍板，计划保留全部分支）。 |
| **9. 执行分工、提交粒度与完整外观矩阵频次** | Codex 按阶段（`4a/4b`）盲写 + Claude 串行构建/看图/复核；阶段 4/8 Claude 先给三主题结构草图；每阶段 1 commit；阶段 8 和 9 跑了两次完整矩阵 | Codex 按阶段写 + Claude 串行验；上限 2 轮返工后 Claude 接手；每阶段 1 commit | Codex 按阶段写 + Claude 串行验；是否每阶段 commit 由用户定；完整矩阵仅发版/大改跑 1 次 | **融合最优实践**：① 采纳 A 的 `4a/4b` 子阶段切分与阶段 4/8 **Claude 前置输出三主题布局草图**；② 采纳 A/B“返工最多 2 轮后 Claude 直接接手”与“阶段 2/5/8 请用户实机体验节点”；③ 提交方式默认推荐**每阶段（`4a/4b`）验收后 1 次本地 commit**（由用户拍板，不加 `Co-Authored-By`）；④ 采纳 C 的测试节制原则，**完整外观矩阵与系统/性能专项仅在阶段 9 收尾跑 1 次**。 |

---

## 五、B 修正后的阶段总览表（全 42 项对齐，供第 3 轮合稿）

| 阶段 | 阶段目标 | 覆盖 `final-plan.md` 条目（共 42 项） | DB 迁移（均含 `CommandUndoJournal`） | 最晚需决定的事项 |
|---|---|---|---|---|
| **1** | 确认隔离与现金流语义止血 | **先 `P0-3`**，再 `P0-1, P0-2, P0-4, P0-6, P2-10`（6 项） | 无 | — |
| **2** | 卡片默认、规则联动回填、待办拆分与补记带入 | `P0-5, P0-8, P0-9, P0-10, P0-11, P0-12`（6 项） | `+1`：`accounts.defaultCardPaymentChoice`（仅 `type='CREDIT'` 赋 `'SINGLE'`） | — |
| **3** | 流水识别扩展、截图对账入口与提醒降噪 | `P1-11, CL-2, P2-7`（3 项） | `+1`：`accounts.statementReminder`（若 `D-16=B` 另含批次导入支持） | **`D-16`** |
| **4a** | 行级对正视图、候选排序与消费无费归期 | `P2-8, P1-12, CL-5`（3 项；含放行 `CardPayments.kt:86` 未确认逾期移期） | `+1`（4a/4b 合一）：`events.cardBillingMonth` + `account_balance_observations` | — |
| **4b** | 同口径余额差额逐行定位、手输快检与方案确认页去重 | `P1-10, CL-4`（行级部分）（2 项；含可选 `statement.import`） | （同上） | **`D-13b`**、**`U-9`**（未答默认 `(b)`） |
| **5** | 整期应付汇总、扣款日修订与平台请求 | `P1-1, P1-2, P1-3`（及 `CL-4` 整期部分）（3 项） | `+1`：按 `D-17` 建 `financial_requests` 或周期覆盖表 | **`D-17`** |
| **6** | 已见实扣一步清偿、后备可抵与付款待查差额 | `P0-7, P0-13, P1-4, P1-5, P1-6`（5 项；修 `FinancialLedgerRepository.kt:131`） | `+1`：`financial_repayments` 待查差额与可抵依据列 | — |
| **7** | 共享账期、默认技术参数、一屏建卡与网贷共同还款池 | `P2-1, P2-2, P2-3, P2-4, P2-12, P1-7`（6 项） | 无（存版本化 `FinancialRuleEntity.json` 与池 `termsJson`） | **`U-11`**（未答仅留算法待填） |
| **8** | 负债/银行首屏合并、§3 五项低频下沉与状态白话统一 | `P1-8, P1-9, P2-6, P2-9`（4 项；跑 S24 Ultra + 320dp/1.3） | 无 | — |
| **9** | 额度观察与补记就地核实、Web 步骤卡及大改总收尾 | `P2-5`、可选 `CL-3`（2 项）+ 全量单测与 1 次完整矩阵总验收 | 无（补记判断随额度 `basisJson` 版本保存；若建表则 `+1`） | 用户是否做 `CL-3` |
| **暂缓** | 本地 CSV 解码映射送流水核对（P3） | `P2-11`（1 项） | — | 按需重启 |
| **门禁** | 云端命令（注意 `financialRule.addVersion`）、能力、导出、撤销、三处协议与交接包同批同步 | `CL-1`（贯穿 1～9 每阶段完成门槛，1 项） | — | — |
