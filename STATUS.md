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
| D01 | 原 JAR 反混淆与反编译（用户 2027-01-01 指令，B00–B09 计划外的新轨道） | `IN_PROGRESS` | 用户指令；参考 JAR 已哈希固定 | [reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) | **2027-01-01 续做至第 10 轮：javac override 图真实整组 +7,388 方法（累计方法 19,354）；VALID 1,673/helper 1,355/1,357；app 写回仍 1,832；两子门仍未过**。字符串：75,460 call_sites / 22,837 indy String / 1,357 DES helper / 1,953 clinit cipher；2,740 种子类；**VALID 1,673 / NO_BLOB 424 / NO_SEED 643**；helper 覆盖 1,355/1,357（剩 2 JNIC）；j_all2 SHA-256 `EE2348CA…F9C0A9`；selftest 67/67；clinit_sites2 2,586。app：**2,761 concrete / 413 类 / 893 方法**；写回 **1,832 / 314 类 / 666 方法 / 18 构造器**；未物化 929 concrete；其余 20,076 未解。重命名：变量 411,994；类型 2,653；字段 15,391（7,425+7,966）；方法 **19,354**（前两批 4,552+17，非 override 组 7,397，override 图组 7,388）；自动 ctors 3,144；全部 E1=0/E2=0/E3；最终源码 **3,977 `.java` / 55,716,649 B / agg `f40943dd…0bf3`**，verify rc0/43.2 s/0 errors、Audit PASS、`build.ps1` OK，jar 21,132,069 B / SHA-256 `F655E1F0…C8358`。**5,651 stub 未减少；剩余约 15,800 非 E3 方法、反射 58 参数、24 文件 572 声明、KEEP 表未完成；D01 仍 `IN_PROGRESS`。** 详见报告 §40–50、EV-D01-034…056、[docs/deobfuscation.md](docs/deobfuscation.md) §11–19 |

## 2027-01-01 17:15 目标扩展：继续至输出完整 src（用户直接指示）

- 用户指示“继续 直至输出完整src”。目标已扩展为在保持 `javac 0`/构建/审计前提下恢复 **5,651 个 `D01 stub` 方法体、17 个占位类、20 native/JNIC 边界**；`goal-d1bc11ad-3df4-4cc2-ac00-6789363089a8` 已编辑为完整源码目标，`maxGoalRounds=40`、`roundsStarted=8`、active。原 D01 prompt 的“不重新反编译/不顺手处理 stub/JNIC”边界按最新用户指示扩展；后续重新反编译/native 尝试会单独记录。
- 起始树同 §50：**3,977 `.java` / 55,716,649 B / agg `f40943dd…0bf3`**、`verify_restored` rc0/43.2 s、jar 21,132,069 B / `F655E1F0…C8358`。当前完整文件树已打包（本地忽略）：`work/deliverables/d01-src-current.zip` 11,158,953 B，SHA-256 `8f6d17bd065fda5924bbfcc71841723bfc17ce1ce30167aceaa234a2f182827e`（3,977 `.java` + manifest + verify 日志）。
- 盘点：5,651 stubs / 2,240 文件：5,538 `decompiled body had javac errors` + 113 `missing override`；`$vfClinit$` 1,937、`a` 890、`b` 364、`gMZV...` 286 等；17 占位类只有 Vineflower 失败注释；`vine_clean` 3,975 文件/101,190,954 B，其中 `Couldn't be decompiled` 1,584 行/728 文件。**本轮已试但不采用**：CFR 0.152 对 17 占位产出 31 文件（含新嵌套类）但套入后 javac **1008 errors**（非法 Java/伪块/`void var`），未合并；Procyon 全 JAR 仅处理 4 个 zeroday 类、占位 0；Vineflower 1.10.1/1.12.0 对占位仍失败注释；CFR `KaKNDHzPeDmRB` 仅 7/220 方法。**没有减少 stub/占位，没有新源码同步**；下一步先建立老名→当前 E3 名符号重映射 + ASM Remapper 逐方法恢复 raw 有实体的逻辑方法。详见报告 §51（未完成，D01 仍 `IN_PROGRESS`）。

### 第 9 轮（2027-01-01 18:xx）：old→current 映射 + ASM 重映射 JAR 管线（未改源码）

