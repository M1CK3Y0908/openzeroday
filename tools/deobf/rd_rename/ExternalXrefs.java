import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Collect references from classes outside zeroday/ to zeroday types/members in the original JAR. */
public class ExternalXrefs {
  static Set<String> types = new TreeSet<>();
  static Set<String> fields = new TreeSet<>();
  static Set<String> methods = new TreeSet<>();
  static Set<String> drop = new TreeSet<>();
  static void typeName(String d) {
    if (d == null) return;
    int i = 0;
    while ((i = d.indexOf("Lzeroday/", i)) >= 0) {
      int j = d.indexOf(';', i);
      if (j < 0) break;
      types.add(d.substring(i + 1, j));
      i = j + 1;
    }
  }
  public static void main(String[] args) throws Exception {
    Set<String> extraOwners = new HashSet<>();
    if (args.length > 2) {
      for (String line : java.nio.file.Files.readAllLines(java.nio.file.Paths.get(args[2]))) {
        if (!line.trim().isEmpty()) extraOwners.add(line.trim());
      }
    }
    ZipFile zf = new ZipFile(args[0]);
    for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements();) {
      ZipEntry e = en.nextElement();
      String n = e.getName();
      String internal = n.endsWith(".class") ? n.substring(0, n.length() - 6) : "";
      if (!n.endsWith(".class")) continue;
      if (n.startsWith("zeroday/") && !extraOwners.contains(internal)) continue;
      ClassNode cn = new ClassNode();
      try { new ClassReader(zf.getInputStream(e)).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES); } catch (Exception ex) { continue; }
      typeName(cn.superName); for (String i : cn.interfaces) typeName(i); typeName(cn.signature);
      if (cn.outerClass != null) typeName(cn.outerClass);
      for (FieldNode f : cn.fields) { typeName(f.desc); typeName(f.signature); }
      for (MethodNode m : cn.methods) {
        typeName(m.desc); typeName(m.signature);
        if (m.exceptions != null) for (String x : m.exceptions) typeName(x);
        for (AbstractInsnNode a = m.instructions.getFirst(); a != null; a = a.getNext()) {
          if (a instanceof FieldInsnNode) {
            FieldInsnNode f = (FieldInsnNode) a;
            typeName(f.owner); typeName(f.desc);
            if (f.owner.startsWith("zeroday/")) fields.add(f.owner + "\t" + f.name + "\t" + f.desc);
          } else if (a instanceof MethodInsnNode) {
            MethodInsnNode mi = (MethodInsnNode) a;
            typeName(mi.owner); typeName(mi.desc);
            if (mi.owner.startsWith("zeroday/")) methods.add(mi.owner + "\t" + mi.name + "\t" + mi.desc);
          } else if (a instanceof TypeInsnNode) {
            typeName(((TypeInsnNode) a).desc);
          } else if (a instanceof MultiANewArrayInsnNode) {
            typeName(((MultiANewArrayInsnNode) a).desc);
          } else if (a instanceof InvokeDynamicInsnNode) {
            InvokeDynamicInsnNode ind = (InvokeDynamicInsnNode) a;
            typeName(ind.desc); refHandle(ind.bsm);
            if (ind.bsmArgs != null) for (Object o : ind.bsmArgs) refConst(o);
          } else if (a instanceof LdcInsnNode) {
            refConst(((LdcInsnNode) a).cst);
          }
        }
        if (m.tryCatchBlocks != null) for (TryCatchBlockNode t : m.tryCatchBlocks) typeName(t.type);
      }
    }
    try (PrintWriter w = new PrintWriter(args[1], "UTF-8")) {
      for (String x : types) w.println("T\t" + x);
      for (String x : fields) w.println("F\t" + x);
      for (String x : methods) w.println("M\t" + x);
    }
    System.out.println("types=" + types.size() + " fields=" + fields.size() + " methods=" + methods.size());
  }
  static void refHandle(Handle h) { if (h == null) return; typeName(h.getDesc()); if (h.getOwner().startsWith("zeroday/")) { if (h.getTag() <= 4) fields.add(h.getOwner()+"\t"+h.getName()+"\t"+h.getDesc()); else methods.add(h.getOwner()+"\t"+h.getName()+"\t"+h.getDesc()); } }
  static void refConst(Object o) {
    if (o instanceof Type) typeName(((Type) o).getDescriptor());
    else if (o instanceof Handle) refHandle((Handle) o);
    else if (o instanceof ConstantDynamic) { ConstantDynamic cd = (ConstantDynamic) o; typeName(cd.getDescriptor()); refHandle(cd.getBootstrapMethod()); for (int i=0;i<cd.getBootstrapMethodArgumentCount();i++) refConst(cd.getBootstrapMethodArgument(i)); }
  }
}
