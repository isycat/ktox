package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.resolveNativeName
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Handles Lua property (top-level and member) transpilation.
 */
object LuaPropertyTranspiler : KtPropertyTranspiler {
    /**
     * The `@ReplaceReferencesWithLiteral` skip is handled by the core [KtPropertyTranspiler.transpile];
     * only properties that genuinely need a declaration reach this method.
     */
    override fun transpileProperty(
        element: KtProperty,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val expressionTranspiler = (context as? LuaFileTranspiler.LuaTranspilerContext)?.expressionTranspiler ?: return
        val owner = expressionTranspiler.getOwnerClass()

        if (owner != null) {
            val isStatic = element.parent?.parent is KtObjectDeclaration
            transpilePropertyAccessors(element, owner, isStatic, context, expressionTranspiler)
        } else {
            // Standard top-level property
            val kotlinName = resolveNativeName(element, element.name ?: "") ?: element.name ?: return

            // Extension property: `val ReceiverType.propName: T get() = ...`
            // Dispatch on receiver type to determine the Lua naming/style.
            if (element.receiverTypeReference != null) {
                val receiverText = element.receiverTypeReference!!.text
                val prefix = LuaFileTranspiler.luaExtensionPrefix(receiverText)
                val getter = element.getter

                if (prefix != null) {
                    // Primitive receiver: emit as `function prefix_name(self)`
                    val luaName = "${prefix}_$kotlinName"
                    when {
                        getter != null && getter.bodyExpression != null -> {
                            val body = getter.bodyExpression!!
                            if (body is KtBlockExpression) {
                                writer.beginBlock("function $luaName(self)")
                                transpileBodyWithField(body, kotlinName, "self.$kotlinName", expressionTranspiler, context)
                                writer.endBlock()
                            } else {
                                writer.beginBlock("function $luaName(self)")
                                writer.line("return ${asExpressionWithField(body, kotlinName, "self.$kotlinName", expressionTranspiler, context)}")
                                writer.endBlock()
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $luaName(self)")
                            writer.line("return ${expressionTranspiler.asExpression(element.initializer!!, context)}")
                            writer.endBlock()
                        }

                        else -> {
                            writer.line("function $luaName(self) end")
                        }
                    }
                } else {
                    // Class receiver: emit as `function ClassName:name()` (colon style)
                    val baseType = receiverText.substringBefore("<").substringBefore("?").trim()
                    when {
                        getter != null && getter.bodyExpression != null -> {
                            val body = getter.bodyExpression!!
                            if (body is KtBlockExpression) {
                                writer.beginBlock("function $baseType:$kotlinName()")
                                transpileBodyWithField(body, kotlinName, "self.$kotlinName", expressionTranspiler, context)
                                writer.endBlock()
                            } else {
                                writer.beginBlock("function $baseType:$kotlinName()")
                                writer.line("return ${asExpressionWithField(body, kotlinName, "self.$kotlinName", expressionTranspiler, context)}")
                                writer.endBlock()
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $baseType:$kotlinName()")
                            writer.line("return ${expressionTranspiler.asExpression(element.initializer!!, context)}")
                            writer.endBlock()
                        }

                        else -> {
                            writer.line("function $baseType:$kotlinName() end")
                        }
                    }
                }
                writer.line()
                return
            }

            val init = element.initializer
            val value = if (init != null) expressionTranspiler.asExpression(init, context) else "nil"
            writer.line("$kotlinName = $value")
            writer.line()
        }
    }

    private fun transpilePropertyAccessors(
        prop: KtProperty,
        owner: org.jetbrains.kotlin.psi.KtClassOrObject?,
        isStatic: Boolean,
        ctx: TranspilerContext,
        expressionTranspiler: LuaExpressionTranspiler,
    ) {
        val writer = ctx.writer
        val className = owner?.name ?: "Unknown"
        val separator = if (isStatic) "." else ":"
        val kotlinName = prop.name ?: return

        // ---- `by lazy` delegate ----
        val delegate = prop.delegate
        val lazyLambda: KtLambdaExpression? = delegate?.expression?.let { delegateExpr ->
            if (delegateExpr !is KtCallExpression) return@let null
            val callee = delegateExpr.calleeExpression as? KtNameReferenceExpression ?: return@let null
            if (callee.getReferencedName() != "lazy") return@let null
            delegateExpr.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: delegateExpr.valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
        }

        if (lazyLambda != null) {
            // `by lazy { ... }` → cached getter using a hidden backing field __propName_lazy
            val lazyBody = lazyLambda.bodyExpression
            val backingField = "__${kotlinName}_lazy"
            val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
            writer.beginBlock("function $className$separator$getterName()")
            writer.beginBlock("if self.$backingField == nil then")
            if (lazyBody != null) {
                val stmts = lazyBody.statements
                if (stmts.size == 1) {
                    writer.line("self.$backingField = ${expressionTranspiler.asExpression(stmts[0], ctx)}")
                } else {
                    expressionTranspiler.transpileBlock(lazyBody, ctx)
                }
            }
            writer.endBlock()
            writer.line("return self.$backingField")
            writer.endBlock()
            writer.line()
            return
        }

        // ---- Getter ----
        val nativeGetName = prop.nativeName("get")
        val nativePropName = prop.nativeName()
        val getter = prop.getter
        val backingFieldRef = "self.${nativePropName ?: kotlinName}"

        // Should we generate a getter?
        // We do so if:
        // 1. There is an explicit native name for the getter (@get:NativeName)
        // 2. There is an explicit getter body in Kotlin
        // 3. The property is abstract (no initializer and no delegate)
        val hasCustomGetter = getter != null && getter.bodyExpression != null
        val isAbstract = getter == null && prop.initializer == null && delegate == null
        val isInterface = (owner as? KtClass)?.isInterface() == true
        val needsGetter = nativeGetName != null || hasCustomGetter || isAbstract || isInterface

        // Static (companion/object) property with initializer and no explicit getter:
        // emit as a plain table field `ClassName.prop = value`.
        if (isStatic && !needsGetter && prop.initializer != null) {
            writer.line("$className.$kotlinName = ${expressionTranspiler.asExpression(prop.initializer!!, ctx)}")
            writer.line()
            // Fall through to check for an explicit var setter below.
        } else if (needsGetter) {
            when {
                hasCustomGetter -> {
                    // Explicit getter body
                    val getterName =
                        nativeGetName ?: nativePropName
                            ?: "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val body = getter!!.bodyExpression!!
                    if (body is KtBlockExpression) {
                        writer.beginBlock("function $className$separator$getterName()")
                        transpileBodyWithField(body, kotlinName, backingFieldRef, expressionTranspiler, ctx)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$getterName()")
                        writer.line("return ${asExpressionWithField(body, kotlinName, backingFieldRef, expressionTranspiler, ctx)}")
                        writer.endBlock()
                    }
                    writer.line()
                }

                nativeGetName != null -> {
                    // @get:NativeName without explicit getter body -> default accessor
                    writer.beginBlock("function $className$separator$nativeGetName()")
                    writer.line("return $backingFieldRef")
                    writer.endBlock()
                    writer.line()
                }

                isAbstract || isInterface -> {
                    // Abstract / interface property stub
                    val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    writer.line("function $className$separator$getterName() end")
                    writer.line()
                }
            }
        }

        // ---- Setter (only for `var`) ----
        if (prop.isVar) {
            val nativeSetName = prop.nativeName("set")
            val setter = prop.setter

            // Should we generate a setter?
            val hasCustomSetter = setter != null && setter.bodyExpression != null
            val isAbstractSetter = setter == null && prop.initializer == null && delegate == null
            val needsSetter = nativeSetName != null || hasCustomSetter || isAbstractSetter || isInterface

            if (needsSetter) {
                when {
                    hasCustomSetter -> {
                        val setterName =
                            nativeSetName ?: nativePropName
                                ?: "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                        val paramName = setter!!.parameter?.name ?: "value"
                        val body = setter.bodyExpression!!
                        if (body is KtBlockExpression) {
                            writer.beginBlock("function $className$separator$setterName($paramName)")
                            transpileBodyWithField(body, kotlinName, backingFieldRef, expressionTranspiler, ctx)
                            writer.endBlock()
                        } else {
                            writer.beginBlock("function $className$separator$setterName($paramName)")
                            writer.line("${asExpressionWithField(body, kotlinName, backingFieldRef, expressionTranspiler, ctx)} = $paramName")
                            writer.endBlock()
                        }
                        writer.line()
                    }

                    nativeSetName != null -> {
                        // @set:NativeName without explicit setter body -> default accessor
                        writer.beginBlock("function $className$separator$nativeSetName(value)")
                        writer.line("$backingFieldRef = value")
                        writer.endBlock()
                        writer.line()
                    }

                    isAbstractSetter || isInterface -> {
                        // Abstract / interface var property stub
                        val setterName = "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                        writer.beginBlock("function $className$separator$setterName(value)")
                        writer.line("$backingFieldRef = value")
                        writer.endBlock()
                        writer.line()
                    }
                }
            }
        }
    }

    /**
     * Transpile [body] into [ctx]'s writer, replacing any bare `field` references
     * with [backingFieldRef] (e.g. `self.propName`).
     *
     * Note: replacement is done via word-boundary regex on the generated code.
     * In the rare case where a getter/setter body contains the literal string "field"
     * (e.g. `val x = "field"`), it would also be replaced. This is an accepted limitation.
     */
    private fun transpileBodyWithField(
        body: KtBlockExpression,
        propName: String,
        backingFieldRef: String,
        expressionTranspiler: LuaExpressionTranspiler,
        ctx: TranspilerContext,
    ) {
        val outerWriter = ctx.writer as? LuaWriter ?: return
        val innerWriter = outerWriter.createInnerWriter()
        val innerExpr = expressionTranspiler.makeInner(innerWriter)
        val innerCtx = ctx.makeInner(innerWriter, innerExpr)
        innerExpr.transpileBlock(body, innerCtx)
        val code = innerWriter.toString().replace(Regex("\\bfield\\b"), backingFieldRef)
        outerWriter.raw(code)
    }

    /**
     * Transpile expression [body] as a string, replacing bare `field` references
     * with [backingFieldRef].
     */
    private fun asExpressionWithField(
        body: org.jetbrains.kotlin.psi.KtExpression,
        propName: String,
        backingFieldRef: String,
        expressionTranspiler: LuaExpressionTranspiler,
        ctx: TranspilerContext,
    ): String = expressionTranspiler.asExpression(body, ctx).replace(Regex("\\bfield\\b"), backingFieldRef)
}

