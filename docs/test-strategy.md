# B03 测试策略（等价性测试基座）

- 批次：B03；日期：2026-12-30
- 状态：**进行中**——2026-12-31 00:40 的 driver 已完成 3 次 startup/recovery 与 3 次 world-flow，**15 条 P0 中 12 条有黄金并 `UNTESTED`、3 条仍 `BLOCKED`**；G3 未满足。
- 依据：`prompts/03-parity-harness.md`、`docs/DEFINITION-OF-DONE.md`、`docs/EVIDENCE.md`。
- 本文件定义“如何测、如何比、容差、归一化”；§1 中带 EV 编号的是 2026-12-30 的实测值，未写 EV 的仍是待采集项。

## 1. 运行环境（参考基线）

| 项 | 值/规则 | 状态 |
| --- | --- | --- |
| 参考构建 | `ZeroDay.jar` SHA-256 `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`；`ZeroDay.json` SHA-256 `20C6291F…351E`（见 B01） | 已固定 |
| 运行时 | Java `jre1.8.0_481`；PCL2 2.13.1.1；进程 PID 27108，启动于 2026-12-30 22:36:44.569 +08:00 | EV-B03-005 |
| OS/架构 | Windows 10 Pro 10.0.19045 x64 | EV-B03-005 |
| DPI/缩放 | DPI 96，缩放 100% | EV-B03-005 |
| 窗口尺寸 | 客户区 854×480；外框 870×519；`lang:en_US`、`guiScale:2`、`fullscreen:false` | EV-B03-005 |
| 语言/区域 | `en_US`；时区 China Standard Time；culture en-US | EV-B03-005 |
| 字体 | 系统字体 + JAR 内 ZeroDay 字体；**字体文件哈希尚未采集** | 待采集 |
| 离线/联网 | 用户环境在线；只做了本地单人流程；未加入服务器 | 部分（符合“不测服务器”） |
| 测试账号 | 使用用户现有 PCL2 会话；未记录/未提交 username、UUID、Token；`Alts.txt`、`Friends.txt` 未读取 | 用户授权；证据已脱敏 |
| 数据目录 | `D:\Minecraft\.minecraft\versions\ZeroDay`（用户现有目录，**不是干净快照**）；assets index 1.8 存在；classpath 41 jar；`gameDir`/natives 同目录 | EV-B03-005 |
| 参考启动 | PCL2 2.13.1.1；22:36:44 启动；窗口标题 `ZeroDay B22.2`；hwnd 264262 | EV-B03-005/006 |

> 2026-12-30 用户明确授权“你可以通过pcl2启动游戏进行动态调试”。因此本表是**用户现有环境**的实测值，不是原计划的隔离 VM/干净快照；这不等于 B09 的干净机复现。证据见 `docs/runtime-observations.md`。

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

> B03 实测采集：窗口截图用 Win32 `PrintWindow`（整个游戏窗口）+ Windows.Media.Ocr（3× 放大）辅助识别；输入用 `PostMessage` 客户区坐标，不用系统级键鼠。见 `docs/runtime-observations.md` §2 与 `work/B03/`（忽略）脚本。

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
| 截图 | 同一 VM/DPI/字体/窗口尺寸/语言/主题下：默认要求**无可感知布局/内容差异**；拟用像素差比率阈值（建议 ≤0.1% + 人工复核）、并比较尺寸严格相等 | **阈值未冻结；不得用于 PASS**。一次同状态连拍（after-esc 与 after-rshift）字节相同；但样本不足 3 次 |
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
- 当前 12 条 `UNTESTED`（5 条 startup/world-flow 黄金 EV-B03-018；4 条元数据/模块/持久化黄金 EV-B03-009/014；2 条错误路径黄金 EV-B03-020/021；1 条模块切换黄金 EV-B03-024/025），3 条仍 `BLOCKED`（F-023-002、F-024-001/002，见 `docs/parity-matrix.md`）。
- B03 运行时观察见 `docs/runtime-observations.md`、EV-B03-005…017（只作定位；无 expected）与 EV-B03-018（driver + golden，可把相应 case 改 `UNTESTED`）；**不把任何 UNTESTED 写成 PASS**。
- **没有 `PASS` 或 `FAIL` 的功能结论**；B04 起候选实现才能产生实现结果。

