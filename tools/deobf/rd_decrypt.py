#!/usr/bin/env python3
"""rd_decrypt -- independent decryptor for the D01 string obfuscation (step 2).

This tool reads the *original* class file statically (no JVM, no original code
is loaded or run), recovers the per-class parameters from the bytecode and
re-implements the two decryption layers:

  layer 1  <clinit> decrypts the embedded big string literal(s) with
           DES/CBC/PKCS5Padding (key = big-endian bytes of seed ^ key_xor,
           zero IV) and the custom ``c(byte[])`` decoder into j[].
  layer 2  b(int,long): slot = index ^ (int)(key & mask) ^ xor_const;
           DES/CBC/PKCS5 (key = big-endian 8 bytes of key, zero IV) on
           j[slot] (as ISO-8859-1 bytes) then c() gives the plaintext.

The DES implementation is pure Python (rd_decrypt_des.py) and was validated
against JDK javax.crypto DES/CBC/PKCS5Padding.

Usage examples
--------------
  python tools/deobf/rd_decrypt.py --inspect --class zeroday/FX0k7
  python tools/deobf/rd_decrypt.py --class net/minecraft/client/main/Main \
      --seed 63234015710910 --check
  python tools/deobf/rd_decrypt.py --class zeroday/FX0k7 --seed <long> --out out.json
  python tools/deobf/rd_decrypt.py --check-order order.tsv --out check.tsv
  python tools/deobf/rd_decrypt.py --class zeroday/FX0k7 --seed <long> \
      --sites sites.tsv

The class may be selected with --jar (default work/B02/ZeroDay.jar) and
--class, or with --classfile.  Seeds are explicit 64-bit signed args; the
tool does NOT compute seeds (seed-eval produces them from the foggy1107 graph).
"""

from __future__ import annotations

import argparse
import collections
import json
import os
import re
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

from rd_decrypt_classfile import ClassFile, member_refs  # noqa: E402
from rd_decrypt_codec import c_decode, iso8859_1_bytes  # noqa: E402
from rd_decrypt_des import cbc_decrypt  # noqa: E402
from rd_decrypt_eval import Trace, trace_method  # noqa: E402

ZERO_IV = b"\x00" * 8
MASK64 = 0xFFFFFFFFFFFFFFFF


def s32(x: int) -> int:
    x &= 0xFFFFFFFF
    return x - 0x100000000 if x & 0x80000000 else x


def parse_seed(text: str) -> int:
    value = int(text.strip(), 0)
    if not (-0x8000000000000000 <= value <= 0x7FFFFFFFFFFFFFFF):
        raise ValueError("seed %r is not a signed 64-bit integer" % text)
    return value


# ---------------------------------------------------------------------------
# class loading
# ---------------------------------------------------------------------------

def read_class_bytes(jar: str | None, class_name: str | None,
                     classfile: str | None) -> tuple[bytes, str]:
    if classfile:
        data = Path(classfile).read_bytes()
        name = class_name or Path(classfile).stem
        return data, name
    if jar is None or class_name is None:
        raise ValueError("need --jar/--class or --classfile")
    entry = class_name.replace(".", "/")
    if entry.endswith(".class"):
        entry = entry[:-6]
    with zipfile.ZipFile(jar) as z:
        try:
            return z.read(entry + ".class"), entry
        except KeyError:
            pass
        # tolerate a bare class name for zeroday/ or Start
        for prefix in ("zeroday/", ""):
            try:
                full = prefix + entry + ".class"
                return z.read(full), full[:-6]
            except KeyError:
                continue
    raise FileNotFoundError("class %r not found in %s" % (class_name, jar))


# ---------------------------------------------------------------------------
# parameter extraction
# ---------------------------------------------------------------------------

def find_clinit(cf: ClassFile):
    ms = cf.find_methods("<clinit>")
    return ms[0] if ms else None


