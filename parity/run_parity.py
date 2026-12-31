#!/usr/bin/env python3
"""OpenZeroDay parity harness (B03).

The harness never pretends a test passed.  In B03 no isolated VM exists, so
`run --target reference` and `run --target candidate` must report BLOCKED and
exit with code 2.  The comparator can be exercised with synthetic fixtures
(`parity/selftest/*.json`) to show that a tampered observation is detected as
FAIL (exit 1).

Exit codes: 0 = pass / list ok; 1 = compare FAIL; 2 = BLOCKED; 3 = usage error.
"""

from __future__ import annotations

import argparse
import copy
import json
import os
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CASES_PATH = ROOT / "parity" / "cases" / "p0-cases.json"
EXIT_OK = 0
EXIT_FAIL = 1
EXIT_BLOCKED = 2
EXIT_USAGE = 3

# The reference client is an unknown, obfuscated build.  Running it is only
# allowed in a snapshot-able isolated VM/sandbox (AGENTS.md section 3).  The
# operator must explicitly confirm that state for this process.
ISOLATION_CONFIRM_ENV = "OPENZERODAY_ISOLATED_VM"


def load_cases():
    data = json.loads(CASES_PATH.read_text(encoding="utf-8-sig"))
    return data["cases"]


def select_cases(cases, wanted):
    if not wanted:
        return cases
    by_id = {c["id"]: c for c in cases}
    missing = [w for w in wanted if w not in by_id]
    if missing:
        raise SystemExit(f"unknown case id(s): {', '.join(missing)}")
    return [by_id[w] for w in wanted]


def compare_value(expected, actual, abs_tolerance=0.0):
    """Return a list of differences; [] means equal within tolerance.

    Strict typing is intentional: booleans are not treated as integers.
    """
    diffs = []
    if isinstance(expected, bool) or isinstance(actual, bool):
        if expected is not actual:
            diffs.append(f"bool mismatch: expected {expected!r}, got {actual!r}")
        return diffs
    if isinstance(expected, (int, float)) and isinstance(actual, (int, float)):
        if abs(float(expected) - float(actual)) > abs_tolerance:
            diffs.append(
                f"number mismatch: expected {expected!r}, got {actual!r} "
                f"(abs tolerance {abs_tolerance})"
            )
        return diffs
    if isinstance(expected, dict) and isinstance(actual, dict):
        for key in expected:
            if key not in actual:
                diffs.append(f"missing key: {key!r}")
            else:
                for d in compare_value(expected[key], actual[key], abs_tolerance):
                    diffs.append(f"{key}.{d}")
        for key in actual:
            if key not in expected:
                diffs.append(f"unexpected key: {key!r}")
        return diffs
    if isinstance(expected, list) and isinstance(actual, list):
        if len(expected) != len(actual):
            diffs.append(f"list length: expected {len(expected)}, got {len(actual)}")
        for i, (e, a) in enumerate(zip(expected, actual)):
            for d in compare_value(e, a, abs_tolerance):
                diffs.append(f"[{i}].{d}")
        return diffs
    if type(expected) is not type(actual):
        diffs.append(
            f"type mismatch: expected {type(expected).__name__}, "
            f"got {type(actual).__name__}"
        )
        return diffs
    if expected != actual:
        diffs.append(f"value mismatch: expected {expected!r}, got {actual!r}")
    return diffs


def case_summary(cases):
    return {
        "total": len(cases),
        "by_status": {
            s: sum(1 for c in cases if c.get("status") == s)
            for s in sorted({c.get("status") for c in cases})
        },
        "by_priority": {
            p: sum(1 for c in cases if c.get("priority") == p)
            for p in sorted({c.get("priority") for c in cases})
        },
        "by_kind": {
            k: sum(1 for c in cases if c.get("kind") == k)
            for k in sorted({c.get("kind") for c in cases})
        },
        "feature_ids": sorted({c["feature_id"] for c in cases}),
    }


def cmd_list(args):
    cases = select_cases(load_cases(), args.case)
    if args.priority:
        cases = [c for c in cases if c.get("priority") == args.priority]
    if args.json:
        print(json.dumps({"summary": case_summary(cases), "cases": cases},
                         ensure_ascii=False, indent=2))
    else:
        for c in cases:
            print(f"{c['id']}  {c['feature_id']}  {c['priority']}  "
                  f"{c['kind']:10s} {c['status']:8s} {c['title']}")
        print()
        print(json.dumps(case_summary(cases), ensure_ascii=False, sort_keys=True))
    return EXIT_OK


