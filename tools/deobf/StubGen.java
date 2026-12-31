import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * StubGen: generate a compile-only Java source skeleton (all classes, fields,
 * method signatures) from a jar's class files. Method bodies are stubs.
 * Not the reconstructed implementation; purely a buildable source tree.
 */
public class StubGen {
    static final Set<String> JAR_NAMES = new HashSet<>();
    static final Set<String> KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
            "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "true", "false", "null"));

    static String ident(String s) {
        return KEYWORDS.contains(s) ? s + "_" : s;
    }

    static String typeFromDesc(String desc) {
        int arr = 0;
        int i = 0;
        while (desc.charAt(i) == '[') { arr++; i++; }
        char c = desc.charAt(i);
        String base;
        switch (c) {
            case 'B': base = "byte"; break;
            case 'C': base = "char"; break;
            case 'D': base = "double"; break;
            case 'F': base = "float"; break;
            case 'I': base = "int"; break;
            case 'J': base = "long"; break;
            case 'S': base = "short"; break;
            case 'Z': base = "boolean"; break;
            case 'V': base = "void"; break;
            case 'L': {
                String internal = desc.substring(i + 1, desc.length() - 1);
                base = internal.replace('/', '.');
                if (!JAR_NAMES.contains(internal)) base = base.replace('$', '.');
                break;
            }
            default: base = "Object";
        }
        StringBuilder sb = new StringBuilder(base);
        for (int k = 0; k < arr; k++) sb.append("[]");
        return sb.toString();
    }

    static String defaultVal(String type) {
        switch (type) {
            case "byte": case "short": case "int": case "long": return "0";
            case "char": return "'\\u0000'";
            case "float": return "0.0F";
            case "double": return "0.0D";
            case "boolean": return "false";
            default: return "null";
        }
    }

    static class Cls {
        int access;
        String name; // internal
        List<String[]> fields = new ArrayList<>(); // name, desc
        List<String[]> methods = new ArrayList<>(); // name, desc, access(string)
    }

    public static void main(String[] args) throws Exception {
        String jarPath = args[0];
        Path out = Paths.get(args[1]);
        if (!Files.exists(out)) Files.createDirectories(out);

        ZipFile zip = new ZipFile(jarPath);
        int total = 0, skipped = 0;
        List<String> entries = new ArrayList<>();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) entries.add(en.nextElement().getName());
        Collections.sort(entries);

        for (String entry : entries) {
            if (entry.endsWith(".class")) JAR_NAMES.add(entry.substring(0, entry.length() - 6));
        }
        for (String entry : entries) {
            if (!entry.endsWith(".class")) continue;
            if (entry.startsWith("META-INF/")) continue;
            byte[] bytes;
            try (InputStream in = zip.getInputStream(zip.getEntry(entry))) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                bytes = bos.toByteArray();
            }
            if (entry.endsWith("module-info.class") || entry.endsWith("package-info.class")) { skipped++; continue; }
            final Cls cls = new Cls();
            try {
                ClassReader cr = new ClassReader(bytes);
                cr.accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                        cls.access = access;
                        cls.name = name;
                    }

