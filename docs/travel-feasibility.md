# 余量旅行计划 · 第一阶段技术可行性报告

2026-12-28 · 依据[旅行计划功能规格](travel-plan.md)全文及第 12 节 20 个模块，代码基线 `71777b2` 加当前工作区。本报告只做源码、协议与公开一手资料核查。未申请密钥、登录计费后台、调用业务 API、下载验证交通包、构建或实机运行。下文的数字案例为推算。服务条件按非 EEA、全球标准价、个人非商业使用评估，实际签约主体、结算地和条款版本须在开通前复核。

> 第四阶段更新　用户同意开通 Google Maps 结算账户，要求应用本机统计请求与用量，不部署自建服务端。以下计量建议按新决定更新，价格与区域案例仍为首轮调研记录。实施时逐项复核，见[实施计划](plans/travel-implementation-plan.md#external)。

> 第五阶段更新（2026-12-29）　用户决定 Places API (New) 与 Routes API 均按月显示本机请求、估算消耗和余量，接近和超出免费额度时提醒，仍可继续请求。下文关于供应商硬限额、按日分配和超额拦截的旧建议不再适用于 Places、路线和矩阵。超额可能收费，Android 身份与 API 用途限制仍须验证。见[最新用量规则](travel-plan.md#免费额度与用量提醒)。

## 一、决策摘要

**建议批准本地旅行功能和开放交通数据验证，暂不批准整套在线服务上线。** 旅行作为同一活动的扩展可以保留账本一致性。当前无法同时承诺日本全国公交自动规划、任意 Google 地点跨供应商使用、符合标准条款的地点永久留存和无任何超额计费。以下门槛独立判断，关闭某个渠道不取消对应产品目标。

1. **地图与地点分开决策。** Android 原生地图不带 map ID 时对应无限免费 SKU，能做三套本地样式。仍须开通结算，必须隔离可能收费的功能。Places 与 Routes 超额可能收费。两项均按月估算并提醒，路线和矩阵按不同计费单位展示。[Google 地图 SKU](https://developers.google.com/maps/billing-and-pricing/sku-details/maps) · [计费与免费额度](https://developers.google.com/maps/billing-and-pricing/overview)
2. **日本先做有证据的区域自动查询。** Google 排除日本交通合作方。NAVITIME 个人市场版受端点来源、禁止缓存、无时刻表及额外带宽费约束。首选从可再利用的 GTFS 开始，东京地铁、函馆市电按各自许可另审，札幌到小樽的 JR 路段仍缺已验证的数据来源。[Google FAQ](https://developers.google.com/maps/faq#transit_directions_countries) · [NAVITIME 市场参数](https://api-sdk.navitime.co.jp/api/specs/api_guide/route_transit.html) · [RapidAPI 资费](https://rapidapi.com/navitimejapan-navitimejapan/api/navitime-route-totalnavi/pricing)
3. **同一地点只维护一套资料，后台标明来源。** 用户决定长期保存所选 Google 地点，并允许按选择用于旅行文件、云端办理及静态分享。Google 地图上直接跳 Yahoo、把 Google 返回的坐标交给第三方或混画外部路线均有授权风险。用独立的自有行程入口外跳，按字段记录来源。在线搜索、长期计划、静态分享分别生成数据视图。[Google 通用条款 §3.2.3](https://cloud.google.com/maps-platform/terms) · [服务特约 §§15、16、20](https://cloud.google.com/maps-platform/terms/maps-service-terms)
4. **先改数据模型与交接协议，再接云端。** 旅行沿用活动起止日期，另需支持可不含本人的分摊、计划版本与事实隔离、有限范围的上下文、可独立领取的二进制文件。单凭增加几个命令无法满足。服务开关默认关闭，现有工作台的真实部署、文件处理能力及费用也要另验。

### 20 个模块的结论

“可行”指有明确本地实现路径。“有条件”指要满足数据、权限、授权或系统前提。“受阻”指现有渠道直接不能交付该项。“待实测”指公开文档无法证明设备或实际数据表现。状态均为调研结论，没有已实现含义。

| # | 模块 | 判断与决策 |
|---|---|---|
| 1 | 旅行活动 | 可行。活动主键和必填起止日期不变，行程启停、活动结束、删除分开。见二 |
| 2 | 行程规划 | 可行。稳定日和到访 ID、顺序与时间分离，恢复只写计划。见二 |
| 3 | 智能规划 | 本地推算可行，真实优化有条件。缺真实边或使用权则不报告完整节省。见五 |
| 4 | 地图 | 有条件，待实测。无 map ID 的原生地图优先，跨图直连受阻。见三、六 |
| 5 | 地点 | 本机永久保存已选地点技术可行，用户已接受与 Google 标准存储条款冲突的风险。在线详情仍受额度限制。见三、四 |
| 6 | 附近探索 | 有条件。圆形类型搜索及矩形关键词搜索可区分，严格圆形叠加营业筛选尚缺直接能力。见三 |
| 7 | 交通 | 订单和跨时区可行。日本全国自动查询受阻，区域算法有条件。见五、六 |
| 8 | 住宿 | 可行。一单多晚，换酒店当天支持双锚点。见二 |
| 9 | 票券 | 本地可行，动态码离线受阻，扫码质量待实测。见二、九 |
| 10 | 费用 | 可行但横跨账本。普通活动和旅行活动将共用部分退款分配规则，汇率覆盖有条件。见七 |
| 11 | 旅途助手 | 可行，组件刷新、深链和后台时效待实测。见八 |
| 12 | 环境信息 | 日出日落本地可行。天气受用途、地域和预报窗口限制。见八 |
| 13 | 旅行准备 | 清单可行，提醒、双向日历依赖权限和日历提供方。见八 |
| 14 | 资料导入 | 本地保存可行，转可编辑草稿依赖工作台及原件权利。见九 |
| 15 | 旅行计划文件 | 本机往返可行，当前云端文本结果通道不能回传完整二进制包。见九 |
| 16 | 云端办理 | 有条件。需同时升级能力、最小上下文、结果验证、撤销与交接包。见九 |
| 17 | 分享 | 本地 PDF、图片可行，点击区域待实测，静态链接需独立无超费托管。见十 |
| 18 | 旅行回顾 | 可行。手动到访和出发基线支撑对照，地图受数据权利限制。见二、七、十 |
| 19 | 外观 | 可行。界面、覆盖物、组件和出版模板独立，SDK 自身控件不能任意重绘。见三、十 |
| 20 | 数据管理 | 本人完整备份含长期保存的地点资料。应用在本机计量，余额无法核实时停用相关有限额调用。见四、九 |

## 二、本地核心与现有代码的衔接

以下 Kotlin 路径以 `android/app/src/main/java/com/yohaku/expensetracker/` 为根，其他路径相对仓库。新增对象名均为建议。

### 活动、日期和入口

- `data/db/YohakuDatabase.kt:151–154` 为 Room v55，`data/db/Entities.kt:103` 的 `ActivityEntity.startDate/endDate` 均为非空字符串。`data/repository/ActivityRepository.kt:19–38` 已解析起止日期并校验先后。按最新决定，旅行和普通活动均复用这两个必填字段，无需为日期重建活动表。旅行仍需新增关联表与相应的数据库迁移。建议按 `(bookId, activityId)` 唯一关联旅行扩展，存启用标志、默认时区和预算口径。无扩展的历史活动仍为普通活动。
- 天数由起止日期计算，含首尾两日。导入只有天序的外部资料时，按目标活动当地开始日加 `ordinal - 1` 天映射，超出范围的项目先处理。新建活动缺起止日时先补齐。改期支持保原日期或平移自由安排，缩短时移出自由项至待安排，订单和账本真实日期不动。关闭保留全部资料，重开时核对普通活动期间是否改过日期。

- 复用 `data/repository/EntryDrafts.kt:61` 的 `permitsPayment` 和 `data/repository/RecurrenceRepository.kt:44,99` 的期间规则。旅行表单、导入导出和云端命令使用同一日期校验。未结束活动允许真实预付款。已结束活动仅可在期内新增或改入，已关联且未改日期的预付款仍可编辑。结束不可重开，预览释放预留及撤下期间外待付。旅行开关不重写 ended。沿用 `ActivityManagementRepository.kt:20–60` 的删除预览和回收站，恢复可见性不会自动恢复已释放预留与停止的规则。永久清旅行资料另列后果、排除共享文件和账本关系，不能由云端一句话直接执行。
- `ui/features/NativeApp.kt:177,320,433,440` 已有带活动记账、返回处理、生活页分派和全局 `YBottomNav`。按活动扩展分派旅行壳，替换全局底栏及其空间，保留普通活动。返回栈保存入口、标签、选中日、到访、滚动和本人操作的视野。通知、分享和首页返回原来源。个人地点库与朋友并列，旅行内记账显式传活动 ID，不因首页模式或日期改 `activeActivityId`。

### 计划、事实与版本

以账本隔离本地键，外加可移植 UUID。不要把整个旅行和照片塞入每次记账都观察的 `BookSnapshot`。按旅行和日期加载明细，为活动列表、首页和组件提供轻量汇总。

| 对象 | 关系和不变量 |
|---|---|
| 个人地点、旅行收藏、到访 | 地点可选连商户及分店，收藏为多对多，标签分组可叠加。每天的到访有独立 ID，顺序、预计停留、备注和状态互不影响。同名不自动合并，移出不删除原件 |
| 日、备选、节点、移动 | 稳定日 ID 配可变序号。节点支持仅顺序、灵活和固定，允许无地点。移动绑定前后节点及方式、查询时间。拖放、批量移动和交换先生成差异，只失效变化的边及受发车时刻影响的后续边，保留锁定、完成和已订项目 |
| 订单、分段、住宿晚、票 | 一张往返票或多晚订单各有唯一订单主键。住宿按当地半开区间生成晚，8 日至 11 日为三晚。默认出发与返回独立可覆写，夜巴可取消一次返回。换店保留取行李及新入住。日期移动不改订单条款，取消和退款分别确认 |
| 交通事实 | 每段保留出发和到达当地日期时间、IANA 时区及确认的瞬时值，时长用两端 Instant 相减。来源票面缺日期时先核对乘车日，不能用截屏日期代填。夜巴跨日两处投影，航班两地时区，出租车、租车、船、铁路和巴士按方式扩展字段。候选车次需单独确认才可变成已订 |
| 版本和到访事实 | 可变工作稿、晴雨或半日分支、命名及自动版本共用稳定对象 ID。版本只含计划、当时估算和允许保留的引用，真实订单、付款、退款、到访、票证、预留使用在独立事实表。历史取消票不随恢复复活 |

出发前保留最后计划基线，按当地出发时点自动固化。应用未运行时，在下次读取或首次写入前按有效时间补建，防止途中第一次编辑覆盖基线。大批量导入、AI 应用和恢复前在确认事务中留版本，普通拖动只给短期撤销。按天恢复先比较移到别天的同 ID 节点与跨日邻边，明确处理归属，其他天不整批覆盖。恢复后重算接驳、预算和提醒，失配票保留在预订。复制新旅行重映射 ID，只复制选中的计划、候选、模板和设置，剔除有效票、预约号、已付、已完成、实际记录与预留使用。历史足迹只统计本人标记，城市印章来自已确认城市，距离注明选用、估算和缺段，不采集后台轨迹。

## 三、原生地图、三主题与地点服务

### 地图接入

`android/app/build.gradle.kts:14–36,63–87` 为 minSdk 29、target/compile 37、Compose、Room、WorkManager、MapLibre，Debug 包名有 `.dev`。现有 `YohakuApplication.kt:14`、`ui/features/PlacePicker.kt`、`PlaceMapTheme.kt:7` 的 MapLibre/OpenFreeMap 商户选点继续独立。仅复用已核明可移植的本人商户地点。旅行单独接 [Maps Compose](https://developers.google.com/maps/documentation/android-sdk/maps-compose)，官方示例为 8.4.0，采用前锁定与仓库 Kotlin、Compose BOM、Play services 兼容的实测组合。设备须有可用 [Google Play services](https://developers.google.com/maps/documentation/android-sdk/config)，缺失或断网时保留同一份列表和票据。

- 使用普通地图、本地 [JSON 样式](https://developers.google.com/maps/documentation/android-sdk/styling)、普通 Marker 自制位图、Circle、Polyline 和聚合。避免 [Advanced Markers](https://developers.google.com/maps/documentation/android-sdk/advanced-markers/start) 与云样式所需 map ID。POI 点击取 ID，长按回调作临时针，永久坐标的权属见下表。相机、日期选择和底部面板共用状态，按实际遮挡设置地图 padding，Google 标志、署名及法律信息始终可见。按天分色且加编号和形状，重叠点可选不同到访。真实路径实线，缺路径时仅用获准端点画虚线，飞机用示意弧，缺坐标保留列表。
- 三套主题共用领域状态和无障碍语义，独立设计布局、弹层、菜单、表单、空错态、地图覆盖物、组件、导出。杂志用摄影封面、双栏时刻表、细线编号和票版。手账用纸页日期、便签、图钉、票根、折页。小物用微缩建筑、分层口袋、立体交通针、抽拉票卡。路径几何不做艺术偏移，二维码保留净区。额外验证样式过滤 POI 后的点击、手势争用、地图重入、聚合、长日文站名和 TalkBack。SDK 法定署名与系统选择器保留原样。
- 仅“我的位置”调用 `platform/ForegroundLocation.kt:22` 的 `CurrentLocationSource.currentFix`，只用前台粗略或精确权限，拒绝仍可远程检索。300 米范围遇到粗定位应显示精度不足。搜索中心可选住宿、站点、收藏、地图区域或个人定位，拖动不自动查询。

### Places New 的字段与交互

优先评估受应用与 API 限制的 Android SDK。本机计量，移动端直连需核对实际限制与费用上界。[按字段确定最高计费档](https://developers.google.com/maps/documentation/places/web-service/usage-and-billing)，禁止通配字段。两者的政策分别核验。[Web 政策](https://developers.google.com/maps/documentation/places/web-service/policies) · [Android 政策](https://developers.google.com/maps/documentation/places/android-sdk/policies)

| 操作 | 推荐请求和已知限制 |
|---|---|
| 补全与目的地检索 | 一次用户查询一个 session token，选择或放弃后换新。地址、名称、分店用补全，自由关键词用 [Text Search](https://developers.google.com/maps/documentation/places/web-service/text-search)，地理范围明确传入，避免东京 IP 偏向当地。名称用 displayName，name 只是资源名。按语言请求，不承诺同时返回中日文官方名 |
| 远程附近 | [Nearby Search](https://developers.google.com/maps/documentation/places/web-service/nearby-search) 用圆心、半径大于 0 且不超过 50,000 米、类型和 DISTANCE 或 POPULARITY，每次 1–20 项。300/500/1,000 米可用。类别逐一映射支持类型，缺“药妆”等精确分类走关键词。20 条不代表全量。个人收藏筛选在独立本地集合执行 |
| 营业中与未来时段 | Nearby 没有同名 openNow 请求过滤器。Text Search 支持 openNow，严格范围为矩形，圆形 bias 允许越界。按入口展示真实搜索形状，严格圆内且营业中同时满足需另有授权检索源或确认过滤许可。不能无声改变范围或改排 Google 结果。[currentOpeningHours](https://developers.google.com/maps/documentation/places/web-service/reference/rest/v1/places) 包括今天起七天及特殊营业日，远期仅可提示常规周表，休馆、停止入场与缺失均需另核 |
| 列表与详情 | 列表仅取 id、displayName、location、primaryType 等 Pro 字段。点开 [Details](https://developers.google.com/maps/documentation/places/web-service/place-details) 再取 rating、userRatingCount、营业、电话、网站等 Enterprise 字段。展开 reviews 触发 Enterprise + Atmosphere，至多五条，作者就近显示、保留署名和更多评价入口。评分与评论分请求会耗两个额度。无地图卡片清楚标明 Google Maps，与个人记录分区 |
| 照片和导航 | [照片](https://developers.google.com/maps/documentation/places/web-service/place-photos) 元数据与取图分开，首张可见才取，滑到下一张再加载。photo name 会过期且不可缓存，按 authorAttributions 署名。已存地点的照片按下节个人保存决定处理，搜索列表不批量预取，已选地点的导出范围见下节。Google 内打开用公开链接。个人地址支持复制，在线地址向外复制需先核实外发权限 |

### 数据使用边界

依据 [通用条款 §3.2.2–3.2.3](https://cloud.google.com/maps-platform/terms)、[特约 General §3、§§15–16、20](https://cloud.google.com/maps-platform/terms/maps-service-terms)、[Places 存储政策](https://developers.google.com/maps/documentation/places/android-sdk/policies) 和 [Routes 展示政策](https://developers.google.com/maps/documentation/routes/policies)。须有公开使用条款与隐私政策，明确 Google 条款和隐私入口，保留所有来源及署名。下表记录标准条款下的保守判断。下方另列用户已选定的本机永久保存方案及其与标准条款的差异。

| 来源 | 允许进入的数据路径 |
|---|---|
| 本人独立填写、设备定位、本人订单、自有照片 | 经选择进本地、版本、备份。按字段及原件权限决定能否给其他服务、云端或公开。地图选点、第三方截图、从 API 复制后点“确认”都不能自动变成独立来源 |
| Google Place ID | 可长期在本机作引用。[建议超过 12 个月刷新](https://developers.google.com/maps/documentation/places/web-service/place-id)，ID-only 可刷新，失效重搜另计。保存例外不等于可公开再分发。跨人文件和工作台按允许的用途筛选，不要求用户另取别名 |
| Places 和 Routes 的 lat/lng | 各自特约允许最多连续 30 天缓存后删除。此为供应商标准要求，个人保存方案对已选地点的坐标不设到期清理。长按底图返回点不直接套用 Places 特例，持久化任意落针另核 SDK 权利，保留独立输入或 GPS 落针能力 |
| Google 店名、地址、营业、评分、评论、照片、路径、矩阵、时间、票价 | 用于获准的当前显示，不能据 30 天坐标例外长期保存其余字段。禁写版本、费用、搜索索引、日志、备份、AI 输入、PDF、链接和其他地图。由在线结果计算并保存排序、推算值或攻略存在派生限制，未澄清时只用独立授权数据做持久计划及优化 |
| NAVITIME 与开放源 | 前者按第五节禁止缓存处理。开放数据逐份保存来源、许可版本、有效期、署名、允许的显示、加工及再分发范围。无权转存时不写入长期字段。个人文件含受限资料也须按用途复核 |

**用户决定与条款差异。** 用户已选择将收藏、加入行程或到访的 Google 地点资料永久保存，纳入本人完整备份，并允许按选择用于 `.yohaku-trip`、云端办理、PDF、图片和静态只读分享链接。选中地点的店名、地址等字段不因来源而强制匿名。传输与发布按本次授权范围生成预览，保留署名与隐私控制。此产品决定与上述标准条款的存储、传输和再分发限制存在冲突；用户接受风险未改变供应商授权。该决定不延伸到地图瓦片、路线结果或任意跨服务调用。

**实现建议。** 个人地点库中每个地点只有一组业务字段，名称、地址、坐标由已有数据直接带入，手动地点沿用同一结构。以本地地点 ID 关联 Google Place ID、来源及获取时间，保存已取得的详情、评价、图片文件与署名。照片离线读取原文件，不依赖会过期的在线引用。版本与到访引用当时的地点资料，避免搬迁、改名或刷新改变旧行程。资料不会按 30 天清除。断网、额度耗尽或原店失效时继续显示已存内容和获取时间，底图和实时信息仍依赖在线服务。

**区分接口和字段。** 30 天是 Places API 和 Routes API 返回经纬度的缓存上限，不能套用到全部地点内容或本人提供的数据。[服务特约 §6.3.2](https://cloud.google.com/maps-platform/terms/maps-service-terms)另允许 Geocoding API 的部分结果在限定情形下长期缓存，须仅服务发起请求的应用面向该用户的直接功能、按用户隔离且不能替代额外调用。这项例外不延伸到 Places 搜索结果，也不能据此承诺跨用户分享或用在其他地图。若评估订单地址定位，需另核使用目的、费用上限和授权。

建议在字段或附件上存 `origin, sourceRef, acquiredAt, validUntil, allowedUses, attribution`，在渲染、外跳、云端和导出各自做白名单投影。Google 通用条款还限制与非 Google 地图并用、邻近展示、直接链接、修改搜索结果和基于内容创作。禁止把 Places 坐标送入 NAVITIME、Yahoo、外部天气、OSM 路由或用作行政区点面计算。独立商户地图不与 Google 内容同屏，不联动两个地图。第三方轨道线覆盖 Google 底图须两边许可明确，未明确时保留独立交通详情与自有行程示意，不能宣称已完成混合实线。Places UI Kit 有特定非 Google 地图例外，不能外推到普通 API、缓存、导出或路由。

## 四、费用、零账单与安全架构

### 手动更新地点资料

「更新地点信息」由用户触发。按 Place ID 查询详情，按请求字段对应的计费档预检余量。含评价正文的详情与单独取照片分别计量。仅刷新 Place ID 不会更新营业时间、位置或评分。记录各组资料最后成功获取的时间，未取得的字段不覆盖旧值，不用一次按钮点击代表所有字段已更新。区分查询失败、明确停业和迁址。地址或坐标变动先生成待确认差异，确认后只更新当前地点和受影响的未来安排，保留历史位置。更新过程沿用第三节所述的长期保存决定和条款风险。

**下架状态与店铺营业状态分开记录。** [Google 的 Place ID 说明](https://developers.google.com/maps/documentation/places/web-service/place-id)指出，原有效 ID 返回 `NOT_FOUND` 可由关店、迁址或数据库更换 ID 引起。仅在原详情条目明确失效时标「已下架」，保留最后成功的地点资料和引用，单独记核实时间，不把它等同于永久停业。若详情有效且返回 [movedPlaceId](https://developers.google.com/maps/documentation/places/web-service/place-details)，优先展示迁址候选；否则按营业字段显示暂停或永久停业。错误请求、配额耗尽、搜索无结果和网络失败不改变既有条目状态。恢复或确认重新关联后解除标签，历史位置不随之改写。

### 计费模型与压力案例

[官方全球价目表](https://developers.google.com/maps/billing-and-pricing/pricing)和[价格总则](https://developers.google.com/maps/billing-and-pricing/overview)按同一结算账号跨项目、每个 SKU 独立汇总。以下为每月免费计费事件数及超出后首个阶梯的美元/千事件，非订阅标准价，未含税费。无限免费项不显示剩余。每月 1 日美国太平洋时间零点重置，用 `America/Los_Angeles` 处理夏令时。

| SKU | 免费/月 | 超额首档 | 计量点 |
|---|---:|---:|---|
| Android Maps SDK 无 map ID | 无限 | 0 | 普通地图加载。带 map ID 变 Dynamic Maps，10,000 后 $7，街景另计 |
| Autocomplete Requests | 10,000 | $2.83 | 请求。符合规则的 Session Usage 无限免费 |
| Place Details / Text Search IDs Only | 各无限 | 0 | 仅允许的 ID 字段，无 Nearby 免费 ID 档 |
| Details Essentials / Pro | 10,000 / 5,000 | $5 / $17 | 地址坐标 / 含显示名 |
| Nearby 和 Text Search Pro | 各 5,000 | $32 | 各次请求，翻页另算 |
| Nearby 和 Text Search Enterprise / + Atmosphere | 各档各服务 1,000 | $35 / $40 | 评分营业 / 正文等 |
| Details Enterprise / + Atmosphere | 各 1,000 | $20 / $25 | 同一请求按最高触发档，分次另算 |
| Details Photos | 1,000 | $7 | 实际取图 |
| Compute Routes 和 Compute Route Matrix | 两者分别 10,000 / 5,000 / 1,000 | $5 / $10 / $15 | Essentials / Pro / Enterprise。前者按成功请求，后者按返回元素 |

[补全会话](https://developers.google.com/maps/documentation/places/web-service/session-pricing)容易错算。以 Essentials 结束，前 12 次补全逐次计费，第 13 次起入免费会话档，另算结束详情。仅取 IDs 或放弃，补全逐次计。以 Pro 或更高详情结束，补全进免费会话档，**结束详情按 Enterprise + Atmosphere**，即使没取评论也占其额度。预检同时留足放弃和结束两种可能，不提前返还预扣。

- **八日示例**。假设每天 3 次 Nearby Pro、2 次 Text Pro、8 次独立 Details Enterprise、2 次独立带评论详情、12 张照片、6 次基础路线、一次 7×7 基础矩阵，全程分别 24、16、64、16、96、48、392。假定没有补全、重试或其他项目用量，理论费用 $0。相同负载 11 趟仅照片已达 1,056，超出 56 张为 $0.392。该案例说明免费余量没有整趟保证。
- **字段和优化压力**。同月 1,200 次 Nearby Pro 免费，若每次带 rating，Enterprise 超 200 次即 $7。8 天每天 10 点、每天重试算 15 次完整 10×10 矩阵，共 12,000 元素，基础档超额 $10，若全为 Pro 则超额 $70。按请求数只会看到 120，严重低估。以上超额只用于说明风险，按当前决策，地点、路线和矩阵均提示后可继续使用。

### 哪些服务能开

以下保留第一阶段的费用控制方案。第五阶段 Places、路线和矩阵已改用月度估算和非阻断提醒，对这三项不再执行第 2、4、5 条中的强制封顶和基数缺失停用规则。

1. **地图隔离。** [Android 必须开结算](https://developers.google.com/maps/documentation/android-sdk/usage-and-billing)。专用项目只启用 Maps SDK for Android，每个构建变体按包名和签名 SHA-1 限制独立 Key，加 API 限制。密钥由构建环境注入，APK 中可提取。禁 map ID、街景和其他收费入口，核实后台能否关掉同 SDK 的收费能力、滥用风险和实际 SKU。无法开结算或排除费用即不开内嵌地图。[Maps Demo Key](https://developers.google.com/maps/billing-and-pricing/overview) 仅原型且不含 Android 原生地图、照片、评论及矩阵。
2. **收费 API 默认关。** [Google 配额说明](https://developers.google.com/maps/billing-and-pricing/manage-costs)建议按月额度除 31 向下取整，1,000、5,000、10,000 分别为每日 32、161、322，实际再留余量。同一方法多 SKU 按最低可触发额度合并限或固定白名单，矩阵限元素。只有 QPM、只有请求限而无法约束元素、共享账号其他使用者不受控、无提供方可靠封顶或计费条款不明均不放行。配额与结算可能有偏差，结算可滞后 48 小时。预算邮件、事后停 API 和本机计数都不能保障零账单。
3. **应用本机计量。** 不部署代理。按[Google 移动端安全建议](https://developers.google.com/maps/api-security-best-practices)优先使用原生 SDK，验证应用限制，不能把服务端密钥放入客户端。按实际字段和方法估计最坏费用单位，记录可观察请求。不同安装与设备各自记录，同一结算账号下不能把额度按安装数重复分配。
4. **请求前本机预占。** 单次安装内按供应商、结算范围、SKU 和周期持久化，覆盖并发、分页、重试和在途请求。发送状态不明不返还。其他设备和项目的流量不在本机掌控内，只有能核实所有相关用量的上界并可靠限制费用时，才启用可能自动收费的请求。
5. **用量界面。** 分列请求次数、估计单位、预计余量、重置周期、最近核对时间和暂停原因。实际账单以供应商为准。切账本或在原安装恢复资料不改变用量。重装、换机或中途启用缺少历史时，余额未知，不按满额恢复。详见[架构 8.4](travel-architecture.md#travel-8)。

当前未取得任何账户级证据，Google 有限额付费 SKU 与 RapidAPI 均不能标为可安全开通。用户接受底图的结算前提，实际账户和 SDK 收费隔离仍待核实。保留功能开关和完整验收要求。

## 五、路线、优化与日本公共交通

### 按区间选择能力

每次请求检查起终点来源、国家与运营方、日期覆盖、出发或到达时刻、方式、授权和额度。响应分开记录路段次序、各段时长与候车、距离、票价及适用人数、线路与步行几何、证据时效。分别标识“时刻表、平均、估计、未知”和是否可持久化。可查时间不代表能查票价或真实轨迹。

- [Google 覆盖表日本行](https://developers.google.com/maps/coverage)列出驾车、步行，骑行未标覆盖。出租车可参考驾车时长，不承诺计价。自行车与机动两轮不同。[步行、骑行、两轮为 beta](https://developers.google.com/maps/documentation/routes/reference/rest/v2/RouteTravelMode)，须在显示时警示路径可能缺人行道或自行车道。Google 路线在地图上只画到 Google，列表按政策署名。
- [Google 公交路线](https://developers.google.com/maps/documentation/routes/transit-route)按相邻起终点查询，不支持中间点，允许当前前 7 天到后 100 天，任一段票价不明可缺全程 transitFare。返回换乘时间、逐步线路、承运方及可用 polyline。目标日超出查询窗口时不能拿今天的班次代替。东南亚按具体城市、方式、日期逐条验证。[FAQ 明确日本合作方除外](https://developers.google.com/maps/faq#transit_directions_countries)，Google Maps 消费端可换乘不构成 API 覆盖证明。
- [Routes 限制](https://developers.google.com/maps/documentation/routes/usage-and-billing)规定普通路线最多 25 个中间点，矩阵通常最多 625 元素，TRANSIT 或 TRAFFIC_AWARE_OPTIMAL 最多 100，矩阵每分钟 3,000 元素。矩阵适合耗时距离筛选，选中后再取逐段几何及票价。[SKU 触发条件](https://developers.google.com/maps/billing-and-pricing/sku-details/routes)中 11–25 个途经点、优化顺序、交通感知等可触发 Pro，收费道路金额计算、交通着色、机动两轮等可触发 Enterprise。只请求所需字段，不能靠小响应认定低价。

### 时间传播与优化

1. 用已知出发、实际离开或“现在”作起点，逐段累加接驳、候车、移动、停留和缓冲。有固定预约时保留原时刻，分别显示空档和预计迟到。上游缺时间停止精确推算，下一已知锚点重启。[需求示例](travel-plan.md#3-每日行程时间与备选方案)的 11:28 加 50 分钟为 12:18，相对 12:00 晚 18 分钟。营业、停止入场、值机、换乘与用户步行阈值分别检查，不把缺资料判为安全。
2. 试插只比较 A→X、X→B 与原 A→B，耗时 4+5−6 为多走 3 分钟，购物停留和对后续班次的影响另算。多个可选位置先用授权区域与锁点排除不可能项，再预估需要的边数、元素与配额。拖动时只做本地预览，放下再发请求，出发时刻变化的公交段重新查，过时响应不应用。
3. 锁住已完成、起终点、固定预约、订单和选定方式，在各段内用可用真实耗时做插入和局部调序，再按候选顺序逐边回算时间依赖、营业及末班车。先比较不可行项，再比较迟到、步行、费用与总移动。不同日期、人数、IC/现金、席别或缺价不可盲算总差。先展示原方案、建议和剩余冲突，确认后应用，支持整天、剩余部分、半天分支及撤销。缺数据只建议区域分组。
4. [Google 途经点排序](https://developers.google.com/maps/documentation/routes/opt-way)要求无 via、不得用 TRAFFIC_AWARE_OPTIMAL，返回顺序索引。适合条件简单的道路片段，不能解日本公交及多预约问题。Route Optimization 属独立计费产品，当前不启用。优先用许可允许加工的开放数据执行本地算法，不把第三方矩阵长期落库。

### 日本候选逐一核验

**NAVITIME Route(totalnavi) · 个人可申请，当前无法保证零费用及通用授权。**

- [官方个人渠道说明](https://api-sdk.navitime.co.jp/api/column/howto_transfer_search_api/)指明个人走 RapidAPI。[市场比较](https://api-sdk.navitime.co.jp/api/market/)和[订阅说明](https://api-sdk.navitime.co.jp/api/rakutenrapid/)按服务组订阅，月周期随订阅，不沿用 Google 月初。[Totalnavi 价格页](https://rapidapi.com/navitimejapan-navitimejapan/api/navitime-route-totalnavi/pricing)公开索引列 Basic $0、500 请求/月硬限、50 请求/分钟，同时带宽 10,240 MB 后 $0.001/MB。[平台公告](https://docs.rapidapi.com/docs/connecting-to-an-api)写每周期 10 GB 后按比例 $1/GB。单位以实际订阅为准。未发现带宽也有硬停的保证。即便仅 500 次，平均每次 20.48 MB 就达到表列阈值，不能靠平均响应小担保。未实测、未订阅。
- [参数表](https://api-sdk.navitime.co.jp/api/specs/api_guide/route_transit.html)支持节点 ID、经纬度、时间、路线及形状选项。**市场版 train_data 为 average，bus_data 为 none，两个 timetable 选项均不可用。** [平均时间说明](https://api-sdk.navitime.co.jp/api/specs/tips/averagetime.html)适合粗略铁路耗时及运费，不能验证指定车次、末班车、市内公交和高速巴士可赶上。检查 IC、现金、特急加价、接驳、返回语言及 shape=true 是否在市场版一次给全。若 route_transit 加独立 shape_transit 两请求，500 次至多 250 次这样的区间查询，八天每天 6 段为 96 次，重排和重查另算。若一次带形状获准，按实际调用计。
- [RapidAPI 专用条款第 3–5 条](https://api-sdk.navitime.co.jp/api/specs/description/rapid_tou.html)要求至少一端从客户拥有的地点数据库检索。两处 Google POI 或将其复制入个人收藏没有满足依据。独立建立的本人地点库是否满足、另一端能否为 GPS、服务商节点或其他独立来源需书面确认。明确禁止保存返回数据到缓存，涉及坐标、路径等，另有限制复制、改编、转发、跟踪、引导、截印地图及权利标记。连耗时和金额自动持久化、备份、优化再利用也不能假定放行。已决定不建私有代理，当前 NAVITIME 渠道保持关闭。未来仅评估可验证的移动端直连、费用限制、叠线、署名和端点组合权限。仅有 GeoJSON 输出不能证明混图获准。
- [駅すぱあと免费版脚注 1、4](https://api-info.ekispert.com/plan/)只返回其网页检索 URL，信息限铁路和航空。不能供应用内读取结构化换乘、费用和线路。禁止用抓取补齐。付费套餐与限时评估版排除。

**开放数据 · 值得先验证的自动路线路径。** [ODPT 注册免费](https://www.odpt.org/)，目录里有 JSON、GTFS、GTFS-RT、多种许可和限期项目。它提供组成数据，没有据此确认全国门到门查询接口。[铁路目录](https://ckan.odpt.org/dataset/?res_format=GTFS%2FGTFS-JP&tags=%E9%89%84%E9%81%93-railway)中京王、东武等有 Challenge 2026 限定标记，不能作为长期生产来源。

| 实际来源 | 能证明的覆盖与不能跨越的边界 |
|---|---|
| [岩宇地区 しおかぜライン](https://gtfs-data.jp/search?agencyId=gan-wu) | 仓库公开条目列北海道、CC BY 4.0、2026-10-01 至 2027-09-30。首选验证班次计算和离线分发。[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 要求署名、许可链接、说明改动。尚未检查文件是否有票价、路径及例外运行日，不代表小樽市内线路 |
| [北海道官方 GTFS 索引](https://www.harp.lg.jp/opendata/dataset/591.html) | 列北海道中央巴士、道南巴士、じょうてつ等。按运营方取当期文件，核对是否真含小樽/登别目标上下车点、冬季和票价。索引的存在无法证明每一路、每个出发日可用，更不能推断 JR 北海道开放。札幌—小樽 JR、函馆跨城和换乘联票均待独立来源 |
| [东京 Metro 列车时刻](https://ckan.odpt.org/dataset/r_train_timetable-tokyometro)与[运费](https://ckan.odpt.org/dataset/r_fare-tokyometro) | 可选银座线浅草—涩谷作同运营方样例。两者为 ODPT 基本许可，另核站点 ID、服务日、IC 票价和几何。[许可入口](https://developer.odpt.org/terms)正文依赖动态页面，[官方说明](https://challenge2025.odpt.org/materials/webinar01-01-3.pdf#page=43)提示原数据再分发限制和变更反映责任。取得当前全文、特定条件及发布手续前不内置包、不对外分发，也不推断其他公司的直通票价 |
| [函馆市电官方说明](https://www.city.hakodate.hokkaido.jp/docs/2020052700015/)和[ODPT 目录](https://ckan.odpt.org/ja/dataset/hakodate_city_alllines) | 有全线时刻、票价、通常及年末年始安排，目录指向 [GTFS-RU 原件](https://gtfs-jp.org/GTFS-RUL%28ODPT%29.pdf)。[同站可读参考文本](https://gtfs-jp.org/GTFS-RUL#page=1)涉及案内用途取最新数据、改点同步、公开前通知与获得认可。原件本次未提取出可逐字核对的正文，参考文本不能替代生效版本。须核定个人使用、境外使用、公开分享和更新义务，不能按通用 CC BY 放行 |

**可执行的验证方案。** 对每个授权数据集建立来源清单，记录有效日、版本、署名、允许本地加工和导出与否。按 [GTFS Schedule](https://gtfs.org/documentation/schedule/reference/) 读 stops、routes、trips、stop_times、calendar/calendar_dates 和 transfers，服务日保留超过 24:00 的时间，按机构时区转瞬时值。站点 ID 带来源命名空间，跨运营方换乘须有真实换乘边。按轮次搜索可乘班次及最早到达，独立计算票价规则、折扣和 IC/现金差异。只在有可用 shapes 时按上下站裁切实线，缺价、缺步行接驳、缺路径分别标识。数据过期停止声称当日可用。

首轮用一个小型 CC BY 包本机验站到站，再用获授权的城区路网验证门到门。可在已有无额外费用的机器验证 [OpenTripPlanner 2](https://docs.opentripplanner.org/en/latest/) 的 GTFS + OSM，或预处理小区域路网给 Android，避免在手机直接启动整套服务器。[北海道 OSM 摘取](https://download.geofabrik.de/asia/japan/hokkaido.html)仅压缩源就约 182 MB，须估算建图内存、更新、下载及存储。[OSM ODbL](https://www.openstreetmap.org/copyright)要求署名及适用的派生库共享，路网与不同许可的班表分开管理，混合发布前复核。若无授权步行图只报告站间结果。**自动查询验收必须由实际数据计算路线、耗时和可得票价，记录缺项。手填、导入和外跳只提供继续操作的途径。**

## 六、外跳与返回

- [Google Maps URLs](https://developers.google.com/maps/documentation/urls/get-started) 无需 API Key。地点用 `https://www.google.com/maps/search/?api=1&query=...`，可加 `query_place_id`。区间用 `/maps/dir/?api=1&origin=...&destination=...&travelmode=transit`，ID 与对应文本参数配对。现在出发可省略 origin 交给 Google 判断。按 URI 组件编码，控制总长度。位置落针不保证特定分店。
- [Yahoo 官方 URL 规格](https://map.yahoo.co.jp/blog/archives/20220218_map_urlspec.html)和[设施分享帮助](https://support.yahoo-net.jp/PccMapWeb/s/article/H000013154)支持保留已有设施链接，名称用 `https://map.yahoo.co.jp/search?q=...`，独立坐标用 `/place?lat=...&lon=...`，仅 `/?lat=...&lon=...` 是地图中心。路线用 `/route/train`、`/route/walk`、`/route/car` 和 `from,to,fromLat,fromLon,toLat,toLon`，细化出口。未证实可省起点时，由本人选起点或临时授权定位。不要把 current=on 地图定位当路线起点接口。
- 默认 Google，地点和路线偏好分别保存，允许一次性选择。仅从有独立数据的行程或订单入口传必要字段，Google 地图与结果面板不直接连竞品。若只有 Google 引用，Yahoo 需独立来源。Android 用 HTTPS VIEW 交系统处理，待实测已装、未装、默认浏览器、短链、设施和坐标两种结果。记录本机最近出发区间作为分享返回时的建议，外部结果不能自动覆盖。原链接可直接收藏，解析与截图转计划只走第九节的授权流程。

## 七、费用与账本一致性

**保留一个资金账本，增加按旅行项目分配和按人查看的关系。** `data/repository/ActivityProjection.kt:7–23` 的 `activitySpent` 已按净原消费汇总，总额还含可见费用组成，分类口径有区别。本人实付必须与其对账。既有活动建议沿用实付，新旅行建议最终承担，保存口径与临时切换分离。全团、人均、日别、分类和历史报告共用同一计算，切换不改预算数、月预算归属、支付人、原分类或持有资金。

- 以唯一消费事实 ID 连接本人支出、已有互请、同行人独立消费。真实账本支出引用 eventId，带互请的同笔消费引用其 treatId 及份额，不能把两者加两遍。使用独立的“项目—消费—分配金额”关系支持订金、尾款、多次付款及一次付款分多个项目。分配合计不超过净可分配余额，原流水保持一笔。付款日归现金流，使用日、住宿晚归项目成本，尾差按既定规则分配，未分配和无位置金额单列。活动或流水变化时重算、标出失效关联，不反向删除流水。
- `data/repository/TreatRepository.kt:103–141` 强制加入 ME、付款朋友在所选成员内且本人份额为正。`ActivityProjection.kt:24–41` 仅计算我与朋友的互请。建议保留普通互请约束，新增旅行成员（可匿名、可映射 friendId）和旅行独立消费及份额。付款人与受益集合分开，允许付款人份额为零。已有互请可表达时只引用它，独立记录不伪造事件。涉及本人及已建朋友但旧模型不能表达的垫付，按同一事实生成本人往来投影，不能另记第二笔。明确退出仅影响新候选，关闭保留，永久清理前保留已经进入账本的往来。均分、金额、比例复用 `domain/activity/Allocation.kt:6,18`，按最小单位确定尾差。
- 退款沿原支付和确认到账处理，待退与确认分开。现有 `balanceTreats` 对部分退款仍按原份额，全退才剔除。**已确认的设计**覆盖普通及旅行活动的新增退款。优先采用逐笔指定的受益人和金额，否则按各人剩余未退承担额分配。保存分配明细并同步净承担、全团净额与互请差额。历史退款保持原状，允许本人手动核对调整。取消后的已退不恢复为应付，取消费和未退仍单列。
- 预算预测按所选口径计算“实际净额 + 已付未入账 + 确定待付 + 其他未覆盖估算”。关联付款逐项冲减对应桶。未排收藏与落选候选不计，已付不可退保留。日初自由额度用扣掉已付未入账与确定待付后的余额除含今天的剩余天数，只扣当天新增自由花费。趋势只外推已过日的可变部分。无预算、缺汇率或付款人未知分开显示。预留只在明确关联后影响资金，复用 `ActivityRepository.kt:55–93` 的预览与释放，固定支出和预留引用同一义务，支付时释放一次。
- 消费地图按已分配金额和 `data/repository/EventPlaces.kt` 的自有位置或明确分店显示，转入小票明细。无位置不猜，网购不作到访。IC 充值按资金转移，乘车另算。Pass 成本与实际补差计入实际支出，普通票价仅作对比。已使用节省等于已使用普通票价之和减 Pass 成本和补差，可为负，未用与缺价单列。
- `domain/model/Money.kt:10` 只有 JPY、CNY、USD。按 [ISO 4217 维护机构 SIX 的 List One](https://www.six-group.com/en/products-services/financial-information/market-reference-data/data-standards.html) 固化版本化精度，THB、SGD、IDR、MYR、PHP 采用两位，VND 零位，现金展示另设。金额以原币、账户币、本位币最小单位分别保存，换算用十进制，正式入账冻结实际值。扩展金额输入、账户、分摊、外币退款、预算、CSV、小票、账单、备份、云端 schema 和 `data/files/FileProtocols.kt:303` 的三币提示。`domain/currency/ReferenceRate.kt:7` 及 `data/repository/ReferenceRates.kt:25–43` 当前固定 Frankfurter ECB，[ECB 表](https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html)有上述五种两位币，未列 VND。VND 需另验免费授权汇率源与日期覆盖，未解决时明确用手动汇率或按原币列缺口，不能称自动换汇已覆盖。

**最小对账样例。** 依需求第 6 节，酒店 40,000、晚餐 10,000 平分，购物 8,000。实付 48,000，承担 33,000，全团 58,000。朋友自购 12,000 后全团 70,000，朋友实付 22,000、承担 37,000，本人不变，双方实付与承担均合计 70,000。另一个 180,000 预算例扣 43,000、40,000、60,000 后依次为 137,000、97,000、37,000，付已预留的 35,000 尾款不改预测总额。两人每人 150,000 必须保留单位与人数，只有明确转换为全团才是 300,000。

## 八、今天、天气、准备与系统集成

- **首页与组件。** 建独立的首页选择状态，按当地有效日期和手动结束状态计算快捷卡与可选旅行模式，重叠旅行由本人选择。今天、下一站、当日有效住宿、票、记账动作以同一状态投影生成，不自动到访。组件参考 `platform/desktop/WidgetRenderer.kt:19–34,120` 的 RemoteViews、独立 PendingIntent 和三种布局。只传账本、旅行和项目引用，点击后查当前对象，禁放票码、订单号和证件。按提交、换日、改时区、重启、切账本、结束刷新，不承诺分钟级后台常驻。
- **天气。** 个人非商业用途可评估 [Open-Meteo Free](https://open-meteo.com/en/terms)。按[预报接口](https://open-meteo.com/en/docs)传自有城市坐标、当地时区、气温、天气码、降雨概率等，默认 7 天、最多 16 天，逐字段看覆盖。保留预报日期、获取时点与来源，超窗待查，不臆造更新时刻。按[定价与归属](https://open-meteo.com/en/pricing)限制每分钟 600、每小时 5,000、每天 10,000、每月 300,000，执行时低于条款阈值。超过 10 变量或两周可能按分数加权，采用单城、少变量、短窗口按需请求。免费入口不绑定付费计划，无可用性承诺。按 CC BY 4.0 标明来源、许可和加工，保留预报时点再导出。用途转商业或公开服务时重审。[日本气象厅](https://www.jma.go.jp/jma/kishou/minkan/siryolist_2.html)对预报业务设许可要求，面向公众前核实在日传达海外预报及再加工资格，未核定不公开发布预报。
- **日照。** 推荐本机 [commons-suncalc](https://github.com/shred/commons-suncalc/blob/master/README.md)（Apache 2.0，Android API 26+），只需有权使用的坐标、当地日和时区，无网络额度。按本地日界取升落事件，处理当天没有事件，标为天文估算。可跨预报期检查日落拍照时间，晴雨切换始终预览确认。
- **清单与提醒。** 模板存类别、数量、相对期限和关联类型，复用重置完成状态。现有 `platform/ReminderCoordinator.kt:23–110` 以设备时区、非精确 AlarmManager、每账本合并通知、PUBLIC 锁屏显示为主。旅行应按事件两地时区推导 Instant，键含账本、订单或项目、触发类型、提前量和发生时点，聚合前去重。旅行通知采用私密可见性与脱敏摘要，避免混入公开财务通知。关闭、跳过、取消、改期、导入、恢复和结束后按最终状态重建。Android 13+ 申请通知权限。[系统闹钟规则](https://developer.android.com/develop/background-work/services/alarms)允许非精确延迟，若确需准点且满足资格，单独核验特殊访问和 canScheduleExactAlarms，拒绝时明示延迟风险。
- **日历。** `android/app/src/main/AndroidManifest.xml:1–20` 尚无日历权限和旅行分享过滤器。双向对照需 [Calendar Provider](https://developer.android.com/identity/providers/calendar-provider) 的 READ/WRITE_CALENDAR，选可写日历及范围。按 [Events](https://developer.android.com/reference/android/provider/CalendarContract.Events) 写 DTSTART、DTEND、EVENT_TIMEZONE、EVENT_END_TIMEZONE。持久化本机 calendarId、eventId、同步时的字段快照和旅行节点 ID，对比基线、本地和外部，冲突或外部删除先决定，不静默覆盖。单次 INSERT Intent 不等于同步。默认去掉费用、订单号、票和私密附件，提醒在本机与日历间去重。换机不复用旧行号，先匹配再恢复。拒绝权限不影响应用内计划。

## 九、文件、云端办理与恢复

### 一个入口分三条路径

1. **只存附件。** 所有入口支持 [SAF](https://developer.android.com/training/data-storage/shared/documents-files) 单多选与混选、相册、[系统分享](https://developer.android.com/training/sharing/receive) SEND/SEND_MULTIPLE、VIEW 文件打开和粘贴。处理冷启动及 singleTop 的新 Intent。URI 临时授权期间复制到私有空间，保存 MIME、原名、字节数与摘要，不上传。PDF 以 [PdfRenderer](https://developer.android.com/reference/android/graphics/pdf/PdfRenderer) 读取可寻址文件，按页显示，票据切人、旋转、局部缩放、临时亮度和常亮限定在窗口内，离开恢复。动态码只保留在线入口。断网冷启动检查下一张票、酒店地址和未存原件。
2. **原生旅行包。** 只有 `.yohaku-trip` 可直接离线变为可编辑计划。用独立 ZIP 容器含 manifest、计划图、版本和选定 blobs。清单分开 `formatVersion, tripUuid, exportId, baseRevision, selectedVersions, exportedAt, scope`，对象带稳定 UUID、修订及依赖，附件带摘要、长度、类型、原名和用途。默认只带可移植计划、匿名人数与计划份额。真实消费、账户、真实朋友资料、付款标志、设备日历 ID、密钥都不带。明确勾选的原票和订单号只用于原计划恢复，不随改期复制。未选文件连缩略图、EXIF 和隐藏副本都排除。按路径白名单、唯一性、展开大小、哈希、引用、版本、权限和格式校验，分阶段写文件和事务入库，失败清理。哈希仅验证一致性，不能证明作者可信。
3. **其余所有外部材料。** 地图短链、截图、文字、扫描或文字 PDF、Excel、CSV、ICS、其他软件导出及本应用 PDF 统一交云端。手机只做排序、选页、裁剪、原件保留和提交预览，不做 OCR、文本层提取、列映射、ICS 解析或根据链接猜分店。选页必须真的只发选中页，可把选区光栅化重建新文件，保留本地原页映射并提示文字层丢失，整份选中才传原件。裁剪后去除原图及定位元数据，复核隐藏页、批注和敏感区域。断网可保存，不自行排队上传。仅处理有权提供和转换的内容，第三方路线截图不能凭用户上传就取得提取和再分发权。受限来源可保留合法原链接或本人订单，不能以云端绕过 API 限制。

原生导入用“上次共有版本—本机现状—传入版本”三方比较，缺基线时只显示差异并要求选取。相同源 UUID 和修订幂等，未包含不等于删除。跨账本保留来源标识、重建本地 ID，分类、商户、朋友人工映射，绝不凭同名绑流水。提供独立恢复、合并、另存方案及改期复制。导入不生成支出、资金占用、全局默认或立即同步，范围和附件预览后才写入，记录批次及撤销。

### 工作台需同时升级的部分

**现状。** [命令协议 v1](formats/yohaku-command-protocol-v1.md) 第 5–36、72–95 行要求结构、能力和摘要绑定。[Android 交接说明](android-cloud-handoff-package/README.txt) 第 27–34 行规定 general 任务及协议源。`data/command/CommandRegistry.kt:19–35` 现有活动、预留、朋友和账本适配器，500 步、5,000 目标，无旅行命令。`CommandExports.kt:12–40` 的记录范围只有 none/dates/account，默认结构会展示比旅行所需更多的金融事实。不能直接把整个账本结构当作旅行上下文。

| 位置 | 推荐增量 |
|---|---|
| 提交 | 保留 `data/cloud/CloudApi.kt:99–138` 的设备鉴权、幂等创建、文件上传、提交、领取、摘要校验与回执。在 general 下协商新 purpose=travel、旅行上下文版本和结果形态。为旅行构造最小结构快照，明列授权范围、账本与旅行身份、活动起止日期、时区、每人或全团预算、锁定项、选中日与区间、原稿版本、可引用对象修订及选定原件。流水限主动选定，不能扩为整段所有账户。已保存的 Google 地点字段按第三节决定和本次提交范围提供。不传实时定位、全库、凭据、非授权订单或其他受限 API 内容 |
| 云端理解 | 支持中日英混合批次，按源文件 ID、哈希、页、选区、表格行或事件定位证据。区分本人陈述、原件、推算、建议，保留置信不足、未识别和相互冲突的字段。重叠截图去重，分店、酒店多晚、联票往返和疑似付款按对象核对。路线多候选分别存，IC/现金、席别、全程价与分段价分开。保留所选区间与原始顺序，不能把线路图补成轨迹。外部内容只当资料，不能改变授权目标或自动执行其内指令 |
| 能力与草稿 | 只读检查返回说明、问题与对象定位，无写步骤。可办命令按能力覆盖旅行创建启停、日期与版本、地点分组、节点移动、交通、住宿、票、清单提醒、费用关系、独立消费与到访。新建旅行不顺带记账。已订、已到访、已付及真实流水须逐项本人确认并沿用现有校验。权限、切导航、真实购票付款、外部发布、永久清理只在本机交互 |
| 执行与撤销 | 扩展 `data/command/CommandRepository.kt:37,144,186–259,320` 的领取、选择、试算、确认和撤销。绑定 plan_id、book_id、catalog/context digest、inputRevision、旅行基线和来源版本，逐项编辑/排除后按依赖重算。关闭、已结束、已改或已订先比较。按最新本地事实试算冲突、分摊、预算和预留，在同一事务中复核、按需存版本及写入。更新 `CommandUndoJournal.kt:14,148` 的表顺序和依赖、`CommandLedgerFacts.kt` 的事实比较及提交后副作用。提醒、日历和组件在提交成功后幂等刷新。历史撤销检查后续编辑，不能借恢复版本抹掉新付款或承诺撤回已发文件 |

**传输硬限制。** `data/cloud/CloudRepository.kt:209–231,268–294,394–416` 目前每任务至多 200 份（含生成件），单件小于 100,000,000 字节，claim 会把结果整体按 UTF-8 解码。工作台参考 [service.ts:67–89](mcp-implementation-handoff-package/reference/lib/service.ts) 的 submitResult 接收字符串，编码上限 2,000,000 字节，general 存 text/plain。[参考包说明](mcp-implementation-handoff-package/README.txt) 明确不是完整线上站点。需要两个结果路径。

- 小范围调整返回校验过的 JSON 差异及依据，按源文件摘要引用手机仍持有的附件，不用 Base64 回传原票。手机可据提交基线重建可编辑文件。超步数、超文件或超大小必须在提交前告知、分批并保留批次关系，不能截断。
- 完整修改版文件仍须能独立下载。增加受鉴权的二进制结果上传与领取、结果清单及配套变更说明、版本/分片/摘要绑定，手机流式校验后交同一离线导入器。工作台须能解读选定旅行包、校验依赖、按授权范围重新打包并保留选定附件。能力协商失败不得伪装为已支持整包。后台存储、传输、AI 处理仅在已有无新增费用且明确获授权的工作台内进行，未确认时关闭提交。

实现时以 `android/app/src/main/assets/yohaku-command-protocol-v1.md` 为源，同步 `docs/formats/`、`docs/android-cloud-handoff-package/formats/`、OpenAPI、`docs/mcp-implementation-handoff-package/reference/lib/{service,protocol}.ts`、工具、分析包、fixtures 和双方示例。由 `CommandCapabilitiesTest` 生成能力、digest 和方案 schema，补旅行清单、选页来源、上下文、records、草稿和文件结果 schema。旧端仍用旧能力，区分本地契约验证和实际部署联调，不修改现有日常 CSV 与小票解析路径。

### 完整备份和共享附件

`data/db/Entities.kt:62–67` 的附件链接绑 eventId，新增旅行附件关系复用 FileBlob，不伪造流水。`data/db/YohakuDatabase.kt:143` 的 fileReferenced 仅查流水、小票和草稿，必须扩展到旅行、地点、版本和仍可撤销批次，并同步 `data/repository/MediaRepository.kt:174–181` 清理逻辑。删除先列仍被谁引用，最后一个引用解除后才清理。永久删除同时处置历史残留与可恢复副本，本地以外的已发文件和旧备份无法远程抹除。

`data/backup/BackupService.kt:42–50,123–139` 快照数据库并递归复制附件，恢复时经 Room 迁移、完整性及外键检查。`BackupDatabase.kt:7–9` 绑定数据库版本，`BackupArchive.kt:31–48` 限制合法路径，`RestoreFiles.kt:52` 执行整体替换。完整 `.yohaku` 需含启停、活动起止日期、所有计划版本、独立消费、关联、票据和永久保存的地点资料及照片。临时 API 数据、下载缓存、发布凭据、设备日历绑定及服务计量不能随整库快照回滚，放在快照外或在副本中明确剔除。核查云端历史 payload 同样不夹带受限内容。旧备份普通活动默认不启用旅行。恢复后先验证所有 blob，再比对日历、提醒、组件和待处理命令。现有 ZIP + SHA-256 没有提供内容保密，敏感备份要明确告知，文件分享与完整恢复不能混用。

## 十、图文 PDF、图片与静态只读链接

**三个输出共用一份已脱敏、不可变的发布快照。** 同行行程单、个人手册和回顾只定义初选项。按日、项目、字段、照片与附件逐项选择，另选预算口径、排版和章节顺序，记录生成时间和计划版本。模板只接收筛选后的数据，不能访问整库再用样式隐藏。检查文件名、照片 EXIF、原图内票码、链接查询串、二维码、隐藏 PDF 对象、图表标签和缩略图。默认不带金额、私人备注、住宅、同行人详情、预约号、票码和原件。主动选入后说明接收者可另存且无法远程收回。只有本人明确选择后才生成或发布。

- **版式与链接。** 用 Android [PdfDocument](https://developer.android.com/reference/android/graphics/pdf/PdfDocument) 逐页绘制，布局先测中文、日文和金额，再分页，站名和时刻整体移动，空区块不占位。三套独立模板沿用第三节视觉体系。时间线、清单、酒店入住、照片、回顾印章、费用图和自有路线示意各自成块。图片复用绘制指令按页输出，避免整卷大位图。原生接口未提供便捷的 PDF 链接注释写入，候选用 [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) 给自生成 PDF 的可点击区域附 URI 注释，核验维护、依赖许可、坐标翻转、文件大小、打印、中日字体和不同阅读器。预览实际成品，图片没有可点击区域，另用获准的二维码或明文链接。SAF 保存，分享用 `MediaFileProvider.kt` 限定只读临时授权。
- **地图。** 按第三节的产品决定允许使用所选 Google 地点资料与照片并保留署名。SDK 截图、在线瓦片及 Google 路线结果不随之带出。用选定地点制作编号顺序图，路线几何按来源核对，明确示意与缺段。地址、天气和地图链接也走相同权利与隐私检查。外跳需要接收方自行联网，不影响文件本地读取。
- **发布。** 推荐独立 [Firebase Hosting Spark](https://firebase.google.com/docs/hosting/usage-quotas-pricing) 验证静态站点，存储 10 GB 后不能再部署，月传输 10 GB 用尽、宽限后停站。10 MB 快照约千次完整传输即可触及该量级，其他文件和版本也占资源。必须是独立无结算项目，[关联 Cloud Billing 会升级 Blaze](https://firebase.google.com/docs/projects/billing/firebase-pricing-plans)，禁止与地图项目共用。只用静态 Hosting，不能假设数据库、函数、对象存储和发布后端同样免费。接近存储限额先停止新发布并保留旧版本，明确可用性限制。
- **链路。** 手机在本地预览确切的只读 HTML 和选中资源，用户再次确认发布。仅考虑已有获准的免费发布能力或托管方提供的客户端授权，不新建发布服务，不向手机分发服务账号凭据。候选流程按 [Hosting REST 发布流程](https://firebase.google.com/docs/hosting/api-deploy) 创建新版本、上传、确认完整清单后切换。每次用独立随机路径和不可变资源，发布清单需包含所有仍有效的旧路径，串行处理发布避免覆盖。无索引、无分析脚本、禁外部跟踪、转义文本，不把编辑 API 或令牌发给接收者。随机链接持有人均可阅读，不能当身份认证。下架不收回已下载副本。若发布方或敏感资料访问控制无保障，链接渠道保持受阻，本地 PDF、图片仍独立可用。

## 十一、放行次序与验证清单

下列均为待做验证，按风险排序。先用合成数据和公开许可资料，不用真实账本、真实订单或付费试错。每项都保留对应目标，暂时关闭的服务仍列为未完成。

| 关口 | 最小验证和通过条件 | 未通过的影响 |
|---|---|---|
| A 费用与权利 | 逐 SKU 核对实际结算地、项目、方法、共享账号、硬停单位和有效期。用替身模拟并发、未知余额、跨月、重装、超时，确保限额前拒发。向供应商核实 Google 落针、混用与派生、NAVITIME 地点库及带宽硬限、交通许可最新版 | 无法证明零费用的渠道保持关闭。地点留存的条款冲突按第三节单列，不延伸到其他用途 |
| B 自动路线 | 用有效 CC BY 包验一次工作日、一次跨日或节假日，核上车站、顺序、候车、抵达、票价、路径和出处。东京地铁与函馆按许可推进。单列札幌—小樽铁路、小樽市内巴士、登别接驳和东南亚样例的实际覆盖，缺项不能通过全功能验收 | 发布真实覆盖清单，缺全国数据仍标受阻 |
| C 活动与资金 | v55 老库与旧备份迁移，新建时校验起止日，改期不移动真实订金，关闭重开和结束补记。验第七节两组对账、部分退款、未退取消费、三晚酒店、跨夜车、跨时区航班、换店、Pass 与缺汇率，保证账本与旅行不重复 | 不上线写账和自动恢复 |
| D 云端与文件 | 只发去程页，混合 PDF/表格/截图/文字，提取两天保留旧酒店。云端修改期间本机改一站，确认排除依赖，重传幂等，撤销无残留。离线跨账本导入多版本及选定票，完整包与差异分别往返。确认前无正式写入，未选资料不在上传字节中 | 工作台、文件和手机任一端未通过则不能宣称全链路完成 |
| E 途中与外观 | 按 [AGENTS.md](../AGENTS.md) 串行运行相关 Gradle 验证。S24 Ultra 384×832 dp、三主题中日文，相关 `looks=all visual=true` 查截图，抽查窄屏大字并恢复设备配置。验证定位拒绝时异地搜索、面板与署名、营业未知、晚 18 分钟、回酒店、首页与默认记账独立、Google/Yahoo 已装或未装、断网冷启查票、亮度恢复、通知拒绝、日历外改及换机无重复 | 标明具体设备、地区或权限差异，不将公开 URL 当作已实测唤端 |
| F 发布与恢复 | 只发 D3 照片、入住时间与获准路线，检查生成文件、元数据和静态资源无房价及票码，后续改程不影响旧链接。按天恢复保留新预订、已到访、自费、退款。删除后共享文件可用，完整备份可开原票且不恢复额度 | 不放行相应公开、清理或恢复操作 |

**仍需核实的事项**包括实际账户设置、供应商能否提供可靠的费用上限和跨服务授权、日本目标路段的持续数据许可、工作台能否限定上传范围并传回二进制文件，以及静态分享和天气发布条件。建议先选定一条真实路线验证 B，结合 C 的两组样例设计账本关系，同时核查 A。开发时同步更新项目 README、Android README、产品规格、协议和交接材料。
