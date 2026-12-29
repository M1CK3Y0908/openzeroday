# B01 取证与初步身份识别

- 批次：B01（取证与基线）
- 日期：2026-12-29
- 报告：`reports/B01-intake.md`
- 相关：`docs/reference-manifest.md`、`docs/baseline.md`、`docs/evidence-index.md`

> 本批没有成功启动参考客户端，因此没有 `[OBS]` 级事实。以下均为静态 `[BIN]` 证据、外部 `[DOC]` 证据或明确标注的 `[SPEC]` 假设。

## 1. 输入与工作区

- 用户提供的参考文件：仓库根目录 `F:\Projects\openzeroday\ZeroDay.jar`（59,798,279 B）与 `F:\Projects\openzeroday\ZeroDay.json`（22,302 B）。用户未附版本号、下载渠道、原始系统/架构或授权说明。
- 开始前（只改 `STATUS.md` 之前）`git status --short`：仅 `?? ZeroDay.jar`、`?? ZeroDay.json`；HEAD 为 `c12b4e4 B00: bootstrap reconstruction plan and batch prompts`，分支 `main`；B00 状态 `DONE`。
- 原始文件未移动、未修改。分析副本放在 `reference/`（被 `.gitignore` 忽略）；`reference/` 下只有这两个文件的副本。
- 已把 `/ZeroDay.jar`、`/ZeroDay.json` 加入 `.gitignore`，避免根目录原件被误提交；从未 `git add -f`。
- 证据原件、命令输出放在 `evidence/`（被忽略）。

## 2. 参考对象固定

| 对象 | 大小（字节） | SHA-256 |
| --- | ---: | --- |
| `ZeroDay.jar`（根目录原件 = `reference/ZeroDay.jar`） | 59,798,279 | `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12` |
| `ZeroDay.json`（根目录原件 = `reference/ZeroDay.json`） | 22,302 | `20C6291F99251EF933F6F9C82DDEFB7268B5DE82D2258EA9F6E95D780832351E` |

- 四个路径哈希一致（EV-B01-001，`evidence/B01-hashes.txt`）。
- 复核命令：`python tools/inspect_reference.py hashes ZeroDay.jar ZeroDay.json reference/ZeroDay.jar reference/ZeroDay.json`。
- 递归统计：2 个文件、0 个子目录、合计 59,820,581 字节。

## 3. 初步身份识别

### 3.1 容器与运行时

- `ZeroDay.jar` 可被 Python `zipfile` 以 JAR/ZIP 打开；13,130 个条目（名称均唯一），8,219 个 `.class`，4,362 个 `assets/*` 条目（45,991,001 B），`zeroday/*` 3,976 个条目（41,302,643 B）；压缩大小 57,191,675 B，解压大小 123,187,516 B；`testzip()` 返回 `None`（未发现 CRC 错误）（EV-B01-002）。
- `META-INF/` 只有 `MANIFEST.MF` 与 `sponge_plugins.json`（外加 maven 描述符）；`MANIFEST.MF` 仅 `Manifest-Version: 1.0`，没有 `Main-Class`；没有 `*.SF` / `*.RSA` / `*.DSA` 签名文件（EV-B01-002）。
- 类文件 major 版本分布：52（Java 8）7,800 个、51 227 个、50 181 个、49 10 个、53 1 个 → 以 Java 8 类文件为主（EV-B01-002）。
- 根条目：`LICENSE`、`Start.class`、`Updater.class`、`bungee.yml`、`fabric.mod.json`、`module-info.class`、`pack.png`、`plugin-config.bin`、`plugin.yml`、`velocity-plugin.json`（EV-B01-002）。
- 特征包/命名空间（两层的条目计数）：`com/viaversion` 3,716、`de/gerrygames` 299、`org/yaml` 257、`org/cef` 182、`net/optifine` 106、`net/minecraft` 37（EV-B01-002）。

### 3.2 产品名、版本、签名、许可证

