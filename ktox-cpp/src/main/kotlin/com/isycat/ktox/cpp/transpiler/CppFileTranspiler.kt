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
import com.isycat.ktox.core.nativeName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtTypeParameter
import org.jetbrains.kotlin.resolve.BindingContext
import kotlin.reflect.KClass

class CppFileTranspiler(
    file: KtFile,
    private val skipIncludePackages: Set<String> = DEFAULT_SKIP_INCLUDE_PACKAGES,
    private val rootNamespace: String = "",
    private val symbolIndex: Map<String, String> = emptyMap(),
    private val kotlinRelativePath: String = file.name,
    allFiles: List<KtFile> = listOf(file),
    val bindingContext: BindingContext = BindingContext.EMPTY,
) : KtFileTranspiler(file, allFiles) {

    internal val writer = CppWriter()

    override val operatorOverloadClasses by lazy { file.collectOperatorOverloadClasses() }

    /**
     * Maps Kotlin extension function name → C++ free-function name for top-level
     * extension functions declared in this file.  At call sites,
     * `receiver.fn(args)` is emitted as `fn(receiver, args)`.
     */
    internal val extensionFunctions: Map<String, String> by lazy { collectExtensionFunctions() }

    /**
     * Set of enum class names declared at top level in this file.
     * Used by [CppExpressionTranspiler] to emit `EnumClass::MEMBER` (with `::`)
     * instead of the Kotlin `.` dot syntax.
     */
    internal val enumClassNames: Set<String> by lazy {
        file.declarations
            .filterIsInstance<KtClass>()
            .filter { it.hasModifier(KtTokens.ENUM_KEYWORD) }
            .mapNotNull { it.name }
            .toSet()
    }

    /**
     * Set of non-companion object declaration names in this file.
     * Used by [CppExpressionTranspiler] to emit `Obj::instance().fn()` instead
     * of `Obj.fn()` when accessing a singleton's members.
     */
    internal val objectDeclarationNames: Set<String> by lazy {
        file.declarations
            .filterIsInstance<KtObjectDeclaration>()
            .filter { !it.isCompanion() }
            .mapNotNull { it.name }
            .toSet()
    }

    /**
     * Set of class names that have a companion object in this file.
     * Dot access on these names should use `::` (static member access in C++).
     * Example: `Config.default()` → `Config::default()`.
     */
    internal val companionClassNames: Set<String> by lazy {
        file.declarations
            .filterIsInstance<KtClass>()
            .filter { cls -> cls.companionObjects.isNotEmpty() }
            .mapNotNull { it.name }
            .toSet()
    }

    private fun collectExtensionFunctions(): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (func in file.declarations.filterIsInstance<KtNamedFunction>()) {
            func.receiverTypeReference ?: continue
            val kotlinName = func.name ?: continue
            val cppName = func.nativeName() ?: kotlinName
            result[kotlinName] = cppName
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

        emitIncludes()

        if (pkg.isNotEmpty()) {
            writer.line("// package: $pkg")
            writer.line()
            for (ns in pkg.split(".")) {
                writer.line("namespace $ns {")
                writer.indent()
            }
            writer.line()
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

    private fun emitIncludes() {
        val included = mutableSetOf<String>()
        val importedNamespaces = mutableSetOf<String>()
        for (import in file.importDirectives) {
            val fqn = import.importedFqName?.asString() ?: continue
            if (skipIncludePackages.any { fqn.startsWith(it) }) continue
            val rawPath = symbolIndex[fqn] ?: run {
                val p = fqn.replace('.', '/')
                if (rootNamespace.isNotEmpty()) {
                    val prefix = rootNamespace.replace('.', '/') + "/"
                    if (p.startsWith(prefix)) p.removePrefix(prefix) else p
                } else p
            }
            val headerPath = if (rawPath.contains('.')) rawPath else "$rawPath.hpp"
            if (included.add(headerPath)) {
                writer.line("#include \"$headerPath\"")
            }
            // Derive the package namespace from the FQN (drop the last segment which is
            // the symbol name) and record it for `using namespace` emission below.
            // Use the two-arg overload so single-segment FQNs (no dot) yield "" not the whole name.
            val pkg = fqn.substringBeforeLast('.', "")
            if (pkg.isNotEmpty()) importedNamespaces.add(pkg)
        }
        if (included.isNotEmpty()) {
            writer.line()
            // Emit `using namespace X::Y::Z;` directives so callers in this file can
            // refer to imported symbols by short name (mirrors Kotlin import semantics).
            val currentPkg = file.packageFqName.asString()
            for (ns in importedNamespaces.sorted()) {
                if (ns != currentPkg) {
                    val cppNs = ns.split('.').joinToString("::")
                    writer.line("using namespace $cppNs;")
                }
            }
            writer.line()
        }
    }

    fun mapType(kotlinType: String): String = kotlinTypeToCpp(kotlinType)

    fun buildParamList(func: KtNamedFunction): String =
        func.valueParameters.joinToString(", ") { param ->
            val name = param.name ?: "_"
            val rawType = param.typeReference?.text ?: "auto"
            val type = if (param.isVarArg) {
                val inner = mapType(rawType)
                "std::initializer_list<$inner>"
            } else {
                mapType(rawType)
            }
            val default = param.defaultValue?.text?.let { " = $it" } ?: ""
            "$type $name$default"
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
        override val bindingContext: BindingContext get() = fileTranspiler.bindingContext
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
        ): TranspilerContext = CppTranspilerContext(
            writer,
            expressionTranspiler as? CppExpressionTranspiler ?: this.expressionTranspiler,
            fileTranspiler,
        )
    }

    companion object {
        val DEFAULT_SKIP_INCLUDE_PACKAGES: Set<String> = setOf(
            "kotlin.",
            "kotlinx.",
            "java.",
            "javax.",
            "com.isycat.ktox.annotations",
        )

        val KOTLIN_TYPE_TO_CPP: Map<String, String> = mapOf(
            "Int" to "int32_t",
            "Long" to "int64_t",
            "Short" to "int16_t",
            "Byte" to "int8_t",
            "Float" to "float",
            "Double" to "double",
            "Boolean" to "bool",
            "Char" to "char",
            "String" to "std::string",
            "Unit" to "void",
            "Any" to "ktox::Any",
            "Nothing" to "void",
            "Number" to "double",
        )

        val KOTLIN_COLLECTION_TO_CPP: Map<String, String> = mapOf(
            "List" to "std::vector",
            "MutableList" to "std::vector",
            "ArrayList" to "std::vector",
            "Set" to "std::unordered_set",
            "MutableSet" to "std::unordered_set",
            "HashSet" to "std::unordered_set",
            "LinkedHashSet" to "std::unordered_set",
            "Map" to "std::unordered_map",
            "MutableMap" to "std::unordered_map",
            "HashMap" to "std::unordered_map",
            "LinkedHashMap" to "std::unordered_map",
            "Array" to "std::vector",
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
                    '<' -> depth++
                    '>' -> depth--
                    ',' -> if (depth == 0) {
                        result.add(args.substring(start, i).trim())
                        start = i + 1
                    }
                }
            }
            result.add(args.substring(start).trim())
            return result
        }
    }
}
