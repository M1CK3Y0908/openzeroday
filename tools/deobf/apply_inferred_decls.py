import json
import re
from pathlib import Path

root = Path(r'F:\Projects\openzeroday')
src = root / 'work' / 'buildcheck2' / 'src'
inf = json.loads((root / 'work' / 'deobf' / 'inferred_types.json').read_text(encoding='utf-8'))

DEFAULT = {'int': '0', 'long': '0L', 'short': '(short)0', 'byte': '(byte)0', 'char': "'\\u0000'",
           'float': '0.0F', 'double': '0.0D', 'boolean': 'false'}


def default_for(ty):
    return DEFAULT.get(ty, 'null')


def find_header(lines, idx):
    h = idx - 1
    while h >= 0:
        if re.match(r'^   \S.*\{\s*$', lines[h]):
            return h
        h -= 1
    return -1


def after_super(lines, h):
    """return index just after the header, or after a leading super/this call statement"""
    i = h + 1
    # skip blank/comment lines
    j = i
    while j < len(lines) and lines[j].strip() == '':
        j += 1
    if j < len(lines) and re.match(r'^\s*(super|this)\s*\(', lines[j]):
        depth = 0
        k = j
        while k < len(lines):
            for ch in lines[k]:
                if ch == '(':
                    depth += 1
                elif ch == ')':
                    depth -= 1
            if depth <= 0 and lines[k].rstrip().endswith(';'):
                return k + 1
            k += 1
        return k + 1
    return i


inserted = 0
succ_files = 0
for fstr, mapping in inf.items():
    f = Path(fstr)
    lines = f.read_text(encoding='utf-8', errors='replace').split('\n')
    inserts = []
    for var, ty in mapping.items():
        # find first usage
        ui = -1
        for i, l in enumerate(lines):
            if re.search(r'(?<![\w$.])' + re.escape(var) + r'(?![\w$])', l) and not re.match(r'^\s*(?:public|private|protected|static)', l):
                ui = i
                break
        if ui < 0:
            continue
        h = find_header(lines, ui)
        if h < 0:
            continue
        pos = after_super(lines, h)
        inserts.append((pos, '      ' + ty + ' ' + var + ' = ' + default_for(ty) + ';'))
    if not inserts:
        continue
    # dedupe identical (pos, decl)
    ins = sorted(set(inserts), reverse=True)
    for pos, decl in ins:
        lines.insert(pos, decl)
        inserted += 1
    f.write_text('\n'.join(lines), encoding='utf-8')
    succ_files += 1

print('declarations inserted:', inserted, 'files:', succ_files)
