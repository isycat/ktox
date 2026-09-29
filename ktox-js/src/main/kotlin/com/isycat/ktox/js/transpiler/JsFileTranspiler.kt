package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtFileTranspiler
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.TranspilerWriter
import com.isycat.ktox.core.collectOperatorOverloadClasses
import com.isycat.ktox.core.declaredExtensionOverloadSuffix
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.js.JsEnvConfig
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import kotlin.reflect.KClass

/**
 * Transpiles all top-level declarations in a [KtFile] to JavaScript, writing output
 * to an internal [JsWriter] and returning the result via [transpile].
 *
 * This is the base class for all JS sub-targets.  Sub-targets (e.g. [com.isycat.ktox.js.targets.v8.V8JsFileTranspiler])
 * override [moduleSystem] and [skipImportPackages] to customise output for their environment.
 *
 * @param skipImportPackages import FQN prefixes that should NOT generate an import statement.
 * @param rootNamespace package prefix stripped from import paths.
 * @param symbolIndex project-wide map from declaration FQN to relative module path.
 * @param envConfig JS environment configuration (print functions, optional chaining, etc.).
 */
open class JsFileTranspiler(
    file: KtFile,
    protected open val skipImportPackages: Set<String> = DEFAULT_SKIP_IMPORT_PACKAGES,
    protected val rootNamespace: String = "",
    protected val symbolIndex: Map<String, String> = emptyMap(),
    allFiles: List<KtFile> = listOf(file),
    val envConfig: JsEnvConfig = JsEnvConfig(),
    failOnUnsupported: Boolean = true,
) : KtFileTranspiler(file, allFiles, failOnUnsupported, symbolIndex) {
    override val reservedTopLevelNames: Set<String>
        get() = KotlinMetadata.JS_RESERVED_NAMES

    internal val writer = JsWriter()

    /** The module system to use when emitting imports.  Defaults to ESModules. */
    open val moduleSystem: JsModuleSystem = JsModuleSystem.ESModules

    /**
     * Default set of import FQN prefixes that are skipped when generating import statements.
     * Covers the Kotlin / Java standard libraries and the ktox annotation library.
     */
    protected open val defaultSkipImportPackages: Set<String> = DEFAULT_SKIP_IMPORT_PACKAGES

    // Visibility-WIDE (#129): an operator class is usable from any file.
    override val operatorOverloadClasses by lazy { visibleOperatorOverloadClasses() }

    /** True when the file imports kotlin.random - gates the Random -> Math.random mapping. */
    val usesKotlinRandom: Boolean by lazy {
        file.importDirectives.any { it.importedFqName?.asString()?.startsWith("kotlin.random") == true }
    }

    // Convenience accessors so expression transpiler code can read these directly.
    val printlnFunctionName: String get() = envConfig.printlnFunctionName
    val printFunctionName: String get() = envConfig.printFunctionName
    val useOptionalChaining: Boolean get() = envConfig.useOptionalChaining

    /**
     * Extension functions declared in this file: Kotlin name → scoped JS function name.
     *
     * Functions annotated with `@NativeName` are excluded from this map regardless of
     * [TranspileBehavior].  Both NONE and NORMAL must rename call-site references the same
     * way: core's [resolveCallNativeName] finds the PSI `@NativeName` annotation and routes
     * the call to `receiver.NativeName(args)` — method-style with the native name.
     *
     * The only difference between behaviors is whether a definition is emitted:
     * - NONE  → definition suppressed; call sites route via [resolveCallNativeName]
     * - NORMAL → definition emitted (with the native name); call sites also route via [resolveCallNativeName]
     *
     * Unannotated extension functions are included with a scoped name built from the Kotlin name.
     */
    internal val extensionFunctions: Map<String, String> by lazy { collectExtensionFunctions() }

    /**
     * Extension names visible on SEVERAL receiver types whose scoped JS names differ — such a
     * name can't route by simple name; the call site picks by the receiver's inferred type
     * (pocket2 KTOX-ISSUES #16). Values pair the receiver's base type with the scoped JS name.
     */
    internal val ambiguousExtensionFunctions: Map<String, List<Pair<String, String>>> by lazy {
        extensionFunctionRouting.second
    }

    private val extensionFunctionRouting: Pair<Map<String, String>, Map<String, List<Pair<String, String>>>> by lazy {
        val candidates = LinkedHashMap<String, MutableList<Pair<String, String>>>()
        // Every extension VISIBLE to this file routes — own declarations, same-package files,
        // imports. Scanning only this file made cross-file extension calls silently emit
        // method dispatch (KTOX-ISSUES #16).
        for (func in visibleTopLevelExtensions().filterIsInstance<KtNamedFunction>()) {
            val receiverTypeRef = func.receiverTypeReference ?: continue
            val kotlinName = func.name ?: continue
            // @NativeName extension functions are excluded from the routing map regardless of
            // behavior — call sites route to receiver.NativeName() via resolveCallNativeName.
            if (func.declaredNativeName() != null) continue
            // Alias-EXPANDED receiver text (#127): the face name and routing base must match
            // what a consumer derives from the COMPILED signature.
            val receiverText = resolvedReceiverBaseText(receiverTypeRef)
            val baseType = receiverText.substringBefore('<').substringBefore('?').trim()
            val jsName = scopedExtensionFunctionName(receiverText, kotlinName)
            candidates.getOrPut(kotlinName) { mutableListOf() }.add(baseType to jsName)
        }
        // CLASSPATH extensions (Maven-distributed ktox libraries bundle their scoped
        // `Receiver_N_ext_<name>` functions in the transpiled JS): route imported jar
        // extensions exactly like source ones (KTOX-ISSUES #16, jar parity).
        for ((name, receiverFqn) in com.isycat.ktox.core.classpathExtensionFunctions(file)) {
            val receiverSimple = receiverFqn.substringAfterLast('.')
            candidates
                .getOrPut(name) { mutableListOf() }
                .add(receiverSimple to scopedExtensionFunctionName(receiverSimple, name))
        }
        val unambiguous = LinkedHashMap<String, String>()
        val ambiguous = LinkedHashMap<String, List<Pair<String, String>>>()
        for ((name, list) in candidates) {
            val distinct = list.distinct()
            val single = distinct.singleOrNull()
            if (single != null) unambiguous[name] = single.second else ambiguous[name] = distinct
        }
        unambiguous to ambiguous
    }

    private fun collectExtensionFunctions(): Map<String, String> = extensionFunctionRouting.first

    /**
     * Extension PROPERTIES on a Kotlin builtin receiver (`val String.shout`), name → the free
     * getter they emit (`String_N_ext_shout`). Core names no free face for a builtin receiver —
     * the prefix is each language's own — so the read routing is this emitter's, exactly as it
     * is for the builtin-receiver extension FUNCTIONS above (lua: `string_shout`).
     */
    internal val primitiveExtensionProperties: Map<String, String> by lazy {
        val routes = LinkedHashMap<String, String>()
        for (prop in visibleTopLevelExtensions().filterIsInstance<KtProperty>()) {
            val receiverTypeRef = prop.receiverTypeReference ?: continue
            val name = prop.name ?: continue
            if (prop.declaredNativeName() != null) continue
            val base = resolvedReceiverBaseText(receiverTypeRef).substringBefore('<').substringBefore('?').trim()
            if (base !in com.isycat.ktox.core.KotlinMetadata.KOTLIN_BUILTIN_TYPES) continue
            routes[name] = scopedExtensionFunctionName(base, name)
        }
        routes
    }

    private fun makeExpression(ownerClass: KtClassOrObject?): JsExpressionTranspiler =
        JsExpressionTranspiler(writer, ownerClass, this)

    override fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext =
        JsTranspilerContext(writer, makeExpression(ownerClass), this)

    override val transpilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>> by lazy {
        mapOf(
            KtClassTranspiler::class to JsClassTranspiler,
            KtObjectTranspiler::class to JsObjectTranspiler,
            KtFunctionTranspiler::class to JsFunctionTranspiler,
            KtPropertyTranspiler::class to JsPropertyTranspiler,
            KtExpressionTranspiler::class to makeExpression(null),
            KtBinaryExpressionTranspiler::class to JsBinaryExpressionTranspiler(),
            KtWhenTranspiler::class to JsWhenTranspiler,
        )
    }

    override val emissionLanguage: String get() = "js"

    override val emissionDialect: String
        get() =
            when (moduleSystem) {
                JsModuleSystem.ESModules -> "module"
                JsModuleSystem.CommonJS -> "commonjs"
                JsModuleSystem.AMD -> "amd"
                JsModuleSystem.None -> "script"
            }

    override fun emitFile(): TranspileResult {
        transpileFile()
        val content = writer.toString()
        val sparse = writer.sparseMapping
        val totalLines = writer.lineCount
        val sparseMap = sparse.toMap()
        val dense = mutableListOf<Pair<Int, Int>>()
        var last = 0
        for (i in 1..totalLines) {
            val mapped = sparseMap[i] ?: last
            dense.add(i to mapped)
            if (sparseMap[i] != null) last = mapped
        }
        return TranspileResult(content, dense)
    }

    private fun transpileFile() {
        val pkg = file.packageFqName.asString()
        if (pkg.isNotEmpty()) {
            writer.line("// package: $pkg")
            writer.line()
        }

        emitImports()

        // Core's load order: a declaration whose load-time code reads one declared after it follows what it reads, since a
        // class read before its declaration is a ReferenceError (KtoxLoadOrder).
        for (declaration in com.isycat.ktox.core.KtoxLoadOrder.order(file.declarations)) {
            transpileElement(declaration)
        }

        // Inline-script V8 has no module system and no load callback of its own, so a top-level
        // `fun main()` is auto-invoked when the script loads (mirroring the Lua target and how
        // consumers run init from a top-level script included by their host manifest).
        if (autoCallMain && hasMain) {
            writer.line()
            writer.line("// Auto-generated call to main()")
            writer.line("main();")
        }
    }

    /** When true, emit a top-level `main();` call if the file declares `fun main()`. */
    protected open val autoCallMain: Boolean get() = false

    /**
     * Emits import statements for each imported symbol, according to [moduleSystem].
     * Does nothing for [JsModuleSystem.None] (inline scripts).
     */
    private fun emitImports() {
        if (moduleSystem == JsModuleSystem.None) return

        val included = mutableSetOf<String>()
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            // Symbol-index entries are library sources that have real output files.
            // They must always emit an import, even if their FQN falls inside a
            // skip-package prefix (e.g. a library function under a skipped package).
            val indexedPath = symbolIndex[fqn]
            if (indexedPath == null &&
                (skipImportPackages.any { fqn.startsWith(it) } ||
                    defaultSkipImportPackages.any { fqn.startsWith(it) })
            ) {
                continue
            }

            val rawPath =
                indexedPath ?: run {
                    val p = fqn.replace('.', '/')
                    if (rootNamespace.isNotEmpty()) {
                        val prefix = rootNamespace.replace('.', '/') + "/"
                        if (p.startsWith(prefix)) p.removePrefix(prefix) else p
                    } else {
                        p
                    }
                }
            val jsPath = if (rawPath.endsWith(".js")) rawPath else "$rawPath.js"
            if (!included.add(jsPath)) continue

            val shortName = fqn.substringAfterLast('.')
            when (moduleSystem) {
                JsModuleSystem.ESModules -> writer.line("import { $shortName } from \"./$jsPath\";")
                JsModuleSystem.CommonJS -> writer.line("const { $shortName } = require(\"./$jsPath\");")
                JsModuleSystem.AMD -> writer.line("// AMD import: $jsPath")
                JsModuleSystem.None -> Unit
            }
        }
        if (included.isNotEmpty()) writer.line()

        // The runtime, for its side effect: ktox_lib.js publishes its helpers on globalThis, and a
        // call site renders a BARE `ktox_deepEquals(…)` that a named import could not satisfy
        // without knowing, per file, which helpers the emitters happened to render. Panorama needs
        // no line at all — it has no module system, and a declaration there is already a global.
        if (moduleSystem != JsModuleSystem.None) {
            when (moduleSystem) {
                JsModuleSystem.ESModules -> writer.line("import \"./ktox_lib.js\";")
                JsModuleSystem.CommonJS -> writer.line("require(\"./ktox_lib.js\");")
                JsModuleSystem.AMD -> writer.line("// AMD: require ktox_lib.js before use")
                JsModuleSystem.None -> Unit
            }
            writer.line()
        }

        // The sequence library import. Kotlin sequences have no import directive to key off, so the
        // roots are found by a PSI walk over the call expressions — the same predicate LuaFileTranspiler
        // uses.
        //
        // This was a TEXT scan for the literal `.asSequence()`, which missed `sequenceOf(…)`,
        // `emptySequence()` and `generateSequence(…)` entirely: the body referenced `KtoxSequence.of(…)`
        // with NO import line above it — `ReferenceError: KtoxSequence is not defined` at load. The
        // asSequence spelling DID emit the import, which is what kept the gap invisible.
        if (moduleSystem != JsModuleSystem.None && usesSequenceRuntime(file)) {
            when (moduleSystem) {
                JsModuleSystem.ESModules ->
                    writer.line(
                        "import { KtoxSequence, ktox_generateSequence } from \"./ktox_sequence.js\";",
                    )
                JsModuleSystem.CommonJS ->
                    writer.line(
                        "const { KtoxSequence, ktox_generateSequence } = require(\"./ktox_sequence.js\");",
                    )
                JsModuleSystem.AMD -> writer.line("// AMD: require ktox_sequence.js before use")
                JsModuleSystem.None -> Unit
            }
            writer.line()
        }
    }

    /**
     * Whether [file] contains any call that produces a `Sequence` — the roots
     * [com.isycat.ktox.core.KotlinMetadata.SEQUENCE_CONSTRUCTORS] names, plus `asSequence`.
     *
     * ONE predicate, so the import emission and the runtime-library list cannot disagree about which
     * files need `ktox_sequence.js`.
     */
    private fun usesSequenceRuntime(file: org.jetbrains.kotlin.psi.KtFile): Boolean =
        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
            .findChildrenOfType(file, org.jetbrains.kotlin.psi.KtCallExpression::class.java)
            .any { call ->
                val name =
                    (call.calleeExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)
                        ?.getReferencedName()
                name == "asSequence" || name in com.isycat.ktox.core.KotlinMetadata.SEQUENCE_CONSTRUCTORS
            }

    /**
     * Maps a Kotlin type string to a JS type comment string (used in JSDoc annotations).
     * Since JS has no static types, this is only emitted as documentation.
     */
    fun mapType(kotlinType: String): String = kotlinTypeToJs(kotlinType)

    /**
     * The object members whose initializer [JsObjectTranspiler] deferred to `__ktoxInit__` (it reads a sibling):
     * their field is already in the literal as null, so the property emitter defines only their accessors.
     */
    var deferredObjectInitializers: Set<org.jetbrains.kotlin.psi.KtProperty> = emptySet()

    inner class JsTranspilerContext(
        override val writer: TranspilerWriter,
        override val expressionTranspiler: JsExpressionTranspiler,
        val fileTranspiler: JsFileTranspiler,
    ) : TranspilerContext {
        override val hasMain: Boolean get() = fileTranspiler.hasMain

        override fun expression(element: KtElement?): String {
            if (element == null) return ""
            val expr = element as? KtExpression ?: return ""
            return expressionTranspiler.asExpression(expr, this)
        }

        override fun transpileDefault(element: KtElement) = fileTranspiler.transpileElement(element)

        override var objectMembersEmitClassStyle: Boolean
            get() = fileTranspiler.objectMembersEmitClassStyle
            set(value) {
                fileTranspiler.objectMembersEmitClassStyle = value
            }

        override fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? =
            fileTranspiler.getTranspiler(transpilerClass)

        override fun findClassTranspilerOverride(callee: String): KtClassTranspiler? =
            fileTranspiler.findClassTranspilerOverride(callee)

        override fun makeInner(
            writer: TranspilerWriter,
            expressionTranspiler: KtExpressionTranspiler,
        ): TranspilerContext =
            JsTranspilerContext(
                writer,
                expressionTranspiler as? JsExpressionTranspiler ?: this.expressionTranspiler,
                fileTranspiler,
            )
    }

    companion object {
        /**
         * Default set of import FQN prefixes that are skipped when generating import statements.
         * Covers the Kotlin / Java standard libraries and the ktox annotation library.
         */
        val DEFAULT_SKIP_IMPORT_PACKAGES: Set<String> =
            setOf(
                "kotlin.",
                "kotlinx.",
                "java.",
                "javax.",
                "com.isycat.ktox.",
            )

        private val KOTLIN_TYPE_TO_JS: Map<String, String> =
            mapOf(
                "Int" to "number",
                "Long" to "number",
                "Short" to "number",
                "Byte" to "number",
                "UInt" to "number",
                "ULong" to "number",
                "UShort" to "number",
                "UByte" to "number",
                "Float" to "number",
                "Double" to "number",
                "Boolean" to "boolean",
                "Char" to "string",
                "String" to "string",
                "Unit" to "void",
                "Any" to "any",
                "Nothing" to "never",
                "Number" to "number",
                "List" to "Array",
                "MutableList" to "Array",
                "ArrayList" to "Array",
                "ArrayDeque" to "Array",
                "Set" to "Set",
                "MutableSet" to "Set",
                "Map" to "Map",
                "MutableMap" to "Map",
            )

        fun kotlinTypeToJs(kotlinType: String): String {
            val t = kotlinType.trim()
            if (t.endsWith("?")) return "${kotlinTypeToJs(t.dropLast(1))} | null | undefined"
            val angleBracket = t.indexOf('<')
            if (angleBracket > 0 && t.endsWith('>')) {
                val baseName = t.substring(0, angleBracket).trim()
                val jsBase = KOTLIN_TYPE_TO_JS[baseName] ?: baseName
                return "$jsBase<${t.substring(angleBracket + 1, t.length - 1)}>"
            }
            return KOTLIN_TYPE_TO_JS[t] ?: t
        }

        /**
         * Builds the scoped JS name for an extension function, e.g.
         * `Panel?.get` → `Panel_N_ext_get`.
         *
         * Sanitisation steps applied to the receiver type text:
         * 1. Generic type parameters (everything from `<` onwards) are stripped — e.g.
         *    `List<String>` becomes `List`.
         * 2. Nullable markers (`?`) are removed.
         * 3. Any remaining characters that are not valid in a JS identifier (i.e. not
         *    `[A-Za-z0-9_]`) are replaced with `_`.  For the common case this is a no-op;
         *    it guards against unusual receiver types that contain spaces or punctuation.
         */
        /**
         * The name a top-level extension function without a `@NativeName` is DECLARED under: its receiver's scope, its
         * Kotlin name and core's overload suffix. One spelling for the declaration and for whatever names it elsewhere.
         */
        fun declaredExtensionFunctionName(element: org.jetbrains.kotlin.psi.KtNamedFunction): String {
            val receiver = checkNotNull(element.receiverTypeReference) { "${element.name} is not an extension" }
            return scopedExtensionFunctionName(resolvedReceiverBaseText(receiver), element.name.orEmpty()) +
                element.declaredExtensionOverloadSuffix()
        }

        fun scopedExtensionFunctionName(receiverTypeText: String, kotlinName: String): String {
            val sanitizedReceiver =
                receiverTypeText
                    .substringBefore("<")
                    .replace("?", "")
                    .trim()
                    .replace(Regex("[^A-Za-z0-9_]"), "_")
            return "${sanitizedReceiver}_N_ext_$kotlinName"
        }

        /**
         * The receiver base text to NAME an extension's free face with: the oracle-resolved
         * type with typealiases EXPANDED (`VectorWeak` → `List`), falling back to the raw
         * reference text when analysis is unavailable. Consumers route through the COMPILED
         * receiver (aliases erased), so the declaration must be named from the expansion —
         * naming it from the alias text left every call site pointing at a function that
         * was never defined (#127).
         */
        fun resolvedReceiverBaseText(receiverTypeRef: org.jetbrains.kotlin.psi.KtTypeReference): String =
            com.isycat.ktox.core.KtoxAnalysis
                .typeFqnOfTypeReference(receiverTypeRef)
                ?.removeSuffix("?")
                ?.substringAfterLast('.')
                ?: receiverTypeRef.text
    }
}

/**
 * Represents the JavaScript module system to use when emitting imports.
 *
 * - [None]: No module system (inline scripts for embedded engines).
 * - [CommonJS]: `require()` / `module.exports` (Node.js legacy).
 * - [ESModules]: `import` / `export` (modern JS).
 * - [AMD]: `define()` / `require()` (legacy browser bundlers).
 */
enum class JsModuleSystem {
    /** Inline scripts — no import/export (embedded-engine UIs). */
    None,

    /** CommonJS — `require()` / `module.exports` (Node.js). */
    CommonJS,

    /** ES Modules — `import` / `export` (modern JS). */
    ESModules,

    /** AMD — `define()` / `require()` (legacy browser bundlers). */
    AMD,
}