## 6. 可重复与负向对照

- 参考基线稳定后需连续 **≥3 次** 从同一快照重跑；3 次状态一致才记为稳定通过；失败要保留原始证据。
- 每次运行写机器可读结果到 `parity/results/<UTC时间>-<target>-<case>.json`（或由 `--out` 指定）。
- **负向对照**（B03 已做，见 `evidence/B03-*.txt` / `EV-B03-001`）：比较器用合成 fixture（非参考黄金）验证：相等→`PASS`（退出 0）；篡改字段→`FAIL`（退出 1）；缺键→`FAIL`；容差内/外分别通过/失败。这只证明 harness 的失败检测有效，**不证明**任何参考功能。
- 真正的参考负向对照等黄金存在后做：改动一张截图/一个文本字段/一个状态值，确认用例 `FAIL` 并保留 diff。
- 注意：capture driver 已在 `parity/reference_driver.py` 独立实现并跑通（EV-B03-018），但 `run_parity.py run --target reference` 还没有接入该 driver，其闸门仍输出 `BLOCKED`、退出码 2。下一步需把它接上。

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

- 原计划只在可快照、尽量断网的隔离 VM/沙箱内运行参考；2026-12-30 用户明确授权“可以通过pcl2启动游戏进行动态调试”后，B03 在用户现有 PCL2 环境做了有限动态观察（`docs/runtime-observations.md`）。隔离 VM 仍是 3 次重跑/B09 的要求；未取得其它授权，没有加入服务器。
- 不写真实账号、Token、Cookie、私有证书、用户数据到仓库或日志。
- 网络用例必须使用本地/隔离目标；不得连接真实第三方生产服务器做破坏性测试。
- 参考原件、截图、抓包只放 `evidence/`（被忽略），仓库只放清单/哈希/结论。

## 9. B03 阻塞与解除（2026-12-30 22:53 更新）

**已部分解除**：用户提供了正在运行的 PCL2 2.13.1.1 与现有 ZeroDay 实例（与其 data：`D:\Minecraft\.minecraft`），并授权动态调试。B03 已实际启动到主菜单、进入 Select World、载入单人世界、用 RSHIFT 切换分类界面，并读取运行时 `Configuration.txt`（137 个模块名）。不再说“完全不能运行”。

**仍未满足 G3**：

1. 15 条 P0 用例的黄金（含 expected、容差、可重复采集）没有完成；`parity/cases/p0-cases.json` 仍全部 `status=BLOCKED`、`expected=null`。
2. `run --target reference` 的 capture driver 仍然没有实现/验证（它仍然只看 `OPENZERODAY_ISOLATED_VM` 这个闸门；不因手工观察而假 PASS）。
3. 参考基线没有“连续 3 次从同一快照”重跑；负向对照只做了合成 fixture，未做真实黄金对照。
4. 没有做干净快照/隔离环境；当前观察依赖用户现有目录与在线 PCL2 会话，不能当 B09 干净机复现。
5. 未完成设置编辑、模块开关、重启持久化、多人错误路径、世界改动持久化等 P0 分支。

B03 仍 `IN_PROGRESS`（不是 DONE）；B04 继续保持 `TODO`，不进入。下一步：把现有手工观察变成可重复 driver 与 15 条黄金，或如无法做到则逐条诚实 `BLOCKED`。

## 10. 受控快照重跑更新（2026-12-30 23:17，EV-B03-011…014）

