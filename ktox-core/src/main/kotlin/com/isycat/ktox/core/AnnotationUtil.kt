package com.isycat.ktox.core

import org.jetbrains.kotlin.metadata.jvm.deserialization.JvmProtoBufUtil
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.psiUtil.containingClassOrObject
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Method
import java.net.URLClassLoader
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile
import kotlin.reflect.KClass
import kotlin.reflect.full.functions
import kotlin.reflect.full.memberProperties
import java.io.File as JFile

private const val NATIVE_NAME = "NativeName"
private const val NATIVE_NAME_FQN = "com.isycat.ktox.annotations.NativeName"
private const val REPLACE_REFERENCES_WITH_LITERAL = "ReplaceReferencesWithLiteral"
private const val REPLACE_REFERENCES_WITH_LITERAL_FQN =
    "com.isycat.ktox.annotations.ReplaceReferencesWithLiteral"
private const val KTOX_LIBRARY_SOURCE = "KtoxLibrarySource"

/**
 * Global negative cache for [forName]: class names whose [Class.forName] call has already
 * been attempted and failed.  Keyed by raw class name string.
 *
 * Because the compile classpath is fixed for a run, a name that
 * fails once will always fail, so it is safe to cache failures globally.  This eliminates
 * repeated [ClassNotFoundException] / [NoClassDefFoundError] catches for every annotation
 * encountered on every element during transpilation.
 */
private val forNameNegativeCache: MutableSet<String> = KtoxRunState.classpathMemo<String, Boolean>().keySet(true)

/** Loader-scoped names [forName] has loaded at least once — skips the resource probe. */
private val forNameKnownLoadable: MutableSet<String> = KtoxRunState.classpathMemo<String, Boolean>().keySet(true)

/**
 * The classes [forName] loaded, by the same loader-scoped key, held WEAKLY: a quarter of a million loads by name a
 * module (pocket2) were the loader's map lookups of names loaded before. A weak reference pins no classloader.
 */
private val forNameLoaded: ConcurrentHashMap<String, java.lang.ref.WeakReference<Class<*>>> = KtoxRunState.classpathMemo()

/**
 * Memo for [resolveNativeName]'s imported-package extension scan, keyed by
 * (loader, imported packages, receiver FQN, member name, use-site target) — hit AND miss.
 */
private val extensionScanCache: ConcurrentHashMap<String, Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Global cache mapping `"<jar absolute path>#<package/slash/>"` to the list of
 * top-level (non-inner) class names (FQN strings) in that package inside that JAR.
 *
 * [findTopLevelPropertyGetter] and [resolveTopLevelPropertyNativeName] open and enumerate
 * every JAR in the classpath on **every** call — once per dot-expression receiver during
 * transpilation.  With N JARs and M dot-expressions this produces N×M JAR opens.  Caching
 * the entry list per (jar, package) pair reduces this to at most N×P opens where P is the
 * number of distinct packages referenced (typically very small), and zero opens for any
 * (jar, package) pair after the first pass.
 */
private val jarPackageContentsCache: ConcurrentHashMap<String, List<String>> = KtoxRunState.classpathMemo()

/**
 * jar path → (package-slash prefix → simple class names): the WHOLE jar indexed in one entries()
 * pass, so any number of distinct package probes against it are map lookups. See
 * [classpathClassesForPackage].
 */
private val jarPackageIndexCache: ConcurrentHashMap<String, Map<String, List<String>>> = KtoxRunState.classpathMemo()

/**
 * Global cache for [resolveNativeNameFromClasspath] results.
 *
 * The (className, memberName, useSiteTarget) → nativeName mapping is entirely
 * determined by the compile classpath, which is fixed for a run.  Without this
 * cache, every dot-expression receiver in the source causes a
 * [Class.getMethods] scan plus annotation inspection on every single transpile call.
 *
 * Uses [java.util.Optional] as the value type so that a cached `null` (no @NativeName)
 * can be distinguished from an absent cache entry.
 */
private val resolveNativeNameFromClasspathCache:
    ConcurrentHashMap<String, java.util.Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Global cache for [resolveTopLevelPropertyReplaceReferencesWithLiteral] results.
 *
 * Keyed by FQN string; uses [java.util.Optional] to distinguish a cached `null`
 * (no annotation) from an absent entry.  The classpath is fixed for a run, so caching is safe.
 */
private val resolveTopLevelPropertyReplaceReferencesCache:
    ConcurrentHashMap<String, java.util.Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Global cache for [resolveMethodReturnTypeFromClasspath] results.
 *
 * Called for every chained receiver in [KtExpressionTranspiler.getReceiverFqn]
 * (e.g. `a.b.c` → two classpath lookups).  The classpath is fixed, so caching
 * eliminates repeated [Class.getMethods] scans for the same (class, method) pair.
 */
private val resolveMethodReturnTypeCache:
    ConcurrentHashMap<String, java.util.Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Global cache for [existsOnClasspath] results (classpath-stable).
 *
 * [existsOnClasspath] is called by [resolveFqn] on every import in the file for every
 * star-import package resolution.  Caching eliminates repeated JAR scans for the same FQN.
 */
private val existsOnClasspathCache: ConcurrentHashMap<String, Boolean> = KtoxRunState.classpathMemo()

/**
 * Global cache for the per-FQN value-class / typealias check in [isValueClassOrTypealias].
 *
 * The class structure (whether a class has `constructor-impl`) is fixed by the classpath.
 * Caching avoids re-loading and re-scanning the class on every constructor call site.
 */
private val isValueClassByFqnCache: ConcurrentHashMap<String, Boolean> = KtoxRunState.classpathMemo()

/**
 * Full-result cache for [classpathClassesForPackage], keyed by classloader identity + package.
 *
 * Even with the per-JAR index, every uncached call still walks ALL classpath URLs doing a
 * `toURI()` + `isFile` stat per URL. Symbol resolution probes packages millions of times on a
 * large project, so those stat syscalls (especially on Windows) dominated transpile time.
 */
private val classesForPackageCache: ConcurrentHashMap<String, List<String>> = KtoxRunState.classpathMemo()

/**
 * Per-FQN cache for [findTopLevelPropertyGetter] (and thus [resolveTopLevelPropertyClass]).
 *
 * An uncached lookup does `Class.forName` + a `methods` scan over EVERY class in the package —
 * huge for generated API packages — once per property REFERENCE. Misses (the common case: the
 * name simply isn't a top-level property) are cached as [Optional.empty].
 *
 * Holds (declaring class FQN, method name) — NEVER the [java.lang.reflect.Method] itself: a
 * Method pins its declaring Class and therefore the whole worker URLClassLoader (classes +
 * metaspace) in this JVM-global map across builds (gradle daemons died of metaspace on
 * classpath churn). Re-reflecting on a hit is two cached JVM lookups.
 */
private val topLevelPropertyGetterCache:
    ConcurrentHashMap<String, java.util.Optional<Pair<String, String>>> = KtoxRunState.classpathMemo()

/**
 * Per-FQN cache for [resolveTopLevelPropertyNativeName] — same package-wide reflection scan
 * shape as [topLevelPropertyGetterCache], called per reference from name resolution.
 */
private val topLevelPropertyNativeNameCache:
    ConcurrentHashMap<String, java.util.Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Cache for [resolveTopLevelFunctionReturnType], keyed by the candidate-package list + function
 * name (the packages fully determine the answer; files with identical imports share entries).
 * Uncached, every bare call site scanned every `*Kt` facade class in every star-imported package.
 */
private val topLevelFunctionReturnTypeCache:
    ConcurrentHashMap<String, java.util.Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Thread-local [ClassLoader] used by [resolveNativeNameFromClasspath],
 * [resolveMethodReturnTypeFromClasspath], and related helpers to load classes
 * from the project's compile classpath.
 *
 * Set this to a [java.net.URLClassLoader] that covers the project's compile
 * dependencies before any classpath-reflection call, and restore it afterwards.
 * [KotlinToLuaTranspiler.transpile] does this automatically via the helper
 * [withTranspilerClassLoader].
 */
val transpilerClassLoader: ThreadLocal<ClassLoader?> = ThreadLocal()

/**
 * Runs [block] with [classLoader] installed as the [transpilerClassLoader] for
 * the current thread, restoring the previous value on exit (even on exception).
 */
fun <T> withTranspilerClassLoader(
    classLoader: ClassLoader,
    block: () -> T,
): T {
    val previous = transpilerClassLoader.get()
    transpilerClassLoader.set(classLoader)
    return try {
        block()
    } finally {
        transpilerClassLoader.set(previous)
    }
}

/**
 * Resolve [className] using the [transpilerClassLoader] (project compile
 * classpath) when available, falling back to the context class loader.
 */
/**
 * Scopes a JVM-global classpath-cache key by the ACTIVE classloader. ktox is consumed as a Gradle plugin
 * (jars), so several transpile tasks with DIFFERENT compile classpaths share one daemon JVM — a name-only
 * key lets one task's (or a no-context caller's) result poison another task's lookups.
 */
internal fun loaderScopedKey(raw: String): String {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    return "${System.identityHashCode(cl)}:$raw"
}

fun forName(className: String): Class<*>? {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    val cacheKey = loaderScopedKey(className)
    forNameLoaded[cacheKey]?.get()?.let { return it }
    if (cacheKey in forNameNegativeCache) return null
    // Resource probe BEFORE Class.forName, but only for NEVER-LOADED names: resolution
    // tries thousands of GUESSED FQNs (resolveFqn's current-package fallback,
    // top-level-getter candidates), and a miss pays a ClassNotFoundException walk of the
    // whole parent chain (~35ms through a Gradle worker chain) — getResource answers
    // "is there a .class file" without the throw. A KNOWN hit skips the probe: re-probing
    // per call made getResource itself a hotspot (~50k calls on pocket2), while
    // Class.forName on an already-loaded class is a cheap loader-map hit. The positive
    // cache holds STRINGS only — caching Class objects JVM-globally pins classloaders
    // (the metaspace-death lesson).
    if (cacheKey !in forNameKnownLoadable) {
        if (KtoxTiming.count("forName.resourceProbe") {
                cl.getResource(className.replace('.', '/') + ".class")
            } == null
        ) {
            forNameNegativeCache.add(cacheKey)
            return null
        }
    }
    return try {
        KtoxTiming.count("forName.load") { Class.forName(className, false, cl) }
            .also {
                forNameKnownLoadable.add(cacheKey)
                forNameLoaded[cacheKey] = java.lang.ref.WeakReference(it)
            }
    } catch (_: Throwable) {
        // Catches ClassNotFoundException, NoClassDefFoundError (missing transitive
        // dependency), and any other loading / verification failure.
        forNameNegativeCache.add(cacheKey)
        null
    }
}

/**
 * Resolves the JVM [Class] to use for reflection when [fqn] does **not** name a
 * JVM class directly (i.e. [forName] returned `null`).
 *
 * Kotlin top-level `val`/`var` declarations are compiled into a synthetic
 * file-level class (e.g. `ApiKt`) as static getter methods.  For example:
 * ```kotlin
 * // file api.kt, package com.example.engine
 * val HeroList: CScriptHeroList = externalSource()
 * ```
 * compiles to `ApiKt.getHeroList(): CScriptHeroList`.  When a transpiler sees
 * `import com.example.engine.UnitList` and tries to load that as a class it
 * fails.  This function scans every class in the same package (from the
 * [transpilerClassLoader]) looking for a static zero-argument getter whose
 * name is `get{CapShortName}`.  When found it returns the getter's return type
 * — i.e. the **declared type of the property** — which is the class that
 * actually carries the `@NativeName` annotations we need.
 *
 * Returns `null` if [fqn] is a class (callers should try [forName] first),
 * if the package cannot be scanned, or if no matching getter is found.
 */
fun resolveTopLevelPropertyClass(fqn: String): Class<*>? =
    findTopLevelPropertyGetter(fqn)?.let { getter ->
        val retType = getter.returnType
        if (retType == Void.TYPE || retType == Any::class.java) null else retType
    }

/**
 * Returns the `@NativeName` value on the compiled getter method of a Kotlin
 * top-level property (e.g. `@NativeName("CEngineUIManager") val CustomUI: …`
 * compiles to `ApiKt.getCustomUI()` carrying the annotation).
 *
 * Kotlin stores property-level annotations (without `@get:` use-site target) on a
 * synthetic method named `getX$annotations()`.  This function checks both the real
 * getter AND the `$annotations` synthetic method so that both
 * `@get:NativeName("X") val foo` and `@NativeName("X") val foo` are resolved.
 *
 * Returns `null` when [fqn] is a class (not a top-level property), when no
 * matching getter is found, or when the getter has no `@NativeName`.
 */
fun resolveTopLevelPropertyNativeName(fqn: String): String? {
    val key = loaderScopedKey(fqn)
    topLevelPropertyNativeNameCache[key]?.let { return it.orElse(null) }
    val result = resolveTopLevelPropertyNativeNameUncached(fqn)
    topLevelPropertyNativeNameCache[key] = java.util.Optional.ofNullable(result)
    return result
}

private fun resolveTopLevelPropertyNativeNameUncached(fqn: String): String? {
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val shortName = fqn.substringAfterLast('.')
    val getterNames = jvmGetterNameCandidates(shortName)
    // Kotlin synthetic methods that hold property-level annotations (no use-site target)
    val annotationsMethodNames = getterNames.map { "$it\$annotations" }

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null

    for (className in scanClassesForPackage(cl, pkg)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue

        // Check real getter first (covers `@get:NativeName` use-site annotations).
        val realGetter =
            runCatching {
                candidate.methods.firstOrNull { m ->
                    m.name in getterNames &&
                        java.lang.reflect.Modifier
                            .isStatic(m.modifiers) &&
                        m.parameterCount == 0
                }
            }.getOrNull()
        if (realGetter != null) {
            // A `@get:NativeName` on a top-level `val` names an external no-arg getter FUNCTION (e.g.
            // `GetWorldMinX`, `GetMapName`), so READING the property is a call. Emit it with `()` — the
            // transpiler's function-getter convention — unless the name already carries them. (A
            // property-level `@NativeName`, handled via `$annotations` below, names a bare value/object
            // like `CEngineUIManager` and is left as-is.)
            realGetter.nativeName()?.let { return if (it.contains('(')) it else "$it()" }

            // Also check the Kotlin synthetic $annotations method (generated when
            // @NativeName is placed on the property without a use-site target, which
            // stores the annotation in Kotlin metadata via a synthetic method).
            val annotationsMethod =
                runCatching {
                    candidate.declaredMethods.firstOrNull { m ->
                        m.name in annotationsMethodNames &&
                            java.lang.reflect.Modifier
                                .isStatic(m.modifiers)
                    }
                }.getOrNull()
            annotationsMethod?.nativeName()?.let { return it }
        }
    }
    return null
}

/**
 * Scans the classpath for a static zero-argument getter method in the same
 * package as [fqn] whose name is `get{CapShortName}`.  This is how Kotlin
 * top-level `val`/`var` declarations are compiled (e.g.
 * `val HeroList: CScriptHeroList` → `ApiKt.getHeroList()`).
 *
 * Returns the [java.lang.reflect.Method] if found, `null` otherwise.
 */
private fun findTopLevelPropertyGetter(fqn: String): java.lang.reflect.Method? {
    val key = loaderScopedKey(fqn)
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    topLevelPropertyGetterCache[key]?.let { cached ->
        val ref = cached.orElse(null) ?: return null
        return runCatching {
            Class.forName(ref.first, false, cl).methods.firstOrNull {
                it.name == ref.second &&
                    java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0
            }
        }.getOrNull()
    }
    val result = findTopLevelPropertyGetterUncached(fqn)
    topLevelPropertyGetterCache[key] =
        java.util.Optional.ofNullable(result?.let { it.declaringClass.name to it.name })
    return result
}

private fun findTopLevelPropertyGetterUncached(fqn: String): java.lang.reflect.Method? {
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val shortName = fqn.substringAfterLast('.')
    val getterNames = jvmGetterNameCandidates(shortName)

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null

    for (className in scanClassesForPackage(cl, pkg)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
        val getter =
            runCatching {
                candidate.methods.firstOrNull { m ->
                    m.name in getterNames &&
                        java.lang.reflect.Modifier
                            .isStatic(m.modifiers) &&
                        m.parameterCount == 0
                }
            }.getOrNull() ?: continue
        return getter
    }
    return null
}

/**
 * Whether [propName] is Kotlin's `is`-prefixed BOOLEAN property form (`isValid`, `isServer`) —
 * the one shape whose JVM accessor names are not derived by capitalising the whole name.
 */
private fun isPrefixedProperty(propName: String): Boolean =
    propName.startsWith("is") && propName.length > 2 && propName[2].isUpperCase()

