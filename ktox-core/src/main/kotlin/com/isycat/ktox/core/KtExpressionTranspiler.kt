package com.isycat.ktox.core

import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtSuperExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

/** Integer type names (Kotlin + JVM-primitive forms) for [KtExpressionTranspiler.producesInteger]. */
private val INTEGER_TYPE_NAMES = setOf("Int", "Long", "Short", "Byte", "int", "long", "short", "byte")

/** Arithmetic operators that preserve integer-ness (Int op Int → Int), for `producesInteger`. */
/** Int's and Long's named bit infixes: on an integer receiver, each answers an integer. */
private val INTEGER_BIT_INFIXES: Set<String> = setOf("shl", "shr", "ushr", "and", "or", "xor")

private val INTEGER_ARITHMETIC_OPS =
    setOf(KtTokens.PLUS, KtTokens.MINUS, KtTokens.MUL, KtTokens.DIV, KtTokens.PERC)

/** Standard-library conversion calls whose result is an integer type, regardless of receiver. */
private val INTEGER_CONVERSION_CALLS = setOf("toInt", "toLong", "toShort", "toByte")

/**
 * Strong type for the `inline` boolean parameter used in [KtExpressionTranspiler.transpileIf],
 * [KtExpressionTranspiler.transpileWhen], and related dispatch logic.
 *
 * - `Inline(true)` — the expression is being rendered **as a statement** (written directly to
 *   the output writer; result may be `null`).
 * - `Inline(false)` — the expression is being rendered **as an expression** (must return a
 *   non-null string for use in a surrounding expression).
 */
@JvmInline
value class Inline(
    val value: Boolean,
) {
    companion object {
        /** The expression is being transpiled as a statement written to the output writer. */
        val AS_STATEMENT = Inline(true)

        /** The expression is being transpiled as a value-producing expression. */
        val AS_EXPRESSION = Inline(false)
    }
}

/**
 * Strong type for the `asImplicitReturn` boolean concept used when the last statement of a
 * lambda or block body should be treated as the implicit return value.
 *
 * - `AsImplicitReturn(true)` — the expression is the last statement of a block and its
 *   value should be emitted as an implicit return.
 * - `AsImplicitReturn(false)` — the expression is a normal statement with no implicit return
 *   semantics.
 */
@JvmInline
value class AsImplicitReturn(
    val value: Boolean,
) {
    companion object {
        /** This expression should produce the implicit return value of its enclosing block. */
        val YES = AsImplicitReturn(true)

        /** This is a normal statement; no implicit return. */
        val NO = AsImplicitReturn(false)
    }
}

/**
 * Specialized interface for Kotlin-to-X expression transpilers.
 */
interface KtExpressionTranspiler : KtElementTranspiler<KtExpression> {
    /**
     * Returns the class or object that owns the current expression being transpiled.
     */
    fun getOwnerClass(): KtClassOrObject?

    /**
     * Entry point for transpiling an expression or statement.
     */
    override fun transpile(
        element: KtExpression,
        context: TranspilerContext,
    ) {
        // Tag the writer with the Kotlin source line so the mapping is populated.
        getTranspilerWriter().sourceLineHint = element.kotlinLine()

        // Handle block expressions specially when they appear as statements:
        // we want to transpile their contents, not wrap them in (function() end)()
        if (element is KtBlockExpression) {
            transpileBlock(element, context)
        } else if (tryTranspileJumpElvisStatement(element, context)) {
            // Handled: a `lhs ?: <jump>` in statement position was lowered to a guard.
        } else {
            val result = dispatch(element, context, Inline.AS_STATEMENT)
            if (result != null && result.isNotEmpty()) {
                // A statement that RENDERS starting with `(` — an IIFE, a parenthesized
                // receiver — JUXTAPOSES onto a preceding expression statement in lua:
                // `x = name` + `(function() … end)()` parses as ONE statement calling the
                // stored value (KTOX-ISSUES #279; PUC lua rejects the shape at parse time,
                // luaj runs the misparse). JS's semicolon insertion has the same trap. The
                // guard is language-specific — see [guardLeadingParenStatement].
                getTranspilerWriter().line(if (result.startsWith("(")) guardLeadingParenStatement(result) else result)
            }
        }
    }

    /**
     * Severs a `(`-led statement from whatever precedes it. The default leading `;` is an empty
     * statement in JS and C++ and a terminator after any lua statement — but lua 5.1 REJECTS a
     * semicolon with NO statement before it (the first statement of a block: "unexpected symbol
     * near ';'", found LIVE by the engine's VM where the luaj gate is lenient). The lua
     * transpiler overrides with a `do … end` wrap, unambiguous and legal in every position.
     */
    fun guardLeadingParenStatement(rendered: String): String = ";$rendered"

    /**
     * Hook for `lhs ?: <jump>` (an elvis whose RHS is `return`/`throw`/`break`/`continue`) appearing
     * in **statement** position. The RHS is a statement, not a value, so it cannot be lowered to the
     * usual `ktox_elvis(lhs, rhs)` expression — the language must instead emit a null-guard that takes
     * the jump when `lhs` is null.
     *
     * Returns `true` if the element was handled (the language wrote a guard); `false` to fall through
     * to normal expression dispatch. The default does not handle it, preserving existing behaviour for
     * languages that have not yet implemented the lowering.
     */
    fun tryTranspileJumpElvisStatement(
        element: KtExpression,
        context: TranspilerContext,
    ): Boolean = false

    /**
     * Transpile a block body, writing each statement on its own line(s).
     */
    fun transpileBlock(
        block: KtBlockExpression,
        context: TranspilerContext,
    ) {
        for (statement in block.statements) {
            transpile(statement, context)
        }
    }

    /**
     * Lowers an arbitrary Kotlin expression into its target language representation as a string.
     * Example: `42`
     */
    fun asExpression(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return transpileNull()
        return withValueStamps(e, dispatch(e, context, Inline.AS_EXPRESSION) ?: "", context)
    }

