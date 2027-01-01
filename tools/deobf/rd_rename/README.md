# rd_rename — javac-based symbol inventory, full renamer, and normalization audit

Status: **inventory + prototype + audit complete** on 2027-01-01. Real
`src/main/java/zeroday` was **not modified**. Only `work/deobf/rd/rename/`
and `tools/deobf/rd_rename/` were written.

Integrity check after the run: all 3,977 `src/main/java/zeroday/*.java` files
match `work/deobf/d01-rd-baseline-manifest.txt` (SHA-256, 0 mismatches); the 3
`org/openzeroday/shell` files were never passed to javac by these tools.

Tools use the **JDK 8 compiler Tree API** (`com.sun.source.*`, `JavacTask`,
`com.sun.tools.javac.tree.JCTree` for declaration-name positions) with the
same classpath derivation as `tools/deobf/verify_restored.py`
(41 Minecraft libs + ZeroDevelopSDK + `work/B02/ZeroDay_unsynth.jar`).

## Files

| file | purpose |
| --- | --- |
| `rd_rename_Core.java` | classpath builder, parse+attribute all files, declaration/reference model, stable keys, override-edge computation |
| `rd_rename_Inventory.java` | emits the machine-readable inventory + contract flags + candidate counts |
| `rd_rename_Apply.java` | full symbol-keyed renamer (mapping -> rewritten tree copy + file renames) |
| `rd_rename_Audit.java` | normalization audit: rebuild expected text from original inventory+mapping, byte-compare, re-analyze renamed tree, match declaration ordinals & reference histograms |
| `rd_rename_ValidateInventory.py` | independent consistency checker for the inventory (token ranges, counts, keys). Fails on tampered input |
| `rd_rename_Candidates.py` | turns inventory into `candidate_actions.jsonl` (KEEP_CONTRACT / KEEP_MEANINGFUL_HINT / RENAME_LIKELY) |
| `rd_rename_Probe.java` | small API probe used during design (not part of the pipeline) |

Build (JDK 8; `tools.jar` is needed by all Java tools):

```powershell
$jdk8 = 'C:\Program Files\Eclipse Adoptium\jdk-8.0.502.7-hotspot'
& "$jdk8\bin\javac.exe" -encoding UTF-8 -cp "$jdk8\lib\tools.jar" `
  -d work/deobf/rd/rename/classes `
  tools/deobf/rd_rename/rd_rename_Core.java `
  tools/deobf/rd_rename/rd_rename_Inventory.java `
  tools/deobf/rd_rename/rd_rename_Apply.java
& "$jdk8\bin\javac.exe" -encoding UTF-8 -cp "$jdk8\lib\tools.jar;work/deobf/rd/rename/classes" `
  -d work/deobf/rd/rename/classes tools/deobf/rd_rename/rd_rename_Audit.java
```

Run inventory (JDK 8, `-Xmx10g` recommended; measured ~50 s, 0 javac errors):

```powershell
& "$jdk8\bin\java.exe" -Xmx10g -cp "work/deobf/rd/rename/classes;$jdk8\lib\tools.jar" `
  rd_rename_Inventory --src src/main/java --out work/deobf/rd/rename `
  --include-prefix zeroday/ `
  --template work/B03/launch-template.txt `
  --unsynth work/B02/ZeroDay_unsynth.jar `
  --sdk work/B02/deps/ZeroDevelopSDK-1.3.0.jar
```

Validate inventory (measured ~49 s; exit 0 = consistent):

```powershell
python tools/deobf/rd_rename/rd_rename_ValidateInventory.py work/deobf/rd/rename --src-root src/main/java
```

Apply a mapping to a **copy** (output dir must not exist or be empty):

```powershell
& "$jdk8\bin\java.exe" -Xmx10g -cp "work/deobf/rd/rename/classes;$jdk8\lib\tools.jar" `
  rd_rename_Apply --src src/main/java `
  --out work/deobf/rd/rename/proto_src `
  --mapping work/deobf/rd/rename/proto_mapping.json `
  --report work/deobf/rd/rename/proto_apply_report.json `
  --include-prefix zeroday/ `
  --template work/B03/launch-template.txt `
  --unsynth work/B02/ZeroDay_unsynth.jar --sdk work/B02/deps/ZeroDevelopSDK-1.3.0.jar