/**
 * The JVM getter names a Kotlin property [propName] can compile to: `getX`, plus the boolean
 * convention — a property named `isX` KEEPS `isX` as its getter (never `getIsX`), while any other
 * name may carry the Java-bean `isX` form for a `Boolean`.
 *
 * Probing a classpath type with `get$Cap`/`is$Cap` alone is silently wrong for exactly the `isX`
 * shape: `isValid` capitalises to `getIsValid`/`isIsValid`, names no compiler emits, so the property
 * reads as ABSENT from the class. Top-level globals learned that (`@get:NativeName`d `isServer`);
 * the classpath-INHERITED member probes had not, so a bare implicit-`this` read of a view's
 * inherited `isValid` matched no accessor and shipped receiverless — undefined in JS, nil in lua
 * (pocket2 KTOX-ISSUES #243).
 */
fun jvmGetterNameCandidates(propName: String): List<String> {
    val cap = propName.replaceFirstChar { it.uppercaseChar() }
    return listOf("get$cap", if (isPrefixedProperty(propName)) propName else "is$cap")
}

/**
 * The JVM setter names a MUTABLE Kotlin property [propName] can compile to. The `is`-prefixed form
 * drops the prefix (`var isValid` → `setValid`), the write-side face of [jvmGetterNameCandidates]'
 * rule: probing `set$Cap` alone misses it exactly as `get$Cap` missed the getter.
 */
fun jvmSetterNameCandidates(propName: String): List<String> {
    val cap = propName.replaceFirstChar { it.uppercaseChar() }
    if (!isPrefixedProperty(propName)) return listOf("set$cap")
    return listOf("set$cap", "set" + propName.substring(2))
}

/**
 * Returns the list of top-level (non-inner, non-anonymous) class FQNs in [pkg]
 * across all JARs and directories on [cl]'s URL list.
 *
 * The full result is memoized per (classloader, package) in [classesForPackageCache] so repeat
 * probes never touch the filesystem; first-time misses fill via [jarPackageIndexCache] (one
 * `entries()` pass per JAR ever) and [jarPackageContentsCache] (per directory entry). All three
 * live for the Gradle daemon lifetime — safe because a changed classpath means a new classloader.
 */
internal fun classpathClassesForPackage(
    cl: URLClassLoader,
    pkg: String,
): List<String> =
    // Key on the PASSED loader (not transpilerClassLoader) — callers may hand in a derived loader.
    classesForPackageCache.getOrPut("${System.identityHashCode(cl)}:$pkg") {
        KtoxTiming.count("classpathClassesForPackage(miss)") {
            classpathClassesForPackageUncached(cl, pkg)
        }
    }

private fun classpathClassesForPackageUncached(
    cl: URLClassLoader,
    pkg: String,
): List<String> {
    val result = mutableListOf<String>()
    for (url in cl.urLs) {
        val file = runCatching { JFile(url.toURI()) }.getOrNull() ?: continue
        result.addAll(classesInClasspathRoot(file, pkg))
    }
    return result
}

/**
 * [classpathClassesForPackage] against the PROCESS classpath (`java.class.path`) — the
 * fallback when the active loader is not a [URLClassLoader] (e.g. a Gradle worker/plugin
 * chain). Memoized per package like the URL variant: the previous inline scans re-opened
 * every jar on the classpath on EVERY probe (~25ms a call, thousands of probed FQNs).
 */
internal fun processClasspathClassesForPackage(pkg: String): List<String> =
    classesForPackageCache.getOrPut("process:$pkg") {
        KtoxTiming.count("processClasspathClassesForPackage(miss)") {
            (System.getProperty("java.class.path")?.split(JFile.pathSeparator) ?: emptyList())
                .flatMap { entry -> classesInClasspathRoot(JFile(entry), pkg) }
        }
    }

/**
 * Loader-agnostic package enumeration for loaders with NO URL list whose classpath may ALSO
 * not be `java.class.path` (isolated Gradle worker loaders serve their classes while the
 * process classpath holds only the worker bootstrap jar): [ClassLoader.getResources] on the
 * package directory yields its roots regardless of loader shape. Memoized like the URL
 * variant. Returns top-level (non-inner) class FQNs.
 */
internal fun classesForPackageViaResources(
    cl: ClassLoader,
    pkg: String,
): List<String> =
    classesForPackageCache.getOrPut("res:${System.identityHashCode(cl)}:$pkg") {
        KtoxTiming.count("classesForPackageViaResources(miss)") {
            val roots = runCatching { cl.getResources(pkg.replace('.', '/')) }.getOrNull()
            val out = mutableListOf<String>()
            if (roots != null) {
                for (url in roots.asSequence()) {
                    when (url.protocol) {
                        "file" ->
                            runCatching { JFile(url.toURI()) }.getOrNull()?.listFiles()?.forEach { f ->
                                val n = f.name
                                if (f.isFile && n.endsWith(".class") && !n.contains('$')) {
                                    val simple = n.removeSuffix(".class")
                                    out.add(if (pkg.isEmpty()) simple else "$pkg.$simple")
                                }
                            }

                        "jar" -> {
                            val jarPath = url.path.substringAfter("file:").substringBefore("!")
                            val decoded =
                                runCatching {
                                    java.net.URLDecoder.decode(jarPath, "UTF-8")
                                }.getOrDefault(jarPath)
                            out.addAll(classesInClasspathRoot(JFile(decoded), pkg))
                        }
                    }
                }
            }
            out
        }
    }

/**
 * THE package-scan entry point for symbol resolution: direct URL enumeration when the
 * loader exposes URLs, else the UNION of the process classpath and the loader's
 * [ClassLoader.getResources] roots — an isolated worker loader's classes may live in
 * NEITHER `java.class.path` nor a URL list. Gating any scan on `is URLClassLoader` alone
 * silently found NOTHING on such workers (the CI-only jar-face resolution failures).
 */
internal fun scanClassesForPackage(
    cl: ClassLoader,
    pkg: String,
): List<String> =
    if (cl is URLClassLoader) {
        classpathClassesForPackage(cl, pkg)
    } else {
        (processClasspathClassesForPackage(pkg) + classesForPackageViaResources(cl, pkg)).distinct()
    }

/** Top-level (non-inner) class FQNs of [pkg] within one classpath root (jar or class dir). */
private fun classesInClasspathRoot(
    file: JFile,
    pkg: String,
): List<String> {
    val pkgSlash = if (pkg.isEmpty()) "" else pkg.replace('.', '/') + "/"
    return if (file.isFile) {
        // ONE entries() pass per JAR ever, indexed by package. Symbol resolution probes
        // hundreds of DISTINCT candidate packages, and the previous per-(jar, package) cache
        // re-read the jar's whole entry list on every NEW package — jar scanning was ~20% of
        // large-project transpile time.
        val jarIndex =
            jarPackageIndexCache.getOrPut(file.absolutePath) {
                runCatching {
                    JarFile(file).use { jar ->
                        val byPkg = HashMap<String, MutableList<String>>()
                        for (entry in jar.entries()) {
                            val n = entry.name
                            if (!n.endsWith(".class") || n.contains('$')) continue
                            val slash = n.lastIndexOf('/')
                            val entryPkg = if (slash >= 0) n.substring(0, slash + 1) else ""
                            byPkg.getOrPut(entryPkg) { mutableListOf() }.add(
                                n.substring(slash + 1).removeSuffix(".class"),
                            )
                        }
                        byPkg
                    }
                }.getOrDefault(emptyMap())
            }
        jarIndex[pkgSlash]?.map { if (pkg.isEmpty()) it else "$pkg.$it" } ?: emptyList()
    } else {
        jarPackageContentsCache.getOrPut("${file.absolutePath}#$pkgSlash") {
            if (file.isDirectory) {
                val pkgDir = if (pkg.isEmpty()) file else JFile(file, pkg.replace('.', '/'))
                pkgDir
                    .listFiles { _, name -> name.endsWith(".class") && !name.contains('$') }
                    ?.map { f ->
                        val simpleName = f.name.removeSuffix(".class")
                        if (pkg.isEmpty()) simpleName else "$pkg.$simpleName"
                    }
                    ?: emptyList()
            } else {
                emptyList()
            }
        }
    }
}

/**
 * Like [forName] but also handles the case where [fqn] names a Kotlin
 * top-level property rather than a class (see [resolveTopLevelPropertyClass]).
 *
 * Use this wherever you need the JVM class that holds `@NativeName` members
 * for a receiver whose import might be a top-level val/var.
 */
fun forNameOrPropertyType(fqn: String): Class<*>? =
    forName(fqn)
        ?: resolveTopLevelPropertyClass(fqn)
        // A Kotlin typealias has no JVM class of its own; expand it to its underlying class so the
        // real class (and its @NativeName members) can be reflected. Binding libraries re-export
        // framework types this way (`typealias Panel = some.framework.Panel`).
        ?: expandTypeAlias(fqn)?.let { forName(it) }

/** Cache for [expandTypeAlias], keyed by the typealias FQN. */
private val typeAliasExpansionCache: ConcurrentHashMap<String, Optional<String>> = KtoxRunState.classpathMemo()

/**
 * Expands a Kotlin **typealias** [fqn] to the fully-qualified name of its underlying class by reading
 * the Kotlin `@Metadata` of the file facades in the typealias's package. A typealias has no JVM class
 * representation, so [forName] returns `null` for it; without expansion, a receiver explicitly typed
 * as the alias (or a value inferred from a function returning it) cannot be reflected and its
 * `@NativeName` members fall back to the raw Kotlin name (e.g. `addClass` instead of `AddClass`).
 *
 * Uses the low-level metadata reader bundled in kotlin-compiler-embeddable (available on the worker
 * classpath), so it adds no new runtime dependency. Returns `null` when [fqn] is not a resolvable
 * typealias, or on any reflection/metadata failure (callers then keep the original FQN).
 */
fun expandTypeAlias(fqn: String): String? {
    typeAliasExpansionCache[loaderScopedKey(fqn)]?.let { return it.orElse(null) }
    val result =
        try {
            expandTypeAliasUncached(fqn)
        } catch (_: Throwable) {
            null
        }
    typeAliasExpansionCache[loaderScopedKey(fqn)] = Optional.ofNullable(result)
    return result
}

private fun expandTypeAliasUncached(fqn: String): String? {
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val simpleName = fqn.substringAfterLast('.')
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null

    for (className in scanClassesForPackage(cl, pkg)) {
        // Package-level typealiases are compiled into file-facade classes (named `<File>Kt`).
        if (!className.endsWith("Kt")) continue
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
        val metadata = candidate.getAnnotation(Metadata::class.java) ?: continue
        // kind 2 = file facade, 5 = multifile class part — both can carry package-level typealiases.
        if (metadata.kind != 2 && metadata.kind != 5) continue
        val expanded =
            runCatching {
                val (nameResolver, proto) =
                    JvmProtoBufUtil.readPackageDataFrom(metadata.data1, metadata.data2)
                proto.typeAliasList
                    .firstOrNull { nameResolver.getString(it.name) == simpleName }
                    ?.takeIf { it.expandedType.hasClassName() }
                    ?.let { nameResolver.getQualifiedClassName(it.expandedType.className).replace('/', '.') }
            }.getOrNull()
        if (expanded != null) return expanded
    }
    return null
}

/**
 * Holds information about how a property should be accessed in the target language.
 */
data class PropertyAccessInfo(
    val name: String,
    val isFunctionCall: Boolean,
    /**
     * The access is a FREE function taking the receiver as its argument (`Name(recv)`), not a
     * method on the receiver (`recv:Name()`). Used for extensions on NATIVE class receivers:
     * host class tables may not exist as globals (dota's entity classes never do), so the
     * declaration emits `function <Native>_<name>(self)` and reads call it directly (#86).
     */
    val isFreeFunction: Boolean = false,
)

/**
 * Read the `@NativeName` (or `@get:NativeName` / `@set:NativeName`) value from
 * a PSI element, returning `null` when the annotation is absent.
 *
 * @param useSiteTarget `null` matches un-targeted or function-level; `"get"` /
 *   `"set"` matches property accessor targets.
 */
fun KtAnnotated.nativeName(useSiteTarget: String? = null): String? {
    val entries = annotationEntries

    val entry =
        entries.firstOrNull { entry ->
            val shortName = entry.shortName?.asString()
            if (shortName != NATIVE_NAME) return@firstOrNull false

            val actual = entry.useSiteTarget?.getAnnotationUseSiteTarget()?.renderName
            if (useSiteTarget == null) {
                // If we want no target, it must match NO target.
                // If it has a target, it's not the primary name of the property/field.
                actual == null
            } else {
                // If we want a target (e.g. "get"), it matches that specific target.
                actual == useSiteTarget
            }
        }

    if (entry != null) {
        // Defensive trim: a generator data bug shipped at least one value with a trailing space
        // ("GetModifierMoveSpeedPostMultiplierBonus_Constant "); no legitimate native name has
        // surrounding whitespace, and an untrimmed value defeats the lowering's clean-identifier check.
        return stringArgument(entry, 0)?.trim()
    }
    return null
}

/**
 * For an `override` function that carries no own `@NativeName`, resolves the `@NativeName` of the method it
 * overrides by walking the enclosing class's supertypes on the classpath. Lets a custom subclass override an
 * engine hook (`override fun onSpellStart()`) and still emit the engine name (`OnSpellStart`) without
 * repeating the annotation — the property analog of [com.isycat.ktox.core.KtExpressionTranspiler]'s inherited
 * member handling. Returns `null` when this is not an override, has no enclosing class, or the overridden
 * method is not `@NativeName`-annotated.
 */
fun org.jetbrains.kotlin.psi.KtNamedFunction.resolveInheritedNativeName(
    resolveSource: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject?,
): String? {
    if (!hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) return null
    val fname = name ?: return null
    val owner = containingClassOrObject ?: return null
    val arity = valueParameters.size
    // A SOURCE supertype that ORIGINATES this member (declares it WITHOUT `override`) is what this
    // override actually overrides — it SHADOWS any same-named classpath engine hook, which must not
    // lend its @NativeName (#174: `MoxiePassive.onKill(BaseNPC)` overrides the project's own
    // PassiveBehavior.onKill, but the name matched ModifierLua's @NativeName("OnKill") hook and the
    // method emitted as `OnKill` — every lowercase call site silently hit the empty base). A source
    // declaration that is ITSELF an `override` is a relay and the walk continues past it.
    // Matched on (name, arity) like the classpath lookup below: an unrelated source overload of a
    // different arity is a different member and must not veto a genuine engine-hook rename.
    val originates =
        owner.originatesInSource(
            resolveSource,
            classpathDeclares = { cls -> cls.methods.any { it.name == fname } },
        ) { it is KtNamedFunction && it.name == fname && it.valueParameters.size == arity }
    if (originates) return null
    // Class.getMethods() includes inherited public methods, so an annotation on a grand-supertype is found
    // too. A method @NativeName never contains '(' (only property getters do), so no filtering needed.
    val classpath = owner.collectClasspathSupertypes(resolveSource)
    // Signature-aware first (an engine type can overload a hook name); by-name is the historic
    // fallback for the many cases where the Kotlin arity legitimately differs from the JVM one.
    return classpath.firstNotNullOfOrNull { cls ->
        cls.methods.firstOrNull { it.name == fname && it.parameterCount == arity }?.nativeName()
    } ?: classpath.firstNotNullOfOrNull { cls -> cls.methods.firstOrNull { it.name == fname }?.nativeName() }
}

/**
 * Whether the NEAREST supertype level of [this] that declares the member ORIGINATES it in SOURCE —
 * i.e. this project's own types own the member, so no same-named classpath engine hook may lend its
 * `@NativeName` to an override of it (#174).
 *
 * Walked in LEVEL ORDER, deliberately. A depth-first walk let the SUPERTYPE LIST ORDER decide the
 * verdict (`class X : Relay, OwnBehavior` answering differently from `class X : OwnBehavior,
 * Relay`), and it stepped over classpath supertypes entirely, so a NEARER engine hook lost to a
 * DEEPER source declaration.
 *
 * Per level, in order: a source declaration WITHOUT `override` originates the member — stop, the
 * rename is suppressed. Otherwise a classpath declaration means this level relays a real engine
 * member — stop, the rename applies. A source declaration WITH `override` is itself a relay, so the
 * walk continues to whatever it overrides.
 *
 * [sourceMatches] tests a source PSI declaration, [classpathDeclares] a loaded supertype. Never
 * consulted from a CALL-SITE path: renaming an inherited extern member at a call site is decided by
 * the receiver's type (see `KtoxResolution.resolveCallNativeName`), and conflating the two is what
 * this split exists to prevent.
 */
