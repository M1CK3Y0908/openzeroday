# 原 JAR 反混淆与反编译（D01）

- 日期：2027-01-01
- 触发：用户 2027-01-01 指示“**不要自己重写游戏 而是反混淆jar**”。B04 的自研 Swing 壳层路线暂停（不删除历史提交，不再继续）；改为直接对参考 `ZeroDay.jar` 做反混淆、反编译与源码还原。
- 输入：`reference/ZeroDay.jar`（59,798,279 B；SHA-256 `136B1EFE1332BCC75F6102A55DB4E05CB99E5B0EF0A0CB39CFFC84B6C352CA12`），分析副本 `work/B02/ZeroDay.jar`（同哈希）。
- 输出：全部写入被忽略的 `work/deobf/`（**不入库**，AGENTS.md §3/§4：不提交反编译大段输出/原厂资源）。
- 证据：`EV-D01-001`（流程与反编译结果）、`EV-D01-002`（工具参数与失败/限制）。

## 1. 为什么不是一次性整包反编译

- 整包 `ZeroDay.jar`（13,130 条目、8,219 个 `.class`）一次跑 Vineflower 1.10.1（JDK 17，`--thread-count=8`）：约 2 分钟后 JVM 以退出码 1 结束，观察到的常驻内存 ~6.9 GB；日志 693 KB 停在方法反编译告警后，**没有 `OutOfMemoryError`、没有 hs_err，也没有写出任何 `.java`**。结论：一次性整包在当前机器上不可用。
- 因此只针对业务/混淆主体 `zeroday/` 包（3,975 个类、41,302,643 B，占全部 class 的 48%）做**分块**：每 120 个类打成只含 `.class` 的小 jar（`work/deobf/chunks/z00.jar` … `z33.jar`，共 34 块），每块独立 JVM（`-Xmx2g`、3 线程并发、3 个 worker）。每块输出到 `work/deobf/vine_chunks/zNN/zeroday/*.java`。

脚本：`tools/deobf/split_jar.py`、`tools/deobf/decompile_chunks.py`（说明见 `tools/README.md`）。

## 2. JAR 构成（实测）

| 顶层包/条目 | class 数 | 说明 |
| --- | ---: | --- |
| `zeroday/` | 3,975 | 扁平单包，随机类名；其中 1,085 个含 `$` 内部类；最大的类 1,343,033 B（`wozrbir.class` 893,273 B 等） |
| `com/`（ViaVersion 等） | 3,364 | 已有正常包名/类名 |
| `org/`（yaml、cef 等） | 402 | 正常包名 |
| `de/`（gerrygames） | 264 | 正常包名 |
| `net/`（optifine、minecraft 等） | 127 | 少数正常名 + 若干截断名（见 §3） |
| `javaFlacEncoder/` | 40 | FLAC 编码器 |
| `openauth/` | 33 | 微软认证 |
| `us/myles/` | 8 | — |
| `store/` | 2 | ZeroDevelop SDK 存根 |
| `balliware/`、`Start`、`Updater` 等 | 4 | — |

- 所有 class 为 Java 8（major 52）。
- `zeroday/` 之外的 4,244 个类保留正常名字（ViaVersion/OptiFine/CEF/YAML 等第三方）。
- JAR 里还存在 17 个**文件名被截断**的 `net/minecraft/...` 条目（无 `.class` 扩展，例：`net/minecraft/client/renderer/EntityRendere~`、`net/minecraft/client/renderer/RenderGlobal.~`、`net/minecraft/block/state/BlockStateBas~`），像是打包时文件名规范化/损坏的产物；它们不是可加载的类，只作为线索记录。

## 3. 混淆特征（静态实测）

1. **类/成员重命名**：`zeroday/` 全部类为随机字母数字名（`wozrbir`、`AZG5nQYWNoTnm7J1zgj`、`foggy1107`、`FX0k7` …），字段/方法同为随机名（`wY1IDyjPF`、`D3aWJBX9cM` …），并大量使用 `$FTt7Q9r1X06urLY` 之类内部类。`zeroday/` 无子包。
2. **全量 synthetic/bridge 标记**：类/字段/方法被标成 synthetic；Vineflower 默认 `--remove-synthetic=true` 会把这些成员去掉——实测默认参数反编译 120 个类只得到 200–400 B 的空壳（例：`AZG5nQYWNoTnm7J1zgj.java` 只有 264 B：`public static final class … extends xbmi… { }`）。必须 `--remove-synthetic=false --remove-bridge=false`。
3. **调试属性仍在但名字已混淆**：class 文件有 `SourceFile`（`wozrbir.java` 等混淆名）、`LineNumberTable`、`LocalVariableTable`、`MethodParameters`；但参数/局部变量名是 `0`、`1` 这类数字（javap 实测 `MethodParameters: Name 0/1`）。Vineflower 直接使用会生成 `final Lookup 1` 这种**非法 Java 标识符**；加 `--use-method-parameters=false --use-lvt-names=false` 后改成 `var0`、`var1`…，输出才是合法 Java。
4. **字符串加密（invokedynamic）**：字符串常量不存明文。反编译源码里可见类初始化形如
   `private static transient long b = foggy1107.a(-6124219001994176501L, -4211640277191047977L, MethodHandles.lookup().lookupClass()).a(155779442132688L);`（`FX0k7.java:85`），
   每个类还带 `b(int, long)` 解密方法 + `b(Lookup, MutableCallSite, String, Object[])` 的 invokedynamic bootstrap；多个类 import `javax.crypto`（DES/CBC）。**反编译出来的字符串仍是加密调用表达式，不是明文**——字符串解密尚未做，是本轨道下一步工作。
5. **原生保护（JNIC）**：3 个 `zeroday/` 类引用 `jnic`（`U91ACdkw`、`fryqoengdjbkepmuxe`、`iekfwgtfyplv`）；B02 探针显示 `iekfwgtfyplv.<clinit>` 会解包/加载 `dev/jnic/lib/*.dat` 原生库，普通 JVM 下会 VerifyError 或 SecurityException（`EV-B02-006`）。本次只做静态反编译，**没有加载原生库**。

## 4. 结果（实测，`EV-D01-001`）

参见 `reports/D01-deobfuscation.md` §结果。要点：

- 分块版本：34 块、每块 120 类；使用参数 `--remove-synthetic=false --remove-bridge=false --use-method-parameters=false --use-lvt-names=false --skip-extra-files=true --log-level=warn`，JDK 17 + Vineflower 1.10.1，`-Xmx2g`、3 并发。
- 产出目录（忽略）：`work/deobf/vine_chunks/zNN/zeroday/*.java`；每块日志 `work/deobf/vine_chunks/zNN.log`；汇总 `work/deobf/chunk-results.json`。
- 结果：主批次 33/34 块成功；z06 拆块后 119/120 类成功，最后 1 类 `zeroday/U91ACdkwbFAo4r0AUBbplB` 用 CFR 0.152 补全（34 s）→ **3,975 个 `.java` / 96.9 MB / 2,869,987 行**。
- 日志统计：`couldn't be decompiled` 1,700 处、`parsing failure!` 1,668、`Heavily obfuscated exception ranges` 653；743 个文件含失败标记；582 个文件 <1 KB。
- 证据汇总：`work/deobf/summary.json`（忽略；SHA-256 `96341750…F1C3`）。

## 5. 尚未完成 / 限制

- **标识符仍是混淆名**：本轮只做到“可用 Java 的反编译源码”，没有把类/字段/方法重命名成可读名字。
- **字符串未解密**：见 §3.4；需要静态复现 `foggy1107`/per-class 解密器（DES + invokedynamic），或改用运行期解密取证。目前不能把反编译里的名字/字符串当成模块名。
- **部分方法反编译失败**：日志有 `ERROR: Statement cannot be decomposed although reducible!` / `Irreducible statement too complex to be decomposed!` / `Heavily obfuscated exception ranges found!` / `parsing failure!`；失败方法在源码中会以 Vineflower 的 dump 注释/桩出现。CFR 交叉反编译是下一步候选（未做）。
- **模拟器/映射**：未用 MCP/Mojang 映射对照 Minecraft 1.8 类名；未建立“混淆类 ↔ Minecraft/ZeroDay 模块”的映射表。
- **未运行**：本轮只做静态反编译；没有运行客户端、没有加载原生库、没有联网。
- **合规**：反编译源码只在本机被忽略目录，不进入公开仓库；不声称是原厂源码。

## 6. 下一步（建议）

1. 字符串解密：读 `foggy1107.java` 与 per-class `b(int,long)` 实现，复现解密（DES/CBC + 每类种子），批量把 `foggy1107.a(...).a(...)` 表达式替换为字符串字面量，或产出“混淆串→明文”表。
2. 标识符重命名：用 `Configuration.txt` 的 137 个模块名、`Settings.json` 的 292 个设置名、ClickGUI 分类/坐标/运行时 HUD，结合 `Module` 子类（152 个直接子类，`xbmi…`）的 `registerSettings()`/`getCategory()` 字符串，建立类↔模块映射，再批量重命名。
3. 反编译失败方法：用 CFR 0.152/其他工具补反编译并与 Vineflower 结果对比；必要时对 `--only` 单类用更多内存处理。
4. 若继续 B03/B04：需用户重新指定；B03 仍有 3 条 `BLOCKED` 黄金、12 条 `UNTESTED`；B04 壳层路线已暂停。

## 7. 反编译产物关键位置（被忽略的 `work/deobf/vine_chunks/`）

| 混淆类 | 文件 | 大小 | 备注 |
| --- | --- | ---: | --- |
| `wozrbir` | `z29/zeroday/wozrbir.java` | 1,047,901 B | 最大业务类之一（B02 观察 `wozrbir extends FX0k7`，并用 `foggy1107.a(...)` 解密字符串） |
| `FX0k7` | `z01/zeroday/FX0k7.java` | 138,112 B | `wozrbir` 的父类（B02：`wozrbir extends FX0k7`） |
| `foggy1107` | `z13/zeroday/foggy1107.java` | 259,071 B | 字符串解密入口 `a(long,long,Object)`（大量类调用） |
| `princekin2765` | `z23/zeroday/princekin2765.java` | 11,149,273 B | 全树最大输出（单类 11 MB） |
| `pnwcvekwfsxzmveuio` | `z23/zeroday/pnwcvekwfsxzmveuio.java` | 898,100 B | — |
| `mcyuvitsf` | `z19/zeroday/mcyuvitsf.java` | 807,504 B | — |

每个 `zNN/` 目录含该块 120 个类（`z33` 15 个）；`work/deobf/chunks/chunks.json` 记录每块范围。全部位于 `.gitignore` 的 `work/` 下，**未入库**。

## 8. 第二轮：剥离调试属性 + 语法修复（2027-01-01 晚）

- 第一轮 `vine_chunks` 的问题：Vineflower 在部分方法里把参数/局部变量引用写成裸数字（如 `0.length`、`2 = c ^ 2;`），并伴随大量由调试名造成的非法标识符。
- 修正：用 ASM 9.7.1 写 `tools/deobf/StripDebug.java`（`ClassReader.SKIP_DEBUG` → `ClassWriter`），对 `zeroday/` 全部类去掉 LVT/MethodParameters/SourceFile/行号等调试属性；再按原 120 类分块反编译到 `work/deobf/vine_clean/`（34 块；33 块直接成功；`z06` 600 s 超时 → 拆 12 个 10 类子块 → `q09` 超时 → 拆 10 个单类 → 只剩 `zeroday/U91ACdkwbFAo4r0AUBbplB` 超时 → 给 Vineflower 加 `--max-time-per-method=20` 后 **22.5 s 成功**，输出 623,059 B）。
- 结果：**3,975 个 `.java` / 95.9 MB**；裸数字变量名基本消失（`var0.length` 正常）。
- 自动清洗（`work/deobf/sanitize_all.py`，每条规则都来自实际 javac 报错）：`b<"g">(...)`→`b(...)`（14,483 处）、顶层 `static class` 去 static（3,415）、无常量 enum 补 `;`（35）、关键字方法名 `volatile`/`class`/`short`/`protected`/`throws` 改名、interface 静态块→静态方法+触发字段（9 个文件）、interface 无初值字段补默认值、`new X;`→`new X();` 与 `<init>` resugar 修复（144）、数字内部类名引用（`new 1(...)`→`Outer$1(...)`，11）、点号嵌套类引用→`$`（1,434）、int→boolean 的 `(boolean)` 强转修补（9,146 行）。
- 编译（`javac` JDK 8；cp = 41 个参考 library + ZeroDevelopSDK + `ZeroDay.jar` 仅用于非 `zeroday` 的第三方类）：**语法错误 0**；语义错误 **36,729 → 25,425**（本记录时的状态）。
- 剩余主要错误：`cannot find symbol` 7,381、`call to super must be first statement in constructor` 2,931、`boolean cannot be converted to int` 2,534、`int cannot be converted to boolean` 1,862、`return outside method` 1,467、`enum types may not be instantiated` 1,312 等（详见 `work/buildcheck2/javac.log`，忽略）。
- 结论：**尚未达到“完整可构建 src”**；当前最好成果是“语法干净、仍需一轮语义修复”的 `work/buildcheck2/src`（忽略，未入库）。

## 9. 2027-01-02：装配到 `src/main/java/zeroday`（本机、未提交）

