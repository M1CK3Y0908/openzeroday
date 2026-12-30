# 未解问题与 B03 验证实验

- 批次：B02；日期：2026-12-30
- 规则：没有证据的结论只能是 `UNKNOWN`；下列每项给出“问题 → 已知/缺什么 → 验证方法”。
- 动态验证都需要先有 `docs/baseline.md` 的隔离 VM + 依赖闭包（当前阻塞）。

> B03 执行结果（2026-12-30）：仍无隔离环境，下列 Q-01…Q-20 均未被运行验证；B03 harness 对 `reference` / `candidate` 均返回 `BLOCKED`（`EV-B03-002/003`），15 条 P0 用例 `BLOCKED`。本清单中的“B03 验证方法”尚未执行。

## A. 版本与启动

| ID | 问题 | 已知 / 缺什么 | B03 验证方法 |
| --- | --- | --- | --- |
| Q-01 | 精确 Minecraft 版本（1.8.8？1.8.9？）与 ZeroDay 构建号 | `assets=1.8`、`releaseTime=2015-12-03`、类文件 Java 8；无可靠版本串。见 EV-B01-003/007 | 隔离启动后看窗口标题、F3 版本串、日志；比对 asset index/类结构；B02 可继续查映射 |
| Q-02 | 实际启动器、启动入口与命令 | `Start.main → Main.main`；MANIFEST 无 Main-Class；JSON `mainClass=Main`；未运行（EV-B01-006） | 用户原启动器/启动脚本；或标准启动器加载 `ZeroDay.json` 后观察实际 CommandLine；记录日志 |
| Q-03 | 依赖闭包究竟缺哪些库/资产 | 48 library 不在仓库；`assetIndex=null`、`downloads={}`；5 个 natives、4 个无 artifact（EV-B01-003） | 按 JSON URL 下载并校验；用 asset index 1.8 官方来源（记录 [DOC]）；启动失败时收集缺类/缺资源异常 |
| Q-04 | 当前是否有可用的隔离 VM/沙箱 | 无（非管理员、无 Windows Sandbox、WSL 无 distro、Hyper-V 无权限；`docs/baseline.md`） | 维护者提供可快照环境后重跑 baseline；不允许在宿主机直接运行 |

## B. 字符串、模块与代码恢复

| ID | 问题 | 已知 / 缺什么 | B03 验证方法 |
| --- | --- | --- | --- |
| Q-05 | 全量字符串加密方案与密钥链 | 类内 DES/CBC；`invokedynamic` 的 `a(int,long)`；`Start.b=37399631794621`（沙箱探针）；其它类 key/seed 未知（EV-B02-005/006） | 动态在隔离 VM 里到日志/内存中取已解密字符串；或继续静态反混淆（按类推导 seed） |
| Q-06 | 152 个 `xbmi…` 子类分别是什么模块 | 结构/字段/分类枚举有；模块名/描述/设置值全为密文；未还原（EV-B02-004） | 运行 ClickGUI，逐一记录名称/分类/设置；或恢复字符串解密后批量映射 |
| Q-07 | 模块实例化方式与构造 `long` seed | 152 子类无无参构造、仅 `(long)`；全 jar 未发现直接 `new`/类名引用 → 很可能反射/动态；seed 来源未知 | 观察 Client/SDK 初始化日志/调用栈（在隔离 VM 中）；检索 `MethodHandles`/反射生成调用点 |
| Q-08 | 外部 ZeroDevelop 模块加载协议 | `wozrbir` 的 `Class.forName`/自定义 ClassLoader/`newInstance()`、`File.getName()` 去后缀拼类名（推断）；SDK `Module` 无参构造；扫描目录/类名前缀未知（EV-B02-003/007） | 准备一个空的本地测试模块 jar，在隔离 VM 放/不放测试目录，观察加载日志与错误 |
| Q-09 | `xbmi…` 与 SDK `Module` 的确切关系 | `xbmi…` 字段 `wY1IDyjPF62jednNIZZa` 为 SDK `Module`，生命周期中调用 SDK `onEnable()`；`xbmi` 自身不继承 SDK `Module` | 反编译 `xbmi` 的 SDK 字段赋值点；规范哪些是客户端内部模块 |
| Q-10 | 混淆是否还有动态保护/反调试/授权校验 | 有 JNIC 原生 `.dat`、HWID 类；静态看不到完整行为 | 仅在隔离 VM 运行；监控文件/网络/进程；不做任何绕过 |

## C. 持久化与 UI

| ID | 问题 | 已知 / 缺什么 | B03 验证方法 |
| --- | --- | --- | --- |
| Q-11 | 配置文件/档案/账号数据的路径、格式、版本 | 有 File/JFileChooser/FileUtils 引用；格式/名字未知（EV-B02-003/009） | 干净 gameDir 启动→改设置→退出；对比文件树/内容；破坏文件/只读目录测试 |
| Q-12 | 主菜单与 ClickGUI 的真实布局、文案、交互 | 只有资源名（211 个 ZeroDay assets）；无截图；当前无 `[OBS]` | 同一 VM/DPI/语言/窗口尺寸截图；点击所有一级入口并记录 |
| Q-13 | 哪些主菜单按钮真的存在/可用 | `mainmenu/**` 资源存在；可能部分未挂接（如 buildneedsupdate） | 截图 + 坐标点击 + 状态变化；空入口按 `FAIL`/`UNKNOWN` 记 |
| Q-14 | TabGUI/HUD/Notifications/Radar/Waypoint 等是否默认可见、键位 | 仅资源/结构线索；`Module` 有 keybind 设置候选 | 进游戏后逐项检查默认状态；检查配置文件 |
| Q-15 | 152 个模块初始各自默认状态/设置默认值 | 未读取；写死默认在密文或构造中 | 逐模块开关+重启；记录配置持久化 |

