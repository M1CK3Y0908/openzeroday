# ZeroDay 架构与模块图（B02 静态侦察）

- 批次：B02（静态侦察与解剖）
- 日期：2026-12-30
- 参考对象：`reference/ZeroDay.jar` / `reference/ZeroDay.json`（哈希见 `EV-B01-001`）
- 方法：只读分析副本 + ZIP/类元数据解析 + `javap` + CFR 0.152 / Vineflower 1.10.1 反编译（工具与哈希见 `EV-B02-001`）。**没有启动客户端主循环或 UI。**
- 重要限制：业务字符串大量使用类内 DES + `invokedynamic` 解密；B02 未完整还原，因此模块名/描述/大多数用户文案仍是 `UNKNOWN`。本文件凡写“推断”处都不是实测行为。

## 1. 顶层执行流

```text
ZeroDay.jar（根目录）
└─ Start.main(String[])                      [EV-B01-006 / EV-B02-002]
   ├─ Updater.init()                          static 字节码仅 return（静态观察为空实现）
   └─ net.minecraft.client.main.Main.main(args)
        └─ ... Minecraft/Wrapper 初始化（未继续展开，混淆且缺运行时）
              └─ 候选客户端单例 zeroday/fryqoengdjbkepmuxe
                   ├─ System.load(...) + $jnicClinit（JNIC 原生库；EV-B02-008）
                   ├─ new wozrbir(10040066L) → 静态字段 qQTVta2vYroX6q5fd6PCqLM6vduVR
                   │    （模块管理器候选，见 §2/M-06；EV-B02-003）
                   ├─ new lX3y6(null, long) → 静态字段 qQTVta2vYroX6q5fd6P
                   └─ 其他静态状态（大量对象/字段；未逐一命名）
```

- `Start` 与 `net.minecraft.client.main.Main` 都存在 `public static void main(String[])`；`Start.main` 字节码 `invokestatic net/minecraft/client/main/Main.main`（`EV-B01-006`）。
- `ZeroDay.json` 的 `mainClass` 也是 `net.minecraft.client.main.Main`，但 MANIFEST 没有 `Main-Class`（`EV-B01-002/003`）。
- 把 `zeroday/fryqoengdjbkepmuxe` 称为“客户端单例”是**推断**：它持有静态 `zeroday/wozrbir qQTV…` 与 `zeroday/xbmi… Dd7CDDmFBEod` 字段，并在静态初始化中 `new wozrbir(long)`（`EV-B02-003`）。
- `Start`/`Main` 与真正的游戏类之间的完整调用链没有在 B02 还原；列入 `docs/open-questions.md`。

## 2. 模块图（编号 M-01 …）

