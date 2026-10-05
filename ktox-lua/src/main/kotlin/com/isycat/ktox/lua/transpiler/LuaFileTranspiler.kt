package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.externRequiredOwners
import com.isycat.ktox.core.supertypeSimpleNames
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtFileTranspiler
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.TranspilerWriter
import com.isycat.ktox.core.collectOperatorOverloadClasses
import com.isycat.ktox.core.classpathExtensionFunctions
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.varargHoldsNulls
import com.isycat.ktox.core.extensionFreeReceiverPrefix
import com.isycat.ktox.core.extensionFreeSetterName
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler.Companion.DEFAULT_SKIP_REQUIRE_PACKAGES
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler.Companion.KOTLIN_PRIMITIVE_RECEIVER_TYPES
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import com.isycat.ktox.core.sourceCalleeName
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import kotlin.reflect.KClass

/**
 * Transpiles all top-level declarations in a [org.jetbrains.kotlin.psi.KtFile] to Lua, writing output
 * to an internal [LuaWriter] and returning the result via [transpile].
 *
 * @param skipRequirePackages import FQN prefixes that should NOT generate a
 *   `require()` call (e.g. stdlib, annotation-only libraries).
 *   Defaults to [DEFAULT_SKIP_REQUIRE_PACKAGES].
 * @param rootNamespace package prefix that is stripped from `require()` paths,
 *   producing shorter relative paths. Empty string means no stripping.
 *   E.g., with `"com.isycat.pocket"`, the import `com.isycat.pocket.utils.Foo`
 *   becomes `require("utils/Foo")` instead of `require("com/isycat/pocket/utils/Foo")`.
 */
