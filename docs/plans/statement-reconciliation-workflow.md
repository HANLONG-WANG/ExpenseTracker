# 银行流水核对工作流开发计划

> 1.0.1（2026-12-12）更新见[流水核对与还款修正](jcb-recon-fix-plan.md)。下文涉及原件关联、解除关联、期初、逐笔核对与计数、扣款确认及草稿恢复的旧交互，以新说明为准。

验收主线为 MUFG 10-28 至 11-15 账期。11-07 的ロピア 5,330 円单笔详情只证明这一笔存在。导入保留单日、局部资料属性；用户对完交易，看过整期清单并明确确认后，整期取得人工覆盖。若后来出现第二笔，按新证据重新派生状态。

以下 A 表示 android/app/src/main/java/com/yohaku/expensetracker，W 表示 docs/mcp-implementation-handoff-package/reference。按以下四个提交顺序交付。每阶段 Codex 实现、同步调用方及文档，Claude 在同一差异上串行编译、测试、复核，通过后提交。Codex 不跑 Gradle。Claude 使用 --no-parallel，每次只启动一个 Gradle 任务。默认参数跑相关数据和流程仪器用例；有 UI 改动的阶段仅为改动界面跑 looks=all、visual=true，查看三主题中日文截图。布局基准为 1080×2340、density 450、fontScale 1.0。每次验完恢复 android/README.md 的 1170×2532、480、1.0；390dp 几何断言留在原配置。各阶段检查根 README、android/README.md 及工作台交接说明，只更新已过时内容。

## 阶段一　统一证据、声明事务及账期读模型

- **实现位置。** A/data/repository/StatementReviews.kt 的 reviewStatements、deleteStatement，FileWorkflowRepository.kt 的 saveStatement，StatementDue.kt 的期间枚举、status、confirmNoActivity、noActivityDate，A/data/db/FileWorkflowEntities.kt 的声明与 skip DAO，以及同步旧有效性读取的 A/ui/features/HomeStatementDue.kt、StatementsScreen.kt 与 A/data/command/CommandExports.kt。一次账本快照解析所有批次并完成全局匹配，再按账户和闭区间投影。共享 evaluateStatementDeclaration 返回所示行及组成、分录冲突、issues、定位键、同起日旧声明；其输入独立于声明提供的覆盖，避免循环。账期投影另返回状态、按原因分段的缺口、待办引用、历史及独立的余额差和信用卡应付信息。
- **区间与资格。** 银行用入账日、信用卡用利用日，原件服从 date_basis。附属组成随行，独立组成优先按自身日期或期间，仍无法定位时在每个相交期保留来源入口。逐项核实组成的关联及解决状态。按批次和行键标识原件，分录按 postingId 跨批去重，只认可 exact 或仍有效的人工决定；同日同额不能据此合并。所有相交批次均参与。未解决行或组成、相交文件的真实 issues、本户未确认分录（从 BookSnapshot.storedPostings 读取未删除事件的 !confirmed 分录，因 reconciliationPostings() 仅含已确认分录）或未被原件解释的已确认分录均阻止声明。平台还款仅检查已落成本户的分录。缺少可靠覆盖时不凭账本单方面生成“原件漏列”的日常待办，但申请声明时仍列出冲突。
- **事务。** confirmStatementDeclaration 接受账本、账户、区间、严格零笔或所列已齐模式、确认时的事实快照。旧 confirmNoActivity 委托严格零笔模式，另要求区间零原件交易、零本户分录和无独立交易证据。事务内重算资格，比较用户看到的行键、金额、日期、组成及同起日旧值（含原本不存在、旧终日及确认时间）；不一致返回刷新后的内容。沿用 statement_no_activity 和 Room v51，同起日 upsert；重叠或相邻声明逐条保存、撤销，仅算覆盖时求并。
- **失效与撤销。** 写入资格与读时复核共用证据判定。新相交局部批次即使自动配平也须重签，利用 createdAt 与 confirmedAt 识别后到批次；同毫秒顺序歧义在导入事务中针对受影响的旧声明撤回，重复领取同批不触发。新资料涉及的日期即使已有独立完整文件，仍可由该文件贡献覆盖，不能用它代签变更的清单。deleteStatement 在删除前定位曾支撑清单的行及独立组成，同一事务撤回受影响声明；若已有替换资料路径，对旧、新事实都作此检查。其余读时失效保留原因和重新确认入口。按账本、账户、期末删除单条 skip。沿用本地删除边界。
- **账期与旧界面。** 沿用开户日、结算日、现有等待期及排序枚举可核对的历史账期，提醒开关仅影响首页。覆盖取无 issues 的完整文件与有效声明的区间并集。缺口按资料边界分段，合并同因相邻段；疑点仍能独立产生待办。已跳过优先，其次待处理、缺资料，覆盖完整且待办为零才已完成。旧首页、核对页及 A/data/command/CommandExports.kt 的 valid 同步改用共享结果，三个主题沿用原展示。同步 docs/implementation-spec.md、docs/product-design.md 与协议已有 valid 字段说明（三副本）。
- **验证与验收。** 扩展 StatementDueTest、StatementReviewStorageTest 的相关用例，串起多批跨期、未核组成或未确认分录阻断、同日完整文件与有疑点截图并存，以及单笔确认后新增自动匹配局部批次／删除原件。验同起日替换、撤销与快照漂移。首页与导出对同一完整授权声明给出相同有效性；仅余额差或独立应付提示不阻止完成。