private fun org.jetbrains.kotlin.psi.KtClassOrObject.originatesInSource(
    resolveSource: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject?,
    classpathDeclares: (Class<*>) -> Boolean,
    sourceMatches: (org.jetbrains.kotlin.psi.KtDeclaration) -> Boolean,
): Boolean {
    val seen = mutableSetOf<String>()

    // What a source type DECLARES: its body PLUS primary-constructor `val`/`var` parameters — a
    // body-only scan cannot see `class Foo(override val bar: X)`.
    fun declaredMembers(
        cls: org.jetbrains.kotlin.psi.KtClassOrObject,
    ): List<org.jetbrains.kotlin.psi.KtDeclaration> =
        cls.body?.declarations.orEmpty() +
            cls.primaryConstructor?.valueParameters?.filter { it.hasValOrVar() }.orEmpty()

    /** One supertype level: the source types to keep walking, and whether a classpath type declares it. */
    fun supertypesOf(classes: List<org.jetbrains.kotlin.psi.KtClassOrObject>):
        Pair<List<org.jetbrains.kotlin.psi.KtClassOrObject>, Boolean> {
        val sources = mutableListOf<org.jetbrains.kotlin.psi.KtClassOrObject>()
        var declaredOnClasspath = false
        for (cls in classes) {
            for (entry in cls.superTypeListEntries) {
                val simple =
                    entry.typeReference
                        ?.typeElement
                        ?.text
                        ?.substringBefore('<')
                        ?.trim()
                        ?.trimEnd('?') ?: continue
                if (!seen.add(simple)) continue
                // A type that loads is classpath (its getMethods() already spans ITS whole chain);
                // one that does not is assumed source-defined, exactly as collectClasspathSupertypes
                // assumes.
                val loaded = forNameOrPropertyType(resolveFqn(simple, cls.containingKtFile) ?: simple)
                if (loaded != null) {
                    declaredOnClasspath = declaredOnClasspath || classpathDeclares(loaded)
                } else {
                    resolveSource(simple)?.let { sources += it }
                }
            }
        }
        return sources to declaredOnClasspath
    }

    var (level, classpathAtLevel) = supertypesOf(listOf(this))
    while (level.isNotEmpty() || classpathAtLevel) {
        val declarations = level.mapNotNull { declaredMembers(it).firstOrNull(sourceMatches) }
        if (declarations.any { !it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD) }) return true
        if (classpathAtLevel) return false
        val next = supertypesOf(level)
        level = next.first
        classpathAtLevel = next.second
    }
    return false
}

/**
 * Every SOURCE interface [this] implements, transitively — through implemented interfaces' own
 * interface supertypes AND through the SUPERCLASS chain — under their EMITTED names.
 *
 * Class tables carry a single-base link, so an interface contributes nothing to an instance's
 * runtime chain and `x is SomeInterface` was unconditionally FALSE for every marker interface
 * (#175 — Mold Breaker / Neutralizing Gas were structurally dead). Emitting this list onto the
 * class table gives the runtime is-check something to consult.
 *
 * The list must be the FULL closure, not one level's own share. `ktox_isinstance` can walk the
 * class chain when it has one — but on an ENGINE-created handle it does not: the class is
 * reachable only through `__index` DISPATCH, which resolves `__ktox_interfaces` to the NEAREST
 * table carrying that key and shadows every inherited list. So a subclass that added one
 * interface of its own silently DROPPED its base's: `class Overcoat : FlagAbsorbPassive(),
 * IgnoresWeatherChip` stopped absorbing powder the moment the second interface was added, and
 * nothing anywhere said so (#190).
 */
fun org.jetbrains.kotlin.psi.KtClassOrObject.implementedSourceInterfaceNames(
    resolveSourceSymbols: (String) -> List<KtNamedDeclaration>,
): List<String> {
    val names = LinkedHashSet<String>()
    val seen = mutableSetOf<String>()

    fun visit(cls: org.jetbrains.kotlin.psi.KtClassOrObject) {
        for (entry in cls.superTypeListEntries) {
            val simple =
                entry.typeReference
                    ?.typeElement
                    ?.text
                    ?.substringBefore('<')
                    ?.trim()
                    ?.trimEnd('?') ?: continue
            if (!seen.add(simple)) continue
            val resolved = resolveSourceSymbols(simple).filterIsInstance<KtClass>().firstOrNull() ?: continue
            if (!resolved.isInterface()) {
                // A source SUPERCLASS: contributes no name of its own (it is not an interface),
                // but everything IT implements is implemented here too.
                visit(resolved)
                continue
            }
            names.add(resolved.nativeName() ?: resolved.name ?: continue)
            visit(resolved)
        }
    }

    visit(this)
    return names.toList()
}

/**
 * Returns every classpath [Class] reachable from [this] class's supertype chain, following a SOURCE-defined
 * intermediate base through its PSI (via [resolveSource], which finds a class declaration by simple name across
 * the source set) so that `class X : MySourceBase` where `MySourceBase : ModifierLua` still reaches the
 * classpath `ModifierLua`. A classpath supertype is added directly (its `getMethods()`/`isAssignableFrom`
 * already cover its own ancestors, so it is not recursed into); a supertype that does not resolve on the
 * classpath is assumed source-defined and recursed through. Deduped by resolved name; cycle-safe.
 */
fun org.jetbrains.kotlin.psi.KtClassOrObject.collectClasspathSupertypes(
    resolveSource: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject?,
): List<Class<*>> {
    val result = mutableListOf<Class<*>>()
    val seen = mutableSetOf<String>()

    fun visit(cls: org.jetbrains.kotlin.psi.KtClassOrObject) {
        for (entry in cls.superTypeListEntries) {
            val name =
                entry.typeReference
                    ?.typeElement
                    ?.text
                    ?.substringBefore('<')
                    ?.trim()
                    ?.trimEnd('?') ?: continue
            val fqn = resolveFqn(name, cls.containingKtFile) ?: name
            if (!seen.add(fqn)) continue
            // forNameOrPropertyType (not forName) so a typealias supertype (a re-exported alias)
            // is expanded to its real class. A type that resolves to nothing is assumed source-defined.
            val c = forNameOrPropertyType(fqn)
            if (c != null) result.add(c) else resolveSource(name)?.let { visit(it) }
        }
    }
    visit(this)
    return result
}

/**
 * For an `override` property that carries no own `@get:`/`@set:NativeName`, resolves the `@NativeName` on the
 * overridden accessor by walking the enclosing class's supertypes on the classpath. Lets a custom subclass
 * override an engine getter/setter property (`override val isHidden get() = true`) and still emit the engine
 * accessor name (`IsHidden`) — the property analog of [resolveInheritedNativeName]. [useSiteTarget] is `"get"`
 * or `"set"`. Returns `null` unless this is an override whose overridden accessor is `@NativeName`-annotated
 * (a plain inherited field returns `null`, so it stays a normal field, not a getter/setter call).
 */
fun org.jetbrains.kotlin.psi.KtProperty.resolveInheritedAccessorNativeName(
    useSiteTarget: String,
    resolveSource: (String) -> org.jetbrains.kotlin.psi.KtClassOrObject?,
): String? {
    if (!hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) return null
    val pname = name ?: return null
    val cap = pname.replaceFirstChar { it.uppercaseChar() }
    val accessorNames =
        if (useSiteTarget == "set") {
            listOf("set$cap")
        } else {
            // Kotlin's JVM getter is `getX`, except a boolean `isX` property whose getter keeps the `isX` name.
            val isName =
                if (pname.startsWith("is") && pname.length > 2 && pname[2].isUpperCase()) pname else "is$cap"
            listOf("get$cap", isName)
        }
    val owner = containingClassOrObject ?: return null
    // Same shadowing rule as [resolveInheritedNativeName]: a source supertype that ORIGINATES this
    // property (declares it without `override`) is what this override overrides, so a same-named
    // classpath engine accessor must not lend its @NativeName (#174). Primary-constructor
    // properties count as declarations — `class Foo(override val bar: X)` originates `bar` too.
    val originates =
        owner.originatesInSource(
            resolveSource,
            classpathDeclares = { cls -> cls.methods.any { it.name in accessorNames } },
        ) { (it is KtProperty || it is KtParameter) && (it as KtNamedDeclaration).name == pname }
    if (originates) return null
    return owner.collectClasspathSupertypes(resolveSource).firstNotNullOfOrNull { cls ->
        accessorNames.firstNotNullOfOrNull { an -> cls.methods.firstOrNull { it.name == an }?.nativeName() }
    }
}

/**
 * Returns `true` when the definition of this `@NativeName`-annotated element should be
 * suppressed (i.e., not emitted by the transpiler).
 *
 * A definition is suppressed when `@NativeName` is present, `transpileBehavior` is `NONE`
 * (the default), AND the element does not provide its own implementation — the native
 * symbol is assumed to already exist in the target runtime environment.
 *
 * Returns `false` when:
 * - no `@NativeName` annotation is present, or
 * - `transpileBehavior` is explicitly set to `NORMAL` (definition should be emitted), or
 * - the element is a non-extension function/property with a REAL implementation (see
 *   [providesOwnImplementation]) — `@NativeName` on it means "define and reference under
 *   the native name"; suppressing it silently emitted EMPTY files with nil-global call
 *   sites (pocket2 KTOX-ISSUES #38).
 *
 * @param useSiteTarget `null` matches un-targeted or function-level; `"get"` /
 *   `"set"` matches property accessor targets.
 */
fun KtAnnotated.isDefinitionSuppressed(useSiteTarget: String? = null): Boolean {
    if (annotationEntries.none { entry ->
            val shortName = entry.shortName?.asString()
            if (shortName != NATIVE_NAME) return@none false
            val actual = entry.useSiteTarget?.getAnnotationUseSiteTarget()?.renderName
            if (useSiteTarget == null) actual == null else actual == useSiteTarget
        }
    ) {
        return false
    }
    // NORMAL = emit definition. NONE (explicit or default/missing) = suppress definition,
    // unless the element carries a real implementation of its own.
    if (hasExplicitNormalBehavior(useSiteTarget)) return false
    return !providesOwnImplementation()
}

/**
 * Whether a matching `@NativeName` on this element explicitly sets
 * `transpileBehavior = TranspileBehavior.NORMAL` — the user's explicit request to EMIT the
 * definition, which overrides every suppression rule (including the external-binding one).
 */
fun KtAnnotated.hasExplicitNormalBehavior(useSiteTarget: String? = null): Boolean {
    val entry =
        annotationEntries.firstOrNull { entry ->
            val shortName = entry.shortName?.asString()
            if (shortName != NATIVE_NAME) return@firstOrNull false
            val actual = entry.useSiteTarget?.getAnnotationUseSiteTarget()?.renderName
            if (useSiteTarget == null) actual == null else actual == useSiteTarget
        } ?: return false
    // Try named argument "transpileBehavior" first, then positional argument at index 1.
    val behaviorArg =
        entry.valueArguments.find { it.getArgumentName()?.asName?.asString() == "transpileBehavior" }
            ?: entry.valueArguments.getOrNull(1)?.takeIf { it.getArgumentName() == null }
    return behaviorArg?.getArgumentExpression()?.text?.substringAfterLast('.') == "NORMAL"
}

/**
 * Whether this element is a definition of its own rather than a binding to an existing native
 * symbol: a NON-EXTENSION function or property with a real body/initializer.
 *
 * EXTENSION callables are excluded on purpose: their `@NativeName` retargets call sites to a
 * native member of the receiver (e.g. dota-lib's `@NativeName("FindChild") operator fun
 * Panel?.get`), the Kotlin body being only the JVM-side mirror — the definition must stay
 * suppressed. `external` declarations and `externalSource()` bodies are bindings by definition.
 * Classes/objects keep the historic binding semantics.
 */
private fun KtAnnotated.providesOwnImplementation(): Boolean =
    when (this) {
        is org.jetbrains.kotlin.psi.KtNamedFunction ->
            receiverTypeReference == null &&
                hasBody() &&
                !hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) &&
                !bodyExpression.isExternalSourceCall()
        is org.jetbrains.kotlin.psi.KtProperty ->
            receiverTypeReference == null &&
                !hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) &&
                (
                    (initializer != null && !initializer.isExternalSourceCall()) ||
                        (getter?.bodyExpression != null && !getter?.bodyExpression.isExternalSourceCall())
                )
        else -> false
    }

/** Whether this expression is the `externalSource()` binding idiom. */
private fun org.jetbrains.kotlin.psi.KtExpression?.isExternalSourceCall(): Boolean =
    (this as? org.jetbrains.kotlin.psi.KtCallExpression)?.calleeExpression?.text == "externalSource"

/**
 * A function BOUND to an externally-provided implementation — `external fun` or an
 * `externalSource()` body — regardless of annotations. Such declarations must never emit a
 * definition: an unannotated `external fun rawget(...)` used to emit an EMPTY stub that
 * clobbered the Lua builtin for the whole VM (pocket2 KTOX-ISSUES #42).
 */
fun org.jetbrains.kotlin.psi.KtNamedFunction.isExternalBinding(): Boolean =
    hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) ||
        bodyExpression.isExternalSourceCall()

/**
 * A property BOUND to an externally-provided value — `external val` or an `externalSource()`
 * initializer/getter. Must never emit: a `@NativeName("Object") val JsObject = externalSource()`
 * in a transpiled panorama source emitted `const Object = externalSource();`, shadowing and
 * TDZ-poisoning the JS builtin for the whole layout context (pocket2 KTOX-ISSUES #27).
 */
fun org.jetbrains.kotlin.psi.KtProperty.isExternalBinding(): Boolean =
    hasModifier(org.jetbrains.kotlin.lexer.KtTokens.EXTERNAL_KEYWORD) ||
        initializer.isExternalSourceCall() ||
        getter?.bodyExpression.isExternalSourceCall()

/**
 * Another SOURCE class/object anywhere in the source set that would emit the same flat global
 * name as this one (pocket2 KTOX-ISSUES #12) — the second definition silently clobbers the
 * first at require time. Interfaces and enums don't emit globals; companions inline into
 * their owners; suppressed/binding declarations don't emit.
 */
fun org.jetbrains.kotlin.psi.KtClassOrObject.findEmittedClassNameCollision(
    emittedName: String,
    resolveAll: (String) -> List<org.jetbrains.kotlin.psi.KtNamedDeclaration>,
): org.jetbrains.kotlin.psi.KtClassOrObject? {
    val simpleName = name ?: return null
    // The element under transpile is a LOWERED COPY of the indexed tree — identity can't
    // detect "the same declaration". Same file + same offset does.
    val selfFile = containingKtFile.name
    val selfOffset = textOffset
    return resolveAll(simpleName)
        .filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>()
        .firstOrNull { other ->
            !(other.containingKtFile.name == selfFile && other.textOffset == selfOffset) &&
                // Interfaces don't emit globals; enums DO (they're global tables like classes).
                !(other is org.jetbrains.kotlin.psi.KtClass && other.isInterface()) &&
                !(other is org.jetbrains.kotlin.psi.KtObjectDeclaration && other.isCompanion()) &&
                other.replaceReferencesWithLiteral() == null &&
                !other.isDefinitionSuppressed() &&
                (other.nativeName() ?: other.name) == emittedName
        }
}

/**
 * The sibling declaration (same file top level / same class body) that would EMIT the same
 * name as this function's [emittedName] — a load-time silent overwrite in dynamic targets
 * (pocket2 KTOX-ISSUES #9). Null when this function is a LOCAL function (its own lexical
 * scope), or no emitting sibling shares the name.
 */
fun org.jetbrains.kotlin.psi.KtNamedFunction.findEmittedNameCollision(
    emittedName: String,
): org.jetbrains.kotlin.psi.KtNamedFunction? {
    val siblings =
        when (val container = parent) {
            is org.jetbrains.kotlin.psi.KtFile -> container.declarations
            is org.jetbrains.kotlin.psi.KtClassBody -> container.declarations
            else -> return null // Local function — its own lexical scope; no global slot.
        }
    return siblings
        .filterIsInstance<org.jetbrains.kotlin.psi.KtNamedFunction>()
        .firstOrNull { other ->
            other !== this &&
                other.hasBody() &&
                !other.isExternalBinding() &&
                other.replaceReferencesWithLiteral() == null &&
                !other.isDefinitionSuppressed() &&
                // Same RECEIVER scope: an extension `fun Foo.reset()` and a plain `fun reset()`
                // emit into different scopes.
                (other.receiverTypeReference?.text == receiverTypeReference?.text) &&
                emittedName in other.emittedNames()
        }
}

/**
 * Every name a sibling declaration takes in its scope: an extension's free face, else a
 * member's frontend emission and aliases ([KtNamedFunction.memberEmission]), else the
 * annotation chain's plain name.
 */
private fun org.jetbrains.kotlin.psi.KtNamedFunction.emittedNames(): List<String> {
    declaredExtensionFreeName()?.let { return listOf(it) }
    if (receiverTypeReference != null) {
        return listOf((declaredNativeName() ?: name).orEmpty() + declaredExtensionOverloadSuffix())
    }
    getUserData(KtoxLoweringPass.DECLARED_TOP_LEVEL_EMISSION)?.let { return listOf(it) }
    val emission = memberEmission() ?: return listOf((declaredNativeName() ?: name).orEmpty())
    return listOf(emission.name) + emission.aliases
}

