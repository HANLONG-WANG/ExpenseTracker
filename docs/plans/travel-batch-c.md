# 旅行 C 批实施记录

2026-12-28 · 起点 16ca5af · Room v58 · [实施范围](travel-implementation-plan.md#c--费用与原账本)。Android 接续 d022734，当前 v59。未部署、发布或接触真实账本。

## T07a · 工作台参考工程

- [类型查询](../mcp-implementation-handoff-package/reference/app/api/v1/types/route.ts) 沿用鉴权和 HTTP v1。receipt、statement、general 各自公布 currencies，办理与月评走 general。[业务规则](../mcp-implementation-handoff-package/reference/lib/currencies.ts) 使用任务 context.currencies。缺省仅 JPY、CNY、USD。JPY 与 VND 为零位，CNY、USD、THB、SGD、IDR、MYR、PHP 为两位。
- [格式](../formats/) 与两份交接包同步。服务提交时逐包核对小票原币和账户币、流水标识、办理及月评业务附件。MCP 与分析包返回同一任务范围的 schema。提交和发布复核结果，命令预览按币种还原最小单位。仓库内仅有参考快照，工具仍为六项，未开放旅行办理。
- 本机运行 `node docs/mcp-implementation-handoff-package/contract-test.mjs`，24/24 通过，日志 `/tmp/travel-c-mcp.log`。新增三项覆盖鉴权与币种协商、九币种小票、VND 余额、JPY 流水夹带 THB 原款、月评外币账户和旧任务命令。用 Python runpy 仅调用 smoke_test.py 的本地校验函数，合成小票 ZIP 的 THB 入账在旧端被拒、声明后通过。未运行联网入口。`python3 /tmp/travel-c-manifest.py` 核对 37 项 SHA-256、Android 交接包格式副本、四份 MCP schema 与枚举去重。未实测站点、OAuth 和网页渲染。

## Android 接续

1. **T07a**　复用 QuoteCurrency 精度，区分账本开放列表。核查 ReminderPlan、ReferenceRatePanel、SetupCards、EntryCurrencyControls、AccountEditor、SetupScreen、BookEditor、账单时区、转账、模板、CSV、文件及旧命令。CloudRepository.prepare 在离线时生成并保留原任务，advance 在创建远端任务和传输前检查完整业务快照，冻结协商范围并处理重试、旧任务及领取。流水标识当前会写出全账本账户，应只发目标账户。小票逐个 manifestJson 核对。月评除 summary.accounts 外也附 ledger-context，records 嵌套原币、postings、还款及流水证据。能力枚举、备注和外部原件不作为业务币种。同步 Android assets 的新版命令协议，由 CommandCapabilitiesTest 从真实注册表生成两套命令产物并核对历史摘要。
2. **T07b**　LedgerChangeReview.writeChange 会先清除互请、活动和预留使用，再重建原款以及关联退款归属。saveRefund、批量、补录及固定支出付款均可进入此路径。CurrencyTransactions.confirmSettlement、TreatRepository 的朋友代付、EntryLifecycleRepository 回收与恢复、CSV 整批回收、CommandUndoJournal.restore 还有直接写库路径。共用最终态计算，接入 ActivityProjection 的净份额、朋友往来和预览。旧日志用显式写集和反向引用区分 LEGACY 派生与真实依赖，永久清理走 purgeEntryGroup 和整账本清理。
3. **T08**　按订单与实付、分配、预留与三口径顺序接入。额外复核分类及商户批量变更、转活动、改转账、结算、版本恢复、票券与原件持有、备份迁移和清旅行。以实施计划 §6 的五组算例和原稿对应入口验收。Android README、产品、实现及 UI 对照随落地更新。

## Android 增量 1 · d022734 交接后

- 已接入 QuoteCurrency 精度与独立开放列表、九币种名称、原币入口、提醒阈值、账单默认时区和 VND 手填。CloudRepository 为首次发送冻结币种范围，校验全部生成资料及领取结果，流水仅附目标账户。旧注册表 c1c9111a… 仍限制三币。同步协议 assets，运行 `./gradlew -Dyohaku.updateCapabilities=true :app:testDebugUnitTest --tests com.yohaku.expensetracker.data.command.CommandCapabilitiesTest --max-workers=2`，/tmp/c-catalog.log 通过，产物 cd80a454…。
- v59 新增活动退款、分配与旅行付款关系，首次接入到账重放、往来和旧撤销。Android 目录串行 `./gradlew :app:testDebugUnitTest --max-workers=2`，/tmp/c-unit.log 通过。后续修改仍须重验。设备 ExpenseTracker_API_36 由本次 -gpu host 启动，/tmp/c-apps-before 仅正式包与 dev，原字体 1.0。新建 /tmp/c-isolated.gradle，包 com.yohaku.expensetracker.travelc4927qa。

## Android 增量 2 · 付款与界面

- 退款分配接入账本编辑、确认、回收恢复和朋友往来。/tmp/c-data.log 首轮 45 项中 44 通过，旧命令确认比较含自动生成时间，修正后 /tmp/c-ledger2.log 原失败用例及三次退款重放 2/2 通过。重新生成注册表后的 MCP 契约 /tmp/c-final-mcp.log 24/24，37 项哈希、两套格式、资产协议逐一相同。
- TripAccounts、Payments 与 Sharing 用当前账本和旅行下的付款指针，按原额分项目与人员，核销声明、预留和固定待付，生成三口径和使用日明细。/tmp/c-money.log 由 `./gradlew -I /tmp/c-isolated.gradle :app:connectedDebugAndroidTest --max-workers=2` 配合 TravelMoneyTest、TravelPlanStorageTest、TravelUpgradeTest、CommandPlanningExecutionTest，20/20 通过。与 ActivityTreatTest 一起覆盖 §6 五组金额。旅费、分摊、原明细反查、记账、预订、票夹和对照已接入。
- TravelMoneyFlowTest 的 looks=all、visual=true 六种外观通过 /tmp/c-look.log，首轮 36 张已查看 /tmp/c-wide-{a,b}.jpg。专用机原 1170×2532，绑定工具无尺寸和密度设置，旧测试只在 Compose 主窗口内按 384dp 设置 LocalConfiguration 与 Density，独立弹层仍是 390dp 和 1.0 字号，不改设备和手写笔。发现同额原款未关联时声明可能重复，已增加逐笔核对，下一步重验新建与升级、命令逆写、完整付款与窄屏日文。模拟器在首轮截图后自行退出，下一轮重新以 -gpu host 打开。

## Android 增量 3 · 编辑、退款与旧入口

- /tmp/c-narrow.log 7/7，含升级前旧日志对未核 LEGACY 允许撤销、核实后阻止。日文三主题 33 张（仅首页 320dp、fontScale 1.3）已查看 /tmp/c-small-{a,b}.jpg。/tmp/c-look2.log 4/4，中日文 66 张（仅首页 384dp）已查看 /tmp/c-wide2-{zh,ja}-{a,b}.jpg。疑似重复订金 10,000 与尾款 35,000 合计 45,000，待核另列。外币按项目 6,100 和 6,000，改动保留手动格。
- /tmp/c-data3.log 38/38，TravelMoneyTest、TravelPlanStorageTest、ActivityTreatTest、CurrencyTransactionsTest、TravelUpgradeTest、CommandPlanningExecutionTest。实测 THB 120.75 退 20.75 的备份恢复，原币退款 2,075，本位净额 450。已接入固定支出反查、原分摊解除、退款预计转实际与票夹充值。结束本轮时设备应用清单一致，字体 1.0，已用绑定命令 shutdown，仅关闭本批启动的模拟器。
- /tmp/c-unit3.log JVM 全量通过。新增按现金日列示、区域筛选和历史地点修订、独立分期日期、记账合付及全额外币退款。下一步重跑相关设备验证和命令兼容，检查清空旅行、旧账务保留和协议副本。

## Android 增量 4 · 旧入口和付款核对

- 活动、旅行的编辑、删除恢复与付款现在复用事务内最终写入再回滚的预览，核对两侧已花、待付和未入账。加入独立记录确认合并到已有互请、清旅行后保留正式往来、改期预览费用、分期独立日期。命令撤销按真实来源和资金关联检查。/tmp/c-unit5.log JVM 全量通过。
- /tmp/c-final-data.log 共 70 项，69 通过，ReferenceRateStorageTest 的 liveFixedProviderClientReturnsTheObservedPreviousBusinessDate 联网专项按默认条件跳过。包括两套命令、迁移、备份、活动、币种、旅行和原入口。/tmp/c-test-confirm.log 11/11，固定支出核销一期、核对合并与三主题中日文真实付款，72 张截屏在 /tmp/c-confirm。/tmp/c-narrow3.log 14/14，42 张日文截图（仅首页为窄屏大字）已查看 /tmp/c-narrow3-{views,audit}.jpg，包含指定朋友退款、原款净额和分摊预览。
- 协议同步 Android assets、两交接包，/tmp/c-last-contract.log 24/24，37 项哈希、格式与 schema 一致。标准宽度补测首次 /tmp/c-wide3.log 进程以 143 结束，设备应用清单确认回到原状。三晚住宿改为对累计分配取差，防止订金、尾款先后分摊都把余数给第一晚。下一步复查原命令转入与撤销、三晚各 15,000、全套截图及最终 JVM。

## C 批交审前 · 2026-12-28

- 标准宽度重跑 /tmp/c-wide4.log **12/12**。TravelMoneyTest 的订金及合付分三晚各 15,000，退款只冲一次。CommandPlanningExecutionTest.moveAndUndoLinkedDepositAndRefund 通过真实命令预览、执行、逆操作，转入和撤销的原款、退款、分配、外键逐笔核对。另含 TravelUpgradeTest、TravelPlanStorageTest 和 TravelMoneyFlowTest。三主题中日文每组 14 张（仅首页 384dp），合计 84 张已查看 /tmp/c-wide4-{audit,views}.jpg。日文 42 张见上一节，只有费用首页受窄屏大字设置影响。原图在对应 /tmp/c-wide4 和 /tmp/c-narrow3 目录，测试机本地临时证据。
- Android 目录运行 `./gradlew :app:testDebugUnitTest --max-workers=2`，/tmp/c-final-unit.log 通过，93 个测试文件，422 通过、localSampleStatistics 跳过、无失败。新增月评跨文件能力冻结、原 JPY 和旧端小票契约用例。真实注册表导出与两套 examples/capabilities.valid.json、command-plan.v1.schema.json 一致。摘要 cd80a454794f3d3148a7bccc71482f9e518409a126f7481595d09d53919c5e4a。交接包 37 项哈希、30 份格式、4 份 schema 与手机 assets 已核对。
- 最后补验 /tmp/c-last-data.log **20/20**。MonthlyCommandTest、CommandAssistantRoundTripTest#export（assistant=export，仅本机替身传输，未进行外部助手 verify）、TravelMoneyTest、ActivityTreatTest 和上述转活动命令。仪器统一命令为 `./gradlew -I /tmp/c-isolated.gradle :app:connectedDebugAndroidTest --max-workers=2`，以 android.testInstrumentationRunnerArguments.class 选对应全限定类或方法。截图带 looks=all、visual=true，窄屏再加 narrow=true、language=ja。
- 实现边界：同一次记账可分多个项目及多个预留，沿用账本一笔最多对应一期固定支出。异币关联由本人核对。计划或版本改变已关联期次条款时先要求处理关联。地点明细和筛选在本批，嵌入式地图在 T10。没有加入本机 OCR、外来语义解析或旅行办理。未验证真实站点、实时汇率源、OAuth、真机、完整系统/性能矩阵及未截图的表单状态。默认新增提醒阈值和当地结算时区见[实现规格](../implementation-spec.md)。
- 三次模拟器均由本批使用 -gpu host 启动。最终 /tmp/c-apps-before 与 /tmp/c-apps-after 一致，仅原正式包及 dev。字体 1.0，原设备尺寸、密度和手写笔设置均未改动。最后一次按绑定命令 shutdown，进程退出 0。Gradle 串行结束，无全局停用。未改版本、未提交、未推送、未部署。主计划由主代理维护。下一步独立审查。

## 首审回修 · 第一轮

- 依据[独立审查](travel-batch-c-review.md)与 /tmp/rev-c/probe 的付款链、晚开与界面路径。纠正前文视觉范围，旧的 Compose 局部覆盖没有传到独立弹层。此次移除该覆盖，在 Debug 测试 Activity 的资源级设置尺寸，WindowInspector 对每张图的所有可见窗口检查宽度和字号。系统设备命令没有 Android 分辨率、密度开关，viewport 只支持 Web。屏幕原生输出 1170×2532，不能据此宣称跑过 1080×2340 density 450 真机配置。
- R1、N4、N5 普通失效行不再抵扣或锁价。恢复不能覆盖新付款。已付声明失配和疑似重复单列原币金额，按明确核对结果处理。方案恢复、切换、撤销保留有付款、预留或声明项目的现行条款，在预览列出。
- R2–R4 新记账按各期尚未支付的承担份额拆原币。互请能表达的用原互请，其他情况同事务写扩展分摊。本人代付、朋友或匿名支付、付款人未定分开。补分摊区分明确指定格和自动分配，保存前用同一写入逻辑回滚预览。N1 记录项目带入的预留及金额，解除前可显式撤销使用，独立占用不受影响。v59 尚未交付，在本次迁移和 Room 快照同步新增三列。
- R5、N9 订单、预约和 Pass 用相同净额计算。退款只减少净支出，退回款不重开尾款。无互请的历史本人款按真实退款冲回项目，LEGACY 单列。R6、N2、N3 用当地付款和到账日回推日初，复原已覆盖待付与声明，区分自由额度净变化和当天现金。N6、N7 支持显式对应新活动成员或解除，原指定退款与新版冲突时阻止，商户冲突独立确认，过期预览拒绝。N8 地点分组优先历史地点、分店和商户。
- 采用新隔离包 com.yohaku.expensetracker.tripfixc7e591 及 /tmp/cfix.gradle。/tmp/cf-build.log 强制重编 30 个任务全部执行，/tmp/cf-unit.log JVM 全量通过。/tmp/cf-data.log 39/39，TravelMoneyTest、TravelUpgradeTest、CommandPlanningExecutionTest、ActivityTreatTest、TravelPlanStorageTest，含晚开 14,250、已覆盖 35,000 不二扣、恢复旧款不抢占、跨活动预览、退款和原五组算例。
- 界面通过真实费用项目按钮打开记账或朋友付款，核对提交后的账户、实付、承担、全团、朋友差额及活动内唯一有效关联。/tmp/cf-wide 48 张、/tmp/cf-small 66 张、/tmp/cf-last-narrow 24 张均已查看。包括 40,000 按 30,000 / 10,000，朋友付 12,000 的差额 −6,000，匿名付 8,000 不记朋友差额，9,000 三人各 3,000，仅朋友承担时本人份额 0。付款人未定时检查两种选择。窗口验证记录位于各目录 windows.txt。标准为 384dp @488、1.0，窄屏为 320dp @585、1.3。设备工具相邻字号档为 1.24、1.35，首次窄屏取 1.35 系统档，测试 Activity 和独立窗口实际字号为 1.3，结束后已恢复系统档 1.0。
- /tmp/cf-reg.log 的 79 项组合中 78 项通过。原 3,700 笔账本批改 500 笔备注的确认摘要在同一进程内拼接整份 JSON 时超出 192 MiB 堆。改成按同样的键序与 JSON 字节逐项传给既有 SHA-256。/tmp/cf-last-narrow.log 12/12，包含该大账本用例、TravelMoneyTest 全部十项和三个日文大字外观。分次支付 10,001 后本人实付份额 7,501、待承担 22,499，补完合计 30,000。日元付款对应 THB 订单退款按原分配比例折回，退 75,000 最小单位后扣除 25,000 取消费，待退为零。
- /tmp/cf-last-unit.log 93 个 JVM 测试文件共 424 项，423 通过，唯一跳过 CsvParserTest.localSampleStatistics，包含新旧摘要字节对照及真实能力注册表。/tmp/cf-contract.log 工作台离线契约 24/24，37 项哈希、30 份格式、4 份 schema 和手机协议资产再核一致。没有新增旅行命令或改动工作台线上服务。

## 首审回修交接

- /tmp/cf-combined.log 同组连跑时，上述大账本用例在撤销快照阶段仍发生内存不足。CommandUndoJournal 的每一轮仍逐表读取并比较，完全相同的不可变行共用已有对象。没有减少批次数、账本规模或撤销守卫。重跑 /tmp/cf-combined2.log **79/79**，无跳过。包括 TravelMoneyTest、TravelMoneyFlowTest、ActivityTreatTest、TravelPlanStorageTest、TravelUpgradeTest、CommandPlanningExecutionTest、CommandLedgerExecutionTest、BudgetRecurrenceTest、CurrencyTransactionsTest、BackupRoundTripTest。命令为 Android 目录 `./gradlew -I /tmp/cfix.gradle :app:connectedDebugAndroidTest --max-workers=2`，加上述全限定类列表和 looks=all、visual=true。/tmp/cf-final-unit.log 同隔离脚本串行执行 :app:testDebugUnitTest，424 项中 423 通过、1 项本机样本跳过。git diff --check 通过。
- 最终标准宽度中日文三主题 /tmp/cf-final 原图 132 张及 windows.txt 已检查，拼图 /tmp/cf-final-{a,b,ja-old,zh-old}.jpg。日文窄屏以 /tmp/cf-small 和 /tmp/cf-last-narrow 为据。覆盖主窗口和独立弹层。未实测 Android 系统级 1080×2340 density 450 或 960×2078 density 480，未跑中文窄屏、真机、外部工作台、联网汇率源。跨活动对应、预留选择与版本保护有数据验证，未逐一截图商户冲突、罕见回收恢复交叉及每种手动分配组合。
- 绑定工具确认 /tmp/cf-apps-before 和 /tmp/cf-apps-after 相同，仅正式包、dev，系统字号恢复 1.0。设备尺寸和密度未改，未操作手写笔。本轮两次自行启动的模拟器均经绑定命令 shutdown，进程退出 0。Gradle 全部结束，无提交、推送、部署或真实账本操作。交回独立复审。

## 定向回修 · P1 与 S1–S3

- 对照复审 d1/d2/u2。未发布的 Room v59 新增 trip_payment.originalParts 和 trip_allocation.allocation，58→59 与导出结构同步。原款快照包括未分配部分，保留按计划、手动和自动三种来源。重开、备注、结算、退款、固定支出追加都复用原份额。原款或分摊真改动时按人、项目和未分配部分比较。手动放不下继续待核。合并、解除、修改朋友代付和固定支出关联也用同一份额预览。
- 指定金额的同行分摊在编辑页展示原比例新旧值，确认与新总额绑定。仅在确认改额且同币、单一全分配、无差额结清或声明、非手工格时跟随修正项目金额。已付声明的专用更正入口重读原版与活动账务，只能撤回未核销额，保留真实付款、预留和原报价。未决时分别显示删除、移出、解除、需重分及疑似重复。
- 新隔离包 com.yohaku.expensetracker.tripcp1b39e62，/tmp/cp1.gradle。首次 /tmp/cp1-unit.log JVM 成功，/tmp/cp1-wide.log 32/32，含 TravelMoneyTest、TravelUpgradeTest、TravelPlanStorageTest、CommandPlanningExecutionTest、TravelMoneyFlowTest#combinedOrderAndCorrections。/tmp/cp1-wide 中日文 48 张已看。确认弹层手账首屏下缘露出部分按钮，后改为主题底栏并复验。/tmp/cp1-small.log 跑过 30 项后客户端退出 143，未算通过。node docs/mcp-implementation-handoff-package/contract-test.mjs 离线 24/24，/tmp/cp1-contract.log，清单 37 项哈希一致。本轮无线上或协议变更。
- /tmp/cp1-schema.txt 对照 Room 导出，两表建表 SQL 一致。/tmp/cp1-small2.log 串行 :app:testDebugUnitTest、:app:connectedDebugAndroidTest，31/31（TravelMoneyTest、ActivityTreatTest、BudgetRecurrenceTest、BackupRoundTripTest、合付流程），/tmp/cp1-small2 三主题日文 24 张已看。/tmp/cp1-final.log 30/30（TravelMoneyTest、TravelUpgradeTest、CommandPlanningExecutionTest 和合付流程），/tmp/cp1-final.xml、/tmp/cp1-final 中日文三主题 60 张与 windows.txt 已看。用订单→费用→真实表单合付 19,000，再经原单原样保存关联，旅馆 12,000／4,000、美术馆 3,000／0，余款 18,000／6,000，朋友差额 10,000。另一组茶点 2,000 余 1,000，改备注和逆序保存无漂移，追加固定车费只用余款。指定旅馆退本人 1,000 后两晚本人各 14,500，实付与全团各 19,500，地点修订和经纬度一致，朋友仍欠 10,000。
- 同行三人 9,000 改 8,400，确认前后逐人 3,000 → 2,800。仅朋友受益改额须确认，保留 600 未付。声明 30,000 中真实付款 10,000、原 20,000 已删除，撤回后真实付款和预留 5,000 保留，恢复流水不再次核销。手动格超出分摊转待核，重新关联可见原份额与新值。另为按计划带出的朋友和匿名付款写入 PLAN 来源标记。/tmp/cp1-last.log 最后一组期间模拟器退出导致 device offline，首次模拟器日志 /tmp/cp1-emulator-first.log，重启后复验。
- /tmp/cp1-last2.log 重启后完成 14 项，客户端断开导致退出 143。改前台终端串行跑 `./gradlew -I /tmp/cp1.gradle :app:testDebugUnitTest :app:connectedDebugAndroidTest --max-workers=2 --console=plain`，指定 TravelMoneyTest、TravelMoneyFlowTest#combinedOrderAndCorrections 和 #plannedPayersAndShares。仪器参数 looks=all visual=true，窄屏另加 narrow=true language=ja。/tmp/cp1-tty.log、/tmp/cp1-tty.xml 最终 **15/15**，含朋友按计划付款再改分摊本人 4,000 → 5,000、手动超额待核再确认自动格的断言。/tmp/cp1-jvm.txt 共 424，423 通过，仅 CsvParserTest.localSampleStatistics 跳过。git diff --check 通过。
- 窄屏 /tmp/cp1-tty 54 张均查看，包括滚动后的本人独享金额与改额预览。标准 /tmp/cp1-final 与窄屏 /tmp/cp1-tty 的 windows.txt 验证 Activity 和每个可见窗口为 384dp @488 字号 1.0、320dp @585 字号 1.3。未改系统尺寸、密度、手写笔等设置，未测系统级 1080×2340、真机、中文窄屏、实时工作台。备注、固定支出追加、朋友改额、手动冲突和指定退款按数据断言，没有逐项 UI 截图。仅改商户与单独结算沿用同一路径，未单独跑合付算例。此轮维持未发布 v59，不支持此前临时 C 测试包原地升级。
- /tmp/cp1-before 与 /tmp/cp1-after 完全一致，系统字号 1.0。第二次 -gpu host 启动后用 device_open 重新绑定，Gradle 已卸载本次测试包，绑定命令 shutdown 后进程退出 0。无在跑构建，无提交、部署、上传或真实账本操作。交回定向复审。

## 第二次定向回修 · P2 与 S4、S5 · 2026-12-29

- 复现证据 /tmp/rr2-c/u2.txt、d1.txt 及 R2Ui、R2Data。用已有 CLAIM:成员ID 明确绑定新旧键。plannedShares 先用原付款人员顺序分订单币，再按成员 ID 扣减一次，余额才映射为当前付款键。按人查看与指定朋友预览读取同一份实付和承担。旅行设置可从多个未具名成员中具体选人，预览和提交拒绝重复，明确匿名旧款不计朋友往来。旧分摊编辑保留原键，不能同时选同一人的两个键。未改表、历史付款、退款、零头或已记往来。
- S4 指定项目时明确默认仍按整笔剩余份额，交叉不足提示在退款受益人选指定金额，指定超限提示调整金额或项目。S5 小物状态行给多行文字上下保留间距。核对两份 README、产品、实现和 UI 对照。工作台无对应旅行命令或协议变化，node docs/mcp-implementation-handoff-package/contract-test.mjs 离线 24/24，/tmp/cp2-contract.log，清单 37 项哈希一致。
- 新隔离包 com.yohaku.expensetracker.tripcp2d396a7。Android 目录串行 ./gradlew -I /tmp/cp2.gradle :app:testDebugUnitTest --max-workers=2，/tmp/cp2-unit.log 与 /tmp/cp2-jvm.txt，424 项中 423 通过，仅本机样本 CsvParserTest.localSampleStatistics 跳过。仪器测试使用 :app:connectedDebugAndroidTest，附全限定类名、looks=all visual=true，窄屏另加 narrow=true language=ja。
- /tmp/cp2-n.log、/tmp/cp2-n.xml **16/16**。TravelMoneyTest 14 项，包含两匿名席位指定第二位、拒绝重复关联、按人合计、朋友代付尾款预览和保存、合付自动分摊与手动超限。两订单各 40,000，先分别由本人付 16,000。认领后本人合计待承担 30,000，朋友旧款差额 0。朋友付旅馆余款时本人欠 18,000，本人付平分民宿余款后净欠 6,000，最终本人承担 50,000、实付 56,000、全团 80,000。原分配行完全相同，未认领的另一席仍为 0。
- 同批 TravelMoneyFlowTest#claimGuestThenPayBalance 与 #combinedOrderAndCorrections 走三主题日文窄屏，/tmp/cp2-n 下保存原图与 windows.txt，/tmp/cp2-n-ja.jpg 已查看相关页面，/tmp/cp2-padding.jpg 对照小物提示前后。针对个人份额不足和整个项目额度不足区分提示，前者才引导指定金额。
- /tmp/cp2-wide.log、/tmp/cp2-wide.xml 同两条 UI 流程 **2/2**，各跑中日文三主题。预置合成民宿订单，界面打开订单费用、记首款 16,000、进入旅行设置指定朋友山田、核对保存、从原订单付清余款 24,000，查看按人明细。中文平分首款 8,000／8,000、余款 12,000／12,000、本人共承担 20,000、山田仅欠 12,000；日文 3:1 首款 12,000／4,000、余款 18,000／6,000、本人承担 30,000、山田仅欠 6,000。两例实付与全团均 40,000。P1 合付关联原样保存仍正确。退款草稿预设美术馆和 3,000，界面切到指定金额，填本人 3,000 并确认，核对实际净额、朋友差额。/tmp/cp2-wide 共 114 张，查看了 /tmp/cp2-wide-zh.jpg 和 /tmp/cp2-wide-ja.jpg 中相关页面。
- /tmp/cp2-final.log、/tmp/cp2-final.xml **15/15**。最终串行 JVM 和 TravelMoneyTest 全部 14 项、claimGuestThenPayBalance 日文三主题。对 2,000 日元的本人独享项目默认分配冲突与超出项目总额的 2,100 两条提示分别断言，失败不落账，指定本人后正常退回。/tmp/cp2-final.jpg 已看 21 张，核对滚动后的认领预览、山田个人明细和小物提示。windows.txt 验证 384dp @488 字号 1.0、320dp @585 字号 1.3 的 Activity 及所有可见弹层。未跑系统级尺寸、真机、中文窄屏、外部工作台。多匿名席位选择、重复指定、朋友代付与冲突提示用数据验证，未逐个截图，按人查看、认领、本人分两次付与指定金额实际保存有界面验证。
- git diff --check 通过。/tmp/cp2-before 和 /tmp/cp2-after 一致，仅正式与 dev，字号 1.0 未变。未改系统尺寸、密度或手写笔。仅本次启动的 -gpu host 模拟器经绑定命令 shutdown，退出 0。没有在跑的构建或设备任务。未提交、推送、部署、上传或操作真实账本，交回定向复审。

## S6、S7 收尾 · 2026-12-29 · 基线 93cf73d8

- 名册保留席位原序号，新成员沿用未占用的下一号，已退出席位不转让。读取仍按本人、在册朋友的活动顺序、历史朋友、匿名席位排列。旧款、退款与往来键不变。当前账本的设置、计划、按人、付款明细、分摊、转入、退款与预览采用同一称呼。明确认领后的匿名旧款标示朋友名及原席位，清除旅行后仅用留存的账务分摊区分原同行人，不留名册。手账纸条多行文字上下各留 8dp，小物与杂志原样。
- 全新隔离包 com.yohaku.expensetracker.tripcs67ea4ac3，Android 目录 ./gradlew -I /tmp/cs67.gradle --max-workers=2 串行执行 :app:testDebugUnitTest、:app:connectedDebugAndroidTest。/tmp/cs67-unit.log 和 /tmp/cs67-audit.txt 共 424，423 通过，依赖本机样本的 CsvParserTest.localSampleStatistics 跳过。核查两份 README 和工作台交接，不涉及新协议、上传或命令。只读核对交接清单 37 项哈希一致，未重跑线上或本地工作台。
- /tmp/cs67-n.log、/tmp/cs67-n.xml 首轮 5/5。TravelMoneyTest 的 claimedGuestKeepsDepositAndUsesOnlyNewSharesForFormalBalances、changedSplitPreviewsProjectsAndRequiresReviewForManualConflicts、combinedPlanKeepsIndividualSharesAndRemainder，TravelMoneyFlowTest 的 claimGuestThenPayBalance、guestLabelsThroughClaimSplitAndRefund。三主题日文 narrow=true language=ja looks=all visual=true，/tmp/cs67-n 共 45 张，/tmp/cs67-n-ja.jpg、/tmp/cs67-remaining.jpg 和 /tmp/cs67-margin.jpg 已看，手账三行提示与纸条边缘保留空隙。
- 完整输入后的定向验证 /tmp/cs67-w.log、/tmp/cs67-w.xml **1/1** 和 /tmp/cs67-small.log、/tmp/cs67-small.xml **3/3**。均以 looks=all visual=true 运行 guestLabelsThroughClaimSplitAndRefund，中日文三主题各宽 384dp @488、1.0 和窄 320dp @585、1.3。两目录 /tmp/cs67-w、/tmp/cs67-small 各 48 张及 windows.txt 已核对，拼图为同名加 -zh.jpg、-ja.jpg。窄屏另含 CommandPlanningExecutionTest 的 legacyActivityUndoChecksTravelOwnershipAndSynchronizesDerivedRows 和 ticketHolderProtectsDerivedRoster。
- 预置民宿 9,000，本人和两位未具名同行人各 3,000。通过按人查看进入旧款，经设置给 3 号指定山田，另增一位朋友，2 号仍显示 2，旧款显示山田和原 3 号。逐项输入 1,800／2,700／4,500 及 20%／30%／50%，核对预览后取消，原款不变。通过 ViewModel 起草 900 退款，实际选指定金额，分别填 300 和 600，确认后净份额 3,000／2,700／2,400，山田旧款往来仍为零。未复测真机、系统级尺寸、清旅行后的历史显示、跨活动映射、备份恢复及其他状态条。清除名册后不再保留原匿名身份，只按留存份额提供区分称呼。
- git diff --check 通过。/tmp/cs67-before 与 /tmp/cs67-after 一致，仅正式与 dev，系统字号 1.0 不变，未改尺寸、密度或手写笔。本次启动的 -gpu host 模拟器经绑定命令 shutdown，进程退出 0。没有在跑的 Gradle 或设备任务，未提交、推送、部署或接触真实资料。
