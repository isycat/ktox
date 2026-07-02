package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.*
import java.lang.reflect.Method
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
    /**
     * Import/package-naive FQN resolution: an explicit import ending in `.shortName` wins, else the
     * file's package prefixes it. (The classpath-aware variant lives in AnnotationUtil.resolveFqn; this
     * one intentionally keeps the historic symbol-lookup semantics.)
     */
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
        val symbols = resolveSymbols(name)
        if (symbols.isEmpty()) return resolveSymbol(name)
        if (receiverFqn == null) return symbols.first()
        val receiverSimple = receiverFqn.substringAfterLast('.').substringBefore('<').trimEnd('?')
        symbols.firstOrNull { it.enclosingClassSimpleName() == receiverSimple }?.let { return it }
        symbols.firstOrNull { it.enclosingClassSimpleName() == null }?.let { return it }
        if (forNameOrPropertyType(receiverFqn) != null) return null
        return symbols.first()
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
}
