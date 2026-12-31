# B03 运行时观察（PCL2 动态调试）

- 批次/日期：B03，2026-12-30 22:36–22:53（Asia/Shanghai）。
- 授权与边界：用户在会话中明确说“你可以通过pcl2启动游戏进行动态调试”。因此本观察使用用户正在运行的 **Plain Craft Launcher 2（PCL2）2.13.1.1** 及其现有 ZeroDay 版本实例；这不是新建的隔离 VM，也不是干净快照环境。证据只记录脱敏元数据，不复制真实账号/Token；`Alts.txt`、`Friends.txt` 未读取。
- 证据编号：`EV-B03-005`…`EV-B03-010`（`docs/evidence-index.md`）。原件在本地被忽略的 `evidence/`。
- 读取本文件时必须同时看 `docs/test-strategy.md` 的环境表及其“未完成”说明：**这次观察部分解除了“完全不能运行参考”的阻塞，但没有满足 G3。**

## 1. 环境（EV-B03-005）

| 项 | 实测值 |
| --- | --- |
| OS | Windows 10 Pro 10.0.19045 x64 |
| Java | `C:\Program Files\Java\jre1.8.0_481\bin\java.exe`，1.8.0_481 |
| 启动器 | PCL2 2.13.1.1（`D:\Minecraft\Plain Craft Launcher 2.exe`） |
| 进程/窗口 | PID 27108，启动时间 22:36:44.569；标题 `ZeroDay B22.2`；hwnd 264262；响应正常 |
| 窗口 | 客户区 854×480；外框 870×519；DPI 96（100%） |
| 语言/显示 | `lang:en_US`、`guiScale:2`、`fullscreen:false` |
| 游戏目录 | `D:\Minecraft\.minecraft\versions\ZeroDay` |
| assets / libs | assets index `1.8`；`D:\Minecraft\.minecraft\libraries`（classpath 41 jar；原生路径 `…\ZeroDay-natives`） |
| 时区/区域 | China Standard Time；culture en-US |

完整脱敏环境记录：`evidence/B03-runtime-environment.txt`（`8CCEDB89…C67D`）。启动命令行中的 `--username/--uuid/--accessToken` 已替换为 `<redacted>`，未写入仓库。

**版本线索更新**：窗口标题直接给出 `ZeroDay B22.2`；这是运行时观察，不是从静态反编译推断的。

## 2. 交互时间线（EV-B03-006…EV-B03-008）

所有输入都是向游戏窗口 `PostMessage` 的客户端坐标事件（`WM_LBUTTONDOWN/UP`、`WM_KEYDOWN/UP`），没有系统级键鼠注入。截图用 Win32 `PrintWindow` 抓取整个游戏窗口（包含边框），用 Windows.Media.Ocr 做辅助文字识别；OCR 对小字号风格化字体并非权威。

