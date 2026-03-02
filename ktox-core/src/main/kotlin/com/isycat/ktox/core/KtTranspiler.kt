package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import kotlin.reflect.KClass

/**
 * A target-agnostic interface for emitting code from a transpiler.
 */
interface TranspilerWriter {
    /** The current source line being transpiled. Used for source mapping. */
    var sourceLineHint: Int?

    /** Emit a line of code. If [text] is empty, emits a newline. */
    fun line(text: String = "")

    /**
     * Start a code block with the given header.
     * The writer should handle indentation increase and block delimiters (e.g. braces).
     */
    fun beginBlock(header: String)

    /**
     * End a code block with the given footer.
     * The writer should handle indentation decrease and block delimiters (e.g. braces).
     */
    fun endBlock(footer: String = "")

    /** Manual indentation control. */
    fun indent()

    fun dedent()
}

/**
 * Provides access to the transpilation environment and utilities.
 */
interface TranspilerContext {
    val writer: TranspilerWriter
    val expressionTranspiler: KtExpressionTranspiler

    /**
     * Whether a `fun main()` was encountered during transpilation.
     */
    val hasMain: Boolean

    /**
     * Lower an arbitrary Kotlin element into its target language representation.
     */
    fun expr(element: KtElement?): String

    /**
     * Transpiles an arbitrary [KtElement] using the file transpiler's registry.
     */
    fun transpileDefault(element: KtElement)

    /**
     * Returns a transpiler instance for the given transpiler class.
     * Implementations should cache instances for efficiency.
     */
    fun <T : KtElementTranspiler<*>> getTranspiler(transpilerClass: KClass<T>): T?
}

/**
 * Base interface for all specialized Kotlin-to-X element transpilers.
 *
 * @param T The specific type of [KtElement] this transpiler handles.
 */
interface KtElementTranspiler<T : KtElement> {
    /**
     * Transpile the given [element].
     * Emits code directly to the [context]'s writer.
     */
    fun transpile(
        element: T,
        context: TranspilerContext,
    )
}

/**
 * Specialized interface for Kotlin-to-X class transpilers.
 *
 * Extends [KtElementTranspiler] for [KtClass] elements, and adds support
 * for overriding constructor call sites for the class.
 */
interface KtClassTranspiler : KtElementTranspiler<KtClass> {
    /**
     * Transpile a class declaration.
     * Delegates to [transpileClassDeclaration].
     */
    override fun transpile(
        element: KtClass,
        context: TranspilerContext,
    ) {
        when {
            element.isInterface() -> transpileInterfaceDeclaration(element, context)
            element.isEnum() -> transpileEnumClassDeclaration(element, context)
            else -> transpileClassDeclaration(element, context)
        }
    }

    /**
     * Transpile a standard class declaration.
     */
    fun transpileClassDeclaration(
        cls: KtClass,
        context: TranspilerContext,
    )

    /**
     * Transpile an interface declaration.
     */
    fun transpileInterfaceDeclaration(
        iface: KtClass,
        context: TranspilerContext,
    )

    /**
     * Transpile an enum class declaration.
     */
    fun transpileEnumClassDeclaration(
        enum: KtClass,
        context: TranspilerContext,
    )

    /**
     * Transpile a constructor call for a class that uses this transpiler.
     * Returns the target code for the call as an expression string.
     */
    fun transpileConstructorCall(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String
}

/**
 * Specialized interface for Kotlin-to-X object transpilers.
 */
interface KtObjectTranspiler : KtElementTranspiler<KtObjectDeclaration>

/**
 * Specialized interface for Kotlin-to-X function transpilers.
 */
interface KtFunctionTranspiler : KtElementTranspiler<KtNamedFunction>

/**
 * Specialized interface for Kotlin-to-X property transpilers.
 */
interface KtPropertyTranspiler : KtElementTranspiler<KtProperty>

/**
 * Specialized interface for Kotlin-to-X expression transpilers.
 */
interface KtExpressionTranspiler : KtElementTranspiler<KtExpression> {
    /**
     * Returns the class or object that owns the current expression being transpiled.
     */
    fun getOwnerClass(): KtClassOrObject?

    /**
     * Lowers an arbitrary Kotlin expression into its target language representation.
     */
    fun expr(e: KtExpression?): String

    /**
     * Transpiles a block of code (multiple statements).
     */
    fun transpileBlock(block: KtBlockExpression)

    fun transpileConstant(e: org.jetbrains.kotlin.psi.KtConstantExpression): String
    fun transpileStringTemplate(e: org.jetbrains.kotlin.psi.KtStringTemplateExpression): String
    fun transpileName(e: org.jetbrains.kotlin.psi.KtNameReferenceExpression): String
    fun transpileThis(e: org.jetbrains.kotlin.psi.KtThisExpression): String
    fun transpileDot(e: org.jetbrains.kotlin.psi.KtDotQualifiedExpression): String
    fun transpileSafeDot(e: org.jetbrains.kotlin.psi.KtSafeQualifiedExpression): String
    fun transpileCall(e: org.jetbrains.kotlin.psi.KtCallExpression): String
    fun transpileBinary(e: org.jetbrains.kotlin.psi.KtBinaryExpression): String
    fun transpilePrefix(e: org.jetbrains.kotlin.psi.KtPrefixExpression): String
    fun transpilePostfix(e: org.jetbrains.kotlin.psi.KtPostfixExpression): String
    fun transpileParenthesized(e: org.jetbrains.kotlin.psi.KtParenthesizedExpression): String
    fun transpileIf(e: org.jetbrains.kotlin.psi.KtIfExpression): String
    fun transpileWhen(e: org.jetbrains.kotlin.psi.KtWhenExpression): String
    fun transpileLambda(e: org.jetbrains.kotlin.psi.KtLambdaExpression): String
    fun transpileObjectLiteral(e: org.jetbrains.kotlin.psi.KtObjectLiteralExpression): String
    fun transpileArrayAccess(e: org.jetbrains.kotlin.psi.KtArrayAccessExpression): String
    fun transpileBlockExpr(e: org.jetbrains.kotlin.psi.KtBlockExpression): String
    fun transpileReturn(e: org.jetbrains.kotlin.psi.KtReturnExpression): String
    fun transpileThrow(e: org.jetbrains.kotlin.psi.KtThrowExpression): String
    fun transpileIs(e: org.jetbrains.kotlin.psi.KtIsExpression): String
    fun transpileBinaryWithTypeRHS(e: org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS): String
    fun transpileAnnotated(e: org.jetbrains.kotlin.psi.KtAnnotatedExpression): String
    fun transpileLabeled(e: org.jetbrains.kotlin.psi.KtLabeledExpression): String
    fun transpileCollectionLiteral(e: org.jetbrains.kotlin.psi.KtCollectionLiteralExpression): String
}