/**
 * Read the `@NativeName` value from a reflected JVM element, returning `null`
 * when the annotation is absent.
 */
fun AnnotatedElement.nativeName(useSiteTarget: String? = null): String? {
    // We use reflection to find the NativeName annotation to avoid a compile-time
    // dependency on the annotations module here, and because we might be
    // dealing with a different version of it at runtime.
    val annotations = this.annotations
    for (ann in annotations) {
        val annClass = ann.annotationClass.java
        if (annClass.name == NATIVE_NAME_FQN) {
            return try {
                val valueMethod = annClass.getMethod("value")
                // Defensive trim — see the PSI variant above.
                (valueMethod.invoke(ann) as? String)?.trim()
            } catch (e: Exception) {
                null
            }
        }
    }
    return null
}

/**
 * Read the `@ReplaceReferencesWithLiteral` value from a reflected JVM element,
 * returning `null` when the annotation is absent.
 */
fun AnnotatedElement.replaceReferencesWithLiteralFromReflection(): String? {
    val annotations = this.annotations
    for (ann in annotations) {
        val annClass = ann.annotationClass.java
        if (annClass.name == REPLACE_REFERENCES_WITH_LITERAL_FQN) {
            return try {
                val valueMethod = annClass.getMethod("value")
                valueMethod.invoke(ann) as? String
            } catch (e: Exception) {
                null
            }
        }
    }
    return null
}

/**
 * Returns the `@ReplaceReferencesWithLiteral` value on the compiled getter or synthetic
 * annotations method of a Kotlin top-level property.
 *
 * Mirrors [resolveTopLevelPropertyNativeName] but reads `@ReplaceReferencesWithLiteral`
 * instead of `@NativeName`.  Results are cached in
 * [resolveTopLevelPropertyReplaceReferencesCache].
 *
 * Returns `null` when [fqn] is a class (not a top-level property), when no matching
 * getter is found, or when the getter has no `@ReplaceReferencesWithLiteral`.
 */
fun resolveTopLevelPropertyReplaceReferencesWithLiteral(fqn: String): String? {
    val cached = resolveTopLevelPropertyReplaceReferencesCache[loaderScopedKey(fqn)]
    if (cached != null) return cached.orElse(null)
    val result = resolveTopLevelPropertyReplaceReferencesWithLiteralUncached(fqn)
    resolveTopLevelPropertyReplaceReferencesCache[loaderScopedKey(fqn)] = Optional.ofNullable(result)
    return result
}

private fun resolveTopLevelPropertyReplaceReferencesWithLiteralUncached(fqn: String): String? {
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val shortName = fqn.substringAfterLast('.')
    val getterName = "get${shortName.replaceFirstChar { it.uppercaseChar() }}"
    val annotationsMethodName = "$getterName\$annotations"

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null

    // Enumerate all (non-inner, non-anonymous) class names in the package, whatever the
    // loader's shape (see scanClassesForPackage).
    val classesToCheck: List<String> = scanClassesForPackage(cl, pkg)

    for (className in classesToCheck) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue

        val realGetter =
            runCatching {
                candidate.methods.firstOrNull { m ->
                    m.name == getterName &&
                        java.lang.reflect.Modifier
                            .isStatic(m.modifiers) &&
                        m.parameterCount == 0
                }
            }.getOrNull()
        if (realGetter != null) {
            realGetter.replaceReferencesWithLiteralFromReflection()?.let { return it }

            val annotationsMethod =
                runCatching {
                    candidate.declaredMethods.firstOrNull { m ->
                        m.name == annotationsMethodName &&
                            java.lang.reflect.Modifier
                                .isStatic(m.modifiers)
                    }
                }.getOrNull()
            annotationsMethod?.replaceReferencesWithLiteralFromReflection()?.let { return it }
        }
    }
    return null
}

/**
 * Resolves `@ReplaceReferencesWithLiteral` for a top-level property identified only by its
 * short name, using the import directives of [file] to determine the FQN.
 *
 * Mirrors [resolveTopLevelPropertyNativeNameByShortName] but for
 * `@ReplaceReferencesWithLiteral`.
 *
 * Returns `null` when [transpilerClassLoader] is not set, when [name] has no resolvable
 * FQN, or when no `@ReplaceReferencesWithLiteral` is found.
 */
fun resolveTopLevelPropertyReplaceReferencesWithLiteralByShortName(
    name: String,
    file: KtFile,
): String? {
    if (transpilerClassLoader.get() == null) return null
    val fqn = resolveFqn(name, file) ?: return null
    return resolveTopLevelPropertyReplaceReferencesWithLiteral(fqn)
}

/**
 * Attempts to resolve the native name for a symbol from the classpath.
 * [className] is the FQN of the class, [memberName] is the name of the
 * function or property.
 */

/**
 * Orders [candidates] (methods sharing a name) best-match-first for a call with the given argument
 * types [argTypeFqns] (a `null` entry = an argument whose type couldn't be resolved → neutral). Used so
 * the transpiler picks the OVERLOAD matching the call site, then reads that overload's `@NativeName`.
 */
private fun orderOverloadsByArgMatch(
    candidates: List<java.lang.reflect.Method>,
    argTypeFqns: List<String?>,
): List<java.lang.reflect.Method> = candidates.sortedByDescending { overloadMatchScore(it, argTypeFqns) }

private fun overloadMatchScore(
    method: java.lang.reflect.Method,
    argTypeFqns: List<String?>,
): Int {
    val params = method.parameterTypes
    // Exact arity is strongly preferred; a known param/arg type mismatch all but disqualifies the overload.
    var score =
        if (params.size ==
            argTypeFqns.size
        ) {
            100
        } else {
            -50 * kotlin.math.abs(params.size - argTypeFqns.size)
        }
    for (i in 0 until minOf(params.size, argTypeFqns.size)) {
        val argFqn = argTypeFqns[i] ?: continue
        score += if (argMatchesParam(params[i], argFqn)) 10 else -1000
    }
    return score
}

/** True when an argument of Kotlin type [argFqn] is assignable to JVM parameter type [paramType]. */
private fun argMatchesParam(
    paramType: Class<*>,
    argFqn: String,
): Boolean {
    val argClass = kotlinFqnToClass(argFqn) ?: return false
    return boxedType(paramType).isAssignableFrom(argClass)
}

/** Maps a Kotlin (or already-JVM) type FQN to its boxed JVM [Class], or `null` if unresolvable. */
private fun kotlinFqnToClass(fqn: String): Class<*>? =
    when (val f = fqn.trimEnd('?')) {
        "kotlin.String", "java.lang.String" -> String::class.java
        "kotlin.Int", "java.lang.Integer" -> Integer::class.java
        "kotlin.Long", "java.lang.Long" -> java.lang.Long::class.java
        "kotlin.Short" -> java.lang.Short::class.java
        "kotlin.Byte" -> java.lang.Byte::class.java
        "kotlin.Double", "java.lang.Double" -> java.lang.Double::class.java
        "kotlin.Float", "java.lang.Float" -> java.lang.Float::class.java
        "kotlin.Boolean", "java.lang.Boolean" -> java.lang.Boolean::class.java
        "kotlin.Char" -> Character::class.java
        "kotlin.Any" -> Any::class.java
        "kotlin.reflect.KClass" -> kotlin.reflect.KClass::class.java
        else -> forName(f)
    }

/** Boxes a primitive [Class] so `isAssignableFrom` works against reference argument classes. */
private fun boxedType(c: Class<*>): Class<*> =
    when (c) {
        Integer.TYPE -> Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        Character.TYPE -> Character::class.java
        else -> c
    }

fun resolveNativeNameFromClasspath(
    className: String,
    memberName: String? = null,
    useSiteTarget: String? = null,
    argTypeFqns: List<String?>? = null,
): String? {
    // Overload selection depends on the call's argument types, so it can't share the by-name cache.
    // It is also comparatively rare (only when >1 method shares the name), so computing it uncached is fine.
    if (argTypeFqns != null) {
        return resolveNativeNameFromClasspathUncached(className, memberName, useSiteTarget, argTypeFqns)
    }
    val key = loaderScopedKey("$className|$memberName|$useSiteTarget")
    val cached = resolveNativeNameFromClasspathCache[key]
    if (cached != null) return cached.orElse(null)
    val result =
        KtoxTiming.count("resolveNativeNameFromClasspath(miss)") {
            resolveNativeNameFromClasspathUncached(className, memberName, useSiteTarget)
        }
    resolveNativeNameFromClasspathCache[key] = Optional.ofNullable(result)
    return result
}

private fun resolveNativeNameFromClasspathUncached(
    className: String,
    memberName: String? = null,
    useSiteTarget: String? = null,
    argTypeFqns: List<String?>? = null,
): String? {
    // forNameOrPropertyType handles both direct classes AND top-level properties
    // (e.g. `val HeroList: CScriptHeroList` compiled to ApiKt.getHeroList()).
    val clazz =
        try {
            forNameOrPropertyType(className)
        } catch (_: Throwable) {
            null
        } ?: return null
    return try {
        if (memberName == null) {
            return clazz.nativeName(useSiteTarget)
        }

        // Try as a method — also handles Kotlin value class parameter name mangling,
        // where methods with value class parameters get a "-HASH" suffix
        // (e.g. `fun foo(p: PlayerID)` → `foo-A9Ka7jM`).
        //
        // Skip when resolving a property WRITE: an `isFoo` property's getter is named `isFoo`
        // (== memberName), and reflection's nativeName ignores the use-site target, so the getter would
        // wrongly answer the write with its own @NativeName. The setter block below resolves writes.
        if (useSiteTarget != "set") {
            val named =
                clazz.methods.filter { it.name == memberName || it.name.startsWith("$memberName-") }
            // Overload selection: when several methods share the name, pick the one whose parameter types
            // match the call's argument types ([argTypeFqns]); otherwise fall back to declaration order
            // (the historic single-overload behaviour). Then read the chosen overload's @NativeName.
            val ordered =
                if (argTypeFqns != null && named.size > 1) {
                    orderOverloadsByArgMatch(named, argTypeFqns)
                } else {
                    named
                }
            for (method in ordered) {
                method.nativeName(useSiteTarget)?.let { return it }
            }
        }

        // Try as a property (getter/setter). Each name is matched both exactly AND with a trailing
        // "-HASH": a getter returning — or a setter taking — a Kotlin value class is name-mangled
        // (e.g. `val entityIndex: EntityIndex` → `getEntityIndex-A9Ka7jM()`), so an exact match alone
        // misses it and the property falls back to a bare (undefined) field access.
        // A REAL property accessor has a fixed arity: a getter takes NO parameters (`getX()`), a
        // setter takes EXACTLY ONE (`setX(v)`). A same-stemmed method with a different arity is a
        // plain method, NOT this property's accessor, and must never lend its @NativeName to a
        // property read/write — e.g. `Panel.getPosition(Boolean)` is an ordinary method, so
        // `style.position = x` must stay a field write, not borrow its @NativeName("GetPosition").
        if (useSiteTarget == "get") {
            val getterName = "get" + memberName.replaceFirstChar { it.uppercase() }
            clazz.methods
                .find { (it.name == getterName || it.name.startsWith("$getterName-")) && it.parameterCount == 0 }
                ?.nativeName(useSiteTarget)
                ?.let { return it }
            // Kotlin Boolean properties use `isXxx()` not `getXxx()` as the JVM getter name.
            // Also handles properties whose name already starts with "is" (e.g. `isAlive` → `isAlive()`).
            val isGetterName =
                if (memberName.startsWith("is") &&
                    memberName.length > 2 &&
                    memberName[2].isUpperCase()
                ) {
                    memberName
                } else {
                    "is" + memberName.replaceFirstChar { it.uppercase() }
                }
            clazz.methods
                .find { (it.name == isGetterName || it.name.startsWith("$isGetterName-")) && it.parameterCount == 0 }
                ?.nativeName(useSiteTarget)
                ?.let { return it }
        } else if (useSiteTarget == "set") {
            val setterNames = mutableListOf("set" + memberName.replaceFirstChar { it.uppercase() })
            // A Kotlin `var isFoo: Boolean` compiles its setter as `setFoo` — the `is` prefix is
            // dropped (only the getter keeps it). Without this, `isHeroRespawnEnabled = x` failed to
            // find `setHeroRespawnEnabled` and fell back to the getter name.
            if (memberName.startsWith("is") && memberName.length > 2 && memberName[2].isUpperCase()) {
                setterNames.add("set" + memberName.substring(2))
            }
            for (setterName in setterNames) {
                clazz.methods
                    .find { (it.name == setterName || it.name.startsWith("$setterName-")) && it.parameterCount == 1 }
                    ?.nativeName(useSiteTarget)
                    ?.let { return it }
            }
        }

        // Fallback: check the field if it's a property
        try {
            val field = clazz.getDeclaredField(memberName)
            field.nativeName(useSiteTarget)?.let { return it }
        } catch (_: NoSuchFieldException) {
            // ignore
        }

        // Kotlin stores a property-targeted annotation written with NO use-site (the common
        // `@NativeName("OrderType") var orderType` on an interface) on a synthetic
        // `<getter>$annotations()` method — not on the getter/setter/field — so it is invisible to the
        // checks above. Read it from that carrier so interface `var`s resolve from the classpath.
        val cap = memberName.replaceFirstChar { it.uppercase() }
        for (carrier in listOf("get$cap\$annotations", "is$cap\$annotations", "$memberName\$annotations")) {
            clazz.methods
                .find { it.name == carrier }
                ?.nativeName()
                ?.let { return it }
        }

        // Abstract interface properties keep their property-level @NativeName ONLY in Kotlin
        // @Metadata — no `$annotations` carrier method is generated and it is not placed on the
        // getter, so every reflection path above misses it (e.g. `PrepareUnitOrdersArgument.orderType`
        // → "OrderType"). kotlin-reflect reconstructs annotations from @Metadata, so read it from there.
        runCatching {
            clazz.kotlin.members
                .firstOrNull { it.name == memberName }
                ?.annotations
                ?.firstOrNull { it.annotationClass.qualifiedName == NATIVE_NAME_FQN }
                ?.let { ann ->
                    ann.annotationClass.java
                        .getMethod("value")
                        .invoke(ann) as? String
                }
        }.getOrNull()?.let { return it }

        null
    } catch (_: Throwable) {
        null
    }
}

/**
 * When [className] resolves to an enum on the classpath and [entryName] is one of its
 * constants, returns the bare target symbol the entry maps to:
 *
 * - the entry's own `@NativeName` if present (e.g. `Team.BAD` → `TEAM_BAD_GUYS`); else
 * - the entry's name when the **enum type itself** carries a `@NativeName` — a native/external
 *   enum whose constants are bare target globals even when the constant name already matches the
 *   global (e.g. `ParticleAttachment.PATTACH_ABSORIGIN_FOLLOW` → `PATTACH_ABSORIGIN_FOLLOW`).
 *
 * Returns `null` for non-enums, non-constant members, or an enum that is **not** itself
 * `@NativeName`-annotated (i.e. a ktox-transpiled enum rendered as a table — its entries are
 * accessed as table fields, not bare globals).
 *
 * The type is always known at compile time; this resolves it from the compiled enum on the
 * classpath, which is how every bound enum reaches a consuming project (Maven Central).
 */
fun resolveEnumEntryNativeName(
    className: String,
    entryName: String,
): String? {
    val clazz = forNameOrPropertyType(className) ?: return null
    if (!clazz.isEnum) return null
    return try {
        val field = clazz.getDeclaredField(entryName)
        if (!field.isEnumConstant) return null
        // The native-constant path applies ONLY to @NativeName-annotated enum TYPES
        // (engine enums exposed as target globals/objects). A ktox-transpiled enum
        // renders as a TABLE keyed by SOURCE entry names — an entry-level @NativeName
        // there is the entry's WIRE VALUE, not a global (#109: `EventLogEventType
        // .BREAK_STREAK` emitted a bare `breakStreak` identifier in BOTH targets —
        // an undefined js ReferenceError, a silent nil on the lua wire).
        if (clazz.nativeName(null) == null) return null
        field.nativeName(null) ?: entryName
    } catch (_: Throwable) {
        null
    }
}

/**
 * The name the TARGET reads entry [entryName] of classpath enum [fqn] as: the entry's own `@NativeName`, else the
 * entry's name when the enum TYPE carries one (an engine enum whose entry names already are its globals). Null when
 * neither does — a ktox-transpiled enum, whose entries are its own table's keys.
 *
 * Unlike [resolveEnumEntryNativeName], an entry-level `@NativeName` answers here even when the type carries none: that
 * pair is what a `.value`-style enum declares, and a lowering that builds a reference to the entry needs the name the
 * emitters would use for it either way.
 */
