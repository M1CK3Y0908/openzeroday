"""Byte/char codecs used by the rd_decrypt string-decryption tools.

Two codecs appear in the obfuscated helper classes:

* ``c(byte[])`` in the original class is *not* a standard modified-UTF-8
  decoder.  Its byte classes are:
      b < 0xC0          -> one UTF-16 code unit, value b (includes 0x80..0xBF)
      0xC0 <= b < 0xE0  -> two bytes, ((b & 0x1f) << 6) | (next & 0x3f)
      b >= 0xE0         -> if two more bytes remain: three-byte sequence with
                           masks 0x0f/0x3f/0x3f; otherwise the lead byte is
                           skipped silently.
  A two-byte lead at the very last byte would throw ArrayIndexOutOfBounds in
  the original code (the continuation is read unconditionally).

  This was verified from FX0k7 bytecode (see work/deobf/rd/decrypt/ spec).

* The layer-1 ciphertext literals are Java Strings whose chars are all in
  0..255; Java's ``String.getBytes("ISO-8859-1")`` maps each char to one byte.
  ``iso8859_1_bytes`` reproduces that conversion.
"""

from __future__ import annotations


def c_decode(data: bytes) -> str:
    """Decode bytes exactly like the obfuscated per-class helper ``c(byte[])``."""
    out: list[str] = []
    i = 0
    n = len(data)
    while i < n:
        b = data[i] & 0xFF
        if b < 0xC0:
            out.append(chr(b))
        elif b < 0xE0:
            if i + 1 >= n:
                raise IndexError(
                    "c(byte[]): two-byte lead 0x%02x at last byte" % b
                )
            out.append(chr(((b & 0x1F) << 6) | (data[i + 1] & 0x3F)))
            i += 1
        elif i < n - 2:
            out.append(
                chr(((b & 0x0F) << 12)
                    | ((data[i + 1] & 0x3F) << 6)
                    | (data[i + 2] & 0x3F))
            )
            i += 2
        # else: truncated three-byte lead: skipped silently
        i += 1
    return "".join(out)


def c_encode(text: str) -> bytes:
    """Inverse of :func:`c_decode` (on the custom codec).

    Characters below 0xC0 are emitted as one byte; characters up to 0x7FF as
    two bytes; everything else (UTF-16 code units up to 0xFFFF) as three
    bytes.  Note that the encoder never emits 4-byte UTF-8 sequences, so a
    decoded string round-trips through c_decode/c_encode unchanged.
    """
    out = bytearray()
    for ch in text:
        c = ord(ch)
        if c < 0xC0:
            out.append(c)
        elif c < 0x800:
            out.append(0xC0 | (c >> 6))
            out.append(0x80 | (c & 0x3F))
        elif c <= 0xFFFF:
            out.append(0xE0 | (c >> 12))
            out.append(0x80 | ((c >> 6) & 0x3F))
            out.append(0x80 | (c & 0x3F))
        else:
            raise ValueError("char U+%04X is outside the UTF-16 code unit range" % c)
    return bytes(out)


def iso8859_1_bytes(text: str) -> bytes:
    """Java ``String.getBytes("ISO-8859-1")``: chars must be 0..255."""
    out = bytearray()
    for ch in text:
        c = ord(ch)
        if c > 0xFF:
            raise ValueError("char U+%04X not representable in ISO-8859-1" % c)
        out.append(c)
    return bytes(out)


def java_bytes_to_iso8859_1(data: bytes) -> str:
    """Java ``new String(byte[], "ISO-8859-1")``: every byte becomes a char."""
    return "".join(chr(b) for b in data)
