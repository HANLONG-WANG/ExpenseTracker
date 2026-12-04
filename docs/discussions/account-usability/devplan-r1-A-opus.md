# 开发计划第 1 轮（A · Claude Opus 5.5）：银行 / 信用卡 / 网贷账户易用性改造

> 依据：`user-answers.md`（U-1～U-8）＞ `final-plan.md`（用户已批准）＞ 项目约束（`10-devplan-brief.md`）。
> 核对基准：`master` `497091e`。下文 `路径:行号` 均已在该提交上实际打开核对；与 `final-plan.md` 引用不一致之处已按实际代码改写。实施时以函数名为准，行号会随改动漂移。
> 路径缩写沿用 `final-plan.md`：`K = android/app/src/main/java/com/yohaku/expensetracker/`，`R = K/data/repository/`，`U = K/ui/features/`，`D = K/domain/`，`C = K/data/command/`，`CL = K/data/cloud/`，`FP = K/data/files/FileProtocols.kt`，`HP = docs/mcp-implementation-handoff-package/reference/`。测试：`JT = android/app/src/test/java/com/yohaku/expensetracker/`（JVM），`IT = android/app/src/androidTest/java/com/yohaku/expensetracker/`（仪器）。
> 本计划未把 U-9、U-11、D-13b、D-16、D-17 当作已决定；它们在 §2 列为决策点，受影响的阶段写明“按决策分支”。

---

## 0. 撰写时核对到、会影响排期的代码事实

以下事实决定了阶段切分和迁移数量，先列出，后文不再重复论证：

1. **流水批次以原文 JSON 存库**：`StatementBatchEntity(bookId,id,accountId,fingerprint,originalJson,createdAt)`（`K/data/db/FileWorkflowEntities.kt:10-11`）。手机解析器 `FileProtocols.json` 配置为 `ignoreUnknownKeys = true`（`FP:74`）；`docs/formats/statement.v1.schema.json` 全文没有 `additionalProperties: false`，参考服务端 `HP/lib/protocol.ts:24-57` 只校验已知字段。**结论：`P1-11` 以“v1 追加可选字段”的方式扩展，不需要数据库迁移，旧手机读新文件只是忽略新字段，旧服务端也不会拒收。** 唯一的兼容陷阱是 `FP:91` 强制 `row.date ∈ [from,to]`（参考服务端 `HP/lib/protocol.ts:52` 同样检查）——往期分期 / 循环结转的原利用日若塞进 `rows` 会被旧手机和服务端拒收，所以这类组成**必须放进新的 `statement_info.components`，不能放进 `rows`**（§4 阶段 3 给出字段提案）。
2. **备份是整库文件归档**：`BackupArchive.validate` 只接受 `database/yohaku.db`、`preferences.json`、`attachments/`（`K/data/backup/BackupArchive.kt:30-45`），且 `schemaVersion in 1..currentSchema`。**新表 / 新列自动随库进备份，无需改备份格式**；但**新版备份无法在旧版 App 恢复**，这一点进入 §6 风险与回退。
3. **规则以 JSON 存在 `FinancialRuleEntity.json`**（`R/FinancialRepository.kt:80`，`FinancialRuleVersion` 定义在 `D/finance/FinancialRules.kt:130-146`）。`CREDIT_LINE` 账期（`P1-7`）、技术参数来源与版本（`P2-12`）、账户级共享账期（`P2-1`）都可以作为规则 JSON 的可选字段落地，**不需要迁移**。`CREDIT_LINE` 当前只校验 `revolving`，没有 `billing`（`D/finance/FinancialRules.kt:161`）。
4. **云端能力清单由序列化描述自动生成**：适配器 schema 来自 `descriptorSchema(...)`（如 `C/FileCommandAdapters.kt:23`），能力产物需在命令定义修改后用 `CommandCapabilitiesTest -Dyohaku.updateCapabilities=true` 重新生成（`android/README.md:233-235` 段落）。协议文档有三份内容相同的副本：`docs/formats/yohaku-command-protocol-v1.md`、`K/../assets/yohaku-command-protocol-v1.md`（任务打包时随附，`CL/CloudRepository.kt:254`）、`docs/android-cloud-handoff-package/formats/yohaku-command-protocol-v1.md`；`statement.v1.schema.json` 有三份副本：`docs/formats/`、`HP/lib/formats/`、`docs/android-cloud-handoff-package/formats/`。`docs/mcp-implementation-handoff-package/MANIFEST.json` 记录各文件 SHA-256，改动交接包文件后必须重算。
5. **“跨过扣款日次日即 stale”的确切位置**是 `R/FinancialPredictions.kt:57`（`it.date>=savedFacts.asOf&&it.date<today&&billOutstanding>0 → true`）；确认单期导致其余期次 stale 的根因是 `R/FinancialPredictions.kt:56` 的 `predictionFacts(...) != savedFacts` 比较，以及循环池的 `input.pool?.facts != poolFacts(...)`（`R/FinancialPools.kt:155-158`）——`commitFinancialBillConfirmation`（`R/FinancialRepository.kt:171-183`）只更新账单和计划修订号，没有刷新计划里保存的 `facts`。
6. **现金时间线把 stale 账单整笔置空**：`R/CashTimeline.kt:67` 的 `issue` 判定里 `STALE_PLAN` 排在第一位，`:68-69` 只有 `issue ∈ {null, PENDING_CLEARING, REFERENCE_CONVERSION}` 才写 `accountDeltaMinor`。账户摘要同理：`R/FinancialAccountSummary.kt:34` 对 stale 未确认账单把 `cashRequiredMinor` 置为 `null`。`STALE_PLAN` 的文案在 `U/CashTimelineView.kt:76` 与 `U/command/CommandScreens.kt:364`，测试断言在 `IT/EntryLifecycleStorageTest.kt:120`。
7. **“下次扣款”不排除过去日期**：`nextCashPayment()`（`R/FinancialAccountSummary.kt:19-23`）取所有未付行的最小日期；过期未付行已经单独算在返回值最后一个参数（`:46`）里。
8. **还款编辑器**：UI 确认状态 `confirmed` 初值为 `old?.platformConfirmed==true && !session.resumed`（`U/FinancialRepaymentEditor.kt:56`）；`update()` 每次修改都把草稿 `confirmed` 复位（`:47`）；`withPaid` 在实扣与建议不同时清空本金与非手输利息（`U/FinancialRepaymentState.kt:49-54`），`withDerivedInterest` 用 `paid − sourceFee − principal − fee` 倒算利息（`:56-62`）。仓库层确认清偿要求实收、本金、利息、费用、日期齐全且组成之和等于实收（`R/FinancialLedgerRepository.kt:126-129`）。
9. **流水补记**：银行入账（`direction=="in"` 且非债务账户）分支没有“借入”选项（`U/StatementDifferenceSheets.kt:117-121`）；选“还款 / 借入”后打开正式金融表单时没有带入原行日期与金额（`U/StatementsScreen.kt:163-164` 直接打开 `FinancialRepaymentEditor` / `FinancialBorrowingEditor`）。
10. **候选匹配**：`matchStatement` 精确匹配按 `postingId` 排序取首个（`D/reconcile/StatementMatching.kt:27,32`）；非精确候选只是“同日 **或** 同额”，没有日期距离排序（`:41-43`）；“仅账本有”只在 `file.complete && file.issues.isEmpty()` 时成立（`:46`）。
11. **账户列表已是双列**（`U/AccountsScreen.kt:50-62`，`≤360dp` 或 `fontScale>1.1` 单列），`P1-8` 只需加单行副标，不必重做栅格。
12. **主题**：三套主题 id 为 `magazine` / `journal` / `objects`（`K/ui/theme/YohakuTheme.kt:25-27`）。
13. **数据库**：`DATABASE_VERSION=42`（`K/data/db/YohakuDatabase.kt:147`），迁移数组 `ALL_MIGRATIONS`（`:460-462`），最近一次为 `MIGRATION_41_42`（`:447`）。

---

## 1. 实施总览

### 1.1 阶段划分

| 阶段 | 名称 | 覆盖 `final-plan.md` 条目 | 主要缓解痛点 | DB 迁移 | 开工前须已决定 |
|---|---|---|---|---|---|
| **1** | 预测与现金流语义修复 | `P0-1` `P0-2` `P0-3` `P0-4` `P0-5` `P0-6` `P2-10` | ⑤⑥ | 无 | — |
| **2** | 日常入口、待办与还款编辑器 | `P0-7` `P0-8` `P0-9` `P0-10` `P0-11` `P0-12` `P0-13` `P1-6` | ①②③⑤ | +1（账户默认付款方式） | — |
| **3** | 流水识别扩展与截图对账入口 | `P1-11` `CL-2` `P2-7` | ④⑤ | +1（账户核对提醒开关） | **D-16** |
| **4** | 行级对正：领回即对正、候选排序、归期、余额定位 | `CL-5` `P2-8` `P1-12` `P1-10` `CL-4` | ④⑥ | +1（消费归属账期列；手输余额观察表） | **U-9**、**D-13b** |
| **5** | 整期应付汇总与平台请求 | `P1-1` `P1-2` `P1-3`（`CL-4` 整期部分） | ④⑥ | 视 D-17：+1 或更小的 +1 | **D-17** |
| **6** | 看见实扣后一步清偿（完整链路） | `P1-4` `P1-5` | ② | 无 | — |
| **7** | 网贷共同还款池与设置瘦身 | `P1-7` `P2-1` `P2-2` `P2-3` `P2-4` `P2-12` | ①③ | 无（规则 JSON） | **U-11**（仅影响月还算法分支） |
| **8** | 首屏整合、低频功能下沉与用语 | `P1-8` `P1-9` `P2-6`（含 §3 全表） `P2-9` | ①⑤⑥ | 无 | — |
| **9** | 额度展示与收尾 | `P2-5`；`CL-3`（可选） | ⑥ | 无 | 用户决定是否做 `CL-3` |
| 暂缓 | 本地 CSV 送流水核对 | `P2-11` | ④ | — | 见 §1.3 |

`CL-1`（能力与协议同批更新）不是独立阶段，是**每个阶段的完成门槛**（§3.2）。

### 1.2 依赖与顺序

```
阶段1 ──(P0-3 已落地)──► 阶段3(P1-11 格式与规则) ──► 阶段4(CL-5 行级对正) ──► 阶段5(P1-1 整期汇总 / 批量确认)
  │                                                                             │
  └──► 阶段2 ──────────────────────────────────────────────────────────────────► 阶段6(P1-4 一步清偿，需阶段5的整期卡片和阶段4的银行实扣行)
                                                                                 │
阶段7（规则 / 池；依赖阶段1的 P0-5 规则改版预览与阶段2的 P0-12 回填）────────────►│
                                                                                 ▼
                                                     阶段8（首屏整合：展示阶段4/5的对账状态与阶段7的账期）──► 阶段9
```

