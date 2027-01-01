"""Replace current D01 stub method bodies with bodies from remapped-Vineflower
output (current E3 names). Writes a copy + report; no changes to src."""
import sys, json, collections, re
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
                # Map raw Vineflower parameter names to the current signature names.
                rawp = cands[0].get('param_names') or []
                curp = st.get('param_names') or []
                if any(not re.fullmatch(r'[A-Za-z_$][\w$]*', a or '') for a in rawp):
                    # Vineflower leaves invalid (numeric/keyword) LVT parameter
                    # names in the header while body uses varN aliases; skip
                    # these ambiguous methods in this conservative batch.
                    stats['invalid_raw_param'] += 1
                    continue
                if len(rawp) == len(curp):
                    # Vineflower sanitizes invalid LVT names (e.g. "1") to
                    # varN and leaves "varN/* $VF was: 1 */" in the body while
                    # the header may still show the original name. Build alias map.
                    aliases = {}
                    for mm in re.finditer(r'([A-Za-z_$][\w$]*)\s*/\*\s*\$VF was:\s*([^*]+?)\s*\*/', rb):
                        aliases[mm.group(2).strip()] = mm.group(1)
                    for a, b in zip(rawp, curp):
                        if not (a and b and a != b):
                            continue
                        if re.fullmatch(r'[A-Za-z_$][\w$]*', a):
                            rb = re.sub(r'(?<![\w$])' + re.escape(a) + r'(?![\w$])', b, rb)
                        elif a in aliases:
                            rb = re.sub(r'(?<![\w$])' + re.escape(aliases[a]) + r'(?![\w$])', b, rb)
                # Earlier pipeline's known Vineflower quirk: explicit generic call
                # with a string literal type argument, e.g. a<"r">(x) -> a(x).
                rb2 = re.sub(r'([A-Za-z_$][\w$]*)\s*<\s*"[^"]*"\s*>\s*\(', r'\1(', rb)
                if rb2 != rb:
                    rb = rb2; stats['generic_call_fixed'] += 1
                # Prior sanitize_all renamed Java-keyword method calls to name_.
                for kw in ('volatile', 'class', 'short', 'protected', 'throws'):
                    rb2 = re.sub(r'(?<![\w$])' + kw + r'(?=\s*\()', kw + '_', rb)
                    if rb2 != rb:
                        rb = rb2; stats['keyword_call_fixed'] += 1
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
