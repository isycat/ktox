package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.*
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import java.lang.reflect.Method
import kotlin.reflect.full.primaryConstructor
import java.lang.reflect.Modifier
import java.net.URLClassLoader
import java.util.jar.JarFile
import java.io.File as JFile

/**
 * The EMISSION-FREE resolution context for a source set: symbol lookup by simple name or FQN across
 * [allFiles] plus the compile classpath, receiver-scoped member selection, and the import/package-naive
 * FQN resolver the lookups use.
 *
 * This is the single home for source-symbol resolution — transpilers delegate here
 * ([KtFileTranspiler.resolveSymbol]), and the PSI lowering pass (rewritten-PSI-as-IR) uses it directly
 * with NO transpiler instance. Language modules never resolve: core resolves via this context and
 * rewrites/pushes finished results.
 *
 * @param file The primary Kotlin file being transpiled (import context for FQN resolution).
 * @param allFiles All Kotlin files in the current source set.
 */
class KtoxResolution(
    val file: KtFile,
    val allFiles: List<KtFile>,
) {
    companion object {
        /**
         * Stamped on classpath-derived MOCK declarations (created from reflected Method/Class
         * objects) with the declaring class's FQN. Lets the lowering distinguish a real source claim
         * from the Kotlin stdlib's own compiled declaration — a `kotlin.*` mock must never disqualify
         * the stdlib lowering that IS its implementation.
         */
        val CLASSPATH_ORIGIN: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.classpathOrigin")

        /** [receiverTypeDistance]'s answer for a declaration nowhere in the receiver's supertype chain. */
        private const val UNRELATED_DISTANCE = Int.MAX_VALUE

        /** Depth bound on every supertype/subtype walk here — a cycle in source would not terminate. */
        private const val MAX_SUPERTYPE_WALK = 32

        /** `Function0`…`FunctionN` and their reflective `KFunctionN` twins — how the oracle names a lambda. */
        private val FUNCTION_TYPE_NAME = Regex("""K?(?:Suspend)?Function\d+""")

        private val IS_CHECKED_NAMES: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Set<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.isCheckedNames")

        private val ARRAY_ACCESS_LOCAL_NAMES: org.jetbrains.kotlin.com.intellij.openapi.util.Key<Set<String>> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.arrayAccessLocalNames")

        /** On a receiver node the frontend typed nothing for: [getReceiverFqn]'s answer by the tree's shape. */
        private val RECEIVER_FQN_BY_SHAPE: org.jetbrains.kotlin.com.intellij.openapi.util.Key<String> =
            org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.receiverFqnByShape")

        /**
         * True when the call's arguments PROVE it targets a KClass overload: a `::class`
         * literal, or any argument whose RESOLVED type is kotlin.reflect.KClass — a
         * KClass-typed local/param/call result (`hasModifier(statusModifierClass(code))`).
         * The `::class` gate must use THIS, not the syntactic literal alone: kotlinc already
         * resolved such calls to the KClass extension (the native binding takes String, so it
         * could never apply), and re-routing them to the member feeds a class TABLE into the
         * engine API (pocket2 #126).
         */
        fun callProvesKClassArgument(args: List<org.jetbrains.kotlin.psi.ValueArgument>?): Boolean =
            args.orEmpty().any { arg ->
                val e = arg.getArgumentExpression() ?: return@any false
                e is org.jetbrains.kotlin.psi.KtClassLiteralExpression ||
                    KtoxAnalysis.typeFqnOf(e)?.removeSuffix("?") == "kotlin.reflect.KClass" ||
                    // A SYNTHESIZED argument is not in the analyzed tree, so the oracle answers null
                    // for it — the unbound-reference lowering's `{ r, a0: kotlin.reflect.KClass -> … }`
                    // failed this gate and handed a KClass-overload call straight back to the native
                    // member's rename, which is #213 again one shape along (#253). Its DECLARED type is
                    // the frontend's own answer, written into the tree for exactly this reason.
                    declaredKClassParameter(e)
            }

        /** The declared-type leg of [callProvesKClassArgument] — see its note on synthesized nodes. */
        private fun declaredKClassParameter(e: KtExpression): Boolean {
            val ref = e as? KtNameReferenceExpression ?: return false
            val declared = ref.resolveLocalVariableType(ref.getReferencedName()) ?: return false
            return declared.substringBefore('<').substringAfterLast('.').trim() == "KClass"
        }
    }

    /**
     * Import/package-naive FQN resolution: an explicit import ending in `.shortName` wins, else the
     * file's package prefixes it. (The classpath-aware variant lives in AnnotationUtil.resolveFqn; this
     * one intentionally keeps the historic symbol-lookup semantics.)
     */
    fun resolveFqn(
        shortName: String,
        file: KtFile,
    ): String? {
        for (import in file.writtenImportDirectives()) {
            val fqn = import.importedFqName?.asString() ?: continue
            if (fqn.endsWith(".$shortName") || fqn == shortName) {
                return fqn
            }
        }
        val pkg = file.packageFqName.asString()
        return if (pkg.isNotEmpty()) "$pkg.$shortName" else shortName
    }

    /**
     * The source symbol named [name] to use for a member access `receiver.name`, where [receiverFqn] is
     * the receiver's type. Matching purely by NAME can return a same-named member of an UNRELATED type —
     * the pick is therefore RECEIVER-SCOPED:
     * - the member whose enclosing class IS the receiver's type wins;
     * - else a top-level declaration (valid for any receiver);
     * - else, when the receiver is a resolvable CLASSPATH type, null — so `@NativeName` resolves on the
     *   receiver's classpath type BY FQN, never borrowing an unrelated source symbol;
     * - else (receiver type unresolvable, e.g. a val's FQN) the historic first match.
     */
    fun resolveSymbolForReceiver(
        name: String,
        receiverFqn: String?,
    ): KtNamedDeclaration? {
        val symbols = KtoxTiming.count("rsfr.resolveSymbols") { resolveSymbols(name) }
        if (symbols.isEmpty()) return KtoxTiming.count("rsfr.resolveSymbolFallback") { resolveSymbol(name) }
        // A PRIVATE class member is invisible outside its class: it cannot claim an access whose
        // receiver type is unknown or unrelated — Kotlin itself would never resolve to it. It
        // stays a candidate only for the receiver-SCOPED matches below (a `private val values`
        // in one class otherwise hijacked every `map.values` in the source set into a nil field
        // read, because eligibility died on the borrowed name).
        val unscoped = symbols.filterNot { it.isPrivateClassMember() }
        if (receiverFqn == null) return unscoped.firstOrNull()
        val receiverSimple = receiverFqn.substringAfterLast('.').substringBefore('<').trimEnd('?')
        symbols.firstOrNull { it.enclosingClassSimpleName() == receiverSimple }?.let { return it }
        // A COMPANION member reads through the OUTER class's name (`Registry.entries`), but its
        // enclosing class is "Companion" — so a same-named INSTANCE property of any other class
        // outclaimed it above and the receiver-scoped walk below never saw it: the companion read
        // degraded to a raw field index and its accessor never ran.
        symbols.firstOrNull { it.companionOwnerSimpleName() == receiverSimple }?.let { return it }
        // A KNOWN source receiver type scopes the pick to its SOURCE SUPERTYPE CLOSURE — a member
        // it inherits from a source base class is a legitimate match; a same-named member of an
        // UNRELATED class is not, whatever the receiver.
        val receiverClass = sourceClassByFqn(receiverFqn)
        if (receiverClass != null) {
            val closureNames = sourceSupertypeClosureNames(receiverClass)
            symbols.firstOrNull { it.enclosingClassSimpleName() in closureNames }?.let { return it }
            // Top-level candidates must be EXTENSIONS: a plain top-level function/property is
            // only callable BARE — accepting it for `receiver.name` left the extern member call
            // unrenamed (pocket2 #71: a KV script entry point fun removeModifierByName hijacked
            // unit.removeModifierByName, nil method at runtime).
            symbols.firstOrNull { it.enclosingClassSimpleName() == null && it.isExtensionCallable() }?.let { return it }
            // The receiver type is KNOWN and declares no such member anywhere in source — the
            // member lives on a CLASSPATH supertype; resolution proceeds there, never on an
            // unrelated source symbol (pocket2 #57: `ability.level = 1` on a source interface
            // extending BaseAbility hijacked by a plain `level` ctor val elsewhere).
            return null
        }
        // Same extension-only rule for the unknown-receiver path (see above).
        symbols.firstOrNull { it.enclosingClassSimpleName() == null && it.isExtensionCallable() }?.let { return it }
        if (forNameOrPropertyType(receiverFqn) != null) return null
        // Historic fallback for an unresolvable receiver TYPE keeps member candidates, but a
        // plain top-level declaration stays excluded — it can never be the target of a
        // qualified access (#71), and accepting it blocked the classpath rename fallback.
        return unscoped.firstOrNull { it.enclosingClassSimpleName() != null || it.isExtensionCallable() }
    }

    /** A private member of a class or object — unclaimable from outside its own class. */
    private fun KtNamedDeclaration.isPrivateClassMember(): Boolean =
        containingClassOrObject != null &&
            (this as? KtModifierListOwner)
                ?.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD) == true

    /** The OUTER class a companion member is read through (`Registry` for `Registry.entries`), or null. */
    private fun KtNamedDeclaration.companionOwnerSimpleName(): String? {
        val companion = containingClassOrObject as? org.jetbrains.kotlin.psi.KtObjectDeclaration ?: return null
        if (!companion.isCompanion()) return null
        return companion.containingClassOrObject?.name
    }

    /** Whether this declaration is an extension (fun/val/var with a receiver type). */
    private fun KtNamedDeclaration.isExtensionCallable(): Boolean =
        (this as? org.jetbrains.kotlin.psi.KtCallableDeclaration)?.receiverTypeReference != null

    /** The source class/interface a receiver FQN names, matched by FQN first, then simple name. */
    /**
     * Whether [receiver]'s own SOURCE class declares [name] as a plain property ([KtClassOrObject.declaresPlainProperty])
     * - the fact [KtoxLoweringPass.PLAIN_MEMBER_ACCESS] carries.
     */
    fun receiverDeclaresPlainProperty(
        receiver: KtExpression?,
        name: String,
        ownerClass: KtClassOrObject?,
    ): Boolean {
        val fqn = getReceiverFqn(receiver, ownerClass) ?: return false
        return declaresPlainProperty(fqn, name)
    }

    private val plainPropertyMemo = HashMap<Pair<String, String>, Boolean>()

    private val programEnumEntryMemo = HashMap<Pair<String, String>, Boolean>()

    /**
     * Whether [name] is an entry of the program's (not the host's) enum [fqn], asked once per (enum, name) in this file:
     * two classpath reflections that opened every property access of the module.
     */
    private fun isProgramEnumEntry(
        fqn: String,
        name: String,
    ): Boolean =
        programEnumEntryMemo.getOrPut(fqn to name) {
            KtoxTiming.count("resolution.isProgramEnumEntry.miss") { !isHostDeclaredEnum(fqn) && enumEntryNames(fqn).contains(name) }
        }

    /**
     * Whether the source class [fqn] names declares [name] as a plain property, asked once per (class, property) in this
     * file: the class's declarations were scanned for every qualified read of the module (pocket2: 33k reads, a few
     * hundred distinct pairs).
     */
    private fun declaresPlainProperty(
        fqn: String,
        name: String,
    ): Boolean =
        plainPropertyMemo.getOrPut(fqn to name) {
            KtoxTiming.count("resolution.declaresPlainProperty.miss") { sourceClassByFqn(fqn)?.declaresPlainProperty(name) == true }
        }

    /**
     * Whether this class itself declares [name] as a PLAIN property: a constructor `val`/`var` or a member property
     * with no accessor body, no delegate and no `@NativeName`, that nothing can answer differently - not an
     * `override` (whose face its supertype names), not `open` or `abstract` and not an interface member (an
     * implementor may answer it with a getter, and a read through the base type must reach that).
     */
    private fun KtClassOrObject.declaresPlainProperty(name: String): Boolean {
        if (this is KtClass && isInterface()) return false
        fun plain(declaration: org.jetbrains.kotlin.psi.KtModifierListOwner): Boolean =
            declaration.annotationEntries.none { it.shortName?.asString() == "NativeName" } &&
                !declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) &&
                !declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OPEN_KEYWORD) &&
                !declaration.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)
        primaryConstructor?.valueParameters?.firstOrNull { it.name == name }?.let { parameter ->
            return parameter.hasValOrVar() && plain(parameter)
        }
        declarations.filterIsInstance<KtProperty>().firstOrNull { it.name == name }?.let { property ->
            return plain(property) && property.getter == null && property.setter == null &&
                property.delegate == null && property.receiverTypeReference == null
        }
        return false
    }

    private fun sourceClassByFqn(receiverFqn: String): KtClassOrObject? {
        val normalized = receiverFqn.substringBefore('<').trimEnd('?')
        (symbolIndex.firstByFqn(normalized) as? KtClassOrObject)?.let { return it }
        val simple = normalized.substringAfterLast('.')
        return resolveSymbols(simple)
            .filterIsInstance<KtClassOrObject>()
            .firstOrNull { cls ->
                val pkg = cls.containingKtFile.packageFqName.asString()
                val fqn = if (pkg.isEmpty()) simple else "$pkg.$simple"
                fqn == normalized || !normalized.contains('.')
            }
    }

    /**
     * Whether Kotlin compares two values of [cls] STRUCTURALLY rather than by identity: a `data`
     * class (whose `equals` the compiler synthesizes) or any class whose SOURCE supertype closure
     * declares `override fun equals`.
     *
     * The single question behind both halves of the `==` defect: a data class's synthesized equality
     * and a hand-written override are the same fact seen from two sides, and an emitter that
     * dispatches one and not the other answers `==` differently for two classes that Kotlin treats
     * alike. The supertype walk is load-bearing too — `class Sub : Base()` where Base overrides
     * `equals` compares structurally in Kotlin, and the Sub call site is what names the comparer.
     *
     * The exclusions are the types with NO object identity to compare in the first place: an enum
     * entry erases to its wire value, a `value class` erases to its underlying value, and an
     * interface names no emitted class the comparer could hang off.
     */
    fun declaresStructuralEquality(cls: KtClass): Boolean {
        if (cls.isEnum() || cls.isInterface() || cls.isAnnotation()) return false
        if (cls.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD)) return false
        val seen = mutableSetOf<String>()
        fun walk(current: KtClassOrObject): Boolean {
            if (!seen.add(current.name ?: return false)) return false
            if (current is KtClass && current.isData()) return true
            // Only the OVERRIDE of `Any.equals(other: Any?)` is the equality `==` calls. A member such as
            // `fun equals(other: Word)` is an overload that only an explicit `a.equals(b)` reaches; counting it
            // made `==`, `!=` and every collection membership test answer through it where Kotlin compares
            // identity. `override` with one parameter can only be that signature: any other overrides nothing.
            val declaresEquals =
                current.body
                    ?.declarations
                    ?.filterIsInstance<KtNamedFunction>()
                    ?.any {
                        it.name == KotlinInfix.EQUALS &&
                            it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) &&
                            it.valueParameters.size == 1
                    } == true
            if (declaresEquals) return true
            return current.superTypeListEntries.any { entry ->
                val superName =
                    entry.typeReference
                        ?.text
                        ?.substringBefore('<')
                        ?.substringBefore('(')
                        ?.trim() ?: return@any false
                resolveSymbols(superName)
                    .filterIsInstance<KtClassOrObject>()
                    .firstOrNull()
                    ?.let { walk(it) } == true
            }
        }
        return walk(cls)
    }

    /**
     * The EMITTED name of the class whose structural comparer decides `==` between values typed
     * [fqn], or null when identity is the whole answer (a plain class, a stdlib type, an unresolved
     * type). Honours `@NativeName` on the class, because that is the name the comparer is emitted
     * under.
     */
    fun structuralEqualityClassName(fqn: String?): String? {
        val normalized = fqn?.substringBefore('<')?.trimEnd('?')?.trim() ?: return null
        tupleRuntimeClassName(normalized)?.let { return it }
        val cls = sourceClassByFqn(normalized) as? KtClass ?: return null
        if (!declaresStructuralEquality(cls)) return null
        return cls.nativeName() ?: cls.name
    }

    /**
     * Kotlin's tuple classes and the record `withIndex` answers, each with the runtime type lua and JS define for it -
     * a data class there as here.
     */
    private val TUPLE_RUNTIME_CLASSES: Map<String, String> =
        mapOf(
            "kotlin.Pair" to "ktox_Pair",
            "kotlin.Triple" to "ktox_Triple",
            "kotlin.collections.IndexedValue" to "ktox_IndexedValue",
        )

    /**
     * The runtime type that IS Kotlin's Pair or Triple in lua and JS, for [fqn] naming one, else null. The type
     * declares the structural equality Kotlin's data classes have (`ktox_Pair.__ktox_eq`, the same protocol a source
     * data class's emitted comparer follows), so a `==`, a list's contains/indexOf/distinct and a set's membership
     * read it through the general rule. Before it, a tuple was a bare array compared by identity, silently.
     */
    fun tupleRuntimeClassName(fqn: String?): String? {
        val normalized = fqn?.substringBefore('<')?.trimEnd('?')?.trim() ?: return null
        return TUPLE_RUNTIME_CLASSES[normalized]
    }

    /** Simple names of [cls] and every SOURCE class in its supertype closure (cycle-guarded). */
    private fun sourceSupertypeClosureNames(cls: KtClassOrObject): Set<String> {
        val names = mutableSetOf<String>()
        fun walk(current: KtClassOrObject) {
            val name = current.name ?: return
            if (!names.add(name)) return
            current.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .forEach { superName ->
                    resolveSymbols(superName)
                        .filterIsInstance<KtClassOrObject>()
                        .firstOrNull()
                        ?.let { walk(it) }
                }
        }
        walk(cls)
        return names
    }

    /**
     * The nearest CLASSPATH supertype FQN of the SOURCE type named by [receiverFqn], or null when
     * [receiverFqn] is not a source type or its supertype closure never leaves the source set.
     * A source interface refining an engine type (`interface PocketUnitAbility : BaseAbility`)
     * resolves its inherited engine members (`level` → `SetLevel`) against this root.
     */
    fun classpathSupertypeRoot(receiverFqn: String): String? {
        val cls = sourceClassByFqn(receiverFqn) ?: return null
        return classpathSupertypeRootOf(cls, mutableSetOf())
    }

    /**
     * The CLASSPATH extern type that a BARE call to [name] with [arity] arguments binds through when
     * it is written on the implicit `this` of the enclosing class [owner] — Kotlin's THIRD
     * implicit-receiver shape, after the scope-lambda receiver (#139) and the extension receiver
     * (#166). Null when the owner's own SOURCE chain declares the name (that member owns the call)
     * or when no compiled supertype declares it.
     *
     * This is the only route left for the shape: with no receiver expression there is no
     * [getReceiverFqn] to resolve against, so the rename used to be lent by a by-name scan over the
     * file's imports — deleted as unsound in #180, which silently un-renamed every inherited-panel
     * call written on `this` (pocket2 KTOX-ISSUES #182).
     *
     * Every compiled supertype is considered, not just the nearest root: a class can reach an extern
     * through more than one supertype, and this is the same set the lua emitter's own inherited-name
     * lookup walks — the two must not be able to disagree.
     *
     * Arity-gated so a same-named top-level function of a DIFFERENT signature keeps its own call;
     * the arity gate is relaxed only when NO source declaration anywhere carries the name, where
     * default/vararg parameters legitimately shift the JVM arity and nothing else could have
     * compiled.
     */
    fun implicitThisExternRoot(
        owner: KtClassOrObject,
        name: String,
        arity: Int,
    ): String? {
        if (sourceChainDeclaresFunction(owner, name, mutableSetOf())) return null
        val supertypes =
            owner.collectClasspathSupertypes { resolveSymbols(it).filterIsInstance<KtClassOrObject>().firstOrNull() }
        fun declaredIn(cls: Class<*>): List<Method> =
            (runCatching { cls.methods }.getOrNull() ?: emptyArray()).filter {
                !Modifier.isStatic(it.modifiers) && (it.name == name || it.name.startsWith("$name-"))
            }
        supertypes.firstOrNull { declaredIn(it).any { m -> m.parameterCount == arity } }?.let { return it.name }
        // Default/vararg parameters shift the JVM arity; with NO source declaration of the name
        // anywhere, the inherited member is the only thing the call could have compiled against.
        if (resolveSymbols(name).isNotEmpty()) return null
        return supertypes.firstOrNull { declaredIn(it).isNotEmpty() }?.name
    }

    /**
     * Whether a BARE reference to [name] inside the body of class [owner] binds an EXTENSION
     * declared on the owner's OWN type or any supertype — Kotlin's implicit `this` reaching an
     * extension member, the sibling of [implicitThisExternRoot]'s inherited-member route.
     *
     * The route was never wired, so every such reference emitted a receiverless GLOBAL: the read is
     * `nil` in every VM, indistinguishable from a legitimate global, which is how ten pocket2 sites
     * of ktox-dota-lib's `val ModifierLua.serverParent` shipped silently — the pokeball scale, the
     * bench/reserve normalization and Eviolite's stat grant all became dead code behind
     * `val parent = serverParent ?: return` (KTOX-ISSUES #185). #153 fixed this shape inside an
     * EXTENSION body and #182 fixed inherited-member CALLS; the extension member read from a CLASS
     * body is the cell both left open.
     *
     * [isCall] selects the FUNCTION half (arity-gated) from the PROPERTY half. Narrow by
     * construction: a MEMBER of the owner's own chain wins (Kotlin's rule), a same-named TOP-LEVEL
     * non-extension declaration keeps its own binding, and the extension's declared receiver must
     * POSITIVELY match the owner's type — through its classpath supertype ROOT for a published
     * library, since the module's own classes are never loadable on the transpiler classpath.
     */
    fun bareBindsOwnerExtension(
        owner: KtClassOrObject,
        name: String,
        isCall: Boolean,
        argCount: Int,
    ): Boolean {
        val ownerFqn = owner.fqName?.asString() ?: return false
        val symbols = resolveSymbols(name)
        // A same-named TOP-LEVEL non-extension declaration keeps its own binding: this rule only
        // ever claims a name that nothing else in scope could be naming.
        if (symbols.any {
                it is KtCallableDeclaration && it.receiverTypeReference == null && it.containingClassOrObject == null
            }
        ) {
            return false
        }
        // Kotlin resolves a MEMBER before any extension — the owner's own chain claims the name.
        if (isCall) {
            if (sourceChainDeclaresFunction(owner, name, mutableSetOf())) return false
            if (classpathSupertypesOf(owner).any { cls ->
                    (runCatching { cls.methods }.getOrNull() ?: emptyArray()).any { it.name == name }
                }
            ) {
                return false
            }
        } else if (receiverTypeDeclaresProperty(ownerFqn, name)) {
            return false
        }
        // A SOURCE extension whose declared receiver matches the owner's type or supertype chain.
        if (symbols.filterIsInstance<KtCallableDeclaration>().any { decl ->
                decl.receiverTypeReference != null &&
                    (if (isCall) decl is KtNamedFunction && decl.acceptsArgCount(argCount) else decl is KtProperty) &&
                    receiverMatchesExtensionReceiver(ownerFqn, decl)
            }
        ) {
            return true
        }
        // …then the IMPORTED COMPILED extension (a published library's `<File>Kt` facade static with
        // the receiver as its first parameter), matched through the owner's classpath supertype root.
        val rootFqn = classpathSupertypeRoot(ownerFqn) ?: return false
        if (!isCall) return resolveImportedExtensionPropertyGetterInfo(file, name, rootFqn) != null
        val rootClass = runCatching { forNameOrPropertyType(rootFqn) }.getOrNull() ?: return false
        return resolveTopLevelMethodsFromClasspath(file, name).any { m ->
            Modifier.isStatic(m.modifiers) &&
                m.parameterCount >= 1 &&
                argCount + 1 <= m.parameterCount &&
                m.parameterTypes[0].isAssignableFrom(rootClass)
        }
    }

    /**
     * Whether an EXTENSION PROPERTY named [name] is visible from this file at all — a source
     * declaration with a receiver, or a compiled `<File>Kt` facade getter taking exactly the
     * receiver (`static Foo getServerParent(ModifierLua)`). NO receiver matching: this is the
     * loudness gate for [KtoxLoweringPass], which must be able to say "the extension exists and we
     * failed to bind it" rather than shipping a nil global. A ZERO-parameter facade getter is a
     * plain top-level `val`, not an extension, and does not count.
     */
    fun visibleExtensionPropertyNamed(name: String): Boolean =
        resolveSymbols(name).any { it is KtProperty && it.receiverTypeReference != null } ||
            classpathExtensionPropertyExists(file, name)

    /** Whether any SOURCE declaration names [name] as a NON-extension callable (member or top-level). */
    fun sourceDeclaresNonExtensionCallable(name: String): Boolean =
        resolveSymbols(name).any { it is KtCallableDeclaration && it.receiverTypeReference == null }

    /** [collectClasspathSupertypes] with this resolution's source lookup. */
    private fun classpathSupertypesOf(owner: KtClassOrObject): List<Class<*>> =
        owner.collectClasspathSupertypes { resolveSymbols(it).filterIsInstance<KtClassOrObject>().firstOrNull() }

    /** Whether [argCount] arguments are applicable to this declaration (defaults may be omitted). */
    private fun KtNamedFunction.acceptsArgCount(argCount: Int): Boolean =
        argCount <= valueParameters.size && argCount >= valueParameters.count { it.defaultValue == null }

    /** True when [cls] or any of its SOURCE supertypes declares a member function named [name]. */
    private fun sourceChainDeclaresFunction(
        cls: KtClassOrObject,
        name: String,
        seen: MutableSet<String>,
    ): Boolean {
        if (!seen.add(cls.fqName?.asString() ?: cls.name ?: return false)) return false
        if (cls.body?.declarations?.filterIsInstance<KtNamedFunction>()?.any { it.name == name } == true) return true
        return cls.superTypeListEntries.any { entry ->
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim()
                    ?.trimEnd('?')
            val sourceSuper =
                superName?.let { resolveSymbols(it).filterIsInstance<KtClassOrObject>().firstOrNull() }
            sourceSuper != null && sourceChainDeclaresFunction(sourceSuper, name, seen)
        }
    }

    private fun classpathSupertypeRootOf(
        cls: KtClassOrObject,
        seen: MutableSet<String>,
    ): String? {
        for (entry in cls.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim() ?: continue
            if (!seen.add(superName)) continue
            val sourceSuper =
                resolveSymbols(superName)
                    .filterIsInstance<KtClassOrObject>()
                    .firstOrNull()
            if (sourceSuper != null) {
                classpathSupertypeRootOf(sourceSuper, seen)?.let { return it }
            } else {
                val fqn = resolveFqn(superName, cls.containingKtFile) ?: continue
                if (forNameOrPropertyType(fqn) != null) return fqn
            }
        }
        return null
    }

    /**
     * Source-side verdict for whether a 1-arg "constructor" call of [callee] is a TRANSPARENT
     * WRAPPER whose call must be replaced by its bare argument: a `value class`, a typealias
     * that (transitively) targets one, or a `fun interface` SAM construction.
     *
     * Returns `true` → unwrap; `false` → [callee] is a REAL source class (never unwrap);
     * `null` → [callee] is not a source class-like symbol, so the classpath decides.
     *
     * This verdict is authoritative over classpath inspection: project classes are usually NOT
     * loadable by the transpiler's classloader, and inferring "typealias" from a failed load
     * silently unwrapped real constructor calls (`PocketBoard(p)` → `p`).
     */
    fun transparentWrapperVerdict(
        callee: String,
        callFile: KtFile,
    ): Boolean? =
        when (val decl = sourceClassLike(callee, callFile)) {
            null -> null
            is KtTypeAlias -> typeAliasTargetIsTransparent(decl, depth = 0)
            is KtClass ->
                decl.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD) ||
                    (decl.isInterface() && decl.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.FUN_KEYWORD))
            else -> false
        }

    /**
     * The source class/object/typealias that a simple name refers to in [callFile]'s scope:
     * explicit import first (a classpath import — absent from the source index — returns null),
     * then the file's own package, then star imports.
     */
    private fun sourceClassLike(
        name: String,
        callFile: KtFile,
    ): KtNamedDeclaration? {
        val imported =
            callFile.writtenImportDirectives()
                .firstOrNull { !it.isAllUnder && it.importedFqName?.shortName()?.asString() == name }
                ?.importedFqName
                ?.asString()
        val candidate =
            if (imported != null) {
                symbolIndex.firstByFqn(imported)
            } else {
                val pkg = callFile.packageFqName.asString()
                symbolIndex.firstByFqn(if (pkg.isEmpty()) name else "$pkg.$name")
                    ?: callFile.writtenImportDirectives()
                        .filter { it.isAllUnder }
                        .firstNotNullOfOrNull { imp ->
                            imp.importedFqName?.asString()?.let { symbolIndex.firstByFqn("$it.$name") }
                        }
            }
        return candidate?.takeIf { it is KtClassOrObject || it is KtTypeAlias }
    }

    /**
     * Whether [alias]'s target type is a transparent wrapper: a (source or classpath) value class,
     * a `fun interface`/SAM interface, a function type, or — transitively — another such alias.
     * Unknown targets are NOT transparent (strict: never unwrap on missing evidence).
     */
    private fun typeAliasTargetIsTransparent(
        alias: KtTypeAlias,
        depth: Int,
    ): Boolean {
        if (depth > 8) return false
        val targetText = alias.getTypeReference()?.text ?: return false
        if (targetText.contains("->")) return true
        val targetName =
            targetText
                .substringBefore('<')
                .trim()
                .removeSuffix("?")
        val short = targetName.substringAfterLast('.')
        when (val sourceTarget = sourceClassLike(short, alias.containingKtFile)) {
            is KtTypeAlias -> return typeAliasTargetIsTransparent(sourceTarget, depth + 1)
            is KtClass ->
                return sourceTarget.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD) ||
                    (
                        sourceTarget.isInterface() &&
                            sourceTarget.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.FUN_KEYWORD)
                    )
            is KtClassOrObject -> return false
            else -> {}
        }
        val fqn = if (targetName.contains('.')) targetName else resolveFqn(short, alias.containingKtFile) ?: return false
        val cls = forNameOrPropertyType(fqn) ?: return false
        return cls.isInterface ||
            cls.methods.any { it.name == "constructor-impl" && Modifier.isStatic(it.modifiers) }
    }

    /**
     * The underlying-property name when [fqn] is a value class — SOURCE declarations first
     * (a source `value class EntityIndex(val value: Int)` erases exactly like a compiled one;
     * reads must unwrap consistently with the construction unwrap in
     * [transparentWrapperVerdict], or `EntityIndex(5)` erases to `5` while `.value` survives
     * as a dangling member read — pocket2 KTOX-ISSUES #44), then the compiled classpath.
     */
    fun resolveValueClassUnderlyingProperty(fqn: String): String? {
        val simple = fqn.substringAfterLast('.').trimEnd('?')
        val sourceValueClass =
            (listOfNotNull(symbolIndex.firstByFqn(fqn)) + resolveSymbols(simple))
                .filterIsInstance<KtClass>()
                .firstOrNull { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD) }
        if (sourceValueClass != null) {
            return sourceValueClass.primaryConstructor
                ?.valueParameters
                ?.singleOrNull { it.hasValOrVar() }
                ?.name
        }
        return valueClassUnderlyingProperty(fqn)
    }

    /**
     * Per-instance cache for [resolveSymbol] results.
     *
     * The allFiles PSI tree and the compile classpath are both fixed for the lifetime of a
     * single [KtFileTranspiler] instance, so the result for any given name is stable.
     * Memoizing eliminates repeated PSI traversals and — critically — eliminates repeated
     * JAR enumeration for symbols that appear more than once in the same source file
     * (e.g. a commonly-called function or a frequently-referenced class name).
     *
     * Uses [java.util.Optional] as the map value so that a successful `null` result
     * (symbol not found) can be distinguished from an absent entry.
     */
    private val resolveSymbolCache = HashMap<String, java.util.Optional<KtNamedDeclaration>>()

    /**
     * in the current compilation unit.
     *
     * Resolution is two-pass:
     * 1. **Short-name pass** — any top-level declaration, class member, or primary constructor
     *    parameter whose simple name equals [name].
     * 2. **FQN pass** — any declaration whose fully-qualified name (package + simple name)
     *    equals [name], enabling callers to pass FQNs for precise disambiguation.
     *
     * This is a pure PSI lookup; it does not consult the classpath.  For symbols that
     * originate from compiled dependencies, callers should fall back to classpath reflection
     * after this returns `null`.
     *
     * Lives in `KtFileTranspiler` (not in each language-module expression transpiler) so
     * that every language module — Lua, C++, Luau, JS, etc. — shares a single canonical
     * implementation and no duplicate traversal code exists in language modules.
     *
     * Results are memoized in [resolveSymbolCache] so that repeated lookups for the same
     * name (common for frequently-called functions or widely-referenced class names) incur
     * the PSI traversal and classpath JAR scan cost only once per transpiler instance.
     */
    fun resolveSymbol(name: String): KtNamedDeclaration? {
        val cached = resolveSymbolCache[name]
        if (cached != null) return cached.orElse(null)
        val result = resolveSymbolUncached(name)
        resolveSymbolCache[name] = java.util.Optional.ofNullable(result)
        return result
    }

    /**
     * Every declaration across the source set ([allFiles]) with the given simple [name] — top-level, class
     * members, and primary-constructor `val`/`var` parameters. Used to pick the right OVERLOAD of a
     * source-defined `@NativeName` function by argument types, and to let a receiver-aware caller choose the
     * member that actually belongs to the receiver type (e.g. a plain data-class field vs. an unrelated
     * `@NativeName` accessor of the same name on a different type). [resolveSymbol] returns only the first;
     * this returns every match — minus the ones this file cannot see ([visibleHere]).
     */
    fun resolveSymbols(name: String): List<KtNamedDeclaration> = visibleHere(symbolIndex.declarationsNamed(name))

    /** This file's identity for the by-name file comparison [visibleHere] does; see its KDoc. */
    private val ownFileId: String by lazy { "${file.packageFqName.asString()}|${file.name}" }

    /**
     * True when this declaration is `private` at the top level of a DIFFERENT file — i.e. Kotlin does
     * not make it visible in [file] at all, so it is not a candidate for anything resolved here.
     *
     * File identity is compared as `package|name` STRINGS, never PSI identity: the tree being
     * transpiled is a lowered COPY of the indexed tree, so `===` is false even of a declaration's own
     * indexed twin (the same convention `topLevelNameIsTakenByAnotherFile` and
     * [KtFileTranspiler.visibleTopLevelExtensions] already key on).
     */
    private fun KtNamedDeclaration.isForeignFilePrivateTopLevel(): Boolean =
        parent is KtFile &&
            hasModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD) &&
            "${containingKtFile.packageFqName.asString()}|${containingKtFile.name}" != ownFileId

    /**
     * The candidate set as THIS file sees it, honouring the rule the extension-routing path already
     * states ([KtFileTranspiler.visibleTopLevelExtensions]): a `private` top-level declaration is
     * visible ONLY in its declaring file.
     *
     * The bare symbol lookup did not honour it, and the index holds ONE winner per name in
     * file-enumeration order — so two files that each declared `private const val PORTRAIT_TALLNESS`
     * emitted both declarations correctly scoped by file (#222) and then resolved BOTH READS to
     * whichever file the list enumerated first: one file silently read the other's value, its own
     * constant declared and dead (pocket2 #236). Same for a `private fun`: `rightCalls()` returned
     * Left's helper. Flipping the two files flipped which half was wrong, which is the tell that the
     * referencing file was never consulted.
     *
     * COLLISION-TRIGGERED, and it never empties the set. When every candidate is some other file's
     * private top-level there is nothing to re-pick, and answering null where the lookup used to
     * answer a (wrong but harmless) declaration flips access shapes elsewhere — #222 was broken
     * exactly once by the unconditional form of its own rename.
     */
    private fun visibleHere(candidates: List<KtNamedDeclaration>): List<KtNamedDeclaration> {
        if (candidates.size < 2 || candidates.none { it.isForeignFilePrivateTopLevel() }) return candidates
        return candidates.filterNot { it.isForeignFilePrivateTopLevel() }.ifEmpty { candidates }
    }

    /**
     * Resolves a BARE reference the way Kotlin scopes it: a member declared on the OWNER
     * chain wins over a same-named declaration on an UNRELATED class. [resolveSymbol]'s
     * project-wide first-match ordering is file-enumeration order, so an unrelated class's
     * custom-getter property could hijack the access-shape decision for a class's OWN plain
     * field (#155: BattleCoordinator's `val resolved get() = …` classified BattleImpl's
     * field-backed `resolved` as an accessor — `self:getResolved() = true`, invalid lua).
     */
    fun resolveSymbolPreferringOwner(
        name: String,
        owner: KtClassOrObject?,
    ): KtNamedDeclaration? {
        if (owner != null) {
            val candidates = resolveSymbols(name)
            // The owner's OWN declaration ahead of the rest of its chain: an override SHADOWS what
            // it overrides, and a chain-wide first match is index order, not distance. A class
            // overriding an abstract member picked the SUPERTYPE's declaration whenever that came
            // first, and the two do not answer alike — the abstract one is read through an
            // accessor, so a plain field write emitted `self:getResolved() = true` (#155).
            candidates.firstOrNull { it.containingClassOrObject === owner }?.let { return it }
            candidates.firstOrNull { decl ->
                decl.containingClassOrObject?.name?.let { ownerChainContains(owner, it) } == true
            }?.let { return it }
        }
        return resolveSymbol(name)
    }

    /**
     * The project-wide symbol index, built ONCE per transpile run and shared by every per-file
     * [KtoxResolution] (see [KtoxSymbolIndex.forFiles]'s identity cache). Both [resolveSymbols] and
     * the PSI passes of [resolveSymbolUncached] used to re-walk every file's declarations on every
     * call — the transpiler's hottest path by a wide margin on multi-hundred-file projects.
     */
    private val symbolIndex by lazy { KtoxSymbolIndex.forFiles(allFiles) }

    /** Every enum the program declares ([KtoxSymbolIndex.programEnums]). */
    val programEnums: List<KtClass>
        get() = symbolIndex.programEnums

    /** The program's enums that name a supertype ([KtoxSymbolIndex.enumsWithSupertypes]). */
    val enumsWithSupertypes: List<KtClass>
        get() = symbolIndex.enumsWithSupertypes

    private fun resolveSymbolUncached(name: String): KtNamedDeclaration? {
        // First pass: exact short-name match in all files (top-level, class members, one level of
        // nested/companion members, primary-ctor params) — an O(1) lookup in the shared project index,
        // which performs the identical traversal once per run.
        symbolIndex.firstNamedDeep(name)?.let { deep ->
            // That winner is pre-computed per name in file-enumeration order, so it cannot be
            // filtered in place: when it is a private top-level THIS file cannot see, re-pick from
            // the visibility-filtered plural set, which holds every top-level candidate (#236).
            if (!deep.isForeignFilePrivateTopLevel()) return deep
            return resolveSymbols(name).firstOrNull() ?: deep
        }
        // Second pass: FQN match (also indexed).
        symbolIndex.firstByFqn(name)?.let { return it }

        // Third pass: Classpath fallback
        // If 'name' is already an FQN (contains a dot), use it; otherwise resolve via imports
        val fqn =
            if (name.contains('.')) name else KtoxTiming.count("rsu.resolveFqn") { resolveFqn(name, file) }
        if (fqn != null) {
            val cls = forName(fqn)
            if (cls != null) {
                return KtoxTiming.count("rsu.createKtClassMock") { createKtClassMock(cls) }
            }
            // Maybe it's a top-level function in a Kt-file class
            val lastDot = fqn.lastIndexOf('.')
            if (lastDot != -1) {
                val pkg = fqn.substring(0, lastDot)
                val simpleName = fqn.substring(lastDot + 1)

                // 1. Try Top-Level Function (ApiKt.foo)
                // Also check every *Kt class in the package because we don't know the file name
                val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
                val urlClassLoader = cl as? URLClassLoader
                val ktClasses: List<String> =
                    if (urlClassLoader != null) {
                        classpathClassesForPackage(urlClassLoader, pkg)
                            .filter { it.endsWith("Kt") }
                    } else {
                        // Fallback for a non-URLClassLoader daemon: the memoized process-classpath index.
                        processClasspathClassesForPackage(pkg).filter { it.endsWith("Kt") }
                    }

                for (fullKtClassName in ktClasses) {
                    val ktFileClass = forName(fullKtClassName) ?: continue
                    val method =
                        ktFileClass.methods.find {
                            it.name == simpleName &&
                                Modifier.isStatic(it.modifiers)
                        }
                    if (method != null) {
                        return createKtFunctionMock(method)
                    }
                }

                // 2. Try Class Member (MyClass.foo)
                val className = fqn.substring(0, lastDot)
                val memberName = fqn.substring(lastDot + 1)
                val ownerCls = forName(className)
                if (ownerCls != null) {
                    val method = ownerCls.methods.find { it.name == memberName }
                    if (method != null) {
                        return createKtFunctionMock(method)
                    }
                }
            }
        }

        return null
    }

    private fun createKtFunctionMock(method: Method): KtNamedFunction {
        val psiFactory = KtPsiFactory(file.project)

        // Try to get real parameter names via kotlin-reflect if available.
        // We use reflection to call kotlinFunction to avoid hard dependency issues if not present at runtime,
        // though we added it to implementation.
        val kFunction =
            runCatching {
                val reflectJvm = Class.forName("kotlin.reflect.jvm.ReflectJvmMapping")
                val getKotlinFunction = reflectJvm.getMethod("getKotlinFunction", Method::class.java)
                getKotlinFunction.invoke(null, method) as? kotlin.reflect.KFunction<*>
            }.getOrNull()

        // Reflected names can be NON-IDENTIFIERS — an extension's receiver parameter is
        // `${'$'}this${'$'}name` — and a `${'$'}` in the mock text makes KtPsiFactory throw its opaque
        // "unexpected 2 declarations". Mock parameters are positional; sanitize the names.
        fun identifier(raw: String): String = raw.replace(Regex("[^A-Za-z0-9_]"), "_")

        val params =
            if (kFunction != null) {
                kFunction.parameters
                    .filter { it.kind == kotlin.reflect.KParameter.Kind.VALUE }
                    .joinToString(", ") { p ->
                        val name = identifier(p.name ?: "arg")
                        // Synthetic `= null` records default-PRESENCE only (same convention as
                        // createKtClassMock): slot alignment must keep an omitted defaulted
                        // MIDDLE parameter as an explicit placeholder so a trailing lambda
                        // stays in the LAST declared slot — dropping it shifted the lambda
                        // into the defaulted slot and the real last parameter arrived nil.
                        // The real default value lives in the compiled function body.
                        if (p.isOptional) "$name: Any? = null" else "$name: Any?"
                    }
            } else {
                method.parameters.joinToString(", ") { p ->
                    "${identifier(p.name)}: Any?"
                }
            }

        // Transfer @NativeName if present
        val nativeNameAnnotation = method.annotations.find { it.annotationClass.simpleName == "NativeName" }
        val annotationPrefix =
            if (nativeNameAnnotation != null) {
                val valueMethod =
                    nativeNameAnnotation.annotationClass.java.methods
                        .find { it.name == "value" }
                val value = valueMethod?.invoke(nativeNameAnnotation) as? String
                if (value != null) "@NativeName(\"$value\") " else ""
            } else {
                ""
            }

        val function = psiFactory.createFunction("${annotationPrefix}fun ${identifier(method.name)}($params) {}")
        function.putUserData(CLASSPATH_ORIGIN, method.declaringClass.name)
        return function
    }

    private fun createKtClassMock(cls: Class<*>): KtClass {
        val psiFactory = KtPsiFactory(file.project)
        // Kotlin metadata first: the declared parameter NAMES and default-presence. Java
        // reflection only sees bytecode constructors — for a Kotlin class with default values
        // the largest one is the synthetic defaults ctor (real params + bitmask +
        // DefaultConstructorMarker, all named argN), which mis-slots every named argument.
        val metadataParams =
            runCatching {
                cls.kotlin.primaryConstructor?.parameters
                    ?.filter { it.kind == kotlin.reflect.KParameter.Kind.VALUE }
                    ?.joinToString(", ") { p ->
                        val name = p.name ?: "p"
                        if (p.isOptional) "$name: Any? = null" else "$name: Any?"
                    }
            }.getOrNull()
        val params =
            metadataParams
                ?: cls.constructors
                    .maxByOrNull { it.parameterCount }
                    ?.parameters
                    ?.joinToString(", ") { p -> "${p.name ?: "p"}: Any?" }
                ?: ""
        return psiFactory.createClass("class ${cls.simpleName}($params)").also {
            it.putUserData(CLASSPATH_ORIGIN, cls.name)
        }
    }

    /**
     * Resolves the fully-qualified name (FQN) of the receiver of an expression,
     * consulting:
     * 1. Chained qualified access: recursively resolves `a.b` by getting the FQN of `a`
     *    and looking up the return type of property `b`'s getter via classpath reflection.
     *    Handles both `.` and `?.` chains of arbitrary depth.
     * 2. Local-scope type of the receiver (e.g. function-parameter type annotation).
     * 3. This expression (current class name).
     * 4. Guessing from the receiver name if it's a class/object name.
     */
    /** The name a receiver spells a classifier by: the name itself, or a dotted spelling's last name (`Outer.Inner`). */
    private fun classifierReference(receiver: KtExpression): KtNameReferenceExpression? =
        receiver as? KtNameReferenceExpression
            ?: (receiver as? KtDotQualifiedExpression)?.selectorExpression as? KtNameReferenceExpression

    fun getReceiverFqn(
        receiver: KtExpression?,
        ownerClass: KtClassOrObject?,
    ): String? {
        // A lowered accessor call carries its RESOLVED type — the source property name that inference
        // would have keyed on no longer exists in the tree.
        receiver?.getUserData(KtoxLoweringPass.RETURN_TYPE_FQN)?.let { return it }
        if (receiver == null) return null

        // A dominating `is`-check is a SEMANTIC GUARANTEE and outranks even the oracle: when a
        // dependency of the checked type degrades analysis, K1 silently skips the smart cast
        // and reports the DECLARED type (`mod: Buff` inside `if (mod is modifier_pocketstats)`)
        // — a non-null wrong answer no fallback ordering can recover from.
        (receiver as? KtNameReferenceExpression)?.let { ref ->
            KtoxTiming.count("grf.isNarrowedTypeName") { isNarrowedTypeName(ref) }?.let { narrowed ->
                return resolveFqn(narrowed.substringBefore('<').trimEnd('?'), file) ?: narrowed
            }
        }

        // The COMPILER's answer wins over every heuristic below: K1 analysis has already proven
        // this expression's type — including CONTRACT/`is`-check SMART CASTS no PSI walk can see
        // (`if (!isPocketUnit(unit)) return` narrows `unit` for the rest of the block). The
        // heuristics run only for nodes the lowering synthesized/rewrote (absent from the
        // analyzed tree, so the oracle answers null).
        KtoxAnalysis.typeFqnOf(receiver)?.let { return it.trimEnd('?') }
        // A name the frontend bound to a CLASS or an OBJECT (`Registry.get(k)`, a companion's or an enum's own name,
        // `Outer.Inner` too) has no type and IS the classifier: its qualified name, which the walk below reached last.
        classifierReference(receiver)?.let { ref -> KtoxAnalysis.classifierFqnOfReference(ref)?.let { return it } }
        if (KtoxTiming.enabled) KtoxTiming.add("grf.k1miss." + receiver.javaClass.simpleName, 0)
        // The answer by shape is asked of ONE receiver node by every pass and every emitter question - hundreds of
        // thousands of times a module for a data file, whose bodies the frontend never types - and is the node's own:
        // memoized on it. A `this` is left out: its answer is the class the caller names.
        if (receiver !is KtThisExpression) receiver.getUserData(RECEIVER_FQN_BY_SHAPE)?.let { return it }
        val byShape = receiverFqnByShape(receiver, ownerClass)
        if (byShape != null && receiver !is KtThisExpression) receiver.putUserData(RECEIVER_FQN_BY_SHAPE, byShape)
        return byShape
    }

    /** [getReceiverFqn]'s answer by the tree's shape, for a receiver the frontend typed nothing for. */
    private fun receiverFqnByShape(
        receiver: KtExpression,
        ownerClass: KtClassOrObject?,
    ): String? {
        // Strip !! (not-null assertion) — it does not change the receiver type.
        if (receiver is KtPostfixExpression && receiver.operationReference.text == "!!") {
            return getReceiverFqn(receiver.baseExpression, ownerClass)
        }

        // A parenthesized receiver resolves as its inner expression (`(x as? T)?.value`).
        if (receiver is org.jetbrains.kotlin.psi.KtParenthesizedExpression) {
            return getReceiverFqn(receiver.expression, ownerClass)
        }

        // A cast IS its target type: `(x as? AccuracyPercent)?.value` must classify the
        // `.value` read against the VALUE CLASS so identity elision fires (#146 — the raw
        // `.value` indexed the erased primitive at runtime).
        if (receiver is org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS) {
            val target = receiver.right?.text?.substringBefore('<')?.trimEnd('?')?.trim()
            if (target != null) return resolveFqn(target, file) ?: target
        }

        // Handle chained qualified access: `a.b` or `a?.b` — resolve FQN of `a`, then look
        // up the return type of `b`'s property getter on that type. This enables resolving
        // NativeName on the *next* level, e.g. `it.assignedHero.isAlive` where we need the
        // FQN of `assignedHero`'s return type to look up `isAlive`'s NativeName.
        // Recurses through chains of arbitrary length.
        if (receiver is KtDotQualifiedExpression || receiver is KtSafeQualifiedExpression) {
            val qualExpr = receiver as org.jetbrains.kotlin.psi.KtQualifiedExpression
            val innerFqn = getReceiverFqn(qualExpr.receiverExpression, ownerClass) ?: return null
            val selector = qualExpr.selectorExpression
            // Property access: look up getter or direct method with that name.
            if (selector is KtNameReferenceExpression) {
                val propName = selector.getReferencedName()
                // SOURCE class member first: `h.flags` where the inner type is a source class —
                // the classpath reflection below cannot see source declarations, which left
                // property-chain receivers untyped (and e.g. `flags?.get(k)` unrouted).
                return KtoxTiming.count("grf.memberPropTypeDeep") { resolveMemberPropertyTypeDeep(innerFqn, propName) }
            }
            // Method call: resolve the return type of the called method on the inner type.
            if (selector is KtCallExpression) {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName() ?: return null
                return resolveMethodReturnTypeFromClasspath(innerFqn, funcName)
            }
            return null
        }

        // Bare (receiver-less) function-call result as receiver: `foo().member` — resolve the top-level
        // function's return type so @NativeName members still resolve on the result. (A qualified call
        // `a.b().member` is a KtDotQualifiedExpression and is handled above; this is the no-receiver case.)
        if (receiver is KtCallExpression) {
            val funcName =
                receiver.sourceCalleeName()
                    ?: return null
            // (file is always available in this context)
            return KtoxTiming.count("grf.topLevelFnReturnType") { resolveTopLevelFunctionReturnType(file, funcName) }
        }

        val receiverType =
            (receiver as? KtNameReferenceExpression)?.let {
                receiver.resolveLocalVariableType(it.getReferencedName())
            } ?: (receiver as? KtNameReferenceExpression)?.let { ref ->
                // A local initialized by INDEXING a CROSS-FILE top-level collection
                // (`val boards = AIConfig[round]` where `val AIConfig: Map<String, List<T>>`
                // lives in another file): the same-file walkers cannot see the declaration, so
                // the local stayed untyped and list-index conversion (0→1) silently skipped
                // (`recordedBoards[randomInt(...)]` read lua index 0 — nil).
                KtoxTiming.count("grf.crossFileCollection") { indexedCrossFileCollectionValueType(ref) }
            } ?: (receiver as? KtThisExpression)?.let {
                // A SYNTHESIZED `this@Outer` names its declaration by identity — the outer class
                // the lowering spelled a bare member call's receiver as, whatever block rebinds
                // `this` around the call.
                receiver.getUserData(KtoxLoweringPass.THIS_TARGET)?.let { target -> target.fqName?.asString() ?: target.name }
            } ?: (receiver as? KtThisExpression)?.let {
                // `this` inside a RECEIVER-BINDING scope lambda (`x.apply { … }`) is the
                // SCOPE receiver, not the enclosing class — the oracle answers this for
                // pristine nodes, but the lowering's SYNTHESIZED `this.<name>` nodes
                // (#104: qualified bare member writes) only reach the heuristics.
                scopeFunctionReceiverFqnAt(receiver, ownerClass)
            } ?: (receiver as? KtThisExpression)?.let {
                // `this` inside an EXTENSION body is the EXTENSION RECEIVER, and a TOP-LEVEL
                // extension has no owner class to fall back to — so a synthesized `this.<name>`
                // there typed to nothing at all, and the free-face routing for a compiled-lib
                // extension property never fired: `this.valid` emitted a plain field read of a
                // key the engine handle does not have (#189).
                enclosingExtensionReceiverFqn(receiver)
            } ?: (receiver as? KtThisExpression)?.let {
                ownerClass?.name
            } ?: (receiver as? KtNameReferenceExpression)?.let { ref ->
                // A bare reference to a TOP-LEVEL property (possibly in ANOTHER file): its declared/
                // inferred type (e.g. `val ROSTER = listOf(…)` → List) — checked BEFORE the class-name
                // guess so cross-file list vals get list treatment (Lua's 0→1 index conversion).
                resolveSymbols(ref.getReferencedName())
                    .filterIsInstance<KtProperty>()
                    .firstOrNull { it.isTopLevel && it.receiverTypeReference == null }
                    ?.let { resolveTypeFromProperty(it) }
            } ?: (receiver as? KtNameReferenceExpression)?.let { ref ->
                // An INHERITED member property: the enclosing class's SUPERTYPE chain (across
                // files) may declare it — local/own-class resolution stops at the class's own
                // declarations, so member renames on inherited-property receivers silently
                // failed (pocket2 KTOX-ISSUES #8 family: `originalTarget.forcePlayActivityOnce`
                // where `originalTarget: BaseNPC?` lives on the base ability class).
                KtoxTiming.count("grf.inheritedMemberProp") { inheritedMemberPropertyType(ref.getReferencedName(), ownerClass) }
            } ?: (receiver as? KtNameReferenceExpression)?.let { ref ->
                // LAST RESORT: the name may BE a class/object (`Registry.get(k)`). It may not be a
                // LOCAL BINDING though — a lambda parameter or local val is never a type name, and
                // package-prefixing one below fabricates a plausible-looking FQN for a receiver
                // whose type is simply unknown. That fabrication is worse than the null: it
                // silently disarms the unrenamed-emission guard and hands resolution over to
                // by-name import scanning, which made emitted output depend on unrelated imports
                // (#180 — `u.addNoDraw()` emitted lowercase, nil in engine, once an unused import
                // was deleted).
                if (receiver.bindsToLocalDeclaration(ref.getReferencedName())) null else ref.getReferencedName()
            }

        if (receiverType == null) return null

        // Strip trailing `?` — nullable types share the same import as non-nullable.
        val normalizedType = receiverType.trimEnd('?')

        // If the type is already a fully-qualified name (contains '.') — e.g. returned by
        // resolveMethodReturnTypeFromClasspath — use it directly without prepending the file package.
        if (normalizedType.contains('.')) return normalizedType

        val f = file
        val imports = f.writtenImportDirectives()
        val imported = imports.find { it.importedFqName?.shortName()?.asString() == normalizedType }
        return imported?.importedFqName?.asString()
            ?: if (f.packageFqName.asString().isNotEmpty()) "${f.packageFqName.asString()}.$normalizedType" else normalizedType
    }

    /** Diagnostic face of [isNarrowedTypeName] for guard messages. */
    fun narrowedTypeNameOf(expr: KtExpression?): String? =
        (expr as? KtNameReferenceExpression)?.let { isNarrowedTypeName(it) }

    /**
     * The FQN of the implicit `this` at [element], when the nearest RECEIVER-BINDING scope
     * lambda rebinds it: `x.apply { <element> }` / `x.run { … }` type `this` as x's type,
     * `with(x) { … }` as the argument's. It-binding scope functions (`let`/`also`/…) and
     * plain lambdas pass `this` through — the walk continues past them. Stops (null) at a
     * named function: `this` is then the member/extension receiver the existing fallbacks
     * own. Only calls the lowering CLASSIFIED as scope functions count (a user `apply`
     * member that claims the name never rebinds).
     */
    fun scopeFunctionReceiverFqnAt(
        element: org.jetbrains.kotlin.psi.KtElement,
        ownerClass: KtClassOrObject?,
    ): String? {
        return when (val rebinding = element.innermostThisRebinding()) {
            null -> null
            // A receiver lambda of the user's own: the frontend typed it (RECEIVER_LAMBDA).
            is ThisRebinding.ReceiverLambda -> rebinding.receiverFqn
            is ThisRebinding.ScopeCall -> {
                // The frontend's typing of the block first (it saw the smart casts); the
                // receiver expression's own type where the oracle was silent.
                val lambda =
                    rebinding.call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                        ?: rebinding.call.valueArguments
                            .lastOrNull()
                            ?.getArgumentExpression() as? org.jetbrains.kotlin.psi.KtLambdaExpression
                lambda?.getUserData(KtoxLoweringPass.RECEIVER_LAMBDA)
                    ?: when (rebinding.name) {
                        "with" ->
                            rebinding.call.valueArguments
                                .firstOrNull()
                                ?.getArgumentExpression()
                                ?.let { getReceiverFqn(it, ownerClass) }
                        else ->
                            (rebinding.call.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression)
                                ?.receiverExpression
                                ?.let { getReceiverFqn(it, ownerClass) }
                    }
            }
        }
    }

    /**
     * True when the type named by [receiverFqn] declares a member FUNCTION named [name] —
     * source resolution scoped to the receiver first, then the compiled class by method
     * reflection. The membership gate for qualifying bare member CALLS inside scope
     * lambdas (#139, the call half of #104): a bare call that is NOT a receiver member
     * must stay bare (top-level functions, stdlib lowerings).
     */
    fun receiverTypeDeclaresFunction(
        receiverFqn: String,
        name: String,
    ): Boolean {
        if (resolveSymbolForReceiver(name, receiverFqn) is KtNamedFunction) return true
        val normalized = receiverFqn.substringBefore('<').trimEnd('?')
        return classpathDeclaresMemberFunction(normalized, name)
    }

    /**
     * True when the type named by [receiverFqn] declares a member PROPERTY (or property
     * accessors) named [name] — source supertype chain first, then the compiled class (or
     * a source type's classpath supertype root) by accessor-shape reflection. The
     * membership gate for qualifying bare member references inside scope lambdas (#104):
     * a bare name that is NOT a receiver member must stay bare (top-level vals, globals).
     */
    fun receiverTypeDeclaresProperty(
        receiverFqn: String,
        name: String,
    ): Boolean {
        // A SOURCE member first, by name: a property whose type is INFERRED (`var label = ""`)
        // has no declared type for the type-chain lookup below to find, and a bare write to it
        // inside an `apply` block was never qualified — a silent GLOBAL write in lua.
        when (val symbol = resolveSymbolForReceiver(name, receiverFqn)) {
            is KtProperty -> if (symbol.receiverTypeReference == null && symbol.containingClassOrObject != null) return true
            is org.jetbrains.kotlin.psi.KtParameter -> if (symbol.hasValOrVar()) return true
            else -> {}
        }
        if (resolveMemberPropertyTypeDeep(receiverFqn, name) != null) return true
        val normalized = receiverFqn.substringBefore('<').trimEnd('?')
        val cls =
            forNameOrPropertyType(normalized)
                ?: classpathSupertypeRoot(normalized)?.let { forNameOrPropertyType(it) }
                ?: return false
        val cap = name.replaceFirstChar { it.uppercaseChar() }
        return cls.methods.any { m ->
            !Modifier.isStatic(m.modifiers) &&
                (
                    m.name == "get$cap" || m.name == "set$cap" || m.name == "is$cap" ||
                        // Value-class-typed accessors compile to mangled names (`setX-hash`).
                        m.name.startsWith("get$cap-") || m.name.startsWith("set$cap-")
                )
        } ||
            runCatching { cls.getField(name) }.isSuccess
    }

    /**
     * True when [name] is an instance GETTER accessor reachable ONLY through a COMPILED
     * supertype of the source type [ownerFqn] — the narrow gate for qualifying a bare
     * implicit-`this` read of an inherited engine accessor (#115: `Buff.name` → `GetName`,
     * read bare in a `modifier_bench : ModifierLua` method). Deliberately does NOT match
     * source members or plain fields: [classpathSupertypeRoot] returns null for a type with no
     * compiled supertype (a plain object, a source-only base chain), so those keep flowing
     * through the ordinary lowering — qualifying them here would collide with the increment/
     * assignment paths (`return currentId++` → `return X = X + 1`).
     */
    fun classpathInheritedGetter(
        ownerFqn: String,
        name: String,
    ): Boolean {
        val root = classpathSupertypeRoot(ownerFqn.substringBefore('<').trimEnd('?')) ?: return false
        val cls = forNameOrPropertyType(root) ?: return false
        val cap = name.replaceFirstChar { it.uppercaseChar() }
        // An `is`-prefixed Boolean keeps the property name as its getter, so the capitalised probes
        // alone declare it ABSENT and the read escapes unqualified (#243) — [jvmGetterNameCandidates].
        val getterNames = jvmGetterNameCandidates(name)
        return cls.methods.any { m ->
            !Modifier.isStatic(m.modifiers) &&
                (m.name in getterNames || m.name.startsWith("get$cap-"))
        }
    }

    /**
     * The WRITE half of [classpathInheritedGetter]: true when [name] is an instance SETTER
     * accessor reachable ONLY through a COMPILED supertype of the source type [ownerFqn] — the
     * gate for qualifying a bare implicit-`this` ASSIGNMENT to an inherited engine/DSL property
     * (#230: `enabled = amount != -1` in a view class extending the compiled `Panel` emitted a
     * BARE JS GLOBAL write whenever an unrelated source class ALSO declared the name — the
     * emission-side inherited-member leg is gated on the name resolving to NOTHING). Same
     * deliberate narrowness as the getter: source members and plain fields keep flowing through
     * the ordinary lowering.
     */
    fun classpathInheritedSetter(
        ownerFqn: String,
        name: String,
    ): Boolean {
        val root = classpathSupertypeRoot(ownerFqn.substringBefore('<').trimEnd('?')) ?: return false
        val cls = forNameOrPropertyType(root) ?: return false
        val cap = name.replaceFirstChar { it.uppercaseChar() }
        // `var isValid` compiles its setter to `setValid`, so `set$Cap` alone misses it exactly as
        // the getter probe missed `isValid` (#243) — [jvmSetterNameCandidates].
        val setterNames = jvmSetterNameCandidates(name)
        return cls.methods.any { m ->
            !Modifier.isStatic(m.modifiers) &&
                (m.name in setterNames || m.name.startsWith("set$cap-"))
        }
    }

    /**
     * The VALUE type a local gets from indexing a CROSS-FILE top-level collection:
     * [ref] names a local whose initializer is `X[key]`, `X` resolves through the symbol index
     * to a top-level property declared `Map<K, V>` (→ V) or `List<T>`/`Array<T>` (→ T).
     * Null for any other shape — same-file cases are the walkers' job.
     */
    private fun indexedCrossFileCollectionValueType(ref: KtNameReferenceExpression): String? {
        // Once-per-file gate: this helper only ever fires for an UNTYPED local initialized by
        // an ARRAY ACCESS, and finding the declaring property is a linear scan of the
        // enclosing block PER QUERY — O(n²) on a generated data file's multi-thousand-line
        // builder (which contains no such local at all).
        if (ref.getReferencedName() !in arrayAccessLocalNames(ref.containingKtFile)) return null
        val local = findDeclaringProperty(ref, ref.getReferencedName()) ?: return null
        if (local.typeReference != null) return null // annotated locals are already handled
        val access =
            stripNotNullAssertions(local.initializer) as? org.jetbrains.kotlin.psi.KtArrayAccessExpression
                ?: return null
        val collectionName =
            (access.arrayExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return null
        val declared =
            resolveSymbols(collectionName)
                .filterIsInstance<KtProperty>()
                .firstOrNull { it.isTopLevel && it.receiverTypeReference == null }
                ?.typeReference
                ?.text ?: return null
        val base = declared.substringBefore('<').trim().trimEnd('?')
        val args = genericArguments(declared)
        return when {
            base in MAP_TYPE_BASES && args.size == 2 -> args[1]
            base in listOf("List", "MutableList", "ArrayList", "ArrayDeque", "Array", "Collection") &&
                args.size == 1 -> args[0]
            else -> null
        }
    }

    /**
     * Names appearing as the LHS of any `is`/`!is` check in [file] — the once-per-file gate
     * for [isNarrowedTypeName]. Computed lazily on first query and kept for the file's
     * lifetime: an OVER-approximation stays safe across lowering mutations (rewrites never
     * synthesize new `is` checks), and a miss only skips the per-query sibling scan.
     */
    private fun isCheckedNames(file: KtFile): Set<String> {
        file.getUserData(IS_CHECKED_NAMES)?.let { return it }
        val names =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtIsExpression::class.java)
                .mapNotNullTo(mutableSetOf()) { (it.leftHandSide as? KtNameReferenceExpression)?.getReferencedName() }
        file.putUserData(IS_CHECKED_NAMES, names)
        return names
    }

    /**
     * Names of UNTYPED locals initialized by an array access (`val x = coll[k]`) in [file] —
     * the once-per-file gate for [indexedCrossFileCollectionValueType]. Same lifetime and
     * safety reasoning as [isCheckedNames].
     */
    private fun arrayAccessLocalNames(file: KtFile): Set<String> {
        file.getUserData(ARRAY_ACCESS_LOCAL_NAMES)?.let { return it }
        val names =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildrenOfType(file, KtProperty::class.java)
                .mapNotNullTo(mutableSetOf()) { prop ->
                    if (prop.typeReference != null) return@mapNotNullTo null
                    val init = stripNotNullAssertions(prop.initializer)
                    if (init is org.jetbrains.kotlin.psi.KtArrayAccessExpression) prop.name else null
                }
        file.putUserData(ARRAY_ACCESS_LOCAL_NAMES, names)
        return names
    }

    /** Top-level generic arguments of a type text, nesting-aware: `Map<String, List<T>>` → [String, List<T>]. */
    private fun genericArguments(typeText: String): List<String> {
        val open = typeText.indexOf('<')
        if (open < 0) return emptyList()
        val close = typeText.lastIndexOf('>')
        if (close <= open) return emptyList()
        val inner = typeText.substring(open + 1, close)
        val args = mutableListOf<String>()
        var depth = 0
        val cur = StringBuilder()
        for (c in inner) {
            when (c) {
                '<' -> { depth++; cur.append(c) }
                '>' -> { depth--; cur.append(c) }
                ',' -> if (depth == 0) { args.add(cur.toString().trim()); cur.clear() } else cur.append(c)
                else -> cur.append(c)
            }
        }
        if (cur.isNotBlank()) args.add(cur.toString().trim())
        return args
    }

    /**
     * PSI smart-cast: the type [ref] is `is`-NARROWED to at its use site, or null. Covers the
     * two dominating shapes — `if (x is T) { …x here… }` and an early-jump guard
     * `if (x !is T) return; …x here…` — without crossing function/lambda boundaries. This is
     * the `is`-check mirror of the CONTRACT narrowing the oracle proves (#57): when the oracle
     * cannot answer (degraded analysis, synthesized nodes), the declared local type must not
     * win over an explicit dominating check (`mod is modifier_pocketstats` narrows a Buff local,
     * else the member call resolves against Buff and dies — pocket2 UnitUtil.getStats).
     * Heuristic caveat: a `var` reassigned after the check is mis-narrowed; guards are vals in
     * practice.
     */
    private fun isNarrowedTypeName(ref: KtNameReferenceExpression): String? {
        val name = ref.getReferencedName()
        // Once-per-file gate for the SIBLING-GUARD scan (shape 2): each query walks every
        // preceding statement of every enclosing block — O(n²) on a generated data file's
        // multi-thousand-line builder. A name never used in ANY `is` check in this file can't
        // be narrowed; shape 1 (enclosing if-then) is covered by the same set.
        if (name !in isCheckedNames(ref.containingKtFile)) return null

        fun narrowingType(
            cond: org.jetbrains.kotlin.psi.KtExpression?,
            negated: Boolean,
        ): String? {
            val isExpr = cond as? org.jetbrains.kotlin.psi.KtIsExpression ?: return null
            if (isExpr.isNegated != negated) return null
            val lhs = isExpr.leftHandSide as? KtNameReferenceExpression ?: return null
            if (lhs.getReferencedName() != name) return null
            return isExpr.typeReference?.text
        }

        var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = ref.parent
        var child: org.jetbrains.kotlin.com.intellij.psi.PsiElement = ref
        while (cur != null) {
            // Shape 1: inside the THEN branch of `if (name is T)`. PSI wraps each branch in a
            // KtContainerNodeForControlStructureBody, so walking UP the child at the
            // KtIfExpression step is the CONTAINER — compare against the branch's parent too.
            if (cur is KtIfExpression && (child === cur.then || child === cur.then?.parent)) {
                narrowingType(cur.condition, negated = false)?.let { return it }
            }
            // Shape 2: a PRECEDING sibling statement `if (name !is T) <jump>` guards this one.
            if (cur is KtBlockExpression) {
                for (stmt in cur.statements) {
                    if (stmt.textOffset >= child.textOffset) break
                    val guard = stmt as? KtIfExpression ?: continue
                    val jump = guard.then
                    val jumps =
                        jump is KtReturnExpression || jump is KtThrowExpression ||
                            jump is KtContinueExpression || jump is KtBreakExpression ||
                            (
                                jump is KtBlockExpression && jump.statements.size == 1 &&
                                    (
                                        jump.statements[0] is KtReturnExpression ||
                                            jump.statements[0] is KtThrowExpression ||
                                            jump.statements[0] is KtContinueExpression ||
                                            jump.statements[0] is KtBreakExpression
                                    )
                            )
                    if (jumps && guard.`else` == null) {
                        narrowingType(guard.condition, negated = true)?.let { return it }
                    }
                }
            }
            if (cur is KtNamedFunction || cur is KtFunctionLiteral) return null
            child = cur
            cur = cur.parent
        }
        return null
    }

    /**
     * The declared type of member property [propName] found on the SUPERTYPE chain of
     * [ownerClass] (source classes across files, cycle-guarded). Null when no ancestor
     * declares it.
     */
    private fun inheritedMemberPropertyType(
        propName: String,
        ownerClass: KtClassOrObject?,
    ): String? {
        var current: KtClassOrObject? = ownerClass
        val seen = mutableSetOf<String>()
        while (current != null) {
            val superClass =
                current.superTypeListEntries
                    .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                    .firstNotNullOfOrNull { name ->
                        if (!seen.add(name)) return@firstNotNullOfOrNull null
                        resolveSymbols(name).filterIsInstance<KtClass>().firstOrNull { !it.isInterface() }
                    } ?: return null
            superClass.declarations
                .filterIsInstance<KtProperty>()
                .firstOrNull { it.name == propName }
                ?.let { prop ->
                    return resolveTypeFromProperty(prop)
                        ?.let { qualifyDeclaredType(it, superClass.containingKtFile) }
                }
            superClass.primaryConstructor
                ?.valueParameters
                ?.firstOrNull { it.hasValOrVar() && it.name == propName }
                ?.typeReference
                ?.text
                ?.let { return qualifyDeclaredType(it, superClass.containingKtFile) }
            current = superClass
        }
        return null
    }

    /**
     * The declared (or factory-inferred) type of member property [propName] on the SOURCE class
     * named by [ownerFqn] — body properties and primary-constructor `val`/`var` parameters alike.
     * Returns null when [ownerFqn] is not a source class or has no such member.
     */
    private fun sourceMemberPropertyType(
        ownerFqn: String,
        propName: String,
    ): String? {
        val normalized = ownerFqn.trimEnd('?').substringBefore('<')
        val owner =
            (
                symbolIndex.firstByFqn(normalized)
                    ?: resolveSymbols(normalized.substringAfterLast('.'))
                        .filterIsInstance<KtClassOrObject>()
                        .firstOrNull()
            ) as? KtClassOrObject ?: return null
        owner.declarations
            .filterIsInstance<KtProperty>()
            .firstOrNull { it.name == propName }
            ?.let { prop ->
                return resolveTypeFromProperty(prop)?.let { qualifyDeclaredType(it, prop.containingKtFile) }
            }
        return (owner as? KtClass)
            ?.primaryConstructor
            ?.valueParameters
            ?.firstOrNull { it.hasValOrVar() && it.name == propName }
            ?.typeReference
            ?.text
            ?.let { qualifyDeclaredType(it, owner.containingKtFile) }
    }

    /**
     * The type of member property [propName] on [ownerFqn] — source declarations first, then
     * the shared deep walk (kotlin-reflect metadata, JVM getter/field reflection, source
     * supertypes). See [resolveMemberPropertyTypeDeepFrom].
     */
    private fun resolveMemberPropertyTypeDeep(
        ownerFqn: String,
        propName: String,
    ): String? {
        sourceMemberPropertyType(ownerFqn, propName)?.let { return it }
        return resolveMemberPropertyTypeDeepFrom(ownerFqn, propName)
    }

    /**
     * Qualifies a DECLARED simple type name against its DECLARING file's imports and package.
     * Chain-resolved receiver types must be loadable/queryable FQNs — the raw source text
     * (`CompiledEntityIndex` from `val playerId: CompiledEntityIndex`) misses both the source
     * index and the classpath, so value-class identity never fired on property-chain receivers
     * (pocket2 KTOX-ISSUES #44). Types that resolve nowhere (stdlib `List<...>` etc.) return
     * unchanged for the downstream simple-name logic.
     */
    private fun qualifyDeclaredType(
        typeText: String,
        declFile: KtFile,
    ): String {
        val base =
            typeText
                .substringBefore('<')
                .trim()
                .trimEnd('?')
        if (base.contains('.')) return typeText
        declFile.writtenImportDirectives()
            .firstOrNull { !it.isAllUnder && it.importedFqName?.shortName()?.asString() == base }
            ?.importedFqName
            ?.asString()
            ?.let { return it }
        val pkg = declFile.packageFqName.asString()
        val samePackage = if (pkg.isEmpty()) base else "$pkg.$base"
        if (symbolIndex.firstByFqn(samePackage) != null) return samePackage
        for (imp in declFile.writtenImportDirectives().filter { it.isAllUnder }) {
            val candidate = imp.importedFqName?.asString()?.plus(".$base") ?: continue
            if (symbolIndex.firstByFqn(candidate) != null || forName(candidate) != null) return candidate
        }
        return typeText
    }

    /**
     * Resolves the `@NativeName` for a dot-call `receiver.funcName(...)`.
     *
     * [frontendResolvedToMember] is the K1 frontend's own member-vs-extension verdict for this call
     * site, when the caller has it. True DISQUALIFIES every extension candidate below: the arg-type
     * arbitration cannot tell an extension apart from the member it duplicates exactly, and picking
     * the extension there costs the member the only name it has.
     */
    fun resolveCallNativeName(
        funcName: String,
        receiverExpr: KtExpression?,
        args: List<org.jetbrains.kotlin.psi.ValueArgument>?,
        ownerClass: KtClassOrObject?,
        frontendResolvedToMember: Boolean = false,
    ): String? {
        // getReceiverFqn is ORACLE-FIRST (the K1-proven type, including contract smart casts),
        // with the local-declared-type and import/package heuristics as its own fallbacks — the
        // previous local-variable shortcut here saw only DECLARED types, so a narrowed receiver
        // (`entIndexToHScript(...)` narrowed to PocketUnit) resolved member calls against the
        // base type and left inherited engine methods UNRENAMED (`unit:addNoDraw()` nil).
        val receiverFqn = KtoxTiming.count("rcnn.getReceiverFqn") { getReceiverFqn(receiverExpr, ownerClass) }
        // Argument types let resolveNativeName pick the OVERLOAD matching the call site (only consulted
        // when several methods share the name); null when the caller didn't supply the arguments - and typed only
        // when the answer reads them ([CallArgumentTypes]): typing every argument of every call was most of what the
        // memo left.
        val types =
            CallArgumentTypes(
                lazy { KtoxTiming.count("rcnn.argumentTypeFqns") { args?.let { argumentTypeFqns(it, ownerClass) } } },
                lazy { callProvesKClassArgument(args) },
            )
        // Everything past the call's own typing is a question of the name, the types and the file: asked once per
        // key per pass. A data file spells a handful of names over the same argument shapes thirty thousand times,
        // and each walked the symbol index, the classpath and the overload matcher again (pocket2: 65k calls).
        // The first level of the memo is keyed without the types: an answer computed without reading them is every
        // such call's, whatever its arguments; one that read them is kept under the typed key.
        val untyped =
            CallNativeNameKey(
                funcName,
                receiverExpr == null,
                receiverFqn,
                null,
                args?.size,
                false,
                ownerClass,
                frontendResolvedToMember,
                typed = false,
            )
        fun typedKey() = untyped.copy(argTypeFqns = types.argTypeFqns, hasKClassArg = types.hasKClassArg, typed = true)
        when (val memo = callNativeNameMemo[untyped]) {
            is CallNativeNameMemo.Answer -> return memo.name
            CallNativeNameMemo.ByTypes -> (callNativeNameMemo[typedKey()] as? CallNativeNameMemo.Answer)?.let { return it.name }
            null -> Unit
        }
        val answer =
            KtoxTiming.count("rcnn.miss") {
                resolveCallNativeNameUncached(untyped, types)
            }
        if (types.read) {
            callNativeNameMemo[untyped] = CallNativeNameMemo.ByTypes
            callNativeNameMemo[typedKey()] = CallNativeNameMemo.Answer(answer)
        } else {
            callNativeNameMemo[untyped] = CallNativeNameMemo.Answer(answer)
        }
        return answer
    }

    /** A call's argument types, typed at the first read, and whether a resolution read them. */
    private class CallArgumentTypes(
        private val typesLazy: Lazy<List<String?>?>,
        private val kclassLazy: Lazy<Boolean>,
    ) {
        var read: Boolean = false
            private set

        val argTypeFqns: List<String?>?
            get() {
                read = true
                return typesLazy.value
            }

        val hasKClassArg: Boolean
            get() {
                read = true
                return kclassLazy.value
            }

        /** The types for a reader outside this class, typed only if it asks ([resolveNativeName]). */
        val provider: () -> List<String?>? = { argTypeFqns }
    }

    private sealed class CallNativeNameMemo {
        class Answer(
            val name: String?,
        ) : CallNativeNameMemo()

        /** The answer under this untyped key reads the argument types: it is kept under the typed key. */
        object ByTypes : CallNativeNameMemo()
    }

    /** What [resolveCallNativeName]'s answer depends on besides the file: see [callNativeNameMemo]. */
    private data class CallNativeNameKey(
        val funcName: String,
        val bare: Boolean,
        val receiverFqn: String?,
        val argTypeFqns: List<String?>?,
        val argCount: Int?,
        val hasKClassArg: Boolean,
        val ownerClass: KtClassOrObject?,
        val frontendResolvedToMember: Boolean,
        val typed: Boolean,
    )

    /**
     * [resolveCallNativeName]'s answers in this file, by [CallNativeNameKey]. The lowering clears it at every pass
     * boundary ([clearCallNativeNameMemo]): a pass may respell a declaration the by-name index answers for.
     */
    private val callNativeNameMemo = HashMap<CallNativeNameKey, CallNativeNameMemo>()

    fun clearCallNativeNameMemo() = callNativeNameMemo.clear()

    private fun resolveCallNativeNameUncached(
        key: CallNativeNameKey,
        types: CallArgumentTypes,
    ): String? {
        val funcName = key.funcName
        val ownerClass = key.ownerClass
        val frontendResolvedToMember = key.frontendResolvedToMember
        var receiverFqn = key.receiverFqn
        // A BARE call inside a class binds Kotlin's implicit `this`, so there is no receiver
        // expression to type — and a member the class INHERITS from its classpath (extern) supertype
        // root has no source symbol either, so every other route below resolves nothing and the
        // SOURCE name ships (`this.setHasClass(...)`, a panorama TypeError). Resolve it against the
        // root, ahead of the by-name symbol lookup: Kotlin binds the inherited member over any
        // same-named top-level or imported function, so that member's rename is the correct one.
        // A MISS falls through untouched — the rule only ever ADDS the rename it alone can find
        // (pocket2 KTOX-ISSUES #182).
        if (key.bare && receiverFqn == null && ownerClass != null) {
            implicitThisExternRoot(ownerClass, funcName, key.argCount ?: 0)?.let { root ->
                resolveNativeNameTyping(null, funcName, root, null, file, types.provider)?.let { return it }
            }
        }
        // A BARE call the extern-root rule above did not answer TYPES its implicit receiver as
        // the OWNER class when the owner's source closure holds a same-named OVERLOAD SET —
        // that is the one case where a by-name pick is wrong and the arg-aware member
        // resolution must run (@NativeName-disambiguated pairs). Anything narrower keeps the
        // historic paths: a single member/override still renames through them, and a bare call
        // to a top-level/extern name is never hijacked by owner scoping.
        if (key.bare && receiverFqn == null && ownerClass != null) {
            val closure = sourceSupertypeClosureNames(ownerClass)
            val ownerOverloads =
                resolveSymbols(funcName).count {
                    it is org.jetbrains.kotlin.psi.KtNamedFunction &&
                        it.enclosingClassSimpleName() in closure &&
                        // An OVERRIDE is the same function as its base, not an overload of it —
                        // counting the pair hijacked single-hook overrides.
                        !it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)
                }
            if (ownerOverloads >= 2) {
                receiverFqn = ownerClass.fqName?.asString()
            }
        }
        // Resolve the called symbol SCOPED TO THE RECEIVER's type — never borrow a same-named function from
        // an UNRELATED type (@NativeName mandate: resolve by the receiver's type, not by bare name). Falls
        // back to a name lookup only when there is no receiver (a top-level / same-object call).
        val rawResolved =
            KtoxTiming.count("rcnn.resolveSymbolForReceiver") { resolveSymbolForReceiver(funcName, receiverFqn) }
        // Overload resolution across a source/imported function and a same-named classpath member: if the
        // resolved source symbol is a function whose parameter types do NOT match the call's arguments
        // (a known reference-type mismatch), drop it so resolveNativeName falls through to the matching
        // classpath member. This lets a library extension overload (taking a KClass) and
        // the native binding (addNewModifier(String)) coexist under one name — the call picks by arg type.
        val overloadResolved =
            if (rawResolved is KtNamedFunction && types.argTypeFqns != null) {
                // Source overload resolution: among ALL same-named source functions, pick the one whose
                // parameter types match the call's arguments (the source analog of the classpath overload
                // matcher) — e.g. `@NativeName("AddByName") fun add(String)` vs `@NativeName("AddByCount")
                // fun add(Int)` called `add(5)` resolves to AddByCount. With a single resolution, fall back
                // to dropping it on a known mismatch so it can resolve to a classpath member instead (#4).
                // Ordered by how CLOSE the declaration is to the receiver's type: an override on the
                // receiver's own interface must beat the base declaration it overrides. The list was
                // a bare by-name lookup, so `u.getMove("x")` on DotaPocketUnit picked whichever
                // same-named function the index happened to hold first — the unannotated PURE
                // declaration — and the binding beside it never reached the call site.
                val overloads =
                    resolveSymbols(funcName)
                        .filterIsInstance<KtNamedFunction>()
                        .sortedBy { receiverTypeDistance(it, receiverFqn) }
                if (overloads.size > 1) {
                    overloads.firstOrNull { sourceFunctionParamsMatch(it, types.argTypeFqns.orEmpty()) }
                        ?: overloads.firstOrNull { !sourceFunctionHasKnownArgMismatch(it, types.argTypeFqns.orEmpty()) }
                        ?: rawResolved
                } else if (sourceFunctionHasKnownArgMismatch(rawResolved, types.argTypeFqns.orEmpty())) {
                    null
                } else {
                    rawResolved
                }
            } else {
                rawResolved
            }
        // The emission layer's `::class` gate, applied at RESOLUTION: an EXTENSION sharing a
        // native member's name only claims the callee when the call passes a class literal —
        // otherwise the member's rename must win. Without this, importing the KClass overload
        // made `unit.findModifierByName("x")` emit the UN-renamed lowercase member (a nil
        // method in-engine) because the extension mock's param types resolve as unknowable
        // (#100 — the jar-face mock has no readable typeReference).
        // A SOURCE extension with READABLE param types keeps normal arg-type overload
        // resolution (a `ping(PlayerController)` overload legitimately beats the member for
        // a PlayerController arg). The gate only covers candidates whose params CAN'T be
        // inspected (classpath mocks) or that declare a KClass param — those are the
        // KClass-overload pairs whose discrimination is the `::class` literal.
        val gateApplies =
            overloadResolved is KtNamedFunction &&
                overloadResolved.enclosingClassSimpleName() == null &&
                (
                    // A jar-face mock's params are UNINSPECTABLE by construction —
                    // createKtFunctionMock writes `Any?` placeholders — so its presence alone
                    // can never out-argue the member's rename (#100).
                    overloadResolved.getUserData(CLASSPATH_ORIGIN) != null ||
                        overloadResolved.valueParameters.any { p ->
                            val text = p.typeReference?.text
                            text == null || text.substringBefore('<').substringAfterLast('.').trim() == "KClass"
                        }
                )
        // The frontend's verdict outranks the gate: an extension it did NOT pick is not a candidate at
        // all, whatever its parameters look like.
        val memberWins =
            frontendResolvedToMember &&
                overloadResolved is KtNamedFunction &&
                overloadResolved.receiverTypeReference != null
        val resolved =
            if (memberWins ||
                (
                    gateApplies &&
                        key.argCount != null && !types.hasKClassArg &&
                        receiverFqn != null &&
                        classpathDeclaresMemberFunction(receiverFqn, funcName)
                )
            ) {
                null
            } else {
                overloadResolved
            }
        // Prefer an IMPORTED classpath extension overload (e.g. a library `fun Unit.addBehavior(
        // …, KClass<out ModifierLua>, …)`) when no member of the receiver matches the call's args — the
        // classpath analog of the source-extension overload resolution above (#4 covered only source). Safe
        // to try unconditionally: it returns null unless a member mismatches AND an extension positively
        // matches, so it never hijacks a normal member call.
        // Same `::class` gate for the imported-extension attempt: when the receiver's
        // classpath type declares the member and the call proves no KClass argument, the
        // member's rename wins — the facade-metadata matcher is too lenient to be trusted
        // with the discrimination (#100, widened to resolved KClass types in #126).
        if (resolved == null && receiverFqn != null && types.argTypeFqns != null &&
            (types.hasKClassArg || !classpathDeclaresMemberFunction(receiverFqn, funcName))
        ) {
            // A SOURCE receiver type grounds to its CLASSPATH supertype root for the jar-face
            // match — forName can never load the source interface itself, so without the
            // substitution every source-subtype receiver (PocketUnit : BaseNPCCreature) fell
            // back to the native member rename here (#126).
            val jarReceiverFqn =
                if (forNameOrPropertyType(receiverFqn) == null) {
                    classpathSupertypeRoot(receiverFqn) ?: receiverFqn
                } else {
                    receiverFqn
                }
            file.let { f ->
                resolveImportedExtensionNativeName(f, funcName, jarReceiverFqn, types.argTypeFqns.orEmpty())?.let { return it }
            }
        }
        // A SOURCE receiver type that declares no such member inherits it from its CLASSPATH
        // supertype root — resolve the rename there (`unit.addNoDraw()` on a source interface
        // extending the engine type → `AddNoDraw`). Same substitution the property path makes
        // in resolveMemberPropertyAccess.
        val effectiveFqn =
            if (resolved == null && receiverFqn != null && forNameOrPropertyType(receiverFqn) == null) {
                classpathSupertypeRoot(receiverFqn) ?: receiverFqn
            } else {
                receiverFqn
            }
        return KtoxTiming.count("rcnn.resolveNativeName") {
            resolveNativeNameTyping(resolved, funcName, effectiveFqn, null, file, types.provider)
        }
    }

    /**
     * True when [receiverFqn]'s compiled class (or, for a source type, its classpath supertype
     * root) declares a member function named [name] — the collision test behind the `::class`
     * gate in [resolveCallNativeName] (#100). Mangled value-class getters match; `$annotations`
     * carriers never do.
     */
    private fun classpathDeclaresMemberFunction(
        receiverFqn: String,
        name: String,
    ): Boolean {
        val cls =
            forNameOrPropertyType(receiverFqn)
                ?: classpathSupertypeRoot(receiverFqn)?.let { forNameOrPropertyType(it) }
                ?: return false
        return cls.methods.any {
            !it.name.contains("\$annotations") && (it.name == name || it.name.startsWith("$name-"))
        }
    }

    /**
     * Positions of [args] whose expression is a `::class` LITERAL bound to a `kotlin.reflect.KClass`
     * parameter DECLARED by a NATIVE (`@NativeName`) member function [funcName] of the receiver's
     * classpath type — grounded like [classpathDeclaresMemberFunction] (a SOURCE receiver type
     * resolves through its classpath supertype root; a bare implicit-`this` call through
     * [implicitThisExternRoot]).
     *
     * This is the resolution half of the #231 lowering: a native binding's KClass parameter can only
     * mean the class's REGISTERED name (the simple name — what the panorama snippet auto-injection
     * registers and what Lua's `__ktox_class_name` carries), so the lowering replaces the literal
     * with that name as a string. Scoped to members that themselves carry `@NativeName` AND declare
     * `KClass` at the literal's position: a library EXTENSION taking KClass (the ktox-dota-lib
     * overload family) never matches — it receives the class reference and reads the name at
     * runtime — and the `::class` overload-discrimination gate (#100/#126) is untouched because the
     * natives it guards declare String, not KClass. Positions map to parameters in SOURCE order
     * (same convention as [argumentTypeFqns]).
     */
    fun nativeMemberKClassLiteralArgPositions(
        funcName: String,
        receiverExpr: KtExpression?,
        args: List<org.jetbrains.kotlin.psi.ValueArgument>,
        ownerClass: KtClassOrObject?,
    ): List<Int> {
        val literalPositions =
            args.indices.filter { args[it].getArgumentExpression() is KtClassLiteralExpression }
        if (literalPositions.isEmpty()) return emptyList()
        val receiverFqn =
            (
                if (receiverExpr != null) {
                    getReceiverFqn(receiverExpr, ownerClass)
                } else {
                    ownerClass?.let { implicitThisExternRoot(it, funcName, args.size) }
                }
            ) ?: return emptyList()
        val cls =
            forNameOrPropertyType(receiverFqn)
                ?: classpathSupertypeRoot(receiverFqn)?.let { forNameOrPropertyType(it) }
                ?: return emptyList()
        val candidates =
            cls.methods.filter { m ->
                m.name == funcName &&
                    m.parameterCount == args.size &&
                    m.annotations.any { it.annotationClass.simpleName == "NativeName" }
            }
        if (candidates.isEmpty()) return emptyList()
        return literalPositions.filter { i ->
            candidates.any { it.parameterTypes[i].name == "kotlin.reflect.KClass" }
        }
    }

    /**
     * True when [fn]'s parameters POSITIVELY match the call's [argTypeFqns]: same arity, no known mismatch,
     * and at least one argument's type simple-name equals its parameter's — so overload selection picks the
     * specific matching overload rather than merely a non-conflicting one.
     */

    /**
     * How well [fn] fits a call with [argTypeFqns] — 0 for a parameter-type match, 1 for one that is
     * merely arity-compatible with no known mismatch, null when it cannot take the call at all.
     *
     * A rank rather than a boolean because a numeric literal types loosely: `getMove(0)` is
     * arity-compatible with BOTH the Int and the String overload, and only the positive parameter
     * match separates them. Answering "acceptable" for both would report an ambiguity that the call
     * site plainly resolves.
     */
    fun functionArgumentRank(
        fn: KtNamedFunction,
        argTypeFqns: List<String?>?,
    ): Int? {
        if (argTypeFqns == null) return 1
        if (sourceFunctionParamsMatch(fn, argTypeFqns)) return 0
        if (sourceFunctionHasKnownArgMismatch(fn, argTypeFqns)) return null
        if (fn.valueParameters.size != argTypeFqns.size) return null
        return 1
    }
    private fun sourceFunctionParamsMatch(
        fn: KtNamedFunction,
        argTypeFqns: List<String?>,
    ): Boolean {
        val params = fn.valueParameters
        if (params.size != argTypeFqns.size) return false
        if (sourceFunctionHasKnownArgMismatch(fn, argTypeFqns)) return false
        return params.indices.any { i ->
            val argSimple = argTypeFqns[i]?.substringAfterLast('.')?.trimEnd('?') ?: return@any false
            val paramSimple =
                params[i]
                    .typeReference
                    ?.text
                    ?.substringBefore(
                        "<",
                    )?.substringAfterLast('.')
                    ?.trim()
                    ?.trimEnd('?')
                    ?: return@any false
            paramSimple == argSimple
        }
    }

    /**
     * True when [fn]'s value parameters and the call's [argTypeFqns] are the same arity but at least one
     * argument has a KNOWN reference type whose simple name differs from the parameter's declared type
     * simple name — i.e. this overload can't accept the call. Scalar/numeric/unknown args never flag a
     * mismatch (their literal types are ambiguous), mirroring the classpath overload matcher.
     */
    private fun sourceFunctionHasKnownArgMismatch(
        fn: KtNamedFunction,
        argTypeFqns: List<String?>,
    ): Boolean {
        val params = fn.valueParameters
        // ARITY is a real mismatch too (defaults allow FEWER args, never more): a no-arg
        // call can't be a one-param overload — leaving it resolved let an imported KClass
        // overload claim `u.removeSelf()` and lose the native member's rename (#100).
        val requiredParams = params.count { !it.hasDefaultValue() }
        if (argTypeFqns.size < requiredParams || argTypeFqns.size > params.size) return true
        if (params.size != argTypeFqns.size) return false
        for (i in params.indices) {
            val argFqn = argTypeFqns[i] ?: continue
            // A FUNCTION TYPE is incomparable by simple name on either side: `() -> Any?` has no
            // dotted tail to reduce, and the oracle types the argument as `FunctionN`. So every
            // lambda / function-value argument read as a KNOWN mismatch and dropped the resolved
            // callee — carrying its @NativeName away with it, which is how `ktoxTimersCall(cb)`
            // emitted its SOURCE name and killed the timer pump on the first callback (#187).
            // Incomparable is not KNOWN-wrong: the compiler already type-checked this call.
            if (isFunctionTypeParam(params[i]) || isFunctionTypeName(argFqn)) continue
            val argSimple = argFqn.substringAfterLast('.').trimEnd('?')
            val paramSimple =
                params[i]
                    .typeReference
                    ?.text
                    ?.substringBefore("<")
                    ?.substringAfterLast('.')
                    ?.trim()
                    ?.trimEnd('?')
                    ?: continue
            // Only NUMERIC-vs-NUMERIC is ambiguous (an Int literal may widen to Float/Long/Double/…); skip
            // those. A scalar arg against a non-numeric param (e.g. Int vs String) IS a real mismatch.
            if (isNumericSimpleName(argSimple) && isNumericSimpleName(paramSimple)) continue
            if (paramSimple.equals(argSimple, ignoreCase = false)) continue
            // A SUBTYPE passed where its supertype is declared is CONFORMANT, not a mismatch —
            // treating it as one dropped the source symbol and let a same-named classpath member's
            // rename hijack the call (#78: `UnitUtil.isAlive(pocketUnit)` against
            // `fun isAlive(unit: BaseNPC?)` emitted `UnitUtil.IsAlive` — a nil field).
            if (argTypeConformsTo(argFqn, paramSimple)) continue
            return true
        }
        return false
    }

    /** Whether [param] is declared with a function type (`() -> Unit`), nullable wrapper included. */
    private fun isFunctionTypeParam(param: KtParameter): Boolean {
        val element = param.typeReference?.typeElement
        return element is KtFunctionType || (element as? KtNullableType)?.innerType is KtFunctionType
    }

    /** Whether [typeFqn] names a Kotlin function type — `kotlin.Function0`, `kotlin.reflect.KFunction1`, … */
    private fun isFunctionTypeName(typeFqn: String): Boolean {
        val simple = typeFqn.substringBefore('<').trimEnd('?').substringAfterLast('.')
        return FUNCTION_TYPE_NAME.matches(simple) || typeFqn.contains("->")
    }

    /**
     * True when the type named by [argFqn] IS [paramSimple] or inherits it: walks the SOURCE
     * supertype chain (collecting every supertype simple name, resolved or not) and crosses into
     * the classpath via reflection where the chain leaves the source set. Simple-name matching,
     * consistent with the rest of overload selection.
     */
    private fun argTypeConformsTo(
        argFqn: String,
        paramSimple: String,
    ): Boolean {
        if (paramSimple == "Any") return true
        val normalized = argFqn.substringBefore('<').trimEnd('?')
        if (normalized.substringAfterLast('.') == paramSimple) return true
        val sourceCls = sourceClassByFqn(normalized)
        if (sourceCls != null) {
            val seen = mutableSetOf<String>()
            fun walk(cls: KtClassOrObject): Boolean {
                for (entry in cls.superTypeListEntries) {
                    val superName =
                        entry.typeReference
                            ?.text
                            ?.substringBefore('<')
                            ?.substringBefore('(')
                            ?.trim() ?: continue
                    if (!seen.add(superName)) continue
                    if (superName.substringAfterLast('.') == paramSimple) return true
                    val sourceSuper =
                        resolveSymbols(superName)
                            .filterIsInstance<KtClassOrObject>()
                            .firstOrNull()
                    if (sourceSuper != null) {
                        if (walk(sourceSuper)) return true
                    } else {
                        val fqn = resolveFqn(superName, cls.containingKtFile) ?: continue
                        if (classpathTypeConformsTo(fqn, paramSimple)) return true
                    }
                }
                return false
            }
            return walk(sourceCls)
        }
        return classpathTypeConformsTo(normalized, paramSimple)
    }

    /** Reflection walk of a CLASSPATH type's superclass/interface closure for [paramSimple]. */
    private fun classpathTypeConformsTo(
        fqn: String,
        paramSimple: String,
    ): Boolean {
        val start = forNameOrPropertyType(fqn) ?: return false
        val queue = ArrayDeque<Class<*>>().apply { add(start) }
        val seen = mutableSetOf<Class<*>>()
        while (queue.isNotEmpty()) {
            val c = queue.removeFirst()
            if (!seen.add(c)) continue
            if (c.simpleName == paramSimple) return true
            c.superclass?.let { queue.add(it) }
            queue.addAll(c.interfaces)
        }
        return false
    }

    /**
     * Best-effort resolution of each call argument's Kotlin type FQN, for overload selection. A `null`
     * entry means the type couldn't be determined (treated as a wildcard during matching). Literals are
     * mapped directly; everything else defers to [getReceiverFqn] (locals, members, call results, etc.).
     */
    fun argumentTypeFqns(
        args: List<org.jetbrains.kotlin.psi.ValueArgument>,
        ownerClass: KtClassOrObject?,
    ): List<String?> = args.map { arg -> arg.getArgumentExpression()?.let { expressionTypeFqn(it, ownerClass) } }

    /** The type an ARGUMENT expression carries, as [argumentTypeFqns] reads it — for a named infix's right operand too. */
    fun expressionTypeFqn(
        e: KtExpression,
        ownerClass: KtClassOrObject?,
    ): String? =
        when (e) {
            is KtStringTemplateExpression -> "kotlin.String"
            is KtClassLiteralExpression -> "kotlin.reflect.KClass"
            is KtConstantExpression -> constantTypeFqn(e)
            else -> getReceiverFqn(e, ownerClass)
        }

    /**
     * Fully resolves how `receiver.propName` is accessed — the RECEIVER-SCOPED native name and whether the
     * access is a function call — in ONE core call, so a language module never re-orchestrates the pieces
     * (getReceiverFqn → resolveSourceSymbolForReceiver → resolvePropertyAccess). @NativeName resolution is
     * owned by core and is identical for every target; the language only FORMATS the returned name/kind in
     * its own syntax (`recv:Name()` / `recv.Name` / `recv->Name()`). ALWAYS call this rather than the
     * pieces — re-orchestrating per language is how targets diverge and reintroduce cross-type borrows.
     */
    fun resolveMemberPropertyAccess(
        receiverExpr: KtExpression?,
        propName: String,
        isSetter: Boolean,
        ownerClass: KtClassOrObject?,
    ): PropertyAccessInfo {
        // A CLASSPATH program property the frontend bound the selector to reads and writes through
        // the accessor its descriptor declares ([KtoxAnalysis.boundPropertyOf]) — the face the
        // library's own emitter wrote for it — ahead of every by-name route below: the classpath
        // rename walk finds no `@NativeName` on such a property and reads every getter-backed one
        // as a field, nil. A property the descriptor reads as a FIELD takes the by-name route; a
        // plain field is a plain field on both.
        // An ENUM ENTRY is not a renameable field. A program's enum may carry `@NativeName` on its entries, but there
        // the name is the VALUE the entry holds, and ktox emits the enum as a table whose members are the Kotlin
        // entry names - so renaming the read here spelled `Type.reserveUnit` for an enum that arrived in a JAR and
        // `Type.RESERVE_UNIT` for the same enum in source, against a table that only ever had the latter. The HOST's
        // enums keep their own spelling, which is what [isHostDeclaredEnum] asks.
        getReceiverFqn(receiverExpr, ownerClass)?.let { fqn ->
            if (isProgramEnumEntry(fqn, propName)) {
                return PropertyAccessInfo(propName, isFunctionCall = false)
            }
        }
        // A property an ENUM stores for its entries ([KtoxLoweringPass.ENUM_PROPERTY_READ]) is a slot of the enum's
        // table for it, read and written in place, whatever supertype's property it overrides.
        qualifiedSelectorOf(receiverExpr, propName)?.let { selector ->
            if ((selector.parent as? KtQualifiedExpression)?.getUserData(KtoxLoweringPass.ENUM_PROPERTY_READ) != null) {
                return PropertyAccessInfo(propName, isFunctionCall = false)
            }
        }
        boundPropertyAccessor(receiverExpr, propName, isSetter)?.let { return PropertyAccessInfo(it, isFunctionCall = true) }
        // A member of an OBJECT LITERAL, as the frontend bound it (`val g = object : Greeter { .. }`, then `g.who`),
        // decides its own access: the literal's type names no class, so the by-name routes below never find it, and
        // a getter-only `who` read as a field was nil.
        objectLiteralMemberOf(receiverExpr, propName)?.let {
            return resolvePropertyAccess(it, propName, null, isSetter, receiverExpr?.containingKtFile)
        }
        // An enum's getter-only body property is an extension on the enum (KtoxLoweringPass.lowerEnumGetterProperties),
        // whose free getter is its only face; the frontend bound the read as a MEMBER's, which bars every extension
        // face below.
        enumGetterPropertyAccess(receiverExpr, propName, isSetter)?.let { return it }
        // A MEMBER always beats a same-named extension, and the frontend has already bound the
        // selector. On `DotaUnit : BaseNPC, PureUnit`, `unit.dota.health` is BaseNPC's member even
        // inside `val PureUnit.health`'s own getter; by name, the extension claimed it, so the getter
        // called itself and the write became a plain field. No extension face below may claim a
        // selector the frontend bound to a member.
        val bindsMember = qualifiedSelectorOf(receiverExpr, propName)?.let { KtoxAnalysis.bindsMemberProperty(it) } == true
        val rawFqn = getReceiverFqn(receiverExpr, ownerClass)
        // getReceiverFqn's LAST resort GUESSES the receiver's bare name as a class/object name
        // (correct for `Timers.method` statics). When that guess grounds to NOTHING — neither a
        // source symbol nor a loadable classpath class — it is just the variable name and must
        // count as UNATTRIBUTABLE, or it defeats every downstream reachability guard (pocket2:
        // comparator param `a` typed as the phantom class "a", so `a.order` borrowed an
        // unrelated class's custom getter and emitted a nonexistent `a.getOrder()`).
        val rawReceiverName = (receiverExpr as? KtNameReferenceExpression)?.getReferencedName()
        val receiverFqn =
            rawFqn?.takeUnless { fqn ->
                rawReceiverName != null &&
                    fqn.substringAfterLast('.') == rawReceiverName &&
                    symbolIndex.firstByFqn(fqn) == null &&
                    resolveSymbols(rawReceiverName).none { it is KtClassOrObject } &&
                    runCatching { forNameOrPropertyType(fqn) }.getOrNull() == null
            }
        // The receiver's OWN plain declaration of the name - a constructor `val`/`var`, or a property with no accessor
        // body, no delegate and no @NativeName - is a FIELD, whatever another class declares under the name: with
        // `H(var hp: Int)` beside a `Tank` whose `hp` has a setter body, `h.hp += 10` on an H reached Tank's `setHp`,
        // a method H has not got, once the receiver was a lowered `let`'s parameter carrying only the type.
        val half = memberPropertyAccessByType(receiverFqn, propName, isSetter, bindsMember, ownerClass)
        half.answer?.let { return it }
        // …then a member the receiver's own extern interface leaves UNBOUND and an extern
        // SUB-interface binds to an engine name (the split pure/engine face): the one step that reads the node.
        if (!isSetter && receiverExpr != null) {
            externSubInterfaceBoundProperty(receiverFqn, half.resolved, propName, receiverExpr)
                ?.let { return it }
        }
        // …then the EXTERN-INTERFACE default, whose receiver is an engine handle that may carry
        // nothing at all (see [externInterfaceDefaultFreeName]).
        if (!isSetter) {
            externInterfaceDefaultAccess(receiverFqn, half.resolved, propName)?.let { return it }
        }
        return resolvePropertyAccess(half.resolved, propName, half.effectiveFqn, isSetter, file)
    }

    /** What [memberPropertyAccessByType] was asked, per file: the receiver's type, the property, the access and the asker. */
    private data class MemberPropertyAccessKey(
        val receiverFqn: String?,
        val propName: String,
        val isSetter: Boolean,
        val bindsMember: Boolean,
        val ownerClass: KtClassOrObject?,
    )

    /**
     * The receiver-type half of a property access: its answer, or, where the chain reached the one step that reads the
     * receiver NODE (an extern sub-interface's binding) without one, the declaration it resolved and the type it settled on,
     * for the caller to finish with.
     */
    private class TypeHalf(
        val answer: PropertyAccessInfo?,
        val resolved: KtNamedDeclaration?,
        val effectiveFqn: String?,
    )

    private val memberPropertyAccessByTypeMemo = HashMap<MemberPropertyAccessKey, TypeHalf>()

    /**
     * [resolveMemberPropertyAccess]'s answer once the receiver's TYPE is known: a function of that type, the property, the
     * access and the asking class alone - asked once per (type, property) for this file, where a generated table's
     * fifteen thousand `kv.x = v` asked it fifteen thousand times, each a walk of the class's members, the symbol index
     * and the classpath.
     */
    private fun memberPropertyAccessByType(
        receiverFqn: String?,
        propName: String,
        isSetter: Boolean,
        bindsMember: Boolean,
        ownerClass: KtClassOrObject?,
    ): TypeHalf =
        KtoxTiming.count("resolution.memberPropertyAccessByType") {
            memberPropertyAccessByTypeMemo.getOrPut(MemberPropertyAccessKey(receiverFqn, propName, isSetter, bindsMember, ownerClass)) {
                KtoxTiming.count("resolution.memberPropertyAccessByType.miss") {
                    memberPropertyAccessByTypeUncached(receiverFqn, propName, isSetter, bindsMember, ownerClass)
                }
            }
        }

    private fun memberPropertyAccessByTypeUncached(
        receiverFqn: String?,
        propName: String,
        isSetter: Boolean,
        bindsMember: Boolean,
        ownerClass: KtClassOrObject?,
    ): TypeHalf {
        var resolvedOut: KtNamedDeclaration? = null
        var effectiveOut: String? = null
        val answer: PropertyAccessInfo? =
            run {
            if (receiverFqn != null && declaresPlainProperty(receiverFqn, propName)) {
                return@run PropertyAccessInfo(propName, isFunctionCall = false)
            }
            val resolved = resolveSymbolForReceiver(propName, receiverFqn)?.takeUnless { bindsMember && it.isExtensionCallable() }
            // An UNATTRIBUTABLE receiver with no resolved symbol falls back to a bare-name
            // classpath accessor rename — a guess. When SOME source class declares this name as
            // a PLAIN property (no annotations, no accessor bodies), the guess is wrong more
            // often than right: `score.streak` on the shared PlayerScore wire class converted
            // to `GetStreak` reads AND writes while the object's real key stayed `streak`
            // (pocket2 KTOX-ISSUES #49). Engine-only names (no source declaration) keep the
            // classpath rename.
            if (receiverFqn == null && resolved == null && sourceDeclaresPlainProperty(propName)) {
                return@run PropertyAccessInfo(propName, false)
            }
            // Same reachability rule for SOURCE-member claims: with an unattributable receiver,
            // a member of a class OUTSIDE the owner chain cannot be confirmed as the target —
            // converting the read to ITS accessor is a guess (pocket2: `a.order` on a plain
            // graph-node wire object borrowed PlayerFrame's `val order get() = …` and emitted a
            // nonexistent `a.getOrder()` call).
            if (receiverFqn == null && resolved != null &&
                resolved.getUserData(CLASSPATH_ORIGIN) == null
            ) {
                val container = resolved.containingClassOrObject
                // An @NativeName-annotated member is an explicit binding declaration — it keeps
                // the historic by-name resolution. Only UNANNOTATED accessor conversions (a
                // plain `val order get() = …` on some unrelated class) are guesses.
                val unannotated =
                    resolved.annotationEntries.none { it.shortName?.asString() == "NativeName" }
                if (container != null && unannotated && !ownerChainContains(ownerClass, container.name)) {
                    return@run PropertyAccessInfo(propName, false)
                }
            }
            // A SOURCE receiver type that declares no such member inherits it from its CLASSPATH
            // supertype root — resolve the accessor there (`ability.level` on a source interface
            // extending BaseAbility → `SetLevel` from the engine type).
            val effectiveFqn =
                if (resolved == null && receiverFqn != null && forNameOrPropertyType(receiverFqn) == null) {
                    classpathSupertypeRoot(receiverFqn) ?: receiverFqn
                } else {
                    receiverFqn
                }
            resolvedOut = resolved
            effectiveOut = effectiveFqn
            // An EXTENSION PROPERTY reads as a FREE getter call — `<Prefix>_<name>(recv)`. A member
            // face needs the receiver to carry the class's dispatch, and an extension's receivers may
            // not: a native class table may never exist as a global in the running VM (#86), and a
            // …the AMBIGUOUS name first: several extension properties share it, so the ONE the
            // receiver's type selects has to be chosen before any single-candidate branch guesses.
            if (!isSetter && !bindsMember) {
                val srcResolverForAmbiguous: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject? = { simple ->
                    resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
                }
                extensionPropertyFreeName(propName, receiverFqn, srcResolverForAmbiguous)?.let { freeName ->
                    return@run PropertyAccessInfo(freeName, isFunctionCall = true, isFreeFunction = true)
                }
            }
            // networked snapshot never went through a constructor at all (#247). Source-declared first
            // (recomputed from the declaration — the index tree carries no lowering stamps):
            if (!isSetter && resolved is KtProperty && resolved.receiverTypeReference != null &&
                // POSITIVE receiver-type match required (#163): a same-named plain FIELD read on
                // an unattributable or UNRELATED receiver must never ride the extension's free
                // face — `cfg.types` on a CONFIG object hijacked `val PocketUnit.types` and
                // called FindAllModifiers on a plain data table at runtime.
                receiverMatchesExtensionReceiver(receiverFqn, resolved)
            ) {
                val srcResolver: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject? = { simple ->
                    resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
                }
                resolved.extensionFreeReceiverPrefix(srcResolver)?.let { prefix ->
                    // The property's own @NativeName renames the free function's suffix, matching
                    // the declaration emission.
                    val emittedName = resolved.declaredNativeName() ?: propName
                    return@run PropertyAccessInfo("${prefix}_$emittedName", isFunctionCall = true, isFreeFunction = true)
                }
            }
            // The SETTER half of the source extension face. An extension property has no storage, so
            // a `var` one emits a getter/setter PAIR of free functions and the assignment has to reach
            // the second — the guarded fallback below writes a FIELD instead, which is nil forever.
            //
            // Selected by the RECEIVER, not by the by-name symbol: `level` is declared on PocketUnit
            // (a val) and on PocketMove (a var), and the name alone picked the first — so a write
            // through a move fell straight through this branch.
            if (isSetter && !bindsMember && !memberClaimsName(resolved, receiverFqn)) {
                selectExtensionPropertySetter(propName, receiverFqn)?.let { winner ->
                    val srcResolver: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject? = { simple ->
                        resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
                    }
                    winner.extensionFreeReceiverPrefix(srcResolver)?.let { prefix ->
                        val emittedName = winner.declaredNativeName() ?: propName
                        return@run PropertyAccessInfo(
                            extensionFreeSetterName(prefix, emittedName),
                            isFunctionCall = true,
                            isFreeFunction = true,
                        )
                    }
                }
            }
            // …then the IMPORTED classpath face (compiled `val R.name get() = …`, e.g.
            // ktox-dota-lib's `BaseNPC.valid`). Members and source symbols keep first claim; a
            // plain field read of the name would be nil.
            //
            // A source extension of the SAME NAME on an UNRELATED receiver is not a claim on this
            // read — it was already declined above by the positive receiver match. Letting it block
            // the classpath face is how `parent.valid` (the lib's `<T : BaseNPC> T.valid`) became a
            // field read wherever a project also declared `<T : PocketUnit> T.valid`: nil at runtime,
            // silently, at every one of pocket2's ten teardown guards.
            val sourceExtensionDeclined =
                resolved is KtProperty && resolved.receiverTypeReference != null &&
                    !receiverMatchesExtensionReceiver(receiverFqn, resolved)
            if ((resolved == null || sourceExtensionDeclined) && !isSetter && !bindsMember && effectiveFqn != null) {
                resolveImportedExtensionPropertyGetterInfo(file, propName, effectiveFqn)?.let { (_, freeName) ->
                    return@run PropertyAccessInfo(freeName, isFunctionCall = true, isFreeFunction = true)
                }
            }
            return@run null
            }
        return TypeHalf(answer, resolvedOut, effectiveOut)
    }

    /**
     * The accessor a qualified access `receiver.propName` calls when the frontend bound its
     * selector to a CLASSPATH program property that reads or writes through one — the stamp a
     * respelled bare access carries ([KtoxLoweringPass.RESOLVED_PROPERTY]), else the binding of a
     * selector the source spelled — or null: a field, a source declaration, an unbound selector.
     */
    private fun boundPropertyAccessor(
        receiverExpr: KtExpression?,
        propName: String,
        isSetter: Boolean,
    ): String? {
        val selector = qualifiedSelectorOf(receiverExpr, propName) ?: return null
        val bound = selector.getUserData(KtoxLoweringPass.RESOLVED_PROPERTY) ?: KtoxAnalysis.boundPropertyOf(selector) ?: return null
        return if (isSetter) bound.setter else bound.getter
    }

    /** The free getter a read of an enum getter property calls ([enumOfGetterProperty]): `<Enum>_<name>(entry)`. */
    private fun enumGetterPropertyAccess(
        receiverExpr: KtExpression?,
        propName: String,
        isSetter: Boolean,
    ): PropertyAccessInfo? {
        if (isSetter) return null
        val selector = qualifiedSelectorOf(receiverExpr, propName) ?: return null
        val property = KtoxAnalysis.declarationOfReference(selector) as? KtProperty ?: return null
        val enum = property.enumOfGetterProperty() ?: enumTakingDefaultGetter(receiverExpr, property) ?: return null
        // The prefix the moved extension's own emission takes (extensionFreeReceiverPrefix of a source receiver).
        val prefix =
            enum.annotationEntries.firstOrNull { it.shortName?.asString() == "NativeName" }?.let { enum.nativeName() }
                ?: enum.name
                ?: return null
        return PropertyAccessInfo("${prefix}_${property.declaredNativeName() ?: propName}", isFunctionCall = true, isFreeFunction = true)
    }

    /**
     * The enum whose entry [receiverExpr] is, when [property] is an interface's property with a default getter: the enum
     * takes the default, and its emission declares the function that answers it for an entry
     * ([KtoxLoweringPass.ENUM_ENTRY_MEMBERS]).
     */
    private fun enumTakingDefaultGetter(
        receiverExpr: KtExpression?,
        property: KtProperty,
    ): KtClass? {
        receiverExpr ?: return null
        if (property.getter?.bodyExpression == null || property.receiverTypeReference != null) return null
        if ((property.containingClassOrObject as? KtClass)?.isInterface() != true) return null
        val enumName =
            KtoxAnalysis.enumTypeName(receiverExpr)
                ?: receiverExpr.getUserData(KtoxAnalysis.SYNTHESIZED_TYPE)?.removeSuffix("?")?.substringAfterLast('.')
                ?: return null
        return enumsWithSupertypes.firstOrNull { it.name == enumName }
    }

    /** The object literal's own property the qualified access `receiverExpr.propName` is bound to, or null. */
    private fun objectLiteralMemberOf(
        receiverExpr: KtExpression?,
        propName: String,
    ): KtProperty? {
        val selector = qualifiedSelectorOf(receiverExpr, propName) ?: return null
        val declaration = KtoxAnalysis.declarationOfReference(selector) as? KtProperty ?: return null
        val owner = declaration.containingClassOrObject as? org.jetbrains.kotlin.psi.KtObjectDeclaration ?: return null
        return declaration.takeIf { owner.isObjectLiteral() }
    }

    /** The selector of the qualified access `receiverExpr.propName` whose receiver [receiverExpr] is, or null. */
    private fun qualifiedSelectorOf(
        receiverExpr: KtExpression?,
        propName: String,
    ): KtNameReferenceExpression? {
        val qualified = receiverExpr?.parent as? KtQualifiedExpression ?: return null
        if (qualified.receiverExpression !== receiverExpr) return null
        val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: return null
        return selector.takeIf { it.getReferencedName() == propName }
    }

    /**
     * The engine-accessor read of a property the receiver's extern interface declares but does NOT
     * bind, where an extern sub-interface binds it — `u.alive` on the pure `PocketUnit` reaching
     * `u:IsAlive()` because `DotaPocketUnit` binds it one level down.
     *
     * The pure interface exists so game rules can name a member without naming an engine method,
     * and an `override` cannot carry the rename either: callers hold the BASE, and renaming the
     * base is the thing the split forbids. So the binding lives below, and this walks down to find
     * it. Without it the read used the pure member's own generated accessor name — a method no
     * engine handle has, answering nil.
     */
    private fun externSubInterfaceBoundProperty(
        receiverFqn: String?,
        resolved: KtNamedDeclaration?,
        propName: String,
        receiverExpr: KtExpression,
    ): PropertyAccessInfo? {
        val property = resolved as? KtProperty ?: return null
        if (property.getUserData(CLASSPATH_ORIGIN) != null) return null
        if (property.receiverTypeReference != null) return null
        if ((property.containingClassOrObject as? KtClass)?.isInterface() != true) return null
        // A member that binds or names ITSELF is already answered; only an unbound one looks down.
        if (property.nativeName("get") != null || property.nativeName() != null) return null
        if (property.getter?.bodyExpression != null && !property.isExternalBinding()) return null
        val iface = externInterfaceForReceiver(receiverFqn) ?: return null
        val answer =
            externSubInterfaceAnswer(iface, propName, "get", receiverExpr) {
                if (it is KtProperty) 0 else null
            } ?: return null
        if (answer is ExternSubInterfaceAnswer.FreeFunction) {
            receiverExpr.containingKtFile.requireExternOwner(answer.owner)
        }
        return PropertyAccessInfo(
            answer.name,
            isFunctionCall = true,
            isFreeFunction = answer is ExternSubInterfaceAnswer.FreeFunction,
        )
    }

    /**
     * The FREE-function read of a default-bodied member reached through an EXTERN interface, or
     * null for every other shape.
     *
     * Gated on the RECEIVER's static type rather than the declaring one: `a.moveId` where
     * `a: DotaPocketMove` is a read off an engine handle whether the default was declared on
     * DotaPocketMove or inherited from a plain interface above it, and the handle carries the
     * member only when ktox emitted its class. The member form answered nil on every other handle
     * — silently, which is how a move disappeared from pocket2's AI with a green build.
     *
     * A CLASSPATH-derived declaration is excluded: its accessors are the engine's, and the engine
     * handle does carry those.
     */
    private fun externInterfaceDefaultAccess(
        receiverFqn: String?,
        resolved: KtNamedDeclaration?,
        propName: String,
    ): PropertyAccessInfo? {
        val property = resolved as? KtProperty ?: return null
        if (property.getUserData(CLASSPATH_ORIGIN) != null) return null
        if (property.receiverTypeReference != null) return null
        if (property.containingClassOrObject?.let { it as? KtClass }?.isInterface() != true) return null
        if (!property.isOwnInterfaceDefault()) return null
        val iface = externInterfaceForReceiver(receiverFqn) ?: return null
        return PropertyAccessInfo(
            externInterfaceDefaultFreeName(iface, externInterfaceDefaultAccessorName(propName)),
            isFunctionCall = true,
            isFreeFunction = true,
        )
    }

    /**
     * How far [decl]'s declaring type is from the type named by [receiverFqn], walking SUPERTYPES:
     * 0 for the receiver's own type, 1 for a direct supertype, and so on; [UNRELATED_DISTANCE] when
     * the declaring type is nowhere in the chain (or the receiver has no resolvable type).
     *
     * Overload arbitration sorts on this so an OVERRIDE beats the declaration it overrides. Without
     * it the by-name index order decided, which is not a decision at all.
     */
    fun receiverTypeDistance(
        decl: KtNamedDeclaration,
        receiverFqn: String?,
    ): Int = supertypeDistance(decl.containingClassOrObject?.name, receiverFqn)

    /**
     * How far [targetName] is from the type named by [receiverFqn], walking SUPERTYPES: 0 when it IS
     * that type, 1 for a direct supertype, and so on; [UNRELATED_DISTANCE] when it is nowhere in the
     * chain (or either name is missing).
     *
     * The one supertype walk both the member face and the EXTENSION face ask, so an override and an
     * extension are ranked against a receiver by the same measure.
     */
    fun supertypeDistance(
        targetName: String?,
        receiverFqn: String?,
    ): Int {
        val target = targetName ?: return UNRELATED_DISTANCE
        val start =
            receiverFqn
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.substringAfterLast('.')
                ?.takeIf { it.isNotEmpty() } ?: return UNRELATED_DISTANCE
        var frontier = listOf(start)
        val seen = mutableSetOf(start)
        var distance = 0
        while (frontier.isNotEmpty() && distance <= MAX_SUPERTYPE_WALK) {
            if (target in frontier) return distance
            val next = mutableListOf<String>()
            for (name in frontier) {
                val cls = resolveSymbols(name).filterIsInstance<KtClassOrObject>().firstOrNull() ?: continue
                for (superName in cls.supertypeSimpleNames()) {
                    if (seen.add(superName)) next += superName
                }
            }
            frontier = next
            distance++
        }
        return UNRELATED_DISTANCE
    }

    /**
     * The FREE-face name of the top-level extension function [source] names for a receiver of type
     * [receiverFqn], with the call's [argTypeFqns] choosing between OVERLOADS — or null when the
     * name is unambiguous here, the receiver cannot be typed, or the choice is genuinely tied.
     *
     * Extension call sites used to be routed by NAME alone, which cannot express either half of
     * this: overloads of a name collapsed onto one entry, and a name declared on several receivers
     * needed the author to annotate the receiver variable because the routing asked only a
     * cheap same-file inference for its type. A lambda parameter typed by the collection it comes
     * from is not an unresolvable receiver — it is one nobody asked the resolver about.
     *
     * A TIE is left alone rather than guessed at, so the existing loud refusal still covers the
     * receivers that genuinely cannot be told apart.
     */
    /**
     * The FREE-getter name of the top-level extension PROPERTY [propName] names for a receiver of
     * type [receiverFqn] — or null when the name is unambiguous here, the receiver cannot be typed,
     * or the choice is genuinely tied.
     *
     * The property half of [extensionCallFreeName], and the same gap: `val <T : PocketUnit> T.valid`
     * and `val <T : PocketMove> T.valid` emit two perfectly distinct functions, and a read through a
     * lambda parameter still could not tell them apart because nobody asked the resolver for the
     * parameter's type. It answered a plain field read — nil at runtime, silently.
     */
    fun extensionPropertyFreeName(
        propName: String,
        receiverFqn: String?,
        resolveSourceClass: (String) -> KtClassOrObject?,
    ): String? {
        if (receiverFqn == null) return null
        // The RAW index, for the same reason the call face uses it: whether a name is declared on
        // several receivers is a fact about the program, not about who can see it.
        val candidates =
            symbolIndex
                .declarationsNamed(propName)
                .filterIsInstance<KtProperty>()
                .filter { it.receiverTypeReference != null && it.parent is org.jetbrains.kotlin.psi.KtFile }
                .distinctBy { it.containingKtFile.name to it.textOffset }
        if (candidates.size < 2) return null
        val scored =
            candidates.mapNotNull { candidate ->
                val distance = supertypeDistance(candidate.extensionReceiverBaseName(), receiverFqn)
                if (distance == UNRELATED_DISTANCE) null else candidate to distance
            }
        if (scored.isEmpty()) return null
        val best = scored.minOf { it.second }
        val winner = scored.filter { it.second == best }.singleOrNull()?.first ?: return null
        val prefix = winner.extensionFreeReceiverPrefix(resolveSourceClass) ?: return null
        return prefix + "_" + (winner.declaredNativeName() ?: propName)
    }

    /**
     * Whether a MEMBER of the receiver's own type claims [propName] — Kotlin resolves to the member,
     * never to an extension, so no extension face may be routed for it.
     */
    private fun memberClaimsName(
        resolved: KtNamedDeclaration?,
        receiverFqn: String?,
    ): Boolean {
        val property = resolved as? KtProperty ?: return false
        if (property.receiverTypeReference != null) return false
        if (property.containingClassOrObject == null) return false
        return receiverTypeDistance(property, receiverFqn) != UNRELATED_DISTANCE
    }

    /**
     * The `var` extension property named [propName] that a receiver of type [receiverFqn] selects —
     * the NEAREST declared receiver type, or null when nothing matches or the choice is tied.
     *
     * The write half of [extensionPropertyFreeName]: unlike a read, a write has no harmless
     * fallback. A plain field write compiles, runs, and stores the value where nothing looks.
     */
    private fun selectExtensionPropertySetter(
        propName: String,
        receiverFqn: String?,
    ): KtProperty? {
        if (receiverFqn == null) return null
        val candidates =
            symbolIndex
                .declarationsNamed(propName)
                .filterIsInstance<KtProperty>()
                .filter { it.isVar && it.receiverTypeReference != null && it.parent is org.jetbrains.kotlin.psi.KtFile }
                .distinctBy { it.containingKtFile.name to it.textOffset }
        val scored =
            candidates.mapNotNull { candidate ->
                val distance = supertypeDistance(candidate.extensionReceiverBaseName(), receiverFqn)
                if (distance == UNRELATED_DISTANCE) null else candidate to distance
            }
        if (scored.isEmpty()) return null
        val best = scored.minOf { it.second }
        return scored.filter { it.second == best }.singleOrNull()?.first
    }

    private fun selectExtensionOverload(
        source: String,
        receiverFqn: String?,
        argTypeFqns: List<String?>?,
    ): KtNamedFunction? {
        val candidates =
            symbolIndex
                .declarationsNamed(source)
                .filterIsInstance<KtNamedFunction>()
                .filter { it.receiverTypeReference != null && it.parent is org.jetbrains.kotlin.psi.KtFile }
                .distinctBy { it.containingKtFile.name to it.textOffset }
        if (candidates.size < 2) return null
        if (receiverFqn == null) {
            // Overloads that all sit on ONE receiver type are told apart by their PARAMETERS, and
            // an unattributable receiver takes nothing away from that: `x?.getMove(name)` through a
            // temp emitted the UNSUFFIXED name — a global nothing defines — while the argument said
            // exactly which of the three it was.
            if (candidates.map { it.extensionReceiverBaseName() }.distinct().size != 1) return null
            val ranked =
                candidates.mapNotNull { candidate ->
                    functionArgumentRank(candidate, argTypeFqns)?.let { candidate to it }
                }
            if (ranked.isEmpty()) return null
            val bestRank = ranked.minOf { it.second }
            return ranked.filter { it.second == bestRank }.singleOrNull()?.first
        }
        val scored =
            candidates.mapNotNull { candidate ->
                val distance = supertypeDistance(candidate.extensionReceiverBaseName(), receiverFqn)
                if (distance == UNRELATED_DISTANCE) return@mapNotNull null
                val rank = functionArgumentRank(candidate, argTypeFqns) ?: return@mapNotNull null
                Triple(candidate, distance, rank)
            }
        if (scored.isEmpty()) return null
        val bestDistance = scored.minOf { it.second }
        val nearest = scored.filter { it.second == bestDistance }
        val bestRank = nearest.minOf { it.third }
        return nearest.filter { it.third == bestRank }.singleOrNull()?.first
    }

    /**
     * The whole FREE-face name of the extension a call selects, or null when the receiver's prefix is
     * not core's to build — a PRIMITIVE receiver, whose prefix each language spells itself.
     */
    fun extensionCallFreeName(
        source: String,
        receiverFqn: String?,
        argTypeFqns: List<String?>?,
        resolveSourceClass: (String) -> KtClassOrObject?,
    ): String? {
        val winner = selectExtensionOverload(source, receiverFqn, argTypeFqns) ?: return null
        return extensionFreeNameOf(winner, resolveSourceClass)
    }

    /**
     * The free-face name [winner] emits (prefix, @NativeName or source name, overload suffix), or
     * null when its receiver has no core-named prefix — a primitive's is each language's own.
     */
    fun extensionFreeNameOf(
        winner: KtNamedFunction,
        resolveSourceClass: (String) -> KtClassOrObject?,
    ): String? {
        val prefix = winner.extensionFreeReceiverPrefix(resolveSourceClass) ?: return null
        return prefix + "_" + (winner.declaredNativeName() ?: winner.name) + extensionOverloadSuffix(winner)
    }

    /**
     * The top-level extension declarations named [source] across the program — the set a call
     * must be arbitrated among when it holds more than one.
     */
    fun extensionCandidates(source: String): List<KtNamedFunction> =
        symbolIndex
            .declarationsNamed(source)
            .filterIsInstance<KtNamedFunction>()
            .filter { it.receiverTypeReference != null && it.parent is org.jetbrains.kotlin.psi.KtFile }
            .distinctBy { it.containingKtFile.name to it.textOffset }

    /** The extension a call of [source] selects among several candidates — see [selectExtensionOverload]. */
    fun extensionCallTarget(
        source: String,
        receiverFqn: String?,
        argTypeFqns: List<String?>?,
    ): KtNamedFunction? = selectExtensionOverload(source, receiverFqn, argTypeFqns)

    /**
     * The OVERLOAD suffix of the extension a call selects, or empty when it has none.
     *
     * The half a language still needs when the prefix is its own: it routes the name as it always
     * did and appends this, so a primitive receiver's overloads reach the same distinct functions
     * the declarations emitted.
     */
    fun extensionCallOverloadSuffix(
        source: String,
        receiverFqn: String?,
        argTypeFqns: List<String?>?,
    ): String {
        val winner = selectExtensionOverload(source, receiverFqn, argTypeFqns) ?: return ""
        return extensionOverloadSuffix(winner)
    }

    /**
     * Every EXTERN interface in the program that lists [name] among its supertypes, directly.
     *
     * Built once from the whole source set because the question runs the other way from every other
     * lookup here: a call site holds the BASE interface and needs the sub-interface that binds the
     * member, and nothing in the base points down.
     */
    private val externSubInterfacesBySupertype: Map<String, List<KtClass>> by lazy {
        val result = mutableMapOf<String, MutableList<KtClass>>()
        for (file in allFiles) {
            for (decl in file.collectDescendantsOfType<KtClass>()) {
                if (!decl.isExternInterface()) continue
                for (superName in decl.supertypeSimpleNames()) {
                    result.getOrPut(superName) { mutableListOf() } += decl
                }
            }
        }
        result
    }


    /**
     * The free-function name [decl] emits under on [sub] — read off the very list the emitter
     * renders, so an overload's suffixed name cannot drift between the call site and the callee.
     */
    private fun externDefaultFreeName(
        sub: KtClass,
        decl: KtNamedDeclaration,
    ): String? {
        val resolveClass = { simple: String ->
            resolveSymbols(simple).filterIsInstance<KtClassOrObject>().firstOrNull()
        }
        return sub
            .externInterfaceDefaultMembers(resolveClass)
            .firstOrNull { it.declaration === decl }
            ?.freeNameOn(sub)
    }

    /**
     * The suffix a top-level extension function's emitted name needs to keep its OVERLOADS apart —
     * `_Int`, `_String`, `_KClass` — or empty when the program declares only one of its name on its
     * receiver.
     *
     * Extensions are the one place a dynamic target CAN carry Kotlin's overloading: the free face
     * already writes the receiver into the name, so writing the parameter types in beside it costs
     * nothing, and that is what the shape has always meant. Refusing them instead sent authors off
     * to invent `getMoveByIndex`/`getMoveByName` for a distinction Kotlin had already made.
     *
     * Keyed on the RECEIVER TYPE rather than on the emitted prefix, so it answers for a primitive
     * receiver — whose prefix each language builds itself — exactly as it does for a class one.
     *
     * Peers are deduplicated by source position: the symbol index holds an un-lowered twin of every
     * declaration, and counting one twice would suffix a name that has no overloads at all.
     */
    fun extensionOverloadSuffix(decl: KtNamedFunction): String {
        val name = decl.name ?: return ""
        val receiver = decl.extensionReceiverBaseName() ?: return ""
        // The RAW index, not the visibility-scoped lookup: whether a name is overloaded is a fact
        // about the PROGRAM, and it has to read the same from the declaring file and from a distant
        // call site. Scoped to visibility, a caller that could see only one of two overloads would
        // route to the unsuffixed name the other one never emitted.
        val peers =
            symbolIndex
                .declarationsNamed(name)
                .filterIsInstance<KtNamedFunction>()
                .filter { it.parent is org.jetbrains.kotlin.psi.KtFile }
                .filter { it.extensionReceiverBaseName() == receiver }
                .distinctBy { it.containingKtFile.name to it.textOffset }
        if (peers.size < 2) return ""
        val suffix = decl.parameterTypeSuffix()
        // Two overloads apart only in what a function parameter answers shape alike; both then write that in.
        val alike = peers.count { it.parameterTypeSuffix() == suffix } > 1
        if (!alike) return suffix
        val withResults = decl.parameterTypeSuffix(withFunctionResults = true)
        // And two apart only in what their receiver holds (`Sequence<Int>.sum()`, `Sequence<Double>.sum()`) shape alike
        // still; they write the receiver's type arguments in as well. Without it the second silently replaced the first.
        val stillAlike = peers.count { it.parameterTypeSuffix(withFunctionResults = true) == withResults } > 1
        return if (stillAlike) decl.receiverArgumentsSuffix() + withResults else withResults
    }

    /** [iface] and every extern interface below it, nearest first. */
    private fun externSubInterfacesOf(iface: KtClass): List<KtClass> {
        val out = mutableListOf<KtClass>()
        val seen = mutableSetOf<String>()
        var frontier = listOfNotNull(iface.name)
        var depth = 0
        while (frontier.isNotEmpty() && depth <= MAX_SUPERTYPE_WALK) {
            val next = mutableListOf<String>()
            for (name in frontier) {
                for (sub in externSubInterfacesBySupertype[name].orEmpty()) {
                    val subName = sub.name ?: continue
                    if (!seen.add(subName)) continue
                    out += sub
                    next += subName
                }
            }
            frontier = next
            depth++
        }
        return out
    }

    /**
     * How an extern SUB-interface answers a member the receiver's own extern interface leaves
     * UNBOUND — or null when nothing below it answers the member.
     *
     * This is the split-face shape: a PURE interface names the members game rules call and no engine
     * method at all, and an extern sub-interface says what each one really is. Call sites hold the
     * pure face by design, so without this the emitted call used the pure member's own name — a
     * method no engine handle has, answering nil. The answer cannot move onto the pure interface:
     * naming an engine method there is exactly what the split exists to prevent, and renaming on the
     * pure side would make every call through the base unresolvable.
     *
     * A sub-interface answers in one of two ways, and both are honoured:
     *  - a BINDING (`@NativeName` + `externalSource()`) — the call renames onto the engine method;
     *  - a real BODY (an override that delegates, computes, wraps) — the call routes to that
     *    sub-interface's free function, which already exists for the engine face.
     *
     * [rank] scores each candidate by SIGNATURE — lower is better, null rejects — because overloads
     * of one name answer DIFFERENTLY (`getMove(Int)` → GetAbilityByIndex, `getMove(String)` →
     * FindAbilityByName). Only the best-ranked candidates are considered, so an exact parameter
     * match settles the overload before an arity-only one is ever consulted.
     *
     * Two sub-interfaces answering the same member DIFFERENTLY at the same rank is genuinely
     * ambiguous: the receiver is typed as the base, so nothing at the call site can choose. That
     * REJECTS, loudly, rather than picking one and shipping a call that is wrong half the time.
     */
    fun externSubInterfaceAnswer(
        iface: KtClass,
        memberName: String,
        useSiteTarget: String?,
        element: KtElement,
        rank: (KtNamedDeclaration) -> Int?,
    ): ExternSubInterfaceAnswer? {
        val scored = mutableListOf<Triple<Int, ExternSubInterfaceAnswer, String>>()
        for (sub in externSubInterfacesOf(iface)) {
            for (decl in sub.body?.declarations.orEmpty()) {
                if (decl !is KtNamedDeclaration || decl.name != memberName) continue
                val score = rank(decl) ?: continue
                val answer =
                    when {
                        decl.isExternalMemberBinding() ->
                            (decl.nativeName(useSiteTarget) ?: decl.nativeName())
                                ?.let { ExternSubInterfaceAnswer.NativeMember(it) }
                        decl.isOwnInterfaceDefault() ->
                            // Asked of the SAME list the emitter renders from, so the call site and
                            // the callee cannot disagree about an overload's suffixed name.
                            externDefaultFreeName(sub, decl)
                                ?.let { ExternSubInterfaceAnswer.FreeFunction(it, sub.name ?: "?") }
                        else -> null
                    } ?: continue
                scored += Triple(score, answer, sub.name ?: "?")
            }
        }
        if (scored.isEmpty()) return null
        val best = scored.minOf { it.first }
        val answers = linkedMapOf<ExternSubInterfaceAnswer, MutableList<String>>()
        for ((score, answer, owner) in scored) {
            if (score != best) continue
            answers.getOrPut(answer) { mutableListOf() } += owner
        }
        if (answers.size > 1) {
            throw KtoxUnsupportedException.forAmbiguousExternBinding(
                element,
                iface.name ?: "?",
                memberName,
                answers.map { (answer, owners) -> "${answer.describe()} (${owners.joinToString()})" },
            )
        }
        return answers.keys.first()
    }

    /** The SOURCE extern interface [receiverFqn] names, or null when it names anything else. */
    fun externInterfaceForReceiver(receiverFqn: String?): KtClass? {
        val simple =
            receiverFqn
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.substringAfterLast('.')
                ?.takeIf { it.isNotEmpty() } ?: return null
        return resolveSymbols(simple)
            .filterIsInstance<KtClassOrObject>()
            .firstOrNull { it.isExternInterface() } as? KtClass
    }

    /**
     * Whether a bare call to [name] with [argCount] arguments inside an extension body with
     * receiver [receiverFqn] binds the receiver (Kotlin's implicit-this): a MEMBER of the
     * receiver type or a matching sibling EXTENSION, in both cases with an APPLICABLE
     * arity (#166: the bare form emitted a receiverless — sometimes natively RENAMED —
     * global; the arity gate keeps top-level calls like `isValidEntity(this)` from being
     * hijacked into inapplicable member form by a loose name match).
     */
    fun bareCallBindsExtensionReceiver(
        receiverFqn: String,
        name: String,
        argCount: Int,
    ): Boolean {
        fun accepts(fn: KtNamedFunction): Boolean {
            val params = fn.valueParameters
            return argCount <= params.size && argCount >= params.count { it.defaultValue == null }
        }
        // SOURCE member with applicable arity (supertype chain, cycle-guarded).
        val recvSimple = receiverFqn.trimEnd('?').substringAfterLast('.').substringBefore('<').trim()
        var cls = resolveSymbols(recvSimple).filterIsInstance<KtClassOrObject>().firstOrNull()
        val seen = mutableSetOf<String>()
        while (cls != null) {
            if (cls.body
                    ?.declarations
                    ?.filterIsInstance<KtNamedFunction>()
                    ?.any { it.name == name && accepts(it) } == true
            ) {
                return true
            }
            cls = cls.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .firstNotNullOfOrNull { superName ->
                    if (!seen.add(superName)) return@firstNotNullOfOrNull null
                    resolveSymbols(superName).filterIsInstance<KtClassOrObject>().firstOrNull()
                }
        }
        // COMPILED member with applicable arity (defaults compile to synthetic overloads, so
        // argCount <= parameterCount suffices; the mangled probe covers value-class signatures).
        // Probed on the receiver itself AND its classpath supertype ROOT — a SOURCE interface
        // extending a compiled one (`PocketUnit : BaseNPCCreature`) is not loadable itself, so the
        // direct probe alone declared every engine member absent and `getItemInSlot(0)` emitted a
        // nil global (#262's source-subtype leg).
        fun declaresMethod(type: Class<*>?): Boolean =
            type?.methods?.any {
                (it.name == name || it.name.startsWith("$name-")) && argCount <= it.parameterCount
            } == true
        if (declaresMethod(runCatching { forNameOrPropertyType(receiverFqn.trimEnd('?').substringBefore('<')) }.getOrNull())) {
            return true
        }
        classpathSupertypeRoot(receiverFqn)?.let { rootFqn ->
            if (declaresMethod(runCatching { forNameOrPropertyType(rootFqn) }.getOrNull())) return true
        }
        // Sibling source EXTENSION on a matching receiver with applicable arity.
        if (resolveSymbols(name)
                .filterIsInstance<KtNamedFunction>()
                .any {
                    it.receiverTypeReference != null && accepts(it) &&
                        receiverMatchesExtensionReceiver(receiverFqn, it)
                }
        ) {
            return true
        }
        // IMPORTED COMPILED extension (a lib facade static, receiver-first param):
        // `findModifier` imported from ktox-dota-lib — its Kotlin source is not in this
        // module's index, so only the facade knows it. The receiver matches through the
        // classpath supertype ROOT (the module's own classes are not loadable here).
        val rootClass =
            classpathSupertypeRoot(receiverFqn)
                ?.let { runCatching { forNameOrPropertyType(it) }.getOrNull() }
                ?: runCatching { forNameOrPropertyType(receiverFqn.trimEnd('?')) }.getOrNull()
        if (rootClass != null) {
            return resolveTopLevelMethodsFromClasspath(file, name).any { m ->
                java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                    m.parameterCount >= 1 &&
                    argCount + 1 <= m.parameterCount &&
                    m.parameterTypes[0].isAssignableFrom(rootClass)
            }
        }
        return false
    }

    /**
     * The declared receiver-type FQN of the EXTENSION declaration enclosing [element], or null
     * when it is not inside one. A nested plain named function or a class boundary rebinds
     * `this`, so the walk stops there.
     */
    private fun enclosingExtensionReceiverFqn(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): String? {
        var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = element
        while (cur != null && cur !is org.jetbrains.kotlin.psi.KtFile) {
            // The BOUND, not the letter: `val <T : PocketUnit> T.valid` declares its receiver as
            // `T`, and typing `this` as the phantom class "T" makes every receiver-selected
            // decision inside the body unanswerable — which is how `this.dota` inside it reported
            // three visible `dota` extensions and no way to choose.
            if (cur is KtNamedFunction) {
                if (cur.receiverTypeReference != null) {
                    return cur.extensionReceiverBaseName()?.let { resolveFqn(it, cur.containingKtFile) }
                }
                if (cur.name != null) return null
            }
            if (cur is org.jetbrains.kotlin.psi.KtPropertyAccessor) {
                val prop = cur.property
                if (prop.receiverTypeReference != null) {
                    return prop.extensionReceiverBaseName()?.let { resolveFqn(it, prop.containingKtFile) }
                }
            }
            if (cur is KtClassOrObject) return null
            cur = cur.parent
        }
        return null
    }

    /**
     * The PROPERTY sibling of [bareCallBindsExtensionReceiver]: whether a bare READ of [name]
     * inside an extension body with receiver [receiverFqn] binds that receiver under Kotlin's
     * implicit-this rule — a property of the receiver type (source or compiled), or a sibling
     * EXTENSION property on it.
     *
     * Without this the read emits a receiverless GLOBAL, which is `nil` in every VM and
     * indistinguishable from a legitimate global read: an extension property whose getter read
     * another extension property off the same receiver silently became dead code (pocket2
     * KTOX-ISSUES #153). The CALL half has been handled since #166.
     */
    fun bareReadBindsExtensionReceiver(
        receiverFqn: String,
        name: String,
    ): Boolean {
        // SOURCE member property, up the supertype chain (cycle-guarded).
        val recvSimple = receiverFqn.trimEnd('?').substringAfterLast('.').substringBefore('<').trim()
        var cls = resolveSymbols(recvSimple).filterIsInstance<KtClassOrObject>().firstOrNull()
        val seen = mutableSetOf<String>()
        while (cls != null) {
            val declares =
                cls.declarations
                    .filterIsInstance<KtProperty>()
                    .any { it.name == name && it.receiverTypeReference == null } ||
                    cls.primaryConstructor?.valueParameters?.any { it.hasValOrVar() && it.name == name } == true
            if (declares) return true
            cls = cls.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .firstNotNullOfOrNull { superName ->
                    if (!seen.add(superName)) return@firstNotNullOfOrNull null
                    resolveSymbols(superName).filterIsInstance<KtClassOrObject>().firstOrNull()
                }
        }
        // COMPILED member property: a getter method or a plain field on the receiver type. The
        // mangled probes matter: a property of VALUE-CLASS type compiles its getter with a hash
        // suffix (`getIndex-xP-JPPE`), so the exact-name probes alone declared it ABSENT and a bare
        // `index.value` inside the extension emitted a nil GLOBAL (#262).
        val cap = name.replaceFirstChar { it.uppercaseChar() }

        fun declares(type: Class<*>?): Boolean =
            type != null &&
                (
                    type.methods.any {
                        it.name == "get$cap" || it.name == "is$cap" ||
                            it.name.startsWith("get$cap-") || it.name.startsWith("is$cap-")
                    } ||
                        type.fields.any { it.name == name }
                )
        if (declares(runCatching { forNameOrPropertyType(receiverFqn.trimEnd('?').substringBefore('<')) }.getOrNull())) {
            return true
        }
        // A SOURCE receiver INHERITING the member from a compiled supertype (`PocketUnit :
        // BaseNPCCreature(jar)`): the walk above sees only source supertypes and the class lookup
        // only the receiver itself, so nothing here could ever see `GetLevel` — and a bare `level`
        // inside `val PocketUnit.atLevelCap get() = level >= …` emitted a nil GLOBAL (#197). Same
        // hop [receiverMatchesExtensionReceiver] already makes for the explicit-receiver form.
        classpathSupertypeRoot(receiverFqn)?.let { rootFqn ->
            if (declares(runCatching { forNameOrPropertyType(rootFqn) }.getOrNull())) return true
        }
        // Sibling SOURCE extension property on a matching receiver — the #153 shape itself.
        if (resolveSymbols(name)
                .filterIsInstance<KtProperty>()
                .any { it.receiverTypeReference != null && receiverMatchesExtensionReceiver(receiverFqn, it) }
        ) {
            return true
        }
        // IMPORTED COMPILED extension property (ktox-dota-lib's `val BaseNPC?.valid`): its Kotlin
        // source is not in this module's index, so only the compiled facade knows it — the same
        // hole [bareCallBindsExtensionReceiver] closes for calls. Resolved through the SAME
        // helper the explicit-receiver read uses, so the two forms cannot disagree about which
        // declaration they found. A SOURCE receiver is not loadable, so the helper is asked
        // again through the classpath supertype root — bare `modifiers` inside a `PocketUnit`
        // extension bound nothing and emitted a nil global (#262's source-subtype leg).
        if (resolveImportedExtensionPropertyGetterInfo(file, name, receiverFqn) != null) return true
        return classpathSupertypeRoot(receiverFqn)?.let { rootFqn ->
            resolveImportedExtensionPropertyGetterInfo(file, name, rootFqn) != null
        } == true
    }

    /**
     * Whether a receiver POSITIVELY typed as [receiverFqn] can be the receiver of the
     * extension declaration [extension] — same simple name, a source supertype-chain hit,
     * or classpath assignability. Null/unattributable receivers NEVER match: converting a
     * read to an extension's free face on a guess breaks same-named plain fields (#163).
     */
    private fun receiverMatchesExtensionReceiver(
        receiverFqn: String?,
        extension: KtCallableDeclaration,
    ): Boolean {
        if (receiverFqn == null) return false
        // The BOUND, not the letter: `val <T : PocketUnit> T.valid` declares its receiver as `T`,
        // and matching that text against a real receiver type never hit — so the extension's own
        // free face was declined at every call site and the read fell through to a plain field
        // read (nil at runtime). extensionReceiverBaseName resolves a type-parameter receiver to
        // its bound, exactly as the DECLARATION's emitted prefix already does.
        val extBase = extension.extensionReceiverBaseName() ?: return false
        val recvSimple = receiverFqn.trimEnd('?').substringAfterLast('.').substringBefore('<').trim()
        if (recvSimple == extBase) return true
        // Source supertype chain (PocketUnit : BaseNPCCreature : … BaseNPC).
        resolveSymbols(recvSimple)
            .filterIsInstance<KtClassOrObject>()
            .firstOrNull()
            ?.let { cls -> if (ownerChainContains(cls, extBase)) return true }
        // Classpath assignability for compiled receiver types. The receiver-type NAME is scoped
        // to the extension's OWN file — `val BaseNPC.battleEvents` names BaseNPC through its
        // declaring file's imports, and the use-site file has no reason to import a type it
        // never mentions. Resolving against the use-site file alone left extClass null, so a
        // source receiver whose chain exits to the classpath BELOW the extension's receiver
        // type never matched and the bare read leaked out as a nil global (pocket2 #229).
        val extClass =
            sequenceOf(extension.containingKtFile, file)
                .mapNotNull { f ->
                    resolveFqn(extBase, f)?.let { runCatching { forNameOrPropertyType(it) }.getOrNull() }
                }.firstOrNull()
        val recvClass = runCatching { forNameOrPropertyType(receiverFqn.trimEnd('?')) }.getOrNull()
        if (recvClass != null && extClass != null) return extClass.isAssignableFrom(recvClass)
        // A SOURCE receiver whose chain EXITS to the classpath (PocketUnit :
        // BaseNPCCreature(jar)): hop to the compiled supertype root and match there —
        // the module's own classes are NOT on the transpiler classpath, so direct
        // assignability can never see them.
        classpathSupertypeRoot(receiverFqn)?.let { rootFqn ->
            if (rootFqn.substringAfterLast('.').substringBefore('<').trim() == extBase) return true
            val rootClass = runCatching { forNameOrPropertyType(rootFqn) }.getOrNull()
            if (rootClass != null && extClass != null) return extClass.isAssignableFrom(rootClass)
        }
        return false
    }

    /** Whether [owner]'s class chain (across files, cycle-guarded) contains a class named
     * [className]. */
    private fun ownerChainContains(
        owner: KtClassOrObject?,
        className: String?,
    ): Boolean {
        if (className == null) return false
        var current: KtClassOrObject? = owner
        val seen = mutableSetOf<String>()
        while (current != null) {
            if (current.name == className) return true
            current = current.superTypeListEntries
                .mapNotNull { it.typeReference?.text?.substringBefore('<')?.substringBefore('(')?.trim() }
                .firstNotNullOfOrNull { superName ->
                    if (!seen.add(superName)) return@firstNotNullOfOrNull null
                    resolveSymbols(superName).filterIsInstance<KtClass>().firstOrNull()
                }
        }
        return false
    }

    /** Whether any SOURCE class declares [propName] as a plain property — an unannotated
     * body property without accessor bodies, or an unannotated `val`/`var` ctor parameter. */
    private fun sourceDeclaresPlainProperty(propName: String): Boolean =
        resolveSymbols(propName).any { decl ->
            if (decl.getUserData(CLASSPATH_ORIGIN) != null) return@any false
            val unannotated = decl.annotationEntries.none { it.shortName?.asString() == "NativeName" }
            when (decl) {
                is KtProperty ->
                    unannotated && decl.getter == null && decl.setter == null &&
                        decl.receiverTypeReference == null
                is org.jetbrains.kotlin.psi.KtParameter -> unannotated && decl.hasValOrVar()
                else -> false
            }
        }

    private fun isNumericSimpleName(simple: String): Boolean =
        simple in setOf("Int", "Long", "Short", "Byte", "Double", "Float", "Number")

    private fun constantTypeFqn(e: KtConstantExpression): String? {
        val t = e.text
        return when {
            t == "true" || t == "false" -> "kotlin.Boolean"
            t == "null" -> null
            t.startsWith("'") -> "kotlin.Char"
            t.endsWith("L") || t.endsWith("l") -> "kotlin.Long"
            t.endsWith("f") || t.endsWith("F") -> "kotlin.Float"
            t.contains('.') || t.contains('e') || t.contains('E') -> "kotlin.Double"
            else -> "kotlin.Int"
        }
    }
}

