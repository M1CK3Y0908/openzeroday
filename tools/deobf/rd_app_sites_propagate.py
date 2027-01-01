"""Interprocedural step: infer single-valued primitive parameter constants from call sites.

Strategy (monotone):
  1. Trace every method of every valid-seed class without parameter assumptions
     (except class seed static field) and collect concrete arguments at calls to
     other valid zeroday methods.
  2. For each target method/parameter slot, if all observed concrete values are
     identical, seed that slot for the next trace.
  3. Re-trace methods whose inferred inputs changed; repeat to fixpoint.
  4. Final trace of all methods with inferred inputs; collect/decrypt concrete
     invokedynamic String sites.

Only *unique* values are used: methods called with multiple different key values
are dynamic and are left unknown. This is still a static subset, not full
coverage; <clinit> and string helpers are skipped.
"""
from __future__ import annotations
import sys, zipfile, json, time, collections
from pathlib import Path
from concurrent.futures import ProcessPoolExecutor

ROOT = Path('.')
JAR = ROOT / 'work/B02/ZeroDay.jar'
G = {}

def _load():
    if G:
        return
    sys.path.insert(0, 'tools/deobf')
    from rd_decrypt_classfile import ClassFile
    from rd_decrypt_eval import trace_method, _parse_params
    from rd_decrypt import decrypt_site
    G['ClassFile'] = ClassFile; G['trace_method'] = trace_method
    G['_parse_params'] = _parse_params; G['decrypt_site'] = decrypt_site
    G['seeds'] = {}
    seeds_path = ROOT / ('work/deobf/rd/seed/seeds2.tsv' if (ROOT / 'work/deobf/rd/seed/seeds2.tsv').exists() else 'work/deobf/rd/seed/seeds.tsv')
    for l in seeds_path.read_text(encoding='utf-8').splitlines()[1:]:
        if l.strip():
            p = l.split('\t'); G['seeds'][p[0]] = (p[1], int(p[5]), p[6])
    G['jmap'] = {}; G['j'] = {}
    jpath = ROOT / ('work/deobf/rd/decrypt/j_all2.jsonl' if (ROOT / 'work/deobf/rd/decrypt/j_all2.jsonl').exists() else 'work/deobf/rd/decrypt/j_all.jsonl')
    for l in jpath.open(encoding='utf-8'):
        if l.strip():
            d = json.loads(l); G['jmap'][d['class']] = d; G['j'][d['class']] = d['j']
    G['sites'] = collections.defaultdict(list)
    for i, l in enumerate((ROOT / 'work/deobf/rd/inventory/invokedynamic_all.tsv').open(encoding='utf-8')):
        if i == 0: continue
        p = l.rstrip('\n').split('\t')
        if len(p) >= 16 and p[15] == 'c_indy_string':
            G['sites'][(p[0], p[1], p[2])].append(int(p[3]))
    for k in G['sites']: G['sites'][k].sort()
    G['zf'] = zipfile.ZipFile(JAR)
    G['cf'] = {}
    G['methods'] = {}
    G['order'] = []
    for cls in sorted(G['seeds']):
        if G['seeds'][cls][2] != 'VALID' or cls not in G['jmap']: continue
        cf = ClassFile(G['zf'].read(cls + '.class')); G['cf'][cls] = cf
        h = G['jmap'][cls].get('helper') or {}
        for m in cf.methods:
            if m.code is None or m.name in ('<clinit>', '$jnicClinit'): continue
            if m.name == h.get('method') and m.descriptor == '(IJ)Ljava/lang/String;': continue
            key = (cls, m.name, m.descriptor)
            G['methods'][key] = m; G['order'].append(key)
    G['resolve_cache'] = {}

def resolve_target(cls, name, desc):
    """Resolve a call target to a method declared in a valid-seed class (super chain)."""
    _load()
    key = (cls, name, desc)
    if key in G['resolve_cache']: return G['resolve_cache'][key]
    cur = cls; seen = set(); ans = None
    while cur and cur not in seen:
        seen.add(cur)
        k = (cur, name, desc)
        if k in G['methods']: ans = k; break
        if cur not in G['cf']: break
        sup = G['cf'][cur].super_class
        cur = G['cf'][cur].class_name(sup) if sup else None
    G['resolve_cache'][key] = ans
    return ans

def param_slots(method):
    """Yield (param_index, slot, tag) for primitive parameters of a MethodInfo."""
    _load()
    slots = 0 if method.is_static else 1
    for desc in G['_parse_params'](method.descriptor):
        tag = {'J': 'l', 'D': 'd'}.get(desc, 'i' if desc in ('Z', 'B', 'C', 'S', 'I') else 'o')
        yield tag, slots
        slots += 2 if desc in ('J', 'D') else 1

