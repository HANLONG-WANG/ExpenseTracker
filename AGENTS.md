# 开发时注意事项

三套主题应该拥有完全独立的设计方案，且需要保持单主题内的UI一致性。所有页面，菜单，选项，弹出页面等一切用户可以看到的地方都应该拥有只属于这个主题的元素，且这三套主题需要差异化，让用户切换主题之后有眼前一亮感觉。

任务完成后请检查各种文档和README。如果有因为本次做出的修改而导致过时的信息，请更新它们。

对UI做出修改后，请进行视觉验证。

除下文明确要求并行编译 Debug 和 Release APK 的情况外，Gradle 任务一律串行执行，避免内存耗尽导致死机。

对任何功能做出修改后，请检查云端工作台（云端办理）相关内容，并做出所需的任何连带改动。

## 版本管理

- 每次构建供实际安装使用的新版 APK，必须递增 `versionCode`。
- `versionName` 根据功能变化和修复内容递增。
- 当用户要求「编译 APK」时，使用当前工作区的最新代码，按上述规则确定版本号，并将生成的 APK 保存到 `~/下载/`。如果用户明确指定 Debug 或 Release，只编译指定类型。未指定时，**并行编译 Debug 和 Release**，两个包使用同一组 `versionCode` 和 `versionName`，文件名注明构建类型和版本号。

## 测试

本机启动 Android 模拟器时使用 `-gpu host`。自动选择或软件渲染可能在启动时触发 SIGSEGV。可先运行 `/home/hubery-fedora/Tools/Android/Sdk/emulator/emulator -avd ExpenseTracker_API_36 -gpu host -no-audio -no-window`，再连接已启动的模拟器。

日常改动只跑单元测试，以及默认参数的仪器测试中与改动相关的数据/逻辑和流程部分。UI 改动用 `looks=all` + `visual=true` 跑相关测试并查看截图。完整外观矩阵、系统和性能专项只在发版前或大改后按前提条件运行。所有 Gradle 测试任务仍须串行执行。

## 布局基准设备

用户手机为三星 Galaxy S24 Ultra（默认 FHD+ 1080×2340、density 450，约 384×832dp）。验证页面布局、判断拥挤/留白时以它为准：模拟器临时设为 `adb shell wm size 1080x2340 && adb shell wm density 450`，看完恢复 [android/README.md](android/README.md) 记载的原尺寸。原稿几何对照断言仍只在 390dp 标准配置下生效，320dp/fontScale 1.3 窄屏矩阵照旧。
