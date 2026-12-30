# 开发版 1.4.0 与正式版 1.3.1 签名与安装

正式包：`~/下载/yohaku-release-1.3.1-code15.apk`，包名`com.yohaku.expensetracker`，versionCode 15。开发包：`~/下载/yohaku-debug-1.4.0-code17.apk`，包名`com.yohaku.expensetracker.dev`，versionCode 17。两者Android 10+，Room v63。两个包仅保存在本机下载目录，复制后核对 SHA-256。

开发包可直接覆盖阶段A–D开发包，保留资料。正式包使用独立包名与固定正式证书，与开发包并存；安装正式包不会自动搬入开发包账本。不要以卸载开发包作为升级步骤。当前源码提供用户手动的本地完整备份/恢复（整份替换、不加密、不自动备份），无云同步且系统云备份仍关闭；卸载或清除存储会删除该包的账本与内部附件，请先自行导出备份。此功能不追溯加入下列历史发布 APK。

```sh
adb -s <serial> install -r ~/下载/yohaku-debug-1.4.0-code17.apk
adb -s <serial> install -r ~/下载/yohaku-release-1.3.1-code15.apk
sha256sum ~/下载/yohaku-debug-1.4.0-code17.apk ~/下载/yohaku-release-1.3.1-code15.apk
```

手机也可用文件管理器打开APK，按系统提示允许该来源安装。覆盖升级始终保持同包名/同证书、递增versionCode；签名不同的包不能覆盖安装。

## 1.4.0 开发版构建范围

本次仅构建 Debug。包含旅行底图、地点搜索、路线和矩阵月度统计，以及工作台第 9 版的旅行办理兼容修复。未重新构建正式包。

## 1.3.1 构建范围

本机 1.3.1 启用旅行普通 Google 底图。1.3.0/code10 仍使用示意图。版本码 11–14 用于独立核验。该版未配置 Places 和 Routes，旅行云端办理尚未完成线上联调，公开托管未接入。安装前建议先导出完整备份。

## 已执行的安装验证

以下为 0.5.0 发布时的记录。专用API36模拟器实际验证：开发阶段D 0.4.0/code4、Room25→开发0.5.0/code5、Room28；同一正式证书的本轮RC 0.5.0-rc1/code4→最终0.5.0/code5。两者均保留非空账本、原事件ID、500JPY消费/9500余额及原字节附件。正式RC使用本轮E代码，不是历史正式发行。原开发资料已恢复。

最终正式APK还在卸载仅本轮新建的正式验证包后重新全新安装，真实MainActivity从空白开始，账本/账户/分类/记录/分录/附件表均0。300个常规方法和两条窄屏真实IME方法最终通过；51项JVM通过，Debug/Release Lint零错误（66/64警告）。全部结论仅限专用模拟器，具体原始失败与复验见[验收记录](../docs/phase-e-acceptance.md)。

## 正式密钥

正式证书SHA-256：`6abfd3e8d796fa37d3cb05c4fa58d6d220e212c1923bc197404ee3df08ef1b0b`。APK完整性哈希见各`.sha256`文件；证书指纹识别后续升级身份，与每次构建都会变化的APK哈希不同。

本次正式密钥在构建机`~/.local/share/yohaku/signing/`，目录700、文件600：`release.p12`（PKCS12，RSA3072，alias `yohaku-release`）与`store-password`。构建读取外部文件，不在仓库保存密码或私钥；换机器可用`YOHAKU_SIGNING_DIR`指定同一套密钥所在目录。不要重新生成替代旧密钥，否则无法升级已安装的正式包。请将这两个文件一起保存到受控且加密的持久备份；本次没有将密钥上传至外部服务。

```sh
./gradlew --max-workers=2 :app:assembleDebug
./gradlew --max-workers=2 :app:assembleRelease
```

无正式密钥仍可构建Debug；Release签名校验会失败，不会把未签名包当作正式交付。工作区默认版本1.5.0/code21（开发验证，历史交付包见上文）；后续版本可传`-PyohakuVersionCode=<递增整数> -PyohakuVersionName=<版本>`。0.5.0 APK 证书指纹、哈希及该版本安装/升级结论见[阶段E验收](../docs/phase-e-acceptance.md)。

## Google 地图构建配置

默认目录为 `~/.local/share/yohaku/maps/`，可用 `YOHAKU_MAPS_DIR` 指定仓库外的绝对目录。建议目录权限 700、文件权限 600。目录实际位置也必须在仓库外，配置文件须为普通文件，不接受文件符号链接。

| 构建 | 文件 | 限制使用的包名 | 兼容环境变量前缀 |
| --- | --- | --- | --- |
| Debug | `yohaku-maps-debug.properties` | `com.yohaku.expensetracker.dev` | `YOHAKU_DEBUG_` |
| Release | `yohaku-maps-release.properties` | `com.yohaku.expensetracker` | `YOHAKU_RELEASE_` |

