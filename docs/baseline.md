# B01 隔离启动基线

- 批次：B01（取证与基线）
- 日期：2026-12-29
- 结论：**参考对象已固定；隔离运行未执行。** 阻塞原因是当前宿主没有可用的隔离 VM/沙箱，且仅有的两个文件不足以补全标准启动依赖闭包。未在宿主机直接运行参考构建（遵守 `AGENTS.md` §3）。

> **B03 更新（2026-12-30）**：用户随后明确授权“你可以通过pcl2启动游戏进行动态调试”。B03 在用户现有 PCL2 2.13.1.1 环境取得了部分 `[OBS]`（`EV-B03-005…010`，见 `docs/runtime-observations.md`）。本文件保留 B01 当时的阻塞事实，不追改历史；**隔离 VM/干净快照仍未完成**，不会把用户现有环境写成隔离基线。

## 1. 环境

| 项 | 值 | 备注 |
| --- | --- | --- |
| 主机 OS | Windows NT 10.0.19045.0 | 宿主桌面 |
| PowerShell | 5.1.19041.7802 | |
| 工作目录 | `F:\Projects\openzeroday` | |
| Git HEAD | `c12b4e4`（B00 初始化提交） | B01 开始时 |
| Java（本机工具） | Eclipse Adoptium Temurin 1.8.0_502（build 1.8.0_502-b07，64-Bit Server VM） | 仅确认存在，**未用于运行参考构建** |
| Python | 3.14.6 | 用于只读 ZIP/JSON 检查 |
| 当前用户是否管理员 | 否 | 无法启用/管理隔离设施 |
| HypervisorPresent | True | 仅宿主信息，不等于有可用沙箱 |

原始探测输出：`evidence/B01-environment.txt`（SHA-256 `8EEA7F2D3E62CDD9351AEB686A589E7E445D0C87A74678C3A26728AEC57EAF3A`）。该文件是环境记录，不是参考客户端行为证据，因此不占用 `EV-*` 编号。

## 2. 隔离设施探测（2026-12-29）

| 设施 | 检查 | 结果 | 可用 |
| --- | --- | --- | --- |
| Windows Sandbox | `Test-Path C:\Windows\System32\WindowsSandbox.exe` | `False` | 否 |
| WSL | `wsl --list --verbose`；注册表 `HKCU:\Software\Microsoft\Windows\CurrentVersion\Lxss` | 无已注册发行版（Lxss 子键 0 个）；`wsl.exe` 输出用法提示 | 否 |
| Hyper-V VM | `Get-VM`；服务 `vmms` / `vmcompute` / `HvHost` | 服务 Running；`Get-VM` 报 “You do not have the required permission…”；当前用户非管理员 | 不可确认/不可用 |
| VirtualBox | `Get-Command VBoxManage` | 缺失 | 否 |
| VMware | `Get-Command vmrun` | 缺失 | 否 |
| Docker | `Get-Command docker` | 缺失 | 否 |
| QEMU | `Get-Command qemu-system-x86_64` | 缺失 | 否 |

判定：没有任何可用的隔离运行设施（无法先快照、无法限制网络），因此**没有尝试**在宿主机或其它地方启动 `ZeroDay.jar`。不存在 B01 的启动日志、截图、窗口信息、启动耗时或首屏观察；这些均为 `UNKNOWN`。

## 3. 静态前置条件（影响后续启动实验）

依据 EV-B01-002 / EV-B01-003：

