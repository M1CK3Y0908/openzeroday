"""Decompile stub classes in chunks with Vineflower; splits/retries on hangs."""
import zipfile, subprocess, sys, shutil, time
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor, as_completed

JAVA = r'C:\Program Files\Java\jdk-17\bin\java.exe'
VINE = r'work\tools\vineflower-1.12.0.jar'
EXT = r'work\deobf\remap\ZeroDay-currentnames2.jar'
SRCJAR = Path('work/deobf/remap/ZeroDay-currentnames2.jar')
BASE = Path('work/deobf/remap/vine_chunks3'); BASE.mkdir(parents=True, exist_ok=True)
LOG = Path('work/deobf/remap/vine_chunks3.log')

stub = sorted({p.stem for p in Path('src/main/java/zeroday').glob('*.java') if 'D01 stub' in p.read_text(encoding='utf-8', errors='ignore')})
z = zipfile.ZipFile(SRCJAR)
known_skip = {'qmrblkgvxxbvona', 'qhwxfxdnbdjrcou'}

def run_one(names, tag):
    out = BASE / tag
    if out.exists(): shutil.rmtree(out)
    (out / 'zeroday').mkdir(parents=True, exist_ok=True)
    jar = BASE / (tag + '.jar')
    with zipfile.ZipFile(jar, 'w', zipfile.ZIP_DEFLATED) as o:
        for n in names:
            o.writestr('zeroday/' + n + '.class', z.read('zeroday/' + n + '.class'))
    log = BASE / (tag + '.log')
    cmd = [JAVA, '-Xmx4g', '-jar', VINE, '--remove-synthetic=false', '--remove-bridge=false',
           '-e=' + EXT, '--max-time-per-method=10', '--log-level=error', str(jar), str(out)]
    try:
        with open(log, 'wb') as lf:
            r = subprocess.run(cmd, stdout=lf, stderr=subprocess.STDOUT, timeout=90)
        nfile = len(list(out.rglob('*.java')))
        return ('ok' if r.returncode == 0 else 'err', names, tag, nfile)
    except subprocess.TimeoutExpired:
        return ('timeout', names, tag, 0)

def process(names, tag):
    res = []
    if len(names) == 1:
        if names[0] in known_skip:
            return [('skip', names, tag, 0)]
        st, ns, tg, nf = run_one(names, tag + '_retry')
        if st == 'timeout':
            return [('skip_timeout', names, tag, 0)]
        return [(st, ns, tg, nf)]
    st, ns, tg, nf = run_one(names, tag)
    if st in ('ok', 'err') and nf >= len(names) * 0.9:
        return [(st, ns, tg, nf)]
    if st == 'timeout' or nf < len(names) * 0.9:
        mid = len(names) // 2
        if mid == 0: mid = 1
        return process(names[:mid], tag + 'a') + process(names[mid:], tag + 'b')
    return [(st, ns, tg, nf)]

if __name__ == '__main__':
    names = [n for n in stub if n not in known_skip]
    chunks = [names[i:i + 80] for i in range(0, len(names), 80)]
    results = []
    t0 = time.time()
    with ThreadPoolExecutor(max_workers=3) as ex:
        futs = {ex.submit(process, c, 'c%03d' % i): i for i, c in enumerate(chunks)}
        for f in as_completed(futs):
            results.extend(f.result())
            with open(LOG, 'a', encoding='utf-8') as lf:
                lf.write('done %s elapsed %.1f\n' % (futs[f], time.time() - t0))
    ok = sum(1 for r in results if r[0] == 'ok')
    files = sum(r[3] for r in results)
    bad = [r for r in results if r[0] != 'ok']
    print('chunks', len(results), 'ok', ok, 'files', files, 'bad', [(r[0], len(r[1]), r[1][:3]) for r in bad], 'secs', round(time.time() - t0, 1))
    # merge outputs
    merged = Path('work/deobf/remap/vine_merged'); 
    if merged.exists(): shutil.rmtree(merged)
    (merged / 'zeroday').mkdir(parents=True)
    n = 0
    for r in results:
        if r[0] != 'ok': continue
        for p in (BASE / r[2]).rglob('*.java'):
            if p.parent.name == 'zeroday':
                shutil.copy2(p, merged / 'zeroday' / p.name); n += 1
    print('merged files', n)