def cmd_run(args):
    cases = select_cases(load_cases(), args.case)
    if args.priority:
        cases = [c for c in cases if c.get("priority") == args.priority]

    if args.target == "reference":
        # The user explicitly authorized dynamic debugging with PCL2 on
        # 2026-12-30.  The reference capture path is the separately documented
        # host-snapshot driver (parity/reference_driver.py); it never claims to
        # be an isolated VM.  Pass --template/--game-dir to invoke it.
        if args.template and args.game_dir:
            template = Path(args.template).resolve()
            game_dir = Path(args.game_dir).resolve()
            if not template.is_file():
                print(f"template not found: {template}", file=sys.stderr)
                return EXIT_USAGE
            if args.out:
                driver_out = Path(args.driver_out or str(Path(args.out).with_suffix(".driver.json"))).resolve()
            else:
                driver_out = Path(args.driver_out or str(
                    ROOT / "parity" / "results" / "B03-reference-driver-last.json")).resolve()
            driver_out.parent.mkdir(parents=True, exist_ok=True)
            cmd = [sys.executable, str(ROOT / "parity" / "reference_driver.py"), "probe",
                   "--template", str(template), "--game-dir", str(game_dir),
                   "--out", str(driver_out)]
            if args.copy_from:
                cmd += ["--copy-from", args.copy_from]
            if args.world_flow:
                cmd += ["--world-flow"]
            if args.timeout:
                cmd += ["--timeout", str(args.timeout)]
            print("running reference driver: " + " ".join(cmd), file=sys.stderr)
            proc = subprocess.run(cmd)
            driver = {}
            if driver_out.exists():
                driver = json.loads(driver_out.read_text(encoding="utf-8-sig"))
            dres = str(driver.get("result", "BLOCKED"))
            if proc.returncode == 0 and dres == "OBSERVED":
                overall, exit_code = "OBSERVED", EXIT_OK
                reason = "reference driver capture OBSERVED (not PASS; golden assertion separate)"
            elif proc.returncode in (0, 2) and dres in ("PARTIAL", "UNEXPECTED", "BLOCKED"):
                overall, exit_code = "BLOCKED", EXIT_BLOCKED
                reason = f"reference driver did not observe cleanly: result={dres} exit={proc.returncode}"
            else:
                overall, exit_code = "FAIL", EXIT_FAIL
                reason = f"reference driver failed: result={dres} exit={proc.returncode}"
            results = [{
                "id": c["id"], "feature_id": c["feature_id"], "status": "UNTESTED",
                "reason": "driver capture only; see golden/case mapping",
                "expected_captured": False, "implementation_result": None,
            } for c in cases]
            payload = {
                "result": overall, "exit_code": exit_code, "target": "reference",
                "mode": "reference-driver-capture (user-authorized host snapshot; NOT isolated VM)",
                "started_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                "summary": case_summary(cases),
                "driver_result": driver_out.as_posix(),
                "driver": {k: driver.get(k) for k in ("result", "window_title", "title_appeared_seconds",
                                                        "startup_log_ms", "main_menu_reached", "error")},
                "blockers": [] if overall == "OBSERVED" else [reason],
                "results": results,
            }
            out = json.dumps(payload, ensure_ascii=False, indent=2)
            if args.out:
                Path(args.out).parent.mkdir(parents=True, exist_ok=True)
                Path(args.out).write_text(out + "\n", encoding="utf-8")
                print(f"wrote {args.out}")
            else:
                print(out)
            print(reason, file=sys.stderr)
            return exit_code

        if os.environ.get(ISOLATION_CONFIRM_ENV) != "1":
            reason = (
                "BLOCKED: reference capture needs either (a) --template and --game-dir for "
                "the user-authorized host-snapshot driver (parity/reference_driver.py; user "
                "authorized PCL2 dynamic debugging 2026-12-30), or (b) an isolated VM with "
                f"{ISOLATION_CONFIRM_ENV}=1. No golden was captured."
            )
        else:
            reason = (
                "BLOCKED: isolated environment flag set, but run --target reference was not "
                "given --template/--game-dir. Use the explicit reference_driver.py probe path."
            )
    elif args.target == "candidate":
        reason = (
            "BLOCKED: candidate implementation does not exist yet (B04 has not "
            "started); no observation can be compared."
        )
    else:
        print(f"unknown target: {args.target}", file=sys.stderr)
        return EXIT_USAGE

    results = []
    for c in cases:
        results.append({
            "id": c["id"],
            "feature_id": c["feature_id"],
            "status": "BLOCKED",
            "reason": reason,
            "expected_captured": False,
            "implementation_result": None,
        })

    payload = {
        "result": "BLOCKED",
        "exit_code": EXIT_BLOCKED,
        "target": args.target,
        "started_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "summary": case_summary(cases),
        "blockers": [reason],
        "results": results,
    }
    out = json.dumps(payload, ensure_ascii=False, indent=2)
    if args.out:
        Path(args.out).parent.mkdir(parents=True, exist_ok=True)
        Path(args.out).write_text(out + "\n", encoding="utf-8")
        print(f"wrote {args.out}")
    else:
        print(out)
    print(reason, file=sys.stderr)
    return EXIT_BLOCKED