## D. 外部依赖与合规

| ID | 问题 | 已知 / 缺什么 | B03 验证方法 |
| --- | --- | --- | --- |
| Q-16 | 是否需要正版登录/ Xbox/Mojang 校验？离线行为？ | 有 openauth/Mojang URL 常量（库）；无运行证据 | 隔离 VM 断网启动，观察提示；若必须账号，记录并停（不绕过） |
| Q-17 | 运行期是否请求 ZeroDay 自建服务/遥测/更新？ | 静态未见 ZeroDay URL；`Updater` 静态空；ViaVersion 的 Spiget 19254 属 ViaVersion | 隔离 VM 抓包/DNS 日志；记录请求与来源 |
| Q-18 | ViaVersion 是否启用及其配置 | 包/资源/协议 33 个存在；默认状态未知 | 启动后看日志/配置；断网是否影响；设置项 |
| Q-19 | 内嵌第三方许可证/来源/授权 | ViaVersion GPL-3.0 可见；OptiFine/MCEF/JNIC/FLAC 的许可证与义务未核对；ZeroDay 自身授权 UNKNOWN | 维护者确认来源/授权；整理 `THIRD_PARTY.md`；不公开再分发原厂资源 |
| Q-20 | 是否还有另一个构建/补丁/官方文档 | 用户只给了根目录的两个文件；未发现官方页面 | 向维护者确认；不得从网络随便下载同名包 |

## E. B03 的前三个实验（原文要求）

1. **隔离启动基线**：在可快照、可断网的隔离 VM 中准备 Java 8 + 48 library（核对 SHA-1）+ assets index 1.8；用 `ZeroDay.json` 的 `mainClass`（或用户原启动器）启动；记录启动耗时、日志、窗口标题/大小、DPI、语言、首屏。
2. **主菜单 → ClickGUI 截图与功能穿越**：同一环境固定窗口/DPI/语言，截图主菜单；点开可到达的一级入口（F-003…F-019）与 ClickGUI（F-020…），逐一核对功能目录中的 `INVENTORY/UNKNOWN`，记录真实文案与可达性。
3. **离线/认证与持久化**：断网重复启动；记录登录/授权提示且不绕过；干净 gameDir 首次运行→改设置→退出→再启动，收集新生成文件与格式样本。

## F. B03 动态观察更新（2026-12-30 22:53，EV-B03-005…010）

>- 用户明确授权“你可以通过pcl2启动游戏进行动态调试”。以下是在用户现有 PCL2 2.13.1.1 环境的一次观察；**不是隔离 VM/干净快照的重复基线**，详见 `docs/runtime-observations.md`。
- **Q-01 部分更新**：窗口标题直接读到 `ZeroDay B22.2`；底层 Minecraft 精确子版本仍未验证（`assets=1.8` 依旧只是线索）。
- **Q-02 部分更新**：实际由 PCL2 2.13.1.1 启动，Java 1.8.0_481；classpath 41 jar、`java.library.path=…\ZeroDay-natives`、assets index 1.8 存在。命令含凭证，证据只保留 `<redacted>`。
- **Q-03 部分更新**：用户 `.minecraft` 下已有 48 library 闭包的一部分（41 个 classpath jar 被使用）、assets index 1.8；未对照 48 条声明逐项核对，不能断言全部闭环。
- **Q-04 已改变**：没有隔离 VM；用户授权后使用现有 PCL2 环境。干净快照与 3 次重跑仍缺。
- **Q-06 部分更新**：运行时 `Configuration.txt` 给出 **137 个模块名**、292 个 settings、15 个非零 keyBind、16 个 toggled=true 的快照；完整清单见 `docs/runtime-module-catalog.md`。137 与 152 个 `xbmi…` 子类的对应、描述、分类映射未闭合。
- **Q-11 部分更新**：观察到运行时文件 `ZeroDay/Configuration.txt`（JSON modules）、`Settings.json`（`section:key:value`）、`ClickGUI.txt`（分类坐标）、`Status.txt`、`ZeroDevelop/Module 1.txt`、ViaMCP 配置目录等；持久化跨重启与默认值未测。
- **Q-12 部分更新**：主菜单、Select World、载入世界、世界内 RSHIFT 切换的分类列表有截图（`evidence/B03-*.png`，被忽略）；全部一级入口未逐一点击。
- **Q-14 部分更新**：该次运行 `toggled=true` 的 16 个模块已经列出，但那是用户运行快照，不是出厂默认；TabGUI/ClickGUI 的具体控件归属未完全确认。
- **Q-16/Q-17/Q-18 仍未测**：没有断网启动、没有抓包/DNS 日志；仅看到 ViaMCP 三个配置目录/文件生成，不能判定 ViaVersion 是否启用。
