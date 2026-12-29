# F 批 · 旅行文件、办理与分享

基线 c73443550b9333e393ba8beb3e7a276ef98bb2ec，Room 61 → 62。手机本机实现和参考工程离线契约已通过[第三次独立复审](travel-batch-f-recheck-3.md)。Google 来源名称 C1 已通过[本机补充复审](travel-batch-g-prereview.md)，真实渠道仍未开放。证据目录 `/tmp/travel-f-q8t74Ghb/`。T18 由后续 G 批验收。

- 已核对活动、资料收件、版本、出站投影、复制和办理边界。复用活动、PlanWriter、Revisit、TravelProjection、私有暂存和 mediaWrites。导入文件不授予外发权限。
- T15 先落离线容器、可移植投影和合并历史。T16 分开记录手机合成办理、参考工程契约、真实部署三项。T17 分开记录离线成品与托管。
- 真实工作台部署、账户费用和静态托管均未获验证。禁止实际上传、发布和操作真实账户。

## T15 开发验证

已增加 Room 62 迁移、旅行包编解码、选择投影、跨账本导入、历史及逆操作。当前容器以完整类型化行程为内容寻址分片，版本与原件分别列清单。正文与设备缓存、完整备份分离。原件须另选并确认，已订状态转待核，原票随所选原件离线保存。

设备面板第一次自动启动 SIGSEGV。使用指定 -gpu host 后，设备名尚未切换时面板对 5556 的重复启动返回 code 1。设备清单已显示 ExpenseTracker_API_36 在线，绑定 emulator-5554。安装前 before.txt 共 20 项，不含 .tripf53a4f26c685e。临时 isolated.gradle 仅在 :app Debug 使用该新后缀并关闭外部地图渠道。trip2.log 与 trip.xml 为首次实际通过的事务仪器测试，覆盖三晚单笔住宿、已选票据原件、未选备注和预约号、清除已付、方案、模拟写入失败后重试、跨账本导入、改期复制与撤销、重复阻止、双方改同一时间后按选择应用、增加无关清单再撤销，最后执行 verifyTravel。后续继续接入 UI、云端和成品。

## T17 成品初验

print2.log、products1.xml 和 products1/。三模板 1785×2526 分页图片直接作为 A4 PDF 图像流，正文按中日语言栅格化，无可复制文本层。离线 pdftoppm 渲染、人工逐页查看 9 页日文样本（*-sheet.jpg），三份 PDF 第 3 页用 pdfinfo -url 验到 Google Maps 注释。该样本只验渲染器，范围筛选单独验。静态清单和包仅在本机生成，StaticPublisher 用乐观版本比较、完整上传核验、老版路径并集和墓碑控制。替身验证中途失败、原版本不变、幂等重试及撤下一版保留其他版本。没有绑定托管服务，未进行任何发布。真实打印机、读者端及缓存撤回未验。

## T16 接续

新增独立 TravelRegistry，旧 95 项目录保持不变。generator.log 通过 CommandCapabilitiesTest 生成校验两套旅行 schema/样例。手机收件、独立任务、封存与修订、PLAN 与 PACKAGE 接口和参考工程正在联调。参考工程 0002_travel.sql、service、protocol、zip、MCP 第七项 revise_travel_package 和移动端路由已落地，mcp2.log 原 24 项契约通过。参考工作台 noCharge 保持 false，真实传输停止。该轮仅验证基线，旅行契约、确认撤销及界面见后续记录。

## 隔离联调与视觉检查

- cloudtest2.log 与 cloudtest2.xml。以合成 PDF 分别绘制去程绿、返程红及右半蓝。实际第一张上传文件为独立 PNG，去程左半，读取大小及像素。无 profile 不建任务。六件上传到第三件中断、沿原提交续传，补件封存新修订，拒旧结果，重复领取命中草稿。确认后 09:37 变 11:30，仅一次回执。新增独立行李项再撤销，恢复原时间并保留行李。重领仍为已撤销。
- mcp4.log。手机生成的合成上下文和包在 fixtures/travel。仅 Node 隔离进程临时将 noCharge 置真。工作台 service、MCP 及 HTTP 路由、SQLite 与对象存储替身共 26 项通过。SHA 与修订、缺件、补件、重打包、跨用户拒绝、相同提议重试、发布前撤走一片并补回、回执均有实际验证。returned.yohaku-trip 由上述工程生成并保存在仪器测试 assets。uiSmoke.xml 和 uiSmoke.log 通过，Android 原生读取修改后的 11:30 和保留的次日 12:00。
- visual.log 与 visual/ 下三主题中日文 384dp 48 张及 narrow.log 与 narrow/ 下三主题日文 320dp 1.3 倍 24 张，均 looks=all visual=true，人工查看分享菜单、导出、分页、保存弹层、云端办理和发起页。手账日期与数字在窄屏换行。TravelTestActivity 单独配置，窗口见各自 windows.txt。没有调整系统尺寸或字号。
- 旧 Word 文件为历史基线，保留原件。两份新的 travel-v1.docx 同字节，已渲染查看 word2/page-1.png。

## 追加验证与回修

- round.log、round.xml 为 9 项通过的串行仪器测试。包括完整备份恢复、旧活动命令撤销和旅行迁移。工作台返回包在手机替身分片下载时抽走第 2 片，不落草稿，补回第 2 片并撤走已缓存的首片，领取重试成功。比对修改 14:30、保留未上传备注、撤销恢复 09:37。静态托管替身另测空间为零时不切换。
- round-selected/ 是实际合成账本导出的成品。初次检查发现 E7 坐标在链接与正文直接输出，已在展示边界改为十进制度。重看 rendered.jpg 与 jpeg.jpg 两页，核过日文、照片、入住、Google Maps 署名，pdfinfo -url 确认第 2 页查询为 43.2006%2C141.001。pdfimages -list 为每页一张 1785×2526、216 ppi JPEG。identify 显示 ICC 色彩配置，没有 GPS。没有访问地图服务。
- 手机输入更新在 round-wire/。mcp5.log 26 项隔离契约通过。工作台包带独立协议副本。开放回件接口的权限为工作台本人，移动设备仅可下载已提供的文件。部署需网关剥离伪造的身份头并注入可信身份，设置定时触发器回收未完成上传，核实 noCharge 及实际对象存储与资源上限。
- unit.log JVM 440 项中 439 通过、1 跳过。return3.log、return3.xml 5 项仪器测试通过。新增缺日期拒绝、补齐日期、排除住宿连带排除待办提醒、创建三晚住宿、只替换一段班次、计一次 980 JPY、撤销，及清理后的本地草稿、回执和下载文件回收。新期限与变更的提醒不会因目标旅行已有设置而自动启用。
- flow2/ 新增实际合成办理的发送范围、校正与预览。首轮发现内部字段名与编号不宜作为用户对照，已改为本地化字段和差异值。继续验证混合收件、只读 HTML 预览与裁剪。

## 交付范围与复核入口

### T15