fun nativeEnumEntryNativeName(
    fqn: String,
    entryName: String,
): String? =
    runCatching {
        val clazz = forNameOrPropertyType(fqn) ?: return null
        if (!clazz.isEnum) return null
        val field = clazz.getDeclaredField(entryName)
        if (!field.isEnumConstant) return null
        field.nativeName(null) ?: entryName.takeIf { clazz.nativeName(null) != null }
    }.getOrNull()

/**
 * Returns the `@NativeName` of the enum **type** [className] (e.g. `UIElement` →
 * `UIElement_t`), or `null` if it is not a `@NativeName`-annotated enum.
 *
 * Lua renders native enum constants as bare globals (`UI_TOP`), but embedded JS
 * accesses them as members of the engine-provided enum object
 * (`UIElement_t.UI_TOP`); the JS transpiler combines this with
 * [resolveEnumEntryNativeName] to build that qualified reference.
 */
fun resolveEnumClassNativeName(className: String): String? {
    val clazz = forNameOrPropertyType(className) ?: return null
    if (!clazz.isEnum) return null
    return clazz.nativeName(null)
}

/**
 * Looks for a `@NativeName` annotation on a static method named [methodName] in the
 * compiled Kotlin `*Kt` class [ktClassName], where the first parameter's simple name
 * matches [receiverSimpleName].
 *
 * This is used to resolve `@NativeName` on extension functions defined in a JAR library
 * (e.g. `@NativeName("FindChild") operator fun Panel?.get(id: String)` compiled to a
 * static method in a file-facade class) when the receiver type belongs to a different
 * package than the extension itself.
 *
 * Returns `null` when no matching annotated method is found.
 */
private fun resolveExtensionNativeNameInKtClass(
    ktClassName: String,
    methodName: String,
    receiverSimpleName: String,
    useSiteTarget: String?,
): String? {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    val clazz = runCatching { Class.forName(ktClassName, false, cl) }.getOrNull() ?: return null
    // A facade whose signatures name a class the classpath lacks (a jar's compileOnly dependency)
    // cannot list its methods at all: it declares nothing this lookup can use.
    val methods = runCatching { clazz.declaredMethods }.getOrNull() ?: return null
    for (method in methods) {
        if (method.name != methodName && !method.name.startsWith("$methodName-")) continue
        if (!java.lang.reflect.Modifier
                .isStatic(method.modifiers)
        ) {
            continue
        }
        val params = method.parameterTypes
        if (params.isEmpty()) continue
        // Nullable receiver types share the same JVM erasure as the non-nullable type.
        if (params[0].simpleName != receiverSimpleName) continue
        method.nativeName(useSiteTarget)?.let { return it }
    }
    return null
}

/**
 * Looks up the `@NativeName` for a class or interface that is referred to by its
 * simple name in [file], resolving the FQN via the file's import directives and
 * then querying the classpath.
 *
 * This is the language-agnostic core mechanism for renaming class-type references
 * (e.g. parameter types, return types) when the class is a compiled dependency
 * carrying a class-level `@NativeName`.  Language-specific transpilers call this
 * after their PSI-based lookup has returned `null`.
 *
 * Returns `null` when:
 * - [simpleName] is not found in the file's imports and cannot be inferred from the
 *   file's own package.
 * - The resolved class is not on the classpath.
 * - The class has no `@NativeName` annotation.
 */
fun resolveImportedClassNativeName(
    simpleName: String,
    file: KtFile,
): String? {
    val fqn =
        file.writtenImportDirectives()
            .find { it.importedFqName?.shortName()?.asString() == simpleName }
            ?.importedFqName
            ?.asString()
            ?: run {
                val pkg = file.packageFqName.asString()
                if (pkg.isNotEmpty()) "$pkg.$simpleName" else null
            }
            ?: return null
    return resolveNativeNameFromClasspath(fqn, null, null)
}

/**
 * Looks up the `@NativeName` on the **getter** (or synthetic `$annotations` method)
 * of a Kotlin top-level `val`/`var` property that is imported by short [name] in
 * [file].
 *
 * This is the core mechanism for renaming receiver symbols like
 * `@NativeName("CEngineUIManager") val CustomUI: CustomUIManager` — where the
 * annotation lives on the property itself rather than on the class/interface.
 *
 * Returns `null` when [transpilerClassLoader] is not set (classpath not available),
 * when [name] has no explicit import, or when no `@NativeName` is found.
 */
fun resolveTopLevelPropertyNativeNameByShortName(
    name: String,
    file: KtFile,
): String? {
    if (transpilerClassLoader.get() == null) return null
    val fqn = resolveFqn(name, file) ?: return null
    return resolveTopLevelPropertyNativeName(fqn)
}

/**
 * Returns `true` when [callee] resolves on the CLASSPATH to a transparent wrapper whose 1-arg
 * "constructor" call `Foo(arg)` must be replaced by the bare argument: a **Kotlin value/inline
 * class** (static `constructor-impl` in its bytecode), or a **typealias** — positively identified
 * via Kotlin `@Metadata` (see [expandTypeAlias]) — whose target is itself a value class or a
 * SAM-constructible interface.
 *
 * Strictly positive evidence only: a name whose class simply FAILS TO LOAD is `false`. Project
 * classes are usually not loadable by the transpiler's classloader, and the old
 * imported-and-unloadable ⟹ "typealias" inference silently unwrapped their real constructor
 * calls. Source-defined wrappers are decided FIRST by [KtoxResolution.transparentWrapperVerdict].
 */
fun isValueClassOrTypealias(
    callee: String,
    file: KtFile,
): Boolean {
    if (transpilerClassLoader.get() == null) return false
    val fqn = resolveFqn(callee, file) ?: return false
    // Cache keyed by fqn: the class structure is determined by the classpath, which
    // doesn't change during a dev session.
    isValueClassByFqnCache[loaderScopedKey(fqn)]?.let { return it }
    val result =
        try {
            val cls = forName(fqn)
            if (cls != null) {
                cls.hasValueClassConstructorImpl()
            } else {
                val aliasTarget = expandTypeAlias(fqn)
                if (aliasTarget == null) {
                    false
                } else {
                    // A metadata-confirmed typealias. Its target decides: value class or SAM-usable
                    // interface → transparent; a real class → a REAL constructor call, no unwrap.
                    // An unloadable target (primitive/function type) can only have compiled as a
                    // call-through, so it is transparent too.
                    val targetCls = forName(aliasTarget)
                    targetCls == null || targetCls.isInterface || targetCls.hasValueClassConstructorImpl()
                }
            }
        } catch (_: Throwable) {
            false
        }
    isValueClassByFqnCache[loaderScopedKey(fqn)] = result
    return result
}

private fun Class<*>.hasValueClassConstructorImpl(): Boolean =
    methods.any { m ->
        m.name == "constructor-impl" && java.lang.reflect.Modifier.isStatic(m.modifiers)
    }

/** Cache for [valueClassUnderlyingProperty], keyed by FQN. */
private val valueClassUnderlyingPropertyCache: ConcurrentHashMap<String, Optional<String>> =
    KtoxRunState.classpathMemo()

/**
 * If [fqn] is a compiled Kotlin `@JvmInline value class`, returns the name of its single underlying
 * property — the constructor's sole parameter / backing field (e.g. `EntityIndex` → `"value"`).
 * Returns `null` for anything that is not such a value class.
 *
 * ktox erases a value class to its underlying value, so reading that one property off a value-class
 * receiver is the identity (`entityIndex.value` *is* `entityIndex`); language modules use this to
 * drop the property access instead of emitting `.value`, which would be undefined at runtime.
 */
