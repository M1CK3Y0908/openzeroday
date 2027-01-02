# 工具与取证环境

本目录只包含仓库自有的辅助脚本。外部反编译/字节码工具放在被忽略的 `work/tools/`，不进入 git，也不属于产品运行依赖。

## 参考对象（分析副本）

- `reference/ZeroDay.jar` — 59,798,279 B — SHA-256 `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`
- `reference/ZeroDay.json` — 22,302 B — SHA-256 `20C6291F99251EF933F6F9C82DDEFB7268B5DE82D2258EA9F6E95D780832351E`
- `work/B02/ZeroDay.jar`、`work/B02/ZeroDay.json` 为上述分析副本，哈希相同（`EV-B01-001`、`EV-B02-001`）。`reference/` 原件未修改。

## 工具版本（B01 / B02 实际使用）

| 工具 | 位置 | 版本/哈希 | 来源 |
| --- | --- | --- | --- |
| `inspect_reference.py` | `tools/inspect_reference.py`（仓库内） | Python 标准库脚本 | 本项目自写 |
| Python | 系统 | 3.14.6 | — |
| JDK / javap | 系统 | Eclipse Adoptium JDK 8.0.502.7-hotspot（javap 1.8.0_502） | — |
| CFR | `work/tools/cfr-0.152.jar` | 0.152；SHA-256 `F686E8F3DED377D7BC87D216A90E9E9512DF4156E75B06C655A16648AE8765B2` | Maven Central `org/benf/cfr/0.152/cfr-0.152.jar` |
| Vineflower | `work/tools/vineflower-1.10.1.jar` | 1.10.1（用 JDK 17.0.12 运行）；SHA-256 `B9B208E50793B64657A6B6292067526613F549DE7405F9243624B02F4276E409` | Maven Central `org/vineflower/vineflower/1.10.1/vineflower-1.10.1.jar`（`.sha1` 校验一致） |
| ASM | `work/tools/asm-9.7.1.jar` | 9.7.1；SHA-256 `8CADD43AC5EB6D09DE05FAECCA38B917A040BB9139C7EDEB4CC81C740B713281` | Maven Central `org/ow2/asm/asm/9.7.1/asm-9.7.1.jar`（`.sha1` 校验一致） |
| JDK 17 | `C:\Program Files\Java\jdk-17` | 17.0.12 | 系统已安装，仅用于运行 Vineflower |

完整清单与哈希：`evidence/B02-tools.txt`（被忽略）。

## 解包/反编译约定

- 解包、反编译产物只写到 `work/B02/`（被忽略）；不修改 `reference/` 原件。
- 先记录原件哈希再分析（见上）；B02 开始前已完成。
- 反编译只用于理解结构与读代码，不等同于恢复原厂源码；对反编译结果的说法在文档中标为“静态观察/推断”。
- B02 只做静态侦察；没有启动客户端 UI/主循环。为验证字符串加密方案，曾在独立的 JVM 进程、带 SecurityManager（禁网络、禁写盘、禁执行、禁原生加载）的探针里加载 `Start` 的静态初始化并读取密钥；未允许加载任何原生库，也未运行 `main()`。详见 `evidence/B02-probe-log.txt`。

## 反混淆/反编译脚本（D01，2027-01-01）

用户 2027-01-01 指示“不要自己重写游戏 而是反混淆jar”后，直接对参考 JAR 做分块反编译：

| 脚本 | 用途 |
| --- | --- |
| `tools/deobf/split_jar.py` | 把 `zeroday/` 的 3,975 个类按 120 个一块拆成 34 个只含 class 的小 jar（`work/deobf/chunks/`）；因整包一次反编译会把 JVM 堆涨到 ~7GB 并被终止 |
| `tools/deobf/decompile_chunks.py` | 逐块调用 Vineflower 1.10.1（JDK 17，`-Xmx2g`，3 并发），产物到 `work/deobf/vine_chunks/zNN/zeroday/*.java`（均被忽略） |
| `tools/deobf/assemble_src.py` | 把当前最好的修复树 `work/buildcheck2/src` 扁平化装配到 `src/main/java/zeroday/`（3,976 个 `.java`，本机忽略目录）；写 `work/deobf/src-manifest.json` |
| `tools/deobf/verify_restored.py` | 用 JDK 8 + `work/B03/launch-template.txt` 的 library + ZeroDevelopSDK + `work/B02/ZeroDay_unsynth.jar` 对 `src/main/java` 做 javac 校验；日志 `work/buildcheck3/javac.log`（当前 14,798 errors，仍未可构建） |

