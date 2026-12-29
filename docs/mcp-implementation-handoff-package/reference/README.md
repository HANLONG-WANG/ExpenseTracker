# 余量 · 分析交接台

私人文件分析交接工作台。网站不直接调用模型 API；用户可以单次委托助手，或在 Work 中建立持续事件订阅，由新提交任务触发助手领取资料、分析并提交结果。Android 工程不在本项目修改范围内。

## 已实现

- 三类任务：小票整理、银行流水转换、通用分析；共用源文件、状态、版本和事件记录。
- D1 持久任务记录，R2 私密文件存储；所有读取与写入按 Sites 用户身份或设备令牌授权。
- HTTP 原始二进制上传，SHA-256 校验、大小限制、重试去重；流式分析包下载。
- 读取小票 ZIP 根目录 manifest.json（stored/deflate，限 2MB），关联检查原始 ID、图片和修订号。
- 返回文件格式与关联校验；人类可读说明、结果版本、旧资料提醒、发布领取、手机导入回执。
- 站点 MCP：列任务、读任务、分块读文件、更新分析状态、提交及发布结果。
- 中文响应式界面：任务列表、详情、小票图片预览、结果表格、设备管理、接口说明。

## HTTP 接入

站点内「设备连接」生成一次性显示的连接配置。配置同时包含平台私人站点访问令牌和独立设备令牌；手机每次请求必须携带：

```
OAI-Sites-Authorization: Bearer <platformAccessToken>
Authorization: Bearer <deviceToken>
```

全程 HTTPS。配置不得写入仓库或日志。手机需安全存储。平台令牌为 Sites 提供的站点访问凭证，并非本应用签发；设备令牌仅存 SHA-256。撤销设备在应用接口层立即生效，不改变站点访问范围。若平台令牌轮换，需重新生成连接配置。

1. POST `/api/v1/tasks`；JSON `{type,title,instructions,context}`；必须携带稳定 `Idempotency-Key`。相同键与相同参数返回原任务，不同参数 409。
2. POST `/api/v1/tasks/{id}/files?name=<URL编码文件名>`；请求体为原始文件字节；附 `Content-Length`、`Content-Type`、`X-Content-SHA256`（小写64位）。相同文件名及校验值重试去重。
3. POST `/api/v1/tasks/{id}/submit`，全部文件上传成功后任务进入待分析。
4. GET `/api/v1/tasks/{id}` 查询状态。GET `/api/v1/tasks` 返回最近500个任务。
5. GET `/api/v1/tasks/{id}/result` 只返回当前输入版本已发布结果，未就绪返回409。
6. POST `/api/v1/tasks/{id}/ack`；JSON `{resultId,status:"imported"|"failed"}`；确认成功导入与仅下载分开记录。

源文件先写入 R2，再由同一 D1 batch 事务登记文件元数据、增加输入版本并写入上传日志。日志失败会回滚整个事务并清理尚未登记的 R2 对象，错误继续向上传播；任务状态冲突未插入文件时同样清理对象，返回 409。成功以事务的插入行数为准，不再执行提交后查询或日志写入；后续同名同校验值重试返回原 fileId，不重复增加版本或日志。

类型 `receipt` / `statement` / `general`。context 可包含 `manifest` 或 `identifiers`；安卓云端办理使用 `general`，context 带 `purpose=command|monthly-review`、`yohaku_protocol=yohaku.command-task`、`protocol_version=1`，协议、能力、完整方案schema与账本结构随附件提供；月评另带 month 和月汇总附件。办理每任务必带协议、能力、方案schema、结构四份，records及源文件按用户选择；月评初次只有协议、能力、方案schema、结构、月汇总五份。网站仍只接收结果文本，不直接执行命令。也可以另行上传 JSON。小票 ZIP 内清单自动读取。分包必须属于同一账本和同一 bundle，原始文件不变。银行任务需上传原始流水和账户标识；未提供应用账目时，结果仅是流水转换，不代表已完成对账。

手机不能管理设备、接管分析或发布结果。Web UI 可保存源文件、分析包和任意历史结果；手机文件接口只开放当前可领取结果。后台不执行导入手机账目。

## 限制与边界

