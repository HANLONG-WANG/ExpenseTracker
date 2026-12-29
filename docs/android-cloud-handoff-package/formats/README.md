# 余量正式文件协议 v1

下面前四种 UTF-8 JSON 格式用于文件转换，不是备份或同步。银行文件与小票商品文件用途不同。应用不会OCR、连接金融机构或自动上传文件；用户在应用内主动把原始资料交给已连接的云端分析台，分析台按本说明生成文件，返回后用户须在应用预览并确认保存。这些云端转换格式不提供本地导出或手动选文件导入入口；用户手动的本地完整备份/恢复另用 `.yohaku` ZIP / `yohaku.backup` v1（整份替换、不加密、不同步、不自动备份，系统云备份仍关闭），见[实现规格](https://github.com/HANLONG-WANG/ExpenseTracker/blob/master/docs/implementation-spec.md#34-手动完整备份--恢复formatversion1)。

| kind | Schema | 用途 |
| --- | --- | --- |
| `yohaku.import-identifiers` | [schema](import-identifiers.v1.schema.json) | 应用随云端流水任务附带的当前账本及账户标识，供转换时引用 |
| `yohaku.statement` | [schema](statement.v1.schema.json) | 独立银行/信用卡核对资料，不产生正式账目 |
| `yohaku.receipt-bundle` | [schema](receipt-bundle.v1.schema.json) | 小票图片ZIP中的 `manifest.json` |
| `yohaku.receipt-items` | [schema](receipt-items.v1.schema.json) | 回填已有小票商品，不改交易金额 |

每种完整示例在 [examples](examples/)；示例UUID只用于说明，不能替代用户实际ID。bundle示例的校验值与大小是占位示意，不能作为真实ZIP。实际打包必须计算小票图片字节的SHA-256和大小。

## 文件转换的共通字段与约束（前四种格式）

`kind` 必须准确，`version` 必须是整数1；未知版本拒绝。兼容的额外字段可忽略，不能依赖额外字段产生业务效果。未知值使用 `null` 或省略可选字段，不能填0、空日期或猜测金额。所有ID均为规范36字符UUID（大小写可接受，但生成和交换时保持原ID文本）；账本、账户、交易、小票、图片ID只从应用提供的标识/清单复制。file_id、row_id、bundle_id、item_id由生成方分配稳定UUID，重发同一结果时保留ID；不要每次转换同一文件都换ID。

货币对象为 `{"currency":"JPY","amount":"1200"}`，JPY、VND 使用整数，CNY、USD、THB、SGD、IDR、MYR、PHP 恰好两位小数，如 `"12.50"`；不允许指数、正负号、千位分隔、前导0或JSON数值。普通金额非负（流水余额见下表），不能超过应用Long最小货币单位范围（9223372036854775807）。方向独立表达。数量和单价允许更多小数位；汇率必须大于0。未知金额与已知0不同。

按本任务 `context.currencies` 限定实际可用币种。没有声明的旧任务仅支持 JPY、CNY、USD。小票商品使用原消费币种，入账额保留账户币种。流水的 `original`、手续费和账户结算金额各自按所填币种检查。任务无法表达原件币种时，请求补充或升级后重建任务，不能猜汇率、换币或漏行。金额字符串遵循上述小数位数，办理命令的 `minor` 等字段仍以整数表示最小单位。

日期为有效公历 `YYYY-MM-DD`。明确时刻可用 `occurred_at`（带偏移ISO时间）和 `time_zone`（IANA时区），不从摘要猜测日期。修订号为正整数。

JSON Schema检查结构/类型；应用还检查唯一性、日期区间、语义一致、账户与图片归属、金额精度/范围、修订等。schema通过不代表可写入当前账本。文件整体校验，任一错误都不保存半份资料，错误提供字段路径。

## 银行/信用卡转换

1. 从任务附带的标识说明中，将 `book_id`、`account_id`、`account_currency` 原样填入。不要按账户名称猜ID，不需要完整卡号。
2. 填写 `file_id`、`source` 和原件实际列示的闭区间 `from/to`。优先读取查询期间抬头。连续列表若能看见边界外相邻交易，可取该交易的次日或前一日作边界，排除边界外交易。单笔详情或局部截图使用可见交易日期，并填 `complete:false`。仅因范围有限，`issues` 留空。真实辨识疑点逐条保留行号与原文。只有原件明确列出期间且明示零笔时，才填 `rows:[]` 和 `complete:true`。空白、缺页或无法判断实际期间时设 `needs_info`，请求带期间抬头的明细或缺少的页。请求中的目标日期只用于手机定位。
3. 明确 `date_basis`：`posted_date` 表示实际入账日，`occurred_date` 表示交易发生日。每行 `date` 必须采用该语义；若对应可选日期也提供，两者必须相同。银行账户通常用入账日，信用卡通常用明细列出的利用日；按资料格式判断，只有资料本身确实看不出时才向用户核对。收支方向按金额栏或正负号判断。
4. 每行填写唯一 `row_id`、`date`、`direction`、`settlement`、`summary`；银行原流水号/页行号放 `source_ref`。同日同额真实多笔必须保留各行。摘要原文保留，转换辅助解释另放 `note`。
5. `settlement` 是此账户的实际入账金额（币种必须与账户一致），流入in、流出out。信用卡消费out、还款退款in。银行付款out、收款in。可选 `original`、`occurred_date`、`posted_date`、`fees`、`exchange_rate` 只填已知事实；`event_hint` 可为expense/income/transfer/repayment/refund/borrowing，仅辅助查找。
6. 根据创建任务时的 `context.statement_output` 选择输出。只有精确值 `period-evidence-v1` 允许下表的账期证据。旧任务只接收原 v1 区间交易行、`complete`、`issues`，省略整个 `statement_info` 及新增字段。旧手机会用任意账单头预填单笔，单看旧格式金额无法证明它属于哪一期。原件需要表达整期、组成覆盖或其他必要证据时，设为 `needs_info`，告知“请升级手机并重建流水任务”。用户备注、应用版本及办理任务的能力文件均不参与判定。

| 位置 | 可选字段及含义 |
| --- | --- |
| `statement_info` | `original_period` 是原件标注的账期月份 YYYY-MM（照原件抄，日本卡常印付款月）；实际账期起止用 `period_from / period_to`，与顶层交易区间分别填写；`closing_date` 是结账日，`payment_date` 是扣款日，原件有就必须填写。手机按 `closing_date`，其次 `payment_date` 与本卡规则确定结账月，两者都没有才使用 `original_period`。独立保存原件的 `principal / fees / total` 货币对象。 |
| 账单范围与状态 | `scope` 为 `whole_period / single_installment / unspecified`。`status` 为 `confirmed / provisional / unspecified`。原件未说明用 unspecified，缺省表示此文件未提供该事实。只有原件明确指向某个期次才标单期。 |
| 覆盖 | 顶层 `complete` 只管 from–to 的所有真实交易。`statement_info.components_complete` 单独指本期应付组成齐全（true）、有缺（false）或未知（null/省略）。交易齐全仍可能缺往期分期、息费。 |
| `rows[]` | `payment.method` 为 single、installment、revolving、bonus、deferred、other；`payment.installment_number / installment_count` 分别是从 1 起的期序及总期数，期序不能大于总期数。`current_share` 是本期份额；`settlement` 仍是本行真实收支。 |
| `statement_info.components[]` | `kind` 为 purchase、installment、revolving、interest、fee、carryover、credit（抵减）或 other；`amount` 是非负的当期组成金额。可用 `row_id` 指向本批行，或用 `original_date / original_period / payment / source_ref / locations` 指向往期来源。组成不是新交易；区间外原利用日只放组成或本行明确的辅助日期。 |
| 来源 | 行、账单头、组成及期初期末余额各可有 `locations[]`。每项的 `file_id` 复制本任务输入原件 ID（标识 JSON 除外），补图可沿用原资料已有的原件引用，可加从 1 起的 `page / line`。同一事实来自多份原件时逐份列出。行与组成可另保留原文 `source_ref`。 |
| 余额 | `opening_balance / closing_balance` 各含原件的 `date` 与货币对象 `balance`。行内 `balance_after` 为该行日期的行后余额。余额以目标账户的 App 账面口径表示：银行存款为正、透支为负（in 加，out 减）；信用卡和贷款欠款为正、溢缴或贷方余额为负（消费或借入 out 加，退款或清偿 in 减）。原件正数「ご請求残高」若明确为欠款余额则保留正号，「お預り金」表示溢缴时取负号。贷款若仅列含未入账息费的还款总额，不能将它当成未还本金。仅列本期应付总额时填 statement_info.total，不能当成账户余额。只有余额允许负号，禁止负零；JPY 为整数，CNY/USD 固定两位小数。按账户币种验证，最小货币单位范围为 −9223372036854775808 至 9223372036854775807。本期份额和组成金额也使用账户币种。 |

手机对照时，标在区间首日的期初额取当日交易前账面；前一日结转取该日终账面。行后余额须对应原行。按发生日排序的明确时刻可用于确定同日先后，入账日口径不能用消费时刻替代入账顺序。保留原件明确的页行与余额；JSON 数组位置不表示先后。

换生成的文件／行 ID 或行顺序后，内容指纹仍能找到原批次；引用本批行的组成跟随行一起比较。补图任务的 statement_target.batchId 指定要更新的原批次。合并原资料与新增截图后返回完整的一份结果，未变化的行沿用 row_id，旧行可保留原结果已有的页行引用；若原资料无法取得，请求补充。file_id 可沿用。手机将结果 JSON 的 file_id 统一为目标批次 ID，保留内容未变的核对决定。无目标时，相同内容复用已归档批次；同 ID 的不同内容更新原批次，不同 ID 的新内容独立导入，区间重叠须确认。JSON 中可恢复来源身份；云端上传暂存图片不随整库附件离线备份。

从账户或差额处发起时，创建上下文可有 `account_type` 和 `statement_target`。目标含 bookId/accountId、所选 month 或 from/to、已知 paymentDate、问题 note；补图可有 batchId/rowId；已有领取记录时 previousResult 固定创建补图任务时的 taskId、resultId 和 version。具体期次可有 billId。手机在领取预览中分别显示原件范围、笔数和目标账期。局部原件可选择「导入，这就是本期全部」，经本地试匹配、处理待核项目、逐笔确认整期清单后取得人工覆盖。导入文件所声明的覆盖、余额与期次仍须取自原件；账单扣款月份可以不同于交易区间。用户也可在手机对照银行 App 逐笔确认；records 的 MANUAL 模式标明这种依据，整期应付与清偿仍按各自凭据判断。明细未声明完整顺序和余额是否含所有分录，校验器只核对单个余额的格式、币种、日期和范围。

领取经预览保存为本地资料。整期、暂定、状态或期别未证实的头只作待对正资料。只有 confirmed + single_installment、原币种一致、扣款日与合计及已知拆分符合账单规则，才开放单期确认预览。补记一次付消费时，手机可采用已确定原件的扣款日及明确归属于该行的本期金额建立实际账单。整期总额不分摊给交易行；期初覆盖待核、原件状态未明确或缺少行金额时列出缺项。原件按输入 ID 与 SHA-256 打开；同一任务各结果版本保留当时的来源。完整备份可在新设备恢复识别 JSON 和来源身份；离线缺图可从同一站点取回原件或补图。

示例目录的 `statement.valid.json` 是旧版交易，`statement.period.json` 含贷方余额和往期分期，`statement.partial.json` 展示缺少第二页的暂定账单。`statement-tasks.json` 列出新旧任务上下文。实际转换须替换为任务提供的身份。

同账户、同方向、指定日期语义和实际金额精确一致才能完全匹配；逐条占用资金端。同日同额有多条流水或多个候选分录时留供人工选择。日期/金额差异留作人工处理；接受差异仍为差异。转账和还款两端各自核对，不将未导入的另一账户判漏记。相同内容指纹提示重复，区间重叠单列提示，不能按同日同额删真实行。

预览取消不写入。确认导入只写独立核对资料并保留原文件。用户补记必须选择类型，进入普通表单并主动保存；外币实际确认另作影响预览。删除核对资料不删手工账目。

## 小票图片ZIP与商品转换

导入时可按全局“照片保存方式”设置优化（默认节省空间），也可在本次表单切换原样保存；在记录详情页为没有小票的记录补加小票时直接使用全局设置。节省空间模式下，所有 MIME 为 `image/*` 的图片都重新编码，不按截图、PNG、GIF 等格式豁免：小票短边 ≤ 2000px、JPEG 质量90；图片附件长边 ≤ 2560px、JPEG 质量85；等比缩小且不放大，EXIF 方向烘焙到像素，输出 sRGB SDR，去掉 gainmap，透明区域合成白底，不保留 EXIF/XMP、GPS、机型或动态视频。优化后 MIME 为 `image/jpeg`、扩展名 `.jpg`；原样保存及非图片保持字节不变。源文件完整读入后若格式不支持或损坏而无法解码，原样保存并提示数量；读取、写入或数据库失败不走回退。

上传打包与备份使用已保存的图片字节，打包时不再转码；ZIP 中 `sha256` / `size_bytes` 是实际入包字节的校验值与大小，MIME 也对应保存后的文件。

ZIP包括根目录 `manifest.json` 和 `images/<receipt_id>/<image_id>` 小票图片，无普通附件。每张图含image_id、从0连续的position、path、实际入包字节sha256（小写64位）、mime_type与size_bytes。不要解压路径穿越或绝对路径。多包保持同一bundle_id，用part/parts（1起）关联；每张小票及其图片完整放在同一包，不跨包拆一张小票。

清单每条包括record_id、receipt_id、record_revision、receipt_revision、原交易date、merchant（未知可null）、original货币及可选settlement。原币金额与账户实际金额分开。仅用户选中的未整理小票打包上传，打包时不再压缩或改写已保存的图片。提交后仍待回填，不意味着已整理。

助手读取清单和小票图片，返回 `yohaku.receipt-items` JSON，原样复制bundle_id/book_id及每张小票的record_id/receipt_id/两个修订号。每条 `currency` 取原交易币种，`image_ids` 列出本次识别的小票图片ID。不得把信用卡换算金额当商品原币总额。

每个item包含稳定item_id、image_ids、uncertain_fields；name/quantity/unit/unit_price/line_amount/note可未知。数量如 `"0.5"`；行金额按原币精度。商品图必须属于本条image_ids。`uncertain_fields` 只列填了值但不确定的字段名（应用在保存前的预览中标出），留空的字段不列；`note` 保留具体问题。无法看清时不要猜名称、数量或金额，留空即可。

`adjustments` 列税费tax、折扣discount、运费shipping及其他增加other，金额为正；折扣从小计扣除。`included_in_items:true` 表示已含商品行，不再次加减；false时另计。其他减少请用discount并说明。receipt_total为票面总额，未知null；complete只表示票面商品是否都已列出，与日期、店名无关。issues只写看了页面也看不出、需要用户处理的问题（某行可能读错、票面数字互相对不上、图片缺失可能漏商品），每条一句并指明哪一行；不核对日期和店名，不写与原记录的金额差（应用自行计算），不解释字段为何未知。已知商品小计只累加有line_amount的行，不用quantity×unit_price臆造缺失行金额；再计未包含的调整得到已知合计。即使complete为true，只要有行金额未知，仍呈现不完整。

应用用票面合计（未知时用所有行金额都已知的已知合计）与原消费比较，有差额时提示检查；所有行金额已知时还比较已知合计与票面合计。差额可以保存，绝不自动改交易金额。目标/账本/来源图片不符拒绝；记录或小票旧修订、已有商品重复替换需明确预览确认。替换原商品而非追加；新增未识别图片仍待整理，不能删除已有图片或偷偷覆盖新手工编辑。

## 错误样例

- `statement.invalid.json`：JPY小数、重复row_id、行日期越过区间。schema能发现精度错误，应用同时报告行ID与区间语义错误。
- `receipt-items.invalid.json`：商品引用了不属于本条来源图片的ID，结构合法但语义拒绝。

有效示例只证明文件格式；能否关联取决于当前账本真实数据及打包修订。

## 云端办理格式（v1，阶段8最终校对）

以下五种使用 `format` 字段，采用最小单位整数金额（币种由字段或关联账户明确），**不采用上面的转换格式金额字符串与可忽略额外字段规则**。办理输入严格拒绝未知字段；命令、版本、引用、数量与 digest 还须由本机注册表进行语义校验。

| format | Schema | 用途 |
| --- | --- | --- |
| `yohaku.command-plan` | [schema](command-plan.v1.schema.json) | 助手返回的办理方案；最多500步；只能引用前序步骤的有类型依赖；用户事实不可由助手填写 |
| `yohaku.capabilities` | [schema](capabilities.v1.schema.json) | 本机注册表导出的能力清单、共享引用定义、永久边界及 catalogDigest |
| `yohaku.ledger-context` | [schema](ledger-context.v1.schema.json) | 专用结构导出，含生成时间、覆盖说明、contextDigest；不直接序列化数据库 Entity |
| `yohaku.monthly-review` | [schema](monthly-review.v1.schema.json) | 手动确认提交的月度汇总、月计划快照；结果仍为 command-plan，评语在 message、建议在 steps |
| `yohaku.records` | [schema](records.v1.schema.json) | 用户选择日期范围或账户范围的未删除记录；按账户包含相关转账两端 |

完整协议：[yohaku-command-protocol-v1.md](yohaku-command-protocol-v1.md)。应用源文本是 `android/app/src/main/assets/yohaku-command-protocol-v1.md`；此处及安卓交接包是同步副本。正常/错误样例位于 `examples/`：错误样例分别演示助手代填事实、无效执行模式、缺少 contextDigest、金额类型错误；另有批量分类正常样例。方案样例 digest 的64个0仅作占位，实际方案必须复制任务附件值，不能直接用于本机验收。`capabilities.valid.json` 例外：由真实 `CommandRegistry().export()` 生成，保留真实 catalogDigest；JVM `CommandCapabilitiesTest` 校验本文件与交接包副本。更新时在 `android/` 运行 `./gradlew -Dyohaku.updateCapabilities=true :app:testDebugUnitTest --tests com.yohaku.expensetracker.data.command.CommandCapabilitiesTest`，同一开关还生成两处 `command-plan.v1.schema.json`，内容与任务附件 `yohaku-command-plan-v1.schema.json` 一致；不要手工维护这些生成文件。

云端命令覆盖账本、记录、规划、金融/额度、文件/偏好及月计划，执行方式有transactional、post-commit和interactive；全部以本次任务能力附件为准，不能只依据早期四命令样例。金融规则使用领域字段及显式未知值；非一次付预测必须明确原合同起始期数。不完整规则允许保存；缺少可计算预测的资料时显示缺项并阻止整批执行。

command-plan schema 由注册表完整生成，含全部命令的 inputSchema、步骤分支及严格顶层结构；每个办理/月评任务均附 `yohaku-command-plan-v1.schema.json`。先用它校验结构，业务可执行性仍以手机预览为准。日期/月份和已强制的固定范围由字段注解及共用 helper 生成并由本机解释。月评评语写message、建议写steps，不能新增review或代填USER_FACT；无步骤回答仍须正确book_id及两个digest。普通办理实际必带协议/能力/方案schema/结构四份，按选择另附records/源文件；月评初次为协议/能力/方案schema/结构/月汇总五份。阶段8修正实际确认示例、枚举、过时说明并补任务放弃边界，触感反馈及扫描偏好增量已通过上述入口生成并核验能力样例和方案 schema（含 catalogDigest）；该测试还检查完整方案 schema 的全部命令分支、所有命令示例以及生成文件一致性。

助手往返首轮修订：结构导出增加可兼容旧快照的asOfDate/zoneId，book.values补initialized/setupStep；任务context.source_files标明初次用户源文件名称，非新增附件。协议集中说明合理推断/日期/额度可空值及完整建卡示例、月计划即时更新和日期范围未补跨范围退款的限制。entry.update.targets导出oneOf和ids的minItems/maxItems/uniqueItems，本机解释同一约束。能力复用说明按各命令区分，需验收方再次生成能力样例。

### 支出不计入预算（2026-11-06）

`entry.create`、`entry.update`（及共用字段的 `entry.confirmActual` / `entry.prepareDraft`）支持 `budgetExcluded` 布尔值：新记录默认 false，部分更新省略保留、显式 false 取消，不能为 null；仅 EXPENSE 可设 true，其他类型设 true 校验失败。仓库没有 `entry.save` 别名。排除月/分类预算及其待确认笔数、预算节奏与提醒，退款和手续费随原支出；分析、账户余额、日历实际金额与活动自身预算仍计入。`template.save` 是完整替换，budgetExcluded 默认 false，仅支出模板可为 true；`template.createEntry` 带入模板值并允许 set 覆盖。周期规则、实例和固定预留不新增字段。

`yohaku.records` 每条记录导出 `budgetExcluded`；账本结构的 template.values 同样包含该字段。月评的 budgets 与 provisionalExpenseCount 使用排除后的口径，expenseMinor/categories 仍为实际净消费；确认页字段显示「不计入预算 / 予算に含めない」，撤销按原字段恢复。

### 手机主金额算式与云端草稿（2026-11-13）

手机支出/收入主金额可暂存尚未结算的算式；跨币种时该文本在`EntryDraft.accountAmount`，同币时在`amount`。这只是本地输入格式，不改变转换文件的十进制字符串规则，也不改变办理命令的最小单位`Money`对象。`ledger-context`/records不导出普通草稿。命令内部差异事实和撤销日志保留原始草稿JSON，未完成算式不是已记账金额；`entryDraft.reclassify`只迁移分类，不计算或提交金额。恢复本地周期付款草稿的`occurrence.pay`经共用适配器按账户币种HALF_UP结算主金额，无效算式使办理失败；正式金额、余额和预算继续只读已存记录。周期/分类预算改版仅改变本地展示分组，不新增云端接口或schema。

账户与规则办理遵循任务携带的能力清单。账户导出的 statementReminderEnabled 表示此户是否在首页提醒核对，account.save 编辑省略或传 null 保留旧值，新建默认 true。account.save 的 defaultCardPayment 省略时，旧卡沿用原值，新卡采用 SINGLE。financialRule.addVersion 在手机预览中列出可重算期次、受保护事实、阻断原因和可回填消费，确认后一起写入和撤销。负债账户上下文的 attention 给出各原因的笔数。银行入账借入使用专用 financialBorrowing.save，可分别给借入日和实际到账日 receivedDate。

从流水行另发办理时可按账户及期间选取 records。statement_batch 与 statement_row 提供覆盖、组成、原件位置和范围内的关联／候选分录。消费实际结账年月采用 entry.update 的独立 cardBillingMonth 补丁；根据本次任务附带的能力清单判断支持范围。

流水事实确认能力通过 statementFactReview 的 batch-selection-v1 标记协商。范围记录可查来源版本、实际关联、组成候选及账单修订。手机按批次重算保留步骤、两期与实际付款银行，依赖声明见办理协议。

### 本期扣款信息（Room 49）

云端按本任务能力清单使用 financialRequest.confirm。仅在流水任务声明 request_amount_basis=true 和 period-evidence-v1 时，原件金额口径与截至时点可写入 statement_info.amount_basis、amount_as_of；旧任务省略。单期仍用已有命令。示例及撤销语义见 yohaku-command-protocol-v1.md。

还款按目标记录归属。financialRepayment.save / confirm 的 allocations 可分别传债务币种的 credited 与 creditEvidence。记录范围内导出 creditedMinor、creditedCurrency、creditEvidence。既有银行出账传 eventId，可附 expectedEventRevision；本期扣款信息可传 requestId 和 requestVersion。补证与确认都修订原付款，只有经确认的本金减少欠款。

账户的账单日与扣款日按生效日分版。只保存基础设置时使用 financialRule.addVersion 的 billingBaseOnly；启用方式时用 billingBaseId 引用该户基础版本，方式单独填写的账期优先。账户、额度、规则和已知 OPENING 首期可整组试运行与撤销。技术参数记录实际值、来源及默认版本。

手机能力支持 percentagePayment 时，可按规则说明页或口述提交 financialRule.addVersion 的 CREDIT_LINE 余额比例表。LAST_BORROWING 在下次借入前保持基准；以 minimumPaymentOnly=true 建池时仅估计下一次最低总额，未知本息保持空值。来源、取整、可选日和顺延均随账户条件保存。

额度结构导出区分观察、旧基准与主动采纳，选定记录可导出待核补记。使用当前任务能力的 basisCheck / adoption，并保留手机事实核对。P2-11 的本地 CSV 转流水行级预览暂缓；已有 CSV 仍可作为云端任务来源。

## 旅行资料与离线旅行包 v1

旅行功能独立协商 `travel-v1`。请先读[协议旅行节](yohaku-command-protocol-v1.md#旅行专用-profile--travel-v1)。当前对照为本地参考工程，未部署。手机不识别外部文件的文字、表格或行程语义。原件保存、本机旅行包读写、整库恢复、云端提取各自确认。协商失败保留未发资料。普通办理能力摘要不包含旅行扩展。

可编辑草案的 node.save、booking.save 可在 place 输入本次 trip.fields 中实际发出的 version 字符串。仅当能力中的 place 标有 x-travel-version 才支持。已有地点禁止改用本机地点编号、按名称推断、重复新建或套用其他任务的版本。仅关联原地点与当时版本，不修改地点，不授予其他站点或订单权限。旧能力继续支持先 place.save 再用前序引用对象。选定地点供参考，不得按名称、版本或同名地点扩展可改站点与订单。仅 trip.days、trip.nodes 和 trip.orders 中经授权的对应目标可用，保留锁定项。可编辑草案与只读检查均可在 trip.fields 按 version 提供未排期或历史地点。个人库任务无旅行目标，使用一份 purpose=PLACE_SELECTION、role=SOURCE、MIME 为 application/json 的文件，内容是与 trip.fields 同型的[字段数组示例](examples/travel-place-selection.valid.json)。PLACE_ATTRIBUTION 和 PLACE_SELECTION 均不能作订单凭证或证据。补件保留原授权。协议金额为按币种精确换算的最小单位整数，手机显示和编辑使用普通币种单位。

手机对可用于本次用途的 Google 地名逐项核对，并另行确认保存和分发风险。仅在文字中点名时，必要署名作为 SOURCE 中 purpose 为 PLACE_ATTRIBUTION 的 UTF-8 纯文本随本次输入或补件封存，逐行列出名称与来源。不得将署名用作证据、订单凭证或可修改地点。核对勾选与摘录留在手机。该确认不替代来源授权。

| 输入或回件 | 格式与使用条件 |
| --- | --- |
| 协商和任务 | [profile](travel-profile.v1.schema.json)、[旅行上下文](travel-context.v1.schema.json)、[来源](travel-source.v1.schema.json)、[本人选中的流水](travel-records.v1.schema.json)。原生包无账本 ID。任务外层绑定账本 |
| 收藏排期与订单 | [手机输入](examples/travel-reference-context.valid.json)、[封存清单](examples/travel-reference-seal.valid.json)、[工作台回件](examples/travel-reference-answer.valid.json) 共享同一组版本与摘要 |
| 旅行命令 | [全集能力示例](examples/travel-capabilities.valid.json)、[内层方案](travel-plan.v1.schema.json)。每任务缩减授权后重算 digest。普通命令仍走原目录 |
| 版本与封存 | [提交](travel-submit.v1.schema.json)、[封存](travel-seal.v1.schema.json)、[示例](examples/travel-seal.valid.json)。补件另建提交身份。文件 ID 排序后计算输入集摘要 |
| 结果 | [外层结果](travel-result.v1.schema.json)、[分片](travel-part.v1.schema.json)、[整包说明](travel-changes.v1.schema.json)、[草稿改动](travel-draft.v1.schema.json)、[错误](travel-failure.v1.schema.json)。[示例](examples/travel-result.valid.json)中合成身份与摘要需替换 |
| 文件 | [manifest.json](trip-manifest.v1.schema.json)、[trip.json](trip-header.v1.schema.json)、[版本](trip-version.v1.schema.json)、[行程分片](trip-plan.v1.schema.json)、[assets.json](trip-assets.v1.schema.json) |

`.yohaku-trip` 使用 application/vnd.yohaku.trip+zip。单卷 ZIP32，每版本在 versions/ 下有一份 JSON，指向 parts/ 下以实际字节 SHA-256 命名的类型化行程。相同分片和 blobs/ 下的相同原件各写一次。格式版本、方案修订、Room 版号和 APK 版本相互独立。清单列出除自身外的全部路径、大小、摘要。rootHash 取去掉自身字段的清单规范摘要。正文为紧凑 UTF-8 JSON。未选内容不表示删除。本机最大 512 MiB，最多 2048 个清单条目，JSON 正文合计 12 MiB，单个原件严格小于 100 MB，每版最多 5000 个计划目标。摘要用于检查完整性，文件没有加密或作者认证。查看票据后再核实可用性。

用 CommandCapabilitiesTest 同步本目录和安卓交接副本的 travel-*、trip-* 结构与样例。该测试同时核对工作台 reference/lib/formats 中的同名结构、profile 和四份协议正文。按任务的授权与引用仍须由双方执行语义检查。

旅行授权目录有 30 项。node.save 和 tripDay.save 可用 dayNumber 传从 1 起的天序。缺日期的普通站点可留待安排，创建活动仍须先填写起止日期。booking.attach 引用 trip.orders 内的订单和已选来源，只追加凭证。长截图同一 containerUid 的分片按 order 排列，crop 为原图千分比区域，边缘少量重叠。

PACKAGE 交付独立 ZIP 与变更说明，changed 为新增、改动或重排的 uid，removed 单列显式移除。工作台按 uid 处理 edit、add、remove、route、estimate。授权外站点、已付关联、版本、原件和私人字段保持原样。端点不再相邻的旧路段标为待补，不能继续计费。
