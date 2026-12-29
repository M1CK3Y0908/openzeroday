# B01 — 取证与基线

- **状态**：`DONE`
- **日期**：2026-12-29
- **一句话结论**：已用 SHA-256 固定用户放在仓库根目录的 `ZeroDay.jar` / `ZeroDay.json` 并完成静态身份识别；因无可用隔离 VM/沙箱且依赖闭包不完整，未运行参考客户端，运行基线以具体阻塞记录。参考对象固定 + 基线尝试记录满足 B01 退出条件。
- **上一批次**：B00 `DONE`
- **下一批次**：B02 静态侦察与解剖（`TODO`，前置 B01 `DONE` 已满足；本批没有开始 B02）

## 1. 输入与前置检查

- 参考构建：
  - `ZeroDay.jar`：59,798,279 B，SHA-256 `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`
  - `ZeroDay.json`：22,302 B，SHA-256 `20C6291F99251EF933F6F9C82DDEFB7268B5DE82D2258EA9F6E95D780832351E`
  - 用户提供的路径：仓库根目录 `F:\Projects\openzeroday\`；未附版本号/来源/授权信息。
- 前置批次：B00 `DONE`（`reports/B00-bootstrap.md`）。
- 开始前工作区：HEAD `c12b4e4`（B00 初始化提交），分支 `main`；`git status --short` 仅有 `?? ZeroDay.jar`、`?? ZeroDay.json`；无已跟踪文件改动。
- 处理：原件不动；复制到 `reference/`（忽略目录）；把根目录这两个文件名加入 `.gitignore`；未 `git add -f`；未在宿主机运行参考构建。

## 2. 完成内容

| 交付物 | 路径 | 说明 |
| --- | --- | --- |
| 参考构建清单 | `docs/reference-manifest.md` | 路径、大小/哈希、类型、来源说明、不可变性核对、已知不完整项 |
| 取证与身份识别 | `docs/intake.md` | 容器/运行时、产品名/版本/签名/许可证、置信度判断、URL 线索、混淆观察、已知/未知、后续实验 |
| 隔离启动基线 | `docs/baseline.md` | 环境、隔离设施探测、启动前提、待执行步骤、具体阻塞与解除条件；未运行的事实 |
| 证据索引 | `docs/evidence-index.md` | `EV-B01-001` … `EV-B01-008`（6 条 `[BIN]`、1 条 `[DOC]`、1 条 `[SPEC]`） |
| 批次报告 | `reports/B01-intake.md` | 本文件 |
| 只读检查脚本 | `tools/inspect_reference.py` | 仅读 ZIP 元数据/JSON 字段，不做解包、反编译或执行；输出哈希、JAR 结构、版本 JSON、内嵌描述符、身份线索 |
| 忽略规则 | `.gitignore` | 追加 `/ZeroDay.jar`、`/ZeroDay.json`，避免根目录参考原件误入库 |
| 状态/入口更新 | `STATUS.md`、`README.md` | B01 置 `DONE`；记录运行基线阻塞；B02 为下一可执行批次 |

## 3. 测试与证据（实际运行）

| 命令 | 实际结果摘要 |
| --- | --- |
| `python tools/inspect_reference.py hashes ZeroDay.jar ZeroDay.json reference/ZeroDay.jar reference/ZeroDay.json` | 4 行；根目录与 `reference/` 的两个哈希各自相同（JAR `136b1efe…ca12`，JSON `20c6291f…351e`），输出在 `evidence/B01-hashes.txt` |
| `python tools/inspect_reference.py jar reference/ZeroDay.jar` | entries 13,130（unique 13,130）；class 8,219；compressed 57,191,675；uncompressed 123,187,516；`testzip: None`；MANIFEST 仅 `Manifest-Version: 1.0`（无 `Main-Class`）；类 major `{49:10, 50:181, 51:227, 52:7800, 53:1}` |
| `python tools/inspect_reference.py version reference/ZeroDay.json` | `id=ZeroDay`、`mainClass=net.minecraft.client.main.Main`、`assets=1.8`、`javaVersion.majorVersion=8`；libraries 48；with artifact 44 / classifiers 5 / natives 5；`assetIndex=null`、`downloads={}` |
| `python tools/inspect_reference.py descriptors reference/ZeroDay.jar` | 5 个内嵌描述符均声明 ViaVersion `4.3.2-SNAPSHOT`（fabric 写 `GPL-3.0`）；根 `LICENSE` 为 GPLv3 文本 |
| `python tools/inspect_reference.py identity reference/ZeroDay.jar` | `assets/minecraft/ZeroDay/` 225 条目；模块分类常量 `ZERODAYS/GHOST/MEME/COMBAT/MOVEMENT/RENDER/PLAYER` 与 `store/intent/zerodevelop/...` 引用；URL 扫描见 ViaVersion / Mojang-Xbox / Spiget 19254 |
| `javap -p -classpath reference/ZeroDay.jar Start Updater net.minecraft.client.main.Main` 及 `javap -p -c … Start` / `… Updater` | `Start.main` 调用 `net/minecraft/client/main/Main.main`；`Updater.init()` 与 `a(String, byte[])` 仅 `return`；`Start` 用 `invokedynamic`，常量池含 `MutableCallSite`、`DES/CBC/PKCS5Padding`（输出在 `evidence/B01-javap.txt`） |
| 隔离设施探测（`Test-Path WindowsSandbox.exe`、`Get-VM`、`Get-Service`、`Get-Command`、`wsl --list --verbose`、注册表 Lxss） | 用户非管理员；Windows Sandbox 不存在；WSL 无已注册发行版；Hyper-V 服务 Running 但 `Get-VM` 报权限不足；无 docker/VBoxManage/vmrun/qemu。**未启动参考构建**。原始记录 `evidence/B01-environment.txt` |
| `python -m py_compile tools/inspect_reference.py` | 退出码 0 |
| `powershell -NoProfile -ExecutionPolicy Bypass -File ./scripts/check.ps1` | 通过（退出码 0）；输出：`OpenZeroDay repository check passed: 24 baseline files; 10 batch states; no forbidden tracked files.` |
| `git diff --check` | 退出码 0（只有 LF→CRLF 的提示，无空白错误） |
| `git ls-files` 扫描 `reference/`、`evidence/`、`work/` 及 `ZeroDay.jar`/`ZeroDay.json` | 无匹配（未跟踪原始构建或证据原件） |

未运行/失败项：

- **未运行参考客户端**：无启动日志、截图、窗口标题/尺寸、DPI、语言、主题、耗时或首屏观察；不存在 `[OBS]` 证据。原因见 §5 与 `docs/baseline.md`。
- 没有功能级自动化测试（B01 阶段没有实现、没有功能目录/矩阵）。

新增证据：`EV-B01-001` … `EV-B01-008`（详见 `docs/evidence-index.md`）。新增测试：无（B01 不做功能测试）。

## 4. 矩阵变化

B01 不产出功能目录与等价矩阵（`docs/feature-catalog.md`、`docs/parity-matrix.md` 尚不存在，属 B02/B03 范围），因此无矩阵状态变化。所有观察结论见 §3 与证据索引。

## 5. 风险、未知与计划外改动

- **运行基线阻塞**：当前宿主无可用隔离 VM/沙箱（非管理员，Windows Sandbox 不存在，WSL 无发行版，Hyper-V 无权限），按 `AGENTS.md` §3 未在宿主机运行。并且只有 JAR+JSON：48 个 library 不在仓库（4 个无 artifact）、`assetIndex=null`、`downloads={}`、没有启动器/assets 目录；没有合法测试账号。解除条件见 `docs/baseline.md` §5。
- 未知：产品精确版本、来源/授权、原始 OS/架构、能否启动、实际启动入口、账号/在线校验需求、菜单与功能行为、是否另有运行时保护。
- 静态观察到的风险：代码级重度混淆（字符串解密、随机类名）；内嵌 ViaVersion（GPL-3.0）等第三方组件，许可证义务待 B02 梳理；不能凭字符串出现就断定实际外联/行为。
- 计划外但为 B01 直接服务的改动：新增只读 `tools/inspect_reference.py`；`.gitignore` 追加两个根目录参考文件名；`README.md` 当前状态/文件地图更新为 B01 实际结果。未开始 B02（未解包/反编译/写实现）。
- 安全：没有账号/Token/Cookie/用户数据写入仓库或日志；未提交原件/证据原件。

## 6. 退出条件核对

- [x] B01 交付物齐全（reference-manifest、intake、baseline、evidence-index、报告、STATUS）
- [x] 参考对象已固定（SHA-256，原件与副本一致；原件未修改）
- [x] 基线尝试已记录（具体阻塞 + 复现命令 + 下一步条件；未虚假声称启动成功）
- [x] 证据已登记、编号可追踪；未解决未知项已列出
- [x] `STATUS.md`、README 已按实际状态更新（B01 `DONE`，B02 `TODO`，运行基线阻塞）
- [x] 无原始构建/凭证/敏感数据入库；`git ls-files` 扫描无匹配
- [x] `scripts/check.ps1` 与 `git diff --check` 通过（实际运行）
- [x] 已提交并推送到 `origin/main`（见 §7）

## 7. Git

- 本批提交：`1f5da32ca1c3e321064c28b34890e927fe42b390` — `B01: inventory reference build and baseline`（9 files changed, 567 insertions(+), 7 deletions(-)）。
- 分支：`main`；远端 `origin` → `https://github.com/M1CK3Y0908/openzeroday`。
- 推送结果：成功。`git push origin main` 输出 `c12b4e4..1f5da32  main -> main`；`git ls-remote origin refs/heads/main` 返回 `1f5da32ca1c3e321064c28b34890e927fe42b390`。
- `git status --short`：提交前只有 9 个预期文件（`.gitignore`、`README.md`、`STATUS.md`、`docs/reference-manifest.md`、`docs/intake.md`、`docs/baseline.md`、`docs/evidence-index.md`、`reports/B01-intake.md`、`tools/inspect_reference.py`）。
- 收尾：本报告的 §7 在第一次提交后补记哈希/推送结果，形成第二个 `B01:` 提交并推送；工作区应为干净。
