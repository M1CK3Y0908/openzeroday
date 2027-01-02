# HANDOFF — OpenZeroDay D01 反混淆完整源码重建（交接给下一位 GPT / 代理）

> 生成日期：2027-01-02。当前批次：**D01（IN_PROGRESS，远未 DONE）**。
> 本文件是给接手者的一页式真相来源；细节以 `STATUS.md`、`reports/D01-deobfuscation.md`（§1–§64）、`docs/deobfuscation.md`（§1–§31）、`docs/evidence-index.md`（`EV-D01-001…079`）为准。

## 0. 一句话状态

- 仓库：`G:\Projects\openzeroday`，分支 `main`，远端 `https://github.com/M1CK3Y0908/openzeroday`，已推送到 `d5ec29d`（加本 HANDOFF 的提交在其后）。
- 工作区忽略树 `src/main/java/zeroday/` 是当前最好的重建源码：**3,977 个 `.java`，70,692,549 B，聚合 SHA-256 `03d63f7e748d4898f6d4ef269a6e6e307d6a3f25d273d39aec9c3231df8a35dd`**（`manifest-final19-name0.txt`）。
- 仍 **2,463 个 `D01 stub` 方法**（分布在 1,245 个文件：389 个 `$vfClinit$` + 2,074 个其他方法）、**17 个占位类**、**20 个 native（JNIC）方法**；**不是**行为等价完整源码，**B03 未满足**，`docs/parity-matrix.md` 未改，D01 `IN_PROGRESS`。
- 当前树验证/构建均通过：`verify_restored.py` → **rc 0 / 98.2 s / errors 0 / 3,977 files**；`build.ps1` → **build OK**，6,613 个 `.class`，jar **25,506,466 B** SHA-256 `3BF3FE6AED15650AACDAC2EFAA9F2440A1AA9A346B74267577010AEF1723EECB`；交付 zip（忽略）`work/deliverables/d01-src-current.zip` 15,545,709 B SHA-256 `45992f8156688b716477d6a280d574cb0013e5d9f14f9b5de0e9e34511f17fb3`（3,977 java + `manifest-final19-name0.txt` + `verify_restored.txt`）。

## 1. 任务与规则（必须遵守）

- 唯一目标：以用户提供的 ZeroDay 构建产物重建**行为等价**源码；证据优先，禁止编造功能/测试结果/哈希；“看起来完成”不算完成。规则全文见 `AGENTS.md`、`PLAN.md`、`STATUS.md`、`reports/D01-deobfuscation.md`。
- 只做 `STATUS.md` 当前批次；当前轨道是 **D01：反混淆/反编译原 JAR**（用户 2027-01-01 指示“不要自己重写游戏，而是反混淆 jar”）。B03 `BLOCKED` 未满足；B04–B09 暂停。
- 不加载/运行原 JAR（JNIC native 不执行）；反编译产物/原厂源码/明文二进制**不得 git 提交**（`.gitignore` 已忽略 `src/main/java/zeroday/`、`work/`、`build/`、`reference/`、`evidence/`、`*.jar`、`*.zip`、`*.log` 等；`scripts/check.ps1` 会拦截被追踪的禁止路径/扩展名）。**绝不 `git add -f`**。
- 每轮流程（当前约定）：检查点 `work/deobf/d01-rd-before-stub-restoreN/` → 生成 trial 树 → `verify_restored.py` / `restore_revert.py` 至 rc0 → 统计 stub（源码中 `D01 stub` 出现次数）→ robocopy 同步 `src/main/java/zeroday` 和 `build/zeroday-src/src/main/java/zeroday` → `rd_manifest.py` → 最终 verify → `build.ps1` → 重打交付 zip → 文档（报告 §、docs §、`EV-D01-…`、`STATUS.md` 第 N 轮、`tools/README.md`，均保持 CRLF）→ `git diff --check` + `scripts/check.ps1` → `git commit -m "D01: ..."` → `git push origin main` → 用实际 hash 替换报告里的 `待填` → 单独提交 `D01: record <ordinal> stub restore commit` 并再次 push。