- **硬约束 `P0-3 → P1-11 → CL-5 / P1-1`**：`P0-3` 在阶段 1，`P1-11` 在阶段 3，`CL-5` 在阶段 4，`P1-1` 在阶段 5，严格满足。阶段 5 的“已逐行核实账单批量确认”直接复用阶段 1 改好的单期确认分支。
- **阶段 2 与阶段 1 的关系**：阶段 2 的“扣了吗？→ 已扣款”需要阶段 1 产生的过期待办；`P0-13` 的预填需要阶段 1 修好的 `cashRequiredMinor`。
- **阶段 7 放在阶段 6 之后**而非紧接阶段 2：它与阶段 3～6 改动面基本不重叠，理论上可提前；但 `P1-7` 并池预览要显示“下次共同月还前后值”，而阶段 1 已修的池 stale 语义和阶段 5 的整期汇总都会被它读取，放后面能少返工一次。若用户更急于网贷借款体验，可把阶段 7 提到阶段 3 之前，代价是阶段 5 需回头给 `CREDIT_LINE` 池补整期视图测试。

### 1.3 条目覆盖核对（`final-plan.md` 每个条目都有归宿）

| 条目 | 阶段 | 条目 | 阶段 | 条目 | 阶段 |
|---|---|---|---|---|---|
| P0-1 | 1 | P1-1 | 5 | P2-1 | 7 |
| P0-2 | 1 | P1-2 | 5 | P2-2 | 7 |
| P0-3 | 1 | P1-3 | 5 | P2-3 | 7 |
| P0-4 | 1 | P1-4 | 6 | P2-4 | 7 |
| P0-5 | 1 | P1-5 | 6 | P2-5 | 9 |
| P0-6 | 1 | P1-6 | 2 | P2-6（含 §3 五项与“附”） | 8 |
| P0-7 | 2 | P1-7 | 7 | P2-7 | 3 |
| P0-8 | 2 | P1-8 | 8 | P2-8 | 4 |
| P0-9 | 2 | P1-9 | 8 | P2-9 | 8 |
| P0-10 | 2 | P1-10 | 4 | P2-10 | 1 |
| P0-11 | 2 | P1-11 | 3 | P2-11 | **暂缓**（P3） |
| P0-12 | 2 | P1-12 | 4 | P2-12 | 7 |
| P0-13 | 2 | CL-1 | 每阶段门槛 | CL-2 | 3 |
| CL-3 | 9（可选） | CL-4 | 4（行级）/5（整期） | CL-5 | 4 |

`P2-11` 暂缓理由：`U-8(b)` 已把核对入口定为截图交云端；`final-plan.md` §2.6 本身写“P2 末位或 P3 暂缓”，且注明“现阶段有 CSV 文件也可作为已有云端任务的来源”。重启条件：用户实际遇到“只有 CSV、不想走云端”的场景。届时只复用 `D/csv/CsvImport.kt` 的解码与列映射送入阶段 4 的对正视图。

### 1.4 对 `final-plan.md` 排期微差的处理（§4.2 附表）

`final-plan.md` 把这些列为“功能一致、仅先后不同”。本计划的取舍与理由：

- **`P0-13` 放阶段 2（P0）**：它和 `P1-6` 改的是同一对文件（`U/FinancialRepaymentEditor.kt`、`U/FinancialRepaymentState.kt`），拆开会两次改同一段默认值逻辑；且 `U-2` 是用户直接拍板的高频诉求。多目标、复用已有银行出账等需要阶段 4/5 视图的部分留在阶段 6 的 `P1-4`。
- **`P2-8` 放阶段 4**：对正视图的“金额或日期接近 → 配对确认”分组直接依赖候选排序，不做则 `CL-5` 第③类只能列无序候选。
- **`P2-6`、`P2-9` 与 `P1-8` 同在阶段 8**：三者改的是同一批总览 / 计划 / 额度页面；先合并首屏再下沉低频入口，会让 `U/FinancialAccountOverview.kt` 被重写两遍。
- **`P2-7` 提到阶段 3**：它与 `CL-2` 改同一组文件（`R/StatementDue.kt`、`U/HomeStatementDue.kt`），A 对 `P2-7` 排 P2 的条件本来就是“截图对账按钮随 `CL-2` 一并上线”；同时“从开户日起逐期堆叠提醒”本身是痛点④⑤的来源。若用户希望严格按 P2 排，则把它移到阶段 9，阶段 3 只在提醒卡加按钮。

---

## 2. 决策点

| 决策 | 选项 → 对计划的影响 | 最晚决定时点 | A 的建议（非结论） |
|---|---|---|---|
| **D-16** 云端截图对账默认主链路 | **(A/C) `statement` 转换 + 手机对正页**：阶段 3 只扩展 `statement` 格式、任务规则与入口；阶段 4 的 `CL-5` 是手机端主工作面（工作量主要在 UI）。是否同时新增 `statement.import` 命令供次级 `command-plan` 一次往返：A 接受、C 视为将来可选——若加，阶段 4 增约 1 个适配器 + 能力 / 协议更新。<br>**(B) `command-plan` 含 `statement.import` 一步方案**：阶段 3 须新增 `statement.import` 适配器（现 `StatementAdapter` 要求批次已在本地，`C/FileCommandAdapters.kt:48`）、扩展 `RecordScope` 支持“账户 + 期间 + 扣款银行”打包（现仅 `none/dates/account`，`C/CommandExports.kt:29-34`）、导出 `statement_row` 的覆盖度与匹配 / 歧义状态；阶段 4 的 `CL-5` 退化为方案预览上的分组与重算，但手机仍需重算核验。B 的云端工作量明显更大，手机 UI 略小；且每次截图都要上传账目记录，与当前默认 `mode="none"`（`U/command/CommandScreens.kt:51`）的隐私默认相反。 | **阶段 3 开工前** | A/C 主路径；`statement.import` 作为阶段 4 末尾的可选小项，由用户决定 |
| **U-9** 差额早于最早流水时是否给“改期初”建议 | **(a)**：阶段 4 的 `P1-10` 增加一个条件分支——逐行余额确认差额早于最早可得流水且晚于建账日时，差额面板显示“调整期初为 ¥X”并跳转现有账户编辑页（`U/NativeApp.kt:724,741-743` 已有期初修改与保存后余额预览），不新增写入路径。约 +0.5 天。<br>**(b)**：不加任何分支，保留“早于流水的未解释差额”说明（阶段 4 默认实现即此行为）。<br>**(a′)**：差额面板常驻低频“若属建账期初填错 → 修改期初”链接，不依赖逐行判断；最省工作量，但有把近期漏记当期初抹平的风险。 | **阶段 4 开工前** | (a) |
| **D-13b** 同批多条不同事实能否一个批次开关确认 | 只影响**云端方案确认页**（`U/command/CommandScreens.kt:260-266` 现按每条 requirement 一个 `YToggle`）与补记 / 实额确认适配器产生的 `USER_FACT`（`C/FileCommandAdapters.kt:88-90`）。<br>**A（按同一请求 / 同一事实去重）**：仅做去重与同页表格化，逐行勾选，工作量小。<br>**B（批次级单开关 + 逐行剔除）**：新增批次级 requirement 类型与“剔除行”回写方案（剔除后需重新试运行），工作量中等，并需在协议中定义批次确认语义。<br>**C（不同事实分别确认，同页列表）**：与 A 实现几乎相同。<br>若 D-16 选 A/C，常规补记在手机对正页由用户逐笔操作，D-13b 只影响次级 `command-plan` 路径，影响面很小；若 D-16 选 B，D-13b 会决定主路径的确认体验。 | **阶段 4 开工前**（若 D-16 选 B，则提前到阶段 3 开工前） | A（与 C 实现等价） |
| **D-17** 平台请求凭据轻重、整期门槛、缺页替代 | **A / C①：保留持久“平台请求”实体**：阶段 5 新增表（稳定 ID、修订号、口径、覆盖账单集合、已抵实付、来源批次 / 截图、状态）及修订记录，新增类型化命令（如 `financialRequest.confirm`），+1 迁移、+1 适配器。<br>**B：轻量扣款日汇总视图 + `statement_info` 验算标尺**：不建请求实体，汇总完全由账单与批次实时计算；但“本期暂按账单额备款”的显式勾选仍需持久化（每账户 × 扣款日一个标记），因此仍要 +1 个更小的表或列；云端整期能力需另行定义“整期确认”命令的目标标识（无实体 ID 时用 `账户 + 扣款日 + 币种` 复合键）。<br>**整期门槛**：A/C 均要求区分“合计相符”与“明细已核”（`final-plan.md` P1-1③ 已是共识，不受 D-17 影响）；B 以合计相等标“已对正”。<br>**缺页替代**：A“直接替代并标明细待核”；B“仅显式勾选才替代”；C 两者皆可。选 B 的交互需多一个开关与其持久化。 | **阶段 5 开工前** | A / C 的持久凭据；缺页直接替代 |
| **U-11** 网贷月还计算方式 | **(d) 提供规则页 / 账单截图**：识别后若属现有 `BALANCE_TIERS / FIXED_PRINCIPAL / TOTAL_PAYMENT`（`D/finance/FinancialRules.kt:17`），阶段 7 不改引擎；单期账单只能确认本期。<br>**(a) 结账日 / 付款日余额查档**：不改引擎，只做阶梯表格输入（`U/FinancialRuleEditor.kt:121` 一带）。<br>**(b) 按最后借入后余额锁档**：`TierBalanceDate`（`:18`）新增分支，需从池事实中取最近借入及借入后余额，计算引擎与池预测各加一条路径，约 +1～2 天，含测试。<br>**(c) 余额 × 固定比例**：`PaymentMethod`（`:17`）新增定率分支，需比例、取整单位、息费口径三个新字段，约 +1～2 天。<br>**(e) 不配置公式，只用平台每期显示额**：不改引擎；第二期起预测标 `≈` / 待出账，借入时无法预览月还变化（`P1-7` 的“前后值”只能显示“待出账”）。<br>**(f) 固定本金 / 总额**：现有引擎已支持。<br>无论选哪个，`P1-7` 的其余部分（默认 `CREDIT_LINE`、账期与扣款银行、并池预览、只记到账）照常实施。 | **阶段 7 开工前**；若届时仍未得到，阶段 7 只实施不依赖算法的部分，并在规则编辑器保留“月还方式待填”状态，不替用户选算法 | (d) |

建议在用户批准本计划时**一次性请用户回答这五项**，避免阶段间停工；D-16 是唯一会卡住近期阶段（阶段 3）的。

---

## 3. 跨阶段约定（每阶段都适用，各阶段不再重复）