- `tools/deobf/build_old_to_current.py`：old `symbols.jsonl` 经四层 mapping 组合出 old→current：类型 2,653、字段 22,850（`rename_cur2` 校验 0 miss）、方法 35,154（7,388 在旧 inventory 的 miss 正好是 method3b 改名，映射含之）；TSV owner 改为 internal slash（第一次 dotted owner 导致 ASM 未命中，已修）。
- `tools/deobf/rd_restore_RemapJar.java`（ASM 9.6 commons）：原 `work/B02/ZeroDay.jar` → `work/deobf/remap/ZeroDay-currentnames.jar`（59,621,831 B）；javap 验证字段/方法/descriptor 已为当前名（`restoredField001758` 等）。`restore_scan.py`/`restore_apply.py` 已写好，可按名匹配重映射 Vineflower 方法体并写副本（尚未对 src 应用）。
- 重映射 JAR 的 Vineflower 反编译需 `--no-remove-synthetic --no-remove-bridge`（否则 synthetic 方法被删→空壳）；`--only` 单类测试只出壳，需整 JAR；整 JAR `work/deobf/remap/vine_out4` 后台 job `pwsh-0cb8558c603a4590` 进行中（排除卡住的 `zeroday/qhwxfxdnbdjrcou`），**本轮结束时尚未落地输出**，src 仍未变（final8，5,651 stub/17 占位不变）。详见报告 §52。

### 第 10 轮（2027-01-01 晚）：首批 **79 个 stub 方法体**恢复（5,651 → 5,572）

- 管线修正：映射 owner 改 internal slash；remapped JAR 的 zip entry 名同步改；Vineflower 必须显式 `--remove-synthetic=false --remove-bridge=false`；全 JAR 会被 `qhwxfxdnbdjrcou`/`qmrblkgvxxbvona` 卡住，改为 `tools/deobf/restore_chunk_decompile.py`（stub-only JAR + `ext-deps.jar`，80 类/块、90 s 超时二分、跳过已知卡类）。当前 1,369 个 stub 类块输出合并 `work/deobf/remap/vine_partial2`；scan：matched_body 1,257、invalid_raw_param 1,158、remap_failed 730、ambiguous 74、no_candidate 1,218。
- `restore_apply.py` 首轮恢复 99 个，verify 报语法/类型错误逐文件回退，最终保留 **79 个方法 / 79 文件**（`call` 69、`next` 2、8 个其它逻辑方法）；**stub 5,651 → 5,572（-79）**；同步到 `src`/`build`。恢复只替换 stub 方法体（保留签名）；无行为等价测试（B03 仍未满足）；17 占位、20 native、剩余 crypto/clinit helper 仍在；D01 仍 `IN_PROGRESS`。
- 最终（首批恢复后）：**3,977 `.java` / 54,569,312 B / agg `aacc635d…8696`**（`manifest-final9-name0.txt`）；`verify_restored` **rc0 / 55.3 s / errors 0 / 3980 files**；`build.ps1` OK、3,960 .class、jar **21,134,767 B** SHA-256 `8FDBD61F…BAB83`；检查点 `work/deobf/d01-rd-before-stub-restore1/`。详见报告 §53、`EV-D01-057…058`。

### 第 11 轮（2027-01-01 20:xx）：分块输出合并，第二批 **16 个方法**恢复（5,572 → 5,556；累计 -95）

- `vine_chunks3` 142 块合并 → **1,844 个唯一 stub 类**（`vine_partial3`）；在 5,572 stub 树上 `restore_apply` 得 53 候选，逐文件回退语法/类型错误文件（22+3 个）后保留 **16 个新方法 / 15 文件**（`call` 10、`computeNext` 2、`toString`/`AMwtKG`/`restoredMethodThird01283`/`restoredMethodSecond00557`）；**stub 5,572 → 5,556**；未同步任何失败文件。
- 最终：**3,977 `.java` / 54,570,867 B / agg `65b5271c…decd`**（`manifest-final10-name0.txt`）；`verify_restored` **rc0 / 61.3 s / errors 0 / 3980 files**；`build.ps1` OK、3,960 .class、jar **21,134,819 B** SHA-256 `F05F0320…CE7C`；检查点 `work/deobf/d01-rd-before-stub-restore2/`。17 占位、20 native、5,556 stubs 仍在；B03 未满足；D01 `IN_PROGRESS`。详见报告 §54、`EV-D01-059…060`。

### 第 12 轮（2027-01-01 21:xx）：参数别名/lambda 修复，第三批 **59 个非 crypto 方法**恢复（5,556 → 5,497；累计 -154）

