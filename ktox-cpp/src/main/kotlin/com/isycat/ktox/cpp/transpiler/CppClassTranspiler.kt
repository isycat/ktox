package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.TranspilerContext
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry

object CppClassTranspiler : KtClassTranspiler {

    override fun transpileClassDeclaration(cls: KtClass, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val name = cls.name ?: return

        val typeParams = cls.typeParameters
        if (typeParams.isNotEmpty()) {
            writer.line("template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>")
        }

        val superClass = cls.superTypeListEntries
            .filterIsInstance<KtSuperTypeCallEntry>()
            .firstOrNull()
            ?.typeReference?.text?.substringBefore("(")

        val classHeader = if (superClass != null) "struct $name : public $superClass" else "struct $name"
        writer.beginBlock(classHeader)

        // Constructor parameters as member fields
        val ctorParams = cls.primaryConstructorParameters
        for (param in ctorParams) {
            val pName = param.name ?: continue
            val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
            writer.line("$pType $pName;")
        }

        // Member properties declared in the body
        // Emit backing fields only for properties that need them:
        // - Properties without explicit getter: normal backing field
        // - Properties with `by lazy`: hidden lazy backing field
        // - Properties with explicit getter using `field` keyword: hidden backing field
        // Properties with pure computed getters (no `field`) have no backing field.
        val body = cls.body
        if (body != null) {
            for (decl in body.declarations) {
                if (decl is KtProperty) {
                    val pName = decl.name ?: continue
                    val pType = decl.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    val hasExplicitGetter = decl.getter?.bodyExpression != null
                    val isLazyDelegate = decl.delegate?.expression?.let {
                        (it as? org.jetbrains.kotlin.psi.KtCallExpression)
                            ?.calleeExpression?.text == "lazy"
                    } == true
                    val getterUsesField = hasExplicitGetter &&
                        decl.getter?.bodyExpression?.text?.contains(Regex("\\bfield\\b")) == true
                    val setterUsesField = decl.setter?.bodyExpression?.text?.contains(Regex("\\bfield\\b")) == true

                    when {
                        isLazyDelegate ->
                            writer.line("mutable std::optional<$pType> __${pName}_lazy;")
                        !hasExplicitGetter ->
                            writer.line("$pType $pName;")
                        getterUsesField || setterUsesField ->
                            // Has explicit getter/setter that references backing field
                            writer.line("$pType __${pName}_field;")
                        // else: pure computed property, no backing field
                    }
                }
            }
        }

        // Constructor initializer list
        if (ctorParams.isNotEmpty()) {
            val paramList = ctorParams.joinToString(", ") { param ->
                val pName = param.name ?: "_"
                val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                "$pType $pName"
            }
            val initList = ctorParams.joinToString(", ") { "${it.name ?: "_"}(${it.name ?: "_"})" }
            writer.line()
            writer.line("$name($paramList) : $initList {}")
        }

        writer.line()

        // Member functions and property accessors
        val expr = context.expressionTranspiler as? CppExpressionTranspiler
        if (body != null) {
            for (decl in body.declarations) {
                when (decl) {
                    is KtNamedFunction -> context.transpileDefault(decl)
                    is KtProperty -> {
                        val pName = decl.name ?: continue
                        val pType = decl.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                        val getter = decl.getter
                        val isLazyDelegate = decl.delegate?.expression?.let {
                            (it as? org.jetbrains.kotlin.psi.KtCallExpression)
                                ?.calleeExpression?.text == "lazy"
                        } == true
                        val backingFieldName = "__${pName}_field"
                        // Explicit getter → emit as a member function
                        if (getter?.bodyExpression != null) {
                            val body2 = getter.bodyExpression!!
                            if (body2 is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                writer.beginBlock("$pType get${pName.replaceFirstChar { it.uppercaseChar() }}() const")
                                transpileBodyWithField(body2, backingFieldName, expr, context, writer)
                                writer.endBlock()
                            } else {
                                writer.beginBlock("$pType get${pName.replaceFirstChar { it.uppercaseChar() }}() const")
                                val code = expr?.asExpression(body2, context)?.replace(Regex("\\bfield\\b"), backingFieldName) ?: body2.text
                                writer.line("return $code;")
                                writer.endBlock()
                            }
                            writer.line()
                        }
                        // `by lazy` delegate → emit cached getter
                        if (isLazyDelegate) {
                            val lazyExpr = decl.delegate!!.expression
                            val lazyLambda = (lazyExpr as? org.jetbrains.kotlin.psi.KtCallExpression)
                                ?.lambdaArguments?.firstOrNull()?.getLambdaExpression()
                                ?: (lazyExpr as? org.jetbrains.kotlin.psi.KtCallExpression)
                                    ?.valueArguments?.firstOrNull()?.getArgumentExpression()
                                    as? org.jetbrains.kotlin.psi.KtLambdaExpression
                            val lazyBody = lazyLambda?.bodyExpression
                            writer.beginBlock("$pType get${pName.replaceFirstChar { it.uppercaseChar() }}() const")
                            writer.beginBlock("if (!__${pName}_lazy.has_value())")
                            if (lazyBody != null && expr != null) {
                                val stmts = lazyBody.statements
                                if (stmts.size == 1) {
                                    writer.line("__${pName}_lazy = ${expr.asExpression(stmts[0], context)};")
                                } else {
                                    expr.transpileBlock(lazyBody, context)
                                }
                            }
                            writer.endBlock()
                            writer.line("return *__${pName}_lazy;")
                            writer.endBlock()
                            writer.line()
                        }
                        // Explicit setter (var)
                        val setter = decl.setter
                        if (decl.isVar && setter?.bodyExpression != null) {
                            val setterBody = setter.bodyExpression!!
                            val paramName = setter.parameter?.name ?: "value"
                            if (setterBody is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                writer.beginBlock("void set${pName.replaceFirstChar { it.uppercaseChar() }}($pType $paramName)")
                                transpileBodyWithField(setterBody, backingFieldName, expr, context, writer)
                                writer.endBlock()
                            } else {
                                val code = expr?.asExpression(setterBody, context)?.replace(Regex("\\bfield\\b"), backingFieldName) ?: setterBody.text
                                writer.beginBlock("void set${pName.replaceFirstChar { it.uppercaseChar() }}($pType $paramName)")
                                writer.line("$code;")
                                writer.endBlock()
                            }
                            writer.line()
                        }
                    }
                }
            }
        }

        writer.endBlock(";")

        // Emit free operator overloads for `operator fun` methods
        if (body != null && expr != null) {
            emitOperatorOverloads(name, cls, fileTranspiler, expr, writer, context)
        }

        writer.line()
    }

