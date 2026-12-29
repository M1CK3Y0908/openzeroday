# 数据格式与持久化（B02 静态初稿）

- 批次：B02；日期：2026-12-30
- 证据：`EV-B01-002/003/004/005`、`EV-B02-002/003/004/007/009`
- 说明：本文件只记录从参考文件里**直接读到**的格式；配置文件名/存储路径/序列化细节在未验证前都是 `UNKNOWN`。

## 1. 输入参考文件

### 1.1 `ZeroDay.json`（`EV-B01-003`）

- JSON 对象，含 `id`、`time`、`releaseTime`、`type`、`minecraftArguments`、`libraries`、`mainClass`、`minimumLauncherVersion`、`assets`、`downloads`、`logging`、`javaVersion`。
- `id=ZeroDay`，`mainClass=net.minecraft.client.main.Main`，`assets=1.8`，`javaVersion={component:"jre-legacy", majorVersion:8}`，`minimumLauncherVersion=14`，`type=release`。
- 48 个 library 条目：每个有 `name`，部分有 `rules`、`natives`、`extract`、`downloads.artifact`；5 个库有 `downloads.classifiers`（natives 分类），4 个只有 classifiers。字段 `assetIndex` 为 `null`，`downloads` 为 `{}`。
- `logging.client` 提供 `-Dlog4j.configurationFile=${path}` 的 log4j 配置引用（`client-1.7.xml`）。
- `minecraftArguments` 用 `${auth_*}…` 占位符，参数列表见 `docs/feature-catalog.md` F-049。

### 1.2 `ZeroDay.jar`

- ZIP/JAR：13,130 个唯一条目；8,219 个 `.class`；4,362 个 `assets/*`；根条目含 `LICENSE`、`Start.class`、`Updater.class`、`module-info.class`、`pack.png`、`plugin-config.bin` 及 ViaVersion 的 5 个描述符（`fabric.mod.json`、`plugin.yml`、`bungee.yml`、`velocity-plugin.json`、`META-INF/sponge_plugins.json`）。（`EV-B02-002`）
- 容器本身未加密、无签名；类内字符串加密属于代码级混淆（`EV-B01-002`、`EV-B02-005`）。

## 2. 内嵌资源与第三方数据格式

| 类型/路径 | 观测 | 说明 |
| --- | --- | --- |
| `assets/minecraft/**` | 4,302 个条目：models 1,598、textures 1,101、mcpatcher 866、blockstates 341、`ZeroDay` 225（211 文件）、shaders 101、optifine 34、wdl 23、sounds 4、texts 4、font 2、lang 2 | Minecraft 1.8 资源 + OptiFine/WDL + ZeroDay 资源；`ZeroDay/*` 见 §3 |
| `assets/viabackwards/data/*.json`、`assets/viaversion/data/*.json` | mapping-1.x.json、block/entity 映射、translation-mappings、mapping-lang…；另有 `*.nbt`（`dimension-registry-1.16.2.nbt`） | ViaVersion/ViaBackwards 协议映射数据，属于第三方 |
| `assets/viarewind/data/mapping-1.7.10.json` 等 | ViaRewind 映射 | 第三方 |
| `assets/*/config.yml` | viaversion、viabackwards、viarewind 的 YAML 配置 | 第三方；未见过真正的运行期配置 |
| `assets/minecraft/lang/en_US.lang`（153,788 B）、`optifine/lang/*.lang`、`wdl/lang/*.lang` | 文本 `key=value` | 未见 ZeroDay 专用 key（之前扫描 “zeroday” 在 lang 中无命中） |
| `assets/minecraft/ZeroDay/**` | 211 个文件：png 192、ttf 14、wav 3、jpg 2（`EV-B02-009`） | 字体/图像/音频资源；二进制内容未解包成仓库资源 |
| `plugin-config.bin` | 24 B：`78 FB 4C 0C BE 38 64 0F 5C A7 25 E3 CF 08 AB 37 09 09 12 C1 18 6A F5 86` | **用途/格式 UNKNOWN**（不是明显明文，可能为加密配置） |
| `META-INF/MANIFEST.MF` | 仅 `Manifest-Version: 1.0` | 无 `Main-Class`，无签名文件 |
| `module-info.class` | 1 个 Java 9（major 53）类 | 模块声明/是否有效待 B02 进一步核对（名字未知） |
| `javaFlacEncoder/COPYING` | 另一个许可证文件 | FLAC 编码器代码（解析见 `docs/dependencies.md`） |

## 3. ZeroDay 资源（`assets/minecraft/ZeroDay/`）