- `restore_apply.py` 解析数字/关键字参数名（`$VF was` 别名、排除已声明局部）→ `invalid_raw_param` 1,538→264、`restored` 53→1,311；lambda 参数 quirk 修复 7 次；新增 `skip_crypto_body`（Cipher/SecretKey/DESKeySpec/IvParameterSpec/MessageDigest 或 `$vfClinit$`，跳过 1,092）→ 219 候选。
- 219 候选逐文件回退后保留 **59 方法 / 59 文件**（`apply` 47、`compareTo` 3、`load`/`onSuccess`/`gMZV...` 等）；**stub 5,556 → 5,497**；try8/try9 的 1,311 候选未同步。最终：**3,977 `.java` / 54,588,797 B / agg `353585c7…2d02`**（`manifest-final11-name0.txt`）；`verify_restored` **rc0 / 53.8 s / errors 0 / 3980 files**；`build.ps1` OK、3,960 .class、jar **21,136,725 B** SHA-256 `36878A09…DD27`；检查点 `work/deobf/d01-rd-before-stub-restore3/`。17 占位、20 native、crypto/clinit 大量未恢复、5,497 stubs 仍在；B03 未满足；D01 `IN_PROGRESS`。详见报告 §55、`EV-D01-061…062`。

### 第 13 轮（2027-01-01 21:xx）：定向补齐 384 个缺失类，第四批 **4 个方法**（5,497 → 5,493；累计 -158）

- 含 stub 的 2,144 文件中有 396 个无块输出；`tools/deobf/restore_chunk_missing.py`（10 类/块、45 s 超时二分）产出 **384 类**，10 个单类超时跳过；合并 `vine_partial4` **2,228 唯一类**。restore_apply：`restored=222`、`skip_crypto_body=1,322`、`remap_failed=1,379`、`invalid_raw_param=327`、`no_candidate=2,042`、`ambiguous=163`、`no_remap_file=42`。
- 222 候选 verify 回退后保留 **4 方法 / 4 文件**（`restoredMethodSecond00557`、`restoredMethodSecond04237`、`getObject`、`restoredMethodThird01283`）；**stub 5,497 → 5,493**；其余 218 未同步。最终 **3,977 `.java` / 54,591,734 B / agg `cd137ffc…038b`**（`manifest-final12-name0.txt`）；`verify_restored` **rc0 / 45.9 s / errors 0 / 3980 files**；`build.ps1` OK、3,960 .class、jar **21,137,436 B** SHA-256 `AA9939D6…9EC7`；检查点 `work/deobf/d01-rd-before-stub-restore4/`。5,493 stubs、crypto/clinit 1,322 跳过、17 占位、20 native；B03 未满足；D01 `IN_PROGRESS`。详见报告 §56、`EV-D01-063…064`。

### 第 14 轮（2027-01-02）：$vfClinit$ 静态初始化块批量恢复 **1,548 个**（5,493 → 3,945；累计 -1,706）

- G: 本机环境：安装 Python 3.12.10；使用现有 JDK 25；从本机 `.minecraft\libraries` + `libraries.minecraft.net`/`repo1.maven.org` 汇集 42 个依赖到 `work/deps-mc/`，生成 `work/B03/launch-template-g.txt` 并更新本地 `build/zeroday-src/classpath.txt`（均忽略）；基线 verify rc0/58.5 s/0 errors。此前 F: 的 3 个待推提交已成功推送（`47d3cd2..b29c59f`）。
- 诊断：5,493 stub 中 **1,937 个 `$vfClinit$`**（1,926 no_candidate + 11 no_remap_file）；16 个 partial4 rem 文件为全 NUL 损坏输出。新增 `tools/deobf/restore_clinit.py`：从 `vine_partial4` 提取顶层 `static {}` 内联到当前 `static { $vfClinit$(); }` 并删 `$vfClinit$()` stub 方法；`return;`→`break d01_clinit;`（1,904），外层 `d01_clinit: { try { ... } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new RuntimeException(e); } }`（受检 crypto 异常包装，[SPEC] 成功路径假设）；quirk generic 242/keyword 4/lambda 2。`restored=1898`（`restore_try12e_report.json`）。
- 新增 `tools/deobf/restore_repair.py`：按 javac 报错行将 bool 字面量运算→0/1（889 处）、`(boolean)0/1` 去 cast（1,377 处）；其他错误（98 enum 类、47 cannot find symbol、残量 `(boolean)(expr)` 等）文件回退 src（`repaired_files=947`、`reverted_files=350`）。try12e 修复前 4,204 errors → 修复后 **rc0 / 76.6 s / errors 0 / 3,977 files**；相对旧 src 变更 **1,548 文件**；stub **5,493 → 3,945**；检查点 `work/deobf/d01-rd-before-stub-restore5/`。
- 最终：**3,977 `.java` / 66,956,314 B / agg `5abcaaab…46bc`**（`manifest-final13-name0.txt`）；`verify_restored` **rc0 / 71.4 s / errors 0 / 3980 files**；`build.ps1` OK、**6,613 `.class`**、jar **24,498,766 B** SHA-256 `B0ED969F…5DCD`；交付 zip 14,615,677 B SHA-256 `9e7f0930…283b`。仍 **3,945 stub**、17 占位、20 native、crypto/helper `skip_crypto_body=1,322` 未恢复、`remap_failed_body=1,379`、ambiguous 163、invalid_raw_param 327、10 超时类；B03 未满足；D01 `IN_PROGRESS`。详见报告 §57、`EV-D01-065…066`。

