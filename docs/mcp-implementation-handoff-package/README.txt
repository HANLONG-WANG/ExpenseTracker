2026-12-30  旅行办理协议增补

手机整库恢复后，未完成的上传和补件暂停，重连原站点不会自动续传。本人核对后才可沿原任务继续。普通任务允许网页端另加文件，手机逐项验证自身输入。旅行封存仍要求完整清单一致。确认后可按名称、大小、摘要及已有文件身份复用原站点已有的文件。月评只补回与原清单一致的文件。核对页展示用户要求、附件和必要署名，不重写原请求。已提交任务仍可查询和领取，工作台接口、幂等键与封存协议不变。

旅行目录现为 30 项，含既有订单凭证 booking.attach。新建攻略可指定 dayNumber，手机须先确定真实旅期。长图选区重叠切片。PACKAGE 按 uid 比较新增、删除、顺序、日期、地点和相邻交通与估价。变更说明单列 removed。手机对照原包和提交时的本机快照。仅改时间时，PLAN 照抄本次 title，PACKAGE 可省略 title。原样返回保留本机标题，禁止还原或索取私人名称映射。删除带私人备注的站点默认不采用，照片、锁定、付款等关联受保护。
在办理要求或补件中提到地名不代表授权修改同名站点。以封存上下文中的 uid 和可修改范围为准。手机本地核对文字披露，不提交核对表或匿名名称映射。补件只增加本人选取的资料与清单。地点变更遇到本机关联照片时可以只采用其他变更。
手机对可用于本次用途的 Google 地名逐项核对，并另行确认保存和分发风险。仅在文字中点名时，必要署名作为 SOURCE 中 purpose 为 PLACE_ATTRIBUTION 的 UTF-8 纯文本随本次输入或补件封存，逐行列出名称与来源。不得将署名用作证据、订单凭证或可修改地点。核对勾选与摘录留在手机。该确认不替代来源授权。
可编辑草案的 node.save、booking.save 可在 place 输入本次 trip.fields 中实际发出的 version 字符串。仅当能力中的 place 标有 x-travel-version 才支持。已有地点禁止改用本机地点编号、按名称推断、重复新建或套用其他任务的版本。仅关联原地点与当时版本，不修改地点，不授予其他站点或订单权限。旧能力继续支持先 place.save 再用前序引用对象。选定地点供参考，不得按名称、版本或同名地点扩展可改站点与订单。仅 trip.days、trip.nodes 和 trip.orders 中经授权的对应目标可用，保留锁定项。可编辑草案与只读检查均可在 trip.fields 按 version 提供未排期或历史地点。个人库任务无旅行目标，使用一份 purpose=PLACE_SELECTION、role=SOURCE、MIME 为 application/json 的文件，内容是与 trip.fields 同型的字段数组。PLACE_ATTRIBUTION 和 PLACE_SELECTION 均不能作订单凭证或证据。补件保留原授权。协议金额为按币种精确换算的最小单位整数，手机显示和编辑使用普通币种单位。

先读 travel-v1.docx 与当前协议。2026 年 10 月 Word 正文留作历史基线。旅行与小票、流水共用既有工作台及鉴权，在 general 下单独协商 travel-v1。手机按 GET /api/v1/types 核对协议版本、回件模式、传输上限和保留期限。协商失败时资料保留在本机，不得自动改发整本账。站点和参考端仅为兼容旧版 Android 返回 noCharge=true，表示余量自身不收办理附加费，不表示已核实托管费用。新版手机忽略该字段，缺省或为 false 均不影响办理。
手机只在本人确认后传输，检查封存身份和双向清单。整包下载后逐片及整件校验。领取、保存文件、正式应用和回执分开。实际部署与真实往返另行验收。

2026-12-28 · 本地交接（未部署）
Android v59 的普通和旅行活动共用部分退款分配。手机按到账顺序重算受益和往来。旧命令继续使用已公布的字段，禁止猜测历史受益或用新消费代替旅行订单核销。旅行办理见开头增补。小票、流水、办理与月评发送前核对完整业务资料的币种，包内一般说明和历史部署记录以当前协议及注册表为准。

ExpenseTracker MCP 实现交接包 1.2  2026-10-27