1. **22:47 主菜单**：`B03-zero-day-window.png`（`F772A1F9…D29B6`）。OCR 读到 `ZeroDay 822.2 SINGLE PLAYER B22 … OINTENT 2022 MULTI PLAYE`，可确认主菜单存在 SINGLE PLAYER 与 MULTIPLAYER 文字入口和自绘 Logo。窗口标题为 `ZeroDay B22.2`。
2. **点击 SINGLE PLAYER**（客户区 156,240）→ **Select World** 画面（`B03-after-click-singleplayer.png`，`8180C9B3…B2CC`）。OCR 读到：`Select World`、`New …`、`Creative Mode, Cheats`、`Play Selected World`、`Create New World`、`Rename`、`Delete`、`Re-Create`、`Cancel`、`13:37`。
3. **Esc** 回到菜单区域（`B03-after-esc.png`）。在主菜单按 RSHIFT 未看到界面变化（`B03-after-rshift.png`；该次截图与 after-esc 字节相同）。
4. 再次进入 SINGLE PLAYER → 选中世界行 → 点击 **Play Selected World** → 载入世界（`B03-in-world-2.png`，`9DA2AE5A…79E1`）。OCR 读到分类列表 `Render / Movement / Combat / Player / ZeroDays / Ghost / Memes`，以及 HUD 的 `PING@FPS`、`12841`、`IRC {Not connected}`、时间 `10:51 PM`。
5. 在世界内按 **RSHIFT**（VK 161）后画面变为 `B03-in-world-3-rshift.png`（OCR：`ZeroDay 8222 Search ZeroDay x`）；再按一次 RSHIFT 又回到分类列表（`B03-in-world-4-rshift2.png`）。因此 **RSHIFT 切换一个带分类列表的游戏内界面**。`Configuration.txt` 中 `ClickGUI` 的 `keyBind=54`（LWJGL `KEY_RSHIFT`）与此一致；但仅凭 OCR 不能完全区分它属于 TabGUI 还是 ClickGUI，故此处只记为“RSHIFT 切换的界面”。
6. 点击 Movement 分类（客户区 66,173）后的 `B03-clickgui-movement.png` 没有出现明确不同的 OCR 结果；分类展开未确认。
7. 这些本地单人操作期间没有出现登录、授权或付费提示；没有加入任何服务器。

分步截图与 OCR 摘要：`evidence/B03-runtime-observations.txt`（`57938FEA…DBCA`）；全部 SHA-256 见 `evidence/B03-artifacts.sha256.txt`。

## 3. 运行时配置与模块（EV-B03-009 / EV-B03-010）

