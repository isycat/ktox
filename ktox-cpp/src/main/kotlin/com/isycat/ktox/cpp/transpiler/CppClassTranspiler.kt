package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolveNativeName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtSuperTypeEntry

object CppClassTranspiler : KtClassTranspiler {
    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val expr = context.expressionTranspiler

        val isData = cls.hasModifier(KtTokens.DATA_KEYWORD)
        val isOpen = cls.hasModifier(KtTokens.OPEN_KEYWORD)
        val isAbstract = cls.hasModifier(KtTokens.ABSTRACT_KEYWORD)
        val isSealed = cls.hasModifier(KtTokens.SEALED_KEYWORD)
        val isOpenLike = isOpen || isAbstract || isSealed

        val typeParams = cls.typeParameters
        if (typeParams.isNotEmpty()) {
            writer.line("template <${typeParams.joinToString(", ") { "typename ${it.name ?: "T"}" }}>")
        }

        val superClass =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        // The arguments passed to the super class constructor (e.g. `Animal(name)` → "name").
        val superCtorArgs =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.valueArgumentList
                ?.arguments
                ?.joinToString(", ") { it.text }
                ?: ""

        // Additional interfaces (KtSuperTypeEntry, no constructor args) appear as
        // additional public bases in C++ multiple inheritance.
        val extraBases =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeEntry>()
                .mapNotNull {
                    it.typeReference
                        ?.text
                        ?.substringBefore("<")
                        ?.trim()
                }

        // Map the super-class name through the type mapper so that Kotlin exception types
        // (e.g. RuntimeException → std::runtime_error) resolve to their C++ equivalents.
        val mappedSuperClass = superClass?.let { fileTranspiler.mapType(it) }

        // std::exception has no message-accepting constructor. When a Kotlin class extends
        // Exception/Throwable (→ std::exception) with a message argument, we store the
        // message in a private `_what` field and provide a `what()` override instead of
        // attempting to pass the message to the base constructor (which would not compile).
        val isExceptionBaseWithMsg = mappedSuperClass == "std::exception" && superCtorArgs.isNotEmpty()

        val allBases =
            listOfNotNull(mappedSuperClass ?: superClass) +
                extraBases.map { fileTranspiler.mapType(it) }
        val classHeader =
            if (allBases.isNotEmpty()) {
                "class $name : ${allBases.joinToString(", ") { "public $it" }}"
            } else {
                "class $name"
            }
        writer.beginBlock(classHeader)
        // Private backing field for the exception message, emitted before `public:`.
        if (isExceptionBaseWithMsg) {
            writer.line("std::string _what;")
        }
        writer.dedent()
        writer.line("public:")
        writer.indent()

