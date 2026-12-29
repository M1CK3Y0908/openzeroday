# 网络协议与外部端点（B02 静态初稿）

- 批次：B02；日期：2026-12-30
- 方法：只扫描 `.class` 常量池中的 URL 字符串、`ZeroDay.json` 的 library URL，以及内嵌第三方库元数据。**没有抓包、没有运行客户端、没有发任何客户端请求。**
- 证据：`EV-B01-005`（URL 字符串）、`EV-B01-003`（库 URL/日志配置 URL）、`EV-B01-008`（Spiget 归属）、`EV-B02-009`（协议目录计数）。
- 注意：字符串出现在常量池里只证明“该 URL 在代码里”，**不证明** ZeroDay 运行时会请求它；很多是本该库（authlib/openauth/ViaVersion）自带。

## 1. 静态可见的端点

### 1.1 Mojang / Xbox 登录（很可能来自随包认证库）

`EV-B01-005` 的常量池 URL 扫描包含：

| 主机/URL | 角色（推断） |
| --- | --- |
| `https://authserver.mojang.com/` | 旧版 Mojang 认证服务器 |
| `https://login.live.com/oauth20_authorize.srf`、`oauth20_desktop.srf`、`oauth20_token.srf` | Microsoft OAuth |
| `https://user.auth.xboxlive.com/user/authenticate`、`http://auth.xboxlive.com`、`https://xsts.auth.xboxlive.com/xsts/authorize` | Xbox Live / XSTS |
| `https://api.minecraftservices.com/authentication/login_with_xbox`、`/entitlements/mcstore`、`/minecraft/profile` | Minecraft 服务 |
| `https://account.live.com/activity` | 账户活动页 |

来源：`openauth/**`（41 个条目）与随包 `com.mojang:authlib:1.5.21` 等库的常量（`EV-B01-002/003`）。ZeroDay 自己是否强制这些流程、是否有额外授权校验：`UNKNOWN`。不绕过任何登录/授权。

### 1.2 ViaVersion（内嵌第三方）

| URL | 说明 |
| --- | --- |
| `https://viaversion.com`、`https://viaversion.com/rewind` | 官网/项目 |
| `https://ci.viaversion.com/` | CI |
| `https://dump.viaversion.com/%s`、`.../documents` | 诊断/dump 服务 |
| `https://github.com/ViaVersion/ViaVersion/issues` | issue |
| `https://jo0001.github.io/ViaSetup` | 文档链接 |
| `https://docs.adventure.kyori.net)` | 文档（字符串带右括号） |
| `https://api.spiget.org/v2/resources/19254/versions/latest?` | ViaVersion 更新检查；Spiget API 确认资源 19254 的 `name=ViaVersion`（EV-B01-008），**不是 ZeroDay 自己的更新地址** |

### 1.3 ZeroDay 自身

- 未从常量池发现可归属 ZeroDay / ZeroDevelop 官网、更新或遥测地址（`EV-B01-005`）。
- `Updater.class` 的 `init()`/`a(String,byte[])` 是字节码空实现（`EV-B01-006`）——**不能推断**整个客户端没有更新/联网逻辑。
- 字符串可能被类内 DES 加密（`EV-B02-005`），所以“未发现”只表示当前扫描范围内没有明文 URL。
- 是否还有登录/授权服务器：`UNKNOWN`（列入 `docs/open-questions.md`）。

### 1.4 依赖下载地址（启动元数据，不是运行时协议）

- `libraries.minecraft.net` 46 个 URL、`repo1.maven.org` 9 个、`github.com` 3 个（都为 `WonderlandCentral/wonderland-repository`：netty-all、log4j-core、ZeroDevelop-SDK）→ `EV-B01-003`。
- 48 个 library 里 44 个有 artifact，5 个只有 natives classifiers，4 个无 artifact（`EV-B01-003`）。
- `logging.client.file.url = https://launcher.mojang.com/v1/objects/50c9cc4af6d853d9fc137c84bcd153e2bd3a9a82/client-1.7.xml`（`EV-B01-003`）。
- 缺 `assetIndex`、`downloads` 字段，见 `docs/baseline.md`。

## 2. 协议/报文层（静态结构）

- 随包 ViaVersion 有 33 个 protocol 目录，覆盖 Minecraft 1.8 与 1.9…1.19 系列转换（如 `protocol1_8`、`protocol1_9to1_8`、…、`protocol1_19to1_18_2`）；`de/gerrygames` 下有 ViaRewind 相关类与 `protocol1_7_6_10to1_8`、`protocol1_8to1_9`（`EV-B02-009`）。
- ViaVersion 自带的映射数据在 `assets/viaversion/data/*.json`、`assets/viabackwards/data/*.json` 等（例如 mapping-1.10.json…mapping-1.19.json、block mappings）；格式细节见 `docs/data-formats.md`。
- SDK 暴露的包模型（`EV-B02-007`）：`PacketChat`、`PacketInteract`、`PacketDigging`、`PacketPlace`、`PacketPlayer`、`PacketAction`、`PacketInput`、`PacketSwing`、`PacketHotbar`、`PacketKeepAlive`；服务端方向有 `PacketChat`、`PacketTime`、`PacketExplosion`、`PacketPosition`、`PacketVelocity`、`PacketCloseWindow`、`PacketKeepAlive`。这是 **SDK 开发者 API** 的子集，不等于实际 Minecraft 线协议全量。
- 真正 Minecraft 1.8 协议的握手/压缩/加密/play 报文没有做逐字段验证（B02 不做动态分析；核心类被混淆）。列为 B03 实验：抓取启动→主菜单→进服的日志，或在不联外网的情况下用本地模拟服务。

## 3. 认证、加密与遥测

- 未发现 ZeroDay 专属证书/签名（JAR 无 `*.RSA/*.SF`，`EV-B01-002`）。
- 端点/认证是否使用 TLS、是否 pin 证书：`UNKNOWN`。
- 遥测/崩溃上报：未发现可归属 URL；`dump.viaversion.com` 属 ViaVersion；`UNKNOWN`。
- 不新增/不绕过任何在线校验或付费检查；后续若遇到登录/激活/付费提示仅记录并标 `BLOCKED`。

## 4. 待验证实验（B03）

1. 在隔离 VM（断网或有网络记录）启动，抓包/UDP/TCP 目标清单，和本文静态 URL 对照。
2. 验证主菜单是否发起任何 ZeroDay 自建请求（本机代理/DNS 日志）。
3. 验证 ViaVersion 是否默认开启（主界面/设置/日志）。
4. 验证 `openauth` 的登录入口是否被 ZeroDay 调用；若必须正版账号，记录并停止，不绕过。
