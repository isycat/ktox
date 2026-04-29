package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.nativeName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration

/**
 * Transpiles Kotlin named functions to JavaScript.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin function
 * in valid JavaScript.
 *
 * Key decisions:
 * - Top-level functions → `function` declarations
 * - Extension functions WITHOUT `@NativeName` → scoped `function` declarations with receiver as `self`
 * - Extension functions WITH `@NativeName(NONE)` → declaration suppressed by core before this is called
 * - Extension functions WITH `@NativeName(NORMAL)` → emitted using the native name directly (not scoped)
 * - Member methods → method shorthand in class body
 * - Abstract methods → not emitted (JS has no abstract)
 * - The `name` parameter is already resolved by core (includes `@NativeName` substitution).
 */
object JsFunctionTranspiler : KtFunctionTranspiler {
    override fun transpileNamedFunction(
        element: KtNamedFunction,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val ctx = context as? JsFileTranspiler.JsTranspilerContext ?: return
        val fileTranspiler = ctx.fileTranspiler
        val expr = ctx.expressionTranspiler

        val receiverTypeRef = element.receiverTypeReference
        val ownerClass = element.parent?.parent as? KtClass
        val isInObject = (element.parent?.parent as? KtObjectDeclaration)?.isCompanion() == false
        val isInCompanion = (element.parent?.parent as? KtObjectDeclaration)?.isCompanion() == true
        val isAbstract = element.hasModifier(KtTokens.ABSTRACT_KEYWORD)

        // Abstract methods have no body — skip them in JS (no runtime representation).
        if (isAbstract && element.bodyExpression == null) return

        val bodyExpr =
            if (receiverTypeRef != null) {
                // Extension function: `this` in the body is the first `self` parameter.
                JsExpressionTranspiler(writer, expr.getOwnerClass(), fileTranspiler, receiverAlias = "self")
            } else {
                expr
            }
        val bodyCtx = if (receiverTypeRef != null) context.makeInner(writer, bodyExpr) else context

        if (ownerClass != null || isInCompanion || isInObject) {
            // Inside a class or object literal: emit as method shorthand (no `function` keyword).
            // Companion object members get `static`; object-literal members get a trailing `,`.
            val params = buildParamList(element, fileTranspiler, isExtension = false)
            val staticKw = if (isInCompanion) "static " else ""
            if (element.bodyExpression is KtBlockExpression || element.bodyExpression != null) {
                writer.beginBlock("${staticKw}$name($params)")
                val body = element.bodyExpression
                if (body is KtBlockExpression) {
                    bodyExpr.transpileBlock(body, bodyCtx)
                } else if (body != null) {
                    writer.line("return ${bodyExpr.asExpression(body, bodyCtx)};")
                }
                writer.endBlock(if (isInObject) "," else "")
            }
        } else {
            // Top-level or extension function → `function` declaration.
            //
            // For extension functions the JS name depends on whether @NativeName is present:
            //   • No @NativeName   → scope with the Kotlin name so it doesn't pollute globals
            //   • Has @NativeName  → `name` is already the native name (core resolves it before
            //                        calling transpileNamedFunction); emit with that name directly.
            //                        Both NONE and NORMAL route call sites via resolveCallNativeName
            //                        → receiver.NativeName(args). The only difference is whether
            //                        this definition is emitted (NONE = suppressed by core, NORMAL =
            //                        reaches here). Either way, the function name must be the native
            //                        name so the definition matches the call-site expectation.
            val jsName =
                if (receiverTypeRef != null && element.nativeName() == null) {
                    JsFileTranspiler.scopedExtensionFunctionName(receiverTypeRef.text, element.name ?: name)
                } else {
                    name
                }
            val params = buildParamList(element, fileTranspiler, isExtension = receiverTypeRef != null)
            if (element.bodyExpression is KtBlockExpression || element.bodyExpression != null) {
                writer.beginBlock("function $jsName($params)")
                val body = element.bodyExpression
                if (body is KtBlockExpression) {
                    bodyExpr.transpileBlock(body, bodyCtx)
                } else if (body != null) {
                    writer.line("return ${bodyExpr.asExpression(body, bodyCtx)};")
                }
                writer.endBlock()
                writer.line()
            }
        }
    }

    private fun buildParamList(
        func: KtNamedFunction,
        fileTranspiler: JsFileTranspiler,
        isExtension: Boolean,
    ): String {
        val params =
            func.valueParameters.joinToString(", ") { param ->
                val name = param.name ?: "_"
                val default = param.defaultValue?.text?.let { " = $it" } ?: ""
                "$name$default"
            }
        return if (isExtension) {
            if (params.isEmpty()) "self" else "self, $params"
        } else {
            params
        }
    }
}