mcp-implementation-handoff.docx 保留为 2026-10-20 的 v1.0 历史说明；当前事件扩展以本说明及 reference/README.md 为准。
照片保存约定于2026-10-31同步至 reference/lib/formats/README.md：默认在手机导入时优化，也可原样保存；分析与备份使用已保存字节，ZIP打包不再转码，sha256/size为实际入包字节。业务 JSON 结构不变。
本包面向开发者实现 MCP 服务或兼容适配器，参考工程现在提供七个工具。
当前 Sites 协议标识 2026-07-28 不表示适用于所有外部 MCP Host。

目录
  tools.json                 从现有 route.ts 提取的七个 inputSchema
  rpc-examples.json          合成 JSON-RPC 请求及典型响应
  contract-test.mjs          实际路由与业务服务的离线契约检查
  render-statement-preview.cjs    本地静态渲染实际流水结果组件
  reference/                 当前 MCP 路由、服务、协议、数据库及部署配置快照
  reference/lib/formats/     原业务与旅行协议结构
  fixtures/                  合成业务格式样例
  MANIFEST.json              附件 SHA-256 和基线说明

运行离线检查
  使用 Node.js 22.13 以上且支持 node:sqlite、stripTypeScriptTypes 的版本。
  node contract-test.mjs
无需安装 npm 包，不访问网络，不接触线上任务。测试使用 SQLite 内存库与 R2 模拟。
执行测试会在本包目录重新生成 tools.json。测试覆盖本地路由及业务规则，不验证真实 Sites 网关和 OAuth。

reference 是实现参考快照，不是完整可部署网站。迁入框架时需补齐 Workers/Vinext、D1/R2 绑定、数据库迁移及可信身份验证。
不要把 public HTTP 客户端传入的 oai-authenticated-user-id 当成登录凭证。
不要用手机 deviceToken 访问 MCP。包中没有真实身份、银行数据或凭证。
本次扩展加入 MCP Events：订阅、签名回调、事务通知队列与 Worker 后台投递。网站发布状态见 MANIFEST.json；文档中的 v1.0 增强建议仍需逐项核对，不能视为全部实现。
新增 reference/build/sites-worker.ts 为集成片段，依赖完整网站的 Vinext / connector-context；reference/drizzle/0001_ambiguous_vector.sql 仅为新增迁移，不包含历史迁移。
离线检查现在为24项，真实 Work 事件订阅未由离线检查验证。

还款完整性补充（2026-11-15，以本段及当前命令协议为准）：
financialRepayment.save 待确认状态也校验所有分配合计的已知本金、利息、费用、实收及同币实扣（扣除已知付款端费用）上限。分配组成不完整，或既无平台实收也无同币种实扣可作上限时，手机现金预测和账单汇总保留待核对状态，不按确定金额抵扣备款。
entry.lifecycle RESTORE 对恢复后的完整账务状态检查账单、合同和循环池剩余本金；账单容量只扣除其他有效还款，还款在回收站期间办理安排转出的本金不占容量，恢复后该安排标为待重核并由重核退回本金；超额时整批预览/执行失败，需先调整关联再恢复。手机回收站与云端办理共用相同仓储校验，云端不得绕过。命令 JSON 结构、版本和能力目录未变。

UI 外壳账户身份补充（2026-11-15）：
手机账户编辑（含首次设置）按保存的账户 ID 恢复，目标不存在时阻止保存；资金风险/金融总览补记实际收入保留指定的启用资金账户，不回退到记忆账户。
已核对 account.save 的显式 account 经引用解析后进入 saveAccount，目标丢失会报错；entry.create 的显式 account 覆盖默认账户，正式预览/提交复用仓储的启用状态与收入资金账户校验。因此本次无需修改命令适配器、命令 JSON、能力目录或协议版本；本地 newEntryDraft 的新增可选 accountId 不改变云端未指定账户的默认行为。云端草稿仍允许不完整内容，不把草稿当作已入账收入。

