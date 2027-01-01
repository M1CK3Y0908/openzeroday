# OpenZeroDay

从用户提供的 ZeroDay 已破解构建产物出发，重建一份**可构建、可运行、可维护**的源码，并以参考客户端为行为基准做差分验证。

> 目标不是“宣称拿到了原厂源码”，而是拿到一份**有证据支撑的行为等价实现**。源码结构、变量名和注释不要求与原厂一致；对用户可观察的行为、数据和错误路径要求一致。无法观测或无法复现的部分，必须标为 `UNKNOWN` / `BLOCKED`，不能写成完成。
>
> 本仓库不收录原始构建、破解补丁、许可证密钥、账号、私有证书或未获授权的原厂资源。请只在你有权分析、重建和公开的范围内使用；公开仓库前请自行确认法律与授权状态。

## 当前状态

| 项 | 状态 |
| --- | --- |
| 仓库与规则（B00） | `DONE` |
| 参考构建（B01） | `DONE`：参考对象已哈希固定并静态识别；隔离运行基线 `BLOCKED`（无可用隔离环境），见 [docs/baseline.md](docs/baseline.md) |
| 静态侦察（B02） | `DONE`：16 个模块、50 条功能目录（全部 `INVENTORY`/`UNKNOWN`）、依赖/协议/数据格式/未知项，见 [reports/B02-static-recon.md](reports/B02-static-recon.md) |
| 等价性测试基座（B03） | `IN_PROGRESS`：已实现 reference driver，3 次 startup/recovery + 3 次 world-flow 通过观察；**12 条 P0 有黄金→`UNTESTED`，3 条仍 `BLOCKED`**，G3 未满足，见 [reports/B03-parity-harness.md](reports/B03-parity-harness.md) |
| 可构建内核与壳层（B04） | `BLOCKED`：用户 2027-01-01 指示“**不要自己重写游戏 而是反混淆jar**”，自研 Java 8 Swing 壳层路线暂停（历史提交保留，G4 未满足） |
| 原 JAR 反混淆与反编译（D01，用户指令） | `IN_PROGRESS`：分块 Vineflower 反编译 `zeroday/` 3,975 类 → 忽略目录 `work/deobf/vine_chunks/`；当前最好还原树（3,976 `.java`）已装配到本机忽略的 `src/main/java/zeroday/`；`python tools\deobf\verify_restored.py` 复现 0 errors（rc 0，可构建；5,651 个方法为兜底 stub）；工具 `tools/deobf/`；见 [docs/deobfuscation.md](docs/deobfuscation.md)、[reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) §21 |
| 后续批次 | B05–B09 `TODO`（B04 未完成），见 [STATUS.md](STATUS.md) |

**当前方向是直接反混淆 `ZeroDay.jar` 还原源码（D01）**，不是继续自研重写游戏。`src/main/java/zeroday/` 现在放当前最好的还原树（3,976 个 `.java`，由 `python tools\deobf\assemble_src.py` 装配；**javac 0 error（可构建；但 5,651 个方法为兜底 stub，行为不等价）**）；该目录按 AGENTS.md §3/§4 被 `.gitignore` 忽略、未提交公开仓库。`src/` 里另有 B04 已暂停的 Swing 壳层（`src/main/java/org/openzeroday/shell/`，仍可构建）。反编译产物只在本机被忽略目录，不进入公开仓库。

## 接下来怎么做

1. 把参考构建放到仓库的 `reference/` 目录（该目录已被 `.gitignore` 忽略），或仓库外任意本地路径。**不要提交到 git。**
2. 在 `reference/` 里保留原始压缩包/安装包/解包目录，并记录取得渠道、版本号（若有）和文件大小。
3. 打开支持终端和文件编辑的 AI 编程代理，工作目录设为这个仓库。
4. 先把 [prompts/01-intake.md](prompts/01-intake.md) 整份粘贴给代理；把提示词里的 `{{REFERENCE_PATH}}` 换成真实路径。
5. 代理完成当前批次后，检查最新的 `reports/`、`STATUS.md` 和 git 提交，再进入下一批。

## 文件地图

