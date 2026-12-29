# B02 — 静态侦察与解剖

- **状态**：`DONE`
- **日期**：2026-12-30
- **一句话结论**：已对参考 JAR 完成静态解剖：16 个顶层模块、50 条功能目录条目（全部 `INVENTORY`/`UNKNOWN`）、协议/数据/依赖/未知项与 B03 实验清单；未写实现。业务字符串加密未全解、模块名仍未知，隔离运行仍被环境阻塞（见 `docs/baseline.md`）。
- **上一批次**：B01 `DONE`
- **下一批次**：B03 等价性测试基座（`TODO`；开始前需解决隔离环境/依赖闭包）

## 1. 输入与前置检查

- B01 `DONE`；`reference/ZeroDay.jar` / `ZeroDay.json` 哈希未变：
  - JAR `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`
  - JSON `20C6291F99251EF933F6F9C82DDEFB7268B5DE82D2258EA9F6E95D780832351E`
- 工作区在 B01 提交后干净；分析副本在 `work/B02/`（被忽略），与 `reference/` 哈希一致。
- 分析工具（Maven Central 获取，均放 `work/tools/`，不提交）：CFR 0.152、Vineflower 1.10.1、ASM 9.7.1；版本/SHA-256 记录在 `tools/README.md` 与 `EV-B02-001`。
- 额外读取了清单声明的 `ZeroDevelopSDK-1.3.0.jar`（SHA-1 匹配），只用于 Javadoc/API 分析；未运行它。

## 2. 完成内容

| 交付物 | 路径 | 说明 |
| --- | --- | --- |
| 架构/模块图 | `docs/architecture.md` | 执行流、M-01…M-16 共 16 个模块、置信度、数据/调用流、恢复层次声明 |
| 功能目录 | `docs/feature-catalog.md` | 50 条 `F-001…F-050`（46 `INVENTORY` + 4 `UNKNOWN`），含入口/证据/初判 P0-P2/未知点 |
| 协议 | `docs/protocols.md` | 静态 URL 端点、ViaVersion 33 个 protocol 目录、SDK packet 模型、认证/遥测未知项 |
| 数据格式 | `docs/data-formats.md` | version JSON、ZIP/资源清单、内嵌第三方数据、SDK 设置模型、持久化未知项 |
| 依赖 | `docs/dependencies.md` | Java 8/MC 1.8、48 library 分组、内嵌第三方、许可证线索、工具 |
| 未知与验证 | `docs/open-questions.md` | Q-01…Q-20 + B03 前三个实验 |
| 证据索引 | `docs/evidence-index.md` | 追加 `EV-B02-001…EV-B02-010`（8 `[BIN]`、1 `[DOC]`、1 `[SPEC]`） |
| 工具说明 | `tools/README.md` | 工具版本/来源哈希、解包约定、已知限制 |
| 批次报告 | `reports/B02-static-recon.md` | 本文件 |
| 分析副本/产物 | `work/B02/**`（忽略） | 只读副本、CFR/Vineflower 输出、探针源码/日志；不提交 |

## 3. 测试与证据（实际运行）

| 命令/操作 | 实际结果摘要 |
| --- | --- |
| `Get-FileHash ...`（reference/work 副本、SDK、工具） | 副本哈希同 B01；SDK SHA-1 = `f9fe2b5a…` 与清单一致；工具 SHA-256 已记录（`EV-B02-001`） |
| `python work\B02\make_classmap.py` | 8,219 class；`zeroday/` 3,975 个（41,302,643 B）；31 个 >100 KB；`assets/minecraft/ZeroDay/` 211 文件（`EV-B02-002`） |
| `python work\B02\facts.py` | ViaVersion 33 个 protocol 目录；zeroday 引用 gson 136、log4j 145、SDK 7、文件 I/O 39、JFileChooser 6、Socket 22；asset 类型分布（`EV-B02-009`） |
| `javap -p -c zeroday.fryqoengdjbkepmuxe` | 静态初始化含 `System.load`、`$jnicClinit`、`new wozrbir`、`ldc2_w 10040066L`、`invokestatic …<init>(J)V` → `putstatic qQTV…`（`EV-B02-003`） |
| `javap -p zeroday.xbmiivpjoyxedavewwj983070169185827725` / 子类 / superclass 统计 | 152 个直接子类；SDK `Module` 字段；6 参/7 参构造（`EV-B02-004`） |
| CFR 0.152 反编译 `Start`；Vineflower（`--remove-synthetic=false --remove-bridge=false --only=…`） | 读出 `Start.a(int,long)` 的 DES 方案与 `invokedynamic` 字符串调用；Vineflower 能输出被标记 synthetic/bridge 的真实方法；部分类方法仍 `Couldn't be decompiled`（`EV-B02-005`、`work/B02/*`） |
| `python work\B02\jnic_summary.py` + `javap` | 12 个 `dev/jnic/lib/*.dat`、5 个 zeroday 类引用 JNIC、Client 静态加载点（`EV-B02-008`） |
| `java -cp work\B02\probe KeyProbe …`（SecurityManager 沙箱） | 成功读出 `Start.b=37399631794621`（`EV-B02-006`） |
| `java -cp work\B02\probe Probe2 … AZG5…` → `java -noverify …` | 前者 `VerifyError`（`iekfwgtfyplv`）；后者 `SecurityException: Unable to create temporary file`（`iekfwgtfyplv.<clinit>`）；错误 seed 时 `ArrayIndexOutOfBoundsException 23592`；**未允许原生加载，未运行 main/UI**（`EV-B02-006`） |
| `powershell -NoProfile -ExecutionPolicy Bypass -File ./scripts/check.ps1` | 通过（退出码 0）：`OpenZeroDay repository check passed: 24 baseline files; 10 batch states; no forbidden tracked files.` |
| `git diff --check` | 通过（退出码 0）；仅有 LF/CRLF 提示，无空白错误 |