- Android 的 data/travel/TripArchive、TripExport、TripMerge、TripImport 与 ExchangeRows，ui/features/travel/ExchangeUi、ImportPackageUi 和 TravelFilesUi。入口在活动菜单、应用内导入、打开文件、单份或多份系统分享。混合投递拆成若干单趟包和一组外部资料。独立恢复后可主动进入云端调整，重新筛选并打包，不将收到的原包直接外发。
- 离线 v1 以整份类型化行程作为一个内容寻址分片，不按对象逐一分文件。相同字节去重。ZIP32 单卷、无注释，整包与展开上限各 512 MiB、单个原件小于 100 MB、正文合计 12 MiB、根清单 1 MiB、清单条目最多 2048、嵌套 48 层。版本、资产与地点关系按包内清单核验。来件缺项显示保留，v1 不传自动删除指令。通过原账本恢复已核实的已付、预留或往来只能用整账本备份。独立旅行包没有这些账务事实。跨账本币种不同时保留原币计划报价，按用户填写的汇率预览目标账本金额。
- 合并以导入历史中相同来源和目标的共同版本作基线，云端回件用该次提交副本。提交前复核工作稿、清单及活动状态。撤销按相关字段和关系核验。新建活动已有后续依赖时不删除。已关闭、回收或结束的旅行不自动开启。导入补进的提醒先保持关闭，未带日历绑定。真实第三方文件管理器选择和系统分享目标未逐一实测。

### T16 分开签收

