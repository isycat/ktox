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
    /**
     * Project-plus-library map of declaration FQN → emitted module path, from the language
     * module's symbol index. A constructor value (not a subclass override) because the PSI
     * lowering in `init` consults it — a subclass field is not assigned yet at that point.
     */
    private val transpiledSymbolIndex: Map<String, String> = emptyMap(),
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
     * When `true`, members of a non-companion `object` emit CLASS-style — method shorthand
     * without object-literal commas. Set (via [TranspilerContext.objectMembersEmitClassStyle])
     * by override transpilers that re-house an object's members inside a class construct
     * (e.g. a singleton view object emitted as a hidden impl class) around their
     * `transpileDefault` member delegation. Lives here because member delegation re-enters
     * through [transpileElement] with a FRESH per-element context — only file-level state
     * survives the hop. Backends whose member syntax does not differ ignore it.
     */
    var objectMembersEmitClassStyle: Boolean = false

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
            // An INTERFACE reaching reflection just means no default is registered — callers
            // decide (the dispatch path throws "No transpiler found"). A CONCRETE override class
            // failing to instantiate is a declared override that cannot run: fail loudly here —
            // returning null would silently fall back to DEFAULT emission and ship degraded
            // output (no constructor/bootstrap on a view class) with no error anywhere.
            if (transpilerClass.java.isInterface) {
                null
            } else {
                throw IllegalStateException(
                    "Transpiler override ${transpilerClass.qualifiedName} could not be instantiated — " +
                        "the override is declared (via @KtTranspilerOverride) but cannot run",
                    e,
                )
            }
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

    /** See [KtoxResolution.resolveFqn] (the import/package-naive resolver used by symbol lookup). */
    fun resolveFqn(
        shortName: String,
        file: KtFile,
    ): String? = resolution.resolveFqn(shortName, file)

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
    // Memoized per callee NAME: this runs for EVERY call expression during emission, and
    // the uncached lookup walks project declarations — a generated data file's tens of
    // thousands of ctor calls made this the single hottest emission frame (JFR: ~9% of a
    // full pocket2 build). Per-instance map: each file's emission runs on one worker.
    private val classTranspilerOverrideCache = HashMap<String, java.util.Optional<KtClassTranspiler>>()

    fun findClassTranspilerOverride(callee: String): KtClassTranspiler? =
        classTranspilerOverrideCache
            .getOrPut(callee) { java.util.Optional.ofNullable(findClassTranspilerOverrideUncached(callee)) }
            .orElse(null)

    private val objectTranspilerOverrideCache =
        HashMap<org.jetbrains.kotlin.psi.KtObjectDeclaration, java.util.Optional<KtObjectTranspiler>>()

    /** See [TranspilerContext.findObjectTranspilerOverride]. */
    fun findObjectTranspilerOverride(declaration: org.jetbrains.kotlin.psi.KtObjectDeclaration): KtObjectTranspiler? =
        objectTranspilerOverrideCache
            .getOrPut(declaration) {
                val transpilerClass = findTranspilerOverride(declaration)?.first
                java.util.Optional.ofNullable(
                    if (transpilerClass != null && KtObjectTranspiler::class.java.isAssignableFrom(transpilerClass.java)) {
                        @Suppress("UNCHECKED_CAST")
                        getTranspiler(transpilerClass as KClass<out KtObjectTranspiler>)
                    } else {
                        null
                    },
                )
            }.orElse(null)

    @Suppress("UNCHECKED_CAST")
    private fun findClassTranspilerOverrideUncached(callee: String): KtClassTranspiler? {
        // 1. Search in current project's source files (same-project case) — via the shared
        // project symbol index, not a per-call scan of every file's declaration list.
        val targetClass =
            resolution
                .resolveSymbols(callee)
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
     * The emission-free resolution context for this source set. Symbol lookup lives in
     * [KtoxResolution] — ONE implementation, usable by the PSI lowering pass without any
     * transpiler instance. These delegates keep existing call sites working.
     */
    val resolution: KtoxResolution by lazy { KtoxResolution(file, allFiles) }

    /**
     * The words THIS target reserves, which a top-level function or property renames for — see
     * [KotlinMetadata.RESERVED_LOCAL_NAMES]. Every language names its own; the union is the default.
     */
    protected open val reservedTopLevelNames: Set<String>
        get() = KotlinMetadata.RESERVED_LOCAL_NAMES

    /**
     * Whether a top-level EXTENSION function named with one of [reservedTopLevelNames] renames too: true for a target
     * whose free face of an extension on a primitive receiver is the bare name (C++, `std::string or(..)`), false where
     * every face carries the receiver's prefix (`string_repeat`, `Sub_N_ext_let`), which no word can collide with.
     */
    protected open val renamesReservedExtensionFunctions: Boolean
        get() = false

    /**
     * The words THIS target cannot name a MEMBER with, which a program member declared with one respells for
     * ([KtoxLoweringPass]'s reservedMemberNames). Empty unless the language names its own.
     */
    protected open val reservedMemberNames: Set<String>
        get() = emptySet()

    /**
     * Whether THIS target's functions overload by their parameters, as Kotlin's do (C++), so a member overloaded in Kotlin
     * keeps its Kotlin name in every declaration and call ([KtoxLoweringPass]'s overloadsByParameters). A target whose
     * functions are one slot per name (lua, JS) names each overload apart.
     */
    protected open val overloadsByParameters: Boolean
        get() = false

    /**
     * [bindsHostDeclarations] for the emission check, answered at construction: the lowering in `init` below rewrites the
     * program's bindings onto the host's names.
     */
    private val bindsHost: Boolean = KtoxEmissionCheck.enabled && bindsHostDeclarations(file, allFiles)

    /** The target this transpiler emits for, as a [KtoxEmissionVerifier] names it: `lua`, `js`, `cpp`. */
    protected abstract val emissionLanguage: String

    /** The variant of [emissionLanguage] this file is written in: a lua version, a JS `script` or `module`, a C++ standard. */
    protected abstract val emissionDialect: String

    /** Emits the whole file with its dense line mapping. Only [transpileWithMapping] calls it, and verifies what it answers. */
    protected abstract fun emitFile(): TranspileResult

    /**
     * The emitted file and its line mapping. Every target's every emission comes out here, so under [KtoxEmissionCheck]
     * (every test task) a file its own target cannot load fails the transpile that wrote it.
     */
    fun transpileWithMapping(): TranspileResult =
        emitFile().also {
            if (KtoxEmissionCheck.enabled) {
                KtoxEmissionCheck.verify(
                    KtoxEmittedFile(emissionLanguage, emissionDialect, JFile(file.name).name, it.content, bindsHost),
                )
            }
        }

    /** The emitted file ([transpileWithMapping]'s content). */
    fun transpile(): String = transpileWithMapping().content

    /**
     * True when [fqn] has a transpiled artifact in the program (its own module or a classpath
     * jar bundling transpiled output) — such a symbol has runtime identity in the emitted code.
     */
    fun hasTranspiledSymbol(fqn: String): Boolean = transpiledSymbolIndex.containsKey(fqn)

    init {
        // PSI lowering (rewritten-PSI-as-IR): core resolves @NativeName and REWRITES the tree before any
        // language code sees it — the source name no longer exists downstream, so a language module cannot
        // use the wrong name. Runs once per transpiled file, for every target language, here in core.
        //
        // The lowering is a RESOLUTION pass, and resolution REQUIRES the compile-classpath context (the
        // thread-local transpiler classloader every real transpile entry sets). Throwaway constructions
        // without it (e.g. the static stdlib-lib detection) must NOT resolve — their misses would poison
        // the JVM-global classpath caches for the real transpile that follows.
        if (transpilerClassLoader.get() != null) {
            // Pin THIS run's symbol index to the transpiling thread BEFORE any lowering/emission
            // so the free-function inference helpers (KtoxSymbolIndex.current()) never observe
            // another (parallel) task's index or a previous run's PSI.
            // The frontend's session first: making it declares in each file what the file names of the Kotlin
            // runtime ([KtoxKotlinRuntime]), which the index below then lists with the program's own.
            KtoxAnalysis.prime(file)
            // And what a file names of it and does not call is taken out again, before anything lists the file.
            KtoxTiming.count("KtoxKotlinRuntime.settle") { KtoxKotlinRuntime.settle(allFiles) }
            KtoxTiming.count("KtoxSymbolIndex.forFiles") {
                KtoxSymbolIndex.pinToThread(KtoxSymbolIndex.forFiles(allFiles))
            }
            // An ALREADY-LOWERED tree is never re-lowered or re-primed: the core lowering is
            // target-agnostic (it runs once for every language), so a warm parser
            // ([KtoxWarmPool]) serves the same lowered PSI to a second task (e.g. the shared
            // module's JS transpile after its Lua transpile) or a repeat build. The check and
            // the pass are atomic per FILE — a concurrent task must never emit a tree that
            // another task is still mid-lowering.
            synchronized(file) {
                if (file.getUserData(KtoxLoweringPass.LOWERED) != true) {
                    // Materialize the K1 type oracle BEFORE the first mutation: analysis must
                    // see the PRISTINE tree (a lazy trigger mid-lowering would analyze
                    // half-rewritten Kotlin).
                    KtoxAnalysis.prime(file)
                    KtoxTiming.count("KtoxLoweringPass.lower") {
                        KtoxLoweringPass(
                            resolution,
                            ::hasTranspiledSymbol,
                            reservedTopLevelNames,
                            reservedMemberNames,
                            overloadsByParameters = overloadsByParameters,
                            renamesReservedExtensionFunctions = renamesReservedExtensionFunctions,
                        ).lower(file)
                    }
                }
            }
        }
    }

    /** See [KtoxResolution.resolveSymbol]. */
    fun resolveSymbol(name: String): KtNamedDeclaration? = resolution.resolveSymbol(name)

    /** See [KtoxResolution.resolveSymbols]. */
    fun resolveSymbols(name: String): List<KtNamedDeclaration> = resolution.resolveSymbols(name)

    /**
     * Top-level extension declarations (functions and properties) **visible to [file]** under
     * Kotlin's scoping rules, in precedence order:
     * 1. [file]'s own declarations,
     * 2. non-`private` declarations from same-package files and package-wildcard-imported files,
     * 3. individually imported declarations from other packages.
     *
     * Language modules key their call-site routing maps by SIMPLE name, so on a name collision
     * the earlier entry is the more local declaration — insert first-wins (`putIfAbsent`), never
     * overwrite. Scanning only `file.declarations` made every cross-file extension call silently
     * fall through to plain member dispatch (pocket2 KTOX-ISSUES #16).
     *
     * Cross-file files are matched by file name, not identity: the transpiled [file] is a lowered
     * copy of the indexed tree, so `===` against [allFiles] entries is meaningless (same
     * convention as [findEmittedClassNameCollision]).
     */
    fun visibleTopLevelExtensions(): List<KtCallableDeclaration> {
        fun extensionsIn(f: KtFile) =
            f.declarations
                .filterIsInstance<KtCallableDeclaration>()
                .filter { (it is KtNamedFunction || it is KtProperty) && it.receiverTypeReference != null }

        val result = ArrayList<KtCallableDeclaration>(extensionsIn(file))
        // Every file's top-level extensions, read once per batch: each file transpiled re-read every file's declarations.
        val extensionsByFile =
            KtoxBatch.sharedEmissionFact("topLevelExtensionsByFile", allFiles) { allFiles.associateWith { extensionsIn(it) } }

        val ownPath = file.name
        val ownPackage = file.packageFqName.asString()
        val importedFqns = mutableSetOf<String>()
        val wildcardPackages = mutableSetOf<String>()
        for (import in file.writtenImportDirectives()) {
            val fqn = import.importedFqName?.asString() ?: continue
            if (import.isAllUnder) wildcardPackages.add(fqn) else importedFqns.add(fqn)
        }

        for (f in allFiles) {
            if (f.name == ownPath) continue
            val pkg = f.packageFqName.asString()
            val wholeFileVisible = pkg == ownPackage || pkg in wildcardPackages
            for (decl in extensionsByFile[f] ?: extensionsIn(f)) {
                // `private` top-level declarations are file-scoped in Kotlin.
                if (decl.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)) continue
                if (!wholeFileVisible) {
                    val name = decl.name ?: continue
                    val fqn = if (pkg.isEmpty()) name else "$pkg.$name"
                    if (fqn !in importedFqns) continue
                }
                result.add(decl)
            }
        }
        return result
    }

    /**
     * Operator-overload classes visible ACROSS the whole compilation, keyed by simple class
     * name. [collectOperatorOverloadClasses] alone scans one file, so an operator class
     * consumed from another file (or module — shared's StatBuffs `operator fun get` read by
     * the lua module's StatCalculator) silently fell back to raw indexing (#129, the #16
     * disease for operators). Own-file entries win on a simple-name collision (first-wins),
     * matching the routing maps' convention.
     */
    fun visibleOperatorOverloadClasses(): Map<String, Set<String>> {
        val result = file.collectOperatorOverloadClasses().toMutableMap()
        for (f in allFiles) {
            if (f.name == file.name) continue
            for ((cls, ops) in f.collectOperatorOverloadClasses()) {
                result.putIfAbsent(cls, ops)
            }
        }
        return result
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
    fun collectObjectSingletonNames(includeInstanceLike: Boolean = true): Set<String> {
        // The program's own objects, read once per batch (per emitting thread): the scan ran per file transpiled.
        val declared =
            KtoxBatch.sharedEmissionFact("objectSingletonNames:$includeInstanceLike", allFiles) {
                val names = mutableSetOf<String>()

                // Pass 1: PSI scan of every file in the compilation unit.
                for (f in allFiles) {
                    for (decl in f.declarations) {
                        if (decl is KtObjectDeclaration && !decl.isCompanion()) {
                            // An object WITH supertypes is INSTANCE-LIKE (#152): it participates in
                            // interface/base dispatch, so its members define and dispatch COLON like
                            // any class instance — dot-static routing would shift arguments.
                            if (!includeInstanceLike && decl.superTypeListEntries.isNotEmpty()) continue
                            decl.name?.let { names.add(it) }
                        }
                    }
                }

                // Pass 2: Classpath check for imported names that are Kotlin objects.
                names
            }
        val result = declared.toMutableSet()

        for (import in file.writtenImportDirectives()) {
            if (import.isAllUnder) continue
            val fqn = import.importedFqName?.asString() ?: continue
            val simpleName = fqn.substringAfterLast('.')
            if (simpleName in result) continue
            val cls = forName(fqn) ?: continue
            if (cls.declaredFields.any { it.name == "INSTANCE" }) {
                // Same instance-like exclusion for CLASSPATH objects (#152).
                val instanceLike =
                    cls.interfaces.isNotEmpty() ||
                        (cls.superclass != null && cls.superclass != Any::class.java && cls.superclass != Object::class.java)
                if (!includeInstanceLike && instanceLike) continue
                result.add(simpleName)
            }
        }

        // Pass 3: top-level VAL aliases (`val activeRuleset: RulesetConfig = Gen1Ruleset`) —
        // the alias IS the object at runtime, so calls through it must keep DOT dispatch:
        // a colon call against a dot-defined object method shifts every argument by one
        // (#148). Fixpoint loop covers alias-of-alias chains.
        var grew = true
        while (grew) {
            grew = false
            for (f in allFiles) {
                for (decl in f.declarations) {
                    if (decl !is org.jetbrains.kotlin.psi.KtProperty || decl.isVar) continue
                    val name = decl.name ?: continue
                    if (name in result) continue
                    val init = decl.initializer as? org.jetbrains.kotlin.psi.KtNameReferenceExpression ?: continue
                    if (init.getReferencedName() in result) {
                        result.add(name)
                        grew = true
                    }
                }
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
    /**
     * Every ENUM class the compilation unit declares, top-level or nested, by simple name: the receiver of the
     * synthetic statics (`Color.values()`, `Color.valueOf(...)`), which dispatch on no instance.
     */
    fun collectEnumClassNames(): Set<String> =
        KtoxBatch.sharedEmissionFact("enumClassNames", allFiles) {
            allFiles.flatMapTo(mutableSetOf()) { f ->
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .findChildrenOfType(f, KtClass::class.java)
                    .filter { it.isEnum() }
                    .mapNotNull { it.name }
            }
        }

    fun collectClassesWithCompanions(): Set<String> {
        // The program's own classes with a companion, read once per batch (per emitting thread).
        val declared =
            KtoxBatch.sharedEmissionFact("classesWithCompanions", allFiles) {
                val names = mutableSetOf<String>()

                // Pass 1: PSI scan.
                for (f in allFiles) {
                    for (decl in f.declarations) {
                        if (decl is KtClass) {
                            val hasCompanion =
                                decl.body
                                    ?.declarations
                                    ?.filterIsInstance<KtObjectDeclaration>()
                                    ?.any { it.isCompanion() } == true
                            if (hasCompanion) decl.name?.let { names.add(it) }
                        }
                    }
                }

                // Pass 2: Classpath check for imported names whose class has a Companion field.
                names
            }
        val result = declared.toMutableSet()

        for (import in file.writtenImportDirectives()) {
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
                    // Override-alias annotations live in ktox modules (language plugins and
                    // consumer tracks alike declare them under the com.isycat.ktox namespace).
                    // Class.forName-LOADING every class of every jar on the worker classpath
                    // cost seconds per daemon and filled metaspace with tens of thousands of
                    // classes (kotlin-compiler-embeddable alone) — which is what killed
                    // long-lived daemons on classpath churn.
                    if (!className.startsWith("com.isycat.ktox")) continue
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