- 用户指示“根据现在的文件 还原zeroday.jar为src”后，新增 `tools/deobf/assemble_src.py`：把当前最好的修复树 `work/buildcheck2/src`（`zNN/zeroday/*.java` + `VfCompat.java`）扁平化复制进 `src/main/java/zeroday/` → **3,976 个 `.java` / 103,917,918 B / 2,832,122 行**；聚合 SHA-256 `adac06a9…b2585`（`work/deobf/src-manifest.json`）。
- 新增 `tools/deobf/verify_restored.py`：对 `src/main/java` 重新跑 javac（JDK 8 + 41 library + SDK + `ZeroDay_unsynth.jar`）→ **14,798 errors**（不能 find symbol 8,550 等，与 `work/buildcheck2/javac.log` 一致）。详见 `reports/D01-deobfuscation.md` §21、`EV-D01-016`。
- **状态：还原源码树已放进 `src`，但仍不可构建、未完成反混淆**（类/字段/方法仍是混淆名、字符串仍是加密调用、20 个 JNIC native 方法未还原）。
- **未入库**：按 AGENTS.md §3（公开仓库不提交反编译大段输出），`.gitignore` 忽略 `/src/main/java/zeroday/`；`scripts/build.ps1` 现在只编译 B04 shell 包（不编译还原树）；`scripts/test.ps1` 运行前清理 `work/B04/selftest`（自测不幂等的既有问题）。

## 10. 2027-01-02：继续修反编译源码（14,798 → 4,572，仍未可构建）

- 用户要求“反混淆代码直到能成为 src 被正常修改和构建”。本轮根因修复：
  - **嵌套 import 遮蔽**：sanitize 的 dot→$ 让裸嵌套类名解析到同包同名顶层类；`fix_import_shadow.py` 修复 2,554 处/673 文件 → 11,691。
  - **旧 UnSynthetic 丢全部 ACC_BRIDGE 方法**（混淆器给每个方法都标了 bridge）：改为清 flag 保留方法重建 `ZeroDay_unsynth.jar` → 11,340。
  - `SlotTypes.java`（ASM）导出字节码槽位类型 `work/deobf/slottypes.tsv`；`fix_synth_vars.py`/`javatypes.py`/`ExtIndex.java` 做源码级类型推断补合成临时变量声明；`fix_ctor_args.py` 把构造函数 this()/super() 参数引用的 prelude 赋值内联进实参 → 8,388→6,780。
  - `fix_bool_cmp_literals.py`、`fix_bool_conv.py` 修 bool/int 比较/赋值/return（5,353→5,012）；`fix_dup_decls.py` 清重复与 void 声明 → **4,572 errors**。
- 仍是 **4,572 个 javac 语义错误，不可构建、未完成反混淆**；详见 `reports/D01-deobfuscation.md` §23、`EV-D01-017`。

## 11. 2027-01-01：D01 续做——字符串解密基础与标识符重命名（部分完成，D01 仍 `IN_PROGRESS`）

本节记录 `prompts/D01-rename-decrypt.md` 的续做结果。**两个子任务均未达到提示词规定的完整门**：字符串只完成算法/种子/原始字节码盘点与一批静态站点解密，未把全部静态站点写回源码；重命名只对“变量类占位符”做了安全 AST 改写，类/字段/方法未改。详见 `reports/D01-deobfuscation.md` §41。

### 11.1 原始字节码字符串站点清单（`EV-D01-034`）

- 工具：`tools/deobf/StringSiteInventory.java`、`tools/deobf/run_string_inventory.ps1`、`tools/deobf/verify_string_inventory.py`；原始清单只在 `work/deobf/rd/inventory/`（忽略），其中 `SUMMARY.md`、`counts.json`、`call_sites.tsv`（75,460 行）、`MANIFEST.tsv`。
- 实测：`zeroday/` 3,975 个 class；**字符串源站点 70,273** 加种子/键行 5,187 = **75,460 call_sites 行**；自检 **41/41 PASS**，PC 校验 39,530 个方法 0 mismatch。
- **22,837 个 `invokedynamic` String 站点**（1,354 个类；每个站点先经 bootstrap handler 再调用每类 DES helper）；**1,357 个 DES helper 声明**（`static (IJ)String` + `Cipher.doFinal`；名字 a=905、b=366、c=49、d=12、e=15、f=8、g=2）；**1,356 处 clinit/Cipher**（1,953 个 `<clinit>` + 2 个 `$jnicClinit` + 1 个 crypto util `doFinal` 块）；`ldc` String 21,875 个站点 / 4,616 个不同值；其它拼接/字符串操作/外部或库派生值分类见 SUMMARY。
- **原生 app 代码没有直接 invokestatic helper 调用**：之前源码里的 `b(...)` 是 Vineflower 对 invokedynamic 的降级表示；原字节码实际是 indy。此差异对第 2 步重命名与后续证据核对很重要。
- **零个完整源码字符串站点**：当前 `src/main/java/zeroday/` 的 DES helper **1,341 个 `D01 stub` + 16 个反编译失败、0 个完整**；indy String 站点 22,607 stub + 230 failed；`<clinit>` Cipher 1,937 stub + 16 failed。即现有源码的任何字符串 helper 路径都不可直接运行。
- 种子表达式（`foggy1107.a(JJ,Object).a(J)`）：**2,592 个**（2,590 `<clinit>` + 2 `$jnicClinit`），其中 2,086 写入静态 `long` 字段；全 JAR 口径为 **2,740 个类**（`work/deobf/rd/seed_exprs_all.tsv`，另 148 个类在 `zeroday/` 外，如 `net/minecraft/client/main/Main`、`Start`、OptiFine/CEF/FLAC 辅助类）。当前源码只含 2,064 个 `foggy1107.a(` 调用，比原始 `zeroday` 少 528 个；这是源码树未完整保留种子表达式的已知差距。

### 11.2 种子/密钥算法（`EV-D01-035`）

- 种子不是常量：`b = foggy1107.a(A,B,lookupClass()).a(C)` 在共享图上执行，**依赖类初始化顺序/状态**；同一表达式在冷图、重复调用、不同前缀下值不同。独立实现（`rd_seed_interp.java` ASM 字节码解释器，不加载原 JAR）与独立转译实现（`work/deobf/rd/seedproto/`，从原字节码 lift + 独立编译 `foggy1107`/`princekin2765`）在样本上完全一致。
- 复现规则：对一个类，先在**全新图**上按 JVM 初始化顺序计算——外层类的种子祖先 root-first + 外层类（若有种子），然后是自身的种子父类祖先 root-first，最后是自身；`$` 内部类须包含外层链。接口祖先在这批样本上对种子无影响（33 个类 63 次候选探测结果相同）。全表：`work/deobf/rd/seed/seeds.tsv`（2,740 行；实际与 `chain_seeds_outer.tsv` 0 差异）。
- 验证（`rd_decrypt.py --check-order`）：**VALID 1,221、INVALID 0、NO_BLOB 331、NO_SEED_KEY_PATTERN 1,188**。1,221 个 blob 类全部通过第一层 27/142/45/9 等所有 chunk 的 PKCS#5 + 自定义 UTF-8 解码 + chunk 数校验；偶然通过概率可忽略。主样本：Main=63234015710910 (45/45)，Start=37399631794621 (9/9)，FX0k7=67560687428822 (27/27)，wozrbir=106997181565633 (142/142)，wozrbir$1=133128278889103 (2/2)。
- 331/1,188 不是“种子错误”，而是没有 `<clinit>` blob 或没有可识别的 `getstatic seed ^ K` 第一层模式（含 helper-only、clinit-only 变体等未覆盖形态）；需后续按类核对，不能算已解。

### 11.3 独立解密实现与验证（`EV-D01-036`）

- 第一层：`S = seed ^ key_xor`（每类 `key_xor` 从 `<clinit>` 字节码恢复；如 FX0k7 49213684731320）；DES/CBC/PKCS5Padding，key=BE8(S)，IV=8 个 0，DECRYPT_MODE=2；内嵌 String 字面量按 `ISO-8859-1` 字节流按字节码 span 切 chunk（首 chunk 长度非前缀、后续 `charAt(pos)` 前缀，细节在 `work/deobf/rd/decrypt/SPEC.md`）；解码器 `c(byte[])` 非标准 MUTF-8（0x80–0xBF 直接单字符；C0–DF 2 字节；其余 3 字节；截断规则按字节码）。
- 第二层：`slot = idx ^ (int)(key & mask) ^ xor_const`（每类从 helper 字节码恢复；FX0k7 mask=32767、xor=25814）；`DES/CBC/PKCS5` 解密 `j[slot]`（key=BE8(key)，零 IV），再 `c()`；缓存于 `k[]`。公式在 Main/Start/FX0k7/wozrbir 随机 (idx,key) 上对字节码 trace 0 mismatch。
- 工具（纯 Python 标准库；不加载/执行原 JAR）：`tools/deobf/rd_decrypt.py`、`rd_decrypt_classfile.py`、`rd_decrypt_eval.py`、`rd_decrypt_des.py`、`rd_decrypt_codec.py`、`rd_decrypt_check.py`；selftest `rd_decrypt_selftest.py` 实际跑 **63 checks, 0 failed**（FIPS DES 向量、零向量、JDK CBC 向量、随机向量、padding、codec 边界、真实类与负向对照）。另有纯 JDK `javax.crypto` 交叉验证 22 随机向量。
- 已物化结果只在本机忽略目录：`work/deobf/rd/decrypt/j_all.jsonl`（1,221 个 VALID 类的完整层 1 `j[]`；SHA-256 `3d493742…6c8a33`）；`clinit_sites_all.tsv`（**2,555 个 `<clinit>` 内常量折叠后的层 2 明文站点，250 个类，2,555/2,555 ok**；如 FX0k7 pc1081=`http`、pc1156=`https`）。**这些明文没有写回源码**：2,555 个站点所在的 clinit 在现有源码中绝大多数是 stub，无法安全替换；22,837 个 app-method indy 站点需要跨方法求 `(idx,key)`，尚未解决。
- 运行时正面对照：2,555 个明文与 `Configuration.txt` 137 模块/292 设置名精确命中 **7** 个（模块 Ghost/Music/ZeroDay；设置 Fast/Item/Time/Weather；仅 clinit 常量，不能形成完整类↔模块映射）；大小写不敏感 42 个，短子串 125 个不计。没有完整 expected 表，**0 mismatch 不能声称**；没有故意改坏期望的对照。

### 11.4 标识符重命名（`EV-D01-037`，仅部分完成）

- 工具：`tools/deobf/rd_rename/`（javac 8 Tree API 全量符号盘点 + `rd_rename_Apply` + `rd_rename_Audit` + `rd_rename_ValidateInventory.py`；说明 `tools/deobf/rd_rename/README.md`）。盘点：3,977 文件、**480,531 符号**、970,986 源码引用、0 unresolved、0 javac 诊断；`CLASS/INTERFACE/ENUM/ANNOTATION` 3,628/226/105/1；FIELD 22,850、ENUM_CONSTANT 989、METHOD 35,154、CTOR 4,688、PARAM 67,161、LOCAL 340,335、EXCEPTION_PARAM 5,271、RESOURCE_VAR 6、TYPE_PARAM 117；`$` 顶层名 1,085 个、0 真正的嵌套/局部/匿名声明。
- 契约候选：硬 `KEEP_CONTRACT_CANDIDATE` 12,171（外部 override 1,375、源内 override 组 11,028、native 20、enum 常量 989、`SerializedName`/`@Expose` 131/129、hides_supertype_field 2,549、name_in_string_literals 122、external supertype 768 等；`@Override` 注解 0 个，故用 javac `Elements.overrides/hides`）；INFO_ONLY 4,020；`candidate_actions.jsonl` RENAME_LIKELY 451,835 / KEEP_MEANINGFUL_HINT 16,525 / KEEP_CONTRACT 12,171。原型（只写 `work/.../proto_src`）已证明含 class/ctor/field/method/type-param/override 组的 AST 映射、文件改名、raw audit 可行（486 edits、71 files、3 renames、javac 0、audit PASS；负向对照：改坏 inventory、映射 toString、native 类映射均按预期失败）。
- **实际应用到 `src` 的只有保守子集**：411,994 个 placeholder 变量符号（PARAM 66,389、LOCAL 340,330、EXCEPTION_PARAM 5,269、RESOURCE_VAR 6）；全部 E3 结构名：`methodParamNNNNN` / `localValueNNNNN` / `caughtExceptionNNNNN` / `resourceValueNNNNN`；无 E1/E2，类型 0 个、字段 0 个、方法 0 个、类型参数 0 个、类 0 个被改名。779 个非占位变量名保留。E1/E2/E3 统计：E1=0、E2=0、E3=411,994（仅变量）。
- 应用副本：`work/deobf/rd/rename/var_src/`（应用报告 `var_apply_report.json`、mapping `var_mapping.tsv`、effective `mapping_effective.json`、`var_audit_report.json`）。结果：**edits 1,014,474、filesChanged 3,909、mapped 411,994、fileRenames 0、overridesAuto 0**；`rd_rename_Audit`：**PASS files=3977 textsEqual=3977 changedTokens=1014474 declsMatched=480531 refsMatched=970986 errors=0**（把新变量名按 map 归一化后与改名前逐字节一致）。
- **未改名**：全部类名、字段名、方法名、类型参数名仍是原混淆名；`javac` 0 error **只证明编译**，不能证明反射/序列化/JNI/外部调用契约安全。没有达到 2.4 的“100% 候选有处置”门，不能声称重命名完成。源码已同步该子集（见 §11.5）。
- 当前源码不能安全完成全量改名：字符串反射参数未全解密（`reflection_sites.jsonl` 仍 58 个反射站点，多为加密参数）、外部包（`net/minecraft/*` 等）对 `zeroday` 成员的二进制/调用契约未接入映射规则、17 个 `// $VF: Couldn't be decompiled` 占位文件无声明。需要先完成字符串/外部 xref/保留规则，再做类型/成员批次。

### 11.5 追加批次：类型/字段/方法 E3 重命名（`EV-D01-039`，仍非完整门）

