"""Fourth rename batch: rename eligible internal override groups as whole groups.

Uses the fresh inventory on the 1,832-literal tree (rename_cur; third batch only
renamed fields, so method keys are unchanged). An internal override group is
eligible only when every declaration sharing (name,desc):
  - is not externally referenced (resolved through superclasses/interfaces),
  - is not in a reflection-holder file,
  - has no external/Object/native/string-literal/annotation contract reason,
  - has no KEEP_MEANINGFUL_HINT action (already-readable names stay),
  - has no reason other than overrides_supertype (internal override);
and the group name is not main/serialization/common entry names.
All members of a group get ONE new E3 name, so Apply's override propagation
cannot conflict. Unrelated classes sharing name+desc also get the same name.
"""
import json, collections, sys, zipfile
from pathlib import Path
sys.path.insert(0, 'tools/deobf')
from rd_decrypt_classfile import ClassFile

INV = Path('work/deobf/rd/rename_cur')
OUT = Path('work/deobf/rd/rename')
FORBID = {'main', 'readObject', 'writeObject', 'readResolve', 'writeReplace',
          'toString', 'hashCode', 'equals', 'compareTo', 'run', 'call'}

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

# resolve external method refs through original JAR hierarchy to all declarations
decl = collections.defaultdict(set)
for d in mby.values():
    decl[(d['ownerBinary'], d['name'], d['desc'])].add(d['key'])
zf = zipfile.ZipFile('work/B02/ZeroDay.jar'); supcache = {}
def supers(dotted):
    if dotted in supcache: return supcache[dotted]
    out = []
    try:
        cf = ClassFile(zf.read(dotted.replace('.', '/') + '.class'))
        if cf.super_class: out.append(cf.class_name(cf.super_class).replace('/', '.'))
        for i in cf.interfaces: out.append(cf.class_name(i).replace('/', '.'))
    except Exception:
        pass
    supcache[dotted] = out; return out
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

FORBID_REASONS = {'overrides_external', 'overrides_object_method', 'native_method',
                  'name_in_string_literals', 'Expose_annotation', 'SerializedName_annotation'}

eligible = {}; kept = collections.Counter(); total_candidates = 0
for (name, desc), ds in methods.items():
    if name.startswith('<') or name in FORBID:
        kept['name:' + name] += len(ds); continue
    ok = True; why = None
    for d in ds:
        r = hard.get(d['key'], set()); ac = actions.get(d['key'])
        if d['key'] in extM: ok = False; why = 'ext'; break
        if d['file'] in refl: ok = False; why = 'reflection'; break
        if ac == 'KEEP_MEANINGFUL_HINT': ok = False; why = 'meaningful'; break
        if r & FORBID_REASONS: ok = False; why = 'contract_forbidden'; break
        # Conservative: do not touch any method participating in a source
        # override group (including covariant/bridge groups that share only
        # erased descriptors); those stay for a later group-aware batch.
        if 'overrides_supertype' in r: ok = False; why = 'internal_override'; break
        if r - {'overrides_supertype'}: ok = False; why = 'other_reason'; break
    if ok:
        eligible[(name, desc)] = ds; total_candidates += len(ds)
    else:
        kept[why or 'skip'] += len(ds)

mapping = []
for i, ((name, desc), ds) in enumerate(sorted(eligible.items()), 1):
    new = 'restoredMethodSecond%05d' % i
    for d in ds:
        mapping.append((d['key'], new, name, desc))
(OUT / 'method_noneoverride_mapping.tsv').write_text('\n'.join(m[0] + '\t' + m[1] for m in mapping) + '\n', encoding='utf-8')
with (OUT / 'method_noneoverride_mapping_debug.tsv').open('w', encoding='utf-8', newline='\n') as f:
    f.write('key\tnew\told_name\tdesc\n')
    for m in mapping: f.write('\t'.join(m) + '\n')
print('eligible groups', len(eligible), 'methods', len(mapping), 'names', len({m[1] for m in mapping}))
print('kept', kept.most_common(15))
print('extM keys', len(extM))
