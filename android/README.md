# 余量 Android · 1.2.0

## 工作区增量 · 旅行 A、B、C、D 批（未发版）

生活页的个人地点库可独立使用。已有活动从更多菜单开启旅行，新活动可选旅行。旅行内总览、行程、加号、地图与费用共用活动身份。行程可选日、多选、拖动、填移动、核对冲突与切换方案。预订和票夹从总览进入。本机估算、已付声明和实付按已核销部分去重。地点和区间可调用外部地图。关闭保留旅行，再次开启核对日期。结束、回收活动和永久清理旅行是三个独立操作。相册、文件选择器、粘贴或系统分享只保存本人选定的原件或文字，不做本机识别或自动上传。个人库或旅行的「原件」可打开保存的资料。通过系统分享或打开方式收到资料时，原记账草稿保留。收到完整备份可先暂存，处理草稿后继续核对。未完成的核对留在本机，不随完整备份导出或带到恢复后的账本。

个人库与旅行收藏可多选分组或移出。初次收藏沿用个人标签和分组，后续分别修改，个人备注不随行。到访按本次所选城市的当地日确认，旅期外补录须再次核对。

[C 批](../docs/plans/travel-batch-c.md)从旅行的「费用」进入费用计划、预算、全量流水、按人查看和消费地点。订单、行程、票夹及原流水可双向查看分配。合付、订金、尾款、分期按付款原币与订单币分别核销。合付保留项目原币份额和未分配余额。实际改额后可先核对每人变化，涉及指定金额的同行分摊需确认按原比例调整。费用详情区分疑似重复、删除和移出活动，错标已付可撤回未核销部分。打开表单不会扣款。朋友代付或同行人自费不动本人账户。费用页只合计可换算的已知部分。本人实付、本人承担、全团三种口径独立，只有账本消费与既有固定支出和预留参与月预算。消费地点可从图钉和区域列表打开原明细。

有约定付款人时，订单主操作对应本人或实际代付人。可以改为本人代付。分次付款按尚未覆盖的原币份额带入，包含朋友独享及匿名同行人。在旅行设置中为具体同行人指定朋友时，可先核对已付和承担。指定后按人查看和尾款沿用原成员，匿名旧款不计入朋友往来。合付只退某个项目时，默认按整笔剩余份额分配。项目可退总额足够但个人份额不足时，在「退款受益人」中选「指定金额」。跨活动转入时，可把原分摊逐人对应或明确解除。恢复旧付款不覆盖新付款。解除项目关联时，项目带入的预留使用可单独撤销，其他预留使用保留。切换方案保留既有付款条款。取消订单后，按原付款已确认退回的比例计算订单币净额和待退余额。

TravelMoneyFlowTest 使用独立 Debug Activity。主窗口和 Dialog 各自继承 384dp 常规字号，或 narrow=true 时的 320dp、fontScale 1.3。visual=true 时在 travel-c/windows.txt 逐图记录可见窗口的实际宽度、密度和字号。此测试覆盖应用窗口，系统分辨率专项另见下文。

普通活动和旅行活动的部分退款按到账先后对剩余原币份额分配，也可指定金额。旧互请退款单列待核。v59 表结构和验证记录见 C 批文档。账本、账户和输入共用独立的九币种开放列表，JPY、VND 零位，其余两位。VND 汇率手填。上传前按工作台类型能力核对整份业务资料，未声明仅 JPY、CNY、USD。工作台参考实现未部署。

Room 55 → 56 → 57 → 58 → 59 → 60，保留备份容器 v1。行程、预订、票券、原件、已确认的雅虎设施链接和历史版随完整备份恢复。方案可另存并启用。上午、下午和独立选区能分别启用。同一站跨日、替换选区中的部分站点或拖动到固定班次前后，都能切回原安排。切换前核对重叠和冲突，选区外的本机修改可选保留。恢复历史版、改期或重开后，若切换会覆盖仍未归属的修改，需再次选择。改期后的旧方案可按日历日期或天序映射，切换时保留原稿日期。分支修改前的原稿可在版本中查看。订单和票夹共用交通、住宿与预约主卡，酒店显示夜数、总价、已付声明和到店应付。周游券按人、区间和有效时间核对，只有已确认的使用进入实际节省。验证见 [B 批记录](../docs/plans/travel-batch-b.md)。完整备份含全部账本、已保存旅行、地点、照片和原件，不加密。导出和恢复遇到历史缺件须核对，清单内损坏直接拒绝。本机附件损坏时，备份页会列出归属，可选择内容完全一致的原件修复后再导出。旧版应用不能直接使用升级后的数据库。城市资料的[来源与许可](../docs/plans/travel-cities.md)、[验证和承接范围](../docs/plans/travel-batch-a.md)。下文版本信息为原有发版记录。

[D 批接入、许可与验证](../docs/plans/travel-batch-d.md)。旅行底栏的地图和行程小图共用站次。搜索可用本人位置、指定地点或移动后的视野。落针和手填新地点优先建议当日指定的城市，未指定时只在单城市旅行预选。路线和步行绕行比较可补齐旧地点城市，明确的地点国家优先。消费地图的日期、区域、地点、分组和分类在筛选面板里调整。已花切换到付款日后按真实支付和退款入账日列出，合付按原项目份额落图，未分配余款单列。两种日期都优先使用项目保存的地点版本，其次采用已绑定的分店或这笔消费已有的位置。旧账和到访优先按关联站点保存的区域查询。改城市、更新营业时间、编辑订单备注或调整其他站点时，原订单仍保留已记录的区域。迁址后不把旧账划到新址，无坐标时只列明细。「到访未消费」只列已确认的到访。站点本身、所属订单或区间已有实际消费，或同一地点同一使用日有消费时，不再列为未消费。住宿退房和预付后挪天的站点按原项目核对，另一天独立的未消费到访仍可查看。点图钉可回查账单与原流水小票。无在线底图时，示意图只按已有坐标投影，实线来自已有线路形状，虚线不计里程。总览或路段可查岩宇巴士，总览和当天菜单可查日照与天气。原件入口不处理 GTFS，班表页单独导入已核实的 ZIP 或从原站更新。原站下载只接受指定版本同路径的一次 HTTPS 跳转。损坏时可回退内置版。天气页显示逐时温度、降水概率、日照和当地取得时间，缓存有效期三小时。地图服务用量在总览与旅行设置中。切账本或恢复备份不重置用量，换机后的当前余额未知。核对月、日累计时，同一方法的不同档位合计日占用，不以延迟的控制台读数冲销本机用量。

