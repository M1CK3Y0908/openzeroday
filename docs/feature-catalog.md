# 功能目录（B02 初稿）

- 批次：B02（静态侦察）；日期：2026-12-30
- 状态：本表保持 B02 静态初判（`INVENTORY` / `UNKNOWN`，无 `PASS`）。B03 起有部分运行时 `[OBS]`（`docs/runtime-observations.md`、EV-B03-005…010）；**运行时观察到存在，不等于功能已经验证/等价**。
- 命名规则：本表中的中文名只用于索引静态证据（主要是资源文件名/类结构），**不代表确认的原版文案**。是否真是用户可见入口、实际文案是什么，都要等隔离运行确认。
- 优先级（P0/P1/P2）是初判，理由写在各行；B03 需要复核。
- 入口：`docs/architecture.md` 的 M-编号；证据：`docs/evidence-index.md`。

## 1. 启动与主菜单壳层

| ID | 名称（静态线索） | 入口/线索 | 模块 | 证据 | 初判 | 状态 | 未知点 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| F-001 | 启动入口（Start → Main） | root `Start.class`、`net.minecraft.client.main.Main` | M-01 | EV-B01-006、EV-B02-002 | P0 | INVENTORY | 实际启动器与参数；启动成功与否 |
| F-002 | 启动元数据（version JSON） | `ZeroDay.json`：mainClass/javaVersion/assets/libraries | M-02 | EV-B01-003 | P0 | INVENTORY | 启动器如何补齐缺失字段；是否官方 launcher 格式 |
| F-003 | 主菜单壳（自绘界面） | `assets/minecraft/ZeroDay/mainmenu/*`、`ZeroDayBG*.png`、字库 | M-08 | EV-B02-002、EV-B01-005、EV-B03-006 | P0 | INVENTORY | B03 看到 SINGLE PLAYER / MULTIPLAYER 等主菜单文字；全布局/其它入口未验证 |
| F-004 | 单人游戏入口 | `mainmenu/singleplayer*.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 是否打开世界选择/直接进入；键盘可达性 |
| F-005 | 多人游戏入口 | `mainmenu/multiplayer*.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 服务器列表/直接连接？ |
| F-006 | Alt Manager（账号管理） | `mainmenu/altmanager.png`、`AltManager/*`（添加、导入、代理、服务器、排序、随机、退出……图标） | M-08 | EV-B02-002、EV-B01-005 | P1 | INVENTORY | 账号存储格式、导入格式、是否涉及账号服务；不得提交真实账号 |
| F-007 | Profiles（配置档案） | `mainmenu/profiles*.png`，类内 `JFileChooser`/文件复制引用 | M-07/M-08 | EV-B02-002、EV-B02-009 | P1 | INVENTORY | 档案文件格式、位置、切换行为 |
| F-008 | Settings（设置） | `mainmenu/settings*.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 设置页面/选项集合 |
| F-009 | Setup Wizard | `mainmenu/setupwizard.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 首次启动是否出现、步骤 |
| F-010 | What's New 面板 | `mainmenu/whatsnew.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 内容来源（版本/Build 数据） |
| F-011 | Help / Info | `mainmenu/helpinfo.png`、`mainmenu/question.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 内容/链接 |
| F-012 | 主题切换按钮 | `mainmenu/theme-toggle.png`；`ThemeZeroDay/ThemeFlux/ThemeZues.png`、`theme-assets/*` | M-08 | EV-B02-002 | P1 | INVENTORY | 实际主题数、切换方式、持久化 |
| F-013 | 账户显示（用户名/头像区域） | `mainmenu/accountstext.png`、`brand.png`、`steve.png` 等 | M-08 | EV-B02-002 | P1 | INVENTORY | 取账号字段、脱敏要求 |
| F-014 | 构建/更新提示 | `mainmenu/build.png`、`buildneedsupdate.png`；`Updater.class` 为空实现；Spiget(19254) 属 ViaVersion | M-01/M-04 | EV-B02-002、EV-B01-006、EV-B01-008 | P2 | INVENTORY | ZeroDay 自己的更新地址未发现；是否联网更新 |
| F-015 | Discord 链接入口 | `mainmenu/discord*.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 实际 URL；未在字符串扫描中找到 ZeroDay 官方地址 |
| F-016 | Twitter 链接入口 | `mainmenu/twitter*.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 实际 URL |
| F-017 | 电源/退出按钮 | `mainmenu/power*.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 退出行为/确认对话框 |
| F-018 | 主菜单背景音乐 | `mainmenu/zeroday_main_menu.wav`、`volume*.png`、专辑封面资源 | M-08/M-14 | EV-B02-002、EV-B02-009 | P2 | INVENTORY | 播放器实现、能否关闭、音频格式 |
| F-019 | 版本/品牌标识 | `mainmenu/LOGO.png`、`ZeroDevelop-Title.png`、`icon_*.png`、`logo*.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 版本字符串（未解密） |

## 2. ClickGUI 与界面组件

| ID | 名称（静态线索） | 入口/线索 | 模块 | 证据 | 初判 | 状态 | 未知点 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| F-020 | ClickGUI 主面板 | `assets/minecraft/ZeroDay/clickgui/*`（top/bottom/left/right/shadow） | M-08 | EV-B02-002、EV-B03-008 | P0 | INVENTORY | B03 世界内 RSHIFT(键码 54) 可切换一个含 Render/Movement/… 分类列表的界面；是否即 ClickGUI/TabGUI 未完全确认，版式/滚动/关闭未验证 |
| F-021 | ClickGUI 搜索框 | `clickgui/component/search.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 搜索范围、快捷键 |
| F-022 | ClickGUI 分类导航 | `clickgui/category/{combat,movement,render,player,ghost,memes,configs,develop,zerodays}.png`；`Module.Category` 8 值 | M-08/M-10 | EV-B02-002、EV-B02-007 | P1 | INVENTORY | 图标→枚举映射；`configs` 图标与枚举的对应关系 |
| F-023 | ClickGUI 模块项（启用/禁用） | `clickgui/component/check.png`、`gear.png`、`expand.png` 等；`xbmi…` 模块基类 + 152 子类 | M-05/M-08 | EV-B02-002、EV-B02-004 | P0 | INVENTORY | 模块名/描述密文未还原；开关与设置写回 |
| F-024 | 设置编辑器（布尔/数字/模式/颜色/键位） | SDK `ToggleSetting`/`NumberSetting`/`ModeSetting`/`Setting`；`clickgui/component/mode_selector.png`、`color_selector.png`、`hue_bar.png`、`color_arrow.png`、`reset.png`；`KeyBind` | M-05/M-10 | EV-B02-007、EV-B02-002 | P0 | INVENTORY | 取值范围/步长/默认值；颜色与键位 UI 行为 |
| F-025 | 主题/皮肤系统 | `theme-assets/Flux/Roboto-Medium.ttf`、`theme-assets/Jello/*`、`Theme*.png`、`TabGui*.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 主题注册、默认主题、面板配色算法 |
| F-026 | TabGUI | `TabGuiBox.png`、`TabGuiSelect.png`、`tabguichillmodselector*.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 键盘导航、开关显示条件 |
| F-027 | HUD / ArrayList | `theme-assets/Jello/ArrayListBackground.png`、`ui/hud_logo*.png`、`ui/fps_symbol.png`、`ui/hotbar_shadow.png` | M-08 | EV-B02-002 | P1 | INVENTORY | 显示哪些项、排序/字体/位置 |
| F-028 | 通知系统 | `notification-sheet.png`；SDK `NotificationType`（INFO/IMPORTANT）；类内 `postNotification` 字样 | M-08/M-10 | EV-B02-002、EV-B02-007、EV-B01-005 | P1 | INVENTORY | 通知触发器、超时、布局 |
| F-029 | Radar | `radar background.png`、`radar fill.png`、`radar rings.png`、`red radar *.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 范围、实体映射、开关 |
| F-030 | Waypoint | `waypoint/enemy.wav`、`waypoint/ping.wav`；资源名 | M-08 | EV-B02-002 | P2 | INVENTORY | 创建/删除/持久化、声音触发 |
| F-031 | Compass 元素 | `compass_arrow.png`、`theme-assets/Jello/CompassShadow.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 指向目标/渲染方式 |
| F-032 | Keystrokes 元素 | `keystrokebackground.png`、`leftclick.png`、`rightclick.png` | M-08 | EV-B02-002 | P2 | INVENTORY | 键位布局/动画 |
| F-033 | 音乐/电台播放器 | 专辑图（NCS、NoCopyrightSounds、ChillNation、G59Records、TrapNation、TrapTown、Vevo、Proximity…）、`ui/music_controls.png`、`volume*.png`、`javaFlacEncoder`、JLayer 依赖、CEF | M-14/M-15/M-08 | EV-B02-002、EV-B02-009 | P2 | INVENTORY | 音源、URL、列表面板、是否联网 |
| F-034 | ZeroBot | `zerobot/*`（connection-status、steve、字体、阴影） | M-08 | EV-B02-002 | P2 | UNKNOWN | 功能/入口不明（资源名仅提示） |
| F-035 | Assistant 面板 | `assistantbg.png` | M-08 | EV-B02-002 | P2 | UNKNOWN | 是否存在入口/能做什么未知 |
| F-036 | 功能模块集合（152 个静态子类候选 / 运行时 137 个名称） | `zeroday/xbmiivp…` 的 152 个直接子类；类名均被混淆 | M-05 | EV-B02-004、EV-B03-009 | P0 | INVENTORY | B03 runtime Configuration.txt 给出 137 个模块名、292 个 settings、15 个 keyBind；描述/分类映射/与 152 子类的对应仍未闭合（`docs/runtime-module-catalog.md`） |
| F-037 | 模块分类（8 类） | 类时常量出现 `COMBAT/MOVEMENT/RENDER/PLAYER/GHOST/MEME/ZERODAYS/DEVELOP`；SDK Category 同；assets/clickgui/category 9 个图标 | M-05 | EV-B01-005、EV-B02-007、EV-B02-002 | P1 | INVENTORY | 客户端自有枚举与 SDK `Module.Category` 的对应关系 |
| F-038 | 外部模块/插件加载（ZeroDevelop） | `wozrbir` 的 `Class.forName`/自定义 ClassLoader/`newInstance`；`File.getName()` 去后缀 → 拼类名 → 加载；SDK `Module` 无参构造符合 `newInstance()` | M-06/M-10 | EV-B02-003、EV-B02-007 | P1 | INVENTORY | 扫描目录、类名前缀、错误处理、jar 结构（推断） |
| F-039 | ZeroDevelop SDK 兼容层 | `xbmi…` 持有 `store.intent.zerodevelop.executor.Module` 字段并调用其生命周期；SDK Javadoc 列出完整 API | M-05/M-10 | EV-B02-004、EV-B02-007 | P1 | INVENTORY | 内部模块与 SDK 模块的映射方式、外部模块加载协议 |

## 3. 集成与平台能力

| ID | 名称（静态线索） | 入口/线索 | 模块 | 证据 | 初判 | 状态 | 未知点 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| F-040 | ViaVersion 协议兼容 | `com/viaversion/**`、`de/gerrygames/**`、`assets/viaversion|viabackwards|viarewind`；33 个 protocol 目录；fabric 描述符 4.3.2-SNAPSHOT | M-09 | EV-B01-004、EV-B02-009 | P1 | INVENTORY | 是否默认启用、如何配置、是否裁剪 |
| F-041 | Minecraft 1.8.x 客户端核心（单/多人游戏） | 3,975 个 `zeroday/` 类 + 37 个 `net/minecraft/` 类；`assets=minecraft 1.8` | M-03 | EV-B01-002/003、EV-B02-002、EV-B03-007 | P0 | INVENTORY | B03 看到 Select World、选中世界并进入单人世界；世界持久化/多人错误路径/原版功能实现仍待验证 |
| F-042 | 认证/会话 | `openauth/**`、Mojang/Xbox URL 常量、authlib library | M-11 | EV-B01-005、EV-B02-009 | P1 | INVENTORY | 是否必须正版登录、离线行为、测试账号需求（不得绕过） |
| F-043 | 资源加载 | `assets/minecraft/ZeroDay/**` 211 个文件；4,362 个 `assets/*` 条目；字库 14 个 | M-12/M-08 | EV-B02-002 | P1 | INVENTORY | 资源索引、缺失回退、路径解析 |
| F-044 | 配置/档案持久化 | 类内 File/JFileChooser/FileUtils；`--gameDir` 参数；SDK settings 类型 | M-07 | EV-B02-003、EV-B02-009、EV-B01-003 | P1 | INVENTORY | 文件名、格式、保存时机、损坏处理 |
| F-045 | 日志/诊断 | `ZeroDay.json.logging`（client-1.7.xml）、Log4j；145 个 zeroday 类引用 log4j | M-16 | EV-B01-003、EV-B02-009 | P2 | INVENTORY | 日志位置/级别、崩溃上传（未发现 URL） |
| F-046 | JNIC 原生保护 + HWID | `dev/jnic/lib/*.dat` 12 个、`iekfwgtfyplv`、`fryqoeng…`、`U91ACdkw`、`store/intent/hwid/HWID`；`System.load`/`$jnicClinit` | M-13 | EV-B02-008 | P1 | INVENTORY | 原生代码行为、硬件指纹用途、是否有授权校验；**未在宿主机加载原生库** |
| F-047 | 内置浏览器/CEF 组件 | `org/cef/**` 182、`assets/mcef/**`、`net/montoyo/**` 19、`ui/browser_actions.png` | M-15 | EV-B01-002、EV-B02-009 | P2 | UNKNOWN | 用途和入口；`browser_actions` 可能只是音乐播放器资源 |
| F-048 | 音频编解码栈 | `javaFlacEncoder/**`、`javazoom:jlayer:1.0.1` library、`*.wav` 3 个 | M-14 | EV-B02-009、EV-B01-003 | P2 | INVENTORY | 播放路径、是否支持 Mp3/Flac 用户文件 |
| F-049 | 启动命令行参数 | `ZeroDay.json.minecraftArguments`：`--username --version --gameDir --assetsDir --assetIndex --uuid --accessToken --userProperties --userType` | M-02 | EV-B01-003 | P1 | INVENTORY | 实际参数解析（javap 视角的 main 未展开）；缺省行为 |
| F-050 | 更新检查 | `Updater.class` 静态空实现（`EV-B01-006`）；ViaVersion 的 Spiget 19254 更新串（`EV-B01-008`） | M-01/M-09 | EV-B01-006、EV-B01-008 | P2 | INVENTORY | ZeroDay 自身是否有更新端点（未发现）；不擅自启用联机更新 |

## 4. 待验证入口（不能算确定功能）

以下是静态发现但入口/语义未确定的东西，**没有**赋予 F 编号（等 B03 观察后登记）：

- 152 个 `xbmi…` 子类的具体模块名/描述/开关键与设置项（字符串密文；`EV-B02-004`）。
- 模块分类图标中 `configs` 与 `Module.Category` 枚举的映射（枚举无 `CONFIGS`，见 `EV-B02-007`）。
- `wozrbir` 的外部 jar 加载：扫描根目录/插件目录？jar 内类名约定？（`EV-B02-003`）
- `JFileChooser` 的 6 个使用点：导入/导出的是账号、档案还是其它？（`EV-B02-009`）
- `lX3y6`、`MkfF8Hhvid` 等静态 manager 的职责；`U8YADERC`、`Dd7CDDmFBEod` 等静态字段语义。
- `ZeroBot`、`Assistant`、CEF 浏览器的真实入口。
- HWID/JNIC 原生组件的行为与是否需要授权。
- 主菜单/ClickGUI 的实际文字与键盘入口（B02 没有运行，`[OBS]` 为零）。

## 5. 统计

- 功能条目（F 编号）：**50**（F-001 … F-050，全部 `INVENTORY` 或 `UNKNOWN`）。
- `PASS`：0；`FAIL`：0；`OBS` 证据：0。
- 现有证据类别：静态 `[BIN]` / 外部 `[DOC]` / `[SPEC]`。

## 6. 下一步（B03）

1. 在隔离 VM 中按 `docs/baseline.md` 启动客户端，得到第一张真实截图/日志后再校正本目录（那之前不得把任何行改 `PASS`）。
2. 针对 F-001/F-002/F-049 先确认实际启动参数、入口和依赖；再确认真实主菜单（F-003…）。
3. 对 F-036 逐个模块取得名称/描述/设置（动态或在合法前提下完成字符串反混淆），不得凭类名或猜测填表。
4. 用同一环境、同一 DPI/语言/窗口尺寸建立 golden。
