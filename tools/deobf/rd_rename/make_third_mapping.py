"""Third rename batch: remaining conservative fields + a few internal types.

Uses the fresh inventory on the current tree (rename_cur). External contract is
matched by owner (current unrenamed class name), with superclass/interface
resolution for inherited fields, instead of the earlier over-conservative
global name+desc matching. Methods are not renamed in this batch (almost all
remaining candidates are override-group members).
"""
import json, re, collections, sys, zipfile
from pathlib import Path
sys.path.insert(0, 'tools/deobf')
from rd_decrypt_classfile import ClassFile

INV = Path('work/deobf/rd/rename_cur')
OUTDIR = Path('work/deobf/rd/rename')
E3 = re.compile(r'^(RestoredClass\d+|RestoredInterface\d+|RestoredEnum\d+|restoredField\d+|restoredMethod\d+|localValue\d+|methodParam\d+|caughtException\d+|resourceValue\d+|TypeArg\d+)$')

def is_e3(n):
    return bool(E3.match(n))

# External xrefs from the original JAR (old names; unrenamed source classes still have old names)
extT = set(); extF = []; extM = []
for l in Path('work/deobf/rd/external_xrefs.tsv').read_text(encoding='utf-8').splitlines():
    p = l.split('\t')
    if p[0] == 'T': extT.add(p[1].replace('/', '.'))
    elif p[0] == 'F': extF.append((p[1].replace('/', '.'), p[2], p[3]))
    elif p[0] == 'M': extM.append((p[1].replace('/', '.'), p[2], p[3]))

# Current field declarations by owner (current names)
decl_fields = set()
for l in (INV / 'symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] == 'FIELD':
        decl_fields.add((d.get('ownerBinary') or '', d['name'], d['desc']))

# Resolve external field refs through superclass/interface chain in the original JAR.
zf = zipfile.ZipFile('work/B02/ZeroDay.jar')
supertypes = {}
def supers(internal):
    if internal in supertypes: return supertypes[internal]
    out = []
    try:
        cf = ClassFile(zf.read(internal + '.class'))
        if cf.super_class: out.append(cf.class_name(cf.super_class).replace('/', '.'))
        for i in cf.interfaces: out.append(cf.class_name(i).replace('/', '.'))
    except Exception:
        pass
    supertypes[internal] = out
    return out

def collect_supers(dotted):
    out = []; stack = [dotted]; seen = set()
    while stack:
        x = stack.pop()
        if x in seen: continue
        seen.add(x); out.append(x)
        stack.extend(supers(x.replace('.', '/')))
    return out

extF_resolved = set()
for owner, name, desc in extF:
    for o in collect_supers(owner):
        if (o, name, desc) in decl_fields:
            extF_resolved.add((o, name, desc))
            break

hard = {}; bucket = {}
for l in (INV / 'contract_candidates.jsonl').open(encoding='utf-8'):
    d = json.loads(l); bucket[d['key']] = d['bucket']; hard[d['key']] = set(d.get('reasons') or [])
actions = {}
for l in (INV / 'candidate_actions.jsonl').open(encoding='utf-8'):
    d = json.loads(l); actions[d['key']] = d['action']
refl = set()
for l in (INV / 'reflection_sites.jsonl').open(encoding='utf-8'):
    if l.strip(): refl.add(json.loads(l)['file'])

# Shared method signatures (potential override groups) - not used since methods are skipped.
sig = collections.Counter()
for l in (INV / 'symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] == 'METHOD': sig[(d['name'], d['desc'])] += 1

cand = []; counts = collections.Counter(); iT = iF = iM = 0
for l in (INV / 'symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l); k = d['kind']; key = d['key']; n = d['name']; f = d.get('file'); owner = d.get('binaryName') if k in ('CLASS', 'INTERFACE') else (d.get('ownerBinary') or '')
    if k not in ('CLASS', 'INTERFACE', 'FIELD'):
        continue
    if is_e3(n):
        counts[(k, 'already_e3')] += 1; continue
    if actions.get(key) != 'RENAME_LIKELY':
        counts[(k, 'action:' + str(actions.get(key)))] += 1; continue
    if bucket.get(key) == 'KEEP_CONTRACT_CANDIDATE':
        counts[(k, 'KEEP_CONTRACT')] += 1; continue
    if f in refl:
        counts[(k, 'reflection_file')] += 1; continue
    reasons = hard.get(key, set()) - {'dollar_in_type_name', 'has_external_supertype'}
    if reasons:
        counts[(k, 'other_contract')] += 1; continue
    if k in ('CLASS', 'INTERFACE'):
        if owner in extT:
            counts[(k, 'ext_type')] += 1; continue
        iT += 1
        new = ('RestoredInterfaceSecond%04d' % iT) if k == 'INTERFACE' else ('RestoredClassSecond%04d' % iT)
    else:
        if (owner, n, d.get('desc')) in extF_resolved:
            counts[(k, 'ext_field')] += 1; continue
        if n == 'serialVersionUID':
            counts[(k, 'serialVersionUID')] += 1; continue
        iF += 1
        new = 'restoredFieldSecond%05d' % iF
    cand.append((key, new))

(OUTDIR / 'third_mapping.tsv').write_text('\n'.join(k + '\t' + n for k, n in cand) + '\n', encoding='utf-8')
with (OUTDIR / 'third_mapping_debug.tsv').open('w', encoding='utf-8', newline='\n') as f:
    for k, n in cand:
        f.write(k + '\t' + n + '\n')
print('candidates', len(cand), 'types', iT, 'fields', iF)
print('kept counts', counts.most_common(20))
print('extF raw', len(extF), 'resolved', len(extF_resolved))
