# parity/ — 等价性测试基座（B03）

- 日期：2026-12-30（2026-12-31 更新）
- 状态：**B03 `IN_PROGRESS`**。15 条 P0 用例中 **12 条已有参考黄金、`UNTESTED`**，**3 条仍 `BLOCKED`**；0 条 `PASS`。
- 这里没有实现正式客户端功能（B04 起才有）。
- 用户 2026-12-30 明确授权“可以通过 PCL2 启动游戏进行动态调试”。这是**用户现有宿主环境**上的授权观察，不是隔离 VM；`-Xmx8192m`（PCL 原为 12288m）、dummy 本地身份、快照副本。

## 文件

| 文件 | 用途 |
| --- | --- |
| `cases/p0-cases.json` | 15 条 P0 用例定义；12 条已有 `expected`（`UNTESTED`），3 条 `expected=null`（`BLOCKED`） |
| `run_parity.py` | harness：`list`、`run --target reference\|candidate`、`compare`、`selftest`；`run --target reference --template ... --game-dir ...` 已接入 `reference_driver.py`（EV-B03-029） |
| `reference_driver.py` | **已实现的 reference capture driver**：启动快照、等标题/`Startup took`、截图+OCR、自动点 `Back to title screen`、记录；`--world-flow` 建新世界、RSHIFT 开关、RIGHT 展开 TabGUI |
| `tools/capture_window.ps1` | Win32 `PrintWindow` 抓指定窗口 PNG |
| `tools/window_input.ps1` | PostMessage 客户端坐标 click/key（不是系统级键鼠） |
| `tools/ocr_image.ps1` / `ocr_boxes.ps1` | Windows.Media.Ocr 识别（3x 放大，文字/边界框） |
| `goldens/B03-startup-and-world.json` | 5 条 P0 的参考黄金（来自 3 次 startup/recovery + 3 次 world-flow） |
| `goldens/B03-modules-and-persistence.json` | 4 条 P0 的参考黄金（元数据 / 137 模块 / 配置持久化 / 世界持久化） |
| `goldens/B03-error-and-multiplayer.json` | 2 条错误路径黄金（缺依赖 / 多人不可达） |
| `goldens/B03-module-toggle.json` | F-023-001 模块切换黄金（ClickGUI 搜索 NoFall→点击 NoFall 结果→HUD NoFall 开关；2027-01-01 纠正目标） |
| `results/B03-reference-driver-runs.json` | 6 次 driver 运行的机器可读摘要（EV-B03-018） |
| `selftest/*.json` | **合成** fixture（非参考黄金），用于比较器自检/负向对照 |
| `results/B03-selftest.json` | 比较器自检结果（PASS，只针对合成数据） |
| `results/B03-reference-blocked.json`、`B03-candidate-blocked.json` | 旧 `run` 的 BLOCKED 输出（历史） |

## 用法

```powershell
# 列出 P0（查看 12 UNTESTED / 3 BLOCKED）
python parity\run_parity.py list --priority P0

# 或统一入口
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-parity.ps1 -List -P0

# 比较器自检（合成数据）
python parity\run_parity.py selftest --out parity\results\B03-selftest.json
python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-equal.json    # exit 0
python parity\run_parity.py compare --expected parity\selftest\expected.json --actual parity\selftest\actual-tampered.json # exit 1

# reference 捕获（需本地未入库模板；用户授权的 host-snapshot driver，不是隔离 VM）
python parity\run_parity.py run --target reference --template work\B03\launch-template.txt `
  --game-dir work\B03\wired1\game --copy-from D:\Minecraft\.minecraft\versions\ZeroDay `
  --timeout 90 --out parity\results\B03-reference-driver-wired.json
# candidate 仍未实现 → BLOCKED，exit 2
python parity\run_parity.py run --target candidate --out parity\results\B03-candidate-blocked.json
```

### 参考 driver（实际已运行）

需要本地、未入库的 `work\B03\launch-template.txt`（PCL2 启动参数的脱敏模板：`__USER__`/`__UUID__`/`__TOKEN__`/`__GAMEDIR__` 占位符；也是 `evidence/B03-launch-template.txt`）：

```powershell
# startup/recovery 3 次（示例 run 1）；每次用新 copy
python parity\reference_driver.py probe --template work\B03\launch-template.txt ^
  --game-dir work\B03\driver1\game --copy-from work\B03\runs\r9\game --out work\B03\driver1\result.json

# world-flow（空存档快照）：SINGLE PLAYER -> Create New World -> 进入 -> RSHIFT -> RIGHT
python parity\reference_driver.py probe --template work\B03\launch-template.txt ^
  --game-dir work\B03\driver-world1\game --copy-from D:\Minecraft\.minecraft\versions\ZeroDay ^
  --world-flow --out work\B03\driver-world1\result.json
```

实际结果：3 次 startup/recovery + 3 次 world-flow 均 `OBSERVED`；`ZeroDay B22.2` 标题 10.08–10.13 s；每次启动后是 `GuiMemoryErrorScreen`，自动点 `Back to title screen` 后到主菜单；world-flow 三次从空存档新建 `New World` 并进入，RSHIFT 两次开/关 `Search ZeroDay` 界面，RIGHT 展开 TabGUI（后两次确认）。

退出码：`0` 通过/列表成功；`1` 比较 FAIL；`2` BLOCKED；`3` 用法错误。

## 安全闸门

`run --target reference --template ... --game-dir ...` 调用用户授权的 host-snapshot driver（2026-12-30 用户明确授权 PCL2 动态调试；不是隔离 VM，也不自称隔离）；不传 `--template/--game-dir` 时：需 `OPENZERODAY_ISOLATED_VM=1` 否则 BLOCKED。**不要在没有用户明确授权时运行参考构建**（`AGENTS.md` §3、`docs/baseline.md`）。`candidate` 目标在 B04 之前没有实现，同样 `BLOCKED`。

## 限制（诚实声明）

- 12 条 `expected` 来自实际参考数据（EV-B03-018 的 5 条 + EV-B03-009/014 的 4 条 + EV-B03-020/021 的 2 条 + EV-B03-024 的 1 条），仍为 `UNTESTED`（未实现、未 PASS）。另 3 条 `expected=null` -> `BLOCKED`。
- 启动固定出现 `GuiMemoryErrorScreen`（NPE `iekfwgtfyplv.D48aWJBX9cM:1217`），恢复点击是黄金的一部分；这是已观察行为，根因未定。
- Windows OCR 有误读（B22.2→822.2 等），OCR 只作辅助；判定需截图/人工复核。菜单背景动画导致截图哈希逐次变化，语义文本+截图才是比较面。
- `compare` 只比较 JSON 结构化观察；截图/OCR 的专用比较还没接。真实黄金负向对照已做：篡改 `B03-module-toggle.json` 的 `hud_top_right_ocr` 得到 `FAIL`（exit 1），见 `results/B03-negative-golden.json`（EV-B03-028）。
- `selftest`/合成负向对照只能证明比较器会报 FAIL，不证明任何参考功能。
- 不是隔离 VM/干净机器；B09 的干净机复现还不成立。
