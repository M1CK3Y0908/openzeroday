# 批次状态

> 状态只允许：`TODO`、`IN_PROGRESS`、`BLOCKED`、`DONE`。
> `DONE` 表示该批次的退出条件已经满足，且结果已经提交并推送；不是“聊完了”或“写了个计划”。

| 批次 | 名称 | 状态 | 前置 | 报告 | 备注 |
| --- | --- | --- | --- | --- | --- |
| B00 | 仓库、规则与提示词 | `DONE` | 无 | [reports/B00-bootstrap.md](reports/B00-bootstrap.md) | 初始化提交 |
| B01 | 取证与基线 | `DONE` | 用户提供构建产物 | [reports/B01-intake.md](reports/B01-intake.md) | 参考对象已哈希固定并做静态识别；隔离运行基线 `BLOCKED`（无可用隔离 VM/沙箱 + 依赖闭包不全），见 [docs/baseline.md](docs/baseline.md) |
| B02 | 静态侦察与解剖 | `DONE` | B01 `DONE` | [reports/B02-static-recon.md](reports/B02-static-recon.md) | 16 个模块、50 条功能目录（全 `INVENTORY`/`UNKNOWN`）、协议/数据/依赖/未知项；字符串未全解、模块名未知 |
| B03 | 等价性测试基座 | `IN_PROGRESS` | B02 `DONE` | [reports/B03-parity-harness.md](reports/B03-parity-harness.md) | 已实现 `parity/reference_driver.py`（自动启动快照/OCR/自动点 `Back to title screen`/world-flow）。3 次 startup/recovery + 3 次 world-flow 均 `OBSERVED`（EV-B03-018）；**12 条 P0 已采黄金→`UNTESTED`，3 条仍 `BLOCKED`**；0 PASS，G3 未满足 |
| B04 | 可构建内核与壳层 | `BLOCKED` | B03 `DONE`（未达成；用户指令提前启动） | [reports/B04-core-runtime.md](reports/B04-core-runtime.md) | **2027-01-01 用户指示“不要自己重写游戏 而是反混淆jar”：自研 Swing 壳层路线暂停**（历史提交 be202ae/6a1f839/03bdd37 保留）；G4 未满足；候选驱动实验只在本地 git stash（未提交、未推送）。改为 D01 |
| B05 | P0 核心功能切片 | `TODO` | B04 `DONE` | — | 按功能目录逐条闭环 |
| B06 | 外部依赖等价 | `TODO` | B05 `DONE` | — | 已下线的一方可本地模拟；在线第三方按合规方式接入；自动更新/遥测处理 |
| B07 | 其余功能补齐 | `TODO` | B06 `DONE` | — | P1/P2、导入导出、插件、快捷键、本地化等 |
| B08 | 加固与兼容性 | `TODO` | B05/B06/B07 `DONE` | — | 边界、性能、离线、安全审查 |
| B09 | 发布与最终验收 | `TODO` | B08 `DONE` | — | 干净机器复现、最终报告、打标签 |
| D01 | 原 JAR 反混淆与反编译（用户 2027-01-01 指令，B00–B09 计划外的新轨道） | `IN_PROGRESS` | 用户指令；参考 JAR 已哈希固定 | [reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) | **2027-01-01 续做：local-seed 模板使 VALID 1,221→1,465；app 写回仍 1,832，仍两子门未过**。字符串：75,460 call_sites / 22,837 indy String / 1,357 DES helper / 1,953 clinit cipher；2,740 种子类、外层/父类顺序规则；本轮识别 `ldc2_w K; lxor; lstore_N` 局部种子模板，**VALID 1,465（+244：241 zeroday+3 external）/ NO_BLOB 396 / NO_SEED 879**；新增 2,060 个 `j[]` chunk、clinit_sites2 2,559；selftest **65/65**；旧 1,221 全保留。app：局部/单值传播后 **concrete 2,761（413 类/893 方法）**、写回 **1,832（314 类/666 方法，含 18 构造器）**（新 +1 concrete 为 no_helper，未物化）；未物化 929 concrete；其余 20,076 app 站点未解；传播 11 轮未证明不动点，inferred_methods 1,483。重命名：480,531 符号；变量 411,994 E3；内部类型 **2,653（2,653 文件改名）/字段 7,425/方法 4,552**（effective 17,791 含自动 ctor 3,144 与 override 17）；全部 E1=0/E2=0/E3；最终源码 **3,977 `.java` / 54,654,775 B / agg `441b48ef…bcef`**（本轮未变），`verify_restored.py` rc0/0 errors、重放 0 mismatch、Audit PASS、`build.ps1` OK，jar 21,020,144 B / SHA-256 `921E33EB…27C554`。**5,651 stub 未减少；反射 58 参数、24 站点文件 572 声明、14,077 潜在 override 方法组未改；D01 仍 `IN_PROGRESS`，不得称完成/行为等价。** 详见报告 §41–46、EV-D01-034…048、[docs/deobfuscation.md](docs/deobfuscation.md) §11–15 |

