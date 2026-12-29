# B03 测试策略（等价性测试基座）

- 批次：B03；日期：2026-12-30
- 状态：**参考基线未建立**（无隔离环境，全部 P0 用例 `BLOCKED`）。
- 依据：`prompts/03-parity-harness.md`、`docs/DEFINITION-OF-DONE.md`、`docs/EVIDENCE.md`。
- 本文件定义“如何测、如何比、容差、归一化”；**本文中出现的窗口尺寸/阈值/环境建议在参考基线真正采集前都不是已观测事实**。

## 1. 运行环境（参考基线）

| 项 | 值/规则 | 状态 |
| --- | --- | --- |
| 参考构建 | `ZeroDay.jar` SHA-256 `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`；`ZeroDay.json` SHA-256 `20C6291F…351E`（见 B01） | 已固定 |
| 运行时 | Java 8；`ZeroDay.json` 的 `javaVersion.majorVersion=8` | 声明值，未运行 |
| OS/架构 | **TBD**：原始目标 OS/架构 UNKNOWN（B01）；须在隔离 VM 内首次基线时写入正文并固定 | 未定 |
| DPI/缩放 | 建议初始 100%（96 DPI）；记录实际值；在未固定前不得做视觉比较 | 未定 |
| 窗口尺寸 | 建议初始 1280×720；由首次基线的实际窗口系统值取代 | 未定 |
| 语言/区域 | 建议 `en_US`；时区 UTC | 未定（待冻结） |
| 字体 | VM 快照中的系统字体 + JAR 内 14 个字体（`assets/minecraft/ZeroDay/fonts`、theme fonts）；记录系统字体版本/哈希 | 未定 |
| 离线/联网 | 默认**离线**；联网测试单独一个用例并隔离网络/抓包 | 未定 |
| 测试账号 | 不使用真实付费账号；如必须登录但无合法测试账号 → 记录提示并 `BLOCKED`，不绕过 | — |
| 数据目录 | 每次运行使用全新 `<run>/game`（`--gameDir`）；从 VM 快照 S0 恢复；不读宿主用户数据 | 未执行 |
| 参考启动 | 需要实际启动器/启动命令 + 48 library + assets index 1.8；当前缺（`docs/baseline.md`） | **BLOCKED** |

> 注：上述“建议初始值”只是为了让未来采集可复现的提案；B03 没有运行客户端，`docs/baseline.md` 的阻塞仍然有效。首次成功基线后必须把 TBD 换成实测值并更新本表。

## 2. 观察与比较方法

| 观察面 | 采集 | 比较 |
| --- | --- | --- |
| 全窗口截图 | 仅在隔离 VM 内，固定窗口/DPI/语言/主题；每次运行同样时间点截 PNG | 同尺寸像素比较 + 人工复核；差异阈值见 §4（未固化前不做视觉 PASS） |
| 窗口信息 | 标题、客户区尺寸、DPR；OS 窗口 API / 窗口管理器 | 精确/按声明的容差 |
| 屏幕文字/控件 | 可访问性树/控件树（若该 UI 框架可访问）；否则人工读截图（记录复核人） | 文本精确 |
| 日志 | 客户端/启动器标准输出/err + log4j 输出；保存原始与归一化 | 归一化后按用例比较关键行；未知噪声需列白名单 |
| 文件/持久化 | 运行前后对 `<run>/game`（及声明目录）做清单：相对路径、大小、SHA-256；必要内容样本 | 路径/哈希/结构精确；时间戳等先归一化 |
| 网络 | 仅在单独网络用例：DNS/连接日志（脱敏）；不发真实付费/生产请求 | 请求主机/端口/时序按用例；不含 token |
| 性能 | 冷启动耗时（进程 start → 窗口可见）、关键操作耗时；同一 VM 快照 | 见 §4；样本≥3，记录均值/中位数与离散度 |

禁止把截图/日志/抓包原件提交到公开仓库；只提交哈希与脱敏元数据。

## 3. 确定性归一化（不抹掉有意义差异）

对“可比较文本/数据”先做这些替换，**仅**在明确不影响语义时：

1. 绝对路径/用户名/机器名/临时目录 → `<RUN>`, `<USER>`, `<MACHINE>`；
2. 时间戳、日期 → `<TIMESTAMP>`（若某时间值是功能语义则不得归一化，需用例声明）；
3. 随机 UUID/session id/端口/ephemeral id → `<RANDOM>`（仅在确认非语义字段时）；
4. 线程名/线程 id、堆地址/对象 hash → `<TID>`/`<ADDR>`（只用于日志噪声，不用于用户可见文本）。

**不**归一化：可见文案、模块名称/描述、分类、设置键值、颜色/主题、开关状态、布局、资源内容、协议字段、错误提示。若不知道是否语义，先保留并在 `docs/open-questions.md` 记录，不得为了“通过”而抹掉。

## 4. 容差（默认，逐用例可覆盖）

| 类型 | 默认 | B03 现状 |
| --- | --- | --- |
| JSON/结构化数据 | 完全一致（键、类型、值、顺序按用例）；数字浮点仅在用例声明绝对/相对容差 | 未采集 |
| 可见文本 | 完全一致（归一化后） | 未采集 |
| 截图 | 同一 VM/DPI/字体/窗口尺寸/语言/主题下：默认要求**无可感知布局/内容差异**；拟用像素差比率阈值（建议 ≤0.1% + 人工复核）、并比较尺寸严格相等 | **阈值未测；不得用于 PASS** |
| 时序 | 冷启动/操作耗时；建议以参考 ≥3 次的中位数 ±20% 作为初始容差 | 未测 |
| 错误路径 | 错误类型、可见提示、是否阻断、恢复方式逐项与参考一致 | 未采集 |
| 持久化 | 重启后状态、文件路径/格式/关键字段与参考一致；只允许声明的非语义字段不同 | 未采集 |

