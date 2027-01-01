import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/**
 * StringSiteInventory -- read-only static inventory of string-decryption-related sites in
 * the ORIGINAL bytecode of zeroday/*.class from a jar (never executes/loads anything).
 *
 * Usage:
 *   java -cp "<classes>;<asm-9.7.1.jar>;<asm-tree-9.7.1.jar>;<asm-analysis-9.7.1.jar>" \
 *        StringSiteInventory <jar> <outDir> [<srcMainJavaDir>]
 *
 * <srcMainJavaDir> is optional: when given (e.g. src/main/java/zeroday) the tool measures
 * whether the per-class DES string helpers are currently stubbed in the reconstructed source.
 *
 * The tool writes machine-readable TSV/JSON files only; see SUMMARY.md for the schema.
 */
public class StringSiteInventory {

    // ---------------------------------------------------------------- constants/state
    static final String HANDLER_DESC =
        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/invoke/MutableCallSite;Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;";
    static final String CALLSITE_DESC_SUFFIX = "Ljava/lang/invoke/CallSite;";
    static final String STR = "Ljava/lang/String;";

    static final String[] OPNAMES = {
        "nop","aconst_null","iconst_m1","iconst_0","iconst_1","iconst_2","iconst_3","iconst_4","iconst_5",
        "lconst_0","lconst_1","fconst_0","fconst_1","fconst_2","dconst_0","dconst_1","bipush","sipush",
        "ldc","ldc_w","ldc2_w","iload","lload","fload","dload","aload","iload_0","iload_1","iload_2","iload_3",
        "lload_0","lload_1","lload_2","lload_3","fload_0","fload_1","fload_2","fload_3","dload_0","dload_1",
        "dload_2","dload_3","aload_0","aload_1","aload_2","aload_3","iaload","laload","faload","daload","aaload",
        "baload","caload","saload","istore","lstore","fstore","dstore","astore","istore_0","istore_1","istore_2",
        "istore_3","lstore_0","lstore_1","lstore_2","lstore_3","fstore_0","fstore_1","fstore_2","fstore_3",
        "dstore_0","dstore_1","dstore_2","dstore_3","astore_0","astore_1","astore_2","astore_3","iastore",
        "lastore","fastore","dastore","aastore","bastore","castore","sastore","pop","pop2","dup","dup_x1",
        "dup_x2","dup2","dup2_x1","dup2_x2","swap","iadd","ladd","fadd","dadd","isub","lsub","fsub","dsub",
        "imul","lmul","fmul","dmul","idiv","ldiv","fdiv","ddiv","irem","lrem","frem","drem","ineg","lneg",
        "fneg","dneg","ishl","lshl","ishr","lshr","iushr","lushr","iand","land","ior","lor","ixor","lxor",
        "iinc","i2l","i2f","i2d","l2i","l2f","l2d","f2i","f2l","f2d","d2i","d2l","d2f","i2b","i2c","i2s",
        "lcmp","fcmpl","fcmpg","dcmpl","dcmpg","ifeq","ifne","iflt","ifge","ifgt","ifle","if_icmpeq",
        "if_icmpne","if_icmplt","if_icmpge","if_icmpgt","if_icmple","if_acmpeq","if_acmpne","goto","jsr",
        "ret","tableswitch","lookupswitch","ireturn","lreturn","freturn","dreturn","areturn","return",
        "getstatic","putstatic","getfield","putfield","invokevirtual","invokespecial","invokestatic",
        "invokeinterface","invokedynamic","new","newarray","anewarray","arraylength","athrow","checkcast",
        "instanceof","monitorenter","monitorexit","wide","multianewarray","ifnull","ifnonnull","goto_w","jsr_w"
    };

    static BufferedWriter wCallSites, wLdc, wLdcVals, wIndyAll, wBsm, wHelpers, wStringMethods,
                         wClasses, wInline, wFoggySeed, wFoggyCalls, wFoggyUnpaired, wCipher,
                         wStub, wClinitStub, wPcVal;
    static PrintWriter wPcPrint;

    static final Map<String, Long> C = new TreeMap<>();
    static final Map<String, HelperInfo> HELPERS = new LinkedHashMap<>();
    static final Map<String, int[]> GLOBAL_TARGETS = new HashMap<>(); // targetFq -> [sameClassCalls, otherClassCalls]
    static final Map<String, String> HELPER_STUB = new HashMap<>();
    static final Map<String, String> CLINIT_STUB = new HashMap<>();
    static final Set<String> CLINIT_CIPHER = new HashSet<>();
    static final Set<String> JNIC_CIPHER = new HashSet<>();

    static long siteSeq = 0, seedSeq = 0;
    static long pcMismatch = 0, pcChecked = 0;
    static long bsmAttrEntries = 0, bsmDistinct = 0;
    static int bsmMismatchClasses = 0;

    static class HelperInfo {
        String cls, name, desc; int access; int dofinalSites;
    }

    static class SeedExpr {
        String id, cls, methodKey, methodDesc;
        int foggyPc = -1, promisePc = -1;
        Long seed1, seed2, seed3;
        String nextKind = "-";
        String fieldOwner = "-", fieldName = "-", fieldDesc = "-";
        int fieldPc = -1;
        boolean inClinit;
        boolean inJnic;
    }

