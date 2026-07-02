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
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression

/** Integer type names (Kotlin + JVM-primitive forms) for [KtExpressionTranspiler.producesInteger]. */
private val INTEGER_TYPE_NAMES = setOf("Int", "Long", "Short", "Byte", "int", "long", "short", "byte")

/** Arithmetic operators that preserve integer-ness (Int op Int → Int), for `producesInteger`. */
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
                getTranspilerWriter().line(result)
            }
        }
    }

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
        return dispatch(e, context, Inline.AS_EXPRESSION) ?: ""
    }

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
            is KtDestructuringDeclaration -> inlineOrOther { transpileDestructuringDeclaration(e, context) }
            is KtWhileExpression -> inlineOrOther { transpileWhile(e, context) }
            is KtDoWhileExpression -> inlineOrOther { transpileDoWhile(e, context) }
            is KtForExpression -> inlineOrOther { transpileFor(e, context) }
            is KtBreakExpression -> inlineOrOther { transpileBreak(e, context) }
            is KtContinueExpression -> inlineOrOther { transpileContinue(e, context) }
            is KtTryExpression -> inlineOrOther { transpileTry(e, context) }
            // An anonymous function (`fun(a, b) { … }`, no name) used as an expression is a function
            // VALUE — emit it as one (language-specific). A named local function keeps the default path.
            is KtNamedFunction ->
                if (e.name == null) {
                    transpileAnonymousFunction(e, context)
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

        // Core: @ReplaceReferencesWithLiteral substitution (PSI map – current source files).
        getReplaceReferencesMap()[name]?.let { return renderReplacementLiteral(it) }

        // Core: @NativeName resolution via PSI symbol lookup across all source files.
        val resolved = resolveSourceSymbol(name)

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
        // (e.g. a @PanoramaView's inherited `visible`). The language module decides the receiver.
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
     * Resolves the fully-qualified name (FQN) of the receiver of an expression,
     * consulting:
     * 1. Chained qualified access: recursively resolves `a.b` by getting the FQN of `a`
     *    and looking up the return type of property `b`'s getter via classpath reflection.
     *    Handles both `.` and `?.` chains of arbitrary depth.
     * 2. Local-scope type of the receiver (e.g. function-parameter type annotation).
     * 3. This expression (current class name).
     * 4. Guessing from the receiver name if it's a class/object name.
     */
    fun getReceiverFqn(receiver: KtExpression?): String? {
        if (receiver == null) return null

        // Strip !! (not-null assertion) — it does not change the receiver type.
        if (receiver is KtPostfixExpression && receiver.operationReference.text == "!!") {
            return getReceiverFqn(receiver.baseExpression)
        }

        // Handle chained qualified access: `a.b` or `a?.b` — resolve FQN of `a`, then look
        // up the return type of `b`'s property getter on that type. This enables resolving
        // NativeName on the *next* level, e.g. `it.assignedHero.isAlive` where we need the
        // FQN of `assignedHero`'s return type to look up `isAlive`'s NativeName.
        // Recurses through chains of arbitrary length.
        if (receiver is KtDotQualifiedExpression || receiver is KtSafeQualifiedExpression) {
            val qualExpr = receiver as org.jetbrains.kotlin.psi.KtQualifiedExpression
            val innerFqn = getReceiverFqn(qualExpr.receiverExpression) ?: return null
            val selector = qualExpr.selectorExpression
            // Property access: look up getter or direct method with that name.
            if (selector is KtNameReferenceExpression) {
                val propName = selector.getReferencedName()
                val getterName = "get${propName.replaceFirstChar { it.uppercaseChar() }}"
                return resolveMethodReturnTypeFromClasspath(innerFqn, getterName)
                    ?: resolveMethodReturnTypeFromClasspath(innerFqn, propName)
                    // A `const val` (e.g. `GameConfig.BOSS_WAVE_INTERVAL`) is a static final FIELD with no
                    // getter, so the method lookups above miss it — fall back to the field's type.
                    ?: resolveFieldTypeFromClasspath(innerFqn, propName)
            }
            // Method call: resolve the return type of the called method on the inner type.
            if (selector is KtCallExpression) {
                val funcName =
                    (selector.calleeExpression as? KtNameReferenceExpression)
                        ?.getReferencedName() ?: return null
                return resolveMethodReturnTypeFromClasspath(innerFqn, funcName)
            }
            return null
        }

        // Bare (receiver-less) function-call result as receiver: `foo().member` — resolve the top-level
        // function's return type so @NativeName members still resolve on the result. (A qualified call
        // `a.b().member` is a KtDotQualifiedExpression and is handled above; this is the no-receiver case.)
        if (receiver is KtCallExpression) {
            val funcName =
                (receiver.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                    ?: return null
            val file = getSourceFile() ?: return null
            return resolveTopLevelFunctionReturnType(file, funcName)
        }

        val ownerClass = getOwnerClass()
        val receiverType =
            (receiver as? KtNameReferenceExpression)?.let {
                receiver.resolveLocalVariableType(it.getReferencedName())
            } ?: (receiver as? KtThisExpression)?.let {
                ownerClass?.name
            } ?: (receiver as? KtNameReferenceExpression)?.getReferencedName() // Guess if it's a class/object name

        if (receiverType == null) return null

        // Strip trailing `?` — nullable types share the same import as non-nullable.
        val normalizedType = receiverType.trimEnd('?')

        // If the type is already a fully-qualified name (contains '.') — e.g. returned by
        // resolveMethodReturnTypeFromClasspath — use it directly without prepending the file package.
        if (normalizedType.contains('.')) return normalizedType

        val f = getSourceFile() ?: return normalizedType
        val imports = f.importDirectives
        val imported = imports.find { it.importedFqName?.shortName()?.asString() == normalizedType }
        return imported?.importedFqName?.asString()
            ?: if (f.packageFqName.asString().isNotEmpty()) "${f.packageFqName.asString()}.$normalizedType" else normalizedType
    }

    /**
     * True when [expr] statically produces a Kotlin integer type (Int/Long/Short/Byte). Language-agnostic
     * type classification (it emits nothing): a language backend uses it to decide HOW to lower division —
     * Kotlin integer division truncates toward zero, but Lua's `/` is always floating-point and JS's `/`
     * likewise (cpp's native int `/` already truncates). Conservative: true ONLY when the type is known to
     * be integral — an integer literal, a unary minus of one, an integer-typed local/member/`const`, or
     * integer arithmetic of those. An unknown type returns false so the division stays a plain `/` and a
     * float is never wrongly truncated.
     */
    fun producesInteger(expr: KtExpression?): Boolean =
        when (val e = (expr as? KtParenthesizedExpression)?.expression ?: expr) {
            null -> false
            is KtConstantExpression -> e.node.elementType == KtNodeTypes.INTEGER_CONSTANT
            is KtPrefixExpression -> e.operationToken == KtTokens.MINUS && producesInteger(e.baseExpression)
            is KtBinaryExpression ->
                e.operationToken in INTEGER_ARITHMETIC_OPS &&
                    producesInteger(e.left) &&
                    producesInteger(e.right)
            is KtNameReferenceExpression -> {
                val name = e.getReferencedName()
                isIntegerTypeName(e.resolveLocalVariableType(name)) ||
                    (resolveSourceSymbol(name) as? KtProperty)?.let { integerProperty(it) } == true
            }
            // Qualified property/const (e.g. `GameConfig.BOSS_WAVE_INTERVAL`) or a call result.
            // A `.toInt()`/`.toLong()`/… conversion is integral whatever the receiver's type resolves to.
            is KtDotQualifiedExpression ->
                isIntegerConversionCall(e.selectorExpression) || isIntegerTypeName(getReceiverFqn(e))
            is KtCallExpression -> isIntegerConversionCall(e) || isIntegerTypeName(getReceiverFqn(e))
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
                    val imports = f.importDirectives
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
        file.importDirectives
            .find { it.importedFqName?.shortName()?.asString() == typeName }
            ?.importedFqName
            ?.asString()
            ?.let { return it }
        val pkg = file.packageFqName.asString()
        return if (pkg.isNotEmpty()) "$pkg.$typeName" else typeName
    }

    /**
     * Resolves the `@NativeName` for a dot-call `receiver.funcName(...)`.
     */
    fun resolveCallNativeName(
        funcName: String,
        receiverExpr: KtExpression?,
        args: List<org.jetbrains.kotlin.psi.ValueArgument>? = null,
    ): String? {
        val ownerClass = getOwnerClass()
        val receiverType =
            (receiverExpr as? KtNameReferenceExpression)?.let {
                receiverExpr.resolveLocalVariableType(it.getReferencedName())
            } ?: (receiverExpr as? KtThisExpression)?.let { ownerClass?.name }
        val receiverFqn =
            if (receiverType != null) {
                // Strip trailing `?` — nullable types (e.g. `Panel?`) share the same import
                // as their non-nullable counterpart (`Panel`).
                val normalizedType = receiverType.trimEnd('?')
                // The type may already be a fully-qualified name (e.g. from call-result type inference,
                // which returns FQNs). Only resolve a SIMPLE name via imports/package — prepending the
                // file's package to an already-qualified name would mangle it (`pkg.a.b.C`).
                if (normalizedType.contains('.')) {
                    normalizedType
                } else {
                    getSourceFile()?.let { f ->
                        val imports = f.importDirectives
                        val imported =
                            imports.find {
                                it.importedFqName?.shortName()?.asString() ==
                                    normalizedType
                            }
                        imported?.importedFqName?.asString()
                            ?: if (f.packageFqName.asString().isNotEmpty()) {
                                "${f.packageFqName.asString()}.$normalizedType"
                            } else {
                                normalizedType
                            }
                    } ?: normalizedType
                }
            } else {
                getReceiverFqn(receiverExpr)
            }
        // Resolve the called symbol SCOPED TO THE RECEIVER's type — never borrow a same-named function from
        // an UNRELATED type (@NativeName mandate: resolve by the receiver's type, not by bare name). Falls
        // back to a name lookup only when there is no receiver (a top-level / same-object call).
        val rawResolved = resolveSourceSymbolForReceiver(funcName, receiverFqn)
        // Argument types let resolveNativeName pick the OVERLOAD matching the call site (only consulted
        // when several methods share the name); null when the caller didn't supply the arguments.
        val argTypeFqns = args?.let { argumentTypeFqns(it) }
        // Overload resolution across a source/imported function and a same-named classpath member: if the
        // resolved source symbol is a function whose parameter types do NOT match the call's arguments
        // (a known reference-type mismatch), drop it so resolveNativeName falls through to the matching
        // classpath member. This lets a ktox-dota-lib extension overload (e.g. addNewModifier(KClass)) and
        // the native binding (addNewModifier(String)) coexist under one name — the call picks by arg type.
        val resolved =
            if (rawResolved is KtNamedFunction && argTypeFqns != null) {
                // Source overload resolution: among ALL same-named source functions, pick the one whose
                // parameter types match the call's arguments (the source analog of the classpath overload
                // matcher) — e.g. `@NativeName("AddByName") fun add(String)` vs `@NativeName("AddByCount")
                // fun add(Int)` called `add(5)` resolves to AddByCount. With a single resolution, fall back
                // to dropping it on a known mismatch so it can resolve to a classpath member instead (#4).
                val overloads = resolveSourceSymbols(funcName).filterIsInstance<KtNamedFunction>()
                if (overloads.size > 1) {
                    overloads.firstOrNull { sourceFunctionParamsMatch(it, argTypeFqns) }
                        ?: overloads.firstOrNull { !sourceFunctionHasKnownArgMismatch(it, argTypeFqns) }
                        ?: rawResolved
                } else if (sourceFunctionHasKnownArgMismatch(rawResolved, argTypeFqns)) {
                    null
                } else {
                    rawResolved
                }
            } else {
                rawResolved
            }
        // Prefer an IMPORTED classpath extension overload (e.g. a ktox-dota-lib `fun BaseNPC.addNewModifier(
        // …, KClass<out ModifierLua>, …)`) when no member of the receiver matches the call's args — the
        // classpath analog of the source-extension overload resolution above (#4 covered only source). Safe
        // to try unconditionally: it returns null unless a member mismatches AND an extension positively
        // matches, so it never hijacks a normal member call.
        if (resolved == null && argTypeFqns != null && receiverFqn != null) {
            getSourceFile()?.let { f ->
                resolveImportedExtensionNativeName(f, funcName, receiverFqn, argTypeFqns)?.let { return it }
            }
        }
        return resolveNativeName(resolved, funcName, receiverFqn, null, getSourceFile(), argTypeFqns)
    }

    /**
     * True when [fn]'s parameters POSITIVELY match the call's [argTypeFqns]: same arity, no known mismatch,
     * and at least one argument's type simple-name equals its parameter's — so overload selection picks the
     * specific matching overload rather than merely a non-conflicting one.
     */
    private fun sourceFunctionParamsMatch(
        fn: KtNamedFunction,
        argTypeFqns: List<String?>,
    ): Boolean {
        val params = fn.valueParameters
        if (params.size != argTypeFqns.size) return false
        if (sourceFunctionHasKnownArgMismatch(fn, argTypeFqns)) return false
        return params.indices.any { i ->
            val argSimple = argTypeFqns[i]?.substringAfterLast('.')?.trimEnd('?') ?: return@any false
            val paramSimple =
                params[i]
                    .typeReference
                    ?.text
                    ?.substringBefore(
                        "<",
                    )?.substringAfterLast('.')
                    ?.trim()
                    ?.trimEnd('?')
                    ?: return@any false
            paramSimple == argSimple
        }
    }

    /**
     * True when [fn]'s value parameters and the call's [argTypeFqns] are the same arity but at least one
     * argument has a KNOWN reference type whose simple name differs from the parameter's declared type
     * simple name — i.e. this overload can't accept the call. Scalar/numeric/unknown args never flag a
     * mismatch (their literal types are ambiguous), mirroring the classpath overload matcher.
     */
    private fun sourceFunctionHasKnownArgMismatch(
        fn: KtNamedFunction,
        argTypeFqns: List<String?>,
    ): Boolean {
        val params = fn.valueParameters
        if (params.size != argTypeFqns.size) return false
        for (i in params.indices) {
            val argFqn = argTypeFqns[i] ?: continue
            val argSimple = argFqn.substringAfterLast('.').trimEnd('?')
            val paramSimple =
                params[i]
                    .typeReference
                    ?.text
                    ?.substringBefore("<")
                    ?.substringAfterLast('.')
                    ?.trim()
                    ?.trimEnd('?')
                    ?: continue
            // Only NUMERIC-vs-NUMERIC is ambiguous (an Int literal may widen to Float/Long/Double/…); skip
            // those. A scalar arg against a non-numeric param (e.g. Int vs String) IS a real mismatch.
            if (isNumericSimpleName(argSimple) && isNumericSimpleName(paramSimple)) continue
            if (!paramSimple.equals(argSimple, ignoreCase = false)) return true
        }
        return false
    }

    private fun isNumericSimpleName(simple: String): Boolean =
        simple in setOf("Int", "Long", "Short", "Byte", "Double", "Float", "Number")

    /**
     * Best-effort resolution of each call argument's Kotlin type FQN, for overload selection. A `null`
     * entry means the type couldn't be determined (treated as a wildcard during matching). Literals are
     * mapped directly; everything else defers to [getReceiverFqn] (locals, members, call results, etc.).
     */
    fun argumentTypeFqns(args: List<org.jetbrains.kotlin.psi.ValueArgument>): List<String?> =
        args.map { arg ->
            when (val e = arg.getArgumentExpression()) {
                null -> null
                is KtStringTemplateExpression -> "kotlin.String"
                is KtClassLiteralExpression -> "kotlin.reflect.KClass"
                is KtConstantExpression -> constantTypeFqn(e)
                else -> getReceiverFqn(e)
            }
        }

    private fun constantTypeFqn(e: KtConstantExpression): String? {
        val t = e.text
        return when {
            t == "true" || t == "false" -> "kotlin.Boolean"
            t == "null" -> null
            t.startsWith("'") -> "kotlin.Char"
            t.endsWith("L") || t.endsWith("l") -> "kotlin.Long"
            t.endsWith("f") || t.endsWith("F") -> "kotlin.Float"
            t.contains('.') || t.contains('e') || t.contains('E') -> "kotlin.Double"
            else -> "kotlin.Int"
        }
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
        for (import in file.importDirectives) {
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
    fun ownerDeclaresMemberFunction(name: String): Boolean {
        val owner = getOwnerClass() ?: return false
        val declaresInBody =
            owner.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.any { it.name == name } == true
        if (declaresInBody) return true

        // Also count functions inherited from a compiled supertype. A `@PanoramaView` class extends
        // the Panorama `Panel`, whose native methods (`addClass` → `AddClass`, …) live on the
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
     * `@PanoramaView`'s `visible = false`, where `visible` is inherited from the Panorama `Panel`)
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
        val cap = name.replaceFirstChar { it.uppercaseChar() }
        for (cls in owner.collectClasspathSupertypes { resolveSourceSymbol(it) as? KtClassOrObject }) {
            val hasProperty =
                cls.methods.any { it.name == "get$cap" || it.name == "is$cap" || it.name == "set$cap" } ||
                    cls.fields.any { it.name == name }
            if (hasProperty) {
                // A `@get:NativeName` accessor lands the annotation on the getter METHOD → emit a getter CALL
                // on the receiver (`GetCaster()`). A bare `@NativeName` on the property lands on the
                // `name$annotations` carrier (not the getter), so the getter has none → a plain field access.
                cls.methods
                    .firstOrNull { it.name == "get$cap" || it.name == "is$cap" }
                    ?.nativeName()
                    ?.let { return "$it()" }
                return resolveNativeNameFromClasspath(cls.name, name) ?: name
            }
        }
        return null
    }

    /**
     * If the enclosing class inherits — but does not itself declare — a member **function** named [name]
     * from a compiled supertype, returns its native name (`@NativeName` if present, else [name]); else
     * `null`. The function analog of [ownerInheritedPropertyNativeName]: a bare call to an inherited member
     * (e.g. an `AbilityLua` subclass calling `getSpecialValueFor(...)`, inherited from the dota types) must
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
        for (cls in owner.collectClasspathSupertypes { resolveSourceSymbol(it) as? KtClassOrObject }) {
            val method = cls.methods.firstOrNull { it.name == name || it.name.startsWith("$name-") }
            if (method != null) return method.nativeName() ?: name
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
        val cap = name.replaceFirstChar { it.uppercaseChar() }
        for (cls in owner.collectClasspathSupertypes { resolveSourceSymbol(it) as? KtClassOrObject }) {
            // A `@set:NativeName` accessor lands the annotation on the setter METHOD → a setter call.
            cls.methods
                .firstOrNull { it.name == "set$cap" }
                ?.nativeName()
                ?.let { return it }
            // Property exists on this supertype but has no @set:NativeName setter → a plain field write.
            val hasProperty =
                cls.methods.any { it.name == "get$cap" || it.name == "is$cap" } ||
                    cls.fields.any { it.name == name }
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
    ): Boolean {
        if (funcName !in KotlinMetadata.MUTABLE_COLLECTION_FUNCTIONS) return true
        // Resolve the receiver's TYPE, not getReceiverFqn — for a bare name receiver getReceiverFqn
        // falls back to the variable NAME when the type is unknown, which would misread an inferred-type
        // collection (`val xs = mutableListOf<…>()`, a class property, …) as a user type and emit
        // `xs:add()` (a crash — Lua tables have no methods). An unresolved type → collection helper.
        val typeName =
            when (receiver) {
                is org.jetbrains.kotlin.psi.KtNameReferenceExpression ->
                    receiver.resolveLocalVariableType(receiver.getReferencedName())
                else -> getReceiverFqn(receiver)
            } ?: return true
        val simple =
            typeName
                .substringAfterLast('.')
                .substringBefore('<')
                .trimEnd('?')
                .trim()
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
    fun resolveSourceSymbol(name: String): KtNamedDeclaration? = null

    /**
     * All source-set declarations with simple [name] — used to pick the right OVERLOAD of a source-defined
     * `@NativeName` function by argument types. The default returns empty; language modules forward to their
     * file transpiler's `resolveSymbols`.
     */
    fun resolveSourceSymbols(name: String): List<KtNamedDeclaration> = emptyList()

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
        val symbols = resolveSourceSymbols(name)
        if (symbols.isEmpty()) return resolveSourceSymbol(name)
        // No receiver type to scope by (a bare / top-level / same-object call): historic first-match.
        if (receiverFqn == null) return symbols.first()
        val receiverSimple = receiverFqn.substringAfterLast('.').substringBefore('<').trimEnd('?')
        // The source member whose enclosing class IS the receiver's type — the correct receiver-scoped pick.
        symbols.firstOrNull { it.enclosingClassSimpleName() == receiverSimple }?.let { return it }
        // A top-level declaration (no owning type) is valid for any receiver (e.g. an imported top-level fn).
        symbols.firstOrNull { it.enclosingClassSimpleName() == null }?.let { return it }
        // The receiver IS a resolvable classpath type but NO source symbol belongs to it → do NOT borrow a
        // same-named member from an unrelated SOURCE type. Return null so @NativeName resolves on the
        // receiver's classpath type BY FQN (the @NativeName mandate: never cross-borrow by bare name).
        if (forNameOrPropertyType(receiverFqn) != null) return null
        // The receiver type isn't classpath-resolvable (e.g. receiverFqn is actually a val's FQN, or an
        // unresolved source type) → historic first-match rather than losing resolution entirely.
        return symbols.first()
    }

    /**
     * Fully resolves how `receiver.propName` is accessed — the RECEIVER-SCOPED native name and whether the
     * access is a function call — in ONE core call, so a language module never re-orchestrates the pieces
     * (getReceiverFqn → resolveSourceSymbolForReceiver → resolvePropertyAccess). @NativeName resolution is
     * owned by core and is identical for every target; the language only FORMATS the returned name/kind in
     * its own syntax (`recv:Name()` / `recv.Name` / `recv->Name()`). ALWAYS call this rather than the
     * pieces — re-orchestrating per language is how targets diverge and reintroduce cross-type borrows.
     */
    fun resolveMemberPropertyAccess(
        receiverExpr: KtExpression?,
        propName: String,
        isSetter: Boolean = false,
    ): PropertyAccessInfo {
        val receiverFqn = getReceiverFqn(receiverExpr)
        val resolved = resolveSourceSymbolForReceiver(propName, receiverFqn)
        return resolvePropertyAccess(resolved, propName, receiverFqn, isSetter, getSourceFile())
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
        transpileResolvedMemberRead(e, context)?.let { return it }
        return transpileDotFallback(e, context, resolveSelectorCallName(e))
    }

    /**
     * The FINAL target-language callee name for `receiver.func(...)` / `receiver?.func(...)` — the
     * `@NativeName` resolved by CORE against the RECEIVER's type, or the source name when no explicit
     * native name applies. `null` ONLY when the selector is not a call (no callee name exists). CORE
     * always computes this and passes it INTO the language fallbacks; the language emits it verbatim
     * (it never resolves and never falls back to the source name itself).
     */
    fun resolveSelectorCallName(e: KtQualifiedExpression): String? {
        val call = e.selectorExpression as? KtCallExpression ?: return null
        val funcName =
            (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                ?: call.calleeExpression?.text
                ?: return null
        return resolveCallNativeName(funcName, e.receiverExpression, call.valueArguments) ?: funcName
    }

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
        val selector = e.selectorExpression as? KtNameReferenceExpression ?: return null
        val propName = selector.getReferencedName()
        val receiverExpr = e.receiverExpression
        // 1. Enum-constant access (`DOTATeam.BADGUYS`, or `.value` on one) → a target-language CONSTANT.
        //    Core resolves both native names; the language formats (bare global vs class-qualified).
        resolveQualifiedEnumEntry(receiverExpr, propName)?.let { (classNative, entryNative) ->
            return transpileEnumEntryReference(classNative, entryNative)
        }
        val receiverFqn = getReceiverFqn(receiverExpr)
        // 2. A value class is erased to its underlying value: reading that single property is the identity.
        if (receiverFqn != null && valueClassUnderlyingProperty(receiverFqn) == propName) {
            return asExpression(receiverExpr, context)
        }
        // 3. A bare-global enum constant already IS its `.value` → identity.
        if (propName == "value" && receiverFqn != null && isBareGlobalEnum(receiverFqn)) {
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
        ): Pair<String?, String>? =
            resolveEnumEntryNativeName(enumFqn, entry)?.let { entryNative ->
                resolveEnumClassNativeName(enumFqn) to entryNative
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
     * interception did not fully resolve. Core calls this from the default [transpileDot] and passes
     * [resolvedCallName] — the FINAL callee name, already resolved by CORE against the receiver's
     * type (the `@NativeName` when one applies, else the source name; `null` only when the selector is
     * not a call). The language implements only its language-specific FORMATTING here (stdlib mappings,
     * scope functions, method-call syntax) and emits [resolvedCallName] verbatim — it never resolves and
     * never substitutes its own name.
     *
     * Example: `obj.method()`
     */
    fun transpileDotFallback(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
        resolvedCallName: String? = null,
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
        return transpileSafeDotFallback(e, context, resolveSelectorCallName(e))
    }

    /**
     * Language-module-specific fallback for safe dot-qualified expressions that core's member-read
     * interception did not fully resolve. Mirrors [transpileDotFallback] for the `?.` case —
     * [resolvedCallName] is the FINAL callee name already resolved by CORE against the receiver's
     * type; the language only formats and must never resolve.
     *
     * Example: `obj?.method()`
     */
    fun transpileSafeDotFallback(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
        resolvedCallName: String? = null,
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
     * Example: `@Dota2Class Foo(1, 2)` → overriding [KtClassTranspiler.transpileConstructorCall]
     */
    fun transpileCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = (e.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        if (isKnownNonConstructorCall(callee)) {
            return transpileFunctionCall(e, context, resolveBareCallName(callee, e))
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
                    // constructor call in that case.
                    e.isConstructorCall() ||
                        (
                            callee != null &&
                                callee.firstOrNull()?.isUpperCase() == true &&
                                e.typeArguments.isEmpty()
                        )
                }
            }
        if (!isConstructor) return transpileFunctionCall(e, context, resolveBareCallName(callee, e))

        // Core: Kotlin value/inline classes and typealiases are transparent wrappers
        // whose single-arg "constructor" call is replaced by the unwrapped argument.
        // e.g. `PlayerID(1)` → `1`  (PlayerID is a value class wrapping Int)
        if (callee != null && e.valueArguments.size == 1) {
            val file = e.containingFile as? org.jetbrains.kotlin.psi.KtFile
            if (file != null && isValueClassOrTypealias(callee, file)) {
                return asExpression(e.valueArguments[0].getArgumentExpression(), context)
            }
        }

        if (callee != null) {
            context.findClassTranspilerOverride(callee)?.let {
                return it.transpileConstructorCall(e, context)
            }
        }
        return transpileConstructorCall(e, context, resolveBareCallName(callee, e))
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
     * a constructor call. [resolvedCalleeName] is the FINAL callee name, already resolved by CORE
     * (the `@NativeName` when one applies — source or classpath, overload-aware — else the source name;
     * `null` only when the callee is not a simple name) — the language emits it verbatim for plain-call
     * emission and must never resolve.
     * Example: `foo(1, 2)`
     */
    fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
        resolvedCalleeName: String? = null,
    ): String

    /**
     * The FINAL target-language callee name for a BARE (receiver-less) call — the `@NativeName` resolved
     * by CORE, or the source name when no explicit native name applies. `null` ONLY when the callee is
     * not a simple name. CORE always computes this and passes it into [transpileFunctionCall]; the
     * language emits it verbatim.
     */
    fun resolveBareCallName(
        callee: String?,
        e: KtCallExpression,
    ): String? = callee?.let { resolveCallNativeName(it, null, e.valueArguments) ?: it }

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
                val resolved = resolveSourceSymbol(propName)
                if (resolved != null &&
                    (resolved is KtProperty || resolved is KtParameter) &&
                    !leftExpr.isShadowedByLocalBinding(propName)
                ) {
                    val setter =
                        resolvePropertyAccess(resolved, propName, null, isSetter = true, getSourceFile())
                    if (setter.isFunctionCall) {
                        val rhs = e.right ?: return ""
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
                            val getterExpr = transpileBarePropertyFunctionRead(leftExpr, getter, context)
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
        val receiver = asExpression(qualified.receiverExpression, context)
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
        return emitGuardedQualifiedAssignment(receiver, writeAccess, newValue, context)
    }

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
            if (writeAccess.isFunctionCall) {
                "$receiver.${writeAccess.name}($newValue)"
            } else {
                "$receiver.${writeAccess.name} = $newValue"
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
        /** Compound-assignment operator tokens that may require setter dispatch. */
        val COMPOUND_ASSIGN_TOKENS: Set<IElementType> =
            setOf(
                KtTokens.PLUSEQ,
                KtTokens.MINUSEQ,
                KtTokens.MULTEQ,
                KtTokens.DIVEQ,
                KtTokens.PERCEQ,
            )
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
        statements.dropLast(1).forEach { bodyTranspiler.transpile(it, context, AsImplicitReturn.NO) }
        // The last statement is the implicit return value in Kotlin lambdas.
        statements.lastOrNull()?.let { bodyTranspiler.transpile(it, context, AsImplicitReturn.YES) }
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
            is KtThrowExpression, is KtTryExpression,
            // A bare block — delegate to normal statement handling.
            is KtBlockExpression,
            -> {
                transpile(expression, context)
                return
            }

            else -> {
                Unit
            }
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
        resolvedCalleeName: String? = null,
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
        ) : CallableReferenceKind()

        /**
         * `::instanceMethod` — instance method of the enclosing class (or an unresolved
         * name that may be an instance method); wrap with a language-specific lambda that
         * captures the implicit receiver (`this` / `self`).
         */
        data class InstanceMethod(
            val name: String,
        ) : CallableReferenceKind()
    }

    /**
     * Resolves the [CallableReferenceKind] for a bare `::name` callable reference.
     *
     * Resolution order:
     * 1. **PSI (source files)**: [resolveSourceSymbol] finds the declaration.
     *    - `parent is KtFile`  → [CallableReferenceKind.TopLevel]
     *    - `parent.parent is KtObjectDeclaration`  → [CallableReferenceKind.ObjectMember]
     *      (uses the companion's enclosing class name or the object's own name)
     *    - anything else  → [CallableReferenceKind.InstanceMethod]
     * 2. **Import FQN (classpath/JAR)**: when PSI has no useful parent (e.g., a mock
     *    created from a compiled JAR), look at the import via [resolveFqn] on
     *    [getSourceFile].
     *    - FQN contains `.Companion.`  → [CallableReferenceKind.ObjectMember] with the
     *      class name extracted from the FQN
     *    - FQN prefix ends with `Kt`  → [CallableReferenceKind.TopLevel] (Kotlin JVM
     *      convention for file-level functions)
     *    - otherwise  → [CallableReferenceKind.InstanceMethod] (safest fallback)
     */
    fun resolveCallableReferenceKind(name: String): CallableReferenceKind {
        // ── 1. PSI-based (source files) ──────────────────────────────────────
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
                        return CallableReferenceKind.ObjectMember(ownerName, name)
                    }
                }
            }
            // Resolved but parent is not KtFile or KtObjectDeclaration
            // (e.g. a PSI mock created from a classpath JAR method — no real parent chain)
            // Fall through to FQN check before giving up.
        }

        // ── 2. FQN-based (classpath / import resolution) ──────────────────────
        val sourceFile = getSourceFile()
        if (sourceFile != null) {
            val fqn = resolveFqn(name, sourceFile)
            if (fqn != null) {
                // Companion member: `com.example.Cat.Companion.methodName`
                val companionIdx = fqn.indexOf(".Companion.")
                if (companionIdx >= 0) {
                    val className = fqn.substring(0, companionIdx).substringAfterLast('.')
                    return CallableReferenceKind.ObjectMember(className, name)
                }
                // Top-level Kotlin function: owner class is a `*Kt` file facade
                val ownerFqn = fqn.substringBeforeLast('.', missingDelimiterValue = "")
                if (ownerFqn.isNotEmpty() && ownerFqn.endsWith("Kt")) {
                    return CallableReferenceKind.TopLevel(name)
                }
            }
        }

        // ── 3. Fallback: treat as instance method of the implicit receiver ────
        return CallableReferenceKind.InstanceMethod(name)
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
     * For [CallableReferenceKind.ObjectMember], core emits `ownerName.memberName` —
     * a language-agnostic qualified-name form that all three targets support.
     */
    fun transpileCallableReference(
        e: KtCallableReferenceExpression,
        context: TranspilerContext,
    ): String {
        val name = e.callableReference.getReferencedName()
        val receiver = e.receiverExpression
        return if (receiver != null) {
            transpileExplicitReceiverCallableReference(e, asExpression(receiver, context), name, context)
        } else {
            when (val kind = resolveCallableReferenceKind(name)) {
                is CallableReferenceKind.TopLevel -> kind.name
                is CallableReferenceKind.ObjectMember -> "${ kind.ownerName }.${ kind.name }"
                is CallableReferenceKind.InstanceMethod ->
                    transpileBoundCallableReference(e, kind.name, context)
            }
        }
    }

    /**
     * Lowers a class literal `Foo::class` to a reference to the class itself. ktox targets have no
     * runtime KClass/reflection object, so the class literal is simply the class reference — its global
     * table in Lua/JS, the type name in C++ — i.e. the transpilation of the receiver expression. A
     * one-line conversion shared by every language. This is what lets a `@Dota2Class` be handed to the
     * name-accepting Dota overloads, which read its transpiler-injected `__dota_class_name` off the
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
