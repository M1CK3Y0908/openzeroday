"""Independent equality check: apply the materialized literals to files from var_src,
then compare byte-for-byte with src_var_strings."""
import sys, csv, json, collections
from pathlib import Path
sys.path.insert(0, 'tools/deobf')
import rd_materialize_app_sites as M

base = Path('work/deobf/rd/rename/var_src')
new = Path('work/deobf/rd/src_var_strings')
rows = list(csv.DictReader(open('work/deobf/rd/app_sites/materialized.tsv', encoding='utf-8'), delimiter='\t'))
# Need original ordinal for each materialized row: materialized.tsv lacks it! Reconstruct by matching (class,method,desc,pc) in concrete_sites.
conc = {(r['class'], r['method'], r['desc'], r['pc']): r for r in csv.DictReader(open('work/deobf/rd/app_sites/propagated_sites.tsv', encoding='utf-8'), delimiter='\t')}
helpers = {}
for l in open('work/deobf/rd/decrypt/j_all.jsonl', encoding='utf-8'):
    if l.strip():
        d = json.loads(l); helpers[d['class']] = (d.get('helper') or {}).get('method')
mlines = {}
for l in open('work/deobf/rd/rename/symbols.jsonl', encoding='utf-8'):
    d = json.loads(l)
    if d.get('kind') in ('METHOD', 'CONSTRUCTOR'): mlines[d['key']] = (d['line'], d['file'])
groups = collections.defaultdict(list)
for r in rows:
    groups[(r['class'], r['method'], r['desc'])].append(r)
files = {}
changed_files = set()
for (cls, meth, desc), rs in groups.items():
    if meth == '<init>':
        line, file = mlines['C:%s#%s' % (cls.replace('/', '.'), desc)]
        mname = cls.rsplit('/', 1)[-1]
    else:
        line, file = mlines['M:%s#%s%s' % (cls.replace('/', '.'), meth, desc)]
        mname = meth
    if file not in files:
        files[file] = (base / file).read_text(encoding='utf-8')
    text = files[file]
    body = M.find_body(text, line, mname)
    calls = [c for c in M.helper_calls(text, body[0], body[1], helpers[cls]) if c[2] == 2]
    edits = []
    for r in rs:
        cr = conc[(cls, meth, desc, r['pc'])]
        s, e, argc = calls[int(cr['ordinal'])]
        assert argc == 2
        edits.append((s, e, M.java_literal(r['text'])))
    for s, e, lit in sorted(edits, key=lambda x: -x[0]):
        text = text[:s] + lit + text[e:]
    files[file] = text
    changed_files.add(file)
bad = 0
for file, expected in files.items():
    actual = (new / file).read_text(encoding='utf-8')
    if expected != actual:
        bad += 1; print('MISMATCH', file)
print('checked files', len(files), 'mismatches', bad, 'sites', len(rows))
# count all changed files/lines via simple diff of line lists
import difflib
changed = 0; add = 0; rem = 0
for file in sorted((base).rglob('zeroday/*.java')):
    rel = file.relative_to(base)
    a = file.read_text(encoding='utf-8').splitlines()
    b = (new / rel).read_text(encoding='utf-8').splitlines()
    if a != b:
        changed += 1
        for line in difflib.unified_diff(a, b, lineterm=''):
            if line.startswith('+') and not line.startswith('+++'): add += 1
            if line.startswith('-') and not line.startswith('---'): rem += 1
print('changed files', changed, 'diff added lines', add, 'diff removed lines', rem)
