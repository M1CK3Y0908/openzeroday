# 参考构建清单

> 本文件是元数据，不包含构建本身。不得把构建产物、密钥或用户数据粘贴到公开仓库。

## 基本信息

- 产品名（用户提供）：ZeroDay
- 版本/构建号：B01 时 UNKNOWN；B03 运行时窗口标题直接观察到 `ZeroDay B22.2`（EV-B03-005/006）。`ZeroDay.json` 中 `id` 为 `ZeroDay`，`releaseTime` 为 `2015-12-03T11:24:39+02:00`，`time` 为 `2024-12-18T21:42:45+02:00`；底层 Minecraft 精确子版本仍未确认（EV-B01-003）。
- 用户提供的路径/来源说明：用户直接放在仓库根目录的 `ZeroDay.jar` 与 `ZeroDay.json`（未附下载渠道、原始发布页或授权说明）。分析副本位于 `reference/`（被 `.gitignore` 忽略）。
- 获取日期：2026-12-29
- 原始系统/架构：UNKNOWN。`ZeroDay.json` 声明 `javaVersion: {component: "jre-legacy", majorVersion: 8}`，库清单带多平台 `rules` / `natives`。B03 在用户现有环境实测 Windows 10 x64 + Java 8u481（EV-B03-005），但这不能证明原始目标 OS/架构（EV-B01-003）。
- 是否已在隔离环境运行：否。当前宿主没有可用隔离 VM/沙箱，按 `AGENTS.md` §3 未在宿主机运行；详见 `docs/baseline.md`。
- 授权/公开范围备注：来源与授权范围 UNKNOWN；只作本地分析，原件不进入 git。

## 文件清单

递归统计：2 个文件、0 个子目录、合计 59,820,581 字节。

| 相对路径 | 大小（字节） | SHA-256 | 类型 | 备注 |
| --- | ---: | --- | --- | --- |
| `ZeroDay.jar` | 59,798,279 | `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12` | ZIP/JAR | 用户原件（仓库根目录）；分析副本 `reference/ZeroDay.jar` 同哈希（EV-B01-001） |
| `ZeroDay.json` | 22,302 | `20C6291F99251EF933F6F9C82DDEFB7268B5DE82D2258EA9F6E95D780832351E` | JSON | 用户原件（仓库根目录）；分析副本 `reference/ZeroDay.json` 同哈希（EV-B01-001） |

## 不可变性核对

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath 'ZeroDay.jar','ZeroDay.json','reference\ZeroDay.jar','reference\ZeroDay.json'
```

- 复核日期：2026-12-29
- 复核人/代理：lead（AI 代理）
- 结果：一致。四个路径的 SHA-256 两两相同：JAR `136B1EFE…CA12`，JSON `20C6291F…351E`（EV-B01-001，`evidence/B01-hashes.txt`）。

## 已知损坏或不完整

- `ZeroDay.jar` 的 ZIP 完整性检查 `testzip()` 返回 `None`（未发现 CRC 错误）；13,130 个条目、名称无重复（EV-B01-002）。
- 未提供安装器、启动器或依赖目录；`reference/` 只有 2 个文件。
- `ZeroDay.json` 缺少 `assetIndex` 对象（当前为 `null`）、`downloads` 为空对象；48 个 library 中 4 个没有 `downloads.artifact`（只有 natives classifiers）。按该 JSON 不能直接还原完整启动依赖闭包（EV-B01-003）。
- 未提供来源、版本号、原始系统/架构与授权信息；运行基线因无隔离环境而未执行（见 `docs/baseline.md`）。