- 单源文件大于0且严格小于100MB；每任务最多200份；需结合实际 Sites/Cloudflare 请求限制验收。
- 结果支持 UTF-8 文本/Markdown/JSON，最大2MB。通用类型不接受任意二进制结果。
- schema 与金额、归属、日期等语义校验不证明 AI 内容正确；发布前必须人工检查。
- 每次成功添加源文件增加输入版本；发布禁止旧输入版本，预览仍可查看历史。
- 结果校验与 Android 最终校验均保留，服务端不能替代设备当前账本修订校验。
- 自动处理需先建立 Work 事件订阅，仍受账号权限及审批规则约束；没有自动同步、定时清理或云备份承诺。首版用归档管理，不提供永久删除入口。
- Sites 私有认证在网关执行；直接访问本地 Worker 的模拟测试不能证明生产认证正确。

## 开发与发布

本交接包的离线检查入口是从包目录执行 `node contract-test.mjs`（在 reference 目录则执行 `node ../contract-test.mjs`），使用 Node.js 22.13 以上且支持 node:sqlite、stripTypeScriptTypes 的版本。28 项检查包含旅行封存、补件与原生包往返、上传日志失败时的事务回滚与重试、提交后不依赖额外读取、状态冲突时的对象清理。以下 scripts、构建与验收记录路径属于完整网站，不随本参考快照提供；离线检查不代表已部署本次修复。

保留 Sites Vinext 集成。依照 Sites 技能使用 `install-dependencies.mjs`、`build-site.mjs` 和 `site-workflow.mjs`。`npm run db:generate` 生成 D1 迁移，托管发布应用迁移。`.openai/hosting.json` 的 `DB` / `BUCKET` 由 Sites 配置。环境密钥 `SITES_SERVICE_ACCESS_TOKEN` 在 Sites 服务端配置，不进入源码和前端静态包。

`node scripts/test-core.mjs` 执行不依赖第三方库的协议与 ZIP 测试；`node scripts/test-api.mjs` 使用 Node 内置 SQLite 和内存 R2 模拟器验证接口。需要 Node 24+，不替代生产验收。`node scripts/test-http.mjs` 在已启动的本机预览上验证真实Worker/D1/R2文件往返。首版类型检查、构建和桌面/手机布局验证已完成，验收记录见 STATUS.md。

## MCP Events（2026-10-27）

事件 `analysis_task.submitted` 支持按 `type`（receipt / statement / general）筛选，省略表示当前用户所有类型。仅在 uploading / needs_info 提交至 queued 时触发；助手退回队列、发布结果不触发。投递携带 taskId、inputRevision、type，原文件通过现有工具读取。重复事件应先读取任务，仅处理 queued 且资料版本一致的任务。

发布后在插件页确认事件已被发现，必要时重新扫描。使用网页版 Work 或桌面 Work + Cloud，委托“持续监控余量分析交接台的新提交任务，读取资料，按任务附件中的余量协议分析、校验并发布；若 purpose=command 或 monthly-review，先读取 yohaku-command-protocol-v1.md、能力清单和账本结构，再读所选记录/源文件或月汇总；原样复制 book_id 和两个 digest，仅返回 yohaku.command-plan v1 JSON。普通无步骤结果为回答；月评的非空 message 为评语、steps 为可选建议，不能新增 review 字段。不替用户声明 USER_FACT、代勾或声称已执行。永不恢复备份、操作凭据/设备或永久删除；按 forbiddenAlternatives 说明可用替代，按协议合理推断并在 message 列出假设，当前日期与日本信用卡未说明的方式按协议约定；可空政策保留未知，不因这些字段空缺停止办理。仅关键对象/金额等无法合理确定时标记待补充或返回 questions 与空 steps”。网站部署不会替用户创建订阅。新订阅仅覆盖后续提交，不重放历史；现有待处理任务仍需单次委托。

MCP 同一认证端点提供 events/list、events/subscribe、events/unsubscribe。订阅按用户隔离，默认一天、最长七天，ChatGPT 在 refreshBefore 前续订。即使请求无限期订阅也授予有限有效期。回调先通过签名 challenge 验证；密钥轮换保留五分钟双签窗口。密钥仅保存在服务端 D1，不返回任务 API 或日志。

当前回调仅允许四个明确的 OpenAI 主机：chatgpt.com、api.chatgpt.com、api.openai.com、connectors.api.openai.com（HTTPS 默认端口，禁重定向）。请求使用 redirect: 'manual'，不跟随 Location；订阅验证拒绝非 2xx 响应，事件投递将 3xx 记为失败。这是一条窄范围主机白名单，不是支持任意 webhook 的 DNS 固定连接代理。若实际 ChatGPT 提供其他主机，订阅会明确失败，须先核实官方归属再修改白名单，不能直接开放任意地址。