                    @Override
                    public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                        cls.fields.add(new String[]{name, descriptor, String.valueOf(access)});
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                        cls.methods.add(new String[]{name, descriptor, String.valueOf(access)});
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            } catch (Exception e) {
                System.err.println("skip " + entry + ": " + e);
                skipped++;
                continue;
            }
            emit(cls, out);
            total++;
        }
        zip.close();
        System.out.println("generated " + total + " classes, skipped " + skipped);
    }

    static void emit(Cls cls, Path out) throws IOException {
        String internal = cls.name;
        int idx = internal.lastIndexOf('/');
        String pkg = idx < 0 ? "" : internal.substring(0, idx).replace('/', '.');
        String simple = internal.substring(idx + 1);
        boolean isInterface = (cls.access & Opcodes.ACC_INTERFACE) != 0;

        StringBuilder sb = new StringBuilder();
        if (!pkg.isEmpty()) sb.append("package ").append(pkg).append(";\n\n");
        sb.append("// generated compile-only stub from bytecode; NOT the reconstructed implementation\n");
        sb.append("public ").append(isInterface ? "interface " : "class ").append(simple).append(" {\n");

        // fields
        for (String[] f : cls.fields) {
            String fname = ident(f[0]);
            String ftype = typeFromDesc(f[1]);
            int facc = Integer.parseInt(f[2]);
            boolean isStatic = (facc & Opcodes.ACC_STATIC) != 0;
            if (isInterface) {
                sb.append("   public static final ").append(ftype).append(" ").append(fname)
                  .append(" = ").append(defaultVal(ftype)).append(";\n");
            } else {
                sb.append("   public ").append(isStatic ? "static " : "").append(ftype).append(" ").append(fname).append(";\n");
            }
        }

        // methods
        Set<String> seen = new HashSet<>();
        for (String[] m : cls.methods) {
            String mname = m[0];
            if (mname.equals("<init>") || mname.equals("<clinit>")) continue;
            int macc = Integer.parseInt(m[2]);
            if ((macc & Opcodes.ACC_BRIDGE) != 0) continue;
            String desc = m[1];
            // parse descriptor -> params + ret
            int close = desc.indexOf(')');
            String paramsDesc = desc.substring(1, close);
            String retDesc = desc.substring(close + 1);
            List<String> ptypes = new ArrayList<>();
            int p = 0;
            while (p < paramsDesc.length()) {
                int start = p;
                while (paramsDesc.charAt(p) == '[') p++;
                if (paramsDesc.charAt(p) == 'L') {
                    p = paramsDesc.indexOf(';', p) + 1;
                } else {
                    p++;
                }
                ptypes.add(typeFromDesc(paramsDesc.substring(start, p)));
            }
            String ret = typeFromDesc(retDesc);
            String sigKey = mname + "(" + String.join(",", ptypes) + ")";
            if (!seen.add(sigKey)) continue; // duplicate erasure signature
            boolean isStatic = (macc & Opcodes.ACC_STATIC) != 0;
            String nm = ident(mname);
            StringBuilder ps = new StringBuilder();
            for (int i = 0; i < ptypes.size(); i++) {
                if (i > 0) ps.append(", ");
                ps.append(ptypes.get(i)).append(" p").append(i);
            }
            if (isInterface) {
                boolean isObjectMethod = ptypes.size() == 0 && (mname.equals("hashCode") || mname.equals("toString"))
                        || (mname.equals("equals") && ptypes.size() == 1 && ptypes.get(0).equals("java.lang.Object"));
                if (isObjectMethod) {
                    sb.append("   ").append(ret).append(" ").append(nm).append("(").append(ps).append(");\n");
                } else if (isStatic) {
                    sb.append("   static ").append(ret).append(" ").append(nm).append("(").append(ps)
                      .append(") { throw new RuntimeException(\"stub\"); }\n");
                } else {
                    sb.append("   default ").append(ret).append(" ").append(nm).append("(").append(ps)
                      .append(") { throw new RuntimeException(\"stub\"); }\n");
                }
            } else {
                sb.append("   public ").append(isStatic ? "static " : "").append(ret).append(" ").append(nm)
                  .append("(").append(ps).append(") { throw new RuntimeException(\"stub\"); }\n");
            }
        }

        // no-arg constructor for classes
        if (!isInterface) {
            sb.append("   public ").append(simple).append("() { }\n");
        }
        sb.append("}\n");

        Path dir = out;
        if (!pkg.isEmpty()) dir = out.resolve(pkg.replace('.', '/'));
        Files.createDirectories(dir);
        Files.write(dir.resolve(simple + ".java"), sb.toString().getBytes(StandardCharsets.UTF_8));
    }
}
