"""Add xrefs from the 17 JAR classes that have no source declarations (placeholder files).

The ASM scanner missed some references from these classes; use the independent
Python classfile reader as a fallback and append T/F/M rows to external_xrefs.tsv.
"""
import sys, zipfile, re
from pathlib import Path
sys.path.insert(0, 'tools/deobf')
from rd_decrypt_classfile import ClassFile, member_refs

zf = zipfile.ZipFile('work/B02/ZeroDay.jar')
rows = set()
for internal in Path('work/deobf/rd/placeholder_classes.txt').read_text(encoding='utf-8').split():
    cf = ClassFile(zf.read(internal + '.class'))
    descs = []
    if cf.super_class: rows.add('T\t' + cf.class_name(cf.super_class))
    for i in cf.interfaces: rows.add('T\t' + cf.class_name(i))
    for f in cf.fields: descs.append(f.descriptor)
    for m in cf.methods:
        descs.append(m.descriptor)
        for pc, mn, cls, name, desc in member_refs(cf, m):
            descs.append(desc)
            if cls.startswith('zeroday/'):
                if mn in ('getstatic','putstatic','getfield','putfield'):
                    rows.add('F\t%s\t%s\t%s' % (cls, name, desc))
                elif mn.startswith('invoke') or mn == 'invokedynamic':
                    rows.add('M\t%s\t%s\t%s' % (cls, name, desc))
    for d in descs:
        for m in re.finditer(r'Lzeroday/([A-Za-z0-9_$]+);', d):
            rows.add('T\tzeroday/' + m.group(1))
p = Path('work/deobf/rd/external_xrefs.tsv')
seen = set(p.read_text(encoding='utf-8').splitlines())
new = sorted(rows - seen)
with p.open('a', encoding='utf-8', newline='\n') as f:
    for r in new: f.write(r + '\n')
print('placeholder classes', len(Path('work/deobf/rd/placeholder_classes.txt').read_text().split()), 'new refs', len(new))