## 2. 环境（本机为全新机器，路径必须知道）

- 工作目录：`G:\Projects\openzeroday`（`F:` 已不存在）。
- Python 3.12.10：`C:\Users\M1CK3Y\AppData\Local\Programs\Python\Python312\python.exe`（`python` 命令只是 WindowsApps 占位，必须用全路径；每次运行先设 `$env:PYTHONIOENCODING='utf-8'`，否则输出中文报 cp1252 错；PowerShell 下用 here-string `@'...'@ | & $py -`，不要 bash heredoc）。
- JDK 25：`C:\Users\M1CK3Y\.jdks\jdk-25.0.3\bin\javac.exe` / `java.exe`（本机无 JDK 8/17；verify/build 用 JDK 25 通过，build 有 6–7 条 removal warning）。
- 依赖：本机无 `D:\Minecraft`。42 个 classpath jar 已汇集在忽略目录 `work/deps-mc/`（40 个文件），启动/编译模板 `work/B03/launch-template-g.txt` 和 `build/zeroday-src/classpath.txt`（均含绝对路径 `G:/Projects/openzeroday/work/deps-mc/...`；**换机器/换目录后需批量替换路径前缀**，例如用 Python 把两文件里的 `G:/Projects/openzeroday` 替换成新根目录）。
- 反编译器 jar（`work/tools/`）：`cfr-0.152.jar`（主力）、`vineflower-1.10.1.jar`、`vineflower-1.12.0.jar`、`procyon-decompiler-0.6.0.jar`、`jdcli/jd-cli.jar`（1.3.0-RC-1）、`asm-*.jar`。
- Git：仓库本地 `user.name=M1CK3Y`、`user.email=m1ck3y.best@gmail.com`、`core.autocrlf=true`；`safe.directory` 已加。推送偶发 `schannel: failed to receive handshake, SSL/TLS connection failed`，等几秒重试 1 次通常成功；若仍失败按 AGENTS.md 记录原始错误并停止，禁止假装推送。
- 文档/STATUS/tools README 必须保持 CRLF（用 Python `newline=''` 读写并校验 `b.count(b'\n')-b.count(b'\r\n')==0`）；避免 `Get-Content/Select-String src\main\java\zeroday\*.java`（极慢），用 Python。`Remove-Item -Recurse -Force` 可能被策略拦截，用 Python `shutil` / 新目录。

## 3. 常用命令（复制即用）

```powershell
$py='C:\Users\M1CK3Y\AppData\Local\Programs\Python\Python312\python.exe'; $env:PYTHONIOENCODING='utf-8'
# 校验当前 src（rc 0 才算通过；约 80–100 s）
& $py tools\deobf\verify_restored.py --javac 'C:\Users\M1CK3Y\.jdks\jdk-25.0.3\bin\javac.exe' --src src\main\java\zeroday --out work\deobf\rd\final22_build --template work\B03\launch-template-g.txt *> work\deobf\rd\final22_verify.txt
# 清单（files / bytes / aggregate_sha256）
& $py tools\deobf\rd_manifest.py --src src\main\java\zeroday --out work\deobf\rd\manifest-final20-name0.txt
# 构建（约 2–4 分钟，输出 build/zeroday-src/build/zeroday-restored.jar）
powershell -NoProfile -ExecutionPolicy Bypass -File build\zeroday-src\build.ps1 -Javac 'C:\Users\M1CK3Y\.jdks\jdk-25.0.3\bin\javac.exe'
# 仓库规则检查
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\check.ps1
# 恢复流水线（生成副本 → 校验回退；tryN 自定）
& $py tools\deobf\restore_apply.py src\main\java\zeroday work\deobf\remap\vine_partial4 work\deobf\restore_try22 work\deobf\restore_try22_report.json --allow-crypto
& $py tools\deobf\restore_revert.py work\deobf\restore_try22 src\main\java\zeroday work\deobf\restore_try22_build --javac 'C:\Users\M1CK3Y\.jdks\jdk-25.0.3\bin\javac.exe'
# 同步 + 重打交付 zip（robocopy 返回 1 表示有文件复制成功）
robocopy work\deobf\restore_try22 src\main\java\zeroday *.java /NFL /NDL /NJH /NJS /NP /MT:8
robocopy work\deobf\restore_try22 build\zeroday-src\src\main\java\zeroday *.java /NFL /NDL /NJH /NJS /NP /MT:8
```

