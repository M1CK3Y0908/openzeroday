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