fun valueClassUnderlyingProperty(fqn: String): String? {
    valueClassUnderlyingPropertyCache[loaderScopedKey(fqn)]?.let { return it.orElse(null) }
    val result =
        try {
            val cls = forName(fqn)
            // A @JvmInline value class compiles with a static `constructor-impl`; its sole instance
            // field is the underlying value (computed properties add getters, not instance fields).
            if (cls != null &&
                cls.methods.any { m ->
                    m.name == "constructor-impl" &&
                        java.lang.reflect.Modifier
                            .isStatic(m.modifiers)
                }
            ) {
                cls.declaredFields
                    .firstOrNull { f ->
                        !java.lang.reflect.Modifier
                            .isStatic(f.modifiers)
                    }?.name
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    valueClassUnderlyingPropertyCache[loaderScopedKey(fqn)] = Optional.ofNullable(result)
    return result
}

/**
 * True if [fqn] is an enum whose constants are bare-global `@NativeName`s (e.g. `Behavior` —
 * `NO_TARGET` → the global `BEHAVIOR_NO_TARGET`, which already IS its numeric value). For such
 * enums, reading the synthetic `value` property off a constant is the identity (the constant *is* the
 * value); a language module drops the `.value` access rather than emitting a non-existent `GetValue`.
 */
/**
 * The numeric `value` of enum entry [entryName] on classpath enum [fqn], as a literal string —
 * null when the class, entry, or a numeric `value` property cannot be resolved. This is the
 * ground truth a `.value` read means; emitting it never depends on a VM global existing.
 */
fun enumEntryNumericValue(
    fqn: String,
    entryName: String,
): String? =
    runCatching {
        val clazz = forNameOrPropertyType(fqn) ?: return null
        if (!clazz.isEnum) return null
        val entry = clazz.enumConstants?.firstOrNull { (it as Enum<*>).name == entryName } ?: return null
        val raw = clazz.getMethod("getValue").invoke(entry)
        when (raw) {
            is Int, is Long, is Short, is Byte -> raw.toString()
            else -> null
        }
    }.getOrNull()

/**
 * The `@ReplaceReferencesWithLiteral` value on enum entry [entryName] of classpath enum [fqn] —
 * an enum whose native-name globals a VM does not define declares its entries this way, and
 * every reference (bare or `.value`) then emits the literal instead of a global.
 */
fun enumEntryReplacementLiteral(
    fqn: String,
    entryName: String,
): String? =
    runCatching {
        val clazz = forNameOrPropertyType(fqn) ?: return null
        if (!clazz.isEnum) return null
        clazz.getDeclaredField(entryName).replaceReferencesWithLiteralFromReflection()
    }.getOrNull()

/**
 * Whether the HOST declares the classpath type [fqn] — a `@NativeName` type whose definition ktox does not emit (the
 * default [com.isycat.ktox.annotations.TranspileBehavior]): the engine's own enum, panel or class.
 *
 * Nothing ktox writes declares such a type, so nothing it writes can load one either: a `require` of it names a module
 * no VM has, and an `#include` of it names a header no build produces.
 */
fun isHostDeclaredType(fqn: String): Boolean {
    val clazz = forNameOrPropertyType(fqn.removeSuffix("?")) ?: return false
    return clazz.nativeName(null) != null
}

/**
 * Whether the HOST declares the enum [fqn] — a class-level `@NativeName`, as every engine enum has. Only such an
 * enum's ENTRIES are the host's own names (a global, or a member of the host's enum object).
 *
 * A PROGRAM's enum may rename its entries too, but there the `@NativeName` is the VALUE each entry holds, not the
 * name anything reaches it by: ktox emits that enum as a table whose members are the Kotlin entry names. Reading the
 * rename as a member name is only right for the host's, and it made the same Kotlin emit two different things
 * depending on whether the enum arrived as SOURCE or in a JAR.
 */
fun isHostDeclaredEnum(fqn: String): Boolean = resolveEnumClassNativeName(fqn) != null

/** The Kotlin names of [fqn]'s enum entries, or empty when it is not an enum on the classpath. */
fun enumEntryNames(fqn: String): Set<String> =
    runCatching {
        val clazz = forNameOrPropertyType(fqn) ?: return emptySet()
        if (!clazz.isEnum) return emptySet()
        clazz.enumConstants.orEmpty().map { (it as Enum<*>).name }.toSet()
    }.getOrDefault(emptySet())

fun isBareGlobalEnum(fqn: String): Boolean {
    val clazz = forNameOrPropertyType(fqn) ?: return false
    if (!clazz.isEnum) return false
    if (clazz.nativeName(null) != null) return true
    return runCatching {
        clazz.enumConstants?.any { c ->
            clazz.getField((c as Enum<*>).name).nativeName(null) != null
        }
    }.getOrNull() ?: false
}

/**
 * For a compiled property with a resolved `@NativeName`, reports whether it is a METHOD ACCESSOR
 * (`@get:`/`@set:NativeName` on the getter/setter — accessed via a call, e.g. `obj.GetX()` / `obj.SetX(v)`)
 * versus a bare property-level `@NativeName` (a plain rename: the annotation lives only on the synthetic
 * `…$annotations` carrier, so the property is read/assigned as a field — `obj.x` / `obj.x = v`).
 *
 * Distinguished by whether the actual getter/setter JVM method carries the annotation: `@get:`/`@set:`
 * put it on the method; a bare `@NativeName` does not (it goes on the carrier). Used so an assignment to a
 * bare-`@NativeName` classpath property emits a field assignment instead of a (wrong) setter call.
 *
 * Conservatively returns `true` (the existing call form) when [className] is unknown or unresolvable.
 */
fun classpathPropertyHasAccessorNativeName(
    className: String?,
    memberName: String,
    target: String,
): Boolean {
    if (className == null) return true
    val clazz =
        try {
            forNameOrPropertyType(className)
        } catch (_: Throwable) {
            null
        } ?: return true
    val cap = memberName.replaceFirstChar { it.uppercase() }
    val isPrefixed = memberName.startsWith("is") && memberName.length > 2 && memberName[2].isUpperCase()
    val accessorNames =
        if (target == "set") {
            buildList {
                add("set$cap")
                if (isPrefixed) add("set" + memberName.substring(2))
            }
        } else {
            buildList {
                add("get$cap")
                add(if (isPrefixed) memberName else "is$cap")
            }
        }
    return try {
        clazz.methods.any { m ->
            // The `-HASH` prefix match covers value-class mangling, but a VALUE-CLASS-typed
            // bare rename's synthetic carrier is ALSO named `get<Name>-HASH$annotations` —
            // and the carrier holding @NativeName is exactly the bare-rename (FIELD) marker,
            // never an accessor (#94).
            !m.name.contains("\$annotations") &&
                accessorNames.any { m.name == it || m.name.startsWith("$it-") } &&
                m.nativeName() != null
        }
    } catch (_: Throwable) {
        true
    }
}

/**
 * Resolves the canonical class name of the return type for method [methodName] on
 * the compiled class [className] via classpath reflection.
 *
 * Returns the fully-qualified canonical name (e.g. `"com.example.Foo"`) so that
 * callers can perform further classpath lookups on the returned type without needing
 * an additional import-resolution pass.
 *
 * Returns `null` when the class or method cannot be found, or when the return
 * type is `void` or `Object` (too generic to be useful for type inference).
 */

/**
 * Resolves the type of a (usually static) FIELD [fieldName] on [className] from the classpath — e.g. a
 * Kotlin `const val` in an `object`, which compiles to a `public static final` field with NO getter, so
 * [resolveMethodReturnTypeFromClasspath] (getter/method-only) can't see it. Returns the field type's
 * canonical name (a JVM primitive like `int` for a `const val Int`), or null.
 */
fun resolveFieldTypeFromClasspath(
    className: String,
    fieldName: String,
): String? {
    val clazz = forNameOrPropertyType(className) ?: return null
    // Kotlin metadata first: JVM field signatures ERASE value classes (a `val id: EntityIndex`
    // field reports `int`), which mis-typed every value-class member and left `.value` reads
    // dangling in the output (pocket2 KTOX-ISSUES #44).
    resolvePropertyTypeFromClasspath(className, fieldName)?.let { return it }
    return runCatching {
        clazz.fields
            .firstOrNull { it.name == fieldName }
            ?.type
            ?.let { it.canonicalName ?: it.name }
    }.getOrNull()
}

/** Cache for [resolvePropertyTypeFromClasspath], keyed by "class|property". */
private val resolvePropertyTypeCache: ConcurrentHashMap<String, Optional<String>> = KtoxRunState.classpathMemo()

/**
 * The declared Kotlin type FQN of property [propName] on the compiled class [className], from
 * kotlin-reflect metadata. This is the ONLY faithful source for value-class-typed properties:
 * the JVM signature erases them (the backing field reports `int`, the getter compiles under a
 * MANGLED name `getX-hash` returning the primitive), so Java reflection — fields or getter
 * lookup alike — mis-types every such member and `.value` reads survive as dangling member
 * accesses (pocket2 KTOX-ISSUES #44).
 */
fun resolvePropertyTypeFromClasspath(
    className: String,
    propName: String,
): String? {
    val key = loaderScopedKey("$className|$propName")
    resolvePropertyTypeCache[key]?.let { return it.orElse(null) }
    val result =
        runCatching {
            forNameOrPropertyType(className)
                ?.kotlin
                ?.memberProperties
                ?.firstOrNull { it.name == propName }
                ?.returnType
                ?.classifier as? KClass<*>
        }.getOrNull()?.qualifiedName
    resolvePropertyTypeCache[key] = Optional.ofNullable(result)
    return result
}

fun resolveMethodReturnTypeFromClasspath(
    className: String,
    methodName: String,
): String? {
    val key = loaderScopedKey("$className|$methodName")
    val cached = resolveMethodReturnTypeCache[key]
    if (cached != null) return cached.orElse(null)
    val result = resolveMethodReturnTypeFromClasspathUncached(className, methodName)
    resolveMethodReturnTypeCache[key] = Optional.ofNullable(result)
    return result
}

private fun resolveMethodReturnTypeFromClasspathUncached(
    className: String,
    methodName: String,
): String? {
    // forNameOrPropertyType handles both direct classes AND top-level properties.
    val clazz = forNameOrPropertyType(className) ?: return null
    return try {
        // Prefer Kotlin reflection: a value-class return type (e.g. EntityIndex) is erased to its
        // underlying primitive in the JVM method signature, so `method.returnType` would report `int`.
        // Kotlin reflection preserves it, so a local inferred from such a call — e.g.
        // `val hero = Players.getLocalPlayerPortraitUnit()` — is correctly typed EntityIndex (which is
        // what lets `hero.value` lower to identity). Falls through to JVM reflection on any failure.
        runCatching {
            clazz.kotlin
                .functions
                .firstOrNull { it.name == methodName }
                ?.returnType
                ?.classifier as? kotlin.reflect.KClass<*>
        }.getOrNull()?.qualifiedName?.let { kotlinReturn ->
            if (kotlinReturn != "kotlin.Unit" && kotlinReturn != "kotlin.Any") return kotlinReturn
        }

        // Match exact name OR the value-class-mangled name (e.g. `getPlayer-A9Ka7jM`).
        val method =
            clazz.methods.firstOrNull { it.name == methodName || it.name.startsWith("$methodName-") }
                ?: return null
        val returnType = method.returnType
        if (returnType == Void.TYPE || returnType == Any::class.java) return null
        // Return the canonical name (e.g. "com.example.Foo") so that subsequent
        // classpath lookups on the inferred type work even when the type is not
        // explicitly imported in the calling source file.
        returnType.canonicalName ?: returnType.name
    } catch (e: Exception) {
        null
    }
}

/**
 * Scans all classes in [packageName] for a **static** method named [methodName] whose
 * first parameter is assignable from [receiverFqn].  Returns the canonical return-type
 * name of the first matching method, or `null` if none is found.
 *
 * Used to resolve the element type of a Kotlin extension operator like
 * `operator fun DollarStatic?.get(id: String): Panel?` which is compiled as a static
 * method in a file-level facade class rather than on the receiver class
 * itself.  Classic classpath reflection on the receiver class misses such extensions;
 * this scan finds them by checking every class in the package where the extension is
 * declared (known from the import directive in the source file).
 */
fun resolveExtensionMethodReturnTypeFromPackage(
    packageName: String,
    methodName: String,
    receiverFqn: String,
): String? {
    val cl = transpilerClassLoader.get() ?: return null
    val receiverClass = forName(receiverFqn) ?: return null
    for (className in scanClassesForPackage(cl, packageName)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
        val method =
            candidate.methods.firstOrNull { m ->
                m.name == methodName &&
                    java.lang.reflect.Modifier
                        .isStatic(m.modifiers) &&
                    m.parameterCount >= 1 &&
                    m.parameterTypes[0].isAssignableFrom(receiverClass)
            } ?: continue
        val returnType = method.returnType
        if (returnType == Void.TYPE || returnType == Any::class.java) continue
        return returnType.canonicalName ?: returnType.name
    }
    return null
}

/**
 * True when [packageName] contains a **static** method named [methodName] whose first parameter's
 * type has simple name [receiverSimpleName].
 *
 * This is the receiver-FQN-free counterpart to [resolveExtensionMethodReturnTypeFromPackage]: it
 * exists because an array-access receiver type is frequently only known by its simple name (e.g.
 * `DollarStatic`, resolved from an imported top-level property whose own type class is never
 * imported into the calling file), so `forName` on a reconstructed FQN would fail. Matching on the
 * first parameter's simple name sidesteps that — enough to decide *that* a user `operator get` /
 * `invoke` extension exists for the receiver.
 */
fun hasStaticExtensionMethodInPackage(
    packageName: String,
    methodName: String,
    receiverSimpleName: String,
): Boolean {
    // Mirror the classloader resolution of the @NativeName extension fallback in [resolveNativeName]:
    // during a Gradle worker transpile `transpilerClassLoader` is sometimes unset, in which case the
    // worker's context classloader (also a URLClassLoader) carries the dependency jars.
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    val receiver = receiverSimpleName.trimEnd('?').substringAfterLast('.')
    for (className in scanClassesForPackage(cl, packageName)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
        val found =
            candidate.methods.any { m ->
                m.name == methodName &&
                    java.lang.reflect.Modifier
                        .isStatic(m.modifiers) &&
                    m.parameterCount >= 1 &&
                    m.parameterTypes[0].simpleName == receiver
            }
        if (found) return true
    }
    return false
}

/**
 * Resolves the canonical FQN of the return type of a bare (receiver-less) function call
 * `functionName(...)` — a Kotlin top-level function, which the compiler emits as a `static` method on a
 * `<File>Kt` facade class. The function's package is taken from an explicit import of it, else the
 * calling file's own package, else any star-imported package, else the default (root) package; each
 * candidate package's classpath classes are scanned for the static method, and its return type is read
 * via [resolveMethodReturnTypeFromClasspath] (so a value-class return type is preserved).
 *
 * This is the receiver-less counterpart to the qualified-call return-type resolution in
 * `getReceiverFqn` / [inferTypeFromDotQualifiedInitializer]. It is what lets `@NativeName` members
 * resolve on a function-call *result* — both `foo().member` and `val x = foo(); x.member` — instead of
 * silently degrading to a bare (often wrong / no-op) field or name access.
 */
/**
 * The candidate packages a bare top-level symbol [name] can resolve from in [file]: its explicit
 * import's package, the file's own package, star-import packages, and the root package.
 */
private fun candidatePackagesFor(
    file: org.jetbrains.kotlin.psi.KtFile,
    name: String,
): List<String> =
    buildList {
        file.writtenImportDirectives()
            .mapNotNull { it.importedFqName?.asString() }
            .firstOrNull { it.substringAfterLast('.') == name }
            ?.substringBeforeLast('.', "")
            ?.takeIf { it.isNotEmpty() }
            ?.let { add(it) }
        file.packageFqName
            .asString()
            .takeIf { it.isNotEmpty() }
            ?.let { add(it) }
        file.writtenImportDirectives()
            .filter { it.isAllUnder }
            .mapNotNull { it.importedFqName?.asString() }
            .forEach { add(it) }
        add("")
    }.distinct()

/** Cache for [resolveTopLevelMethodsFromClasspath], keyed by packages#name. Empty = negative. */
private val topLevelMethodsCache: ConcurrentHashMap<String, List<Method>> = KtoxRunState.classpathMemo()

/**
 * ALL compiled static METHODS of top-level function [functionName] visible from [file] — found
 * on `<File>Kt` facade classes in the candidate packages. Full [Method]s (not just type names)
 * so callers can read GENERIC signatures: java reflection preserves `EventKey<T>` /
 * `Function1<? super T, Unit>`, which is what makes Maven-distributed generic APIs resolvable.
 * Returned SORTED by (class name, JVM descriptor): `Class.getMethods()` order is UNSPECIFIED
 * and varies between JVM instances, so an unsorted first-match made overload selection — and
 * therefore emitted output — nondeterministic across otherwise identical builds.
 */
fun resolveTopLevelMethodsFromClasspath(
    file: org.jetbrains.kotlin.psi.KtFile,
    functionName: String,
): List<Method> {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return emptyList()
    val packages = candidatePackagesFor(file, functionName)
    val key = loaderScopedKey("${packages.joinToString(";")}#methods#$functionName")
    topLevelMethodsCache[key]?.let { return it }
    val result = mutableListOf<Method>()
    for (pkg in packages) {
        for (className in scanClassesForPackage(cl, pkg)) {
            if (!className.endsWith("Kt")) continue
            val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
            runCatching {
                candidate.methods.filter { m ->
                    java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        (m.name == functionName || m.name.startsWith("$functionName-"))
                }
            }.getOrNull()?.let { result.addAll(it) }
        }
    }
    val sorted = result.sortedWith(compareBy({ it.declaringClass.name }, { it.toGenericString() }))
    topLevelMethodsCache[key] = sorted
    return sorted
}

/** The first (deterministically ordered) match of [resolveTopLevelMethodsFromClasspath]. */
fun resolveTopLevelMethodFromClasspath(
    file: org.jetbrains.kotlin.psi.KtFile,
    functionName: String,
): Method? = resolveTopLevelMethodsFromClasspath(file, functionName).firstOrNull()

/**
 * The GENERIC declared type of top-level `val` [propertyName] visible from [file] — the facade
 * getter's `genericReturnType` (falls back to a static field's generic type). Preserves type
 * arguments (`EventKey<EntityKilled>`), which the erased/kotlin-classifier paths lose.
 */
fun resolveTopLevelPropertyGenericType(
    file: org.jetbrains.kotlin.psi.KtFile,
    propertyName: String,
): java.lang.reflect.Type? {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null
    val getterName = "get${propertyName.replaceFirstChar { it.uppercaseChar() }}"
    // Candidate packages derive from the PROPERTY name (that's what the import names) — the
    // getter only exists in the bytecode.
    for (pkg in candidatePackagesFor(file, propertyName)) {
        for (className in scanClassesForPackage(cl, pkg)) {
            if (!className.endsWith("Kt")) continue
            val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
            runCatching {
                candidate.methods.firstOrNull { m ->
                    java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        (m.name == getterName || m.name.startsWith("$getterName-"))
                }
            }.getOrNull()?.let { return it.genericReturnType }
            runCatching {
                candidate.fields.firstOrNull { f ->
                    java.lang.reflect.Modifier.isStatic(f.modifiers) && f.name == propertyName
                }
            }.getOrNull()?.let { return it.genericType }
        }
    }
    return null
}

/**
 * The element type FQN of a COLLECTION-typed member [memberName] (property or function return)
 * on the compiled class [className], via kotlin-reflect type ARGUMENTS — the classifier-only
 * paths report `List` and lose `List<EntityIndex>`'s element, leaving jar-typed chains
 * elementless (KTOX-ISSUES #44 jar parity).
 */
fun classpathMemberCollectionElementType(
    className: String,
    memberName: String,
): String? {
    val kClass = forNameOrPropertyType(className)?.kotlin ?: return null
    val type =
        runCatching {
            kClass.memberProperties.firstOrNull { it.name == memberName }?.returnType
                ?: kClass.functions.firstOrNull { it.name == memberName }?.returnType
        }.getOrNull() ?: return null
    val baseName = (type.classifier as? KClass<*>)?.simpleName ?: return null
    if (baseName !in setOf("List", "MutableList", "Collection", "MutableCollection", "Iterable", "Set", "MutableSet")) {
        return null
    }
    return (
        type.arguments
            .firstOrNull()
            ?.type
            ?.classifier as? KClass<*>
    )?.qualifiedName
}

/**
 * Top-level EXTENSION functions declared on the CLASSPATH and visible from [file] — (name,
 * receiver type FQN) pairs, read from facade `@Metadata` (kotlin-reflect cannot enumerate file
 * facades). Explicit imports resolve per name; star imports enumerate every extension the
 * package's facades export. `@NativeName` extensions are excluded — they route through native-
 * name resolution, not the emitted-name maps. Maven-distributed ktox libraries bundle their
 * transpiled output, so consumer call sites must route to those emitted names exactly like
 * source extensions (KTOX-ISSUES #16, jar parity).
 */
fun classpathExtensionFunctions(file: KtFile): List<Pair<String, String>> {
    val cl = transpilerClassLoader.get() ?: return emptyList()
    // Keyed by the file's IMPORT SIGNATURE: this runs per transpiled FILE and re-parsed
    // jar facade @Metadata every time — O(files x packages) on a real project, a top
    // build-time cost. Same imports → same answer for a fixed classpath.
    val cacheKey =
        loaderScopedKey(
            file.writtenImportDirectives().joinToString(";") { it.importedFqName?.asString().orEmpty() + if (it.isAllUnder) ".*" else "" },
        )
    classpathExtensionFunctionsCache[cacheKey]?.let { return it }
    val result = mutableListOf<Pair<String, String>>()
    val seen = mutableSetOf<Pair<String, String>>()

    // The archive the standard library's own classes load from — the fact the frontend keys its
    // stdlib verdict on (KtoxAnalysis.isStandardLibrary), read here off the loader.
    val standardLibraryArchive = standardLibraryArchiveOf(cl)

    fun facadeExtensions(
        pkg: String,
        nameFilter: String?,
    ) {
        for (className in scanClassesForPackage(cl, pkg)) {
            if (!className.endsWith("Kt")) continue
            val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
            // A facade of the RUNTIME's own library routes nowhere: its extensions are the
            // language lowerings' (`Double.roundToInt` is `ktox_math.roundToInt`) and it bundles
            // no transpiled output; admitted, they shadow the stdlib mappings and make every
            // un-inferable receiver a false ambiguity. Every other compiled Kotlin library's
            // facade routes — a marker on the library's source file is not a fact a classpath
            // consumer can see, and a module built with `treatAllAsLibrarySource` carries none.
            if (standardLibraryArchive != null && archiveOf(candidate) == standardLibraryArchive) continue
            val metadata = candidate.getAnnotation(Metadata::class.java) ?: continue
            if (metadata.kind != 2 && metadata.kind != 5) continue
            runCatching {
                val (nameResolver, proto) = JvmProtoBufUtil.readPackageDataFrom(metadata.data1, metadata.data2)
                for (fn in proto.functionList) {
                    val fnName = nameResolver.getString(fn.name)
                    if (nameFilter != null && fnName != nameFilter) continue
                    if (!fn.hasReceiverType() || !fn.receiverType.hasClassName()) continue
                    val hasNativeName =
                        candidate.methods.any { m ->
                            (m.name == fnName || m.name.startsWith("$fnName-")) &&
                                m.annotations.any { it.annotationClass.simpleName == NATIVE_NAME }
                        }
                    if (hasNativeName) continue
                    val receiverFqn =
                        nameResolver.getQualifiedClassName(fn.receiverType.className).replace('/', '.')
                    val entry = fnName to receiverFqn
                    if (seen.add(entry)) result.add(entry)
                }
            }
        }
    }

    for (import in file.writtenImportDirectives()) {
        val fqn = import.importedFqName?.asString() ?: continue
        if (import.isAllUnder) {
            facadeExtensions(fqn, nameFilter = null)
        } else {
            facadeExtensions(fqn.substringBeforeLast('.', ""), nameFilter = fqn.substringAfterLast('.'))
        }
    }
    classpathExtensionFunctionsCache[cacheKey] = result
    return result
}

/** Cache for [classpathExtensionFunctions], keyed by classloader + the file's import signature. */
private val classpathExtensionFunctionsCache: ConcurrentHashMap<String, List<Pair<String, String>>> =
    KtoxRunState.classpathMemo()

/** The archive [cl] loads the standard library's own classes from — `kotlin.Unit`'s — or null. */
private fun standardLibraryArchiveOf(cl: ClassLoader): java.net.URL? =
    archiveOf(runCatching { Class.forName("kotlin.Unit", false, cl) }.getOrNull() ?: return null)

/** The archive [cls] was loaded from, or null when the loader reports none. */
private fun archiveOf(cls: Class<*>): java.net.URL? = runCatching { cls.protectionDomain?.codeSource?.location }.getOrNull()

fun resolveTopLevelFunctionReturnType(
    file: org.jetbrains.kotlin.psi.KtFile,
    functionName: String,
): String? {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null

    val candidatePackages =
        buildList {
            // 1. Explicit import of the function itself: `import a.b.functionName`.
            file.writtenImportDirectives()
                .mapNotNull { it.importedFqName?.asString() }
                .firstOrNull { it.substringAfterLast('.') == functionName }
                ?.substringBeforeLast('.', "")
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            // 2. The calling file's own package (a same-package top-level function).
            file.packageFqName
                .asString()
                .takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            // 3. Star imports: `import a.b.*`.
            file.writtenImportDirectives()
                .filter { it.isAllUnder }
                .mapNotNull { it.importedFqName?.asString() }
                .forEach { add(it) }
            // 4. The default (root) package — sources/fixtures without a package declaration.
            add("")
        }.distinct()

    val key = loaderScopedKey("${candidatePackages.joinToString(";")}#$functionName")
    topLevelFunctionReturnTypeCache[key]?.let { return it.orElse(null) }

    val result =
        run {
            for (pkg in candidatePackages) {
                for (className in scanClassesForPackage(cl, pkg)) {
                    // Top-level functions live only on `<File>Kt` facade classes.
                    if (!className.endsWith("Kt")) continue
                    val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
                    val hasFn =
                        runCatching {
                            candidate.methods.any { m ->
                                java.lang.reflect.Modifier
                                    .isStatic(m.modifiers) &&
                                    // Match the exact name OR a value-class-param-mangled name (`foo-A9Ka7jM`).
                                    (m.name == functionName || m.name.startsWith("$functionName-"))
                            }
                        }.getOrDefault(false)
                    if (hasFn) {
                        resolveMethodReturnTypeFromClasspath(className, functionName)?.let { return@run it }
                    }
                }
            }
            null
        }
    topLevelFunctionReturnTypeCache[key] = java.util.Optional.ofNullable(result)
    return result
}

/**
 * Resolves the call name for `receiver.funcName(args)` when it should bind to an IMPORTED extension
 * function (a top-level `fun Receiver.funcName(...)` from a dependency JAR or the source set) rather than a
 * same-named MEMBER of the receiver — the classpath-extension analog of the source-extension overload
 * resolution in `KtExpressionTranspiler.resolveCallNativeName` (#4 handled only SOURCE extensions).
 *
 * Mirrors Kotlin's rule that a member wins when applicable: returns non-null ONLY when no member of
 * [receiverFqn] matches [argTypeFqns] but an imported extension positively does (its receiver param is
 * assignable from the receiver and every KNOWN argument is assignable to the matching parameter). The
 * returned name is the extension's `@NativeName` if it has one, else its own name — so a plain
 * a library overload like `fun Unit.addBehavior(…, KClass<out Behavior>, …)` is emitted as
 * `receiver:addNewModifier(...)` and wins over the native `addNewModifier(String)` binding when called with
 * a `::class` argument, instead of the call silently degrading to the native member.
 */
fun resolveImportedExtensionNativeName(
    file: org.jetbrains.kotlin.psi.KtFile,
    funcName: String,
    receiverFqn: String,
    argTypeFqns: List<String?>,
): String? {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null
    val receiverClass = forName(receiverFqn.trimEnd('?')) ?: return null

    // A member of the receiver that matches the args wins (Kotlin semantics) — never hijack it.
    if (receiverClass.methods.any { m ->
            (m.name == funcName || m.name.startsWith("$funcName-")) &&
                methodParamsMatchArgs(m, 0, argTypeFqns)
        }
    ) {
        return null
    }

    // Packages that could hold the extension: an explicit import of it, the file's own package, and any
    // star-imported package (same precedence as resolveTopLevelFunctionReturnType, minus the root package).
    val candidatePackages =
        buildList {
            file.writtenImportDirectives()
                .mapNotNull { it.importedFqName?.asString() }
                .firstOrNull { it.substringAfterLast('.') == funcName }
                ?.substringBeforeLast('.', "")
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            file.packageFqName
                .asString()
                .takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            file.writtenImportDirectives()
                .filter { it.isAllUnder }
                .mapNotNull { it.importedFqName?.asString() }
                .forEach { add(it) }
        }.distinct()

    for (pkg in candidatePackages) {
        for (className in scanClassesForPackage(cl, pkg)) {
            // Extension / top-level functions live only on `<File>Kt` facade classes.
            if (!className.endsWith("Kt")) continue
            val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
            val method =
                candidate.methods.firstOrNull { m ->
                    java.lang.reflect.Modifier
                        .isStatic(m.modifiers) &&
                        (m.name == funcName || m.name.startsWith("$funcName-")) &&
                        // The compiled extension's first parameter IS the receiver.
                        m.parameterCount == argTypeFqns.size + 1 &&
                        m.parameterTypes[0].isAssignableFrom(receiverClass) &&
                        methodParamsMatchArgs(m, 1, argTypeFqns)
                } ?: continue
            return method.nativeName(null) ?: funcName
        }
    }
    return null
}

/**
 * Resolves `receiver.propName` against an IMPORTED classpath EXTENSION PROPERTY: a compiled
 * `val R.name get() = …` is a static `get<Name>(R)` (or `is<Name>` for booleans) on a
 * `<File>Kt` facade class (ktox-dota-lib's `BaseNPC.valid`). Only consulted when no member of
 * the receiver claims the name. Returns the name the access must CALL — the getter's
 * `@NativeName` when present, else the SOURCE property name (the shipped library lua declares
 * `function <ReceiverNative>:<name>()`).
 */
fun resolveImportedExtensionPropertyGetter(
    file: org.jetbrains.kotlin.psi.KtFile,
    propName: String,
    receiverFqn: String,
): String? = resolveImportedExtensionPropertyGetterInfo(file, propName, receiverFqn)?.second

/**
 * [resolveImportedExtensionPropertyGetter]'s full face: (receiverNativeName, freeFunctionName).
 * The free name is `<ReceiverNative>_<propName>` — the same composition the declaration emitter
 * uses — unless the compiled getter carries its own `@NativeName`, which wins verbatim.
 */
/**
 * Whether ANY compiled `<File>Kt` facade visible from [file] declares an extension-property getter
 * named for [propName] — [resolveImportedExtensionPropertyGetterInfo] without the receiver gate.
 *
 * LOUDNESS gate only (#185): it answers "an extension property of this name exists and we failed to
 * bind its receiver", which is what separates a ktox resolution hole from a legitimate global read.
 * Never use it to ROUTE — a receiver-free match is exactly the guess #163 outlawed.
 */
fun classpathExtensionPropertyExists(
    file: org.jetbrains.kotlin.psi.KtFile,
    propName: String,
): Boolean {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return false
    val cap = propName.replaceFirstChar { it.uppercaseChar() }
    val getterNames =
        if (propName.startsWith("is") && propName.getOrNull(2)?.isUpperCase() == true) {
            listOf(propName)
        } else {
            listOf("get$cap", "is$cap")
        }
    for (pkg in candidatePackagesFor(file, propName)) {
        for (className in scanClassesForPackage(cl, pkg)) {
            if (!className.endsWith("Kt")) continue
            val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
            val hit =
                runCatching {
                    candidate.methods.any { m ->
                        java.lang.reflect.Modifier
                            .isStatic(m.modifiers) &&
                            m.name in getterNames &&
                            // The compiled extension getter's SOLE parameter is the receiver; a
                            // zero-parameter getter is a plain top-level `val`, not an extension.
                            m.parameterCount == 1
                    }
                }.getOrDefault(false)
            if (hit) return true
        }
    }
    return false
}

fun resolveImportedExtensionPropertyGetterInfo(
    file: org.jetbrains.kotlin.psi.KtFile,
    propName: String,
    receiverFqn: String,
): Pair<String, String>? {
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null
    val receiverClass = forName(receiverFqn.trimEnd('?')) ?: return null
    val cap = propName.replaceFirstChar { it.uppercaseChar() }
    val getterNames =
        if (propName.startsWith("is") && propName.getOrNull(2)?.isUpperCase() == true) {
            listOf(propName)
        } else {
            listOf("get$cap", "is$cap")
        }
    // A member of the receiver claims the name (Kotlin semantics) — never hijack it.
    // Claim names are ONLY the JVM forms a Kotlin member named [propName] compiles to:
    // `is$Cap` is the getter of a DIFFERENT property (`isAlive` vs `alive`) — counting it
    // blocked the lib's `alive` extension while the is-prefix classpath borrow then
    // hijacked the read into the raw member accessor (#161).
    val memberClaimNames =
        if (propName.startsWith("is") && propName.getOrNull(2)?.isUpperCase() == true) {
            listOf(propName)
        } else {
            listOf("get$cap", propName)
        }
    if (receiverClass.methods.any { it.name in memberClaimNames }) return null

    val candidatePackages =
        buildList {
            file.writtenImportDirectives()
                .mapNotNull { it.importedFqName?.asString() }
                .firstOrNull { it.substringAfterLast('.') == propName }
                ?.substringBeforeLast('.', "")
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            file.packageFqName
                .asString()
                .takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            file.writtenImportDirectives()
                .filter { it.isAllUnder }
                .mapNotNull { it.importedFqName?.asString() }
                .forEach { add(it) }
        }.distinct()

    for (pkg in candidatePackages) {
        for (className in scanClassesForPackage(cl, pkg)) {
            // Extension properties live only on `<File>Kt` facade classes.
            if (!className.endsWith("Kt")) continue
            val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
            val method =
                candidate.methods.firstOrNull { m ->
                    java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        m.name in getterNames &&
                        // The compiled extension getter's SOLE parameter is the receiver.
                        m.parameterCount == 1 &&
                        m.parameterTypes[0].isAssignableFrom(receiverClass)
                } ?: continue
            val paramType = method.parameterTypes[0]
            val receiverNative =
                paramType.annotations
                    .firstOrNull { it.annotationClass.java.name.endsWith(".NativeName") }
                    ?.let { anno ->
                        runCatching { anno.javaClass.getMethod("value").invoke(anno) as? String }.getOrNull()
                    } ?: paramType.simpleName
            val freeName = method.nativeName(null) ?: "${receiverNative}_$propName"
            return receiverNative to freeName
        }
    }
    return null
}

/** True when [m]'s parameters from index [offset] on are each assignable from the corresponding known arg. */
private fun methodParamsMatchArgs(
    m: java.lang.reflect.Method,
    offset: Int,
    argTypeFqns: List<String?>,
): Boolean {
    if (m.parameterCount != offset + argTypeFqns.size) return false
    for (i in argTypeFqns.indices) {
        val argFqn = argTypeFqns[i] ?: continue
        if (!argMatchesParam(m.parameterTypes[offset + i], argFqn)) return false
    }
    return true
}

/**
 * Resolves a native name for a symbol, either from PSI or classpath.
 */
fun resolveNativeName(
    resolved: KtNamedDeclaration?,
    name: String,
    receiverFqn: String? = null,
    useSiteTarget: String? = null,
    file: org.jetbrains.kotlin.psi.KtFile? = null,
    argTypeFqns: List<String?>? = null,
): String? = resolveNativeNameTyping(resolved, name, receiverFqn, useSiteTarget, file) { argTypeFqns }

/**
 * [resolveNativeName] with the call's argument types typed only if its classpath overload step asks for them: a caller
 * that types every call's arguments up front pays for what the steps before it never read. Its own function, since
 * ktox-dota's jar binds [resolveNativeName]'s signature (a parameter added there, default or not, is a new
 * `$default` synthetic and a NoSuchMethodError against the published jar).
 */
fun resolveNativeNameTyping(
    resolved: KtNamedDeclaration?,
    name: String,
    receiverFqn: String?,
    useSiteTarget: String?,
    file: org.jetbrains.kotlin.psi.KtFile?,
    argTypes: () -> List<String?>?,
): String? {
    if (resolved != null) {
        // The LOWERING'S STAMP WINS over a fresh annotation read. It carries the annotation value
        // when there is one, and core's own naming decisions when there is not — a file-private top
        // level name is scoped to its file here (#222), and that has to reach the REFERENCES too, not
        // only the declaration: a rename that moves one and not the other trades a wrong value for a
        // nil. It is also what the emitters are documented to render rather than re-reading
        // annotations, which this path was quietly doing.
        resolved.declaredNativeName(useSiteTarget)?.let { return it }
        if (resolved is KtProperty || resolved is org.jetbrains.kotlin.psi.KtParameter) {
            val annotated = resolved as KtAnnotated
            if (useSiteTarget != null) {
                annotated.nativeName(useSiteTarget)?.let { return it }
            } else {
                annotated.nativeName()?.let { return it }
            }

            // Inferred setter from getter with ()
            if (useSiteTarget == "set" && resolved is KtProperty) {
                val getterNativeName = resolved.nativeName("get")
                if (getterNativeName != null && getterNativeName.contains('(')) {
                    return getterNativeName.substringBefore('(')
                }
            }

            // PSI source declaration found but carries no @NativeName annotation: this symbol
            // is a plain field, not a native-accessor.  Return null immediately so we do NOT
            // fall through to the last-resort import scan, which would incorrectly match
            // properties like `val hero: Foo` to `getHero()` / `isHero()` methods on imported
            // classes that happen to share the same name pattern.
            return null
        } else if (resolved is KtNamedFunction ||
            resolved is KtClass ||
            resolved is org.jetbrains.kotlin.psi.KtParameter
        ) {
            (resolved as? KtAnnotated)?.nativeName()?.let { return it }
            // PSI source declaration found but carries no @NativeName: it's a plain user
            // function/class, accessed by its source name.  Return null now so we do NOT fall
            // through to the classpath / last-resort import scans, which would wrongly match a
            // same-named native accessor on an imported type — e.g. a bare call to this object's
            // own `setStartingGold` matching `GameRules`'s `SetStartingGold` setter.  (Mirrors the
            // identical guard on the KtProperty branch above.)
            return null
        }
    } else if (file != null) {
        // If we don't have a resolved declaration, try to find it in the file (for local external functions)
        val localDecl =
            file.declarations
                .filterIsInstance<KtNamedDeclaration>()
                .find { it.name == name }
        if (localDecl != null) {
            (localDecl as? KtAnnotated)?.nativeName()?.let { return it }
        }
    }

    if (receiverFqn != null) {
        KtoxTiming.count("rnn.classpathMember") {
            resolveNativeNameFromClasspath(receiverFqn, name, useSiteTarget, argTypes())
        }?.let { return it }

        // Extension function fallback: the receiverFqn might resolve to a top-level property
        // type (a global engine object) and the `get`/`invoke` operator may be
        // defined as an extension in a *different* package (a library facade).
        // Scan *Kt classes in all packages imported by the consumer file. The scan depends
        // only on (loader, file's imported packages, receiver type, name, target) — memoized
        // per that key, hit or MISS: the miss is the common case, and the un-memoized scan
        // re-reflected the same facade classes thousands of times per module (~1.7s).
        if (file != null) {
            val importedPkgs =
                file.writtenImportDirectives()
                    .mapNotNullTo(sortedSetOf()) { importDir ->
                        val importFqn = importDir.importedFqName?.asString() ?: return@mapNotNullTo null
                        if (importDir.isAllUnder) importFqn else importFqn.substringBeforeLast('.')
                    }
            val extKey =
                loaderScopedKey("extScan:${importedPkgs.joinToString(",")}|$receiverFqn|$name|$useSiteTarget")
            val cachedScan = extensionScanCache[extKey]
            val scanned: String? =
                if (cachedScan != null) {
                    cachedScan.orElse(null)
                } else {
                    val extScanStarted = System.nanoTime()
                    val fresh: String? =
                        run {
                            val actualClass = runCatching { forNameOrPropertyType(receiverFqn) }.getOrNull()
                            val receiverSimpleName = actualClass?.simpleName ?: receiverFqn.substringAfterLast('.')
                            val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
                            for (pkg in importedPkgs) {
                                val ktClasses = scanClassesForPackage(cl, pkg).filter { it.endsWith("Kt") }
                                for (ktClass in ktClasses) {
                                    resolveExtensionNativeNameInKtClass(
                                        ktClass,
                                        name,
                                        receiverSimpleName,
                                        useSiteTarget,
                                    )?.let { return@run it }
                                }
                            }
                            null
                        }
                    KtoxTiming.add("rnn.extScan", System.nanoTime() - extScanStarted)
                    extensionScanCache[extKey] = Optional.ofNullable(fresh)
                    fresh
                }
            scanned?.let { return it }
        }
    } else if (file != null) {
        // Fallback for top-level functions without receiver: resolve FQN and check classpath.
        val fqn = resolveFqn(name, file)
        if (fqn != null) {
            // Check if it's a top-level property first (common in engine APIs)
            resolveTopLevelPropertyNativeName(fqn)?.let { return it }

            val lastDot = fqn.lastIndexOf('.')
            val pkg = if (lastDot != -1) fqn.substring(0, lastDot) else ""
            val member = if (lastDot != -1) fqn.substring(lastDot + 1) else fqn

            // 1. Try to resolve as a member of a class (e.g. if pkg is a real class)
            if (pkg.isNotEmpty()) {
                resolveNativeNameFromClasspath(pkg, member, useSiteTarget)?.let { return it }
            }

            // 2. Try to resolve as a top-level function in a Kt file (compiled to XxxKt class)
            val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
            val ktClasses = scanClassesForPackage(cl, pkg).filter { it.endsWith("Kt") }
            for (fullKtClassName in ktClasses) {
                resolveNativeNameFromClasspath(fullKtClassName, member, useSiteTarget)?.let { return it }
            }
        }
    }

    // NOTE: there is deliberately NO by-name scan over the file's imports here. It used to run as
    // a last resort for receivers that could not be typed, lending a rename from ANY imported type
    // that happened to declare a member of the same name. That is unsound (the receiver need not be
    // that type) and, worse, load-bearing in the wrong direction: it made emitted output a function
    // of which imports the file happens to carry, so deleting an unused import silently changed a
    // call from `AddNoDraw` to `addNoDraw` (#180). An untypeable receiver is now reported by
    // KtoxLoweringPass rather than guessed at. The one shape the scan HAD been covering — a bare
    // call on the implicit `this` of a class that inherits the member from a classpath extern —
    // resolves against that extern root instead, in KtoxResolution.implicitThisExternRoot (#182).
    return null
}

/**
 * Resolves how to access a property (dot vs function call).
 */
fun resolvePropertyAccess(
    resolved: KtNamedDeclaration?,
    name: String,
    receiverFqn: String? = null,
    isSetter: Boolean = false,
    file: org.jetbrains.kotlin.psi.KtFile? = null,
): PropertyAccessInfo {
    val target = if (isSetter) "set" else "get"

    // When the receiver is a KNOWN classpath type that actually declares this member with an accessor
    // (@get:/@set:NativeName), that accessor is authoritative — resolve against it rather than let a
    // same-named SOURCE symbol from an unrelated class hijack via its getter/setter body. Fixes e.g.
    // `ability.isHidden` on `BaseAbility` resolving to `UnselectableModifier.isHidden`'s body → the
    // nonexistent `getIsHidden()`.
    //
    // Gated on the receiver being a RESOLVABLE classpath type: a source-defined receiver (e.g. a plain
    // `data class BossSpec(val unitName: String)`) is never on the transpiler classpath, so
    // classpathPropertyHasAccessorNativeName would return its conservative `true` default and we'd
    // wrongly consult the classpath — borrowing an unrelated `unitName @get:NativeName("GetUnitName")`
    // from an imported package. When the receiver isn't a classpath type, trust the source `resolved`.
    if (resolved != null &&
        receiverFqn != null &&
        forNameOrPropertyType(receiverFqn) != null &&
        classpathPropertyHasAccessorNativeName(receiverFqn, name, target)
    ) {
        resolveNativeName(null, name, receiverFqn, target, file)?.let {
            return PropertyAccessInfo(it.removeSuffix("()"), true)
        }
    }

    // A resolved SOURCE-declared plain property (no NativeName annotations — property or
    // accessor use-site — and no accessor bodies) is a plain FIELD, whatever the receiver:
    // resolveNativeName's bare-name classpath fallback must not borrow a same-named engine
    // accessor for it (pocket2 KTOX-ISSUES #49: `score.streak` on the shared PlayerScore
    // wire class converted to `GetStreak` reads AND writes — the object's real key stayed
    // `streak`, so the converted accessors read/wrote a key that never existed).
    val hasNoNativeNameAnnotation =
        resolved != null &&
            (resolved as? org.jetbrains.kotlin.psi.KtAnnotated)
                ?.annotationEntries
                ?.none { it.shortName?.asString() == "NativeName" } == true
    // A classpath-derived MOCK is NOT a source declaration: its annotations live in the
    // compiled class (resolved reflectively), so the unannotated-PSI test below would
    // misread an engine accessor property (`unit.isRealHero`) as a plain field.
    val isClasspathMock =
        resolved?.getUserData(KtoxResolution.CLASSPATH_ORIGIN) != null
    val sourcePlainField =
        resolved != null && !isClasspathMock && hasNoNativeNameAnnotation &&
            when (resolved) {
                is org.jetbrains.kotlin.psi.KtProperty ->
                    resolved.getter == null && resolved.setter == null &&
                        resolved.receiverTypeReference == null &&
                        // ANY `by` property has no accessor NODE and is still not a field: the
                        // value only exists once the accessor the emission carries has called the
                        // delegate. Only `lazy` was tested for, so every other delegate read a
                        // field the delegate never fills — `Tagged().tag` emitted a nil index next
                        // to a getTag() nobody called.
                        //
                        // Asked of the PRISTINE declaration on purpose: the symbol index holds the
                        // un-lowered twin, so a CROSS-FILE read resolves to a property that still
                        // carries its `by` clause after the transpiled copy grew real accessors.
                        !resolved.hasDelegate() &&
                        // Nor is a val core initializes lazily (a delegate the lowering writes).
                        !resolved.isDeferredLoadTimeVal() &&
                        // An ABSTRACT property is not a field either — it is whatever each
                        // implementor backs it with, and only its accessor reads all of them.
                        !resolved.isAbstractMember()
                is org.jetbrains.kotlin.psi.KtParameter -> resolved.hasValOrVar()
                else -> false
            }
    if (sourcePlainField) {
        return PropertyAccessInfo(name, false)
    }

    // A transpiled SOURCE enum renders as a table/object keyed by SOURCE entry names; an
    // entry-level @NativeName there is the entry's WIRE VALUE, not a member rename. Only
    // entries of a @NativeName-annotated enum TYPE (an engine enum surfaced as a native
    // global/object) resolve reads through the native name (#109).
    if (resolved is KtEnumEntry) {
        val enumClassHasNativeName =
            resolved.containingClassOrObject
                ?.annotationEntries
                ?.any { it.shortName?.asString() == NATIVE_NAME } == true
        if (!enumClassHasNativeName) {
            return PropertyAccessInfo(name, false)
        }
    }

    val nativeName = resolveNativeName(resolved, name, receiverFqn, target, file)

    if (nativeName != null) {
        // If it's a @get:NativeName("Bla()") or similar, it's definitely a function call
        if (nativeName.endsWith("()")) {
            return PropertyAccessInfo(nativeName.removeSuffix("()"), true)
        }
        // When resolved from classpath (resolved == null), distinguish a method accessor
        // (@get:/@set:NativeName, on the getter/setter → a call) from a bare property-level @NativeName
        // (a plain rename, carried on `…$annotations` → a field). Only the former is a function call; a
        // bare rename must read/assign as a field (`obj.x` / `obj.x = v`), not a setter CALL.
        if (resolved == null) {
            val isAccessor = classpathPropertyHasAccessorNativeName(receiverFqn, name, target)
            return PropertyAccessInfo(nativeName, isAccessor)
        }
        val generalNativeName = resolveNativeName(resolved, name, receiverFqn, null, file)
        if (nativeName != generalNativeName) {
            return PropertyAccessInfo(nativeName, true)
        }
        return PropertyAccessInfo(nativeName, false)
    }

    // PSI source: a property with a custom getter/setter body is ALWAYS accessed via a
    // generated function call — `getXxx()` for readers, `setXxx(v)` for writers.
    // This mirrors what Kotlin compiles to on the JVM and is language-agnostic: every
    // target language (Lua, C++, JS, …) that emits getter/setter bodies must call them
    // at usage sites, not do direct field access.  Language modules decide *how* to
    // render the call (e.g. `self:getXxx()` in Lua, `this->getXxx()` in C++); core
    // decides *that* the call is needed.
    //
    // Note: extension properties (with a receiverTypeReference) are excluded because
    // their getter bodies are free functions, not members that require an accessor call.
    if (resolved is KtProperty && resolved.receiverTypeReference == null) {
        val hasAccessorBody =
            if (isSetter) {
                // A delegated `var`'s WRITE is a setValue call, not a store: without this the
                // write landed on a phantom field and the delegate's setValue never ran.
                resolved.setter?.bodyExpression != null || resolved.hasDelegate() ||
                    // And an ABSTRACT `var`'s is whatever each implementor makes of it, as its read is: written as a
                    // field through the interface, an implementor's own setter never ran.
                    (resolved.isVar && resolved.isAbstractMember())
            } else {
                // A `by` property has no getter NODE, and every backend emits it as an accessor
                // (`lazy` hand-rolled by the emitters, everything else synthesized by
                // KtoxLoweringPass.lowerPropertyDelegation). A read that did not CALL that
                // accessor answered the untouched backing field — undefined in JS, nil in lua —
                // for the life of the value, with the delegate never running and nothing raised.
                resolved.getter?.bodyExpression != null || resolved.hasDelegate() || resolved.isDeferredLoadTimeVal() ||
                    // An ABSTRACT property has no backing HERE; the implementor chooses one, and
                    // only the accessor reads a computed and a stored implementor alike.
                    resolved.isAbstractMember()
            }
        if (hasAccessorBody) {
            val prefix = if (isSetter) "set" else "get"
            // A property-level `@NativeName` on a property that HAS an accessor names that
            // accessor. There is no field to rename here — the value only exists once the
            // accessor runs — so reading the annotation as a field rename dropped it entirely
            // and shipped the generated `getAlive()` beside a binding that said `IsAlive`. The
            // definition emitters have always named the accessor from it; only the READ drifted.
            // The SETTER keeps its own name unless `@set:NativeName` says otherwise: one
            // property-level name cannot be both accessors.
            val declared = if (isSetter) null else resolved.declaredNativeName()
            return PropertyAccessInfo(
                declared ?: "$prefix${name.replaceFirstChar { it.uppercaseChar() }}",
                isFunctionCall = true,
            )
        }
    }

    val generalNativeName = resolveNativeName(resolved, name, receiverFqn, null, file)
    // Default: use the native name (if any) or original name, and it's a field access
    return PropertyAccessInfo(generalNativeName ?: name, false)
}

/**
 * Read the `@ReplaceReferencesWithLiteral` value from a PSI element,
 * returning `null` when the annotation is absent.
 */
fun KtAnnotated.replaceReferencesWithLiteral(): String? =
    annotationEntries
        .firstOrNull { it.shortName?.asString() == REPLACE_REFERENCES_WITH_LITERAL }
        ?.let { stringArgument(it, 0) }

private fun useSiteMatches(
    entry: KtAnnotationEntry,
    expected: String?,
): Boolean {
    val actual =
        entry.useSiteTarget
            ?.getAnnotationUseSiteTarget()
            ?.renderName
    return actual == expected
}

/**
 * The String value of [entry]'s argument at [index]: a literal's own text with its escapes decoded, or else the
 * constant the frontend evaluated (a `const val`, or a template of constants). Only the first literal piece used to
 * be read, so a constant argument answered nothing (`@ReplaceReferencesWithLiteral(EVENT)` replaced no reference and
 * each one emitted as an undefined global) and an escape cut the value short. An argument that is neither is refused,
 * never read as absent.
 */
fun stringArgument(
    entry: KtAnnotationEntry,
    index: Int,
): String? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression() ?: return null
    if (expression is KtStringTemplateExpression &&
        expression.entries.all { it is KtLiteralStringTemplateEntry || it is KtEscapeStringTemplateEntry }
    ) {
        return expression.entries.joinToString("") { (it as? KtEscapeStringTemplateEntry)?.unescapedValue ?: it.text }
    }
    return KtoxAnalysis.constantStringOf(expression)
        ?: throw KtoxUnsupportedException(
            "ktox: @${entry.shortName} needs a compile-time String argument, and `${expression.text}` could not be " +
                "evaluated.\n  At: ${KtoxUnsupportedException.locationOf(entry)}",
        )
}

/**
 * Returns the value of a class argument (e.g., `SomeClass::class`) from the
 * annotation entry at the given index.
 */
fun <T : Any> classArgument(
    entry: KtAnnotationEntry,
    index: Int,
): KClass<out T>? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression() ?: return null
    val shortName = expression.text.removeSuffix("::class")

    // We try to resolve the FQN of the class using the imports in the file.
    val file = entry.containingKtFile
    val fqn = resolveFqn(shortName, file) ?: shortName

    return try {
        @Suppress("UNCHECKED_CAST")
        (forName(fqn) ?: return null).kotlin as KClass<out T>
    } catch (e: Exception) {
        null
    }
}

