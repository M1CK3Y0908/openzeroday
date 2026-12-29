# 依赖、第三方组件与许可证线索（B02）

- 批次：B02；日期：2026-12-30
- 证据：`EV-B01-003/004/005`、`EV-B02-001/007/008/009`
- 方法：`ZeroDay.json` 的 48 个 library 条目 + JAR 内包/描述符/许可证文件；未联网解析依赖版本冲突。

## 1. 运行时与框架

| 项 | 事实 | 证据 |
| --- | --- | --- |
| JVM | 类文件 major 52 占 7,800/8,219；`ZeroDay.json` `javaVersion.majorVersion=8`、component `jre-legacy` | EV-B01-002、EV-B01-003 |
| Minecraft | `assets=1.8`、`mainClass=net.minecraft.client.main.Main`、库版本与 1.8 系列一致；**精确子版本 1.8.x 未确认** | EV-B01-003、EV-B01-007 |
| 架构 | 未运行；库清单含多平台 `rules` / `natives`（linux/osx/windows，twitch windows-32/64） | EV-B01-003 |
| 启动器 | 用户未提供；`ZeroDay.json` 缺 `assetIndex`/`downloads`；`ZeroDay.json` 的 library 仍缺 4 个 artifact（只有 natives classifiers） | EV-B01-003 |
| 资源 | `assets` 1.8；JAR 内 4,362 个 assets 条目；无 `assetIndex` 对象 | EV-B01-002/003 |

## 2. `ZeroDay.json` 声明的 48 个 library

完整 48 行（含每个 URL/SHA-1/size）见 `evidence/B01-version-json-summary.txt`。按用途分组：

| 组 | 名称/版本（原文） |
| --- | --- |
| 图形/输入/音频 | `org.lwjgl.lwjgl:lwjgl:2.9.4-nightly-20150209`、`lwjgl_util:2.9.4…`、`lwjgl-platform:2.9.4…`（仅 natives）、`lwjgl:2.9.2-nightly-20140822`、`lwjgl_util:2.9.2…`、`lwjgl-platform:2.9.2…`（仅 natives）、`net.java.jinput:jinput:2.0.5`、`jinput-platform:2.0.5`（natives）、`jutils:1.0.0`、`tv.twitch:twitch:6.5`、`twitch-platform:6.5`（natives）、`twitch-external-platform:4.5`（natives）、`com.paulscode:{codecjorbis,codecwav,libraryjavasound,librarylwjglopenal,soundsystem}`、`javazoom:jlayer:1.0.1`、`org.slick2d:slick2d-core:1.0.0` |
| 网络/协议 | `io.netty:netty-all:4.1.42.Final`（github Wonderland）、`org.apache.httpcomponents:httpclient:4.3.3`、`httpcore:4.3.2`、`commons-logging:1.1.3`、`javax.servlet:javax.servlet-api:3.1.0`、`org.eclipse.jetty:{jetty-io,jetty-http,jetty-util,jetty-server,jetty-servlet}:9.4.35.v20201120` |
| 认证/在线 | `com.mojang:authlib:1.5.21`、`com.mojang:realms:1.7.59`（另见（内嵌）`openauth` 41 条目、Xbox/Mojang URL 常量） |
| 序列化/日志/工具 | `com.google.code.gson:gson:2.2.4`、`com.google.guava:guava:17.0`、`net.sf.jopt-simple:jopt-simple:4.6`、`org.apache.commons:commons-lang3:3.3.2`、`commons-io:2.4`、`commons-codec:1.9`、`commons-compress:1.8.1`、`net.sf.trove4j:trove4j:3.0.3`、`it.unimi.dsi:fastutil:8.2.1`、`com.ibm.icu:icu4j-core-mojang:51.2`、`java3d:vecmath:1.5.2`、`oshi-project:oshi-core:1.1`、`net.java.dev.jna:jna:3.4.0`、`platform:3.4.0`、`org.apache.logging.log4j:log4j-api:2.0-beta9`、`log4j-core:2.0-beta9-fixed`（github Wonderland） |
| ZeroDevelop | `store.intent:ZeroDevelop-SDK:1.3.0`（github Wonderland，声明 SHA-1 `f9fe2b5a…`） |
| 其它 | `org.eclipse.jetty…` 已列；`com.paulscode…` 已列 |

- URL host 统计：`libraries.minecraft.net` 46、`repo1.maven.org` 9、`github.com/WonderlandCentral/wonderland-repository` 3（`EV-B02-009`）。
- 这些 library **不在**工作区/参考文件里（`reference/` 只有 jar+json）；B02 只下载并校验了 `ZeroDevelopSDK-1.3.0.jar`（SHA-1 与清单一致，`EV-B02-001`），用于读 Javadoc/API，没有执行。
- 清单本身未给许可证字段；许可证需逐库核对（见 §4）。
- 注意：4 个缺 `artifact` 的库是 `lwjgl-platform:2.9.2…`、`jinput-platform:2.0.5`、`twitch-platform:6.5`、`twitch-external-platform:4.5`，只有 `downloads.classifiers` 的 natives（`EV-B01-003`）。

