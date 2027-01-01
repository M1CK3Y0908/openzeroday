"""Replace current D01 stub method bodies with bodies from remapped-Vineflower
output (current E3 names). Writes a copy + report; no changes to src."""
import sys, json, collections
from pathlib import Path
from restore_scan import scan

def main():
    curroot = Path(sys.argv[1]); remroot = Path(sys.argv[2]); outroot = Path(sys.argv[3]); report_path = Path(sys.argv[4])
    outroot.mkdir(parents=True, exist_ok=True)
    stats = collections.Counter(); details = []
    for p in sorted(curroot.glob('*.java')):
        text = p.read_text(encoding='utf-8', errors='ignore')
        stubs = [mm for mm in scan(text) if 'D01 stub' in mm['body']]
        edits = []
        if stubs:
            rp = remroot / 'zeroday' / p.name
            rm = scan(rp.read_text(encoding='utf-8', errors='ignore')) if rp.exists() else []
            for st in stubs:
                stats['stub_methods'] += 1
                if not rp.exists(): stats['no_remap_file'] += 1; continue
                cands = [x for x in rm if x['name'] == st['name'] and x['nparams'] == st['nparams']]
                if not cands: stats['no_candidate'] += 1; continue
                exact = [x for x in cands if x['params'] == st['params']]
                if exact: cands = exact
                if len(cands) > 1: stats['ambiguous'] += 1; continue
                rb = cands[0]['body']
                if 'Couldn\'t be decompiled' in rb or 'couldn\'t be decompiled' in rb: stats['remap_failed_body'] += 1; continue
                if 'throw new RuntimeException("stub")' in rb: stats['remap_stub_body'] += 1; continue
                # replace body text only (keep current signature)
                edits.append((st['body_start'], st['body_end'], rb))
                stats['restored'] += 1
                details.append({'file': p.name, 'method': st['name'], 'nparams': st['nparams']})
        if edits:
            for s, e, rb in sorted(edits, reverse=True):
                text = text[:s] + rb + text[e:]
        (outroot / p.name).write_text(text, encoding='utf-8', newline='\n')
    json.dump({'stats': stats, 'details': details}, open(report_path, 'w', encoding='utf-8'), indent=1)
    print('stats', stats)
    print('files written', len(list(outroot.glob('*.java'))))

if __name__ == '__main__':
    main()
