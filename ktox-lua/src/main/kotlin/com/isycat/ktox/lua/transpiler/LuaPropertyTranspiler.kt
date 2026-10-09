package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.isDefinitionSuppressed
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionReceiverPrefix
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.extensionFreeSetterName
import com.isycat.ktox.core.lazyDelegateBody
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
            // A property the HOST provides (`@get:NativeName("GetWorldMinX") val worldMinX: Float external get`, as the
            // dota bindings declare the world bounds; core's definition suppression) declares nothing: its reads call the
            // host's getter. `worldMinX = nil` was a stray global.
            if (element.isDefinitionSuppressed("get") && !element.hasInitializer() && element.delegate == null) return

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
                                expressionTranspiler.transpileBlock(body, context)
                                writer.endBlock()
                            } else {
                                writer.beginBlock("function $luaName(self)")
                                writer.line("return ${expressionTranspiler.asExpression(body, context)}")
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
                                expressionTranspiler.transpileBlock(body, context)
                                writer.endBlock()
                            } else {
                                writer.beginBlock(header)
                                writer.line("return ${expressionTranspiler.asExpression(body, context)}")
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
                // The SETTER half. An extension property has no storage of its own, so a `var` one
                // is a getter/setter PAIR of free functions — without the second, an assignment
                // fell through to a plain FIELD WRITE on the receiver and the setter body (the
                // engine call it wraps) never ran at all.
                emitExtensionPropertySetter(element, prefix, kotlinName, context, expressionTranspiler)
                writer.line()
                return
            }

            // A top-level `by lazy` is the same cached accessor a member's is, over a file-local
            // memo. Without it the property emitted as a bare `name = nil` — the body never ran and
            // every read answered nil, which is what a lazily-built config table looks like when it
            // is empty forever.
            val topLevelLazyBody = element.lazyDelegateBody() as? KtBlockExpression
            if (topLevelLazyBody != null) {
                val memo = "__${kotlinName}_lazy"
                // A separate DONE flag, not `memo == nil`: a lazy whose value IS nil (or false) is
                // computed and cached in Kotlin, and re-running the body on every read is a
                // different program — one whose side effects happen over and over.
                val computed = "__${kotlinName}_lazy_done"
                val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                writer.line("local $memo = nil")
                writer.line("local $computed = false")
                writer.beginBlock("function $getterName()")
                writer.beginBlock("if not $computed then")
                val stmts = topLevelLazyBody.statements
                for (stmt in stmts.dropLast(1)) expressionTranspiler.transpile(stmt, context)
                stmts.lastOrNull()?.let { last ->
                    writer.line("$memo = ${expressionTranspiler.asExpression(last, context)}")
                }
                writer.line("$computed = true")
                writer.endBlock()
                writer.line("return $memo")
                writer.endBlock()
                // A val core deferred keeps its global name, set once loading settles (DEFERRED_LOAD_TIME_VAL): hand-
                // written lua and the engine read the global.
                if (element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFERRED_LOAD_TIME_VAL) == true &&
                    !element.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)
                ) {
                    writer.line("ktox_face_at_settle(function() $kotlinName = $getterName() end)")
                }
                writer.line()
                return
            }

            // A top-level accessor-bodied property is a getter/setter FUNCTION pair — the JS
            // twin's shape. Core routes every read of it to `get<Name>()` (and a write to
            // `set<Name>(v)`), so the `name = nil` fall-through below emitted a field nothing
            // reads next to a call nothing defines: `val top: Int get() = …` was a hard nil-call
            // error at the first read.
            val getter = element.getter
            if (getter?.bodyExpression != null) {
                val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                val body = getter.bodyExpression!!
                writer.beginBlock("function $getterName()")
                if (body is KtBlockExpression) {
                    expressionTranspiler.transpileBlock(body, context)
                } else {
                    writer.line("return ${expressionTranspiler.asExpression(body, context)}")
                }
                writer.endBlock()
                writer.line()
                val setter = element.setter
                if (element.isVar && setter?.bodyExpression != null) {
                    val setterName = "set${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
                    val paramName = setter.parameter?.name ?: "value"
                    val setterBody = setter.bodyExpression!!
                    writer.beginBlock("function $setterName($paramName)")
                    if (setterBody is KtBlockExpression) {
                        expressionTranspiler.transpileBlock(setterBody, context)
                    } else {
                        writer.line("${expressionTranspiler.asExpression(setterBody, context)} = $paramName")
                    }
                    writer.endBlock()
                    writer.line()
                }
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
        // A dot-called (static) accessor has no `self`: an object's or companion's field lives on the table.
        val backingFieldRef =
            if (isStatic) luaMemberRef(className, nativePropName ?: kotlinName) else luaDot("self", nativePropName ?: kotlinName)
        val getter = element.getter

        if (getter?.bodyExpression != null) {
            val body = getter.bodyExpression!!
            if (body is KtBlockExpression) {
                writer.beginBlock("function $className$separator$name()")
                expr.transpileBlock(body, context)
                writer.endBlock()
            } else {
                writer.beginBlock("function $className$separator$name()")
                writer.line("return ${expr.asExpression(body, context)}")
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
     * Emits the free SETTER function of an extension property, `<Prefix>_set_<name>(self, value)`.
     *
     * Only for a `var`: an extension has no backing field, so Kotlin requires an explicit setter
     * body and there is nothing to emit without one.
     */
    private fun emitExtensionPropertySetter(
        element: KtProperty,
        primitivePrefix: String?,
        kotlinName: String,
        context: TranspilerContext,
        expressionTranspiler: LuaExpressionTranspiler,
    ) {
        if (!element.isVar) return
        val setter = element.setter ?: return
        val body = setter.bodyExpression ?: return
        val prefix = primitivePrefix ?: element.declaredExtensionReceiverPrefix() ?: return
        val paramName = setter.parameter?.name ?: "value"
        val writer = context.writer
        writer.line()
        writer.beginBlock("function ${extensionFreeSetterName(prefix, kotlinName)}(self, $paramName)")
        if (body is KtBlockExpression) {
            expressionTranspiler.transpileBlock(body, context)
        } else {
            expressionTranspiler.transpile(body, context)
        }
        writer.endBlock()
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
        // A dot-called (static) accessor has no `self`: an object's or companion's field lives on the table.
        val backingFieldRef =
            if (isStatic) luaMemberRef(className, nativePropName ?: kotlinName) else luaDot("self", nativePropName ?: kotlinName)
        val setter = element.setter

        if (setter?.bodyExpression != null) {
            val paramName = setter.parameter?.name ?: "value"
            val body = setter.bodyExpression!!
            if (body is KtBlockExpression) {
                writer.beginBlock("function $className$separator$name($paramName)")
                expr.transpileBlock(body, context)
                writer.endBlock()
            } else {
                writer.beginBlock("function $className$separator$name($paramName)")
                writer.line("${expr.asExpression(body, context)} = $paramName")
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
            // `by lazy { ... }` → cached getter over a hidden backing field __propName_lazy.
            //
            // An OBJECT's accessor is a dot function with no `self`, so its store is the object's own
            // table; an instance's is `self`. A body of several statements ASSIGNS its last
            // expression — emitting the block verbatim left the value as a bare expression statement,
            // which stores nothing and is not even valid lua.
            val lazyBody = lazyLambda.bodyExpression
            val store = if (isStatic) className else "self"
            val backingField = "$store.__${kotlinName}_lazy"
            // See the top-level twin above: a nil or false value is a COMPUTED one.
            val computedField = "$store.__${kotlinName}_lazy_done"
            val getterName = "get${kotlinName.replaceFirstChar { it.uppercaseChar() }}"
            writer.beginBlock("function $className$separator$getterName()")
            writer.beginBlock("if not $computedField then")
            if (lazyBody != null) {
                val stmts = lazyBody.statements
                for (stmt in stmts.dropLast(1)) expressionTranspiler.transpile(stmt, ctx)
                stmts.lastOrNull()?.let { last ->
                    writer.line("$backingField = ${expressionTranspiler.asExpression(last, ctx)}")
                }
            }
            writer.line("$computedField = true")
            writer.endBlock()
            writer.line("return $backingField")
            writer.endBlock()
            // A companion's or an object's val core deferred keeps its static NAME, set once loading settles.
            if (prop.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFERRED_LOAD_TIME_VAL) == true &&
                (prop.parent?.parent as? org.jetbrains.kotlin.psi.KtObjectDeclaration)?.isObjectLiteral() == false
            ) {
                val call = if (separator == ":") luaMethodCall(className, getterName, "") else "$className.$getterName()"
                writer.line("ktox_face_at_settle(function() ${luaMemberRef(className, kotlinName)} = $call end)")
            }
            writer.line()
            return
        }

        // ---- Getter ----
        // Note: @get:NativeName is resolved by core (KtPropertyTranspiler.transpile) and handled
        // via transpileNativeGetter before this method is called. This method handles all remaining
        // getter cases: explicit getter bodies (when @get:NativeName is absent) and abstract/interface stubs.
        val nativePropName = prop.declaredNativeName()
        val getter = prop.getter
        // A dot-called (static) accessor has no `self`: an object's or companion's field lives on the table.
        val backingFieldRef =
            if (isStatic) luaMemberRef(className, nativePropName ?: kotlinName) else luaDot("self", nativePropName ?: kotlinName)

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

        // OBJECT property with initializer: emit as a plain table field `ClassName.prop = value`,
        // WHATEVER getter sits beside it. Kotlin gives a property a backing field exactly when it has
        // an initializer or an accessor reads `field`, and an initializer without one is a compile
        // error - so the initializer is always stored: a bodied getter reads it (`var y = "a";
        // get() = field + "?"` read nil at first, the field never set) and so does a @get:NativeName
        // accessor without a body. Keyed on the OWNER being an object — objects have no constructor
        // to initialize fields in — NOT on the dispatch style: instance-like objects (#152) define
        // accessors colon-style but still carry their fields on the table (dropping them left
        // interface-typed field reads nil).
        val isObjectOwner = prop.parent?.parent is KtObjectDeclaration
        if (isObjectOwner && prop.initializer != null) {
            writer.line(
                "${luaMemberRef(className, kotlinName)} = " +
                    expressionTranspiler.asExpression(prop.initializer!!, ctx),
            )
            writer.line()
        }
        if (needsGetter) {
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
                        expressionTranspiler.transpileBlock(body, ctx)
                        writer.endBlock()
                    } else {
                        writer.beginBlock("function $className$separator$getterName()")
                        writer.line("return ${expressionTranspiler.asExpression(body, ctx)}")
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
                            expressionTranspiler.transpileBlock(body, ctx)
                            writer.endBlock()
                        } else {
                            writer.beginBlock("function $className$separator$setterName($paramName)")
                            writer.line("${expressionTranspiler.asExpression(body, ctx)} = $paramName")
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
}
