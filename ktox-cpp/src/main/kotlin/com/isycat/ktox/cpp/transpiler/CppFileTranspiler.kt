package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtElementTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtFileTranspiler
import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspileResult
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.TranspilerWriter
import com.isycat.ktox.core.collectOperatorOverloadClasses
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolveImportedClassNativeName
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.KtTypeParameter
import kotlin.reflect.KClass

class CppFileTranspiler(
    file: KtFile,
    private val skipIncludePackages: Set<String> = DEFAULT_SKIP_INCLUDE_PACKAGES,
    private val rootNamespace: String = "",
    private val symbolIndex: Map<String, String> = emptyMap(),
    allFiles: List<KtFile>,
    failOnUnsupported: Boolean = true,
) : KtFileTranspiler(file, allFiles, failOnUnsupported) {
    internal val writer = CppWriter()

    override val operatorOverloadClasses by lazy { file.collectOperatorOverloadClasses() }

    /**
     * Maps Kotlin extension function name → C++ free-function name for top-level
     * extension functions declared in this file.  At call sites,
     * `receiver.fn(args)` is emitted as `fn(receiver, args)`.
     */
    internal val extensionFunctions: Map<String, String> by lazy { collectExtensionFunctions() }

    /**
     * All property names (across all classes in the file) that have explicit getters or `by lazy`
     * delegates.  At call sites `receiver.prop` is emitted as `receiver.getProp()`.
     */
    internal val computedPropertyNames: Set<String> by lazy { collectComputedPropertyNames() }

    /**
     * All `var` property names in classes that have an explicit setter body.
     * At assignment sites `receiver.prop = value` is emitted as `receiver.setProp(value)`.
     */
    internal val settablePropertyNames: Set<String> by lazy { collectSettablePropertyNames() }

    /** Names of `enum class` declarations in this file. */
    internal val enumClassNames: Set<String> by lazy {
        file.declarations
            .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
            .filter { it.isEnum() }
            .mapNotNull { it.name }
            .toSet()
    }

    /** Names of `object` declarations that are singleton (non-companion), visible from this file. */
    internal val objectSingletonNames: Set<String> by lazy { collectObjectSingletonNames() }

    /**
     * The user-class classifier: WHICH emission kind each visible class takes (reference,
     * value, enum, native, …). Every representation decision — shared_ptr wrapping,
     * `->` vs `.`, make_shared construction, eq routing — consults this one index.
     */
    internal val typeModel: CppTypeModel by lazy { CppTypeModel(allFiles) }

    /** Per-file counter naming the local structs behavior object literals emit. */
    private var objectLiteralCounter = 0

    internal fun nextObjectLiteralId(): Int = objectLiteralCounter++

    /** Names of classes that have a companion object, visible from this file. */
    internal val companionClasses: Set<String> by lazy { collectClassesWithCompanions() }

    private fun collectExtensionFunctions(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        // Every extension VISIBLE to this file routes — own declarations, same-package files,
        // imports (KTOX-ISSUES #16). First-wins keeps the more local declaration on a name
        // collision; C++ free functions overload legally, so same-named extensions on different
        // receivers coexist under one emitted name.
        for (func in visibleTopLevelExtensions().filterIsInstance<KtNamedFunction>()) {
            val kotlinName = func.name ?: continue
            val cppName = func.declaredNativeName() ?: kotlinName
            result.putIfAbsent(kotlinName, cppName)
        }
        return result
    }

    private fun collectComputedPropertyNames(): Set<String> {
        val result = mutableSetOf<String>()
        for (decl in file.declarations) {
            if (decl is org.jetbrains.kotlin.psi.KtClass) {
                for (member in decl.body?.declarations ?: continue) {
                    if (member is org.jetbrains.kotlin.psi.KtProperty) {
                        val hasGetter = member.getter?.bodyExpression != null
                        val isLazy =
                            member.delegate?.expression?.let {
                                (it as? org.jetbrains.kotlin.psi.KtCallExpression)
                                    ?.calleeExpression
                                    ?.text == "lazy"
                            } == true
                        if (hasGetter || isLazy) member.name?.let { result.add(it) }
                    }
                }
            }
        }
        return result
    }

    private fun collectSettablePropertyNames(): Set<String> {
        val result = mutableSetOf<String>()
        for (decl in file.declarations) {
            if (decl is org.jetbrains.kotlin.psi.KtClass) {
                for (member in decl.body?.declarations ?: continue) {
                    if (member is org.jetbrains.kotlin.psi.KtProperty &&
                        member.isVar && member.setter?.bodyExpression != null
                    ) {
                        member.name?.let { result.add(it) }
                    }
                }
            }
        }
        return result
    }

    private fun makeExpression(ownerClass: KtClassOrObject?): CppExpressionTranspiler =
        CppExpressionTranspiler(writer, ownerClass, this)

    override fun createTargetContext(ownerClass: KtClassOrObject?): TranspilerContext =
        CppTranspilerContext(writer, makeExpression(ownerClass), this)

    override val transpilerDefaults: Map<KClass<out KtElementTranspiler<*>>, KtElementTranspiler<*>> by lazy {
        mapOf(
            KtClassTranspiler::class to CppClassTranspiler,
            KtObjectTranspiler::class to CppObjectTranspiler,
            KtFunctionTranspiler::class to CppFunctionTranspiler,
            KtPropertyTranspiler::class to CppPropertyTranspiler,
            KtExpressionTranspiler::class to makeExpression(null),
            KtBinaryExpressionTranspiler::class to CppBinaryExpressionTranspiler(),
            KtWhenTranspiler::class to CppWhenTranspiler,
        )
    }

    /**
     * Override to handle `typealias` declarations (not in the core dispatch table).
     * All other elements are forwarded to the core [transpileElement].
     */
    override fun transpileElement(element: KtElement) {
        if (element is KtTypeAlias) {
            transpileTypeAlias(element)
            return
        }
        super.transpileElement(element)
    }

    /**
     * Emits a `typealias` as a C++ `using` declaration.
     *
     * Example: `typealias StringList = List<String>` → `using StringList = ktox::List<std::string>;`
     */
    private fun transpileTypeAlias(alias: KtTypeAlias) {
        val name = alias.name ?: return
        val typeRef = alias.getTypeReference()?.text ?: return
        val cppType = mapType(typeRef)
        val typeParams = alias.typeParameters
        if (typeParams.isNotEmpty()) {
            writer.line("template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>")
        }
        writer.line("using $name = $cppType;")
        writer.line()
    }

    fun transpile(): String {
        transpileFile()
        return writer.toString()
    }

    fun transpileWithMapping(): TranspileResult {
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

        writer.line("#pragma once")
        writer.line()
        writer.line("#include \"ktox-lib.hpp\"")
        writer.line()

        val importNamespaces = emitIncludes()

        if (pkg.isNotEmpty()) {
            writer.line("// package: $pkg")
            writer.line()
            for (ns in pkg.split(".")) {
                writer.line("namespace $ns {")
                writer.indent()
            }
            writer.line()
            // Emit using-namespace directives for imported packages and the ktox runtime.
            val ownCppPkg = pkg.replace(".", "::")
            val usings = (importNamespaces + setOf("ktox")).filter { it != ownCppPkg }.sorted()
            for (using in usings) {
                writer.line("using namespace $using;")
            }
            if (usings.isNotEmpty()) writer.line()
        }

        for (declaration in file.declarations) {
            transpileElement(declaration)
        }

        if (pkg.isNotEmpty()) {
            for (ns in pkg.split(".").reversed()) {
                writer.dedent()
                writer.line("} // namespace $ns")
            }
        }
    }

    /**
     * Emits `#include` directives for each imported symbol and collects the corresponding
     * C++ namespace names.  Returns the set of C++ namespace strings to add as
     * `using namespace` directives.
     */
    private fun emitIncludes(): Set<String> {
        val included = mutableSetOf<String>()
        val namespaces = mutableSetOf<String>()
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            // Symbol-index entries are library sources that have real output files.
            // They must always emit an include, even if their FQN falls inside a
            // skip-package prefix (e.g. a ktox lib in com.isycat.ktox.*).
            val indexedPath = symbolIndex[fqn]
            if (indexedPath == null && skipIncludePackages.any { fqn.startsWith(it) }) continue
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
            val headerPath = if (rawPath.contains('.')) rawPath else "$rawPath.hpp"
            if (included.add(headerPath)) {
                writer.line("#include \"$headerPath\"")
            }
            // Collect the package portion of the FQN as a C++ namespace string.
            val importPkg = fqn.substringBeforeLast('.', "")
            if (importPkg.isNotEmpty()) {
                val adjustedPkg =
                    if (rootNamespace.isNotEmpty() && importPkg.startsWith(rootNamespace)) {
                        importPkg.removePrefix("$rootNamespace.").replace(".", "::")
                    } else {
                        importPkg.replace(".", "::")
                    }
                if (adjustedPkg.isNotEmpty()) namespaces.add(adjustedPkg)
            }
        }
        if (included.isNotEmpty()) writer.line()
        return namespaces
    }

    fun mapType(kotlinType: String): String = mapType(kotlinType, wrapPointer = true)

    /**
     * Maps a Kotlin type reference to its C++ spelling. POINTER-classified user classes wrap to
     * `std::shared_ptr<T>` at EVERY nesting level (`List<Dog>` → `ktox::List<std::shared_ptr<Dog>>`;
     * `Dog?` → `std::optional<std::shared_ptr<Dog>>`, so all existing nullable machinery keeps
     * working unchanged). [wrapPointer] = false skips the wrap at the TOP level only — base-class
     * lists, catch clauses and cast targets take the pointee type.
     */
    fun mapType(
        kotlinType: String,
        wrapPointer: Boolean,
    ): String {
        val t = kotlinType.trim()
        // Nullable: T? → std::optional<T> (the wrapped pointee for a POINTER T).
        if (t.endsWith("?")) {
            return "std::optional<${mapType(t.dropLast(1), wrapPointer)}>"
        }
        // Function type: (A, B) -> C → std::function<C(A, B)>
        if (t.startsWith("(") && t.contains("->")) {
            val closeParen = t.indexOf(')')
            val arrowIdx = t.lastIndexOf("->")
            if (closeParen in 0 until arrowIdx) {
                val paramsStr = if (closeParen > 1) t.substring(1, closeParen) else ""
                val returnStr = t.substring(arrowIdx + 2).trim()
                val params =
                    if (paramsStr.isBlank()) {
                        ""
                    } else {
                        splitTypeArgs(paramsStr).joinToString(", ") { mapType(it) }
                    }
                val returnType = if (returnStr == "Unit") "void" else mapType(returnStr)
                return "std::function<$returnType($params)>"
            }
        }
        // Generic type: Name<...>
        val angleBracket = t.indexOf('<')
        if (angleBracket > 0 && t.endsWith('>')) {
            val baseName = t.substring(0, angleBracket).trim()
            val typeArgsStr = t.substring(angleBracket + 1, t.length - 1)
            val rawArgs = splitTypeArgs(typeArgsStr)
            // A DATA-CLASS key in a hashed container would hash the shared_ptr — IDENTITY where
            // Kotlin's data semantics are STRUCTURAL, a wrong set membership with exit 0. Until
            // structural hashing lands, reject loudly (the value model failed the C++ compile on
            // the missing std::hash here, so no working program regresses).
            if (baseName in HASHED_KEY_CONTAINERS &&
                typeModel.kindOf(rawArgs.firstOrNull()) == CppClassKind.DATA
            ) {
                throw com.isycat.ktox.core.KtoxUnsupportedException(
                    "ktox-cpp: '$t' keys a HASHED container by a data class — the reference " +
                        "emission would hash identity where Kotlin's data equality is " +
                        "structural, answering wrong membership silently. Key by a scalar " +
                        "field, or use a List of pairs.",
                )
            }
            val typeArgs = rawArgs.joinToString(", ") { mapType(it) }
            KOTLIN_COLLECTION_TO_CPP[baseName]?.let { return "$it<$typeArgs>" }
            val generic = "$baseName<$typeArgs>"
            return if (wrapPointer && typeModel.isPointer(baseName)) "std::shared_ptr<$generic>" else generic
        }
        KOTLIN_TYPE_TO_CPP[t]?.let { return it }
        if (typeModel.isPointer(t)) {
            return if (wrapPointer) "std::shared_ptr<$t>" else t
        }
        // A plain unmapped name: try to resolve its native name.
        if (!t.contains("::")) {
            val exprTranspiler = makeExpression(null)
            exprTranspiler.resolveNativeName(t)?.let { return it }
            // Fallback: look up class-level @NativeName from the classpath for imported types.
            // This is the language-agnostic core lookup; the utility lives in ktox-core.
            resolveImportedClassNativeName(t, file)?.let { return it }
        }
        return t
    }

    fun buildParamList(func: KtNamedFunction): String {
        val params = func.valueParameters
        // C++ takes defaults only on a TRAILING run of parameters. A Kotlin default before a parameter
        // without one (`extra: String = "none", block: () -> Int`) was a signature MSVC rejects; every
        // call site already fills a slot like that from its default (buildArgList), so it carries none.
        val firstTrailingDefault = params.indexOfLast { it.defaultValue == null } + 1
        return params.withIndex().joinToString(", ") { (index, param) ->
            val name = param.name ?: "_"
            val rawType = param.typeReference?.text ?: "auto"
            val type =
                if (param.isVarArg) {
                    val inner = mapType(rawType)
                    "std::initializer_list<$inner>"
                } else {
                    mapType(rawType)
                }
            // Known limitation (docs/known-limitations.md): raw Kotlin default text — a non-C++-literal
            // default, or one that references another parameter (`b: Int = a * 2`), is ill-formed C++.
            val default = param.defaultValue?.takeIf { index >= firstTrailingDefault }?.text?.let { " = $it" } ?: ""
            "$type $name$default"
        }
    }

    /**
     * Build a parameter list for an extension function, prepending `ReceiverType self`
     * as the first parameter.
     */
    fun buildExtensionParamList(func: KtNamedFunction): String {
        val receiverType = func.receiverTypeReference?.text?.let { mapType(it) } ?: "auto"
        val params = buildParamList(func)
        return if (params.isEmpty()) "$receiverType self" else "$receiverType self, $params"
    }

    fun buildReturnType(func: KtNamedFunction): String {
        val typeRef = func.typeReference?.text ?: return "auto"
        return mapType(typeRef)
    }

    fun buildTemplateParams(typeParams: List<KtTypeParameter>): String? {
        if (typeParams.isEmpty()) return null
        return "template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>"
    }

    inner class CppTranspilerContext(
        override val writer: TranspilerWriter,
        override val expressionTranspiler: CppExpressionTranspiler,
        val fileTranspiler: CppFileTranspiler,
    ) : TranspilerContext {
        override val hasMain: Boolean get() = fileTranspiler.hasMain

        override fun expression(element: KtElement?): String {
            if (element == null) return ""
            val expr = element as? KtExpression ?: return ""
            return expressionTranspiler.asExpression(expr, this)
        }

        override fun transpileDefault(element: KtElement) = fileTranspiler.transpileElement(element)

        override fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T? =
            fileTranspiler.getTranspiler(transpilerClass)

        override fun findClassTranspilerOverride(callee: String): KtClassTranspiler? =
            fileTranspiler.findClassTranspilerOverride(callee)

        override fun makeInner(
            writer: TranspilerWriter,
            expressionTranspiler: KtExpressionTranspiler,
        ): TranspilerContext =
            CppTranspilerContext(
                writer,
                expressionTranspiler as? CppExpressionTranspiler ?: this.expressionTranspiler,
                fileTranspiler,
            )
    }

    companion object {
        val DEFAULT_SKIP_INCLUDE_PACKAGES: Set<String> =
            setOf(
                "kotlin.",
                "kotlinx.",
                "java.",
                "javax.",
                "com.isycat.ktox.annotations",
            )

        val KOTLIN_TYPE_TO_CPP: Map<String, String> =
            mapOf(
                "Int" to "int32_t",
                "Long" to "int64_t",
                "Short" to "int16_t",
                "Byte" to "int8_t",
                "UInt" to "uint32_t",
                "ULong" to "uint64_t",
                "UShort" to "uint16_t",
                "UByte" to "uint8_t",
                "Float" to "float",
                "Double" to "double",
                "Boolean" to "bool",
                "Char" to "char",
                "String" to "std::string",
                "Unit" to "void",
                "Any" to "ktox::Any",
                "Nothing" to "void",
                "Number" to "double",
                // Kotlin exception hierarchy → C++ standard exceptions
                "Throwable" to "std::exception",
                "Exception" to "std::exception",
                "RuntimeException" to "std::runtime_error",
                "IllegalArgumentException" to "std::invalid_argument",
                "IllegalStateException" to "std::logic_error",
                "UnsupportedOperationException" to "std::logic_error",
                "IndexOutOfBoundsException" to "std::out_of_range",
                "NullPointerException" to "std::runtime_error",
                "ArithmeticException" to "std::runtime_error",
                "NumberFormatException" to "std::invalid_argument",
                "Error" to "std::runtime_error",
            )

        /**
         * Containers that HASH their key (first type argument). A Set is not one: ktox::LinkedSet finds its elements
         * through Kotlin's equality, so a data-class element compares by value.
         */
        val HASHED_KEY_CONTAINERS: Set<String> =
            setOf(
                "Map",
                "MutableMap",
                "HashMap",
                "LinkedHashMap",
            )

        val KOTLIN_COLLECTION_TO_CPP: Map<String, String> =
            mapOf(
                // A Kotlin list is a reference: ktox::List shares one list between every name that holds it (ktox-lib.hpp).
                "List" to "ktox::List",
                "MutableList" to "ktox::List",
                "ArrayList" to "ktox::List",
                // Kotlin's Set keeps one of each element, in insertion order: ktox::LinkedSet (ktox-lib.hpp).
                "Set" to "ktox::LinkedSet",
                "MutableSet" to "ktox::LinkedSet",
                "HashSet" to "ktox::LinkedSet",
                "LinkedHashSet" to "ktox::LinkedSet",
                "Map" to "std::unordered_map",
                "MutableMap" to "std::unordered_map",
                "HashMap" to "std::unordered_map",
                "LinkedHashMap" to "std::unordered_map",
                "Array" to "ktox::List",
                "Pair" to "std::pair",
                "Triple" to "std::tuple",
            )

        fun kotlinTypeToCpp(kotlinType: String): String {
            val t = kotlinType.trim()
            // Nullable: T? → std::optional<T>
            if (t.endsWith("?")) {
                val inner = kotlinTypeToCpp(t.dropLast(1))
                return "std::optional<$inner>"
            }
            // Function type: (A, B) -> C → std::function<C(A, B)>
            if (t.startsWith("(") && t.contains("->")) {
                val closeParen = t.indexOf(')')
                val arrowIdx = t.lastIndexOf("->")
                if (closeParen in 0 until arrowIdx) {
                    val paramsStr = if (closeParen > 1) t.substring(1, closeParen) else ""
                    val returnStr = t.substring(arrowIdx + 2).trim()
                    val params =
                        if (paramsStr.isBlank()) {
                            ""
                        } else {
                            splitTypeArgs(paramsStr).joinToString(", ") { kotlinTypeToCpp(it) }
                        }
                    val returnType = if (returnStr == "Unit") "void" else kotlinTypeToCpp(returnStr)
                    return "std::function<$returnType($params)>"
                }
            }
            // Generic type: Name<...>
            val angleBracket = t.indexOf('<')
            if (angleBracket > 0 && t.endsWith('>')) {
                val baseName = t.substring(0, angleBracket).trim()
                val typeArgsStr = t.substring(angleBracket + 1, t.length - 1)
                val typeArgs = splitTypeArgs(typeArgsStr).map { kotlinTypeToCpp(it) }
                val cppBase = KOTLIN_COLLECTION_TO_CPP[baseName] ?: baseName
                return "$cppBase<${typeArgs.joinToString(", ")}>"
            }
            return KOTLIN_TYPE_TO_CPP[t] ?: t
        }

        fun splitTypeArgs(args: String): List<String> {
            val result = mutableListOf<String>()
            var depth = 0
            var start = 0
            for (i in args.indices) {
                when (args[i]) {
                    '<' -> {
                        depth++
                    }

                    '>' -> {
                        depth--
                    }

                    ',' -> {
                        if (depth == 0) {
                            result.add(args.substring(start, i).trim())
                            start = i + 1
                        }
                    }
                }
            }
            result.add(args.substring(start).trim())
            return result
        }
    }
}