### 第 15 轮（2027-01-02）：放开 crypto/字符串 helper，恢复 **1,228 个方法**（3,945 → 2,717；累计 -2,934）

- `restore_apply.py` 新增 `--allow-crypto`：仅跳过 `$vfClinit$`，普通 crypto body 用 `try { ... } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new RuntimeException(e); }` 包裹（[SPEC] 成功路径假设）；在 3,945 stub 树：`restored=1540`、`crypto_wrapped=1322`、`remap_failed_body=1379`、`no_candidate=494`、`invalid_raw_param=327`、`ambiguous=163`、`no_remap_file=42`、keyword 94/generic 63/lambda 10（`restore_try13_report.json`）。
- 校验逐轮回退：首轮 15 语法错误/5 文件（4 `Unable to resugar constructor` + `RestoredClass0933` 数字 lambda）；次轮 1,640 errors/136 文件（cannot find symbol 963、int↔boolean 454、String→Object[] 48、bool→byte 17 等）；再 5 个 `unreported exception` 单文件（`RestoredClass2535`、`PgrsGnhduo`、`RestoredClass0027`、`adcnohwjmmfngwsesjrgynvpnsmtw`、`RestoredClass2606`）；最终 **rc0 / 65.3 s / errors 0 / 3,977 files**。合计回退 146 文件/312 候选，保留 **1,228 方法/1,228 文件**；**stub 3,945 → 2,717**；检查点 `work/deobf/d01-rd-before-stub-restore6/`。
- 最终：**3,977 `.java` / 70,231,944 B / agg `afa9a345…e343`**（`manifest-final14-name0.txt`）；`verify_restored` **rc0 / 67.4 s / errors 0 / 3980 files**；`build.ps1` OK、6,613 `.class`、jar **25,384,722 B** SHA-256 `25E995A1…2336`；交付 zip 15,439,803 B SHA-256 `4222b5f0…3e56`。仍 **2,717 stub**、17 占位、20 native；`remap_failed_body=1,379`、`no_candidate=494`、`invalid_raw_param=327`、`ambiguous=163`、`no_remap_file=42`、10 超时类；B03 未满足；D01 `IN_PROGRESS`。详见报告 §58、`EV-D01-067…068`。


### 第 16 轮（2027-01-02）：参数类型/槽位别名匹配恢复 **28 个方法**（2,717 → 2,689；累计 -2,962）；CFR 分块工具

