import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Dump source override/hide groups (from javac Elements.overrides/hides) for remaining methods. */
public class rd_rename_DumpGroups extends rd_rename_Core {
    static Map<String, String> parent = new HashMap<String, String>();
    static String find(String x) {
        String q = parent.get(x);
        if (q == null) { parent.put(x, x); return x; }
        if (!q.equals(x)) { String r = find(q); parent.put(x, r); return r; }
        return x;
    }
    static void union(String a, String b) {
        String ra = find(a), rb = find(b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }
    public static void main(String[] args) throws Exception {
        String outPath = null;
        for (int i = 0; i < args.length; i++) if (args[i].equals("--groups-out")) outPath = args[++i];
        Config cfg = config(args, 0);
        Analysis a = analyze(cfg);
        List<String[]> pairs = sourceOverridePairs(a);
        for (String[] pr : pairs) union(pr[0], pr[1]);
        Map<String, List<Decl>> groups = new LinkedHashMap<String, List<Decl>>();
        for (Decl d : a.decls) {
            if (!d.kind.equals("METHOD")) continue;
            String r = find(d.key);
            List<Decl> g = groups.get(r);
            if (g == null) { g = new ArrayList<Decl>(); groups.put(r, g); }
            g.add(d);
        }
        PrintWriter w = new PrintWriter(new OutputStreamWriter(new FileOutputStream(outPath), StandardCharsets.UTF_8));
        for (Map.Entry<String, List<Decl>> e : groups.entrySet()) {
            List<Decl> g = e.getValue();
            if (g.size() < 2) continue;
            for (Decl d : g) w.println(e.getKey() + "\t" + d.key + "\t" + d.name + "\t" + d.desc + "\t" + d.file);
        }
        w.close();
        System.out.println("overridePairs=" + pairs.size() + " groups>1=" + countMulti(groups) + " methods=" + countMethods(groups));
    }
    static int countMulti(Map<String, List<Decl>> groups) { int n=0; for (List<Decl> g: groups.values()) if (g.size()>1) n++; return n; }
    static int countMethods(Map<String, List<Decl>> groups) { int n=0; for (List<Decl> g: groups.values()) if (g.size()>1) n += g.size(); return n; }
}