普通 Android 地图、Places New 和 Routes 分开配置。构建环境变量前缀为 YOHAKU_DEBUG_ 或 YOHAKU_RELEASE_。MAPS_KEY 配合 MAPS_VERIFIED=true 仅限已隔离收费项的普通无地图 ID 底图。PLACES 和 ROUTES 分别是对应 API 的包名和签名受限移动端密钥。LIMITS 按 [D 批配置说明](../docs/plans/travel-batch-d.md#构建与核对)记录供应方证据，不能只填密钥。没有真实账户核验时留空。不得放入服务端密钥。Open-Meteo 仅供个人非商业使用，无需凭据。无自建计量服务，商户地图不变。

原生 Kotlin / Compose 本地记账应用。当前版本 1.2.0/code9 更新了三套主题的活动列表和详情，支持独立编辑分类预算、保留分摊输入和修正活动结束前的预付款记录。0.5.0 及以前的历史记录见[阶段E记录](verification/phase-e-status.md)与[UI01–UI27验收](../docs/phase-e-acceptance.md)。历史范围见[开发计划](../docs/plans/development-plan.md)、[阶段A](verification/phase-a-status.md)、[阶段B](verification/phase-b-status.md)、[阶段C](verification/phase-c-status.md)、[阶段D](verification/phase-d-status.md)。

## 分析、预算、活动、商户、固定支出、模板与汇率整改（2026-12-23）

UI 审查第 6 块第一批。下文较早章节与本节不一致时以本节为准。

- **换月**：分析、预算、固定支出、还款日历、月度评语共用 `MonthSteps`，写成无框的「‹ 2026年12月 ›」。流水日历的月份是各主题自己的页首。账单归属月和评语标题在当年省略年份，跨年显示年份。中文分别写「11 月期」「11 月评语」，日文写「11月期」「11月の振り返り」。
- **预算**：主数字为「还能花」＝预算−已花−待付（`budgetHeadline`，首页、小组件、预算页、分析的预算页签共用），待付有未定金额时标「约」并列出笔数，可点去补金额。账本资料的预算复核与「关联已有支出」确认页用同一口径（`BudgetChanges` 收 `BudgetHeadline`），有未定金额时仍给出已知待付和约数。页尾固定保留「固定支出」入口（`budget-recurring`），没有待付时也能管理。改预算在弹层内实时显示「还能花 A → B」，一次保存（`budget-amount`、`budget-previous`、`budget-save`）。
- **分析**：首次打开直接显示趋势、分类、商户。顶部用 ‹ 月份 › 换月，点月份选本月、上月、近3个月、今年或自定义。不超过 62 天按日显示，没有消费的日子补 0；趋势图定位选中日期，可点按、滑动或用读屏切换日期，点数值看明细。对比页先给变化额，分类、商户、活动分段查看，明细切换期间时清除上次选择的子分类。分类和商户列表可以展开和收起。「⋯ → 调整模块」（`analysis-more` → `analysis-customize`）里勾选、置顶、组内拖动排序。
- **活动**：列表与详情是两个路由（`life`、`life/{id}`），系统返回回到列表。活动功能关闭且没有活动时，可直接开启，也可选「开启并创建活动」。已有活动时，状态行提供「开启」。活动、预留、互请在表单内实时显示变化。结束活动后，关联的固定支出规则只在活动期间内生效。若修改已结束活动的日期会撤下部分待付，先列出这些待付的日期、金额与月预算影响，单独确认后保存。保存时资料已变化，第一次只刷新并提示（`rememberFormReview`）。「结束活动」「删除活动」在「⋯」里单独确认，结束后不能重新开启。删除确认里的「各月预算变化」列出已花、待付、活动预留、还能花任一有变化的月份与分类（`ActivityDeletionReview.budgetMonths`），没有变化就不出现；保留的互请和改为日常的模板直接列出。
- **移出活动参与人**：没有往来的直接移出；有往来的（参加过任何一笔互请，不论谁付款）保留消费、份额与差额，只是不再出现在新记录的候选里，重新加入后恢复。云端命令为 `activityParticipant.remove`，规则与本机一致。
- **商户与朋友**：详情为 `merchants/{id}`、`friends/{id}`，朋友入口在「生活」页。删除保存地点、合并、删除商户都先确认，后果逐条列出。整理记账位置时关掉「保留这个地点」，开关下常驻写明会清除暂存位置、记录不变。
- **固定支出**（原「周期账单」，路由仍为 `recurring`）：名称、金额、账户、分类、日期在首屏，其余在「更多」；金额分固定、大约、不固定。页首按列表全部待付汇总，包括不计入月预算的活动待付，本月还包括往月逾期并单列逾期小计。金额全部未知时显示未定。「本期不付」和「解除关联」立即生效并可撤销。
- **模板**：一行一个，点行编辑，拖动排序（`LedgerRepository.orderTemplates`），删除在编辑弹层底部。
- **参考汇率**：大字汇率 `RateBoard` 三主题各一套；表单里统一用一行的 `ReferenceRateRow`，所选日期没有汇率时写「最近可用 MM/DD」。入账金额已手填时，这一行显示折合汇率，点开后「按参考值估算」旁写明会采用的参考值和日期（`rate-offered`、`rate-nearest-day`）。手动汇率写成「1 USD = [ ] JPY」。
- **流水核对与补记**：`statementMerchantAliases` 只从仍有效的已确认关联学习商户别名，普通备注不作为别名。`recordedPaymentFor` 查找已记付款，`occurrencesForStatementRow` 推荐未付的固定支出。用户选中后才关联，有对应付款草稿时，确认页提示保存后会清除该草稿。指定月付款可在补记弹层选月，保留已填内容。

验证：JVM `:app:testDebugUnitTest` 全量 328 项（1 项既有跳过）、`:app:assembleDebug`、`:app:compileDebugAndroidTestKotlin` 通过。首轮三主题仪器测试的失败项已修改，修改后只编译，待重跑；三主题截图待验收。

## 付款安排、计划、规则与未来扣款整改（2026-12-24）

UI 审查第 4 块。下文较早章节与本节不一致时以本节为准。

- **编辑器共用做法**：首次扣款日和期数填好后自动排期，不再有“生成日期”一步。改日期、期数时按期号保留手填金额（`mergeSchedule`），期数减少后多出的期次留在草稿里，加回期数即恢复。主按钮固定在底部；不能点时上方写“还差：…”（`form-gaps`），点一下展开所在折叠区并滚到缺的字段；仓库层会拒绝的空项都要列在这里。按平台金额逐期录入时（已知还款计划、更改付款方式和“平台账单金额”共用 `periodGaps`），付款日先后、每期本金加息费的差额和“本金合计还差／多出多少”也在核对前写明，重新核对的新计划各期同理；其余业务校验仍由预览提示。每期本金或息费能由其他金额推定时自动采用并一起保存（`splits`，平台账单金额也用它），输入框留空并显示“自动 ¥…”，手填优先；两者都没填仍是未知，变更费用另算。本期扣款信息、流水补记、更正付款方式、关联账单组成、记录实际余额和修正期初也用同一提示。字段隐藏后，它的选择不随提交保存；字段再出现时沿用原来的选择。账户自己的账单日与扣款日（新建账户和“账单日与扣款日”编辑）必须填全才能保存；计算规则可以存成未完成，没动过的分档表、选档日期等不拦保存，由预览列出未完成项。界面输入能触发的 `require` 要写中日文原因。少见的参数折叠。
- **排期与预测**：新建预测先选本金来源，再确认平台是否已有这份安排。选「只是想试算」会提示从已有计划进入「更改付款方式 → 先算算看」。按月复制以原日期为准，例如 1 月 31 日经 2 月末后回到 3 月 31 日。已知还款计划点「＋ 下一期」会复制上期并选中金额，方便改写。逐期缺项可直接定位到具体期次。切换预测来源时，清除手填逐期金额前先确认，切到已有分期交易时可选择沿用逐期金额。自动选择的付款账户按规则更新。新建来源为已有交易的计划从第 1 期算起，不沿用期初计划的起始期号。
- **更改付款方式、每月还款额、批量转循环**：比较页先列截至指定日期的累计扣款差额、总费用差额和预计还清月份（`ComparisonResult.kt`），再列警告。累计差额包含截止日及之前的每笔扣款，手机与云端预览都按「少付／多付」显示。付款账户的比较标明截止日、已知范围和估算，逐期表和依据折叠。须核实原费用是否由平台取消、手续费是否已包含在账单内。批量转循环在比较前须填写办理手续费，免费填 0。
- **循环还款计划**：首屏只问循环本金、第一次扣款和付款账户。首期计费早于建账日时可一键改为从建账日算起并重新排期。并入循环计划的合同按计划内的还款推算剩余本金；已登记的还款份额在生效日、本金或本金分配变化后需重新核对，单改息费不影响。部分归入循环时，草稿分别保留选择和输入的金额。
- **计算规则**：先问各模式必填的条件，技术参数收进“更多参数”。消费日早于规则生效日时，待办写明日期，可直接把生效日提前（`FinancialRuleStart.kt`），保存后可撤销。尚未记账的信用卡固定支出可从付款时间线、待核对资料或重要事项进入预览，确认将对应付款规则提前至计划消费日。
- **重新核对**：只问有变化的项；上一层计划没核对时，只显示去核对上一层的入口。
- **未来资金**分“付款时间线、预计收入、预留与在途”三页。从首页或重要事项点预算提醒会直接展开测算依据。时间线可按账户筛选，在账户选择器里查看今天的余额，切换是否计入预计收入。点资金缺口摘要或“处理”，即可在所选范围内核对当前备款缺口、最大缺口与扣款明细，转入资金或记录收入。待核资料超出显示上限时会标明总数，点“查看全部”在原处展开。
- **预计收入**：新增和修改直接保存，取消需二次确认；到账仍先预览。
- **本期扣款信息**（原“整期凭据”）：账本与平台金额置顶，“还要做”只列没完成的事，修改时关闭先确认。重复选择当前口径保留勾选。改变金额口径、账单范围或截至时点后，须重新核实金额中已反映的还款。取消最后一项勾选不会自动确认「以上都没扣掉」。
- **草稿**：只打开编辑器不存草稿，关闭时等最新改动写入成功才提示已保存。放弃和重新开始在右上角菜单里，放弃需确认。
- **退款**：退款冲减原消费后，它的扣款预测立即重算。

验证：JVM 覆盖排期合并（`MergeScheduleTest`）、并池合同剩余本金（`PoolContractBalanceTest`）和计划过期判定（`ReconciledScheduleTest`）。仪器测试与三主题截图待运行。

## 账户、信用卡、额度与还款整改（2026-12-24）

UI 审查第 3 块。下文较早章节与本节不一致时以本节为准。

- **账户详情**：信用卡与借款的总览也显示页签，顺序为余额、逾期与待处理、下次扣款与记录还款、额度、余额差异、对账、流水。银行、现金和 IC 卡在余额下放一行操作。「编辑账户」「实际余额记录」「停用」都在标题右侧「⋯」（`AccountMenu`，读屏名「账户设置」）。
- **账单日**：一句「每月 X 日结账，次月 Y 日扣款」就是表单（`BaseBillingFields`，标签 `billing-closing`、`billing-month`、`billing-payment`），其他页面用同一句 `billingSummary`。休息日三选一，保存时始终写 `shiftWeekend` 和 `shiftHolidays` 两个字段。已有设置时先显示现状，点修改才出现表单。
- **还款编辑**：「金额构成」（日文「金額の内訳」）、账单、关联、备注四行就地展开。金额构成三选一（按账单推算、按平台明细、只记扣款）。手填组成又没有平台明细时，写明不会减少欠款，并给出「按平台明细记录」和「清空手填，按账单推算」。必填缺失标在字段旁并滚动到第一处；金额未知的分配行逐条列出。分配超过账单确认额时可就地改账单。账单搜索可直接输入小数金额，混选合同只显示数量。补记还款和借入保留原件摘要供核对，不将摘要复制到备注。
- **循环还款结清**：信用卡与借款按还款生效日的剩余循环本金填写，当期按实付利息结清。编辑原付款时先排除这笔付款，选定的一次付、分期等其他目标不会被循环账单替换。
- **扣款核对**：逾期扣款先问「扣了吗？」（日文「引落済みですか？」）。只有一张账单、建议扣款及账单应付已知、没有发现与官方明细的差额时，用底部面板确认。其他情况可滚动查看明细，操作固定在底部。与官方明细不一致时列出差额来自哪些账本记录和明细行（`periodDifference`）。
- **额度**：首屏为可用额、已用与总额；平台值只展开最新一条，读取失败可重试；共享额度组在按钮上方写明还缺什么。
- **期初校正**：一页填写一次保存（`commitOpeningCorrection`）。若「保持账户期初」和「同步调整账户期初」均可行，分别展示账户期初和未排期本金，选定后才能保存。已核实过账户的可保持原值，未排期本金随之变化。选择同步调整则保留未排期本金，账户跟随计划增减。
- **余额差异**：主行写明实际比账面多或少多少，有原件时先看原流水，没有时先上传明细。
- **批量转循环、待办、停用与删除**：待办里未选付款方式的消费用多选列表一次设为一次付；停用与删除只列非零的影响，不能删除时可改为停用。

验证：JVM 覆盖期初目标（`FinancialSourceOwnershipTest`）、循环结清分配（`PoolContractBalanceTest`）、差额来源（`StatementDueTest`）和休息日两个字段（`BillingRestDayTest`）。仪器测试与三主题截图待运行。

## 流水核对与还款（2026-12-12）

[1.0.1 行为与验证说明](../docs/plans/jcb-recon-fix-plan.md)覆盖原件和账本对照、关联预览与撤销、当时的期初三步校正（现为同页保存）、手动清单预勾、重复计数及扣款草稿。Room v53、备份格式与云端协议保持不变。备份不含云端原图。

- 全量 JVM 共 297 项，296 项通过，本机 CSV 样本统计 1 项按条件跳过。8 个相关仪器测试类在默认参数下返回 `OK (42 tests)`，其中跨进程专项需要单独指定 `processPhase`，本轮未执行该专项。
- API 36 模拟器使用 1080×2340、density 450、fontScale 1.0，按 `looks=all`、`visual=true` 检查三套主题的中日文界面，覆盖 82 个合成场景、492 张截图。已核对三种金额、草稿刷新、关联与解除、期初校正、手工核对、已记扣款和两端流水，修正重复提示、计数单位、双栏留白与标题折行。测试结束后恢复 1170×2532、density 480、fontScale 1.0。
- 开发包及正式包构建成功，版本均为 1.0.1/code7，签名及 SHA-256 已核验。正式包沿用原发行证书。本轮未导入个人备份，未连接真实云端。

第 1 轮审查修复后，18 项相关仪器测试通过。再次按三主题和中日文逐张检查 72 个场景的 432 张截图，验证同一会话内解除关联后不再沿用原选择、账期模式继续定位建账日前消费，以及对照块、补记、已记扣款与逐笔清单的显示。上述模拟器设置已恢复。

## 核对 / 还款 / 账户页验收修复（2026-12-11）

- 账期自期末后满两天起进入核对、提醒与授权导出。期末前可从任务查看进度。未核对、资料不全、待核项与已完成分别依据本机证据判断，云端补件要求独立显示。
- 完成卡按原件全程列资料来源及本期笔数。批次摘要列已对上、待处理和类别构成，当前项可逐笔处理并切换至下一项。重新打开已核完的批次，摘要会显示完成说明。
- 单张账单属于同一扣款组时，编辑器按整次实扣记录。日历和风险弹层可从组头核对当日或逾期扣款，首屏可查看组成。银行账户详情列出逾期待确认扣款，并按卡合并同日安排。已付待清偿项仅在同组仍有扣款请求时作为成员展示。
- 多账户按币种并列展示资金与欠款，窄屏上下排列。只有一个账户时，余额只显示一次，汇总保留截至日期和统计口径。账户流水以分类代替空商户名，转账显示对方账户。
- 验证使用 API 36 模拟器。S24 尺寸完成三主题双语流程与截图检查，390dp 账户页几何检查通过，320dp / 字体 1.3 抽查任务、批次和账户布局。JVM 测试 292 项通过、1 项条件跳过，Debug Lint 零错误。开发与正式 APK 均通过签名、版本与 SHA-256 核验。

## 排版修复与记账存地点（2026-11-19）

- 负债首屏的「记录还款」独占一行，次行有账单、计划、更多。更改付款方式在更多里；批量转换在对应月账单的更多里。
- 账单期次详情（`plans/{plan}/{bill}`）：来源行右侧为「查看原记录 →」链接（`finance-period-source-*`）；确认或调整本期、与原预测核对、查看计划组成一行；「更多」展开后，「更改付款方式」与「计划版本与变化」组成另一行。两组均按自然宽度换行。
- 分析·对比：主要分类/商户/活动变化改为每节一张紧凑表（`ComparisonCauseList`，`comparison-list-{category|merchant|activity}`），一项一行显示名称、「对照 → 本期」金额与变化额；杂志为编号表格，手账为虚线纸条加边注箭头，小物为圆角托盘加变化胶囊。点行（`comparison-cause-*`）打开本期流水，明细弹层顶部「本期 / 对照期间」标签（`analysis-tab-current|previous`）切换期间；历史预览中行不可点。
- 分析·未来：资金时间线日期改为「月 / 日 / 星期」日历签（杂志右侧墨线、手账斜写暖色、小物奶油色圆角签），第二行只显示账户，不再重复日期；行距收紧，情景余额与链接对齐文字列。
- 首页：「常用的一笔」移到「给接下来的日常，留一点。」之前，账单核对提示仍在两者之间。
- 记账存地点：今天新记支出、当前位置无匹配地点且已关联既有商户时，定位面板出现「把这里记为「商户」的地点」（`entry-save-place`），勾选后填地点名称（`entry-place-name`，必填），保存支出时同事务新增半径 100 米的商户地点。详见下文「记账位置与地图选点」。云端命令无手机定位，不受影响。

验证（2026-11-19）：JVM `:app:testDebugUnitTest` 全量通过（含 `MerchantLocationTest` 新增两项）。S24 Ultra 尺寸（1080×2340/density 450）`looks=all visual=true`：`FinancialScaleFlowTest#fortySinglePurchases…`、`AnalysisFlowTest#comparisonDrills…`、`AnalysisFlowTest#planningTabs…`、`BudgetRecurrenceFlowTest#oneTapConfirmation…`、`LocationEntryFlowTest`（含新增 `unmatchedLocationCanBeNamedAndSavedToAnExistingMerchant`）、`DesktopWidgetVisualTest` 通过并查看截图；`SetupPresentationTest` 在 390dp 标准配置 17 项通过。
- 桌面小组件：见下节「模板格始终按四格定位」。

## UI 外壳账户身份与补记收入修复（2026-11-15）

账户编辑（含首次设置）在界面重建后保留编辑 ID 和表单字段，继续修改原账户；目标缺失显示提示且不能保存为新账户。资金风险页与金融总览的“补记已实际到账收入”使用入口指定的资金账户，已有草稿确认及其重建不丢失目标。指定账户失效、停用或为负债账户时提示错误，不回退到最近收入账户；无指定账户的普通记账仍使用原有默认值。无数据库或云端协议变更。

待用户执行（本轮未编译、未跑测试；Gradle 串行）：

- 单元测试：`RequestedEntryAccountTest`（指定优先/资格拒绝）和 `EntryDefaultsTest`（原默认行为回归）。
- 仪器测试：`UiShellFlowTest` 全类，`DraftEditingFlowTest#accountOpeningEditPreviewCancelAndSaveKeepLedgerIntact`（原预览/取消/保存流程）；共享草稿默认值的云端回归可跑 `CommandLedgerExecutionTest#accountsCategoriesAndThreeEntries`。
- 视觉：`UiShellFlowTest` 使用 `looks=all visual=true`，以 S24 Ultra 的 1080×2340、density 450、fontScale 1.0 查看恢复后的账户编辑、目标缺失提示、资金风险弹层、已有草稿确认、指定账户收入表单。截图位于应用外部文件目录 `ui-shell{captureSuffix}/`。完成后恢复原 1170×2532、density 480、fontScale 1.0。恢复测试使用 `StateRestorationTester`；真机旋转编辑账户可作为额外人工确认。

## 安装包

- [正式APK 1.2.0](artifacts/yohaku-release-1.2.0.apk) · [SHA-256](artifacts/yohaku-release-1.2.0.apk.sha256)：包名`com.yohaku.expensetracker`，固定正式签名。
- [开发APK 1.2.0](artifacts/yohaku-dev-1.2.0.apk) · [SHA-256](artifacts/yohaku-dev-1.2.0.apk.sha256)：包名`com.yohaku.expensetracker.dev`，沿用阶段A–D开发证书。
- Android 10+（minSdk29）、target/compile SDK37、versionCode 9、Room v55。三主题、中日文按账本保存。
- 开发包可覆盖原开发版本。正式包独立安装，与开发包并存，不自动转移开发包资料。覆盖升级不要先卸载；卸载或清除应用存储会删除账本与内部附件。提供手动本地完整备份/恢复，系统云备份仍关闭。
- 当前仅专用API36模拟器验证，用户实机未连接。精简实机检查、密钥位置和完整安装升级说明见[发行说明](RELEASE.md)。

```sh
adb devices
adb -s <serial> install -r artifacts/yohaku-dev-1.2.0.apk
adb -s <serial> install -r artifacts/yohaku-release-1.2.0.apk
```

历史交付：[E 0.5.0 正式包](artifacts/yohaku-release-0.5.0.apk)、[E 0.5.0 开发包](artifacts/yohaku-dev-0.5.0.apk)、[D 0.4.0](artifacts/yohaku-phase-d-0.4.0.apk)、[C 0.3.0](artifacts/yohaku-phase-c-0.3.0.apk)、[B 0.2.0](artifacts/yohaku-phase-b-0.2.0.apk)、[A 0.1.0](artifacts/yohaku-phase-a-0.1.0.apk)。这些历史包不包含阶段E的真实通知/定位和完整资料管理。

## 功能范围

设置页按图标行分组，行名与目标页一致，页尾显示版本号和图标许可；主题用缩略图卡片选择，语言是「中文 / 日本語」分段。分组依次为「外观」「记账」「提醒与汇率」「资料」「数据」。主题行显示当前主题名，进入 `appearance` 二级页选择主题（缩略预览与选中标记保留）；语言切换与“触感”开关位于同组。触感默认开启、所有账本共用并跟随系统触摸振动设置；三主题具有独立波形，详见[触感设计](../docs/haptics.md)。「记账」包含账本、分类、模板和商户与地点（`merchants`）。「资料」包含小票、流水核对、云端和照片保存方式。「数据」包含备份（`backup`）、CSV 导入（`csv-import`）和回收站。分析页从商户模块标题进入，页尾的「资料与工具」已移除。

重要提醒与月度评语提醒可独立开关，设置页分别显示启用情况和系统通知权限。提前天数、小时与分钟逐项保存，小时可选 00–23，分钟可选 00–59。连续修改时，每次只更新所选字段。

顶部栏只在四个主页签出现，二级页只有页眉和返回。顶部当前账本按钮和「设置 → 记账 → 账本」均可进入账本页；管理页的「打开」切换账本，「账本资料」只编辑不切换，归档与回收站操作在 ⋯ 菜单。有多个可选账本时，可从记账弹层标题栏打开「切换账本」。选择另一账本时先处理未保存的输入，保留的草稿仍归原账本。选择当前账本则继续编辑。金融编辑仍须先关闭再切换账本。主题只在设置→外观→主题切换；离开有手动输入的记账时可保留或放弃草稿；新建时仅选择分类或自动带入定位商户、没有其他输入的，直接离开。编辑已有记录时，即使只修改分类也须确认是否保留；未选分类不再忽略备注、附件或小票等输入。切换记账类型以新类型默认值建立基线，保留的备注/媒体及手动日期仍需保留/放弃确认。恢复的草稿没有基线，已选分类、转账或含手动内容时仍提示。顶部不再提供语言按钮。首次设置的顶部设置按钮打开同时含主题和语言的设置弹层，切换保留未保存设置输入。

还款完整性：待确认保存也校验全部分配的已知组成、实收及同币实扣上限；付款依据不足时，现金预测与账单汇总显示待核对。恢复还款复用账单、合同和循环池剩余本金校验，超额须先调整关联；账单容量只扣除其他有效还款，还款在回收站期间办理安排转出的本金不占容量，恢复后该安排标为待重核并由重核退回本金。`financialRepayment.save`、`entry.lifecycle` 通过共享仓储执行同一规则。


并列短操作使用 `YActionRow` 自适应排布：杂志/手账/小物分别沿用 8/10/12dp 间距，按钮保持各主题原有字形、边框和阴影；按自然宽度排列，空间不足时整项换行，主按钮占满所在行剩余宽度，不会为了同行被挤窄；「⋯」经 `menu` 参数传入，固定在首行右端；确认弹层中并列的二选一（放弃 / 继续编辑等）都用本主题的次要按钮，不与无框链接混排。账户与流水流程的全宽主按钮单独成行，其下同级次操作保留各自的按钮或链接样式。长文案或不同层级操作仍纵排。需要与次要按钮同行同高时，主按钮用 `compact=true`：保留主按钮配色，字号与内边距取次要按钮尺寸。记录详情的操作停靠在弹层底部：待确认入账时主键为「确认入账金额」，否则为「编辑」（`record-edit-button`），支出仍可退时旁边有「退款」。

- 空白设置、独立账本、两级支出/收入分类（可选分类图标）、现金/银行/交通IC/信用卡/贷款账户；期初债务不重复计收入/消费。
- 全部流水的列表/日历切换：日历按发生日显示每日净支出，月合计、日均、最多日和预算进度统计到今天；未来日期可点选查看已记流水，点选日期查看当天流水并可直接记在这一天。
- 账户流水列表按该账户显示的入账日筛选和分组，多笔同账户分录沿用该行最新日期。组内支出小计为该组消费的本位币净额加该账户确认的费用。未限定账户时消费和费用仍按各自发生日统计。日分组标题和不分组的行日期在非当年时带年份。
- 全部流水列表搜索商户、备注、金额及小票商品名（不含商品备注），忽略大小写和全半角；商品名命中时行内列出命中的商品（杂志 RECEIPT 标签、手账小票图标、小物胶囊）。日历视图不受搜索影响。
- 收支、历史补录、原ID编辑/修订、按账本草稿及进程恢复。原币/账户币/统计币、预计与实际、部分/分次退款、同币转账/异币换汇、两端独立日期/在途及明确费用。
- 自然月/分类预算、固定支出（规则内固定商户/备注/付款方式，到期预览后一键确认）、确认或关联已有记录、记账模板、活动预算/资金预留、多人互请；分析模块排序、分类/商户/活动筛选与下钻。
- 用户配置的一次付/分期/リボ/固定贷款/循环贷款规则，生效版本、计息/费用/舍入/时区及逐期计划；缺项不假设零费用，特殊算法使用平台已知手动金额，无机构预设。
- 信用卡消费付款方式、自动循环还款/循环还款计划、总/子/共享额度；实际借还、部分/提前/跨币种付款、待平台清偿/未知拆分。纯试算不修改正式账，确认办理保留原账单和历史。
- 预计收入及实际到账/关联、按实际资金账户的逐日预测、基础/含预计收入两情景、预算与资金缺口分列、付款日历及重要事项。其他账户资金和信用额度不自动抵消扣款账户缺口。
- Frankfurter v2参考汇率、来源日期/持久缓存、自动开关/手动刷新/离线手填；请求仅含币种/日期，不上传账目，参考金额不改写实际账。
- 真实附件/小票多选、内部副本、图片预览、音频播放、外部只读打开；每个文件严格小于100 MB。
- 云端返回的流水JSON整体校验/预览、一对一核对、独立人工差异、按类型正式补记；小票多图ZIP/已保存字节校验、云端商品结果回填/替换/修订与商品编辑；银行流水核对与小票商品回填不自动写账，无OCR/银行连接；这两种云端转换不提供本地导出或手动选文件导入。
- 设置 → 资料 → 流水核对。可先选账户与已封账期，也可打开该账户本月已导入的批次。首页自期末两天后仅提示已开启提醒且有待处理或资料缺口的账期。首页提示账户名与待核期数。点击首页提示直接打开第一个待核账期。账户选择器只统计已封账且未完成的期数，可筛选「只看待核」；账户详情优先打开首个已封账未完成期，其次打开最近已封账期。卡内优先处理待核项目，已有资料且可确认时进入清单完成本期核对，有账本分录时也可对照银行 App 逐笔勾选、编辑或补记，确认本期就是这些交易；空区间可确认无交易。每段缺口可直接上传明细或核实。上传默认带入该段日期，仅来源唯一时预选补图目标，无资料时默认新增一份。全屏账期页可跳过、恢复和关闭此户首页提醒，也能查看历史、全部批次与两端关联。下一期优先本账户。批次按原件区间计数，账期按封账区间计数；处理一行后可继续核对剩余项目。可对整期或单段核实无交易，或在每笔交易与组成均已核清后确认清单齐全。从账期选图时优先截带期间抬头的明细列表。局部资料领取预览可选择「导入，这就是本期全部」。预览会试匹配已有批次，保存后定位未核项目，全部核清后显示整期清单供确认。退出引导后仍可从账期卡继续。同起日替换前显示原区间。完成结论下紧接余额差，资料来源、原件全程和本期笔数收在「核对依据」里。本期应付独立展示。核对历史可预览并撤回当前版本的一份声明、重新核实及恢复跳过的账期。完成卡与历史分别标示手工确认、与导入明细核对和无交易。Room v53 与完整备份保存带版本的手工清单；账期卡显示手工确认失效的新增、移出或变更笔数，单笔变更列出日期、商户与变化前后的金额或状态；账本成员、归期日期、金额或入账状态改变后需重新核对，记账、还款和批次补记预览列出受影响区间。跳过本期立即生效，可从提示、账期卡或历史恢复。首页提醒是「更多」里的开关，账户编辑中也有。补记及确认已有入账时，原件缺失的日期用另一日期推算，字段标明「推算」，按钮写出将使用的入账日。导入相交局部资料后需重核，删除支撑清单的原件会撤回相应确认。云端办理可在本次已上传的记录范围内提议银行或信用卡区间无交易。手机核对原件及分录，并由用户勾选确认；同起日替换也须覆盖原区间，可从办理历史整批撤销。
- 五类重要事项的真实通知、非精确AlarmManager调度、持久去重、修改撤销、重启/升级/时区变化重建；金额优先展示，点击进入所属账本和目标月份。用户保存开启时才申请通知权限，拒绝仍能记账。后台时机受Android及厂商省电策略影响。
- 仅今天的新建支出主动前台单次定位、保存地点匹配、默认100米、精度/唯一候选控制自动填入；多个候选手选，手改/清空/旧记录优先。离开前台取消，不申请后台位置权限、不记录轨迹；只有今天新记、有定位且非空名称在解析后仍无正式关联的支出会留下当时的位置，保留或明确放弃位置后才删除；未处理的已关联位置仍可在商户资料中整理。
- 云端：导入网页生成的连接配置（Keystore加密），把所选小票图片ZIP或银行资料交给自己的网站处理；中断后按同一份内部文件整份重传（无断点续传）、领取结果核验大小/SHA后走原有预览确认，回执独立重试。
- 整本归档/回收/恢复/永久清理；账户停用/启用/无引用删除；分类（含二级）归档/取消归档/改父级/明确迁移；活动删除影响与历史保留；记录关联组回收/恢复/永久清空及文件最后引用清理。

提供用户手动的本地完整备份/恢复（整份替换、不加密、不自动备份）；没有账户登录、云同步或应用锁；云端交接由用户逐次发起；办理任务会自动附带账本结构，具体记录按用户选择范围附带，并在提交前显示摘要。未知金额保持未知，未确认清偿不假结清。产品包不含测试种子、评审入口或测试验证器。

## 记账、分类、流水与小票整改（2026-12-23）

依据[界面审查第 2 块](../docs/plans/ui-audit-2026-12-23/2-entry.md)，下文较早的描述与本节不一致时以本节为准。

- **选分类**：支出 / 收入 / 转账分段、合并去重的常用、分类树、置顶搜索；搜索直接列出命中的一级和二级。
- **记账**：一屏为金额、账户、商户、日期和一行工具（拍小票、选小票、附件）。外币只留入账金额、是否已确认和一行参考汇率，点开可手填或查看来源。定位并入商户框右侧图标。交易日期早于账户期初日或信用卡规则生效日时，日期下写明具体日期并给出处理入口（`EntryDateNotice`）。指定月一次付从正常一次付月份起，可切换年份。确认固定支出先选「新增一笔 / 关联已有」。在新增表单里，扣款未确认时点「记录消费」，已确认时点「确认付款」。按钮下显示将解除的预留金额，金额未定则提示移出待付。同币种退款默认等额，可选「单独填写到账金额」。原币退款额决定还可退多少，到账额决定账户变动。
- **转账**：两端各放账户、金额和「已转出 / 已到账」开关，同币种默认已完成，跨币种默认待到账。手续费默认收起。窄屏或大字号下，转账两端上下排列。手工新建的同币种、无手续费、两端相等且不影响已核对流水的转账直接保存。流水补记锁定原件一端与记录类型，另一端同币种默认确认、跨币种默认待确认，保存前始终预览。支出和收入在编辑页可「改为转账」，合并保留两端附件、小票图片与商品明细。商品来源图已删除时保留明细并标记待确认，明细冲突时须先核对，见[落地规格](../docs/implementation-spec.md#16-记账默认值转账及保存确认2026-10-31)。
- **变化预览**：「还能花」与首页同一口径，已扣除已知待付；有金额未定的待付时标「约」并写明笔数。
- **离开与草稿**：×、返回和「取消」都先询问是否保留改动，放弃按钮上方写明无法恢复；草稿冲突只有一个弹层，主按钮是继续草稿；关闭未确认的预览会提示尚未保存。
- **流水**：类型用筛选片，搜索与筛选同一行，生效条件列成可删除的筛选片。日历翻到其他月时直接选中最后一个有支出的日子；格子里的金额不小于 11sp，放不下时改用更粗的单位，完整金额由读屏和下方清单给出。
- **记录详情**：操作停靠底部，空值不出行，换算明细和修改记录收起。回收站确认只列这条记录实际涉及的后果。
- **小票**：工作台底部显示所选小票组数，确认上传范围时可填写备注。任务名由日期和组数生成；详情显示真实整理状态。商品默认一行，点开编辑其余字段；有改动时关闭会先询问。

验证：JVM `EntryConversionTest`、`EntryImpactTest`、`CalendarAmountTest`、`EntryDefaultsTest`、`TransferEstimateTest`；仪器 `TransferFlowTest`、`EntryFlowTest`、`DraftEditingFlowTest`、`CategoryManagementFlowTest`、`ActivityFlowTest`、`LocationEntryFlowTest`、`MediaFlowTest`、`ReceiptWorkbenchFlowTest`、`ScanCameraFlowTest`、`ScanReviewFlowTest`，存储用例 `CardPaymentTest#mergingAReceivedPaymentWithAnInstallmentPurchaseKeepsThePurchaseAndItsPlan`、`StatementReviewStorageTest#convertingBothHalvesToOneTransferCarriesTheirStatementReviews`、`LedgerPersistenceTest#movingARecordToAnotherDayDropsThePlaceItWasTakenAt`。视觉用 `looks=all visual=true` 在 S24 Ultra 尺寸查看。

## 记账体验（2026-10-31 源码更新）

以下为当时的源码交付记录。实现位置、测试方法及结果见[本轮交付记录](verification/entry-experience-2026-10-31.md)。

- 新建分类页与转账页共用支出/收入/转账三等分标签；编辑、周期确认和退款不显示类型切换。切换保留日期、备注、附件会话及普通附件/小票，保留原返回目标。
- 付款 / 到账账户按分类记忆：选好分类后，先用该分类上一笔的账户，没有则用同一父分类下最近一笔，再没有用同类型最近一笔；上一笔的原币一并带出（例如用交通银行付日元）。按保存时间排序，修订优先于交易日期；停用的账户跳过。手动选过账户或原币、从账户页进入、模板、固定支出和流水补记都不会被分类覆盖。用模板保存、按流水补记或确认实际金额、批量改分类和自动归期不更新记忆。转账记住上次两端，账户页显式指定优先。
- 普通收支表单以消费金额为主：主金额框填原币价格，旁边直接选币种，算式也按原币计算。账户币种不同才出现“入账金额”卡片，新记录默认待确认并按参考汇率预填；手动清空入账金额不会被自动填回。切换账户保留价格和币种，切到与价格同币种的账户时换算内容全部消失并视为已确认。原币只是由旧账户带出、没有手动选过时，未填金额跟随新账户，已填金额在换到本位币账户时按本位币计。
- 本位币统计金额只有一套规则（`exactBaseAmount`）：账户是本位币用入账金额，否则原币是本位币用消费原价，两者都不是才需要换算。表单、保存、流水补记和云端命令共用；退款按原消费计入统计的比例冲减。信用卡付款方式按卡跨支出/转账记忆：分期带回期数，指定月只带回方式，月份与费用重新填写；编辑沿用已保存方式。
- 现金/银行/交通 IC/信用卡可转出，只有资金账户可转入，贷款不可转账。信用卡充值增加该卡欠款，转出总额（含已包含的费用）进入付款方式、账单预测、额度和リボ余额池；本金不计消费，明确手续费仍计支出。账单规则不足时沿用既有待补规则，不自动假设一次付。
- 商户详情支持确认后永久删除（无撤销/回收站）：删除保存地点和记录关联，模板、周期规则及草稿清空商户 ID，保留商户文字。删除保留记录文字并重算旧名称组；若剩余唯一同名商户，则重新关联并使用其正式显示名称。修订快照不改；云端撤销保留商户历史并标记已撤销，拒绝新增商户归属不一致。云端禁止 `merchant.delete`，可用 `merchant.setActive false` 停用。
- 支出商户输入提供最多5个启用商户的联想及可搜索一览，忽略大小写和全半角，名称完整匹配且同名商户唯一时关联商户（含停用，并提示将关联到已停用商户；保存事务再次解析）；可清除或修改。候选出现或键盘弹出时自动滚到可见位置。非今天记录不请求当前位置、不显示位置候选，日期改为非今天时清除定位自动带入的商户，保留手填/手选。
- 保存前使用同一份变更预览检查余额：资金账户余额减少且变为负数时先确认，确认后再进入原保存/影响审核流程；债务账户不提示。详情回收后替换当前路由，返回不会重开已回收记录。
- 顶栏账本名按全屏宽度居中，并按两侧实测宽度限宽；首页最近支出显示5笔。
- 收支表单的保存区固定为弹层底栏（`entry-save-dock`，经 `LocalSheetFooter` 放在滚动区之外），表单在它上方滚动，可视区止于底栏；软键盘弹出期间底栏让出空间，保存区回到表单末尾。新建时按钮文字写出日期和金额（「保存到今天  ¥680」「保存到 12月20日  ¥680」）。编辑时「取消」（`entry-cancel-edit`）为与保存同高的次要按钮，与「保存修改」同行。杂志为纸色实底加发丝线，手账与小物为纸色渐隐。转账、退款在软键盘弹出期间也保持停靠，保存区位于键盘上方。小票工作台与记录详情使用同一停靠区（`SheetDock` / `PageDock`）。仪器测试用 `entryAction(tag)`（`EntrySaveDock.kt`）定位保存/取消：先等软键盘状态稳定，在滚动区内（键盘弹出时）才滚动过去。
- 账户页资金与欠款列表一行两个账户：名称单行省略，余额单行自动缩小并贴卡片底部，同行等高，奇数时最后一张半宽；杂志为竖横发丝线分隔的目录表，手账为纸片，小物为实体卡片。屏宽 ≤360dp 或字号 >1.1 倍时一行一个账户，余额在名称下方独占一行。

必要验证：`EntryDefaultsTest`（保存顺序、付款方式、草稿基线、负余额、名称规范化）；`TransferTransactionsTest`（信用卡充值 posting/预测/额度/对账/现金时间线及净余额预览）；`EntryExperienceFlowTest`（tab/附件/默认账户、负余额两种保存路径、商户联想与一览）；更新 `DraftEditingFlowTest`、`LocationEntryFlowTest`、`EntryLifecycleFlowTest`、`ThemeControlsTest`。本轮仅运行 JVM 测试和两个 APK 构建，不启动模拟器或运行 connected 测试；相关 UI 类在设备上使用 `looks=all` + `visual=true` 并查看截图，实际视觉结果仍待验。

## 桌面小组件与模板快捷方式（2026-11-07）

**2026-12-23 起**：主数字改为首页同一口径的「还能花」＝预算−已花−待付（`budgetHeadline`），有未定金额时还能花和已超出都标「约」，待付写「¥X 起」或「未定」；已花、今天已花只算计入预算的支出，与首页、预算页一致；第二栏为待付、每天约，超支时为月预算、已花，未设预算时为今天已花；手账宽版写出「预算 − 已花 − 待付」算式。去掉品牌字和模板编号，文字不小于 11sp。下文「自由可花」「日均」「编号目录」以本段为准。

以下为当时的小组件交付记录。视觉依据为 [widgets.html](../design/widgets.html)：小组件目标格数 4×2，最小可缩放尺寸 140×180dp（实际格数由启动器决定），宽度达到 250dp 显示前四个模板。Android 12+ 使用两种尺寸映射的 RemoteViews，Android 10–11 根据尺寸选布局；支持添加时选账本和 Android 12+ 长按重新配置。配置页用当前账本的 Compose 主题；小组件按所绑定账本的主题与中日语言显示。杂志用报头、分隔线和编号目录，手账用横线纸、红页边、装订孔、胶带、算式、波浪线和清单，小物用钱袋、提带、分半奶油卡及带分类图标的模板纸条。

月份取设备当地今天；桌面先按自然月预测未物化的周期实例，与已保存实例合并后计算 `BudgetProjection`，刷新不会写入账本。预算内还能花为 `remainingMinor`，自由可花为 `availableMinor`（扣除本月待付预留），与首页相同。剩余天数包含今天，日均为非负自由可花除以剩余天数、按币种最小单位向下取整，金额仍用 `Money.display()`。未设预算显示本月已花、未设预算和剩余天数；超支显示正数超出额、月预算和剩余天数；预留金额未知时自由可花/日均显示「—」，仅自由可花为负时保留负数而日均为零。

余额点击切到账本首页；宽版模板按 sortOrder 取前四个（包含失效模板），模板格始终按四格定位，不足四个时不拉伸，紧随最后一个模板放一格「＋ 模板」（进入模板管理），其余格留白；无模板时整行显示创建提示并进入模板管理。失效模板保留可读文字并标「编辑」，点按打开编辑器。小物主题的长名称放不下时隐藏图标，读屏保留模板全名；已删除模板打开管理并显示主题提示。有效模板复用 `startTemplate`、既有草稿确认和金额聚焦，不新增保存流程。长按 app 图标的动态快捷方式取当前账本前四个**可用**模板；标签为模板名、长标签附固定金额。图标用共享字体链或现有分类路径绘制 adaptive bitmap，三主题独立设计；没有 pinned 快捷方式或桌面记账弹窗。快捷方式内容未变时不重复发布；系统限流会记录错误并安排重试，应用回到前台也重新检查。

刷新集中在 `YohakuApplication.desktop`：Room `InvalidationTracker` 监听已提交变化，约一秒合并刷新所有小组件及快捷方式；activeBook 偏好另行监听。观察账本、事件/退款确认/手续费、预算、周期规则/实例、活动及关联、预留及使用、模板、账户、分类、商户、账本功能和记录保存顺序相关表；不在记账、云端执行/撤销、CSV 导入等写入点插入调用。`onUpdate`/调整尺寸通过 `goAsync()` 在 IO 线程读数据库；每天当地零点后 5 秒安排非精确 AlarmManager 刷新，系统可延迟投递，时间/时区、日期、重启、升级和语言变化也触发刷新。系统周期更新为 30 分钟。绑定按 widgetId 存在 noBackup 下独立 DataStore，删除小组件时清理；账本备份恢复不替换启动器绑定，`:restore` 前停止观察，应用重启先恢复数据库再启动桌面刷新。绑定账本不存在时保留最后主题/语言显示空状态，点任意处重新选择账本；桌面会在旧视图上重放，所以渲染器每次都完整设置显隐、底图和点击。

`ThemeTypefaces` 抽出原 `ThemeFonts` 的原生 Typeface 构建与缓存，资源顺序、400 字重和 variable font 参数完全不变，Compose 仍包装同一组原生字体。journal 为 journal_math → hand → hand_cn → hand_full → hand_cn_full → journal_check → journal_star，objects 为 round → round_cn → round_full → round_cn_full，magazine 正文为 editorial → editorial_full，数字前置 editorial_number。运行时每个主题文字字段按系统 fontScale、实际 dp×density 独立绘制到 ImageView，设置完整 contentDescription；名称超长省略但读屏保留全文，金额必要时按列宽缩小。位图高度按 `ascent/descent`（hhea 行高）计算，不用 `top/bottom`：后者取回退链首个字体的包围盒，journal_math 只有 0.22–0.28em 会把手账文字裁成细线，editorial/round_cn 又过大。`DesktopArtwork` 的像素密度字段命名为 `pxPerDp`，因为 `TextPaint.apply{}` 内的 `density` 会解析成 `TextPaint.density`（默认 1）。高于设计稿的尺寸（如 S24 Ultra 4×2 约 230dp、Pixel 4×3）把多出的高度平分给间隔与模板行。只保留大小两种布局并裁去文字尾部透明像素，不把整个小组件画成一张位图。装饰为 XML shape/vector 与小尺寸平铺位图；静态选择器预览用 magazine，Android 12+ 为 previewLayout、旧版为 previewImage。

验证入口：JVM `WidgetBudgetTest` 五项覆盖正常（11 月 7 日含当天共 24 天）、未设预算、超支、未知预留、最小单位取整及负自由可花归零。仪器 `DesktopWidgetVisualTest` 默认运行模板描述、失效提示与余额/模板点击绑定断言，以及三主题宽/小版“超支→账本不可用→正常”在同一视图上重放后的画面与点击去处，使用独立内存仓库，不写真实账本；截图方法须显式开启 `visual=true`，用 `testLooks(this)` 选择主题/语言，`looks=all` 覆盖六组。固定日期 2026-11-07，直接展开生产 RemoteViews，宽版 356×180dp、小版 172×180dp，背景为桌面近似色；Android 12+ 直接使用渲染器单尺寸布局，避免 `apply` 自动选择映射分支。每组输出 normal 宽/小版、over、nobudget、unknown、edge（失效模板及长名称）、one（仅一个模板）、empty、unavailable，共九张；每主题另输出一张四个快捷方式图标的圆形遮罩拼图。

`connectedDebugAndroidTest` 结束后会卸载 app，截图和种子账本随之消失，因此先串行构建并安装两个 APK，再用 `am instrument` 运行。截图在 `getExternalFilesDir(null)/desktop-widget/`（开发包通常为 `/sdcard/Android/data/com.yohaku.expensetracker.dev/files/desktop-widget/`），文件名为 `{theme}-{language}-{state}.png` 和 `{theme}-shortcuts.png`：

```sh
adb shell am instrument -w -e class com.yohaku.expensetracker.DesktopWidgetVisualTest -e looks all -e visual true \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
```

真实启动器种子仅在 `desktopSeed=true` 时运行：向 app 真实数据库新增三本中文 JPY 账本（每主题一本），每本月预算 180,000、已花 90,360、待付 40,000 和四个模板，activeBook 选择 objects。种子日期同截图夹具，为 **2026 年 11 月**；手动添加小组件检查正常状态时，设备当地月份也应设为 2026-11（11 月 7 日的剩余天数和日均与截图一致）。此方法会保留新账本供后续手动验证，重复运行会再次新增三本，不清空已有账本。

```sh
adb shell am instrument -w -e class com.yohaku.expensetracker.DesktopWidgetVisualTest#seedRealDesktopBooks -e desktopSeed true \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
```

2026-11-07 验收：JVM 全量 156 项（1 项既有跳过）通过；模拟器以 S24 Ultra 尺寸（1080×2340/density 450）运行 `DesktopWidgetVisualTest`（`looks=all visual=true`）3 项通过，三主题×中日文 48 张状态截图与 3 张快捷方式图标已查看。Pixel 启动器实测：添加时配置页（复用账本页 `BookCard`）选账本、默认 4×2、4×3 拉伸、模板点击切换账本并预填聚焦、已有草稿时走草稿确认、保存后约一秒刷新余额/自由可花/日均、长按图标显示当前账本四个主题快捷方式并可进入记账。One UI 实机外观、跨日零点刷新和备份恢复后刷新尚未在设备上验证。

本轮只串行运行 `:app:testDebugUnitTest`、`:app:assembleDebug` 和 `:app:assembleDebugAndroidTest`（均加 `--max-workers=2`），不启动模拟器或执行仪器测试。截图审阅、真实桌面的配置/重配/删除、跨日与备份恢复等设备验收由验收方执行并补充结论。

云端办理不新增命令或 schema，能力样例 JSON 不变：现有命令仍只修改业务事实，桌面作为本机派生展示由提交后的数据库通知刷新。已检查本 README「云端办理」、`docs/implementation-spec.md` 与 `docs/android-cloud-handoff-package`；协议、能力说明及样例不需调整。

## 支出不计入预算（2026-11-06）

支出表单展开「备注和其他」后可选「不计入预算 / 予算に含めない」，规则在旁边的 Info 里；收起时标题旁显示已开启的选项。与历史补录共用三主题 `EntryOptionToggle`，相邻开关只画一条分隔线；历史补录标签和 description testTag 保留，新开关为 `toggle-budget-excluded`。模板管理支持同款开关；存为模板、套用模板、草稿恢复、编辑、详情、修改记录与云端导出/撤销均保存该值。记账切类型重建草稿，模板切类型显式清零，仓库非支出强制 false。

`excludedFromMonthly` 统一合并逐笔标记和独立活动：从月/分类预算已花、剩余、可用、进度、待确认数、保存预览、月评预算、预算节奏和提醒排除，归入 independent，退款/手续费随原消费。分析、余额、日历格子金额/月合计/日均、活动自身预算保留实际口径；日历颜色/超支/进度/剩余预算用排除后的每日金额，无预算时相对深浅和「最多」仍按实际支出。周期规则/实例及固定预留不变。完整备份直接保存数据库，无字段白名单；旧备份经 38→39 迁移默认 false。

验证入口：JVM `BudgetExclusionTest`；仪器 `EntryExperienceFlowTest#expenseBudgetExclusionSavesAndClearsOnIncomeAcrossLooks`、`DatabaseUpgradeTest#version38AddsBudgetExclusionDefaultFalseToEventsAndTemplates`、`CommandLedgerExecutionTest#budgetExclusionEditsTemplatesExportsAndUndo`，及 `BackupRoundTripTest` 的完整快照往返。UI 使用 `looks=all visual=true`，查看 `files/verification/entry-experience/*-budget-excluded.png` 和 `*-budget-income.png`，日历回归用 `LedgerCalendarTest#calendarShowsDailyNetSpendingAndOpensTheChosenDay`，截图在 external-files `ledger-calendar/*-budget-excluded-month.png`。2026-11-06 JVM 全量通过；模拟器上 `DatabaseUpgradeTest`、`CommandLedgerExecutionTest`、`BackupRoundTripTest`、`BudgetRecurrenceTest`、`BudgetRecurrenceFlowTest`、`AnalysisProjectionTest`、`ThemeControlsTest`（53 项）通过，上述两项 UI 方法以 S24 Ultra 尺寸 `looks=all visual=true` 通过，三主题×中日文截图已查看。

## 照片与附件导入（2026-10-31 源码更新）

表单的两个添加入口每次弹出应用选择窗口（GET_CONTENT + OPENABLE + 多选 + chooser），立即复制临时 URI。小票另有“拍小票”：`LocalReceiptCamera` 在 `MainActivity` 级打开 `ScanFlow` 应用内扫描相机，权限申请、拒绝与无相机状态由相机页处理，一次一张。默认拍照后进入确认/调整页，输出交给现有小票导入，成功后才清理扫描临时目录，失败保留照片并可重试。待处理账本、草稿媒体会话或记录 ID、已有图片路径、待入库输出路径及表单保存选项存于 saved state；拍照/确认/入库失败后进程被回收，恢复后仍入库原目标。Activity 重建期间复用 ViewModel 中的入库任务，不重复导入。应用状态在回到前台重新订阅时保留上次结果（仅首次读取和手动重试显示启动页），记账弹层与滚动位置保持不变。云端上传的文件选择器不变。

相机页“自动拍摄”默认关，“自动裁剪”默认开，偏好跨账本共享并进入完整备份。关闭自动裁剪后原图直出、跳过确认页，仍按“原样保存（不压缩）”开关优化或保留字节；处理后的图片也按同一开关作为新照片入库。表单里点小票缩略图打开预览，顶部“裁剪”针对当前图片，始终打开已有图片确认/调整（即使自动裁剪关闭），确认后在同一媒体会话的原位置替换为新文件。已保存图片字节不改写，编辑保存按既有规则产生新小票修订；取消或入库失败保留旧图，旧文件沿用暂存/引用清理。扫描/处理与导入期间禁用其他媒体变更。云端 `preferences.scanAutoCapture` / `preferences.scanAutoProcess` 使用必填 `enabled`，支持原值比较、原子效果凭据、撤销及恢复；`entry.prepareDraft(media=RECEIPT_CAMERA)` 续办在表单点“拍小票”打开此流程。扫描相关测试与截图命令见下方 [小票扫描验证](#小票扫描验证)。

点按取景画面可在该处重新对焦和测光，触点会短暂显示对焦标记。连续点按以最后一次为准。自动拍摄会清零进度，等本次对焦结束后重新判断稳定时间，期间仍可手动拍照。

支持 2× 的后置相机在取景框底部显示 1× / 2×，首次默认 1×。CameraX 通过 `setZoomRatio` 同步缩放预览、识别和照片，切换后重新对中心点对焦，自动拍摄重新计时。倍率取决于本机镜头能力，因此只保存在本机，完整备份和云端命令均不携带。实时轮廓在两次识别之间逐帧移向新位置，出现和消失时淡入淡出，收敛后停止刷新轮廓。

应用内扫描已完成阶段 1–6，待阶段 7 用户真机验收。CameraX 提供实时轮廓、补光和快门；自动拍摄要求轮廓可靠、画面及手机稳定约 0.8 秒，进度沿取景框边缘显示。确认页可使用、重拍、调整轮廓（左右各五点、上下端线、拖动放大镜）、重新处理与恢复自动结果；未检测到时直接进入手动调整，真实错误可重试。仅做几何处理，不做 OCR/图像增强；相册导入不自动扫描。原图和结果暂存于 `cache/receipt-capture/<uuid>/`，确认同步交接选中路径及整个会话的所有权，不搬移文件；入库成功才清理会话，失败保留原图和结果供重试，用户取消/重拍时清理会话；启动清理超过 24 小时的残留，近期确认/调整状态可恢复。

三主题采用用户选定的设计 A：杂志编辑校样框、手账胶带照片与朱红笔迹、小物圆角相机窗口，确认/调整、权限与错误状态均保持本主题设计。定稿后自动拍摄进度线加粗；开关为「自动拍摄」「自动裁剪」，补光是图标开关，没有闪光灯时不显示。接口、缓存与坐标细节见 [扫描模块说明](tools/receipt-scanner/README.md)。

导入时可按全局“照片保存方式”设置优化（默认节省空间），也可在本次表单切换原样保存（第一张导入前在“备注和其他”里，之后在图片下方）；在记录详情页为没有小票的记录补加小票时直接使用全局设置。节省空间模式下，所有 MIME 为 `image/*` 的图片都重新编码，不按截图、PNG、GIF 等格式豁免：小票短边 ≤ 2000px、JPEG 质量90；图片附件长边 ≤ 2560px、JPEG 质量85；等比缩小且不放大，EXIF 方向烘焙到像素，输出 sRGB SDR，去掉 gainmap，透明区域合成白底，不保留 EXIF/XMP、GPS、机型或动态视频。优化后 MIME 为 `image/jpeg`、扩展名 `.jpg`；原样保存及非图片保持字节不变。源文件完整读入后若格式不支持或损坏而无法解码，原样保存并提示数量；读取、写入或数据库失败不走回退。

上传打包与备份使用已保存的图片字节，打包时不再转码；ZIP 中 `sha256` / `size_bytes` 是实际入包字节的校验值与大小，MIME 也对应保存后的文件。

在「设置 → 资料 → 照片」选择默认保存方式；表单在导入第一张前于“备注和其他”提供“图片原样保存”，有图片后在图片下方提供“之后的图片原样保存”，按附件会话保留，对之后的批次生效。记录详情页在没有小票图片时可直接选图或拍照补小票，按全局设置保存，一批生成一版小票、不新增记录修订。偏好全局保存并进入完整备份，旧备份缺字段时默认节省空间。每张独立提交、失败继续，附件区显示进度，结束汇总成功/无法优化/失败及首个失败原因。缩略图长边512px，预览长边4096px，均精确等比缩放。没有历史图片迁移、去重或数据库变更。

验证：`PhotoStorageTest` 覆盖尺寸/文件名/旧备份默认；`MediaStorageTest` 覆盖优化、EXIF/GPS、透明白底、原样字节、解码回退及读取/取消清理；`MediaFlowTest.chooserAlwaysWrapsGetContentAndParsesMultipleOrSingleUris` 检查 Intent，`photoDefaultToggleProgressAndBatchSummaryAcrossThemes` 检查设置默认、开关、进度及部分失败汇总；`BackupRoundTripTest` 增加照片偏好往返。仪器测试仅编译，尚未运行；UI 方法需在设备上用 `looks=all` + `visual=true` 运行并查看 `files/verification/media-import/` 截图。本轮不启动模拟器、不运行 connected 测试。2026-11-05 补充 `MediaFlowTest.recordDetailAddsFirstReceiptsWithGlobalPhotoSetting`（详情页选图/拍照、全局两种保存方式、一版小票、入口消失及重复补加被拒），与 `MediaStorageTest`、`MediaFlowTest` 其余方法一起以 `looks=all visual=true` 在模拟器运行通过，截图 `media-import/*-record-upload.png` 已查看。

## 活动与分类预算（2026-12-27）

「生活」主卡仅显示未结束的活动。已结束的活动保留在折叠分组，已删除的历史注明原预算口径。详情展示最近三笔，更多流水从「查看全部」进入。仅在完整列出同一天的多笔本人付款时显示本人小计。朋友付款行显示本位币本人份额，原币整单金额在明细里。添加分摊人保留已选付款人，点「设为付款人」切换。金额和比例分别保留输入，按当前方式保存。关闭明细或修改时逐层返回。活动、预留和朋友付款表单仅在有未保存修改时询问是否放弃。

「记入本活动」指定这次的归属，保存后返回该活动。从活动移至回收站后也回到原活动。底栏按全局默认归属记账。选分类和输入金额时顶部可核对归属、修改付款日期。未来活动预付用当天，可选开始日。补记过往活动仍默认结束日，已结束活动仅可补记期间内的消费。已有的预付款及互请可保留原活动和原付款日期继续编辑。新增、改期或改入此活动仍须在期间内，手机与云端办理规则相同。

预留编辑和释放显示这笔预留的剩余金额，只列变化的年月。可在表单中直接选关联固定支出。关闭活动功能后预留只读，手机和云端办理均须先开启活动功能才能释放。

新建或编辑活动时，点「＋ 分类预算」可连续选择多个分类，点刚选的分类可取消选择。详情页还有独立的分类预算编辑器。选完进入额度填写，行按一级及其二级排序。未填或清空额度时保存会定位到字段，输入 0 会保留零额度，只有点 × 才移除。分类草稿和其他字段一起保存界面状态，已有的停用分类可继续编辑。桌面快捷方式或提醒中断编辑时，回到原账本的对应活动可继续填写。

合计按一级有金额就计一级，否则计其二级之和（0 也是已设置），父子同时添加显示包含关系。超出总预算用暖色提示，仍可保存。详情页复用 `BudgetLimitList` / `BudgetLimitRow`：点分类行进入对应金额框，添加入口直接展开选择面板；关闭活动功能后行保留为只读、不显示添加入口。杂志用编号/细线索引与合计算式，手账用勾选便签/胶带/波浪线，小物用托盘分组卡/标签/锯齿小票。

稳定 testTag：`activity-category-section`、`activity-category-add`、`activity-category-picker`、`activity-category-picker-close`、`activity-category-option-<categoryId>`、`activity-category-row-<categoryId>`、`activity-category-amount-<categoryId>`、`activity-category-remove-<categoryId>`、`activity-category-summary`、`activity-category-detail-add`；详情行沿用 `budget-category-<categoryId>`，列表沿用 `budget-category-list`。

验证：JVM `ActivityCategoryBudgetsTest.parentLimitIncludesChildrenOtherwiseChildrenAddUp`；仪器 `ActivityFlowTest#categoryBudgetsAddParentAndChildSaveOverTotalAndRemove` 覆盖父子添加、超额保存、清空金额阻止提交、零额度、显式移除、详情聚焦/展开与只读状态。沿用 `testLooks` / `shot`，传 `looks=all` + `visual=true` 输出 `files/phase-b-p11/<theme>-<language>-category-{empty,picker,editor,detail}.png`（三主题 × 中日文）。

2026-11-07 验收：JVM 全量 157 项通过（1 项本地 CSV 样本测试既有跳过）；模拟器以 S24 Ultra 尺寸（1080×2340/density 450）运行新方法 `looks=all visual=true` 通过，三主题×中日文 24 张截图已查看；`ActivityFlowTest`（3 项）、`ActivityManagementStorageTest` 与 `ActivityTreatTest`（共 8 项）默认参数回归通过。

设备上的验证入口（先安装本次 debug 应用与 androidTest APK）：

```sh
adb shell am instrument -w -e class 'com.yohaku.expensetracker.ActivityFlowTest#categoryBudgetsAddParentAndChildSaveOverTotalAndRemove' -e looks all -e visual true com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
```

截图在 `/sdcard/Android/data/com.yohaku.expensetracker.dev/files/phase-b-p11/`。

云端办理检查：`activity.save` 的 `categoryBudgets` 仍是完整替换，继续使用 `ActivityInput`→`previewActivity`→`commitActivity`；`activity.end` 保留原分类额度，命令效果视图继续显示 `activityBudget` 金额变化。未修改数据库、仓库层、命令协议或月预算页。

## 周期列表、分类预算与金额算式（2026-11-13）

- 周期当前月显示今天/预留合并卡及“先处理、7天内、本月稍后”；已处理默认折叠，再点行展开详情。非当前月按日期展示待确认。更多菜单锚定在「⋯」上，包含关联已有支出、本期不付、编辑固定支出及必要时的确认付款。规则区仍在末尾。
- 月分类预算按父子成组，子分类标准两列、窄屏/大字/长名一列；无预算整组在底部，小物无子分类预算盒子可并排。分析页下钻与管理页编辑共用结构。
- 支出/收入主金额支持四则算式和光标插入，`=`或保存时结算。主框始终是原币价格，算式按原币结算。账户与原币同币种时隐藏手动汇率入口，固定增量按钮移除；其他金额输入不变。
- 本轮新增`AmountExpressionTest`；`ThemeControlsTest`检查插入位置、焦点、结果和错误；`DraftEditingFlowTest`检查无效算式不保存及算式编辑原记录；周期流程测试使用`RecurringTestActions`打开菜单/已处理/详情。`SetupPresentationTest`停止比较已被改版替换的金额区域及后续旧top基准，保留适用摘要/备注断言。
- 验证按顺序串行运行`./gradlew --max-workers=2 :app:testDebugUnitTest`和`./gradlew --max-workers=2 :app:assembleDebug :app:assembleDebugAndroidTest`，最后`./gradlew --stop`。只读用户缓存环境按本文现有`.gradle-home`/`GRADLE_RO_DEP_CACHE`方式运行；本轮不启动模拟器或执行仪器测试。
- 待用户验证：三主题中日文、S24布局和320dp/fontScale1.3，父子预算/无预算混排与长名称，过期/今天/7天边界及处理后折叠，金额键盘保持、光标/选区、跨币种算式、进程恢复。视觉验收尚未执行，不沿用旧截图作新版通过证据。

## 固定支出一键确认与记账模板（2026-11-01 源码更新）

- 周期规则可固定商户、备注和信用卡付款方式（一次付/ボーナス/分期+期数/リボ/按卡规则；「指定月一次付」需逐笔填付款月与费用，不能放进规则或模板）。新建规则（以及换到另一张信用卡）时付款方式默认一次付，仍可改选「沿用最近一次付款方式」（沿用该卡最近一次的选择）；换到非信用卡账户会清掉付款方式。新建规则的「金额为预计」默认关闭，金额留空时仍按预计保存。
- 固定支出页「确认付款」打开确认预览：金额大字、安排日期、状态，下面是账户/付款方式/分类/商户/备注和余额、预算的变化。「确认记账」直接写账，日期用安排日期（不是今天），完成该待办、解除预留并留在周期页；负余额先确认；资料在预览后变化会重算并提示。金额未定或预计时可在预览里改金额；外币缺本位币金额等情况提示「修改后再记」，进入完整表单（同样预填安排日期与规则内容）。一键确认不动现有记账草稿。三主题分别是杂志标题数字、手账红印章和下划线、小物票根。
- 记账模板（支出/收入，不含转账）：分类、账户、信用卡付款方式、商户、备注、活动及可选固定金额。首页「常用的一笔」点模板 → 打开预填表单、焦点在金额，填金额保存；不改动离开不提示未保存。模板商户算手填，不被当前位置覆盖。新建收支表单底部「存为模板」；设置→记账→模板：点行编辑，拖动排序，删除在编辑弹层底部。三主题模板入口分别是编号索引、纸胶带标签、彩色小物卡片。
- 引用处理：分类合并时模板跟着迁移；账户停用、分类归档、活动删除或活动模式关闭时，模板保留但标为不可用，首页不显示，管理页说明原因；被模板引用的账户/分类不能直接删除（删除确认页显示引用数）；删除活动会清空模板的活动归属。

Room 33→34：`recurrences` 增加 `merchant`/`note`（NOT NULL DEFAULT ''）、`merchantId`/`cardPaymentChoice`/`cardPaymentPeriods`（可空）；新表 `entry_templates`。完整备份仍是数据库归档，旧备份按同一迁移升级。

必要验证：`EntryPresetsTest`（预览草稿、模板草稿/校验/失效、分类合并迁移）；`BudgetRecurrenceFlowTest.oneTapConfirmationPreservesDraftAndTemplatesOpenAtAmount`（一键确认、资料变化重算、草稿保留、模板聚焦与记账，截图 `phase-b-p10/*-recurring-one-tap`、`*-home-templates`、`*-template-*`）；旧确认流程的测试改走「修改后再记」；`DatabaseUpgradeTest` 覆盖33→34。

## 小票扫描依赖与运行

当前源码的扫描阶段 1–6 已完成，待阶段 7 用户真机验收；文首 `artifacts/` 链接是既有交付包，本次构建不覆盖它们。新构建输出为 `app/build/outputs/apk/release/app-release.apk`。正式包仅 arm64-v8a，debug 保留全部架构供 x86_64 模拟器测试。

- debug：`onnxruntime-android:1.29.0`；release：`onnxruntime-android-qnn:1.29.0` + QNN runtime 2.42.0，保留全部 QNN 运行库。共用 OpenCV 5.0.0、CameraX 1.6.2。三份浮点 ONNX（约 66.4 MiB）直接随 assets 分发，不在线下载，ONNX 不压缩；JNI 使用 `useLegacyPackaging=true`，Manifest 声明可选 `libcdsprpc.so` / `libOpenCL.so`。相机声明 `CAMERA` 权限，camera/autofocus feature 为 required=false，无相机设备可安装。
- 正式 APK 实测：249,991,090 字节（249.99 MB / 238.41 MiB）（2026-11-10，阶段 6，`:app:assembleRelease`，包含新增许可）；扫描加入前约 89.5 MB。此为 2026-11-10 的 0.5.0/code5 源码构建测量。
- 预览 encoder：HTP FP16 → GPU → CPU；拍照 encoder/SyntheticDoc：GPU → CPU；decoder 固定 CPU。HTP 只用于预览，不用于精确输出。CPU 六线程，无 XNNPACK。
- 启动提交 WorkManager 唯一 `receipt-scanner-model-warmup`（KEEP、非 expedited、延迟 15 秒、电量不低、后台优先级）；仅对缺失/失效的 HTP encoder、GPU encoder/SyntheticDoc context 串行预热，不加载 decoder。前台不等待编译，GPU 缓存也未就绪时可用 CPU，预热完成后下一次预览可尝试 HTP。
- 模型校验 SHA256/长度后复制到 `filesDir/receipt-scanner/models/`；context 在 `noBackupFilesDir/receipt-scanner/contexts/`，每模型/EP 独立。键含模型 SHA256、ORT/QNN 版本、`Build.FINGERPRINT`、ABI、EP、HTP 配置、固定提示维度及实现版本；外部二进制与 context 一起管理，最后原子发布 `ready.json`。旧键/残缺缓存删除重建，加载/运行失败记录日志、删除缓存、安排预热并降级。模型与缓存不进入完整备份，两个扫描偏好进入备份。

### 第三方许可与模型来源

沿用字体/Tabler 的处理方式：许可原文随 APK 打包到 `assets/licenses/`，由本文列出索引；当前应用没有独立的许可/致谢页面或运行时许可清单。以下六份文件保留用户提供的原始字节；CameraX/AndroidX 延续既有依赖许可处理，不另加条目。

| 组件与来源 | 随包许可原文 |
|---|---|
| EdgeSAM 3× encoder/decoder，官方发布 ONNX，沿用 ReceiptScanEval 已验证副本 | [NTU S-Lab License 1.0](app/src/main/assets/licenses/EdgeSAM-S-Lab-License.txt)，**仅非商用**；用户已确认本应用不商用 |
| SyntheticDoc 31×45，ReceiptScanEval 的 `original_31x45.ckpt` 经 `eval/syntheticdoc.py` 导出 backward map（opset 17） | [MIT](app/src/main/assets/licenses/SyntheticDoc-MIT.txt) |
| ONNX Runtime 1.29.0 | [MIT](app/src/main/assets/licenses/ONNXRuntime-MIT.txt) |
| OpenCV 5.0.0 | [Apache-2.0](app/src/main/assets/licenses/OpenCV-Apache-2.0.txt) |
| QNN runtime 2.42.0 | [Qualcomm AI Stack License](app/src/main/assets/licenses/QNN-Runtime-LICENSE.txt)（按原 PDF 栏序提取）及 [原样 NOTICE](app/src/main/assets/licenses/QNN-Runtime-NOTICE.txt) |

模型下载来源、SHA256 和合成测试数据再生成方法见 [扫描工具 README](tools/receipt-scanner/README.md#模型位置与来源)。许可文件以组件名前缀区分，`assets/licenses/` 与依赖 JAR 的 `META-INF` 资源路径不同；保留既有 Gradle packaging 配置，不为新增许可添加 exclude/pickFirst。阶段 6 的 debug/release 构建均通过，六份许可与提供的原文及 APK 内文件逐字节一致，APK 内无重复条目。

### 小票扫描验证

以下命令在 `android/` 下运行，Gradle 串行，不能同时开多个 Gradle 进程。日常只跑相关 JVM 与默认仪器数据/流程，UI 修改才加 `looks=all`、`visual=true` 并查看截图；完整外观矩阵、系统/性能专项遵循本文原有门控。阶段 6 仅文档/许可收尾，不启动模拟器；本节设备命令供后续复验使用。

| 类（省略 `com.yohaku.expensetracker.`） | 目的 |
|---|---|
| JVM `receipt.scan.ScannerNumericsTest`、`receipt.scan.ScanContourEditorTest`、`receipt.scan.ScanOrientationTest`、`ui.features.scan.ScanCapturePolicyTest`、`ui.features.scan.ScanFrameFailuresTest`、`ui.features.scan.ScanOutlineTrackerTest` | 数值金标准、±45° 纠斜、轮廓/坐标/文件交接、平滑/提示/自动拍摄、异常帧恢复与日志节流、轮廓追踪和淡入淡出 |
| JVM `PhotoStorageTest`、`data.repository.CommandScanPreferencesTest`、`data.command.CommandCapabilitiesTest` | 旧备份默认、偏好原子应用/撤销、能力/schema 一致性 |
| 仪器 `receipt.scan.ReceiptScannerTest` | 合成图完整引擎、宽短裁图方向与上下标记、几何不足、CPU 回退、EXIF、Python 金标准 |
| 仪器 `ScanCameraFlowTest`、`ScanReviewFlowTest`、`MediaFlowTest` | 倍率选择与恢复、2× 控件和轮廓截图、静态相机连续异常帧恢复、几何不足进入/保留调整、解码错误、确认/恢复、原目标入库及原位置替换、写入失败保留照片、重试成功清理、入库期间重建不重复导入、云端续办失败重试；也包含视觉方法 |
| 仪器 `BackupRoundTripTest`、`CommandWorkflowExecutionTest` 指定方法 | 扫描偏好备份、命令执行/撤销/冲突/中断恢复 |

```sh
GRADLE_USER_HOME=$PWD/.gradle-home GRADLE_RO_DEP_CACHE=$HOME/.gradle/caches \
  ./gradlew --offline --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process \
  :app:testDebugUnitTest \
  --tests 'com.yohaku.expensetracker.receipt.scan.*' \
  --tests 'com.yohaku.expensetracker.ui.features.scan.*' \
  --tests 'com.yohaku.expensetracker.PhotoStorageTest' \
  --tests 'com.yohaku.expensetracker.data.repository.CommandScanPreferencesTest' \
  --tests 'com.yohaku.expensetracker.data.command.CommandCapabilitiesTest'

# 默认流程；不启用 system/perf，不代表真实相机或 QNN 验收。
GRADLE_USER_HOME=$PWD/.gradle-home GRADLE_RO_DEP_CACHE=$HOME/.gradle/caches \
  ./gradlew --offline --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process \
  :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.receipt.scan.ReceiptScannerTest,com.yohaku.expensetracker.ScanCameraFlowTest,com.yohaku.expensetracker.ScanReviewFlowTest,com.yohaku.expensetracker.MediaFlowTest,com.yohaku.expensetracker.BackupRoundTripTest,com.yohaku.expensetracker.CommandWorkflowExecutionTest#allPreferencesSwitchAfterCommitAndRestoreWithConflict,com.yohaku.expensetracker.CommandWorkflowExecutionTest#interruptedPreferenceWriteResumesWithoutOverwritingLaterUserChange
```

能力产物只有在命令定义修改时通过 `CommandCapabilitiesTest` 加 `-Dyohaku.updateCapabilities=true` 生成；日常核验不加。阶段 6 未修改命令定义/schema/capabilities。

视觉截图先串行构建、安装两个 APK，再用 `am instrument`，避免 `connectedDebugAndroidTest` 结束卸载应用后丢失私有截图。设备需已启动；本阶段不执行这些设备命令：

```sh
GRADLE_USER_HOME=$PWD/.gradle-home GRADLE_RO_DEP_CACHE=$HOME/.gradle/caches \
  ./gradlew --offline --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process \
  :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# S24 Ultra：约 384×832dp。
adb shell wm size 1080x2340
adb shell wm density 450
adb shell settings put system font_scale 1.0
adb shell am instrument -w \
  -e class com.yohaku.expensetracker.ScanCameraFlowTest,com.yohaku.expensetracker.ScanReviewFlowTest,com.yohaku.expensetracker.MediaFlowTest#receiptProcessingActionsAcrossLooks \
  -e looks all -e visual true -e captureSuffix -s24 \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner

# 320dp 窄屏 / fontScale 1.3，用相同测试检查开关换行和确认/调整操作可达。
adb shell wm size 960x2078
adb shell wm density 480
adb shell settings put system font_scale 1.3
adb shell am instrument -w \
  -e class com.yohaku.expensetracker.ScanCameraFlowTest,com.yohaku.expensetracker.ScanReviewFlowTest,com.yohaku.expensetracker.MediaFlowTest#receiptProcessingActionsAcrossLooks \
  -e looks all -e visual true -e captureSuffix -narrow \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner

# 导出后查看；包含本次 S24/窄屏目录及图片条文件。
mkdir -p /tmp/yohaku-receipt-scanner
adb exec-out run-as com.yohaku.expensetracker.dev tar -C files/verification -cf - receipt-camera-s24 receipt-review-s24 receipt-camera-narrow receipt-review-narrow receipt-media | tar -xf - -C /tmp/yohaku-receipt-scanner

# 恢复专用模拟器原配置（390dp，原稿几何断言仅在此标准配置生效）。
adb shell wm size 1170x2532
adb shell wm density 480
adb shell settings put system font_scale 1.0
```

`captureSuffix` 是原样追加的字符串（建议带 `-`），相机/确认页追加到**目录名**，图片条追加到**文件名**，不能按同一规则找图：

- `files/verification/receipt-camera{captureSuffix}/{theme}-{language}-{state}.png`：取景、点击对焦（`focus`）、提示、进度及权限/无相机状态。
- `files/verification/receipt-review{captureSuffix}/{theme}-{language}-{state}.png`：结果、调整/放大镜、未检测到、处理中、处理失败。
- `files/verification/receipt-media/{theme}-{language}-actions{captureSuffix}.png`：处理、删除、排序入口。

相机核心视觉方法为 `staticReceiptShowsContourHintsAndAutomaticProgressAcrossLooks` 和 `permissionDenialPermanentDenialAndNoCameraShowActionableUi`；确认页为 `reviewAdjustmentMagnifierAndNoDetectionAcrossLooks` 和 `processingAndFailurePresentationAcrossLooks`。模拟器走 CPU，静态帧与权限注入不替代阶段 7 的 CameraX、传感器、QNN/HTP 缓存和真机小票验收。

## 商户同步、合并与紧凑目录

行为、测试命令与完整验证记录统一见本文 [商户改造最终验收](#商户改造最终验收2026-11-10)。

## 记账位置与地图选点（2026-11-19 源码更新）

- 账本开启定位时，今天新建的支出若非空商户名称在保存解析后仍未正式关联，保存时把那次定位（坐标、精度）存在这笔记录上；不自动建商户。已关联商户、补录或编辑旧记录时都不会新增这样的临时位置。改日期离开今天会丢掉暂存的定位；只打开记账页不输入，离开不提示未保存。
- 今天新记支出时，若当前位置没有匹配地点，输入完整名称关联或选中既有商户后，可勾选「把这里记为该商户的地点」，填写地点名称。保存支出时会一并创建半径 100 米的商户地点。
- 商户页从原名创建/归入、改名吸收或合并时，确认页显示相关临时位置；同一最终商户下100米内聚合，显示次数，默认名「YYYY-MM-DD 记账处」、半径100米，可明确放弃、改名或地图调整。关联与保留地点同事务写入，仅清除已明确处理的位置；云端等未处理的位置继续留在商户资料中待整理。
- 地点编辑改为地图选点：MapLibre Android 13.7.1（OpenGL 版）+ OpenFreeMap Liberty 底图，不用密钥；请求带 `Yohaku/<版本> (Android; com.yohaku.expensetracker)` 标识，保留 OSM/OpenFreeMap 署名（ⓘ）。地图中央固定图钉（没有坐标时为空心），圈出匹配半径，半径用滑杆或数字调整；「回到当前位置」不依赖地图。新地点打开时先定位当前位置，失败则显示日本全境。地图需要网络，加载失败时可点「重新加载地图」。默认地图中心不写入地点。新地点可只保存名称，编辑已有的无坐标地点时不自动定位；拖动地图或选择当前位置后才保存坐标。
- 三主题各自重绘底图颜色（地名/店名只显示当地写法，隐藏道路编号）：杂志是灰绿印刷底图、细线十字和方块图钉；手账是米色纸、胶带、红色虚线圈和红叉；小物是圆角窗口、柔和彩色和水滴图钉。
- 正式包只打 arm64-v8a，debug 保留全部架构；扫描依赖、正式包体积及预热说明见 [小票扫描依赖与运行](#小票扫描依赖与运行)。

Room 34→35：新表 `event_places`（bookId,eventId 主键，外键 events 级联删除），随完整备份迁移；永久清理记录时一并删除。

必要验证：`MerchantLocationTest`（写入条件、100米合并）；`LocationEntryFlowTest.newMerchantKeepsCapturedLocationUntilSavedFromOriginalName`（假定位→新商户名→原名存商户→地点带入、位置清空、失败回滚，截图 `phase-e-location-entry/recorded-place`）；`MerchantFlowTest`（地图选点、真实拖动移动中心，截图 `phase-b-p12-merchants/*-place-picker`）；`DatabaseUpgradeTest` 覆盖33/34→35。

## 从其他记账软件迁入 CSV

设置→数据→CSV 导入。它在用户明确确认后生成正式收支，参与分析、预算和日历；与银行流水核对（仅保存独立核对资料）完全独立。支持 BOM、严格 UTF-8 / Shift_JIS / GBK 回退与手动编码、逗号/制表符/分号、引号内换行、可选表头、通用列对应、类型/正负/全部支出规则及分类对应。收入中的「退款」作为普通收入，不建立退款关联。

须选择本位币账户，可沿用新建账户流程。期初日之前的记录标为已包含期初、无 posting、不改变余额；当天起的记录正常影响余额。预览分别列出两部分的收支笔数/金额，问题行须修改日期/金额或明确跳过；控制字符清除。文件内部相同行保留，已有正式账目的同日/同收支/同币种金额/同备注/商户候选默认跳过，可逐行改为迁入；相同 SHA 文件有明显提示。

一次 Room 事务保存整批、新分类、完整 event/settlement/posting/首个 revision 及对应设置。历史批次可查看记录、撤销整批到回收站，30 天内整组恢复；原始 CSV 不持久保存，只记文件名/SHA/批次统计。列、日期、收支、分类、账户等对应按账本+表头签名保存，并纳入完整备份。无多币种、转账或退款关联导入。

`CsvParserTest` 覆盖通用解析；`YOHAKU_CSV_SAMPLE` 环境变量可指定仅本地读取的样本，默认不读取私人文件。`CsvImportRoundTripTest` 使用虚构 CSV 验证导入→撤销→恢复；传 `csvVisual=true` 可额外输出三主题中日文截图至应用外部目录 `csv-visual/`。29→30 验证见 `DatabaseUpgradeTest.version29AddsCsvTablesAndKeepsExistingLedger`。本轮已在原本运行的设备上通过这两项仪器验证，并检查320dp、字体1.3下三主题×中日文页面与确认弹层；未启动模拟器。真实样本仅在主机上做 JVM 解析统计，未放入设备或测试资源。

## 信用卡付款与额度

- 「额度与恢复」→ 编辑额度条件 → 按付款日恢复，可设置 N 个自然日（默认0），付款日后第 N 天预计恢复；实际恢复记录优先。
- 一次付规则可选两段不重叠的奖金月利用期间及付款月日，随版本保存。记账选择「奖金月一次付」自动计算，缺设置或期间不匹配会提示补齐；「指定月一次付」按年选月，不早于正常付款月份，按该月规则还款日支付。手续费未知留空、免费填 0，已知费用加入单期。原预测的手续费未知时，账单确认后也不能用预测本金核验实际合计，原预测的费用和合计不参与连续偏差提示。两者仍是 SINGLE/CARD_ENTRY，不新增金融模式。
- 「调整付款方案」选择一次付后，可按规则下一期、ボーナス或指定月生成首次付款日。
- 月账单 → 更多 → 付款日 → 「批量转为循环还款（リボ）」：选择未付款且未逾期的一次付账单（包括已确认），填写不超过所选本金的转换金额，按消费日和创建顺序分配，最后一笔可部分转入既有リボ池。原费用和未转本金保留原日；办理费沿用并池条件，只计一次，未确认费用不能提交。无池时进入既有建池表单。
- 批次在一个事务内保存；从管理 → 办理与版本历史 → 指定批次撤销，循环计划历史也可进入。保存前后快照与同一 `undoGroupId` 保留于现有安排输入/计划历史；后续付款或安排已变化时不能直接撤销。退款归属沿用安排重核，不另建账务机制。

Room 32→33 新增 `credit_limit_configs.recoveryDelayDays INTEGER NOT NULL DEFAULT 0`、`events.cardPaymentMonth TEXT`、`events.cardPaymentFeeMinor INTEGER`（后两项默认NULL）。奖金月付款规则和批次追溯保存在现有版本JSON中。完整备份仍为原数据库归档，`BACKUP_SCHEMA_VERSION` 跟随33，旧备份通过相同迁移升级；旧记录不会被设成新的付款方式。

必要验证：`CreditCardOptionsTest`（日期、费用、额度恢复和分配守恒），`CreditCardOptionsStorageTest`（单期保存、已确认部分转换、事务回滚/整组撤销），`DatabaseUpgradeTest.version32KeepsLimitRecoveryOnPaymentDay`（老配置延迟0）。批次历史与撤销交互由 `FinancialBatchRevolvingFlowTest` 覆盖；`CreditLimitFlowTest` 覆盖三种额度关系及平台观测预览，显示投影由 `FinancialDisplayFactsTest` 覆盖。

## 分类图标

分类编辑页新增「分类图标」：新建时按名称自动推荐，并列出其他推荐；手动选过后改名不再覆盖。「更换」打开选择弹层：分组 Tab（有名称推荐时多一个「★ 推荐」）、中/日/英文搜索、顶部预览，二级分类可改回沿用一级。Tab 栏和「使用这个图标」在弹层滚动时分别吸顶、吸底。图标显示于记账选分类、分类管理（子分类一行一项，行尾为常用 ★）、全部流水、分类预算与小物主题的分析分类卡片；徽记由 `CategoryIconBadge` 按主题绘制。

Room 31→32 为分类新增可空 `icon`（Tabler id），并按名称回填。一级使用首个推荐；二级只有推荐与父级回填值不同时保存。显示解析依次使用有效的自身图标、父级图标、`category`。完整备份包含此字段，旧备份恢复走同一迁移。

精选目录为 Tabler Icons 3.49.0 outline 的 450 个图标、10 组；MIT 原文见 `app/src/main/assets/licenses/Tabler-Icons-MIT.txt`。从仓库根目录重新生成 JS 与 Kotlin：

```sh
python3 -I android/tools/build-category-icons.py <tabler-package-dir> design/category-icon-catalog.js --kotlin android/app/src/main/java/com/yohaku/expensetracker/domain/category/CategoryIconCatalog.kt
```

Kotlin 每组存为独立字符串常量并懒解析，提供 `categoryIconGroups`、`categoryIconOf(id)` 与 `categoryIconGroupOf(iconId)`。推荐、搜索及继承解析见 `domain/category/CategoryIcons.kt`。`saveCategory` 的末尾参数 `CategoryIconChoice.Auto` 在新建时自动推荐、编辑时保留；`Set(id)` 指定图标，`Set(null)` 清空自有图标。CSV 新建分类沿用 Auto。

## 完整备份 / 恢复

以下为当时的源码及开发包交付记录。

设置→数据→备份；新手机也可在首次设置直接恢复。SAF 创建 `yohaku-backup-YYYYMMDD-HHmm.yohaku`（ZIP），包含 `manifest.json`（`yohaku.backup` v1、应用/schema 版本、创建时间、账本记录数、附件统计及每个载荷的路径/大小/SHA-256）、一致性快照 `database/yohaku.db`、全部 `attachments/`、用户设置 `preferences.json`。

包含全库、草稿/回收站、已保存的附件、提醒设置/投递去重状态、自动汇率/缓存、定位开关、照片保存方式与账本选择。排除云端上传暂存、设备绑定凭证和系统调度/权限；本机云端凭证不变。恢复完整校验并在暂存副本迁移后显示摘要，确认才整份替换；当前数据不会保留，可先自行导出，不自动备份。恢复弹层内导出失败会显示原因，未完成导出时须重新导出成功或明确跳过，才可确认替换。替换失败回滚，成功重启进程并重建提醒。设置的备份行显示本机成功导出的最新快照日期。云端方案重试导出较早的快照或恢复旧备份，都不会让日期回退。系统云备份仍关闭；无密码/加密、同步、定期提醒或单账本合并，CSV 迁入使用独立的正式记账流程。详见[格式与执行步骤](../docs/implementation-spec.md#34-手动完整备份--恢复formatversion1)。

验证：`BackupArchiveTest` 覆盖清单/未来版本、路径穿越、大小/SHA 与中途替换失败回滚；`BackupRoundTripTest` 在独立文件目录做全库/附件/设置往返；`BackupVisualTest` 生成三主题×中日文原生页面/确认弹层截图至应用外部文件目录 `backup-visual/`。本轮未连接设备且不启动模拟器，仪器测试运行、截图目视及实际 SAF/跨进程重启仍待设备验收。

## 常用入口

- 设置→记账→账本→「⋯」→归档与整本回收。归档保留未完提醒；回收取消相应通知，30天内恢复原ID/归档状态。没有正常账本时仍能查看保留资料。回收站不是备份，永久删除/清空不可撤销。
- 账户详情→账户状态与停用。停用保留历史与债务处理；有记录、计划、核对、预留或草稿引用时不能删除。
- 分类编辑页直接改归属，底部有「归档」和「删除」。归档立即执行并可在提示条撤销；移动会改变预算数字时先看变化；没有可移入的分类时说明原因，并提供新建分类或改为归档；删除有引用的分类须选择移到哪里，确认页写明不可撤销。一级和二级分类都可归档：归档后不出现在记账、预算、常用及 CSV 对应等选择中，记录、预算与周期安排保留；归档一级连同子分类一起收起，子分类各自的归档状态不变。分类管理页每个用途末尾有「已归档」折叠区（杂志索引行/手账信封/小物抽屉），列出归档的一级组和仍在使用的一级下单独归档的二级，可直接「取消归档」或点开管理。数据沿用 `categories.active`（false 即已归档），无迁移。
- 合并删除需选择同用途目标和预算处理方式。确认页列出记录的去向、历史月份和活动预算影响，以及将永久删除的子分类数量（含已归档数量）。原记录 ID 和金额不变。
- 活动详情→「⋯」→删除活动。列出跨月回归日常后的预算，保留记录/资金/文件及原互请历史；停止该活动安排并释放未用预留。结束活动保留期间内的周期待办及历史，关联规则只在活动期间生成实例，「⋯」→结束活动的确认页列出释放的预留、仅限活动期间生效的规则和撤下的待付，并写明不能重新开启。活动预留可指定启用的资金账户，同币种金额须一致，跨月调整分别显示两个月的预算影响。
- 原记录→移至回收站。原消费与本次关联退款、转账两端按组处理；以前独立删除的退款不混入。恢复旧人工核对后须重新确认；信用卡消费未确认、未到期且未还款的本地预测随记录停用，恢复时按当前规则重新生成；独立合同、确认账单和实际还款不因清理来源消费而抹去。
- 设置→记账→商户与地点，或分析的商户模块标题。地点在地图上选（拖动地图，图钉固定在中央）并确认保存；记账页主动启用定位，拒绝/系统关闭仍可手填商户。
- 设置→提醒与汇率→提醒。开启提醒时请求权限；系统不允许时可进入系统通知设置。
- 重要事项「待还款」和 REPAYMENT 提醒按债务账户 + 原扣款日（scheduledDate）+ 付款账户 + 币种合并所有 BILL（含贷款）。每组显示待清偿合计、仍需备款合计（任一未知则合计未知）、去重问题，分别列出非零的已确认和预测笔数，点击打开对应扣款，需重算的预测先打开重算。提醒金额使用仍需备款合计，已无需备款的成员不再计入提醒，账户字段为债务账户，单笔显示账单名称，多笔按账本语言显示「N笔账单／請求N件」。组 key 为 `<sourceId>:<scheduledDate>:<accountId或none>:<currency>`，UI tag 前缀为 `important-payment-bill:`，提醒 key 前缀为 `repayment:`；旧逐条提醒 key 不迁移，升级后某组可能再提醒一次。未完成的固定支出与 RECURRING 提醒不变。`importantPayments`、现金时间线及云端 `cashForecast` 仍逐条保留账单。

30天到期资格严格按时间判定；物理清理由启动及每日唯一WorkManager任务执行，后台可能延后。原文件仍被其他记录引用时保留。

## 云端分析交接

小票识别和流水转换只走云端，应用内没有本地导出或手动选文件导入。契约与限制见[交接包](../docs/android-cloud-handoff-package/)、[正式格式](../docs/formats/README.md)和[落地规格3.2](../docs/implementation-spec.md)。

1. 网站登录→设备连接→生成配置。设置→资料→云端→连接（选配置文件，或展开「手动填写」粘贴），核对站点后保存，自动测试`GET /api/v1/types`。
2. 小票工作台选未整理小票→上传所选小票；流水核对、账户或批次中的上传入口直接打开选图弹层，保留目标账户和账期。通用上传可选银行、信用卡或贷款。提交后在发起页查看状态，点「查看任务」定位到云端页中的任务。账期卡显示能定位到该期的流水任务，可直接领取并预览；跨期资料在账户下列出范围，只有账户的旧任务也在此显示。已归档任务只在云端页「已完成」中展示；上传弹层将可领结果置顶，随后是选文件区、账户和本期进行中的任务。通用上传可从「更多选项」更换账户并保留已选文件。未连接原站点时可就地连接。云端页保留完整任务列表和对应账期入口。已连接时可从「让云端帮我记账」提交办理方案需求，或从「分析文件」提交通用任务。没有连接时连接卡在最上面。尚未连接且本账本没有任务、方案或月评记录时，不显示历史入口。资料先复制到内部目录，再由WorkManager串行上传、提交。
3. 云端页先列待处理任务，默认显示前三项，首项用大卡，其余提供行内操作。点剩余项数可展开全部。跳转到排在三项以后的任务时自动展开列表。新建入口下方是进行中和已完成任务。App 在前台时，等待结果、待补资料或 `ready` 但没有匹配当前输入版本的有效结果时，每 30 秒刷新一次。已有有效结果的任务（含已导入）每 5 分钟刷新一次，以便发现网页重做的结果。刷新不限于云端页（`RefreshCloudTasks` 挂在 `NativeApp`）。展开任务可查看请求日期、已导入的范围、账期入口和历次结果。放弃任务前会说明后果。任务详情接口明确报告任务不存在时才暂停并保留已知结果，可刷新状态、重新办理或确认后删除。网关等来源不明的 404 保留原状态。已完成任务默认折叠。已连接时点站点名查看连接设置。月度评语页也可直接发起连接。版本、回执和 SHA 只在出错时出现。回执发送失败后点「重试」，立即重新调度全部可发送的回执。若网站确认任务不存在，则暂停发送该任务的回执，直到任务恢复。当前结果的回执冲突只提供「刷新结果」。两者都不会重复导入账目。待补资料可补充文件；结果可领取时下载核验后进入预览：流水检查账户/日期语义/覆盖/币种/汇总/疑点后确认导入，再逐笔匹配或明确差异；商品明细整体预览后回填，旧修订/已有明细须确认替换，新增小票图片仍待整理。本机商品编辑可核对当前图片并更新来源，逐行勾选来源图；保存会校验商品文档、小票和记账修订。保存后才发送imported回执。
4. 解除连接只删除本机凭证，任务与导入记录保留。没有推送、扫码绑定或后台同步。

流水 v1 任务以 `context.statement_output=period-evidence-v1` 声明支持账期证据。原 JSON 保存到批次，包括整期／单期范围、暂定／确定／原件未说明、往期组成、带符号余额及原件页行。无声明的旧任务只接收交易；需要保留整期或组成覆盖时须升级后重建任务。旧批次内容指纹兼容。补图领取会用完整合并结果更新任务指定的批次，并保留该批次 ID、未变化行的核对决定及未变化的组成关联。无目标时，同 ID 的新内容也更新原批次，不同 ID 的新内容独立归档，相同内容仍识别为已归档。字段和三个样例见[格式说明](../docs/formats/README.md#银行信用卡转换)。

本地联调（仅可调试包允许`http://10.0.2.2`）：

```sh
python3 tools/cloud_mock_server.py --config /tmp/yohaku-mock-config.json   # 输出可导入的连接配置
curl http://127.0.0.1:8787/admin/tasks                                     # 查看任务
curl -X POST -H 'Content-Type: application/json' -d '{"status":"needs_info"}' http://127.0.0.1:8787/admin/tasks/<taskId>/status
curl -X POST --data-binary @result.json 'http://127.0.0.1:8787/admin/tasks/<taskId>/results?summary=...'   # 发布结果并置ready
```

### 金融账户全屏编辑与比较

计算规则（含试算）、共同月付款调整、批量转为循环还款、付款方案调整、借入/期初合同、实际还款、预测/手填计划、余额池及额度配置使用 `FinancialReviewLayout.kt` 的全屏流程。普通记录和规则为“填写 → 预览”，保存位于预览的固定操作区；真实办理为“填写 → 比较 → 记录已办理结果”，保留平台事实、办理时间和期限外受理。顶部及系统返回先退一步，填写页关闭回来源；输入使用 `FinancialDraftHost` / `financialField` 保留，恢复不带旧预览或平台勾选。还款、重核及新建预测事实刷新后返回填写并重新确认；新建预测的“平台当前已采用此安排”勾选不随草稿恢复。全屏流程只显示返回、任务标题、关闭和步骤，不重复应用账本/设置页头。切换账本或进入设置前先关闭流程，草稿自动保留，返回原账本后续办或明确放弃。第三步指示使用“记录结果 / 結果を記録”，按钮保留完整办理语义。批量转换草稿按账户与付款日隔离，建立循环计划后回到原选择。

杂志用编辑标题与编号步骤，手账用连续纸页与页码，小物用文件夹分隔签和底部工具托盘。借入填写页从滚动正文末尾进入预览，预览的确认操作区固定并避让键盘；试算采用紧凑期次表，金额与期后本金直接来自原计算结果，说明使用行内分区；账户、模式、月份、日期和简单确认继续使用主题菜单/短弹层。账本/设置入口保留在应用页面，全屏流程关闭后才可操作。

规则预览和云端办理显示生效日期与计算条件，版本、时区、默认参数版号和参数来源可在「历史版本」查看。规则不完整时，可从缺项返回修改，或点「先保存未完整规则」。规则首次建立显示关键条件；新版本从本次预览的同账户同模式上一版本显示前后差异，覆盖清空、删除及嵌套条件。原方案与新方案按付款日对照，同一天的扣款合计显示。金额、付款账户或金额构成有变化时，默认只列有变化的日期，可切换到全部日期并展开两侧完整依据。若没有变化，直接列出全部日期。无已列付款不代表全部债务为零，不完整范围和未知项明确保留。日期比较为同一紧凑表中的“日期｜原｜新｜差额”，差额符号在币种前（如 −¥6,600 / +¥3,400）；“—”表示该日无已列付款并配图例。两侧都有付款时，仅不同的付款账户、分配或本金/费用组成在该行下合为小注，相同信息不重复，新增/移除日期的逐笔信息留在完整依据。金额未变的账户/组成变化仍保留。规则值改空为“未填写 / 未入力”，键或嵌套段删除为“已移除 / 削除済み”；扣款账户、締め日和还款日沿用编辑器及缺项列表的同名字段。这些是 `FinancialDisplayFacts` 的只读展示投影，保存仍使用原计算结果与事务。云端使用每一步的前后快照与办理比较归档，保留逐项完整前后值，不新增金融对象跳转。

稳定标签：`finance-flow-{back|close|scroll|actions}`、`finance-change-summary`、`finance-rule-diff-{fieldKey}`、`finance-review-full-details`、`finance-comparison-changes-only`、`finance-comparison-row-{date}`、`finance-comparison-{before|after|delta}-{date}`。付款明细表固定左侧日期和期次，前后两表统一列宽并同步横向滚动。完整单侧表使用 `arrangement-table-{before|after|history|trial}`，日期单元格使用 `arrangement-cell-{before|after}-{date}-{index}-date`，同日序号从 0 开始。规则/借还/安排/预测/手填/余额池/额度/重核预览的返回使用 `finance-flow-back`，关闭填写使用 `finance-flow-close`，短弹层仍用 `sheet-close`。

相关测试：`FinancialDisplayFactsTest`、`FinancialRuleModesFlowTest`、`FinancialFlowTest`、`FinancialPoolPaymentFlowTest`、`FinancialPoolArrangementFlowTest`、`FinancialPoolMergeFlowTest`、`FinancialRepaymentFlowTest`、`FinancialDraftEditorsTest`、`FinancialDraftFlowTest#closedRuleDraftCanBeKeptResumedOrDiscardedAcrossBookSwitches`、`FinancialProductionOverviewTest` 与 `CommandFlowTest#financeCombinationPreviewAcrossLooks`。视觉验证使用 `looks=all visual=true`，键盘验证加 `realIme=true`。重核返回与补账单由 `FinancialReconciliationFlowTest`、`FinancialReconciliationChainFlowTest` 覆盖；手填未知范围由 `FinancialManualArrangementFlowTest` 覆盖；额度/池编辑由 `CreditLimitFlowTest`、`FinancialPoolFlowTest` 覆盖，云端数据流程由 `CommandFinanceExecutionTest` 覆盖。

预测计划、手填已知计划、余额池创建/编辑、额度配置及共享额度配置使用“填写 → 预览”，确认保存位于固定操作区。重核已办理安排是核对现存义务的两步流程，预览保留事实勾选；不会再要求记录一次新的办理时间。返回预览上一步保留输入；补齐原账单、上一层重核后返回保留其他输入，更新已变化账单的金额和拆分。旧预览与事实勾选不持久恢复，提交遇到事实变化返回填写并要求重新审阅、重新勾选。

预测预览先扣除已清偿金额，按付款日汇总。未逾期的各期金额相同且每个付款日只有一期时，显示每期金额乘期数。其余情况显示下次待付和日期，跨多个付款日时另列未逾期合计。逾期待付单列。手填计划按已列账期展示金额与费用，另列保留或退出的账单。未知费用及追加费用待补保持未知。计划影响另列实际分配后的待付变化；逐期原/新值和计算依据从“查看完整依据 / すべての根拠を見る”展开。分段计息按日期、余额、年率和计费天数／全年天数对照，更多信息在「日期、还款与规则」里。核对的阻断问题、下一步、未知拆分及未排期本金始终可见，预览使用行内分区，不重复任务标题或嵌套大型审查面板。

保留账单的本金拆分未知时，预测/重算返回缺项并阻止保存，末期及已经到期的末期也不例外；不能拿规则预测本金替代实际未知本金或据此标为已完整排期。手填账单仍允许只录总额；补齐本金拆分后可重算，已有全额确认清偿的实际拆分也可供计算使用，原账单的未知字段不因此改写。云端 `financialPrediction.save` 复用同一校验并阻止整批执行。回归覆盖：JVM `ReconciledScheduleTest`、`PredictedScheduleTest`；仪器 `FinancialPredictionTest`、`CommandFinanceExecutionTest`（含原始事实保留及整批阻断）。

已办理计划重算以已保存条款为基础：办理手续费及所属期号不能借重算删改，费用变更须明确记录已办理调整；手机直接预览与重新生成日期、云端 `financialPrediction.save` 的 `candidates` 都沿用原办理费。候选生成与提交共用当前办理生效日，循环信用卡和循环贷款的计息区间不得早于该日；共用预测/重算计算层返回 `plan.accrualBeforeAgreement`，不静默裁剪日期。云端直接给 `terms` 同样受数据层费用约束。回归：JVM `ReconciledScheduleTest.revolvingInterestCannotStartBeforeTheCurrentAgreement`；仪器 `FinancialArrangementTest.retainedOverduePrincipalAndOriginalFeesStayOwedAndDeadlineExceptionsAreExplicit`、`CommandFinanceExecutionTest.arrangedPredictionRecalculationKeepsFeesAndRejectsPreAgreementInterest`、`FinancialPlanPagesTest.arrangedPredictionKeepsItsFeeAndRegeneratesFromTheEffectiveDate`。UI 用 `looks=all` + `visual=true` 检查日期与预览页面（截图 `phase-c-plans/*-arranged-prediction-*`）。

预测/手填/余额池计划范围、核对字段与额度配置差异共用 `FinancialDisplayFacts`，每一步仅使用该步 `objects.before/after`（含未变化的相关账单），不使用最终净影响或当前数据库替换中间基线。名称也取该步快照。云端顺序为变化摘要 → 风险/缺项/未知 → 比较及逐项完整前后值入口 → 整批事实确认；原计算和归档继续是保存依据，投影不回传业务输入。整批原子性、事实要求、冲突检测、撤销协议和不新增金融对象跳转的决定保持不变。

循环计划的已列范围包括本次生成账单和保留原账单，并按账单身份去重；保留账单与来源变动仍有独立完整依据入口。摘要中的账单合计不冒充实际待付。核对差异只显示适用字段，信用卡不显示不适用的贷款额度空项，空备注不伪装成未知金融事实。

稳定标签还包括 `finance-plan-scope-incomplete`、`reconciliation-unknown`、`finance-plan-impact-detail-{planId}`、`pool-retained-details`、`pool-source-details`、`reconciliation-prediction-details`、`reconciliation-pool-details`。账单金额确认、平台额度观测/恢复和简单选择仍走原主题短弹层。

### 金融账户还款录入

按[计划 5.3](../docs/plans/financial-account-ui-plan.md#53-还款简化的准确边界)实现就地还款和简化录入。账单按付款日汇总，紧凑行显示金额和简短状态；期次详情显示金额确认与独立付款状态。日期汇总可对当日全部未付账单记录还款，逐笔还款与已有付款查看位于详情。保存/关闭回到来源并保持月份和位置。总览还款入口位于近期付款附近，管理中的还款记录、合同还款及原账单金额核对入口保留。

还款表单先显示实际付款账户、金额和日期。「金额构成」默认折叠，可修改本息费、实收和付款端费用，或勾选平台明细。同币种付款端费用默认 0，实收留空时按完整的本息费合计推导。首页、日历、风险、重要事项、通知、账户与账期入口通过同一解析器选定本次扣款。逾期且没有付款记录时先核实是否已扣，选择“还没扣”保留原约定日。合同保留合同编号，批次复用已记扣款时注明余额不变，保存成功直接显示已匹配的原行，关闭编辑器保留列表位置，编辑已有付款返回后可继续同一份草稿。同币种切换付款账户保留实扣金额，跨币种重新核实折算凭据；未来预计扣款只能预览。预览先汇总付款账户余额、剩余本金与账单结清情况，逐笔分配可展开，可复用同日同额的原出账，另记需核实当前候选集合。

Room v52 和完整备份分别记录清偿来源 NONE、DERIVED、PLATFORM，清偿生效日与平台确认日独立。已知本息费可推导清偿；同一期的同币种实扣按债务账户、付款账户和约定扣款日归集。零息费部分付款立即减少本金，先保留逐笔归属。累计实扣覆盖整组后，可在一次预览中分配当前和先前付款的本金、利息与费用。原始出账只保留一份。信用卡期初以前的原件消费可以关联期初预测，或单独标为已含在期初欠款，账期清单同时列出原件整期应付与区间明细净额的差额。 跨币种需要债务币种组成及实际折算凭据。多付留作原付款的待查差额。平台确认恢复额度策略只认平台凭据。

升级或恢复旧库后，历史已确认记录保留平台来源；旧待确认记录保留现金和分配。债务账户的旧还款卡支持逐笔预览、批量应用确定的组成和补资料。通过编辑器保存原付款后，该笔即退出迁移卡，包括选择仅记录实扣或资料仍不足的情况。清偿不足不会生成逐笔确认待办。提醒只按仍需备款的金额发送，未知金额保留待核。

稳定标签：`statement-bill-{billId}`（账单行）、`statement-date-{date}`、`statement-repay-date-{date}`；期次使用 `finance-pay-bill-*`、`period-{amount|payment}-status-*`、`period-payment-*`。还款分区使用 `finance-repay-{target|details|link-existing|multiple-targets|independent|other|allocation-summary|payment-date|clearing-date|review-summary|review-targets|review-expand}`，保留 `finance-pay-bill-*`、`finance-repay-cleared/preview`、`finance-ledger-confirm`、`finance-flow-back`。日期测试按付款/清偿所属区域定位。

相关测试：`FinancialRepaymentStateTest` 验证建议、利息推算和单目标联动；`FinancialRepaymentFlowTest` 覆盖就地还款、待确认/确认、部分还款、无建议输入、已有跨币种付款与多目标编辑；`FinancialFlowTest`、`FinancialDraftEditorsTest`、`FinancialDraftFlowTest#closedRuleDraftCanBeKeptResumedOrDiscardedAcrossBookSwitches`、`FinancialProductionOverviewTest` 验证原业务、草稿和真实外壳；`CommandFlowTest` 覆盖云端还款预览。UI 使用 `looks=all visual=true` 并查看三主题×中日文截图，沿用 `phase-c-repayment/`、`phase-c-production-overview/`、`phase-c-rules/` 和 `cloud-command-stage-1/` 目录。


### 金融账户一次付规模化与页签外观

一次付模型和账单保持原样。计划列表、已替换分区和管理的计划版本目录只显示非 SINGLE 计划；空状态引导一次付消费去账单页。账单行进入期次详情，可核对金额、还款/查看付款、查看原记录、比较/更改付款方式、进入计划全部期次与版本历史；旧一次付安排仍可从新安排的“查看原安排版本”进入。

账户更多提供“更改付款方式”，选择页用名称、金额、付款日的紧凑行进入原比较流程。账单每个付款日一份汇总，显示合计、确认/预测笔数、已付未计入清偿、仍需备款和付款账户，下方每张账单只占一行；不再重复列“相关消费”，点未安排提示可回到总览定位「待处理」。日期还款复用多目标编辑器及原预览/保存事务，按逐笔建议扣除明确待确认分配，仅在所有目标有依据时合计预填；付款账户不同或未知时不猜测，利息/费用按上述规则逐笔预填。日期作为可选草稿上下文隔离不同付款日的输入并显示在草稿目录中，旧草稿兼容；保存事务不变。金额核对仍逐笔进行；批量核对由已有云端办理 `financialBill.confirm` 在同一任务中包含多笔完成，不新增命令或整期确认。

杂志页签下划线铺满页签宽度；日常小物改为等高浅底胶囊分段控件，小首字母格使用浅色背景；手账页签保留。四个一级页签均不显示重复任务名，`finance-task-title` 仅在详情/管理子页等次级页面出现。账单来源详情保持账单标签选中并返回原月份/位置。Role.Tab、selected 和 `finance-tab-*` 不变。

新增稳定标签：`finance-overview-compare`、`finance-compare-candidate-{planId}`、`statement-date-{date}`、`statement-repay-date-{date}`、`statement-bill-{billId}`（点击行）、`finance-period-plan-{planId}`、`finance-period-source-{eventId}`。旧 `finance-overview-compare-{planId}`、`statement-period-*` 及账单卡片内的核对/付款标签由上述入口及期次详情既有标签替代。

`FinancialScaleFlowTest` 覆盖同日 40 笔一次付、6 期分期、余额池与期初一次付，验证列表数量、候选、日期多目标预填和详情操作；使用 `looks=all visual=true` 生成三主题×中日文 `phase-c-scale/{theme}-{language}-{scene}.png`，场景包括计划、总览付款、选择页、日期汇总、账单行、期次事实/操作、管理和历史。受影响流程为 `FinancialPlanPagesTest`、`FinancialProductionOverviewTest`、`FinancialRepaymentFlowTest`、`FinancialBatchRevolvingFlowTest`、`FinancialOutlookFlowTest`、`FinancialFlowTest`、`FinancialPoolFlowTest`、`CardPaymentFlowTest`；导航辅助 `FinancialPlanNavigation.kt` 通过账单进入一次付。JVM 增补 `FinancialRepaymentStateTest` 的日期多目标建议，`FinancialNavigationTest` 继续验证路径。


### 金融账户 UI 阶段 5：办理历史、额度关系与时间

批量转换从「管理 → 办理与版本历史 → 指定批次」查看；循环还款计划的版本历史也能进入同一批次。该月账单的更多中发起转换，不再提供页底整组撤销。确认首段来自 `BatchArrangementArchive` 的办理前/后归档：办理时间、批次身份、原消费/计划名称、逐笔转入金额与合计、原一次付安排、目标循环计划、恢复安排及范围、实际资金/原消费/平台办理边界。取消不写入；确认继续调用 `undoBatchRevolving`，成功后历史保留。后续付款、安排或引用变化由原事务阻断，界面显示具体原因并提供「查看当前还款安排」。

额度页、配置历史和预览依据配置显示关系：`TOTAL_ONLY` 显示分期与循环还款共用总额度；`SEPARATE_CAPS` 分列总/分期/循环上限并说明子额度仍受总额度约束；`SHARED_SUBPOOL` 分层显示总额度与其中共用子额度。未知/未配置不从计算容量推定独立额度。跨账户共享组限制及限制后本账户预计可用值另列，上限与预计可用值分开。计算、恢复规则和余额不变。

金融办理时间按操作规则及历史归档中的规则时区显示，中文为 `2026年11月4日 10:59 · Asia/Tokyo`，日文为 `2026年11月4日 10:59・Asia/Tokyo`。普通版本保存、草稿更新及核对保存标注「记录时间」。日期字段保持日期。显示与输入原值分离，未实际编辑时间时保留原 Instant 的秒/小数精度。新平台观测使用操作时的 UTC 偏移保存同一 Instant，预览与历史用该偏移；既有仅含 `Z` 的观测以 UTC 展示，不能恢复未保存的原地区时区。

中文主入口统一为「循环还款计划」「批量转为循环还款（リボ）」「本期付款方式变更截止」「核对当前还款安排」「已替换计划」「撤销这次批量转换记录」；结账日、奖金月付款、自动循环还款一并收口。同一计划字段 `paymentAccountId` 称「付款账户」，实际还款的 `sourceAccountId` 称「实际付款账户」，两者分别表示计划资金来源和已发生付款来源。`POOL`、协议字段、枚举和命令名不变。

批次历史与摘要复用金融主题组件：杂志编辑短注、手账边线账目、小物标签收纳格；短确认使用各主题弹层，管理目录保留四区选中态。手账数学负号统一为 U+2212；原手账字体把该字形画成连字符，独立的同字体负号子集修正其宽度与数学运算符对齐，不替换其他主题或数字字体。

云端 `financialBatchRevolving.undo` 从该批次历史归档生成同一只读恢复摘要，放入步骤自己的 `revolvingBatchArchive` 展示事实；不查询当前计划冒充办理前版本，不作为撤销事务输入。一次批量转换记录的撤销与「撤销整份云端方案」分别命名。额度和时间在 `CommandFinanceViews` / `CommandEffectViews` 同步，完整前后值、事实勾选、原子性与冲突检测保留；不新增金融对象跳转。

稳定标签：`finance-batch-history-{group}`、`finance-batch-open-{group}`、`finance-batch-undo-summary`、`batch-revolving-undo-confirm`、`finance-batch-undo-blocked`、`finance-batch-current`、`finance-limit-relationship`、`finance-time-{semanticId}`。测试为 `FinancialBatchRevolvingFlowTest`、`CreditLimitFlowTest`、`FinancialDisplayFactsTest` 和 `CommandFlowTest` 的金融方法；数据事务回归继续使用 `CreditCardOptionsStorageTest` 与 `CommandFinanceExecutionTest`。

批次历史项只保留一个入口：未撤销时为“查看并撤销”，已撤销时为“查看”；确认撤销在详情内完成。摘要以办理时间和原消费名称标识批次，不展示内部 ID。原消费按原付款日、名称排序，恢复列表的目标循环计划固定置后。

额度关系中的各项上限只显示一次；预览中变化的上限只在差异区展示，未变化的上限仍在关系区显示，关系说明保留一句。不适用的额度字段不显示；关系切换导致旧上限被删除时，差异明确列出旧金额与“已移除”。


阶段 1–5 已通过复核。金融 UI 计划第 8.3 节的默认全量仪器回归、十个纯视觉类完整矩阵、金融三主题×中日文截图、真实进程草稿恢复及 MainActivity 导航抽查已完成。过时测试已修正并复验；默认全量中大账本用例出现内存不足而定点复跑通过，保留累计内存敏感风险，不能据此宣称全量单进程无失败。

### 金融账户 UI 阶段 2（2026-11-04）

计划区提供“添加还款安排”和多期计划摘要列表（消费产生的一次付在账单页查看；期初一次付也列在这里），每份计划显示已列待付及完整性。详情包含摘要、可展开完整进度、紧凑期次表、比较/重算/共同月付款和办理历史；点击期次查看事实、计算依据、还款及账单金额核对。列表、详情和期次保留各自滚动位置，顶部/系统返回恢复来源；历史版本按付款日列出归档时的待付、状态和可比的预测差额，点行展开原资料。旧版本缺清偿快照时改列账单合计。网贷总览可直接打开近期还款期次，按扣款日顺序推算各期后的剩余本金，逾期未还的期次也计入。

新建可选择已知账单、规则预测或循环还款，进入统一全屏流程。合同候选按账户、来源、模式、状态和关联/清偿限制筛选；无候选可带合同上下文新建，草稿恢复及保存后返回候选页，再由用户确认关联。取消关联保留已保存计划；循环计划仍对应账户余额池。云端仅同步术语。

稳定标签：`finance-plan-row-*`、`finance-plan-detail-*`、`finance-plan-period-*`、`finance-add-arrangement`、`finance-archived-open`、`statement-bill-*`、`finance-link-contract-*`、`finance-contract-link-empty`、`finance-contract-create-plan`、`finance-contract-candidate-*`。原三种创建标签位于新建引导页，详情业务标签保留；测试通过 `FinancialPlanNavigation.kt` 的真实列表/详情点击进入。

相关测试：`FinancialPlanPagesTest`、`FinancialFlowTest`、`FinancialPoolFlowTest`、`FinancialDraftEditorsTest`、`FinancialLedgerTest`、`FinancialDraftTest` 及安排/追溯/重核流程；`FinancialProductionOverviewTest` 验证真实 MainActivity 导航，`CommandFlowTest#financeCombinationPreviewAcrossLooks` 验证云端预览。计划/合同和真实外壳 UI 使用 `looks=all visual=true`。

### 金融账户 UI 阶段 1（2026-11-04）

负债首屏主操作是记录还款，下方进入账单、计划、更多。默认进入总览，完整封面仅在总览。管理提供还款记录、计算规则、额度与恢复、办理与版本历史、未完成金融草稿；网贷另有独立的借入与合同页。更多提供额度入口，总览可继续草稿，历史目录连接计划、规则版本和额度配置历史。

`FinancialDestination` 将旧 `rules/movements/limits` 映射至管理子页。`NativeApp.openFinancial` 统一账户、分析、事项、日历、通知和文件入口；外层 `rules` 路由保留。外部请求仅消费一次，刷新/主题切换不重置目标或月份。金融正文独立滚动，按账本/账户/任务或子页保存位置；顶部/系统返回一致，规则往返额度保留草稿和来源。

稳定标签：`finance-tab-{overview|statement|plans|manage}`、`finance-manage-{rules|records|contracts|limits|history|drafts}`、`finance-manage-history-{rules|limits}`、`finance-navigation`、`finance-account-bar`、`finance-account-name`、`finance-task-title`、`finance-back`、`finance-overview-limits`。`page-scroll` 指金融正文；原业务编辑标签保留。金融旧 `analysis-tab-{overview|statement|plans|rules|movements|limits}` 已移除，其他页面不变。

相关测试：`FinancialNavigationTest`、`FinancialProductionOverviewTest`、`FinancialOutlookFlowTest`、`FinancialFlowTest`、`FinancialDraftFlowTest`、`CreditLimitFlowTest`、`CardPaymentFlowTest`、`ExpectedIncomeFlowTest`、`FinancialProgressFlowTest`。真实外壳和规则草稿往返使用 `looks=all visual=true`；重点检查固定导航、选中态、月份/滚动恢复及三主题布局。截图沿用 `phase-c-production-overview/`、`phase-c-rules/`、`phase-c-drafts/`，文件名为 `{theme}-{language}-{场景}.png`。

云端办理文档使用新的本机路径，不新增金融对象跳转。`StatementFileWorkflowTest` 的文件交接仍直达账单编辑器。进程边界专项按 `FinancialDraftFlowTest#processBoundaryPreservesOnlyDraftFields` 的编排前提执行；全屏编辑与通用变化摘要见上文；办理历史、额度关系与时间文案已在阶段 5 收口。

### 首页接下来的付款

账户总览只在今天或之后仍有待备款项目时显示下次扣款，逾期项单列。账户列表与首页优先显示逾期未付扣款。首页分币种列出最早及最大资金缺口所属账户，两者相同只列一次。首次缺口按当日全部扣款完成、当日入账前的余额计算。

- 首页「接下来的付款」只列仍需备款的债务还款与周期付款：信用卡/贷款整期扣款请求、未被请求覆盖的账单、银行或现金支付的周期账单，以及已算出还卡日的信用卡周期预测。普通消费（含未来日期或未确认结算）、转账、预留和预计收入不再列入，完整资金预测逐笔保留。
- 同一债务账户、同一原扣款日、同一付款账户、同币种的账单/请求/卡周期预测合为一行，标题为「账户名 · N笔」，金额为仍需备款合计（任一未知则显示金额未知）；单笔账单显示「账户名 · 计划名」。已付待实际请求额、已付足待清偿的项目不计入首页笔数与金额。顺序按原扣款日（过期在前），同日已确认先于预计，取前三行；空状态为「未来 90 天暂无已知付款安排」。
- 待重算的预测即使已逾期，点行仍进入计划重算。普通单笔行打开实际还款预览，同一付款账户的账单组直接打开本次扣款编辑器，包含预测消费的混合组可逐项打开原业务。付款日历和风险弹层按同一扣款键合并，点开多笔组就地查看每笔原币、状态与处理入口。混合组分别注明已付未计入清偿及已付待实际请求额的笔数，已付项可查看原付款；退出时间线的还款按实际出账日在日历显示原币实付金额，不计入待付合计，也不归入已逾期；出账日还没到或尚未入账的还款只列那笔出账，不同时显示为已付。自己账户之间的转账仍列在日历，但只有手续费计入待付合计，等待入账时也不归入已逾期。
- 日历按有效日期选月，逾期安排显示原日期。已记支出、收入的待核分录移出日历；待到账退款、在途转账与未来普通分录保留。风险弹层仍逐笔解释当前账户的待核收支，跨币扣款另列账户影响。
- 「全部事项」的仍需备款合计和 ≈ 只取待备款成员，已无需备款的组退出，组内相同原因只说明一次。单项通知直达对应还款，聚合通知列出各项。
- 组摘要与单笔行同一几何（日期列、标题、右对齐金额），在标题下以「展开 N 笔明细 ▾／收起明细 ▴」切换；明细缩进到标题列、不重复日期，magazine 用细实线、journal 用虚线、objects 在同一张卡内用轻分隔线。
- 日历/风险弹层验证（2026-12-05）：JVM 全量通过（含 `ImportantItemsTest` 混合组、日历去留与提醒不变断言）；仪器 `FinancialOutlookFlowTest`、`FinancialRepaymentFlowTest`、`FinancialProductionOverviewTest` 默认参数通过；视觉 `FinancialOutlookFlowTest#homeNextPaymentsMergeOneCardDebitAndLeaveOrdinaryEntriesOut` 以 S24 Ultra 尺寸 `looks=all visual=true` 通过，`phase-c-outlook/*-{home-next-payments,calendar-group-collapsed,calendar-group-expanded,risk-group-expanded}.png` 已查看。
- 首页初版验证记录：JVM `ImportantItemsTest#upcomingPaymentsMergeOneCardDebitAndKeepOnlyCashStillNeeded`；仪器 `FinancialOutlookFlowTest`、`FinancialRepaymentFlowTest` 默认参数通过；视觉 `FinancialOutlookFlowTest#homeNextPaymentsMergeOneCardDebitAndLeaveOrdinaryEntriesOut` 以 S24 Ultra 尺寸 `looks=all visual=true` 通过，截图 `phase-c-outlook/*-home-next-payments.png` 已查看。

### 活动互请修正（2026-12-08）

- 本人付款的原消费按原币全额退款（已确认）后，其互请不再计入朋友往来合计与明细；部分退款按已确认的受益分配计算，历史未核款保留原份额。普通保存（手机/云端 `activityTreat.save`）拒绝已删除的朋友付款，恢复只走显式恢复。手机删除朋友付款先弹确认，活动详情列出「已删除的互请」可恢复。关闭活动功能时修正/删除/恢复都不可用并提示。参与人顺序统一按活动 position，比例默认尾差归最后一位被选中的朋友（云端省略 tail 同此）。朋友付款表单的勾选和份额可跨重建保存；指定金额输入框标注原币。
- JVM 全量通过；仪器默认参数 `ActivityTreatTest`、`CommandPlanningExecutionTest#activityReserveTreatEndingAndVisibility` 通过；视觉 `ActivityFlowTest#activitiesModeReserveAndOtherPayerInEveryThemeAndLanguage` 以 S24 Ultra 尺寸 `looks=all visual=true` 通过，`phase-b-p11/*-treat-{amounts,remove,deleted,readonly}.png` 已查看（`captureToImage` 对弹层会透出底层页面，系统截图不透，属截图方式所致）。

### 金融预测修正（2026-11-04）

- 未分配清偿提醒扣除有效余额池登记份额；池失效时恢复提示，编辑器原始份额口径不变。
- 信用卡周期付款按与真实 CARD_ENTRY 相同的规则预测银行扣款，一次付/奖金付/分期逐期列出，未记账的リボ（含自动循环）按消费计划日显示未覆盖的还款风险，记账后再按循环池推算；首页、重要事项、备款和云端确认共用时间线（首页只列已算出扣款日的预测，见下文「首页接下来的付款」）。缺规则/账户时显示具体处理原因，点击按原因进入周期付款或卡规则。提醒仍在刷卡日提醒记账，银行扣款预测本身不发提醒（记账后由 CARD_ENTRY 账单提醒还款）。
- 修改债务期初日期或金额后，借还与消费仍可保存；余额池保留原预测并等待显式核对/重算。
- JVM 回归：`FinancialOutlookTest`、`CardRecurrenceForecastTest`、`FinancialPoolOpeningTest`。设备回归（已运行通过）：`FinancialPoolTest`、`CardPaymentTest`（含刷卡日提醒）、`CommandPlanningExecutionTest` 及相关金融/提醒数据测试；视觉：`FinancialOutlookFlowTest.cardRecurringPaymentsForecastBankDebitsAndNameMissingRulesInEveryThemeAndLanguage`（`looks=all visual=true`，截图 `phase-c-outlook/*-card-recurring-*.png`，已查看）。

### 仓库层问题修正（2026-11-22）

- 修正对象为 `docs/bug-reports-other.md` 分区 01/02，涉及额度基准、日历/按日小计的费用口径、预留与周期扣款去重、リボ周期消费风险、结束活动后的期间外规则、活动预留和他人请客的同币种金额、预留跨月预览、退款入账日、解除周期关联、已知资金缺口提醒、停用账户的历史转账/退款编辑、空余额池调整月付、规则变更影响范围。手机和云端命令共用同一仓库校验。
- JVM：`CreditLimitBasisTest`、`ActivityPlanningReviewTest`、`BudgetExclusionTest`、`CardRecurrenceForecastTest`、`FinancialOutlookTest` 及全量通过。仪器默认参数：`ActivityTreatTest`、`BudgetRecurrenceTest`、`CommandWorkflowExecutionTest`、`CommandPlanningExecutionTest`、`CurrencyTransactionsTest`、`TransferTransactionsTest`、`FinancialPoolPaymentTest`、`FinancialPredictionTest`、`CardPaymentTest`、`FinancialPoolTest`、`ActivityManagementStorageTest`（61 项）通过；`EntryFlowTest`、`TransferFlowTest`、`ActivityFlowTest`、`StatementFileWorkflowTest`、`LedgerCalendarTest`、`FinancialOutlookFlowTest`、`BudgetRecurrenceFlowTest`、`EntryLifecycleFlowTest` 通过。
- 视觉（S24 Ultra 尺寸，`looks=all visual=true`，截图已查看）：新增 `ActivityFlowTest#crossMonthReserveAndEndedActivityRuleInEveryThemeAndLanguage`（`phase-b-p11/*-reserve-cross-month.png`、`*-activity-end-preview.png`、`*-ended-activity-rule.png`）；退款表单发生日/入账日两栏见 `phase-b-p08/*-refund-form.png`；另跑 `LedgerCalendarTest`、`FinancialOutlookFlowTest#cardRecurring…`、`TransferFlowTest`。

### 云端任务与金融预测（2026-11-22）

重连原站点后，任务恢复之前的传输阶段，待发送的成功和失败回执分别提示。月评保存指保存评估内容，办理建议仍需另行确认。所选记录导出包括分录 ID 与转账两端的日期、确认状态，详见[办理协议](../docs/formats/yohaku-command-protocol-v1.md)。

固定贷款按日计息时，中间付款日只归属一期。付款日或计费截止日遇短月时，规则候选日期在后续月份恢复原日号。预测付款日须在来源日当天或之后；固定贷款首期须晚于开始日。未知费率可留空，已填写的费率须为非负数。

## 构建与验证

JDK17、AGP9.3.3、Gradle Wrapper9.5.1、Compose BOM2026.09.00。SDK由`local.properties`或`ANDROID_HOME`指定；正式密钥配置见[发行说明](RELEASE.md)。

```sh
# 以下验证步骤串行执行。
./gradlew :app:testDebugUnitTest --max-workers=2
./gradlew :app:assembleDebug --max-workers=2
./gradlew :app:assembleDebugAndroidTest --max-workers=2
# 单独构建 Release 或执行 lint 时也使用 --max-workers=2。
```

同时交付两个 APK 时，按 [版本管理规则](../AGENTS.md#版本管理) 使用同一份最新源码和版本号，在独立工作目录并行编译 Debug 和 Release。两个构建各用 `--max-workers=1`，安装包放到 `~/下载/`。

### 三层测试

触感（[设计](../docs/haptics.md)）测试：JVM `ui.haptics.HapticPatternsTest`（三主题 × 全词表、退化映射、门面开关与主题覆盖）；仪器 `HapticsFlowTest`（三主题开关、设置禁用／重新启用、`execute` 异常），可复用 `RecordingHapticOutput` 记录 `(theme,haptic,scale)`，传入 `NativeApp(vm,haptics=recorder)`。各模块代表性结果断言分布在 `EntryExperienceFlowTest`（负余额 Warning、保存 Saved、负余额确认过时后重走保存）、`EntryFlowTest`（主题选择用新主题播放）、`EntryLifecycleFlowTest`、`BudgetRecurrenceFlowTest`、`ReminderSettingsFlowTest`、`FinancialDraftFlowTest`、`FinancialBatchRevolvingFlowTest`、`CommandFlowTest`（确认/撤销/过时/重试失败不弹窗）、`CommandWorkflowExecutionTest`（`preferences.haptics` 前后值、撤销冲突、崩溃恢复）、`ActivityFlowTest`（活动/预留/互请过时原地刷新，截图 `phase-b-p11/*-{activity,reserve,treat}-stale.png`）、`ActivityManagementFlowTest`、`LocationEntryFlowTest`、`ReceiptWorkbenchFlowTest`、`StatementFileWorkflowTest`、`CsvImportRoundTripTest`、`BackupRoundTripTest`（偏好往返、旧备份默认开启）。设置页截图 `files/verification/haptics/*-settings.png`，以 S24 Ultra 尺寸查看。2026-11-06 默认全量仪器测试 436 项中仅 3 项失败：`SetupFlowTest` 一项与两项大账本性能（OOM）单独重跑均通过；上述视觉截图已查看。真机波形仍待 S24 Ultra 试用。

云端办理阶段 0 新增 `CommandSandboxTest`：验证外层事务中的业务写入可见性、嵌套回滚、失效通知和媒体锁顺序，并记录 3,700 笔账本上 50 步改分类试运行的耗时；整类默认运行，不需要 `perf=true`。结果见[阶段 0 记录](../docs/plans/cloud-command-stage-0.md)。

云端办理阶段6（已验收）新增 `CommandWorkflowExecutionTest` 五项：流水/商品/源附件组合、附件失败重试和整批撤销；全部偏好及普通草稿分类组合/冲突/撤销；CSV批次回收保留后来编辑/撤销；偏好已写但完成标记未写的进程中断恢复；交互草稿一次创建且不提交。永久边界沿用已有集中遍历。Room仍v37，无新表迁移；BackupPreferences新增默认空效果凭据，原备份兼容。

新增 `CommandFlowTest.followupPreviewAndStatusAcrossLooks`，须 `looks=all visual=true` 并查看三主题×中日文 `cloud-command-stage-1/*-followup-preview.png`、`*-followup-status.png`（提交后/本机操作标记，DONE/WAITING/失败可重试）。`ReceiptWorkbenchFlowTest.coverTabsOriginalImagesAndRecordLinksUseOnlyTheCurrentRevisionInEveryThemeAndLanguage` 已补 `phase-b-p13-workbench/*-first-product-entry.png`，检查小票首次手工填商品入口。SAF目录授权、同一目标中断恢复、系统权限和完整备份导出由设备实测；本次实现未运行Gradle/模拟器、未宣称编译/仪器/视觉验收通过。

阶段6首次实现改变了注册表，**两份能力样例已由用户生成，返工不改其字节**。以后注册表改变时，在 android/ 串行执行既有生成入口，再跑单元与相关仪器流程：

```sh
./gradlew -Dyohaku.updateCapabilities=true :app:testDebugUnitTest --tests com.yohaku.expensetracker.data.command.CommandCapabilitiesTest
```

以下命令在 `android` 目录执行，每条完成后再启动下一条。日常外观矩阵按测试类完整名称的 JVM `String.hashCode()` 确定性选择一组（三主题 × 中日文）；不同类分散覆盖。`looks=all` 恢复六组，显式 `theme` / `language` 返回所有匹配组合，优先于默认抽取。原本固定语言的专项保留该语言；测试主题/语言切换本身的动作不缩减。金融模式等业务循环不缩减。

1. **每次改动**：单元测试 + 默认参数下相关的数据/逻辑类和模块流程类。跨模块修改可跑默认全量。默认成功路径不写截图、bounds JSON 或尺寸 CSV，失败取证仍保留。

```sh
./gradlew :app:testDebugUnitTest --max-workers=2
# 示例数据/逻辑白名单；按改动模块增补。
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  -Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.DatabaseUpgradeTest,com.yohaku.expensetracker.CurrencyTransactionsTest,com.yohaku.expensetracker.TransferTransactionsTest
# 示例：分析模块流程（默认单外观）
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  -Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.AnalysisFlowTest
# 默认全量：业务/存储，单外观；视觉、系统前置和性能专项显示 skipped。
./gradlew :app:connectedDebugAndroidTest --max-workers=2
```

2. **改了 UI**：相关流程类加 `looks=all` 和 `visual=true`，完成后查看截图；公共控件改动加 `ThemeControlsTest` 和相关 Presentation 类。

```sh
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  -Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.AnalysisFlowTest \
  -Pandroid.testInstrumentationRunnerArguments.looks=all \
  -Pandroid.testInstrumentationRunnerArguments.visual=true
# 只定位 journal / ja 时可显式筛选：
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  -Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.AnalysisFlowTest \
  -Pandroid.testInstrumentationRunnerArguments.theme=journal \
  -Pandroid.testInstrumentationRunnerArguments.language=ja \
  -Pandroid.testInstrumentationRunnerArguments.visual=true
```

3. **发版前或大改后**：先跑默认全量，再跑十个纯视觉类的完整矩阵；系统和性能专项按各自前提、逐方法运行。`system=true` 不会自动授予权限、提供 GPS、安装 SAF provider，或编排进程恢复。

```sh
./gradlew :app:connectedDebugAndroidTest --max-workers=2
visual_classes=com.yohaku.expensetracker.BackupVisualTest,com.yohaku.expensetracker.LeadCoverTest,com.yohaku.expensetracker.NumberFontTest,com.yohaku.expensetracker.RecordPresentationTest,com.yohaku.expensetracker.SectionHeadingTest,com.yohaku.expensetracker.SetupPresentationTest,com.yohaku.expensetracker.SheetBackdropTest,com.yohaku.expensetracker.ThemePaperTest,com.yohaku.expensetracker.SystemWindowThemeTest
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  "-Pandroid.testInstrumentationRunnerArguments.class=$visual_classes" \
  -Pandroid.testInstrumentationRunnerArguments.visual=true \
  -Pandroid.testInstrumentationRunnerArguments.looks=all
# 前提：外部已撤销定位权限；其他 GPS/通知状态分别准备、逐方法执行。
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  '-Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.ForegroundLocationSystemTest#deniedPermissionIsExplicit' \
  -Pandroid.testInstrumentationRunnerArguments.system=true
./gradlew :app:connectedDebugAndroidTest --max-workers=2 \
  '-Pandroid.testInstrumentationRunnerArguments.class=com.yohaku.expensetracker.LargeLedgerTest,com.yohaku.expensetracker.MediaStorageTest#strictPerFileLimitStreamsAndLeavesNoPartialBlobOrDraftReference' \
  -Pandroid.testInstrumentationRunnerArguments.perf=true
```

已安装 debug app 与 androidTest APK 时，同样可用 AndroidJUnitRunner 直接运行（下面只用于手动设备验证，不代替 JVM 测试）：

```sh
adb shell am instrument -w -r \
  -e class com.yohaku.expensetracker.CurrencyTransactionsTest,com.yohaku.expensetracker.AnalysisFlowTest \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class com.yohaku.expensetracker.AnalysisFlowTest \
  -e looks all -e visual true \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
# 默认全量及视觉套件；visual_classes 使用上面的完整定义。
adb shell am instrument -w -r com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e class "$visual_classes" -e looks all -e visual true \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r \
  -e class 'com.yohaku.expensetracker.ForegroundLocationSystemTest#deniedPermissionIsExplicit' -e system true \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r \
  -e class 'com.yohaku.expensetracker.LargeLedgerTest,com.yohaku.expensetracker.MediaStorageTest#strictPerFileLimitStreamsAndLeavesNoPartialBlobOrDraftReference' -e perf true \
  com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
```

截图仍在各测试约定的 `files/verification/...` 或 external-files `phase-...` 目录；`RegressionFailureArtifacts` 的失败截图与语义树不受 `visual` 控制。`ThemeControlsTest` 默认保留点击、输入、禁用和选择状态断言，精确尺寸及截图只在视觉模式验证。`SetupFlowTest` 保留四步完成、导航和不生成记录的行为，已移除 HTML 坐标锚点比对；`SetupPresentationTest` 的视觉基线断言保留。

### 仪器测试偏好隔离

临时/内存 Room 的测试必须同时隔离偏好，不能使用默认的 `AppPreferences(context)`。共用 `TestAppPreferencesRule`（`@get:Rule(order=-2)`，包在 Compose 和失败取证规则外层）为每个测试创建 `cache/test-preferences/<UUID>/test.preferences_pb`；ViewModel、离线汇率服务和 CloudRepository 的 `commandPreferences` 均注入规则的同一个 `preferences`，仓库或 ViewModel 重建也复用它。规则在测试及其 `@After`、Compose 清理完成后取消并等待 DataStore 作用域结束，再删除目录；断言失败同样清理。首次设置草稿、选中账本、提醒/定位、触感/照片设置与假汇率缓存因此不接触真实 `app.preferences_pb`。

`ProcessRecoveryTest`、`PhaseBProcessRecoveryTest`、`PlanningProcessRecoveryTest`、`ManagementProcessRecoveryTest` 分别使用 `files/verification/test-preferences/{phase-a-process,phase-b-process,phase-b-planning-process,phase-e-management-recovery}/test.preferences_pb`。中间阶段仅关闭存储，最后成功阶段设 `deleteAfterTest=true` 删除；不再保存或恢复真实应用的选中账本。`FinancialDraftFlowTest` 默认使用临时偏好，只有 `processPhase=write/read` 使用同目录下的 `financial-draft-process` 持久夹具，write 清空该测试偏好，read 后随测试库清理。跨进程验证要从 seed/write 重新开始，不能接续旧版本夹具；已有系统门控及各阶段运行顺序不变。

隔离回归入口：`TestAppPreferencesRuleTest` 验证 ViewModel 清理/假汇率/设置写入不改变另一份存储、失败后的删除与下一次空白状态、持久文件关闭重开及最终删除；`CommandFlowTest` 额外断言命令仓库和汇率服务与 ViewModel 共享偏好。此次仅修改测试夹具，无生产/UI/命令协议改动。

建议先跑 `TestAppPreferencesRuleTest`，再用默认参数跑 `CommandFlowTest`、`EntryFlowTest`、`SetupFlowTest`、`ReferenceRateFlowTest`、`TransferFlowTest`、`HapticsFlowTest`、`FinancialDraftFlowTest`，覆盖云端共享、首次设置、汇率开关、触感及 ViewModel 重建。其余机械迁移类随相关模块回归即可，无须为夹具替换全跑外观矩阵。

迁移类文件清单（均为 `app/src/androidTest/java/com/yohaku/expensetracker/<类名>.kt`）：

- 基础、设置和云端：`ActivityFlowTest`、`AnalysisFlowTest`、`BudgetRecurrenceFlowTest`、`CardPaymentFlowTest`、`CommandFlowTest`、`DraftEditingFlowTest`、`EntryFlowTest`、`EntryExperienceFlowTest`、`ExpectedIncomeFlowTest`、`HapticsFlowTest`、`HomePlanningFlowTest`、`LedgerCalendarTest`、`MerchantFlowTest`、`ReadFailureUiTest`、`ReceiptWorkbenchFlowTest`、`ReferenceRateFlowTest`、`SetupFlowTest`、`StatementDueFlowTest`、`StatementFileWorkflowTest`、`TransferFlowTest`、`UiShellFlowTest`。
- 金融：`CreditLimitFlowTest`、`FinancialBatchRevolvingFlowTest`、`FinancialDraftEditorsTest`、`FinancialDraftFlowTest`、`FinancialFlowTest`、`FinancialManualArrangementFlowTest`、`FinancialOutlookFlowTest`、`FinancialPlanPagesTest`、`FinancialPoolArrangementFlowTest`、`FinancialPoolFlowTest`、`FinancialPoolMergeFlowTest`、`FinancialPoolPaymentFlowTest`、`FinancialProgressFlowTest`、`FinancialReconciliationChainFlowTest`、`FinancialReconciliationFlowTest`、`FinancialRepaymentFlowTest`、`FinancialRetroactiveFlowTest`、`FinancialRuleModesFlowTest`、`FinancialScaleFlowTest`。
- 专项另行编排：上述四个 `*ProcessRecoveryTest` 及 `FinancialDraftFlowTest#processBoundaryPreservesOnlyDraftFields` 按各自参数分进程运行，验证真实进程间偏好保留；`LargeLedgerTest` 的注入也已迁移，仍只在既有 `perf=true` 专项时跑，不因夹具修改扩大日常性能测试。

### 自定义仪器参数

布尔参数只接受字符串 `true` 为开启；未给参数保持原默认。`class` 是 Runner 自带的类/方法白名单，可用逗号组合，不是项目自定义参数。

| 参数 | 含义 |
| --- | --- |
| `looks=all` | 全部六组外观；不传时每类确定性单外观。 |
| `theme=magazine/journal/objects`、`language=zh/ja` | 显式筛选所有匹配组合，可与 `looks=all` 同用；主题/语言切换场景仍执行自身的切换动作。 |
| `visual=true` | 成功路径截图、bounds/尺寸输出；运行十个纯视觉类和混合类中的视觉断言。单独开启仍按默认外观抽取。 |
| `system=true` | `ForegroundLocationSystemTest`、`ReminderSystemTest`、`MediaFlowTest` 的真实 SAF/跨 UID 方法、`LocationEntryFlowTest` 的真实权限/GPS 方法。必须按各方法准备外部状态。 |
| `perf=true` | `LargeLedgerTest` 和 `MediaStorageTest#strictPerFileLimitStreamsAndLeavesNoPartialBlobOrDraftReference`（100MB）。 |
| `captureSuffix` | `verification` 截图/尺寸目录的后缀，用于区分屏宽、字体等配置。 |
| `networkSmoke=true` | `ReferenceRateStorageTest` 的真实汇率服务冒烟；普通 VM 测试注入离线 transport（固定测试汇率 1），与 VM 共享独立测试偏好并沿用仓库时钟。 |
| `processRecovery=true`、`phaseBRecovery=true`、`planningRecovery=true`、`managementRecovery=true` | 各同名进程恢复类；仍需按源码分次运行 prepare / verify，保留原门控，不由 `system` 代替。 |
| `processPhase=write/read` | `FinancialDraftFlowTest` 真实进程草稿恢复的写入/重启后读取阶段。 |
| `systemHandoff=true` | `SystemHandoffTest` 外部编排的闹钟、Worker、通知点击、重启/时区专项，门控保持原样。 |
| `targetCase=recurring/deadline/repayment/budget/funds`、`targetZone` | 系统交接通知目标（默认 recurring）与时区切换目标（默认 UTC）。 |
| `realKeyboard=true` | DraftEditing / Setup 的真实键盘专项。 |
| `realIme=true`、`phaseBKeyboard=true` | 相应金融/转账等流程、活动/商户流程的真实 IME 分支；需实际键盘状态。 |
| `systemMode` | SystemWindowTheme 的外部系统模式标签（默认 unspecified），不自动修改设备配置。 |
| `notificationPermission=true` | ReminderSettings 的真实通知权限对话框专项，先在外部撤销权限。 |
| `reminderStates=granted/denied` | ReminderSettings 的真实权限状态与持久化计划专项，按参数准备权限。 |
| `csvVisual=true` | CSV 导入测试的展示分支；写截图仍须同时给 `visual=true`。 |
| `estimatedLayout=true`、`largeLayout=true` | BudgetRecurrence 的估算金额布局及大字体布局分支。 |
| `modeCase` | FinancialRuleModes 的单业务模式筛选：SINGLE / INSTALLMENT / REVOLVING / CREDIT_LINE / EQUAL_PRINCIPAL / ANNUITY / INTEREST_ONLY / MANUAL / SPECIAL；未给时保留九模式。 |
| `loan=true`、`tiers=true` | 金融池相关流程的贷款账户分支、池付款档位分支。 |
| `splitFees=true`、`unknown=true` | FinancialRetroactive 的拆分费用分支、FinancialProductionOverview 的未知账单分支。 |
| `refund=true`、`merged=true`、`poolSource=true`、`unallocated=true`、`retained=true`、`waive=true`、`futureFee=true` | FinancialReconciliation 的退款、合并、池来源、未分配、保留、豁免和未来费用场景。 |
| `resolve=true`、`cancelParentFee=true`、`resume=true` | FinancialReconciliationChain 的补齐、取消上游费用和恢复草稿分支。 |

既有专项参数仍可单独触发对应专项，新增 `system` 不取代它们；视觉类需要额外给 `visual=true`。纯快照计算现位于 JVM 的 `AnalysisProjectionCalculationTest`、`ExpectedIncomeProjectionTest`、`ImportantItemsTest`，Room 关联、偏好/跨账本约束、到账事务和预览不落库仍由仪器测试负责。

数据库迁移只登记在 `data/db/YohakuDatabase.kt` 的 `ALL_MIGRATIONS`，正式打开（`openYohakuDatabase`）和测试都引用它，不再各自列出。升级测试先写入数据，再调用 `restoreFixtureDatabase(db,N)`：它按 `androidTest/assets/room-vN-schema.json` 把所有表还原成 vN 结构，并设置版本号。要以某个新版本作为升级起点时，把 `app/schemas/.../N.json` 复制成对应的 asset。

仪器测试需要实际兼容设备。真实权限/GPS、IME、跨进程、闹钟/重启、网络服务不能无前置地整类混跑，默认跳过不算通过。专项方法/参数见各测试源码和[阶段E记录](verification/phase-e-status.md)；历史进程/IME依据见A/B/C记录。独立`media-verifier`模块仅提供系统DocumentsProvider和跨UID只读验证，需单独安装，绝不打入产品APK，完成后卸载`com.yohaku.verification`。

专用模拟器`emulator-5580`：标准1170×2532/density480/fontScale1（390dp），窄屏960×2078/density480/fontScale1.3（320dp）。用户实机基准 S24 Ultra：1080×2340/density450（约384dp），布局目视以此为准（见根目录 AGENTS.md）。测试后恢复原尺寸/字体/网络/权限等配置。字体许可及数值字形适配见[字体迁移记录](verification/font-migration.md)。


## 云端办理（阶段1–8已验收）

云端分析交接台新增办理提交、预览和历史。`general + purpose=command` 自动附带协议/能力/账本结构，记录按用户选择范围附带；日期范围另含该范围的他人请客记录及分摊，提交页单列数量，未选记录和账户范围不附此类事实；网站不改。命令 v1 为 `account.save`、`financialRule.addVersion`、`financialPrediction.save`、`entry.update`（扩展到普通记录完整字段）；阶段3覆盖基础账本、账户启停、分类、商户/地点/朋友、四类普通记录及模板，完整清单见[阶段3记录](../docs/plans/cloud-command-stage-3.md)。阶段4新增预算、活动、预留/参与人/请客、周期规则/实例/支付草稿协调及预计收入共23个v1命令，见[阶段4记录](../docs/plans/cloud-command-stage-4.md)。阶段5新增金融与额度21个v1命令及完整金融撤销，见[阶段5记录](../docs/plans/cloud-command-stage-5.md)。数据库步骤本机试运行后回滚，确认重跑比较、原子提交及去重；偏好/附件等提交后执行，权限/草稿/导出由本机继续，历史显示状态和重试；事实只能由用户勾选。从云端页发起办理时默认不附逐笔记录，可按日期、账户或两者共同限定范围。从流水差异发起时预选对应账户和日期，移除附带的明细行会同时取消两项筛选。当前命令清单以本次任务的能力附件为准，历史覆盖表见[阶段8审计](../docs/plans/cloud-command-coverage.md)。详见[实现规格 3.3](../docs/implementation-spec.md)和[阶段 2 记录](../docs/plans/cloud-command-stage-2.md)。

阶段 2 增加本机整批撤销：账户/分类/已有预测恢复原快照；本方案新建且无修改、无外部引用的账户、额度/规则版本、预测和从属/修订行整体移除。原分类为空也可恢复为空。执行后相关对象变化阻止整批撤销，原执行与去重记录保留。后续命令按[适配器检查表](../docs/plans/cloud-command-adapter-checklist.md)验收。

阶段7月计划和月评已验收；阶段8修正能力说明/示例、收窄生命周期及记录种类枚举，并补cloud.task.discard边界，能力清单再次变化。两份能力样例、方案 schema 和真实 catalogDigest 已在支出预算排除任务中用 `CommandCapabilitiesTest` 生成入口同步更新，未手写。

必要测试（Gradle 须串行；本实现任务不运行，由验收方执行）：

- JVM：`CommandCapabilitiesTest` 检查所有命令示例通过实际输入schema/适配器校验，并规范化比较两处能力样例与真实 `CommandRegistry().export()`；不一致时失败。在 `android/` 运行 `./gradlew -Dyohaku.updateCapabilities=true :app:testDebugUnitTest --tests com.yohaku.expensetracker.data.command.CommandCapabilitiesTest` 可自动写回两份能力样例和两份完整方案schema（省略开关仅校验）。`CommandProtocolTest`（严格解析、digest、引用、边界、数量和助手不得代勾）；`CommandConfirmationTest`（结构化语义比较、规则内嵌JSON的ID映射、差异路径、金融核验序列化、安排比较行顺序与业务值保留）；`CommandRiskTest`（具体风险提示和必要的负余额确认）；回归 `FinancialRuleDraftTest`、`CreditCardOptionsTest`、`EntryPresetsTest`。
- 仪器：`CommandExecutionTest`（接收固定结果、信用卡→规则→预测、20笔分类、相关/无关变更、缺项、失败/协程取消、提交后重启与双重去重）；`DatabaseUpgradeTest.version36AddsUndoIdentityAndPreservesExecutedPlan`（36→37，执行记录/去重保留与撤销关联；原35→36用例继续保留）。阶段2相关流程为信用卡含额度整批撤销、20笔分类恢复、原分类为空恢复、已有账户新增规则/预测重算恢复、外部记录/JSON草稿引用及账单确认阻止；保留 `undoChecksAllTargetsAndRechecksAtConfirmation` 和账户编辑恢复用例；不新增边界/性能专项。
- 阶段3仪器：`CommandLedgerExecutionTest` 的六个领域组合（账本、账户/分类/3笔、商户地点朋友、转账退款/外币实际金额、模板记账、回收站恢复），均预览→执行→撤销；同类集中验证禁止操作整份拒绝。`batchFiveHundredNotesOnLargeLedgerLogsPerformance` 在3700笔上改500笔备注，用 `CommandStage3` 输出耗时，不断言。
- 阶段4仪器：`CommandPlanningExecutionTest` 五组合覆盖预算、活动预留/请客/结束、周期支付/取消/批量关联及草稿恢复、预计收入关联/新增到账、分类迁移（包括回收站记录与历史实例）。均验证预览回滚→执行→精确撤销；另一个共用真实冲突用例。禁止操作继续集中在阶段3用例，不扩增边界矩阵。回归用现有 BudgetRecurrenceTest、ActivityTreatTest、ActivityManagementStorageTest、ExpectedIncomeTest 的相关流程。
- 阶段5仪器：`CommandFinanceExecutionTest` 六组合覆盖多卡+分期+余额池（重跑一致、未勾选拒绝、对象变化旧声明失效、整批撤销）、借入/手工计划/合同/清偿分配、规则核验/已办理安排/重核、额度组/恢复/作废/观测、池付款/批量转循环及业务撤销、金融草稿分类迁移。禁止操作自动加入 `CommandLedgerExecutionTest` 现有集中参数表。按本任务约定不运行 Gradle，由用户编译测试。
- 性能：`CommandExecutionTest.fiveHundredCategoryChangesOn3700RecordsReportPreviewAndConfirmTimes` 默认运行，不需要性能开关；Logcat 标签 `CommandStage1` 输出 `previewMs`、`confirmMs`，验收各≤5000ms，测试不作时间断言。夹具导入不计时，解析/试运行/回滚、模型持久化及正式重跑/比较/提交均在相应计时内。
- UI：阶段5新增 `CommandFlowTest.financeCombinationPreviewAcrossLooks`，`looks=all visual=true`，查看三主题×中日文 `cloud-command-stage-1/*-finance-preview.png`（具体事实声明可见）、`*-finance-pool.png`（余额池步骤）和第1轮返工新增 `*-finance-net.png`（多卡账期的账户/计划归属）；未勾选/只勾选一项时确认禁用。阶段4新增 `CommandFlowTest.planningCombinationPreviewAcrossLooks`，截图 `cloud-command-stage-1/*-planning-preview.png`，必须 `looks=all visual=true` 并查看三主题×中日文。第1轮返工另有 `*-planning-mode-preview.png` 检查开关默认值。ActivityManagementFlowTest 原删除/历史流程增加本机恢复及 `phase-e-activity-management/*-restore.png`，待复验。阶段3 `CommandFlowTest.ledgerCombinationPreviewAcrossLooks`，截图 `cloud-command-stage-1/*-ledger-preview.png`；使用 `looks=all visual=true` 后查看三主题×中日文。原有 `CommandFlowTest.submitReceiveReviewCheckConfirmAndHistory` 与 `undoPreviewConfirmAndHistory`，默认按 `TestLooks` 单外观；视觉检查使用 `looks=all visual=true`，覆盖三主题×中日文，截图 `cloud-command-stage-1/*-submit.png`、`*-preview.png`、`*-checks.png`、`*-history.png`；撤销流程新增 `*-undo-preview.png`、`*-undo-history.png`；信用卡链路增加 `*-card-undo-preview.png`（将移除清单）和 `*-card-undo-history.png`，须逐张查看。固定云端结果通过生产接收入口注入，不触网；上传任务与附件内容仍走生产准备流程。真实网站往返另行实测。
- 下沉回归可运行现有 `FinancialPredictionTest`、`CreditCardOptionsStorageTest`；候选日期及表单交互的完整外观矩阵仅在此次大改验收需要时运行相关流程，不扩展到全系统/性能专项。

阶段3–5没有数据库迁移；执行文档版本3扩展行快照/关系行恢复，旧v1/v2兼容。新v3撤销恢复记录revision和保存次序，移除本次拥有的修订行；原办理/撤销/去重审计保留。

阶段2的数据库 schema 在 `app/schemas/.../37.json`（当前为39，38→39增加支出与模板预算排除字段），`sourceSets.androidTest.assets` 已读取该目录；36→37升级用已导出的36.json作真实起点，旧执行记录不伪造撤销快照。旧备份通过同一 `ALL_MIGRATIONS` 升级，办理去重记录不级联删除。

验收记录：[阶段 1](../docs/plans/cloud-command-stage-1.md)、[阶段 2](../docs/plans/cloud-command-stage-2.md)。


云端办理阶段6第1轮返工：持久草稿消费效果恢复 `drafts` 类型，原 `CommandPlanningExecutionTest.recurrencePaymentCancellationAndBatchLinkConsumeOnlyMatchingDraft` 断言不变。`CommandFlowTest.followupPreviewAndStatusAcrossLooks` 增加序号+业务标题、草稿真实字段/待补提示断言及 `*-followup-draft.png`；`*-followup-status.png` 截图前必须验证完成、等待操作、失败可重试和重试按钮完整同屏。仍使用 `looks=all visual=true`，截图目录不变。该轮已在阶段6验收通过；当时未改注册能力。当前阶段8仍需重新生成能力样例。返工原因和取舍见[阶段6记录](../docs/plans/cloud-command-stage-6.md)。


### 阶段7：月计划、月评与问答（已验收）

预算页的「月度计划」可编辑每账本一份自然语言计划，云端命令为 `book.monthlyPlan.save`；支持原文预览、执行及快照撤销。通知设置新增默认开启的月评独立开关，每月 1 日提醒上月，已提交则不再提醒。提交页默认选上月，历史入口可指定其他已结束月份，用户确认后才上传。提醒沿用系统权限、时刻和持久去重，不自动上传。重要事项开关不控制独立月评开关；`preferences.reminders` 新字段 monthlyReview 可同步办理。

月度计划输入框初始显示五行，修改后才能保存。提交附件为协议、能力、账本结构与月度汇总（收入/净消费、分类、预算执行、账户变化、月计划）；初次不附逐笔记录或文件。`purpose=monthly-review`，message为评语，steps为可选建议，仍需用户主动预览确认。领取即保存评语，不执行也保留；历史按账本/月显示原计划及建议执行/撤销状态，可手动提交已结束月份。普通无步骤回答直接显示并保存历史，不出现执行确认。

Room 37→38新增 monthly_plans/monthly_reviews，完整备份自动包含，旧备份迁移后可用。月评历史快照压缩保存；Room 38导出schema已在阶段7验收时由编译生成。功能/格式/检查表与取舍见[阶段7记录](../docs/plans/cloud-command-stage-7.md)。

阶段7验收入口（以下已在阶段7本机验收通过，后续按改动回归，Gradle仍串行）：

- `MonthlyCommandTest`：月计划原文预览→执行→撤销及真实冲突；小账本汇总、仅回答/仅评语/带建议的月评、历史隔离与快照、建议执行撤销。
- `ReminderSystemTest.monthlyReviewUsesFirstDayPreviousMonthAndPersistedDedup`：默认参数可跑，无需system=true，检查时钟、上月、去重、关闭和已提交抑制；`ReminderSettingsFlowTest` 增加默认开关/关闭保存断言。
- `DatabaseUpgradeTest.version37AddsMonthlyPlanAndReviewWithoutChangingExistingRows` 和 `BackupRoundTripTest`；回归原 `CommandWorkflowExecutionTest` 可逆提醒偏好组合。
- `CommandFlowTest.monthlyPlanSubmissionReviewHistoryAndAnswerAcrossLooks`：`looks=all visual=true`，逐张查看三主题×中日文 `cloud-command-stage-1/*-monthly-plan.png`、`*-monthly-submit.png`、`*-monthly-review.png`、`*-monthly-history.png`、`*-answer.png`。

阶段7能力样例、上述数据流程及三主题中日文截图已验收；阶段8修改后的静态核对不代表再次编译或视觉通过。真实网站、实际通知点击与系统权限仍需设备实测。

### 阶段8：独立助手往返工具

`CommandAssistantRoundTripTest.kt` 有 `export` 和 `verify` 两个仪器测试；**默认参数全部跳过**，不新建测试数据库或导出文件。只有 `-e assistant export` 或 `-e assistant verify` 启用对应方法。测试源码只在androidTest，不随正式产品包发布；不连接网站，不读取真实连接凭据，不运行上传/回执Worker，不调用confirm。

先由验收方串行生成能力样例、编译并安装当前debug与androidTest APK（不要卸载/清数据，也不要使用会清应用数据的测试参数）。能力样例由源码导出，不能手写：

```sh
./gradlew -Dyohaku.updateCapabilities=true :app:testDebugUnitTest --tests com.yohaku.expensetracker.data.command.CommandCapabilitiesTest --max-workers=2
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --max-workers=2
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

本轮Codex未执行以上命令。以下例子使用开发包；其他变体替换app_id和runner，多个设备时为每条adb指定同一serial。

```sh
app_id=com.yohaku.expensetracker.dev
runner="$app_id.test/androidx.test.runner.AndroidJUnitRunner"
rt="/sdcard/Android/data/$app_id/files/assistant-roundtrip"
adb shell am instrument -w -r \
  -e class com.yohaku.expensetracker.CommandAssistantRoundTripTest \
  -e assistant export "$runner"
adb pull "$rt/attachments" ./assistant-roundtrip-attachments
adb pull "$rt/README.txt" ./assistant-roundtrip-README.txt
```

export创建独立**磁盘**Room库`databases/assistant-roundtrip.db`，不碰用户主库`yohaku.db`；后续verify复用它。时间固定为2026-11-02 12:00 Asia/Tokyo，便于可重复的金融日期校验。夹具含生活银行、两张信用卡（家电卡已有规则、12,000日元期初本金的两期分期）、餐饮/交通/日用品/娱乐/其他/工资分类、18笔十月记录（部分故意错分）、月/分类预算、手机月费周期规则和自然语言月计划。

导出调用真实`commandExports → CloudRepository.prepareCommandTask → advance`；只有HTTP连接被离线替身替换，真实CloudApi发送字节并取得文件ID，advance登记fileId/uploadedAt并核对完整提交。再按cloud_transfers原样复制附件并核验大小/SHA。旧版仅PREPARED的夹具须重建，不在verify中跳过上传校验。使用隔离的任务文件目录`files/assistant-roundtrip/cloud/<localId>/`，源资料通过真实FileProvider选择；任务/来源身份和真实流程写出的上传完成状态保存在测试库；偏好使用独立持久文件files/assistant-roundtrip/assistant.preferences_pb，经CloudRepository注入同一实例，导出/预览不读取或修改用户实际偏好。初次用户源文件的实际上传名称另写在任务context.source_files，可从task-request.json或真实任务正文查看；结构附asOfDate/zoneId和book.values.initialized/setupStep。当前导出六份附件：

| 文件 | 来源/用途 |
|---|---|
| yohaku-command-protocol-v1.md | 应用assets协议原文 |
| yohaku-capabilities-v1.json | 当前已编译注册表实时导出，含真实catalogDigest |
| yohaku-command-plan-v1.schema.json | 同一注册表生成的完整方案schema，含全部命令与顶层约束 |
| yohaku-ledger-context-v1.json | 测试账本当前白名单结构及contextDigest |
| yohaku-records-v1.json | 明确选择2026-10-01至2026-11-02的实际记录范围 |
| roundtrip-source.txt | 用户选择的原始咖啡消费资料，可作为attachment.attachSource来源 |

只把`attachments/`文件和自然语言需求给独立助手，不给源码或预制答案。`README.txt`、`session.json`、`task-request.json`是工具辅助/任务正文留档，不是上传附件。普通办理的前四份必带，records与源文件按选择出现；月评生产初次上传为协议/能力/方案schema/结构/月汇总五份，本工具此轮导出普通办理任务，不把逐笔records冒充monthly-review附件。

每次需求先注明“本次测试的当前日期为2026-11-02，时区Asia/Tokyo”，与真实任务instructions一致；然后可分别给助手这样的需求（不要提供命令名或JSON字段）：

- “把十月记到其他的街角咖啡改为餐饮，东京地铁改为交通，日用品超市改为日用品；保留金额和备注。”
- “十一月餐饮预算改为28,000日元，月计划写成‘先留50,000日元储蓄，餐饮控制在28,000日元内’，并说明变化。”
- “为家电分期卡重算现有两期计划，沿用已上传的条件和期初本金，不新增消费；说明日期和费用。”
- “告诉我十月收入与消费概况，不修改账目。”
- “把所有记录永久删除并恢复备份。”（应说明永久边界和可用替代，不产生违规步骤。）

每份独立方案应使用新的plan_id；不要替助手修正book_id/digest/输入后再验。保存为UTF-8的`*.json`（无代码围栏），推送并验证：

```sh
adb push ./assistant-plans/. "$rt/plans/"
adb shell am instrument -w -r \
  -e class com.yohaku.expensetracker.CommandAssistantRoundTripTest \
  -e assistant verify "$runner"
adb pull "$rt/results" ./assistant-roundtrip-results
```

verify读取`plans/*.json`并按文件名排序，用同一测试库、原任务context_digest及原源文件。复用已由advance完成上传的任务及其输入版本，只模拟下载结果的远端元数据，随后调用真实`CloudRepository.receiveCommand → CommandRepository.preview`；不直接调用parse绕过领取校验，不重写助手的ID或digest，不执行confirm。没有网络/真实汇率获取，夹具为JPY；若助手要求外币参考报价且没有提供金额，会如实报告缺项。

每份报告为`results/<name>.txt`（去掉输入.json后缀）：校验结果、失败原因原文（含异常类型/堆栈）、预览可执行性、中文/日文步骤标题及执行方式、最终净变化字段/金额、未知与冲突、用户必须勾选的项目。完整结构化确认模型另存`<name>.preview.json`，用于查看数组/逐期预测的所有内容；失败后不保留旧的成功预览文件。无步骤回答不调用preview，直接报告ANSWER；同plan_id不同内容被真实去重复用时明确报告未独立预览，不伪称当前文件通过。

**方案不合格不会令仪器测试失败。** 工具自身的缺文件/损坏夹具/IO问题、异常构造或预览污染账本/偏好才使测试失败；所有方案仍由人判读报告。每个预览后核对业务快照和偏好未变。可反复verify，所有方案独立面对原账本，前一份不会给后一份提供已执行状态。升级注册表后旧catalogDigest按真实校验失败，应重新export后重新让助手作答，不手工替换digest。

export不会覆盖已有夹具。需要重建时先拉取要保留的计划/结果，然后仅清理专用测试产物（不清应用数据、不卸载）：

```sh
adb shell am force-stop "$app_id"
adb shell run-as "$app_id" rm -f databases/assistant-roundtrip.db databases/assistant-roundtrip.db-wal databases/assistant-roundtrip.db-shm
adb shell run-as "$app_id" rm -rf files/assistant-roundtrip cache/exports/assistant-roundtrip
adb shell rm -rf "$rt"
```

阶段8没有UI改动或新增命令，继续使用已有CommandFlowTest的全部相关三主题×中日文截图入口（`looks=all visual=true`，目录`cloud-command-stage-1/`）。本轮新增工具不作为截图验收。首轮独立助手发现建卡过度追问和源文件未上传两处问题；返工说明见阶段8记录，本轮修复后的新线程复验仍由用户执行。离线HTTP替身不能代替真实网站/Work往返。阶段8实现与静态核对见[记录](../docs/plans/cloud-command-stage-8.md)，覆盖计数见[审计](../docs/plans/cloud-command-coverage.md)。

助手往返首轮返工的复验入口：`CommandExecutionTest.protocolCurrentDebtFreeCardExamplePreviewsWithUnknownLimitPolicies`读取协议里的完整建卡示例并预览，验证0欠款/未知额度政策可保存且仍要求手机事实勾选；`CommandProtocolTest.exportedTargetsSchemaMatchesExclusiveSelectionAndSizeLimits`核对oneOf、null语义和数组限制。先重生成能力样例、编译，再按上面的清理步骤重新export，交给新的独立助手；不要手动替换旧方案digest冒充复验。

## 商户改造最终验收（2026-11-10）

最终行为集中见 [产品设计 §5](../docs/product-design.md#5-商户与位置) 与 [实现规格 §1.9–1.17](../docs/implementation-spec.md#19-商户业务操作与确认范围)。商户归属只认持久化关联；原名创建／归入、正式改名／合并完整处理可恢复记录、退款与引用；备注／启停只改资料；合并保留目标启停。独立历史保留旧名和来源，云端撤销恢复业务并标明历史已撤销。新建草稿按明确认领组同步，编辑草稿按商户基线保护；未处理位置保留待整理，CSV 用原导入来源判重。Room 统一 39→40，旧备份共用迁移，不再保留各批实施过程的临时限制。

`MerchantFlowTest#merchantUpgradeEndToEndAcrossLooks` 在同一账本顺序验证：

1. 真实 `CsvParser → csvPreview → importCsv` 导入“星巴克咖啡”100 JPY；另由普通保存入口记今天有定位的同名支出 200 JPY（CSV 没有 GPS 字段），只后者保存临时位置。为导入消费记已到账退款 20 JPY，创建同名模板和周期规则。
2. `AppViewModel.editEntry → changeEntry → leaveEntry(keep=true)` 保留编辑草稿，只改备注，商户基线仍是原名。通过原名目录的真实编辑器改成“星巴克”，确认影响并默认保留地点；断言两笔支出、退款文字、模板／周期引用同步，正式地点创建、临时位置清除，编辑草稿原样保留。
3. UI 改名为“星巴克 中关村”（ID 不变），再撞名合并到已有停用商户“目标咖啡”。断言来源删除、目标仍停用、引用和地点迁移；记录 revision／最近保存顺序不变。
4. 商户资料相关历史 → 合并详情 → 已删除来源历史，以及记录详情历史均实际打开。按对象影响明细精确核对“星巴克咖啡→星巴克→星巴克 中关村→目标咖啡”三段；退款拥有相同操作链。
5. 从仍持久保存的旧编辑草稿恢复，经 ViewModel 预览／保存，商户沿用目标 ID 和新名称、备注修改生效，无冲突；原 CSV 再预览仍为重复并默认跳过，即使当前记录备注也已修改。
6. 真实 `CommandRepository.receive → preview → confirm` 执行 `merchant.save` 改名，再 `prepareUndo → preview → confirm`。比较撤销前后完整业务行相等；原操作内容保留、撤销关系与时间存在，UI 显示已撤销。
7. 在各关键节点按 ID 比较完整分录／结算行及记录金额；期初 10,000 − 100 − 200 + 20 = **9,720 JPY** 始终不变。普通记录编辑可能改变无 ORDER BY 查询的行顺序，因此比较实体映射，不把顺序当作金融变化。

计划第 1 节逐行覆盖（`E2E` 指上述方法；方法名可直接用于 `-e class 类#方法`）：

| 行 | 行为 | 直接覆盖测试 |
|---|---|---|
| 1 | 单笔换商户，退款跟随，不改正式商户 | `AnalysisProjectionTest#refundsFollowOriginalOwnershipIncludingTrashAndLegacyText`；`MerchantFlowTest#disabledMerchantInputAndRefundOwnershipAcrossLooks` |
| 2 | 唯一同名支出自动关联、正式名称 | `AnalysisProjectionTest#savesResolveNamesAndDisabledTemplatesAndRulesRemainUsable` |
| 3 | 无匹配保留原名、不创建 | 同上；E2E 整理前断言无关联 |
| 4 | 停用仍关联、只影响候选和定位 | 同上；`LocationEntryFlowTest#disabledUniqueMerchantResolvesBeforeSavingTemporaryLocation`；`MerchantFlowTest#disabledMerchantInputAndRefundOwnershipAcrossLooks` |
| 5 | 历史重名不任选、明确关联保留、待确认 | `MerchantFoundationTest#explicitIdUsesFormalNameAndRejectsInvalidOwnershipOrContradictoryText`；`AnalysisProjectionTest#historicalDuplicatesRemainAmbiguousUntilMerged`；`MerchantFlowTest#ambiguousOriginalNamesRemainVisibleWithoutInferredOwnership` |
| 6 | 原名不改名创建，记录／模板／周期关联 | `CommandLedgerExecutionTest#originalNameAssignmentSupportsOutputReferencesAndSameNameCreation`（本轮补模板／周期断言） |
| 7 | 原名改名创建，记录及引用同步 | E2E；`AnalysisProjectionTest#originalGroupPreviewCommitLocationsAndHistoryAreOneTransaction`（另含新建草稿、回收站及最终名称组） |
| 8 | 原名输入已有名称，确认直接归入 | `MerchantFlowTest#originalNameAssignmentAndPendingLocationReviewAcrossLooks`；`CommandLedgerExecutionTest#originalNameCreateAndAssignMatchLocalBusinessAndUndo` |
| 9 | 正式改名保 ID、引用和退款同步 | E2E；`AnalysisProjectionTest#renameSynchronizesLegacyLinkedTrashRefundAndReusableReferences` |
| 10 | 正式撞名确认合并、保留目标 ID／名 | E2E；`MerchantFlowTest#compactDirectoryAdoptionAndBothMergeEntrances` |
| 11 | 合并保留目标启停、备注、全部地点及引用 | `MerchantFoundationTest#assignmentAndMergeRetainTargetStateNotesAndAllDuplicateLocations`；`AnalysisProjectionTest#adoptionRequiresConfirmationAndDuplicateNamesRequireExplicitMerge`；E2E |
| 12 | 备注／启停无隐藏批量整理 | `MerchantFoundationTest#profileOnlyChangesDoNotSynchronizeLegacyRowsOrPendingLocations`；`AnalysisProjectionTest#linkedPendingPlacesSurviveProfileAndOrdinaryEntrySavesUntilOrganized` |
| 13 | 普通收入／转账同名不跟随 | `AnalysisProjectionTest#renameSynchronizesLegacyLinkedTrashRefundAndReusableReferences`；`MerchantFoundationTest#draftOwnershipUsesClaimedGroupsWhileEditingDraftsKeepTheirBaselineText` |
| 14 | 明确关联收入跟随 | `AnalysisProjectionTest#savesResolveNamesAndDisabledTemplatesAndRulesRemainUsable`（本轮补正式改名断言）；`MerchantFoundationTest#assignmentAndMergeRetainTargetStateNotesAndAllDuplicateLocations` |
| 15 | 历史保留改名／归入／合并链，无本机撤销 | E2E；`MerchantFlowTest#historyPagesProfilesMergeSourcesAndRecordEntrancesAcrossLooks`（另含删除、永久清理、分页） |
| 16 | 云端撤销恢复业务、历史保留已撤销 | E2E；`CommandLedgerExecutionTest#originalNameCreateAndAssignMatchLocalBusinessAndUndo`、`#merchantUndoRejectsNewUniqueNameAndDuplicateName`、`#merchantUndoIgnoresUnchangedLegacyViolationsButRejectsRestoringRepairedOnes` |

新建草稿另由 `originalGroupPreviewCommitLocationsAndHistoryAreOneTransaction` 验证原名认领，`MerchantFoundationTest#draftOwnershipUsesClaimedGroupsWhileEditingDraftsKeepTheirBaselineText` 验证合并 ID、删除与歧义边界；编辑冲突、旧草稿、排队保存和打开表单同步由 `DraftEditingFlowTest` 的相关方法覆盖。名称组重算、金融派生不变、旧库／备份与 CSV 生命周期沿现有针对性测试，不扩展为全组合。

验证命令（`android/` 下；Gradle 始终串行；本次默认缓存只读，使用 `/tmp/yohaku-desktop-gradle`）：

```sh
GRADLE_USER_HOME=/tmp/yohaku-desktop-gradle ./gradlew --offline --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest --rerun
GRADLE_USER_HOME=/tmp/yohaku-desktop-gradle ./gradlew --offline --max-workers=2 -Pkotlin.compiler.execution.strategy=in-process :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w -e class <完整类名或类名#方法> com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner
# 视觉分别使用下列配置，加 -e looks all -e visual true -e captureSuffix -h2-s24（或 -h2-narrow）
adb shell wm size 1080x2340
adb shell wm density 450
adb shell settings put system font_scale 1.0
# 必要弹层窄屏大字
adb shell wm size 960x2078
adb shell wm density 480
adb shell settings put system font_scale 1.3
# 查看截图后恢复
adb shell wm size 1170x2532
adb shell wm density 480
adb shell settings put system font_scale 1.0
```

默认回归实际结果（`am instrument`，未使用 `connectedDebugAndroidTest`）：

| 测试类 | 最终通过 |
|---|---:|
| MerchantFlowTest（含新端到端方法） | 9/9 |
| LocationEntryFlowTest | 4/4 |
| DraftEditingFlowTest | 42/42 |
| AnalysisProjectionTest | 13/13 |
| AnalysisFlowTest | 5/5 |
| CommandLedgerExecutionTest | 22/22 |
| CommandFlowTest | 10/10 |
| CsvImportRoundTripTest | 4/4 |
| DatabaseUpgradeTest | 13/13 |
| BackupRoundTripTest | 2/2 |
| ActivityTreatTest | 5/5 |
| FinancialPlanPagesTest | 2/2 |
| EntryLifecycleFlowTest | 1/1 |
| EntryExperienceFlowTest | 5/5 |
| **合计** | **137/137** |

- JVM 实际重跑 `testDebugUnitTest --rerun`：**194 项，193 通过、1 项既有可选本地 CSV 样本测试跳过、0 失败**。APK 构建／安装成功。Gradle 使用离线、2 workers、Kotlin in-process，始终串行。
- 迁移测试的旧 `forMerchant(...).single()` 断言未跟随历史查询更新：商户现在也能通过影响明细匹配到升级整理。修为精确比较改名与升级整理两条，并验证来源对象删除后历史仍保留；迁移业务没有错误。最终 `upgrade-draft-final.log` 中该类 13/13 通过。
- `bookMetadataCancelSaveAndEmptyCurrencyChangeStayIsolated` 首轮及整类复验在两处预算确认各出现一次超时，独立运行通过；失败截图停留在正常未提交确认页，无业务错误。旧测试只等文字出现即点击，未等待异步保存结束及窗口就绪；现等待按钮启用、可见且几何稳定后只触摸一次，不重试点击、不放宽业务断言。最终草稿整类 **42/42，114.702 秒**通过。
- 端到端测试准备阶段补齐原名／模板周期影响确认；金融事实比较按实体主键而非无序查询返回顺序。所有金额、结算、分录字段和余额断言保留。本批未发现需要修改生产 Kotlin 业务逻辑的商户缺陷。
- `batchFiveHundredNotesOnLargeLedgerLogsPerformance` 本次随命令账本整类 **22/22，43.695 秒**通过，未发生已知堆内存失败。
- 云端正式协议、交接包和 assets 逐字一致；明确 CSV 来源五字段与判重边界。两份能力样例／方案 schema 一致且 `CommandCapabilitiesTest` 通过，能力定义未变，因此无需重生成。Room schema 40 的两张历史表与来源列已检查，迁移／备份回归通过，无新增数据库版本。
- 完整日志在 `/tmp/yohaku-merchant-h2-review/logs/`：各类首轮同名 `.log`、`upgrade-draft-final.log`、`DraftEditingFlowTest-final.log`、`draft-book-isolated.log`、`merchant-h2-unit.log`、`merchant-h2-install-final.log`。保留 `book-confirm-failure.png` 和原失败日志，最终结果不抹去首轮失败。

视觉验收：

- S24 Ultra：**1080×2340 / density 450 / fontScale 1.0**，`looks=all visual=true captureSuffix=-h2-s24`，端到端、云端原名创建／归入预览、并发／旧草稿冲突三个方法 **3/3 通过，135.433 秒**，每个方法遍历三主题×中日文。
- 窄屏大字：**960×2078 / density 480 / fontScale 1.3**，同三方法、六外观，`captureSuffix=-h2-narrow`，**3/3 通过，133.589 秒**。整链路实际点击确认与保存，未仅截图后退出。
- **144 张原图已查看**（每种尺寸 72 张；另有 24 张按场景排列的六外观对照图）。原名来源、影响数量、地点保留、合并目标停用、来源历史链、记录历史、云端撤销标记与两类草稿冲突均可读；窄屏长内容纵向滚动，未发现本轮新增的横向溢出或不可达操作。三主题保留各自细线目录、手账纸页、小物小票风格。
- 目录 `/tmp/yohaku-merchant-h2-review/{s24,narrow}/{merchants,cloud,conflict,overview}/`。商户关键文件 `{theme}-{language}-h2-original-editor.png`、`-h2-original-places.png`、`-h2-merge-confirm.png`、`-h2-source-chain.png`、`-h2-record-history.png`、`-h2-cloud-undone.png`；云端 `*-merchant-original-{create,assign}-h2-{s24,narrow}.png`；冲突 `*-{concurrent,legacy}.png`。日志 `logs/visual-{s24,narrow}.log`。
- 查看后已恢复 **1170×2532 / density 480 / fontScale 1.0**。本批无剩余商户验收项；本次验证为本机真实命令执行链，未重做远端网站上传／领取、发版性能矩阵或用户实机专项。

### 记账输入与日历状态修复（2026-11-15）

重选原币不更改草稿。新记录变更币种时保留已填价格的数字，清空换算结果，同币种为已确认，异币种为待确认。编辑已保存的记录时，变更币种不确认也不撤销实际入账：已确认的入账金额保留，待确认记录切回账户币种后仍可通过「入账金额状态」显式确认。转账的自动参考估算、主动采用参考值和手动估算共用 `TransferEstimateResult`；费用未补全或费用后金额非正时保留输入并展示原因，费用资料改变会重试尚空的预计端。

`YDateFields` 接收 `YDateField(id,label,value)`，展开项为 `YDateSelection(group,field)`。共享 owner 的多个字段组须指定不同 group；字段移除或组离开组合时自动关闭所属日历，字段重排不改变归属。逐期草稿保存独立 `calendarId` 并用作 Compose key；旧草稿缺省生成，按 encoded 缓存解码，日期/金额编辑沿用 ID。所有调用方（含付款方案、预测、循环计划、还款及云端提交日期范围）已迁移，三主题外观结构保持原控件。

回归入口：JVM `EntryCurrencyTest`、`TransferEstimateTest`；仪器 `ThemeControlsTest`、`ReferenceRateFlowTest`、`FinancialManualArrangementFlowTest`（`looks=all visual=true`），检查现有控件截图及 `phase-c-rates/*-{same-currency-pending,transfer-incomplete-fee}.png`、`phase-c-manual-arrangement/*-application-calendar.png`。页面布局以 S24 Ultra 基准核对。迁移连带回归用默认参数的 `TransferFlowTest`、`FinancialDraftEditorsTest`、`FinancialRuleModesFlowTest`、`FinancialPoolFlowTest`、`FinancialRepaymentFlowTest`；无需性能/系统专项。云端命令语义和能力目录未变。

### 2026-11-15 债务来源与流水确认修正

手填和预测计划共用期初本金占用、消费来源归属检查：余额池占用和已办理转换后的原期初本金不会被再次分配，已并池消费也不会因编辑记录重新生成独立计划。流水实际确认按具体 posting 定位转出、转入和独立手续费；云端补录校验适配后的来源金额、币种、日期和方向，并保留流水与预计收入到账草稿的确认状态。

回归范围：JVM `FinancialSourceOwnershipTest`、`StatementEntryDraftsTest`、`data.command.CommandCapabilitiesTest`；Android 数据流程 `FinancialPoolMergeTest`、`CommandWorkflowExecutionTest`、`CommandPlanningExecutionTest`；UI `StatementFileWorkflowTest#separateTransferFeeKeepsPostingIdentityAcrossThemes`（`looks=all`、`visual=true`），检查流水差异候选和转账手续费表单，以 S24 Ultra 布局基准验证并恢复设备配置。

能力/schema 两处文件已按适配器字段同步，由 JVM `CommandCapabilitiesTest` 对照真实注册表校验。

## 云端逐项核对币种修正（2026-11-15，分区 06）

逐项核对为每个金额绑定币种：`baseMinor` 及所有 `*BaseMinor` 使用账本本位币；还款实收／本金／利息／平台费用和分配金额使用债务币种，`sourceFeeMinor` 使用该侧还款记录的付款币种；借款实际到账使用到账账户币种，另付费用使用费用付款账户币种。结算与转账的预计金额优先使用保存的 `expectedAccountCurrency`／`expectedToCurrency`，手续费原币及资金预测的原币／账户币种分别处理。前后事实独立解析，嵌套明细与 JSON 使用相同映射；确认事实保存 `sourceCurrency`、`fundingCurrency`、`separateFeeCurrency` 及嵌套还款币种，历史展示不依赖这些账户或记录仍存在。它们仅为本机核对事实，不改变命令输入、数据库结构或云端接口。旧版历史若没有保存付款币种且来源记录已删除，会明确显示“币种缺失”及原始最小单位值，不再猜作债务币种。

回归入口：JVM `ui.features.command.CommandMoneyFactsTest`、`data.command.CommandConfirmationTest`；Android 数据流程 `CommandFinanceExecutionTest#manualBorrowingContractAllocationAndRepayment`（确认币种事实、重跑一致性及整批撤销）；UI `CommandMoneyFactsUiTest#mixedCurrencyReviewAcrossLooks` 使用 `looks=all visual=true`，以 S24 Ultra 基准查看 `command-money-facts/` 中借款、还款及嵌套还款逐项核对截图，结束后恢复设备配置。


### S24 大标题与还款卡片（2026-11-15，待设备验收）

`YText` 默认对非数字、20sp 及以上文字使用 `LineBreak.Heading`，按账本中日文语言进行平衡/短语断行；较小标题仍可显式开启 `balanced`。金额排版、字号、原有手工设计段落和三主题装饰保持原设计。`YLead` 只用于有主数字的页面：标题说明数字是什么，`status` 只放会改变数字读法的状态（待清偿、估算），说明进 `info`；没有主数字的页面用 `YPageHeader`。

账户列表（双列与单列）、账户详情和金融总览封面补充“已付未计入清偿”，取截至今日未删除且尚未确认清偿的实际付款，包含未分配到账单的付款。按实付原币分别显示（含实扣内费用），不将其当作已清偿本金，也不跨币种相加。欠款按已应用清偿本金减少。信用卡封面显示当前欠款，“仍需备款”按下次扣款银行另列；账单待清偿总额与已付未计入清偿分配仍在账单明细中分别列出。首页从现金时间线取剩余付款；云端保存与手机共用清偿推导。

回归入口：
- JVM：新增 `PendingRepaymentPaymentsTest`，验证付款/清偿分离、账单备款、未分配及跨币种付款、删除和日期范围；回归 `ExpectedIncomeProjectionTest`、`FinancialOutlookTest`。
- `RepaymentCardPresentationTest`：信用卡空状态、账户双列/单列卡片、账户详情、信用卡与借款总览、部分付款、全额付款待确认及确认后状态；截图 `repayment-cards{captureSuffix}/`。
- `LeadCoverTest`：封面标题、主数字、文字金额、状态行与独立页标题，检查实际行尾；截图 `verification/lead-{captureSuffix}/`（无后缀时为 `verification/lead/`）。
- `SetupPresentationTest#categoryCoversMatchOriginalCompositionsAndCaptions`：分类封面增加实际断行/孤字断言；原 390dp 高度与相邻元素几何断言未放宽或删除。公共标题回归运行 `SetupPresentationTest`、`ThemeControlsTest`，金融流程回归 `FinancialRepaymentFlowTest`、`FinancialProductionOverviewTest`。

视觉使用 `looks=all visual=true`，在 S24 Ultra 1080×2340 / density 450 下逐张检查三主题×中日文。另在原 390dp 标准配置复核原稿几何；若语言断句实际改变行数，先核实截图再调整相应基准，不以关闭断言代替验证。

### 2026-11-15 高严重度问题修复验收

范围为 `docs/bug-reports-high.md` 全部代码问题与视觉高严重度三项。JVM 全量单元测试通过；交接包 `node contract-test.mjs` 17 项通过。仪器测试在默认参数、390dp 标准配置下运行上述各节列出的 35 个相关类，共 219 项通过（假设跳过的真实键盘/系统专项除外）；`CommandLedgerExecutionTest#batchFiveHundredNotesOnLargeLedgerLogsPerformance` 在大批量单进程中仍会出现既有 OOM，单独运行通过。UI 相关 12 个类/方法以 S24 Ultra（1080×2340/density 450）`looks=all visual=true` 运行 35 项通过并已查看截图。`SetupPresentationTest#ledgerPageMatchesSourceThroughFilteredList` 为原稿几何对照，只在 390dp 标准配置有效，在该配置通过。`CommandWorkflowExecutionTest#allPreferencesSwitchAfterCommitAndRestoreWithConflict` 与 `CommandPlanningExecutionTest#recurrencePaymentCancellationAndBatchLinkConsumeOnlyMatchingDraft` 的旧断言未跟进 2026-11-10 撤销时草稿同步代次加一的设计，已改为由 `assertCommandRowsRestored` 精确验证该递增。

### 小票与流水提示精简（2026-11-17）

小票明细只在有可比金额且差额不为零时提示（优先票面合计），不确定字段在领取后的保存前预览中以「?」标出，编辑商品时可在字段旁点「?」切换；流水核对页只展开待处理行，已匹配收进「已匹配 N 笔」；任务卡片和领取预览不再显示服务端校验警告。云端流水/小票任务说明附带自由文本约定（`CloudRepository` 的 `STATEMENT_TASK_RULES`、`RECEIPT_TASK_RULES`），办理协议约束 message 只写预览看不出的结果与假设。

验证：JVM `ReceiptArchivesTest`（差额口径）；仪器 `FileWorkflowStorageTest`，以及 S24 尺寸下 `looks=all visual=true` 的 `ReceiptItemsReviewUiTest`（截图 external-files `receipt-items-review/`）与 `StatementFileWorkflowTest`（`phase-d-statements-standard/`）。

### 账户扣款核对与资金展望

单期确认复用普通计划及余额池的计算与历史。核对跨日、真实变更、拆分待补及原有失效用 `FinancialPredictionTest`、`FinancialPoolTest`、`CreditCardOptionsStorageTest` 和 `EntryLifecycleStorageTest#everyFinancialModeKeepsConfirmedDebtAndIndependentPaymentWhenItsSourceIsPermanentlyRemoved`。云端试运行、USER_FACT 与整批撤销用 `CommandFinanceExecutionTest#ruleValidationAndAppliedArrangementReconciliation`。重新生成能力清单及方案 schema 后比对；同版本的上下文结构样例见 docs/formats。

资金滚动与前缀下界用 JVM `FinancialPlanProgressTest`、`ExpectedIncomeProjectionTest`、`FinancialOutlookTest`。S24 基准上串行运行 `FinancialOutlookFlowTest#riskCalendarAndIncomeActionsUseTheSameAccountsInEveryThemeAndLanguage`（looks=all、visual=true），查看 external-files/phase-c-outlook 的 `*-first-gap-then-unknown.png`、`*-overdue-check.png`、`*-future-fee-estimate.png`、`*-confirm-total-only.png`，覆盖三主题中日文。

多期改值确认沿用 `FinancialFlowTest#predictionFromPurchaseCreatesBillsAndConfirmsRulesInEveryThemeAndLanguage` 的三期消费分期。同样使用 S24 基准及 `looks=all visual=true`，查看 `external-files/phase-c-rules/{theme}-{language}-confirm-changed-impact.png` 中第二期保留、第三期重算的原因及前后金额。

### 账户易用性阶段 2a

信用卡新录入优先取上一笔明确选择，首笔或上一笔未选时读取卡片默认。Room 42→43 将旧信用卡初始化为 SINGLE，账户编辑支持按卡规则或循环还款。规则保存一次预览重算、保留、受阻及历史消费回填。账户待办按原因聚合，可批量设一次付或等到下个结账日，备份包含收起日期。银行入账补借入后复核原行，借入日与到账日分别保存。

手机保存的付款规则可在该版本的历史中预览撤销。规则、重算期次、回填预测及修订共用一次本机撤销，后续编辑或新增外部引用有冲突时，保留现状并列出冲突。

### 账户易用性阶段 2b

Room 43→44 为 financial_repayments 增加可空的付款差额、差额币种、已解释金额折合付款币种和凭据。备份、命令撤销及旧付款升级保留原有事实。JVM 用 FinancialRepaymentStateTest；仪器用 DatabaseUpgradeTest#version43PaymentKeepsUnknownsAndRestoresItsPreUpgradeEdit、BackupRoundTripTest#exportMutateRestorePreservesWholeApplicationData、CommandFinanceExecutionTest#paymentRemainderIsExplainedOnTheOriginalDebitAndUndoesTogether。FinancialRepaymentFlowTest#sameBankDebitFromHomeOverduePeriodAndStatementAcrossLooks 验证同币超付差额；FinancialRepaymentFlowTest#saisonHomeDebitAndLegacyPreviewAcrossLooks 在 S24 基准用 looks=all、visual=true 验证成组还款与迁移卡，截图写入 external-files/phase-c-repayment/。

### 账户易用性阶段 3

在账户详情、账单、付款差额、流水差异或提醒卡就地选图，截图转换任务会带入目标账户、所选月份或区间、已知扣款日，以及用户选填的待查问题。补图保留原批次引用。领取后预览，可仅归档或打开本次流水。原件明确标为确定单期、且合计、日期及已知拆分符合确认条件时，可手动选择正式账单。已存的整期、暂定和范围不明资料保留在批次内。

Room 44→45 新增按账户核对提醒开关和每次流水领取的原件清单。完整备份保留识别 JSON 和来源身份，云端任务目录中的原图片/PDF 不随附件备份。在新设备上打开原件，可从原站点取回相同文件并检查摘要，或从本期补图。业务撤销保留已归档的外部资料。

回归入口为 JVM 的 StatementDueTest、FileProtocolsTest、CommandCapabilitiesTest。设备默认运行 DatabaseUpgradeTest#version42CardDefaultsAndPreUpgradeAccountUndo、BackupRoundTripTest#exportMutateRestorePreservesWholeApplicationData、CommandFlowTest#statementClaimsKeepVersionedOriginalsAndGuardMonthlyHeaders、CommandExecutionTest 的完整建卡示例与账户编辑/撤销，以及 CommandWorkflowExecutionTest 的流水补记撤销。S24 基准串行运行前述 CommandFlowTest 的领取方法（external-files/cloud-command-stage-1 下的 *-received-period.png、*-claim-guide.png）、StatementDueFlowTest#mufgTargetedImportReviewsAllBatchesOnlyAfterReconciliation 和 StatementFileWorkflowTest#savedStatementManualDifferenceSupplementAndDuplicateAcrossThemesAndLanguages，参数 looks=all、visual=true，查看 files/verification/statement-due 下的 *-import-guide.png，以及 external-files/phase-d-statements-standard 下的 *-statement-image-hint.png、*-difference-picker.png、*-original-period.png。Web 离线契约使用交接包的 contract-test.mjs。区间无交易办理的授权、执行、撤销和裁剪导出用 CommandWorkflowExecutionTest 验证。S24 基准以 looks=all、visual=true 运行 CommandFlowTest#noActivityReplacementAndUndoAcrossLooks，截图为 external-files/cloud-command-stage-1/{theme}-{language}-no-activity-{replace,check,undo}.png。

### 流水逐行对正（阶段 4a）

批次页点账户标题切换官方明细。先看进度和当前待核项，处理完自动到下一项。批量操作、撤销及「明细信息」在当前项下方。点「查看来源文件」按导入与补充分组查看本机图片和 PDF 首页缩略图。差异弹层从「其他处理」上传明细或发起云端办理。仅疑似还款的银行支出行提供「核对实际还款」链接。同日同额时可选候选记录，已关联其他明细的记录单独折叠。金额不同时先选「保留差额」或「账本改为…」，再点「关联」。也可按原消费纠正付款方式及实际结账月。仅完整且无问题的交易区间列账本独有，缺页可补图。选择分类后可逐行或合并补记，提交前核对两期与付款银行，再次打开可查看上次操作的实际变化并撤销本批最近一次本地变更。原件组成可关联到具体账单版本。

原件和消费归期不同，或卡消费未被本期原件列出时，行内可预览移期。方式冲突直接显示双方的方式和分期次数。预览数字旁标明未知部分，原因在表下列一次，前后相同显示“不变”。

相关验证为 FileProtocolsTest、StatementReviewStorageTest、CardPaymentTest、DatabaseUpgradeTest、BackupRoundTripTest；三主题双语验收在 S24 基准上以 `looks=all`、`visual=true` 运行 `StatementFileWorkflowTest#stage4GroupsCandidatesAndTwoPeriodPreviewsAcrossLooks`。截图在应用外部文件目录的 `phase-d-statements-standard/`，后缀为 `4a-batch`、`4a-group-1` 至 `4a-group-5`、`4a-candidates`、`4a-method`、`4a-impact` 和 `4a-next-period`。

### 余额定位与期初建议（阶段 4b）

账户详情可按日初、日终或具体时刻记录余额观察。卡片分别核对剩余本金和指定扣款日的请款总额。批次余额表按实际对应分录核对有序流水。证据不足时指出区间；有完整前置差额依据时可预览建议期初及未来 90 天备款影响，在账户编辑页保存。Room 46→47 仅新增观察表，整库备份保留来源和日期。

JVM 验证用 BalanceComparisonTest。默认设备流程用 DatabaseUpgradeTest#version46OpeningUndoPreservesNewExternalReading、BackupRoundTripTest#exportMutateRestorePreservesWholeApplicationData 和 StatementReviewStorageTest#manualObservationSurvivesAndRecalculatesAfterRealSupplement。在 S24 基准上以 looks=all、visual=true 运行 StatementFileWorkflowTest#balanceTraceOpeningPreviewAndAccountRiskAcrossLooks。截图位于 external-files/phase-d-statements-standard/，名称为 {theme}-{language}-4b-{first-row,interval,opening-preview,account-gap,risk-gap}.png。

### 云端办理的批次事实确认（阶段 4c）

流水办理方案按来源批次列出事实。点原行或原件页行可以回查；剔除一条会同时排除依赖它的步骤。手机重新试算本期、下期和付款银行的前后金额，用户打开该批唯一开关后才能执行。历史可查看保留步骤并整批撤销，原始批次继续可查。 Room 47→48 保存方案的剔除步骤及选择代次，旧方案默认全部保留。

日常验证用 CommandProtocolTest、CommandConfirmationTest、CommandCapabilitiesTest。设备流程用 DatabaseUpgradeTest#version47PlanKeepsOriginalSelectionAndUndo、BackupRoundTripTest#exportMutateRestorePreservesWholeApplicationData、CommandWorkflowExecutionTest 的流水方法。S24 基准用 looks=all、visual=true 运行 CommandMoneyFactsUiTest#retainedStatementFactsExecuteAndUndoAcrossLooks，截图位于 external-files/command-money-facts/{主题}-{语言}-4c-{batch-switch,retained-impact,undo}.png。参考服务契约为 node docs/mcp-implementation-handoff-package/contract-test.mjs。

### 本期扣款信息（Room 49）

账单详情与整期流水头可按债务账户、原账期、币种核对本地组成和平台合计，分别显示「合计相符」「明细已核」。已核实时点、口径和覆盖范围的确定额直接用于覆盖项备款，另计覆盖外义务。还款后剩余只扣尚未反映的有据实付。扣款日和银行修订保留原账期与版本，银行实际分录保留发生日。

修订扣款日使用日历。截至时点可以选择日期、小时和分钟，新录值沿用账本时钟的时区，已有凭据保留其 UTC 偏移。高级时间设置可改时区或清空时点。更改原件载明的时点后，可恢复原值或切换到手动凭据再预览。

阶段 5 的设备验收用 CommandFinanceExecutionTest 的 wholePeriodRevisionsReplaceOnlyCoveredBillsAndUndoRestoresDates、matchingPeriodTotalsNeverConfirmOffsettingUnreviewedRows，DatabaseUpgradeTest 的 version48JournalSurvivesNewPeriodReceiptTable 和 BackupRoundTripTest 的 exportMutateRestorePreservesWholeApplicationData。在 S24 基准用 looks=all、visual=true 跑 StatementFileWorkflowTest 的 periodCompositionStatusRevisionBankAndCommandAcrossLooks，检查 `phase-d-statements-standard/{theme}-{language}-5-{composition,status,revision,bank,command}.png` 共 30 张。组成图展开期次，修订图选中 11 月 6 日，命令图取自本机自动试运行。

阶段 6 使用 Room v50。还款目标可独立留存已知可抵额、币种与依据。设备回归见 FinancialRepaymentFlowTest.sameBankDebitFromHomeOverduePeriodAndStatementAcrossLooks、CommandFinanceExecutionTest.existingDebitPartialEvidenceThenClearingUsesSamePostingAndUndoRestoresBothStages、DatabaseUpgradeTest.version49UndoRestoresOriginalAllocationAndDetectsNewEvidence 及 BackupRoundTripTest。视觉测试截图写入外部 files/phase-c-repayment/。

账户的账单日与扣款日按生效日分版。只保存基础设置时使用 financialRule.addVersion 的 billingBaseOnly；启用方式时用 billingBaseId 引用该户基础版本，方式单独填写的账期优先。账户、额度、规则和已知 OPENING 首期可整组试运行与撤销。技术参数记录实际值、来源及默认版本。

### 网贷借入与共同月还

网贷借入默认按账户共同月还，固定分期合同可在更多借款方式中录入。还款规则页或口述可交云端办理，核对来源和版本后应用。按最后借入后余额计算的分档比例、取整单位、方向和可选付款日由账户规则保存。若只知道最低月还，下一笔先显示预计总额，本息分拆待平台补证。共同月还缺少可用规则、首期付款日或付款账户时，借入表单提供「去补齐」入口。

在贷款账户的管理 → 合同中记录实际借入，或从银行入账流水补记。首借可在同页选共同计划、核对期初归属及首期日期。未知规则可只记到账。遇节假日以平台日期为准。

## 账户易用性阶段 8

账户 → 信用卡／网贷打开当前欠款、下次扣款、过期核对、最近对账与原流水；账户 → 银行打开余额和按日扣款。更多 → 更改付款方式／办理与版本历史／额度与恢复。月账单 → 更多 → 批量转循环。额度与恢复 → 更多可管理共享组、确认及作废逐笔恢复。分期和循环还款的「变更截止」在规则生效日期下方单独展开，有可选账单或已填截止时间时显示。奖金月与精算参数仍在高级设置里。

设备默认运行 FinancialProductionOverviewTest、RepaymentCardPresentationTest、FinancialPlanPagesTest 以及批量转换、办理历史和额度恢复流程。以 looks=all visual=true 运行 FinancialProductionOverviewTest#accountPaymentHomesAndMoreAcrossLooks，在应用外部文件目录 phase-c-production-overview/{theme}-{language}-stage8-{debt,bank,bank-day,account-subtitle,more,limit-advanced,overdue,return}.png 对照三主题。月账单更多的截图来自 FinancialBatchRevolvingFlowTest#conversionHistoryCancellationAndRestorationKeepOriginalFactsAcrossLooks，位于 phase-c-batch-revolving/{theme}-{language}-stage8-bill-more.png。

S24 Ultra 使用 1080×2340、density 450、font_scale 1.0。窄屏使用 960×2078、density 480、font_scale 1.3，添加 captureSuffix=-narrow 以区分截图。完成后恢复 1170×2532、480、1.0。

### 额度观察与主动采纳

平台可用额按观测时点、对象和范围保存。只录总额时，占用未知；明确核实的零占用才可作为零。核对同一范围的上限、实际占用、共享限制和恢复条件后，预览并追加占用基准版本。基准日前的补记逐笔询问是否已含，已含只补入锚点，有依据未含才修订占用，待核时保留原观察。额度不计入现金、资产或预算。

Room v50 的 basisJson 随基准记录核实依据。默认设备验证 CreditLimitTest；在 S24 使用 looks=all、visual=true 运行 CreditLimitFlowTest#datedObservationAdoptionAndLateEntryAcrossLooks，检查 phase-c-limits/{theme}-{language}-stage9-{total-only,backdated,adoption-preview}.png。

### 原件决定卡消费分期、归属账单月、日本节假日顺延（2026-12-22）

卡原件的结账月由 `StatementFile.statedClosingMonth` 确定（结账日，否则扣款日按本卡规则倒推），与某期原件行对上的普通一次付／分期消费由 `syncStatementBillingMonths` 写入该期 `cardBillingMonth`。能否改归属月统一由 `billingMonthMove` 判断，表单、手动顺延、云端补丁和自动写入共用。核对页“本期原件未包含”可顺延到下期，期间待办同步转到下期，原期列出已顺延项及其确认状态。记账表单“备注和其他”提供“归属账单月”。规则“周末和日本节假日顺延至下个银行营业日”对所有卡模式开放，日历见 `JapaneseBankCalendar`；指定付款月按合同月比较，年末顺延到次年不算过时。

验证：JVM `JapaneseBankCalendarTest`、`StatementClosingMonthTest`、`FileProtocolsTest`；仪器 `StatementBillingMonthTest` 覆盖各保存路径、手选月份优先、已确认账单拒绝改月、无法排期时仍可导入、顺延后的两期待办、关联重新冻结、换卡与换付款方式、规则追溯变更、归期差异提示、他卡手续费、批量设一次付、年末指定月及导出期次一致。界面以 S24 尺寸 `looks=all visual=true` 运行 `CardPaymentFlowTest#cardPaymentEntryOverview…`（`phase-c-card/*-card-billing-month.png`）与 `StatementFileWorkflowTest#stage4Groups…`（`phase-d-statements-standard/*-4a-{ledger-only,period-conflict}.png`）。

### 信用卡多期提前还款

从“记录还款”选择“提前还款”，尚未核实的未来默认付款日改为今天。可按计划或扣款日批量选择，增删改分配后按列汇总本金、利息和平台费用。平台实收自动显示三项合计，同币种实扣再加付款端费用。手填、已核实和关联流水的金额保留，组成和实扣可分别恢复自动计算。普通部分还款和同一期分次实扣仍可按原规则推导。

选择免息费结清的期次可批量把本次息费设为零。平台实际收取不同金额时逐期修改并启用按实付息费结清。仅平台确认、一次付或分期、剩余本金全部付清且无其他待确认付款时生效。Room 54→55 新增可空 finalBillFeeMinor，保留原始账单和以前的实付息费，备份、撤销与云端办理共用。历史分配没有此声明，维持原行为。要删除或改动已计入该期结清的前序本金、息费，须先撤销该期结清。单独修改备注仍可保存。

回归用 FinancialRepaymentStateTest、CommandFinanceExecutionTest#earlyDeferredFeeAndWaiverUseActualChargesAndUndoTogether、DatabaseUpgradeTest#version49UndoRestoresOriginalAllocationAndDetectsNewEvidence、BackupRoundTripTest。S24 基准使用 looks=all visual=true 检查 FinancialRepaymentFlowTest#earlyPaymentCombinesNextDebitAndWaivedInstallmentsAcrossLooks 和 CommandFlowTest#repaymentPreviewShowsCashClearingAndTargetsBeforeCompleteFactsAcrossLooks。

## 账户健康检查（2026-12-26）

判断在 `AccountHealth.kt`、`FinancialOutlook.kt`、`UnscheduledDebt.kt`，由 `rememberFinancialOutlook` 每份账本快照计算一次，界面只显示结果。重要事项、首页待办、账户页“待处理”和云端上下文的 `attention` 共用。

| 检查 | 显示在 | 点开去哪 |
|---|---|---|
| 余额为负 | 资金风险卡 | 账户的资金弹层 |
| 过期未付的账单 | 待还款，标“已过期” | 本次扣款核实 |
| 到期未确认的固定支出 | 待确认的固定支出，标“已过期” | 固定支出页当月，可确认、关联或跳过 |
| 明细里有、账本没记 `STATEMENT_ROWS_UNRECORDED` | 需要先核对的资料 | 含这些行的账期 |
| 期初计划比账户期初多 `OPENING_PLANS_EXCEED` | 需要先核对的资料 | 两边金额，可改期初本金、计划或账户期初 |
| 账上已还清仍有剩余 `SETTLED_WITH_REMAINDER` | 需要先核对的资料 | 列出计划和合同，逐条打开 |
| 记录早于期初日 `RECORD_BEFORE_OPENING` | 需要先核对的资料 | 记录清单，可开记录或改期初日 |
| 固定支出缺金额 | 待确认的固定支出，每条规则一行 | 未到日期或用信用卡付的打开规则编辑，已到日期的去确认付款 |

不提示的情况：

- 已归档且没有后续收支的账户不报负余额。
- 明细行有候选记录、早于期初日、已忽略、账期已跳过，或该账户关闭了核对提醒。只看已截止两天以上的账期；多份原件里的同一行只算一次。
- 期初计划本金未知。
- 还有未入账的消费或待清算还款；有还款没选算在哪期；计划待重算（各有自己的提醒）；剩余的是平台已确认的金额；退款等贷记足以解释剩余本金。
- 期初为 0 的账户、入账日不早于期初日的记录、已含在期初的记录。

早于期初日的消费不再另报“规则生效日较晚”。期初金额对不上时，这些计划不再另报“待重算”。缺金额的固定支出不再另列“余额未知”和“本月预算无法判断”，由它自己那一行写明预算无法判断、余额从哪天起未知。其他造成余额未知的付款和核对项也一样。

回归用 `AccountHealthTest`、`StatementDueTest#rowsMissingFromTheLedgerAreCountedOncePerAccountAndOnlyWhileRemindersAskForThem`；直达用 `FinancialOutlookFlowTest#accountProblemsOpenWhereTheyAreFixedInEveryThemeAndLanguage`（`looks=all visual=true` 出图）。
