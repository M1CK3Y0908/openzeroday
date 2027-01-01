#!/usr/bin/env python3
"""Self-tests for the independent D01 string decryptor (rd_decrypt*).

Run from the repository root:

    python tools/deobf/rd_decrypt_selftest.py

Covers:
  * DES known-answer vectors (FIPS 46-3 and JDK javax.crypto CBC/PKCS#5 vectors)
  * PKCS#5 padding round-trips and failure cases
  * custom c(byte[]) decoder boundaries (non-standard MUTF-8 variant)
  * live checks against the original class files (Main, FX0k7, wozrbir) when
    work/B02/ZeroDay.jar is available; negative control with a wrong seed
  * layer-2 clinit sites of FX0k7, compared with the locally stored oracle

All expected plaintext values live under ignored work/ (this file contains no
original class strings).
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import rd_decrypt_des as des  # noqa: E402
from rd_decrypt_codec import c_decode, c_encode, iso8859_1_bytes  # noqa: E402

FAILS: list[str] = []
CHECKS = 0


def check(name: str, cond: bool, detail: str = "") -> None:
    global CHECKS
    CHECKS += 1
    if cond:
        print("PASS", name)
    else:
        print("FAIL", name, detail)
        FAILS.append(name)


# ---------------------------------------------------------------------------
# DES vectors
# ---------------------------------------------------------------------------

def test_des() -> None:
    # FIPS 46-3 known answer: key 133457799BBCDFF1, pt 0123456789ABCDEF
    got = des.encrypt_block(bytes.fromhex("133457799BBCDFF1"),
                            bytes.fromhex("0123456789ABCDEF")).hex().upper()
    check("des.fips_vector", got == "85E813540F0AB405", got)
    check("des.fips_decrypt",
          des.decrypt_block(bytes.fromhex("133457799BBCDFF1"),
                            bytes.fromhex("85E813540F0AB405")).hex().upper()
          == "0123456789ABCDEF")
    # Zero key / zero plaintext (classic DES known answer)
    check("des.zero_vector",
          des.encrypt_block(bytes(8), bytes(8)).hex().upper() == "8CA64DE9C1B123A7")
    # JDK javax.crypto DES/CBC/PKCS5Padding outputs (fixed vectors).
    java_vectors = [
        ("133457799BBCDFF1", "0000000000000000", "68656c6c6f20776f726c64",
         "c0da77a5402e1e0b55c3c9cc8ed4421f"),
        ("0f1e2d3c4b5a6978", "fedcba9876543210", "00",
         "3f2c9aa7b13524d7"),
        ("ffffffffffffffff", "0000000000000000",
         "000102030405060708090a0b0c0d0e0f",
         "0e325e113dfcba0770874dd666fdd0be736a59c7d269ea16"),
        ("133457799BBCDFF1", "0000000000000000", "48656c6c6f2c20576f726c6421",
         "20ae8742d6c06b9c59100f568167fb5a"),
    ]
    for i, (k, iv, pt, ct) in enumerate(java_vectors):
        kb, ivb, ptb = bytes.fromhex(k), bytes.fromhex(iv), bytes.fromhex(pt)
        got = des.cbc_encrypt(kb, ivb, ptb).hex()
        check("des.java_cbc_enc_%d" % i, got == ct, got)
        back = des.cbc_decrypt(kb, ivb, bytes.fromhex(ct))
        check("des.java_cbc_dec_%d" % i, back == ptb, back.hex())

    # Round-trips over all padding positions.
    key = bytes.fromhex("133457799BBCDFF1")
    iv = bytes.fromhex("1122334455667788")
    for n in (0, 1, 7, 8, 9, 15, 16, 17, 31, 64, 100):
        pt = bytes((i * 37 + 11) & 0xFF for i in range(n))
        ct = des.cbc_encrypt(key, iv, pt)
        check("pkcs5.roundtrip_len_%d" % n,
              des.cbc_decrypt(key, iv, ct) == pt and len(ct) % 8 == 0)
    # empty plaintext encrypts to exactly one block of 0x08 padding
    ct = des.cbc_encrypt(key, iv, b"")
    pt = des.cbc_decrypt(key, iv, ct)
    check("pkcs5.empty_block", len(ct) == 8 and pt == b"")

    # padding / length failures
    ct = des.cbc_encrypt(key, iv, b"hello world")
    bad = bytearray(ct)
    bad[-1] ^= 1
    try:
        des.cbc_decrypt(key, iv, bytes(bad))
        check("pkcs5.corrupt_padding_rejected", False)
    except ValueError:
        check("pkcs5.corrupt_padding_rejected", True)
    try:
        des.cbc_decrypt(key, iv, ct[:-1])
        check("pkcs5.non_block_length_rejected", False)
    except ValueError:
        check("pkcs5.non_block_length_rejected", True)
    try:
        des.cbc_decrypt(key, iv, b"")
        check("pkcs5.empty_ciphertext_rejected", False)
    except ValueError:
        check("pkcs5.empty_ciphertext_rejected", True)
    try:
        des.cbc_decrypt(key, iv, ct, check_padding=True)  # sanity: valid
        check("pkcs5.valid_sanity", True)
    except ValueError:
        check("pkcs5.valid_sanity", False)


# ---------------------------------------------------------------------------
# c(byte[]) / custom codec
# ---------------------------------------------------------------------------

def test_codec() -> None:
    cases = [
        (b"abc", "abc"),
        (b"\x00\x7f", "\x00\x7f"),
        (b"\x80", "\x80"),
        (b"\xbf", "\xbf"),
        (b"\xc0\x80", "\x00"),
        (b"\xc2\xa9", "\u00a9"),
        (b"\xdf\xbf", "\u07ff"),
        (b"\xe0\xa0\x80", "\u0800"),
        (b"\xe2\x82\xac", "\u20ac"),
        (b"\xef\xbf\xbf", "\uffff"),
        (b"\x41\xc2\xa9\x42", "A\u00a9B"),
        (b"\xe2", ""),
        # truncated 3-byte lead: only the lead is skipped, 0x82 is then a
        # one-byte char because it is below 0xC0
        (b"\xe2\x82", "\x82"),
        (b"\xe2\x82\x41", "\u2081"),
        (b"\xf0\x9f\x98\x80", "\u07d8\x80"),  # c() is a 1/2/3-byte custom codec
    ]
    for i, (raw, expected) in enumerate(cases):
        try:
            got = c_decode(raw)
            check("codec.case_%d" % i, got == expected, repr(got))
        except Exception as exc:
            check("codec.case_%d" % i, False, "%s: %s" % (type(exc).__name__, exc))
    # A two-byte lead at the last byte throws in the original (AIOOBE on baload).
    try:
        c_decode(b"\xc2")
        check("codec.truncated_2byte_raises", False)
    except IndexError:
        check("codec.truncated_2byte_raises", True)
    # canonical encode -> decode round-trips (UTF-16 code units, incl. surrogates)
    samples = ["", "hello", "\x00\x01\x7f", "\x80\xbf", "\u00a9\u07ff",
               "\u0800\u20ac\uffff", "中文测试", "\ud83d\ude00"]
    for i, s in enumerate(samples):
        raw = c_encode(s)
        check("codec.roundtrip_%d" % i, c_decode(raw) == s)
    # ISO-8859-1 helper
    check("codec.iso8859_1", iso8859_1_bytes("".join(chr(x) for x in range(256)))
          == bytes(range(256)))
    try:
        iso8859_1_bytes("\u0100")
        check("codec.iso8859_1_rejects_high_char", False)
    except ValueError:
        check("codec.iso8859_1_rejects_high_char", True)


# ---------------------------------------------------------------------------
# Live class-file checks
# ---------------------------------------------------------------------------

def test_live() -> None:
    jar = Path("work/B02/ZeroDay.jar")
    if not jar.exists():
        print("SKIP live checks (work/B02/ZeroDay.jar not found)")
        return
    import rd_decrypt as R
    from rd_decrypt_classfile import ClassFile

    positives = [
        ("net/minecraft/client/main/Main", 63234015710910, 45),
        ("zeroday/FX0k7", 67560687428822, 27),
        ("zeroday/wozrbir", 106997181565633, 142),
    ]
    for cn, seed, n in positives:
        data, _ = R.read_class_bytes(str(jar), cn, None)
        res = R.extract_layer1(ClassFile(data), seed)
        check("live.%s" % cn, res["status"] == "VALID" and res["n"] == n
              and res["n_ok"] == n and res["count_ok"] is True,
              "%s n=%s ok=%s exp=%s" % (res["status"], res.get("n"),
                                        res.get("n_ok"), res.get("expected_count")))
    # Negative controls: wrong seeds must fail (padding oracle cannot accept).
    for cn, bad_seed in [("zeroday/FX0k7", 111573675045799),
                         ("zeroday/FX0k7", 96310457480815),
                         # +2 flips a real key bit (a +1 delta only flips a
                         # DES parity bit, which the cipher ignores)
                         ("net/minecraft/client/main/Main", 63234015710912)]:
        data, _ = R.read_class_bytes(str(jar), cn, None)
        res = R.extract_layer1(ClassFile(data), bad_seed)
        check("live.negative.%s.%s" % (cn, bad_seed), res["status"] != "VALID",
              res["status"])

    # FX0k7 layer-2 clinit sites compared with the locally saved oracle.
    oracle = Path("work/deobf/rd/decrypt/FX0k7_seed_67560687428822.json")
    if oracle.exists():
        o = json.loads(oracle.read_text(encoding="utf-8"))
        data, _ = R.read_class_bytes(str(jar), "zeroday/FX0k7", None)
        res = R.extract_layer1(ClassFile(data), 67560687428822)
        got = [(s["kind"], s["pc"], s["idx"], s["key"], s["slot"], s["ok"],
                s.get("text")) for s in res.get("clinit_sites", [])]
        exp = [(s["kind"], s["pc"], s["idx"], s["key"], s["slot"], s["ok"],
                s.get("text")) for s in o.get("clinit_sites", [])]
        check("live.fx0k7.clinit_sites", got == exp and len(exp) == 2,
              repr(got))
        check("live.fx0k7.j_equals_oracle", res["j"] == o["j"])
    else:
        print("SKIP fx0k7 oracle comparison (oracle json not found)")

    # helper constants recovered from bytecode / trace
    data, _ = R.read_class_bytes(str(jar), "zeroday/FX0k7", None)
    cf = ClassFile(data)
    hp = R.helper_params(cf)
    check("live.fx0k7.helper_params",
          hp is not None and hp["mask"] == 32767 and hp["xor_const"] == 25814)
    check("live.fx0k7.slot_formula",
          R.slot_for(25668, 2136215106702311572, 32767, 25814) == 6
          and R.slot_for(4394, 7823885311767868926, 32767, 25814) == 2)

    # Local-seed clinit template: no static seed field; seed is kept on the
    # operand stack and xor'ed into a local slot (ldc2_w; lxor; lstore_N).
    data, _ = R.read_class_bytes(str(jar), "zeroday/AbjwjI", None)
    res = R.extract_layer1(ClassFile(data), 119002657311844)
    check("live.abjwji.local_seed_valid",
          res["status"] == "VALID" and res["n"] == 3 and res["n_ok"] == 3
          and res.get("seed_field") is None
          and res.get("key_xor") == 125161269033939,
          "%s n=%s ok=%s field=%s kx=%s" % (res["status"], res.get("n"),
                                            res.get("n_ok"), res.get("seed_field"),
                                            res.get("key_xor")))
    res_bad = R.extract_layer1(ClassFile(data), 119002657311846)
    check("live.abjwji.local_seed_negative", res_bad["status"] != "VALID",
          res_bad["status"])

    # The same local template can store via `lstore <operand>` and immediately
    # derive another local key (bwJHl4hC4: lstore 9 / lload 9 / xor / lstore 11).
    data, _ = R.read_class_bytes(str(jar), "zeroday/bwJHl4hC4", None)
    res = R.extract_layer1(ClassFile(data), 82292108424021)
    check("live.bwjh.local_seed_operand_valid",
          res["status"] == "VALID" and res["n"] == 4 and res["n_ok"] == 4
          and res.get("seed_field") is None
          and res.get("key_xor") == 87796820764756,
          "%s n=%s ok=%s field=%s kx=%s" % (res["status"], res.get("n"),
                                            res.get("n_ok"), res.get("seed_field"),
                                            res.get("key_xor")))
    res_bad = R.extract_layer1(ClassFile(data), 82292108424023)
    check("live.bwjh.local_seed_operand_negative", res_bad["status"] != "VALID",
          res_bad["status"])


def main() -> int:
    test_des()
    test_codec()
    test_live()
    print("checks=%d failed=%d" % (CHECKS, len(FAILS)))
    if FAILS:
        print("FAILED:", ", ".join(FAILS))
        return 1
    print("ALL PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
