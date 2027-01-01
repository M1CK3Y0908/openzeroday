"""Materialize locally-constant app indent sites into the pre-member-rename tree.

For every concrete site (class, method, ordinal) from app_sites_resolve.py:
  - locate the method declaration by the ORIGINAL method key in symbols.jsonl
    (line numbers are unchanged by the variable-only rename),
  - parse the method body, find all 2-argument calls to that class's string
    helper in source order,
  - only proceed if the source helper-call count equals the original bytecode
    String-indy-site count for that method,
  - replace the call at the concrete site's ordinal with a Java string literal.

Writes work/deobf/rd/src_var_strings and work/deobf/rd/app_sites/materialized.tsv.
"""
from __future__ import annotations
import csv, json, re, shutil, sys
from pathlib import Path

ROOT = Path('.')
VSRC = ROOT / 'work/deobf/rd/rename/var_src'
OUT = ROOT / 'work/deobf/rd/src_var_strings'
SYMS = ROOT / 'work/deobf/rd/rename/symbols.jsonl'
SITES = ROOT / (sys.argv[1] if len(sys.argv) > 1 else 'work/deobf/rd/app_sites/concrete_sites.tsv')

def java_literal(s: str) -> str:
    out = ['"']
    for ch in s:
        o = ord(ch)
        if ch == '\\': out.append('\\\\')
        elif ch == '"': out.append('\\"')
        elif ch == '\n': out.append('\\n')
        elif ch == '\r': out.append('\\r')
        elif ch == '\t': out.append('\\t')
        elif ch == '\b': out.append('\\b')
        elif ch == '\f': out.append('\\f')
        elif o < 0x20 or o == 0x7f: out.append('\\u%04x' % o)
        else: out.append(ch)
    out.append('"')
    return ''.join(out)

def find_body(text: str, line_no: int, mname: str):
    lines = text.splitlines(keepends=True)
    start = sum(len(x) for x in lines[:line_no - 1])
    # method declaration should be on that line; allow a little lookahead
    m = re.search(r'(?<![A-Za-z0-9_$])' + re.escape(mname) + r'\s*\(', text[start:start + 4000])
    if not m:
        return None
    pos = start + m.start()
    i = text.find('{', start + m.end())
    if i < 0:
        return None
    j = i
    n = len(text)
    depth = 0
    state = 'code'
    while j < n:
        c = text[j]
        nxt = text[j + 1] if j + 1 < n else ''
        if state == 'code':
            if c == '"': state = 'string'
            elif c == "'": state = 'char'
            elif c == '/' and nxt == '/': state = 'line'; j += 1
            elif c == '/' and nxt == '*': state = 'block'; j += 1
            elif c == '{': depth += 1
            elif c == '}':
                depth -= 1
                if depth == 0:
                    return i, j + 1
        elif state == 'string':
            if c == '\\': j += 1
            elif c == '"': state = 'code'
        elif state == 'char':
            if c == '\\': j += 1
            elif c == "'": state = 'code'
        elif state == 'line':
            if c == '\n': state = 'code'
        elif state == 'block':
            if c == '*' and nxt == '/': state = 'code'; j += 1
        j += 1
    return None

def helper_calls(text: str, bstart: int, bend: int, helper: str):
    """Return [(start,end,arg_count)] for calls to helper inside [bstart,bend)."""
    calls = []
    n = bend
    i = bstart
    state = 'code'
    while i < n:
        c = text[i]; nxt = text[i + 1] if i + 1 < n else ''
        if state == 'code':
            if c == '"': state = 'string'
            elif c == "'": state = 'char'
            elif c == '/' and nxt == '/': state = 'line'; i += 1
            elif c == '/' and nxt == '*': state = 'block'; i += 1
            elif (c.isalpha() or c in '_$'):
                j = i + 1
                while j < n and (text[j].isalnum() or text[j] in '_$'): j += 1
                word = text[i:j]
                if word == helper:
                    k = j
                    while k < n and text[k] in ' \t\r\n': k += 1
                    if k < n and text[k] == '(':
                        # find matching close paren, count top-level commas
                        depth = 0; args = 1; p = k; s2 = 'code'
                        while p < n:
                            ch = text[p]; nx = text[p + 1] if p + 1 < n else ''
                            if s2 == 'code':
                                if ch == '"': s2 = 'str'
                                elif ch == "'": s2 = 'chr'
                                elif ch == '/' and nx == '/': s2 = 'line'; p += 1
                                elif ch == '/' and nx == '*': s2 = 'blk'; p += 1
                                elif ch == '(': depth += 1
                                elif ch == ')':
                                    depth -= 1
                                    if depth == 0:
                                        calls.append((i, p + 1, args))
                                        i = p + 1
                                        break
                                elif ch == ',' and depth == 1: args += 1
                            elif s2 == 'str':
                                if ch == '\\': p += 1
                                elif ch == '"': s2 = 'code'
                            elif s2 == 'chr':
                                if ch == '\\': p += 1
                                elif ch == "'": s2 = 'code'
                            elif s2 == 'line':
                                if ch == '\n': s2 = 'code'
                            elif s2 == 'blk':
                                if ch == '*' and nx == '/': s2 = 'code'; p += 1
                            p += 1
                        if p >= n: break
                        continue
                i = j
                continue
        elif state == 'string':
            if c == '\\': i += 1
            elif c == '"': state = 'code'
        elif state == 'char':
            if c == '\\': i += 1
            elif c == "'": state = 'code'
        elif state == 'line':
            if c == '\n': state = 'code'
        elif state == 'block':
            if c == '*' and nxt == '/': state = 'code'; i += 1
        i += 1
    return calls

