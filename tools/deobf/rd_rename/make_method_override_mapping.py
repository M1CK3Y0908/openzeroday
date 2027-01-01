"""Fifth rename batch: whole javac override/hide groups.

Reads work/deobf/rd/rename/override_groups.tsv (from rd_rename_DumpGroups /
javac Elements.overrides/hides on the current tree) and assigns ONE new E3 name
per eligible group. Groups with any forbidden member (external ref, reflection
file, meaningful action, external/Object/native/string/annotation contract,
main/serialization/common name, or already-E3 member) are skipped whole.
"""
import json, collections, sys, zipfile
from pathlib import Path
sys.path.insert(0, 'tools/deobf')
from rd_decrypt_classfile import ClassFile

INV = Path('work/deobf/rd/rename_cur2')
OUT = Path('work/deobf/rd/rename')
FORBID = {'main', 'readObject', 'writeObject', 'readResolve', 'writeReplace',
          'toString', 'hashCode', 'equals', 'compareTo', 'run', 'call'}
FORBID_REASONS = {'overrides_external', 'overrides_object_method', 'native_method',
                  'name_in_string_literals', 'Expose_annotation', 'SerializedName_annotation'}
import re
E3 = re.compile(r'^(RestoredClass\d+|RestoredInterface\d+|RestoredEnum\d+|restoredField\d+|restoredMethod\d+|localValue\d+|methodParam\d+|caughtException\d+|resourceValue\d+|TypeArg\d+|restoredFieldSecond\d+|restoredMethodSecond\d+|RestoredClassSecond\d+|RestoredInterfaceSecond\d+)$')

methods = collections.defaultdict(list); mby = {}
for l in (INV / 'symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] == 'METHOD':
        methods[(d['name'], d['desc'])].append(d); mby[d['key']] = d
hard = {}; actions = {}
for l in (INV / 'contract_candidates.jsonl').open(encoding='utf-8'):
    d = json.loads(l); hard[d['key']] = set(d.get('reasons') or [])
for l in (INV / 'candidate_actions.jsonl').open(encoding='utf-8'):
    d = json.loads(l); actions[d['key']] = d['action']
refl = set(json.loads(l)['file'] for l in (INV / 'reflection_sites.jsonl').open(encoding='utf-8') if l.strip())

decl = collections.defaultdict(set)
for d in mby.values():
    decl[(d['ownerBinary'], d['name'], d['desc'])].add(d['key'])
zf = zipfile.ZipFile('work/B02/ZeroDay.jar'); sc = {}
def supers(dotted):
    if dotted in sc: return sc[dotted]
    out = []
    try:
        cf = ClassFile(zf.read(dotted.replace('.', '/') + '.class'))
        if cf.super_class: out.append(cf.class_name(cf.super_class).replace('/', '.'))
        for i in cf.interfaces: out.append(cf.class_name(i).replace('/', '.'))
    except Exception:
        pass
    sc[dotted] = out; return out
def allsup(x):
    r = set(); st = [x]
    while st:
        y = st.pop()
        if y in r: continue
        r.add(y); st.extend(supers(y))
    return r
extM = set()
for l in Path('work/deobf/rd/external_xrefs.tsv').read_text(encoding='utf-8').splitlines():
    p = l.split('\t')
    if p[0] != 'M': continue
    for o in allsup(p[1].replace('/', '.')):
        extM.update(decl.get((o, p[2], p[3]), ()))

groups = collections.defaultdict(list)
for l in (OUT / 'override_groups.tsv').open(encoding='utf-8'):
    gid, key, name, desc, file = l.rstrip('\n').split('\t')
    groups[gid].append((key, name, desc, file))

# Only remaining non-E3 groups; every member must be eligible.
eligible = {}; kept = collections.Counter()
for gid, members in groups.items():
    if any(E3.match(n) for _, n, _, _ in members):
        kept['already_e3_group'] += len(members); continue
    ok = True; why = None
    for key, name, desc, file in members:
        r = hard.get(key, set()); ac = actions.get(key)
        if name in FORBID: ok = False; why = 'name'; break
        if key in extM: ok = False; why = 'ext'; break
        if file in refl: ok = False; why = 'reflection'; break
        if ac == 'KEEP_MEANINGFUL_HINT': ok = False; why = 'meaningful'; break
        if r & FORBID_REASONS: ok = False; why = 'contract_forbidden'; break
        if r - {'overrides_supertype'}: ok = False; why = 'other_reason'; break
    if ok:
        eligible[gid] = members
    else:
        kept[why or 'skip'] += len(members)

mapping = []
for i, (gid, members) in enumerate(sorted(eligible.items()), 1):
    new = 'restoredMethodThird%05d' % i
    for key, name, desc, file in members:
        mapping.append((key, new, name, desc, gid))
(OUT / 'method_override_mapping.tsv').write_text('\n'.join(m[0] + '\t' + m[1] for m in mapping) + '\n', encoding='utf-8')
with (OUT / 'method_override_mapping_debug.tsv').open('w', encoding='utf-8', newline='\n') as f:
    f.write('key\tnew\told_name\tdesc\tgroup\n')
    for m in mapping: f.write('\t'.join(m) + '\n')
print('eligible groups', len(eligible), 'methods', len(mapping))
print('kept', kept.most_common(12))
print('extM keys', len(extM))
