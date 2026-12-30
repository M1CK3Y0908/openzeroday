# 等价性矩阵（B03）

- 批次：B03；日期：2026-12-31（更新）
- 说明：15 条 P0 用例中 **5 条已采集参考黄金、状态 `UNTESTED`**（`expected` 非 null，见 `parity/goldens/B03-startup-and-world.json`）；**10 条仍 `BLOCKED`**；没有 `PASS`/`FAIL` 的实现结论（B04 未开始）。
- 用例定义：`parity/cases/p0-cases.json`；策略：`docs/test-strategy.md`；驱动：`parity/reference_driver.py`；运行记录：`parity/results/B03-reference-driver-runs.json`。
- P0 覆盖：8/8（F-001/F-002/F-003/F-020/F-023/F-024/F-036/F-041）；normal 8、error 2、boundary 1、persistence 4。
- 参考运行（EV-B03-018）：3 次 startup/recovery + 3 次 world-flow 均 `OBSERVED`；每次 `ZeroDay B22.2` 标题 10.08–10.13 s、启动后 `GuiMemoryErrorScreen`→ click `Back to title screen` 恢复；3 次从空存档创建 `New World` 并进入，RSHIFT 两次打开/关闭 ClickGUI 搜索界面。非隔离宿主快照，`-Xmx8192m`，dummy identity。
- 初始合成自检：`parity/results/B03-selftest.json`（非参考，见 EV-B03-001）。

