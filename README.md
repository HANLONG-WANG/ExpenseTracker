# 余量 Yohaku

账户列表可直接打开负债扣款与各银行要准备的金额，查看最近对账并返回原流水。办理与历史入口见 [Android 账户说明](android/README.md#账户易用性阶段-8)。

> 日常，也有余地。

工作区已加入[旅行 A 批](docs/plans/travel-batch-a.md)。从生活页进入个人地点库，或在活动内开启旅行。可批量整理地点、分别管理个人与旅行收藏、离线保存和查看原件，沿用活动的预算、预留和记账。[B 批](docs/plans/travel-batch-b.md)新增离线行程、估算、预订与票券、版本对照及外部地图。在站点上添加餐厅、门票或其他预约，取消后可继续原安排。可按整趟、多日、单日、半日或选中站点另存并启用方案。同一站改到另一天仍能切回，独立选区可同时启用。切换或按日恢复前保留分支内的修改，未归属的修改可选保留。恢复旧版或改期后，若切换会覆盖这些修改，会再次请你选择。订金等已付声明可以逐笔关联活动账务。内嵌地图和旅行云端办理仍按[实施计划](docs/plans/travel-implementation-plan.md)分批开发。本次未发布新版安装包。

[旅行 C 批](docs/plans/travel-batch-c.md)在活动内的费用页增加费用计划、分期、合付、预留和按人查看。记账仍走原有账户和小票。可分别看本人实付、本人承担及全团已记录部分。普通和旅行活动的部分退款都能逐笔指定受益人。升级后的历史互请退款可主动核对。订单付款会带入约定的付款人与承担份额。给未具名同行人指定朋友后，尾款扣除原份额，匿名旧款不新增朋友往来。误删或移走普通付款后会重新显示待付，已付声明失去关联时另行核对。合付后修改备注或重开关联页会保留各项目原有份额。错标已付时可在费用详情撤回未核销的声明。

本机支持 JPY、CNY、USD、THB、SGD、IDR、MYR、PHP、VND。工作台按任务协商币种。旧端仅支持前三种，任务含不支持的业务币种时在发送前提示。仓库中的工作台参考代码未部署。

余量是一款本地优先的 Android 记账应用，使用原生 Kotlin / Jetpack Compose 开发。它不只记录钱花到了哪里，还会结合月预算、固定支出、信用卡还款和预计收入，算出这个月还能花多少，以及接下来的资金是否够用。

账本只保存在手机上，不需要注册账号，也没有云同步。界面支持中文和日文，提供三套完全独立的视觉主题，可按账本分别选择。

<table>
  <tr>
    <th>现代生活杂志</th>
    <th>纸质手账</th>
    <th>日常小物</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/theme-magazine.png" width="260" alt="现代生活杂志主题的今天页"></td>
    <td><img src="docs/screenshots/theme-journal.png" width="260" alt="纸质手账主题的今天页"></td>
    <td><img src="docs/screenshots/theme-objects.png" width="260" alt="日常小物主题的今天页"></td>
  </tr>
  <tr>
    <td>松绿与留白，编辑式排版</td>
    <td>纸页与墨蓝，手写批注感</td>
    <td>陶土橙与黄油色，口袋和小票</td>
  </tr>
</table>

三套主题不是换一套配色：版式、字体、插画、按钮、弹层、日期选择和空状态都分别设计。切换主题后，整个应用的观感都会改变。

## 功能

**记账**

- 先选分类、再填金额；金额可以直接输入 `＋−×÷()` 算式；常用分类、记账模板和桌面小组件都能一步开始记账
- 收入、支出、转账、还款、借款、退款（支持全额、部分和分次退款，退款额与到账额可分开填写）
- 多币种：原币、账户币和本位币分开记录，可参考 Frankfurter 汇率；在途资金和手续费单独记录
- 收入和支出合并为一笔转账时保留两端附件和小票。应用内用相机扫描小票，在设备端完成裁边和矫正
- 商户目录与地点：新建今天的支出时会做一次前台定位，自动带出附近的常去商户

**预算与计划**

- 月预算、两级分类预算，可将单笔支出设为不计入预算。首页、预算页和桌面小组件的“还能花”都是预算减已花和待付，有待付金额未定时标“约”
- 固定支出：金额可设为固定、大约或不固定，先从“还能花”里留出来，到期时预览后一键确认，不确认不会记账
- 活动（旅行、搬家等）：可跨月记录，有独立预算，支持同行朋友分摊和请客，朋友可以中途移出
- 逐日资金预测按同日合计扣款、当日入账前的余额计算缺口。首页的待办先列未保存的草稿和待核对账期，再列资金缺口、付款变更期限、预算风险和账户里对不上的资料，默认显示三条，可在首页展开全部。重要事项同时检查账户数据是否自相矛盾（余额为负、明细里有而账本没记、期初计划多于账户期初、账上已还清而计划或合同仍有剩余、记录早于期初日），点开直达处理的地方；没有问题就不显示。资金缺口按币种优先列出最早和最大缺口，展开后可查看其余账户。估值标 ≈

**账户与金融**

- 现金、银行、交通 IC、信用卡、贷款账户
- 信用卡账单、一次付、分期、リボ（循环还款）、额度及共享额度；规则由用户填写，不内置任何机构的预设
- 循环贷款可在记录到账时建立共同月还计划。余额分档、比例、取整与还款日按账户资料设置；只知道最低还款额时，预计总额和未知本息分别显示。
- 还款按扣款银行、日期和币种分组。可跨扣款日、按计划选择多期还款，自动合计本金、利息、平台费用和实收，支持手动核对与提前结清减免。补记循环还款结清时，按还款生效日的剩余本金计算。知道实扣和金额构成时可一次保存；没查清的差额留在原付款，之后可补齐。
- 下次扣款从今天起计算。逾期账单保留约定日。核对扣款时分列官方明细确定额、账本本期合计和本次建议，账单变化后可复核草稿，已记扣款可直接查看。信用卡建账前的消费可标记已含在期初，也可在同一页校正账单和计划本金。若账户期初已核实，可以保持原值，预览里会列出还未排期的本金。
- 信用卡可设置录入默认方式，保存账期规则时一起核对历史补排及重算。未排期本金可按原因处理，或等到下个结账日。
- 账户余额可以和同日的官方明细逐笔对照。有据时指出首个差异行，缺页或顺序不清时显示待核区间。账户与余额风险卡同时提示未解释的差额，预测继续按账面滚动。
- 银行、信用卡和贷款共用截图转换入口。提交后留在发起页，可查看任务状态。单一账期的流水任务可直接在账期卡领取；跨期或仅指定账户的任务列在账户下。领取预览显示官方明细的范围和笔数。可只导入、导入并核对，或为所选账期勾选「导入，这就是本期全部」，处理待核项目后确认整期清单。银行与信用卡只提醒已封账且未完成的账期，云端任务阶段另附在本地状态之后，可跳过单期或按户关闭提醒。逐笔核对时预勾已对上官方明细的记录，可调整勾选、编辑或补记，回到原账期确认清单。核对结果区分手工确认、与导入明细核对及无交易。记账、还款或批次补记影响已确认区间时，预览会列出账户和日期。核对历史可预览并撤回单份确认、重新核实或恢复跳过的账期。已关闭的首页提醒也可从账期页重新开启。云端办理可在本次已上传的记录范围内提议银行或信用卡区间无交易。手机核对官方明细及分录，并由用户勾选确认；同起日替换也须覆盖原区间，可从办理历史整批撤销。核对页顶部是进度，下面一次展开一项（如 2 / 8，可跳过），处理后自动到下一项。候选按金额、日期和商户名称相似度排序，已关联的行有更像的记录时会提示改连。完全一致的行和建账前的行可以一次确认，确认前逐条列出并可剔除，识别错误的行可以忽略，之后都能逐行撤回。补记时参考已核对的同类流水推荐商户和分类。相近日期、同金额的固定支出只作推荐，选中后才会随补记标为已付。也可以更正付款方式或消费归期，确认前核对两期应付与付款银行余款。银行入账行可直接补借入。

**分析**

- 打开就能看到趋势、分类和商户占比，另有活动、同期对比；模块可自选和拖动排序
- 全部流水支持列表和日历两种视图，可搜索商户、备注、金额和小票商品名

**数据**

- 每本账本相互独立，可归档、回收和恢复
- 手动完整备份和恢复（`.yohaku` 文件），可从其他记账软件按四步向导导入 CSV，并可撤销整批
- 云端：由用户主动发起，把小票或银行资料交给自己部署的网站处理，返回的结果必须在本机预览并确认后才会写入账本

## 截图

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/entry.png" width="250" alt="记一笔：先选分类"><br>记一笔：先选分类</td>
    <td align="center"><img src="docs/screenshots/recent.png" width="250" alt="今天页：固定支出预留与最近几笔"><br>固定支出预留与最近几笔</td>
    <td align="center"><img src="docs/screenshots/analysis.png" width="250" alt="分析：分类"><br>分析：按分类</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/activity.png" width="250" alt="生活：活动"><br>生活：活动与活动预算</td>
    <td align="center"><img src="docs/screenshots/accounts.png" width="250" alt="账户：持有资金与信用卡"><br>账户：资金与欠款</td>
    <td align="center"><img src="docs/screenshots/japanese.png" width="250" alt="日文界面"><br>日文界面</td>
  </tr>
</table>

截图使用虚构的演示账本，在 1080×2340、density 450 的 Android 模拟器上拍摄（对应 Galaxy S24 Ultra 的默认分辨率）。

## 安装

需要 Android 10 及以上版本。已构建的安装包在 [`android/artifacts/`](android/artifacts/)：

| 安装包 | 包名 | 说明 |
| --- | --- | --- |
| [yohaku-release-1.2.0.apk](android/artifacts/yohaku-release-1.2.0.apk) | `com.yohaku.expensetracker` | 正式版，固定签名 |
| [yohaku-dev-1.2.0.apk](android/artifacts/yohaku-dev-1.2.0.apk) | `com.yohaku.expensetracker.dev` | 开发版，可与正式版同时安装；图标为橙底并带 DEV 斜标 |

```sh
adb install -r android/artifacts/yohaku-release-1.2.0.apk
```

两个包互不共享数据。卸载或清除存储会删除账本，请先在 设置 → 数据 → 备份 中导出备份。签名、升级和校验方法见 [android/RELEASE.md](android/RELEASE.md)。

## 从源码构建

环境要求：JDK 17、Android SDK（compileSdk 37），SDK 路径写在 `android/local.properties` 或 `ANDROID_HOME` 中。

```sh
cd android
./gradlew :app:assembleDebug --max-workers=2
./gradlew :app:testDebugUnitTest --max-workers=2
```

常规构建和测试请串行执行。按 [AGENTS.md](AGENTS.md#版本管理) 同时交付 Debug 和 Release APK 时，两种构建使用独立的工作目录并行运行。正式包需要外部签名密钥，配置方法见 [RELEASE.md](android/RELEASE.md)。仪器测试分层、截图验证和自定义参数见 [android/README.md](android/README.md#构建与验证)。

技术栈：Kotlin 2.3、Jetpack Compose（Material 3）、Room、DataStore、WorkManager、kotlinx.serialization、CameraX、ONNX Runtime + OpenCV（小票扫描）、MapLibre（地图选点）。

## 仓库结构

```text
android/            Android 应用源码（Gradle 工程）
  app/              应用模块：data / domain / ui / platform / receipt（小票扫描）
  artifacts/        已发布的 APK 与 SHA-256
  tools/            设计稿对照截图、字体处理与本地模拟服务脚本
design/             三套主题的 HTML 高保真设计稿与字体
docs/               产品规格、实现规格、开发计划与文件协议
  formats/          云端交接 JSON 格式（schema 与示例）
  plans/            各阶段开发计划与验收记录
  screenshots/      本 README 使用的截图
```

## 文档

| 文档 | 内容 |
| --- | --- |
| [android/README.md](android/README.md) | 应用实现说明、各功能的变更记录、测试方法 |
| [android/RELEASE.md](android/RELEASE.md) | 签名、安装与升级 |
| [docs/product-design.md](docs/product-design.md) | 产品与设计规格 |
| [旅行计划功能规格](docs/travel-plan.md) | 旅行活动、行程地图、预订与费用、外部资料云端办理及 `.yohaku-trip` 本机导入（[第五阶段实施中](docs/plans/travel-implementation-plan.md#progress)） |
| [旅行计划技术可行性报告](docs/travel-feasibility.md) | 20 个模块的技术判断、日本交通数据来源、免费额度限制和待验证事项 |
| [旅行架构与数据设计](docs/travel-architecture.md) | 第二阶段设计稿、[独立审查](docs/travel-architecture-review.md)及[逐项修订记录](docs/travel-architecture-revisions.md) |
| [旅行交互设计稿](design/travel/index.html) | 三套主题、中日文、71 个页面，已通过[第三阶段交互设计验收](design/travel/README.md)，Android 还需按批验收 |
| [旅行计划开发实施计划](docs/plans/travel-implementation-plan.md) | 已按[首审](docs/plans/travel-implementation-review.md)与[复审](docs/plans/travel-implementation-recheck.md)修订。7 批开发任务、17 条操作路径与 6 项架构补充验收，API 用量由手机统计。[开发与验收进度](docs/plans/travel-implementation-plan.md#progress) |
| [docs/implementation-spec.md](docs/implementation-spec.md) | 实现规格（数据模型、统计口径、备份格式等） |
| [docs/formats/README.md](docs/formats/README.md) | 流水、小票和云端办理的文件协议 |
| [design/README.md](design/README.md) | 设计稿入口与本地预览方法 |
| [docs/haptics.md](docs/haptics.md) | 三套主题的触感设计 |
| [docs/plans/](docs/plans/) | 开发计划与各阶段记录 |
| [docs/plans/ui-audit-2026-12-23/](docs/plans/ui-audit-2026-12-23/README.md) | UI 审查与真实账本核对问题的整改总报告 |

## 许可

本项目为非商业个人项目。小票扫描所用模型和第三方库的许可与来源，见 [android/README.md](android/README.md#第三方许可与模型来源)。

方案预览先列会改变什么，再列需要确认的事项，步骤逐条展开，拒绝和执行固定在底部。流水方案按来源批次列出事实，点明细行或对应来源页可以回查，去掉一条会同时排除依赖它的步骤。手机重新试算本期、下期和付款银行的前后金额，用户确认该批后才能执行。历史可查看保留步骤并整批撤销，不能撤销的步骤会在执行前列出，原始批次继续可查。

### 本期扣款信息（Room 49）

账单详情与流水核对页可按债务账户、原账期、币种核对本地组成和平台合计，分别显示「合计相符」「明细已核」。已核实时点、口径和覆盖范围的确定额直接用作本期要准备的金额，不在这笔里的待付另计。还款后剩余只扣尚未反映的有据实付。扣款日和银行修订保留原账期与版本，银行实际分录保留发生日。

从整期账单、首页待付款、过期扣款和银行流水都可核实一笔实际还款。部分归属先抵对应的要准备金额，补齐金额构成后在原付款上确认已还本金。

额度可记录带日期的平台可用额，按观察主动采纳新基准，逐笔核实基准日前的补记。云端方案可按步骤对照输入、引用与原文。