def main():
    if OUT.exists(): shutil.rmtree(OUT)
    shutil.copytree(VSRC, OUT)
    # j_all helpers
    helpers = {}; jmeta = {}
    for l in (ROOT / 'work/deobf/rd/decrypt/j_all.jsonl').open(encoding='utf-8'):
        if l.strip():
            d = json.loads(l); helpers[d['class']] = (d.get('helper') or {}).get('method'); jmeta[d['class']] = d
    # method key -> line/file
    mlines = {}
    for l in SYMS.open(encoding='utf-8'):
        d = json.loads(l)
        if d.get('kind') in ('METHOD', 'CONSTRUCTOR'):
            mlines[d['key']] = (d['line'], d['file'])
    rows = list(csv.DictReader(SITES.open(encoding='utf-8'), delimiter='\t'))
    groups = {}
    for r in rows:
        if r['method'].startswith('<') and r['method'] != '<init>': continue
        groups.setdefault((r['class'], r['method'], r['desc']), []).append(r)
    byfile = {}
    for (cls, meth, desc), rs in groups.items():
        if meth == '<init>':
            key = 'C:%s#%s' % (cls.replace('/', '.'), desc)
        else:
            key = 'M:%s#%s%s' % (cls.replace('/', '.'), meth, desc)
        if key not in mlines:
            byfile.setdefault(('missing_key',), 0)
            continue
        line, file = mlines[key]
        byfile.setdefault(file, []).append((cls, meth, desc, line, rs))
    materialized = []; skipped = []
    for file, items in sorted(byfile.items(), key=lambda x: str(x[0])):
        if file == ('missing_key',):
            continue
        path = OUT / file
        if not path.exists():
            skipped.append((file, 'missing_file', len(items))); continue
        text = path.read_text(encoding='utf-8')
        # all helper calls in all items, replace by absolute offsets
        edits = []
        for cls, meth, desc, line, rs in items:
            helper = helpers.get(cls)
            if not helper:
                skipped.append((cls, meth, 'no_helper')); continue
            mname = cls.rsplit('/', 1)[-1] if meth == '<init>' else meth
            body = find_body(text, line, mname)
            if not body:
                skipped.append((cls, mname, 'no_body')); continue
            # Only 2-arg calls are string-helper calls. Same-name 1-arg helper
            # overloads (e.g. the exception-message helper) are NOT indy String
            # sites and must not shift the ordinal mapping.
            calls = [c for c in helper_calls(text, body[0], body[1], helper) if c[2] == 2]
            expected = int(rs[0]['method_site_count'])
            if len(calls) != expected:
                skipped.append((cls, meth, 'count_mismatch source=%d expected=%d' % (len(calls), expected))); continue
            for r in rs:
                ordn = int(r['ordinal'])
                if ordn < 0 or ordn >= len(calls):
                    skipped.append((cls, meth, 'bad_ordinal')); continue
                s, e, argc = calls[ordn]
                if argc != 2:
                    skipped.append((cls, meth, 'arg_count=%d' % argc)); continue
                old = text[s:e]
                new = java_literal(r['text'])
                edits.append((s, e, new, r, old))
        # avoid overlapping edits
        edits.sort()
        for a, b in zip(edits, edits[1:]):
            if a[1] > b[0]: raise SystemExit('overlapping edits in ' + str(file))
        if edits:
            for s, e, new, r, old in sorted(edits, key=lambda x: -x[0]):
                text = text[:s] + new + text[e:]
                materialized.append((r['class'], r['method'], r['desc'], r['pc'], r['ordinal'], r['text'], r['idx'], r['key']))
            path.write_text(text, encoding='utf-8')
    with (ROOT / 'work/deobf/rd/app_sites/materialized.tsv').open('w', encoding='utf-8', newline='\n') as f:
        f.write('class\tmethod\tdesc\tpc\tordinal\ttext\tidx\tkey\n')
        for r in materialized:
            f.write('\t'.join(str(x).replace('\t', '\\t').replace('\n', '\\n').replace('\r', '\\r') for x in r) + '\n')
    print('materialized sites', len(materialized), 'files changed', len({r[0] for r in materialized}))
    from collections import Counter
    c = Counter(x[-1].split(' ')[0] if isinstance(x[-1], str) else str(x[-1]) for x in skipped)
    print('skipped', len(skipped), c.most_common(15))
    for x in skipped[:20]: print('SKIP', x)

if __name__ == '__main__':
    main()