- `reference/` 只有 `ZeroDay.jar` 与 `ZeroDay.json` 两个文件；没有库目录、assets 目录、启动器或安装器。
- `ZeroDay.json`：`mainClass=net.minecraft.client.main.Main`、`javaVersion.majorVersion=8`、`assets=1.8`、`minimumLauncherVersion=14`、`inheritsFrom` 缺失。
- 48 个 library：44 个有 `downloads.artifact`，5 个有 `downloads.classifiers`，5 个有 `natives`；4 个没有 `artifact`（`lwjgl-platform:2.9.2-nightly-20140822`、`jinput-platform:2.0.5`、`twitch-platform:6.5`、`twitch-external-platform:4.5`，仅有 natives classifiers）。
- `assetIndex` 为 `null`（没有 `id/url/sha1/size/totalSize` 对象）；`downloads` 为 `{}`；没有客户端本体下载信息。
- JAR 虽内嵌 4,362 个 `assets/*` 条目（含 `assets/minecraft` 4,302 个，其中 225 个在 `assets/minecraft/ZeroDay/`），但 `ZeroDay.json` 仍缺少 asset index 对象；是否足以替代完整 assets 目录：`UNKNOWN`。
- JAR 内没有 `lwjgl` 条目（`lwjgl` 在 JSON 的 library 列表里，必须另外提供）。
- 无合法测试账号/凭证；若后续出现登录、激活、付费或联网校验，只截图/记录，**不绕过**。

## 4. 隔离启动/观察步骤（待执行，不是本批结果）

以下步骤供 B03 或后续批次在获得隔离 VM 后使用；本批没有执行：

1. 在可快照的隔离虚拟机（或等效沙箱）内准备 Java 8；先做快照；尽量断网/隔离网络。
2. 仅复制 `reference/ZeroDay.jar`、`reference/ZeroDay.json` 的分析副本到该 VM 的测试目录；不要带入宿主账号数据。
3. 按 `ZeroDay.json` 的 48 个 library URL 获取依赖（逐个校验声明的 SHA-1）；准备 assets index `1.8` 与所需 assets（来源需可公开核验并记 `[DOC]`）；记录每个文件的 SHA-256。
4. 启动方式：`MANIFEST` 没有 `Main-Class`；`net.minecraft.client.main.Main` 与 `Start` 都有 `main`（Start → Main，EV-B01-006）。用哪个入口由启动器实际启动命令确认，不在 B01 假设。
5. 记录：从进程启动到首个可见窗口的耗时、窗口标题/尺寸、DPI/缩放、语言、主题、日志、首屏文字与版本串；截图/日志保存到 `evidence/` 并按 `EV-B0x-###` 登记。
6. 若出现登录/激活/付费/联网校验：截图并记录，不提供真实凭证；若没有合法测试账号则停止，把后续可观察性记为 `BLOCKED`；不绕过校验。
7. 测试离线启动与重复启动（含快照重置）；记录产生的配置/缓存文件位置与内容摘要。

候选启动参数（仅来自 `ZeroDay.json.minecraftArguments`，**未执行**）：

```text
--username <test_account> --version ZeroDay --gameDir <isolated_dir>
--assetsDir <assets_dir> --assetIndex 1.8 --uuid <uuid>
--accessToken <token> --userProperties {} --userType legacy
```

## 5. 阻塞与解除条件

**阻塞（B01 运行基线）**

- 缺：可快照、可断网的隔离 VM/沙箱（当前宿主非管理员，Windows Sandbox 不存在，WSL 无发行版，Hyper-V 无权限）。
- 缺：完整依赖闭包（48 个 library、assets/index、可能的启动器配置）。
- 缺：合法测试账号（若启动需要登录）。

**下一步需要谁提供什么**

- 由维护者/用户提供一台隔离 VM（或启用可用的 Windows Sandbox）及快照/恢复方式；最好再提供原本启动该构建所用的启动器配置或库/assets 目录（同样先哈希固定、只放本地）。
- 之后按 §4 执行，把结果登记为 `EV-B03-###` / `[OBS]`。

## 6. 本批退出判定

B01 的门槛是“参考对象已固定 + 基线尝试（成功或具体阻塞）已记录”。参考对象哈希与副本已固定（EV-B01-001），静态识别完成，运行基线给出具体阻塞与下一步条件 → 满足 B01 的退出条件，可以标 `DONE`；但 **“能在隔离环境启动”仍是 UNKNOWN，不得当作已通过**。
