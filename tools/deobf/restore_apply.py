"""Replace current D01 stub method bodies with bodies from remapped-Vineflower
output (current E3 names). Writes a copy + report; no changes to src."""
import sys, json, collections, re
from pathlib import Path
from restore_scan import scan

def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    allow_crypto = '--allow-crypto' in sys.argv[1:]
    cfr_blocks = '--cfr-blocks' in sys.argv[1:]
    cfr_mode = '--cfr' in sys.argv[1:] or cfr_blocks
    curroot = Path(args[0]); remroot = Path(args[1]); outroot = Path(args[2]); report_path = Path(args[3])
    outroot.mkdir(parents=True, exist_ok=True)
    stats = collections.Counter(); details = []
    for p in sorted(curroot.glob('*.java')):
        text = p.read_text(encoding='utf-8', errors='ignore')
        stubs = [mm for mm in scan(text) if 'D01 stub' in mm['body']]
        edits = []
        if stubs:
            rp = remroot / 'zeroday' / p.name
            rtext_ref = rp.read_text(encoding='utf-8', errors='ignore') if rp.exists() else ''
            rm = scan(rtext_ref) if rtext_ref else []
            for st in stubs:
                stats['stub_methods'] += 1
                if not rp.exists(): stats['no_remap_file'] += 1; continue
                cands = [x for x in rm if x['name'] == st['name'] and x['nparams'] == st['nparams']]
                if not cands: stats['no_candidate'] += 1; continue
                exact = [x for x in cands if x['params'] == st['params']]
                if exact: cands = exact
                else:
                    def ptypes(ps):
                        return [re.sub(r'\s+\S+$', '', x).strip() for x in ps]
                    exact_t = [x for x in cands if ptypes(x['params']) == ptypes(st['params'])]
                    if exact_t:
                        cands = exact_t
                        stats['type_only_match'] += 1
                if len(cands) > 1: stats['ambiguous'] += 1; continue
                rb = cands[0]['body']
                if 'Couldn\'t be decompiled' in rb or 'couldn\'t be decompiled' in rb: stats['remap_failed_body'] += 1; continue
                if cfr_mode:
                    # CFR emits non-Java pseudo syntax when it cannot fully
                    # structure a method (pseudo goto, raw blocks, void decls).
                    if 'failed to decompile' in rb.lower():
                        stats['remap_failed_body'] += 1; continue
                    cfr_bad = ('** GOTO' in rb or 'cfr_ldc_' in rb
                               or re.search(r'\bvoid\s+var\d+_\d+\s*;', rb))
                    if not cfr_blocks:
                        cfr_bad = (cfr_bad
                                   or re.search(r'\bbreak\s+block\d+\s*;', rb)
                                   or re.search(r'(?m)^\s*block\d+\s*:', rb))
                    if cfr_bad:
                        stats['cfr_unstructured'] += 1; continue
                if 'throw new RuntimeException("stub")' in rb: stats['remap_stub_body'] += 1; continue
                is_crypto = bool(re.search(r'\b(Cipher|SecretKey|SecretKeyFactory|DESKeySpec|IvParameterSpec|MessageDigest)\b', rb))
                if st['name'] == '$vfClinit$' or (is_crypto and not allow_crypto):
                    stats['skip_crypto_body'] += 1
                    continue
                # Map raw Vineflower parameter names to the current signature names.
                rawp = cands[0].get('param_names') or []
                curp = st.get('param_names') or []
                if len(rawp) == len(curp):
                    hdr = rtext_ref[cands[0]['start']:cands[0]['body_start']]
                    hdr_clean = re.sub(r'/\*.*?\*/', ' ', hdr, flags=re.S)
                    hdr_clean = re.sub(r'//[^\n]*', ' ', hdr_clean)
                    is_static = bool(re.search(r'\bstatic\b', hdr_clean))
                    slot = 0 if is_static else 1
                    slotvars = []
                    for pp in cands[0]['params']:
                        ty = re.sub(r'\s+\S+$', '', pp).strip()
                        slotvars.append('var%d' % slot)
                        slot += 2 if ty in ('long', 'double') else 1
                    # Vineflower sanitizes invalid LVT names (e.g. "1") to
                    # varN and leaves "varN/* $VF was: 1 */" in the body while
                    # the header may still show the original name. Build alias map.
                    aliases = {}
                    for mm in re.finditer(r'([A-Za-z_$][\w$]*)\s*/\*\s*\$VF was:\s*([^*]+?)\s*\*/', rb):
                        aliases.setdefault(mm.group(2).strip(), []).append(mm.group(1))
                    ok_params = True
                    for pidx, (a, b) in enumerate(zip(rawp, curp)):
                        if not (a and b and a != b):
                            continue
                        if re.fullmatch(r'[A-Za-z_$][\w$]*', a):
                            rb = re.sub(r'(?<![\w$])' + re.escape(a) + r'(?![\w$])', b, rb)
                        else:
                            # Parameter aliases are the varN identifiers with this
                            # "$VF was" comment that are NOT declared in the body.
                            cands_alias = []
                            for ident in aliases.get(a, []):
                                decl = re.search(r'(?:^|[;{}])\s*(?:final\s+)?(?:[A-Za-z_$][\w$.]*(?:<[^;=()]*>)?(?:\[\])*)\s+' + re.escape(ident) + r'\s*(?:=|;|,)', rb)
                                if not decl:
                                    cands_alias.append(ident)
                            cands_alias = list(dict.fromkeys(cands_alias))
                            if len(cands_alias) == 1:
                                rb = re.sub(r'(?<![\w$])' + re.escape(cands_alias[0]) + r'(?![\w$])', b, rb)
                            elif re.search(r'(?<![\w$])' + re.escape(slotvars[pidx]) + r'(?![\w$])', rb):
                                rb = re.sub(r'(?<![\w$])' + re.escape(slotvars[pidx]) + r'(?![\w$])', b, rb)
                                stats['slot_alias_fixed'] += 1
                            else:
                                stats['invalid_raw_param'] += 1
                                ok_params = False
                                break
                    if not ok_params:
                        continue
                # Earlier pipeline's known Vineflower quirk: explicit generic call
                # with a string literal type argument, e.g. a<"r">(x) -> a(x).
                rb2 = re.sub(r'([A-Za-z_$][\w$]*)\s*<\s*"[^"]*"\s*>\s*\(', r'\1(', rb)
                if rb2 != rb:
                    rb = rb2; stats['generic_call_fixed'] += 1
                # Vineflower may leave numeric/keyword lambda parameters, e.g.
                # filter(0x -> { return var1/* $VF was: 0x */ ... }).
                bad_lambdas = []
                for lmm in re.finditer(r'(?<![\w$])([0-9][\w$]*|[A-Za-z_$][\w$]*)\s*->', rb):
                    nm = lmm.group(1)
                    if not re.fullmatch(r'[A-Za-z_$][\w$]*', nm) or nm in ('this', 'super'):
                        bad_lambdas.append(nm)
                for j, bad in enumerate(dict.fromkeys(bad_lambdas)):
                    new = 'lambdaParam%d' % j
                    rb = re.sub(r'(?<![\w$])[A-Za-z_$][\w$]*(?=\s*/\*\s*\$VF was:\s*' + re.escape(bad) + r'\s*\*/)', new, rb)
                    rb = re.sub(r'(?<![\w$])' + re.escape(bad) + r'(?=\s*->)', new, rb)
                    stats['lambda_param_fixed'] += 1
                # Prior sanitize_all renamed Java-keyword method calls to name_.
                for kw in ('volatile', 'class', 'short', 'protected', 'throws'):
                    rb2 = re.sub(r'(?<![\w$])' + kw + r'(?=\s*\()', kw + '_', rb)
                    if rb2 != rb:
                        rb = rb2; stats['keyword_call_fixed'] += 1
                # replace body text only (keep current signature)
                if allow_crypto and is_crypto:
                    rb = ('try {\n' + rb + '\n} catch (RuntimeException var_d01_exc) {\n'
                          '   throw var_d01_exc;\n} catch (Exception var_d01_exc) {\n'
                          '   throw new RuntimeException(var_d01_exc);\n}')
                    stats['crypto_wrapped'] += 1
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