各构建独立读取对应文件。只有该文件不存在时才读同一行前缀的环境变量，例如 `YOHAKU_DEBUG_MAPS_KEY`。文件存在时缺项留空，不从环境变量补齐。以下配置保持所有 Google 渠道关闭。

```properties
MAPS_KEY=
MAPS_VERIFIED=false
PLACES=
ROUTES=
```

`MAPS_VERIFIED` 只接受空值、小写 `true` 或 `false`，不要加尾空格。仅当同一来源的 `MAPS_KEY` 非空且 `MAPS_VERIFIED=true` 时，构建才将密钥写入 Manifest 并开启 `TRAVEL_MAPS`。Gradle 配置阶段会检查两个变体，Release 配置格式有误也会阻止 Debug 构建。

先只核验普通底图，不使用地图 ID 或街景。

1. 在控制台核实结算与收费项隔离。底图密钥的 API 限制仅选 Maps SDK for Android。可按变体分开，也可按本次个人使用配置，让一把底图密钥仅允许上表两组包名和对应的 SHA-1。共用时须分别填入两份文件，轮换或停用会同时影响两个版本。
2. 用 `YOHAKU_MAPS_DIR` 指向单独的仓库外临时目录。先仅在 Debug 文件填入其密钥并设 `MAPS_VERIFIED=true`，另一份文件保持上面的关闭配置。核验包仅供本人使用。先确认正确身份能加载底图，再分别确认包名错误、签名错误时服务拒绝加载。只改变测试包身份，不能为测试放宽密钥限制。
3. Debug 通过后，使用 Release 配置和正式签名验证。共用密钥时同时核对两组正确身份、未授权包名以及正确包名搭配错误证书的拒绝结果。核验通过后才在各自的常用配置中启用。未通过的保持关闭。核验结束后移除临时配置并取消目录覆盖。

应用不提供运行时配置，修改后须重新构建。1.3.1/code15 未包含 Places。版本码 16 用于隔离的 Places 联网核验，17 用于 1.4.0 开发版。每次构建供实际安装的新版 APK（含核验包）都须按[版本管理规则](../AGENTS.md#版本管理)递增 `versionCode`。

接入 Places API (New) 时，在对应变体的 `PLACES` 填入独立的 Android 密钥，仅允许 Places API (New) 和获准的包名、SHA-1 组合。分别核验正确身份可用、错误身份被拒绝。禁止复用底图密钥或填入服务端、无限制密钥。留空时不请求 Places，无应用内输入。无需设置供应商日限或填写 `LIMITS`。本机按月估算各 SKU 的免费余量，超额只提醒，可能产生费用。多个安装或项目共用结算账号时须另外核对累计量。

接入 Routes API 时，在对应变体的 `ROUTES` 填入仅允许 Routes API 和获准包名、SHA-1 的独立密钥。该项同时启用路线与矩阵，留空时两者关闭。构建会拒绝同一变体内与底图或 Places 复用密钥。旧 `LIMITS` 已忽略。分别核对路线与矩阵的移动应用身份限制及费用。按[各自计费档](../docs/plans/travel-batch-d.md#构建与核对)估算本机月度用量，超额仍可请求，可能收费。已有 1.3.1/code15 安装包不含本次接入。

密钥可从生成清单、构建产物和 APK 中提取。配置文件、含密钥的日志、构建产物及安装包均不得上传到 GitHub，包括 Releases 和 Actions 制品。

## 用户手机精简检查（尚未执行）

- [ ] 先安装开发包覆盖原开发版本，确认原账本、余额、附件仍在；独立安装正式包应从空白设置开始。
- [ ] 在正式包创建自己的账本、账户和分类，保存一笔消费；关闭网络后编辑、退款、查看预算/历史，重启后核对原记录及附件。
- [ ] 依次切换三主题和中日文，检查常用页面、菜单、键盘及大字。手机字体和厂商系统可能与专用模拟器有差异。
- [ ] 主动保存开启提醒，拒绝权限仍能记账；允许后检查真实通知金额、点击账本和目标月份。非精确提醒受厂商省电策略限制。
- [ ] 主动开启前台定位，拒绝或关闭系统位置仍能手填。允许后核对自己的保存地点；低精度或多个候选应手动选择。
- [ ] 选择真实图片/音频/附件并打开；回收一笔测试记录后恢复，确认原ID对应资料与内部文件保留。永久清空不可撤销。

用户已明确选择本轮交付APK，实机项保持未验。目前仅专用API36模拟器验证。上述清单没有勾选，不以模拟器结果替代手机实际检查。