```

Compile-check the copy (`verify_restored.py` supports `--src/--out`):

```powershell
python tools\deobf\verify_restored.py --src work/deobf/rd/rename/proto_src --out work/deobf/rd/rename/proto_build
```

Audit the copy (needs `mapping_effective.json`, written into the output tree by Apply):

```powershell
& "$jdk8\bin\java.exe" -Xmx10g -cp "work/deobf/rd/rename/classes;$jdk8\lib\tools.jar" `
  rd_rename_Audit --orig src/main/java --renamed work/deobf/rd/rename/proto_src `
  --effective work/deobf/rd/rename/proto_src/mapping_effective.json `
  --report work/deobf/rd/rename/proto_audit_report.json --include-prefix zeroday/ `
  --template work/B03/launch-template.txt `
  --unsynth work/B02/ZeroDay_unsynth.jar --sdk work/B02/deps/ZeroDevelopSDK-1.3.0.jar
```

`--include-prefix zeroday/` restricts analysis to the 3,977 restored zeroday
files. `src/main/java/org/openzeroday/shell` (3 files) is not analyzed and is
never modified. Note `--src src/main/java` is kept as the root so `relPath` is
`zeroday/Foo.java`; the extension only filters which files are passed to javac.

## Outputs (`work/deobf/rd/rename/`)

| file | contents |
| --- | --- |
| `files.tsv` | `index<TAB>relPath<TAB>charCount<TAB>lineCount` (3977 rows, sorted by relPath) |
| `symbols.jsonl` | one JSON object per declaration: `uid,key,kind,name,sourceName,file,line,col,nameStart,nameEnd,declStart,declEnd,ordinal,ownerKey,ownerBinary,binaryName,desc,refCount,refs[[fileIdx,start,end,roleCode],...]` + flags (below). ~400 MB |
| `summary.json` | totals, counts by kind / ref role, structural counts, contract reason counts, zero-ref counts, external/unresolved tops, role code table |
| `contract_candidates.jsonl` | one row per symbol with any contract reason: `uid,key,kind,name,file,line,bucket,reasons`; `bucket=KEEP_CONTRACT_CANDIDATE` (hard reasons) or `INFO_ONLY` |
| `string_name_hits.jsonl` | literal-string occurrences equal to a symbol simple name (len>=4) or type FQN/binary name (842 hits) |
| `reflection_sites.jsonl` | 58 `forName/getMethod/getDeclaredField/...` calls with receiver text and literal/non-literal args (currently mostly not literal because strings are still encrypted) |
| `unresolved_refs.jsonl` | 0 lines (no identifier reference failed to resolve) |
| `javac_diagnostics.log` | empty (0 diagnostics) |
| `classpath.txt`, `analysis_config.json` | exact classpath and run metadata |
| `validate_inventory.log`, `inventory_run.log` | commands' stdout |
| `candidate_actions.jsonl` | exported action buckets for mapping generation |
| `proto_mapping.json` | 43 explicitly mapped keys used for the prototype |
| `proto_apply_report.json`, `proto_apply.log` | Apply result (48 mapped decls, 486 edits, 71 files, 3 renames) |
| `proto_src/` | prototype copy (3,977 files; includes `mapping_effective.json`) |
| `proto_build/` | javac output of prototype (`rc 0`, `errors 0`, 3,977 files) |
| `proto_audit_report.json`, `proto_audit.log` | audit PASS: 3977/3977 texts equal, 486 changed tokens, 480,531 decls & 970,986 refs matched |
| `selftest_bad/` | tampered inventory used to prove the validator fails (exit 1) |
| `neg_contract_mapping.json`, `neg_contract_report.json` | negative Apply test: toString + native class mapping rejected, out dir not created |

## Symbol key format (snapshot keys)

Keys are computed from the names of the snapshot they were built on. After
applying a rename batch, **re-run Inventory** on the new tree to get keys for
the next batch. `uid` is a name-independent aid: `<relPath>#<declOrdinal>`,
where ordinal is source-order among all declarations in that file; rename-only
edits do not change it (file renames change `relPath`, so re-inventory anyway).

