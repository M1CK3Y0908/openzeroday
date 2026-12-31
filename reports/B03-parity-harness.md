# B03 — 等价性测试基座

- **状态**：`IN_PROGRESS`（2026-12-30 22:53 更新；§1–§7 是当日上午 `BLOCKED` 的记录，动态调试后的状态以 §8 为准）
- **日期**：2026-12-30
- **一句话结论**：已产出测试策略、差分 harness、15 条 P0 用例定义与初始矩阵（8/8 P0 覆盖；全部 `BLOCKED`、`expected=null`），并证明比较器会对合成篡改 `FAIL`；2026-12-30 晚间用户授权 PCL2 动态调试后取得部分 `[OBS]`（版本 `ZeroDay B22.2`、主菜单、Select World、进入单人世界、RSHIFT 分类界面、137 个运行时模块名），但**完整参考黄金仍 0 条**、没有 3 次重跑/真实负向对照，G3 未满足，B03 仍 `IN_PROGRESS`，不进入 B04。
- **上一批次**：B02 `DONE`
- **下一批次**：B04 `TODO`（前置 B03 `DONE` 未满足，不开始）

## 1. 输入与前置检查

- 前置：B02 `DONE`；参考 JAR SHA-256 `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`。B02 工作区已推送，开始 B03 前干净。
- 读取：`AGENTS.md`、`PLAN.md`、`STATUS.md`、`docs/architecture.md`、`docs/feature-catalog.md`、`docs/open-questions.md`、`docs/baseline.md`、`prompts/03-parity-harness.md`。
- 环境：同 `docs/baseline.md`：无可用隔离 VM/沙箱；缺 48 library、assets index/资源、启动器。**没有启动参考客户端**（也未在宿主机运行）。
- 将 B03 标 `IN_PROGRESS` 开始；结束时因 G3 未满足标 `BLOCKED`。

## 2. 完成内容

| 交付物 | 路径 | 说明 |
| --- | --- | --- |
| 测试策略 | `docs/test-strategy.md` | 环境/观察/比较/归一化/容差/用例规则/负向对照/命令/安全；环境字段仍 TBD |
| 初始等价矩阵 | `docs/parity-matrix.md` | P0 行 15 条，全部 `BLOCKED`；8/8 P0 覆盖；0 PASS |
| P0 用例定义 | `parity/cases/p0-cases.json` | 15 条 `T-F-###-###`（normal 8、error 2、boundary 1、persistence 4）；`expected=null` 不造假期望 |
| 差分 harness | `parity/run_parity.py` | `list` / `run --target reference|candidate` / `compare` / `selftest`；退出码 0/1/2/3 |
| 合成自检 fixture | `parity/selftest/*.json` | 仅合成数据，**不是参考黄金**，用于负向对照 |
| 结果 | `parity/results/B03-selftest.json`、`B03-reference-blocked.json`、`B03-candidate-blocked.json` | 实际运行输出：selftest PASS；reference/candidate BLOCKED |
| 使用说明 | `parity/README.md` | 命令、安全闸门、限制 |
| 统一入口 | `scripts/test-parity.ps1` | `-List -P0` / `-SelfTest` / `-Target reference|candidate` / `-Case` / `-Out` |
| 证据索引 | `docs/evidence-index.md` | 追加 `EV-B03-001…EV-B03-004`（全部 `[TEST]`） |
| 批次报告 | `reports/B03-parity-harness.md` | 本文件 |
| 状态 | `STATUS.md` | B03 `BLOCKED`（G3 未满足），B04 保持 `TODO` |

## 3. 测试与证据（实际运行）

| 命令 | 实际结果 |
| --- | --- |
| `python parity\run_parity.py list --priority P0` | 15 条 P0 用例；summary: total 15, by_status BLOCKED 15, normal 8 / error 2 / boundary 1 / persistence 4, 8 个 feature ids |
| `python parity\run_parity.py selftest --out parity\results\B03-selftest.json` | 退出 0；合成自检 `result=PASS`，equal_passes / tampered_fails / missing_key_fails / tolerance_accepts / tolerance_rejects 全 true（`EV-B03-001`） |
| `python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-equal.json` | 退出 0；`{"result":"PASS"}`（合成） |
| `python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-tampered.json` | 退出 1；`FAIL`，diff 为 `window.title...`（合成负向对照） |
| `python parity\run_parity.py run --target reference --out parity\results\B03-reference-blocked.json` | 退出 2；`result=BLOCKED`，15 条用例 blocked；reason “no confirmed isolated VM/sandbox…”（`EV-B03-002`） |
| `python parity\run_parity.py run --target candidate --out parity\results\B03-candidate-blocked.json` | 退出 2；`BLOCKED`，reason “candidate implementation does not exist yet (B04 has not started)”（`EV-B03-003`） |
| `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-parity.ps1 -Target reference -Out …` | 退出 2、同样 BLOCKED（统一入口有效） |
| `python -m py_compile parity\run_parity.py` | 退出 0（语法可编译） |
| `powershell -NoProfile -ExecutionPolicy Bypass -File ./scripts/check.ps1` | 通过（退出码 0） |
| `git diff --check` | 通过（退出码 0；仅 LF/CRLF 提示） |