fun resolveFqn(
    shortName: String,
    file: org.jetbrains.kotlin.psi.KtFile,
): String? {
    // 1. Explicit imports
    for (import in file.writtenImportDirectives()) {
        if (import.isAllUnder) continue
        val fqn = import.importedFqName?.asString() ?: continue
        if (fqn.endsWith(".$shortName") || fqn == shortName) {
            return fqn
        }
    }

    // 2. Current package
    val pkg = file.packageFqName.asString()
    val currentPackageFqn = if (pkg.isNotEmpty()) "$pkg.$shortName" else shortName
    // We check if this FQN exists on the classpath (as a class or in a *Kt class)
    if (existsOnClasspath(currentPackageFqn)) {
        return currentPackageFqn
    }

    // 3. Star imports
    for (import in file.writtenImportDirectives()) {
        if (!import.isAllUnder) continue
        val starPkg = import.importedFqName?.asString() ?: continue
        val fqn = "$starPkg.$shortName"
        if (existsOnClasspath(fqn)) {
            return fqn
        }
    }

    // 2b. Root package
    if (pkg.isNotEmpty() && existsOnClasspath(shortName)) {
        return shortName
    }

    return currentPackageFqn
}

private fun existsOnClasspath(fqn: String): Boolean {
    existsOnClasspathCache[loaderScopedKey(fqn)]?.let { return it }
    val result = KtoxTiming.count("existsOnClasspath(miss)") { existsOnClasspathUncached(fqn) }
    existsOnClasspathCache[loaderScopedKey(fqn)] = result
    return result
}