| kind | key |
| --- | --- |
| type (class/interface/enum/annotation) | `T:<binaryName>` e.g. `T:zeroday.A91K5`, `T:zeroday.A91K5$bx6phbR94oVNOQ` |
| field | `F:<ownerBinary>#<name>:<fieldDescriptor>` e.g. `F:zeroday.A91K5#AMwtKG:Ljava/util/List;` |
| enum constant | `E:<ownerBinary>#<name>:<fieldDescriptor>` |
| method | `M:<ownerBinary>#<name><methodDescriptor>` e.g. `M:zeroday.QNCOH2UIewVT175pHl#gMZV3AYRhqbS(D)V` (`methodDescriptor=(params)ret`) |
| constructor | `C:<ownerBinary>#<methodDescriptor>` e.g. `C:zeroday.A91K5#()V` |
| type parameter | `TP:<relFile>@<nameStart>:<name>` |
| parameter (incl. lambda params) | `P:<relFile>@<nameStart>:<name>` |
| local / catch / try-resource variable | `L:<relFile>@<nameStart>:<name>` |

`nameStart/nameEnd` are UTF-16 char offsets into the decoded source text
(preserve CRLF when reading; javac counts both chars). For constructors
`name` is `<init>` and `sourceName` is the class simple name; `nameStart..nameEnd`
points at the class-name token. For a top-level class whose name contains `$`
(e.g. `zeroday.a$b`), `binaryName`/`qualifiedName` are `zeroday.a$b` and the
simple name is the whole `a$b` (it is **not** a nested class in this tree).

`refs` role codes: `0 TYPE, 1 METHOD, 2 FIELD, 3 ENUM_CONST, 4 TYPEPARAM,
5 LOCAL, 6 PARAM, 7 CTOR_NEW, 8 CTOR_MREF (::new), 9 CTOR_THIS (this(...)),
10 CTOR_SUPER (super(...)), 11 IMPORT_TYPE`. Roles 8/9/10 point at keyword
tokens (`new`/`this`/`super`) and are never renamed. A `new Foo()` occurrence
counts as a TYPE ref (identifier `Foo`) plus a CTOR_NEW ref (constructor) at the
same token; edits dedupe. `this.x` records only the field ref for `x`;
`this` itself is not treated as a declared symbol.

## Inventory result (2027-01-01)

```
files=3977  javac errors=0  symbols=480,531  source refs=970,986
package-name parts=81,759  external refs=206,692 (3,691 distinct)
implicit=0  unresolved=0  error-element refs=0
string literals=11,620  reflection sites=58  string/name hits=842
```

| kind | count | kind | count |
| --- | ---: | --- | ---: |
| CLASS | 3,628 | INTERFACE | 226 |
| ENUM | 105 | ANNOTATION_TYPE | 1 |
| FIELD | 22,850 | ENUM_CONSTANT | 989 |
| METHOD | 35,154 | CONSTRUCTOR | 4,688 |
| PARAMETER | 67,161 | LOCAL_VARIABLE | 340,335 |
| EXCEPTION_PARAMETER | 5,271 | RESOURCE_VARIABLE | 6 |
| TYPE_PARAMETER | 117 | **total** | **480,531** |

Structural: 3,960 top-level types; **0 nested member, 0 local, 0 anonymous
classes** (all 1,085 `$` names are top-level classes with `$` in their simple
name, imported as `import zeroday.X$Y;` in 825 places); 105 enums, 226
interfaces, 1 annotation. 17 files are `// $VF: Couldn't be decompiled`
placeholders with no declarations (see below) — 3,977 - 17 = 3,960 types.

Refs by role: TYPE 115,725; METHOD 124,576; FIELD 110,009; ENUM_CONST 2,918;
TYPEPARAM 443; LOCAL 473,154; PARAM 129,452; CTOR_NEW 11,736; CTOR_THIS 280;
CTOR_SUPER 1,868; IMPORT_TYPE 825.

Zero-ref symbols: LOCAL 163,046/340,335; PARAM 19,307/67,161; METHOD
19,760/35,154; FIELD 6,716/22,850; CONSTRUCTOR 2,193/4,688; ENUM_CONSTANT
479/989; CLASS 604/3,628. (Many zero-ref methods are overrides called
virtually; do **not** treat zero refs as "safe to delete".)

### Contract flags / candidate counts