- `restore_apply.py` 新增：参数列表不等时忽略参数名只比类型列表（`type_only_match=1945`）；原始参数名 `varN` 按 JVM 槽位（static 0/实例 1，long/double 占 2 槽）替换为 `methodParamN`（`slot_alias_fixed=587`，否则 `invalid_raw_param=34`）。2,717 stub 树：`restored=637`、keyword 233 / generic 164 / crypto_wrapped 95 / lambda 27 / `remap_failed_body=1505` / `no_candidate=494` / `no_remap_file=42` / `ambiguous=5`（`restore_try14_report.json`）。
- verify 逐轮回退：首轮 52 errors/16 文件（12 文件 `Unable to resugar constructor` + `RestoredClass0933` 数字 lambda 等）；次轮 4,966 errors/313 文件（cannot find symbol 3,255、int↔boolean 998 等）；再 5 个单文件（`...1624`、`...Gnhduo`、`...0027`、`...mtw`、`...2606`）；最终 **rc0 / 66.4 s / errors 0 / 3,977 files**。合计回退 334 文件/609 候选，保留 **28 方法/28 文件**；**stub 2,717 → 2,689**；检查点 `work/deobf/d01-rd-before-stub-restore7/`。
- 新增 `tools/deobf/restore_chunk_cfr.py`：CFR 0.152 分块（40 类/块、`--hidebridgemethods false`、150 s、6 并发）反编译剩余 stub 类 → `work/deobf/cfr_stub_out/zeroday` 共 1,278 文件（69 块/63 ok/6 单类超时：`PgrsGnhduo`、`RestoredClass0262/2064/2180`、`mcyuvitsf`、`wozrbir`；2,229.4 s）。试跑 `restore_try15`：`restored=1626` 但 verify rc1 / 5,317 errors（CFR 输出 `** GOTO lblNN`、try 外 `catch`、`void varN_N;`），未合入 src。
- 最终：**3,977 `.java` / 70,261,962 B / agg `e6f07131…2756`**（`manifest-final15-name0.txt`）；`verify_restored` **rc0 / 85.4 s / errors 0 / 3,977 files**；`build.ps1` OK、6,613 `.class`、jar **25,393,168 B** SHA-256 `7C199FF6…1173`；交付 zip 15,446,030 B SHA-256 `a87e49ce…fd23`。仍 **2,689 stub**、17 占位、20 native；B03 未满足；D01 `IN_PROGRESS`。详见报告 §59、`EV-D01-069…070`。


### 第 17 轮（2027-01-02）：CFR 过滤后恢复 **16 个方法**（2,689 → 2,673；累计 -2,978）

- `restore_apply.py` 新增 `--cfr`：跳过 CFR `failed to decompile`（`remap_failed_body=271`）与含 `** GOTO`/`break blockNN;`/`blockNN:`/`void varN_N;`/`cfr_ldc_` 的 body（`cfr_unstructured=1820`）；2,689 stub 树 + `cfr_stub_out`：`restored=92`、`type_only_match=1939`、`keyword_call_fixed=11`、`no_candidate=464`、`no_remap_file=37`、`ambiguous=5`（`restore_try16_report.json`）。
- verify 逐轮回退：首轮 701 errors/35 文件（String→Lookup 449、int→char lossy 134、int→boolean 53、cannot find symbol 9、重复变量等）；再 `RestoredClass0027`、`RestoredClass1963`（code too large）、`RestoredClass2606`；最终 **rc0 / 96.6 s / errors 0 / 3,977 files**。合计回退 38 文件/76 候选，保留 **16 方法/12 文件**；**stub 2,689 → 2,673**；检查点 `work/deobf/d01-rd-before-stub-restore8/`。
- 最终：**3,977 `.java` / 70,273,620 B / agg `44e4a0f8…d0b8`**（`manifest-final16-name0.txt`）；`verify_restored` **rc0 / 96.6 s / errors 0 / 3,977 files**；`build.ps1` OK、6,613 `.class`、jar **25,396,477 B** SHA-256 `29F2BD79…3879`；交付 zip 15,448,472 B SHA-256 `2d2cdb5f…c13b`。仍 **2,673 stub**、17 占位、20 native；B03 未满足；D01 `IN_PROGRESS`。详见报告 §60、`EV-D01-071…072`。


### 第 18 轮（2027-01-02）：放宽 CFR 块标签形态恢复 **14 个方法**（2,673 → 2,659；累计 -2,992）

- `restore_apply.py` 新增 `--cfr-blocks`：允许 CFR 合法 Java 标签块 `blockNN: { ... break blockNN; }`，仍拒绝 `** GOTO`/`void varN_N;`/`cfr_ldc_`/`failed to decompile`；2,673 stub 树 + `cfr_stub_out`：`restored=492`、`type_only_match=1932`、`cfr_unstructured=1401`、`remap_failed_body=271`、`no_candidate=464`、`no_remap_file=37`、`keyword_call_fixed=145`、`ambiguous=5`、`invalid_raw_param=3`、`crypto_wrapped=2`、`slot_alias_fixed=2`（`restore_try17_report.json`）。
- verify 逐轮回退：首轮 118 errors/40 文件（`'catch' without 'try'` 70、`illegal start of expression` 37 等）；次轮 3,121 errors/189 文件（String→Lookup 2,157、int→boolean 409、cannot find symbol 225 等）；再 9 个单文件（`wptrzxntvayav`、`RestoredClass0027`、`RestoredClass0455`、`trzum`、`RestoredClass1963`、`RestoredClass1861`、`RestoredClass2606`、`TigOTE`、`ijdydispffawvrwrssftgtchf`）；最终 **rc0 / 95.4 s / errors 0 / 3,977 files**。合计回退 238 文件/478 候选，保留 **14 方法/12 文件**；**stub 2,673 → 2,659**；检查点 `work/deobf/d01-rd-before-stub-restore9/`。
- 最终：**3,977 `.java` / 70,298,827 B / agg `976fe7c0…c36e`**（`manifest-final17-name0.txt`）；`verify_restored` **rc0 / 95.4 s / errors 0 / 3,977 files**；`build.ps1` OK、6,613 `.class`、jar **25,401,719 B** SHA-256 `F729DE6B…5EF0`；交付 zip 15,453,061 B SHA-256 `78ee086b…5135`。仍 **2,659 stub**、17 占位、20 native；B03 未满足；D01 `IN_PROGRESS`。详见报告 §61、`EV-D01-073…074`。