必要的 Vineflower 参数（否则输出不可用）：

- `--remove-synthetic=false --remove-bridge=false`：该构建把所有类/成员标成 synthetic/bridge，默认值会把每个类反编译成 200–300 B 的空壳 stub；
- `--use-method-parameters=false --use-lvt-names=false`：类文件里的参数/局部变量名是 `0`、`1` 这类数字，直接使用会生成非法 Java 标识符；关掉后得到 `var0`、`var1`…；
- `--skip-extra-files=true`：不复制资源；`--log-level=warn`：日志可读。

复现（仓库根目录）：

```powershell
python tools\deobf\split_jar.py --jar work\B02\ZeroDay.jar --prefix zeroday/ --chunk-size 120 --out work\deobf\chunks
python tools\deobf\decompile_chunks.py --chunks work\deobf\chunks --out work\deobf\vine_chunks --vineflower work\tools\vineflower-1.10.1.jar --java "C:\Program Files\Java\jdk-17\bin\java.exe" --workers 3
```

结论与限制见 `docs/deobfuscation.md`。反编译产物只写入被忽略的 `work/deobf/`，不入库。

### 把当前还原树装配进 `src`（2027-01-02）

```powershell
python tools\deobf\assemble_src.py    # work/buildcheck2/src -> src/main/java/zeroday（忽略目录）
python tools\deobf\verify_restored.py  # javac 校验，产物 work/buildcheck3，当前 14,798 errors
```

`src/main/java/zeroday/` 被 `.gitignore` 忽略（AGENTS.md §3：公开仓库不提交反编译输出）；`scripts/build.ps1` 只编译 B04 shell 包，不编译这棵还原树。

## 已知限制

- 参考 JAR 的绝大部分业务字符串由类内 `DES/CBC/PKCS5Padding` + `invokedynamic` 动态解密；B02 未完成全量字符串还原，模块名称/描述仍为 `UNKNOWN`。
- `zeroday/iekfwgtfyplv` 等 JNIC 保护类在普通 JVM 下触发 VerifyError 或在静态初始化时尝试解包原生库；在宿主机未允许原生执行。

## D01 续做：字符串解密 / 种子 / 重命名（2027-01-01）

所有原始清单、明文、`j[]` 与映射都只在忽略目录 `work/deobf/rd/`；下面工具只提交工具/文档，不提交原 JAR、反编译源码或明文表。

