# 旅行 A 批实施记录

2026-12-28 · 基线 71777b2 · A 批已通过[独立复审](travel-batch-a-recheck.md)与主代理验收，未发版。

## 交付位置

- **A1–A4**　[TravelUpgradeTest](../../android/app/src/androidTest/java/com/yohaku/expensetracker/TravelUpgradeTest.kt) 从 55.json 重建合成库，包含两账本、同名回收活动、默认活动、订金 10000、已退 2000、旧规则往来 5000、预留 35000 与附件。Room 55 → [56](../../android/app/schemas/com.yohaku.expensetracker.data.db.YohakuDatabase/56.json) → [57](../../android/app/schemas/com.yohaku.expensetracker.data.db.YohakuDatabase/57.json)，显式迁移，原活动无旅行根。新增实体和事务见 [data/travel](../../android/app/src/main/java/com/yohaku/expensetracker/data/travel/)，日期、报价、出站授权见 [domain/travel](../../android/app/src/main/java/com/yohaku/expensetracker/domain/travel/)。活动、成员、回收恢复、命令逆写共用最终态同步。v55 日志兼容用未开启旅行时执行的 v3 命令，按 v55 数据库版本读回，另验成员和改期撤销。
- **A4 备份**　[BackupFiles](../../android/app/src/main/java/com/yohaku/expensetracker/data/backup/BackupFiles.kt) 和 BackupService 沿用容器 v1，先锁媒体再取事务快照，仅复制有效文件。v55 未承诺的旧小票缺件经确认在隔离库记标，重导出再恢复仍须核对。移除清单承诺文件会阻止恢复。手动导出先展示本机缺件，自动导出遇未确认缺件会中止并要求核对。恢复不重放待传文件和自动写入，云端源文件按本机位置及摘要重新核验。
- **A5**　[NativeApp](../../android/app/src/main/java/com/yohaku/expensetracker/ui/features/NativeApp.kt)、ActivityScreens、ActivityForms 和 [ui/features/travel](../../android/app/src/main/java/com/yohaku/expensetracker/ui/features/travel/) 接生活、普通活动菜单、创建、设置、改期、关闭、重开、结束、回收及永久清理。首页旅行选择和默认记账独立。三套封面使用原稿 assets。费用复用原活动账务与互请，显示本人实付。旧活动首次开启默认实付，新建旅行默认承担。
- **A6**　个人库与旅行收藏、标签和分组、分店绑定、历史资料、到访与原币偏好独立保存。商户合并按分店重连，删除解除关联。系统分享、文件、相册与粘贴进入 TravelInbox 和目标核对页。按账本、摘要和长度核实后复用字节，独立持有逻辑原件，清理兼顾账本、旅行和命令撤销。PDF 按页渲染，原件不转码。六座城市见[目录证据](travel-cities.md)。云端办理两套交接包说明已更新，未增加工作台命令、上传、部署或发布。

## 实测

Android 目录内串行运行 Gradle。API 36 模拟器用 -gpu host。仪器命令为 adb -s emulator-5554 shell am instrument -w -e class 及下列完整包名 com.yohaku.expensetracker 下的类，运行器 com.yohaku.expensetracker.dev.test/androidx.test.runner.AndroidJUnitRunner。日志与截图在本机 /tmp，未加入版本库。

