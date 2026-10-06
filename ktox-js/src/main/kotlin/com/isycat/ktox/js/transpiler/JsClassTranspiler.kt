package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.memberEmission

import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtArgumentReorderer
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.enumEntryArgument
import com.isycat.ktox.core.enumEntryValue
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.enumCompanionProperties
import com.isycat.ktox.core.fieldComparesStructurally
import com.isycat.ktox.core.nestedClassifiers
import com.isycat.ktox.core.replaceReferencesWithLiteral
import com.isycat.ktox.core.resolveNativeName
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry

/**
 * Transpiles Kotlin classes to ES6 JavaScript classes.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin class
 * construct in valid JavaScript.
 *
 * Kotlin → JavaScript class mapping:
 * - `class Foo(val x: Int)` → `class Foo { constructor(x) { this.x = x; } }`
 * - `open class` / `abstract class` → plain `class` (JS has no `abstract`)
 * - `interface` → not emitted (no runtime representation needed)
 * - `enum class` → frozen object literal or `Object.freeze`
 * - `data class` → `class` with `equals()`, `toString()`, `copy()` and `componentN()`, plus the free
 *   `__ktox_eq` structural comparer `==` lowers to
 *
 * The data-class line was a CLAIM, not a description: nothing here looked at `isData()` at all, so
 * `data class Row(val a: Int)` emitted a bare class with no `equals`, no `toString`, no `copy` and no
 * `componentN` — and every one of those is reachable from ordinary Kotlin. `row.copy(a = 2)` was
 * `row.copy is not a function`, and the destructuring lowering's `__ktox_d.component1()` threw the
 * same way one card into a shop refresh. ktox-lua synthesized all four all along; this is the
 * missing half of that parity (pocket2 KTOX-ISSUES #248).
 */
object JsClassTranspiler : KtClassTranspiler {
    /**
     * The member that has a class or object implementing Kotlin's iteration (core's KOTLIN_ITERATION) walked as JS
     * walks an iterable - by `for...of`, `Array.from` and the runtime's own walks - through the Kotlin iterator it
     * answers (an Iterable's or a Sequence's `iterator()`, or an Iterator itself).
     */
    fun iterationMember(kind: String): String =
        if (kind == "Iterator") {
            "[Symbol.iterator]() { return ktox_kotlinIterator(this); }"
        } else {
            "[Symbol.iterator]() { return ktox_kotlinIterator(this.iterator()); }"
        }

    /**
     * `new Base(<args>)` for [decl]'s super-constructor call, or null when it has none.
     *
     * Named and partial arguments land in the BASE's declared slots: source order is not the
     * base's parameter order, and joining by it bound the wrong values with nothing raised — the
     * JS face of the bug ktox-lua fixed in KTOX-ISSUES #14. Interior omitted defaults become
     * `undefined` (which triggers the base's ES6 default), trailing ones trim. Generic arguments
     * strip (`new Base<Int>(1)` is a SyntaxError), and a Kotlin stdlib exception base maps to the
     * platform `Error`, exactly as [transpileClassDeclaration] maps an `extends`.
     */
    fun superConstructorCall(
        decl: org.jetbrains.kotlin.psi.KtClassOrObject,
        context: TranspilerContext,
    ): String? {
        val entry = decl.superTypeListEntries.filterIsInstance<KtSuperTypeCallEntry>().firstOrNull() ?: return null
        val sourceBase =
            entry.typeReference
                ?.text
                ?.substringBefore("(")
                ?.substringBefore("<")
                ?.trim() ?: return null
        val base = if (sourceBase in KotlinMetadata.EXCEPTION_SUPERTYPES) "Error" else sourceBase
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return null
        val rawArgs = entry.valueArgumentList?.arguments.orEmpty()
        val superParamNames =
            (context.expressionTranspiler.resolveSourceSymbol(sourceBase) as? KtClass)
                ?.primaryConstructor
                ?.valueParameters
                ?.map { it.name }
                .orEmpty()
        val ordered =
            if (superParamNames.isNotEmpty() && rawArgs.isNotEmpty()) {
                KtArgumentReorderer.reorderValueArguments(rawArgs, superParamNames)
            } else {
                rawArgs.map { it.getArgumentExpression() }
            }
        val args =
            ordered
                .dropLastWhile { it == null }
                .joinToString(", ") { arg -> arg?.let { expr.asExpression(it, context) } ?: "undefined" }
        return "new $base($args)"
    }

    override fun transpileClassDeclaration(
        cls: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return

        // A `value class` has NO runtime representation: construction and `.value` reads
        // erase to identity and `is` discriminates by typeof (#132) — a boxed class here
        // would disagree with every call site.
        if (cls.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD)) {
            writer.line("// value class $name (erased to its underlying value)")
            writer.line()
            return
        }

        // The Kotlin base as WRITTEN, kept beside the mapped one: a class extending an exception loses which
        // exception it was once the base becomes `Error`, and that is what a `catch (e: RuntimeException)`
        // clause has to match against (the prototype stamp below).
        val sourceSuperClass =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")

        val superClass =
            sourceSuperClass
                // Kotlin stdlib exception bases have no JS runtime class — a custom
                // `class AppError(message: String) : Exception(message)` extends the
                // platform Error (whose constructor takes the message, so the emitted
                // super(message) call carries through).
                ?.let { if (it in KotlinMetadata.EXCEPTION_SUPERTYPES) "Error" else it }

