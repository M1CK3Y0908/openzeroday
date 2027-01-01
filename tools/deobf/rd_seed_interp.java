import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import java.io.*;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * rd_seed_interp: independent static interpreter for the obfuscated seed system.
 *
 * It parses the ORIGINAL zeroday class bytes with ASM (tree API) and executes
 * only the pure computation of zeroday/foggy1107 and zeroday/princekin2765 with
 * a small hand-written JVM bytecode interpreter.  The original JAR is never
 * loaded into a class loader and no original bytecode is executed natively.
 * Only JDK data structures used by the seed graph (ArrayList, Vector,
 * ConcurrentHashMap, System.arraycopy) are emulated here.
 *
 * Semantics mirrored from Java:
 *   - int/long wrap-around arithmetic, shift masking, sign extension
 *   - class initialization (<clinit>) lazily on first active use
 *   - ConcurrentHashMap hash buckets (spread + linked bins + resize at 0.75)
 *   - ArrayList/Vector add/size/get/set and array clone
 *
 * Usage:
 *   java -cp asm.jar:asm-tree.jar:. rd_seed_interp <jar> one <C1> <C2> <C3> [token]
 *   java -cp asm.jar:asm-tree.jar:. rd_seed_interp <jar> batch <exprs.tsv> <out.tsv> [limit]
 *   java -cp asm.jar:asm-tree.jar:. rd_seed_interp <jar> state <C1> <C2> <C3>
 */
public class rd_seed_interp {
    static final String FOGGY = "zeroday/foggy1107";
    static final String PRINCE = "zeroday/princekin2765";
    static final String PROMISE = "zeroday/promise2462";

    static ZipFile zf;
    static final Map<String, ClassNode> CN = new HashMap<>();
    static final Map<String, Map<String, MethodNode>> METH = new HashMap<>();
    static final Map<String, Map<String, FieldNode>> FLD = new HashMap<>();
    static final Map<String, Map<String, Object>> STAT = new HashMap<>();
    static final Map<String, Integer> INIT = new HashMap<>(); // 1 = in progress, 2 = done
    static final Map<String, String> SUPER = new HashMap<>();
    static final Map<String, List<String>> IFACES = new HashMap<>();
    static final Map<MethodNode, InsnInfo> INFO = new IdentityHashMap<>();

    static boolean trace = false;
    static long steps = 0;
    static long calls = 0;

    // ------------------------------------------------------------------ model
    static final class JObj {
        final String cls;
        final HashMap<String, Object> f = new HashMap<>();
        JObj(String c) { cls = c; }
    }
    static final class JList {
        final ArrayList<Object> a = new ArrayList<>();
        final boolean vector;
        JList(boolean v) { vector = v; }
    }
    static final class JMap {
        static final class Node {
            final int hash; final Object key; Object val; Node next;
            Node(int h, Object k, Object v) { hash = h; key = k; val = v; }
        }
        Node[] tab;
        int size;
        int threshold;
        JMap(int cap) {
            int n = 1;
            while (n < cap) n <<= 1;
            if (n < 16) n = 16;
            tab = new Node[n];
            threshold = n - (n >>> 2);
        }
        static int spread(int h) { return (h ^ (h >>> 16)) & 0x7fffffff; }
        int hashOf(Object key) {
            if (key == null) throw new RuntimeException("CHM null key");
            return spread(javaHashCode(key));
        }
        Object get(Object key) {
            int h = hashOf(key);
            Node[] t = tab;
            Node e = t[(t.length - 1) & h];
            while (e != null) {
                if (e.hash == h) {
                    Object ek = e.key;
                    if (ek == key || (key != null && javaEquals(key, ek))) return e.val;
                }
                e = e.next;
            }
            return null;
        }
        Object put(Object key, Object val) {
            int h = hashOf(key);
            Node[] t = tab;
            int i = (t.length - 1) & h;
            Node f = t[i];
            if (f == null) {
                t[i] = new Node(h, key, val);
            } else {
                Node e = f;
                while (true) {
                    if (e.hash == h) {
                        Object ek = e.key;
                        if (ek == key || (key != null && javaEquals(key, ek))) {
                            Object old = e.val; e.val = val; return old;
                        }
                    }
                    if (e.next == null) { e.next = new Node(h, key, val); break; }
                    e = e.next;
                }
            }
            if (++size > threshold) resize();
            return null;
        }
        void resize() {
            Node[] old = tab;
            int n = old.length;
            Node[] nt = new Node[n << 1];
            for (Node e : old) {
                while (e != null) {
                    Node nx = e.next;
                    int idx = (nt.length - 1) & e.hash;
                    e.next = nt[idx];
                    nt[idx] = e;
                    e = nx;
                }
            }
            tab = nt;
            threshold = nt.length - (nt.length >>> 2);
        }
        int size() { return size; }
    }
    static final class JClass {
        final String name;
        JClass(String n) { name = n; }
        public String toString() { return "class " + name; }
    }
    static final class JExc extends RuntimeException {
        final Object value;
        JExc(Object v) { super("java-throwable"); value = v; }
    }

    static final class InsnInfo {
        AbstractInsnNode[] ins;
        HashMap<LabelNode, Integer> labels = new HashMap<>();
    }