## 阶段二　交付可独立使用的核对主场

- **入口及导航。** A/ui/features/StatementsScreen.kt、StatementReviewViews.kt、HomeStatementDue.kt 与 AppViewModel 共用账本、账户、起止日定位，批次和待办定位可选。无批次也可选期，晚于最近封账期末的当期已导批次仍可选择核对，补记返回原账期或原批次。提取 StatementPeriodCard、StatementDeclarationConfirmSheet，由首页弹层及核对页共用。首页仅显示开启提醒且有未完成待核期的账户；无待办隐藏整条。历史允许逐条撤销声明、重新核实失效记录、恢复误跳过的一期。账户详情 AccountPaymentHome.kt 的 AccountRecentEvidence 与 FinancialAccountOverview.kt 显示最近已封账账期状态和未完成期数；尚无已封账账期但已有导入批次（如开户当月批次）或 LOAN 账户回退按最新批次展示，保留 account-review 路由（全无封账账期且无批次时保留 account-evidence）。
- **卡片行为。** 按段说明“尚无资料”“已收到局部明细”“资料有疑点”，显示疑点原文和对应批次处理动作；允许整期或单段确认，无相邻完整文件也可操作。未对完优先定位待办。共享确认层列账户、范围、全部已核清单、阻碍及同起日将替换的区间，区间变化重新取证。零笔与有明细分别使用“确认本期无交易”“确认，本期只有这 N 笔”。提交调用阶段一事务。完成卡列覆盖来源、已核笔数，余额差和应付另列；有下一待核期用“下一期”，否则“返回”。
- **三主题。** Journal 用账页日期栏、逐笔横线及完成印章；Objects 用分层资料托盘、独立圆角操作块及归档完成卡；Magazine 用期号标题、细分栏金额列及实边主按钮。空态、历史菜单、确认弹层、完成态和顶栏入口分别沿用本主题版式与交互组件。用带点击语义的按钮承载操作，中日文长清单可滚动。
- **云端、文档及验收。** 本阶段消费既有本地投影，云端任务入口继续沿用原能力。更新 docs/ui-implementation-map.md、docs/product-design.md。Claude 用 StatementDueFlowTest 验无批次选期、MUFG 手动确认后首页提醒消失、历史撤销后恢复、跳过恢复；用账户详情相关流程确认跳转。按约定逐张查看首页、确认层、完成卡及历史的三主题截图。

## 阶段三　目标账期导入、云端转换与领取