private fun existsOnClasspathUncached(fqn: String): Boolean {
    // Check if it's a real class first
    if (forNameOrPropertyType(fqn) != null) return true

    // Check if it's a top-level function in any *Kt class in that package
    val lastDot = fqn.lastIndexOf('.')
    val pkg = if (lastDot != -1) fqn.substring(0, lastDot) else ""
    val member = if (lastDot != -1) fqn.substring(lastDot + 1) else fqn

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    val ktClasses: List<String> = scanClassesForPackage(cl, pkg).filter { it.endsWith("Kt") }

    for (fullKtClassName in ktClasses) {
        val clazz = forName(fullKtClassName) ?: continue
        if (clazz.methods.any {
                it.name == member ||
                    it.name.startsWith("$member-") ||
                    it.name == "get${member.replaceFirstChar { it.uppercaseChar() }}"
            }
        ) {
            return true
        }
    }

    return false
}

/**
 * Returns the value of an enum argument (e.g., `AnnotationTarget.CLASS`)
 * from the annotation entry at the given index.
 */
fun enumArgument(
    entry: KtAnnotationEntry,
    index: Int,
): String? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression() ?: return null
    return expression.text.substringAfterLast('.')
}

/**
 * Returns all `@KtoxLibrarySource` file annotations on this [KtFile].
 *
 * Each entry in the returned list is a `(language, source)` pair.  The list is
 * empty when no such annotations are present.
 *
 * File-level annotations are held in [KtFile.fileAnnotationList]; this function
 * reads each entry whose short name is `KtoxLibrarySource`, then extracts the
 * `language` class literal and `source` string arguments.
 *
 * The language ID is derived from the simple name of the [KClass] passed as the
 * `language` argument (e.g. `Lua::class` → `"lua"`).
 */
fun KtFile.ktoxLibrarySources(): List<Pair<String, String>> {
    val result = mutableListOf<Pair<String, String>>()
    val entries = fileAnnotationList?.annotationEntries ?: return result
    for (entry in entries) {
        if (entry.shortName?.asString() != KTOX_LIBRARY_SOURCE) continue
        // language is KClass<out LanguageType> — positional arg 0 or named "language".
        val language = namedOrPositionalClassArg(entry, "language", position = 0) ?: continue
        // `source` has a default of "" in the annotation; absent arg → auto-transpile mode.
        val source = namedOrPositionalStringArg(entry, "source", position = 1) ?: ""
        result.add(language to source)
    }
    return result
}

/**
 * Extracts a language ID string from a `KClass` annotation argument.
 *
 * The argument is expected to be a class literal expression of the form `Foo::class`
 * or `com.example.Foo::class`.  The language ID is the simple name of the class,
 * lowercased (e.g. `Lua::class` → `"lua"`).
 *
 * Returns `null` when the argument is absent or not a class literal.
 */
private fun namedOrPositionalClassArg(
    entry: KtAnnotationEntry,
    name: String,
    position: Int,
): String? {
    // Try named argument first.
    val named = entry.valueArguments.find { it.getArgumentName()?.asName?.asString() == name }
    val argExpression =
        (
            named ?: entry.valueArguments
                .getOrNull(position)
                ?.takeIf { it.getArgumentName() == null }
        )?.getArgumentExpression() ?: return null
    // Handle Foo::class or com.example.Foo::class
    if (argExpression is KtClassLiteralExpression) {
        val receiverText = argExpression.receiverExpression?.text ?: return null
        return receiverText.substringAfterLast('.').lowercase()
    }
    return null
}

private fun namedOrPositionalStringArg(
    entry: KtAnnotationEntry,
    name: String,
    position: Int,
): String? {
    // Try named argument first.
    val named = entry.valueArguments.find { it.getArgumentName()?.asName?.asString() == name }
    if (named != null) {
        return (named.getArgumentExpression() as? KtStringTemplateExpression)
            ?.entries
            ?.firstOrNull()
            ?.text
    }
    // Fall back to positional argument at [position] when no name is given.
    val positional =
        entry.valueArguments
            .getOrNull(position)
            ?.takeIf { it.getArgumentName() == null }
            ?: return null
    return (positional.getArgumentExpression() as? KtStringTemplateExpression)
        ?.entries
        ?.firstOrNull()
        ?.text
}
