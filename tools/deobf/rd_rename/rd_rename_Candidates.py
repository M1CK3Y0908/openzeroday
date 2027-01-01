#!/usr/bin/env python3
"""Turn the inventory into a candidate-action list for full mapping generation.

Output (JSONL) has one record per declared symbol:
  action = KEEP_CONTRACT        hard contract candidate (bucket in contract_candidates.jsonl)
         | KEEP_MEANINGFUL_HINT already-word-like name, not obf/placeholder (heuristic only)
         | RENAME_LIKELY        obfuscated/placeholder name and no hard contract reason
  fields: uid, key, kind, name, ownerBinary/ownerKey, file, line, nameStart, refCount,
          flags (overridesExternal, isNative, hasSerializedName, ...), plus reasons.

This is a decision aid, not a rename decision: the mapping author must still
check evidence (especially strings/reflection after decryption).

Usage: python tools/deobf/rd_rename/rd_rename_Candidates.py work/deobf/rd/rename
"""
from __future__ import annotations

import argparse
import collections
import json
import sys
from pathlib import Path


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("inventory", nargs="?", default="work/deobf/rd/rename")
    ap.add_argument("--out", default=None)
    args = ap.parse_args(argv)
    base = Path(args.inventory)
    out = Path(args.out) if args.out else base / "candidate_actions.jsonl"
    hard = {}
    for line in (base / "contract_candidates.jsonl").open(encoding="utf-8"):
        r = json.loads(line)
        if r.get("bucket") == "KEEP_CONTRACT_CANDIDATE":
            hard[r["key"]] = r.get("reasons", [])
    counts = collections.Counter()
    with (base / "symbols.jsonl").open(encoding="utf-8") as fh, out.open("w", encoding="utf-8", newline="\n") as w:
        for line in fh:
            d = json.loads(line)
            key = d["key"]
            obf = bool(d.get("looksObfuscatedHeuristic"))
            placeholder = bool(d.get("looksPlaceholder"))
            if key in hard:
                action = "KEEP_CONTRACT"
            elif not obf and not placeholder:
                action = "KEEP_MEANINGFUL_HINT"
            else:
                action = "RENAME_LIKELY"
            counts[action] += 1
            rec = {
                "action": action,
                "uid": d["uid"],
                "key": key,
                "kind": d["kind"],
                "name": d["name"],
                "file": d["file"],
                "line": d["line"],
                "nameStart": d["nameStart"],
                "refCount": d["refCount"],
                "ownerKey": d.get("ownerKey", ""),
                "ownerBinary": d.get("ownerBinary", ""),
                "desc": d.get("desc", ""),
                "contractReasons": hard.get(key, []),
                "flags": {
                    k: d.get(k) for k in (
                        "isPublic", "isProtected", "isPrivate", "isStatic", "isFinal",
                        "isNative", "isConstructor", "isMain", "hasOverrideAnnotation",
                        "overridesExternal", "overridesObject", "overridesSource",
                        "overrideCount", "overloadSiblingCount", "isEnumConstant",
                        "hasSerializedName", "serializedNameValue", "hasExpose",
                        "inSerializableClass", "literalNameHitCount", "nameInReflectionArgs",
                        "looksPlaceholder", "shadowsField", "shadowsTypeParam",
                        "hasExternalSupertype", "externalSupertypeCount",
                        "hasDollarInName",
                    ) if k in d
                },
            }
            w.write(json.dumps(rec, ensure_ascii=False, separators=(",", ":")) + "\n")
    print("wrote", out)
    for k, v in counts.most_common():
        print(f"  {k}: {v}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