        // Only val/var constructor parameters become member fields.
        // Plain constructor parameters (no val/var) are only used in the initializer list.
        // Params whose @set:NativeName setter is a function call don't get a backing field —
        // the native API handles storage; the constructor initializes via the setter call.
        val ctorParams = cls.primaryConstructorParameters
        val fieldParams = ctorParams.filter { it.hasValOrVar() }
        val plainFieldParams = fieldParams.filter { shouldEmitConstructorParamBackingField(it) }
        for (param in plainFieldParams) {
            val pName = resolveNativeName(param, param.name ?: "") ?: param.name ?: continue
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
                    val pName = resolveNativeName(decl, decl.name ?: "") ?: decl.name ?: continue
                    val pType = decl.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    val hasExplicitGetter = decl.getter?.bodyExpression != null
                    val isLazyDelegate =
                        decl.delegate?.expression?.let {
                            (it as? org.jetbrains.kotlin.psi.KtCallExpression)
                                ?.calleeExpression
                                ?.text == "lazy"
                        } == true
                    val getterUsesField =
                        hasExplicitGetter &&
                            decl.getter
                                ?.bodyExpression
                                ?.text
                                ?.contains(Regex("\\bfield\\b")) == true
                    val setterUsesField =
                        decl.setter
                            ?.bodyExpression
                            ?.text
                            ?.contains(Regex("\\bfield\\b")) == true

                    when {
                        isLazyDelegate -> {
                            writer.line("mutable std::optional<$pType> __${pName}_lazy;")
                        }

                        !hasExplicitGetter -> {
                            writer.line("$pType $pName;")
                        }

                        getterUsesField || setterUsesField -> {
                            // Has explicit getter/setter that references backing field
                            writer.line("$pType __${pName}_field;")
                        }
                        // else: pure computed property, no backing field
                    }
                }
            }
        }

        // init blocks
        val initBlocks = body?.declarations?.filterIsInstance<KtAnonymousInitializer>() ?: emptyList()

        // Constructor initializer list.
        // All ctor params appear in the C++ parameter list; only plain val/var ones appear in the
        // init list. Params with @set:NativeName function-call setters are initialized via body calls.
        // If there is a super-class, its constructor call is prepended to the init list.
        val hasNativeSetterParams = fieldParams.any { !shouldEmitConstructorParamBackingField(it) }
        val needsConstructor = ctorParams.isNotEmpty() || superCtorArgs.isNotEmpty() ||
            initBlocks.isNotEmpty() || hasNativeSetterParams
        if (needsConstructor) {
            val paramList =
                ctorParams.joinToString(", ") { param ->
                    val pName = param.name ?: "_"
                    val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    "$pType $pName"
                }
            val fieldInitList =
                plainFieldParams.joinToString(", ") {
                    val pName = it.declaredNativeName() ?: it.name ?: "_"
                    "$pName(${it.name ?: "_"})"
                }
            val superInit =
                when {
                    // std::exception base: store message in `_what` instead of calling a non-existent
                    // message constructor on std::exception.
                    isExceptionBaseWithMsg -> "_what($superCtorArgs)"

                    mappedSuperClass != null && superCtorArgs.isNotEmpty() -> "$mappedSuperClass($superCtorArgs)"

                    superClass != null && superCtorArgs.isNotEmpty() -> "$superClass($superCtorArgs)"

                    else -> ""
                }
            val initParts =
                listOfNotNull(superInit.takeIf { it.isNotEmpty() }, fieldInitList.takeIf { it.isNotEmpty() })
            val initList = initParts.joinToString(", ")
            writer.line()
            val needsBody = initBlocks.isNotEmpty() || hasNativeSetterParams
            if (needsBody) {
                val ctorHeader =
                    if (ctorParams.isNotEmpty()) {
                        if (initList.isNotEmpty()) "$name($paramList) : $initList" else "$name($paramList)"
                    } else {
                        "$name()"
                    }
                writer.beginBlock(ctorHeader)
                transpileConstructorParamInits(cls, context)
                for (initBlock in initBlocks) {
                    val blockBody = initBlock.body as? KtBlockExpression ?: continue
                    expr.transpileBlock(blockBody, context)
                }
                writer.endBlock()
            } else {
                val ctorSig = if (initList.isNotEmpty()) "$name($paramList) : $initList" else "$name($paramList)"
                writer.line("$ctorSig {}")
            }
        }

        // data class auto-generated methods
        if (isData && ctorParams.isNotEmpty()) {
            writer.line()
            val equalsCond = ctorParams.joinToString(" && ") { p -> "${p.name!!} == other.${p.name!!}" }
            writer.line("bool operator==(const $name& other) const { return $equalsCond; }")
            val toStringParts =
                ctorParams
                    .mapIndexed { i, p ->
                        val pName = p.name!!
                        if (i ==
                            0
                        ) {
                            "\"$name($pName=\" + ktox::toString($pName)"
                        } else {
                            " + \", $pName=\" + ktox::toString($pName)"
                        }
                    }.joinToString("") + " + \")\""
            writer.line("std::string toString() const { return $toStringParts; }")
            writer.line("$name copy() const { return *this; }")
            ctorParams.forEachIndexed { i, p ->
                writer.line("auto component${i + 1}() const { return ${p.name!!}; }")
            }
        }

        writer.line()

        // Member functions, property accessors, and companion object members
        if (body != null) {
            for (decl in body.declarations) {
                when (decl) {
                    is KtNamedFunction -> {
                        context.transpileDefault(decl)
                    }

                    // Companion object: expand its members as static class members
                    is org.jetbrains.kotlin.psi.KtObjectDeclaration -> {
                        context.transpileDefault(decl)
                    }

                    is KtProperty -> {
                        val pName = decl.name ?: continue
                        val pType = decl.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                        val getter = decl.getter
                        val isLazyDelegate =
                            decl.delegate?.expression?.let {
                                (it as? org.jetbrains.kotlin.psi.KtCallExpression)
                                    ?.calleeExpression
                                    ?.text == "lazy"
                            } == true
                        val backingFieldName = "__${pName}_field"
                        // Explicit getter → emit as a member function
                        if (getter?.bodyExpression != null) {
                            val body2 = getter.bodyExpression!!
                            if (body2 is org.jetbrains.kotlin.psi.KtBlockExpression) {
                                writer.beginBlock(
                                    "$pType get${pName.replaceFirstChar { it.uppercaseChar() }}() const",
                                )
                                transpileBodyWithField(body2, backingFieldName, expr, context, writer)
                                writer.endBlock()
                            } else {
                                writer.beginBlock(
                                    "$pType get${pName.replaceFirstChar { it.uppercaseChar() }}() const",
                                )
                                val code =
                                    expr
                                        .asExpression(
                                            body2,
                                            context,
                                        ).replace(Regex("\\bfield\\b"), backingFieldName)
                                writer.line("return $code;")
                                writer.endBlock()
                            }
                            writer.line()
                        }
                        // `by lazy` delegate → emit cached getter
                        if (isLazyDelegate) {
                            val lazyExpr = decl.delegate!!.expression
                            val lazyLambda =
                                (lazyExpr as? org.jetbrains.kotlin.psi.KtCallExpression)
                                    ?.lambdaArguments
                                    ?.firstOrNull()
                                    ?.getLambdaExpression()
                                    ?: (lazyExpr as? org.jetbrains.kotlin.psi.KtCallExpression)
                                        ?.valueArguments
                                        ?.firstOrNull()
                                        ?.getArgumentExpression()
                                        as? org.jetbrains.kotlin.psi.KtLambdaExpression
                            val lazyBody = lazyLambda?.bodyExpression
                            writer.beginBlock(
                                "$pType get${pName.replaceFirstChar { it.uppercaseChar() }}() const",
                            )
                            writer.beginBlock("if (!__${pName}_lazy.has_value())")
                            if (lazyBody != null) {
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
                                writer.beginBlock(
                                    "void set${pName.replaceFirstChar {
                                        it.uppercaseChar()
                                    }}($pType $paramName)",
                                )
                                transpileBodyWithField(setterBody, backingFieldName, expr, context, writer)
                                writer.endBlock()
                            } else {
                                val code =
                                    expr
                                        .asExpression(
                                            setterBody,
                                            context,
                                        ).replace(Regex("\\bfield\\b"), backingFieldName)
                                writer.beginBlock(
                                    "void set${pName.replaceFirstChar {
                                        it.uppercaseChar()
                                    }}($pType $paramName)",
                                )
                                writer.line("$code;")
                                writer.endBlock()
                            }
                            writer.line()
                        }
                    }
                }
            }
        }

        // what() override for exception classes extending std::exception with a message.
        // std::exception has no message storage, so we override what() to return _what.
        if (isExceptionBaseWithMsg) {
            writer.line("const char* what() const noexcept override { return _what.c_str(); }")
        }

        // Virtual destructor for open/abstract/sealed classes
        if (isOpenLike) {
            writer.line("virtual ~$name() = default;")
            writer.line()
        }

        writer.endBlock(";")

        // Emit free operator overloads for `operator fun` methods
        if (body != null) {
            emitOperatorOverloads(name, cls, fileTranspiler, expr, writer, context)
        }

        writer.line()
    }

    /**
     * Maps Kotlin operator method names to the corresponding C++ operator symbol.
     */
    private val BINARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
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

    private val UNARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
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
            ) {
                continue
            }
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
                    writer.line(
                        "inline bool operator<($className a, $className b) { return a.compareTo(b) < 0; }",
                    )
                    writer.line(
                        "inline bool operator<=($className a, $className b) { return a.compareTo(b) <= 0; }",
                    )
                    writer.line(
                        "inline bool operator>($className a, $className b) { return a.compareTo(b) > 0; }",
                    )
                    writer.line(
                        "inline bool operator>=($className a, $className b) { return a.compareTo(b) >= 0; }",
                    )
                }

                funcName == "get" -> {
                    val idxType =
                        params
                            .firstOrNull()
                            ?.typeReference
                            ?.text
                            ?.let { fileTranspiler.mapType(it) }
                            ?: "auto"
                    writer.line(
                        "inline $returnType operator[]($className& a, $idxType k) { return a.get(k); }",
                    )
                }

                funcName == "set" -> {
                    // C++ subscript operator can only take exactly one argument in addition to the
                    // implicit object parameter.  A two-argument set(k, v) cannot be represented as
                    // operator[]  — skip the overload and leave the named method callable as a.set(k, v).
                }

                funcName == "invoke" -> {
                    // operator() is emitted as a member function by CppFunctionTranspiler
                    // (renaming `invoke` → `operator()`).  A free-function overload is not
                    // valid in C++ for operator() — no additional emission needed here.
                }

                BINARY_OPERATOR_MAP.containsKey(funcName) -> {
                    val op = BINARY_OPERATOR_MAP[funcName]!!
                    val rhsType =
                        params
                            .firstOrNull()
                            ?.typeReference
                            ?.text
                            ?.let { fileTranspiler.mapType(it) }
                            ?: "auto"
                    if (funcName.endsWith("Assign")) {
                        writer.line(
                            "inline $className& operator$op($className& a, $rhsType b) { a.$funcName(b); return a; }",
                        )
                    } else {
                        writer.line(
                            "inline $returnType operator$op($className a, $rhsType b) { return a.$funcName(b); }",
                        )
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
        val innerWriter = writer.createInnerWriter()
        val innerExpr = expr.makeInner(innerWriter)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        innerExpr.transpileBlock(body, innerCtx)
        val code = innerWriter.toString().replace(Regex("\\bfield\\b"), backingFieldName)
        writer.raw(code)
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        writer.beginBlock("class $name")
        writer.dedent()
        writer.line("public:")
        writer.indent()
        iface.body?.declarations?.forEach { decl ->
            if (decl is KtNamedFunction) {
                val returnType = ctx.fileTranspiler.buildReturnType(decl)
                val params = ctx.fileTranspiler.buildParamList(decl)
                val funcName = decl.declaredNativeName() ?: decl.name ?: "unknown"
                writer.line("virtual $returnType $funcName($params) = 0;")
            }
        }
        writer.line("virtual ~$name() = default;")
        writer.endBlock(";")
        writer.line()
    }

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        writer.beginBlock("enum class $name")
        val entries = enum.body?.enumEntries ?: emptyList()
        entries.forEachIndexed { i, entry ->
            val entryName = entry.declaredNativeName() ?: entry.name
            val comma = if (i < entries.lastIndex) "," else ""
            writer.line("$entryName$comma")
        }
        writer.endBlock(";")
        writer.line()
    }

    override fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = call.calleeExpression?.text ?: ""
        val args =
            call.valueArguments.joinToString(", ") {
                it.getArgumentExpression()?.let { e ->
                    context.expressionTranspiler.asExpression(e, context)
                } ?: ""
            }
        return "$callee($args)"
    }

    override fun transpileConstructorParamInit(
        param: KtParameter,
        access: PropertyAccessInfo,
        paramName: String,
        context: TranspilerContext,
    ) {
        // Plain field params are initialized via the C++ init list, not the constructor body.
        if (!access.isFunctionCall) return
        val writer = context.writer as? CppWriter ?: return
        writer.line("this->${access.name}($paramName);")
    }
}