未运行 / 失败项（如实）：

- **没有运行参考客户端**：没有 `[OBS]`；没有启动截图、窗口信息、启动耗时、UI 行为。
- 没有完成业务字符串全量解密；`xbmi…` 152 个子类的名字/描述/设置默认值仍为 `UNKNOWN`。
- 使用错误 seed 的探针按预期失败（记录在 `EV-B02-006`），不构成通过。
- B02 没有功能级自动化测试（B03 才建立黄金/差分测试）。

新增证据：`EV-B02-001…010`。新增/变更测试：无（B02 不建立功能测试）。

## 4. 矩阵变化

- `docs/feature-catalog.md` **新建**：50 条，`INVENTORY` 46 / `UNKNOWN` 4；**没有** `PASS`、`FAIL`、`BLOCKED`、`OUT_OF_SCOPE` 的功能行。
- `docs/parity-matrix.md` 尚未建立（B03 范围）；因此没有旧的 PASS/FAIL 变更。
- 架构/依赖/协议/数据格式均新建并登记证据。

## 5. 风险、未知与计划外改动

- **核心未知**：业务字符串（模块名/描述/大多数文案）使用类内 DES + `invokedynamic`，B02 未全解；152 个候选模块的真实名称与行为无法进入功能目录的确认项（保持 `UNKNOWN`）。`wozrbir` 的 `(long)` 参数/seed 链未解。
- **原生保护**：JNIC `.dat` 12 个；Client 静态初始化 `System.load`；`iekfwgtfyplv` 等类在普通 JVM 下 VerifyError 或在静态初始化里要临时文件/原生库。**没有在宿主机加载原生库**；完整启动必须等隔离 VM。
- **运行阻塞仍未解除**：无可用隔离 VM/沙箱；缺 48 library/assets index/启动器（`docs/baseline.md`）。B03 需要先由维护者提供。
- **计划外 / 边界说明**：为确认字符串加密，使用独立 JVM SecurityManager 沙箱做过“只读静态初始化”探针（加载 `Start` 的 clinit，读 `Start.b`；也尝试加载一个模块类，被 VerifyError/SecurityException 拦下）。这不是客户端运行：未调用 `main()`、未开窗口、未允许网络/写盘/原生加载；记录在 `EV-B02-006` 与 `tools/README.md`。该探针**不属于 B02 提示词预期的运行验证**，只作为反混淆/未知项证据。
- 计划外改动：新增 `tools/README.md`；`work/B02` 下的大量解包/反编译输出均为忽略目录，不入库。未修改 `reference/` 原件。
- 依赖/许可证风险：ViaVersion GPL-3.0、OptiFine/MCEF/JNIC/FLAC 的许可证与来源未核完；ZeroDay 自身授权仍 `UNKNOWN`；不公开再分发原厂资源。

## 6. 退出条件核对

- [x] 读 `AGENTS.md`、`PLAN.md`、`STATUS.md`、B01 报告/证据，B02 先置 `IN_PROGRESS`（现已按完成置 `DONE`）
- [x] 分析副本在 `work/B02`，原件未改；分析前记录哈希/工具版本（`tools/README.md`、`EV-B02-001`）
- [x] `docs/architecture.md`、`docs/feature-catalog.md`、`docs/protocols.md`、`docs/data-formats.md`、`docs/dependencies.md`、`docs/open-questions.md` 均已产出
- [x] 每项功能有唯一 `F-###`；不确定处标 `UNKNOWN`，没有用猜测填成 PASS
- [x] 未知项有 B03 验证计划；新增证据 `EV-B02-001…010` 已登记
- [x] `docs/evidence-index.md`、`STATUS.md`、`README.md` 已更新
- [x] `scripts/check.ps1`、`git diff --check` 实际运行通过
- [x] 提交信息以 `B02:` 开头；已推送到 `origin/main`（见 §7）

## 7. Git

- 本批提交：`32213cd1130f95183207917482d5049ac15a4e51` — `B02: map architecture and inventory features`（11 files changed, 594 insertions(+), 8 deletions(-)）。
- 分支：`main`；远端 `origin` → `https://github.com/M1CK3Y0908/openzeroday`。
- 推送结果：成功。`git push origin main` 输出 `d0c8683..32213cd  main -> main`；`git ls-remote origin refs/heads/main` 返回 `32213cd1130f95183207917482d5049ac15a4e51`。
- `git status --short`：提交 B02 文档前有 11 个预期文件（README、STATUS、evidence-index、6 个新 docs、报告、tools/README）。
- 收尾：本报告的 §7 在第一次提交后补记哈希/推送结果，形成第二个 `B02:` 提交并推送；工作区应为干净。
