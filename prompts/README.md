# 批次提示词索引

每个批次一份独立提示词。**一份提示词 = 一个 AI 会话的一项任务包。** 不要一次把多批任务塞给同一个上下文。

| 顺序 | 提示词 | 前置 | 批次报告 | 核心退出门槛 |
| --- | --- | --- | --- | --- |
| B01 | [01-intake.md](01-intake.md) | 用户已提供参考构建 | `reports/B01-intake.md` | 参考对象被哈希固定；隔离环境基线尝试有记录 |
| B02 | [02-static-recon.md](02-static-recon.md) | B01 `DONE` | `reports/B02-static-recon.md` | 顶层模块、功能、协议、格式、依赖均有清单 |
| B03 | [03-parity-harness.md](03-parity-harness.md) | B02 `DONE` | `reports/B03-parity-harness.md` | 黄金用例稳定、负向对照会失败、P0 全有用例 |
| B04 | [04-core-runtime.md](04-core-runtime.md) | B03 `DONE` | `reports/B04-core-runtime.md` | 可一键构建启动；壳层通过差分；无占位功能 |
| B05 | [05-p0-slices.md](05-p0-slices.md) | B04 `DONE` | `reports/B05-p0-slices.md` | P0 全条 `PASS` |
| B06 | [06-integrations.md](06-integrations.md) | B05 `DONE` | `reports/B06-integrations.md` | 每个网络/外部调用有处置和测试；无意外外联 |
| B07 | [07-remaining-features.md](07-remaining-features.md) | B06 `DONE` | `reports/B07-remaining-features.md` | 所有剩余目录条目有 `PASS` 或经确认的范围决定 |
| B08 | [08-hardening.md](08-hardening.md) | B07 `DONE` | `reports/B08-hardening.md` | 兼容、性能、安全、全量回归达标 |
| B09 | [09-release.md](09-release.md) | B08 `DONE` | `reports/B09-release.md` | 最终清单全部通过；干净环境可复现 |
| D01 续做 | [D01-rename-decrypt.md](D01-rename-decrypt.md) | D01 `IN_PROGRESS`；0-error 还原树与字节码证据已就绪 | `reports/D01-deobfuscation.md`（追加） | 静态字符串物化与标识符重命名两级门通过；D01 父批次仍按真实剩余项标 `IN_PROGRESS` |

## 使用步骤

1. 从 `STATUS.md` 找到第一个非 `DONE` 的批次，确认前置已完成。
2. 新开一个 AI 代理会话，工作目录设为仓库根目录。
3. 把对应提示词整份粘贴。B01 要把 `{{REFERENCE_PATH}}` 替换为真实本地路径。
4. 代理完成后，**先检查再继续**：看报告、`STATUS.md`、`git log -1 --stat`，并确认**测试确实运行过**。
5. 没有通过门槛就不要进入下一批；让同一代理修复，或把失败信息带进下一次会话。
6. 全部批次或在需要人工决策时，停止并汇报。

D01 是用户改向后持续的轨道，不按 B01–B09 顺序推进。`D01-rename-decrypt.md` 是 D01 的一个有界续做任务包：只处理字符串解密与标识符重命名，不把整个 D01 标成 `DONE`，也不改变 B03/B04–B09 的状态。

## 每批结束的检查清单

- `STATUS.md` 已更新，状态是允许的四种之一；`DONE` 有对应报告和通过门槛。
- `git log -1 --stat` 有该批提交，提交信息以 `Bxx:` 开头。
- 报告包含实际执行过的命令和结果；失败/未运行项被明确写出。
- 新证据有 `EV-...` 编号并在 `docs/evidence-index.md` 登记；新功能/用例有 `F-...` / `T-...` 编号。
- `git ls-files` 中没有原始构建、安装包、密钥、未授权资源或大段反编译输出。
- 没有把 `UNTESTED`/`FAIL` 行写成 `PASS`；没有删除失败测试来“变绿”。

## 中断后续做

- 重新打开同一仓库的新会话，粘贴当前批次提示词，并加一句：
  > 先读取 `STATUS.md`、最近一份 `reports/` 和现有工作区，判断上一轮停在哪里；不要重做已完成的步骤，只补未完成项。
- 如果上下文丢失或换代理，可直接用 [MASTER-PROMPT.md](MASTER-PROMPT.md)。
- 若提交未推送成功，先解决推送问题；不要在未推送的状态下把批次标成 `DONE`。

## 使用提醒

- 这些提示词要求代理执行真实的逆向、开发、测试和 git 操作。**没有参考构建时 B01 无法执行，不要把占位符或计划文档当成还原源码。**
- 不能保证“原厂每一行源码都回来”。提示词把目标定义为可观察行为等价、可复现构建、可追踪证据；这是能从构建产物可靠交付、也能客观验收的版本。
- 原始构建与取证材料不要提交到公开仓库；项目边界和合规要求以 `AGENTS.md` 为准。
