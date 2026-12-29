# 旅行 B 批实施记录

2026-12-28 · 起点 0a5e9e0 · Room 57 → 58 · [第八次独立复审通过](travel-batch-b-recheck-8.md)，主代理已验收。未推送、部署、发布或办理真实订单。

## 交付位置

- **T04、T04a、T04b**　[领域计算](../../android/app/src/main/java/com/yohaku/expensetracker/domain/travel/)的 Plan、Timeline、Itinerary、PlanCosts 和 Reservations 分离民用时刻及偏移、预计抵达、实际记录与票面时刻。日历日、自由安排平移、区间失配、营业和入场、接驳、迟到及空档由同一计算产生。关闭、回收、普通活动和旧命令的日期与成员仍从原账本来。
- **存储与恢复**　[迁移](../../android/app/src/main/java/com/yohaku/expensetracker/data/db/TravelMigration58.kt)和 [schema](../../android/app/schemas/com.yohaku.expensetracker.data.db.YohakuDatabase/58.json) 随完整备份版本升级。详见 [data/travel](../../android/app/src/main/java/com/yohaku/expensetracker/data/travel/)。PlanRows、WorkingRelations 保存有外键的工作关系和最小单位金额。PlanDao、PlanStorage 以对象为粒度对相同内容去重，工作稿和各版分别持有分片与资料引用。成交、分段、财务计划明细与分片在同一事务写入，导出和恢复复核。Plans、Versions 负责预览、提交、出发代次、版本、分支与逆操作。旧命令不写旅行载荷，逆写前检查出发版和成员的真实引用。分类合并在删除前同步迁移关闭、回收和备选中的引用。
- **T05**　[Compose 页面](../../android/app/src/main/java/com/yohaku/expensetracker/ui/features/travel/) 的 BookingForms、Bookings、Wallet、TicketDisplay 和 ExternalMaps 接预订、逐段联程、住宿按晚起终点、改签取消、票夹、Pass、交通 IC、原件出示与外部地图。原件复用 TravelFiles。订金等未核声明和现有活动流水单列，不自动记账或退款。
- **T06 与入口**　生活 → 旅行总览、活动菜单、底栏行程和加号、旅行收藏与费用共用当前账本、旅行和选日。PlanHost、PlanBoard、PlanEditing、PlanFields、VersionsUi 支持单日/全程、按住拖动、多选、换日、移动与接驳、方案比较、优化和按范围恢复。[界面对照](../ui-implementation-map.md)与[实现说明](../implementation-spec.md)已更新。内嵌地图与在线查询、实际支付关联、日历与提醒、旅行包和云端提取仍按后续批次接入。

## 本机实证

Android 目录串行执行，Gradle 统一 --max-workers=2。JVM 用原包配置。仪器用 -I /tmp/travel-isolated.gradle 与 :app:connectedDebugAndroidTest、-Pandroid.testInstrumentationRunnerArguments.class=…，测试包 com.yohaku.expensetracker.travelqa，全为合成资料。模拟器 ExpenseTracker_API_36，-gpu host。日志和截图仅在本机 /tmp。

| 验证 | 结果 |
| --- | --- |
| :app:testDebugUnitTest，--tests 分别选 *Travel*Test、*Activity*、*MoneyTest、*BackupArchiveTest、*CommandCapabilitiesTest，另 :app:compileDebugAndroidTestKotlin | 30 项全部通过 /tmp/tb-verified.log。09:37 运河、11:28 / 12:18 到午餐、早 32 / 晚 18 分。缺段保持未知。夜巴和跨区各 390 分，14:33 下车、14:41 到店，等候 21 分与取消还原步行。两人各付 5000、THB 1240.50 × 4 = JPY 4962、Pass −1200 / 800 |
| TravelPlanStorageTest、TravelPlanFlowTest、TravelUpgradeTest、TravelLibraryTest、CommandPlanningExecutionTest、ActivityManagementStorageTest、BackupRoundTripTest、BookLifecycleStorageTest | S24 尺寸 1080×2340、450、1.0，looks=all visual=true，31 项通过 /tmp/tb-final-s24.log。原尺寸截图 92 张 /tmp/tb-final-s24，查看 /tmp/tb-final-s24.jpg、/tmp/tb-form.jpg、/tmp/tb-drag.jpg、/tmp/tb-flow-one.jpg。普通活动开关、创建曼谷和原收藏入口另见 /tmp/tb-forms.log |
| TravelPlanFlowTest，looks=all visual=true language=ja | 320dp、900×2340、450、1.3，三主题通过 /tmp/tb-final-ja.log。45 张 /tmp/tb-final-ja，查看 /tmp/tb-final-ja.jpg、/tmp/tb-320.jpg |
| 版本与旧库 | v55 迁移链、新建库、出发跨预览拒绝、1 月候选 → 关闭改 3 月 → 回收中合并分类 → 重开平移 → 3 月重封，实际出发后改 4 月保留对照。原类名与 2500 不变。整趟 8 日与 D3 重叠未经确认阻止，确认后 12:00 寿司在 14:00 八音盒堂前，撤销恢复。三晚 45000、声明 10000、待付 35000，取消不重建原单或有效票。备份私有副本复核票面字节。持票人阻止旧命令逆删，纯名册可以撤销 |
| 交互 | 从底栏录入待确认 JR 14:00–14:33，只增加 980 与 33 分钟。改停留为 60 并撤销，长按运河 D1 拖至 D2、核对两日、确认后撤销。票面读取合成 PDF 指定第 2 页，在前台和退出后分别检查实际窗口亮度与常亮标志 |
| 工作台 | node docs/mcp-implementation-handoff-package/contract-test.mjs，21 项隔离契约通过 /tmp/tb-contract.log。35 项清单摘要一致。两套交接说明已更新，未改变旧协议、能力或出站内容 |

## 设备与外部应用

