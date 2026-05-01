package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Method
import java.net.URLClassLoader
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile
import kotlin.reflect.KClass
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
 * Because the compile classpath is fixed for the lifetime of a Gradle daemon, a name that
 * fails once will always fail, so it is safe to cache failures globally.  This eliminates
 * repeated [ClassNotFoundException] / [NoClassDefFoundError] catches for every annotation
 * encountered on every element during transpilation.
 */
private val forNameNegativeCache: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
private val jarPackageContentsCache: ConcurrentHashMap<String, List<String>> = ConcurrentHashMap()

/**
 * Global cache for [resolveNativeNameFromClasspath] results.
 *
 * The (className, memberName, useSiteTarget) → nativeName mapping is entirely
 * determined by the compile classpath, which is fixed for the lifetime of a Gradle
 * daemon.  Without this cache, every dot-expression receiver in the source causes a
 * [Class.getMethods] scan plus annotation inspection on every single transpile call.
 *
 * Uses [java.util.Optional] as the value type so that a cached `null` (no @NativeName)
 * can be distinguished from an absent cache entry.
 */
private val resolveNativeNameFromClasspathCache:
    ConcurrentHashMap<Triple<String, String?, String?>, java.util.Optional<String>> =
    ConcurrentHashMap()

/**
 * Global cache for [resolveTopLevelPropertyReplaceReferencesWithLiteral] results.
 *
 * Keyed by FQN string; uses [java.util.Optional] to distinguish a cached `null`
 * (no annotation) from an absent entry.  The classpath is fixed for the lifetime
 * of a Gradle daemon, so caching is safe.
 */
private val resolveTopLevelPropertyReplaceReferencesCache:
    ConcurrentHashMap<String, java.util.Optional<String>> = ConcurrentHashMap()

/**
 * Global cache for [resolveMethodReturnTypeFromClasspath] results.
 *
 * Called for every chained receiver in [KtExpressionTranspiler.getReceiverFqn]
 * (e.g. `a.b.c` → two classpath lookups).  The classpath is fixed, so caching
 * eliminates repeated [Class.getMethods] scans for the same (class, method) pair.
 */
private val resolveMethodReturnTypeCache:
    ConcurrentHashMap<Pair<String, String>, java.util.Optional<String>> =
    ConcurrentHashMap()

/**
 * Global cache for [existsOnClasspath] results (classpath-stable).
 *
 * [existsOnClasspath] is called by [resolveFqn] on every import in the file for every
 * star-import package resolution.  Caching eliminates repeated JAR scans for the same FQN.
 */
private val existsOnClasspathCache: ConcurrentHashMap<String, Boolean> = ConcurrentHashMap()

/**
 * Global cache for the per-FQN value-class / typealias check in [isValueClassOrTypealias].
 *
 * The class structure (whether a class has `constructor-impl`) is fixed by the classpath.
 * Caching avoids re-loading and re-scanning the class on every constructor call site.
 */
