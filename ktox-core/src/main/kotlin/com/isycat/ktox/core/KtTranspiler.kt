package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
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
    fun transpileExpression(e: KtExpression?): String {
        if (e == null) return transpileNull()
        return when (e) {
            is KtConstantExpression -> transpileConstant(e)
            is KtStringTemplateExpression -> transpileStringTemplate(e)
            is KtNameReferenceExpression -> transpileName(e)
            is KtThisExpression -> transpileThis(e)
            is KtDotQualifiedExpression -> transpileDot(e)
            is KtSafeQualifiedExpression -> transpileSafeDot(e)
            is KtCallExpression -> transpileCall(e)
            is KtBinaryExpression -> transpileBinary(e)
            is KtPrefixExpression -> transpilePrefix(e)
            is KtPostfixExpression -> transpilePostfix(e)
            is KtParenthesizedExpression -> transpileParenthesized(e)
            is KtIfExpression -> transpileIf(e, asStatement = false)
            is KtWhenExpression -> transpileWhen(e, asStatement = false)
            is KtLambdaExpression -> transpileLambda(e)
            is KtObjectLiteralExpression -> transpileObjectLiteral(e)
            is KtArrayAccessExpression -> transpileArrayAccess(e)
            is KtBlockExpression -> transpileBlockExpr(e)
            is KtReturnExpression -> transpileReturn(e)
            is KtThrowExpression -> transpileThrow(e)
            is KtIsExpression -> transpileIs(e)
            is KtBinaryExpressionWithTypeRHS -> transpileBinaryWithTypeRHS(e)
            is KtAnnotatedExpression -> transpileAnnotated(e)
            is KtLabeledExpression -> transpileLabeled(e)
            is KtCollectionLiteralExpression -> transpileCollectionLiteral(e)
            else -> transpileOther(e)
        }
    }

    /**
     * Transpile a block body, writing each statement on its own line(s).
     */
    fun transpileBlock(block: KtBlockExpression) {
        for (statement in block.statements) {
            transpileStatement(statement)
        }
    }

    /**
     * Transpile a single statement, ensuring source line hints are set.
     */
    fun transpileStatement(statement: KtExpression) {
        // Tag the writer with the Kotlin source line so the mapping is populated.
        getTranspilerWriter().sourceLineHint = statement.kotlinLine()
        
        // Handle block expressions specially when they appear as statements: 
        // we want to transpile their contents, not wrap them in (function() end)()
        if (statement is KtBlockExpression) {
            transpileBlock(statement)
        } else {
            doTranspileStatement(statement)
        }
    }

    /**
     * Returns the writer for the transpiler.
     */
    fun getTranspilerWriter(): BaseTranspilerWriter

    /**
     * Target-specific statement transpilation logic.
     */
    fun doTranspileStatement(stmt: KtExpression) {
        when (stmt) {
            is KtReturnExpression -> {
                val text = transpileReturn(stmt)
                if (text.isNotEmpty()) getTranspilerWriter().line(text)
            }
            is KtProperty -> transpileLocalProperty(stmt)
            is KtIfExpression -> transpileIf(stmt, asStatement = true)
            is KtWhenExpression -> transpileWhen(stmt, asStatement = true)
            is KtWhileExpression -> transpileWhile(stmt)
            is KtDoWhileExpression -> transpileDoWhile(stmt)
            is KtForExpression -> transpileFor(stmt)
            is KtBreakExpression -> transpileBreak(stmt)
            is KtContinueExpression -> transpileContinue(stmt)
            is KtThrowExpression -> {
                val text = transpileThrow(stmt)
                if (text.isNotEmpty()) getTranspilerWriter().line(text)
            }
            is KtTryExpression -> transpileTry(stmt)
            is KtBlockExpression -> transpileBlock(stmt)
            is KtCallExpression -> {
                val text = transpileCall(stmt)
                if (text.isNotEmpty()) getTranspilerWriter().line(text)
            }
            else -> transpileGenericStatement(stmt)
        }
    }

    fun transpileLocalProperty(stmt: KtProperty)
    fun transpileWhile(stmt: KtWhileExpression)
    fun transpileDoWhile(stmt: KtDoWhileExpression)
    fun transpileFor(stmt: KtForExpression)
    fun transpileBreak(stmt: KtBreakExpression)
    fun transpileContinue(stmt: KtContinueExpression)
    fun transpileTry(stmt: KtTryExpression)
    fun transpileGenericStatement(stmt: KtExpression)

    fun transpileConstant(e: KtConstantExpression): String
    fun transpileStringTemplate(e: KtStringTemplateExpression): String
    fun transpileName(e: KtNameReferenceExpression): String
    fun transpileThis(e: KtThisExpression): String
    fun transpileDot(e: KtDotQualifiedExpression): String
    fun transpileSafeDot(e: KtSafeQualifiedExpression): String
    fun transpileCall(e: KtCallExpression): String {
        return ""
    }

    fun transpileBinary(e: KtBinaryExpression): String
    fun transpilePrefix(e: KtPrefixExpression): String
    fun transpilePostfix(e: KtPostfixExpression): String
    fun transpileParenthesized(e: KtParenthesizedExpression): String
    fun transpileIf(e: KtIfExpression, asStatement: Boolean): String
    fun transpileWhen(e: KtWhenExpression, asStatement: Boolean): String
    fun transpileLambda(e: KtLambdaExpression): String
    fun transpileObjectLiteral(e: KtObjectLiteralExpression): String
    fun transpileArrayAccess(e: KtArrayAccessExpression): String
    fun transpileBlockExpr(e: KtBlockExpression): String
    fun transpileReturn(e: KtReturnExpression): String
    fun transpileThrow(e: KtThrowExpression): String
    fun transpileIs(e: KtIsExpression): String
    fun transpileBinaryWithTypeRHS(e: KtBinaryExpressionWithTypeRHS): String
    fun transpileAnnotated(e: KtAnnotatedExpression): String
    fun transpileLabeled(e: KtLabeledExpression): String
    fun transpileCollectionLiteral(e: KtCollectionLiteralExpression): String
    fun transpileNull(): String
    fun transpileOther(e: KtExpression?): String
}
