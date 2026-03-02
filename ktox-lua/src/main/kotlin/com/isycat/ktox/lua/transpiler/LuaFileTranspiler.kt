package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtFileTranspiler
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.TranspilerWriter
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler.Companion.DEFAULT_SKIP_REQUIRE_PACKAGES
import com.isycat.ktox.lua.transpiler.LuaFileTranspiler.Companion.KOTLIN_PRIMITIVE_RECEIVER_TYPES
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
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
) : KtFileTranspiler(file, allFiles) {
    override fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext =
        LuaTranspilerContext(writer, makeExpr(ownerClass), this)

    override val transpilerDefaults
        get() =
            mapOf<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>(
                KtClassTranspiler::class to LuaClassTranspiler,
                KtObjectTranspiler::class to LuaObjectTranspiler,
                KtFunctionTranspiler::class to LuaFunctionTranspiler,
                KtPropertyTranspiler::class to LuaPropertyTranspiler,
                KtExpressionTranspiler::class to makeExpr(null),
            )

    override fun transpileElement(element: KtElement) {
        if (element is KtAnonymousInitializer) {
            // handled in constructor
            return
        }

        super.transpileElement(element)

        if (element is KtDeclaration && element !is KtClass && element !is KtObjectDeclaration &&
            element !is KtNamedFunction && element !is KtProperty
        ) {
            val name = (element as? KtNamedDeclaration)?.name ?: "?"
            writer.line(
                "error(\"ktox: unsupported declaration (${element::class.simpleName}): $name\")",
            )
        }
    }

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
        val KOTLIN_PRIMITIVE_RECEIVER_TYPES: Set<String> =
            setOf(
                "String",
                "Int",
                "Long",
                "Short",
                "Byte",
                "Float",
                "Double",
                "Number",
                "Char",
                "Boolean",
                "Any",
                "Unit",
                "List",
                "MutableList",
                "Set",
                "MutableSet",
                "Array",
                "ArrayList",
                "Map",
                "MutableMap",
                "HashMap",
                "LinkedHashMap",
                "HashSet",
                "LinkedHashSet",
                "Pair",
                "Triple",
            )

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
            setOf(
                "countOneBits",
                "countLeadingZeroBits",
                "countTrailingZeroBits",
                "takeHighestOneBit",
                "takeLowestOneBit",
                "rotateLeft",
                "rotateRight",
            )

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
    }

    private val writer = LuaWriter()

    /**
     * Map from Kotlin identifier -> replacement string literal, built from
     * `@ReplaceReferencesWithLiteral`-annotated properties and functions in
     * this file. Populated at the start of [transpile] before any output is
     * emitted so that references earlier in the file are also replaced.
     */
    private var replacements: Map<String, String> = emptyMap()

    /**
     * Maps Kotlin extension function name -> Lua name for **primitive-receiver**
     * extensions only (e.g. `"wordCount"` -> `"string_wordCount"`).
     * Class-receiver extensions fall through to normal colon-call dispatch.
     * Populated at the start of [transpile] and passed to [ExpressionTranspiler].
     */
    private var extensionFunctions: Map<String, String> = emptyMap()

    /**
     * Maps Kotlin extension property name -> Lua getter-function name for
     * **primitive-receiver** extension properties only
     * (e.g. `"wordCount"` -> `"string_wordCount"`).
     * Populated at the start of [transpile] and passed to [ExpressionTranspiler].
     */
    private var extensionProperties: Map<String, String> = emptyMap()

    /**
     * Maps Kotlin extension property name -> Lua getter-function name for
     * top-level extension properties whose receiver is a user-defined
     * (non-primitive) class.  `receiver.propName` at the call site is routed to
     * `receiver:luaName()`, where `luaName` is the `@NativeName` value when
     * present, otherwise the Kotlin property name.
     */
    private var classExtensionProperties: Map<String, String> = emptyMap()

    /**
     * Names of top-level object declarations (singletons) and classes that own a
     * companion object in this file.  Passed to [ExpressionTranspiler] so that
     * method calls on these names use `.` (dot) rather than `:` (colon) syntax.
     */
    private var staticReceivers: Set<String> = emptySet()

    /**
     * Maps class names in this file to the set of compound-assignment operator
     * method names they define (e.g. `"Counter" -> {"plusAssign", "minusAssign"}`).
     * When `obj OP= arg` is encountered and `obj` can be resolved to one of these
     * class types, the transpiler emits `obj:METHOD(arg)` (in-place mutation)
     * instead of the default re-assignment pattern.
     */
    private var operatorOverloadClasses: Map<String, Set<String>> = emptyMap()

    /**
     * Maps unqualified Kotlin stdlib function/constant names to their Lua equivalents.
     * Built from the file's import directives (e.g., `import kotlin.math.sqrt` adds
     * `"sqrt"` -> `"ktox_math.sqrt"`; wildcard `import kotlin.math.*` adds all known
     * kotlin.math functions).
     */
    private var stdlibCallMappings: Map<String, String> = emptyMap()

    /**
     * Maps Kotlin stdlib receiver names to their Lua module equivalents.
     * E.g., `import kotlin.random.Random` adds `"Random"` -> `"ktox_random"`.
     */
    private var stdlibReceiverMappings: Map<String, String> = emptyMap()

    /**
     * Set when a top-level `fun main()` (no parameters) is encountered.
     * After all declarations are emitted a `main()` call is appended so
     * the script executes when the file is run directly; the function
     * itself is emitted as `local function main()` so requiring the file
     * from another Lua module does not pollute the global namespace.
     */
    internal var hasMain = false

    fun transpile(): String = doTranspile().content

    /**
     * Like [transpile] but also returns a dense [com.isycat.ktox.core.TranspileResult.mapping] that
     * covers every output line (1-based) of the generated file.
     *
     * The mapping is built by forward-filling the [LuaWriter]'s sparse mapping:
     * any output line that was produced without a hint (blank lines, structural
     * `end` keywords, etc.) inherits the most recent Kotlin line seen.  The
     * initial fallback is Kotlin line 1, so the file header is always covered.
     */
    fun transpileWithMapping(): TranspileResult = doTranspile()

    private fun doTranspile(): TranspileResult {
        replacements = collectReplacements()
        extensionFunctions = collectExtensionFunctions()
        extensionProperties = collectExtensionProperties()
        classExtensionProperties = collectClassExtensionProperties()
        staticReceivers = collectStaticReceivers()
        operatorOverloadClasses = collectOperatorOverloadClasses()
        val (callMappings, receiverMappings, propertyMappings, extFnMappings) = collectStdlibMappings()
        stdlibCallMappings = callMappings
        stdlibReceiverMappings = receiverMappings
        // Merge stdlib property mappings (e.g. Duration.inWholeMilliseconds) into
        // extensionProperties so that receiver.propName -> ktox_lib.fn(receiver).
        if (propertyMappings.isNotEmpty()) {
            extensionProperties = extensionProperties + propertyMappings
        }
        // Merge stdlib extension function mappings (e.g. n.countOneBits()) into
        // extensionFunctions so receiver.fn(args) -> ktox_math.fn(receiver, args).
        if (extFnMappings.isNotEmpty()) {
            extensionFunctions = extensionFunctions + extFnMappings
        }

        val pkg = file.packageFqName.asString()
        if (pkg.isNotEmpty()) {
            // Attribute the package comment to the package declaration line.
            writer.sourceLineHint = file.packageDirective?.kotlinLine() ?: 1
            writer.line("-- package: $pkg")
            writer.line()
        }

        emitRequires()

        for (declaration in file.declarations) {
            transpileElement(declaration)
        }

        if (hasMain) {
            writer.line("main()")
        }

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
                "${buildSourcemapTable(dense)})"
        val finalContent = lua.replace(SOURCEMAP_PLACEHOLDER, sourcemapCall)

        return TranspileResult(finalContent, dense)
    }

    // -------------------------------------------------------------------------
    // Property accessors
    // -------------------------------------------------------------------------

    internal fun transpilePropertyAccessors(
        prop: KtProperty,
        owner: KtClassOrObject?,
        isStatic: Boolean,
    ) {
        val className = owner?.name ?: "Unknown"
        val separator = if (isStatic) "." else ":"
        val kotlinName = prop.name ?: return

        // ---- Getter ----
        val nativeGetName = prop.nativeName("get") ?: prop.nativeName()
        val getter = prop.getter

        // Static (companion/object) property with initializer and no explicit getter:
        // emit as a plain table field `ClassName.prop = value`.
        if (isStatic && getter == null && nativeGetName == null && prop.initializer != null) {
            writer.line("$className.$kotlinName = ${makeExpr(owner).expr(prop.initializer!!)}")
            writer.line()
            // Fall through to check for an explicit var setter below.
        } else {
            when {
                getter != null && getter.bodyExpression != null -> {
                    // Explicit getter body
                    val getterName =
                        nativeGetName
                            ?: "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val body = getter.bodyExpression!!
                    if (body is KtBlockExpression) {
                        writer.beginBlock("function $className$separator$getterName()")
                        makeExpr(owner).transpileBlock(body)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$getterName()")
                        writer.line("return ${makeExpr(owner).expr(body)}")
                        writer.endBlock()
                    }
                    writer.line()
                }

                nativeGetName != null -> {
                    // @get:NativeName or @NativeName without explicit getter body -> default accessor
                    writer.beginBlock("function $className$separator$nativeGetName()")
                    writer.line("return self.$kotlinName")
                    writer.endBlock()
                    writer.line()
                }

                getter == null && prop.initializer == null -> {
                    // Abstract / interface property stub
                    val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    writer.line("function $className$separator$getterName() end")
                    writer.line()
                }
            }
        }

        // ---- Setter (only for `var`) ----
        if (prop.isVar) {
            val nativeSetName = prop.nativeName("set")
            val setter = prop.setter

            when {
                setter != null && setter.bodyExpression != null -> {
                    val setterName =
                        nativeSetName
                            ?: "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val paramName = setter.parameter?.name ?: "value"
                    val body = setter.bodyExpression!!
                    if (body is KtBlockExpression) {
                        writer.beginBlock("function $className$separator$setterName($paramName)")
                        makeExpr(owner).transpileBlock(body)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$setterName($paramName)")
                        writer.line(makeExpr(owner).expr(body))
                        writer.endBlock()
                    }
                    writer.line()
                }

                nativeSetName != null -> {
                    // @set:NativeName without explicit setter body -> default accessor
                    writer.beginBlock("function $className$separator$nativeSetName(value)")
                    writer.line("self.$kotlinName = value")
                    writer.endBlock()
                    writer.line()
                }

                setter == null && !isStatic && prop.initializer == null -> {
                    // Abstract / interface var property stub
                    val setterName = "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    writer.beginBlock("function $className$separator$setterName(value)")
                    writer.line("self.$kotlinName = value")
                    writer.endBlock()
                    writer.line()
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Emit `require("â€¦")` lines for every non-wildcard import directive that is
     * not covered by [skipRequirePackages].
     *
     * Resolution order for each import FQN:
     * 1. Look up [symbolIndex] â€” this maps any top-level declaration (including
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
        for (lib in listOf("ktox_math", "ktox_random", "ktox_uuid", "ktox_time", "ktox_datetime")) {
            if (lib in stdlibLibs) writer.line("ktox_require(\"$lib\")")
        }

        val paths = linkedSetOf<String>()
        for (import in file.importDirectives) {
            if (import.isAllUnder) continue
            val fqn = import.importedFqName ?: continue
            val fqnStr = fqn.asString()
            if (skipRequirePackages.any { fqnStr.startsWith(it) }) continue
            // Symbol index wins (handles function/property imports correctly).
            val path = symbolIndex[fqnStr] ?: requirePathFor(fqnStr)
            if (path != "ktox-lib") paths.add(path)
        }
        paths.forEach { writer.line("ktox_require(\"$it\")") }
        writer.line()
    }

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
     * string captures produced by `gsub("â€¦%.lua:(%d+)")`.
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

    /**
     * Resolve the Lua function name for [func], preferring a [com.isycat.ktox.annotations.NativeName]
     * annotation if present.
     */
    internal fun resolveMethodName(func: KtNamedFunction): String =
        func.nativeName() ?: func.name ?: "_anonymous"

    /** Build a comma-separated parameter list. In Lua `:` syntax `self` is implicit. */
    internal fun buildParamList(func: KtNamedFunction): String =
        func.valueParameters.joinToString(", ") {
            it.name
                ?: "_"
        }

    /**
     * Build a comma-separated parameter list for an extension function,
     * prepending `self` to represent the extension receiver.
     */
    internal fun buildExtensionParamList(func: KtNamedFunction): String {
        val valueParams = func.valueParameters.joinToString(", ") { it.name ?: "_" }
        return if (valueParams.isEmpty()) "self" else "self, $valueParams"
    }

    /** Create an [ExpressionTranspiler] wired with the current replacements map. */
    internal fun makeExpr(ownerClass: KtClassOrObject?) =
        ExpressionTranspiler(
            writer,
            ownerClass,
            replacements,
            extensionFunctions,
            staticReceivers,
            extensionProperties,
            classExtensionProperties,
            operatorOverloadClasses,
            stdlibCallMappings,
            stdlibReceiverMappings,
            allFiles,
            this,
        )

    /**
     * Internal implementation of the transpiler context for Lua.
     */
    internal class LuaTranspilerContext(
        override val writer: TranspilerWriter,
        internal val exprTranspiler: ExpressionTranspiler,
        internal val fileTranspiler: LuaFileTranspiler,
    ) : TranspilerContext {
        override fun expr(element: KtElement?): String =
            if (element is KtExpression) exprTranspiler.expr(element) else ""

        override fun transpileDefault(element: KtElement) {
            fileTranspiler.transpileElement(element)
        }

        override fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? =
            fileTranspiler.getTranspiler(transpilerClass)
    }

    /**
     * Scan [file] for every top-level property or function annotated with
     * `@ReplaceReferencesWithLiteral` and return a map of Kotlin name -> literal
     * string value.  These entries will be inlined by [ExpressionTranspiler]
     * whenever their name appears as a reference.
     */
    private fun collectReplacements(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (decl in file.declarations) {
            val literal =
                when (decl) {
                    is KtProperty -> decl.replaceReferencesWithLiteral()
                    is KtNamedFunction -> decl.replaceReferencesWithLiteral()
                    else -> null
                } ?: continue
            val name =
                when (decl) {
                    is KtProperty -> decl.name
                    is KtNamedFunction -> decl.name
                    else -> null
                } ?: continue
            map[name] = literal
        }
        return map
    }

    /**
     * Collect the mapping of Kotlin extension function name -> Lua name for all
     * top-level extension functions declared in this file whose receiver is a
     * primitive-ish type (see [KOTLIN_PRIMITIVE_RECEIVER_TYPES]).
     *
     * Class-receiver extensions are NOT included; they are emitted with colon
     * syntax and dispatched normally at the call site.
     */
    private fun collectExtensionFunctions(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (func in file.declarations.filterIsInstance<KtNamedFunction>()) {
            val receiverText = func.receiverTypeReference?.text ?: continue
            val prefix = luaExtensionPrefix(receiverText) ?: continue
            val kotlinName = func.name ?: continue
            val luaName = func.nativeName() ?: kotlinName
            result[kotlinName] = "${prefix}_$luaName"
        }
        return result
    }

    /**
     * Collect the mapping of Kotlin extension property name -> Lua getter-function
     * name for all top-level extension properties declared in this file whose
     * receiver is a primitive-ish type (see [KOTLIN_PRIMITIVE_RECEIVER_TYPES]).
     *
     * Class-receiver extension properties are NOT included here; they are tracked
     * separately in [collectClassExtensionProperties].
     */
    private fun collectExtensionProperties(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (prop in file.declarations.filterIsInstance<KtProperty>()) {
            val receiverText = prop.receiverTypeReference?.text ?: continue
            val prefix = luaExtensionPrefix(receiverText) ?: continue
            val kotlinName = prop.name ?: continue
            val luaName = prop.nativeName() ?: kotlinName
            result[kotlinName] = "${prefix}_$luaName"
        }
        return result
    }

    /**
     * Collect a mapping from Kotlin extension property name -> Lua method name for
     * top-level extension properties whose receiver is a user-defined (non-primitive)
     * class.  At the call site, `receiver.kotlinName` is routed to
     * `receiver:luaName()` (colon getter call), where `luaName` is the `@NativeName`
     * value when present, otherwise the Kotlin property name.
     */
    private fun collectClassExtensionProperties(): Map<String, String> =
        file.declarations
            .filterIsInstance<KtProperty>()
            .filter { prop ->
                val receiverText = prop.receiverTypeReference?.text ?: return@filter false
                luaExtensionPrefix(receiverText) == null
            }.mapNotNull { prop ->
                val kotlinName = prop.name ?: return@mapNotNull null
                val luaName = prop.nativeName() ?: kotlinName
                kotlinName to luaName
            }.toMap()

    /**
     * Collect the set of names that should use `.` (dot) call syntax rather than
     * `:` (colon) in the generated Lua:
     * - Top-level object declarations (singletons): `object Foo { ... }`
     * - Classes that own a companion object: `class Bar { companion object { ... } }`
     */
    private fun collectStaticReceivers(): Set<String> {
        val result = mutableSetOf<String>()
        for (decl in file.declarations) {
            when (decl) {
                is KtObjectDeclaration -> {
                    decl.name?.let { result.add(it) }
                }

                is KtClass -> {
                    val hasCompanion =
                        decl.body
                            ?.declarations
                            ?.filterIsInstance<KtObjectDeclaration>()
                            ?.any { it.isCompanion() } == true
                    if (hasCompanion) decl.name?.let { result.add(it) }
                }

                else -> {}
            }
        }
        return result
    }

    /**
     * Collect a map of class name -> set of compound-assignment operator method names
     * for every class in this file that defines any of the operators in
     * [ExpressionTranspiler.Companion.COMPOUND_ASSIGN_METHOD_NAMES] (`plusAssign`, `minusAssign`,
     * `timesAssign`, `divAssign`, `remAssign`).
     *
     * Used to detect `obj OP= arg` patterns where `obj` is an instance of such a class,
     * so the transpiler can emit `obj:METHOD(arg)` (in-place mutation) instead of the
     * default re-assignment pattern.
     */
    private fun collectOperatorOverloadClasses(): Map<String, Set<String>> =
        file.declarations
            .filterIsInstance<KtClass>()
            .mapNotNull { cls ->
                val ops =
                    cls.body
                        ?.declarations
                        ?.filterIsInstance<KtNamedFunction>()
                        ?.filter { func ->
                            func.hasModifier(KtTokens.OPERATOR_KEYWORD) &&
                                func.name in ExpressionTranspiler.COMPOUND_ASSIGN_METHOD_NAMES
                        }?.mapNotNull { it.name }
                        ?.toSet()
                if (!ops.isNullOrEmpty()) cls.name?.let { it to ops } else null
            }.toMap()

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
                        for (fn in ExpressionTranspiler.KOTLIN_MATH_FUNCTIONS) {
                            callMappings[fn] = "ktox_math.$fn"
                        }
                        for ((k, v) in ExpressionTranspiler.KOTLIN_MATH_CONSTANTS) {
                            callMappings[k] = v
                        }
                        // Integer extension functions on Int/Long (receiver.fn() syntax).
                        for (fn in KOTLIN_MATH_INT_EXTENSION_FUNCTIONS) {
                            extFnMappings[fn] = "ktox_math.$fn"
                        }
                    } else {
                        // Specific import: map only the requested name.
                        val simpleName = fqn.substringAfterLast('.')
                        val luaConst = ExpressionTranspiler.KOTLIN_MATH_CONSTANTS[simpleName]
                        if (luaConst != null) {
                            callMappings[simpleName] = luaConst
                        } else if (simpleName in ExpressionTranspiler.KOTLIN_MATH_FUNCTIONS) {
                            callMappings[simpleName] = "ktox_math.$simpleName"
                            // Integer extension functions are also receiver-style; register in both maps.
                            if (simpleName in KOTLIN_MATH_INT_EXTENSION_FUNCTIONS) {
                                extFnMappings[simpleName] = "ktox_math.$simpleName"
                            }
                        } else if (simpleName in KOTLIN_MATH_INT_EXTENSION_FUNCTIONS) {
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

        return StdlibMappings(callMappings, receiverMappings, propertyMappings, extFnMappings)
    }

    /** Holds the four mapping tables produced by [collectStdlibMappings]. */
    private data class StdlibMappings(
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
        return libs
    }
}
