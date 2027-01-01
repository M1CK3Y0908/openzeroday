"""Minimal JVM class-file reader + bytecode decoder for rd_decrypt.

Pure Python standard library.  This is an independent analysis helper written
for the D01 string-decryption work: it does not load or execute any class.  It
only exposes constant-pool entries, fields, methods and decoded bytecode so
the decryptor can extract the per-class algorithm parameters from the original
class bytes.
"""

from __future__ import annotations

import struct
from dataclasses import dataclass, field
from typing import Any


# ---------------------------------------------------------------------------
# Modified UTF-8 (JVMS 4.4.7)
# ---------------------------------------------------------------------------

def decode_mutf8(raw: bytes) -> str:
    """Decode JVM modified UTF-8 bytes into a Python str (UTF-16 code units)."""
    chars: list[str] = []
    i = 0
    n = len(raw)
    while i < n:
        c = raw[i]
        if c == 0:
            raise ValueError("raw zero byte in modified UTF-8")
        if c < 0x80:
            chars.append(chr(c))
            i += 1
        elif (c & 0xE0) == 0xC0:
            if i + 1 >= n:
                raise ValueError("truncated 2-byte modified UTF-8 sequence")
            c2 = raw[i + 1]
            chars.append(chr(((c & 0x1F) << 6) | (c2 & 0x3F)))
            i += 2
        elif (c & 0xF0) == 0xE0:
            if i + 2 >= n:
                raise ValueError("truncated 3-byte modified UTF-8 sequence")
            c2 = raw[i + 1]
            c3 = raw[i + 2]
            chars.append(
                chr(((c & 0x0F) << 12) | ((c2 & 0x3F) << 6) | (c3 & 0x3F))
            )
            i += 3
        else:
            raise ValueError("bad modified UTF-8 lead byte 0x%02x" % c)
    return "".join(chars)


def encode_mutf8(s: str) -> bytes:
    """Inverse of :func:`decode_mutf8` (UTF-16 code units -> modified UTF-8)."""
    out = bytearray()
    for ch in s:
        c = ord(ch)
        if 0x01 <= c <= 0x7F:
            out.append(c)
        elif c == 0 or c <= 0x7FF:
            out.append(0xC0 | (c >> 6))
            out.append(0x80 | (c & 0x3F))
        else:
            out.append(0xE0 | (c >> 12))
            out.append(0x80 | ((c >> 6) & 0x3F))
            out.append(0x80 | (c & 0x3F))
    return bytes(out)


# ---------------------------------------------------------------------------
# Constant pool / class model
# ---------------------------------------------------------------------------

@dataclass
class CpEntry:
    tag: int
    kind: str
    value: Any = None
    a: int = 0
    b: int = 0


@dataclass
class Attribute:
    name: str
    data: bytes


@dataclass
class Instruction:
    pc: int
    opcode: int
    mnemonic: str
    size: int
    operand: Any = None
    # decoded extras
    targets: list[int] = field(default_factory=list)
    cp_index: int | None = None
    local: int | None = None
    const: int | None = None


@dataclass
class CodeAttr:
    max_stack: int
    max_locals: int
    code: bytes
    exception_table: list[tuple[int, int, int, str | None]]
    instructions: list[Instruction]
    attributes: list[Attribute]


@dataclass
class MethodInfo:
    access: int
    name: str
    descriptor: str
    attributes: list[Attribute]
    code: CodeAttr | None = None
    index: int = 0

    @property
    def is_static(self) -> bool:
        return bool(self.access & 0x0008)


@dataclass
class FieldInfo:
    access: int
    name: str
    descriptor: str
    attributes: list[Attribute]

    @property
    def is_static(self) -> bool:
        return bool(self.access & 0x0008)


class _Reader:
    __slots__ = ("data", "pos")

    def __init__(self, data: bytes, pos: int = 0):
        self.data = data
        self.pos = pos

    def u1(self) -> int:
        v = self.data[self.pos]
        self.pos += 1
        return v

    def u2(self) -> int:
        v = struct.unpack_from(">H", self.data, self.pos)[0]
        self.pos += 2
        return v

    def u4(self) -> int:
        v = struct.unpack_from(">I", self.data, self.pos)[0]
        self.pos += 4
        return v

    def take(self, n: int) -> bytes:
        v = self.data[self.pos:self.pos + n]
        self.pos += n
        return v

    def u2s(self) -> int:
        v = struct.unpack_from(">h", self.data, self.pos)[0]
        self.pos += 2
        return v