- `tools/deobf/rd_manifest.py`：源码清单（`name\0sha256(file)\n` 聚合；`--src/--out/--style`）。
- `tools/deobf/StringSiteInventory.java` + `run_string_inventory.ps1` + `verify_string_inventory.py`：ASM 读原 `zeroday/*.class`，导出 75,460 行 `call_sites`（22,837 indy String、1,357 helper、1,953 clinit cipher、2,592 seed 等）；输出 `work/deobf/rd/inventory/`；`verify_string_inventory.py` 41 项与实际 PC 校验。命令见 `work/deobf/rd/inventory/SUMMARY.md`。
- `tools/deobf/rd_seed_scan.java` / `rd_seed_interp.java`：独立 ASM 种子表达式扫描与纯字节码解释器（不加载原 JAR）。驱动/lift/编译在 `work/deobf/rd/lift_failed.py`、`build_seedproto.py`、`seedproto/`、`SeedEval.java`、`lead_chain/ChainSeedsAll.java`；最终种子表 `work/deobf/rd/seed/seeds.tsv`。
- `tools/deobf/rd_decrypt.py` + `rd_decrypt_classfile.py` / `rd_decrypt_eval.py` / `rd_decrypt_des.py` / `rd_decrypt_codec.py` / `rd_decrypt_check.py` / `rd_decrypt_selftest.py`：静态恢复两层 DES/CBC/PKCS5 + 自定义 MUTF8 解密器；`--check`、`--check-order`、`--sites`、`--inspect`；纯 Python 标准库，已用 63 项 selftest（FIPS/JDK/padding/codec/真实类/负向）核对。算法/常量/命令见 `work/deobf/rd/decrypt/SPEC.md`。
- `tools/deobf/rd_rename/`：javac 8 Tree API 全量符号盘点、AST 映射应用（`rd_rename_Apply.java`）、归一化审计（`rd_rename_Audit.java`）与独立清单验证器；用法/键格式/契约规则见 `tools/deobf/rd_rename/README.md`。当前实际只应用了占位变量名（411,994 个 E3 变量；见 `work/deobf/rd/rename/var_mapping.tsv`）。
- 第二批重命名（内部类型/字段/方法，E3）：`tools/deobf/rd_rename/make_placeholder_list.py` 找出 17 个无源码声明的 JAR 类；`ExternalXrefs.java` 扫描外部包对 `zeroday` 的引用；`add_placeholder_xrefs.py` 补扫占位类（classpath 仍为旧二进制）；`make_member_mapping.py` 生成 `work/deobf/rd/rename/member_mapping.tsv`。实际应用 **2,653 类（2,653 文件改名）/7,425 字段/4,552 方法**（effective 17,791 声明含自动构造器 3,144 与 override 传播 17），edits 153,395；副本 `work/deobf/rd/rename/member_src/`，`verify_restored.py` rc 0、`rd_rename_Audit` PASS；24 个反射站点文件内声明、外部/占位类引用、契约候选、潜在 override 组等保持不改。该批仍非完整重命名门。
- 第三批（app-method 字面量）：`tools/deobf/rd_app_sites_resolve.py` 对 1,221 个 VALID 类做方法内常量 trace，得到 1,472 个 `(idx,key)` 局部常量站点（276 类）；`rd_materialize_app_sites.py` 仅在“源码 helper 双参调用数 == 原 bytecode String indy 站点数”时按 ordinal 写回 **1,063 个字面量（204 类/434 方法）** 到成员改名前的 `var_src` 副本；`rd_verify_materialization.py` 重放替换逐字节校验 204 文件 0 mismatch。合并成员改名后 `string_member_src` 的 verify/audit/build 全部通过；仍剩 409 个 concrete 未写回（missing_key 65/source0 57/mismatch 11/constructor 3）和 21,774 个 app 站点未物化。详见 `reports/D01-deobfuscation.md` §43、`docs/deobfuscation.md` §12、`EV-D01-041…042`。
- 第四批（跨方法单值传播）：`rd_callgraph_stats.py` 取 String indy 方法的反向 caller 闭包（7,890 方法，实际 trace 6,958）；`rd_decrypt_eval.trace_method` 新增可选 `initial_locals`；`rd_app_sites_propagate.py` 仅传播所有调用点唯一 concrete 实参到目标方法形参（多值保持 unknown），11 轮（未证明不动点；inferred_methods 1,477）后 final trace 得 **2,760 个 concrete 站点 / 412 类 / 892 方法**（旧 1,472 严格子集、共有明文 0 冲突）；用 `rd_materialize_app_sites.py propagated_sites.tsv` 写回 **1,651 个站点 / 287 类 / 612 方法**；`rd_verify_materialization.py` 重放 287 文件 0 mismatch；最终 `string_member_src2` verify/audit/build 通过，源码 54,663,792 B / agg `f319e390…aa9e`；仍 1,109 concrete 未物化（missing_key 69/source0 147/mismatch 48/constructor 16）。详见 `reports/D01-deobfuscation.md` §44、`docs/deobfuscation.md` §13、`EV-D01-043…044`。
- 第五批（计数修正 + 构造器）：物化器改为先过滤 **`argc==2`** 的 helper 调用再比对站点数/ordinal（同名 1 参异常 helper 不算 String 站点）；回溯审计 626 个已物化方法组全部安全（0 错位危险）。新增 `<init>` 支持（`C:` key + 类 simple name）。从干净 var 树重跑得 **1,832 站点 / 314 类 / 666 方法 / 18 构造器**（+181）；未物化 928 concrete/226 组（missing_key_synthetic 52、source0 147、placeholder 17、mismatch 8、constructor 2）；`rd_verify_materialization.py` 314 文件 0 mismatch；最终 `string_member_src3` verify/audit/build 通过，源码 54,654,775 B / agg `441b48ef…bcef`。详见 `reports/D01-deobfuscation.md` §45、`docs/deobfuscation.md` §14、`EV-D01-045…046`。
- 第六批（local-seed 模板）：`rd_decrypt.py` 新增识别 `foggy...a(C)` 后 `ldc2_w K; lxor; lstore_N` 的局部种子模板；`rd_decrypt_eval.py` 新增 `seed_promise_result`；`rd_decrypt_all2.py` 批量重跑 2,740 seeds（8 worker 50.9 s）→ **VALID 1,465（+244：241 zeroday+3 external）、NO_BLOB 396、NO_SEED 879**；新增 2,060 个 `j[]` chunk、2,559 个 clinit 站点；`j_all2.jsonl` SHA-256 `085A4A66…BD1738`；selftest **65/65**。以 seeds2/j_all2 重跑 app 解析/传播：concrete **2,761（+1）**、写回仍 **1,832**（+1 no_helper 未物化）；最终源码未变。详见 `reports/D01-deobfuscation.md` §46、`docs/deobfuscation.md` §15、`EV-D01-047…048`。
- 第七批（`lstore` 操作数）：local 检测放宽为 `lstore*`（含 `lstore 9` 与后续派生 key）；`bwJHl4hC4` seed 82292108424021/key_xor 87796820764756 → VALID 4/4；全量重跑 → **VALID 1,673（+208）、NO_BLOB 424、NO_SEED 643**；新增 3,016 j chunk、clinit_sites2 2,586；**helper 覆盖 1,355/1,357（剩 2 JNIC）**；`j_all2.jsonl` 2,018,048 B SHA-256 `EE2348CA…F9C0A9`；selftest **67/67**。重跑 app 解析/传播后 concrete 仍 2,761、写回仍 1,832；最终源码未变。详见 `reports/D01-deobfuscation.md` §47、`docs/deobfuscation.md` §16、`EV-D01-049…050`。
- 第八批（第三批字段）：在 1,832 字面量树上重跑 Inventory（`work/deobf/rd/rename_cur`）；新增 `make_third_mapping.py`，把外部字段契约从全局 `(name,desc)` 收紧为 **owner 精确 + JAR 继承解析**（461 ref→148 声明保留），只改字段：**7,966 个 E3 `restoredFieldSecondNNNNN`**；Apply edits 28,716/files 2,822；`third_src` verify rc0/46.4、Audit PASS；同步后最终源码 **55,028,984 B / agg `041792ba…3425`**，build OK jar 21,055,783 B / `FB7E3310…6CDAA`。类型/方法未改；反射/override 缺口仍在。详见 `reports/D01-deobfuscation.md` §48、`docs/deobfuscation.md` §17、`EV-D01-051…052`。
- 第九批（第四批方法）：先尝试整组 override 方法映射（6,313 组/14,692）被 Apply 以 **20 override group conflict** 拒绝（covariant/bridge 的 override 组跨 descriptor，按 name+desc 分组会拆开），未应用；随后 `make_method_noneoverride_mapping.py` 只改**组内无 `overrides_supertype` 成员**的方法组（5,286 组/7,375 显式）；Apply `mapped=7,397`（+22 自动内部 override 目标）、edits 53,155/files 3,063；`method2_src` verify rc0/45.4、Audit PASS；同步后最终 **55,409,932 B / agg `6530160b…c80e`**，build OK jar 21,097,348 B / `0044A5F9…33B1`。详见 `reports/D01-deobfuscation.md` §49、`docs/deobfuscation.md` §18、`EV-D01-053…054`。
- 第十批（第五批方法，真实 override 图）：`rd_rename_DumpGroups.java` 调 `Elements.overrides/hides` 得 overridePairs 11,329 / groups>1 1,907 / methods 11,680；`make_method_override_mapping.py` 按整组过滤 → **1,328 组 / 7,414 方法**；第一次 Apply verify 2 errors（`RestoredInterface0049.z_()` 由父类继承实现，`z_` 组 26 方法改名导致子类不满足接口）；排除该 26 组后 **7,388 方法** 成功，edits 23,622/files 2,431/auto 0；`method3b_src` verify rc0/44.6、Audit PASS；同步后最终 **55,716,649 B / agg `f40943dd…0bf3`**，build OK jar 21,132,069 B / `F655E1F0…C8358`。详见 `reports/D01-deobfuscation.md` §50、`docs/deobfuscation.md` §19、`EV-D01-055…056`。