- 变量批次之后又做了保守的“内部类型/成员”批次。生成器 `tools/deobf/rd_rename/make_member_mapping.py`（另见 `add_placeholder_xrefs.py`、`ExternalXrefs.java`）：
  - **外部契约**：用 `ExternalXrefs` 扫描原 JAR 中 `zeroday/` 之外的全部类（105 类型/106 字段/447 方法引用）；再把 17 个只有占位源码、实际由未改 JAR 提供的 `zeroday` 类作为外部契约补扫（合计 190 类型/461 字段/895 方法引用）。被外部/占位类引用的类型、name+desc 被引用的字段/方法一律不改。
  - **契约/语义保留**：排除所有 `KEEP_CONTRACT` 与 `hides_supertype_field`/`same_name_field_in_supertype`/`name_in_string_literals`；排除 enum 类型与 enum 常量、annotation；排除持有 native 方法的类（3 个 JNIC 类）；排除 24 个含 `reflection_sites.jsonl` 站点的文件内全部声明（737 个符号）；只对 `candidate_actions.jsonl` 为 `RENAME_LIKELY` 的名字改名；排除 `name+desc` 在源码中多处声明（潜在 override 组）的方法 14,077 个。方法/字段/类型的具体保留原因计数见 `member_mapping_debug` 与报告 §42。
  - **映射规模**：显式 14,630 条（T 2,653 / F 7,425 / M 4,552），加自动构造器 3,144、自动 override 传播 17 → **effective 17,791 条**（T 2,653 / F 7,425 / M 4,569 / C 3,144）。全部为 E3：`RestoredClassNNNN`、`RestoredInterfaceNNNN`、`restoredFieldNNNNNN`、`restoredMethodNNNNNN`；名称只陈述类型种类/位置序号，不声称业务语义。类型名带 `$` 的顶层类也按普通 E3 重命名；文件随之改名（2,653 个）。
  - **应用结果**：`edits=153,395`、`filesChanged=3,815`、`mapped=17,791`、`fileRenames=2,653`、`overridesAuto=17`；`verify_restored.py` 对副本 rc 0/errors 0；`rd_rename_Audit` PASS：textsEqual=3977、changedTokens=153,395、declsMatched=480,531、refsMatched=970,986、errors=0。审计后同步到 `src` 与 `build/zeroday-src/src`；最终验证见 §11.6。
  - **编译中实际发现并修正的契约缺口**：首版 map 曾让 Apply 拒绝（`hides_supertype_field` 等 INFO 原因与 SDK 外部 override `setSprinting` 等 4 个）；随后发现占位类 `o8PvWO6vkYqqWpJg4`/`zsqdlq...`/`PtFH...` 通过未改 JAR 的父接口/类（`dgozv...`、`o7sP7`、`ikaynqe...` 等）被引用，ASM 扫描遗漏这些接口，导致 4 个 `incompatible types`；补扫 17 个占位类后归零。这是关键的“占位类在 classpath 上仍是旧二进制”契约。
  - **仍未完成**：24 个含反射站点的文件内声明全部保留（未解密，未知是否指向其他文件）；`reflection_sites.jsonl` 的 58 个加密反射参数没有解析；其他未含反射站的类仍可能被外部反射/字符串动态引用。类/成员改名数虽大，**仍不能声称 100% 候选有处置或重命名门通过**；下一步需要解密反射参数并对每个 `KEEP` 给出证据，再处理剩余 14,077 个潜在 override 方法组（需按组统一映射）。

### 11.6 最终状态与回退/验证

- 工作树起点：`d01-rd-before/`（3,977 / 43,020,683 B / agg `cf9bff64…b7e`）；变量批次后检查点 `work/deobf/d01-rd-before-rename/`（53,992,352 B / agg `835f3a2e…f445a`）；成员批次前检查点 `work/deobf/d01-rd-before-member-rename/`；**最终：3,977 `.java` / 54,763,841 B / agg `40c73406b002af6c0bbc7360b69f41d760b9b9d592b795ed97489abe06074ff7`**（`work/deobf/rd/manifest-final2-name0.txt`）。
- `python tools\deobf\verify_restored.py` → `rc 0 seconds 43.5 errors 0 files 3980`；`build\zeroday-src\build.ps1`（同步后）→ `sources: 3977`、`build OK`（exit 0），`build\classes` 3,960 个 .class，`build\zeroday-restored.jar` 21,030,161 B SHA-256 `95A344BFE2B88528BBB1C63FF8E264D1A5C592683BE4080C38257A2FAB0E4E20`（jar 变大是 E3 类/成员名与常量池字符串变长，不是新增业务代码）。
- 限制不变：**5,651 个 `D01 stub` 仍在**，行为不等价；`D01` 保持 `IN_PROGRESS`；B03/B04–B09 状态未改；没有改 `docs/parity-matrix.md` 的 `UNTESTED`/`PASS`。本任务距完成口径仍有：全部静态站点物化/动态白名单、完整重命名与契约、全量对照与报告门。

## 12. 2027-01-01：app-method indy 站点局部静态解析 + 1,063 个明文物化（`EV-D01-041`、`EV-D01-042`）

### 12.1 目标与边界

§11.3 只解出 `<clinit>` 级 2,555 个站点；app-method 的 indy 站点 `(idx,key)` 之前未解析。本轮新增**方法内常量求值**工具，并在**不改名前的变量树**上把能静态确定的调用替换为字面量。它是**严格子集**：不处理跨方法 key 传播、不处理未知分支、不处理 stub/缺失方法；不是“22,837 个 app 站点全部解出”。

### 12.2 解析器：`rd_app_sites_resolve.py`（`EV-D01-041`）

- 输入：`work/deobf/rd/seed/seeds.tsv`（仅 `VALID`）、`j_all.jsonl`、`invokedynamic_all.tsv`（`family=c_indy_string` 的每方法 PC 列表）；逐类调用 `trace_method(cf,m,seed_field,seed_value)`，只 trace 至少含一个 String indy 站点的方法，跳过 `<clinit>`、`<init>` 以外的 helper 本体/`$jnicClinit`。
- 只接受 `(int 常量, long 常量)` 的 indy 调用；按每方法 PC 排序算 `ordinal`；用 `decrypt_site` 解 `j[slot]`；同一 PC 在循环多次执行时去重（否则会重复计数）。
- 实际运行（8 worker，12.7 s）：**1,221 个 VALID 类、3,662 个含站点的方法、17,544 个 indy 调用被 trace 看到、1,472 个去重后的局部常量站点（276 类 / 570 方法）**；6 个方法 trace 报错（`t.errors`），许多方法只被 trace 单路径，所以“看到 17,544 / 22,837”不是全覆盖。输出 `work/deobf/rd/app_sites/concrete_sites.tsv`（1,472 行，字段 class/method/desc/pc/idx/key/ordinal/method_site_count/text）与 `resolution_summary.txt`。
- 典型局部常量样本（仅内部核对，原文只在忽略目录）：wozrbir 3 个、A8F 1 个、IG8u 7 个；例如 IG8u 的目标方法共 9 个 String indy 站点，trace 取得前 7 个常量站点，证明局部 trace 的“前缀 + 可能中间跳过”形态（本轮只按 PC 精确 ordinal 映射，不假设前缀）。

### 12.3 物化器：`rd_materialize_app_sites.py`（`EV-D01-042`）

- 输入为**成员改名之前**的 `work/deobf/rd/rename/var_src/`（类/方法/helper 仍用原名称；变量已 E3），复制到 `work/deobf/rd/src_var_strings/`。对每个 concrete 站点：
  1. 用原方法 key `M:<class>#<method>(<desc>)<ret>` 在 `symbols.jsonl` 查声明行（变量改名不改行号）；
  2. 解析方法体，按源码顺序找该 class helper 的**双实参调用**；
  3. **仅当源码 helper 双参调用数 == 原 bytecode String indy 站点数**时继续；按 concrete 站点的 `ordinal` 替换对应调用为 Java 字符串字面量（ASCII/UTF-16 控制字符转义，非 ASCII 保留 UTF-8）；倒序改偏移避免错位；
  4. 不满足计数、缺失方法、构造器、stub 等全部跳过，不猜测。
- 结果：**1,063 个站点 / 204 个类 / 434 个方法**完成替换；`var_src → src_var_strings` 共 204 个文件变化、1,061 行新增/1,061 行删除（同一行可能含 2 个站点）。未物化的 concrete 站点 **409 个 / 136 个方法组**：65 组 `missing_key`（原字节码有站点但当前源码无对应方法声明，若 descriptor 被修过/方法被删）、57 组 `source0`（源码方法体是 stub，无 helper 调用）、11 组 `mismatch`（源码 helper 调用数与 bytecode 站点数不等，拒绝猜）、3 个构造器（本轮不处理 `<init>`）。
- 验证：`verify_restored.py --src work\deobf\rd\src_var_strings --out work\deobf\rd\app_sites\strings_build` → `rc 0 seconds 50.7 errors 0`；独立 `rd_verify_materialization.py` 用 `materialized.tsv` 重放替换并逐字节对比 → `checked files 204 mismatches 0 sites 1063`，`changed files 204 diff added lines 1061 diff removed lines 1061`。

### 12.4 把明文物化与成员改名合并、最终验证

- 对 `src_var_strings` 重新应用**同一份** `member_mapping.tsv`（keys 在 var 树稳定、字符串修改不改类型/成员名）：`string_member_src`；Apply `analyzed files=3977 decls=480531 refs=967797 errors=0; edits=153395 filesChanged=3815 mapped=17791 fileRenames=2653 overridesAuto=17`。**refs 从 970,986 降到 967,797（-3,189）**：被替换掉的 helper 调用及其引用不再存在，说明字面量替换确实移除了语言级引用，不是文本拼接技巧。
- `verify_restored.py --src string_member_src --out string_member_build` → `rc 0 seconds 47.2 errors 0`。
- `rd_rename_Audit --orig src_var_strings --renamed string_member_src` → **PASS files=3977 textsEqual=3977 changedTokens=153395 declsMatched=480531 refsMatched=967797 errors=0**（仅针对成员改名归一化；字符串差异由上一节的 1,063 条重放校验独立覆盖）。
- 同步至 `src/main/java/zeroday` 与 `build/zeroday-src/src`；最终 **3,977 `.java` / 54,698,465 B / agg SHA-256 `9b3e5a4e622634935ccc7421b4a3bbafe1fbb2f832e5236e8db2fb7c14f48fa0`**（`work/deobf/rd/manifest-final3-name0.txt`）；`verify_restored.py` → `rc 0 seconds 44.8 errors 0 files 3980`；`build\zeroday-src\build.ps1` → `sources: 3977`、`build OK`、3,960 `.class`、jar **21,022,046 B** SHA-256 `944CC7F235B12CAB729734502C69290B2044FCA0CF70E0B5E8D9020E9427B484`。检查点：`work/deobf/d01-rd-before-strings/` 是上一轮成员改名后的 54,763,841 B 树；`d01-rd-before-member-rename/`/`d01-rd-before-rename/`/`d01-rd-before/` 保留。

### 12.5 未完成与诚实边界

- **只物化了 1,063 / 22,837 个 app indy String 站点（约 4.7%）**；其余 21,774 个中，一部分是 trace 未走到的路径/未知参数/跨方法 key/循环或异常，另一部分是 stub/缺失/计数不等而未改。1,472 个局部常量只是静态下界，不代表完整静态站点集；没有动态白名单、没有全量 `(idx,key)` 解析。
- **未写回 clinit 2,555 个明文**；`j[]` 与 clinit 站点仍在 `work/deobf/rd/decrypt/`，clinit 仍为 stub（`$vfClinit$` 含非解密副作用，不能安全只替换）。
- **方法/序数映射是源码静态对应推断**：计数相等才映射；但未做逐调用数据流证明（例如 decompiler 是否在极少数方法重排求值顺序）。已由 204 文件逐字节重放 + 编译 + 成员审计覆盖可测部分，**不声称行为等价**；剩余 409 个 concrete 站点 skip 是显式缺口。
- 5,651 个 `D01 stub` 未减少；重命名反射门、100% 处置、JNIC native、17 占位类等 §42 未完成项全部仍在；`docs/parity-matrix.md` 未改，D01 `IN_PROGRESS`。
- 下一步：优先扩展 app 站点解析到**跨方法 key 传播/调用上下文**（或对 1,211 个未覆盖类做结构化回退），再把 clinit 明文物化；对 65 个 missing_key 方法核对 descriptor/删除原因；再处理反射参数和剩余 override 组。

## 13. 2027-01-01：跨方法单值参数传播 + 1,651 个 app 字面量物化（`EV-D01-043`、`EV-D01-044`）

### 13.1 目标与方法

§12 只允许方法内常量。本轮新增 `rd_app_sites_propagate.py`，用**调用点实参 → 目标方法形参**的单值传播扩展局部 trace：

1. `rd_callgraph_stats.py` 用原 JAR 字节码 `member_refs` 建立 `zeroday` 方法调用图，取所有 String indy 方法（4,594 个）的反向 caller 闭包：**7,890 个方法**（其中 6,958 个在 `seeds.tsv VALID` 类中且非 `<clinit>`/helper，实际 trace）。闭包包含从源码能到达任一字符串站点的所有 caller；不包含外部/反射调用。
2. `rd_decrypt_eval.trace_method` 新增可选 `initial_locals`（未给时行为不变；decrypt selftest 63/63 仍 PASS）。`rd_app_sites_propagate.py` 以 `max_steps=100000` 逐方法 trace：初始无参数假设、只给类 seed 静态字段；记录所有到有效 `zeroday` 方法的调用实参 `(tag,value)`；沿 super 链解析目标方法声明。
3. 对每个目标方法/参数槽，仅当**所有已观察 concrete 实参的唯一值只有 1 个**时，将其作为下一轮初始局部变量；出现多个不同值则保持 unknown（动态方法，不猜）。迭代传播（先 6,958 方法，其后只重 trace 推断变化的方法）。
4. 实际：11 轮传播（每轮 inferred_changed 951→271→123→102→48→24→12→5→7→5→2；第 11 轮仍有 2 个变化，**未证明完全不动点**，属欠近似），最终 trace 全部 6,958 方法：**2,760 个去重 concrete 站点 / 412 类 / 892 方法**；`inferred_methods=1,477`；22 个方法级 trace errors。对比 §12 局部常量 1,472 个 / 276 类 / 570 方法：**新增 1,288 个站点，1,472 个共有站点明文 0 冲突，旧集合是严格子集**。
- 输出 `work/deobf/rd/app_sites/propagated_sites.tsv`（2,760 行）、`propagated_inferred.tsv`（推断参数：class/method/desc/slot/tag/value），`reverse_closure.tsv`；**只在忽略目录**。参数值/明文不提交。

