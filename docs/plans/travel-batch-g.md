# G · T18 跨模块验收记录

2026-12-29 第一段，固定在 `70b2b920`。**T18 未完成。** 本段只核对提交内的实现、测试断言、交付及独立审查记录。没有运行 Gradle、设备、工作台或线上服务，没有重看仓库外日志、截图或操作任何账本。后续按实测提交、环境和结果更新对应行。

依据 [实施计划 §4–7](travel-implementation-plan.md#acceptance)、[产品 §11–12](../travel-plan.md)、[架构 §13–14](../travel-architecture.md#travel-14)、[修订](../travel-architecture-revisions.md)、[可行性 §11](../travel-feasibility.md)、[交互入口](../../design/travel/README.md)和[合同](../../design/travel/CONTRACT.md)。下文「本机」指前批 JVM 或 Android 模拟器合成账本已验的部分，「模拟」指替身或合成回件，「实源」指列明的公开数据或外部应用。「待验」包含仅有代码的部分。「受阻」仅用于缺外部条件的能力。分段通过不等于全程通过。

## 可沿用的证据

| 提交、交付与末次独立复审 | 已验范围及后续变化 |
|---|---|
| [A](travel-batch-a.md) `0a5e9e0` · [复审](travel-batch-a-recheck.md) | 旧库、活动、地点、共享附件、缺件、旧命令和系统收件。S1–S4 见交付收尾 |
| [B](travel-batch-b.md) `16ca5af` · [复审 8](travel-batch-b-recheck-8.md) | 版本、重叠、票夹、拖动及外跳。N1/N2 天序与首次切换补验 `d0227346` |
| [C](travel-batch-c.md) `93cf73d8` · [复审 3](travel-batch-c-recheck-3.md) | 九币种、合付、退款、匿名认领。P1 保持项目份额，P2 尾款 12,000/12,000 或 18,000/6,000。S6/S7 收尾见交付 |
| [D](travel-batch-d.md) `74240376` · [复审 7](travel-batch-d-recheck-7.md) | 本机计量、班表、地图与历史区域。N1 补寄存取件仍归小樽 7,200，见 `bc1ad60f`。实源另见[首审](travel-batch-d-review.md)与[复审 1](travel-batch-d-recheck.md) |
| [E](travel-batch-e.md) `c7344355` · [复审 3](travel-batch-e-recheck-3.md) | 提醒时效、行李、回顾、跨账本跳转及多步编辑保护。真实 MainActivity 接收合成 Intent，日历用替身 |
| [F](travel-batch-f.md) `70b2b920` · [复审 3](travel-batch-f-recheck-3.md) | 本机包、回件、成品与离线契约。末轮仪器 24 项通过，JVM 439 通过、既有 CSV 样本跳过 1 项。N1/N2 已复审，C1 待新版本 |

末次复审只覆盖各自回修范围。前轮问题与复测链见[批次进度](travel-implementation-plan.md#progress)。源码简称对应 [Android 主包](../../android/app/src/main/java/com/yohaku/expensetracker/)，测试类见 [Android 仪器](../../android/app/src/androidTest/java/com/yohaku/expensetracker/) 和 [JVM](../../android/app/src/test/java/com/yohaku/expensetracker/)。

## 先处理的缺口

| 编号与结论 | 定位、影响及收口条件 |
|---|---|
| G1 恢复后重连可自动重排旧任务，静态不符合 §7.2，A/F 交界 | [BackupService.kt](../../android/app/src/main/java/com/yohaku/expensetracker/data/backup/BackupService.kt) 180–181 只把裸 `PREPARED/UPLOADING` 转待核。[CloudRepository.kt](../../android/app/src/main/java/com/yohaku/expensetracker/data/cloud/CloudRepository.kt) 152–167 在 401 或连接受阻时写 `CONNECTION:PREPARED/UPLOADING`。恢复后启动或重新绑定同源，742–765 和 `CloudDao.connectionBlocked/unfinished` 会解前缀再入队。551–581 对仍为 PREPARED 且目标匹配的旅行可继续协商，允许时先以 requestJson 建任务，之后才查文件。不能依赖缺上传字节阻止外发。用替身验证恢复前中断、恢复后重连均不建单、不上传、不封存，明确核对后才可重试。兼查旧 BLOCKED 和普通办理，保留正常非恢复续传。未实际发出请求 |
| G2 永久清理遗漏本机导出暂存，静态不符合架构 §13.3，F | [ExchangeUi.kt](../../android/app/src/main/java/com/yohaku/expensetracker/ui/features/travel/ExchangeUi.kt) 28、184 和 `ProductUi:154` 生成随机 `cacheDir/exports/travel` 子目录，预览未保存也会落地。`TravelRepository.commit(PURGE):97–120` → `collectUnusedMedia` → [TravelSources.kt](../../android/app/src/main/java/com/yohaku/expensetracker/data/cloud/TravelSources.kt) 266–284 处理草稿与失主任务，未关联这些副本。[TravelInbox.kt](../../android/app/src/main/java/com/yohaku/expensetracker/platform/TravelInbox.kt) 155–158 仅按超过 24 小时清理。用两趟旅行分别预览含原票的包与成品，清一趟后核对其专属暂存清除、失败可察觉，另一趟及已另存的外部文件不受影响。尚未做文件实测 |
| F C1 基线明确失败，原作者补充中 | [复审实测](travel-batch-f-recheck-3.md)的合成 Google 收藏「六花亭本店」在 PLAN 要求中被硬拦。连同同楼地址、补件电话、单日标题、照片冲突连带弃项提示，等新提交与证据再验。保留未选私人地点、票码和原件的反例。此处不签收后续版本 |

## 17 条操作路径

| §6 | 已核对入口、实现和前批结果 | 尚缺的连续操作或外部条件 |
|---|---|---|
| 01 | A/D 本机。生活 → 活动菜单 → 旅行，`TravelUpgradeTest` 保留预算、支出与默认。附近 → 插入，`TravelMapFlowTest.insertionCityAndPaymentFilter` 核对前后步行和站序。`TravelServicesTest` 模拟同 ID 复用、评价和绕行差 180 秒 | 待验东京拒定位、指定运河查便利店、照片、插 D3 后系统分享同店命中 `knownMapLink`。真实 Places 受阻 |
| 02 | B/D 本机。地图 → 行程 → 当日优化、版本，`TravelPlanTest.fixedLunchAndMissingLink` 由 60 改 110 分，12:00 预约不动、预计 12:18。地图、跨日拖动、切换撤销分见 `TravelMapFlowTest`、`TravelPlanFlowTest`、`TravelRevisionTest` | 待验从地图改时调序到雨天切回同一预约，单日与多日对照实线、示意和缺段。在线优化受阻 |
| 03 | B/D/E。路段 → 班表，`TravelServicesTest.realFeedAndFailedInstall` 实源岩宇川白 55_02 → 岩内高校 1_01，2027-02-10/11 当地 13:45 等 6/135 分，均乘 75 分、每人 1,200，元旦无车。应用采用两人 2,400 后撤销。夜巴、跨区、三晚住宿、提醒各自已验 | 待验夜巴代一晚、跨时区航班和换店合在一程，查票、费用、接驳与提醒各一次。其他区域见下 |
| 04 | A/B/D/E。地点库、票夹、今天。`TravelLibraryTest` 共享原图，B 飞行模式冷启翻 PDF，`TravelServicesTest` 模拟保存评价，`TravelJourneyTest` 到访与操作 | 待验 >30 天同一笔 Google 合成资料含图、评价、原票、酒店地址断网冷启，临时加站记账及重连保留手改。真实收藏受阻 |
| 05 | B/C/D 本机。订单 → 付款或关联 → 退款，`TravelMoneyTest`、`TravelMoneyFlowTest`、`TravelPlanTest.passCoveragePerPassengerAndDeparture`。消费地图按付款日原地点 480、退款 −80 回账单和合成小票 | 待验同趟 Pass、合付与退后从原单双向回查，对照下表 |
| 06 | F 模拟。`TravelCloudUi` → `TravelClaimUi` → `applyImport/undoExchange`。`TripCloudTest.createStayAndSelectRoute` 缺日期拒绝，排除酒店后预览没有依赖清单和提醒，接受三晚后调度未启用。无 profile 不建任务 | 待验订单与攻略混合、排除后实际应用及历史撤销仍无提醒，见补 1。线上受阻 |
| 07 | E/F 本机。`TripExchangeTest.selectedFieldsPhotosAndHotelAreTheOnlyPublishedInputs` 校验 15:30、署名、无 PRIVATE/退房时刻及图片 Exif。`TravelRepairTest`、`TripPrintTest` 有实际多页 PDF、图片及静态预览。回顾改期复制不带实付、有效票和到访 | 待验只选 D3 图、路线、入住后逐项看生成物和元数据，改程后旧件不变，整库恢复开原票。真实只读链接受阻 |
| 08 | C/D 本机。费用三口径和设置 → 服务用量分验，`TravelMoneyTest`、`TravelRouteTest`、`TravelServicesTest.reservationsAndRetry` 见下 | 待验耗尽一项时同机其他余量可见、无发包、仍可查票编辑及切口径 |
| 09 | A/E 本机。生活 → 个人库，`NativeApp` 专属底栏与返回，`TravelFlowTest`、`JourneyIntentTest` 冷热跳转、双账本默认不变、编辑保护。组件已渲染 | 待验真实固定及点击、失效入口和首页模式，见系统项 |
| 10 | B 实源 Google 原生设施、落针、路线，Yahoo 网页设施、坐标 URL、路线及返回。F 模拟 `TripCloudTest` 替换 33 分、980 一次，原订单不变，撤销还原 | 待验 Yahoo 分享多候选截图回目标路段、补换乘且不转已订。Yahoo 原生和 Google 未装回退未验，网页收到坐标不证明设施命中 |
| 11 | F 模拟。`TripCloudTest.selectedPageSealResumeClaimApplyUndo` 六件到三件中断，同提交补齐，补件新身份、修订 8，拒旧结果，重领幂等、回执一次，撤销后仍为 UNDONE | 待验文字 PDF、重叠截图、表格和粘贴混合，只取两天保留原酒店与来源，丢封存响应重查。线上受阻 |
| 12 | A/F。系统 SEND、多选、VIEW、只存原件与创建入口分流。`TravelSources.preparePages` 重制去程左半，`TripCloudTest` 读取替身收到的 PNG 绿色像素及宽高。原票离线另已验 | 待验同一往返 PDF 全部待传件无返程、断网暂存不自动提交、本人发送后仅改目标段及从创建页导入。线上受阻 |
| 13 | F 本机与模拟。`TripExchangeTest.portableTripAndMerge` 跨账本可编辑、三晚一单、版本、原票字节、默认未改。`TripCloudTest` 缺第 2 片无草稿，续取后 14:30，保留私人备注，撤销至 09:37 | 待验多个方案与选票同包、目标账本流水前后相同、同站双改逐项选择及关闭、回收、已清理目标重导。线上受阻 |
| 14 | A/B/E 本机。`TravelUpgradeTest.v55DepositAndDefaultSurviveTravel` 2 月 8–15 日 D3 为 10 日，关闭、普通改期、重开至 3 月 10 日，事件不移、成员保留。B 版本与票另验 | 待验带已订航班、订金、往来及版本一起改期和重开，确认固定日期、余额与票面 |
| 15 | B/C/E/F。出发版与恢复见 `TravelPlanStorageTest`、`TravelRevisionTest`，已有本机跨日归属及撤销，模拟回件和自费、退款各自已验 | 待验同一出发版上应用建议再只恢复 D3，核 D4 移站冲突、其他日、新订单、到访、自费、退款和回顾基线 |
| 16 | D 模拟。`Listing.saveFound` → `updateHours/relocate`，`TravelServicesTest.providerHoursAndSameService` 验周二休馆、未知及筹备；`TravelMapFlowTest` 和 D N1 保留原区域 | 待验一次手动刷新触发未来冲突、失联不改成功时间，迁址见补 5 |
| 17 | D 模拟。`delistAndRelink` 已验证 ID 收到 404 + NOT_FOUND 后下架，I/O 失败不清，备份副本保留日期和 4.5 评分，确认新条目后仅所选日换址。`ListingBadge` 在收藏、详情、地图和行程有调用 | 待验四处标签和核实日、原地址、重启回查支出，超时及超额在正常和下架两态均不改变状态。真实渠道受阻 |

## 六项架构补充

| §6 顺序 | 可用证据 | 判定 |
|---|---|---|
| 补 1 撤销范围 | F `TripCloudTest`、`TripExchangeTest` 撤销后保留行李。`TripImport.undoExchange` 通过 `WorkMerger` 比较，检查受影响费用锁和事实 | 部分。用既有旅行改无关日、勾行李再撤，另加关联付款应整批拒绝且金额不动。核对修订前进、历史照片和旧预算命令 |
| 补 2 再出发 | B `TravelPlanStorageTest.departureGenerationsClosedMergeAndHistory` 可控时钟 1 月候选，3 月重封，共两版。改 4 月前调用 `chooseBaseline(null)` | 部分。手动确认与真实到访触发 `Plans.applyPlan` 的证据不同，后者并入 15 |
| 补 3 八日与 D3 重叠 | B `overlappingPlansHotelCancellationAndRestoredTicket` 未确认时预览失败并比较完整 state，确认后寿司 12:00 在新站 14:00 前，撤销还原。B 复审与 N1/N2 补验覆盖切回及日期映射 | 本机通过。沿用，不重复长循环 |
| 补 4 旅行包写盘失败 | F `portableTripAndMerge:127–129` 在 `onCommit` 抛错，目标无新旅行。`TripImport:266–273,410–417` 先登记新文件、复制，再写收据和回调 | 部分。未在复制中途失败。补有旧附件的目标，验原字节、旧账、订单、提醒和临时文件差集 |
| 补 5 拒迁另存 | D `delistAndRelink:167–179` 原址保留，候选 ID 独立成店，再关联仅改一日。付款区域和住宿有 D 补验 | 部分。合并 16/17，显式拒绝后另存，复看旧到访、订单及历史版 |
| 补 6 分类合并 | B 同补 2，关闭再回收中合并，重开后估算 2,500，旧版「食事」。C `payerAndCompanionViewsDoNotDuplicateEvents` 合并后费用点均属新分类 | 部分。两例分库。沿 14 在升级库合并含旅伴自费、分摊及朋友代付的分类，恢复再对账 |

## 账务核对

金额除注明外为 JPY，取 C 交付、[首审](travel-batch-c-review.md)及以下断言。`ActivityProjection`、`Payments`、`TravelAccounts` 与 `PlanCosts` 需对照同一笔事件，实付按账本，承担按受益份额，全团另含旅伴自费。使用日与付款日分别核，不把预留当支出。

| 样例 | 本机结果与证据边界 |
|---|---|
| 单人 180,000 | `TravelMoneyTest:59–84` 已花 43,000、待付 40,000、预计 60,000，总额 143,000。账面、自由、计划余 137,000 / 97,000 / 37,000，加景点 8,000 后余 29,000 |
| 合付与预留 | 同例先联旧订金 10,000，预览仍占预留 35,000。合付尾款 35,000 和票 5,000 后预留归零，已花 83,000、待付 0、总额 143,000，三晚各 15,000。退 2,000 后已花 81,000、待付 0。随 05 再核付款页返回零写入、退款不重占预留 |
| 两人 150,000 | `TravelMoneyTest:101–125` 实付、承担、全团 48,000 / 33,000 / 58,000，余额复算 102,000 / 117,000 / 92,000。朋友再自费 12,000 后断言三余额 102,000 / 117,000 / 80,000，月支出 48,000，去重后全团 70,000。随 08 直查自费前全团余额及账户前后值 |
| 共同退款 | `ActivityTreatTest.refundsReplayByReceiptNotDate` 普通活动 40,000 平分，默认退 10,000 后各 15,000，指定友人退 6,000 再默认退 4,000 后 12,500 / 7,500，撤中间笔各 13,000，恢复再回原数。旅行分配有独立用例，待同序核一次。v55 LEGACY 未核实保留旧往来 |
| 外币与转活动 | `foreignRefundUsesActualSettlement` USD 100 → CNY 720、本位 15,000，退 USD 20 实收 2,900，净 12,100、各 6,050。`TravelMoneyTest:85–98` 和 `CommandPlanningExecutionTest.moveAndUndoLinkedDepositAndRefund` 转入、转回及命令撤销仅一处净计 8,000 |

## 入口、设计与外部边界

沿用[20 模块与 71 页映射](travel-implementation-plan.md#coverage)，不把原型截图计为 Android 验收。回归点见[功能复审](../../design/travel/coverage/functional-recheck.md)、[视觉复审](../../design/travel/coverage/visual-recheck.md)。

| 模块 | 操作与待验重点 |
|---|---|
| 01–03、07–09 | 生活创建、已有活动、总览、专属底栏加号、日菜单、版本、预订和票夹见 01–05、14–15。普通与旅行共用 `prepareActivity` 起止日校验，可同日。`TripCloudTest` 拒缺日期；复制由 `Archive:359–375` 和 `TripImport:103–105` 限制，待从两个入口核对未选日期不可提交。B 已验 08:30 退房、15:00 开放后 15:30 不迟到、夜巴次日 06:00、14:00→14:33→步行 8 分→14:41、车费 980。补查午餐前不折返、超最晚才告警、两端同票、待确认标签、无坐标入住退房可达及取消后接驳禁改 |
| 04–06、10、12 | 地图面板、附近、个人库、费用、天气入口见 01–05、08、16–17。A 有曼谷创建，待核空旅行的订单、费用及地点选择器无北海道默认项。D 实源小樽独立市中心 Open-Meteo 逐时温度、降水、署名、预报期外和 1 次用量。日照为本机估算，未授权坐标不可转用 |
| 11、13、18 | 首页、今天、清单、提醒、日历、组件、足迹、照片、报告、复制见 07、09、15。E 已验 0 分规则、61 分钟后有效待办、日历替身冲突与重匹配、旧票入口和合付草稿。真实权限授拒、通知、锁屏隐私、日历外改与去重、固定组件、进程终止后点击、重启改时区、跨设备同步仍未实测 |
| 14–17 | 创建、收藏、订单、区间、系统分享和菜单 → 原样保存、整库恢复、单趟预览或云端提取，见 06–07、10–13。F 已分验 09:37、08:40、11:30 和重导撤销。待逐日核 D3 09:37 运河与 16:00 游船不丢，D7/D8 08:00/12:00 → 08:40/11:30 → 撤销，预览、应用、历史一致 |
| 19–20 | A–F 有杂志、手账、小物中日文截图记录。B 有整机 1080×2340、450，C–F 多为测试窗口模拟。待对新增及回修路径用 `looks=all visual=true` 看 384×832dp 与受影响的 320dp 日文 1.3 倍，查地图文字、选中编号、配图、金额日期、默认筛选、危险后果、错误聚焦、清单和 PDF 按钮可访问名，恢复设备参数。真机、读屏、票码实扫、实体及部分页打印未验 |

**用量与许可。** `TravelNetwork` 直连限定来源，`TravelMeter` 使用安装级 `noBackupFilesDir/travel-usage.db`，未见自建计量代理。D 验最后一份并发只准一次、确定未发释放、超时仍计、同尝试去重、太平洋时间跨月与未知余额，评价按最高档、8 次 7×7 为 392 元素。真实底图和 POI、搜索补全、详情评价照片、路线及矩阵分别受阻。没有包名签名/API 限制、共享账户全部设备及构建、同单位硬上限与许可证明，不开通。D1 仅限已选地点按用途确认并保留署名，用户接受风险不等于供应方许可。不得缓存底图或把 Google 坐标转给 Yahoo、天气等服务。岩宇仅核 `20260925_バスキャッチ` 静态包及同版下载，未验实际换版和实时运营。札幌—小樽、当地巴士、登别、东京、函馆、东南亚缺授权包或逐段实证，NAVITIME 未启用。

**云端与协议。** 旅行路径仅用 `PdfRenderer`、图像裁剪和副本，不做本机 OCR、文字层提取或表格映射。整包携带范围与可修改范围分开。原件须本人核对，文本检查不能识别图像内容。普通 95 项与旅行 30 项分开授权，ANSWER 只读、PLAN 试算、PACKAGE 分片验整件。F 记录参考工作台隔离契约 26 项通过、7 个 MCP 工具、12 条 OpenAPI 路径及末轮 72 项清单。静态比对 Git 对象，12 种旅行 schema 各三份一致，命令协议四份、Word 增补两份各自一致。参考 [profile](../mcp-implementation-handoff-package/reference/lib/formats/travel-profile.json) 为 `noCharge=false`，`TravelWire.travelProfile` 与 `service.ts` 双端拦截。缺真实部署、授权、保留及费用证明，不降级上传整账。公开托管缺免费边界、授权、撤下和缓存实证，`ProductUi` 仅开放本机预览。PDF 正文无可检索文字层。真实办理、二进制往返与发布均受阻。

## 升级、恢复、回退与交付

| §7 | 已有结果与下一段 |
|---|---|
| 升级与旧命令 | Git 保留 55–62 全部 schema。`YohakuDatabase` 62，`ALL_MIGRATIONS` 逐版，生产和恢复共用 `openYohakuDatabase`，`BACKUP_SCHEMA_VERSION=DATABASE_VERSION`，整库格式仍为 1。A–F 合成 v55 与新库、D 带数据 59→60 有记录。`CommandPlanningExecutionTest` 覆盖旧成员、改期、持票阻止、迁移退款核实前后撤销。非用户实库。下一段用升级后的同一合成库串 14、补 6、15 和整库往返 |
| 完整备份与 A4 | `BackupService.export` 先媒体锁再事务，`verifyTravel`、`freezeFiles` 后逻辑快照。`TravelUpgradeTest.oldMissingReceiptMustBeAcknowledgedOnBothDevices` 验 v55 未承诺的 lost 两次确认、重导换空目录仍同标记、photo 可读、孤件排除、去掉清单内文件拒绝。A `TravelLibraryTest` 错件拒绝、补对原件后可导。补验自动导出遇未确认缺件停待核、恢复后可读原票，抽查设备凭据、日历行号、用量与传输字节未带入 |
| 替换与中断 | `BackupArchive` → `prepareRestore` 私有副本复核哈希、完整性、迁移、外键、旅行闭包和文件，`RestoreActivity` 重核后 `RestoreFiles.replace/recover`。`BackupArchiveTest` 覆盖未来版、损坏、换入偏好失败回滚数据库/WAL/附件及模拟回滚中断。A 走过实际替换重启。待在 v62 隔离副本验证空间不足与 journal 中断保现库，成功后旧入口和任务失效、日历先匹配、通知不重复、同机额度不回拨，换新安装余额未知。G1 未解决前不签收 |
| 清理 | `TripForms` 两次确认，关闭保留，结束停调度，回收恢复不重开预留。A 共享照片保留，C `clearingTravelKeepsRealPaymentsAndFormalBalances` 清后净 11,000、正式往来 2,000，F `TripCloudTest` 清后草稿、待回执及任务目录消失。待同库核关闭与永久清理前后口径余额、旧任务不可复活、共享地点和最后文件持有者、外部副本提示及 G2 |
| 回退 | 受限服务单独停用，保留本机操作和未提交资料。数据库优先前向修复。不得旧版直读 v62。待用兼容的升级前合成副本隔离演练，核对旧账及附件、列出升级后新增会丢的变更。实际覆盖必须先告知风险并确认，本段未覆盖、降级或构建安装包 |
| 性能 | `TravelLibraryTest:81` 旅行文件不进账本 files，`ledgerFiles` 限定账本引用，C 大账本回归通过。`NativeApp:345` 订阅旅行根，`TodayPanel:181–184` 只筛临近旅行但 `Plans.readWork` 仍解码整份当前计划。未测长行程、多照片和多版本。补一组有无旅行对照，查日常记账查询、耗时与内存，区分首页当天计划和历史版本，检查大包与成品峰值 |

下一段先核 F 补充基线及 G1/G2 归属，再共用北海道、曼谷、第二账本和合成文件补以上缺口。只跑受影响的串行测试，按实测更新本表并检查 README、规格、UI 对照、工作台和交接材料。外部条件未满足仍保留未验或受阻，主计划 T18 不勾选。
