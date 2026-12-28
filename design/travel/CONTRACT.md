# 余量旅行交互设计稿 · 协作约定

第三阶段仅制作可操作的 HTML 设计稿，独立放在 design/travel/，不要改现有应用、历史稿、协议或其他人的文件。产品依据是 docs/travel-plan.md 和 docs/travel-architecture.md（含修订与 D1/D2）。页面必须能从正常操作进入；预览工具和直接指定页面仅供验证，不能替代产品入口。无真实网络、账本、上传、发布或外跳。使用本地资源和原创矢量图。真实表单、切换、预览、确认、保存后反馈或状态变化，不用一行提示替代实际流程。保留危险操作后果、日中双语、触控尺寸及无障碍名称，少用解释性文案。设计师按姓名空间分工，整合后还会安排实际截图复核，不必等其他人文件完成。

## 文件与运行

index.html 通过普通 script/link 顺序加载，直接 file:// 可用，零构建、零外部依赖。运行时 core.js 先定义 window.T，然后加载 themes/{magazine,journal,objects}.js、screens/{activity,plan,places,booking,money,prepare,exchange}.js，最后 T.start()。CSS 顺序 base.css → 同名 screens/*.css → themes/*.css。脚本用 IIFE，模块顶层只注册路由和自有函数，不立即读取其他模块。示例入口 index.html?theme=magazine&lang=zh&page=overview&phase=before&scenario=normal，lang 为 zh/ja，phase 为 before/during/after。桌面可切换主题、语言、旅行阶段、演示状态和重置。移动端内容为 384×832，兼顾 320 宽与大字。典型演示场景 scenario 为 normal/empty/loading/offline/error/denied/quota；对有关页面做对应设计，允许用户恢复正常和重试。所有表单值均需转义，演示只在内存中变更，不提交到任何外部。

## 共享 API（core.js 提供，业务模块和主题按此使用）

~~~js
(() => {
 const {S,t,esc,icon,act,go,back,render,toast,page,btn,row,card,section,chip,field,sheet,close,ask,art}=T;
 page('example', () => ({
   title:t('标题','タイトル'), // 普通文字，壳负责呈现，长标题可省略
   tab:'overview', // 'overview'/'plan'/'map'/'money' 显示旅行底栏；'life'/'home' 显示全局栏；不传隐藏底栏
   actions:btn(t('编辑','編集'),()=>go('edit'),'link','edit'), // 标题右侧 HTML
   body:section(t('标题','見出し'),card(row(t('名称','名称'),'¥800',()=>go('place',{id:'canal'}),'pin'))),
   foot:'', // 可选，固定底部操作区 HTML
   mount(root){} // 可选，DOM 渲染后 root 是 #screen，绑定手势等
 }));
})();
~~~

