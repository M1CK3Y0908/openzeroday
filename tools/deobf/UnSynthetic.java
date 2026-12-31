import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
import java.util.Enumeration;

/**
 * Copy a jar clearing ACC_SYNTHETIC from classes/fields/methods and dropping
 * bridge methods, so javac can resolve the obfuscated members from source.
 */
public class UnSynthetic {
    public static void main(String[] args) throws Exception {
        String in = args[0], out = args[1];
        ZipFile zip = new ZipFile(in);
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
        Enumeration<? extends ZipEntry> en = zip.entries();
        int classes = 0;
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            byte[] data;
            try (InputStream is = zip.getInputStream(e)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                data = bos.toByteArray();
            }
            if (e.getName().endsWith(".class")) {
                ClassReader cr = new ClassReader(data);
                ClassWriter cw = new ClassWriter(cr, 0);
                ClassVisitor cv = new ClassVisitor(Opcodes.ASM9, cw) {
                    @Override
                    public void visit(int version, int access, String name, String sig, String superName, String[] ifaces) {
                        super.visit(version, access & ~Opcodes.ACC_SYNTHETIC, name, sig, superName, ifaces);
                    }

                    @Override
                    public FieldVisitor visitField(int access, String name, String desc, String sig, Object value) {
                        return super.visitField(access & ~Opcodes.ACC_SYNTHETIC, name, desc, sig, value);
                    }

                    @Override
                    public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                        // The obfuscator marks *every* method ACC_BRIDGE as well as ACC_SYNTHETIC.
                        // Dropping ACC_BRIDGE methods (as an earlier revision did) deleted almost the
                        // whole class API from the compile classpath. Keep the methods and just clear
                        // both flags so javac resolves them like ordinary members.
                        return super.visitMethod(access & ~Opcodes.ACC_SYNTHETIC & ~Opcodes.ACC_BRIDGE, name, desc, sig, ex);
                    }
                };
                cr.accept(cv, 0);
                data = cw.toByteArray();
                classes++;
            }
            ZipEntry ne = new ZipEntry(e.getName());
            ne.setTime(e.getTime());
            zos.putNextEntry(ne);
            zos.write(data);
            zos.closeEntry();
        }
        zos.close();
        zip.close();
        System.out.println("processed classes: " + classes);
    }
}
