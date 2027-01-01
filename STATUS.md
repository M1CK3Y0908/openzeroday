# 批次状态

> 状态只允许：`TODO`、`IN_PROGRESS`、`BLOCKED`、`DONE`。
> `DONE` 表示该批次的退出条件已经满足，且结果已经提交并推送；不是“聊完了”或“写了个计划”。

| 批次 | 名称 | 状态 | 前置 | 报告 | 备注 |
| --- | --- | --- | --- | --- | --- |
| B00 | 仓库、规则与提示词 | `DONE` | 无 | [reports/B00-bootstrap.md](reports/B00-bootstrap.md) | 初始化提交 |
| B01 | 取证与基线 | `DONE` | 用户提供构建产物 | [reports/B01-intake.md](reports/B01-intake.md) | 参考对象已哈希固定并做静态识别；隔离运行基线 `BLOCKED`（无可用隔离 VM/沙箱 + 依赖闭包不全），见 [docs/baseline.md](docs/baseline.md) |
| B02 | 静态侦察与解剖 | `DONE` | B01 `DONE` | [reports/B02-static-recon.md](reports/B02-static-recon.md) | 16 个模块、50 条功能目录（全 `INVENTORY`/`UNKNOWN`）、协议/数据/依赖/未知项；字符串未全解、模块名未知 |
| B03 | 等价性测试基座 | `IN_PROGRESS` | B02 `DONE` | [reports/B03-parity-harness.md](reports/B03-parity-harness.md) | 已实现 `parity/reference_driver.py`（自动启动快照/OCR/自动点 `Back to title screen`/world-flow）。3 次 startup/recovery + 3 次 world-flow 均 `OBSERVED`（EV-B03-018）；**12 条 P0 已采黄金→`UNTESTED`，3 条仍 `BLOCKED`**；0 PASS，G3 未满足 |
| B04 | 可构建内核与壳层 | `BLOCKED` | B03 `DONE`（未达成；用户指令提前启动） | [reports/B04-core-runtime.md](reports/B04-core-runtime.md) | **2027-01-01 用户指示“不要自己重写游戏 而是反混淆jar”：自研 Swing 壳层路线暂停**（历史提交 be202ae/6a1f839/03bdd37 保留）；G4 未满足；候选驱动实验只在本地 git stash（未提交、未推送）。改为 D01 |
| B05 | P0 核心功能切片 | `TODO` | B04 `DONE` | — | 按功能目录逐条闭环 |
| B06 | 外部依赖等价 | `TODO` | B05 `DONE` | — | 已下线的一方可本地模拟；在线第三方按合规方式接入；自动更新/遥测处理 |
| B07 | 其余功能补齐 | `TODO` | B06 `DONE` | — | P1/P2、导入导出、插件、快捷键、本地化等 |
| B08 | 加固与兼容性 | `TODO` | B05/B06/B07 `DONE` | — | 边界、性能、离线、安全审查 |
| B09 | 发布与最终验收 | `TODO` | B08 `DONE` | — | 干净机器复现、最终报告、打标签 |
| D01 | 原 JAR 反混淆与反编译（用户 2027-01-01 指令，B00–B09 计划外的新轨道） | `IN_PROGRESS` | 用户指令；参考 JAR 已哈希固定 | [reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) | 二轮：ASM 去调试属性后重反编译 → `work/deobf/vine_clean/`（3,975 `.java`/95.9MB）；机械修复后 **语法错误 0**，语义错误（**改 unsynth jar 后真值**）25,425→…→10,846→**18,517**（synthetic 隐藏解除）→17,886→17,216→15,399→14,798（反编译源码仍未可构建）；另建字节码签名 stub src `work/stubsrc`（8,310 `.java`，javac **0 error**、stub.jar 4.68MB，**非行为等价**）；工具 `tools/deobf/`；**JNIC**：3 类/20 个 native 方法（U91ACdkw/fryqoengdjbkepmuxe/iekfwgtfyplv，`dev/jnic/lib/*.dat` 裸原生库），jnic_N↔方法映射已定，已有专用工具（jnic-research）为更新变体不完全适用；**2027-01-02 已把当前最好树装配到 `src/main/java/zeroday/`（3,976 `.java`/103.9MB，javac 14,798→**42** errors→**0 errors（2027-01-02，`rc 0` 可构建；但 5,651 个方法为兜底 stub，行为不等价）**；`.gitignore` 忽略、未提交，EV-D01-016/017）**；见 [docs/deobfuscation.md](docs/deobfuscation.md) |

