import com.sun.source.tree.CompilationUnitTree;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/**
 * Full identifier renamer over the javac symbol inventory.
 *
 * Usage:
 *   java -Xmx8g -cp work/deobf/rd/rename/classes;<jdk8>/lib/tools.jar \
 *        rd_rename_Apply --src src/main/java \
 *        --out work/deobf/rd/rename/proto_src \
 *        --mapping work/deobf/rd/rename/proto_mapping.json \
 *        --report work/deobf/rd/rename/proto_apply_report.json \
 *        --template ... --unsynth ... --sdk ... --include-prefix zeroday/
 *
 * Mapping file: flat JSON object {"<stable symbol key or uid>": "<newSimpleName>"}
 * or TSV lines "key<TAB>newName[<TAB>note]" (# comments allowed).
 *
 * Rules:
 *  - Only declaration identifier tokens and reference identifier tokens of mapped
 *    symbols are rewritten (plus the top-level file rename when a top-level type
 *    is mapped). No literal/comment/operator edits.
 *  - Constructors follow their class automatically: mapping T:old -> New makes
 *    every C:old#desc constructor named New and every `new Old`/`this`/`super`
 *    reference consistent. Explicit C: entries must agree with the class name.
 *  - Source override/implementation groups are kept consistent: if any method of
 *    an override group is mapped, all members are moved to the same new name.
 *  - External contract overrides, native methods, enum constants, serialized
 *    field names, Expose-only fields, main and native-holding classes are
 *    rejected unless --allow-contract is passed (the mapping author must have
 *    evidence; javac cannot prove reflection/serialization safety).
 */
public class rd_rename_Apply extends rd_rename_Core {

    static class Edit {
        int start, end;
        String repl;
        String why;
    }