状态变更和通知入队在同一 D1 事务中提交。Worker 在成功的 /mcp 或 /api/v1 请求后用 waitUntil 投递，单轮约24秒；网络错误、408、429、5xx 最多三次指数退避，重试沿用 eventId，410 停用订阅。失败写入任务历史，需人工重新委托。中断的待投递记录保留，下次成功 API/MCP 请求会恢复；没有独立 Cron，因此完全无后续访问且 Worker 中断时不保证继续重试。2xx 只代表事件已接收，不代表分析完成。

新增迁移只创建 mcp_subscriptions / mcp_deliveries 和索引，不更改原任务与文件。`node scripts/test-mcp.mjs` 验证工具兼容、订阅隔离、签名、提交触发、重试及取消。真实 Work 订阅和手机闭环须另行验收。

手机照片导入可按全局设置优化或原样保存；分析读取已保存图片，打包不再转码，ZIP大小/SHA对应实际入包字节。具体尺寸、编码及回退规则见 [业务格式](lib/formats/README.md)。

办理任务读取手机随附的协议与能力目录。账单确认的预测影响、下次扣款以及资金估算和下界由手机计算，工作台按原文件交接。

账户与规则办理遵循任务携带的能力清单。account.save 的 defaultCardPayment 省略时，旧卡沿用原值，新卡采用 SINGLE。financialRule.addVersion 在手机预览中列出可重算期次、受保护事实、阻断原因和可回填消费，确认后一起写入和撤销。账户上下文的 attention 给出各原因的笔数；非负债账户只在有问题时带该字段。RECORD_BEFORE_OPENING 是早于期初日又改变余额的记录（任何账户），OPENING_PLANS_EXCEED 是期初计划本金合计超过账户期初欠款，SETTLED_WITH_REMAINDER 是账上已还清而计划或合同仍有剩余；这三项先核对原始资料再提方案，不要只为消除提示而改数字。银行入账借入使用专用 financialBorrowing.save，可分别给借入日和实际到账日 receivedDate。

还款补证（阶段 2b）。financialRepayment.save / confirm 使用原 eventId 补录 paymentEvidence，跨币种的实收或已解释组成可按实际换算凭据提供 explainedInSource。试运行和范围导出包含原付款币种的待查差额。实扣 50,120、本金 50,000、息费已知为零、实收待核时，可保留 120 待查。确认清偿仍需手机 USER_FACT。参考 Web/MCP 通过 general 任务转交本机随附的能力、schema 与所选 records，不自行换算或记账。

本版流水任务在 context.statement_output 声明 period-evidence-v1，状态及允许字段见流水格式表。分析助手从 get_analysis_task 的 outputRules、outputSchema 或分析包 INSTRUCTIONS.md、result.schema.json 读取本任务规则。旧任务只处理交易，必须表达整期或覆盖含义时提示升级并重建任务。参考服务将 schema 错误保存为 draft，发布时返回 422；MCP 工具调用把该错误放进 isError。上线前用新旧任务分别核实实际部署版本、提交及授权发布。

手机按可选目标将流水任务显示在对应账期或账户下。跨期资料保留原范围；通用入口可为贷款账户提交资料。结果仍须匹配当前输入修订，用户在本机领取、预览后保存。补充原批次时继续传递其批次 ID 和上一结果引用。

从账户、扣款差额或提醒创建的 statement 任务带 account_type 和可选 statement_target，保存手机所选期间、扣款日、问题和补图原批次。原件明确期间且明示零笔可交付 rows=[]、complete=true。空白、缺页或期间不明时请求补资料。单笔详情和局部截图按实际日期交付 complete=false，issues 仅列真实疑点。助手先提交结果，再经授权发布。手机预览显示笔数与实际范围。用户可仅归档，也可在局部资料预览中选「导入，这就是本期全部」，核清整期各批次后在手机确认清单。整期头可打开原账期核对，暂定金额保留原件状态。领取记录保留该版本的原件 ID 和 SHA-256，设备恢复后可在原站点仍可用时取回对应文件。

从流水行另发办理时可按账户及期间选取 records。statement_batch 与 statement_row 提供覆盖、组成、原件位置和范围内的关联／候选分录。消费实际结账年月采用 entry.update 的独立 cardBillingMonth 补丁；根据本次任务附带的能力清单判断支持范围。

阶段 4c。能力附件标记 statementFactReview=batch-selection-v1；statement.componentLink 处理原件组成和具体账单修订。来源行修正用 entry.update 的步骤顶层 evidence，前序金额等业务依赖放步骤顶层 depends_on。Web/MCP 校验范围、版本及依赖，可查看待手机确认的来源事实；手机重算实际保留集合并确认。旧手机按当次能力附件处理，需要新版批次办理时升级并重建任务。

