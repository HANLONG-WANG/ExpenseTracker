# G · T18 跨模块验收记录

2026-12-29 · 静态初查 `70b2b920`，本机综合验证基线 `cee09ef6`。**本机结果与线上放行分别验收，T18 总项仍开放。** 本轮补齐交叉流程和回归断言。未改生产开关、版本或数据格式，未构建交付 APK。

依据 [实施计划 §4–7](travel-implementation-plan.md#acceptance)、[产品 §11–12](../travel-plan.md)、[架构 §13–14](../travel-architecture.md#travel-14)、[修订](../travel-architecture-revisions.md)、[可行性 §11](../travel-feasibility.md)、[交互入口](../../design/travel/README.md)和[合同](../../design/travel/CONTRACT.md)。下文「本机」指 JVM 或 Android 模拟器合成账本已验的部分，「模拟」指替身或合成回件，「实源」指列明的公开数据或外部应用。「未验」包含仅有代码的部分。「受阻」仅用于缺外部条件的能力。分段通过不等于全程通过。

## 可沿用的证据

| 提交、交付与末次独立复审 | 已验范围及后续变化 |
|---|---|
| [A](travel-batch-a.md) `0a5e9e0` · [复审](travel-batch-a-recheck.md) | 旧库、活动、地点、共享附件、缺件、旧命令和系统收件。S1–S4 见交付收尾 |
| [B](travel-batch-b.md) `16ca5af` · [复审 8](travel-batch-b-recheck-8.md) | 版本、重叠、票夹、拖动及外跳。N1/N2 天序与首次切换补验 `d0227346` |
| [C](travel-batch-c.md) `93cf73d8` · [复审 3](travel-batch-c-recheck-3.md) | 九币种、合付、退款、匿名认领。P1 保持项目份额，P2 尾款 12,000/12,000 或 18,000/6,000。S6/S7 收尾见交付 |
| [D](travel-batch-d.md) `74240376` · [复审 7](travel-batch-d-recheck-7.md) | 本机计量、班表、地图与历史区域。N1 补寄存取件仍归小樽 7,200，见 `bc1ad60f`。实源另见[首审](travel-batch-d-review.md)与[复审 1](travel-batch-d-recheck.md) |
| [E](travel-batch-e.md) `c7344355` · [复审 3](travel-batch-e-recheck-3.md) | 提醒时效、行李、回顾、跨账本跳转及多步编辑保护。真实 MainActivity 接收合成 Intent，日历用替身 |
| [F](travel-batch-f.md) `70b2b920` · [复审 3](travel-batch-f-recheck-3.md) | 本机包、回件、成品与离线契约。末轮仪器 24 项通过，JVM 439 通过、既有 CSV 样本跳过 1 项。N1/N2 已复审，C1 见下 |

末次复审只覆盖各自回修范围。前轮问题与复测链见[批次进度](travel-implementation-plan.md#progress)。源码简称对应 [Android 主包](../../android/app/src/main/java/com/yohaku/expensetracker/)，测试类见 [Android 仪器](../../android/app/src/androidTest/java/com/yohaku/expensetracker/) 和 [JVM](../../android/app/src/test/java/com/yohaku/expensetracker/)。

## 初查问题与补充版本

[独立复审](travel-batch-g-prereview.md)及[延伸复验](travel-batch-g-prereview-2.md)核准 `cee09ef6` 的本机范围，沿用 A/F 作者和审查者的实测，G 未重复跨进程替换。

- **G1、B1/B2 已修。** 恢复前待传、连接受阻及旧 BLOCKED 均隔离，真实进程替换后重连不会自动外发，核对任务、账户、原件与授权后才继续。普通任务可认领同名同摘要的已有文件，网页增加同名异内容须停止。旅行严格核对完整清单，网页多一件也停。恢复核对页逐项显示用途、地名及署名。
- **G2 已修。** 以账本及旅行身份追踪本机预览。永久清理只回收目标副本，保留另一趟、共享原件、另存件与未分配收件，清理失败可重试。替换回滚保留旧预览。
- **C1 已修。** 合成 Google 收藏名、同楼地址、单日标题和照片冲突连带影响已复验。名称逐项同意并附署名，不增加允许修改的站点。补件电话仍需删去或只提交所需段落，私人地址和坐标仍拦截。
- **保留限制。** 普通任务同名冲突时手机重试仍会停，可在原工作台核对。旧月评若已建单、原件缺失且协议变化导致无法按原摘要重建，不会自动改用新文件，手机尚无放弃并重办入口。补回列表可能包括仍可复用的文件。

## 17 条操作路径

证据目录 `/tmp/travel-g.vNxonb6e/`，表中目录名均相对该路径。临时探针源码在 `probes/`，只用隔离应用 `com.yohaku.expensetracker.tripgvnxonb6e` 和合成数据。实源均来自前批，不在本轮发送请求。下列「通过」限对应操作和环境。

| §6 | 入口、结果和证据 | 边界 |
|---|---|---|
| 01 | A/D + G 本机。已有活动开启保留预算、支出和默认。D 模拟异地中心、评价及绕行 180 秒，插入前后步行 12/8 分。`GEdge` 同一分店 ID 分享命中，另一 ID 不命中 | 真实拒定位、东京异地检索、照片和系统分享整链未验，Places 受阻 |
| 02 | 本机 `perf1`、`map2`。生活 → 冬日小樽 → 收藏 → 详情 → 地图 D3 → 展开编辑。09:37 停留 60 改 110，2 段步行 6+5 分、甜品 40 分，预约 12:00 不动，预计 12:18，撤销回 60。B 多方案切回，D 班表实线与无来源示意分验 | 自动在线优化受阻，地图改序与切雨天分段验 |
| 03 | D 实源岩宇 `20260925_バスキャッチ`，川白 55_02 → 岩内高校 1_01，2027-02-10/11 13:45 等 6/135 分，乘 75 分，每人 1,200，元旦无车。应用采用两人 2,400 后撤销。G `TravelPlanTest.overnightConnectionsHaveOneFareAndOneDeparturePerService` 夜巴、住宿变更和跨区航班，逐日乘车 390/0/420/0 分，票价 2,000/0/30,000/0，两张票、两次发车、一次退房 | 到达日首项与发车分开。静态班表不证明实际运营，其他地区未放行 |
| 04 | `cross2/cross` 合成 Google 同 ID 复用，时钟前进 69 天重开 Room 后读评价、照片、酒店地址，实际到访激活出发版。`GEdge` 超额时仍可读原票、加点并记账；B 曾飞行模式冷启翻页，`map1/more` 确认新址后手改备注保留 | 本轮没有切断整机网络或杀进程，未实查线上资料 |
| 05 | C/D 订单、关联、退款、Pass 与消费地图分验，付款日 480、退款 −80 可回原单及合成小票。`map1/pay` 费用计划 → 酒店 → 尾款 35,000 → 退出，三主题断言事件、分录、预留使用不变，实付仍为 10,000 | 账务见下，未用真实账户或真实 Pass |
| 06 | F + `TripCloudTest.createStayAndSelectRoute` 缺起止日阻止创建。排除酒店并实际应用，订单、提醒、关联清单均为空，历史撤销后无旅行。接受三晚时提醒默认关闭。无 profile 不建单 | 回件为合成建议，线上识别受阻 |
| 07 | `map1/more/D3` 只选 D3 路线、照片和酒店 15:30，手账 A4 PDF、JPEG 与只读网页包各一页。看图并查文件、元数据、资源摘要，无私人地址、票码、房价或退房时刻。改地点后哈希相同。`ui2` 恢复开原票，E 回顾复制不带付款、票和到访 | 只读预览与保存可用，公开发布及撤下受阻 |
| 08 | C/D + `TravelMoneyTest`、`GEdge`。两人三口径见下。单项封顶时发送回调 0 次，其他服务仍列示，可读票、加站付款，三口径都为 580 | 合成计量，无法证明真实账单 |
| 09 | A/E `TravelFlowTest`、`JourneyIntentTest`、`TravelJourneyTest`。无旅行进个人库、专属底栏及返回，首页与组件入口指向同一旅行，双账本默认和编辑保护不变 | MainActivity 收合成 Intent，组件渲染已验，实际桌面固定与点击未验 |
| 10 | B 实源 Google 原生设施、落针、路线，Yahoo 网页设施、坐标 URL、路线及返回。F 模拟多次替换、拒绝和撤销，33 分、980 计一次，原订单不变 | Yahoo 原生、Google 未装回退及外部多候选截图分享补换乘未实测，坐标 URL 不算设施命中 |
| 11 | `cross2` 去程页、两张重叠选区、CSV、文字共 5 项加 4 个生成件，仅授权 D7/D8，保留酒店，重领幂等，撤销保留 D4 和行李。`TripCloudTest` 另验六件传三件中断、同提交续传、封存丢响应后重查原任务（仅 1 次 submit）及补件修订 | 替身接收确切字节，未真实上传 |
| 12 | A 系统 SEND、多选、VIEW 与原样保存。G 两页 PDF 去程绿、返程红，替身收 3 个 PNG 选区且无 PDF，暂存 0 请求，本人发起。`TripCloudTest` 单独核对选左半、仅更新所选路段及创建入口日期补齐 | 从系统文件选择到实际办理全程未验 |
| 13 | `perf1/perf` 两版跨账本导入，三晚一单、无流水，关闭和回收拒绝旧合并，清理后独立恢复换身份。`TripExchangeTest` 读原票、改时冲突选择、撤销。F 模拟 PACKAGE 抽走第 2 片无草稿，续片后改 14:30，保留私人备注 | 非实体换机，真实二进制往返受阻 |
| 14 | `ui2/*/upgrade.txt` 与 `TravelUpgradeTest`。2 月 8–15 日 D3 为 10 日，关闭后普通改期、回收、合并分类、恢复重开，D3 到 3 月 10 日。BKK 2 月 8 日 22:00 → CTS 9 日 06:00、订金 12 月 10 日、票、版本、余额均保留 | 合成 v55，非用户实库 |
| 15 | `cross2/cross/results.txt` 实际到访 → 合成建议 → 再改单日 → 只恢复 D3，D4 新站、D7/8 调整、两单、到访、出发版、朋友 12,000、800 退 200 后净 600 均在。B 另验跨日归属 | 回顾对照页沿用 E |
| 16 | `map1/more/results.txt` 开门 09:00 改 13:00 后未来 09:37 报过早，旧版不变。超时、额度不足不动上次成功时间。另存和重关联见补 5 | 本机及模拟提供方 |
| 17 | `perf1/travel-g`、`more1/travel-g`、`map2/map` 模拟已验证 ID 返回 404 + NOT_FOUND，收藏、详情、地图、行程均有下架与 2027-02-06 核实日。正常及下架态超时、超额均维持原状。D 备份副本保留下架时间和 4.5 分，G 回查 580 付款，确认新条目才换址 | 真实下架受阻，未将无搜索结果当作下架 |

## 六项架构补充

| §6 顺序 | 可用证据 | 判定 |
|---|---|---|
| 补 1 撤销范围 | `TripCloudTest.undoKeepingLocalChanges` 改另一日为 13:15、勾行李，再撤回目标站至 09:37，行李和 13:15 都保留，旅行修订前进。`cross2` 新增 800 关联支付后拒绝整批撤销，两天和金额均不变 | 本机与模拟通过。旧预算撤销沿用 E |
| 补 2 再出发 | B `departureGenerationsClosedMergeAndHistory` 可控时钟 1 月候选，3 月重新封存，共两版。G `map1/more` 旅前建计划，出发当日手动登记到访，之后改期，基线 ID 不变 | 本机通过 |
| 补 3 八日与 D3 重叠 | B `overlappingPlansHotelCancellationAndRestoredTicket` 未确认时预览失败并比较完整 state，确认后寿司 12:00 在新站 14:00 前，撤销还原。B 复审及 N1/N2 覆盖切回与日期映射 | 沿用本机结果 |
| 补 4 旅行包写盘失败 | `perf1` 目标有旧原件，临时 SQLite 触发器在写第 2 个附件关系时中止。无新旅行、历史或孤件，文件集合及原内容相同，完整性检查通过。重试三晚一单、提醒未启用、无新流水。F 另验提交回调失败 | 本机故障注入通过，未填满物理磁盘 |
| 补 5 拒迁另存 | D `delistAndRelink` 不接受迁址，候选 ID 另存。G `map1/more` 验原地址仍在，确认另一个新条目时只迁所选未来站，旧到访、订单、版本仍指向旧修订 | 模拟通过，非真实 Google 迁址 |
| 补 6 分类合并 | `ui2` 升级库关闭、回收中合并「食事」到「食費」。重开后估算 2,500 和自费改到目标分类，旧版类名不变，原款 10,000 退 2,000、友人代付 10,000 平分、另自费 12,000，实付 8,000、全团 30,000、往来 −5,000。整库恢复后计划、事件及分摊相同 | 本机通过，活动恢复后已释放预留为零 |

## 账务核对

金额除注明外为 JPY，取 C 交付、[首审](travel-batch-c-review.md)及以下断言。`ActivityProjection`、`Payments`、`TravelAccounts` 与 `PlanCosts` 需对照同一笔事件，实付按账本，承担按受益份额，全团另含旅伴自费。使用日与付款日分别核，不把预留当支出。

| 样例 | 本机结果与证据边界 |
|---|---|
| 单人 180,000 | `TravelMoneyTest:59–84` 已花 43,000、待付 40,000、预计 60,000，总额 143,000。账面、自由、计划余 137,000 / 97,000 / 37,000，加景点 8,000 后余 29,000 |
| 合付与预留 | 同例先联旧订金 10,000，预览仍占预留 35,000。合付尾款 35,000 和票 5,000 后预留归零，已花 83,000、待付 0、总额 143,000，三晚各 15,000。退 2,000 后已花 81,000、待付 0，已核对退出付款页不写账、退款不重占预留 |
| 两人 150,000 | `TravelMoneyTest:101–125` 实付、承担、全团 48,000 / 33,000 / 58,000，余额断言 102,000 / 117,000 / 92,000。朋友再自费 12,000 后断言三余额 102,000 / 117,000 / 80,000，月支出 48,000，去重后全团 70,000，朋友自费前后账户分录一致 |
| 共同退款 | `ActivityTreatTest.refundsReplayByReceiptNotDate` 普通活动 40,000 平分，默认退 10,000 后各 15,000，指定友人退 6,000 再默认退 4,000 后 12,500 / 7,500，撤中间笔各 13,000，恢复再回原数。G `map2` 中的 GRefund 在旅行中重放相同序列，关闭和清旅行后仍为 12,500 / 7,500。v55 LEGACY 未核实保留旧往来 |
| 外币与转活动 | `foreignRefundUsesActualSettlement` USD 100 → CNY 720、本位 15,000，退 USD 20 实收 2,900，净 12,100、各 6,050。`TravelMoneyTest:85–98` 和 `CommandPlanningExecutionTest.moveAndUndoLinkedDepositAndRefund` 转入、转回及命令撤销仅一处净计 8,000 |

## 入口、设计与外部边界

沿用[20 模块与 71 页映射](travel-implementation-plan.md#coverage)，不把原型截图计为 Android 验收。回归点见[功能复审](../../design/travel/coverage/functional-recheck.md)、[视觉复审](../../design/travel/coverage/visual-recheck.md)。

| 模块 | 操作与待验重点 |
|---|---|
| 01–03、07–09 | 生活创建、已有活动、总览、专属底栏加号、日菜单、版本、预订和票夹见 01–05、14–15。普通与旅行共用 `prepareActivity` 起止日校验，可同日。`TripCloudTest` 拒绝缺日期的创建请求。复制由 `Archive:359–375` 和 `TripImport:103–105` 限制。`GEdge` 缺日期复制拒绝，提供日期后复制不带付款，未重复走两处日期弹窗。B 已验 08:30 退房、15:00 开放后 15:30 不迟到、夜巴次日 06:00、14:00→14:33→步行 8 分→14:41、车费 980。G `stay/contact.jpg` 三主题中日文从总览进入无坐标酒店入住与退房日，08:30 → 09:00 车站 → 12:00 寿司，没有折返。取消后原住宿节点消失。未逐项点验已取消接驳及两端同票的每个入口 |
| 04–06、10、12 | 地图面板、附近、个人库、费用、天气入口见 01–05、08、16–17。A 有曼谷创建，G 在 `data2` 的 GEdge 探针中新建曼谷同日空旅行，共用地点选择器默认无北海道站，主动搜索才出现。D 实源小樽独立市中心 Open-Meteo 逐时温度、降水、署名、预报期外和 1 次用量。日照为本机估算，未授权坐标不可转用 |
| 11、13、18 | 首页、今天、清单、提醒、日历、组件、足迹、照片、报告、复制见 07、09、15。E 已验 0 分规则、61 分钟后有效待办、日历替身冲突与重匹配、旧票入口和合付草稿。真实权限授拒、通知、锁屏隐私、日历外改与去重、固定组件、进程终止后点击、重启改时区、跨设备同步仍未实测 |
| 14–17 | 创建、收藏、订单、区间、系统分享和菜单 → 原样保存、整库恢复、单趟预览或云端提取，见 06–07、10–13。G `cross2` 逐日核过 D3 09:37 运河与 16:00 游船不丢，D7/D8 08:00/12:00 → 08:40/11:30 → 撤销，预览、应用、历史一致 |
| 19–20 | A–F 有杂志、手账、小物中日文截图记录。B 有整机 1080×2340、450，C–F 多为测试窗口模拟。G 用 `looks=all visual=true` 看过 `perf1/s-zh.jpg`、`perf1/s-ja.jpg`、`more1/s-ja.jpg`、`map2/narrow.jpg`、`map1/a.jpg`。TravelTestActivity 窗口模拟 384dp 中日文及 320dp 日文 1.3 倍，弹层同步，非整机 S24。核对三套主题选中编号、地图文字、配图、金额、日期、迟到与下架状态。窄屏地图需展开面板才显示完整提示，实测可达。默认筛选、危险确认、错误定位、清单和分页预览沿用各批复审。真机、读屏、票码实扫、实体及部分页打印未验 |

**用量与许可。** `TravelNetwork` 直连限定来源，`TravelMeter` 使用安装级 `noBackupFilesDir/travel-usage.db`，未见自建计量代理。D 验最后一份并发只准一次、确定未发释放、超时仍计、同尝试去重、太平洋时间跨月与未知余额，评价按最高档、8 次 7×7 为 392 元素。真实底图和 POI、搜索补全、详情评价照片、路线及矩阵分别受阻。没有包名签名/API 限制、共享账户全部设备及构建、同单位硬上限与许可证明，不开通。D1 仅限已选地点按用途确认并保留署名，用户接受风险不等于供应方许可。不得缓存底图或把 Google 坐标转给 Yahoo、天气等服务。岩宇仅核 `20260925_バスキャッチ` 静态包及同版下载，未验实际换版和实时运营。札幌—小樽、当地巴士、登别、东京、函馆、东南亚缺授权包或逐段实证，NAVITIME 未启用。

**云端与协议。** 旅行路径仅用 `PdfRenderer`、图像裁剪和副本，不做本机 OCR、文字层提取或表格映射。整包携带范围与可修改范围分开。原件须本人核对，文本检查不能识别图像内容。普通 95 项与旅行 30 项分开授权，ANSWER 只读、PLAN 试算、PACKAGE 分片验整件。F 记录参考工作台隔离契约 26 项通过、7 个 MCP 工具、12 条 OpenAPI 路径及末轮 72 项清单。本轮 `checks.txt` 核对 72 项摘要及两份静态包全部资源，12 种旅行 schema 各三份一致，命令协议四份一致，Word 增补两份一致。参考 [profile](../mcp-implementation-handoff-package/reference/lib/formats/travel-profile.json) 为 `noCharge=false`，`TravelWire.travelProfile` 与 `service.ts` 双端拦截。缺真实部署、授权、保留及费用证明，不降级上传整账。公开托管缺免费边界、授权、撤下和缓存实证，`ProductUi` 仅开放本机预览与保存。PDF 正文无可检索文字层。真实办理、二进制往返与发布均受阻。

## 升级、恢复、回退与交付

| §7 | 已验与限制 |
|---|---|
| 升级与旧命令 | Git 保留 55–62 全部 schema。`YohakuDatabase` 62，`ALL_MIGRATIONS` 逐版，生产和恢复共用 `openYohakuDatabase`，`BACKUP_SCHEMA_VERSION=DATABASE_VERSION`，整库格式仍为 1。G 从 55.json 重建的合成库走到 62 见 14 和补 6，新库另验。D 带数据 59→60、`CommandPlanningExecutionTest` 旧成员、改期、持票阻止、迁移退款核实前后撤销沿用各批记录 |
| 全备份与 A4 | `BackupService.export` 媒体锁 → 事务 → `verifyTravel/freezeFiles` → 逻辑快照。`TravelUpgradeTest` 再验 v55 未承诺缺件 lost 需确认，重导到空目录后再确认同一件，photo 可读，孤件未带入，清单内文件移除拒绝。A 错件拒绝、修复后可导。G `GMore` 自动导出遇新缺件抛 MissingAttachments，未擅自标记。整库恢复副本通过 PDF 字节比对及 PdfRenderer 打开，未靠云端临时目录 |
| 替换与中断 | `BackupArchive` → `prepareRestore` 私有副本校验清单、完整性、迁移、外键、旅行引用和附件，`RestoreActivity` 重核，`RestoreFiles.replace/recover` 替换。JVM `BackupArchiveTest` 验未来版、损坏、换入新库后附件目录创建报模拟 ENOSPC、缺偏好文件及模拟回滚中断。数据库、WAL、偏好、旧附件、预览、收件与代次保留。实际跨进程替换与旧任务隔离见 G1。计量另存，导出后消耗至 499，重开旧账本备份副本及独立计量库仍为 499，新安装替身 UNKNOWN。未实测真实换机和系统日历去重 |
| 永久清理 | `TripForms` 两次确认。A 共用照片保留，C 清理后净 11,000、正式往来 2,000。G `ui2` 升级库清后净 8,000、往来 −5,000，旅行自费移除。`TripCloudTest` 草稿、待回执及任务目录消失。`perf1` 旧目标不可复活，另存新身份。只清最后持有者释放的文件，外部副本和既有备份不收回 |
| 回退 | 模拟额度不足不发请求，离线编辑、原件和待发草稿保留。数据库优先前向修复。G 将升级前 v55 副本单独保留，升级及清理后原摘要未变，只读检查版本、订金 10,000、integrity_check 和外键。原副本不含升级后新增旅行和账务变化，真实回旧版须先保留现库、说明损失并取得确认。未用旧 APK 读 62 或覆盖现库 |
| 性能 | `perf1/perf/results.txt`、`before.sql`、`after.sql`。同库前后各 7 次普通记账并取快照，中位 45/26 ms，末次各 445 条 Room 回调，均未读 trip_part、trip_content、trip_snapshot、travel_asset，账本 files 为空。后组 30 天 240 站、12 个照片引用（同一图片去重）、10 个命名版本。读当前状态 16 ms，39 页 PDF 12,631,589 字节连同图片和网页包共 1,721 ms，40 ms 采样的 Java 已用堆加 native 已分配峰值约 74 MiB。存在热身差异，不据此推断加速。首页对临近旅行仍读整份当前稿，未测整机帧率或大量独立高清原件 |

## 复核索引

- 本轮新增或加强 [夜间交通](../../android/app/src/test/java/com/yohaku/expensetracker/TravelPlanTest.kt)、[恢复回滚](../../android/app/src/test/java/com/yohaku/expensetracker/BackupArchiveTest.kt)、[账务](../../android/app/src/androidTest/java/com/yohaku/expensetracker/TravelMoneyTest.kt)及[办理撤销和丢响应重试](../../android/app/src/androidTest/java/com/yohaku/expensetracker/TripCloudTest.kt)。移出临时探针后 `final.log` 串行执行 JVM 441 通过、1 项既有本地 CSV 样本跳过，仪器 10/10。结果在 `final/` 和 `final/unit/`。其后单独跑 `stay`，探针已移出工作区。
- 单项索引按 XML 的 testcase 读取。`ui2` 采信 GUpgrade，`cross2` 采信 GCross，`more1` 采信 GUi，`map1` 采信 GMore、GPay。上述组合均有另一个探针失败，不按整组通过。外部源码目录未编入、弹窗选择重名、夹具未用 withMove 绑定手填边、建旅时间晚于出发、列表项尚未滚入、过长协程方法及网络层改写异常文案均已修正并重跑，对应完整通过记录为 `perf1`、`map2`、`data2` 和 `final`。另有 `stay` 1/1，三主题中日文 12 张图。中途模拟器离线的 `more2` 作废。
- 仅合成数据、合法离线素材、既有协议及进程内替身。无真实上传、发布、打印、权限变更或外部日历写入。真实平台与供应方限制见上表，当前未出现需退回旧批的新增必修项。未替代后续独立审查和全局验收。
- 设备使用 `ExpenseTracker_API_36`，首次自动启动 SIGSEGV，改用 `-gpu host -no-snapshot-save`。Gradle 单 worker 串行，未停全局进程。用户安装包列表 `before`、`restarted`、`after` 相同，未动显示、权限或输入法。关闭时模拟器输出 `stop: Not implemented`，进程退出 0，设备清单已停机且面板解绑。构建目录可能保留测试后缀的 Debug 产物，不供安装。
