# B04 — 可构建内核与壳层（进行中）

- 状态：**IN_PROGRESS**（2027-01-01，用户明确“继续 直至输出源码”后提前启动；B03 三条 P0 黄金仍 BLOCKED，未把 B03 记为 DONE）
- 一句话结论：已产出可编译、可启动、可冒烟测试的 Java 8 Swing 壳层源码与一键脚本；它只实现启动/窗口/主菜单/浅层导航/壳配置/退出，业务功能未实现，候选差分尚未接入。

## 1. 技术栈决策（ADR-B04-001）

- 采用 **Java 8 + Swing**，无第三方依赖；用 JDK 8 javac 编译、Java 8 运行时启动（本机 `jre1.8.0_481`）。
- 理由：B02 证据确认参考运行在 Java 8 家族；完整的 Minecraft/Forge/LWJGL 栈需要版权受限的游戏资源与库，本仓库不能把原厂素材当自己的代码，也不能离线取得。详见 `docs/architecture.md` ADR-B04-001。
- 后果：B04 只做壳层结构，不声称 Minecraft 画面等价；不加载参考二进制、不复用原厂图片/字体。壳配置是独立的 `<data-dir>/ZeroDay/shell.properties`，不冒充参考的 `Configuration.txt` / `Settings.json`。

## 2. 交付物

| 文件 | 说明 |
| --- | --- |
| `src/main/java/org/openzeroday/shell/Main.java` | 入口：`--data-dir`、`--self-test`、`--smoke`、`--help`；headless 保护；日志/错误到 stderr |
| `src/main/java/org/openzeroday/shell/ShellConfig.java` | 默认值、加载、校验已知 key、boolean/int、排序写入临时文件 + 原子 move 保存 |
| `src/main/java/org/openzeroday/shell/ShellFrame.java` | 854×480 深色 Swing 窗口；标题 `ZeroDay B22.2`；主菜单 Single Player / Multiplayer / Settings... / Quit Game；Select World/Multiplayer/Options 浅层壳页和返回；保存设置、退出前保存 |
| `scripts/build.ps1` | 查找 JDK8+ javac/jar（JAVA_HOME/PATH/已知路径），编译到 ignored `build/classes` 并打 `build/OpenZeroDay.jar` |
| `scripts/run.ps1` | 启动 jar，支持 `-DataDir`/`-SelfTest`/`-Smoke` |
| `scripts/test.ps1` | 构建 + 配置往返 self-test + Swing smoke（窗口/按钮验证）|
| `.gitignore` | 新增 `/build/` |

## 3. 实际运行（已运行）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\test.ps1
```

实际输出（2027-01-01）：

```
javac: C:\Program Files\Eclipse Adoptium\jdk-8.0.502.7-hotspot\bin\javac.exe
built: F:\Projects\openzeroday\build\OpenZeroDay.jar
java: C:\Program Files\Java\jre1.8.0_481\bin\java.exe
B04 SHELL SELFTEST PASS: F:\Projects\openzeroday\work\B04\selftest\selftest
java: C:\Program Files\Java\jre1.8.0_481\bin\java.exe
B04 SHELL SMOKE PASS: title=ZeroDay B22.2 buttons=13 labels=[Single Player, Multiplayer, Settings..., Quit Game, Create New World, Play Selected World, Cancel, Scanning for games on your local network, Direct Connect, Add server, Cancel, Save Settings, Cancel]
B04 SHELL TEST PASS
```

- self-test：默认值（title 854×480 showFps=true）、禁/启设置、保存、重新加载、路径 `ZeroDay/shell.properties`、文件存在、写后恢复。
- smoke：真实创建 Swing 窗口，断言标题为 `ZeroDay B22.2`、按钮包含 4 个主菜单项和导航/设置控件，然后关闭。
- 首次构建曾因 `Main.java` 把 void `setBoolean` 用于 `check()` 编译失败；已修正并重跑通过。
- 没有运行参考客户端（B04 不需要）；没有复制原厂素材。

## 4. 矩阵 / 证据

- `docs/parity-matrix.md` 未把任何 P0 行改为 PASS：B04 壳层测试不是参考业务功能通过。矩阵仍 **12 UNTESTED / 3 BLOCKED / 0 PASS**。
- 新增 `EV-B04-001`（[TEST] B04 构建 + self-test + smoke，命令/结果见上）。
- B03 仍 `IN_PROGRESS`：B03 的 3 条 BLOCKED（T-F-023-002、T-F-024-001、T-F-024-002）和 G3 缺口保留；B04 是在用户“继续 直至输出源码”直接指令下的提前启动，不表示 B03 完成。

## 5. 未完成 / 风险

- 尚未实现 B04 的候选级差分（`run --target candidate` 仍未接此壳层）；未做候选对参考壳层的可执行对比。
- 壳层 UI 与参考视觉不同（Swing 替代 Minecraft 渲染）；仅壳结构/配置/退出冒烟，不声称视觉等价。
- 壳配置为独立的 `shell.properties`，不是参考的 `Configuration.txt`/`Settings.json` 格式；F-023/F-024 业务逻辑完全未实现。
- 打包只生成普通 jar（无签名/安装器）；干净环境需 JDK8+。
- 下一步：B04 收尾（candidate 驱动/比较、壳层差分），或按用户指令继续 B05 前先确认 B03/B04 的缺口边界。

## 6. 下一批入口条件

B04 仍需满足 G4（candidate 按 README 构建启动、壳层与配置/持久化通过已有差分用例、无占位计入完成）后才能 `DONE`。当前仅达到“可构建可启动壳层 + 冒烟”。

## 7. Git

- `be202ae31b0c5a3c8051a4e4755781e05d79d06c` — `B04: bootstrap Java 8 Swing shell with build and smoke tests`（源码/脚本/报告/README）。
- `6a1f83989623a47130285eb21cba94e6ed289ba0` — `B04: normalize shell documentation line endings`（README 与 architecture 行尾归一，清除 `git diff --check` 噪声）。
- 已推送 `origin/main`；工作区干净由 `scripts/check.ps1 -RequireClean` 复核。