- **文件与保存。** A/ui/features/StatementImportScreen.kt 的 StatementPreviewContent 和 CloudScreens.kt 的 CloudStatementHandoff、StatementTargetHandoff、CloudClaimReview 传递 StatementImportSeed 的账户及目标期间。选图提示优先截带期间抬头的明细列表。目标明确、账户一致且本批不能独立完整覆盖本期时展示默认未选的“导入，这就是本期全部”。疑点显示原文并禁用该选项，保留普通导入与处理入口。重复批次沿用已有重复处理。
- **试匹配与引导。** 用当前账本加预览批次在内存运行阶段一投影，提示预计直接核实整期清单或先处理几项。普通本地导入走原保存链，云端结果走 saveClaimedStatement，保留领取失败和重试逻辑。选中引导也只保存一次批次；成功后 AppViewModel 以内存状态保存账本、账户、起止，进入阶段二主场。实时资格通过即弹共享确认层，否则定位阻碍并在清零后弹出。补记往返保留引导，弹层取消、切期、换账本、离开流程或确认成功即清除，重组不重复提交。进程重建后可从账期卡收尾。导入失败留在预览，声明失败保留已保存原件。
- **转换与预览。** A/data/cloud/CloudRepository.kt 的 STATEMENT_TASK_RULES、W/lib/protocol.ts 的 statementOutputRules 同步：原件明确期间且明示零笔才可 rows=[]、complete=true；空白、缺页或期间不明请求补资料，不能借用目标日期。单笔详情或局部截图设 complete=false，范围有限本身不记 issues，真实辨识疑点照录。现有 statement.v1 schema 和解析器已允许空数组。手机与 W/app/statement-preview.tsx 显示笔数、实际范围，仅对明确零笔原件标“原件列示 0 笔”。手机预览在 Journal 的账页批注、Objects 的操作块、Magazine 的栏内选项展示同一引导。
- **文档、验证与验收。** 同步 docs/formats/README.md、转换交接说明、UI 映射和受影响交接包 MANIFEST.json。复用 StatementFileWorkflowTest、StatementDueFlowTest 和工作台契约用例。用 MUFG 样例分别验已匹配立即弹层、未匹配补记返回后弹层，均须在用户确认后才覆盖整期；确认层包含先前各批次。另验明确零笔原件及疑点禁用。查看三主题选图、领取预览截图与 Web 空态。

## 阶段四　云端零笔办理、撤销及范围导出

- **命令。** A/data/command/FileCommandAdapters.kt 注册 statement.confirmNoActivity(account, from, to)（account 为已有账户字面 ID，不接受前步新建引用），随能力集合发布。W/lib/protocol.ts 的 commandResultReview 要求本次附有 records，预检账户、日期、窗内分录和资料行。经 CommandRepository.kt 与 CommandConfirmation.kt 向 CommandRun 透传 sourceRoot（或授权读取入口），手机预演与执行均从 run.localId 关联的 cloud_tasks（purpose="command"）及该任务 fileId、uploadedAt 均非空的 yohaku-records-v1.json 传输文件校验路径与 SHA-256 后读取本机留存的 book_id 与 records.scope，核对账本、账户、完整请求区间及被替换旧区间，禁止通过替换窄窗起点处的旧声明改动窗外事实。校验银行／信用卡账户、开户日及截至日。无法关联真实已上传 records 授权时拒绝。执行严格零笔事务，手机 USER_FACT 勾选绑定账户、日期和同起日旧值；预演后数据变化重新预览。本期有明细的“全部”仅在手机交互中开放。无 batchId 的命令不走 CommandStatementFacts。
- **撤销与界面。** 在 CommandUndoJournal.kt 的 deleteOrder 注册 statement_no_activity，补行名称及恢复表校验，让现有 journal 自动记录新增或替换、整批撤销、后续修改冲突。在 CommandLedgerFacts.kt 映射 statementNoActivity，仅对本次生成的 confirmedAt 做审计时间归一，保留旧值版本比较及撤销冲突检查。CommandRepository.kt 补撤销展示类型。CommandBusinessNames.kt、ui/features/command 下 CommandEffectViews.kt、CommandFollowupViews.kt 及 W/app/command-plan-preview.tsx 补中日文名称、区间、替换效果。手机在各自主体的 Journal 账页、Objects 分层卡、Magazine 分栏摘要中呈现事实与勾选。
- **导出。** CommandExports.kt 对获授权账户的每条声明取日期交集，空交集略过；部分区间仅输出裁剪日期及可由窗内独立证明的事实，省略全局 valid、hasReconciledRows、窗外失效原因等。投影条目按账户及裁剪起止构造 ID，同一裁剪键汇总为一个窗内摘要；覆盖判定始终遍历原始全部有效依据，不能按最新一条去重后计算。statement_period 在完整授权时给四态；部分授权仅给窗口及可独立推导的局部事实，status=null，不通过摘要、名称、ID、计数或缺口间接暴露窗外状态。
- **契约与文档。** 同步 docs/formats、docs/android-cloud-handoff-package/formats、android/app/src/main/assets 中三份 yohaku-command-protocol-v1.md。刷新前两处 command-plan.v1.schema.json、records.v1.schema.json、examples/capabilities.valid.json 和 records.valid.json，按实际注册表重生成能力清单。同步 docs/plans/cloud-command-coverage.md、MCP 工作台说明、交接包 MANIFEST.json 和过时 README。旧能力清单不提供新命令。
- **验证与验收。** 更新 android/app/src/test/java/com/yohaku/expensetracker/data/command/CommandCapabilitiesTest.kt 命令计数（92→93），Claude 先带 -Dyohaku.updateCapabilities=true 刷新生成清单与 schema，再串行跑 CommandCapabilitiesTest、CommandProtocolTest、CommandWorkflowExecutionTest（含构造 CloudTaskEntity 与 yohaku-records-v1.json 传输记录的授权校验用例）、现有执行往返测试相关用例及 node docs/mcp-implementation-handoff-package/contract-test.mjs。验证无能力、无真实授权、越界、未勾选、有原件行均拒绝；确认隔时提交成功，首次创建与同起日替换均能正确撤销，后续修改产生冲突。用两条重叠声明和仅窗外变化的样例验 ID 唯一、局部导出不随窗外事实变化。复核协议副本一致并查看三主题手机确认和撤销效果。