        // A `val`/`var` constructor parameter named with a JS reserved word is a local of its own spelling in the
        // constructor (its super arguments, initializers and init blocks included), and its property keeps the name.
        val paramSlots =
            cls.primaryConstructorParameters
                .filter { it.hasValOrVar() && it.name in KotlinMetadata.JS_RESERVED_NAMES }
                .associate { it.name!! to it.name!! + "_" }
        expr.constructorParamSlots = paramSlots
        val superCtorArgList =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.valueArgumentList
                ?.arguments
                // Transpiled like any expression — raw Kotlin text leaked `!!`, suffixed
                // literals and Kotlin-only call syntax into the emitted super(...)
                // (KTOX-ISSUES #24). A `*spread` argument's elements are the arguments.
                ?.map { arg ->
                    arg.getArgumentExpression()?.let { (if (arg.getSpreadElement() != null) "..." else "") + expr.asExpression(it, context) }
                        ?: arg.text
                }
                .orEmpty()
        val superCtorArgs = superCtorArgList.joinToString(", ")

        // A nested classifier is a flat SIBLING — core's rule, which the reference side already
        // follows by flattening `Outer.Nested` to the bare name — and a JS class body is a BLOCK
        // with no declaration form, so it has to leave the braces. AFTER the class by default: a
        // nested class may `extends` the outer one, and an ES class binding is in its temporal
        // dead zone until its own declaration evaluates. EXCEPT a sibling a companion constant
        // constructs: that constant emits as a `static` field, which evaluates at class-definition
        // time, so the sibling must already be bound — and a sibling that needs BOTH directions
        // (extends the outer class AND is constructed by its static) is unsatisfiable, so it is
        // rejected rather than emitted broken in one of the two orders.
        val nestedSiblings = cls.nestedClassifiers()
        val preSiblings = nestedSiblings.filter { referencedByCompanionConstant(cls, it) }
        for (nested in preSiblings) {
            if (extendsName(nested, cls.name)) {
                throw KtoxUnsupportedException(
                    "class '${nested.name}' nested in '${cls.name}' (${cls.containingKtFile.name}) both " +
                        "extends its outer class and is constructed by a companion constant — the " +
                        "sibling would have to be emitted both before and after the class. Move the " +
                        "constant's initialization out of the companion, or break the extends link.",
                )
            }
            context.transpileDefault(nested)
        }

        val classHeader = if (superClass != null) "class $name extends $superClass" else "class $name"
        writer.beginBlock(classHeader)

        // Constructor
        val ctorParams = cls.primaryConstructorParameters
        val bodyDeclarations = cls.body?.declarations ?: emptyList()
        val initBlocks = bodyDeclarations.filterIsInstance<KtAnonymousInitializer>()
        val initializedProps =
            bodyDeclarations.filterIsInstance<KtProperty>().filter {
                // A property whose accessors carry @get:/@set:NativeName keeps its backing field: the annotation
                // names the accessor this class defines, it does not move the storage to a host (a host-provided
                // accessor is an abstract or interface property, which has no initializer to run). Skipping these
                // left `hp` undefined and `GetHp()` a missing method.
                it.initializer != null && it.replaceReferencesWithLiteral() == null
            }

        if (ctorParams.isNotEmpty() || superCtorArgs.isNotEmpty() || initBlocks.isNotEmpty() ||
            initializedProps.isNotEmpty()
        ) {
            val paramList =
                ctorParams.joinToString(", ") { param ->
                    val pName = param.name?.let { paramSlots[it] ?: it } ?: "_"
                    // Transpiled like any expression — raw Kotlin text leaked suffixed literals
                    // (`0.03f`) and Kotlin-only call syntax into JS (KTOX-ISSUES #24).
                    val default = param.defaultValue?.let { " = ${expr.asExpression(it, context)}" } ?: ""
                    // A vararg that is last gathers its arguments, as a function's does (one followed by other
                    // parameters arrives packed by core): listed by name, `VP(1, 2, 3)` kept the first and dropped
                    // the rest.
                    if (param.isVarArg && param === ctorParams.last()) "...$pName" else "$pName$default"
                }
            writer.beginBlock("constructor($paramList)")

            // Keyed on HAVING a superclass, not on the call having arguments: JS forbids touching
            // `this` in a derived constructor before `super()` runs, so a no-argument
            // `class Sub : Base()` threw at construction — every instance of it, unconditionally.
            if (superClass != null) {
                // An exception's second argument is Kotlin's `cause`: JS's Error takes the message alone (a later
                // engine reads a `{ cause }` options object, never the value itself), so the cause is set here.
                if (superClass == "Error" && superCtorArgList.size == 2) {
                    writer.line("super(${superCtorArgList[0]});")
                    writer.line("this.cause = ${superCtorArgList[1]};")
                } else {
                    writer.line("super($superCtorArgs);")
                }
            }

            transpileConstructorParamInits(cls, context)

            // Kotlin runs body property initializers and init blocks INTERLEAVED in declaration
            // order — walk the body once. Dropping the property initializers here left every
            // body-declared field `undefined` (pocket2 KTOX-ISSUES #46).
            for (decl in bodyDeclarations) {
                when (decl) {
                    is KtProperty -> {
                        if (decl !in initializedProps) continue
                        val pName = decl.declaredNativeName() ?: decl.name ?: continue
                        val init = decl.initializer ?: continue
                        writer.line("this.$pName = ${expr.asExpression(init, context)};")
                    }

                    is KtAnonymousInitializer -> {
                        val blockBody = decl.body as? KtBlockExpression ?: continue
                        expr.transpileBlock(blockBody, context)
                    }
                }
            }

            writer.endBlock()
        }
        expr.constructorParamSlots = emptyMap()

