package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionReceiverPrefix
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolveNativeName
import com.isycat.ktox.lua.transpiler.LuaPropertyTranspiler.transpilePropertyAccessors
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
     * The `@ReplaceReferencesWithLiteral` skip and the `@get:NativeName`/`@set:NativeName`
     * hooks are handled by the core [KtPropertyTranspiler.transpile]; only properties that
     * genuinely need a declaration reach this method.
     */
    override fun transpileProperty(
        element: KtProperty,
        nativeGetName: String?,
        nativeSetName: String?,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val expressionTranspiler =
            (context as? LuaFileTranspiler.LuaTranspilerContext)?.expressionTranspiler ?: return
        val owner = expressionTranspiler.getOwnerClass()

        if (owner != null) {
            val isStatic = (element.parent?.parent as? KtObjectDeclaration)?.let { it.isCompanion() || it.superTypeListEntries.isEmpty() } == true // instance-like objects colon (#152)
            transpilePropertyAccessors(
                element,
                owner,
                isStatic,
                nativeGetName,
                nativeSetName,
                context,
                expressionTranspiler,
            )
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
                                transpileBodyWithField(
                                    body,
                                    kotlinName,
                                    "self.$kotlinName",
                                    expressionTranspiler,
                                    context,
                                )
                                writer.endBlock()
                            } else {
                                writer.beginBlock("function $luaName(self)")
                                writer.line(
                                    "return ${
                                        asExpressionWithField(
                                            body,
                                            kotlinName,
                                            "self.$kotlinName",
                                            expressionTranspiler,
                                            context,
                                        )
                                    }",
                                )
                                writer.endBlock()
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock("function $luaName(self)")
                            writer.line(
                                "return ${expressionTranspiler.asExpression(element.initializer!!, context)}",
                            )
                            writer.endBlock()
                        }

                        else -> {
                            writer.line("function $luaName(self) end")
                        }
                    }
                } else {
                    // Class receiver. The lowering stamp carries the prefix CORE named the free
                    // face with, and a class receiver always has one: the getter emits as
                    // `function <Prefix>_<name>(self)` and every read calls it. A method install
                    // would only resolve for a receiver carrying the class's metatable — host
                    // class tables may never exist as globals at all (#86), and a NETWORKED table
                    // is a plain table built by the engine's event layer, never by the constructor
                    // that sets one (#247). The colon face survives only for a receiver core could
                    // name no prefix for (an unbounded type parameter).
                    val baseTypeRaw = receiverText.substringBefore("<").substringBefore("?").trim()
                    val stamped = element.declaredExtensionReceiverPrefix()
                    val header =
                        if (stamped != null) {
                            "function ${stamped}_$kotlinName(self)"
                        } else {
                            "function $baseTypeRaw:$kotlinName()"
                        }
                    when {
                        getter != null && getter.bodyExpression != null -> {
                            val body = getter.bodyExpression!!
                            if (body is KtBlockExpression) {
                                writer.beginBlock(header)
                                transpileBodyWithField(
                                    body,
                                    kotlinName,
                                    "self.$kotlinName",
                                    expressionTranspiler,
                                    context,
                                )
                                writer.endBlock()
                            } else {
                                writer.beginBlock(header)
                                writer.line(
                                    "return ${
                                        asExpressionWithField(
                                            body,
                                            kotlinName,
                                            "self.$kotlinName",
                                            expressionTranspiler,
                                            context,
                                        )
                                    }",
                                )
                                writer.endBlock()
                            }
                        }

                        element.initializer != null -> {
                            writer.beginBlock(header)
                            writer.line(
                                "return ${expressionTranspiler.asExpression(element.initializer!!, context)}",
                            )
                            writer.endBlock()
                        }

                        else -> {
                            writer.line("$header end")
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

    /**
     * Called by core when a property carries `@get:NativeName("name")`.
     *
     * Emits a Lua getter method named [name].  If the property has an explicit
     * getter body the body is used; otherwise a simple backing-field accessor is
     * generated.  When the property has a custom getter body the emission is
     * deferred here so that [transpilePropertyAccessors] does not produce a
     * duplicate — it only emits the custom getter when `@get:NativeName` is absent.
     */
    override fun transpileNativeGetter(
        element: KtProperty,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val expr = (context as? LuaFileTranspiler.LuaTranspilerContext)?.expressionTranspiler ?: return
        val owner = expr.getOwnerClass() ?: return
        val className = owner.name ?: return
        val isStatic = (element.parent?.parent as? KtObjectDeclaration)?.let { it.isCompanion() || it.superTypeListEntries.isEmpty() } == true // instance-like objects colon (#152)
        val separator = if (isStatic) "." else ":"
        val kotlinName = element.name ?: return
        val nativePropName = element.declaredNativeName()
        val backingFieldRef = "self.${nativePropName ?: kotlinName}"
        val getter = element.getter

        if (getter?.bodyExpression != null) {
            val body = getter.bodyExpression!!
            if (body is KtBlockExpression) {
                writer.beginBlock("function $className$separator$name()")
                transpileBodyWithField(body, kotlinName, backingFieldRef, expr, context)
                writer.endBlock()
            } else {
                writer.beginBlock("function $className$separator$name()")
                writer.line(
                    "return ${asExpressionWithField(body, kotlinName, backingFieldRef, expr, context)}",
                )
                writer.endBlock()
            }
        } else {
            writer.beginBlock("function $className$separator$name()")
            writer.line("return $backingFieldRef")
            writer.endBlock()
        }
        writer.line()
    }

    /**
     * Called by core when a `var` property carries `@set:NativeName("name")`.
     *
     * Emits a Lua setter method named [name].  If the property has an explicit
     * setter body the body is used; otherwise a simple backing-field assignment
     * is generated.  When the property has a custom setter body the emission is
     * deferred here so that [transpilePropertyAccessors] does not produce a
     * duplicate — it only emits the custom setter when `@set:NativeName` is absent.
     */
    override fun transpileNativeSetter(
        element: KtProperty,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer
        val expr = (context as? LuaFileTranspiler.LuaTranspilerContext)?.expressionTranspiler ?: return
        val owner = expr.getOwnerClass() ?: return
        val className = owner.name ?: return
        val isStatic = (element.parent?.parent as? KtObjectDeclaration)?.let { it.isCompanion() || it.superTypeListEntries.isEmpty() } == true // instance-like objects colon (#152)
        val separator = if (isStatic) "." else ":"
        val kotlinName = element.name ?: return
        val nativePropName = element.declaredNativeName()
        val backingFieldRef = "self.${nativePropName ?: kotlinName}"
        val setter = element.setter

        if (setter?.bodyExpression != null) {
            val paramName = setter.parameter?.name ?: "value"
            val body = setter.bodyExpression!!
            if (body is KtBlockExpression) {
                writer.beginBlock("function $className$separator$name($paramName)")
                transpileBodyWithField(body, kotlinName, backingFieldRef, expr, context)
                writer.endBlock()
            } else {
                writer.beginBlock("function $className$separator$name($paramName)")
                writer.line(
                    "${asExpressionWithField(body, kotlinName, backingFieldRef, expr, context)} = $paramName",
                )
                writer.endBlock()
            }
        } else {
            writer.beginBlock("function $className$separator$name(value)")
            writer.line("$backingFieldRef = value")
            writer.endBlock()
        }
        writer.line()
    }

    private fun transpilePropertyAccessors(
        prop: KtProperty,
        owner: org.jetbrains.kotlin.psi.KtClassOrObject?,
        isStatic: Boolean,
        nativeGetName: String?,
        nativeSetName: String?,
        ctx: TranspilerContext,
        expressionTranspiler: LuaExpressionTranspiler,
    ) {
        val writer = ctx.writer
        val className = owner?.name ?: "Unknown"
        val separator = if (isStatic) "." else ":"
        val kotlinName = prop.name ?: return

        // ---- `by lazy` delegate ----
        val delegate = prop.delegate
        val lazyLambda: KtLambdaExpression? =
            delegate?.expression?.let { delegateExpr ->
                if (delegateExpr !is KtCallExpression) return@let null
                val callee = delegateExpr.calleeExpression as? KtNameReferenceExpression ?: return@let null
                if (callee.getReferencedName() != "lazy") return@let null
                delegateExpr.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: delegateExpr.valueArguments
                        .firstOrNull()
                        ?.getArgumentExpression() as? KtLambdaExpression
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
        // Note: @get:NativeName is resolved by core (KtPropertyTranspiler.transpile) and handled
        // via transpileNativeGetter before this method is called. This method handles all remaining
        // getter cases: explicit getter bodies (when @get:NativeName is absent) and abstract/interface stubs.
        val nativePropName = prop.declaredNativeName()
        val getter = prop.getter
        val backingFieldRef = "self.${nativePropName ?: kotlinName}"

        // Should we generate a getter?
        // - explicit getter body in Kotlin (when @get:NativeName is absent)
        // - abstract property (no initializer and no delegate), only when @get:NativeName absent
        // - interface property stub, only when @get:NativeName absent
        // When @get:NativeName IS present (nativeGetName != null), transpileNativeGetter already
        // handled the getter (including any custom body) so we must not emit a duplicate.
        val hasCustomGetter = getter != null && getter.bodyExpression != null
        // Abstractness is the MODIFIER, nothing else: a class-body `val x: T` assigned in `init`
        // has no initializer either, and it is a plain FIELD (reads emit `self.x`) — emitting a
        // stub getter for it would just be dead, misleading code.
        val isAbstract = prop.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)
        val isInterface = (owner as? KtClass)?.isInterface() == true
        val needsGetter = nativeGetName == null && (hasCustomGetter || isAbstract || isInterface)

        // OBJECT property with initializer and no getter of any kind: emit as a plain table
        // field `ClassName.prop = value`. Keyed on the OWNER being an object — objects have
        // no constructor to initialize fields in — NOT on the dispatch style: instance-like
        // objects (#152) define accessors colon-style but still carry their fields on the
        // table (dropping them left interface-typed field reads nil).
        // Guard: if @get:NativeName is present, transpileNativeGetter already handled the getter;
        // don't emit the static field because the native getter reads from it directly.
        val isObjectOwner = prop.parent?.parent is KtObjectDeclaration
        if (isObjectOwner && !needsGetter && nativeGetName == null && prop.initializer != null) {
            writer.line(
                "${luaMemberRef(className, kotlinName)} = " +
                    expressionTranspiler.asExpression(prop.initializer!!, ctx),
            )
            writer.line()
            // Fall through to check for an explicit var setter below.
        } else if (needsGetter) {
            when {
                hasCustomGetter -> {
                    // Explicit getter body (only reached when @get:NativeName is absent;
                    // when present, needsGetter excludes hasCustomGetter so transpileNativeGetter
                    // handles the getter including any custom body).
                    val getterName =
                        nativePropName
                            ?: "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val body = getter.bodyExpression!!
                    if (body is KtBlockExpression) {
                        writer.beginBlock("function $className$separator$getterName()")
                        transpileBodyWithField(body, kotlinName, backingFieldRef, expressionTranspiler, ctx)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$getterName()")
                        writer.line(
                            "return ${
                                asExpressionWithField(
                                    body,
                                    kotlinName,
                                    backingFieldRef,
                                    expressionTranspiler,
                                    ctx,
                                )
                            }",
                        )
                        writer.endBlock()
                    }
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
            val setter = prop.setter

            // Should we generate a setter?
            // When @set:NativeName IS present (nativeSetName != null), transpileNativeSetter already
            // handled the setter (including any custom body) so we must not emit a duplicate.
            val hasCustomSetter = setter != null && setter.bodyExpression != null
            // Same rule as the getter above: only the MODIFIER makes a property abstract.
            val isAbstractSetter = isAbstract
            val needsSetter = nativeSetName == null && (hasCustomSetter || isAbstractSetter || isInterface)

            if (needsSetter) {
                when {
                    hasCustomSetter -> {
                        // Explicit setter body (only reached when @set:NativeName is absent;
                        // when present, needsSetter excludes hasCustomSetter so transpileNativeSetter
                        // handles the setter including any custom body).
                        val setterName =
                            nativePropName
                                ?: "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                        val paramName = setter.parameter?.name ?: "value"
                        val body = setter.bodyExpression!!
                        if (body is KtBlockExpression) {
                            writer.beginBlock("function $className$separator$setterName($paramName)")
                            transpileBodyWithField(
                                body,
                                kotlinName,
                                backingFieldRef,
                                expressionTranspiler,
                                ctx,
                            )
                            writer.endBlock()
                        } else {
                            writer.beginBlock("function $className$separator$setterName($paramName)")
                            writer.line(
                                "${
                                    asExpressionWithField(
                                        body,
                                        kotlinName,
                                        backingFieldRef,
                                        expressionTranspiler,
                                        ctx,
                                    )
                                } = $paramName",
                            )
                            writer.endBlock()
                        }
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