| 用例 ID | 功能 ID | 测试内容 | 参考版本/环境 | 输入/夹具 | 期望（含容差） | 实现结果 | 状态 | 证据/测试 | 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `T-F-001-001` | `F-001` | normal: 冷启动到首个可见窗口 | Windows 10 Pro 19045 x64; Java 8u481; PCL2 2.13.1.1-derived credential-free template; user-authorized host snapshot (NOT isolated VM); 854x480, 96 DPI, en_US | 启动适配器按 ZeroDay.json 解析 mainClass/classpath；命令与参数待参考采集 | 已采集；见 `parity/cases/p0-cases.json` 的 expected 与 golden；容差：3 driver runs (EV-B03-018): title 10.09/10.09/10.09 s -> accept title within 8.5-11.5 s; startup log 11589-13117 ms -> accept within ±1500 ms of 12331; exact window title and memory-error recovery required. | —（B04 未开始） | `UNTESTED` | EV-B03-018 | B02 仅静态知道 Start.main → Main.main 与 JSON mainClass；真实启动入口 UNKNOWN \| B03 golden captured 2026-12-31 by parity/reference_driver.py (3 startup + 3 world-flow runs): parity/goldens/B03-startup-and-world.json; EV-B03-018. |
| `T-F-001-002` | `F-001` | error: 缺少必需依赖时的启动错误路径 | 同 T-F-001-001（待固定，BLOCKED） | 与 T-F-001-001 相同，但 classpath/library 目录故意缺一项 | expected=null；无隔离环境；且“必需依赖”清单未由参考验证；容差：错误类型/可见提示/退出行为逐项精确匹配（待参考采集） | —（B04 未开始） | `BLOCKED` | — | 禁止为让测试通过而隐藏错误或改为固定成功 |
| `T-F-002-001` | `F-002` | normal: 启动元数据驱动的 classpath/参数解析 | 同 T-F-001-001（待固定，BLOCKED） | reference/ZeroDay.json（SHA-256 20C6291F9925…） | expected=null；无隔离环境与启动器配置；无法得到参考解析/启动结果；容差：解析字段逐项精确；缺失字段行为按参考 | —（B04 未开始） | `BLOCKED` | — | 静态已知 assetIndex=null、downloads={}；不得用猜测补字段 |
| `T-F-003-001` | `F-003` | normal: 主菜单首屏的可见状态与可达入口 | Windows 10 Pro 19045 x64; Java 8u481; PCL2 2.13.1.1-derived credential-free template; user-authorized host snapshot (NOT isolated VM); 854x480, 96 DPI, en_US | 固定窗口尺寸/DPI/语言/主题；无输入状态 | 已采集；见 `parity/cases/p0-cases.json` 的 expected 与 golden；容差：3 runs: menu reached after Back click; OCR noisy (variants listed). Semantic text must be confirmed by reviewer from screenshots; animated background means screenshot hashes differ. | —（B04 未开始） | `UNTESTED` | EV-B03-018 | 目录条目 F-003；资源名只作为线索，不当成文案 \| B03 golden captured 2026-12-31 by parity/reference_driver.py (3 startup + 3 world-flow runs): parity/goldens/B03-startup-and-world.json; EV-B03-018. |
| `T-F-020-001` | `F-020` | normal: 打开 ClickGUI 主面板 | Windows 10 Pro 19045 x64; Java 8u481; PCL2 2.13.1.1-derived credential-free template; user-authorized host snapshot (NOT isolated VM); 854x480, 96 DPI, en_US | 参考确认的键位/入口；固定前置状态 | 已采集；见 `parity/cases/p0-cases.json` 的 expected 与 golden；容差：3 world-flow runs: OCR after RSHIFT contains Search ZeroDay. Accept the semantic token; screenshot review required (OCR is auxiliary). | —（B04 未开始） | `UNTESTED` | EV-B03-018 | 不假设打开键位；等待参考观察 \| B03 golden captured 2026-12-31 by parity/reference_driver.py (3 startup + 3 world-flow runs): parity/goldens/B03-startup-and-world.json; EV-B03-018. |
| `T-F-020-002` | `F-020` | boundary: ClickGUI 打开/关闭/再打开的状态一致性 | Windows 10 Pro 19045 x64; Java 8u481; PCL2 2.13.1.1-derived credential-free template; user-authorized host snapshot (NOT isolated VM); 854x480, 96 DPI, en_US | 固定面板/窗口状态 | 已采集；见 `parity/cases/p0-cases.json` 的 expected 与 golden；容差：3 world-flow runs: after a second RSHIFT the Search ZeroDay OCR token is absent and in-world HUD returns. Exact pixels vary with animation. | —（B04 未开始） | `UNTESTED` | EV-B03-018 | 用于覆盖状态/边界路径 \| B03 golden captured 2026-12-31 by parity/reference_driver.py (3 startup + 3 world-flow runs): parity/goldens/B03-startup-and-world.json; EV-B03-018. |
| `T-F-023-001` | `F-023` | normal: 在 ClickGUI 切换一个模块的启用状态 | 同 T-F-001-001（待固定，BLOCKED） | 参考选定的模块项，初始状态由快照固定 | expected=null；无隔离环境；模块名/描述/开关都是密文 UNKNOWN（Q-06）；容差：状态变化/反馈/文字按参考；截图按同环境规则 | —（B04 未开始） | `BLOCKED` | — | 不假设任何模块名 |
| `T-F-023-002` | `F-023` | persistence: 模块启用状态跨重启持久化 | 同 T-F-001-001（待固定，BLOCKED） | 在快照 S1 上切换模块状态，退出/重启 | expected=null；无隔离环境；持久化格式/路径 UNKNOWN（Q-11）；容差：重启后状态与参考一致；新增/变更文件逐项登记 | —（B04 未开始） | `BLOCKED` | — | 同时采集持久化文件作为数据格式证据 |
| `T-F-024-001` | `F-024` | normal: 修改一个设置并观察即时反馈 | 同 T-F-001-001（待固定，BLOCKED） | 参考选定 Toggle/Number/Mode/Color/Keybind 之一（B03 记录） | expected=null；无隔离环境；设置集合/默认值/控件 UNKNOWN；容差：值、显示、边界限制按参考；具体控件由参考确认 | —（B04 未开始） | `BLOCKED` | — | 可展开为多个子用例；B03 按实际可见设置逐项补 |
| `T-F-024-002` | `F-024` | persistence: 设置修改跨重启持久化 | 同 T-F-001-001（待固定，BLOCKED） | 改一个值后退出/重启，同一数据目录 | expected=null；无隔离环境；持久化未知；容差：重启后值与参考一致；文件差异逐项登记 | —（B04 未开始） | `BLOCKED` | — |  |
| `T-F-036-001` | `F-036` | normal: 枚举全部模块的名称/分类/描述 | 同 T-F-001-001（待固定，BLOCKED） | 固定 ClickGUI 与分类状态；参考截图/可读文本 | expected=null；无隔离环境；152 个子类名字/描述密文 UNKNOWN（Q-06）；容差：名称/描述/分类/数量逐项精确 | —（B04 未开始） | `BLOCKED` | — | 禁止用类名/猜测填充模块清单 |
| `T-F-036-002` | `F-036` | persistence: 模块分类/启用状态在重启后的清单一致性 | 同 T-F-001-001（待固定，BLOCKED） | 切换若干模块后退出/重启 | expected=null；无隔离环境；容差：逐项与参考一致 | —（B04 未开始） | `BLOCKED` | — |  |
| `T-F-041-001` | `F-041` | normal: 创建并进入单人世界 | Windows 10 Pro 19045 x64; Java 8u481; PCL2 2.13.1.1-derived credential-free template; user-authorized host snapshot (NOT isolated VM); 854x480, 96 DPI, en_US | 固定种子/难度/游戏模式/世界名（由参考采集中记录） | 已采集；见 `parity/cases/p0-cases.json` 的 expected 与 golden；容差：3 world-flow runs from empty-save snapshot: Select World -> Create New World -> Loading/Building terrain -> in-world; default Survival, world save directory New World. | —（B04 未开始） | `UNTESTED` | EV-B03-018 | 不猜测世界创建 UI 文案 \| B03 golden captured 2026-12-31 by parity/reference_driver.py (3 startup + 3 world-flow runs): parity/goldens/B03-startup-and-world.json; EV-B03-018. |
| `T-F-041-002` | `F-041` | error: 多人服务器不可达时的错误路径 | 同 T-F-001-001（待固定，BLOCKED） | localhost/不可达地址:<未用端口>，离线 | expected=null；无隔离环境；多人入口/协议行为 UNKNOWN；容差：错误文字、阻断行为、恢复方式与参考一致 | —（B04 未开始） | `BLOCKED` | — | 不得连接真实第三方服务器 |
| `T-F-041-003` | `F-041` | persistence: 退出并重进世界后的世界/玩家状态持久化 | 同 T-F-001-001（待固定，BLOCKED） | 在测试世界做固定小改动（如放置/破坏一个方块；由参考确认），保存退出再进入 | expected=null；无隔离环境；世界持久化格式 UNKNOWN；容差：世界文件/可见状态与参考一致 | —（B04 未开始） | `BLOCKED` | — |  |

## 状态定义

- `UNTESTED`：黄金已采集、还没有实现结果（当前 5 条）；
- `PASS`：按测试策略通过（本批**没有**任何 PASS）；
- `FAIL`：不一致；
- `BLOCKED`：具体原因导致无法测试（当前 10 条，原因见每行）；
- `OUT_OF_SCOPE`：维护者确认范围外（本批无）。

## 说明

- 5 条 UNTESTED：`T-F-001-001`、`T-F-003-001`、`T-F-020-001`、`T-F-020-002`、`T-F-041-001`，来自 2026-12-31 的自动 reference driver（EV-B03-018）。
- 10 条 BLOCKED 的缺口：F-002 元数据 golden、F-023 模块开关、F-024 设置编辑、F-036 模块集合/持久化、F-041 多人错误/重启持久化、F-001 缺依赖错误路径等；见各 case 的 `blocked_reason`。
- 状态变更需有证据；没有把 B02 推断冒充期望；没有把 UNTESTED 写成 PASS。
