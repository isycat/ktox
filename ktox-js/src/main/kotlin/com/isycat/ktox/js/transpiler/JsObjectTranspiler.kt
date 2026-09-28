package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.isLazyDelegate
import com.isycat.ktox.core.KtObjectTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.nestedClassifiers
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid

/**
 * Transpiles Kotlin `object` declarations to JavaScript frozen singleton literals.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin object
 * in valid JavaScript.
 *
 * Kotlin `object` → `const Name = Object.freeze({ ... })`.
 *
 * `init { … }` blocks emit as a generated `__ktoxInit__()` member invoked immediately after the
 * literal — dropping them silently shipped objects whose registrations (event listeners wired in
 * init) never happened. NOTE the semantic shift vs Kotlin: a Kotlin object initializes LAZILY on
 * first access; the JS literal runs init at SCRIPT LOAD. For panorama objects that register
 * listeners this is benign (subscription order does not matter), but init code must not depend
 * on state that only exists later.
 *
 * Companion object handling (expanding members into the parent scope) is managed
 * entirely by the core [KtObjectTranspiler.transpile] default — this transpiler
 * only handles the singleton (non-companion) case.
 */
object JsObjectTranspiler : KtObjectTranspiler {
    override fun transpileObjectDeclaration(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val name = element.name ?: return

        // Freeze for immutability — UNLESS the object holds mutable state (a `var` property). Freezing a
        // var makes it read-only, so `Obj.theVar = x` throws "Cannot assign to read only property".
        // A `by lazy` member writes its memo on FIRST READ, so a frozen object literal would throw
        // "object is not extensible" the moment anything read it.
        val hasMutableState =
            element.declarations.filterIsInstance<KtProperty>().any { it.isVar || it.isLazyDelegate() }
        // An object that extends a class IS an instance of it: the base constructor builds it and the
        // object's own members are laid over the result. A bare literal answered `instanceof` false
        // and read every inherited property as undefined, with nothing raised.
        val base = JsClassTranspiler.superConstructorCall(element, context)
        // Nested classifiers BEFORE the literal, unlike a class's (which go after): __ktoxInit__
        // runs at LOAD, immediately after the literal binds, so a property initializer that
        // constructs one of these has to find it already declared. They cannot live in the literal
        // either — this emitter used to dispatch them straight into it, and `const Verdict = {…}`
        // between two members does not parse.
        val nestedSiblings = element.nestedClassifiers()
        for (nested in nestedSiblings) context.transpileDefault(nested)
        val opening = if (base != null) "Object.assign($base, {" else "{"
        writer.line("const $name = $opening")
        writer.indent()
        // A property whose initializer READS ANOTHER MEMBER cannot be written inline: inside an
        // object literal `this` is the ENCLOSING scope's, so `maxLevel: this.rows.length` threw at
        // script load and took every export in the file with it. Those go into the literal as null
        // and are assigned in __ktoxInit__, where `this` is the object.
        val members = memberNames(element)
        val deferred =
            element.declarations
                .filterIsInstance<KtProperty>()
                .filter { it.initializer != null && readsOwnMember(it, members) }
        deferred.forEach { writer.line("${it.name}: null,") }
        // NOT transpileObjectMembers: init { … } blocks are not members — dispatching them
        // emitted their statements INLINE inside the literal (invalid JS). They collect into
        // the generated __ktoxInit__() below instead. Other declaration kinds dispatch as usual.
        // A deferred member still dispatches: its FIELD is the null above, and its accessors (a bodied
        // getter, a native-named one) are the property emitter's to define - it skips the field for
        // the members named here. Filtering them out dropped the accessors with the field.
        val fileTranspiler = (context as? JsFileTranspiler.JsTranspilerContext)?.fileTranspiler
        val outerDeferred = fileTranspiler?.deferredObjectInitializers ?: emptySet()
        fileTranspiler?.deferredObjectInitializers = outerDeferred + deferred
        element.body
            ?.declarations
            ?.filterNot {
                it is org.jetbrains.kotlin.psi.KtAnonymousInitializer ||
                    it in nestedSiblings
            }
            ?.forEach { context.transpileDefault(it) }
        fileTranspiler?.deferredObjectInitializers = outerDeferred
        // An object inherits nothing at runtime either: `object X : SomeInterface` carrying only
        // defaults emitted an EMPTY literal and every call on it was a TypeError (the lua face of
        // this is #155). Inside the literal, so the members land on the object itself — and so do
        // the get<Name>/set<Name> accessors its field-backed abstract properties owe, which this
        // emitter never carried at all.
        emitInterfaceDefaults(element, context, objectLiteralStyle = !context.objectMembersEmitClassStyle)
        // A data object prints its name (core's DATA_OBJECT_NAME), and any other object the JVM name it prints before its
        // identity hash (DEFAULT_TO_STRING): a JS object's own is "[object Object]".
        (
            element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DATA_OBJECT_NAME)
                ?: element.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_TO_STRING)
        )?.let { printed ->
            writer.line("toString() { return \"$printed\"; }" + if (context.objectMembersEmitClassStyle) "" else ",")
        }
        val initializers = element.body?.anonymousInitializers.orEmpty()
        val expr = context.expressionTranspiler as? JsExpressionTranspiler
        if (initializers.isNotEmpty() || deferred.isNotEmpty()) {
            writer.beginBlock("__ktoxInit__()")
            for (property in deferred) {
                writer.line("this.${property.name} = ${expr?.asExpression(property.initializer!!, context)};")
            }
            for (initializer in initializers) {
                val body = initializer.body
                if (body is KtBlockExpression && expr != null) {
                    expr.transpileBlock(body, context)
                }
            }
            writer.endBlock(",")
        }
        writer.dedent()
        // One closing paren per wrapper opened above: Object.assign for a base.
        writer.line("}" + ")".repeat(if (base != null) 1 else 0) + ";")
        if (initializers.isNotEmpty() || deferred.isNotEmpty()) {
            writer.line("$name.__ktoxInit__();")
        }
        // Its own list, not a static beside it: an object literal's constructor is the plain Object
        // every other literal shares, so a static there would answer for all of them (#176).
        emitInterfaceMembership(element, name, context)
        // Frozen AFTER init, not around the literal: everything __ktoxInit__ does is a write to the
        // object, and a frozen one refuses every one of them.
        if (!hasMutableState) {
            writer.line("Object.freeze($name);")
        }
        writer.line()
    }

    /**
     * Companion expansion, minus the companion's CLASSIFIERS: those are flat siblings of the
     * ENCLOSING class (core's [com.isycat.ktox.core.nestedClassifiers] claims them), and
     * dispatching one here would drop `class Helper {…}` between the outer class's braces — a
     * SyntaxError. Functions and properties expand into the enclosing scope as before.
     */
    override fun transpileObjectMembers(
        element: KtObjectDeclaration,
        context: TranspilerContext,
    ) {
        val hoisted = element.nestedClassifiers()
        element.body
            ?.declarations
            ?.filterNot { it in hoisted }
            ?.forEach { context.transpileDefault(it) }
    }

    /** Every member name the object declares — what one of its property initializers can reach. */
    private fun memberNames(element: KtObjectDeclaration): Set<String> =
        element.declarations.mapNotNull { (it as? KtNamedDeclaration)?.name }.toSet()

    /**
     * Whether [property]'s initializer reads another member of the same object.
     *
     * Conservative by design: a name that merely LOOKS like a member defers an initializer that did
     * not have to be deferred, which costs nothing — it is assigned a line later, before anything
     * can read it — while missing one emits a `this` that is not the object.
     */
    private fun readsOwnMember(
        property: KtProperty,
        members: Set<String>,
    ): Boolean {
        var found = false
        property.initializer?.accept(
            object : KtTreeVisitorVoid() {
                override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
                    val referenced = expression.getReferencedName()
                    if (referenced != property.name && referenced in members) found = true
                    super.visitSimpleNameExpression(expression)
                }
            },
        )
        return found
    }
}
