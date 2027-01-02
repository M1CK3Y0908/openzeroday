"""Decompile remaining stub classes in chunks with CFR (bridges included).

Splits/retries chunks on timeout and skips classes that time out alone.
Outputs current-name Java sources into work/deobf/cfr_stub_out/zeroday.
"""
import zipfile, subprocess, sys, shutil, time
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor, as_completed

JAVA = r'C:\Users\M1CK3Y\.jdks\jdk-25.0.3\bin\java.exe'
CFR = r'work\tools\cfr-0.152.jar'
SRCJAR = Path('work/deobf/remap/ZeroDay-currentnames2.jar')
BASE = Path('work/deobf/cfr_chunks'); BASE.mkdir(parents=True, exist_ok=True)
OUT = Path('work/deobf/cfr_stub_out/zeroday'); OUT.mkdir(parents=True, exist_ok=True)
LOG = Path('work/deobf/cfr_chunks.log')


def run_one(names, tag):
    out = BASE / tag
    if out.exists():
        shutil.rmtree(out)
    (out / 'zeroday').mkdir(parents=True, exist_ok=True)
    jar = BASE / (tag + '.jar')
    z = zipfile.ZipFile(SRCJAR)
    with zipfile.ZipFile(jar, 'w', zipfile.ZIP_DEFLATED) as o:
        for n in names:
            o.writestr('zeroday/' + n + '.class', z.read('zeroday/' + n + '.class'))
    log = BASE / (tag + '.log')
    cmd = [JAVA, '-Xmx2g', '-jar', CFR, str(jar), '--outputdir', str(out),
           '--extraclasspath', str(SRCJAR), '--hidebridgemethods', 'false',
           '--silent', 'true']
    try:
        with open(log, 'wb') as lf:
            r = subprocess.run(cmd, stdout=lf, stderr=subprocess.STDOUT, timeout=150)
        nfile = len(list((out / 'zeroday').glob('*.java')))
        return ('ok' if r.returncode == 0 else 'err', names, tag, nfile)
    except subprocess.TimeoutExpired:
        return ('timeout', names, tag, 0)


def process(names, tag):
    st, ns, tg, nf = run_one(names, tag)
    if st == 'timeout' and len(names) > 1:
        mid = len(names) // 2
        return process(names[:mid], tag + 'a') + process(names[mid:], tag + 'b')
    if st == 'ok':
        for p in (BASE / tg / 'zeroday').glob('*.java'):
            shutil.copy2(p, OUT / p.name)
    return [(st, ns, tg, nf)]


if __name__ == '__main__':
    src = Path('src/main/java/zeroday')
    todo = sorted(p.stem for p in src.glob('*.java')
                  if 'D01 stub' in p.read_text(encoding='utf-8', errors='ignore')
                  and not (OUT / (p.stem + '.java')).exists())
    chunks = [todo[i:i + 40] for i in range(0, len(todo), 40)]
    print('todo', len(todo), 'chunks', len(chunks), flush=True)
    results = []
    t0 = time.time()
    with ThreadPoolExecutor(max_workers=6) as ex:
        futs = {ex.submit(process, c, 'k%03d' % i): i for i, c in enumerate(chunks)}
        for f in as_completed(futs):
            results.extend(f.result())
            with open(LOG, 'a', encoding='utf-8') as lf:
                lf.write('done %s elapsed %.1f\n' % (futs[f], time.time() - t0))
    ok = sum(1 for r in results if r[0] == 'ok')
    files = sum(r[3] for r in results)
    bad = [r for r in results if r[0] != 'ok']
    print('chunks', len(results), 'ok', ok, 'files', files,
          'bad', [(r[0], len(r[1]), r[1][:3]) for r in bad],
          'secs', round(time.time() - t0, 1), flush=True)