当前结果（未完成 D01）：字符串已物化 **1,832** 个 app 站点字面量到源码（另有 2,586 个 clinit 明文只在本地、未写回）；字符串解密算法覆盖 **1,673 个 VALID 类**（helper 1,355/1,357）；变量 411,994 + 内部类型 2,653 + 字段 15,391 + 方法 **19,354** 已 E3 改名，但反射参数未解、24 个反射站点文件、`z_` 26 方法组/meaningful/外部 contract 等仍未处置；详见 `docs/deobfuscation.md` §11–19、`reports/D01-deobfuscation.md` §41–50、`docs/evidence-index.md` `EV-D01-034…056`。

完整源码续做（用户 2027-01-01 17:15 指示）：新增 `build_old_to_current.py`（old key → 当前 E3 名四层组合）、`rd_restore_RemapJar.java`（ASM 9.6 commons，重映射原 JAR 到当前符号名）、`restore_scan.py`/`restore_apply.py`（扫描/按名匹配方法体、生成恢复副本）。`work/deobf/remap/ZeroDay-currentnames.jar` 已生成并 javap 验证；Vineflower 重映射 JAR 反编译需 `--no-remove-synthetic --no-remove-bridge`，输出 `work/deobf/remap/vine_out4` 后台进行中；尚未恢复/同步任何 stub。详见报告 §51–52。