- 211 个文件（`EV-B02-002`）：192 png、14 ttf、3 wav、2 jpg。
- 目录组（文件名为唯一语义线索，**不是行为结论**）：`AltManager/`（添加/导入/代理/服务器/随机/密码/排序等图标）、`clickgui/category/`（9 个分类图）、`clickgui/component/`（check/search/gear/hue_bar/color_selector/mode_selector/reset…）、`theme-assets/Flux`、`theme-assets/Jello`、`mainmenu/`（singleplayer/multiplayer/altmanager/profiles/settings/setupwizard/whatsnew/helpinfo/discord/twitter/power/theme-toggle/build/buildneedsupdate/accountstext/accountstext/…）、`zerobot/`、`waypoint/`、`ui/`（hud_logo、fps_symbol、music_controls、browser_actions…）、`fonts/`、`zerodevelop/`。
- 具体入口/文案/行为：`UNKNOWN`；见 `docs/feature-catalog.md`。

## 4. 设置/配置/持久化模型（静态证据与未知）

### 4.1 SDK 1.3.0 的公开设置模型（`EV-B02-007`）

- `store.intent.zerodevelop.executor.Module` 抽象类：
  - 字段：`Client client`、`GameSettings gameSettings`、`Player player`、`World world`、`List<Setting> settings`；
  - 抽象方法：`getBuildVersion()`、`getDescription()`、`getCategory()`、`registerSettings()`；
  - 生命周期：`onEnable()`、`onDisable()`、`onTick()`、`onUpdate()`、`onMotion(EventMotion)`、`onMove(EventMove)`、`onSend(EventSendPacket)`、`onReceive(EventReceivePacket)`、`setSuffix(String)`、`getSuffix()`、`addSetting(Setting)` 等。
- 设置类：`Setting`、`ToggleSetting`、`NumberSetting`、`ModeSetting`。内部字段/默认值见 SDK Javadoc（`evidence/B02-sdk-module-docs.txt`）。
- `Module.Category` 枚举：`RENDER`、`COMBAT`、`MOVEMENT`、`PLAYER`、`ZERODAYS`、`GHOST`、`MEME`、`DEVELOP`。
- 事件/包：`Cancellable`（含 Type）、`EventMotion`、`EventMove`、`EventSendPacket`、`EventReceivePacket`；包模型见 `docs/protocols.md` §2。

### 4.2 客户端内部 settings/module 结构（静态观察）

- `zeroday/xbmiivpj…` 有 `ArrayList<VhcjZihULwByhniBNQsrVmtr> PJBpSG3xmzdDO25134669`、`List<fSumNuja2UP0S0psqPLKD> wY1IDyjPF`、`Map<lVdefBUh<?>, Integer> ofybl`、`String AMwtKG/gMZV3…`（name/描述候选）、`int XpM2HEd1Jg` 等字段；构造参数 `(String,String,int,int,Category,long)`；152 个直接子类（`EV-B02-004`）。
- `zeroday/wozrbir` 有 `List<wozrbir$FTt7…>`、`List<svrveocrpbkfros>`、`List<String> PJBpSG3xmzdDO2`，以及文件读写/`JFileChooser`/`FileUtils.copyFile` 引用；方法签名含 `File`、`String`、`float`、`long` 等（`EV-B02-003`）。
- `U9GMG`、`eaijwpwrudkuhpkibrfslvn` 等在模块子类的设置字段里被实例化（Vineflower 输出；`EV-B02-004`）。

### 4.3 持久化格式（UNKNOWN，验证计划在 B03）

- **未确认**配置文件路径、扩展名、序列化方式、版本字段、默认值。静态可见的只有：`java.io.File`、`FileOutputStream`/`java.nio.file` 的引用（39 个 zeroday 类）、`javax.swing.JFileChooser`（6 个）、`FileUtils.copyFile`、`JFileChooser.FileFilter`（`EV-B02-009`）。
- 可能相关：`wozrbir` 的档案/排序/选择器逻辑、`--gameDir` 参数、`ZeroDay.json` 的 `logging` 配置。**不据此断言 JSON/二进制格式**。
- 验证实验：隔离启动后检查 `gameDir` 下新生成的文件（路径、大小、哈希、内容片段）、修改设置重启后的差异、损坏文件行为。

### 4.4 编码/加密线索

- 业务字符串：类内 `DES/CBC/PKCS5Padding`，密钥为 `long` 字段/参数派生；`invokedynamic` 调用 `a(int,long)` 解密，再经自定义变长 UTF-8 解码（`EV-B02-005`）。
- 密钥 `Start.b` 静态值经 JVM SecurityManager 探针读出为 `37399631794621`（`0x2203c7c491bd`）；**这是探针结果，不是启动行为**。其它类的 key/seed 尚未恢复。
- 原生保护：JNIC `.dat` 12 个；`iekfwgtfyplv.<clinit>` 在普通 JVM 下会尝试 `File.createTempFile` 并加载原生库（探针 `EV-B02-006`）；未在宿主机允许。
- 没有发现明文 source map、PDB、符号映射或原始工程文件（`EV-B02-002/004/007`）。

## 5. 数据完整性

- 没有 JAR 签名；没有 AC 校验文件。库清单提供 SHA-1（部分条目）；JSON 缺 `assetIndex`/`downloads`（`EV-B01-003`）。
- 参考文件哈希固定为 B01 的 SHA-256（`EV-B01-001`）。