## 当前阻塞

- **B03 `IN_PROGRESS`（driver 已实现，12 条黄金）**：用户 2026-12-30 明确授权“可以通过pcl2启动游戏进行动态调试”。`parity/reference_driver.py` 在用户授权快照上自动运行 3 次 startup/recovery 与 3 次 world-flow：标题 `ZeroDay B22.2`（10.08–10.13 s）、`Startup took` 11589–13117 ms；6/6 启动后是 `GuiMemoryErrorScreen` → 自动点 `Back to title screen` → 主菜单；3/3 从空存档 Create New World → 进世界 → RSHIFT 开/关 Search ZeroDay → RIGHT 展开 TabGUI。见 EV-B03-018、`parity/results/B03-reference-driver-runs.json`、`parity/goldens/B03-startup-and-world.json`。
- **仍未满足 G3**：12 条 `UNTESTED`，3 条仍 `BLOCKED`（F-023-002 模块持久化、F-024-001/002 设置编辑）；0 PASS；没有实现通过；真实黄金负向对照已做（EV-B03-028）；`run_parity.py run --target reference` 已接入参考 driver（EV-B03-029）。环境是用户现有安装的副本（非隔离 VM/干净快照）；启动固定先出 `GuiMemoryErrorScreen`（NPE `iekfwgtfyplv.D48aWJBX9cM:1217`），需恢复操作；`-Xmx8192m` 与 PCL 的 12288m 不同；不能当 B09 干净机复现。
- **B04 `BLOCKED`（路线暂停，不是完成）**：用户 2027-01-01 指示“不要自己重写游戏 而是反混淆jar”。自研 Swing 壳层路线停止；G4 未满足（未接候选差分、壳层不是参考行为等价实现）。无提交的候选驱动实验保存在本地 stash（`B04 candidate-driver work paused...`），未推送。
- **D01 `IN_PROGRESS`（续做六轮后仍远未完成）**：当前本机忽略树 `src/main/java/zeroday/` 为 **3,977 `.java` / 54,654,775 B / agg `441b48ef…bcef`**；`python tools\deobf\verify_restored.py` → **rc 0 / 49.8 s / errors 0 / 3980 files**；`build\zeroday-src\build.ps1` → `build OK`，jar 21,020,144 B / SHA-256 `921E33EB…27C554`。**5,651 方法仍为 `D01 stub`，行为不等价。** 字符串：本轮 local-seed 模板（`ldc2_w K; lxor; lstore_N`，无 static seed 字段；`rd_decrypt.py`/`rd_decrypt_eval.py`/selftest 65/65）批量 `decrypt_all2.py` 得 **VALID 1,465 / NO_BLOB 396 / NO_SEED 879**（旧 1,221 全保留；+244 类、+2,060 j chunk、clinit 2,559）；`j_all2.jsonl` SHA-256 `085A4A66…BD1738`、`seeds2.tsv`。以新表重跑 app：局部 concrete 1,472 不变；传播 11 轮（closure 7,999 / trace 7,685 / inferred 1,483）→ **2,761 concrete / 413 类 / 893 方法**（+1，no_helper）；物化仍 **1,832 站点 / 314 类 / 666 方法 / 18 构造器**（`materialize_iter5.log`），未物化 929；最终源码本轮未变。重命名：变量 411,994 E3；成员批次显式 14,630 + ctor 3,144 + override 17 = effective 17,791；`rd_rename_Audit`（`src_var_strings`→`string_member_src3`）PASS（texts 3977/changedTokens 153,395/decls 480,531/refs 965,491/errors 0）。**未达 100% 重命名门**：反射/override/KEEP 缺口不变；不能证明动态反射安全。字符串门/重命名门均未过。源码树 `.gitignore`、不入库。见 [reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) §40–46、`EV-D01-034…048`、[docs/deobfuscation.md](docs/deobfuscation.md) §11–15。
- **D01 下一入口**：(1) 归类剩余 NO_BLOB 396 + NO_SEED 879 的模板/无 cipher 集合；对新增 241 类的 param-key 站点做调用上下文/多值分析（不要强行单值）；处理 missing_key_synthetic 52 组/99 站点、剩余 mismatch 8/31、placeholder 17/74；再物化 clinit 2,559 明文与恢复非解密副作用；处理 331/1,188→396/879 未覆盖与 5,651 stub。(2) 解密 58 反射参数/逐项 `KEEP_CONTRACT`；处理 14,077 潜在 override 组；推进剩余类型/字段/方法，每批 verify+audit。(3) 17 个占位文件与 JNIC 20 native 未还原；D01 不能在完成这些前标 `DONE`。

