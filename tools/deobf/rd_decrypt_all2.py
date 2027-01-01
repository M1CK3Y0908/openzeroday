"""Re-run layer-1 extraction for all seeds, including the local-seed clinit template.

Writes work/deobf/rd/decrypt/j_all2.jsonl (VALID classes only), clinit_sites2.tsv,
and a status summary. Keeps the older j_all.jsonl untouched for audit.
"""
import sys, zipfile, json, time, collections
from pathlib import Path
from concurrent.futures import ProcessPoolExecutor

ROOT = Path('.')
JAR = ROOT / 'work/B02/ZeroDay.jar'
G = {}

def _load():
    if G: return
    sys.path.insert(0, 'tools/deobf')
    from rd_decrypt_classfile import ClassFile
    from rd_decrypt import extract_layer1
    G['ClassFile'] = ClassFile; G['extract_layer1'] = extract_layer1
    G['zf'] = zipfile.ZipFile(JAR)
    G['rows'] = []
    for l in (ROOT / 'work/deobf/rd/seed/seeds.tsv').read_text(encoding='utf-8').splitlines()[1:]:
        if not l.strip(): continue
        p = l.split('\t')
        G['rows'].append((p[0], p[1], int(p[5])))

def work(row):
    _load()
    cls, field, seed = row
    try:
        cf = G['ClassFile'](G['zf'].read(cls + '.class'))
        res = G['extract_layer1'](cf, seed, None if field in ('?', '') else field)
    except Exception as ex:
        return {'class': cls, 'seed': seed, 'status': 'EXC:' + repr(ex), 'row': None, 'sites': []}
    sites = res.get('clinit_sites', []) or []
    out = {'class': cls, 'seed': seed, 'seed_field': res.get('seed_field'),
           'key_xor': res.get('key_xor'), 'key_hex': res.get('key_hex'),
           'n': res.get('n', 0), 'j': res.get('j', []),
           'helper': res.get('helper'), 'clinit_sites': sites,
           'status': res.get('status'), 'n_ok': res.get('n_ok', 0)}
    return {'class': cls, 'seed': seed, 'status': res.get('status'), 'row': out, 'sites': sites}

def main():
    _load()
    workers = int(sys.argv[1]) if len(sys.argv) > 1 else 8
    t0 = time.time(); out = []; counts = collections.Counter(); sites_rows = []
    with ProcessPoolExecutor(max_workers=workers) as ex:
        for i, r in enumerate(ex.map(work, G['rows'], chunksize=8)):
            counts[r['status']] += 1
            if r['status'] == 'VALID':
                out.append(r['row'])
                for s in r['sites']:
                    if s.get('ok'):
                        sites_rows.append((r['class'], s.get('pc'), s.get('kind'), s.get('idx'), s.get('key'), s.get('slot'), s.get('text')))
            if (i + 1) % 200 == 0:
                print('progress', i + 1, len(G['rows']), dict(counts), round(time.time() - t0, 1), flush=True)
    outdir = ROOT / 'work/deobf/rd/decrypt'
    with (outdir / 'j_all2.jsonl').open('w', encoding='utf-8', newline='\n') as f:
        for d in out:
            f.write(json.dumps(d, ensure_ascii=False) + '\n')
    with (outdir / 'clinit_sites2.tsv').open('w', encoding='utf-8', newline='\n') as f:
        f.write('class\tpc\tkind\tidx\tkey\tslot\ttext\n')
        for r in sites_rows:
            f.write('\t'.join('' if x is None else str(x).replace('\t', '\\t').replace('\n', '\\n').replace('\r', '\\r') for x in r) + '\n')
    with (outdir / 'decrypt_local_summary.txt').open('w', encoding='utf-8', newline='\n') as f:
        f.write('rows=%d valid=%d secs=%.1f\n%s\n' % (len(G['rows']), len(out), time.time() - t0, dict(counts)))
    print('DONE valid=%d rows=%d counts=%s sites=%d secs=%.1f' % (len(out), len(G['rows']), dict(counts), len(sites_rows), time.time() - t0))

if __name__ == '__main__':
    main()