- S 是共享可变对象。t(中文字符串,日文字符串) 返回当前语言，所有可见文案都提供自然翻译。esc(v) 转义 HTML。icon(name,size=20) 返回内嵌 SVG。art(name) 返回宽高 100% 的无文字主题插画 HTML，外层显式给尺寸，name 为 cover/canal/cake/hotel/train/plane/bag/stamp/empty/city。不得用 emoji 充当图标。
- act(fn) 返回可直接嵌入 HTML 的完整属性字符串，例 <button ${act(e=>go('map'))}>…</button>。fn 接收 click 事件。btn(label,fn,cls='btn',iconName='') 返回 button HTML，cls 是完整 class，可用 'btn primary'、'btn danger'、'link' 等；row(label,value='',fn=null,iconName='',note='') 返回一行 HTML，fn 非空带点击和箭头；chip(label,selected,fn) 返回可点标签；以上 label、value 和 note 均为纯文本，由 helper 转义。card(html,extraClass='') 返回面板；section(title,html,actionHtml='') 返回带标题段落；field(label,name,value='',type='text',placeholder='') 返回 label 和 input，name 同时作 id，用 DOM 取值。以上 helper 同步返回字符串，无 VDOM。
- go(pageId,params={}) 入栈，S.params 是新参数对象，back() 返回上页，render() 保留当前页滚动刷新；toast(text) 非阻塞。sheet(title,bodyHtml,footHtml='') 打开底部弹层，替换既有弹层，close() 关闭弹层，go/back 会关闭弹层。ask(title,consequence,confirmText,fn,danger=false) 确认弹层，确认时先关后回调。render 不关闭现有弹层，需显式 close 或重开。act 回调在弹层覆盖时不能让底页失效。
- icon 名称统一 back/right/down/close/more/add/check/search/map/pin/locate/layers/route/clock/calendar/home/life/chart/wallet/ticket/bag/list/heart/star/food/shop/hotel/train/plane/bus/walk/car/bike/boat/cloud/sun/snow/rain/people/user/bell/gear/edit/trash/share/copy/file/camera/image/phone/globe/refresh/alert/info/lock/drag/swap/filter/eye/plus/minus/compass/book/arrow/download/upload/history。无名 SVG 使用可见替代图标。
- T.themes[name]={art(name),header(view),nav(tab),card(html,extraClass),section(title,html,actionHtml),row(label,value,fn,iconName,note),btn(label,fn,cls,iconName),chip(label,selected,fn),field(label,name,value,type,placeholder),sheet(title,bodyHtml,footHtml)}。各函数均返回 HTML，除 art 必需外可按设计选择覆盖；主题需实现独立 header/nav 并至少覆盖 section、card、row 等关键组件，配合 CSS 形成独特结构，不能只变色。T.base 提供同名默认渲染器，直接调用不进入主题本函数递归。header(view) 需包含 view.actions，根页面 overview/plan/map/money 没有 actions 时放更多操作 go('menu')，旅行返回 back()，home/life 无返回。T.navItems(tab) 返回 [{id,label,icon,active,fn}] 含中心加号，按顺序输出。自定义 sheet 必须提供可访问关闭按钮。所有按钮清晰可触摸。
- #phone[data-theme="magazine|journal|objects"][data-page][lang] 下结构为 #status、#head、#screen（独立滚动）、#foot、#nav、#veil（弹层）、#toast。header/nav/sheet 渲染器只返回容器内部的 HTML。基础 CSS 由核心提供 .card .section .heading .row .btn .primary .danger .link .chip .selected .field .sheet .muted .num .flex .between .wrap .grow .grid2 .stack .tag .warning .actions，行与栅格可缩、长字折行。#screen 默认左右 padding 为 var(--pad)，各模块仅新增带自身前缀的 class 和局部 CSS。主题通过 #phone[data-theme=...] 限定样式，提供 --bg --paper --ink --muted --accent --on-accent --warm --line --soft --danger --r --pad --shadow --font --num。壳和主题共同保证表单、选中态、卡片、空状态、页脚、弹层、详情各有该主题设计。
- S.theme, S.lang, S.phase, S.scenario, S.page, S.params, S.day (1–8，初值 3), S.trip={name:'北海道冬季旅行',start:'2027-02-08',end:'2027-02-15',budget:180000,enabled:true}, S.budgetMode='mine' ('mine'承担/'paid'实付/'group'全团)，S.spent=43000、S.due=40000、S.estimate=60000（日元）。S.places 为 {id:{id,zh,ja,icon,art,x,y,liked}} 字典，x/y 为地图 0–100，S.days 为 {1:[节点],...,8:[节点]}，节点 {id,placeId,time:'09:37',minutes:60,cost:0,locked:false,status:'planned',mode:'walk',travel:12}，mode 和 travel 为到此站的方式和分钟。T.name(id) 返回当前语言地点名，T.city(day) 返回城市，T.yen(value) 格式化日元。D1–D8 城市札幌、札幌、小樽、登别、登别、函馆、函馆、札幌。D3 节点按序 n-hotel/n-sapporo/n-otaru/n-canal/n-cake/n-sushi，placeId 分别 hotel/sapporo/otaru/canal/cake/sushi；另提供 lawson/glass/music/airport。D3 用规格中 08:30 酒店出发、08:52 JR、09:25 到达、09:37 运河、10:43 LeTAO、12:00 寿司的 ¥800/¥2,000 示例。其他自有状态置 S[模块名+'Data'] 或独立前缀。其余全局变量由核心维护，切换语言主题不丢业务状态。
- 可跨模块调用 T.routeMap({day:S.day,focus:'canal',compact:true}) 返回无外层高度的 SVG 地图字符串（places 提供，调用方包固定尺寸容器，其他模块未加载时降级 art('city')）。T.routeMap 在脚本加载时注册，勿待首次进入地图。地图标记元素有 data-place=地点id。

