import json
import re
import collections
from pathlib import Path

root = Path(r'F:\Projects\openzeroday')
src = root / 'work' / 'buildcheck2' / 'src'
logp = root / 'work' / 'buildcheck2' / 'javac.log'

idx = {}
with open(root / 'work' / 'deobf' / 'sigindex.jsonl', encoding='utf-8') as f:
    for line in f:
        line = line.strip()
        if not line:
            continue
        d = json.loads(line)
        idx.update(d)
jar_names = set(idx.keys())

PRIM = {'B': 'byte', 'C': 'char', 'D': 'double', 'F': 'float', 'I': 'int', 'J': 'long', 'S': 'short', 'Z': 'boolean', 'V': 'void'}


def jtype(desc):
    arr = 0
    i = 0
    while i < len(desc) and desc[i] == '[':
        arr += 1
        i += 1
    c = desc[i]
    if c == 'L':
        internal = desc[i + 1:-1]
        txt = internal.replace('/', '.')
        if internal not in jar_names:
            txt = txt.replace('$', '.')
        base = txt
    else:
        base = PRIM.get(c, 'Object')
    return base + '[]' * arr


def to_internal(txt):
    t = txt.replace('[]', '')
    return t.replace('.', '/')


def lookup_field(cls_internal, fname):
    c = idx.get(cls_internal)
    if not c:
        return None
    d = c['f'].get(fname)
    if d is None:
        return None
    return jtype(d)


# ---- read undefined vars from log ----
log = logp.read_text(encoding='utf-8', errors='replace').splitlines()
undef = collections.defaultdict(set)
i = 0
while i < len(log):
    m = re.match(r'^(.*?):(\d+): error: cannot find symbol$', log[i])
    if m and i + 3 < len(log) and 'symbol:' in log[i + 3] and 'variable' in log[i + 3]:
        sym = log[i + 3].split('symbol:')[1].strip().split()[-1]
        undef[Path(m.group(1))].add(sym)
    i += 1

print('files with undefined vars:', len(undef), 'vars:', sum(len(v) for v in undef.values()))


def infer(rhs, fields):
    rhs = rhs.strip()
    if not rhs:
        return None
    if rhs.startswith('new '):
        m = re.match(r'^new\s+([A-Za-z_$][\w$.]*)\s*\(', rhs)
        if m:
            return m.group(1)
        m = re.match(r'^new\s+([A-Za-z_$][\w$.]*)\s*\[', rhs)
        if m:
            return m.group(1) + '[]'
        m = re.match(r'^new\s+(byte|short|int|long|float|double|char|boolean)\s*\[', rhs)
        if m:
            return m.group(1) + '[]'
        return None
    m = re.match(r'^\(([A-Za-z_$][\w$.\[\]]*(?:<[^>]*>)?)\)\s*', rhs)
    if m and ' ' not in m.group(1):
        return m.group(1)
    if rhs.startswith('"'):
        return 'String'
    if rhs in ('true', 'false'):
        return 'boolean'
    if re.match(r'^-?\d+[lL]?$', rhs):
        return 'long' if rhs[-1] in 'lL' else 'int'
    if re.match(r'^-?\d+\.\d+', rhs):
        return 'double' if 'f' not in rhs[-2:].lower() else 'float'
    if re.match(r'^this\.([A-Za-z_$][\w$]*)$', rhs):
        nm = re.match(r'^this\.([A-Za-z_$][\w$]*)$', rhs).group(1)
        return lookup_field(current_cls, nm) if nm in fields else None
    if re.match(r'^[A-Za-z_$][\w$]*$', rhs):
        if rhs in fields:
            return jtype(fields[rhs])
        return None
    m = re.match(r'^([A-Za-z_$][\w$]*)\.([A-Za-z_$][\w$]*)$', rhs)
    if m:
        base, fld = m.group(1), m.group(2)
        if base in fields:
            t = jtype(fields[base])
            c = to_internal(t)
            if c in idx:
                return lookup_field(c, fld)
        return None
    return None


resolved = {}
unresolved = 0
for f, names in undef.items():
    txt = f.read_text(encoding='utf-8', errors='replace')
    pm = re.search(r'^package\s+([\w.]+)\s*;', txt, re.M)
    pkg = pm.group(1) if pm else ''
    stem = f.stem
    current_cls = (pkg.replace('.', '/') + '/' + stem) if pkg else stem
    cls = idx.get(current_cls)
    fields = cls['f'] if cls else {}
    for nm in names:
        # find first simple assignment statement RHS
        m = re.search(r'(?m)^[ \t]*' + re.escape(nm) + r'[ \t]*=[ \t]*(.*?);[ \t]*$', txt)
        if not m:
            unresolved += 1
            continue
        ty = infer(m.group(1), fields)
        if ty:
            resolved.setdefault(f, {})[nm] = ty
        else:
            unresolved += 1

print('resolved vars:', sum(len(v) for v in resolved.values()), 'unresolved:', unresolved, 'files:', len(resolved))
bytype = collections.Counter()
for v in resolved.values():
    for ty in v.values():
        bytype[ty] += 1
print(bytype.most_common(15))
Path(root / 'work' / 'deobf' / 'inferred_types.json').write_text(json.dumps({str(k): v for k, v in resolved.items()}, ensure_ascii=False, indent=0), encoding='utf-8')
