import re
from pathlib import Path

root = Path(r'F:\Projects\openzeroday')
wsrc = root / 'work' / 'stubsrc'
log = (root / 'work' / 'stub_javac.log').read_text(encoding='utf-8', errors='replace').splitlines()

missing = set()  # FQN

# pattern: package X does not exist  -> find type from code line
for i, l in enumerate(log):
    m = re.search(r': error: package ([\w.]+) does not exist', l)
    if m and i + 1 < len(log):
        pkg = m.group(1)
        code = log[i + 1]
        for mm in re.finditer(re.escape(pkg) + r'\.([A-Za-z_$][\w$]*)', code):
            missing.add(pkg + '.' + mm.group(1))

# pattern: cannot find symbol ... symbol: class X ... location: package Y
for i, l in enumerate(log):
    if ': error: cannot find symbol' in l:
        blk = log[i:i + 8]
        sym = None
        loc = None
        for b in blk:
            mm = re.match(r'\s*symbol:\s+class\s+([A-Za-z_$][\w$]*)', b)
            if mm:
                sym = mm.group(1)
            mm = re.match(r'\s*location:\s+package\s+([\w.]+)', b)
            if mm:
                loc = mm.group(1)
        if sym and loc:
            missing.add(loc + '.' + sym)
        # location: class X -> nested class handled separately if present

print('missing types discovered:', len(missing))
for fqn in sorted(missing)[:15]:
    print('  ', fqn)

made = 0
for fqn in sorted(missing):
    pkg, _, simple = fqn.rpartition('.')
    if not pkg:
        continue
    d = wsrc / pkg.replace('.', '/')
    f = d / (simple + '.java')
    if f.exists():
        continue
    d.mkdir(parents=True, exist_ok=True)
    f.write_text('package ' + pkg + ';\n\n// stub for a type missing from the classpath\npublic class ' + simple + ' {\n   public ' + simple + '() {\n   }\n}\n', encoding='utf-8')
    made += 1
print('stub types generated:', made)