### 第 19 轮（2027-01-02）：方法级回退工具 + Vineflower 候选恢复 **102 个方法**（2,659 → 2,557；累计 -3,094）

- 新增 `tools/deobf/restore_revert.py`：每轮 verify 后按 `file:line: error:` 映射到最内层方法体，仅回退该方法的 stub body（name+params 匹配），无法映射才整文件回退；此前整文件回退丢失的好方法得以保留。
- 在 2,659 stub 树 + `vine_partial4` 运行 `restore_apply.py --allow-crypto`：`restored=594`、`type_only_match=1909`、`remap_failed_body=1495`、`slot_alias_fixed=542`、`no_candidate=494`、`keyword_call_fixed=215`、`generic_call_fixed=153`、`crypto_wrapped=95`、`no_remap_file=42`、`invalid_raw_param=29`、`lambda_param_fixed=27`、`ambiguous=5`（`restore_try18_report.json`）。
- 15 轮 verify：错误数 50/4,950/1/26/20/3/14/5/16/2/4/5/1/1/0，逐轮回退 16/408/1/19/12/3/14/5/8/1/1/2/1/1 方法，整文件回退 0；合计回退 492 方法，保留 **102 方法/99 文件**；**stub 2,659 → 2,557**；检查点 `work/deobf/d01-rd-before-stub-restore10/`。
- 最终：**3,977 `.java` / 70,567,887 B / agg `af8cae1b…2a83`**（`manifest-final18-name0.txt`）；`verify_restored` **rc0 / 77.5 s / errors 0 / 3,977 files**；`build.ps1` OK、6,613 `.class`、jar **25,481,913 B** SHA-256 `842B5C4B…441E`；交付 zip 15,525,194 B SHA-256 `9cb8a32c…181d`。仍 **2,557 stub**、17 占位、20 native；B03 未满足；D01 `IN_PROGRESS`。详见报告 §62、`EV-D01-075…076`。


### 第 20 轮（2027-01-02）：CFR 超时类并入 + 方法级回退恢复 **94 个方法**（2,557 → 2,463；累计 -3,188）

- 6 个 CFR 单类超时类（`-Xmx5g`、420 s）重跑，4 个产出（`RestoredClass0262` 18 方法、`RestoredClass2064` 36、`RestoredClass2180` 37、`mcyuvitsf` 61）并入 `cfr_stub_out`；`PgrsGnhduo`、`wozrbir` 无输出。
- 2,557 stub 树 + `cfr_stub_out`（`--allow-crypto --cfr-blocks`）：`restored=476`、`type_only_match=1836`、`cfr_unstructured=1310`、`no_candidate=464`、`remap_failed_body=275`、`no_remap_file=24`、`keyword_call_fixed=141`、`ambiguous=5`、`invalid_raw_param=3`、`slot_alias_fixed=2`、`crypto_wrapped=1`（`restore_try19_report.json`）。
- `restore_revert.py` 24 轮（总错误 3,457；首轮 100/39 文件，次轮 3,301/193 文件，后段单文件 code too large/IOException/未初始化），回退 382 候选（371 方法级 + 1 整文件），保留 **94 方法/33 文件**（`bthfDnFyiEs2XAqKBBxOrEvbEOu` 14、`iekfwgtfyplv` 11、`KaKNDHzPeDmRB` 10 等）；**stub 2,557 → 2,463**；检查点 `work/deobf/d01-rd-before-stub-restore11/`。
- 最终：**3,977 `.java` / 70,692,549 B / agg `03d63f7e…35dd`**（`manifest-final19-name0.txt`）；`verify_restored` **rc0 / 98.2 s / errors 0 / 3,977 files**；`build.ps1` OK、6,613 `.class`、jar **25,506,466 B** SHA-256 `3BF3FE6A…EECB`；交付 zip 15,545,709 B SHA-256 `45992f81…17fb3`。仍 **2,463 stub**、17 占位、20 native；B03 未满足；D01 `IN_PROGRESS`。详见报告 §63、`EV-D01-077…078`。
- 第 21 轮准备：`restore_clinit.py` 用 `cfr_stub_out` 的 `static {}` 试跑 `vfclinit_stubs=389`、`restored=379`（`restore_try20`，未 verify/未同步）。


