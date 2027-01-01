import sys,zipfile,json,collections,time
from pathlib import Path
sys.path.insert(0,'tools/deobf')
from rd_decrypt_classfile import ClassFile, member_refs
z=zipfile.ZipFile('work/B02/ZeroDay.jar')
seeds={}
sp = Path('work/deobf/rd/seed/seeds2.tsv') if Path('work/deobf/rd/seed/seeds2.tsv').exists() else Path('work/deobf/rd/seed/seeds.tsv')
for l in sp.read_text(encoding='utf-8').splitlines()[1:]:
 if l.strip():
  p=l.split('\t'); seeds[p[0]]=p[6]
jmap=set()
jp = Path('work/deobf/rd/decrypt/j_all2.jsonl') if Path('work/deobf/rd/decrypt/j_all2.jsonl').exists() else Path('work/deobf/rd/decrypt/j_all.jsonl')
for l in jp.open(encoding='utf-8'):
 if l.strip(): jmap.add(json.loads(l)['class'])
valid=[c for c,v in seeds.items() if v=='VALID' and c in jmap]
sitekeys=set()
for i,l in enumerate(Path('work/deobf/rd/inventory/invokedynamic_all.tsv').open(encoding='utf-8')):
 if i==0: continue
 p=l.rstrip('\n').split('\t')
 if len(p)>=16 and p[15]=='c_indy_string': sitekeys.add((p[0],p[1],p[2]))
t0=time.time()
methods={}; cfmap={}; names={}
for cls in valid:
 cf=ClassFile(z.read(cls+'.class')); cfmap[cls]=cf
 for m in cf.methods:
  if m.code is not None and m.name not in ('<clinit>','$jnicClinit'):
   methods[(cls,m.name,m.descriptor)]=m
# direct resolution (owner exact; super chain cache)
def resolve(cls,name,desc):
 cur=cls; seen=set()
 while cur and cur not in seen:
  seen.add(cur); k=(cur,name,desc)
  if k in methods: return k
  if cur not in cfmap: return None
  s=cfmap[cur].super_class; cur=cfmap[cur].class_name(s) if s else None
 return None
callers=collections.defaultdict(set); callees=collections.defaultdict(set)
for key,m in methods.items():
 cls=key[0]; cf=cfmap[cls]
 for pc,mn,owner,name,desc in member_refs(cf,m):
  if not mn.startswith('invoke'): continue
  if not owner.startswith('zeroday/'): continue
  tk=resolve(owner,name,desc)
  if tk:
   callers[tk].add(key); callees[key].add(tk)
closure=set(sitekeys)
q=list(sitekeys)
while q:
 k=q.pop()
 for c in callers.get(k,()):
  if c not in closure: closure.add(c); q.append(c)
print('valid classes',len(valid),'all methods',len(methods),'site methods',len(sitekeys),'callers closure',len(closure),'secs',round(time.time()-t0,1))
# Also callees reachable from site methods (forward) not necessarily in closure
fwd=set(sitekeys); q=list(sitekeys)
while q:
 k=q.pop()
 for c in callees.get(k,()):
  if c not in fwd: fwd.add(c); q.append(c)
print('forward closure from site methods',len(fwd))
# target parameter callers: how many methods outside closure call into closure?
incoming=set()
for k in closure: incoming.update(callers.get(k,()))
print('incoming to closure (incl closure)',len(incoming),'outside',len(incoming-closure))
print('closure with indy sites',len(closure & sitekeys))
Path('work/deobf/rd/app_sites').mkdir(parents=True, exist_ok=True)
with open('work/deobf/rd/app_sites/reverse_closure.tsv','w',encoding='utf-8',newline='\n') as f:
    for k in sorted(closure):
        f.write('\t'.join(k)+'\n')
