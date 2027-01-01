"""Straight-path evaluator for the obfuscated <clinit> / helper methods.

The obfuscated class initialisers use long sequences of constant arithmetic
with a lot of stack shuffling (``swap/dup_x1/pop2`` no-ops) to compute the
DES key, the per-chunk lengths and the array sizes.  This module does a
single deterministic pass over a method, following constant branch
conditions and carrying constant values in locals/on the operand stack.  It
is only used to *read* those parameters from the original class file; it
never loads a class into a JVM.

Values are tagged tuples: ('i', int|None), ('l', int|None), ('f', None),
('d', None), ('s', str|None), ('o', None) or None (unknown word).
"""

from __future__ import annotations

import struct
from typing import Any

from rd_decrypt_classfile import ClassFile, Instruction, MethodInfo


def _s32(x: int) -> int:
    x &= 0xFFFFFFFF
    return x - 0x100000000 if x & 0x80000000 else x


def _s64(x: int) -> int:
    x &= 0xFFFFFFFFFFFFFFFF
    return x - 0x10000000000000000 if x & 0x8000000000000000 else x


def _desc_tag(desc: str) -> str:
    d = desc[0]
    if d == "J":
        return "l"
    if d == "D":
        return "d"
    if d == "F":
        return "f"
    if d in "ZBCSI":
        return "i"
    return "o"


def _parse_params(desc: str) -> list[str]:
    assert desc.startswith("(")
    i = 1
    out: list[str] = []
    while desc[i] != ")":
        start = i
        while desc[i] == "[":
            i += 1
        if desc[i] == "L":
            i = desc.index(";", i) + 1
        else:
            i += 1
        out.append(desc[start:i])
    return out


_CAT2 = ("l", "d")


def _cat(v) -> int:
    return 2 if (v is not None and v[0] in _CAT2) else 1


def _int_val(v) -> int | None:
    if v is not None and v[0] == "i":
        return v[1]
    return None


def _long_val(v) -> int | None:
    if v is not None and v[0] == "l":
        return v[1]
    return None


_WIDE_LOAD = {"iload": "i", "lload": "l", "fload": "f", "dload": "d", "aload": "o"}
_WIDE_STORE = {"istore": "i", "lstore": "l", "fstore": "f", "dstore": "d", "astore": "o"}
_SHORT_LOAD: dict[str, str] = {}
_SHORT_STORE: dict[str, str] = {}
for _prefix, _short_tag in (("i", "i"), ("l", "l"), ("f", "f"), ("d", "d"), ("a", "o")):
    for _j in range(4):
        _SHORT_LOAD["%sload_%d" % (_prefix, _j)] = _short_tag
        _SHORT_STORE["%sstore_%d" % (_prefix, _j)] = _short_tag


