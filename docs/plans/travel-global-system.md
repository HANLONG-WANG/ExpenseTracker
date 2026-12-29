# 旅行全局系统验收

2026-12-29 · `cd73f76f` · 对照 [G 独立审查转交项](travel-batch-g-review.md#global)、[E 系统边界](travel-implementation-plan.md#e-system) 和 [T18](travel-implementation-plan.md#acceptance)。证据目录 `/tmp/travel-system.BdBeBogd/`。只使用专用模拟器 ExpenseTracker_API_36、隔离包 `com.yohaku.expensetracker.travelgsys29` 和合成资料。离线构建使用独立源码副本，Debug 后缀和应用标签 G29 用于与已有安装区分。系统交互走本次 T3 绑定，测试 runner 负责合成夹具、读回与业务核对。

**后续核验**　下文记录原基线。初测未列出的本机日历已在 [E 批回修](travel-batch-e.md#全局回修--m1-与本机日历入口)修复并通过提供方与界面验证。[桌面组件补验](travel-batch-e.md#t13-补验--结束活动后桌面组件自动撤下内容)确认结束活动后自动切换到另一趟旅行，全部结束后清空，点击返回生活页。

## 权限和本机日历

- `seed.txt` 记录初始权限均未授予。点「附近 → 我的位置」，拒绝定位后有「未获定位，可选其他中心」。继续选小樽運河、500 m，筛选有两条本地结果。设备工具授予定位后再点「我的位置」，中心切到模拟器坐标，精度 ±5 m，500 m 内本地结果 0 条。两次 Google Maps 均显示服务暂停。`loc-after.png`、`loc-center.png`、`loc-granted.png`。
- 实际系统提示中拒绝通知和日历，原应用可继续查看计划，重新请求可授予。`notice-denied.png`、`calendar-denied.png`、`calendar.txt`。读写日历、通知及精确和粗略位置在系统中均返回 GRANTED。
- **E · 选择入口未通过。** 授予读写权限，创建 LOCAL 日历，拥有者权限，visible=1，sync_events=0。旅行总览 → 更多操作 → 旅行设置 → 系统日历，显示「没有可写日历」。[查询](../../android/app/src/main/java/com/yohaku/expensetracker/platform/TripCalendar.kt#L30)限定 sync_events=1，[选择页](../../android/app/src/main/java/com/yohaku/expensetracker/ui/features/travel/PreparationUi.kt#L296)使用该列表，此类日历无从选择，不能在界面预览或同步。两次创建均复现，见 `calendar-missing.png`、`calendar.txt` 的 shown=false、`createcal.txt` 的 selectable=false。交 E 原作者核对禁同步本机日历的可选条件。未启用同步或接入实际账号。
- **提供方直验。** 使用该 ID 调用生产 TripCalendar 和 AndroidCalendars，写入合成航班，起止时区东京和曼谷、提前 15 分。二次预览 SAME、共 1 条。改为 25 分仍同一 ID。独立 ContentResolver 写入外改标题后为 CONFLICT，默认提交被拒。换空的绑定记录后以原标记查到同 ID，MATCH 后仍 1 条。删除该 LOCAL 日历返回 1。此项验证真实 CalendarProvider 与重匹配逻辑。

- **整库恢复实测。** 另建同条件 LOCAL 日历，通过生产仓储新增已确认餐饮预约，以该订单事件键绑定系统事件 2，写入标题「预约」。通过 BackupService 导出 schema 62，到隔离应用「设置 → 备份」选择 G29-restore.yohaku，核对仅有 G29 合成账本，确认替换全部数据。主进程 5805 → 恢复进程 6426 → 新主进程 6467。代次 initial → c38a9210…，同一旅行和事件键在新代次绑定数为 0，日历仍有 1 条。首次预览 MATCH 候选仅 2，确认匹配后 SAME、仍 1 条。见 `createcal.txt`、`restore-confirm.png`、`restorelog`、`restore-after.png`、`postcal.txt`。备份选择与替换走界面，日历选择受上项阻断，写入与匹配经生产接口指定测试日历。

## 真实桌面组件

系统 Launcher 确认添加 3×3，AppWidgetManager 返回组件 ID 2。保留同一组件，分别用账本外观入口的仓储方法切换杂志、手账、小物，核对旅行名、D1、下一站、19:00、票据与记账。三套截图见 `launcher-a.png`、`launcher-b.png`、`launcher-c.png`。小物测试进程 20517 退出后从桌面点名称，系统在 13:02:29 新建进程 20600，进入 G29 小樽散步总览，D1 为 12 月 29 日。见 `pid.txt`、`widget-target.png`。未调用合成 Intent 代替点击。

## 时区、真实投递与重启

- 东京 12 月 29 日新建固定时间 13:13:42 的待办，提前 10 分钟提醒。改系统时区至洛杉矶后系统日期退至 28 日，旅行仍按东京显示 29 日 D1。应用进程 20821 收到 TIMEZONE_CHANGED。证据 `arm.txt`、`time-change`、`time-broadcast.txt`、`los-angeles.png`。
- 系统事件 `noticelog` 记录 13:04:19 一次入队，比目标触发时间晚约 37 秒，非精确闹钟。原屏幕锁 None，临时使用无密码 Swipe。锁定亮屏仅见旅行提醒、待办类型、时间、时区，未见合成预订号 AB-901 或票码 445566。还原自动时区、解锁并点击通知，进入原待办编辑页，名称与时间一致。重建两次后已送标识保留，该待办不在调度集合。见 `lock-post2.png`、`shade.png`、`alert-actual.png`、`again.txt`、`lock-reset.png`。未测密码锁。
- 第二条待办预定 13:08:07 触发。经系统电源菜单 Restart，13:07:40 系统启动，13:07:44 组件广播拉起隔离应用进程 1936，13:07:46 同进程记录 BOOT_COMPLETED 重建，未手动触发广播。见 `arm2.txt`、`power.png`、`restart1`。
- 重启后 13:08:22 入队一次，较目标晚约 15 秒。`restart2` 记录重建及投递同属进程 1936，通知标识与重启前待调度项一致。系统启动计数 21 → 22，东京 29 日，活动通知 1 条，仅第二条，首条未重发。两条均有已送标识，组件仍为 ID 2。见 `drafts.txt`。上述两次实测可确认唤醒及去重，未承诺秒级准点。

## 系统分享、文件选择与离线办理

1. 系统 Files 长按合成截图 G29-platform.png → Share → G29 旅行验收 → G29 小樽散步 → 交给云端提取 → 一段交通。指定 D2 小樽駅 → 札幌駅。追加文件唤起系统选择器，选两页 G29-legs.pdf，保留绿色去程 P1，关闭红色返程 P2。见 `share.png`、`import2.png`、`incoming-route.png`、`picker.png`、`exclude.png`。
2. 确认发送范围显示未连接工作台，日期和站点正确。仅见截图和绿色去程。未勾外发授权，仅点「仅暂存到本机」。见 `preview-end.png`、`preview-pages.png`、`drafts.txt`。
3. 进程内 TripCloudTest.Desk 替身承接该草稿，走生产 prepareTravel、transferPending。实际接收 4 件协议资料和 2 张 PNG，760×520、28,717 字节与 3200×3200、65,062 字节，后者中心为绿色，无红页或整份 PDF。替身给出快速 33 分 980 日元、普通 50 分 750 日元，指定普通，通过 editTravel 补手稲 14:40–14:47。确认前活动移动仍 65 分，确认后仅一条活动移动 50 分，费用合计 750 日元，订单 0。见 `receive.txt`。实测范围为系统入口、应用预览与暂存、离线传输至确认逻辑。未进行真实外发、在线识图或在线回件，换乘修订通过仓储执行。

## 显示边界与清理

- **整机基准未验。** 绑定工具 `settings` 不提供分辨率或密度设置，见 `display-help`。未绕过工具修改显示。沿用原整机 1170×2532、480 dpi、字号 1.0，仪器参数 `looks=all visual=true`，三套外观另逐个实际切换实看。总览旅行标题、日期、地图、下一站、到达与底部导航均可见，见 `magazine-core.png`、`journal-core.png`、`widget-target.png` 和 `core.jpg`。此前 [G 的 384dp 窗口检查](travel-batch-g.md)仅供对照。整机 1080×2340、450 dpi、真机、读屏及跨设备同步均不据此签收。
- 探针 `GlobalSystemTest.kt` 和隔离构建配置 `isolated.gradle.kts` 保留在证据目录。两次 LOCAL 测试日历先后删除各返回 1，第二次复用了日历 ID 1，删除前复核名称、LOCAL 与禁同步。备份、PDF、PNG 按创建 URI 删除各返回 1，见 `calendar.txt`、`clearcal.txt`、`remove.txt`。锁屏 None、Asia/Tokyo 自动时区、显示和字号均已复原或保持原值，见 `lock-before.png`、`lock-reset.png`、`time-reset`、`seed.txt`、`remove.txt`。
- 隔离应用与测试包卸载均成功，见 `uninstall`。设备工具 `apps --all` 返回的 20 项清单 `before` 和 `after` 字节一致，仅覆盖工具列出的应用。自启使用 `-gpu host -no-snapshot-save`，模拟器退出码 0，设备列表已关机且面板为空。隔离工程副本已删，Gradle 串行结束。没有真实工作台、计费、外发、账号同步或部署。Android、Gradle、设备及工作台独占已释放。
