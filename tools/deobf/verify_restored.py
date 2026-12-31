"""Compile-check the restored source tree in src/main/java/zeroday.

Builds a javac @argfile from work/B03/launch-template.txt classpath, replacing
the reference ZeroDay.jar with work/B02/ZeroDay_unsynth.jar (ACC_SYNTHETIC
cleared) and adding the ZeroDevelop SDK, then compiles every .java under
src/main/java.  Writes the full compiler output to work/buildcheck3/javac.log.

This is a verification helper only; it does not fix anything.
"""
from __future__ import annotations

import argparse
import collections
import re
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--javac", default=r"C:\Program Files\Eclipse Adoptium\jdk-8.0.502.7-hotspot\bin\javac.exe")
    ap.add_argument("--src", default=str(ROOT / "src" / "main" / "java"))
    ap.add_argument("--out", default=str(ROOT / "work" / "buildcheck3"))
    ap.add_argument("--template", default=str(ROOT / "work" / "B03" / "launch-template.txt"))
    ap.add_argument("--unsynth", default=str(ROOT / "work" / "B02" / "ZeroDay_unsynth.jar"))
    ap.add_argument("--sdk", default=str(ROOT / "work" / "B02" / "deps" / "ZeroDevelopSDK-1.3.0.jar"))
    args = ap.parse_args()

    template = Path(args.template).read_text(encoding="utf-8")
    m = re.search(r"-cp\s+(\S+)", template)
    if not m:
        print("no -cp in template")
        return 1
    cp_entries = [e for e in m.group(1).split(";") if e and Path(e).exists()]
    cp_entries = [
        args.unsynth if e.replace("\\", "/").endswith("/ZeroDay.jar") else e
        for e in cp_entries
    ]
    cp_entries += [args.sdk, args.unsynth]
    cp = ";".join(e.replace("\\", "/") for e in cp_entries)
    src = Path(args.src)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    (out / "classes").mkdir(exist_ok=True)
    files = sorted(str(p).replace("\\", "/") for p in src.rglob("*.java"))
    argfile = out / "compile.args"
    argfile.write_text(
        "-encoding UTF-8\n-nowarn\n-Xmaxerrs 100000\n-cp \"" + cp + "\"\n-d \""
        + str(out / "classes").replace("\\", "/") + "\"\n"
        + "\n".join('"' + f + '"' for f in files),
        encoding="utf-8",
    )
    t0 = time.time()
    r = subprocess.run([args.javac, "@" + str(argfile)], capture_output=True, text=True,
                       encoding="utf-8", errors="replace")
    text = r.stdout + "\n" + r.stderr
    (out / "javac.log").write_text(text, encoding="utf-8")
    lines = text.splitlines()
    errs = [l for l in lines if ": error:" in l]
    print("rc", r.returncode, "seconds", round(time.time() - t0, 1), "errors", len(errs), "files", len(files))
    c = collections.Counter(re.sub(r"^.*: error: ", "", l) for l in errs)
    for k, v in c.most_common(15):
        print(v, "|", k[:140])
    return 0


if __name__ == "__main__":
    sys.exit(main())