### 第 21 轮（2027-01-02）：无新增（负面结果记录；stub 维持 2,463）

- CFR `static {}` 恢复 `$vfClinit$` 尝试：`restore_clinit.py ... cfr_stub_out ... restore_try20` → `vfclinit_stubs=389`、`restored=379`、`return_to_break=138`、`inline_site_missing=9`；`restore_revert.py` 5 轮全部整文件回退（10,102 errors/242 文件 not a statement 6,282/illegal start 3,734；425 errors/135 文件 cannot find symbol 150/enum 87/int→boolean 85/static final 87；再 1、1 文件），**0 保留**。CFR 静态块含 `false ^ true;`、`0 - 0;`、`v2 = v2;` 残留与未声明 `var9`/`v0`/`var1_1`。
- CFR 选项 `--forcetopsort`/`--forcetopsortaggress`/`--aexagg`/`--antiobf` 对 `DviyBoNAT3IaRIyDR` 的 goto/void 数量无改善；Procyon 0.6.0 无目标方法（仅 246 个 indy 辅助类）；JD-Core 1.3.0-RC-1 `ClassCastException` 无输出；Vineflower 1.12.0 单类 `parsing failure!`；`PgrsGnhduo`、`wozrbir` CFR 最终无输出。
- 在 2,463 stub 树重跑 Vineflower 候选（`restored=457`）15 轮回退后 0 保留（平台）。剩余 2,463 = `$vfClinit$` 389 + 其他 2,074（vine=failed & cfr void 523/goto 375/block 272/failed 249；vine=ok 但编译失败 482；无输出 77 等）。树未变（同 `manifest-final19-name0.txt`，`03d63f7e…35dd`）；无 src 同步/构建；B03 未满足；D01 `IN_PROGRESS`。详见报告 §64、`EV-D01-079`。

## 当前阻塞