### 13.2 物化与验证（第二轮）

- 重新从**干净的成员改名之前树** `work/deobf/rd/rename/var_src/` 开始：`rd_materialize_app_sites.py work\deobf\rd\app_sites\propagated_sites.tsv`。规则与 §12.3 相同（源 helper 双参调用数 == 原 bytecode String indy 站点数，按 PC ordinal 替换为 Java 字面量；不满足即跳过）。结果：**1,651 个站点 / 287 个类 / 612 个方法**写回（第一轮 1,063 全部保留，新增 588）；1,637 行新增/1,637 行删除。未物化 1,109 个 concrete / 280 组：`missing_key` 69 组/173 站点、`source0` 147 组/722 站点、`mismatch` 48 组/194 站点、`constructor` 16 组/20 站点。
- `verify_restored.py --src work\deobf\rd\src_var_strings` → **rc 0 / 49.2 s / errors 0**；`rd_verify_materialization.py` 重放 1,651 替换并与产物对比 → **checked files 287, mismatches 0, sites 1651**。
- 重新应用同一 `member_mapping.tsv`（成员 keys 稳定）→ `string_member_src2`：`analyzed refs=966,034; edits=153,395; mapped=17,791; fileRenames=2,653`。相对 §12 的 refs 967,797 再 **-1,763**（新增 588 个 helper 调用被字面量取代）。
- `verify_restored.py --src string_member_src2 --out string_member2_build` → **rc 0 / 53.0 s / errors 0**；`rd_rename_Audit --orig src_var_strings --renamed string_member_src2` → **PASS files=3977 textsEqual=3977 changedTokens=153395 declsMatched=480531 refsMatched=966034 errors=0**。
- 同步到 `src/main/java/zeroday` 与 `build/zeroday-src/src`；最终 **3,977 `.java` / 54,663,792 B / agg SHA-256 `f319e39035695830a9c4c9cac76974f52b1c2e53efdb4ad33d60065f8d66aa9e`**（manifest `work/deobf/rd/manifest-final4-name0.txt`）；`verify_restored.py` → **rc 0 / 49.2 s / errors 0 / 3980 files**；`build.ps1` → `sources: 3977`、`build OK`、3,960 `.class`、jar **21,019,839 B** SHA-256 `FF9D7522E6CA420C4B9BB13A87EFF8B191B36434AB903B247C6F986E891D347F`。检查点 `work/deobf/d01-rd-before-propagation/`（上一轮 1,063 字面量树）保留。

### 13.3 边界与未完成

- **2,760 / 22,837 个 app 站点（约 12.1%）解析为 concrete；1,651 / 22,837（约 7.2%）写回源码。** 其余仍含跨方法多值/未知参数、未走到的分支、外部/反射调用、stub、missing_key、mismatch、构造器等。
- **传播是单值静态近似**：只传播闭包内（源码可达）调用观察到的唯一实参；没有覆盖外部调用/反射/线程入口；第 11 轮未完全收敛（2 个方法仍变更）；`max_steps=100000` 可能截断极长路径；**可能漏解，不是全量证明**。不过所有推断值都来自真实调用实参，且各轮未产生文本冲突；最终编译/重放/成员审计通过，仍**不证明行为等价**。
- 1,109 个 concrete 未物化（其中 722 个站点在 stub 方法）仍是显式缺口；`missing_key 69` 组提示源码方法/描述符需再核对；constructor 16 组未处理。
- clinit 2,555 个明文未写回；5,651 stub 未减少；反射 58 参数/24 文件 572 声明、14,077 潜在 override 组等重命名缺口全部仍在；`docs/parity-matrix.md` 未改，D01 `IN_PROGRESS`。
- 下一步：处理多值上下文（按调用上下文/调用点特化）、扩展到未命中 closure 的方法；对 69 个 missing_key 方法核对方法声明；constructors；之后 clinit 与反射。

## 14. 2027-01-01：helper 重载计数修正 + 构造器物化（1,832 个 app 字面量；`EV-D01-045`、`EV-D01-046`）

### 14.1 发现与修正（重要）

前几轮的物化器把「目标 helper 名字的所有调用」都计入调用数/ordinal，但同一类里还可能有**同名的 1 参数 helper 重载**（例如异常消息 helper `a(Exception)`），它们不是 String indy 站点。这会造成两种结果：

- 绝大多数情况下 `source` 计数大于 bytecode 站点数 → 被 `count_mismatch` 跳过（安全，但漏掉可物化站点）；
- 极小概率下 source 缺一个 2 参调用却多出一个 1 参调用，可能使计数相等而 ordinal 错位。**必须排除第二种风险。**

本轮修改 `rd_materialize_app_sites.py` 与 `rd_verify_materialization.py`：先对 helper 调用列表按 `argc == 2` 过滤，再比较 `len(calls)` 与 bytecode `method_site_count`、再按 `ordinal` 取调用。独立审计上一轮已物化的 **626 个方法组**：全部满足 `2-arg 调用数 == method_site_count`，且 **0 个**“all-calls 数==expected 但 2-arg 数<expected”的错位危险组。即前几轮已写回的 1,651 个站点没有被这个重载问题影响；本轮只是恢复被误跳过的站点。

### 14.2 构造器支持

此前 `<init>` 行直接跳过。现在物化器对 `method == '<init>'` 使用 `C:<dotted-class>#<desc>` 在 `symbols.jsonl` 找 CONSTRUCTOR 行号，构造函数名用类 simple name（含 `$` 的顶层类亦然），其余规则不变。共物化 **18 个构造器站点**。另有 2 个构造器组（含 1 个 inner `$` 类 missing_key、1 个 stub/mismatch）仍跳过。

### 14.3 数字（从干净 `var_src` 重新物化）

- 输入仍为 `work/deobf/rd/app_sites/propagated_sites.tsv`（2,760 concrete / 412 类 / 892 方法）。
- 2-arg 过滤 + 构造器支持后：**1,832 个站点 / 314 类 / 666 方法 / 18 个构造器**写回（本轮前 1,651；**+181**：2-arg 过滤恢复 163 个，构造器 18 个；旧 1,651 全保留）。
- 未物化 concrete：**928 站点 / 226 组**：`missing_key_synthetic` 52 组/99 站点、`source0` 147 组/722 站点、`missing_key_placeholder` 17 组/74 站点、`mismatch` 8 组/31 站点、`constructor` 2 组/2 站点。mismatch 组从 48 降到 8（40 组被 2-arg 过滤修正后纳入）；remaining 8 是 source 中确实有额外 2 参 helper 调用（可能是分支复制/lambda），拒绝猜。
- `src_var_strings`：`verify_restored.py` rc 0 / 49.8 s / errors 0；`rd_verify_materialization.py` → **checked files 314, mismatches 0, sites 1832**；+1,818/-1,818 行。
- 重新应用 `member_mapping.tsv` → `string_member_src3`：`refs=965,491`（上轮 966,034，-543；181 新站点×3 refs 的近似）、edits=153,395、mapped=17,791、fileRenames=2,653；`verify_restored.py` rc 0 / 50.3 s / errors 0；`rd_rename_Audit` **PASS texts=3977/changedTokens=153,395/decls=480,531/refs=965,491/errors=0**。
- 最终源码：**3,977 `.java` / 54,654,775 B / agg SHA-256 `441b48ef2cad7965824bf88259b16188bdcefda5d99d9f3b309372717d04bcef`**（`work/deobf/rd/manifest-final5-name0.txt`）；`verify_restored.py` rc0 / 49.8 s / errors 0；`build.ps1` → `build OK`、3,960 `.class`、jar **21,020,144 B** SHA-256 `921E33EBF8CBF074C982269E5166A9D4C3D4978BD550DD09AA9385845927C554`。检查点 `work/deobf/d01-rd-before-2arg-fix/`（1,651 字面量树）保留。

### 14.4 边界

- 覆盖仍只有 **1,832 / 22,837（约 8.0%）**写回；2,760 / 22,837（12.1%）解析为 concrete；其余 20,077 个 app 站点未解析。`source0` 722 是 stub；placeholder 74 在 17 个未反编译类；synthetic missing_key 99 与剩余 mismatch 31 需要 lambda/方法对应研究。
- 2-arg 过滤修正的是**计数口径**，不会使旧 626 组出错（审计证明 0 danger）；但不改变“ordinal 映射基于计数相等+源码顺序”的静态假设，仍非行为等价。
- clinit 2,555 明文未写回；5,651 stub 未减少；反射/重命名缺口未变；D01 `IN_PROGRESS`，本批仍非完整门。
- 下一步：分析 `missing_key_synthetic` 52 组（可能 lambda/桥接）与 8 个剩余 mismatch；placeholder 17 类需其它反编译器；后再 clinit 与反射参数。

## 15. 2027-01-01：local-seed `<clinit>` 模板——VALID 1,221 → 1,465（`EV-D01-047`、`EV-D01-048`）

### 15.1 模板

此前 `seed_key_candidates` 只识别 `getstatic own.seed:J; ldc2_w K; lxor` 的 **static 字段**模板。检查 NO_SEED helper 类（如 `zeroday/AbjwjI`）发现第二种模板：种子结果留在**操作数栈/局部变量**，没有 static seed 字段：

```text
foggy1107.a(A,B,lookupClass()).a(C)   -> long seed on stack
...                                   (中间可有 HashMap 等初始化，种子仍在栈上)
ldc2_w K; lxor; lstore_N              -> 局部种子密钥
```

`AbjwjI` 实测：seed=119002657311844、`K=125161269033939`、`lstore_0`；修复后 `--check --class zeroday/AbjwjI --seed 119002657311844` → **VALID chunks=3 ok=3 expected=3 field=None key_xor=125161269033939**。

### 15.2 实现

- `tools/deobf/rd_decrypt.py` `seed_key_candidates`：在存在 `zeroday/promise2462.a(J)J` 调用时，额外收集 `ldc2_w; lxor; lstore_N` 候选（`field=None`、`key_xor`、`pc`、`seed_local`）；`choose_seed_candidate` 将 `seed_field='?'` 视为未指定（NO_SEED 行没有 static 字段名）；`trace_clinit` 对 local 候选走 `trace_method(..., seed_promise_result=True)`。
- `tools/deobf/rd_decrypt_eval.py`：`Trace`/`trace_method` 新增可选 `seed_promise_result`；当其为真且调用 `zeroday/promise2462.a(J)J` 时，将返回值替换为已知 `seed_value`（其余执行逻辑不变；不传时行为不变）。
- `tools/deobf/rd_decrypt_selftest.py`：新增 `live.abjwji.local_seed_valid` 与 `live.abjwji.local_seed_negative`（+1 只翻转 DES parity，故负向用 seed+2），**65 checks / 0 failed**；旧 63 项仍通过。
- 批量重跑 `work/deobf/rd/decrypt_all2.py`（2,740 行 seeds.tsv，8 worker，50.9 s）：
  - **VALID 1,465**（原 1,221，**+244**；含 241 个 `zeroday` 类、3 个外部类）
  - NO_BLOB 396、NO_SEED_KEY_PATTERN 879；
  - 新增 244 类共 **2,060 个 `j[]` chunk**；`clinit_sites2.tsv` 2,559 个 clinit 站点（+4）；旧 1,221 类全部仍在 VALID；
  - `work/deobf/rd/decrypt/j_all2.jsonl`（1,916,898 B，SHA-256 `085A4A6671A9D1FE2CCA8F42269E8460BC0C633A4AA9605FCEA437AAE0BD1738`）、`clinit_sites2.tsv`、`decrypt_local_summary.txt`；旧 `j_all.jsonl` 保留未改。`work/deobf/rd/seed/seeds2.tsv` 将新 VALID 标为 VALID（2,740 行）。

### 15.3 对 app 站点的影响（诚实记录）

以 `seeds2.tsv` / `j_all2.jsonl` 重跑 `rd_app_sites_resolve.py`：1,465 类、4,280 个含站点方法、`seen=19,137`、局部常量仍 **1,472**。
重跑 `rd_callgraph_stats.py`（closure 7,999，trace 7,685）与 `rd_app_sites_propagate.py`（11 轮、`inferred_methods=1,483`、`errors=22`）：最终 **2,761 concrete / 413 类 / 893 方法**（相对原 2,760 仅 **+1**；新增类的大部分站点是 key 参数运行时决定，单值传播没有解出）。新增的 1 个站点在 `zeroday/RfmU678d7$FTt7Q9r1X06urLY0164282406508866#AMwtKG(J)String pc26`（明文 `step.`），其 `helper` 元数据缺失，物化器报 `no_helper` 跳过。

物化从干净 `var_src` 重跑：仍 **1,832 站点 / 314 类 / 666 方法 / 18 构造器**（`materialized_iter5.log`；+1 concrete 未物化，故写回数不变）；未物化 concrete 变 929（新增 1 个 no_helper）。最终源码仍为上一轮 **3,977 `.java` / 54,654,775 B / agg `441b48ef…bcef`**（`d01-rd-before-2arg-fix/` 之后无 src 改动）；`verify_restored`/`build` 结果沿用 §14.3 的 final5。**本轮增量主要是解密算法覆盖（+244 类、+2,060 j chunk、VALID 1,465），不是更多 app 字面量。**

