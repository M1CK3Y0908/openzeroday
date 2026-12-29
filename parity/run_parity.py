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
        if os.environ.get(ISOLATION_CONFIRM_ENV) != "1":
            reason = (
                "BLOCKED: no confirmed isolated VM/sandbox.  See docs/baseline.md; "
                "do not run the reference client on the host.  Only set "
                f"{ISOLATION_CONFIRM_ENV}=1 inside a snapshot-able isolated VM."
            )
        else:
            reason = (
                "BLOCKED: isolated environment flag is set but the B03 reference "
                "capture driver is not implemented/validated (see docs/test-strategy.md "
                "and docs/baseline.md).  No golden was captured."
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
