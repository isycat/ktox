package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.isDefinitionSuppressed
import com.isycat.ktox.core.KtPropertyTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredExtensionReceiverPrefix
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
            // The FIELD first, and then the accessors over it - not one or the other. An initializer
            // means a backing field whether or not a bodied accessor reads it, and an object's
            // `var y = "a"; get() = field + "?"` used to emit the field alone: every `Cfg.getY()` read
            // was a TypeError. A member the object emitter DEFERRED to __ktoxInit__ (its initializer
            // reads a sibling) is already in the literal as null; only its accessors emit here.
            if (isInObject && element.initializer != null) {
                val name = element.declaredNativeName() ?: element.name ?: return
                val deferred = (context as? JsFileTranspiler.JsTranspilerContext)?.fileTranspiler?.deferredObjectInitializers
                if (deferred?.contains(element) != true) {
                    writer.line("$name: ${expr.asExpression(element.initializer!!, context)},")
                }
            }
            if (isInCompanion && element.initializer != null) {
                // An ENUM's companion constants belong to the enum emitter: it renders an object
                // literal, not a class body, so `static X = …` there is a syntax error and the
                // constant has to be assigned after the object binds (#195).
                if (objectParent?.isEnumCompanion() == true) return
                val name = element.declaredNativeName() ?: element.name ?: return
                writer.line("static $name = ${expr.asExpression(element.initializer!!, context)};")
                writer.line()
            }
            val pName = element.declaredNativeName() ?: element.name ?: return
            val capName = pName.replaceFirstChar { it.uppercaseChar() }
            // A COMPANION member's accessor is a STATIC: core expands companion members into the
            // outer class's own scope, and every read site calls the class (`Registry.getEntries()`).
            // Without the prefix the accessor was an instance method next to a static call —
            // `Registry.getEntries is not a function` the first time the value was touched. An enum
            // companion is excluded: the enum emitter renders an object literal, where method
            // shorthand is legal and `static` is a SyntaxError.
            val accessorPrefix =
                if (isInCompanion && objectParent?.isEnumCompanion() != true) "static " else ""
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
                writer.beginBlock("${accessorPrefix}get$capName()")
                // A separate DONE flag, not `=== undefined`: a lazy whose value IS undefined (or
                // null, or false) is computed and cached in Kotlin, and re-running the body on
                // every read is a different program — one whose side effects happen over and over.
                writer.beginBlock("if (this.__${pName}_lazy_done !== true)")
                val stmts = memberLazyBody.statements
                if (stmts.size == 1) {
                    writer.line("this.__${pName}_lazy = ${expr.asExpression(stmts[0], context)};")
                } else {
                    writer.line("this.__${pName}_lazy = ${expr.asExpression(memberLazyBody, context)};")
                }
                writer.line("this.__${pName}_lazy_done = true;")
                writer.endBlock()
                writer.line("return this.__${pName}_lazy;")
                writer.endBlock(if (isInObject) "," else "")
                // A val core deferred keeps its NAME (DEFERRED_LOAD_TIME_VAL): an accessor over the getter, for code that
                // reads the name.
                if (element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFERRED_LOAD_TIME_VAL) == true) {
                    writer.line("${accessorPrefix}get $pName() { return this.get$capName(); }${if (isInObject) "," else ""}")
                }
                return
            }
            val getter = element.getter
            val setter = element.setter
            // An accessor annotated @get:/@set:NativeName is DEFINED under that name - it is what every
            // use site calls (core resolves the reads and writes to it) and what hand-written JS calls:
            // over the backing field when the accessor has no body of its own. An abstract or interface
            // property's accessor is an implementor's and is not defined here.
            val getterName = nativeGetName ?: "get$capName"
            val setterName = nativeSetName ?: "set$capName"
            val hasBackingField =
                getter?.bodyExpression == null &&
                    !element.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD) &&
                    !(owner is org.jetbrains.kotlin.psi.KtClass && owner.isInterface())
            if (getter?.bodyExpression != null) {
                writer.beginBlock("${accessorPrefix}$getterName()")
                val getterBody = getter.bodyExpression!!
                if (getterBody is KtBlockExpression) {
                    expr.transpileBlock(getterBody, context)
                } else {
                    writer.line("return ${expr.asExpression(getterBody, context)};")
                }
                writer.endBlock(if (isInObject) "," else "")
            } else if (nativeGetName != null && hasBackingField) {
                writer.beginBlock("${accessorPrefix}$getterName()")
                writer.line("return this.$pName;")
                writer.endBlock(if (isInObject) "," else "")
            }
            if (setter?.bodyExpression != null) {
                val paramName = setter.parameter?.name ?: "value"
                writer.beginBlock("${accessorPrefix}$setterName($paramName)")
                val setterBody = setter.bodyExpression!!
                if (setterBody is KtBlockExpression) {
                    expr.transpileBlock(setterBody, context)
                } else {
                    writer.line("${expr.asExpression(setterBody, context)};")
                }
                writer.endBlock(if (isInObject) "," else "")
            } else if (element.isVar && nativeSetName != null && hasBackingField) {
                writer.beginBlock("${accessorPrefix}$setterName(value)")
                writer.line("this.$pName = value;")
                writer.endBlock(if (isInObject) "," else "")
            }
            return
        }

        // Top-level property
        val name = element.declaredNativeName() ?: element.name ?: return
        // A property the HOST provides (`@get:NativeName("GetWorldMinX") val worldMinX: Float external get`, as a game engine's
        // bindings declare its world bounds; core's definition suppression) declares nothing here: its reads call the
        // host's getter. `const worldMinX;` was no JS at all.
        if (element.isDefinitionSuppressed("get") && !element.hasInitializer() && element.delegate == null) return
        val keyword = if (element.isVar) "let" else "const"

        // An EXTENSION property's getter is a FREE function taking the receiver as its argument.
        // JS has no member face to fall back on — a `class` body cannot host an accessor for a
        // type declared elsewhere, and the values an extension exists for are plain objects off
        // the wire anyway. Before this, the getter emitted as a receiverless `function getAsOffer()`
        // whose body read `this` (the module object) while every use site emitted a bare
        // `offer.asOffer` field read: `undefined` for every value, and in panorama that meant a
        // shop of zero cards with no error anywhere (#247).
        if (transpileExtensionPropertyGetter(element, context, writer)) return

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
            // See the member twin above: a null or false value is a COMPUTED one.
            writer.line("let __${name}_lazy_done = false;")
            writer.beginBlock("function get${name.replaceFirstChar { it.uppercaseChar() }}()")
            writer.beginBlock("if (!__${name}_lazy_done)")
            if (lazyBody != null) {
                // A body of several statements ASSIGNS its last expression, exactly as ktox-lua's
                // twin does. Emitting the block verbatim ran every statement and stored NOTHING —
                // the memo kept its initial null, so a multi-statement lazy answered null forever
                // while its body dutifully computed the value and dropped it.
                val stmts = lazyBody.statements
                for (stmt in stmts.dropLast(1)) expr.transpile(stmt, context)
                stmts.lastOrNull()?.let { last ->
                    writer.line("__${name}_lazy = ${expr.asExpression(last, context)};")
                }
            }
            writer.line("__${name}_lazy_done = true;")
            writer.endBlock()
            writer.line("return __${name}_lazy;")
            writer.endBlock()
            // A val core deferred keeps its global NAME (DEFERRED_LOAD_TIME_VAL): an accessor over the getter.
            if (element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFERRED_LOAD_TIME_VAL) == true &&
                !element.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)
            ) {
                val getterName = "get${name.replaceFirstChar { it.uppercaseChar() }}"
                writer.line("Object.defineProperty(globalThis, \"$name\", { get: $getterName, configurable: true, enumerable: true });")
            }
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

    /**
     * Emits an extension property's getter as `function <Prefix>_<name>(self) { … }`, the shape
     * every use site of it calls. [Prefix] is CORE's — the lowering resolved which prefix the free
     * face is named with and stamped the declaration, and the same resolution renamed the reads, so
     * re-deriving it here could only disagree with them.
     *
     * Returns false when core named NO free face for the receiver (a primitive-ish receiver, whose
     * names the language owns, or an unbounded type parameter): JS routes neither, so the caller's
     * historic emission stands rather than a new name nothing calls.
     *
     * Only the GETTER: core routes no extension-property WRITE in any backend, so a setter here
     * would be a function no use site reaches.
     */
    private fun transpileExtensionPropertyGetter(
        element: KtProperty,
        context: TranspilerContext,
        writer: JsWriter,
    ): Boolean {
        val receiverTypeRef = element.receiverTypeReference ?: return false
        val ctx = context as? JsFileTranspiler.JsTranspilerContext ?: return false
        // Core's prefix, or — for a Kotlin builtin receiver, whose prefix is each language's own —
        // the scoped name this emitter's read routing expects (JsFileTranspiler
        // .primitiveExtensionProperties). Before, `val String.shout` fell through to a
        // receiverless `function getShout()` reading `this`, which no read site could reach.
        val builtinBase =
            JsFileTranspiler
                .resolvedReceiverBaseText(receiverTypeRef)
                .substringBefore('<')
                .substringBefore('?')
                .trim()
                .takeIf { it in com.isycat.ktox.core.KotlinMetadata.KOTLIN_BUILTIN_TYPES }
        val prefix =
            element.declaredExtensionReceiverPrefix()
                ?: builtinBase?.let { JsFileTranspiler.scopedExtensionFunctionName(it, "").removeSuffix("_") }
                ?: return false
        val body = element.getter?.bodyExpression ?: return false
        // The property's own @NativeName renames the free function's suffix — the same
        // composition core's read resolution uses, so the two cannot drift apart.
        val emittedName = element.declaredNativeName() ?: element.name ?: return false
        // `this` in the body IS the receiver parameter — the same rebinding an extension FUNCTION's
        // body gets (JsFunctionTranspiler), so both faces of one receiver read it the same way.
        val bodyExpr =
            JsExpressionTranspiler(
                writer,
                ctx.expressionTranspiler.getOwnerClass(),
                ctx.fileTranspiler,
                receiverAlias = "self",
            )
        val bodyCtx = context.makeInner(writer, bodyExpr)
        writer.beginBlock("function ${prefix}_$emittedName(self)")
        if (body is KtBlockExpression) {
            bodyExpr.transpileBlock(body, bodyCtx)
        } else {
            writer.line("return ${bodyExpr.asExpression(body, bodyCtx)};")
        }
        writer.endBlock()
        writer.line()
        return true
    }
}
