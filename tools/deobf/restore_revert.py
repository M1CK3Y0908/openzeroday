"""Compile-check a restored tree and revert only the failing methods.

Unlike the earlier whole-file rollback loop, this maps each javac error line
to the innermost method body and restores just that method's stub body from
the stub tree, keeping the other restored methods in the same file.
"""
import argparse
import collections
import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from restore_scan import scan


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("tree")
    ap.add_argument("srcdir")
    ap.add_argument("build")
    ap.add_argument("--javac", required=True)
    ap.add_argument("--template", default="work/B03/launch-template-g.txt")
    ap.add_argument("--rounds", type=int, default=30)
    args = ap.parse_args()
    py = sys.executable
    tree = Path(args.tree)
    srcdir = Path(args.srcdir)
    verify = str(Path(__file__).with_name("verify_restored.py"))
    for rnd in range(1, args.rounds + 1):
        out = "%s%d" % (args.build, rnd)
        subprocess.run([py, verify, "--javac", args.javac, "--src", str(tree),
                        "--out", out, "--template", args.template],
                       capture_output=True, text=True)
        log = Path(out) / "javac.log"
        text_log = log.read_text(encoding="utf-8", errors="replace") if log.exists() else ""
        per = collections.defaultdict(list)
        total = 0
        for ln in text_log.splitlines():
            m = re.match(r"^(.*?\.java):(\d+): error: (.*)$", ln)
            if not m:
                continue
            per[Path(m.group(1)).name].append((int(m.group(2)), m.group(3).strip()))
            total += 1
        print("round", rnd, "errors", total, "files", len(per), flush=True)
        if total == 0:
            print("DONE rc0", out, flush=True)
            return
        n_methods = 0
        n_files = 0
        for fname, errs in per.items():
            tp = tree / fname
            sp = srcdir / fname
            if not tp.exists() or not sp.exists():
                continue
            ttext = tp.read_text(encoding="utf-8", errors="ignore")
            stext = sp.read_text(encoding="utf-8", errors="ignore")
            recs = scan(ttext)
            spans = []
            for rec in recs:
                ls = ttext.count("\n", 0, rec["body_start"]) + 1
                le = ttext.count("\n", 0, rec["body_end"]) + 1
                spans.append((ls, le, rec))
            srecs = [x for x in scan(stext) if "D01 stub" in x["body"]]
            hit = {}
            unresolved = False
            for line, _msg in errs:
                best = None
                for ls, le, rec in spans:
                    if ls <= line <= le and (best is None or (le - ls) < (best[1] - best[0])):
                        best = (ls, le, rec)
                if best is None:
                    unresolved = True
                    break
                hit[(best[2]["body_start"], best[2]["body_end"])] = best[2]
            if not unresolved:
                edits = []
                for (bs, be), rec in hit.items():
                    cand = [x for x in srecs if x["name"] == rec["name"]
                            and tuple(x["params"]) == tuple(rec["params"])]
                    if not cand:
                        cand = [x for x in srecs if x["name"] == rec["name"]
                                and x["nparams"] == rec["nparams"]]
                    if len(cand) != 1:
                        unresolved = True
                        break
                    edits.append((bs, be, cand[0]["body"]))
                if not unresolved:
                    for bs, be, sbody in sorted(edits, reverse=True):
                        ttext = ttext[:bs] + sbody + ttext[be:]
                    tp.write_text(ttext, encoding="utf-8", newline="\n")
                    n_methods += len(edits)
                    continue
            tp.write_text(stext, encoding="utf-8", newline="\n")
            n_files += 1
        print("  reverted methods", n_methods, "whole files", n_files, flush=True)
    print("round limit reached", flush=True)


if __name__ == "__main__":
    main()