记账输入与日期状态补充（2026-11-15）：
手机原币选择与实际入账确认相互独立；重选同一币种保留换算依据，切回账户币种不隐式确认。转账自动估算遇到未完成费用输入时保留草稿并显示校验原因，补齐后重试。已核对 EntryCommandAdapters 与 CommandRepository：entry.update 仍保留未显式修改的确认标志；新建外币记录的默认待确认政策不变；云端明确请求估算时继续使用严格转换函数，资料不足令整批预览失败，不把手机的“暂停自动回填”当作命令执行成功。
日期展开状态只属于本地 UI。金融逐期草稿新增可缺省的 calendarId 作为稳定行标识，不进入业务计划或命令输入；云端提交日期范围控件已同步迁移。无需修改服务端、命令适配器、命令 JSON、能力目录或协议版本。

扫描交接补充（2026-11-15）：entry.prepareDraft(media=RECEIPT_CAMERA) 续办仍复用手机扫描入口。确认后保留选中路径、原照片和原目标，入库失败可重试，成功后才清理扫描会话；用户明确取消及既有扫描缓存过期策略仍可清理。Activity 重建不重复启动同一入库任务。此修复不改变命令/schema、云端上传资料或回执协议。
源文件上传事务修正（2026-11-15，分区 03）：文件元数据、输入版本和上传日志在同一 D1 batch 中提交。日志失败整体回滚并清理未登记对象；任务状态冲突也不留下对象或上传日志。成功直接使用事务插入行数，不再执行提交后查询，避免已登记文件因后续错误被删除。新增三项离线回归覆盖日志失败与重试、提交后读取故障隔离、状态冲突清理；HTTP 字段及 Android 命令协议不变。此为参考实现修复，不表示线上站点已更新，MANIFEST 中部署记录仍为历史记录。

Android 命令补充（2026-11-15）：流水确认/差异接受通过 postingId 区分转账本金与独立手续费；流水补录不得覆盖来源事实，外币实际到账保留已确认状态。期初本金与余额池来源归属由 Android 共用业务校验执行。MCP 服务仍传递原命令文件，不推断或改写这些字段；当前定义见 ../android-cloud-handoff-package/formats/yohaku-command-protocol-v1.md 及手机导出的能力清单。

末期本金未知修正（2026-11-15）：Android 在保留账单缺少本金拆分时阻止 financialPrediction.save 整批执行，末期同样不得用预测本金推断清偿。服务端无需新增字段或改写方案，沿用手机返回的缺项；可补齐实际拆分后重算。协议详见上述 Android 交接包。

已办理重算约束（2026-11-15）：financialPrediction.save 不能删除、修改或转移已保存的办理费；terms 须保留 additionalFees，candidates 由手机沿用已保存费用。agreementDate 须为当前办理生效日，循环信用卡及循环贷款的计息开始不得早于该日；过早区间返回 plan.accrualBeforeAgreement 并阻止整批执行。服务端不裁剪日期或补造费用，按返回信息核对后重提；命令、字段及版本不变，详见 Android 交接包 formats/yohaku-command-protocol-v1.md。

云端逐项核对币种修正（2026-11-15，分区 06）：手机将本位币费用、债务金额、付款端费用、借款到账和另付费用分别绑定币种；预计结算／转账金额使用其保存的预计币种。确认事实新增 sourceCurrency／fundingCurrency／separateFeeCurrency 和嵌套还款币种，供逐项详情与历史展示；这些是手机内部事实，不是助手命令输入，无需修改网站、命令 schema 或 Money 格式。回归与三主题视觉验证入口见 android/README.md 的同名小节。


还款卡片展示补充（2026-11-15）：
手机账户卡片/详情与金融总览显示截至今日“已付未计入清偿”的实际付款原币金额，包含尚未分配到账单的付款；多币种分别列出，实付不等同于已清偿本金。信用卡封面显示当前欠款。仍需备款按账单与现金预测的 cashRequiredMinor 计算，已付金额另列。
还款保存由手机核对实扣，按组成推导清偿。confirm 另行确认平台凭据；导出 clearingSource、平台确认日和分配明细。

