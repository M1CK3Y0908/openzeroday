import com.sun.source.tree.*;
import com.sun.source.util.*;
import com.sun.tools.javac.tree.JCTree;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.lang.model.element.*;
import javax.lang.model.util.Elements;
import javax.tools.*;

/** Small probe of JDK8 javac Tree API behavior. Not part of the deliverable pipeline. */
public class rd_rename_Probe {
    public static void main(String[] args) throws Exception {
        String template = args[0];
        String srcFile = args[1];
        String unsynth = args[2];
        String sdk = args[3];
        String cp = classpath(template, unsynth, sdk);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<JavaFileObject>();
        StandardJavaFileManager fm = compiler.getStandardFileManager(diags, null, StandardCharsets.UTF_8);
        File f = new File(srcFile);
        List<String> opts = Arrays.asList("-encoding", "UTF-8", "-nowarn", "-proc:none", "-Xmaxerrs", "100000", "-cp", cp);
        JavacTask task = (JavacTask) compiler.getTask(null, fm, diags, opts, null, fm.getJavaFileObjects(f));
        Iterable<? extends CompilationUnitTree> cus = task.parse();
        task.analyze();
        System.out.println("diagnostics=" + diags.getDiagnostics().size());
        for (Diagnostic<?> d : diags.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) System.out.println("ERR " + d);
        }
        Trees trees = Trees.instance(task);
        SourcePositions sp = trees.getSourcePositions();
        Elements els = task.getElements();
        for (CompilationUnitTree cu : cus) {
            String text = cu.getSourceFile().getCharContent(true).toString();
            new TreePathScanner<Void, Void>() {
                @Override public Void scan(Tree tree, Void p) {
                    if (tree == null) return null;
                    TreePath path = new TreePath(getCurrentPath(), tree);
                    return super.scan(tree, p);
                }
                private String posInfo(Tree t) {
                    int s = (int) sp.getStartPosition(cu, t);
                    int e = (int) sp.getEndPosition(cu, t);
                    int p = (t instanceof JCTree) ? ((JCTree) t).pos : -1;
                    String sub = (p >= 0 && p <= text.length()) ? text.substring(p, Math.min(text.length(), p + 30)).replace("\n", "\\n") : "";
                    return "sp=" + s + ".." + e + " jcpos=" + p + " [" + sub + "]";
                }
                @Override public Void visitIdentifier(IdentifierTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("IDENT " + node.getName() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitIdentifier(node, p);
                }
                @Override public Void visitMemberSelect(MemberSelectTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("SEL " + node + " -> " + describe(el) + " " + posInfo(node) + " name=" + node.getIdentifier());
                    return super.visitMemberSelect(node, p);
                }
                @Override public Void visitNewClass(NewClassTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("NEW " + node.getIdentifier() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitNewClass(node, p);
                }
                @Override public Void visitMethodInvocation(MethodInvocationTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("CALL " + node.getMethodSelect() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitMethodInvocation(node, p);
                }
                @Override public Void visitMemberReference(MemberReferenceTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("MREF " + node + " name=" + node.getName() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitMemberReference(node, p);
                }
                @Override public Void visitClass(ClassTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("CLASS " + node.getSimpleName() + " -> " + describe(el) + " kind=" + node.getKind() + " " + posInfo(node));
                    return super.visitClass(node, p);
                }
                @Override public Void visitMethod(MethodTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("METHOD " + node.getName() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitMethod(node, p);
                }
                @Override public Void visitVariable(VariableTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    String ek = (el == null) ? "null" : (el.getKind() + "/" + el.getClass().getSimpleName() + "/" + el.getEnclosingElement().getKind());
                    System.out.println("VAR " + node.getName() + " -> " + describe(el) + " " + ek + " " + posInfo(node));
                    return super.visitVariable(node, p);
                }
                @Override public Void visitTypeParameter(TypeParameterTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("TP " + node.getName() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitTypeParameter(node, p);
                }
                @Override public Void visitImport(ImportTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("IMPORT " + node.getQualifiedIdentifier() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitImport(node, p);
                }
                @Override public Void visitAnnotation(AnnotationTree node, Void p) {
                    Element el = trees.getElement(getCurrentPath());
                    System.out.println("ANNO " + node.getAnnotationType() + " -> " + describe(el) + " " + posInfo(node));
                    return super.visitAnnotation(node, p);
                }
            }.scan(cu, null);
        }
    }

    static String describe(Element el) {
        if (el == null) return "null";
        return el.getKind() + ":" + el.getClass().getSimpleName() + ":" + el;
    }

    static String classpath(String template, String unsynth, String sdk) throws IOException {
        String t = new String(Files.readAllBytes(Paths.get(template)), StandardCharsets.UTF_8);
        int i = t.indexOf("-cp ");
        int j = i + 4;
        String rest = t.substring(j).trim();
        String cp;
        if (rest.startsWith("\"")) {
            int k = rest.indexOf('"', 1);
            cp = rest.substring(1, k);
        } else {
            int k = rest.indexOf(' ');
            cp = (k < 0) ? rest : rest.substring(0, k);
        }
        List<String> out = new ArrayList<String>();
        for (String e : cp.split(";")) {
            if (e.isEmpty()) continue;
            if (!new File(e).exists()) continue;
            if (e.replace('\\', '/').endsWith("/ZeroDay.jar")) e = unsynth;
            out.add(e);
        }
        out.add(sdk);
        out.add(unsynth);
        StringBuilder sb = new StringBuilder();
        for (String e : out) { if (sb.length() > 0) sb.append(';'); sb.append(e.replace('\\', '/')); }
        return sb.toString();
    }
}