class LuaFileTranspiler(
    file: KtFile,
    private val skipRequirePackages: Set<String> = DEFAULT_SKIP_REQUIRE_PACKAGES,
    private val rootNamespace: String = "",
    private val symbolIndex: Map<String, String> = emptyMap(),
    private val kotlinRelativePath: String = file.name,
    allFiles: List<KtFile> = listOf(file),
    /**
     * Optional timing sink. When non-null, each sub-step inside [doTranspile] emits a
     * line of the form `"  step = Nms"` so callers can see where time is actually spent.
     * All messages are indented with six spaces to nest visually under the outer
     * `LuaFileTranspiler = Xms` line already emitted by [KotlinToLuaWatchSession].
     */
    private val logger: ((String) -> Unit)? = null,
    /**
     * When `true` (the default), LuaLS type annotation comments (e.g. `---@class`,
     * `---@field`, `---@param`, `---@return`, `---@alias`) are emitted immediately
     * before each declaration in the generated Lua output.
     *
     * Set to `false` to produce plain Lua without any LuaLS annotations (useful for CI
     * environments where the annotations are not consumed).
     */
    val emitLuaLsAnnotations: Boolean = true,
    failOnUnsupported: Boolean = true,
    /**
     * Target Lua language version, selecting how integer bitwise operators are emitted.
     * Read by [LuaBinaryExpressionTranspiler] (via the expression transpiler's `fileTranspiler`).
     * Defaults to [LuaVersion.LUA_5_1] (LuaJIT-safe `bit` library form).
     */
    val luaVersion: LuaVersion = LuaVersion.LUA_5_1,
) : KtFileTranspiler(file, allFiles, failOnUnsupported, symbolIndex) {
    override val reservedTopLevelNames: Set<String>
        get() = KotlinMetadata.LUA_RESERVED_NAMES

    private val extensionFunctions by lazy { collectExtensionFunctions() }
    private val extensionProperties by lazy { collectExtensionProperties() }
    private val classExtensionProperties by lazy { collectClassExtensionProperties() }
    private val staticReceivers by lazy { collectStaticReceivers() }
    private val staticObjectTypes by lazy { collectObjectSingletonNames(includeInstanceLike = false) }
    // Visibility-WIDE (#129): an operator class is usable from any file.
    override val operatorOverloadClasses by lazy { visibleOperatorOverloadClasses() }

    // Use the centralized core map instead of a local re-scan.
    private val replacements get() = replaceReferencesMap
    private val stdlibMappings by lazy { collectStdlibMappings() }

    override fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext =
        LuaTranspilerContext(writer, makeExpression(ownerClass), this)

    override val transpilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>> by lazy {
        mapOf<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>(
            KtClassTranspiler::class to LuaClassTranspiler,
            KtObjectTranspiler::class to LuaObjectTranspiler,
            KtFunctionTranspiler::class to LuaFunctionTranspiler,
            KtPropertyTranspiler::class to LuaPropertyTranspiler,
            KtExpressionTranspiler::class to makeExpression(null),
            KtBinaryExpressionTranspiler::class to LuaBinaryExpressionTranspiler(),
            KtWhenTranspiler::class to LuaWhenTranspiler,
        )
    }

    override fun onUnsupportedElement(element: KtElement) {
        if (element is KtDeclaration) {
            if (failOnUnsupported) {
                throw KtoxUnsupportedException.forElement(element)
            }
            val name = (element as? KtNamedDeclaration)?.name ?: "?"
            writer.line(
                "error(\"ktox: unsupported declaration (${element::class.simpleName}): $name\")",
            )
        }
    }

    /**
     * Default set of import FQN prefixes that are **always** skipped when generating
     * `require()` calls, regardless of the caller-supplied [skipRequirePackages].
     * Covers the Kotlin / Java standard libraries and the ktox annotation library.
     *
     * Checked in addition to — not instead of — [skipRequirePackages] so that Gradle
     * property wiring can never accidentally suppress these defaults.
     *
     * Symbol-index entries (library sources with real output files) are never filtered
     * out by either list; see [emitRequires] for details.
     */
    protected open val defaultSkipRequirePackages: Set<String> = DEFAULT_SKIP_REQUIRE_PACKAGES

    companion object {
        /**
         * Default set of import FQN prefixes that are skipped when generating
         * `require()` calls. Covers the Kotlin / Java standard libraries and
         * the ktox annotation library.
         */
        val DEFAULT_SKIP_REQUIRE_PACKAGES: Set<String> =
            setOf(
                "kotlin.",
                "java.",
                "javax.",
                "kotlinx.",
                "com.isycat.ktox.",
            )

        /**
         * Placeholder emitted by [emitRequires] immediately after `require("ktox-lib")`.
         * After full transpilation the dense source mapping is available and this token
         * is replaced in-place with the real `ktox_sourcemap_traceback(...)` call.
         * Uses Lua long-comment syntax so the file remains valid Lua even if replacement fails.
         */
        const val SOURCEMAP_PLACEHOLDER = "--[[SOURCEMAP_PLACEHOLDER]]"

        /** A module the file's own lua requires (`ktox_require("ktox_math")`). */
        private val REQUIRED_MODULE = Regex("""ktox_require\("([A-Za-z0-9_/]+)"\)""")

        /** A reference to a companion module's global (`ktox_math.NaN`, `ktox_random_new(...)`), by the module's name. */
        private val COMPANION_MODULE_REFERENCE = Regex("""\b(ktox_math|ktox_random|ktox_uuid|ktox_time|ktox_datetime)[._:]""")

        /**
         * The FQN segment Kotlin gives an unnamed companion. It can never name a module, so an
         * import that carries it is truncated there before a require path is built from the name.
         */
        private const val COMPANION_SEGMENT = "Companion"

        /**
         * Kotlin types that are considered "primitive-ish" in Lua (strings, numbers,
         * booleans, tables).  Extension functions/properties whose receiver is one of
         * these types are emitted as global Lua functions with a `type_` prefix
         * (e.g. `fun String.wordCount` -> `function string_wordCount(self)`).
         *
         * Extension functions/properties whose receiver is NOT in this set are
         * treated as user-defined class extensions and emitted as class methods
         * using colon syntax (e.g. `fun CoolCat.printName` -> `function CoolCat:printName()`).
         */
        val KOTLIN_PRIMITIVE_RECEIVER_TYPES: Set<String> = KotlinMetadata.KOTLIN_BUILTIN_TYPES

        /**
         * Returns the Lua function-name prefix for an extension on [receiverTypeText],
         * or `null` when the receiver is a user-defined (non-primitive) class.
         *
         * The base type name (stripping generic parameters and nullability) is
         * lower-cased to match Lua naming conventions, e.g.:
         *   `"String"` -> `"string"`,  `"List<Int>"` -> `"list"`.
         */
        internal fun luaExtensionPrefix(receiverTypeText: String): String? {
            val base = receiverTypeText.substringBefore("<").substringBefore("?").trim()
            return if (base in KOTLIN_PRIMITIVE_RECEIVER_TYPES) base.lowercase() else null
        }

        /**
         * Maps Kotlin Duration instance property names to their ktox_time Lua equivalents.
         * Used by [collectStdlibMappings] to populate [extensionProperties] when
         * kotlin.time is imported.
         */
        val DURATION_PROPERTY_MAPPINGS: Map<String, String> =
            mapOf(
                "inWholeNanoseconds" to "ktox_time.Duration.inWholeNanoseconds",
                "inWholeMicroseconds" to "ktox_time.Duration.inWholeMicroseconds",
                "inWholeMilliseconds" to "ktox_time.Duration.inWholeMilliseconds",
                "inWholeSeconds" to "ktox_time.Duration.inWholeSeconds",
                "inWholeMinutes" to "ktox_time.Duration.inWholeMinutes",
                "inWholeHours" to "ktox_time.Duration.inWholeHours",
                "inWholeDays" to "ktox_time.Duration.inWholeDays",
                "inSeconds" to "ktox_time.Duration.inSeconds",
            )

        /**
         * Integer bit-operation extension function names from kotlin.math that
         * are called as receiver methods (`n.countOneBits()`) and must be
         * routed through [extensionFunctions] rather than [stdlibCallMappings].
         */
        val KOTLIN_MATH_INT_EXTENSION_FUNCTIONS: Set<String> =
            KotlinMetadata.KOTLIN_MATH_INT_EXTENSION_FUNCTIONS

        /**
         * ALL receiver-style kotlin.math extensions (`x.roundToInt()`, `a.pow(b)`, bit ops) —
         * see [KotlinMetadata.KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS].
         */
        val KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS: Set<String> =
            KotlinMetadata.KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS

        /**
         * Maps kotlinx.datetime type names to their ktox_datetime Lua equivalents.
         */
        val DATETIME_RECEIVER_MAPPINGS: Map<String, String> =
            mapOf(
                "Instant" to "ktox_datetime.Instant",
                "LocalDate" to "ktox_datetime.LocalDate",
                "LocalDateTime" to "ktox_datetime.LocalDateTime",
                "LocalTime" to "ktox_datetime.LocalTime",
                "Clock" to "ktox_datetime.Clock",
                "TimeZone" to "ktox_datetime.TimeZone",
                "DateTimeUnit" to "ktox_datetime.DateTimeUnit",
                "DatePeriod" to "ktox_datetime.DatePeriod",
                "DateTimePeriod" to "ktox_datetime.DateTimePeriod",
            )

        /**
         * Maps kotlinx.datetime instance property names to ktox_datetime Lua getters.
         * Used by [collectStdlibMappings] when kotlinx.datetime is imported.
         */
        val DATETIME_PROPERTY_MAPPINGS: Map<String, String> =
            mapOf(
                "epochSeconds" to "ktox_datetime.Instant.epochSeconds",
                "nanosecondsOfSecond" to "ktox_datetime.Instant.nanosecondsOfSecond",
                "year" to "ktox_datetime.date_year",
                "monthNumber" to "ktox_datetime.date_monthNumber",
                "month" to "ktox_datetime.date_month",
                "dayOfMonth" to "ktox_datetime.date_dayOfMonth",
                "dayOfWeek" to "ktox_datetime.date_dayOfWeek",
                "dayOfYear" to "ktox_datetime.date_dayOfYear",
                "hour" to "ktox_datetime.datetime_hour",
                "minute" to "ktox_datetime.datetime_minute",
                "second" to "ktox_datetime.datetime_second",
                "nanosecond" to "ktox_datetime.datetime_nanosecond",
                "date" to "ktox_datetime.datetime_date",
                "time" to "ktox_datetime.datetime_time",
            )

        /**
         * Maps a Kotlin type text (as it appears in source, e.g. `"String"`, `"Int?"`,
         * `"List<Foo>"`) to the corresponding LuaLS type string.
         *
         * Nullable Kotlin types (trailing `?`) are mapped to the nullable LuaLS form
         * (e.g. `"string?"`, `"number?"`).  Generic containers collapse to `table`.
         * Unknown / user-defined types are returned as-is (Lua class name).
         */
        internal fun kotlinTypeToLuaLs(typeText: String?): String {
            if (typeText == null) return "any"
            val trimmed = typeText.trim()
            val isNullable = trimmed.endsWith("?")
            val base = trimmed.trimEnd('?').trim()
            val baseName = base.substringBefore("<").trim()
            val luaType =
                when (baseName) {
                    "String", "Char" -> "string"

                    "Int", "Long", "Short", "Byte",
                    "UInt", "ULong", "UShort", "UByte",
                    "Float", "Double", "Number" -> "number"

                    "Boolean" -> "boolean"

                    "Unit", "Nothing" -> "nil"

                    "Any" -> "any"

                    "List", "MutableList", "ArrayList",
                    "Set", "MutableSet", "HashSet", "LinkedHashSet", "SortedSet", "TreeSet",
                    "Collection", "Iterable", "Sequence",
                    "Array", "IntArray", "LongArray", "FloatArray", "DoubleArray",
                    "ByteArray", "ShortArray", "BooleanArray", "CharArray",
                    "Map", "MutableMap", "HashMap", "LinkedHashMap", "SortedMap", "TreeMap",
                    -> "table"

                    "Function0", "Function1", "Function2", "Function3",
                    "Function4", "Function5",
                    -> "function"

                    else -> baseName
                }
            return if (isNullable) "$luaType?" else luaType
        }
    }

    private val writer = LuaWriter()

    override val emissionLanguage: String get() = "lua"

    override val emissionDialect: String get() = if (luaVersion == LuaVersion.LUA_5_3) "5.3" else "5.1"

    /**
     * The emitted lua and a dense [com.isycat.ktox.core.TranspileResult.mapping] that
     * covers every output line (1-based) of the generated file.
     *
     * The mapping is built by forward-filling the [LuaWriter]'s sparse mapping:
     * any output line that was produced without a hint (blank lines, structural
     * `end` keywords, etc.) inherits the most recent Kotlin line seen.  The
     * initial fallback is Kotlin line 1, so the file header is always covered.
     */
    override fun emitFile(): TranspileResult = doTranspile()

    private fun doTranspile(): TranspileResult {
        var t = System.currentTimeMillis()
        val stdlib = stdlibMappings
        logger?.invoke("      stdlibMappings   = ${System.currentTimeMillis() - t}ms")

        val pkg = file.packageFqName.asString()
        if (pkg.isNotEmpty()) {
            // Attribute the package comment to the package declaration line.
            writer.sourceLineHint = file.packageDirective?.kotlinLine() ?: 1
            writer.line("-- package: $pkg")
            writer.line()
        }

        t = System.currentTimeMillis()
        emitRequires()
        logger?.invoke("      emitRequires     = ${System.currentTimeMillis() - t}ms")

        // Kotlin scopes every top-level function for every property initializer, but Lua files
        // RUN top-to-bottom — `val X = buildX()` declared above `fun buildX()` called a nil
        // global at require time (KTOX-ISSUES #21). When any property precedes a function,
        // hoist ALL named functions above the rest (side-effect-free definitions, stable sort);
        // files without that shape keep exact source order.
        // An extension on a class declared in THIS file used to be excluded, because the colon
        // face (`function CoolCat:printName()`) INDEXES the class table and hoisting it above
        // `CoolCat = {}` failed the whole file's load. Every extension on a class now emits the
        // FREE face (#247), which indexes nothing, so the exception is gone and those functions
        // hoist with the rest.
        val declarations = file.declarations
        val firstPropIdx = declarations.indexOfFirst { it is KtProperty }
        val lastFunIdx = declarations.indexOfLast { it is KtNamedFunction }
        // Then core's load order over that: a declaration whose load-time code reads one declared after it follows what it
        // reads, since an object initializer indexing an enum further down read nil at load (KtoxLoadOrder).
        val orderedDeclarations =
            com.isycat.ktox.core.KtoxLoadOrder.order(
                if (firstPropIdx in 0 until lastFunIdx) {
                    declarations.sortedBy { if (it is KtNamedFunction) 0 else 1 }
                } else {
                    declarations
                },
            )
        for (declaration in orderedDeclarations) {
            val name = (declaration as? KtNamedDeclaration)?.name ?: declaration::class.simpleName ?: "?"
            t = System.currentTimeMillis()
            transpileElement(declaration)
            logger?.invoke("      transpile[$name] = ${System.currentTimeMillis() - t}ms")
        }

        if (hasMain) {
            writer.line()
            writer.line("-- Auto-generated call to main function")
            writer.line("main()")
        }

        t = System.currentTimeMillis()
        val lua = writer.toString()

        // Forward-fill the sparse mapping to achieve full output-line coverage.
        val sparseMap = writer.sparseMapping.toMap()
        val totalLines = writer.lineCount.coerceAtLeast(1)
        val dense = ArrayList<Pair<Int, Int>>(totalLines)
        var lastKotlin = 1
        for (l in 1..totalLines) {
            val k = sparseMap[l]
            if (k != null) lastKotlin = k
            dense.add(l to lastKotlin)
        }

        // Replace the sourcemap placeholder with the actual registration call.
        // The placeholder occupies exactly one line so line numbers stay correct.
        // The filename expression is written defensively so it degrades gracefully
        // in environments (e.g. LuaJ) where debug.getinfo may return nil.
        val escapedKtPath = kotlinRelativePath.replace("\\", "\\\\").replace("\"", "\\\"")
        val sourcemapCall =
            "ktox_sourcemap_traceback(" +
                "debug and debug.getinfo and (debug.getinfo(1) or {}).short_src or \"\", " +
                "\"$escapedKtPath\", " +
                "${buildSourcemapTable(dense)}, " +
                "\"$pkg\")"
        // A companion module the body reaches that the requires above did not name: what the file EMITS decides, as
        // the build deploys from it. The predicate above reads the source, and `Double.NaN` read without a kotlin.math
        // import emitted `ktox_math.NaN` and required nothing - a nil global, unless another module had loaded it. On
        // the registration's own line, so no line of the file moves.
        val required = REQUIRED_MODULE.findAll(lua).mapTo(HashSet()) { it.groupValues[1] }
        val reached =
            COMPANION_MODULE_REFERENCE.findAll(lua).map { it.groupValues[1] }.filterTo(sortedSetOf()) { it !in required }
        val finalContent = lua.replace(SOURCEMAP_PLACEHOLDER, sourcemapCall + reached.joinToString("") { " ktox_require(\"$it\")" })
        logger?.invoke("      sourcemap+writer = ${System.currentTimeMillis() - t}ms")

        return TranspileResult(finalContent, dense)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Emit `require("…")` lines for every non-wildcard import directive that is
     * not covered by [skipRequirePackages].
     *
     * Resolution order for each import FQN:
     * 1. Look up [symbolIndex] — this maps any top-level declaration (including
     *    functions and properties) to the require path of the file that contains
     *    it, so `import com.example.features.demoControlFlow` correctly resolves
     *    to `require("features/ControlFlowDemo")` rather than the non-existent
     *    `require("features/demoControlFlow")`.
     * 2. Fall back to the FQN-derived path via [requirePathFor] (for classes or
     *    declarations not captured in the index).
     *
     * Paths are collected into a [LinkedHashSet] so that two imports resolving
     * to the same file produce exactly one `require()` call (order is preserved).
     * A trailing blank line is always added after the require block.
     */
    private fun emitRequires() {
        // Always emit ktox-lib require for sourcemap registration support.
        // ktox_require (defined in ktox-lib) is used for all subsequent project requires.
        writer.line("require(\"ktox-lib\")")
        // Placeholder replaced with the sourcemap registration call after the full
        // dense mapping is computed at the end of doTranspile().
        writer.line(SOURCEMAP_PLACEHOLDER)

        // Emit require calls for ktox stdlib libraries detected from imports.
        // These are emitted before project requires so they are available first.
        val stdlibLibs = requiredStdlibLibs()
        for (lib in listOf("ktox_math", "ktox_random", "ktox_uuid", "ktox_time", "ktox_datetime", "ktox_sequence")) {
            if (lib in stdlibLibs) writer.line("ktox_require(\"$lib\")")
        }

        // This file's own require path(s) — used to exclude self-requires below.
        val filePackage = file.packageFqName.asString()
        val ownPaths =
            file.declarations
                .filterIsInstance<KtNamedDeclaration>()
                .mapNotNull { it.name }
                .mapNotNull { symbolIndex[if (filePackage.isEmpty()) it else "$filePackage.$it"] }
                .toSet()

        val paths = linkedSetOf<String>()
        for (import in file.importDirectives) {
            val fqn = import.importedFqName ?: continue
            val fqnStr = fqn.asString()
            // A wildcard import names no file. What it brings in is whatever this file's references the frontend
            // bound to declarations in that package, and each of their declaring modules is required - as the same
            // import written out one name at a time would be. Skipped outright, a module reached only through the
            // wildcard loaded only if something else had required it.
            if (import.isAllUnder) {
                for (path in wildcardRequirePaths(import, fqnStr)) {
                    if (path != "ktox-lib" && path !in ownPaths) paths.add(path)
                }
                continue
            }
            // Symbol-index entries are library sources that have real output files.
            // They must always emit a require(), even if their FQN falls inside a
            // skip-package prefix (e.g. a library function under a skipped package).
            // A member import (`import SomeObject.member`) is not itself indexed, so fall back to
            // its containing class/object's file — requiring `SomeObject`, not the bogus path
            // `SomeObject/member`.
            val indexedPath = declaringModulePath(fqnStr)
            if (indexedPath == null) {
                // No library-source entry — apply skip-package filters.
                // Both the always-on defaults and the caller-supplied packages are checked.
                if (defaultSkipRequirePackages.any { fqnStr.startsWith(it) } ||
                    skipRequirePackages.any { fqnStr.startsWith(it) }
                ) continue
                // A type the HOST declares is loaded by the host: no module of ours defines it, so a require of it
                // would fail on a VM that has no such file (core answers from the classpath).
                if (com.isycat.ktox.core.isHostDeclaredType(fqnStr)) continue
            }
            val path = indexedPath ?: requirePathFor(fqnStr.substringBefore(".$COMPANION_SEGMENT."))
            // Exclude ktox-lib (always required first) and any self-require (e.g. a member import
            // of this file's own object), which would be a circular no-op.
            if (path != "ktox-lib" && path !in ownPaths) paths.add(path)
        }

        // Same-package top-level declarations are referenced without an import directive in
        // Kotlin, but each transpiled Lua file must still be required so its global table is
        // defined before use.  Emit a require for every same-package project symbol that is
        // actually referenced in this file (e.g. `WaveDefense.start()` from a sibling file in
        // the same package).  Self-requires are excluded; ktox_require deduplicates and guards
        // re-entry, so any incidental over-require is a harmless no-op.
        val nameRefs = PsiTreeUtil.collectElementsOfType(file, KtNameReferenceExpression::class.java)
        // A lowered callee holds the FINAL name in the tree; requires are keyed by SOURCE
        // names — read the lowering stamp off the enclosing call when present. BOTH names
        // count per REFERENCE SITE: the rename may have produced the very name a sibling file
        // declares, and either name is still subject to the shadowing check below (a stamped
        // self-member call is just as shadowed as a plain one).
        val refsByName = mutableMapOf<String, MutableList<KtNameReferenceExpression>>()
        nameRefs.forEach { ref ->
            refsByName.getOrPut(ref.getReferencedName()) { mutableListOf() }.add(ref)
            (ref.parent as? KtCallExpression)?.sourceCalleeName()?.let { source ->
                refsByName.getOrPut(source) { mutableListOf() }.add(ref)
            }
        }
        // SUPERTYPES too. `class Beatup : OutOfReachMove` needs its base's module loaded
        // before the class table is built, and a same-package base is named without an
        // import — so nothing else in this scan would have mentioned it.
        val supertypeNames =
            file.collectDescendantsOfType<KtClassOrObject>().flatMapTo(mutableSetOf()) { it.supertypeSimpleNames() }
        for ((fqn, indexedPath) in symbolIndex) {
            if (indexedPath in ownPaths || indexedPath == "ktox-lib") continue
            if (fqn.substringBeforeLast('.', "") != filePackage) continue
            val simple = fqn.substringAfterLast('.')
            // A name only counts when at least one occurrence actually REACHES the sibling's
            // global — a parameter/local/member of the same name shadows it in Kotlin, and
            // requiring on shadowed names manufactured require CYCLES (an engine local named
            // after a sibling's DSL global pulled that file in, which required back).
            val referenced =
                simple in supertypeNames ||
                    refsByName[simple].orEmpty().any { !it.isShadowedAt(simple) }
            if (referenced) paths.add(indexedPath)
        }

        // Owners the LOWERING routed this file to without its source ever naming them: a call through
        // a PURE extern face lands on the free function of the sub-interface that answers it, and
        // neither the imports nor the referenced names carry that interface. Without the require the
        // free function is a nil global at load time.
        for (owner in file.externRequiredOwners()) {
            val path = declaringModulePath(if (filePackage.isEmpty()) owner else "$filePackage.$owner")
                ?: symbolIndex.entries.firstOrNull { it.key.substringAfterLast('.') == owner }?.value
                ?: continue
            if (path != "ktox-lib" && path !in ownPaths) paths.add(path)
        }

        paths.forEach { writer.line("ktox_require(\"$it\")") }
        writer.line()
    }

    /**
     * True if [simpleName] resolves (via this file's imports) to a type in a skip-require package — an
     * external engine type with no transpiled Lua output (a compiled classpath binding).
     * A constructor call to such a "struct" type must lower to a plain Lua table, not a `:new` call (there
     * is no Lua class to call). Library-source types (in the symbol index) DO have output, so they return
     * false.
     */
    fun isSkipRequireType(simpleName: String): Boolean {
        for (import in file.importDirectives) {
            if (import.isAllUnder) continue
            val fqn = import.importedFqName?.asString() ?: continue
            if (fqn.substringAfterLast('.') != simpleName) continue
            if (symbolIndex[fqn] != null) return false
            return defaultSkipRequirePackages.any { fqn.startsWith(it) } ||
                skipRequirePackages.any { fqn.startsWith(it) }
        }
        return false
    }

    /**
     * The output module of the DECLARATION an import names, found by walking [fqnStr] up one
     * segment at a time until the symbol index answers — or null when nothing on the way up is a
     * transpiled declaration.
     *
     * An import can name a MEMBER, and a member has no module of its own: only the file that
     * declares its owner does. One level of that walk was already here for `import Object.member`;
     * a COMPANION member needs two (`X.Companion.NAME` → `X.Companion` → `X`), and a member of a
     * nested class needs more. Stopping short emitted `ktox_require("battle/moves/beatup/Companion/
     * MAX_STRIKES")` — a module that cannot exist, so the whole file failed to load at require time
     * while every USE site of the constant was already correct (`beatup.MAX_STRIKES`).
     *
     * The longest match wins, so a member never borrows a shorter prefix's module while its own
     * owner is indexed.
     */
    /**
     * The modules a wildcard [import] of [pkg] loads: what core says it brings in
     * ([com.isycat.ktox.core.KtoxLoweringPass.WILDCARD_IMPORT_TARGETS]) - by the symbol index where it knows the
     * declaration, else by the declaring file's own path, which is what its module is named after.
     */
    private fun wildcardRequirePaths(
        import: org.jetbrains.kotlin.psi.KtImportDirective,
        pkg: String,
    ): Set<String> {
        val prefix = if (pkg.isEmpty()) "" else "$pkg."
        return import
            .getUserData(com.isycat.ktox.core.KtoxLoweringPass.WILDCARD_IMPORT_TARGETS)
            .orEmpty()
            .mapTo(linkedSetOf()) { target -> declaringModulePath(target.fqn) ?: requirePathFor(prefix + target.fileName) }
    }

    private fun declaringModulePath(fqnStr: String): String? =
        generateSequence(fqnStr) { it.substringBeforeLast('.', "").ifEmpty { null } }
            .firstNotNullOfOrNull { symbolIndex[it] }

    /**
     * Convert a fully-qualified Kotlin name to the Lua require path, stripping
     * the [rootNamespace] prefix when the FQN belongs to the same project.
     */
    private fun requirePathFor(fqnStr: String): String {
        val fullPath = fqnStr.replace('.', '/')
        if (rootNamespace.isNotEmpty()) {
            val prefix = rootNamespace.replace('.', '/') + "/"
            if (fullPath.startsWith(prefix)) {
                return fullPath.removePrefix(prefix)
            }
        }
        return fullPath
    }

    /**
     * Build a Lua table literal mapping Lua line ranges to Kotlin source lines.
     *
     * Consecutive Lua lines that map to the same Kotlin line are collapsed into
     * a single range entry, e.g. `["1-5"]=1`.  A run of exactly one line is
     * stored as `["N"]=K` (no dash).  Keys are quoted strings to match the
     * string captures produced by `gsub("…%.lua:(%d+)")`.
     *
     * Example output: `{["1-5"]=1,["6"]=2,["7-9"]=3}`
     */
    private fun buildSourcemapTable(mapping: List<Pair<Int, Int>>): String {
        if (mapping.isEmpty()) return "{}"
        val entries = mutableListOf<String>()
        var i = 0
        while (i < mapping.size) {
            val (startLua, kotlinLine) = mapping[i]
            var endLua = startLua
            while (i + 1 < mapping.size &&
                mapping[i + 1].second == kotlinLine &&
                mapping[i + 1].first == endLua + 1
            ) {
                i++
                endLua = mapping[i].first
            }
            val key = if (startLua == endLua) "\"$startLua\"" else "\"$startLua-$endLua\""
            entries.add("[$key]=$kotlinLine")
            i++
        }
        return "{" + entries.joinToString(",") + "}"
    }

    /** Build a comma-separated parameter list. In Lua `:` syntax `self` is implicit. */
    internal fun buildParamList(func: KtNamedFunction): String =
        // A reified type parameter's runtime descriptor leads (core's REIFIED_PARAMETERS): lua erases type arguments.
        (
            func.getUserData(com.isycat.ktox.core.KtoxLoweringPass.REIFIED_PARAMETERS).orEmpty() +
                func.valueParameters.map { param -> if (isRestParameter(func, param)) "..." else param.name ?: "_" }
        ).joinToString(", ")

    /**
     * Whether [param] takes lua's `...` — a vararg that is the LAST parameter. A vararg followed
     * by other parameters arrives packed as one table (core packs it at every call site), and
     * `...` anywhere but last does not parse.
     */
    internal fun isRestParameter(
        func: KtNamedFunction,
        param: KtParameter,
    ): Boolean = param.isVarArg && param === func.valueParameters.last()

    /**
     * Build a comma-separated parameter list for an extension function,
     * prepending `self` to represent the extension receiver.
     */
    internal fun buildExtensionParamList(func: KtNamedFunction): String {
        val valueParams = buildParamList(func)
        return if (valueParams.isEmpty()) "self" else "self, $valueParams"
    }

    /**
     * Builds Lua statements to initialize default parameter values and vararg locals at the
     * top of a function body.  Returns an empty string if there is nothing to emit.
     *
     * For each parameter with a default value `fun foo(x: Int = 0)`, emits:
     *   `if x == nil then x = <default> end`
     *
     * For a vararg parameter `fun foo(vararg items: Int)`, emits:
     *   `local items = {...}`
     */
    internal fun buildParamDefaults(
        func: KtNamedFunction,
        context: TranspilerContext,
    ): String = buildParamDefaults(func.valueParameters, context)

    /**
     * [buildParamDefaults] over an explicit parameter list (e.g. a class's primary constructor, whose `ClassName:new`
     * signature ends in `...` for a last vararg as a function's does).
     */
    internal fun buildParamDefaults(
        params: List<KtParameter>,
        context: TranspilerContext,
    ): String {
        val lines = mutableListOf<String>()
        for (param in params) {
            if (param.isVarArg) {
                // A vararg that is not last arrives as the table already (packed by core).
                if (param !== params.last()) continue
                val name = luaSafeLocalName(param.name ?: continue, param)
                // A null among the arguments is held as a collection holds one: `{...}` ends at the first nil.
                lines.add(if (param.varargHoldsNulls()) "local $name = ktox_varargs(...)" else "local $name = {...}")
            } else {
                val default = param.defaultValue ?: continue
                val name = luaSafeLocalName(param.name ?: continue, param)
                val defaultExpr = context.expression(default)
                lines.add("if $name == nil then $name = $defaultExpr end")
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * The class table a COMPANION's members are being emitted onto, while they are: a companion member is a
     * dot-called static (`function Host.getY()`, no `self`), so `this` inside it - and a `field` the lowering
     * spelled `this.y` - is the class table. Set by [LuaObjectTranspiler.transpileObjectMembers] around the
     * companion's members (each dispatched member gets its own expression transpiler, so the flag lives here)
     * and null everywhere else; the owner class's own instance members keep `self`.
     */
    internal var companionScopeTable: String? = null

    /** Create an [LuaExpressionTranspiler] wired with the current replacements map. */
    internal fun makeExpression(ownerClass: KtClassOrObject?) =
        LuaExpressionTranspiler(
            writer,
            ownerClass,
            replacements,
            extensionFunctions,
            staticReceivers,
            staticObjectTypes,
            extensionProperties,
            classExtensionProperties,
            stdlibMappings.callMappings,
            stdlibMappings.receiverMappings,
            allFiles,
            this,
            stdlibValueMappings = stdlibMappings.valueMappings,
        )

    /**
     * Internal implementation of the transpiler context for Lua.
     */
    internal class LuaTranspilerContext(
        override val writer: TranspilerWriter,
        override val expressionTranspiler: LuaExpressionTranspiler,
        internal val fileTranspiler: LuaFileTranspiler,
    ) : TranspilerContext {
        override val hasMain: Boolean
            get() = fileTranspiler.hasMain

        override fun expression(element: KtElement?): String =
            if (element is KtExpression) expressionTranspiler.asExpression(element, this) else ""

        override fun transpileDefault(element: KtElement) {
            fileTranspiler.transpileElement(element)
        }

        override fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? =
            fileTranspiler.getTranspiler(transpilerClass)

        override fun findClassTranspilerOverride(callee: String): KtClassTranspiler? =
            fileTranspiler.findClassTranspilerOverride(callee)

        override fun makeInner(
            writer: TranspilerWriter,
            expressionTranspiler: KtExpressionTranspiler,
        ): TranspilerContext =
            LuaTranspilerContext(writer, expressionTranspiler as LuaExpressionTranspiler, fileTranspiler)
    }

    /**
     * Call-site routing for every top-level extension VISIBLE to this file (own declarations,
     * same-package files, imports — see [visibleTopLevelExtensions]); scanning only this file
     * made cross-file extension calls silently fall through to plain colon dispatch
     * (pocket2 KTOX-ISSUES #16).
     *
     * Names whose visible candidates agree on one emitted form route by simple name (the
     * `functions`/`primitiveProperties`/`classProperties` maps). Names visible on SEVERAL
     * receiver types with different emitted names can't — those keep their full candidate
     * lists and are disambiguated at the call site by the receiver's inferred type
     * (see [LuaExpressionTranspiler.resolveAmbiguousExtension]).
     */
    private data class ExtensionRouting(
        val functions: Map<String, String>,
        val ambiguousFunctions: Map<String, List<LuaExtensionCandidate>>,
        val primitiveProperties: Map<String, String>,
        val classProperties: Map<String, String>,
        val ambiguousProperties: Map<String, List<LuaExtensionCandidate>>,
        /**
         * Extension names that ALSO exist as a member on their receiver's compiled class —
         * the lib's KClass overloads (`hasModifier(MyModifier::class)`) share the native
         * member's name. Such a name only routes to the extension when the call passes a
         * `::class` literal; a string call keeps native member dispatch (routing it would
         * feed a plain string into `modifier.simpleName` — nil at runtime).
         */
        val classLiteralGatedFunctions: Set<String>,
        /**
         * The FREE-face SETTER names of `var` extension properties. A `var` extension emits a
         * getter/setter PAIR of free functions, and the assignment reaches the second through the
         * ordinary call path — which colon-dispatches anything it cannot recognise as free, onto a
         * handle that never carried the name.
         */
        val freePropertySetters: Set<String>,
    )

    private val extensionRouting by lazy { collectExtensionRouting() }

    internal val ambiguousExtensionFunctions: Map<String, List<LuaExtensionCandidate>>
        get() = extensionRouting.ambiguousFunctions
    internal val ambiguousExtensionProperties: Map<String, List<LuaExtensionCandidate>>
        get() = extensionRouting.ambiguousProperties
    internal val classLiteralGatedExtensionFunctions: Set<String>
        get() = extensionRouting.classLiteralGatedFunctions

    /**
     * Every name this file could emit an extension's FREE face under.
     *
     * A colon call is the one shape that lands a bare name on the receiver's table, and a free
     * face is never on one: `self:PocketUnit_getMove_Int(i)` indexes an engine handle for a field
     * nothing ever put there. The guard on the colon branch reads this set, so a name that belongs
     * to a free function can never be dispatched through a receiver — whatever renamed it.
     *
     * FUNCTION faces only. The class-extension PROPERTY path deliberately still dispatches through
     * the receiver, and widening this to it would change an emission this set knows nothing about.
     */
    internal val extensionFreeFaceNames: Set<String> by lazy {
        val routing = extensionRouting
        buildSet {
            addAll(routing.functions.values)
            for (candidates in routing.ambiguousFunctions.values) {
                for (candidate in candidates) if (candidate.isFreeFace) add(candidate.emittedName)
            }
            // A `var` extension property's SETTER is a free function too, and it reaches the call
            // path already renamed — the getter's own read never does, which is why the property
            // faces are otherwise left out of this set.
            addAll(routing.freePropertySetters)
        }
    }

    private fun collectExtensionRouting(): ExtensionRouting {
        val funcCandidates = LinkedHashMap<String, MutableList<LuaExtensionCandidate>>()
        val propCandidates = LinkedHashMap<String, MutableList<LuaExtensionCandidate>>()
        val freePropertySetters = mutableSetOf<String>()
        for (decl in visibleTopLevelExtensions()) {
            val receiverText = decl.receiverTypeReference?.text ?: continue
            val kotlinName = decl.name ?: continue
            val baseType = receiverText.substringBefore('<').substringBefore('?').trim()
            val prefix = luaExtensionPrefix(receiverText)
            val luaName = decl.declaredNativeName() ?: kotlinName
            // A CLASS receiver routes like a primitive: the declaration emits a FREE function
            // (`<Prefix>_<name>(recv)`) because a member face needs the receiver to carry the
            // class's dispatch. Host class tables may never exist as globals in the running VM
            // (#86), value-class instances are raw numbers/strings (#92), and a NETWORKED table
            // never went through the constructor that would have set its metatable (#247) —
            // colon dispatch resolves in none of the three. Applies to extension PROPERTIES and
            // FUNCTIONS alike (#95: the colon-install face load-crashed the module when the
            // engine class global didn't exist).
            val freePrefix =
                if (prefix == null) {
                    decl.extensionFreeReceiverPrefix { simple ->
                        resolution.resolveSymbols(simple).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
                    }
                } else {
                    null
                }
            val candidate =
                when {
                    prefix != null -> LuaExtensionCandidate(baseType, "${prefix}_$luaName", isFreeFace = true)
                    freePrefix != null ->
                        LuaExtensionCandidate(baseType, "${freePrefix}_$luaName", isFreeFace = true)
                    else -> LuaExtensionCandidate(baseType, luaName, isFreeFace = false)
                }
            when (decl) {
                // A COLON-face extension FUNCTION dispatches by its own (native) name at the call
                // site — no routing map needed. Every free face routes.
                is KtNamedFunction ->
                    if (candidate.isFreeFace) funcCandidates.getOrPut(kotlinName) { mutableListOf() }.add(candidate)
                is KtProperty -> {
                    propCandidates.getOrPut(kotlinName) { mutableListOf() }.add(candidate)
                    val freeFacePrefix = prefix ?: freePrefix
                    if (decl.isVar && freeFacePrefix != null) {
                        freePropertySetters += extensionFreeSetterName(freeFacePrefix, luaName)
                    }
                }
            }
        }
        // CLASSPATH extensions (Maven-distributed ktox libraries bundle `string_<name>`-style
        // emitted functions in their transpiled lua): route imported jar extensions exactly
        // like source ones (KTOX-ISSUES #16, jar parity). NATIVE and VALUE-CLASS receivers
        // route to the same FREE face their declarations emit (#95 jar face) — the classpath
        // class-level @NativeName (or the value-class constructor-impl marker) names the
        // prefix, exactly mirroring the source-face classifier.
        val classLiteralGated = mutableSetOf<String>()
        for ((name, receiverFqn) in classpathExtensionFunctions(file)) {
            val receiverSimple = receiverFqn.substringAfterLast('.')
            val emittedPrefix =
                luaExtensionPrefix(receiverSimple)
                    ?: com.isycat.ktox.core.classpathExtensionReceiverPrefix(receiverFqn, file)
                    ?: continue
            // A same-named MEMBER on the compiled receiver marks a KClass-overload pair:
            // gate the extension route on a `::class` argument (see [ExtensionRouting]).
            val collidesWithMember =
                com.isycat.ktox.core
                    .forNameOrPropertyType(receiverFqn)
                    ?.methods
                    ?.any { !it.name.contains("\$annotations") && (it.name == name || it.name.startsWith("$name-")) } == true
            if (collidesWithMember) classLiteralGated.add(name)
            funcCandidates
                .getOrPut(name) { mutableListOf() }
                .add(LuaExtensionCandidate(receiverSimple, "${emittedPrefix}_$name", isFreeFace = true))
        }

        fun unambiguous(candidates: List<LuaExtensionCandidate>): LuaExtensionCandidate? = candidates.distinct().singleOrNull()

        val functions = LinkedHashMap<String, String>()
        val ambiguousFunctions = LinkedHashMap<String, List<LuaExtensionCandidate>>()
        for ((name, candidates) in funcCandidates) {
            val single = unambiguous(candidates)
            if (single != null) functions[name] = single.emittedName else ambiguousFunctions[name] = candidates.distinct()
        }
        val primitiveProperties = LinkedHashMap<String, String>()
        val classProperties = LinkedHashMap<String, String>()
        val ambiguousProperties = LinkedHashMap<String, List<LuaExtensionCandidate>>()
        for ((name, candidates) in propCandidates) {
            val single = unambiguous(candidates)
            when {
                single == null -> ambiguousProperties[name] = candidates.distinct()
                single.isFreeFace -> primitiveProperties[name] = single.emittedName
                else -> classProperties[name] = single.emittedName
            }
        }
        return ExtensionRouting(
            functions,
            ambiguousFunctions,
            primitiveProperties,
            classProperties,
            ambiguousProperties,
            classLiteralGated,
            freePropertySetters,
        )
    }

    /**
     * Kotlin extension function name -> Lua name for visible top-level extension functions
     * whose receiver is a primitive-ish type (see [KOTLIN_PRIMITIVE_RECEIVER_TYPES]) and whose
     * emitted name is unambiguous by simple name.
     *
     * Class-receiver extensions are NOT included; they are emitted with colon
     * syntax and dispatched normally at the call site.
     */
    private fun collectExtensionFunctions(): Map<String, String> {
        val result = extensionRouting.functions
        // Merge stdlib extension function mappings (e.g. n.countOneBits()) into
        // primitiveExtensionFunctions so receiver.fn(args) -> ktox_math.fn(receiver, args).
        val stdlib = stdlibMappings
        if (stdlib.extFnMappings.isNotEmpty()) {
            return result + stdlib.extFnMappings
        }
        return result
    }

    /**
     * Kotlin extension property name -> Lua getter-function name for visible top-level
     * extension properties whose receiver is a primitive-ish type (see
     * [KOTLIN_PRIMITIVE_RECEIVER_TYPES]) and whose emitted name is unambiguous by simple name.
     *
     * Class-receiver extension properties are NOT included here; they are tracked
     * separately in [collectClassExtensionProperties].
     */
    private fun collectExtensionProperties(): Map<String, String> {
        val result = extensionRouting.primitiveProperties
        // Merge stdlib property mappings (e.g. Duration.inWholeMilliseconds) into
        // extensionProperties so that receiver.propName -> ktox_lib.fn(receiver).
        val stdlib = stdlibMappings
        if (stdlib.propertyMappings.isNotEmpty()) {
            return result + stdlib.propertyMappings
        }
        return result
    }

    /**
     * Collect a mapping from Kotlin extension property name -> Lua method name for
     * visible top-level extension properties whose receiver is a user-defined (non-primitive)
     * class and whose emitted name is unambiguous by simple name.  At the call site,
     * `receiver.kotlinName` is routed to `receiver:luaName()` (colon getter call), where
     * `luaName` is the `@NativeName` value when present, otherwise the Kotlin property name.
     */
    private fun collectClassExtensionProperties(): Map<String, String> = extensionRouting.classProperties

    /**
     * Collect the set of names that should use `.` (dot) call syntax rather than
     * `:` (colon) in the generated Lua:
     * - Top-level object declarations (singletons): `object Foo { ... }`
     * - Classes that own a companion object: `class Bar { companion object { ... } }`
     */
    private fun collectStaticReceivers(): Set<String> =
        collectObjectSingletonNames(includeInstanceLike = false) + collectClassesWithCompanions() + collectEnumClassNames()

    /**
     * Scan import directives for Kotlin stdlib packages that have ktox_ Lua equivalents
     * (kotlin.math, kotlin.random, kotlin.uuid, kotlin.time, kotlinx.datetime).
     *
     * Returns a data object containing four maps:
     *  - `callMappings`:     unqualified function/constant name -> Lua expression
     *  - `receiverMappings`: Kotlin receiver name -> Lua module name
     *  - `propertyMappings`: extension property name -> Lua getter function name
     *  - `extFnMappings`:    receiver extension function name -> Lua function name
     *                        (used for `receiver.fn(args)` -> `luaFn(receiver, args)`)
     */
    private fun collectStdlibMappings(): StdlibMappings {
        val valueMappings = mutableMapOf<String, String>()
        val callMappings = mutableMapOf<String, String>()
        val receiverMappings = mutableMapOf<String, String>()
        val propertyMappings = mutableMapOf<String, String>()
        val extFnMappings = mutableMapOf<String, String>()

        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            when {
                // kotlin.math
                fqn == "kotlin.math" || fqn.startsWith("kotlin.math.") -> {
                    if (import.isAllUnder || fqn == "kotlin.math") {
                        // Wildcard import: map all known kotlin.math functions.
                        for (fn in KotlinMetadata.KOTLIN_MATH_FUNCTIONS) {
                            callMappings[fn] = "ktox_math.$fn"
                        }
                        for ((k, v) in LuaExpressionTranspiler.KOTLIN_MATH_CONSTANTS) {
                            valueMappings[k] = v
                        }
                        // Extension functions called receiver-style (`x.roundToInt()`, `a.pow(b)`).
                        for (fn in KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS) {
                            extFnMappings[fn] = "ktox_math.$fn"
                        }
                    } else {
                        // Specific import: map only the requested name.
                        val simpleName = fqn.substringAfterLast('.')
                        val luaConst = LuaExpressionTranspiler.KOTLIN_MATH_CONSTANTS[simpleName]
                        if (luaConst != null) {
                            valueMappings[simpleName] = luaConst
                        } else if (simpleName in KotlinMetadata.KOTLIN_MATH_FUNCTIONS) {
                            callMappings[simpleName] = "ktox_math.$simpleName"
                            // kotlin.math EXTENSIONS are also receiver-style; register in both maps.
                            if (simpleName in KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS) {
                                extFnMappings[simpleName] = "ktox_math.$simpleName"
                            }
                        } else if (simpleName in KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS) {
                            extFnMappings[simpleName] = "ktox_math.$simpleName"
                        }
                    }
                }

                // kotlin.random
                fqn == "kotlin.random.Random" || fqn.startsWith("kotlin.random.") -> {
                    receiverMappings["Random"] = "ktox_random"
                }

                // kotlin.uuid
                fqn == "kotlin.uuid.Uuid" || fqn.startsWith("kotlin.uuid.") -> {
                    receiverMappings["Uuid"] = "ktox_uuid"
                }

                // kotlin.time
                fqn == "kotlin.time" || fqn.startsWith("kotlin.time.") -> {
                    // Map the top-level time types to ktox_time sub-tables.
                    if (import.isAllUnder || fqn == "kotlin.time") {
                        receiverMappings["Duration"] = "ktox_time.Duration"
                        receiverMappings["TimeSource"] = "ktox_time.TimeSource"
                    } else {
                        val simpleName = fqn.substringAfterLast('.')
                        when (simpleName) {
                            "Duration" -> receiverMappings["Duration"] = "ktox_time.Duration"
                            "TimeSource" -> receiverMappings["TimeSource"] = "ktox_time.TimeSource"
                        }
                    }
                    // Duration instance properties (receiver.inWholeMs -> ktox_time.Duration.inWholeMs(receiver)).
                    for ((prop, luaFn) in DURATION_PROPERTY_MAPPINGS) {
                        propertyMappings[prop] = luaFn
                    }
                    // TimeMark property.
                    propertyMappings["elapsedNow"] = "ktox_time.timeMark_elapsedNow"
                }

                //  kotlinx.datetime
                fqn == "kotlinx.datetime" || fqn.startsWith("kotlinx.datetime.") -> {
                    if (import.isAllUnder || fqn == "kotlinx.datetime") {
                        receiverMappings["Instant"] = "ktox_datetime.Instant"
                        receiverMappings["LocalDate"] = "ktox_datetime.LocalDate"
                        receiverMappings["LocalDateTime"] = "ktox_datetime.LocalDateTime"
                        receiverMappings["LocalTime"] = "ktox_datetime.LocalTime"
                        receiverMappings["Clock"] = "ktox_datetime.Clock"
                        receiverMappings["TimeZone"] = "ktox_datetime.TimeZone"
                        receiverMappings["DateTimeUnit"] = "ktox_datetime.DateTimeUnit"
                        receiverMappings["DatePeriod"] = "ktox_datetime.DatePeriod"
                        receiverMappings["DateTimePeriod"] = "ktox_datetime.DateTimePeriod"
                    } else {
                        val simpleName = fqn.substringAfterLast('.')
                        val luaName = DATETIME_RECEIVER_MAPPINGS[simpleName]
                        if (luaName != null) receiverMappings[simpleName] = luaName
                    }
                    // Instant/LocalDateTime extension properties.
                    for ((prop, luaFn) in DATETIME_PROPERTY_MAPPINGS) {
                        propertyMappings[prop] = luaFn
                    }
                }
            }
        }

        return StdlibMappings(valueMappings, callMappings, receiverMappings, propertyMappings, extFnMappings)
    }

    /** Holds the mapping tables produced by [collectStdlibMappings]. */
    private data class StdlibMappings(
        /** Constants legal in VALUE position (`PI` -> `ktox_math.PI`) — the only mappings a bare
         *  name reference may take: a bare reference to an imported stdlib FUNCTION is not valid
         *  Kotlin (that needs `::name`), so mapping functions there hijacked same-named LOCALS. */
        val valueMappings: Map<String, String>,
        val callMappings: Map<String, String>,
        val receiverMappings: Map<String, String>,
        val propertyMappings: Map<String, String>,
        val extFnMappings: Map<String, String>,
    )

    /**
     * Returns the set of ktox stdlib library names (e.g. `"ktox_math"`) that are
     * needed by this file based on its import directives.  Used by
     * [com.isycat.ktox.lua.gradle.TranspileKotlinToLuaTask] to decide which companion Lua files to copy.
     */
    internal fun requiredStdlibLibs(): Set<String> {
        val libs = mutableSetOf<String>()
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            when {
                fqn == "kotlin.math" || fqn.startsWith("kotlin.math.") -> libs.add("ktox_math")
                fqn == "kotlin.random.Random" || fqn.startsWith("kotlin.random.") -> libs.add("ktox_random")
                fqn == "kotlin.uuid.Uuid" || fqn.startsWith("kotlin.uuid.") -> libs.add("ktox_uuid")
                fqn == "kotlin.time" || fqn.startsWith("kotlin.time.") -> libs.add("ktox_time")
                fqn == "kotlinx.datetime" || fqn.startsWith("kotlinx.datetime.") -> libs.add("ktox_datetime")
            }
        }
        // Detect sequence usage by inspecting actual call expressions.  Kotlin sequences have
        // no dedicated import, but a raw text scan would also match occurrences inside comments
        // and string literals (e.g. a commented-out `sequenceOf(...)`), producing a spurious
        // `ktox_require("ktox_sequence")`.  Walk the PSI for real calls instead.
        val sequenceCallNames = setOf("asSequence", "sequenceOf", "emptySequence", "generateSequence")
        val usesSequence =
            PsiTreeUtil.collectElementsOfType(file, KtCallExpression::class.java).any { call ->
                (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName() in sequenceCallNames
            }
        if (usesSequence) libs.add("ktox_sequence")
        // Scalar minOf/maxOf(a, b, …) → ktox_math.min/max and the coerce* receiver extensions →
        // ktox_math.min/max/clamp. Both are auto-imported (no import to key off), so detect their call
        // form by walking the PSI, like sequences above. The coercion side asks for core's STAMP, not
        // the name: the name alone also matches a user's own `fun Grid.coerceAtLeast(…)`, which
        // requires nothing from the math lib.
        val usesMathHelper =
            PsiTreeUtil.collectElementsOfType(file, KtCallExpression::class.java).any { call ->
                val n = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                (n in KotlinMetadata.SCALAR_MINMAX_FUNCTIONS && call.lambdaArguments.isEmpty()) ||
                    call.getUserData(KtoxLoweringPass.COERCE_LOWERING) != null
            }
        if (usesMathHelper) libs.add("ktox_math")
        return libs
    }
}

/**
 * One visible top-level extension declaration for a Kotlin simple name — used when several
 * receiver types declare the same name and the call site must pick by the receiver's
 * inferred type (pocket2 KTOX-ISSUES #16).
 *
 * @property receiverBaseType receiver type with generics/nullability stripped (e.g. `List`, `CoolCat`)
 * @property emittedName the Lua name the declaration emits under
 * @property isFreeFace true = free call `emitted(receiver, args…)`;
 *   false = colon dispatch `receiver:emitted(…)` — reached only when CORE could name no free face
 *   for the receiver (an unbounded type parameter), since an extension on a CLASS emits the free
 *   face whether the class is native or the program's own (#247)
 */
internal data class LuaExtensionCandidate(
    val receiverBaseType: String,
    val emittedName: String,
    val isFreeFace: Boolean,
)

/**
 * A derived context whose expression transpiler renders [cls]'s primary-constructor parameter
 * names as BARE LOCALS (constructor scope) instead of `self.<member>` reads — the public face
 * of the `:new()`-body context for EXTERNAL class transpilers (engine-class plugins) that emit
 * constructor-equivalent code outside core's own class emission (an engine-lifecycle
 * initializer, for example). Returns [context] unchanged when it is not a lua context or
 * [cls] has no constructor parameters.
 */
fun constructorScopedContext(
    cls: KtClassOrObject,
    context: TranspilerContext,
): TranspilerContext {
    val luaContext = context as? LuaFileTranspiler.LuaTranspilerContext ?: return context
    val paramNames = cls.primaryConstructorParameters.mapNotNull { it.name }
    if (paramNames.isEmpty()) return context
    val expr =
        luaContext.fileTranspiler.makeExpression(cls).also {
            it.constructorParamLocals = paramNames.toSet()
        }
    return luaContext.makeInner(context.writer, expr)
}

/**
 * Whether [name] at this reference site is bound by an ENCLOSING declaration — a parameter,
 * local, loop/catch/when variable, or a member of a containing class/object — rather than
 * reaching a top-level global. Pure PSI, deliberately over-approximate per SCOPE (a local
 * declared later in the same block still shadows): a genuinely global same-named reference
 * elsewhere in the file keeps the require via the any-unshadowed check at the call site.
 */
private fun org.jetbrains.kotlin.psi.KtNameReferenceExpression.isShadowedAt(name: String): Boolean {
    var scope: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = parent
    while (scope != null && scope !is org.jetbrains.kotlin.psi.KtFile) {
        when (scope) {
            is org.jetbrains.kotlin.psi.KtFunction ->
                if (scope.valueParameters.any { p ->
                        p.name == name ||
                            p.destructuringDeclaration?.entries?.any { it.name == name } == true
                    }
                ) {
                    return true
                }
            is org.jetbrains.kotlin.psi.KtBlockExpression ->
                if (scope.statements.any { st ->
                        (st is org.jetbrains.kotlin.psi.KtProperty && st.name == name) ||
                            (st as? org.jetbrains.kotlin.psi.KtDestructuringDeclaration)
                                ?.entries
                                ?.any { it.name == name } == true
                    }
                ) {
                    return true
                }
            is org.jetbrains.kotlin.psi.KtForExpression -> {
                val loop = scope.loopParameter
                if (loop != null &&
                    (
                        loop.name == name ||
                            loop.destructuringDeclaration?.entries?.any { it.name == name } == true
                    )
                ) {
                    return true
                }
            }
            is org.jetbrains.kotlin.psi.KtCatchClause ->
                if (scope.catchParameter?.name == name) return true
            is org.jetbrains.kotlin.psi.KtWhenExpression ->
                if (scope.subjectVariable?.name == name) return true
            is org.jetbrains.kotlin.psi.KtClassOrObject -> {
                if (scope.declarations.any { d ->
                        (
                            d is org.jetbrains.kotlin.psi.KtProperty ||
                                d is org.jetbrains.kotlin.psi.KtNamedFunction
                        ) &&
                            d.name == name
                    }
                ) {
                    return true
                }
                if (scope.primaryConstructor?.valueParameters?.any { it.name == name } == true) return true
            }
        }
        scope = scope.parent
    }
    return false
}