/**
 * What an extern SUB-interface says a member of its pure base really is — see
 * [KtoxResolution.externSubInterfaceAnswer].
 */
sealed interface ExternSubInterfaceAnswer {
    /** The name under which the call is emitted. */
    val name: String

    /** How the answer reads in an ambiguity rejection. */
    fun describe(): String

    /**
     * The sub-interface BINDS the member to an engine method: the call renames onto it and stays a
     * member call, because the handle really does carry that method.
     */
    data class NativeMember(
        override val name: String,
    ) : ExternSubInterfaceAnswer {
        override fun describe(): String = name
    }

    /**
     * The sub-interface gives the member a real BODY — an override that delegates, computes or
     * wraps. That body already emits as the sub-interface's free function (extern interfaces have
     * no table to hang it on), so the call routes there and the receiver rides as its argument.
     *
     * [owner] is the sub-interface's own name, which the CALLER's file must require: it names
     * nothing of that file otherwise, and the free function lives beside the interface.
     */
    data class FreeFunction(
        override val name: String,
        val owner: String,
    ) : ExternSubInterfaceAnswer {
        override fun describe(): String = "$name (body on $owner)"
    }
}

/**
 * Stamped on a KtFile: the SIMPLE names of declarations whose module this file must require even
 * though its source never spells them.
 *
 * The split extern face creates exactly that: a caller holding the PURE interface routes to the
 * free function of an extern sub-interface it never names, so the require scan — which reads the
 * file's imports and its referenced names — would not know to emit it, and the call would reach a
 * nil global at load time.
 */
val EXTERN_REQUIRED_OWNERS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<MutableSet<String>> =
    org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.externRequiredOwners")

/** Records that this file's emission needs [owner]'s module — see [EXTERN_REQUIRED_OWNERS]. */
fun org.jetbrains.kotlin.psi.KtFile.requireExternOwner(owner: String) {
    val existing = getUserData(EXTERN_REQUIRED_OWNERS)
    if (existing != null) {
        existing += owner
        return
    }
    putUserData(EXTERN_REQUIRED_OWNERS, java.util.Collections.synchronizedSet(mutableSetOf(owner)))
}

/** The extra module owners [requireExternOwner] recorded for this file. */
fun org.jetbrains.kotlin.psi.KtFile.externRequiredOwners(): Set<String> =
    getUserData(EXTERN_REQUIRED_OWNERS)?.toSet().orEmpty()