    /**
     * Maps Kotlin operator method names to the corresponding C++ operator symbol.
     */
    private val BINARY_OPERATOR_MAP: Map<String, String> = mapOf(
        "plus" to "+",
        "minus" to "-",
        "times" to "*",
        "div" to "/",
        "rem" to "%",
        "plusAssign" to "+=",
        "minusAssign" to "-=",
        "timesAssign" to "*=",
        "divAssign" to "/=",
        "remAssign" to "%=",
    )

    private val UNARY_OPERATOR_MAP: Map<String, String> = mapOf(
        "unaryMinus" to "-",
        "unaryPlus" to "+",
        "not" to "!",
        "inc" to "++",
        "dec" to "--",
    )

    private fun emitOperatorOverloads(
        className: String,
        cls: KtClass,
        fileTranspiler: CppFileTranspiler,
        expr: CppExpressionTranspiler,
        writer: CppWriter,
        context: TranspilerContext,
    ) {
        val body = cls.body ?: return
        for (decl in body.declarations) {
            if (decl !is KtNamedFunction) continue
            if (!decl.hasModifier(KtTokens.OPERATOR_KEYWORD) &&
                !decl.hasModifier(KtTokens.OVERRIDE_KEYWORD)
            ) continue
            val funcName = decl.name ?: continue
            val params = decl.valueParameters
            val returnType = fileTranspiler.buildReturnType(decl)

            when {
                UNARY_OPERATOR_MAP.containsKey(funcName) -> {
                    val op = UNARY_OPERATOR_MAP[funcName]!!
                    writer.line("inline $returnType operator$op($className a) { return a.$funcName(); }")
                }
                funcName == "equals" -> {
                    writer.line("inline bool operator==($className a, $className b) { return a.equals(b); }")
                    writer.line("inline bool operator!=($className a, $className b) { return !a.equals(b); }")
                }
                funcName == "compareTo" -> {
                    writer.line("inline bool operator<($className a, $className b) { return a.compareTo(b) < 0; }")
                    writer.line("inline bool operator<=($className a, $className b) { return a.compareTo(b) <= 0; }")
                    writer.line("inline bool operator>($className a, $className b) { return a.compareTo(b) > 0; }")
                    writer.line("inline bool operator>=($className a, $className b) { return a.compareTo(b) >= 0; }")
                }
                funcName == "get" -> {
                    val idxType = params.firstOrNull()?.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    writer.line("inline $returnType operator[]($className& a, $idxType k) { return a.get(k); }")
                }
                funcName == "set" -> {
                    val idxType = params.getOrNull(0)?.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    val valType = params.getOrNull(1)?.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    writer.line("inline void operator[]($className& a, $idxType k, $valType v) { a.set(k, v); }")
                }
                BINARY_OPERATOR_MAP.containsKey(funcName) -> {
                    val op = BINARY_OPERATOR_MAP[funcName]!!
                    val rhsType = params.firstOrNull()?.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    if (funcName.endsWith("Assign")) {
                        writer.line("inline $className& operator$op($className& a, $rhsType b) { a.$funcName(b); return a; }")
                    } else {
                        writer.line("inline $returnType operator$op($className a, $rhsType b) { return a.$funcName(b); }")
                    }
                }
            }
        }
    }

