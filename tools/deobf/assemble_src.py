"""Assemble the current best restored source tree into src/main/java/zeroday.

Input : work/buildcheck2/src (zNN/zeroday/*.java + VfCompat.java)  [ignored]
Output: src/main/java/zeroday/*.java                                [ignored]

The output is a local-only, decompiler-derived working tree. It is NOT original
source and, per AGENTS.md section 3, must not be committed to the public repo.
"""
from __future__ import annotations

import hashlib
import json
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "work" / "buildcheck2" / "src"
OUT = ROOT / "src" / "main" / "java" / "zeroday"
MANIFEST = ROOT / "work" / "deobf" / "src-manifest.json"


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    files = sorted(SRC.rglob("*.java"))
    if not files:
        print("no java files under", SRC)
        return 1

    by_name: dict[str, Path] = {}
    for p in files:
        rel = p.relative_to(SRC)
        if rel.parts[0].startswith("z") and rel.parts[-1] == p.name and len(rel.parts) == 3:
            name = p.name
        elif len(rel.parts) == 1:
            name = p.name
        else:
            print("unexpected layout:", rel)
            return 1
        if name in by_name:
            print("duplicate class file name:", name, by_name[name], p)
            return 1
        by_name[name] = p

    if OUT.exists():
        for child in OUT.iterdir():
            if child.is_file():
                child.unlink()
            else:
                shutil.rmtree(child)
    OUT.mkdir(parents=True, exist_ok=True)

    total_bytes = 0
    total_lines = 0
    agg = hashlib.sha256()
    for name in sorted(by_name):
        src = by_name[name]
        dst = OUT / name
        shutil.copyfile(src, dst)
        data = dst.read_bytes()
        total_bytes += len(data)
        total_lines += data.count(b"\n")
        agg.update(name.encode("utf-8"))
        agg.update(b"\0")
        agg.update(hashlib.sha256(data).hexdigest().encode("ascii"))
        agg.update(b"\n")

    manifest = {
        "generated_by": "tools/deobf/assemble_src.py",
        "input": "work/buildcheck2/src (ignored)",
        "output": "src/main/java/zeroday (ignored)",
        "files": len(by_name),
        "bytes": total_bytes,
        "lines": total_lines,
        "aggregate_sha256": agg.hexdigest(),
        "note": "decompiler-derived, still does not compile; see reports/D01-deobfuscation.md",
    }
    MANIFEST.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(manifest, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
