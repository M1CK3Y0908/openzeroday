import com.sun.source.tree.CompilationUnitTree;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Normalization audit for a renamed tree.
 *
 * Inputs: original tree, renamed tree, and the effective mapping that the Apply
 * tool reported (old key -> final new simple name; includes auto ctors and
 * auto-propagated override groups).
 *
 * Checks:
 *  1. Independently rebuild the expected renamed text from the ORIGINAL
 *     javac inventory and the effective mapping: every mapped declaration name
 *     token and every reference token whose target is mapped is replaced;
 *     nothing else.  The renamed file must equal that text byte-for-byte.
 *  2. The set of output files must equal the expected old->new file mapping
 *     (top-level type rename => <NewSimple>.java; otherwise unchanged).
 *  3. Re-parse/re-attribute the renamed tree and match declarations by file and
 *     source-order ordinal: same kinds, expected new names, same ref counts and
 *     same per-role reference histograms.  This catches accidental resolution
 *     changes (e.g. captured names or broken overrides).
 *
 * Exit 0 only on PASS.
 */
public class rd_rename_Audit extends rd_rename_Core {

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        Path orig = null, renamed = null, effPath = null, reportPath = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--orig")) orig = Paths.get(args[++i]);
            else if (args[i].equals("--renamed")) renamed = Paths.get(args[++i]);
            else if (args[i].equals("--effective")) effPath = Paths.get(args[++i]);
            else if (args[i].equals("--report")) reportPath = Paths.get(args[++i]);
        }
        if (orig == null) orig = Paths.get("src/main/java");
        if (renamed == null) renamed = Paths.get("work/deobf/rd/rename/proto_src");
        if (effPath == null) effPath = renamed.resolve("mapping_effective.json");
        if (reportPath == null) reportPath = Paths.get("work/deobf/rd/rename/proto_audit_report.json");

        Config c1 = config(args, 0);
        c1.srcDir = orig;
        if (c1.includePrefix == null || c1.includePrefix.isEmpty()) c1.includePrefix = "zeroday/";
        Config c2 = config(args, 0);
        c2.srcDir = renamed;
        c2.includePrefix = c1.includePrefix;
        List<String> errors = new ArrayList<String>();
        Analysis a1 = analyze(c1);
        Analysis a2 = analyze(c2);
        LinkedHashMap<String, String> eff = rd_rename_Apply.readMapping(effPath);
        if (a1.diagnosticErrors > 0) errors.add("orig tree has javac errors: " + a1.diagnosticErrors);
        if (a2.diagnosticErrors > 0) errors.add("renamed tree has javac errors: " + a2.diagnosticErrors);
        Map<String, List<Decl>> a1ByFile = new HashMap<String, List<Decl>>();
        for (Decl d : a1.decls) {
            List<Decl> l = a1ByFile.get(d.file);
            if (l == null) { l = new ArrayList<Decl>(); a1ByFile.put(d.file, l); }
            l.add(d);
        }
        Map<String, List<Decl>> a2ByFile = new HashMap<String, List<Decl>>();
        for (Decl d : a2.decls) {
            List<Decl> l = a2ByFile.get(d.file);
            if (l == null) { l = new ArrayList<Decl>(); a2ByFile.put(d.file, l); }
            l.add(d);
        }
        // references grouped by the file they occur in (target may live elsewhere)
        Map<Integer, List<Object[]>> refsBySourceFile = new HashMap<Integer, List<Object[]>>();
        for (Decl d : a1.decls) {
            for (int[] r : d.refs) {
                List<Object[]> l = refsBySourceFile.get(r[0]);
                if (l == null) { l = new ArrayList<Object[]>(); refsBySourceFile.put(r[0], l); }
                l.add(new Object[]{d, r});
            }
        }

        // ---- expected file map
        Map<String, String> newRel = new LinkedHashMap<String, String>();
        for (String rel : a1.run.relPaths) newRel.put(rel, rel);
        for (Decl d : a1.decls) {
            if (!d.key.startsWith("T:") || !Boolean.TRUE.equals(d.flags.get("isTopLevel"))) continue;
            String nn = eff.get(d.key);
            if (nn == null) continue;
            String rel = d.file;
            int slash = rel.lastIndexOf('/');
            String dir = slash >= 0 ? rel.substring(0, slash + 1) : "";
            newRel.put(rel, dir + nn + ".java");
        }
        Set<String> expectedFiles = new HashSet<String>(newRel.values());
        Set<String> actualFiles = new HashSet<String>(a2.run.relPaths);
        for (String s : expectedFiles) if (!actualFiles.contains(s)) errors.add("missing renamed file: " + s);
        for (String s : actualFiles) if (!expectedFiles.contains(s)) errors.add("unexpected renamed file: " + s);

        // ---- 1) independent expected-text rebuild
        Map<String, Integer> a1Idx = new HashMap<String, Integer>();
        for (int i = 0; i < a1.run.relPaths.size(); i++) a1Idx.put(a1.run.relPaths.get(i), i);
        Map<String, Integer> a2Idx = new HashMap<String, Integer>();
        for (int i = 0; i < a2.run.relPaths.size(); i++) a2Idx.put(a2.run.relPaths.get(i), i);

        int filesCompared = 0, textsEqual = 0, changedTokens = 0, fileMismatch = 0;
        int maxDiffShown = 0;
        for (int fi = 0; fi < a1.run.relPaths.size(); fi++) {
            String oldRel = a1.run.relPaths.get(fi);
            String nrel = newRel.get(oldRel);
            if (nrel == null) nrel = oldRel;
            Integer ni = a2Idx.get(nrel);
            if (ni == null) { errors.add("no renamed text for " + nrel); continue; }
            String origText = a1.run.texts.get(fi);
            List<Edit> edits = new ArrayList<Edit>();
            List<Decl> fileDecls = a1ByFile.get(oldRel);
            if (fileDecls == null) fileDecls = Collections.emptyList();
            // declaration tokens
            for (Decl d : fileDecls) {
                String nn = eff.get(d.key);
                if (nn == null) continue;
                String old = rd_rename_Apply.oldToken(d);
                if (old == null || old.equals(nn)) continue;
                if (d.nameStart < 0) { errors.add("mapped decl without name position: " + d.key); continue; }
                edits.add(newEdit(d.nameStart, d.nameEnd, nn, "DECL " + d.key, origText, old, errors));
            }
            // reference tokens in this file (targets may be declared elsewhere)
            List<Object[]> fileRefs = refsBySourceFile.get(fi);
            if (fileRefs == null) fileRefs = Collections.emptyList();
            for (Object[] pair : fileRefs) {
                Decl d = (Decl) pair[0];
                int[] r = (int[]) pair[1];
                String nn = eff.get(d.key);
                if (nn == null) continue;
                String old = rd_rename_Apply.oldToken(d);
                if (old == null || old.equals(nn)) continue;
                int role = r[3];
                if (role == ROLE_CTOR_THIS || role == ROLE_CTOR_SUPER || role == ROLE_CTOR_MREF) continue;
                edits.add(newEdit(r[1], r[2], nn, "REF " + d.key + ":" + roleName(role), origText, old, errors));
            }
            Collections.sort(edits, new Comparator<Edit>() {
                public int compare(Edit x, Edit y) {
                    if (x.s != y.s) return Integer.compare(x.s, y.s);
                    return Integer.compare(x.e, y.e);
                }
            });
            // drop exact duplicates, check overlaps
            List<Edit> uniq = new ArrayList<Edit>();
            for (Edit ed : edits) {
                if (ed == null) continue;
                if (!uniq.isEmpty()) {
                    Edit p = uniq.get(uniq.size() - 1);
                    if (ed.s < p.e) {
                        if (ed.s == p.s && ed.e == p.e && ed.repl.equals(p.repl)) continue;
                        errors.add("expected-edit overlap in " + oldRel + ": " + p.why + " vs " + ed.why);
                        continue;
                    }
                }
                uniq.add(ed);
            }
            StringBuilder sb = new StringBuilder(origText.length() + 64);
            int pos = 0;
            for (Edit ed : uniq) {
                sb.append(origText, pos, ed.s).append(ed.repl);
                pos = ed.e;
                changedTokens++;
            }
            sb.append(origText, pos, origText.length());
            String expected = sb.toString();
            String actual = a2.run.texts.get(ni);
            filesCompared++;
            if (expected.equals(actual)) {
                textsEqual++;
            } else {
                fileMismatch++;
                if (maxDiffShown < 10) {
                    maxDiffShown++;
                    int lim = Math.min(expected.length(), actual.length());
                    int k = 0;
                    while (k < lim && expected.charAt(k) == actual.charAt(k)) k++;
                    errors.add("text mismatch " + oldRel + " -> " + nrel + " at char " + k
                            + ": expected ..." + safe(expected, k, 60) + "... actual ..." + safe(actual, k, 60) + "...");
                }
            }
        }

        // ---- 3) structural match by file + ordinal
        int declsMatched = 0, refsMatched = 0;
        for (Map.Entry<String, List<Decl>> e : a1ByFile.entrySet()) {
            String oldRel = e.getKey();
            String nrel = newRel.get(oldRel);
            if (nrel == null) nrel = oldRel;
            List<Decl> l1 = e.getValue();
            List<Decl> l2 = a2ByFile.get(nrel);
            Collections.sort(l1, new Comparator<Decl>() {
                public int compare(Decl x, Decl y) { return Integer.compare(x.ordinal, y.ordinal); }
            });
            if (l2 == null) { errors.add("renamed file has no declarations: " + nrel); continue; }
            Collections.sort(l2, new Comparator<Decl>() {
                public int compare(Decl x, Decl y) { return Integer.compare(x.ordinal, y.ordinal); }
            });
            if (l1.size() != l2.size()) {
                errors.add("declaration count differs for " + nrel + ": " + l1.size() + " vs " + l2.size());
                continue;
            }
            for (int i = 0; i < l1.size(); i++) {
                Decl d1 = l1.get(i), d2 = l2.get(i);
                if (!d1.kind.equals(d2.kind)) {
                    errors.add("decl kind differs at " + nrel + "#" + i + ": " + d1.kind + " vs " + d2.kind);
                    continue;
                }
                String expected = eff.containsKey(d1.key) ? eff.get(d1.key) : rd_rename_Apply.oldToken(d1);
                String got = d2.kind.equals("CONSTRUCTOR") ? d2.sourceName : d2.name;
                if (expected != null && !expected.equals(got)) {
                    errors.add("decl name differs at " + nrel + "#" + i + " (" + d1.key + "): expected '" + expected + "' got '" + got + "'");
                }
                // ref role histograms must be identical
                if (d1.refCount != d2.refCount) {
                    errors.add("refCount differs for " + d1.key + ": " + d1.refCount + " vs " + d2.refCount);
                }
                int[] h1 = roleHist(d1), h2 = roleHist(d2);
                if (!Arrays.equals(h1, h2)) {
                    errors.add("ref role histogram differs for " + d1.key + " -> " + d2.key);
                }
                declsMatched++;
                refsMatched += d2.refCount;
            }
        }
        if (a1.totalRefs != a2.totalRefs) errors.add("total refs differ: " + a1.totalRefs + " vs " + a2.totalRefs);

        LinkedHashMap<String, Object> rep = new LinkedHashMap<String, Object>();
        rep.put("status", errors.isEmpty() ? "PASS" : "FAIL");
        rep.put("orig", c1.srcDir.toString());
        rep.put("renamed", c2.srcDir.toString());
        rep.put("effectiveMapping", effPath.toString());
        rep.put("mappingEntries", eff.size());
        rep.put("filesCompared", filesCompared);
        rep.put("textsEqual", textsEqual);
        rep.put("fileMismatch", fileMismatch);
        rep.put("changedIdentifierTokens", changedTokens);
        rep.put("declsMatched", declsMatched);
        rep.put("refsMatched", refsMatched);
        rep.put("origRefs", a1.totalRefs);
        rep.put("renamedRefs", a2.totalRefs);
        rep.put("origJavacErrors", a1.diagnosticErrors);
        rep.put("renamedJavacErrors", a2.diagnosticErrors);
        rep.put("renamedFiles", a2.run.relPaths.size());
        rep.put("errors", errors);
        rep.put("seconds", (System.currentTimeMillis() - t0) / 1000.0);
        Files.createDirectories(reportPath.getParent());
        Files.write(reportPath, toJson(rep).getBytes(StandardCharsets.UTF_8));
        System.out.println("AUDIT " + rep.get("status") + " files=" + filesCompared + " textsEqual=" + textsEqual
                + " changedTokens=" + changedTokens + " declsMatched=" + declsMatched + " refsMatched=" + refsMatched
                + " errors=" + errors.size());
        for (int i = 0; i < errors.size() && i < 25; i++) System.out.println("  " + errors.get(i));
        System.exit(errors.isEmpty() ? 0 : 1);
    }

    static class Edit {
        int s, e;
        String repl, why;
    }

    static Edit newEdit(int s, int e, String repl, String why, String text, String old, List<String> errors) {
        if (s < 0 || e < s || e > text.length()) {
            errors.add("bad expected edit range [" + s + "," + e + ") " + why);
            return null;
        }
        String have = text.substring(s, e);
        if (!have.equals(old)) {
            errors.add("expected-edit token mismatch [" + s + "," + e + ") " + why + ": '" + have + "' != '" + old + "'");
            return null;
        }
        Edit ed = new Edit();
        ed.s = s; ed.e = e; ed.repl = repl; ed.why = why;
        return ed;
    }

    static int[] roleHist(Decl d) {
        int[] h = new int[ROLE_NAMES.length];
        for (int[] r : d.refs) h[r[3]]++;
        return h;
    }

    static String safe(String s, int k, int n) {
        if (s == null) return "";
        int a = Math.max(0, k - 10);
        int b = Math.min(s.length(), a + n);
        return s.substring(a, b).replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