    /**
     * Transpile [body] block into [writer], replacing bare `field` references with [backingFieldName].
     *
     * Note: replacement is done via word-boundary regex on the generated code.
     * In the rare case where a getter/setter body contains the literal string "field",
     * it would also be replaced. This is an accepted limitation.
     */
    private fun transpileBodyWithField(
        body: org.jetbrains.kotlin.psi.KtBlockExpression,
        backingFieldName: String,
        expr: CppExpressionTranspiler?,
        context: TranspilerContext,
        writer: CppWriter,
    ) {
        if (expr == null) return
        val innerWriter = writer.createInnerWriter() as CppWriter
        val innerExpr = expr.makeInner(innerWriter)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        innerExpr.transpileBlock(body, innerCtx)
        val code = innerWriter.toString().replace(Regex("\\bfield\\b"), backingFieldName)
        writer.raw(code)
    }

    override fun transpileInterfaceDeclaration(iface: KtClass, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val name = iface.name ?: return
        writer.beginBlock("struct $name")
        iface.body?.declarations?.forEach { decl ->
            if (decl is KtNamedFunction) {
                val returnType = ctx.fileTranspiler.buildReturnType(decl)
                val params = ctx.fileTranspiler.buildParamList(decl)
                writer.line("virtual $returnType ${decl.name ?: "unknown"}($params) = 0;")
            }
        }
        writer.line("virtual ~$name() = default;")
        writer.endBlock(";")
        writer.line()
    }

    override fun transpileEnumClassDeclaration(enum: KtClass, context: TranspilerContext) {
        val writer = context.writer as? CppWriter ?: return
        val name = enum.name ?: return
        writer.beginBlock("enum class $name")
        val entries = enum.body?.enumEntries ?: emptyList()
        entries.forEachIndexed { i, entry ->
            val comma = if (i < entries.lastIndex) "," else ""
            writer.line("${entry.name}$comma")
        }
        writer.endBlock(";")
        writer.line()
    }

    override fun transpileConstructorCall(call: KtCallExpression, context: TranspilerContext): String {
        val callee = call.calleeExpression?.text ?: ""
        val args = call.valueArguments.joinToString(", ") {
            it.getArgumentExpression()?.let { e ->
                context.expressionTranspiler.asExpression(e, context)
            } ?: ""
        }
        return "$callee($args)"
    }
}