完整源码续做第 10 轮：`restore_chunk_decompile.py`（stub-only JAR + ext-deps，80 类/块、90 s 超时二分、跳过卡类）产出 `work/deobf/remap/vine_partial2`（1,369 类）；`restore_apply.py` 支持参数名映射、Vineflower 伪泛型/关键字调用修复；首轮 99 个 body → 逐文件回退保留 **79 个方法**（`call` 69、`next` 2 等），**stub 5,651 → 5,572**，verify rc0/55.3、build OK；最终源码 **54,569,312 B / agg `aacc635d…8696`**，jar 21,134,767 B / `8FDBD61F…BAB83`。详见报告 §53、`docs/deobfuscation.md` §20、`EV-D01-057…058`。

完整源码续做第 11 轮：`vine_chunks3` 142 块合并（`vine_partial3`，1,844 个唯一 stub 类）；`restore_apply` 53 候选，回退后保留 **16 个新方法 / 15 文件**（`call` 10、`computeNext` 2 等），**stub 5,572 → 5,556（累计 -95）**；最终源码 **54,570,867 B / agg `65b5271c…decd`**，verify rc0/61.3、build OK、jar 21,134,819 B / `F05F0320…CE7C`。详见报告 §54、`docs/deobfuscation.md` §21、`EV-D01-059…060`。

完整源码续做第 12 轮：`restore_apply.py` 解析 `$VF was` 数字参数别名（invalid 1,538→264，restored 53→1,311）+ lambda 参数 quirk 修复 + `skip_crypto_body`（跳过 1,092）→ 219 候选；回退后保留 **59 个非 crypto 方法 / 59 文件**（`apply` 47、`compareTo` 3 等），**stub 5,556 → 5,497（累计 -154）**；最终源码 **54,588,797 B / agg `353585c7…2d02`**，verify rc0/53.8、build OK、jar 21,136,725 B / `36878A09…DD27`。详见报告 §55、`docs/deobfuscation.md` §22、`EV-D01-061…062`。