def seed_key_candidates(cf: ClassFile, clinit) -> list[dict]:
    """Find static-long subclasses where <clinit> computes ``field ^ const``.

    The template is::
        getstatic  <own class>.<field>:J
        ldc2_w     <const>
        lxor
    """
    if clinit is None or clinit.code is None:
        return []
    own = cf.class_name(cf.this_class)
    ins = clinit.code.instructions
    out = []
    for k in range(len(ins) - 2):
        i = ins[k]
        if i.mnemonic != "getstatic":
            continue
        try:
            cls, name, desc = cf.member_ref(i.cp_index)
        except Exception:
            continue
        if cls != own or desc != "J":
            continue
        f = cf.find_field(name)
        if f is None or not f.is_static:
            continue
        n1, n2 = ins[k + 1], ins[k + 2]
        if n1.mnemonic != "ldc2_w" or n2.mnemonic != "lxor":
            continue
        e = cf.cp[n1.cp_index]
        if e is None or e.kind != "Long":
            continue
        out.append({"field": name, "key_xor": e.value, "pc": i.pc})
    # A second template keeps the seed only on the operand stack/local slot:
    #   foggy1107.a(A,B,class).a(C) -> seed on stack
    #   ldc2_w K; lxor; lstore_N
    # There is no static seed field to substitute, so mark the candidate as
    # local; trace_clinit then supplies the promise.a(J)J result directly.
    seed_calls = []
    for j in range(len(ins)):
        jn = ins[j]
        if jn.mnemonic not in ("invokeinterface", "invokevirtual", "invokestatic"):
            continue
        try:
            jcls, jname, jdesc = cf.member_ref(jn.cp_index)
        except Exception:
            continue
        if jdesc == "(J)J" and jname == "a" and jcls == "zeroday/promise2462":
            seed_calls.append(jn.pc)
    if seed_calls:
        for k in range(len(ins) - 2):
            i = ins[k]
            if i.mnemonic != "ldc2_w":
                continue
            n1, n2 = ins[k + 1], ins[k + 2]
            if n1.mnemonic != "lxor" or not (n2.mnemonic.startswith("lstore")):
                continue
            if i.pc <= seed_calls[0]:
                continue
            e = cf.cp[i.cp_index]
            if e is None or e.kind != "Long":
                continue
            seed_local = 0
            if "_" in n2.mnemonic:
                seed_local = int(n2.mnemonic.rsplit("_", 1)[-1])
            elif isinstance(n2.operand, int):
                seed_local = n2.operand
            out.append({"field": None, "key_xor": e.value, "pc": i.pc,
                        "seed_local": seed_local})
    return out


def choose_seed_candidate(cands: list[dict], seed_field: str | None) -> dict | None:
    if not cands:
        return None
    if seed_field and seed_field != "?":
        for c in cands:
            if c["field"] == seed_field:
                return c
        return None
    if len(cands) == 1:
        return cands[0]
    # Prefer the field that is also written from a promise.a(J)J call in
    # <clinit> (we cannot see that here, so just prefer the first pattern).
    return cands[0]


def blob_groups(trace: Trace) -> dict:
    """Return receiver-literal -> list of substring spans that look like blobs.

    A blob is a literal whose first substring starts at 0 and whose chunk
    lengths are all positive multiples of 8 bytes (DES block size).
    """
    by_recv: dict[str, list[dict]] = collections.defaultdict(list)
    for s in trace.substring_calls:
        if s.get("recv") is not None:
            by_recv[s["recv"]].append(s)
    blobs = {}
    for recv, calls in by_recv.items():
        spans = [(c["begin"], c["end"]) for c in calls]
        if not spans or spans[0][0] != 0:
            continue
        if any(b is None or e is None for b, e in spans):
            continue
        ok = True
        prev_end = None
        for b, e in spans:
            if e <= b or (e - b) % 8 != 0:
                ok = False
                break
            if prev_end is not None and b != prev_end + 1:
                ok = False
                break
            prev_end = e
        if not ok:
            continue
        if prev_end != len(recv):
            continue
        blobs[recv] = spans
    return blobs


def trace_clinit(cf: ClassFile, seed: int | None, seed_field: str | None = None,
                 max_steps: int = 8_000_000) -> tuple[dict | None, Trace | None, str | None]:
    clinit = find_clinit(cf)
    if clinit is None or clinit.code is None:
        return None, None, "NO_CLINIT"
    cands = seed_key_candidates(cf, clinit)
    cand = choose_seed_candidate(cands, seed_field)
    if cand is None:
        return None, None, "NO_SEED_KEY_PATTERN" + (
            " (candidates=%r)" % [c["field"] for c in cands] if cands else ""
        )
    if cand.get("field"):
        trace = trace_method(cf, clinit, seed_field=cand["field"],
                             seed_value=seed, max_steps=max_steps)
    else:
        trace = trace_method(cf, clinit, seed_field=None, seed_value=seed,
                             max_steps=max_steps, seed_promise_result=True)
    params = dict(cand)
    params["candidates"] = cands
    return params, trace, None