# ---------------------------------------------------------------------------
# Instruction table
# ---------------------------------------------------------------------------

# operand kinds:
#  ''   no operand
#  'b'  signed byte
#  's'  signed short
#  'u1' unsigned byte
#  'u2' unsigned short cp index
#  'i'  signed int (goto_w)
#  'br' signed short branch offset (relative to opcode pc)
#  'br4' signed int branch offset

OPCODES: dict[int, tuple[str, str]] = {}


def _reg(start: int, names: str, fmt: str = "") -> None:
    for k, name in enumerate(names.split()):
        OPCODES[start + k] = (name, fmt)


_reg(0, "nop aconst_null iconst_m1 iconst_0 iconst_1 iconst_2 iconst_3 iconst_4 "
        "iconst_5 lconst_0 lconst_1 fconst_0 fconst_1 fconst_2 dconst_0 dconst_1")
OPCODES[16] = ("bipush", "b")
OPCODES[17] = ("sipush", "s")
OPCODES[18] = ("ldc", "u1")
OPCODES[19] = ("ldc_w", "u2")
OPCODES[20] = ("ldc2_w", "u2")
_reg(21, "iload lload fload dload aload", "u1")
_reg(26, "iload_0 iload_1 iload_2 iload_3 lload_0 lload_1 lload_2 lload_3 "
        "fload_0 fload_1 fload_2 fload_3 dload_0 dload_1 dload_2 dload_3 "
        "aload_0 aload_1 aload_2 aload_3")
_reg(46, "iaload laload faload daload aaload baload caload saload")
_reg(54, "istore lstore fstore dstore astore", "u1")
_reg(59, "istore_0 istore_1 istore_2 istore_3 lstore_0 lstore_1 lstore_2 "
        "lstore_3 fstore_0 fstore_1 fstore_2 fstore_3 dstore_0 dstore_1 "
        "dstore_2 dstore_3 astore_0 astore_1 astore_2 astore_3")
_reg(79, "iastore lastore fastore dastore aastore bastore castore sastore")
_reg(87, "pop pop2 dup dup_x1 dup_x2 dup2 dup2_x1 dup2_x2 swap")
_reg(96, "iadd ladd fadd dadd isub lsub fsub dsub imul lmul fmul dmul idiv "
        "ldiv fdiv ddiv irem lrem frem drem ineg lneg fneg dneg ishl lshl "
        "ishr lshr iushr lushr iand land ior lor ixor lxor")
OPCODES[132] = ("iinc", "iinc")
_reg(133, "i2l i2f i2d l2i l2f l2d f2i f2l f2d d2i d2l d2f i2b i2c i2s "
         "lcmp fcmpl fcmpg dcmpl dcmpg")
_reg(153, "ifeq ifne iflt ifge ifgt ifle if_icmpeq if_icmpne if_icmplt "
         "if_icmpge if_icmpgt if_icmple if_acmpeq if_acmpne goto jsr", "br")
OPCODES[169] = ("ret", "u1")
OPCODES[170] = ("tableswitch", "tableswitch")
OPCODES[171] = ("lookupswitch", "lookupswitch")
_reg(172, "ireturn lreturn freturn dreturn areturn return")
_reg(178, "getstatic putstatic getfield putfield invokevirtual invokespecial "
         "invokestatic", "u2")
