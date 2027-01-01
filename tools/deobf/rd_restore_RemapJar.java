import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Remap original ZeroDay JAR symbols (old names) to current E3 names. */
public class rd_restore_RemapJar {
    static Map<String,String> typeMap = new HashMap<String,String>();
    static Map<String,String> fieldDecl = new HashMap<String,String>();
    static Map<String,String> methodDecl = new HashMap<String,String>();
    static Map<String,List<String>> supers = new HashMap<String,List<String>>();
    static Map<String,List<String>> ifaces = new HashMap<String,List<String>>();

    static void readTsv(String path, String kind) throws IOException {
        for (String line : Files.readAllLines(Paths.get(path), StandardCharsets.UTF_8)) {
            if (line.isEmpty()) continue;
            String[] p = line.split("\t", -1);
            if (kind.equals("type")) { if (!p[0].equals(p[1])) typeMap.put(p[0], p[1]); }
            else if (kind.equals("field")) fieldDecl.put(p[0] + "|" + p[1] + "|" + p[2], p[3]);
            else methodDecl.put(p[0] + "|" + p[1] + "|" + p[2], p[3]);
        }
    }

    static String findField(String owner, String name, String desc) {
        String key = owner + "|" + name + "|" + desc;
        if (fieldDecl.containsKey(key)) return fieldDecl.get(key);
        for (String s : supers.getOrDefault(owner, Collections.<String>emptyList())) {
            String r = findField(s, name, desc);
            if (r != null) return r;
        }
        for (String s : ifaces.getOrDefault(owner, Collections.<String>emptyList())) {
            String r = findField(s, name, desc);
            if (r != null) return r;
        }
        return null;
    }
    static String findMethod(String owner, String name, String desc) {
        String key = owner + "|" + name + "|" + desc;
        if (methodDecl.containsKey(key)) return methodDecl.get(key);
        for (String s : supers.getOrDefault(owner, Collections.<String>emptyList())) {
            String r = findMethod(s, name, desc);
            if (r != null) return r;
        }
        for (String s : ifaces.getOrDefault(owner, Collections.<String>emptyList())) {
            String r = findMethod(s, name, desc);
            if (r != null) return r;
        }
        return null;
    }

    static class R extends Remapper {
        public String map(String internalName) {
            return typeMap.getOrDefault(internalName, internalName);
        }
        public String mapFieldName(String owner, String name, String descriptor) {
            String r = findField(owner, name, descriptor);
            return r != null ? r : name;
        }
        public String mapMethodName(String owner, String name, String descriptor) {
            if (name.equals("<init>") || name.equals("<clinit>")) return name;
            String r = findMethod(owner, name, descriptor);
            return r != null ? r : name;
        }
    }

    public static void main(String[] args) throws Exception {
        String inJar = args[0], outJar = args[1], mapDir = args[2];
        readTsv(mapDir + "/type_map.tsv", "type");
        readTsv(mapDir + "/field_map.tsv", "field");
        readTsv(mapDir + "/method_map.tsv", "method");
        try (ZipFile zf = new ZipFile(inJar)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                try {
                    ClassReader cr = new ClassReader(zf.getInputStream(e));
                    String o = cr.getClassName();
                    supers.put(o, Collections.singletonList(cr.getSuperName() == null ? "" : cr.getSuperName()));
                    List<String> ii = new ArrayList<String>();
                    if (cr.getInterfaces() != null) for (String s : cr.getInterfaces()) ii.add(s);
                    ifaces.put(o, ii);
                } catch (Exception ex) { /* ignore */ }
            }
            R rem = new R();
            try (ZipOutputStream zo = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outJar)))) {
                en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    byte[] data = readAll(zf.getInputStream(e));
                    String outName = e.getName();
                    if (e.getName().endsWith(".class") && !e.getName().startsWith("META-INF/")) {
                        try {
                            ClassReader cr = new ClassReader(data);
                            String o = cr.getClassName();
                            if (o.startsWith("zeroday/")) {
                                ClassWriter cw = new ClassWriter(0);
                                ClassRemapper cm = new ClassRemapper(cw, rem);
                                cr.accept(cm, 0);
                                data = cw.toByteArray();
                                outName = rem.map(o) + ".class";
                            }
                        } catch (Exception ex) {
                            // keep original if remap fails
                        }
                    }
                    ZipEntry ne = new ZipEntry(outName);
                    zo.putNextEntry(ne); zo.write(data); zo.closeEntry();
                }
            }
        }
        System.out.println("remapped " + typeMap.size() + " types, " + fieldDecl.size() + " fields, " + methodDecl.size() + " methods");
    }
    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n); return b.toByteArray();
    }
}
