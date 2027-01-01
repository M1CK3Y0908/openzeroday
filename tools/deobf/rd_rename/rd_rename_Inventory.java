import com.sun.source.tree.CompilationUnitTree;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.lang.model.element.*;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;

/**
 * Emits the machine-readable symbol inventory for the restored zeroday tree.
 *
 * Usage:
 *   java -Xmx8g -cp work/deobf/rd/rename/classes;<jdk8>/lib/tools.jar \
 *        rd_rename_Inventory --src src/main/java --out work/deobf/rd/rename \
 *        --template work/B03/launch-template.txt \
 *        --unsynth work/B02/ZeroDay_unsynth.jar \
 *        --sdk work/B02/deps/ZeroDevelopSDK-1.3.0.jar
 */
public class rd_rename_Inventory extends rd_rename_Core {

    static Analysis a;
    static JavacRun run;
    static Map<String, List<Decl>> declsByOwner = new HashMap<String, List<Decl>>();
    static Map<String, Set<String>> fieldNamesByOwner = new HashMap<String, Set<String>>();
    static Map<String, List<TypeElement>> superCache = new HashMap<String, List<TypeElement>>();
    static Map<String, List<ExecutableElement>> declaredMethodsCache = new HashMap<String, List<ExecutableElement>>();
    static Map<String, Set<String>> tpNamesByOwner = new HashMap<String, Set<String>>();
    static Map<String, Set<String>> allFieldsCache = new HashMap<String, Set<String>>();
    static Map<String, Boolean> javaLangCache = new HashMap<String, Boolean>();
    static Set<String> reflectionArgNames = new HashSet<String>();
    static Map<String, Integer> unresolvedByKey = new HashMap<String, Integer>();
    static Map<String, List<int[]>> literalHits = new HashMap<String, List<int[]>>();
    static Map<String, List<int[]>> reflectionHits = new HashMap<String, List<int[]>>();
    static List<int[]> allRoleCounts = new ArrayList<int[]>();

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        Path out = null;
        for (int i = 0; i + 1 < args.length; i++) {
            if (args[i].equals("--out")) out = Paths.get(args[i + 1]);
        }
        if (out == null) out = Paths.get("work/deobf/rd/rename");
        Files.createDirectories(out);
        Config cfg = config(args, 0);
        a = analyze(cfg);
        run = a.run;
        System.out.println("analyzed files=" + a.run.cus.size() + " decls=" + a.decls.size()
                + " totalRefs=" + a.totalRefs + " errors=" + a.diagnosticErrors
                + " secs=" + ((System.currentTimeMillis() - t0) / 1000.0));

        // index declarations by owner
        for (Decl d : a.decls) {
            String owner = d.ownerBinary;
            if (owner.isEmpty() && d.key.startsWith("T:")) {
                // class itself: use its enclosing type if any for member index; not needed
            }
            if (owner.isEmpty()) continue;
            List<Decl> l = declsByOwner.get(owner);
            if (l == null) { l = new ArrayList<Decl>(); declsByOwner.put(owner, l); }
            l.add(d);
            if (d.kind.equals("FIELD") || d.kind.equals("ENUM_CONSTANT")) {
                Set<String> fs = fieldNamesByOwner.get(owner);
                if (fs == null) { fs = new HashSet<String>(); fieldNamesByOwner.put(owner, fs); }
                fs.add(d.name);
            }
        }
        // reflection argument names
        for (ReflectionSite s : a.reflectionSites) {
            for (String arg : s.args) {
                if (arg.startsWith("S:")) reflectionArgNames.add(arg.substring(2));
            }
        }
        // type parameter names by owner (for O(1) shadow checks)
        for (Decl d : a.decls) {
            if (d.kind.equals("TYPE_PARAMETER")) {
                Set<String> names = tpNamesByOwner.get(d.ownerKey);
                if (names == null) { names = new HashSet<String>(); tpNamesByOwner.put(d.ownerKey, names); }
                names.add(d.name);
            }
        }

        // ---- flags: types, members, type params, locals
        List<Decl> typeDecls = new ArrayList<Decl>();
        for (Decl d : a.decls) if (d.key.startsWith("T:")) typeDecls.add(d);
        for (Decl d : typeDecls) flagType(d);
        for (Decl d : a.decls) {
            if (d.kind.equals("METHOD") || d.kind.equals("CONSTRUCTOR")) flagMethod(d);
            else if (d.kind.equals("FIELD") || d.kind.equals("ENUM_CONSTANT")) flagField(d);
        }
        // class-level hasNativeMember after methods are flagged
        Map<String, Boolean> hasNative = new HashMap<String, Boolean>();
        for (Decl d : a.decls) {
            if ((d.kind.equals("METHOD")) && Boolean.TRUE.equals(d.flags.get("isNative"))) {
                hasNative.put(d.ownerBinary, Boolean.TRUE);
            }
        }
        for (Decl d : typeDecls) {
            d.flags.put("hasNativeMember", Boolean.TRUE.equals(hasNative.get(d.binaryName)));
        }
        // overload sibling counts (methods sharing owner + simple name)
        Map<String, Integer> methodNameCounts = new HashMap<String, Integer>();
        Map<String, Integer> ctorCounts = new HashMap<String, Integer>();
        for (Decl d : a.decls) {
            if (d.kind.equals("METHOD")) {
                String k = d.ownerBinary + "#" + d.name;
                Integer c = methodNameCounts.get(k);
                methodNameCounts.put(k, c == null ? 1 : c + 1);
            } else if (d.kind.equals("CONSTRUCTOR")) {
                Integer c = ctorCounts.get(d.ownerBinary);
                ctorCounts.put(d.ownerBinary, c == null ? 1 : c + 1);
            }
        }
        for (Decl d : a.decls) {
            if (d.kind.equals("METHOD")) {
                Integer c = methodNameCounts.get(d.ownerBinary + "#" + d.name);
                d.flags.put("overloadSiblingCount", (c == null ? 1 : c) - 1);
            } else if (d.kind.equals("CONSTRUCTOR")) {
                Integer c = ctorCounts.get(d.ownerBinary);
                d.flags.put("ctorSiblingCount", (c == null ? 1 : c) - 1);
            }
        }
        // local symbols: shadowing info
        for (Decl d : a.decls) {
            if (d.kind.equals("PARAMETER") || d.kind.equals("LOCAL_VARIABLE")
                    || d.kind.equals("EXCEPTION_PARAMETER") || d.kind.equals("RESOURCE_VARIABLE")
                    || d.kind.equals("TYPE_PARAMETER")) {
                flagLocal(d);
            }
        }
        // generic flags for every symbol: java.lang type name, literal hits, reflection hits, obf hints
        genericFlags(typeDecls);