- 已做：把用户 ZeroDay gameDir 复制到 `work/B03/runs/r9/game`（排除 `saves`、账号/好友/usercache）并用**无凭证模板**（`evidence/B03-launch-template.txt`，dummy 本地身份，`-Xmx8192m`，保留 `-noverify`）启动；标题 `ZeroDay B22.2` 出现用时 10.34 s、stdout `Startup took 16279ms`。
- **但正常启动路径失败**：标题后出现 `GuiMemoryErrorScreen`（stderr 的 NPE：`iekfwgtfyplv.D48aWJBX9cM:1217`）。click `Back to title screen` 后可恢复主菜单；随后 SINGLE PLAYER → 空 Select World → Create New World（默认 `New World`/`Survival`）→ 载入新世界；RSHIFT 打开 `Search ZeroDay x`（ClickGUI）；同一 gameDir 重启动后 Select World 仍显示 `New World … 11:15 … Survival Mode`。
- 因此可以建立“快照+恢复步骤”的**部分可重复观察**，但不能算“稳定正常启动”；`-Xmx8192m` 与 PCL 的 12288m 不一致；`Loaded 141 Modules` 与配置 137 个不一致。15 条 P0 的 expected/3 次重跑/真实负向对照仍未完成，B03 仍 `IN_PROGRESS`。

## 11. UI 进一步观察（2026-12-30 23:35，EV-B03-015…017）

- 恢复的主菜单 → SETTINGS 打开原版风格 options 屏（FOV、Video Settings、Controls、Chat Settings、Snooper Settings、Done 等，见 EV-B03-015）。
- 世界内按 RIGHT 展开 TabGUI 顶部 Render 分类，OCR 读到 `Hotbar ArrayList RearViewMirror HentaiExplorer Draw3DPlayer physics Search Dashboard CameraNoClip Trajectories No ...`（EV-B03-016）。
- 展开后 ENTER 和此前的 N 键均未观察到 `Configuration.txt` 变更；**不推断 toggle 无效**。F-023/F-024 的黄金仍缺；W/M etc 未测。

## 12. 2026-12-31 00:40：reference driver 与 5 条黄金（EV-B03-018）

- 新增 `parity/reference_driver.py` 和 `parity/tools/{capture_window,window_input,ocr_image,ocr_boxes}.ps1`。`probe` 自动：用无凭证模板启动快照；等 `ZeroDay B22.2` 标题；等 stdout `Startup took`；截图+OCR；若是 `GuiMemoryErrorScreen` 就自动点 OCR 找出的 `Back` 按钮；确认主菜单。`--world-flow` 继续：SINGLE PLAYER → Create New World → 进入世界 → RSHIFT 开/关 → RIGHT 展开 TabGUI。
- 实际运行：3 次 startup/recovery（`driver1..3`）与 3 次 world-flow（`driver-world1..3`）均 `OBSERVED`；标题 10.08–10.13 s、startup log 11589–13117 ms；6/6 出现 OOM 屏并恢复；3/3 从空存档新建世界并进世界，RSHIFT 开/关成功；2/2 在新增该步骤的 world-flow 里 RIGHT 展开 TabGUI。
- 5 条 P0 黄金（`T-F-001-001`、`T-F-003-001`、`T-F-020-001`、`T-F-020-002`、`T-F-041-001`）写入 `parity/cases/p0-cases.json`，状态 `UNTESTED`；汇总在 `parity/goldens/B03-startup-and-world.json`，原始运行摘要在 `parity/results/B03-reference-driver-runs.json`。
- 仍未满足 G3：`F-001-002` 缺依赖错误、`F-002` 元数据 golden、`F-023` 模块开关、`F-024` 设置编辑、`F-036` 集合/持久化、`F-041-002/003` 多人错误/重启持久化等 10 条仍 `BLOCKED`；无实现 PASS；`run_parity.py run` 未接 driver。OCR 有噪声且截图有动画，判定须截图复核。

## 13. 2026-12-31 18:27：两条错误路径黄金（EV-B03-020/021/022）