def extract_layer1(cf: ClassFile, seed: int, seed_field: str | None = None) -> dict:
    """Recover the layer-1 chunk list (j[]) and decrypt it for the given seed."""
    params, trace, err = trace_clinit(cf, seed, seed_field)
    result: dict = {
        "class": cf.class_name(cf.this_class),
        "seed": seed,
        "seed_field": None,
        "key_xor": None,
        "key": None,
        "error": err,
        "trace_errors": [],
        "trace_unknown_branches": [],
        "array_sizes": [],
        "literals": [],
        "chunks": [],
        "j": [],
        "chunk_errors": [],
        "expected_count": None,
        "count_ok": None,
        "status": None,
    }
    if err:
        result["status"] = err.split(" ")[0]
        return result
    assert params is not None and trace is not None
    result["seed_field"] = params["field"]
    result["key_xor"] = params["key_xor"]
    key_long = seed ^ params["key_xor"]
    result["key_long"] = key_long
    result["key_hex"] = (key_long & MASK64).to_bytes(8, "big").hex()
    result["trace_errors"] = list(trace.errors)
    result["trace_unknown_branches"] = list(trace.unknown_branches)
    result["array_sizes"] = [
        {"pc": a["pc"], "size": a["size"], "class": a["class"]}
        for a in trace.array_sizes
    ]

    blobs = blob_groups(trace)
    for recv, spans in blobs.items():
        result["literals"].append({
            "length": len(recv),
            "spans": spans,
            "chunk_lengths": [e - b for b, e in spans],
        })

    # Reconstruct chunks in trace execution order.
    raw_chunks: list[tuple[str, int, int]] = []
    for s in trace.substring_calls:
        recv = s.get("recv")
        if recv is not None and recv in blobs:
            raw_chunks.append((recv, s["begin"], s["end"]))

    key_bytes = (key_long & MASK64).to_bytes(8, "big")
    for idx, (recv, b, e) in enumerate(raw_chunks):
        ct = iso8859_1_bytes(recv[b:e])
        chunk = {"index": idx, "begin": b, "end": e, "ct_len": len(ct),
                 "ct_hex": ct.hex()}
        try:
            pt = cbc_decrypt(key_bytes, ZERO_IV, ct)
            chunk["pt_len"] = len(pt)
            chunk["pt_hex"] = pt.hex()
            text = c_decode(pt)
            chunk["text"] = text
            chunk["ok"] = True
            result["j"].append(text)
        except Exception as ex:  # padding / codec error
            chunk["ok"] = False
            chunk["error"] = "%s: %s" % (type(ex).__name__, ex)
            result["chunk_errors"].append("chunk %d: %s" % (idx, chunk["error"]))
            result["j"].append(None)
        result["chunks"].append(chunk)

    string_array_sizes = [a["size"] for a in trace.array_sizes
                          if a["class"] == "java/lang/String" and a["size"] is not None]
    if raw_chunks:
        for sz in string_array_sizes:
            if sz == len(raw_chunks):
                result["expected_count"] = sz
                break
        if result["expected_count"] is None and string_array_sizes:
            result["expected_count"] = string_array_sizes[0]
        result["count_ok"] = (result["expected_count"] == len(raw_chunks))

    if trace.errors:
        result["status"] = "TRACE_ERROR"
    elif not raw_chunks:
        result["status"] = "NO_BLOB"
    elif result["chunk_errors"]:
        result["status"] = "INVALID"
    elif result["count_ok"] is False:
        result["status"] = "COUNT_MISMATCH"
    else:
        result["status"] = "VALID"
    result["n"] = len(raw_chunks)
    result["n_ok"] = sum(1 for c in result["chunks"] if c.get("ok"))

    # Layer-2 sites that <clinit> itself calls: their (int,long) arguments are
    # computed by the trace and are therefore constants once the seed is known.
    try:
        hp = helper_params(cf)
        if hp and hp.get("xor_const") is not None:
            result["helper"] = hp
            autos = []
            own = cf.class_name(cf.this_class)
            for c in trace.calls:
                if (c["cls"] == own and c["desc"] == "(IJ)Ljava/lang/String;"
                        and c["name"] == hp["method"]):
                    a0, a1 = c["args"][0], c["args"][1]
                    if (a0 is not None and a0[0] == "i" and a0[1] is not None
                            and a1 is not None and a1[0] == "l" and a1[1] is not None):
                        r = decrypt_site(result["j"], a0[1], a1[1], hp["mask"],
                                         hp["xor_const"])
                        r["pc"] = c["pc"]
                        r["kind"] = "invokestatic"
                        autos.append(r)
            # invokedynamic string sites: the bootstrap handler receives the
            # (int index, long key) pair as boxed arguments.
            for c in trace.indy_calls:
                if c["desc"] != "(IJ)Ljava/lang/String;":
                    continue
                a0, a1 = c["args"][0], c["args"][1]
                if (a0 is not None and a0[0] == "i" and a0[1] is not None
                        and a1 is not None and a1[0] == "l" and a1[1] is not None):
                    r = decrypt_site(result["j"], a0[1], a1[1], hp["mask"],
                                     hp["xor_const"])
                    r["pc"] = c["pc"]
                    r["kind"] = "invokedynamic"
                    autos.append(r)
            result["clinit_sites"] = autos
    except Exception as ex:  # never let helper analysis hide the layer-1 result
        result["helper_error"] = "%s: %s" % (type(ex).__name__, ex)
    return result