P0 逐功能（详细输入/期望见 `parity/cases/p0-cases.json` 与 `docs/parity-matrix.md`）：

| 功能 | 覆盖用例 | 主要比较面 | 当前容差状态 |
| --- | --- | --- | --- |
| F-001 启动入口 | T-F-001-001 / -002 | 窗口出现、日志、启动耗时；缺依赖时错误 | 待参考 |
| F-002 启动元数据 | T-F-002-001 | 解析得到的 mainClass/libraries/assets/arguments | 待参考 |
| F-003 主菜单 | T-F-003-001 | 首屏截图、文字、可达入口 | 待参考 |
| F-020 ClickGUI 面板 | T-F-020-001 / -002 | 打开后截图、开/关/再开状态 | 待参考 |
| F-023 模块项 | T-F-023-001 / -002 | 开关状态、可见反馈、重启持久化 | 待参考 |
| F-024 设置编辑器 | T-F-024-001 / -002 | 控件值、边界、重启持久化 | 待参考 |
| F-036 模块集合 | T-F-036-001 / -002 | 名称/描述/分类/数量、重启清单一致 | 待参考 |
| F-041 Minecraft 核心 | T-F-041-001 / -002 / -003 | 单人世界、多人不可达错误、世界持久化 | 待参考 |

> 容差不得为了让测试变绿而后放宽；首次固定必须写清测量依据（参考样本数、统计量）。

## 5. 用例编号与状态

- 编号：`T-F-###-###`（功能 ID + 3 位序号；`normal`/`boundary`/`error`/`persistence` 在字段 `kind` 中）。
- P0 功能共 8 个（来自 `docs/feature-catalog.md`）；当前 **15 个 P0 用例**，覆盖 8/8 P0（每个 P0 至少 1 条，normal 8 条，另有 error 2、boundary 1、persistence 4）。
- 状态只用 `docs/DEFINITION-OF-DONE.md` 的 `UNTESTED/PASS/FAIL/BLOCKED/OUT_OF_SCOPE`。
- 当前所有 15 条 = `BLOCKED`（原因：无隔离环境/参考黄金未采集，见 `docs/baseline.md`、`docs/open-questions.md` Q-03/Q-04）。
- **没有 `PASS` 或 `FAIL` 的功能结论**；B04 起候选实现才能产生实现结果。

## 6. 可重复与负向对照

- 参考基线稳定后需连续 **≥3 次** 从同一快照重跑；3 次状态一致才记为稳定通过；失败要保留原始证据。
- 每次运行写机器可读结果到 `parity/results/<UTC时间>-<target>-<case>.json`（或由 `--out` 指定）。
- **负向对照**（B03 已做，见 `evidence/B03-*.txt` / `EV-B03-001`）：比较器用合成 fixture（非参考黄金）验证：相等→`PASS`（退出 0）；篡改字段→`FAIL`（退出 1）；缺键→`FAIL`；容差内/外分别通过/失败。这只证明 harness 的失败检测有效，**不证明**任何参考功能。
- 真正的参考负向对照等黄金存在后做：改动一张截图/一个文本字段/一个状态值，确认用例 `FAIL` 并保留 diff。
- 当前 `run --target reference` 和 `run --target candidate` 都输出 `BLOCKED`、退出码 2，不会永远返回成功。

## 7. 命令与统一入口

```powershell
# 列出 P0 用例
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-parity.ps1 -List -P0

# 比较器自检（合成 fixture，非参考）
python parity\run_parity.py selftest --out parity\results\B03-selftest.json

# 负向对照（合成）
python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-equal.json      # exit 0
python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-tampered.json   # exit 1

# 目标运行（当前应 BLOCKED，exit 2）
python parity\run_parity.py run --target reference --out parity\results\B03-reference-blocked.json
python parity\run_parity.py run --target candidate --out parity\results\B03-candidate-blocked.json
```

退出码：`0` 通过/列表成功；`1` 比较 FAIL；`2` BLOCKED；`3` 用法错误。

## 8. 环境/安全/隐私

- 只在可快照、尽量断网的隔离 VM/沙箱内运行参考；当前宿主没有（`docs/baseline.md`），不得直接运行未知构建。
- 不写真实账号、Token、Cookie、私有证书、用户数据到仓库或日志。
- 网络用例必须使用本地/隔离目标；不得连接真实第三方生产服务器做破坏性测试。
- 参考原件、截图、抓包只放 `evidence/`（被忽略），仓库只放清单/哈希/结论。

## 9. B03 阻塞与解除

**阻塞**：无可用隔离 VM/沙箱；只给了 JAR+JSON，缺 48 library、assets index/资源与启动器；无合法测试账号（如需要）。因此不能采集参考黄金，全部 15 条 P0 用例 `BLOCKED`。G3 未满足 → B03 状态 `BLOCKED`（不是 DONE）。

**解除后第一步**：按 `docs/baseline.md` §4 在隔离 VM 启动 → 用本策略建立环境冻结表 → 逐条采集黄金 → 3 次重跑 → 做真正负向对照 → 才能把用例从 `BLOCKED` 改状态。
