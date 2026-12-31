import re, subprocess, time, collections
from pathlib import Path

root = Path(r'F:\Projects\openzeroday')
t = (root / 'work' / 'B03' / 'launch-template.txt').read_text(encoding='utf-8')
m = re.search(r'-cp\s+(\S+)', t)
cp_entries = [e for e in m.group(1).split(';') if e and Path(e).exists()]
cp_entries += [str(root / 'work' / 'B02' / 'deps' / 'ZeroDevelopSDK-1.3.0.jar')]
cp = ';'.join(e.replace('\\', '/') for e in cp_entries)
wsrc = root / 'work' / 'stubsrc'
wout = root / 'work' / 'stubclasses'
wout.mkdir(exist_ok=True)
files = sorted(str(p).replace('\\', '/') for p in wsrc.rglob('*.java'))
argfile = root / 'work' / 'stub_compile.args'
argfile.write_text('-encoding UTF-8\n-nowarn\n-Xmaxerrs 100000\n-cp "' + cp + '"\n-d "'
                   + str(wout).replace('\\', '/') + '"\n' + '\n'.join('"' + f + '"' for f in files), encoding='utf-8')
t0 = time.time()
r = subprocess.run([r'C:\Program Files\Eclipse Adoptium\jdk-8.0.502.7-hotspot\bin\javac.exe', '@' + str(argfile)],
                   capture_output=True, text=True, encoding='utf-8', errors='replace')
text = r.stdout + '\n' + r.stderr
(root / 'work' / 'stub_javac.log').write_text(text, encoding='utf-8')
lines = text.splitlines()
errs = [l for l in lines if ': error:' in l]
print('rc', r.returncode, 'seconds', round(time.time() - t0, 1), 'errors', len(errs), 'files', len(files))
c = collections.Counter(re.sub(r'^.*: error: ', '', l) for l in errs)
for k, v in c.most_common(20):
    print(v, '|', k[:150])
fs = set(l.split(': error:')[0] for l in errs)
print('files with errors', len(fs))
for f in sorted(fs)[:20]:
    print(' ', Path(f).name)
