package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.KtTranspilerOverride
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.TranspilerWriter
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.replaceReferencesWithLiteral
import com.isycat.ktox.lua.transpiler.KtToLuaFileTranspiler.Companion.DEFAULT_SKIP_REQUIRE_PACKAGES
import com.isycat.ktox.lua.transpiler.KtToLuaFileTranspiler.Companion.KOTLIN_PRIMITIVE_RECEIVER_TYPES
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtInitializerList
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtUserType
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
class KtToLuaFileTranspiler(
    private val file: KtFile,
    private val skipRequirePackages: Set<String> = DEFAULT_SKIP_REQUIRE_PACKAGES,
    private val rootNamespace: String = "",
    private val symbolIndex: Map<String, String> = emptyMap(),
    private val kotlinRelativePath: String = file.name,
    private val allFiles: List<KtFile> = listOf(file),
) {
    private val transpilerCache = mutableMapOf<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>>()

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
         * Maps Kotlin binary operator method names to their Lua metamethod names.
         * All of these are emitted as `function(a, b) return a:METHOD(b) end`.
         *
         * To add support for a new binary operator metamethod, add an entry here.
         */
        val BINARY_OPERATOR_METAMETHODS: Map<String, String> =
            mapOf(
                "plus" to "__add",
                "minus" to "__sub",
                "times" to "__mul",
                "div" to "__div",
                "rem" to "__mod",
                "equals" to "__eq",
            )

        /**
         * Maps Kotlin unary operator method names to their Lua metamethod names.
         * All of these are emitted as `function(a) return a:METHOD() end`.
         *
         * To add support for a new unary operator metamethod, add an entry here.
         */
        val UNARY_OPERATOR_METAMETHODS: Map<String, String> =
            mapOf(
                "unaryMinus" to "__unm",
                "toString" to "__tostring",
            )

        /**
         * Returns the Lua function-name prefix for an extension on [receiverTypeText],
         * or `null` when the receiver is a user-defined (non-primitive) class.
         *
         * The base type name (stripping generic parameters and nullability) is
         * lower-cased to match Lua naming conventions, e.g.:
         *   `"String"` -> `"string"`,  `"List<Int>"` -> `"list"`.
         */
        fun luaExtensionPrefix(receiverTypeText: String): String? {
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
    private var hasMain = false

    fun transpile(): String = doTranspile().lua

    /**
     * Like [transpile] but also returns a dense [com.isycat.ktox.core.TranspileResult.mapping] that
     * covers every Lua line (1-based) of the generated file.
     *
     * The mapping is built by forward-filling the [LuaWriter]'s sparse mapping:
     * any Lua line that was produced without a hint (blank lines, structural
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
            transpileTopLevel(declaration)
        }

        if (hasMain) {
            writer.line("main()")
        }

        val lua = writer.toString()

        // Forward-fill the sparse mapping to achieve full Lua-line coverage.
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
        val finalLua = lua.replace(SOURCEMAP_PLACEHOLDER, sourcemapCall)

        return TranspileResult(finalLua, dense)
    }

    // -------------------------------------------------------------------------
    // Top-level dispatch
    // -------------------------------------------------------------------------

    private fun transpileTopLevel(declaration: KtDeclaration) {
        writer.sourceLineHint = declaration.kotlinLine()
        when (declaration) {
            is KtClass -> {
                if (declaration.isInterface()) {
                    transpileInterface(declaration)
                } else if (declaration.isEnum()) {
                    transpileEnum(declaration)
                } else {
                    transpileClass(declaration)
                }
            }

            is KtObjectDeclaration -> {
                transpileObject(declaration)
            }

            is KtNamedFunction -> {
                transpileTopLevelFunction(declaration)
            }

            is KtProperty -> {
                transpileTopLevelProperty(declaration)
            }

            else -> {
                val name = (declaration as? KtNamedDeclaration)?.name ?: "?"
                writer.line(
                    "error(\"ktox: unsupported top-level declaration (${declaration::class.simpleName}): $name\")",
                )
            }
        }
    }

    internal fun transpileMember(
        member: KtDeclaration,
        className: String,
        isStatic: Boolean,
    ) {
        transpileClassMember(member, className, isStatic)
    }

    // -------------------------------------------------------------------------
    // Interface
    // -------------------------------------------------------------------------

    private fun transpileInterface(iface: KtClass) {
        val name = iface.name ?: return
        writer.line("-- Interface: $name")
        writer.line("local $name = {}")
        writer.line("$name.__index = $name")
        writer.line()

        iface.body?.let { body ->
            for (member in body.declarations) {
                when (member) {
                    is KtNamedFunction -> {
                        val funcName = resolveMethodName(member)
                        val params = buildParamList(member)
                        writer.line("function $name:$funcName($params) end")
                    }

                    is KtProperty -> {
                        // Default stub getter/setter
                        val getterName =
                            member.nativeName("get") ?: member.nativeName()
                                ?: "get${(member.name ?: "").replaceFirstChar { it.uppercaseChar() }}"
                        writer.line("function $name:$getterName() end")
                    }

                    else -> {}
                }
            }
        }
        writer.line()
    }

    // -------------------------------------------------------------------------
    // Enum class
    // -------------------------------------------------------------------------

    private fun transpileEnum(enum: KtClass) {
        val name = enum.name ?: return
        writer.line("local $name = {}")
        writer.line()

        enum.body?.enumEntries?.forEach { entry ->
            val kotlinName = entry.name ?: return@forEach
            val nativeName = entry.nativeName() ?: kotlinName

            // Enum entries may carry constructor arguments, e.g. `INVALID(0)`.
            // Navigate explicitly through KtInitializerList -> KtSuperTypeCallEntry
            // to avoid accidentally picking up a KtValueArgumentList belonging to
            // an annotation like @NativeName("...") on the same entry.
            val firstArgExpr =
                PsiTreeUtil
                    .getChildOfType(entry, KtInitializerList::class.java)
                    ?.children
                    ?.filterIsInstance<KtSuperTypeCallEntry>()
                    ?.firstOrNull()
                    ?.valueArgumentList
                    ?.arguments
                    ?.firstOrNull()
                    ?.getArgumentExpression()

            val value =
                if (firstArgExpr is KtExpression) {
                    makeExpr(null).expr(firstArgExpr)
                } else {
                    "\"$nativeName\""
                }

            writer.line("$name.$kotlinName = $value")
        }
        writer.line()
    }

    // -------------------------------------------------------------------------
    // Object declaration  (singleton / companion)
    // -------------------------------------------------------------------------

    private fun transpileObject(
        obj: KtObjectDeclaration,
        outerName: String? = null,
    ) {
        if (obj.isCompanion()) {
            // Companion object: emit members directly as static members of the outer class table.
            // No new table is created â€” the class table already exists.
            val name = outerName ?: return
            obj.body?.let { body ->
                for (member in body.declarations) {
                    transpileClassMember(member, name, isStatic = true)
                }
            }
            return
        }

        val name = obj.name ?: return
        // Object declarations are global singletons so they can be accessed from other files.
        writer.line("$name = {}")
        writer.line()

        obj.body?.let { body ->
            for (member in body.declarations) {
                transpileClassMember(member, name, isStatic = true)
            }
        }
        writer.line()
    }

    // -------------------------------------------------------------------------
    // Class
    // -------------------------------------------------------------------------

    private fun transpileClass(cls: KtClass) {
        // 1. Check for annotation-driven transpiler overrides
        val override = findTranspilerOverride(cls)
        if (override != null) {
            val context = LuaTranspilerContext(writer, makeExpr(cls.name), this)
            val transpiler = context.getTranspiler(override.first) as? KtClassTranspiler
            if (transpiler != null) {
                transpiler.transpileClassDeclaration(cls, context)
                return
            }
        }

        // 2. Fall back to default lowering
        transpileClassMetatable(cls)
    }

    /**
     * Lua metatable lowering (default):
     * ```lua
     * local ClassName = {}
     * ClassName.__index = ClassName
     * function ClassName:new(...)
     *     local self = setmetatable({}, ClassName)
     *     return self
     * end
     * ```
     */
    private fun transpileClassMetatable(cls: KtClass) {
        val name = cls.name ?: return
        val superTypes = cls.superTypeListEntries
        val superClass =
            superTypes
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        // Class table setup â€” global (no local) so the class can be required from other files
        if (superClass != null) {
            writer.line("$name = setmetatable({}, {__index = $superClass})")
        } else {
            writer.line("$name = {}")
        }
        writer.line("$name.__index = $name")
        // Operator metamethods (e.g. __add, __sub) for any `operator fun` in the class.
        emitOperatorMetamethods(cls, name)
        writer.line()

        // Constructor â€” emitted as ClassName:new(...)
        val ctor = cls.primaryConstructor
        val ctorParams = ctor?.valueParameters ?: emptyList()
        val paramNames = ctorParams.joinToString(", ") { it.name ?: "_" }

        writer.beginBlock("function $name:new($paramNames)")
        if (superClass != null) {
            val superArgs =
                superTypes
                    .filterIsInstance<KtSuperTypeCallEntry>()
                    .firstOrNull()
                    ?.valueArgumentList
                    ?.arguments
                    ?.joinToString(", ") { makeExpr(null).expr(it.getArgumentExpression()) }
                    ?: ""
            writer.line("local self = $superClass:new($superArgs)")
            writer.line("setmetatable(self, $name)")
        } else {
            writer.line("local self = setmetatable({}, $name)")
        }

        // Property backing fields from constructor parameters
        for (param in ctorParams) {
            if (param.hasValOrVar()) {
                writer.line("self.${param.name} = ${param.name}")
            }
        }

        // Primary constructor body (init block)
        cls.body
            ?.declarations
            ?.filterIsInstance<KtAnonymousInitializer>()
            ?.forEach { init ->
                val body = init.body as? KtBlockExpression ?: return@forEach
                makeExpr(name).transpileBlock(body)
            }

        // Non-constructor, non-function member properties (backing fields)
        cls.body
            ?.declarations
            ?.filterIsInstance<KtProperty>()
            ?.filter { !it.isLocal }
            ?.forEach { prop ->
                val init = prop.initializer
                if (init != null) {
                    writer.line("self.${prop.name} = ${makeExpr(name).expr(init)}")
                } else {
                    writer.line("self.${prop.name} = nil")
                }
            }

        writer.line("return self")
        writer.endBlock()
        writer.line()

        // Members
        cls.body?.let { body ->
            for (member in body.declarations) {
                transpileClassMember(member, name, isStatic = false)
            }
        }

        // Data class: auto-generate equals(), toString(), copy(), componentN()
        if (cls.isData()) {
            emitDataClassMethods(cls, name, ctorParams)
        }

        writer.line()
    }

    /**
     * Emit Lua metamethods for every `operator fun` (or override of special
     * functions like `toString` / `equals`) defined in [cls].
     *
     * Kotlin operator function names are mapped to standard Lua metamethods:
     * - `plus`      -> `__add`
     * - `minus`     -> `__sub`
     * - `times`     -> `__mul`
     * - `div`       -> `__div`
     * - `rem`       -> `__mod`
     * - `unaryMinus`-> `__unm`
     * - `equals`    -> `__eq`  (also triggered by `override fun equals`)
     * - `compareTo` -> `__lt` and `__le`
     * - `toString`  -> `__tostring`  (also triggered by `override fun toString`)
     * - `invoke`    -> `__call`
     * - `set`       -> `__newindex`
     *
     * For `get`, an `__index` function is emitted that first checks for methods
     * via `rawget` (preserving normal `:method()` dispatch) before delegating
     * to `obj:get(key)`.
     */
    private fun emitOperatorMetamethods(
        cls: KtClass,
        className: String,
    ) {
        // Collect operator functions AND override toString/equals (which have
        // Lua metamethod equivalents even though they're not `operator` in Kotlin).
        val funcs =
            cls.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.filter { func ->
                    func.hasModifier(KtTokens.OPERATOR_KEYWORD) ||
                        (
                            func.hasModifier(KtTokens.OVERRIDE_KEYWORD) &&
                                (func.name == "toString" || func.name == "equals" || func.name == "hashCode")
                        )
                }
                ?: return

        var hasGetOperator = false
        for (func in funcs) {
            val funcName = func.nativeName() ?: func.name ?: continue
            val binaryMeta = BINARY_OPERATOR_METAMETHODS[funcName]
            val unaryMeta = UNARY_OPERATOR_METAMETHODS[funcName]
            when {
                binaryMeta != null -> {
                    writer.line("$className.$binaryMeta = function(a, b) return a:$funcName(b) end")
                }

                unaryMeta != null -> {
                    writer.line("$className.$unaryMeta = function(a) return a:$funcName() end")
                }

                funcName == "compareTo" -> {
                    writer.line("$className.__lt = function(a, b) return a:$funcName(b) < 0 end")
                    writer.line("$className.__le = function(a, b) return a:$funcName(b) <= 0 end")
                }

                funcName == "invoke" -> {
                    writer.line("$className.__call = function(a, ...) return a:$funcName(...) end")
                }

                funcName == "get" -> {
                    hasGetOperator = true
                }

                funcName == "set" -> {
                    writer.line("$className.__newindex = function(obj, k, v) obj:$funcName(k, v) end")
                }
            }
        }

        // `get` operator: override __index with a function that preserves method
        // dispatch while delegating unknown keys to obj:get(key).
        if (hasGetOperator) {
            writer.line("$className.__index = function(obj, key)")
            writer.line("    local v = rawget($className, key)")
            writer.line("    if v ~= nil then return v end")
            writer.line("    return obj:get(key)")
            writer.line("end")
        }
    }

    // -------------------------------------------------------------------------
    // Data class auto-generated methods
    // -------------------------------------------------------------------------

    /**
     * Emit Lua equivalents of the methods auto-generated by Kotlin for a `data class`:
     * - `equals(other)` compares all constructor-parameter fields; also sets `__eq`
     * - `toString()` formats the class name and field values; also sets `__tostring`
     * - `copy(...)` returns a new instance with optional field overrides (positional)
     * - `component1()`, `component2()`, â€¦ return individual constructor-parameter fields
     *
     * Only methods not already explicitly defined in the class body are emitted.
     */
    private fun emitDataClassMethods(
        cls: KtClass,
        name: String,
        ctorParams: List<KtParameter>,
    ) {
        val definedMethods =
            cls.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.mapNotNull { it.name }
                ?.toSet() ?: emptySet()

        val fields = ctorParams.mapNotNull { it.name }

        // equals()
        if ("equals" !in definedMethods) {
            writer.beginBlock("function $name:equals(other)")
            if (fields.isEmpty()) {
                writer.line("return true")
            } else {
                val checks = fields.joinToString(" and ") { "self.$it == other.$it" }
                writer.line("return $checks")
            }
            writer.endBlock()
            writer.line("$name.__eq = function(a, b) return a:equals(b) end")
            writer.line()
        }

        // toString()
        if ("toString" !in definedMethods) {
            writer.beginBlock("function $name:toString()")
            if (fields.isEmpty()) {
                writer.line("return \"$name()\"")
            } else {
                val parts =
                    fields.joinToString(""" .. ", " .. """) {
                        "\"$it=\" .. tostring(self.$it)"
                    }
                writer.line("return \"$name(\" .. $parts .. \")\"")
            }
            writer.endBlock()
            writer.line("$name.__tostring = function(a) return a:toString() end")
            writer.line()
        }

        // copy()
        if ("copy" !in definedMethods) {
            val params = fields.joinToString(", ")
            writer.beginBlock("function $name:copy($params)")
            for (f in fields) {
                writer.line("if $f == nil then $f = self.$f end")
            }
            writer.line("return $name:new($params)")
            writer.endBlock()
            writer.line()
        }

        // componentN()
        for ((i, field) in fields.withIndex()) {
            val compName = "component${i + 1}"
            if (compName !in definedMethods) {
                writer.beginBlock("function $name:$compName()")
                writer.line("return self.$field")
                writer.endBlock()
                writer.line()
            }
        }
    }

    private fun transpileClassMember(
        member: KtDeclaration,
        className: String,
        isStatic: Boolean,
    ) {
        writer.sourceLineHint = member.kotlinLine()
        when (member) {
            is KtNamedFunction -> {
                transpileMethod(member, className, isStatic)
            }

            is KtProperty -> {
                transpilePropertyAccessors(member, className, isStatic)
            }

            is KtObjectDeclaration -> {
                if (member.isCompanion()) transpileObject(member, className)
            }

            is KtClass -> {
                if (member.isEnum()) transpileEnum(member) else transpileClass(member)
            }

            is KtAnonymousInitializer -> { // handled in constructor above
            }

            else -> {}
        }
    }

    // -------------------------------------------------------------------------
    // Method
    // -------------------------------------------------------------------------

    private fun transpileMethod(
        func: KtNamedFunction,
        className: String,
        isStatic: Boolean,
    ) {
        val funcName = resolveMethodName(func)
        val params = buildParamList(func)
        val separator = if (isStatic) "." else ":"

        when (val body = func.bodyExpression) {
            is KtBlockExpression -> {
                writer.beginBlock("function $className$separator$funcName($params)")
                makeExpr(className).transpileBlock(body)
                writer.endBlock()
            }

            null -> {
                // abstract / interface stub
                writer.line("function $className$separator$funcName($params) end")
            }

            else -> {
                // Expression body  fun foo() = expr
                writer.beginBlock("function $className$separator$funcName($params)")
                writer.line("return ${makeExpr(className).expr(body)}")
                writer.endBlock()
            }
        }
        writer.line()
    }

    // -------------------------------------------------------------------------
    // Property accessors
    // -------------------------------------------------------------------------

    private fun transpilePropertyAccessors(
        prop: KtProperty,
        className: String,
        isStatic: Boolean,
    ) {
        val separator = if (isStatic) "." else ":"
        val kotlinName = prop.name ?: return

        // ---- Getter ----
        val nativeGetName = prop.nativeName("get") ?: prop.nativeName()
        val getter = prop.getter

        // Static (companion/object) property with initializer and no explicit getter:
        // emit as a plain table field `ClassName.prop = value`.
        if (isStatic && getter == null && nativeGetName == null && prop.initializer != null) {
            writer.line("$className.$kotlinName = ${makeExpr(null).expr(prop.initializer!!)}")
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
                        makeExpr(className).transpileBlock(body)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$getterName()")
                        writer.line("return ${makeExpr(className).expr(body)}")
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
                        makeExpr(className).transpileBlock(body)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$setterName($paramName)")
                        writer.line(makeExpr(className).expr(body))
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
    // Top-level function
    // -------------------------------------------------------------------------

    private fun transpileTopLevelFunction(func: KtNamedFunction) {
        // @ReplaceReferencesWithLiteral functions are inlined at call sites; skip.
        if (func.replaceReferencesWithLiteral() != null) return

        // `fun defaultScript()` (no parameters) is the Lua script entry point â€”
        // emit its body as top-level Lua statements without a function wrapper.
        if (func.name == "defaultScript" && func.valueParameters.isEmpty()) {
            val body = func.bodyExpression as? KtBlockExpression ?: return
            makeExpr(null).transpileBlock(body)
            writer.line()
            return
        }

        // `fun main()` (no parameters) is emitted as a local function plus a
        // trailing call, so that requiring the file from another Lua module
        // does not pollute the global namespace.
        if (func.name == "main" && func.valueParameters.isEmpty()) {
            val body = func.bodyExpression as? KtBlockExpression ?: return
            writer.beginBlock("local function main()")
            makeExpr(null).transpileBlock(body)
            writer.endBlock()
            writer.line()
            hasMain = true
            return
        }

        val kotlinName = func.nativeName() ?: func.name ?: return
        val receiverTypeRef = func.receiverTypeReference

        if (receiverTypeRef != null) {
            // Extension function: dispatch on receiver type.
            val receiverText = receiverTypeRef.text
            val prefix = luaExtensionPrefix(receiverText)
            if (prefix != null) {
                // Primitive receiver: emit as `function prefix_name(self, ...)`
                val luaName = "${prefix}_$kotlinName"
                val params = buildExtensionParamList(func)
                when (val body = func.bodyExpression) {
                    is KtBlockExpression -> {
                        writer.beginBlock("function $luaName($params)")
                        makeExpr(null).transpileBlock(body)
                        writer.endBlock()
                    }

                    null -> {
                        writer.line("function $luaName($params) end")
                    }

                    else -> {
                        writer.beginBlock("function $luaName($params)")
                        writer.line("return ${makeExpr(null).expr(body)}")
                        writer.endBlock()
                    }
                }
            } else {
                // Class receiver: emit as `function ClassName:name(...)` (colon style)
                val baseType = receiverText.substringBefore("<").substringBefore("?").trim()
                val params = buildParamList(func) // self is implicit via colon syntax
                when (val body = func.bodyExpression) {
                    is KtBlockExpression -> {
                        writer.beginBlock("function $baseType:$kotlinName($params)")
                        makeExpr(null).transpileBlock(body)
                        writer.endBlock()
                    }

                    null -> {
                        writer.line("function $baseType:$kotlinName($params) end")
                    }

                    else -> {
                        writer.beginBlock("function $baseType:$kotlinName($params)")
                        writer.line("return ${makeExpr(null).expr(body)}")
                        writer.endBlock()
                    }
                }
            }
            writer.line()
            return
        }

        val name = kotlinName
        val params = buildParamList(func)

        when (val body = func.bodyExpression) {
            is KtBlockExpression -> {
                writer.beginBlock("function $name($params)")
                makeExpr(null).transpileBlock(body)
                writer.endBlock()
            }

            null -> {
                writer.line("function $name($params) end")
            }

            else -> {
                writer.beginBlock("function $name($params)")
                writer.line("return ${makeExpr(null).expr(body)}")
                writer.endBlock()
            }
        }
        writer.line()
    }

    // -------------------------------------------------------------------------
    // Top-level property
    // -------------------------------------------------------------------------

    private fun transpileTopLevelProperty(prop: KtProperty) {
        // @ReplaceReferencesWithLiteral properties are inlined at reference sites; skip.
        if (prop.replaceReferencesWithLiteral() != null) return

        // Extension property: `val ReceiverType.propName: T get() = ...`
        // Dispatch on receiver type to determine the Lua naming/style.
        if (prop.receiverTypeReference != null) {
            val kotlinName = prop.nativeName() ?: prop.name ?: return
            val receiverText = prop.receiverTypeReference!!.text
            val prefix = luaExtensionPrefix(receiverText)
            val getter = prop.getter

            if (prefix != null) {
                // Primitive receiver: emit as `function prefix_name(self)`
                val luaName = "${prefix}_$kotlinName"
                when {
                    getter != null && getter.bodyExpression != null -> {
                        val body = getter.bodyExpression!!
                        if (body is KtBlockExpression) {
                            writer.beginBlock("function $luaName(self)")
                            makeExpr(null).transpileBlock(body)
                            writer.endBlock()
                        } else {
                            writer.beginBlock("function $luaName(self)")
                            writer.line("return ${makeExpr(null).expr(body)}")
                            writer.endBlock()
                        }
                    }

                    prop.initializer != null -> {
                        writer.beginBlock("function $luaName(self)")
                        writer.line("return ${makeExpr(null).expr(prop.initializer!!)}")
                        writer.endBlock()
                    }

                    else -> {
                        writer.line("function $luaName(self) end")
                    }
                }
            } else {
                // Class receiver: emit as `function ClassName:name()` (colon style)
                val baseType = receiverText.substringBefore("<").substringBefore("?").trim()
                when {
                    getter != null && getter.bodyExpression != null -> {
                        val body = getter.bodyExpression!!
                        if (body is KtBlockExpression) {
                            writer.beginBlock("function $baseType:$kotlinName()")
                            makeExpr(null).transpileBlock(body)
                            writer.endBlock()
                        } else {
                            writer.beginBlock("function $baseType:$kotlinName()")
                            writer.line("return ${makeExpr(null).expr(body)}")
                            writer.endBlock()
                        }
                    }

                    prop.initializer != null -> {
                        writer.beginBlock("function $baseType:$kotlinName()")
                        writer.line("return ${makeExpr(null).expr(prop.initializer!!)}")
                        writer.endBlock()
                    }

                    else -> {
                        writer.line("function $baseType:$kotlinName() end")
                    }
                }
            }
            writer.line()
            return
        }

        val name = prop.nativeName() ?: prop.name ?: return
        val init = prop.initializer
        val value = if (init != null) makeExpr(null).expr(init) else "nil"
        writer.line("$name = $value")
        writer.line()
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
    private fun resolveMethodName(func: KtNamedFunction): String =
        func.nativeName() ?: func.name ?: "_anonymous"

    /** Build a comma-separated parameter list. In Lua `:` syntax `self` is implicit. */
    private fun buildParamList(func: KtNamedFunction): String =
        func.valueParameters.joinToString(", ") {
            it.name
                ?: "_"
        }

    /**
     * Build a comma-separated parameter list for an extension function,
     * prepending `self` to represent the extension receiver.
     */
    private fun buildExtensionParamList(func: KtNamedFunction): String {
        val valueParams = func.valueParameters.joinToString(", ") { it.name ?: "_" }
        return if (valueParams.isEmpty()) "self" else "self, $valueParams"
    }

    /** Create an [ExpressionTranspiler] wired with the current replacements map. */
    private fun makeExpr(ownerClass: String?) =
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

    internal fun findTranspilerOverride(
        annotated: KtAnnotated,
    ): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        // 1. Direct check
        findTranspilerOverrideDirect(annotated)?.let { return it }

        // 2. Transitive check (for classes/interfaces)
        if (annotated is KtClass) {
            val superTypes = annotated.superTypeListEntries
            for (entry in superTypes) {
                val typeName =
                    (entry.typeReference?.typeElement as? KtUserType)?.referencedName
                        ?: entry.typeReference
                            ?.text
                            ?.substringBefore("<")
                            ?.substringBefore("(")
                            ?.trim()

                if (typeName != null) {
                    // Try to find the superclass in all files to recurse
                    val superCls =
                        allFiles
                            .flatMap { it.declarations }
                            .filterIsInstance<KtClass>()
                            .firstOrNull { it.name == typeName }

                    if (superCls != null) {
                        findTranspilerOverride(superCls)?.let { return it }
                    } else {
                        // If not in source, it might be a library class.
                        // We can't easily check library class annotations via PSI,
                        // but we can try to resolve the FQN and use reflection.
                        val fqn = resolveFqn(typeName, annotated.containingKtFile)
                        if (fqn != null) {
                            try {
                                val cls = Class.forName(fqn)
                                findTranspilerOverrideReflection(cls)?.let { return it }
                            } catch (e: Exception) {
                                throw IllegalStateException(
                                    "Could not find class $typeName. " +
                                        "Investigate: This used to be skipped.",
                                    e,
                                )
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun findTranspilerOverrideDirect(
        annotated: KtAnnotated,
    ): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        for (entry in annotated.annotationEntries) {
            val shortName = entry.shortName?.asString() ?: continue

            // a. Check PSI declarations in allFiles
            for (f in allFiles) {
                val decl =
                    f.declarations
                        .filterIsInstance<KtClass>()
                        .firstOrNull { it.isAnnotation() && it.name == shortName } ?: continue

                val overrideEntry =
                    decl.annotationEntries.firstOrNull {
                        it.shortName?.asString() == KtTranspilerOverride::class.simpleName
                    } ?: continue

                val transpilerClass: KClass<out KtElementTranspiler<*>> =
                    classArgument(overrideEntry, 0)
                        ?: continue
                val target = enumArgument(overrideEntry, 1) ?: continue
                return transpilerClass to target
            }

            // b. Check Reflection (for library annotations)
            val fqn = resolveFqn(shortName, annotated.containingKtFile)
            if (fqn != null) {
                try {
                    val cls = Class.forName(fqn)
                    findTranspilerOverrideReflection(cls)?.let { return it }
                } catch (e: Exception) {
                    throw IllegalStateException(
                        "Could not find annotation $fqn." +
                            "Investigate: This used to be skipped.",
                        e,
                    )
                }
            }
        }
        return null
    }

    private fun findTranspilerOverrideReflection(
        cls: Class<*>,
    ): Pair<KClass<out KtElementTranspiler<*>>, String>? {
        val override = cls.getAnnotation(KtTranspilerOverride::class.java)
        if (override != null) {
            return override.transpilerClass to override.target.name
        }
        // Also check if any of its annotations have it (recursive meta-annotation)
        for (ann in cls.annotations) {
            val meta = ann.annotationClass.java.getAnnotation(KtTranspilerOverride::class.java)
            if (meta != null) {
                return meta.transpilerClass to meta.target.name
            }
        }

        // Check superclasses/interfaces for transitive inheritance of the override logic
        for (iface in cls.interfaces) {
            findTranspilerOverrideReflection(iface)?.let { return it }
        }
        if (cls.superclass != null && cls.superclass != Any::class.java) {
            findTranspilerOverrideReflection(cls.superclass)?.let { return it }
        }

        return null
    }

    private fun resolveFqn(
        shortName: String,
        file: KtFile,
    ): String? {
        // 1. Check explicit imports
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            if (fqn.endsWith(".$shortName") || fqn == shortName) {
                return fqn
            }
            if (import.isAllUnder) {
                // We can't be 100% sure, but we can try to guess or just return null
                // For Dota2Class, we know it's in com.isycat.ktox.lua.dota
                if (fqn == "com.isycat.ktox.lua.dota") {
                    return "com.isycat.ktox.lua.dota.$shortName"
                }
            }
        }
        // 2. Check current package
        val pkg = file.packageFqName.asString()
        if (pkg.isNotEmpty()) {
            // Check if it exists in the same package (PSI check already covers this mostly)
            return "$pkg.$shortName"
        }
        // 3. Fallback to common packages
        return shortName
    }

    /**
     * Internal implementation of the transpiler context for Lua.
     */
    internal class LuaTranspilerContext(
        override val writer: TranspilerWriter,
        private val exprTranspiler: ExpressionTranspiler,
        private val fileTranspiler: KtToLuaFileTranspiler,
    ) : TranspilerContext {
        override fun expr(element: KtElement?): String =
            if (element is KtExpression) exprTranspiler.expr(element) else ""

        override fun transpileDefault(element: KtElement) {
            when (element) {
                is KtClass -> {
                    // Default fallback is METATABLE lowering.
                    fileTranspiler.transpileClassMetatable(element)
                }

                is KtDeclaration -> {
                    // This handles both top-level and class members.
                    // For members, we need to know the class name.
                    val className = exprTranspiler.getOwnerClass()
                    if (className != null) {
                        fileTranspiler.transpileMember(element, className, false)
                    } else {
                        fileTranspiler.transpileTopLevel(element)
                    }
                }
            }
        }

        override fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? {
            @Suppress("UNCHECKED_CAST")
            fileTranspiler.transpilerCache[transpilerClass]?.let { return it as T }
            val transpiler = fileTranspiler.instantiateTranspiler(transpilerClass)
            if (transpiler != null) {
                fileTranspiler.transpilerCache[transpilerClass] = transpiler
            }
            return transpiler
        }
    }

    /**
     * Instantiates a transpiler class.
     */
    fun <T : KtElementTranspiler<*>> instantiateTranspiler(transpilerClass: KClass<T>): T? =
        try {
            transpilerClass.java.getDeclaredConstructor().newInstance()
        } catch (e: Exception) {
            null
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

    private fun classArgument(
        entry: KtAnnotationEntry,
        index: Int,
    ): KClass<out KtElementTranspiler<*>>? {
        val arg = entry.valueArguments.getOrNull(index) ?: return null
        val expr = arg.getArgumentExpression() ?: return null
        val shortName = expr.text.removeSuffix("::class")

        // We try to resolve the FQN of the class using the imports in the file.
        val fqn = resolveFqn(shortName, entry.containingKtFile) ?: shortName

        return try {
            @Suppress("UNCHECKED_CAST")
            Class.forName(fqn).kotlin as KClass<out KtElementTranspiler<*>>
        } catch (e: Exception) {
            null
        }
    }

    private fun enumArgument(
        entry: KtAnnotationEntry,
        index: Int,
    ): String? {
        val arg = entry.valueArguments.getOrNull(index) ?: return null
        val expr = arg.getArgumentExpression() ?: return null
        return expr.text.substringAfterLast('.')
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
                                func.name in ExpressionTranspiler.Companion.COMPOUND_ASSIGN_METHOD_NAMES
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
                // â”€â”€ kotlin.math â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
                fqn == "kotlin.math" || fqn.startsWith("kotlin.math.") -> {
                    if (import.isAllUnder || fqn == "kotlin.math") {
                        // Wildcard import: map all known kotlin.math functions.
                        for (fn in ExpressionTranspiler.Companion.KOTLIN_MATH_FUNCTIONS) {
                            callMappings[fn] = "ktox_math.$fn"
                        }
                        for ((k, v) in ExpressionTranspiler.Companion.KOTLIN_MATH_CONSTANTS) {
                            callMappings[k] = v
                        }
                        // Integer extension functions on Int/Long (receiver.fn() syntax).
                        for (fn in KOTLIN_MATH_INT_EXTENSION_FUNCTIONS) {
                            extFnMappings[fn] = "ktox_math.$fn"
                        }
                    } else {
                        // Specific import: map only the requested name.
                        val simpleName = fqn.substringAfterLast('.')
                        val luaConst = ExpressionTranspiler.Companion.KOTLIN_MATH_CONSTANTS[simpleName]
                        if (luaConst != null) {
                            callMappings[simpleName] = luaConst
                        } else if (simpleName in ExpressionTranspiler.Companion.KOTLIN_MATH_FUNCTIONS) {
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

                // â”€â”€ kotlin.random â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
                fqn == "kotlin.random.Random" || fqn.startsWith("kotlin.random.") -> {
                    receiverMappings["Random"] = "ktox_random"
                }

                // â”€â”€ kotlin.uuid â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
                fqn == "kotlin.uuid.Uuid" || fqn.startsWith("kotlin.uuid.") -> {
                    receiverMappings["Uuid"] = "ktox_uuid"
                }

                // â”€â”€ kotlin.time â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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

                // â”€â”€ kotlinx.datetime â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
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
