package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtClassTranspiler
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.enumCompanionProperties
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
 * - `data class` → `class` with `toString()` and `equals()` methods
 */
object JsClassTranspiler : KtClassTranspiler {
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

        val superClass =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")
                // Kotlin stdlib exception bases have no JS runtime class — a custom
                // `class AppError(message: String) : Exception(message)` extends the
                // platform Error (whose constructor takes the message, so the emitted
                // super(message) call carries through).
                ?.let { if (it in KotlinMetadata.EXCEPTION_SUPERTYPES) "Error" else it }

        val superCtorArgs =
            cls.superTypeListEntries
                .filterIsInstance<KtSuperTypeCallEntry>()
                .firstOrNull()
                ?.valueArgumentList
                ?.arguments
                // Transpiled like any expression — raw Kotlin text leaked `!!`, suffixed
                // literals and Kotlin-only call syntax into the emitted super(...)
                // (KTOX-ISSUES #24).
                ?.joinToString(", ") { arg ->
                    arg.getArgumentExpression()?.let { expr.asExpression(it, context) } ?: arg.text
                }
                ?: ""

        val classHeader = if (superClass != null) "class $name extends $superClass" else "class $name"
        writer.beginBlock(classHeader)

        // Constructor
        val ctorParams = cls.primaryConstructorParameters
        val bodyDeclarations = cls.body?.declarations ?: emptyList()
        val initBlocks = bodyDeclarations.filterIsInstance<KtAnonymousInitializer>()
        val initializedProps =
            bodyDeclarations.filterIsInstance<KtProperty>().filter {
                // Accessor-BOUND properties (@get:/@set:NativeName → native accessors, no backing
                // field) cannot honor a field initializer; only plain properties initialize here.
                it.initializer != null &&
                    it.replaceReferencesWithLiteral() == null &&
                    it.declaredNativeName("get") == null &&
                    it.declaredNativeName("set") == null
            }

        if (ctorParams.isNotEmpty() || superCtorArgs.isNotEmpty() || initBlocks.isNotEmpty() ||
            initializedProps.isNotEmpty()
        ) {
            val paramList =
                ctorParams.joinToString(", ") { param ->
                    val pName = param.name ?: "_"
                    // Transpiled like any expression — raw Kotlin text leaked suffixed literals
                    // (`0.03f`) and Kotlin-only call syntax into JS (KTOX-ISSUES #24).
                    val default = param.defaultValue?.let { " = ${expr.asExpression(it, context)}" } ?: ""
                    "$pName$default"
                }
            writer.beginBlock("constructor($paramList)")

            if (superCtorArgs.isNotEmpty()) {
                writer.line("super($superCtorArgs);")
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

        // Body: properties and methods
        val body = cls.body
        if (body != null) {
            for (decl in body.declarations) {
                when (decl) {
                    is KtNamedFunction -> {
                        context.transpileDefault(decl)
                    }

                    is KtObjectDeclaration -> {
                        context.transpileDefault(decl)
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
                            writer.beginBlock("if (this.__${pName}_lazy === undefined)")
                            val stmts = lazyBody.statements
                            val valueExpr =
                                if (stmts.size == 1) {
                                    expr.asExpression(stmts[0], context)
                                } else {
                                    expr.asExpression(lazyBody, context)
                                }
                            writer.line("this.__${pName}_lazy = $valueExpr;")
                            writer.endBlock()
                            writer.line("return this.__${pName}_lazy;")
                            writer.endBlock()
                            continue
                        }
                        val getter = decl.getter
                        val setter = decl.setter
                        if (getter?.bodyExpression != null) {
                            writer.beginBlock("get$capName()")
                            val getterBody = getter.bodyExpression!!
                            if (getterBody is KtBlockExpression) {
                                expr.transpileBlock(getterBody, context)
                            } else {
                                writer.line("return ${expr.asExpression(getterBody, context)};")
                            }
                            writer.endBlock()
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
                            writer.endBlock()
                        }
                    }

                    is KtAnonymousInitializer -> {
                        Unit
                    } // already handled above
                }
            }
        }

        writer.endBlock()
        writer.line()
    }

    override fun transpileInterfaceDeclaration(
        iface: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        // JS has no runtime interface concept — emit a comment.
        val writer = context.writer as? JsWriter ?: return
        writer.line("// interface $name (not emitted; JS has no interface runtime representation)")
        writer.line()
    }

    override fun transpileEnumClassDeclaration(
        enum: KtClass,
        name: String,
        context: TranspilerContext,
    ) {
        val writer = context.writer as? JsWriter ?: return

        val entries = enum.body?.enumEntries ?: emptyList()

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
            val firstArgExpression =
                org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                    .getChildOfType(entry, org.jetbrains.kotlin.psi.KtInitializerList::class.java)
                    ?.children
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                    ?.firstOrNull()
                    ?.valueArgumentList
                    ?.arguments
                    ?.firstOrNull()
                    ?.getArgumentExpression()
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
        enum.primaryConstructor?.valueParameters?.forEachIndexed { pIdx, param ->
            if (!param.hasValOrVar()) return@forEachIndexed
            val pName = param.name ?: return@forEachIndexed
            val pairs =
                entries.mapNotNull { entry ->
                    val entryName = entry.name ?: return@mapNotNull null
                    val arg =
                        org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                            .getChildOfType(entry, org.jetbrains.kotlin.psi.KtInitializerList::class.java)
                            ?.children
                            ?.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                            ?.firstOrNull()
                            ?.valueArgumentList
                            ?.arguments
                            ?.getOrNull(pIdx)
                            ?.getArgumentExpression() ?: return@mapNotNull null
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
        enum.enumCompanionProperties().forEach { prop ->
            val pName = prop.declaredNativeName() ?: prop.name ?: return@forEach
            writer.line("$name.$pName = ${context.expression(prop.initializer!!)};")
        }
        writer.line("Object.freeze($name);")
        writer.line()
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
        val firstArg =
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .getChildOfType(entry, org.jetbrains.kotlin.psi.KtInitializerList::class.java)
                ?.children
                ?.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                ?.firstOrNull()
                ?.valueArgumentList
                ?.arguments
                ?.firstOrNull()
                ?.getArgumentExpression()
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
        if (access.isFunctionCall) {
            writer.line("this.${access.name}($paramName);")
        } else {
            writer.line("this.${access.name} = $paramName;")
        }
    }
}