    // ---------------------------------------------------------------- main
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: StringSiteInventory <jar> <outDir> [<srcMainJavaDir>]");
            System.exit(2);
        }
        Path jar = Paths.get(args[0]);
        Path out = Paths.get(args[1]);
        Path srcDir = args.length > 2 ? Paths.get(args[2]) : null;
        Files.createDirectories(out);

        // ---- open writers and headers
        wCallSites = open(out, "call_sites.tsv",
            "site_id\tfamily\tcategory\tclass\tmethod\tmethod_desc\tpc\topcode\ttarget_owner\ttarget_name\ttarget_desc\tsame_class\tcaller_role\textra\tprev_ops");
        wLdc = open(out, "ldc_strings.tsv",
            "site_id\tclass\tmethod\tmethod_desc\tpc\tcaller_role\tin_decrypt_machinery\tvalue_len\tvalue_sha256\tvalue_head");
        wLdcVals = open(out, "ldc_string_values.tsv", "value_sha256\tvalue_len\toccurrences\tvalue_full_escaped");
        wIndyAll = open(out, "invokedynamic_all.tsv",
            "class\tmethod\tmethod_desc\tpc\tindy_name\tindy_desc\treturn_type\tis_string_return\tbsm_owner\tbsm_name\tbsm_desc\tbsm_arg_count\tbsm_args_summary\thandler\tcaller_role\tfamily");
        wBsm = open(out, "bootstrap_methods.tsv",
            "class\tbsm_owner\tbsm_name\tbsm_desc\tbsm_arg_count\tbsm_args_summary\tsite_count\tstring_site_count\thandler_owner\thandler_name\thandler_desc\thandler_calls_helper\tvariant");
        wHelpers = open(out, "helpers.tsv",
            "class\thelper_name\thelper_desc\taccess\tacc_text\tdofinal_sites\tcipher_refs\tclinit_cipher\tjnic_clinit_cipher\thas_seed_field\tseed_storage\tseed_pcs\tindy_string_sites\thelper_invokestatic_sites\tbsm_factory\tbsm_handler\thandler_calls_helper\tsrc_status");
        wStringMethods = open(out, "string_methods.tsv",
            "class\tname\tdesc\taccess\tacc_text\tis_static\tis_private\tis_des_helper\tis_byte_decoder\tis_bsm_target\tis_bsm_factory\tis_bsm_handler\tdofinal_count\tcipher_ref_count\tcalls_helper_self\tindy_string_sites\tdirect_call_sites\tdirect_same_class\tdirect_other_class\tnotes");
        wClasses = open(out, "classes.tsv",
            "class\tsuper\taccess\tclass_category\thelper_name\thelper_desc\thas_des_helper\thas_clinit_cipher\tclinit_dofinal_sites\thas_jnic_clinit_cipher\tother_cipher_methods\tseed_expressions\tseed_storage\tseed_field\tstring_indy_sites\tnonstring_indy_sites\thelper_invokestatic_sites\thelper_sites_app\tseed_foggy_a_sites\tseed_promise_a_sites\tldc_string_sites\tconcat_sites\tstring_op_sites\texternal_input_sites\tapp_derived_sites\tlib_derived_sites\tunresolved_sites\ttotal_string_source_sites\thelper_src_status\tclinit_src_status\taux_byte_decoder_sites");
        wInline = open(out, "inline_decrypt_blocks.tsv",
            "class\tmethod\tmethod_desc\tkind\thelper_class\tdofinal_sites\tcipher_ref_count\tnew_string_sites\tbyte_decoder_calls\tintern_calls\tputstatic_sites\tputstatic_string_sites");
        wFoggySeed = open(out, "foggy_seed_inits.tsv",
            "seed_id\tclass\tmethod\tmethod_desc\tfoggy_pc\tpromise_pc\tseed1\tseed2\tseed3\tnext_kind\tfield_owner\tfield_name\tfield_desc\tfield_pc\tin_clinit\tin_jnic_clinit\thelper_class");
        wFoggyCalls = open(out, "foggy_calls.tsv",
            "class\tmethod\tmethod_desc\tpc\topcode\ttarget_owner\ttarget_name\ttarget_desc\tfamily\tseed_id\tcaller_role");
        wFoggyUnpaired = open(out, "foggy_unpaired.tsv",
            "class\tmethod\tmethod_desc\tpc\topcode\ttarget_owner\ttarget_name\ttarget_desc\tprev_ops");
        wCipher = open(out, "cipher_methods.tsv",
            "class\tname\tdesc\taccess\tkind\tdofinal_count\tcipher_ref_count\tcipher_refs\tdes_keyspec_count\tsecret_keyfactory_count\tiv_spec_count\tsecret_key_spec_count\tkeygenerator_count");
        wStub = open(out, "stub_status.tsv",
            "class\thelper_name\thelper_desc\thelper_src_status\tclinit_src_status\tindy_string_sites\thelper_invokestatic_sites");
        wClinitStub = open(out, "clinit_stub_status.tsv",
            "class\thas_jnic_clinit_cipher\tclinit_stub_status");
        wPcVal = open(out, "pc_validation.tsv", "class\tmethod\tdesc\tdetail");
        wPcPrint = new PrintWriter(Files.newBufferedWriter(out.resolve("pc_validation.log"), StandardCharsets.UTF_8));

        byte[] jarBytes = Files.readAllBytes(jar);
        String jarSha = sha256Hex(jarBytes);
        C.put("jar.sha256", -1L); // placeholder (string written separately below)
        C.remove("jar.sha256");

        // ================= PASS A: classes, helpers, clinit flags, global call-target counts
        int classCount = 0;
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().startsWith("zeroday/") || !e.getName().endsWith(".class")) continue;
                classCount++;
                byte[] b = zf.getInputStream(e).readAllBytes();
                ClassNode cn = new ClassNode();
                new ClassReader(b).accept(cn, ClassReader.SKIP_FRAMES);
                String helperKey = null;
                for (MethodNode m : cn.methods) {
                    if (m.desc.equals("(IJ)Ljava/lang/String;") && (m.access & Opcodes.ACC_STATIC) != 0 && usesDoFinal(m)) {
                        helperKey = m.name + m.desc;
                        HelperInfo hi = new HelperInfo();
                        hi.cls = cn.name; hi.name = m.name; hi.desc = m.desc; hi.access = m.access;
                        hi.dofinalSites = countDofinal(m);
                        HELPERS.put(cn.name, hi);
                    }
                }
                for (MethodNode m : cn.methods) {
                    if (m.instructions == null) continue;
                    boolean clinitCipher = false, jnicCipher = false;
                    if (m.name.equals("<clinit>") && usesDoFinal(m)) clinitCipher = true;
                    if (m.name.equals("$jnicClinit") && usesDoFinal(m)) jnicCipher = true;
                    if (clinitCipher) CLINIT_CIPHER.add(cn.name);
                    if (jnicCipher) JNIC_CIPHER.add(cn.name);
                    for (AbstractInsnNode insn : m.instructions) {
                        if (insn instanceof MethodInsnNode mi) {
                            String tk = mi.owner + "." + mi.name + mi.desc;
                            int[] a = GLOBAL_TARGETS.computeIfAbsent(tk, k -> new int[2]);
                            if (mi.owner.equals(cn.name)) a[0]++; else a[1]++;
                        }
                    }
                }
            }
        }
        C.put("classes.total", (long) classCount);

        // ================= STUB PASS (optional, cheap)
        if (srcDir != null) stubPass(srcDir);

        // ================= PASS B: detailed extraction
        int processed = 0;
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.getName().startsWith("zeroday/") || !e.getName().endsWith(".class")) continue;
                byte[] b = zf.getInputStream(e).readAllBytes();
                ClassNode cn = new ClassNode();
                new ClassReader(b).accept(cn, ClassReader.SKIP_FRAMES);
                processClass(cn, b, out);
                processed++;
            }
        }
        C.put("classes.processed", (long) processed);

        // ================= flush/close
        List<BufferedWriter> all = Arrays.asList(wCallSites, wLdc, wLdcVals, wIndyAll, wBsm, wHelpers,
            wStringMethods, wClasses, wInline, wFoggySeed, wFoggyCalls, wFoggyUnpaired, wCipher, wStub,
            wClinitStub, wPcVal);
        for (BufferedWriter w : all) w.close();
        wPcPrint.close();

        // ldc distinct values
        writeLdcValues(out);
        writeCounts(out, jar, jarSha, srcDir != null);
        System.out.println("DONE classes=" + processed + " sites=" + siteSeq + " seeds=" + seedSeq
            + " pcMismatch=" + pcMismatch + " bsmAttr=" + bsmAttrEntries + " bsmDistinct=" + bsmDistinct);
    }

    // ---------------------------------------------------------------- stub pass
    static void stubPass(Path srcDir) throws Exception {
        Map<String,Integer> helperStatus = new TreeMap<>();
        Map<String,Integer> clinitStatus = new TreeMap<>();
        Map<String,Long> indyByHelperStatus = new TreeMap<>();
        Map<String,Long> helperSitesByStatus = new TreeMap<>();
        // indy counts per class for helper classes: recompute quickly by scanning jar? We have GLOBAL_TARGETS only for calls.
        // Instead: per-class helper stub status + later pass B uses HELPER_STUB map and accumulates indy site counts from records.
        for (HelperInfo hi : HELPERS.values()) {
            String simple = hi.cls.substring("zeroday/".length());
            Path f = srcDir.resolve(simple + ".java");
            String status = helperSrcStatus(f, hi.name);
            HELPER_STUB.put(hi.cls, status);
            helperStatus.merge(status, 1, Integer::sum);
            C.merge("stub.helper_status." + status, 1L, Long::sum);
        }
        for (String cls : CLINIT_CIPHER) {
            String simple = cls.substring("zeroday/".length());
            Path f = srcDir.resolve(simple + ".java");
            String status = clinitSrcStatus(f);
            CLINIT_STUB.put(cls, status);
            clinitStatus.merge(status, 1, Integer::sum);
            C.merge("stub.clinit_status." + status, 1L, Long::sum);
        }
        // per-class indy string site counts + helper invokestatic counts for stub_status.tsv are written in pass B.
        C.put("stub.helper_classes_with_src", (long) HELPER_STUB.size());
        // count decompile-failed files overall in src dir
        long failedFiles = 0, javaFiles = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(srcDir, "*.java")) {
            for (Path p : ds) {
                javaFiles++;
                String s = Files.readString(p, StandardCharsets.UTF_8);
                if (s.contains("Couldn't be decompiled")) failedFiles++;
            }
        }
        C.put("stub.src_java_files", javaFiles);
        C.put("stub.src_decompile_failed_files", failedFiles);
    }

    static String helperSrcStatus(Path f, String helperName) throws IOException {
        if (!Files.exists(f)) return "src_missing";
        String s = Files.readString(f, StandardCharsets.UTF_8);
        if (s.contains("Couldn't be decompiled")) return "decompile_failed";
        Pattern pat = Pattern.compile("(?:java\\.lang\\.)?String\\s+" + Pattern.quote(helperName)
            + "\\s*\\(\\s*int\\s+\\w+\\s*,\\s*long\\s+\\w+\\s*\\)\\s*\\{");
        Matcher mm = pat.matcher(s);
        int start = -1;
        while (mm.find()) start = mm.start();
        if (start < 0) return "no_decl_match";
        int brace = s.indexOf('{', start);
        int d = 0, j = brace;
        for (; j < s.length(); j++) {
            char c = s.charAt(j);
            if (c == '{') d++;
            else if (c == '}') { d--; if (d == 0) break; }
        }
        if (j >= s.length()) return "unterminated_body";
        String flat = s.substring(brace + 1, j).replaceAll("\\s+", " ").trim();
        if (flat.contains("D01 stub")) return "stub_d01";
        if (flat.startsWith("throw new RuntimeException(\"stub\")")) return "stub_generic";
        if (flat.isEmpty() || flat.equals("return null;")) return "stub_empty";
        return "intact";
    }

    static String clinitSrcStatus(Path f) throws IOException {
        if (!Files.exists(f)) return "src_missing";
        String s = Files.readString(f, StandardCharsets.UTF_8);
        if (s.contains("Couldn't be decompiled")) return "decompile_failed";
        Pattern pat = Pattern.compile("static\\s+(?:void|boolean)\\s+\\$vfClinit\\$\\s*\\(\\s*\\)\\s*\\{");
        Matcher mm = pat.matcher(s);
        if (mm.find()) {
            int brace = s.indexOf('{', mm.start());
            int d = 0, j = brace;
            for (; j < s.length(); j++) {
                char c = s.charAt(j);
                if (c == '{') d++;
                else if (c == '}') { d--; if (d == 0) break; }
            }
            String flat = s.substring(brace + 1, Math.min(j, s.length())).replaceAll("\\s+", " ").trim();
            if (flat.contains("D01 stub")) return "stub_d01";
            if (flat.isEmpty() || flat.equals("return;")) return "empty";
            return "intact";
        }
        Pattern sp = Pattern.compile("static\\s*\\{");
        Matcher sm = sp.matcher(s);
        if (sm.find()) {
            int brace = s.indexOf('{', sm.start());
            int d = 0, j = brace;
            for (; j < s.length(); j++) {
                char c = s.charAt(j);
                if (c == '{') d++;
                else if (c == '}') { d--; if (d == 0) break; }
            }
            String flat = s.substring(brace + 1, Math.min(j, s.length())).replaceAll("\\s+", " ").trim();
            if (flat.contains("D01 stub")) return "stub_d01";
            return "intact";
        }
        return "no_clinit_in_src";
    }

    // ---------------------------------------------------------------- per-class processing
    static void processClass(ClassNode cn, byte[] bytes, Path out) throws Exception {
        String cls = cn.name;
        String simple = cls.substring("zeroday/".length());
        int nM = cn.methods.size();
        List<MethodNode> ms = cn.methods;
        List<List<AbstractInsnNode>> realLists = new ArrayList<>(nM);
        int[][] pcs = new int[nM][];
        List<byte[]> codes = CodeBytes.parse(bytes);
        if (codes.size() != nM) {
            C.merge("pc.code_list_size_mismatch_classes", 1L, Long::sum);
        }
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            List<AbstractInsnNode> real = realInsns(m);
            realLists.add(real);
            byte[] code = mi < codes.size() ? codes.get(mi) : null;
            if (code == null) {
                if (!real.isEmpty()) {
                    pcMismatch++;
                    wPcVal.write(esc(cls) + "\t" + esc(m.name) + "\t" + esc(m.desc) + "\tno_code_but_insns=" + real.size() + "\n");
                }
                pcs[mi] = new int[real.size()];
            } else {
                pcs[mi] = assignPcs(real, code, cls, m);
            }
        }

        // helper key
        String helperKey = null;
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            if ((m.access & Opcodes.ACC_STATIC) != 0 && m.desc.equals("(IJ)Ljava/lang/String;") && usesDoFinal(m)) {
                helperKey = m.name + m.desc;
            }
        }

        // factory -> handler mapping (scan for LDC MethodHandle to a handler)
        Map<String, String> factoryToHandler = new LinkedHashMap<>();
        Set<String> handlerKeys = new LinkedHashSet<>();
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            if (m.instructions == null) continue;
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Handle h) {
                    if (HANDLER_DESC.equals(h.getDesc()) && h.getOwner().equals(cls)) {
                        String fk = m.name + m.desc;
                        String hk = h.getName() + h.getDesc();
                        factoryToHandler.put(fk, hk);
                        handlerKeys.add(hk);
                    }
                }
            }
        }
        // bsm targets actually referenced by indy instructions
        Set<String> bsmTargetKeys = new HashSet<>();
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            if (m.instructions == null) continue;
            for (AbstractInsnNode insn : m.instructions) {
                if (insn instanceof InvokeDynamicInsnNode id && id.bsm.getOwner().equals(cls)) {
                    bsmTargetKeys.add(id.bsm.getName() + id.bsm.getDesc());
                }
            }
        }

        String[] role = new String[nM];
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            String key = m.name + m.desc;
            if (m.name.equals("<clinit>")) role[mi] = "clinit";
            else if (m.name.equals("$jnicClinit")) role[mi] = "jnic_clinit";
            else if (m.name.equals("<init>")) role[mi] = "init";
            else if (key.equals(helperKey)) role[mi] = "helper_method";
            else if (handlerKeys.contains(key)) role[mi] = "bsm_handler";
            else if (factoryToHandler.containsKey(key)) role[mi] = "bsm_factory";
            else role[mi] = "app";
        }

        // per-method counters
        int[] dofinalCount = new int[nM];
        int[] cipherRefCount = new int[nM];
        int[] indyStringCount = new int[nM];
        int[] indyAllCount = new int[nM];
        int[] newStringCount = new int[nM];
        int[] byteDecoderCallCount = new int[nM];
        int[] internCount = new int[nM];
        int[] putstaticCount = new int[nM];
        int[] putstaticStringCount = new int[nM];
        int[] ldCStringCount = new int[nM];
        int[] concatCount = new int[nM];
        int[] stringOpCount = new int[nM];
        int[] extInputCount = new int[nM];
        int[] appDerivedCount = new int[nM];
        int[] libDerivedCount = new int[nM];
        int[] unresolvedCount = new int[nM];
        int[] callsHelperCount = new int[nM];
        int[] deskeyspecCount = new int[nM];
        int[] secretKeyFactoryCount = new int[nM];
        int[] ivSpecCount = new int[nM];
        int[] secretKeySpecCount = new int[nM];
        int[] keyGenCount = new int[nM];

        // seed expressions
        List<SeedExpr> seeds = new ArrayList<>();
        Map<AbstractInsnNode, SeedExpr> seedAt = new HashMap<>();
        List<Object[]> unpaired = new ArrayList<>(); // {mi, ri, insn}
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            List<AbstractInsnNode> real = realLists.get(mi);
            for (int ri = 0; ri < real.size(); ri++) {
                AbstractInsnNode insn = real.get(ri);
                if (!(insn instanceof MethodInsnNode mi2)) continue;
                if (!(mi2.owner.equals("zeroday/foggy1107") && mi2.desc.equals("(JJLjava/lang/Object;)Lzeroday/promise2462;"))) continue;
                int k = -1;
                for (int j = ri + 1; j < Math.min(real.size(), ri + 9); j++) {
                    AbstractInsnNode x = real.get(j);
                    if (x instanceof MethodInsnNode mj && mj.owner.equals("zeroday/promise2462") && mj.name.equals("a") && mj.desc.equals("(J)J")) { k = j; break; }
                }
                if (k < 0) continue;
                SeedExpr se = new SeedExpr();
                se.id = "SEED" + (++seedSeq);
                se.cls = cls;
                se.methodKey = m.name + m.desc;
                se.methodDesc = m.desc;
                se.foggyPc = pcs[mi][ri];
                se.promisePc = pcs[mi][k];
                List<Long> l2 = recentLongs(real, ri, 9, 2);
                if (l2.size() == 2) { se.seed1 = l2.get(0); se.seed2 = l2.get(1); }
                List<Long> l3 = recentLongs(real, k, 6, 1);
                if (l3.size() == 1) se.seed3 = l3.get(0);
                AbstractInsnNode next = k + 1 < real.size() ? real.get(k + 1) : null;
                if (next instanceof FieldInsnNode fi && fi.getOpcode() == Opcodes.PUTSTATIC) {
                    se.nextKind = "putstatic_field";
                    se.fieldOwner = fi.owner; se.fieldName = fi.name; se.fieldDesc = fi.desc;
                    se.fieldPc = pcs[mi][k + 1];
                } else if (next instanceof LdcInsnNode) {
                    se.nextKind = "stack_ldc";
                } else if (next instanceof TypeInsnNode) {
                    se.nextKind = "stack_new";
                } else if (next == null) {
                    se.nextKind = "end";
                } else {
                    se.nextKind = "other";
                }
                se.inClinit = m.name.equals("<clinit>");
                se.inJnic = m.name.equals("$jnicClinit");
                seeds.add(se);
                seedAt.put(insn, se);
                seedAt.put(real.get(k), se);
            }
        }
        // unpaired promise2462.a(J)J
        for (int mi = 0; mi < nM; mi++) {
            List<AbstractInsnNode> real = realLists.get(mi);
            for (int ri = 0; ri < real.size(); ri++) {
                AbstractInsnNode insn = real.get(ri);
                if (insn instanceof MethodInsnNode mi2 && mi2.owner.equals("zeroday/promise2462") && mi2.name.equals("a") && mi2.desc.equals("(J)J") && !seedAt.containsKey(insn)) {
                    unpaired.add(new Object[]{mi, ri, insn});
                }
            }
        }

        boolean hasClinitCipher = CLINIT_CIPHER.contains(cls);
        boolean hasJnicCipher = JNIC_CIPHER.contains(cls);
        String helperAcc = "-";
        for (int mi = 0; mi < nM; mi++) if (role[mi].equals("helper_method")) helperAcc = esc(ms.get(mi).access + "");
        // bsm aggregates
        Map<String, long[]> bsmAgg = new LinkedHashMap<>(); // key -> [siteCount, stringSiteCount, argCount]
        Map<String, Handle> bsmHandle = new LinkedHashMap<>();
        Map<String, String> bsmArgsText = new LinkedHashMap<>();
        int otherCipherMethods = 0;

        // seed info for class row
        String seedStorage = "-", seedField = "-";
        int seedCount = seeds.size();
        if (!seeds.isEmpty()) {
            SeedExpr s0 = seeds.get(0);
            seedStorage = s0.nextKind;
            if (!s0.fieldName.equals("-")) seedField = s0.fieldOwner + "." + s0.fieldName + ":" + s0.fieldDesc;
        }
        int indyStringClass = 0, indyNonStringClass = 0, helperCallClass = 0, helperCallApp = 0;
        int seedFoggyClass = 0, seedPromiseClass = 0;
        int ldcClass = 0, concatClass = 0, stringOpClass = 0, extClass = 0, appDerivedClass = 0, libDerivedClass = 0, unresolvedClass = 0, auxDecoderClass = 0;
        long totalStringSourceClass = 0;

        // per-class list of helper call rows and seed rows count
        // ---- loop over methods: scan and emit
        for (int mi = 0; mi < nM; mi++) {
            MethodNode m = ms.get(mi);
            List<AbstractInsnNode> real = realLists.get(mi);
            int[] pcarr = pcs[mi];
            String r = role[mi];
            boolean inMachinery = r.equals("helper_method") || r.equals("bsm_handler") || r.equals("bsm_factory")
                || dofinalCount[mi] > 0 || (m.name.equals("<clinit>") && hasClinitCipher) || (m.name.equals("$jnicClinit") && hasJnicCipher);
            // pre-pass: compute per-method counters used later
            for (int ri = 0; ri < real.size(); ri++) {
                AbstractInsnNode insn = real.get(ri);
                if (insn instanceof MethodInsnNode mi2) {
                    if (mi2.owner.equals("javax/crypto/Cipher")) {
                        cipherRefCount[mi]++;
                        if (mi2.name.equals("doFinal")) dofinalCount[mi]++;
                    } else if (mi2.owner.startsWith("javax/crypto/") || mi2.owner.equals("java/security/Key")) {
                        cipherRefCount[mi]++;
                    }
                    if (mi2.owner.equals("javax/crypto/spec/DESKeySpec")) deskeyspecCount[mi]++;
                    if (mi2.owner.equals("javax/crypto/SecretKeyFactory")) secretKeyFactoryCount[mi]++;
                    if (mi2.owner.equals("javax/crypto/spec/IvParameterSpec")) ivSpecCount[mi]++;
                    if (mi2.owner.equals("javax/crypto/spec/SecretKeySpec")) secretKeySpecCount[mi]++;
                    if (mi2.owner.equals("javax/crypto/KeyGenerator")) keyGenCount[mi]++;
                    if (helperKey != null && mi2.owner.equals(cls) && (mi2.name + mi2.desc).equals(helperKey)) callsHelperCount[mi]++;
                    if (mi2.desc.equals("([B)Ljava/lang/String;") && mi2.owner.equals(cls)) byteDecoderCallCount[mi]++;
                    if (mi2.owner.equals("java/lang/String") && mi2.name.equals("intern")) internCount[mi]++;
                } else if (insn instanceof InvokeDynamicInsnNode id) {
                    indyAllCount[mi]++;
                    inline: {
                        int p = id.desc.indexOf(')');
                        String ret = p >= 0 ? id.desc.substring(p + 1) : "";
                        if (ret.equals(STR)) indyStringCount[mi]++;
                    }
                } else if (insn instanceof TypeInsnNode ti) {
                    if (ti.getOpcode() == Opcodes.NEW && ti.desc.equals("java/lang/String")) newStringCount[mi]++;
                } else if (insn instanceof FieldInsnNode fi) {
                    if (fi.getOpcode() == Opcodes.PUTSTATIC) {
                        putstaticCount[mi]++;
                        if (fi.desc.equals(STR)) putstaticStringCount[mi]++;
                    }
                }
            }
            // ---- second pass over instructions: emit rows
            for (int ri = 0; ri < real.size(); ri++) {
                AbstractInsnNode insn = real.get(ri);
                int pc = pcarr[ri];
                String prev = prevOps(real, ri, 5);

                if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String sv) {
                    ldCStringCount[mi]++;
                    ldcClass++;
                    String sha = sha256Hex(sv.getBytes(StandardCharsets.UTF_8));
                    String head = esc(truncate(sv, 120));
                    String sid = "S" + (++siteSeq);
                    String extra = "len=" + sv.length() + ";sha256=" + sha + ";head=" + head + ";in_machinery=" + inMachinery;
                    writeRow(wCallSites, sid, "d_ldc_string", "d_ldc_string", cls, m.name, m.desc, "" + pc, "LDC",
                        "-", "-", "-", "na", r, extra, prev);
                    writeRow(wLdc, sid, cls, m.name, m.desc, "" + pc, r, "" + inMachinery, "" + sv.length(), sha, head);
                    LDC_VALUES.merge(sha, new long[]{sv.length(), 1}, (a, b) -> { a[1]++; return a; });
                    if (!LDC_FULL.containsKey(sha)) LDC_FULL.put(sha, sv);
                    LD_CNT.merge("ldc", 1L, Long::sum);
                    totalStringSourceClass++;
                } else if (insn instanceof InvokeDynamicInsnNode id) {
                    int p = id.desc.indexOf(')');
                    String ret = p >= 0 ? id.desc.substring(p + 1) : "";
                    boolean isStr = ret.equals(STR);
                    String h = bsmKey(id);
                    long[] ag = bsmAgg.computeIfAbsent(h, k -> new long[3]);
                    ag[0]++;
                    if (isStr) ag[1]++;
                    bsmHandle.putIfAbsent(h, id.bsm);
                    bsmArgsText.putIfAbsent(h, bsmArgsSummary(id.bsmArgs));
                    bsmAgg.get(h)[2] = id.bsmArgs.length;
                    String handler = "-";
                    if (id.bsm.getOwner().equals(cls)) {
                        String hk = factoryToHandler.get(id.bsm.getName() + id.bsm.getDesc());
                        if (hk != null) {
                            int pk = hk.indexOf('(');
                            handler = cls + "." + hk.substring(0, pk) + hk.substring(pk);
                        }
                    }
                    String family = isStr ? "c_indy_string" : "x_indy_nonstring";
                    writeRow(wIndyAll, cls, m.name, m.desc, "" + pc, id.name, id.desc, ret, "" + isStr,
                        id.bsm.getOwner(), id.bsm.getName(), id.bsm.getDesc(), "" + id.bsmArgs.length,
                        bsmArgsSummary(id.bsmArgs), handler, r, family);
                    if (isStr) {
                        indyStringClass++;
                        String sid = "S" + (++siteSeq);
                        String extra = "indy_name=" + esc(id.name) + ";indy_desc=" + esc(id.desc)
                            + ";handler=" + esc(handler) + ";argc=" + id.bsmArgs.length
                            + ";bsm_args=" + esc(truncate(bsmArgsSummary(id.bsmArgs), 160))
                            + ";bsm_sites=" + ag[0];
                        writeRow(wCallSites, sid, "c_indy_string", "c_indy_string_decrypt", cls, m.name, m.desc, "" + pc,
                            "INVOKEDYNAMIC", id.bsm.getOwner(), id.bsm.getName(), id.bsm.getDesc(), "true", r, extra, prev);
                        totalStringSourceClass++;
                    } else {
                        indyNonStringClass++;
                    }
                    INDY_CNT.merge(isStr ? "string" : "nonstring", 1L, Long::sum);
                    INDY_CNT.merge("role." + r + (isStr ? ".string" : ".nonstring"), 1L, Long::sum);
                } else if (insn instanceof MethodInsnNode mi2) {
                    String ret = returnDesc(mi2.desc);
                    boolean isHelperTarget = helperKey != null && mi2.owner.equals(cls) && (mi2.name + mi2.desc).equals(helperKey);

                    // foggy / promise call bookkeeping (all of them)
                    if (mi2.owner.equals("zeroday/foggy1107") || mi2.owner.equals("zeroday/promise2462")) {
                        SeedExpr se = seedAt.get(insn);
                        if (mi2.owner.equals("zeroday/foggy1107") && mi2.desc.equals("(JJLjava/lang/Object;)Lzeroday/promise2462;")) seedFoggyClass++;
                        if (mi2.owner.equals("zeroday/promise2462") && mi2.name.equals("a") && mi2.desc.equals("(J)J")) seedPromiseClass++;
                        String fam;
                        if (se != null) fam = mi2.owner.equals("zeroday/foggy1107") ? "seed_foggy_a" : "seed_promise_a";
                        else if (mi2.owner.equals("zeroday/promise2462") && mi2.name.equals("a") && mi2.desc.equals("(J)J")) fam = "unpaired_promise_a";
                        else if (mi2.owner.equals("zeroday/foggy1107")) fam = "other_foggy";
                        else fam = "other_promise";
                        writeRow(wFoggyCalls, cls, m.name, m.desc, "" + pc, opName(mi2.getOpcode()),
                            mi2.owner, mi2.name, mi2.desc, fam, se == null ? "-" : se.id, r);
                        FOGGY_CNT.merge(fam, 1L, Long::sum);
                    }

                    if (isHelperTarget) {
                        helperCallClass++;
                        if (r.equals("bsm_handler")) { /* expected */ } else { helperCallApp++; }
                        callsHelperCount[mi] = Math.max(callsHelperCount[mi], 1);
                        String sid = "S" + (++siteSeq);
                        String extra = "helper=" + esc(cls + "." + helperKey) + ";from_bootstrap_handler=" + r.equals("bsm_handler")
                            + ";helper_src_status=" + esc(HELPER_STUB.getOrDefault(cls, "not_measured"));
                        writeRow(wCallSites, sid, "a_helper_invokestatic", "a_helper_invokestatic", cls, m.name, m.desc, "" + pc,
                            opName(mi2.getOpcode()), mi2.owner, mi2.name, mi2.desc, "true", r, extra, prev);
                        totalStringSourceClass++;
                        HELPER_SITE_CNT.merge("total", 1L, Long::sum);
                        HELPER_SITE_CNT.merge("role." + r, 1L, Long::sum);
                        if (r.equals("bsm_handler")) HELPER_SITE_CNT.merge("from_bootstrap_handler", 1L, Long::sum);
                    } else if (seedAt.containsKey(insn)) {
                        SeedExpr se = seedAt.get(insn);
                        boolean isFoggy = mi2.owner.equals("zeroday/foggy1107");
                        String sid = "S" + (++siteSeq);
                        String extra = "pair=" + se.id + ";seed1=" + se.seed1 + ";seed2=" + se.seed2 + ";seed3=" + se.seed3
                            + ";next=" + se.nextKind + ";field=" + (se.fieldName.equals("-") ? "-" : se.fieldOwner + "." + se.fieldName + ":" + se.fieldDesc)
                            + ";helper_class=" + (helperKey != null);
                        writeRow(wCallSites, sid, isFoggy ? "b_seed_foggy_a" : "b_seed_promise_a",
                            isFoggy ? "b_seed_pair_foggy_a" : "b_seed_pair_promise_a",
                            cls, m.name, m.desc, "" + pc, opName(mi2.getOpcode()), mi2.owner, mi2.name, mi2.desc,
                            mi2.owner.equals(cls) ? "true" : "false", r, extra, prev);
                        // seed rows emitted once from seeds list after loop (below)
                    } else if (mi2.owner.equals("zeroday/promise2462") && mi2.name.equals("a") && mi2.desc.equals("(J)J")) {
                        // unpaired
                        unresolvedClass++;
                        String sid = "S" + (++siteSeq);
                        writeRow(wCallSites, sid, "e_unresolved", "e_unresolved_promise_a_unpaired", cls, m.name, m.desc, "" + pc,
                            opName(mi2.getOpcode()), mi2.owner, mi2.name, mi2.desc, mi2.owner.equals(cls) ? "true" : "false", r,
                            "note=promise2462.a(J)J not paired with foggy1107.a(JJ,Object) within window", prev);
                    } else if (ret.equals(STR)) {
                        String owner = mi2.owner, name = mi2.name;
                        String fam, cat;
                        String tk = owner + "." + name;
                        if (owner.equals("java/lang/StringBuilder") && name.equals("toString")) { fam = "d_concat"; cat = "d_stringbuilder_tostring"; }
                        else if (owner.equals("java/lang/StringBuffer") && name.equals("toString")) { fam = "d_concat"; cat = "d_stringbuffer_tostring"; }
                        else if (owner.equals("java/lang/String") && name.equals("format")) { fam = "d_concat"; cat = "d_string_format"; }
                        else if (owner.equals("java/lang/String") && name.equals("valueOf")) { fam = "d_concat"; cat = "d_string_valueof"; }
                        else if (owner.equals("java/lang/String") && name.equals("concat")) { fam = "d_concat"; cat = "d_string_concat"; }
                        else if (EXTERNAL_INPUT.contains(tk)) { fam = "d_external_input"; cat = "d_external_input"; }
                        else if (mi2.desc.equals("([B)Ljava/lang/String;") && owner.startsWith("zeroday/") && !r.equals("app")) { fam = "a_aux_byte_decoder"; cat = "a_aux_byte_decoder_call"; }
                        else if (owner.equals("java/lang/String")) { fam = "d_string_op"; cat = "d_string_op"; }
                        else if (owner.startsWith("zeroday/")) { fam = "d_app_derived"; cat = "d_app_derived_call"; }
                        else { fam = "d_lib_derived"; cat = "d_lib_derived_call"; }
                        String sid = "S" + (++siteSeq);
                        String extra = "return=" + esc(ret) + ";target=" + esc(tk);
                        writeRow(wCallSites, sid, fam, cat, cls, m.name, m.desc, "" + pc,
                            opName(mi2.getOpcode()), owner, name, mi2.desc,
                            owner.equals(cls) ? "true" : "false", r, extra, prev);
                        totalStringSourceClass++;
                        switch (fam) {
                            case "d_concat": concatClass++; break;
                            case "d_string_op": stringOpClass++; break;
                            case "d_external_input": extClass++; break;
                            case "d_app_derived": appDerivedClass++; break;
                            case "d_lib_derived": libDerivedClass++; break;
                            case "a_aux_byte_decoder": auxDecoderClass++; break;
                            default: break;
                        }
                        CALLFAM.merge(fam, 1L, Long::sum);
                    }
                    // Extra method-level counters for crypto/strings
                    if (mi2.owner.equals("zeroday/foggy1107")) { /* counted above */ }
                }
            }

            // string_methods row (for every method returning java.lang.String)
            if (m.desc.endsWith("Ljava/lang/String;")) {
                String key = m.name + m.desc;
                int[] tg = GLOBAL_TARGETS.getOrDefault(cls + "." + key, new int[]{0, 0});
                boolean isByteDecoder = (m.access & Opcodes.ACC_STATIC) != 0 && m.desc.equals("([B)Ljava/lang/String;");
                boolean isBsmTarget = bsmTargetKeys.contains(key);
                boolean isFactory = factoryToHandler.containsKey(key);
                boolean isHandler = handlerKeys.contains(key);
                boolean isHelper = key.equals(helperKey);
                String notes = "";
                if (isHelper) notes = "des_helper";
                else if (isByteDecoder) notes = "byte_decoder";
                else if (isFactory) notes = "bsm_factory";
                else if (isHandler) notes = "bsm_handler";
                else if (m.desc.equals("(IJ)Ljava/lang/String;") && (m.access & Opcodes.ACC_STATIC) != 0) notes = "noncipher_IJ_wrapper";
                writeRow(wStringMethods, cls, m.name, m.desc, "" + m.access, accText(m.access), "" + ((m.access & Opcodes.ACC_STATIC) != 0),
                    "" + ((m.access & Opcodes.ACC_PRIVATE) != 0), "" + isHelper, "" + isByteDecoder, "" + isBsmTarget, "" + isFactory,
                    "" + isHandler, "" + dofinalCount[mi], "" + cipherRefCount[mi], "" + (callsHelperCount[mi] > 0),
                    "" + indyStringCount[mi], "" + (tg[0] + tg[1]), "" + tg[0], "" + tg[1], esc(notes));
                SM_CNT.merge("total", 1L, Long::sum);
                if (isHelper) SM_CNT.merge("des_helpers", 1L, Long::sum);
                if (isByteDecoder) SM_CNT.merge("byte_decoders", 1L, Long::sum);
                if (isBsmTarget) SM_CNT.merge("bsm_targets", 1L, Long::sum);
                if (isFactory) SM_CNT.merge("bsm_factories", 1L, Long::sum);
                if (isHandler) SM_CNT.merge("bsm_handlers", 1L, Long::sum);
            }

            // inline decrypt block row
            if (dofinalCount[mi] > 0 && !(helperKey != null && (m.name + m.desc).equals(helperKey))) {
                String kind = m.name.equals("<clinit>") ? "clinit" : m.name.equals("$jnicClinit") ? "jnic_clinit" : "aux_dofinal";
                writeRow(wInline, cls, m.name, m.desc, kind, "" + (helperKey != null), "" + dofinalCount[mi], "" + cipherRefCount[mi],
                    "" + newStringCount[mi], "" + byteDecoderCallCount[mi], "" + internCount[mi],
                    "" + putstaticCount[mi], "" + putstaticStringCount[mi]);
                INLINE_CNT.merge("blocks", 1L, Long::sum);
                INLINE_CNT.merge("blocks." + kind, 1L, Long::sum);
                INLINE_CNT.merge("dofinal_sites." + kind, (long) dofinalCount[mi], Long::sum);
            }

            // cipher_methods row for any method with javax/crypto refs
            if (cipherRefCount[mi] > 0 || deskeyspecCount[mi] > 0) {
                String kind;
                if (helperKey != null && (m.name + m.desc).equals(helperKey)) kind = "des_string_helper";
                else if (m.name.equals("<clinit>") && dofinalCount[mi] > 0) kind = "clinit_decrypt_block";
                else if (m.name.equals("$jnicClinit") && dofinalCount[mi] > 0) kind = "jnic_clinit_decrypt_block";
                else if (dofinalCount[mi] > 0) kind = "aux_dofinal";
                else kind = "cipher_other";
                StringBuilder refs = new StringBuilder();
                Map<String,Integer> rf = new TreeMap<>();
                if (m.instructions != null) for (AbstractInsnNode x : m.instructions) {
                    if (x instanceof MethodInsnNode mx && (mx.owner.startsWith("javax/crypto/") || mx.owner.equals("java/security/Key"))) {
                        rf.merge(mx.owner + "." + mx.name, 1, Integer::sum);
                    }
                }
                for (var en : rf.entrySet()) { if (refs.length() > 0) refs.append(";"); refs.append(en.getKey()).append("=").append(en.getValue()); }
                writeRow(wCipher, cls, m.name, m.desc, "" + m.access, kind, "" + dofinalCount[mi], "" + cipherRefCount[mi],
                    esc(refs.toString()), "" + deskeyspecCount[mi], "" + secretKeyFactoryCount[mi], "" + ivSpecCount[mi],
                    "" + secretKeySpecCount[mi], "" + keyGenCount[mi]);
                CIPHER_CNT.merge("methods", 1L, Long::sum);
                CIPHER_CNT.merge("kinds." + kind, 1L, Long::sum);
            }
        }

        // ---- seed rows
        for (SeedExpr se : seeds) {
            writeRow(wFoggySeed, se.id, cls, se.methodKey.replaceAll("\\(.*$", ""), se.methodDesc,
                "" + se.foggyPc, "" + se.promisePc, "" + se.seed1, "" + se.seed2, "" + se.seed3, se.nextKind,
                se.fieldOwner, se.fieldName, se.fieldDesc, "" + se.fieldPc, "" + se.inClinit, "" + se.inJnic,
                "" + (helperKey != null));
            SEED_CNT.merge("expressions", 1L, Long::sum);
            SEED_CNT.merge("next." + se.nextKind, 1L, Long::sum);
            SEED_CNT.merge("in." + (se.inClinit ? "clinit" : se.inJnic ? "jnic_clinit" : "other"), 1L, Long::sum);
            if (!se.fieldName.equals("-")) {
                SEED_CNT.merge("putstatic_fields", 1L, Long::sum);
                SEED_CNT.merge("putstatic_field_desc." + se.fieldDesc, 1L, Long::sum);
                SEED_NAME_CNT.merge(se.fieldName, 1L, Long::sum);
            }
            if (se.seed1 != null && se.seed2 != null) SEED_CNT.merge("two_seed_args_resolved", 1L, Long::sum);
            if (se.seed3 != null) SEED_CNT.merge("seed3_resolved", 1L, Long::sum);
            if (se.inClinit || se.inJnic) SEED_CNT.merge("in_clinit_or_jnic", 1L, Long::sum);
            if (se.inClinit) SEED_CNT.merge("in_clinit", 1L, Long::sum);
            if (se.inJnic) SEED_CNT.merge("in_jnic_clinit", 1L, Long::sum);
        }
        // unpaired rows
        for (Object[] u : unpaired) {
            int mi = (Integer) u[0], ri = (Integer) u[1];
            MethodInsnNode insn = (MethodInsnNode) u[2];
            writeRow(wFoggyUnpaired, cls, ms.get(mi).name, ms.get(mi).desc, "" + pcs[mi][ri], opName(insn.getOpcode()),
                insn.owner, insn.name, insn.desc, prevOps(realLists.get(mi), ri, 8));
            SEED_CNT.merge("unpaired_promise_a", 1L, Long::sum);
        }

        // ---- bsm rows
        bsmDistinct += bsmAgg.size();
        int bsmStringSites = 0;
        for (var en : bsmAgg.entrySet()) {
            String h = en.getKey();
            long[] ag = en.getValue();
            Handle hd = bsmHandle.get(h);
            String handler = "-";
            boolean hcalls = false;
            if (hd != null && hd.getOwner().equals(cls)) {
                String hk = factoryToHandler.get(hd.getName() + hd.getDesc());
                if (hk != null) {
                    int pk = hk.indexOf('(');
                    String hname = hk.substring(0, pk), hdesc = hk.substring(pk);
                    handler = cls + "." + hname + hdesc;
                    MethodNode hm = null;
                    for (MethodNode m : ms) if ((m.name + m.desc).equals(hk)) hm = m;
                    if (hm != null && hm.instructions != null) {
                        for (AbstractInsnNode x : hm.instructions) {
                            if (x instanceof MethodInsnNode mx && helperKey != null && mx.owner.equals(cls) && (mx.name + mx.desc).equals(helperKey)) hcalls = true;
                        }
                    }
                }
            }
            String variant;
            if (hcalls) variant = "des_string_bootstrap";
            else if (hd != null && hd.getOwner().equals("java/lang/invoke/LambdaMetafactory")) variant = "lambda_metafactory";
            else variant = "other:" + (hd == null ? "?" : hd.getOwner());
            String args = bsmArgsText.getOrDefault(h, "");
            String hOwner = "-", hName = "-", hDesc = "-";
            if (hd != null && hd.getOwner().equals(cls)) {
                String hk0 = factoryToHandler.get(hd.getName() + hd.getDesc());
                if (hk0 != null) {
                    int p0 = hk0.indexOf('(');
                    hOwner = cls;
                    hName = hk0.substring(0, p0);
                    hDesc = hk0.substring(p0);
                }
            }
            writeRow(wBsm, cls, hd == null ? "?" : hd.getOwner(), hd == null ? "?" : hd.getName(), hd == null ? "?" : hd.getDesc(),
                "" + ag[2], esc(truncate(args, 300)), "" + ag[0], "" + ag[1],
                hOwner, hName, hDesc, "" + hcalls, variant);
            BSM_CNT.merge("entries", 1L, Long::sum);
            BSM_CNT.merge("variant." + variant, 1L, Long::sum);
            BSM_CNT.merge("sites." + variant, ag[0], Long::sum);
            BSM_CNT.merge("string_sites." + variant, ag[1], Long::sum);
            if (ag[1] > 0) bsmStringSites += (int) ag[1];
        }

        // ---- class category
        String cat;
        boolean helperClass = helperKey != null;
        boolean indyStr = indyStringClass > 0;
        if (helperClass && indyStr) cat = "A_des_helper_plus_string_indy";
        else if (helperClass) cat = "B_des_helper_no_string_indy";
        else if (hasClinitCipher) cat = "C_inline_clinit_decrypt_only";
        else cat = "D_no_des_helper_no_clinit_decrypt";
        if (!helperClass && !hasClinitCipher && otherCipherClass(ms)) cat = "E_other_crypto_no_string_decrypt";
        CLASSCAT.merge(cat, 1L, Long::sum);

        String helperSrc = helperClass ? HELPER_STUB.getOrDefault(cls, "not_measured") : "-";
        String clinitSrc = hasClinitCipher ? CLINIT_STUB.getOrDefault(cls, "not_measured") : "-";
        long totalClassSites = totalStringSourceClass;
        writeRow(wClasses, cls, cn.superName == null ? "-" : cn.superName, "" + cn.access, cat,
            helperClass ? helperKeyStr(helperKey, true) : "-", helperClass ? helperKeyStr(helperKey, false) : "-",
            "" + helperClass, "" + hasClinitCipher, "" + clinitDofinalCount(ms), "" + hasJnicCipher,
            "" + otherCipherMethodCount(ms, helperKey), "" + seedCount, seedStorage, seedField,
            "" + indyStringClass, "" + indyNonStringClass, "" + helperCallClass, "" + helperCallApp,
            "" + seedFoggyClass, "" + seedPromiseClass, "" + ldcClass, "" + concatClass, "" + stringOpClass,
            "" + extClass, "" + appDerivedClass, "" + libDerivedClass, "" + unresolvedClass, "" + totalClassSites,
            helperSrc, clinitSrc, "" + auxDecoderClass);
        // per-class aggregates
        C.merge("sites.classes_with_indy_string", (long) (indyStringClass > 0 ? 1 : 0), Long::sum);
        C.merge("sites.classes_with_ldc_string", (long) (ldcClass > 0 ? 1 : 0), Long::sum);
        C.merge("sites.classes_with_helper_calls", (long) (helperCallClass > 0 ? 1 : 0), Long::sum);
        C.merge("sites.classes_with_seed", (long) (seedCount > 0 ? 1 : 0), Long::sum);

        // helper.tsv row + stub_status row
        if (helperClass) {
            MethodNode hm = null;
            for (MethodNode m : ms) if ((m.name + m.desc).equals(helperKey)) hm = m;
            String hname = helperKey.substring(0, helperKey.indexOf('('));
            String factory = "-", handler = "-";
            boolean hcalls = false;
            for (var en : factoryToHandler.entrySet()) {
                String fk = en.getKey(), hk = en.getValue();
                MethodNode fm = null;
                for (MethodNode m : ms) if ((m.name + m.desc).equals(fk)) fm = m;
                boolean calls = false;
                int pk2 = hk.indexOf('(');
                String hn = hk.substring(0, pk2);
                for (MethodNode m : ms) if ((m.name + m.desc).equals(hk) && m.instructions != null) {
                    for (AbstractInsnNode x : m.instructions) if (x instanceof MethodInsnNode mx && mx.owner.equals(cls) && (mx.name + mx.desc).equals(helperKey)) calls = true;
                }
                if (calls) {
                    factory = cls + "." + fk;
                    handler = cls + "." + hn;
                    hcalls = true;
                    break;
                }
            }
            writeRow(wHelpers, cls, hname, helperKey.substring(helperKey.indexOf('(')), "" + (hm == null ? "-" : hm.access),
                hm == null ? "-" : accText(hm.access), "" + (hm == null ? 0 : dofinalCount[indexOfMethod(ms, helperKey)]),
                "" + (hm == null ? 0 : cipherRefCount[indexOfMethod(ms, helperKey)]), "" + hasClinitCipher, "" + jnicCipher(ms),
                "" + !seedField.equals("-"), seedStorage,
                seedField.equals("-") ? "-" : ("" + seeds.get(0).foggyPc + "," + seeds.get(0).promisePc),
                "" + indyStringClass, "" + helperCallClass, factory, handler, "" + hcalls, HELPER_STUB.getOrDefault(cls, "not_measured"));
            C.merge("helpers.des_helpers", 1L, Long::sum);
            C.merge("helpers.name." + hname, 1L, Long::sum);
            C.merge("helpers.with_indy_string", (long) (indyStringClass > 0 ? 1 : 0), Long::sum);
            C.merge("helpers.indy_string_sites_in_helper_classes", (long) indyStringClass, Long::sum);
            C.merge("helpers.with_seed_field", (long) (seedField.equals("-") ? 0 : 1), Long::sum);
            C.merge("helpers.with_clinit_cipher", (long) (hasClinitCipher ? 1 : 0), Long::sum);
            C.merge("helpers.without_clinit_cipher", (long) (hasClinitCipher ? 0 : 1), Long::sum);
            C.merge("helpers.with_jnic_clinit_cipher", (long) (jnicCipher(ms) ? 1 : 0), Long::sum);
            writeRow(wStub, cls, hname, helperKey.substring(helperKey.indexOf('(')),
                HELPER_STUB.getOrDefault(cls, "not_measured"),
                hasClinitCipher ? CLINIT_STUB.getOrDefault(cls, "not_measured") : "-",
                "" + indyStringClass, "" + helperCallClass);
            STUB_SITE_CNT.merge(HELPER_STUB.getOrDefault(cls, "not_measured") + "|indy_string_sites", (long) indyStringClass, Long::sum);
            STUB_SITE_CNT.merge(HELPER_STUB.getOrDefault(cls, "not_measured") + "|helper_invokestatic_sites", (long) helperCallClass, Long::sum);
        }
        if (hasClinitCipher) {
            writeRow(wClinitStub, cls, "" + jnicCipher(ms), CLINIT_STUB.getOrDefault(cls, "not_measured"));
            CLINIT_STUB_CNT.merge(CLINIT_STUB.getOrDefault(cls, "not_measured"), 1L, Long::sum);
        }

        // helper call counts for stub status per class handled in writeCounts from STUB_SITE_CNT
        if (helperCallApp > 0) C.merge("sites.helper_invokestatic_from_app_code", (long) helperCallApp, Long::sum);
    }

    // per-run static maps used by processClass
    static final Map<String, long[]> LDC_VALUES = new LinkedHashMap<>(); // sha -> [len, count]
    static final Map<String, String> LDC_FULL = new LinkedHashMap<>();
    static final Map<String, Long> LD_CNT = new TreeMap<>();
    static final Map<String, Long> INDY_CNT = new TreeMap<>();
    static final Map<String, Long> HELPER_SITE_CNT = new TreeMap<>();
    static final Map<String, Long> CALLFAM = new TreeMap<>();
    static final Map<String, Long> FOGGY_CNT = new TreeMap<>();
    static final Map<String, Long> SEED_CNT = new TreeMap<>();
    static final Map<String, Long> SEED_NAME_CNT = new TreeMap<>();
    static final Map<String, Long> SM_CNT = new TreeMap<>();
    static final Map<String, Long> INLINE_CNT = new TreeMap<>();
    static final Map<String, Long> CIPHER_CNT = new TreeMap<>();
    static final Map<String, Long> BSM_CNT = new TreeMap<>();
    static final Map<String, Long> CLASSCAT = new TreeMap<>();
    static final Map<String, Long> STUB_SITE_CNT = new TreeMap<>();
    static final Map<String, Long> CLINIT_STUB_CNT = new TreeMap<>();

    // ---------------------------------------------------------------- helpers
    static String helperKeyStr(String helperKey, boolean name) {
        int p = helperKey.indexOf('(');
        return name ? helperKey.substring(0, p) : helperKey.substring(p);
    }

    static boolean otherCipherClass(List<MethodNode> ms) {
        for (MethodNode m : ms) {
            if (m.name.equals("<clinit>") || helperName(ms, m)) continue;
            if (m.instructions == null) continue;
            for (AbstractInsnNode x : m.instructions) if (x instanceof MethodInsnNode mi && mi.owner.startsWith("javax/crypto/")) return true;
        }
        return false;
    }
    static boolean helperName(List<MethodNode> ms, MethodNode m) {
        return m.desc.equals("(IJ)Ljava/lang/String;") && (m.access & Opcodes.ACC_STATIC) != 0 && usesDoFinal(m);
    }
    static int otherCipherMethodCount(List<MethodNode> ms, String helperKey) {
        int n = 0;
        for (MethodNode m : ms) {
            if (m.name.equals("<clinit>") || m.name.equals("$jnicClinit")) continue;
            if (helperKey != null && (m.name + m.desc).equals(helperKey)) continue;
            if (m.instructions == null) continue;
            for (AbstractInsnNode x : m.instructions) if (x instanceof MethodInsnNode mi && mi.owner.startsWith("javax/crypto/")) { n++; break; }
        }
        return n;
    }
    static int clinitDofinalCount(List<MethodNode> ms) {
        for (MethodNode m : ms) if (m.name.equals("<clinit>")) return countDofinal(m);
        return 0;
    }
    static boolean jnicCipher(List<MethodNode> ms) {
        for (MethodNode m : ms) if (m.name.equals("$jnicClinit") && usesDoFinal(m)) return true;
        return false;
    }
    static int indexOfMethod(List<MethodNode> ms, String key) {
        for (int i = 0; i < ms.size(); i++) if ((ms.get(i).name + ms.get(i).desc).equals(key)) return i;
        return -1;
    }

    static boolean usesDoFinal(MethodNode m) {
        if (m.instructions == null) return false;
        for (AbstractInsnNode i : m.instructions)
            if (i instanceof MethodInsnNode mi && mi.owner.equals("javax/crypto/Cipher") && mi.name.equals("doFinal")) return true;
        return false;
    }
    static int countDofinal(MethodNode m) {
        if (m.instructions == null) return 0;
        int n = 0;
        for (AbstractInsnNode i : m.instructions)
            if (i instanceof MethodInsnNode mi && mi.owner.equals("javax/crypto/Cipher") && mi.name.equals("doFinal")) n++;
        return n;
    }

    static String returnDesc(String methodDesc) {
        int p = methodDesc.indexOf(')');
        return p >= 0 ? methodDesc.substring(p + 1) : "";
    }

    static List<AbstractInsnNode> realInsns(MethodNode m) {
        List<AbstractInsnNode> out = new ArrayList<>();
        if (m.instructions == null) return out;
        for (AbstractInsnNode i : m.instructions) {
            if (i instanceof LabelNode || i instanceof LineNumberNode || i instanceof FrameNode) continue;
            out.add(i);
        }
        return out;
    }

    static List<Long> recentLongs(List<AbstractInsnNode> real, int idx, int maxScan, int maxCount) {
        List<Long> out = new ArrayList<>();
        for (int j = idx - 1; j >= 0 && j >= idx - maxScan && out.size() < maxCount; j--) {
            if (real.get(j) instanceof LdcInsnNode l && l.cst instanceof Long lv) out.add(lv);
        }
        Collections.reverse(out);
        return out;
    }

    static String opName(int op) {
        if (op >= 0 && op < OPNAMES.length) return OPNAMES[op].toUpperCase(Locale.ROOT);
        return "OP" + op;
    }

    static String describe(AbstractInsnNode x) {
        if (x instanceof LdcInsnNode l) {
            String v;
            if (l.cst instanceof String s) v = "\"" + truncate(s.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t"), 48) + "\"";
            else v = String.valueOf(l.cst);
            return opName(x.getOpcode()) + ":" + v;
        }
        if (x instanceof MethodInsnNode mi) return opName(x.getOpcode()) + ":" + mi.owner + "." + mi.name + mi.desc;
        if (x instanceof FieldInsnNode fi) return opName(x.getOpcode()) + ":" + fi.owner + "." + fi.name + ":" + fi.desc;
        if (x instanceof TypeInsnNode ti) return opName(x.getOpcode()) + ":" + ti.desc;
        if (x instanceof IntInsnNode ii) return opName(x.getOpcode()) + ":" + ii.operand;
        if (x instanceof VarInsnNode vv) return opName(x.getOpcode()) + ":" + vv.var;
        if (x instanceof IincInsnNode ic) return opName(x.getOpcode()) + ":" + ic.var + "," + ic.incr;
        if (x instanceof InvokeDynamicInsnNode id) return opName(x.getOpcode()) + ":" + id.name + id.desc;
        if (x instanceof JumpInsnNode j) return opName(x.getOpcode());
        if (x instanceof InsnNode) return opName(x.getOpcode());
        return x.getClass().getSimpleName();
    }

    static String prevOps(List<AbstractInsnNode> real, int idx, int k) {
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, idx - k);
        for (int j = from; j < idx; j++) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(describe(real.get(j)));
        }
        String s = sb.toString();
        if (s.length() > 400) s = s.substring(0, 400) + "...";
        return esc(s);
    }

    static String bsmKey(InvokeDynamicInsnNode id) {
        return id.bsm.getOwner() + "." + id.bsm.getName() + id.bsm.getDesc() + "|" + bsmArgsSummary(id.bsmArgs);
    }

    static String bsmArgsSummary(Object[] args) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (i > 0) sb.append(";");
            Object a = args[i];
            if (a instanceof String s) sb.append("S(len=").append(s.length()).append(",sha=").append(sha256Hex(s.getBytes(StandardCharsets.UTF_8)).substring(0, 12)).append(")");
            else if (a instanceof Handle h) sb.append("H:").append(h.getOwner()).append(".").append(h.getName()).append(h.getDesc());
            else if (a instanceof Type t) sb.append("T:").append(t.getDescriptor());
            else sb.append(String.valueOf(a));
        }
        return sb.toString();
    }

    static final Set<String> EXTERNAL_INPUT = new HashSet<>(Arrays.asList(
        "java/lang/System.getenv", "java/lang/System.getProperty",
        "java/util/Properties.getProperty", "java/io/BufferedReader.readLine",
        "java/util/Scanner.next", "java/util/Scanner.nextLine",
        "java/io/File.getName", "java/io/File.getPath", "java/io/File.getAbsolutePath", "java/io/File.getCanonicalPath",
        "java/util/ResourceBundle.getString"
    ));

    // ---------------------------------------------------------------- pc computation
    static int[] assignPcs(List<AbstractInsnNode> real, byte[] code, String cls, MethodNode m) throws IOException {
        // ASM's tree normalizes short forms (ILOAD_0 -> ILOAD 0, LDC_W -> LDC, GOTO_W -> GOTO, ...),
        // so we cannot compare tree opcode bytes with the raw code bytes.  We CAN rely on the
        // instruction sequence being 1:1: walk the raw code bytes to get exact offsets and zip them
        // with the real (non-pseudo) tree instructions in order.
        int[] pcs = new int[real.size()];
        List<Integer> offs = new ArrayList<>();
        int pos = 0;
        while (pos < code.length) {
            offs.add(pos);
            pos += insnLen(code, pos);
        }
        if (pos != code.length || offs.size() != real.size()) {
            pcMismatch++;
            if (pcMismatch <= 40) {
                wPcVal.write(esc(cls) + "\t" + esc(m.name) + "\t" + esc(m.desc) + "\tend_mismatch offs=" + offs.size() + "/" + real.size() + " pos=" + pos + "/" + code.length + "\n");
                wPcPrint.println(cls + "." + m.name + m.desc + " end_mismatch offs=" + offs.size() + "/" + real.size() + " pos=" + pos + "/" + code.length);
            }
            // fallback: sequential index (pc is then unreliable; flagged in pc_validation)
            for (int i = 0; i < real.size(); i++) pcs[i] = i < offs.size() ? offs.get(i) : -1;
            return pcs;
        }
        for (int i = 0; i < real.size(); i++) pcs[i] = offs.get(i);
        pcChecked++;
        return pcs;
    }

    static int insnLen(byte[] code, int pos) {
        int op = code[pos] & 0xff;
        switch (op) {
            case 16: return 2;
            case 17: return 3;
            case 18: return 2;
            case 19: case 20: return 3;
            case 21: case 22: case 23: case 24: case 25: return 2;
            case 54: case 55: case 56: case 57: case 58: return 2;
            case 132: return 3;
            case 153: case 154: case 155: case 156: case 157: case 158:
            case 159: case 160: case 161: case 162: case 163: case 164:
            case 165: case 166: case 167: case 168: return 3;
            case 169: return 2;
            case 170: {
                int pad = (4 - ((pos + 1) % 4)) % 4;
                int p = pos + 1 + pad;
                int low = readInt(code, p + 4), high = readInt(code, p + 8);
                return 1 + pad + 12 + 4 * (high - low + 1);
            }
            case 171: {
                int pad = (4 - ((pos + 1) % 4)) % 4;
                int p = pos + 1 + pad;
                int np = readInt(code, p + 4);
                return 1 + pad + 8 + 8 * np;
            }
            case 178: case 179: case 180: case 181:
            case 182: case 183: case 184: return 3;
            case 185: case 186: return 5;
            case 187: return 3;
            case 188: return 2;
            case 189: return 3;
            case 192: case 193: return 3;
            case 196: {
                int op2 = code[pos + 1] & 0xff;
                return op2 == 132 ? 6 : 4;
            }
            case 197: return 4;
            case 198: case 199: return 3;
            case 200: case 201: return 5;
            default: return 1;
        }
    }

    static int readInt(byte[] b, int p) {
        return ((b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }

    static int u2(byte[] b, int p) { return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff); }
    static int u4(byte[] b, int p) {
        return ((b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }

    // ---------------------------------------------------------------- output helpers
    static BufferedWriter open(Path out, String name, String header) throws IOException {
        BufferedWriter w = Files.newBufferedWriter(out.resolve(name), StandardCharsets.UTF_8);
        w.write(header);
        w.newLine();
        return w;
    }

    static void writeRow(BufferedWriter w, String... cols) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) sb.append('\t');
            sb.append(cols[i] == null ? "" : cols[i]);
        }
        w.write(sb.toString());
        w.newLine();
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '\t': sb.append("\\t"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    static String truncate(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }

    static String accText(int a) {
        StringBuilder s = new StringBuilder();
        if ((a & Opcodes.ACC_PUBLIC) != 0) s.append("public ");
        if ((a & Opcodes.ACC_PROTECTED) != 0) s.append("protected ");
        if ((a & Opcodes.ACC_PRIVATE) != 0) s.append("private ");
        if ((a & Opcodes.ACC_STATIC) != 0) s.append("static ");
        if ((a & Opcodes.ACC_FINAL) != 0) s.append("final ");
        if ((a & Opcodes.ACC_SYNCHRONIZED) != 0) s.append("synchronized ");
        if ((a & Opcodes.ACC_ABSTRACT) != 0) s.append("abstract ");
        if ((a & Opcodes.ACC_NATIVE) != 0) s.append("native ");
        if ((a & Opcodes.ACC_SYNTHETIC) != 0) s.append("synthetic ");
        if ((a & Opcodes.ACC_BRIDGE) != 0) s.append("bridge ");
        if ((a & Opcodes.ACC_VARARGS) != 0) s.append("varargs ");
        return s.toString().trim();
    }

    static String sha256Hex(byte[] b) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    static final Map<String, Object> EXTRA = new LinkedHashMap<>();

    static void writeLdcValues(Path out) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(out.resolve("ldc_string_values.tsv"), StandardCharsets.UTF_8)) {
            w.write("value_sha256\tvalue_len\toccurrences\tvalue_full_escaped");
            w.newLine();
            for (var en : LDC_FULL.entrySet()) {
                String sha = en.getKey();
                String v = en.getValue();
                long[] c = LDC_VALUES.getOrDefault(sha, new long[]{v.length(), 1});
                w.write(sha + "\t" + v.length() + "\t" + c[1] + "\t" + esc(v));
                w.newLine();
            }
        }
    }

    static void writeCounts(Path out, Path jar, String jarSha, boolean stubMeasured) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tool", "tools/deobf/StringSiteInventory.java");
        m.put("jar", jar.toString());
        m.put("jar_sha256", jarSha);
        m.put("generated_utc", Instant.now().toString());
        m.put("src_stub_measured", stubMeasured);
        m.put("pc.checked_methods", pcChecked);
        m.put("pc.mismatches", pcMismatch);
        m.put("bsm.distinct_handle_arg_keys_total", bsmDistinct);
        // merge maps
        C.forEach((k, v) -> m.put(k, v));
        putMap(m, "sites.family", CALLFAM);
        putMap(m, "invokedynamic", INDY_CNT);
        putMap(m, "helper_call_sites", HELPER_SITE_CNT);
        putMap(m, "seed", SEED_CNT);
        putMap(m, "seed.putstatic_field_name", SEED_NAME_CNT);
        putMap(m, "foggy_calls", FOGGY_CNT);
        putMap(m, "string_methods", SM_CNT);
        putMap(m, "inline_decrypt", INLINE_CNT);
        putMap(m, "cipher_methods", CIPHER_CNT);
        putMap(m, "bootstrap", BSM_CNT);
        putMap(m, "class_category", CLASSCAT);
        putMap(m, "stub.sites_by_helper_status", STUB_SITE_CNT);
        putMap(m, "stub.clinit_status_counts", CLINIT_STUB_CNT);
        Map<String, Long> fam = new TreeMap<>();
        fam.put("d_ldc_string", LD_CNT.getOrDefault("ldc", 0L));
        fam.put("c_indy_string", INDY_CNT.getOrDefault("string", 0L));
        fam.put("a_helper_invokestatic", HELPER_SITE_CNT.getOrDefault("total", 0L));
        fam.put("b_seed_foggy_a", FOGGY_CNT.getOrDefault("seed_foggy_a", 0L));
        fam.put("b_seed_promise_a", FOGGY_CNT.getOrDefault("seed_promise_a", 0L));
        fam.put("e_unresolved_promise_a_unpaired", FOGGY_CNT.getOrDefault("unpaired_promise_a", 0L));
        CALLFAM.forEach(fam::put);
        putMap(m, "call_sites.family", fam);
        long callRows = fam.values().stream().mapToLong(Long::longValue).sum();
        long nonStringFamilies = fam.get("b_seed_foggy_a") + fam.get("b_seed_promise_a") + fam.get("e_unresolved_promise_a_unpaired");
        m.put("call_sites.rows", callRows);
        m.put("string_source_sites.total", callRows - nonStringFamilies);
        m.put("string_source_sites.non_string_rows_in_call_sites", nonStringFamilies);
        long inlineDofinal = INLINE_CNT.getOrDefault("dofinal_sites.clinit", 0L)
            + INLINE_CNT.getOrDefault("dofinal_sites.jnic_clinit", 0L)
            + INLINE_CNT.getOrDefault("dofinal_sites.aux_dofinal", 0L);
        m.put("decryption.helper_invokestatic_sites", HELPER_SITE_CNT.getOrDefault("total", 0L));
        m.put("decryption.helper_invokestatic_sites_from_bootstrap_handler", HELPER_SITE_CNT.getOrDefault("from_bootstrap_handler", 0L));
        m.put("decryption.helper_invokestatic_sites_from_app", HELPER_SITE_CNT.getOrDefault("total", 0L) - HELPER_SITE_CNT.getOrDefault("from_bootstrap_handler", 0L));
        m.put("decryption.indy_string_sites", INDY_CNT.getOrDefault("string", 0L));
        m.put("decryption.inline_decrypt_blocks", INLINE_CNT.getOrDefault("blocks", 0L));
        m.put("decryption.inline_dofinal_sites", inlineDofinal);
        m.put("decryption.seed_init_expressions", SEED_CNT.getOrDefault("expressions", 0L));
        m.put("decryption.aux_byte_decoder_sites", CALLFAM.getOrDefault("a_aux_byte_decoder", 0L));
        m.put("decryption.total_cipher_dofinal_sites",
            HELPER_SITE_CNT.getOrDefault("total", 0L) + inlineDofinal);
        StringBuilder sb = new StringBuilder();
        json(sb, m, 0);
        sb.append("\n");
        Files.writeString(out.resolve("counts.json"), sb.toString(), StandardCharsets.UTF_8);
    }

    static void putMap(Map<String, Object> m, String prefix, Map<String, Long> src) {
        Map<String, Object> sub = new TreeMap<>();
        src.forEach((k, v) -> sub.put(k, v));
        m.put(prefix, sub);
    }

    @SuppressWarnings("unchecked")
    static void json(StringBuilder sb, Object o, int ind) {
        String pad = "  ".repeat(ind), pad2 = "  ".repeat(ind + 1);
        if (o == null) { sb.append("null"); return; }
        if (o instanceof String s) { sb.append('"'); escapeJson(sb, s); sb.append('"'); return; }
        if (o instanceof Number || o instanceof Boolean) { sb.append(o.toString()); return; }
        if (o instanceof Map<?, ?> mm) {
            if (mm.isEmpty()) { sb.append("{}"); return; }
            sb.append("{\n");
            int i = 0;
            for (var en : mm.entrySet()) {
                if (i++ > 0) sb.append(",\n");
                sb.append(pad2).append('"'); escapeJson(sb, String.valueOf(en.getKey())); sb.append("\": ");
                json(sb, en.getValue(), ind + 1);
            }
            sb.append("\n").append(pad).append("}");
            return;
        }
        if (o instanceof List<?> ll) {
            sb.append("[");
            for (int i = 0; i < ll.size(); i++) { if (i > 0) sb.append(","); json(sb, ll.get(i), ind + 1); }
            sb.append("]");
            return;
        }
        sb.append('"'); escapeJson(sb, String.valueOf(o)); sb.append('"');
    }

    static void escapeJson(StringBuilder sb, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c);
            }
        }
    }

    // ---------------------------------------------------------------- classfile Code attribute parser
    static class CodeBytes {
        static List<byte[]> parse(byte[] b) {
            int[] p = {0};
            p[0] = 8; // magic + minor + major
            int cpCount = u2(b, p[0]); p[0] += 2;
            String[] utf8 = new String[cpCount];
            int i = 1;
            while (i < cpCount) {
                int tag = b[p[0]++] & 0xff;
                switch (tag) {
                    case 1: {
                        int len = u2(b, p[0]); p[0] += 2;
                        utf8[i] = new String(b, p[0], len, StandardCharsets.UTF_8);
                        p[0] += len;
                        break;
                    }
                    case 3: case 4: p[0] += 4; break;
                    case 5: case 6: p[0] += 8; i++; break;
                    case 7: case 8: case 16: case 19: case 20: p[0] += 2; break;
                    case 9: case 10: case 11: case 12: case 17: case 18: p[0] += 4; break;
                    case 15: p[0] += 3; break;
                    default: throw new IllegalStateException("bad constant pool tag " + tag);
                }
                i++;
            }
            p[0] += 6; // access, this_class, super_class
            int ic = u2(b, p[0]); p[0] += 2 + 2 * ic;
            int fc = u2(b, p[0]); p[0] += 2;
            for (int f = 0; f < fc; f++) {
                p[0] += 6;
                int ac = u2(b, p[0]); p[0] += 2;
                for (int a = 0; a < ac; a++) {
                    p[0] += 2;
                    int len = u4(b, p[0]); p[0] += 4 + len;
                }
            }
            int mc = u2(b, p[0]); p[0] += 2;
            List<byte[]> out = new ArrayList<>();
            for (int m = 0; m < mc; m++) {
                p[0] += 6;
                int ac = u2(b, p[0]); p[0] += 2;
                byte[] code = null;
                for (int a = 0; a < ac; a++) {
                    int nameIdx = u2(b, p[0]);
                    int len = u4(b, p[0] + 2);
                    int info = p[0] + 6;
                    if (nameIdx < utf8.length && "Code".equals(utf8[nameIdx])) {
                        int codeLen = u4(b, info + 4);
                        code = Arrays.copyOfRange(b, info + 8, info + 8 + codeLen);
                    }
                    p[0] = info + len;
                }
                out.add(code);
            }
            return out;
        }
    }
}
