"""Static validation oracle for D01 class seeds.

Given a class name and a candidate long seed, trace the original <clinit> with
rd_decrypt_eval (constant/symbolic, never executes the class), extract the
encrypted-string chunks and derive the DES key from the seed, decrypt every
chunk with the pure-Python DES implementation, apply the custom c(byte[])
decoder, and report VALID only if every chunk passes PKCS#5 and decode.

Usage:
  python tools/deobf/rd_decrypt_check.py class seed [class seed ...]
  python tools/deobf/rd_decrypt_check.py --tsv seeds.tsv   # class<TAB>field<TAB>seed
"""
from __future__ import annotations
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
from rd_decrypt_classfile import ClassFile
from rd_decrypt_eval import trace_method
from rd_decrypt_des import cbc_decrypt

JAR = ROOT / 'work' / 'B02' / 'ZeroDay.jar'
K1_CACHE = {}


def c_decode(bs: bytes) -> str:
    """Port of the helper c(byte[]) as observed in FX0k7 (custom modified UTF-8)."""
    out = []
    i = 0
    n = len(bs)
    while i < n:
        b = bs[i]
        if b < 0xC0:            # includes continuation bytes 0x80..0xBF: single char
            out.append(chr(b))
            i += 1
        elif b < 0xE0:
            if i + 1 >= n:
                raise ValueError('truncated 2-byte sequence')
            out.append(chr(((b & 0x1F) << 6) | (bs[i + 1] & 0x3F)))
            i += 2
        else:
            if i + 2 >= n:
                raise ValueError('truncated 3-byte sequence')
            out.append(chr(((b & 0x0F) << 12) | ((bs[i + 1] & 0x3F) << 6) | (bs[i + 2] & 0x3F)))
            i += 3
    return ''.join(out)


def classfile(cls: str) -> ClassFile:
    if not cls.endswith('.class'):
        cls = cls + '.class'
    z = zipfile.ZipFile(JAR)
    return ClassFile(z.read(cls))


def seed_key_xor(cf: ClassFile, seed_field: str) -> int:
    """Find the constant xor'ed into the seed field inside <clinit>."""
    cl = [m for m in cf.methods if m.name == '<clinit>'][0]
    ins = cl.code.instructions
    for idx, it in enumerate(ins):
        if it.mnemonic == 'getstatic':
            try:
                owner, name, desc = cf.member_ref(it.operand)
            except Exception:
                continue
            if name == seed_field and desc == 'J' and owner.replace('/', '.') == cf.class_name(cf.this_class).replace('/', '.'):
                for k in range(idx + 1, min(len(ins), idx + 12)):
                    if ins[k].mnemonic in ('ldc2_w', 'ldc', 'ldc_w') and isinstance(ins[k].operand, int):
                        e = cf.cp[ins[k].operand]
                        if e.kind == 'Long':
                            return e.value
                    if ins[k].mnemonic in ('invokestatic', 'invokevirtual', 'invokeinterface', 'putstatic'):
                        break
    raise ValueError('no key xor found for ' + seed_field)


def check(cf: ClassFile, cls: str, seed: int, seed_field: str = 'b'):
    cl = [m for m in cf.methods if m.name == '<clinit>'][0]
    tr = trace_method(cf, cl, seed_field=seed_field, seed_value=seed)
    if tr.errors:
        return False, 'trace errors: ' + '; '.join(tr.errors[:3]), []
    try:
        K = seed_key_xor(cf, seed_field)
    except Exception as e:
        return False, 'key-xor: ' + str(e), []
    key = seed ^ K
    kb = key.to_bytes(8, 'big', signed=True)
    chunks = []
    for c in tr.substring_calls:
        recv = c.get('recv')
        if not isinstance(recv, str) or len(recv) < 8:
            continue
        b = c['begin']; e = c['end']
        if b is None or e is None or b < 0 or e > len(recv) or e <= b or (e - b) % 8:
            continue
        ct = bytes(ord(ch) & 255 for ch in recv[b:e])
        try:
            pt = cbc_decrypt(kb, b'\0' * 8, ct, check_padding=True)
            s = c_decode(pt)
        except Exception as ex:
            return False, f'chunk {len(chunks)} [{b}:{e}] failed: {ex}', chunks
        chunks.append(s)
    if not chunks:
        return False, 'no chunks found', []
    return True, f'ok chunks={len(chunks)} chars={sum(len(x) for x in chunks)}', chunks


def main():
    args = sys.argv[1:]
    if args and args[0] == '--tsv':
        rows = Path(args[1]).read_text(encoding='utf-8').splitlines()
        ok = 0; bad = 0
        for l in rows:
            if not l.strip(): continue
            p = l.split('\t')
            cls, field, seed = p[0], p[1], int(p[2])
            try:
                cf = classfile(cls)
                good, msg, chunks = check(cf, cls, seed, field)
            except Exception as ex:
                good, msg, chunks = False, 'exception: ' + repr(ex), []
            if good: ok += 1
            else: bad += 1
        print('valid', ok, 'invalid', bad)
        return
    cls = args[0]; seed = int(args[1]); field = args[2] if len(args) > 2 else 'b'
    cf = classfile(cls)
    good, msg, chunks = check(cf, cls, seed, field)
    print('VALID' if good else 'INVALID', cls, seed, msg)
    for i, s in enumerate(chunks[:8]):
        print(i, len(s), repr(s[:80]))


if __name__ == '__main__':
    main()
