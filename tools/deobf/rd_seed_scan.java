import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/**
 * rd_seed_scan: static inventory of the ZeroDay per-class long-seed expression
 *   foggy1107.a(long C1, long C2, Object clazz).a(long C3)
 *
 * Reads bytecode with ASM tree API only (never loads/executes reference classes).
 * Symbolically tracks int/long constants on the operand stack so that the three
 * arguments are recovered even when the obfuscator shuffles the stack.
 *
 * Usage: java -cp asm.jar:asm-tree.jar:. rd_seed_scan <jar> <out.tsv>
 * Output columns: class, method, offset, C1, C2, C3, after(instruction)
 */
public class rd_seed_scan {
    static final String FOGGY = "zeroday/foggy1107";
    static final String PROMISE = "zeroday/promise2462";
    static final String FOGGY_A = "a";
    static final String FOGGY_A_DESC = "(JJLjava/lang/Object;)Lzeroday/promise2462;";

    public static void main(String[] args) throws Exception {
        Path jar = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        if (out.getParent() != null) Files.createDirectories(out.getParent());
        PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(out.toFile()), "UTF-8"));
        int classes = 0, methods = 0, sites = 0, withCall = 0, missingConst = 0;
        int clinitSites = 0, otherSites = 0;
        Map<String,Integer> afterHist = new TreeMap<>();
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/")) continue;
                byte[] b;
                try (InputStream in = zf.getInputStream(e)) { b = in.readAllBytes(); }
                ClassNode cn;
                try {
                    cn = new ClassNode();
                    new ClassReader(b).accept(cn, ClassReader.SKIP_FRAMES);
                } catch (Exception ex) { continue; }
                classes++;
                for (MethodNode m : cn.methods) {
                    methods++;
                    if (m.instructions == null) continue;
                    for (AbstractInsnNode insn : m.instructions) {
                        if (!(insn instanceof MethodInsnNode)) continue;
                        MethodInsnNode mi = (MethodInsnNode) insn;
                        if (mi.getOpcode() != Opcodes.INVOKESTATIC) continue;
                        if (!mi.owner.equals(FOGGY) || !mi.name.equals("a") || !mi.desc.equals(FOGGY_A_DESC)) continue;
                        Site site = analyse(m, insn);
                        sites++;
                        boolean isClinit = m.name.equals("<clinit>");
                        if (isClinit) clinitSites++; else otherSites++;
                        if (site.after == null) missingConst++;
                        pw.println(cn.name + "\t" + m.name + m.desc + "\t" + site.offset + "\t" + site.c1 + "\t" + site.c2 + "\t" + site.c3 + "\t" + site.after);
                        if (site.after == null) pw.flush();
                    }
                }
            }
        }
        pw.close();
        System.out.println("classes=" + classes + " methods=" + methods + " foggyA_sites=" + sites
                + " clinit=" + clinitSites + " other=" + otherSites + " unresolved=" + missingConst);
        System.out.println("wrote " + out.toAbsolutePath());
    }

    static final class Site { long c1, c2, c3; String after; int offset; }

    /**
     * Runs a linear symbolic stack machine over the method up to the foggy1107.a call,
     * then keeps going to the invokeinterface promise2462.a(J)J to get C3.
     */
    static Site analyse(MethodNode m, AbstractInsnNode call) {
        Site s = new Site();
        s.c1 = 0; s.c2 = 0; s.c3 = 0;
        s.after = null;
        s.offset = offsetOf(m, call);
        ArrayList<Object> st = new ArrayList<>();
        Object[] locals = new Object[Math.max(m.maxLocals, 8)];
        Arrays.fill(locals, UNK);
        boolean c1ok = false, c2ok = false, c3ok = false;
        boolean reached = false;
        int afterCallSteps = 0;
        for (AbstractInsnNode in = m.instructions.getFirst(); in != null; in = in.getNext()) {
            if (in == call) {
                reached = true;
                int n = st.size();
                if (n >= 3) {
                    Object o1 = st.get(n - 3), o2 = st.get(n - 2);
                    if (o1 instanceof Long && o2 instanceof Long) { s.c1 = (Long) o1; c1ok = true; }
                    if (o2 instanceof Long) { s.c2 = (Long) o2; c2ok = true; }
                    st.subList(n - 3, n).clear();
                } else { st.clear(); }
                st.add(UNK); // promise2462 result
                continue;
            }
            int op = in.getOpcode();
            if (op < 0) continue; // labels, line numbers, frames
            if (reached) {
                if (afterCallSteps == 0) {
                    s.after = describe(in);
                }
                afterCallSteps++;
                if (in instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) in;
                    if (mi.getOpcode() == Opcodes.INVOKEINTERFACE && mi.owner.equals(PROMISE) && mi.name.equals("a") && mi.desc.equals("(J)J")) {
                        int n = st.size();
                        if (n >= 2 && st.get(n - 1) instanceof Long) { s.c3 = (Long) st.get(n - 1); c3ok = true; }
                        if (n >= 2) st.subList(n - 2, n).clear();
                        st.add(UNK);
                        // describe the instruction(s) that consume the returned long
                        StringBuilder sb = new StringBuilder();
                        AbstractInsnNode q = in.getNext();
                        int k = 0;
                        while (q != null && k < 3) {
                            if (q.getOpcode() >= 0) { sb.append(sb.length() == 0 ? "" : " ; ").append(describe(q)); k++; }
                            q = q.getNext();
                        }
                        s.after = sb.toString();
                        break;
                    }
                }
            }
            step(in, st, locals);
            if (st.size() > 60) { // safety: unknown stack growth due to unsupported opcode
                while (st.size() > 3) st.remove(0);
            }
        }
        if (!(c1ok && c2ok && c3ok)) {
            return new Site(); // all zero => unresolved, caller prints null after only if after==null
        }
        return s;
    }

    static final Object UNK = new Object();
    static final Object UNK2 = new Object();

    static int offsetOf(MethodNode m, AbstractInsnNode n) {
        // instruction index in the ASM InsnList (not bytecode offset; stable enough for site identity)
        int i = 0;
        for (AbstractInsnNode x = m.instructions.getFirst(); x != null; x = x.getNext()) {
            if (x == n) return i;
            i++;
        }
        return -1;
    }

    static String describe(AbstractInsnNode in) {
        if (in instanceof FieldInsnNode) {
            FieldInsnNode f = (FieldInsnNode) in;
            return opName(in.getOpcode()) + " " + f.owner + "." + f.name + ":" + f.desc;
        }
        if (in instanceof VarInsnNode) return opName(in.getOpcode()) + " " + ((VarInsnNode) in).var;
        if (in instanceof MethodInsnNode) {
            MethodInsnNode mi = (MethodInsnNode) in;
            return opName(in.getOpcode()) + " " + mi.owner + "." + mi.name + mi.desc;
        }
        if (in instanceof LdcInsnNode) return "ldc " + ((LdcInsnNode) in).cst;
        if (in instanceof IntInsnNode) return opName(in.getOpcode()) + " " + ((IntInsnNode) in).operand;
        if (in instanceof InsnNode) return opName(in.getOpcode());
        return in.getClass().getSimpleName();
    }

    static String opName(int op) {
        switch (op) {
            case Opcodes.PUTSTATIC: return "putstatic";
            case Opcodes.GETSTATIC: return "getstatic";
            case Opcodes.PUTFIELD: return "putfield";
            case Opcodes.GETFIELD: return "getfield";
            case Opcodes.INVOKESTATIC: return "invokestatic";
            case Opcodes.INVOKEVIRTUAL: return "invokevirtual";
            case Opcodes.INVOKESPECIAL: return "invokespecial";
            case Opcodes.INVOKEINTERFACE: return "invokeinterface";
            case Opcodes.ILOAD: return "iload";
            case Opcodes.LLOAD: return "lload";
            case Opcodes.ALOAD: return "aload";
            case Opcodes.ISTORE: return "istore";
            case Opcodes.LSTORE: return "lstore";
            case Opcodes.ASTORE: return "astore";
            case Opcodes.NEW: return "new";
            case Opcodes.ANEWARRAY: return "anewarray";
            case Opcodes.CHECKCAST: return "checkcast";
            case Opcodes.INSTANCEOF: return "instanceof";
            default: return op < 0 ? "?" : OpcodeName.names[op];
        }
    }

    static void push(ArrayList<Object> st, Object v) { st.add(v); }

    static void step(AbstractInsnNode in, ArrayList<Object> st, Object[] loc) {
        if (in instanceof LdcInsnNode) {
            Object c = ((LdcInsnNode) in).cst;
            if (c instanceof Long || c instanceof Integer) push(st, c);
            else if (c instanceof Float || c instanceof Double) push(st, c);
            else push(st, UNK);
            return;
        }
        if (in instanceof IntInsnNode) {
            IntInsnNode ii = (IntInsnNode) in;
            if (in.getOpcode() == Opcodes.BIPUSH || in.getOpcode() == Opcodes.SIPUSH) { push(st, Integer.valueOf(ii.operand)); return; }
            if (in.getOpcode() == Opcodes.NEWARRAY) { push(st, UNK); return; }
            push(st, UNK); return;
        }
        int op = in.getOpcode();
        switch (op) {
            case Opcodes.NOP: case Opcodes.GOTO: case Opcodes.IINC: return;
            case Opcodes.ACONST_NULL: push(st, null); return;
            case Opcodes.ICONST_M1: push(st, -1); return;
            case Opcodes.ICONST_0: push(st, 0); return;
            case Opcodes.ICONST_1: push(st, 1); return;
            case Opcodes.ICONST_2: push(st, 2); return;
            case Opcodes.ICONST_3: push(st, 3); return;
            case Opcodes.ICONST_4: push(st, 4); return;
            case Opcodes.ICONST_5: push(st, 5); return;
            case Opcodes.LCONST_0: push(st, 0L); return;
            case Opcodes.LCONST_1: push(st, 1L); return;
            case Opcodes.FCONST_0: push(st, UNK); return;
            case Opcodes.FCONST_1: case Opcodes.FCONST_2: push(st, UNK); return;
            case Opcodes.DCONST_0: case Opcodes.DCONST_1: push(st, UNK); return;
            // loads
            case Opcodes.ILOAD: case Opcodes.FLOAD: case Opcodes.ALOAD: {
                int v = ((VarInsnNode) in).var;
                push(st, v < loc.length ? loc[v] : UNK); return;
            }
            case Opcodes.LLOAD: case Opcodes.DLOAD: {
                int v = ((VarInsnNode) in).var;
                push(st, v < loc.length ? loc[v] : UNK); return;
            }
            // stores
            case Opcodes.ISTORE: case Opcodes.FSTORE: case Opcodes.ASTORE: {
                int v = ((VarInsnNode) in).var;
                Object val = pop(st);
                if (v < loc.length) loc[v] = val;
                return;
            }
            case Opcodes.LSTORE: case Opcodes.DSTORE: {
                int v = ((VarInsnNode) in).var;
                Object val = pop(st);
                if (v < loc.length) loc[v] = val;
                if (v + 1 < loc.length) loc[v + 1] = UNK2;
                return;
            }
            case Opcodes.POP: pop(st); return;
            case Opcodes.POP2: { pop(st); pop(st); return; }
            case Opcodes.DUP: { Object a = pop(st); push(st, a); push(st, a); return; }
            case Opcodes.DUP_X1: { Object a = pop(st), b = pop(st); push(st, a); push(st, b); push(st, a); return; }
            case Opcodes.DUP_X2: { Object a = pop(st), b = pop(st), c = pop(st); push(st, a); push(st, c); push(st, b); push(st, a); return; }
            case Opcodes.DUP2: { Object a = pop(st), b = pop(st); push(st, b); push(st, a); push(st, b); push(st, a); return; }
            case Opcodes.DUP2_X1: { Object a = pop(st), b = pop(st), c = pop(st); push(st, b); push(st, a); push(st, c); push(st, b); push(st, a); return; }
            case Opcodes.SWAP: { Object a = pop(st), b = pop(st); push(st, a); push(st, b); return; }
            // array loads -> unknown
            case Opcodes.IALOAD: case Opcodes.LALOAD: case Opcodes.FALOAD: case Opcodes.DALOAD:
            case Opcodes.AALOAD: case Opcodes.BALOAD: case Opcodes.CALOAD: case Opcodes.SALOAD: {
                pop(st); pop(st); push(st, UNK); return;
            }
            // array stores
            case Opcodes.IASTORE: case Opcodes.LASTORE: case Opcodes.FASTORE: case Opcodes.DASTORE:
            case Opcodes.AASTORE: case Opcodes.BASTORE: case Opcodes.CASTORE: case Opcodes.SASTORE: {
                pop(st); pop(st); pop(st); return;
            }
            // arithmetic
            case Opcodes.IADD: case Opcodes.ISUB: case Opcodes.IMUL: case Opcodes.IDIV: case Opcodes.IREM:
            case Opcodes.ISHL: case Opcodes.ISHR: case Opcodes.IUSHR: case Opcodes.IAND: case Opcodes.IOR: case Opcodes.IXOR: {
                Object a = pop(st), b = pop(st);
                push(st, iop(op, b, a)); return;
            }
            case Opcodes.LADD: case Opcodes.LSUB: case Opcodes.LMUL: case Opcodes.LDIV: case Opcodes.LREM:
            case Opcodes.LSHL: case Opcodes.LSHR: case Opcodes.LUSHR: case Opcodes.LAND: case Opcodes.LOR: case Opcodes.LXOR: {
                Object a = pop(st), b = pop(st);
                push(st, lop(op, b, a)); return;
            }
            case Opcodes.INEG: { Object a = pop(st); push(st, a instanceof Integer ? Integer.valueOf(-(Integer) a) : UNK); return; }
            case Opcodes.LNEG: { Object a = pop(st); push(st, a instanceof Long ? Long.valueOf(-(Long) a) : UNK); return; }
            case Opcodes.I2L: { Object a = pop(st); push(st, a instanceof Integer ? Long.valueOf((Integer) a) : UNK); return; }
            case Opcodes.L2I: { Object a = pop(st); push(st, a instanceof Long ? Integer.valueOf((int) (long) (Long) a) : UNK); return; }
            case Opcodes.I2B: { Object a = pop(st); push(st, a instanceof Integer ? Integer.valueOf((byte) (int) (Integer) a) : UNK); return; }
            case Opcodes.I2C: { Object a = pop(st); push(st, a instanceof Integer ? Integer.valueOf((char) (int) (Integer) a) : UNK); return; }
            case Opcodes.I2S: { Object a = pop(st); push(st, a instanceof Integer ? Integer.valueOf((short) (int) (Integer) a) : UNK); return; }
            case Opcodes.I2F: { pop(st); push(st, UNK); return; }
            case Opcodes.L2F: case Opcodes.L2D: case Opcodes.F2L: case Opcodes.D2L: { pop(st); push(st, UNK); return; }
            case Opcodes.I2D: case Opcodes.F2D: case Opcodes.D2I: case Opcodes.D2F: case Opcodes.F2I: { pop(st); push(st, UNK); return; }
            case Opcodes.LCMP: { pop(st); pop(st); push(st, UNK); return; }
            case Opcodes.FCMPL: case Opcodes.FCMPG: case Opcodes.DCMPL: case Opcodes.DCMPG: { pop(st); pop(st); push(st, UNK); return; }
            // branches: linear symbolic tracking; condition pops ignored (constants tracked still works for straight-line prologues)
            case Opcodes.IFEQ: case Opcodes.IFNE: case Opcodes.IFLT: case Opcodes.IFGE: case Opcodes.IFGT: case Opcodes.IFLE:
            case Opcodes.IFNULL: case Opcodes.IFNONNULL: { pop(st); return; }
            case Opcodes.IF_ICMPEQ: case Opcodes.IF_ICMPNE: case Opcodes.IF_ICMPLT: case Opcodes.IF_ICMPGE:
            case Opcodes.IF_ICMPGT: case Opcodes.IF_ICMPLE: case Opcodes.IF_ACMPEQ: case Opcodes.IF_ACMPNE: {
                pop(st); pop(st); return;
            }
            case Opcodes.TABLESWITCH: case Opcodes.LOOKUPSWITCH: { pop(st); return; }
            case Opcodes.IRETURN: case Opcodes.LRETURN: case Opcodes.FRETURN: case Opcodes.DRETURN: case Opcodes.ARETURN: case Opcodes.RETURN: return;
            case Opcodes.GETSTATIC: { push(st, UNK); return; }
            case Opcodes.PUTSTATIC: { pop(st); return; }
            case Opcodes.GETFIELD: { pop(st); push(st, UNK); return; }
            case Opcodes.PUTFIELD: { pop(st); pop(st); return; }
            case Opcodes.INVOKEVIRTUAL: case Opcodes.INVOKESPECIAL: case Opcodes.INVOKESTATIC: case Opcodes.INVOKEINTERFACE: {
                MethodInsnNode mi = (MethodInsnNode) in;
                int n = Type.getArgumentTypes(mi.desc).length;
                for (int i = 0; i < n; i++) pop(st);
                if (mi.getOpcode() != Opcodes.INVOKESTATIC) pop(st);
                if (mi.desc.endsWith(")V")) { /* none */ }
                else if (mi.desc.endsWith(")Ljava/lang/String;") || mi.desc.endsWith(")Ljava/lang/Object;") || mi.desc.endsWith("]") || mi.desc.endsWith(";")) push(st, UNK);
                else if (mi.desc.endsWith(")J") || mi.desc.endsWith(")D")) push(st, UNK);
                else push(st, UNK);
                return;
            }
            case Opcodes.INVOKEDYNAMIC: {
                InvokeDynamicInsnNode id = (InvokeDynamicInsnNode) in;
                int n = Type.getArgumentTypes(id.desc).length;
                for (int i = 0; i < n; i++) pop(st);
                push(st, UNK); return;
            }
            case Opcodes.NEW: { push(st, UNK); return; }
            case Opcodes.ANEWARRAY: { pop(st); push(st, UNK); return; }
            case Opcodes.ARRAYLENGTH: { pop(st); push(st, UNK); return; }
            case Opcodes.CHECKCAST: { return; }
            case Opcodes.INSTANCEOF: { pop(st); push(st, UNK); return; }
            case Opcodes.MONITORENTER: case Opcodes.MONITOREXIT: { pop(st); return; }
            case Opcodes.ATHROW: { pop(st); return; }
            default: return;
        }
    }

    static Object pop(ArrayList<Object> st) {
        if (st.isEmpty()) return UNK;
        return st.remove(st.size() - 1);
    }

    static Object iop(int op, Object a, Object b) {
        if (!(a instanceof Integer) || !(b instanceof Integer)) return UNK;
        int x = (Integer) a, y = (Integer) b;
        int r;
        switch (op) {
            case Opcodes.IADD: r = x + y; break;
            case Opcodes.ISUB: r = x - y; break;
            case Opcodes.IMUL: r = x * y; break;
            case Opcodes.IDIV: if (y == 0) return UNK; r = x / y; break;
            case Opcodes.IREM: if (y == 0) return UNK; r = x % y; break;
            case Opcodes.ISHL: r = x << (y & 31); break;
            case Opcodes.ISHR: r = x >> (y & 31); break;
            case Opcodes.IUSHR: r = x >>> (y & 31); break;
            case Opcodes.IAND: r = x & y; break;
            case Opcodes.IOR: r = x | y; break;
            case Opcodes.IXOR: r = x ^ y; break;
            default: return UNK;
        }
        return Integer.valueOf(r);
    }

    static Object lop(int op, Object a, Object b) {
        if (op == Opcodes.LSHL || op == Opcodes.LSHR || op == Opcodes.LUSHR) {
            if (!(a instanceof Long) || !(b instanceof Integer)) return UNK;
            long x = (Long) a; int y = (Integer) b;
            long r;
            switch (op) {
                case Opcodes.LSHL: r = x << (y & 63); break;
                case Opcodes.LSHR: r = x >> (y & 63); break;
                default: r = x >>> (y & 63); break;
            }
            return Long.valueOf(r);
        }
        if (!(a instanceof Long) || !(b instanceof Long)) return UNK;
        long x = (Long) a, y = (Long) b;
        long r;
        switch (op) {
            case Opcodes.LADD: r = x + y; break;
            case Opcodes.LSUB: r = x - y; break;
            case Opcodes.LMUL: r = x * y; break;
            case Opcodes.LDIV: if (y == 0) return UNK; r = x / y; break;
            case Opcodes.LREM: if (y == 0) return UNK; r = x % y; break;
            case Opcodes.LAND: r = x & y; break;
            case Opcodes.LOR: r = x | y; break;
            case Opcodes.LXOR: r = x ^ y; break;
            default: return UNK;
        }
        return Long.valueOf(r);
    }
}

final class OpcodeName {
    static final String[] names = new String[256];
    static {
        for (java.lang.reflect.Field f : Opcodes.class.getFields()) {
            try {
                if (f.getType() == int.class && f.getName().startsWith("I")) {
                    int v = f.getInt(null);
                    if (v >= 0 && v < 256 && names[v] == null) names[v] = f.getName().substring(1);
                }
            } catch (Exception ignored) {}
        }
    }
}
