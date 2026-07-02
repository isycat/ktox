package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

object CppPropertyTranspiler : KtPropertyTranspiler {
    /**
     * The `@ReplaceReferencesWithLiteral` skip is handled by the core [KtPropertyTranspiler.transpile];
     * only properties that genuinely need a declaration reach this method.  [nativeGetName] and
     * [nativeSetName] are passed from core to indicate whether `@get/@set:NativeName` accessors
     * were already emitted; C++ handles member accessor generation in [CppClassTranspiler] so these
     * are accepted but not used here.
     */
    override fun transpileProperty(
        element: KtProperty,
        nativeGetName: String?,
        nativeSetName: String?,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? CppWriter ?: return
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return
        val ctx = context as? CppFileTranspiler.CppTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val owner = expr.getOwnerClass()

        if (owner != null) {
            // Member properties are declared as fields in CppClassTranspiler.
            // Only emit static initializers for object/companion declarations.
            val isStatic = element.parent?.parent is KtObjectDeclaration
            if (isStatic && element.initializer != null) {
                val name = element.name ?: return
                val type = element.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                // C++17: val → `static constexpr`, var → `static inline`
                val staticKw = if (element.isVar) "static inline" else "static constexpr"
                writer.line("$staticKw $type $name = ${expr.asExpression(element.initializer!!, context)};")
                writer.line()
            }
            // Member accessor methods (explicit getter/setter/lazy) are emitted in CppClassTranspiler.
            return
        }

        // Top-level property
        val name = element.declaredNativeName() ?: element.name ?: return
        val type = element.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
        val keyword = if (element.isVar) "" else "const "

        // Top-level `by lazy { }` → static optional + getter function
        val delegate = element.delegate
        val isLazyDelegate =
            delegate?.expression?.let {
                (it as? KtCallExpression)?.calleeExpression?.text == "lazy"
            } == true
        if (isLazyDelegate) {
            val lazyExpr = delegate.expression
            val lazyLambda =
                (lazyExpr as? KtCallExpression)
                    ?.lambdaArguments
                    ?.firstOrNull()
                    ?.getLambdaExpression()
                    ?: (lazyExpr as? KtCallExpression)
                        ?.valueArguments
                        ?.firstOrNull()
                        ?.getArgumentExpression()
                        as? KtLambdaExpression
            val lazyBody = lazyLambda?.bodyExpression
            writer.line("static std::optional<$type> __${name}_lazy;")
            writer.beginBlock("$type get${name.replaceFirstChar { it.uppercaseChar() }}()")
            writer.beginBlock("if (!__${name}_lazy.has_value())")
            if (lazyBody != null) {
                val stmts = lazyBody.statements
                if (stmts.size == 1) {
                    writer.line("__${name}_lazy = ${expr.asExpression(stmts[0], context)};")
                } else {
                    expr.transpileBlock(lazyBody, context)
                }
            }
            writer.endBlock()
            writer.line("return *__${name}_lazy;")
            writer.endBlock()
            writer.line()
            return
        }

        // Top-level property with explicit getter → emit as a function
        val getter = element.getter
        if (getter?.bodyExpression != null) {
            val getterBody = getter.bodyExpression!!
            val backingName = "__${name}_field"
            if (getterBody is KtBlockExpression) {
                writer.beginBlock("$type get${name.replaceFirstChar { it.uppercaseChar() }}()")
                transpileBlockWithField(getterBody, name, backingName, expr, context)
                writer.endBlock()
            } else {
                writer.beginBlock("$type get${name.replaceFirstChar { it.uppercaseChar() }}()")
                writer.line("return ${transpileExprWithField(getterBody, name, backingName, expr, context)};")
                writer.endBlock()
            }
            writer.line()
            // Also emit setter if present
            val setter = element.setter
            if (element.isVar && setter?.bodyExpression != null) {
                val setterBody = setter.bodyExpression!!
                val paramName = setter.parameter?.name ?: "value"
                if (setterBody is KtBlockExpression) {
                    writer.beginBlock(
                        "void set${name.replaceFirstChar { it.uppercaseChar() }}($type $paramName)",
                    )
                    transpileBlockWithField(setterBody, name, backingName, expr, context)
                    writer.endBlock()
                } else {
                    writer.beginBlock(
                        "void set${name.replaceFirstChar { it.uppercaseChar() }}($type $paramName)",
                    )
                    writer.line("${transpileExprWithField(setterBody, name, backingName, expr, context)};")
                    writer.endBlock()
                }
                writer.line()
            }
            return
        }

        val init = element.initializer
        if (init != null) {
            writer.line("$keyword$type $name = ${expr.asExpression(init, context)};")
        } else {
            writer.line("$keyword$type $name;")
        }
        writer.line()
    }

    /**
     * Transpile [block] replacing bare `field` references with [backingName].
     *
     * Note: replacement is done via word-boundary regex on the generated code.
     * In the rare case where a getter/setter body contains the literal string "field",
     * it would also be replaced. This is an accepted limitation.
     */
    private fun transpileBlockWithField(
        block: KtBlockExpression,
        propName: String,
        backingName: String,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
    ) {
        val outerWriter =
            context.writer as? CppWriter ?: run {
                expr.transpileBlock(block, context)
                return
            }
        val innerWriter = outerWriter.createInnerWriter()
        val innerExpr = expr.makeInner(innerWriter)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        innerExpr.transpileBlock(block, innerCtx)
        val code = innerWriter.toString().replace(Regex("\\bfield\\b"), backingName)
        outerWriter.raw(code)
    }

    private fun transpileExprWithField(
        e: KtExpression,
        propName: String,
        backingName: String,
        expr: CppExpressionTranspiler,
        context: TranspilerContext,
    ): String = expr.asExpression(e, context).replace(Regex("\\bfield\\b"), backingName)
}
