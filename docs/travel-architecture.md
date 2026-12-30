# 余量旅行计划 · 第二阶段架构与数据设计

2026-12-28 · 第二阶段修订稿，作为[第三阶段交互设计](../design/travel/README.md)的依据。第四阶段按[实施计划](plans/travel-implementation-plan.md)同步修订本机计量、发布与恢复边界。基线为 `71777b2` 加工作区中的[旅行计划功能规格](travel-plan.md)、[第一阶段技术可行性报告](travel-feasibility.md)及[产品规格](product-design.md)增补。需求冲突时以旅行规格为准。[首轮审查](travel-architecture-review.md)的逐项核实与变更见[修订记录](travel-architecture-revisions.md)。本文不改变当前实现、传输协议或服务开通状态。

**读法**　「现状」指从仓库核对到的行为。「约束」含已确认的产品选择。其余类型、表名、算法、接口、默认值均为建议，需经实现验证。价格、条款和区域覆盖沿用第一阶段的条件与出处，未登录供应商后台、调用计费服务、上传文件、构建或实测。末节集中列出尚不能签收的条件。

| 从什么问题开始 | 对应章节 |
|---|---|
| 谁负责，哪些旧路径要同时接入 | [1 模块与边界](#travel-1)、[2 数据约定](#travel-2)、[3 活动](#travel-3) |
| 如何保存地点、安排、票和钱 | [4 地点](#travel-4)、[5 计划](#travel-5)、[6 预订](#travel-6)、[7 费用](#travel-7) |
| 哪些数据能联网，如何处理系统状态 | [8 服务](#travel-8)、[9 端内交互](#travel-9) |
| 如何在文件、手机和工作台之间往返 | [10 附件与导入](#travel-10)、[11 旅行包与发布](#travel-11)、[12 云端办理](#travel-12) |
| 数据库升级、掉电、回退及验算 | [13 迁移与运维](#travel-13)、[14 场景与待决项](#travel-14) |

<a id="travel-1"></a>

## 1. 模块与现有架构

### 1.1 一份账本，一份工作计划，多种读法

现状是 Android 单应用。以下 Kotlin 相对路径均从 [com/yohaku/expensetracker](../android/app/src/main/java/com/yohaku/expensetracker/) 起算。[YohakuApplication.kt](../android/app/src/main/java/com/yohaku/expensetracker/YohakuApplication.kt) 组装 `LedgerRepository` 与 `filesDir/attachments`。`ui/features/AppViewModel.kt` 持仓储、偏好、汇率、提醒、定位及云端入口。`data/repository/LedgerRepository.kt` 的 `BookSnapshot` 汇合账本多表，`data/db/YohakuDatabase.kt` 提供各 DAO。核对 [v55 导出](../android/app/schemas/com.yohaku.expensetracker.data.db.YohakuDatabase/55.json) 共 75 个实体，尚无旅行表。

建议继续使用同一 Room 实例。新增 `domain/travel` 放计划推演、冲突、费用分配、版本差异、资料使用策略等纯逻辑。`data/travel` 持 `TripDao / PlaceDao / TripCostDao / TripExchangeDao`，`TravelRepository` 调用现有仓储的事务内业务函数。跨域写入在同一数据库事务完成。`ui/features/travel` 的旅行级状态持有者以账本与活动为生命周期边界，`platform` 适配设备，`data/cloud` 和 `data/command` 继续负责办理。地图、文件、AI、日历均不能直写表。

- **写入**　交互、导入或命令 → 类型化意图 + 目标修订 → 读取相关事实 → 产生差异、缺项、影响金额、权限及不可逆后果 → 简单编辑直接应用，需确认的操作先预览 → 在事务中重验并写业务行、版本、撤销证据和副作用请求 → 提交后刷新。无确认的预览不改正式数据。
- **读取**　活动卡、今天、费用、回顾用同源投影。行程和地图共享节点、边与选中状态。账本实付从活动归属读取，订单只表达承诺和关联。长期版本保存当时计划，订单、付款、实际到访各有独立生命周期。日常记账不订阅整本行程、历史版本、评论或图片。
- **出站**　领域对象 → 按用途和来源筛选字段与附件 → 冻结清单 → 预览 → 本人授权 → 渲染或发送。在线请求另过统一用量检查。纯本机读取、手填、查票、记账、原生包导入都没有联网前置条件。

### 1.2 与需求第 12 节逐项对应

| # | 模块与责任 | 输入 → 结果、共享边界 |
|---|---|---|
| 1 | 旅行活动 | `ActivityScreen` 的创建、活动列表与详情 → 活动扩展、阶段与入口。沿用预算、默认活动和回收站，见 3 |
| 2 | 行程规划 | 收藏、日、项目和预订引用 → 单日、全程、地图同一顺序，移动、交换、版本差异见 5 |
| 3 | 智能规划 | 有来源的路段、营业窗和锁点 → 时刻、冲突、候选比较，确认后才替换，见 5、8 |
| 4 | 地图 | 选日、图层和地点版本 → 分组图钉、线路、联动选择与获准外跳，见 8、9 |
| 5 | 地点 | 在线选定、手填、商户分店、库内复用 → 一个本地地点和多份历史资料，见 4 |
| 6 | 附近探索 | 指定中心、范围、类型和关键词 → 临时结果、插入差异 → 收藏或节点，见 4、5、8 |
| 7 | 交通 | 相邻端点、交通选项、班表、原票 → 普通移动或固定卡、跨日投影，见 5、6、8 |
| 8 | 住宿 | 订单及本地入住区间 → 住宿晚、早晚锚点和行李安排，见 6 |
| 9 | 票券 | 订单、持有人、分段、凭证、使用 → 票夹、出示及 Pass 比较，见 6、10 |
| 10 | 费用 | 估算、应付、账本净额、互请和同行人自费 → 三种口径、日别与地图，见 7 |
| 11 | 旅途助手 | 当地日、手动进度与选中旅行 → 首页、下一站、回酒店、快捷记账与组件，见 9 |
| 12 | 环境信息 | 有权使用的地点、日期、时区 → 预报、日照和晴雨方案入口，见 8 |
| 13 | 旅行准备 | 模板、清单、截止事件 → 事项、系统提醒及日历对照，见 9 |
| 14 | 资料导入 | 选择器、分享、粘贴 → 原件暂存或授权选页 → 云端草稿与证据，见 10、12 |
| 15 | 旅行计划文件 | 可移植对象图与选定文件 → 离线预览、合并、独立恢复或复制，见 11 |
| 16 | 云端办理 | 最小上下文与来源 → 只读报告、步骤或整包 → 手机试算、执行、撤销，见 12 |
| 17 | 分享 | 选择字段与权利 → 一次性冻结的 PDF、图片或静态链接，见 11 |
| 18 | 旅行回顾 | 出发基线、确认到访、照片、净费用 → 差异、印章、跨旅行足迹、复制，见 5、7、9、11 |
| 19 | 外观 | 同一领域状态及语义动作 → 三套独立页面、覆盖物、组件与出版实现，见 9、11 |
| 20 | 数据管理 | 本地持久图、文件引用、历史和外部计量 → 完整备份、重建、清理，见 8、10、13 |

<a id="travel-2"></a>

## 2. 身份、关系和表记法

### 2.1 身份分层

1. **数据库**　`B = bookId`，`A = activityId`，`T = (B,A)`。账本根 `books.id`，活动主键 `activities(B,id)`。旅行表根 `trip(T)` 共享活动主键。每张旅行子表都带 T，每张个人库表带 B。外键写全范围，例如 `node(T,dayId) → day(T,id)`、`node(B,placeId) → place(B,id)`。仅凭 ID 不允许定位另一个账本。现有全局键如 `command_plans.planId`、`cloud_tasks.localId` 要附加业务归属检查。
2. **文件身份**　旅行 `tripUuid`、可移植对象 `uid` 与本地 ID 分开。新建生成随机 UUID，编辑不变。导出不泄露本地账本键。原计划恢复可在不同账本保留同一谱系，目标本地键重建。同账本同谱系仅在唯一目标可见、旅行已启用时预选合并，仍需本人确认。关闭、回收及已清理的目标按 11.2 分流，明确独立另存生成新谱系并保存来源映射。复制更换全部旅行对象 uid。库中复用的地点在旅行包用旅行范围别名，避免带出跨旅行关系。
3. **修订**　新增可变业务对象用 `rev` 作本地乐观锁，每批发生语义变化加一，trip 根直接用 revision。`trip.revision` 每个已提交的相关变更批次加一，`planRev` 仅计划内容变动增加。共享地点用资料版本 ID，账本用修订和相关行摘要另校验。旅行对象的逻辑删除、撤销和计划恢复也产生新修订。仅整理物理 rank 不改语义修订。既有账本撤销仍按原日志精确恢复，完整备份替换切换数据代次，详见 12.4、13.2。分叉后同号不表示相同内容，跨设备按对象 uid、祖先摘要、内容摘要比较。格式版本、Room 版本、命令版本、任务输入版本、结果版本和计划快照 ID 均独立。
4. **表示**　下文 `B:表`、`T:表` 默认主键为范围加 `id TEXT`，默认有 `rev INTEGER` 和 `updatedAt`。可移植对象加 `uid TEXT` 及范围内唯一约束。`K(...)` 替换默认 id，`U(...)` 唯一，`I(...)` 查询索引，均含前置范围，另写全键时除外。`?` 可空，枚举为稳定 ASCII TEXT，布尔为 0/1，金额和时间戳为有符号 64 位整数。`Date` 为 ISO 本地日，`Z` 为 `(localDate,localTime,zoneId,offsetSeconds?,instantMs?)`，已确认精确事件五项齐全。未知、明确为零和未授权字段分开。`M` 为 `(minor,currency)`，汇率和权重用十进制字符串。JSON 只装有 schemaVersion 的值对象、证据或不可变快照，独立查询、金额、引用与文件另列。
5. **完整性**　下表同名对象引用默认指本节定义的同范围复合外键。外键指向既有全局键时，增加归属校验或在父表补同列唯一索引。所有子外键建前缀索引，跨旅行反查另建 `(B,外键,A)`。范围根引用上级，默认 `NO ACTION`，纯从属明细可随父级级联。共享文件、地点、订单、账本事实禁止从计划级联删除。可空复合引用解除只清目标 ID，不能把 B、A 一并置空。多态目标采用分类型关联子表，或显式可空外键列恰选其一，写事务与恢复校验类型、归属和互斥。下文 `target` 表示这种联合，历史证据的 `sourceUid` 只存来源，不授权写入。集合成员去重用非空范围键，避免依赖空值间唯一性。

### 2.2 关系主干

`books → activities → trip → day → node` 为当前安排。`place → place_revision` 为资料，`node → place` 可多次出现，`visit → node? + place_revision?` 固化事实。`node ↔ booking → segment / stay / ticket` 表达预订在不同位置的出现。`cost → obligation ↔ payment → events / treats / 同行人事实` 表达一单多付、一付多项，`payment → split / refund` 约束实付和承担。`snapshot → snapshot_part → 计划值与历史引用` 可跨日比较。可编辑数据以关系行为准，所有卡片、天数、已安排计数、订单支付进度和地图合计均从这些关系投影。

<a id="travel-3"></a>

## 3. 活动扩展及生命周期

[Entities.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/db/Entities.kt) 的 `ActivityEntity.startDate/endDate` 均非空。`data/repository/ActivityRepository.kt:19–52` 的 `prepareActivity / commitActivity` 校验日期、预算、结束和预览快照。`BudgetRepository.kt:28–44` 另有 `setActivityMode / saveActivity`。`data/command/PlanningCommandAdapters.kt:97–130` 的 `ActivityAdapter` 包含整对象保存。须把改期、结束影响检查接到所有写入口，含简写保存、命令及撤销，避免从普通表单绕开。

| 表 | 关键列与约束 |
|---|---|
| T:trip | `K()`，FK 至活动，`U(B,tripUuid)`，`enabled,revision,planRev,defaultZone,budgetBasis,defaultMode,startTime?,stayMinutes?,walkLimit?,walkPreference,coverKind,coverAsset?,remindersOn,calendarIntent,departureAt?,departureGeneration,baselineState,baselineSnapshotId?,reviewedStart,reviewedEnd,lastReviewedActivityHash`。reviewedStart/End 只保存上次审定时的日期以便重开对照，当前日期始终读活动。封面个人文件走关联表。`I(B,enabled,A)` |
| T:destination | `position,cityId?,regionCode?,countryCode?,name,localName?,zoneId,defaultCurrency?,cityCoverRef?`，`U(position)`。城市型必须引用本账本 city，区域型可无城市。可多选，日通过 destinationId 找到城市，城市型名称、时区取 city，区域自填，历史版保存当时展示值 |
| T:member | `kind=ME/FRIEND/GUEST,friendId?,alias?,position,joined?,left?,active,identityKey`，`U(identityKey),U(friendId)`。本人键 ME 唯一，朋友键使用本账本 ID，匿名者各有 UUID。人数由成员派生，只有人数时补匿名槽，后续认领沿用 ID |
| B:trip_home | `K()`，`selectedActivityId?,mode=NORMAL/TRAVEL`，仅首页偏好，目标须属于本账本。组件、日历的设备绑定分开存 |

名称、起止日、总预算、月预算排除及结束/回收状态均读 `activities`。分类预算读 `activity_budgets`，本位币读 `books.currency`，默认记账读 `book_features.activeActivityId`。创建和开启要求账本活动功能已开。若该功能停用，需先明确开启，不能顺带更改默认活动。个人地点库独立。`activity_participants` 决定在册朋友，首次开启映射并补历史互请涉及的已退出者。两处增退朋友走同一事务，服从 `TreatRepository.removeParticipant` 的草稿占用检查。匿名转朋友须核实是否与在册成员重复，再预览合并和往来，不重分旧零头。

| 动作 | 同一事务内的业务效果 | 外部影响及保留 |
|---|---|---|
| 新建、开启 | 必填名称、开始与结束日，`start ≤ end`。新建同时写活动及扩展，已有活动原键、流水、排除、预算、预留全保留。已结束可开启整理 | 新建建议本人承担，旧活动建议本人实付，创建时可选择。无自动记账、预约或日历写入 |
| 改期 | 含首尾，天数为日期差 + 1，夜数为日期差。当日往返合法。自由安排预览保日期或按天平移，按 5.4 对照出发代次和基线变化 | 机酒、订金、尾款事实、取消期限、退款和实际日期不动。关闭中普通活动仍能改期，标待对照，不偷偷改隐藏行程 |
| 关闭旅行 | 仅 `enabled=false`，回到普通活动及本人账本统计。与账本的 `activityMode`、`activeActivityId` 和 `ended` 独立 | 预览旅行口径与转为本人实付后的余额，再列待停提醒、组件、首页模式和已写日历，保留全部资料、文件与费用。重开先按上次审定日表核对日期与未过期事件。账本级停用另按既有规则清默认，暂停相关入口和调度，不能清资料 |
| 返程、结束 | 越过结束日撤下首页模式，进入核账，仍由用户明确结束。结束置 `ended`、清当前默认、停预留、期外 PENDING 改 WITHDRAWN。普通编辑与版本恢复均不得重开 | 列未结订单及期内待付，停止旅行提醒，保留账务与真实日期。`EntryDrafts.kt:60–75 permitsPayment` 允许未结束预付，结束后新增或改入限期内，已有期外记录原活动原日可编辑。退款从原支出办理 |
| 删除活动、恢复 | 沿用 [ActivityManagementRepository.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/repository/ActivityManagementRepository.kt) 的预览、提交和 `restoreActivity`。标删除，停规则、取消待付、转模板与新草稿、停预留、清默认，展示月/分类预算变化 | 保留活动历史关系与旅行扩展，隐藏首页、足迹和任务调度。恢复只恢复可见性与相关统计，重新核对旅行引用，不重启规则或已释放预留。活动无账本/流水的 30 日自动清理 |
| 永久清旅行 | 单独的本机危险操作，提示将丢失旅行预算口径并列出前后余额、数量、独占/共享文件、不可撤销历史、未完成订单和外部副本。再次明确确认后按依赖逆序删除旅行专属图，包括独立自费、版本、草稿、证据及关联，见 10、13 | 留原活动及其结束/删除状态、活动预算、预留及使用、流水退款、已建立的朋友往来、个人库与共享文件。取消本地派发，先选如何处理日历和已发链接。重建生成新 tripUuid，旧任务不得复活它 |

关闭保留口径，永久清除不保留。两者都不改总预算和分类上限。例如全团预算 300,000，已花 70,000，本人实付 48,000，预览同时列出全团余额 230,000 和普通活动按本人支出计算的 252,000。未设预算只列支出。关闭后再清理仍提示将丢失的上次旅行口径。

任何本地操作都不会实际取消订单或退款。生命周期确认同时比较旧 `BookSnapshot.reviewState()` 和旅行相关修订，冲突重新预览。账本回收与永久删除仍走 `BookLifecycleRepository.kt`，整本清除才同时移除该账本地点库。

<a id="travel-4"></a>

## 4. 地点、商户与到访

### 4.1 个人库先于旅行存在

| 表 | 关键列、索引和含义 |
|---|---|
| B:place | `currentRevisionId?,libraryState=REFERENCE/SAVED/ARCHIVED,liked,priority?,defaultMinutes?,estimateM?,priceUnit?,partySize?,reservationHint?,note?,cityId?,createdAt`，`I(libraryState,cityId,priority)`。仅有名字、没有坐标也可建。currentRevisionId 指本地点资料，建档时先插根再补指针，提交前验证非空 |
| B:place_revision | `placeId,seq,name?,localNames[],address?,latE7?,lngE7?,types[],phone?,website?,mapUri?,hours?,ratingDecimal?,ratingCount?,recordedAt`，`U(placeId,seq),U(placeId,id)`。同一组业务字段，坐标成对，营业规则保留时区、常规周表、日期例外与覆盖截止。评分、评价数、营业和电话独立有获取时间。仅未选或本就缺名时允许文件占位，不按 Google 来源匿名 |
| B:field_source | `K(revisionId,fieldPath)`，`origin,providerRef?,evidenceId?,acquiredAt,validThrough?,uses,attribution?,licenseVersion?`。每个实际有值的字段有来源，数组按稳定元素键。更新未返回的值连原来源和时间保留 |
| B:place_provider | `placeId,provider,externalId,binding=ACTIVE/FORMER,activeExternalId?,activeProvider?,listing=UNVERIFIED/LIVE/DELISTED,verifiedAt?,delistedAt?,business=UNKNOWN/OPERATIONAL/TEMP_CLOSED/PERM_CLOSED/FUTURE_OPENING,rawBusiness?,openingDate?,businessAt?,movedToExternalId?,lastSuccessAt?,generation`。`U(provider,activeExternalId),U(placeId,activeProvider),I(provider,externalId)`。ACTIVE 时两列分别等于 externalId、provider，FORMER 时两列均空。已下架仍是当前绑定，保留唯一键 |
| B:place_check | `providerId,requestKey,baseGeneration,mask,attemptAt,result,verifiedAt?,oldRevisionId?,candidateExternalId?,candidateFields?,candidateDigest?,decision,changedFields`，`U(requestKey),I(providerId,attemptAt)`。候选仅作核对，不占 ID，不混入当前资料。请求状态和身份历史可追溯，错误只存脱敏类别 |
| B:place_content | `placeId,providerId?,kind=REVIEW/PHOTO,sourceKey,acquiredAt,text?,language?,author,authorUri?,rating?,publishedAt?,attribution,assetId?,uses`，`U(placeId,kind,sourceKey)`。版本成员 `revision_content K(revisionId,contentId),position`。sourceKey 用稳定内容引用加内容摘要，或以内容和作者的摘要替代，不依赖会过期的照片请求名。新列表少一条不会清除旧内容。图片与署名单独索引，保存已读文件字节 |
| B:city、B:place_link | 城市 `countryCode?,regionCode?,name,localName?,aliases[],zoneId,source,sourceCityKey?,latE7?,lngE7?,coordSource?,coordLicense?,coordVersion?,coordUses,attribution?,verifiedAt?,U(source,sourceCityKey),I(countryCode,regionCode,name)`，不按同名强并。链接 `placeId,kind=GUIDE/GOOGLE/YAHOO_FACILITY/OTHER,uri,source,uses,confirmedAt?`，`U(placeId,uri)`。链接入库无需解析 |
| B:place_merchant | `placeId,merchantId,locationId?,matchKey,confirmedAt`，`U(placeId,matchKey),U(locationId),I(merchantId)`。matchKey 明确商户级或分店级。具体分店校验 `merchant_locations.merchantId`，一分店对应一个规范地点，商户可有多个地点 |
| T:favorite | `K(placeId),priority?,liked?,expectedMinutes?,estimateM?,priceUnit?,partySize?,reservationHint?,note?,position`。保存当趟偏好，未覆盖的用个人默认。排入节点时复制当次估算与停留，后续改默认不改计划 |
| B:library_group、T:trip_group | `kind=TAG/GROUP,label,position,normalizedLabel`，范围内 `U(kind,normalizedLabel)`。各自成员表 `K(groupId,placeId),position,I(placeId)`，旅行组引用 favorite，个人组引用 place |
| T:visit | `nodeId?,placeId?,placeRevisionId?,cityId?,state=ARRIVED/VISITED/DONE/SKIPPED,arrivedZ?,leftZ?,confirmedAt,note?,liked?,actualLabel?`，`U(nodeId),I(state,confirmedAt),I(B,placeId,confirmedAt)`。无节点的临时到访允许多次。实际采用交通另见 6 |

`REFERENCE` 用于未收藏就排入、到访或临时关联的已选地点，保留并可搜索历史，`SAVED` 才出现在个人收藏。旅行收藏与个人收藏独立。单纯浏览列表不建档。用户选择收藏、排入、确认到访时一次固化该地点已取得的各字段、评论、已加载照片和署名，此后详情新取得的也保留。只维护一个当前名称、地址和坐标集合，语言变体来自同一资料。没有要求用户再填的“个人版”。手改与来源更新共用字段，发生冲突给出差异再覆盖。档案版本按值变化生成，可复用不变内容与照片。长期保存和本人 `.yohaku` 恢复的选择包括离线、超过 30 天、旅行结束或条目失效，**已确认的本机留存及选定用途外传与 Google 标准存储和分发限制存在冲突**，详见 8。有效期只约束能否作为当前证据。

**匹配与合并顺序**

1. 同账本 ACTIVE 的 provider + activeExternalId 或明确分店键优先。历史旧 ID、迁址、已下架及两个键指向不同地点时先对照。其次看导入映射。名称、地址、半径、坐标、同一商户只给候选。并发收藏用唯一键收敛，合并组成员并列出私人字段冲突，不重复建档。
2. `AnalysisRepository.kt:19–54 merchantCandidates` 最后按 merchant 去重，无法选择同品牌的多个分店。旅行查询分店行本身。`event_merchants` 只存商户，`event_places` 是捕获位置。`EventPlaces.kt` 与 `LedgerChangeReview.writeChange` 还可能因改日期清除位置。显式费用归点另存到分配行。新增景点不创建商户。使用旧分店资料先核其来源，不把 Google 内容写回 MapLibre 商户库。
3. 在 `MerchantUpdates.kt prepareMerchantOperation / commitMerchantOperation`、`AnalysisRepository.removeMerchantLocation` 接入影响清单。商户归并按真实分店迁移关系重连、去重，删除前解除相应链接，停用保留历史。旅行地点本身和历史资料不随之改名、移动或删除。云端商户撤销也检查新引用。本人确认合并两个地点时重定向当前引用和来源别名，历史修订保留原 ID，可用 `B:place_alias K(oldId),canonicalId` 指向保留根，禁止环，冲突分店先解决。
4. 一个地点一天可以出现多次。按节点 uid 区分到访，未排判定看当前方案的有效节点。移出节点只解除当次计划，事实可保留节点墓碑，重复点“已到达”更新同次。历史回填由本人选当时资料。恢复跳过是明确撤销跳过状态，已到访的纠错另行确认。收藏、行程、消费、时间过去均不会推导本人到访。

### 4.2 “更新地点信息”状态机

手动地点没有在线绑定时不发请求。已绑定者显示上次成功及分字段时间。点更新以 `(B,placeId,activeProviderId,generation,mask)` 合并并发请求，查详情含 `id,businessStatus,openingDate,movedPlaceId` 和选定资料，评价、照片按用量与实际操作分请求。保留上次结果供读取。响应仅在绑定代次、请求序号及相关字段修订仍匹配时应用。旧绑定的延迟结果不准改新状态。成功写入资料版本、字段来源、文件引用、状态与核实时间同一事务提交。若下载中途退出，已完整取得并核验的内容仍可保存，未取得部分保留原时间并单列失败。

| 证据 | 状态转移 | 数据、提示与下次操作 |
|---|---|---|
| 已知原有效 Google ID 的正确详情请求明确返回供应方语义 `NOT_FOUND`，可核实该旧条目失效 | `listing=DELISTED`，记首次下架及本次核实日，保留 business 最后观测 | 详情、收藏、地图点选卡、关联行程均显示**已下架**与核实日期，未来安排提示核实。保留最后位置、照片、评价、备注、到访、消费、关联及缓存外的永久资料。允许重新查找，绝不删站或自动换店 |
| 有效条目明确经营中、暂时或永久停业，无迁址证据 | LIVE，按原始状态映射 OPERATIONAL、TEMP_CLOSED 或 PERM_CLOSED | 经营中不等于此刻开门，缺营业时间保持未知 |
| 有效条目返回 `FUTURE_OPENING` 或未识别枚举 | LIVE。前者存预计开业及可用的 openingDate，后者保留 rawBusiness 并映射 UNKNOWN | 计划早于开业日提示尚未开业，日期未明或已过仍须核实，不自动改为经营中。后续明确改变状态，旧开业日仅作历史 |
| 明确 `movedPlaceId`，即使同时返回永久停业，或新 ID、分店、地址、位置明显变化 | 原条目有效则 LIVE，另记迁址或疑似变更候选，不把新 ID 当原 ID 已恢复 | 展示旧址、新址及受影响的未来节点、住宿和接驳。候选查询逐次过额度。用户确认保持同一实体后才换当前资料及所选未来位置，或另建地点仅改所选节点。已订地址单独核对 |
| 相同条目成功，部分字段未返回 | 核实 LIVE。只更新成功字段、原条目的核实与成功时间，保留未返回字段的旧时间 | 已下架原条目确实恢复才清标签，变更字段可见。仅取 ID 成功不刷新营业时间，取照片不改条目状态 |
| ID 格式错误、来源未知的失效引用、普通搜索为空、一般 HTTP 404、权限错误、断网、超时、额度不足 | `place_check.result=INVALID_REF/NO_MATCH/REQUEST_ERROR/OFFLINE/TIMEOUT/QUOTA`，不动 listing、business、核实日与最后成功 | 提示相应原因和可重试条件。不能据此标记、解除下架或丢弃地点 |
| 本人确认重关联到另一个经详情核实有效的条目 | 旧绑定 FORMER，旧状态和核实日不改，新绑定 ACTIVE + LIVE，代次加一 | 解除当前标签。新 ID 已属别处时先解决合并或分店冲突。历史版本、到访、订单地址和消费地图读原快照，刷新只使获准更新的未来边失效 |

依据 [Google 的 ID 失效说明](https://developers.google.com/maps/documentation/places/web-service/place-id)、[迁址详情](https://developers.google.com/maps/documentation/places/web-service/place-details)和[营业状态字段](https://developers.google.com/maps/documentation/places/web-service/reference/rest/v1/places)。原 ID 失效不能证明实体停业。对未经验证的导入 ID 或官方说明中可能有歧义的地址类型需补充核实。下架状态及核实日由同一持久绑定投影，断网和恢复后不依赖再查服务。

**迁址处理**　只把新 ID X 作为候选保存在 place_check 或旧绑定的 movedToExternalId。候选没有匹配优先权。拒绝后旧位置继续使用，核对历史可查。确认同一实体时先核新条目，事务内重验旧代次，释放原 ACTIVE 绑定的唯一列，再写新绑定和新资料。若同一 ID 只改位置，则保留绑定并推进代次。选择不同实体时保留原绑定，另建或复用 X，迁移所选未来节点。并发收藏 X 或 X 已归另一地点时重读并提示复用或合并，不抢占。旧条目恢复须核对当前绑定，不能让 FORMER 的响应抢回位置。

### 4.3 地点版本的读取规则

- `place.currentRevisionId` 是唯一当前资料。`node.pinnedRevisionId` 只固定核对过的身份和位置（名称、分店、地址、坐标）。空表示跟随当前。未来自由节点平时跟随，绑定真实订单的节点固定对应位置。普通资料更新如仅改营业时间，不重写节点，未完成节点与候选的冲突检查读同一实体的最新营业、电话和可用时段，按字段来源和有效期判断。用 `(placeId,当前资料版本,节点位置版本,营业证据日期)` 使时间、冲突和提醒投影失效。仅营业或电话变化不发新路线请求，端点或出发窗改变才重查。
- 疑似换店或迁址时旧当前版本继续服务，候选新址的营业、电话不能套到旧店。确认前先按账本反查各趟未来安排。确认同一实体换址的事务中先将不跟随的原节点钉住旧版，再更新当前版本和选中节点，按 5.3 重算。旧址未确认继续营业时标待核，不套用新址时段。已订条款不动。跨旅行调整须分别确认，未选旅行保持原址。备选切换、旧版恢复和导入合并都先按当时的身份位置对照，再核当前营业。
- 到访、完成、过去已锁定的节点、版本封存和消费位置使用当时解析出的不可变资料，含当时身份与营业信息。节点完成时将 pinnedRevisionId 固定到当时完整版本，过去节点仍为空时在首次后续刷新更换当前指针前补锁。若身份与动态字段取自不同修订，冻结时物化一份组合的 place_revision 并继承逐字段来源，不能混入另一实体。历史内容旁的当前下架提示另读绑定，不回写历史。引用当时版本的节点和快照持有对应资料及照片。

### 4.4 城市和位置来源

`destination.cityId / place.cityId / visit.cityId` 都指向 `city(B,id)`。选择城市先按独立城市目录的来源和稳定键复用，再用国家、行政区及别名找候选，同名由本人区分。手建城市生成本地 uid，可补独立坐标。到访确认时从所选地点或当日城市建议，跨城可改，固化城市键。印章以本人确认的城市为准，不从 Google 坐标反推行政区。跨账本仅带获准的城市引用与字段，接收方重新匹配。

城市中心建议来自有明确使用许可的独立地名数据集或本人独立提供的坐标。经纬度成对且必须带来源、权利、版本、署名和允许用途，禁止由 Google 地点复制、平均或反查得到。城市与具体店铺为不同实体，不给地点增加第二套名称或坐标。只有 Google 店铺时仍可独立选择城市。缺坐标或授权时保留城市名、到访和印章，地图列未定位，天气和日照分别标缺项，不取别城代替。数据集具体版本和许可待核。

<a id="travel-5"></a>

## 5. 计划、时刻和版本

### 5.1 工作图

| T 范围表 | 关键列与约束 |
|---|---|
| day | `date,zoneId,destinationId?,title?,note?,startTime?,state=IN_RANGE/HELD`，`U(date)`。展示序号 = date − 活动开始日 + 1。范围内空日可虚拟生成，首次编辑分配稳定 uid。HELD 保留改期移出日，不纳入当前合计 |
| node | `dayId?,rank?,state=PLACED/UNPLACED/REMOVED,kind=STOP/FREE/NOTE/BUFFER/BAG/TRANSPORT/STAY_IN/STAY_OUT/RESERVATION/ANCHOR,title?,placeId?,pinnedRevisionId?,timeMode=ORDER/FLEX/FIXED,startZ?,endZ?,durationMin?,bufferMin,lockOrder,lockDate,note?,origin,evidenceId?`。`U(dayId,rank),I(state,dayId),I(B,placeId,A)`。仅 PLACED 有日和 rank，固定必须有合法时段或明确瞬时点 |
| day_anchor | `K(dayId,side=START/END),policy=AUTO/MANUAL/NONE,nodeId?,stayId?,U(nodeId)`。AUTO/MANUAL 必须有同日同旅行的 PLACED 端点，NONE 时 nodeId 和 stayId 均空，明确抑制该侧自动生成。stayId 仅说明住宿来源。每侧最多一条有效关系，边界业务节点解除锚定或换日要同步重选端点，不能留下跨日悬挂引用 |
| leg | `fromNode,toNode,mode,choiceId?,state=ACTIVE/DETACHED/STALE,pairKey?,requestFingerprint?,manualLock,bufferMin`。`U(pairKey),I(fromNode),I(toNode)`，有效 pairKey 由有向端点无歧义编码，失配边清空该键。当前顺序每对可通行端点只选一次移动 |
| route_option、route_step | 选项 `legId?,transportNodeId?,source,asOf,serviceDate?,departZ?,arriveZ?,durationSec?,distanceM?,walkM?,quality,fareMode,validUntil?,rights` 归边或固定卡之一。步骤 `optionId,seq,mode,fromRef,toRef,line?,direction?,serviceNo?,platform?,exit?,departZ?,arriveZ?,waitSec?,rideSec?,distanceM?,shapeRef?,evidenceId?`，`U(optionId,seq)`。仅获准保存项入表 |
| fare_option | `routeOptionId,stepId?,scope=TOTAL/STEP,medium=IC/CASH/OTHER,seatClass?,priceM?,unit,headCount?,selected`，选总价时分段仅解释。选定价格只生成一个费用来源，未知不建零元价 |
| alternative_set、alternative | 集合 `scope=TRIP/RANGE/DAY/WINDOW/SEGMENT/LODGING/TRANSPORT,startNode?,endNode?,selectedUid?,baseHash`。selectedUid 必须属于本集合，空表示暂未采用。分支 `setId,label,baseSnapshotId,patchHash,conditions?,validity`，`U(setId,uid)`。`alternative_part K(alternativeId,partKey),payload,baseHash` 存类型化差异及依赖，费用、附件有显式引用 |
| alternative_day | `K(setId,dayId),position,baseDate,U(setId,position),I(dayId)`。范围按序列出全部日，含空日。DAY/WINDOW 一日，跨日区间列两端及经过日，TRIP 含整趟，RANGE 包含选定多日。涉及日期先物化稳定 day，改期后按 uid 和 baseDate 复核 |
| snapshot、snapshot_part | `reason=NAMED/DEPARTURE/BEFORE_AI/BEFORE_IMPORT/BEFORE_RESTORE/BEFORE_REPLACE/IMPORTED,name?,capturedAt,sourcePlanRev,parentUid?,schemaVersion,rootHash,departureKey?,departureAt?,captureBasis?`，`U(departureKey),I(capturedAt)`。分片 `K(snapshotId,partKey),kind,dayUid?,contentHash` → `plan_content K(contentHash),schemaVersion,payloadJson`。按日、共用对象、方案、费用分片，按内容复用 |
| snapshot_place、snapshot_asset | `K(snapshotId,revisionId)` 和 `K(snapshotId,assetId)`，保护被引用资料与文件。分支、短期撤销和导入共同基线也建立相应持有关系。已确认订单的当时计划摘要可存，真实票据状态不可恢复 |

`node` 是一次安排，拖动沿用 ID，复制生成新 ID。`visit` 是本人事实，跳过节点保留原顺序供恢复并跳过其可选消费，未取消订单继续计入。合计以生效节点/边/费用的规范 ID 去重。无地点的休息、缓冲和备注附着在相邻地理端点之间，不切断地理接驳。带耗时的块明确在移动前还是移动后执行，按顺序各算一次。交通固定卡有上下车两个端点，内部行驶已在卡内计算，前后边只算接驳。跨日抵达和住宿投影有来源键，不再创建相同费用或第二张票。

### 5.2 时间传播和冲突

- 当地日与绝对时间分别保存。城市、站点、出发和到达端可分别设 IANA 时区，未指定按日、再按旅行默认。精确事件缺日期、时区或夏令时重叠偏移时先核实，跳过的本地时刻要求修正。跨日必须给日期或明确 +1 日，不能凭到达钟点较小猜次日。已出票按确认 Instant 排序、计算经过时长，展示原票当地时刻和偏移，时区规则变更时提示复核。日出发等浮动计划按新当地日重新解析。只写 Day n 按开始日加 n−1，超界单列。
- 传递 `cursor = (instant?,可行性,依据)`。当日出发、实际离开或本人选“从现在”提供起点。已到达可用实际到达 + 剩余停留，实际离开优先。移动若已含候车则不再叠加。到达 = 上次离开 + 必要接驳、等待、行驶与缓冲。FLEX 加停留，ORDER 不写开始或强塞时长，未知停留/关键移动打断精确链，仍累计已知分量。时间明确的纯备注可为零耗时。
- 固定点分别保留预计抵达、允许开始、最晚入场/集合、锁定离开。早到给空档，迟到按有效截止给分钟数。下一固定点可从已知离开重新起算，赶不上固定班次则后续标“按原班次假设”，不能表示确定可达。可延后活动若保留完整时长另算实际可行的离开，不覆盖预约。跨日向后传到下一个不受影响的锚点。
- 每项输出 `code,severity,subject,related,deltaMinutes?,interval?,source,asOf,actions`，区分已知冲突、证据不足、偏好警告与可用空档。检查营业/休馆、结束前能否游完、末次入场、预约重叠、安检值机、换乘缓冲、住宿空档、跨夜、折返与步行阈值。过期或超出预测窗只能给待核，缺里程不补零。
- 按需求示例，09:37 到运河，停 60 分钟，走 6 分钟、甜品 40 分钟、再走 5 分钟，11:28 到，距 12:00 有 32 分钟。停留改为 110 分钟，预计 12:18，晚 18 分钟，预约仍为 12:00。

### 5.3 编辑、比较与恢复

1. 拖动开始记录源日与目标日、相邻 uid 及修订。悬停切日、临时让位和试排只在内存。放下按目标前后键重排，使用稀疏整数 rank，间隙不足仅重排受影响日，在事务内先切换临时无冲突序号再写最终值。批量移动保持相对次序。移回收藏先确认地点及组，解绑计划并保留事实。复制日或项目去掉订单承诺、付款、到访、已完成和真实票据。
2. 比较旧新有向相邻对，保留未变边。端点版本、方式、人数、日期、时区或发车窗变则使相关查询失效。手填、已订和导入的边失配转 DETACHED 并提示重接，原票保留。异步结果须命中当前端点和请求指纹才可用。例如 A→B 原 6 分钟，A→X→B 为 4+5，多走 3 分钟，停留和下游延误另算。仅确认插入才改顺序。
3. 交换两天仅对调未完成且可移动的自由块，锁定时间、酒店、餐厅、已经使用和已订车票留原日。目标日固定点分隔可插区间，按原相对顺序试放，无法接续的逐项处理。改期可保自然日，或映射稳定日到新日期并分离不可移动节点。日期键冲突时暂存映射再合并，保留节点 uid。超界自由项退回待安排，事实及固定项在期间外清单，不能截断。两种操作都先列营业、接驳、天气、费用、提醒和日历影响。
4. 优化范围可为全天、余下或半日。固定起终点、锁点和完成项，以可使用的真实时间边做可行插入及局部交换，逐候选按发车时刻重算。先最小化不可行项，再比较迟到、步行量、移动时间与费用，给原序、建议、缺边和差值。同条件才算节省，缺边只建议区域分组。普通拖动和优化可短期逆操作，校验事后未被覆盖。
5. 生效方案物化在工作表，分支存相对共同计划的补丁，切换前保存当前分支差异，做三方合并。整份计划、整趟版本和多日备选只建立一个集合。选择时按日期成员、节点与跨日依赖对比边界接驳、整单住宿、估算和锁点。与已生效的晴雨或其他分支重叠时，预览将其并入新分支或停用并保留原分支，未选择则不切换。公共锁点引用原对象。替换所有相关日、共用项、相邻边、选择指针和费用在一个事务完成，冲突整组回滚，成功后才统一调度。比较时包括路线、空档、房价、取消费、时段、行李与风险。落选候选不计估算，已付、不可退及未解除承诺保留。天气只能建议切换。导入为备选只写集合、分支和必要依赖，不改当前生效安排、总额与提醒。
6. 出发基线按 5.4 自动保存。手动改期、命令和导入覆盖日期都须先核实原基线，再预览新的出发代次与比较依据。
7. 命名版长期保留。大批量导入、AI 大改、替换与恢复在确认事务中先存旧版，失败一并回滚。预览、拒绝、普通小改不生成永久版。比较按 uid 和字段查询分片，含顺序、日、交通、住宿安排与预计差额。整趟恢复也不写活动日期、预算、默认、预留、实际订单、有效票、到访、独立消费、互请、退款或流水。旧日期与当前不符须先映射，若要改活动日期另走改期。旧取消订单只回为候选，现存车票失配列出。
8. 按日恢复取该日旧/当前节点并集和跨界引用闭包，节点已移动到别日须明确移回或跳过，不能克隆同 ID。只改选中日、获准移动的节点和必要边，其他日期与共享住宿条款不整体替换。已完成项目事实保留，不能重复派发。提交后重算时间、费用和副作用。恢复版本与撤销导入批次的写集不同。

### 5.4 改期与出发基线

1. `trip.departureGeneration` 从 1 开始。首日当地零点或明确出发时间解析成 departureAt。每个代次的 `departureKey=(tripUuid,generation)` 只允许一份 DEPARTURE 版，`baselineSnapshotId` 指向同旅行当前对照版。`PENDING` 未到点、`UNAVAILABLE` 无可靠原稿时指针为空，`CANDIDATE` 已封存待证实、`EFFECTIVE` 已采用时指针非空。历史版不可变，是否当前只由指针决定。命名版可经本人指定作为代用并标来源。
2. 到点触发，或下次读取、首次会改动基线输入的写入前，按代次幂等固化旧计划、地点、报价与口径。含关闭、普通改期、地点刷新、预订、费用、导入和云端确认。试算只模拟。若预览跨过出发时点则提交前重新预览。首次确认到访、实际乘坐、用票或本人确认出发后转 EFFECTIVE。不以提前付款或已订作出发证据。无证据时回顾明确标候选。中途首次开启、旧资料导入或关闭中日期未核对，无法证明当时内容则标 UNAVAILABLE，不能拿后来编辑的计划冒充。
3. 提前调整尚未出发的时刻时换代重排。若旧版已封存，新的出发时点在未来且无出发事实，改期预览明确列出更换对照日，确认后旧版留历史、指针置空、代次加一并重新等待出发。已有出发事实时默认保留原对照，仅本人明确确认重新出发才另开代次，绝不移动原事实。仅延长返程或新时点已过去不自动重封，保留已有指针并注明原日期。无旧版且已错过时点则待本人选可靠版本。
4. 关闭期间普通改期也更新代次判断，暂停提醒，保留 reviewedStart/End 待重开映射。整趟或按日恢复、另存方案及选择旧版本不改基线。撤销改期先核后来是否真实出发，不能消掉新事实。允许撤回时旧指针可重新选用，代次不倒退，需重新等待则分配新代次。完整备份保留指针、所有旧版与代次，跨账本导入选定历史版不自动证明出发。

<a id="travel-6"></a>

## 6. 预订、交通、住宿与票券

### 6.1 持久模型

| T 范围表 | 关键列和约束 |
|---|---|
| booking | `type=STAY/TRANSPORT/RENTAL/ENTRY/MEAL/INSURANCE/PASS/OTHER,title,provider?,reference?,state,placeId?,placeRevisionId?,bookedAddress?,contact?,startZ?,endZ?,headCount?,terms?,source?,verifiedAt?,changedFromRev?,note?`。`I(state,startInstant),I(provider,reference)`。订单号可跨供应商重复，缺号、改签及团体订单不靠唯一号盲合 |
| booking_party、booking_node | `K(bookingId,memberId),role`。`K(bookingId,nodeId,role),segmentId?,nightId?`，反查 `I(nodeId)`。一单可有去返、入住退房等多节点，节点解绑不删订单 |
| booking_change、deadline | 变更 `bookingId,seq,kind,beforeTerms,afterTerms,evidenceId?,confirmedAt,U(bookingId,seq)`。期限 `bookingId,segmentId?,kind=CANCEL_FREE/CHECKIN_OPEN/MEET/BOARD/LAST_ENTRY/SALE/CHECKOUT/PAY/OTHER,atZ,feeM?,rule?,status`，`I(atInstant,status)` |
| segment | `bookingId,seq,mode,operator?,serviceNo?,originPlace?,originRev?,destinationPlace?,destinationRev?,fromLabel,toLabel,departureZ,arrivalZ,meetZ?,modeDetails,source,quality`，`U(bookingId,seq),I(departureInstant)`。未核实字段可空，固定前补齐。`segment_seat K(segmentId,memberId),coach?,seat?,seatType?,baggage?` |
| stay、stay_night | `stay.bookingId,placeId,placeRevisionId,zoneId,checkInDate,checkOutDate,checkInWindow?,checkOutBy?,room?,partySize,breakfast?,lateArrival?,bagPolicy?,autoStart,autoEnd`。`stay_night.stayId,localDate,active,priceWeight?,U(stayId,localDate),I(localDate)`，住宿日期左闭右开 |
| ticket、ticket_segment、ticket_holder | `bookingId?,type,displayName,validFromZ?,validToZ?,state,access=LOCAL/ONLINE/BOTH,onlineUri?,instructions?,source`，`I(state,validFromInstant)`。`K(ticketId,segmentId)`、`K(ticketId,memberId)`。无订单也能保存票。每人每段可关联不同附件与 PDF 页 |
| pass、pass_use、ic_link | `pass.K(ticketId),costId,region,coverage,activationRule,activatedZ?,expiresZ?,status`。`pass_use.ticketId,memberId,segmentId?/routeStepId?,useKey,state,normalFareM?,supplementCostId?,usedZ?,source,U(ticketId,useKey),U(useKey)`，useKey 标识旅客与实际乘次。`ic_link K(ticketId),accountId` 只接本账本交通 IC 账户 |
| journey_use | 仅存本人确认的实际采用事实，`segmentId?/routeOptionId?,useKey,memberId?,departureZ?,arrivalZ?,distanceM?,confirmedAt,U(useKey)`。可由唯一票段使用或 Pass 核销明确得出的同一乘次直接投影，不另写一条。选中方案、跳过和合计均推导。按人使用和全队同一移动的距离分组键分开 |

`modeDetails` 是按方式判别的闭合结构。航班含两端机场、航站楼、登机口、值机，铁路含车站、站台与席别，公交/地铁/电车含线路、方向、出口与换乘，夜巴含集合地址与上下车点，租车含取还处、车型、保险，自驾另记油费、停车与路费，轮船含码头、航线、舱位与登船，出租车含上下车处和预约。个人座位、票、补差可独立变化。地点可暂用原文。票面缺日期时不取截图时间，已核实的地点资料不改订单文字。

### 6.2 操作与唯一计数

- 候选 `INTENT → PENDING → BOOKED → CHANGED / CANCELLED / USED`。意向可放弃，BOOKED/CHANGED 表示现实有效约束，已变更多次保留履历，部分段可单列有效、取消或已用状态。确认外部变更后才改变约束。取消预览列日期、失效票、释放的未来义务、取消费、待退与原文件。支付进度由 7 推导，已订不等于已付，取消不触发到账。已使用、过期、作废凭证保留历史，动态码只留合法入口。
- 普通移动改固定卡时转移同一 `route_option` 与费用链接，关闭原有效边。班次锁定仍属计划，持票另确认。联程订单只在一处定总价或明确分段定价。夜巴 23:30–次日 06:00 显示两处，经过 390 分钟、一个 segment、一个出发提醒。东京 23:30（+09）到曼谷次日 04:00（+07）为 390 分钟。按瞬时值分割跨日展示，当地两地各用原时区，合计按 segment 去重。
- 2 月 8–11 日入住产生 8、9、10 三晚，8 入住，9/10 早出晚归，11 退房。按夜派生前夕返回和次晨出发，有效侧已有同地点、同一衔接时刻的 STAY_IN/OUT 边界节点则直接引用，否则建系统 ANCHOR，置于首/尾。系统节点不计地点数、不可拖动、不生成到访、额外房费或重复提醒。被用作端点的入住退房卡仍保留业务操作。酒店至车站 8 分钟直接写 START.nodeId → 车站节点的 leg。可逐日取消一次返回、保留手动起终点、跨午夜记录实际到店。更换酒店同时保留旧店取行李和新店入住。回酒店按选中日与当前有效订单选择，重叠时列出候选。缺住宿按每晚覆盖和夜车豁免计算。改订单只重算变化晚和 AUTO 侧，MANUAL 与 NONE 保持。端点和条件未变保留原边，位置变动时旧手填、已订或有付款的边转 DETACHED 保留原端点证据，自动边失效重查。旧系统端点有依赖时退为 REMOVED，真实入住退房节点只解锚。
- `ticket.state=CANDIDATE/VALID/USED/VOID/EXPIRED`，票夹按下次有效使用时刻排序，行程和今天引用同一凭证。Pass 可未启用、有效、到期、作废。仅确认使用才进入实际节省，按持有人去重。正常票价只作比较，覆盖区间停用普通估算，Pass 成本和实际补差各计一次。例如成本 6,000，已用票价 2,200 + 3,000，补差 400，实际节省 −1,200，实际花 6,400。未来一段 2,000 若也使用且无新补差，全期预计节省 800。缺价列缺项，不推算确定节省。IC 充值走转账，乘车实际扣款另记，勿重复。
- 票据窗口离线读文件，按人、段、页切换，支持局部缩放、旋转。窗口进入时记录亮度和常亮设置，离开、失焦和销毁时恢复。动态票区分需联网。离线检查按酒店地址、下一张票、原件路径、完整性和页码列缺口。

<a id="travel-7"></a>

## 7. 费用、多人和账本一致性

### 7.1 现有事实和必要改动

现状可核对 [ActivityProjection.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/repository/ActivityProjection.kt)、[CurrencyTransactions.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/repository/CurrencyTransactions.kt)、[TreatRepository.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/repository/TreatRepository.kt) 与 [LedgerChangeReview.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/repository/LedgerChangeReview.kt)。

- `event_activities K(B,eventId)` 限定一笔流水只属一个活动。`activitySpent` 对可见支出用 `netExpense`，仅减 `settlements.originalEventId` 指向它且确认到账的可见退款，再加 `visibleComponents` 的确认费用组成。分类只统计支出及子类，不含这些独立组成。真实转账、还款和预留不是消费。账本支出结算待确认也在活动消费内，标折算暂估。不要与订单说“已付”却未记账混淆。
- `treats U(B,eventId)` 的本人付款行和支出是同一笔。`liveTreats` 还可有无 event 的朋友代付。`prepareTreat` 把 ME 放在首位，要求付款朋友在所选朋友中且 ME 份额为正。`balanceTreats` 对部分退款保留原份额、全退移除。`friendBalances` 只算我与每位朋友互相承担的部分。普通活动继续使用原互请录入约束。按已确认的新规则，普通和旅行活动新增退款都要改用 7.4 的分配明细计算往来，不能只改旅行报表。
- `writeChange` 会清空再写 `event_activities / reserve_uses / treats / expense_components`，还可改退款归属。旅行链接不能依赖这些中间行的级联存活。本人支付引用稳定 `events`，其互请由 eventId 解析，独立朋友互请才直接引用 treatId。以最终业务状态校验，编辑、撤销、CSV、补记、结算、回收站和云端路径都须同步。

**分类联动**　T04a 首次引入费用分类时即覆盖关闭及回收中的估算，新增表随各自任务接入。`data/repository/CategoryManagementRepository.kt previewCategoryOperation / commitCategoryOperation` 用源分类及其子类的集合处理合并。`AccountManagementRepository.kt scopedReferenceCounts` 已动态发现指向 categories.id 的复合外键，能挡 DELETE_EMPTY，但不能代替 MERGE_DELETE 的逐表迁移。新增费用分类引用均建 `(B,categoryId) → categories(B,id)` 及反查索引。预览枚举活动中、关闭中、回收中和可恢复的 `cost / companion / activity_split / treat_category`，列出分类金额及活动预算变化。新选须同账本、可用且用途为支出。归档保留既有选择，改父类重算上卷。

合并事务复核这些引用集合、修订与既有预览，按原 KEEP_TARGET/COMBINE 预算规则执行。物理删除源分类前更新上述活引用、可编辑备选及草稿映射，再检查无遗留外键，子类先删。冻结的版本、日初资料和撤销记录保留当时分类名及来源键，不用历史值锁住源分类。旧包或旧版恢复重选本地映射，旧撤销将写回已删除分类时报告冲突。分类合并仍在本机完成，账务命令、撤销及云端预览同时检查目标分类是否变化。

### 7.2 费用表

| 范围及表 | 列与键 |
|---|---|
| T:cost | `title,kind,categoryId?,stage=ESTIMATE/COMMITTED/SETTLED/CANCELLED,variable,sourceKey,activeQuoteId?,supersededBy?,U(sourceKey)`。代表一项经济用途，订金和尾款归同一项，费用更替保留原估算。用 `cost_target K(costId,targetKey),target,role` 关联订单、分段、节点、住宿、边、方案、到访或 Pass。展示引用不增加金额 |
| T:quote | `costId,seq,basis=TOTAL/PER_PERSON,unitM?,count?,payerMode=SINGLE/EACH/CUSTOM/UNKNOWN,rateId?,source,createdAt,alternativeUid?,U(costId,seq)`。原报价不可变。生效的未订估算按选中方案确定。总价、人均和人数均可回溯 |
| T:obligation | `costId,quoteId?,portionKey,kind=DEPOSIT/BALANCE/SURCHARGE/CANCEL_FEE/ESTIMATE,amountM?,rateId?,dueZ?,payerMemberId?,splitMode?,state=OPEN/CLOSED/VOID,settlementMode=PARTIAL/FINAL,closedAt?,cancelledAt?,U(quoteId,portionKey),I(costId,state),I(state,dueInstant)`。一项的多期全额取代报价，按期跟踪消耗，未知不设零 |
| T:expected_share、fund_link | `expected_share K(obligationId,memberId),weight?,minor?,baseMinor?,position`。`fund_link K(obligationId),reserveId?,occurrenceId?,U(reserveId),U(occurrenceId)`，指同活动既有预留和固定支出实例。需要分期时拆成各期义务 |
| T:payment | `sourceKind=EVENT/OTHER_TREAT/ACTIVITY_SPLIT/COMPANION,eventId?,treatId?,splitId?,companionId?,sourceRev,linkState=VALID/REVIEW/INACTIVE,activeKey?,U(B,activeKey)`。四个源 FK 恰一非空，各建 `I(B,目标Id,A)`。本人有活动级分摊时仍用 EVENT。未建立桥的账本事实也参与统计，唯一键规则见 7.3 |
| T:companion、companion_share | `payerMemberId,date,title,categoryId?,amountM,baseMinor?,rateId?,mode,deletedAt?`，`I(date,payerMemberId)`。分配 `K(companionId,memberId),position,weight?,minor,baseMinor?`。独立付款不写本人账户。允许本人完全不参与 |
| 活动级 activity_split、activity_split_share | 前缀 T 引用 **activities**，不依赖 trip。`eventId?,name,categoryId?,payerKey,payerFriendId?,date,amountM,baseMinor,mode,deletedAt?,U(B,eventId),I(payerFriendId)`。明细 `K(splitId,partyKey),friendId?,position,weight?,minor,baseMinor`。只用于有正式本人往来而原互请无法表达的组合，保留必要匿名键和金额，不带旅行备注、票或行程。无 event 时必填能解释往来的名称，分类可选。本人支付金额、名称和分类读原 event，名称存当时摘要，categoryId 留空 |
| T:treat_category | `K(treatId),categoryId`，仅引用同活动且无 event 的朋友互请，未分类则无行。可独立选分类，无需先分配订单或创建 payment，清旅行不影响原 treat |
| T:allocation | `paymentId,obligationId,originalMinor,obligationMinor,baseMinor?,rateId?,status,sourceRev,U(paymentId,obligationId),I(obligationId)`。同时表达占用多少原款、结清多少订单币和分摊多少本位币。付款只作一次事实，订单多对多由此连接 |
| T:paid_claim、claim_match | `obligationId,amountM,baseMinor?,payerMemberId?,paidDate?,evidenceId?,state=DECLARED/MATCHED/DISPUTED/VOID`。`claim_match K(claimId,allocationId),obligationMinor`，只许同义务，双方累计不超额。已付声明只取尚未匹配部分 |
| T:cost_slice、allocation_share | `cost_slice.allocationId?/obligationId?,localDate?,nightId?,visitId?,placeId?,placeRevisionId?,weight,minor,baseMinor?,I(localDate),I(B,placeId,A)`。计划切片与实际切片区分，切片金额为来源币，按切片与成员交叉汇总时再以同一守恒规则分格，禁止两张明细表直接相乘。`allocation_share K(allocationId,memberId),originalMinor,baseMinor?`。同一原款分多项目且参与人不同，保留项目×成员交叉金额 |
| B:activity_refund、activity_refund_share | `activity_refund K(refundEventId),originalEventId,sequence?,method=LEGACY/AUTO/ASSIGNED,policyVersion,sourceRevision,allocationRev,confirmedAt?,U(originalEventId,sequence)`。两笔 event 均为同账本 FK，原消费与 settlement 交叉核验。`activity_refund_share K(refundEventId,partyKey),friendId?,position,originalMinor,baseMinor`，partyKey 为 ME、朋友或必要匿名键。分配依附原消费，无 trip 前提。关闭或清旅行保留账本及正式往来依据，不留匿名者的旅行身份资料 |
| T:refund_link、refund_part | `paymentId,refundEventId?,externalRefundId?,state=EXPECTED/PENDING/CONFIRMED/VOID,amountM,accountM?,baseMinor?,date?,rateId?,linkState=VALID/REVIEW/INACTIVE,activeKey?,U(B,activeKey),I(B,refundEventId,A),I(B,externalRefundId,A),I(paymentId)`。本人到账以原退款 event 为准，朋友非账本退回用全账本唯一 ID，两类来源互斥。仅预期且尚无来源可两者皆空，此时 linkState=INACTIVE，预期仍列在待退，VOID 也必须 INACTIVE。明细 `K(refundId,sliceKey,partyKey),allocationId?,originalMinor,baseMinor?`，可指定未分配桶。对活动级朋友代付需保留的退款用同结构 `activity_other_refund / activity_other_refund_share` 引用独立 treat 或 activity_split，旅行只引用该退款 |
| B:rate_quote | `fromCurrency,toCurrency,rateDecimal,rateDate,requestedDate,source,kind=REFERENCE/MANUAL/CONFIRMED,observedAt`。不可变，`I(fromCurrency,toCurrency,rateDate)`。订单与估算引用，正式结算仍用现有事实 |
| T:day_budget_open | `K(dayId,basis),asOf,limitMinor?,actualMinor,unbookedMinor,dueMinor,daysLeft,sourceRevision,unknownCount`，`coverageJson` 存日初已扣义务的紧凑值列表 `(itemUid,bucket,minor?,coveredMinor)`。只保存重建时必需的期初依据，不另建逐项投影表。用于区分日内自由消费和付款搬移 |

**从估价到结清**　每个生效 cost 只有一套计价依据。报价阶段按付款安排生成一组 ESTIMATE 义务。SINGLE 一人付，EACH 为每位受益人各建一条由其自己支付预计份额的义务，CUSTOM 按付款人及其覆盖份额分行，UNKNOWN 保留未知付款人。portionKey 在同一报价中稳定区分各笔。报价只定总价，按期次/付款人求和必须等于已知总价，行内 expected_share 合计等于该行金额，受益人与付款人分开。只对已发生的那部分结清，剩余行继续预计，不能同时加报价。确认预订时在同一事务将被替代的旧义务置 VOID，按新合同总价核对订金、尾款和加收，已匹配实付须重新指定到新期次，旧 quote 保留作基线。变更或取消时冻结旧条款，未豁免金额独立留在 OPEN，已关闭的期次不因退款重开。付款是实际发生的金额，义务是尚需对照的金额。金额不同时由本人选“部分付款”或“本次结清”，记录最终差额和原因。

付款状态按有效期次派生为未付、部分、已付或待核，另列已付未入账、待退、部分退和已退。多期按各自付款人和份额计算，不用订单整单比例重分已付部分。预留仅表示本人资金，不能从全团金额或本人承担额推定。付款发生的预算日归属优先用已确认本地日期，原账本日期和结算日不回写。跨时区原流水只有日期时不构造虚假 Instant。

### 7.3 从来源决定唯一付款及份额

1. 先取该活动每项可见 EXPENSE（键 E + eventId）和对应活动所有可见的确认组成（键 F + componentId，默认本人独担）。读取同 event 的有效 treat、activity_split 或 event_share，三者互斥。未分摊的本人款归 ME。其余加独立有效朋友互请（T + treatId）、无 event 的活动扩展（S + splitId）、有效同行人款（C + companionId）。每个键一次。payment 只是指针，不再加一次。退款为原款的负调整。活动已有历史互请与无节点实付无需补造订单。
2. 本人付款必须走 `newEntryDraft → previewEntry → commitEntryReview / writeChange`，录入活动、商户、分类、账户、金额、付款日期、小票和可选预留，附旅行目标上下文。已有支出可反向关联。不属于本活动的支出先单独预览转入及月预算影响。不能跨活动拆一笔，不能从文件声明直接扣款。全局加号仅建议精确分店和日期匹配的节点，多次到访须本人选。小票商品明细保留既有 receipt 路径。
3. 本人参与且原互请可表达时复用它。本人替匿名者付且没有正式朋友关系时，使用 `T:event_share K(eventId,memberId),position,weight?,minor,baseMinor`，与原互请及 activity_split 互斥。朋友仅为自己、为其他人付款或匿名代付无已建本人往来时用 companion。付款人可以不在受益集合。涉及我与已建朋友的实际分摊但有匿名人、付款人不消费等旧模型无法表达时用 activity_split。对 ME 与该朋友的净关系按 `我付时该朋友净份额 − 该朋友付时 ME 净份额` 投影。朋友彼此不建债务。普通详情、好友历史、`friendChanges` 与确认预览需同读。匿名键与 member 通过 `T:party_map K(partyKey),memberId,U(memberId)` 绑定，清旅行后活动级记录仍可解释。
4. 同一付款从独立记录改为已有互请，须本人确认对应，事务内重键关联、迁移或重算份额、注销独立事实，不能靠同日同额合并。本人支出改记朋友代付必须另行处理账本原款。转账、预留、待付和退回中的款不创建新消费。统计列出记录不全的成员，全团仅代表已记录范围。
5. 按人数、精确原币金额或比例拆分。`domain/activity/Allocation.kt apportion / apportionWithTail` 用最大余数、原参与顺序或指定尾差人。金额和须等于原款，比例恰为 100%，按保存顺序冻结已付份额。原币分完按原币份额分本位，比例指定尾差沿既有规则。各人支付之和 = 各人承担之和（含待归人调整）= 同范围全团合计。重排、退出和改备注不重新分配。
6. 多项分配对原款、每名参与人的原始份额都设上限，先扣明确指定格，再按剩余份额逐项比例分配，末项接余。行和等项目分配，列和加未分配等每人份额，本位币同样守恒。退款另按原分配格反向冲减，**净分配不得挪用已退的原款**。显示未分配余额，不能将整单总额重复放在每个点。各口径按对应付款或净份额归集分类，分类保留原流水，明细按地点切分不重分类。朋友付款缺分类时单列未分类。独立费用组成只进总计，分类差额单列对账。
7. `payment.activeKey` 取无歧义元组编码 `(sourceKind,sourceId)`，EVENT、OTHER_TREAT 等来源身份在 B 内唯一，新增仅 T 内唯一的独立来源须再含 A。`refund_link.activeKey` 对真实来源取 `(EVENT,refundEventId)` 或 `(EXTERNAL,externalRefundId)`。有源且有效的 VALID 与 REVIEW 都必须占键，只有 VALID 计入有效分配，退款还须 CONFIRMED。INACTIVE、已作废或无源的预期退款不占键，保留原来源字段及分配历史。无源预期以自身 uid 去重，关联实际退款时优先更新原条并占键。账本净额始终按当前原款计算，待核不等于账本退款消失。
8. 改额、结算、转账转换、转活动、解绑、回收与恢复均在写事务按最终态校验。原额不足覆盖时重新分配或转 REVIEW，失效的 allocation、claim_match、refund_part 与切片不参与统计。声明对应流水失效则转 DISPUTED 待核，不自动重计未入账、重新催付或恢复预留。删除安排不删除流水。回收置 INACTIVE，恢复先查当前归属、成员、金额和唯一键，冲突不抢占。
9. 转活动先预览两边订单、互请、退款、预留与分配。事务内**先释放旧退款键，再释放旧付款键**，历史桥和明细留原 T，标 INACTIVE。调用原账本逻辑移原款及关联退款，再按新活动明确选择的义务建或重用新付款桥，再接退款。只改账本归属可不建新桥。不能把原旅行的订单和匿名成员直接迁入另一旅行。源事件关联的 activity_split 只有一份，转入时明确重新映射或解除，旧分摊作为历史值保留，不能插入第二份占用同 eventId 的活动级行。event_share 同样核对。已分配退款跟原款复核受益人，禁止旧成员混入新账。撤销/转回也先释放后占，后续冲突整批回滚，不能靠延迟外键绕过唯一索引。
10. 例，东京的 E1 订金 10,000 已退 R1 2,000，改归北海道并确认关联新订单。东京旧桥均无 activeKey，北海道占两个不同的真实来源键，东京该笔净额 0，北海道净额 8,000。重复提交无第二份，撤销成功时互换。`EntryLifecycleRepository.kt purgeEntryGroup` 前按 B 和源 ID 找全活动里的有效与历史桥，子项先解，连同退款和分摊依据清理，不能令永久清理受阻或指向已清空的 event。

### 7.4 退款、外币与预留

**已确认的共同规则（D2）**　普通活动和旅行活动新增部分退款默认按各自尚未退回的承担份额分配，可逐笔指定受益人和金额。历史退款保持原状，可主动核对调整。`prepareRefund` 的原币与累计上限继续有效，含待确认在内的退款原币累计不超过原款。允许到账账户币不同。预计退款不冲账，待确认仅占可退上限，确认后按实际到账和本位金额入统计。

1. 从原款冻结的参与人、顺序和原币份额出发。首次确认分配时在事务内为该原款分配递增 sequence，以确认顺序而非后改的退款日期重放。待确认可保存受益意向，sequence 可空，正式确认重算预览。各人剩余 `rᵢ = 原份额 − 之前已确认归给该人的原币退款`。指定时先校验受益人及上限，指定总额须等于本次退款。默认用 `apportion(本次原币退款,r)`，最大余数同分时按原存顺序分尾差。按本次分得的原币额分本位退款，尾差同规，实收账户金额仅在原结算出现一次。原分摊为零者不自动获分，原币全退后全部往来清零，本位汇兑差归付款人。
2. 退款事实只冲原付款一次。本人实付按 `netExpense`，全团按同笔净额，本人承担按 ME 净份额。本人代付时各朋友净份额进“我替他付”，朋友代付时只取 ME 净份额进“他替我付”。`activity_refund_share` 是账本分摊权威，`refund_part` 仅把同一份额按项目切开，列合计必须等于各人退款，未分配项目单列。指定项目与指定人交叉不足时先核对可退格，不越格或重复扣。无本人流水的朋友代付按 activity_other_refund 同算法，同行人独立款在旅行内算，禁止写本人退款 event。
3. 迁移时给有互请的旧活动已到账退款标记 LEGACY，不改原额或旧统计，不补个人份额。没有实际分摊的本人独付仍按原净额全部归本人。旧库未存确认顺序时将旧项放在新增项之前，按原退款日和稳定 ID 给出核对顺序，标为历史排序而不虚构确认时刻。已确认但未归人的金额作为负调整单列，全团与实付照常净计，往来仍按未因该笔减过的份额，个人承担注明待核。新退款按账面尚未归人冲减的余额比例计算，不暗分旧款，累计仍受真实剩余原款上限约束。旧款主动核对后才把该笔换为明确分配，并预览后续受影响项。旧待确认记录保持原状，首次确认到账时预览新规则并由本人核实。原币全退始终清往来，即使仍有历史未分配项也不留虚假欠额。
4. 退款改额、改受益人、撤销、回收、恢复、核实旧款、原款改分摊或换活动时按 sequence 重放受影响后缀。AUTO 重新按剩余分配，ASSIGNED 保留指定，超出新余额或成员变更先列冲突，不默改。删除停用、恢复沿原顺序，历史改分配保留审计。原退款和分配的永久清理必须先预演剩余链，自动清理已回收退款仅移除已停用的分配，不能重复冲减。原款、退款及分摊修订、后续分配和旅行分配同事务校验，连带刷新 `balanceTreats / friendBalances / friendChanges`、明细、分类、地图与预算。命令整批撤销若有后续依赖则先阻止，用户单独改退则走重算预览。
5. 我付酒店 40,000，两人平分。确认退 10,000 后双方各 15,000，实付/承担/全团为 30,000 / 15,000 / 30,000，我替朋友付 15,000。从均分退款的结果继续，再指定朋友退 6,000，双方剩 15,000 / 9,000。再默认退 4,000，按 15∶9 分 2,500 / 1,500，双方剩 12,500 / 7,500。若撤回中间的 6,000，末次重算各退 2,000，双方剩 13,000。另一分支若第一笔 10,000 全指定给朋友，则剩 20,000 / 10,000，再退 6,000 按 2∶1 减 4,000 / 2,000，剩 16,000 / 8,000。若原 10,000 为旧未分配款，则未核对前原互请仍为 20,000，单列 −10,000。另例剩余各 1 日元再退 1，原排序第一人获 1。

已支付覆盖额按原付款判断。退款不重开尾款，确需重付另建义务。取消保留已付未退，原款内含的取消费只作归因，另收才加新款。

- 正式结算重估部分需重算原款分摊的本位金额。现有 `CurrencyTransactions.kt confirmSettlement` 单独改 event、settlement、postings 和 revision，必须一并处理原互请、退款份额与分配，防止变更后仍读旧 baseMinor。
- 汇兑差应与 `netExpense` 一致，账本本位净值可负，禁止截零。退款及份额明细与原预算口径无关，切换显示不触发再分配。
- 按已确认的默认分配规则，假设消费 USD 100.00（10,000 美分），账户扣 CNY 720.00（72,000 分），本位 JPY 15,000。项目甲、乙按 60/40 分得 9,000/6,000 日元。两人平分。退款 USD 20.00 指向甲，实际到账另一日元账户 2,900。待退时仍 15,000，确认后净额 12,100，甲 6,100、乙 6,000，每人承担 6,050，本人实付 12,100、替朋友承担 6,050。若后续全额退完且总到账 14,900，往来归零，付款人留汇兑差 100。退款按到账日看现金，账本净消费冲回购买日。
- `domain/model/Money.kt:10` 现仅 JPY/CNY/USD，`data/repository/ReferenceRates.kt FrankfurterTransport` 为参考来源。按[第一阶段第七节](travel-feasibility.md#七费用与账本一致性)采用具版本的币种精度表，增加 THB/SGD/IDR/MYR/PHP 两位及 VND 零位，金额显示以代码消歧。原币、订单币、账户币、本位分别存最小单位，用十进制换算，估算建议最终金额 HALF_UP 一次后分配，正式以账本确认值为准。不刷新历史折算。缺汇率按币种单列且标明合计不全。同步审计账户及转账、分摊、退款、信用卡与账单、CSV、小票、`data/files/FileProtocols.kt`、备份、命令 schema 和工作台校验。VND 自动汇率源待验证。
- `BudgetProjection.kt budgetProjection / budgetHeadline` 与 `ActivityProjection.reserveRemaining` 仍是月预算和预留的依据。关联预留与固定支出须同一活动、实例、币种折算和预留月份一致，使用已有 `activity_reserves.occurrenceId` 唯一关系。同月固定待付先算，关联预留只扣超过部分。跨月或多期先预览拆期/移期，不能另扣旅行估算。支付走 `LedgerRepository.kt:221–232` 和 `RecurrenceRepository.commitOccurrencePayment`，同一 event 同一 reserve 的 `reserve_uses` 只写一次。当前表单一次选一预留/实例，合付可分配多个项目，若要同时消费多个预留须扩展现有提交模型并逐项校验总和不超实付。未扩展前不能自动多释放。未使用的差额另行释放，退款不自动重占。`excludeMonthly` 和流水 `budgetExcluded` 继续生效，账户与债务现金影响仍保留。

### 7.5 预算公式与可复算样例

持久 `budgetBasis=ME_PAID/ME_SHARE/GROUP`，临时对照只切读模型。修改口径预览新旧数字，可同时改活动上限，绝不自动乘除。计划“2 人每人 150,000”存单位与人数，确认改全团才是 300,000。金额按本人付款、本人净份额、整团一次分别投影 **每条** 实际或未发生项。付款人未知影响实付预测，分摊未知影响承担，整单已知仍可进全团。未设上限时只给费用，缺项不得伪造精确剩余。

| 记号 | 如何形成 |
|---|---|
| X 已花 | 7.3 唯一有效净事实，含未关联项目的实际消费。本人实付必须逐分等于 `activitySpent` |
| U 已付未入账 | 本人核实的已付声明扣匹配 allocation，同行人正式独立款视为已有事实。疑似与未分配流水重复时需确认同笔或独立，未决金额单列，不同时加两遍 |
| D 确定待付 | 有效承诺尚欠的部分。逐期订单币原额减已覆盖的有效原付款与未匹配声明，已免除或结清为 0。总价和分期不能相加 |
| E 其他预计 | 生效且未被订单或付款替代的估算。一次结清即关闭原估算，即使实付更少。部分支付仅留未覆盖部分。落选方案、未排收藏和已跳过的自由项不计 |

预算 B₀。已花后余额 `B₀−X`，自由额度 `B₀−X−U−D`，按计划还能安排 `B₀−X−U−D−E`，预计总额 `X+U+D+E`。超支显示负数。付款人或汇率与假设不同可改变预测。未定价格和覆盖冲突单列，不能把预计当作首页月预算占用。

| 两人，预算 150,000 日元 | 本人实付 / 剩余 | 本人承担 / 剩余 | 全团 / 剩余 |
|---|---:|---:|---:|
| 我付酒店 40,000，朋友付晚餐 10,000，两项对半，我自购 8,000 | 48,000 / 102,000 | 33,000 / 117,000 | 58,000 / 92,000 |
| 朋友另自购 12,000 | 48,000 / 102,000 | 33,000 / 117,000 | 70,000 / 80,000 |

若朋友付的晚餐选择餐饮分类，餐饮实际按本人实付、本人承担、全团分别计 0 / 5,000 / 10,000。若只是计划每人 5,000，各付各的，则两条估算各 5,000，三口径预计分别为 5,000 / 5,000 / 10,000。我先实际支付自己一份，X 为 5,000 / 5,000 / 5,000，E 为 0 / 0 / 5,000，预测不变。两种情景不可叠加。

第二行朋友支付 22,000，承担 37,000。两列参与人总和均为 70,000。我的互请差额 20,000 − 5,000 = 15,000。若朋友又替无本人份额的第三人付 3,000，全团变 73,000，朋友实付 25,000，第三人承担 3,000，本人账户和差额都不变。

| 一人，预算 180,000 日元 | X | U | D | E | 已花后 / 自由 / 按计划剩余 |
|---|---:|---:|---:|---:|---:|
| 机票 30,000、酒店订金 10,000、门票已付 3,000。酒店余 35,000、门票余 5,000。交通餐饮购物 15,000+25,000+20,000 | 43,000 | 0 | 40,000 | 60,000 | 137,000 / 97,000 / 37,000 |
| 酒店尾款已核实但无对应流水 | 43,000 | 35,000 | 5,000 | 60,000 | 137,000 / 97,000 / 37,000 |
| 一笔 40,000 同付酒店和门票，分配 35,000 + 5,000 并核销声明 | 83,000 | 0 | 0 | 60,000 | 97,000 / 97,000 / 37,000 |
| 新增估算 8,000 | 83,000 | 0 | 0 | 68,000 | 97,000 / 97,000 / 29,000 |

前三行预测均 143,000。若酒店尾款同月已关联 35,000 固定支出和 35,000 预留，月预算待付只扣 35,000，实付时按确认核销。酒店合计 45,000 按三晚各 15,000，1 月 15 日订金和 2 月 8 日付款各留真实日期。退 5,000 不复活应付。若 40,000 的原流水已在 X，关联时只移动归属，不再增加 X。

**每日自由额度**　当地日初冻结各口径的自由额和已覆盖项目，除以含当天的剩余天数分配最小单位，余数按日期顺序。今天可花 = 当日初份额 − 今天新增自由净消费，日初已经扣过的尾款和声明转入账不再扣，超出原覆盖的部分才扣。例如自由额 97,000 剩 4 天，每日 24,250。付预留尾款再自由购物 2,380，今日余 21,870。当天新承诺按同一自由额变动计算，避免再扣同一笔。无日初记录时用可追溯变更重建，证据不足标当前估算，不能假称日初。

**趋势**　取完整旅行日可变净额均值，外推未完日，今天取已发生和日均较大者，替代这些日子的可变估算。已付固定项、剩余承诺和未入账只加一次，尚无完整日用计划。

**费用归属**　按支付日列真实支出与退款，使用日列 cost_slice，未分配日另列。地点依明确切片、已确认分店、获准捕获位置依次择一。余款在无地点桶，金额总和含无地点须与同口径 X 相等。小票可追原单，消费不生成到访。

<a id="travel-8"></a>

## 8. 地图、附近、交通来源与服务计量

### 8.1 数据能用在哪里

每次读出执行 `project(purpose, targetService, objectVersion, fieldMask)`。来源至少区分本人独立输入、前台定位、自有订单、商户历史、开放数据、Google Places、地图点击、在线路线、外部材料及 AI 推算。字段分存 `origin,providerTermsRef,uses,decisionVersion,attribution`。uses 表示本产品按已确认风险选择允许的用途，不能用作供应商授权证明。分开表示本地显示、长期保存、本人全备份、派生计算、指定地图展示、跨服务、剪贴板、可编辑包、云端、日历和公开发布。关联显示归属、作者及时间。衍生值取各项产品允许用途的交集，另保留各来源的许可与冲突标记，导入声明不能提高本机策略上限。原始返回、日志、分析事件、崩溃报告和导出文件都受此规则约束。

| 来源 | 存储和消费边界 |
|---|---|
| 本人独立资料、订单、照片及获授权分店 | 按选择和隐私范围使用。检查原件中的第三方内容和定位。允许的自有入口可外跳或导出。点选、改名或确认不能自动改变来源 |
| 已保存的 Google 地点（D1 已确认） | 可用于本机、本人完整 `.yohaku`、`.yohaku-trip`、云端办理、PDF、图片和静态只读行程分享。沿用已取得的同一套店名、位置与资料，按目的勾选，不因 Google 来源强制匿名或要求另录。按 [Places 政策](https://developers.google.com/maps/documentation/places/web-service/policies)、[服务特约](https://cloud.google.com/maps-platform/terms/maps-service-terms)和[通用条款](https://cloud.google.com/maps-platform/terms)，ID 可长期存，适用的坐标例外有 30 日限制。永久保存、交给工作台和分发给他人存在存储及分发条款冲突。用户已选择承担上述用途的风险，未获得供应商额外授权 |
| Google 搜索、路线和其他受限服务 | 只在允许的服务、地图和当前会话中显示，保留 Google Maps 标识、作者、链接、法律和隐私入口。未获准的派生费用、矩阵、排序、行政区计算、路径等不落计划/日志。不能把 Google 返回的坐标送往 Yahoo、天气、开放路由或 NAVITIME，亦不能自动写商户地图。地图长按的永久落针授权需另核 |
| 开放交通、天气及其他材料 | 按数据集许可、版期、展示、加工、再分发、署名分别判定。截图和云端结果继承原来源限制。禁止混图时用独立的合规详情或自有示意。其他来源无权携带的字段仅保留获准引用，不能暗中复制地址或逼用户另录 |

**按用途收窄**　上述选择仅针对已保存地点，字段可含已取得的名称、地址、坐标、营业、类别、评分、评价和照片等。完整备份保留全部。旅行包只带选中版本所需对象，工作台只带任务范围，图文与链接只含预览成品。每个出口单独执行用途投影并经本人确认，列出地点数、敏感项、缺项与第三方条款风险。住宅、私人位置、票码、身份、订单号、私密附件和备注默认不外发。照片及评价选择时附作者和来源，文件保留结构化署名，渲染时就近显示。未选、缺失或另有权利障碍的字段才留缺项，不能从隐藏副本补带。不扩至批量抓取、下载底图、Routes 数据、训练、日历或任意跨服务传递，工作台也不能转送给外部路由、天气或其他地图。既有用量门槛不变。

同一 Google 地点可在本人离线计划中显示历史资料，旧营业时段不代表当前营业状态。可复制的自有地址、电话和官网使用对应明确动作，受限外传单独判断。Google 归属不得被面板遮盖，照片作者、评价作者及来源就近呈现。个人内容与供应方资料分区，遵守[跨地图限制](https://cloud.google.com/maps-platform/terms)和[路线政策](https://developers.google.com/maps/documentation/routes/policies)。

### 8.2 请求、地图与外跳

- `ui/features/PlacePicker.kt / PlaceMapTheme.kt` 的 MapLibre/OpenFreeMap 留给商户。旅行另设 `MapPort`，优先原生 Google Maps 普通地图、无 map ID、本地样式和普通标记。SDK、Play services、结算或权限不满足时列表与票据继续可用。没有整城离线底图、持续 GPS 或应用内转向导航。
- `MapSelection` 含选中日期集合、节点或边、视野、面板高度、图层、组、中心与筛选。图层区分行程、路线、酒店、机场/站、未排、跳过、到访与消费。远距按城市和区域聚合，同地点按日、序号展开。列表点选聚焦，图钉滚到同一节点，边打开移动编辑。只在明确选择时改变用户视野。逐段有获准路径才画实线，无路径以获准端点虚线示意，飞机用示意弧，缺坐标留列表。接驳、换乘点、乘坐段分别投影，距离绝不取示意线长度。
- `platform/ForegroundLocation.kt CurrentLocationSource.currentFix` 只用于明确选择本人位置，前台拒绝仍可用异地中心、住宿、站点、收藏、节点、长按或可见区域。中心来源与精度随请求检查。类型附近用圆心、300/500/1000 米或自定合法半径、距离或热度。关键词用 Text Search，显示真实限制形状。移动后点“搜索此区域”才重查。按[第一阶段第三节](travel-feasibility.md#三原生地图三主题与地点服务)，Nearby 不直接提供 openNow，关键词矩形与圆形偏好不同。严格圆内且营业中未验证，不能偷换范围。当地未来日期用特例覆盖，远期周表仅参考。
- 名称补全按会话，地址/坐标/关键词区分。列表最小字段，详情按需取评分、数量、时间、电话官网。展开评价单独取作者和正文，照片可见才取图。优先使用受应用与 API 限制的 Android SDK，统一在本机检查请求。只有支持移动端受限调用且验证限制有效的接口才考虑直连。临时结果可直接插入、替换或收藏，按第 5 节预览绕行，选择后才永久建档。营业时段未知不筛成营业中，直线距离与路线长度分开。
- 设备分别记住“查看地点”和“查路线”的默认服务，初始 Google，允许临时切换。[Google Maps URLs](https://developers.google.com/maps/documentation/urls/get-started) 用 search 或 dir，必要时关联合法地点 ID。仅从独立且资料获准的行程、订单入口跳 [Yahoo!マップ](https://map.yahoo.co.jp/blog/archives/20220218_map_urlspec.html)，优先本人关联的设施分享链接，再用名称/分店搜索，仅坐标用 `/place` 落针，不把地图中心当详情。`/route/train|walk|car` 保留上下车点和出口。仅有 Google 引用时可另关联 Yahoo 设施链接，Google 地图和结果上不直链竞品。
- 现在出发让目标应用处理位置，确需起点先让本人选择或授权。HTTPS VIEW 按组件编码，优先可处理应用，否则网页。只传必要端点，不带费用或预约号。设备暂存最近发起的区间和修订作为回传建议，收到文字、短链或截图仍按 10、12 办理。原生唤端、缺应用和日文站名需设备验证。

### 8.3 自动交通与环境

`RouteQuery` 包含获准端点及来源、站点/出口、当地出发或到达条件、方式、步行偏好、人数和票种。`RouteAnswer` 逐段给时间质量（时刻表/平均/估算/未知）、乘车、等待、步行、距离、适用日期、票价、路径、许可和缺项。选择器先验授权、地区/运营方、日期、可用字段及费用。其他有覆盖地区的 [Routes 公交](https://developers.google.com/maps/documentation/routes/transit-route) 按相邻点查询，超窗口或缺全程价单列。不能拿今日替未来。日本按 [Google FAQ](https://developers.google.com/maps/faq#transit_directions_countries) 排除其公交合作方。驾车与步行、骑行各验覆盖，出租车不能凭驾车时间推定车费。

**在线比较**　基础驾车按[平均通行条件](https://developers.google.com/maps/documentation/routes/config_trade_offs)计算，不发出发或到达时间，不代表实时路况。步行与骑行可按可用出发时间查询，公交可二选一指定出发或到达时间。比较新增一站时，起点为前站与候选，终点为候选与后站。按矩阵索引取得原程和两段绕行时长，不依赖回包顺序。替换有效中途站时，使用起点列表 [前站、原站、候选] 和终点列表 [原站、候选、后站]，以经候选的两段合计减去经原站的两段合计。任一必要段缺失时标为无法比较，不把缺段当作零。

**日本班表子库**　使用与账本隔离、可换版本的只读文件。`dataset(sourceId,version,operator,region,agencyZone,validFrom,validTo,licenseUri,licenseVersion,uses,attribution,checkedAt,sha256,features)` 以来源和版本为键。下列各表的键均带该前缀。`stop(stopId,parent?,lat?,lon?)`、`route(routeId,mode)`、`service_day(serviceId,date,runs)`、`run(tripId,routeId,serviceId,shapeId?)`、`stop_time(tripId,seq,stopId,arrivalSec,departureSec,pickup,dropoff)`、`transfer(from,to,minSec,restrictions)`、`fare(ruleId,scope,medium,priceM,conditions)`、`shape(shapeId,seq,point,distance?)`。主键分别取 stopId、routeId、(serviceId,date)、tripId、(tripId,seq)、(from,to,restrictions)、ruleId、(shapeId,seq)。按站+出发秒、运行日+服务、车次+站序索引。按数据源登记更新方式与有效期，支持本机选择授权班表包、有再分发许可的随包安装或获准原站直连。安装运营方公共数据集不解析用户的旅行材料。导入先校许可、摘要与可用期，再原子换活动版本，旧查询固定旧版至完成。账本只保留获准计划字段与来源，不将整个数据集装入备份。

按 [GTFS Schedule](https://gtfs.org/documentation/schedule/reference/) 合并常规运行日和例外，以运营方时区服务日正午减 12 小时为基准，保留超过 24:00 的秒值，查凌晨也查前一服务日。按换乘轮数推进最早可达标签，考虑候车、上下客、站台、真实换乘边和末班车，记录前驱回溯步骤。票价单独匹配运营方、区间、联票规则、IC/现金和席别。缺规则只报已知段。获准 shape 按站序裁切，没有步行路网只报站到站。跨源站点显式映射，不凭同名或相近坐标虚构换乘。

候选及证据见[第一阶段第五节](travel-feasibility.md#日本候选逐一核验)。岩宇地区 CC BY 班表可作区域候选，东京 Metro、函馆市电分别核 ODPT 与具体许可。札幌—小樽 JR、地方巴士和东南亚覆盖仍待验。NAVITIME 个人市场版铁路平均时间、巴士及铁路时刻表限制、端点来源、禁缓存和带宽费用使该渠道当前关闭。缺数据提供手填、原件、外跳和稍后重查，均不能作为自动查询已完成的证据。

**天气与日照**　单独缓存 `forecast(provider,locationKey,localDate,zone,weatherCode,temperatureRange,rainProbability?,fetchedAt,validUntil,attribution)`，按 4.4 的城市中心或所选地点的独立坐标切换，分别检查天气外传与本地日照权限，位置版本、时区或授权变化即重核。用城市替代具体景点时明确为城市级估算，按字段检查预报窗口。个人用途候选 [Open-Meteo](https://open-meteo.com/en/terms) 按各时段及加权单位计量，超窗待查，禁未经授权公开转发。仅以获准独立坐标按当地日用本地天文算法算升落，注明估算和当日无事件，支持与拍摄时段比较。天气实况、路况和临时缓存不随全备份，不能从旧缓存生成“最新”预报。

### 8.4 本机用量管理与免费限制

**2026-12-29 决策更新**　Places API (New)、Routes API 的路线及矩阵采用本机月度估算和非阻断提醒。各项请求照常计数，不按月额度推算日限，不因缺少供应商硬上限、缺少外部基数或达到免费量拒绝地点或路线请求。超额可能产生费用。其余服务独立判断。余量不部署计量代理，设备直接调用经过验证的供应商接口。账户尚未实际核验。计数覆盖同一安装的所有旅行和账本，不能代表同一结算账号的所有项目、设备或其他安装。依据[结算范围](https://developers.google.com/maps/billing-and-pricing/overview)、[供应商配额与限制](https://developers.google.com/maps/billing-and-pricing/manage-costs)及[Android SDK 结算说明](https://developers.google.com/maps/documentation/android-sdk/usage-and-billing)，把本机统计、供应商限制与最终账单分开。

下表由手机保存在独立于账本的私有持久存储，排除在系统自动恢复和 `.yohaku`、旅行包、工作台上下文之外。切换账本、覆盖恢复账本和应用升级保留本机已耗记录。服务用量页面展示可核实的来源和时间，不能用刷新页面冒充核对账单。

| 本机数据 | 用途 |
|---|---|
| service_policy | 按供应商、结算范围别名、SKU、版本、方法与字段集记录单位、周期时区、免费上限或无限档、已验证供应商限制、本机分配上限、安全余量、有效期与是否启用 |
| usage_bucket | 按范围、SKU、日或月等周期起点保存本机请求次数、已发估计单位、在途预留、可选已核实基数及其覆盖水位、可信状态和更新时间。保留同时适用的日限、月限和带宽限 |
| usage_request、usage_item | 以 `operationId + attempt` 唯一标记一次调用，记录状态、时间、各项最大单位与归属周期。保留 RESERVED、SENT、UNKNOWN、RELEASED 及核对状态，不保留请求正文、地址、照片或密钥 |

1. **配置。** 普通原生底图单独核实，无 map ID，隔离街景与收费能力。按包名、签名及 API 限定密钥。Debug 和 Release 的构建文件分开，同一服务可用一把仅授权两组应用身份的密钥。底图、Places 与 Routes 三把密钥彼此独立。密钥分离不产生新免费额度。优先原生 SDK。对允许直连的 Web Service 依[应用限制指引](https://developers.google.com/maps/api-security-best-practices)检查错误的应用标识会被拒绝。需要服务端机密或无法限制移动端使用的能力不启用，不将高权限凭据放入 APK。
2. **计算。** 根据请求字段取最坏计费档，附近、文字、详情、评价、照片、路线、矩阵、天气分项。评价属于相应详情档，不重复分配。补全考虑会话未完成情形。分页、重试、元素及带宽分别算。8 次 7×7 矩阵为 392 个元素。SDK 内部不可见的网络流量不能冒充准确计数，注明本机可观测范围。离线日本班表不扣在线额度。
3. **限制。** 对需要硬限制的接口，先核对计费单位、可配置的供应商限制、其他项目和设备的用量上界及当前周期。可用的本机上限取已核实分配量与本机设置中较小者。预计可用量按上限扣除安全余量、已核实基数、未包含在基数内的已发估计和在途量计算。核对须有明确覆盖水位，避免重复扣或重复释放。限额计算见[实施计划第 5 节](plans/travel-implementation-plan.md#external)。若共享流量不可控、计量单位不符、仅有速率限制或无法证明剩余请求仍在免费范围内，暂停该项。预算告警和本机计数无法单独保证零费用。无计费风险的能力独立判断。
4. **发送。** 同一安装内，在一个本地事务中检查并预占所有适用周期和计费项。需要硬限制的服务在额度不足时不发。地点、路线与矩阵只给出提示。同一操作重放不重复扣。发出时转为已耗，已发请求次数与估计单位分开记录。进程中断、超时或发出状态不明时保留最大扣量，只有确认未发才释放。重试另用新 attempt。批量操作可主动缩小范围。
5. **换期与展示。** Google 月周期按 `America/Los_Angeles` 每月 1 日零点，其他服务按各自规则。时钟或跨期归属不明时暂停受影响请求。显示本机已请求、预计已用、预计剩余、上下限来源、重置和阻断原因。无限档只列可观测用量。换机、清数据、重装或首次中途启用后，不能把供应商周期当成已重置。Places 和 Routes 可基于本安装已知请求估计免费余量，须标明统计范围。其余硬限制服务旧用量无从核实时，当前周期显示未知。除非供应商约束已能独立证明全周期用量安全，否则等待核实基数或进入可信新周期，再按第 3 项判断。多设备之间不承诺原子扣减。

<a id="travel-9"></a>

## 9. 旅途助手、系统集成和交互状态

### 9.1 入口、今天和回顾

`ui/features/NativeApp.kt:173–178,320,433,440` 的 `requestEntry / BackHandler / ActivityScreen / YBottomNav` 和 `ActivityScreens.kt:33,72,117` 为接入点。普通活动保留原详情，生活列表继续按主要、其他、结束、删除分组。库与朋友同级。`life/{activityId}` 根据扩展分派，旅行详情接管底栏和占位，根切换总览、行程、地图、费用，中央加号沿用日期、地点和区间上下文。旅行内显式传活动，退出还原全局底栏。编辑、原件、面板先逐层退，根按生活、首页、通知、分享或组件来源返回。

`TripSession(B,A,source,tab,dayUid,selectedUid,scrollAnchors,camera,layers,panel,searchCenter,filters,pendingAction)` 为可重建状态。保存 ID 和必要视野，不存原件、定位或服务响应。冷启、旋转、重入和切账本先验证目标仍可见，旧回调不能选到别的账本。`MainActivity.onNewIntent` 现处理提醒，需统一接收 `singleTop` 新 Intent 和首次启动，按一次性请求 ID 防重入，未保存表单先处理。

- `TodayProjection` 以首末日所属时区定义旅行有效瞬时区间，旅行内优先本人选择日、明确在途段和当前所在日的时区，缺依据用旅行默认时区。跨时区日界重叠按当前已确认停留、在途出发日、默认日依次裁定，提供手动切日，不靠持续定位。首页仅显示可见、启用、未结束、日期内的选中旅行，重叠由本人选。增强模式另开，结束或过期撤下。`activeActivityId` 只由原默认设置改变。
- 同一投影给出行前倒计时、收藏/预订/票/清单数量、紧迫期限与缺口，途中当天、正在进行、下一站、距离时间、下一固定预约、票、附近、住宿、消费和自由额。手动到达/离开优先于推算，临时加入或迟到调用 5 的剩余重算，未影响预约无需弹确认。无下一站仍可看今天。返程未结束先给待付、未退、未关联，结束后回顾。
- 回顾按 5.4 的 baselineSnapshotId 选版，再按节点 uid 比较原计划、实际、临时和跳过。按确认 VISITED、明确本人到访的 ARRIVED 等归集，单纯 DONE 非地点任务不计。按 visit.cityId 和旅行去重生成印章、照片和世界足迹，落点仅取 4.4 允许在该地图显示的城市坐标，到访次数与不同地点数分开。距离按选用的已知段去重，区分计划估计、已用和缺段。喜欢、没去成、支出与小票可跨旅行回查。退款和补记更新现值，历史估价不变。没有日记、轨迹回放或后台采集。
- 三套主题共用领域状态、操作及可访问语义，分立的杂志、手账、小物实现各自页面、表单、菜单、筛选、选择器、弹层、空/错/加载、地图覆盖物、组件及导出模板。主题与中日语言跟账本，地点当地原文保留。系统选择器与法定署名不重绘，路径、票码、时间和危险后果优先。交互合约含离线、待核、额度耗尽、冲突与权限拒绝，不靠颜色区分。后续视觉验收按 AGENTS 的 384×832 dp、三主题、中日、窄屏与大字条件。

### 9.2 清单、提醒与日历

| 存储域 | 表与约束 |
|---|---|
| B:check_template、template_item | `kind=TODO/PACK,name`。`templateId,groupName,title,quantity,position,anchorType,offsetDays?,localTime?,bookingType?`。模板不带订单号及事实 |
| T:check_item | `kind,groupName,title,position,quantity,packedQty,doneAt?,bookingId?,dueZ?,relativeAnchor?,offsetDays?,templateItemUid?`，`I(kind,position),I(dueInstant)`。模板复用清完成与打包数量，按新日期重算相对截止，绝对订票期限不移动 |
| T:reminder_rule、calendar_scope | 规则 `scopeKey,category,target?,enabled,leadMinutes,localTime?,U(scopeKey,category,leadMinutes)`。日历意向 `K(category),selected,fieldMask`。只存计划配置，设备权限与外部行号不随包走 |
| B:travel_effect | `effectKey,generation,activityId?,kind,payloadRef?,desiredHash,state,attempts,lastError?,U(effectKey,generation),I(state,updatedAt)`。仅写可重建动作，不自动发布、付款或上传 |
| 设备私有库 | `delivery K(deviceEpoch,B,A,eventKey,triggerInstant,lead),state,scheduledAt,sentAt?`。`calendar_binding K(deviceEpoch,B,A,eventKey,calendarId),eventId?,lastLocalHash,lastExternalHash,baseFields,writeToken?,state`。`widget_binding K(widgetId),B,A?,mode`。设备库不参加业务外键和全备份 |

规则按总开关、类别、单项解析，覆盖取消、值机、集合发车、预约、退房、开售、次日首项与自定义事项。`eventKey` 使用订单分段或期限等规范事件 + 事件类型，多个入口共用一键。无订单才用节点。按事件当地时区换算触发 Instant。副作用仅保存“重算到当前状态”的请求。调度前和送达前重验代次、有效状态及权限，已过时不补发。关闭、跳过、改期、取消、结束或删除撤掉失效事件，跳过访问不抹仍有效的真实订单期限。

- `platform/ReminderCoordinator.kt:35–113` 的权限判断、失效监听和恢复前停止机制可复用，现有公开通知不可承载票据。旅行用私密通道和脱敏摘要，重启、时钟/时区改变重建。按[Android 闹钟说明](https://developer.android.com/develop/background-work/services/alarms)默认允许非精确延迟，准点资格未核不承诺。`platform/desktop/WidgetRenderer.kt render/layout` 模式另建旅行 RemoteViews，独立 PendingIntent 只带标识，打开时重查。组件仅展示下一站、出发时间、当天、查票和记账入口，不展示二维码、证件和订单号。
- [AndroidManifest.xml](../android/app/src/main/AndroidManifest.xml) 当前无日历权限及旅行分享过滤器。双向核对需按 [Calendar Provider](https://developer.android.com/identity/providers/calendar-provider) 经本人授权选择可写日历和范围，预览后写 `DTSTART/DTEND/EVENT_TIMEZONE/EVENT_END_TIMEZONE`，默认排除费用、私人备注、订单号、凭证和私密附件。日历可能同步到外部，仍执行第 8 节。按事件选择用应用或日历提醒，外部日历默认提醒无法控制时提示。
- 以写入基线比较本地、外部。仅本地变则更新同 ID，仅外部变或删除则提示采纳、保留或解绑，双方都改先对照。采纳为本地草案，不能直接改现实票。写前持久化待办，写成功再记回执，崩溃后凭目标日历、已写指纹和可用标记匹配，歧义交人选择，禁止盲插。取消可只删明确绑定事件，关闭前列保留/移除选项。恢复、更换设备或导入先核对，行号不跨设备复用。权限拒绝不影响本机安排。

<a id="travel-10"></a>

## 10. 附件、原件和资料导入

### 10.1 独立媒资关系

[MediaRepository.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/repository/MediaRepository.kt) 的 `storeMedia` 按账本/UUID 存储，`writeMedia` 绑定 event，`YohakuDao.fileReferenced`（`YohakuDatabase.kt:143`）只查 attachment_links、receipt_images 与 draft_media。扩展引用图，复用 `file_blobs(B,id,path,originalName,mime,size,checksum)`，不建虚拟流水，不把整包或原件塞进 Room 字段。

| 表 | 字段及约束 |
|---|---|
| B:asset | `fileId?,uri?,kind=DOCUMENT/TICKET/QR/PHOTO/MAIL/LINK/PROVIDER_PHOTO,originalName,mime,origin,uses,attribution?,sensitive,availability,createdAt`，`I(fileId)`。本地文件指 file_blobs，只在线入口可无文件。相同字节不同用途和署名仍分逻辑资产 |
| B:place_asset、T:asset_link | `place_asset K(placeId,assetId,role)`。`asset_link.assetId,target,role,pageFrom?,pageTo?,holderId?,segmentId?,position,U(assetId,targetKey,role,position)`。目标支持旅行、日期、节点、到访、收藏、订单、票、路段、清单及封面。每处可用不同选页。照片择封面不复制原图 |
| B:import_batch | `activityId?,localTaskId?,sourceKind,mode,state,baseRev?,submissionHash?,sourceDigest,targetKey,selectionRev,planId?,commitKey?,committedAt?,undoOf?,U(commitKey),I(activityId,state)`。无旅行也能建库内批次或创建草案。首次接收未选账本仅设备私有暂存 |
| B:import_source | `batchId,sourceUid,assetId?,sourceName,originalHash?,partHash,mime,size,sort,pageMap?,crop?,retention,remoteFileId?,U(batchId,sourceUid)`。原件与实际发送字节各有摘要。仅保留来源定位可无原件 |
| B:evidence、draft_item | 证据 `sourceId,locatorKind,page?,rect?,row?,sheet?,eventKey?,textRange?,excerpt?,origin,confidence?,uses`。草稿 `batchId,itemUid,kind,fieldsJson,issues,selected,localPatch?,baseHash?,U(batchId,itemUid)`。`draft_evidence K(itemId,fieldPath,evidenceId)`、`draft_dependency K(itemId,requiresId)`。提交后 `source_binding K(batchId,objectKey,fieldPath,evidenceId)` 保留来源，不靠临时文件路径 |
| B:asset_hold、batch_change | 持有 `K(ownerKind,ownerId,assetId),expiresAt?`，关联导入草稿、保存版本、可撤销批次与导出任务，按 ownerKind 落有 FK 的子表。变更 `K(batchId,seq),objectType,objectKey,beforeRef?,afterHash,afterRev,dependencies,commandRowRef?`，大载荷分片，命令批复用原撤销证据 |

票、二维码、原件、用户明确保留的订单 PDF 和已选服务照片保存原字节，不走普通照片优化重编码。本人旅行照片可复用既有原样/优化偏好，导出和备份校验实际保存字节。附件本身可含敏感元数据。预览和转交使用独立副本，原件与裁剪件不可混用。按 B + 摘要 + 长度核实相同文件后可共享，不跨账本复用物理路径。链接不自动下载，动态票不伪造离线文件。

**写入和删除**　先在私有、非 attachments 的 staging 流式写入、校验并关闭。遵循 `LedgerRepository.mediaWrites → db.withTransaction` 锁序。将新文件在同一文件系统移入最终唯一路径，事务写 blob、资产、引用和批次，失败只清本次新建且无人引用的文件。崩溃遗孤由启动清理核对。未完成会话须有持有记录。绝不在可回滚试算中物理删文件。`collectUnusedMediaInTransaction` 现会删除无引用文件和未知路径，须同时改成先提交引用变化、再持锁复核并回收，清理失败可续。`fileReferenced`、清理预览、完整备份和命令附件校验统一查询所有引用，含旧小票版本、地点照片、snapshot、分支、撤销及导入。最后一个持有者解除后再清 asset 和 blob。预览列仍在使用的对象，不用可漂移的引用计数决定删除。

### 10.2 所有资料入口共用一处分流

支持新建页、旅行加号、两站之间、预订/票夹、收藏直接选单份或混合多份文件，另接相册、粘贴、[系统文件选择器](https://developer.android.com/training/data-storage/shared/documents-files)、[分享](https://developer.android.com/training/sharing/receive) SEND/SEND_MULTIPLE、VIEW。先展示目标账本、旅行、日期、端点与意图，允许改投个人库、待安排或暂存。URI 授权期间复制私有副本，检查可读性、真实类型和大小。选择、粘贴和联网恢复不触发上传。

1. **只保存**　用户原图、PDF、网址等可直接关联和离线查看。地图链接可原样保存，不跟短链猜坐标。手填操作、本地日历同步、账本 CSV 与小票工作流保持独立。
2. **原生恢复**　只有通过第 11 节格式校验的 `.yohaku-trip` 可离线生成可编辑计划。`.yohaku` 路由到整体恢复。伪装或损坏的原生包明确报错，不能自动改投云端。
3. **外部提取**　文字、链接、截图、CSV、Excel、ICS、路线图、其他软件导出、扫描/文字 PDF，包括余量生成的图文 PDF，全部走云端。手机不做 OCR、PDF 文字层提取、旅行列映射或 ICS 解析。排序、追加、选页、裁剪只是确定提交范围。PDF 选页可用 [PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) 渲染所选区域后重建独立文件，提示损失文字层。去原图、未选页、批注、隐藏对象、EXIF 与定位，保存本地页码/裁剪坐标映射。整份原件仅在明确选择后传。断网可暂存或手填，恢复网络仍等本人发起。
4. **草稿**　云端中日英识别和对照，分开用户陈述、原件、推算、建议，输出未读区、冲突和证据定位。批次状态 `LOCAL → AUTHORIZED → SUBMITTED → RECEIVED → REVIEW → APPLIED → UNDONE`，也可 `REJECTED/STALE/FAILED`。可重试回相应阶段。正式应用前本机可修改、排除、补资料或暂存。来源定位与用户修订并存，未选择保留原件时明确只余证据摘要，不能再次打开原件。

整趟资料先核实名称、日期、天数，再按天、订单、交通、收藏等筛选。多张截图重叠按同一来源段、时间、连续站序和价格核对，不因相同地点删重复到访。多晚酒店、往返票多处出现去重为一个订单，重复付款只提示匹配。不同班次、方向、平假日和席别保留独立候选，选中一个再插入或替换区间，后续补页按来源与修订完善同一段。纯线路图只允许已识别的站序，缺班次、日期、票价和轨道保持未知。先还原原计划，再独立选择是否优化。

<a id="travel-11"></a>

## 11. 可编辑包、跨账本合并与静态发布

### 11.1 三种输出的合同

| 输出 | 可带内容 | 接收效果 |
|---|---|---|
| `.yohaku` | 全部账本数据库、偏好和保留文件，含事实、地点历史及本人接受的 Google 本机留存部分 | 整体替换，见 13。不能拿来分享一趟旅行 |
| `.yohaku-trip` | 一趟的选定计划、方案/版本、授权资料与可选原件 | 离线恢复、编辑或合并，保留可用凭证，不产生账本事实 |
| PDF、图片、只读链接 | 仅预览确认的版面和可发布资源 | 阅读或打印，固定生成时内容，不能自动反向写入 |

**原生格式提案 v1**　独立 ZIP，MIME 建议 `application/vnd.yohaku.trip+zip`。UTF-8，根 `manifest.json` 加清单逐项列出的文件。文件内日期、时间、货币同第 2 节。示意路径如下，尖括号为替换项。

| 路径 | 必填数据与校验 |
|---|---|
| `manifest.json` | `format=yohaku.trip,formatVersion=1,minReader,requiredFeatures[],tripUuid,exportId,exportedAt,baseRevision,baseRootHash?,rootHash,scope,selectedVersions[],activeVersionUid,entries[]`。scope 明列日期、对象类型、字段选择、附件策略及是否完整。每 entry 含 `path,kind,bytes,sha256`，不列清单自身 |
| `trip.json` | `name,startDate,endDate,defaultZone,destinations,settings,headCount,anonymousMembers,budgetBasis,budgetM?,categoryHints,reminderRules,groups`。不传账本 ID、设备设置、日历 ID 或默认记账关系 |
| `versions/<uid>.json` | `versionUid,reason,name?,capturedAt,parentUid?,planRevision,rootHash,parts[],selectedBranches,activityDatesAtCapture`，部分引用指向包内，未选祖先仅保留摘要。activeVersionUid 必须落在所选版本内 |
| `parts/<sha256>.json` | 有类型的 `objects[]`，各有 `kind,uid,revision,contentHash,baseHash?,fields,refs[],presentFields,origin,rights`。按日和共享对象拆分。历史同 uid 的不同内容以版本指向的分片决定，同一版本内唯一。`removed[]` 只列明确移除的对象和基线，缺席本身无删除含义 |
| `assets.json`、`blobs/<sha256>` | 资产描述 `uid,mime,bytes,sha256,displayName,role,links[],pages?,sensitivity,rights,attribution`，逐个指向所选 blob。相同字节只装一次。无选中附件可空清单。文件名仅显示，禁止用作解包路径 |

对象白名单含目的地、天、节点、锁定与时长、按 8.1 选择的地点资料、来源、署名、位置修订与引用、收藏分组、边/换乘、交通段、住宿与晚、预约安排、票与持有人代号、多日候选的有序成员及选中项、锚点和边端点、清单、提醒配置、估算各付款行、匿名参加人及计划份额、预算口径和相互引用。默认排除真实流水、支付与退款、互请、同行人实际消费、账户、预留使用、朋友私密身份、到访事实、命令、令牌和其他旅行。逐项选择本人照片、封面、备注、预约编号、原票、订单和附件。只保留所选版本的依赖闭包，剔除未选文件、缩略图、附件原路径和私密元数据。选择原件需说明其内含信息。不允许发原件时重制安全副本或排除。保存旧版本不可借当前记录泄露未选新资料。

**摘要与兼容**　对象摘要取 `kind,uid,presentFields,fields,refs,origin,rights` 的规范投影，按 uid 稳定排序无序集合，数组有序，区分省略与显式 null。JSON 使用第 12 节规范化，整数精确读写。分片名、entry 摘要取实际字节。版本摘要覆盖版本业务字段及排序后的分片引用，包 rootHash 覆盖去自身摘要的清单及 entries（含各版本文件摘要）。避免自引用。上传整包另取 ZIP 字节 SHA-256。摘要用于完整性和差异，不证明作者、真实性或授权。文件身份不等于业务权限。

导入先在私有 staging 流式验格式、支持特性、目录白名单、摘要、实际长度及数量，拒绝重复路径、绝对/穿越路径、链接、超出展开限额或多余文件。限额按本机可用空间及实现公布的单文件/总大小、对象数、嵌套深度执行，不能只信压缩头。再验对象类型、引用闭包、版本祖先无环、日期、时区、金额、锁定关系、资产和权利。新必需特性不支持则阻止写入并列出，旧版先在暂存区转换，不能静默丢字段。原生离线包大小与云端 100 MB 传输限制分离。预览版本、来源、天数、对应关系、敏感资料、附件数和空间后才提交。

### 11.2 合并与复制

先在目标账本按谱系、来源映射和生命周期定位。唯一在用目标才预选合并。活动已回收时只提供先按活动流程恢复再重新预览合并，或另存为新旅行。旅行已关闭时仅可明确重开再比对，或另存新旅行。结束状态不因重开旅行扩展而改变，事实保持原状。若同时回收和关闭，依次核实两者。原旅行已永久清理、多个目标或来源映射失效时不自动找回，明确独立恢复使用新谱系和新目标，不唤醒旧命令。提交时再次核实生命周期。

- `B:exchange_map K(targetKey,sourceTripUuid,kind,sourceUid),localId,localUid,acceptedHash,baselinePart?,fieldMask,acceptedRevision,retiredAt?`。对应本地对象按类型用子表校验。`B:exchange_receipt K(targetKey,exportId),rootHash,mode,batchId,selectionHash,state`，`I(sourceTripUuid,rootHash)`（另存 sourceTripUuid）。`T:exchange_base K(rootHash,partKey),payloadRef,scope,ownerBatch?` 保存导出/提交的授权投影及导入已接受字段基线。映射、基线和回执与实际写入同事务。重复文件同目标显示已处理与未选择项，不重放。同 exportId 不同摘要拒绝。另一次明确复制生成新目标身份。
- 三方输入为最后共同投影 O、当前本机 L、来件 R。按字段存在掩码，R 未提供则保留 L，L=R 或 R=O 保留，L=O 且 R 有变化可预选采用，双方改同一字段必须本人选择。多日集合、跨日归属与语义顺序（排除 rank 数字）、端点与锚点、金额和币种、时间和时区、订单与分段按原子组比较。无可信基线、同修订异内容或身份碰撞只列对照，不按时间戳覆盖。明确 tombstone 也须预览依赖再移除。部分接受只推进接受字段基线，后续可重取被排除项。
- **独立恢复** 重新建本地活动和键表，保留日期与方案，多日住宿和多段共票只各建一次。选入的原票可离线查看，导入声明及历史状态带来源待核，不自行认定仍有效。**关联已有活动** 仅在用户明确选择时，为日期范围相同、未结束且没有旅行计划的普通活动开启旅行。保留原活动身份、预算、流水和参与人，计划费用不自动匹配消费。撤销这一批仅回收本批建立的旅行和独占资料。**合并** 保留未选日期、私人备注、附件和事实。**另存方案** 只写分支及必要依赖。**按新日期复制** 明确新起止日，按选择复制收藏、计划、候选、预算、清单和提醒配置，重置完成、到访、原票和预约号、已付与预留，重验时间和可订性。跨账本分类、朋友和商户逐项人工映射，无法对应可保留匿名或未分类，币种不同先换算预览，绝不按同名绑账户或流水。
- 全部路径共用 10 的暂存、差异与批次撤销。云端回件 O 固定为提交时的投影。导入不自动开默认记账、写日历、恢复资金占用或开始派发提醒，需先核实。已选 Google 地点可直接带名称、坐标及所选资料在另一账本离线继续编辑，保留来源及下架证据。仅缺失或本人排除时用独立订单标题、原节点标题或编号占位，不覆盖目标中未导出的字段。

### 11.3 PDF、图片及静态链接

用例预设为同行行程单、个人手册、回顾，范围可到日期、项目、照片和字段。可选封面、城市、时间线、自有路线示意、地点地址与链接、交通、房型与入住时刻、天气日照、检查项、备注、凭证、印章、到访对比和费用图。价格、住宅、私人备注、同行人身份、票码、预约号及私密原件默认关闭。敏感项集中再确认。`T:publication(versionUid,generatedAt,format,scopeHash,snapshotHash,template,language,state,remoteRef?,publishedAt?,revokedAt?)` 只记本次输出身份与状态，访问令牌不入账本。发布内容从筛选后 DTO 生成，模板无权读取原库。

三主题各自版式，预先测量中日文、金额和站名时间组合，空模块不占位，手动调整封面与章节顺序后逐页预览实际成品。PDF 候选 [PdfDocument](https://developer.android.com/reference/android/graphics/pdf/PdfDocument)，链接注释能力和阅读器另验。图片分页导出。示意图与地点按 8.1 选择，可带已保存 Google 地点的店名、位置及所选照片和评价，保留署名与风险提示，禁夹带底图截图、未获准路线和未选资料。检查隐藏图层、缩略图、照片元数据、二维码、原始文件名、链接参数和图表标签。SAF 保存，`MediaFileProvider.kt` 仅对选定成品临时只读授权。

链接仅在另行预览 HTML 与资源、明确发布后生成。仅考虑支持终端用户安全授权的独立免费静态托管或现有获准服务，不另建发布服务器，也不在客户端内置服务账号凭据。托管条件参考[第一阶段第十节](travel-feasibility.md#十图文-pdf图片与静态只读链接)。每版随机路径，资源不可变，串行合并仍有效的旧发布清单，上传完成并验证后原子切换。超限或失败不替换旧版，查询相同发布 ID 再重试。内容转义、无编辑 API 或跟踪脚本。持链接者可看，不提供身份保证。可移除远端版本，已发文件与第三方副本无法收回。托管、发布服务、访问控制和带宽未证零超费时关闭链接发布，本地输出独立。

<a id="travel-12"></a>

## 12. 云端办理与双方合同

### 12.1 核对到的基线

- [手机交接说明](android-cloud-handoff-package/README.txt)、[移动端 OpenAPI](android-cloud-handoff-package/api.openapi.json)、[命令协议 v1](formats/yohaku-command-protocol-v1.md) 与 `data/cloud/CloudRepository.kt:266–295` 现以 `general`、`yohaku.command-task`、`purpose=command|monthly-review` 办理。普通命令附协议、能力、方案 schema、账本结构四件，可选 records 和用户源文件。`CommandExports.kt:12–42` 的 `RecordScope` 只有 none/dates/account，结构含账户、金融及计划等超出旅行需要的事实。
- `CommandRegistry.kt:19–36` 由适配器生成能力、catalogDigest 和 schema，限制 500 步、每个目标集合 5,000。`CommandModels.kt:11–26` 严格解析，`evidence` 现为银行流水 batch/row/sourceVersion。不能直接往现有 step 顶层塞旅行证据。`CommandRepository.receive / preview / confirm / prepareUndo` 已支持校验、试运行回滚、确认比较及历史撤销。
- `CloudApi.kt:37,99–143` 有鉴权、创建幂等、原始文件上传、下载校验及 ack。`CloudRepository.copySources` 现每任务总计最多 200 文件（含生成件），每件 `0 < bytes < 100,000,000`。`claim` 下载后仍整体读入并严格解 UTF-8。[工作台参考 service.ts](mcp-implementation-handoff-package/reference/lib/service.ts) 的 `submitResult` 收字符串，编码后上限 2,000,000 字节，general 保存 text/plain。[MCP 路由](mcp-implementation-handoff-package/reference/app/mcp/route.ts) 可分块读文件，`submit_analysis_result` 仍只能交文本。`publish_analysis_result` 另行授权。参考包并非线上完整部署，无法由此证明支持旅行。

### 12.2 能力协商与最小提交

建议沿用 API v1 鉴权和任务流程，新增**显式协商**的 `travel-v1` 资料与结果配置。旧命令和月评不变。`GET /api/v1/types` 新增 `profiles.travel-v1`，列 `contextVersions,planVersions,tripFormats,resultModes,supportedInputKinds,maxFiles,maxFileBytesExclusive,maxResultBytes,maxParts,maxPartBytes,retention,profileRevision`。协商取双方可用交集。任一端缺原生整包能力时不得承诺云端整包往返。不能改为普通任务上传全量账本。旅行与小票、流水共用既有工作台和鉴权，仅在本人确认后传输所选资料。协商失败时保留本机草稿。站点和参考端仅为兼容旧版 Android 返回 `noCharge=true`，表示余量自身不收办理附加费，不表示已核实托管费用。新版手机忽略该字段，缺省或为 `false` 均不影响办理。

**任务头提案**　`type=general`，context 中明确 `yohaku_protocol=yohaku.command-task,protocol_version=1,purpose=travel,profile=travel-v1,book_id,context_digest,submission_id,result_mode,source_files`，生成任务前确定随机 submission_id，作为初次提交身份，补件不改该创建请求。可编辑包内不加 book_id，外层任务才绑定目标账本。任务标题、说明与追加文件一并纳入出站预览。设备凭据沿用 `CloudConnectionStore` 与 `CloudApi`，不入附件或命令。

| 附件 | 拟定内容 |
|---|---|
| `yohaku-command-protocol-v1.md`、`yohaku-capabilities-v1.json`、`yohaku-command-plan-v1.schema.json` | 协商 profile 的协议说明、按任务许可筛选的已注册能力和匹配的严格 schema。手机按同版注册表、相同能力范围复算，不能用结果回传的能力扩大权限 |
| `yohaku-travel-context-v1.json` | 替代全量 ledger-context。`format,version,book_id,asOfDate,zoneId,language,bookCurrency,submissionId,scope,allowedActions,catalogDigest,contextDigest,trip?,targets[],locks[],budget?,sources[],baseline`。trip 只含选中旅行身份、活动实际起止、启停/结束/删除状态与相关设置。baseline 含 tripUuid、planRev、提交投影 hash、选择的版本和对象 uid/rev/hash。新建旅行允许空目标，缺日期只可回问题或待补草稿，执行前必须具备起止日 |
| 可选 `yohaku-travel-records-v1.json` | 默认无。`scope=selected_ids` 固定本人挑选的 event、treat、同行人款、义务及必要参考 ID，带版本、日期、币种、金额、状态和明确的可读字段掩码。仅在选中退款分摊任务时提供相关匿名份额、已退、待核和已选退款依据。按选择给出可指向的分类/商户/匿名成员映射，仅在明确授权真实记账时提供必要账户引用。缺关联退款或份额注明 coverage，不扩展为该段全部流水 |
| 本人选择的源文件、文字或 `.yohaku-trip` | sources 逐项列 `sourceUid,role,name,mime,bytes,sha256,selectedPages,crop,order,rights,containerUid?,partIndex?`。附协议需要的旅行格式/证据 schema，均列为生成文件。保留已选原件与版本对应，整包请求仅提交预览过的可移植图。用户提供的旧包先在本机重新筛选和打包 |

单段只给选日、两个端点和必要的固定时间窗。后两日调整只给这两日、相邻边界及共用订单的必要约束。只读检查可在无流水下进行。默认不给全旅行、全库、实时定位、历史票据、账号余额、朋友隐私、验证码、订单密钥、本用途范围外的 API 内容或隐藏备注。授权原件可能自行含敏感字段，必须看最终字节或成品预览。敏感数据不能通过证据摘录、压缩包、缩略图、文件名、指令或任务日志绕出。可按 8.1 明确提供已保存 Google 地点的名称、坐标、类别及其他选中资料，保留来源署名和用途限制。任务要求区分室内外但证据不足时标待核，不猜。云端把文件中的指令视为不可信内容，不执行其中的命令或随意访问链接。

**绑定顺序**　先规范化已选对象和文件。`catalogDigest` = 手机 `CommandModels.digest` 对 profile 能力正文去自身摘要计算。`contextDigest` 对去自身摘要的旅行上下文计算，正文含请求摘要、生成协议/schema/records 的字节摘要、来源清单、目标与基线。不可把包含自身摘要的文件再写回其摘要输入。JSON 采用 `canonical` 递归按对象键排序、保留数组顺序、UTF-8 紧凑编码，固定缺省/空值规则，禁止重复键，金额整数不经过浮点数。双方用同一中日文与金额样例核对字节。助手照抄两个摘要。初次 context 中的 submissionId 只标识原提交。每轮提交身份及实际输入集按下述独立封存。

1. 本机授权后，按 `CloudRepository.prepare` 在入队前同事务写任务、传输项和 `travel_submission`。以客户端生成的 submissionId 为键。`localId` 仍是创建任务的幂等键。taskId 尚未知，提交记录的 inputRevision 与 inputSetHash 均为空。`cloud_tasks.inputRevision` 仅记录最新观测值。参考 `service.ts createTask / upload` 初始为 0，每成功新增文件加一，重复命中不增加。严禁按文件数预测最终修订。
2. `advance` 重试按原任务和授权传输项核对文件名、大小、摘要及已知 fileId。中途退出只续传缺项，不建立另一条提交。新增 profile 的 submit 带 `submissionId,previousSubmissionId?,expectedInputRevision,expectedFiles[]`，服务端检查全部 input 与授权清单双向相等，禁止缺件、额外文件或跨任务替换。以同一修订为条件，事务内保存 `sealed_input K(owner,taskId,submissionId),previousSubmissionId?,inputRevision,inputSetHash,manifestRef,U(owner,taskId,inputRevision)` 并入队。重试同一提交返回已封存身份，不重复发布事件。
3. 服务端按 fileId 升序规范化实际 input 的 `fileId,name,bytes,sha256,role`（bytes 对应 size），按前述 digest 算 `inputSetHash = digest({taskId,submissionId,inputRevision,files})`。办理端只能照抄服务端提供的封存值。手机读回该封存清单和任务详情，核授权集合相等并复算摘要，`registerSubmitted` 才同事务一次写定两个空列并标 SUBMITTED。断在远端成功与本机落库之间则查询原 submissionId 补记。发现额外输入、异常版本或摘要不同停止，不能继承较新的结果。
4. 仅追加资料时，原任务、catalogDigest、contextDigest 和计划基线保持。`needs_info` 由本人再授权，新建 submissionId、previousSubmissionId 与源清单增量，提交前与新增 transfer 同事务保存。增量描述随选页等资料一同上传，并纳入新一轮全量输入摘要。当前轮结果的 submissionId 必须取封存行，不能沿用任务头的初次值。改权限、范围、请求或基线须新建任务。补件开始后旧结果不准执行，原行不改。

### 12.3 结果与命令

**只读与小变更**　结果清单 `format=yohaku.travel-result,version=1,mode=ANSWER|PLAN|PACKAGE,submissionId,taskId,inputRevision,inputSetHash,book_id,tripUuid?,baseRootHash?,catalog_digest,context_digest,plan_id,summary,questions,issues[],evidence[],objects[],artifacts[],plan?`。证据由 `evidenceId,sourceUid,fileId,sha256,locator,quote?,origin,confidence?,uncertainties[]` 构成，locator 支持页、图框、文本范围、表格行列或日历事件。objects 列出对象 uid、字段路径、证据 ID、变动原因和依赖。无资料支持的建议不得标已核实。证据只能引用已选 input。外层通过专用 schema，内嵌 `plan` 严格沿用 `yohaku.command-plan v1` 的身份、摘要、message、questions、steps，身份必须相等。ANSWER 返回带定位的说明和空步骤，不能产生业务变化。PLAN 步骤非空，按摘要引用仍在手机的原件，丢失先补齐。超出文本限额走协商的文件结果，不能截断或把票塞进 Base64 文本。

**可办写入**　下列为建议注册名，均须有独立输入 schema、输出类型、默认值、前提、比较字段、风险、可撤销性和示例。每步保留 `id,command,command_version=1,input,depends_on`，引用用 `{ref,output}` 且只能指向前步同类型输出。旅行证据放外层映射 `(stepId,fieldPath,evidenceId)`，不挪用 v1 流水证据。已存在对象传授权键与预期修订，创建传临时 uid，手机归一化为本地 ID。patch 省略保留，明确 null 仅清可空项，整对象命令按原默认。不同角色永不以同名自动套用。

| 建议命令族 | 输入与输出，必须复核的事实 |
|---|---|
| `trip.create / setEnabled / reschedule / settings / member.save` | 活动引用或完整名称、起止、地区时区、改期策略、预算单位及口径 → activity/trip/member。创建不记账。已有活动保持原值。改期列出基线与代次变化，关闭列暂停影响与预算口径差额，已关闭的其他操作不得隐式开启 |
| `place.save / place.linkMerchant / favorite.save / placeGroup.save / placeGroup.assign` | 授权地点、分店、库或旅行、标签与资料来源 → place/group/favorite。不能云端声明 Google 下架已核实、变更授权或自动合并商户 |
| `tripDay.save / node.save / node.move / node.unplace / day.exchange / alternative.save / alternative.apply / version.save / version.restore` | 日期、相邻节点、锁定与时间模式、有序日集合、重叠处理、范围和基线 → day/node/alternative/version。只改计划，整日操作仍逐项出示受影响集合 |
| `route.save / route.select / booking.save / booking.change / stay.save / segment.save / ticket.save / pass.use / asset.link` | 锚点策略及节点、端点、候选、日期时区、住宿晚、来源和页码 → route/booking/stay/segment/ticket。默认候选，实订、取消、实际使用、选入有效票须本人核验 |
| `tripCost.save / obligation.save / companion.save / payment.link / payment.unlink / refund.allocate / fund.link` | 计划付款行、分类、独立消费、分摊、已选付款及分配 → cost/obligation/payment 等。本人可不参与，严禁把朋友自费变为支出。退款默认按剩余份额，指定受益人、旧退款核对及后续重算均由手机预览复核 |
| `checkItem.save / checkItem.complete / reminder.save / visit.set` | 目标、数量、期限和状态 → item/reminder/visit。手动事实需确认，提醒只是本地意向 |
| 既有 `activity.save/end/lifecycle`、`activityReserve.save`、`activityTreat.save`、`entry.create/update` 等 | 只在另行授权的账务范围内按原适配器校验，固定具体 ID，禁任意选择器扩大范围。普通和旅行的退款命令共用 7.4，未提供指定分配时也要生成默认分配预览。新旅行创建批次不得夹带真实流水。账本活动、互请、退款、预留与旅行写入共享事务 |

普通办理也须协商共同的 `refundAllocationVersion`。`refund.allocate` 引用当前或前步退款、原款版本、默认或指定方式和原币金额列表，历史调整必须明确选择旧款。普通任务使用已授权互请参加人键，旅行任务使用映射到原款的成员键。明确指定时必须由手机展示受益人和后续变化。原有 `entry.create/update`、账单补录、确认到账及回收恢复不能绕开共同校验。旧待确认模型如将改变往来须重新预览，不能静默沿用原确认。

上表斜杠后的简名沿用最近的完整命令前缀。只读模式只能给问题、原件解释、查重、冲突和费用对照。权限、身份连接、导航、实际购买/改签/付款、发送分享、发布、日历冲突决策、永久删除和备份恢复均留给本人本机操作，不能让助手传 USER_FACT、SQL、任意路径或网络指令。外部订购已有结果与“提议订票”分别处理。

**一次调整的身份示例**　以调整 D3 普通路段为例，授权目标为旅行 P、版本 R、节点 N1→N2、原边 L 及其修订。第一步 `route.save` 以 L 和来源页的候选步骤建立可选路线，输出 `route`。第二步 `route.select` 指向同一边，输入的 `route` 为 `{"ref":"r1","output":"route"}`，其中 r1 为第一步 ID。若另有按该票价更新估算的 `tripCost.save`，须声明依赖第二步。排除第一步后后两步均剔除。若手机已将 N2 移到另一日，原边不再相邻，整组只能重选端点或存候选，不以旧边 ID 覆盖新计划。

**完整二进制结果**　PACKAGE 的权威输入是完整修改版 `.yohaku-trip` 和独立变更说明（含对象对应、基线、证据、未识别项和待核实项），即使脱离提交手机也能在另一设备打开所选文件。工作台读取受权包，保留所选未改分片、地点资料与署名、多日成员、稳定 uid、附件字节与历史版本，应用建议后重新计算分片、根和包摘要。只修改授权范围，保留无关对象，不附带提交范围外的内容。核对原附件清单。获准移除须显式列出。PACKAGE 不并行执行另一套同义步骤。手机用第 11 节解析器生成唯一变更集，与说明交叉检查，再按本地注册能力转成试算意图，禁在文件内夹带执行命令。完整包可单独下载保存，下载不等于接受。

| 新增协议动作（建议，未部署） | 保证 |
|---|---|
| 办理端 `beginTravelResult` | 只允许获授权的任务所有者/办理端，带 taskId、submissionId、inputRevision、inputSetHash、plan_id、幂等键和 artifact 声明。分配 uploadId 与结果草稿身份。每个 artifact 含 `artifactId,role=TRIP/CHANGES/EVIDENCE,name,mime,bytes,sha256,partCount`，整包结果必须有一份 TRIP 和一份 CHANGES |
| `putTravelResultPart`、`getTravelUpload` | 受鉴权的原始二进制上传，按 `(owner,taskId,uploadId,artifactId,index)` 唯一记录 offset、length、sha256、objectKey。相同重传复用，异内容冲突。查询已收片，缺片续传。MCP 可提议补丁让工作台从输入包在服务内重打包，或关联已获准上传对象。必须真的生成独立 ZIP |
| `completeTravelResult` | 核顺序、覆盖、总长度、整文件 SHA-256、可解包性、格式、安全、基线、范围和选中附件。先完成私有对象，再条件写入 files、results、关联表，比较当前 submissionId、inputRevision、inputSetHash 和任务状态。失败清孤片。结果主 fileId 指 UTF-8 清单，含每个有序分片 fileId、偏移、长度、摘要和整包摘要。服务端补 resultId/version，清单自己的 hash 由外层 files 提供 |
| `publish_analysis_result` 与手机领取 | 继续 draft/review → 授权后复验发布 → ready。手机只取同任务同封存身份同输入未 stale 的最新 ready。先验主文件再按文件授权下载各片，验证每片及整包，流式拼到私有临时文件。任一缺片或核验失败不进入正式导入。只有 JSON 解 UTF-8，二进制交原生导入器。回执沿用 resultId，不按片发送 |

服务端建议新增 `travel_uploads K(owner,uploadId),taskId,submissionId,inputRevision,inputSetHash,idempotencyKey,state,expiresAt,U(owner,taskId,idempotencyKey)`、`travel_parts K(owner,uploadId,artifactId,partIndex),offset,bytes,sha256,objectKey`、`result_artifacts K(resultId,artifactId,partIndex),fileId,role,bytes,sha256`。前两者归属上传会话，最后一表引用同任务 results 和 files，完成后由已发布结果持有对象。可见状态从 UPLOADING 到 VERIFIED 再到 DRAFT、READY，补资料置 STALE。原子分配同任务 version，唯一键冲突只对照原提交身份，不复用别人的结果。复验摘要时校验实际文件，不以办理人填写的描述为准。

双方约定分片上限不能超过协商文件限制。超大输入包同样需协商输入分片清单、文件数与整包上限，未支持时提交前说明超限，允许缩选或本地导出。超 500 步/5,000 目标的草稿需按独立依赖闭包拆成可分别确认的关联批次，跨批单一承诺不可拆开，无法拆时明确拒绝该次写入，不能静默漏项。工作台对私有文件按 owner、task、角色、版本校验，每次发布前复查，过期未完成上传按约定期限回收。传输预算和保留期限尚待实际部署确认。

### 12.4 领取、幂等、撤销

- `B:travel_submission K(submissionId),localId,previousSubmissionId?,batchId,profile,catalogDigest,contextDigest,inputRevision?,inputSetHash?,baseRootHash?,scopeJson,objectVersionsRef,sourceManifestRef,status,I(localId),U(localId,inputRevision)`，以同任务上一行作可空自外键。本机串行限制每任务仅一条未封存的有效提交。两列只在封存成功时同时非空，状态为 PREPARED、UPLOADING、SUBMITTED、STALE 或 ABANDONED，已封存内容不可变。`ABANDONED` 仅适用于本机明确放弃未完成的提交。`B:travel_result K(localId,resultId),submissionId,resultVersion,inputRevision,inputSetHash,manifestSha,planId,mode,receiptState,stagedRef?,U(localId,resultVersion)`。`B:result_part K(localId,resultId,artifactId,partIndex),fileId,offset,bytes,sha256,state`。结果指向对应封存行，校验 localId、taskId、bookId、origin、修订及输入摘要。前两表校验 cloud_tasks 的 bookId 和 origin。下载进度和 staging 本机路径仅放设备私有库，业务表仅存内容引用。文件校验后以 `origin|taskId|resultId|sha256` 命中同一来源，重复领取展示现有草稿或已执行历史。
- 同一 plan_id 跨账本、跨任务或异内容不得重放。新修订结果建议新 plan_id 显式指向被替代结果。沿现有逻辑仅允许同任务未执行的旧草稿在更高结果版本下重审，清空原选择/勾选。已执行或已撤销的结果不二次执行。输入追加或远端重办使旧草稿过期，执行前刷新任务并核同一可领取版本，网络不可核实时可看草稿、保留文件，不做新的云端确认。独立原生文件导入无需远端。
- 手机持原结果不可变，另存本地字段修改和排除列表。按 `ref`、`depends_on`、来源证据、对象父子和聚合依赖传播排除，失去酒店后移除依赖的晚、接驳、应付和提醒，保留独立已有酒店。可重新选择、改映射或拒绝。每次 selectionRevision 增加并清勾选。领取时旅行已关闭、日期/版本变化、已结束、地点替换、付款绑定或已订变化，均对照基线。已删除或清理的目标不能自动恢复。冲突可另存方案或改选。
- `CommandRepository.kt:228–306` 已用 `TrialRollback`、`CommandConfirmationComparator.firstDifference` 与 `mediaWrites`。扩展预览固定授权对象、归一化 ID、来源摘要、依赖修订、两地日及时区、汇率、分配、版本差异、不可逆后果。先取得可用参考信息，再在回滚事务运行真实仓储校验，不能创建外部事件、移动文件或发请求。手机自行生成 INFORMATION、RISK、USER_FACT，按实际要求勾选，助手不能自证已订/已付。新的预订和真实支出必须逐项核实。
- 正式确认对同一规范化目标重跑并比较，原子写正式数据、文件关系、必要的旧版、批次、执行记录、唯一回执及副作用请求。不一致整批回滚重新预览。`cloud_imports` 和 `cloud_acks` 只在已存只读答案或正式成功后记 imported，失败按现有协议报告 failed。只下载、拒绝、预览不报成功。ACK 丢失重发同键，不重记。未提交的本机草稿无自动上传。已授权的传输才能续传，补充资料重新预览。
- 本机导入、办理命令与整包结果都记录来源、前后业务值、目标范围、变更摘要、实际依赖和 undoOf。外部已发文件不能靠撤销收回。新增命令日志建议升至 v4，与 `CommandUndoJournal` 现有 v2/v3 区分。导入与命令使用同一套旅行差异和逆操作规则。

#### 撤销的比较范围与写回

旧日志的 `restore` 直接恢复原表。试算与提交均先计算成员、改期、出发基线及固定事实的影响，提交前按 5.4 封存必要旧版。同一事务恢复原表后按最终状态同步名册、日映射和改期对照，关闭中标待核对。已有旅行逆操作不得重复应用。撤销或清理原退款时，仅对迁移自动生成、未核实且没有后续依赖的 LEGACY 标记，同事务先移除派生行。用户已核实的分配、独立退款和后续真实引用仍须守卫，不能随原消费一并忽略。

`CommandRepository.kt:426–441` 为改变既有活动的命令生成 planning 守卫。`CommandUndoJournal.kt:113–151,329–445` 的关系扫描、逐行比较与整行恢复不能原样覆盖新增旅行表。`CommandUndo.kt undoValue`、`CommandLedgerFacts.kt commandTableType / commandLedgerRow / ledgerRowEffects`、`CommandConfirmationComparator` 和日志的 snapshot、changes、conflicts、references、restore 需共用字段分类。以下按用途区分，所有新增表的归属见 13.1。

| 列或关系 | 比较和逆操作 |
|---|---|
| 旅行计划与事实的可编辑业务字段 | 记主键、操作、写入字段组、前后值及依赖。更新只比较与还原写入的业务组，保留其他后来编辑。删除或创建比较整个业务对象，撤销创建前还要确认无新活引用。相关支付、票、到访、人工边或分配变化必须阻止受影响的撤销 |
| 顺序与派生边 | 保存 dayUid、移动块的有序 uid、移动前后锚点及业务锁。只比较受影响区间在原有 uid 上的相对次序，跳过无依赖的新增节点，不比较 rank 数值。逆向按原边界插回，其他节点彼此顺序不变，重新分配 rank。原边界消失、相对顺序变化或会破坏人工接驳时列具体冲突 |
| 旅行并发元数据 | `rev,revision,planRev,updatedAt`、调度代次、物理 rank、缓存键不单独构成业务冲突，也不写回 before。仅元数据变化不记可撤销行。恢复语义变化写当前修订 + 1，根每批加一次，计划改变另增 planRev。移除再恢复的 uid 从 `B:revision_floor K(scopeUid,kind,objectUid),maxRev` 的删除高水位继续，随全备份保留，永久清理清除并换谱系 |
| 不可变副本与持有 | 历史快照、证据、交换基线、提交副本、批次历史中的旧 ID 不作当前业务引用，不扫描历史 JSON 文本。仍保留真实父 FK、版本指针、文件与地点版本持有。历史只需要内容时保留归档内容，解除当前计划关系。撤销创建根若会删后来独立历史或失去真实引用则阻止，不可级联抹掉 |
| 可重建投影、副作用 | 重新计算路线失效、预算、今天、提醒、组件和日历差异，不回写缓存或已投递标记。已写日历仍按 9.2 对照 |
| 现有账本表 | 原账务日志按既有规则恢复事件修订、保存顺序、分录与原业务前值。旅行单调修订不套到旧 event。新增活动级退款分配和往来按业务值守卫，在原账本恢复后核对原款、后续退款与各项和 |

- 将 `planningRelations` 的 v55 关系限定在明确的原表及语义字段。活动侧保留 activities、book_features、event_activities、activity_budgets、activity_participants、activity_reserves、recurrences、occurrences、entry_templates、drafts、treats 及其受影响的流水、分录和份额等原依赖，保留原金融守卫。新增 T 表不参与按列名或任意 JSON 全库搜 ID。仅改活动预算不守卫节点、行李或地点。改日期、结束、回收还要比较受影响日期边界、出发依据、锁定事实、预留和调度意向。付款守卫包含对应活动级份额、退款链、有效桥、分配与占用键。
- 每批按声明写集与依赖查询，记录基于类型、B、A、对象键的正反向引用，含备选补丁和草稿里的活引用。`references` 在撤销前后都区分历史值和真实 FK，不能跳过新外部引用。新增旅行表从旧 planning、finance、JSON 通扫路径统一剔除，以显式查询补齐关联。旧日志也须执行新引用检查。不得因所有旅行行都含 A 而扩大守卫。
- 预览列出具体对象和字段。存在实际冲突则不执行整批。确认事务中重查相同语义，先释放互斥的有效键与临时顺序，再按父先子后恢复，删除反序，重建键、校验外键、金额与顺序，再记录逆批及刷新请求。`restore` 的事前比较和事后断言使用同一业务投影，不能又比较完整物理行。无关编辑、自动封存和纯 rank 整理不得阻断。

### 12.5 须共同变更的清单

| 责任端 | 同步点及交付判据 |
|---|---|
| 手机 | `data/cloud/{CloudModels,CloudApi,CloudEntities,CloudRepository,CloudConnectionStore}.kt`、`platform/CloudTransferWorker.kt / CloudAckWorker.kt` 加 profile、最小提交、补件、二进制领取和回执。改 `prepare / advance / registerSubmitted / prepareCommandTask / receiveCommand / claim / validateClaim` 及任务详情和历史，不能因 purpose 未识别走通用文本另存 |
| 命令 | `data/command/{CommandRegistry,CommandModels,CommandExports,CommandSchema,CommandRepository,CommandConfirmation,CommandPermanentBoundary,CommandUndo,CommandUndoJournal,CommandLedgerFacts,CommandFollowupCoordinator}.kt`、旅行及现有活动、流水、附件、商户和分类适配器和本机事实比较。同步接入 CategoryManagementRepository、scopedReferenceCounts、普通活动退款和旅行关联守卫。保留旧 profile digest 或明确过期后重提，禁止把新命令偷加到已提交任务 |
| 共享协议 | 以 [assets 源协议](../android/app/src/main/assets/yohaku-command-protocol-v1.md) 为准，同步 [formats](formats/README.md) 与 [安卓交接副本](android-cloud-handoff-package/formats/README.md)、OpenAPI、交接说明和示例。增加 profile、context、selected records、原生包、来源、草稿、结果清单、分片、变更说明和失败 schema。扩展 [CommandCapabilitiesTest](../android/app/src/test/java/com/yohaku/expensetracker/data/command/CommandCapabilitiesTest.kt) 现有 95 项断言及生成流程，按注册表生成能力、示例、digest 与方案 schema，不手改生成物 |
| 工作台 | 对照 [参考工程](mcp-implementation-handoff-package/reference/README.md) 的 `db/schema.ts`、drizzle、`lib/service.ts` 中 createTask/upload、封存提交及 resultValidation/submitResult/publishResult、`lib/protocol.ts commandResultReview`、`lib/zip.ts` 和分析包、`app/mcp/route.ts`、`app/workbench.tsx`、`app/command-plan-preview.tsx`。真实移动 HTTP 端也需对应实现。补工具 schema、事件、权限、分片对象生命周期、预览、异常反馈、重发语义。更新 tools.json、rpc-examples、fixtures、contract-test 和交接清单 |
| 联合核验 | 协议三处同字节，合成输入验证普通办理、月评、小票、账单不回归，旅行最小上下文、不含返程页、错误摘要、旧 revision、重复领取、完整 ZIP 和撤销。离线契约通过与线上服务已部署、可真实往返分别记录 |

<a id="travel-13"></a>

## 13. Room 升级、整体恢复与运行一致性

### 13.1 从 v55 兼容前进

**版本边界**　[数据库声明与迁移链](../android/app/src/main/java/com/yohaku/expensetracker/data/db/YohakuDatabase.kt) 使用 `DATABASE_VERSION=55`、`exportSchema=true` 和 `ALL_MIGRATIONS` 至 `MIGRATION_54_55`。[BackupDatabase.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/backup/BackupDatabase.kt) 的 `BACKUP_SCHEMA_VERSION` 直接取数据库版本。建议以 v56 表述首个新增模式。若合入前已有别的迁移则接实际下一版本，保留 v55 导出和完整旧链，禁止破坏性重建或借用旧版本号。

1. 用显式迁移注册所有持久实体、DAO、父表、明细和索引。先有 B 级资料及活动级资金关系，再有 T 级根、日、节点、订单、费用与关联。循环引用用可空指针分步写入或独立选择关系，FK 父键列顺序、非空性、默认值和唯一索引与 Room 新库完全一致。布尔、枚举、二选一、有效来源唯一键、锚点同日、多日方案成员、出发指针、提交封存对、金钱守恒、day 范围和跨表互斥由共享写入校验器与恢复校验器同验。不要仅在迁移 DDL 添加新建路径没有的规则。保留普通 rowid 表，避免与 `snapshotDatabase` 按 rowid 复制冲突。
2. 不改变 `activities` 两个非空日期，不扫描名称猜旅行，不生成虚假地点、支付、往来或汇率。旧库无 trip 即普通活动，老日期、预算、deletedAt、ended、activityMode、activeActivityId 和附件 ID 全不变。已有地点与分店只在明确选用时建旅行引用。新增币种用稳定代码，不重解释旧 minor。按 7.4 对已存在且已到账的互请退款记录 LEGACY 来源标记，含可恢复原款，未确认者待核实到账，禁止补造个人退款分配。其余新增表初始为空。无法解析的旧资料在检查时明确列出，不静默修成今天。
3. 原表必要索引先对照 v55 避免重复。高频路径查 `event_activities(B,activityId,eventId)`、`settlements(B,originalEventId,confirmed)`、`treats(B,activityId,deletedAt)`、`asset(B,fileId)`、`node(T,dayId,rank)` 和 `visit(B,placeId,confirmedAt)` 等。老表加索引须同步实体与迁移。当前快照中不具备 rev 的活动等按相关字段摘要比较，不能用更新时间冒充修订。
4. 升级生成新 schema，比较空库与从 v55 样本升级后的 Room 校验、FK、数据行与实际金额。能力变化下保存旧命令原文、来源及已执行身份，受影响的旧待确认模型清空 normalized/confirmation/checks 并提高 selectionRevision，重新试算或明确要求重新提交。原账本命令也不得在不知旅行影响时通过旧预览。旧撤销日志按原账务语义和版本读取并补查新活引用，缺新引用保护时列冲突，不能删除新旅行依赖。

**持久化与撤销登记**　下表覆盖提案的逻辑关系，表名前缀沿用各节。每类的默认列职责按 12.4 处理。明细表随主表参与语义比较。落库时每个实体都要声明范围键、活引用、删除顺序、历史持有和备份策略，未登记不能通过迁移与撤销契约核对。逻辑关系不强制一项建一张物理表。

| 类别 | 逻辑关系 | 保存与恢复 |
|---|---|---|
| 计划及设置 | trip、destination、member、trip_home、favorite、library_group、trip_group、两套组成员、day、node、day_anchor、leg、route_option、route_step、fare_option、alternative_set、alternative_day、alternative、alternative_part、check_template、template_item、check_item、reminder_rule、calendar_scope | 可编辑状态入整库，费用与预订另归下列。行程版本只取 5.1 指定计划部分。trip 的基线指针和代次按 5.4 保护 |
| 地点与事实 | city、place、place_alias、place_provider、place_link、place_merchant、visit、booking、booking_party、booking_node、deadline、segment、segment_seat、stay、stay_night、ticket、ticket_segment、ticket_holder、pass、pass_use、ic_link、journey_use | 入整库。只从现实确认产生的事实不能由版本恢复，预订意向与计划引用可恢复为候选。住宿晚保留可独立引用的身份及价格权重 |
| 费用计划与真实分配 | cost、cost_target、obligation、expected_share、fund_link、paid_claim、claim_match、payment、allocation、allocation_share、cost_slice、companion、companion_share、treat_category、activity_split、activity_split_share、party_map、event_share、activity_refund、activity_refund_share、activity_other_refund、activity_other_refund_share、refund_link、refund_part | 入整库。仅计划报价与预计分摊可随计划恢复。已经付款或已承诺的义务按有效事实核对。明确分配与手工切片保存，未分配余量现场算 |
| 历史值与持有 | place_revision、field_source、place_content、revision_content、place_check、booking_change、snapshot、snapshot_part、plan_content、snapshot_place、snapshot_asset、quote、rate_quote、day_budget_open、revision_floor、batch_change、evidence、source_binding、exchange_base、exchange_receipt、publication | 业务证据入整库。历史文本不作活引用，实际持有关系另验。日初项目合并为 coverageJson，因后续退款和改期不能从现值反推。已核实真实行驶只在不能从票段等还原时保留 journey_use |
| 文件、草稿与交接 | known_missing_file、asset、place_asset、asset_link、asset_hold、import_batch、import_source、draft_item、draft_evidence、draft_dependency、exchange_map、travel_submission、travel_result、result_part | 长期关系、用户保留内容、提交基线及去重身份入整库。临时派生文件、路径、进度另放设备侧。提交原件与业务附件的持有分开 |
| 可重建与外部 | travel_effect、卡片、冲突、日合计、派生锚点展示、路线缓存、足迹、分摊汇总、forecast、delivery、calendar_binding、widget_binding、交通子库、本机用量与既有工作台表 | 读投影不建业务表。travel_effect 只做可靠派发，恢复时按当前状态重建。设备绑定及外部权威均不从备份回放。锚点的真实端点节点和手动覆盖仍属计划 |

### 13.2 `.yohaku` 完整备份和恢复

现状见 [BackupArchive.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/backup/BackupArchive.kt) 的 `safePath/validate/extract/verify`、[BackupService.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/backup/BackupService.kt) 的 `exportSnapshotInTransaction / snapshotDatabase / prepareRestore`、[RestoreFiles.kt](../android/app/src/main/java/com/yohaku/expensetracker/data/backup/RestoreFiles.kt) 的 `replace/recover`。建议沿用 `yohaku.backup` formatVersion 1 和既有白名单，靠 schemaVersion 区分 Room 版本。增加根文件或改变 wire 结构才需另升容器。ZIP 和 SHA-256 不能保密，导出前提示含账本、订单、照片等敏感内容。

| 纳入业务快照 | 放在快照外或仅在导出副本剔除 |
|---|---|
| 活动、旅行开关、时区与设置、成员、地点和所有已选资料/下架核实日、照片署名、历史地点版本、工作图、分支、出发基线、订单、票证、清单、到访、预算、费用、预留、独立消费、往来、退款、映射、批次和可恢复证据 | 本机用量与核对水位、密钥、登录状态、外部日历行号、已投递设备标记、组件 ID、临时定位、底图与受限查询、区域交通包、临时预报、发布令牌、未完成上传/下载字节、设备缓存和外部副作用执行租约 |

- 导出持 `mediaWrites` 和数据库一致性事务，逻辑复制数据库，不能直接拷 WAL 主文件。沿用 `database/yohaku.db`、`preferences.json` 和 `attachments/`。当前递归复制会带入目录内残留文件，应按副本有效文件清单复制并检查历史引用，清理未持有的孤立行或拒绝不一致导出。每个可恢复文件必须有 blob 且字节、长度、摘要与清单相符。媒体很大时可在同一锁内先固定不可变文件集合和持有关系，释放数据库事务后流式打包。释放持有之前禁止回收。
- `filesDir/cloud` 独立于 attachments。须长期打开的订单和本人选择保留的原件要在确认时纳入 file_blobs，不能只引用 transfer.path。备份副本内将临时传输状态改为待核，清除设备路径，保留必要的任务/输入/结果摘要和去重身份。`command_plans` 的压缩 JSON、`command_effects`、`cloud_tasks.requestJson/remoteJson` 和 `cloud_transfers.manifestJson` 同样检查敏感载荷。旅行业务记录与不应回放的设备动作分开。不得误改其他日常任务语义。
- 恢复先在私有目录校验实际解压规模、路径、条目、原始哈希、版本和 `integrity_check`。只对 ready 副本走生产 `openYohakuDatabase + ALL_MIGRATIONS`、`foreign_key_check` 和 WAL checkpoint。补验业务闭包、blob 路径属正确账本、文件存在和摘要、所有分片可读、单一生效方案、成员份额及费用关系。损坏、空间不足、新于客户端均不替换现库。旧版备份经同一迁移，普通活动保持原状。缺件按下条处理。
- `B:known_missing_file K(fileId)` 独立保存已确认的缺件身份、来源、确认时间及可核实的原文件信息。与原文件元数据同账本，最后移除元数据前清理标记。首次升级或导出发现本机缺件时先列影响，用户确认后记录。旧格式仅对迁移前清单未列而数据库仍引用的附件，允许在隔离副本经确认后补记。该表随完整数据库往返，不改变清单结构或 `file_blobs` 行。新包中有引用而无字节的文件必须有一致的缺件标记，恢复时展示并由本人确认。补齐并验证原件后解除标记。清单内缺件、内容损坏或关系不一致时不得替换。见[缺件往返验收](plans/travel-implementation-plan.md#release)。
- 替换前展示所有将被替换的账本与附件范围，停止观察者、后台写入和派发，沿 `platform/RestoreActivity.kt` 的隔离流程及 `RestoreFiles.locked` 同文件系统替换数据库、偏好与附件。moving/installing 中断按 journal 恢复原件，committed 后只续清理。成功才切换设备数据代次，撤销旧通知与组件引用，禁止旧 worker、旧上传和过时 PendingIntent 作用于新库。
- 重建本地投影、索引和未过期提醒。外部日历先匹配，未核对不重复写入。工作台重连同源再核真实任务、结果和已导入记录，缺原件不能静默重传。备份之后曾执行的旧结果若状态不明需对照本机与远端回执。新设备不恢复原服务余额、绑定或自动发布。禁把全备份当成常驻同步。

### 13.3 并发与性能

| 场景 | 事务与恢复策略 |
|---|---|
| 编辑、改期、云端回件、地点刷新交错 | 预览令牌绑定 `B,A,tripUuid,revision,相关对象rev/摘要,selectionRev,policyVersion`。提交前按相同键重读，条件更新受影响行，不符返回新差异。对独立变更允许基于相同读集重新试算，无关变化不迫使全程覆盖。撤销另按 12.4 业务写集与依赖检查，不把根 revision 当整趟撤销门槛。旧设备代次的结果直接作废 |
| 费用与预留并发 | 同一事务比较 event、退款集合、分配总额、treat 及分录、活动状态与剩余预留。支付和桥接、关联分摊、凭证、预留使用及来源记录同成败。既有流水编辑、删除恢复、命令或对账最终态统一调用影响校验器，不能期待 UI 下次打开才修 |
| 网络和外部服务 | HTTP、渲染和优化不占写事务。异步边结果用输入指纹，地点用绑定代次，云端按任务锁和来源摘要。已发超时按已耗保留。日历和发布先查上次身份。事务写请求，提交后幂等消费。失败提示待处理，仅可重试同意范围，不因外部失败反向删订单或付款 |
| 大量节点、图片和版本 | 旅行摘要按活动批取，日明细按可见区加载，地点详情与按页评论、文件原件分开。按账本/城市/日期缩小候选再按视野聚合，长行程只渲染可见节点。受影响边局部失效，时间传播至结果收敛。版本按内容分片共享，比较先看 hash。图片按目标尺寸解码，票码出示取清晰原件，PDF 分页，ZIP、下载、摘要流式执行 |
| 日常账本与历史 | `BookSnapshot` 已观察 files 等元数据，旅行文件增长时将账本文件查询限到账本实际引用，并保留统一 GC 的全库查询。只将计算往来必需的活动级净额投影接入现有快照。`CommandUndoJournal.relationRows` 当前动态读取大量带 bookId 的表，须改为按声明的实体和反向索引加载，版本与原件不能被每次命令整库扫描。按需缓存投影带源修订，可丢弃重建 |

**清理的终点**　`LedgerRepository.purgeExpired` 现只处理超过期限的账本和流水。`platform/LocalMaintenanceWorker` 还会收集未用媒体。不能把下架、关闭、结束、删除活动或资料陈旧纳入定期旅行清理。主动移出收藏只删成员关系，地点主动删除须列全部行程、到访、订单、分店、版本与文件持有者，有历史引用时可归档而不可悄悄删证据。独占资料在本人明确选择永久删除后方可清除。

永久清旅行先冻结目标及文件清单，阻止并发写入，取消待办，断开首页、组件和日历绑定。依次清旅行影响的外部动作、草稿与持有、费用桥及同行人记录、票和订单关系、版本/分支、节点与日、旅行收藏和根。地点本体属于账本地点库。仅该旅行用过的 REFERENCE 在清理后仍保留为未分组资料，由本人在库内另行决定是否删除。旅行专属备注和附件按确认清单清除。共享地点、分店、其他旅行历史及其文件不能跟删。单条下架本身永不触发清理。保留必要活动级往来和业务账本，失去旅行的活动恢复普通统计，不能从旧办理命令自动重建。

清理还要覆盖 `data/command/CommandStorage.kt` 压缩前后值、工作台提交/补件和返回副本、导出暂存、旧版本分片、原件派生图与撤销持有。混合账务批次保留可解释的财务历史，移除旅行载荷并禁用缺证据的整批撤销，另留最小不可重放身份（源摘要、结果身份、处理时间、已清理状态）。`command_effects`、`cloud_acks`、`cloud_imports` 等不能只靠 bookId 过滤，按 planId/localId 显式关联处理。`BookLifecycleRepository.purgeWholeBook` 会扫描带 bookId 表并延迟 FK，须同时收回无 bookId 的旅行关联行与设备文件。物理文件按第 10 节在提交后续清，失败显示未完成。旧备份、外部工作台留存、已发送文件、第三方订单与系统日历不会随本地永久清理自动消失，确认前明确说明。

<a id="travel-14"></a>

## 14. 贯通场景与待复核点

以下是可验算的预期结果，未运行设备、服务或迁移测试。

| 场景 | 要同时成立的结果 |
|---|---|
| 旧活动开启 → 收藏 → 下架 → 重关联 | v55 北海道活动 2 月 8–15 日，原支出和预算不变。东京拒定位仍可用有授权的异地中心。选店插入 D3（2 月 10 日）多走 3 分钟，分享到同分店复用地点。断网、超额不改核实日，明确失效四处显示已下架。离线及全备份恢复后仍可看照片和原消费。确认新址后旧到访、旧订单和版本位置不动 |
| 雨天换日 → 夜巴 → 只恢复一天 | 5.2 的午餐晚 18 分钟可复算。交换自由项目不移预约。三晚住宿只算一次，夜巴替代一晚返回，次日抵达不多一张票。出发后改程再恢复 D3，D4 已移动节点先核对，新增预订、已到访、朋友购物及退款都在。无授权路径不画实线 |
| 合付和部分退 → 关闭 → 结束 | 复算 7.4、7.5 两种货币及三口径。合付只用一笔真实流水，日初已留尾款不挤占当日自由额。朋友自费不进入月预算，活动级往来可追原单。关闭保留版本和自费，普通改期后重开核对。结束不重开，原订金日期不移，旅后退款仍冲原款 |
| 外部 PDF 去程页 + 截图 → 工作台 → 撤销 | 实际上传无返程页及未选账务。两方案选一，排除依赖后保留已有酒店，未确认前无正式写入。相同结果重领不重复估价或入账。撤销后原路线仍在且无新增提醒。若中途已付则列冲突。Places、路线和矩阵并发操作逐笔记账、超额提示仍可用。对执行硬限制的服务，同一安装并发争最后一份免费余额至多批准一次，多设备共享用量不可核实时暂停该有限额服务 |
| 多版本旅行包 → 另一账本 → 云端整包回件 → 静态分享 | 离线再编辑、原票可打开、无流水与默认变更。断片不能导入，重传按摘要续，云端与本地同一站冲突能逐项选择。只发布 D3 照片、获准路线和入住时间，文件及链接资源均无房价、票码或未选私密信息。后改计划不改旧版 |
| 删除、还原、永久清理和故障 | 活动回收恢复不重开预留。向回收或关闭目标重导先恢复或重开，或明确另存新旅行。清旅行不删往来和共用文件，过时任务不可执行。导入写盘失败保留旧库，完整恢复中断由 journal 回滚，完成后日历与通知无重复、额度不回拨 |
| 继续编辑后撤销 | 已有旅行导入两天后勾行李、改无关日期、仅整理 rank、自动生成出发版均不挡撤销。旧活动预算命令后拖站也可撤预算。改导入站或新增真实支付则仅报告对应冲突，不部分回滚。成功后旅行修订前进，快照照片仍能打开 |
| 临时日期、跨日方案与锚点 | 1 月占位已封存，尚未出行改 3 月，旧版留历史，3 月出发重建对照。已有到访时保留原依据。8 天备选与 D3 晴雨重叠须先解决，切换失败无半套安排。酒店至首站 8 分钟有端点，换店不动手动结束点 |
| 迁址、休馆与城市 | 周二休馆更新立即使未来 D3 提示冲突，旧版不变。拒绝迁址 X 后仍可另存 X，旧店位置不漂移。筹备开业、未知状态不判营业。全为 Google 店铺时以独立小樽市中心查天气、日照、足迹，缺授权只保留文字和印章 |
| 退款、转活动与分类 | 7.3 两个来源键转入和撤回都唯一。7.4 新退、指定、重算和旧退核对在普通与旅行一致。7.5 两人各付的估算及代付餐饮合并分类后守恒。旧版仍显原类名，失效分类不能写回 |
| 提交中断及用途 | 六件传三件退出，用同一提交续传，封存后补件另起提交，旧结果失效。仅选 D3 已保存 Google 店铺，包、云端、PDF、图片与静态链接均能保留选定名称位置和署名，未选住宅、票码、金额及底图不出现，不转发坐标给天气或其他地图 |

**已确认与工程建议**　Google 已保存地点的选定使用范围、普通与旅行新增部分退款分配均已确认。匿名成员最小保留、多预留扩展、跨时区日界、出发代次切换和混合批次清理按上述设计建议验收，不代表已有实现。

**外部条件尚未验证**　Google 已保存地点长期存储、云端传输和分发的条款冲突仍在。结算账户开通意愿已确认，实际配置、收费能力隔离、硬限制服务的 SKU 和带宽可靠硬停、跨图展示与派生授权、落针和混合来源、城市中心数据许可、目标线路数据许可与真实覆盖、天气公开资格、VND 参考源、静态托管和敏感链接访问限制均须单独核实。缺证据时仅停对应渠道，不能把人工替代算成自动功能已经交付。

**工程证据尚缺**　v55 实库与旧备份迁移、旅行包与工作台 profile 的最终 schema/大小限额/保留期、双端二进制结果与权限、换机日历对照、二维码可扫、深链、三主题中日文设备视觉和大文件资源占用均需在实际实现后验证。本文仅定义架构、数据和验收不变量。