## 风险与回滚

每阶段一个可编译、可独立验收的提交，按依赖逆序撤回。线上发现命令或授权问题先停发该能力，保留历史执行与本地撤销。Room 无需降级；旧版按分录总数判断，含已核交易的有效声明可能重新显示冲突，已经随原件删除而撤回的声明也无法靠代码回退恢复。保留原件与账本，必要时让用户重新核实，禁止批量清空声明。历史行未记录逐笔清单，只能依据现存证据复核，不能声称可还原当时所见。

## 分歧裁决

|议题|双方理由|最终选择及原因|
|---|---|---|
|四段或五段|Gemini 主张声明与账期共用同一投影，应先完成内核；GPT 主张拆出导入，以便按用户实际能走完的流程验收。|取四段，重新划界为内核、主场、导入及转换、云端办理。合并读模型与声明，先交付能消费引导的目的地，再开放导入入口；每段仅验证新增界面。|
|已匹配时直接写入；是否持久化意图|直接写入少点一次，DataStore 可跨进程；统一弹层展示先前批次，补记往返已有同一 ViewModel。|保留预览试匹配，所有导入只保存批次，全部声明均在整期清单上确认。仅内存引导，进程重建后手动收尾。|
|完整原件与其他批次疑点；禁用或隐藏入口|可靠文件能独立证明覆盖；另一文件的疑点仍可能影响具体交易。隐藏不可用操作简洁，显示原因更容易处理。|覆盖和资格分别计算；疑点始终阻止声明。目标明确且覆盖不足时显示禁用原因和处理入口。|
|旧声明能否仅靠实时状态验证|实时匹配复用现有表；后来自动匹配、删除原件均可能保持零待办。|保留现表，以批次时间与资料变更事务补足失效；独立完整覆盖仍可保留。提交核对所见内容和替换旧值，不能只比较行数。|
|裁剪后是否输出全局状态及取最新声明|保留全局值方便工作台与手机对照；可能泄露窗外交易，最新声明也未必是有效依据。|完整授权才给全局值。先用全部依据计算本机覆盖，再按可证明的窗内事实构造唯一导出项。|
|账户卡落点与转换 schema|广改账户网格和 schema 看似覆盖更全；实际摘要在 AccountRecentEvidence，原件 schema 已允许空行。|修改真正承载信息的详情卡、转换规则和双端预览，保留账户网格几何及已有空数组契约。|

## 终稿复核处理

1. **采纳阶段一意见。** saveStatement 在导入事务内先判断重复领取，再插入批次，同毫秒撤回可放在两步之间。首页和核对页都直接调用旧 status；其核对分录来源已过滤未确认记录，声明资格须另查未删除事件的 storedPostings。
2. **采纳阶段二意见。** FinancialProductionOverviewTest 在 10 月 16 日要求能进入开户当月局部批次的核对页。信用卡和贷款详情共用 AccountRecentEvidence，保留按批次进入及无批次时的导入入口才能覆盖现有流程。
3. **采纳阶段四意见。** 本次授权范围保存在上传的 records 文件内，CommandRun 已有 localId，但尚缺读取该文件的入口。限定已有账户 ID 后，工作台可直接按授权预检。能力测试分别将注册命令数和 schema 分支数固定为 92，新增命令须同步更新两处及生成物。
