import com.sun.source.tree.*;
import com.sun.source.util.*;
import com.sun.tools.javac.tree.JCTree;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.lang.model.element.*;
import javax.lang.model.type.*;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.*;

/**
 * Shared javac-based analysis for the rd_rename tools (JDK 8).
 *
 * It parses and attributes the whole restored source tree with the verified
 * classpath, then exposes every declaration with a stable key and every
 * name-bearing reference resolved to the declared element.
 *
 * Keys (snapshot keys; computed from the ORIGINAL names of one snapshot):
 *   T:<binaryName>                              type (class/interface/enum/annotation)
 *   F:<ownerBinary>#<name><fieldDesc>           field
 *   E:<ownerBinary>#<name><fieldDesc>           enum constant
 *   M:<ownerBinary>#<name><methodDesc>          method (methodDesc = (params)ret)
 *   C:<ownerBinary>#<methodDesc>                constructor
 *   TP:<relFile>@<nameStart>:<name>             type parameter
 *   P:<relFile>@<nameStart>:<name>              formal / lambda parameter
 *   L:<relFile>@<nameStart>:<name>              local / catch / resource variable
 *   uid = <relFile>#<ordinal>                   declaration order in file, name-independent
 *
 * nameStart/nameEnd are character offsets into the UTF-8-decoded source text
 * of relFile (relFile is relative to the src root, using '/').
 */
public class rd_rename_Core {

    // ------------------------------------------------------------------ config

    public static class Config {
        public Path srcDir;
        public Path template;
        public Path unsynth;
        public Path sdk;
        public int limit = -1;
        public List<String> onlyFiles = null; // relative paths (for subset debugging)
        public String includePrefix = "";
    }

    public static Config config(String[] args, int from) {
        Config c = new Config();
        for (int i = from; i < args.length; i++) {
            String a = args[i];
            if (a.equals("--src")) c.srcDir = Paths.get(args[++i]);
            else if (a.equals("--template")) c.template = Paths.get(args[++i]);
            else if (a.equals("--unsynth")) c.unsynth = Paths.get(args[++i]);
            else if (a.equals("--sdk")) c.sdk = Paths.get(args[++i]);
            else if (a.equals("--limit")) c.limit = Integer.parseInt(args[++i]);
            else if (a.equals("--include-prefix")) c.includePrefix = args[++i];
            else if (a.equals("--only")) {
                if (c.onlyFiles == null) c.onlyFiles = new ArrayList<String>();
                for (String s : args[++i].split(",")) if (!s.isEmpty()) c.onlyFiles.add(s);
            }
        }
        if (c.srcDir == null) c.srcDir = Paths.get("src/main/java");
        if (c.template == null) c.template = Paths.get("work/B03/launch-template.txt");
        if (c.unsynth == null) c.unsynth = Paths.get("work/B02/ZeroDay_unsynth.jar");
        if (c.sdk == null) c.sdk = Paths.get("work/B02/deps/ZeroDevelopSDK-1.3.0.jar");
        return c;
    }

    /** Same classpath derivation as tools/deobf/verify_restored.py. */
    public static String buildClasspath(Config c) throws IOException {
        String t = new String(Files.readAllBytes(c.template), StandardCharsets.UTF_8);
        int i = t.indexOf("-cp ");
        if (i < 0) throw new IOException("no -cp in template");
        String rest = t.substring(i + 4).trim();
        String cp;
        if (rest.startsWith("\"")) {
            int k = rest.indexOf('"', 1);
            cp = rest.substring(1, k);
        } else {
            int k = rest.indexOf(' ');
            int nl = rest.indexOf('\n');
            if (nl >= 0 && (k < 0 || nl < k)) k = nl;
            cp = (k < 0) ? rest : rest.substring(0, k);
        }
        List<String> out = new ArrayList<String>();
        for (String e : cp.split(";")) {
            if (e.isEmpty()) continue;
            e = e.replace("\"", "").trim();
            if (e.isEmpty()) continue;
            if (!new File(e).exists()) continue;
            if (e.replace('\\', '/').endsWith("/ZeroDay.jar")) e = c.unsynth.toString();
            out.add(e);
        }
        out.add(c.sdk.toString());
        out.add(c.unsynth.toString());
        StringBuilder sb = new StringBuilder();
        for (String e : out) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.replace('\\', '/'));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ data

    public static class Decl {
        public String key, uid, kind, name, sourceName;
        public String file;
        public String ownerKey = "", ownerBinary = "", binaryName = "", desc = "";
        public int nameStart = -1, nameEnd = -1, declStart = -1, declEnd = -1;
        public int line = -1, col = -1, ordinal = -1;
        public Element element;
        public LinkedHashMap<String, Object> flags = new LinkedHashMap<String, Object>();
        public int refCount = 0;
        public List<int[]> refs = new ArrayList<int[]>(); // {fileIdx,start,end,roleCode}
    }

    public static class Ref {
        public int fileIdx, start, end;
        public String key;
        public String role;
        public boolean renamable = true;
    }

    public static class StrLit {
        public int fileIdx, start;
        public String value;
    }

    public static class ReflectionSite {
        public int fileIdx, start;
        public String api, receiver;
        public List<String> args = new ArrayList<String>();
    }

    public static class JavacRun {
        public JavacTask task;
        public Trees trees;
        public Elements elements;
        public Types types;
        public SourcePositions sp;
        public List<CompilationUnitTree> cus = new ArrayList<CompilationUnitTree>();
        public List<String> relPaths = new ArrayList<String>();
        public List<String> texts = new ArrayList<String>();
        public List<Path> files = new ArrayList<Path>();
        public DiagnosticCollector<JavaFileObject> diags;
        public String classpath;
    }