`contract_candidates.jsonl`: total 16,191 rows; hard **KEEP_CONTRACT_CANDIDATE
= 12,171**, INFO_ONLY = 4,020. Reason counts (a symbol can have several):

| reason | count | note |
| --- | ---: | --- |
| `overrides_external` | 1,375 | javac-computed override of external (JDK/Minecraft/SDK/Netty/Guava/Gson) method |
| `overrides_object_method` | 312 | subset of the above: `toString/hashCode/equals/...` |
| `overrides_supertype` | 11,028 | any override, including source-declared supertypes (source override groups: 1,907 groups / 11,680 members) |
| `native_method` | 20 | in 3 classes |
| `contains_native_method` | 3 | JNI binds class names → keep those class names |
| `enum_constant` | 989 | serialized/`valueOf`/switch name contract |
| `SerializedName_annotation` | 131 | Gson field name pinned by annotation value (field name itself may be renameable; inventory is conservative) |
| `Expose_annotation` | 129 | `@Expose` present (if no `@SerializedName`, Apply treats field name as JSON contract) |
| `serialization_field_name` / `serialization_method_name` | 0 | no `serialVersionUID`/`readObject` etc. found |
| `serializable_instance_field` | 0 | 149 types implement `Serializable`; no non-static non-transient fields flagged (verify if relying on this) |
| `hides_supertype_field` | 2,549 | field name exists in supertype and `Elements.hides` true; rename hazard, Apply rejects |
| `name_in_reflection_args` | 0 | no **literal** argument currently equals a source symbol name (strings not decrypted yet!) |
| `name_in_string_literals` | 122 | symbol simple name equals a literal (names ≥4); info only, noisy (`name`, `size`, ...) |
| `has_external_supertype` | 768 | types extending/implementing non-zeroday types (info) |
| `dollar_in_type_name` | 1,085 | top-level names containing `$` (info) |

`@Override` annotations: **0 in the whole tree** — contract detection cannot
rely on annotations; it uses `Elements.overrides` / `Elements.hides` on the
attributed symbols. `overridesExternal` was verified on samples
(`Comparable.compareTo`, `Runnable.run`, `GenericFutureListener.operationComplete`,
`Object.toString/...`).

`candidate_actions.jsonl` (heuristic): **RENAME_LIKELY 451,835**;
**KEEP_MEANINGFUL_HINT 16,525**; **KEEP_CONTRACT 12,171** (480,531 total).
`looksObfuscatedHeuristic` is true for 459,691 and `looksPlaceholder`
(`varN/paramN/...`) for 411,510 — purely heuristic; do not use as proof.

Other flags per symbol (in `symbols.jsonl`): `modifiers,isPublic,isProtected,
isPrivate,isStatic,isFinal,isAbstract,isNative,isSynchronized,isStrictfp,isDefault,
isVarArgs,isConstructor,isMain,annotations,hasOverrideAnnotation,overrideCount,
overrides[],overridesSource,overridesSourceKeys[],overridesExternal,overridesObject,
nameMatchesSupertypeMethod,overloadSiblingCount,isEnumConstant,hasSerializedName,
serializedNameValue,serializedNameEqualsFieldName,hasExpose,inSerializableClass,
ownerHasExternalSupertype,hidesSupertypeField,sameNameFieldInSupertype,
serializationName,isSerialVersionUID,isTopLevel,isNested,isLocal,isAnonymous,
nestingKind,hasDollarInName,superclass,interfaces,externalSupertypes[],
externalSupertypeCount,hasExternalSupertype,extendsExternal,implementsExternal,
serializable,externalizable,isFunctionalInterface,returnType,qualifiedName,
shadowsField,shadowsTypeParam,nameEqualsJavaLangType,literalNameHitCount,
nameInStringLiterals,reflectionNameHitCount,nameInReflectionArgs,
looksPlaceholder,looksObfuscatedHeuristic`.

## How identifier occurrences are found (and prototype evidence)

All decisions are made by **javac element identity** (`Trees.getElement(path)`),
then the element is looked up in the declaration map; positions are source
ranges. Declarations use `JCTree.pos` (name token; class `pos` is at the
`class/interface/enum` keyword, so the name is found by scanning forward; anon
classes have no name). Synthetic trees (enum-constant initializers, implicit
`value=` in annotations, `super()` injected into implicit ctors, etc.) have
`endPos=-1` and are skipped. Observed/covered in the prototype:

* **class decls, type refs, extends/implements, generics, imports** – e.g.
  `T:zeroday.a1lW8d9wtnNoeG4Y$FTt7Q9r1X06urLY` → `PrototypeGenericBox`
  (146 refs in 5 files, incl. `import zeroday....$...;` → `import
  zeroday.PrototypeGenericBox;`); `A91K5` → `PrototypeBase` (extends refs in
  subclass files).
* **constructors** – `C:` keys are derived; name token = old class simple name;
  `new Foo()` has TYPE+CTOR_NEW refs at the same token (deduped), `this(...)`
  and `super(...)` are CTOR_THIS/CTOR_SUPER non-renamable refs (280/1,868),
  `Foo::new` is CTOR_MREF. Renaming a class auto-derives its 4,688 ctor keys
  (only those whose class is mapped) and edits ctor declarations/new refs.
* **methods & overloads** – `M:...#name(desc)ret`; MemberSelect end−name.length
  gives the name token; `obj.m()`, `Type.m()`, `super.m()`, method refs
  `Type::m`, static imports (none) and cross-file calls all resolve to the
  declaration element. Overloads are separate keys (`overloadSiblingCount`).
* **fields** – `obj.f`, `this.f`, `Type.STATIC`, static/unqualified, cross-file
  (e.g. `A91K5#AMwtKG` → `prototypeEntries`, 36 refs/9 files); enum constants
  are `E:` (synthetic duplicate refs skipped).
* **lambdas** – captured locals are ordinary symbol refs inside the lambda
  body; prototype renamed `var4/var5` (captured by `() -> {...}` in
  `IEQf...$FTt...java`), lambda-local `var3x/var4x`, param `var1/var2`.
* **shadowing** – type parameter `String` in
  `a1lW...$FTt...java <T, String>` is a `TP:` symbol (`3` refs) shadowing
  `java.lang.String`; renaming it to `PrototypeLabel` rewrites only the TP refs
  (`this.field = (PrototypeLabel) var3;`), explicit `java.lang.String` stays.
  It is the only `nameEqualsJavaLangType` symbol. 5 locals shadow fields
  (`shadowsField`), 0 others shadow type params. Apply's capture check rejects
  new names that already occur as identifier tokens in affected files unless
  the existing declaration(s) are mapped to the same name too.
* **annotations** – annotation type refs resolve; synthetic `value` identifier
  skipped. `@SerializedName("id")` values are never touched.
* **override/implementation groups** – `overridesSourceKeys` links a method to
  overridden source methods. Prototype mapped
  `M:zeroday.QNCOH2UIewVT175pHl#gMZV3AYRhqbS(D)V` → `prototypeSetScale`;
  Apply auto-propagated to `QNCOH2UIewVT175pHl885969` (same descriptor, 90
  refs) and reported `autoPropagatedOverrides=1`.

## Apply design & validation rules