OPCODES[185] = ("invokeinterface", "invokeinterface")
OPCODES[186] = ("invokedynamic", "invokedynamic")
OPCODES[187] = ("new", "u2")
OPCODES[188] = ("newarray", "u1")
OPCODES[189] = ("anewarray", "u2")
OPCODES[190] = ("arraylength", "")
OPCODES[191] = ("athrow", "")
OPCODES[192] = ("checkcast", "u2")
OPCODES[193] = ("instanceof", "u2")
OPCODES[194] = ("monitorenter", "")
OPCODES[195] = ("monitorexit", "")
OPCODES[196] = ("wide", "wide")
OPCODES[197] = ("multianewarray", "multianewarray")
OPCODES[198] = ("ifnull", "br")
OPCODES[199] = ("ifnonnull", "br")
OPCODES[200] = ("goto_w", "br4")
OPCODES[201] = ("jsr_w", "br4")


def decode_instructions(code: bytes, base_pc: int = 0) -> list[Instruction]:
    """Decode a JVM Code attribute body into a linear instruction list."""
    out: list[Instruction] = []
    pc = 0
    n = len(code)
    while pc < n:
        op = code[pc]
        if op not in OPCODES:
            raise ValueError("unknown opcode 0x%02x at pc %d" % (op, pc))
        mnemonic, fmt = OPCODES[op]
        size = 1
        operand = None
        targets: list[int] = []
        cp_index = None
        local = None
        const = None
        if fmt == "":
            pass
        elif fmt == "b":
            operand = struct.unpack_from(">b", code, pc + 1)[0]
            size = 2
        elif fmt == "s":
            operand = struct.unpack_from(">h", code, pc + 1)[0]
            size = 3
        elif fmt == "u1":
            operand = code[pc + 1]
            if op == 18:  # ldc: one-byte constant-pool index
                cp_index = operand
            size = 2
        elif fmt == "u2":
            operand = struct.unpack_from(">H", code, pc + 1)[0]
            cp_index = operand
            size = 3
        elif fmt == "iinc":
            local = code[pc + 1]
            operand = struct.unpack_from(">b", code, pc + 2)[0]
            size = 3
        elif fmt == "br":
            operand = struct.unpack_from(">h", code, pc + 1)[0]
            targets = [pc + operand]
            size = 3
        elif fmt == "br4":
            operand = struct.unpack_from(">i", code, pc + 1)[0]
            targets = [pc + operand]
            size = 5
        elif fmt == "tableswitch":
            pad = (4 - ((pc + 1) % 4)) % 4
            p = pc + 1 + pad
            default = struct.unpack_from(">i", code, p)[0]
            low = struct.unpack_from(">i", code, p + 4)[0]
            high = struct.unpack_from(">i", code, p + 8)[0]
            k = high - low + 1
            targets = [pc + default]
            for j in range(k):
                targets.append(pc + struct.unpack_from(">i", code, p + 12 + 4 * j)[0])
            size = p + 12 + 4 * k - pc
            operand = (default, low, high)
        elif fmt == "lookupswitch":
            pad = (4 - ((pc + 1) % 4)) % 4
            p = pc + 1 + pad
            default = struct.unpack_from(">i", code, p)[0]
            npairs = struct.unpack_from(">i", code, p + 4)[0]
            targets = [pc + default]
            pairs = []
            for j in range(npairs):
                match = struct.unpack_from(">i", code, p + 8 + 8 * j)[0]
                off = struct.unpack_from(">i", code, p + 12 + 8 * j)[0]
                pairs.append((match, pc + off))
                targets.append(pc + off)
            size = p + 8 + 8 * npairs - pc
            operand = pairs
        elif fmt == "invokeinterface":
            cp_index = struct.unpack_from(">H", code, pc + 1)[0]
            operand = (cp_index, code[pc + 3], code[pc + 4])
            size = 5
        elif fmt == "invokedynamic":
            cp_index = struct.unpack_from(">H", code, pc + 1)[0]
            size = 5
        elif fmt == "wide":
            sub = code[pc + 1]
            if sub == 132:  # iinc
                local = struct.unpack_from(">H", code, pc + 2)[0]
                operand = struct.unpack_from(">h", code, pc + 4)[0]
                size = 6
                mnemonic = "iinc"
                cp_index = None
            else:
                local = struct.unpack_from(">H", code, pc + 2)[0]
                operand = local
                size = 4
                mnemonic = OPCODES[sub][0]
        elif fmt == "multianewarray":
            cp_index = struct.unpack_from(">H", code, pc + 1)[0]
            operand = (cp_index, code[pc + 3])
            size = 4
        else:
            raise AssertionError(fmt)
        if local is None and mnemonic in (
            "iload", "lload", "fload", "dload", "aload",
            "istore", "lstore", "fstore", "dstore", "astore", "ret",
        ):
            local = operand if isinstance(operand, int) else None
        if mnemonic in ("bipush", "sipush"):
            const = operand
        out.append(
            Instruction(
                pc=pc + base_pc,
                opcode=op,
                mnemonic=mnemonic,
                size=size,
                operand=operand,
                targets=targets,
                cp_index=cp_index,
                local=local,
                const=const,
            )
        )
        pc += size
    return out


