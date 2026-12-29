# parity/ — 等价性测试基座（B03）

- 日期：2026-12-30
- 状态：**B03 BLOCKED**：没有隔离环境，参比黄金未采集，15 条 P0 用例全部 `BLOCKED`。
- 这里没有实现正式客户端功能（B04 起才有）。

## 文件

| 文件 | 用途 |
| --- | --- |
| `cases/p0-cases.json` | 15 条 P0 用例定义（字段按 `docs/PARITY-TEMPLATE.md` 的精神：id/feature/内容/环境/夹具/期望/实现结果/状态/证据/备注） |
| `run_parity.py` | harness：`list`、`run --target reference|candidate`、`compare`、`selftest` |
| `selftest/*.json` | **合成** fixture（非参考黄金），用于比较器自检/负向对照 |
| `results/B03-selftest.json` | 比较器自检结果（PASS，但只针对合成数据） |
| `results/B03-reference-blocked.json` | `run --target reference` 的实际输出：BLOCKED，退出码 2 |
| `results/B03-candidate-blocked.json` | `run --target candidate` 的实际输出：BLOCKED，退出码 2 |

## 用法

```powershell
# 列出 P0
python parity\run_parity.py list --priority P0

# 或统一入口
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-parity.ps1 -List -P0

# 比较器自检（合成数据）
python parity\run_parity.py selftest --out parity\results\B03-selftest.json

# 负向对照（合成数据）
python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-equal.json    # exit 0
python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-tampered.json # exit 1

# 目标运行（B03 中应 BLOCKED，exit 2）
python parity\run_parity.py run --target reference --out parity\results\B03-reference-blocked.json
python parity\run_parity.py run --target candidate --out parity\results\B03-candidate-blocked.json
```

退出码：`0` 通过/列表成功；`1` 比较 FAIL；`2` BLOCKED；`3` 用法错误。

## 安全闸门

`run --target reference` 只有在环境变量 `OPENZERODAY_ISOLATED_VM=1` 且操作者确认已在可快照的隔离 VM 中时才越过第一道闸门；当前 B03 的 reference capture driver 尚未实现/验证，所以即使设置了该变量仍是 `BLOCKED`。**不要在宿主机运行参考构建**（`AGENTS.md` §3、`docs/baseline.md`）。`candidate` 目标在 B04 之前没有实现，同样 `BLOCKED`。

## 限制（诚实声明）

- 没有参考黄金；`cases/*.json` 里的 `expected` 为 `null`，没有凭 B02 推断填写。
- 没有实际截图比较；阈值待参考基线后按 `docs/test-strategy.md` 固化。
- `compare` 当前只比较 JSON 结构化观察；截图像素差异比较待黄金后实现（需 Pillow/等工具）。
- `selftest`/合成负向对照只能证明比较器会报 FAIL，不证明任何参考功能。
