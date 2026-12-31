# 批次状态

> 状态只允许：`TODO`、`IN_PROGRESS`、`BLOCKED`、`DONE`。
> `DONE` 表示该批次的退出条件已经满足，且结果已经提交并推送；不是“聊完了”或“写了个计划”。

| 批次 | 名称 | 状态 | 前置 | 报告 | 备注 |
| --- | --- | --- | --- | --- | --- |
| B00 | 仓库、规则与提示词 | `DONE` | 无 | [reports/B00-bootstrap.md](reports/B00-bootstrap.md) | 初始化提交 |
| B01 | 取证与基线 | `DONE` | 用户提供构建产物 | [reports/B01-intake.md](reports/B01-intake.md) | 参考对象已哈希固定并做静态识别；隔离运行基线 `BLOCKED`（无可用隔离 VM/沙箱 + 依赖闭包不全），见 [docs/baseline.md](docs/baseline.md) |
| B02 | 静态侦察与解剖 | `DONE` | B01 `DONE` | [reports/B02-static-recon.md](reports/B02-static-recon.md) | 16 个模块、50 条功能目录（全 `INVENTORY`/`UNKNOWN`）、协议/数据/依赖/未知项；字符串未全解、模块名未知 |
| B03 | 等价性测试基座 | `IN_PROGRESS` | B02 `DONE` | [reports/B03-parity-harness.md](reports/B03-parity-harness.md) | 已实现 `parity/reference_driver.py`（自动启动快照/OCR/自动点 `Back to title screen`/world-flow）。3 次 startup/recovery + 3 次 world-flow 均 `OBSERVED`（EV-B03-018）；**12 条 P0 已采黄金→`UNTESTED`，3 条仍 `BLOCKED`**；0 PASS，G3 未满足 |
| B04 | 可构建内核与壳层 | `IN_PROGRESS` | B03 `DONE`（未达成；用户指令提前启动） | [reports/B04-core-runtime.md](reports/B04-core-runtime.md) | 用户 2027-01-01 “继续 直至输出源码”后提前启动：已建 Java 8 Swing 壳层 + `scripts/build.ps1`/`run.ps1`/`test.ps1`；业务功能未实现；B03 三条黄金仍 BLOCKED |
| B05 | P0 核心功能切片 | `TODO` | B04 `DONE` | — | 按功能目录逐条闭环 |
| B06 | 外部依赖等价 | `TODO` | B05 `DONE` | — | 已下线的一方可本地模拟；在线第三方按合规方式接入；自动更新/遥测处理 |
| B07 | 其余功能补齐 | `TODO` | B06 `DONE` | — | P1/P2、导入导出、插件、快捷键、本地化等 |
| B08 | 加固与兼容性 | `TODO` | B05/B06/B07 `DONE` | — | 边界、性能、离线、安全审查 |
| B09 | 发布与最终验收 | `TODO` | B08 `DONE` | — | 干净机器复现、最终报告、打标签 |

## 当前阻塞

- **B03 `IN_PROGRESS`（driver 已实现，12 条黄金）**：用户 2026-12-30 明确授权“可以通过pcl2启动游戏进行动态调试”。`parity/reference_driver.py` 在用户授权快照上自动运行 3 次 startup/recovery 与 3 次 world-flow：标题 `ZeroDay B22.2`（10.08–10.13 s）、`Startup took` 11589–13117 ms；6/6 启动后是 `GuiMemoryErrorScreen` → 自动点 `Back to title screen` → 主菜单；3/3 从空存档 Create New World → 进世界 → RSHIFT 开/关 Search ZeroDay → RIGHT 展开 TabGUI。见 EV-B03-018、`parity/results/B03-reference-driver-runs.json`、`parity/goldens/B03-startup-and-world.json`。
- **仍未满足 G3**：12 条 `UNTESTED`（见 `docs/parity-matrix.md`；golden 文件 `B03-startup-and-world.json`、`B03-modules-and-persistence.json`、`B03-error-and-multiplayer.json`、`B03-module-toggle.json`），3 条仍 `BLOCKED`（F-023-002 模块持久化、F-024-001/002 设置编辑）；0 PASS；没有实现通过；真实黄金负向对照已做（EV-B03-028）；`run_parity.py run --target reference` 已接入参考 driver（EV-B03-029）。环境是用户现有安装的副本（非隔离 VM/干净快照）；启动固定先出 `GuiMemoryErrorScreen`（NPE `iekfwgtfyplv.D48aWJBX9cM:1217`），需恢复操作；`-Xmx8192m` 与 PCL 的 12288m 不同；不能当 B09 干净机复现。
- B04 按用户 2027-01-01 “继续 直至输出源码”的明确指令提前启动；B03 G3 未满足（12 UNTESTED / 3 BLOCKED）的缺口保留，不把 B03 记为 `DONE`。B04 只做壳层，不把壳层或占位当业务功能。

## 下一步（给代理）

1. 读取 `AGENTS.md`、`PLAN.md` 本页和最近一份 `reports/`。
2. 当前为 B03 `IN_PROGRESS`：driver 已实现（`parity/reference_driver.py`），12 条黄金为 `UNTESTED`；下一步继续补 3 条 BLOCKED 的黄金（模块持久化、设置编辑等），并做 OCR/截图容差比较。
3. 只有满足 G3 后才能把 B03 改 `DONE` 并进入 B04。隔离 VM/干净快照仍是 3 次重跑与 B09 的要求；继续使用用户 PCL2 前先看 `docs/runtime-observations.md` 的边界。
4. 一次只执行一个批次；完成后更新本页并推送。
