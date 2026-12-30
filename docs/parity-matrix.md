# 等价性矩阵（B03 初稿）

- 批次：B03；日期：2026-12-30
- 说明：本矩阵只列出 **P0** 用例；当前 15 条全部 `BLOCKED`。2026-12-30 22:36 起经用户授权通过 PCL2 取得部分 `[OBS]`（EV-B03-005…010），但完整参考黄金仍未采集。**没有 PASS/FAIL 的实现结论。**
- 用例定义：`parity/cases/p0-cases.json`；策略：`docs/test-strategy.md`；harness：`parity/run_parity.py`。
- P0 功能覆盖：8/8（F-001/F-002/F-003/F-020/F-023/F-024/F-036/F-041）；normal 8、error 2、boundary 1、persistence 4。
- 参考运行：1 次用户现有 PCL2 实例的部分动态观察（非隔离、非干净快照；EV-B03-005…010）；完整黄金：0 条；3 次重跑：0；合成比较器自检：`parity/results/B03-selftest.json`（非参考，见 EV-B03-001）。

| 用例 ID | 功能 ID | 测试内容 | 参考版本/环境 | 输入/夹具 | 期望（含容差） | 实现结果 | 状态 | 证据/测试 | 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `T-F-001-001` | `F-001` | normal: 冷启动到首个可见窗口 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 启动适配器按 ZeroDay.json 解析 mainClass/classpath；命令与参数待参考采集 | 待参考采集（expected=null）；容差：见 docs/test-strategy.md §4；阈值未固化（需参考基线） | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境与完整依赖闭包；无法采集参考黄金（Q-03/Q-04） |
| `T-F-001-002` | `F-001` | error: 缺少必需依赖时的启动错误路径 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 与 T-F-001-001 相同，但 classpath/library 目录故意缺一项 | 待参考采集（expected=null）；容差：错误类型/可见提示/退出行为逐项精确匹配（待参考采集） | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；且“必需依赖”清单未由参考验证 |
| `T-F-002-001` | `F-002` | normal: 启动元数据驱动的 classpath/参数解析 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | reference/ZeroDay.json（SHA-256 20C6291F9925…） | 待参考采集（expected=null）；容差：解析字段逐项精确；缺失字段行为按参考 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境与启动器配置；无法得到参考解析/启动结果 |
| `T-F-003-001` | `F-003` | normal: 主菜单首屏的可见状态与可达入口 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 固定窗口尺寸/DPI/语言/主题；无输入状态 | 待参考采集（expected=null）；容差：布局/文字与参考在同一环境截图比较；默认要求无可感知差异（阈值 B03 固化） | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；没有参考截图/文字 |
| `T-F-020-001` | `F-020` | normal: 打开 ClickGUI 主面板 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 参考确认的键位/入口；固定前置状态 | 待参考采集（expected=null）；容差：截图与文字按参考；打开动作在 B03 采集 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；打开键位与面板状态 UNKNOWN（Q-12） |
| `T-F-020-002` | `F-020` | boundary: ClickGUI 打开/关闭/再打开的状态一致性 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 固定面板/窗口状态 | 待参考采集（expected=null）；容差：按参考行为逐项比较（是否记忆状态由参考决定） | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；参考行为 UNKNOWN |
| `T-F-023-001` | `F-023` | normal: 在 ClickGUI 切换一个模块的启用状态 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 参考选定的模块项，初始状态由快照固定 | 待参考采集（expected=null）；容差：状态变化/反馈/文字按参考；截图按同环境规则 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；模块名/描述/开关都是密文 UNKNOWN（Q-06） |
| `T-F-023-002` | `F-023` | persistence: 模块启用状态跨重启持久化 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 在快照 S1 上切换模块状态，退出/重启 | 待参考采集（expected=null）；容差：重启后状态与参考一致；新增/变更文件逐项登记 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；持久化格式/路径 UNKNOWN（Q-11） |
| `T-F-024-001` | `F-024` | normal: 修改一个设置并观察即时反馈 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 参考选定 Toggle/Number/Mode/Color/Keybind 之一（B03 记录） | 待参考采集（expected=null）；容差：值、显示、边界限制按参考；具体控件由参考确认 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；设置集合/默认值/控件 UNKNOWN |
| `T-F-024-002` | `F-024` | persistence: 设置修改跨重启持久化 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 改一个值后退出/重启，同一数据目录 | 待参考采集（expected=null）；容差：重启后值与参考一致；文件差异逐项登记 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；持久化未知 |
| `T-F-036-001` | `F-036` | normal: 枚举全部模块的名称/分类/描述 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 固定 ClickGUI 与分类状态；参考截图/可读文本 | 待参考采集（expected=null）；容差：名称/描述/分类/数量逐项精确 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；152 个子类名字/描述密文 UNKNOWN（Q-06） |
| `T-F-036-002` | `F-036` | persistence: 模块分类/启用状态在重启后的清单一致性 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 切换若干模块后退出/重启 | 待参考采集（expected=null）；容差：逐项与参考一致 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境 |
| `T-F-041-001` | `F-041` | normal: 创建并进入单人世界 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 固定种子/难度/游戏模式/世界名（由参考采集中记录） | 待参考采集（expected=null）；容差：画面/文字/世界生成结果按参考；种子/设置固定后比较 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；Minecraft 1.8.x 精确版本/启动方式 UNKNOWN |
| `T-F-041-002` | `F-041` | error: 多人服务器不可达时的错误路径 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | localhost/不可达地址:<未用端口>，离线 | 待参考采集（expected=null）；容差：错误文字、阻断行为、恢复方式与参考一致 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；多人入口/协议行为 UNKNOWN |
| `T-F-041-003` | `F-041` | persistence: 退出并重进世界后的世界/玩家状态持久化 | JAR `136B1EFE1332B` 前12位；环境未固定（BLOCKED） | 在测试世界做固定小改动（如放置/破坏一个方块；由参考确认），保存退出再进入 | 待参考采集（expected=null）；容差：世界文件/可见状态与参考一致 | —（B04 未开始） | `BLOCKED` | —（无参考证据） | 无隔离环境；世界持久化格式 UNKNOWN |