| 文件 | 用途 |
| --- | --- |
| [PLAN.md](PLAN.md) | 总计划、批次范围、质量门槛、风险和完成标准 |
| [AGENTS.md](AGENTS.md) | 所有 AI 代理必须遵守的仓库规则 |
| [STATUS.md](STATUS.md) | 批次状态与下一步 |
| [docs/EVIDENCE.md](docs/EVIDENCE.md) | 证据等级、编号和引用规则 |
| [docs/DEFINITION-OF-DONE.md](docs/DEFINITION-OF-DONE.md) | 单批次与最终验收标准 |
| [docs/FEATURE-TEMPLATE.md](docs/FEATURE-TEMPLATE.md) | 功能目录条目的模板 |
| [docs/PARITY-TEMPLATE.md](docs/PARITY-TEMPLATE.md) | 行为等价矩阵条目的模板 |
| [docs/templates/](docs/templates/) | 批次报告、证据索引、构建清单模板 |
| [docs/reference-manifest.md](docs/reference-manifest.md) | 参考构建清单与哈希 |
| [docs/intake.md](docs/intake.md) | B01 取证与初步身份识别 |
| [docs/baseline.md](docs/baseline.md) | B01 隔离启动基线与阻塞记录 |
| [docs/evidence-index.md](docs/evidence-index.md) | 证据索引（`EV-B01-###`、`EV-B02-###`、`EV-B03-###`） |
| [docs/architecture.md](docs/architecture.md) | B02 架构与模块图（16 个模块） |
| [docs/feature-catalog.md](docs/feature-catalog.md) | B02 功能目录（50 条，全部 `INVENTORY`/`UNKNOWN`） |
| [docs/protocols.md](docs/protocols.md) | B02 静态网络端点/协议线索 |
| [docs/data-formats.md](docs/data-formats.md) | B02 数据格式/持久化线索 |
| [docs/dependencies.md](docs/dependencies.md) | B02 依赖、第三方组件与许可证线索 |
| [docs/open-questions.md](docs/open-questions.md) | B02 未解问题与 B03 实验 |
| [docs/test-strategy.md](docs/test-strategy.md) | B03 测试策略（环境/比较/归一化/容差） |
| [docs/parity-matrix.md](docs/parity-matrix.md) | 初始等价矩阵（15 条 P0，全部 `BLOCKED`） |
| [docs/runtime-observations.md](docs/runtime-observations.md) | B03 PCL2 动态观察（环境/时间线/限制） |
| [docs/runtime-module-catalog.md](docs/runtime-module-catalog.md) | B03 运行时 137 个模块名与设置数量 |
| [parity/README.md](parity/README.md) | 差分 harness 用法与限制 |
| [prompts/README.md](prompts/README.md) | 提示词使用顺序 |
| [prompts/MASTER-PROMPT.md](prompts/MASTER-PROMPT.md) | 总控提示词（可选，用于连续推进） |
| [prompts/01-intake.md](prompts/01-intake.md) 等 | 每个批次一份可复制粘贴的提示词 |
| [reports/](reports/) | 每个批次的报告（目前有 B00、B01、B02、B03） |
| [scripts/check.ps1](scripts/check.ps1) | 仓库基础自检 |
| [scripts/test-parity.ps1](scripts/test-parity.ps1) | B03 差分测试统一入口 |
| [tools/inspect_reference.py](tools/inspect_reference.py) | B01 只读参考构建检查脚本（哈希、ZIP 结构、版本元数据） |
| [tools/README.md](tools/README.md) | 工具版本、来源哈希与解包约定 |

## 最短工作循环

```text
B01 取证 → B02 解剖 → B03 测得出差异 → B04 跑得起来
→ B05 核心功能 → B06 外部依赖等价 → B07 其余功能 → B08 加固 → B09 发布验收
```

每一批都必须：有输入 → 有产出 → 有测试/证据 → 更新 `STATUS.md` 和 `reports/` → 提交 → 推送。没有通过门槛的批次不得写 `DONE`。

## B04 buildable shell (Java 8 + Swing)

The first candidate source tree lives in src/main/java/org/openzeroday/shell/. It is a real Java 8 Swing shell (window title, main menu, shallow navigation, shell config roundtrip, exit handling). It does **not** implement world creation, modules, ClickGUI or other business features and never loads the reference binary/assets.

`powershell
# build (JDK 8+; package jar under build/)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build.ps1

# run the shell window (use an isolated data dir for experiments)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run.ps1 -DataDir work\B04\demo

# self-test + Swing smoke test (no reference client involved)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\test.ps1
`

Shell config path: <data-dir>\ZeroDay\shell.properties (sorted key=value, written via temp file + atomic move). Stack decision and limits: docs/architecture.md ADR-B04-001; batch report:
eports/B04-core-runtime.md.