### 15.4 边界与下一步

- 剩余 NO_BLOB 396、NO_SEED 879（共 1,275 个种子类）仍是不同模板/无 cipher 的未覆盖集合；新增 244 个 VALID 类的 app 站点仍多为动态 key，静态物化未增加（+1 concrete/no_helper）。全量字符串门仍未过。
- 2,555→2,559 个 clinit 站点仍只在本地，未写回；5,651 stub、反射、override 组等重命名缺口不变。
- 下一步：按类归类剩余 NO_SEED/NO_BLOB 模板（`ldc2_w/lxor/lstore` 之外）；对新增类的参数 key 做调用上下文/多值分析；再回到 missing_key/mismatch 与 clinit/反射。

## 16. 2027-01-01：`lstore` 带操作数模板——VALID 1,465 → 1,673（`EV-D01-049`、`EV-D01-050`）

### 16.1 发现

上一节 local-seed 检测只匹配 `lstore_0..3`（无操作数形式），漏掉 **`lstore <operand>`**。`zeroday/bwJHl4hC4`：

```text
foggy...a(C)                         -> seed on stack
ldc2_w 87796820764756; lxor; lstore 9
lload 9; dup2; ldc2_w 49534162443818; lxor; lstore 11; pop2
```

首个候选 key_xor=87796820764756 / seed_local=9；第二个为派生 key（候选也记录）。`--check --class zeroday/bwJHl4hC4 --seed 82292108424021` → **VALID chunks=4 ok=4 expected=4 field=None key_xor=87796820764756**。

### 16.2 实现与批量结果

- `rd_decrypt.py` 的 local 模板检测放宽为 `lstore*`（含 `lstore` 操作数形式；`seed_local` 从 mnemonic 后缀或 operand 读取）。
- `rd_decrypt_selftest.py` 增加 bwJHl4hC4 正/负向 2 项 → **67 checks / 0 failed / ALL PASS**（负向 seed+2）。
- `rd_decrypt_all2.py` 重跑 2,740 seeds：**VALID = 1,673**（1,465 → +208；相对旧 1,221 共 +452）、NO_BLOB = 424、NO_SEED_KEY_PATTERN = 643。
  - 新增 208 类：178 个 `zeroday`；其中 **10 个带 helper 的类**（新增约 90 个 app indy 站点）和 168 个无 helper 类；其余为外部/未在 inventory 类。
  - 新增 3,016 个 `j[]` chunk；`clinit_sites2.tsv` 2,586 个 clinit 站点（+27）。
  - **helper 类覆盖：1,355 / 1,357**；仅剩 2 个 JNIC 类（`fryqoengdjbkepmuxe`、`iekfwgtfyplv`，使用 `$jnicClinit`，按边界不处理）。
  - `j_all2.jsonl`：2,018,048 B，SHA-256 `EE2348CAF1E9FB154D2C427209CB7CADB57E425960AEAC233E3CE7C7A6F9C0A9`；`seeds2.tsv` 更新为 1,673 VALID；旧 `j_all2_iter1.jsonl` 保留。

### 16.3 对 app 站点的影响（仍无写回增量）

- 以新 seeds2/j_all2 重跑：局部解析 1,673 类、4,300 个含站点方法、`seen=19,170`、局部 concrete 仍 1,472；callgraph closure 8,018（trace 7,724）；传播 11 轮、inferred_methods=1,484、errors=22 → **2,761 concrete / 413 类 / 893 方法**（与上轮相同！新增 10 个 helper 类的 app 站点仍全部是运行时 key/未被单值推断）。
- 物化/最终源码**未变**：1,832 站点 / 314 类 / 666 方法 / 18 构造器；最终 3,977 `.java` / 54,654,775 B / agg `441b48ef…bcef`（verify rc0、build OK、jar `921E33EB…27C554` 沿用 §14.3 / §15.3）。
- 本轮增量是**解密侧覆盖**：VALID +208、j chunk +3,016、clinit 站点 +27、helper 类覆盖 1,355/1,357；不是 app 字面量写回。

### 16.4 边界与下一步

- 剩余 NO_BLOB 424、NO_SEED 643（1,067 个种子类）仍未覆盖；其中 helper 仅剩 2 个 JNIC。app 静态写回仍 1,832/22,837（8.0%）；重命名门、5,651 stub、反射/override 缺口未变。
- `clinit_sites2` 2,586 个明文未写回；后续先按类核对剩余 NO_* 是否还有模板（非 helper 类多已无 app 站点），再把重点放回 missing_key_synthetic 52/99、mismatch 8/31、placeholder 17/74，以及 clinit/反射。

## 17. 2027-01-01：第三批重命名——按 owner 精确外部契约，补改 7,966 个内部字段（`EV-D01-051`、`EV-D01-052`）

### 17.1 发现：旧批次的外部字段匹配过宽

§42 的成员批把外部引用按 **全局 `(name,desc)`** 保留：只要外部 JAR 有任一 `a:J` 字段引用，所有类里名为 `a:J` 的字段都不改。虽然安全，但把大量纯内部字段一并保留。字符串阶段后的 fresh inventory（`work/deobf/rd/rename_cur`，3,977 文件、480,531 符号、965,491 refs、0 javac 诊断、58 个反射站点、`stringNameHitCount` 1,563）显示：

- 非 E3 字段 15,425 个；其中仅 **131** 是 `KEEP_CONTRACT_CANDIDATE`、1,154 是其它 contract（如 hides_supertype）、197 在反射站点文件、5,877 被 `KEEP_MEANINGFUL_HINT` 启发式保留；**7,966 个仍是 `RENAME_LIKELY`**。
- 说明旧批的“外部字段全局匹配”过宽（另剩余方法几乎都被 override 组/contract 保留，类型几乎全被 external/meaningful/reflection/contract 覆盖，见下）。

### 17.2 第三批规则（只改字段）

生成器：`tools/deobf/rd_rename/make_third_mapping.py`（基于 fresh `rename_cur`；旧 `external_xrefs.tsv` 的旧名称仍适用于未改名/外部类）。规则：

- 只处理 **FIELD**；不改类型、方法、构造器（类型：按 action/contract/reflection 之后 0 个候选；方法：13,902 个共享签名/override 组、11,031 个 KEEP_CONTRACT、4,841 个 KEEP_MEANINGFUL、356 反射、278 外部 **均保留**，只 58 个候选，本批不动）。
- 外部字段契约改为 **按 owner 精确匹配 + 继承解析**：从原 JAR 的 class 文件沿 superclass/interface 链找字段声明；`external_xrefs` 中 461 个 field ref 解析出 **148** 个 `(declaringOwner,name,desc)`，对应声明全部保留。旧批次把 7,966 个纯内部字段误保，本轮释放。
- 其它全部沿用：`KEEP_CONTRACT`、`other_contract`（如 `hides_supertype_field`/`same_name`/`name_in_string_literals`）、`KEEP_MEANINGFUL_HINT`、反射站点文件内声明、`serialVersionUID`、E3 已改名符号不动。
- 新名统一 E3 `restoredFieldSecond00001..07966`；不含业务含义，不与已有符号冲突。

### 17.3 应用、审计与最终树

- 映射 `work/deobf/rd/rename/third_mapping.tsv` **7,966** 条。Apply 副本 `work/deobf/rd/rename/third_src`：`edits=28,716 filesChanged=2,822 mapped=7,966 fileRenames=0 overridesAuto=0`（无 `--allow-contract`）。
- `verify_restored.py --src third_src --out third_build` → **rc 0 / 46.4 s / errors 0**；`rd_rename_Audit --orig src/main/java --renamed third_src` → **AUDIT PASS files=3977 textsEqual=3977 changedTokens=28716 declsMatched=480531 refsMatched=965491 errors=0**。
- 同步 `third_src` 到 `src` 与 `build/zeroday-src/src`；检查点 `work/deobf/d01-rd-before-third-fields/`（1,832 字面量、上一轮 54,654,775 B 树）保留。
- 最终：**3,977 `.java` / 55,028,984 B / agg SHA-256 `041792ba9e4a58e469cb67ce06e20c879ac957b8e149979587b4f36348053425`**（manifest `work/deobf/rd/manifest-final6-name0.txt`）；`verify_restored.py` → **rc 0 / 51.9 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,055,783 B** SHA-256 `FB7E3310B27957FF6F4DB3AEE147FE639FA713F9B1674327DC5285CE6A36CDAA`。
- 累计有效重命名（E3 结构名）：变量 411,994 + 类型 2,653 + 字段 7,425 + **7,966** + 方法 4,569（含 override auto 17）+ 随类自动构造器 3,144。全部 E1=0、E2=0、E3；本轮新增字段 7,966 个 E3。

### 17.4 仍未完成/风险

- 重命名门仍未过：反射 58 参数（仅 1 个 `forName("UTF-8")` 已因字符串物化变字面量，其余仍加密）、24 个反射站点文件内声明保留、14,077 个多声明同名方法（override 组）未改、KEEP 表未逐项；字段第三批仍可能被未解密的动态反射访问（反射站点文件外），不能证明安全；`javac 0` + Audit PASS 只证明可编译/文本一致。
- 5,651 stub 未减少；app 写回 1,832/22,837（8.0%）；clinit 2,586 未写回；`j_all2` VALID 1,673、helper 1,355/1,357 保持；`docs/parity-matrix.md` 未改；D01 `IN_PROGRESS`。
- 下一步：重跑 fresh inventory on third tree 作为后续基线；对剩余字段/方法/类型逐项证明 KEEP（反射参数解密/外部 xref/override 组）；字符串侧回到 missing_key_synthetic/mismatch/placeholder 与 clinit。

## 18. 2027-01-01：第四批重命名——保守的非 override 方法组（7,397 个方法；`EV-D01-053`、`EV-D01-054`）

### 18.1 先试“整组 override”失败（记录）

基于 `rename_cur` 的 58 反射文件/外部引用/contract 过滤，先尝试把 `(name,desc)` 相同的内部方法组整组改名：eligible **6,313 组 / 14,692 方法**（组内每个成员均无 external/object/native/string/annotation contract，仅 `overrides_supertype` 或 RENAME_LIKELY；反射文件/外部方法/meaningful 等整组跳过）。Apply 在验证阶段直接 **rc 1 / 20 errors**，报告 `override group conflict ... vs group target 'restoredMethodSecondNNNNN'`；原因是一组真实 override 关系可跨**不同 descriptor**（covariant 返回/泛型桥接/bridge），按 `(name,desc)` 分组把它们拆成不同新名，Apply 的 override 组传播发现冲突。

这个尝试**没有应用**；日志 `work/deobf/rd/rename/method_apply.log` 保留。该失败说明不能简单按 name+desc 给 override 组改名；要真正做整组需使用 javac 的 override 图（含 bridge/covariant）统一映射。

### 18.2 保守成功批次：只改“无源 override”方法组

新生成器 `tools/deobf/rd_rename/make_method_noneoverride_mapping.py` 在旧规则上再收紧：**组内任何成员带 `overrides_supertype` 就整组跳过**（因此不会与任何源内 override/桥接组相交）。其它规则同 §17：排除外部引用（按 owner + JAR 继承解析，extM 433 个声明）、反射文件、`KEEP_MEANINGFUL_HINT`、external/Object/native/string/annotation contract；排除 `main`/序列化/common 入口名；组内所有成员分配同一个 E3 新名 `restoredMethodSecond00001..05286`。

- 结果：**5,286 个方法组 / 7,375 个显式方法**；保留计数：internal_override 11,451、reflection 8,006、meaningful 5,471、ext 1,265、contract_forbidden 926、常见入口名等 660。
- Apply 副本 `work/deobf/rd/rename/method2_src`：`edits=53,155 filesChanged=3,063 mapped=7,397 fileRenames=0 overridesAuto=22`（实际 7,375 显式 + 22 自动传播）。**22 个 auto 目标全部是仅 `overrides_supertype` 的内部 override 方法，且不在任一反射文件内**；effective map 7,397 个方法，无外部/反射/meaningful 被自动带入。
- 验证：

```text
verify_restored.py --src method2_src --out method2_build → rc 0 / 45.4 s / errors 0
rd_rename_Audit --orig src/main/java --renamed method2_src
  → PASS files=3977 textsEqual=3977 changedTokens=53155 declsMatched=480531 refsMatched=965491 errors=0
```

- 同步到 `src` 与 `build/zeroday-src/src`；检查点 `work/deobf/d01-rd-before-method-batch/`（第三批字段后的 55,028,984 B 树）保留。
- 最终：**3,977 `.java` / 55,409,932 B / agg SHA-256 `6530160b089e96531b82e41d9ccc97c40e4c0ad2c1c3100a5cf14c8ec3acc80e`**（manifest `work/deobf/rd/manifest-final7-name0.txt`）；`verify_restored.py` → **rc 0 / 52.6 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,097,348 B** SHA-256 `0044A5F9E8B277E6D623F37F8E6F82642CCEC8B68F07631AC1D071F848DD33B1`。
- 累计 E3 改名：变量 411,994 + 类型 2,653 + 字段 15,391 + 方法 **11,966**（4,569 + 7,397）+ 自动 ctors 3,144；E1=0、E2=0。

### 18.3 仍未完成

