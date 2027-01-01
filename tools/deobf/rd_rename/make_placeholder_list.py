"""Write work/deobf/rd/placeholder_classes.txt: JAR zeroday classes with no source declaration."""
import json, zipfile
from pathlib import Path

decl = set()
for l in Path('work/deobf/rd/rename/symbols.jsonl').open(encoding='utf-8'):
    d = json.loads(l)
    if d['kind'] in ('CLASS', 'INTERFACE', 'ENUM', 'ANNOTATION_TYPE'):
        decl.add(d['binaryName'])
z = zipfile.ZipFile('work/B02/ZeroDay.jar')
jar = set(n[:-6].replace('/', '.') for n in z.namelist() if n.startswith('zeroday/') and n.endswith('.class'))
extra = sorted(jar - decl)
Path('work/deobf/rd/placeholder_classes.txt').write_text('\n'.join(x.replace('.', '/') for x in extra) + '\n', encoding='utf-8')
print('placeholder classes', len(extra))
