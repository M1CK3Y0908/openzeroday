#!/usr/bin/env python3
"""Validate the rd_rename symbol inventory for internal consistency.

Checks (all against the source texts listed in files.tsv):
  * unique keys and uids
  * every declaration nameStart..nameEnd contains the declared simple name
    (constructors: the class simple name; anonymous types have no name token)
  * every reference range contains the referenced identifier token; ctor roles
    CTOR_NEW use the ctor's sourceName, CTOR_THIS/CTOR_SUPER/"new" use keywords
  * sum(refCount) == summary.totalSourceRefs and per-role totals match summary
  * every file appears in files.tsv; no invalid file indexes / ranges
  * no duplicate symbol keys or uids; counts by kind match summary

Returns exit 0 only if there are zero errors. A tampered inventory must fail.
"""
from __future__ import annotations

import argparse
import collections
import json
import sys
from pathlib import Path


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("dir", help="inventory directory (files.tsv, symbols.jsonl, summary.json)")
    ap.add_argument("--src-root", default=None, help="root the files.tsv paths are relative to (default src/main/java)")
    ap.add_argument("--max-errors", type=int, default=50)
    args = ap.parse_args(argv)
    base = Path(args.dir)
    src_root = Path(args.src_root) if args.src_root else Path("src/main/java")

    files: dict[int, str] = {}
    for line in (base / "files.tsv").read_text(encoding="utf-8-sig").splitlines():
        if not line:
            continue
        i, rel, n, lines = line.split("\t")
        i = int(i)
        if i in files:
            print("ERR duplicate file index", i)
            return 2
        files[i] = rel

    errors: list[str] = []

    def err(msg: str) -> None:
        errors.append(msg)

    texts: dict[int, str] = {}
    rel_to_idx = {rel: i for i, rel in files.items()}
    for i, rel in files.items():
        p = src_root / rel
        if not p.exists():
            err(f"missing source file {p}")
            texts[i] = ""
            continue
        # newline="" keeps CR/LF exactly as javac's char offsets see them
        with open(p, encoding="utf-8", newline="") as fh:
            texts[i] = fh.read()

    summary_path = base / "summary.json"
    summary = json.loads(summary_path.read_text(encoding="utf-8-sig")) if summary_path.exists() else {}
    if summary.get("fileCount") is not None and len(files) != summary["fileCount"]:
        err(f"files.tsv has {len(files)} files, summary says {summary['fileCount']}")

    # pass 1: declaration metadata
    meta = {}
    kinds = collections.Counter()
    keys = set()
    uids = set()
    total_refs = 0
    with (base / "symbols.jsonl").open(encoding="utf-8-sig") as fh:
        for ln, line in enumerate(fh, 1):
            try:
                d = json.loads(line)
            except Exception as e:  # noqa: BLE001
                err(f"symbols.jsonl:{ln}: bad JSON: {e}")
                continue
            k = d.get("key")
            u = d.get("uid")
            if k in keys:
                err(f"symbols.jsonl:{ln}: duplicate key {k}")
            keys.add(k)
            if u in uids:
                err(f"symbols.jsonl:{ln}: duplicate uid {u}")
            uids.add(u)
            meta[k] = d
            kinds[d.get("kind")] += 1
            total_refs += len(d.get("refs") or [])
            fi = rel_to_idx.get(d.get("file"))
            if fi is None:
                err(f"symbols.jsonl:{ln}: unknown file {d.get('file')}")
                continue
            text = texts[fi]
            ns, ne = d.get("nameStart", -1), d.get("nameEnd", -1)
            kind = d.get("kind")
            name = d.get("name", "")
            source_name = d.get("sourceName", "")
            if kind == "CONSTRUCTOR":
                expect = source_name
            elif name == "":
                expect = None  # anonymous type: no name token
            else:
                expect = name
            if ns >= 0:
                if not (0 <= ns <= ne <= len(text)):
                    err(f"symbols.jsonl:{ln}: bad decl range {ns}..{ne} for {k}")
                elif expect is not None and text[ns:ne] != expect:
                    err(f"symbols.jsonl:{ln}: decl token mismatch for {k}: {text[ns:ne]!r} != {expect!r}")
            elif expect is not None and kind not in ("CLASS", "INTERFACE", "ENUM", "ANNOTATION_TYPE"):
                err(f"symbols.jsonl:{ln}: missing name position for {k} ({kind})")

    # pass 2: reference token checks
    bad = 0
    refs_by_role = collections.Counter()
    for k, d in meta.items():
        refs = d.get("refs") or []
        if d.get("refCount") != len(refs):
            err(f"{k}: refCount {d.get('refCount')} != len(refs) {len(refs)}")
        seen = set()
        for r in refs:
            fi, s, e, role = r
            refs_by_role[role] += 1
            if fi not in files:
                err(f"{k}: bad ref file index {fi}")
                continue
            text = texts[fi]
            if not (0 <= s < e <= len(text)):
                err(f"{k}: bad ref range [{s},{e}) in {files[fi]}")
                continue
            if (fi, s, e) in seen:
                err(f"{k}: duplicate ref occurrence at {files[fi]}:{s}")
            seen.add((fi, s, e))
            if role in (9, 10):
                expect = "this" if role == 9 else "super"
            elif role == 8:
                expect = "new"
            elif role == 7:
                expect = meta.get(k, {}).get("sourceName", "")
                if d.get("kind") != "CONSTRUCTOR":
                    err(f"{k}: CTOR_NEW ref on non-constructor kind {d.get('kind')}")
            else:
                expect = d.get("name", "")
            have = text[s:e]
            if have != expect:
                bad += 1
                err(f"{k}: ref token mismatch role={role} at {files[fi]}:{s}: {have!r} != {expect!r}")
            if bad > 30:
                break

    if summary:
        if summary.get("symbolCount") not in (None, len(meta)):
            err(f"summary.symbolCount {summary.get('symbolCount')} != {len(meta)}")
        if summary.get("totalSourceRefs") not in (None, total_refs):
            err(f"summary.totalSourceRefs {summary.get('totalSourceRefs')} != {total_refs}")
        sk = summary.get("symbolsByKind") or {}
        for kk in set(sk) | set(kinds):
            if sk.get(kk, 0) != kinds.get(kk, 0):
                err(f"summary.symbolsByKind[{kk}] {sk.get(kk, 0)} != {kinds.get(kk, 0)}")
        role_names = summary.get("roleCodes") or {}
        sr = summary.get("refsByRole") or {}
        for code, cnt in refs_by_role.items():
            nm = role_names.get(str(code), str(code))
            if sr.get(nm, 0) != cnt:
                err(f"summary.refsByRole[{nm}] {sr.get(nm, 0)} != {cnt}")
        cpath = base / "contract_candidates.jsonl"
        if cpath.exists():
            cc = sum(1 for _ in cpath.open(encoding="utf-8"))
            if summary.get("contractCandidateCount") != cc:
                err(f"summary.contractCandidateCount {summary.get('contractCandidateCount')} != {cc}")

    print(f"files={len(files)} symbols={len(meta)} refs={total_refs} errors={len(errors)}")
    if kinds:
        print("kinds:", dict(sorted(kinds.items())))
    if errors:
        for x in errors[: args.max_errors]:
            print("ERR", x)
        if len(errors) > args.max_errors:
            print("... and", len(errors) - args.max_errors, "more")
        return 1
    print("OK: inventory is internally consistent")
    return 0


if __name__ == "__main__":
    sys.exit(main())
