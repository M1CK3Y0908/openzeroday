#!/usr/bin/env python3
"""Decompile chunk jars (from split_jar.py) with Vineflower, bounded memory.

Vineflower 1.10.1 needs JDK 17 (class file 55).  For this obfuscated build the
classes/members are marked synthetic, so `--remove-synthetic=false
--remove-bridge=false` is required; with the defaults almost every class comes
out as an empty stub.  Each chunk runs in its own JVM (`-Xmx2g`) so a runaway
class cannot take the whole run down.

Usage:
  python tools/deobf/decompile_chunks.py ^
      --chunks work/deobf/chunks --out work/deobf/vine_chunks ^
      --vineflower work/tools/vineflower-1.10.1.jar ^
      --java "C:/Program Files/Java/jdk-17/bin/java.exe" --workers 3
"""
from __future__ import annotations

import argparse
import json
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


def is_done(chunk, outroot):
    d = outroot / chunk["id"]
    if not d.is_dir():
        return False
    files = list(d.rglob("*.java"))
    return (len(files) >= chunk["count"] - 5
            and sum(f.stat().st_size for f in files) > chunk["count"] * 800)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--chunks", default="work/deobf/chunks")
    ap.add_argument("--out", default="work/deobf/vine_chunks")
    ap.add_argument("--vineflower", default="work/tools/vineflower-1.10.1.jar")
    ap.add_argument("--java", default=r"C:\Program Files\Java\jdk-17\bin\java.exe")
    ap.add_argument("--xmx", default="2g")
    ap.add_argument("--workers", type=int, default=3)
    ap.add_argument("--threads", type=int, default=3)
    ap.add_argument("--timeout", type=int, default=2400)
    ap.add_argument("--only", default=None, help="comma separated chunk ids")
    args = ap.parse_args()

    chunks_dir = Path(args.chunks)
    outroot = Path(args.out)
    outroot.mkdir(parents=True, exist_ok=True)
    chunks = json.loads((chunks_dir / "chunks.json").read_text(encoding="utf-8"))
    if args.only:
        wanted = set(args.only.split(","))
        chunks = [c for c in chunks if c["id"] in wanted]
    results = []

    def run(c):
        cid = c["id"]
        if is_done(c, outroot):
            return {"id": cid, "skipped": True}
        t0 = time.time()
        log = outroot / (cid + ".log")
        dest = outroot / cid
        cmd = [args.java, "-Xmx" + args.xmx, "-jar", args.vineflower,
               "--log-level=warn", "--skip-extra-files=true",
               "--remove-synthetic=false", "--remove-bridge=false",
               "--use-method-parameters=false", "--use-lvt-names=false",
               "--thread-count=" + str(args.threads),
               str(chunks_dir / (cid + ".jar")), str(dest)]
        rc = None
        err = None
        try:
            with open(log, "wb") as f:
                rc = subprocess.run(cmd, stdout=f, stderr=subprocess.STDOUT,
                                    timeout=args.timeout).returncode
        except subprocess.TimeoutExpired:
            err = "timeout"
        n = sum(1 for _ in dest.rglob("*.java")) if dest.is_dir() else 0
        r = {"id": cid, "exit": rc, "seconds": round(time.time() - t0, 1),
             "java": n, "count": c["count"]}
        if err:
            r["error"] = err
        return r

    with ThreadPoolExecutor(max_workers=args.workers) as ex:
        for res in ex.map(run, chunks):
            results.append(res)
            print(json.dumps(res), flush=True)
            (outroot.parent / "chunk-results.json").write_text(
                json.dumps(results, indent=2), encoding="utf-8")
    print("ALL DONE", flush=True)


if __name__ == "__main__":
    main()
