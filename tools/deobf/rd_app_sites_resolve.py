"""Resolve locally-constant app-method invokedynamic String sites.

For every class with a validated layer-1 blob and seed, trace each method that
contains at least one String indy site (from inventory), collect indy calls whose
(idx,key) arguments are concrete, and decrypt the site from j[].

Writes work/deobf/rd/app_sites/concrete_sites.tsv and resolution_summary.txt.
Note: local trace only follows a single path and treats unknown params as
unknown; this is a *strict subset* of all app sites, not full coverage.
"""
from __future__ import annotations
import sys, zipfile, json, time, collections
from pathlib import Path
from concurrent.futures import ProcessPoolExecutor, as_completed

ROOT = Path('.')
JAR = ROOT / 'work/B02/ZeroDay.jar'
G = {}

def _load():
    if G:
        return
    G['seeds'] = {}
    seeds_path = ROOT / ('work/deobf/rd/seed/seeds2.tsv' if (ROOT / 'work/deobf/rd/seed/seeds2.tsv').exists() else 'work/deobf/rd/seed/seeds.tsv')
    for l in seeds_path.read_text(encoding='utf-8').splitlines()[1:]:
        if l.strip():
            p = l.split('\t'); G['seeds'][p[0]] = (p[1], int(p[5]), p[6])
    G['jmap'] = {}
    G['jzip'] = {}
    jpath = ROOT / ('work/deobf/rd/decrypt/j_all2.jsonl' if (ROOT / 'work/deobf/rd/decrypt/j_all2.jsonl').exists() else 'work/deobf/rd/decrypt/j_all.jsonl')
    for l in jpath.open(encoding='utf-8'):
        if l.strip():
            d = json.loads(l); G['jmap'][d['class']] = d; G['jzip'][d['class']] = d['j']
    G['sites'] = collections.defaultdict(list)
    for i, l in enumerate((ROOT / 'work/deobf/rd/inventory/invokedynamic_all.tsv').open(encoding='utf-8')):
        if i == 0: continue
        p = l.rstrip('\n').split('\t')
        if len(p) < 16: continue
        if p[15] != 'c_indy_string': continue
        G['sites'][(p[0], p[1], p[2])].append(int(p[3]))
    for k in G['sites']:
        G['sites'][k].sort()
    G['zf'] = zipfile.ZipFile(JAR)
    sys.path.insert(0, 'tools/deobf')
    from rd_decrypt_classfile import ClassFile
    from rd_decrypt_eval import trace_method
    from rd_decrypt import decrypt_site
    G['ClassFile'] = ClassFile; G['trace_method'] = trace_method; G['decrypt_site'] = decrypt_site

def work(cls):
    _load()
    field, seed, st = G['seeds'][cls]
    if st != 'VALID' or cls not in G['jmap']:
        return cls, [], {'status': st, 'methods': 0, 'seen': 0, 'concrete': 0, 'errors': 0}
    cf = G['ClassFile'](G['zf'].read(cls + '.class'))
    d = G['jmap'][cls]; h = d.get('helper') or {}
    j = G['jzip'][cls]
    out = []
    stats = {'status': 'VALID', 'methods': 0, 'seen': 0, 'concrete': 0, 'errors': 0}
    for m in cf.methods:
        if m.code is None or m.name in ('<clinit>', '$jnicClinit'):
            continue
        if m.name == h.get('method') and m.descriptor == '(IJ)Ljava/lang/String;':
            continue
        key = (cls, m.name, m.descriptor)
        pcs = G['sites'].get(key)
        if not pcs:
            continue
        stats['methods'] += 1
        try:
            t = G['trace_method'](cf, m, seed_field=field, seed_value=seed)
        except Exception:
            stats['errors'] += 1; continue
        if t.errors:
            stats['errors'] += 1
        done_pcs = set()
        for c in t.indy_calls:
            if c.get('desc') != '(IJ)Ljava/lang/String;':
                continue
            stats['seen'] += 1
            a0, a1 = c['args'][0], c['args'][1]
            if not (a0 and a0[0] == 'i' and a0[1] is not None and a1 and a1[0] == 'l' and a1[1] is not None):
                continue
            pc = c.get('pc')
            if pc in done_pcs:
                continue
            r = G['decrypt_site'](j, a0[1], a1[1], h['mask'], h['xor_const'])
            if not r.get('ok'):
                continue
            done_pcs.add(pc)
            stats['concrete'] += 1
            ordinal = pcs.index(pc) if pc in pcs else -1
            out.append((cls, m.name, m.descriptor, pc, a0[1], a1[1], ordinal, len(pcs), r['text']))
    return cls, out, stats

def main():
    _load()
    classes = [c for c, (_, _, st) in G['seeds'].items() if st == 'VALID' and c in G['jmap']]
    # deterministic order; biggest/most-sites classes first for better load balance
    classes.sort(key=lambda c: -sum(len(v) for k, v in G['sites'].items() if k[0] == c))
    outdir = ROOT / 'work/deobf/rd/app_sites'; outdir.mkdir(parents=True, exist_ok=True)
    t0 = time.time()
    rows = []; stats = []; done = 0
    workers = int(sys.argv[1]) if len(sys.argv) > 1 else 8
    with ProcessPoolExecutor(max_workers=workers) as ex:
        futs = [ex.submit(work, c) for c in classes]
        for f in as_completed(futs):
            c, out, st = f.result(); rows.extend(out); stats.append((c, st)); done += 1
            if done % 50 == 0:
                print('progress %d/%d rows=%d secs=%.1f' % (done, len(classes), len(rows), time.time() - t0), flush=True)
    rows.sort()
    with (outdir / 'concrete_sites.tsv').open('w', encoding='utf-8', newline='\n') as f:
        f.write('class\tmethod\tdesc\tpc\tidx\tkey\tordinal\tmethod_site_count\ttext\n')
        for r in rows:
            txt = r[8].replace('\\', '\\\\').replace('\t', '\\t').replace('\n', '\\n').replace('\r', '\\r')
            f.write('\t'.join(map(str, r[:4])) + '\t' + str(r[4]) + '\t' + str(r[5]) + '\t' + str(r[6]) + '\t' + str(r[7]) + '\t' + txt + '\n')
    with (outdir / 'resolution_summary.txt').open('w', encoding='utf-8', newline='\n') as f:
        f.write('classes=%d rows=%d secs=%.1f\n' % (len(classes), len(rows), time.time() - t0))
        for c, st in sorted(stats):
            f.write('%s\t%s\n' % (c, st))
    agg = collections.Counter()
    for c, st in stats:
        for k in ('methods', 'seen', 'concrete', 'errors'): agg[k] += st.get(k, 0)
        agg['classes'] += 1
    print('DONE classes=%d rows=%d agg=%s secs=%.1f' % (len(classes), len(rows), dict(agg), time.time() - t0))

if __name__ == '__main__':
    main()
