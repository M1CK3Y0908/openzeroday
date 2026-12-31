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

/** Dump class -> fields(name->desc), methods(name->[argdescs,retdesc]) as JSON lines. */
public class SigDump {
    public static void main(String[] args) throws Exception {
        ZipFile zip = new ZipFile(args[0]);
        PrintWriter out = new PrintWriter(new OutputStreamWriter(new FileOutputStream(args[1]), StandardCharsets.UTF_8));
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (!e.getName().endsWith(".class") || e.getName().contains("META-INF")) continue;
            byte[] bytes;
            try (InputStream in = zip.getInputStream(e)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                bytes = bos.toByteArray();
            }
            final String[] clsName = {null};
            final List<String[]> fields = new ArrayList<>();
            final List<String[]> methods = new ArrayList<>();
            ClassReader cr = new ClassReader(bytes);
            cr.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String sig, String superName, String[] ifaces) {
                    clsName[0] = name;
                }
                @Override
                public FieldVisitor visitField(int access, String name, String desc, String sig, Object value) {
                    fields.add(new String[]{name, desc});
                    return null;
                }
                @Override
                public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                    methods.add(new String[]{name, desc});
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            StringBuilder sb = new StringBuilder();
            sb.append('{').append(q(clsName[0])).append(":{\"f\":{");
            boolean first = true;
            Map<String,String> fmap = new LinkedHashMap<>();
            for (String[] f : fields) {
                // keep first occurrence
                if (fmap.containsKey(f[0])) continue;
                fmap.put(f[0], f[1]);
            }
            for (Map.Entry<String,String> fe : fmap.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(q(fe.getKey())).append(':').append(q(fe.getValue()));
            }
            sb.append("},\"m\":{");
            Map<String,List<String>> mmap = new LinkedHashMap<>();
            for (String[] m : methods) {
                if (m[0].equals("<init>") || m[0].equals("<clinit>")) continue;
                mmap.computeIfAbsent(m[0], k -> new ArrayList<>()).add(m[1]);
            }
            first = true;
            for (Map.Entry<String,List<String>> me : mmap.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(q(me.getKey())).append(":[");
                boolean f2 = true;
                for (String d : me.getValue()) {
                    if (!f2) sb.append(',');
                    f2 = false;
                    sb.append(q(d));
                }
                sb.append(']');
            }
            sb.append("}}}");
            out.println(sb.toString());
        }
        out.close();
        zip.close();
    }

    static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\');
            if (c < 32) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }
}