### 本期扣款信息（Room 49）

云端按本任务能力清单使用 financialRequest.confirm。仅在流水任务声明 request_amount_basis=true 和 period-evidence-v1 时，原件金额口径与截至时点可写入 statement_info.amount_basis、amount_as_of；旧任务省略。单期仍用已有命令。还款后余额 7,000 已包含实付 3,000 时，覆盖项只备 7,000。示例及撤销语义以本次办理任务附带的协议与能力清单为准。

同一期多个实扣可合并推导已知组成，包括此前的同期未清偿付款；若本期息费全为零，部分实扣即减少本金。期初前的信用卡消费可用 statement.componentLink 关联对应的期初预测账单，也可用 statement.openingDebt 在没有对应账单时核实该行已含在期初余额。

还款按目标记录归属。financialRepayment.save / confirm 的 allocations 可分别传债务币种的 credited 与 creditEvidence。记录范围内导出 creditedMinor、creditedCurrency、creditEvidence。既有银行出账传 eventId，可附 expectedEventRevision；本期扣款信息可传 requestId 和 requestVersion。补证与确认都修订原付款，可推导的付款以 DERIVED 减少本金，confirm 以 PLATFORM 记录平台凭据。两步分别绑定手机 USER_FACT；重复出账在仓储预览中核对，原方案效果变化后须重新预览。

账户的账单日与扣款日按生效日分版。只保存基础设置时使用 financialRule.addVersion 的 billingBaseOnly；启用方式时用 billingBaseId 引用该户基础版本，方式单独填写的账期优先。账户、额度、规则和已知 OPENING 首期可整组试运行与撤销。技术参数记录实际值、来源及默认版本。

手机能力支持 percentagePayment 时，可按规则说明页或口述提交 financialRule.addVersion 的 CREDIT_LINE 余额比例表。LAST_BORROWING 在下次借入前保持基准；以 minimumPaymentOnly=true 建池时仅估计下一次最低总额，未知本息保持空值。来源、取整、可选日和顺延均随账户条件保存。

办理结果按 yohaku.command-plan 的 steps 顺序显示动作、对象、输入摘要和前步引用，未知命令保留标识；可展开下载文件的完整原文。脱敏对照样例 fixtures/command-plan.ledger.valid.json 依次建账户、分类、记账并编辑备注。手机试运行、USER_FACT 与发布授权沿用现有流程。

本任务能力清单列出 statement.confirmNoActivity 时，可在已上传 records 的账户、日期范围内提出严格零笔声明。工作台核对账本结构、日期、分录与原件行。手机核实整个请求及同起日旧区间均获授权后，用户勾选提交，可整批撤销。范围导出按窗裁剪和汇总声明，部分账期的 status 为 null。完整声明的 mode 区分 NO_ACTIVITY（无交易）、ALL_LISTED（导入明细）和 MANUAL（对照银行 App 在手机逐笔确认）。部分区间不提供模式、有效性或清单成员。核对历史可单独撤回该声明，其他命令步骤继续生效。

## 旅行 C 批 · T07a 币种协商（2026-12-28，本地参考实现，未部署）

沿用 HTTP 和文件协议 v1。GET /api/v1/types 在 receipt、statement、general 下分别返回 currencies 数组。办理和月评使用 general。手机按任务类型取双方交集，以 context.currencies 固定本次任务的范围。站点或旧任务没有声明时仅用 JPY、CNY、USD。显式空集不支持任何币种。重试和补件沿用原范围，不得默默扩大。以手机任务附带的能力和输入 schema 为准。
JPY、VND 使用整数，CNY、USD、THB、SGD、IDR、MYR、PHP 的文件金额使用两位小数。命令 minor 及月评汇总仍按最小单位给整数。建任务及上传前检查手机生成的全部业务字段，包括每个小票分包的原币和入账币、流水目标及标识文件、账本结构、所选 records 及月评的各账户。流水标识只需目标账户。能力枚举、商户名、备注与用户提供的图文不作账务金额扫描。无法表达时保留本机资料并提示具体币种，不改写金额。
参考服务在提交任务时检查结构化资料，MCP 详情与分析包按本次范围提供小票和流水结果 schema，提交结果和发布均复核。旅行资料仍留在本机，未增加旅行办理工具。上线前另验实际站点返回的能力和旧任务往返。


## 旅行办理增补（2026-12-30，参考实现）