未运行/失败项：

- **没有参考运行**：参考基线 0 次、没有截图/日志/窗口信息、没有 `[OBS]` 证据；15 条用例 `BLOCKED` 不是“通过”。
- **没有参考黄金**：`expected=null`；没有为任何 P0 写臆造期望。
- **没有真实参考负向对照**；只有合成 fixture 负向对照（EV-B03-001）。
- **参考采集 driver 未实现/未验证**；`run --target reference` 在隔离闸门打开后仍显式 `BLOCKED`（拒绝假装有 driver）。
- 没有做 3 次重复参考基线（无法启动）。
- 没有候选实现可驱动（B04 未开始）。

新增证据：`EV-B03-001…EV-B03-004`（均为 `[TEST]`）。新增测试：15 个 P0 用例定义（全部 BLOCKED）；合成比较器自检。

## 4. 矩阵变化

| 功能/用例 | 旧状态 | 新状态 | 依据 |
| --- | --- | --- | --- |
| `docs/parity-matrix.md` | 不存在 | 15 条 P0 用例，全部 `BLOCKED` | 无隔离环境/参考黄金（EV-B03-002） |
| P0 功能覆盖 | B02 仅有目录 | 8/8 P0 有用例定义（每条至少 1 normal） | EV-B03-004 |
| 参考基线/黄金 | 0 | 0（未采集） | EV-B03-002 |
| 负向对照（合成） | 无 | 比较器对篡改 `FAIL`（exit 1） | EV-B03-001 |

`PASS` 0 项；`FAIL`（对参考）0 项（因为未运行）；`BLOCKED` 15 项。

## 5. 风险、未知与计划外改动

- **阻塞未解除**：无隔离 VM/沙箱；缺 48 library、asset index/资源、启动器；无合法测试账号（若需要）。因此无法建立参考黄金，G3 未满足 → B03 `BLOCKED`，B04 不开始。
- 即使将来环境就绪，仍需实现并验证 reference capture driver（截图/窗口/日志/文件 I/O 的自动化）、截图比较（当前 `compare` 仅 JSON）与真实负向对照；这是 B03 剩余工作。
- 没有把推断写进期望；`parity/cases` 中 `expected` 全 null；`docs/test-strategy.md` 里的窗口尺寸/阈值等明确标为建议 TBD，不能当观测。
- 没有引入任何参考原件/截图到 git；`work/B02` 反编译产物仍被忽略。
- 安全：harness 的 `run --target reference` 有环境变量闸门，退出 2，不会默认启动未知构建。
- 计划外改动：新增 `scripts/test-parity.ps1`、`parity/**`；新增 `docs/test-strategy.md`、`docs/parity-matrix.md`；`docs/evidence-index.md` 追加 4 行。没有改实现代码。

## 6. 退出条件核对（G3）

- [x] `docs/test-strategy.md` 写出运行环境/观察/归一化/容差/安全（环境 TBD 如实标注）
- [x] `parity/` harness 支持 `--target reference|candidate`；返回码区分通过/失败/阻塞/用法错误
- [x] 15 条 P0 用例定义；8/8 P0 覆盖；编号/字段齐全
- [x] `docs/parity-matrix.md` 初稿，全部 P0 列出（当前 BLOCKED）
- [ ] **参考基线可重复通过**：未运行（BLOCKED）
- [ ] **参考黄金已采集**：0 条（BLOCKED）
- [ ] **真实负向对照**：未做（只有合成自检）
- [ ] **候选实现可被同一套测试驱动**：B04 未开始/无候选
- [x] 证据、报告、STATUS 已更新
- [x] 自检通过（check/diff）；提交并推送（见 §7）

**G3 未满足 → 状态 `BLOCKED`，不是 `DONE`。**

## 7. Git

