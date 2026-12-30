# 批次状态

> 状态只允许：`TODO`、`IN_PROGRESS`、`BLOCKED`、`DONE`。
> `DONE` 表示该批次的退出条件已经满足，且结果已经提交并推送；不是“聊完了”或“写了个计划”。

| 批次 | 名称 | 状态 | 前置 | 报告 | 备注 |
| --- | --- | --- | --- | --- | --- |
| B00 | 仓库、规则与提示词 | `DONE` | 无 | [reports/B00-bootstrap.md](reports/B00-bootstrap.md) | 初始化提交 |
| B01 | 取证与基线 | `DONE` | 用户提供构建产物 | [reports/B01-intake.md](reports/B01-intake.md) | 参考对象已哈希固定并做静态识别；隔离运行基线 `BLOCKED`（无可用隔离 VM/沙箱 + 依赖闭包不全），见 [docs/baseline.md](docs/baseline.md) |
| B02 | 静态侦察与解剖 | `DONE` | B01 `DONE` | [reports/B02-static-recon.md](reports/B02-static-recon.md) | 16 个模块、50 条功能目录（全 `INVENTORY`/`UNKNOWN`）、协议/数据/依赖/未知项；字符串未全解、模块名未知 |
| B03 | 等价性测试基座 | `IN_PROGRESS` | B02 `DONE` | [reports/B03-parity-harness.md](reports/B03-parity-harness.md) | harness/15 条 P0 用例/矩阵已就绪；用户授权 PCL2 动态调试后取得部分 `[OBS]`（`ZeroDay B22.2`、主菜单、137 个模块名）；又在排除个人文件的快照副本 r9 上重启、新建世界并重启动验证持久化（启动后 NPE→`Back to title screen` 恢复；EV-B03-011…014）。**完整参考黄金仍 0 条、15 条仍 `BLOCKED`，G3 未满足** |
| B04 | 可构建内核与壳层 | `TODO` | B03 `DONE` | — | 启动、窗口、设置、持久化、日志 |
| B05 | P0 核心功能切片 | `TODO` | B04 `DONE` | — | 按功能目录逐条闭环 |
| B06 | 外部依赖等价 | `TODO` | B05 `DONE` | — | 已下线的一方可本地模拟；在线第三方按合规方式接入；自动更新/遥测处理 |
| B07 | 其余功能补齐 | `TODO` | B06 `DONE` | — | P1/P2、导入导出、插件、快捷键、本地化等 |
| B08 | 加固与兼容性 | `TODO` | B05/B06/B07 `DONE` | — | 边界、性能、离线、安全审查 |
| B09 | 发布与最终验收 | `TODO` | B08 `DONE` | — | 干净机器复现、最终报告、打标签 |

## 当前阻塞

- **B03 `IN_PROGRESS`（环境阻塞已部分解除）**：用户于 2026-12-30 明确授权“你可以通过pcl2启动游戏进行动态调试”。已通过正在运行的 PCL2 2.13.1.1（Java 8u481、Windows 10 19045、客户区 854×480、DPI 96）观察到版本窗口标题 `ZeroDay B22.2`、主菜单、Select World、进入单人世界、RSHIFT 切换分类界面，并读取运行时 `Configuration.txt` 的 137 个模块名。见 `docs/runtime-observations.md`、EV-B03-005…010。
- **仍未满足 G3**：15 条 P0 用例仍全部 `BLOCKED`、`expected=null`；完整黄金 0 条；没有 3 次独立稳定运行；没有真实黄金负向对照；reference capture driver 未实现/未验证。环境是用户现有安装与排除个人文件的 gameDir 副本（非隔离 VM/干净快照）；正常启动路径会先出 `GuiMemoryErrorScreen`（NPE 在 `iekfwgtfyplv.D48aWJBX9cM:1217`），需 click `Back to title screen` 恢复；不能当 B09 干净机复现。设置编辑、模块开关、多人错误路径等分支未做（新世界留在副本 r9 的 Select World 中，已确认重启动后仍在）。
- B04 前置是 B03 `DONE`，当前不得开始 B04（不跳过前置）。

## 下一步（给代理）

1. 读取 `AGENTS.md`、`PLAN.md` 本页和最近一份 `reports/`。
2. 当前为 B03 `IN_PROGRESS`：把已经获得的 PCL2 `[OBS]` 变成可重复的 reference capture driver 与 15 条黄金（expected + 容差 + 3 次重跑 + 真实负向对照），或者逐条记录仍无法采集的 `BLOCKED` 原因；不要回退成“完全无环境”。
3. 只有满足 G3 后才能把 B03 改 `DONE` 并进入 B04。隔离 VM/干净快照仍是 3 次重跑与 B09 的要求；继续使用用户 PCL2 前先看 `docs/runtime-observations.md` 的边界。
4. 一次只执行一个批次；完成后更新本页并推送。