- **B03 `IN_PROGRESS`（driver 已实现，12 条黄金）**：用户 2026-12-30 明确授权“可以通过pcl2启动游戏进行动态调试”。`parity/reference_driver.py` 在用户授权快照上自动运行 3 次 startup/recovery 与 3 次 world-flow：标题 `ZeroDay B22.2`（10.08–10.13 s）、`Startup took` 11589–13117 ms；6/6 启动后是 `GuiMemoryErrorScreen` → 自动点 `Back to title screen` → 主菜单；3/3 从空存档 Create New World → 进世界 → RSHIFT 开/关 Search ZeroDay → RIGHT 展开 TabGUI。见 EV-B03-018、`parity/results/B03-reference-driver-runs.json`、`parity/goldens/B03-startup-and-world.json`。
- **仍未满足 G3**：12 条 `UNTESTED`，3 条仍 `BLOCKED`（F-023-002 模块持久化、F-024-001/002 设置编辑）；0 PASS；没有实现通过；真实黄金负向对照已做（EV-B03-028）；`run_parity.py run --target reference` 已接入参考 driver（EV-B03-029）。环境是用户现有安装的副本（非隔离 VM/干净快照）；启动固定先出 `GuiMemoryErrorScreen`（NPE `iekfwgtfyplv.D48aWJBX9cM:1217`），需恢复操作；`-Xmx8192m` 与 PCL 的 12288m 不同；不能当 B09 干净机复现。
- **B04 `BLOCKED`（路线暂停，不是完成）**：用户 2027-01-01 指示“不要自己重写游戏 而是反混淆jar”。自研 Swing 壳层路线停止；G4 未满足（未接候选差分、壳层不是参考行为等价实现）。无提交的候选驱动实验保存在本地 stash（`B04 candidate-driver work paused...`），未推送。
- **D01 `IN_PROGRESS`（10 轮后仍远未完成）**：当前本机忽略树 `src/main/java/zeroday/` 为 **3,977 `.java` / 55,716,649 B / agg `f40943dd…0bf3`**；`verify_restored.py` → **rc 0 / 43.2 s / errors 0 / 3980 files**；`build\zeroday-src\build.ps1` → `build OK`，jar 21,132,069 B / SHA-256 `F655E1F0…C8358`。**5,651 方法仍为 `D01 stub`，行为不等价。** 字符串：VALID 1,673 / helper 1,355/1,357 / j_all2 `EE2348CA…F9C0A9` / clinit 2,586 / app concrete 2,761 / 写回 1,832 / selftest 67/67。重命名：本轮重跑 Inventory `rename_cur2`，新增 `rd_rename_DumpGroups.java` 得到 javac override 图（11,329 对 / 1,907 组>1 / 11,680 方法）；组级过滤得 1,328 组/7,414 方法；第一次 Apply verify 2 errors（`RestoredInterface0049.z_()` 的继承实现未被 sourceOverridePairs 表达；`z_` 组 26 方法被改名），未同步；排除该 26 方法组后 `method3b_src` Apply `mapped=7,388 edits=23,622 files=2,431 auto=0`，verify rc0/44.6、Audit PASS（texts 3977/changedTokens 23,622/decls 480,531/refs 965,491/errors 0）；同步后最终树见左。剩余非 E3 方法约 15,800（meaningful、反射文件、外部 override/contract、入口名、`z_` 26 组等）；反射 58 参数（仅 1 个 UTF-8 已字面量）、24 文件 572 声明、KEEP 表未逐项；字段/方法可能被未解密反射访问。源码树 `.gitignore`、不入库。见 [reports/D01-deobfuscation.md](reports/D01-deobfuscation.md) §40–50、`EV-D01-034…056`、[docs/deobfuscation.md](docs/deobfuscation.md) §11–19。
- **D01 下一入口**：(1) 用更强的接口继承图（含“子类接口由父类继承方法满足”）处理 `z_` 26 组及类似组；剩余 meaning/反射 override 逐项证据；(2) 字符串缺口：missing_key_synthetic 52/99、mismatch 8/31、placeholder 17/74、clinit 2,586、动态 helper；剩余 NO_BLOB 424/NO_SEED 643 多为无 helper 类；(3) 5,651 stub、JNIC 20 native 未还原；D01 不能在完成这些前标 `DONE`。

## 下一步（给代理）

1. 读取 `AGENTS.md`、`PLAN.md`、本页、最近一份 `reports/` 与 `docs/deobfuscation.md`；续做前看 `reports/D01-deobfuscation.md` §40–50、`EV-D01-034…056`、`docs/deobfuscation.md` §11–19、`tools/README.md` D01 续做节与 `tools/deobf/rd_rename/README.md`。
2. **当前轨道是 D01 反混淆原 JAR（用户 2027-01-01 明确指令）**：继续反混淆/反编译，不要继续自研游戏壳层；不要运行原客户端/JNIC native，不加载/执行原 JAR；不重新反编译整个 JAR；种子运行的是 `work/deobf/rd/seedproto` 的独立转译 helper。
3. 当前最好还原源码在 `src/main/java/zeroday/`（本机忽略目录；检查点 `d01-rd-before/`、`...-rename/`、`...-member-rename/`、`...-strings/`、`...-propagation/`、`...-2arg-fix/`、`...-third-fields/`、`...-method-batch/`、`...-override-batch/`）；`python tools\deobf\verify_restored.py` 复现 **0 errors（rc 0）**。改名 `work/deobf/rd/rename/`（`method3b_src`、`method_override_mapping_b.tsv`、`override_groups.tsv`）；fresh inventory `rename_cur2`（method2 后/override 批前）；下一步优先补 z_ 类接口继承图 / 重跑 Inventory / 反射参数；不要重复已完成批次。
4. 反编译产物/原厂源码/明文不得提交（AGENTS.md §3/§4）；只提交工具、脚本与文档。`src/main/java/zeroday/` 已加入 `.gitignore`；`work/`、`build/` 也忽略，绝不 `git add -f`。`docs/parity-matrix.md` 的 `UNTESTED`/`PASS` 未改，D01 本批不算功能通过。
5. B03 的 3 条 BLOCKED 仍待参考侧实验（如恢复 B03 轨道）；B04–B09 暂停，直到用户重新指定。