- 产品名按用户提供为 **ZeroDay**。JAR 内也含 ZeroDay 品牌物证：`assets/minecraft/ZeroDay/` 下 225 个条目（如 `ThemeZeroDay.png`、`ZeroDayBG.png`、`ZeroDayBlur.png`、`ZeroDayNoBlur.png`、`ZeroDevelop-Title.png`、`clickgui/category/zerodays.png` 等）；类常量池出现 `zeroday/...` 命名空间、`addChatZeroDayMessage`、`store/intent/zerodevelop/...`、`getBuildVersion` 等（EV-B01-005）。
- 模块分类常量为 `COMBAT`、`MOVEMENT`、`RENDER`、`PLAYER`、`GHOST`、`MEME`、`ZERODAYS`（`zeroday/wozrbir.class` 常量池，EV-B01-005）。
- 版本/构建号：**UNKNOWN**。`ZeroDay.json` 的 `id=ZeroDay`、`releaseTime=2015-12-03T11:24:39+02:00`、`time=2024-12-18T21:42:45+02:00`（EV-B01-003）。未找到可信的产品版本号字段。
- 签名者/证书：未发现 JAR 签名（见 §3.1）。
- 许可证：根 `LICENSE` 为 GNU GPL v3 文本；内嵌 `fabric.mod.json` 声明 ViaVersion `4.3.2-SNAPSHOT`、`GPL-3.0`；`javaFlacEncoder/COPYING` 另有一个许可证文件（EV-B01-004）。未发现单独的 ZeroDay / ZeroDevelop 许可证文件。
- 内嵌模块描述符 `fabric.mod.json`、`plugin.yml`、`bungee.yml`、`velocity-plugin.json`、`META-INF/sponge_plugins.json` 都声明 ViaVersion 4.3.2-SNAPSHOT（EV-B01-004）。
- `ZeroDay.json` 的 library 列表含 `store.intent:ZeroDevelop-SDK:1.3.0`，下载地址指向 `github.com/WonderlandCentral/wonderland-repository`；同仓库还提供 `netty-all:4.1.42.Final`、`log4j-core:2.0-beta9-fixed` 的下载 URL（EV-B01-003）。

### 3.3 运行时/框架判断与置信度

| 判断 | 置信度 | 依据 | 尚未验证 |
| --- | --- | --- | --- |
| JVM / 以 Java 8 类文件为主的 Java 应用 | 高 | EV-B01-002（major 52 占 7,800 / 8,219）、EV-B01-003（`javaVersion.majorVersion=8`） | 实际运行所用 JRE 版本 |
| 基于 Minecraft 1.8.x 的客户端 JAR | 高（1.8 家族）/ 中（精确子版本） | EV-B01-003（`assets=1.8`、`mainClass=net.minecraft.client.main.Main`、`releaseTime` 2015-12-03）、EV-B01-002（`net/minecraft`、`net/optifine` 命名空间） | 具体是 1.8.8 还是 1.8.9 等；`releaseTime` 只是线索 |
| 内含基于 ZeroDevelop SDK 的 ZeroDay 模块化客户端代码 | 高 | EV-B01-005（品牌资源、模块枚举、`store/intent/zerodevelop/...`）、EV-B01-003（`ZeroDevelop-SDK` library） | 模块清单、实际功能与 UI 行为（B02 起） |
| 内嵌 ViaVersion 4.3.2-SNAPSHOT（及 ViaBackwards/ViaRewind 相关包与资源） | 高 | EV-B01-004、EV-B01-002（`com/viaversion`、`de/gerrygames`、`assets/viaversion`、`assets/viabackwards`、`assets/viarewind`） | 是否被裁剪/修改、构建与许可证义务细节 |
| 代码级重度混淆 | 高 | EV-B01-005、EV-B01-006 | 混淆算法全貌、是否另含动态保护 |
| 容器级加壳/加密 | 未发现 | EV-B01-002：ZIP 可正常逐条目读取 | 运行期是否有进一步保护为 UNKNOWN |

这是 `EV-B01-007 [SPEC]`，只作为假设，不作为事实。

### 3.4 静态可见的 URL / 外部线索（B01 初筛，不是协议清单）

从 `.class` 常量池扫到的字符串（EV-B01-005）包括：

- ViaVersion 相关：`https://viaversion.com`、`https://ci.viaversion.com/`、`https://dump.viaversion.com/...`、`https://github.com/ViaVersion/ViaVersion/issues`、`https://jo0001.github.io/ViaSetup` 等；
- Mojang / Xbox 登录相关：`https://authserver.mojang.com/`、`https://api.minecraftservices.com/...`、`https://login.live.com/...`、`http://auth.xboxlive.com`、`https://xsts.auth.xboxlive.com/...` 等（很可能是随包登录库的常量，归属待 B02 确认）；
- `https://api.spiget.org/v2/resources/19254/versions/latest?`：`[DOC]` Spiget API 显示资源 19254 的 `name` 是 `ViaVersion`（EV-B01-008），所以这个更新查询地址属于 ViaVersion，不是 ZeroDay 的官网/更新地址。
- 未发现明确的 ZeroDay / ZeroDevelop 官网或更新地址。B02 继续查证。
- JSON 中的 58 个库下载 URL：`libraries.minecraft.net` 46、`repo1.maven.org` 9、`github.com` 3（均为 `WonderlandCentral/wonderland-repository`，EV-B01-003）。

