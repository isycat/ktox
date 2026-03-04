package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression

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
        } else {
            val result = dispatch(element, context, inline = true)
            if (result != null && result.isNotEmpty()) {
                getTranspilerWriter().line(result)
            }
        }
    }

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
        return dispatch(e, context, inline = false) ?: ""
    }

    /**
     * Internal dispatch logic for both expressions and statements.
     * If [inline] is true, it might return null if the element was handled by writing to the writer.
     * If [inline] is false, it MUST return the expression string.
     */
    private fun dispatch(
        e: KtExpression,
        context: TranspilerContext,
        inline: Boolean,
    ): String? {
        fun inlineOrOther(ifInline: () -> Any?): String? =
            if (inline) {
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
            is KtObjectLiteralExpression -> transpileObjectLiteral(e, context)
            is KtArrayAccessExpression -> transpileArrayAccess(e, context)
            is KtBlockExpression -> transpileBlockExpression(e, context)
            is KtReturnExpression -> transpileReturn(e, context)
            is KtThrowExpression -> transpileThrow(e, context)
            is KtIsExpression -> transpileIs(e, context)
            is KtBinaryExpressionWithTypeRHS -> transpileBinaryWithTypeRHS(e, context)
            is KtAnnotatedExpression -> transpileAnnotated(e, context)
            is KtLabeledExpression -> transpileLabeled(e, context)
            is KtCollectionLiteralExpression -> transpileCollectionLiteral(e, context)
            is KtProperty -> inlineOrOther { transpileLocalProperty(e, context) }
            is KtWhileExpression -> inlineOrOther { transpileWhile(e, context) }
            is KtDoWhileExpression -> inlineOrOther { transpileDoWhile(e, context) }
            is KtForExpression -> inlineOrOther { transpileFor(e, context) }
            is KtBreakExpression -> inlineOrOther { transpileBreak(e, context) }
            is KtContinueExpression -> inlineOrOther { transpileContinue(e, context) }
            is KtTryExpression -> inlineOrOther { transpileTry(e, context) }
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
     * Example: `myVariable`
     */
    fun transpileName(
        expression: KtNameReferenceExpression,
        context: TranspilerContext,
    ): String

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
     * Example: `obj.method()`
     */
    fun transpileDot(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a safe dot-qualified expression.
     * Example: `obj?.method()`
     */
    fun transpileSafeDot(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a function call expression.
     *
     * The default implementation:
     * 1. First checks [isKnownNonConstructorCall] — implementors can override this to
     *    declare names they know are definitely not constructors (e.g. mapped stdlib functions),
     *    bypassing the heuristic entirely.
     * 2. Checks `isConstructorCall` (BindingContext + heuristic fallback) to determine
     *    whether the call is a constructor call.
     * 3. For constructor calls, looks for an annotation-driven [KtClassTranspiler] override
     *    via [TranspilerContext.findClassTranspilerOverride].  If found, delegates to
     *    [KtClassTranspiler.transpileConstructorCall].
     * 4. Otherwise delegates to [transpileConstructorCall] (for constructors) or
     *    [transpileFunctionCall] (for regular calls).
     *
     * Example: `foo(1, 2)` → [transpileFunctionCall]
     * Example: `MyClass(1, 2)` → [transpileConstructorCall]
     * Example: `@Dota2Class Foo(1, 2)` → overriding [KtClassTranspiler.transpileConstructorCall]
     */
    fun transpileCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = (e.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        if (isKnownNonConstructorCall(callee) || !e.isConstructorCall(context.bindingContext)) {
            return transpileFunctionCall(e, context)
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
     * regardless of how [isConstructorCall] classifies it.
     *
     * The default returns `false`.  Implementors override this to exclude names that the
     * heuristic fallback in [isConstructorCall] might misidentify as constructors.
     * For example, the Lua transpiler uses this to protect stdlib-mapped functions whose
     * names happen to start with an uppercase letter (e.g. `IEEErem`).
     *
     * [callee] is `null` when the callee is not a simple name reference (e.g. a lambda
     * or complex expression); implementations should return `false` in that case.
     */
    fun isKnownNonConstructorCall(callee: String?): Boolean = false

    /**
     * Transpiles a non-constructor function call expression.
     * Called by [transpileCall] whenever [BindingContext] confirms the call is NOT
     * a constructor call.
     * Example: `foo(1, 2)`
     */
    fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String

    /**
     * Transpiles a binary expression.
     * Example: `a + b`
     */
    fun transpileBinary(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String =
        context
            .getTranspiler(KtBinaryExpressionTranspiler::class)
            ?.asExpression(e, context)
            ?: throw IllegalStateException("No transpiler found for ${e::class.simpleName}")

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
        inline: Boolean,
    ): String

    fun transpileWhen(
        e: KtWhenExpression,
        context: TranspilerContext,
        inline: Boolean,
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
        val statements = body?.statements ?: emptyList()
        // All statements except the last are transpiled normally.
        statements.dropLast(1).forEach { bodyTranspiler.transpile(it, context) }
        // The last statement is the implicit return value in Kotlin lambdas.
        statements.lastOrNull()?.let { bodyTranspiler.transpileStatementAsImplicitReturn(it, context) }
        return innerWriter.toString().trimEnd()
    }

    /**
     * Create a new transpiler for a nested body (lambda / `with` block / etc.)
     * that writes to [writer] but inherits all other configuration from this instance.
     */
    fun makeInner(writer: BaseTranspilerWriter): KtExpressionTranspiler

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
        when (expression) {
            // Already a return — delegate unchanged.
            is KtReturnExpression,
            // Declarations don't produce a value.
            is KtProperty,
            // Pure control-flow: no value to return.
            is KtWhileExpression, is KtDoWhileExpression, is KtForExpression,
            is KtBreakExpression, is KtContinueExpression,
            // These terminate, don't return a value.
            is KtThrowExpression, is KtTryExpression,
            // A bare block — delegate to normal statement handling.
            is KtBlockExpression,
            -> {
                transpile(expression, context)
                return
            }

            else -> Unit
        }
        transpileImplicitReturnValueExpression(expression, context)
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
     * Transpiles any other expression that doesn't have a specialized method.
     */
    fun transpileOther(
        e: KtExpression?,
        context: TranspilerContext,
    ): String
}