### 3.1 数据库迁移与备份

- 每个需要迁移的阶段只升 **1 个版本**：`DATABASE_VERSION` +1，新增 `MIGRATION_n_n+1` 并追加到 `ALL_MIGRATIONS`（`K/data/db/YohakuDatabase.kt:460-462`），提交导出的 schema JSON（`exportSchema=true`）。版本号按实际执行顺序递增（若某决策取消了某阶段的迁移，后续阶段顺延，不留空号）。
- 新列一律 `@ColumnInfo(defaultValue=...)` 且迁移 SQL 显式给旧行赋值，不依赖读取时兜底。
- `IT/DatabaseUpgradeTest.kt` 为每个新版本加一个方法（命名沿用 `versionNNAdds...` 风格），断言旧行默认值与新表结构；`IT/BackupRoundTripTest.kt` 增加新列 / 新表的往返断言（整库备份天然包含，断言的是恢复后业务可读）。
- 迁移阶段完成后、安装到用户真机前，提醒用户先在旧版做一次手动完整备份（新版备份不能回旧版恢复，§0 第 2 点）。

### 3.2 云端工作台连带改动清单（`CL-1` 门槛）

每个阶段若改了业务语义或命令，按下表逐项核对，并在阶段报告里列出“改了哪些 / 哪些经核对无需改”：

| 项 | 位置 |
|---|---|
| 命令适配器与业务名 | `C/*CommandAdapters.kt`、`C/CommandBusinessNames.kt`、`C/CommandAdapters.kt:19-42`（说明 / 撤销文案） |
| 能力清单与 schema 产物 | 跑 `CommandCapabilitiesTest -Dyohaku.updateCapabilities=true` 重新生成；`docs/formats/capabilities.v1.schema.json`、`command-plan.v1.schema.json` 及 `examples/` |
| 导出上下文 / 记录 | `C/CommandExports.kt`（`ledger-context`、`records`），`docs/formats/ledger-context.v1.schema.json`、`records.v1.schema.json` |
| 试运行差异与现金预测 | `C/CommandConfirmation.kt:156-162`（`cashForecast`）、`C/CommandRisks.kt:37`、`U/command/CommandEffectViews.kt`、`U/command/CommandMoneyFacts.kt` |
| issue 文案 | `U/command/CommandScreens.kt:364` 一带与 `U/CashTimelineView.kt:76` 一带保持同词 |
| 协议文档（3 份同步） | `docs/formats/yohaku-command-protocol-v1.md`、`K/../assets/yohaku-command-protocol-v1.md`、`docs/android-cloud-handoff-package/formats/` 同名文件 |
| 文件格式（statement） | `FP`、`docs/formats/statement.v1.schema.json`（3 份）、`docs/formats/README.md`、`examples/statement.*.json`、`CL/CloudRepository.kt:38-42` 任务规则 |
| 参考 Web / MCP 交接包 | `HP/lib/protocol.ts`、`HP/app/workbench.tsx`、`fixtures/`；改后在包目录跑 `node contract-test.mjs`（Node ≥22.13，离线）并重算 `MANIFEST.json` 哈希；`README.txt` 追加带日期的补充段（沿用既有“补充（日期）以本段为准”惯例，不改 `.docx`） |
| 安卓云端交接包 | `docs/android-cloud-handoff-package/README.txt` 补充段、`formats/` 副本 |

旧手机兼容：新命令 / 新字段一律通过能力清单声明；旧手机能力清单里没有的命令，云端不得以多条旧命令拼凑（`CL-1`）。

### 3.3 文案、主题与视觉验证

- 所有可见文案用现有 `word("中文","日本語")` 双语写法（代码库主流做法）；资源类文案同时更新 `values` / `values-ja`。日文术语沿用现有：請求、引落、締日、リボ、返済先、明細。
- 新出现的面板 / 卡片 / 弹层在 `magazine`、`journal`、`objects` 三主题各自用该主题已有的组件语汇（`ThemeSection`、`ThemeAuditPanel`、`Panel`、各主题的选中线 / 胶囊 / 首字母格），**不新增跨主题共用的“中性”样式**；若某阶段需要新组件，先在三主题中各定义一版再使用。
- UI 有改动的阶段：先串行构建两个 APK，再启动模拟器（窗口模式），设为 S24 Ultra（`adb shell wm size 1080x2340 && adb shell wm density 450`，`font_scale 1.0`），用 `am instrument … -e looks all -e visual true -e captureSuffix -s24` 跑本阶段的视觉方法并逐张查看截图（三主题 × 中日文）；看完恢复 `1170x2532 / 480 / 1.0`（`android/README.md:259-283`）。阶段 8 额外跑 320dp / `fontScale 1.3` 窄屏。不在 Gradle 运行时开模拟器。
- 新视觉方法沿用现有 `testLooks(this)` / `shot` 写法，截图目录在 `files/verification/<目录>{captureSuffix}/`。

### 3.4 测试规模原则

只为本阶段改动的行为写测试：每个修复至少一个能在修复前失败的用例；不为“几乎不会发生”的组合（如三币种 + 停用账户 + 外币无汇率同时出现）写专门用例。被本次语义变更推翻的旧断言**改断言**，不删测试、不加 `@Ignore`。Gradle 统一用 `--max-workers=2 -Pkotlin.compiler.execution.strategy=in-process`，任务串行。

---

## 4. 分阶段实施

### 阶段 1：预测与现金流语义修复

**目标**：过了扣款日不再把整条预测打成“待核对”、现金流不再因待重算断流、确认一期不再连累其他期（痛点⑤⑥）。本阶段只改仓库 / 领域层语义和少量展示文案，不加新页面。

**改动**

1. **`P0-1` 去掉日期触发的 stale**
   - 删除 `R/FinancialPredictions.kt:57` 这条判定。`financialPredictionStale` 只保留“资料真的变了”的触发（`:44-56,58-69`）。
   - 新增“扣了吗？”待办：在 `R/FinancialOutlook.kt:31` 的 `financialAttention` 中，对 `date < asOf`、`billOutstanding(...).totalMinor > 0`、且没有待确认还款分配覆盖的账单产生 `FinancialAttention(kind="BILL", reason="PAYMENT_CHECK")`；`R/ImportantItems.kt` 与首页重要事项按同一原因展示。动作三个：**已扣款**（打开还款编辑器，按该日 `repaymentDateDraft` 预填，阶段 2 后变为一步清偿）、**金额不同**（同一编辑器，实扣可改）、**还没扣**（只关闭，不落库；该账单继续在时间线按今日实需备款计入——现有 `add()` 已把过期项放到今日并保留 `scheduledDate`，`R/CashTimeline.kt:28`）。
   - 已付过期账单（`settled`）直接链接原实付。
2. **`P0-2` 待重算不断流**
   - `R/CashTimeline.kt:67` 重排 `issue` 判定：`PENDING_CLEARING_AMOUNT` → `PAYMENT_ACCOUNT_REQUIRED` → `PAYMENT_ACCOUNT_INACTIVE` → 换算缺失 → 最后才是 stale。stale 且账单有可比旧额（账单当前 `totalMinor` 即上次预测额）时，新 issue `STALE_ESTIMATED`：照常写 `accountDeltaMinor`，`estimated=true`；只有在无可比旧额时才保留旧的 `STALE_PLAN`（置空）。`:68` 的白名单加入 `STALE_ESTIMATED`。
   - `R/FinancialAccountSummary.kt:34`：stale 未确认行的 `cashRequiredMinor` 改为按旧额计算并在行上带估算标记（`FinancialStatementRow` 增加 `estimated:Boolean`）；待确认付款已付足旧额时 `cashRequiredMinor = 0` 但 `estimated = true`，展示层据此显示“已付 ¥X，等实际请求额”而非“仍需备款 ¥0”。付足**确定**请求时照旧显示“仍需备款 ¥0”。
   - 展示：`U/FinancialOverviewDesign.kt:43-47`（`nextUnknown`）、`U/FinancialAccountOverview.kt:102-103`（stale 时整块显示“待核对”）改为显示 `≈ 金额`；`U/CashTimelineView.kt:76` 增 `STALE_ESTIMATED` 文案（“按上次预测估算，资料变化待重算”）并指明是哪一笔。
3. **`P0-4` 指定月一次付手续费未知**：`R/FinancialPredictions.kt:53`（`additionalFeeUnknown` → stale）删除；`FinancialBillOutstanding.knownTotalMinor`（`R/FinancialObligations.kt:12`）对未知费用账单改为“已知本金（或上次含费估值）+ 估算标记”，`R/CashTimeline.kt` 对此类账单写入 `accountDeltaMinor` 并 `estimated=true`；“已知至少差 ¥X”只在 `R/FinancialOutlook.kt` 能证明时给出（见第 5 条）。已付完本金的仍显示“费用待核对”。
4. **`P0-6` 下次扣款只看今天及以后**：`nextCashPayment()`（`R/FinancialAccountSummary.kt:19-23`）加 `it.bill.date >= asOf` 条件（函数增加 `asOf` 参数，调用方 `:44` 已有 `asOf`）；过期未清走 `P0-1` 待办，过期已付在账单详情直接看原实付。导出上下文中“下次扣款”定义同步（协议文档对应段）。
5. **`P2-10` 较早已知缺口优先**：`R/FinancialOutlook.kt:17-27` 的 `gap()` 现在遇到任一 `null` 就整体返回 `null`。改为：取第一个 `null` 之前的最小余额作为“已知至少差”，若该值为负即报“已知至少差 ¥X”（可证下界）；之后的估算项只影响 `≈` 标记。`U/FinancialOutlookViews.kt:45-55` 标题按“确定缺口 > 估算缺口 > 未知”顺序取。期初即不足（`opening.actualMinor<0`）沿用现有分支。
6. **`P0-3` 确认单期不误伤其余期次**（阶段 3/4/5 的前提）
   - 在 `commitFinancialBillConfirmation`（`R/FinancialRepository.kt:171-183`）中按三类处理：
     - **① 仅确认原值**（确认的日期、本金、费用、付款账户与预测一致）：同一事务内把计划 `termsJson` 中的 `facts` 刷新为新的 `predictionFacts(...)`（对循环池同时刷新 `pool.facts`），使 `R/FinancialPredictions.kt:56` 与 `R/FinancialPools.kt:157` 的比较不再触发。
     - **② 改了金额 / 组成 / 日期 / 付款银行**：在同一预览中调用现有重算路径（一般计划走 `previewFinancialPrediction`，`R/FinancialPredictions.kt:97`；池走 `prepareFinancialPool`，`R/FinancialPools.kt:165`），只重建未确认、无付款关联、未办理的后续期次；受阻的列出原因（复用 `financialPlanImpacts`，`R/FinancialPlanImpacts.kt:17`）。`BillConfirmationReview` 增加 `impacts` 字段供预览展示。
     - **③ 仅填总额缺本金拆分**：不重算，计划标记 `pendingPrincipalSplit`，展示“待补充本金拆分”，不报笼统“资料变化”。
   - 云端 `financialBill.confirm`（`C/FinanceCommandAdapters.kt:164`）共用同一仓库函数，试运行差异自动带出三类结果。