- T3 绑定 agent-device，合成夹具 /tmp/tb-seed-deployed.kt 和 /tmp/tb-facility-deployed.kt 通过测试运行器写入后移出源码。生活 → 东京 → 行程 → 東京駅，官网 example.com 与电话 0000000000 见 /tmp/tb-{web,dial}.txt，仅打开拨号盘。Google Maps 已存链接、名称、落针、路线、返回见 /tmp/tb-{saved,google-name,google-pin,google-route,route-return}.txt。原生显示 35.681236,139.767125 与 JR Tokyo Station → Ueno Station。另从应用的设施链接打开 [Google 公开样例](https://developers.google.com/maps/documentation/urls/get-started) Lumen Field，直达场馆，见 /tmp/tb-google-{facility,return}.txt。
- Yahoo 未安装，Chrome 实测[东京站设施](https://map.yahoo.co.jp/v3/place/teaBfYi3M_o)、名称、/place 坐标 URL、公共交通起终点，返回仍为原移动编辑页。见 /tmp/tb-yahoo-{facility,name,pin,route-loaded,return}.txt。坐标只核对网页收到的经纬度。没有向 Yahoo 传送 Google 来源坐标。未测试 Yahoo 原生、Google 未安装时的处理、外部应用全部版本或真实定位。
- 合成 PDF 入库后删除暂存源，打开飞行模式且关闭 Wi-Fi，重新启动隔离应用，从总览票夹打开第 2 页、翻回第 1 页并旋转，见 /tmp/tb-offline.jpg。网络设置已恢复，隔离包和测试包已清除。未用实体手机、TalkBack、加密 PDF、真实动态票服务、真实账本、API Key 或付费服务。
- 首轮检查曾遇到表单预览测试等待、外跳会话占用 UiAutomation、模拟器退出及测试安装中断。修正测试操作并重跑，长按被列表截断改为长按命中后优先处理拖动，另修正当天菜单、多选双勾、类别图标及插入图标。以上失败轮次不计通过。

## 收尾

- [TravelPlanFlowTest](../../android/app/src/androidTest/java/com/yohaku/expensetracker/TravelPlanFlowTest.kt) 加测活动菜单改期预览与实际提交。S24 中日文三主题通过 /tmp/tb-dates.log，完整 98 张截图 /tmp/tb-dates，逐主题日期对照 /tmp/tb-dates.jpg。2 月 8 日改 9 日，原两站移回待安排，固定项保留、两处接驳列为重接，三晚酒店仍为 45000。杂志中文另保留 980 交通。行程标签的滚动、筛选与多选状态随该旅行会话保存。
- 历史回归中的云端 D7/D8 补件、行程包、原生地图、真实付款关联、通知日历和联网路线留给各自批次。这里只处理本机确认的安排与真实原件。未做本机 OCR、其他软件行程语义提取、线上部署或发版。
- 交给独立审查重点复核部分区间合并和还原、跨日及换店顺序、手填接驳的重接、多人多段票面分配、Pass 和 IC。自动化未走遍每种交通表单、全部重叠分支组合、日文实际拖动及每种外部地图安装组合。
- 320dp 日文大字三主题复测通过 /tmp/tb-dates-ja.log，完整 48 张 /tmp/tb-dates-ja，已查看 /tmp/tb-dates-ja.jpg。内容可滚动到确认，操作测试实际提交并核对新首日。已恢复 1170×2532、480、1.0（/tmp/tb-final-reset.txt）并关闭本次启动的模拟器。两份语言资源 116 个键相同，schema 增加 20 表，仅原 trip 表新增出发状态列，迁移 SQL 与导出表和索引一致。git diff --check 通过。实施计划由主代理维护。

## 首审回修

- G8 在同一测试库依次启用 2 月 10 日上午、下午两组，旧实现仅留下后者，见 /tmp/rb-before.log。已将分组、重叠和比较范围移入版本层。P2 增加按共同稿、工作稿、方案分别合并天、站点、移动、费用和顺序的路径，待核对保存、冲突选择及撤销。
- B1、B2、B4、B5、B6、G1 已调整预约覆盖与取消、未知停留、当前相邻接驳、候选恢复及当地营业窗。G3、G4、G5 修改撤销分类引用、个人设施链接与出发证据。schema 58 在本批新增地点设施表与方案范围。P1 已区分有效乘次、候选和核销。仍在进行表单、对照、实测和回归，尚未验收。
- /tmp/rb-verify.log 领域 7 项及 TravelRevisionTest、TravelPlanStorageTest、TravelUpgradeTest 的 5 项仪器通过。G3 移出后合并再撤销仍为 2500，G4 私有副本导出恢复后能构造原雅虎设施 URL，G5 出发前保险已使用不改变候选。G8 上午和下午同时生效，P2 10→30 与天备注、分支改名一起保留，冲突需选择，重新读库与撤销已核对。首跑发现月日斜杠被切分，已更正。
- /tmp/rb-matrix.log 384dp 中日文三主题第一轮 137 张，/tmp/rb-matrix。包括已订 JR、离队同行者、仅改备注、多人 PDF，另在杂志中文真实录入交通 IC 账户与 Pass。调整分页滚动和测试定位，查看 /tmp/rb-matrix-{orders,rail,wallet}.jpg。继续调整紧凑票根、表单、窄屏与字段报错。/tmp/rb-fields.log 运行器连接中断，该次不计入通过。/tmp/rb-contract.log 21 项契约通过，35 个清单摘要一致。

### 修复与证据索引

| 核对项 | 修改与复测 |
| --- | --- |
| B1、B2、B5、G1、G7 | Reservations 在原位给预约加时段，保留站点与原始报价，取消恢复。关联入口可选餐厅、门票、其他。插入保留用户选中的后站，未指定时按当地推算排序。TravelPlanTest 核对 LeTAO 两段步行、40 分、JPY 2000 估算，未知时长中断，补结束后 12:50 到达。已取消的旧预约只保留自由安排。实机从甜品店改选门票，预览与保存后再读停留和两条有效边 |
| B3、G6 | 地点未变则保留旧修订。按班次、起终点、时刻和名单核对票面，备注、座位、站台等不改有效状态。TravelPlanTest 和 TravelPlanFlowTest 查看仅备注对照并提交，断言整个 JR 订单只有备注变化，车票仍有效 |
| B4、B6 | 只对当前相邻且缺段的端点提示重接。TravelPlanTest 复测跨日重接、星期、范围、月日、平日与土日以及跨午夜。未知节假日或不定休保持待查 |
| B7、G2 | TravelTicketCards、PlanBoard、BookingForms、Bookings、Wallet、PlanFields 和 PlanEditing。独立票头、分栏时刻、席位、固定操作与折叠字段。表单错误定位时收起键盘。中日文模拟器均核对结束缺失、28:00 和 IC 金额缺失。/tmp/rb-final-s24 151 张，首轮逐页对照 /tmp/rb-final-s24-{rail-plan,orders,rail,wallet,meal,leg}.jpg。另见 /tmp/rb-s24-form.jpg 和 /tmp/rb-s24-smoke.jpg，后续调整了票夹、移动端点和 PDF 等待条件 |
| G3、G4、G5、G8 | 撤销成本和撤销后比对一起迁移。设施链接按账本、地点、地点修订归属。真实出发前使用保险不触发出发，天与半日按范围选组。TravelRevisionTest、TravelPlanStorageTest 含重开、旧版、备份及切换冲突。Room 57→58 新增 21 张表，仅旧 trip 增列，建表及索引与 58.json 一致 |
| P1 | PassCosts 在有效乘次上按人抵扣预估，补差按乘车日投影一次。保留已用、已付和真实承诺。候选不占用唯一乘次。/tmp/RbParent.java 仅把主代理样例的切换调用换到新三方合并入口，/tmp/rb-parent.log 得到 1600、600、2600、2000。TravelRevisionTest 核对候选和有效券同存、过期后换券，TravelPlanTest 核对承诺与差价 |
| P2 | BranchMerge 区分共同稿、当前和目标。按天、站点、顺序、路段、费用及半日范围合并，冲突必须选择。切换继续在原事务中保存前稿、选择与撤销。/tmp/rb-parent.log 保持 new 和 30，TravelRevisionTest 与 TravelPlanTest 检查保存后重新读库、撤销、双向改名、金额和移动冲突 |
| 退出成员 | 旧预订、票面、受益人与指定付款保留原成员并标出退出，可取消勾选。TravelPlanFlowTest 先保存两人票再移出一人，备注修改后仍保留两人和原价，编辑两人两段的第 4 张 PDF 指向，其余三张不变。实机另保存关联交通 IC 账户及逐人 Pass，未创建乘车扣款 |

### 回修复测

- 与首轮命令一致，JVM 34 项通过，:app:compileDebugAndroidTestKotlin 通过，见 /tmp/rb-jvm-final.log。/tmp/rb-storage.log 共 31 项仪器通过，涵盖 TravelRevisionTest、TravelPlanStorageTest、TravelUpgradeTest、TravelLibraryTest、CommandPlanningExecutionTest、ActivityManagementStorageTest、BackupRoundTripTest 和 BookLifecycleStorageTest。适配过期与候选乘次交替后的唯一约束。现有旅行资源两语言各 116 个键。/tmp/rb-contract.log 为隔离契约。
- /tmp/rb-narrow.log 在 900×2340、450、1.3、language=ja、looks=all visual=true 下通过 4 项，包括 TravelPlanFlowTest、TravelPlanStorageTest、TravelRevisionTest。72 张原图在 /tmp/rb-narrow。已查看与原稿并排的 /tmp/rb-narrow-{rail-plan,orders,rail,wallet,meal,leg}.jpg，以及 /tmp/rb-narrow-proof.jpg 的三主题表单和 PDF 渲染。窄屏日期时间上下排列，票卡两列，长名称换行，整张票可向下滚动。
- 测试期间 /tmp/rb-fields.log、/tmp/rb-final-ja.log 和 /tmp/rb-wide.log 有模拟器离线或进程退出，均不计入通过。/tmp/rb-n1.log 发现键盘遮挡错误信息，修正错误定位并保留自动化可见性断言。旧截图中打开瞬间的 PDF 空白已改为等页码出现才截屏。
- 最终 S24 尺寸采用 -gpu host -no-snapshot 冷启动，再按 1080×2340、450、1.0、looks=all visual=true 跑 TravelPlanFlowTest，/tmp/rb-s24-cold.log 通过。最新 151 张原图在 /tmp/rb-wide。已逐页查看 /tmp/rb-wide-{rail-plan,orders,rail,wallet,meal,leg}.jpg，每张按杂志、手账、小物分行，左侧原稿取自 /tmp/rvb/design，右侧依次为中文、日文。另见 /tmp/rb-wide-proof.jpg 六套列车原件。未生成装饰性条码，不以支付按钮代替后批账务，票据直接进入原件。仅重跑了受改动影响的 UI 路径，综合仪器结果采用前述分开通过的轮次。
- 首审 ReviewProbeTest 原样重跑，/tmp/rb-probe.xml 和 /tmp/rb-probe-compiled.log。JR 排在两站之前，取消后 LeTAO 与原始营业、停留仍在，重新连接后不再报重接，12:00 未知时长后抵达未知。外围 Gradle 源目录注入未找到测试，改将探针临时放入单测源集后移出。/tmp/rb-jvm-clean.log 已在移出后再跑原 34 项通过。只使用隔离合成数据。模拟器已恢复 1170×2532、480、1.0 并关闭，/tmp/rb-reset.txt 与 /tmp/rb-close.json。
- 本轮未单独操作实体设备、TalkBack、所有交通方式及安装组合。已退出者的旧票、订单重开保留、多人票面修改和分摊均经由真实表单读取，未穷举每一种自定义付款重分配。地图应用外跳及断网重启沿用首轮证据，本轮追加恢复后链接走实际筛选与设施 URL 构造。线上工作台、网关、OAuth、外部平台与收费能力均未调用。未修改主计划和历史首审。待独立复审。

## 第二轮回修

- 已核对复审原探针、P3、晴雨连续保存和冲突、住宿及报错实机图。R1 原实现未记录工作稿所属方案，导致首份与祖先相同时切换不生效，切走时又全量覆盖。现按范围登记另存的生效方案，未归属的变化走共同稿合并，切换分支仅归档本分支修改。半日范围合并新旧成员，手填路段比较有向端点。R2 在界面解析类型与地点，S1–S5 修复折叠错误、设施修订、核对差异、乘客集合与移回日期。正在补非交通主卡和真实操作验证。
- R1、S1 实际界面与 S2 恢复验证在 /tmp/rr-branch3.log，共 4 项通过。/tmp/rr-roundtrip.jpg 是两组切回时的对照、确认和实际结果。晴天保存后移出 LeTAO 再存雨天，和保存公园后在另一方案中移出公园再新建美术馆，均反复切换两次，关闭 Room、销毁视图模型、重新打开后再切，核对各份内容及撤销。另测选中站点、上午、多日和整趟，断言每次所选范围及结果。/tmp/rr-fields.jpg 查看 8:30 的格式提示以及集合、取消、尾款填 28:30，折起再核对时自动展开定位。设施链接试验包含改营业时间与电话、再迁址、备份恢复至新库和实际地图 URL 构造。
- R2 复审中冲突文本直接来自对象和编号，现由 BranchChoices 按字段本地化渲染并把选择实时送入对照，确认页读同一合并结果。R3 住宿与预约在订单详情及票夹共用主卡，沿用仓库 canal、stamp 原稿及餐具图形，三主题分别使用大幅照片、斜贴画与橙色票套。窄屏复核时发现编号在状态间折成三行，已移入订单资料行，并把餐厅、门票的付款区移到资料下方。
- 320dp 900×2340、450、1.3、language=ja、looks=all visual=true 复测见 /tmp/rr-n320.log 及 /tmp/rr-n320 的 36 张。已查看 /tmp/rr-n320-{hotel,sushi,gate}.jpg 原稿并排、/tmp/rr-n320-wallet.jpg（酒店、餐厅、门票分别排在首位，另有其他预约）、/tmp/rr-n320-choice.jpg。餐厅与门票原稿由 /tmp/rr-ref 中的设计副本指定原稿内已有的 sushi、gate 参数离屏渲染，未修改仓库原稿。
- 384dp 中日文三主题的最新细节见 /tmp/rr-s24.log、/tmp/rr-s24（72 张）。逐页并排查看 /tmp/rr-s24-{hotel,sushi,gate}.jpg，左原稿、中中文、右日文，另有 /tmp/rr-s24-wallet-{zh,ja}.jpg 和 /tmp/rr-s24-conf-{zh,ja}.jpg。订单显示札幌グランドホテル、02/08–02/11、3 晚、2 人及房型早餐，总价 ¥45,000、已付声明 ¥10,000、到店应付 ¥35,000。餐厅和门票按原稿先显示预订详情，再显示报价。切换选择实测 09:10/10:30、45/70 分、车站和水族馆名称地址、公园修改与移出、两套顺序、5 分骑行和电车、JPY 500/800。核对再应用后读库断言为水族馆、电车和 800。
- S3 的空尾缀来自对空标题或摘要固定拼接分隔符，已改为有值才显示，另逐项比较锁定、缓冲、停止入场、跳过和 PDF 页码。S4 班次判断按成员集合比较。S5 已取消预约恢复自由站时以原稿日期确定范围，勾选移回才从 D4 返回 D3。/tmp/rr-probe.log、/tmp/rr-probe.xml 是 9 项 TravelPlanTest 与复审 RecheckTest 临时探针同轮结果，保留 R1b 无生效指针的纯合并输入，用真实界面与存储测试判断有生效方案的行为。原探针已移出源码。
- 旧命令和云端办理没有增量字段或新增权限，前一轮交接说明仍适用。node docs/mcp-implementation-handoff-package/contract-test.mjs 的 21 项隔离契约通过 /tmp/rr-contract.log，35 个清单文件摘要一致。/tmp/rr-branch1.log 曾因夹具把测试库文件与附件清理目录放在一起导致重开失败，已分离目录并实际重开。/tmp/rr-final.log 合并运行退出 143，未计入通过。
- /tmp/rr-flow.log 通过 TravelPlanFlowTest 的 looks=all visual=true 中日文三主题，151 张在 /tmp/rr-flow，另见 /tmp/rr-flow-regression.jpg。/tmp/rr-verify.log 7 项通过，含重新初始化应用界面与本机数据库、原复审 RecheckSeed#branches、#misc、TravelPlanStorageTest、TravelRevisionTest、TravelPlanFlowTest 杂志中文版。已移走临时复审探针。/tmp/rr-recheck.log 保存独立复审原探针的 F1–F3 输出，首次切回、雨天内替换、上午替换均正确，晴、雨分别保留公园与美术馆，下午寿司未动。G4 原探针改营业后 link 保留，G5 出发代次为 2，3 月 1 日当地零点。
- /tmp/rr-locked.jpg 已查看锁定 JR 的回归。比较、确认和结果三处均见 800 → 2800、两条手填边与 LeTAO，反向仍是 800，真实订单不动。/tmp/rr-delta.jpg 是只改锁定、只改缓冲、只改停止入场、只改第 4 张票面 PDF 从 2 到 1 的四次预览。上述操作由 TravelRecheckFlowTest 与 TravelPlanFlowTest 的真实 Compose 控件完成。重开指测试内关闭 Room、销毁之前的 AppViewModel 再从生活进入，没有杀进程。
- /tmp/rr-parent.log 为原 BAlternativesCheck.java。P1 四组仍为 1600、600、2600、2000，P2 为 new 和 30。最后两行没有建立生效分支，直接把 C、B、B 传入纯三方合并，结果仍是 C。该调用表达未归属的单边修改。应用通过 saveVersion 持久化生效关系，mergePreview 据此区分切换与三方合并，P3 以实际保存、原探针和上述重开结果核对。未给无分支身份的合并函数添加默认丢弃本机改动的规则。
- 收尾补验重复折起同一错误字段和空半日边界，/tmp/rr-roundtrip.log 4 项通过，/tmp/rr-roundtrip 13 张。/tmp/rr-clean.log 为移走临时探针后的 TravelPlanTest 9 项及仪器代码编译。git diff --check 通过，模拟器恢复 1170×2532、480、1.0，并关闭，见 /tmp/rr-reset.txt、/tmp/rr-close.json。仍未用实体机、TalkBack、加密 PDF 或穷举各外部服务安装组合。本轮未改变服务协议、发布或提交。历史审查和主计划由对应负责人维护，待独立复审。

### 第三轮复审修复

- 依据第二次复审 R1。工作稿另存、从历史稿另存两种来源在创建时区分，撤销后仍保留。每份已启用的方案在既有内容库维护一份启用快照，切走只回写启用后的范围内编辑。选区记录替换站点及归属，独立选区不互相覆盖。重叠确认、未归属差异选择和切换前对照使用同一生效范围。保留预订、票、到访、已付及范围外安排。Room 仍为 58，无协议新增。
- /tmp/r3-verify.log 为串行 :app:connectedDebugAndroidTest，TravelRevisionTest、TravelPlanStorageTest 和复审原 R2Probe 共 7 项通过。/tmp/r3-verify-results.log 已核对 cases、small 和 fuzz 的实际输出。25 个种子分别跑全天和上午，FUZZ ok=360 bad=0，无异常、下午误改或撤销偏差。Q5 保留两笔 BOOKED、待付 1000、已付声明 500，Q6 撤销及再编辑保留“改2”，Q9 上午和下午独立生效，Q11 选本机 WALK30、选方案 TRAM10。首轮 /tmp/r3-probe.log 曾暴露外部稿启用再撤销后漏报冲突，已修正并在 branches 回归。
- /tmp/r3-jvm3.log 为 :app:testDebugUnitTest --tests '*TravelPlanTest' :app:compileDebugAndroidTestKotlin，9 项通过。/tmp/r3-parent.log 重跑原 BAlternativesCheck.java，P2 为 new、30、无冲突。最后两行无归属信息的纯三方合并保留 C，用户从方案入口选择 B 的结果由下列 Room 和界面实测覆盖。

| 场景 | 操作与实证 |
|---|---|
| a | D3 雨天另存整趟慢游，切晴天后 LeTAO 10:43 和合计 2800 恢复，慢游仍为 800。锁定 JR 和待付 800 不变。见 a-trip、Q1 |
| b | 上午美术馆切单日公园，上午原稿仍是美术馆，14:00 八音盒堂保留。见 b-am、Q1b |
| c | Q1c 按晴、整趟乙、雨、整趟甲、雨、整趟乙、晴切换，中间站依次仅有公园、水族馆、美术馆、公园、美术馆、水族馆、公园 |
| d | Q10 多日雨另存 D4 单日后切多日晴，D3 公园和 D4 滑雪均恢复 |
| e | 运河选区移出后选中八音盒堂，默认替换原选区，仅室内生效。切室外恢复运河。见 e-selected、Q2、Q2b。另用 /tmp/r3-visual-probe.kt 在三主题中日文显式选独立选区，确认两个生效标记，见 /tmp/r3-check.log、/tmp/r3-family.jpg |
| f | Q8 按日恢复后生效为空，出现 scope 选择，采用晴天回到公园，往返后存档仍为公园。restoredDayAndCrossDayOwnership 还覆盖明确保留本机、双边标题保留但采用原稿时长，vouchersAndConflicts 验证未选择前不能预览 |
| g | Q3 移回后晴天为 D3，雨天存档及切回均为 D4。Q3b 跳过移回后公园留在 D4，晴天存档仍在 D3。Room 撤销核对整个计划和生效标记 |

- a、b、e 由 savedAlternativesRoundTrip 经普通 UI 各来回两次，每轮查库核对两份原稿、工作稿、价格和生效标记。销毁 ViewModel 并关库重开后再切、撤销、查库。/tmp/r3-round.log、/tmp/r3-round.jpg、/tmp/r3-reopen.jpg 为首次通过的对照、确认和结果，未模拟系统强杀。
- 杂志票夹去掉付款区重复 01。预订信息按当地月日、时间和独立时区行显示，跨年保留年份。updateHours 删除未使用的媒体查询及映射。隔离包后缀 .b3r4789travelqa，仅合成资料。/tmp/r3-s24.log 遇 device offline，未计通过。重新启动、绑定后 looks=all visual=true，1080×2340 / 450 / 1.0 三主题中日文 /tmp/r3-looks.log，84 张在 /tmp/r3-looks，已看 /tmp/r3-scope.jpg 和 /tmp/r3-orders.jpg。900×2340 / 450 / 1.3 三主题日文 /tmp/r3-narrow.log，45 张在 /tmp/r3-narrow，已看 /tmp/r3-narrow.jpg。窄屏长标签换行，时区与时间数值分列，底部操作可达。
- 工作台与旧命令不读写本地启用快照，无出站内容、授权或协议改动。node docs/mcp-implementation-handoff-package/contract-test.mjs 隔离契约 21 项通过，见 /tmp/r3-contract.log，交接包 35 项摘要一致。未调用线上网关。
- 收尾移走两份临时探针后 /tmp/r3-clean.log 重新通过 JVM 与仪器代码编译。/tmp/r3-final.log 中长流程关闭多层抽屉时发现两个 node-edit，已改为逐层执行关闭语义动作并断言每次少一层。最终 :app:connectedDebugAndroidTest 指定 TravelRecheckFlowTest、looks=all、visual=true，/tmp/r3-accepted.log 两项通过。/tmp/r3-accepted 共 115 张，/tmp/r3-accepted.jpg 已逐列核对 a、b、e 切换与重开后对照、确认、结果。模拟器已恢复 1170×2532、480、1.0 并关闭，见 /tmp/r3-final-reset.txt 和 /tmp/r3-final-close.json。git diff --check 通过。
- 待独立复审。a、b、e 的重复往返为杂志中文，三主题中日文另验归属选项、差异选择、重叠确认和订单。未穷举所有跨日组合、系统强杀或外部应用安装矩阵。此次未改地图与云端，外跳实测范围沿用前文。

### 第四轮复审修复

依据第三次复审。PlanScope 使用已持久化的 trip_part 日期、节点身份和顺序，按前后仍在的站点识别替换区段。创建、另存、重叠检查、预览和切走归档共用这一范围。选区改日按保存的日期切换，普通按日恢复仍可选择是否移回。撤销时重建重新生效方案的启用快照。Room 仍为 58，备份容器与对外协议未变。

| 项目 | 核实结果 |
|---|---|
| N1 | 真实多选运河与 LeTAO，再移出 LeTAO、添加水族馆并改选运河与水族馆。晴天 2800、步行 6 和 5 分钟，雨天 800、两段撤下，各自只出现对应的一站。P3、P3b、P4 另验部分交集、加选、上午和当天互切 |
| N2 | 八音盒堂 D3 和 D4 另存，切回对应日期，生效数始终为 1，估算 2800，步行分别为 6+5 和 6。P2 两种 bring 值均回 D3，U2 单日跨日切换也只保留一个生效标记 |
| N3 | P1、P1b、P1c 与选区、上午、当天的持久化回归对照。站点顺序包含相对固定午餐的位置。首次长按拖到末尾时占位撑高列表导致落错，改为绘制插入标记。实拖已启用方案里的公园到 12:00 固定寿司之后，饭前、饭后再切回各自位置 |
| N4 | U1 撤销与直接切回两条路径删除咖啡后，雨天存档和工作稿都无咖啡。mixed 含原 seed 6。selectedOrderAndUndoSurviveBackup 对 N3、N4 各往返两次，再关库并从完整备份恢复后重切，核对顺序和唯一生效标记 |
| P5、P6、P7、P9 | 下午温泉出现 scope 选择。按日恢复前把咖啡保存至雨天。旧稿的 minutes 冲突与 scope 差异分别选择，采用旧稿后运河 30 分钟、无水族馆，晴天保留 60 分钟及水族馆。早晚独立选区各自切换和撤销 |
| 上轮回归 | /tmp/b4-parent.log 的 P2 单边修改仍为 new 和 30，原纯三方函数没有生效指针时保留 C。P3 同组由真实保存流程核实。R2 的 a–g、Q5、Q6、Q9 和 Q11 仍符合预期。Q8 恢复后选晴仍为公园，按 P6 雨天原稿保留恢复前编辑的水族馆 |

- /tmp/b4-verify.log 串行仪器 12 项通过。/tmp/b4-verify-R4P.log 逐项核对 picks、undoBack、mixed 共 30 组 4425/4425，/tmp/b4-verify-R2P.log 核对 cases、small、fuzz 全天与上午 50 组 360/360，均无探针异常。核对了费用和节点，未只看 Gradle。原始探针、专项 UI 和拖动夹具在 /tmp/b4-probes，未纳入仓库。保留针对性的 TravelRevisionTest、TravelPlanStorageTest 和 TravelRecheckFlowTest 回归。
- 本轮仅合成资料、隔离包后缀 .b4q87216travelqa，UI 均指定 looks=all visual=true，窄屏附加 language=ja。N1、N2 经生活 → 行程，多选、另存、切换、对照、确认、查库，杂志中文各往返两次，关库重开后再切，三主题中日文另核对一次。/tmp/b4-s24-ui.txt 逐次核对工作稿、两份存档、标记、金额、日期、有效边和锁定 JR。/tmp/b4-first.jpg、/tmp/b4-saved.jpg、/tmp/b4-s24.jpg 为 1080×2340 / 450 / 1.0 实拍对照。/tmp/b4-s24.log 的 N1、N2 通过，原拖动项失败，修正后 /tmp/b4-verify 中 36 张，见 /tmp/b4-order.jpg。
- 900×2340 / 450 / 1.3 三主题日文，首次滚动未找到未组合的站点或日期，改为滚动至对应索引及使用语义点击。/tmp/b4-narrow-final.log 通过，30 张见 /tmp/b4-narrow-final，/tmp/b4-narrow-drag.log 通过 3 项含 18 张拖动图。已查看 /tmp/b4-narrow.jpg 与 /tmp/b4-narrow-drag.jpg，键盘展开时表单下部需滚动。两种尺寸未用实体设备，关库重开不等同系统强杀。
- node docs/mcp-implementation-handoff-package/contract-test.mjs 的 21 项隔离契约通过，/tmp/b4-contract.log，35 项摘要一致。本次不改变云端工作台、旧命令或授权，未连接线上网关。
- 移除临时探针后，/tmp/b4-clean.log 的 :app:testDebugUnitTest --tests '*TravelPlanTest' 与 :app:compileDebugAndroidTestKotlin 成功，JVM 9 项。/tmp/b4-final.log 在 S24 基准运行 :app:connectedDebugAndroidTest，指定 TravelPlanStorageTest、TravelRevisionTest、TravelRecheckFlowTest 共 7 项全通过，/tmp/b4-final 有 115 张，已复看 /tmp/b4-final.jpg。模拟器恢复 1170×2532 / 480 / 1.0 后关闭，见 /tmp/b4-final-reset.txt、/tmp/b4-final-close.json。新增文件尾部空行已清理。待独立复审，未重复外部地图安装矩阵。

### 第五轮复审修复

- M1 用站点身份判定成员。历史空隙只提示候选，不能单独据此移出新站。切换预览计算本轮切入和切出范围，确认时沿用同一份范围归档。实际换站可归入正在编辑的选区，独立站点和其他组的编号不会写进当前成员。整日、半日切换继续核对未归属差异。
- M2 复用已有快照的节点顺序保留最近实际邻站，切出时不把无关站点的字段、费用写回原稿。合并参考切出站位、两侧存活邻站和锁点，仅在空隙内用时刻辅助定位。手动顺序优先，未全局重排。Room 仍为 58。
- /tmp/b5-s24.log 通过 B5Ui 和 TravelRevisionTest。杂志中文 1080×2340 / 450 / 1.0，在生活 → 行程真实多选、另存、移出温泉，新增玻璃馆和夜景。相邻早间与午饭方案由正式保存函数预置，每组从界面来回两次，销毁 ViewModel、关库重开后再往返。/tmp/b5-s24-ui.txt 逐次查库核对预览、确认、工作稿、生效标记和存档。/tmp/b5-s24.jpg 是实拍对照，原图在 /tmp/b5-s24。夜景始终在两种第三站之后，不进入两份选区的原稿。D4 二条市场 → 公园或美术馆 → 拉面，拉面不受早间切换影响，估算与路段随之恢复到 700 / 8 分钟、1200 / 12 分钟。首次取图遇 device offline，另一次同跑的新增回归发现成员混入，均未计为最终通过。
- /tmp/b5-all.log 10 项串行仪器测试通过。/tmp/b5-all-R5Probe-near.txt 覆盖末尾、中间、换向、固定寿司、先加站再另存、改日后原日另加站、撤销及两组相邻选区。S5 切当天出现 scope，探针主动采用原稿才会移出咖啡。/tmp/b5-all-R5Probe-trace.txt 26 次全部正确。原 R2 和 R4 输出与第四轮核对结果一致，含 N1–N4、P5–P7、P9，全天和上午 360 项、混合范围 4425 项均零差异。/tmp/b5-parent.log 的 P2 保持 new 和 30。
- 隔离副本复现上轮归属、归档和顺序逻辑，/tmp/b5-baseline.log 与 /tmp/b5-old.txt 的 240 对、14 错、9 次丢站与原复审吻合。九次丢站均为旧选区空隙与实际切走归属不一致。其余五次分别涉及跨日邻站（种子 2）、部分换站与重排相叠（11）、前后锚点变化（25）、邻站被替换（49）、手工移至午饭后且末尾另有一站（50）。/tmp/b5-regression.txt 已逐项匹配原 14 条失败路径。
- 原 R5Probe.kt 未改动，60 组种子和 480 次选择保留。/tmp/b5-all-R5Probe-round.txt 自然执行 251 次同组往返，零错零丢站。种子 43 保留 r12、46 保留 r9 后随机候选改变，第 43 组第 5 步、第 46 组第 6、7 步变为非同组切换（步号从 0 起）。另以 /tmp/b5-probes/B5Replay.kt 按旧日志逐步选择同一份目标并断言切出身份，/tmp/b5-all-replay.txt 的 254 条同组往返全部正确，无丢站，种子、步骤和方向与旧记录一一对应。临时探针均在 /tmp/b5-probes，入库只增加一条相邻独立选区及其旁边新增站点的回归。
- 工作台、交接、备份容器与旧命令接口未变，未连接线上服务。node docs/mcp-implementation-handoff-package/contract-test.mjs 21 项隔离契约通过，见 /tmp/b5-contract.log，35 项清单摘要匹配。
- M1、M2 在 900×2340 / 450 / 1.3 三主题日文分别往返，/tmp/b5-narrow.log 通过，24 张在 /tmp/b5-narrow，已查看 /tmp/b5-narrow.jpg。移出临时探针后，/tmp/b5-clean.log 的 :app:testDebugUnitTest --tests '*TravelPlanTest' 与 :app:compileDebugAndroidTestKotlin 通过，JVM 9 项。/tmp/b5-final.log 在 S24 基准的 :app:connectedDebugAndroidTest 指定 TravelRevisionTest、TravelPlanStorageTest、TravelRecheckFlowTest 共 8 项全部通过。UI 均传 looks=all visual=true，正式三主题中日文 115 张在 /tmp/b5-final，已复看 /tmp/b5-final.jpg。
- 全程串行，合成隔离包后缀 .b5q92874travelqa，旧逻辑对照使用 .b5ref92874travelqa。/tmp/b5-initial1.txt 与 /tmp/b5-final-reset.txt 一致，已恢复 1170×2532 / 480 / 1.0 并关闭模拟器，未改手写笔设置。git diff --check 以及 54 个新增文件的 git diff --no-index --check 通过。待独立复审。未验证实体机、TalkBack、系统强杀、整趟改期后的所有分支组合，未重复地图外跳。

### 第六轮复审修复

- O1 合并时按当前布局检查左右邻站。已交叉的旧边界不再固定插入位置。把切出站位作为候选，沿时刻冲突的一侧找相容空位，遇到明确手工倒序、相容时刻或系统边界就停止。只定位待插入站，不改锁点或其他站的相对顺序。同一站变更时刻也重新核对位置。
- O2 选区上次实际布局中保留的非成员不因当天或半日方案保存而转为可移出成员。T4 两次都是运河、美术馆、咖啡、寿司，T4b 两次都是运河、美术馆、拉面、温泉。T5 同一空隙有两个新增站而未明确哪个替换原站时仍保留两站，符合复审注明的取舍。
- /tmp/b6-validated.log 串行仪器 6 项通过。/tmp/b6-validated-R6Probe-near.txt 已核对 T1、T1b、T2、T2b、T2c、T3、T4、T4b 和 T5。/tmp/b6-validated-R6Probe-fuzz.txt 保留原 80 组输入，632 次切换，inversion=0，lost=0。额外日志副本只增加五条输出，首次遇 device offline，未计通过。/tmp/b6-validated-B6Trace-fuzz.txt 中 seed 5、41 的 15 点站均在 16 点前。25 的 15 点站在 14 点后。70 的 12 点在 14 点前。71 的 15 点在 13 点后。R5 near 与上轮输出一致，round 251 次、B5Replay 原 254 次往返均零错零丢站，见 /tmp/b6-validated-{R5Probe-near,R5Probe-round,B5Replay-round}.txt。原三份文件均做字节比对，临时夹具在 /tmp/b6-probes。
- 仅本地选区与顺序，Room 58、备份格式、旧命令和工作台不变。node docs/mcp-implementation-handoff-package/contract-test.mjs 21 项隔离契约通过，见 /tmp/b6-contract.log，交接包 35 项摘要匹配。未连接线上网关。
- /tmp/b6-s24.log 通过两条 O1 真实操作，独立测试包后缀 .b6q21398travelqa，合成数据，-gpu host，1080×2340 / 450 / 1.0，looks=all visual=true。按复审用正式保存函数准备方案，经生活 → 行程，实际添加拉面、移出寿司，以及长按拖动商店街。杂志中文各来回两次，关闭数据库和 ViewModel 后重开再各往返一次。三主题中日文共核对 32 次切换，预览与确认后工作稿逐次相等，核对生效标记、存档与有效接驳。完整查库见 /tmp/b6-s24-ui.txt，原图 66 张在 /tmp/b6-s24，目视 /tmp/b6-s24.jpg 和 /tmp/b6-looks.jpg。
- 玻璃日为运河 → 12:00 拉面 → 15:00 玻璃馆，旧寿司路段不生效。公园日恢复 7 分钟运河到公园。拖动后两份均为二条市场 → 商店街 → 12:00 海鲜丼 → 15:00 水族馆或温泉，有效接驳分别为 12 或 8 分钟。存档保留选中站与原稿背景，实际邻站顺序单独保存在最近布局，未将另一方案的非成员内容写进原稿。
- 入库增加局部定位单测、扩展相邻选区 Room 回归。/tmp/b6-clean.log 的 :app:testDebugUnitTest --tests '*TravelPlanTest' 与 :app:compileDebugAndroidTestKotlin 成功，JVM 10 项。/tmp/b6-final.log 为移出临时夹具后的 :app:connectedDebugAndroidTest，TravelRevisionTest、TravelPlanStorageTest、TravelRecheckFlowTest 默认参数 8 项通过。原始探针、仅加日志副本和专项界面夹具在 /tmp/b6-probes。git diff --check 与 54 个新增文件的 git diff --no-index --check 通过。
- 已还原并关闭模拟器。/tmp/b6-initial1.txt 和 /tmp/b6-final-reset.txt 一致，1170×2532 / 480 / 1.0，手写笔和其他无关设置未改。待独立复审。本轮只改共用逻辑，没有改布局，未重复窄屏、实体机、TalkBack、系统强杀、整趟改期及地图外跳。

### 第七轮复审修复

- Q1 分开保存实际启用布局与已归属的合并基线。切走时只按启用后、范围内的修改更新分支和基线，切换只把实际生效的差异应用到基线。切到同日独立选区也沿用这份基线。保留的新增、移除、替换、字段、路段与报价不因往返自动归入目标方案。撤销在同一事务恢复基线与工作稿。
- Q2 旧左右邻站交叉且没有剩余空位时，后续站紧跟前站。Q3 在另存时记录选区与较大范围间实际替换的站，不再用切换时的空隙推断后来加的站。复用现有 BASE 和有序内容存储，Room 仍为 58。
- R7 的 K1–K6、A2/A3、B2/B3 与 R5、R6 的 near 已核对。补了路段、价格、备注、时长、另存全天、采用原稿再撤销的 Room 回归，以及无时刻站组定位单测。工作稿和合并基线在同一修订里读出。工作台协议和交接文件无变更，/tmp/b7-contract.log 的 21 项离线契约和 35 个清单摘要通过，没有连接线上服务。
- /tmp/b7-checked.log 在隔离包 .b7q84623travelqa 跑 :app:connectedDebugAndroidTest，R7Probe 的 keep、more、near 及 B7Audit 的 mixKeep、mixOriginal 共 5 项通过。/tmp/b7-checked-R7Probe-{keep,more,near}.txt 中换午餐、加夜景、换早餐、保留后在全天另加站、寿司 90 分钟“订靠窗”均可保留。K6 经另一选区仍提示，B2/B3 为市场 → 商店 → 海鲜 → 水族馆 → 甜品，A2/A3 转入室内时只移出公园，保留咖啡。A7 与 T5 对应，温室归属不明时仍保留。
- /tmp/b7-checked-B7Audit-{mixKeep,mixOriginal}.txt 各为原 100 组、同样的随机选择和编辑。只将比较移至写入前，改对照完整 Itinerary，并补充移出审计。保留 1285 次、原稿 1290 次，重复切换差异、时刻倒置、其他站换序、锁点变化、实际预览不符、异常均 0。随机选择受保留后的候选集影响，切换次数会变化。两组分别有 309 和 119 次需要选择。跨范围往返后整天不同（BACK 含有选择）分别 19 和 55 次。局部切换不会复原范围外的安排，例如 seed 79 切回 P1 不会恢复 M10 的早间站。
- /tmp/b7-removed.csv 逐条核对 LOST，按站点身份、方案范围及实际存档查找，排除历史版本及方案的背景站。保留组 14 次 22 个站次均在其他适用方案。采用原稿组 66 次 85 个站次中 23 个在其他适用方案，另 62 个有显式冲突选择且改选保留时仍在。示例 seed 79 的 n11 存在 M10 的实际上午范围，切回可恢复。初次排查有一例来自只看初始上午成员。中间试跑 /tmp/b7-verify.log 在第 37 组收到终止信号，未计为通过。
- /tmp/b7-legacy.log 的 9 项均通过。R7 原件未改，/tmp/b7-legacy-R7Probe-mixKeep.txt 为 1285 次、REPEAT 0。原探针在写入后重新载入已经变化的启用布局，37 次 PREVIEW 标记不作为预览依据，提交前的完整对照见上。/tmp/b7-legacy-R4Probe-{picks,undoBack}.txt、R5Probe-{near,round} 和 R6Probe-{near,fuzz} 与旧验证输出逐字节一致。R4 覆盖跨日、部分换站、历史稿冲突和撤销，锁定预约、到访、待付 1000 和已付声明 500 保留。R5 自然往返 251 次无错无丢站。R6 632 次零倒置零丢站。
- /tmp/b7-legacy-B5Replay-round.txt 同样的 254 次指定往返逐条通过。另以 B7Delta 对照 37、53、59 的跨范围中间稿。37 发现共同稿里的旧日期可能让已移到另一天的站在目标缺站时被删除，现仅当有目标站时才从另一天带回。59 的原替换站已经删除，当前没有对应关系时不再移出邻站。修复后仅 53 的中间稿与旧日志不同，P4 选 c、f，保留后来出现且没有替换关系的 r9。见 /tmp/b7-legacy-B7Delta-round.txt。
- /tmp/b7-looks.log 在 S24 Ultra 1080×2340 / 450 / 1.0 传 looks=all visual=true，三主题中日文 33 次切换。通过正式保存函数准备方案，从生活页进入行程，用界面新增夜景、选保留、确认重叠、预览并应用。杂志中文两轮往返，销毁 ViewModel、关库重开后再往返。改选原稿时确认页明确移出夜景，应用后只余三站。再新增夜景，先切水族馆不提示，后切晴天必须选择，保留后仍有夜景。核对结果、预览、生效标记与三份原稿，原稿未混入夜景。见 /tmp/b7-looks-B7Ui-keepAndReopen.txt。已查看 59 张截图，原图在 /tmp/b7-looks，拼图 /tmp/b7-s24.jpg、/tmp/b7-looks.jpg。首次启动过早绑定设备失败，重绑成功。早期 /tmp/b7-s24.log 取图服务冲突未计为通过，释放本次测试会话后重跑。
- /tmp/b7-probes 存放临时夹具和独立复审探针副本，原五份逐字节核对。移出后 /tmp/b7-clean.log 的 :app:testDebugUnitTest --tests '*TravelPlanTest' 与 :app:compileDebugAndroidTestKotlin 成功，JVM 10 项。两份 README、实现规格与 UI 对照已更新。
- /tmp/b7-final.log 为移出全部临时夹具后的 :app:connectedDebugAndroidTest。TravelRevisionTest、TravelPlanStorageTest、TravelRecheckFlowTest 默认参数 8 项全部通过。Gradle 串行。git diff --check 和 61 个未跟踪文件的 git diff --no-index --check 通过。未修改主计划或历次评审。
- 设备以 -gpu host 启动。/tmp/b7-initial1.txt 与 /tmp/b7-final-reset.txt、/tmp/b7-pkgs.txt 与 /tmp/b7-pkgs-end.txt 各自一致，恢复 1170×2532 / 480 / 1.0 并关闭模拟器，未改手写笔。未提交、推送、部署、发版或发送数据。本轮仅改共用逻辑，未重复窄屏、实体机、TalkBack、系统强杀、整趟改期和地图外跳。Q2、Q3 由探针验证，未重复界面手势。待独立复审。

### 第八轮复审修复

- R1 在同一内容库留存命名版、工作稿替换前、恢复前和出发版当时的归属快照。恢复整体或单日时，工作稿取历史内容，合并基线只取当时已归属的内容。无归属快照的旧版不推定整份已归属。邻站变化引起的路段自动启停不能把本机路段写入其他方案。
- R2 生效方案保留从存档日到工作日的对应表。切入按原日历或天序投影，切出仅逆向映射实际编辑。改期前先按旧范围保存分支编辑，再同步工作稿、合并基线、启用布局和有效范围。自由站及其手填路段、报价一起移动。锁定与已付不动，缩短超界的自由站退回待安排，原方案与历史版仍保留。改期后旧撤销不再适用，新切换可按对应表撤销。直接改期与关闭后重开共用这条路径。
- /tmp/b8-verify.log 串行 :app:connectedDebugAndroidTest 16 项通过。复审原件 /tmp/r8v/R8Probe.kt 的 back、moved、near 均在写入前核对预览，对照 /tmp/b8-verify-R8Probe-{back,moved,near}.txt。X1–X5、P11 恢复后保留时晴天为公园，室内为美术馆，夜景或寿司 90 分钟“订靠窗”始终保留。Y1、Y2 各从两份方案出发，顺延一天及跨月的 32 次切换无误提示、无重复、无缺站，64 次存档仍在原日。P13 改到三月后夜景保留，选原稿才移出。R5、R6 的 near 及 R7 的 keep、more 同跑。另含正式存储测试和定向跟踪。
- /tmp/b8-verify-B8Bounds-bounds.txt 以启用和关闭后重开两条路径依次顺延、跨月缩短、按日历延长、再次跨月平移，检查固定站与 700 已付声明未动、自由站路段 20 分钟、改后报价 600 回存到原日、尾站转待安排且存档完整、命名版原文不变。另测保持原日历往返两次。初次自建夹具漏计同日固定站，已修正预期。/tmp/b8-verify-B8Trace-adjacentSelectionsKeepUnassignedStops.txt 验证自动启停后恢复的 14 分钟路段与 350 报价往返均在，未写进目标分支。早期单测发现取消预约恢复时应取目标日期，已修复。
- /tmp/b8-looks.log 的 B8Ui 用 looks=all visual=true 在 1080×2340 / 450 / 1.0 执行三主题中日文 42 次切换。用正式保存函数准备两份方案，从生活进入。X 在行程新增夜景，选原稿，进入总览 → 行程版本 → 替换前，整趟恢复，再选保留。Y 在活动编辑中分别点选 2 月 9 日、13 日，开启“按天平移自由安排”确认改期，再在晴天、雨天详情开启按天序映射。杂志中文两条路径均在首次往返后再往返两次，销毁 ViewModel、关库重开后再往返，逐次检查预览、结果、生效指针、工作日期及原存档。/tmp/b8-looks-B8Ui-restoreAndShift.txt 为查库记录，已看 103 张图，原图 /tmp/b8-looks，拼图 /tmp/b8-x.jpg、/tmp/b8-y.jpg、/tmp/b8-themes-x.jpg、/tmp/b8-themes-y.jpg。
- /tmp/b8-narrow2.log 为三主题日文 900×2340 / 450 / 1.3 的同一路径共 15 次切换。已看 39 张图，原图 /tmp/b8-narrow，拼图 /tmp/b8-narrow-x.jpg、/tmp/b8-narrow-y.jpg。两次早期界面进程（ui1、narrow）收到 143 退出，不算通过，已确认无并行测试后分别重跑。临时探针在 /tmp/b8-probes，R8 原件字节相同。移出后 /tmp/b8-clean.log 的 :app:testDebugUnitTest --tests '*TravelPlanTest' 与 :app:compileDebugAndroidTestKotlin 通过，JVM 10 项。
- 更新两份 README、实现规格和 UI 对照。Room 仍为 58，沿用备份容器。日期映射属于旅行本地计划数据，旧活动写入仍走统一改期事务。工作台协议及交接材料无变更，/tmp/b8-contract.log 的 21 项隔离契约和 35 个清单摘要通过。未连接线上服务。
- /tmp/b8-final.log 为移出临时夹具后的 :app:connectedDebugAndroidTest，默认参数 TravelRevisionTest 4 项、TravelPlanStorageTest 3 项、TravelRecheckFlowTest 2 项全部通过，无跳过。Gradle 全程串行。仅本次新建的 .b8q91472travelqa 隔离包和合成数据。/tmp/b8-pkgs.txt 与 /tmp/b8-pkgs-end.txt、/tmp/b8-initial1.txt 与 /tmp/b8-final-reset.txt 各自一致，恢复 1170×2532 / 480 / 1.0 后关闭模拟器。未动手写笔。未提交、推送、部署或外传，未修改主计划或历史报告。
- 未测实体机、TalkBack、系统强杀、外部地图及线上工作台。关闭后重开、跨月、缩短、延长和再次平移在仓库层实测，未逐一重复界面。未重跑无关大矩阵。待独立复审。


## B 批验收结论

八轮修正和独立复核的记录按时间保留，上文各轮的待验证状态以[最后一次复审](travel-batch-b-recheck-8.md)为准。R1、R2 通过，允许进入 C 批。新增的两项非阻塞建议由原开发者跟进。模拟器已验证后台进程结束后重开。尚未验证实体机内存回收、TalkBack、网盘、加密 PDF、Yahoo 原生及未安装 Google Maps 时的网页回退。地图外跳与离线查看的实测范围见上，真实支付分配、内嵌地图和云端导入分别由 C、D、F 批承接。

### 第八次复审补验（N1、N2）

- N1 用原稿和当前行程中同天序的稳定日标识识别整趟平移。切换旧方案时默认按天序，手动关闭后按原日历核对。仅延长返程、改期时明确保留原日历均不开启。N2 恢复后继续使用已归属基线，只有从其他版本另存的补丁使用其共同稿。原回归把无额外修改时的误提示当作预期，现断言首次直接切到公园，撤销后另加午餐备注才要求选择，选保留时只保留备注。
- /tmp/b9-checked.log 为串行 :app:connectedDebugAndroidTest（looks=all visual=true），TravelRevisionTest 4 项、R9Probe#plain、原 R8Probe#back 和 near、B9Ui 共 8 项通过。/tmp/b9-checked-R9Probe-plain.txt 的选区和两份当天方案、命名和自动版均首次切到公园且无误提示。/tmp/b9-checked-R8Probe-{back,near}.txt 与上一轮原输出逐字节一致。手账中文在活动表单顺延一天后，两种组合分别不动默认开关往返两次，再手动关闭开关核对日历预览。三主题中日文共 18 次切换均落在 2 月 11 日，原稿仍在 2 月 10 日。逐次记录 /tmp/b9-checked-B9Ui-defaultShift.txt，已查看 /tmp/b9-ui 的 48 张截图，拼图 /tmp/b9-journal.jpg、/tmp/b9-looks.jpg。
- 首次运行中途 device offline，未计通过。重启后仅清理本次新建 .b9q26815travelqa 和测试包再复跑，合成数据。移出临时探针至 /tmp/b9-probes 后，/tmp/b9-clean.log 的 :app:testDebugUnitTest --tests '*TravelPlanTest'（10 项）及 :app:compileDebugAndroidTestKotlin 通过。/tmp/b9-initial1.txt 与 /tmp/b9-final-reset.txt、/tmp/b9-pkgs.txt 与 /tmp/b9-pkgs-end.txt 分别一致，已还原 1170×2532 / 480 / 1.0 并关闭模拟器。本次只影响本机默认选择与合并，未改存储、工作台或协议，未重复完整矩阵、窄屏、实体机及线上验证。

## 全局回修 · M2、N3、N5

基线 `cd73f76f`，保留 E 的回修和全局进度。证据目录 `/tmp/travel-b-m2.JzZZlCVg/`，本轮以工程测试 XML 和下述结果为准，早期离线片段未计候车，已在工程中纠正。

- **M2**　PlanVersions 在本地时段、起终点、附加锁点、固定班次、已到访和预约之间试排。先试有实据的方向、日期、地点都相符的路段。有可量化改进时不受其他缺段候选影响。没有实测改进且区域方案缺资料时，按已存城市键稳定分组，保留无区域站的位置。甲乙丙丁各停 20 分、原序步行各 10 分，即使接上锁定 12:00 午餐，仍建议甲丙乙丁，列甲→丙、丙→乙、乙→丁待查，保留午餐位置与时刻。VersionsUi、PlanHost 的建议和核对均不把缺段小计当作节省，仍走原预览事务及短期撤销。
- **时间与费用**　09:20 离开，手填 10 分到 09:30，300 日元。09:30 发车、09:36 抵达的合成班次含缓冲共候 10 分、乘 6 分，合计 16 分。默认保留前者，费用优先可见多用 6 分、晚抵 6 分、少 120 日元。换乘已在班次起止内，缓冲从发车前等待中扣除后只计一次。费用排序沿用预览的活动预算口径、分摊、实付及待核状态。可使用手填和已采纳的获准班表路段（当前本机岩宇覆盖有限）。TravelSearch 的 Google 步行矩阵仅作插入点会话对照，未引入优化排序或写库。
- **N3、N5**　PlanBoard、ServicePages、TodayPanel、OnlinePlace 从当日城市或已有地点城市取获准坐标，按地点版本展示保存的评分和署名。日落用当地时区，天气只读对应缓存，点开后仍需本人主动查询。PlanEditing 与 PlanHost 将当日菜单和底部多选接入同一选中集、批处理与返回，未保存的日设置先确认放弃。保留独立的分享和办理入口扩展位置。
- **衔接**　检查 TravelCommands 的 route.save / route.select、参考工作台 travel-plan.v1 及交接清单。只调整本地推算与展示，未改办理授权、上传、协议、Room 或备份格式。交接包 MANIFEST 的 72 项文件哈希一致。同步两个 README、travel-plan、implementation-spec、ui-implementation-map。

### 复现与验证

- 工程中单独加入 TravelOptimizationTest，先跑 `./gradlew --offline --max-workers=1 :app:testDebugUnitTest --tests '*TravelOptimizationTest'`，4 项均复现失败（baseline-gradle.xml）。修后同任务选 TravelOptimizationTest、TravelRouteCoverageTest、TravelPlanTest、JourneyTest，26/26 通过（unit/）。含反向、旧端点、异日、错过发车、缓冲、全团价与个人份额优先级。
- 全程串行，`-I /tmp/travel-b-m2.JzZZlCVg/isolated.gradle :app:connectedDebugAndroidTest`，通过 `-Pandroid.testInstrumentationRunnerArguments.class` 筛选。最终默认参数 TravelPlanStorageTest、TravelRevisionTest、TravelServicesTest#damagedForecastCache、TravelMapFlowTest#dayToolsAndOptimization 合计 10/10（final.xml）。包括关闭并重开磁盘 Room 后核对生效班次、票价、耗时、撤销整份计划与拒绝重放旧请求。另验备份与版本恢复。UI 用隔离内存库，穿过生活、旅行、行程，双选后核对处理对象，确认前未写，应用重开和撤销均比对原计划。
- TravelMapFlowTest#dayToolsAndOptimization 另以 `looks=all visual=true` 跑 384dp 三主题中日文（visual.xml、visual/），加 `language=ja narrow=true` 跑 320dp 日文 1.3（narrow.xml、narrow/）。实看 36 + 18 张，含日摘要、当日菜单、两站多选、区域建议、确认与价时差。TravelTestActivity 和弹层尺寸见两目录 windows.txt。视觉轮后仅将费用评分接到与预览相同的账务投影，默认仪器与 JVM 已复跑。
- 自动启动曾报 SIGSEGV，改用 `-gpu host -no-snapshot-save` 并绑定当前设备。只用全新隔离包 `.tripbm2jzzzlcvga49`，地图和计费渠道关闭。runner 卸载后 before.txt 与 after.txt 均 20 项且逐字相同。未改系统、权限和输入法。退出日志有 `stop: Not implemented`，自启进程退出码 0，面板已解绑，设备清单复核停机。无运行中 Gradle 任务。未测实体机、真实预报、在线路线或评分请求、真实外发和计费，未构建交付包。

## 全局复验回修 · S3、S4 与待安排架

2026-12-29，基线 `cd73f76f` 加共享工作区既有增量（含 F 的 R1、D 的 S1/S2），证据根目录 `/tmp/travel-b-s34.AljOolhn/`。

- **修前**　原 `TravelMapFlowTest.dayToolsAndOptimization` 在 320dp 日文大字小物主题点击第二站时超时（before.xml）。D 的同场用例中，待安排末尾「旅行收藏」逐字换行（before/probe.jpg）。只加列表定位和同城两站样例后，原界面显示两行多选工具条，原序有 10 分钟的路段、反向缺资料时只显示维持现状（before-scroll/probe.jpg）。
- **S3**　PlanVersions 区分没有可交换站、时刻不足、其他顺序缺少路段时间、部分候选可比较、已比较未改善、区域建议和可计量的改进。VersionsUi 显示相应结果。候选的空缺独立于原序与建议的完整度，不进入费用、候车、缓冲或时间差。TravelOptimizationTest 覆盖同城和未填区域、部分路段、反向已知、锁点、分组和优先采用已知改进。比较范围仍为本地试排，不声称全局最优。
- **S4**　PlanBoard 的单行工具条在窄屏或大字下采用带取消名称的关闭按钮、显示数量及完整可访问名称的编辑按钮和原 CloudStart。待安排架末尾按文字与箭头的固有宽度测量，保留 scheduled 别名根过滤及 pending 标签。TravelMapFlowTest 横滑到四个待安排收藏后的入口，进入旅行收藏再返回。按节点键滚到第二站，断言选中状态、三个操作同排且可点击，检查批处理两站，再滚回日标题优化。同步两个 README、产品和实现规格、UI 对照。
- **实测**　串行 `./gradlew --offline --max-workers=1`，仪器加临时 `-I /tmp/travel-b-s34.AljOolhn/isolated.gradle`，仅新包 `.tripbs34aljoolhn`。定向 JVM 20/20（target/）。`:app:connectedDebugAndroidTest` 按类及方法筛选，`looks=all visual=true`，TravelTestActivity 384dp 中日文三主题通过（wide.xml、wide/），加 `language=ja narrow=true` 后 320dp 日文 1.3 三主题通过（small.xml、small/）。已查看两组 48 + 24 张图及窗口记录。缺段提示清晰，费用优先改为候车后晚抵 6 分、少付 120 日元，分组后 12:00 预约不动。TravelPlanStorageTest 4/4，包括重开和撤销。
- **交汇**　D 的 retainedStopAndCorrectedListing 通过（narrow.xml，另含缩短日文提示前的窄屏全主题回归），旧站只出现一次。手账日文窄屏 TravelExchangeFlowTest 的 selectedScope 和 scheduleAfterMerge 2/2（scope.xml、scope/linked.jpg、scope/scope/）。真实多选带入两站，取消下午站后离线替身仅收到上午站。合并后已排收藏不重现，撤销后两张卡恢复。无协议字段或办理权限变化。交接清单 81/81，临时目录带示例运行 `node contract-test.mjs` 28/28（contract.log），生成工具定义与仓库一致。
- **收尾**　未使用隔离脚本的常规全组 `:app:testDebugUnitTest` 和 Debug 应用、仪器 Kotlin/Java 源码编译均成功（gradle.log、unit/）。451 项中 450 通过，CsvParserTest.localSampleStatistics 未指定本地样本，按原条件跳过。git diff --check 通过。设备面板自动启动遇到 SIGSEGV，以 `-gpu host -no-snapshot-save` 自启。修前滚动复现途中实例退出，runner 报设备丢失，重新绑定后重跑，不计中断轮。before.txt、restart.txt、after.txt 各 20 项逐字一致。退出日志含 `stop: Not implemented`，退出码 0，复查停机并解绑。未改系统设置、权限或其他应用，未用真实资料、真实工作台、外发、计费或真机。未提版、提交、推送或生成交付包。
