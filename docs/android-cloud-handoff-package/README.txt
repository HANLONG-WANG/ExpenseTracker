2026-12-30  旅行办理协议增补

手机整库恢复后，未完成的上传和补件暂停，重连原站点不会自动续传。本人核对后才可沿原任务继续。普通任务允许网页端另加文件，手机逐项验证自身输入。旅行封存仍要求完整清单一致。确认后可按名称、大小、摘要及已有文件身份复用原站点已有的文件。月评只补回与原清单一致的文件。核对页展示用户要求、附件和必要署名，不重写原请求。已提交任务仍可查询和领取，工作台接口、幂等键与封存协议不变。

旅行目录现为 30 项，含既有订单凭证 booking.attach。新建攻略可指定 dayNumber，手机须先确定真实旅期。长图选区重叠切片。PACKAGE 按 uid 比较新增、删除、顺序、日期、地点和相邻交通与估价。变更说明单列 removed。手机对照原包和提交时的本机快照。仅改时间时，PLAN 照抄本次 title，PACKAGE 可省略 title。原样返回保留本机标题，禁止还原或索取私人名称映射。删除带私人备注的站点默认不采用，照片、锁定、付款等关联受保护。
在办理要求或补件中提到地名不代表授权修改同名站点。以封存上下文中的 uid 和可修改范围为准。手机本地核对文字披露，不提交核对表或匿名名称映射。补件只增加本人选取的资料与清单。地点变更遇到本机关联照片时可以只采用其他变更。
手机对可用于本次用途的 Google 地名逐项核对，并另行确认保存和分发风险。仅在文字中点名时，必要署名作为 SOURCE 中 purpose 为 PLACE_ATTRIBUTION 的 UTF-8 纯文本随本次输入或补件封存，逐行列出名称与来源。不得将署名用作证据、订单凭证或可修改地点。核对勾选与摘录留在手机。该确认不替代来源授权。
可编辑草案的 node.save、booking.save 可在 place 输入本次 trip.fields 中实际发出的 version 字符串。仅当能力中的 place 标有 x-travel-version 才支持。已有地点禁止改用本机地点编号、按名称推断、重复新建或套用其他任务的版本。仅关联原地点与当时版本，不修改地点，不授予其他站点或订单权限。旧能力继续支持先 place.save 再用前序引用对象。选定地点供参考，不得按名称、版本或同名地点扩展可改站点与订单。仅 trip.days、trip.nodes 和 trip.orders 中经授权的对应目标可用，保留锁定项。可编辑草案与只读检查均可在 trip.fields 按 version 提供未排期或历史地点。个人库任务无旅行目标，使用一份 purpose=PLACE_SELECTION、role=SOURCE、MIME 为 application/json 的文件，内容是与 trip.fields 同型的字段数组。PLACE_ATTRIBUTION 和 PLACE_SELECTION 均不能作订单凭证或证据。补件保留原授权。协议金额为按币种精确换算的最小单位整数，手机显示和编辑使用普通币种单位。

先读 travel-v1.docx 与当前协议。2026 年 10 月 Word 正文留作历史基线。旅行与小票、流水共用既有工作台及鉴权，在 general 下单独协商 travel-v1。手机按 GET /api/v1/types 核对协议版本、回件模式、传输上限和保留期限。协商失败时资料保留在本机，不得自动改发整本账。站点和参考端仅为兼容旧版 Android 返回 noCharge=true，表示余量自身不收办理附加费，不表示已核实托管费用。新版手机忽略该字段，缺省或为 false 均不影响办理。
手机只在本人确认后传输，检查封存身份和双向清单。整包下载后逐片及整件校验。领取、保存文件、正式应用和回执分开。实际部署与真实往返另行验收。

api.openapi.json 中的 travel-results 仅供获授权的站点本人提交二进制草稿。设备端按 travelSeal 和 result 清单下载。网关必须移除客户端伪造的用户身份头并注入可信身份。旧 smoke_test.py 会访问真实站点，不用于旅行联调，也不接收旅行文件。离线验收见工作台交接包 contract-test.mjs 和 Android 的 TripCloudTest。

2026-12-28 · 本地交接（未部署）
Android v59 的普通和旅行活动共用部分退款分配。手机按到账顺序重算受益和往来。旧命令继续使用已公布的字段，禁止猜测历史受益或用新消费代替旅行订单核销。旅行办理见开头增补。小票、流水、办理与月评发送前核对完整业务资料的币种，包内一般说明和历史部署记录以当前协议及注册表为准。