`restore_apply.py` 参数（`args` 为前 4 个非 `--` 参数：curroot remroot outroot report.json）：
- `--allow-crypto`：普通 crypto/字符串 helper 也用 `try { ... } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new RuntimeException(e); }` 包裹（**[SPEC] 成功路径假设**）；仅跳过 `$vfClinit$`。
- `--cfr`：跳过 CFR `failed to decompile` 与含 `** GOTO` / `break blockNN;` / 行首 `blockNN:` / `void varN_N;` / `cfr_ldc_` 的 body。
- `--cfr-blocks`：隐含 `--cfr` 的 failed 过滤，但放行 `blockNN:` 块标签；仍拒绝 `** GOTO` / `void varN_N;` / `cfr_ldc_`。
- 其他已实现修复：参数类型列表匹配（忽略参数名，`type_only_match`）、JVM 槽位别名（`varN`→`methodParamN`，`slot_alias_fixed`）、`$VF was` 别名、generic 调用、关键字调用、数字 lambda 参数、参数名替换。

## 4. 当前树与剩余缺口

- 当前源码：3,977 `.java` / 70,692,549 B / agg `03d63f7e748d4898f6d4ef269a6e6e307d6a3f25d273d39aec9c3231df8a35dd`；stub **2,463**（1,245 文件）。
- 剩余 stub 构成：
  - `$vfClinit$` **389**：Vineflower/CFR 的 `static {}` 块都因 enum/static final 赋值/类型错误或 CFR 清理残留伪语句（`false ^ true;`、`0 - 0;`、`v2 = v2;`、未声明 `var9`/`v0`/`var1_1`）无法编译（round 14/21 已试，0 保留）。
  - 其他 **2,074**（按 (Vineflower, CFR) 体分类）：vine=failed & cfr=void 523、cfr=goto 375、cfr=block 272、cfr=failed 249；vine=ok 但编译失败 482（未声明 `varNN` 伪局部变量、`(boolean)(int)`、`String→Object[]` 等）；无输出/无候选约 77。
- 已试过且**无效**的路径（不要重复烧时间）：CFR `--forcetopsort`/`--forcetopsortaggress`/`--aexagg`/`--antiobf`（goto/void 数量不变）；Procyon 0.6.0（只产出 `ProcyonInvokeDynamicHelper_N` 辅助类，无目标方法）；JD-Core 1.3.0-RC-1（`ClassCastException: PrimitiveLocalVariable cannot be cast to ObjectLocalVariable`，无输出）；Vineflower 1.12.0 单类（`parsing failure!`）；CFR 6 个单类超时中 4 个已产出并合入（`RestoredClass0262/2064/2180`、`mcyuvitsf`），`PgrsGnhduo`、`wozrbir` 无输出。
- 可行的下一步（尚未实现）：
  1. 对 482 个 Vineflower 有体但编译失败的方法做系统性修复（未声明 `varNN` 局部变量推断/声明、`(boolean)(int)` 等伪转换、`String`→`Object[]`、参数名替换残留）。
  2. 为 CFR `** GOTO` / `void varN_N;` 输出写结构化后处理器（工作量大）。
  3. 对关键方法手工重写并逐个 verify（不得编造行为）。
- 截至第 21 轮：stub 5,651 → 2,463（累计 -3,188）；第 16–21 轮分别恢复 28、16、14、102、94、0。