## 页面归属与必达交叉入口

括号内为路由 ID，全部为字符串。核心提供加号面板与两套底栏，全球非旅行栏目仅需有合理的原应用返回路径。下列 ID 为跨模块合同，拥有者应全部注册，可另加带模块前缀的内部页面。各模块不得覆盖别人的路由。跳转使用 go(id, params)，无参数直达也要有合理示例。地点用 {id:'canal'}，节点用 {node:'n-canal'}，预订用 {id:'jr'}，其他对象可附加自行约定参数。各模块在 coverage/模块名.md 简要列每项功能的实际起点 → 按钮 → 目标页/状态和限制，不能只列路由名。

| 文件名 | 注册页与衔接 |
|---|---|
| activity | home、life、create、overview、menu、settings、usage、widget。总览含出发前、途中、回顾入口，after 调用 T.reviewBody()（prepare 提供 HTML）。进入 travel 走 overview。菜单要能去 versions、import、cloud、share、copy、settings、usage。总览去 bookings、favorites、checklist、tickets、plan、map、money、review。首页实现场景切换和全局默认记账独立。|
| plan | plan、node、add、leg、day、optimize、alternatives、versions。与 map/place/favorites、booking/transport/stay、entry、import/cloud/share 的指定区间/日联动。|
| places | map、place、favorites、library、nearby、search、external。含 T.routeMap。library 可从 life 独立进入。加站回 plan 或展示插入位置。|
| booking | bookings、booking、tickets、ticket、transport、stay、pass。订单与付款到 entry/link，导入到 import，地点到 place。|
| money | money、entry、friendPay、link、ledger、refund、split、reserve、budget、costMap。entry 接收 {id:地点id} 或 {booking:订单id}。|
| prepare | checklist、reminders、calendar、weather、review、footprints、copy。实现 T.reviewBody() 返回回顾内容用于 overview 结束态。回顾去 share。|
| exchange | import、cloud、claim、share、export、package、backup。处理三种资料入口、原生包、云端历史、导出、预览与分享。本机仅模拟，不传送、不落真实账。|

核心加号可到 entry/friendPay/add/transport/stay/booking/import；底栏依次 overview/plan/加号/map/money。action 和表单均在页面或弹层中实际可操作。功能作者针对三种主题编写必要的差异布局（按 S.theme），主题作者负责全面独立视觉。业务稿和覆盖表要与真实入口一致，没完成的状态明确记录。最终集成时由主线程检查导航、实际可达性与视觉，不用虚假成功代替交付。

## 跨页修订接口（功能审查第一轮）

以 [F01–F26](coverage/functional-review.md) 为共同验收路径。下列函数挂在 T 上，按调用时查找，模块加载期间只注册，不跨模块立即调用。只在本机设计稿的内存中模拟。无后端也必须让用户能看到保存的结果、撤销或解除后的实际影响。禁止用渲染表单时改写财务数据的方法同步。各作者在自己的 coverage/模块名.md 末尾记录编号、最小测试路径、已实现与残留；不覆盖原审查。

### 当前旅行与导航