def cmd_compare(args):
    expected = json.loads(Path(args.expected).read_text(encoding="utf-8-sig"))
    actual = json.loads(Path(args.actual).read_text(encoding="utf-8-sig"))
    diffs = compare_value(expected, actual, args.abs_tolerance)
    if diffs:
        print(json.dumps({"result": "FAIL", "diffs": diffs}, ensure_ascii=False,
                         indent=2))
        return EXIT_FAIL
    print(json.dumps({"result": "PASS"}, ensure_ascii=False))
    return EXIT_OK


def cmd_selftest(args):
    """Built-in synthetic check, not a reference client golden."""
    golden = {
        "window": {"title": "synthetic", "width": 1280, "height": 720},
        "values": [1, 2, 3],
        "ok": True,
    }
    equal = copy.deepcopy(golden)
    tampered = copy.deepcopy(golden)
    tampered["window"]["title"] = "tampered"
    missing = copy.deepcopy(golden)
    del missing["values"]
    result = {
        "note": "synthetic fixtures only; NOT a reference-client golden",
        "equal_passes": compare_value(golden, equal) == [],
        "tampered_fails": compare_value(golden, tampered) != [],
        "missing_key_fails": compare_value(golden, missing) != [],
        "tolerance_accepts": compare_value(100, 101, 2.0) == [],
        "tolerance_rejects": compare_value(100, 105, 2.0) != [],
    }
    result["result"] = (
        "PASS" if all(v for k, v in result.items()
                      if k.endswith(("_passes", "_fails", "_accepts", "_rejects", "_key_fails")))
        else "FAIL"
    )
    print(json.dumps(result, ensure_ascii=False, indent=2))
    if args.out:
        Path(args.out).parent.mkdir(parents=True, exist_ok=True)
        Path(args.out).write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n",
                                  encoding="utf-8")
    return EXIT_OK if result["result"] == "PASS" else EXIT_FAIL


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("list", help="list P0 cases and summary")
    p.add_argument("--case", action="append", default=[])
    p.add_argument("--priority", default=None)
    p.add_argument("--json", action="store_true")
    p.set_defaults(func=cmd_list)

    p = sub.add_parser("run", help="run a target (reference or candidate)")
    p.add_argument("--target", required=True, choices=["reference", "candidate"])
    p.add_argument("--case", action="append", default=[])
    p.add_argument("--priority", default=None)
    p.add_argument("--out", default=None)
    # reference-driver capture options (user-authorized host snapshot, not isolated VM)
    p.add_argument("--template", default=None, help="credential-free launch template (work/B03/launch-template.txt)")
    p.add_argument("--game-dir", default=None, help="snapshot copy used as --gameDir")
    p.add_argument("--copy-from", default=None, help="optional snapshot source directory to copy into --game-dir")
    p.add_argument("--world-flow", action="store_true", help="run the driver's world-flow interaction")
    p.add_argument("--timeout", type=float, default=None, help="driver window-title timeout seconds")
    p.add_argument("--driver-out", default=None, help="where the driver writes its result JSON")
    p.set_defaults(func=cmd_run)

    p = sub.add_parser("compare", help="compare expected and actual JSON observations")
    p.add_argument("--expected", required=True)
    p.add_argument("--actual", required=True)
    p.add_argument("--abs-tolerance", type=float, default=0.0)
    p.set_defaults(func=cmd_compare)

    p = sub.add_parser("selftest", help="built-in synthetic comparator self-test")
    p.add_argument("--out", default=None)
    p.set_defaults(func=cmd_selftest)

    args = parser.parse_args()
    sys.exit(args.func(args))


if __name__ == "__main__":
    main()