## 5. 目录地图

已追踪（git，135 个文件）：根目录 `AGENTS.md`、`PLAN.md`、`STATUS.md`、`README.md`、`HANDOFF.md`、`.gitignore`；`docs/`（`deobfuscation.md`、`evidence-index.md`、`DEFINITION-OF-DONE.md`、`parity-matrix.md` 等 22 个）；`reports/`（6 个，主报告 `reports/D01-deobfuscation.md` §1–§64）；`tools/deobf/*.py`（`restore_scan.py`、`restore_apply.py`、`restore_clinit.py`、`restore_repair.py`、`restore_revert.py`、`restore_chunk_cfr.py`、`restore_chunk_decompile.py`、`restore_chunk_missing.py`、`verify_restored.py`、`rd_manifest.py`、`build_old_to_current.py` 等）；`prompts/`、`parity/`、`scripts/check.ps1`、`.github/`。

忽略但关键（本地 `work/`、`src/`、`build/`、`reference/`、`evidence/`；**不要整目录拷走**）：
- `src/main/java/zeroday/`（3,977 java，67 MB）：当前最好源码。
- `build/zeroday-src/`：`build.ps1`、`BUILD.md`、`classpath.txt`、`src/main/java/zeroday/`（同步副本）、`build/zeroday-restored.jar`。
- `work/deobf/remap/vine_partial4/zeroday`（2,228 个 Vineflower 反编译类，79 MB）。
- `work/deobf/cfr_stub_out/zeroday`（1,283 个 CFR 反编译类，58 MB；含 4 个 CFR 超时类输出）。
- `work/deobf/remap/ZeroDay-currentnames2.jar`（57 MB，重映射到当前符号名的原 JAR，CFR/Vineflower 直接对它/子集反编译）；同目录 `*_map.tsv`、`stub-only.jar` 等。
- `work/deobf/old_to_current_maps.json`、`work/deobf/rd/`（3.2 GB / 113k 文件，含各轮 verify/build 日志、manifest、checkpoint 副本；只挑文件，勿整拷）、`work/deobf/d01-rd-before-stub-restore1..11/`（各轮检查点）、`work/deobf/restore_tryN` 及各轮报告 json。
- `work/B03/`（8.7 GB，含参考启动环境/依赖，非 D01 当前轨道；不要打进交付包）、`work/deps-mc/`（38.6 MB，40 个依赖 jar）、`work/tools/`（反编译器 jar）、`work/deliverables/d01-src-current.zip`。
- 根目录 `ZeroDay.jar`（57 MB，参考构建产物，忽略）、`ZeroDay.json`。

关键日志/清单（都在 `work/deobf/rd/`，小而重要）：`manifest-final19-name0.txt`（当前清单）、`final21_verify.txt`（当前最终 verify）、`final21_build.log`（当前最终 build）、`placeholder_classes.txt`（17 个占位类）；报告 json：`work/deobf/restore_try14..21_report.json`、`work/deobf/cfr_chunks.log`。

## 6. 文档/证据约定

- 报告 `reports/D01-deobfuscation.md` 每轮追加 `## N. 日期：标题` + `### N.1 … N.5`（最后一节 `### N.5 Git 提交摘要` 先用 `待填` 占位，提交后用真实 hash 替换并做 record commit）。当前到 §64。
- `docs/deobfuscation.md` 每轮追加 `## M. 日期：标题`（当前到 §31）；`docs/evidence-index.md` 追加 `EV-D01-0NN` 表格行（当前 `EV-D01-079`），类型 `[OBS]/[BIN]/[DOC]/[SPEC]/[TEST]`，写清证明/不能证明；`STATUS.md` 在 `## 当前阻塞` 前插入 `### 第 N 轮（日期）：…`；`tools/README.md` 末尾追加本轮摘要。
- 所有数字必须来自实际命令输出；未运行/未验证必须写“未验证/未运行”。

## 7. 交付包内容（本 HANDOFF 同目录）