7. **`P0-5` 规则改版汇总重算**：`previewFinancialRule`（`R/FinancialRepository.kt:44-74`）现在只列受影响账单，`commitFinancialRule`（`:77-83`，`:81`）注释明确“不动旧快照”。改为：预览中对受影响且可重建的计划（`SINGLE` 与期初 / 成员归属齐全、无 `poolOpeningChanged` 的 `POOL`）一并计算新预测，提交时同事务写入；受阻的列原因。`financialRule.save` 的试运行输出随之包含重算结果。

**迁移**：无。

**云端**：issue 代码新增 `STALE_ESTIMATED`、`PAYMENT_CHECK`，`cashForecast` 中 `estimated` 语义与 `null` 语义收窄（只有真未知才 `null`），“下次扣款”定义；`financialBill.confirm`、`financialRule.save` 的预览输出。按 §3.2 更新协议文档 171 行一带的 `cashForecast` 段、`CommandScreens` issue 文案、能力说明。

**UI 要点**：“扣了吗？”待办卡与 `≈` 金额是新元素；三主题沿用各自待办 / 警示样式（`ThemeAuditPanel`），`≈` 标记与现有估算标记同一写法。

**测试**
- JVM：`JT/FinancialOutlookTest.kt`（较早缺口优先、可证下界）、`JT/ImportantItemsTest.kt`（`PAYMENT_CHECK`）、`JT/ReconciledScheduleTest.kt` / `JT/FinancialPoolCalculationTest.kt`（只在 ② 类重算需要时加用例）。
- 仪器（默认参数）：`IT/FinancialPredictionTest.kt`（过日不 stale；指定月手续费未知不 stale）、`IT/FinancialPoolTest.kt`（确认一期后池不 stale）、`IT/FinancialPlanImpactTest.kt`（规则改版汇总重算）、`IT/CommandFinanceExecutionTest.kt`（`financialBill.confirm` 三类、`financialRule.save` 预览）、修改 `IT/EntryLifecycleStorageTest.kt:120` 的 `STALE_PLAN` 断言。
- 视觉：`IT/FinancialOutlookFlowTest.kt`、`IT/FinancialProductionOverviewTest.kt` 中涉及总览 / 时间线的视觉方法，`looks=all visual=true`。

**文档**：`docs/product-design.md` 金融总览段（`:353-357` 一带）补“扣了吗？”与 `≈`；`docs/implementation-spec.md` §1.3/§1.4 的 stale 语义；协议文档 `cashForecast` 段。

**验收（用户可感知）**
- 信用卡扣款日已过一天、还没记还款：首页不再出现“原预测资料已变化，请核查”，而是“扣了吗？”待办，点“已扣款”进入预填好的还款表单。
- 某计划资料确有变化待重算：首页“够不够”照常给出带 `≈` 的结论，不再整段“未知”；时间线该笔标明“按上次预测估算”。
- 确认了本月账单金额（与预测一致）：下个月及以后的期次不再变成“待核对”。
- 改了规则：保存前一页看到所有将被更新的预测和被保留的事实，不用逐笔点重算。

---

### 阶段 2：日常入口、待办与还款编辑器

**目标**：记还款少点几步且默认一步清偿（②，`U-2`）；补记带入原行、可选借入（③④）；待办不乱催、能直达（⑤）；卡片默认付款方式（①）。

**改动**

1. **`P0-13` 还款编辑器默认一步清偿**：`U/FinancialRepaymentEditor.kt:38-46` 构造草稿时，若 `initialSuggestion` 的目标唯一、本金 / 利息 / 费用均已知、同币种且实扣等于建议合计，则预填 `received = 合计`、`clearingDate = 实扣日`，并把 `:56` 的 `confirmed` 初值设为 `true`（恢复草稿仍按原规则为 `false`）。用户改动任何金额后重新评估：仍满足条件保持 `true`，否则回落 `false` 并显示原因（“组成未知，先记实付”）。保存走现有 `previewRepayment`（`R/FinancialLedgerRepository.kt:110-146`）校验，不放宽。
2. **`P1-6` 实扣与建议不同**：`withPaid`（`U/FinancialRepaymentState.kt:49-54`）不再清空单目标已填本金和非手输利息；`withDerivedInterest`（`:56-62`）只从 `received`（平台实收）倒算，不再从 `paid − sourceFee` 倒算。预览新增“实扣与已解释组成的待查差额 = 实扣 − 实收 − 付款端费用”（派生值，不落库、不写 `sourceFee`）；同币种且已知无付款端费用时给“实收 = 实扣”建议按钮。`C/CommandExports.kt` 的还款导出（`:121-126` 一带）增加该派生差额字段。
3. **`P0-7` 总览“记录还款”分组预填**：`U/FinancialAccountOverview.kt:53` 的按钮按（下次扣款日 × 付款银行 × 币种）分组：单组直接用 `repaymentDateDraft`（`U/FinancialRepaymentState.kt:68-76`）预填整组并衔接第 1 条；多组先选组（`:54` 已有 `banks` 分组可复用），不合成跨账户实付。
4. **`P0-8` 补记带入原行、下拉加借入**
   - `U/StatementDifferenceSheets.kt:117-121` 银行入账分支（`!debt`）新增 `BORROWING`（“借入 / 借款到账”），选后再选网贷账户（`:124` 的债务账户下拉对 `BORROWING` 已过滤为 `LOAN`）。
   - `U/StatementsScreen.kt:163-164` 打开 `FinancialRepaymentEditor` / `FinancialBorrowingEditor` 时传入原行种子（日期按 `date_basis`、金额、资金账户、币种、摘要），两个编辑器增加可选 `seed` 参数用于初值；普通表单路径 `StatementSupplementSeed` 已有，补上卡消费的付款方式区分（若行上有，见阶段 3 字段）。
   - 保存后重新匹配该批次并回到原行；同额多笔或改了金额时不自动关联，留在差异区由用户选。
5. **`P0-9` 不乱催**：`U/FinancialOverviewDesign.kt:43-58` 对零欠款、已足额付款待确认、空账单不显示补齐提示；`U/FinancialAccountOverview.kt` / `U/FinancialAccountScreen.kt` 中“补齐扣款安排”跳转改为直达缺失项（缺付款银行 → 规则编辑器的付款账户字段；缺账期 → 账期段）；真实未安排本金但未出账时显示来源与“等出账”。
6. **`P0-10` 拆分 `UNPLANNED_DEBT`**：`R/FinancialOutlook.kt:34` 当前把未安排消费、期初未分配、重核余量合成一条账户级待办。拆为 `UNPLANNED_SOURCE`（消费未选付款方式）、`UNASSIGNED_OPENING`、`RECONCILIATION_REMAINDER`，与“账单缺付款银行”分开；按“账户 + 原因”合并，每条带批量动作（列出未选付款方式的消费 → 批量设为一次付）、“平台未出账，稍后再看”（会话内收起，不落库）与下钻。
7. **`P0-11` 卡片级默认付款方式**：
   - `AccountEntity`（`K/data/db/Entities.kt:15-16`）加 `defaultCardPaymentChoice: String?`；**迁移 +1**：新增列，信用卡行赋 `'SINGLE'`，其他类型 `NULL`。
   - `withRememberedCardPayment`（`R/EntryDefaults.kt:23-28`）：上一笔为空或不存在时读卡片默认值，切断 `null` 传染；当笔选择与历史事实不变。付款方式下拉把“尚未确认”放末尾并注明“不会排入扣款日”（`U/CardPaymentFields.kt`）。
   - 账户编辑表单（`U/NativeApp.kt:718-760` 一带）信用卡类型显示默认付款方式选择。
   - 云端：`account.save` 增加 `defaultCardPaymentChoice` 字段（`C/CommandAdapters.kt:19,42`）。
8. **`P0-12` 规则补齐后批量回填**：`previewFinancialRule` 在预览中列出“规则生效范围内、付款方式明确、尚未被任何计划认领”的消费（候选判定复用 `R/CardPayments.kt:58-108` 的建计划路径），用户在同一预览一次确认，`commitFinancialRule` 同事务为它们建账单；已认领与范围外不动。云端 `financialRule.save` 增加可选 `backfill: true`，试运行输出列出回填项。

**迁移**：+1（`accounts.defaultCardPaymentChoice`）。

**云端**：`account.save` 新字段；`financialRule.save` 回填；还款导出新增待查差额；`P0-10` 新 attention 原因码进入导出上下文；协议文档对应段。`financialRepayment.confirm` 已存在（`C/FinanceCommandAdapters.kt:308`），本阶段单目标一步清偿无需新命令。

**UI 要点**：还款编辑器顶部显示“将一并确认清偿”状态行及其依据（目标 / 组成 / 金额相符）；卡片默认付款方式出现在账户编辑表单；待办卡按原因分组。三主题分别做视觉验证。

**测试**
- JVM：`JT/EntryDefaultsTest.kt`（卡片默认、`null` 不传染）、`JT/CreditCardOptionsTest.kt`、`JT/ui/features/` 下还款草稿相关测试（`withPaid` 保留组成、利息只从实收倒算）、`JT/StatementEntryDraftsTest.kt`（借入种子）、`JT/data/command/CommandCapabilitiesTest.kt`（重新生成）。
- 仪器：`IT/DatabaseUpgradeTest.kt`（42→43）、`IT/BackupRoundTripTest.kt`、`IT/FinancialRepaymentFlowTest.kt`（默认一步清偿 / 组成不符回落）、`IT/StatementFileWorkflowTest.kt`（补记带入、借入选项、回原行）、`IT/CardPaymentFlowTest.kt`、`IT/CreditCardOptionsStorageTest.kt`、`IT/FinancialRetroactiveTest.kt`（回填）、`IT/CommandFinanceExecutionTest.kt` / `IT/CommandLedgerExecutionTest.kt`（`account.save`、`financialRule.save` 回填）。
- 视觉：还款编辑器、流水补记弹层、待办卡、账户编辑表单，`looks=all visual=true`。

**文档**：`docs/product-design.md` §9.2 与记账默认值段、`docs/implementation-spec.md` §1.6（记账默认值）与金融还款段；协议文档；`android/README.md` 本阶段验证记录。

