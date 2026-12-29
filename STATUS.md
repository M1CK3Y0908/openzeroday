# 批次状态

> 状态只允许：`TODO`、`IN_PROGRESS`、`BLOCKED`、`DONE`。
> `DONE` 表示该批次的退出条件已经满足，且结果已经提交并推送；不是“聊完了”或“写了个计划”。

| 批次 | 名称 | 状态 | 前置 | 报告 | 备注 |
| --- | --- | --- | --- | --- | --- |
| B00 | 仓库、规则与提示词 | `DONE` | 无 | [reports/B00-bootstrap.md](reports/B00-bootstrap.md) | 初始化提交 |
| B01 | 取证与基线 | `DONE` | 用户提供构建产物 | [reports/B01-intake.md](reports/B01-intake.md) | 参考对象已哈希固定并做静态识别；隔离运行基线 `BLOCKED`（无可用隔离 VM/沙箱 + 依赖闭包不全），见 [docs/baseline.md](docs/baseline.md) |
| B02 | 静态侦察与解剖 | `DONE` | B01 `DONE` | [reports/B02-static-recon.md](reports/B02-static-recon.md) | 16 个模块、50 条功能目录（全 `INVENTORY`/`UNKNOWN`）、协议/数据/依赖/未知项；字符串未全解、模块名未知 |
| B03 | 等价性测试基座 | `BLOCKED` | B02 `DONE` | [reports/B03-parity-harness.md](reports/B03-parity-harness.md) | harness/15 条 P0 用例/矩阵已就绪；**无隔离环境，参考黄金 0 条、15 条全 `BLOCKED`**；G3 未满足 |
| B04 | 可构建内核与壳层 | `TODO` | B03 `DONE` | — | 启动、窗口、设置、持久化、日志 |
| B05 | P0 核心功能切片 | `TODO` | B04 `DONE` | — | 按功能目录逐条闭环 |
| B06 | 外部依赖等价 | `TODO` | B05 `DONE` | — | 已下线的一方可本地模拟；在线第三方按合规方式接入；自动更新/遥测处理 |
| B07 | 其余功能补齐 | `TODO` | B06 `DONE` | — | P1/P2、导入导出、插件、快捷键、本地化等 |
| B08 | 加固与兼容性 | `TODO` | B05/B06/B07 `DONE` | — | 边界、性能、离线、安全审查 |
| B09 | 发布与最终验收 | `TODO` | B08 `DONE` | — | 干净机器复现、最终报告、打标签 |

## 当前阻塞

- **B01 运行基线（留给 B03）**：无可用隔离 VM/沙箱（当前用户非管理员，Windows Sandbox 不存在，WSL 无发行版，Hyper-V 无权访问），且只有 `ZeroDay.jar` / `ZeroDay.json`，缺 48 个 library、assets index/资源和启动器。**未在宿主机运行参考构建。** 需要维护者提供可快照的隔离 VM 与完整依赖（或原启动器配置）后再做启动观察。
- **B03 等价性测试基座 `BLOCKED`**：harness、测试策略、15 条 P0 用例与初始矩阵已产出；但无隔离环境，参考基线 0 次、参考黄金 0 条，所有 P0 用例 `BLOCKED`。必须先解除上面的隔离/依赖阻塞。
- B04 前置是 B03 `DONE`，当前不得开始 B04（不跳过前置）。

## 下一步（给代理）

1. 读取 `AGENTS.md`、`PLAN.md` 本页和最近一份 `reports/`。
2. 当前停在 B03（`BLOCKED`）：先解决上面的隔离环境与依赖闭包；在此之前不得在宿主机运行参考构建，也不得进入 B04。
3. 解除后按 `docs/baseline.md` §4 启动，并按 `docs/test-strategy.md` 采集参考黄金、3 次重跑、负向对照；满足 G3 才能把 B03 改 `DONE`。
4. 一次只执行一个批次；完成后更新本页并推送。
