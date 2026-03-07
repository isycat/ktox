package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.AsImplicitReturn
import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.kotlinLine
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import org.jetbrains.kotlin.KtNodeTypes

class CppExpressionTranspiler(
    internal val writer: CppWriter,
    private val ownerClass: KtClassOrObject?,
    private val fileTranspiler: CppFileTranspiler,
    /** When non-null, `this` expressions inside the body are rendered as this alias (e.g. `"self"` for extension functions). */
    private val receiverAlias: String? = null,
) : KtExpressionTranspiler {

    /** Exposes the file transpiler for use in companion transpilers (e.g. CppBinaryExpressionTranspiler). */
    val fileTranspilerRef: CppFileTranspiler get() = fileTranspiler

    override fun getOwnerClass(): KtClassOrObject? = ownerClass
    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    // -------------------------------------------------------------------------
    // Core overrides: transpile() and asExpression() use our own C++ dispatch
    // to add semicolons for statement context.
    // -------------------------------------------------------------------------

    override fun transpile(element: KtExpression, context: TranspilerContext) {
        writer.sourceLineHint = element.kotlinLine()

        if (element is KtBlockExpression) {
            transpileBlock(element, context)
            return
        }

        // Statement-only constructs: write directly to the writer (Unit-returning methods).
        when (element) {
            is KtProperty -> { transpileLocalProperty(element, context); return }
            is KtDestructuringDeclaration -> { transpileDestructuringDeclaration(element, context); return }
            is KtWhileExpression -> { transpileWhile(element, context); return }
            is KtDoWhileExpression -> { transpileDoWhile(element, context); return }
            is KtForExpression -> { transpileFor(element, context); return }
            is KtBreakExpression -> { transpileBreak(element, context); return }
            is KtContinueExpression -> { transpileContinue(element, context); return }
            is KtTryExpression -> { transpileTry(element, context); return }
        }

        // Expression-statements: get string, then add C++ semicolon.
        val result = cppDispatch(element, context, Inline.AS_STATEMENT)
        if (result != null && result.isNotEmpty()) {
            val trimmed = result.trimEnd()
            if (trimmed.endsWith(";") || trimmed.endsWith("}")) {
                writer.line(trimmed)
            } else {
                writer.line("$trimmed;")
            }
        }
    }

    override fun asExpression(e: KtExpression?, context: TranspilerContext): String {
        if (e == null) return transpileNull()
        return cppDispatch(e, context, Inline.AS_EXPRESSION) ?: ""
    }

    private fun cppDispatch(e: KtExpression, context: TranspilerContext, inline: Inline): String? {
        return when (e) {
            is KtConstantExpression -> transpileConstant(e, context)
            is KtStringTemplateExpression -> transpileStringTemplate(e, context)
            is KtNameReferenceExpression -> transpileName(e, context)
            is KtThisExpression -> transpileThis(e, context)
            is KtDotQualifiedExpression -> transpileDot(e, context)
            is KtSafeQualifiedExpression -> transpileSafeDot(e, context)
            is KtCallExpression -> transpileCall(e, context)
            is KtBinaryExpression -> transpileBinary(e, context)
            is KtPrefixExpression -> transpilePrefix(e, context)
            is KtPostfixExpression -> transpilePostfix(e, context)
            is KtParenthesizedExpression -> transpileParenthesized(e, context)
            is KtIfExpression -> transpileIf(e, context, inline = inline)
            is KtWhenExpression -> transpileWhen(e, context, inline = inline)
            is KtLambdaExpression -> transpileLambda(e, context)
            is KtObjectLiteralExpression -> transpileObjectLiteral(e, context)
            is KtArrayAccessExpression -> transpileArrayAccess(e, context)
            is KtBlockExpression -> transpileBlockExpression(e, context)
            is KtReturnExpression -> transpileReturn(e, context)
            is KtThrowExpression -> transpileThrow(e, context)
            is KtIsExpression -> transpileIs(e, context)
            is KtBinaryExpressionWithTypeRHS -> transpileBinaryWithTypeRHS(e, context)
            is KtAnnotatedExpression -> transpileAnnotated(e, context)
            is KtLabeledExpression -> transpileLabeled(e, context)
            is KtCollectionLiteralExpression -> transpileCollectionLiteral(e, context)
            else -> transpileOther(e, context)
        }
    }

    // -------------------------------------------------------------------------
    // Block handling
    // -------------------------------------------------------------------------

    override fun transpileBlock(block: KtBlockExpression, context: TranspilerContext) {
        for (statement in block.statements) {
            transpile(statement, context)
        }
    }

    // -------------------------------------------------------------------------
    // Implicit return
    // -------------------------------------------------------------------------

    override fun transpileImplicitReturnValueExpression(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val result = asExpression(expression, context)
        writer.line("return $result;")
    }

    // -------------------------------------------------------------------------
    // Statement-only constructs (write to writer, return Unit)
    // -------------------------------------------------------------------------

    override fun transpileLocalProperty(property: KtProperty, context: TranspilerContext) {
        val name = property.name ?: return
        val typeRef = property.typeReference?.text
        val cppType = if (typeRef != null) fileTranspiler.mapType(typeRef) else "auto"
        val keyword = if (property.isVar) "" else "const "
        val init = property.initializer
        if (init != null) {
            writer.line("$keyword$cppType $name = ${asExpression(init, context)};")
        } else {
            writer.line("$keyword$cppType $name;")
        }
    }

    /**
     * Transpiles a destructuring declaration to C++17 structured bindings.
     *
     * Example: `val (a, b) = pair` → `const auto [a, b] = pair;`
     * Example: `var (x, _, z) = triple` → `auto [x, __ktox_u1, z] = triple;`
     */
    override fun transpileDestructuringDeclaration(
        declaration: KtDestructuringDeclaration,
        context: TranspilerContext,
    ) {
        val initializer = declaration.initializer ?: return
        val initExpr = asExpression(initializer, context)
        val keyword = if (declaration.isVar) "" else "const "
        val names = declaration.entries.mapIndexed { i, entry ->
            // Underscores are replaced with generated placeholders (zero-based index matches
            // the component position, e.g. `__ktox_u0` for the first discarded entry).
            entry.name?.takeIf { it != "_" } ?: "__ktox_u$i"
        }.joinToString(", ")
        writer.line("${keyword}auto [$names] = $initExpr;")
    }

    override fun transpileWhile(expression: KtWhileExpression, context: TranspilerContext) {
        val cond = asExpression(expression.condition ?: return, context)
        writer.beginBlock("while ($cond)")
        val body = expression.body
        if (body is KtBlockExpression) transpileBlock(body, context)
        else if (body != null) transpile(body, context)
        writer.endBlock()
    }

    override fun transpileDoWhile(expression: KtDoWhileExpression, context: TranspilerContext) {
        writer.beginBlock("do")
        val body = expression.body
        if (body is KtBlockExpression) transpileBlock(body, context)
        else if (body != null) transpile(body, context)
        val cond = asExpression(expression.condition ?: return, context)
        writer.endBlock("while ($cond);")
    }

    override fun transpileFor(expression: KtForExpression, context: TranspilerContext) {
        val loopParam = expression.loopParameter
        val param = loopParam?.text ?: "_"
        val range = expression.loopRange ?: return

        // Detect `step` wrapping: (coreRange) step n
        val (coreRange, stepExpression) =
            if (range is KtBinaryExpression &&
                range.operationReference.text == KotlinInfix.STEP
            ) {
                Pair(range.left, asExpression(range.right, context))
            } else {
                Pair(range, null)
            }

        if (coreRange is KtBinaryExpression) {
            val opRef = coreRange.operationReference.text
            when {
                coreRange.operationToken == KtTokens.RANGE || opRef == KotlinInfix.RANGE_TO -> {
                    val start = asExpression(coreRange.left, context)
                    val end = asExpression(coreRange.right, context)
                    val step = stepExpression ?: "1"
                    writer.beginBlock("for (auto $param = $start; $param <= $end; $param += $step)")
                }
                opRef == KotlinInfix.UNTIL -> {
                    val start = asExpression(coreRange.left, context)
                    val end = asExpression(coreRange.right, context)
                    val step = stepExpression ?: "1"
                    writer.beginBlock("for (auto $param = $start; $param < $end; $param += $step)")
                }
                opRef == KotlinInfix.DOWN_TO -> {
                    val start = asExpression(coreRange.left, context)
                    val end = asExpression(coreRange.right, context)
                    val step = stepExpression ?: "1"
                    writer.beginBlock("for (auto $param = $start; $param >= $end; $param -= $step)")
                }
                else -> {
                    val rangeExpr = asExpression(range, context)
                    writer.beginBlock("for (auto& $param : $rangeExpr)")
                }
            }
        } else {
            val rangeExpr = asExpression(range, context)
            writer.beginBlock("for (auto& $param : $rangeExpr)")
        }

        val body = expression.body
        if (body is KtBlockExpression) transpileBlock(body, context)
        else if (body != null) transpile(body, context)
        writer.endBlock()
    }

    override fun transpileBreak(expression: KtBreakExpression, context: TranspilerContext) {
        writer.line("break;")
    }

    override fun transpileContinue(expression: KtContinueExpression, context: TranspilerContext) {
        writer.line("continue;")
    }

    override fun transpileTry(expression: KtTryExpression, context: TranspilerContext) {
        writer.beginBlock("try")
        transpileBlock(expression.tryBlock, context)
        writer.endBlock()
        for (catch in expression.catchClauses) {
            val param = catch.catchParameter
            val paramType = param?.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "std::exception"
            val paramName = param?.name ?: "e"
            writer.beginBlock("catch ($paramType& $paramName)")
            catch.catchBody?.let { transpile(it, context) }
            writer.endBlock()
        }
        expression.finallyBlock?.let { finally ->
            writer.line("// finally:")
            transpile(finally.finalExpression, context)
        }
    }

    override fun transpileGenericStatement(expression: KtExpression, context: TranspilerContext) {
        val text = asExpression(expression, context)
        writer.line("$text;")
    }

    // -------------------------------------------------------------------------
    // Expression methods (return String)
    // -------------------------------------------------------------------------

    override fun transpileNull(): String = "std::nullopt"

    override fun transpileOther(e: KtExpression?, context: TranspilerContext): String {
        if (e != null) writer.line("/* unsupported: ${e::class.simpleName} */")
        return ""
    }

    override fun transpileConstant(constantExpression: KtConstantExpression, context: TranspilerContext): String {
        return when (constantExpression.elementType) {
            KtNodeTypes.INTEGER_CONSTANT -> constantExpression.text.trimEnd('L', 'l')
            KtNodeTypes.FLOAT_CONSTANT -> constantExpression.text.trimEnd('f', 'F')
            KtTokens.NULL_KEYWORD -> "std::nullopt"
            KtTokens.TRUE_KEYWORD -> "true"
            KtTokens.FALSE_KEYWORD -> "false"
            else -> constantExpression.text
        }
    }

    override fun transpileStringTemplate(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): String {
        if (stringTemplate.entries.isEmpty()) return "\"\""
        val parts = stringTemplate.entries.map { entry ->
            when (entry) {
                is KtLiteralStringTemplateEntry -> entry.text
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                is KtEscapeStringTemplateEntry -> entry.text
                is KtSimpleNameStringTemplateEntry ->
                    "\" + ktox::toString(${entry.expression?.text ?: ""}) + \""
                is KtBlockStringTemplateEntry ->
                    "\" + ktox::toString(${entry.expression?.let { asExpression(it, context) } ?: ""}) + \""
                else -> entry.text
            }
        }
        return "\"${parts.joinToString("")}\""
    }

    override fun transpileName(expression: KtNameReferenceExpression, context: TranspilerContext): String =
        expression.getReferencedName()

    override fun transpileThis(e: KtThisExpression, context: TranspilerContext): String =
        receiverAlias ?: "this"

    override fun transpileParenthesized(e: KtParenthesizedExpression, context: TranspilerContext): String {
        val inner = e.expression ?: return "()"
        return "(${asExpression(inner, context)})"
    }

    override fun transpileObjectLiteral(e: KtObjectLiteralExpression, context: TranspilerContext): String =
        "/* object literal */{}"

    override fun transpileReturn(e: KtReturnExpression, context: TranspilerContext): String {
        val returned = e.returnedExpression
        return if (returned != null) "return ${asExpression(returned, context)}" else "return"
    }

    override fun transpileThrow(e: KtThrowExpression, context: TranspilerContext): String {
        val thrown = e.thrownExpression
        return if (thrown != null) "throw ${asExpression(thrown, context)}" else "throw std::runtime_error(\"exception\")"
    }

    override fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String {
        val left = asExpression(e.left, context)
        val op = e.operationReference.text
        val type = e.right?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
        return when (op) {
            "as" -> "static_cast<$type>($left)"
            "as?" -> "dynamic_cast<${type}*>(&$left)"
            else -> left
        }
    }

    override fun transpileAnnotated(e: KtAnnotatedExpression, context: TranspilerContext): String =
        e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileLabeled(e: KtLabeledExpression, context: TranspilerContext): String =
        e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileIs(e: KtIsExpression, context: TranspilerContext): String {
        val expr = asExpression(e.leftHandSide, context)
        val type = e.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
        val neg = if (e.isNegated) "!" else ""
        return "${neg}(dynamic_cast<${type}*>(&$expr) != nullptr)"
    }

    override fun transpileCollectionLiteral(e: KtCollectionLiteralExpression, context: TranspilerContext): String {
        val items = e.getInnerExpressions().joinToString(", ") { asExpression(it, context) }
        return "{$items}"
    }

    override fun transpileBlockExpression(e: KtBlockExpression, context: TranspilerContext): String {
        val innerWriter = writer.createInnerWriter()
        val innerExpr = CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        transpileBlock(e, innerCtx)
        return "[&]() {\n${innerWriter}}()"
    }

    override fun transpileIf(e: KtIfExpression, context: TranspilerContext, inline: Inline): String {
        val cond = asExpression(e.condition ?: return "/* if */", context)

        if (!inline.value) {
            // Expression context: ternary
            val thenExpr = e.then?.let { asExpression(it, context) } ?: "std::nullopt"
            val elseExpr = e.`else`?.let { asExpression(it, context) } ?: "std::nullopt"
            return "($cond ? $thenExpr : $elseExpr)"
        }

        // Statement context: write full if/else-if/else chain iteratively to correctly emit
        // "else if" (not separate "if") for Kotlin's nested if-else chains.
        writeIfChain(e, context, keyword = "if")
        return ""
    }

    private fun writeIfChain(e: KtIfExpression, context: TranspilerContext, keyword: String) {
        val cond = asExpression(e.condition ?: return, context)
        writer.beginBlock("$keyword ($cond)")
        val then = e.then
        if (then is KtBlockExpression) transpileBlock(then, context)
        else if (then != null) transpile(then, context)
        writer.endBlock()

        val elseExpr = e.`else`
        if (elseExpr is KtIfExpression) {
            writeIfChain(elseExpr, context, keyword = "else if")
        } else if (elseExpr != null) {
            writer.beginBlock("else")
            if (elseExpr is KtBlockExpression) transpileBlock(elseExpr, context)
            else transpile(elseExpr, context)
            writer.endBlock()
        }
    }

    override fun transpileWhen(e: KtWhenExpression, context: TranspilerContext, inline: Inline): String =
        fileTranspiler.getTranspiler(KtWhenTranspiler::class)?.transpile(e, context, inline) ?: ""

    override fun transpileLambda(e: KtLambdaExpression, context: TranspilerContext): String {
        val params = e.valueParameters.joinToString(", ") { param ->
            val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
            "$pType ${param.name ?: "_"}"
        }
        val innerWriter = writer.createInnerWriter()
        val innerExpr = CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        e.bodyExpression?.let { transpileBlock(it, innerCtx) }
        return "[&]($params) {\n${innerWriter}}"
    }

    override fun transpileArrayAccess(e: KtArrayAccessExpression, context: TranspilerContext): String {
        val array = asExpression(e.arrayExpression, context)
        val indices = e.indexExpressions.joinToString("][") { asExpression(it, context) }
        return "$array[$indices]"
    }

    override fun transpileDot(e: KtDotQualifiedExpression, context: TranspilerContext): String {
        val receiver = asExpression(e.receiverExpression, context)
        val selector = e.selectorExpression
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // Scope functions: let, also, apply, run, takeIf
                if (funcName in SCOPE_FUNCTION_NAMES) {
                    val lambda = selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
                        ?: selector.valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
                    if (lambda != null) {
                        return transpileScopeFunction(funcName, receiver, lambda, context)
                    }
                }
                val args = selector.valueArguments.joinToString(", ") {
                    it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
                }
                // If this is a same-file extension function, emit as free call: funcName(receiver, args)
                if (funcName in fileTranspiler.extensionFunctions) {
                    val cppName = fileTranspiler.extensionFunctions[funcName] ?: funcName
                    return if (args.isEmpty()) "$cppName($receiver)" else "$cppName($receiver, $args)"
                }
                "$receiver.$funcName($args)"
            }
            is KtNameReferenceExpression -> "$receiver.${selector.getReferencedName()}"
            else -> "$receiver.${selector?.text ?: ""}"
        }
    }

    /**
     * Transpiles a Kotlin scope function call (`let`, `also`, `apply`, `run`, `takeIf`)
     * to the corresponding `ktox::` free-function call.
     *
     * - `x.let { it.foo() }` → `ktox::let(x, [&](auto& it) { return it.foo(); })`
     * - `x.also { println(it) }` → `ktox::also(x, [&](auto& it) { println(it); })`
     * - `x.apply { doSomething() }` → `ktox::apply(x, [&](auto& self) { doSomething(); })`
     * - `x.run { foo() }` → `ktox::run(x, [&](auto& self) { return foo(); })`
     * - `x.takeIf { it > 0 }` → `ktox::takeIf(x, [&](auto& it) { return it > 0; })`
     *
     * For `apply`/`run`, `this` in the body is re-aliased to the lambda parameter (`self`).
     * For `let`/`also`/`takeIf`, the implicit or explicit lambda parameter name is used as-is.
     */
    private fun transpileScopeFunction(
        funcName: String,
        receiver: String,
        lambda: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
        val paramName = lambda.valueParameters.firstOrNull()?.name
            ?: if (funcName == "apply" || funcName == "run") "self" else "it"

        val body = lambda.bodyExpression
        // For apply/run, `this` references in the body are re-aliased to the lambda parameter name
        // (e.g., `self`), so that `this.field` becomes `self.field` in the C++ lambda.
        // For let/also/takeIf, the outer `this` alias (if any) is preserved unchanged.
        val thisAlias = if (funcName == "apply" || funcName == "run") paramName else receiverAlias

        // Functions that return the block result (need `return` on last expression)
        val returnsBlockResult = funcName == "let" || funcName == "run" || funcName == "takeIf"

        val innerWriter = writer.createInnerWriter() as CppWriter
        innerWriter.indent()
        val innerExpr = CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, thisAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)

        if (body != null) {
            if (returnsBlockResult) {
                val stmts = body.statements
                for (stmt in stmts.dropLast(1)) {
                    innerExpr.transpile(stmt, innerCtx)
                }
                stmts.lastOrNull()?.let { last ->
                    if (last is KtReturnExpression || last is KtThrowExpression) {
                        innerExpr.transpile(last, innerCtx)
                    } else {
                        innerWriter.line("return ${innerExpr.asExpression(last, innerCtx)};")
                    }
                }
            } else {
                innerExpr.transpileBlock(body, innerCtx)
            }
        }

        val outerIndent = writer.indentOf(writer.currentIndent)
        val bodyStr = innerWriter.toString()
        return "ktox::$funcName($receiver, [&](auto& $paramName) {\n${bodyStr}${outerIndent}})"
    }

    override fun transpileSafeDot(e: KtSafeQualifiedExpression, context: TranspilerContext): String {
        val receiver = asExpression(e.receiverExpression, context)
        val selector = e.selectorExpression
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                val args = selector.valueArguments.joinToString(", ") {
                    it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
                }
                "ktox::safe_call($receiver, [&](auto& __it) { return __it.$funcName($args); })"
            }
            is KtNameReferenceExpression ->
                "ktox::safe_get($receiver, [&](auto& __it) { return __it.${selector.getReferencedName()}; })"
            else ->
                "ktox::safe_get($receiver, [&](auto& __it) { return __it.${selector?.text ?: ""}; })"
        }
    }

    override fun transpileCall(e: KtCallExpression, context: TranspilerContext): String {
        val callee = e.calleeExpression?.text ?: return ""
        val args = buildArgList(e, context)

        // Top-level `with(receiver) { block }` scope function
        if (callee == "with") {
            val lambda = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: e.valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression
            val receiverArg = e.valueArguments.firstOrNull()?.getArgumentExpression()
            if (lambda != null && receiverArg != null) {
                val receiverExpr = asExpression(receiverArg, context)
                return transpileScopeFunction("run", receiverExpr, lambda, context)
            }
        }

        if (KotlinMetadata.LIST_CONSTRUCTORS.contains(callee)) {
            val typeArgs = buildTypeArgString(e)
            return "std::vector${if (typeArgs.isNotEmpty()) "<$typeArgs>" else ""}{$args}"
        }
        if (KotlinMetadata.MAP_CONSTRUCTORS.contains(callee)) {
            val typeArgs = buildTypeArgString(e)
            return "std::unordered_map${if (typeArgs.isNotEmpty()) "<$typeArgs>" else ""}{$args}"
        }

        val typeArgsStr = buildTypeArgString(e)
        val typeArgsPart = if (typeArgsStr.isNotEmpty()) "<$typeArgsStr>" else ""
        return "$callee$typeArgsPart($args)"
    }

    private fun buildArgList(e: KtCallExpression, context: TranspilerContext): String =
        e.valueArguments.joinToString(", ") {
            it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
        }

    private fun buildTypeArgString(e: KtCallExpression): String =
        e.typeArguments.joinToString(", ") { ta ->
            ta.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
        }

    override fun isKnownNonConstructorCall(callee: String?): Boolean = false

    override fun transpileFunctionCall(e: KtCallExpression, context: TranspilerContext): String {
        val callee = e.calleeExpression?.text ?: return ""
        val args = buildArgList(e, context)
        return "$callee($args)"
    }

    override fun transpileConstructorCall(e: KtCallExpression, context: TranspilerContext): String {
        val callee = e.calleeExpression?.text ?: return ""
        val args = buildArgList(e, context)
        val typeArgsStr = buildTypeArgString(e)
        val typeArgsPart = if (typeArgsStr.isNotEmpty()) "<$typeArgsStr>" else ""
        return "$callee$typeArgsPart($args)"
    }

    override fun transpileBinary(e: KtBinaryExpression, context: TranspilerContext): String =
        (fileTranspiler.getTranspiler(KtBinaryExpressionTranspiler::class) as? CppBinaryExpressionTranspiler)
            ?.asExpression(e, context) ?: e.text

    override fun transpilePrefix(e: KtPrefixExpression, context: TranspilerContext): String {
        val op = e.operationReference.text
        val base = e.baseExpression?.let { asExpression(it, context) } ?: return ""
        return when (op) {
            "!" -> "!$base"
            "-" -> "-$base"
            "+" -> "+$base"
            "++" -> "++$base"
            "--" -> "--$base"
            else -> "$op$base"
        }
    }

    override fun transpilePostfix(e: KtPostfixExpression, context: TranspilerContext): String {
        val op = e.operationReference.text
        val base = e.baseExpression?.let { asExpression(it, context) } ?: return ""
        return when (op) {
            "++" -> "$base++"
            "--" -> "$base--"
            "!!" -> "$base.value()" // non-null assertion: unwrap optional
            else -> "$base$op"
        }
    }

    override fun makeInner(writer: BaseTranspilerWriter): CppExpressionTranspiler =
        CppExpressionTranspiler(writer as? CppWriter ?: CppWriter(), ownerClass, fileTranspiler, receiverAlias)

    companion object {
        /**
         * Kotlin scope function names that are mapped to `ktox::` free-function calls in C++.
         * Each of these is handled as a special case in [transpileDot].
         */
        val SCOPE_FUNCTION_NAMES: Set<String> = setOf("let", "also", "apply", "run", "takeIf")
    }
}