**验收**
- 看见信用卡 App 已扣款，点“已扣款”→ 表单已填好金额、组成和清偿日期，“确认清偿”默认开着，保存一次即同时出现银行出账和欠款减少。
- 实扣比预计多 ¥120：表单保留原本金，不会自动把 ¥120 当利息，预览写明“待查差额 ¥120”。
- 银行流水里一笔“借款到账”：补记类型可选“借入”，打开借入表单时日期和金额已带好，保存后回到那一行且该行已匹配。
- 新卡第一笔消费默认是“一次付”；有一笔选了“尚未确认”后，下一笔不再跟着变成“尚未确认”。
- 补完卡规则：保存预览里列出以前没排进扣款日的消费，一次确认全部排好。

---

### 阶段 3：流水识别扩展与截图对账入口（`P1-11` 先就位）

**目标**：让云端识别结果能承载“对正流水与账单、算下次扣款”所需的事实；在差额 / 账户 / 账单处一键交截图（④，`U-6`、`U-8(b)`）；核对提醒不再堆叠（④⑤）。

**改动**

1. **`P1-11` statement v1 追加可选字段（实现提案）**——不改 `kind`/`version`，全部可选：
   - `StatementRow`（`FP:15-22`）：`balance_after: FileMoney?`（行后余额）；`payment_kind: String?`（`single|installment|revolving|bonus|other`，卡消费支付区分）；`installment: {number:Int,total:Int}?`；`bill_share: FileMoney?`（本期请款份额）；`source_pos: {file:String,page:Int?,line:Int?}?`（结构化页行定位，`source_ref` 保留为自由文本）；`category_hint: String?`（A 建议的可选分类提示，仅供手机预填）。
   - `StatementFile`（`FP:27-32`）：`opening_balance: {date,amount:FileMoney}?`、`closing_balance: {date,amount:FileMoney}?`。
   - `StatementInfo`（`FP:24-25`）：`period: String?`（账单期别 `YYYY-MM`）、`status: "provisional"|"confirmed"|"unstated"?`、`closing_date?`、`components_complete: Boolean?`（**本期应付组成完整性**，与文件级 `complete`＝交易区间完整性分开）、`components: List<{component_id, kind: purchase|installment|revolving|interest|fee|carryover|adjustment|refund, occurred_date?, amount: FileMoney, installment?, row_id?, source_pos?}>`——往期分期、循环结转、利息等落在区间外的组成放这里，不进 `rows`，从而不触发 `FP:91` 的区间检查。
   - 校验（`FP:77-110`）：新字段格式与币种检查；`components[].row_id` 必须指向存在的行；`balance_after` 连续性只作为提示（不一致写入解析结果的 `warnings`，不拒收）。
   - 新手机读到缺字段时一律视为“未提供”，不推断。
   - `CL/CloudRepository.kt:38-42` 的 `STATEMENT_TASK_RULES` 增加：提取账单头（期别、结账日、扣款日、状态）、文件期初 / 期末余额、行后余额（仅当原件有）、支付区分与分期期次、区间外组成写入 `components`、看不清的不填。保持现有“issues 只写用户需要处理的事”的风格。
   - 文档与副本：`docs/formats/statement.v1.schema.json`（3 份）、`docs/formats/README.md:28-32` 字段说明、`examples/statement.valid.json` 增加一份带新字段的样例（另留一份旧样例验证兼容）；`HP/lib/protocol.ts:24-57`（`validateResult`）对 `statement_info.components` 做金额格式检查；`HP/app/workbench.tsx:55-64` 预览表格直接展示 `statement_info`（期别 / 状态 / 合计 / 扣款日）与期初期末余额。
2. **`CL-2` 截图对账入口**：
   - 入口位置：银行 / 信用卡 / 网贷账户详情顶部（`U/NativeApp.kt:915-925` 一带）、金融账户总览（`U/FinancialAccountOverview.kt`）、账单按扣款日分组卡（`:160-175` 一带）、以及阶段 4 的差额面板（先预留调用接口）。共用一个 `StatementScreenshotLauncher`：选图 → 调用 `prepareStatementTask(bookId, accountId, sources, title, note)`（`CL/CloudRepository.kt:226`），`note` 自动写入“目标期间 YYYY-MM-DD～YYYY-MM-DD、扣款日、正在核查的差额 ¥X”；任务记录本地保存 `accountId + 期间`，领回时（`U/CloudScreens.kt:346-350` 预览、`CL/CloudRepository.kt:405-413` 保存）直接导航到该账户该期（阶段 4 前先导航到现有流水批次页 `U/StatementsScreen.kt`）。
   - 按 D-16：选 A/C 时只走上面的 `statement` 任务；选 B 时本阶段改为新增 `statement.import` 适配器、扩展 `RecordScope`（新增 `mode="statementPeriod"`：账户 + 期间 + 扣款银行）与 `records` 导出中的流水覆盖 / 匹配状态，入口改发 `prepareCommandTask`（`CL/CloudRepository.kt:245`）。
3. **`P2-7` 核对提醒去扰民**：
   - **迁移 +1**：`accounts.statementReminder INTEGER NOT NULL DEFAULT 1`。
   - `statementDuePeriods`（`R/StatementDue.kt:22-38`）过滤关闭提醒的账户；每账户只返回**最近已结束的 1 个**未覆盖期间（不再从开户日逐期累加）；局部覆盖仍按真实覆盖范围显示待补区间。
   - `U/HomeStatementDue.kt:43-57` 文案改“这期可以开始核对”，弹层每行加“截图交云端对账”（第 2 条入口）与“关闭本账户提醒”。
   - `account.save` 增加 `statementReminder` 字段。

**迁移**：+1（`accounts.statementReminder`）。`P1-11` 不需要迁移（§0 第 1 点）。

**云端**：本阶段是云端改动最集中的阶段，按 §3.2 全表执行；另需在真实云端工作台做一次端到端冒烟（用户提供一张真实信用卡账单截图 + 一张银行流水截图，确认助手按新规则产出字段、手机能预览与保存）。线上站点即使暂未更新 `workbench.tsx`，因 schema 不禁额外字段也能工作，只是预览不显示新字段——此事在阶段报告里写明。

**UI 要点**：入口按钮在三主题中使用各自的次级操作样式；领回后的预览（`U/CloudScreens.kt` 流水预览）增加账单头与余额两行事实。

**测试**
- JVM：`JT/FileProtocolsTest.kt`（旧文件照常解析；新字段解析与校验；`components` 区间外日期不报错；`rows` 区间外仍报错）、`JT/StatementDueTest.kt`（只提醒最近 1 期、关闭提醒）、`JT/data/cloud/CloudContractTest.kt`（任务上下文含期间）、`JT/data/command/CommandCapabilitiesTest.kt`。
- 仪器：`IT/StatementFileWorkflowTest.kt`（带新字段批次保存 / 预览）、`IT/StatementReviewStorageTest.kt`、`IT/StatementDueFlowTest.kt`、`IT/DatabaseUpgradeTest.kt`（43→44）、`IT/BackupRoundTripTest.kt`。
- 交接包：`node contract-test.mjs`。
- 视觉：`StatementDueFlowTest` 提醒卡与弹层、账户详情入口，`looks=all visual=true`。

**文档**：`docs/formats/README.md`、`docs/implementation-spec.md` §2.2（银行 / 信用卡核对文件）与 §3.2（云端分析交接）、两个交接包 README 补充段、`docs/product-design.md:443-447` 一带核对入口描述。

**验收**
- 在信用卡账户页点“截图交云端对账”，选两张截图，提交时备注里已自动写好账户与期间；结果领回后直接回到这张卡的这一期。
- 领回的信用卡结果能看到“2026-11 期 · 暂定 / 确定 · 扣款日 12-27 · 合计 ¥X”，以及往期分期本期应付的那几行。
- 首页核对提醒只显示每个账户最近一期；对某个账户点“关闭本账户提醒”后不再出现。
- 旧版本导出的流水文件仍能导入。

---

### 阶段 4：行级对正（`CL-5`、`P2-8`、`P1-12`、`P1-10`、`CL-4`）

**目标**：领回截图结果后在一页里把每一行处理完：补记、移到下期、配对、改付款方式、定位余额差额（④⑥，`U-1(a)`、`U-6`）。

> 本阶段工作量最大，建议拆成 **4a（对正视图 + 候选排序 + 归期）** 与 **4b（余额定位 + 方案确认页）** 两个实施会话，各自独立过门槛。

**改动**

1. **`P2-8` 候选排序**：`matchStatement`（`D/reconcile/StatementMatching.kt:23-48`）的非精确候选改为：同账本 / 账户 / 币种 / 方向、未占用，且“同额”或“日期相差 ≤4 天”；排序键（同额优先、日期差升序、`postingId`）；`StatementDifference` 增加每个候选的 `sameAmount`、`dayGap`。同日同额多笔时 `exact` 不再静默取首个，而是在存在 ≥2 个精确候选时降为差异项（只在会影响归期 / 不同购买时，即候选分属不同事件）。不加“高置信度”标签，不自动确认。
2. **`CL-5` 对正视图**：在 `U/StatementsScreen.kt` 新增“按期对正”模式（领回后默认进入，`CL-2` 导航目标），按 `final-plan.md` CL-5 的五类分组：
   - 已无歧义精确匹配：折叠为一行计数。
   - ① 明细有、账本无 → 补记（走阶段 2 的带种子表单；`category_hint` 或历史同名商户分类预填，`R/StatementEntryDrafts.kt` 已有同名建议）。
   - ② 账本有、明细无（仅 `complete && issues.isEmpty()`）→ “移到下期”（第 3 条）或打开原记录。
   - ③ 金额或日期接近 → 行内显示排前候选与“是同一笔”按钮（`statement.accept` 已有对应本地操作），“改原记录金额”另一按钮分开确认。
   - ④ 付款方式不同（行 `payment_kind`/`installment` 与原消费 `cardPaymentChoice` 不同）→ 打开原消费付款方式编辑并预览重建各期（复用现有付款方式修改路径）。
   - ⑤ `statement_info.components` 中的分期 / 结转 / 息费 → 对应到期次并填入息费（打开该期账单确认，阶段 1 的 `P0-3` 保证不误伤其他期）；缺页时“补图”回到 `CL-2` 入口。
   - 每个操作完成后重算并展示“对本期应付 / 银行余缺的影响”；银行流水与卡账单分属各自账户批次。执行前重核批次、占用与版本（现有保存路径已在事务内比较状态，沿用）。
3. **`P1-12` 消费级“实际归属账期”**：
   - **迁移 +1**：`events.cardBillingMonth TEXT DEFAULT NULL`（与 `cardPaymentMonth` 分开；后者是“指定月一次付”的语义，会带未知手续费）。
   - `R/CardPayments.kt:44-48` 计算扣款日时，若 `cardBillingMonth != null`，按该月账期推算，不走 `DEFERRED`（`:47`）、不设 `additionalFeeUnknown`（`:106`）；原 `event.date` 不变。
   - 入口：对正视图第②类与消费详情（`U/FinancialAccountScreen.kt:288-314` 一带账单行详情）“移到下一期”；预览同时显示本期与下期应付变化。
   - 云端：`entry.update` 可设 `cardBillingMonth`（新字段进入能力清单，旧手机不识别即不支持）。