# ---------------------------------------------------------------------------
# layer 2: b(int,long)
# ---------------------------------------------------------------------------

def find_string_helper(cf: ClassFile):
    ms = [m for m in cf.methods if m.descriptor == "(IJ)Ljava/lang/String;" and m.is_static]
    if not ms:
        return None
    for m in ms:
        if m.name in ("b", "a", "c", "d", "e", "f", "g"):
            return m
    return ms[0]


def helper_params(cf: ClassFile) -> dict | None:
    """Recover mask/xor constants of b(int,long) from bytecode.

    Template at the start of the helper::
        iload_0; lload_1; ldc2_w <mask>; land; l2i; ixor;
        <constant arithmetic>; ixor; istore <slot>
    """
    m = find_string_helper(cf)
    if m is None or m.code is None:
        return None
    ins = m.code.instructions
    mask = None
    for k in range(len(ins) - 1):
        if ins[k].mnemonic == "ldc2_w" and ins[k + 1].mnemonic == "land":
            e = cf.cp[ins[k].cp_index]
            if e is not None and e.kind == "Long":
                mask = e.value
                break
    if mask is None:
        return None
    # Evaluate the index expression with idx=0, key=0 -> xor_const.
    t = Trace(cf, m, max_steps=100000)
    t.locals = [None] * max(1, m.code.max_locals)
    t.stack = []
    t.locals[0] = ("i", 0)
    t.locals[1] = ("l", 0)
    pc = 0
    xor_const = None
    for _ in range(100000):
        i = t.ins_by_pc.get(pc)
        if i is None:
            break
        nxt = t._step(i)
        if i.mnemonic.startswith("istore"):
            slot = i.local
            v = t.locals[slot] if slot is not None and slot < len(t.locals) else None
            if v is not None and v[0] == "i":
                xor_const = v[1]
                break
        if nxt is None:
            break
        pc = nxt
    return {
        "method": m.name,
        "descriptor": m.descriptor,
        "mask": mask,
        "xor_const": xor_const,
    }


def slot_for(idx: int, key: int, mask: int, xor_const: int) -> int:
    return s32(idx ^ ((key & mask) & 0xFFFFFFFF) ^ (xor_const & 0xFFFFFFFF))


def decrypt_site(j: list[str | None], idx: int, key: int, mask: int,
                 xor_const: int) -> dict:
    slot = slot_for(idx, key, mask, xor_const)
    out = {"idx": idx, "key": key, "key_hex": (key & MASK64).to_bytes(8, "big").hex(),
           "slot": slot, "ok": False}
    if slot < 0 or slot >= len(j):
        out["error"] = "slot %d out of range 0..%d" % (slot, len(j) - 1)
        return out
    enc = j[slot]
    if enc is None:
        out["error"] = "j[%d] is not available (layer-1 failed)" % slot
        return out
    ct = iso8859_1_bytes(enc)
    out["ct_len"] = len(ct)
    try:
        pt = cbc_decrypt((key & MASK64).to_bytes(8, "big"), ZERO_IV, ct)
        out["text"] = c_decode(pt)
        out["ok"] = True
    except Exception as ex:
        out["error"] = "%s: %s" % (type(ex).__name__, ex)
    return out


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------

