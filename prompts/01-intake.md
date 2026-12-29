# B01 — 取证与基线

本文件可直接作为提示词。开始前把 `{{REFERENCE_PATH}}` 替换为用户提供的本地构建路径；如果是目录，列出其中内容。

前置：用户已提供被破解后的 ZeroDay 构建产物。

本批不做：不反编译、不实现功能、不开始 B02。

## 任务

1. 读 `AGENTS.md`、`PLAN.md`、`STATUS.md`、`docs/EVIDENCE.md`、`docs/DEFINITION-OF-DONE.md`，并检查 `git status --short` 与 `git log -1`。把 B01 从 `BLOCKED` 改为 `IN_PROGRESS`，只改状态，不提前写完成。
2. 确认参考构建路径存在。不要因为路径是占位符就从网上随便下载同名文件。
3. 固定参考对象：
   - 保留原始文件/目录不动。需要操作时用 `reference/` 或 `work/` 下的副本；这些目录已被忽略。
   - 递归记录文件数与大小；逐文件或对最终发行物计算 SHA-256。复制 `docs/templates/reference-manifest.md` 为 `docs/reference-manifest.md` 并填入实际信息。
   - 记录：用户提供的路径、获取来源说明、文件名、版本/构建号（能从文件得到就写证据；不能就写未知）、原始目标 OS/架构、压缩包/安装器/目录类型。
   - 确认这些原始文件没有被 git 跟踪；绝不要 `git add -f`。
4. 做初步身份识别：
   - 文件类型、可执行格式与架构（PE/ELF/Mach-O、x86/x64/ARM 等）、安装器/压缩包类型、运行时线索。
   - 版本信息、产品名、签名者/证书（若可见）、内嵌或伴随的文档/许可证、更新或官网 URL。
   - 给出最可能的语言/框架/壳（Electron、CEF、.NET、Java、Qt、Unity、Flutter、原生等）及置信度；不要把猜测写成事实。
5. 做隔离基线：
   - 仅在隔离虚拟机/沙箱中安装和运行，先快照，尽量断网或隔离网络。若没有隔离环境，不要直接在宿主机运行未知构建；写明阻塞并继续可做的静态信息。
   - 记录依赖安装、启动步骤、报错、首次界面、主界面、可到达的主要入口、窗口尺寸/DPI/语言/主题、启动耗时、显示的文字和版本。
   - 遇到登录、激活、付费或联网校验：截图并记录，**不要绕过**。有合法测试账号才继续；否则把后续可观察性列为未知。
   - 保存截图/录屏/日志到 `evidence/`，用 `EV-B01-###` 编号；不要提交原件。
6. 写未知项：能否启动、缺哪些依赖、是否能离线、哪些入口需要账号/网络、是否存在多个构建/补丁。列出 B02/B03 要解决的实验。
7. 产出：
   - `docs/reference-manifest.md`
   - `docs/intake.md`（身份、来源、证据摘要、已知与未知）
   - `docs/baseline.md`（可复现的启动/观察步骤、环境、截图清单、阻塞）
   - `docs/evidence-index.md`（从模板建立，登记真实证据）
   - `reports/B01-intake.md`
   - 更新 `STATUS.md`
8. 运行仓库自检 `./scripts/check.ps1`（Windows 上若被执行策略拦截，用 `powershell -NoProfile -ExecutionPolicy Bypass -File ./scripts/check.ps1`）并运行 `git diff --check`，检查 `git status --short` 只包含本批预期文档。提交信息示例：`B01: inventory reference build and baseline`。推送到 `origin` 当前分支。失败就记录原始错误，不写已推送。
9. 只有参考对象已固定且基线尝试（成功或具体阻塞）已记录，才能把 B01 标 `DONE`。若构建缺失/损坏导致无法完成，则标 `BLOCKED`，写明需要用户提供什么。

最后汇报：参考哈希与版本、目标栈判断、是否成功隔离启动、证据数量、阻塞、报告路径、提交哈希、B02 入口条件。
