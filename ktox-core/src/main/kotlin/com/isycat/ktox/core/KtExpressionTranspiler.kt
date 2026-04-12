package com.isycat.ktox.core

import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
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
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtParameter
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
        } else {
            val result = dispatch(element, context, Inline.AS_STATEMENT)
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
            is KtNamedFunction -> inlineOrOther { context.transpileDefault(e) }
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
    ) {
        throw KtoxUnsupportedException.forElement(declaration)
    }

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

        // Core: @ReplaceReferencesWithLiteral substitution (PSI map – current source files).
        getReplaceReferencesMap()[name]?.let { return renderReplacementLiteral(it) }

        // Core: @NativeName resolution via PSI symbol lookup across all source files.
        val resolved = resolveSourceSymbol(name)

        // Core: classpath fallback for @ReplaceReferencesWithLiteral on compiled top-level
        // properties (i.e. the symbol lives in a compiled dependency, not the current source set).
        if (resolved == null) {
            getSourceFile()?.let {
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
     * Resolves the `@NativeName` for a dot-call `receiver.funcName(...)`.
     */
    fun resolveCallNativeName(
        funcName: String,
        receiverExpr: KtExpression?,
    ): String? {
        val ownerClass = getOwnerClass()
        val receiverType =
            (receiverExpr as? KtNameReferenceExpression)?.let {
                receiverExpr.resolveLocalVariableType(it.getReferencedName())
            } ?: (receiverExpr as? KtThisExpression)?.let { ownerClass?.name }
        val resolved = resolveSourceSymbol(funcName)
        val receiverFqn =
            if (receiverType != null) {
                // Strip trailing `?` — nullable types (e.g. `Panel?`) share the same import
                // as their non-nullable counterpart (`Panel`).
                val normalizedType = receiverType.trimEnd('?')
                getSourceFile()?.let { f ->
                    val imports = f.importDirectives
                    val imported = imports.find { it.importedFqName?.shortName()?.asString() == normalizedType }
                    imported?.importedFqName?.asString()
                        ?: if (f.packageFqName.asString().isNotEmpty()) "${f.packageFqName.asString()}.$normalizedType" else normalizedType
                } ?: normalizedType
            } else {
                getReceiverFqn(receiverExpr)
            }
        return resolveNativeName(resolved, funcName, receiverFqn, null, getSourceFile())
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
        val op = when (token) {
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
        if (e.selectorExpression is KtNameReferenceExpression) {
            val access = resolveQualifiedPropertyAccess(e, isSetter = false, context)
            if (access != null && access.isFunctionCall) {
                return transpileQualifiedPropertyRead(e, access, context)
            }
        }
        return transpileDotFallback(e, context)
    }

    /**
     * Language-module-specific fallback for dot-qualified expressions that do not involve a
     * `@NativeName` getter call.  Core calls this from the default [transpileDot] after
     * NativeName interception; language modules implement all their language-specific logic here
     * (stdlib mappings, extension functions, method-call syntax, etc.).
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
        if (e.selectorExpression is KtNameReferenceExpression) {
            val access = resolveQualifiedPropertyAccess(e, isSetter = false, context)
            if (access != null && access.isFunctionCall) {
                return transpileQualifiedPropertyRead(e, access, context)
            }
        }
        return transpileSafeDotFallback(e, context)
    }

    /**
     * Language-module-specific fallback for safe dot-qualified expressions that do not involve a
     * `@NativeName` getter call.  Mirrors [transpileDotFallback] for the `?.` case.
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
     * Example: `@Dota2Class Foo(1, 2)` → overriding [KtClassTranspiler.transpileConstructorCall]
     */
    fun transpileCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = (e.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        if (isKnownNonConstructorCall(callee)) return transpileFunctionCall(e, context)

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
                            callee != null && callee.firstOrNull()?.isUpperCase() == true &&
                                e.typeArguments.isEmpty()
                        )
                }
            }
        if (!isConstructor) return transpileFunctionCall(e, context)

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
                    val setter = resolvePropertyAccess(resolved, propName, null, isSetter = true, getSourceFile())
                    if (setter.isFunctionCall) {
                        val rhs = e.right ?: return ""
                        return if (token == KtTokens.EQ) {
                            transpileBareMemberPropertyFunctionAssignment(
                                leftExpr, setter, asExpression(rhs, context), context)
                        } else {
                            val getter = resolvePropertyAccess(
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
            }
        }
        return context
            .getTranspiler(KtBinaryExpressionTranspiler::class)
            ?.asExpression(e, context)
            ?: throw IllegalStateException("No transpiler found for ${e::class.simpleName}")
    }

    /**
     * Resolves how the selected property of [qualified] (`a.prop` or `a?.prop`) is
     * accessed in the target language.
     *
     * Core calls this from:
     * - [transpileBinary] for `=` and compound assignments (`+=`, `-=`, etc.)
     * - [transpileDot] / [transpileSafeDot] for property reads
     *
     * The **default implementation** performs a language-agnostic `@NativeName` lookup via
     * [getReceiverFqn] + [resolvePropertyAccess], covering both source-defined symbols (PSI)
     * and compiled classpath dependencies.  Language modules override this to add
     * language-specific rules on top of the default (e.g. Lua/C++ custom getter bodies).
     *
     * Returns `null` when the property has no special accessor, causing callers to fall
     * through to normal field-access emission or the [KtBinaryExpressionTranspiler].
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
        val receiverFqn = getReceiverFqn(qualified.receiverExpression)
        val resolved = resolveSourceSymbol(propName)
        val access = resolvePropertyAccess(resolved, propName, receiverFqn, isSetter, getSourceFile())
        return access.takeIf { it.isFunctionCall }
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
        data class TopLevel(val name: String) : CallableReferenceKind()

        /**
         * `::companionFun` or `::objectMemberFun` — member of a Kotlin `object` or
         * `companion object`; emit as `OwnerName.memberName`.
         */
        data class ObjectMember(val ownerName: String, val name: String) : CallableReferenceKind()

        /**
         * `::instanceMethod` — instance method of the enclosing class (or an unresolved
         * name that may be an instance method); wrap with a language-specific lambda that
         * captures the implicit receiver (`this` / `self`).
         */
        data class InstanceMethod(val name: String) : CallableReferenceKind()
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