- 在原工程对照迁移 0002_travel.sql。新增封存输入、分片会话、私有对象、回件关联与回执，保留旧表。移动路由为 app/api/v1/[...path]/route.ts 的参考分发函数，仅补交接范围。合入原站时保留原有设备管理与普通任务回执。平台身份必须由受信网关提供。
- 手机对可用于本次用途的 Google 地名逐项核对，并另行确认保存和分发风险。仅在文字中点名时，必要署名作为 SOURCE 中 purpose 为 PLACE_ATTRIBUTION 的 UTF-8 纯文本随本次输入或补件封存，逐行列出名称与来源。不得将署名用作证据、订单凭证或可修改地点。核对勾选与摘录留在手机。该确认不替代来源授权。
- 可编辑草案的 node.save、booking.save 可在 place 输入本次 trip.fields 中实际发出的 version 字符串。仅当能力中的 place 标有 x-travel-version 才支持。已有地点禁止改用本机地点编号、按名称推断、重复新建或套用其他任务的版本。仅关联原地点与当时版本，不修改地点，不授予其他站点或订单权限。旧能力继续支持先 place.save 再用前序引用对象。选定地点供参考，不得按名称、版本或同名地点扩展可改站点与订单。仅 trip.days、trip.nodes 和 trip.orders 中经授权的对应目标可用，保留锁定项。可编辑草案与只读检查均可在 trip.fields 按 version 提供未排期或历史地点。个人库任务无旅行目标，使用一份 purpose=PLACE_SELECTION、role=SOURCE、MIME 为 application/json 的文件，内容是与 trip.fields 同型的字段数组。PLACE_ATTRIBUTION 和 PLACE_SELECTION 均不能作订单凭证或证据。补件保留原授权。协议金额为按币种精确换算的最小单位整数，手机显示和编辑使用普通币种单位。
- 合成文件联调可将 TRAVEL_SCOPE_INPUT 设为 Android 仪器测试 TravelRepairTest.selectedTravelContext 生成的 repair/scope 绝对路径，再从交接包根目录运行 node contract-test.mjs，在内置个人库样本基础上核验九组手机输入的逐组封存。

- `GET /api/v1/types` 声明 `travel-v1`。旅行与小票、流水共用既有工作台及鉴权。站点和参考端仅为兼容旧版 Android 返回 `noCharge=true`，表示余量自身不收办理附加费，不表示已核实托管费用。新版手机忽略该字段，缺省或为 `false` 均不影响办理。通用文本任务与旅行专用流程隔离。旅行输入按 expectedFiles 和当前 inputRevision 条件封存，补件传新的 submissionId 与 previousSubmissionId。分析包中 travelSeal 来自当前封存。
- ANSWER / PLAN 用 submit_analysis_result。PACKAGE 用 revise_travel_package 按 uid 增删、移动、排序与更换已授权地点，调整相邻路段及未付估价，或经工作台授权 POST tasks/{id}/travel-results 声明 TRIP 与 CHANGES、GET 同路径下的 {uploadId} 查询、POST {uploadId}/{artifactId}/{index} 带原始二进制、X-Part-Offset、Content-Length 与 X-Content-SHA256，最后 POST {uploadId}/complete。只允许原 owner 和当前封存修订。最大 96 片，每片至多 1,000,000 B，整包及展开合计上限 24,000,000 B，说明至多 2,000,000 B。过期上传在开始新会话时清理。完成后仍需独立核对并发布领取。
- fixtures/travel/reference 记录两家未排收藏和 D3 的手机输入。运行时 TRAVEL_TEST_OUTPUT 指向已建的空目录即可保存 reference-answer.json 和 reference-seal.json。重新生成会有新的任务、文件和封存身份。
- 运行上级目录 contract-test.mjs。travel-contract.mjs 使用 Android 生成的 fixtures/travel，协议文件使用本包 lib/formats 中同字节副本。TRAVEL_TEST_OUTPUT 指向可写目录时额外保存 returned.yohaku-trip 供 Android 读回。全程不接触实际站点。

- build/sites-worker.ts 的 scheduled 入口可按部署方已有定时触发器清理超过 24 小时的未完成上传，发起新上传也会执行本用户的回收。缺少定时任务时，24 小时是会话的使用期限，不能承诺到期即从对象存储删除。已完成的草稿与正式版本按任务历史保存。

- 使用 [travel-package.ts](lib/travel-package.ts) 对照具体授权和清单。变更说明分列 changed、removed，未授权、固定与已关联的站点和原件不可覆盖。旧路段不再相邻时保留为待补。未报价的新路段不沿用旧票价。新增 booking.attach 只向已授权订单添加明确保留的凭证。天序按 dayNumber 从 1 起算，不推移真实预订日期。