自由文本精简（2026-11-17）：
手机不再在任务卡片和领取预览中显示服务端 validation.warnings（如“$.records[n]: 明细不完整或存在疑点”），小票与流水的实际状态由手机预览自行计算显示；服务端仍可保留这些检查供发布判断。流水与小票任务的 instructions 新增自由文本约定：issues 只写看了页面也看不出、需要用户处理的具体问题，不写规则复述、免责声明、日期/店名核对或与原记录的金额差；uncertain_fields 只列填了值但不确定的字段；小票 complete 与日期、店名无关；流水银行账户默认按入账日、信用卡按明细利用日，方向按金额栏判断，只有资料本身看不出时才要求补充。reference/lib/formats/README.md 已同步这些约定，JSON 结构、字段与版本不变。部署网站时建议同步替换该说明文件。

手机办理任务的 records 附件现提供资金分录 ID 与转账两端日期、确认状态。statement.accept 和 statement.confirmActual 遇到同账户多笔同向分录时，从附件选取 postingId。命令字段及费率、日期和互请补丁的完整约定见任务随附的 yohaku-command-protocol-v1.md。

单期实际账单仍通过 financialBill.confirm 提交。手机区分原值确认、修正后续预测和待补本金拆分，保留其他真实失效及付款历史。nextDebitDate 与 nextDebitBillIds 取任务 asOfDate 当天及之后仍需备款的最早日期及其账单，逾期义务保留原日并计入今日备款。首次不足按同日扣款合计、入账前的余额计算。cashForecast 的估值、原币下界、首次不足和首个未知日按任务所附协议解释。 参考服务传递任务附件及原方案，由手机试运行并显示逐项影响。

账户与规则办理遵循任务携带的能力清单。account.save 的 defaultCardPayment 省略时，旧卡沿用原值，新卡采用 SINGLE。financialRule.addVersion 在手机预览中列出可重算期次、受保护事实、阻断原因和可回填消费，确认后一起写入和撤销。账户上下文的 attention 给出各原因的笔数；非负债账户只在有问题时带该字段。RECORD_BEFORE_OPENING 是早于期初日又改变余额的记录（任何账户），OPENING_PLANS_EXCEED 是期初计划本金合计超过账户期初欠款，SETTLED_WITH_REMAINDER 是账上已还清而计划或合同仍有剩余；这三项先核对原始资料再提方案，不要只为消除提示而改数字。银行入账借入使用专用 financialBorrowing.save，可分别给借入日和实际到账日 receivedDate。

还款补证（阶段 2b）。financialRepayment.save / confirm 使用原 eventId 补录 paymentEvidence，跨币种的实收或已解释组成可按实际换算凭据提供 explainedInSource。试运行和范围导出包含原付款币种的待查差额。实扣 50,120、本金 50,000、息费已知为零、实收待核时，可保留 120 待查。确认清偿仍需手机 USER_FACT。参考 Web/MCP 通过 general 任务转交本机随附的能力、schema 与所选 records，不自行换算或记账。

本版流水任务在 context.statement_output 声明 period-evidence-v1，状态及允许字段见流水格式表。分析助手从 get_analysis_task 的 outputRules、outputSchema 或分析包 INSTRUCTIONS.md、result.schema.json 读取本任务规则。旧任务只处理交易，必须表达整期或覆盖含义时提示升级并重建任务。参考服务将 schema 错误保存为 draft，发布时返回 422；MCP 工具调用把该错误放进 isError。上线前用新旧任务分别核实实际部署版本、提交及授权发布。

离线核看 Web 结果组件（完整网站的 react、react-dom、esbuild 依赖已安装时）
  NODE_PATH=/实际网站/node_modules node render-statement-preview.cjs > /tmp/statement-preview.html
用浏览器打开该 HTML 即可。默认依次渲染含贷方余额及往期分期的账单、缺页暂定账单和明确零笔原件；参数可指定 fixtures 中的文件名（省略 .json）。独立 HTML 使用阅读用样式；部署页面沿用工作台的 modal、preview-section 与 preview-table 样式。

手机按可选目标将流水任务显示在对应账期或账户下。跨期资料保留原范围；通用入口可为贷款账户提交资料。结果仍须匹配当前输入修订，用户在本机领取、预览后保存。补充原批次时继续传递其批次 ID 和上一结果引用。

