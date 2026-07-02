package com.isycat.ktox.core

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.core.forName
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.*
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Parameter
import java.net.URLClassLoader
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile
import kotlin.reflect.KClass
import java.io.File as JFile

/**
 * Base class for all Kotlin-to-X file transpilers.
 *
 * It manages the Kotlin source context (the [file] and [allFiles] in the
 * current source set) and provides utilities for annotation-driven
 * transpiler overrides and caching.
 *
 * @param file The primary Kotlin file being transpiled.
 * @param allFiles All Kotlin files in the current source set, used for symbol resolution.
 */
abstract class KtFileTranspiler(
    val file: KtFile,
    val allFiles: List<KtFile>,
    /**
     * When `true` (the default), any unsupported Kotlin construct encountered during
     * transpilation throws a [KtoxUnsupportedException] with a clear error message
     * instead of silently emitting a comment or a runtime error call.
     *
     * Set to `false` to restore the legacy behaviour (comment / runtime-error output).
     * Controlled via `failOnUnsupported` in the language module's Gradle config.
     */
    val failOnUnsupported: Boolean = true,
) {
    /**
     * Whether a `fun main()` was encountered during transpilation.
     */
    val hasMain: Boolean =
        file.declarations
            .filterIsInstance<KtNamedFunction>()
            .any { it.name == "main" && it.valueParameters.isEmpty() }

    /**
     * Scans **every file in the source set** ([allFiles]) for top-level declarations annotated with
     * `@ReplaceReferencesWithLiteral` and returns a map of Kotlin name → literal string.
     *
     * It is scanned across the whole source set (not just [file]) so that a declaration in one file
     * — e.g. `@ReplaceReferencesWithLiteral("wd_state") val WD_STATE = externalSource()` — is
     * inlined at reference sites in *other* files of the same module, mirroring how the same
     * annotation on a compiled dependency is resolved via the classpath.
     *
     * This is language-agnostic bookkeeping: the decision that a declaration annotated with
     * `@ReplaceReferencesWithLiteral` should not be emitted is already handled by the core
     * [KtFunctionTranspiler] and [KtPropertyTranspiler]. Language expression transpilers use this
     * map to inline the literal string at every reference site.
     *
     * By centralizing this scan here in core, language modules avoid duplicating the PSI traversal
     * logic, and future language modules (JS, Luau, …) get correct handling for free.
     */
    val replaceReferencesMap: Map<String, String> by lazy {
        val map = mutableMapOf<String, String>()
        for (sourceFile in allFiles) {
            for (decl in sourceFile.declarations.filterIsInstance<KtNamedDeclaration>()) {
                val literal = decl.replaceReferencesWithLiteral() ?: continue
                val name = decl.name ?: continue
                map[name] = literal
            }
        }
        map
    }

    /**
     * Create a language-specific [TranspilerContext] for any [element].
     * Resolves the [ownerClass] for the element and calls [createTargetContext].
     */
    protected open fun createContextForElement(element: KtElement): TranspilerContext {
        val ownerClass =
            when (element) {
                is KtClassOrObject -> {
                    element
                }

                else -> {
                    when (val parent = element.parent) {
                        is KtClassBody -> {
                            val owner = parent.parent as? KtClassOrObject
                            if (owner is KtObjectDeclaration &&
                                owner.isCompanion()
                            ) {
                                owner.parent?.parent as? KtClassOrObject
                            } else {
                                owner
                            }
                        }

                        is KtObjectDeclaration -> {
                            if (parent.isCompanion()) {
                                parent.parent?.parent as? KtClassOrObject
                            } else {
                                parent
                            }
                        }

                        else -> {
                            null
                        }
                    }
                }
            }
        return createTargetContext(ownerClass)
    }

    /**
     * Create a language-specific [TranspilerContext] with the given [ownerClass].
     */
    protected abstract fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext

    /**
     * Maps class names in the current file to the set of compound-assignment
     * operator method names they define (e.g. `"Counter" → {"plusAssign", "minusAssign"}`).
     * When `obj OP= arg` is detected and `obj` resolves to one of these class types,
     * the transpiler emits `obj:METHOD(arg)` (in-place mutation) instead of the
     * default re-assignment pattern.
     */
    open val operatorOverloadClasses: Map<String, Set<String>> = emptyMap()

    /**
     * Resolve the target-language name for [func], preferring a [com.isycat.ktox.annotations.NativeName]
     * annotation if present. Falls back to the Kotlin function name, then to `"unknown"` as
     * a last resort.
     *
     * This is language-agnostic (any target language honours `@NativeName` the same way),
     * so it lives here in the core rather than being duplicated in each language module.
     * Language modules may override it if they need different fallback behaviour.
     */
    open fun resolveMethodName(func: KtNamedFunction): String = func.nativeName() ?: func.name ?: "unknown"

    /**
     * Cache for transpiler instances to prevent repeated instantiation.
     */
    private val transpilerCache =
        mutableMapOf<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>()

    /**
     * Default mapping from a Kotlin element subtype to its target-agnostic
     * base transpiler interface. Used by [transpileElement] to find the
     * correct transpiler if no explicit override is found.
     */
    protected open val elementToTranspilerInterface:
        Map<KClass<out KtElement>, KClass<out KtElementTranspiler<*>>> =
        mapOf(
            KtClass::class to KtClassTranspiler::class,
            KtObjectDeclaration::class to KtObjectTranspiler::class,
            KtNamedFunction::class to KtFunctionTranspiler::class,
            KtProperty::class to KtPropertyTranspiler::class,
            KtAnonymousInitializer::class to KtAnonymousInitializerTranspiler::class,
            KtWhenExpression::class to KtWhenTranspiler::class,
            KtExpression::class to KtExpressionTranspiler::class,
        )

    /**
     * Default transpiler implementations for core element types.
     *
     * These are used as a fallback when a language-specific [transpilerDefaults] does not
     * register an implementation for a given interface, before the reflection-based fallback.
     * Language modules may override individual entries by registering them in [transpilerDefaults].
     */
    protected open val coreTranspilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>> =
        mapOf(
            KtAnonymousInitializerTranspiler::class to KtDefaultAnonymousInitializerTranspiler,
        )

    /**
     * Language-specific transpiler implementations.
     *
     * Language modules (e.g. ktox-lua, ktox-cpp) provide their concrete transpiler instances here,
     * keyed by the interface from [elementToTranspilerInterface]. These take priority over
     * [coreTranspilerDefaults], so a language module can override a core default when needed.
     */
    protected abstract val transpilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>

    /**
     * Resolve and return a transpiler instance of the given class.
     * Implementations should typically be stateless or managed at the file level.
     */
    fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? {
        @Suppress("UNCHECKED_CAST")
        transpilerCache[transpilerClass]?.let { return it as T }

        val transpiler = instantiateTranspiler(transpilerClass)
        if (transpiler != null) {
            transpilerCache[transpilerClass] = transpiler
        }
        return transpiler
    }

    /**
     * Instantiate a transpiler of the given class.
     * Checks [transpilerDefaults] first (language-specific overrides), then [coreTranspilerDefaults]
     * (core Kotlin-semantic defaults), then uses reflection to find an `object` instance or call a
     * no-arg constructor.
     */
    protected open fun <T : KtElementTranspiler<*>> instantiateTranspiler(transpilerClass: KClass<T>): T? {
        @Suppress("UNCHECKED_CAST")
        val default = transpilerDefaults[transpilerClass as KClass<out KtElementTranspiler<*>>] as? T
        if (default != null) return default

        @Suppress("UNCHECKED_CAST")
        val coreDefault = coreTranspilerDefaults[transpilerClass as KClass<out KtElementTranspiler<*>>] as? T
        if (coreDefault != null) return coreDefault

        return try {
            transpilerClass.objectInstance ?: transpilerClass.java.getDeclaredConstructor().newInstance()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Find a transpiler override for the given annotated element.
     * Checks for [KtTranspilerOverride] meta-annotations on the element's annotations.
     */
    fun <T : KtAnnotated> findTranspilerOverride(
        annotated: T,
    ): Pair<KClass<out KtElementTranspiler<out T>>, String>? {
        // 1. Check annotations directly on the element (PSI)
        findTranspilerOverrideDirect(annotated)?.let { return it }

        // 2. Check for transitive inheritance (if the element is a class/interface)
        if (annotated is KtClassOrObject) {
            for (superTypeEntry in annotated.superTypeListEntries) {
                val typeRef = superTypeEntry.typeReference ?: continue
                val shortName = typeRef.text.substringBefore("<").substringBefore("(")

                // Try to find the class in the same file set
                val superClass =
                    allFiles
                        .flatMap { it.declarations }
                        .filterIsInstance<KtClassOrObject>()
                        .firstOrNull { it.name == shortName }

                if (superClass != null) {
                    @Suppress("UNCHECKED_CAST")
                    findTranspilerOverrideDirect(superClass)
                        ?.let { return it as Pair<KClass<out KtElementTranspiler<out T>>, String> }
                    // Recurse for deep inheritance
                    @Suppress("UNCHECKED_CAST")
                    findTranspilerOverride(superClass)
                        ?.let { return it as Pair<KClass<out KtElementTranspiler<out T>>, String> }
                } else {
                    // Try reflection for library classes
                    val fqn = resolveFqn(shortName, annotated.containingKtFile) ?: shortName
                    val cls = forName(fqn)
                    if (cls != null) {
                        @Suppress("UNCHECKED_CAST")
                        findTranspilerOverrideReflection(cls, annotated)
                            ?.let { return it as Pair<KClass<out KtElementTranspiler<out T>>, String> }
                    }
                }
            }
        }
        return null
    }

    private fun <T : KtAnnotated> findTranspilerOverrideDirect(
        annotated: T,
    ): Pair<KClass<out KtElementTranspiler<out T>>, String>? {
        val candidates = mutableListOf<Pair<KClass<out KtElementTranspiler<*>>, String>>()

        for (entry in annotated.annotationEntries) {
            val shortName = entry.shortName?.asString() ?: continue

            // Check for @KtTranspilerOverride on the annotation definition
            val fqn = resolveFqn(shortName, annotated.containingKtFile) ?: shortName
            val annoClass = forName(fqn)
            if (annoClass != null) {
                // Collect ALL @KtTranspilerOverride instances (repeatable annotation support)
                val metas = annoClass.getAnnotationsByType(KtTranspilerOverride::class.java)
                for (meta in metas) {
                    candidates.add(Pair(meta.transpilerClass, meta.target.name))
                }
                // Only fall back to the clean-annotation registry when there is no direct
                // @KtTranspilerOverride on the annotation class.  Accessing the registry
                // unconditionally triggers its lazy JAR scan on every call, even when a
                // direct override is present and the scan result would never be used.
                if (metas.isEmpty()) {
                    cleanAnnotationRegistry[fqn]?.let { candidates.add(it) }
                }
            } else {
                val ktAnno =
                    allFiles
                        .flatMap { it.declarations }
                        .filterIsInstance<KtClass>()
                        .firstOrNull { it.isAnnotation() && it.name == shortName }

                if (ktAnno != null) {
                    // Collect ALL @KtTranspilerOverride entries on the source annotation class
                    for (metaEntry in ktAnno.annotationEntries.filter {
                        it.shortName?.asString() == KtTranspilerOverride::class.simpleName
                    }) {
                        val transpilerClass = classArgument<KtElementTranspiler<*>>(metaEntry, 0)
                        val target = enumArgument(metaEntry, 1) ?: "CLASS"
                        if (transpilerClass != null) {
                            candidates.add(Pair(transpilerClass, target))
                        }
                    }
                }
            }
        }

        if (candidates.isEmpty()) return null

        // Select the best-matching candidate for the element type being transpiled.
        val best = candidates.maxByOrNull { (tc, _) -> scoreTranspilerMatch(tc, annotated) }
            ?: return null

        @Suppress("UNCHECKED_CAST")
        return best as Pair<KClass<out KtElementTranspiler<out T>>, String>
    }

    /**
     * Scores how well a given [transpilerKClass] matches the [element] being transpiled.
     * Higher scores indicate a more specific (better) match.
     *
     * Scoring:
     * - Score 3: exact-kind match ([KtClassTranspiler] for [KtClass],
     *   [KtObjectTranspiler] for [KtObjectDeclaration])
     * - Score 2: standalone class-or-object match — a [KtClassOrObjectTranspiler] that is
     *   neither a [KtClassTranspiler] nor a [KtObjectTranspiler]
     * - Score 1: any other match
     *
     * Since [KtClassTranspiler] and [KtObjectTranspiler] both extend [KtClassOrObjectTranspiler],
     * the score-2 branch explicitly excludes both subtypes so that, for example, a
     * [KtObjectTranspiler] does not score 2 when evaluated against a [KtClass] element.
     *
     * Used when multiple [KtTranspilerOverride] annotations are present on the same annotation class.
     */
    private fun scoreTranspilerMatch(
        transpilerKClass: KClass<out KtElementTranspiler<*>>,
        element: KtAnnotated,
    ): Int {
        val tClass = transpilerKClass.java
        return when {
            element is KtClass && KtClassTranspiler::class.java.isAssignableFrom(tClass) -> 3
            element is KtObjectDeclaration && KtObjectTranspiler::class.java.isAssignableFrom(tClass) -> 3
            // Score 2 only for a standalone KtClassOrObjectTranspiler — not a KtClassTranspiler
            // or KtObjectTranspiler, which have their own exact-kind conditions above.
            element is KtClassOrObject
                && KtClassOrObjectTranspiler::class.java.isAssignableFrom(tClass)
                && !KtClassTranspiler::class.java.isAssignableFrom(tClass)
                && !KtObjectTranspiler::class.java.isAssignableFrom(tClass) -> 2
            else -> 1
        }
    }

    /**
     * Scores a [transpilerKClass] for use in [findClassTranspilerOverride], where no concrete
     * [KtAnnotated] element is available (only a class name is known).
     *
     * This is intentionally different from [scoreTranspilerMatch]: it only signals whether the
     * transpiler is a [KtClassTranspiler], because [findClassTranspilerOverride] is exclusively
     * used for constructor-call dispatch and discards any result that is not a [KtClassTranspiler]
     * via an explicit `isAssignableFrom` guard after this function is called.  The score therefore
     * only needs to break ties between multiple [KtClassTranspiler] candidates (score 1) versus
     * non-class-transpiler candidates (score 0) that will be filtered out regardless.
     */
    private fun scoreTranspilerForClassDispatch(
        transpilerKClass: KClass<out KtElementTranspiler<*>>,
    ): Int = if (KtClassTranspiler::class.java.isAssignableFrom(transpilerKClass.java)) 1 else 0

    private fun findTranspilerOverrideReflection(
        cls: Class<*>,
        element: KtAnnotated? = null,
    ): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        val candidates = mutableListOf<Pair<KClass<out KtElementTranspiler<*>>, String>>()

        for (anno in cls.annotations) {
            // Collect ALL @KtTranspilerOverride instances (repeatable annotation support)
            val metas = anno.annotationClass.java.getAnnotationsByType(KtTranspilerOverride::class.java)
            for (meta in metas) {
                candidates.add(Pair(meta.transpilerClass, meta.target.name))
            }
            // Only fall back to the clean-annotation registry when there is no direct
            // @KtTranspilerOverride on the annotation class.
            if (metas.isEmpty()) {
                cleanAnnotationRegistry[anno.annotationClass.java.name]?.let { candidates.add(it) }
            }
        }

        if (candidates.isNotEmpty()) {
            return if (element != null) {
                candidates.maxByOrNull { (tc, _) -> scoreTranspilerMatch(tc, element) }
            } else {
                candidates.maxByOrNull { (tc, _) -> scoreTranspilerForClassDispatch(tc) }
            }
        }

        // Check superclasses
        cls.superclass?.let { findTranspilerOverrideReflection(it, element) }?.let { return it }
        // Check interfaces
        for (iface in cls.interfaces) {
            findTranspilerOverrideReflection(iface, element)?.let { return it }
        }
        return null
    }

    fun resolveFqn(
        shortName: String,
        file: KtFile,
    ): String? {
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            if (fqn.endsWith(".$shortName") || fqn == shortName) {
                return fqn
            }
        }
        val pkg = file.packageFqName.asString()
        return if (pkg.isNotEmpty()) "$pkg.$shortName" else shortName
    }

    /**
     * Look up a [KtClassTranspiler] override registered (via [KtTranspilerOverride]) on
     * the class named [callee].
     *
     * Resolution order:
     * 1. Search the current project's source files ([allFiles]) for a class declaration
     *    with that name and inspect its annotations via PSI.
     * 2. When the class is not in the source set (i.e. it comes from a compiled dependency),
     *    resolve the fully-qualified name from the current [file]'s import statements and
     *    load the class from the compile classpath, then inspect its annotations via
     *    reflection.  This makes annotation-driven transpiler overrides work across project
     *    boundaries without duplicating any language-specific logic.
     *
     * Returns the resolved [KtClassTranspiler] if one is found, otherwise `null`.
     */
    @Suppress("UNCHECKED_CAST")
    fun findClassTranspilerOverride(callee: String): KtClassTranspiler? {
        // 1. Search in current project's source files (same-project case).
        val targetClass =
            allFiles
                .flatMap { it.declarations }
                .filterIsInstance<KtClass>()
                .firstOrNull { it.name == callee }

        if (targetClass != null) {
            val override = findTranspilerOverride(targetClass) ?: return null
            // Constructor-call dispatch only makes sense for KtClassTranspiler overrides.
            // KtClassOrObjectTranspiler / KtObjectTranspiler overrides are not checked here
            // because they have no transpileConstructorCall contract.
            if (!KtClassTranspiler::class.java.isAssignableFrom(override.first.java)) return null
            return getTranspiler(override.first as KClass<out KtClassTranspiler>)
        }

        // 2. Class not in source — try to resolve from the compile classpath.
        // Use the current file's import statements to find the fully-qualified name,
        // then check for a @KtTranspilerOverride annotation on the compiled class.
        val fqn = resolveFqn(callee, file) ?: return null
        val cls = forName(fqn) ?: return null
        val (transpilerClass, _) = findTranspilerOverrideReflection(cls) ?: return null
        // Only proceed when the resolved override is actually a KtClassTranspiler.
        // `as? KClass<out KtClassTranspiler>` does NOT perform a runtime check on the
        // generic parameter (type erasure), so an explicit isAssignableFrom guard is required.
        if (!KtClassTranspiler::class.java.isAssignableFrom(transpilerClass.java)) return null
        val classTranspilerClass = transpilerClass as KClass<out KtClassTranspiler>
        return getTranspiler(classTranspilerClass)
    }

    protected fun <T : KtElement, TR : KtElementTranspiler<T>> transpile(
        element: T,
        defaultTranspilerInterface: KClass<TR>,
    ) = (
        (element as? KtAnnotated)
            ?.let { findTranspilerOverride(it) }
            ?.let {
                @Suppress("UNCHECKED_CAST")
                it.first as KClass<TR>
            }
            ?: defaultTranspilerInterface
    ).let {
        getTranspiler(it) ?: throw IllegalStateException("No transpiler found for $it")
    }.transpile(element, createContextForElement(element))

    /**
     * Tracks elements that are currently being processed by [transpileElement] to detect
     * re-entry.
     *
     * A custom [KtElementTranspiler] override may call [TranspilerContext.transpileDefault]
     * on the same element it is currently transpiling — either directly, or indirectly by
     * iterating the file's declarations.  Without a guard this creates an infinite loop.
     *
     * When re-entry is detected, [transpileElement] bypasses the annotation-driven override
     * and falls back to the language-specific default transpiler for that element type.
     * This breaks the cycle and matches the intuitive expectation that `transpileDefault`
     * uses the "default" transpiler.
     *
     * **Identity**: `KtElement` instances in a parsed PSI tree are unique objects — each node
     * is created once per parse and never cloned or reconstructed during transpilation of a single
     * file.  The set therefore uses object identity (the JVM default) to distinguish elements,
     * which is both correct and sufficient.
     *
     * **Exception safety**: each invocation of [transpileElement] adds its element before
     * processing and removes it in a `finally` block, so no stale entries are left in the set
     * regardless of whether the transpiler throws.
     *
     * **Thread safety**: this set is accessed only from the single thread that owns this
     * [KtFileTranspiler] instance; no synchronization is required.
     */
    private val inProgressElements = mutableSetOf<KtElement>()

    /**
     * Transpiles an arbitrary [KtElement] using the registry to find the appropriate transpiler.
     * When no transpiler is found, [onUnsupportedElement] is called instead.
     *
     * **Re-entry guard**: if the same element is encountered again while already being processed
     * (i.e. a custom transpiler override called [TranspilerContext.transpileDefault] on an element
     * that has an annotation-driven override), the annotation override is bypassed and the
     * language-specific default transpiler is used instead, breaking the infinite recursion.
     */
    open fun transpileElement(element: KtElement) {
        for ((elementClass, interfaceClass) in elementToTranspilerInterface) {
            if (elementClass.isInstance(element)) {
                @Suppress("UNCHECKED_CAST")
                val interfaceKClass = interfaceClass as KClass<out KtElementTranspiler<KtElement>>

                // add() returns false when the element is already in the set, indicating re-entry.
                if (!inProgressElements.add(element)) {
                    transpileWithDefault(element, interfaceKClass)
                    return
                }
                try {
                    transpile(element, interfaceKClass)
                } finally {
                    inProgressElements.remove(element)
                }
                return
            }
        }

        onUnsupportedElement(element)
    }

    /**
     * Transpiles [element] using the language-specific default transpiler for [interfaceKClass],
     * bypassing annotation-driven override lookup.
     *
     * Called by [transpileElement] when re-entry is detected (i.e. the same element is already
     * being processed higher on the call stack).  Falls back to [onUnsupportedElement] when no
     * default transpiler is registered for the given interface.
     */
    private fun transpileWithDefault(
        element: KtElement,
        interfaceKClass: KClass<out KtElementTranspiler<KtElement>>,
    ) {
        val defaultTranspiler = getTranspiler(interfaceKClass)
        if (defaultTranspiler != null) {
            defaultTranspiler.transpile(element, createContextForElement(element))
        } else {
            onUnsupportedElement(element)
        }
    }

    /**
     * Called by [transpileElement] when no transpiler is registered for [element].
     *
     * When [failOnUnsupported] is `true` (the default), throws a [KtoxUnsupportedException]
     * with a clear error message for named declarations.  When `false`, falls back to
     * the legacy behaviour: a warning printed to stderr.
     *
     * Language-specific subclasses may override this to emit a target-language error
     * expression (e.g. a Lua `error(...)` call or a C++ `static_assert(false, ...)`).
     */
    protected open fun onUnsupportedElement(element: KtElement) {
        if (element is KtNamedDeclaration) {
            if (failOnUnsupported) {
                throw KtoxUnsupportedException.forDeclaration(element)
            }
            val name = element.name ?: "?"
            System.err.println("Warning: unsupported declaration (${element::class.simpleName}): $name")
        }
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
     * this returns every match.
     */
    fun resolveSymbols(name: String): List<KtNamedDeclaration> =
        allFiles.flatMap { f ->
            val out = mutableListOf<KtNamedDeclaration>()
            for (decl in f.declarations) {
                if (decl is KtNamedDeclaration && decl.name == name) out += decl
                if (decl is KtClassOrObject) {
                    for (member in decl.declarations) {
                        if (member is KtNamedDeclaration && member.name == name) out += member
                    }
                    for (param in decl.primaryConstructorParameters) {
                        if (param.name == name) out += param
                    }
                }
            }
            out
        }

    private fun resolveSymbolUncached(name: String): KtNamedDeclaration? {
        // First pass: exact short-name match in all files (top-level or class members)
        for (f in allFiles) {
            for (decl in f.declarations) {
                if (decl is KtNamedDeclaration && decl.name == name) return decl
                if (decl is KtClassOrObject) {
                    for (member in decl.declarations) {
                        if (member is KtNamedDeclaration && member.name == name) return member
                        // Also scan one level deeper for companion object / nested object members.
                        // This ensures bare names like `::isCute` resolve when `isCute` is defined
                        // inside a companion object in the same source file (even without an explicit
                        // import).
                        if (member is KtClassOrObject) {
                            for (innerMember in member.declarations) {
                                if (innerMember is KtNamedDeclaration && innerMember.name == name) {
                                    return innerMember
                                }
                            }
                        }
                    }
                    for (param in decl.primaryConstructorParameters) {
                        if (param.name == name) return param
                    }
                }
            }
        }
        // Second pass: FQN match
        for (f in allFiles) {
            val pkg = f.packageFqName.asString()
            for (decl in f.declarations) {
                val declName = (decl as? KtNamedDeclaration)?.name ?: continue
                val fqn = if (pkg.isEmpty()) declName else "$pkg.$declName"
                if (fqn == name) return decl
                if (decl is KtClassOrObject) {
                    for (member in decl.declarations) {
                        val memberName = (member as? KtNamedDeclaration)?.name ?: continue
                        val memberFqn = "$fqn.$memberName"
                        if (memberFqn == name) return member
                    }
                    for (param in decl.primaryConstructorParameters) {
                        val paramName = param.name ?: continue
                        val paramFqn = "$fqn.$paramName"
                        if (paramFqn == name) return param
                    }
                }
            }
        }

        // Third pass: Classpath fallback
        // If 'name' is already an FQN (contains a dot), use it; otherwise resolve via imports
        val fqn = if (name.contains('.')) name else resolveFqn(name, file)
        if (fqn != null) {
            val cls = forName(fqn)
            if (cls != null) {
                return createKtClassMock(cls)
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
                        // Fallback: scan java.class.path entries directly (non-URLClassLoader daemon).
                        val urls =
                            System
                                .getProperty("java.class.path")
                                ?.split(JFile.pathSeparator)
                                ?.mapNotNull { runCatching { JFile(it).toURI().toURL() }.getOrNull() }
                                ?: emptyList()
                        urls.flatMap { url ->
                            val root =
                                runCatching { JFile(url.toURI()) }.getOrNull() ?: return@flatMap emptyList()
                            val pkgSlash = pkg.replace('.', '/') + "/"
                            if (root.isFile) {
                                runCatching {
                                    JarFile(root).use { jar ->
                                        jar
                                            .entries()
                                            .toList()
                                            .filter {
                                                it.name.startsWith(
                                                    pkgSlash,
                                                ) && it.name.endsWith("Kt.class") &&
                                                    !it.name.removePrefix(pkgSlash).contains('/')
                                            }.map {
                                                if (pkg.isEmpty()) {
                                                    it.name.removeSuffix(
                                                        ".class",
                                                    )
                                                } else {
                                                    "$pkg.${it.name.removePrefix(
                                                        pkgSlash,
                                                    ).removeSuffix(".class")}"
                                                }
                                            }
                                    }
                                }.getOrDefault(emptyList())
                            } else if (root.isDirectory) {
                                val pkgDir = JFile(root, pkg.replace('.', '/'))
                                pkgDir
                                    .listFiles { _, fileName -> fileName.endsWith("Kt.class") }
                                    ?.map { f ->
                                        if (pkg.isEmpty()) {
                                            f.name.removeSuffix(
                                                ".class",
                                            )
                                        } else {
                                            "$pkg.${f.name.removeSuffix(".class")}"
                                        }
                                    }
                                    ?: emptyList()
                            } else {
                                emptyList()
                            }
                        }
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

        val params =
            if (kFunction != null) {
                kFunction.parameters
                    .filter { it.kind == kotlin.reflect.KParameter.Kind.VALUE }
                    .joinToString(", ") { p ->
                        val name = p.name ?: "arg"
                        "$name: Any?"
                    }
            } else {
                method.parameters.joinToString(", ") { p ->
                    val name = p.name
                    "$name: Any?"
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

        val function = psiFactory.createFunction("${annotationPrefix}fun ${method.name}($params) {}")
        return function
    }

    private fun createKtClassMock(cls: Class<*>): KtClass {
        val psiFactory = KtPsiFactory(file.project)
        val ctor = cls.constructors.maxByOrNull { it.parameterCount }
        val params = ctor?.parameters?.joinToString(", ") { p -> "${p.name ?: "p"}: Any?" } ?: ""
        return psiFactory.createClass("class ${cls.simpleName}($params)")
    }

    /**
     * Collect all simple names that are **Kotlin object singletons** (non-companion `object`
     * declarations) visible from the current [file].
     *
     * Resolution order:
     * 1. **Source pass** — every top-level `object` declaration in [allFiles] (covers the
     *    current project and any other source files in the same compilation unit).
     * 2. **Classpath pass** — for every non-wildcard import in [file], attempt to load the
     *    FQN from the compile classpath and check for a static `INSTANCE` field, which is
     *    the canonical JVM encoding of a Kotlin `object` declaration.
     *
     * This covers all three dependency origins:
     * - Same file (`file.declarations`)
     * - Same project, different file (`allFiles`)
     * - External dependency JAR (including Maven Central)
     */
    fun collectObjectSingletonNames(): Set<String> {
        val result = mutableSetOf<String>()

        // Pass 1: PSI scan of every file in the compilation unit.
        for (f in allFiles) {
            for (decl in f.declarations) {
                if (decl is KtObjectDeclaration && !decl.isCompanion()) {
                    decl.name?.let { result.add(it) }
                }
            }
        }

        // Pass 2: Classpath check for imported names that are Kotlin objects.
        for (import in file.importDirectives) {
            if (import.isAllUnder) continue
            val fqn = import.importedFqName?.asString() ?: continue
            val simpleName = fqn.substringAfterLast('.')
            if (simpleName in result) continue
            val cls = forName(fqn) ?: continue
            if (cls.declaredFields.any { it.name == "INSTANCE" }) {
                result.add(simpleName)
            }
        }

        return result
    }

    /**
     * Collect all simple names of **classes that own a companion object** visible from the
     * current [file].
     *
     * Resolution order:
     * 1. **Source pass** — every `class` in [allFiles] that contains a `companion object`.
     * 2. **Classpath pass** — for every non-wildcard import in [file], load the FQN and
     *    check for a static `Companion` field, which is the canonical JVM encoding of a
     *    Kotlin companion object.
     */
    fun collectClassesWithCompanions(): Set<String> {
        val result = mutableSetOf<String>()

        // Pass 1: PSI scan.
        for (f in allFiles) {
            for (decl in f.declarations) {
                if (decl is KtClass) {
                    val hasCompanion =
                        decl.body
                            ?.declarations
                            ?.filterIsInstance<KtObjectDeclaration>()
                            ?.any { it.isCompanion() } == true
                    if (hasCompanion) decl.name?.let { result.add(it) }
                }
            }
        }

        // Pass 2: Classpath check for imported names whose class has a Companion field.
        for (import in file.importDirectives) {
            if (import.isAllUnder) continue
            val fqn = import.importedFqName?.asString() ?: continue
            val simpleName = fqn.substringAfterLast('.')
            if (simpleName in result) continue
            val cls = forName(fqn) ?: continue
            if (cls.declaredFields.any { it.name == "Companion" }) {
                result.add(simpleName)
            }
        }

        return result
    }

    companion object {
        /**
         * Global lazy registry mapping a "clean" annotation FQN to the
         * `(transpilerClass, annotationTarget)` pair declared via
         * [KtTranspilerOverride.cleanAnnotation].
         *
         * Built once per JVM by scanning all JARs and class directories visible to the plugin
         * classloader (the classloader that loaded [KtFileTranspiler]) for annotation classes that
         * carry [KtTranspilerOverride] with a non-default [KtTranspilerOverride.cleanAnnotation].
         * The plugin classpath is fixed for the lifetime of a Gradle daemon, so the result is
         * cached indefinitely.
         *
         * This enables cross-JAR annotation aliasing: a lightweight annotation in
         * ktox-annotations (e.g. `@AltConstructor`) can trigger the same transpiler as a
         * ktox-lua annotation (e.g. `@CallConstructorClass`) without any direct dependency
         * between the two modules.
         */
        internal val cleanAnnotationRegistry:
            ConcurrentHashMap<String, Pair<KClass<out KtElementTranspiler<*>>, String>> by lazy {
            buildCleanAnnotationRegistry()
        }

        @Suppress("UNCHECKED_CAST")
        private fun buildCleanAnnotationRegistry():
            ConcurrentHashMap<String, Pair<KClass<out KtElementTranspiler<*>>, String>> {
            val result = ConcurrentHashMap<String, Pair<KClass<out KtElementTranspiler<*>>, String>>()
            val cl = KtFileTranspiler::class.java.classLoader ?: return result

            // Collect all JAR/directory roots visible to this classloader and its parents
            // (up to but not including the bootstrap loader).  URLClassLoader is the common
            // case in Gradle workers; Java 9+ AppClassLoader is used in test environments and
            // is NOT a URLClassLoader, so we fall back to java.class.path for those.
            val urls: List<java.net.URL> = run {
                val collected = mutableListOf<java.net.URL>()
                var cur: ClassLoader? = cl
                while (cur != null) {
                    if (cur is URLClassLoader) collected.addAll(cur.urLs)
                    cur = cur.parent
                }
                if (collected.isEmpty()) {
                    System.getProperty("java.class.path")
                        ?.split(JFile.pathSeparator)
                        ?.mapNotNull { runCatching { JFile(it).toURI().toURL() }.getOrNull() }
                        ?: emptyList()
                } else {
                    collected
                }
            }

            for (url in urls) {
                val root = runCatching { JFile(url.toURI()) }.getOrNull() ?: continue
                val classNames: List<String> =
                    when {
                        root.isFile && root.name.endsWith(".jar") ->
                            runCatching {
                                JarFile(root).use { jar ->
                                    jar.entries().toList()
                                        .filter {
                                            !it.isDirectory &&
                                                it.name.endsWith(".class") &&
                                                !it.name.contains('$')
                                        }.map { it.name.removeSuffix(".class").replace('/', '.') }
                                }
                            }.getOrDefault(emptyList())
                        root.isDirectory ->
                            root.walkTopDown()
                                .filter { it.isFile && it.name.endsWith(".class") && !it.name.contains('$') }
                                .map {
                                    it.relativeTo(root).path
                                        .removeSuffix(".class")
                                        .replace(JFile.separatorChar, '.')
                                }.toList()
                        else -> emptyList()
                    }

                for (className in classNames) {
                    val cls = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
                    if (!cls.isAnnotation) continue
                    // Support repeatable @KtTranspilerOverride — each instance may have a different
                    // cleanAnnotation alias.
                    val metas =
                        runCatching { cls.getAnnotationsByType(KtTranspilerOverride::class.java) }
                            .getOrNull() ?: continue
                    for (meta in metas) {
                        val cleanAnno = meta.cleanAnnotation
                        if (cleanAnno == Annotation::class) continue
                        result[cleanAnno.java.name] =
                            Pair(
                                meta.transpilerClass,
                                meta.target.name,
                            )
                    }
                }
            }
            return result
        }
    }
}
