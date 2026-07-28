package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isEnumCompanion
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
            // Companion declarations emit static initializers; non-companion object declarations
            // emit key-value pairs; and ACCESSOR-BODIED properties emit getX()/setX() METHODS —
            // the one emission shape across pipelines (JsClassTranspiler emits the same inline for
            // the classes it renders itself; pipelines that DELEGATE member properties — a view
            // transpiler's non-selector declarations — land here, where dropping the accessors
            // silently shipped classes whose getter reads threw "not a function" at first use).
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
                // An ENUM's companion constants belong to the enum emitter: it renders an object
                // literal, not a class body, so `static X = …` there is a syntax error and the
                // constant has to be assigned after the object binds (#195).
                if (objectParent?.isEnumCompanion() == true) return
                val name = element.declaredNativeName() ?: element.name ?: return
                writer.line("static $name = ${expr.asExpression(element.initializer!!, context)};")
                writer.line()
                return
            }
            val pName = element.declaredNativeName() ?: element.name ?: return
            val capName = pName.replaceFirstChar { it.uppercaseChar() }
            // Member `by lazy` → cached getter METHOD over an instance backing field. This
            // branch previously matched nothing for a lazy member, so the property emitted
            // NOTHING at all — the #124 hole's delegate-shaped sibling (#133).
            val memberLazyBody =
                element.delegate
                    ?.expression
                    ?.let { it as? KtCallExpression }
                    ?.takeIf { it.calleeExpression?.text == "lazy" }
                    ?.let { call ->
                        call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                            ?: call.valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
                    }?.bodyExpression
            if (memberLazyBody != null) {
                writer.beginBlock("get$capName()")
                writer.beginBlock("if (this.__${pName}_lazy === undefined)")
                val stmts = memberLazyBody.statements
                if (stmts.size == 1) {
                    writer.line("this.__${pName}_lazy = ${expr.asExpression(stmts[0], context)};")
                } else {
                    writer.line("this.__${pName}_lazy = ${expr.asExpression(memberLazyBody, context)};")
                }
                writer.endBlock()
                writer.line("return this.__${pName}_lazy;")
                writer.endBlock(if (isInObject) "," else "")
                return
            }
            val getter = element.getter
            val setter = element.setter
            if (getter?.bodyExpression != null) {
                writer.beginBlock("get$capName()")
                val getterBody = getter.bodyExpression!!
                if (getterBody is KtBlockExpression) {
                    expr.transpileBlock(getterBody, context)
                } else {
                    writer.line("return ${expr.asExpression(getterBody, context)};")
                }
                writer.endBlock(if (isInObject) "," else "")
            }
            if (setter?.bodyExpression != null) {
                val paramName = setter.parameter?.name ?: "value"
                writer.beginBlock("set$capName($paramName)")
                val setterBody = setter.bodyExpression!!
                if (setterBody is KtBlockExpression) {
                    expr.transpileBlock(setterBody, context)
                } else {
                    writer.line("${expr.asExpression(setterBody, context)};")
                }
                writer.endBlock(if (isInObject) "," else "")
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
