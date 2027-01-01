"""Scan Java sources for method spans and match current D01 stub methods to
remapped-Vineflower method bodies (current E3 names). Read-only statistics."""
import re, sys, collections
from pathlib import Path

def mask_text(s):
    out = list(s)
    i = 0; n = len(s)
    while i < n:
        c = s[i]
        if c == '/' and i+1 < n and s[i+1] == '/':
            j = s.find('\n', i)
            if j < 0: j = n
            for k in range(i, j): out[k] = ' '
            i = j
        elif c == '/' and i+1 < n and s[i+1] == '*':
            j = s.find('*/', i+2)
            if j < 0: j = n
            else: j += 2
            for k in range(i, j):
                if s[k] != '\n': out[k] = ' '
            i = j
        elif c == '"' or c == "'":
            q = c; j = i+1
            while j < n:
                if s[j] == '\\': j += 2; continue
                if s[j] == q: j += 1; break
                j += 1
            for k in range(i, j):
                if s[k] != '\n': out[k] = ' '
            i = j
        else:
            i += 1
    return ''.join(out)

def matching_brace(m, i):
    d = 0; n = len(m)
    while i < n:
        if m[i] == '{': d += 1
        elif m[i] == '}':
            d -= 1
            if d == 0: return i
        i += 1
    return -1

def split_params(p):
    out = []; cur = ''; depth = 0
    for ch in p:
        if ch in '<([': depth += 1
        elif ch in '>)]': depth -= 1
        if ch == ',' and depth == 0:
            out.append(cur); cur = ''
        else: cur += ch
    if cur.strip(): out.append(cur)
    return out

def norm_param(p):
    p = re.sub(r'@\w+(\([^)]*\))?\s*', '', p).strip()
    p = re.sub(r'^final\s+', '', p)
    p = re.sub(r'\s+', ' ', p)
    return p.strip()

def scan(text):
    m = mask_text(text); n = len(m); out = []
    depth = 0; i = 0; boundary = 0
    while i < n:
        c = m[i]
        if c == '{':
            if depth == 0:
                depth = 1; i += 1; continue
            if depth == 1:
                j = matching_brace(m, i)
                if j < 0: break
                header = text[boundary:i].strip()
                # strip leading annotations/comments is left in header; find last method-like (...) before optional throws
                hh = re.sub(r'/\*.*?\*/', ' ', header, flags=re.S)
                hh = re.sub(r'//[^\n]*', ' ', hh)
                mm = re.search(r'([A-Za-z_$][\w$]*)\s*\(([^()]*)\)\s*(?:throws\s+[^{]+)?$', hh, re.S)
                if mm:
                    name = mm.group(1); params = split_params(mm.group(2))
                    pnames = []
                    for pp in params:
                        nm = re.search(r'([A-Za-z_$][\w$]*|\d+)\s*$', norm_param(pp))
                        pnames.append(nm.group(1) if nm else '')
                    body = text[i+1:j]
                    out.append({'name': name, 'params': [norm_param(x) for x in params],
                                'param_names': pnames,
                                'nparams': len(params), 'body': body,
                                'body_start': i+1, 'body_end': j, 'start': boundary})
                i = j + 1; boundary = i; continue
            depth += 1; i += 1; continue
        if c == '}':
            depth -= 1; i += 1
            if depth == 1: boundary = i
            continue
        if c == ';' and depth == 1:
            boundary = i + 1; i += 1; continue
        i += 1
    return out

def main():
    curroot = Path(sys.argv[1]); remroot = Path(sys.argv[2])
    stats = collections.Counter(); missing_files = 0
    good_pairs = []
    for p in sorted(curroot.glob('*.java')):
        text = p.read_text(encoding='utf-8', errors='ignore')
        stubs = [mm for mm in scan(text) if 'D01 stub' in mm['body']]
        if not stubs: continue
        rp = remroot / 'zeroday' / p.name
        if not rp.exists():
            stats['stub_methods_no_remap_file'] += len(stubs); missing_files += 1; continue
            continue
        rtext = rp.read_text(encoding='utf-8', errors='ignore')
        rm = scan(rtext)
        for st in stubs:
            stats['stub_methods'] += 1
            cands = [x for x in rm if x['name'] == st['name'] and x['nparams'] == st['nparams']]
            if not cands:
                stats['no_candidate'] += 1; continue
            exact = [x for x in cands if x['params'] == st['params']]
            if exact: cands = exact
            if len(cands) > 1:
                stats['ambiguous'] += 1; continue
            rb = cands[0]['body']
            if 'Couldn\'t be decompiled' in rb or 'couldn\'t be decompiled' in rb:
                stats['remap_failed_body'] += 1; continue
            if 'throw new RuntimeException("stub")' in rb:
                stats['remap_stub_body'] += 1; continue
            stats['matched_body'] += 1
            good_pairs.append((p.name, st['name'], st['nparams']))
    print('stats', stats)
    print('files with stubs but no remap file', missing_files)
    print('sample matches', good_pairs[:15])

if __name__ == '__main__':
    main()