### 3.5 混淆与入口观察

- `javap -p` 显示 `Start` 与 `net.minecraft.client.main.Main` 都声明 `public static void main(String[])`；`Start.main` 字节码末尾 `invokestatic net/minecraft/client/main/Main.main`。`MANIFEST.MF` 没有 `Main-Class`，所以真实启动入口取决于启动器/启动命令，B01 不能确定（EV-B01-006）。
- `Updater` 的 `init()` 与 `a(String, byte[])` 字节码只有 `return`（静态观察为无操作）；`static` 块把 `a` 置 `false`（EV-B01-006）。
- 类名/方法名大量为无意义随机串（如 `zeroday/Sb8Z5eyi`、`zeroday/wozrbir`）；`SourceFile` 仍是 `Sb8Z5eyi.java` 这类名字；`Start` 的 `main` 使用 `invokedynamic`，常量池含 `java/lang/invoke/MutableCallSite` 与 `DES/CBC/PKCS5Padding` → 典型的字符串解密式代码混淆（EV-B01-006）。这不是容器加壳（ZIP 可读），但会增加 B02 静态还原成本。

## 4. 已知 / 未知

已知（证据见上）：

- 两个参考文件的哈希、大小与副本一致性（EV-B01-001）；
- JAR 是完整的 ZIP/JAR、8,219 个类、以 Java 8 类为主、无签名；内嵌资源与第三方模块元数据（EV-B01-002/004/005）；
- `ZeroDay.json` 声明的入口、Java 8、asset 1.8、48 个 library 及不完整字段（EV-B01-003）；
- 代码级重度混淆与静态入口分支（Start → Main）（EV-B01-006）；
- Spiget 19254 属于 ViaVersion，不是 ZeroDay 官网（EV-B01-008）。

未知（B02/B03 实验项）：

1. **版本/构建号、原始 OS/架构、来源与授权** — 用户未提供；文件内也无可靠版本号。
2. **能否启动、实际启动入口（Start 还是 Main，或启动器另有入口）** — 未运行。
3. **完整依赖闭包** — 48 个 library 不在仓库；`assetIndex` 为 `null`、`downloads` 为空；4 个 library 无 artifact；没有启动器。
4. **是否需要账号/在线校验、离线能否进入** — 未验证；不得绕过。
5. **用户可见功能/菜单/设置/快捷键、持久化与数据格式** — 未还原，留给 B02。
6. **是否还有其它保护/反调试/联网行为** — 只看到字符串与字节码线索，需静态和隔离动态验证。
7. **第三方组件的修改与许可证义务** — 见到 ViaVersion GPL-3.0 与 javaFlacEncoder/COPYING，未核对源码与完整义务。

## 5. 交给 B02 / B03 的实验

- B02：解包（只读副本）→ 类/包/资源清单；尝试恢复混淆后的字符串/模块名；整理 `assets/minecraft/ZeroDay` 资源语义；查 `store/intent/zerodevelop` 的 API 引用；查 `ZeroDay.json`/`mainClass` 与 `Start` 的关系；确认第三方库版本与许可证；梳理全部 URL 归属。
- B02：核对 `assets/minecraft/lang/en_US.lang` 等文本与可读配置里是否出现版本/菜单文案；查 `assets/minecraft/ZeroDay` 下是否有配置/语言文件。
- B03：在可快照的隔离 VM 中准备 Java 8 + 48 个库 + 1.8 assets/index（按 JSON 的 SHA-1 校验，来源合规），尝试启动并记录日志、窗口、第一次界面；遇到登录/付费/校验只记录不绕过；评估离线行为。具体前提见 `docs/baseline.md`。
- B03：以同一隔离快照反复启动，测启动耗时、窗口尺寸/DPI/语言/主题，形成 golden 证据。

## 6. 隔离与安全说明

- 按 `AGENTS.md` §3，参考构建只在隔离 VM/沙箱中运行；当前宿主无可用隔离设施，且 `ZeroDay.json` 的依赖闭包不完整，所以 B01 **没有在宿主机执行 JAR（也没有用 java -jar / -cp 启动它）**。详见 `docs/baseline.md` 的环境探测记录。
- 未把任何账号、Token、Cookie 或用户数据写入仓库或日志。