- 方法剩余 23,210 个非 E3：internal override 组 11,451、反射文件 8,006、meaningful 5,471、ext 1,265、contract_forbidden 926、入口名 660 等（按方法数近似，含重叠）；**没有**完成 override 组统一映射。
- 反射 58 参数仍多数加密；24 反射文件 572 声明未动；KEEP 表未逐项；字段/方法仍可能被未解密反射访问；`javac 0` + Audit PASS 不证明行为等价。
- 字符串：写回 1,832/22,837（8.0%）、VALID 1,673、helper 1,355/1,357、clinit 2,586 未写回；5,651 stub 未减少；`docs/parity-matrix.md` 未改；D01 `IN_PROGRESS`。
- 下一步：用 javac override 图做真正的整组方法重命名（含 bridge/covariant）；或先重跑 Inventory 得到第三/四批后基线；残余字符串缺口 missing_key_synthetic/mismatch/placeholder/clinit 优先级视时间。

## 19. 2027-01-01：第五批重命名——javac override 图的真实整组方法（7,388 个；`EV-D01-055`、`EV-D01-056`）

### 19.1 取得真实 override 图

在 §18 非 override 批后重跑 Inventory（`work/deobf/rd/rename_cur2`：3,977 文件、480,531 符号、965,491 refs、0 错误，32.5 s）。新增 `tools/deobf/rd_rename/rd_rename_DumpGroups.java`：调用 `rd_rename_Core.sourceOverridePairs`（`Elements.overrides/hides`），用并查集输出**真正的 override/hide 组**。在当前树运行：

```text
overridePairs=11329  groups>1=1907  methods=11680
```

这解决了 §18.1 的失败原因：同组可跨不同 descriptor（covariant/bridge），不能按 `(name,desc)` 分组。

### 19.2 组级过滤与第一次应用（发现隐藏继承缺口）

`tools/deobf/rd_rename/make_method_override_mapping.py` 基于 `override_groups.tsv` 与 `rename_cur2`：

- 每个 **真实组** 的全部成员都必须合格才整组改；组内任一成员不满足即整组跳过。
- 排除：已 E3 成员、外部方法（按 owner+JAR 继承解析的 extM 433 声明）、反射站点文件、`KEEP_MEANINGFUL_HINT`、external/Object/native/string/annotation contract、main/序列化/common 入口名。
- 结果：**1,328 组 / 7,414 个方法**；保留：meaningful 2,682、reflection 873、ext 542、name 126、already_e3_group 28、contract_forbidden 15。
- 新名 `restoredMethodThird00001..01328`；组内所有成员同一个新名。
- 第一次 Apply `method3_src`：`mapped=7,414 edits=23,695 files=2,432 overridesAuto=0`；但 `verify_restored` **rc 1 / errors 2**：
  `oxumgvekcnmfluh`、`zgcpgtqmbdbaxbtqoa` 无法 override `RestoredInterface0049.z_()`。
- 根因：`z_` 的真实 override 组是 `RestoredInterface0306#z_` 等 26 个声明，但 `RestoredInterface0049.z_()` 的实现在子类继承自父类（父类不直接实现 0049）；`sourceOverridePairs` 不表达“子类接口仅由继承方法满足”的这条边。该组改名为 `restoredMethodThird00462` 后，0049 仍要 `z_`，子类找不到覆盖。

### 19.3 修正：排除该 26 方法组，重新应用 7,388

- 从映射中删除 `restoredMethodThird00462` 整组（26 个方法；`method_override_mapping_b.tsv` = 7,388）。`method3b_src`：

```text
Apply → edits=23,622 files=2,431 mapped=7,388 fileRenames=0 overridesAuto=0
verify_restored --src method3b_src → rc 0 / 44.6 s / errors 0
rd_rename_Audit --orig src/main/java --renamed method3b_src
→ PASS files=3977 textsEqual=3977 changedTokens=23622 declsMatched=480531 refsMatched=965491 errors=0
```

- 同步到 `src` 与 `build/zeroday-src/src`；检查点 `work/deobf/d01-rd-before-override-batch/`（method2 后 55,409,932 B 树）保留。
- 最终：**3,977 `.java` / 55,716,649 B / agg SHA-256 `f40943dd0328419f848d2e8f6449462a3255cb6bd61f8dc7c417be7bb0190bf3`**（manifest `manifest-final8-name0.txt`）；`verify_restored.py` → **rc 0 / 43.2 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,132,069 B** SHA-256 `F655E1F01C793F054DFF4D48B9452A6804836C6E06249585E6BAF7F66F4C8358`。
- 累计 E3 改名：变量 411,994 + 类型 2,653 + 字段 15,391 + 方法 **19,354**（4,569+7,397+7,388）+ 自动 ctors 3,144；E1=0、E2=0。

### 19.4 仍未完成

- 方法剩余约 **15,800 个非 E3**：未入组的 meaningful 名称、反射文件内方法、外部 override/contract、入口名、`z_` 26 方法组（为保持隐藏接口实现未改）等；反射 58 参数/24 文件 572 声明/KEEP 表未逐项；字段/方法可能被未解密反射访问；`javac 0`/Audit PASS 不证明行为等价。
- 字符串：写回 1,832/22,837（8.0%）、VALID 1,673、helper 1,355/1,357、clinit 2,586 未写回；5,651 stub 未减少；`docs/parity-matrix.md` 未改；D01 `IN_PROGRESS`。

## 20. 2027-01-01 晚：完整源码续做——首批 79 个 stub 方法体从重映射 JAR 恢复（`EV-D01-057`、`EV-D01-058`）

### 20.1 管线修正（使重映射反编译可用）

- old→current 的字段/方法映射 TSV owner 必须是 **internal slash**（首次 dotted owner 造成 ASM 未命中；已修，见 §52）。
- ASM 重映射 JAR 需要把 zip entry 名也改成 remapped 类名（`rd_restore_RemapJar.java` 已改）；否则 `--only`/筛选/输出文件名仍是旧名。
- 重映射 JAR 的 Vineflower 必须显式 `--remove-synthetic=false --remove-bridge=false`（`--no-remove-synthetic` 不生效）；否则该 JAR 的大量 synthetic 类/方法被删，输出空壳。
- 全 JAR 反编译会被个别类（`qhwxfxdnbdjrcou`、`qmrblkgvxxbvona` 等）长时间卡住；改为**按 stub 类分块**（先试 80 类/块、超时 90 s 自动二分、跳过已知卡类），并用外部 `ext-deps.jar` 方式反编译 `stub-only.jar`。脚本见 `tools/deobf/restore_chunk_decompile.py`。

### 20.2 首批恢复（仅非 crypto/clinit 的逻辑方法）

- 当前已获得的 stub 类块输出合并为 `work/deobf/remap/vine_partial2/zeroday`（**1,369 个类**；分块任务仍在收尾时取当前快照）。`restore_scan.py`：当前源码 stub 3,279（这 1,369 文件范围内）中 `matched_body=1,257`、`no_candidate=1,218`、`remap_failed_body=730`、`ambiguous=74`；候选中有 1,158 个因 Vineflower 参数名是无效 Java 标识符（数字/关键字，body 用 varN 别名）被保守跳过。
- `restore_apply.py` 只替换**当前 stub 方法体**：保留当前签名，用 remapped body；做了三件事：原始参数名→当前 `methodParam...`；`a<"r">(x)` 形式的 Vineflower 伪泛型调用→`a(x)`；`volatile()/class()/short()/protected()/throws()` 这类旧 sanitize 过的关键字调用→`name_()`。
- 第一次应用 99 个匹配 body；`verify_restored` 暴露语法/类型错误，逐文件回退（`RestoredClass0501` 语法错误；后续 35 类类型错误由逐文件回退处理）→ **保留 79 个方法（79 个文件）**：`call` 69、`next` 2、其余 8 个方法（含 `restoredMethodSecond00065`、`XpM2HEd1Jguzpujkrqgvzajwxtd` 等）；**stub 5,651 → 5,572（-79）**。没有改动任何 stub 以外的方法。
- 同步到 `src` 与 `build/zeroday-src/src`；检查点 `work/deobf/d01-rd-before-stub-restore1/` 保留（前一棵树）。
- 最终（首批恢复后）：**3,977 `.java` / 54,569,312 B / agg SHA-256 `aacc635d4ccb7c0b2eb7ec0b786e6b23965e65b8516404adfde83d090c988696`**（manifest `manifest-final9-name0.txt`）；`verify_restored.py` **rc 0 / 55.3 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,134,767 B** SHA-256 `8FDBD61F6A5AD846A5EEC4AF2A7C83B1D719FBDFCB4422FF0B912D81EB9BAB83`。

### 20.3 未完成（仍远未达到完整 src）

- stub 仍 **5,572**；其中 `$vfClinit$`/crypto helper/占位类/无效参数名方法大多尚未恢复；17 占位类未动；20 native/JNIC 未动；分块反编译仍有大量 `remap_failed_body`（Vineflower 失败）与 no_candidate。
- 恢复方法只是 99 个尝试中剔除编译失败文件后的 79 个；**没有行为等价测试**（B03 仍未满足）；`javac 0`/build OK 只证明语法/类型/构建通过；`docs/parity-matrix.md` 未改。
- 下一步：继续合并分块输出→扩展候选（处理无效参数名/别名、更多语法 quirk）；优先恢复非 crypto/clinit；对剩余 17 占位类与 20 native 单独立项。

## 21. 2027-01-01 20:xx：完整源码续做——分块输出全量合并后第二批 16 个方法恢复（`EV-D01-059`、`EV-D01-060`）

### 21.1 分块反编译结果全量合并

- `work/deobf/remap/vine_chunks3` 的 142 个分块目录（80 类/块超时二分后的输出）合并得到 **1,844 个唯一 stub 类 `.java`**（上一轮取快照时 1,369 个），合并到 `work/deobf/remap/vine_partial3/zeroday`；已无 java 进程运行，分块任务收尾。
- 以当前（已恢复 79 个方法、stub 5,572）源码重新 `restore_apply.py` 到 `restore_try7`：
  `stub_methods=5,572`、`restored=53`、`no_candidate=1,684`、`invalid_raw_param=1,538`、`no_remap_file=1,131`、`remap_failed_body=1,056`、`ambiguous=110`、`keyword_call_fixed=15`、`generic_call_fixed=8`。

### 21.2 第二批应用/回退结果

- 首次 verify 6 个语法错误（`RestoredClass0501`），回退后 217 个类型/符号错误；逐文件回退 22 个文件（`arhjm`、`bthfDnFyiEs2XAqKBBxOrEvbEOu`、`KaKNDHzPeDmRB`、`RestoredClass0254`、`RestoredClass0547`、`osuasahgyzu` 等），再 4 轮回退 `RestoredClass2225`、`adcnohwjmmfngwsesjrgynvpnsmtw`、`diotjhi`；最终 `verify_restored` **rc 0 / 43.3 s / errors 0**。
- **保留 16 个新恢复方法 / 15 个文件**（其中 `a1lW...$FTt...` 恢复 2 个：`toString`、`AMwtKG`；其余为 `call` 10、`computeNext` 2、`restoredMethodThird01283`、`restoredMethodSecond00557`）。**stub 5,572 → 5,556（-16；累计 -95）**。
- 这 16 个方法中 `call`/`computeNext`/`toString`/`AMwtKG` 均非 crypto/clinit；未同步任何被回退文件。
- 同步 `restore_try7` 到 `src`/`build`；检查点 `work/deobf/d01-rd-before-stub-restore2/`（第一批恢复后的树）保留。

### 21.3 当前最终状态

- **3,977 `.java` / 54,570,867 B / agg SHA-256 `65b5271c1a9b1a2e6957aa1ab902f787a52439d8eb8ce457541c82b63c8edecd`**（manifest `manifest-final10-name0.txt`）。
- `verify_restored.py` **rc 0 / 61.3 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,134,819 B** SHA-256 `F05F03201652E8D5605D7620A81B50DD5D1DBF14AD085B588A92CE439BFFCE7C`。
- stub **5,556**；17 占位类、20 native/JNIC、未恢复的 crypto/clinit/参数歧义方法仍在；D01 `IN_PROGRESS`，完整行为源码未达到。

### 21.4 下一步

- 继续从 `vine_partial3` 中处理 `invalid_raw_param`（1,538：Vineflower 参数名数字/关键字、body 用 `varN/* $VF was: N */` 别名）与 `remap_failed_body`（1,056）；可尝试按参数位置/类型 + `$VF was` 别名解析；但必须每批 verify。
- 剩余 `no_remap_file=1,131` 表示分块反编译尚未产出这些 stub 类（chunk job 跳过/卡住类或未覆盖）；`no_candidate=1,684` 需另做方法签名匹配；占位 17 类需单独处理。

## 22. 2027-01-01 21:xx：完整源码续做——数字参数别名/lambda 修复 + 第三批 59 个非 crypto 方法（`EV-D01-061`、`EV-D01-062`）

### 22.1 参数别名与 lambda 修复

- `restore_apply.py` 处理 Vineflower 数字/关键字参数名（`final Type 0`，body 使用 `varN/* $VF was: 0 */`）：从 body 中找所有带该 `$VF was` 注释的 `varN`，**排除已在 body 中声明的局部变量**，唯一未声明者即参数别名 → 替换为当前 `methodParam...`。结果：`invalid_raw_param` 从 1,538 降至 264，候选 `restored` 从 53 升至 **1,311**。
- 发现另一类 Vineflower 语法 quirk：lambda 参数名也可能为数字/关键字（如 `filter(0x -> { return var1/* $VF was: 0x */ ...})`）；新增 lambda 参数修复（`lambda_param_fixed=7`），并将数字参数别名解析应用到 1,311 候选，语法错误计数从 368 降至 174。
- 由于候选大量是 crypto/clinit 方法（`a`/`b`/`$vfClinit$`），恢复这些 body 会引入受检异常等错误且并非本轮目标；`restore_apply.py` 新增 `skip_crypto_body`（body 含 `Cipher/SecretKey/SecretKeyFactory/DESKeySpec/IvParameterSpec/MessageDigest` 或方法名 `$vfClinit$` 的跳过），跳过 1,092 个；剩余 `restored=219`。