- 本批提交：`506259ec18d23094f3b289bee7a3bc5f98ad6e02` — `B03: add parity harness and initial matrix`（17 files changed, 1273 insertions(+), 7 deletions(-)）。
- 分支/远端：`main` → `https://github.com/M1CK3Y0908/openzeroday`。
- 推送结果：成功。`git push origin main` 输出 `19570c1..506259e  main -> main`；`git ls-remote origin refs/heads/main` 返回 `506259ec18d23094f3b289bee7a3bc5f98ad6e02`。
- `git status --short`：提交前为 17 个预期文件（README、STATUS、evidence-index、open-questions、test-strategy、parity-matrix、parity/**、scripts/test-parity.ps1、报告）。
- 收尾：本报告 §7 在第一次提交后补记哈希/推送，形成第二个 `B03:` 提交并推送；工作区应为干净。

## 8. 2026-12-30 晚间更新：PCL2 动态调试（部分解除阻塞）

- 触发：用户明确说“你可以通过pcl2启动游戏进行动态调试”。据此使用正在运行的 **Plain Craft Launcher 2 2.13.1.1** 与用户现有 ZeroDay 实例。**不是隔离 VM/干净快照**；证据边界见 `docs/runtime-observations.md`。
- 环境实测（EV-B03-005）：Windows 10 Pro 10.0.19045 x64；Java `jre1.8.0_481`；PCL2 2.13.1.1；java PID 27108，启动 22:36:44.569 +08:00；窗口标题 `ZeroDay B22.2`；hwnd 264262；客户区 854×480；DPI 96（100%）；`en_US`；`guiScale=2`；assets index 1.8 存在；classpath 41 jar。启动命令行含凭证，证据只保留 `<redacted>`；`Alts.txt`/`Friends.txt` 未读。
- 动态观察（EV-B03-006…008）：用 `PrintWindow` 截图、`Windows.Media.Ocr` 辅助识别，`PostMessage` 窗口消息交互（不用系统级键鼠）。
  - 22:47 主菜单：OCR 见 `SINGLE PLAYER`、`MULTIPLAYER`、`ZeroDay B22.2`；`evidence/B03-zero-day-window.png`。
  - 点击 SINGLE PLAYER → Select World：见世界条目、`Creative Mode, Cheats`、`Play Selected World`、`Create New World` 等；`evidence/B03-after-click-singleplayer.png`。
  - 选中世界行 → Play Selected World → 载入世界；OCR 见 `Render / Movement / Combat / Player / ZeroDays / Ghost / Memes` 分类列表、`PING@FPS`、`IRC {Not connected}`；`evidence/B03-in-world-2.png`。
  - 世界内 RSHIFT(VK 161) 切到 `Search ZeroDay x` 画面，再按一次恢复分类列表（`evidence/B03-in-world-3-rshift.png`、`…-4-rshift2.png`）；与 `Configuration.txt` 的 `ClickGUI.keyBind=54`（LWJGL KEY_RSHIFT）一致。未能完全区分 TabGUI/ClickGUI 控件，Movement 分类点击未确认展开。
- 运行时配置（EV-B03-009/010）：`ZeroDay/Configuration.txt` 为 `{"modules":[...]}`，**137 个模块、292 个 settings**；16 个 toggled=true（快照，不一定是默认）；15 个非零 keyBind；`Settings.json` 458 行 `section:key:value`；`ClickGUI.txt` 分类坐标；`Status.txt`=`true`；`Modules.txt`/`Removed.json` 0 B；`ZeroDevelop/Module 1.txt` 文本存在。完整模块表生成在 `docs/runtime-module-catalog.md`（从配置只读摘要，非源码/非逐项 UI 确认）。
- 新增证据：`EV-B03-005`…`EV-B03-010`（`[OBS]`）；新增文档 `docs/runtime-observations.md`、`docs/runtime-module-catalog.md`；更新 `docs/test-strategy.md`、`docs/parity-matrix.md`、`docs/feature-catalog.md`、`docs/open-questions.md`、`docs/baseline.md`、`README.md`、`STATUS.md`。
- **仍未满足 G3**：15 条 P0 黄金完整采集 0 条、expected 仍 null；3 次重跑 0；真实黄金负向对照 0；`run --target reference` 的 capture driver 未实现/未验证；设置编辑、模块开关、重启持久化、多人错误路径、世界写入后重启等分支未测；非隔离环境不能替代 B09 干净机复现。**不能把 B03 改 `DONE`，也不能进入 B04。**
- 下一步：把已获得的手工观察做成可重复 reference driver 与逐用例 expected（记录容差），或逐条如实 `BLOCKED`；做连续 3 次与真实负向对照；再判 G3。未完成前保持 `IN_PROGRESS`。

## 9. Git（动态观察更新）

- 动态观察提交：`a522ee799811a24c2e4e287676b0eee317b8c5e4` — `B03: capture PCL2 runtime observations`（12 files changed, 303 insertions(+), 40 deletions(-)）。
- 推送：`git push origin main` 成功（`e8328a5..a522ee7  main -> main`）；`git ls-remote origin refs/heads/main` 返回 `a522ee799811a24c2e4e287676b0eee317b8c5e4`。
- 自检：`scripts/check.ps1` 通过（24 baseline files; 10 batch states; no forbidden tracked files）；`git diff --check` 通过。
- 收尾：本 §9 的哈希/推送补记形成紧随其后的 `B03:` 记录提交；最终 `git status --short` 应为空，`scripts/check.ps1 -RequireClean` 应通过。

## 10. 2026-12-30 23:13–23:17 受控快照重跑（EV-B03-011…014）

- 快照 r9：`D:\Minecraft\.minecraft\versions\ZeroDay` 的副本，排除 `saves/`、`Alts.txt`、`Friends.txt`、`usercache.json`（272 个文件）。用无凭证模板（`evidence/B03-launch-template.txt`；dummy local identity、`-Xmx8192m`、保留 `-noverify` 等）启动 javaw；这是非隔离的用户宿主环境。
- **正常启动仍有缺陷**：第一次 r9 启动 pid 24268，标题 `ZeroDay B22.2` 在 10.34 s 出现，stdout `Loaded 141 Modules`、`Startup took 16279ms`；随后画面是 `GuiMemoryErrorScreen`（“Out of memory! …”）。stderr 是 NPE：`iekfwgtfyplv.D48aWJBX9cM(…:1217)` ← `NiUQ…(684)` ← `gMZV…(1225)` ← `Main.main(6)`；bytecode 5102 指向 `this.wY1IDyjPF62jednNIZZa.isUsingItem()`。
- **恢复后可操作**：PostMessage 点击 `Back to title screen`（客户区 242,402）→ 主菜单；SINGLE PLAYER → 空 Select World → Create New World（默认 `New World`、`Survival`）→ 加载新世界 → 世界内 RSHIFT 出现 `Search ZeroDay x`（ClickGUI）。
- **持久化/重启动**：WM_CLOSE 后窗口销毁但 PID 24268 仍存活 >40 s（随后强杀）；`saves\New World\level.dat` 610 B。用同一 r9 gameDir 重启 pid 3288：标题 10.33 s、`Startup took 13108ms`，再次同一 OOM 界面；click Back → SINGLE PLAYER → Select World 仍显示 `New World … 11:15 … Survival Mode`。
- **仍未满足 G3**：15 条 P0 仍全部 `BLOCKED`、`expected=null`；没有 3 次独立稳定运行、没有真实黄金负向对照、`run --target reference` driver 未实现。`-Xmx8192m` 与 PCL 的 12288m 不同；`Loaded 141 Modules` 与配置 137 个不一致；`NoFall` 的 N 键未观察到配置变化。**B03 仍 `IN_PROGRESS`，B04 仍 `TODO`。**
- 新增证据 `EV-B03-011`…`EV-B03-014`（`[OBS]`），证据日志/截图在 `evidence/B03-r9-*`；更新 `docs/runtime-observations.md` §5、`docs/test-strategy.md` §10、`docs/parity-matrix.md`、`docs/evidence-index.md`、`STATUS.md`、`README.md`。

## 11. Git（快照重跑更新）

- 提交：`1777eb6a93ce8f891a9f3c1b6ce6c95d3c613b0e` — `B03: add controlled snapshot relaunch observations`（7 files changed, 33 insertions(+), 3 deletions(-)）。
- 推送：`87f794e..1777eb6  main -> main`；`git ls-remote origin refs/heads/main` 返回 `1777eb6a93ce8f891a9f3c1b6ce6c95d3c613b0e`。
- 自检：`scripts/check.ps1` 通过；本 §11 的补记形成紧随其后的 `B03:` 记录提交并再推送；最终 `git status --short` 为空。

## 12. 2026-12-30 23:35 进一步 UI 观察（EV-B03-015…017）

- 恢复主菜单 → SETTINGS：打开原版风格 options 画面，OCR 有 FOV、Skin Customization...、Music & Sounds...、Video Settings...、Language..、Resource Packs..、Realms、Notifications: ON、Super Secret Settings..、Broadcast Settings...、Controls...、Chat Settings...、Snooper Settings...、Done；未改值（EV-B03-015）。
- 世界内 RIGHT：TabGUI 的顶部 Render 分类展开，OCR 读到 `Hotbar ArrayList RearViewMirror HentaiExplorer Draw3DPlayer physics Search Dashboard CameraNoClip Trajectories No ...`（EV-B03-016）。这是模块→分类的第一条运行时线索；完整映射仍未知。
- 展开后 ENTER：`Configuration.txt` 的 16 个 toggled 名单与 mtime 均未变；此前 N（NoFall keyBind=49）同样未变。**不能推断 toggle 无效**（可能退出时保存）。F-023/F-024 仍无黄金（EV-B03-017）。
- 证据：`evidence/B03-r9-settings-screen.png`、`B03-r9-tabgui-before-arrow.png`、`B03-r9-tabgui-expanded.png`、`B03-r9-tabgui-after-enter.png`、`B03-r9-more-ui-notes.txt`、`B03-r9-stdout-settings.log`。状态仍 `IN_PROGRESS`、15 条仍 `BLOCKED`。

## 13. Git（SETTINGS/TabGUI 观察）

- 提交：`341f41622589705c2272bf15f68c8ccead2392c4` — `B03: record settings and TabGUI observations`（5 files changed, 23 insertions(+)）。
- 推送：`1d6a39d..341f416  main -> main`；本 §13 补记形成紧随其后的记录提交并再推送；最终工作区应为空。

## 14. 2026-12-31 00:40：reference driver 落地，5 条 P0 黄金（EV-B03-018）

- 新增 `parity/reference_driver.py` + `parity/tools/{capture_window,window_input,ocr_image,ocr_boxes}.ps1`。`probe`：快照启动 → 等 `ZeroDay B22.2` 标题 → 等 stdout `Startup took` → 截图/OCR → 如果 `GuiMemoryErrorScreen` 就自动点 OCR 找到的 `Back` 按钮 → 确认主菜单。`--world-flow`：SINGLE PLAYER → Create New World → 进入世界 → RSHIFT 开/关 → RIGHT 展开 TabGUI。
- 实际结果：`driver1..3` 3 次 startup/recovery 全 `OBSERVED`（标题 10.09/10.09/10.09 s；startup log 12331/12995/11589 ms；3/3 是 OOM 屏并自动恢复主菜单）。`driver-world1..3` 3 次 world-flow 全 `OBSERVED`（3/3 从空存档创建 `New World`、进世界、RSHIFT 开/关；后两次新增 RIGHT 展开 TabGUI 且确认）。合并后标题 10.08–10.13 s、startup log 11589–13117 ms。
- 5 条 P0 黄金写入 `parity/cases/p0-cases.json` 并改状态 `UNTESTED`：`T-F-001-001`、`T-F-003-001`、`T-F-020-001`、`T-F-020-002`、`T-F-041-001`。汇总文件 `parity/goldens/B03-startup-and-world.json`、运行摘要 `parity/results/B03-reference-driver-runs.json`。
- `docs/parity-matrix.md` 由 cases 重新生成：5 `UNTESTED` / 10 `BLOCKED` / 0 PASS。`parity/README.md`、`docs/test-strategy.md` §12、`STATUS.md`、`README.md` 更新。
- **仍未满足 G3**：缺 F-001-002（缺依赖错误）、F-002（元数据 golden）、F-023（模块开关）、F-024（设置编辑）、F-036（集合/持久化）、F-041-002/003（多人错误/重启持久化）等 10 条；`run_parity.py run --target reference` 尚未接入 driver（仍 BLOCKED）；没有实现 PASS、没有真实黄金负向对照；OCR 有噪声、截图含动画，判定须截图复核；仍非隔离 VM（`-Xmx8192m`、dummy identity、NPE→恢复）。

## 15. Git（driver 与 5 条黄金）

- 提交：`b4455680d33f5021e32736743972f653da27cf0e` — `B03: add reference driver and capture five goldens`（15 files changed, 1026 insertions(+), 102 deletions(-)）。
- 推送：`454e5dc..b445568  main -> main`；`git ls-remote origin refs/heads/main` 返回 `b4455680d33f5021e32736743972f653da27cf0e`。
- 测试：`python parity\run_parity.py list --priority P0` → 15 条、by_status `{BLOCKED:10, UNTESTED:5}`、by_kind 保持 normal 8 / error 2 / boundary 1 / persistence 4；`selftest` → PASS（合成）；`py_compile` → 0；`scripts/check.ps1` → 通过。本 §15 补记形成紧随其后的记录提交并再推送。

## 16. 2026-12-31 01:01：用已有参考数据固化 4 条黄金（EV-B03-019）

- 新增 `parity/goldens/B03-modules-and-persistence.json`（SHA-256 `47E95598…65C5`），把已有参考数据固化为 4 条 P0 黄金：
  - `T-F-002-001`：`ZeroDay.json` 元数据（id=ZeroDay、mainClass=net.minecraft.client.main.Main、assets=1.8、assetIndex=null、java 8、48 libraries、downloads={}、minimumLauncherVersion=14、minecraftArguments）+ 运行时 classpath 41 jar。
  - `T-F-036-001`：运行时 Configuration.txt 的 137 个模块名、292 settings、16 toggled 快照、15 非零 keyBind、source SHA-256 5188E5F1…577A。
  - `T-F-036-002`：重启动后 Configuration.txt 字节不变（同 SHA-256）、137/292/16 同快照。**仅配置加载一致性，不是已开关模块的持久化测试。**
  - `T-F-041-003`：r9 创建 New World 后重启，Select World 仍显示 New World/Survival Mode；`level.dat` 610 B（来自 EV-B03-014 的流程）。
- 更新 `parity/cases/p0-cases.json`、重新生成 `docs/parity-matrix.md`：**9 `UNTESTED` / 6 `BLOCKED` / 0 PASS**。仍 `BLOCKED`：`T-F-001-002`（缺依赖错误）、`T-F-023-001/002`（模块开关/持久化）、`T-F-024-001/002`（设置编辑/持久化）、`T-F-041-002`（多人不可达错误）。
- 仍未满足 G3：6 条无黄金；`run_parity.py run` 未接 driver；没有实现 PASS、没有真实黄金负向对照。更新了 STATUS/README/parity README/test-strategy 的计数与缺口列表，新增 `EV-B03-019`。

## 17. Git（4 条追加黄金）

- 提交：`1acbadc2ec9556ae49f9610b2898f3a465102df3` — `B03: add metadata and persistence goldens`（9 files changed, 495 insertions(+), 40 deletions(-)）。
- 推送：`b963c41..1acbadc  main -> main`；`git ls-remote origin refs/heads/main` 应返回 `1acbadc2ec9556ae49f9610b2898f3a465102df3`。本 §17 补记形成紧随其后的记录提交并再推送。
- 当前状态：9 `UNTESTED` / 6 `BLOCKED` / 0 `PASS`；B03 仍 `IN_PROGRESS`，B04 仍 `TODO`。

## 18. 2026-12-31 18:27：两条错误路径黄金（EV-B03-020/021/022）

- **T-F-041-002 多人不可达**（EV-B03-020）：在 `work/B03/mp1/game` 快照副本把 `servers.dat` 的 ip 等长替换为 `0.0.0.0:25565`（本地；原 `hypixel.today` 未访问）；keep-alive driver 恢复主菜单，click MULTIPLAYER → 选择 `Minecraft Server` → Join Server；0.8s `Connecting to the server... Cancel`，2.8s `Failed to connect to the server ... Connection refused ... Back to server list ... Reconnect`；stdout `Couldn't connect to server` / `Connection refused ... /0.0.0.0:25565`。之前一次手写坏 NBT 的 EOFException 尝试已弃用、用原始字节恢复后等长替换。
- **T-F-001-002 缺依赖**（EV-B03-021）：从模板 classpath 移除 `guava-17.0.jar` 启动快照副本 → 25 s 无 `ZeroDay B22.2` 窗口；stderr `NoClassDefFoundError: com/google/common/collect/Lists`（`zeroday.iekfwgtfyplv.$jnicClinit(…:1008)` → `Main.main(…:12)`，Caused by `ClassNotFoundException`）；stdout 0 B。driver 把无窗口报告为 `BLOCKED/timeout`；子进程已退出但退出码/耗时未采。
- 黄金 `parity/goldens/B03-error-and-multiplayer.json`（SHA-256 `CBF73ECC…628E`），案例 `T-F-001-002`、`T-F-041-002` 转 `UNTESTED`。矩阵：**11 UNTESTED / 4 BLOCKED / 0 PASS**。剩余 4 条为 F-023-001/002 模块开关/持久化与 F-024-001/002 设置编辑/持久化。
- 新证据 `EV-B03-020`…`EV-B03-022`；更新 `docs/evidence-index.md`、`docs/test-strategy.md` §13、`docs/parity-matrix.md`、`STATUS.md`、`README.md`、`parity/README.md`。

## 19. Git（错误路径黄金）

- 提交：`065c551c09def6176c9c89e24757ad061855ac39` — `B03: add missing-dependency and multiplayer error goldens`（9 files changed, 140 insertions(+), 25 deletions(-)）。
- 推送：`a910eba..065c551  main -> main`；本 §19 补记形成紧随其后的记录提交并再推送。状态：11 `UNTESTED` / 4 `BLOCKED` / 0 `PASS`。

## 20. 2026-12-31 19:05：F-023/F-024 交互尝试记录（EV-B03-023）

- world4：TabGUI 展开后 DOWN+ENTER、SPACE、WM_CLOSE 均未改变 `Configuration.txt`（16 toggled 名单/mtime/哈希）。
- world5：RSHIFT → ClickGUI 搜索框 → 点击 (254,446) → WM_CHAR 输入 `NoFall`（OCR 占位消失）→ 多轮 RSHIFT/RIGHT；按 L（Sprint keybind=38）与 `[`（PlayerESP keybind=26）各等 2s 后配置仍不变（SHA-256 5188E5F1…577A）。
- 没有形成 F-023/F-024 黄金；不能据此判断输入有效/无效。新增 `EV-B03-023` 与 `docs/runtime-observations.md` §7；矩阵仍 11 UNTESTED / 4 BLOCKED / 0 PASS。B03 仍 `IN_PROGRESS`。

## 21. Git（F-023/F-024 尝试记录）

- 提交：`f23d4d58d7a0bbcb6f4de1e7b9cdb5f2672f7774` — `B03: record F-023 F-024 interaction attempts`（3 files changed, 13 insertions(+)）。
- 推送：`a63727a..f23d4d5  main -> main`；本 §21 补记形成紧随其后的记录提交并再推送。

## 22. 2026-12-31 19:56：F-023-001 模块切换黄金（EV-B03-024/025）

- **ClickGUI 搜索输入**：`WM_CHAR` 不行；`SetForegroundWindow` + 真实 `SendKeys('NoFall')` 后出现 `Baritone` / `NoFall` 两个结果（OCR）。点击 Baritone 结果行（客户区 (300,315)）→ ESC x2 → 右上 HUD 出现 `Baritone`（box (783,33,78,15)）；第二次点击 + ESC x2 后 HUD 中消失（仅左下聊天 `Cbaritone]`）。`Configuration.txt` 仍 `Baritone toggled=false`，切换只在内存生效。
- **TabGUI 交叉验证**：Render 列表顺序 `Gui, Hotbar, ArrayList, RearViewMirror, …`；DOWN x3 高亮 y248（RearViewMirror），RIGHT 后 HUD `(712,33)` 出现 `RearViewMirror`。静态确认 TabGUI 只处理 UP/DOWN/RIGHT/LEFT（ENTER/SPACE 无 case）。
- 新增 `parity/goldens/B03-module-toggle.json`（SHA-256 `9F1701FE…C82AF`）；`T-F-023-001` 转 `UNTESTED`；矩阵 **12 UNTESTED / 3 BLOCKED / 0 PASS**。剩余 `T-F-023-002`（模块持久化）、`T-F-024-001/002`（设置编辑/持久化）。
- 持久化未取得：Baritone ON（HUD 已验证）后 WM_CLOSE 等 28s、ESC 菜单、Save and Quit 均未改 Configuration.txt（同 SHA 5188E5F1…577A）。新增 `EV-B03-024`（OBS）、`EV-B03-025`（TEST），更新 `docs/evidence-index.md`、`docs/runtime-observations.md` §8、`docs/test-strategy.md` §14、`docs/parity-matrix.md`、STATUS/README/parity README。

## 23. Git（模块切换黄金）

- 提交：`85144763cc609251a72e35c34e7ab1841d8e3433` — `B03: add module toggle golden via ClickGUI search`（10 files changed, 160 insertions(+), 18 deletions(-)）。
- 推送：`23e290a..8514476  main -> main`；本 §23 补记形成紧随其后的记录提交并再推送。状态：12 `UNTESTED` / 3 `BLOCKED` / 0 `PASS`。
- 清理：CFR 遗留的未跟踪 `--log=ERROR/` 解包目录已移到 ignored `work/B03/cfr-log-error-extracted/`；未入库。

## 24. 2026-12-31 20:47：F-024 设置面板发现（EV-B03-026，未取得黄金）

- world12：`NoFall` 搜索后**右键** Baritone 结果 → 打开设置面板（OCR：`Player / Baritone / … Break / Allow Sprint / … Assume Jesus`）；`Settings.json` 有 `Baritone:Allow Break:true`、`Allow Sprint:true`、`Assume Jesus:false`（SHA AC963D99…18E6，mtime 2026-12-30 22:58:07）。
- 左键点 `Assume Jesus` 标签 (470,420)：`Settings.json` 不变，截图 OCR/像素计数无可验证变化（“w” 差异为 OCR 噪声），ESC x2 后仍不变 → **无编辑黄金**。world11 的 world-flow `PARTIAL`（in-world 已 Game menu），弃用；world12 OBSERVED。
- 新增 `EV-B03-026`、`docs/runtime-observations.md` §9，证据 `evidence/B03-f24-settings-notes.txt`/`B03-f24-settings-panel.png`/`B03-f24-after-click-assume-jesus.png`/`B03-f24-Settings.json`。矩阵保持 12 UNTESTED / 3 BLOCKED / 0 PASS。

## 25. Git（F-024 设置面板记录）

- 提交：`7cca3c2f066bbc3c3ffbb95eb3911abdb45db248` — `B03: record F-024 settings panel discovery`（3 files changed, 15 insertions(+)）。
- 推送：`5c014d9..7cca3c2  main -> main`；本 §25 补记形成紧随其后的记录提交并再推送。状态：12 `UNTESTED` / 3 `BLOCKED` / 0 `PASS`。

## 26. 2026-12-31 22:36：F-024 复选框即时反馈（EV-B03-027，未完成黄金）

- world14：设置面板中 `check.png` 模板定位复选框（截图 (416,248..258)）；点击客户区 (422,222) 后该框亮像素 280→77，勾选消失（`Allow Break` 内存态 true→false）；`Settings.json` 仍 true（同 hash/mtime）。再次点击两次并移开鼠标仍 77/78/76，未能恢复 → **T-F-024-001 黄金未完成**。另定位 gear.png 1.0 @ (594,290)、expand.png .952 @ (602,217)。
- 新增 `EV-B03-027`、`docs/runtime-observations.md` §10、证据 `evidence/B03-f24-checkbox-notes.txt`/`B03-f24-checkbox-before.png`/`B03-f24-checkbox-after.png`。矩阵保持 12 UNTESTED / 3 BLOCKED / 0 PASS；B03 仍 `IN_PROGRESS`。

## 27. Git（F-024 复选框反馈记录）

- 提交：`824eab7cf07621abb3b378b1a95a7cab32fbe865` — `B03: record F-024 checkbox feedback observation`（3 files changed, 13 insertions(+)）。
- 推送：`a79c428..824eab7  main -> main`；本 §27 补记形成紧随其后的记录提交并再推送。状态：12 `UNTESTED` / 3 `BLOCKED` / 0 `PASS`。

## 28. 2026-12-31：真实黄金负向对照（EV-B03-028）

- 把真实黄金 `parity/goldens/B03-module-toggle.json` 复制到 ignored `work/B03/negative-golden-tampered.json`，篡改 `clickgui_module_toggle.after_enable.hud_top_right_ocr` 为 `TAMPERED-EXPECTED`。
- `python parity\run_parity.py compare --expected parity\goldens\B03-module-toggle.json --actual work\B03\negative-golden-tampered.json` → **exit 1 / FAIL**，diff 字段 `clickgui_module_toggle.after_enable.hud_top_right_ocr`；结果写入 `parity/results/B03-negative-golden.json`（SHA-256 `9B548107…5A02`）。
- 新增 `EV-B03-028`，更新 `docs/test-strategy.md` §15、`parity/README.md`。矩阵仍 12 `UNTESTED` / 3 `BLOCKED` / 0 `PASS`；B03 仍未 `DONE`（G3 未满足：F-024 两条与 F-023-002 无黄金、`run --target reference` 未接入 driver、OCR/截图容差未做）。

## 29. Git（真实黄金负向对照）

- 提交：`bae91c69a841ebed03957a637b5a63d652e5c2e4` — `B03: add real golden negative control`（5 files changed, 19 insertions(+), 1 deletion(-)）。
- 推送：`d83e227..bae91c6  main -> main`；本 §29 补记形成紧随其后的记录提交并再推送。

## 30. 2026-12-31 23:35：`run --target reference` 接入 reference driver（EV-B03-029）

- `parity/run_parity.py run --target reference` 支持 `--template/--game-dir/--copy-from/--world-flow/--timeout/--driver-out`，调用 `parity/reference_driver.py probe`；`scripts/test-parity.ps1` 透传这些参数。无 `--template/--game-dir` 时仍 BLOCKED。
- 实际跑一次 startup/recovery wired 探针：`result=OBSERVED`、exit 0（capture 成功，**不是 PASS**）；`title_appeared_seconds=9.84`、`startup_log_ms=11746`、OOM→自动恢复→main menu。结果 `parity/results/B03-reference-driver-wired.json` / `.driver.json`；原始截图/日志移入 `evidence/B03-wired1/`（未入库）。
- 新增 `EV-B03-029`；更新 `parity/README.md`、`docs/test-strategy.md` §16。矩阵仍 12 `UNTESTED` / 3 `BLOCKED` / 0 `PASS`；B03 仍 `IN_PROGRESS`（3 条 P0 黄金仍未知；wired world-flow 未重跑；截图/OCR 容差比较仍未做）。

## 31. Git（reference driver 接入 harness）

- 提交：`500980a6d9453660c1862f169315d3d6daa27a01` — `B03: wire reference driver into run harness`（9 files changed, 323 insertions(+), 12 deletions(-)）。
- 推送：`38ef8df..500980a  main -> main`；本 §31 补记形成紧随其后的记录提交并再推送。

## 32. 2027-01-01 01:12：用户纠错——F-023-001 黄金改用 NoFall 结果（EV-B03-030）

- 用户指出“搜索 nofall 但点了其他（Baritone）”。此前 §22 的 Baritone 操作是错误目标；T-F-023-001 黄金已改写为 **NoFall 自身结果行**（截图标题框 (260,397)，客户区点击 (278,373)）。world18：点击后 HUD 无 NoFall，重开搜索且为空、再搜再点后 HUD OCR NoFall 回到 (730,33)；Configuration.txt 仍 true（内存态）。
- 改写 parity/goldens/B03-module-toggle.json（新 SHA-256 $h）和 case expected；新增 EV-B03-030、evidence/B03-nofall-* 截图/notes，docs/runtime-observations.md §11、docs/test-strategy.md §17。矩阵仍 12 UNTESTED / 3 BLOCKED / 0 PASS。EV-B03-024 的 Baritone 交互仅作错误目标记录。

## 33. Git（纠正 NoFall 目标）

- 提交：`78d3b1297db20464f6521801ccf6314a2808d256` — `B03: correct F-023-001 golden to NoFall target`（8 files changed, 88 insertions(+), 73 deletions(-)）。
- 推送：`fd53ebe..78d3b12  main -> main`；本 §33 补记形成紧随其后的记录提交并再推送。
