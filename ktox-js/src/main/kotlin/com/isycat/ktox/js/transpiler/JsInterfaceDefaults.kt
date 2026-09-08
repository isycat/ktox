package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.fieldBackedAbstractProperties
import com.isycat.ktox.core.implementedSourceInterfaceNames
import com.isycat.ktox.core.unprovidedInterfaceDefaults
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClassOrObject

/**
 * Materializes on [cls] every default-bodied interface method and default-getter property of its
 * source-interface closure that [cls] does not provide itself, then the accessors its FIELD-backed
 * abstract properties owe.
 *
 * An interface emits NOTHING in JS (see [JsClassTranspiler.transpileInterfaceDeclaration]), so an
 * implementor has no prototype to inherit a default from: `Impl("x").greet()` was `greet is not a
 * function` for every taker of a default, and a `by` delegation forwarding to one crashed one call
 * deeper. The body transpiles with the INTERFACE as owner scope — its members resolve against
 * `this`, which dispatches to the implementor at runtime. (The same rule, and the same bookkeeping,
 * as ktox-lua's emitInterfaceDefaultMembers: one behaviour, two renderings.)
 *
 * Method SHORTHAND, not `Object.assign` on the prototype: a shorthand member IS a prototype method,
 * so a subclass inherits it exactly as lua reaches it through `__index`, and its `this` is the
 * receiver — an arrow-function property would capture the enclosing scope's instead. Callers emit
 * this AFTER the declared members and BEFORE any synthesized data-class members: two same-named
 * members in one JS class body resolve to the LAST one, so the `provided` bookkeeping (not
 * ordering luck) is what lets a declared override win, and Kotlin's generated toString/equals must
 * beat an interface default, never the other way round.
 *
 * WHICH members are owed is core's ([unprovidedInterfaceDefaults]); this renders them. PUBLIC,
 * like ktox-lua's, because a class emitted by another transpiler (a host-framework view
 * transpiler) is the same class and owes the same members.
 *
 * [objectLiteralStyle] adds the trailing comma an object literal's members need — the same fork
 * [JsFunctionTranspiler] makes for an object's own methods.
 */
fun emitInterfaceDefaults(
    cls: KtClassOrObject,
    context: TranspilerContext,
    objectLiteralStyle: Boolean,
) {
    val writer = context.writer as? JsWriter ?: return
    val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return
    val resolveClass = { simple: String ->
        context.expressionTranspiler.resolveSourceSymbol(simple) as? KtClassOrObject
    }
    val separator = if (objectLiteralStyle) "," else ""
    for (member in cls.unprovidedInterfaceDefaults(resolveClass)) {
        val bodyExpr = expr.withOwner(member.declaringInterface)
        val bodyContext = context.makeInner(writer, bodyExpr)
        val params =
            member.function
                ?.let { JsFunctionTranspiler.buildParamList(it, bodyExpr, bodyContext, isExtension = false) }
                .orEmpty()
        writer.beginBlock("${member.emittedName}($params)")
        when (val body = member.body) {
            is KtBlockExpression -> bodyExpr.transpileBlock(body, bodyContext)
            else -> writer.line("return ${bodyExpr.asExpression(body, bodyContext)};")
        }
        writer.endBlock(separator)
        // A default whose roots emit under different names answers to every one of them.
        for (alias in member.aliases) {
            writer.line("$alias(..._args) { return this.${member.emittedName}(..._args); }$separator")
        }
    }
    emitAbstractPropertyAccessors(cls, context, objectLiteralStyle)
}

/**
 * Emits the accessor a supertype-typed read goes through for every ABSTRACT property [cls] backs
 * with a plain FIELD — `getName() { return this.name; }`.
 *
 * The reading half of [com.isycat.ktox.core.isAbstractMember]: a call site typed as the interface
 * cannot know whether the implementor in hand stores the value or computes it, so it always calls,
 * and the stored ones have to answer that call. Emitted LAST so a field read wins any name it could
 * share with a member above — the last member in a JS class body is the one that survives. (The
 * same rule, and the same comment, as ktox-lua: one behaviour, two renderings.)
 */
fun emitAbstractPropertyAccessors(
    cls: KtClassOrObject,
    context: TranspilerContext,
    objectLiteralStyle: Boolean,
) {
    val writer = context.writer as? JsWriter ?: return
    val resolveClass = { simple: String ->
        context.expressionTranspiler.resolveSourceSymbol(simple) as? KtClassOrObject
    }
    val separator = if (objectLiteralStyle) "," else ""
    for (backing in cls.fieldBackedAbstractProperties(resolveClass)) {
        val suffix = backing.sourceName.replaceFirstChar { it.uppercaseChar() }
        writer.line("get$suffix() { return this.${backing.fieldName}; }$separator")
        if (backing.isMutable) {
            writer.line("set$suffix(value) { this.${backing.fieldName} = value; }$separator")
        }
    }
}

/**
 * Records the SOURCE interfaces [cls] implements, as a list on the emitted binding.
 *
 * An interface is not a JS value, so `x is Marker` cannot be an `instanceof` — the name was never
 * declared and the check threw a ReferenceError that took the whole script with it (#176). The list
 * is the full closure, superclasses' interfaces included, so a membership test reads one property
 * and no chain. For an object it is the object's own list, not a static beside it: an object
 * literal's constructor is the plain Object every other literal shares, so a static there would
 * answer for all of them. (The same rule, and the same list, as ktox-lua's `__ktox_interfaces`.)
 */
fun emitInterfaceMembership(
    cls: KtClassOrObject,
    name: String,
    context: TranspilerContext,
) {
    val writer = context.writer as? JsWriter ?: return
    // The frontend's supertype closure — a classpath library's interface as much as a source one;
    // the source-only walk answers for a class it did not analyze.
    val interfaces =
        KtoxAnalysis.implementedInterfaceNames(cls)
            ?: cls.implementedSourceInterfaceNames { context.expressionTranspiler.resolveSourceSymbols(it) }
    if (interfaces.isEmpty()) return
    writer.line("$name.__ktox_interfaces = [${interfaces.joinToString(", ") { "\"$it\"" }}];")
}