        writeOutputs(out, cfg, t0);
        System.out.println("wrote " + out.toAbsolutePath());
    }

    // ------------------------------------------------------------------ flags

    static List<TypeElement> supertypes(TypeElement te) {
        String bin = bin(te);
        List<TypeElement> cached = superCache.get(bin);
        if (cached != null) return cached;
        List<TypeElement> out = new ArrayList<TypeElement>();
        Set<String> seen = new HashSet<String>();
        Deque<TypeElement> q = new ArrayDeque<TypeElement>();
        try {
            for (TypeMirror tm : run.types.directSupertypes(te.asType())) {
                if (tm.getKind() == TypeKind.DECLARED) {
                    TypeElement s = (TypeElement) ((DeclaredType) tm).asElement();
                    String sb = bin(s);
                    if (seen.add(sb)) out.add(s);
                }
            }
        } catch (RuntimeException e) {
            // ignore
        }
        for (int i = 0; i < out.size(); i++) {
            TypeElement s = out.get(i);
            try {
                for (TypeMirror tm : run.types.directSupertypes(s.asType())) {
                    if (tm.getKind() == TypeKind.DECLARED) {
                        TypeElement x = (TypeElement) ((DeclaredType) tm).asElement();
                        String xb = bin(x);
                        if (seen.add(xb)) out.add(x);
                    }
                }
            } catch (RuntimeException e) {
                // ignore
            }
        }
        superCache.put(bin, out);
        return out;
    }

    static String bin(TypeElement te) {
        try {
            return run.elements.getBinaryName(te).toString();
        } catch (RuntimeException e) {
            return String.valueOf(te);
        }
    }

    static List<ExecutableElement> declaredMethods(TypeElement te) {
        String b = bin(te);
        List<ExecutableElement> cached = declaredMethodsCache.get(b);
        if (cached != null) return cached;
        List<ExecutableElement> out = new ArrayList<ExecutableElement>();
        try {
            for (Element e : te.getEnclosedElements()) {
                if (e instanceof ExecutableElement && e.getKind() == ElementKind.METHOD) {
                    out.add((ExecutableElement) e);
                }
            }
        } catch (RuntimeException e) {
            // ignore
        }
        declaredMethodsCache.put(b, out);
        return out;
    }

    static void flagType(Decl d) {
        TypeElement te = (TypeElement) d.element;
        Set<Modifier> mods = te.getModifiers();
        d.flags.put("modifiers", modList(mods));
        d.flags.put("isPublic", mods.contains(Modifier.PUBLIC));
        d.flags.put("isProtected", mods.contains(Modifier.PROTECTED));
        d.flags.put("isPrivate", mods.contains(Modifier.PRIVATE));
        d.flags.put("isAbstract", mods.contains(Modifier.ABSTRACT));
        d.flags.put("isFinal", mods.contains(Modifier.FINAL));
        d.flags.put("isStatic", mods.contains(Modifier.STATIC));
        d.flags.put("isEnum", te.getKind() == ElementKind.ENUM);
        d.flags.put("isAnnotation", te.getKind() == ElementKind.ANNOTATION_TYPE);
        d.flags.put("isInterface", te.getKind() == ElementKind.INTERFACE);
        d.flags.put("hasDollarInName", te.getSimpleName().toString().indexOf('$') >= 0);
        d.flags.put("annotations", annotationNames(te));
        List<TypeElement> sups = supertypes(te);
        List<String> ext = new ArrayList<String>();
        List<String> allSup = new ArrayList<String>();
        String superclass = "";
        List<String> ifaces = new ArrayList<String>();
        try {
            List<? extends TypeMirror> direct = run.types.directSupertypes(te.asType());
            boolean first = true;
            for (TypeMirror tm : direct) {
                if (tm.getKind() != TypeKind.DECLARED) { first = false; continue; }
                TypeElement s = (TypeElement) ((DeclaredType) tm).asElement();
                String sb = bin(s);
                if (first && te.getKind() == ElementKind.CLASS) superclass = sb;
                else ifaces.add(sb);
                first = false;
            }
        } catch (RuntimeException e) {
            // ignore
        }
        Set<String> extSet = new LinkedHashSet<String>();
        for (TypeElement s : sups) {
            String sb = bin(s);
            allSup.add(sb);
            if (!a.sourceTypeBinaries.contains(sb) && !sb.equals("java.lang.Object")) extSet.add(sb);
        }
        ext.addAll(extSet);
        d.flags.put("superclass", superclass);
        d.flags.put("interfaces", ifaces);
        d.flags.put("externalSupertypes", capList(ext, 25));
        d.flags.put("externalSupertypeCount", ext.size());
        d.flags.put("hasExternalSupertype", !ext.isEmpty());
        d.flags.put("extendsExternal", !superclass.isEmpty() && !superclass.equals("java.lang.Object")
                && !a.sourceTypeBinaries.contains(superclass));
        boolean implExt = false;
        for (String i : ifaces) if (!a.sourceTypeBinaries.contains(i)) implExt = true;
        d.flags.put("implementsExternal", implExt);
        boolean ser = false, extl = false;
        try {
            TypeElement serializable = run.elements.getTypeElement("java.io.Serializable");
            if (serializable != null) {
                ser = run.types.isAssignable(run.types.erasure(te.asType()),
                        run.types.erasure(serializable.asType()));
            }
            TypeElement extlT = run.elements.getTypeElement("java.io.Externalizable");
            if (extlT != null) {
                extl = run.types.isAssignable(run.types.erasure(te.asType()),
                        run.types.erasure(extlT.asType()));
            }
        } catch (RuntimeException e) {
            // ignore
        }
        d.flags.put("serializable", ser);
        d.flags.put("externalizable", extl);
        d.flags.put("inSerializableClass", ser);
        d.flags.put("isFunctionalInterface", isFunctional(te));
        d.flags.put("literalNameHitCount", 0);
        d.flags.put("nameInStringLiterals", false);
        d.flags.put("nameInReflectionArgs", false);
        try {
            d.flags.put("qualifiedName", te.getQualifiedName().toString());
        } catch (RuntimeException e) {
            d.flags.put("qualifiedName", "");
        }
    }

    static boolean isFunctional(TypeElement te) {
        try {
            return run.elements.isFunctionalInterface(te);
        } catch (Throwable t) {
            return false;
        }
    }

    static void flagMethod(Decl d) {
        ExecutableElement ee = (ExecutableElement) d.element;
        Set<Modifier> mods = ee.getModifiers();
        d.flags.put("modifiers", modList(mods));
        d.flags.put("isPublic", mods.contains(Modifier.PUBLIC));
        d.flags.put("isProtected", mods.contains(Modifier.PROTECTED));
        d.flags.put("isPrivate", mods.contains(Modifier.PRIVATE));
        d.flags.put("isStatic", mods.contains(Modifier.STATIC));
        d.flags.put("isFinal", mods.contains(Modifier.FINAL));
        d.flags.put("isAbstract", mods.contains(Modifier.ABSTRACT));
        d.flags.put("isNative", mods.contains(Modifier.NATIVE));
        d.flags.put("isSynchronized", mods.contains(Modifier.SYNCHRONIZED));
        d.flags.put("isStrictfp", mods.contains(Modifier.STRICTFP));
        d.flags.put("isDefault", mods.contains(Modifier.DEFAULT));
        d.flags.put("isVarArgs", ee.isVarArgs());
        d.flags.put("isConstructor", ee.getKind() == ElementKind.CONSTRUCTOR);
        d.flags.put("annotations", annotationNames(ee));
        boolean hasOverrideAnn = false;
        for (AnnotationMirror am : ee.getAnnotationMirrors()) {
            if (am.getAnnotationType().toString().endsWith("Override")) hasOverrideAnn = true;
        }
        d.flags.put("hasOverrideAnnotation", hasOverrideAnn);

        if (ee.getKind() == ElementKind.CONSTRUCTOR) {
            d.flags.put("isMain", false);
            d.flags.put("overrides", Collections.emptyList());
            d.flags.put("overridesExternal", false);
            d.flags.put("overridesObject", false);
            d.flags.put("overridesSource", false);
            d.flags.put("overrideCount", 0);
            d.flags.put("nameMatchesSupertypeMethod", false);
            return;
        }
        try {
            d.flags.put("returnType", run.types.erasure(ee.getReturnType()).toString());
        } catch (RuntimeException e) {
            d.flags.put("returnType", "");
        }
        boolean main = ee.getSimpleName().contentEquals("main")
                && mods.contains(Modifier.PUBLIC) && mods.contains(Modifier.STATIC)
                && d.desc.equals("([Ljava/lang/String;)V");
        d.flags.put("isMain", main);

        Element enc = ee.getEnclosingElement();
        TypeElement owner = (enc instanceof TypeElement) ? (TypeElement) enc : null;
        List<String> overrides = new ArrayList<String>();
        boolean overridesExternal = false, overridesObject = false, overridesSource = false;
        boolean nameMatches = false;
        if (owner != null) {
            List<TypeElement> sups = supertypes(owner);
            String mname = ee.getSimpleName().toString();
            for (TypeElement s : sups) {
                String sb = bin(s);
                boolean src = a.sourceTypeBinaries.contains(sb);
                for (ExecutableElement sm : declaredMethods(s)) {
                    if (!sm.getSimpleName().contentEquals(mname)) continue;
                    nameMatches = true;
                    boolean isOv = false;
                    try {
                        boolean mStatic = mods.contains(Modifier.STATIC);
                        boolean sStatic = sm.getModifiers().contains(Modifier.STATIC);
                        if (mStatic && sStatic) {
                            isOv = run.elements.hides(ee, sm);
                        } else if (sm.getKind() == ElementKind.METHOD) {
                            isOv = run.elements.overrides(ee, sm, owner);
                        }
                    } catch (RuntimeException ex) {
                        // ignore
                    }
                    if (isOv) {
                        String id = sb + "#" + sm.getSimpleName() + methodDescriptor(sm, run.types, run.elements);
                        overrides.add(id);
                        if (src) overridesSource = true;
                        else {
                            overridesExternal = true;
                            if (sb.equals("java.lang.Object")) overridesObject = true;
                        }
                    }
                }
            }
        }
        d.flags.put("overrides", capList(overrides, 12));
        d.flags.put("overrideCount", overrides.size());
        d.flags.put("overridesExternal", overridesExternal);
        d.flags.put("overridesObject", overridesObject);
        d.flags.put("overridesSource", overridesSource);
        List<String> srcKeys = new ArrayList<String>();
        for (String id : overrides) {
            String tk = "M:" + id;
            if (a.byKey.containsKey(tk)) srcKeys.add(tk);
        }
        d.flags.put("overridesSourceKeys", capList(srcKeys, 12));
        d.flags.put("nameMatchesSupertypeMethod", nameMatches);
        d.flags.put("isSerializationName", SERIALIZATION_METHOD_NAMES.contains(d.name));
    }

    static final Set<String> SERIALIZATION_METHOD_NAMES = new HashSet<String>(Arrays.asList(
        "readObject", "writeObject", "readResolve", "writeReplace", "readExternal",
        "writeExternal", "readObjectNoData", "writeObjectNoData", "validateObject", "serialVersionUID"));

    static final Set<String> SERIALIZATION_FIELD_NAMES = new HashSet<String>(Arrays.asList(
        "serialVersionUID", "serialPersistentFields"));

    static void flagField(Decl d) {
        VariableElement ve = (VariableElement) d.element;
        Set<Modifier> mods = ve.getModifiers();
        d.flags.put("modifiers", modList(mods));
        d.flags.put("isPublic", mods.contains(Modifier.PUBLIC));
        d.flags.put("isProtected", mods.contains(Modifier.PROTECTED));
        d.flags.put("isPrivate", mods.contains(Modifier.PRIVATE));
        d.flags.put("isStatic", mods.contains(Modifier.STATIC));
        d.flags.put("isFinal", mods.contains(Modifier.FINAL));
        d.flags.put("isTransient", mods.contains(Modifier.TRANSIENT));
        d.flags.put("isVolatile", mods.contains(Modifier.VOLATILE));
        d.flags.put("isEnumConstant", ve.getKind() == ElementKind.ENUM_CONSTANT);
        List<String> anns = annotationNames(ve);
        d.flags.put("annotations", anns);
        boolean serName = false, expose = false;
        String serValue = null;
        for (AnnotationMirror am : ve.getAnnotationMirrors()) {
            String at = am.getAnnotationType().toString();
            if (at.endsWith(".SerializedName") || at.equals("SerializedName")) {
                serName = true;
                for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> ev
                        : am.getElementValues().entrySet()) {
                    if (ev.getKey().getSimpleName().contentEquals("value")) {
                        Object v = ev.getValue().getValue();
                        if (v instanceof String) serValue = (String) v;
                    }
                }
            }
            if (at.endsWith(".Expose") || at.equals("Expose")) expose = true;
        }
        d.flags.put("hasSerializedName", serName);
        d.flags.put("serializedNameValue", serValue);
        d.flags.put("serializedNameEqualsFieldName", serValue != null && serValue.equals(d.name));
        d.flags.put("hasExpose", expose);
        d.flags.put("isSerialVersionUID", d.name.equals("serialVersionUID"));
        d.flags.put("serializationName", SERIALIZATION_FIELD_NAMES.contains(d.name));
        // owner info
        Element enc = ve.getEnclosingElement();
        boolean ownerSer = false;
        boolean ownerExtHierarchy = false;
        boolean hides = false;
        boolean sameName = false;
        if (enc instanceof TypeElement) {
            TypeElement ot = (TypeElement) enc;
            Decl od = a.byElement.get(ot);
            if (od != null) {
                ownerSer = Boolean.TRUE.equals(od.flags.get("serializable"));
                ownerExtHierarchy = Boolean.TRUE.equals(od.flags.get("hasExternalSupertype"));
                for (TypeElement s : supertypes(ot)) {
                    for (Element se : s.getEnclosedElements()) {
                        if ((se.getKind() == ElementKind.FIELD || se.getKind() == ElementKind.ENUM_CONSTANT)
                                && se.getSimpleName().contentEquals(d.name)) {
                            sameName = true;
                            boolean h;
                            try { h = run.elements.hides(ve, se); } catch (RuntimeException ex) { h = false; }
                            if (h) hides = true;
                        }
                    }
                }
            }
        }
        d.flags.put("inSerializableClass", ownerSer);
        d.flags.put("ownerHasExternalSupertype", ownerExtHierarchy);
        d.flags.put("hidesSupertypeField", hides);
        d.flags.put("sameNameFieldInSupertype", sameName);
    }

    static void flagLocal(Decl d) {
        d.flags.put("annotations", Collections.emptyList());
        String name = d.name;
        boolean shadowsField = false;
        boolean shadowsTP = false;
        if (d.kind.equals("TYPE_PARAMETER")) {
            d.flags.put("shadowsField", false);
            d.flags.put("shadowsTypeParam", false);
            d.flags.put("ownerBinary", "");
            return;
        }
        String ownerBinary = null;
        if (d.ownerKey.startsWith("T:")) ownerBinary = d.ownerKey.substring(2);
        else if (d.ownerKey.startsWith("M:") || d.ownerKey.startsWith("C:")) {
            int i = d.ownerKey.indexOf('#');
            if (i > 2) ownerBinary = d.ownerKey.substring(2, i);
        }
        if (ownerBinary != null) {
            if (allFieldNames(ownerBinary).contains(name)) shadowsField = true;
            Set<String> ctps = tpNamesByOwner.get("T:" + ownerBinary);
            if (ctps != null && ctps.contains(name)) shadowsTP = true;
        }
        Set<String> mtps = tpNamesByOwner.get(d.ownerKey);
        if (mtps != null && mtps.contains(name)) shadowsTP = true;
        d.flags.put("shadowsField", shadowsField);
        d.flags.put("shadowsTypeParam", shadowsTP);
        d.flags.put("ownerBinary", ownerBinary == null ? "" : ownerBinary);
    }

    static Set<String> allFieldNames(String ownerBinary) {
        Set<String> c = allFieldsCache.get(ownerBinary);
        if (c != null) return c;
        Set<String> names = new HashSet<String>();
        collectFieldNames(ownerBinary, names, new HashSet<String>());
        allFieldsCache.put(ownerBinary, names);
        return names;
    }

    static void collectFieldNames(String ownerBinary, Set<String> out, Set<String> seen) {
        if (!seen.add(ownerBinary)) return;
        Set<String> f = fieldNamesByOwner.get(ownerBinary);
        if (f != null) out.addAll(f);
        Decl td = a.byKey.get("T:" + ownerBinary);
        if (td != null) {
            for (TypeElement s : supertypes((TypeElement) td.element)) {
                collectFieldNames(bin(s), out, seen);
            }
        }
    }

    static void genericFlags(List<Decl> typeDecls) {
        Map<String, List<Decl>> simpleIndex = new HashMap<String, List<Decl>>();
        Map<String, List<Decl>> fqnIndex = new HashMap<String, List<Decl>>();
        for (Decl d : a.decls) {
            if (d.name == null || d.name.isEmpty()) continue;
            if (d.kind.equals("TYPE_PARAMETER") || d.kind.equals("PARAMETER")
                    || d.kind.equals("LOCAL_VARIABLE") || d.kind.equals("EXCEPTION_PARAMETER")
                    || d.kind.equals("RESOURCE_VARIABLE")) {
                // only index locals when they are long enough to be distinctive
                if (d.name.length() < 4) continue;
            } else if (d.kind.equals("FIELD") || d.kind.equals("ENUM_CONSTANT") || d.kind.equals("METHOD")) {
                if (d.name.length() < 4) continue;
            }
            List<Decl> l = simpleIndex.get(d.name);
            if (l == null) { l = new ArrayList<Decl>(); simpleIndex.put(d.name, l); }
            l.add(d);
            if (d.key.startsWith("T:")) {
                List<Decl> l2 = fqnIndex.get(d.binaryName);
                if (l2 == null) { l2 = new ArrayList<Decl>(); fqnIndex.put(d.binaryName, l2); }
                l2.add(d);
                Object qn = d.flags.get("qualifiedName");
                if (qn instanceof String && !((String) qn).isEmpty()) {
                    List<Decl> l3 = fqnIndex.get((String) qn);
                    if (l3 == null) { l3 = new ArrayList<Decl>(); fqnIndex.put((String) qn, l3); }
                    l3.add(d);
                }
            }
        }
        for (StrLit lit : a.stringLiterals) {
            String v = lit.value;
            List<Decl> hits = simpleIndex.get(v);
            if (hits != null) {
                for (Decl d : hits) addHit(d, lit, 0);
            }
            if (v.length() > "zeroday.".length() && (v.startsWith("zeroday."))) {
                List<Decl> fh = fqnIndex.get(v);
                if (fh != null) for (Decl d : fh) addHit(d, lit, 1);
            }
        }
        // reflection argument hits
        for (ReflectionSite s : a.reflectionSites) {
            for (String arg : s.args) {
                if (!arg.startsWith("S:")) continue;
                String v = arg.substring(2);
                List<Decl> hits = simpleIndex.get(v);
                if (hits != null) {
                    for (Decl d : hits) addReflHit(d, s.start);
                }
                if (v.startsWith("zeroday.")) {
                    List<Decl> fh = fqnIndex.get(v);
                    if (fh != null) for (Decl d : fh) addReflHit(d, s.start);
                }
            }
        }
        for (Decl d : a.decls) {
            List<int[]> hs = literalHits.get(d.key);
            int cnt = hs == null ? 0 : hs.size();
            d.flags.put("literalNameHitCount", cnt);
            d.flags.put("nameInStringLiterals", cnt > 0);
            List<int[]> rs = reflectionHits.get(d.key);
            d.flags.put("reflectionNameHitCount", rs == null ? 0 : rs.size());
            d.flags.put("nameInReflectionArgs", rs != null && !rs.isEmpty());
            d.flags.put("looksPlaceholder", d.name.matches("^(var|param|val|arg)\\d+$"));
            d.flags.put("looksObfuscatedHeuristic", looksObfuscated(d.name));
            d.flags.put("nameEqualsJavaLangType", isJavaLangType(d.name));
        }
    }

    static boolean isJavaLangType(String name) {
        if (name == null || name.isEmpty()) return false;
        Boolean c = javaLangCache.get(name);
        if (c != null) return c.booleanValue();
        boolean r;
        try {
            r = run.elements.getTypeElement("java.lang." + name) != null;
        } catch (RuntimeException e) {
            r = false;
        }
        javaLangCache.put(name, Boolean.valueOf(r));
        return r;
    }

    static boolean looksObfuscated(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.matches("^(var|param|val|arg)\\d+$")) return true;
        if (name.matches("^[a-zA-Z]{1,2}\\d*$")) return true;
        if (name.length() <= 3) return true;
        boolean hasDigit = false, hasLower = false, hasUpper = false, hasVowel = false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isDigit(c)) hasDigit = true;
            if (Character.isLowerCase(c)) hasLower = true;
            if (Character.isUpperCase(c)) hasUpper = true;
            if ("aeiouAEIOU".indexOf(c) >= 0) hasVowel = true;
        }
        if (hasDigit) return true;
        if (name.length() >= 5 && !hasVowel) return true;
        if (name.length() <= 4) return true;
        return false;
    }

    static void addHit(Decl d, StrLit lit, int kind) {
        List<int[]> l = literalHits.get(d.key);
        if (l == null) { l = new ArrayList<int[]>(); literalHits.put(d.key, l); }
        l.add(new int[]{lit.fileIdx, lit.start, kind});
    }

    static void addReflHit(Decl d, int sitePos) {
        List<int[]> l = reflectionHits.get(d.key);
        if (l == null) { l = new ArrayList<int[]>(); reflectionHits.put(d.key, l); }
        l.add(new int[]{-1, sitePos, 0});
    }

    // ------------------------------------------------------------------ output

    static void writeOutputs(Path out, Config cfg, long t0) throws IOException {
        // files.tsv
        StringBuilder ft = new StringBuilder();
        for (int i = 0; i < a.run.relPaths.size(); i++) {
            String text = a.run.texts.get(i);
            int lines = 1;
            for (int k = 0; k < text.length(); k++) if (text.charAt(k) == '\n') lines++;
            ft.append(i).append('\t').append(a.run.relPaths.get(i)).append('\t')
              .append(text.length()).append('\t').append(lines).append('\n');
        }
        Files.write(out.resolve("files.tsv"), ft.toString().getBytes(StandardCharsets.UTF_8));

        // symbols.jsonl
        BufferedWriter w = Files.newBufferedWriter(out.resolve("symbols.jsonl"), StandardCharsets.UTF_8);
        for (Decl d : a.decls) {
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("uid", d.uid);
            m.put("key", d.key);
            m.put("kind", d.kind);
            m.put("name", d.name);
            m.put("sourceName", d.sourceName);
            m.put("file", d.file);
            m.put("line", d.line);
            m.put("col", d.col);
            m.put("nameStart", d.nameStart);
            m.put("nameEnd", d.nameEnd);
            m.put("declStart", d.declStart);
            m.put("declEnd", d.declEnd);
            m.put("ordinal", d.ordinal);
            m.put("ownerKey", d.ownerKey);
            m.put("ownerBinary", d.ownerBinary);
            m.put("binaryName", d.binaryName);
            m.put("desc", d.desc);
            m.put("refCount", d.refCount);
            List<Object> refs = new ArrayList<Object>(d.refs.size());
            for (int[] r : d.refs) refs.add(r);
            m.put("refs", refs);
            for (Map.Entry<String, Object> e : d.flags.entrySet()) {
                if (!m.containsKey(e.getKey())) m.put(e.getKey(), e.getValue());
            }
            w.write(toJson(m));
            w.write("\n");
        }
        w.close();

        // string_name_hits.jsonl
        w = Files.newBufferedWriter(out.resolve("string_name_hits.jsonl"), StandardCharsets.UTF_8);
        Map<String, Decl> kd = a.byKey;
        int hitCount = 0;
        for (Decl d : a.decls) {
            List<int[]> hs = literalHits.get(d.key);
            if (hs == null) continue;
            for (int[] h : hs) {
                LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("key", d.key);
                m.put("name", d.name);
                m.put("kind", d.kind);
                m.put("file", a.run.relPaths.get(h[0]));
                m.put("pos", h[1]);
                m.put("hitKind", h[2] == 0 ? "simple" : (h[2] == 1 ? "fqn" : "other"));
                m.put("literal", a.stringLiterals.get(litIndexFor(h[0], h[1])));
                w.write(toJson(m));
                w.write("\n");
                hitCount++;
            }
        }
        w.close();

        // reflection_sites.jsonl
        w = Files.newBufferedWriter(out.resolve("reflection_sites.jsonl"), StandardCharsets.UTF_8);
        for (ReflectionSite s : a.reflectionSites) {
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("file", a.run.relPaths.get(s.fileIdx));
            m.put("line", lineOf(s.fileIdx, s.start));
            m.put("pos", s.start);
            m.put("api", s.api);
            m.put("receiver", s.receiver);
            m.put("args", s.args);
            w.write(toJson(m));
            w.write("\n");
        }
        w.close();

        // unresolved_refs.jsonl
        w = Files.newBufferedWriter(out.resolve("unresolved_refs.jsonl"), StandardCharsets.UTF_8);
        for (String s : a.unresolvedSamples) {
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("sample", s);
            w.write(toJson(m));
            w.write("\n");
        }
        w.close();

        // javac_diagnostics.log
        writeLines(out.resolve("javac_diagnostics.log"), a.diagnostics);

        // contract candidates + summary
        Map<String, Integer> reasonCounts = new TreeMap<String, Integer>();
        Map<String, Integer> bucketCounts = new TreeMap<String, Integer>();
        List<String> contracts = new ArrayList<String>();
        for (Decl d : a.decls) {
            List<String> reasons = new ArrayList<String>();
            boolean rn = d.kind.equals("METHOD") || d.kind.equals("CONSTRUCTOR");
            if (rn) {
                if (Boolean.TRUE.equals(d.flags.get("hasOverrideAnnotation"))) reasons.add("override_annotation");
                if (intv(d.flags.get("overrideCount")) > 0) reasons.add("overrides_supertype");
                if (Boolean.TRUE.equals(d.flags.get("overridesExternal"))) reasons.add("overrides_external");
                if (Boolean.TRUE.equals(d.flags.get("overridesObject"))) reasons.add("overrides_object_method");
                if (Boolean.TRUE.equals(d.flags.get("isNative"))) reasons.add("native_method");
                if (Boolean.TRUE.equals(d.flags.get("isMain"))) reasons.add("main_method");
                if (Boolean.TRUE.equals(d.flags.get("isSerializationName"))) reasons.add("serialization_method_name");
            }
            if (d.kind.equals("FIELD")) {
                if (Boolean.TRUE.equals(d.flags.get("serializationName"))) reasons.add("serialization_field_name");
                if (Boolean.TRUE.equals(d.flags.get("hasSerializedName"))) reasons.add("SerializedName_annotation");
                if (Boolean.TRUE.equals(d.flags.get("hasExpose"))) {
                    if (Boolean.TRUE.equals(d.flags.get("hasSerializedName"))) reasons.add("Expose_annotation");
                    else reasons.add("Expose_uses_field_name");
                }
                if (Boolean.TRUE.equals(d.flags.get("inSerializableClass")) && !Boolean.TRUE.equals(d.flags.get("isStatic"))
                        && !Boolean.TRUE.equals(d.flags.get("isTransient"))) reasons.add("serializable_instance_field");
                if (Boolean.TRUE.equals(d.flags.get("hidesSupertypeField"))) reasons.add("hides_supertype_field");
                if (Boolean.TRUE.equals(d.flags.get("sameNameFieldInSupertype"))) reasons.add("same_name_field_in_supertype");
            }
            if (d.kind.equals("ENUM_CONSTANT")) reasons.add("enum_constant");
            if (d.key.startsWith("T:")) {
                if (Boolean.TRUE.equals(d.flags.get("hasNativeMember"))) reasons.add("contains_native_method");
                if (Boolean.TRUE.equals(d.flags.get("hasExternalSupertype"))) reasons.add("has_external_supertype");
                if (d.name.indexOf('$') >= 0) reasons.add("dollar_in_type_name");
            }
            if (Boolean.TRUE.equals(d.flags.get("nameInReflectionArgs"))) reasons.add("name_in_reflection_args");
            if (Boolean.TRUE.equals(d.flags.get("nameInStringLiterals"))) reasons.add("name_in_string_literals");
            if (reasons.isEmpty()) continue;
            for (String r : reasons) {
                Integer c = reasonCounts.get(r);
                reasonCounts.put(r, c == null ? 1 : c + 1);
            }
            boolean hard = false;
            for (String r : reasons) {
                if (r.equals("name_in_string_literals") || r.equals("has_external_supertype")
                        || r.equals("dollar_in_type_name") || r.equals("Expose_annotation")
                        || r.equals("hides_supertype_field")
                        || r.equals("same_name_field_in_supertype")) continue;
                hard = true;
            }
            String bucket = hard ? "KEEP_CONTRACT_CANDIDATE" : "INFO_ONLY";
            Integer bc = bucketCounts.get(bucket);
            bucketCounts.put(bucket, bc == null ? 1 : bc + 1);
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("uid", d.uid);
            m.put("key", d.key);
            m.put("kind", d.kind);
            m.put("name", d.name);
            m.put("file", d.file);
            m.put("line", d.line);
            m.put("bucket", bucket);
            m.put("reasons", reasons);
            contracts.add(toJson(m));
        }
        writeLines(out.resolve("contract_candidates.jsonl"), contracts);

        // summary
        LinkedHashMap<String, Object> sum = new LinkedHashMap<String, Object>();
        sum.put("formatVersion", 1);
        sum.put("generatedAt", new Date().toString());
        sum.put("sourceRoot", cfg.srcDir.toString());
        sum.put("fileCount", a.run.cus.size());
        sum.put("symbolCount", a.decls.size());
        sum.put("javacDiagnosticErrors", a.diagnosticErrors);
        sum.put("javacDiagnosticsLog", "javac_diagnostics.log");
        sum.put("totalSourceRefs", a.totalRefs);
        sum.put("packageRefs", a.packageRefs);
        sum.put("externalRefs", a.externalRefs);
        sum.put("implicitRefs", a.implicitRefs);
        sum.put("unresolvedRefs", a.unresolvedRefs);
        sum.put("errorElementRefs", a.errorElementRefs);
        sum.put("distinctExternalSymbols", a.externalRefCounts.size());
        sum.put("stringLiteralCount", a.stringLiterals.size());
        sum.put("reflectionSiteCount", a.reflectionSites.size());
        sum.put("stringNameHitCount", hitCount);
        Map<String, Integer> kinds = new TreeMap<String, Integer>();
        for (Decl d : a.decls) {
            Integer c = kinds.get(d.kind);
            kinds.put(d.kind, c == null ? 1 : c + 1);
        }
        sum.put("symbolsByKind", kinds);
        Map<String, Integer> roles = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < ROLE_NAMES.length; i++) {
            if (a.refRoleCounts[i] > 0) roles.put(ROLE_NAMES[i], a.refRoleCounts[i]);
        }
        sum.put("refsByRole", roles);
        sum.put("roleCodes", roleCodeMap());
        sum.put("contractReasonCounts", reasonCounts);
        sum.put("contractBucketCounts", bucketCounts);
        sum.put("contractCandidateCount", contracts.size());

        // structural counts
        int top = 0, nestedMember = 0, localCls = 0, anon = 0, dollarType = 0, enumT = 0, ifaceT = 0, annT = 0;
        for (Decl d : a.decls) {
            if (!d.key.startsWith("T:")) continue;
            if (Boolean.TRUE.equals(d.flags.get("isTopLevel"))) top++;
            if (Boolean.TRUE.equals(d.flags.get("isNested"))) nestedMember++;
            if (Boolean.TRUE.equals(d.flags.get("isLocal"))) localCls++;
            if (Boolean.TRUE.equals(d.flags.get("isAnonymous"))) anon++;
            if (Boolean.TRUE.equals(d.flags.get("hasDollarInName"))) dollarType++;
            if (Boolean.TRUE.equals(d.flags.get("isEnum"))) enumT++;
            if (Boolean.TRUE.equals(d.flags.get("isInterface"))) ifaceT++;
            if (Boolean.TRUE.equals(d.flags.get("isAnnotation"))) annT++;
        }
        Map<String, Object> struct = new LinkedHashMap<String, Object>();
        struct.put("typesTopLevel", top);
        struct.put("typesNestedMember", nestedMember);
        struct.put("typesLocal", localCls);
        struct.put("typesAnonymous", anon);
        struct.put("typesWithDollarInName", dollarType);
        struct.put("enums", enumT);
        struct.put("interfaces", ifaceT);
        struct.put("annotations", annT);
        int obf = 0, placeholder = 0, javaLang = 0, shadowField = 0, shadowTP = 0;
        for (Decl d : a.decls) {
            if (Boolean.TRUE.equals(d.flags.get("looksObfuscatedHeuristic"))) obf++;
            if (Boolean.TRUE.equals(d.flags.get("looksPlaceholder"))) placeholder++;
            if (Boolean.TRUE.equals(d.flags.get("nameEqualsJavaLangType"))) javaLang++;
            if (Boolean.TRUE.equals(d.flags.get("shadowsField"))) shadowField++;
            if (Boolean.TRUE.equals(d.flags.get("shadowsTypeParam"))) shadowTP++;
        }
        struct.put("looksObfuscatedHeuristic", obf);
        struct.put("looksPlaceholder", placeholder);
        struct.put("nameEqualsJavaLangType", javaLang);
        struct.put("shadowsField", shadowField);
        struct.put("shadowsTypeParam", shadowTP);
        Map<String, Integer> zeroByKind = new TreeMap<String, Integer>();
        Map<String, Integer> refByKind = new TreeMap<String, Integer>();
        for (Decl d : a.decls) {
            if (d.refCount == 0) {
                Integer c = zeroByKind.get(d.kind);
                zeroByKind.put(d.kind, c == null ? 1 : c + 1);
            } else {
                Integer c = refByKind.get(d.kind);
                refByKind.put(d.kind, c == null ? 1 : c + 1);
            }
        }
        struct.put("symbolsWithZeroRefsByKind", zeroByKind);
        struct.put("symbolsWithRefsByKind", refByKind);
        sum.put("structural", struct);

        // top external refs
        List<Map.Entry<String, Integer>> ext = new ArrayList<Map.Entry<String, Integer>>(a.externalRefCounts.entrySet());
        Collections.sort(ext, new Comparator<Map.Entry<String, Integer>>() {
            public int compare(Map.Entry<String, Integer> x, Map.Entry<String, Integer> y) {
                return y.getValue().compareTo(x.getValue());
            }
        });
        List<Object> extTop = new ArrayList<Object>();
        for (int i = 0; i < ext.size() && i < 100; i++) {
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", ext.get(i).getKey());
            m.put("count", ext.get(i).getValue());
            extTop.add(m);
        }
        sum.put("externalRefsTop", extTop);
        List<Object> unTop = new ArrayList<Object>();
        List<Map.Entry<String, Integer>> un = new ArrayList<Map.Entry<String, Integer>>(a.unresolvedRefCounts.entrySet());
        un.sort(new Comparator<Map.Entry<String, Integer>>() {
            public int compare(Map.Entry<String, Integer> x, Map.Entry<String, Integer> y) {
                return y.getValue().compareTo(x.getValue());
            }
        });
        for (int i = 0; i < un.size() && i < 50; i++) {
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("name", un.get(i).getKey());
            m.put("count", un.get(i).getValue());
            unTop.add(m);
        }
        sum.put("unresolvedTop", unTop);
        sum.put("unresolvedSamples", a.unresolvedSamples.subList(0, Math.min(20, a.unresolvedSamples.size())));
        Files.write(out.resolve("summary.json"), toJson(sum).getBytes(StandardCharsets.UTF_8));

        // classpath + analysis config
        Files.write(out.resolve("classpath.txt"), run.classpath.getBytes(StandardCharsets.UTF_8));
        LinkedHashMap<String, Object> acfg = new LinkedHashMap<String, Object>();
        acfg.put("src", cfg.srcDir.toString());
        acfg.put("template", cfg.template.toString());
        acfg.put("unsynth", cfg.unsynth.toString());
        acfg.put("sdk", cfg.sdk.toString());
        acfg.put("fileCount", a.run.cus.size());
        acfg.put("seconds", (System.currentTimeMillis() - t0) / 1000.0);
        Files.write(out.resolve("analysis_config.json"), toJson(acfg).getBytes(StandardCharsets.UTF_8));
    }

    static int litIndexFor(int fileIdx, int pos) {
        // linear scan is too slow; build lazily a map
        if (litIndex == null) {
            litIndex = new HashMap<String, Integer>();
            for (int i = 0; i < a.stringLiterals.size(); i++) {
                StrLit s = a.stringLiterals.get(i);
                litIndex.put(s.fileIdx + ":" + s.start, i);
            }
        }
        Integer i = litIndex.get(fileIdx + ":" + pos);
        return i == null ? 0 : i;
    }
    static Map<String, Integer> litIndex;

    static Map<String, Object> roleCodeMap() {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < ROLE_NAMES.length; i++) m.put(String.valueOf(i), ROLE_NAMES[i]);
        return m;
    }

    static int lineOf(int fileIdx, int pos) {
        try {
            CompilationUnitTree cu = a.run.cus.get(fileIdx);
            return (int) cu.getLineMap().getLineNumber(pos);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    static int intv(Object o) {
        return o instanceof Number ? ((Number) o).intValue() : 0;
    }

    static List<String> modList(Set<Modifier> mods) {
        List<String> l = new ArrayList<String>();
        for (Modifier m : mods) l.add(m.name().toLowerCase(Locale.ROOT));
        Collections.sort(l);
        return l;
    }

    static List<String> annotationNames(Element e) {
        List<String> out = new ArrayList<String>();
        try {
            for (AnnotationMirror am : e.getAnnotationMirrors()) {
                try {
                    Element ae = am.getAnnotationType().asElement();
                    if (ae instanceof TypeElement) out.add(bin((TypeElement) ae));
                    else out.add(am.getAnnotationType().toString());
                } catch (RuntimeException ex) {
                    out.add(am.getAnnotationType().toString());
                }
            }
        } catch (RuntimeException e2) {
            // ignore
        }
        return out;
    }

    static List<String> capList(List<String> in, int n) {
        if (in.size() <= n) return in;
        return new ArrayList<String>(in.subList(0, n));
    }

}
