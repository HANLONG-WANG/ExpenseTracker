# 议题二：拟写完整开发计划

## 背景

用户已批准 `final-plan.md`（最终方案定稿），并要求据此拟写**完整的开发计划**。开发计划由三位参与者撰写、互相评审、讨论和修改；主持人只组织流程，不发表意见。开发计划完成后交用户确认和批准，批准前不得开始实施。

## 依据（优先级从高到低）

1. `user-answers.md`：用户对 U-1～U-8 的回答。
2. `final-plan.md`：用户已批准的最终方案。
3. 仓库根目录 `AGENTS.md`、`~/.claude/CLAUDE.md` 未必可读，下列“项目约束”已摘录其中与开发计划相关的部分。
4. 现有代码与文档（`android/`、`docs/`，尤其 `docs/plans/` 下以往的开发计划可作格式参考，如 `financial-account-ui-plan.md`、`Merchant-Upgrade.md`）。

## 尚未决定的事项

`final-plan.md` 中下列事项用户尚未作答或仍有分歧：U-9、U-11、D-13b、D-16、D-17。开发计划不得把它们当作已决定；须在计划中列为**决策点**，写清各选项分别会如何改变哪个阶段的范围、顺序或工作量，以及最晚需要在哪个阶段开始前决定。

## 项目约束（来自用户的项目说明与过往实践，均为事实陈述）

- 三套主题须各自拥有完全独立的设计方案并保持主题内一致；所有用户可见的页面、菜单、弹出层都要有属于该主题的元素。
- 所有用户可见文案需中文与日文（`values` / `values-ja`）。
- 任务完成后检查各种文档和 README，更新因本次修改而过时的内容。
- 对任何功能做出修改后，检查云端工作台（云端办理）相关内容并做出连带改动（命令、适配器、能力清单、导出、协议文档、schema、交接包 `docs/mcp-implementation-handoff-package/` 与 `docs/android-cloud-handoff-package/` 等）。
- 测试：日常改动只跑单元测试，以及默认参数的仪器测试中与改动相关的数据/逻辑和流程部分；UI 改动用 `looks=all` + `visual=true` 跑相关测试并查看截图；完整外观矩阵、系统和性能专项只在发版前或大改后运行。不要包含过多且不合理的测试，不为几乎不可能遇到的边界写测试。
- Gradle 任务不得并行（会内存爆满死机），建议 `--max-workers=2`；跑重型 Gradle 时不要同时开模拟器。
- 布局基准设备：Galaxy S24 Ultra（1080×2340、density 450，约 384×832dp）；视觉验证时模拟器临时设为该尺寸，看完恢复 `android/README.md` 记载的原尺寸。
- 数据库当前版本 `DATABASE_VERSION=42`（`android/app/src/main/java/com/yohaku/expensetracker/data/db/YohakuDatabase.kt:147`），`exportSchema=true`；新增表或列需迁移、`DatabaseUpgradeTest` 与备份往返（`BackupRoundTripTest`）。
- 可用的实施者：本机有 Codex CLI（可交给它实施、诊断、复核）。已知事实：Codex 沙箱中 `~/.gradle` 只读，Codex 无法运行 Gradle，编译和测试需由 Claude 主会话执行。过往做法是“按阶段交 Codex 实施（每阶段新会话）、Claude 复核 diff/测试/截图、通过后进入下一阶段”。是否沿用、如何分工，由计划提出。
- 修改完整性：每次修改后代码库应处于一致、可工作的状态，调用方、接口、测试、配置、文档、注释同步更新，不留半成品。不要过度防御性编程，不要只消除表面现象而不解决根因。
- git commit 不加 Co-Authored-By 行。

## 讨论规则

1. 只读代码，只写主持人指定给你的那一个输出文件；不改其他文件，不 commit，不运行 Gradle 或模拟器。
2. 计划中的代码位置须实际核对（引用 `路径:行号`），不要凭 `final-plan.md` 的引用照抄而不核实。
3. 用中文写作。