完整源码续做第 13 轮：`restore_chunk_missing.py` 定向补齐 396 个缺失类中的 **384 个**（10 类/块、45 s 超时、10 个超时单类跳过），合并 `vine_partial4` **2,228 唯一类**；restore_apply 222 候选，回退后保留 **4 个方法 / 4 文件**，**stub 5,497 → 5,493（累计 -158）**；最终源码 **54,591,734 B / agg `cd137ffc…038b`**，verify rc0/45.9、build OK、jar 21,137,436 B / `AA9939D6…9EC7`。详见报告 §56、`docs/deobfuscation.md` §23、`EV-D01-063…064`。

完整源码续做第 14 轮：新增 `restore_clinit.py`（从 remapped Vineflower 顶层 `static {}` 内联 `$vfClinit$` 静态初始化块、`return;`→`break d01_clinit;`、try/catch 受检异常包装、删 `$vfClinit$()` stub 方法；1,937 个 `$vfClinit$` 中 restored 1,898）与 `restore_repair.py`（bool 字面量运算→0/1 889 处、`(boolean)0/1` 去 cast 1,377 处、修复 947 文件、回退 350 文件）；try12e 修复后 verify rc0/76.6 s/0 errors，**stub 5,493 → 3,945（-1,548；累计 -1,706）**；最终源码 **66,956,314 B / agg `5abcaaab…46bc`**、verify rc0/71.4、build OK（6,613 class / jar 24,498,766 B / `B0ED969F…5DCD`），交付 zip 14,615,677 B / `9e7f0930…283b`。G: 本机依赖汇总在 `work/deps-mc/`、模板 `work/B03/launch-template-g.txt`（忽略）。详见报告 §57、`docs/deobfuscation.md` §24、`EV-D01-065…066`。

