"""Repair known Vineflower int/boolean pseudo-cast artifacts in a trial tree.

Reads a javac.log, fixes lines with boolean-literal arithmetic assigned to
numeric variables and (boolean) casts of integer literals, and reverts files
that still contain other error categories to the current src version.
"""
import sys, re, collections
from pathlib import Path


def main():
    tree = Path(sys.argv[1]); srcdir = Path(sys.argv[2]); logpath = Path(sys.argv[3])
    text = logpath.read_text(encoding='utf-8', errors='replace')
    errs = collections.defaultdict(list)
    for l in text.splitlines():
        m = re.match(r'(.+?\.java):(\d+): error: (.*)', l)
        if not m:
            continue
        p = Path(m.group(1))
        if not p.is_absolute():
            p = Path.cwd() / p
        errs[p.name].append((int(m.group(2)), m.group(3)))
    stats = collections.Counter()
    for name, items in errs.items():
        tp = tree / name
        if not tp.exists():
            continue
        lines = tp.read_text(encoding='utf-8', errors='replace').splitlines(keepends=True)
        bad = False
        for ln, msg in items:
            if ln - 1 >= len(lines):
                bad = True
                continue
            line = lines[ln - 1]
            if re.search(r'boolean cannot be converted to (?:int|short|byte|long)', msg):
                new = re.sub(r'(?<![\w$])true(?![\w$])', '1', line)
                new = re.sub(r'(?<![\w$])false(?![\w$])', '0', new)
                if new != line:
                    lines[ln - 1] = new
                    stats['bool_literal_to_int'] += 1
                else:
                    bad = True
            elif 'int cannot be converted to boolean' in msg:
                new = re.sub(r'\(boolean\)\s*([01])(?![\w$])', r'\1', line)
                if new != line:
                    lines[ln - 1] = new
                    stats['boolean_cast_literal'] += 1
                else:
                    bad = True
            else:
                bad = True
        if bad:
            sp = srcdir / name
            tp.write_text(sp.read_text(encoding='utf-8', errors='ignore'), encoding='utf-8', newline='\n')
            stats['reverted_files'] += 1
        else:
            tp.write_text(''.join(lines), encoding='utf-8', newline='\n')
            stats['repaired_files'] += 1
    print('stats', stats)


if __name__ == '__main__':
    main()