### 22.2 第三批保留结果（非 crypto 逻辑方法）

- 对 219 候选做 verify/回退：初次 174 语法错误（4 个文件），回退后 1,392 类型/符号错误（109 个文件），再回退 `RestoredClass2225` 类等 1 个文件/轮，最终 **59 个新方法 / 59 个文件**：
  - `apply` 47、`compareTo` 3、`load` 1、`onSuccess` 1、`gMZV3AYRhqbS`/`gMZV3AYRhqbSBWJxcl1LZ` 各 1、其余 restoredMethod 若干。
  - **stub 5,556 → 5,497（本轮 -59；累计 -154）**。
- 注意：try8/try9 的 1,311/1,311 候选包含大量 crypto 与类型不匹配，未同步；仅保留 try10 的 59 个方法。
- 同步 `restore_try10` 到 `src`/`build`；检查点 `work/deobf/d01-rd-before-stub-restore3/` 保留（第二批恢复后树）。

### 22.3 当前最终状态

- **3,977 `.java` / 54,588,797 B / agg SHA-256 `353585c7672214a9817f9de2d665bc3ac16e3743e1a178f6128a0bf59ea82d02`**（manifest `manifest-final11-name0.txt`）。
- `verify_restored.py` **rc 0 / 53.8 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,136,725 B** SHA-256 `36878A09CF55B859D346E6FC4955DA3E791D313CBFC10A51069283CC0387DD27`。
- stub **5,497**；17 占位、20 native、crypto/clinit helper 大量未恢复；B03 未满足；D01 `IN_PROGRESS`。

### 22.4 下一步

- 继续恢复剩余非 crypto 候选（`invalid_raw_param=264`、`remap_failed_body=1,056`、`no_remap_file=1,131`、`no_candidate=1,684`、`ambiguous=110`）；处理更多 Vineflower 语法 quirk。Crypto/clinit body 后续需另立“受检异常/初始化”恢复批次（不能简单跳过）。

## 23. 2027-01-01 21:xx：完整源码续做——定向补齐缺失类反编译，第四批 4 个方法（stub 5,493）

### 23.1 定向补齐 396 个缺失 stub 类

- 当前 2,144 个含 stub 的文件中，1,748 个已有块输出，**396 个缺失**（`work/deobf/remap/missing_stub_classes.txt`）。
- 新增 `tools/deobf/restore_chunk_missing.py`（复用分块机制，10 类/块、超时 45 s、二分、跳过超时单类；外部 `ZeroDay-currentnames2.jar`）。运行结果：**384 个类输出**（`vine_missing_out`），10 个单类超时跳过（`iVMBJuPxc`、`mcyuvitsf$FTt7Q9r1X06urLY`、`onsefwjgsxc`、`qNQRmmsB1FblJnwikdmxbomgmrqjpcen$FTt7Q9r1X06urLY`、`CKhUmM`、`RestoredClass0507`、`RestoredClass0679`、`RestoredClass1963`、`RestoredClass2026`、`h2zFT3b3`）。
- 合并 `vine_partial3` + `vine_missing_out` → **`vine_partial4` 2,228 个唯一类**（覆盖全部 2,144 含 stub 文件中约 2,134 个；剩余 10 类超时）。

### 23.2 第四批结果

- `restore_apply.py`（当前 5,497 stub）在 partial4 上：`restored=222`、`skip_crypto_body=1,322`、`remap_failed_body=1,379`、`invalid_raw_param=327`、`no_candidate=2,042`、`no_remap_file=42`、`ambiguous=163`、`keyword_call_fixed=95`、`generic_call_fixed=63`、`lambda_param_fixed=10`。
- 222 候选 verify 后：首次 176 语法错误（5 文件）、回退后 1,659 类型/符号错误（136 文件）、再逐轮回退 5 个文件；最终 **rc 0**，只保留 **4 个新方法 / 4 文件**：`restoredMethodSecond00557`、`restoredMethodSecond04237`、`getObject`、`restoredMethodThird01283`（其余 218 个候选未同步）。
- **stub 5,497 → 5,493（本轮 -4；累计 5,651→5,493，-158）**。同步 `restore_try11` 到 `src`/`build`；检查点 `work/deobf/d01-rd-before-stub-restore4/`。
- 最终：**3,977 `.java` / 54,591,734 B / agg SHA-256 `cd137ffcb52560238bccb8cf2d8ac91d85c96895b69324588827f9419570038b`**（`manifest-final12-name0.txt`）；`verify_restored.py` **rc 0 / 45.9 s / errors 0 / 3980 files**；`build.ps1` → `build OK`、3,960 `.class`、jar **21,137,436 B** SHA-256 `AA9939D6D22FD9D309B8514CE679C109ED746E9A0990F68EE597D92A881A9EC7`。

### 23.3 边界/下一步

- 仍 **5,493 stub**、17 占位、20 native；`skip_crypto_body=1,322`、`remap_failed_body=1,379`、`no_candidate=2,042`、`ambiguous=163`、`invalid_raw_param=327` 待处理；10 个超时类未产出；B03 未满足、`docs/parity-matrix.md` 未改；D01 `IN_PROGRESS`。
- 下一步：crypto/clinit 单独做 `try/catch` 受检异常包装（需验证语义/编译）以利用 1,322 个 skip_crypto 候选；或继续处理 `remap_failed_body` 的 Vineflower 失败方法（换用 CFR 局部方法/手写）；10 个超时类单独处理。

## 24. 2027-01-02：完整源码续做——$vfClinit$ 静态初始化块批量恢复 1,548 个（stub 3,945）

### 24.1 诊断与工具

- 5,493 stub 中 **1,937 个 `$vfClinit$`**（1,926 no_candidate + 11 no_remap_file），旧 restore_apply 全部 miss；16 个已输出 rem 文件为全 NUL 损坏输出（`work/deobf/remap/vine_partial4`）。
- 新增 `tools/deobf/restore_clinit.py`：提取 rem 文件顶层 `static { ... }` → 内联到当前 `static { $vfClinit$(); }` 并删除 `$vfClinit$()` stub 方法；`return;`→`break d01_clinit;`（1,904 处），包 `d01_clinit: { try { ... } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new RuntimeException(e); } }`（受检 crypto 异常包装，**[SPEC]** 成功路径假设）；quirk 修复 generic 242 / keyword 4 / lambda 2。`vfclinit_stubs=1937`、`restored=1898`、`nul_or_empty_remap=16`、`no_remap_file=11`、`inline_site_missing=9`、`remap_failed_body=3`。
- 新增 `tools/deobf/restore_repair.py`：按 javac 报错行修复 Vineflower int/boolean 伪转换（`boolean cannot be converted to int/short/byte`：`true/false`→`1/0`，889 处；`int cannot be converted to boolean`：`(boolean)0/1` 去 cast，1,377 处），其余错误文件回退 src（98 enum 类、47 cannot find symbol、残量 `(boolean)(expr)` 等）；`repaired_files=947`、`reverted_files=350`。
- try12e：修复前 4,204 errors → 修复后 **rc0 / 76.6 s / errors 0 / 3,977 files**；相对旧 src 变更 **1,548 文件**；stub **5,493 → 3,945（-1,548；累计 -1,706）**；检查点 `work/deobf/d01-rd-before-stub-restore5/`。

### 24.2 最终树校验（G: 本机环境）

- 本机安装 Python 3.12.10；使用 JDK 25 验证/构建；Minecraft 依赖缺失部分由本机 `G:\Download\...\.minecraft\libraries` 与 `libraries.minecraft.net`/`repo1.maven.org` 汇集到 `work/deps-mc/`（42 classpath 项），模板 `work/B03/launch-template-g.txt`、本地 `build/zeroday-src/classpath.txt`（均忽略）。
- 最终：**3,977 `.java` / 66,956,314 B / agg `5abcaaab910b3407815b2e5084fd32a0b9c12383687bc7e69b5790c8c2a146bc`**（`manifest-final13-name0.txt`）；`verify_restored` **rc0 / 71.4 s / errors 0 / 3980 files**；`build.ps1` OK、**6,613 `.class`**、jar **24,498,766 B** SHA-256 `B0ED969FFA8B31AC1F806736A57778BA6479F381105DC7946ACF8A5927AD5DCD`；交付 zip 14,615,677 B SHA-256 `9e7f0930f676ca98ddbd238b4a9cff02c1be7e4ab08e2c4285a065d1ed57283b`。
- 仍 **3,945 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 24.3 下一步

- 处理普通 crypto/字符串 helper（`skip_crypto_body=1,322`，可同用 try/catch 包装 + verify 回退）；`remap_failed_body=1,379`、`no_candidate` 残量、`ambiguous=163`、`invalid_raw_param=327`、10 超时类、17 占位、20 native；98 个 enum 类 clinit 暂缓（enum 常量头与 `new` 冲突）。

## 25. 2027-01-02：完整源码续做——crypto/字符串 helper 方法恢复 1,228 个（stub 2,717）

### 25.1 `--allow-crypto` 与校验回退

- `restore_apply.py` 新增 `--allow-crypto`：仅跳过 `$vfClinit$`，body 含 `Cipher/SecretKey/SecretKeyFactory/DESKeySpec/IvParameterSpec/MessageDigest` 的普通方法用 `try { ... } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new RuntimeException(e); }` 包裹（**[SPEC]** 成功路径假设）。在 3,945 stub 树上：`restored=1540`、`crypto_wrapped=1322`、`remap_failed_body=1379`、`no_candidate=494`、`invalid_raw_param=327`、`ambiguous=163`、`no_remap_file=42`、keyword 94 / generic 63 / lambda 10。
- verify 逐轮回退：首轮 15 语法错误 / 5 文件（4 文件 `Unable to resugar constructor`，1 文件数字 lambda `(0xx,0x)`）；次轮 1,640 errors / 136 文件（cannot find symbol 963、int↔boolean 454、String→Object[] 48、bool→byte 17 等；repair 修 1 处 `(boolean)` cast）；再逐轮 5 个 `unreported exception Throwable/Exception` 文件（`RestoredClass2535`、`PgrsGnhduo`、`RestoredClass0027`、`adcnohwjmmfngwsesjrgynvpnsmtw`、`RestoredClass2606`）；最终 **rc0 / 65.3 s / errors 0 / 3,977 files**。
- 合计回退 **146 文件 / 312 候选方法**；保留 **1,228 方法 / 1,228 文件**；**stub 3,945 → 2,717（-1,228；累计 -2,934）**；检查点 `work/deobf/d01-rd-before-stub-restore6/`。

### 25.2 最终树

- **3,977 `.java` / 70,231,944 B / agg `afa9a3454186743822572205cae1931ef2eb47ac43974ac7b3da9da1a8f2e343`**（`manifest-final14-name0.txt`）；`verify_restored` **rc0 / 67.4 s / errors 0 / 3980 files**；`build.ps1` OK、**6,613 `.class`**、jar **25,384,722 B** SHA-256 `25E995A158325EF4BEDB28A14E0CE8D321D58D147094B6D89E639E582B722336`；交付 zip 15,439,803 B SHA-256 `4222b5f082e8959b81e5aa7088abe9400bf0abaea5382f7f869ce6e5e93f3e56`。
- 仍 **2,717 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 25.3 下一步

- `remap_failed_body=1,379`（CFR/Procyon 局部补）、`no_candidate=494`、`invalid_raw_param=327`、`ambiguous=163`、`no_remap_file=42`；批次 5/6 回退文件（350 + 146）仍为 stub；10 超时类、17 占位、20 native。

## 26. 2027-01-02：完整源码续做——参数类型/槽位别名匹配恢复 28 个方法（stub 2,689）

### 26.1 匹配增强与回退

- `restore_apply.py`：参数列表不等时改比“参数类型列表”忽略名字（`type_only_match=1945`）；原始参数名为 `varN` 时按 JVM 槽位推算（static 0 / 实例 1，long/double 占 2 槽）替换为 `methodParamN`（`slot_alias_fixed=587`，否则 `invalid_raw_param=34`）。在 2,717 stub 树上：`restored=637`、`keyword_call_fixed=233`、`generic_call_fixed=164`、`crypto_wrapped=95`、`lambda_param_fixed=27`、`remap_failed_body=1505`、`no_candidate=494`、`no_remap_file=42`、`ambiguous=5`。
- verify 逐轮回退：首轮 52 errors / 16 文件（12 文件 `Unable to resugar constructor`、`RestoredClass0933` 数字 lambda 等）；次轮 4,966 errors / 313 文件（cannot find symbol 3,255、int↔boolean 998、dereference 91 等）；再 5 个单文件（`...1624`、`...Gnhduo`、`...0027`、`...mtw`、`...2606`）。合计回退 **334 文件 / 609 候选方法**，保留 **28 方法 / 28 文件**（22 个 `RestoredClass*` + `awxdeotcq`、`isckltbpjdy`、`rppnzi`、`slxkpmyeierjssegyd`、`veuvbgpukdrv`）；**stub 2,717 → 2,689（-28；累计 -2,962）**；检查点 `work/deobf/d01-rd-before-stub-restore7/`。

### 26.2 最终树

- **3,977 `.java` / 70,261,962 B / agg `e6f071318a62ddb5bc6b6982a08ea06394d498ab018020699a644e1e1ca22756`**（`manifest-final15-name0.txt`）；`verify_restored` **rc0 / 85.4 s / errors 0 / 3,977 files**；`build.ps1` OK、**6,613 `.class`**、jar **25,393,168 B** SHA-256 `7C199FF6DFB0DEC638E4C1DC965B7DFFDF69B0DF6E099DDA0E6A1EBFF7A21173`；交付 zip 15,446,030 B SHA-256 `a87e49ce7ac9f5fcec0f1484fa0b5a21a77581f47e05c675cf76a56f3f5fd233`。
- 仍 **2,689 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 26.3 下一步