## 3. JAR 内嵌第三方组件（非清单）

| 组件 | 包/条目 | 证据/线索 |
| --- | --- | --- |
| ViaVersion 4.3.2-SNAPSHOT | `com/viaversion/**` 3,716 条目；`assets/viaversion/**`；`fabric.mod.json` id `viaversion`、`GPL-3.0` | EV-B01-004、EV-B02-009 |
| ViaBackwards / ViaRewind | `assets/viabackwards/**`、`assets/viarewind/**`、`de/gerrygames/**` 299 条目、`us/myles/**` 13 | EV-B01-002/004 |
| OptiFine | `net/optifine/**` 106 条目；`assets/minecraft/optifine/**` 34 | EV-B01-002 |
| MCEF / CEF | `org/cef/**` 182 条目；`net/montoyo/**` 19；`assets/mcef/**` 3 | EV-B01-002、EV-B02-009 |
| Gson / javassist / snakeyaml / fastutil（shaded） | 大量 `com/viaversion/**/libs/**`、`org/yaml/**` 257 | EV-B01-002 |
| OpenAuth（推断） | `openauth/**` 41 条目（`openauth.microsoft` 24 / model 13） | EV-B01-002 |
| ZeroDevelop SDK API 引用 | `store/intent/zerodevelop/**`（3 个 `zeroday` 类常量池提到 `Module`；7 个 `zeroday` 类引用 `store/intent/zerodevelop`）；SDK 类本身**不在** JAR 内 | EV-B02-004/007/009 |
| JNIC 原生保护 | `dev/jnic/lib/*.dat` 12 个（合计约 19.5 MB）；`dev/jnic/**` 14 条目；5 个 zeroday 类引用 `dev/jnic`；`Client` 静态初始化有 `System.load`/`$jnicClinit` | EV-B01-002、EV-B02-008 |
| HWID | `store/intent/hwid/HWID`（1 个类，引用 JNIC） | EV-B02-008 |
| FLAC 编码器 | `javaFlacEncoder/**` 44 条目；`javaFlacEncoder/COPYING`（另一个许可证文件） | EV-B01-002、EV-B01-004 |
| 音频 | `javazoom:jlayer:1.0.1`（JSON library）；`assets/minecraft/ZeroDay/**/*.wav` 3 个 | EV-B01-003、EV-B02-009 |
| 其它可读命名空间 | `org/cef`、`balliware`（2 条目）、`us/myles`、`de/gerrygames`；其余大量为 `zeroday/**` 混淆类 | EV-B01-002 |

## 4. 许可证线索

- 根 `LICENSE`：GNU GPL v3 文本（35,148 B，`EV-B01-004`）。
- `fabric.mod.json`：`license: "GPL-3.0"`；`META-INF/maven/com.viaversion/**/pom.xml` 也在（ViaVersion 的元数据）。
- `javaFlacEncoder/COPYING` 存在（另一许可证文件，内容未逐条核对）；`javaFlacEncoder/README` 也存在。
- 未发现 ZeroDay / ZeroDevelop 自己的 LICENSE 文件（根级只有 GPLv3 文本；`EV-B02-002` 根条目）。
- 第三方组件（尤其是 OptiFine、ViaVersion GPL-3.0、MCEF/CEF、JNIC）的许可证义务与再分发限制未核对完整；在引入或分发前必须登记 `THIRD_PARTY.md` 并逐项确认。
- 参考构建来源与授权范围仍是 `UNKNOWN`（B01 §4）。

## 5. 外部服务/工具

- 外部服务：见 `docs/protocols.md`（Mojang/Xbox、ViaVersion 的站点/dump/Spiget、library 下载源）。
- B02 使用的本机分析工具（不进入产品依赖）：Python 3.14.6、JDK 8 javap、CFR 0.152、Vineflower 1.10.1（JDK 17.0.12 运行）、ASM 9.7.1。来源/哈希见 `tools/README.md` 与 `EV-B02-001`；下载自 Maven Central，仅放 `work/tools/`（被忽略）。

## 6. 未解决

- 48 个 library 哪些实际必要的完整闭包；`assets=1.8` 对应的 asset index 对象及文件清单。
- ViaVersion / ViaBackwards / ViaRewind 的精确版本（只有 ViaVersion descriptor 4.3.2-SNAPSHOT 明确；ViaFabric 等只是 `recommends`）。
- 内嵌 shaded 库的版本（ViaVersion 自带 gson/javassist/snakeyaml/fastutil/kyori adventure；`pom.properties` 可读但未逐项整理）。
- SDK 1.3.0 与客户端内部模块框架的绑定调用关系（`EV-B02-004`）。
- JNIC 原生库行为、HWID 的用途与合规性。