1. **手机合成办理**。data/cloud/TravelSources、TravelWire、CloudRepository、两项既有 Worker，data/command/TravelRegistry、TravelCommands、TravelOperations、CommandUndoJournal，及 TravelCloudUi、TravelClaimUi。仅用户指定的日期、站点、字段或记录进入授权上下文。选择整包时会附完整便携行程与清单，允许修改仍限所选日期与站点。原件需另选，已选页重制，不提取文字、表格或路线语义。随后由本人确认发送，未发送的暂存件无自动作业。wireFinal.xml 为旅行与月评 7 项通过，含只读 ANSWER 幂等保存且不可执行，PLAN、PACKAGE 与补件、断点重试、缺件拒绝、撤销和本地清理。finalData.xml 为默认 12 项通过，含 A–E 的收件、迁移、整库恢复和旧命令。unitFinal.log 为 JVM 440 项，439 通过，CsvParserTest.localSampleStatistics 依原条件跳过。
2. **参考工程与协议**。工作台目录内运行 node contract-test.mjs。contractFinal.log 共 26 项通过。当前 fixtures/travel 取自 wireFinal-wire，去程绿图进入原生包。Android 测试 assets/travel/returned.yohaku-trip 为参考工程按 MCP 修改后真正重打的独立包。协议四处同字节，17 份旅行及单趟 schema、样例、两份 Word 增补、12 条 OpenAPI 路径、7 项 MCP 工具，工作台 MANIFEST.json 核对 71 份文件。web-check/both.jpg 是 React 结果组件用实际源文件与本机缓存依赖编译、静态渲染中日文后经 LibreOffice 分页的内容复核，只包含合成例子，未套用真实站点外壳与 CSS。
3. **真实工作台**。F 批验收时仅有参考工程。2026-12-30 已将现有 Sites 工程拉取至项目根目录 `cloud-workbench/`，后续进度见[实施计划](travel-implementation-plan.md#progress)。线上验收仍开放，参考 profile 保持 `noCharge=false`。需核对实际网关、同源身份、设备权限、原有移动路由、对象存储、定时回收、二进制上限和免费条件，再验证真实设备与站点全链路。

首审时旅行目录为独立 29 项，按任务授权缩减。普通 95 项和月评仍用原入口。批量建议以地点、分组、日程、候选订单（含住宿、区间）、票据、费用、清单和提醒等步骤表达。管理、到访与资金关联按单项独立授权核对。未将真实支出及正式往来混入新建旅行批次。首审时 PACKAGE 允许改未锁定且无订单的普通站点标题、日期、时间与停留时长，其他修改走获授权的 PLAN 或本机编辑。工作台不具备自动识别模型，仍由原工作台人工交接。已订改签、真实支付、实际使用票券、系统权限和发布必须在本机另行核实。

### T17

- data/travel/share 及 platform/TravelPrint、StaticHosting、ProductUi、FrozenPreview。图文 A4 PDF 为图像流，没有可检索的文字层。分页预览、图片、打印和网页共享实际渲染的同一组页面。内嵌只读预览禁止脚本、文件、网络和跳转。独立静态包包含 HTML、选中页面与资源清单，未绑定公开地址。
- 当前工程仅有私有工作台，不能当作公开静态托管。未确认终端用户个人授权、免费硬上限、原子切换及撤回条件，故不开放真实发布。适配器以本机替身验证资格检查、上传完整性、并存版本、失败重试、超限和撤回。无真实公开 URL，未实测第三方读者、打印机或 CDN 缓存。
- visualFinal.xml 与 visualFinal/ 共 96 张，jaFinal.xml 与 jaFinal/ 共 48 张。每组合 16 个观察位置。前者中日文 384dp，后者日文 320dp、fontScale 1.3。均 looks=all visual=true，TravelTestActivity 按窗口验证（windows.txt）。未改设备显示、权限、输入法或手写笔。早期 smoke3 中 WebView 误拦截内嵌主文档已修复，smoke4/proof.jpg 和最终 d-html 图见真实页面。早期 mainVisual、acceptance 在文本输入后按移动中的提交按钮超时；用启用后的可访问操作核对，最终视觉流程通过。测试未点击向外发送、实际打印、公开发布或线上登录。

## 收尾

- 最新参考工程独立回件的 Android 离线复核及旅行合成办理见 readback.log 和 readback.xml，5 项均通过，包含原生读取 11:30、次日 12:00、go.png 原件绿色选区、截断包拒绝，以及 JPY → CNY 手填费率换算。该次使用默认仪器参数。工作台条件未开通，未调用真实在线服务。
- before.txt 与 after.txt 各 20 项且 diff 为空。已从本线程设备面板关闭本批启动的 ExpenseTracker_API_36，device_list 返回 booted=false，open 为空。无占用 Gradle 测试任务。没有执行 --stop、修改系统设置或版本号，不提供安装包。未提交、推送、部署、发布。主实施计划由主代理维护。

## 首审回修

以下记录取代上文首轮开发的目录、限制与测试结论。首审 H1–H8、M1–M8 已逐项回修，是否通过以独立复审为准。证据目录 /tmp/travel-f-repair.Ew4k8w1y。依次核对地点用途与真实成品、版本合并和独立备选、整包双方权限与差异、选区重制、天序与订单。继续使用同一基线，另建此前未安装的 .tripfixew4k8w1y。仅本机替身。

### 首审回修进展

- H1、H8 统一使用 OutboundPlaces 对当前用途、地点修订与选择做投影，明确空选不再等价于默认。本人输入名称、单趟包坐标预选，坐标保存前还须单独确认。Google 须确认并可批量选取或排除。交通正文不再直接使用自由文字。H6 从原始选区重制，长图分片。H7 加入 dayNumber 和真实日期修正，空日期或超窗普通站点进入待安排。M3、M4 走旅行办理的实际试算与撤销。
- H3–H5、M1、M2 增加导出投影记录、独立备选、附件及收藏选择、部分接收记录与提交前历史核对。cases/results.xml 中 8 项通过。cases/repair/merge.txt、slices.txt 和 slice-0.png 至 slice-4.png 是实际选择及输出记录。wire/results.xml 追加天序、替换路段和已有订单补充凭证后 3 项通过。
- H2 工作台 travel-package.ts 与手机 TravelCommands、ReturnedPlan 按 uid 核对。cross.log 通过 26 项隔离契约，patch.json、changes.json、returned.yohaku-trip 是新增站点、显式删除、改地点、跨日移动并变更交通与报价的交付。invalid.yohaku-trip 与 invalid-changes.json 重新计算了全部摘要，实际更改锁定站点。两端使用相同正反例。readback/results.xml 三项通过，手机确认后费用 410 JPY，撤销回到 1200 JPY。
- M5、M6 用合成账本在正式 publishLocal 路径发出到仪器测试目录，无网络传输。cases/repair 下 default、magazine、journal、objects 分别 12、15、14、15 页。已用 pdftoppm 渲染并查看所有页面（同名 jpg），核过长站名、按日路线、车次、署名、链接正文及图片与标题。选取开关、生命周期和最终回归见下文。

### 回修交接

所有路径相对本轮证据目录 `/tmp/travel-f-repair.Ew4k8w1y/`。最新通过记录为 verified.log 和 verified/results.xml、finalUnit.log、rerun.log、finalUi.log 和 finalNarrow.log。保留原探针和中间失败日志。finalSuite.log 为补充已有订单测试发现的取消选择问题，已统一读回件编辑选择，declined/results.xml 定向通过，再跑 verified 共 19 项通过。

| 首审项 | 实现和复核 |
|---|---|
| H1、H8 | OutboundPlaces 统一按用途、版本、来源和显式空选过滤，保留本人非敏感名称，旅行包坐标需再次确认。Google 地点单独核对署名与使用风险后可批量选取、排除。处理交通自由文字、链接、订单住宿与座席、标题、建议文件名、云端请求及文字原件，阻止包含定位的图片原件。TravelRepairTest.eightDays 用真实入库的 5 个本人地点与 2 个合成 Google 地点，核对默认、选中、排除三类包，出版内容，云端上下文与请求，以及含被排除名称的文字原件。样本在 verified/repair/{default,selected,excluded}.yohaku-trip，默认 PDF 12 页，渲染在 verified/repair/default-final.jpg。 |
| H2 | 参考工程和手机独立核对封存基线、授权站点、完整版本、关系、顺序、显式删除、地点修订及相邻路线和估算。改道和费用在核对时一并处理，原件、私人内容、固定、已到访与真实付款受保护。实例是 fixtures/travel/package 中的输入，证据目录根下 patch.json、returned.yohaku-trip、changes.json、invalid.yohaku-trip 和 invalid-changes.json。手机 assets/travel 与上述六份输入输出逐字节一致，摘要见 verification.txt。负例修改固定站且重新计算摘要，双方均拒绝。正例结果为两日五站，桟橋 → 海辺公園，固定 → 珈琲 → PRIVATE。实际 410 JPY，撤销回到 1200 JPY。 |
| H3、H4、H5 | 独立备选使用映射后的来件而非当前计划。合并时地点依赖、收藏、文件、版本和选择联动，拒绝父项不遗留新子项。全部拒绝时不提交任何处理记录。部分接收后只补未接收项，完整接收阻止重复，撤销后可重导。对照 verified/repair/merge.txt 和 verified/results.xml。 |
| M1、M2 | 合并预览含票券、方案、名称、预算、偏好设置及日期范围。保留目标旅期和时区，普通超窗站进待安排，跨窗版本提示单独恢复。成功导出后留授权投影，以恢复来路、根摘要和映射识别跨账本回件。identity/results.xml 和最终回归验证已收藏地点跨账本往返，09:00 改至 08:40，无假冲突且保持地点修订、单一收藏及私人备注。 |
| H6 | verified/repair/slices.txt 与 slice-0.png 至 slice-4.png。1080×12000 合成图从原始区域解码，完整图重叠切为 4 片，宽度仍为 1080，独立顶部选区 1080×1200。实际发送副本可在本机放大核对。未向网络发送。 |
| H7、M3、M4 | TripCloudTest.createStayAndSelectRoute 核对填入真实起止日期、dayNumber 与占位日、缺日或超窗站点待安排，真实住宿日期不漂移。换无报价路线旧价不计，撤销或放弃换线时保留原价。booking.attach 仅带所选订单最小上下文，保留确认、付款和原订单，撤销回原样。取消凭证后无可应用变化。 |
| M5、M6 | verified/repair/{magazine,journal,objects}/北海道冬季旅行.pdf 为正式 publishLocal 生成的 8 日含图文行程，各 15、14、15 页。与 cases/repair 下逐页查看的三份文件逐字节相同。该目录含同名 jpg 总览和 verify-*.png 各页渲染，含长站名、无说明路段、分日路线、原始照片、日文和中文。封面等比，照片与标题共页，正文采用获准站名、当地语言交通方式和可读地图文字。三份各 7 个网址注释，见 urls.txt。pdfinfo 未见自定义元数据或脚本。 |
| M7、M8 与小建议 | 预期的订单、日期、行程权限、附件、汇率、关联与重复接收问题直接提示对象或修正办法，程序错误不统一吞掉。日文办理提示已缩短。损坏本机草稿单份隔离，关闭、结束、回收和清理目标分流另存，预览分行并换算大小，PDF 使用已过滤标题，手机可放大。 |

三主题 looks=all visual=true，在 TravelTestActivity 内设置窗口，非系统尺寸修改。finalUi/travel-f 有 384dp 中日文 120 张，finalNarrow/travel-f 有 320dp 日文 1.3 倍 60 张，各自 windows.txt 记录实际配置。查看范围含菜单、弹层、确认坐标、Google 勾选和排除、页面预览、发送确认及窄屏文字。对照图见 finalUi/travel-f/preview.jpg、finalNarrow/travel-f/review.jpg 与 choices.jpg。早一轮更完整的总览见 main/travel-f/{zh,ja}.jpg 和 narrow/travel-f/ja.jpg。

手机与参考工程分开签收。最终仪器测试包含收件、合并、跨账本、完整备份恢复、升级、旧活动命令撤销及月评。JVM 共 440 项，439 通过，CsvParserTest.localSampleStatistics 跳过。参考工程 node contract-test.mjs 共 26 项通过，仅隔离 SQLite 与对象存储替身。普通 95、旅行 30 项按任务缩减，7 个 MCP 工具、12 条 OpenAPI 路径。verification.txt 记录 72 项工作台清单摘要、17 份 schema、样例、四处协议源、双份 Word 增补、同组包及变更文件核验。Word 视觉复核见 word-final/page-1.png。

**仍未签收的边界**。不启用真实工作台或公开托管。noCharge=false，实际部署、授权、费用与第三方条款均未核实。没有真实上传、发布、打印或分享。系统选择器取消和打印预览以首审已有记录为限。本轮没有测试实体打印、系统部分页打印、第三方读者或外部缓存。PDF 和静态页面仍为图像正文，无搜索和复制文字层。原件需主动选择与核对，未做 OCR、外部文档语义提取或图片像素中的私人内容识别，不能替用户确认所选原件内容。

设备与 Gradle 已释放。before.txt、after.txt 各 20 项且 diff 为空。设备面板关闭本轮自行启动的 ExpenseTracker_API_36 后，进程退出码 0，复核 booted=false、open 为空。未执行 --stop、修改版本号、改系统设置、生成交付 APK、提交、推送或部署。主计划与历史审查由各自负责人维护。

## 第二轮回修

复审 R1–R6 重开。证据目录 `/tmp/travel-f-round2.VjmRH0pu`。本轮采用新隔离包 .triproundvjmrh0pu。撤销全局子串替换，改按字段归属投影并核对自由文字。回件以实际发送值比对，选取基线在初次比较时记录。主计划和两份审查记录不在本轮编辑范围内。

### 第二轮实测接续

- cases.log、cases/results.xml 中 11 项设备测试通过。cases/repair/ownership.txt 对照五种文字归属与商户，partial.txt 记录无基线和本机已删，deletion.txt 记录保留私人站点、另站改时及撤销后本机删站再核对。cases/travel-f-wire/echo.txt 为手机实际回件前后对照。
- 参考工程使用上述手机文件，包含匿名的函館山。PLAN 按上下文照抄，PACKAGE 仅改时间省略 title，工作台独立解包断言原样保留，contract.log 共 26 项通过。新增站点、换地点、重排和受保护站负例也用本次输入重打。
- 按日交通和跨夜到达已走 publishLocal，cases/repair 内三个模板分别为杂志 16 页、手账 15 页、小物 16 页，默认 13 页，owner-default 与 owner-limited 各 3 页。查看 PDF 实际渲染共 66 页。放大查看 magazine/actual-11.png 的 2 月 10 日 23:40 出发、2 月 11 日 06:30 到达。仪器断言仅勾出发日时不包含次日日期、时刻和到达站。
- 既有 Kotlin 编译器老年代持续 99.99%，多次 Full GC 后未推进。核实客户端完整隔离参数后仅对本轮 Gradle 客户端发送中断。其 Gradle 日志记录取消，相关常驻进程随后退出。未对其他进程发信号或执行 --stop。改为仅本轮命令行参数单 worker、无常驻进程、6 GiB、Kotlin in-process，generator.log 通过。项目 Gradle 参数与版本均未改。

### 第二轮实现与证据索引

以本节为准。首审回修阶段曾对自由文字做子串替换，该做法已移除。下列路径均相对 `/tmp/travel-f-round2.VjmRH0pu/`。

| 复审项 | 改动 | 复核入口 |
|---|---|---|
| R1、R5 | 按地点修订和授权字段取值。本人商户名称默认保留，私人位置、受限来源和坐标沿用独立授权。已选字段不再被其他地址或同名未选分店改写。独立输入和文字原件出现未选名称、电话、定位或链接等风险时指出匹配内容并阻止生成，需编辑、移除或选择对应字段。不会自动篡改要求。 | cases/repair/owner-default.yohaku-trip、owner-limited.yohaku-trip，对应目录下的北海道冬季旅行.pdf 与 urls.txt，ownership.txt 和 inspection.txt。用「家」作起点，核对家庭旅館 雪、给家人买礼物、自家咖啡、北海道冬季旅行、小樽站寄存行李、同名ローソン分店、排除小樽保留小樽運河、当地名称与名称重合、商户北菓楼。受限样例地图链接从 5 个减至 4 个，原有小樽運河链接保留。|
| R2 | PLAN 用已封存的上下文，PACKAGE 用实际发送的原包。按 uid 精确比较回件标题。未改名时采用原本机标题，首字符不决定是否改名。手机内部的前后对照不写入交付格式。 | cases/travel-f-wire 下 plan 与 package 原始输入、echo-plan.json、echo-package.yohaku-trip、echo-changes.json、echo.txt。函館山原为 09:37，PLAN 回件改到 11:30，PACKAGE 改到 14:30。两次都保留原名并撤销。契约脚本读取同一输入并独立检查未改名的结果。 |
| R3 | 对比一次就同时产出预览和共同版本，不再用基线替代本机值重算。部分采用时按原始字段组记录未确立共同值的字段。整行冲突被拒绝时不推进该行。 | cases/repair/partial.txt，无共同基线时只采用甲的时刻，重开能取回乙。另一路径为本机已删除丙，采用其他站后重开仍能恢复丙。最终确认后读回。 |
| R4 | 删除按本机当前状态评估。带私人备注的删除默认不采用，提供失去备注的后果提示。有关联照片、锁定或受保护支付的项目保留。其他站点可单独应用。 | cases/repair/removal.yohaku-trip 与 deletion.txt。保留甲及备注，同时将乙改至 14:00 并接受以 # 开头的合法新标题。撤销后本机删除甲，再次核对仍可改乙。 |
| R6 | 交通章节按日分组，跨日显示到达日。仅选择一天时，剔除另一日的端点、日期与时刻，行程与路线章节同样按端点授权组装。 | cases/repair 中 magazine、journal、objects 目录的北海道冬季旅行.pdf 与 actual-*.png，含图文、长名称、跨夜车次。三个模板的同名 jpg 为逐页总览。 |

次要问题同时处理。重排站点与地点修订以名称显示，期外预约单列原日期，手账多行输入区改用左侧竖线，文件结构或时间解析失败以文件名提示重新导出，不改写没有天序的真实日期。手机与参考工程同步了命令描述、上下文、协议、样例、MCP 工具、双份交接与清单，word/page-1.png 为新版增补的实际渲染。

### 第二轮最终回归和边界

- complete.log 和 complete/results.xml 共 22 项全通过，含真实 SQLite 事务、旧账本备份恢复、升级、月评、旧命令撤销、分片重试、合成办理、应用、撤销和本轮三项新增流程。complete/repair/ownership.txt 包括编码 URL 被阻止时向本人指出「北菓楼」的具体错误。最终三份含图八日成品及默认归属成品与前述 cases 同字节。匿名编号取决于本次合成数据库中的地点顺序，另行渲染查看 complete/repair/default.jpg 和 owner-limited.jpg。
- 窄屏第一次调用中断，保留 narrow-interrupted.xml，未计入通过。再次通过后从放大的截图发现纸张底纹仍透过输入框，补充背景后重验。suite.log 记录了另一次收尾中断，当次虽写出成功 XML，只取重跑 complete 的完整结果。中断期间只留下同一隔离应用，由本轮 runner 继续安装测试并回收。
- 仍区分手机合成办理、仓库参考工作台和真实站点。未连接、部署、登录或启用线上服务。未验证实际免费条件、Google 许可、公开托管、网络发布、外发、实体或部分页打印。未手动操作账户、输入法、系统设置或权限。工作台仅以合成文件与本地替身核验。PDF、只读页面仍为图像正文。
- 自由文字核对是本机对照已知字段做的字面检查，不是语义识别。短名称按分隔边界核对，普通地区地址不会据此禁止无关文字。不能识别所有别称、改写、文件编码、像素或扫描件中的隐私。用户须核实本人主动选择的原件，未使用本机 OCR 或外部资料语义解析。未实测外部分享应用和实体打印。

- mainFinal.log 为串行 JVM 和最终主尺寸流程。440 项中 439 通过，CsvParserTest.localSampleStatistics 跳过。最终 looks=all visual=true 的三主题中日文 384dp 见 mainFinal/travel-f，120 张。日文 320dp、1.3 倍见 recheck/travel-f，60 张。均用 TravelTestActivity 的窗口资源与 windows.txt 校验。重点查看办理、差异和确认弹层，见 fields.jpg、sheets.jpg 以及放大查看的 final-field.png。期外预约单列和受保护删除的特殊提示未单独拍摄。
- verification.txt 核对 72 个工作台清单条目、17 份 schema、例子、四份协议、两份 Word、同组 Android 测试资源摘要、12 条 OpenAPI 路径、7 个工具及测试结果。未改主计划和历史报告。未提版本、提交、推送或制作交付安装包。
- 设备面板首次启动报告 SIGSEGV，使用 -gpu host 启动后绑定。before.txt、after.txt 各 20 项，无差异。已关闭自行启动的模拟器，运行进程退出码 0，设备面板 open 为空，booted=false。Gradle 任务已释放。

## 第三轮针对性回修

按第二次独立复审的 N1、N2 和三项建议回修。证据目录 `/tmp/travel-f-round3.GoJobKSD/`，新隔离包 .tripthirdgojobksd。自由文字披露与可编辑站点分开处理，补件沿用封存的字段选择。私人照片冲突按当前本机状态核对。

### 第三轮回修与复审入口

本节取代上轮有关普通名称一律阻止发送的说明。证据均相对 `/tmp/travel-f-round3.GoJobKSD/`。

- **N1**。OutboundPlaces 将已获准的结构化字段与自由文字分开检查。只在本次云端办理的文字中，未随附的普通名称按来源、资料序号、名称核对，重复名称合并。用户可逐项同意照发或返回修改。私人地点、坐标、电话和未授权的受限来源不能靠勾选文字绕过。应用不会按关键字改写输入。旅行包用实际随包字段核对，不增加可编辑站点。补件仅核对新增文字与资料，复用原提交字段选择，提交前复核原任务修订。TravelMention 及原任务字段掩码只保留在手机，暂存记录包含待核对项，不保存勾选状态。CloudRepository 在创建任务及补件前也检查同意范围。
- **N1 六种情况与反例**。TravelRepairTest.textDisclosureScope 和 cases/repair/mentions.txt，第一天食堂与另一天登別温泉同处一趟旅行。旅行标题、要求点名未排期六花亭本店、订单原文提及札幌駅分别触发本机逐项确认。可修改对象仍只有食堂。PACKAGE 中已有收藏名称，不重复要求授权。首次选择札幌駅，补件读取原任务授权，实际只传新增文字和补件清单。补件没有地名时不重核旅行标题。合成工作台读回原始文字。35.68,139.76、「家」和电话分别被拦下，提示使用资料序号。已选地址「函館市函館山1-1」同时验证行程单、包及手机上下文。见 cases/repair/address/render-1.png、address/Yohaku.pdf 与 address.yohaku-trip。
- **N2**。ReturnedPlan.keepPhotoSites 在 PLAN 与 PACKAGE 的合并前，以当前手机副本判断换地点的照片冲突。保留原站、照片、关联路段与估价，排除无其他引用的关联新地点，列出原因。提交时快照仅用来判断提议改动。TravelRepairTest.photoPlaceConflict、cases/repair/photo.txt 及 photo-change.yohaku-trip 是实际核对、试算、写入和撤销。两种回件都保留甲店及一张本机照片，允许单独把乙站调到 14:00。撤销恢复 11:00，解除照片关联后重读同一回件，两次均可应用丙店和 14:00，不恢复旧照片。
- **小建议**。无基线时已一致的丁从 13:00 改至 15:00 默认采用，拒绝的乙和本机已删的丙仍可重新取回，见 cases/repair/partial.txt。仅选出发日时隐去跨日时长、未选端点及到达时刻，见 one-day.txt。未选日期与城市章节时多日行程用 D1、D3 区分，见 owner-limited.jpg 的第 2 页及对应 PDF。已查看实际渲染。含日期的八日三模板 PDF 与第二轮逐页核实的版本逐字节相同。

### 第三轮回归与收尾

- suite.log 和 suite/results.xml 为最终串行回归，24 项仪器测试通过，包含上述实测、旧命令撤销、月评、迁移、收件和完整账本备份恢复。最终原始证据在 suite/repair/mentions.txt、photo.txt、partial.txt、one-day.txt。JVM 440 项，439 通过，CsvParserTest.localSampleStatistics 跳过。未执行 --stop。Gradle 采用单 worker、Kotlin in-process、临时 6 GiB 和 --no-daemon。
- TravelExchangeFlowTest 为 looks=all visual=true。main/travel-f/ 是中日文 384dp 共 126 张，narrowFinal/travel-f/ 是日文 320dp、1.3 倍共 63 张，窗口配置见各自 windows.txt。实看 consent.jpg 及弹层。真实 Compose 页面返回修改后原要求仍在，确认隐私但仅选择一个名称时发送按钮不可用，两个名称均同意才可用。仅点击本机暂存，未按外发按钮。N2 照片冲突的专用界面未单独截图，验证范围为真实数据库中的核对、应用和撤销。
- 只影响手机本地核对，未改变线上字段、授权命令目录或工作台执行语义。已更新主 README、Android README 和双份交接说明。verification.txt 核对工作台清单 72 条、协议四处、17 份 schema、样例、Word、Android 使用的工作台回件与文件摘要。沿用第二轮的 26 项参考工作台离线契约记录，本轮未重跑该脚本。未连接真实账户、外部服务，不声称已验证部署、收费条件、公开静态托管、真实分享或打印。文字核对只按本机现有字段字面匹配，不做 OCR、别名识别或外部文档语义解析。
- 设备面板自动启动遇到 SIGSEGV，改用 -gpu host 并重新绑定。仅使用本轮新建的隔离应用和合成数据。before.txt 与 after.txt 各 20 项，diff 为空。设备面板已关闭，复核 booted=false、open 为空，模拟器退出码 0。Gradle 与设备均已释放。未修改版本号、主计划、历史报告或设备系统设置，未生成交付安装包，未提交、推送、发布或部署。

## 本机验收后的 C1 与 G2 补充（已通过本机复审）

基线 70b2b920，证据目录 `/tmp/travel-f-c1.jum5icg5/`，新隔离包 .tripcjum5icg5。仅合成的已保存 Google 来源，不打开在线渠道。复用第三轮 N1、N2 的测试与本机交接。

### C1 的本机核对与成品

- 在 `TravelRepairTest.googleNameDisclosure` 复现未排期的 Google 来源「六花亭本店」、另一天的「登別温泉」、本人又录入同名店、PLAN 与 PACKAGE。逐用途检查投影，能用于本次处理的地名才进入确认列表。普通名称逐项授权，Google 来源再显示来源与作者并要求本人确认保存及分发风险。仅开启风险开关不增加发送字段。自由文字与 Google 收藏同名且没有选中具体来源时，按需要署名处理。按版本明确选择的字段继续用自身来源。既有渠道开关、费用和授权要求不变。
- `suite/repair/google.txt` 为各分支结果。`reviewed-context.json` 只有「食堂」可改，`reviewed-credit.txt` 是替身实际收到的 47 字节名称与署名，SHA-256 与上下文的 SOURCE 一致。文字的逐项选择、局部摘录、原收藏身份及其电话、坐标、地址不会作为署名发出。草稿重新核对。少风险或名称授权时替身未收到文件。补件少风险授权时替身文件数不变。
- 新增的署名沿用现有文本来源结构，用 `purpose=PLACE_ATTRIBUTION` 区分。手机和参考工作台均从证据与订单凭证排除，补件随本次清单封存。未增加传输接口、命令或账本授权。`contract.log` 是本轮隔离 SQLite 和对象存储替身 26 项通过，包含署名补件封存与拒作凭证。已同步两份交接包、格式说明、参考工程、清单及应用说明。
- `suite/repair/mentions.txt` 核对同楼地址前缀、单日标题、私人位置、电话与坐标。对已选营业地址不因另一家店地址为前缀而误拦。受保护的字段仍硬拦。补件中的店铺电话没有可靠的本次公开用途授权，不能从店名推定。错误提示可移除命中文字，或排除原件后只粘贴需要的段落。只检验已知字段的字面匹配，不识别图片、别名或外部表格语义。
- 单日标题出现其他日期的地名时提供逐项保留、风险确认及返回编辑，其他日期不随标题带出。实看 `cases/repair/{google-cover,one-day,address}.jpg` 所示 PDF 各页和 Google 封面署名。最终 `suite/repair/` 下相应三份 PDF 与已渲染版本逐字节相同。`suite/repair/photo.txt` 为照片保护、解绑后重新核对及应用结果，冲突页按实际差异列出不采用的时间、路线、费用及移除。

### G2 的归属与恢复

- 新的 `TravelCopies` 在 `cacheDir/exports/travel/owned` 中按账本和 tripUuid 摘要标记每个会话。本机包、含解出原件的已选办理包、选区、办理准备、PDF、图片、静态资源归属同一机制。补件读取原提交目标，未指定旅行时只归账本。外来包未定目的地，独立解包，不信任包内自报身份。主动分享或打印只为交给系统的文件留独立短期副本。旧版无归属的随机目录与这类独立副本沿用 24 小时维护，自有会话也逐个过期，不把父目录的修改时间当作整批过期时间。外部另存文件不归应用清理。
- 关闭、回收、过期核对失败保留暂存。永久清理旅行、永久删除账本、清空回收站与自动过期在数据库提交后按现存账本及旅行身份回收。清理失败显示双语提示，剩余会话仍有归属，下次打开或维护会重试。整库替换把旧预览纳入原有恢复日志，提交前可回滚，提交后保留无目标的待接收件，旧库专属副本清除。日志保留到旧文件清完，失败后下次启动续清。未改任务重连。
- `suite/repair/lifecycle.txt` 记录 `TravelRepairTest.ownedPreviewsFollowPermanentDeletion`。两趟各生成一份含独占原票与共用照片的包、两页 PDF 和图片、网页包、办理包与解包文件。关闭并拒绝过时提交后 A 仍在。清理 A 后 13 个路径消失，B、共用原件、外部另存包、未归属解包与分享副本摘要相同。回收账本仍保留 B。用普通文件占用目录路径模拟无法枚举，账本已删且提示暂存清理未完成。恢复目录后执行同一维护入口，B 和账本级暂存收回，另一账本、外来解包、系统交接副本及另存包摘要仍一致。最后单独模拟分享会话过期。全程未启动真实分享、打印或账户。JVM 的 `BackupArchiveTest.failedReplacementRollsBackDatabaseAttachmentsAndPreferences` 验证替换失败恢复、旧恢复日志兼容和成功清除、未分配收件及独立分享保留。

### 本轮证据及边界

- `unit3.log` 为 JVM 全组，440 项中 439 通过，跳过依赖本地样本的 CsvParserTest.localSampleStatistics。`suite.log` 与 `suite/results.xml` 为 27 项仪器验证，覆盖 TravelRepairTest、TripCloudTest、TripExchangeTest、TripPrintTest、TravelIntentTest、BookLifecycleStorageTest 及 BackupRoundTripTest 的整库替换往返，均通过。`verification.txt` 核对参考包 72 个摘要、17 份 schema、样例、协议及已交接的 Android 回件样本。git diff --check 通过。
- TravelExchangeFlowTest 使用 looks=all、visual=true 和 TravelTestActivity 的窗口资源，未改系统尺寸。C1 的 `main/travel-f` 共 144 张，中日文各三主题、384dp。G2 接入后 `narrowFinal/travel-f` 共 72 张，日文三主题、320dp、1.3 倍。实看 `main/travel-f/review.jpg`、`send.jpg`、`narrowFinal/travel-f/review.jpg`、`credits.jpg`，原图同目录的 m-cover、n-risk、9-send、o-related 和 windows.txt 可复核。只按本机暂存，未触发外发。窄屏一次在替换标题后等待确认弹层超时，记录于 `narrowIssue.log`。把测试的移动按钮坐标点击换成检查标题后执行可用的无障碍操作，复跑通过。主尺寸保留之前已通过的 C1 记录。
- 本次仅合成数据、离线替身，未开启 Google 或真实工作台，未验证实际授权、免费条件、线上服务、公开链接、系统接收方及打印机。未构建交付 APK、修改应用版号、提交、推送或部署。模拟器自动启动遇到 SIGSEGV，改用 -gpu host 启动后重新绑定。只用本轮全新隔离包，`before.txt` 和 `after.txt` 各 20 行且完全相同。已关闭本轮设备，退出码 0，复查 booted=false、open 为空。Gradle 串行执行，无运行中的任务，Android、工作台及设备独占已释放。

## 全局首审回修 · M3、N2、N6

本轮以 cd73f76f 和已有 E、B、D 变更（含 Room 63）为底。工作记录在 `/tmp/travel-f-global.jy5s5jUy/`。只用新建隔离包 `.tripfjy5s5juy`、合成数据、离线替身与仓库工作台参考代码。

- 修前 `beforeUI/travel-f/proof.jpg` 与同目录六张原图在原生 D3 菜单、双站选择、订单页、旅行收藏、领取校正与导入核对重现。选中两家未排收藏对应的名称字段后，原 PLAN 仍只接受站点与订单关联的版本，实收上下文 `beforeUI/scope/scope-magazine-zh.json` 中 fields 为空。12.34 美元显示成 1234，导入提示未区分原记录和实际付款。
- 使用相同样本修复。新入口在来源页上打开办理页，返回保留原页面。当天与行程多选按实际天和站点，路段只取两端，订单单独获得目标，不自动勾整天。当前票页预选一页，仍须检查选区和隐私。未排地点可在 PLAN 与 ANSWER 独立选取。只选参考地点时不授予已有站点修改权限，选择安排日期时也不自动勾整天站点。整包仍发送全程安排、预订、估价和清单，修改授权与整包内容分开核对。原件另选。
- `CloudStart(vm,trip,trip?.target()?:FileTarget(book,kind="PLACE"),"cloud-place",CloudSeed(versions=setOf(revision.id)))` 是 A 统一详情可用的接点。PlanHost 按实际历史 r.id 传入，PlaceLibrary 详情和版本列表使用相应修订。个人库候选用 currentLibrary，历史用 pinned 按账本及明确选取的修订读取，合并后不改发保留根的最新地址。
- 旅行沿用 trip.fields，个人库用带用途 PLACE_SELECTION 的 SOURCE，内容为同型 ProjectedField 数组，不添加旅行身份。两种输入均按字段用途和原署名核对，文字提及继续用 C1 逐项确认。出站清单与旧账本任务保持独立。手机和参考工作台拒绝以地点资料或署名作证据或凭证，按 uid 拒绝修改未选和锁定站点、使用未选订单。补件不重新提交地点字段。恢复后核对清单、原授权和摘要。
- N2 在本机导入与整包返回的最终确认中明确原付款记录不随包带入，付款和预订不会自动发生。N6 用 QuoteCurrency 与 TravelPrice 做精确十进制转换。按币种显示预算、本币、估价、票价与已选分摊金额，输入 12.345 美元不能保存，12.03 的协议值为整数 1203。日元及越南盾拒绝带非零小数的金额。
- **定位**　数据层 TravelSources、TravelWire、CloudRepository、TripExport、TravelCommands，页面 TravelCloudUi、CloudScreens、TravelClaimUi、ImportPackageUi、PlanHost、PlanEditing、PlanBoard、PlaceLibrary、Bookings、Wallet、TicketDisplay。测试见 TravelRepairTest、TravelExchangeFlowTest、TravelClaimAmountTest、TripCloudTest、TripExchangeTest。同步根目录与 Android 说明、落地规格、UI 对照、协议四份、格式说明、两份交接、样例、清单、工作台 service.ts、protocol.ts、travel-contract.mjs 与 Android 的测试回件。没有新增迁移、MCP 工具、HTTP 接口或命令。
- **修正记录**　首轮数据回归发现缩小日期后的旧勾选被当作失效编号，现对存在的站点取最终日期交集，未知编号仍拒绝。照片回件用例需显式选中拟替换的参考地点。用本轮手机生成的 PLAN、PACKAGE 与个人库源文件更新样例，给参考实现生成的回件重新做手机验证。旧断言写死 12:00，而本轮输入在撤销其他变更后保留本机 13:15，已改为逐字段比较同一未变站点。试跑目录 suiteAttempt、suiteFixture 留作排查，不作为最终通过依据。

### 最终核对与限制

- `suite.log`、`suite/results.xml` 与 `verification.txt` 记录串行离线 Gradle。JVM 共 449 项，448 通过，跳过依赖本地样本的 CsvParserTest.localSampleStatistics。35 项仪器全过，含合成选区与范围、历史映射、回件校正及应用撤销、包重导、授权、整库恢复、G1/G2 及普通任务混合输入。手机拒绝未选站点修改见 `suite/repair/unauthorized.txt`。未改变 Room 和应用版号。
- `suite/repair/scope/` 九组为手机端经暂存、重开、准备和离线 HTTP 替身接收的实际请求与文件。可将 TRAVEL_SCOPE_INPUT 设为该目录绝对路径，从工作台交接包根执行 node contract-test.mjs。默认内置样例与九组输入各通过 27 项，分别见 `defaultContract.log`、`confirmedContract.log`。工作台回件 `bridgeFinal/` 中四份文件摘要与 Android 仪器样本一致。清单 77/77、17 份 schema、四处协议和样例一致。git diff --check 通过。需一起收录新增的 TravelClaimAmountTest、两份地点字段样例、工作台 fixtures/travel/library 及更新文件名的选区 PNG。
- `TravelExchangeFlowTest.selectedScope` 从正常页面发起，先点仅本机暂存，再由测试用独立替身取回草稿发送并检查实际文件。主尺寸 `main/travel-f/` 六种中日文组合 126 张，日文 320dp、1.3 倍 `narrowFinal/travel-f/` 三主题 65 张。均为 looks=all、visual=true，使用 TravelTestActivity，配置见 windows.txt。实看 `main/travel-f/{entries,scope,review}.jpg`、`narrow/travel-f/{entry,scope,review}.jpg`、`narrowFinal/travel-f/final.jpg`、`suite/travel-f/last.jpg` 和修前图。首轮窄屏从预定第 2 页进入，后续主尺寸和最终窄屏从第 1 页翻到第 2 页再进入，均只提交第 2 页。后加的切模式与返回修改在杂志主题中文主尺寸和日文窄屏执行。主尺寸、最终窄屏、最终套件的 scope 目录分别复核 42、22、8 份实际出站上下文。未操作真实系统分享、打印或线上账号，未核实线上授权、免费条件或部署。
- T3 自动启动报 SIGSEGV，手工按 -gpu host 启动，重连 AVD 名称时面板尝试第二次启动并退出，随后绑定同一已运行实例 emulator-5554。隔离包安装前后 `before.txt`、`after.txt` 各 20 行且 diff 为空。仅关闭本轮启动的模拟器。保存快照时日志有 stop: Not implemented，退出码 0，复核 booted=false、open 为空。未改系统设置或权限，未构建交付包，未提交推送。Android、Gradle、工作台和设备独占均已释放。

## 全局复验回修 · R1（已通过本机定向复验）

基线为 cd73f76f 加共享工作区已有改动，含 A 统一详情、D 别名和 Room 63。证据在 `/tmp/travel-f-r1.oAZmswjs/`。仅本次新建的隔离包 `.tripr1oazmswjs` 和合成数据。

- **复现**　修前 `beforeR1/repair/r1.txt` 和 `beforeR1/repair/reference/`。D3、零个已选站点、两个收藏的六个字段已送达。回件领取后，试算在 TravelCommands.kt 原第 188 行拒绝了实际授权的版本。
- **修复**　TravelRegistry、TravelWire、TravelCommands、TravelClaimUi 和参考工程 lib/protocol.ts。node.save 与 booking.save 共用两种引用。原有前序 place.save 输出继续使用引用对象。新能力在 place 槽标明 x-travel-version，字符串只能对应本次封存的 trip.fields[].version。手机在领取和校正后试算分别校验，按本账本 pinned 查原配对，核对页展示已获准的名称、地址等。提交重读别名根。已有地点不进入新建地点清单，撤销不会删除原收藏。旧目录摘要走原能力，不能凭字段存在新增引用权。未更改命令名称、命令版号、Room、HTTP 或 MCP 接口。
- **手机 → 工作台 → 手机**　TravelRepairTest.referenceScheduling、TripCloudTest.Desk 和 travel-contract.mjs。用 `mobile/repair/reference/` 实际手机文件刷新工作台 fixtures/travel/reference。离线工作台检查未授权站点、未知版本、前序引用和正例，输出 `bridge/reference-seal.json` 与 `bridge/reference-answer.json`。为跨进程离线重放，测试在第二个合成库重建同一账本、旅行和版本标识，沿用原请求的提交身份与日期，替身返回工作台分配的文件身份。核对两次请求和每个输入的原始字节一致、重新封存结果相同。把工作台未经改写的回件交给手机正常领取、核对、应用、撤销。回件 SHA-256 为 `b30838d400b3249e277dbf140ecd897564c90a8e72744a9f7261fbd26dc22328`。
- **结果**　`suite/repair/r1.txt` 记录雪灯工房 10:00、運河珈琲 11:00，对应原地点及版本，午餐订单引用原咖啡店，处于待确认状态。地点库仍为两家，待安排 0。未授权的 17:00 站点保持原样。撤销后新增站点及订单移除，保留 2 个收藏及原站点。拒绝原地点编号、别账本版本、同一地点未发出的另一版和校正时的越权替换。另一个任务先封存、再合并、再领取应用并撤销，地点与订单保留旧编号及修订，收藏使用保留根。没有把新地址补入旧请求。
- **视觉**　TravelExchangeFlowTest.scheduleFavourites 自真实收藏多选进入，勾 D3、坐标、地址，暂存后由离线替身接续，实际点击领取核对和确认应用，查看行程、地图和待安排，调用正式撤销后复看收藏。looks=all、visual=true，以 TravelTestActivity 资源指定 384dp 中日文三主题 42 张，320dp 日文 1.3 三主题 21 张。实看 `main/travel-f/` 和 `narrow/travel-f/` 的 review.jpg、result.jpg 及窗口记录。主尺寸两枚位置针，窄屏相邻点聚合为 ×2，未出现未定位，撤销后两张卡重新出现。无真实底图调用。
- **交界**　S1 仍由 D 处理。合并后，排期节点中的旧 placeId 与收藏中的保留根可以不同。PlanBoard.kt:197 的待安排判断、MapBoard.kt:147 的收藏星标排除需按别名根比较，不能改写旧修订或改用新地址。未合并两店已实测完整界面，合并后验证到数据库配对与收藏根，不声称上述两处界面已修。待安排架末尾链接竖排仍可见，交给 B 的工具条收尾，未动 B 的 S3/S4。
- **回归**　最终 `suite.log`、`suite/results.xml`、`registry.xml` 记录 26 项仪器、5 项命令注册表 JVM 通过。覆盖版本、试算、关联、合并、旧包重导、旧授权、回件与撤销。工作台默认样例与九组手机输入各 28 项通过，见 `bridge.log` 和 `checked.log`。`verification.txt` 核对清单 81/81、17 份 schema、协议四份、双交接样例、原始手机文件和工作台回件。git diff --check 通过。同步 README、落地规格、UI 对照、格式说明、能力、schema、交接包与 MANIFEST。收录新 fixtures/travel/reference、计划选区 PNG、新增三份 reference 测试资产及两份格式目录下的 travel-reference-* 示例。
- **环境**　Gradle 离线串行。设备面板自动启动遇到 SIGSEGV，改为 -gpu host 手工启动并绑定运行实例。未改设置、权限或其他应用。before.txt 与 after.txt 各 20 项一致。仅关闭自建实例，保存快照时日志含 stop: Not implemented，退出 0，复查 booted=false、open 为空。未联网、外发、部署、计费、提版、生成交付包、提交或推送。未验证线上网关、真实 Google、真机或整机尺寸。Android、Gradle、设备与工作台独占已释放。

## 全局第二次复验回修 · T1

基线 `f4d4ae19`。仅处理回件新增、替换站点后的营业提醒。证据目录为 `/tmp/travel-f-t1.Ez0aIrp6/`。

- **修前**　合成北海道行程第三天为 2030-02-10 周日。旧店营业 08:00–09:00，雪灯工房营业 10:00–18:00、周日休。回件把 08:10 的旧店换为雪灯工房，另在 10:30 新增一站。修前 `beforeT1/results.xml` 在营业时段断言处失败。`beforeT1/repair/hours.txt` 可见换店沿用旧时段、最迟入场和城市，新增没有时段，两站都未提示休业。初次探针额外填了重复的关门时刻，换店显示 HOURS。最终用例去除该重复值，先验证原旧店没有警告，独立的关门时刻清除由照片用例检查。
- **修复**　TravelCommands 使用最终勾选和校正后获准的原修订。TripImport 和 ReturnedPlan 从校验过的 PACKAGE 还原私人基线，按重映射后的地点和修订核对本账本记录。两者共用 returnedSite，在三方合并前带入本机原版营业时间和休息日，清除旧站的关门时刻、最迟入场、区域及营业证据。写入沿用直接添加时的 bind，按修订位置和日期绑定适用的城市和营业证据。仅调整同一地点修订的时间或标题时保留手填资料。新建的同名地点没有原收藏的营业资料。普通旅行包导入未改。
- **实测**　`final.log`、`final/results.xml` 和 `final/calendar.xml` 记录 8 项仪器测试与 1 项日历单测全部通过。`final/repair/hours-context.json` 只有新店名称这一项地点字段，旧站标题匿名。封存后将新店改为 11:00–19:00、无休息日。`final/repair/hours.txt` 中两站仍是 10:00–18:00、周日休、小樽，均触发 CLOSED。断言覆盖排除换店、匿名标题回显、试算、应用、私人备注保留与撤销恢复。`final/repair/photo.txt` 对照照片保护、解除后新建同名地点和关联原收藏的 PACKAGE。`final/repair/r1.txt` 复验工作台固定回件的版本授权、合并别名和撤销。另跑既有工作台旅行包、跨账本返回、选择删除、离线领取应用撤销和重导别名用例。
- **边界**　更新 Android README。无出站字段、命令、协议、Room 或界面变动。已核对工作台交接包清单 81 项摘要，见 `manifest.txt`。仅离线合成数据和既有替身，未访问真实工作台、Google 或账本，未重跑整批及视觉矩阵。Gradle 离线串行，隔离包 `.tript1ez0airp6`，`before.txt` 与 `after.txt` 各 20 项且完全相同。设备面板自动启动报 SIGSEGV，改用 -gpu host 启动并绑定。仅关闭自建实例，`emu.log` 保存快照时含 stop: Not implemented，进程退出 0，复查 booted=false、open 为空。已释放 Android、Gradle、设备与工作台独占。未提版、生成交付包、提交或推送。
