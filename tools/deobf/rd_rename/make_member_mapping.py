"""Generate a conservative second-batch mapping for internal-only types/fields/methods.

Excludes:
  - every symbol in contract_candidates.jsonl with bucket KEEP_CONTRACT_CANDIDATE
    (overrides, native, enum constants, SerializedName/Expose, hides supertype,
     name in string literals, etc.)
  - every type referenced by bytecode outside zeroday/ (external JAR xrefs)
  - every field/method whose name+desc is referenced externally
  - enum/annotation types and types holding native methods (already hard contract)
  - reflection-holder classes: we do not rename types/members declared in files
    that contain a reflection site (conservative, pending string resolution)
  - all type params, locals, params (already handled or KEEP)
Only top-level CLASS/INTERFACE types, FIELD (non-enum), METHOD (non-ctor) are candidates.
"""
import json, re, collections
from pathlib import Path

ROOT = Path('.')
ren = ROOT / 'work/deobf/rd/rename'
# external xrefs
ext_types = set(); ext_fields = set(); ext_methods = set()
for l in (ROOT / 'work/deobf/rd/external_xrefs.tsv').read_text(encoding='utf-8').splitlines():
    p = l.split('\t')
    if p[0] == 'T': ext_types.add(p[1].replace('/', '.'))
    elif p[0] == 'F': ext_fields.add((p[2], p[3]))       # name, desc (conservative global)
    elif p[0] == 'M': ext_methods.add((p[2], p[3]))

hard = {}   # key -> set(reasons)
for l in (ren / 'contract_candidates.jsonl').open(encoding='utf-8'):
    if not l.strip(): continue
    d = json.loads(l)
    reasons = set(d.get('reasons') or [])
    # Exclude every contract-like reason except the two informational-only ones
    # that the Apply contract gate itself allows ($-flattened top-level names and
    # classes extending an external supertype; the external supertype name is not
    # a reference to this class).
    if d.get('bucket') == 'KEEP_CONTRACT_CANDIDATE' or (reasons - {'dollar_in_type_name', 'has_external_supertype'}):
        hard[d['key']] = reasons

actions = {}
for l in (ren / 'candidate_actions.jsonl').open(encoding='utf-8'):
    if not l.strip(): continue
    d = json.loads(l)
    actions[d['key']] = d.get('action')

# Any method whose name+descriptor is declared more than once in the source is a
# potential override/implementation group (javac/inventory may not flag all of
# them; Apply rejects mixed group targets). Keep those untouched.
method_sig_count = collections.Counter()
for l in (ren / 'symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] == 'METHOD':
        method_sig_count[(d['name'], d.get('desc'))] += 1

# reflection-holder files
refl_files = set()
for l in (ren / 'reflection_sites.jsonl').open(encoding='utf-8'):
    if l.strip():
        d = json.loads(l); refl_files.add(d['file'])

# native holder types (also in hard)
native_types = set()
summary = json.loads((ren / 'summary.json').read_text(encoding='utf-8'))

cand = []
counts = collections.Counter(); keep = collections.Counter()
i_type = i_field = i_method = 0
for l in (ren / 'symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l)
    kind = d['kind']; key = d['key']; name = d['name']
    if kind not in ('CLASS', 'INTERFACE', 'FIELD', 'METHOD'):
        continue
    if actions.get(key) != 'RENAME_LIKELY':
        keep['action:' + str(actions.get(key))] += 1
        continue
    if kind == 'FIELD' and d.get('isEnumConstant'):
        keep['enum_field'] += 1; continue
    if d.get('file') in refl_files:
        keep['reflection_holder_file'] += 1; continue
    reasons = hard.get(key)
    if reasons:
        keep['hard_contract:' + ','.join(sorted(reasons))] += 1; continue
    if kind in ('CLASS', 'INTERFACE'):
        if d.get('isEnum') or d.get('isAnnotation'):
            keep['enum_or_annotation_type'] += 1; continue
        if d['binaryName'] in ext_types:
            keep['external_type_ref'] += 1; continue
        i_type += 1
        new = ('RestoredInterface%04d' % i_type) if kind == 'INTERFACE' else ('RestoredClass%04d' % i_type)
        counts['type'] += 1
    elif kind == 'FIELD':
        if (name, d.get('desc')) in ext_fields:
            keep['external_field_ref'] += 1; continue
        i_field += 1
        new = 'restoredField%06d' % i_field
        counts['field'] += 1
    elif kind == 'METHOD':
        if method_sig_count[(name, d.get('desc'))] > 1:
            keep['shared_method_signature_potential_override'] += 1
            continue
        if (name, d.get('desc')) in ext_methods:
            keep['external_method_ref'] += 1; continue
        i_method += 1
        new = 'restoredMethod%06d' % i_method
        counts['method'] += 1
    cand.append((key, new, kind, name, d.get('file'), d.get('line')))

out = ren / 'member_mapping.tsv'
out.write_text('\n'.join(k + '\t' + n for k, n, *_ in cand) + '\n', encoding='utf-8')
print('mapped candidates', len(cand), dict(counts))
print('kept top:', keep.most_common(25))
print('reflection holder files', len(refl_files))
(ren / 'member_mapping_debug.tsv').write_text('\n'.join('\t'.join(map(str, x)) for x in cand) + '\n', encoding='utf-8')
