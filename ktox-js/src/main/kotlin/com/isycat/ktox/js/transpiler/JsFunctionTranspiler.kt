package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtFunctionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionOverloadSuffix
import com.isycat.ktox.core.declaredNativeName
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
 * - Extension functions WITH `@NativeName(NONE)` → suppressed by core before this is called
 * - Extension functions WITH `@NativeName(NORMAL)` → emitted using the native name directly (not scoped)
 * - Member methods → method shorthand in class body
 * - Abstract methods → not emitted (JS has no abstract)
 * - The `name` parameter is already resolved by core (includes `@NativeName` substitution).
 */
object JsFunctionTranspiler : KtFunctionTranspiler {
    /**
     * Where a member sits, which decides its shorthand: a class body, a companion (`static`), an
     * object literal (trailing comma), an enum's companion (the enum's object literal, #131).
     */
    private class MemberPlacement(
        element: KtNamedFunction,
        objectMembersEmitClassStyle: Boolean,
    ) {
        val ownerClass = element.parent?.parent as? KtClass
        val isInObjectDecl = (element.parent?.parent as? KtObjectDeclaration)?.isCompanion() == false

        // An override transpiler re-housing an object's members inside a class construct flips
        // objectMembersEmitClassStyle — the member still emits method shorthand, but in CLASS
        // syntax (no trailing object-literal comma).
        // An ENUM's companion emits into the enum's OBJECT LITERAL (enums are frozen object
        // literals, not classes — `static` would be a syntax error there), so it takes the
        // object-literal face: method shorthand + trailing comma (#131).
        val companionOwner = (element.parent?.parent as? KtObjectDeclaration)?.takeIf { it.isCompanion() }
        val isInEnumCompanion = (companionOwner?.parent?.parent as? KtClass)?.isEnum() == true
        val isInObject = (isInObjectDecl && !objectMembersEmitClassStyle) || isInEnumCompanion
        val isInCompanion = companionOwner != null && !isInEnumCompanion
        val isMember = ownerClass != null || isInCompanion || isInObjectDecl || isInEnumCompanion
    }

    /**
     * A further name a member answers to — `f(..._args) { return this.f_Int(..._args); }` — in
     * the body its definition sits in, `static` where that definition is.
     */
    override fun transpileMemberAlias(
        element: KtNamedFunction,
        name: String,
        alias: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val ctx = context as? JsFileTranspiler.JsTranspilerContext ?: return
        val placement = MemberPlacement(element, ctx.fileTranspiler.objectMembersEmitClassStyle)
        if (!placement.isMember) return
        val staticKw = if (placement.isInCompanion) "static " else ""
        val separator = if (placement.isInObject) "," else ""
        writer.line("$staticKw$alias(..._args) { return this.$name(..._args); }$separator")
    }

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
        val placement = MemberPlacement(element, fileTranspiler.objectMembersEmitClassStyle)
        val ownerClass = placement.ownerClass
        val isInObjectDecl = placement.isInObjectDecl
        val isInEnumCompanion = placement.isInEnumCompanion
        val isInObject = placement.isInObject
        val isInCompanion = placement.isInCompanion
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

        if (ownerClass != null || isInCompanion || isInObjectDecl || isInEnumCompanion) {
            // Inside a class or object literal: emit as method shorthand (no `function` keyword).
            // Companion object members get `static`; object-literal members get a trailing `,`.
            val params = buildParamList(element, bodyExpr, bodyCtx, isExtension = false)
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
            // For extension functions, the declaration name is scoped unless @NativeName is present:
            //   • No @NativeName   → scope with the Kotlin name so it doesn't pollute globals
            //   • Has @NativeName  → `name` is already the native name (core resolves before calling here);
            //                        emit with that name directly.  NONE extensions are suppressed above;
            //                        NORMAL extensions reach this point and emit with the native name.
            val jsName =
                if (receiverTypeRef != null && element.declaredNativeName() == null) {
                    // Alias-EXPANDED receiver (#127) — must match the consumer-side routing. The
                    // overload suffix is core's ([declaredExtensionOverloadSuffix]): same-receiver
                    // overloads emitted ONE name here and the second silently replaced the first.
                    JsFileTranspiler.scopedExtensionFunctionName(
                        JsFileTranspiler.resolvedReceiverBaseText(receiverTypeRef),
                        element.name ?: name,
                    ) + element.declaredExtensionOverloadSuffix()
                } else {
                    name
                }
            val params = buildParamList(element, bodyExpr, bodyCtx, isExtension = receiverTypeRef != null)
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

    internal fun buildParamList(
        func: KtNamedFunction,
        expr: JsExpressionTranspiler,
        context: TranspilerContext,
        isExtension: Boolean,
    ): String {
        val params =
            func.valueParameters.joinToString(", ") { param ->
                val name = param.name ?: "_"
                // A vararg is a REST parameter: the body reads it as the array Kotlin declares it
                // as. Declared plain, `chooses(a, b)` bound only `a` and iterated its fields. A
                // vararg that is not last arrives packed as one array (core packs it at every
                // call site) — JS allows a rest parameter only last.
                if (param.isVarArg && param === func.valueParameters.last()) return@joinToString "...$name"
                // Transpiled like any expression — raw Kotlin text leaked suffixed literals
                // (`0.03f`) and Kotlin-only call syntax into JS (KTOX-ISSUES #24).
                val default = param.defaultValue?.let { " = ${expr.asExpression(it, context)}" } ?: ""
                "$name$default"
            }
        // A reified type parameter's runtime descriptor leads (core's REIFIED_PARAMETERS): JS erases type arguments.
        val all =
            (func.getUserData(com.isycat.ktox.core.KtoxLoweringPass.REIFIED_PARAMETERS).orEmpty() + listOf(params).filter { it.isNotEmpty() })
                .joinToString(", ")
        return if (isExtension) {
            if (all.isEmpty()) "self" else "self, $all"
        } else {
            all
        }
    }
}