- `HANDOFF.md`（本文件）、`SHA256SUMS.txt`（包内所有文件 SHA-256）。
- `repo/`：git 追踪文件快照（HEAD，含本 HANDOFF 与最新文档/工具）；`repo-history.bundle`：完整 git 历史（`git clone repo-history.bundle` 或 `git fetch` 可恢复分支/提交）。
- `src/d01-src-current.zip`：3,977 java 源文件（`src/main/java/zeroday/*.java`）+ `manifest-final19-name0.txt` + `verify_restored.txt`；同目录附 `manifest-final19-name0.txt`、`final21_verify.txt`、`placeholder_classes.txt`。
- `artifacts/decompiled/vine_partial4.zip`、`artifacts/decompiled/cfr_stub_out.zip`：两套反编译输出（恢复流水线的 remroot）。
- `artifacts/remap/`: `ZeroDay-currentnames2.jar` + `old_to_current_maps.json` + `field_map.tsv`/`method_map.tsv`/`type_map.tsv`。
- `artifacts/deps-mc/`：依赖 jar（40 个）；`artifacts/tool-jars/`：cfr / vineflower / procyon / jd-cli / asm；`artifacts/template/`：`launch-template-g.txt`、`classpath.txt`；`artifacts/build/`：`build.ps1`、`BUILD.md`。
- `artifacts/reports/`: `restore_try14..21_report.json`、`cfr_chunks.log`；`artifacts/logs/`: `manifest-final15..19-name0.txt`、`final17..21_verify.txt`、`final17..21_build.log`。
- 不包含（体积过大且非必需/属其他轨道）：`work/deobf/rd/` 全量（3.2 GB）、`work/B03/`（8.7 GB）、`work/deobf/restore_tryN` 各 trial 树、`build/zeroday-src/build/classes`、根目录 `ZeroDay.jar` 原参考构建（如需重新 remap 才用；已有 `ZeroDay-currentnames2.jar` 可直接反编译）。

### 接手恢复步骤（新机器）

1. 解压本包；`git clone repo-history.bundle openzeroday`（或直接使用 `repo/` 目录初始化 git），`git checkout main`。
2. 设 Python/JDK 路径（见 §2）；把 `work/deps-mc` 拷到 `<newroot>/work/deps-mc`，并对 `work/B03/launch-template-g.txt` 与 `build/zeroday-src/classpath.txt` 做路径前缀替换。
3. 解压 `src/d01-src-current.zip` 得 `src/main/java/zeroday/`（3,977 java），或直接解压到临时目录对照；把 `artifacts/decompiled/*.zip` 解压为 `work/deobf/remap/vine_partial4/zeroday` 与 `work/deobf/cfr_stub_out/zeroday`，`artifacts/remap/ZeroDay-currentnames2.jar` 放 `work/deobf/remap/`，`artifacts/tool-jars/*` 放 `work/tools/`。
4. 运行 §3 的 `verify_restored.py`（应 rc0 / 0 errors / 3,977 files）与 `rd_manifest.py`（应得聚合 `03d63f7e…35dd`）；再运行 `scripts\check.ps1`。
5. 从 `STATUS.md` 第 19–21 轮与 §4 继续；不要重做已提交的批次，不要把忽略目录加入 git。

## 8. 关键风险/提醒

- D01 未完成：任何“完成/全部还原”的表述都不属实，如实写 `IN_PROGRESS`/`BLOCKED`。
- 交付包内含原参考构建（`ZeroDay.jar` 不在包内，但 `ZeroDay-currentnames2.jar` 是原 JAR 的重命名版本，`vine_partial4`/`cfr_stub_out` 为反编译产物）——**仅限授权范围内本地使用，禁止推送到公开仓库**；不要运行/加载原始 JAR 或 JNIC native。
- 任何对源码的新恢复都必须走 verify（rc0）+ build + manifest + 文档/证据登记；不能通过放宽 `verify_restored.py` 或删除测试来变绿。