    public static class Analysis {
        public JavacRun run;
        public List<Decl> decls = new ArrayList<Decl>();
        public Map<String, Decl> byKey = new HashMap<String, Decl>();
        public Map<String, Decl> byUid = new HashMap<String, Decl>();
        public Map<Element, Decl> byElement = new HashMap<Element, Decl>();
        public Set<String> sourceTypeBinaries = new HashSet<String>();
        public Map<String, Integer> externalRefCounts = new HashMap<String, Integer>();
        public Map<String, Integer> unresolvedRefCounts = new HashMap<String, Integer>();
        public int[] refRoleCounts = new int[ROLE_NAMES.length];
        public int totalRefs = 0;
        public int packageRefs = 0;
        public int implicitRefs = 0;
        public int externalRefs = 0;
        public int unresolvedRefs = 0;
        public int errorElementRefs = 0;
        public List<String> unresolvedSamples = new ArrayList<String>();
        public List<StrLit> stringLiterals = new ArrayList<StrLit>();
        public List<ReflectionSite> reflectionSites = new ArrayList<ReflectionSite>();
        public List<Set<String>> identifierNamesByFile = new ArrayList<Set<String>>();
        public List<String> diagnostics = new ArrayList<String>();
        public int diagnosticErrors = 0;
    }

    public static final int ROLE_TYPE = 0;
    public static final int ROLE_METHOD = 1;
    public static final int ROLE_FIELD = 2;
    public static final int ROLE_ENUM_CONST = 3;
    public static final int ROLE_TYPEPARAM = 4;
    public static final int ROLE_LOCAL = 5;
    public static final int ROLE_PARAM = 6;
    public static final int ROLE_CTOR_NEW = 7;
    public static final int ROLE_CTOR_MREF = 8;
    public static final int ROLE_CTOR_THIS = 9;
    public static final int ROLE_CTOR_SUPER = 10;
    public static final int ROLE_IMPORT_TYPE = 11;

    public static final String[] ROLE_NAMES = {
        "TYPE", "METHOD", "FIELD", "ENUM_CONST", "TYPEPARAM", "LOCAL", "PARAM",
        "CTOR_NEW", "CTOR_MREF", "CTOR_THIS", "CTOR_SUPER", "IMPORT_TYPE"
    };

    public static String roleName(int code) {
        return (code >= 0 && code < ROLE_NAMES.length) ? ROLE_NAMES[code] : ("?" + code);
    }

    /** Roles whose source token is a real identifier and therefore can be renamed. */
    public static boolean roleRenamable(int code) {
        return code != ROLE_CTOR_THIS && code != ROLE_CTOR_SUPER && code != ROLE_CTOR_MREF;
    }

    // ------------------------------------------------------------------ javac run