| 检查 | 结果 |
| --- | --- |
| ./gradlew --max-workers=2 :app:installDebug :app:installDebugAndroidTest | 成功，仅模拟器测试，未改版本或输出用户安装包 |
| ./gradlew --max-workers=2 :app:testDebugUnitTest --tests "*TravelFoundationTest" --tests "*Activity*" --tests "*BackupArchiveTest" --tests "*CommandCapabilitiesTest" --tests "*MoneyTest" | 26 项通过，/tmp/travel-unit.log |
| TravelUpgradeTest、TravelLibraryTest、TravelIntentTest、CommandPlanningExecutionTest、ActivityManagementStorageTest、BackupRoundTripTest、EntryLifecycleStorageTest、BookLifecycleStorageTest、MediaStorageTest | 42 项通过，/tmp/travel-verified.txt。最后补撤销媒体持有与替换封面保留后，升级、地点、备份、媒体与流水再验 21 项通过，/tmp/travel-media.txt |
| TravelFlowTest、ActivityManagementFlowTest，-e looks all -e visual true | 1080×2340、450、1.0，通过 /tmp/travel-a6all.txt。修复新建页面与订阅先后顺序后再验 TravelFlowTest 含曼谷创建，通过 /tmp/travel-s24.txt。37 张 /tmp/travel-s24-final，代表图 magazine-zh-bangkok.png、journal-ja-overview.png、objects-zh-place.png、magazine-ja-import.png，中文对照 /tmp/travel-s24-zh.jpg |
| TravelFlowTest 再加 -e language ja | 900×2340、450、1.3，三主题全部通过，/tmp/travel-narrow3.txt。复看 /tmp/travel-narrow-reviewed/*-ja-*.png 与 /tmp/travel-320-ja.jpg，修正天数换行。设备已核对恢复 1170×2532、480、1.0 |

早期失败项包括账单原件定位、数据库 journal 被打包、D8 匿名返回、叠层测试定位和新建活动返回列表。均已修复并复测。模拟器退出造成的中断未计成功。

## 审查与承接

- 初验用合成 SEND 文字链接验证冷启动、重建和热启动。系统菜单与读授权复验见下。原件字节、共享照片、两趟旅行清理及换机在隔离目录实测。未拿真实用户资料或真实服务作样本。
- A 批保留按日身份与改期对照，当前没有可移动的行程或锁定订单。T04–T06 接时间线、移动、报价、订单与封存，T07–T08 接账本扩币和三种预算计算。T10、T13–T17 继续接在线地点、首页详细阶段、足迹、旅行包、云端提取与分享。当前不展示未接通的行程与地图标签，不做本机 OCR 或外来行程解析。
- 首审见[原报告](travel-batch-a-review.md)。重点可复查本机资料出站、草稿/原件持有、关闭中改期、旧命令撤销及缺件往返。后续表须把自己的持有关系登记到同一清理与备份检查。

## 首审回修

以下证据仅来自隔离包名 com.yohaku.expensetracker.travelqa、合成账本与测试文件。通过 Android 目录的 ./gradlew --max-workers=2 -I /tmp/travel-isolated.gradle :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=… 串行执行。真实文件交互另用 /tmp/ar-system.gradle 载入本机合成输入，临时探针保存在 /tmp/ar-TravelQaSeed.kt、/tmp/ar-TravelQaRepair2.kt。第一次注入后模拟器中断，重启后接续系统操作，不把该次夹具算作通过。

- **B1**　CommandUndoJournal 预览和执行只对命令所建朋友的纯名册派生行豁免，同一事务移除后同步旅行并复核外键。认领的匿名席位、互请和其他活引用仍保护。CommandPlanningExecutionTest 含合并撤销、分步撤销和互请反例。两份云端办理交接及清单已同步，协议与出站内容不变。
- **B2、B3、G3、G4**　主界面 singleTask，核对副本、选择及请求身份持久化，取消移除请求，已入库按请求排重，整体恢复同步替换旧队列。系统文件管理器冷、热 VIEW、备份 SEND、双图 SEND_MULTIPLE 的同一 ActivityRecord 121643303 / t4896 见 /tmp/ar-{cold-view,warm-view,share-backup,multi}.txt 和 /tmp/ar-starts.txt。冷 SEND 另见 /tmp/ar-cold-share.txt。旋转、返回继续五字段、原草稿 1234 与备份暂存回到草稿见 /tmp/ar-{selected,resume,landscape,draft,return-draft,deferred,restore}.png。
- **主代理补验**　系统相册、应用内混选图片和 PDF、系统多图缩略图及大小见 /tmp/ar-four.jpg。强停后重开保留乙账本和旅行，放弃后新分享不重放，删除外部合成源并重启后仍可从原件翻至 PDF 第 2 页。对本次合成完整备份走完分享、恢复、重启，原库替换后不再出现新增资料或旧核对。见 /tmp/ar-final-qa.jpg。
- **B4、B5、G1、到访**　PlaceLibrary、PlacePresentation、PlaceEditor 支持独立页面、照片或类别图标、分组、多选、带入旅行、归档与移出，返回保留筛选与滚动。个人标签和分组只在首次加入时复制，不复制个人备注。城市按语言显示，来源收在信息图标。到访可改本次城市，保留时区和当时资料版本，按当地日阻止未来确认，超旅期须另行确认。TravelLibraryTest 覆盖两趟收藏隔离、改选城市与资料修订。三套实稿并排 /tmp/ar-compare/{magazine,journal,objects}.jpg，三主题双语空库、长名、照片、类别与多标签见 /tmp/ar-s24 和 /tmp/ar-320。
- **G2**　备份校验仍拒绝损坏文件，列账本、记录或地点。备份页可选原件，核验长度和 SHA-256 后才原子替换。TravelLibraryTest 验错件拒绝、正确原件修复及再导出。UI 实测 /tmp/ar-{damaged,known,exported2}.png，确认另一缺件后导出成功。组件和提醒入口实测切换合成账本、复用主界面且不产生收件，见 /tmp/ar-destinations.txt。第一次临时探针因 ActivityScenario 不识别变更后的 Intent 在收尾失败。测试收尾恢复原始 Intent 后 /tmp/ar-repair2.log 通过。

### 回修验收

- /tmp/ar-regression.log 共 22 项，21 项通过，提醒设置占用 UiAutomation 的冲突见日志。覆盖 CommandPlanningExecutionTest、TravelLibraryTest、TravelIntentTest、TravelUpgradeTest、BackupRoundTripTest、ScanCameraFlowTest.backReleasesSourceAndDeletesPendingAndLateCaptureFiles、DesktopWidgetVisualTest.templateDescriptionsAndClickTargetsRemainAvailable、TravelFlowTest。结束本次文件管理器会话后单独复验提醒。
- S24 Ultra 基准 1080×2340、450、1.0。TravelFlowTest 与 ReminderSettingsFlowTest.sixAppearancesStoreEveryChangeAtOnce，附 -Pandroid.testInstrumentationRunnerArguments.looks=all -Pandroid.testInstrumentationRunnerArguments.visual=true。3 项均通过，/tmp/ar-final-s24.log，旅行 79 张 /tmp/ar-final-s24。查看 /tmp/ar-s24-{zh,ja}-new.jpg 与 /tmp/ar-compare/{magazine,journal,objects}-{zh,ja}.jpg。实际库 34 个地点，断言从第 31 个地点返回仍在原位置，再筛选、多选分组与加入。旅行内实填两标签后按「冬」筛选。未来到访按钮禁用。
- 320dp、900×2340、450、1.3。相同外观参数加 -Pandroid.testInstrumentationRunnerArguments.language=ja，TravelFlowTest 和 CsvImportRoundTripTest.importHistoricalRowsUndoAndRestoreAsOneGroup。首轮截图服务中断，日志 /tmp/ar-final-narrow.log，重跑 3 项均通过 /tmp/ar-narrow-retry.log。日文 39 张 /tmp/ar-final-320，复看 /tmp/ar-320-ja-{new,lib}.jpg。窄屏中文地点库见 /tmp/ar-smallzh.jpg。长卡名最多显示三行，详情保留全名。手账大字操作自动换行，关闭弹层可滚动至确认。
- 原包名串行 :app:testDebugUnitTest（沿用初验五个 --tests 模式）与 :app:compileDebugAndroidTestKotlin 通过，26 项 JVM 无跳过，/tmp/ar-final-jvm.log。交接包 35 项 SHA-256 与清单相符，git diff --check 通过。已恢复 1170×2532、480、1.0，隔离测试包及外部合成文件已清除，/tmp/ar-reset.txt。
- 尚未覆盖实体手机、TalkBack、网盘提供方和加密 PDF。相机为项目测试源的返回与释放，组件、提醒验证为入口 Intent、现有点击目标和设置流程，没有从真实桌面挂件和系统通知横幅点入。原件重开用删除源文件和停止进程验证，未切换全机网络。B1–B5、G1–G4 及主代理两项均通过独立复审。

## 独立复审后收尾

- **S1**　[TravelInbox](../../android/app/src/main/java/com/yohaku/expensetracker/platform/TravelInbox.kt) 同目录写临时清单，文件同步后替换，兼容未知字段。只隔离解码失败的清单并提示重新分享，其他收件继续恢复。读写故障提示重试或复核保存位置，未入库副本沿用暂存清理。TravelIntentTest.unreadableRequestDoesNotBlockOtherDeliveries 用空清单与带未知字段的正常收件共存，确认原件字节、目标及二次启动不重复提示。与冷热分享、地点库共 3 项通过，/tmp/a-end-s24.log。
- **S2–S4**　[PlacePresentation](../../android/app/src/main/java/com/yohaku/expensetracker/ui/features/travel/PlacePresentation.kt) 杂志多选的文字和标签左右及底部留 8dp。复制地址使用成功勾号。照片和类别占位按各主题容器的实际可用宽度展示。TravelFlowTest.libraryBrowseAndBatchSelection 沿用隔离包及 looks=all、visual=true，复制反馈截整屏，地点页面截应用内容以避开系统剪贴板浮窗。S24 基准 36 张 /tmp/a-end-s24-clean，/tmp/a-end-s24-clean.log 通过，多选对照 /tmp/a-end-s24-clean.jpg。
- 320dp 大字 900×2340、450、1.3 首轮截图服务断开，重跑通过 /tmp/a-end-320-retry.log。三主题中日文 36 张 /tmp/a-end-320-retry，复看 /tmp/a-end-320-{zh,ja}.jpg 和 /tmp/a-end-s24-details.jpg。设备已恢复 1170×2532、480、1.0，见 /tmp/a-end-reset.txt。原包配置 TravelFoundationTest 2 项及仪器源码编译通过 /tmp/a-end-jvm.log。云端协议、上传与交接内容未变，35 项清单摘要相符。

## G1 · 2026-12-29 整库恢复与云任务

基于 70b2b920 和 F 的未提交 C1、G2。证据根目录 /tmp/travel-g1.psDom67v，均为新包名、合成库及进程内 HTTP 替身。修复前 probe2.log 复现重排 2 项，模拟旧作业共触发建单 3 次、上传 7 次、提交 4 次。

- BackupService.kt、CloudModels.kt 在导出副本和恢复暂存库区分已提交任务与待核对的首次上传、补件，兼容旧 BLOCKED、连接与传输错误。CloudTransferWorker.kt、CloudAckWorker.kt 用已存在的恢复代次隔离输入和唯一作业名。YohakuApplication.kt 恢复不再清空全部作业。沿用 RestoreFiles 的成功换代及失败回滚。
- CloudRepository.kt、TravelWire.kt 分开后台推进和人工重试。后台仅处理 PREPARED / UPLOADING。人工核对重新检查站点、任务、目标及文件，旅行另验授权与输入摘要，远端文件也要与本次任务匹配。CloudScreens.kt 和 TravelCloudUi.kt 共用核对弹层。根和 Android README、产品与实现规格、UI 对照、两套交接 README 和工作台 MANIFEST 已同步。未改协议、Room 或版本。
- CloudRestoreTest.kt、TripCloudTest.kt、TravelExchangeFlowTest.kt。串行 --offline --max-workers=2 :app:connectedDebugAndroidTest，见 verified.gradle 与 verified.log，7 项通过。模拟旧库恢复、失败回滚、同源 bind、刷新和旧作业入口，未确认只查能力，无重排或写请求。错站点和缺件拒绝。本人确认后可继续普通与旅行任务，补件只传新增资料与清单。另验正常六件断点续传、文字披露和 Google 授权、两项备份往返。旧作业验证使用真实 WorkManager Data 的代次判定并直接调用传输入口，未运行跨进程真实排队。未接真实工作台。
- 同一目录的 s24verified/ 和 smallverified/ 留有 XML、windows.txt 及截图，复看 s24verified.jpg、smallverified.jpg。TravelTestActivity 内设 384dp 双语和 320dp 日文 1.3 倍，三主题 looks=all visual=true。普通云端入口取消无重排，旅行办理确认只排当前任务。small.log 窄屏 1 项通过。首次 UI 探针误用单层弹窗定位，改按确认按钮定位后通过。unit.log 为原配置 :app:compileDebugAndroidTestKotlin、BackupArchiveTest 6 项及 CloudContractTest.only* 2 项通过。交接清单 72 项 SHA-256 相符。隔离包已移除，模拟器关闭，未改系统设置。

### G1 补充复审 B1、B2 · 2026-12-29

- **B1**　CloudRepository.verifiedInputs 在认领、上传、提交前后核验任务、账本、手机输入的文件名、长度、摘要与已知 ID。普通任务允许网页端另有输入；同名冲突仍阻止，旅行仍要求双向一致并复核封存。CloudRestoreTest.webInputsAndRestoredCopies 用离线替身跑通手机首次上传、网页新增 PDF、手机补件、三件共存与提交。恢复后模拟回应丢失，先拒绝同名冲突，清单匹配后只查状态，无重复上传。另验旅行多出网页文件时不能上传或提交。
- **B2**　TransferReview.kt 与 MonthlyScreens.kt 共用已知模板，CloudScreens.kt 只展示目标账户、原文与文件，未知模板保留原文。旅行用资料编号、类型与页码。TravelWire.kt 的本机授权随新提交保留已同意的署名原文，历次补件分别保存。旧授权从原副本核验，无法核对则停办。核对界面不重写任务或原请求，不保存风险勾选。CloudContractTest 覆盖新旧说明和多行用户内容。
- **三条建议**　确认只忽略任务更新时间，其他变化仍要求重新核对。已有远端任务缺副本时，在用户确认及本地授权检查后只读核实文件，未建单的任务仍须先核齐本机文件。月评按提交时的快照与协议文件仅还原摘要、长度都一致的副本，版本不符或个人补件可从「补回原文件」选择同一内容。补回不提交、不删除历史，不用现账重算。两处 README、产品和实现规格、UI 对照与双方交接说明已同步，72 项交接摘要相符，工作台协议未改。
- **实测**　/tmp/g1follow.NHBQKstX/。首次 data.log 的月评夹具跳过币种协商，改为正常上传第三件后中断。最终 verified.log、verified.xml 为 CloudRestoreTest、TripCloudTest.selectedPageSealResumeClaimApplyUndo、TravelRepairTest.googleNameDisclosure 共 4 项通过。s24.log 另含 TravelExchangeFlowTest.restoredTaskReview 共 5 项通过，narrow.log 窄屏 1 项通过。TravelTestActivity 内设 384dp 三主题双语和 320dp 日文 1.3，looks=all visual=true，复看 s24-zh.jpg、s24-ja.jpg、narrow.jpg 共 27 张原图，含流水和带图、地名及署名的旅行，确认前后按钮状态。unit.log 三项 JVM 通过，原配置仪器源码编译通过。月评手动补件实测仓储读入合成文件，未操作外部系统文件提供方。每轮全新包名，串行离线运行，无真实外发。模拟器在外观测试结束后退出，最后一轮重启后核对临时包无残留并关闭，未改系统配置。

## 全局首审回修 · M4、N7、N1

本轮基于 cd73f76f 与 E、B、D、F 的既有工作区变更。证据目录 `/tmp/travel-a-m4.Z6Yvr6Bi/`，离线串行 Gradle，测试后缀 `.tripaam4z6yvr6bi`，合成账本和原件。只使用 TravelTestActivity 的窗口配置，未改设备尺寸、权限和输入法。

- 修前 `beforeUI/travel-d/` 和 `beforeUI/results.xml` 复现收藏详情缺少 D3 09:37 站次、关联预订和到访消费。原件是测试生成的 JPY 580 图片。修前 `before.xml` 的普通文件阻挡建目录，原接口抛出 IllegalStateException。
- 收藏、地图、时间线、回顾、历史到访和本机搜索共用 PlaceDetail。PlaceTrip 的工作计划按保留根和别名取有效日、站次与关联订单，时间按时间线计算，关联多站的同一报价只列一次。当前资料和偏好读保留根，历史地图、署名、照片、云端选择按原版本和地点。节点编辑沿用原订位、锁定及到访规则。原流水沿用已有详情和小票预览。
- 到访按可见活动分开，沿用费用口径、退款净额与使用日。分期先匹配确切站次，再看唯一修订或已确认分店，同日不明确的消费按地点单列。按到访、日期和付款键合并分配。切换账本不复用旧旅行。没有新建账务事实或修改已有的 Room 63、协议、任务重连或交付版本。
- RestoreFiles 提交前 mkdirs 与 renameTo 返回 false 归为 FILE，沿用双语文件读写和剩余空间提示。未改提交标志、回滚、旧代次和提交后续清。测试同时用真实受阻路径、缺少准备文件、已提交清理和中断恢复。

### 同一批回修的实测与边界

- 在 android 下运行 `./gradlew --offline --no-parallel --max-workers=2 :app:testDebugUnitTest :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin`。正常工程配置，`final.log` 与 `final-results.txt` 记录 99 组 450 项，449 通过，仅跳过 CsvParserTest.localSampleStatistics 的可选本地样本。新增 PlaceTripTest 验证同日两次、同一付款多行分配、无明确到访的分店款和排除其他地点。BackupArchiveTest 6 项通过。
- 仪器命令以 `./gradlew --offline --no-parallel --max-workers=2 -I /tmp/travel-a-m4.Z6Yvr6Bi/isolate.gradle :app:connectedDebugAndroidTest` 加 `-Pandroid.testInstrumentationRunnerArguments.class=…` 过滤。下列各目录有独立 results.xml，目录同名日志在上层。共 26 次通过，包含同一用例的不同外观和补验。未将被取消的 suite 计入结果。
- TravelMapFlowTest.samePlaceFromLibraryMapTimelineAndReview 在 `looks=all visual=true` 下跑 384dp 三主题双语及 `narrow=true language=ja` 320dp 三主题 1.3 字号。查看 `wide/travel-d/{places,routes,receipts}.jpg` 和 `smallFinal/travel-d/{history,routes,receipts}.jpg` 及原图、windows.txt。核对 D3 09:37–10:37、停留 60 分、预计 JPY 2,000、标签与备注、12:00 预订、返回后位置、仅 D3 修改和原流水小票。小物主题含归并前的付款与修订。补验修订建立之后、下次更新之前保存的图片和站次固定照片，取下一修订时间作分界，照片本身没有独立版本成员表。新增两张不同图片后复跑小物中日文主尺寸及日文窄屏，见 `photos/travel-d/proof.jpg` 与 `photosSmall/travel-d/proof.jpg`。本次补验沿用 D 的合并关系和原署名，未重新跑无图主题。
- `core/` 16 项含地点合并、旧编号与历史、已占用关联、备份恢复、G1 旧任务与 G2 预览归属、选区、回件、Pass 退款。TravelExchangeFlowTest.selectedScope 新增从资料版本点开已合并旧地点、暂存后离线提交，`core/scope/scope-magazine-zh-historical.json` 只有旧工房及其 USER 署名，没有当前地点、站次与订单。参考工作台在交接包目录运行 `TRAVEL_SCOPE_INPUT=/tmp/travel-a-m4.Z6Yvr6Bi/core/repair/scope node contract-test.mjs`，九组手机输入、27 项合同通过（final-contract.log），交接清单 77/77 摘要相符。
- `routes/travel-d/layer.jpg` 暴露状态恢复时从地图退回总览。NativeApp 将选日、标签和添加面板按账本、活动与 tripUuid 区分保存，避免 Room 初始空值消耗待恢复状态。`map/` 原 itineraryAndMap 流程通过，含状态重建、图层、评分、附近搜索与插入。`backup/` 4 项含当日优化、关联与合并、活动往返、文件错误弹层。`prompt/backup-visual/proof.jpg` 单独以 looks=all visual=true 复核中日文三主题文件错误。提示层以模拟 ENOSPC 验证，文件返回 false 和回滚在 JVM 验证，未真实写满设备。
- 早期出现模拟器启动 SIGSEGV、中途离线、旋转小票缩略图嵌套滚动卡住、综合运行进程中断。采用 -gpu host 重启，只关闭本轮隔离测试包，滚动外层后验证缩略图可见并使用原点击语义，按上列分组复跑。最终 before.txt 与 after.txt 各 20 行，逐字相同。只关闭本轮启动的模拟器，退出码 0，保存快照后日志另有 stop: Not implemented。复核 booted=false、面板无打开设备。无真实网络、真实用户数据、物理机、TalkBack、发布或部署验证。未停 Gradle 守护进程，未提交或推送。
