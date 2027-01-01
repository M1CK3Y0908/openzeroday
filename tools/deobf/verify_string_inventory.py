#!/usr/bin/env python3
"""Cross-check the StringSiteInventory outputs (evidence-grade consistency checks).

Usage (from repo root):
    python tools/deobf/verify_string_inventory.py
    python tools/deobf/verify_string_inventory.py <inventoryDir> <referenceJar> <workJar>

Reads only work/deobf/rd/inventory/*.tsv + counts.json and computes SHA-256 of the
reference jar and work jar (must match). Writes crosschecks.txt next to the outputs.
"""
import collections
import csv
import hashlib
import json
import os
import sys

INV = sys.argv[1] if len(sys.argv) > 1 else os.path.join("work", "deobf", "rd", "inventory")
REF_JAR = sys.argv[2] if len(sys.argv) > 2 else os.path.join("reference", "ZeroDay.jar")
WORK_JAR = sys.argv[3] if len(sys.argv) > 3 else os.path.join("work", "B02", "ZeroDay.jar")

OUT = []


def check(name, cond, detail=""):
    line = ("PASS" if cond else "FAIL") + " | " + name + (" | " + detail if detail else "")
    OUT.append(line)
    print(line)
    return cond


def rows(fname, raw=False):
    path = os.path.join(INV, fname)
    if raw:
        # The *_values/*_head columns can contain quote characters; parse by splitting on TAB
        # (StringSiteInventory escapes TAB/newline/backslash), not with csv's quote logic.
        with open(path, encoding="utf-8") as f:
            lines = f.read().split("\n")
        hdr = lines[0].split("\t")
        out = []
        for line in lines[1:]:
            if not line:
                continue
            parts = line.split("\t")
            out.append(dict(zip(hdr, parts)))
        return out
    with open(path, encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f, delimiter="\t"))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    cs = rows("call_sites.tsv")
    cls = rows("classes.tsv")
    h = rows("helpers.tsv")
    sm = rows("string_methods.tsv")
    bm = rows("bootstrap_methods.tsv")
    fs = rows("foggy_seed_inits.tsv")
    fc = rows("foggy_calls.tsv")
    inl = rows("inline_decrypt_blocks.tsv")
    cm = rows("cipher_methods.tsv")
    st = rows("stub_status.tsv")
    cst = rows("clinit_stub_status.tsv")
    lv = rows("ldc_string_values.tsv", raw=True)
    ld = rows("ldc_strings.tsv", raw=True)
    indy = rows("invokedynamic_all.tsv")
    with open(os.path.join(INV, "counts.json"), encoding="utf-8") as f:
        j = json.load(f)

    fam = collections.Counter(r["family"] for r in cs)

    check("call_sites rows == 75460", len(cs) == 75460, str(len(cs)))
    check("classes rows == 3975", len(cls) == 3975)
    check("family sums == call_sites rows", sum(fam.values()) == len(cs), str(sum(fam.values())))
    check("string_source_sites == 70273", j["string_source_sites.total"] == 70273, str(j["string_source_sites.total"]))
    non_key = ("b_seed_foggy_a", "b_seed_promise_a", "e_unresolved")
    check("string_source_sites == sum(non-key families)",
          sum(v for k, v in fam.items() if k not in non_key) == 70273)

    check("helper decls 1357", len(h) == 1357 and sum(int(r["dofinal_sites"]) for r in h) == 1357)
    check("helper invokestatic rows == 1357", fam["a_helper_invokestatic"] == 1357)
    check("helper invokestatic all bsm_handler",
          all(r["caller_role"] == "bsm_handler" for r in cs if r["family"] == "a_helper_invokestatic"))
    check("helper rows handler_calls_helper all true", all(r["handler_calls_helper"] == "true" for r in h))
    check("helper names sum 1357", sum(j["helpers.name." + k] for k in "abcdefg") == 1357)

    check("indy string sites == 22837", fam["c_indy_string"] == 22837)
    check("indy string classes == 1354", sum(1 for r in cls if int(r["string_indy_sites"]) > 0) == 1354)
    bs = [r for r in bm if r["variant"] == "des_string_bootstrap"]
    check("des bsm rows 1354", len(bs) == 1354)
    check("des bsm site sum 22837", sum(int(r["site_count"]) for r in bs) == 22837)
    check("des bsm string sum 22837", sum(int(r["string_site_count"]) for r in bs) == 22837)
    check("all des bsm handler_calls_helper", all(r["handler_calls_helper"] == "true" for r in bs))
    check("all indy string classes have des bsm",
          {r["class"] for r in bs} == {r["class"] for r in cls if int(r["string_indy_sites"]) > 0})
    check("lambda bsm site sum 373",
          sum(int(r["site_count"]) for r in bm if r["variant"] == "lambda_metafactory") == 373)
    check("all indy rows 23210", len(indy) == 23210 and
          sum(1 for r in indy if r["is_string_return"] == "true") == 22837)
    allc = {r["class"] for r in indy}
    strc = {r["class"] for r in indy if r["is_string_return"] == "true"}
    byclass = {r["class"]: r for r in cls}
    check("indy classes 1382; nonstring-only classes 28 (none has DES helper)",
          len(allc) == 1382 and len(allc - strc) == 28 and
          all(byclass[c]["helper_name"] == "-" for c in allc - strc))

    check("seed expressions 2592", len(fs) == 2592 and fam["b_seed_foggy_a"] == 2592 and
          fam["b_seed_promise_a"] == 2592)
    check("seed both/seed3 resolved all",
          all(r["seed1"] != "null" and r["seed2"] != "null" and r["seed3"] != "null" for r in fs))
    check("seed putstatic 2086 / stack 506",
          sum(1 for r in fs if r["next_kind"] == "putstatic_field") == 2086 and
          sum(1 for r in fs if r["next_kind"] != "putstatic_field") == 506)
    check("seed putstatic fields all J",
          all(r["field_desc"] == "J" for r in fs if r["next_kind"] == "putstatic_field"))
    check("seed clinit 2590 jnic 2",
          sum(1 for r in fs if r["in_clinit"] == "true") == 2590 and
          sum(1 for r in fs if r["in_jnic_clinit"] == "true") == 2)
    check("unpaired promise 3", len([r for r in fc if r["family"] == "unpaired_promise_a"]) == 3 and
          fam["e_unresolved"] == 3)

    check("inline blocks 1956 = 1953 clinit + 2 jnic + 1 aux",
          len(inl) == 1956 and collections.Counter(r["kind"] for r in inl) ==
          {"clinit": 1953, "jnic_clinit": 2, "aux_dofinal": 1})
    check("inline dofinal sum 1956; total dofinal 3313",
          sum(int(r["dofinal_sites"]) for r in inl) == 1956 and
          j["decryption.total_cipher_dofinal_sites"] == 3313)
    check("cipher_methods 3321", len(cm) == 3321, str(len(cm)))
    check("aux byte decoder rows 3312", fam["a_aux_byte_decoder"] == 3312, str(fam["a_aux_byte_decoder"]))

    check("stub helper 1341/16/0", sum(1 for r in h if r["src_status"] == "stub_d01") == 1341 and
          sum(1 for r in h if r["src_status"] == "decompile_failed") == 16 and
          sum(1 for r in h if r["src_status"] == "intact") == 0)
    check("stub indy 22607/230/0",
          sum(int(r["indy_string_sites"]) for r in st if r["helper_src_status"] == "stub_d01") == 22607 and
          sum(int(r["indy_string_sites"]) for r in st if r["helper_src_status"] == "decompile_failed") == 230)
    check("stub helperinv 1341/16",
          sum(int(r["helper_invokestatic_sites"]) for r in st if r["helper_src_status"] == "stub_d01") == 1341 and
          sum(int(r["helper_invokestatic_sites"]) for r in st if r["helper_src_status"] == "decompile_failed") == 16)
    check("clinit stub 1937/16/0",
          collections.Counter(r["clinit_stub_status"] for r in cst) == {"stub_d01": 1937, "decompile_failed": 16})

    check("ldc sites 21875; distinct values 4616",
          len(ld) == 21875 and len(lv) == 4616 and len({r["value_sha256"] for r in ld}) == 4616,
          str((len(ld), len(lv), len({r["value_sha256"] for r in ld}))))
    check("ldc in machinery 18873/3002",
          sum(1 for r in cs if r["family"] == "d_ldc_string" and "in_machinery=true" in r["extra"]) == 18873 and
          sum(1 for r in cs if r["family"] == "d_ldc_string" and "in_machinery=false" in r["extra"]) == 3002)

    if os.path.exists(REF_JAR) and os.path.exists(WORK_JAR):
        check("jar sha matches (reference == work/B02 == counts.json)",
              j["jar_sha256"] == sha256_file(REF_JAR) == sha256_file(WORK_JAR), j["jar_sha256"])
    else:
        check("jar files present for sha check", False, REF_JAR + " / " + WORK_JAR)

    check("pc mismatches 0", j["pc.mismatches"] == 0 and j["pc.checked_methods"] == 39530,
          str(j["pc.checked_methods"]))
    check("class categories sum 3975", sum(j["class_category"].values()) == 3975)
    check("string_methods 5294; des 1357; byte dec 1959",
          len(sm) == 5294 and sum(1 for r in sm if r["is_des_helper"] == "true") == 1357 and
          sum(1 for r in sm if r["is_byte_decoder"] == "true") == 1959)
    check("expected family counts", dict(fam) == {
        "c_indy_string": 22837, "d_ldc_string": 21875, "d_concat": 7093, "d_string_op": 5664,
        "d_app_derived": 5175, "a_aux_byte_decoder": 3312, "b_seed_foggy_a": 2592,
        "b_seed_promise_a": 2592, "d_lib_derived": 2489, "a_helper_invokestatic": 1357,
        "d_external_input": 471, "e_unresolved": 3}, str(dict(fam)))

    fails = sum(1 for x in OUT if x.startswith("FAIL"))
    with open(os.path.join(INV, "crosschecks.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(OUT) + "\n")
    print("written", os.path.join(INV, "crosschecks.txt"), "checks:", len(OUT), "failures:", fails)
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