def trace_task(task):
    _load()
    key, locals_map = task
    cls, name, desc = key
    m = G['methods'][key]
    field, seed, _ = G['seeds'][cls]
    try:
        t = G['trace_method'](G['cf'][cls], m, seed_field=field, seed_value=seed,
                             max_steps=100000,
                             initial_locals={int(k): tuple(v) for k, v in (locals_map or {}).items()})
    except Exception:
        return key, [], [], 1
    sites = []
    if t.indy_calls:
        h = G['jmap'][cls].get('helper') or {}
        j = G['j'][cls]
        done = set()
        for c in t.indy_calls:
            if c.get('desc') != '(IJ)Ljava/lang/String;': continue
            a0, a1 = c['args'][0], c['args'][1]
            if not (a0 and a0[0] == 'i' and a0[1] is not None and a1 and a1[0] == 'l' and a1[1] is not None):
                continue
            pc = c.get('pc')
            if pc in done: continue
            r = G['decrypt_site'](j, a0[1], a1[1], h['mask'], h['xor_const'])
            if r.get('ok'):
                done.add(pc); sites.append((pc, a0[1], a1[1], r['text']))
    cand = []
    for c in t.calls:
        tcls = c.get('cls') or ''
        if not tcls.startswith('zeroday/'): continue
        target = resolve_target(tcls, c.get('name'), c.get('desc'))
        if not target: continue
        tm = G['methods'][target]
        args = c.get('args') or []
        off = 0 if c.get('op') == 'invokestatic' else 1
        pidx = 0
        for tag, slot in param_slots(tm):
            if tag in ('i', 'l'):
                ai = off + pidx
                if ai < len(args):
                    a = args[ai]
                    if a is not None and a[0] == tag and a[1] is not None:
                        cand.append((target, slot, tag, int(a[1])))
            pidx += 1
    return key, sites, cand, (1 if t.errors else 0)

def run_round(tasks, workers):
    out = []
    with ProcessPoolExecutor(max_workers=workers) as ex:
        for r in ex.map(trace_task, tasks, chunksize=8):
            out.append(r)
    return out

def main():
    _load()
    workers = int(sys.argv[1]) if len(sys.argv) > 1 else 8
    closure_path = ROOT / 'work/deobf/rd/app_sites/reverse_closure.tsv'
    allkeys = list(G['order'])
    if closure_path.exists():
        wanted = set()
        for l in closure_path.read_text(encoding='utf-8').splitlines():
            if l.strip():
                p = l.split('\t'); wanted.add((p[0], p[1], p[2]))
        allkeys = [k for k in allkeys if k in wanted]
    outdir = ROOT / 'work/deobf/rd/app_sites'; outdir.mkdir(parents=True, exist_ok=True)
    candidates = collections.defaultdict(lambda: collections.defaultdict(set))
    inferred = {}
    queue = list(allkeys)
    t0 = time.time()
    for rnd in range(1, 12):
        tasks = [(k, inferred.get(k, {})) for k in queue]
        print('round', rnd, 'trace', len(tasks), 'inferred_methods', len(inferred), 'secs', round(time.time()-t0,1), flush=True)
        res = run_round(tasks, workers)
        changed = set()
        for key, sites, cand, err in res:
            for target, slot, tag, val in cand:
                s = candidates[target][slot]
                s.add((tag, val))
        for target, slots in candidates.items():
            newmap = {}
            for slot, vals in slots.items():
                if len(vals) == 1:
                    newmap[slot] = next(iter(vals))
            if newmap != inferred.get(target, {}):
                inferred[target] = newmap
                changed.add(target)
        print('round', rnd, 'inferred_changed', len(changed), 'inferred_methods', len(inferred), 'secs', round(time.time()-t0,1), flush=True)
        if not changed:
            break
        queue = sorted(changed)
    # final trace with final inferred values; collect sites
    tasks = [(k, inferred.get(k, {})) for k in allkeys]
    print('final trace', len(tasks), 'secs', round(time.time()-t0,1), flush=True)
    res = run_round(tasks, workers)
    rows = []; errors = 0; seen = 0; concrete = 0
    for key, sites, cand, err in res:
        errors += err
        cls, meth, desc = key
        pcs = G['sites'].get(key, [])
        if not pcs: continue
        for pc, idx, kval, text in sites:
            concrete += 1
            ordn = pcs.index(pc) if pc in pcs else -1
            rows.append((cls, meth, desc, pc, idx, kval, ordn, len(pcs), text))
    rows.sort()
    with (outdir / 'propagated_sites.tsv').open('w', encoding='utf-8', newline='\n') as f:
        f.write('class\tmethod\tdesc\tpc\tidx\tkey\tordinal\tmethod_site_count\ttext\n')
        for r in rows:
            txt = r[8].replace('\\', '\\\\').replace('\t', '\\t').replace('\n', '\\n').replace('\r', '\\r')
            f.write('\t'.join(map(str, r[:4])) + '\t' + str(r[4]) + '\t' + str(r[5]) + '\t' + str(r[6]) + '\t' + str(r[7]) + '\t' + txt + '\n')
    with (outdir / 'propagated_inferred.tsv').open('w', encoding='utf-8', newline='\n') as f:
        f.write('class\tmethod\tdesc\tslot\ttag\tvalue\n')
        for key in sorted(inferred):
            if inferred[key]:
                for slot, (tag, val) in sorted(inferred[key].items()):
                    f.write('\t'.join(map(str, key)) + '\t' + str(slot) + '\t' + tag + '\t' + str(val) + '\n')
    print('DONE rows=%d classes=%d methods=%d inferred_methods=%d errors=%d secs=%.1f' % (
        len(rows), len({r[0] for r in rows}), len({(r[0],r[1],r[2]) for r in rows}),
        len(inferred), errors, time.time()-t0), flush=True)

if __name__ == '__main__':
    main()