Mapping file: flat JSON object `{"<key or uid>": "<newSimpleName>"}` or TSV
`key<TAB>newName[<TAB>note]` (# comments). New names are **simple names** for
all kinds (nested types: the inner simple name; current tree has none).

Apply (`rd_rename_Apply`):

1. Parse+attribute the src snapshot, resolve every mapping key (or uid), reject
   unknown/duplicate keys, invalid identifiers, Java keywords; anonymous/local
   type mapping rejected.
2. **Constructors**: `T:old -> New` automatically gives every `C:old#desc`
   → `New` (declaration token + `new`/`this`/`super` refs). Explicit `C:` keys
   are optional and must agree with the class simple name.
3. **Override groups**: union-find over `sourceOverridePairs` (javac
   `overrides`/`hides` between source methods). If any member is mapped, all
   members are forced to the same new name (auto-filled & reported). Conflicting
   targets are an error.
4. **Contract gate** (unless `--allow-contract`): rejects renaming
   * native methods; methods overriding any external supertype method
     (incl. `Object` → `toString/hashCode/equals`); `main`; serialization method
     names (`readObject/writeObject/...`);
   * enum constants; `serialVersionUID`/`serialPersistentFields`; non-static
     non-transient fields of `Serializable` types; `@Expose` fields without
     `@SerializedName`; fields that hide a supertype field; classes holding
     native methods (JNI binds class names).
   `@SerializedName`-pinned fields are allowed (JSON key is the annotation
   value); inventory still lists them as KEEP_CONTRACT conservatively. This
   gate is a safety net, **not** a replacement for the evidence ledger: it
   cannot see reflection strings, resources, protocol keys or external callers.
5. **Name-collision checks**: final binary names, output file names, fields per
   owner, method `name+paramsDescriptor` per owner, type params / locals /
   params per ownerKey; plus the conservative token-capture rule: the new name
   must not already be an identifier token in any file where the renamed symbol
   is declared or referenced, unless every declaration already having that name
   is mapped to the same new name. This is intentionally strict (it may reject
   an otherwise legal new name in a disjoint scope); rename it to a fresh name
   or relax only with a targeted scope-aware check.
6. **Edits**: only declaration name tokens and reference name tokens of mapped
   symbols; roles THIS/SUPER/`new` keyword skipped; same-range edits must have
   the same replacement; overlapping edits error. Every edit's old substring is
   checked against the expected old token before writing (the prototype's 486
   edits all verified). No literal/comment/whitespace/operator edits.
7. **File renames**: only for a mapped top-level type: old `Foo.java` →
   `<NewSimple>.java` (e.g. `nLZ...$lhwyrvlrbwuhvea.java` →
   `PrototypeLinkState.java`; `a1lW...$FTt...java` → `PrototypeGenericBox.java`;
   `A91K5.java` → `PrototypeBase.java`). Output dir must be new/empty.
8. Writes every file, `apply_report.json`, and `mapping_effective.json` (all
   final oldKey→newName incl. auto ctor/override entries; Audit consumes it).

## Prototype result (copy only)

`proto_mapping.json`: 43 explicit entries across 6 files → 48 mapped decls
(43 + 4 auto ctors + 1 auto-propagated override), **486 edits**, **71 files
changed**, **3 file renames**, **0 validation errors**; Apply 44 s.

* `verify_restored.py --src proto_src`: `rc 0 seconds 50.0 errors 0 files 3977`
* Audit: `AUDIT PASS files=3977 textsEqual=3977 changedTokens=486
  declsMatched=480531 refsMatched=970986 errors=0` (137 s)
  Every renamed file is byte-identical to the original with exactly the mapped
  identifier tokens replaced; all 480,531 declarations matched by file+ordinal
  with the same kinds, expected names, same ref counts and same per-role
  reference histograms. `proto_build/javac.log` has no errors.

Negative tests: `selftest_bad` (tampered nameStart) → validator exit 1 with
`decl token mismatch`; `neg_contract_mapping.json` mapping `A91K5.toString` and
native class `U91ACdkw` → Apply exit 1, `VALIDATION FAILED: 2 errors`
(`overrides_external:java.lang.Object#toString`, `contains_native_method`),
out dir not created.

## How to generate and run a full mapping

Full-tree apply has **not** been run yet; there is no full mapping. The
pipeline itself is exercised on the full 3,977-file tree for inventory, and the
Apply/Audit loops are linear (fixed an O(n²) pass; full-run Apply is expected
to take ~45–140 s with `-Xmx10g`). Suggested order:

1. **Finish string decryption first** (D01 step 1). Re-run Inventory afterwards
   so `reflection_sites.jsonl` shows literal `Class.forName`/`getMethod`/
   `getDeclaredField` args and `string_name_hits.jsonl` includes decrypted
   strings. Currently 58 reflection sites are mostly `a(...)`/`b(...)` calls
   (encrypted) — so `nameInReflectionArgs=0` does **not** mean reflection is
   safe. Do not rename anything whose name appears in a decrypted reflection/
   resource/JSON/protocol string unless the evidence proves it is unrelated.
2. Start from `candidate_actions.jsonl`: `KEEP_CONTRACT` (12,171) and
   `KEEP_MEANINGFUL_HINT` (16,525) stay unless you have evidence; work through
   `RENAME_LIKELY` (451,835; mostly 340,335 locals + 67,161 params). For
   E1/E2/E3 names, use naming evidence from modules/settings/runtime catalogs.
   For placeholders, generate mechanical scope names (e.g. per-method
   `arg0..`, `local0..`) and avoid names already appearing in affected files;
   Apply reports exact collisions and refuses to write.
3. Write a flat JSON or TSV mapping; apply to a fresh output dir (prefer a
   small batch first: classes → fields/methods/type params → locals/params).
   Since keys are snapshot-scoped, **re-run Inventory on the output tree** before
   the next batch (or build the whole mapping against the one baseline snapshot
   and apply in one shot).
4. Compile + Audit + Keep `apply_report.json` (`autoDerivedConstructors`,
   `autoPropagatedOverrides`, `fileRenames`). Audit expects
   `mapping_effective.json`.
5. Only after a clean compile + audit, sync to the real tree (separate step;
   not done here). `src/main/java/zeroday` is untouched by these tools.

## Known limits / risks

* **Full-tree Apply untested**; only the 43-entry prototype on a copy. Full
  mapping size will be large (hundreds of thousands of locals/params).
* **17 placeholder files** (`// $VF: Couldn't be decompiled`): no declarations,
  no symbols; cannot be renamed or audited by this tool. Their classes are
  absent from the rebuild; compile still 0 errors because nothing references
  them. Do not count them as renamed. Files with no types: see README note /
  `files.tsv` vs symbols (list in prior run logs: BonyE44901080280, I9rmbqywf,
  I9rmbqywf98155, KLL6JdB, KLL6JdB35315, MkfF8Hhvid235927654460724,
  PtFHkrkjduaxmolf, VDytjhOAb, bvv, jUhacqP4lQ2uFU8LJX3ev87klw3, o8PvWO6vkYqqWpJg4,
  pB1pKBMX4B8miarvtqnwgyi, ugpsascivk, veB5s6raJu1jeenwqtgzqovjcw,
  yznnvnfbjlxnmfdjgfASbGtC, zURDaX, zsqdlqpedberpzdxgv).
* **All types are top-level**; 1,085 names contain `$` and 825 imports use
  `zeroday.X$Y`. `$` is a legal identifier char in a top-level simple name, not
  a nesting separator here. Renaming to a name without `$` works (prototype
  renamed 3 such classes); renaming to a name that still looks nested is fine
  too as long as file/ctor/refs follow. `A91K5$a...` subclasses are independent
  top-level classes, not nested members.
* **No `@Override` annotations**; contract relies on javac override resolution.
  `overrides_external` is computed against the supplied classpath; if the
  classpath differs (or Minecraft/SDK jars change), contract flags can change.
* **Reflection is unresolved until strings are decrypted.** `string_name_hits`
  is noisy (method `name` etc.). `@SerializedName` values are never touched,
  but serialization/reflection behavior cannot be proven by javac; preserve
  evidence-backed KEEP_CONTRACT names.
* **Strict capture check** rejects any new name already used as an identifier
  in an affected file (unless all declarations with that name map to it).
  This prevents shadowing/capture bugs but blocks many short/common names;
  generating fresh names for locals/params is the practical route.
* **Forced override groups**: mapping one method in a source override group
  forces all 1,907 groups' members (11,680 methods) to the same name; if the
  group also includes external overrides, the contract gate rejects it. Group
  target conflicts are errors.
* **`name_in_string_literals` / `nameInReflectionArgs`** are flags for humans;
  Apply does not re-check reflection strings at apply time (it has no decrypted
  literal index). The mapping author must consult the inventory/decrypted data.
* **`main`** count is 0 in zeroday; `VfCompat` / `LogSeverity` etc. are
  meaningful names (our additions/kept names) — rename only with care.
* **`$vfClinit$`** methods (one per class with a static block, 1 ref each) are
  internal calls; they are not flagged as contract and can be mapped like any
  method, but leaving them alone is harmless.
* **Behavior equivalence not claimed**: javac 0 errors + normalization audit
  prove the rename is symbol-consistent and text-preserving; they do not prove
  runtime behavior, especially reflection/serialization/JNI.
* Memory/time: `-Xmx10g`; `symbols.jsonl` ~400 MB; inventory ~50 s, Apply ~45 s,
  Audit ~137 s, verify ~50 s under current machine load. Keep `work/` ignored
  (never commit it).