4. **`P1-10` 余额差额定位**：
   - 自动来源：批次的 `opening_balance` / `closing_balance` / `balance_after`（阶段 3）。与账面 `cashBalanceAt`（`R/CashTimeline.kt:19-20`）在同日同币种比较；逐行余额连续（相邻行 `balance_after[i-1] ± amount[i] == balance_after[i]`）且同日顺序明确时，标出首个不一致行；否则指向待核区间。
   - 次级手输快检：**迁移（同上 +1）**新增表 `account_balance_observations(bookId,id,accountId,observedDate,amountMinor,currency,basis,createdAt)`（`basis`：银行余额 / 卡剩余本金 / 卡本期应还），在账户详情“对一下余额”输入，立即显示同口径差额。
   - 两种来源都只给“差 ¥X → 截图对账 / 补记”，补记后自动重算；不生成校准分录、不改预测起点。未消除的最新差额在账户首屏与 `U/FinancialOutlookViews.kt` “够不够”结论旁显示一句偏差说明。
   - **U-9 分支**：(a) 增加“差额早于最早流水”判断与跳转账户编辑页的建议；(a′) 增加常驻低频链接；(b) 不加。
   - 云端：`ledger-context` 导出每账户最新未解释差额（只读字段）。
5. **`CL-4` 行级部分**：`U/command/CommandScreens.kt:252-266` 确认区把同一批次派生的 requirement 列为一张明细表；同一请求 / 账户 / 事实 / 版本只确认一次（按 requirement 的事实键去重）；**批次级单开关按 D-13b 决定是否实现**。现有“提交 / 发布”分离与执行前重核不改。
6. （D-16 = A/C 且用户同意时）可选 `statement.import` 命令：让 `command-plan` 路径一次往返保存批次并给补记方案；与 `statement.supplement` 同样产生 `USER_FACT`。

**迁移**：+1（`events.cardBillingMonth`、`account_balance_observations`）。

**云端**：`entry.update` 新字段、`ledger-context` 差额字段、确认页语义（D-13b）、可选 `statement.import`；协议文档“流水核对”段重写为“领回 → 手机对正”的主流程说明。

**UI 要点**：对正视图是本计划最重要的新页面，三主题须各自设计分组头、行内候选与影响摘要的样式（`magazine` 全宽分隔线、`objects` 浅底胶囊、`journal` 手账样式按各自既有语汇）；384dp 宽度下一行显示“日期 · 金额 · 摘要 · 动作”，长摘要截断不换三行。

**测试**
- JVM：`StatementMatching` 相关（当前在仪器侧，若纯函数可移到 JVM 新增 `JT/domain/reconcile/StatementMatchingTest.kt`）：4 天窗口排序、同日同额歧义；`JT/CardRecurrenceForecastTest.kt` 不受影响的回归。
- 仪器：`IT/StatementFileWorkflowTest.kt`（五类分组与各动作）、`IT/CardPaymentTest.kt`（`cardBillingMonth` 改扣款日不带手续费）、`IT/DatabaseUpgradeTest.kt`、`IT/BackupRoundTripTest.kt`、`IT/CommandFlowTest.kt` / `IT/CommandWorkflowExecutionTest.kt`（确认页去重 / D-13b）、`IT/CommandLedgerExecutionTest.kt`（`entry.update` 新字段与撤销）。
- 视觉：对正视图全部分组、移到下期预览、余额差额面板，`looks=all visual=true`。

**文档**：`docs/product-design.md` 核对流程段、`docs/implementation-spec.md` §2.2 与 §3.3、`docs/ui-implementation-map.md` 新页面映射、协议文档。

**验收**
- 领回一张信用卡账单截图：已对上的 20 行折叠成“20 笔已对上”，剩下 3 行分别是“账本里没有 → 补记”“账本有、账单没有（月末刷卡）→ 移到下期”“金额差 ¥1 → 是同一笔吗”，处理完页面显示“本期应付 ¥X 已与明细一致”。
- 月末刷卡被平台归到下期：点“移到下一期”，本期和下期金额同时变化，消费日期仍是原日期，没有出现“手续费未知”。
- 银行流水截图带余额：差额面板直接指出“从 11-14 这一行开始对不上，差 ¥3,000”，补记那笔后差额消失。
- 手边没有截图时，在账户页输入银行 App 显示的余额，立刻看到差多少。

---

### 阶段 5：整期应付汇总与平台请求（`P1-1`、`P1-2`、`P1-3`）

**目标**：按“债务账户 × 账期 × 币种”自底向上算出本期应付、仍需备款，并与平台合计核验；“下次要交多少”有据可查（⑥，`U-6` 补充）。

**改动**

1. **整期汇总层**（新文件 `R/StatementPeriods.kt`）：按扣款日归集当前有效组成（一次付账单、分期 / 池当期本息、已归本期的退款 / 调整，同一调整只算一次），输出：推算合计、平台同口径合计（来自批次 `statement_info` 或请求凭据）、待查行列表、每项可追溯到账单 / 期次 / 来源行 / 规则版本、状态（明细已核 / 合计相符 / 含估算 `≈` / 待核对）。
2. **本期仍需备款** = 本期应付 − 已归属且未反映在该金额中的实付（下限 0）；平台数字为“还款后剩余应付”时记录截至时间与已抵付款，避免重复扣减。`R/CashTimeline.kt:59-69` 的账单项改为按整期汇总写入（同一扣款日同一付款银行合成一项，保留明细下钻），`R/FinancialAccountSummary.kt` 与 `R/ImportantItems.kt` 同步读取。
3. **状态门槛**：明细覆盖完整、期别与息费有据、无未解行 → “明细已核”，此时可一键**批量确认**本期全部已核账单（逐张调用阶段 1 改好的确认路径，同一事务）；仅合计相等 → “合计相符”，不给单笔盖章（`D-7`）；用到旧预测 / 默认参数 / 暂定资料 → `≈`。
4. **D-17 分支**：
   - **A/C**：新增 `financial_requests`（`bookId,id,accountId,currency,paymentDate,period,basis,totalMinor,principalMinor?,feeMinor?,status(provisional/confirmed),coveredBillIdsJson,offsetPaymentsJson,sourceBatchId?,revision,updatedAt`）及修订表或修订 JSON，**迁移 +1**；新命令 `financialRequest.confirm`（创建 / 修订 / 撤销）。缺页但平台总额与覆盖明确时**直接**以平台额替代覆盖项参与备款并标“另有明细待核对”（若用户选 B 的显式勾选，则加开关并存于请求实体）。
   - **B**：不建请求实体；新增极小表 `statement_period_overrides(bookId,accountId,paymentDate,currency,useStatementTotal,updatedAt)` 存“本期暂按账单额备款”，**迁移 +1**；整期确认命令以 `账户 + 扣款日 + 币种` 为目标。
5. **`P1-2`**：删除 `StatementBillChooser`（`U/StatementDifferenceSheets.kt:141-155`）及其调用（`U/StatementsScreen.kt:149-156`），`statement_info` 默认关联到整期汇总 / 请求；原件明确属于单个分期或贷款期次时仍走现有单期确认。
6. **`P1-3`**：账单标示的 `payment_date` 优先于周末推算；周末顺延只作标注“周末推算”的候选（`D/finance/CardPaymentDates.kt`）；改期指向原账期 / 请求，同时保留银行端实际发生日。
7. **`CL-4` 整期部分**：整期确认在云端作为一个类型化步骤，**禁止用多条 `financialBill.confirm` 冒充**；手机确认页把它作为一项事实确认。

**迁移**：+1（按 D-17 分支，二选一）。

**云端**：新命令与能力、`ledger-context` / `records` 增加整期汇总与请求导出、协议示例、交接包 fixtures。

**UI 要点**：账单页“按扣款日”卡片（`U/FinancialAccountOverview.kt:160-175`）改为整期卡：一行合计 + 状态徽记（明细已核 / 合计相符 / ≈ / 待核对）+ “查看组成”；组成页按来源分组并可点到原记录。三主题各自做徽记样式。

**测试**
- JVM：新增 `JT/StatementPeriodsTest.kt`（只覆盖：组成归集与去重、仍需备款算式、`+300/−300` 互抵不判明细已核、缺页替代）。
- 仪器：`IT/FinancialLedgerTest.kt`、`IT/FinancialPredictionTest.kt`（批量确认不误伤）、`IT/CommandFinanceExecutionTest.kt`（整期命令与撤销）、`IT/DatabaseUpgradeTest.kt`、`IT/BackupRoundTripTest.kt`。
- 视觉：整期卡与组成页，`looks=all visual=true`。

**文档**：`docs/product-design.md` 账单段（`:356` 一带“金额核对仍逐笔”需改写）、`docs/implementation-spec.md` §1.4 金额与验算、协议文档。

**验收**
- 打开信用卡“12 月 27 日扣款”：看到“本期应付 ¥48,230（明细已核）”，点开是 18 笔一次付 + 2 笔分期第 3/6 期 + リボ本期应付，与卡 App 合计一致；一键确认全部。
- 两边合计相等但有一行没对上：显示“合计相符，1 行待核”，不显示“已核”。
- 截图缺了第 2 页但有平台总额：备款按平台总额计算并写着“另有明细待核对”（或按 D-17 选择出现勾选项）。

---

### 阶段 6：看见实扣后一步清偿（完整链路，`P1-4`、`P1-5`）

**目标**：从任何看到扣款的地方（整期卡、首页“接下来的付款”、“扣了吗？”、银行实扣核对行）一次完成清偿（②，`U-2`）。

**改动**

1. **`P1-4`**：
   - 入口：阶段 5 整期卡、首页“接下来的付款”、阶段 1 “扣了吗？”、阶段 4 对正视图中银行流水的还款行。
   - 多目标：整期多张账单在同一预览分配（`repaymentDateDraft` 已支持多行），组成已知且金额一致时 `platformConfirmed=true` 一次保存。
   - 复用已有银行出账：若账本已有同额同日同账户的普通出账记录（`previewRepayment` 已支持把已有 `EXPENSE` / `REPAYMENT` 事件转为还款，`R/FinancialLedgerRepository.kt:118-123`），预填 `eventId` 复用，不新增第二笔扣款；外部流水行本身只用于匹配，不产生扣款。
   - 未指定目标的部分还款：仅 1 个合资格未清期次时预填并在保存前显示；多期未清时按到期日列出供点选（`D-8` 收敛结论）。
   - 到期或仅上传截图绝不自动记实付。
   - 云端：`financialRepayment.confirm` 支持多目标一步清偿与 `eventId` 关联既有出账（检查现有输入是否已覆盖；缺什么补什么），能力与协议同步。