    public static JavacRun open(Config cfg) throws IOException {
        List<Path> allFiles = new ArrayList<Path>();
        if (cfg.srcDir == null) cfg.srcDir = Paths.get("src/main/java");
        Path root = cfg.srcDir.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) throw new IOException("not a directory: " + root);
        final Path rootF = root;
        Files.walk(root).filter(new java.util.function.Predicate<Path>() {
            public boolean test(Path p) {
                return p.toString().endsWith(".java") && Files.isRegularFile(p);
            }
        }).forEach(new java.util.function.Consumer<Path>() {
            public void accept(Path p) {
                allFiles.add(p);
            }
        });
        Collections.sort(allFiles, new Comparator<Path>() {
            public int compare(Path a, Path b) {
                return rootF.relativize(a).toString().replace('\\', '/').compareTo(
                    rootF.relativize(b).toString().replace('\\', '/'));
            }
        });
        List<File> selected = new ArrayList<File>();
        List<String> rels = new ArrayList<String>();
        for (Path p : allFiles) {
            String rel = root.relativize(p).toString().replace('\\', '/');
            if (cfg.includePrefix != null && !cfg.includePrefix.isEmpty()
                    && !rel.startsWith(cfg.includePrefix)) continue;
            if (cfg.onlyFiles != null) {
                boolean hit = false;
                for (String o : cfg.onlyFiles) {
                    if (rel.equals(o) || rel.endsWith("/" + o) || rel.equals(o.replace('\\', '/'))) hit = true;
                }
                if (!hit) continue;
            }
            selected.add(p.toFile());
            rels.add(rel);
            if (cfg.limit > 0 && selected.size() >= cfg.limit) break;
        }
        String cp = buildClasspath(cfg);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IOException("no system JavaCompiler (need a JDK)");
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<JavaFileObject>();
        StandardJavaFileManager fm = compiler.getStandardFileManager(diags, null, StandardCharsets.UTF_8);
        List<String> opts = Arrays.asList(
            "-encoding", "UTF-8", "-nowarn", "-proc:none", "-Xlint:none",
            "-Xmaxerrs", "100000", "-cp", cp);
        JavacTask task = (JavacTask) compiler.getTask(null, fm, diags, opts, null,
                fm.getJavaFileObjectsFromFiles(selected));
        JavacRun run = new JavacRun();
        run.task = task;
        run.trees = Trees.instance(task);
        run.sp = run.trees.getSourcePositions();
        run.elements = task.getElements();
        run.types = task.getTypes();
        run.diags = diags;
        run.classpath = cp;
        run.relPaths = rels;
        for (File f : selected) run.files.add(f.toPath());
        Iterable<? extends CompilationUnitTree> cus = task.parse();
        for (CompilationUnitTree cu : cus) run.cus.add(cu);
        task.analyze();
        for (CompilationUnitTree cu : run.cus) {
            try {
                run.texts.add(cu.getSourceFile().getCharContent(true).toString());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
        return run;
    }

    // ------------------------------------------------------------------ analysis

    public static Analysis analyze(Config cfg) throws IOException {
        JavacRun run = open(cfg);
        Analysis a = new Analysis();
        a.run = run;
        for (Diagnostic<? extends JavaFileObject> d : run.diags.getDiagnostics()) {
            String msg = d.getKind() + " " + d.getSource() + ":" + d.getLineNumber() + ": " + d.getMessage(null);
            if (a.diagnostics.size() < 200) a.diagnostics.add(msg);
            if (d.getKind() == Diagnostic.Kind.ERROR) a.diagnosticErrors++;
        }
        // pass 1: declarations
        for (int ci = 0; ci < run.cus.size(); ci++) {
            collectDecls(a, ci);
        }
        for (Decl d : a.decls) {
            a.byKey.put(d.key, d);
            a.byUid.put(d.uid, d);
            a.byElement.put(d.element, d);
            if (d.key.startsWith("T:")) a.sourceTypeBinaries.add(d.binaryName);
        }
        for (int ci = 0; ci < run.cus.size(); ci++) {
            a.identifierNamesByFile.add(new HashSet<String>());
        }
        Map<String, Integer> fileIndex = new HashMap<String, Integer>();
        for (int ci = 0; ci < run.relPaths.size(); ci++) fileIndex.put(run.relPaths.get(ci), ci);
        for (Decl d : a.decls) {
            Integer fi = fileIndex.get(d.file);
            if (fi != null) {
                if (d.name != null && !d.name.isEmpty() && !d.name.equals("<init>"))
                    a.identifierNamesByFile.get(fi).add(d.name);
                if (d.sourceName != null && !d.sourceName.isEmpty())
                    a.identifierNamesByFile.get(fi).add(d.sourceName);
            }
        }
        // pass 2: references, string literals, reflection sites
        for (int ci = 0; ci < run.cus.size(); ci++) {
            collectRefs(a, ci);
        }
        return a;
    }

    public static int idxOfFile(Analysis a, String rel) {
        for (int i = 0; i < a.run.relPaths.size(); i++) {
            if (a.run.relPaths.get(i).equals(rel)) return i;
        }
        return -1;
    }

    private static String relFile(Analysis a, int ci) {
        return a.run.relPaths.get(ci);
    }

    private static int lineOf(JavacRun run, CompilationUnitTree cu, int pos) {
        if (pos < 0) return -1;
        LineMap lm = cu.getLineMap();
        if (lm == null) return -1;
        return (int) lm.getLineNumber(pos);
    }

    private static int colOf(JavacRun run, CompilationUnitTree cu, int pos) {
        if (pos < 0) return -1;
        LineMap lm = cu.getLineMap();
        if (lm == null) return -1;
        return (int) lm.getColumnNumber(pos);
    }

    private static void collectDecls(final Analysis a, final int ci) {
        final JavacRun run = a.run;
        final CompilationUnitTree cu = run.cus.get(ci);
        final String text = run.texts.get(ci);
        final String rel = relFile(a, ci);
        final int[] ord = {0};
        final Deque<String> methodStack = new ArrayDeque<String>();
        final Deque<String> classStack = new ArrayDeque<String>();
        final Deque<String> typeParamStack = new ArrayDeque<String>();
        new TreePathScanner<Void, Void>() {
            private Decl record(Element el, String kind, String name, String sourceName,
                                int nameStart, int nameEnd, int declStart, int declEnd,
                                String key, String ownerKey, String ownerBinary,
                                String binaryName, String desc) {
                Decl d = new Decl();
                d.element = el;
                d.kind = kind;
                d.name = name;
                d.sourceName = sourceName;
                d.nameStart = nameStart;
                d.nameEnd = nameEnd;
                d.declStart = declStart;
                d.declEnd = declEnd;
                d.file = rel;
                d.key = key;
                d.uid = rel + "#" + (ord[0]++);
                d.ownerKey = ownerKey == null ? "" : ownerKey;
                d.ownerBinary = ownerBinary == null ? "" : ownerBinary;
                d.binaryName = binaryName == null ? "" : binaryName;
                d.desc = desc == null ? "" : desc;
                d.line = lineOf(run, cu, nameStart >= 0 ? nameStart : declStart);
                d.col = colOf(run, cu, nameStart >= 0 ? nameStart : declStart);
                d.ordinal = ord[0] - 1;
                a.decls.add(d);
                return d;
            }

            private String binaryOf(Element e) {
                if (e instanceof TypeElement) {
                    try {
                        return run.elements.getBinaryName((TypeElement) e).toString();
                    } catch (RuntimeException ex) {
                        return String.valueOf(e);
                    }
                }
                return "";
            }

            @Override public Void visitClass(ClassTree node, Void p) {
                Element el = run.trees.getElement(getCurrentPath());
                if (el instanceof TypeElement) {
                    TypeElement te = (TypeElement) el;
                    String simple = te.getSimpleName().toString();
                    int ds = (int) run.sp.getStartPosition(cu, node);
                    int de = (int) run.sp.getEndPosition(cu, node);
                    int jp = jcpos(node);
                    int ns = -1, ne = -1;
                    if (simple.length() > 0) {
                        ns = findIdentifierForward(text, simple, Math.max(0, jp));
                        if (ns < 0) ns = findIdentifierForward(text, simple, Math.max(0, ds));
                        if (ns >= 0) ne = ns + simple.length();
                    }
                    String bin = binaryOf(te);
                    String ownerBin = "";
                    String ownerKey = "";
                    Element enc = te.getEnclosingElement();
                    if (enc instanceof TypeElement) {
                        ownerBin = binaryOf(enc);
                        ownerKey = "T:" + ownerBin;
                    }
                    String kind = te.getKind().name(); // CLASS/INTERFACE/ENUM/ANNOTATION_TYPE
                    Decl d = record(el, kind, simple, simple, ns, ne, ds, de,
                            "T:" + bin, ownerKey, ownerBin, bin, bin);
                    d.flags.put("isAnonymous", te.getNestingKind() == NestingKind.ANONYMOUS);
                    d.flags.put("isLocal", te.getNestingKind() == NestingKind.LOCAL);
                    d.flags.put("isNested", te.getNestingKind() == NestingKind.MEMBER);
                    d.flags.put("isTopLevel", te.getNestingKind() == NestingKind.TOP_LEVEL);
                    d.flags.put("nestingKind", te.getNestingKind().name());
                    classStack.push(d.key);
                    super.visitClass(node, p);
                    classStack.pop();
                } else {
                    super.visitClass(node, p);
                }
                return null;
            }

            @Override public Void visitMethod(MethodTree node, Void p) {
                Element el = run.trees.getElement(getCurrentPath());
                if (el instanceof ExecutableElement) {
                    ExecutableElement ee = (ExecutableElement) el;
                    boolean ctor = ee.getKind() == ElementKind.CONSTRUCTOR
                            || node.getName().contentEquals("<init>");
                    String name = ctor ? "<init>" : ee.getSimpleName().toString();
                    String ownerBin = "";
                    if (ee.getEnclosingElement() instanceof TypeElement) {
                        ownerBin = binaryOf(ee.getEnclosingElement());
                    }
                    String ownerKey = "T:" + ownerBin;
                    int ds = (int) run.sp.getStartPosition(cu, node);
                    int de = (int) run.sp.getEndPosition(cu, node);
                    int jp = jcpos(node);
                    int ns = jp;
                    String ownerSimple = "?";
                    if (ee.getEnclosingElement() instanceof TypeElement) {
                        ownerSimple = ((TypeElement) ee.getEnclosingElement()).getSimpleName().toString();
                    }
                    String expect = ctor ? ownerSimple : name;
                    if (ns < 0 || !text.startsWith(expect, ns)) {
                        ns = findIdentifierForward(text, expect, Math.max(0, ds));
                    }
                    int ne = (ns >= 0) ? ns + expect.length() : -1;
                    String desc = methodDescriptor(ee, run.types, run.elements);
                    String key;
                    String kind;
                    if (ctor) {
                        key = "C:" + ownerBin + "#" + desc;
                        kind = "CONSTRUCTOR";
                    } else {
                        key = "M:" + ownerBin + "#" + name + desc;
                        kind = "METHOD";
                    }
                    Decl d = record(el, kind, name, expect, ns, ne, ds, de, key,
                            ownerKey, ownerBin, ownerBin, desc);
                    d.flags.put("isConstructor", ctor);
                    methodStack.push(d.key);
                    super.visitMethod(node, p);
                    methodStack.pop();
                } else {
                    super.visitMethod(node, p);
                }
                return null;
            }

            @Override public Void visitVariable(VariableTree node, Void p) {
                Element el = run.trees.getElement(getCurrentPath());
                if (el instanceof VariableElement) {
                    VariableElement ve = (VariableElement) el;
                    ElementKind ek = ve.getKind();
                    String name = ve.getSimpleName().toString();
                    int ds = (int) run.sp.getStartPosition(cu, node);
                    int de = (int) run.sp.getEndPosition(cu, node);
                    int jp = jcpos(node);
                    int ns = jp;
                    if (ns < 0 || !text.startsWith(name, ns)) {
                        ns = findIdentifierForward(text, name, Math.max(0, ds));
                    }
                    int ne = (ns >= 0) ? ns + name.length() : -1;
                    String key;
                    String kind;
                    String ownerKey = "";
                    String ownerBinary = "";
                    String desc = "";
                    if (ek == ElementKind.FIELD || ek == ElementKind.ENUM_CONSTANT) {
                        TypeElement owner = (TypeElement) ve.getEnclosingElement();
                        ownerBinary = binaryOf(owner);
                        ownerKey = "T:" + ownerBinary;
                        desc = fieldDescriptor(ve.asType(), run.types, run.elements);
                        boolean isEnumConst = ek == ElementKind.ENUM_CONSTANT;
                        kind = isEnumConst ? "ENUM_CONSTANT" : "FIELD";
                        key = (isEnumConst ? "E:" : "F:") + ownerBinary + "#" + name + ":" + desc;
                        // descriptor for enum constants is the enum type; F:/E: key uses same shape
                    } else if (ek == ElementKind.PARAMETER) {
                        kind = "PARAMETER";
                        key = "P:" + rel + "@" + ns + ":" + name;
                        ownerKey = methodStack.isEmpty() ? (classStack.isEmpty() ? "" : classStack.peek()) : methodStack.peek();
                    } else if (ek == ElementKind.LOCAL_VARIABLE || ek == ElementKind.EXCEPTION_PARAMETER
                            || ek == ElementKind.RESOURCE_VARIABLE) {
                        kind = ek.name();
                        key = "L:" + rel + "@" + ns + ":" + name;
                        ownerKey = methodStack.isEmpty() ? (classStack.isEmpty() ? "" : classStack.peek()) : methodStack.peek();
                    } else {
                        kind = ek.name();
                        key = "V:" + rel + "@" + ns + ":" + name;
                        ownerKey = methodStack.isEmpty() ? (classStack.isEmpty() ? "" : classStack.peek()) : methodStack.peek();
                    }
                    Decl d = record(el, kind, name, name, ns, ne, ds, de, key,
                            ownerKey, ownerBinary, ownerBinary, desc);
                    super.visitVariable(node, p);
                } else {
                    super.visitVariable(node, p);
                }
                return null;
            }

            @Override public Void visitTypeParameter(TypeParameterTree node, Void p) {
                Element el = run.trees.getElement(getCurrentPath());
                if (el instanceof TypeParameterElement) {
                    TypeParameterElement tp = (TypeParameterElement) el;
                    String name = tp.getSimpleName().toString();
                    int ds = (int) run.sp.getStartPosition(cu, node);
                    int de = (int) run.sp.getEndPosition(cu, node);
                    int jp = jcpos(node);
                    int ns = jp;
                    if (ns < 0 || !text.startsWith(name, ns)) {
                        ns = findIdentifierForward(text, name, Math.max(0, ds));
                    }
                    int ne = (ns >= 0) ? ns + name.length() : -1;
                    String ownerKey;
                    if (!methodStack.isEmpty()) ownerKey = methodStack.peek();
                    else if (!classStack.isEmpty()) ownerKey = classStack.peek();
                    else ownerKey = "";
                    Decl d = record(el, "TYPE_PARAMETER", name, name, ns, ne, ds, de,
                            "TP:" + rel + "@" + ns + ":" + name, ownerKey, "", "", "");
                    typeParamStack.push(name);
                    super.visitTypeParameter(node, p);
                    typeParamStack.pop();
                } else {
                    super.visitTypeParameter(node, p);
                }
                return null;
            }
        }.scan(new TreePath(cu), null);
    }

    // ------------------------------------------------------------------ refs

    private static final Set<String> REFLECT_APIS = new HashSet<String>(Arrays.asList(
        "forName", "getMethod", "getDeclaredMethod", "getField", "getDeclaredField",
        "getConstructor", "getDeclaredConstructor", "getDeclaredMethods", "getDeclaredFields",
        "getDeclaredClasses", "findVirtual", "findStatic", "findSpecial", "findConstructor",
        "findGetter", "findSetter", "findStaticGetter", "findStaticSetter",
        "findVarHandle", "findStaticVarHandle", "loadClass"));

    private static void collectRefs(final Analysis a, final int ci) {
        final JavacRun run = a.run;
        final CompilationUnitTree cu = run.cus.get(ci);
        final int fileIdx = ci;
        final int[] roleCounts = new int[ROLE_NAMES.length];
        new TreePathScanner<Void, Void>() {
            private void addRef(Element el, int s, int e, int role, String posName) {
                if (s < 0 || e < 0 || e < s) return;
                Decl d = a.byElement.get(el);
                if (d != null) {
                    a.totalRefs++;
                    d.refCount++;
                    d.refs.add(new int[]{fileIdx, s, e, role});
                    rollRole(role);
                    return;
                }
                if (el.getKind().isClass() || el.getKind().isInterface()) {
                    // source type not declared (should not happen) -> unresolved
                }
                Element enc = el.getEnclosingElement();
                if ((el instanceof ExecutableElement) && el.getKind() == ElementKind.CONSTRUCTOR
                        && enc instanceof TypeElement && a.sourceTypeBinaries.contains(binOf(run, (TypeElement) enc))) {
                    a.implicitRefs++;
                    return;
                }
                if (el.getKind() == ElementKind.PARAMETER || el.getKind() == ElementKind.LOCAL_VARIABLE
                        || el.getKind() == ElementKind.EXCEPTION_PARAMETER || el.getKind() == ElementKind.RESOURCE_VARIABLE
                        || el.getKind() == ElementKind.TYPE_PARAMETER) {
                    // locally declared but not in registry (lambda param in field init, etc.)
                    a.implicitRefs++;
                    return;
                }
                a.externalRefs++;
                String id = externalId(run, el);
                Integer c = a.externalRefCounts.get(id);
                a.externalRefCounts.put(id, c == null ? 1 : c + 1);
            }
            private void rollRole(int role) {
                roleCounts[role]++;
                a.refRoleCounts[role]++;
            }
            private void handle(Element el, int s, int e, int role, String parentKind) {
                if (el == null) {
                    a.unresolvedRefs++;
                    String nm = a.run.texts.get(ci).substring(s, Math.min(e, a.run.texts.get(ci).length()));
                    Integer c = a.unresolvedRefCounts.get(nm);
                    a.unresolvedRefCounts.put(nm, c == null ? 1 : c + 1);
                    if (a.unresolvedSamples.size() < 300) {
                        a.unresolvedSamples.add(relFile(a, ci) + ":" + s + " [" + parentKind + "] " + nm);
                    }
                    return;
                }
                if (el.getKind().isClass() || el.getKind().isInterface()) {
                    // error types are neither declared nor external; classify below
                }
                if (el.getKind() == ElementKind.OTHER || el.getKind() == ElementKind.PACKAGE) {
                    if (el.getKind() == ElementKind.PACKAGE) {
                        a.packageRefs++;
                        return;
                    }
                    a.errorElementRefs++;
                    return;
                }
                if (el instanceof TypeElement && el.asType() instanceof ErrorType) {
                    a.errorElementRefs++;
                    return;
                }
                addRef(el, s, e, role, null);
            }

            @Override public Void visitIdentifier(IdentifierTree node, Void p) {
                int s = (int) run.sp.getStartPosition(cu, node);
                int e = (int) run.sp.getEndPosition(cu, node);
                if (s < 0 || e < 0 || e < s) return null;
                String name = node.getName().toString();
                a.identifierNamesByFile.get(fileIdx).add(name);
                TreePath path = getCurrentPath();
                Tree parent = path.getParentPath() == null ? null : path.getParentPath().getLeaf();
                if (parent instanceof CompilationUnitTree) {
                    a.packageRefs++;
                    return null;
                }
                if (name.equals("this") || name.equals("super")) {
                    Element el = run.trees.getElement(path);
                    if (el != null && el.getKind() == ElementKind.CONSTRUCTOR) {
                        addRef(el, s, e, name.equals("this") ? ROLE_CTOR_THIS : ROLE_CTOR_SUPER, name);
                    }
                    return null;
                }
                Element el = run.trees.getElement(path);
                if (el == null) {
                    handle(null, s, e, ROLE_TYPE, parent == null ? "?" : parent.getKind().name());
                    return null;
                }
                int role;
                ElementKind k = el.getKind();
                if (k.isClass() || k.isInterface() || k == ElementKind.TYPE_PARAMETER && false) {
                    role = ROLE_TYPE;
                } else if (k == ElementKind.METHOD) {
                    role = ROLE_METHOD;
                } else if (k == ElementKind.FIELD) {
                    role = ROLE_FIELD;
                } else if (k == ElementKind.ENUM_CONSTANT) {
                    role = ROLE_ENUM_CONST;
                } else if (k == ElementKind.PARAMETER) {
                    role = ROLE_PARAM;
                } else if (k == ElementKind.LOCAL_VARIABLE || k == ElementKind.EXCEPTION_PARAMETER
                        || k == ElementKind.RESOURCE_VARIABLE) {
                    role = ROLE_LOCAL;
                } else if (k == ElementKind.TYPE_PARAMETER) {
                    role = ROLE_TYPEPARAM;
                } else if (k == ElementKind.CONSTRUCTOR) {
                    role = ROLE_METHOD;
                } else {
                    role = ROLE_METHOD;
                }
                if (parent instanceof ImportTree) role = ROLE_IMPORT_TYPE;
                handle(el, s, e, role, parent == null ? "?" : parent.getKind().name());
                return null;
            }

            @Override public Void visitMemberSelect(MemberSelectTree node, Void p) {
                int s = (int) run.sp.getStartPosition(cu, node);
                int e = (int) run.sp.getEndPosition(cu, node);
                if (s < 0 || e < 0 || e < s) return null;
                String ident = node.getIdentifier().toString();
                a.identifierNamesByFile.get(fileIdx).add(ident);
                if (ident.equals("this") || ident.equals("super") || ident.equals("class") || ident.equals("new")) {
                    return super.visitMemberSelect(node, p);
                }
                int ns = e - ident.length();
                if (ns < s) ns = s;
                TreePath path = getCurrentPath();
                Tree parent = path.getParentPath() == null ? null : path.getParentPath().getLeaf();
                Element el = run.trees.getElement(path);
                if (el == null) {
                    handle(null, ns, e, ROLE_TYPE, "MEMBER_SELECT");
                    return super.visitMemberSelect(node, p);
                }
                ElementKind k = el.getKind();
                int role;
                if (k.isClass() || k.isInterface()) {
                    role = (parent instanceof ImportTree) ? ROLE_IMPORT_TYPE : ROLE_TYPE;
                } else if (k == ElementKind.METHOD) role = ROLE_METHOD;
                else if (k == ElementKind.FIELD) role = ROLE_FIELD;
                else if (k == ElementKind.ENUM_CONSTANT) role = ROLE_ENUM_CONST;
                else if (k == ElementKind.CONSTRUCTOR) role = ROLE_CTOR_MREF;
                else if (k == ElementKind.PACKAGE) {
                    a.packageRefs++;
                    return super.visitMemberSelect(node, p);
                } else role = ROLE_METHOD;
                handle(el, ns, e, role, "MEMBER_SELECT");
                return super.visitMemberSelect(node, p);
            }

            @Override public Void visitNewClass(NewClassTree node, Void p) {
                int s = (int) run.sp.getStartPosition(cu, node);
                int e = (int) run.sp.getEndPosition(cu, node);
                if (s < 0 || e < 0 || e < s) return null;
                Element el = run.trees.getElement(getCurrentPath());
                if (el != null && el.getKind() == ElementKind.CONSTRUCTOR) {
                    int[] r = typeNameRange(run, cu, node.getIdentifier());
                    if (r != null) addRef(el, r[0], r[1], ROLE_CTOR_NEW, null);
                }
                return super.visitNewClass(node, p);
            }

            @Override public Void visitMemberReference(MemberReferenceTree node, Void p) {
                int s = (int) run.sp.getStartPosition(cu, node);
                int e = (int) run.sp.getEndPosition(cu, node);
                if (s < 0 || e < 0 || e < s) return null;
                String name = node.getName().toString();
                Element el = run.trees.getElement(getCurrentPath());
                if (el != null) {
                    if (el.getKind() == ElementKind.CONSTRUCTOR || name.equals("<init>") || name.equals("new")) {
                        int ns = Math.max(s, e - 3);
                        addRef(el, ns, e, ROLE_CTOR_MREF, null);
                    } else {
                        int ns = Math.max(s, e - name.length());
                        addRef(el, ns, e, ROLE_METHOD, null);
                    }
                }
                return super.visitMemberReference(node, p);
            }

            @Override public Void visitLiteral(LiteralTree node, Void p) {
                if (node.getKind() == Tree.Kind.STRING_LITERAL) {
                    int s = (int) run.sp.getStartPosition(cu, node);
                    Object v = node.getValue();
                    if (v instanceof String && s >= 0) {
                        StrLit lit = new StrLit();
                        lit.fileIdx = fileIdx;
                        lit.start = s;
                        lit.value = (String) v;
                        a.stringLiterals.add(lit);
                    }
                }
                return super.visitLiteral(node, p);
            }

            @Override public Void visitMethodInvocation(MethodInvocationTree node, Void p) {
                int s = (int) run.sp.getStartPosition(cu, node);
                String mname = null;
                String receiver = null;
                ExpressionTree ms = node.getMethodSelect();
                if (ms instanceof MemberSelectTree) {
                    mname = ((MemberSelectTree) ms).getIdentifier().toString();
                    receiver = ((MemberSelectTree) ms).getExpression().toString();
                } else if (ms instanceof IdentifierTree) {
                    mname = ((IdentifierTree) ms).getName().toString();
                    receiver = "";
                }
                if (mname != null && REFLECT_APIS.contains(mname) && s >= 0) {
                    ReflectionSite site = new ReflectionSite();
                    site.fileIdx = fileIdx;
                    site.start = s;
                    site.api = mname;
                    site.receiver = trunc(receiver, 120);
                    for (ExpressionTree arg : node.getArguments()) {
                        if (arg instanceof LiteralTree) {
                            Object v = ((LiteralTree) arg).getValue();
                            site.args.add(v instanceof String ? "S:" + trunc((String) v, 160) : "L:" + v);
                        } else {
                            site.args.add("E:" + trunc(arg.toString(), 100));
                        }
                    }
                    a.reflectionSites.add(site);
                }
                return super.visitMethodInvocation(node, p);
            }
        }.scan(new TreePath(cu), null);
    }

    // ------------------------------------------------------------------ helpers

    /** Edges {subKey, superKey} between source-declared methods related by override/hide. */
    public static List<String[]> sourceOverridePairs(final Analysis a) {
        final JavacRun run = a.run;
        final Map<String, List<TypeElement>> superCache = new HashMap<String, List<TypeElement>>();
        final Map<String, List<ExecutableElement>> methodsCache = new HashMap<String, List<ExecutableElement>>();
        List<String[]> out = new ArrayList<String[]>();
        for (Decl d : a.decls) {
            if (!d.kind.equals("METHOD")) continue;
            ExecutableElement ee = (ExecutableElement) d.element;
            Element enc = ee.getEnclosingElement();
            if (!(enc instanceof TypeElement)) continue;
            TypeElement owner = (TypeElement) enc;
            String ownerBin = binOf(run, owner);
            List<TypeElement> sups = superCache.get(ownerBin);
            if (sups == null) {
                sups = transitiveSupertypes(run, owner);
                superCache.put(ownerBin, sups);
            }
            String mname = ee.getSimpleName().toString();
            for (TypeElement s : sups) {
                String sb = binOf(run, s);
                if (!a.sourceTypeBinaries.contains(sb)) continue;
                List<ExecutableElement> sms = methodsCache.get(sb);
                if (sms == null) {
                    sms = new ArrayList<ExecutableElement>();
                    for (Element e : s.getEnclosedElements()) {
                        if (e.getKind() == ElementKind.METHOD && e instanceof ExecutableElement)
                            sms.add((ExecutableElement) e);
                    }
                    methodsCache.put(sb, sms);
                }
                for (ExecutableElement sm : sms) {
                    if (!sm.getSimpleName().contentEquals(mname)) continue;
                    boolean isOv = false;
                    try {
                        boolean mStatic = ee.getModifiers().contains(Modifier.STATIC);
                        boolean sStatic = sm.getModifiers().contains(Modifier.STATIC);
                        if (mStatic && sStatic) isOv = run.elements.hides(ee, sm);
                        else isOv = run.elements.overrides(ee, sm, owner);
                    } catch (RuntimeException ex) {
                        // ignore
                    }
                    if (isOv) {
                        String tk = "M:" + sb + "#" + sm.getSimpleName()
                                + methodDescriptor(sm, run.types, run.elements);
                        if (a.byKey.containsKey(tk) && !tk.equals(d.key)) {
                            out.add(new String[]{d.key, tk});
                        }
                    }
                }
            }
        }
        return out;
    }

    public static List<TypeElement> transitiveSupertypes(JavacRun run, TypeElement te) {
        List<TypeElement> out = new ArrayList<TypeElement>();
        Set<String> seen = new HashSet<String>();
        try {
            for (TypeMirror tm : run.types.directSupertypes(te.asType())) {
                if (tm.getKind() == TypeKind.DECLARED) {
                    TypeElement s = (TypeElement) ((DeclaredType) tm).asElement();
                    if (seen.add(binOf(run, s))) out.add(s);
                }
            }
        } catch (RuntimeException e) {
            return out;
        }
        for (int i = 0; i < out.size(); i++) {
            TypeElement s = out.get(i);
            try {
                for (TypeMirror tm : run.types.directSupertypes(s.asType())) {
                    if (tm.getKind() == TypeKind.DECLARED) {
                        TypeElement x = (TypeElement) ((DeclaredType) tm).asElement();
                        if (seen.add(binOf(run, x))) out.add(x);
                    }
                }
            } catch (RuntimeException e) {
                // ignore
            }
        }
        return out;
    }

    private static String trunc(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }

    private static String binOf(JavacRun run, TypeElement te) {
        try {
            return run.elements.getBinaryName(te).toString();
        } catch (RuntimeException e) {
            return String.valueOf(te);
        }
    }

    public static String externalId(JavacRun run, Element el) {
        try {
            ElementKind k = el.getKind();
            if (el instanceof TypeElement) {
                return "T:" + binOf(run, (TypeElement) el);
            }
            if (el instanceof ExecutableElement) {
                ExecutableElement ee = (ExecutableElement) el;
                Element enc = ee.getEnclosingElement();
                String owner = (enc instanceof TypeElement) ? binOf(run, (TypeElement) enc) : String.valueOf(enc);
                if (ee.getKind() == ElementKind.CONSTRUCTOR)
                    return "C:" + owner + "#" + methodDescriptor(ee, run.types, run.elements);
                return "M:" + owner + "#" + ee.getSimpleName() + methodDescriptor(ee, run.types, run.elements);
            }
            if (el instanceof VariableElement) {
                VariableElement ve = (VariableElement) el;
                Element enc = ve.getEnclosingElement();
                String owner = (enc instanceof TypeElement) ? binOf(run, (TypeElement) enc) : String.valueOf(enc);
                return "V:" + owner + "#" + ve.getSimpleName();
            }
            if (el instanceof TypeParameterElement) {
                return "TP:" + el.toString();
            }
            return k + ":" + el.toString();
        } catch (RuntimeException e) {
            return el.getKind() + ":" + el.toString();
        }
    }

    public static int jcpos(Tree t) {
        if (t instanceof JCTree) return ((JCTree) t).pos;
        return -1;
    }

    public static boolean isIdentStart(char c) {
        return Character.isJavaIdentifierStart(c);
    }

    public static boolean isIdentPart(char c) {
        return Character.isJavaIdentifierPart(c);
    }

    /** Find the first standalone Java identifier equal to name at/after from. */
    public static int findIdentifierForward(String text, String name, int from) {
        if (from < 0) from = 0;
        int idx = from;
        while (true) {
            idx = text.indexOf(name, idx);
            if (idx < 0) return -1;
            boolean leftOk = idx == 0 || !isIdentPart(text.charAt(idx - 1));
            int end = idx + name.length();
            boolean rightOk = end >= text.length() || !isIdentPart(text.charAt(end));
            if (leftOk && rightOk) return idx;
            idx += 1;
        }
    }

    /** Range of the final type-name token of a type tree used as `new X(...)`. */
    public static int[] typeNameRange(JavacRun run, CompilationUnitTree cu, Tree t) {
        if (t instanceof ParameterizedTypeTree) t = ((ParameterizedTypeTree) t).getType();
        if (t instanceof AnnotatedTypeTree) t = ((AnnotatedTypeTree) t).getUnderlyingType();
        if (t instanceof MemberSelectTree) {
            int e = (int) run.sp.getEndPosition(cu, t);
            String id = ((MemberSelectTree) t).getIdentifier().toString();
            if (e < 0) return null;
            return new int[]{Math.max(0, e - id.length()), e};
        }
        if (t instanceof IdentifierTree) {
            int s = (int) run.sp.getStartPosition(cu, t);
            int e = (int) run.sp.getEndPosition(cu, t);
            if (s < 0 || e < 0 || e < s) return null;
            return new int[]{s, e};
        }
        if (t instanceof ArrayTypeTree) return typeNameRange(run, cu, ((ArrayTypeTree) t).getType());
        return null;
    }

    public static String simpleNameOfBinary(String binary) {
        int i = binary.lastIndexOf('.');
        String s = i >= 0 ? binary.substring(i + 1) : binary;
        int d = s.lastIndexOf('$');
        if (d >= 0 && d + 1 < s.length()) return s.substring(d + 1);
        return s;
    }

    // ------------------------------------------------------------------ descriptors

    public static String methodDescriptor(ExecutableElement m, Types types, Elements els) {
        StringBuilder sb = new StringBuilder("(");
        for (VariableElement p : m.getParameters()) {
            sb.append(typeDescriptor(p.asType(), types, els));
        }
        sb.append(')');
        if (m.getKind() == ElementKind.CONSTRUCTOR) sb.append('V');
        else sb.append(typeDescriptor(m.getReturnType(), types, els));
        return sb.toString();
    }

    public static String fieldDescriptor(TypeMirror t, Types types, Elements els) {
        return typeDescriptor(t, types, els);
    }

    public static String typeDescriptor(TypeMirror t0, Types types, Elements els) {
        TypeMirror t;
        try {
            t = types.erasure(t0);
        } catch (RuntimeException e) {
            t = t0;
        }
        if (t == null) return "Ljava/lang/Object;";
        switch (t.getKind()) {
            case BOOLEAN: return "Z";
            case BYTE: return "B";
            case SHORT: return "S";
            case INT: return "I";
            case LONG: return "J";
            case CHAR: return "C";
            case FLOAT: return "F";
            case DOUBLE: return "D";
            case VOID: return "V";
            case ARRAY: return "[" + typeDescriptor(((ArrayType) t).getComponentType(), types, els);
            case DECLARED: {
                TypeElement te = (TypeElement) ((DeclaredType) t).asElement();
                try {
                    return "L" + els.getBinaryName(te).toString().replace('.', '/') + ";";
                } catch (RuntimeException e) {
                    return "Ljava/lang/Object;";
                }
            }
            case TYPEVAR: {
                TypeMirror ub = ((TypeVariable) t).getUpperBound();
                return typeDescriptor(ub, types, els);
            }
            case ERROR:
                return "L<error>;";
            case NULL:
                return "Ljava/lang/Object;";
            default:
                return "Ljava/lang/Object;";
        }
    }

    // ------------------------------------------------------------------ json

    public static String esc(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20 || c > 0x7e) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    public static String toJson(Object o) {
        StringBuilder sb = new StringBuilder();
        writeJson(sb, o);
        return sb.toString();
    }

    private static void writeJson(StringBuilder sb, Object o) {
        if (o == null) { sb.append("null"); return; }
        if (o instanceof String) { sb.append('"').append(esc((String) o)).append('"'); return; }
        if (o instanceof Number || o instanceof Boolean) { sb.append(o.toString()); return; }
        if (o instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(esc(String.valueOf(e.getKey()))).append("\":");
                writeJson(sb, e.getValue());
            }
            sb.append('}');
            return;
        }
        if (o instanceof Iterable) {
            sb.append('[');
            boolean first = true;
            for (Object v : (Iterable<?>) o) {
                if (!first) sb.append(',');
                first = false;
                writeJson(sb, v);
            }
            sb.append(']');
            return;
        }
        if (o instanceof int[]) {
            sb.append('[');
            int[] arr = (int[]) o;
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(arr[i]);
            }
            sb.append(']');
            return;
        }
        if (o.getClass().isArray()) {
            sb.append('[');
            Object[] arr = (Object[]) o;
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) sb.append(',');
                writeJson(sb, arr[i]);
            }
            sb.append(']');
            return;
        }
        sb.append('"').append(esc(String.valueOf(o))).append('"');
    }

    public static void writeLines(Path p, List<String> lines) throws IOException {
        if (p.getParent() != null) Files.createDirectories(p.getParent());
        StringBuilder sb = new StringBuilder();
        for (String s : lines) sb.append(s).append('\n');
        Files.write(p, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    public static String readString(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }
}
