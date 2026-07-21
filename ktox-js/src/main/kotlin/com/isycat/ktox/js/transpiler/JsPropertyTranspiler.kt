package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isExternalBinding
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Transpiles Kotlin properties to JavaScript.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin property
 * in valid JavaScript.
 *
 * Key decisions:
 * - `val` → `const` (top-level) or no extra modifier (member)
 * - `var` → `let` (top-level) or no extra modifier (member)
 * - Member properties are initialised in the class `constructor` by [JsClassTranspiler].
 * - The `@ReplaceReferencesWithLiteral` skip is handled by the core [KtPropertyTranspiler.transpile].
 */
object JsPropertyTranspiler : KtPropertyTranspiler {
    override fun transpileProperty(
        element: KtProperty,
        nativeGetName: String?,
        nativeSetName: String?,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return

        // An external BINDING never emits: `val JsObject = externalSource()` used to emit
        // `const Object = externalSource();`, shadowing the JS builtin (KTOX-ISSUES #27).
        if (element.isExternalBinding()) return

        val owner = expr.getOwnerClass()

        if (owner != null) {
            // Member properties: initialisation happens in the constructor (JsClassTranspiler).
            // Only emit static initializers for companion declarations, and key-value pairs for
            // non-companion object declarations.
            val objectParent = element.parent?.parent as? KtObjectDeclaration
            val isInObject =
                objectParent != null && !objectParent.isCompanion() &&
                    !context.objectMembersEmitClassStyle
            val isInCompanion = objectParent?.isCompanion() == true
            if (isInObject && element.initializer != null) {
                val name = element.declaredNativeName() ?: element.name ?: return
                writer.line("$name: ${expr.asExpression(element.initializer!!, context)},")
                return
            }
            if (isInCompanion && element.initializer != null) {
                val name = element.declaredNativeName() ?: element.name ?: return
                writer.line("static $name = ${expr.asExpression(element.initializer!!, context)};")
                writer.line()
            }
            return
        }

        // Top-level property
        val name = element.declaredNativeName() ?: element.name ?: return
        val keyword = if (element.isVar) "let" else "const"

        // `by lazy { }` → getter function pattern
        val delegate = element.delegate
        val isLazyDelegate =
            delegate?.expression?.let {
                (it as? KtCallExpression)?.calleeExpression?.text == "lazy"
            } == true

        if (isLazyDelegate) {
            val lazyExpr = delegate.expression ?: return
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
            writer.line("let __${name}_lazy = null;")
            writer.beginBlock("function get${name.replaceFirstChar { it.uppercaseChar() }}()")
            writer.beginBlock("if (__${name}_lazy === null)")
            if (lazyBody != null) {
                val stmts = lazyBody.statements
                if (stmts.size == 1) {
                    writer.line("__${name}_lazy = ${expr.asExpression(stmts[0], context)};")
                } else {
                    expr.transpileBlock(lazyBody, context)
                }
            }
            writer.endBlock()
            writer.line("return __${name}_lazy;")
            writer.endBlock()
            writer.line()
            return
        }

        // Explicit getter → emit as a function
        val getter = element.getter
        if (getter?.bodyExpression != null) {
            val getterBody = getter.bodyExpression!!
            writer.beginBlock("function get${name.replaceFirstChar { it.uppercaseChar() }}()")
            if (getterBody is KtBlockExpression) {
                expr.transpileBlock(getterBody, context)
            } else {
                writer.line("return ${expr.asExpression(getterBody, context)};")
            }
            writer.endBlock()
            writer.line()
            val setter = element.setter
            if (element.isVar && setter?.bodyExpression != null) {
                val paramName = setter.parameter?.name ?: "value"
                val setterBody = setter.bodyExpression!!
                writer.beginBlock("function set${name.replaceFirstChar { it.uppercaseChar() }}($paramName)")
                if (setterBody is KtBlockExpression) {
                    expr.transpileBlock(setterBody, context)
                } else {
                    writer.line("${expr.asExpression(setterBody, context)};")
                }
                writer.endBlock()
                writer.line()
            }
            return
        }

        val init = element.initializer
        if (init != null) {
            writer.line("$keyword $name = ${expr.asExpression(init, context)};")
        } else {
            writer.line("$keyword $name;")
        }
        writer.line()
    }
}