## 状态定义

- `UNTESTED`：未验证，不算完成；
- `PASS`：按测试策略通过（本批**没有**任何 PASS）；
- `FAIL`：不一致；
- `BLOCKED`：具体原因导致无法测试（当前全部）；
- `OUT_OF_SCOPE`：维护者确认范围外（本批无）。

## 说明

- “期望”列暂为空/待采集：B03 规则禁止用 B02 推断冒充参考期望；
- 实现结果为空的理由：B04 及以后的候选实现尚不存在；
- 下一步（2026-12-30 22:53 更新）：环境阻塞已“部分解除”——用户授权 PCL2 动态调试，已观察到主菜单、Select World、进入单人世界与 RSHIFT 切换的分类界面，并读到运行时 137 个模块名（`docs/runtime-observations.md`）。但 15 条用例的 expected 仍为空、没有 3 次重跑/真实负向对照，`run --target reference` 的 driver 未实现，因此**状态不进位**。见 `docs/test-strategy.md` §9。
- 2026-12-30 23:17 更新（EV-B03-011…014）：在快照副本 r9 上做了第二次/第三次启动，`ZeroDay B22.2` 标题出现 ~10.3 s；但启动后出现 `GuiMemoryErrorScreen`，需 click `Back to title screen` 才回主菜单。已从空 Select World **Create New World → 进入新世界 → RSHIFT**，并在同一 gameDir 重启动后确认 `New World … Survival Mode` 仍在（持久化）。这些是 `[OBS]`，**仍未写 expected、仍未 PASS**；15 条仍 `BLOCKED`，B03 `IN_PROGRESS`。
- 2026-12-30 23:35 更新（EV-B03-015…017）：额外看到 SETTINGS（原版风格 options）界面、RIGHT 展开 TabGUI 的 Render 分类（Hotbar/ArrayList/RearViewMirror/HentaiExplorer/Draw3DPlayer/Physics/Search/Dashboard/CameraNoClip/Trajectories…）；ENTER/N 后未观察到配置变更（不能据此判 toggle 无效）。F-023/F-024 仍 `BLOCKED`。