- **T-F-041-002 多人不可达**：快照副本 `servers.dat` 的 ip 等长替换为 `0.0.0.0:25565`（本地，原 hypixel.today 未访问）；恢复主菜单 → MULTIPLAYER → 选择 `Minecraft Server` → Join Server：0.8s `Connecting to the server... Cancel`；2.8s `Failed to connect to the server ... Connection refused ... Back to server list ... Reconnect`；stdout `Couldn't connect to server`、`Connection refused ... /0.0.0.0:25565`。`servers.dat` 首次手工写坏造成 EOFException 的尝试已弃用（用原始字节恢复后等长替换）。
- **T-F-001-002 缺依赖**：从无凭证模板的 classpath 移除 `guava-17.0.jar`，启动快照副本：25 s 内无 `ZeroDay B22.2` 窗口；stderr `java.lang.NoClassDefFoundError: com/google/common/collect/Lists`（`iekf.$jnicClinit:1008` → `Main.main:12`，Caused by `ClassNotFoundException`）；stdout 为空。driver 把未等到窗口报告为 `BLOCKED/timeout`；子进程已退出但退出码/耗时未采集。
- 黄金写入 `parity/goldens/B03-error-and-multiplayer.json`；`p0-cases.json` 两条转 `UNTESTED`；矩阵为 **11 UNTESTED / 4 BLOCKED / 0 PASS**。剩余 4 条：F-023-001/002 模块开关/持久化、F-024-001/002 设置编辑/持久化。

## 14. 2026-12-31 19:56：F-023-001 模块切换黄金（EV-B03-024/025）

- ClickGUI 是搜索框；`WM_CHAR` 未产生可见字符；`SetForegroundWindow` + 真实 `SendKeys('NoFall')` 出现结果 `Baritone`/`NoFall`。
- 点击 Baritone 结果行（客户区 (300,315)）→ ESC x2 → 右上 HUD OCR 出现 `Baritone`（截图 (783,33)）；再次点击切换回关闭（HUD 无 Baritone，仅左下聊天）。`Configuration.txt` 始终 false，说明是内存态。
- **T-F-023-001 转 `UNTESTED`**，黄金 `parity/goldens/B03-module-toggle.json`；矩阵 **12 UNTESTED / 3 BLOCKED / 0 PASS**。剩余：T-F-023-002（持久化）、T-F-024-001/002（设置编辑/持久化）。
- 附：TabGUI 交叉验证（Render → DOWN x3 RearViewMirror → RIGHT）观察到 HUD 出现 `RearViewMirror`；ENTER/SPACE 不在 TabGUI switch 中。配置持久化仍未触发（WM_CLOSE 28s / ESC 菜单 / Save and Quit 均未写文件）。

## 15. 2026-12-31：真实黄金负向对照（EV-B03-028）

- 复制真实黄金并篡改 `clickgui_module_toggle.after_enable.hud_top_right_ocr` 为 `TAMPERED-EXPECTED`；`compare` 返回 **FAIL (exit 1)**，pinned diff 见 `parity/results/B03-negative-golden.json`。此前只有合成 selftest；现在有真实黄金的负向对照。
- 仍未做 OCR/截图像素容差比较；比较的是 JSON 字段。此负向对照只覆盖 `B03-module-toggle.json` 一条真实黄金。

## 16. 2026-12-31 23:35：`run --target reference` 接入 reference driver（EV-B03-029）

- `run_parity.py run --target reference` 新增 `--template/--game-dir/--copy-from/--world-flow/--timeout/--driver-out`；`scripts/test-parity.ps1` 透传。无这些参数时仍 BLOCKED（不自动在宿主运行）。
- 实测一次 startup/recovery 探针：`result=OBSERVED`、exit 0（不是 PASS）；title 9.84s、`Startup took` 11746ms、OOM 屏自动点 Back、main menu reached。结果 `parity/results/B03-reference-driver-wired*.json`，原始截图/日志移到 `evidence/B03-wired1/`。
- 仅验证了 startup 捕获路径；case 仍不因此变为 PASS/UNTESTED 以外的状态；world-flow 的 wired 路径未单独重跑。

## 17. 2027-01-01 01:12：纠正 F-023-001 目标（EV-B03-030）

- 用户指出此前搜索 NoFall 但点击了 Baritone（另一个结果）。world18：搜索 NoFall → 点击 **NoFall 结果行**（客户区 (278,373)）→ ESC x2 → HUD 无 NoFall；重开再搜/再点 → HUD 中 NoFall 回到 (730,33)。Configuration.txt 仍 true（未落盘）。
- 已改写 parity/goldens/B03-module-toggle.json（SHA-256 $h）和 T-F-023-001 的 expected/tolerance；EV-B03-024 的 Baritone 观察标注为错误目标，不再作为本黄金依据。