        // Body: properties and methods
        val body = cls.body
        if (body != null) {
            for (decl in body.declarations) {
                when (decl) {
                    is KtNamedFunction -> {
                        context.transpileDefault(decl)
                    }

                    is KtObjectDeclaration -> {
                        // A nested non-companion object is a flat sibling (hoisted below) —
                        // `const Registry = …` between two methods does not parse. What is left
                        // here is the COMPANION, whose members core expands into this class's own
                        // scope as statics (its classifiers are siblings too, and
                        // [JsObjectTranspiler.transpileObjectMembers] keeps them out of the walk).
                        if (decl !in nestedSiblings) context.transpileDefault(decl)
                    }

                    is KtProperty -> {
                        // Properties are initialised in the constructor; emit getter/setter only if
                        // an explicit getter or setter body is provided.
                        // Emitted as METHODS (`getXxx()` / `setXxx(v)`), never ES6 accessors: the
                        // deployment target is a bare V8 host, and core rewrites every use site to
                        // the call form — one emission shape across all targets.
                        val pName = decl.declaredNativeName() ?: decl.name ?: continue
                        val capName = pName.replaceFirstChar { it.uppercaseChar() }
                        // Member `by lazy` → cached getter METHOD over an instance backing
                        // field; this walk previously matched nothing for a lazy member, so
                        // the property emitted NOTHING at all (#133).
                        val lazyBody =
                            decl.delegate
                                ?.expression
                                ?.let { it as? KtCallExpression }
                                ?.takeIf { it.calleeExpression?.text == "lazy" }
                                ?.let { call ->
                                    call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                                        ?: call.valueArguments.firstOrNull()?.getArgumentExpression()
                                        as? org.jetbrains.kotlin.psi.KtLambdaExpression
                                }?.bodyExpression
                        if (lazyBody != null) {
                            writer.beginBlock("get$capName()")
                            // A separate DONE flag, not `=== undefined`: a lazy whose value IS
                            // undefined (or null, or false) is computed and cached in Kotlin, and
                            // re-running the body on every read is a different program — one whose
                            // side effects happen over and over.
                            writer.beginBlock("if (this.__${pName}_lazy_done !== true)")
                            val stmts = lazyBody.statements
                            val valueExpr =
                                if (stmts.size == 1) {
                                    expr.asExpression(stmts[0], context)
                                } else {
                                    expr.asExpression(lazyBody, context)
                                }
                            writer.line("this.__${pName}_lazy = $valueExpr;")
                            writer.line("this.__${pName}_lazy_done = true;")
                            writer.endBlock()
                            writer.line("return this.__${pName}_lazy;")
                            writer.endBlock()
                            continue
                        }
                        val getter = decl.getter
                        val setter = decl.setter
                        // An accessor annotated @get:/@set:NativeName is DEFINED under that name - it is what every
                        // use site calls (core resolves the reads and writes to it) and what hand-written target code
                        // calls: over the backing field when the accessor has no body of its own. An abstract
                        // property's accessor is the host's or an implementor's and is not defined here.
                        val getterName = decl.declaredNativeName("get") ?: "get$capName"
                        val setterName = decl.declaredNativeName("set") ?: "set$capName"
                        val hasBackingField =
                            getter?.bodyExpression == null &&
                                !decl.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.ABSTRACT_KEYWORD)
                        if (getter?.bodyExpression != null) {
                            writer.beginBlock("$getterName()")
                            val getterBody = getter.bodyExpression!!
                            if (getterBody is KtBlockExpression) {
                                expr.transpileBlock(getterBody, context)
                            } else {
                                writer.line("return ${expr.asExpression(getterBody, context)};")
                            }
                            writer.endBlock()
                        } else if (decl.declaredNativeName("get") != null && hasBackingField) {
                            writer.beginBlock("$getterName()")
                            writer.line("return this.$pName;")
                            writer.endBlock()
                        }
                        if (setter?.bodyExpression != null) {
                            val paramName = setter.parameter?.name ?: "value"
                            writer.beginBlock("$setterName($paramName)")
                            val setterBody = setter.bodyExpression!!
                            if (setterBody is KtBlockExpression) {
                                expr.transpileBlock(setterBody, context)
                            } else {
                                writer.line("${expr.asExpression(setterBody, context)};")
                            }
                            writer.endBlock()
                        } else if (decl.declaredNativeName("set") != null && hasBackingField && decl.isVar) {
                            writer.beginBlock("$setterName(value)")
                            writer.line("this.$pName = value;")
                            writer.endBlock()
                        }
                    }

                    is KtAnonymousInitializer -> {
                        Unit
                    } // already handled above
                }
            }
        }

        // Interfaces emit nothing in JS, so every default-bodied member an implementor does not
        // provide has to be materialized here. BEFORE the data-class members: two same-named
        // members in one class body resolve to the LAST one, and Kotlin's generated toString/equals
        // beat an interface default, never the other way round.
        emitInterfaceDefaults(cls, context, objectLiteralStyle = false)

        // A class no toString in its hierarchy overrides prints as the JVM names it, without the identity hash (core's
        // defaultToStringName): a JS object's own answer is "[object Object]".
        cls.getUserData(com.isycat.ktox.core.KtoxLoweringPass.DEFAULT_TO_STRING)?.let { writer.line("toString() { return \"$it\"; }") }
        cls.getUserData(com.isycat.ktox.core.KtoxLoweringPass.KOTLIN_ITERATION)?.let { writer.line(iterationMember(it)) }

        // Data class: the members Kotlin SYNTHESIZES. ktox-lua is the reference for what they are.
        if (cls.isData()) {
            emitDataClassMembers(cls, name, ctorParams, context)
        }

        writer.endBlock()

        // A class extending a Kotlin exception carries that base's CHAIN on its prototype, so a clause naming a
        // stdlib type takes it: `class DomainError : RuntimeException(m)` is caught by `catch (e: RuntimeException)`
        // and by `catch (e: Exception)`, and NOT by `catch (e: IllegalStateException)`. Its own name still matches
        // through `instanceof`, which is how it already worked. Outside the class body for the same reason the
        // structural comparer is: a JS class body holds members, not assignments.
        sourceSuperClass
            ?.let { KotlinMetadata.EXCEPTION_SUPERTYPES[it]?.let { chain -> it to chain } }
            ?.let { (base, chain) ->
                val supers = (listOf(base) + chain).joinToString(", ") { "$it: true" }
                writer.line("$name.prototype.__supertypes = { $supers };")
            }

        // The free structural comparer `==` lowers to — for a data class AND for any class that
        // overrides equals, because Kotlin treats them alike. Emitted OUTSIDE the class body: it is
        // a function ON the class, not a method, for the reason its own notes give.
        if (context.expressionTranspiler.resolution()?.declaresStructuralEquality(cls) == true) {
            emitStructuralComparer(name, writer)
        }
        emitInterfaceMembership(cls, name, context)
        writer.line()
        for (nested in nestedSiblings) {
            if (nested !in preSiblings) context.transpileDefault(nested)
        }
    }

    /**
     * Whether a companion `val`/`var` initializer of [cls] references [sibling] by name — the
     * static-field evaluation that forces the sibling BEFORE the class (see the placement note in
     * [transpileClassDeclaration]).
     */
    private fun referencedByCompanionConstant(
        cls: KtClass,
        sibling: org.jetbrains.kotlin.psi.KtClassOrObject,
    ): Boolean {
        val siblingName = sibling.name ?: return false
        return cls.body
            ?.declarations
            ?.filterIsInstance<KtObjectDeclaration>()
            ?.filter { it.isCompanion() }
            ?.flatMap { it.declarations.filterIsInstance<KtProperty>() }
            ?.mapNotNull { it.initializer }
            ?.any { init ->
                (init as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)?.getReferencedName() == siblingName ||
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .findChildrenOfType(init, org.jetbrains.kotlin.psi.KtNameReferenceExpression::class.java)
                        .any { it.getReferencedName() == siblingName }
            } == true
    }

    /** Whether [decl]'s supertype list names [outerName]. */
    private fun extendsName(
        decl: org.jetbrains.kotlin.psi.KtClassOrObject,
        outerName: String?,
    ): Boolean =
        outerName != null &&
            decl.superTypeListEntries.any {
                it.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim() == outerName
            }

    /**
     * Emits `equals`, `toString`, `copy` and `componentN` for a data class — everything Kotlin
     * synthesizes and nothing the class declares for itself.
     *
     * A ctor param carrying `@NativeName` is STORED under its native key, so every synthesized member
     * must READ that key too; reading the SOURCE name yields `undefined`, which would make `copy()`
     * drop the field, `componentN()` answer undefined and `equals()` compare undefined to undefined so
     * the field could never differ. Parameters keep their source names — only the `this.` access is
     * renamed. (The same rule, and the same comment, as ktox-lua: one behaviour, two renderings.)
     */
    private fun emitDataClassMembers(
        cls: KtClass,
        name: String,
        ctorParams: List<KtParameter>,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val definedMethods =
            cls.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.mapNotNull { it.name }
                ?.toSet()
                ?: emptySet()
        val fields = ctorParams.map { p -> resolveNativeName(p, p.name ?: "") ?: p.name ?: "_" }

        if (KotlinInfix.EQUALS !in definedMethods) {
            writer.beginBlock("equals(other)")
            // Kotlin's generated equals answers false for a value of another class - which a comparison reaching it
            // through an interface or Any hands it. A value from the wire is a plain object, and is compared by its fields.
            writer.line("if (other == null || (other.constructor != null && other.constructor !== Object && !(other instanceof $name))) return false;")
            if (fields.isEmpty()) {
                writer.line("return true;")
            } else {
                // Kotlin's generated equals compares each field with `==`, i.e. with the FIELD's own
                // equality: a field holding another record, a list or a map is structural there too.
                // Only the non-nullable scalars are safe to hand to `===` directly — core's
                // [fieldComparesStructurally] draws that line for both backends at once, which is why
                // a `List<Int>` field arriving from the wire as `{1: 0}` still compares by content.
                val checks =
                    fields
                        .mapIndexed { index, field ->
                            if (ctorParams[index].fieldComparesStructurally()) {
                                "$name.__ktox_deep(this.$field, other.$field)"
                            } else {
                                "this.$field === other.$field"
                            }
                        }.joinToString(" && ")
                writer.line("return $checks;")
            }
            writer.endBlock()
        }

        if (KotlinInfix.TO_STRING !in definedMethods) {
            writer.beginBlock("toString()")
            if (fields.isEmpty()) {
                writer.line("return \"$name()\";")
            } else {
                // Each field prints as Kotlin prints it: a list field interpolated raw printed "a,b" (an empty one
                // nothing) where Kotlin prints "[a, b]".
                val parts = fields.joinToString(", ") { "$it=\${ktox_toString(this.$it)}" }
                writer.line("return `$name($parts)`;")
            }
            writer.endBlock()
        }

        if (KotlinInfix.COPY !in definedMethods) {
            // ES6 parameter defaults, evaluated in the method's own scope — so `this` IS the receiver.
            // An omitted slot reaches the call as `undefined` (interior slots are padded with it,
            // trailing ones are dropped), which is exactly what triggers a default; an explicit `null`
            // for a nullable field is NOT undefined and rightly survives.
            val params = ctorParams.mapIndexed { i, p -> "${p.name ?: "_"} = this.${fields[i]}" }
            writer.beginBlock("copy(${params.joinToString(", ")})")
            writer.line("return new $name(${ctorParams.joinToString(", ") { it.name ?: "_" }});")
            writer.endBlock()
        }

        // hashCode(): Kotlin's generated one - the first property's hash, then 31 * result + each next one's.
        if (KotlinInfix.HASH_CODE !in definedMethods) {
            writer.beginBlock("hashCode()")
            if (fields.isEmpty()) {
                writer.line("return 0;")
            } else {
                writer.line("let h = ktox_hashCode(this.${fields[0]});")
                for (field in fields.drop(1)) writer.line("h = (Math.imul(h, 31) + ktox_hashCode(this.$field)) | 0;")
                writer.line("return h;")
            }
            writer.endBlock()
        }

        ctorParams.forEachIndexed { index, _ ->
            val compName = "component${index + 1}"
            if (compName in definedMethods) return@forEachIndexed
            writer.beginBlock("$compName()")
            writer.line("return this.${fields[index]};")
            writer.endBlock()
        }
    }

    /**
     * Emits `<name>.__ktox_eq(a, b)` — the FREE structural comparer Kotlin's `==` lowers to for this
     * class.
     *
     * A function ON the class rather than a method, and keyed on the STATIC type at the call site,
     * because the values that matter never went through the constructor: pocket2's wire snapshots
     * arrive as plain objects with no prototype of their own, so `a === b` is reference identity and
     * `a.equals(b)` is `equals is not a function`. Nothing here touches the prototype of the value
     * except to PREFER an `equals` when one is reachable.
     *
     * Emitted rather than shipped in a runtime lib on purpose — this backend has no runtime resource
     * of its own, and a `ktox_*` global is a ReferenceError outside panorama (the same reason
     * `jsComparator` is self-contained). ktox-lua emits the identical semantics as `pairs` walks.
     *
     * The order of the legs is the semantics:
     *  - identity first, which settles two equal scalars, the same object twice and `undefined`;
     *  - one side null answers the loose way #51 established, so a wire record's MISSING field
     *    (`undefined`) equals a constructed instance's `null`;
     *  - a non-object pair answers the question `Double.equals` answers rather than the one the `==`
     *    operator answers: NaN equals NaN here, because only a FIELD read reaches this;
     *  - a reachable `equals` WINS, so a hand-written override decides for any constructed value;
     *  - failing that, THIS CLASS's own `equals` decides, called unbound. That is the leg the wire
     *    values need: they carry no methods, so the reachable-`equals` leg above cannot fire, and
     *    without this one the declared equality of the very type the call site named was skipped in
     *    favour of a generic key walk — a walk that answers on keys the class never declared and is
     *    gated on the value's prototype, which an engine-built object does not control;
     *  - Map and Set are compared as the collections they are — `Object.keys` on a Map is EMPTY, so
     *    the generic walk below would call any two Maps equal, a silent wrong answer;
     *  - only ARRAYS and PLAIN objects are walked. An instance of a class with no reachable `equals`
     *    has identity semantics in Kotlin (already answered), and this is what stops an engine handle
     *    from being deep-compared field by field and declared equal to a different handle.
     */
    private fun emitStructuralComparer(
        name: String,
        writer: JsWriter,
    ) {
        // The TYPED entry: the call site named this class, so this class's own equality is the answer
        // even when the value carries no method to reach it.
        writer.beginBlock("$name.__ktox_eq = function (a, b)")
        writer.line("if (a === b) return true;")
        writer.line("if (a == null || b == null) return a == null && b == null;")
        writer.line("if (typeof a !== \"object\" || typeof b !== \"object\") return a !== a && b !== b;")
        writer.line("if (typeof a.equals === \"function\") return a.equals(b) === true;")
        writer.line(
            "if ($name.prototype && typeof $name.prototype.equals === \"function\")" +
                " return $name.prototype.equals.call(a, b) === true;",
        )
        writer.line("return $name.__ktox_deep(a, b);")
        writer.endBlock()
        // The UNTYPED walk, for values whose type nothing named: a FIELD, and this function's own
        // recursion. It must not reach for this class's equality — a list field is not an instance of
        // it, and comparing one through it reads fields that are undefined on both sides and calls
        // every list equal.
        writer.beginBlock("$name.__ktox_deep = function (a, b)")
        writer.line("if (a === b) return true;")
        writer.line("if (a == null || b == null) return a == null && b == null;")
        writer.line("if (typeof a !== \"object\" || typeof b !== \"object\") return a !== a && b !== b;")
        writer.line("if (typeof a.equals === \"function\") return a.equals(b) === true;")
        writer.beginBlock("if (a instanceof Map || b instanceof Map)")
        writer.line("if (!(a instanceof Map) || !(b instanceof Map) || a.size !== b.size) return false;")
        writer.beginBlock("for (const [k, v] of a)")
        writer.line("if (!b.has(k) || !$name.__ktox_deep(v, b.get(k))) return false;")
        writer.endBlock()
        writer.line("return true;")
        writer.endBlock()
        writer.beginBlock("if (a instanceof Set || b instanceof Set)")
        writer.line("if (!(a instanceof Set) || !(b instanceof Set) || a.size !== b.size) return false;")
        writer.line("for (const v of a) if (!b.has(v)) return false;")
        writer.line("return true;")
        writer.endBlock()
        writer.line("const pa = Object.getPrototypeOf(a);")
        writer.line("if (!Array.isArray(a) && pa !== Object.prototype && pa !== null) return false;")
        writer.line("for (const k of Object.keys(a)) if (!$name.__ktox_deep(a[k], b[k])) return false;")
        // A key MISSING on one side is that field being null — the #51 rule one level in. It is also
        // what keeps the two backends answering the same: a lua table cannot represent the difference
        // at all, since a nil field is simply not a key. A key count comparison instead of this called
        // a wire record without the field UNEQUAL to a constructed one whose field is null.
        // hasOwnProperty, not `in`: `in` walks the PROTOTYPE CHAIN, so a wire record carrying a key
        // named after anything on Object.prototype — "constructor", "toString" — read as present on a
        // side that does not have it, and that field's difference was skipped.
        writer.line(
            "for (const k of Object.keys(b))" +
                " if (!Object.prototype.hasOwnProperty.call(a, k) && b[k] != null) return false;",
        )
        writer.line("return true;")
        writer.endBlock(";")
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        // JS has no runtime interface concept — emit a comment.
        val writer = context.writer as? JsWriter ?: return
        // An Any member's default (toString / equals / hashCode) never materializes anywhere, as before.
        val defaults =
            iface.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>()
                .filter { it.bodyExpression != null && it.name !in INTERFACE_ANY_MEMBERS }
        // A property's getter BODY is a default too (`val shade get() = color + "-light"`).
        val propertyDefaults =
            iface.body?.declarations.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtProperty>()
                .filter { it.getter?.bodyExpression != null }
        val companions = iface.companionObjects
        if (defaults.isEmpty() && propertyDefaults.isEmpty() && companions.isEmpty()) {
            writer.line("// interface $name (not emitted; JS has no interface runtime representation)")
            writer.line()
            return
        }
        // A holder for the interface's DEFAULT bodies, which `super<Greeter>.greet()` in an implementor reaches by
        // name (`Greeter.prototype.greet.call(this)`); implementors that do not override take their copies as before.
        val bodyExpr = (context.expressionTranspiler as? JsExpressionTranspiler)?.withOwner(iface) ?: return
        val bodyContext = context.makeInner(writer, bodyExpr)
        writer.beginBlock("class $name")
        for (fn in defaults) {
            val params = JsFunctionTranspiler.buildParamList(fn, bodyExpr, bodyContext, isExtension = false)
            // Under its emitted face: an overloaded default is `f_Int`, as its implementors carry it.
            writer.beginBlock("${fn.memberEmission()?.name ?: fn.declaredNativeName() ?: fn.name}($params)")
            when (val body = fn.bodyExpression) {
                is org.jetbrains.kotlin.psi.KtBlockExpression -> bodyExpr.transpileBlock(body, bodyContext)
                else -> writer.line("return ${bodyExpr.asExpression(body!!, bodyContext)};")
            }
            writer.endBlock()
        }
        for (prop in propertyDefaults) {
            val capName = (prop.name ?: continue).replaceFirstChar { it.uppercaseChar() }
            writer.beginBlock("${prop.declaredNativeName("get") ?: "get$capName"}()")
            when (val body = prop.getter!!.bodyExpression) {
                is org.jetbrains.kotlin.psi.KtBlockExpression -> bodyExpr.transpileBlock(body, bodyContext)
                else -> writer.line("return ${bodyExpr.asExpression(body!!, bodyContext)};")
            }
            writer.endBlock()
        }
        // The companion's members are the holder's statics, as a class's companion's are its class's.
        for (companion in companions) context.transpileDefault(companion)
        writer.endBlock()
        writer.line()
    }

    /** The holder [transpileInterfaceDeclaration] wrote carries the companion's members. */
    override fun transpileInterfaceCompanion(
        iface: KtClass,
        companion: KtObjectDeclaration,
        context: TranspilerContext,
    ) = Unit

    /** The Any members an interface may (invalidly) default: never emitted as a default anywhere. */
    private val INTERFACE_ANY_MEMBERS: Set<String> = setOf("toString", "equals", "hashCode")

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return

        val entries = enum.body?.enumEntries ?: emptyList()

        // Same placement rule as an object: the companion constants assigned below run at load
        // and may construct one. nestedClassifiers() drops the ENTRIES, which are KtClass nodes
        // in PSI and belong to this emitter.
        for (nested in enum.nestedClassifiers()) context.transpileDefault(nested)

        // Built, THEN frozen — not `Object.freeze({…})` as one expression. A companion constant
        // routinely reads the enum it belongs to (`val MAX = values().size`), and inside the
        // literal that read is in `name`'s temporal dead zone; after the const binds it is an
        // ordinary read, and the freeze still lands before anything else can see the object.
        writer.line("const $name = {")
        for (entry in entries) {
            val entryName = entry.name ?: continue
            // Entry value parity with the lua target: the FIRST constructor argument (a
            // string-backed enum's wire value), else @NativeName, else the entry name.
            // JS previously always emitted the entry NAME — a string-valued enum crossing
            // the server/client wire compared unequal between the two VMs.
            val nativeName = entry.declaredNativeName() ?: entryName
            val firstArgExpression = enum.enumEntryValue(entry)
            val value =
                if (firstArgExpression != null) {
                    context.expression(firstArgExpression)
                } else {
                    "\"$nativeName\""
                }
            writer.line("    $entryName: $value,")
        }
        // `values()`: the entries in declaration order — `Enum.values()` call sites emit
        // verbatim, so the function must exist on the enum object (#130: BuffStat.values()
        // was a nil call in the lua VM; JS had the same latent hole). The self-reference is
        // resolved at CALL time, after the const binds.
        val entryNames = entries.mapNotNull { it.name }
        if (entryNames.isNotEmpty()) {
            writer.line("    values: function() { return [${entryNames.joinToString(", ") { "$name.$it" }}]; },")
            // `valueOf(name)`: the entry of that Kotlin name, or Kotlin's IllegalArgumentException. It was never
            // defined - `Color.valueOf is not a function` at the first use.
            val noSuch = ktoxExceptionValue("IllegalArgumentException", "\"No enum constant $name.\" + name")
            writer.line(
                "    valueOf: function(name) { for (const e of $name.values()) { if ($name.__ktox_name[e] === name) return e; } throw $noSuch; },",
            )
        }
        // Companion FUNCTIONS join the literal: JsFunctionTranspiler emits enum-companion
        // functions object-literal style (#131). Companion CONSTANTS deliberately do not —
        // JsPropertyTranspiler skips them here and they are assigned below, where they can read
        // the enum (#195).
        val companion =
            enum.body
                ?.declarations
                ?.filterIsInstance<org.jetbrains.kotlin.psi.KtObjectDeclaration>()
                ?.firstOrNull { it.isCompanion() }
        if (companion != null) {
            writer.indent()
            context.transpileDefault(companion)
            writer.dedent()
        }
        writer.line("};")
        // Sidecars, ported from the lua emitter (#131 there, #225 here): an entry's runtime value
        // is its wire STRING, so `.ordinal`, `.name` and every ctor-property read would be a raw
        // member access on a primitive — silently undefined. The values live in value-keyed maps
        // beside the enum, and JsExpressionTranspiler routes the reads through them.
        if (entryNames.isNotEmpty()) {
            writer.line(
                "$name.__ktox_ordinal = { ${entryNames.mapIndexed { i, n -> "[$name.$n]: $i" }.joinToString(", ")} };",
            )
            // `.name` is the KOTLIN entry name ("DIAMOND"), which is not the wire value and not
            // derivable from it — the lua face of this gap left every `.name` read nil there too.
            writer.line(
                "$name.__ktox_name = { ${entryNames.joinToString(", ") { "[$name.$it]: \"$it\"" }} };",
            )
        }
        // An enum whose entries are CONSTRUCTED (core's ENUM_CONSTRUCTION) stores every property in a table its
        // constructors' functions fill, run for each entry below; the others' tables are written out.
        val construction = enum.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_CONSTRUCTION)
        construction?.stored?.forEach { writer.line("$name.__ktox_prop_$it = {};") }
        enum.primaryConstructor?.valueParameters?.takeIf { construction == null }?.forEachIndexed { pIdx, param ->
            if (!param.hasValOrVar()) return@forEachIndexed
            val pName = param.name ?: return@forEachIndexed
            val pairs =
                entries.mapNotNull { entry ->
                    val entryName = entry.name ?: return@mapNotNull null
                    // Core owns which expression an entry gets for this parameter — its own argument
                    // or the parameter's default (#249).
                    val arg = enumEntryArgument(entry, param, pIdx) ?: return@mapNotNull null
                    // A ctor arg that REFERENCES another enum's entry is constant-folded to that
                    // entry's runtime value. Panorama has no module system — load order is the
                    // XML's include order — so `Terrain.__ktox_prop_camouflageType = { …:
                    // Type.ELECTRIC }` was a ReferenceError whenever Type's file loads later.
                    // An enum entry is a compile-time constant, so the value can be inlined.
                    "[$name.$entryName]: ${foldEnumEntryReference(arg, context) ?: context.expression(arg)}"
                }
            if (pairs.isNotEmpty()) {
                writer.line("$name.__ktox_prop_$pName = { ${pairs.joinToString(", ")} };")
            }
        }
        // Each entry's construction, in the order they are declared: the function its constructor is, given the entry
        // and what the entry gives the constructor (the entry itself where that IS its value, which was evaluated once).
        construction?.entries?.forEach { entry ->
            val declared = entries.firstOrNull { it.name == entry.entry }
            val value = declared?.let { enum.enumEntryValue(it) }
            val arguments =
                entry.arguments
                    .map { argument ->
                        when {
                            argument == null -> "undefined"
                            argument === value -> "$name.${entry.entry}"
                            else -> context.expression(argument)
                        }
                    }.dropLastWhile { it == "undefined" }
            val function = JsFileTranspiler.declaredExtensionFunctionName(entry.initializer)
            writer.line("$function(${(listOf("$name.${entry.entry}") + arguments).joinToString(", ")});")
        }
        // What answers, for each entry, the members a SUPERTYPE reaches (core's ENUM_ENTRY_MEMBERS): an entry is a bare
        // value, so a call through the interface finds the enum's own function here. Each is named where it is called.
        val entryMembers = enum.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ENUM_ENTRY_MEMBERS).orEmpty()
        if (entryMembers.isNotEmpty() && entryNames.isNotEmpty()) {
            val answers =
                entryMembers.flatMap { member ->
                    val answer =
                        member.constructorProperty?.let {
                            if (member.writes) "(self, value) => { $name.__ktox_prop_$it[self] = value; }" else "(self) => $name.__ktox_prop_$it[self]"
                        }
                            ?: (
                                member.getter
                                    ?: member.inherited?.let { inheritedDefaultName(it) }
                                    ?: member.function?.let { JsFileTranspiler.declaredExtensionFunctionName(it) }
                            )?.let { "(...args) => $it(...args)" }
                            ?: return@flatMap emptyList()
                    member.names.map { "\"$it\": $answer" }
                }
            writer.line("$name.__ktox_self = ktox_enum_selves($name.values(), { ${answers.joinToString(", ")} });")
        }
        enum.enumCompanionProperties().forEach { prop ->
            val pName = prop.declaredNativeName() ?: prop.name ?: return@forEach
            writer.line("$name.$pName = ${context.expression(prop.initializer!!)};")
        }
        // Frozen, unless its companion holds a `var`: that one is written where the program assigns it.
        if (enum.enumCompanionProperties().none { it.isVar }) writer.line("Object.freeze($name);")
        // A default the enum takes is the interface's own, run for the entry.
        for (default in entryMembers.mapNotNull { it.inherited }) {
            writer.line(
                "function ${inheritedDefaultName(default)}(self, ...args) { " +
                    "return ${default.interfaceName}.prototype.${default.member}.call(self, ...args); }",
            )
        }
        writer.line()
    }

    /** The function an enum answers a default it takes with: named as the enum's own members are, a getter as its getters. */
    private fun inheritedDefaultName(default: com.isycat.ktox.core.EnumInheritedDefault): String =
        if (default.isGetter) {
            default.freeName
        } else {
            JsFileTranspiler.scopedExtensionFunctionName(default.enumName, default.kotlinName) + default.suffix
        }

    /**
     * The literal runtime value of an `Enum.ENTRY` reference, or null when [arg] is not one.
     *
     * The entry's value follows the same rule as enum emission itself: the FIRST constructor
     * argument when it is a plain constant, else the entry name. A first argument that is itself
     * an expression stops the fold (rare, and no worse than before — the reference emits as
     * written).
     */
    private fun foldEnumEntryReference(
        arg: org.jetbrains.kotlin.psi.KtExpression,
        context: TranspilerContext,
    ): String? {
        val dot = arg as? org.jetbrains.kotlin.psi.KtDotQualifiedExpression ?: return null
        val className =
            (dot.receiverExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)
                ?.getReferencedName() ?: return null
        val entryName =
            (dot.selectorExpression as? org.jetbrains.kotlin.psi.KtNameReferenceExpression)
                ?.getReferencedName() ?: return null
        val cls =
            context.expressionTranspiler.resolveSourceSymbol(className)
                as? org.jetbrains.kotlin.psi.KtClass ?: return null
        if (!cls.isEnum()) return null
        val entry = cls.body?.enumEntries?.firstOrNull { it.name == entryName } ?: return null
        val firstArg = cls.enumEntryValue(entry)
        return when (firstArg) {
            null -> "\"${entry.declaredNativeName() ?: entryName}\""
            is org.jetbrains.kotlin.psi.KtConstantExpression -> context.expression(firstArg)
            is org.jetbrains.kotlin.psi.KtStringTemplateExpression ->
                if (firstArg.hasInterpolation()) null else context.expression(firstArg)
            else -> null
        }
    }

    override fun transpileConstructorCall(
        call: org.jetbrains.kotlin.psi.KtCallExpression,
        context: TranspilerContext,
    ): String {
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return call.text
        return expr.transpileConstructorCall(call, context)
    }

    override fun transpileConstructorParamInit(
        param: KtParameter,
        access: PropertyAccessInfo,
        paramName: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return
        val local = (context.expressionTranspiler as? JsExpressionTranspiler)?.constructorParamSlots?.get(paramName) ?: paramName
        if (access.isFunctionCall) {
            writer.line("this.${access.name}($local);")
        } else {
            writer.line("this.${access.name} = $local;")
        }
    }
}