2. **`P1-5` 后备**：组成未知 / 跨币种换算待核 / 实扣不同但部分归属已知时，按已知可抵金额（同币种实扣减付款端费用，或已知实收）先抵扣对应账单备款——修改 `pendingRepaymentAmountKnown`（`R/RepaymentAllocationValidation.kt:18-28`）与 `R/CashTimeline.kt:58-63` 的 `paidWaiting`，使“组成未知但可抵金额已知”时按可抵额抵扣而非整笔 `PENDING_CLEARING_AMOUNT`；不硬填利息 0。之后取得拆分凭据且归属明确时，在同一确认预览中一并列出对原付款的组成补写。

**迁移**：无。

**云端**：还款命令输入与预览结构（待拆分分配、补写预览）。

**测试**
- JVM：`JT/RepaymentAllocationValidationTest.kt`、`JT/PendingRepaymentPaymentsTest.kt`（可抵额抵扣）。
- 仪器：`IT/FinancialRepaymentFlowTest.kt`（整期一步清偿、复用已有出账不重复）、`IT/FinancialLedgerTest.kt`、`IT/CommandFinanceExecutionTest.kt`。
- 视觉：多目标预览，`looks=all visual=true`。

**文档**：`docs/implementation-spec.md` 还款段、协议文档、`docs/product-design.md` 还款段。

**验收**
- 在整期卡点“已扣款”：三张账单一次全部清偿，银行只有一笔出账。
- 之前已手记过一笔“信用卡扣款”普通支出：一步清偿时直接认它，不会多出第二笔扣款。
- 扣款金额对，但拆不清本金利息：先记实付，备款立即按扣款额减少；之后拿到账单明细再补拆分。

---

### 阶段 7：网贷共同还款池与设置瘦身（`P1-7`、`P2-1`～`P2-4`、`P2-12`）

**目标**：网贷借入默认进共同还款池、借时看见月还变化（③，`U-7`）；建卡 / 设规则不再要求懂技术参数（①，`U-4`）。

**改动**

1. **`P2-1` 账户级基础账期**（实现提案：不新建表）：规则编辑器提供“本账户账期（结账日、扣款日、扣款银行）”一处填写，保存时对用户勾选的各模式（信用卡各模式、网贷 `CREDIT_LINE`）在同一事务各写一个新规则版本，`BillingRule` 增加 `shared: Boolean`；之后修改共享账期时同步写入所有 `shared=true` 的模式，个别模式可取消共享作为例外；旧配置保留原生效版本。云端：`financialRule.save` 增加 `applyBillingTo: [mode]`，或说明用多步方案（实施时择一，写进协议）。
2. **`P2-2` 示例式归属确认**：`U/FinancialRuleEditor.kt:83-84` 的 `closingIncluded` 与 `monthOffset` 两个术语控件换成“结账日当天（如 11/15）的消费，会在哪天扣款？”的候选日期选择 + 实算预览，内部仍写 `closingDayInCurrentBill` / `paymentMonthOffset`（`D/finance/FinancialRules.kt:115-117`），模型不变。
3. **`P2-12` 技术参数默认值**：`FinancialRuleVersion`（`D/finance/FinancialRules.kt:130-146`）增加 `parameterSources: Map<String,ParameterSource>`（`SYSTEM_DEFAULT / USER / STATEMENT`）与 `defaultsVersion: Int?`。规则编辑器新建时为计息天数、起止日计入、取整、首期计费、分配顺序、尾差位置预填初值并标“采用默认值，可改”（初值表在实施时写入 `docs/product-design.md` §9.2 并由复核者核对，建议：年 365 天、首日不计末日计、按期合计取整、向下取整、首期正常计费、费用优先、尾差放首期 / 本金尾差放末期）。这些值是实际填写的值，就绪校验自然通过；预测在任何参数来源为 `SYSTEM_DEFAULT` 时标 `≈`。同方向偏差连续两期出现时（阶段 5 的确认数据），在规则页提示“是否微调”；不追改已确认历史。业务事实（本金、利率、账期、月还方式 / 阶梯）不预填。同步改 `docs/product-design.md:328-339`（§9.2）与协议 `:160-162` 一带。
4. **`P2-3` 建卡一屏**：账户新建表单（`U/NativeApp.kt:718-760` 一带）选信用卡类型时同屏显示账期（来自第 1 条）、扣款银行、默认付款方式（阶段 2）、周末顺延；分期 / リボ折叠展开；总额度单行选填；`openingMinor > 0` 时显示“下次几号扣多少”，填了即建首期 `OPENING` 账单，或引导“归入共同还款池”。保存为一个仓库事务（新函数组合现有账户保存 + 规则保存 + 期初账单）。可先只建账户。云端：沿用多步 `command-plan`（`account.save` → `financialRule.save` → …），协议中补一个建卡示例；不新增复合命令。
5. **`P2-4` 池日期自动推算**：`prepareFinancialPool` 要求的 `paymentDates` / `accrualWindows` / `firstPeriodNumber`（`R/FinancialPools.kt:169-171`）在编辑器（`U/FinancialPoolEditor.kt:132-147`）中按账户账期自动生成候选，用户确认；首期依据与平台实际日期仍可覆盖。`financialPool.save` 的预填与校验说明同步。
6. **`P1-7` 网贷共同还款池**：
   - `BorrowingDraft` 默认 `mode`（`U/FinancialLedgerEditor.kt:22`；初值构造在 `:35`）改为 `CREDIT_LINE`（仅新借入；已有合同保持原模式）。
   - `CREDIT_LINE` 规则加 `billing` 必填（`D/finance/FinancialRules.kt:161`），规则编辑器在 `CREDIT_LINE` 下显示账期与扣款段（`U/FinancialRuleEditor.kt:78` 的模式条件加入 `CREDIT_LINE`），阶梯输入（`:121` 一带）改为表格（上限 / 月还 两列，可增删行）。
   - 借入预览（`R/FinancialLedgerRepository.kt:63-108`）：账户已有活动池且来源满足池条件时，同一预览调用 `prepareFinancialPool` 显示“本次到账、总本金增加、下次扣款日、共同月还前 → 后”（未跨档显示“不变”），同事务提交；无池且规则齐备时同页建池；规则不齐时允许只记到账并显示缺哪项。
   - 入口：不新增任何借款按钮；沿用 `U/FinancialAccountScreen.kt:183` 与阶段 2 的补记“借入”。
   - **U-11 分支**：(b) 在 `TierBalanceDate` 加 `LAST_BORROWING`，池事实中携带最近借入日与借入后余额；(c) 在 `PaymentMethod` 加 `BALANCE_RATE` 及比例、取整单位、是否含息费字段；(a)(d 属现有类型)(f) 无引擎改动；(e) 不配置公式，借入预览的“月还后值”显示“待出账”。
   - 云端：`financialRule.save` 的 `CREDIT_LINE` billing、借入并池 / 建池预览输出。

**迁移**：无（规则 JSON 可选字段；旧规则读取时 `parameterSources` 为空表示“全部用户填写”）。

**UI 要点**：规则编辑器的高级参数统一收在“高级设置”折叠区（亦是 §3“附”的规则部分）；阶梯表格、示例式归属、建卡一屏均为新控件，三主题分别视觉验证。

**测试**
- JVM：`JT/FinancialRuleDraftTest.kt`（默认值、来源、`CREDIT_LINE` billing、共享账期）、`JT/FinanceCalculationTest.kt` / `JT/FinancialPoolCalculationTest.kt`（仅 U-11 新分支）、`JT/PoolPaymentSettingTest.kt`、`JT/FinancialPoolOpeningTest.kt`。
- 仪器：`IT/FinancialRuleModesFlowTest.kt`、`IT/FinancialPoolFlowTest.kt`（借入并池预览）、`IT/FinancialFlowTest.kt`、`IT/AccountManagementFlowTest.kt`（建卡一屏）、`IT/CommandFinanceExecutionTest.kt`。
- 视觉：规则编辑器（含高级折叠）、建卡一屏、借入并池预览，`looks=all visual=true`。

**文档**：`docs/product-design.md` §9.2（必改）、`docs/implementation-spec.md` §1.1～§1.3、协议文档。

**验收**
- 网贷再借 ¥50,000：借入表单预览写着“并入共同还款 · 总欠款 ¥350,000 · 1 月 27 日月还 ¥8,000 → ¥12,000”，保存一次完成。
- 新建信用卡：一屏填完卡名、结账日 15 日、扣款日次月 10 日、扣款银行，保存即可预测，不用碰“取整方式”“计息天数”；预测处标“≈ 采用默认参数”。
- 结账日设置不再出现“还款月距结账月的月数”，而是问“11/15 的消费会在哪天扣款？”。

---

### 阶段 8：首屏整合、低频功能下沉与用语（`P1-8`、`P1-9`、`P2-6`、`P2-9`）

**目标**：打开账户第一屏就看到欠多少、下次哪天扣多少、从哪个银行扣、够不够、对账状态（⑥）；不再被没用过的功能和长免责文字干扰（①⑤，`U-5(a)`）。

**改动**

1. **`P1-8` 负债账户首屏合并**：`U/NativeApp.kt:920` 的“账单、计划与金融规则”中转按钮去掉，负债账户详情直接渲染金融总览（`U/FinancialAccountOverview.kt`）+ 原流水入口；首屏：当前欠款、下次扣款（日期 / 金额 / 扣款银行 / 余缺 / 确定程度）、“扣了吗？”与待办、最近对账状态与截图入口；过期与未来分列、同日多银行分列。原“管理”目录（`U/FinancialAccountScreen.kt:205-207`）保留为“更多”，借入入口层级不变。账户列表卡片（`U/AccountsScreen.kt` `AccountCell` / `AccountCard`）加单行副标（如“12/27 扣 ≈¥48,230 · 三井住友”），多银行显示“2 个银行”。
2. **`P1-9` 银行账户首屏付款方视角**：`U/NativeApp.kt:921-922`（非负债分支）“核对未来资金安排”改为内嵌：按日列出将从本银行扣的请求 / 账单汇总、扣后预计余额、已知缺口、最近余额对账状态（阶段 4 的观察 / 流水余额）。数据取自 `cashTimeline` 中 `accountId == 本银行` 的步骤。
3. **`P2-6` 低频功能下沉**（逐项按 `final-plan.md` §3 表）：
   - 事后转分期 / リボ试算：删除总览“付款与变更”常驻区与“未填写”占位（`U/FinancialAccountOverview.kt:96-99,116-127`），移入账单 / 期次详情“更多 → 更改付款方式”；仅有未过期 `ChangeDeadline` 时随该期付款单行显示截止。
   - まとめてリボ：撤出总览按钮行（`:110`）与扣款日卡主按钮（`:171`），移入“该月账单 → 更多”。
   - 历史安排重核与版本树：计划详情（`U/FinancialPlanPages.kt:40-56`、`:96-97`）默认收起，归入“更多 → 办理与版本历史”；仅 `unassignedOriginalMinor > 0` 且影响当期时当期浮出“核对这笔”（`R/FinancialAccountSummary.kt:45` 已有 `remainders`），`arrangementBaselineIssue` 不上首屏。
   - 跨卡共享额度组：`groupId == null` 时隐藏整块（`U/CreditLimitScreen.kt:75-88`），创建移入“额度 → 更多 / 高级”。
   - 逐笔额度恢复确认：非 `MANUAL` 恢复策略时收起列表（`U/CreditLimitScreen.kt:92-104`），入口放“额度 → 更多 / 高级”（`final-plan.md` §3 第 5 项允许择一，不建两套；选此处是因为额度页本身就是唯一需要它的地方）。
   - 附：规则编辑器高级参数在阶段 7 已收折；本阶段确认中转层已随第 1 条取消。
   - 业务命令（`financialArrangement.*`、`financialBatchRevolving.*`、`creditLimitGroup.save`、`creditLimitRecovery.*`）不动。