ExpenseTracker 安卓云端分析接入交接包 1.2
更新日期 2026-11-03

先读本说明与 formats/README.md 的照片保存约定，再读 android-cloud-handoff.docx，最后导入 api.openapi.json 查看移动接口。
照片保存补充（2026-10-31）：Word 文档中“保留原图”“原图ZIP”“不压缩或修改原图”均指已保存的小票图片；导入阶段可按设置优化或原样保存。此补充及 formats/README.md 覆盖 Word 中相应旧表述，上传协议 JSON 结构不变。
导入时可按全局“照片保存方式”设置优化（默认节省空间），也可在本次表单切换原样保存；在记录详情页为没有小票的记录补加小票时直接使用全局设置。节省空间模式下，所有 MIME 为 image/* 的图片都重新编码，不按截图、PNG、GIF 等格式豁免：小票短边 ≤ 2000px、JPEG 质量90；图片附件长边 ≤ 2560px、JPEG 质量85；等比缩小且不放大，EXIF 方向烘焙到像素，输出 sRGB SDR，去掉 gainmap，透明区域合成白底，不保留 EXIF/XMP、GPS、机型或动态视频。优化后 MIME 为 image/jpeg、扩展名 .jpg；原样保存及非图片保持字节不变。源文件完整读入后若格式不支持或损坏而无法解码，原样保存并提示数量；读取、写入或数据库失败不走回退。
上传打包与备份使用已保存的图片字节，打包时不再转码；ZIP 中 sha256 / size_bytes 是实际入包字节的校验值与大小，MIME 也对应保存后的文件。
formats/ 包含原有四种文件转换格式，以及五种云端办理/月评 v1 格式和正常/错误样例。
前台每 30 秒刷新等待中的任务，含 ready 但没有匹配当前 inputRevision 的有效结果。已有有效结果的任务（含已导入）每 5 分钟检查一次，以发现网页重新办理。归档和明确不存在的任务不参与定时检查。
本包没有任何有效连接令牌，也没有用户银行或小票原始资料。
所有样例UUID只用于说明；请使用App真实导出ID。

smoke_test.py 由开发者在测试账本使用，会向真实网站创建任务和上传所选文件。
只依赖Python标准库；连接配置从用户自行提供的JSON文件读取。
示例
  python smoke_test.py --config <连接配置.json> --state <本地测试状态.json> --type receipt --title <测试任务名> --files <完整小票包.zip>
或
  python smoke_test.py --config <连接配置.json> --state <本地测试状态.json> --type statement --title <测试任务名> --files <原银行文件> <标识.json>
结果由网站或受托助手提交并标记可领取后
  python smoke_test.py --config <连接配置.json> --state <本地测试状态.json> --download <结果保存路径>

状态文件不包含凭证，记录taskId、幂等键和创建参数；创建请求重试请复用该状态文件。
测试工具不自动导入安卓数据库、不发送imported回执，也不会把下载视作导入成功。
请不要把连接配置和真实财务资料放进交接包或源码仓库。

云端办理与月评补充（2026-11-03，阶段1–8已验收）：
网站/API不修改。general 类型 context 包含 yohaku_protocol=yohaku.command-task、protocol_version=1、book_id、context_digest、purpose=command|monthly-review（月评另有month）。
普通办理实际必带 yohaku-command-protocol-v1.md、yohaku-capabilities-v1.json、yohaku-command-plan-v1.schema.json、yohaku-ledger-context-v1.json；选范围才附 yohaku-records-v1.json，再附用户原样选择的截图/文件。结构是每任务自动上传，不只是所选资料；具体交易、图片字节和草稿不因结构上传而全量发送。
月评初次上传协议、能力、方案schema、结构、yohaku-monthly-review-v1.json五份，不附逐笔或源文件。提醒仅提示，用户核对后才提交；历史可手动选择已结束月份。未连接时可在提交页连接并保留所选月份，连接后仍须用户点提交。允许用户明确补充资料。
助手只返回 yohaku.command-plan v1 JSON；手机校验与回滚试运行、事实/风险勾选后确认。无步骤是回答；月评message必须非空，steps为可选建议，领取即保存评语而不自动执行建议。手机按来源与plan_id去重，contextDigest来自原提交，catalogDigest须与当前注册表一致。
命令清单以本次任务的能力附件为准，包含基础账本、规划、金融/额度、文件/偏好与月计划。preferences.haptics、preferences.scanAutoCapture 和 preferences.scanAutoProcess（enabled 必填），与照片保存偏好一样为本机所有账本共用，比较原值并支持完成后的撤销。transactional原子写账，post-commit/interactive另排队、重试或由本机用户完成。整批撤销只有完整证据且无冲突时可用；不可自动撤销的步骤在预览说明。
恢复备份、连接凭据/设备管理、所有永久删除永远禁止，包括未提交任务的放弃（cloud.task.discard）；回收/归档/停用允许。助手不得声明USER_FACT或提供任意SQL/路径/网络调用。
此补充及formats/协议覆盖Word中仅描述通用文本另存、早期客户端范围的流程；Word保留原HTTP/API接入基线，网站接口契约不变。正式当前客户端规格见 ../implementation-spec.md 的3.2/3.3（从本目录为上一级）。
协议唯一应用源文本位于assets，formats/为同步副本。能力说明和示例来源是适配器注册表；能力样例及完整command-plan.v1.schema.json由CommandCapabilitiesTest用同一更新开关生成；后者随任务以yohaku-command-plan-v1.schema.json上传。由开发者通过生成测试更新并校验，不能手写生成内容或digest。完整格式与docs/formats逐文件同步。
离线独立助手工具见 ../../android/README.md 的“阶段8：独立助手往返工具”：export生成真实附件及持久测试库，verify接收plans/*.json并输出预览报告，不confirm。真实Work订阅和网站往返仍需用户实测，离线工具不证明网站链路通过。

助手往返首轮返工补充：按协议的统一约定合理推断并在message列假设，不因当前日期/日本信用卡默认一次付/可空额度政策未逐项填写而返回空方案。结构含asOfDate/zoneId、账本initialized/setupStep。任务context.source_files是初次提交源文件实际名称清单（无额外附件），补充源文件以当前input列表为准。离线export通过HTTP替身调用真实advance完成上传并保存fileId/uploadedAt，verify仍执行原附件校验；原PREPARED夹具须重建。

商户协议最终行为（2026-11-10）：merchant.save 支持 originalName + name 从原名创建，或 originalName + 明确 targetMerchant（ID／前步 merchant 输出）归入已有商户；归入保持目标名称与启停，备注去重追加。临时位置保留待整理；effect 返回操作意图、来源／目标及分类影响，并绑定确认范围。合并／删除仍只在应用内；撤销恢复业务且保留已撤销历史。完整规则、拒绝条件、字段口径及旧日志升级冲突见 formats/yohaku-command-protocol-v1.md 的商户章节。

商户完整链路与行为表逐行验证见 ../../android/README.md 的“商户改造最终验收”。测试通过真实 CommandRepository 接收、预览、确认和撤销验证本机云端命令执行链；不将本次离线测试冒充远端网站上传／领取实测。三份协议字节一致，能力／方案 schema 由生成测试校验，Room 保持 39→40。

2026-11-13 手机主金额算式补充：见 formats/README.md“手机主金额算式与云端草稿”。算式属于本地草稿输入；云端对外Money/转换格式均不接受算式，不导出普通草稿。内部草稿事实保留原文；恢复本地周期付款草稿时统一结算、无效拒绝。周期列表和月分类预算分组改版无需服务端接口变化。本补充覆盖交接文档中关于主金额输入形式的旧说明，接口JSON结构不变。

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

流水与债务来源约束修正（2026-11-15）：statement.confirmActual / statement.accept 支持 postingId，账户及方向无法唯一定位时必须传入；独立手续费使用自身分录及 feeBaseAmount。statement.supplement 保留流水已知金额、币种、日期、方向与确认状态；expectedIncome.arrive 保留外币实际到账的确认状态。期初本金与余额池来源占用由手机手填、预测和云端命令共用检查。详见 formats/yohaku-command-protocol-v1.md 与能力清单。

末期本金未知修正（2026-11-15）：保留账单缺少本金拆分时，financialPrediction.save 返回缺项并阻止整批执行，末期不再使用预测本金假定全部清偿。手填部分已知账单仍允许保存；补齐实际拆分后可重算。字段与命令版本不变，详见 formats/yohaku-command-protocol-v1.md。

已办理重算约束（2026-11-15）：financialPrediction.save 不能删除、修改或转移已保存的办理费；terms 须保留 additionalFees，candidates 由手机沿用已保存费用。agreementDate 须为当前办理生效日，循环信用卡及循环贷款的计息开始不得早于该日；过早区间返回 plan.accrualBeforeAgreement 并阻止整批执行。服务端不裁剪日期或补造费用，按返回信息核对后重提；命令、字段及版本不变，详见 Android 交接包 formats/yohaku-command-protocol-v1.md。

云端逐项核对币种修正（2026-11-15，分区 06）：手机将本位币费用、债务金额、付款端费用、借款到账和另付费用分别绑定币种；预计结算／转账金额使用其保存的预计币种。确认事实新增 sourceCurrency／fundingCurrency／separateFeeCurrency 和嵌套还款币种，供逐项详情与历史展示；这些是手机内部事实，不是助手命令输入，无需修改网站、命令 schema 或 Money 格式。回归与三主题视觉验证入口见 android/README.md 的同名小节。


还款卡片展示补充（2026-11-15）：
手机账户卡片/详情与金融总览显示截至今日“已付未计入清偿”的实际付款原币金额，包含尚未分配到账单的付款；多币种分别列出，实付不等同于已清偿本金。信用卡封面显示当前欠款。仍需备款按账单与现金预测的 cashRequiredMinor 计算，已付金额另列。
还款保存由手机核对实扣，按组成推导清偿。confirm 另行确认平台凭据；导出 clearingSource、平台确认日和分配明细。

单期实际账单仍通过 financialBill.confirm 提交。手机区分原值确认、修正后续预测和待补本金拆分，保留其他真实失效及付款历史。nextDebitDate 与 nextDebitBillIds 取任务 asOfDate 当天及之后仍需备款的最早日期及其账单，逾期义务保留原日并计入今日备款。cashForecast 的估值、原币下界、首次不足和首个未知日按任务所附协议解释。

账户与规则办理遵循任务携带的能力清单。account.save 的 defaultCardPayment 省略时，旧卡沿用原值，新卡采用 SINGLE。financialRule.addVersion 在手机预览中列出可重算期次、受保护事实、阻断原因和可回填消费，确认后一起写入和撤销。负债账户上下文的 attention 给出各原因的笔数。银行入账借入使用专用 financialBorrowing.save，可分别给借入日和实际到账日 receivedDate。

还款补证（阶段 2b）。financialRepayment.save / confirm 使用原 eventId 补录 paymentEvidence，跨币种的实收或已解释组成可按实际换算凭据提供 explainedInSource。试运行和范围导出包含原付款币种的待查差额。实扣 50,120、本金 50,000、息费已知为零、实收待核时，可保留 120 待查。确认清偿仍需手机 USER_FACT。参考 Web/MCP 通过 general 任务转交本机随附的能力、schema 与所选 records，不自行换算或记账。

本版流水任务在 context.statement_output 声明 period-evidence-v1，状态及允许字段见流水格式表。分析助手从 get_analysis_task 的 outputRules、outputSchema 或分析包 INSTRUCTIONS.md、result.schema.json 读取本任务规则。旧任务只处理交易，必须表达整期或覆盖含义时提示升级并重建任务。参考服务将 schema 错误保存为 draft，发布时返回 422；MCP 工具调用把该错误放进 isError。上线前用新旧任务分别核实实际部署版本、提交及授权发布。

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

额度结构导出区分观察、旧基准与主动采纳，选定记录可导出待核补记。使用当前任务能力的 basisCheck / adoption，并保留手机事实核对。P2-11 的本地 CSV 转流水行级预览暂缓；已有 CSV 仍可作为云端任务来源。

本任务能力清单列出 statement.confirmNoActivity 时，可在已上传 records 的账户、日期范围内提出严格零笔声明。工作台核对账本结构、日期、分录与原件行。手机核实整个请求及同起日旧区间均获授权后，用户勾选提交，可整批撤销。范围导出按窗裁剪和汇总声明，部分账期的 status 为 null。完整声明的 mode 区分 NO_ACTIVITY（无交易）、ALL_LISTED（导入明细）和 MANUAL（对照银行 App 在手机逐笔确认）。部分区间不提供模式、有效性或清单成员。核对历史可单独撤回该声明，其他命令步骤继续生效。

账期 status 由本地跳过记录、待核项及覆盖证据确定。云端任务阶段单独展示。只导出截至基准日已封账的账期（期末后满两天）。手机任务卡分别显示请求范围与本账本已导入原件的版本和范围。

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