| 模块 | 证据/文件 | 职责（能证明的） | 置信度 | 备注 |
| --- | --- | --- | --- | --- |
| M-01 启动壳 | `Start.class`、`Updater.class` | `Start.main` 调用 `Updater.init()` 与 `Main.main`；`Updater` 方法为静态空实现 | 高（静态） | 真实启动器入口/命令 `UNKNOWN` |
| M-02 启动元数据 | `ZeroDay.json` | 声明 `mainClass=net.minecraft.client.main.Main`、Java 8、assets 1.8、48 个 library 等 | 高 | 字段不完整（assetIndex null、downloads 空），见 B01 |
| M-03 Minecraft 客户端内核（混淆） | `zeroday/*` 3,975 个 class（41,302,643 B）；`net/minecraft/*` 37 个 class | 大部分 `zeroday/` 类（3,975 个，含大量随机类名）与少量 `net/minecraft/`（名字被截断，如 `RenderGlobal.~`）构成被重度混淆的客户端代码；最大类 1.34 MB（`PgrsGnhduo`）、第二 1.26 MB（`princekin2765`） | 中-高 | 类名与职责未还原；可能含原版 Minecraft 全部逻辑（推断） |
| M-04 客户端初始化/单例 | `zeroday/fryqoengdjbkepmuxe` | 静态初始化里创建 `wozrbir`、加载 JNIC 原生库、创建其他 manager；被 JNIC 保护（引用 `dev/jnic`） | 中（“Client”为推断） | `EV-B02-003`、`EV-B02-008` |
| M-05 模块基类（内部框架） | `zeroday/xbmiivpjoyxedavewwj983070169185827725` | 字段：name/description 等 String、int、category enum、`ArrayList<Setting>`、`List`、`Map`；字段 `wY1IDyjPF62jednNIZZa` 类型 `store.intent.zerodevelop.executor.Module`；构造参数 `(String,String,int,int,Category,long)` 与带 `Module` 的 7 参构造；**152 个直接子类** | 高（结构） | 是否即“模块”语义：强推断；名称/描述密文未还原。`EV-B02-004` |
| M-06 模块/管理器核心 | `zeroday/wozrbir`（893 KB class，extend `FX0k7`） | 构造 `(long)`；字段含 `List<wozrbir$FTt…>`、`List<svrveocrpbkfros>`、`List<String> PJBpSG3…`、`Map` 等；方法里有 `Class.forName`/`ClassLoader.loadClass`/`Class.newInstance`、文件读写、`JFileChooser`、`FileUtils.copyFile` 等引用 | 中-高 | 具体是模块管理器/配置管理器之一；加载外部 jar 的证据见 `EV-B02-003`、`docs/dependencies.md` |
| M-07 配置/档案/文件 I/O | `zeroday/wozrbir`、`zeroday/onsefwjgsxc` 等 | 出现 `java.io.File`、`JFileChooser`、`FileUtils.copyFile`、`FileFilter`；6 个 zeroday 类引用 `JFileChooser`，39 个引用文件输出/`java.nio.file`；文件格式/文件名未还原 | 中（存在 I/O） | 配置格式与路径 `UNKNOWN`；见 `docs/data-formats.md` |
| M-08 GUI 壳层（主菜单/ClickGUI/HUD…） | `assets/minecraft/ZeroDay/**` 211 个文件（192 png、14 ttf、3 wav、2 jpg）+ 类内结构 | 主菜单按钮图、ClickGUI 分类/组件图、TabGUI、HUD、Radar、Waypoint、主题字体等资源存在；对应类尚未一一对应 | 中（资源存在） | 细节见 `docs/feature-catalog.md`；无 `[OBS]` |
| M-09 第三方协议兼容 | `com/viaversion/**` 3,716 个条目、`de/gerrygames/**` 299、asset `viaversion/viabackwards/viarewind` | ViaVersion 4.3.2-SNAPSHOT（fabric 描述符写 GPL-3.0）、ViaBackwards、ViaRewind；33 个 ViaVersion protocol 目录（1.8→1.19 系列） | 高（打包存在） | 是否启用/如何配置 `UNKNOWN`；`EV-B01-004`、`EV-B02-009` |
| M-10 ZeroDevelop SDK 桥 | 外部 `ZeroDevelopSDK-1.3.0.jar`；`store/intent/zerodevelop/**` 引用；`wozrbir`、`xbmi…`、`fryqoeng…` 3 个类的常量池提到 SDK `Module` | SDK 提供 `Module` 抽象类（onEnable/onDisable/onTick/onUpdate/onMotion/onMove/onSend/onReceive、settings、getDescription/getCategory/registerSettings…）与 packet/event/api/util 类型；参考 jar 里只有 7 个 zeroday 类引用 `store/intent/zerodevelop` | 高（API 存在） | jar 未包含 SDK 类（需外部 library）；`EV-B02-007` |
| M-11 认证/会话 | `openauth/**` 41 个条目；`com/mojang/authlib` library；URL 常量 | 含 Mojang/Xbox 登录端点常量（likely 来自 authlib/openauth 库）；是否有 ZeroDay 自己的登录/授权校验 `UNKNOWN` | 中 | 不绕过任何校验；`docs/protocols.md` |
| M-12 资源/本地化 | `assets/minecraft/lang/en_US.lang`、`optifine`、`wdl`、`ZeroDay` 字体、`mcpatcher` 等 | 资源随 jar 打包，共 4,362 个 `assets/*` 条目 | 高（存在） | 资源是否为原版/授权未知；无零日专用 lang 字符串 |
| M-13 保护/混淆 | `dev/jnic/lib/*.dat` 12 个（~19.5 MB）；`iekfwgtfyplv`、`fryqoeng…`、`U91ACdkw`、`store/intent/hwid/HWID` 等 | 引用 `dev/jnic`；`Client` 静态初始化调用 `System.load` 与 `$jnicClinit`；`iekfwgtfyplv.<clinit>` 试图创建临时文件以解包/加载原生库 | 高（静态）+ 一次受控探针 | **没有允许原生库在宿主机运行**；见 `EV-B02-008`、`docs/open-questions.md` |
| M-14 音频 | `javaFlacEncoder/**`、`javazoom/jlayer` library、`assets/minecraft/ZeroDay/**/*.wav`（3 个）、音乐专辑图 | 存在 FLAC 编码器代码、JLayer（MP3）依赖、`zeroday_main_menu.wav`、`waypoint/*.wav` 和音乐封面资源 | 中（组成部分） | 播放器/电台 UI 的真实行为 `UNKNOWN` |
| M-15 浏览器/CEF 组件 | `org/cef/**` 182 条目、`assets/mcef/**`、`net/montoyo/**` 19 | 包含 CEF（Chromium Embedded Framework）相关 Java 类与 mcef 资源；用途（内置浏览器/音乐？）未证实 | 中（打包存在） | `EV-B01-002` 包计数；具体入口 `UNKNOWN` |
| M-16 日志/诊断 | `log4j` 145 个 zeroday class 引用、`ZeroDay.json.logging` | 使用 Log4j；JSON 提供 `-Dlog4j.configurationFile=${path}` 与客户端 log4j 配置 URL | 高（声明） | 日志路径/格式 `UNKNOWN` |