## 当前阻塞

- **B03 `IN_PROGRESS`（driver 已实现，12 条黄金）**：用户 2026-12-30 明确授权“可以通过pcl2启动游戏进行动态调试”。`parity/reference_driver.py` 在用户授权快照上自动运行 3 次 startup/recovery 与 3 次 world-flow：标题 `ZeroDay B22.2`（10.08–10.13 s）、`Startup took` 11589–13117 ms；6/6 启动后是 `GuiMemoryErrorScreen` → 自动点 `Back to title screen` → 主菜单；3/3 从空存档 Create New World → 进世界 → RSHIFT 开/关 Search ZeroDay → RIGHT 展开 TabGUI。见 EV-B03-018、`parity/results/B03-reference-driver-runs.json`、`parity/goldens/B03-startup-and-world.json`。
- **仍未满足 G3**：12 条 `UNTESTED`，3 条仍 `BLOCKED`（F-023-002 模块持久化、F-024-001/002 设置编辑）；0 PASS；没有实现通过；真实黄金负向对照已做（EV-B03-028）；`run_parity.py run --target reference` 已接入参考 driver（EV-B03-029）。环境是用户现有安装的副本（非隔离 VM/干净快照）；启动固定先出 `GuiMemoryErrorScreen`（NPE `iekfwgtfyplv.D48aWJBX9cM:1217`），需恢复操作；`-Xmx8192m` 与 PCL 的 12288m 不同；不能当 B09 干净机复现。
- **B04 `BLOCKED`（路线暂停，不是完成）**：用户 2027-01-01 指示“不要自己重写游戏 而是反混淆jar”。自研 Swing 壳层路线停止；G4 未满足（未接候选差分、壳层不是参考行为等价实现）。无提交的候选驱动实验保存在本地 stash（`B04 candidate-driver work paused...`），未推送。
- **D01 `IN_PROGRESS`**：已按用户指令直接反编译原 JAR 的 `zeroday/` 包（3,975 类，分 34 块，Vineflower 1.10.1 + JDK 17）；产物在忽略目录 `work/deobf/vine_chunks/`。**当前最好还原树已装配到 `src/main/java/zeroday/`（3,976 `.java` / 103,917,918 B；聚合 SHA-256 `adac06a9…b2585`）**，但 `python tools\deobf\verify_restored.py` 实测 **0 个 javac 错误、可编译**（`rc 0`；**但 5,651 个方法体被兜底 stub，行为不等价**）；按 AGENTS §3 该目录被 `.gitignore` 忽略、未提交（公开仓库）。**尚未完成**：标识符重命名、字符串解密（`foggy1107.a(...)` / per-class `b(int,long)` + invokedynamic）、部分方法的反编译失败；详见 [reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) §21。可构建交付包：`build/zeroday-src/`（`build.ps1`，§39）。

## 下一步（给代理）

1. 读取 `AGENTS.md`、`PLAN.md`、本页、最近一份 `reports/` 与 `docs/deobfuscation.md`。
2. **当前轨道是 D01 反混淆原 JAR（用户 2027-01-01 明确指令）**：不要继续自研游戏壳层/重写；对 `reference/ZeroDay.jar`（SHA-256 `136B1EFE…CA12`）做反混淆、反编译与源码还原。
3. 当前最好还原源码在 `src/main/java/zeroday/`（被 `.gitignore` 忽略的本机目录，由 `python tools\deobf\assemble_src.py` 从 `work/buildcheck2/src` 装配）；`python tools\deobf\verify_restored.py` 复现 **0 errors（rc 0）**。下一步：继续按类别修这些语义错误（最大项为 cannot find symbol 中 7,626 个 variable：Vineflower 丢局部变量声明 / 构造器 `this(...)` 实参未定义）、字符串解密（`foggy1107.a(...)`、per-class `b(int,long)` invokedynamic、DES）、按运行时证据（Configuration.txt 137 模块、Settings.json、ClickGUI 分类、运行时 HUD）做标识符重命名与结构恢复；把反编译失败的方法换成 CFR 等工具补全。
4. 反编译产物/原厂源码不得提交（AGENTS.md §3/§4）；只提交工具、脚本与文档。`src/main/java/zeroday/` 已加入 `.gitignore`。
5. B03 的 3 条 BLOCKED 仍待参考侧实验（如恢复 B03 轨道）；B04–B09 暂停，直到用户重新指定。