def cmd_check(args) -> int:
    data, name = read_class_bytes(args.jar, args.class_name, args.classfile)
    cf = ClassFile(data)
    res = extract_layer1(cf, args.seed, args.seed_field)
    print("%s\t%d\t%s\tchunks=%d\tok=%d\texpected=%s\tfield=%s\tkey_xor=%s" % (
        name, args.seed, res["status"], res.get("n", 0), res.get("n_ok", 0),
        res.get("expected_count"), res.get("seed_field"), res.get("key_xor")))
    if res.get("chunk_errors"):
        print("  first_error:", res["chunk_errors"][0])
    if res.get("trace_errors"):
        print("  trace_error:", res["trace_errors"][0])
    if args.out:
        Path(args.out).write_text(json.dumps(res, ensure_ascii=False, indent=1),
                                  encoding="utf-8")
    return 0 if res["status"] == "VALID" else 1


def cmd_decrypt(args) -> int:
    data, name = read_class_bytes(args.jar, args.class_name, args.classfile)
    cf = ClassFile(data)
    res = extract_layer1(cf, args.seed, args.seed_field)
    print("class %s status=%s field=%s key_xor=%s seed=%d" % (
        name, res["status"], res.get("seed_field"), res.get("key_xor"), args.seed))
    print("n=%s n_ok=%s expected=%s" % (res.get("n"), res.get("n_ok"), res.get("expected_count")))
    if res.get("literals"):
        print("literals:", [(l["length"], l["chunk_lengths"]) for l in res["literals"]])
    for i, text in enumerate(res.get("j") or []):
        print("j[%d] = %r" % (i, text))
    for s in res.get("clinit_sites", []):
        print("clinit_site %s pc=%s idx=%d key=%d slot=%d ok=%s text=%r" % (
            s.get("kind"), s.get("pc"), s["idx"], s["key"], s["slot"],
            s["ok"], s.get("text") if s["ok"] else s.get("error")))
    if args.sites:
        hp = helper_params(cf)
        if hp is None or hp.get("xor_const") is None:
            print("ERROR: could not recover b(int,long) constants", file=sys.stderr)
            return 2
        print("helper:", hp)
        site_results = []
        for ln in Path(args.sites).read_text(encoding="utf-8").splitlines():
            if not ln.strip() or ln.startswith("#"):
                continue
            p = ln.split("\t")
            idx = int(p[0], 0)
            key = parse_seed(p[1]) if p[1].lstrip("-").isdigit() else int(p[1], 0)
            label = p[2] if len(p) > 2 else ""
            r = decrypt_site(res["j"], idx, key, hp["mask"], hp["xor_const"])
            r["label"] = label
            site_results.append(r)
            print("site %s idx=%d key=%d slot=%d ok=%s text=%r%s" % (
                label, idx, key, r["slot"], r["ok"],
                r.get("text"), "" if r["ok"] else " error=" + r.get("error", "")))
        res["sites"] = site_results
        res["helper"] = hp
    if args.out:
        Path(args.out).write_text(json.dumps(res, ensure_ascii=False, indent=1),
                                  encoding="utf-8")
        print("wrote", args.out)
    return 0 if res["status"] == "VALID" else 1


def cmd_inspect(args) -> int:
    data, name = read_class_bytes(args.jar, args.class_name, args.classfile)
    cf = ClassFile(data)
    clinit = find_clinit(cf)
    print("class", name, "major", cf.major, "methods", len(cf.methods))
    if clinit is None:
        print("no <clinit>")
        return 1
    cands = seed_key_candidates(cf, clinit)
    print("seed_key_candidates:", cands)
    params, trace, err = trace_clinit(cf, None, args.seed_field)
    if trace is not None:
        print("trace: steps=%d errors=%r unknown_branches=%r" % (
            len(trace.trace_pcs), trace.errors[:3], trace.unknown_branches[:5]))
        blobs = blob_groups(trace)
        print("blob literals:")
        for recv, spans in blobs.items():
            print("  len=%d chunks=%d lens=%r" % (
                len(recv), len(spans), [e - b for b, e in spans]))
        print("string array sizes:", [a for a in trace.array_sizes
                                      if a["class"] == "java/lang/String"])
        print("substring groups (all):")
        by = collections.defaultdict(list)
        for s in trace.substring_calls:
            if s.get("recv") is not None:
                by[s["recv"]].append((s["begin"], s["end"]))
        for recv, spans in by.items():
            print("  len=%d chunks=%d first=%r" % (len(recv), len(spans), spans[:4]))
    print("helper_params:", helper_params(cf))
    return 0