4. **`P2-9` 用语**：总览、计划页的免责长文（如 `U/FinancialAccountOverview.kt:100`）收进 `?` 帮助；当前结果旁只留“缺哪项、影响哪个数、下一步”。整理一张状态用语表（待核对 / ≈ 估算 / 已知至少差 / 合计相符 / 明细已核 / 等出账 / 扣了吗？），手机 `U/CashTimelineView.kt`、`U/command/CommandScreens.kt:364` 与协议文档使用同一套词。

**迁移**：无。

**云端**：仅 `P2-9` 的 issue 文案与协议用语表；`P2-6` 不改命令。

**UI 要点**：本阶段是大改，视觉验证跑 S24 Ultra + 320dp/`fontScale 1.3` 两套；三主题各自定义“更多 / 高级”入口与浮出单行的样式（`final-plan.md` §3 原则④）。阶段结束后按 `AGENTS.md` 跑一次金融相关完整外观矩阵。

**测试**
- 仪器：`IT/FinancialProductionOverviewTest.kt`、`IT/FinancialPlanPagesTest.kt`、`IT/FinancialBatchRevolvingFlowTest.kt` / `IT/FinancialManualArrangementFlowTest.kt` / `IT/FinancialReconciliationFlowTest.kt`（入口改位置后的导航）、`IT/CreditLimitFlowTest.kt`、`IT/UiShellFlowTest.kt`（账户详情）、`IT/FinancialPlanNavigation.kt` 辅助更新。
- 视觉：上述全部视觉方法，两套尺寸，三主题 × 中日文。

**文档**：`docs/product-design.md:353-359`（总览 / 账单 / 计划 / 管理目录描述整体重写）、`docs/ui-implementation-map.md`、`docs/design-coverage.md`（若列有被移除的入口）、`docs/plans/financial-account-ui-plan.md` 顶部加“已被本轮改造替代的部分”指针。

**验收**
- 点开信用卡账户：第一屏就有“欠 ¥xx · 12/27 从三井住友扣 ≈¥48,230 · 够 · 11 月已对账”，不用再点“账单、计划与金融规则”。
- 没设过变更截止、没用过共享额度：首屏和额度页看不到相关栏目和“未填写”。
- 银行账户页：直接看到“12/27 扣 ¥48,230（信用卡）、12/28 扣 ¥12,000（网贷），扣后余额 ¥xx”。

---

### 阶段 9：额度展示与收尾（`P2-5`、可选 `CL-3`）

**改动**
1. **`P2-5`**：总览显示带日期的“平台于某日显示可用 ¥X”（`CreditLimitObservationEntity` 已有）；“采纳为新占用基准”时核对范围 / 总额 / 恢复方式 / 共享限制后更新推算，新版本不清旧基准；仅录总额度且占用未知时只显示总额度（`R/CreditLimits.kt:140-164`）；基准日前补记时不按净差扣减，在可用额旁就地询问“是否已含在上次平台可用额中”（`R/CreditLimits.kt:131-168`、`U/CreditLimitScreen.kt:134-143,211-219`）。云端额度命令与导出字段同步。
2. **`CL-3`（可选，用户决定）**：`HP/app/workbench.tsx:55-64` 把 `command-plan` 渲染为步骤卡片；纯参考实现改动，跑 `contract-test.mjs`、更新 MANIFEST。

**测试**：`JT/CreditLimitBasisTest.kt`、`IT/CreditLimitTest.kt`、`IT/CreditLimitFlowTest.kt`（含视觉）。

**收尾**：全量 JVM 单元测试；`AGENTS.md` 规定的完整外观矩阵与系统 / 性能专项按“大改后”条件运行一次；`android/README.md` 写入本轮总验收记录；`docs/discussions/account-usability/` 外的所有文档最后通读一遍过时信息。

**验收**：只填了总额度的卡不再显示一个凭空推算的可用额；补记一笔上月消费后，可用额旁出现“这笔是否已含在 11/30 平台显示的可用额中？”。

---

## 5. 执行方式

### 5.1 分工

| 角色 | 负责 |
|---|---|
| **Codex（实施）** | 每阶段（或子阶段 4a/4b）开一个新会话；输入：本计划该阶段全文 + `final-plan.md` 对应条目原文 + §3 跨阶段约定 + 已决决策；产出：代码、测试、文档、协议 / 交接包改动。沙箱内 `~/.gradle` 只读，不跑 Gradle。 |
| **Claude 主会话（构建、测试、复核）** | 串行跑 Gradle（编译、JVM、仪器）与 `contract-test.mjs`；逐文件复核 diff（重点：是否只改表面、是否留半成品、是否有过度兜底）；跑视觉方法并逐张看截图；不合格退回同一 Codex 会话修改，反复两轮仍不对则 Claude 直接接手。 |
| **用户** | 批准本计划并回答 §2 决策；阶段 2、5、8 结束后实机验收（这三处是用户可感知变化最大的节点）；决定提交方式。 |

UI 难度最高的两处——阶段 4 对正视图、阶段 8 首屏合并——建议 Claude 先给出三主题的结构草图（布局与组件语汇），再交 Codex 实现，避免 Codex 产出“跨主题共用”的中性页面后返工。

### 5.2 每阶段完成门槛（全部满足才进入下一阶段）

1. 本阶段覆盖条目逐条对照实现，无“先做一半”的条目（确实需推迟的须在阶段报告中写明并经用户同意）。
2. 相关 JVM 单元测试与本阶段列出的仪器测试通过；被语义变更推翻的旧断言已改写而非跳过。
3. 有迁移的阶段：`DatabaseUpgradeTest` 新方法与 `BackupRoundTripTest` 通过，schema JSON 已提交。
4. §3.2 云端清单逐项核对完毕（能力产物已重新生成，协议三份副本一致，`contract-test.mjs` 通过，MANIFEST 已更新）。
5. 有 UI 改动的阶段：S24 Ultra 尺寸 `looks=all visual=true` 截图已逐张查看，三主题各自风格一致、中日文无截断 / 重叠；阶段 8 加窄屏。
6. 文档已更新（各阶段“文档”项 + `android/README.md` 验证记录）。
7. 工作区只剩本阶段改动，代码库可编译可运行。

### 5.3 提交方式（建议，由用户决定）

- 建议**每个阶段（4 拆为 4a/4b）一次提交**，门槛全过后提交；提交信息中文、写明覆盖条目编号；不加 Co-Authored-By 行。
- 阶段间自动推进，**仅在 §2 决策点未答、或阶段 2/5/8 用户实机验收时暂停**。
- 不建议在 `master` 以外长期分支并行开发多个阶段：阶段间依赖紧密，且 Gradle 只能串行，并行收益很小。

---

## 6. 风险与回退

| 风险 | 表现 | 应对 / 回退 |
|---|---|---|
| **新版数据库无法回退** | 阶段 2/3/4/5 各升一次版本；新版备份不能在旧版恢复（`BackupArchive.kt:32`） | 门槛全过才安装到用户真机；每次安装含迁移的新版前，提醒用户在旧版做手动完整备份；代码层回退用 `git revert` 该阶段提交，但已迁移的设备只能从备份恢复到旧版。 |
| **阶段 1 语义变更面广** | 去掉日期 stale、stale 改估算会改变许多现有断言与首页结论 | 只改“真未知才置空”的判定，不扩大估算范围；`STALE_PLAN` 保留给无可比旧额的情形；逐个核对受影响测试是否反映真实回归而非期望值过时。 |
| **云端识别新字段质量** | 助手可能编出行后余额、错放组成 | 新字段一律是“提示”：手机校验连续性、只在可证时下结论；任何写账都经手机预览确认；任务规则明确“看不清不填”。阶段 3 用真实截图端到端冒烟。 |
| **旧手机 / 旧服务端兼容** | 新字段被旧端拒收或误读 | 以追加可选字段方式扩展 v1，区间外组成不进 `rows`；新命令只经能力清单启用；`FileProtocolsTest` 保留旧样例回归。 |
| **阶段 4、5 工作量与决策依赖** | 对正视图与整期汇总是最大块，且受 D-16/D-17/D-13b/U-9 影响 | 4 拆 4a/4b；决策在计划批准时一并询问；若某决策迟迟未定，阶段 4a（不受 U-9/D-13b 影响的部分）可先做。 |
| **借入自动并池改变预测** | 用户借款后月还预测突变 | 并池只在同一预览中显示前后值、确认后才写；可通过现有撤销恢复；规则不齐时只记到账。 |
| **默认技术参数引起尾差** | 预测与平台差几円 | 所有默认参数预测标 `≈`；平台确认值始终优先；只在同方向连续两期偏差时提示，不打扰单期尾差。 |
| **低频功能下沉后找不到** | 用户偶尔需要时找不到入口 | 只移位置不删能力；“更多 / 高级”在三主题中有一致位置；有实际影响时按 §3 条件自动浮出。 |
| **Codex 无法跑 Gradle 导致往返多** | 编译错误多轮返工 | 每阶段先让 Codex 完成“编译能过”的最小闭环交 Claude 编译，再补测试与文档；两轮仍不对 Claude 接手。 |
| **模拟器与 Gradle 同时运行导致死机** | 内存耗尽 | 严格按“先构建 APK → 关 Gradle → 开模拟器（窗口模式）→ `am instrument`”顺序；Gradle `--max-workers=2`。 |