## 3. 数据/调用流（能从静态结构确认的部分）

- 入口：`Start.main` → `Main.main`；`Start` 的字符串用 `invokedynamic` 解密，`Start` 还有一个静态 `long b` 密钥（`EV-B02-005`）。
- 客户端单例的静态初始化（`zeroday/fryqoengdjbkepmuxe`）会：
  1. 调用 `System.load(<临时路径>/... .dll)` 并执行 `$jnicClinit()`（JNIC，`EV-B02-008`）；
  2. `new wozrbir(10040066L)` 并赋给静态 `qQTVta2vYroX6q5fd6PCqLM6vduVR`；
  3. 继续 `new` 多个 manager（如 `lX3y6`）并赋静态字段（`EV-B02-003`）。
- `xbmi…`（模块基类）有 152 个直接子类；子类构造转发到 `xbmi…` 的 `(String,String,int,int,Category,long)` 构造；`xbmi…` 的字段中包含 SDK `Module`，并在 `onEnable/onDisable/...` 相关方法中调用 SDK `Module` 的对应方法（Vineflower 输出可见 `onEnable()` 调用；`EV-B02-004`）。
- `wozrbir` 的方法中出现 `Class.forName`/`ClassLoader.loadClass`/`newInstance`、`getDeclaredConstructor` 等，以及 `JFileChooser` 和 `FileUtils.copyFile`（`EV-B02-003`、`EV-B02-005`）。其中 `wozrbir` 的文件名加载逻辑用 `File.getName()` 去后缀、拼接类名、`loadClass` 并 `newInstance()`——**外部 jar 模块/插件的加载候选**（推断，需 B03 验证）。
- SDK 事件面（`EV-B02-007`）：`EventMotion`、`EventMove`、`EventSendPacket`、`EventReceivePacket`（`Cancellable` 子类），以及 `Module.Category` 的 8 个值 `RENDER/COMBAT/MOVEMENT/PLAYER/ZERODAYS/GHOST/MEME/DEVELOP`。
- 网络/认证：URL 常量含 Mojang/Xbox 登录（多为 `openauth` 库）与 ViaVersion 更新/诊断地址；正式协议分析见 `docs/protocols.md`。

## 4. 代码恢复层次声明

- 本仓库目前没有“恢复出的原厂源码”；`work/B02` 下的 CFR/Vineflower 输出只是**反编译观察**，且被混淆/控制流破坏，变量名不可靠（Vineflower 会给出数字参数名；CFR 会省略一部分桥接方法，除非另行传 `--hidebridgemethods false`）。
- 对“反编译观察到的代码”和“推断/假设”在 `docs/intake.md`、本文件与 `docs/open-questions.md` 中显式区分；`[SPEC]` 不作为事实。
- 所有功能/UI 的命名、入口、行为都还需要 B03 的运行验证；见 `docs/feature-catalog.md`。

## 5. 相关文件

- 证据：`docs/evidence-index.md`（`EV-B01-*`、`EV-B02-*`）
- 功能目录：`docs/feature-catalog.md`
- 网络：`docs/protocols.md`
- 数据：`docs/data-formats.md`
- 依赖：`docs/dependencies.md`
- 未知项与验证：`docs/open-questions.md`
- 工具：`tools/README.md`、`tools/inspect_reference.py`

## B04 stack decision (ADR-B04-001, 2027-01-01)

- **Decision**: implement the candidate shell as a dependency-free **Java 8 + Swing** desktop application; compile with JDK 8, run on Java 8 runtime; no third-party libraries, no reference binary, no Minecraft/Forge runtime linkage.
- **Why**: B02 evidence identifies Java 8 as the reference runtime family (jre1.8.0_481, class files, LWJGL/Minecraft stack). A true Minecraft/Forge/LWJGL stack would require third-party/proprietary game resources and libraries that this repository cannot lawfully treat as its own and cannot fetch in the offline environment. Java 8 keeps the language/runtime family and a verifiable one-command build; Swing provides a real, testable shell window without external deps.
- **Consequence / risk**: B04 cannot claim visual parity for Minecraft-rendered screens; it implements only the shell structure (window title ZeroDay B22.2, main menu, shallow navigation, config, logging/exit) and owns a shell-only ZeroDay/shell.properties under the data dir. It does not call the reference client or reuse original assets. Parity for business features (F-023/F-024, world, ClickGUI) remains future work; B04 matrix rows stay UNTESTED/BLOCKED.
- **Verification**: scripts/build.ps1, scripts/test.ps1 (config roundtrip + Swing smoke), report eports/B04-core-runtime.md.