def cmd_check_order(args) -> int:
    rows = []
    for ln in Path(args.check_order).read_text(encoding="utf-8").splitlines():
        if not ln.strip() or ln.startswith("#"):
            continue
        p = ln.rstrip("\n").split("\t")
        if len(p) < 2:
            continue
        name = p[0].strip()
        seed = None
        # The seed may be the last column (class\t...\tseed) or followed by
        # other columns (e.g. chain_seeds.tsv: class field C1 C2 C3 seed order):
        # take the right-most column that parses as a signed 64-bit integer.
        for col in reversed(p[1:]):
            try:
                seed = parse_seed(col.strip())
                break
            except ValueError:
                continue
        if seed is None:
            continue
        rows.append((name, seed, p))
    if args.limit:
        rows = rows[:args.limit]
    out_lines = []
    counts = collections.Counter()
    cache: dict[str, tuple[ClassFile | None, str | None]] = {}
    for name, seed, p in rows:
        key = name.replace(".", "/")
        if key.endswith(".class"):
            key = key[:-6]
        if key not in cache:
            try:
                data, _ = read_class_bytes(args.jar, key, None)
                cache[key] = (ClassFile(data), None)
            except Exception as ex:
                cache[key] = (None, "%s: %s" % (type(ex).__name__, ex))
        cf, cerr = cache[key]
        if cf is None:
            counts["UNSUPPORTED"] += 1
            out_lines.append("%s\t%d\tUNSUPPORTED\t%s" % (name, seed, cerr))
            continue
        try:
            res = extract_layer1(cf, seed, args.seed_field)
            status = res["status"]
            detail = "chunks=%d ok=%d expected=%s key_xor=%s field=%s" % (
                res.get("n", 0), res.get("n_ok", 0), res.get("expected_count"),
                res.get("key_xor"), res.get("seed_field"))
            if status == "INVALID" and res.get("chunk_errors"):
                detail += " first=" + res["chunk_errors"][0]
            if status not in ("VALID", "INVALID"):
                detail += " err=" + str(res.get("error") or res.get("trace_errors", [])[:1])
        except Exception as ex:
            status = "ERROR"
            detail = "%s: %s" % (type(ex).__name__, ex)
        counts[status] += 1
        out_lines.append("%s\t%d\t%s\t%s" % (name, seed, status, detail))
    summary = "summary\t" + "\t".join("%s=%d" % (k, v) for k, v in sorted(counts.items()))
    out_lines.append(summary)
    text = "\n".join(out_lines) + "\n"
    if args.out:
        Path(args.out).write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)
    return 0


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--jar", default=str(Path("work/B02/ZeroDay.jar")))
    ap.add_argument("--class", dest="class_name")
    ap.add_argument("--classfile")
    ap.add_argument("--seed")
    ap.add_argument("--seed-field")
    ap.add_argument("--sites", help="TSV: index<TAB>key[<TAB>label] for layer-2 sites")
    ap.add_argument("--out")
    ap.add_argument("--inspect", action="store_true")
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--check-order", dest="check_order")
    ap.add_argument("--limit", type=int, default=0)
    args = ap.parse_args(argv)

    if args.check_order:
        return cmd_check_order(args)
    if args.inspect:
        if not (args.class_name or args.classfile):
            ap.error("--inspect needs --class or --classfile")
        return cmd_inspect(args)
    if args.seed is None:
        ap.error("--seed is required for decryption/check")
    args.seed = parse_seed(args.seed)
    if args.check:
        return cmd_check(args)
    if not (args.class_name or args.classfile):
        ap.error("need --class or --classfile")
    return cmd_decrypt(args)


if __name__ == "__main__":
    sys.exit(main())