完整源码续做第 15 轮：`restore_apply.py` 新增 `--allow-crypto`（普通 crypto body 用 try/catch 包裹，1,322 个；仅跳过 `$vfClinit$`），在 3,945 stub 树得 `restored=1540`；verify 逐轮回退 146 文件（5 语法/`Unable to resugar constructor`、136 文件类型/符号错误、5 个 `unreported exception` 文件），保留 **1,228 方法/1,228 文件**，**stub 3,945 → 2,717（-1,228；累计 -2,934）**；最终源码 **70,231,944 B / agg `afa9a345…e343`**、verify rc0/67.4、build OK（6,613 class / jar 25,384,722 B / `25E995A1…2336`），交付 zip 15,439,803 B / `4222b5f0…3e56`。详见报告 §58、`docs/deobfuscation.md` §25、`EV-D01-067…068`。
完整源码续做第 16 轮：`restore_apply.py` 新增忽略参数名只比类型列表（`type_only_match=1945`）与 `varN` JVM 槽位别名替换（`slot_alias_fixed=587`）；新增 `restore_chunk_cfr.py`（CFR 0.152 分块反编译剩余 stub 类，69 块/63 ok/6 单类超时/1,278 文件）并为下一轮试跑 `restore_try15`（`restored=1626`，verify rc1/5,317 errors，CFR `** GOTO`/try 外 catch 不可编译，未合入）。try14 逐轮回退 334 文件/609 候选，保留 **28 方法/28 文件**，**stub 2,717 → 2,689（-28；累计 -2,962）**；最终源码 **70,261,962 B / agg `e6f07131…2756`**、verify rc0/85.4、build OK（6,613 class / jar 25,393,168 B / `7C199FF6…1173`），交付 zip 15,446,030 B / `a87e49ce…fd23`。详见报告 §59、`docs/deobfuscation.md` §26、`EV-D01-069…070`。
完整源码续做第 17 轮：`restore_apply.py` 新增 `--cfr`（跳过 CFR `failed to decompile` 271 与含 `** GOTO`/`break blockNN;`/`blockNN:`/`void varN_N;` 的 body 1,820），在 2,689 stub 树 + `cfr_stub_out` 得 `restored=92`；verify 逐轮回退 38 文件/76 候选（701 errors/35 文件后 3 个单文件），保留 **16 方法/12 文件**，**stub 2,689 → 2,673（-16；累计 -2,978）**；最终源码 **70,273,620 B / agg `44e4a0f8…d0b8`**、verify rc0/96.6、build OK（6,613 class / jar 25,396,477 B / `29F2BD79…3879`），交付 zip 15,448,472 B / `2d2cdb5f…c13b`。详见报告 §60、`docs/deobfuscation.md` §27、`EV-D01-071…072`。
完整源码续做第 18 轮：`restore_apply.py` 新增 `--cfr-blocks`（放行 CFR `blockNN:` 标签块，仍拒绝 `** GOTO`/`void varN_N;`/`cfr_ldc_`），在 2,673 stub 树 + `cfr_stub_out` 得 `restored=492`；verify 逐轮回退 238 文件/478 候选（118 errors/40 文件 + 3,121 errors/189 文件 + 9 个单文件），保留 **14 方法/12 文件**，**stub 2,673 → 2,659（-14；累计 -2,992）**；最终源码 **70,298,827 B / agg `976fe7c0…c36e`**、verify rc0/95.4、build OK（6,613 class / jar 25,401,719 B / `F729DE6B…5EF0`），交付 zip 15,453,061 B / `78ee086b…5135`。详见报告 §61、`docs/deobfuscation.md` §28、`EV-D01-073…074`。
完整源码续做第 19 轮：新增 `tools/deobf/restore_revert.py`（按 javac 错误行映射到最内层方法、仅回退该方法的 stub body，不再整文件回退）；在 2,659 stub 树 + `vine_partial4` 运行 `restore_apply.py --allow-crypto` 得 `restored=594`，15 轮 verify 回退 492 方法（0 整文件），保留 **102 方法/99 文件**，**stub 2,659 → 2,557（-102；累计 -3,094）**；最终源码 **70,567,887 B / agg `af8cae1b…2a83`**、verify rc0/77.5、build OK（6,613 class / jar 25,481,913 B / `842B5C4B…441E`），交付 zip 15,525,194 B / `9cb8a32c…181d`。详见报告 §62、`docs/deobfuscation.md` §29、`EV-D01-075…076`。
完整源码续做第 20 轮：CFR 超时类（`-Xmx5g`、420 s）4 个产出并入 `cfr_stub_out`；在 2,557 stub 树 `--cfr-blocks` 得 `restored=476`，`restore_revert.py` 24 轮（总错误 3,457）回退 382 候选（371 方法级 + 1 整文件），保留 **94 方法/33 文件**（`bthfDnFyiEs2XAqKBBxOrEvbEOu` 14、`iekfwgtfyplv` 11、`KaKNDHzPeDmRB` 10 等），**stub 2,557 → 2,463（-94；累计 -3,188）**；最终源码 **70,692,549 B / agg `03d63f7e…35dd`**、verify rc0/98.2、build OK（6,613 class / jar 25,506,466 B / `3BF3FE6A…EECB`），交付 zip 15,545,709 B / `45992f81…17fb3`。另 `restore_clinit.py` 用 CFR `static {}` 试跑 `restored=379`（`restore_try20`，待校验）。详见报告 §63、`docs/deobfuscation.md` §30、`EV-D01-077…078`。
完整源码续做第 21 轮（无新增，负面结果）：CFR `static {}` 经 `restore_clinit.py` 得 379 候选，但全部因 CFR 清理残留伪语句（`false ^ true;`、`0 - 0;`）与未声明变量（`var9`/`v0`）不可编译，5 轮后 0 保留；CFR `--forcetopsort`/`--aexagg`/`--antiobf` 无改善；Procyon 0.6.0 仅产出 indy 辅助类、JD-Core 1.3.0-RC-1 `ClassCastException`、Vineflower 1.12.0 单类 `parsing failure!`；`restore_try21`（`restored=457`）15 轮后 0 保留。stub 维持 **2,463**、树同 `manifest-final19-name0.txt`（`03d63f7e…35dd`）。详见报告 §64、`docs/deobfuscation.md` §31、`EV-D01-079`。