class Trace:
    def __init__(self, cf: ClassFile, method: MethodInfo, seed_field: str | None = None,
                 seed_value: int | None = None, max_steps: int = 500000,
                 initial_locals: dict[int, Any] | None = None,
                 seed_promise_result: bool = False):
        self.cf = cf
        self.method = method
        self.ins = method.code.instructions
        self.ins_by_pc = {i.pc: i for i in self.ins}
        self.seed_field = seed_field
        self.seed_value = seed_value
        self.max_steps = max_steps
        self.initial_locals = dict(initial_locals) if initial_locals else {}
        self.seed_promise_result = seed_promise_result
        self.unknown_branches: list[int] = []
        self.string_loads: list[tuple[int, int]] = []  # (pc, cp index)
        self.substring_calls: list[dict] = []
        self.array_sizes: list[dict] = []
        self.seed_getstatic: list[int] = []
        self.calls: list[dict] = []
        self.indy_calls: list[dict] = []
        self.errors: list[str] = []
        self.trace_pcs: list[int] = []

    # -- stack helpers -------------------------------------------------------
    def run(self):
        m = self.method
        assert m.code is not None
        self.locals: list[Any] = [None] * max(1, m.code.max_locals)
        for slot, value in self.initial_locals.items():
            if slot >= len(self.locals):
                self.locals.extend([None] * (slot + 1 - len(self.locals)))
            self.locals[slot] = value
        self.stack: list[Any] = []
        pc = 0
        steps = 0
        while True:
            if pc not in self.ins_by_pc:
                self.errors.append("pc %d not an instruction boundary" % pc)
                break
            if steps >= self.max_steps:
                self.errors.append("step limit reached at pc %d" % pc)
                break
            steps += 1
            ins = self.ins_by_pc[pc]
            self.trace_pcs.append(pc)
            try:
                nxt = self._step(ins)
            except Exception as e:  # keep partial trace, record problem
                self.errors.append("pc %d %s: %s: %s" % (pc, ins.mnemonic, type(e).__name__, e))
                break
            if nxt is None:
                break
            pc = nxt
        return self

    # -- value helpers -------------------------------------------------------
    def pop(self):
        if not self.stack:
            raise IndexError("empty stack")
        return self.stack.pop()

    def pop2(self):
        v = self.pop()
        if _cat(v) == 1:
            self.pop()

    def push(self, v):
        self.stack.append(v)

    def _get_local(self, slot: int, tag: str):
        v = self.locals[slot] if slot < len(self.locals) else None
        if tag == "o" and v is not None and v[0] in ("o", "s"):
            return v
        if v is not None and v[0] == tag:
            return v
        return (tag, None)

    def _set_local(self, slot: int, v):
        if slot >= len(self.locals):
            self.locals.extend([None] * (slot + 1 - len(self.locals)))
        self.locals[slot] = v

    # -- instruction semantics ----------------------------------------------
    def _step(self, ins: Instruction) -> int | None:
        cf = self.cf
        op = ins.mnemonic
        pc = ins.pc
        st = self.stack
        # ---- constants ----------------------------------------------------
        if op == "nop":
            return pc + ins.size
        if op == "aconst_null":
            st.append(("o", None)); return pc + ins.size
        if op.startswith("iconst_"):
            st.append(("i", {"m1": -1, "0": 0, "1": 1, "2": 2, "3": 3, "4": 4, "5": 5}[op[7:]]))
            return pc + ins.size
        if op in ("lconst_0", "lconst_1"):
            st.append(("l", 0 if op.endswith("0") else 1)); return pc + ins.size
        if op in ("fconst_0", "fconst_1", "fconst_2"):
            st.append(("f", None)); return pc + ins.size
        if op in ("dconst_0", "dconst_1"):
            st.append(("d", None)); return pc + ins.size
        if op in ("bipush", "sipush"):
            st.append(("i", ins.const)); return pc + ins.size
        if op in ("ldc", "ldc_w"):
            e = cf.cp[ins.cp_index]
            if e.kind == "Integer":
                st.append(("i", e.value))
            elif e.kind == "Float":
                st.append(("f", None))
            elif e.kind == "String":
                s = cf.string(ins.cp_index)
                st.append(("s", s))
                self.string_loads.append((pc, ins.cp_index))
            else:
                st.append(("o", None))
            return pc + ins.size
        if op == "ldc2_w":
            e = cf.cp[ins.cp_index]
            if e.kind == "Long":
                st.append(("l", e.value))
            elif e.kind == "Double":
                st.append(("d", None))
            else:
                st.append(("l", None))
            return pc + ins.size

        # ---- loads / stores ----------------------------------------------
        if op in _WIDE_LOAD:
            tag = _WIDE_LOAD[op]
            slot = ins.local
            st.append(self._get_local(slot, tag))
            return pc + ins.size
        if op in _WIDE_STORE:
            v = self.pop()
            self._set_local(ins.local, v)
            return pc + ins.size
        if op in _SHORT_LOAD:
            slot = int(op.rsplit("_", 1)[1])
            st.append(self._get_local(slot, _SHORT_LOAD[op]))
            return pc + ins.size
        if op in _SHORT_STORE:
            slot = int(op.rsplit("_", 1)[1])
            v = self.pop()
            self._set_local(slot, v)
            return pc + ins.size
        if op == "iinc":
            cur = self.locals[ins.local] if ins.local < len(self.locals) else None
            v = _int_val(cur)
            self._set_local(ins.local, ("i", None if v is None else _s32(v + ins.operand)))
            return pc + ins.size

        # ---- array load/store ---------------------------------------------
        _ARR_LOAD = {"iaload": "i", "laload": "l", "faload": "f", "daload": "d",
                     "aaload": "o", "baload": "i", "caload": "i", "saload": "i"}
        if op in _ARR_LOAD:
            self.pop(); self.pop()
            st.append((_ARR_LOAD[op], None))
            return pc + ins.size
        if op in ("iastore", "lastore", "fastore", "dastore", "aastore",
                  "bastore", "castore", "sastore"):
            self.pop(); self.pop(); self.pop()
            return pc + ins.size

        # ---- stack manipulation -------------------------------------------
        if op == "pop":
            self.pop(); return pc + ins.size
        if op == "pop2":
            self.pop2(); return pc + ins.size
        if op == "dup":
            st.append(st[-1]); return pc + ins.size
        if op == "dup_x1":
            v1 = self.pop(); v2 = self.pop()
            st.extend([v1, v2, v1]); return pc + ins.size
        if op == "dup_x2":
            v1 = self.pop(); v2 = self.pop()
            if _cat(v2) == 2:
                st.extend([v1, v2, v1])
            else:
                v3 = self.pop()
                st.extend([v1, v3, v2, v1])
            return pc + ins.size
        if op == "dup2":
            v1 = self.pop()
            if _cat(v1) == 2:
                st.extend([v1, v1])
            else:
                v2 = self.pop()
                st.extend([v2, v1, v2, v1])
            return pc + ins.size
        if op == "dup2_x1":
            v1 = self.pop()
            if _cat(v1) == 2:
                v2 = self.pop()
                st.extend([v1, v2, v1])
            else:
                v2 = self.pop(); v3 = self.pop()
                st.extend([v2, v1, v3, v2, v1])
            return pc + ins.size
        if op == "dup2_x2":
            v1 = self.pop()
            if _cat(v1) == 2:
                v2 = self.pop()
                if _cat(v2) == 2:
                    st.extend([v1, v2, v1])
                else:
                    v3 = self.pop()
                    st.extend([v1, v3, v2, v1])
            else:
                v2 = self.pop(); v3 = self.pop()
                if _cat(v3) == 2:
                    st.extend([v2, v1, v3, v2, v1])
                else:
                    v4 = self.pop()
                    st.extend([v2, v1, v4, v3, v2, v1])
            return pc + ins.size
        if op == "swap":
            v1 = self.pop(); v2 = self.pop()
            st.extend([v1, v2]); return pc + ins.size

        # ---- arithmetic ----------------------------------------------------
        _BIN = {
            "iadd": "i", "isub": "i", "imul": "i", "idiv": "i", "irem": "i",
            "iand": "i", "ior": "i", "ixor": "i",
            "ladd": "l", "lsub": "l", "lmul": "l", "ldiv": "l", "lrem": "l",
            "land": "l", "lor": "l", "lxor": "l",
            "fadd": "f", "fsub": "f", "fmul": "f", "fdiv": "f", "frem": "f",
            "dadd": "d", "dsub": "d", "dmul": "d", "ddiv": "d", "drem": "d",
        }
        if op in _BIN:
            tag = _BIN[op]
            b = self.pop(); a = self.pop()
            va = a[1] if (a is not None and a[0] == tag) else None
            vb = b[1] if (b is not None and b[0] == tag) else None
            val = None
            if va is not None and vb is not None:
                if op == "iadd": val = _s32(va + vb)
                elif op == "isub": val = _s32(va - vb)
                elif op == "imul": val = _s32(va * vb)
                elif op == "idiv":
                    if vb != 0 and not (va == -2147483648 and vb == -1):
                        val = _s32(int(va / vb))
                elif op == "irem":
                    if vb != 0 and not (va == -2147483648 and vb == -1):
                        val = _s32(va - int(va / vb) * vb)
                elif op == "iand": val = _s32(va & vb)
                elif op == "ior": val = _s32(va | vb)
                elif op == "ixor": val = _s32(va ^ vb)
                elif op == "ladd": val = _s64(va + vb)
                elif op == "lsub": val = _s64(va - vb)
                elif op == "lmul": val = _s64(va * vb)
                elif op == "land": val = _s64(va & vb)
                elif op == "lor": val = _s64(va | vb)
                elif op == "lxor": val = _s64(va ^ vb)
            st.append((tag, val)); return pc + ins.size
        if op in ("ineg", "lneg", "fneg", "dneg"):
            a = self.pop()
            tag = {"ineg": "i", "lneg": "l", "fneg": "f", "dneg": "d"}[op]
            v = a[1] if a is not None and a[0] == tag else None
            if v is not None:
                v = _s32(-v) if tag == "i" else _s64(-v)
            st.append((tag, v)); return pc + ins.size
        if op in ("ishl", "ishr", "iushr"):
            b = self.pop(); a = self.pop()
            va = _int_val(a); vb = _int_val(b)
            val = None
            if va is not None and vb is not None:
                s = vb & 31
                if op == "ishl": val = _s32(va << s)
                elif op == "ishr": val = _s32(va >> s)
                else: val = _s32((va & 0xFFFFFFFF) >> s)
            st.append(("i", val)); return pc + ins.size
        if op in ("lshl", "lshr", "lushr"):
            b = self.pop(); a = self.pop()
            va = _long_val(a); vb = _int_val(b)
            val = None
            if va is not None and vb is not None:
                s = vb & 63
                if op == "lshl": val = _s64(va << s)
                elif op == "lshr": val = _s64(va >> s)
                else: val = _s64((va & 0xFFFFFFFFFFFFFFFF) >> s)
            st.append(("l", val)); return pc + ins.size

        # ---- conversions ---------------------------------------------------
        _CONV = {
            "i2l": ("l", lambda v: None if v is None else _s64(v)),
            "i2f": ("f", lambda v: None), "i2d": ("d", lambda v: None),
            "l2i": ("i", lambda v: None if v is None else _s32(v)),
            "l2f": ("f", lambda v: None), "l2d": ("d", lambda v: None),
            "f2i": ("i", lambda v: None), "f2l": ("l", lambda v: None),
            "f2d": ("d", lambda v: None),
            "d2i": ("i", lambda v: None), "d2l": ("l", lambda v: None),
            "d2f": ("f", lambda v: None),
            "i2b": ("i", lambda v: None if v is None else _s32((v & 0xFF) - 0x100 if (v & 0x80) else v & 0xFF)),
            "i2c": ("i", lambda v: None if v is None else (v & 0xFFFF)),
            "i2s": ("i", lambda v: None if v is None else _s32(((v & 0xFFFF) - 0x10000) if (v & 0x8000) else (v & 0xFFFF))),
        }
        if op in _CONV:
            tag, fn = _CONV[op]
            a = self.pop()
            v = a[1] if a is not None else None
            st.append((tag, fn(v)))
            return pc + ins.size
        if op in ("lcmp", "fcmpl", "fcmpg", "dcmpl", "dcmpg"):
            a = self.pop(); b = self.pop()
            st.append(("i", None)); return pc + ins.size

        # ---- branches ------------------------------------------------------
        _IF = {"ifeq": "eq", "ifne": "ne", "iflt": "lt", "ifge": "ge", "ifgt": "gt", "ifle": "le"}
        if op in _IF:
            v = _int_val(self.pop())
            cond = None
            if v is not None:
                cond = {"eq": v == 0, "ne": v != 0, "lt": v < 0, "ge": v >= 0,
                        "gt": v > 0, "le": v <= 0}[_IF[op]]
            return self._branch(pc, ins, cond)
        if op in ("if_icmpeq", "if_icmpne", "if_icmplt", "if_icmpge", "if_icmpgt", "if_icmple"):
            b = _int_val(self.pop()); a = _int_val(self.pop())
            cond = None
            if a is not None and b is not None:
                cond = {"if_icmpeq": a == b, "if_icmpne": a != b, "if_icmplt": a < b,
                        "if_icmpge": a >= b, "if_icmpgt": a > b, "if_icmple": a <= b}[op]
            return self._branch(pc, ins, cond)
        if op in ("if_acmpeq", "if_acmpne"):
            b = self.pop(); a = self.pop()
            cond = None
            if a is not None and b is not None and a[0] == "o" and b[0] == "o":
                # aconst_null records ('o', 'null')
                if a[1] == "null" and b[1] == "null":
                    cond = op == "if_acmpeq"
            return self._branch(pc, ins, cond)
        if op in ("ifnull", "ifnonnull"):
            v = self.pop()
            cond = None
            if v is not None and v[0] == "o" and v[1] == "null":
                cond = (op == "ifnull")
            return self._branch(pc, ins, cond)
        if op in ("goto", "goto_w"):
            return ins.targets[0]
        if op in ("tableswitch", "lookupswitch"):
            key = _int_val(self.pop())
            if key is None:
                self.unknown_branches.append(pc)
                return ins.targets[0]
            if op == "tableswitch":
                default, low, high = ins.operand
                if low <= key <= high:
                    return ins.targets[1 + key - low]
                return ins.targets[0]
            for match, target in ins.operand:
                if key == match:
                    return target
            return ins.targets[0]

        # ---- returns -------------------------------------------------------
        if op in ("return", "ireturn", "lreturn", "freturn", "dreturn", "areturn"):
            if op != "return":
                self.pop()
            return None
        if op == "athrow":
            self.pop(); return None

        # ---- fields --------------------------------------------------------
        if op == "getstatic":
            cls, name, desc = cf.member_ref(ins.cp_index)
            tag = _desc_tag(desc)
            if (self.seed_field is not None and cls == cf.class_name(cf.this_class)
                    and name == self.seed_field and desc == "J"):
                self.seed_getstatic.append(pc)
                if self.seed_value is not None:
                    st.append(("l", _s64(self.seed_value)))
                else:
                    st.append(("l", None))
            else:
                st.append((tag, None))
            return pc + ins.size
        if op == "putstatic":
            self.pop(); return pc + ins.size
        if op == "getfield":
            self.pop()
            cls, name, desc = cf.member_ref(ins.cp_index)
            st.append((_desc_tag(desc), None)); return pc + ins.size
        if op == "putfield":
            self.pop(); self.pop(); return pc + ins.size

        # ---- invokes -------------------------------------------------------
        if op in ("invokevirtual", "invokespecial", "invokestatic", "invokeinterface"):
            cls, name, desc = cf.member_ref(ins.cp_index)
            params = _parse_params(desc)
            ret = desc[desc.index(")") + 1:]
            argc = len(params) + (0 if op == "invokestatic" else 1)
            args = [self.pop() for _ in range(argc)]
            args.reverse()
            self.calls.append({"pc": pc, "op": op, "cls": cls, "name": name,
                               "desc": desc, "args": args})
            # record String.substring calls: receiver, begin, end
            if (op == "invokevirtual" and cls == "java/lang/String"
                    and name == "substring" and desc == "(II)Ljava/lang/String;"):
                recv = args[0] if args else None
                begin = _int_val(args[1]) if len(args) > 1 else None
                end = _int_val(args[2]) if len(args) > 2 else None
                last_lit = self.string_loads[-1][1] if self.string_loads else None
                self.substring_calls.append({
                    "pc": pc, "begin": begin, "end": end,
                    "cp_index": last_lit,
                    "recv_is_const": recv is not None and recv[0] == "s",
                    "recv": recv[1] if (recv is not None and recv[0] == "s") else None,
                })
            # constant folding for String.length()/charAt()
            if op == "invokevirtual" and cls == "java/lang/String" and args and args[0] is not None and args[0][0] == "s":
                s = args[0][1]
                if name == "length" and desc == "()I" and s is not None:
                    st.append(("i", len(s))); return pc + ins.size
                if name == "intern":
                    st.append(("s", s)); return pc + ins.size
                if name == "charAt" and desc == "(I)C" and len(args) > 1 and _int_val(args[1]) is not None:
                    idx = _int_val(args[1])
                    if 0 <= idx < len(s):
                        st.append(("i", ord(s[idx]))); return pc + ins.size
                if name == "substring" and len(args) > 2 and _int_val(args[1]) is not None and _int_val(args[2]) is not None:
                    st.append(("s", s[_int_val(args[1]):_int_val(args[2])])); return pc + ins.size
            # Some class initialisers keep the seed only in a local slot:
            #   foggy1107.a(A,B,lookupClass()).a(C)  -> seed on stack
            #   ldc2_w key_xor; lxor; lstore_N
            # When asked, treat the promise.a(J)J result as the class seed.
            if (self.seed_promise_result and self.seed_value is not None
                    and cls == "zeroday/promise2462" and name == "a"
                    and desc == "(J)J"):
                st.append(("l", _s64(self.seed_value)))
                return pc + ins.size
            if ret == "V":
                return pc + ins.size
            st.append((_desc_tag(ret), None))
            return pc + ins.size
        if op == "invokedynamic":
            e = cf.cp[ins.cp_index]
            # InvokeDynamic: a=bootstrap_method_attr_index, b=name_and_type_index
            name, desc = cf.name_and_type(e.b)
            params = _parse_params(desc)
            ret = desc[desc.index(")") + 1:]
            args = [self.pop() for _ in range(len(params))]
            args.reverse()
            self.indy_calls.append({"pc": pc, "name": name, "desc": desc,
                                    "cp_index": ins.cp_index, "args": args})
            if ret != "V":
                st.append((_desc_tag(ret), None))
            return pc + ins.size

        # ---- objects / arrays ---------------------------------------------
        if op == "new":
            st.append(("o", None)); return pc + ins.size
        if op in ("newarray", "anewarray"):
            if op == "anewarray":
                self.array_sizes.append({
                    "pc": pc, "size": _int_val(st[-1]) if st else None,
                    "class": cf.class_name(ins.cp_index),
                })
            else:
                self.array_sizes.append({"pc": pc, "size": _int_val(st[-1]) if st else None,
                                         "class": "primitive%d" % ins.operand})
            self.pop(); st.append(("o", None)); return pc + ins.size
        if op == "multianewarray":
            nd = ins.operand[1]
            for _ in range(nd):
                self.pop()
            st.append(("o", None)); return pc + ins.size
        if op == "arraylength":
            self.pop(); st.append(("i", None)); return pc + ins.size
        if op in ("checkcast", "instanceof"):
            if op == "instanceof":
                self.pop(); st.append(("i", None))
            return pc + ins.size
        if op in ("monitorenter", "monitorexit"):
            self.pop(); return pc + ins.size

        raise NotImplementedError("unhandled opcode %s" % op)

    def _branch(self, pc: int, ins: Instruction, cond: bool | None) -> int:
        if cond is None:
            self.unknown_branches.append(pc)
            return pc + ins.size  # first-path: take fallthrough when unknown
        if cond:
            return ins.targets[0]
        return pc + ins.size


def trace_method(cf: ClassFile, method: MethodInfo, seed_field: str | None = None,
                 seed_value: int | None = None, max_steps: int = 500000,
                 initial_locals: dict[int, Any] | None = None,
                 seed_promise_result: bool = False) -> Trace:
    return Trace(cf, method, seed_field=seed_field, seed_value=seed_value,
                 max_steps=max_steps, initial_locals=initial_locals,
                 seed_promise_result=seed_promise_result).run()