private val isValueClassByFqnCache: ConcurrentHashMap<String, Boolean> = ConcurrentHashMap()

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
fun forName(className: String): Class<*>? {
    if (className in forNameNegativeCache) return null
    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
    return try {
        Class.forName(className, false, cl)
    } catch (_: Throwable) {
        // Catches ClassNotFoundException, NoClassDefFoundError (missing transitive
        // dependency), and any other loading / verification failure.
        forNameNegativeCache.add(className)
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
 * // file api.kt, package com.isycat.dota.lua
 * val HeroList: CScriptHeroList = externalSource()
 * ```
 * compiles to `ApiKt.getHeroList(): CScriptHeroList`.  When a transpiler sees
 * `import com.isycat.dota.lua.HeroList` and tries to load that as a class it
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
 * top-level property (e.g. `@NativeName("CDOTA_CustomUIManager") val CustomUI: …`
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
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val shortName = fqn.substringAfterLast('.')
    val getterName = "get${shortName.replaceFirstChar { it.uppercaseChar() }}"
    // Kotlin synthetic method that holds property-level annotations (no use-site target)
    val annotationsMethodName = "$getterName\$annotations"

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null
    val urlClassLoader = cl as? URLClassLoader ?: return null

    for (className in classpathClassesForPackage(urlClassLoader, pkg)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue

        // Check real getter first (covers `@get:NativeName` use-site annotations).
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
            realGetter.nativeName()?.let { return it }

            // Also check the Kotlin synthetic $annotations method (generated when
            // @NativeName is placed on the property without a use-site target, which
            // stores the annotation in Kotlin metadata via a synthetic method).
            val annotationsMethod =
                runCatching {
                    candidate.declaredMethods.firstOrNull { m ->
                        m.name == annotationsMethodName &&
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
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val shortName = fqn.substringAfterLast('.')
    val getterName = "get${shortName.replaceFirstChar { it.uppercaseChar() }}"

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null
    val urlClassLoader = cl as? URLClassLoader ?: return null

    for (className in classpathClassesForPackage(urlClassLoader, pkg)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
        val getter =
            runCatching {
                candidate.methods.firstOrNull { m ->
                    m.name == getterName &&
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
 * Returns the list of top-level (non-inner, non-anonymous) class FQNs in [pkg]
 * across all JARs and directories on [cl]'s URL list.
 *
 * Results are cached in [jarPackageContentsCache] keyed by
 * `"<absolute path>#<pkg/slash/>"` so each (JAR, package) pair is only enumerated
 * once per Gradle daemon lifetime.  This prevents the N×M JAR-open explosion that
 * occurred when both [findTopLevelPropertyGetter] and [resolveTopLevelPropertyNativeName]
 * iterated every URL on every call.
 */
internal fun classpathClassesForPackage(
    cl: URLClassLoader,
    pkg: String,
): List<String> {
    val pkgSlash = if (pkg.isEmpty()) "" else pkg.replace('.', '/') + "/"
    val result = mutableListOf<String>()
    for (url in cl.urLs) {
        val file = runCatching { JFile(url.toURI()) }.getOrNull() ?: continue
        val cacheKey = "${file.absolutePath}#$pkgSlash"
        val names =
            jarPackageContentsCache.getOrPut(cacheKey) {
                if (file.isFile) {
                    runCatching {
                        JarFile(file).use { jar ->
                            jar
                                .entries()
                                .toList()
                                .filter { entry ->
                                    entry.name.startsWith(pkgSlash) &&
                                        entry.name.endsWith(".class") &&
                                        !entry.name.removePrefix(pkgSlash).contains('/') &&
                                        !entry.name.contains('$')
                                }.map { entry ->
                                    val simpleName = entry.name.removePrefix(pkgSlash).removeSuffix(".class")
                                    if (pkg.isEmpty()) simpleName else "$pkg.$simpleName"
                                }
                        }
                    }.getOrDefault(emptyList())
                } else if (file.isDirectory) {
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
        result.addAll(names)
    }
    return result
}

/**
 * Like [forName] but also handles the case where [fqn] names a Kotlin
 * top-level property rather than a class (see [resolveTopLevelPropertyClass]).
 *
 * Use this wherever you need the JVM class that holds `@NativeName` members
 * for a receiver whose import might be a top-level val/var.
 */
fun forNameOrPropertyType(fqn: String): Class<*>? = forName(fqn) ?: resolveTopLevelPropertyClass(fqn)

/**
 * Holds information about how a property should be accessed in the target language.
 */
data class PropertyAccessInfo(
    val name: String,
    val isFunctionCall: Boolean,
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
        return stringArgument(entry, 0)
    }
    return null
}

/**
 * Returns `true` when the definition of this `@NativeName`-annotated element should be
 * suppressed (i.e., not emitted by the transpiler).
 *
 * A definition is suppressed when `@NativeName` is present and `transpileBehavior` is
 * `NONE` (the default) — meaning the native symbol is assumed to already exist in the
 * target runtime environment.
 *
 * Returns `false` when:
 * - no `@NativeName` annotation is present, or
 * - `transpileBehavior` is explicitly set to `NORMAL` (definition should be emitted).
 *
 * @param useSiteTarget `null` matches un-targeted or function-level; `"get"` /
 *   `"set"` matches property accessor targets.
 */
fun KtAnnotated.isDefinitionSuppressed(useSiteTarget: String? = null): Boolean {
    val entries = annotationEntries

    val entry =
        entries.firstOrNull { entry ->
            val shortName = entry.shortName?.asString()
            if (shortName != NATIVE_NAME) return@firstOrNull false
            val actual = entry.useSiteTarget?.getAnnotationUseSiteTarget()?.renderName
            if (useSiteTarget == null) actual == null else actual == useSiteTarget
        } ?: return false

    // Try named argument "transpileBehavior" first, then positional argument at index 1.
    val behaviorArg =
        entry.valueArguments.find { it.getArgumentName()?.asName?.asString() == "transpileBehavior" }
            ?: entry.valueArguments.getOrNull(1)?.takeIf { it.getArgumentName() == null }
    val behaviorText = behaviorArg?.getArgumentExpression()?.text?.substringAfterLast('.')
    // NORMAL = emit definition. NONE (explicit or default/missing) = suppress definition.
    return behaviorText != "NORMAL"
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
                valueMethod.invoke(ann) as? String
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
    val cached = resolveTopLevelPropertyReplaceReferencesCache[fqn]
    if (cached != null) return cached.orElse(null)
    val result = resolveTopLevelPropertyReplaceReferencesWithLiteralUncached(fqn)
    resolveTopLevelPropertyReplaceReferencesCache[fqn] = Optional.ofNullable(result)
    return result
}

private fun resolveTopLevelPropertyReplaceReferencesWithLiteralUncached(fqn: String): String? {
    val pkg = fqn.substringBeforeLast('.', "").ifEmpty { return null }
    val shortName = fqn.substringAfterLast('.')
    val getterName = "get${shortName.replaceFirstChar { it.uppercaseChar() }}"
    val annotationsMethodName = "$getterName\$annotations"

    val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader ?: return null

    // Enumerate all (non-inner, non-anonymous) class names in the package.
    // Two paths: URLClassLoader can be scanned directly; otherwise fall back to
    // the java.class.path system property (Gradle test worker uses AppClassLoader).
    val classesToCheck: List<String> =
        if (cl is URLClassLoader) {
            classpathClassesForPackage(cl, pkg)
        } else {
            val pkgSlash = if (pkg.isEmpty()) "" else pkg.replace('.', '/') + "/"
            val urls =
                System
                    .getProperty("java.class.path")
                    ?.split(JFile.pathSeparator)
                    ?.mapNotNull { runCatching { JFile(it).toURI().toURL() }.getOrNull() }
                    ?: emptyList()
            val result = mutableListOf<String>()
            for (url in urls) {
                val root = runCatching { JFile(url.toURI()) }.getOrNull() ?: continue
                if (root.isFile) {
                    runCatching {
                        JarFile(root).use { jar ->
                            jar
                                .entries()
                                .toList()
                                .filter { entry ->
                                    entry.name.startsWith(pkgSlash) &&
                                        entry.name.endsWith(".class") &&
                                        !entry.name.removePrefix(pkgSlash).contains('/') &&
                                        !entry.name.contains('$')
                                }.forEach { entry ->
                                    val simpleName = entry.name.removePrefix(pkgSlash).removeSuffix(".class")
                                    result.add(if (pkg.isEmpty()) simpleName else "$pkg.$simpleName")
                                }
                        }
                    }
                } else if (root.isDirectory) {
                    val pkgDir = if (pkg.isEmpty()) root else JFile(root, pkg.replace('.', '/'))
                    pkgDir
                        .listFiles { _, name -> name.endsWith(".class") && !name.contains('$') }
                        ?.forEach { f ->
                            val simpleName = f.name.removeSuffix(".class")
                            result.add(if (pkg.isEmpty()) simpleName else "$pkg.$simpleName")
                        }
                }
            }
            result
        }

    for (className in classesToCheck) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue

        val realGetter =
            runCatching {
                candidate.methods.firstOrNull { m ->
                    m.name == getterName &&
                        java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        m.parameterCount == 0
                }
            }.getOrNull()
        if (realGetter != null) {
            realGetter.replaceReferencesWithLiteralFromReflection()?.let { return it }

            val annotationsMethod =
                runCatching {
                    candidate.declaredMethods.firstOrNull { m ->
                        m.name == annotationsMethodName &&
                            java.lang.reflect.Modifier.isStatic(m.modifiers)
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
fun resolveNativeNameFromClasspath(
    className: String,
    memberName: String? = null,
    useSiteTarget: String? = null,
): String? {
    val key = Triple(className, memberName, useSiteTarget)
    val cached = resolveNativeNameFromClasspathCache[key]
    if (cached != null) return cached.orElse(null)
    val result = resolveNativeNameFromClasspathUncached(className, memberName, useSiteTarget)
    resolveNativeNameFromClasspathCache[key] = Optional.ofNullable(result)
    return result
}

private fun resolveNativeNameFromClasspathUncached(
    className: String,
    memberName: String? = null,
    useSiteTarget: String? = null,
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
        val methods = clazz.methods
        for (method in methods) {
            if (method.name == memberName || method.name.startsWith("$memberName-")) {
                method.nativeName(useSiteTarget)?.let { return it }
            }
        }

        // Try as a property (getter/setter)
        if (useSiteTarget == "get") {
            val getterName = "get" + memberName.replaceFirstChar { it.uppercase() }
            clazz.methods
                .find { it.name == getterName }
                ?.nativeName(useSiteTarget)
                ?.let { return it }
            // Kotlin Boolean properties use `isXxx()` not `getXxx()` as the JVM getter name.
            // Also handles properties whose name already starts with "is" (e.g. `isAlive` → `isAlive()`).
            val isGetterName =
                if (memberName.startsWith("is") && memberName.length > 2 &&
                    memberName[2].isUpperCase()
                ) {
                    memberName
                } else {
                    "is" + memberName.replaceFirstChar { it.uppercase() }
                }
            clazz.methods
                .find { it.name == isGetterName }
                ?.nativeName(useSiteTarget)
                ?.let { return it }
        } else if (useSiteTarget == "set") {
            val setterName = "set" + memberName.replaceFirstChar { it.uppercase() }
            clazz.methods
                .find { it.name == setterName }
                ?.nativeName(useSiteTarget)
                ?.let { return it }
        }

        // Fallback: check the field if it's a property
        try {
            val field = clazz.getDeclaredField(memberName)
            field.nativeName(useSiteTarget)?.let { return it }
        } catch (_: NoSuchFieldException) {
            // ignore
        }

        null
    } catch (_: Throwable) {
        null
    }
}

/**
 * Looks for a `@NativeName` annotation on a static method named [methodName] in the
 * compiled Kotlin `*Kt` class [ktClassName], where the first parameter's simple name
 * matches [receiverSimpleName].
 *
 * This is used to resolve `@NativeName` on extension functions defined in a JAR library
 * (e.g. `@NativeName("FindChild") operator fun Panel?.get(id: String)` compiled to a
 * static method in `PanoramaPanelKt`) when the receiver type belongs to a different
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
    for (method in clazz.declaredMethods) {
        if (method.name != methodName && !method.name.startsWith("$methodName-")) continue
        if (!java.lang.reflect.Modifier.isStatic(method.modifiers)) continue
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
        file.importDirectives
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
 * `@NativeName("CDOTA_CustomUIManager") val CustomUI: CustomUIManager` — where the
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
 * Returns `true` when [callee] is an explicitly imported name in [file] that
 * resolves to either a **Kotlin value/inline class** (has a static `constructor-impl`
 * method in its bytecode) or a **Kotlin typealias** (has no JVM class representation
 * at all).
 *
 * Both cases are transparent wrappers: the "constructor" call `Foo(arg)` should be
 * replaced by the unwrapped first argument `arg` in the target language.
 *
 * Returns `false` when [transpilerClassLoader] is not set, [callee] is not an
 * explicit import, or the class is a real instantiable class.
 */
fun isValueClassOrTypealias(
    callee: String,
    file: KtFile,
): Boolean {
    if (transpilerClassLoader.get() == null) return false
    val fqn = resolveFqn(callee, file) ?: return false
    // Cache keyed by fqn: the class structure is determined by the classpath, which
    // doesn't change during a dev session. The `isExplicitlyImported` check below
    // depends on the file, but for a given fqn the answer is the same across files.
    isValueClassByFqnCache[fqn]?.let { return it }
    val result =
        try {
            val cls = forName(fqn)
            if (cls != null) {
                cls.methods.any { m ->
                    m.name == "constructor-impl" &&
                        java.lang.reflect.Modifier
                            .isStatic(m.modifiers)
                }
            } else {
                // Class not found on the classpath.  Only treat it as a typealias when the callee
                // was explicitly imported — this prevents source-defined classes (Counter, Animal,
                // RuntimeException, etc.) from being mistakenly unwrapped to their single argument.
                val isExplicitlyImported =
                    file.importDirectives.any { importDirective ->
                        !importDirective.isAllUnder &&
                            importDirective.importedFqName?.shortName()?.asString() == callee
                    }
                if (!isExplicitlyImported) {
                    false
                } else {
                    forNameOrPropertyType(fqn) == null
                }
            }
        } catch (_: Throwable) {
            false
        }
    isValueClassByFqnCache[fqn] = result
    return result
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
fun resolveMethodReturnTypeFromClasspath(
    className: String,
    methodName: String,
): String? {
    val key = className to methodName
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
 * method in a file-level class (e.g. `PanoramaPanelKt`) rather than on the receiver class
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
    val urlClassLoader = cl as? URLClassLoader ?: return null
    val receiverClass = forName(receiverFqn) ?: return null
    for (className in classpathClassesForPackage(urlClassLoader, packageName)) {
        val candidate = runCatching { Class.forName(className, false, cl) }.getOrNull() ?: continue
        val method =
            candidate.methods.firstOrNull { m ->
                m.name == methodName &&
                    java.lang.reflect.Modifier.isStatic(m.modifiers) &&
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
 * Resolves a native name for a symbol, either from PSI or classpath.
 */
fun resolveNativeName(
    resolved: KtNamedDeclaration?,
    name: String,
    receiverFqn: String? = null,
    useSiteTarget: String? = null,
    file: org.jetbrains.kotlin.psi.KtFile? = null,
): String? {
    if (resolved != null) {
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
        } else if (resolved is KtNamedFunction || resolved is KtClass ||
            resolved is org.jetbrains.kotlin.psi.KtParameter
        ) {
            (resolved as? KtAnnotated)?.nativeName()?.let { return it }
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
        resolveNativeNameFromClasspath(receiverFqn, name, useSiteTarget)?.let { return it }

        // Extension function fallback: the receiverFqn might resolve to a top-level property
        // type (e.g. `panorama` → `DollarStatic`) and the `get`/`invoke` operator may be
        // defined as an extension in a *different* package (e.g. ktox-dota-lib's PanoramaPanelKt).
        // Scan *Kt classes in all packages imported by the consumer file.
        if (file != null) {
            val actualClass = runCatching { forNameOrPropertyType(receiverFqn) }.getOrNull()
            val receiverSimpleName = actualClass?.simpleName ?: receiverFqn.substringAfterLast('.')
            val cl = transpilerClassLoader.get() ?: Thread.currentThread().contextClassLoader
            if (cl is URLClassLoader) {
                for (importDir in file.importDirectives) {
                    val importFqn = importDir.importedFqName?.asString() ?: continue
                    val pkg =
                        if (importDir.isAllUnder) importFqn else importFqn.substringBeforeLast('.')
                    val ktClasses = classpathClassesForPackage(cl, pkg).filter { it.endsWith("Kt") }
                    for (ktClass in ktClasses) {
                        resolveExtensionNativeNameInKtClass(ktClass, name, receiverSimpleName, useSiteTarget)
                            ?.let { return it }
                    }
                }
            }
        }
    } else if (file != null) {
        // Fallback for top-level functions without receiver: resolve FQN and check classpath.
        val fqn = resolveFqn(name, file)
        if (fqn != null) {
            // Check if it's a top-level property first (common in Dota API, e.g. HeroList)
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
            if (cl is URLClassLoader) {
                val ktClasses = classpathClassesForPackage(cl, pkg).filter { it.endsWith("Kt") }
                for (fullKtClassName in ktClasses) {
                    resolveNativeNameFromClasspath(fullKtClassName, member, useSiteTarget)?.let { return it }
                }
            } else {
                // Fallback for non-URLClassLoader: use class.path system property.
                val pkgSlash = if (pkg.isEmpty()) "" else pkg.replace('.', '/') + "/"
                val urls =
                    System
                        .getProperty("java.class.path")
                        ?.split(JFile.pathSeparator)
                        ?.mapNotNull { runCatching { JFile(it).toURI().toURL() }.getOrNull() }
                        ?: emptyList()
                for (url in urls) {
                    val root = runCatching { JFile(url.toURI()) }.getOrNull() ?: continue
                    val classFiles =
                        if (root.isFile) {
                            runCatching {
                                JarFile(root).use { jar ->
                                    jar
                                        .entries()
                                        .toList()
                                        .filter {
                                            it.name.startsWith(pkgSlash) && it.name.endsWith("Kt.class") &&
                                                !it.name.removePrefix(pkgSlash).contains('/')
                                        }.map { entry ->
                                            val simpleName =
                                                entry.name
                                                    .removePrefix(
                                                        pkgSlash,
                                                    ).removeSuffix(".class")
                                            if (pkg.isEmpty()) simpleName else "$pkg.$simpleName"
                                        }
                                }
                            }.getOrDefault(emptyList())
                        } else if (root.isDirectory) {
                            val pkgDir = if (pkg.isEmpty()) root else JFile(root, pkg.replace('.', '/'))
                            pkgDir
                                .listFiles { _, name -> name.endsWith("Kt.class") }
                                ?.map { f ->
                                    val simpleName = f.name.removeSuffix(".class")
                                    if (pkg.isEmpty()) simpleName else "$pkg.$simpleName"
                                } ?: emptyList()
                        } else {
                            emptyList()
                        }
                    for (fullKtClassName in classFiles) {
                        resolveNativeNameFromClasspath(
                            fullKtClassName,
                            member,
                            useSiteTarget,
                        )?.let { return it }
                    }
                }
            }
        }
    }

    // Last-resort fallback: scan all explicit (non-star) imports as candidate receiver types.
    // This handles cases where the receiver type cannot be resolved from local scope (e.g.
    // `it.prop` where `it` is an undefined or ambiguous name), yet the property carries a
    // @NativeName annotation on a directly imported class.  We also reach this when
    // receiverFqn was a best-guess identifier that failed the classpath lookup.
    // We return the first matching NativeName found across all imported class types.
    if (file != null) {
        for (importDirective in file.importDirectives) {
            if (importDirective.isAllUnder) continue
            val importedFqn = importDirective.importedFqName?.asString() ?: continue
            // Skip if we already tried this exact FQN as receiverFqn above.
            if (importedFqn == receiverFqn) continue
            resolveNativeNameFromClasspath(importedFqn, name, useSiteTarget)?.let { return it }
        }
    }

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
    val nativeName = resolveNativeName(resolved, name, receiverFqn, target, file)

    if (nativeName != null) {
        // If it's a @get:NativeName("Bla()") or similar, it's definitely a function call
        if (nativeName.endsWith("()")) {
            return PropertyAccessInfo(nativeName.removeSuffix("()"), true)
        }
        // When resolved from classpath (resolved == null), reflected AnnotatedElement.nativeName
        // ignores use-site target, so both the get-targeted and general queries return the same
        // name — but the property is always accessed via a getter/setter method call.
        // For PSI-resolved symbols we can distinguish @get:NativeName from @NativeName by
        // comparing the targeted result against the un-targeted result.
        if (resolved == null) {
            return PropertyAccessInfo(nativeName, true)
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
        val hasAccessorBody = if (isSetter) {
            resolved.setter?.bodyExpression != null
        } else {
            resolved.getter?.bodyExpression != null
        }
        if (hasAccessorBody) {
            val prefix = if (isSetter) "set" else "get"
            return PropertyAccessInfo(
                "$prefix${name.replaceFirstChar { it.uppercaseChar() }}",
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
 * Returns the value of a string argument from the annotation entry at the given index.
 */
fun stringArgument(
    entry: KtAnnotationEntry,
    index: Int,
): String? {
    val arg = entry.valueArguments.getOrNull(index) ?: return null
    val expression = arg.getArgumentExpression()
    if (expression is KtStringTemplateExpression) {
        return expression.entries.firstOrNull()?.text
    }
    return null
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
    for (import in file.importDirectives) {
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
    for (import in file.importDirectives) {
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
    existsOnClasspathCache[fqn]?.let { return it }
    val result = existsOnClasspathUncached(fqn)
    existsOnClasspathCache[fqn] = result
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
    val ktClasses: List<String> =
        if (cl is URLClassLoader) {
            classpathClassesForPackage(cl, pkg).filter { it.endsWith("Kt") }
        } else {
            val pkgSlash = if (pkg.isEmpty()) "" else pkg.replace('.', '/') + "/"
            val urls =
                System
                    .getProperty("java.class.path")
                    ?.split(JFile.pathSeparator)
                    ?.mapNotNull { runCatching { JFile(it).toURI().toURL() }.getOrNull() }
                    ?: emptyList()
            urls.flatMap { url ->
                val root = runCatching { JFile(url.toURI()) }.getOrNull() ?: return@flatMap emptyList()
                if (root.isFile) {
                    runCatching {
                        JarFile(root).use { jar ->
                            jar
                                .entries()
                                .toList()
                                .filter {
                                    it.name.startsWith(pkgSlash) && it.name.endsWith("Kt.class") &&
                                        !it.name.removePrefix(pkgSlash).contains('/')
                                }.map { entry ->
                                    val simpleName = entry.name.removePrefix(pkgSlash).removeSuffix(".class")
                                    if (pkg.isEmpty()) simpleName else "$pkg.$simpleName"
                                }
                        }
                    }.getOrDefault(emptyList())
                } else if (root.isDirectory) {
                    val pkgDir = if (pkg.isEmpty()) root else JFile(root, pkg.replace('.', '/'))
                    pkgDir
                        .listFiles { _, name -> name.endsWith("Kt.class") }
                        ?.map { f ->
                            val simpleName = f.name.removeSuffix(".class")
                            if (pkg.isEmpty()) simpleName else "$pkg.$simpleName"
                        } ?: emptyList()
                } else {
                    emptyList()
                }
            }
        }

    for (fullKtClassName in ktClasses) {
        val clazz = forName(fullKtClassName) ?: continue
        if (clazz.methods.any {
                it.name == member || it.name.startsWith("$member-") ||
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
    val argExpression = (named ?: entry.valueArguments.getOrNull(position)
        ?.takeIf { it.getArgumentName() == null })
        ?.getArgumentExpression() ?: return null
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
