"""Restore $vfClinit$ bodies from static initializer blocks in remapped-Vineflower
output. Writes a copy of the current tree + report; no changes to src."""
import sys, json, collections, re
from pathlib import Path
from restore_scan import scan, mask_text, matching_brace


def top_static_blocks(text):
    m = mask_text(text)
    out = []
    for mm in re.finditer(r'\bstatic\s*\{', m):
        pos = mm.start()
        depth = m[:pos].count('{') - m[:pos].count('}')
        if depth != 1:
            continue
        i = mm.end() - 1
        j = matching_brace(m, i)
        if j > 0:
            out.append((i + 1, j, text[i + 1:j]))
    return out


def main():
    curroot = Path(sys.argv[1]); remroot = Path(sys.argv[2])
    outroot = Path(sys.argv[3]); report_path = Path(sys.argv[4])
    outroot.mkdir(parents=True, exist_ok=True)
    stats = collections.Counter(); details = []
    for p in sorted(curroot.glob('*.java')):
        text = p.read_text(encoding='utf-8', errors='ignore')
        stubs = [st for st in scan(text) if st['name'] == '$vfClinit$' and 'D01 stub' in st['body']]
        edits = []
        for st in stubs:
            stats['vfclinit_stubs'] += 1
            rp = remroot / 'zeroday' / p.name
            if not rp.exists():
                stats['no_remap_file'] += 1
                continue
            rt = rp.read_text(encoding='utf-8', errors='ignore')
            if not rt.strip('\x00 \t\r\n'):
                stats['nul_or_empty_remap'] += 1
                continue
            blocks = [b[2] for b in top_static_blocks(rt)]
            if not blocks:
                stats['no_static_block'] += 1
                continue
            if len(blocks) > 1:
                stats['multi_static_block'] += 1
                continue
            body = blocks[0].strip('\n')
            if "Couldn't be decompiled" in body or "couldn't be decompiled" in body:
                stats['remap_failed_body'] += 1
                continue
            if 'throw new RuntimeException("stub")' in body:
                stats['remap_stub_body'] += 1
                continue
            body2 = re.sub(r'([A-Za-z_$][\w$]*)\s*<\s*"[^"]*"\s*>\s*\(', r'\1(', body)
            if body2 != body:
                body = body2
                stats['generic_call_fixed'] += 1
            bad_lambdas = []
            for lmm in re.finditer(r'(?<![\w$])([0-9][\w$]*|[A-Za-z_$][\w$]*)\s*->', body):
                nm = lmm.group(1)
                if not re.fullmatch(r'[A-Za-z_$][\w$]*', nm) or nm in ('this', 'super'):
                    bad_lambdas.append(nm)
            for j, bad in enumerate(dict.fromkeys(bad_lambdas)):
                new = 'lambdaParam%d' % j
                body = re.sub(r'(?<![\w$])[A-Za-z_$][\w$]*(?=\s*/\*\s*\$VF was:\s*' + re.escape(bad) + r'\s*\*/)', new, body)
                body = re.sub(r'(?<![\w$])' + re.escape(bad) + r'(?=\s*->)', new, body)
                stats['lambda_param_fixed'] += 1
            for kw in ('volatile', 'class', 'short', 'protected', 'throws'):
                body2 = re.sub(r'(?<![\w$])' + kw + r'(?=\s*\()', kw + '_', body)
                if body2 != body:
                    body = body2
                    stats['keyword_call_fixed'] += 1
            # A static initializer block cannot contain "return;". A bare return
            # in <clinit> just finishes class initialization, so route it through
            # a labelled block that exits the inlined initializer.
            body, nret = re.subn(r'(?<![\w$])return\s*;', 'break d01_clinit;', body)
            if nret:
                stats['return_to_break'] += nret
            # Checked exceptions (javax.crypto etc.) are unchecked in JVM bytecode;
            # wrap the body so the reconstructed Java source compiles. Runtime
            # exceptions are rethrown unchanged.
            wrapped = ('d01_clinit: {\ntry {\n' + body + '\n} catch (RuntimeException var_d01_exc) {\n'
                       '   throw var_d01_exc;\n} catch (Exception var_d01_exc) {\n'
                       '   throw new RuntimeException(var_d01_exc);\n}\n}')
            # Inline the body into the existing static initializer block so that
            # assignments to blank static final fields remain legal Java.
            sites = [b for b in top_static_blocks(text) if '$vfClinit$();' in b[2]]
            if len(sites) != 1:
                stats['inline_site_missing'] += 1
                continue
            bs, be, btext = sites[0]
            pos = btext.index('$vfClinit$();')
            indented = '\n'.join(('      ' + ln) if ln.strip() else ln for ln in wrapped.splitlines())
            edits.append((bs + pos, bs + pos + len('$vfClinit$();'), indented))
            edits.append((st['start'], st['body_end'] + 1, ''))
            stats['restored'] += 1
            details.append({'file': p.name, 'method': '$vfClinit$'})
        if edits:
            for s, e, rb in sorted(edits, reverse=True):
                text = text[:s] + rb + text[e:]
        (outroot / p.name).write_text(text, encoding='utf-8', newline='\n')
    json.dump({'stats': stats, 'details': details}, open(report_path, 'w', encoding='utf-8'), indent=1)
    print('stats', stats)
    print('files written', len(list(outroot.glob('*.java'))))


if __name__ == '__main__':
    main()
