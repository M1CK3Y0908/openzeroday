"""D01 rename/decrypt baseline manifest tool.

Computes a deterministic manifest of src/main/java/zeroday/*.java:
  name<TAB>size<TAB>sha256(file) per line sorted by name, plus aggregate
  SHA-256 over "name\\0sha256(file)\\n" (UTF-8, LF), matching the D01 convention.

Usage:
  python tools/deobf/rd_manifest.py --src src/main/java/zeroday --out work/deobf/manifest.txt
"""
from __future__ import annotations

import argparse
import hashlib
from pathlib import Path


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", default="src/main/java/zeroday")
    ap.add_argument("--out", default="work/deobf/rd/manifest.txt")
    ap.add_argument("--style", choices=["name0", "name_size"], default="name0",
                    help="name0: name\\0sha (aggregate convention); name_size: name<TAB>size<TAB>sha")
    args = ap.parse_args()
    src = Path(args.src)
    files = sorted(src.glob("*.java"), key=lambda p: p.name)
    agg_lines = []
    out_lines = []
    total = 0
    for p in files:
        data = p.read_bytes()
        total += len(data)
        h = hashlib.sha256(data).hexdigest()
        agg_lines.append(p.name + "\0" + h + "\n")
        out_lines.append(f"{p.name}\t{len(data)}\t{h}" if args.style == "name_size" else f"{p.name}\t{h}")
    agg = hashlib.sha256("".join(agg_lines).encode("utf-8")).hexdigest()
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text("\n".join(out_lines) + "\n", encoding="utf-8")
    print(f"files={len(files)} bytes={total} aggregate_sha256={agg} manifest={out.as_posix()}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