## 下一步（给代理）

1. 读取 `AGENTS.md`、`PLAN.md`、本页、最近一份 `reports/` 与 `docs/deobfuscation.md`；续做前看 `reports/D01-deobfuscation.md` §40–46、`EV-D01-034…048`、`docs/deobfuscation.md` §11–15、`tools/README.md` D01 续做节与 `tools/deobf/rd_rename/README.md`。
2. **当前轨道是 D01 反混淆原 JAR（用户 2027-01-01 明确指令）**：继续反混淆/反编译，不要继续自研游戏壳层；不要运行原客户端/JNIC native，不加载/执行原 JAR；种子运行的是 `work/deobf/rd/seedproto` 的独立转译 helper。
3. 当前最好还原源码在 `src/main/java/zeroday/`（本机忽略目录；检查点 `d01-rd-before/`、`...-rename/`、`...-member-rename/`、`...-strings/`、`...-propagation/`、`...-2arg-fix/`）；`python tools\deobf\verify_restored.py` 复现 **0 errors（rc 0）**。字符串 `work/deobf/rd/decrypt/`（`j_all2.jsonl`、`clinit_sites2.tsv`、`seeds2.tsv`、`decrypt_all2.log`）；app `work/deobf/rd/app_sites/`（`propagated_sites.tsv`、`propagated_inferred.tsv`、`materialized.tsv`、`materialized_iter4.tsv`）；种子 `work/deobf/rd/seed/`；改名 `work/deobf/rd/rename/`。下一步优先剩余 NO_* 模板、多值上下文、missing_key/mismatch/clinit；不要重复已完成批次。
4. 反编译产物/原厂源码/明文不得提交（AGENTS.md §3/§4）；只提交工具、脚本与文档。`src/main/java/zeroday/` 已加入 `.gitignore`；`work/`、`build/` 也忽略，绝不 `git add -f`。`docs/parity-matrix.md` 的 `UNTESTED`/`PASS` 未改，D01 本批不算功能通过。
5. B03 的 3 条 BLOCKED 仍待参考侧实验（如恢复 B03 轨道）；B04–B09 暂停，直到用户重新指定。