    /**
     * Hook for a native call's value ([KtoxLoweringPass.NATIVE_CALL_VALUE]): [rendered] as ONE value. A host function
     * answers one value in most targets, so the default leaves it as it is; a language whose host can answer several,
     * and passes them all on where a call is the last argument or the returned value, keeps the first.
     */
    fun nativeCallValue(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a value that must be a Kotlin **Float** ([KtoxLoweringPass.FLOAT_PRECISION]): [rendered] rounded to
     * IEEE binary32, which is what Kotlin does after every Float operation.
     *
     * The default leaves it as it is, which is right for a target that HAS floats — C++ computes a `float` expression
     * in float precision already. A target whose only number is a double rounds with its own helper, or its
     * `1.0f / 3` answers the double 0.3333333333333333 where Kotlin answers 0.33333334.
     */
    fun roundedToFloat(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a value going INTO a container slot that can hold a null ([KtoxLoweringPass.NULL_SLOT_WRITE]):
     * [rendered] as the target stores a null element.
     *
     * The default leaves it as it is, which is right for a target whose container holds a real null — JS and C++ both
     * do. A lua table has no nil slot at all, so lua puts a sentinel there instead, or the element is not in the
     * collection and its length disagrees with the program.
     */
    fun heldInASlot(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a read of a container slot that can hold a null ([KtoxLoweringPass.NULL_SLOT_READ]): [rendered] as the
     * Kotlin value the slot stands for. The other half of [heldInASlot], and the default is unchanged for the same
     * reason.
     */
    fun readFromASlot(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a place where a collection that can hold a null meets code ktox does not emit
     * ([KtoxLoweringPass.NULL_BOUNDARY]; [boundary] names which way, and the type). Not a rendering: a chance to
     * WARN, for a target that stores a sentinel for a null and so is blind at exactly these places. The default does
     * nothing, which is right for a target whose collection holds a real null.
     */
    fun nullBoundary(
        boundary: NullBoundary,
        element: KtExpression,
        context: TranspilerContext,
    ) {
    }

    /**
     * Hook for an enum's value standing where a SUPERTYPE of the enum is expected
     * ([KtoxLoweringPass.ENUM_INTO_SUPERTYPE]): [rendered] as a value of [into]'s interface. The default is unchanged: a
     * target that calls a member on whatever a slot holds has nothing to do here, and decides what answers for an entry
     * at the call ([enumEntrySelf]).
     */
    fun enumIntoSupertype(
        rendered: String,
        into: EnumIntoSupertype,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a member's receiver that may hold an enum's ENTRY ([KtoxLoweringPass.ENUM_ENTRY_RECEIVER]): [rendered] as
     * what answers a member call for it - an instance of a class as it is, and an entry of one of [enums] as that
     * enum's own answer for the entry, which its declaration wrote ([KtoxLoweringPass.ENUM_ENTRY_MEMBERS]). The default
     * refuses, so a language that has not decided how says so rather than calling a member on a bare value.
     */
    fun enumEntrySelf(
        rendered: String,
        enums: List<String>,
        element: KtExpression,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: '${element.text}' (${element.containingKtFile.name} line ${element.kotlinLine()}) is the receiver of a " +
                "member call and may hold an entry of the enum ${enums.joinToString(" or ")}, which implements its type. " +
                "This target does not reach an enum's members through a supertype yet.",
        )

    /**
     * Hook for an object with nothing but its identity ([KtoxLoweringPass.PLAIN_OBJECT]): an `Any()`, or an `object {}`
     * with no supertype and no member - a fresh object, equal only to itself.
     */
    fun transpilePlainObject(
        e: KtExpression,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: '${e.text}' (${e.containingKtFile.name} line ${e.kotlinLine()}) makes an object of its own, and this " +
                "target has no rendering for one yet.",
        )

    /**
     * Hook for a `sequence { }` / `iterator { }` builder ([KtoxLoweringPass.SEQUENCE_BUILDER], [kind] "sequence" or
     * "iterator"): the sequence or iterator whose walk runs [block] a step at a time. A target with no suspension
     * refuses.
     */
    fun transpileSequenceBuilder(
        e: KtCallExpression,
        kind: String,
        block: org.jetbrains.kotlin.psi.KtLambdaExpression,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: the `$kind { }` builder (${e.containingKtFile.name} line ${e.kotlinLine()}) runs its block a step at a " +
                "time, and this target has no suspension to run it with.",
        )

    /**
     * Hook for a builder's `yield(v)` / `yieldAll(xs)` ([KtoxLoweringPass.SEQUENCE_YIELD], [kind]), [nested] when it lies
     * in a function of its own within the block ([KtoxLoweringPass.SEQUENCE_YIELD_NESTED]).
     */
    fun transpileSequenceYield(
        e: KtCallExpression,
        kind: String,
        value: KtExpression,
        nested: Boolean,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: `$kind` (${e.containingKtFile.name} line ${e.kotlinLine()}) suspends a builder, and this target has " +
                "no suspension.",
        )

    /**
     * Hook for an expression of type Unit whose value the program reads ([KtoxLoweringPass.UNIT_VALUE]): [rendered]
     * evaluated, answering Kotlin's Unit object. A target with no rendering for it refuses, rather than answer the
     * nothing its function returned.
     */
    fun unitValue(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: the Unit '${element.text}' answers (${element.containingKtFile.name} line ${element.kotlinLine()}) is " +
                "read as a value, and this target has no Unit object to answer it with.",
        )

    /** Hook for the `Unit` object read as a value ([KtoxLoweringPass.UNIT_OBJECT]): the target's Unit object. */
    fun unitObject(
        element: KtExpression,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: `Unit` (${element.containingKtFile.name} line ${element.kotlinLine()}) is read as a value, and this " +
                "target has no Unit object to answer it with.",
        )

    /**
     * Hook for a set a call, an operator or a standard read answers ([KtoxLoweringPass.SET_ANSWERED]): [rendered] as
     * a value that says it is a set. The default hands over the value, which is right for a target whose set is a
     * shape of its own; a target whose set is the array its list is marks it.
     */
    fun answeredSet(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a collection the standard library reads where its type does not say whether it is a list or a set
     * ([KtoxLoweringPass.EITHER_COLLECTION_VALUE]): [rendered] as the list of its elements, in the order it answers
     * them. The default hands over the value itself, which is right for a target whose list and set are one shape; a
     * target whose are two hands over the list where the value is not one.
     */
    fun eitherCollectionAsList(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    /**
     * Hook for a SAM conversion ([SamConversion]): renders [function], the converted function value as the language
     * renders it, as the `fun interface` object Kotlin makes of it. The default refuses, so a language that has not
     * decided how says so rather than handing out a bare function whose method calls fail.
     */
    fun samConversion(
        function: String,
        conversion: SamConversion,
        element: KtExpression,
        context: TranspilerContext,
    ): String = throw KtoxUnsupportedException.forSamConversion(element, "this target renders no ${conversion.interfaceFqn} object")

    /**
     * Hook for a `fun interface` value handed to a native callee ([SamHandoff]): renders [value] as the function the
     * native calls — its method bound to it. The default refuses.
     */
    fun samHandoff(
        value: String,
        handoff: SamHandoff,
        element: KtExpression,
        context: TranspilerContext,
    ): String = throw KtoxUnsupportedException.forSamConversion(element, "this target hands no fun interface value to a native")

    /**
     * Internal dispatch logic for both expressions and statements.
     * If [inline] is [Inline.AS_STATEMENT], it might return null if the element was handled by writing to the writer.
     * If [inline] is [Inline.AS_EXPRESSION], it MUST return the expression string.
     */
    private fun dispatch(
        e: KtExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String? {
        fun inlineOrOther(ifInline: () -> Any?): String? =
            if (inline.value) {
                ifInline()?.let { it as? String }
            } else {
                transpileOther(e, context)
            }
        return when (e) {
            is KtConstantExpression -> transpileConstant(e, context)
            is KtStringTemplateExpression -> transpileStringTemplate(e, context)
            is KtNameReferenceExpression -> transpileName(e, context)
            is KtThisExpression -> transpileThis(e, context)
            is KtDotQualifiedExpression -> transpileDot(e, context)
            is KtSafeQualifiedExpression -> transpileSafeDot(e, context)
            is KtCallExpression -> transpileCall(e, context)
            is KtBinaryExpression -> transpileBinary(e, context)
            is KtPrefixExpression -> transpilePrefix(e, context)
            is KtPostfixExpression -> transpilePostfix(e, context)
            is KtParenthesizedExpression -> transpileParenthesized(e, context)
            is KtIfExpression -> transpileIf(e, context, inline = inline)
            is KtWhenExpression -> transpileWhen(e, context, inline = inline)
            is KtLambdaExpression -> transpileLambda(e, context)
            is KtCallableReferenceExpression -> transpileCallableReference(e, context)
            is KtClassLiteralExpression -> transpileClassLiteral(e, context)
            is KtObjectLiteralExpression ->
                if (e.getUserData(KtoxLoweringPass.PLAIN_OBJECT) == true) transpilePlainObject(e, context) else transpileObjectLiteral(e, context)
            is KtArrayAccessExpression -> transpileArrayAccess(e, context)
            is KtBlockExpression -> transpileBlockExpression(e, context)
            is KtReturnExpression -> transpileReturn(e, context)
            is KtThrowExpression -> transpileThrow(e, context)
            is KtIsExpression -> transpileIs(e, context)
            is KtBinaryExpressionWithTypeRHS -> transpileBinaryWithTypeRHS(e, context)
            // The annotation does not survive emission, and the BASE must keep this dispatch's
            // own statement/expression position: routing a STATEMENT through the expression face
            // forced `@Suppress(...) if (...) { error(...) }` into its IIFE form, whose leading
            // `(` JUXTAPOSES onto a preceding expression statement in lua — parsed as a CALL of
            // the stored value (KTOX-ISSUES #279).
            is KtAnnotatedExpression ->
                if (inline.value) {
                    e.baseExpression?.let { dispatch(it, context, inline) } ?: ""
                } else {
                    transpileAnnotated(e, context)
                }
            // A labelled LOOP is a statement like any loop: the label only names a jump target, which
            // the lowering resolved (KtoxLoweringPass.LOOP_JUMP_TARGET).
            is KtLabeledExpression ->
                when (val base = e.baseExpression) {
                    is org.jetbrains.kotlin.psi.KtLoopExpression -> inlineOrOther { transpile(base, context) }
                    else -> transpileLabeled(e, context)
                }
            is KtCollectionLiteralExpression -> transpileCollectionLiteral(e, context)
            is KtProperty -> inlineOrOther { transpileLocalProperty(e, context) }
            is KtDestructuringDeclaration -> inlineOrOther { transpileDestructuringDeclaration(e, context) }
            is KtWhileExpression -> inlineOrOther { transpileWhile(e, context) }
            is KtDoWhileExpression -> inlineOrOther { transpileDoWhile(e, context) }
            is KtForExpression -> inlineOrOther { transpileFor(e, context) }
            is KtBreakExpression -> inlineOrOther { transpileBreak(e, context) }
            is KtContinueExpression -> inlineOrOther { transpileContinue(e, context) }
            is KtTryExpression ->
                if (inline.value) {
                    inlineOrOther { transpileTry(e, context) }
                } else {
                    // Expression position (`val x = try { … } catch (…) { … }`): languages
                    // without a native expression form implement the hook (lua: pcall IIFE).
                    transpileTryAsExpression(e, context) ?: transpileOther(e, context)
                }
            // An anonymous function (`fun(a, b) { … }`, no name) used as an expression is a function
            // VALUE — emit it as one (language-specific). A named LOCAL function is declared where it
            // sits, in the scope it sits in; any other named function keeps the default path.
            is KtNamedFunction ->
                if (e.name == null) {
                    transpileAnonymousFunction(e, context)
                } else if (e.isLocal) {
                    inlineOrOther { transpileLocalFunctionDeclaration(e, context) }
                } else {
                    inlineOrOther { context.transpileDefault(e) }
                }
            is KtClass -> inlineOrOther { context.transpileDefault(e) }
            else -> transpileOther(e, context)
        }
    }

    /**
     * Returns the writer for the transpiler.
     */
    fun getTranspilerWriter(): BaseTranspilerWriter

    /**
     * Transpiles a local property declaration statement.
     * Example: `val x = 1`
     */
    fun transpileLocalProperty(
        property: KtProperty,
        context: TranspilerContext,
    )

    /**
     * Transpiles a destructuring declaration statement.
     * Example: `val (a, b) = pair` -> `local a = pair[1]; local b = pair[2]`
     *
     * The default implementation always throws a [KtoxUnsupportedException].
     * Language-specific subclasses must override this to provide correct output
     * (and may additionally check [KtFileTranspiler.failOnUnsupported] via the
     * file-transpiler reference to decide whether to throw or emit a fallback).
     */
    fun transpileDestructuringDeclaration(
        declaration: KtDestructuringDeclaration,
        context: TranspilerContext,
    ): Unit = throw KtoxUnsupportedException.forElement(declaration)

    /**
     * Transpiles a `while` loop statement.
     * Example: `while (x > 0) { ... }`
     */
    fun transpileWhile(
        expression: KtWhileExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a `do-while` loop statement.
     * Example: `do { ... } while (x > 0)`
     */
    fun transpileDoWhile(
        expression: KtDoWhileExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a `for` loop statement.
     * Example: `for (i in 1..10) { ... }`
     */
    fun transpileFor(
        expression: KtForExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a `break` statement.
     * Example: `break`
     */
    fun transpileBreak(
        expression: KtBreakExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a `continue` statement.
     * Example: `continue`
     */
    fun transpileContinue(
        expression: KtContinueExpression,
        context: TranspilerContext,
    )

    /**
     * Expression-position try/catch (`val x = try { … } catch (…) { … }`). Languages with no
     * native expression form implement this hook (lua wraps a pcall IIFE); the default `null`
     * falls through to [transpileOther] (unsupported).
     */
    fun transpileTryAsExpression(
        e: KtTryExpression,
        context: TranspilerContext,
    ): String? = null

    /**
     * A `try` that ENDS a function or lambda whose result it is: the body's last expression, or the
     * last expression of the catch that ran, is returned from where it stands, `finally` running first.
     * The default is the statement form, which drops the value.
     */
    fun transpileTryAsImplicitReturn(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = transpile(expression, context)

    /**
     * Transpiles a `try` statement.
     * Example: `try { ... } catch (e: Exception) { ... }`
     */
    fun transpileTry(
        expression: KtTryExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a generic expression as a statement.
     * Example: `foo()`
     */
    fun transpileGenericStatement(
        expression: KtExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a literal constant expression.
     * Example: `42`, `"hello"`
     */
    fun transpileConstant(
        constantExpression: KtConstantExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a string template expression.
     * Example: `"Hello, $name!"`
     */
    fun transpileStringTemplate(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a name reference expression.
     *
     * Default implementation centralises all language-agnostic decisions so that language
     * modules never need to override this method for purely cross-cutting concerns:
     *
     * 1. **`@ReplaceReferencesWithLiteral`** — if the name maps to a literal in
     *    [getReplaceReferencesMap], core calls [renderReplacementLiteral] and returns early.
     *    The decision that the name must be substituted belongs to core; only the *format*
     *    of the literal (e.g. quoted vs unquoted) is language-specific.
     *
     * 2. **`@NativeName` (PSI)** — core resolves the declared symbol via
     *    [resolveSourceSymbol] and extracts any `@NativeName` annotation.
     *    Simple-name native names (no parentheses) replace [name] before it reaches the
     *    language module.  Function-call style names (e.g. `"GetFoo()"`) are filtered out
     *    here because they are not valid bare-name references; callers handle them inside
     *    [transpileDot] / [transpileSafeDot] where the call site context is available.
     *
     * 3. **Classpath fallback** — when the symbol has no PSI declaration (`resolved == null`),
     *    core queries [resolveTopLevelPropertyNativeNameByShortName] for a compiled top-level
     *    property carrying `@NativeName` on its getter.
     *
     * 4. **Language rendering** — the already-resolved name is forwarded to
     *    [transpileResolvedName], which language modules override for concerns like Lua's
     *    `self.` prefix or stdlib constant remappings.
     *
     * Language modules that require *only* rendering differences (the common case) implement
     * [transpileResolvedName] and leave this method alone.  Overriding [transpileName] is
     * an anti-pattern because it forces the language module to re-implement every step above
     * for correctness, duplicating logic that must work identically across all languages.
     *
     * Example: `myVariable`
     */
    fun transpileName(
        expression: KtNameReferenceExpression,
        context: TranspilerContext,
    ): String {
        val name = expression.getReferencedName()

        // A name bound to a closer local (val/var/parameter/for-loop var) is THAT variable — return it
        // verbatim before any @NativeName / @ReplaceReferences / property resolution can hijack it. Without
        // this a local whose name collides with a classpath property lowers to that property's native name
        // (e.g. a local `center` → the classpath `val center @get:NativeName("GetCenter")` → bare `GetCenter`).
        if (expression.isShadowedByLocalBinding(name)) {
            return transpileResolvedName(expression, name, context)
        }

        // The default Random as a value (core's DEFAULT_RANDOM): the target's default Random object.
        if (expression.getUserData(KtoxLoweringPass.DEFAULT_RANDOM) == true) defaultRandomValue(expression)?.let { return it }

        // Core: @ReplaceReferencesWithLiteral substitution (PSI map – current source files).
        getReplaceReferencesMap()[name]?.let { return renderReplacementLiteral(it) }

        // Core: @NativeName resolution via PSI symbol lookup across all source files.
        // Owner-chain members take precedence over same-named foreign declarations —
        // the access-shape decision (field vs accessor call) must come from the
        // declaration the bare reference actually binds to (#155).
        val resolved = resolution()?.resolveSymbolPreferringOwner(name, getOwnerClass())

        // A bare NAME REFERENCE resolving to a ZERO-ARG @NativeName'd CLASSPATH function is a
        // property-getter read: valid Kotlin cannot bare-reference a function (that needs `::`),
        // and boolean `isX` properties compile to a getter SHARING the property name, so the
        // classpath pass mocks them as functions. Reading the property must CALL the native
        // getter — the bare token is the engine FUNCTION value, always truthy
        // (`if (isServer)` → `if IsServer then`; pocket2 KTOX-ISSUES #6).
        if (resolved is org.jetbrains.kotlin.psi.KtNamedFunction &&
            resolved.getUserData(KtoxResolution.CLASSPATH_ORIGIN) != null &&
            resolved.valueParameters.isEmpty()
        ) {
            resolved.nativeName()?.let { nn ->
                return transpileResolvedName(expression, if (nn.contains('(')) nn else "$nn()", context)
            }
        }

        // Core: classpath fallback for @ReplaceReferencesWithLiteral on compiled top-level
        // properties (i.e. the symbol lives in a compiled dependency, not the current source set).
        if (resolved == null) {
            getSourceFile()
                ?.let {
                    resolveTopLevelPropertyReplaceReferencesWithLiteralByShortName(name, it)
                }?.let { return renderReplacementLiteral(it) }
        }

        // Core: detect @get:NativeName function-call getter on a class-member property or
        // constructor parameter that is not shadowed by a closer local binding.
        // When isFunctionCall=true the name cannot be used as a bare identifier — the language
        // module must emit a method call on the implicit receiver (e.g. `this.Foo()` in JS,
        // `self:Foo()` in Lua).  We skip this fast-path when the symbol is null (classpath-only
        // symbols) because resolvePropertyAccess already handles the qualified-access path and
        // there is no implicit-receiver call to make for a top-level symbol.
        if (resolved != null &&
            (resolved is KtProperty || resolved is KtParameter) &&
            !expression.isShadowedByLocalBinding(name)
        ) {
            val access = resolvePropertyAccess(resolved, name, null, isSetter = false, getSourceFile())
            if (access.isFunctionCall) {
                // A TOP-LEVEL property's accessor is a free function: there is no implicit receiver
                // to call it on, and asking for one emitted `self:getSeed()` inside a top-level
                // function, where `self` is nil.
                if (resolved.parent is KtFile) {
                    return "${access.name}()"
                }
                staticAccessorOwnerOf(resolved)?.let { owner ->
                    return transpileStaticPropertyFunctionRead(owner, expression, access, context)
                }
                return transpileBarePropertyFunctionRead(expression, access, context)
            }
            // For non-function-call case the access name may still differ (simple @NativeName
            // rename without get/set targets).  Fall through to the general path below so that
            // transpileResolvedName receives the already-resolved name.
            if (access.name != name) {
                return transpileResolvedName(expression, access.name, context)
            }
        }

        // Core: a bare reference to a member PROPERTY inherited from a compiled supertype (not declared
        // in this class, not shadowed by a local) — qualify with the implicit receiver so it does not
        // lower to an undefined free name. The property analog of the ownerDeclaresMemberFunction path
        // (e.g. a view class's inherited `visible`). The language module decides the receiver.
        if (resolved == null && !expression.isShadowedByLocalBinding(name)) {
            ownerInheritedPropertyNativeName(name)?.let {
                return transpileImplicitReceiverMemberProperty(it, context)
            }
        }

        val nativeName =
            resolveNativeName(resolved, name, null, null, getSourceFile())
                // A native name containing '(' is a function-call getter expression (e.g.
                // "GetFoo()") and is not valid as a bare name reference. Filter it out here;
                // it will be picked up correctly inside transpileDot / transpileSafeDot.
                ?.takeIf { !it.contains('(') }

        // Core: classpath fallback for compiled top-level properties.
        // Only consulted when the symbol has no PSI declaration (i.e. it lives in a
        // compiled dependency rather than the current source set).
        val effectiveName =
            nativeName
                ?: if (resolved == null) {
                    getSourceFile()?.let { resolveTopLevelPropertyNativeNameByShortName(name, it) }
                } else {
                    null
                }
                ?: name

        // Language module renders the already-resolved name (adds qualifiers, stdlib
        // remappings, etc.).
        return transpileResolvedName(expression, effectiveName, context)
    }

    /**
     * Receiver-type / call-name / member-access resolution — CORE-owned, emission-free, living in
     * [KtoxResolution]. These delegates pass the transpiler's context (owner class) through; language
     * modules never call resolvers and never see a source name once core has resolved.
     */
    fun getReceiverFqn(receiver: KtExpression?): String? =
        resolution()?.getReceiverFqn(receiver, getOwnerClass())

    // NOTE deliberately ABSENT: a resolveCallNativeName delegate. Call-site renaming is the
    // CORE LOWERING's monopoly (rewriteBareCallee / rewriteSelectorCallee rewrite the tree) —
    // a language module must never be ABLE to re-derive or fall back on a callee name
    // (pocket2 KTOX-ISSUES #62: an emission-side fallback silently shipped the source name).

    /** See [KtoxResolution.argumentTypeFqns]. */
    fun argumentTypeFqns(args: List<org.jetbrains.kotlin.psi.ValueArgument>): List<String?> =
        resolution()?.argumentTypeFqns(args, getOwnerClass()) ?: args.map { null }

    /** See [KtoxResolution.resolveMemberPropertyAccess]. */
    fun resolveMemberPropertyAccess(
        receiverExpr: KtExpression?,
        propName: String,
        isSetter: Boolean = false,
    ): PropertyAccessInfo =
        resolution()?.resolveMemberPropertyAccess(receiverExpr, propName, isSetter, getOwnerClass())
            ?: PropertyAccessInfo(propName, isFunctionCall = false)

    /**
     * True when [expr] statically produces a Kotlin integer type (Int/Long/Short/Byte). Language-agnostic
     * type classification (it emits nothing): a language backend uses it to decide HOW to lower division —
     * Kotlin integer division truncates toward zero, but Lua's `/` is always floating-point and JS's `/`
     * likewise (cpp's native int `/` already truncates). Conservative: true ONLY when the type is known to
     * be integral — an integer literal, a unary minus of one, an integer-typed local/member/`const`, or
     * integer arithmetic of those. An unknown type returns false so the division stays a plain `/` and a
     * float is never wrongly truncated.
     */
    fun producesInteger(expr: KtExpression?): Boolean {
        val unwrapped = (expr as? KtParenthesizedExpression)?.expression ?: expr
        // ASK THE COMPILER FIRST. Everything below is PSI pattern-matching grown one shape at a
        // time — so a for-loop variable, an `it` over a List<Int>, a scope-function receiver, an
        // indexed read, a `!!`, a `this` in a numeric extension, a destructured component and a
        // lambda parameter typed by a declared function type ALL divided as floats, each one its
        // own silent wrong answer. The oracle knows every one of their types.
        //
        // Trusted in BOTH directions where it answers. The patterns below remain for what it cannot
        // see — a lowered tree, a synthesized node — which is where they were written for.
        integerByType(unwrapped)?.let { return it }
        return producesIntegerByShape(unwrapped)
    }

    /**
     * Whether the ORACLE types [expr] as an integer — null when it cannot type it, which is the only
     * case the shape patterns get a say in.
     */
    private fun integerByType(expr: KtExpression?): Boolean? {
        val e = expr ?: return null
        val fqn = KtoxAnalysis.typeFqnOf(e) ?: return null
        val simple = fqn.removeSuffix("?").substringAfterLast('.').trim()
        if (simple in INTEGER_TYPE_NAMES) return true
        return if (simple == "Float" || simple == "Double") false else null
    }

    private fun producesIntegerByShape(expr: KtExpression?): Boolean =
        when (val e = expr) {
            null -> false
            is KtConstantExpression -> e.node.elementType == KtNodeTypes.INTEGER_CONSTANT
            is KtPrefixExpression -> e.operationToken == KtTokens.MINUS && producesInteger(e.baseExpression)
            is KtBinaryExpression ->
                (
                    e.operationToken in INTEGER_ARITHMETIC_OPS &&
                        producesInteger(e.left) &&
                        producesInteger(e.right)
                ) ||
                    // A named bit infix on an integer is one (`v shl n`, `a or b`): a shared rule's body is never
                    // analyzed, and `(v shl n) or (v ushr (32 - n))` was read as a Boolean `or`.
                    (
                        e.operationToken == KtTokens.IDENTIFIER &&
                            e.operationReference.getReferencedName() in INTEGER_BIT_INFIXES &&
                            producesInteger(e.left)
                    )
            is KtNameReferenceExpression -> {
                val name = e.getReferencedName()
                isIntegerTypeName(e.resolveLocalVariableType(name)) ||
                    // A FUNCTION-LOCAL `val` resolves only through the block scan: resolveSourceSymbol
                    // sees file/class declarations, so without this hop an untyped local's initializer
                    // was never inspected at all (pocket2 KTOX-ISSUES #199).
                    (e.resolveLocalPropertyDeclaration(name) ?: resolveSourceSymbol(name) as? KtProperty)
                        ?.let { integerProperty(it) } == true ||
                    // A lambda parameter over an INTEGER RANGE is an Int, and nothing above can see
                    // that: `(0..n).map { step -> step / 8 }` is integer division in Kotlin, and the
                    // float divide emitted instead indexed a list at 0.125 — undefined, then NaN,
                    // and a graph that drew segments of width NaNpx.
                    lambdaParameterOverIntegerRange(e, name)
            }
            // Qualified property/const (e.g. `GameConfig.BOSS_WAVE_INTERVAL`) or a call result.
            // A `.toInt()`/`.toLong()`/… conversion is integral whatever the receiver's type resolves to.
            is KtDotQualifiedExpression ->
                isIntegerConversionCall(e.selectorExpression) || isIntegerTypeName(getReceiverFqn(e))
            is KtCallExpression -> isIntegerConversionCall(e) || isIntegerTypeName(getReceiverFqn(e))
            // A branching expression is integral when EVERY branch is. Without these, `val n = if
            // (x) a else b` was type-unknown, so `n / 2` stayed a float divide and silently kept
            // the remainder — an integer expression yielding 0.666 (pocket2 KTOX-ISSUES #199).
            // An `if` with no `else` is not a value expression; unknown branches stay false, so
            // the conservative plain `/` is still what an unresolvable case gets.
            is KtIfExpression -> {
                val elseBranch = e.`else`
                elseBranch != null && producesInteger(e.then) && producesInteger(elseBranch)
            }
            is KtWhenExpression ->
                e.entries.isNotEmpty() && e.entries.all { producesInteger(it.expression) }
            // A branch body is a block; its value is its last statement.
            is KtBlockExpression -> producesInteger(e.statements.lastOrNull())
            else -> false
        }

    /** A `toInt()` / `toLong()` / `toShort()` / `toByte()` call — its result is an integer type. */
    private fun isIntegerConversionCall(expr: KtExpression?): Boolean =
        (expr as? KtCallExpression)
            ?.calleeExpression
            ?.let { it as? KtNameReferenceExpression }
            ?.getReferencedName() in INTEGER_CONVERSION_CALLS

    /** A type name (simple or FQN, JVM-primitive or Kotlin) that is one of the integer types. */
    private fun isIntegerTypeName(type: String?): Boolean =
        (type?.removeSuffix("?")?.substringAfterLast('.')?.trim() ?: return false) in INTEGER_TYPE_NAMES

    /** A property is integer-typed via its explicit type, or (no explicit type) its initializer's type. */
    /**
     * Whether [name] is the parameter of a lambda applied to an INTEGER RANGE — `(0..n).map { step ->
     * … }`, `(0 until n).forEach { i -> … }`.
     *
     * Kotlin types that parameter Int, and nothing else here can see it: it has no declaration to
     * read a type off. Division by it is integer division, and a target whose `/` is always float
     * answers a fraction — which then indexes, rounds or measures wrongly, silently.
     */
    private fun lambdaParameterOverIntegerRange(
        ref: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = ref.parent
        while (cur != null && cur !is KtNamedFunction) {
            if (cur is org.jetbrains.kotlin.psi.KtFunctionLiteral) {
                val binds =
                    cur.valueParameters.any { it.name == name } ||
                        (name == "it" && cur.valueParameters.isEmpty())
                if (binds) {
                    val lambda = cur.parent as? KtLambdaExpression
                    val call =
                        when (val holder = lambda?.parent) {
                            is org.jetbrains.kotlin.psi.KtLambdaArgument -> holder.parent as? KtCallExpression
                            is org.jetbrains.kotlin.psi.KtValueArgument -> holder.parent?.parent as? KtCallExpression
                            else -> null
                        }
                    val receiver = (call?.parent as? KtQualifiedExpression)?.receiverExpression
                    return producesIntegerRange(receiver)
                }
            }
            cur = cur.parent
        }
        return false
    }

    /** Whether [expr] is a range of integers — `a..b`, `a until b`, `a..<b`, `a downTo b`. */
    private fun producesIntegerRange(expr: KtExpression?): Boolean {
        val e = (expr as? KtParenthesizedExpression)?.expression ?: expr ?: return false
        if (e !is KtBinaryExpression) return false
        val op = e.operationReference.text
        if (op != ".." && op != "..<" && op != "until" && op != "downTo") return false
        return producesInteger(e.left) && producesInteger(e.right)
    }

    private fun integerProperty(prop: KtProperty): Boolean {
        prop.typeReference
            ?.typeElement
            ?.text
            ?.let { return isIntegerTypeName(it) }
        return producesInteger(prop.initializer)
    }

    /**
     * Resolves the `@NativeName` for a symbol, optionally with a receiver type.
     */
    fun resolveNativeName(
        name: String,
        receiverType: String? = null,
        useSiteTarget: String? = null,
    ): String? {
        val resolved = resolveSourceSymbol(name)
        val receiverFqn =
            if (receiverType != null) {
                getSourceFile()?.let { f ->
                    val imports = f.writtenImportDirectives()
                    val imported = imports.find { it.importedFqName?.shortName()?.asString() == receiverType }
                    imported?.importedFqName?.asString()
                        ?: if (f.packageFqName.asString().isNotEmpty()) "${f.packageFqName.asString()}.$receiverType" else receiverType
                } ?: receiverType
            } else {
                null
            }

        return resolveNativeName(resolved, name, receiverFqn, useSiteTarget, getSourceFile())
    }

    /**
     * The object-literal key for [prop] inside an anonymous [objectLiteral] (`object : Iface {
     * override var x = … }`): its own `@NativeName`, else the `@NativeName` of the matching member in
     * an implemented supertype (the binding interface), else the Kotlin name.
     *
     * This is language-AGNOSTIC: every target emits the SAME key — only the table syntax (`k: v` in JS
     * vs `k = v` in Lua) differs — so the resolution lives here in core rather than being duplicated
     * per language module. Language modules call this and render the surrounding literal.
     */
    fun objectLiteralPropertyKey(
        prop: KtProperty,
        objectLiteral: KtObjectLiteralExpression,
    ): String {
        val name = prop.name ?: return "_"
        prop.nativeName()?.let { return it }
        val file = getSourceFile()
        for (entry in objectLiteral.objectDeclaration.superTypeListEntries) {
            val typeName =
                entry.typeReference
                    ?.typeElement
                    ?.text
                    ?.substringBefore('<')
                    ?.trim()
                    ?: continue
            val fqn = simpleTypeNameToFqn(typeName, file)
            for (useSite in listOf(null, "get", "set")) {
                resolveNativeNameFromClasspath(fqn, name, useSite)?.let { return it }
            }
        }
        return name
    }

    /** Resolves a simple type name to its FQN via [file]'s imports (or the file's own package). */
    private fun simpleTypeNameToFqn(
        typeName: String,
        file: KtFile?,
    ): String {
        if (file == null) return typeName
        file.writtenImportDirectives()
            .find { it.importedFqName?.shortName()?.asString() == typeName }
            ?.importedFqName
            ?.asString()
            ?.let { return it }
        val pkg = file.packageFqName.asString()
        return if (pkg.isNotEmpty()) "$pkg.$typeName" else typeName
    }

    /**
     * True when [receiverType] (a simple class name or FQN) has a user-defined **extension**
     * function named [functionName] reachable on the classpath — i.e. one imported under that
     * name and compiled as a static method whose first parameter is the receiver type.
     *
     * This is pure, language-agnostic PSI/classpath analysis: it answers *that* an operator such
     * as `get` / `set` / `invoke` on this receiver resolves to a user extension function (rather
     * than a builtin index / call). A language module uses the answer to decide whether to emit
     * a scoped extension-function call — and renders that call however its target requires.
     * It deliberately returns `false` for builtin collections / arrays / strings, which have no
     * such imported extension, so those keep their native indexing semantics.
     */
    fun hasExtensionFunction(
        receiverType: String,
        functionName: String,
    ): Boolean {
        val file = getSourceFile() ?: return false
        // The receiver is matched by *simple name*: an array-access receiver is often only known
        // by its simple name (e.g. `DollarStatic`, inferred from an imported top-level property
        // whose own type class is never imported here), so reconstructing an FQN to `forName`
        // would fail.  The extension function itself is located via the explicit `import …<name>`.
        val receiverSimple = receiverType.trimEnd('?').substringAfterLast('.')
        for (import in file.writtenImportDirectives()) {
            if (import.isAllUnder) continue
            if (import.importedFqName?.shortName()?.asString() != functionName) continue
            val pkg = import.importedFqName!!.asString().substringBeforeLast('.')
            if (hasStaticExtensionMethodInPackage(pkg, functionName, receiverSimple)) return true
        }
        return false
    }

    /**
     * The simple name of the enclosing owner when it is a singleton (non-companion) `object`, else
     * `null` (instance class, or no owner).
     *
     * Language-agnostic: a bare reference to a member of the enclosing type needs an implicit
     * receiver, and for a singleton object that receiver is the object's own global name (the
     * language module renders an instance receiver — `this`/`self` — when this returns `null`).
     */
    fun ownerObjectName(): String? =
        (getOwnerClass() as? KtObjectDeclaration)?.takeUnless { it.isCompanion() }?.name

    /**
     * True when the enclosing class/object declares a member **function** named [name] (in its
     * body). Used to decide *that* a bare call like `onState()` actually targets an enclosing-type
     * member and must be qualified with the implicit receiver — without which it would lower to an
     * undefined free call. The language module decides *how* to render the receiver (e.g.
     * `Object.onState()` vs `this.onState()` / `self:onState()`).
     */
    /** Whether the enclosing class's OWN BODY declares a property named [name]. */
    fun ownerDeclaresMemberProperty(name: String): Boolean {
        val owner = getOwnerClass() ?: return false
        return owner.body
            ?.declarations
            ?.filterIsInstance<org.jetbrains.kotlin.psi.KtProperty>()
            ?.any { it.name == name } == true
    }

    fun ownerDeclaresMemberFunction(name: String): Boolean {
        val owner = getOwnerClass() ?: return false
        val declaresInBody =
            owner.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == name } == true
        if (declaresInBody) return true

        // Also count functions inherited from a compiled supertype. A view class extends
        // an engine `Panel`, whose native methods (`addClass` → `AddClass`, …) live on the
        // classpath — and `Panel` is a typealias, so the lookup goes through forNameOrPropertyType's
        // typealias expansion. Without this, a bare `addClass(...)` on the implicit receiver would
        // lower to an undefined free call instead of `this.AddClass(...)`.
        val file = owner.containingKtFile
        for (entry in owner.superTypeListEntries) {
            val typeName =
                entry.typeReference
                    ?.typeElement
                    ?.text
                    ?.substringBefore('<')
                    ?.trim()
                    ?: continue
            val fqn = resolveFqn(typeName, file) ?: continue
            val cls = forNameOrPropertyType(fqn) ?: continue
            if (cls.methods.any { it.name == name || it.name.startsWith("$name-") }) return true
        }
        return false
    }

    /**
     * If the enclosing class inherits — but does not itself declare — a member **property** named
     * [name] from a compiled supertype, returns its native property name (`@NativeName` on the
     * get/set accessor if present, otherwise [name]); else `null`. The property analog of
     * [ownerDeclaresMemberFunction]: a bare reference/assignment to an inherited property (e.g. a
     * a view class's `visible = false`, where `visible` is inherited from an engine `Panel`)
     * must be qualified with the implicit receiver — without this it lowers to an undefined free name.
     * A getter-call-style property (`@get:NativeName("GetX")`) is returned in its call form (`"GetX()"`),
     * so [transpileImplicitReceiverMemberProperty] can render it as a method call on the receiver
     * (`self:GetX()` / `this.GetX()`) — the function-getter path only fires for a symbol resolved in source,
     * never for one inherited from a compiled supertype.
     */
    fun ownerInheritedPropertyNativeName(name: String): String? {
        val owner = getOwnerClass() ?: return null
        // Declared in this class's own body → handled by normal member resolution, not inherited.
        if (owner.body
                ?.declarations
                ?.filterIsInstance<KtProperty>()
                ?.any { it.name == name } == true
        ) {
            return null
        }
        // Accessor names come from the shared JVM rule: an `is`-prefixed Boolean keeps the property
        // name as its getter (`isValid`, never `getIsValid`) and drops the prefix in its setter
        // (`setValid`), so the capitalised probes alone declared such a property ABSENT (#243).
        val getterNames = jvmGetterNameCandidates(name)
        val accessorNames = getterNames + jvmSetterNameCandidates(name)
        for (cls in owner.collectClasspathSupertypes { resolveSourceSymbol(it) as? KtClassOrObject }) {
            val hasProperty =
                cls.methods.any { it.name in accessorNames } || cls.fields.any { it.name == name }
            if (hasProperty) {
                // A `@get:NativeName` accessor lands the annotation on the getter METHOD → emit a getter CALL
                // on the receiver (`GetCaster()`). A bare `@NativeName` on the property lands on the
                // `name$annotations` carrier (not the getter), so the getter has none → a plain field access.
                cls.methods
                    .firstOrNull { it.name in getterNames }
                    ?.nativeName()
                    ?.let { return "$it()" }
                return resolveNativeNameFromClasspath(cls.name, name) ?: name
            }
        }
        return null
    }

    /**
     * The emitted name of the MEMBER a bare [call] reaches through the enclosing declaration's own
     * implicit `this`, as the frontend bound it ([ResolvedCallee.implicitReceiverClass] is the
     * class or object the call is written in, an anonymous object included) — the receiver the
     * emitters spell `self:`, `Object:` or `this.`. Null for every other shape: an explicit
     * receiver, a companion's member (the lowering stamps its dotted callee), an extension, an
     * outer class's member, a callee the frontend did not bind.
     *
     * The name is the descriptor's own ([MemberEmission.name]) — what no walk over the enclosing
     * declaration's supertypes by name can answer: beside `@NativeName` siblings of the same Kotlin
     * name, [ownerInheritedFunctionNativeName] hands an unannotated member whichever sibling the
     * classpath (or the source) lists first — valid code calling the wrong overload.
     */
    fun implicitThisMemberName(call: KtCallExpression): String? {
        val callee = call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE) ?: return null
        if (callee.isExtension || callee.staticOwner?.isCompanion == true) return null
        val emission = callee.memberEmission ?: return null
        val owner = getOwnerClass() ?: return null
        if (callee.implicitReceiverClass !== owner) return null
        if (callee.declaration?.replaceReferencesWithLiteral() != null) return null
        return emission.name
    }

    /**
     * Whether a bare [call] is FREE — the frontend bound it to a top-level or local function
     * ([ResolvedCallee.isFree]). Such a call takes no receiver, whatever member of the enclosing
     * declaration shares its name: the by-name walks ([ownerDeclaresMemberFunction],
     * [ownerInheritedFunctionNativeName]) answer only for a call the frontend did not bind, or one
     * it bound through a receiver no `self` at the call names.
     */
    fun bareCallIsFree(call: KtCallExpression): Boolean = call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isFree == true

    /**
     * If the enclosing class inherits — but does not itself declare — a member **function** named [name]
     * from a compiled supertype, returns its native name (`@NativeName` if present, else [name]); else
     * `null`. The function analog of [ownerInheritedPropertyNativeName]: a bare call to an inherited member
     * (e.g. a subclass calling a compiled base's accessor, inherited from the engine types) must
     * lower to a call on the implicit receiver with the native name (`self:GetSpecialValueFor(...)`) — not a
     * bare free call (`GetSpecialValueFor(...)`, which is a nil global at runtime). The language module
     * decides how to render the receiver.
     */
    fun ownerInheritedFunctionNativeName(name: String): String? {
        val owner = getOwnerClass() ?: return null
        // Declared in this class's own body → handled by normal member resolution, not inherited.
        if (owner.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == name } == true
        ) {
            return null
        }
        // SOURCE supertypes first: a subclass calling a SOURCE base's method bare must qualify
        // with the implicit receiver just like a classpath-inherited one — it emitted a bare
        // (nil) global before (pocket2 KTOX-ISSUES #36).
        sourceInheritedFunctionNativeName(owner, name, depth = 0)?.let { return it }
        for (cls in owner.collectClasspathSupertypes { resolveSourceSymbol(it) as? KtClassOrObject }) {
            val method = cls.methods.firstOrNull { it.name == name || it.name.startsWith("$name-") }
            if (method != null) return method.nativeName() ?: name
        }
        return null
    }

    /**
     * Walks SOURCE-defined supertypes of [owner] looking for a member function named [name],
     * returning its effective native name; null when no source supertype declares it.
     */
    private fun sourceInheritedFunctionNativeName(
        owner: org.jetbrains.kotlin.psi.KtClassOrObject,
        name: String,
        depth: Int,
    ): String? {
        if (depth > 8) return null
        for (entry in owner.superTypeListEntries) {
            val typeName =
                entry.typeReference
                    ?.typeElement
                    ?.text
                    ?.substringBefore('<')
                    ?.trim()
                    ?: continue
            val superDecl = resolveSourceSymbol(typeName) as? org.jetbrains.kotlin.psi.KtClassOrObject ?: continue
            superDecl.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.firstOrNull { it.name == name }
                ?.let { return it.nativeName() ?: name }
            sourceInheritedFunctionNativeName(superDecl, name, depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * If the enclosing class inherits — but does not itself declare — a member property named [name] from a
     * compiled supertype whose setter is a `@set:NativeName` function-call accessor, returns that setter's
     * native name (e.g. `SetAcceptsFocus`); else `null`. The write-side analog of
     * [ownerInheritedPropertyNativeName]: a bare assignment `acceptsfocus = true` to such an inherited
     * property must emit a setter CALL (`this.SetAcceptsFocus(true)`), not `this.BAcceptsFocus() = true`
     * (assigning to the getter call). A plain inherited field returns `null` here → a normal `this.x = v`.
     */
    fun ownerInheritedPropertySetterCall(name: String): String? {
        val owner = getOwnerClass() ?: return null
        if (owner.body
                ?.declarations
                ?.filterIsInstance<KtProperty>()
                ?.any { it.name == name } == true
        ) {
            return null
        }
        val getterNames = jvmGetterNameCandidates(name)
        val setterNames = jvmSetterNameCandidates(name)
        for (cls in owner.collectClasspathSupertypes { resolveSourceSymbol(it) as? KtClassOrObject }) {
            // A `@set:NativeName` accessor lands the annotation on the setter METHOD → a setter call.
            cls.methods
                .firstOrNull { it.name in setterNames }
                ?.nativeName()
                ?.let { return it }
            // Property exists on this supertype but has no @set:NativeName setter → a plain field write.
            val hasProperty =
                cls.methods.any { it.name in getterNames } || cls.fields.any { it.name == name }
            if (hasProperty) return null
        }
        return null
    }

    /**
     * Renders a bare reference to an inherited member property (see [ownerInheritedPropertyNativeName])
     * qualified with the implicit instance receiver. [nativeName] is either a plain field name (`"visible"`)
     * or a getter-call form (`"GetCaster()"`, ending in `()`) for a `@get:NativeName` accessor. Language
     * modules override to add the receiver: JS `this.visible` / `this.GetCaster()` (the call form already
     * carries its parens), Lua `self.visible` / `self:GetCaster()`. The default leaves it bare — correct for
     * C++, where an unqualified member read/call resolves through the implicit `this`.
     */
    fun transpileImplicitReceiverMemberProperty(
        nativeName: String,
        context: TranspilerContext,
    ): String = nativeName

    /**
     * Decides whether a call to stdlib-helper-eligible [funcName] on [receiver] should route through a
     * collection helper (e.g. Lua's `ktox_add`) rather than a plain method call.
     *
     * Most stdlib helper names (`filter`, `map`, string ops, …) are not plausible user-method names, so
     * they always route to the helper. The in-place mutators ([KotlinMetadata.MUTABLE_COLLECTION_FUNCTIONS]
     * — `add`, `remove`, `clear`, …) are the ambiguous ones. They route to a normal method call ONLY
     * when the receiver resolves to a KNOWN non-collection type (a user class, e.g. `tracker.add(x)`);
     * a known collection type AND any receiver whose type can't be resolved both default to the helper.
     * The unresolved-default is critical: a collection with an inferred type (`val xs = mutableListOf()`,
     * a class property, etc.) often doesn't resolve to a `MutableList` name, and emitting `xs:add()` for
     * a plain Lua table would crash ("attempt to call method 'add'").
     */
    fun routesToCollectionHelper(
        receiver: org.jetbrains.kotlin.psi.KtExpression?,
        funcName: String,
        call: org.jetbrains.kotlin.psi.KtCallExpression? = null,
    ): Boolean {
        val ambiguous =
            funcName in KotlinMetadata.MUTABLE_COLLECTION_FUNCTIONS ||
                funcName == "get" || funcName == "put"
        if (!ambiguous) return true
        // The frontend's answer first: a `get` it bound to a list's, an array's or a string's (core's
        // INDEXED_GET_CALL), or a receiver it typed as a map (MAP_TYPED_VALUE) - a receiver the name walk below
        // cannot type (a property with a getter) read as a program class and called a member of a table.
        if (funcName == "get" && call?.getUserData(KtoxLoweringPass.INDEXED_GET_CALL) == true) return true
        if ((funcName == "get" || funcName == "put") && receiver?.getUserData(KtoxLoweringPass.MAP_TYPED_VALUE) == true) return true
        // A collection read or changed through an interface of the standard library is one, whatever its type is
        // written as (core's stamps; `destination: C` where `C : MutableCollection<in T>`).
        if (receiver?.getUserData(KtoxLoweringPass.EITHER_COLLECTION_TARGET) == true ||
            receiver?.getUserData(KtoxLoweringPass.EITHER_COLLECTION_VALUE) == true
        ) {
            return true
        }
        // Resolve the receiver's TYPE, not getReceiverFqn — for a bare name receiver getReceiverFqn
        // falls back to the variable NAME when the type is unknown, which would misread an inferred-type
        // collection (`val xs = mutableListOf<…>()`, a class property, …) as a user type and emit
        // `xs:add()` (a crash — Lua tables have no methods). An unresolved type → collection helper.
        val typeName =
            when (receiver) {
                is org.jetbrains.kotlin.psi.KtNameReferenceExpression ->
                    receiver
                        .resolveLocalVariableType(receiver.getReferencedName())
                        // A type parameter's name says nothing; the frontend answers with what bounds it.
                        ?.let { written -> if (written.namesATypeParameterAt(receiver)) KtoxAnalysis.typeFqnOf(receiver) ?: written else written }
                else -> getReceiverFqn(receiver)
            }
        val simple =
            typeName
                ?.substringAfterLast('.')
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.trim()
        // `get` is the most collision-prone name of all (user classes, panel operators, …): route it
        // ONLY when the receiver POSITIVELY resolves to a map type. `put` is map-specific enough to
        // share the mutators' unresolved-defaults-to-helper rule below.
        if (funcName == "get") {
            return simple != null &&
                (simple in MAP_RECEIVER_TYPE_NAMES || simple in LIST_RECEIVER_TYPE_NAMES)
        }
        if (simple == null) return true
        // The name written for the type may be a type parameter's: the frontend answers with the container it is
        // bounded by (`M : MutableMap<in K, in V>` is a map).
        val bound =
            receiver
                ?.let { KtoxAnalysis.typeFqnOf(it) }
                ?.substringAfterLast('.')
                ?.trimEnd('?')
                ?.takeIf { it != simple && it in KotlinMetadata.STDLIB_DISPATCH_TYPES }
        if (funcName == "put") {
            return simple in MAP_RECEIVER_TYPE_NAMES || bound in MAP_RECEIVER_TYPE_NAMES
        }
        if (bound != null) return true
        // A collection type name, OR a collection-factory function name: resolveTypeFromProperty reports
        // a `val xs = mutableListOf<…>()` property's "type" as the callee `mutableListOf`, so treat the
        // collection constructors as collections too. A real non-collection type name (a user class) is
        // the method-call case.
        return simple in KotlinMetadata.STDLIB_DISPATCH_TYPES ||
            simple in KotlinMetadata.LIST_CONSTRUCTORS ||
            simple in KotlinMetadata.MAP_CONSTRUCTORS
    }

    /**
     * Returns the `@ReplaceReferencesWithLiteral` map for the file being transpiled.
     *
     * Core uses this inside the default [transpileName] to check whether a bare name
     * reference should be substituted with an inline literal string.  Language modules
     * expose their file-level map here; the default returns an empty map (no substitutions).
     *
     * Language modules must override this to return the map from their file transpiler
     * (e.g. `fileTranspiler.replaceReferencesMap`).
     */
    fun getReplaceReferencesMap(): Map<String, String> = emptyMap()

    /**
     * Returns the [KtFile] currently being transpiled, used by core's classpath fallback
     * inside [transpileName] when resolving `@NativeName` on compiled top-level properties.
     *
     * The default returns `null` (disables the classpath fallback).  Language modules must
     * override this to return their file transpiler's `file`.
     */
    fun getSourceFile(): KtFile? = null

    /**
     * Resolves the Kotlin identifier [name] to its [KtNamedDeclaration] in the current
     * source set by delegating to [KtFileTranspiler.resolveSymbol].
     *
     * Core uses the returned declaration inside [transpileName] to extract any `@NativeName`
     * annotation before passing the resolved name to [transpileResolvedName].
     *
     * The default returns `null` (no source lookup).  Language modules must override this
     * to forward the call to their file transpiler.
     */
    /**
     * The emission-free resolution context for the current source set, or null when the transpiler has
     * no file context. Language modules override this ONCE (returning their file transpiler's
     * [KtoxResolution]) — they never implement resolution themselves.
     */
    fun resolution(): KtoxResolution? = null

    /**
     * The call's arguments in DECLARATION order, one entry per parameter, null where the call omitted
     * a slot — the positions a language module renders from.
     *
     * Core owns this mapping ([KtArgumentReorderer]). Anything emitting its own call shape — a
     * language module, or a plugin's class transpiler — must ASK for it rather than walk
     * `call.valueArguments`, which is SOURCE order: one skipped defaulted parameter shifts every
     * later argument a slot left, and what comes out is valid target code binding the wrong values
     * (pocket2 KTOX-ISSUES #240: `UnitCard(parent, opts = ...)` put the options in the id's slot).
     *
     * Null when the transpiler has no file context to resolve the callee against; language modules
     * override this ONCE, forwarding their file transpiler.
     */
    fun orderedArguments(call: KtCallExpression): List<KtExpression?>? = null

    fun resolveSourceSymbol(name: String): KtNamedDeclaration? = resolution()?.resolveSymbol(name)

    /**
     * All source-set declarations with simple [name] — used to pick the right OVERLOAD of a source-defined
     * `@NativeName` function by argument types. The default returns empty; language modules forward to their
     * file transpiler's `resolveSymbols`.
     */
    fun resolveSourceSymbols(name: String): List<KtNamedDeclaration> = resolution()?.resolveSymbols(name) ?: emptyList()

    /**
     * The source `object` an indexed receiver names, when that object declares operator
     * [op] — `Registry[k]` / `Registry[k] = v` must route through the declared operator;
     * raw bracket syntax on the object's own table/instance silently bypasses it (#160:
     * BattleListenerRegistry writes landed on the object table while `get` read the
     * backing map — every lookup missed). Both the QUALIFIED receiver (`Registry[k]` from
     * outside) and the object's own `this[k]` resolve here: `this` inside the declaring
     * object is the same table, and missing it left an unroutable raw index that reads nil
     * forever (#171). Null when the receiver is not that shape (locals shadow; class
     * instances resolve via the type-based operator routing).
     */
    fun objectIndexOperatorTarget(
        arrayExpr: KtExpression?,
        op: String,
    ): KtObjectDeclaration? {
        val obj =
            when (arrayExpr) {
                is KtThisExpression -> arrayExpr.getStrictParentOfType<KtClassOrObject>() as? KtObjectDeclaration
                is KtNameReferenceExpression -> {
                    val name = arrayExpr.getReferencedName()
                    if (arrayExpr.isShadowedByLocalBinding(name)) {
                        null
                    } else {
                        resolveSourceSymbols(name).filterIsInstance<KtObjectDeclaration>().firstOrNull()
                    }
                }

                else -> null
            } ?: return null
        val declares =
            obj.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == op && it.hasModifier(KtTokens.OPERATOR_KEYWORD) } == true
        return obj.takeIf { declares }
    }

    /**
     * The source symbol named [name] to use for a member access `receiver.name`, where [receiverFqn] is the
     * receiver's type. Since [resolveSourceSymbol] matches purely by NAME, a same-named member from an
     * UNRELATED type can be returned — e.g. `spec.unitName` on a plain data class `Spec` picking up an
     * `Entity.unitName @get:NativeName("GetUnitName")`. When several source symbols share the name, this
     * prefers the one whose enclosing class matches [receiverFqn]; otherwise it falls back to the first
     * (the historic behaviour, correct when the name is unambiguous or the receiver type is a `val`'s fqn).
     */
    fun resolveSourceSymbolForReceiver(
        name: String,
        receiverFqn: String?,
    ): KtNamedDeclaration? {
        // A null RESULT is meaningful (a resolvable classpath receiver with no source member → never
        // borrow an unrelated source symbol) — only a missing CONTEXT falls back to the name lookup.
        val resolution = resolution() ?: return resolveSourceSymbol(name)
        return resolution.resolveSymbolForReceiver(name, receiverFqn)
    }

    /**
     * Formats a `@ReplaceReferencesWithLiteral` value as an inline literal in the target
     * language.
     *
     * Core calls this inside [transpileName] after confirming that [literal] is the
     * registered replacement for the current name.  The default returns [literal] unchanged
     * (suitable for languages where the literal is used verbatim, e.g. C++).  Language
     * modules that need different formatting (e.g. Lua wraps it in double quotes to produce
     * a Lua string literal) override this method.
     *
     * @param literal  The raw replacement string from the annotation (e.g. `"demo_stop"`).
     */
    fun renderReplacementLiteral(literal: String): String = literal

    /**
     * Renders a bare name reference after core has resolved any `@NativeName` annotation
     * and `@ReplaceReferencesWithLiteral` substitution.
     *
     * This is the language-specific hook that language modules implement to add qualifiers
     * or apply stdlib remappings.  Common use cases:
     * - **Lua**: add `self.` prefix when [resolvedName] refers to a bare class-member
     *   property, and apply stdlib constant mappings (e.g. `PI` → `ktox_math.PI`).
     * - **C++**: no qualification needed for bare names; the default return is correct.
     *
     * [resolvedName] is already the final target-language name after `@NativeName`
     * resolution.  Language modules must not call `resolveNativeName` or inspect
     * `@NativeName` again — core has already done that.
     *
     * The default returns [resolvedName] unchanged.
     *
     * @param expression   The original PSI expression (available for context, e.g. position
     *                     in the tree needed by Lua's shadow-walk to detect member access).
     * @param resolvedName The name to render (after `@NativeName` resolution).
     */
    fun transpileResolvedName(
        expression: KtNameReferenceExpression,
        resolvedName: String,
        context: TranspilerContext,
    ): String = resolvedName

    /**
     * Renders a bare (implicit-receiver) property read whose getter is a function call due to
     * `@get:NativeName`.
     *
     * Called by core from [transpileName] when a bare name refers to a class-member property
     * (or inherited constructor parameter) carrying `@get:NativeName`, and that name is not
     * shadowed by a closer local binding.  Language modules override this to add the appropriate
     * implicit receiver:
     * - JS:   `"this.${access.name}()"`
     * - Lua:  `"self:${access.name}()"`
     * - C++:  `"this->${access.name}()"`
     *
     * The default returns the bare call form `"${access.name}()"` (no receiver prefix), which
     * is only correct for top-level or free-function contexts.  **All language modules that
     * generate class-aware output must override this method** to add the implicit receiver
     * appropriate to their target language.
     */
    fun transpileBarePropertyFunctionRead(
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = "${access.name}()"

    /**
     * Renders a bare read of a property [owner] declares - a COMPANION or a named OBJECT - whose read is an accessor call
     * ([access]: `val x by lazy { }`, a custom getter): the call on the owner, whatever the implicit receiver at the read
     * is. Inside an instance method that receiver is the instance, which carries no companion member.
     */
    fun transpileStaticPropertyFunctionRead(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = transpileBarePropertyFunctionRead(expression, access, context)

    /** The write twin of [transpileStaticPropertyFunctionRead]: [setter] called on [owner] with [rhsStr]. */
    fun transpileStaticPropertyFunctionAssignment(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = transpileBareMemberPropertyFunctionAssignment(leftExpr, setter, rhsStr, context)

    /**
     * The COMPANION or named OBJECT that declares [declaration] as a member property - the owner a bare accessor call on it
     * goes to - or null for anything else (a class member, an object EXPRESSION's, which is an instance).
     */
    fun staticAccessorOwnerOf(declaration: KtNamedDeclaration): org.jetbrains.kotlin.psi.KtObjectDeclaration? {
        val property = declaration as? KtProperty ?: return null
        val owner = (property.parent as? org.jetbrains.kotlin.psi.KtClassBody)?.parent as? org.jetbrains.kotlin.psi.KtObjectDeclaration
        return owner?.takeUnless { it.isObjectLiteral() }
    }

    /**
     * Renders a bare (implicit-receiver) property assignment whose setter is a function call
     * due to `@set:NativeName`.
     *
     * Called by core from [transpileBinary] for both simple assignments (`=`) and compound
     * assignments (`+=`, `-=`, etc.).  For compound assignments the [rhsStr] is the
     * already-computed new-value expression (produced by [computeCompoundAssignNewValue]).
     * Language modules override this to add the appropriate implicit receiver:
     * - JS:   `"this.${setter.name}($rhsStr)"`
     * - Lua:  `"self:${setter.name}($rhsStr)"`
     * - C++:  `"this->${setter.name}($rhsStr)"`
     *
     * The default returns the bare call form `"${setter.name}($rhsStr)"` (no receiver prefix).
     */
    fun transpileBareMemberPropertyFunctionAssignment(
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "${setter.name}($rhsStr)"

    /**
     * Computes the new value expression for a compound assignment (e.g. `+=`, `-=`).
     *
     * Used by [transpileBinary] for bare-name compound assignments that go through a
     * function-call setter.  Language modules override this to handle target-specific
     * operator semantics (e.g. Lua uses `..` for string concatenation and ktox helpers
     * for map/list `+=`).
     *
     * The [getterExpr] is already the fully-rendered getter call string (e.g. `"this.GetHealth()"`).
     *
     * The default handles simple arithmetic: PLUSEQ→`+`, MINUSEQ→`-`, MULTEQ→`*`,
     * DIVEQ→`/`, PERCEQ→`%`, and falls back to stripping the trailing `=` from the token.
     */
    fun computeCompoundAssignNewValue(
        getterExpr: String,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String {
        val rhsStr = asExpression(rhs, context)
        val op =
            when (token) {
                KtTokens.PLUSEQ -> "+"
                KtTokens.MINUSEQ -> "-"
                KtTokens.MULTEQ -> "*"
                KtTokens.DIVEQ -> "/"
                KtTokens.PERCEQ -> "%"
                else -> token.toString().removeSuffix("=")
            }
        return "$getterExpr $op $rhsStr"
    }

    /**
     * Returns the target-language assignment statement for assigning [rhs] to a
     * non-local member property with resolved name [nativePropName] on the implicit
     * receiver, from within the class body (init block, method, etc.).
     *
     * Called by language-module binary-expression transpilers after the core utility
     * [asMemberPropertyAssignment] confirms that the left side of a bare `=` assignment
     * refers to a class member property.  Language modules override this to qualify the
     * property with the appropriate implicit receiver:
     * - Lua:   `"self.$nativePropName = $rhs"`
     * - C++:   `"this->$nativePropName = $rhs"` (or unqualified `"$nativePropName = $rhs"`)
     *
     * The default returns the unqualified form `"$nativePropName = $rhs"`.
     */
    fun transpileMemberPropertyAssignment(
        nativePropName: String,
        rhs: String,
        context: TranspilerContext,
    ): String = "$nativePropName = $rhs"

    /**
     * A plain field write to a qualified property (`receiver.prop = rhs`) — the fallback used by
     * [transpileBinary] when an assignment's property has no function-call setter but its read WOULD be a
     * getter call, so `receiver.Getter() = rhs` would be emitted (invalid). Both [receiver] and [rhs] are
     * already-rendered target expressions. The default uses `.`-member syntax (valid for Lua and JS);
     * languages with different member syntax override it.
     */
    fun transpileQualifiedFieldAssignment(
        receiver: String,
        propName: String,
        rhs: String,
        context: TranspilerContext,
    ): String = "$receiver.$propName = $rhs"

    /**
     * Renders an access to a property's BACKING FIELD — Kotlin's `field`, which the lowering rewrote to
     * `this.<storage>` and stamped [KtoxLoweringPass.BACKING_FIELD_REF] with the storage name. Used for
     * the read and, through it, for the write: the assignment path renders its LHS with this and never
     * resolves a setter, because a backing-field write routed through the property's own setter is the
     * accessor calling itself.
     *
     * The default is the dynamic targets' answer — the field lives on the instance, so `self.quantity` /
     * `this.quantity`. C++ overrides it: there the storage is a slot of its own beside the accessor
     * methods, because the property NAME is taken by the getter.
     */
    fun transpileBackingFieldAccess(
        receiver: String,
        storage: String,
    ): String = "$receiver.$storage"

    /**
     * Transpiles a `this` expression.
     * Example: `this`
     */
    fun transpileThis(
        e: KtThisExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a dot-qualified expression.
     *
     * The default implementation intercepts property reads whose getter has a `@NativeName`
     * annotation (or an equivalent classpath-resolved accessor), so that every language module
     * gets correct `@NativeName` handling **for free** without needing to know anything about
     * `@NativeName`.  The interception calls [resolveQualifiedPropertyAccess]; if the result is
     * a function-call accessor, it delegates to [transpileQualifiedPropertyRead] for rendering.
     *
     * For all other cases (method calls, non-NativeName property reads, extension functions,
     * stdlib remappings, etc.) the default falls through to [transpileDotFallback], which
     * language modules implement with their language-specific logic.
     *
     * Example: `obj.method()`
     */
    fun transpileDot(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String {
        superMemberOf(e)?.let { return transpileSuperMember(e, it, context) }
        e.getUserData(KtoxLoweringPass.NUMERIC_CONSTANT)?.let { return numericTypeConstant(it, e) }
        // The runtime's primitive (core's RUNTIME_PRIMITIVE on the call): the target's own, never the JVM class named.
        (e.selectorExpression as? KtCallExpression)?.let { call ->
            call.getUserData(KtoxLoweringPass.RUNTIME_PRIMITIVE)?.let { return transpileRuntimePrimitive(it, call, context) }
        }
        transpileResolvedMemberRead(e, context)?.let { return it }
        return transpileDotFallback(e, context)
    }

    /**
     * Hook for a call the Kotlin-written runtime makes to a conversion no Kotlin writes ([KtoxLoweringPass.RUNTIME_PRIMITIVE],
     * `parseDecimalDouble`): the target's own. A target that keeps its own parser never reaches one; a target that
     * takes the runtime's grammar renders it, and one that has not decided how says so instead of naming a JVM class.
     */
    open fun transpileRuntimePrimitive(
        name: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: the runtime primitive `$name` (${KtoxUnsupportedException.locationOf(call)}) has no rendering in this target.",
        )

    /**
     * Hook for kotlin.random's default Random named as a VALUE ([KtoxLoweringPass.DEFAULT_RANDOM]): the target's default
     * Random object, whose members are a seeded Random's. Null where the target has none, which renders the name.
     */
    open fun defaultRandomValue(element: KtExpression): String? = null

    /**
     * Hook for a numeric type's CONSTANT ([KtoxLoweringPass.NUMERIC_CONSTANT]): writes the value core resolved.
     *
     * The default writes the value as core holds it, which every plain number already is. A value no literal writes -
     * a NaN, an infinity, a Char's bounds - reaches the language as a sentinel, and a language that has not decided
     * how to write one says so instead of emitting the sentinel.
     */
    open fun numericTypeConstant(
        constant: NumericTypeConstant,
        element: KtExpression,
    ): String =
        if (!constant.isSentinel) {
            constant.value
        } else {
            throw KtoxUnsupportedException(
                "ktox: `${constant.typeName}.${constant.constantName}` has no spelling in this target - " +
                    KtoxUnsupportedException.locationOf(element),
            )
        }

    /**
     * The SUPERCLASS a `super.member` access reaches through, or null when this is not one.
     *
     * The name is the one the class emission gives that type — a class is a table in lua and a
     * constructor function in JS, both keyed by the declared simple name — so a super call can be
     * rendered as an explicit dispatch through it.
     */
    private fun superMemberOf(e: KtDotQualifiedExpression): String? {
        val superExpression = e.receiverExpression as? KtSuperExpression ?: return null
        // `super<Base>.member` names its own target; unqualified `super` means the SUPERCLASS, so the
        // entry carrying the constructor call wins over any interface listed beside it.
        superExpression.superTypeQualifier?.let { return simpleSuperTypeName(it.text) }
        val entries = getOwnerClass()?.superTypeListEntries ?: return null
        val named = { entry: KtSuperTypeListEntry -> entry.typeReference?.text?.let(::simpleSuperTypeName) }
        // Kotlin's unqualified `super` names the supertype that DECLARES the member, which is not the superclass when an
        // interface beside it does (`super.shade` read Shape's, which has none): the declaration the frontend bound the
        // member to says which, when its class is listed here.
        val selector = e.selectorExpression
        val memberRef =
            (selector as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression ?: selector as? KtNameReferenceExpression
        memberRef
            ?.let { KtoxAnalysis.declarationOfReference(it) }
            ?.let { org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil.getParentOfType(it, KtClassOrObject::class.java, false) }
            ?.name
            ?.let { declaring -> if (entries.any { named(it) == declaring }) return declaring }
        return entries.filterIsInstance<KtSuperTypeCallEntry>().firstNotNullOfOrNull(named)
            ?: entries.firstNotNullOfOrNull(named)
    }

    private fun simpleSuperTypeName(text: String): String = text.substringBefore("(").substringBefore("<").trim()

    /**
     * Renders `super.member(...)` / `super.member` by dispatching explicitly through [superClass].
     *
     * Core resolves WHICH class and WHICH member — including its `@NativeName` — and the language
     * renders the dispatch, because how you reach a base implementation is exactly a language
     * question: lua calls the base table's function with an explicit self, JS goes through the
     * prototype.
     *
     * Rejected outright before this existed, which forced every override that extends a base hook to
     * be written as a pair of methods with the shared half in a protected helper.
     */
    private fun transpileSuperMember(
        e: KtDotQualifiedExpression,
        superClass: String,
        context: TranspilerContext,
    ): String {
        val selector = e.selectorExpression
        val call = selector as? KtCallExpression
        val name =
            (call?.calleeExpression as? KtNameReferenceExpression ?: selector as? KtNameReferenceExpression)
                ?.getReferencedName()
                ?: throw KtoxUnsupportedException.forElement(e)
        val emitted = superMemberEmittedName(name)
        if (call == null) {
            // A property with a getter BODY is that getter, dispatched through the base as a call is
            // (`Shape.getLabel(self)`, `Shape.prototype.getLabel.call(this)`, `Shape::getLabel()`); a plain property
            // is the storage the instance holds.
            val property =
                (selector as? KtNameReferenceExpression)?.let { KtoxAnalysis.declarationOfReference(it) }
                    as? org.jetbrains.kotlin.psi.KtProperty
            if (property != null && property.getter?.bodyExpression != null) {
                val getter = property.declaredNativeName("get") ?: "get${name.replaceFirstChar { it.uppercaseChar() }}"
                return transpileSuperCall(superClass, getter, "", context)
            }
            return transpileSuperPropertyRead(superClass, emitted, e, context)
        }
        val args =
            call.valueArguments
                .mapNotNull { it.getArgumentExpression() }
                .joinToString(", ") { asExpression(it, context) }
        return transpileSuperCall(superClass, emitted, args, context)
    }

    /**
     * The name the base member was EMITTED under — an engine hook reached through `super` is
     * `OnSpellStart`, not `onSpellStart`.
     *
     * The rename lowering keys on the receiver's resolvable type and `super` has none, so it leaves the
     * callee alone; this applies the DECLARATION emitter's own rule instead, to whichever declaration in
     * scope names the member. An override in this class answers for it (the override and the base share
     * one emitted name by definition), and where there is none the inherited-member resolution does.
     */
    private fun superMemberEmittedName(member: String): String {
        val owner = getOwnerClass() ?: return member
        val own =
            owner.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.firstOrNull { it.name == member }
        own?.declaredNativeName()?.let { return it }
        own?.resolveInheritedNativeName { fqn -> resolveSourceSymbol(fqn) as? KtClassOrObject }?.let { return it }
        sourceSupertypeNativeName(owner, member, depth = 0)?.let { return it }
        return ownerInheritedFunctionNativeName(member) ?: member
    }

    /**
     * The `@NativeName` a SOURCE supertype puts on its declaration of [member]. An override that carries
     * none is a relay, so the walk continues past it rather than answering with the Kotlin name.
     */
    private fun sourceSupertypeNativeName(
        owner: KtClassOrObject,
        member: String,
        depth: Int,
    ): String? {
        if (depth > 8) return null
        for (entry in owner.superTypeListEntries) {
            val typeName = entry.typeReference?.typeElement?.text?.substringBefore('<')?.trim() ?: continue
            val declaration = resolveSourceSymbol(typeName) as? KtClassOrObject ?: continue
            declaration.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.firstOrNull { it.name == member }
                ?.declaredNativeName()
                ?.let { return it }
            sourceSupertypeNativeName(declaration, member, depth + 1)?.let { return it }
        }
        return null
    }

    /**
     * Renders `holder::field.isInitialized` on a lateinit property: whether [holder]'s [field] has been assigned. The
     * default is the dynamic targets' test against their missing value; [receiver] is the holder's expression (null
     * for the bare `::field`, whose holder is `this`).
     */
    open fun transpileLateinitCheck(
        holder: String,
        field: String,
        receiver: KtExpression?,
    ): String = "($holder.$field != null)"

    /**
     * Renders a READ of a lateinit property (core's LATEINIT_READ; [name] is the property's Kotlin name): [rendered],
     * checked for having been assigned, throwing Kotlin's UninitializedPropertyAccessException with Kotlin's message
     * otherwise. The default is the dynamic targets' runtime helper over their missing value.
     */
    open fun transpileLateinitRead(
        rendered: String,
        name: String,
    ): String = "ktox_lateinit($rendered, \"$name\")"

    /**
     * Renders a call to [superClass]'s [member]. The default REJECTS: a language that cannot reach a
     * base implementation must say so rather than emit a plain self-call, which would recurse forever.
     */
    open fun transpileSuperCall(
        superClass: String,
        member: String,
        args: String,
        context: TranspilerContext,
    ): String = throw KtoxUnsupportedException("ktox: `super.$member(...)` has no rendering in this target")

    /**
     * Renders a read of [superClass]'s PLAIN [member] - one without a getter body (a bodied getter is dispatched as a
     * super CALL of the getter, on every target). Rejects by default: a base property's storage is only reachable where
     * the target scopes storage by class, and both lua and JS keep fields on the instance, where an override that
     * stores its own value shares the slot and the base's value is gone.
     */
    open fun transpileSuperPropertyRead(
        superClass: String,
        member: String,
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String = throw KtoxUnsupportedException("ktox: `super.$member` reads a base property, which has no rendering in this target")

    /**
     * CORE-owned resolution of a member READ `receiver.prop` / `receiver?.prop`. Core resolves the
     * receiver's type and the member (enum entry, value-class identity, `@NativeName` accessor, custom
     * getter body, field rename) and PUSHES the finished result into the language's emit hooks — the
     * language only formats; it never resolves and never sees `@NativeName`. Returns `null` when nothing
     * resolves specially (a plain member): the language fallback then applies its stdlib mappings and
     * plain field syntax.
     */
    fun transpileResolvedMemberRead(
        e: KtQualifiedExpression,
        context: TranspilerContext,
    ): String? {
        // CLASSIFICATION tags stamped by the lowering pass — resolution already happened, once.
        e.getUserData(KtoxLoweringPass.BACKING_FIELD_REF)?.let { storage ->
            return transpileBackingFieldAccess(asExpression(e.receiverExpression, context), storage)
        }
        e.getUserData(KtoxLoweringPass.ENUM_ENTRY)?.let { (classNative, entryNative) ->
            return transpileEnumEntryReference(classNative, entryNative)
        }
        e.getUserData(KtoxLoweringPass.ENUM_VALUE)?.let { literal ->
            return literal
        }
        if (e.getUserData(KtoxLoweringPass.IDENTITY) == true) {
            return asExpression(e.receiverExpression, context)
        }
        // `this::x.isInitialized` on a lateinit property (core's LATEINIT_CHECK): each target tests its own storage.
        e.getUserData(KtoxLoweringPass.LATEINIT_CHECK)?.let { field ->
            val reference = e.receiverExpression as? org.jetbrains.kotlin.psi.KtCallableReferenceExpression
            val holder =
                reference?.receiverExpression?.let { asExpression(it, context) }
                    ?: asExpression(org.jetbrains.kotlin.psi.KtPsiFactory(e.project).createExpression("this"), context)
            return transpileLateinitCheck(holder, field, reference?.receiverExpression)
        }
        // The lowering classified this read as the STANDARD LIBRARY's (or a runtime class's) member: no program
        // declaration can add a member to that receiver, so the by-name accessor resolution below has nothing to
        // find. It found the enclosing class's own `val size get() = items.size` for the `items.size` inside it,
        // and rendered the list's size as a call to that getter.
        if (e.getUserData(KtoxLoweringPass.STDLIB_ELIGIBLE) == true || e.getUserData(KtoxLoweringPass.RUNTIME_CLASS_MEMBER) == true) {
            return null
        }
        val selector = e.selectorExpression as? KtNameReferenceExpression ?: return null
        val propName = selector.getReferencedName()
        val receiverExpr = e.receiverExpression
        // 1. Enum-constant access (`Team.BAD`, or `.value` on one) → a target-language CONSTANT.
        //    Core resolves both native names; the language formats (bare global vs class-qualified).
        //    (Resolution fallback for trees the lowering did not process — e.g. no classpath context.)
        resolveQualifiedEnumEntry(receiverExpr, propName)?.let { (classNative, entryNative) ->
            getReceiverFqn(receiverExpr)?.let { fqn ->
                enumEntryReplacementLiteral(fqn, propName)?.let { return it }
            }
            return transpileEnumEntryReference(classNative, entryNative)
        }
        val receiverFqn = getReceiverFqn(receiverExpr)
        // 2. A value class is erased to its underlying value: reading that single property is the identity.
        //    Source-aware (a source `value class` erases like a compiled one; KTOX-ISSUES #44).
        val underlying =
            receiverFqn?.let { fqn ->
                resolution()?.resolveValueClassUnderlyingProperty(fqn) ?: valueClassUnderlyingProperty(fqn)
            }
        if (underlying == propName) {
            return asExpression(receiverExpr, context)
        }
        // 3. `.value` off a bare-global enum constant: the numeric literal when it resolves
        //    (a VM global is only equal to it where the VM defines one), else the identity.
        if (propName == "value" && receiverFqn != null && isBareGlobalEnum(receiverFqn)) {
            val entryName =
                (receiverExpr as? KtQualifiedExpression)?.selectorExpression?.text
            enumEntryNumericValue(receiverFqn, entryName ?: "")?.let { return it }
            return asExpression(receiverExpr, context)
        }
        // 4. Member accessor / rename, resolved against the RECEIVER's type.
        val access = resolveMemberPropertyAccess(receiverExpr, propName, isSetter = false)
        if (access.isFunctionCall) return transpileQualifiedPropertyRead(e, access, context)
        if (access.name != propName) return transpileQualifiedFieldRead(e, access.name, context)
        return null
    }

    /**
     * Resolves `receiver.prop` as an ENUM-ENTRY access — `EnumType.ENTRY` or `EnumType.ENTRY.value` —
     * returning the enum class's `@NativeName` (null when the class carries none) and the entry's
     * `@NativeName`. Returns `null` when it is not an enum-entry access.
     */
    fun resolveQualifiedEnumEntry(
        receiverExpr: KtExpression?,
        propName: String,
    ): Pair<String?, String>? {
        fun resolve(
            enumFqn: String,
            entry: String,
        ): Pair<String?, String>? {
            // The HOST's enum only: a program's enum renames the entry's VALUE, and the table ktox emits for it has
            // members named by the Kotlin entry names - so reading the rename as a member name emitted one thing
            // from source and another from a jar, for the same Kotlin.
            if (!isHostDeclaredEnum(enumFqn)) return null
            return resolveEnumEntryNativeName(enumFqn, entry)?.let { entryNative ->
                resolveEnumClassNativeName(enumFqn) to entryNative
            }
        }
        getReceiverFqn(receiverExpr)?.let { fqn -> resolve(fqn, propName)?.let { return it } }
        // `.value` on an enum entry (`EnumType.ENTRY.value`) is the same constant.
        if (propName == "value" && receiverExpr is KtDotQualifiedExpression) {
            val innerEntry =
                (receiverExpr.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
            val innerFqn = getReceiverFqn(receiverExpr.receiverExpression)
            if (innerEntry != null && innerFqn != null) {
                resolve(innerFqn, innerEntry)?.let { return it }
            }
        }
        return null
    }

    /**
     * Emits a resolved enum-entry constant. Core has already resolved both native names; the language
     * only picks its constant convention. Default: the bare entry global (Lua/C++). JS overrides to
     * qualify by the enum type's object (`EnumType_t.ENTRY`).
     */
    fun transpileEnumEntryReference(
        enumClassNativeName: String?,
        entryNativeName: String,
    ): String = entryNativeName

    /**
     * Emits a resolved member FIELD read whose target-language name differs from the source name (a bare
     * `@NativeName` rename). Core has already resolved [name] against the receiver's type; the language
     * only formats the access (including its null-guard form for `?.`). Default: plain `.` access.
     */
    fun transpileQualifiedFieldRead(
        qualified: KtQualifiedExpression,
        name: String,
        context: TranspilerContext,
    ): String = "${asExpression(qualified.receiverExpression, context)}.$name"

    /**
     * Language-module-specific fallback for dot-qualified expressions that core's member-read
     * interception did not fully resolve. The LOWERED tree's callee leaf already carries the FINAL
     * name — the language implements only its language-specific FORMATTING here (stdlib mappings,
     * scope functions, method-call syntax) and emits the tree name verbatim; it never resolves.
     *
     * Example: `obj.method()`
     */
    fun transpileDotFallback(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a safe dot-qualified expression.
     *
     * The default implementation mirrors [transpileDot]: it intercepts property reads with a
     * `@NativeName` getter and delegates to [transpileQualifiedPropertyRead], falling through to
     * [transpileSafeDotFallback] for all other cases.
     *
     * Example: `obj?.method()`
     */
    fun transpileSafeDot(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String {
        transpileResolvedMemberRead(e, context)?.let { return it }
        return transpileSafeDotFallback(e, context)
    }

    /**
     * Language-module-specific fallback for safe dot-qualified expressions that core's member-read
     * interception did not fully resolve. Mirrors [transpileDotFallback] for the `?.` case — the
     * lowered tree's callee leaf carries the final name; the language only formats, never resolves.
     *
     * Example: `obj?.method()`
     */
    fun transpileSafeDotFallback(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String

    /**
     * Renders a qualified property read whose getter is a function call (e.g. a property
     * annotated with `@get:NativeName("GetFoo")`).
     *
     * Core calls this from the default [transpileDot] / [transpileSafeDot] after
     * [resolveQualifiedPropertyAccess] confirms `isFunctionCall == true`.  Language modules
     * implement the target-language syntax for calling a getter method on a receiver.
     *
     * @param qualified  The qualified expression (`a.prop` or `a?.prop`).
     * @param access     The resolved accessor info (`name` = getter name, `isFunctionCall = true`).
     * @param context    The transpilation context.
     */
    fun transpileQualifiedPropertyRead(
        qualified: KtQualifiedExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a function call expression.
     *
     * The default implementation:
     * 1. First checks [isKnownNonConstructorCall] — implementors can override this to
     *    declare names they know are definitely not constructors (e.g. mapped stdlib functions),
     *    bypassing the heuristic entirely.
     * 2. Checks [isConstructorCall] (BindingContext) to determine whether the call is a
     *    constructor call.
     * 3. For unresolved calls (BindingContext returned no result), applies a structural
     *    heuristic: a simple unqualified name reference whose first character is uppercase
     *    and that has no explicit type arguments is treated as a constructor call.  This
     *    handles third-party or stdlib types that are not on the analysis classpath.
     * 4. For detected constructor calls, looks for an annotation-driven [KtClassTranspiler]
     *    override via [TranspilerContext.findClassTranspilerOverride].  If found, delegates
     *    to [KtClassTranspiler.transpileConstructorCall].
     * 5. Otherwise delegates to [transpileConstructorCall] (for constructors) or
     *    [transpileFunctionCall] (for regular calls).
     *
     * Example: `foo(1, 2)` → [transpileFunctionCall]
     * Example: `MyClass(1, 2)` → [transpileConstructorCall]
     * Example: an engine-class `Foo(1, 2)` → overriding [KtClassTranspiler.transpileConstructorCall]
     */
    fun transpileCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // An `Any()`: an object of its own (core's PLAIN_OBJECT).
        if (e.getUserData(KtoxLoweringPass.PLAIN_OBJECT) == true) return transpilePlainObject(e, context)
        // A `sequence { }` / `iterator { }` builder and its yields: the target's own suspension (core's stamps).
        e.getUserData(KtoxLoweringPass.SEQUENCE_BUILDER)?.let { kind ->
            val block = e.lambdaArguments.single().getLambdaExpression()!!
            return transpileSequenceBuilder(e, kind, block, context)
        }
        e.getUserData(KtoxLoweringPass.SEQUENCE_YIELD)?.let { kind ->
            val value = e.valueArguments.single().getArgumentExpression()!!
            return transpileSequenceYield(e, kind, value, e.getUserData(KtoxLoweringPass.SEQUENCE_YIELD_NESTED) == true, context)
        }
        // The SOURCE callee name (the lowering stamps it when renaming the tree): constructor detection,
        // value-class/typealias unwrapping and class-transpiler overrides are all keyed on source names.
        val callee = e.sourceCalleeName()
        if (isKnownNonConstructorCall(callee)) {
            return transpileFunctionCall(e, context)
        }
        // A call the frontend bound to a function VALUE (core's INVOKES_FUNCTION_VALUE) calls that value, whatever class
        // is named like it: `block()` on a parameter `block: () -> Unit` was the construction of pocket2's move class
        // `block`, by name.
        if (e.getUserData(KtoxLoweringPass.INVOKES_FUNCTION_VALUE) == true) {
            return transpileFunctionCall(e, context)
        }
        // A call the frontend bound to a top-level FUNCTION calls it, whatever its case: the runtime's `Sequence { }`
        // was the construction of the interface it makes, by its name's capital. A class transpiler registered for the
        // name takes every call site of it, its function's too: ktox-dota-lib's `ktFunction(Owner::fn)` is that
        // function's call, and ktox-dota's transpiler lowers it to the KV pair.
        if (e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.topLevelEmission != null &&
            (callee == null || context.findClassTranspilerOverride(callee) == null)
        ) {
            return transpileFunctionCall(e, context)
        }

        // Kotlin scoping: inside a class, a bare call resolves to the class's OWN (or
        // source-inherited) member FUNCTION before any same-named top-level class
        // constructor. A name-first pick here classified `refresh("free")` inside a shop
        // class as a CONSTRUCTION of an unrelated `class refresh` — a silent wrong-object
        // call (pocket2 #73). Only bare calls qualify: a receiver rules the member out.
        if (callee != null &&
            (e.parent as? KtQualifiedExpression)?.selectorExpression !== e &&
            ownerScopeDeclaresMemberFunction(callee)
        ) {
            return transpileFunctionCall(e, context)
        }

        // Try resolution first to avoid heuristic mistakes
        val resolved = callee?.let { resolveSourceSymbol(it) }
        val isConstructor =
            when (resolved) {
                is KtClass -> {
                    true
                }

                is KtConstructor<*> -> {
                    true
                }

                is KtNamedFunction -> {
                    false
                }

                else -> {
                    // Heuristic fallback for types not on the analysis classpath (e.g. stdlib or
                    // third-party classes). BindingContext returns false when it cannot resolve the
                    // call; a simple unqualified uppercase name with no type args is treated as a
                    // constructor call in that case. A call the lowering classified as a STDLIB
                    // bare call is not a constructor UNLESS its lowering IS one — `TODO()` is
                    // all-uppercase and was emitted as `new TODO()` (#225), while `HashSet()` is
                    // stdlib-eligible AND lowers on the constructor path (to `new Set()`).
                    !(
                        e.isStdlibEligibleCall() &&
                            callee !in KotlinMetadata.COLLECTION_CLASS_CONSTRUCTORS
                    ) &&
                        (
                            e.isConstructorCall() ||
                                (
                                    callee != null &&
                                        callee.firstOrNull()?.isUpperCase() == true &&
                                        e.typeArguments.isEmpty()
                                )
                        )
                }
            }
        if (!isConstructor) return transpileFunctionCall(e, context)

        // Core: Kotlin value/inline classes and typealiases are transparent wrappers
        // whose single-arg "constructor" call is replaced by the unwrapped argument.
        // e.g. `PlayerID(1)` → `1`  (PlayerID is a value class wrapping Int)
        // Source declarations decide first — a source class is REAL unless it is a value
        // class / fun interface — and only symbols absent from source fall to the classpath.
        if (callee != null && e.valueArguments.size == 1) {
            val file = e.containingFile as? org.jetbrains.kotlin.psi.KtFile
            if (file != null) {
                val unwrap =
                    resolution()?.transparentWrapperVerdict(callee, file)
                        ?: isValueClassOrTypealias(callee, file)
                if (unwrap) {
                    return asExpression(e.valueArguments[0].getArgumentExpression(), context)
                }
            }
        }
        // Zero-arg value-class construction takes the DEFAULT: `Item()` on
        // `value class Item(val value: String = "item")` IS the default expression —
        // the sealed-union idiom's unit-like member (#132). Source-only: bytecode
        // retains no default expressions to recover.
        if (callee != null && e.valueArguments.isEmpty()) {
            val default =
                resolution()
                    ?.resolveSymbols(callee)
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                    ?.firstOrNull { it.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD) }
                    ?.primaryConstructor
                    ?.valueParameters
                    ?.singleOrNull()
                    ?.defaultValue
            if (default != null) {
                return asExpression(default, context)
            }
        }

        if (callee != null) {
            context.findClassTranspilerOverride(callee)?.let {
                return it.transpileConstructorCall(e, context)
            }
        }
        return transpileConstructorCall(e, context)
    }

    /**
     * Returns `true` when the call with [callee] name is definitely NOT a constructor call,
     * regardless of how [transpileCall]'s heuristic would classify it.
     *
     * The default returns `false`.  Implementors override this to exclude names that the
     * heuristic fallback in [transpileCall] might misidentify as constructors — for example,
     * stdlib-mapped functions whose names start with an uppercase letter (e.g. `IEEErem`).
     *
     * [callee] is `null` when the callee is not a simple name reference (e.g. a lambda
     * or complex expression); implementations should return `false` in that case.
     */
    fun isKnownNonConstructorCall(callee: String?): Boolean = false

    /**
     * Transpiles a non-constructor function call expression.
     * Called by [transpileCall] whenever [BindingContext] confirms the call is NOT
     * a constructor call. The lowered tree's callee leaf carries the FINAL name (the lowering
     * renamed it, overload-aware); the language emits the tree name verbatim and never resolves.
     * Example: `foo(1, 2)`
     */
    fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a binary expression.
     * Example: `a + b`
     *
     * Before delegating to the registered [KtBinaryExpressionTranspiler], this default
     * implementation intercepts assignments and compound assignments (`=`, `+=`, `-=`, etc.)
     * whose left-hand side is:
     * 1. A qualified property (`a.prop` / `a?.prop`) with a **function-call setter**
     *    (e.g. `@set:NativeName("SetFoo")`).
     * 2. A bare name that refers to a class-member property (direct or inherited) carrying
     *    `@set:NativeName`, and is not shadowed by a closer local binding.
     *
     * Detection is language-agnostic: core calls [resolveQualifiedPropertyAccess] or
     * [resolvePropertyAccess] depending on the LHS form.
     * Rendering is delegated to [transpileQualifiedPropertyAssignment] /
     * [transpileBareMemberPropertyFunctionAssignment] (for `=`) or
     * [transpileCompoundAssignWithSetter] / [transpileCompoundAssignWithBareSetter]
     * (for `+=` / `-=` / etc.).
     *
     * When the setter is NOT a function call, or none of the above conditions apply,
     * the call falls through to the registered [KtBinaryExpressionTranspiler] as before.
     */
    fun transpileBinary(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val token = e.operationToken
        if (token == KtTokens.EQ || token in COMPOUND_ASSIGN_TOKENS) {
            val leftExpr = e.left
            // Indexed store `m[k] = v`: give the language module first refusal — some runtime
            // container shapes cannot take a bracket write (see transpileIndexedAssignment).
            if (token == KtTokens.EQ && leftExpr is KtArrayAccessExpression) {
                e.right?.let { rhs ->
                    transpileIndexedAssignment(leftExpr, rhs, context)?.let { return it }
                }
            }
            // Safe-qualified LHS (`a?.b = c`) is a CONDITIONAL assignment — "if a != null, a.b = c" —
            // NOT an assignment to a safe-call READ. Handle it before the dot-qualified path below: a
            // safe call as a plain read lowers to a ternary, and `(a != null ? a.b : null) = c` is
            // invalid (JS) / nonsense (lua); and the setter-call path would drop the null guard entirely
            // (`a.SetB(c)`, crashing when a is null). Emit the guarded form instead.
            if (leftExpr is KtSafeQualifiedExpression &&
                leftExpr.selectorExpression is KtNameReferenceExpression
            ) {
                val rhs = e.right ?: return ""
                return transpileSafeQualifiedAssignment(leftExpr, rhs, token, context)
            }
            // A property an ENUM stores for its entries (core's ENUM_PROPERTY_READ) is a slot of the table the read
            // names: the write goes where the read comes from.
            if (leftExpr is KtDotQualifiedExpression && leftExpr.getUserData(KtoxLoweringPass.ENUM_PROPERTY_READ) != null) {
                val rhs = e.right ?: return ""
                val stored = asExpression(leftExpr, context)
                val value =
                    if (token == KtTokens.EQ) asExpression(rhs, context) else computeCompoundAssignNewValue(stored, rhs, token, context)
                return transpileStoredAssignment(stored, value, context)
            }
            if (leftExpr is KtQualifiedExpression &&
                leftExpr.selectorExpression is KtNameReferenceExpression
            ) {
                val setter = resolveQualifiedPropertyAccess(leftExpr, isSetter = true, context)
                if (setter != null && setter.isFunctionCall) {
                    val rhs = e.right ?: return ""
                    return if (token == KtTokens.EQ) {
                        transpileQualifiedPropertyAssignment(leftExpr, setter, rhs, context)
                    } else {
                        val getter =
                            resolveQualifiedPropertyAccess(leftExpr, isSetter = false, context)
                                ?: PropertyAccessInfo(
                                    (leftExpr.selectorExpression as KtNameReferenceExpression)
                                        .getReferencedName(),
                                    isFunctionCall = false,
                                )
                        transpileCompoundAssignWithSetter(leftExpr, getter, setter, rhs, token, context)
                    }
                }
                // No function-call setter resolved, but if the property READ is a function-call getter the
                // LHS is not an lvalue — NEVER emit `receiver.Getter() = value` (invalid in every target).
                // Fall back to a plain field write (valid syntax; correct for a getter-only var). This is
                // reached when the receiver type can't be resolved (e.g. an implicit chained-lambda `it`);
                // assign through a typed local so a @set:NativeName setter resolves properly.
                if (token == KtTokens.EQ &&
                    resolveQualifiedPropertyAccess(leftExpr, isSetter = false, context)?.isFunctionCall ==
                    true
                ) {
                    val rhs = e.right ?: return ""
                    val receiver = asExpression(leftExpr.receiverExpression, context)
                    val propName =
                        (leftExpr.selectorExpression as KtNameReferenceExpression)
                            .getReferencedName()
                    return transpileQualifiedFieldAssignment(
                        receiver,
                        propName,
                        asExpression(rhs, context),
                        context,
                    )
                }
            }

            // Bare-name assignment: handle @set:NativeName on class-member properties and
            // inherited constructor parameters that are not shadowed by a local binding.
            if (leftExpr is KtNameReferenceExpression) {
                val propName = leftExpr.getReferencedName()
                // Owner-chain members first, mirroring transpileName's bare-read path (#155).
                val resolved = resolution()?.resolveSymbolPreferringOwner(propName, getOwnerClass())
                if (resolved != null &&
                    (resolved is KtProperty || resolved is KtParameter) &&
                    !leftExpr.isShadowedByLocalBinding(propName)
                ) {
                    val setter =
                        resolvePropertyAccess(resolved, propName, null, isSetter = true, getSourceFile())
                    if (setter.isFunctionCall) {
                        val rhs = e.right ?: return ""
                        // A TOP-LEVEL property's accessors are free functions — the twin of the
                        // bare-read path above: there is no implicit receiver to call them on, and
                        // asking the language module for one emitted `self:setTop(v)` / `this.setTop(v)`
                        // inside a top-level function, where no receiver exists.
                        if (resolved.parent is KtFile) {
                            return if (token == KtTokens.EQ) {
                                "${setter.name}(${asExpression(rhs, context)})"
                            } else {
                                val getter =
                                    resolvePropertyAccess(resolved, propName, null, isSetter = false, getSourceFile())
                                // A custom setter does not imply a custom GETTER: rendering the
                                // read as `name()` when the getter is the backing field called a
                                // value that is not a function.
                                val getterExpr = if (getter.isFunctionCall) "${getter.name}()" else getter.name
                                val newVal =
                                    computeCompoundAssignNewValue(getterExpr, rhs, token, context)
                                "${setter.name}($newVal)"
                            }
                        }
                        // A companion's or an object's property: the accessor on the OWNER.
                        val staticOwner = staticAccessorOwnerOf(resolved)
                        if (staticOwner != null) {
                            val newValue =
                                if (token == KtTokens.EQ) {
                                    asExpression(rhs, context)
                                } else {
                                    val getter = resolvePropertyAccess(resolved, propName, null, isSetter = false, getSourceFile())
                                    val getterExpr =
                                        if (getter.isFunctionCall) {
                                            transpileStaticPropertyFunctionRead(staticOwner, leftExpr, getter, context)
                                        } else {
                                            transpileImplicitReceiverMemberProperty(getter.name, context)
                                        }
                                    computeCompoundAssignNewValue(getterExpr, rhs, token, context)
                                }
                            return transpileStaticPropertyFunctionAssignment(staticOwner, leftExpr, setter, newValue, context)
                        }
                        return if (token == KtTokens.EQ) {
                            transpileBareMemberPropertyFunctionAssignment(
                                leftExpr,
                                setter,
                                asExpression(rhs, context),
                                context,
                            )
                        } else {
                            val getter =
                                resolvePropertyAccess(
                                    resolved,
                                    propName,
                                    null,
                                    isSetter = false,
                                    getSourceFile(),
                                )
                            // Same split the QUALIFIED compound path makes: only a real accessor
                            // renders as a call. A property with a custom SETTER and the default
                            // getter reads its backing FIELD — the unconditional call form invoked
                            // a plain number live (`pointsAvailable -= 1` crashed addPoint with
                            // "attempt to call method 'pointsAvailable' (a number value)").
                            val getterExpr =
                                if (getter.isFunctionCall) {
                                    transpileBarePropertyFunctionRead(leftExpr, getter, context)
                                } else {
                                    transpileImplicitReceiverMemberProperty(getter.name, context)
                                }
                            val newVal = computeCompoundAssignNewValue(getterExpr, rhs, token, context)
                            transpileBareMemberPropertyFunctionAssignment(leftExpr, setter, newVal, context)
                        }
                    }
                }

                // Inherited @set:NativeName setter-call property (resolved in a compiled supertype, not in
                // source): a bare assignment must emit the setter call, not assign to the getter call.
                if (resolved == null && !leftExpr.isShadowedByLocalBinding(propName)) {
                    ownerInheritedPropertySetterCall(propName)?.let { setterName ->
                        val rhs = e.right ?: return ""
                        val setter = PropertyAccessInfo(setterName, isFunctionCall = true)
                        return if (token == KtTokens.EQ) {
                            transpileBareMemberPropertyFunctionAssignment(
                                leftExpr,
                                setter,
                                asExpression(rhs, context),
                                context,
                            )
                        } else {
                            val getterNative = ownerInheritedPropertyNativeName(propName) ?: propName
                            val getterExpr = transpileImplicitReceiverMemberProperty(getterNative, context)
                            val newVal = computeCompoundAssignNewValue(getterExpr, rhs, token, context)
                            transpileBareMemberPropertyFunctionAssignment(leftExpr, setter, newVal, context)
                        }
                    }
                }
            }
        }
        return context
            .getTranspiler(KtBinaryExpressionTranspiler::class)
            ?.asExpression(e, context)
            ?: throw IllegalStateException("No transpiler found for ${e::class.simpleName}")
    }

    /**
     * Resolves how the selected property of [qualified] (`a.prop` or `a?.prop`) is
     * accessed — CORE-owned resolution, scoped to the RECEIVER's type.
     *
     * Core calls this from [transpileBinary] for `=` and compound assignments (`+=`, `-=`, etc.);
     * reads go through [transpileResolvedMemberRead]. Language modules do NOT re-resolve — the only
     * legitimate override is ADDING a language-side emission rule on top of `super` (e.g. C++ routing
     * writes through its own generated setters); never a competing `@NativeName` lookup.
     *
     * Returns `null` for a non-property selector or an enum-constant access (a bare constant, not a
     * property). Callers gate on [PropertyAccessInfo.isFunctionCall].
     *
     * @param isSetter  When `true`, resolve the setter; otherwise the getter.
     */
    fun resolveQualifiedPropertyAccess(
        qualified: KtQualifiedExpression,
        isSetter: Boolean,
        context: TranspilerContext,
    ): PropertyAccessInfo? {
        // A BACKING-FIELD access (Kotlin's `field`, lowered to a stamped `this.<storage>`) IS the
        // storage: it has no accessor of its own to route through, and routing it through the
        // property's would be the accessor calling itself. Answered here rather than at each caller
        // because every write shape asks this ONE question — plain `=`, compound `+=`, `++`/`--` and
        // the safe-write guard — and `field++` was the shape that proved a per-caller gate misses one.
        qualified.getUserData(KtoxLoweringPass.BACKING_FIELD_REF)?.let { storage ->
            return PropertyAccessInfo(storage, isFunctionCall = false)
        }
        val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: return null
        val propName = selector.getReferencedName()
        // An enum-constant access is a target-language constant, not a property.
        if (resolveQualifiedEnumEntry(qualified.receiverExpression, propName) != null) return null
        return resolveMemberPropertyAccess(qualified.receiverExpression, propName, isSetter)
    }

    /**
     * Transpiles a safe-qualified assignment `a?.b = c` (or compound `a?.b += c`) to the language's
     * null-guarded form. The property write uses a `@set:NativeName` setter call when one applies, else
     * a plain field write; compound assignments read the current value (getter call or field) for the
     * new value. Resolution lives here (core); the language emits the guard + access syntax via
     * [emitGuardedQualifiedAssignment].
     */
    fun transpileSafeQualifiedAssignment(
        qualified: KtSafeQualifiedExpression,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String {
        val selector = qualified.selectorExpression as KtNameReferenceExpression
        val propName = selector.getReferencedName()
        val rawReceiver = asExpression(qualified.receiverExpression, context)
        // Kotlin evaluates a safe-call RECEIVER exactly once. The guard and the write both name it,
        // so a receiver that is not a plain reference has to be BOUND first — inlined twice,
        // `addPocketAbility(name)?.level = 1` ran the add twice and the unit got the ability twice.
        val needsBinding =
            qualified.receiverExpression !is KtNameReferenceExpression &&
                qualified.receiverExpression !is org.jetbrains.kotlin.psi.KtThisExpression
        val receiver = if (needsBinding) SAFE_ASSIGN_RECEIVER_LOCAL else rawReceiver
        val receiverFqn = getReceiverFqn(qualified.receiverExpression)
        val resolved = resolveSourceSymbol(propName)
        val writeAccess =
            resolvePropertyAccess(resolved, propName, receiverFqn, isSetter = true, getSourceFile())
        val newValue =
            if (token == KtTokens.EQ) {
                asExpression(rhs, context)
            } else {
                val readAccess =
                    resolvePropertyAccess(resolved, propName, receiverFqn, isSetter = false, getSourceFile())
                val readExpr =
                    if (readAccess.isFunctionCall) "$receiver.${readAccess.name}()" else "$receiver.${readAccess.name}"
                computeCompoundAssignNewValue(readExpr, rhs, token, context)
            }
        val guarded = emitGuardedQualifiedAssignment(receiver, writeAccess, newValue, context)
        return if (needsBinding) {
            emitBoundStatement(SAFE_ASSIGN_RECEIVER_LOCAL, rawReceiver, guarded)
        } else {
            guarded
        }
    }

    /** The local a safe-qualified assignment binds its receiver to, so it is evaluated once. */
    val SAFE_ASSIGN_RECEIVER_LOCAL: String get() = "__ktox_assign_recv"

    /**
     * Renders ONE statement that binds [name] to [value] and then runs [body], in a scope of its own
     * so a nested occurrence shadows rather than clashes. The default is the C-family block, used
     * as-is by JavaScript; lua overrides it with `do … end`.
     */
    open fun emitBoundStatement(
        name: String,
        value: String,
        body: String,
    ): String = "{ const $name = $value; $body }"

    /**
     * Emits a null-guarded property write for a safe-qualified LHS: `if (receiver != null) <write>`,
     * where `<write>` is a setter call ([PropertyAccessInfo.isFunctionCall] true) or a plain field write.
     *
     * The default is the C-family form, used as-is by JavaScript. Lua and C++ override it for their null
     * check, block delimiters and member-access syntax.
     */
    open fun emitGuardedQualifiedAssignment(
        receiver: String,
        writeAccess: PropertyAccessInfo,
        newValue: String,
        context: TranspilerContext,
    ): String {
        val write =
            when {
                writeAccess.isFreeFunction -> "${writeAccess.name}($receiver, $newValue)"
                writeAccess.isFunctionCall -> "$receiver.${writeAccess.name}($newValue)"
                else -> "$receiver.${writeAccess.name} = $newValue"
            }
        return "if ($receiver != null) $write"
    }

    /**
     * Called by core when a simple assignment (`=`) targets a qualified property
     * (`a.prop` / `a?.prop`) whose setter is a function call (confirmed by
     * [resolveQualifiedPropertyAccess]).
     *
     * Language modules implement the setter-dispatch pattern for their target language.
     *
     * @param qualified  The qualified LHS expression (provides PSI for the receiver).
     * @param setter     How to write the new value (`isFunctionCall` is always `true`).
     * @param rhs        The raw Kotlin right-hand-side expression.
     * @param context    The transpilation context.
     */
    /**
     * Renders the assignment of [value] to [target], a place the language has already rendered (a slot of a table).
     * Every target this far writes it the same way.
     */
    fun transpileStoredAssignment(
        target: String,
        value: String,
        context: TranspilerContext,
    ): String = "$target = $value"

    fun transpileQualifiedPropertyAssignment(
        qualified: KtQualifiedExpression,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String =
        error(
            "transpileQualifiedPropertyAssignment not implemented — " +
                "language module must override this when resolveQualifiedPropertyAccess returns isFunctionCall=true",
        )

    /**
     * Called by core when a compound assignment (`+=`, `-=`, `*=`, `/=`, `%=`) targets
     * a qualified property (`a.prop` / `a?.prop`) whose setter is a function call
     * (confirmed by [resolveQualifiedPropertyAccess]).
     *
     * Language modules implement the read–modify–write pattern for their target language.
     *
     * @param qualified  The qualified LHS expression (provides PSI for the receiver).
     * @param getter     How to read the current value.
     * @param setter     How to write the new value (`isFunctionCall` is always `true`).
     * @param rhs        The raw Kotlin right-hand-side expression.
     * @param token      `PLUSEQ` / `MINUSEQ` / `MULTEQ` / `DIVEQ` / `PERCEQ`.
     * @param context    The transpilation context.
     */
    fun transpileCompoundAssignWithSetter(
        qualified: KtQualifiedExpression,
        getter: PropertyAccessInfo,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String =
        error(
            "transpileCompoundAssignWithSetter not implemented — " +
                "language module must override this when resolveQualifiedPropertyAccess returns isFunctionCall=true",
        )

    companion object {
        /**
         * The name an OUTER declaration's `this` is captured under where an object expression is
         * created ([KtoxLoweringPass.CAPTURED_OUTER_THIS]) and read under inside the object's
         * members ([KtoxLoweringPass.THIS_TARGET]) — one spelling for both ends, in every target.
         */
        fun outerThisAlias(target: KtClassOrObject): String = "__ktox_this_${target.name}"

        /** Compound-assignment operator tokens that may require setter dispatch. */
        val COMPOUND_ASSIGN_TOKENS: Set<IElementType> =
            setOf(
                KtTokens.PLUSEQ,
                KtTokens.MINUSEQ,
                KtTokens.MULTEQ,
                KtTokens.DIVEQ,
                KtTokens.PERCEQ,
            )

        /** Type/factory names that positively identify a MAP receiver for `get`/`put` routing. */
        private val MAP_RECEIVER_TYPE_NAMES: Set<String> =
            KotlinMetadata.MAP_TYPE_NAMES + KotlinMetadata.MAP_CONSTRUCTORS

        /**
         * Type/factory names that positively identify a LIST/ARRAY receiver for `get` routing.
         *
         * `get` used to route ONLY for a map, so `xs.get(1)` on a list reached no lowering and no
         * reject-guard: it emitted verbatim (`xs.get is not a function` / a nil lua method that also
         * lost the 0→1 index conversion the `xs[1]` form gets right). The indexing spelling was
         * correct all along, which is what kept the member spelling hidden.
         */
        private val LIST_RECEIVER_TYPE_NAMES: Set<String> =
            setOf(
                "List", "MutableList", "ArrayList", "ArrayDeque", "Array", "Collection", "MutableCollection",
                "IntArray", "LongArray", "ShortArray", "ByteArray",
                "FloatArray", "DoubleArray", "BooleanArray", "CharArray",
            ) + KotlinMetadata.LIST_CONSTRUCTORS
    }

    /**
     * Transpiles a prefix expression.
     * Example: `!flag`
     */
    fun transpilePrefix(
        e: KtPrefixExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a postfix expression.
     * Example: `i++`
     */
    fun transpilePostfix(
        e: KtPostfixExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a parenthesized expression.
     * Example: `(a + b)`
     */
    fun transpileParenthesized(
        e: KtParenthesizedExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles an `if` expression.
     * Example: `if (a) b else c`
     */
    fun transpileIf(
        e: KtIfExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String

    fun transpileWhen(
        e: KtWhenExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String = context.getTranspiler(KtWhenTranspiler::class)!!.transpile(e, context, inline)

    /**
     * Transpiles a lambda expression.
     * Example: `{ x -> x * 2 }`
     */
    fun transpileLambda(
        e: KtLambdaExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles an anonymous function expression used as a value — `fun(a, b) { … }` or `fun(a) = expr`.
     * Unlike a lambda, a block body does NOT implicitly return its last statement (it uses explicit
     * `return`s); an expression body (`= expr`) returns its value. Routed from the expression dispatch
     * for anonymous (unnamed) functions.
     */
    fun transpileAnonymousFunction(
        e: KtNamedFunction,
        context: TranspilerContext,
    ): String

    /**
     * Declares a LOCAL named function (`fun loc() { … }` inside a body) where it sits — in the
     * scope of the declaration it is written in, so a bare member call inside it reaches the
     * enclosing class's `this` the way it does in the surrounding body. The default hands it to
     * the file's function transpiler in a fresh file-level context, which has no owner to spell.
     */
    fun transpileLocalFunctionDeclaration(
        e: KtNamedFunction,
        context: TranspilerContext,
    ) {
        context.transpileDefault(e)
    }

    /**
     * Transpiles an object literal expression.
     * Example: `object : MyInterface { ... }`
     */
    fun transpileObjectLiteral(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles an array access expression.
     * Example: ```arr[i]```
     */
    fun transpileArrayAccess(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String

    /**
     * Whether the enclosing class — or any SOURCE base class in its superclass chain —
     * declares a member function named [name]. Used by [transpileCall] to give the member
     * precedence over a same-named top-level class constructor, matching Kotlin scoping.
     */
    fun ownerScopeDeclaresMemberFunction(name: String): Boolean {
        var cls: KtClassOrObject? = getOwnerClass()
        val seen = mutableSetOf<KtClassOrObject>()
        while (cls != null && seen.add(cls)) {
            val declares =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<KtNamedFunction>()
                    ?.any { it.name == name } == true
            if (declares) return true
            cls =
                (cls as? org.jetbrains.kotlin.psi.KtClass)
                    ?.superTypeListEntries
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                    ?.firstOrNull()
                    ?.typeReference
                    ?.text
                    ?.substringBefore("(")
                    ?.let { resolveSourceSymbol(it) as? KtClassOrObject }
        }
        return false
    }

    /**
     * Language hook for an indexed STORE `receiver[key] = value`: return the full emitted
     * assignment, or null to keep the generic bracket emission. JS overrides this for Kotlin
     * Map receivers — a bracket write on a real JS `Map` is a property write that silently
     * loses the entry — while targets whose native indexing is correct (lua tables) keep the
     * default.
     */
    fun transpileIndexedAssignment(
        lhs: KtArrayAccessExpression,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String? = null

    /**
     * Transpiles a block expression as an expression (e.g., inside another expression).
     * Example: `run { foo(); 42 }`
     */
    fun transpileBlockExpression(
        e: KtBlockExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a return expression.
     * Example: `return x`
     */
    fun transpileReturn(
        e: KtReturnExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a throw expression.
     * Example: `throw Error()`
     */
    fun transpileThrow(
        e: KtThrowExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles an `is` check expression.
     * Example: `x is String`
     */
    fun transpileIs(
        e: KtIsExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a binary expression with type RHS (e.g., `as`, `as?`).
     * Example: `x as String`
     */
    fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles an annotated expression.
     * Example: `@Suppress("UNCHECKED_CAST") x`
     */
    fun transpileAnnotated(
        e: KtAnnotatedExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a labeled expression.
     * Example: `loop@ for (i in 1..10)`
     */
    fun transpileLabeled(
        e: KtLabeledExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a collection literal expression.
     * Example: `[...]` (used in annotations)
     */
    fun transpileCollectionLiteral(
        e: KtCollectionLiteralExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles the body of a lambda, `apply`, or `with` block into a string,
     * treating the last statement as an implicit return when it produces a value.
     *
     * @param body The block of statements to transpile.
     * @param context The transpilation context.
     * @return The transpiled body as a string.
     */
    fun transpileBody(
        body: KtBlockExpression?,
        context: TranspilerContext,
    ): String {
        val innerWriter = getTranspilerWriter().createInnerWriter()
        val bodyTranspiler = makeInner(innerWriter)
        // The context must follow the body INTO the inner writer: constructs that render
        // through the context (a `when` statement routes via getTranspiler(KtWhenTranspiler)
        // and writes to context.writer) would otherwise escape to the ENCLOSING writer —
        // hoisted above the expression being built (#142).
        val bodyContext = context.makeInner(innerWriter, bodyTranspiler)
        val statements = body?.statements ?: emptyList()
        // All statements except the last are transpiled normally.
        statements.dropLast(1).forEach { bodyTranspiler.transpile(it, bodyContext, AsImplicitReturn.NO) }
        // The last statement is the implicit return value in Kotlin lambdas.
        statements.lastOrNull()?.let { bodyTranspiler.transpile(it, bodyContext, AsImplicitReturn.YES) }
        return innerWriter.toString().trimEnd()
    }

    /**
     * Create a new transpiler for a nested body (lambda / `with` block / etc.)
     * that writes to [writer] but inherits all other configuration from this instance.
     */
    fun makeInner(writer: BaseTranspilerWriter): KtExpressionTranspiler

    /**
     * Transpiles [expression] with optional [AsImplicitReturn] semantics.
     *
     * - [AsImplicitReturn.YES]: delegates to [transpileStatementAsImplicitReturn], treating
     *   the expression as the last value-producing statement of a block.
     * - [AsImplicitReturn.NO]: delegates to [transpile], treating it as a normal statement.
     *
     * This overload provides a strongly-typed single entry-point for [transpileBody] so
     * callers do not need to branch on the boolean themselves.
     */
    fun transpile(
        expression: KtExpression,
        context: TranspilerContext,
        asImplicitReturn: AsImplicitReturn,
    ) {
        if (asImplicitReturn.value) {
            transpileStatementAsImplicitReturn(expression, context)
        } else {
            transpile(expression, context)
        }
    }

    /**
     * Transpile [expression] as the last expression of a lambda body, treating it as
     * an implicit return when it produces a value.
     *
     * The default implementation handles Kotlin-specific non-value-producing statements
     * (declarations, control-flow, etc.) by delegating them to [transpile] unchanged,
     * and routes all other value-producing expressions to [transpileImplicitReturnValueExpression].
     */
    fun transpileStatementAsImplicitReturn(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        getTranspilerWriter().sourceLineHint = expression.kotlinLine()
        // The lowering made each branch deliver this construct's value itself; and a tail typed `Nothing`
        // (`throw …`, `fail("…")`) never completes, so it has no value to return either.
        if (expression.getUserData(KtoxLoweringPass.STATEMENTIZED) == true || KtoxAnalysis.isNothing(expression)) {
            transpile(expression, context)
            return
        }
        when (expression) {
            // Already a return — delegate unchanged.
            is KtReturnExpression,
            // Declarations don't produce a value.
            is KtProperty,
            is KtDestructuringDeclaration,
            // Pure control-flow: no value to return.
            is KtWhileExpression, is KtDoWhileExpression, is KtForExpression,
            is KtBreakExpression, is KtContinueExpression,
            // These terminate, don't return a value.
            is KtThrowExpression,
            // A bare block — delegate to normal statement handling.
            is KtBlockExpression,
            -> {
                transpile(expression, context)
                return
            }

            // A try's VALUE is its body's last expression, or that of the catch that ran. The statement
            // form dropped it (`xs.map { try { … } catch (…) { 0 } }` mapped every element to nothing);
            // a function the frontend typed `Unit`, or never analyzed, still takes that form.
            is KtTryExpression -> {
                val function =
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .getParentOfType(expression, org.jetbrains.kotlin.psi.KtFunction::class.java)
                if (function != null && KtoxAnalysis.returnsUnit(function) == false) {
                    transpileTryAsImplicitReturn(expression, context)
                } else {
                    transpile(expression, context)
                }
                return
            }

            // A setter call standing for an ASSIGNMENT (core's ASSIGNMENT_CALL) is the statement the assignment was.
            is KtDotQualifiedExpression, is KtSafeQualifiedExpression ->
                if (expression.getUserData(KtoxLoweringPass.ASSIGNMENT_CALL) == true) {
                    transpile(expression, context)
                    return
                }

            // `n++` / `--n` ending a lambda whose answer nothing reads is a STATEMENT: return-wrapping it emitted
            // `return n = n + 1`, which lua does not load, for a value nothing reads. Which steps ARE read is core's
            // stamp ([KtoxLoweringPass.STEP_VALUE_READ]) - by position, with the frontend's word on the lambda - so
            // a lambda a lowering synthesized around a step, which the frontend never typed, answers as the code
            // the step was written in did.
            is org.jetbrains.kotlin.psi.KtUnaryExpression ->
                if ((
                        expression.operationToken == org.jetbrains.kotlin.lexer.KtTokens.PLUSPLUS ||
                            expression.operationToken == org.jetbrains.kotlin.lexer.KtTokens.MINUSMINUS
                    ) &&
                    expression.getUserData(KtoxLoweringPass.STEP_VALUE_READ) != true
                ) {
                    transpile(expression, context)
                    return
                }

            // A labelled loop is a loop: no value to return.
            is KtLabeledExpression ->
                if (expression.baseExpression is org.jetbrains.kotlin.psi.KtLoopExpression) {
                    transpile(expression, context)
                    return
                }

            // Assignments (incl. compound forms the lowering leaves as binaries) are STATEMENTS in
            // Kotlin - no value exists to return, and return-wrapping one emits invalid code in
            // targets where assignment is not an expression (lua).
            is KtBinaryExpression -> {
                val token = expression.operationToken
                if (token == org.jetbrains.kotlin.lexer.KtTokens.EQ ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.MULTEQ ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.DIVEQ ||
                    token == org.jetbrains.kotlin.lexer.KtTokens.PERCEQ
                ) {
                    transpile(expression, context)
                    return
                }
            }

            // A tail `if`/`when` whose branches END in statements (or an `if` with no `else` —
            // Unit-typed in Kotlin) is itself a STATEMENT: return-wrapping it emits an and/or
            // chain containing raw assignments — invalid lua (KTOX-ISSUES #24).
            is KtIfExpression, is KtWhenExpression -> {
                if (!tailProducesValue(expression)) {
                    transpile(expression, context)
                    return
                }
            }

            else -> {
                Unit
            }
        }
        transpileImplicitReturnValueExpression(expression, context)
    }

    /**
     * Whether [expression] can stand in VALUE position as a block's tail. Statement shapes
     * (assignments, declarations, loops, jumps) cannot; an `if` needs an `else` and every branch
     * tail must itself produce a value; a `when` is a value unless some branch tail is a clear
     * statement shape (a missing `else` is NOT a signal — an enum/sealed-exhaustive `when` is a
     * legal value without one, and PSI alone cannot check exhaustiveness).
     */
    private fun tailProducesValue(expression: KtExpression?): Boolean =
        when (expression) {
            null -> false
            is KtProperty, is KtDestructuringDeclaration,
            is KtWhileExpression, is KtDoWhileExpression, is KtForExpression,
            is KtBreakExpression, is KtContinueExpression,
            -> false
            is KtBlockExpression -> tailProducesValue(expression.statements.lastOrNull())
            is KtIfExpression ->
                expression.`else` != null &&
                    tailProducesValue(expression.then) &&
                    tailProducesValue(expression.`else`)
            is KtWhenExpression -> expression.entries.all { tailProducesValue(it.expression) }
            is KtBinaryExpression ->
                expression.operationToken !in
                    setOf(
                        org.jetbrains.kotlin.lexer.KtTokens.EQ,
                        org.jetbrains.kotlin.lexer.KtTokens.PLUSEQ,
                        org.jetbrains.kotlin.lexer.KtTokens.MINUSEQ,
                        org.jetbrains.kotlin.lexer.KtTokens.MULTEQ,
                        org.jetbrains.kotlin.lexer.KtTokens.DIVEQ,
                        org.jetbrains.kotlin.lexer.KtTokens.PERCEQ,
                    )
            // `return`/`throw` are Nothing-typed: legal in a value branch (`if (c) 1 else throw e`).
            else -> true
        }

    /**
     * Transpiles a value-producing expression as an implicit return.
     * Called by the default implementation of [transpileStatementAsImplicitReturn] for
     * expressions that produce a value (i.e. not a declaration, loop, throw, etc.).
     */
    fun transpileImplicitReturnValueExpression(
        expression: KtExpression,
        context: TranspilerContext,
    )

    /**
     * Transpiles a detected constructor call expression.
     * Example: `MyClass(arg1, arg2)` → target-language constructor syntax.
     */
    fun transpileConstructorCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a `null` literal.
     * Example: `null` -> `nil`
     */
    fun transpileNull(): String

    /**
     * Classifies the target of a [KtCallableReferenceExpression] (bare `::name`)
     * as one of three cases based on PSI structure (for source symbols) and import FQN
     * analysis (for classpath/JAR symbols).
     *
     * This is used by the default [transpileCallableReference] implementation so that the
     * language-specific logic only needs to care about *how* to render each case, not
     * *what* case it is.
     */
    sealed class CallableReferenceKind {
        /** `::topLevelFun` — top-level or package-level function; emit bare name. */
        data class TopLevel(
            val name: String,
        ) : CallableReferenceKind()

        /**
         * `::companionFun` or `::objectMemberFun` — member of a Kotlin `object` or
         * `companion object`; emit as `OwnerName.memberName`.
         */
        data class ObjectMember(
            val ownerName: String,
            val name: String,
            /** Companion members emit as STATICS (no instance `this`) — detached refs are safe;
             *  plain `object` members read `this` and need receiver-preserving wrapping. */
            val isCompanion: Boolean,
            /**
             * An object WITH supertypes is INSTANCE-LIKE (#152): its members dispatch on the object
             * the way a class's dispatch on an instance, so a detached `Owner.member` shifts every
             * argument by one in a colon-dispatching target — the reference has to forward with
             * the object as receiver.
             */
            val instanceLike: Boolean = false,
        ) : CallableReferenceKind()

        /**
         * `::instanceMethod` — instance method of the enclosing class (or an unresolved
         * name that may be an instance method); wrap with a language-specific lambda that
         * captures the implicit receiver (`this` / `self`).
         */
        data class InstanceMethod(
            val name: String,
        ) : CallableReferenceKind()

        /**
         * `::extensionFun` — a bare reference the frontend bound to an EXTENSION through a receiver
         * in scope, still bare at emission: the lowering spells the binding through the innermost
         * `this` as `this::extensionFun` ([KtoxLoweringPass.bindBareExtensionReferences]), so what
         * reaches here is bound through an OUTER receiver, which no `this` names — refused, never
         * handed to a same-named member.
         */
        data class Extension(
            val name: String,
        ) : CallableReferenceKind()
    }

    /**
     * Resolves the [CallableReferenceKind] for a bare `::name` callable reference.
     *
     * Resolution order:
     * 0. **The frontend's binding** ([frontendCallableReference]): [callee] is the declaration the
     *    reference resolves to, and where it is declared is the whole question — a package, an
     *    object (instance-like or not), a class, an extension's free face. This answers for EVERY
     *    bound callee; everything below is the by-name answer for a reference the frontend did not
     *    bind (a stdlib callable, or a tree analysis never saw), and never runs after it.
     * 1. **The enclosing declaration's own member** ([ownerCallableReference]): an unqualified
     *    `::name` binds where it is WRITTEN, and only a scope search answers that.
     * 2. **PSI (source files)**: [resolveSourceSymbol] finds the declaration.
     *    - `parent is KtFile`  → [CallableReferenceKind.TopLevel]
     *    - `parent.parent is KtObjectDeclaration`  → [CallableReferenceKind.ObjectMember]
     *      (uses the companion's enclosing class name or the object's own name)
     *    - anything else  → [CallableReferenceKind.InstanceMethod]
     * 3. **Import FQN (classpath/JAR)**: when PSI has no useful parent (e.g., a mock
     *    created from a compiled JAR), look at the import via [resolveFqn] on
     *    [getSourceFile].
     *    - FQN contains `.Companion.`  → [CallableReferenceKind.ObjectMember] with the
     *      class name extracted from the FQN
     *    - FQN prefix ends with `Kt`  → [CallableReferenceKind.TopLevel] (Kotlin JVM
     *      convention for file-level functions)
     *    - otherwise  → [CallableReferenceKind.InstanceMethod] (safest fallback)
     */
    fun resolveCallableReferenceKind(
        name: String,
        callee: ResolvedCallee? = null,
    ): CallableReferenceKind {
        // ── 0. The declaration the FRONTEND bound ─────────────────────────────
        frontendCallableReference(name, callee)?.let { return it }

        // ── 1. The declaration the reference is WRITTEN IN ───────────────────
        ownerCallableReference(name)?.let { return it }

        // ── 2. PSI-based (source files) ──────────────────────────────────────
        val resolved = resolveSourceSymbol(name)
        if (resolved != null) {
            when {
                resolved.parent is KtFile ->
                    return CallableReferenceKind.TopLevel(name)

                resolved.parent?.parent is KtObjectDeclaration -> {
                    val obj = resolved.parent!!.parent as KtObjectDeclaration
                    val ownerName =
                        if (obj.isCompanion()) {
                            (obj.parent?.parent as? KtClassOrObject)?.name
                        } else {
                            obj.name
                        }
                    if (ownerName != null) {
                        return CallableReferenceKind.ObjectMember(ownerName, name, obj.isCompanion())
                    }
                }
            }
            // Resolved but parent is not KtFile or KtObjectDeclaration
            // (e.g. a PSI mock created from a classpath JAR method — no real parent chain)
            // Fall through to FQN check before giving up.
        }

        // ── 3. FQN-based (classpath / import resolution) ──────────────────────
        val sourceFile = getSourceFile()
        if (sourceFile != null) {
            val fqn = resolveFqn(name, sourceFile)
            if (fqn != null) {
                // Companion member: `com.example.Cat.Companion.methodName`
                val companionIdx = fqn.indexOf(".Companion.")
                if (companionIdx >= 0) {
                    val className = fqn.substring(0, companionIdx).substringAfterLast('.')
                    return CallableReferenceKind.ObjectMember(className, name, isCompanion = true)
                }
                // Top-level Kotlin function: owner class is a `*Kt` file facade
                val ownerFqn = fqn.substringBeforeLast('.', missingDelimiterValue = "")
                if (ownerFqn.isNotEmpty() && ownerFqn.endsWith("Kt")) {
                    return CallableReferenceKind.TopLevel(name)
                }
            }
        }

        // ── 4. A member of the implicit receiver, or nothing anyone can name ──
        // By NAME, for a reference the frontend did not bind (every bound one answered at step 0):
        // a member the enclosing declaration or a SOURCE supertype declares under the name is the
        // instance method the reference expands to. Every other unresolved name is refused: from a
        // top-level function a read of it on `this` is a TypeError, and from a class body it is a
        // method the object does not have. `::println` is the shape — a stdlib function whose
        // rendering lives in the CALL path, so the reference form is rejected rather than guessed at.
        if (ownerDeclaresMemberFunction(name) ||
            getOwnerClass()?.let { sourceSupertypeDeclaresFunction(it, name, depth = 0) } == true
        ) {
            return CallableReferenceKind.InstanceMethod(name)
        }
        throw KtoxUnsupportedException(
            "ktox: `::$name` names nothing in scope this target can reference — " +
                "write the lambda (`{ $name(it) }`) if it is a stdlib function",
        )
    }

    /**
     * The kind the FRONTEND bound a bare `::name` to, from where the callee is DECLARED: a package
     * (a top-level function, the bare name), an object or companion (a static of that table — a
     * forwarder through the object when it is instance-like), a class (a member of the implicit
     * receiver), another function (a local, reached bare like a top-level one), or an EXTENSION
     * (its free face, whatever member of the enclosing class shares the name). Null only for a
     * reference the frontend did not bind — those keep the source-set walk.
     *
     * The walk cannot answer this. A bare `::f` beside a same-named member of the enclosing class
     * binds to whichever declaration the expected type selects, and asking whether the class HAS
     * an `f` handed every one of them to the member: a top-level `f` was expanded to `self:f(...)`
     * in both targets, and so is a bare `::f` bound to an extension through `this` — valid code
     * calling the wrong function.
     */
    private fun frontendCallableReference(
        name: String,
        callee: ResolvedCallee?,
    ): CallableReferenceKind? {
        if (callee == null) return null
        if (callee.isExtension) return CallableReferenceKind.Extension(name)
        return when (callee.owner) {
            CalleeOwner.PACKAGE, CalleeOwner.LOCAL -> CallableReferenceKind.TopLevel(name)
            CalleeOwner.OBJECT ->
                callee.staticOwner?.let { CallableReferenceKind.ObjectMember(it.name, name, it.isCompanion, it.instanceLike) }
                    ?: CallableReferenceKind.InstanceMethod(name)
            CalleeOwner.CLASS -> CallableReferenceKind.InstanceMethod(name)
            null -> null
        }
    }

    /**
     * The reference to [name] on the class or object the `::name` is written inside, or null when
     * that declaration has no such member — asked BY NAME, and only for a reference the frontend
     * did not bind ([frontendCallableReference] answers first, for every bound one): a tree
     * analysis never saw, a stdlib callable.
     *
     * Kotlin binds an unqualified reference in its own scope before anything else, and the source-set
     * index does not know where the reference was written: it answers with whichever declaration in
     * the whole source set happens to carry the name. `::onStateChange` inside `object GameMode`
     * resolved to a DIFFERENT object's `onStateChange`, and the listener that registered at boot was
     * a stranger's function — it took the event, returned, and the game never changed state.
     */
    private fun ownerCallableReference(name: String): CallableReferenceKind? {
        val owner = getOwnerClass() ?: return null
        val declares =
            owner.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == name } == true
        if (!declares) return null
        if (owner is KtObjectDeclaration) {
            val ownerName =
                if (owner.isCompanion()) (owner.parent?.parent as? KtClassOrObject)?.name else owner.name
            if (ownerName != null) {
                return CallableReferenceKind.ObjectMember(ownerName, name, owner.isCompanion())
            }
        }
        return CallableReferenceKind.InstanceMethod(name)
    }

    /** Whether a SOURCE supertype of [owner] declares a member function named [member]. */
    private fun sourceSupertypeDeclaresFunction(
        owner: KtClassOrObject,
        member: String,
        depth: Int,
    ): Boolean {
        if (depth > 8) return false
        return owner.superTypeListEntries.any { entry ->
            val typeName = entry.typeReference?.typeElement?.text?.substringBefore('<')?.trim()
            val declaration = typeName?.let { resolveSourceSymbol(it) as? KtClassOrObject } ?: return@any false
            declaration.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == member } == true ||
                sourceSupertypeDeclaresFunction(declaration, member, depth + 1)
        }
    }

    /**
     * Transpiles a callable reference expression (`::name` or `Receiver::name`).
     *
     * Core handles all resolution and dispatches to three rendering hooks that
     * language modules override:
     * - [transpileBoundCallableReference] — bare `::instanceMethod`
     * - [transpileObjectMemberCallableReference] — bare `::companionFun` / `::objectFun`
     * - [transpileExplicitReceiverCallableReference] — `receiver::method`
     *
     * For [CallableReferenceKind.TopLevel], core emits the bare name directly (no
     * language-specific rendering needed — bare names are valid in all targets).
     */
    fun transpileCallableReference(
        e: KtCallableReferenceExpression,
        context: TranspilerContext,
    ): String {
        val name = e.callableReference.getReferencedName()
        // The lowering may have renamed the leaf to the member's emitted name; WHAT the reference
        // names (a member, an object's static, a top-level function) is a question about the
        // source name, the way a call's classification keys on [KtCallExpression.sourceCalleeName].
        val sourceName = e.getUserData(KtoxLoweringPass.SOURCE_CALLEE_NAME) ?: name
        val receiver = e.receiverExpression
        return if (receiver != null) {
            val recvName = (receiver as? KtNameReferenceExpression)?.getReferencedName()
            val typeTarget =
                recvName
                    ?.takeUnless { receiver.isShadowedByLocalBinding(it) }
                    ?.let { rn -> resolveSourceSymbols(rn).filterIsInstance<KtClassOrObject>().firstOrNull() }
            // The named OBJECT whose member the frontend bound `Object::member` to — the companion
            // form is the stamp read first below.
            val frontendObject =
                e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.staticOwner?.takeUnless { it.isCompanion }
            when {
                // A COMPANION member, however it was spelled. Core resolved the owner, so all three
                // forms — `X.Companion::m`, `X::m`, `Companion::m` — emit the one static the bare
                // `::m` form already emitted, and none of them reads the receiver's text or claims a
                // receiver the call site never passes.
                e.referenceStaticOwner() != null -> transpileStaticMemberCallableReference(e, e.referenceStaticOwner()!!, name, context)
                // `Object::member` — the frontend's callee is a named object's member: the same
                // routing as the bare `::objectFun`, forwarding through the object when it is
                // INSTANCE-LIKE (#152 colon dispatch). The PSI target below is the route for a
                // tree the frontend did not bind.
                frontendObject != null ->
                    transpileObjectMemberCallableReference(e, frontendObject.name, name, frontendObject.instanceLike, context)
                typeTarget is KtObjectDeclaration ->
                    transpileObjectMemberCallableReference(
                        e,
                        recvName.orEmpty(),
                        name,
                        !typeTarget.isCompanion() && typeTarget.superTypeListEntries.isNotEmpty(),
                        context,
                    )
                // `Type::member` — an UNBOUND instance-member reference: the first call
                // argument IS the receiver (#165: rendering the TYPE as the receiver was a
                // nil global / argument shift at runtime). The FRONTEND decides, because the
                // source-symbol lookup above only sees types declared in THIS module — a
                // CLASSPATH type read as an expression put the type NAME in the receiver
                // slot (#213). Its lookup stays the fallback for un-analyzed trees.
                e.referenceLhsIsType() ?: (typeTarget != null) ->
                    transpileUnboundMemberCallableReference(e, name, context)
                else ->
                    transpileExplicitReceiverCallableReference(e, asExpression(receiver, context), name, context)
            }
        } else {
            when (val kind = resolveCallableReferenceKind(sourceName, e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE))) {
                is CallableReferenceKind.TopLevel -> name
                is CallableReferenceKind.ObjectMember ->
                    if (kind.isCompanion) {
                        // Companion members are statics — the detached qualified form is safe.
                        transpileStaticMemberCallableReference(e, kind.ownerName, name, context)
                    } else {
                        transpileObjectMemberCallableReference(e, kind.ownerName, name, kind.instanceLike, context)
                    }
                is CallableReferenceKind.InstanceMethod ->
                    transpileBoundCallableReference(e, name, context)
                is CallableReferenceKind.Extension ->
                    transpileExtensionCallableReference(e, name, context)
            }
        }
    }

    /**
     * A reference to a COMPANION member, a static of [ownerName]: detached, it needs no receiver. lua and JS reach a
     * static with a dot (`Owner.name`); a target that reaches statics otherwise renders its own.
     */
    open fun transpileStaticMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        context: TranspilerContext,
    ): String = "$ownerName.$name"

    /**
     * Transpiles `Type::member` — an UNBOUND instance-member reference whose call site passes the
     * receiver as the FIRST argument. Nothing REACHES this in a lowered tree:
     * [KtoxLoweringPass.rewriteUnboundMemberReferences] rewrites the reference into the member ACCESS
     * itself, because no wrapper a language module could render is right for every target member
     * (#253 — a receiver-taking `recv.member(args)` is a nil method for a stdlib mapping, a field
     * called as a method for a `val`, and the un-renamed Kotlin name for a `@NativeName` accessor).
     *
     * So this REJECTS, loudly, for the residue: a reference the lowering could not rewrite because
     * the frontend could not name its target (no arity, no receiver type). A wrapper here instead of a
     * rejection is what hid all three wrong shapes in lua — it emitted clean, plausible code for
     * every one of them.
     */
    fun transpileUnboundMemberCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: unbound member reference '::$name' is not supported by this target — " +
                "wrap it in a lambda instead (${e.containingKtFile.name}).",
        )

    /**
     * Transpiles a bare `::objectFun` / `::companionFun` reference — a member of a Kotlin
     * `object` or companion. The default emits the detached qualified name
     * (`OwnerName.memberName`); languages whose detached method references lose the
     * receiver binding (JS: `this` is undefined when the callback fires) MUST override
     * with a wrapper that calls through the owner.
     *
     * An INSTANCE-LIKE owner ([CallableReferenceKind.ObjectMember.instanceLike]) dispatches its
     * members on the object, so a detached name is an argument shift in a colon-dispatching
     * target; a language renders a forwarder through the owner or refuses. The default refuses,
     * loudly — a shifted call runs, and answers wrong.
     */
    fun transpileObjectMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        instanceLike: Boolean,
        context: TranspilerContext,
    ): String {
        if (instanceLike) {
            throw KtoxUnsupportedException(
                "ktox: '$ownerName::$name' references a member of an INSTANCE-LIKE object — this " +
                    "target renders no forwarder through the object; wrap it in a lambda instead " +
                    "(${e.containingKtFile.name}).",
            )
        }
        return "$ownerName.$name"
    }

    /**
     * Transpiles a bare `::extensionFun` the lowering left bare — a reference the frontend bound to
     * an EXTENSION through an OUTER receiver ([CallableReferenceKind.Extension]). No `this` names
     * that receiver, so no target renders it; refused loudly, because the member expansion the
     * by-name walk would produce for it is valid code calling the wrong function.
     */
    fun transpileExtensionCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String =
        throw KtoxUnsupportedException(
            "ktox: '::$name' binds an extension through an outer receiver no `this` names here — " +
                "write the lambda (`{ outer.$name(it) }`) instead (${e.containingKtFile.name}).",
        )

    /**
     * Lowers a class literal `Foo::class` to a reference to the class itself. ktox targets have no
     * runtime KClass/reflection object, so the class literal is simply the class reference — its global
     * table in Lua/JS, the type name in C++ — i.e. the transpilation of the receiver expression. A
     * one-line conversion shared by every language. This is what lets an engine-registered class be
     * handed to name-accepting overloads, which read its transpiler-injected class-name field off the
     * reference.
     */
    fun transpileClassLiteral(
        e: KtClassLiteralExpression,
        context: TranspilerContext,
    ): String {
        val receiver = e.receiverExpression ?: return ""
        return asExpression(receiver, context)
    }

    /**
     * Transpiles a bare `::instanceMethod` callable reference where [name] refers to an
     * instance method of the enclosing class / implicit receiver.
     *
     * Language modules must override this to emit a lambda that captures the implicit
     * receiver (`this`, `self`, or the `receiverAlias`) and delegates to the method:
     * - **JS**:   `(..._args) => this.methodName(..._args)`
     * - **Lua**:  `function(...) return self:methodName(...) end`
     * - **C++**:  `[this](auto it){ return this->methodName(it); }`
     *
     * The default falls back to [transpileOther], which emits the language's existing
     * "unsupported" output (preserving backwards compatibility for language modules that
     * have not yet added support).
     */
    fun transpileBoundCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String = transpileOther(e, context)

    /**
     * Transpiles a callable reference with an explicit receiver (`receiver::method`).
     *
     * [receiver] is the already-transpiled string for the receiver expression.
     * Language modules override this to emit a lambda that calls the method on the receiver:
     * - **JS**:  `(..._args) => receiver.method(..._args)`
     * - **Lua**: `function(...) return receiver:method(...) end`
     * - **C++**: `[&](auto it){ return receiver.method(it); }`
     *
     * The default falls back to [transpileOther].
     */
    fun transpileExplicitReceiverCallableReference(
        e: KtCallableReferenceExpression,
        receiver: String,
        name: String,
        context: TranspilerContext,
    ): String = transpileOther(e, context)

    /**
     * Transpiles any other expression that doesn't have a specialized method.
     */
    fun transpileOther(
        e: KtExpression?,
        context: TranspilerContext,
    ): String
}