- 新增 `tools/deobf/restore_chunk_cfr.py` 已把剩余 stub 类用 CFR 0.152 分块反编译（69 块 / 63 ok / 6 单类超时 `PgrsGnhduo`、`RestoredClass0262/2064/2180`、`mcyuvitsf`、`wozrbir`；总 2,229.4 s），输出 `work/deobf/cfr_stub_out/zeroday` 共 1,278 文件。试跑 `restore_try15`：`restored=1626` 但 verify rc1 / 5,317 errors（CFR 无法结构化时输出 `** GOTO lblNN`、try 外 `catch`、`void varN_N;` 等）——下轮给 `restore_apply.py` 加 CFR body 过滤后再校验回退。
- 其余缺口：`remap_failed_body=1,505`、`no_candidate=494`、`invalid_raw_param=557`（try15 数）、`no_remap_file=37`、`ambiguous=5`；6 个 CFR 超时类、10 个 Vineflower 超时类、17 占位、20 native；第 14/15 轮回退的 350 + 146 文件仍为 stub。

## 27. 2027-01-02：完整源码续做——CFR 过滤后恢复 16 个方法（stub 2,673）

### 27.1 `--cfr` 过滤与回退

- `restore_apply.py` 新增 `--cfr`：跳过 CFR `failed to decompile`（计入 `remap_failed_body`）与含 `** GOTO`、`break blockNN;`、行首 `blockNN:`、`void varN_N;`、`cfr_ldc_` 的 body（`cfr_unstructured`）。在 2,689 stub 树 + `cfr_stub_out` 上：`restored=92`、`cfr_unstructured=1820`、`remap_failed_body=271`、`no_candidate=464`、`no_remap_file=37`、`keyword_call_fixed=11`、`ambiguous=5`、`type_only_match=1939`。
- verify 逐轮回退：首轮 701 errors / 35 文件（String→Lookup 449、int→char lossy 134、int→boolean 53、cannot find symbol 9、重复变量等）；再 3 个单文件（`RestoredClass0027`、`RestoredClass1963` code too large、`RestoredClass2606`）；最终 **rc0 / 96.6 s / errors 0 / 3,977 files**。合计回退 **38 文件 / 76 候选**，保留 **16 方法 / 12 文件**；**stub 2,689 → 2,673（-16；累计 -2,978）**；检查点 `work/deobf/d01-rd-before-stub-restore8/`。

### 27.2 最终树

- **3,977 `.java` / 70,273,620 B / agg `44e4a0f873a150cfc3abf584493dacde5d7af46d6b21dcb0eabb0fc661a4d0b8`**（`manifest-final16-name0.txt`）；`verify_restored` **rc0 / 96.6 s / errors 0 / 3,977 files**；`build.ps1` OK、**6,613 `.class`**、jar **25,396,477 B** SHA-256 `29F2BD793BC26D63712976C541C77AD077C26F9FC810308ADFBC0D1D2E913879`；交付 zip 15,448,472 B SHA-256 `2d2cdb5fec5a620490a8b976a580c60b2269a364b80c27aa88413834ab8ac13b`。
- 仍 **2,673 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 27.3 下一步

- CFR 输出中“仅块标签/`break blockNN;`”的 419 个 body 属合法 Java 语法，可让 `--cfr` 放宽为允许块标签（仍禁 `** GOTO`/`void` 声明）后校验回退；`void varN_N;` 形态（263 个仅此、613 个兼有块标签）需改写声明；`remap_failed_body=271`、`no_candidate=464`、`no_remap_file=37`、`ambiguous=5`、6 个 CFR 超时类、10 个 Vineflower 超时类、17 占位、20 native 待处理。

## 28. 2027-01-02：完整源码续做——放宽 CFR 块标签 body 恢复 14 个方法（stub 2,659）

### 28.1 `--cfr-blocks` 与回退

- `restore_apply.py` 新增 `--cfr-blocks`：允许 CFR 的 `blockNN: { ... break blockNN; }` 合法 Java 标签块，仍拒绝 `** GOTO`、`void varN_N;`、`cfr_ldc_` 与 `failed to decompile`。在 2,673 stub 树 + `cfr_stub_out` 上：`restored=492`、`type_only_match=1932`、`cfr_unstructured=1401`、`remap_failed_body=271`、`no_candidate=464`、`no_remap_file=37`、`keyword_call_fixed=145`、`ambiguous=5`、`invalid_raw_param=3`、`crypto_wrapped=2`、`slot_alias_fixed=2`。
- verify 逐轮回退：首轮 118 errors / 40 文件（`'catch' without 'try'` 70、`illegal start of expression` 37 等）；次轮 3,121 errors / 189 文件（String→Lookup 2,157、int→boolean 409、cannot find symbol 225、int→char 140、boolean→int 69）；再 9 个单文件（`wptrzxntvayav`、`RestoredClass0027`、`RestoredClass0455`、`trzum`、`RestoredClass1963`、`RestoredClass1861`、`RestoredClass2606`、`TigOTE`、`ijdydispffawvrwrssftgtchf`）；最终 **rc0 / 95.4 s / errors 0 / 3,977 files**。合计回退 **238 文件 / 478 候选**，保留 **14 方法 / 12 文件**；**stub 2,673 → 2,659（-14；累计 -2,992）**；检查点 `work/deobf/d01-rd-before-stub-restore9/`。

### 28.2 最终树

- **3,977 `.java` / 70,298,827 B / agg `976fe7c0b26c5c15faef09ee68efe41d5fb20b04879d193ab014949764c2c36e`**（`manifest-final17-name0.txt`）；`verify_restored` **rc0 / 95.4 s / errors 0 / 3,977 files**；`build.ps1` OK、**6,613 `.class`**、jar **25,401,719 B** SHA-256 `F729DE6B6A2E7913E61825EE8B225DA2AF352795A30E30D0C0580DCE2A8E5EF0`；交付 zip 15,453,061 B SHA-256 `78ee086bcbf0f7ad491231d9657c08d70aff3b688b19cdbb4388871969635135`。
- 仍 **2,659 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 28.3 下一步

- `cfr_unstructured=1,401`：`void varN_N;` 形态 810 个（CFR 把 `MethodHandle`/`long`/数组局部变量声明为 void，改写类型风险高）；`** GOTO` 形态约 525 个需语句级重组。`remap_failed_body=271`、`no_candidate=464`、`no_remap_file=37`、`ambiguous=5`；6 个 CFR 超时类、10 个 Vineflower 超时类、17 占位、20 native；各轮回退文件仍为 stub。

## 29. 2027-01-02：完整源码续做——方法级回退工具 + Vineflower 候选恢复 102 个方法（stub 2,557）

### 29.1 `restore_revert.py` 与回退

- 新增 `tools/deobf/restore_revert.py`：反复运行 `verify_restored.py`，按 javac `file:line: error:` 把错误行映射到最内层方法体，仅从 stub 树恢复该方法 body（name+params 匹配），无法映射时才整文件回退。
- 在 2,659 stub 树 + `vine_partial4` 运行 `restore_apply.py ... --allow-crypto`：`restored=594`、`type_only_match=1909`、`remap_failed_body=1495`、`slot_alias_fixed=542`、`no_candidate=494`、`keyword_call_fixed=215`、`generic_call_fixed=153`、`crypto_wrapped=95`、`no_remap_file=42`、`invalid_raw_param=29`、`lambda_param_fixed=27`、`ambiguous=5`。
- 15 轮 verify：50/4,950/1/26/20/3/14/5/16/2/4/5/1/1/0 errors，逐轮回退方法 16/408/1/19/12/3/14/5/8/1/1/2/1/1，整文件回退 0；合计回退 492 方法，保留 **102 方法 / 99 文件**；**stub 2,659 → 2,557（-102；累计 -3,094）**；检查点 `work/deobf/d01-rd-before-stub-restore10/`。

### 29.2 最终树

- **3,977 `.java` / 70,567,887 B / agg `af8cae1bc01b9f3098114b9cbde2bc2439efbce436ad1836e7e194d859302a83`**（`manifest-final18-name0.txt`）；`verify_restored` **rc0 / 77.5 s / errors 0 / 3,977 files**；`build.ps1` OK、**6,613 `.class`**、jar **25,481,913 B** SHA-256 `842B5C4B68BDADFE72687A7F91EE90C4DB5BC88B29CD040648605C9B8316441E`；交付 zip 15,525,194 B SHA-256 `9cb8a32ce9bae404581ecb45a66d21831cdee3a3c09a386ff2bded797bcf181d`。
- 仍 **2,557 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 29.3 下一步

- CFR 侧：`cfr_unstructured=1,401`（`void varN_N;` 810、`** GOTO` 约 525）、`remap_failed_body=271`、`no_candidate=464`（`$vfClinit$` 388、absent 68、仅参数数不同 8）；6 个 CFR 超时类已有 4 个产出（`RestoredClass0262/2064/2180`、`mcyuvitsf`）待并入 `cfr_stub_out`；`PgrsGnhduo`、`wozrbir` 未产出。用 `restore_revert.py` 重跑 Vineflower/CFR 候选，并用 CFR `static {}` 块尝试恢复 `$vfClinit$`。

## 30. 2027-01-02：完整源码续做——CFR 超时类并入 + 方法级回退恢复 94 个方法（stub 2,463）

### 30.1 CFR 超时类与回退

- 6 个 CFR 单类超时类（`-Xmx5g`、420 s）重跑，4 个产出（`RestoredClass0262` 18 方法、`RestoredClass2064` 36、`RestoredClass2180` 37、`mcyuvitsf` 61）并入 `cfr_stub_out`；`PgrsGnhduo`、`wozrbir` 无输出。
- `restore_apply.py ... work\deobf\cfr_stub_out ... --allow-crypto --cfr-blocks` 在 2,557 stub 树：`restored=476`、`type_only_match=1836`、`cfr_unstructured=1310`、`no_candidate=464`、`remap_failed_body=275`、`no_remap_file=24`、`keyword_call_fixed=141`、`ambiguous=5`、`invalid_raw_param=3`、`slot_alias_fixed=2`、`crypto_wrapped=1`。
- `restore_revert.py` 24 轮 verify（总错误 3,457；首轮 100 errors/39 文件，次轮 3,301 errors/193 文件 String→Lookup 2,288 等，后段单文件 code too large/IOException/未初始化等），回退 382 候选（371 方法级 + 1 整文件），保留 **94 方法 / 33 文件**（`bthfDnFyiEs2XAqKBBxOrEvbEOu` 14、`iekfwgtfyplv` 11、`KaKNDHzPeDmRB` 10 等）；**stub 2,557 → 2,463（-94；累计 -3,188）**；检查点 `work/deobf/d01-rd-before-stub-restore11/`。

### 30.2 最终树

- **3,977 `.java` / 70,692,549 B / agg `03d63f7e748d4898f6d4ef269a6e6e307d6a3f25d273d39aec9c3231df8a35dd`**（`manifest-final19-name0.txt`）；`verify_restored` **rc0 / 98.2 s / errors 0 / 3,977 files**；`build.ps1` OK、**6,613 `.class`**、jar **25,506,466 B** SHA-256 `3BF3FE6AED15650AACDAC2EFAA9F2440A1AA9A346B74267577010AEF1723EECB`；交付 zip 15,545,709 B SHA-256 `45992f8156688b716477d6a280d574cb0013e5d9f14f9b5de0e9e34511f17fb3`。
- 仍 **2,463 stub**、17 占位、20 native；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。

### 30.3 下一步

- 第 21 轮准备：`restore_clinit.py ... work\deobf\cfr_stub_out work\deobf\restore_try20` 试跑 `vfclinit_stubs=389`、`restored=379`、`return_to_break=138`、`inline_site_missing=9`、`no_remap_file=1`（未 verify/未同步）；随后用 `restore_revert.py` 做方法级/整文件回退校验。

## 31. 2027-01-02：完整源码续做——第 21 轮无新增（CFR static 块 / 替代反编译器 / CFR 选项负面结果；stub 2,463）

- CFR `static {}` 尝试：`restore_clinit.py ... work\deobf\cfr_stub_out work\deobf\restore_try20` → `vfclinit_stubs=389`、`restored=379`、`return_to_break=138`、`inline_site_missing=9`；`restore_revert.py` 5 轮（10,102 errors/242 文件 → 425 errors/135 文件 → 1 → 1 → 0）全部整文件回退，**0 保留**。原因是 CFR 静态块含清理残留纯表达式语句（`false ^ true;`、`0 - 0;`、`v2 = v2;`）与未声明名字（`var9`、`v0`、`var1_1`、`var2_2`）。
- CFR 选项（`--forcetopsort`、`--forcetopsortaggress`、`--aexagg`、`--antiobf`）对 `DviyBoNAT3IaRIyDR` 的 `** GOTO`/`void var` 数量无改善（25/29 左右）；Procyon 0.6.0 对 `lhiyeuilsueyiptmh` 仅产出 246 个 indy 辅助类、无目标方法；JD-Core 1.3.0-RC-1 抛 `ClassCastException` 无输出；Vineflower 1.12.0 单类 `parsing failure!`。
- 重跑 Vineflower 候选（`restore_try21`：`restored=457`）15 轮回退后 0 保留（平台）。
- 剩余 2,463 = `$vfClinit$` 389 + 其他 2,074（vine=failed & cfr void 523 / goto 375 / block 272 / failed 249；vine=ok 但编译失败 482；无输出 77 等）；树未变（同 `manifest-final19-name0.txt`，`03d63f7e…35dd`）；B03 未满足、`docs/parity-matrix.md` 未改、D01 `IN_PROGRESS`。
