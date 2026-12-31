import org.objectweb.asm.*;
import java.nio.file.*;
import java.io.*;
import java.util.zip.*;

public class StripDebug {
    public static void main(String[] args) throws Exception {
        // args: inJar outJar
        ZipInputStream zin = new ZipInputStream(new FileInputStream(args[0]));
        ZipOutputStream zout = new ZipOutputStream(new FileOutputStream(args[1]));
        ZipEntry e;
        while ((e = zin.getNextEntry()) != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = zin.read(buf)) > 0) bos.write(buf, 0, n);
            byte[] data = bos.toByteArray();
            if (e.getName().endsWith(".class")) {
                ClassReader cr = new ClassReader(data);
                ClassWriter cw = new ClassWriter(0);
                cr.accept(cw, ClassReader.SKIP_DEBUG);
                data = cw.toByteArray();
            }
            ZipEntry ne = new ZipEntry(e.getName());
            zout.putNextEntry(ne);
            zout.write(data);
            zout.closeEntry();
        }
        zout.close(); zin.close();
        System.out.println("stripped " + args[1]);
    }
}