class ClassFile:
    """Parsed class file.  All indices are constant-pool indices (1-based)."""

    def __init__(self, data: bytes):
        self.raw = data
        r = _Reader(data)
        if r.u4() != 0xCAFEBABE:
            raise ValueError("not a class file")
        self.minor = r.u2()
        self.major = r.u2()
        cp_count = r.u2()
        self.cp: list[CpEntry | None] = [None] * cp_count
        i = 1
        while i < cp_count:
            tag = r.u1()
            if tag == 1:
                ln = r.u2()
                raw = r.take(ln)
                self.cp[i] = CpEntry(tag, "Utf8", raw)
            elif tag == 3:
                self.cp[i] = CpEntry(tag, "Integer", struct.unpack(">i", r.take(4))[0])
            elif tag == 4:
                self.cp[i] = CpEntry(tag, "Float", r.take(4))
            elif tag == 5:
                self.cp[i] = CpEntry(tag, "Long", struct.unpack(">q", r.take(8))[0])
                i += 1
            elif tag == 6:
                self.cp[i] = CpEntry(tag, "Double", r.take(8))
                i += 1
            elif tag == 7:
                self.cp[i] = CpEntry(tag, "Class", r.u2())
            elif tag == 8:
                self.cp[i] = CpEntry(tag, "String", r.u2())
            elif tag in (9, 10, 11):
                a, b = r.u2(), r.u2()
                kind = {9: "Fieldref", 10: "Methodref", 11: "InterfaceMethodref"}[tag]
                self.cp[i] = CpEntry(tag, kind, None, a, b)
            elif tag == 12:
                a, b = r.u2(), r.u2()
                self.cp[i] = CpEntry(tag, "NameAndType", None, a, b)
            elif tag == 15:
                self.cp[i] = CpEntry(tag, "MethodHandle", (r.u1(), r.u2()))
            elif tag == 16:
                self.cp[i] = CpEntry(tag, "MethodType", r.u2())
            elif tag in (17, 18):
                a, b = r.u2(), r.u2()
                self.cp[i] = CpEntry(tag, "Dynamic" if tag == 17 else "InvokeDynamic", None, a, b)
            elif tag == 19:
                self.cp[i] = CpEntry(tag, "Module", r.u2())
            elif tag == 20:
                self.cp[i] = CpEntry(tag, "Package", r.u2())
            else:
                raise ValueError("bad CP tag %d at index %d" % (tag, i))
            i += 1
        self.access_flags = r.u2()
        self.this_class = r.u2()
        self.super_class = r.u2()
        self.interfaces = [r.u2() for _ in range(r.u2())]
        self.fields = [
            self._read_member(r, False) for _ in range(r.u2())
        ]
        self.methods = [
            self._read_member(r, True) for _ in range(r.u2())
        ]
        self.methods = list(self.methods)  # type: ignore[assignment]
        self.attributes = self._read_attributes(r)
        # fix method indexes
        for idx, m in enumerate(self.methods):  # type: ignore[arg-type]
            m.index = idx

    # -- CP helpers ---------------------------------------------------------
    def utf8(self, idx: int) -> str:
        e = self.cp[idx]
        assert e is not None and e.kind == "Utf8", idx
        return decode_mutf8(e.value)

    def utf8_bytes(self, idx: int) -> bytes:
        e = self.cp[idx]
        assert e is not None and e.kind == "Utf8", idx
        return e.value

    def class_name(self, idx: int) -> str:
        e = self.cp[idx]
        assert e is not None and e.kind == "Class"
        return self.utf8(e.value)

    def string(self, idx: int) -> str:
        e = self.cp[idx]
        assert e is not None and e.kind == "String"
        return self.utf8(e.value)

    def string_bytes(self, idx: int) -> bytes:
        e = self.cp[idx]
        assert e is not None and e.kind == "String"
        return self.utf8_bytes(e.value)

    def member_ref(self, idx: int) -> tuple[str, str, str]:
        e = self.cp[idx]
        assert e is not None and e.kind in ("Fieldref", "Methodref", "InterfaceMethodref")
        cls = self.class_name(e.a)
        nat = self.cp[e.b]
        assert nat is not None and nat.kind == "NameAndType"
        return cls, self.utf8(nat.a), self.utf8(nat.b)

    def name_and_type(self, idx: int) -> tuple[str, str]:
        e = self.cp[idx]
        assert e is not None and e.kind == "NameAndType"
        return self.utf8(e.a), self.utf8(e.b)

    def constant(self, idx: int) -> Any:
        e = self.cp[idx]
        assert e is not None
        if e.kind in ("Integer", "Long"):
            return e.value
        if e.kind == "String":
            return self.string(idx)
        if e.kind == "Float":
            return struct.unpack(">f", e.value)[0]
        if e.kind == "Double":
            return struct.unpack(">d", e.value)[0]
        return None

    def cp_utf8_values(self) -> list[str]:
        return [self.utf8(i) for i, e in enumerate(self.cp)
                if e is not None and e.kind == "Utf8"]

    # -- member helpers -----------------------------------------------------
    def _read_attributes(self, r: _Reader) -> list[Attribute]:
        attrs = []
        for _ in range(r.u2()):
            name_idx = r.u2()
            ln = r.u4()
            attrs.append(Attribute(self.utf8(name_idx), r.take(ln)))
        return attrs

    def _read_member(self, r: _Reader, is_method: bool):
        access = r.u2()
        name = self.utf8(r.u2())
        desc = self.utf8(r.u2())
        attrs = self._read_attributes(r)
        if not is_method:
            return FieldInfo(access, name, desc, attrs)
        m = MethodInfo(access, name, desc, attrs)
        code_attr = next((a for a in attrs if a.name == "Code"), None)
        if code_attr is not None:
            cr = _Reader(code_attr.data)
            max_stack = cr.u2()
            max_locals = cr.u2()
            clen = cr.u4()
            code = cr.take(clen)
            exc = []
            for _ in range(cr.u2()):
                s, e, h, ct = cr.u2(), cr.u2(), cr.u2(), cr.u2()
                exc.append((s, e, h, self.class_name(ct) if ct else None))
            cattrs = self._read_attributes(cr)
            m.code = CodeAttr(
                max_stack=max_stack,
                max_locals=max_locals,
                code=code,
                exception_table=exc,
                instructions=decode_instructions(code),
                attributes=cattrs,
            )
        return m

    def find_methods(self, name: str | None = None, descriptor: str | None = None,
                     static: bool | None = None) -> list[MethodInfo]:
        out = []
        for m in self.methods:
            if name is not None and m.name != name:
                continue
            if descriptor is not None and m.descriptor != descriptor:
                continue
            if static is not None and m.is_static != static:
                continue
            out.append(m)
        return out

    def find_field(self, name: str) -> FieldInfo | None:
        for f in self.fields:
            if f.name == name:
                return f
        return None
def member_refs(cf: ClassFile, method: MethodInfo) -> list[tuple[int, str, str, str, str]]:
    """Return (pc, mnemonic, class, name, descriptor) for every member ref."""
    if method.code is None:
        return []
    out = []
    for ins in method.code.instructions:
        if ins.mnemonic in (
            "getstatic", "putstatic", "getfield", "putfield",
            "invokevirtual", "invokespecial", "invokestatic", "invokeinterface",
        ):
            cls, name, desc = cf.member_ref(ins.cp_index)
            out.append((ins.pc, ins.mnemonic, cls, name, desc))
    return out