从账户、扣款差额或提醒创建的 statement 任务带 account_type 和可选 statement_target，保存手机所选期间、扣款日、问题和补图原批次。原件明确期间且明示零笔可交付 rows=[]、complete=true。空白、缺页或期间不明时请求补资料。单笔详情和局部截图按实际日期交付 complete=false，issues 仅列真实疑点。助手先提交结果，再经授权发布。手机预览显示笔数与实际范围。用户可仅归档，也可在局部资料预览中选「导入，这就是本期全部」，核清整期各批次后在手机确认清单。整期头可打开原账期核对，暂定金额保留原件状态。领取记录保留该版本的原件 ID 和 SHA-256，设备恢复后可在原站点仍可用时取回对应文件。

从流水行另发办理时可按账户及期间选取 records。statement_batch 与 statement_row 提供覆盖、组成、原件位置和范围内的关联／候选分录。消费实际结账年月采用 entry.update 的独立 cardBillingMonth 补丁；根据本次任务附带的能力清单判断支持范围。

余额差额送图继续使用 statement_target 的账户、日期区间、批行与待查问题。手机以原件时点和对应分录定位差额，业务命令与 cashForecast 仍以正式账面计算；手输余额观察仅保存在手机和整库备份中。

阶段 4c。能力附件标记 statementFactReview=batch-selection-v1；statement.componentLink 处理原件组成和具体账单修订。来源行修正用 entry.update 的步骤顶层 evidence，前序金额等业务依赖放步骤顶层 depends_on。Web/MCP 校验范围、版本及依赖，可查看待手机确认的来源事实；手机重算实际保留集合并确认。旧手机按当次能力附件处理，需要新版批次办理时升级并重建任务。

本期扣款信息（Room 49）

云端按本任务能力清单使用 financialRequest.confirm。仅在流水任务声明 request_amount_basis=true 和 period-evidence-v1 时，原件金额口径与截至时点可写入 statement_info.amount_basis、amount_as_of；旧任务省略。单期仍用已有命令。还款后余额 7,000 已包含实付 3,000 时，覆盖项只备 7,000。示例及撤销语义以本次办理任务附带的协议与能力清单为准。

还款按目标记录归属。financialRepayment.save / confirm 的 allocations 可分别传债务币种的 credited 与 creditEvidence。记录范围内导出 creditedMinor、creditedCurrency、creditEvidence。既有银行出账传 eventId，可附 expectedEventRevision；本期扣款信息可传 requestId 和 requestVersion。补证与确认都修订原付款，只有经确认的本金减少欠款。

账户的账单日与扣款日按生效日分版。只保存基础设置时使用 financialRule.addVersion 的 billingBaseOnly；启用方式时用 billingBaseId 引用该户基础版本，方式单独填写的账期优先。账户、额度、规则和已知 OPENING 首期可整组试运行与撤销。技术参数记录实际值、来源及默认版本。

手机能力支持 percentagePayment 时，可按规则说明页或口述提交 financialRule.addVersion 的 CREDIT_LINE 余额比例表。LAST_BORROWING 在下次借入前保持基准；以 minimumPaymentOnly=true 建池时仅估计下一次最低总额，未知本息保持空值。来源、取整、可选日和顺延均随账户条件保存。

办理结果按 yohaku.command-plan 的 steps 顺序显示动作、对象、输入摘要和前步引用，未知命令保留标识；可展开下载文件的完整原文。脱敏对照样例 fixtures/command-plan.ledger.valid.json 依次建账户、分类、记账并编辑备注。手机试运行、USER_FACT 与发布授权沿用现有流程。

本任务能力清单列出 statement.confirmNoActivity 时，可在已上传 records 的账户、日期范围内提出严格零笔声明。工作台核对账本结构、日期、分录与原件行。手机核实整个请求及同起日旧区间均获授权后，用户勾选提交，可整批撤销。范围导出按窗裁剪和汇总声明，部分账期的 status 为 null。完整声明的 mode 区分 NO_ACTIVITY（无交易）、ALL_LISTED（导入明细）和 MANUAL（对照银行 App 在手机逐笔确认）。部分区间不提供模式、有效性或清单成员。核对历史可单独撤回该声明，其他命令步骤继续生效。

