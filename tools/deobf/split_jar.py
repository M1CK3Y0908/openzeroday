#!/usr/bin/env python3
"""Split obfuscated classes of a jar into small jars for bounded decompiles.

The full ZeroDay.jar (~60 MB, ~3,975 classes in package `zeroday`) makes
Vineflower grow to several GB and get killed when run as one job.  Splitting
the obfuscated package into chunks lets each chunk run in its own bounded JVM.

Usage:
  python tools/deobf/split_jar.py --jar work/B02/ZeroDay.jar ^
      --prefix zeroday/ --chunk-size 120 --out work/deobf/chunks
"""
from __future__ import annotations

import argparse
import json
import zipfile
from pathlib import Path


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--jar", default="work/B02/ZeroDay.jar")
    ap.add_argument("--prefix", default="zeroday/")
    ap.add_argument("--chunk-size", type=int, default=120)
    ap.add_argument("--out", default="work/deobf/chunks")
    args = ap.parse_args()

    jar = Path(args.jar)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    z = zipfile.ZipFile(jar)
    classes = sorted(n for n in z.namelist()
                     if n.startswith(args.prefix) and n.endswith(".class"))
    meta = []
    for i in range(0, len(classes), args.chunk_size):
        part = classes[i:i + args.chunk_size]
        name = f"z{i // args.chunk_size:02d}"
        dest = out / (name + ".jar")
        with zipfile.ZipFile(dest, "w", zipfile.ZIP_STORED) as w:
            for n in part:
                w.writestr(n, z.read(n))
        meta.append({"id": name, "from": i, "to": i + len(part),
                     "count": len(part), "first": part[0], "last": part[-1]})
    (out / "chunks.json").write_text(json.dumps(meta, indent=2), encoding="utf-8")
    print(f"{len(classes)} {args.prefix} classes -> {len(meta)} chunks in {out}")


if __name__ == "__main__":
    main()