- core 负责 F07/F09。提供 T.dayList(trip=S.trip) → [1,...,N]、T.dateOf(day,trip=S.trip) → 'YYYY-MM-DD'、T.city(day=S.day,trip=S.trip) → 当前语言的当日城市，优先 trip.dayCities[day]，否则示例专用城市或 trip.cities 第 d 个（不足取最后）；T.zones → IANA 时区字符串数组（至少并集原 activity 与 booking）；T.offset(zoneId,date) → 当日正午与 UTC 的时差分钟。新旅行不能沿用北海道，示例判断用 trip.sample !== false。go 到旅行根页（overview/plan/map/money）统一清理旧旅行子页栈，仅留来源 life/home，保留正常编辑返回，根之间跳转不要反复压栈。核心在 render 开头初始化 T.activityInit?.()、T.bookDB?.()、T.syncJourney?.()，按此顺序，前两者仅建初始数据且不导航。切换期间禁止初始化旧旅行的数据。三者不得递归 render。不要因演示状态影响真实示例行程。
- activity 负责 T.activityInit() → 当前 data()；T.members() → 当前旅行所有有效付款/同行人 [{id,name}]，含第一位本人 id='me'，后续 ID 字符串稳定，按朋友 ID 和匿名席位构造，随语言返回称呼；示例统一为我、小林，保留小葵等候选。T.setMembers(list) 接收同结构含本人数组，保存当前名单，供 money 增删同伴；移出成员仍应可查其历史。T.addTrip(seed) → 新 record，按当前活动 records 结构注册但不跳转，自动生成唯一 id，字段含 name,start,end,dayCities(数字键→字符串),cities(顿号分隔),zone,budget,people,schedule,prepareSeed；T.selectTrip(id) 切换 S.trip 和会话，无导航；T.openTrip(id) 切换并进入总览；T.removeCreatedTrip(id) 供 exchange 撤销新建。切换前保存旧会话，按 id 隔离当前数据。S.exchangeData 由 exchange 自行按旅行隔离，activity 不删不换整个 exchangeData，永久清理前先 T.purgeExchange?.(r.id,revokeLinks) 和 T.clearTripCosts?.()。activity 负责 F01/F07/F08/F14/F18/F19/F20/F22；使用 T.city、T.planSummary(d) 及 T.bookDB() 的实际结果，按计划时间/未处理事项动态展示，D4 无项目可继续演示。
- exchange 在新建导入时先 T.addTrip(seed)，记下原旅行 id，T.selectTrip(新id) 写入新增项目（先 T.bookDB()），写完 T.selectTrip(旧id) 回原页，成功按钮 T.openTrip(新id)。生命周期由 activity 处理，批次留在发起旅行。不要在整个批次里传递全局可变的当前旅行引用。prepare 的复制也用同一接口，按原格式补 bookingData 候选及 prepareSeed。T.purgeExchange(tripId,revokeLinks) 清当前记录，保留其他旅行及独立备份。已发布资料尊重用户选择。

### 订单、路线、清单与费用

- booking 负责 T.bookDB() → 现有 db() 数据，保留 orders/files；T.saveOrder(o) 用于提交并同步行程和费用，T.bookImport({type:'stay'|'ticket',id?,title,placeId,day,time,cost,minutes?,endDay?,batchId}) → 新增的订单 id（不重复覆盖相同已有订单，查重由 exchange 预览）；T.bookRemove(id) 撤销新订单和投影；T.bookAttach(orderId,{name,kind,pages,src?}) → 附件 id，T.bookDetach(fileId) 解除该附件。T.bookTitle(order) → 订单可读标题。T.bookAnchors(day) → {start,end}，每项 null 或 {placeId,title,stayId}，从有效住宿和 overrides 读取；T.setBookAnchor(day,side,placeId) 写相同覆盖（side=start/end，null 取消，'auto' 还原）。booking 提供数据，plan 负责将锚点映射为实际时间线节点，避免重复和多算。booking 改单时对既有/示例节点作取消解锁并保留历史，plan 动态判断。提醒用 order.remind（分钟，0 有效），prepare 读取并双向更新。booking 从 S.params.from/to 解析目标节点 id（与 plan.travelParams 核对），保存时将下述 manual 写到目标节点，不加站；取消还原原移动。订单录入保留 T.members() 和时区来源。负责 F02/03/05/07/08/10/11/13/17/24/26。
- plan 负责 T.planSummary(day) → {rows:[{n,start,end,alerts,missing,...}],errors,...} 使用现有 project() 返回结构，start/end 单位为当天分钟；提供 T.planAnchors() 在订单或住宿变动后按 T.bookAnchors 同步住宿节点。只在有变更时维护真实端点，不能每次重建引起用户编辑丢失。booking 在保存、取消和导入时调用 T.planAnchors?.()，plan 在首次初始化时也要处理已有住宿。特别保持 D3 到午餐的时间验收；自动返回点不参与地点计数、额外费用、到访，复用原酒店出发。F10/F25 共用到站的 node.manual={from:前一节点id,mode,travel:分钟,fare,summary,distance:null,depart:'HH:MM',arrive:'HH:MM',bookingId?:订单id}，plan 按固定发车计算等待和错过冲突，不能当弹性移动。bookingId 指向订单时费用由订单承担，不能与路段重复。plan 负责 F04/05/07/10/11/16/19/25。
- places 负责 T.placeHours(id,day,hhmm) → true/false/null，包装原 openAt，包含休息日、停业、筹备和未知，plan 按实际起止调用。T.savePlace(id,scope,on) 只改 'library' 或 'trip' 目标的收藏，on 为布尔，返回修改前是否已收藏，供 exchange 导入/撤销。F04/07/09/15/16。非示例旅行不要套北海道底图地名，没有位置时保留地图空态。新自由节点用唯一 id、cost 和 status。
- money 提供 T.syncJourney()，由 core 每次 render 前调用，按当前生效订单、节点、单独手填交通和同行名单幂等更新费用模型与 S.spent/due/estimate，不能重复插入或触发导航/重绘，严禁浏览产生业务变更；账单样例切换保持独立。T.moneySummary(mode=S.budgetMode) 返回现有 stats 结构 {x,d,e,u,total,b,left,free,extra,...}；T.clearTripCosts() 用于永久清理，先加载流水后移除旅行专属内容，保留真实流水、预留与往来。F03/04/06/08/12/20/21/22。首屏 43000 / 40000 / 60000 不变，样例 n-cake 对应 cake，n-sapporo 对应 jr，gate 对应 ticket，示例 sushi 在其他预计中，不要重复算。主体自动同步由 money 负责，其他模块只更新订单和 S.days 后 render 或 go。按 T.members() 稳定 ID 映射，费用侧变更用 T.setMembers。保留此前修复的月预算归属。
- prepare 负责 T.prepSummary(day) → {weather:字符串或空串,items:[{name:字符串,done:boolean,kind:0或1}],reminders?:...}；不可用天气不能编造；T.setOrderReminder(orderId,minutes) 设置或更新该订单单项提醒，返回旧分钟值，传 null 时移除覆盖。读取真实订单，取消后移除无效提醒。F02/07/12/17/20/23。照片保持原有协议。
- exchange 负责 F01/02/07/08/12/13/14/15/25/26，调用上面定义的接口，按当前旅行和选定内容构造真实预览，按批次记录逆操作。订单、票据、提醒和收藏不再只写办理记录，已存在时向用户显示真实合并行为。未选页、错过车次、取消、关闭及冲突须有可复核状态。