    static class UF {
        Map<String, String> p = new HashMap<String, String>();
        String find(String x) {
            String q = p.get(x);
            if (q == null) { p.put(x, x); return x; }
            if (!q.equals(x)) { String r = find(q); p.put(x, r); return r; }
            return x;
        }
        void union(String a, String b) {
            String ra = find(a), rb = find(b);
            if (!ra.equals(rb)) p.put(ra, rb);
        }
    }

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        Path out = null, mappingPath = null, reportPath = null;
        boolean allowContract = false;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--out")) out = Paths.get(args[++i]);
            else if (args[i].equals("--mapping")) mappingPath = Paths.get(args[++i]);
            else if (args[i].equals("--report")) reportPath = Paths.get(args[++i]);
            else if (args[i].equals("--allow-contract")) allowContract = true;
        }
        if (out == null) out = Paths.get("work/deobf/rd/rename/out");
        if (mappingPath == null) { System.err.println("missing --mapping"); System.exit(2); }
        if (reportPath == null) reportPath = out.resolve("apply_report.json");
        Config cfg = config(args, 0);
        if (cfg.includePrefix == null || cfg.includePrefix.isEmpty()) cfg.includePrefix = "zeroday/";
        Analysis a = analyze(cfg);
        run = a.run;
        cur = a;
        Map<String, Integer> fileIdx = new HashMap<String, Integer>();
        for (int i = 0; i < a.run.relPaths.size(); i++) fileIdx.put(a.run.relPaths.get(i), i);
        nativeOwners = new HashSet<String>();
        for (Decl d : a.decls) {
            if (d.kind.equals("METHOD") && d.element instanceof ExecutableElement
                    && ((ExecutableElement) d.element).getModifiers().contains(Modifier.NATIVE)) {
                nativeOwners.add(d.ownerBinary);
            }
        }
        System.out.println("analyzed files=" + a.run.cus.size() + " decls=" + a.decls.size()
                + " refs=" + a.totalRefs + " errors=" + a.diagnosticErrors);
        List<String> errors = new ArrayList<String>();
        List<String> warnings = new ArrayList<String>();
        if (a.diagnosticErrors > 0) errors.add("SOURCE DOES NOT COMPILE: " + a.diagnosticErrors + " javac errors");

        // ---------------------------------------------------------- mapping
        LinkedHashMap<String, String> raw = readMapping(mappingPath);
        Map<Decl, String> newNames = new LinkedHashMap<Decl, String>();
        List<String> explicitKeys = new ArrayList<String>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            String k = e.getKey();
            String nn = e.getValue();
            Decl d = a.byKey.get(k);
            if (d == null) d = a.byUid.get(k);
            if (d == null) { errors.add("unknown symbol key: " + k); continue; }
            if (newNames.containsKey(d)) { errors.add("duplicate mapping for " + d.key); continue; }
            if (nn == null || !isValidJavaIdentifier(nn)) {
                errors.add("invalid new identifier '" + nn + "' for " + k);
                continue;
            }
            if (d.key.startsWith("T:")) {
                if (Boolean.TRUE.equals(d.flags.get("isAnonymous")) || d.name.isEmpty()) {
                    errors.add("cannot rename anonymous/local class: " + d.key); continue;
                }
            }
            newNames.put(d, nn);
            explicitKeys.add(k);
        }
        int explicitCount = newNames.size();

        // constructors follow class
        List<String> ctorDerived = new ArrayList<String>();
        for (Decl d : a.decls) {
            if (!d.key.startsWith("C:")) continue;
            Decl td = a.byKey.get("T:" + d.ownerBinary);
            if (td != null && newNames.containsKey(td)) {
                String want = newNames.get(td);
                String have = newNames.get(d);
                if (have != null && !have.equals(want)) {
                    errors.add("constructor " + d.key + " mapped to '" + have + "' but owner class maps to '" + want + "'");
                } else if (have == null) {
                    newNames.put(d, want);
                    ctorDerived.add(d.key);
                }
            } else if (newNames.containsKey(d)) {
                // ctor mapped without class mapping: only legal as no-op
                if (!newNames.get(d).equals(d.sourceName)) {
                    errors.add("constructor " + d.key + " mapped without its class; must equal class simple name '" + d.sourceName + "'");
                }
            }
        }

        // override/implementation groups among source methods
        UF uf = new UF();
        List<String[]> pairs = sourceOverridePairs(a);
        for (String[] pr : pairs) uf.union(pr[0], pr[1]);
        Map<String, List<Decl>> comps = new LinkedHashMap<String, List<Decl>>();
        for (Decl d : a.decls) {
            if (!d.kind.equals("METHOD")) continue;
            if (!uf.p.containsKey(d.key)) continue;
            String root = uf.find(d.key);
            List<Decl> l = comps.get(root);
            if (l == null) { l = new ArrayList<Decl>(); comps.put(root, l); }
            l.add(d);
        }
        List<String> autoPropagated = new ArrayList<String>();
        for (Map.Entry<String, List<Decl>> ce : comps.entrySet()) {
            List<Decl> members = ce.getValue();
            String target = null;
            for (Decl m : members) {
                String nn = newNames.get(m);
                if (nn != null) {
                    if (target == null) target = nn;
                    else if (!target.equals(nn)) {
                        errors.add("override group conflict: " + m.key + " -> '" + nn + "' vs group target '" + target + "'");
                    }
                }
            }
            if (target == null) continue;
            for (Decl m : members) {
                if (!newNames.containsKey(m)) {
                    newNames.put(m, target);
                    autoPropagated.add(m.key + " => " + target + " (from override group of " + members.get(0).key + ")");
                }
            }
        }

        // ---------------------------------------------------------- contract gate
        if (!allowContract) {
            for (Map.Entry<Decl, String> e : new ArrayList<Map.Entry<Decl, String>>(newNames.entrySet())) {
                Decl d = e.getKey();
                String nn = e.getValue();
                if (nn.equals(oldToken(d))) continue;
                List<String> reasons = contractReasons(a, d);
                if (!reasons.isEmpty()) {
                    errors.add("contract gate: " + d.key + " (" + d.kind + " " + d.name + ") flagged " + reasons
                            + "; pass --allow-contract with evidence if truly safe");
                }
            }
        }

        // ---------------------------------------------------------- namespace checks
        // type binary names
        Map<String, String> typeNewBinary = new HashMap<String, String>();
        for (Decl d : a.decls) {
            if (!d.key.startsWith("T:")) continue;
            typeNewBinary.put(d.binaryName, newBinary(a, d, newNames));
        }
        Map<String, String> binSeen = new HashMap<String, String>();
        for (Decl d : a.decls) {
            if (!d.key.startsWith("T:")) continue;
            String nb = typeNewBinary.get(d.binaryName);
            String prev = binSeen.put(nb, d.key);
            if (prev != null) errors.add("type binary-name collision: " + d.key + " and " + prev + " -> " + nb);
        }
        // top-level file names
        Map<String, String> newRelByOld = new LinkedHashMap<String, String>();
        Map<String, String> relSeen = new HashMap<String, String>();
        for (int i = 0; i < a.run.relPaths.size(); i++) {
            String rel = a.run.relPaths.get(i);
            newRelByOld.put(rel, rel);
        }
        for (Decl d : a.decls) {
            if (!d.key.startsWith("T:") || !Boolean.TRUE.equals(d.flags.get("isTopLevel"))) continue;
            String rel = d.file;
            String base = rel.substring(rel.lastIndexOf('/') + 1);
            String oldSimple = d.name;
            if (newNames.containsKey(d)) {
                if (!base.equals(oldSimple + ".java")) {
                    errors.add("top-level file base differs from class name: " + rel + " vs " + oldSimple);
                }
                String dir = rel.substring(0, rel.lastIndexOf('/') + 1);
                newRelByOld.put(rel, dir + newNames.get(d) + ".java");
            }
        }
        for (String nr : newRelByOld.values()) {
            String prev = relSeen.put(nr, nr);
            if (prev != null) errors.add("output file collision: " + nr);
        }
        // field names per owner
        Map<String, String> fieldSeen = new HashMap<String, String>();
        for (Decl d : a.decls) {
            if (!d.kind.equals("FIELD") && !d.kind.equals("ENUM_CONSTANT")) continue;
            String fn = finalName(d, newNames);
            String k = d.ownerBinary + "#" + fn;
            String prev = fieldSeen.put(k, d.key);
            if (prev != null) errors.add("field/constant name collision in " + d.ownerBinary + ": '" + fn + "' (" + prev + " and " + d.key + ")");
        }
        // method signatures per owner
        Map<String, String> methSeen = new HashMap<String, String>();
        for (Decl d : a.decls) {
            if (!d.kind.equals("METHOD")) continue;
            String fn = finalName(d, newNames);
            String k = d.ownerBinary + "#" + fn + "(" + paramsPart(d.desc);
            String prev = methSeen.put(k, d.key);
            if (prev != null) errors.add("method signature collision in " + d.ownerBinary + ": '" + fn + paramsPart(d.desc) + "' (" + prev + " and " + d.key + ")");
        }
        // type params / locals / params per ownerKey
        Map<String, String> varSeen = new HashMap<String, String>();
        for (Decl d : a.decls) {
            if (!(d.kind.equals("TYPE_PARAMETER") || d.kind.equals("PARAMETER")
                    || d.kind.equals("LOCAL_VARIABLE") || d.kind.equals("EXCEPTION_PARAMETER")
                    || d.kind.equals("RESOURCE_VARIABLE"))) continue;
            if (!newNames.containsKey(d)) continue;
            String fn = finalName(d, newNames);
            if (fn.equals(oldToken(d))) continue;
            String k = d.ownerKey + "#" + fn;
            String prev = varSeen.put(k, d.key);
            if (prev != null) errors.add("local/type-param name collision in scope " + d.ownerKey + ": '" + fn + "' (" + prev + " and " + d.key + ")");
        }
        // conservative capture check: new name must not already be an identifier
        // token in any file where the renamed symbol is declared or referenced,
        // unless every declaration already carrying that name is mapped to it too.
        Map<String, Map<String, List<Decl>>> declsByFileOldName = new HashMap<String, Map<String, List<Decl>>>();
        for (Decl d : a.decls) {
            String old = oldToken(d);
            if (old == null || old.isEmpty()) continue;
            Map<String, List<Decl>> m = declsByFileOldName.get(d.file);
            if (m == null) { m = new HashMap<String, List<Decl>>(); declsByFileOldName.put(d.file, m); }
            List<Decl> l = m.get(old);
            if (l == null) { l = new ArrayList<Decl>(); m.put(old, l); }
            l.add(d);
        }
        Set<String> captureChecked = new HashSet<String>();
        for (Map.Entry<Decl, String> e : newNames.entrySet()) {
            Decl d = e.getKey();
            String nn = e.getValue();
            String old = oldToken(d);
            if (old == null || nn.equals(old)) continue;
            if (!captureChecked.add(d.key + "=>" + nn)) continue;
            Set<Integer> files = new TreeSet<Integer>();
            Integer dfi = fileIdx.get(d.file);
            if (dfi != null) files.add(dfi);
            for (int[] r : d.refs) files.add(Integer.valueOf(r[0]));
            for (int fi : files) {
                Set<String> toks = a.identifierNamesByFile.get(fi);
                if (!toks.contains(nn)) continue;
                Map<String, List<Decl>> byName = declsByFileOldName.get(a.run.relPaths.get(fi));
                List<Decl> existing = byName == null ? null : byName.get(nn);
                boolean ok = existing != null && !existing.isEmpty();
                if (ok) {
                    for (Decl x : existing) {
                        if (x == d) continue;
                        String xnn = newNames.get(x);
                        if (xnn == null || !xnn.equals(nn)) { ok = false; break; }
                    }
                }
                if (!ok) {
                    errors.add("new name '" + nn + "' for " + d.key + " already occurs as an identifier in "
                            + a.run.relPaths.get(fi) + " (possible capture/clash; choose a fresh name)");
                }
            }
        }

        if (!errors.isEmpty()) {
            System.out.println("VALIDATION FAILED: " + errors.size() + " errors");
            for (int i = 0; i < errors.size() && i < 60; i++) System.out.println("  " + errors.get(i));
            if (reportPath != null) {
                LinkedHashMap<String, Object> rep = new LinkedHashMap<String, Object>();
                rep.put("status", "FAILED_VALIDATION");
                rep.put("errors", errors);
                rep.put("mappedInput", raw.size());
                rep.put("seconds", (System.currentTimeMillis() - t0) / 1000.0);
                Files.createDirectories(reportPath.getParent());
                Files.write(reportPath, toJson(rep).getBytes(StandardCharsets.UTF_8));
            }
            System.exit(1);
            return;
        }

        // ---------------------------------------------------------- edits
        Map<Integer, List<Edit>> editsByFile = new TreeMap<Integer, List<Edit>>();
        // declaration tokens
        for (Map.Entry<Decl, String> e : newNames.entrySet()) {
            Decl d = e.getKey();
            if (d.nameStart < 0) continue;
            String old = oldToken(d);
            String nn = e.getValue();
            if (nn.equals(old)) continue;
            addEdit(editsByFile, fileIdx.get(d.file), d.nameStart, d.nameEnd, nn, "DECL:" + d.key, old, errors);
        }
        // reference tokens
        for (Decl d : a.decls) {
            String nn = newNames.get(d);
            if (nn == null) continue;
            if (d.nameStart < 0 && !d.key.startsWith("C:")) continue;
            String old = oldToken(d);
            for (int[] r : d.refs) {
                int role = r[3];
                if (role == ROLE_CTOR_THIS || role == ROLE_CTOR_SUPER || role == ROLE_CTOR_MREF) continue;
                addEdit(editsByFile, r[0], r[1], r[2], nn, "REF:" + d.key + ":" + roleName(role), old, errors);
            }
        }
        if (!errors.isEmpty()) {
            System.out.println("EDIT VERIFICATION FAILED: " + errors.size() + " errors");
            for (int i = 0; i < errors.size() && i < 60; i++) System.out.println("  " + errors.get(i));
            if (reportPath != null) {
                LinkedHashMap<String, Object> rep = new LinkedHashMap<String, Object>();
                rep.put("status", "FAILED_EDIT_VERIFY");
                rep.put("errors", errors);
                Files.createDirectories(reportPath.getParent());
                Files.write(reportPath, toJson(rep).getBytes(StandardCharsets.UTF_8));
            }
            System.exit(1);
            return;
        }
        // resolve overlaps
        int editCount = 0;
        Map<Integer, List<Edit>> finalByFile = new TreeMap<Integer, List<Edit>>();
        for (Map.Entry<Integer, List<Edit>> fe : editsByFile.entrySet()) {
            List<Edit> l = fe.getValue();
            Collections.sort(l, new Comparator<Edit>() {
                public int compare(Edit x, Edit y) {
                    if (x.start != y.start) return Integer.compare(x.start, y.start);
                    return Integer.compare(x.end, y.end);
                }
            });
            List<Edit> merged = new ArrayList<Edit>();
            for (Edit ed : l) {
                if (!merged.isEmpty()) {
                    Edit p = merged.get(merged.size() - 1);
                    if (ed.start < p.end) {
                        if (ed.start == p.start && ed.end == p.end && ed.repl.equals(p.repl)) continue;
                        errors.add("overlapping edits in " + a.run.relPaths.get(fe.getKey()) + ": [" + p.start + "," + p.end + ") "
                                + p.why + " vs [" + ed.start + "," + ed.end + ") " + ed.why);
                        continue;
                    }
                }
                merged.add(ed);
            }
            finalByFile.put(fe.getKey(), merged);
            editCount += merged.size();
        }
        if (!errors.isEmpty()) {
            System.out.println("OVERLAP FAILED: " + errors.size());
            for (int i = 0; i < errors.size() && i < 40; i++) System.out.println("  " + errors.get(i));
            System.exit(1);
            return;
        }

        // output dir must be absent or empty (avoid mixing stale files)
        if (Files.exists(out)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(out)) {
                if (ds.iterator().hasNext()) {
                    System.err.println("output dir exists and is not empty: " + out.toAbsolutePath());
                    System.exit(2);
                }
            }
        }
        Files.createDirectories(out);

        // ---------------------------------------------------------- write
        int filesChanged = 0;
        List<String> fileRenames = new ArrayList<String>();
        for (int fi = 0; fi < a.run.relPaths.size(); fi++) {
            String rel = a.run.relPaths.get(fi);
            String text = a.run.texts.get(fi);
            List<Edit> eds = finalByFile.get(fi);
            String newText = text;
            if (eds != null && !eds.isEmpty()) {
                StringBuilder sb = new StringBuilder(text.length() + 64);
                int pos = 0;
                for (Edit ed : eds) {
                    sb.append(text, pos, ed.start);
                    sb.append(ed.repl);
                    pos = ed.end;
                }
                sb.append(text, pos, text.length());
                newText = sb.toString();
                filesChanged++;
            }
            String nrel = newRelByOld.get(rel);
            if (!nrel.equals(rel)) fileRenames.add(rel + " -> " + nrel);
            Path dest = out.resolve(nrel);
            Files.createDirectories(dest.getParent());
            Files.write(dest, newText.getBytes(StandardCharsets.UTF_8));
        }

        // ---------------------------------------------------------- report
        LinkedHashMap<String, Object> rep = new LinkedHashMap<String, Object>();
        rep.put("status", "APPLIED");
        rep.put("src", cfg.srcDir.toString());
        rep.put("out", out.toString());
        rep.put("mappingFile", mappingPath.toString());
        rep.put("filesTotal", a.run.relPaths.size());
        rep.put("filesChanged", filesChanged);
        rep.put("edits", editCount);
        rep.put("explicitMappings", explicitCount);
        rep.put("mappedDeclarations", newNames.size());
        rep.put("autoDerivedConstructors", ctorDerived.size());
        rep.put("autoDerivedConstructorsSample", cap(ctorDerived, 30));
        rep.put("autoPropagatedOverrides", autoPropagated.size());
        rep.put("autoPropagatedOverridesSample", cap(autoPropagated, 40));
        rep.put("fileRenames", fileRenames);
        rep.put("warnings", warnings);
        rep.put("errors", Collections.emptyList());
        rep.put("seconds", (System.currentTimeMillis() - t0) / 1000.0);
        Files.createDirectories(reportPath.getParent());
        Files.write(reportPath, toJson(rep).getBytes(StandardCharsets.UTF_8));

        // effective mapping (oldKey -> final newName), includes derived ctor and override propagation
        LinkedHashMap<String, String> eff = new LinkedHashMap<String, String>();
        for (Map.Entry<Decl, String> e : newNames.entrySet()) eff.put(e.getKey().key, e.getValue());
        Files.write(out.resolve("mapping_effective.json"), toJson(eff).getBytes(StandardCharsets.UTF_8));
        System.out.println("APPLIED edits=" + editCount + " filesChanged=" + filesChanged + " mapped=" + newNames.size()
                + " fileRenames=" + fileRenames.size() + " overridesAuto=" + autoPropagated.size()
                + " secs=" + ((System.currentTimeMillis() - t0) / 1000.0));
    }

    // ------------------------------------------------------------------ helpers

    static int fileIndex(Analysis a, String rel) {
        for (int i = 0; i < a.run.relPaths.size(); i++) if (a.run.relPaths.get(i).equals(rel)) return i;
        return -1;
    }

    static List<String> cap(List<String> l, int n) {
        return l.size() <= n ? l : new ArrayList<String>(l.subList(0, n));
    }

    static void addEdit(Map<Integer, List<Edit>> byFile, int fi, int s, int e, String repl, String why,
                        String expectedOld, List<String> errors) {
        if (fi < 0) { errors.add("bad file index for " + why); return; }
        if (s < 0 || e < s || e <= s) { errors.add("bad range [" + s + "," + e + ") for " + why); return; }
        String text = aText(fi);
        if (e > text.length()) { errors.add("range beyond file for " + why); return; }
        String have = text.substring(s, e);
        if (expectedOld != null && !have.equals(expectedOld)) {
            errors.add("token mismatch at [" + s + "," + e + ") in " + cur.run.relPaths.get(fi) + " for " + why
                    + ": source='" + have + "' expected='" + expectedOld + "'");
            return;
        }
        Edit ed = new Edit();
        ed.start = s; ed.end = e; ed.repl = repl; ed.why = why;
        List<Edit> l = byFile.get(fi);
        if (l == null) { l = new ArrayList<Edit>(); byFile.put(fi, l); }
        l.add(ed);
    }

    static String aText(int fi) {
        return cur.run.texts.get(fi);
    }
    static Analysis cur;

    static String oldToken(Decl d) {
        if (d.key.startsWith("C:")) return d.sourceName;
        if (d.name == null || d.name.isEmpty()) return null;
        if (d.name.equals("<init>")) return d.sourceName;
        return d.name;
    }

    static String finalName(Decl d, Map<Decl, String> newNames) {
        String nn = newNames.get(d);
        if (nn != null) return nn;
        String old = oldToken(d);
        return old == null ? "" : old;
    }

    static String paramsPart(String desc) {
        int i = desc.lastIndexOf(')');
        return i >= 0 ? desc.substring(0, i + 1) : desc;
    }

    static boolean isValidJavaIdentifier(String s) {
        if (s == null || s.isEmpty()) return false;
        if (!Character.isJavaIdentifierStart(s.charAt(0))) return false;
        for (int i = 1; i < s.length(); i++) {
            if (!Character.isJavaIdentifierPart(s.charAt(i))) return false;
        }
        return !JAVA_KEYWORDS.contains(s);
    }

    static final Set<String> JAVA_KEYWORDS = new HashSet<String>(Arrays.asList(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null"));

    /** Final binary name of a type decl under the mapping (old binary if unmapped). */
    static String newBinary(Analysis a, Decl d, Map<Decl, String> newNames) {
        if (!newNames.containsKey(d)) return d.binaryName;
        String nn = newNames.get(d);
        if (Boolean.TRUE.equals(d.flags.get("isLocal")) || Boolean.TRUE.equals(d.flags.get("isAnonymous")))
            return d.binaryName;
        if (Boolean.TRUE.equals(d.flags.get("isTopLevel"))) {
            int dot = d.binaryName.lastIndexOf('.');
            String pkg = dot >= 0 ? d.binaryName.substring(0, dot + 1) : "";
            return pkg + nn;
        }
        // nested member: recurse via ownerKey
        Decl parent = a.byKey.get(d.ownerKey);
        if (parent != null) return newBinary(a, parent, newNames) + "$" + nn;
        return d.binaryName;
    }

    /** Contract reasons computed independently of the inventory tool. */
    static List<String> contractReasons(Analysis a, Decl d) {
        List<String> r = new ArrayList<String>();
        ExecutableElement ee = null;
        VariableElement ve = null;
        TypeElement te = null;
        if (d.element instanceof ExecutableElement) ee = (ExecutableElement) d.element;
        if (d.element instanceof VariableElement) ve = (VariableElement) d.element;
        if (d.element instanceof TypeElement) te = (TypeElement) d.element;
        if (d.kind.equals("METHOD")) {
            if (ee.getModifiers().contains(Modifier.NATIVE)) r.add("native_method");
            if (d.name.equals("main") && d.desc.equals("([Ljava/lang/String;)V")) r.add("main_method");
            if (SER_NAMES.contains(d.name)) r.add("serialization_method_name");
            Element enc = ee.getEnclosingElement();
            if (enc instanceof TypeElement) {
                TypeElement owner = (TypeElement) enc;
                String ob = binOf(a.run, owner);
                for (TypeElement s : transitiveSupertypes(a.run, owner)) {
                    String sb = binOf(a.run, s);
                    if (a.sourceTypeBinaries.contains(sb)) continue;
                    for (Element se : s.getEnclosedElements()) {
                        if (se.getKind() != ElementKind.METHOD) continue;
                        ExecutableElement sm = (ExecutableElement) se;
                        if (!sm.getSimpleName().contentEquals(ee.getSimpleName())) continue;
                        boolean ov = false;
                        try {
                            boolean mStatic = ee.getModifiers().contains(Modifier.STATIC);
                            boolean sStatic = sm.getModifiers().contains(Modifier.STATIC);
                            if (mStatic && sStatic) ov = a.run.elements.hides(ee, sm);
                            else ov = a.run.elements.overrides(ee, sm, owner);
                        } catch (RuntimeException ex) { /* ignore */ }
                        if (ov) {
                            r.add("overrides_external:" + sb + "#" + sm.getSimpleName());
                            break;
                        }
                    }
                    if (!r.isEmpty()) break;
                }
            }
        } else if (d.kind.equals("ENUM_CONSTANT")) {
            r.add("enum_constant");
        } else if (d.kind.equals("FIELD")) {
            if (SER_FIELDS.contains(d.name)) r.add("serialization_field_name");
            boolean expose = false, serializedName = false;
            Set<Modifier> mods = ve.getModifiers();
            for (AnnotationMirror am : ve.getAnnotationMirrors()) {
                String at = am.getAnnotationType().toString();
                if (at.endsWith(".SerializedName") || at.equals("SerializedName")) serializedName = true;
                if (at.endsWith(".Expose") || at.equals("Expose")) expose = true;
            }
            if (expose && !serializedName) r.add("Expose_uses_field_name");
            if (!mods.contains(Modifier.STATIC) && !mods.contains(Modifier.TRANSIENT)) {
                Element enc = ve.getEnclosingElement();
                if (enc instanceof TypeElement) {
                    TypeElement owner = (TypeElement) enc;
                    Decl od = a.byElement.get(owner);
                    try {
                        TypeElement ser = a.run.elements.getTypeElement("java.io.Serializable");
                        if (od != null && Boolean.TRUE.equals(od.flags.get("serializable"))) r.add("serializable_instance_field");
                        else if (ser != null && a.run.types.isAssignable(a.run.types.erasure(owner.asType()),
                                a.run.types.erasure(ser.asType()))) r.add("serializable_instance_field");
                    } catch (RuntimeException ex) {
                        // ignore
                    }
                }
            }
            // hiding a supertype field by name: renaming can change resolution
            Element enc = ve.getEnclosingElement();
            if (enc instanceof TypeElement) {
                for (TypeElement s : transitiveSupertypes(a.run, (TypeElement) enc)) {
                    for (Element se : s.getEnclosedElements()) {
                        if ((se.getKind() == ElementKind.FIELD || se.getKind() == ElementKind.ENUM_CONSTANT)
                                && se.getSimpleName().contentEquals(ve.getSimpleName())) {
                            r.add("hides_supertype_field:" + binOf(a.run, s));
                            break;
                        }
                    }
                }
            }
        } else if (d.kind.equals("CLASS") || d.kind.equals("INTERFACE") || d.kind.equals("ENUM")
                || d.kind.equals("ANNOTATION_TYPE")) {
            // JNI binds class names; classes holding native methods must keep their name.
            if (nativeOwners != null && nativeOwners.contains(d.binaryName)) r.add("contains_native_method");
        }
        return r;
    }

    static final Set<String> SER_NAMES = new HashSet<String>(Arrays.asList(
        "readObject", "writeObject", "readResolve", "writeReplace", "readExternal",
        "writeExternal", "readObjectNoData", "writeObjectNoData", "serialVersionUID"));
    static final Set<String> SER_FIELDS = new HashSet<String>(Arrays.asList(
        "serialVersionUID", "serialPersistentFields"));

    static String binOf(JavacRun run, TypeElement te) {
        try { return run.elements.getBinaryName(te).toString(); }
        catch (RuntimeException e) { return String.valueOf(te); }
    }

    // ------------------------------------------------------------------ mapping io

    static LinkedHashMap<String, String> readMapping(Path p) throws IOException {
        String t = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        if (t.startsWith("\ufeff")) t = t.substring(1);
        String tr = t.trim();
        LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
        if (tr.startsWith("{")) {
            new JsonFlat(tr).parseInto(out);
            return out;
        }
        for (String line : t.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            String[] parts = line.split("\t");
            if (parts.length < 2) throw new IOException("bad mapping line: " + line);
            out.put(parts[0].trim(), parts[1].trim());
        }
        return out;
    }

    static class JsonFlat {
        final String s;
        int i = 0;
        JsonFlat(String s) { this.s = s; }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        String str() {
            ws();
            if (i >= s.length() || s.charAt(i) != '"') throw new RuntimeException("expected string at " + i);
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                        default: throw new RuntimeException("bad escape \\" + e);
                    }
                } else sb.append(c);
            }
            throw new RuntimeException("unterminated string");
        }
        void parseInto(Map<String, String> out) {
            ws();
            if (i >= s.length() || s.charAt(i) != '{') throw new RuntimeException("expected {");
            i++;
            ws();
            if (i < s.length() && s.charAt(i) == '}') { i++; return; }
            while (true) {
                String k = str();
                ws();
                if (i >= s.length() || s.charAt(i) != ':') throw new RuntimeException("expected : at " + i);
                i++;
                ws();
                String v = str();
                out.put(k, v);
                ws();
                if (i >= s.length()) throw new RuntimeException("unterminated object");
                char c = s.charAt(i++);
                if (c == '}') return;
                if (c != ',') throw new RuntimeException("expected , or } at " + (i - 1));
            }
        }
    }

    static JavacRun run;
    static Set<String> nativeOwners;

    static void init(Analysis a) { cur = a; run = a.run; }
}
