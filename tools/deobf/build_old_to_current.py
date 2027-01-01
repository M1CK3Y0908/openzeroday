"""Compose old (pre-var/member rename) symbol names -> current final names.

Used to build an ASM Remapper for restoring stub bodies from the original JAR
in current E3 naming. Inputs are the tracked/reproducible mapping stages.
"""
import json, re, zipfile
from pathlib import Path

R = Path('work/deobf/rd')
member = json.load(open(R/'rename/member_src/mapping_effective.json', encoding='utf-8'))
third = json.load(open(R/'rename/third_src/mapping_effective.json', encoding='utf-8'))
m2 = json.load(open(R/'rename/method2_src/mapping_effective.json', encoding='utf-8'))
m3 = json.load(open(R/'rename/method3b_src/mapping_effective.json', encoding='utf-8'))

# old type dotted -> current dotted
type_map = {}
for k, v in member.items():
    if not k.startswith('T:'): continue
    old = k[2:]
    pkg = old.rsplit('.', 1)[0] if '.' in old else ''
    new = (pkg + '.' + v) if pkg else v
    type_map[old] = new
# all JAR class internals -> current internals
zf = zipfile.ZipFile('work/B02/ZeroDay.jar')
old_internal_to_cur = {}
for n in zf.namelist():
    if not n.endswith('.class') or n.startswith('META-INF/'): continue
    old_int = n[:-6]
    old_dot = old_int.replace('/', '.')
    cur_dot = type_map.get(old_dot, old_dot)
    old_internal_to_cur[old_int] = cur_dot.replace('.', '/')

def translate_desc(d):
    def rep(m):
        oi = m.group(1)
        return 'L' + old_internal_to_cur.get(oi, oi) + ';'
    return re.sub(r'L([^;]+);', rep, d)

def cur_owner(old_owner):
    return type_map.get(old_owner, old_owner)

def after_member_key(k):
    if k.startswith('F:'):
        body = k[2:]
        owner, rest = body.split('#', 1)
        name, desc = rest.split(':', 1)
        return 'F:' + cur_owner(owner) + '#' + member.get(k, name) + ':' + translate_desc(desc)
    if k.startswith('M:'):
        body = k[2:]
        owner, rest = body.split('#', 1)
        name, desc = rest.split('(', 1)
        desc = '(' + desc
        return 'M:' + cur_owner(owner) + '#' + member.get(k, name) + translate_desc(desc)
    raise ValueError(k)

old_methods = {}; old_fields = {}
for l in open(R/'rename/symbols.jsonl', encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] == 'METHOD': old_methods[d['key']] = d
    elif d['kind'] == 'FIELD': old_fields[d['key']] = d

field_map = {}; method_map = {}
for k in old_fields:
    k1 = after_member_key(k)
    field_map[k] = third.get(k1, k1.split('#', 1)[1].split(':', 1)[0])
for k in old_methods:
    k1 = after_member_key(k)
    name1 = k1.split('#', 1)[1].split('(', 1)[0]
    name2 = m2.get(k1, name1)
    k2 = 'M:' + k1[2:].split('#', 1)[0] + '#' + name2 + '(' + k1.split('(', 1)[1]
    name3 = m3.get(k2, name2)
    method_map[k] = name3

# validate against current inventory keys
cur_methods = set(); cur_fields = set()
for l in open(R/'rename_cur2/symbols.jsonl', encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] == 'METHOD': cur_methods.add(d['key'])
    elif d['kind'] == 'FIELD': cur_fields.add(d['key'])
miss_m = []; miss_f = []
def cur_key_method(k):
    body = k[2:]; owner, rest = body.split('#', 1); name, desc = rest.split('(', 1)
    return 'M:' + cur_owner(owner) + '#' + method_map[k] + '(' + translate_desc(desc)
def cur_key_field(k):
    body = k[2:]; owner, rest = body.split('#', 1); name, desc = rest.split(':', 1)
    return 'F:' + cur_owner(owner) + '#' + field_map[k] + ':' + translate_desc(desc)
for k in old_methods:
    if cur_key_method(k) not in cur_methods: miss_m.append(k)
for k in old_fields:
    if cur_key_field(k) not in cur_fields: miss_f.append(k)
print('old methods', len(old_methods), 'miss current', len(miss_m))
print('old fields', len(old_fields), 'miss current', len(miss_f))
print('sample miss_m', miss_m[:3]); print('sample miss_f', miss_f[:3])
json.dump({'method': method_map, 'field': field_map, 'type': type_map}, open('work/deobf/old_to_current_maps.json', 'w', encoding='utf-8'))