如有无法表达的情况，先使用兼容扩展并在交付中明确列出。禁止跨作者持久修改；各自核对自己的 API，集成时由主线程交叉验证。仍只做高保真设计稿，勿引入后端。

## 功能复审后的协作约定

对照[独立功能复审 N1–N7](coverage/functional-recheck.md)，本轮只处理已确认的问题及直接相关的联动。

- N1 由 exchange 写入、plan 推算。自由安排明确给出的计划时刻用节点 `preferredTime`（当地 HH:MM）保留，`time` 仍是展示和推算结果。首站或未核实接驳时保留明确时刻，早到时允许空档，确实赶不及时提示冲突与可达时刻。后续用户改为弹性或只排序时可清除该偏好。不能把所有自由节点变成不可移动的预订。plan 提供 `T.refreshPlan()` 触发当前旅行既有的端点与时间重算，不导航、不重绘。exchange 在应用和撤销后、记入比对状态和切换旅行前调用，并用稳定源项目标识区分 N3 的同地点多次到访。撤销需恢复原时间语义，单纯打开行程不能导致撤销误判。
- N2 由 booking 负责订单投影、排序和窗口资料，plan 负责计算。保留原有 `kind`、`booking`。入住节点的 `time` 取计划到店或入住起始时间，退房取计划离店或当天实际出发（不晚于退房截止），避免把入住起始和退房截止当必须准点到的预约。plan 从关联订单取 `time / latest / until / arrival / leave` 判断窗口，处理已有示例、第一项固定安排、自动起终点和跨夜到达，保留真实冲突。
- N4 由 booking 为同日独立交通出发节点补 `arrivalPlaceId`（下车地点 ID）、`arrivalTime`（当地到站 HH:MM）。`placeId` 保留上车地点，跨夜仍按两天分列。plan 从抵达端接续，避免重复乘车。places 在画后续接驳时同样使用抵达端。N5 的行程预订标签读订单状态。
- N6 由 places 提供 `T.tripPlaceIds()`，返回当前旅行有效地点 ID 数组（收藏、行程、订单及交通两端，去重）。booking 与 money 默认使用此范围并保留表单已选地点。需要额外地点时通过明确的个人库或地点搜索选择，不能静默切到另一旅行。N7 日期选择由 exchange 负责。