手机任务详情 GET /api/v1/tasks/{taskId} 的 404 JSON 仅在任务确实不存在或不属于当前用户时返回 code=TASK_NOT_FOUND。HTTP 适配层须同时输出 error 和此 code，MCP 工具响应格式不变。手机兼容无 code 且 error 严格为“任务不存在”的旧响应。其他 404 保留原任务及可领取结果，允许重试。
流水原件行被标记误读后，即使版本未变也不能再用作 entry.update 的 evidence。保留已移出活动的原互请成员无需重新添加。仅修改描述时，保留原比例及零头归属，具体传参见任务所附协议。
循环还款用 SETTLEMENT 时，仅当清偿本金等于生效日全部剩余循环本金且无非循环目标，未分配本金才可自动归入计划。改生效日、清偿本金、未分配本金、循环账单或合同本金分配后须重核原份额。单改息费不影响。
信用卡多期提前结清：financialRepayment.confirm 的完整分配可自动合计；EARLY / SETTLEMENT 的一次付与分期逐行可声明 finalBillFeeMinor（累计实付息费，含此前已付部分）。仅平台已明确结清且剩余本金全部付清时提供。付款端费用仍独立。云端按手机本次上传的能力清单构造命令，旧设备不发送新字段。原账单和历史付款保留，撤销时恢复原义务。

旅行 A 批（Android 工作区，2026-12-28）
旅行沿用活动身份、日期、预算与朋友。activity.save、activity.end、activity.lifecycle 和 activityParticipant 的影响由手机在原事务内核对，撤销会保护旅行和分店的活引用。纯名册派生的同行人随新建朋友一起撤销。人工认领身份、真实往来与其他活引用仍受保护。手机可能因新增依赖要求重新预览或拒绝撤销。损坏附件需到手机备份页选择原件修复后重试。完整备份遇到未确认的旧附件缺失，须先在手机备份设置核对。
A 批未改变协议、工具和币种能力。旅行资料的选择、粘贴和系统分享只保存到本机。不要把旅行原件、目的地、个人地点、到访和旅行备注加入旧任务，不得将未协商的旅行办理降为普通上传。

旅行 B 批（Android 工作区）
本机计划、估价、付款声明、预订、票面、出发基线及方案不随旧命令上传。手机处理活动日期和名册逆写时复核出发代次与活引用。同行人被预计分摊、预订或持票人引用时，删除朋友的撤销会列出依赖。分类合并由本机在事务中迁移包含关闭、回收、备选和短期撤销的估算。设施链接随本机完整备份保存，不进入任务上下文。协议和工具未增加旅行命令。外部地图由本人在手机发起。

旅行 C 批 · T07a 币种协商（2026-12-28，本地参考实现，未部署）

沿用 HTTP 和文件协议 v1。GET /api/v1/types 在 receipt、statement、general 下分别返回 currencies 数组。办理和月评使用 general。手机按任务类型取双方交集，以 context.currencies 固定本次任务的范围。站点或旧任务没有声明时仅用 JPY、CNY、USD。显式空集不支持任何币种。重试和补件沿用原范围，不得默默扩大。以手机任务附带的能力和输入 schema 为准。
JPY、VND 使用整数，CNY、USD、THB、SGD、IDR、MYR、PHP 的文件金额使用两位小数。命令 minor 及月评汇总仍按最小单位给整数。建任务及上传前检查手机生成的全部业务字段，包括每个小票分包的原币和入账币、流水目标及标识文件、账本结构、所选 records 及月评的各账户。流水标识只需目标账户。能力枚举、商户名、备注与用户提供的图文不作账务金额扫描。无法表达时保留本机资料并提示具体币种，不改写金额。
参考服务在提交任务时检查结构化资料，MCP 详情与分析包按本次范围提供小票和流水结果 schema，提交结果和发布均复核。旅行资料仍留在本机，未增加旅行办理工具。上线前另验实际站点返回的能力和旧任务往返。

旅行 D 批（Android 工作区 v60）
地图用量和凭据、临时定位、在线路线结果、天气和班表子库不上传，不新增命令、计量 API 或代理。地点版本和已选班表区间由手机在本机持有。旧活动与商户命令的预览、撤销继续保护活引用。将来旅行办理按单独协商的任务清单选择字段与署名，禁止转送第三方位置给其他地图、路线或天气服务。