`D:\Minecraft\.minecraft\versions\ZeroDay\ZeroDay\` 下观察到：

- `Configuration.txt`（39,782 B，SHA-256 `5188E5F1…577A`）：`{"modules":[...]}`，**137 个模块**、292 个设置、63 个模块无设置；16 个模块 toggled=true；15 个模块有非零 keyBind（`ClickGUI=54`、`KillAura=19`、`PlayerESP=26`、`Tracers=26`、`Scaffold=33` 等）。详见 `docs/runtime-module-catalog.md` 与 `evidence/B03-runtime-module-list.txt`。
- `Settings.json`（10,996 B）：458 行 `section:key:value`；`Gui` 13、`Hotbar` 15、`ArrayList` 6、`ClickGUI` 10、`KillAura` 18、`Baritone` 23 等。
- `ClickGUI.txt`（212 B）：9 个分类 + `PROFILES` 的屏幕坐标（如 `RENDER:470:12:false`、`MOVEMENT:280:69:false`）。
- `Status.txt` = `true`；`Modules.txt`、`Removed.json` 为 0 B；`ZeroDevelop/Module 1.txt` = `Action:Speed:0.0:Condition:TRUE`。
- 另见 `ZeroDay/Browser`、`ZeroDay/Configs`、`ZeroDay/ZeroDevelop`、`ZeroDay/Assets`、`ZeroDay/AutoBuild` 及 `ViaMCP/{ViaVersion,ViaBackwards,ViaRewind}` 配置。

摘要：`evidence/B03-runtime-config-summary.txt`（`3C90B05A…D26E`）。原始 `Configuration.txt`、`Settings.json` 等副本只在 `evidence/`；其中没有 token/password/secret 命中（扫描结果为 0）。

## 4. 这证明了什么、没证明什么

**证明（[OBS]）**：在用户授权的 PCL2 环境下，ZeroDay B22.2 真实启动到主菜单；SINGLE PLAYER 进入 Select World；可选中世界并载入单人世界；世界内 RSHIFT 可切换一个分类界面；运行时生成并读写上述配置文件；一次读到的配置包含 137 个命名模块与 292 个设置。

**没有证明**：

- 还没有完成 15 条 P0 用例的黄金采集。截图/文字/文件的冻结值、容差、重跑 3 次与真正负向对照都未完成。
- 没有测冷启动时间；没有做设置编辑、模块通过 GUI 开关、重启持久化、多人错误路径、世界写入后退出重进的持久化。
- 没有测描述/分类映射：137 个运行时名称与 152 个静态 `xbmi…` 子类的对应仍未闭合。
- 没有在隔离 VM/干净快照里复现；这是一次用户现有环境的观察，不能等同于“干净机器可复现”。
- OCR 有误读（例如 B22.2 被读成 822.2）；截图的全量视觉复核仍需要图像/人工。

因此 B03 仍是 `IN_PROGRESS`，不是 `DONE`；不得进入 B04。

## 5. 2026-12-30 23:13–23:17 更新：受控快照重跑（EV-B03-011…014）

- **快照 r9**：`D:\Minecraft\.minecraft\versions\ZeroDay` 的副本放到 `work/B03/runs/r9/game`，排除 `saves/`、`Alts.txt`、`Friends.txt`、`usercache.json`（272 个文件）。启动用**无凭证模板**（`evidence/B03-launch-template.txt`，username/uuid/accessToken/gameDir 占位符）：`javaw`、`-noverify` 保留、`-Xmx8192m`（与 PCL 的 12288m 不同）、`TestRunner`/全零 uuid/token=0 的本地身份。不是隔离 VM。
- **第一次 r9 启动**：窗口标题 `ZeroDay B22.2` 在 10.34 s 出现；stdout：`Loaded 141 Modules`、`Loading ZeroDay took 5594ms`、`Startup took 16279ms`。随后画面是 `GuiMemoryErrorScreen`（“Out of memory! …”），stderr 有 NPE：`iekfwgtfyplv.D48aWJBX9cM(…:1217)` ← `NiUQ…(684)` ← `gMZV…(1225)` ← `Main.main(6)`；bytecode 5102 处是 `this.wY1IDyjPF62jednNIZZa.isUsingItem()`（该字段为 null 时才 NPE）。**所以不是干净启动。**
- **可用恢复路径**：PostMessage click 客户区 (242,402) 的 `Back to title screen` → 主菜单（OCR：SINGLE PLAYER / MULTIPLAYER / SETTINGS）。
- **新建世界**：click SINGLE PLAYER → Select World 空列表 → click Create New World → 对话框（`World Name New World`、`Game Mode: Survival`）→ click 创建 → `Loading world / Building terrain` → 新世界内（坐标、PING/FPS、分类列表）。OCR 截图：`evidence/B03-r9-*.png`。
- **RSHIFT**：世界内 PostMessage VK 161 后出现 `Search ZeroDay x`（与 PCL 运行的 `B03-in-world-3-rshift.png` 同状态）；`NoFall` 的 N（keyBind=49）没有观察到 toggled/配置变化（不能断言模块键位无效）。
- **退出/重启动**：WM_CLOSE 后窗口被销毁但进程 >40 s 仍在（Responding=True、CPU≈371s），随后强杀；`saves\New World\level.dat` 610 B。用同一 r9 gameDir 重启（标题 10.33 s、`Startup took 13108ms`）再次遇到同一 OOM 界面；点 Back 后 SINGLE PLAYER → Select World 仍显示 `New World … 11:15 … Survival Mode`（**世界持久化**）。
- 未解决：NPE/OOM 的根因（字段为何为 null；是 dummy 身份/堆参数/客户端 bug 未定）；`Loaded 141 Modules` 与配置里的 137 个不一致；没有 3 次独立稳定运行，也没有真实黄金负向对照。G3 仍未满足，15 条用例状态不变。

## 6. 2026-12-30 23:32–23:35：SETTINGS 与 TabGUI 展开（EV-B03-015…017）

- r9 重启动并恢复主菜单后，click SETTINGS（客户区 257,395）→ 原版风格 settings 屏：OCR 有 `FOV`、`Skin Customization...`、`Music & Sounds...`、`Video Settings...`、`Language..`、`Resource Packs..`、`Realms`、`Notifications: ON`、`Super Secret Settings..`、`Broadcast Settings...`、`Controls...`、`Chat Settings...`、`Snooper Settings...`、`Done`（`evidence/B03-r9-settings-screen.png`）。未修改任何选项。
- Esc 退出设置 → 重新进入 New World → 世界内按 **RIGHT（VK 0x27）**：TabGUI 顶部的 Render 分类展开，OCR 新增 `Hotbar ArrayList RearViewMirror HentaiExplorer Draw3DPlayer physics Search Dashboard CameraNoClip Trajectories No ...`（`evidence/B03-r9-tabgui-expanded.png`）；按 RIGHT 前只有分类+HUD。
- 展开后按 **ENTER（VK 0x0D）**：截图类型未变，`Configuration.txt` 的 16 个 toggled 名单前/后相同且 mtime 仍为 2026-11-07；此前的 `N`（NoFall keyBind=49）也未观察到变化。**不能据此说 toggle 无效或有效**（可能退出时才保存/ENTER 并非 toggle）。F-023/F-024 仍无黄金。

## 7. 2026-12-31 18:57–19:05：F-023/F-024 交互尝试（EV-B03-023，未形成黄金）

- world4：TabGUI 展开后 PostMessage DOWN(VK40)+ENTER(VK13)、后 SPACE(VK32)、再 WM_CLOSE；`Configuration.txt` 的 16 toggled 名单、mtime、SHA-256 全都不变。世界截图/日志仅保留在 `work/B03/driver-world4`。
- world5：RSHIFT 打开 ClickGUI（OCR `ZeroDay 8222 HA! Search ZeroDay x`）→ click 客户区 (254,446) → 用 WM_CHAR 输入 `NoFall`（OCR 里 Search 占位文本消失，但未看到可确认的搜索文本）→ RSHIFT、RIGHT 等多次切换。此后按 L（VK76，Sprint keybind=38）、`[`（VK219，PlayerESP keybind=26）各等 2 秒，配置仍不变（同 SHA 5188E5F1…577A，mtime 2026-11-07 11:48:17）。
- **结论**：没有验证到模块开关或设置编辑，F-023（2 条）与 F-024（2 条）仍 `BLOCKED`；不能据此断言输入无效/键位错误——选择状态、保存时机、正确键序仍未知。详见 `evidence/B03-f23-f24-attempts.txt`。

## 8. 2026-12-31 19:47–19:56：模块切换成功（EV-B03-024/025）

- **关键突破**：`WM_CHAR` 不能把字打到 ClickGUI 搜索框（占位消失但无可见字符）；`SetForegroundWindow(hwnd)` + `[System.Windows.Forms.SendKeys]::SendWait('NoFall')` 后，结果出现 `Baritone`（Enables chat interface with Baritone path-finding API）与 `NoFall`（Dont take fall damage.）。搜索框点击位置客户区 (400,448)。
- **ClickGUI 切换路径**：点击 Baritone 结果行（客户区 (300,315)）→ ESC x2（第一次离开搜索框/清焦点，第二次关闭 ClickGUI）→ 右上角 HUD OCR 出现 `Baritone`（box (783,33,78,15)）；再次搜索点击 Baritone → HUD 不再包含 Baritone（仅左下聊天消息 `Cbaritone]`）。`Configuration.txt` 始终 `Baritone toggled=false`（同 SHA 5188E5F1…577A，mtime 未变）→ 切换只在内存生效。
- **TabGUI 交叉验证**：Render 模块列表 OCR 顺序为 `Gui, Hotbar, ArrayList, RearViewMirror, HentaiExplorer, …`（x≈178，y=170..430）。world9 中 DOWN x3 高亮 y248=RearViewMirror，再 RIGHT 后右上 HUD 在 `(712,33)` 出现 `RearViewMirror`；world10 中已切回。**ENTER/SPACE 不是 TabGUI 按键**（静态 switch 仅 200/208/205/203）。
- **持久化仍 BLOCKED**：Baritone 确为 ON 后 WM_CLOSE 并等 8s+28s、ESC 菜单/关闭、Save and Quit 都没有改写 `Configuration.txt`。T-F-023-002 仍 `BLOCKED`；F-024 设置编辑尚未尝试。
- 黄金：`parity/goldens/B03-module-toggle.json`（T-F-023-001）；案例转 `UNTESTED`；矩阵 **12 UNTESTED / 3 BLOCKED / 0 PASS**。备注见 `evidence/B03-f23-golden-notes.txt`。

## 9. 2026-12-31 20:39–20:47：F-024 设置面板发现（EV-B03-026，未取得编辑黄金）

- world12：ClickGUI 搜索 `NoFall` → **右键** Baritone 结果行（客户区 (300,315)）打开设置面板；OCR 看到 `Player / Baritone / Break / Allow Sprint / Assume Jesus` 等。
- `Settings.json` 对应键：`Baritone:Allow Break:true`、`Baritone:Allow Sprint:true`、`Baritone:Assume Jesus:false`（SHA AC963D99…18E6，mtime 2026-12-30 22:58:07；与 D: 相同）。
- 左键点击 `Assume Jesus` 标签（客户区 (470,420)）：文件仍 false，hash/mtime 不变；截图 OCR 与像素计数未发现实质变化（“w” 差异是 OCR 噪声，前后 bright=57）。ESC x2 后文件仍不变 → **设置编辑/即时反馈尚未验证**。
- 下一次需找到实际控件点击区（不是标签）或清空搜索框后重开面板确认状态；未清空搜索框时重开，结果含 AntiAFK/Armor/Baritone，右键 (300,315) 没再打开 Baritone 面板。
- F-024-001/002 仍 `BLOCKED`；矩阵保持 12 UNTESTED / 3 BLOCKED / 0 PASS。备注 `evidence/B03-f24-settings-notes.txt`。

## 10. 2026-12-31 22:36：F-024 复选框点击出现即时视觉变化（EV-B03-027，仍不完整）

- world14 设置面板中用 `check.png` 模板定位到复选框（截图约 (416,248..258)，客户区 (408,217) 起，0.6 缩放）；另有 gear.png 1.0 @客户区 (594,290)、expand.png 0.952 @ (602,217)。
- 点击客户区 (422,222) 后，该框亮像素 **280 → 77**（截图区域 414..433 × 248..261），勾选标记消失；OCR 的 `w` 实为 “Allow” 一部分，不能代表勾选。
- 但 `Settings.json` 仍 `Baritone:Allow Break:true`（SHA AC963D99…18E6、mtime 2026-12-30 22:58:07 未变）→ 内存态改变、未写文件。
- 再次点同一位置两次、移开鼠标后，亮像素仍 77/78/76，**未能恢复初始值** → T-F-024-001 黄金未完成（需要确认值并恢复）。矩阵仍 12/3。

## 11. 2027-01-01 01:12：F-023-001 黄金纠正（EV-B03-030）

- 用户指出先前“搜索 NoFall 但点击了其他（Baritone）”。world18 改用 **NoFall 自己的结果行**：搜索 `NoFall`（结果含 Baritone 与 NoFall）；点击截图 (260,397) 的 NoFall 标题（客户区 (278,373)）→ ESC x2 → HUD 无 NoFall；重开搜索框为空，再搜/再点 NoFall → HUD OCR `NoFall` 在 (730,33)。
- `Configuration.txt` NoFall 仍 true（同 SHA 5188E5F1…577A、mtime 未变）→ 内存切换；已改写 `parity/goldens/B03-module-toggle.json` 与 `T-F-023-001` expected。EV-B03-024 的 Baritone 操作记为错误目标观察，不再作为本黄金。