    // ------------------------------------------------------------ class loading
    static ClassNode getCN(String name) {
        if (CN.containsKey(name)) return CN.get(name);
        ZipEntry e = zf.getEntry(name + ".class");
        if (e == null) { CN.put(name, null); return null; }
        try (InputStream in = zf.getInputStream(e)) {
            byte[] b = in.readAllBytes();
            ClassNode cn = new ClassNode();
            new ClassReader(b).accept(cn, ClassReader.SKIP_FRAMES);
            CN.put(name, cn);
            Map<String, MethodNode> mm = new HashMap<>();
            for (MethodNode m : cn.methods) {
                if (m.instructions != null) mm.put(m.name + m.desc, m);
                else mm.putIfAbsent(m.name + m.desc, m);
            }
            METH.put(name, mm);
            Map<String, FieldNode> ff = new HashMap<>();
            for (FieldNode f : cn.fields) ff.put(f.name, f);
            FLD.put(name, ff);
            SUPER.put(name, cn.superName);
            IFACES.put(name, new ArrayList<>(cn.interfaces));
            return cn;
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    static InsnInfo info(MethodNode m) {
        InsnInfo ii = INFO.get(m);
        if (ii != null) return ii;
        ii = new InsnInfo();
        int n = m.instructions.size();
        ii.ins = new AbstractInsnNode[n];
        int i = 0;
        for (AbstractInsnNode x = m.instructions.getFirst(); x != null; x = x.getNext()) {
            ii.ins[i] = x;
            if (x instanceof LabelNode) ii.labels.put((LabelNode) x, i);
            i++;
        }
        INFO.put(m, ii);
        return ii;
    }

    static Object defVal(String desc) {
        switch (desc.charAt(0)) {
            case 'J': return Long.valueOf(0L);
            case 'I': case 'Z': case 'B': case 'C': case 'S': return Integer.valueOf(0);
            case 'F': return Float.valueOf(0f);
            case 'D': return Double.valueOf(0d);
            default: return null;
        }
    }

    static boolean isModeled(String c) { return c != null && (c.equals(FOGGY) || c.equals(PRINCE)); }

    static Map<String, Object> statics(String c) {
        return STAT.computeIfAbsent(c, k -> new HashMap<>());
    }

    static void ensureInit(String c) {
        if (c == null) return;
        Integer st = INIT.get(c);
        if (st != null && (st == 2 || st == 1)) return;
        ClassNode cn = getCN(c);
        if (cn == null) return; // JDK class: no modeled init
        INIT.put(c, 1);
        Map<String, Object> sm = statics(c);
        for (FieldNode f : cn.fields) {
            if ((f.access & Opcodes.ACC_STATIC) != 0) sm.putIfAbsent(f.name, defVal(f.desc));
        }
        String sup = cn.superName;
        if (sup != null && isModeled(sup)) ensureInit(sup);
        MethodNode cl = METH.get(c).get("<clinit>()V");
        if (cl != null) exec(cl, c, new Object[0], false);
        INIT.put(c, 2);
    }

    static JObj newObj(String cls) {
        JObj o = new JObj(cls);
        Map<String, FieldNode> fm = FLD.get(cls);
        if (fm != null) for (FieldNode f : fm.values()) {
            if ((f.access & Opcodes.ACC_STATIC) == 0) o.f.put(f.name, defVal(f.desc));
        }
        return o;
    }

    static String fieldDesc(String owner, String name, String fallback) {
        Map<String, FieldNode> fm = FLD.get(owner);
        if (fm != null) { FieldNode f = fm.get(name); if (f != null) return f.desc; }
        return fallback;
    }

    static Object coerce(Object v, String desc) {
        switch (desc.charAt(0)) {
            case 'J': return v instanceof Long ? v : Long.valueOf(((Number) v).longValue());
            case 'I': case 'Z': case 'B': case 'C': case 'S': return v instanceof Integer ? v : Integer.valueOf(((Number) v).intValue());
            case 'F': return v instanceof Float ? v : Float.valueOf(((Number) v).floatValue());
            case 'D': return v instanceof Double ? v : Double.valueOf(((Number) v).doubleValue());
            default: return v;
        }
    }

    // ------------------------------------------------------------- java helpers
    static boolean javaEquals(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof JObj) {
            String rt = ((JObj) a).cls;
            MethodNode m = resolve(rt, "equals", "(Ljava/lang/Object;)Z");
            if (m != null) {
                Object r = exec(m, rt, new Object[]{a, b}, true);
                return ((Integer) r) != 0;
            }
        }
        if (a instanceof int[] && b instanceof int[]) return Arrays.equals((int[]) a, (int[]) b);
        if (a instanceof long[] && b instanceof long[]) return Arrays.equals((long[]) a, (long[]) b);
        if (a instanceof Object[] && b instanceof Object[]) return Arrays.deepEquals((Object[]) a, (Object[]) b);
        return a.equals(b);
    }

    static int javaHashCode(Object a) {
        if (a == null) throw new RuntimeException("NPE hashCode");
        if (a instanceof JObj) {
            String rt = ((JObj) a).cls;
            MethodNode m = resolve(rt, "hashCode", "()I");
            if (m != null) {
                Object r = exec(m, rt, new Object[]{a}, true);
                return (Integer) r;
            }
        }
        return System.identityHashCode(a);
    }

    static MethodNode resolve(String cls, String name, String desc) {
        String c = cls;
        while (c != null) {
            getCN(c);
            Map<String, MethodNode> mm = METH.get(c);
            if (mm != null) {
                MethodNode m = mm.get(name + desc);
                if (m != null) return m;
            }
            c = SUPER.get(c);
        }
        return null;
    }

    static boolean instanceOf(Object o, String type) {
        if (o == null) return false;
        if (type.equals("java/lang/Object")) return true;
        if (o instanceof JObj) {
            String c = ((JObj) o).cls;
            if (c.equals(type)) return true;
            // walk hierarchy + interfaces
            String k = c;
            while (k != null) {
                if (k.equals(type)) return true;
                List<String> is = IFACES.get(k);
                if (is != null) for (String it : is) if (it.equals(type) || instanceOfIface(it, type)) return true;
                k = SUPER.get(k);
            }
            return type.equals("java/lang/Cloneable") || type.equals("java/io/Serializable");
        }
        if (o instanceof JList) {
            return type.equals("java/util/ArrayList") || type.equals("java/util/Vector")
                    || type.equals("java/util/List") || type.equals("java/util/Collection")
                    || type.equals("java/lang/Iterable") || type.equals("java/util/AbstractList")
                    || type.equals("java/util/AbstractCollection");
        }
        if (o instanceof JMap) {
            return type.equals("java/util/concurrent/ConcurrentHashMap") || type.equals("java/util/Map")
                    || type.equals("java/util/concurrent/ConcurrentMap")
                    || type.equals("java/util/AbstractMap");
        }
        if (o instanceof int[]) return type.equals("[I") || type.equals("java/lang/Cloneable") || type.equals("java/io/Serializable");
        if (o instanceof long[]) return type.equals("[J") || type.equals("java/lang/Cloneable") || type.equals("java/io/Serializable");
        if (o instanceof Object[]) return type.equals("[Ljava/lang/Object;") || type.equals("java/lang/Cloneable") || type.equals("java/io/Serializable");
        if (o instanceof JClass) return type.equals("java/lang/Class");
        if (o instanceof String) return type.equals("java/lang/String") || type.equals("java/lang/CharSequence") || type.equals("java/io/Serializable") || type.equals("java/lang/Comparable");
        return false;
    }

    static boolean instanceOfIface(String it, String type) {
        if (it.equals(type)) return true;
        // interface superinterfaces: load if possible
        ClassNode cn = getCN(it);
        if (cn != null) for (String s : cn.interfaces) if (s.equals(type) || instanceOfIface(s, type)) return true;
        return false;
    }

    // --------------------------------------------------------------- invocation
    static Object callStatic(String owner, String name, String desc, Object[] args) {
        if (isModeled(owner)) {
            ensureInit(owner);
            MethodNode m = METH.get(owner).get(name + desc);
            if (m == null) throw new RuntimeException("no static method " + owner + "." + name + desc);
            return exec(m, owner, args, false);
        }
        return builtinStatic(owner, name, desc, args);
    }

    static Object callVirtual(Object recv, String owner, String name, String desc, Object[] args) {
        if (recv == null) throw new RuntimeException("NPE calling " + owner + "." + name + desc);
        if (trace) System.err.println("  VIRT " + owner + "." + name + desc + " on " + recv.getClass().getSimpleName());
        if (recv instanceof JObj) {
            String rt = ((JObj) recv).cls;
            MethodNode m = resolve(rt, name, desc);
            if (m != null) {
                Object[] full = new Object[args.length + 1];
                full[0] = recv;
                System.arraycopy(args, 0, full, 1, args.length);
                return exec(m, rt, full, true);
            }
            if (name.equals("hashCode") && desc.equals("()I")) return Integer.valueOf(System.identityHashCode(recv));
            if (name.equals("equals") && desc.equals("(Ljava/lang/Object;)Z")) return recv == args[0] ? Integer.valueOf(1) : Integer.valueOf(0);
            if (name.equals("toString") && desc.equals("()Ljava/lang/String;")) return recv.toString();
            throw new RuntimeException("unresolved virtual " + owner + "." + name + desc + " rt=" + rt);
        }
        return builtinInstance(recv, owner, name, desc, args);
    }

    static Object callSpecial(Object recv, String owner, String name, String desc, Object[] args) {
        if (name.equals("<init>")) {
            if (recv == null) throw new RuntimeException("NPE <init> " + owner);
            if (recv instanceof JObj) {
                String rt = ((JObj) recv).cls;
                if (owner.equals("java/lang/Object")) return null;
                MethodNode m = METH.get(owner) != null ? METH.get(owner).get(name + desc) : null;
                if (m == null) m = resolve(rt, name, desc);
                if (m != null) {
                    Object[] full = new Object[args.length + 1];
                    full[0] = recv;
                    System.arraycopy(args, 0, full, 1, args.length);
                    return exec(m, owner, full, true);
                }
                throw new RuntimeException("unresolved <init> " + owner + desc + " rt=" + rt);
            }
            builtinInit(recv, owner, desc, args);
            return null;
        }
        if (recv instanceof JObj) {
            MethodNode m = resolve(owner, name, desc);
            if (m == null) m = resolve(((JObj) recv).cls, name, desc);
            if (m != null) {
                Object[] full = new Object[args.length + 1];
                full[0] = recv;
                System.arraycopy(args, 0, full, 1, args.length);
                return exec(m, owner, full, true);
            }
        }
        return callVirtual(recv, owner, name, desc, args);
    }

    static void builtinInit(Object recv, String owner, String desc, Object[] args) {
        if (recv instanceof JList) {
            if (desc.equals("()V")) return;
            if (desc.equals("(Ljava/util/Collection;)V")) {
                JList src = (JList) args[0];
                ((JList) recv).a.addAll(src.a);
                return;
            }
            if (desc.equals("(I)V")) return;
            throw new RuntimeException("JList init " + desc);
        }
        if (recv instanceof JMap) {
            // created with default 16; <init>() no-op, <init>(I) recompute
            return;
        }
        if (recv instanceof JObj && owner.equals("java/lang/Object")) return;
        throw new RuntimeException("builtinInit " + recv.getClass().getSimpleName() + " " + owner + desc);
    }

    static Object builtinStatic(String owner, String name, String desc, Object[] args) {
        if (owner.equals("java/lang/System")) {
            if (name.equals("arraycopy")) {
                System.arraycopy(args[0], ((Integer) args[1]).intValue(), args[2], ((Integer) args[3]).intValue(), ((Integer) args[4]).intValue());
                return null;
            }
            if (name.equals("identityHashCode")) return Integer.valueOf(System.identityHashCode(args[0]));
        }
        throw new RuntimeException("unsupported static call " + owner + "." + name + desc);
    }

    static Object builtinInstance(Object recv, String owner, String name, String desc, Object[] args) {
        if (recv instanceof JList) {
            JList l = (JList) recv;
            if (name.equals("add") && desc.equals("(Ljava/lang/Object;)Z")) { l.a.add(args[0]); return Integer.valueOf(1); }
            if (name.equals("add") && desc.equals("(ILjava/lang/Object;)V")) { l.a.add(((Integer) args[0]).intValue(), args[1]); return null; }
            if (name.equals("size") && desc.equals("()I")) return Integer.valueOf(l.a.size());
            if (name.equals("get") && desc.equals("(I)Ljava/lang/Object;")) return l.a.get(((Integer) args[0]).intValue());
            if (name.equals("set") && desc.equals("(ILjava/lang/Object;)Ljava/lang/Object;")) return l.a.set(((Integer) args[0]).intValue(), args[1]);
            if (name.equals("remove") && desc.equals("(I)Ljava/lang/Object;")) return l.a.remove(((Integer) args[0]).intValue());
            if (name.equals("isEmpty") && desc.equals("()Z")) return Integer.valueOf(l.a.isEmpty() ? 1 : 0);
            if (name.equals("clone") && desc.equals("()Ljava/lang/Object;")) return new ArrayList<>(l.a);
        }
        if (recv instanceof JMap) {
            JMap m = (JMap) recv;
            if (name.equals("get") && desc.equals("(Ljava/lang/Object;)Ljava/lang/Object;")) return m.get(args[0]);
            if (name.equals("put") && desc.equals("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")) return m.put(args[0], args[1]);
            if (name.equals("size") && desc.equals("()I")) return Integer.valueOf(m.size());
            if (name.equals("containsKey") && desc.equals("(Ljava/lang/Object;)Z")) return Integer.valueOf(m.get(args[0]) != null ? 1 : 0);
            if (name.equals("remove") && desc.equals("(Ljava/lang/Object;)Ljava/lang/Object;")) throw new RuntimeException("CHM.remove not modeled");
        }
        if (recv instanceof int[] && name.equals("clone")) return ((int[]) recv).clone();
        if (recv instanceof long[] && name.equals("clone")) return ((long[]) recv).clone();
        if (recv instanceof Object[] && name.equals("clone")) return ((Object[]) recv).clone();
        if (recv instanceof String) {
            if (name.equals("length") && desc.equals("()I")) return Integer.valueOf(((String) recv).length());
            if (name.equals("charAt") && desc.equals("(I)C")) return Integer.valueOf(((String) recv).charAt(((Integer) args[0]).intValue()));
        }
        if (recv instanceof JClass && name.equals("getName") && desc.equals("()Ljava/lang/String;")) return ((JClass) recv).name.replace('/', '.');
        throw new RuntimeException("unsupported instance call " + owner + "." + name + desc + " recv=" + recv.getClass().getSimpleName());
    }

    // ---------------------------------------------------------------- execution
    static Object exec(MethodNode m, String owner, Object[] argv, boolean hasThis) {
        calls++;
        InsnInfo ii = info(m);
        AbstractInsnNode[] ins = ii.ins;
        Object[] loc = new Object[Math.max(m.maxLocals, 1) + 8];
        int si = 0;
        int ai = 0;
        if (hasThis) { loc[si++] = argv[ai++]; }
        Type[] at = Type.getArgumentTypes(m.desc);
        for (Type t : at) {
            loc[si] = argv[ai++];
            si += (t.getSize() == 2 ? 2 : 1);
        }
        ArrayList<Object> st = new ArrayList<>(8);
        int pc = 0;
        while (pc < ins.length) {
            AbstractInsnNode n = ins[pc];
            int op = n.getOpcode();
            if (op < 0) { pc++; continue; }
            steps++;
            switch (op) {
                case Opcodes.NOP: break;
                case Opcodes.ACONST_NULL: st.add(null); break;
                case Opcodes.ICONST_M1: st.add(-1); break;
                case Opcodes.ICONST_0: st.add(0); break;
                case Opcodes.ICONST_1: st.add(1); break;
                case Opcodes.ICONST_2: st.add(2); break;
                case Opcodes.ICONST_3: st.add(3); break;
                case Opcodes.ICONST_4: st.add(4); break;
                case Opcodes.ICONST_5: st.add(5); break;
                case Opcodes.LCONST_0: st.add(0L); break;
                case Opcodes.LCONST_1: st.add(1L); break;
                case Opcodes.FCONST_0: st.add(0f); break;
                case Opcodes.FCONST_1: st.add(1f); break;
                case Opcodes.FCONST_2: st.add(2f); break;
                case Opcodes.DCONST_0: st.add(0d); break;
                case Opcodes.DCONST_1: st.add(1d); break;
                case Opcodes.BIPUSH: case Opcodes.SIPUSH: st.add(((IntInsnNode) n).operand); break;
                case Opcodes.LDC: {
                    Object c = ((LdcInsnNode) n).cst;
                    if (c instanceof Type) st.add(new JClass(((Type) c).getInternalName()));
                    else if (c instanceof Handle) throw new RuntimeException("LDC Handle unsupported");
                    else st.add(c);
                    break;
                }
                case Opcodes.ILOAD: case Opcodes.FLOAD: case Opcodes.ALOAD: st.add(loc[((VarInsnNode) n).var]); break;
                case Opcodes.LLOAD: case Opcodes.DLOAD: st.add(loc[((VarInsnNode) n).var]); break;
                case Opcodes.ISTORE: case Opcodes.FSTORE: case Opcodes.ASTORE: loc[((VarInsnNode) n).var] = pop(st); break;
                case Opcodes.LSTORE: case Opcodes.DSTORE: loc[((VarInsnNode) n).var] = pop(st); break;
                case Opcodes.IINC: {
                    IincInsnNode v = (IincInsnNode) n;
                    int cur = ((Integer) loc[v.var]).intValue();
                    loc[v.var] = Integer.valueOf(cur + v.incr);
                    break;
                }
                case Opcodes.IALOAD: { int idx = (Integer) pop(st); int[] a = (int[]) pop(st); st.add(a[idx]); break; }
                case Opcodes.LALOAD: { int idx = (Integer) pop(st); long[] a = (long[]) pop(st); st.add(a[idx]); break; }
                case Opcodes.FALOAD: { int idx = (Integer) pop(st); float[] a = (float[]) pop(st); st.add(a[idx]); break; }
                case Opcodes.DALOAD: { int idx = (Integer) pop(st); double[] a = (double[]) pop(st); st.add(a[idx]); break; }
                case Opcodes.AALOAD: { int idx = (Integer) pop(st); Object[] a = (Object[]) pop(st); st.add(a[idx]); break; }
                case Opcodes.BALOAD: { int idx = (Integer) pop(st); Object a = pop(st); if (a instanceof byte[]) st.add((int) ((byte[]) a)[idx]); else if (a instanceof boolean[]) st.add(((boolean[]) a)[idx] ? 1 : 0); else throw new RuntimeException("BALOAD " + a); break; }
                case Opcodes.CALOAD: { int idx = (Integer) pop(st); char[] a = (char[]) pop(st); st.add((int) a[idx]); break; }
                case Opcodes.SALOAD: { int idx = (Integer) pop(st); short[] a = (short[]) pop(st); st.add((int) a[idx]); break; }
                case Opcodes.IASTORE: { int v = (Integer) pop(st); int idx = (Integer) pop(st); int[] a = (int[]) pop(st); a[idx] = v; break; }
                case Opcodes.LASTORE: { long v = (Long) pop(st); int idx = (Integer) pop(st); long[] a = (long[]) pop(st); a[idx] = v; break; }
                case Opcodes.FASTORE: { float v = (Float) pop(st); int idx = (Integer) pop(st); float[] a = (float[]) pop(st); a[idx] = v; break; }
                case Opcodes.DASTORE: { double v = (Double) pop(st); int idx = (Integer) pop(st); double[] a = (double[]) pop(st); a[idx] = v; break; }
                case Opcodes.AASTORE: { Object v = pop(st); int idx = (Integer) pop(st); Object[] a = (Object[]) pop(st); a[idx] = v; break; }
                case Opcodes.BASTORE: { int v = (Integer) pop(st); int idx = (Integer) pop(st); Object a = pop(st); if (a instanceof byte[]) ((byte[]) a)[idx] = (byte) v; else if (a instanceof boolean[]) ((boolean[]) a)[idx] = v != 0; else throw new RuntimeException("BASTORE " + a); break; }
                case Opcodes.CASTORE: { int v = (Integer) pop(st); int idx = (Integer) pop(st); char[] a = (char[]) pop(st); a[idx] = (char) v; break; }
                case Opcodes.SASTORE: { int v = (Integer) pop(st); int idx = (Integer) pop(st); short[] a = (short[]) pop(st); a[idx] = (short) v; break; }
                case Opcodes.POP: pop(st); break;
                case Opcodes.POP2: pop2(st); break;
                case Opcodes.DUP: { Object a = pop(st); st.add(a); st.add(a); break; }
                case Opcodes.DUP_X1: { Object a = pop(st), b = pop(st); st.add(a); st.add(b); st.add(a); break; }
                case Opcodes.DUP_X2: { Object a = pop(st), b = pop(st), c = pop(st); st.add(a); st.add(c); st.add(b); st.add(a); break; }
                case Opcodes.DUP2: { Object a = pop(st), b = pop(st); st.add(b); st.add(a); st.add(b); st.add(a); break; }
                case Opcodes.DUP2_X1: { Object a = pop(st), b = pop(st), c = pop(st); st.add(b); st.add(a); st.add(c); st.add(b); st.add(a); break; }
                case Opcodes.DUP2_X2: { Object a = pop(st), b = pop(st), c = pop(st), d = pop(st); st.add(b); st.add(a); st.add(d); st.add(c); st.add(b); st.add(a); break; }
                case Opcodes.SWAP: { Object a = pop(st), b = pop(st); st.add(a); st.add(b); break; }
                case Opcodes.IADD: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a + b); break; }
                case Opcodes.ISUB: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a - b); break; }
                case Opcodes.IMUL: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a * b); break; }
                case Opcodes.IDIV: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a / b); break; }
                case Opcodes.IREM: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a % b); break; }
                case Opcodes.INEG: st.add(-((Integer) pop(st))); break;
                case Opcodes.ISHL: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a << b); break; }
                case Opcodes.ISHR: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a >> b); break; }
                case Opcodes.IUSHR: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a >>> b); break; }
                case Opcodes.IAND: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a & b); break; }
                case Opcodes.IOR: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a | b); break; }
                case Opcodes.IXOR: { int b = (Integer) pop(st), a = (Integer) pop(st); st.add(a ^ b); break; }
                case Opcodes.LADD: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a + b); break; }
                case Opcodes.LSUB: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a - b); break; }
                case Opcodes.LMUL: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a * b); break; }
                case Opcodes.LDIV: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a / b); break; }
                case Opcodes.LREM: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a % b); break; }
                case Opcodes.LNEG: st.add(-((Long) pop(st))); break;
                case Opcodes.LSHL: { int b = (Integer) pop(st); long a = (Long) pop(st); st.add(a << b); break; }
                case Opcodes.LSHR: { int b = (Integer) pop(st); long a = (Long) pop(st); st.add(a >> b); break; }
                case Opcodes.LUSHR: { int b = (Integer) pop(st); long a = (Long) pop(st); st.add(a >>> b); break; }
                case Opcodes.LAND: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a & b); break; }
                case Opcodes.LOR: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a | b); break; }
                case Opcodes.LXOR: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a ^ b); break; }
                case Opcodes.I2L: st.add((long) (Integer) pop(st)); break;
                case Opcodes.I2F: st.add((float) (Integer) pop(st)); break;
                case Opcodes.I2D: st.add((double) (Integer) pop(st)); break;
                case Opcodes.L2I: st.add((int) (long) (Long) pop(st)); break;
                case Opcodes.L2F: st.add((float) (long) (Long) pop(st)); break;
                case Opcodes.L2D: st.add((double) (long) (Long) pop(st)); break;
                case Opcodes.F2I: st.add((int) (float) (Float) pop(st)); break;
                case Opcodes.F2L: st.add((long) (float) (Float) pop(st)); break;
                case Opcodes.F2D: st.add((double) (float) (Float) pop(st)); break;
                case Opcodes.D2I: st.add((int) (double) (Double) pop(st)); break;
                case Opcodes.D2L: st.add((long) (double) (Double) pop(st)); break;
                case Opcodes.D2F: st.add((float) (double) (Double) pop(st)); break;
                case Opcodes.I2B: st.add((int) (byte) (int) (Integer) pop(st)); break;
                case Opcodes.I2C: st.add((int) (char) (int) (Integer) pop(st)); break;
                case Opcodes.I2S: st.add((int) (short) (int) (Integer) pop(st)); break;
                case Opcodes.LCMP: { long b = (Long) pop(st), a = (Long) pop(st); st.add(a > b ? 1 : (a < b ? -1 : 0)); break; }
                case Opcodes.IFEQ: if ((Integer) pop(st) == 0) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break;
                case Opcodes.IFNE: if ((Integer) pop(st) != 0) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break;
                case Opcodes.IFLT: if ((Integer) pop(st) < 0) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break;
                case Opcodes.IFGE: if ((Integer) pop(st) >= 0) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break;
                case Opcodes.IFGT: if ((Integer) pop(st) > 0) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break;
                case Opcodes.IFLE: if ((Integer) pop(st) <= 0) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break;
                case Opcodes.IF_ICMPEQ: { int b = (Integer) pop(st), a = (Integer) pop(st); if (a == b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ICMPNE: { int b = (Integer) pop(st), a = (Integer) pop(st); if (a != b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ICMPLT: { int b = (Integer) pop(st), a = (Integer) pop(st); if (a < b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ICMPGE: { int b = (Integer) pop(st), a = (Integer) pop(st); if (a >= b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ICMPGT: { int b = (Integer) pop(st), a = (Integer) pop(st); if (a > b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ICMPLE: { int b = (Integer) pop(st), a = (Integer) pop(st); if (a <= b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ACMPEQ: { Object b = pop(st), a = pop(st); if (a == b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IF_ACMPNE: { Object b = pop(st), a = pop(st); if (a != b) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IFNULL: { if (pop(st) == null) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.IFNONNULL: { if (pop(st) != null) { pc = ii.labels.get(((JumpInsnNode) n).label); continue; } break; }
                case Opcodes.GOTO: pc = ii.labels.get(((JumpInsnNode) n).label); continue;
                case Opcodes.TABLESWITCH: {
                    TableSwitchInsnNode ts = (TableSwitchInsnNode) n;
                    int k = (Integer) pop(st);
                    if (k < ts.min || k > ts.max) pc = ii.labels.get(ts.dflt);
                    else pc = ii.labels.get(ts.labels.get(k - ts.min));
                    continue;
                }
                case Opcodes.LOOKUPSWITCH: {
                    LookupSwitchInsnNode ls = (LookupSwitchInsnNode) n;
                    int k = (Integer) pop(st);
                    int idx = ls.keys.indexOf(k);
                    pc = ii.labels.get(idx < 0 ? ls.dflt : ls.labels.get(idx));
                    continue;
                }
                case Opcodes.IRETURN: case Opcodes.LRETURN: case Opcodes.FRETURN: case Opcodes.DRETURN: case Opcodes.ARETURN:
                    return pop(st);
                case Opcodes.RETURN: return null;
                case Opcodes.GETSTATIC: {
                    FieldInsnNode f = (FieldInsnNode) n;
                    if (isModeled(f.owner)) {
                        ensureInit(f.owner);
                        Map<String, Object> sm = statics(f.owner);
                        if (!sm.containsKey(f.name)) sm.put(f.name, defVal(f.desc));
                        st.add(sm.get(f.name));
                    } else if (f.owner.equals("java/lang/Integer") && f.name.equals("TYPE")) {
                        st.add(new JClass("java/lang/Integer"));
                    } else {
                        throw new RuntimeException("unsupported getstatic " + f.owner + "." + f.name + ":" + f.desc);
                    }
                    break;
                }
                case Opcodes.PUTSTATIC: {
                    FieldInsnNode f = (FieldInsnNode) n;
                    Object v = pop(st);
                    if (!isModeled(f.owner)) throw new RuntimeException("unsupported putstatic " + f.owner + "." + f.name);
                    ensureInit(f.owner);
                    statics(f.owner).put(f.name, coerce(v, f.desc));
                    break;
                }
                case Opcodes.GETFIELD: {
                    FieldInsnNode f = (FieldInsnNode) n;
                    JObj o = (JObj) pop(st);
                    Object v = o.f.get(f.name);
                    if (v == null && !o.f.containsKey(f.name)) v = defVal(f.desc);
                    st.add(v);
                    break;
                }
                case Opcodes.PUTFIELD: {
                    FieldInsnNode f = (FieldInsnNode) n;
                    Object v = pop(st);
                    JObj o = (JObj) pop(st);
                    o.f.put(f.name, coerce(v, f.desc));
                    break;
                }
                case Opcodes.INVOKEVIRTUAL: {
                    MethodInsnNode mi = (MethodInsnNode) n;
                    Object[] args = popArgs(st, mi.desc);
                    Object recv = pop(st);
                    Object r = callVirtual(recv, mi.owner, mi.name, mi.desc, args);
                    if (!mi.desc.endsWith(")V")) st.add(r);
                    break;
                }
                case Opcodes.INVOKESPECIAL: {
                    MethodInsnNode mi = (MethodInsnNode) n;
                    Object[] args = popArgs(st, mi.desc);
                    Object recv = pop(st);
                    Object r = callSpecial(recv, mi.owner, mi.name, mi.desc, args);
                    if (!mi.desc.endsWith(")V")) st.add(r);
                    break;
                }
                case Opcodes.INVOKESTATIC: {
                    MethodInsnNode mi = (MethodInsnNode) n;
                    Object[] args = popArgs(st, mi.desc);
                    Object r = callStatic(mi.owner, mi.name, mi.desc, args);
                    if (!mi.desc.endsWith(")V")) st.add(r);
                    break;
                }
                case Opcodes.INVOKEINTERFACE: {
                    MethodInsnNode mi = (MethodInsnNode) n;
                    Object[] args = popArgs(st, mi.desc);
                    Object recv = pop(st);
                    Object r = callVirtual(recv, mi.owner, mi.name, mi.desc, args);
                    if (!mi.desc.endsWith(")V")) st.add(r);
                    break;
                }
                case Opcodes.NEW: {
                    TypeInsnNode tn = (TypeInsnNode) n;
                    String c = tn.desc;
                    if (c.equals(FOGGY) || c.equals(PRINCE)) st.add(newObj(c));
                    else if (c.equals("java/lang/Object")) st.add(newObj(c));
                    else if (c.equals("java/util/ArrayList")) st.add(new JList(false));
                    else if (c.equals("java/util/Vector")) st.add(new JList(true));
                    else if (c.equals("java/util/concurrent/ConcurrentHashMap")) st.add(new JMap(16));
                    else if (c.equals("java/lang/StringBuilder")) st.add(new StringBuilder());
                    else throw new RuntimeException("unsupported NEW " + c);
                    break;
                }
                case Opcodes.NEWARRAY: {
                    int atype = ((IntInsnNode) n).operand;
                    int len = (Integer) pop(st);
                    switch (atype) {
                        case 4: st.add(new boolean[len]); break;
                        case 5: st.add(new char[len]); break;
                        case 6: st.add(new float[len]); break;
                        case 7: st.add(new double[len]); break;
                        case 8: st.add(new byte[len]); break;
                        case 9: st.add(new short[len]); break;
                        case 10: st.add(new int[len]); break;
                        case 11: st.add(new long[len]); break;
                        default: throw new RuntimeException("newarray atype " + atype);
                    }
                    break;
                }
                case Opcodes.ANEWARRAY: {
                    String c = ((TypeInsnNode) n).desc;
                    int len = (Integer) pop(st);
                    if (c.equals("java/lang/Object")) st.add(new Object[len]);
                    else st.add(new Object[len]);
                    break;
                }
                case Opcodes.ARRAYLENGTH: {
                    Object a = pop(st);
                    st.add(Array.getLength(a));
                    break;
                }
                case Opcodes.CHECKCAST: break;
                case Opcodes.INSTANCEOF: {
                    Object v = pop(st);
                    TypeInsnNode tn = (TypeInsnNode) n;
                    st.add(instanceOf(v, tn.desc) ? 1 : 0);
                    break;
                }
                case Opcodes.MONITORENTER: case Opcodes.MONITOREXIT: pop(st); break;
                case Opcodes.ATHROW: {
                    throw new JExc(pop(st));
                }
                case Opcodes.JSR: case Opcodes.RET: throw new RuntimeException("jsr/ret unsupported");
                default:
                    throw new RuntimeException("unsupported opcode " + op + " in " + owner + "." + m.name + m.desc + " at " + pc);
            }
            pc++;
        }
        throw new RuntimeException("fell off end of " + owner + "." + m.name + m.desc);
    }

    static Object pop(ArrayList<Object> st) {
        return st.remove(st.size() - 1);
    }

    static void pop2(ArrayList<Object> st) {
        Object a = st.remove(st.size() - 1);
        if (a instanceof Long || a instanceof Double) return;
        st.remove(st.size() - 1);
    }

    static Object[] popArgs(ArrayList<Object> st, String desc) {
        Type[] at = Type.getArgumentTypes(desc);
        Object[] a = new Object[at.length];
        for (int i = at.length - 1; i >= 0; i--) a[i] = st.remove(st.size() - 1);
        return a;
    }

    // -------------------------------------------------------------------- main
    static long evalSeed(long c1, long c2, long c3, Object token) {
        ensureInit(FOGGY);
        Object prom = callStatic(FOGGY, "a", "(JJLjava/lang/Object;)Lzeroday/promise2462;", new Object[]{c1, c2, token});
        Object r = callVirtual(prom, PROMISE, "a", "(J)J", new Object[]{c3});
        return ((Long) r).longValue();
    }

    static Object tokenFor(String cls) {
        return new JClass("zeroday/" + cls);
    }

    public static void main(String[] args) throws Exception {
        zf = new ZipFile(args[0]);
        String mode = args[1];
        if (mode.equals("one")) {
            long c1 = Long.parseLong(args[2]), c2 = Long.parseLong(args[3]), c3 = Long.parseLong(args[4]);
            Object tok = args.length > 5 && !args[5].equals("null") ? tokenFor(args[5]) : null;
            long t0 = System.currentTimeMillis();
            long v = evalSeed(c1, c2, c3, tok);
            System.out.println("seed=" + v + " time=" + (System.currentTimeMillis() - t0) + "ms steps=" + steps + " calls=" + calls);
        } else if (mode.equals("state")) {
            long c1 = Long.parseLong(args[2]), c2 = Long.parseLong(args[3]), c3 = Long.parseLong(args[4]);
            long v = evalSeed(c1, c2, c3, new JClass("tok"));
            System.out.println("seed=" + v);
            dumpState();
        } else if (mode.equals("batch")) {
            Path in = Paths.get(args[2]);
            Path out = Paths.get(args[3]);
            int limit = args.length > 4 ? Integer.parseInt(args[4]) : Integer.MAX_VALUE;
            List<String> lines = Files.readAllLines(in, StandardCharsets.UTF_8);
            List<String> res = new ArrayList<>();
            long t0 = System.currentTimeMillis();
            int n = 0;
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                String[] p = line.split("\t");
                long c1 = Long.parseLong(p[2]), c2 = Long.parseLong(p[3]), c3 = Long.parseLong(p[4]);
                long v = evalSeed(c1, c2, c3, tokenFor(p[0]));
                res.add(p[0] + "\t" + p[1] + "\t" + v);
                n++;
                if (n == 1) System.out.println("first " + p[0] + "=" + v + " at " + (System.currentTimeMillis() - t0) + "ms steps=" + steps);
                if (n >= limit) break;
            }
            Files.write(out, res, StandardCharsets.UTF_8);
            System.out.println("wrote " + res.size() + " rows in " + (System.currentTimeMillis() - t0) + "ms steps=" + steps + " calls=" + calls);
        } else {
            throw new RuntimeException("unknown mode " + mode);
        }
    }

    static void dumpState() {
        Map<String, Object> sf = statics(FOGGY);
        System.out.println("foggy.i=" + sf.get("i") + " h=" + sf.get("h") + " l=" + sf.get("l") + " n=" + sf.get("n"));
        Object f = sf.get("f");
        System.out.println("foggy.f.size=" + (f == null ? -1 : ((JList) f).a.size()));
        System.out.println("foggy.e.len=" + ((int[]) sf.get("e")).length);
        System.out.println("foggy.m.size=" + ((JList) sf.get("m")).a.size());
        System.out.println("princekin.g.len=" + ((int[]) statics(PRINCE).get("g")).length);
    }
}
