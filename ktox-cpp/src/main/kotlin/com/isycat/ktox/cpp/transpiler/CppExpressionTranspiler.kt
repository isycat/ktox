package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.standardLibraryTopLevelPackage
import com.isycat.ktox.core.stdlibVarargArguments
import com.isycat.ktox.core.withValueStamps
import com.isycat.ktox.core.AsImplicitReturn
import com.isycat.ktox.core.asElvisWithJump
import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.KtoxResolution
import com.isycat.ktox.core.KtArgumentReorderer
import com.isycat.ktox.core.KtSymbolResolver
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.declaredExtensionReceiverPrefix
import com.isycat.ktox.core.KtoxStringSurface
import com.isycat.ktox.core.charMember
import com.isycat.ktox.core.tupleComponentIndex
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isLocalVariableName
import com.isycat.ktox.core.isScopeFunctionCall
import com.isycat.ktox.core.resolveLocalPropertyDeclaration
import com.isycat.ktox.core.isStdlibEligibleCall
import com.isycat.ktox.core.isStdlibEligibleMember
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.nativeName
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.resolveNativeName
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToSetType
import com.isycat.ktox.core.usesBackingField
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtPrefixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameStringTemplateEntry
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtSuperExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression

class CppExpressionTranspiler(
    internal val writer: CppWriter,
    private val ownerClass: KtClassOrObject?,
    private val fileTranspiler: CppFileTranspiler,
    /** When non-null, `this` expressions inside the body are rendered as this alias (e.g. `"self"` for extension functions). */
    private val receiverAlias: String? = null,
    /** True when the [receiverAlias] binds a reference (std::shared_ptr) — member access is `->`. */
    private val receiverAliasIsPointer: Boolean = false,
) : KtExpressionTranspiler {
    /** Exposes the file transpiler for use in companion transpilers (e.g. CppBinaryExpressionTranspiler). */
    val fileTranspilerRef: CppFileTranspiler get() = fileTranspiler

    // ── Reference-model classification ────────────────────────────────────────
    // User classes emit as std::shared_ptr (see CppTypeModel). Emission decisions that depend
    // on an EXPRESSION's shape — '.' vs '->', ktox::eq routing, pointer casts — ask these
    // helpers. Only a POSITIVE classification changes emission: an unresolved type keeps
    // today's value shapes, and any mismatch fails the C++ compile loudly, never silently.

    /** The runtime's primitive (core's RUNTIME_PRIMITIVE): the runtime's function of that name over the arguments. */
    override fun transpileRuntimePrimitive(
        name: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String = "ktox::$name(${buildArgList(call, context)})"

    /** The declared/proven Kotlin type of [expr] (`?`-marked when nullable), or null. */
    private fun typeNameOf(expr: KtExpression): String? {
        // An object literal's type IS its supertype for every emission decision — the anonymous
        // type has no FQN for the analysis oracle to answer.
        if (expr is KtObjectLiteralExpression) return objectLiteralSuperName(expr)
        if (expr is KtNameReferenceExpression) {
            expr
                .resolveLocalPropertyDeclaration(expr.getReferencedName())
                ?.initializer
                ?.let { it as? KtObjectLiteralExpression }
                ?.let { return objectLiteralSuperName(it) }
        }
        com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(expr)?.let { return it }
        com.isycat.ktox.core.KtoxAnalysis.anonymousObjectSupertypeFqnOf(expr)?.let { return it }
        if (expr is KtNameReferenceExpression) {
            expr.resolveLocalVariableType(expr.getReferencedName())?.let { return it }
        }
        return null
    }

    private fun objectLiteralSuperName(e: KtObjectLiteralExpression): String? =
        e.objectDeclaration.superTypeListEntries
            .firstOrNull()
            ?.typeReference
            ?.typeElement
            ?.text
            ?.substringBefore('<')
            ?.trim()

    /** True when [expr] is a NON-NULL reference (a bare std::shared_ptr value). */
    internal fun exprIsPointer(expr: KtExpression?): Boolean {
        if (expr == null) return false
        val raw = typeNameOf(expr) ?: return false
        return !raw.trim().endsWith("?") && fileTranspiler.isReferenceType(raw)
    }

    /** True when [expr] is a reference, nullable or not (shared_ptr, possibly optional-wrapped). */
    internal fun exprIsPointerish(expr: KtExpression?): Boolean {
        if (expr == null) return false
        return fileTranspiler.isReferenceType(typeNameOf(expr))
    }

    /** True when analysis PROVES [expr] non-nullable (unknown types answer false). */
    private fun exprIsProvenNonNullable(expr: KtExpression?): Boolean {
        if (expr == null) return false
        val t = typeNameOf(expr) ?: return false
        return !t.trim().endsWith("?")
    }

    /**
     * The member-access separator for a receiver: `->` for `this`, for a pointer-bound receiver
     * alias, and for any expression POSITIVELY classified as a non-null reference; `.` otherwise.
     */
    internal fun memberSep(
        receiverExpr: KtExpression?,
        receiverStr: String,
    ): String =
        when {
            receiverStr == "this" -> "->"
            // A `this@Outer` inside an object literal's member: the enclosing instance the struct captured, a shared
            // reference ([transpileThis]).
            receiverExpr is KtThisExpression && receiverExpr.getUserData(KtoxLoweringPass.THIS_TARGET)?.let { it !== ownerClass } == true -> "->"
            receiverAlias != null && receiverStr == receiverAlias && receiverAliasIsPointer -> "->"
            exprIsPointer(receiverExpr) -> "->"
            // A local holding an object literal: every one with members this target builds as a shared object, whose
            // anonymous type names no class, and the value is the reference all the same.
            holdsSharedObjectLiteral(receiverExpr) -> "->"
            else -> "."
        }

    private fun holdsSharedObjectLiteral(expr: KtExpression?): Boolean {
        val ref = expr as? KtNameReferenceExpression ?: return false
        val literal = ref.resolveLocalPropertyDeclaration(ref.getReferencedName())?.initializer as? KtObjectLiteralExpression ?: return false
        return literal.getUserData(KtoxLoweringPass.PLAIN_OBJECT) != true
    }

    override fun getOwnerClass(): KtClassOrObject? = ownerClass

    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    // ── Core authority hooks ──────────────────────────────────────────────────
    // Expose file-level context so core's default transpileName can handle
    // @ReplaceReferencesWithLiteral and @NativeName without any logic here.

    override fun getReplaceReferencesMap(): Map<String, String> = fileTranspiler.replaceReferencesMap

    override fun getSourceFile(): KtFile = fileTranspiler.file

    /**
     * Delegates to [KtFileTranspiler.resolveSymbol] — the single canonical PSI
     * symbol-lookup implementation shared by all language modules.
     */
    override fun resolution(): KtoxResolution = fileTranspiler.resolution

    // -------------------------------------------------------------------------
    // Core overrides: transpile() and asExpression() use our own C++ dispatch
    // to add semicolons for statement context.
    // -------------------------------------------------------------------------

    override fun transpile(
        element: KtExpression,
        context: TranspilerContext,
    ) {
        writer.sourceLineHint = element.kotlinLine()

        if (element is KtBlockExpression) {
            transpileBlock(element, context)
            return
        }

        // `lhs ?: <jump>` in statement position: the jump is a statement and cannot sit inside
        // value_or(...) - lower to an optional guard (same hook the base dispatch consults).
        if (tryTranspileJumpElvisStatement(element, context)) return

        // Statement-only constructs: write directly to the writer (Unit-returning methods).
        when (element) {
            is KtNamedFunction -> {
                transpileLocalFunction(element, context)
                return
            }

            is KtProperty -> {
                transpileLocalProperty(element, context)
                return
            }

            is KtDestructuringDeclaration -> {
                transpileDestructuringDeclaration(element, context)
                return
            }

            is KtWhileExpression -> {
                transpileWhile(element, context)
                return
            }

            is KtDoWhileExpression -> {
                transpileDoWhile(element, context)
                return
            }

            is KtForExpression -> {
                transpileFor(element, context)
                return
            }

            is KtBreakExpression -> {
                transpileBreak(element, context)
                return
            }

            is KtContinueExpression -> {
                transpileContinue(element, context)
                return
            }

            is KtTryExpression -> {
                transpileTry(element, context)
                return
            }

            // A labelled loop is a loop: its label names a jump target the lowering resolved.
            is KtLabeledExpression -> {
                val base = element.baseExpression
                if (base is org.jetbrains.kotlin.psi.KtLoopExpression) {
                    transpile(base, context)
                    return
                }
            }
        }

        // Expression-statements: get string, then add C++ semicolon.
        val result = cppDispatch(element, context, Inline.AS_STATEMENT)
        if (result != null && result.isNotEmpty()) {
            val trimmed = result.trimEnd()
            if (trimmed.endsWith(";") || isBlockStatement(trimmed)) {
                writer.line(trimmed)
            } else {
                writer.line("$trimmed;")
            }
        }
    }

    /**
     * Whether [statement] is a braced BLOCK, which closes itself, rather than an expression that happens to end in a
     * brace.
     *
     * The rule was "ends with `}`", and a braced initializer ends with one too: `return ktox::List<int32_t>{4, 9, 2}`
     * went out without its semicolon and the translation unit stopped there. What closes itself is a block, and a
     * block is what the statement STARTS as.
     */
    private fun isBlockStatement(statement: String): Boolean {
        if (!statement.endsWith("}")) return false
        val head = statement.takeWhile { it.isLetter() || it == '{' }
        return head in BLOCK_STATEMENT_HEADS
    }

    override fun asExpression(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return transpileNull()
        return withValueStamps(e, cppDispatch(e, context, Inline.AS_EXPRESSION) ?: "", context)
    }

    private fun cppDispatch(
        e: KtExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String? =
        when (e) {
            is KtConstantExpression -> transpileConstant(e, context)
            is KtStringTemplateExpression -> transpileStringTemplate(e, context)
            is KtNameReferenceExpression ->
                enumCompanionFace(e) ?: objectAsValue(e) ?: interfacePropertyRead(e) ?: narrowedToSmartCast(e, transpileName(e, context))
            is KtThisExpression -> transpileThis(e, context)
            is KtSuperExpression -> transpileSuper(e, context)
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
            is KtNamedFunction -> transpileAnonymousFunction(e, context)
            is KtCallableReferenceExpression -> topLevelReferenceInClass(e) ?: transpileCallableReference(e, context)
            is org.jetbrains.kotlin.psi.KtClassLiteralExpression -> transpileClassLiteral(e, context)
            is KtObjectLiteralExpression ->
                if (e.getUserData(KtoxLoweringPass.PLAIN_OBJECT) == true) transpilePlainObject(e, context) else transpileObjectLiteral(e, context)
            is KtArrayAccessExpression -> transpileArrayAccess(e, context)
            is KtBlockExpression -> transpileBlockExpression(e, context)
            is KtReturnExpression -> transpileReturn(e, context)
            is KtTryExpression -> transpileTryAsExpression(e, context)
            is KtThrowExpression -> transpileThrow(e, context)
            is KtIsExpression -> transpileIs(e, context)
            is KtBinaryExpressionWithTypeRHS -> transpileBinaryWithTypeRHS(e, context)
            // The annotation does not survive emission, and its base keeps this position, as core's dispatch keeps it: a
            // STATEMENT `@Suppress(...) if (...) { error(...) }` went out as a conditional expression whose throwing
            // branch C++ could not type.
            is KtAnnotatedExpression ->
                if (inline.value) e.baseExpression?.let { cppDispatch(it, context, inline) } ?: "" else transpileAnnotated(e, context)
            is KtLabeledExpression -> transpileLabeled(e, context)
            is KtCollectionLiteralExpression -> transpileCollectionLiteral(e, context)
            else -> transpileOther(e, context)
        }

    // -------------------------------------------------------------------------
    // Block handling
    // -------------------------------------------------------------------------

    override fun transpileBlock(
        block: KtBlockExpression,
        context: TranspilerContext,
    ) {
        for (statement in block.statements) {
            transpile(statement, context)
        }
    }

    // -------------------------------------------------------------------------
    // Implicit return
    // -------------------------------------------------------------------------

    override fun transpileImplicitReturnValueExpression(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val result = asExpression(expression, context)
        writer.line("return $result;")
    }

    // -------------------------------------------------------------------------
    // Statement-only constructs (write to writer, return Unit)
    // -------------------------------------------------------------------------

    override fun transpileLocalProperty(
        property: KtProperty,
        context: TranspilerContext,
    ) {
        val name = property.name ?: return
        val typeRef = property.typeReference?.text
        val init = property.initializer
        // `val y = x ?: return` (elvis with a return/throw/break/continue RHS): the RHS is a
        // statement, not a value, so `x.value_or(<jump>)` is invalid C++ - evaluate once into a
        // temp, guard, then unwrap.
        init?.asElvisWithJump()?.let { (lhs, jump) ->
            val tmp = "__ktox_opt_$name"
            writer.line("auto $tmp = ${asExpression(lhs, context)};")
            writer.beginBlock("if (!$tmp.has_value())")
            transpile(jump, context)
            writer.endBlock()
            val keyword = if (property.isVar) "" else "const "
            writer.line("${keyword}auto $name = $tmp.value();")
            return
        }
        // A `var` or `val` initialized with a bare string literal deduces as `const char*` under
        // `auto`, which prevents later std::string assignments.  Use the explicit `std::string`
        // type whenever the initializer is a string template (including plain string literals).
        // The frontend's type (core's INFERRED_PROPERTY_TYPE) where C++'s own deduction answers another: a String from
        // any shape (a conditional of two literals is a `const char*`, which `taken + " "` cannot add), and a
        // conditional's or a try's value, whose branches deduce no common type where Kotlin names one.
        val inferred = property.getUserData(KtoxLoweringPass.INFERRED_PROPERTY_TYPE)
        // A local Kotlin types as Nothing (`val n = try { error("x") } finally { .. }`) never gets its value: the
        // initializer runs as a statement, and the name is a Never for the reads that follow it. The initializer's lambda
        // answers nothing, and `const auto n` of it was a void.
        if (inferred == "Nothing" && init != null) {
            writer.line("${asExpression(init, context)};")
            writer.line("const ktox::Never $name{};")
            return
        }
        val cppType =
            when {
                typeRef != null -> fileTranspiler.mapType(typeRef)
                init is KtStringTemplateExpression -> "std::string"
                inferred != null && (inferred == "String" || init is KtIfExpression || init is KtWhenExpression || init is KtTryExpression) ->
                    fileTranspiler.mapType(inferred)
                else -> "auto"
            }
        val keyword = if (property.isVar) "" else "const "
        // A local `var` an object literal captures (core's BOXED_LOCAL) lives in a shared box, so the literal's copy
        // and the function's reads name one variable; every reference to it renders `(*name)`.
        property.getUserData(KtoxLoweringPass.BOXED_LOCAL)?.let { boxed ->
            val type = fileTranspiler.mapType(boxed)
            writer.line("auto $name = std::make_shared<$type>(${init?.let { asExpression(it, context) } ?: ""});")
            return
        }
        if (init != null) {
            writer.line("$keyword$cppType $name = ${asExpression(init, context)};")
        } else {
            writer.line("$keyword$cppType $name;")
        }
    }

    /**
     * Lowers statement-position `lhs ?: <jump>` to an optional guard - the jump is a statement
     * and cannot sit inside `value_or(...)`.
     */
    override fun tryTranspileJumpElvisStatement(
        element: KtExpression,
        context: TranspilerContext,
    ): Boolean {
        val (lhs, jump) = element.asElvisWithJump() ?: return false
        writer.beginBlock("if (!(${asExpression(lhs, context)}).has_value())")
        transpile(jump, context)
        writer.endBlock()
        return true
    }

    override fun transpileDestructuringDeclaration(
        declaration: KtDestructuringDeclaration,
        context: TranspilerContext,
    ) {
        val keyword = if (declaration.isVar) "" else "const "
        var underscoreIdx = 0
        val names =
            declaration.entries.joinToString(", ") { entry ->
                val name = entry.name
                if (name == null || name == "_") "__ktox_u${++underscoreIdx}" else name
            }
        val rhs = declaration.initializer?.let { asExpression(it, context) } ?: ""
        // A REFERENCE right-hand side dereferences: structured bindings destructure the pointee's
        // fields (Kotlin's componentN order is the data class's field order). A LIST (core's DESTRUCTURED_LIST) is read
        // by position, which a structured binding cannot do for a size known only when it runs: ktox::destructure takes
        // its first elements as Kotlin's component1..componentN do, and throws as they do when it is short.
        val deref = if (exprIsPointerish(declaration.initializer)) "*" else ""
        val value =
            if (declaration.getUserData(KtoxLoweringPass.DESTRUCTURED_LIST) == true) {
                "ktox::destructure<${declaration.entries.size}>($deref$rhs)"
            } else {
                "$deref$rhs"
            }
        writer.line("${keyword}auto [$names] = $value;")
    }

    override fun transpileWhile(
        expression: KtWhileExpression,
        context: TranspilerContext,
    ) {
        val cond = asExpression(expression.condition ?: return, context)
        writer.beginBlock("while ($cond)")
        transpileLoopBody(expression, context)
        writer.endBlock()
        writeLabelAfterLoop(expression)
    }

    override fun transpileDoWhile(
        expression: KtDoWhileExpression,
        context: TranspilerContext,
    ) {
        writer.beginBlock("do")
        transpileLoopBody(expression, context)
        val cond = asExpression(expression.condition ?: return, context)
        writer.endBlock("while ($cond);")
        writeLabelAfterLoop(expression)
    }

    override fun transpileFor(
        expression: KtForExpression,
        context: TranspilerContext,
    ) {
        val loopParam = expression.loopParameter
        val destructuring = expression.destructuringDeclaration
        val range = expression.loopRange ?: return

        // Build the loop variable string, handling destructuring patterns
        val loopVar =
            when {
                destructuring != null -> {
                    // Structured bindings reject duplicate identifiers, exactly like params.
                    val names =
                        destructuring.entries
                            .mapIndexed { i, entry -> cppParamName(entry.name, i) }
                            .joinToString(", ")
                    "[$names]"
                }

                else -> {
                    loopParam?.name ?: loopParam?.text ?: "_"
                }
            }

        // The COUNTED loop, from core's one decomposition of the range (#238) — exclusivity,
        // direction and stride decided once, for every backend.
        val counted = expression.getUserData(KtoxLoweringPass.NUMERIC_RANGE_LOOP)
        if (counted != null) {
            val start = asExpression(counted.start, context)
            val end = asExpression(counted.end, context)
            val stride = counted.step?.let { asExpression(it, context) } ?: "1"
            val test =
                when {
                    counted.descending -> ">="
                    counted.endExclusive -> "<"
                    else -> "<="
                }
            val advance = if (counted.descending) "-=" else "+="
            writer.beginBlock("for (auto $loopVar = $start; $loopVar $test $end; $loopVar $advance $stride)")
        } else {
            // A string LITERAL is a char array to C++, whose walk includes the terminator: `for (c in "banana")` counted
            // seven. The std::string is the Kotlin value.
            val rangeExpr = asExpression(range, context).let { if (range is KtStringTemplateExpression) "std::string($it)" else it }
            // A forwarding reference: an element of a container binds as before, and an element a range object
            // yields BY VALUE (`ktox::range('a', 'c')`, whose iterator makes each char) binds too, where `auto&`
            // cannot bind a temporary.
            writer.beginBlock("for (auto&& $loopVar : $rangeExpr)")
        }

        transpileLoopBody(expression, context)
        writer.endBlock()
        writeLabelAfterLoop(expression)
    }

    /**
     * A loop's body. A `continue@label` from a loop nested inside it jumps to a label at the body's
     * end, so the body then gets a scope of its own: a `goto` may not skip a declaration that is still
     * in scope at its label.
     */
    private fun transpileLoopBody(
        loop: org.jetbrains.kotlin.psi.KtLoopExpression,
        context: TranspilerContext,
    ) {
        val continueLabel =
            loop.getUserData(KtoxLoweringPass.LOOP_JUMP_TARGET)?.takeIf { it.continues }?.let { "__ktox_continue${it.id}" }
        if (continueLabel != null) writer.beginBlock("")
        val body = loop.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        if (continueLabel != null) {
            writer.endBlock()
            writer.line("$continueLabel:;")
        }
    }

    /** The label a `break@label` from a loop nested inside [loop] jumps to. */
    private fun writeLabelAfterLoop(loop: org.jetbrains.kotlin.psi.KtLoopExpression) {
        loop.getUserData(KtoxLoweringPass.LOOP_JUMP_TARGET)?.takeIf { it.breaks }?.let {
            writer.line("__ktox_break${it.id}:;")
        }
    }

    override fun transpileBreak(
        expression: KtBreakExpression,
        context: TranspilerContext,
    ) {
        expression.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let {
            writer.line("throw ktox::NonLocalExit{&__ktox_exit${it.targetId}, 1};")
            return
        }
        val outer = expression.getUserData(KtoxLoweringPass.OUTER_LOOP_JUMP)
        writer.line(if (outer != null) "goto __ktox_break$outer;" else "break;")
    }

    override fun transpileContinue(
        expression: KtContinueExpression,
        context: TranspilerContext,
    ) {
        expression.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let {
            writer.line("throw ktox::NonLocalExit{&__ktox_exit${it.targetId}, 2};")
            return
        }
        val outer = expression.getUserData(KtoxLoweringPass.OUTER_LOOP_JUMP)
        writer.line(if (outer != null) "goto __ktox_continue$outer;" else "continue;")
    }

    override fun transpileTry(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = emitTry(expression, context) { transpile(it, context) }

    override fun transpileTryAsImplicitReturn(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) = emitTry(expression, context) { body ->
        val statements = (body as? KtBlockExpression)?.statements ?: listOf(body)
        statements.dropLast(1).forEach { transpile(it, context) }
        statements.lastOrNull()?.let { transpileStatementAsImplicitReturn(it, context) }
    }

    /**
     * A try whose value an operand, an argument or a template uses, where the lowering leaves it an expression: a
     * lambda called in place, the body and each catch returning their last expression. (Refused before.) The
     * frontend's type pins the lambda's return type, which its returns alone may deduce apart.
     */
    override fun transpileTryAsExpression(
        e: KtTryExpression,
        context: TranspilerContext,
    ): String {
        val innerWriter = writer.createInnerWriter()
        val innerExpr = CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
        innerExpr.transpileTryAsImplicitReturn(e, context.makeInner(innerWriter, innerExpr))
        val arrow = com.isycat.ktox.core.KtoxAnalysis.expressionTypeText(e)?.let { " -> ${fileTranspiler.mapType(it)}" } ?: ""
        return "[&]()$arrow {\n$innerWriter}()"
    }

    /** A try statement whose body and catch blocks are each rendered by [branch]. */
    private fun emitTry(
        expression: KtTryExpression,
        context: TranspilerContext,
        branch: (KtExpression) -> Unit,
    ) {
        val finallyBlock = expression.finallyBlock
        val hasCatches = expression.catchClauses.isNotEmpty()

        // The lowering's wrap around a body that non-local exits leave: its one clause takes exactly the
        // exits carrying the address of this run's token, and performs their jump.
        expression.catchClauses.singleOrNull()?.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NON_LOCAL_EXIT_TARGET)?.let { target ->
            val token = "__ktox_exit${target.id}"
            writer.line("char $token = 0;")
            writer.beginBlock("try")
            branch(expression.tryBlock)
            writer.endBlock()
            writer.beginBlock("catch (const ktox::NonLocalExit& __e)")
            writer.line("if (__e.token != &$token) throw;")
            val kinds = target.kinds
            when {
                com.isycat.ktox.core.JumpKind.RETURN in kinds ->
                    writer.line(
                        target.valueTypeText?.let { "return std::any_cast<${fileTranspiler.mapType(it)}>(__e.value);" }
                            ?: "return;",
                    )
                com.isycat.ktox.core.JumpKind.BREAK in kinds && com.isycat.ktox.core.JumpKind.CONTINUE in kinds -> {
                    writer.line("if (__e.kind == 1) break;")
                    writer.line("continue;")
                }
                com.isycat.ktox.core.JumpKind.BREAK in kinds -> writer.line("break;")
                else -> writer.line("continue;")
            }
            writer.endBlock()
            return
        }

        if (finallyBlock != null) {
            // Wrap in an anonymous scope so the RAII ScopeGuard is destroyed on scope exit,
            // guaranteeing the finally body runs whether the try block exits normally or via
            // an exception (including uncaught ones that propagate past the catch clauses).
            // Not `__finally`: MSVC reserves it for structured exception handling.
            writer.beginBlock("")
            writer.beginBlock("auto __ktox_finally = ktox::ScopeGuard([&]")
            transpile(finallyBlock.finalExpression, context)
            writer.endBlock(");")
        }

        if (hasCatches) {
            writer.beginBlock("try")
            branch(expression.tryBlock)
            writer.endBlock()
            for (catch in expression.catchClauses) {
                val param = catch.catchParameter
                // Catch clauses take the POINTEE type: C++ throws by value, catches by reference.
                val paramType =
                    param?.typeReference?.text?.let { fileTranspiler.mapType(it, wrapPointer = false) }
                        ?: "std::exception"
                val paramName = param?.name ?: "e"
                writer.beginBlock("catch ($paramType& $paramName)")
                catch.catchBody?.let { branch(it) }
                writer.endBlock()
            }
        } else {
            // No catch clauses: emit the try body directly.
            // The ScopeGuard (if any) handles finally semantics via RAII.
            branch(expression.tryBlock)
        }

        if (finallyBlock != null) {
            writer.endBlock()
        }
    }

    override fun transpileGenericStatement(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val text = asExpression(expression, context)
        writer.line("$text;")
    }

    // -------------------------------------------------------------------------
    // Expression methods (return String)
    // -------------------------------------------------------------------------

    override fun transpileNull(): String = "std::nullopt"

    override fun transpileOther(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return ""
        if (fileTranspiler.failOnUnsupported) {
            throw KtoxUnsupportedException.forElement(e)
        }
        writer.line("/* unsupported: ${e::class.simpleName} */")
        return ""
    }

    override fun transpileBoundCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String {
        val thisRef = receiverAlias ?: "this"
        val sep = if (thisRef == "this" || receiverAliasIsPointer) "->" else "."
        // Any arity, forwarded: `this::reset` takes none, and a one-argument lambda could not be called without one.
        return "[this](auto&&... args){ return ${thisRef}${sep}$name(std::forward<decltype(args)>(args)...); }"
    }

    // A companion member is a static member function: `Cat::isCute`, forwarded, so an overloaded or defaulted static is
    // still one value. `Cat.isCute` named nothing C++ has.
    override fun transpileStaticMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        context: TranspilerContext,
    ): String = "[](auto&&... args){ return $ownerName::$name(std::forward<decltype(args)>(args)...); }"

    // An object's member is its one instance's (`Reg::twice`, `::handle` inside the object): forwarded through the
    // instance, which a reference object holds by its pointer. `Reg.twice` named nothing C++ has. An instance-like
    // object (one with supertypes) is reached the same way: the instance is the object, whatever it extends.
    override fun transpileObjectMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        instanceLike: Boolean,
        context: TranspilerContext,
    ): String {
        val sep = if (ownerName in fileTranspiler.pointerObjectNames) "->" else "."
        return "[](auto&&... args){ return $ownerName::instance()$sep$name(std::forward<decltype(args)>(args)...); }"
    }

    /**
     * A bare `::f` inside a class the frontend bound to a TOP-LEVEL function (core's RESOLVED_CALLEE, a package owner),
     * beside a member of the same name: forwarded to the function by its namespace, since the bare name inside the
     * class is the member's (`return f;` was a reference to a non-static member function). Null for every other shape.
     */
    private fun topLevelReferenceInClass(e: KtCallableReferenceExpression): String? {
        if (e.receiverExpression != null || ownerClass == null) return null
        val callee = e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE) ?: return null
        if (callee.owner != com.isycat.ktox.core.CalleeOwner.PACKAGE || callee.isExtension || callee.declaration == null) return null
        val name = e.callableReference.getReferencedName()
        val namespace = CppFileTranspiler.cppNamespace(e.containingKtFile.packageFqName.asString())
        return "[](auto&&... args){ return ${if (namespace.isEmpty()) "" else "$namespace::"}$name(std::forward<decltype(args)>(args)...); }"
    }

    override fun transpileExplicitReceiverCallableReference(
        e: KtCallableReferenceExpression,
        receiver: String,
        name: String,
        context: TranspilerContext,
    ): String {
        // Bound to an EXTENSION (core's REFERENCE_EXTENSION_RECEIVER, the receiver type it resolves to): the free face
        // the extension emitted, the receiver its first argument - a function's by the file's map, a property's its
        // `Receiver_name` getter. `::p` on an extension property went to a member the class never had.
        e.getUserData(KtoxLoweringPass.REFERENCE_EXTENSION_RECEIVER)?.let { receiverFqn ->
            val prefix = receiverFqn.substringAfterLast('.').substringBefore('<').trimEnd('?')
            // A function's face is the name its declaration emitted under (core's EXTENSION_FREE_NAME: `Base_f` on a
            // class receiver, the bare name on a primitive's); a property's is its `Receiver_name` getter.
            val face =
                e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.declaration?.let { declaration ->
                    declaration.getUserData(KtoxLoweringPass.EXTENSION_FREE_NAME) ?: declaration.declaredNativeName() ?: declaration.name
                } ?: "${prefix}_$name"
            return "[=](auto&&... args){ return $face($receiver, std::forward<decltype(args)>(args)...); }"
        }
        val sep = memberSep(e.receiverExpression, receiver)
        // Any arity, forwarded: `p::dist` takes none, and a one-argument lambda could not be called without one. The
        // receiver by VALUE: a bound reference holds the receiver it was made with, and core holds a computed one in a
        // `let` parameter, which a reference capture outlived (`mk()::plus` answered garbage once the `let` returned).
        return "[=](auto&&... args){ return $receiver${sep}$name(std::forward<decltype(args)>(args)...); }"
    }

    /**
     * An integer literal, in the type the FRONTEND gave it. The digits alone take whatever type C++ gives them, and the
     * renderer used to trim the `L` off a Long, so `var s = 0L` was declared an `int` that truncated every Long added
     * to it, and `0L until n` counted in `int`. Kotlin also types a literal by where it stands — `maxOf(5, big)` makes
     * the 5 a Long — which no suffix records. A Long is spelled as one, and an unsigned literal as its unsigned width
     * (C++'s `uL` is 32 bits on some targets). Kotlin's digit separators are not C++'s.
     *
     * The width is a CAST, not `int64_t{…}`: a statement whose text ends in `}` is taken for a block and gets no `;`,
     * so `s += 3000000000L` would not build.
     */
    private fun integerLiteral(e: KtConstantExpression): String {
        val text = e.text.replace("_", "")
        val digits = text.trimEnd('L', 'l', 'U', 'u')
        val suffix = text.substring(digits.length).lowercase()
        val type =
            KtoxAnalysis.expressionTypeText(e)?.removeSuffix("?")
                ?: when {
                    suffix == "ul" -> "ULong"
                    suffix == "u" -> "UInt"
                    suffix == "l" -> "Long"
                    else -> "Int"
                }
        return when (type) {
            "Long" -> "static_cast<int64_t>($digits)"
            "ULong" -> "static_cast<uint64_t>($digits)"
            "UInt" -> "${digits}u"
            else -> digits
        }
    }

    /**
     * A floating literal in its Kotlin type. `f` makes a Float, and C++ spells a Float with the same suffix, but only on
     * a number with a point or an exponent, so Kotlin's `1f` is `1.0f`. Trimming the suffix instead made `0.1f` the
     * double `0.1`, answering a double's arithmetic, and `1f` the INT `1`, so `g / 2` divided as integers.
     */
    private fun floatLiteral(text: String): String {
        val plain = text.replace("_", "")
        if (!plain.endsWith('f') && !plain.endsWith('F')) return plain
        val number = plain.dropLast(1)
        val complete = if (number.any { it == '.' || it == 'e' || it == 'E' }) number else "$number.0"
        return "${complete}f"
    }

    override fun transpileConstant(
        constantExpression: KtConstantExpression,
        context: TranspilerContext,
    ): String {
        // Check text first: `null` may appear as NULL node type or as plain text
        if (constantExpression.text == "null") return "std::nullopt"
        return when (constantExpression.elementType) {
            KtNodeTypes.INTEGER_CONSTANT -> integerLiteral(constantExpression)
            KtNodeTypes.FLOAT_CONSTANT -> floatLiteral(constantExpression.text)
            KtTokens.NULL_KEYWORD -> "std::nullopt"
            KtTokens.TRUE_KEYWORD -> "true"
            KtTokens.FALSE_KEYWORD -> "false"
            else -> constantExpression.text
        }
    }

    override fun transpileStringTemplate(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): String {
        if (stringTemplate.entries.isEmpty()) return "\"\""
        // Kotlin evaluates a template's parts LEFT TO RIGHT; the `+` chain below leaves its
        // operands UNSEQUENCED in C++ (MSVC ran a trailing `${runs}` before the reads beside
        // it). Two or more expression parts where any CALLS something route through
        // ktox::concat's braced init-list, whose elements are sequenced — the cheap chain stays
        // for everything order cannot hurt.
        sequencedTemplateParts(stringTemplate, context)?.let { parts ->
            return "ktox::concat({${parts.joinToString(", ")}})"
        }
        val parts =
            stringTemplate.entries.map { entry ->
                when (entry) {
                    // A RAW string's literal text carries its line breaks as they are, which a C++ string literal
                    // cannot: `"""..."""` spanning lines did not compile.
                    is KtLiteralStringTemplateEntry -> {
                        entry.text
                            .replace("\\", "\\\\")
                            .replace("\"", "\\\"")
                            .replace("\n", "\\n")
                            .replace("\r", "\\r")
                    }

                    is KtEscapeStringTemplateEntry -> {
                        entry.text
                    }

                    // Through asExpression, exactly as the `${...}` block form below: the raw
                    // source TEXT skipped core's read resolution, so `"$cached"` on a lazy or
                    // accessor-bodied property emitted the bare name instead of its getter call.
                    is KtSimpleNameStringTemplateEntry -> {
                        "\" + ktox::toString(${entry.expression?.let {
                            asExpression(
                                it,
                                context,
                            )
                        } ?: ""}) + \""
                    }

                    is KtBlockStringTemplateEntry -> {
                        "\" + ktox::toString(${entry.expression?.let {
                            asExpression(
                                it,
                                context,
                            )
                        } ?: ""}) + \""
                    }

                    else -> {
                        entry.text
                    }
                }
            }
        return "\"${parts.joinToString("")}\""
    }

    /**
     * The template's parts as sequenced `ktox::concat` arguments — literal/escape runs folded
     * into one quoted chunk, each expression part a `ktox::toString(...)` — or null when the
     * cheap `+` chain is safe: fewer than two expression parts (nothing to order), or none of
     * them contains a CALL (the conservative side-effect test the lazy-elvis lowering uses).
     */
    private fun sequencedTemplateParts(
        stringTemplate: KtStringTemplateExpression,
        context: TranspilerContext,
    ): List<String>? {
        val expressions =
            stringTemplate.entries.mapNotNull {
                (it as? org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression)?.expression
            }
        if (expressions.size < 2) return null
        val hasCall =
            expressions.any { expr ->
                expr is KtCallExpression ||
                    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                        .findChildOfType(expr, KtCallExpression::class.java) != null
            }
        if (!hasCall) return null
        val parts = mutableListOf<String>()
        val literalRun = StringBuilder()
        fun flush() {
            if (literalRun.isNotEmpty()) {
                parts += "\"$literalRun\""
                literalRun.clear()
            }
        }
        for (entry in stringTemplate.entries) {
            when (entry) {
                is KtLiteralStringTemplateEntry ->
                    literalRun.append(
                        entry.text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r"),
                    )
                is org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression -> {
                    flush()
                    parts += "ktox::toString(${entry.expression?.let { asExpression(it, context) } ?: ""})"
                }
                else -> literalRun.append(entry.text)
            }
        }
        flush()
        return parts
    }

    /**
     * C++ member property assignment: bare `name = rhs` in class body (e.g. init block)
     * becomes `this->name = rhs` for explicit member access.
     */
    override fun transpileMemberPropertyAssignment(
        nativePropName: String,
        rhs: String,
        context: TranspilerContext,
    ): String = "this->$nativePropName = $rhs"

    // The default Random, as a value or a receiver (core's DEFAULT_RANDOM): the runtime's one shared generator.
    override fun defaultRandomValue(element: KtExpression): String = "ktox::defaultRandom()"

    override fun transpileThis(
        e: KtThisExpression,
        context: TranspilerContext,
    ): String {
        // A `this@Name` core wrote for the class being emitted, from inside a block whose own receiver is the alias: the
        // instance itself, below, whatever the block's receiver is.
        val namesOwnClass = ownerClass != null && e.getUserData(KtoxLoweringPass.THIS_TARGET) === ownerClass
        // A nullable receiver Kotlin knows is there (core's SMART_CAST_DROPS_NULL): the value out of its optional.
        receiverAlias?.takeUnless { namesOwnClass }?.let { alias ->
            return if (e.getUserData(KtoxLoweringPass.SMART_CAST_DROPS_NULL) == true) "ktox::unwrap($alias)" else alias
        }
        // A `this@Outer` core spelled (or the program wrote) inside an object literal's member, for a declaration the
        // struct being emitted is not: the enclosing instance the struct captured under core's alias (a shared
        // reference, which the receiver position reaches through the arrow).
        e.getUserData(KtoxLoweringPass.THIS_TARGET)?.let { target ->
            if (target !== ownerClass && ownerClass is org.jetbrains.kotlin.psi.KtObjectDeclaration && ownerClass.isObjectLiteral()) {
                return "this->${com.isycat.ktox.core.KtExpressionTranspiler.outerThisAlias(target)}"
            }
        }
        // Receiver position (`this.member`) stays the raw pointer — the arrow is chosen there.
        val parent = e.parent
        if (parent is KtQualifiedExpression && parent.receiverExpression === e) return "this"
        return thisAsValue(e)
    }

    /** What [receiver], rendered as [rendered], is where a FREE function takes it as its argument: a `this`, as a value. */
    private fun receiverAsArgument(
        receiver: KtExpression,
        rendered: String,
    ): String = if (receiver is KtThisExpression && rendered == "this") thisAsValue(receiver) else rendered

    /** The class's own instance, [e], as a value: a shared reference, as every slot of the class's type holds. */
    private fun thisAsValue(e: KtThisExpression): String {
        val owner = ownerClass as? KtClass
        val ownerName = owner?.name
        if (ownerName == null || fileTranspiler.typeModel.kindOf(owner) != CppClassKind.POINTER) {
            return "this"
        }
        // `this` as a VALUE must rejoin the shared_ptr family — a raw pointer handed out as a
        // value would type-mismatch every reference-typed slot (and never share ownership).
        // Inside construction the object is not owned by any shared_ptr yet, so
        // shared_from_this is bad_weak_ptr at runtime: reject at transpile time instead.
        if (isInsideConstructionContext(e, owner)) {
            throw KtoxUnsupportedException(
                "ktox-cpp: `this` used as a VALUE inside a constructor/init block of " +
                    "'$ownerName' (${e.containingKtFile.name}) — the object is not owned by a " +
                    "shared_ptr yet (bad_weak_ptr at runtime). Move the escape out of " +
                    "construction (e.g. into a factory or a later call).",
            )
        }
        return "std::static_pointer_cast<$ownerName>(this->shared_from_this())"
    }

    /**
     * True when [e] sits inside an init block, a member property's initializer or a secondary constructor of [owner] — including
     * through a lambda declared there (a captured `this` escaping construction is the same
     * bad_weak_ptr, so the walk is deliberately conservative and only a method or accessor
     * boundary clears it).
     */
    private fun isInsideConstructionContext(
        e: KtExpression,
        owner: KtClass,
    ): Boolean {
        var cur: PsiElement? = e
        while (cur != null && cur !== owner) {
            when (cur) {
                is org.jetbrains.kotlin.psi.KtAnonymousInitializer -> return true
                is org.jetbrains.kotlin.psi.KtSecondaryConstructor -> return true
                is KtNamedFunction -> return false
                is org.jetbrains.kotlin.psi.KtPropertyAccessor -> return false
                // A member property's initializer runs in the constructor too (a provided delegate's holder passes
                // `this` to provideDelegate there).
                is org.jetbrains.kotlin.psi.KtProperty -> return cur.parent is org.jetbrains.kotlin.psi.KtClassBody
            }
            cur = cur.parent
        }
        return false
    }

    /**
     * Emits `super` as the C++ qualified base-class name (e.g. `Animal`).
     * This lets `super.method()` be transpiled as `Animal::method()`.
     * Falls back to `__super` (an obvious placeholder) if no base class is found.
     */
    fun transpileSuper(
        e: KtSuperExpression,
        context: TranspilerContext,
    ): String {
        val baseClass =
            ownerClass
                ?.superTypeListEntries
                ?.filterIsInstance<KtSuperTypeCallEntry>()
                ?.firstOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore("(")
                ?.trim()
        return baseClass ?: "__super"
    }

    override fun transpileParenthesized(
        e: KtParenthesizedExpression,
        context: TranspilerContext,
    ): String {
        val inner = e.expression ?: return "()"
        return "(${asExpression(inner, context)})"
    }

    /** An object with nothing but its identity (core's PLAIN_OBJECT): a root object, boxed as the Any it is. */
    /**
     * An enum's value entering a slot typed by an interface the enum implements (core's ENUM_INTO_SUPERTYPE): its FACE
     * for that interface, the shared reference the slot holds (CppEnumFaceTranspiler); a nullable value's through its
     * optional.
     */
    override fun enumIntoSupertype(
        rendered: String,
        into: com.isycat.ktox.core.EnumIntoSupertype,
        element: KtExpression,
        context: TranspilerContext,
    ): String {
        val boxed = CppEnumFaceTranspiler.asFunction(into.enum, into.supertype)
        return if (into.nullable) "ktox::safe_get($rendered, [&](auto&& __it) { return $boxed(__it); })" else "$boxed($rendered)"
    }

    /**
     * An interface-typed receiver that may hold an enum's entry (core's ENUM_ENTRY_RECEIVER) is the reference it is: an
     * entry entered the slot as its face, which answers the interface's members for it.
     */
    override fun enumEntrySelf(
        rendered: String,
        enums: List<String>,
        element: KtExpression,
        context: TranspilerContext,
    ): String = rendered

    override fun transpilePlainObject(
        e: KtExpression,
        context: TranspilerContext,
    ): String = "ktox::Any(std::make_shared<ktox::KtObject>())"

    override fun transpileObjectLiteral(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        val decl = e.objectDeclaration
        val superEntry = decl.superTypeListEntries.firstOrNull()
        val superTypeText =
            superEntry
                ?.typeReference
                ?.typeElement
                ?.text
        val superBase = superTypeText?.substringBefore('<')?.trim()
        val hasFunctions = decl.body?.declarations.orEmpty().any { it is KtNamedFunction }

        // A literal over a REFERENCE-model supertype (behavior interface / open class) emits a
        // function-local derived struct — legal C++: local classes may have virtual members and
        // bases — constructed with make_shared and handed out as the supertype's reference. No
        // slicing is possible: the value IS the shared_ptr.
        if (fileTranspiler.typeModel.kindOf(superBase) == CppClassKind.POINTER) {
            return transpileBehaviorObjectLiteral(e, superTypeText!!, context)
        }
        // No supertype at all (`object { var total = 0; fun add(x: Int) { .. } }`, `object { val a = 1 }`): a local struct
        // deriving the root, held as its own type, as a behavior literal over an interface is - an object of its own,
        // where a braced initialiser named no type for `auto` to deduce.
        if (superEntry == null) {
            return transpileBehaviorObjectLiteral(e, null, context)
        }

        // Everything else keeps the designated-initialiser aggregate path — which carries DATA
        // only. A method override has no place in an aggregate initialiser, and silently
        // OMITTING it (the old behavior) left a virtual call answering the base.
        if (hasFunctions) {
            val fn = decl.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>().first()
            throw KtoxUnsupportedException(
                "ktox-cpp: cannot emit an object literal with a FUNCTION member ('${fn.name}', " +
                    "${e.containingKtFile.name}) — its supertype is not a reference-model class, " +
                    "so the C++ emission is a designated initialiser, which carries data only, " +
                    "and dropping the method would silently answer the base's behavior. Declare " +
                    "a named class implementing the interface and construct that instead.",
            )
        }
        decl.body?.properties.orEmpty().firstOrNull { it.getter != null || it.setter != null }?.let {
            throw KtoxUnsupportedException(
                "ktox-cpp: cannot emit an object literal with an ACCESSOR-BODIED property " +
                    "('${it.name}', ${e.containingKtFile.name}) — the designated-initialiser " +
                    "emission carries plain data only. Declare a named class instead.",
            )
        }
        val members =
            decl.body?.properties.orEmpty().mapNotNull { prop ->
                val initializer = prop.initializer ?: return@mapNotNull null
                ".${objectLiteralPropertyKey(prop, e)} = ${asExpression(initializer, context)}"
            }
        val joined = members.joinToString(", ")
        // An AGGREGATE's value is a reference like every object: heap-construct over the braced
        // init so mutation through an Opts-typed parameter reaches the caller's object. With no members too (a marker
        // interface): `{}` made an EMPTY Any of `val m: Any = object : Marker {}`, which answered no `is Marker`.
        if (fileTranspiler.typeModel.kindOf(superBase) == CppClassKind.AGGREGATE) {
            return "std::make_shared<$superBase>($superBase{ $joined })"
        }
        if (members.isEmpty()) return "{}"
        return if (superBase != null) "$superBase{ $joined }" else "{ $joined }"
    }

    /**
     * The behavior-carrying literal: an IIFE declaring a local struct deriving the supertype,
     * answering `std::make_shared<Local>()` as the supertype's reference.
     *
     * SOUNDNESS GATE: the lambda captures NOTHING (`[]`), so the emitted body may reference only
     * the literal's own members and file-scope symbols. A literal reading an enclosing local or
     * parameter is rejected up front — and the capture scan is deliberately conservative (any
     * bare name that binds a local visible AT the literal counts), so a miss still fails the C++
     * compile inside the captureless lambda instead of capturing silently.
     */
    private fun transpileBehaviorObjectLiteral(
        e: KtObjectLiteralExpression,
        superTypeText: String?,
        context: TranspilerContext,
    ): String {
        val decl = e.objectDeclaration
        // A getter-only property is its accessor (below); a setter body or a getter reading `field` has no storage here.
        decl.body?.properties.orEmpty().firstOrNull {
            it.setter?.bodyExpression != null || it.delegate != null || (it.getter?.bodyExpression != null && it.getter.usesBackingField())
        }?.let {
            throw KtoxUnsupportedException(
                "ktox-cpp: cannot emit an object literal with an ACCESSOR-BODIED property " +
                    "('${it.name}', ${e.containingKtFile.name}) — declare a named class instead.",
            )
        }
        // The enclosing locals the literal READS (core's OBJECT_LITERAL_CAPTURES) are its members: a val by value, a var
        // as the shared box the enclosing function keeps it in (core's BOXED_LOCAL), so both see one variable. The
        // literal used to be refused for reading any.
        val captures = e.getUserData(KtoxLoweringPass.OBJECT_LITERAL_CAPTURES).orEmpty()
        // The enclosing INSTANCES its members reach (core's CAPTURED_OUTER_THIS: every `this@Outer` core spelled for a
        // member read, call or write bound through an outer class, and the ones written) are members too, under the
        // alias every target reads them by (KtExpressionTranspiler.outerThisAlias): a struct's methods have a `this` of
        // their own, as lua's and JS's have their self. Each is taken where the literal is made: the enclosing method's
        // own instance, or - a literal inside a literal - the enclosing struct's member of the same name.
        val outers = e.getUserData(KtoxLoweringPass.CAPTURED_OUTER_THIS).orEmpty().filter { it.name != null }
        val superName = superTypeText?.let { fileTranspiler.mapType(it, wrapPointer = false) } ?: "ktox::KtObject"
        val structName = "__ktox_obj_${fileTranspiler.nextObjectLiteralId()}"
        val innerWriter = writer.createInnerWriter()
        val innerExpr = CppExpressionTranspiler(innerWriter, decl, fileTranspiler)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        innerWriter.beginBlock("struct $structName : public $superName")
        // With an init block, the properties and the blocks run in declaration order, as Kotlin runs them: every
        // property is assigned in the constructor beside the blocks, where a default member initialiser would run all of
        // them before any block (and the blocks were never run at all).
        val initBlocks = decl.body?.anonymousInitializers.orEmpty()
        val inOrder = initBlocks.isNotEmpty()
        for (capture in captures) {
            val type = fileTranspiler.mapType(capture.type)
            innerWriter.line(if (capture.isVar) "std::shared_ptr<$type> ${capture.name};" else "$type ${capture.name};")
        }
        for (outer in outers) innerWriter.line("std::shared_ptr<${outer.name}> ${com.isycat.ktox.core.KtExpressionTranspiler.outerThisAlias(outer)};")
        for (prop in decl.body?.properties.orEmpty()) {
            val name = objectLiteralPropertyKey(prop, e)
            // Declared, else the type the frontend inferred (core's INFERRED_PROPERTY_TYPE).
            val declaredType =
                (prop.typeReference?.text ?: prop.getUserData(KtoxLoweringPass.INFERRED_PROPERTY_TYPE))?.let { fileTranspiler.mapType(it) }
            val capName = (prop.name ?: "_").replaceFirstChar { it.uppercaseChar() }
            val getterName = prop.declaredNativeName("get") ?: "get$capName"
            val overrideMark = if (prop.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.OVERRIDE_KEYWORD)) " override" else ""
            // A getter-only property is its accessor, which every read calls (an interface's is pure virtual).
            prop.getter?.bodyExpression?.let { getterBody ->
                innerWriter.beginBlock("${declaredType ?: "auto"} $getterName() const$overrideMark")
                if (getterBody is org.jetbrains.kotlin.psi.KtBlockExpression) {
                    innerExpr.transpileBlock(getterBody, innerCtx)
                } else {
                    innerWriter.line("return ${innerExpr.asExpression(getterBody, innerCtx)};")
                }
                innerWriter.endBlock()
                continue
            }
            // A plain OVERRIDE answers the interface's accessor with its field, as a class's does.
            if (overrideMark.isNotEmpty() && declaredType != null) innerWriter.line("$declaredType $getterName() const override { return $name; }")
            val init = prop.initializer?.let { innerExpr.asExpression(it, innerCtx) }
            when {
                inOrder && init != null -> innerWriter.line("${declaredType ?: "std::decay_t<decltype($init)>"} $name;")
                declaredType != null && init != null -> innerWriter.line("$declaredType $name = $init;")
                declaredType != null -> innerWriter.line("$declaredType $name;")
                init != null -> innerWriter.line("std::decay_t<decltype($init)> $name = $init;")
            }
        }
        // By the base's parameters, defaults filled, a vararg packed (buildCallElementArgList): `object : Effect(turns = 4,
        // wire = "tailwind") {}` went out in source order, and `Effect("reflect")` named no constructor of two parameters.
        val superArgs =
            (decl.superTypeListEntries.firstOrNull() as? KtSuperTypeCallEntry)
                ?.let { innerExpr.buildCallElementArgList(it, innerCtx) }
                .orEmpty()
        val captureParams =
            (
                captures.map { capture ->
                    val type = fileTranspiler.mapType(capture.type)
                    "${if (capture.isVar) "std::shared_ptr<$type>" else type} ${capture.name}_"
                } + outers.map { "std::shared_ptr<${it.name}> ${com.isycat.ktox.core.KtExpressionTranspiler.outerThisAlias(it)}_" }
            ).joinToString(", ")
        val initializers =
            listOfNotNull(superArgs.takeIf { it.isNotEmpty() }?.let { "$superName($it)" }) +
                captures.map { "${it.name}(${it.name}_)" } +
                outers.map { com.isycat.ktox.core.KtExpressionTranspiler.outerThisAlias(it).let { alias -> "$alias(${alias}_)" } }
        if (inOrder) {
            val initList = if (initializers.isNotEmpty()) " : ${initializers.joinToString(", ")}" else ""
            innerWriter.beginBlock("$structName($captureParams)$initList")
            for (member in decl.body?.declarations.orEmpty()) {
                when (member) {
                    is org.jetbrains.kotlin.psi.KtProperty -> {
                        if (member.getter?.bodyExpression != null) continue
                        val initializer = member.initializer ?: continue
                        innerWriter.line("${objectLiteralPropertyKey(member, e)} = ${innerExpr.asExpression(initializer, innerCtx)};")
                    }
                    is org.jetbrains.kotlin.psi.KtAnonymousInitializer ->
                        when (val body = member.body) {
                            is org.jetbrains.kotlin.psi.KtBlockExpression -> innerExpr.transpileBlock(body, innerCtx)
                            null -> Unit
                            else -> innerExpr.transpile(body, innerCtx)
                        }
                    else -> Unit
                }
            }
            innerWriter.endBlock()
        } else if (initializers.isNotEmpty()) {
            innerWriter.line("$structName($captureParams) : ${initializers.joinToString(", ")} {}")
        }
        // Direct function emission into the INNER writer — context.transpileDefault dispatches
        // through the file transpiler, whose writer is the enclosing scope's, and a method
        // emitted THERE is an illegal local function with the struct left abstract.
        val fnTranspiler =
            context.getTranspiler(com.isycat.ktox.core.KtFunctionTranspiler::class)
                ?: CppFunctionTranspiler
        // The struct's functions are defined in it: a literal inside an INNER class's member is emitted while that class
        // declares its members in its body and defines them after the outer (outOfLineOwner), a mode the struct's
        // own functions must not inherit (`Inner::read` named no declaration of Inner's).
        val outOfLineOwner = fileTranspiler.outOfLineOwner
        val outOfLineAfter = fileTranspiler.outOfLineAfter
        fileTranspiler.outOfLineOwner = null
        fileTranspiler.outOfLineAfter = null
        try {
            for (fn in decl.body?.declarations.orEmpty().filterIsInstance<KtNamedFunction>()) {
                val fnName = fn.declaredNativeName() ?: fn.name ?: continue
                fnTranspiler.transpileNamedFunction(fn, fnName, innerCtx)
            }
        } finally {
            fileTranspiler.outOfLineOwner = outOfLineOwner
            fileTranspiler.outOfLineAfter = outOfLineAfter
        }
        innerWriter.endBlock(";")
        // A literal a local holds without a declared type keeps its own type (core's OBJECT_LITERAL_OWN_TYPE), as
        // Kotlin types it: the local reads the literal's own members (`counter.calls`), which the supertype does not
        // have, and `counter->calls` did not compile through the supertype. Anything else is handed out as the
        // supertype, so an `if` or a list that has one of each agrees on one type.
        val made = "std::make_shared<$structName>(${(captures.map { it.name } + outers.map { outerInstanceHere(it, e) }).joinToString(", ")})"
        val ownType = e.getUserData(KtoxLoweringPass.OBJECT_LITERAL_OWN_TYPE) == true
        innerWriter.line(if (ownType) "return $made;" else "return std::static_pointer_cast<$superName>($made);")
        return "(${if (captures.isEmpty() && outers.isEmpty()) "[]" else "[&]"}() {\n$innerWriter})()"
    }

    /**
     * How the code making object literal [at] reaches the instance of [outer] (core's CAPTURED_OUTER_THIS): its own
     * `this` as the shared reference every value of the class is, where the literal is made in a member of [outer]
     * itself; else the member the enclosing object literal's struct captured it under, which core stamped on that
     * literal too.
     */
    private fun outerInstanceHere(
        outer: KtClassOrObject,
        at: KtObjectLiteralExpression,
    ): String {
        val alias = com.isycat.ktox.core.KtExpressionTranspiler.outerThisAlias(outer)
        if (ownerClass !== outer) return "this->$alias"
        if (outer is KtClass && isInsideConstructionContext(at, outer)) {
            throw KtoxUnsupportedException(
                "ktox-cpp: an object literal made inside a constructor/init block of '${outer.name}' (${at.containingKtFile.name}) " +
                    "reaches the instance under construction, which no shared_ptr owns yet (bad_weak_ptr at runtime). " +
                    "Make the object in a method or a factory instead.",
            )
        }
        return "std::static_pointer_cast<${outer.name}>(this->shared_from_this())"
    }

    override fun transpileReturn(
        e: KtReturnExpression,
        context: TranspilerContext,
    ): String {
        val returned = e.returnedExpression
        e.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT)?.let { exit ->
            // Converted to the target's own return type here, so the catch that performs the return
            // reads back exactly that type.
            val value =
                returned?.let {
                    val rendered = asExpression(it, context)
                    val type = exit.valueTypeText?.let { text -> fileTranspiler.mapType(text) }
                    ", std::any(${if (type != null) "$type($rendered)" else rendered})"
                } ?: ""
            // Its own `;`: a statement ending in `}` is taken for a block and gets none.
            return "throw ktox::NonLocalExit{&__ktox_exit${exit.targetId}, 0$value};"
        }
        return if (returned != null) "return ${asExpression(returned, context)}" else "return"
    }

    override fun transpileThrow(
        e: KtThrowExpression,
        context: TranspilerContext,
    ): String {
        val thrown = e.thrownExpression
        return if (thrown !=
            null
        ) {
            "throw ${asExpression(thrown, context)}"
        } else {
            "throw ktox::RuntimeException(\"exception\")"
        }
    }

    override fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String {
        val left = asExpression(e.left, context)
        val op = e.operationReference.text
        val typeText = e.right?.text
        // Reference casts: checked (ktox::cast throws like ClassCastException — a
        // static_pointer_cast would answer a well-typed pointer to the wrong object with
        // exit 0), and `as?` answers Kotlin's nullable shape (optional<shared_ptr>).
        // A cast TO Any boxes the value (a null into `Any` is Kotlin's NullPointerException; `Any?` keeps it).
        if (typeText?.trimEnd('?') == "Any") {
            return if (typeText.endsWith("?")) "ktox::toAnyOrNull($left)" else "ktox::toAny($left)"
        }
        // Against an ENUM (core's ENUM_TYPE_CHECK), by its emitted name, whatever the operand is (as the check above): the
        // entry, or null (`as?`) / Kotlin's exception.
        e.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { enumName ->
            val target = fileTranspiler.mapType(enumName, wrapPointer = false)
            return when (op) {
                "as" -> "ktox::asEnumValue<$target>($left)"
                "as?" -> "ktox::asEnumValueOrNull<$target>($left)"
                else -> left
            }
        }
        // An `Any` value (core's ANY_VALUE) is the runtime's box: the cast takes the value out of it, or answers
        // nullopt (`as?`). A static_cast of the box did not compile.
        if (typeText != null && e.left.getUserData(KtoxLoweringPass.ANY_VALUE) == true) {
            val target = fileTranspiler.checkTargetType(typeText.trimEnd('?'))
            return when (op) {
                "as" -> "ktox::anyAs<$target>($left)"
                "as?" -> "ktox::anyAsOrNull<$target>($left)"
                else -> left
            }
        }
        // A value typed by a TYPE PARAMETER (core's TYPE_PARAMETER_VALUE): boxed, and the value taken out of the box as
        // the cast's type, or nullopt (`as?`).
        if (typeText != null && e.left.getUserData(KtoxLoweringPass.TYPE_PARAMETER_VALUE) == true) {
            val target = fileTranspiler.checkTargetType(typeText.trimEnd('?'))
            return when (op) {
                "as" -> "ktox::anyAs<$target>(ktox::toAnyOrNull($left))"
                "as?" -> "ktox::anyAsOrNull<$target>(ktox::toAnyOrNull($left))"
                else -> left
            }
        }
        if (typeText != null &&
            exprIsPointerish(e.left) &&
            fileTranspiler.isReferenceType(typeText)
        ) {
            val target = fileTranspiler.mapType(typeText, wrapPointer = false)
            return when (op) {
                "as" -> "ktox::cast<$target>($left)"
                "as?" -> "ktox::safeCast<$target>($left)"
                else -> left
            }
        }
        // A cast that only drops the elements' nulls (core's CAST_DROPS_ELEMENT_NULLS: `this as List<T>` on a
        // `List<T?>`, every element checked above it): the elements out of their optionals. A static_cast between the
        // two containers did not compile.
        if (op == "as" && e.getUserData(KtoxLoweringPass.CAST_DROPS_ELEMENT_NULLS) == true) {
            return "ktox::unwrapElements($left)"
        }
        // A reference-model target: the runtime's checked casts of a reference (ktox::cast throws Kotlin's
        // ClassCastException, ktox::safeCast answers the nullable reference's optional). `dynamic_cast<std::shared_ptr<
        // Effect>*>(&x)` cast between two unrelated class types (never an instance) and took the address of a temporary
        // (`Reflect::instance()`).
        if (typeText != null && fileTranspiler.isReferenceType(typeText.substringBefore('<').trimEnd('?').trim())) {
            val pointee = fileTranspiler.mapType(typeText.trimEnd('?'), wrapPointer = false)
            return when (op) {
                "as" -> "ktox::cast<$pointee>($left)"
                "as?" -> "ktox::safeCast<$pointee>($left)"
                else -> left
            }
        }
        val type = typeText?.let { fileTranspiler.mapType(it) } ?: "auto"
        return when (op) {
            "as" -> "static_cast<$type>($left)"
            "as?" -> "dynamic_cast<$type*>(&$left)"
            else -> left
        }
    }

    override fun transpileAnnotated(
        e: KtAnnotatedExpression,
        context: TranspilerContext,
    ): String = e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileLabeled(
        e: KtLabeledExpression,
        context: TranspilerContext,
    ): String = e.baseExpression?.let { asExpression(it, context) } ?: ""

    /**
     * Whether the Any [value] holds a [target]: a class by the runtime's check, and - a check against an INTERFACE that
     * program enums implement (core's ENUM_IMPLEMENTORS, [enums]) - an entry of one of them too, which the box holds
     * bare.
     */
    internal fun anyIsA(
        target: String,
        enums: List<String>?,
        value: String,
    ): String {
        val checks =
            listOf("ktox::isA<$target>($value)") +
                enums.orEmpty().map { "ktox::isA<${fileTranspiler.mapType(it, wrapPointer = false)}>($value)" }
        return if (checks.size == 1) checks.single() else "(${checks.joinToString(" || ")})"
    }

    override fun transpileIs(
        e: KtIsExpression,
        context: TranspilerContext,
    ): String {
        val neg = if (e.isNegated) "!" else ""
        // Against Any (core's NON_NULL_CHECK): whether the value is there.
        if (e.getUserData(KtoxLoweringPass.NON_NULL_CHECK) == true) return "${neg}ktox::isPresent(${asExpression(e.leftHandSide, context)})"
        // Against an ENUM (core's ENUM_TYPE_CHECK), by its emitted name - the type written may be a placeholder of core's
        // own (`__ktox_E0` in the function that reads an entry through `Enum<*>`): the runtime asks whatever the operand
        // is - a reference (the entry's face, CppEnumFaceTranspiler), an Any holding an entry bare or as its face, a
        // value of the enum, a nullable one.
        e.getUserData(KtoxLoweringPass.ENUM_TYPE_CHECK)?.let { enumName ->
            return "${neg}ktox::isEnumValue<${fileTranspiler.mapType(enumName, wrapPointer = false)}>(${asExpression(e.leftHandSide, context)})"
        }
        val typeText = e.typeReference?.text
        // An `Any` operand (core's ANY_VALUE) is the runtime's box: it is asked what it holds. A dynamic_cast on the
        // box answered `is Int` with a compile error and `is Money` with false.
        if (e.leftHandSide.getUserData(KtoxLoweringPass.ANY_VALUE) == true && typeText != null) {
            val target = fileTranspiler.checkTargetType(typeText)
            return "${neg}${anyIsA(target, e.getUserData(KtoxLoweringPass.ENUM_IMPLEMENTORS), asExpression(e.leftHandSide, context))}"
        }
        // A value typed by a TYPE PARAMETER (core's TYPE_PARAMETER_VALUE) is whatever T was instantiated with: boxed, and
        // the box asked. A dynamic_cast of the value itself did not compile (`mine is Array<*>` on a List element).
        if (e.leftHandSide.getUserData(KtoxLoweringPass.TYPE_PARAMETER_VALUE) == true && typeText != null) {
            val target = fileTranspiler.checkTargetType(typeText)
            return "${neg}ktox::isA<$target>(ktox::toAnyOrNull(${asExpression(e.leftHandSide, context)}))"
        }
        // Reference operand: the shared_ptr itself carries the object — is-check through
        // dynamic_pointer_cast (null is never an instance, matching Kotlin).
        if (typeText != null &&
            exprIsPointerish(e.leftHandSide) &&
            fileTranspiler.isReferenceType(typeText)
        ) {
            val target = fileTranspiler.mapType(typeText, wrapPointer = false)
            return "${neg}ktox::isInstance<$target>(${asExpression(e.leftHandSide, context)})"
        }
        val expr = asExpression(e.leftHandSide, context)
        val type = typeText?.let { fileTranspiler.mapType(it, wrapPointer = false) } ?: "auto"
        return "$neg(dynamic_cast<$type*>(&$expr) != nullptr)"
    }

    override fun transpileCollectionLiteral(
        e: KtCollectionLiteralExpression,
        context: TranspilerContext,
    ): String {
        val items = e.getInnerExpressions().joinToString(", ") { asExpression(it, context) }
        return "{$items}"
    }

    override fun transpileBlockExpression(
        e: KtBlockExpression,
        context: TranspilerContext,
    ): String = transpileBlockExpressionTyped(e, context, returnType = null)

    /**
     * A block as an immediately-invoked lambda. [returnType] pins the lambda's return type where
     * deduction would answer the wrong type — a body whose trailing expression is `null` deduces
     * `std::nullopt_t`, not the `std::optional` its consumer stores.
     */
    fun transpileBlockExpressionTyped(
        e: KtBlockExpression,
        context: TranspilerContext,
        returnType: String?,
    ): String {
        val innerWriter = writer.createInnerWriter()
        val innerExpr = CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val stmts = e.statements
        stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
        stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        val arrow = returnType?.let { " -> $it" } ?: ""
        return "[&]()$arrow {\n$innerWriter}()"
    }

    /**
     * The value a lazy memo stores: the body's single expression, or the whole multi-statement
     * body as a typed immediately-invoked lambda routing its trailing expression out — emitted
     * verbatim as statements, the trailing expression was DISCARDED and the memo never assigned,
     * so `return *__x_lazy;` dereferenced an empty optional on every read (UB, exit 0 on this
     * machine's release CRT) while the body's side effects re-ran forever.
     *
     * Callers must EMPLACE the result, never assign it: a nullable lazy's memo is an
     * `optional<optional<T>>`, and `=` UNWRAPS an optional right-hand side — a computed null
     * disengaged the slot, spelling "computed null" identically to "never computed".
     */
    fun lazyMemoValue(
        body: KtBlockExpression,
        context: TranspilerContext,
        type: String,
    ): String {
        val single = body.statements.singleOrNull()
        return if (single != null) asExpression(single, context) else transpileBlockExpressionTyped(body, context, type)
    }

    override fun transpileIf(
        e: KtIfExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String {
        val cond = asExpression(e.condition ?: return "/* if */", context)

        if (!inline.value) {
            // Expression context: ternary
            var thenExpr = e.then?.let { asExpression(it, context) } ?: "std::nullopt"
            var elseExpr = e.`else`?.let { asExpression(it, context) } ?: "std::nullopt"
            // Kotlin types `if (c) x else null` as X?, but C++'s conditional operator finds no
            // common type between a value and nullopt_t. Wrap the value branch in std::optional
            // when analysis PROVES it non-nullable (an already-optional branch must not
            // double-wrap; an unproven branch keeps the old shape, failing loudly at compile).
            if (thenExpr == "std::nullopt" && elseExpr != "std::nullopt" && exprIsProvenNonNullable(e.`else`)) {
                elseExpr = "std::optional{$elseExpr}"
            } else if (elseExpr == "std::nullopt" && thenExpr != "std::nullopt" && exprIsProvenNonNullable(e.then)) {
                thenExpr = "std::optional{$thenExpr}"
            }
            // An `if` answering a set or a list as the Collection both are: each branch becomes that collection first.
            // The conditional operator converted the set to the list's type, a copy that appended what the set kept once.
            e.getUserData(KtoxLoweringPass.BRANCHES_BECOME)?.let { kotlinType ->
                val type = fileTranspiler.mapType(kotlinType, wrapPointer = true)
                return "($cond ? $type($thenExpr) : $type($elseExpr))"
            }
            return "($cond ? $thenExpr : $elseExpr)"
        }

        // Statement context: write full if/else-if/else chain iteratively to correctly emit
        // "else if" (not separate "if") for Kotlin's nested if-else chains.
        writeIfChain(e, context, keyword = "if")
        return ""
    }

    private fun writeIfChain(
        e: KtIfExpression,
        context: TranspilerContext,
        keyword: String,
    ) {
        val cond = asExpression(e.condition ?: return, context)
        writer.beginBlock("$keyword ($cond)")
        val then = e.then
        if (then is KtBlockExpression) {
            transpileBlock(then, context)
        } else if (then != null) {
            transpile(then, context)
        }
        writer.endBlock()

        val elseExpr = e.`else`
        if (elseExpr is KtIfExpression) {
            writeIfChain(elseExpr, context, keyword = "else if")
        } else if (elseExpr != null) {
            writer.beginBlock("else")
            if (elseExpr is KtBlockExpression) {
                transpileBlock(elseExpr, context)
            } else {
                transpile(elseExpr, context)
            }
            writer.endBlock()
        }
    }

    override fun transpileWhen(
        e: KtWhenExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String = fileTranspiler.getTranspiler(KtWhenTranspiler::class)?.transpile(e, context, inline) ?: ""

    /**
     * Whether Kotlin gave [lambda], which declares no parameter, its implicit `it`. The FRONTEND knows, from the
     * function type the lambda is passed as; the body's text does not. Read as text, a nested `{ it }` put `it` on a
     * lambda that takes nothing, and `{ 7 }` passed where `(Int) -> Int` is expected took nothing at all — and C++
     * converts neither lambda to the other's function type. The text is consulted only for a lambda analysis never saw.
     */
    private fun takesImplicitIt(lambda: KtLambdaExpression): Boolean =
        KtoxAnalysis.lambdaParameterCount(lambda)?.let { it == 1 }
            ?: (lambda.bodyExpression?.text?.contains(Regex("\\bit\\b")) == true)

    /**
     * A `fun interface` object is the interface's adapter around the function ([CppClassTranspiler] emits
     * `ktox_sam_<Interface>` beside the interface). Interface members are all pure virtual here, so an interface with
     * default members has no adapter; nor has a generic one, whose type arguments the factory cannot take.
     */
    /** Kotlin's numeric comparison, through the runtime's own helper. */
    /**
     * A numeric type's constant, written as C++ names it. Every bound comes from std::numeric_limits rather than a
     * literal: `-2147483648` is not an int32_t literal in C++ (it is a negated 2147483648, which does not fit one),
     * and the same holds for every other MIN. A NaN and the infinities have no literal at all.
     */
    override fun numericTypeConstant(
        constant: com.isycat.ktox.core.NumericTypeConstant,
        element: org.jetbrains.kotlin.psi.KtExpression,
    ): String {
        val cppType = CPP_NUMERIC_TYPES[constant.typeName]
        return when {
            cppType == null -> super.numericTypeConstant(constant, element)
            constant.value == com.isycat.ktox.core.KotlinMetadata.NAN_SENTINEL ->
                "std::numeric_limits<$cppType>::quiet_NaN()"
            constant.value == com.isycat.ktox.core.KotlinMetadata.INF_SENTINEL ->
                "std::numeric_limits<$cppType>::infinity()"
            constant.value == com.isycat.ktox.core.KotlinMetadata.NEGINF_SENTINEL ->
                "-std::numeric_limits<$cppType>::infinity()"
            // Kotlin's MIN_VALUE for a floating type is the smallest POSITIVE value, the subnormal 4.9e-324 (Java's
            // Double.MIN_VALUE), which C++ calls denorm_min() - its min() is the smallest NORMAL, 2.2e-308, so
            // `Double.MIN_VALUE.nextDown() == 0.0` answered false; for an integer type it is the lowest, which C++ calls
            // lowest(). max() is the largest of both.
            constant.constantName == "MAX_VALUE" -> "std::numeric_limits<$cppType>::max()"
            constant.constantName == "MIN_VALUE" ->
                if (cppType == "float" || cppType == "double") {
                    "std::numeric_limits<$cppType>::denorm_min()"
                } else {
                    "std::numeric_limits<$cppType>::lowest()"
                }
            else -> super.numericTypeConstant(constant, element)
        }
    }

    private companion object {
        /** The statement forms that are a braced block, and so carry no semicolon of their own. */
        val BLOCK_STATEMENT_HEADS = setOf("{", "if", "else", "for", "while", "do", "switch", "try", "catch")

        /** The C++ type each Kotlin numeric type is, for the limits its constants come from. */
        val CPP_NUMERIC_TYPES: Map<String, String> =
            mapOf("Int" to "int32_t", "Short" to "int16_t", "Byte" to "int8_t", "Long" to "int64_t", "Float" to "float", "Double" to "double")
    }

    override fun samConversion(
        function: String,
        conversion: com.isycat.ktox.core.SamConversion,
        element: KtExpression,
        context: TranspilerContext,
    ): String {
        // Kotlin's Comparator (core's COMPARATOR_CONVERSION): the runtime's comparator value, which carries thenBy and
        // reversed and which sortedWith and friends call.
        // Of the type it compares, where Kotlin names one: its arguments are that type's.
        if (conversion.interfaceFqn == "kotlin.Comparator") {
            return conversion.typeArguments.singleOrNull()?.takeUnless { it == "Any?" }?.let { "ktox::makeComparatorOf<${fileTranspiler.mapType(it)}>($function)" }
                ?: "ktox::makeComparator($function)"
        }
        val declaration = conversion.declaration
        val generic = declaration != null && declaration.typeParameters.isNotEmpty()
        if (declaration == null || conversion.defaultMembers || (generic && conversion.typeArguments.size != declaration!!.typeParameters.size)) {
            throw KtoxUnsupportedException.forSamConversion(
                element,
                "C++ builds a ${conversion.interfaceFqn} object only for a source fun interface with no default members",
            )
        }
        // A GENERIC interface's adapter is a template over its type parameters, named at the conversion (`Check<Int>`).
        val typeArgs = if (generic) "<${conversion.typeArguments.joinToString(", ") { fileTranspiler.mapType(it) }}>" else ""
        return "ktox_sam_${conversion.interfaceName}_of$typeArgs($function)"
    }

    override fun transpileLambda(
        e: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
        val explicitParams = e.valueParameters
        val bindings = mutableListOf<String>()
        // A lambda with a RECEIVER a program function takes (core's LAMBDA_RECEIVER_TYPE): the receiver is its first
        // parameter, `self`, which its body's bare members read through. `this` outside a member did not compile.
        val receiverType = e.getUserData(KtoxLoweringPass.LAMBDA_RECEIVER_TYPE)?.substringAfterLast('.')
        val receiverParam = receiverType?.let { "${fileTranspiler.mapType(it)} self" }
        val ownParams =
            if (explicitParams.isNotEmpty()) {
                explicitParams
                    .mapIndexed { i, param ->
                        destructuredParam(param, i, bindings) ?: run {
                            val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                            "$pType ${cppParamName(param.name, i)}"
                        }
                    }.joinToString(", ")
            } else if (receiverParam == null && takesImplicitIt(e)) {
                // Implicit `it` single-parameter lambda. A forwarding reference: it binds the
                // temporary a `std::function` parameter hands over as well as a container's element.
                "auto&& it"
            } else {
                ""
            }
        val params = listOfNotNull(receiverParam, ownParams.takeIf { it.isNotEmpty() }).joinToString(", ")
        val innerWriter = writer.createInnerWriter()
        val innerExpr =
            if (receiverType != null) {
                CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias = "self", receiverAliasIsPointer = fileTranspiler.isReferenceType(receiverType))
            } else {
                CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
            }
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        bindings.forEach { innerWriter.line(it) }
        val body = e.bodyExpression
        if (body != null) {
            val stmts = body.statements
            stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
            stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        }
        // A lambda the function ANSWERS outlives the frame it was written in: it captures by value (its own copy of
        // each captured name, `mutable` so it may assign that copy), where a lambda passed along captures by
        // reference. `adder(k) = { it + k }` used to reference a parameter that no longer existed.
        // A lambda a labelled return leaves with a VALUE (core's NON_LOCAL_EXIT_TARGET on its wrap) answers that value's
        // type from both the jump and its own last expression: spelled, since the two deduce apart (`return@run "found"`
        // a std::string, `"none"` a const char*).
        val arrow = labelledReturnType(body)?.let { " -> $it" } ?: ""
        // `mutable` only where the body assigns a name it captured: a `mutable` lambda's call is no const member, and one
        // held in a `val` (`const auto`) could not be called at all.
        val mutable = if (writesACapturedName(e)) " mutable" else ""
        return if (escapesItsFrame(e)) "[=]($params)$mutable$arrow {\n$innerWriter}" else "[&]($params)$arrow {\n$innerWriter}"
    }

    /** The C++ type a labelled `return@label value` out of [body] carries, or null when none leaves it with a value. */
    private fun labelledReturnType(body: KtBlockExpression?): String? =
        body?.statements.orEmpty().filterIsInstance<org.jetbrains.kotlin.psi.KtTryExpression>().firstNotNullOfOrNull { tryExpression ->
            tryExpression.catchClauses.singleOrNull()?.getUserData(KtoxLoweringPass.NON_LOCAL_EXIT_TARGET)
                ?.takeIf { com.isycat.ktox.core.JumpKind.RETURN in it.kinds }
                ?.valueTypeText
                ?.let { fileTranspiler.mapType(it) }
        }

    /** Whether [lambda] is what a function returns: the value of a `return`, or an expression body. */
    /**
     * Whether [lambda] assigns a name it captures: not one of its own parameters or locals, nor a local core shares in a
     * box ([KtoxLoweringPass.BOXED_LOCAL_REF]), whose box is written through.
     */
    private fun writesACapturedName(lambda: KtLambdaExpression): Boolean {
        val own = HashSet<String>()
        lambda.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtParameter>().mapNotNullTo(own) { it.name }
        lambda.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtProperty>().mapNotNullTo(own) { it.name }
        fun captured(target: KtExpression?): Boolean {
            val ref = target as? KtNameReferenceExpression ?: return false
            return ref.getReferencedName() !in own && ref.getUserData(KtoxLoweringPass.BOXED_LOCAL_REF) != true
        }
        val assignments = setOf(KtTokens.EQ, KtTokens.PLUSEQ, KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ)
        return lambda.collectDescendantsOfType<KtBinaryExpression>().any { it.operationToken in assignments && captured(it.left) } ||
            lambda.collectDescendantsOfType<org.jetbrains.kotlin.psi.KtUnaryExpression>().any {
                (it.operationToken == KtTokens.PLUSPLUS || it.operationToken == KtTokens.MINUSMINUS) && captured(it.baseExpression)
            }
    }

    private fun escapesItsFrame(lambda: KtLambdaExpression): Boolean {
        var parent: PsiElement? = lambda.parent
        while (parent is KtParenthesizedExpression || parent is KtAnnotatedExpression || parent is KtLabeledExpression) {
            parent = parent.parent
        }
        // The VALUE of an enclosing lambda (`{ a -> { b -> a + b } }`) leaves that lambda's frame the same way.
        val answersEnclosingLambda =
            parent is KtBlockExpression && parent.parent is org.jetbrains.kotlin.psi.KtFunctionLiteral &&
                parent.statements.lastOrNull() === lambda
        return parent is org.jetbrains.kotlin.psi.KtReturnExpression ||
            (parent is KtNamedFunction && parent.bodyExpression === lambda) ||
            answersEnclosingLambda
    }

    /** A lateinit property lives in an optional slot (core's LATEINIT_PROPERTY): initialized when it has a value. */
    override fun transpileLateinitCheck(
        holder: String,
        field: String,
        receiver: KtExpression?,
    ): String {
        val arrow = receiver == null || holder == "this" || exprIsPointer(receiver)
        return "$holder${if (arrow) "->" else "."}$field.has_value()"
    }

    // A C++ function answering Unit is void: where its value is read, it is evaluated and the runtime's Unit answers.
    override fun unitValue(
        rendered: String,
        element: KtExpression,
        context: TranspilerContext,
    ): String = "($rendered, ktox::Unit{})"

    override fun unitObject(
        element: KtExpression,
        context: TranspilerContext,
    ): String = "ktox::Unit{}"

    /**
     * A lateinit property's read (core's LATEINIT_READ): its value out of the optional slot, or Kotlin's
     * UninitializedPropertyAccessException. A read used to unwrap the slot unchecked.
     */
    override fun transpileLateinitRead(
        rendered: String,
        name: String,
    ): String = "ktox::lateinit($rendered, \"$name\")"

    /**
     * A LOCAL function, bound to its name: through a std::function of its declared signature, so its body can call
     * itself, or as `auto` where its return type is inferred (an expression body; Kotlin lets such a function recurse
     * only with a declared type). It used to render as a bare, unbound lambda statement, and every call of it was an
     * undeclared name.
     */
    private fun transpileLocalFunction(
        function: KtNamedFunction,
        context: TranspilerContext,
    ) {
        val name = function.name ?: return
        val paramTypes = function.valueParameters.map { it.typeReference?.text?.let { t -> fileTranspiler.mapType(t) } ?: "auto" }
        val returnType =
            function.typeReference?.text?.let { fileTranspiler.mapType(it) }
                ?: if (function.hasBlockBody()) "void" else null
        val lambda = transpileAnonymousFunction(function, context)
        if (returnType != null && "auto" !in paramTypes) {
            writer.line("std::function<$returnType(${paramTypes.joinToString(", ")})> $name;")
            writer.line("$name = $lambda;")
        } else {
            writer.line("auto $name = $lambda;")
        }
    }

    /**
     * A lambda parameter that DESTRUCTURES (`{ (n, s) -> ... }`): the parameter itself is a slot, and the names bind
     * off it at the top of the body - through ktox::deref, since a data-class element is a reference. The names used
     * to be undeclared inside the body.
     */
    private fun destructuredParam(
        param: org.jetbrains.kotlin.psi.KtParameter,
        index: Int,
        bindings: MutableList<String>,
    ): String? {
        val destructured = param.destructuringDeclaration ?: return null
        val slot = "__ktox_d$index"
        var underscore = 0
        val names = destructured.entries.joinToString(", ") { entry -> entry.name?.takeUnless { it == "_" } ?: "__ktox_u${++underscore}" }
        bindings += "auto&& [$names] = ktox::deref($slot);"
        return "auto&& $slot"
    }

    override fun transpileAnonymousFunction(
        e: KtNamedFunction,
        context: TranspilerContext,
    ): String {
        val params =
            e.valueParameters
                .mapIndexed { i, param ->
                    val pType = param.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                    "$pType ${cppParamName(param.name, i)}"
                }.joinToString(", ")
        val innerWriter = writer.createInnerWriter()
        val innerExpr = CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val blockBody = e.bodyBlockExpression
        if (blockBody != null) {
            // Block body uses explicit `return`s (unlike a lambda's implicit last-statement return).
            blockBody.statements.forEach { innerExpr.transpile(it, innerCtx) }
        } else {
            e.bodyExpression?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        }
        return "[&]($params) {\n$innerWriter}"
    }

    override fun transpileArrayAccess(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String {
        val array = asExpression(e.arrayExpression, context)
        // A reference receiver has no operator[]: Kotlin `a[k]` IS `a.get(k)` — call it through
        // the reference. (Write form `a[k] = v` routes to set(...) in the binary transpiler.)
        if (exprIsPointer(e.arrayExpression)) {
            val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
            return "$array->get($args)"
        }
        // Reading a MAP answers the value or null, and puts nothing. C++'s operator[] puts a default value under a
        // key the map does not hold and answers that, which is a read that grows the map and answers 0 where Kotlin
        // answers null. The WRITE face keeps operator[] — see [arrayAccessTarget].
        if (e.arrayExpression?.resolvesToMapType() == true) {
            val key = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
            return "ktox::get($array, $key)"
        }
        val indices = e.indexExpressions.joinToString("][") { asExpression(it, context) }
        return "$array[$indices]"
    }

    /**
     * The WRITE face of `a[k]`: the slot itself, which for a map is the putting `operator[]`. A READ of a map
     * answers an optional (ktox::get), and an optional is a value — assigning to one would write to a temporary
     * and leave the map as it was.
     */
    internal fun arrayAccessTarget(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String {
        val array = asExpression(e.arrayExpression, context)
        val indices = e.indexExpressions.joinToString("][") { asExpression(it, context) }
        return "$array[$indices]"
    }

    override fun transpileSuperCall(
        superClass: String,
        member: String,
        args: String,
        context: TranspilerContext,
    ): String = if (args.isEmpty()) "$superClass::$member()" else "$superClass::$member($args)"

    override fun transpileSuperPropertyRead(
        superClass: String,
        member: String,
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String = "$superClass::$member"

    /** Whether [expr] is a String LITERAL — no interpolation, so its C++ form is a character array. */
    private fun isStringLiteral(expr: KtExpression): Boolean =
        expr is org.jetbrains.kotlin.psi.KtStringTemplateExpression &&
            expr.entries.none { it is org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression }

    override fun transpileDotFallback(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String {
        val receiverExpr = e.receiverExpression
        // A Kotlin String LITERAL is a `const char[N]` in C++, which has no members at all: `"abc".length` read
        // `"abc".size()` and `"".isEmpty()` read `"".empty()` ("member reference base type 'const char[1]' is not a
        // structure or union"). Every member rendering below needs a std::string, and the helpers take one just as
        // well, so the receiver becomes one here — once, for the call path and the property path alike.
        val receiver = asExpression(receiverExpr, context).let { if (isStringLiteral(receiverExpr)) "std::string($it)" else it }
        val selector = e.selectorExpression
        // `this` is a raw pointer and a reference-classified receiver is a shared_ptr → `->`.
        val sep = memberSep(receiverExpr, receiver)
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // CORE already decided this one: an extension-PROPERTY read the lowering rewrote to
                // `recv.<Prefix>_<name>()`, whose emitted implementation takes the receiver as its
                // ARGUMENT. The tree looks like a method call; rendering it as one names a member
                // the struct does not have (#247).
                // An OBJECT named as the receiver of a free function (an extension on it, `Clock.noon()`) is its instance,
                // the value the function takes; as a qualifier the name was rendered bare, and `Clock_noon(Clock)` named a type.
                val receiverValue by lazy {
                    if (receiverExpr is KtNameReferenceExpression && receiver in fileTranspiler.objectSingletonNames) {
                        "$receiver::instance()"
                    } else {
                        receiverAsArgument(receiverExpr, receiver)
                    }
                }
                if (e.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true) {
                    val freeArgs = buildArgList(selector, context)
                    // With the type arguments Kotlin inferred: C++ cannot deduce `T` of `fun <T> T?.orDefault(d: T)` from an
                    // optional and a literal.
                    val typeArgs = buildTypeArgString(selector).let { if (it.isEmpty()) "" else "<$it>" }
                    return if (freeArgs.isEmpty()) "$funcName$typeArgs($receiverValue)" else "$funcName$typeArgs($receiverValue, $freeArgs)"
                }
                // If this is a same-file extension function, emit as free call: funcName(receiver, args). Not a call the
                // frontend bound to a member, nor a member's accessor a property read was rewritten to: the name alone
                // routed `o.move`'s `getMove()` to an unrelated `fun Unit2.getMove(i: Int)`. Only a call the frontend bound
                // to the program's extension itself, then: `numbers.sum()`, the standard library's, beside the program's
                // `fun List<Int>.sum(offset: Int)` went to the program's, one argument short.
                val boundCallee = selector.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)
                if (funcName in fileTranspiler.extensionFunctions &&
                    boundCallee != null && boundCallee.isExtension && boundCallee.declaration != null &&
                    selector.getUserData(KtoxLoweringPass.MEMBER_ACCESSOR_CALL) != true
                ) {
                    val cppName = fileTranspiler.extensionFunctions[funcName] ?: funcName
                    val args = buildArgList(selector, context)
                    // With its type arguments: a REIFIED parameter (`mixed.only<String>()`) appears in no argument, and C++
                    // cannot deduce it.
                    val typeArgs = buildTypeArgString(selector).let { if (it.isEmpty()) "" else "<$it>" }
                    return if (args.isEmpty()) "$cppName$typeArgs($receiverValue)" else "$cppName$typeArgs($receiverValue, $args)"
                }
                // An enum's synthetic statics are the free functions emitted beside it: Color.values() → Color_values()
                if (receiver in fileTranspiler.enumClassNames && (funcName == "values" || funcName == "valueOf")) {
                    val cppArgs = buildArgList(selector, context)
                    return "${receiver}_$funcName($cppArgs)"
                }
                // Object singleton: Obj.func() → Obj::instance().func(); a reference object's through its pointer.
                if (receiver in fileTranspiler.objectSingletonNames) {
                    val pointer = receiver in fileTranspiler.pointerObjectNames
                    val sep = if (pointer) "->" else "."
                    val inner = transpileDotCall(receiver, funcName, selector, context, receiverExpr, sep = sep)
                    // A member call is spelled on the instance; a call the stdlib branches lowered to a free function
                    // (`Tick.toString()` is `ktox::toString(...)`) takes the instance as its argument, not the type name.
                    if (inner.contains("$receiver$sep")) return inner.replaceFirst("$receiver$sep", "$receiver::instance()$sep")
                    return transpileDotCall("$receiver::instance()", funcName, selector, context, receiverExpr, sep = sep)
                }
                // An ENUM's companion member (core's ENUM_COMPANION_MEMBER): the free face beside the enum.
                (selector.calleeExpression as? KtNameReferenceExpression)
                    ?.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER)
                    ?.let { enumName -> return "${enumName}_$funcName(${buildArgList(selector, context)})" }
                // Any other call on an enum's own name - a computed companion property's getter core called
                // (`Step.first` read as `Step.getFirst()`): the enum's companion is free faces beside it, `Step_getFirst()`.
                if (receiver in fileTranspiler.enumClassNames) return "${receiver}_$funcName(${buildArgList(selector, context)})"
                // A runtime class's companion static (core's RUNTIME_CLASS_STATIC): the runtime class's own, instantiated
                // to the call's result type (`ktox::Result<int32_t>::success(21)`); a failure holds its exception as the
                // pointer the runtime rethrows.
                selector.getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC)?.let {
                    val resultType =
                        callResultType(selector)
                            ?: throw KtoxUnsupportedException("ktox: the result type of `${selector.text.take(80)}` is not known")
                    val owner = fileTranspiler.checkTargetType(resultType)
                    val cppArgs = buildArgList(selector, context)
                    return if (funcName == "failure") "$owner::failed(std::make_exception_ptr($cppArgs))" else "$owner::$funcName($cppArgs)"
                }
                // Companion class static method: Config.foo() → Config::foo(); a GENERIC class's companion is its own
                // struct (`Box_Companion::of(21)`).
                if (receiver in fileTranspiler.companionClasses) {
                    val owner = if (receiver in fileTranspiler.genericCompanionClasses) "${receiver}_Companion" else receiver
                    val cppArgs = buildArgList(selector, context)
                    val typeArgs = buildTypeArgString(selector).let { if (it.isEmpty()) "" else "<$it>" }
                    return if (cppArgs.isEmpty()) {
                        "$owner::$funcName$typeArgs()"
                    } else {
                        "$owner::$funcName$typeArgs($cppArgs)"
                    }
                }
                transpileDotCall(receiver, funcName, selector, context, receiverExpr, sep)
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                // The program's extension property on a receiver the standard library owns (core's EXTENSION_PROPERTY_READ):
                // the free getter this target declares for it, `<Receiver>_<name>(receiver)` (CppPropertyTranspiler).
                e.getUserData(KtoxLoweringPass.EXTENSION_PROPERTY_READ)?.takeIf { it.declaredExtensionReceiverPrefix() == null }?.let { extension ->
                    return "${fileTranspiler.stdlibExtensionPrefix(extension)}_${extension.declaredNativeName() ?: propName}(${receiverAsArgument(receiverExpr, receiver)})"
                }
                when {
                    // An ENUM's companion property (core's ENUM_COMPANION_MEMBER): the free variable beside the enum.
                    selector.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER) != null -> {
                        "${selector.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER)}_$propName"
                    }

                    // Enum class access: Color.RED → Color::RED
                    receiver in fileTranspiler.enumClassNames -> {
                        "$receiver::$propName"
                    }

                    // Object singleton property: Obj.PROP → Obj::instance().PROP; a reference object's through its pointer.
                    receiver in fileTranspiler.objectSingletonNames -> {
                        "$receiver::instance()${if (receiver in fileTranspiler.pointerObjectNames) "->" else "."}$propName"
                    }

                    // Companion class property: Config.DEFAULT_PORT → Config::DEFAULT_PORT (a generic class's own struct).
                    receiver in fileTranspiler.companionClasses -> {
                        if (receiver in fileTranspiler.genericCompanionClasses) "${receiver}_Companion::$propName" else "$receiver::$propName"
                    }

                    else -> {
                        // An enum's identity, which core named ([KtoxLoweringPass.ENUM_IDENTITY_READ]): a C++
                        // enumerator knows neither its name nor its position, and the enum's own emission carries
                        // both.
                        e.getUserData(KtoxLoweringPass.ENUM_IDENTITY_READ)?.let { enumName ->
                            return enumIdentityRead(e, enumName, propName, receiver)
                        }
                        // An enum's CONSTRUCTOR property (core's ENUM_PROPERTY_READ): the value-keyed sidecar beside the
                        // enum - an enumerator carries no fields.
                        e.getUserData(KtoxLoweringPass.ENUM_PROPERTY_READ)?.let { enumName -> return "${enumName}_$propName($receiver)" }
                        // A map entry is a std::pair here, whose members are first and second.
                        e.getUserData(KtoxLoweringPass.MAP_ENTRY_MEMBER)?.let { member ->
                            return if (member == "key") "$receiver.first" else "$receiver.second"
                        }
                        // A Char's `code` (core's CHAR_MEMBER): a char is its code, widened.
                        if (e.charMember() == "code") return "static_cast<int32_t>($receiver)"
                        // A kotlin.math extension PROPERTY (core's MATH_EXTENSION on the read): `2.0.ulp` was a suffix on a
                        // literal, and `.absoluteValue` a member no double has.
                        e.getUserData(KtoxLoweringPass.MATH_EXTENSION)?.let { property ->
                            when (property) {
                                "ulp" -> return "ktox::ulp($receiver)"
                                "absoluteValue" -> return "std::abs($receiver)"
                                "sign" -> return "ktox::sign($receiver)"
                                else -> {}
                            }
                        }
                        transpileDotProperty(
                            receiver,
                            propName,
                            sep,
                            e.receiverExpression,
                            e.isStdlibEligibleMember(),
                            plainMember = e.getUserData(KtoxLoweringPass.PLAIN_MEMBER_ACCESS) == true,
                        )
                    }
                }
            }

            else -> {
                "$receiver$sep${selector?.text ?: ""}"
            }
        }
    }

    /**
     * Handles method calls on a receiver, mapping Kotlin stdlib methods to their C++ equivalents.
     * This covers scope functions (let, also, apply, run), collection operations, and string methods.
     */
    /**
     * [rendered] as the type Kotlin NARROWED this reference to ([KtoxLoweringPass.SMART_CAST_TYPE]).
     *
     * `when (shape) { is Box -> shape.side }` reads a Box's member off something declared a Shape — a dynamic target
     * never notices, and C++ read `shape->side` on the base and did not compile. A narrowed reference IS the derived
     * handle, so the cast goes on the reference itself rather than on each use of it: it accesses the derived
     * members, and converts back wherever the base is what is wanted.
     *
     * Only a class emitted as a POINTER can be cast this way; a narrowing to anything else is left as it was.
     *
     * A smart cast that DROPS A NULL ([KtoxLoweringPass.SMART_CAST_DROPS_NULL]) takes the value out of the optional
     * a nullable is held in: `if (x == null) "-" else x`, `return x` after a null check and `x.length` after one all
     * read the optional itself and did not compile. ktox::unwrap answers a pointer or a plain value as it is.
     */
    /**
     * A bare read of the enclosing INTERFACE's own property from one of its default bodies (`fun greet() = "hi " + who`):
     * the accessor, which is all an interface property is here (a pure virtual the implementor answers). The field name
     * went out, and `Greeter::greet()` read a `who` the interface never had.
     */
    private fun interfacePropertyRead(e: KtNameReferenceExpression): String? {
        val owner = ownerClass as? KtClass ?: return null
        if (!owner.isInterface()) return null
        val parent = e.parent
        if (parent is KtQualifiedExpression && parent.selectorExpression === e) return null
        if (parent is KtCallExpression && parent.calleeExpression === e) return null
        val name = e.getReferencedName()
        val property = owner.body?.properties?.firstOrNull { it.name == name } ?: return null
        if (property.hasInitializer() || property.delegate != null) return null
        val getter = property.declaredNativeName("get") ?: "get${name.replaceFirstChar { it.uppercaseChar() }}"
        return "$getter()"
    }

    /**
     * An object's bare name used as a VALUE (`listOf(Circle(1.0), Empty)`, `s == Empty`): its instance. As a
     * qualifier or a selector the name is rendered by the qualified path.
     */
    private fun objectAsValue(e: KtNameReferenceExpression): String? {
        val name = e.getReferencedName()
        if (name !in fileTranspiler.objectSingletonNames) return null
        val parent = e.parent
        if (parent is KtQualifiedExpression && (parent.receiverExpression === e || parent.selectorExpression === e)) return null
        if (parent is KtCallExpression && parent.calleeExpression === e) return null
        return "$name::instance()"
    }

    /**
     * A bare read of an ENUM's companion member from inside the companion (core's ENUM_COMPANION_MEMBER): the free
     * variable beside the enum. A selector and a callee are routed where they are called.
     */
    private fun enumCompanionFace(e: KtNameReferenceExpression): String? {
        val enumName = e.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER) ?: return null
        val parent = e.parent
        if (parent is org.jetbrains.kotlin.psi.KtQualifiedExpression && parent.selectorExpression === e) return null
        if (parent is KtCallExpression && parent.calleeExpression === e) return null
        return "${enumName}_${e.getReferencedName()}"
    }

    /**
     * An enum value's `name` or `ordinal` (core's ENUM_IDENTITY_READ naming its enum): the function beside the enum, or,
     * where the enum core names is a type parameter in scope (a reified `T : Enum<T>`), the one the value's own enum
     * declares, found by ADL.
     */
    private fun enumIdentityRead(
        read: KtExpression,
        enumName: String,
        member: String,
        receiver: String,
    ): String {
        val typeParameter =
            generateSequence(read.parent) { it.parent }.any { owner ->
                (owner as? org.jetbrains.kotlin.psi.KtTypeParameterListOwner)?.typeParameters?.any { it.name == enumName } == true
            }
        return if (typeParameter) "ktox_enum_$member($receiver)" else "${enumName}_$member($receiver)"
    }

    private fun narrowedToSmartCast(
        e: KtNameReferenceExpression,
        rendered: String,
    ): String {
        val narrowed = e.getUserData(KtoxLoweringPass.SMART_CAST_TYPE)
        // A boxed local (core's BOXED_LOCAL_REF): the variable in its shared box, read or assigned.
        if (e.getUserData(KtoxLoweringPass.BOXED_LOCAL_REF) == true) return "(*$rendered)"
        // Narrowed from `Any` (core's SMART_CAST_FROM_ANY): the value comes out of the runtime's box, whatever it is -
        // a reference, an Int, a String. A pointer cast of the box did not compile.
        if (narrowed != null && e.getUserData(KtoxLoweringPass.SMART_CAST_FROM_ANY) == true) {
            return "ktox::anyAs<${fileTranspiler.checkTargetType(narrowed)}>($rendered)"
        }
        // Narrowed from a TYPE PARAMETER (core's SMART_CAST_FROM_TYPE_PARAMETER): the value, whatever T was instantiated
        // with, boxed and taken out of the box as what Kotlin found it to be.
        if (narrowed != null && e.getUserData(KtoxLoweringPass.SMART_CAST_FROM_TYPE_PARAMETER) == true) {
            return "ktox::anyAs<${fileTranspiler.checkTargetType(narrowed)}>(ktox::toAnyOrNull($rendered))"
        }
        val unwrapped = if (e.getUserData(KtoxLoweringPass.SMART_CAST_DROPS_NULL) == true) "ktox::unwrap($rendered)" else rendered
        if (narrowed == null) return unwrapped
        // Narrowed to an ENUM from an interface it implements (core's SMART_CAST_VIA_INTERFACE): the entry out of the face
        // the reference is (CppEnumFaceTranspiler). The reference's own members are the enum's free functions over it.
        if (e.getUserData(KtoxLoweringPass.SMART_CAST_VIA_INTERFACE) == true && fileTranspiler.typeModel.kindOf(narrowed) == CppClassKind.ENUM) {
            return "ktox::enumHeld<${fileTranspiler.mapType(narrowed, wrapPointer = false)}>($unwrapped)"
        }
        if (!fileTranspiler.isReferenceType(narrowed)) return unwrapped
        // From an INTERFACE (core's SMART_CAST_VIA_INTERFACE), a virtual base here: only a dynamic cast goes down from one.
        if (e.getUserData(KtoxLoweringPass.SMART_CAST_VIA_INTERFACE) == true) {
            return "std::dynamic_pointer_cast<${fileTranspiler.mapType(narrowed, wrapPointer = false)}>($unwrapped)"
        }
        return "std::static_pointer_cast<${fileTranspiler.mapType(narrowed, wrapPointer = false)}>($unwrapped)"
    }

    private fun transpileDotCall(
        receiver: String,
        funcName: String,
        call: KtCallExpression,
        context: TranspilerContext,
        receiverExpr: KtExpression? = null,
        /** The member separator the CALLER decided (it holds the receiver's expression/shape). */
        sep: String? = null,
    ): String {
        val resolvedSep = sep ?: if (receiver == "this") "->" else "."
        val receiverIsRef = resolvedSep == "->"
        // `value.fn(args)` on a function VALUE typed `T.() -> R` (core's RECEIVER_FUNCTION_VALUE_CALL): the qualifier
        // is the function's first argument. The member form named a member the class does not have.
        if (call.getUserData(KtoxLoweringPass.RECEIVER_FUNCTION_VALUE_CALL) == true) {
            val passed = buildArgList(call, context)
            return if (passed.isEmpty()) "$funcName($receiver)" else "$funcName($receiver, $passed)"
        }
        // An implicit `operator fun invoke` on a PROPERTY's value (`b.pred()`, and `b?.pred()` through the safe call's
        // own lambda; core's OPERATOR_INVOKE_CALL): the property's value is the object whose `invoke` is the call. As a
        // member call it named a function the receiver's class does not have.
        if (call.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
            val plain = call.parent?.getUserData(KtoxLoweringPass.PLAIN_MEMBER_ACCESS) == true
            val value =
                if (!plain && funcName in fileTranspiler.computedPropertyNames) {
                    "$receiver${resolvedSep}get${funcName.replaceFirstChar { it.uppercaseChar() }}()"
                } else {
                    "$receiver$resolvedSep$funcName"
                }
            val invoked = call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.receiverFqn?.substringBefore('<')?.substringAfterLast('.')
            val valueSep = if (invoked != null && fileTranspiler.isReferenceType(invoked)) "->" else "."
            return "$value${valueSep}invoke(${buildArgList(call, context)})"
        }
        // A Grouping's member (core's GROUPING_MEMBER): the runtime Grouping's own, every argument in its place - a lambda
        // written in parentheses (`fold({ k, _ -> 0 }, { .. })`) and a seed beside a trailing one (`foldTo(dest, 0) { }`).
        // `aggregate` names the map it answers: its accumulator is that map's value, which a generic lambda cannot say.
        call.getUserData(KtoxLoweringPass.GROUPING_MEMBER)?.let { answered ->
            val every = call.valueArguments.mapNotNull { it.getArgumentExpression()?.let { a -> asExpression(a, context) } }
            val member =
                if (funcName == "aggregate" && answered.isNotEmpty()) {
                    "template $funcName<${fileTranspiler.mapType(answered)}>"
                } else {
                    funcName
                }
            return "$receiver.$member(${every.joinToString(", ")})"
        }
        val allRegular =
            call.valueArguments
                .filter { it.getArgumentExpression() !is KtLambdaExpression }
        val trailingLambda =
            call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: call.valueArguments
                    .lastOrNull()
                    ?.takeIf { it.getArgumentExpression() is KtLambdaExpression }
                    ?.let { it.getArgumentExpression() as KtLambdaExpression }
        // A FUNCTION-TYPED argument where a lambda literal would stand (core's FUNCTION_TYPED_ARGUMENT): `xs.map(f)`,
        // `xs.first(isEven)`. It leaves the regular list and stands in the lambda's slot, so every route below asks
        // `functionArgument` where it used to ask for a trailing lambda. The argument rendered nothing there.
        val functionValue: KtExpression? =
            if (trailingLambda == null) {
                allRegular.singleOrNull()?.getArgumentExpression()?.takeIf { it.getUserData(KtoxLoweringPass.FUNCTION_TYPED_ARGUMENT) == true }
            } else {
                null
            }
        val regularArgs = allRegular.filter { it.getArgumentExpression() !== functionValue }
        val functionArgument: KtExpression? = trailingLambda ?: functionValue
        val lambdaBody = trailingLambda?.bodyExpression

        fun lambdaStr(
            paramOverride: String? = null,
            implicitReturn: Boolean = false,
            innerReceiverAlias: String? = null,
            innerReceiverAliasIsPointer: Boolean = false,
        ): String {
            if (trailingLambda == null) {
                // A function VALUE where a lambda literal would stand (`map(::twice)`, `map(f)`): the value itself.
                return functionValue?.let { asExpression(it, context) } ?: ""
            }
            val params = trailingLambda.valueParameters
            val bindings = mutableListOf<String>()
            val cppParams =
                when {
                    params.isNotEmpty() -> {
                        params
                            .mapIndexed { i, p ->
                                destructuredParam(p, i, bindings) ?: run {
                                    val t = p.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto"
                                    "$t ${cppParamName(p.name, i)}"
                                }
                            }.joinToString(", ")
                    }

                    paramOverride != null -> {
                        paramOverride
                    }

                    takesImplicitIt(trailingLambda) -> {
                        "auto&& it"
                    }

                    lambdaBody?.text?.contains(Regex("\\bself\\b")) == true -> {
                        "auto& self"
                    }

                    else -> {
                        ""
                    }
                }
            val innerWriter = writer.createInnerWriter()
            val innerExpr =
                CppExpressionTranspiler(
                    innerWriter,
                    ownerClass,
                    fileTranspiler,
                    innerReceiverAlias ?: receiverAlias,
                    if (innerReceiverAlias != null) innerReceiverAliasIsPointer else receiverAliasIsPointer,
                )
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            bindings.forEach { innerWriter.line(it) }
            if (implicitReturn) {
                val stmts = lambdaBody?.statements ?: emptyList()
                stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
            } else {
                lambdaBody?.let { innerExpr.transpileBlock(it, innerCtx) }
            }
            val arrow = labelledReturnType(lambdaBody)?.let { " -> $it" } ?: ""
            return "[&]($cppParams)$arrow {\n$innerWriter}"
        }

        val args =
            regularArgs.joinToString(", ") {
                it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
            }

        // The plain method call — the `else` of the stdlib `when`, and the ONLY path when core
        // classified this call as NOT stdlib-eligible (a user symbol claims the name).
        // `f.invoke(x)` on a FUNCTION VALUE is the call itself — a std::function has no member named invoke, and
        // Kotlin's `?.invoke()` reaches here through the safe call's own lambda. Which receivers are function values
        // is core's ([KtoxLoweringPass.FUNCTION_VALUE_INVOKE]), so a class of the program's own that declares
        // `operator fun invoke` still gets its method.
        // Every argument, the trailing lambda's too: `twice.invoke(1) { 2 }` went out as `twice(1)`.
        if (call.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) return "$receiver(${buildArgList(call, context)})"

        fun plainDotCall(): String {
            // `x.toString()` on a VALUE (an enum's entry, an object's struct): its string form, which ktox::toString answers
            // for every value - its own toString where it has one. An entry is an enumerator, with no members to call.
            if (funcName == "toString" && call.valueArguments.isEmpty() && resolvedSep == ".") return "ktox::toString($receiver)"
            // The FINAL callee name, already resolved by CORE against the receiver's type and passed
            // in (null only when this emitter is reached without core resolution — then funcName IS
            // the final name).
            val nativeName = funcName
            val params = call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.valueParameters.orEmpty()
            if (functionArgument == null && params.lastOrNull()?.isVararg == true) {
                // A trailing vararg: [buildArgList] braces its arguments into the std::initializer_list.
                return "$receiver$resolvedSep$nativeName(${buildArgList(call, context)})"
            }
            // The arguments slot as a plain call's do - by NAME where the call names them, an omitted interior
            // default materialized, the trailing lambda last. They went out in source order: `s.put(d = true,
            // a = 3)` handed `true` to `a`.
            // `this` is a raw pointer and a reference receiver is a shared_ptr — both take the
            // arrow (bare accessor reads lower to `this.<prop>` qualified form in core and
            // land here).
            // A generic MEMBER call is written with the type arguments the frontend resolved (core's
            // RESOLVED_TYPE_ARGUMENTS), as a bare generic call is: C++ cannot deduce `R` in `fun <R> map(f: (T) -> R)`
            // from a lambda, and `box->map([&](auto&& it) { ... })` did not compile.
            val typeArgs = buildTypeArgString(call).let { if (it.isEmpty()) "" else "<$it>" }
            return callWithDefaults(call, context, { buildArgList(call, context) }) { "$receiver$resolvedSep$nativeName$typeArgs($it)" }
        }
        // A kotlin.math RECEIVER extension, by core's stamp (MATH_EXTENSION): the same names are anyone's members
        // elsewhere, so the name alone says nothing.
        call.getUserData(KtoxLoweringPass.MATH_EXTENSION)?.let { fn ->
            when (fn) {
                // Kotlin's roundToInt/roundToLong: half up, saturated, NaN refused.
                "roundToInt" -> return "ktox::roundToInt32($receiver)"
                "roundToLong" -> return "ktox::roundToInt64($receiver)"
                "pow" -> return "std::pow($receiver, $args)"
                // The IEEE remainder and the sign copy are <cmath>'s; the neighbours are nextafter towards an infinity
                // or the value given. Written as members, `5.0.IEEErem(3.0)` was a suffix on a literal.
                "IEEErem" -> return "std::remainder($receiver, $args)"
                "withSign" -> return "std::copysign($receiver, $args)"
                "nextUp" -> return "std::nextafter($receiver, std::numeric_limits<double>::infinity())"
                "nextDown" -> return "std::nextafter($receiver, -std::numeric_limits<double>::infinity())"
                "nextTowards" -> return "std::nextafter($receiver, $args)"
                "ulp" -> return "ktox::ulp($receiver)"
                // The integers' bit functions: the runtime's, over the receiver's own width.
                "countOneBits", "countLeadingZeroBits", "countTrailingZeroBits", "takeHighestOneBit", "takeLowestOneBit" ->
                    return "ktox::$fn($receiver)"
                "rotateLeft", "rotateRight" -> return "ktox::$fn($receiver, $args)"
                else -> {}
            }
        }
        // `componentN()` on a Pair, a Triple or an entry (core's tuple-component resolver): the member of that
        // position, which a std::pair and the runtime's Triple carry by name.
        tupleComponentIndex(funcName, call, receiverExpr)?.let { index ->
            TUPLE_COMPONENT_MEMBERS.getOrNull(index - 1)?.let { member -> return "$receiver.$member" }
        }
        // A Char's member (core's CHAR_MEMBER): a char has no methods, so the predicates and conversions are the
        // runtime's free functions of the name.
        call.charMember()?.let { member ->
            if (member in CHAR_RUNTIME_MEMBERS) return "ktox::$member($receiver${if (args.isNotEmpty()) ", $args" else ""})"
        }
        // A String's plain `equals(other)`, the member every value has: Kotlin's equality, a value of another type unequal.
        // std::string has no such member. (Its `equals(other, ignoreCase)` is the Kotlin-written runtime's.)
        if (funcName == "equals" && call.valueArguments.size == 1 && call.getUserData(KtoxStringSurface.CHAR_SEQUENCE_RECEIVER) == true) {
            return "ktox::eq($receiver, $args)"
        }
        // A DATA CLASS's copy: the emitted copy takes every property as an optional, in declaration order, and a
        // call names the ones it changes - C++ has no named arguments, so each slot is filled from the argument
        // that names it (or the next positional one) and std::nullopt otherwise; trailing nullopts are the
        // defaults. `a.copy(qty = 3)` used to render `a->copy(3)` against a copy() taking nothing.
        call.getUserData(KtoxLoweringPass.DATA_CLASS_COPY)?.let { properties ->
            val byName = call.valueArguments.filter { it.getArgumentName() != null }.associateBy { it.getArgumentName()!!.asName.asString() }
            val positional = call.valueArguments.filter { it.getArgumentName() == null }
            var next = 0
            val slots =
                properties.map { property ->
                    val argument = byName[property] ?: positional.getOrNull(next)?.also { next++ }
                    argument?.getArgumentExpression()?.let { asExpression(it, context) } ?: "std::nullopt"
                }
            return "$receiver${resolvedSep}copy(${slots.dropLastWhile { it == "std::nullopt" }.joinToString(", ")})"
        }

        if (!call.isStdlibEligibleCall()) return plainDotCall()

        // Numeric coercions route to the std algorithms: x.coerceAtMost(hi) -> std::min(x, hi),
        // x.coerceAtLeast(lo) -> std::max(x, lo), x.coerceIn(lo, hi) -> std::clamp(x, lo, hi).
        // WHICH op, and whether this call is the numeric overload at all, is core's decision (#238) —
        // the name alone also matches Kotlin's Comparable overload, which no math op can render.
        call.getUserData(KtoxLoweringPass.COERCE_LOWERING)?.let { op ->
            if (functionArgument == null) return "std::$op($receiver, $args)"
        }

        return when (funcName) {
            // ---- Scope functions ----
            "let" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::let($receiver, $lambda)"
            }

            "also" -> {
                val lambda = lambdaStr("auto&& it")
                "ktox::also($receiver, $lambda)"
            }

            "apply" -> {
                val lambda =
                    lambdaStr(
                        "auto& self",
                        innerReceiverAlias = "self",
                        innerReceiverAliasIsPointer = receiverIsRef,
                    )
                "ktox::apply($receiver, $lambda)"
            }

            // The QUALIFIED `x.run { }` binds x as the lambda's receiver, exactly as `with(x) { }` does; it rendered
            // the bare run, and the body's `this` had nothing to name.
            "run" -> {
                val lambda = lambdaStr("auto& self", implicitReturn = true, innerReceiverAlias = "self", innerReceiverAliasIsPointer = receiverIsRef)
                "ktox::with($receiver, $lambda)"
            }

            "takeIf" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::takeIf($receiver, $lambda)"
            }

            "takeUnless" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::takeUnless($receiver, $lambda)"
            }

            // ---- Collection operations ----
            "forEach" -> {
                val lambda = lambdaStr("auto&& it")
                "ktox::forEach($receiver, $lambda)"
            }

            "map" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::map($receiver, $lambda)"
            }

            "filter" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::filter($receiver, $lambda)"
            }

            // The no-argument forms draw from the default Random; the forms taking a Random are the Kotlin-written
            // runtime's, which a call reaches before this.
            "random", "randomOrNull", "shuffled", "shuffle" -> {
                if (args.isEmpty()) "ktox::$funcName($receiver)" else "ktox::$funcName($receiver, $args)"
            }

            "filterNotNull" -> {
                "ktox::filterNotNull($receiver)"
            }

            // `list.iterator()`: the runtime's Iterator value (hasNext / next).
            "iterator" -> {
                "ktox::iterator($receiver)"
            }

            // `filterIsInstance<T>()`: T is a reified TYPE argument (core names the class when the argument is
            // inferred). It rendered as a member the list does not have.
            "filterIsInstance" -> {
                val target =
                    call.typeArguments.singleOrNull()?.typeReference?.text
                        ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_TABLE)
                        ?: throw KtoxUnsupportedException.forUnknownReifiedType(call, funcName)
                "ktox::filterIsInstance<${fileTranspiler.checkTargetType(target)}>($receiver)"
            }

            // Kotlin's listIterator([index]): the runtime's cursor over the list's shared storage.
            "listIterator" -> {
                if (args.isEmpty()) "ktox::listIterator($receiver)" else "ktox::listIterator($receiver, $args)"
            }

            // Its `To` twin: the elements that are a T added to the destination, which is answered.
            "filterIsInstanceTo" -> {
                // The reified R is inferred from the destination's element type as often as written: core's
                // INSTANCE_FILTER_TYPE names it either way.
                val target =
                    call.typeArguments.singleOrNull()?.typeReference?.text
                        ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_TYPE)
                        ?: call.getUserData(KtoxLoweringPass.INSTANCE_FILTER_TABLE)
                        ?: throw KtoxUnsupportedException.forUnknownReifiedType(call, funcName)
                "ktox::filterIsInstanceTo<${fileTranspiler.checkTargetType(target)}>($receiver, $args)"
            }

            "mapNotNull" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::mapNotNull($receiver, $lambda)"
            }

            "mapIndexedNotNull" -> {
                val lambda = lambdaStr("int32_t index, auto&& it", implicitReturn = true)
                "ktox::mapIndexedNotNull($receiver, $lambda)"
            }

            // A null collection or String as an empty one; nothing in it as the default's answer.
            "orEmpty" -> {
                "ktox::orEmpty($receiver)"
            }

            "ifEmpty", "ifBlank" -> {
                val lambda = lambdaStr(implicitReturn = true)
                "ktox::$funcName($receiver, $lambda)"
            }

            "any" -> {
                // `any()` without a predicate asks whether there is an element; it rendered `ktox::any(xs, )`.
                if (functionArgument == null) {
                    "ktox::any($receiver)"
                } else {
                    "ktox::any($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})"
                }
            }

            "all" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::all($receiver, $lambda)"
            }

            "none" -> {
                // `none()` without a predicate is emptiness.
                if (functionArgument == null) "$receiver.empty()" else "ktox::none($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})"
            }

            "sorted" -> {
                "ktox::sorted($receiver)"
            }

            // Sequence operations — asSequence() wraps the receiver in a lazy KtoxSequence<T>.
            // Subsequent collection operations (filter, map, …) are overloaded in ktox-lib.hpp
            // to accept KtoxSequence<T> and delegate to its lazy methods transparently.
            "asSequence" -> {
                "ktox::asSequence($receiver)"
            }

            // An Iterable view: a List here (a map's, its entries).
            "asIterable" -> {
                "ktox::asIterable($receiver)"
            }

            "constrainOnce" -> {
                "$receiver"
            }

            // Kotlin's comparator family: `sortedWith` answers a new list, `sortWith` orders this one, and
            // max/min take the element the comparator puts last or first.
            "sortWith", "maxWith", "minWith", "maxWithOrNull", "minWithOrNull" -> {
                // A comparator VALUE (`compareBy(...)`, a variable) is the argument; a trailing lambda is the comparator.
                val comparator = if (functionArgument != null) lambdaStr("auto& a, auto& b", implicitReturn = true) else args
                "ktox::$funcName($receiver, $comparator)"
            }

            "sortedWith" -> {
                // A comparator VALUE (`compareBy(...)`, a variable) is the argument; a trailing lambda is the comparator.
                if (functionArgument == null) {
                    "ktox::sortedWith($receiver, $args)"
                } else {
                    val lambda = lambdaStr("auto& a, auto& b", implicitReturn = true)
                    "ktox::sortedWith($receiver, $lambda)"
                }
            }

            "substringBefore", "substringAfter", "substringBeforeLast", "substringAfterLast" -> {
                "ktox::$funcName($receiver, $args)"
            }

            "runningFold", "scan" -> {
                val lambda = lambdaStr("auto acc, auto&& it", implicitReturn = true)
                "ktox::$funcName($receiver, $args, $lambda)"
            }

            "foldIndexed" -> {
                val lambda = lambdaStr("auto index, auto acc, auto&& it", implicitReturn = true)
                "ktox::foldIndexed($receiver, $args, $lambda)"
            }

            "foldRight" -> {
                val lambda = lambdaStr("auto&& it, auto acc", implicitReturn = true)
                "ktox::foldRight($receiver, $args, $lambda)"
            }

            "reduceRight" -> {
                val lambda = lambdaStr("auto&& it, auto acc", implicitReturn = true)
                "ktox::reduceRight($receiver, $lambda)"
            }

            "reduceIndexed" -> {
                val lambda = lambdaStr("auto index, auto acc, auto&& it", implicitReturn = true)
                "ktox::reduceIndexed($receiver, $lambda)"
            }

            "runningReduce" -> {
                val lambda = lambdaStr("auto acc, auto&& it", implicitReturn = true)
                "ktox::runningReduce($receiver, $lambda)"
            }

            "sortedBy" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::sortedBy($receiver, $lambda)"
            }

            "sortedByDescending" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::sortedByDescending($receiver, $lambda)"
            }

            "joinToString" -> {
                // Kotlin's separator, prefix and postfix are positional, and a trailing lambda transforms each
                // element - which is how a list of enums reaches its Kotlin form.
                // The five arguments before the transform (separator, prefix, postfix, limit, truncated) are slotted as
                // Kotlin binds them: a NAMED one to its parameter, the positional ones in order - counted as ARGUMENTS,
                // since a separator may itself contain a comma. `joinToString(limit = 2, truncated = "...")` went out
                // positionally, the limit in the separator's slot.
                val named = regularArgs.any { it.getArgumentName() != null }
                if (functionArgument != null || named) {
                    val byName = regularArgs.filter { it.getArgumentName() != null }.associateBy { it.getArgumentName()!!.asName.asString() }
                    val positional = regularArgs.filter { it.getArgumentName() == null }.iterator()
                    val defaults = listOf("\", \"", "\"\"", "\"\"", "-1", "\"...\"")
                    val five =
                        JOIN_TO_STRING_PARAMETERS.mapIndexed { i, parameter ->
                            (byName[parameter] ?: positional.takeIf { it.hasNext() }?.next())
                                ?.getArgumentExpression()
                                ?.let { asExpression(it, context) }
                                ?: defaults[i]
                        }
                    val transform = if (functionArgument != null) ", ${lambdaStr("auto&& it", implicitReturn = true)}" else ""
                    "ktox::joinToString($receiver, ${five.joinToString(", ")}$transform)"
                } else {
                    "ktox::joinToString($receiver, ${if (args.isNotEmpty()) args else "\", \""})"
                }
            }

            "count" -> {
                if (functionArgument != null) {
                    // The predicate ANSWERS: without the implicit return its body was a void statement. Through the
                    // runtime, which takes the receiver ONCE: `std::count_if(r.begin(), r.end(), ...)` named a
                    // temporary receiver twice, two different strings, and read between them.
                    val lambda = lambdaStr("auto&& it", implicitReturn = true)
                    "ktox::count($receiver, $lambda)"
                } else {
                    "static_cast<int32_t>($receiver.size())"
                }
            }

            "isEmpty" -> {
                "$receiver.empty()"
            }

            "isNotEmpty" -> {
                "!$receiver.empty()"
            }

            // With a predicate, through the runtime, which takes the receiver ONCE (as `count` does): an inlined
            // std::find_if spelled a call receiver three times and compared the iterators of two temporaries.
            "first" -> {
                if (functionArgument != null) {
                    val lambda = lambdaStr("auto&& it", implicitReturn = true)
                    "ktox::first($receiver, $lambda)"
                } else {
                    // The runtime's: Kotlin's NoSuchElementException for an empty receiver, and a range's and a sequence's.
                    "ktox::first($receiver)"
                }
            }

            "last" -> {
                if (functionArgument != null) {
                    val lambda = lambdaStr("auto&& it", implicitReturn = true)
                    "ktox::last($receiver, $lambda)"
                } else {
                    "ktox::last($receiver)"
                }
            }

            "firstOrNull" -> {
                if (functionArgument != null) {
                    val lambda = lambdaStr("auto&& it", implicitReturn = true)
                    "ktox::firstOrNull($receiver, $lambda)"
                } else {
                    "ktox::firstOrNull($receiver)"
                }
            }

            "lastOrNull" -> {
                if (functionArgument == null) {
                    "ktox::lastOrNull($receiver)"
                } else {
                    val lambda = lambdaStr("auto&& it", implicitReturn = true)
                    "ktox::lastOrNull($receiver, $lambda)"
                }
            }

            "sumOf", "sumBy", "sumByDouble" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::sumOf($receiver, $lambda)"
            }

            "minOrNull" -> {
                "ktox::minOrNull($receiver)"
            }

            "maxOrNull" -> {
                "ktox::maxOrNull($receiver)"
            }

            // Kotlin's selector-less max() / min(): NoSuchElementException on an empty container, by compareValues.
            "max", "min" -> {
                if (args.isEmpty()) "ktox::$funcName($receiver)" else "std::$funcName($receiver, $args)"
            }

            "contains" -> {
                if (args.isNotEmpty()) "ktox::contains($receiver, $args)" else "$receiver.count($args)"
            }

            // Where an element is, or -1. `.find(x)` is not a member a list has, and the comparison is Kotlin's
            // equality, so a data-class element is found by value rather than by address.
            "indexOf" -> {
                "ktox::indexOfElement($receiver, $args)"
            }

            // A sorted list's search: the key's index, else -(insertion point) - 1.
            "binarySearch" -> {
                // By a comparison lambda (`binarySearch { it.compareTo(x) }`), fromIndex / toIndex before it.
                if (call.lambdaArguments.isNotEmpty()) {
                    val bounds = if (args.isEmpty()) "" else ", $args"
                    "ktox::binarySearchBy($receiver, ${lambdaStr("auto&& it", implicitReturn = true)}$bounds)"
                } else {
                    "ktox::binarySearch($receiver, $args)"
                }
            }

            "lastIndexOf" -> {
                "ktox::lastIndexOfElement($receiver, $args)"
            }

            "toList", "toMutableList" -> {
                "ktox::toList($receiver)"
            }

            "toSet", "toMutableSet", "toHashSet" -> {
                // Kotlin's toSet keeps the first of each element, in encounter order: a ktox::LinkedSet. The receiver
                // is passed once; spelling it for both begin() and end() evaluated a temporary receiver twice.
                "ktox::toSet($receiver)"
            }

            "toMap" -> {
                "ktox::toMap($receiver)"
            }
            // Kotlin's toSortedSet / toSortedMap: the runtime's sorted copy, in the order of the comparator the call was
            // given (the argument core stamped COMPARATOR_ARGUMENT) or natural order.
            "toSortedSet", "toSortedMap" -> {
                val comparator =
                    regularArgs.mapNotNull { it.getArgumentExpression() }.firstOrNull { it.getUserData(KtoxLoweringPass.COMPARATOR_ARGUMENT) == true }
                if (comparator == null) "ktox::$funcName($receiver)" else "ktox::${funcName}With($receiver, ${asExpression(comparator, context)})"
            }

            "size" -> {
                "static_cast<int32_t>($receiver.size())"
            }

            // `add(element)` is the container's own add, which answers Kotlin's Boolean (a list always changed, a set
            // only for a new element); push_back answered nothing, and `list.add(x).toString()` did not compile.
            "add" -> {
                if (regularArgs.size == 1) {
                    "$receiver.add($args)"
                } else {
                    val combinedArgs =
                        if (args.isEmpty()) {
                            if (functionArgument != null) lambdaStr() else ""
                        } else {
                            if (functionArgument != null) "$args, ${lambdaStr()}" else args
                        }
                    return "$receiver.add($combinedArgs)"
                }
            }

            "addAll" -> {
                // Both faces are a member that reads the argument ONCE. Spelling it twice — `$args.begin()` and
                // `$args.end()` — built one container per spelling for a temporary argument, and ran the range from
                // one container's begin to another's end. A Set adds each element it does not already hold and
                // answers whether any was new; a List appends them all.
                "$receiver.addAll($args)"
            }

            "remove" -> {
                // A Map removes the entry under the KEY and answers the value it held, or null. The erase below is
                // the LIST shape — the elements equal to the argument — and a map holds pairs, so comparing one with
                // a key does not even compile.
                if (receiverExpr?.resolvesToMapType() == true) return "ktox::removeKey($receiver, $args)"
                // A Set removes the element equal to the argument, and answers whether it held one.
                if (receiverExpr?.resolvesToSetType() == true) return "$receiver.remove($args)"
                // A List removes the FIRST element equal to the argument and answers whether it was there.
                // `erase(std::remove(…), end())` removed EVERY equal element, answered an iterator rather than a
                // Boolean, and compared references by address.
                "ktox::removeElement($receiver, $args)"
            }

            "removeAt" -> {
                // Kotlin answers the element it took out; erase() answers the iterator that followed it.
                "ktox::removeAt($receiver, $args)"
            }

            "get" -> {
                when {
                    regularArgs.isEmpty() -> "$receiver.get()"
                    // Kotlin's Map.get answers the value or null, and puts nothing — the same face as `m[k]`.
                    receiverExpr?.resolvesToMapType() == true -> "ktox::get($receiver, $args)"
                    // A list's, an array's or a string's `get(i)` (core's INDEXED_GET_CALL): the bound-checked read the
                    // runtime's List and String carry, which throws IndexOutOfBoundsException where `[i]` is undefined.
                    call.getUserData(KtoxLoweringPass.INDEXED_GET_CALL) == true -> "ktox::getAt($receiver, $args)"
                    else -> "$receiver[$args]"
                }
            }

            // `set(i, v)` by name: the runtime's, which replaces and answers what it replaced (`xs[i, v]` was C++'s comma
            // operator, a read of `xs[v]`).
            "set" -> {
                "ktox::setAt($receiver, $args)"
            }

            "plus" -> {
                "ktox::concat($receiver, $args)"
            }

            // ---- Collection operations with lambdas ----
            "flatMap" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::flatMap($receiver, $lambda)"
            }

            "zip" -> {
                // `zip(other) { a, b -> }` answers the transform's values, not pairs.
                if (functionArgument != null) "ktox::zip($receiver, $args, ${lambdaStr(implicitReturn = true)})" else "ktox::zip($receiver, $args)"
            }

            "take" -> {
                "ktox::take($receiver, $args)"
            }

            "takeLast" -> {
                "ktox::takeLast($receiver, $args)"
            }

            "elementAt" -> "ktox::elementAt($receiver, $args)"
            "withIndex" -> "ktox::withIndex($receiver)"
            "elementAtOrNull" -> "ktox::elementAtOrNull($receiver, $args)"
            "elementAtOrElse" -> "ktox::elementAtOrElse($receiver, $args, ${lambdaStr("auto&& it", implicitReturn = true)})"
            "single" -> {
                if (functionArgument != null) "ktox::single($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})" else "ktox::single($receiver)"
            }
            "singleOrNull" -> {
                if (functionArgument != null) "ktox::singleOrNull($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})" else "ktox::singleOrNull($receiver)"
            }

            "partition" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::partition($receiver, $lambda)"
            }

            // With its transform (`windowed(2) { it.sum() }`), which the rendering dropped as it did chunked's: the windows
            // were answered, not their transforms.
            "windowed" -> {
                if (call.lambdaArguments.isNotEmpty()) {
                    "ktox::windowedWith($receiver, ${lambdaStr("auto&& it", implicitReturn = true)}${if (args.isEmpty()) "" else ", $args"})"
                } else {
                    "ktox::windowed($receiver, $args)"
                }
            }

            // With its transform (`chunked(3) { it.sum() }`), which the rendering used to drop.
            "chunked" -> {
                if (call.lambdaArguments.isNotEmpty()) {
                    "ktox::chunked($receiver, $args, ${lambdaStr("auto&& it", implicitReturn = true)})"
                } else {
                    "ktox::chunked($receiver, $args)"
                }
            }

            // Kotlin's Grouping: the source and its key selector, answered by its own members.
            "groupingBy" -> {
                "ktox::groupingBy($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})"
            }

            // Kotlin's associate { k to v }: the map of the pairs.
            "associate" -> {
                "ktox::associate($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})"
            }

            "associateWith" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::associateWith($receiver, $lambda)"
            }

            "drop" -> {
                "ktox::drop($receiver, $args)"
            }

            "takeWhile" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::take_while($receiver, $lambda)"
            }

            "dropWhile" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::drop_while($receiver, $lambda)"
            }

            "sum" -> {
                "ktox::sum($receiver)"
            }

            "fold" -> {
                val seed = args
                val lambda = lambdaStr("auto acc, auto&& it", implicitReturn = true)
                "ktox::fold($receiver, $seed, $lambda)"
            }

            "reduce" -> {
                val lambda = lambdaStr("auto acc, auto&& it", implicitReturn = true)
                "ktox::reduce($receiver, $lambda)"
            }

            "distinct" -> {
                "ktox::distinct($receiver)"
            }

            "flatten" -> {
                "ktox::flatten($receiver)"
            }

            "forEachIndexed" -> {
                val lambda = lambdaStr("int32_t index, auto&& it")
                "ktox::forEachIndexed($receiver, $lambda)"
            }

            "mapIndexed" -> {
                val lambda = lambdaStr("int32_t index, auto&& it", implicitReturn = true)
                "ktox::mapIndexed($receiver, $lambda)"
            }

            "flatMapIndexed" -> {
                val lambda = lambdaStr("int32_t index, auto&& it", implicitReturn = true)
                "ktox::flatMapIndexed($receiver, $lambda)"
            }

            "filterIndexed" -> {
                val lambda = lambdaStr("int32_t index, auto&& it", implicitReturn = true)
                "ktox::filterIndexed($receiver, $lambda)"
            }

            "indexOfFirst" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::indexOfFirst($receiver, $lambda)"
            }

            "indexOfLast" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::indexOfLast($receiver, $lambda)"
            }

            // `toDoubleOrNull()`, `commonPrefixWith(other)`: string helpers the runtime has; they rendered as members
            // std::string does not have.
            "toDoubleOrNull" -> {
                "ktox::toDoubleOrNull($receiver)"
            }

            "commonPrefixWith" -> {
                "ktox::commonPrefixWith($receiver, $args)"
            }

            // `distinctBy`, `zipWithNext`, `unzip`: list helpers the runtime has; they rendered as members ktox::List
            // does not have.
            "distinctBy" -> {
                "ktox::distinctBy($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})"
            }

            "zipWithNext" -> {
                if (functionArgument != null) "ktox::zipWithNext($receiver, ${lambdaStr(implicitReturn = true)})" else "ktox::zipWithNext($receiver)"
            }

            "unzip" -> {
                "ktox::unzip($receiver)"
            }

            "getOrNull" -> {
                "ktox::getOrNull($receiver, $args)"
            }

            "average" -> {
                "ktox::average($receiver)"
            }

            "toCharArray" -> {
                "ktox::toCharArray($receiver)"
            }

            "subList" -> {
                "ktox::subList($receiver, $args)"
            }

            "groupBy" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::groupBy($receiver, $lambda)"
            }

            "associateBy" -> {
                // `associateBy({ it.id }, { it.name })`: two LAMBDA arguments, key and value; the trailing-lambda
                // rendering took the second for the key.
                val lambdas = call.valueArguments.mapNotNull { it.getArgumentExpression() as? KtLambdaExpression }
                if (lambdas.size == 2) {
                    "ktox::associateBy($receiver, ${asExpression(lambdas[0], context)}, ${asExpression(lambdas[1], context)})"
                } else {
                    "ktox::associateBy($receiver, ${lambdaStr("auto&& it", implicitReturn = true)})"
                }
            }

            "minByOrNull" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::minByOrNull($receiver, $lambda)"
            }

            "maxByOrNull" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::maxByOrNull($receiver, $lambda)"
            }

            // The selected VALUE's extreme (`children.maxOfOrNull { it.depth() }`), through the runtime: no container has
            // such a member.
            "maxOf", "minOf", "maxOfOrNull", "minOfOrNull" -> {
                if (functionArgument == null) {
                    "$receiver.$funcName($args)"
                } else {
                    val lambda = lambdaStr("auto&& it", implicitReturn = true)
                    "ktox::${funcName}Selector($receiver, $lambda)"
                }
            }

            // ---- Map operations ----
            "containsKey" -> {
                "$receiver.count($args) > 0"
            }

            "containsValue" -> {
                "ktox::containsValue($receiver, $args)"
            }

            "getOrDefault" -> {
                "ktox::getOrDefault($receiver, $args)"
            }

            "getOrElse" -> {
                val lambda = lambdaStr(implicitReturn = true)
                "ktox::getOrElse($receiver, $args, $lambda)"
            }

            // Core stamps these three (MAP_FUNCTIONS, on a STDLIB_DISPATCH_TYPE receiver), but this emitter had no
            // arm for any of them, so each went out as a verbatim member call on a ktox::LinkedMap that has no such
            // member. getValue is the loud one: Kotlin throws where `get` answers null.
            "getOrPut" -> {
                val lambda = lambdaStr(implicitReturn = true)
                "ktox::getOrPut($receiver, $args, $lambda)"
            }

            "putIfAbsent" -> {
                "ktox::putIfAbsent($receiver, $args)"
            }

            "getValue" -> {
                "ktox::getValue($receiver, $args)"
            }

            // Kotlin's set algebra, in its DOT spelling (the infix one is CppBinaryExpressionTranspiler's). All three
            // answer a deduped SET, so none of them is a concat. `union` is a C++ keyword, hence the helper names.
            "union" -> {
                "ktox::setUnion($receiver, $args)"
            }

            "intersect" -> {
                "ktox::setIntersect($receiver, $args)"
            }

            "subtract" -> {
                "ktox::setSubtract($receiver, $args)"
            }

            "containsAll" -> {
                "ktox::containsAll($receiver, $args)"
            }

            "mapValues" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::mapValues($receiver, $lambda)"
            }

            "mapKeys" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::mapKeys($receiver, $lambda)"
            }

            "filterKeys" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::filterKeys($receiver, $lambda)"
            }

            "filterValues" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::filterValues($receiver, $lambda)"
            }

            // Kotlin's put answers the value the key held before, or null; the assignment it was written as answered the
            // value it put.
            "put" -> "$receiver.put($args)"

            "putAll" -> {
                // A member that reads the argument once and REPLACES the value of a key the map already holds, as
                // Kotlin's putAll does; `insert(b, e)` spelled a temporary argument twice and kept existing values.
                "$receiver.putAll($args)"
            }

            // ---- String methods ----
            "uppercase", "toUpperCase" -> {
                "ktox::to_upper($receiver)"
            }

            "lowercase", "toLowerCase" -> {
                "ktox::to_lower($receiver)"
            }

            // The chars are Kotlin's `trim(vararg chars)`; dropping them emitted a WHITESPACE trim, so
            // `"xxaxx".trim('x')` answered the receiver unchanged.
            "trim", "trimStart", "trimEnd" -> {
                val helper = when (funcName) {
                    "trimStart" -> "ltrim"
                    "trimEnd" -> "rtrim"
                    else -> "trim"
                }
                val charArguments = call.stdlibVarargArguments("chars")
                val chars = charArguments.map { asExpression(it, context) }
                when {
                    chars.isEmpty() && call.valueArguments.isNotEmpty() ->
                        throw KtoxUnsupportedException(
                            "ktox: `$funcName` with a PREDICATE has no C++ rendering — " +
                                "wrap it in a lambda over a loop instead (${call.containingKtFile.name}).",
                        )
                    chars.isEmpty() -> "ktox::$helper($receiver)"
                    // A `*spread` among the chars cannot be braced into a string: the runtime builds their List, which
                    // the helper's overload takes. `std::string{ktox::List<char>{..}}` named no constructor.
                    charArguments.any { isSpreadArgument(it) } -> "ktox::$helper($receiver, ${spreadArgsCall(charArguments, "char", context)})"
                    // One std::string of every char to strip, which is what the helper's overload takes.
                    else -> "ktox::$helper($receiver, std::string{${chars.joinToString(", ")}})"
                }
            }

            // Kotlin's: the first and last lines dropped when blank, then the common indent (trimIndent) or each line's
            // whitespace-and-margin (trimMargin) removed. A plain trim kept every margin character.
            "trimIndent" -> {
                "ktox::trimIndent($receiver)"
            }

            "trimMargin" -> {
                if (args.isNotEmpty()) "ktox::trimMargin($receiver, $args)" else "ktox::trimMargin($receiver)"
            }

            "startsWith" -> {
                "ktox::starts_with($receiver, $args)"
            }

            "endsWith" -> {
                "ktox::ends_with($receiver, $args)"
            }

            "replace" -> {
                // `replace(regex) { match -> }`: the transform of each match, through the runtime's Regex.
                if (functionArgument != null) {
                    "ktox::replace_all($receiver, $args, ${lambdaStr("auto&& it", implicitReturn = true)})"
                } else {
                    "ktox::replace_all($receiver, $args)"
                }
            }

            "split" -> {
                "ktox::split($receiver, $args)"
            }

            // A String's matches(regex), replaceFirst(regex, r) and toRegex(): std::string has none of them; the
            // runtime's Regex answers (core's REGEX_VALUE carries toRegex's options).
            "matches" -> {
                "ktox::matches($receiver, $args)"
            }

            "replaceFirst" -> {
                "ktox::replaceFirst($receiver, $args)"
            }

            "toRegex" -> {
                val flags = call.getUserData(KtoxLoweringPass.REGEX_VALUE).orEmpty()
                "ktox::Regex($receiver${if (flags.isEmpty()) "" else ", \"$flags\""})"
            }

            // A String's compareTo and equals(ignoreCase): std::string has neither by Kotlin's name.
            "compareTo" -> {
                "ktox::compareTo($receiver, $args)"
            }

            "hashCode" -> {
                "ktox::hashCode($receiver)"
            }

            "replaceFirstChar" -> {
                val lambda = lambdaStr("auto&& it", implicitReturn = true)
                "ktox::replaceFirstChar($receiver, $lambda)"
            }

            // Through the runtime: Kotlin's bounds are checked (StringIndexOutOfBoundsException), where std::string's
            // substr clamped the end and threw std::out_of_range for a start past it.
            // A String's subSequence is its substring: the member of CharSequence, which an extension cannot stand for.
            "substring", "subSequence" -> {
                "ktox::substring($receiver, $args)"
            }

            "isBlank" -> {
                "ktox::is_blank($receiver)"
            }

            "isNotBlank" -> {
                "!ktox::is_blank($receiver)"
            }

            // The runtime's, which takes a value that may be null and one that never is.
            "isNullOrBlank" -> {
                "ktox::isNullOrBlank($receiver)"
            }

            "isNullOrEmpty" -> {
                "ktox::isNullOrEmpty($receiver)"
            }

            "padStart" -> {
                "ktox::pad_start($receiver, $args)"
            }

            "padEnd" -> {
                "ktox::pad_end($receiver, $args)"
            }

            "removePrefix" -> {
                "ktox::remove_prefix($receiver, $args)"
            }

            "removeSuffix" -> {
                "ktox::remove_suffix($receiver, $args)"
            }

            "repeat" -> {
                "ktox::str_repeat($receiver, $args)"
            }

            // `"...".format(args)` (core spells `String.format(f, args)` this way too): Java's Formatter in the runtime.
            "format" -> {
                "ktox::format($receiver${if (args.isNotEmpty()) ", $args" else ""})"
            }

            // A NUMBER's conversion is a CAST, not a parse — core said which calls those are, since the same name
            // reads a string too and a string parse of a double does not even compile. C++ truncates toward zero on
            // a narrowing cast, which is what Kotlin's own conversions do.
            in KotlinMetadata.NUMERIC_CONVERSIONS.keys,
            -> {
                call.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NUMERIC_CONVERSION)?.let { answers ->
                    // A FLOATING number narrowed to an integer type SATURATES in Kotlin (1e10.toInt() is
                    // 2147483647, NaN is 0); a static_cast out of range is undefined behaviour.
                    val from = call.getUserData(com.isycat.ktox.core.KtoxLoweringPass.NUMERIC_CONVERSION_FROM)
                    val floating = from == "Double" || from == "Float"
                    return when {
                        floating && answers == "Int" -> "ktox::toInt32($receiver)"
                        floating && answers == "Long" -> "ktox::toInt64($receiver)"
                        floating && (answers == "Short" || answers == "Byte") ->
                            "static_cast<${CPP_NUMERIC_TYPES.getValue(answers)}>(ktox::toInt32($receiver))"
                        else -> "static_cast<${CPP_NUMERIC_TYPES.getValue(answers)}>($receiver)"
                    }
                }
                when (funcName) {
                    // Not std::stoi: it reads a numeric PREFIX, where Kotlin reads the whole string or throws. A radix
                    // argument travels: `"ff".toInt(16)` parsed "ff" as decimal without it.
                    "toInt" -> "ktox::toInt($receiver${if (args.isNotEmpty()) ", $args" else ""})"
                    // Not std::stol: it is 32-bit on Windows, and reads a prefix as std::stoi does.
                    "toLong" -> "ktox::toLong($receiver${if (args.isNotEmpty()) ", $args" else ""})"
                    // The runtime's, which parses a String and widens a number: a `T : Number` receiver is either.
                    "toDouble" -> "ktox::toDouble($receiver)"
                    "toFloat" -> "ktox::toFloat($receiver)"
                    // The runtime's too: a Number receiver converts as the kind of number it holds.
                    "toShort" -> "ktox::toShort($receiver)"
                    "toByte" -> "ktox::toByte($receiver)"
                    else -> "static_cast<${CPP_NUMERIC_TYPES.getValue(KotlinMetadata.NUMERIC_CONVERSIONS.getValue(funcName))}>($receiver)"
                }
            }

            // `toChar` is the code's character.
            "toChar" -> "static_cast<char>($receiver)"

            // The OrNull forms answer null where those throw, which is the whole of the difference.
            "toIntOrNull" -> {
                "ktox::toIntOrNull($receiver${if (args.isNotEmpty()) ", $args" else ""})"
            }

            "toLongOrNull" -> {
                "ktox::toLongOrNull($receiver${if (args.isNotEmpty()) ", $args" else ""})"
            }

            // `n.toString(radix)` is the number in that base; the radix was dropped before, silently.
            "toString" -> {
                if (args.isNotEmpty()) "ktox::toString($receiver, $args)" else "ktox::toString($receiver)"
            }

            // An array is a ktox::List: contentToString / contentDeepToString are its printed form.
            "contentToString", "contentDeepToString" -> {
                "ktox::toString($receiver)"
            }

            "reversed" -> {
                // A COMPARATOR's reversed (core's COMPARATOR_VALUE on the receiver) is the comparator's own member.
                if (receiverExpr?.getUserData(KtoxLoweringPass.COMPARATOR_VALUE) == true) "$receiver.reversed()" else "ktox::reversed($receiver)"
            }

            // ---- Arrays ----
            // Core registers the whole family, and no arm here claimed any of it, so each went out as a member call on
            // a ktox::List that declares none of them. An array IS a ktox::List, so these are list operations. Every
            // conversion answers a NEW list; asList is the exception, because Kotlin makes it a VIEW of the array, and
            // the same handle is exactly that.
            "copyOf" -> {
                if (args.isEmpty()) {
                    "ktox::toList($receiver)"
                } else {
                    // Kotlin decides the result's element type — an Array<String> copies into an Array<String?> — so
                    // the frontend's type names it. Without one there is nothing sound to name: refuse.
                    val resultType =
                        callResultType(call)?.let { fileTranspiler.mapType(it) }
                            ?: throw KtoxUnsupportedException(
                                "ktox-cpp: `copyOf($args)` has no result type to build " +
                                    "(${call.containingKtFile.name} line ${call.kotlinLine()}).",
                            )
                    "ktox::copyOf<$resultType>($receiver, $args)"
                }
            }

            "copyOfRange" -> {
                "ktox::copyOfRange($receiver, $args)"
            }

            "asList" -> {
                receiver
            }

            "toTypedArray", "toIntArray", "toLongArray", "toShortArray", "toFloatArray", "toDoubleArray",
            "toBooleanArray",
            -> {
                "ktox::toList($receiver)"
            }

            // A String has these two as well, and a String is no list.
            "toByteArray", "toCharArray" -> {
                if (receiverExpr?.resolvesToListType() == true) "ktox::toList($receiver)" else plainDotCall()
            }

            "sortedArray" -> {
                "ktox::sorted($receiver)"
            }

            "sortedArrayDescending", "sortedDescending" -> {
                "ktox::sortedDescending($receiver)"
            }

            else -> plainDotCall()
        }
    }

    /**
     * Maps Kotlin property accesses on a receiver to their C++ equivalent,
     * covering common stdlib properties.
     */
    fun transpileDotProperty(
        receiver: String,
        propName: String,
        sep: String = ".",
        receiverExpr: KtExpression? = null,
        stdlibEligible: Boolean = true,
        plainMember: Boolean = false,
    ): String {
        // NOTE: @NativeName accessors/renames, enum constants, value-class identity and custom getter
        // bodies never reach this fallback — CORE resolves them (transpileResolvedMemberRead) and pushes
        // the result through the emit hooks. Only C++-specific stdlib lowerings + the plain default remain,
        // gated on core's STDLIB_ELIGIBLE classification (a user member sharing a stdlib-ish name must
        // stay a plain member access).
        if (!stdlibEligible) return "$receiver$sep$propName"
        // A string LITERAL has no members in C++ (`"z".size()` is a char array's): read it as the std::string it is.
        if (sep == "." && receiver.length >= 2 && receiver.startsWith("\"") && receiver.endsWith("\"")) {
            return transpileDotProperty("std::string($receiver)", propName, sep, receiverExpr, stdlibEligible, plainMember)
        }
        return when (propName) {
            // Kotlin's `length` and `size` are an Int, and C++'s size() is UNSIGNED: subtracting two of them wrapped
            // instead of going negative, so `{ a, b -> b.length - a.length }` sorted by a huge positive number and
            // `s.length - 1` on an empty string was 4294967295. The cast is what `indices` and `lastIndex` below
            // already do.
            "length", "size" -> {
                "static_cast<int32_t>($receiver$sep" + "size())"
            }

            // both use .size() or ->size()
            "indices" -> {
                "ktox::range(0, static_cast<int32_t>($receiver$sep" + "size()) - 1)"
            }

            "lastIndex" -> {
                "static_cast<int32_t>($receiver$sep" + "size()) - 1"
            }

            // A range's `first` / `last` / `step` (`indices.last`, core's RANGE_BOUND_READ): the runtime's Range answers
            // them as members - `step` as the SIGNED one Kotlin reports (its `step` field is the unsigned stride, which
            // the bare read answered for a `downTo`); a Pair's `first` is its field.
            "first", "last", "step", "start", "endInclusive" -> {
                val qualified = receiverExpr?.parent as? org.jetbrains.kotlin.psi.KtDotQualifiedExpression
                when {
                    qualified?.getUserData(KtoxLoweringPass.RANGE_BOUND_READ) != true -> "$receiver$sep$propName"
                    propName == "step" -> "$receiver${sep}stepValue()"
                    // A ClosedRange's `start` and `endInclusive` are the progression's first and last.
                    propName == "start" -> "$receiver${sep}first()"
                    propName == "endInclusive" -> "$receiver${sep}last()"
                    else -> "$receiver$sep$propName()"
                }
            }

            "isEmpty" -> {
                "$receiver$sep" + "empty()"
            }

            "isNotEmpty" -> {
                "!$receiver$sep" + "empty()"
            }

            "reversed" -> {
                // A COMPARATOR's reversed (core's COMPARATOR_VALUE on the receiver) is the comparator's own member.
                if (receiverExpr?.getUserData(KtoxLoweringPass.COMPARATOR_VALUE) == true) "$receiver.reversed()" else "ktox::reversed($receiver)"
            }

            "keys" -> {
                "ktox::keys($receiver)"
            }

            "values" -> {
                "ktox::values($receiver)"
            }

            "entries" -> {
                "$receiver"
            }

            // Kotlin's exception.message is a String?: ktox::Throwable::message() answers the optional (what() is a
            // const char*, which `e.message ?: "-"` could not take).
            "message" -> {
                "$receiver$sep" + "message()"
            }

            // Kotlin's exception.cause is a Throwable?: ktox::Throwable::cause() answers the optional.
            "cause" -> {
                "$receiver$sep" + "cause()"
            }

            else -> {
                // @NativeName renames never reach this fallback — CORE resolves them and pushes through
                // transpileQualifiedFieldRead. Only cpp's own computed-property routing remains - by name, so a member
                // the receiver's own class declares plainly (core's PLAIN_MEMBER_ACCESS) is exempt from it.
                // An EXTENSION property on a receiver the standard library owns (`val String.initials`) is the free
                // getter this target declares for it, `<Receiver>_<name>(receiver)` (CppPropertyTranspiler), the way
                // lua's `string_<name>` is lua's. It rendered as a member std::string does not have.
                val extension =
                    fileTranspiler
                        .visibleTopLevelExtensions()
                        .filterIsInstance<KtProperty>()
                        .filter { it.name == propName && it.declaredExtensionReceiverPrefix() == null }
                        .singleOrNull()
                if (extension != null) {
                    "${fileTranspiler.stdlibExtensionPrefix(extension)}_${extension.declaredNativeName() ?: propName}($receiver)"
                } else if (!plainMember && propName in fileTranspiler.computedPropertyNames) {
                    "$receiver${sep}get${propName.replaceFirstChar { it.uppercaseChar() }}()"
                } else {
                    "$receiver${sep}$propName"
                }
            }
        }
    }

    /**
     * The arguments but the lambdas, for a call that renders its lambda itself (`repeat`, `runCatching`,
     * `generateSequence`). Every other call takes [buildArgList], which keeps them: a call to the program's own
     * extension or companion function went out without its lambda, and C++ found too few arguments.
     */
    private fun buildCallArgList(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String =
        call.valueArguments
            .filter { it.getArgumentExpression() !is KtLambdaExpression }
            .joinToString(", ") {
                it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
            }

    override fun transpileSafeDotFallback(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(e.receiverExpression, context)
        val selector = e.selectorExpression
        // The safe helpers unwrap the optional: for a nullable REFERENCE the unwrapped `__it`
        // is the shared_ptr itself, so its member access takes the arrow.
        val innerSep = if (exprIsPointerish(e.receiverExpression)) "->" else "."
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // CORE already decided this one, as for the plain dot: a free function taking the receiver as its
                // argument (an enum member lowered to one, an extension-property read). A method call on the unwrapped
                // value names a member it does not have.
                if (e.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true) {
                    val freeArgs = buildArgList(selector, context)
                    val typeArgs = buildTypeArgString(selector).let { if (it.isEmpty()) "" else "<$it>" }
                    val call = if (freeArgs.isEmpty()) "$funcName$typeArgs(__it)" else "$funcName$typeArgs(__it, $freeArgs)"
                    return "ktox::safe_call($receiver, [&](auto&& __it) { return $call; })"
                }
                // Delegate to transpileDotCall so that stdlib mappings (e.g. uppercase →
                // ktox::to_upper, let → ktox::let) are applied to the `__it` temp variable.
                val innerResult = transpileDotCall("__it", funcName, selector, context, sep = innerSep)
                "ktox::safe_call($receiver, [&](auto&& __it) { return $innerResult; })"
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                // An enum's identity (core's ENUM_IDENTITY_READ) or constructor property (ENUM_PROPERTY_READ) on a
                // nullable enum (`color?.name`): the sidecar beside the enum, over the unwrapped value - an enumerator
                // has no members.
                e.getUserData(KtoxLoweringPass.ENUM_IDENTITY_READ)?.let { enumName ->
                    return "ktox::safe_get($receiver, [&](auto&& __it) { return ${enumIdentityRead(e, enumName, propName, "__it")}; })"
                }
                e.getUserData(KtoxLoweringPass.ENUM_PROPERTY_READ)?.let { enumName ->
                    return "ktox::safe_get($receiver, [&](auto&& __it) { return ${enumName}_$propName(__it); })"
                }
                // A map entry's key / value (core's MAP_ENTRY_MEMBER) on a pair: first and second.
                e.getUserData(KtoxLoweringPass.MAP_ENTRY_MEMBER)?.let { member ->
                    return "ktox::safe_get($receiver, [&](auto&& __it) { return __it$innerSep${if (member == "key") "first" else "second"}; })"
                }
                val innerResult =
                    transpileDotProperty("__it", propName, innerSep, stdlibEligible = e.isStdlibEligibleMember())
                "ktox::safe_get($receiver, [&](auto&& __it) { return $innerResult; })"
            }

            else -> {
                "ktox::safe_get($receiver, [&](auto&& __it) { return __it$innerSep${selector?.text ?: ""}; })"
            }
        }
    }

    /**
     * Renders a qualified property getter call for C++.
     * Called by core when @NativeName resolves to a function-call getter.
     * For safe-qualified expressions emits via ktox::safe_get lambda.
     */
    override fun transpileQualifiedPropertyRead(
        qualified: KtQualifiedExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String {
        val receiverExpr = qualified.receiverExpression
        val isSuper = receiverExpr is KtSuperExpression
        val receiver = asExpression(receiverExpr, context)
        // An extension property's getter is a FREE function taking the receiver as its ARGUMENT
        // (#86 for a native receiver, #247 for the program's own classes): the type declares no
        // such member, so the member form does not compile.
        if (access.isFreeFunction) {
            return if (qualified is KtSafeQualifiedExpression) {
                "ktox::safe_get($receiver, [&](auto&& __it) { return ${access.name}(__it); })"
            } else {
                "${access.name}(${receiverAsArgument(receiverExpr, receiver)})"
            }
        }
        val sep =
            when {
                isSuper -> "::"
                else -> memberSep(receiverExpr, receiver)
            }
        return if (qualified is KtSafeQualifiedExpression) {
            val innerSep = if (exprIsPointerish(receiverExpr)) "->" else "."
            "ktox::safe_get($receiver, [&](auto&& __it) { return __it${innerSep}${access.name}(); })"
        } else {
            "$receiver${sep}${access.name}()"
        }
    }

    override fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = e.calleeExpression?.text ?: return ""
        // A bare call of an ENUM's companion member from inside the companion (core's ENUM_COMPANION_MEMBER): the free
        // function beside the enum.
        (e.calleeExpression as? KtNameReferenceExpression)
            ?.getUserData(KtoxLoweringPass.ENUM_COMPANION_MEMBER)
            ?.let { enumName -> return "${enumName}_$callee(${buildArgList(e, context)})" }
        // A bare call core bound to a named OBJECT's member from outside it (core's DOTTED_NATIVE_CALLEE, `Owner.member`):
        // its one instance's member. Rendered bare, `at(12, 0)` inside `fun Clock.noon()` named nothing. Any other owner
        // (a companion's static, an enum's free function, a reified type parameter's `T.values`) keeps the rendering below.
        if ((e.parent as? KtQualifiedExpression)?.selectorExpression !== e) {
            e.getUserData(KtoxLoweringPass.DOTTED_NATIVE_CALLEE)?.let { dotted ->
                val owner = dotted.substringBeforeLast('.')
                val member = dotted.substringAfterLast('.')
                if ('.' in dotted && owner in fileTranspiler.objectSingletonNames) {
                    val sep = if (owner in fileTranspiler.pointerObjectNames) "->" else "."
                    return "$owner::instance()$sep$member(${buildArgList(e, context)})"
                }
            }
        }
        // Kotlin's Regex(pattern[, option]) (core's REGEX_VALUE): the runtime's ktox::Regex over std::regex.
        e.getUserData(KtoxLoweringPass.REGEX_VALUE)?.let { flags ->
            val pattern = e.valueArguments.firstOrNull()?.getArgumentExpression()?.let { asExpression(it, context) } ?: "\"\""
            return "ktox::Regex($pattern${if (flags.isEmpty()) "" else ", \"$flags\""})"
        }
        // A callee that is not a NAME - a parenthesized lambda called where it is written (core parenthesizes the bare
        // form), a call answering a function, `make()(x)` - is an expression rendered, then called. Its Kotlin TEXT
        // was written before (`{ x: Int -> x + 1 }(3)`), which did not compile.
        e.calleeExpression
            ?.takeIf { it !is KtNameReferenceExpression && it !is org.jetbrains.kotlin.psi.KtConstructorCalleeExpression }
            ?.let { calleeExpr ->
                val rendered = asExpression(calleeExpr, context)
                val args = buildArgList(e, context)
                return if (exprIsPointer(calleeExpr)) "(*$rendered)($args)" else "$rendered($args)"
            }
        // Kotlin's `round` is half to EVEN (2.5 is 2.0); C's `round` is half away from zero. std::nearbyint rounds in
        // the current mode, which is to nearest even. Core's stamp says the call is kotlin.math's (MATH_FUNCTION).
        if (e.getUserData(KtoxLoweringPass.MATH_FUNCTION) == "round" && e.valueArguments.size == 1) {
            e.valueArguments.single().getArgumentExpression()?.let { return "std::nearbyint(${asExpression(it, context)})" }
        }
        // kotlin.math's max / min (core's MATH_FUNCTION): the standard library's, which no header declares bare.
        // `enumValues<T>()` / `enumEntries<T>()` / `enumValueOf<T>(name)` over a reified `T` (core's REIFIED_ENUM_STATIC):
        // a template parameter is a type here, whose enum answers through the runtime.
        e.getUserData(KtoxLoweringPass.REIFIED_ENUM_STATIC)?.let { parameter ->
            val function = if (e.getUserData(KtoxLoweringPass.SOURCE_CALLEE_NAME) == "enumValueOf") "enumValueOf" else "enumValues"
            return "ktox::$function<$parameter>(${buildArgList(e, context)})"
        }
        e.getUserData(KtoxLoweringPass.MATH_FUNCTION)?.takeIf { it == "max" || it == "min" }?.let { name ->
            return "std::$name(${buildArgList(e, context)})"
        }
        // And the kotlin.math functions C spells differently or not at all: `truncate` is std::trunc, `sign` and
        // `log(x, base)` the runtime's, `abs` the overloaded std::abs (C's `abs` takes an int), `ln` std::log.
        e.getUserData(KtoxLoweringPass.MATH_FUNCTION)?.let { name -> CPP_MATH_FUNCTIONS[name] }?.let { function ->
            return "$function(${buildArgList(e, context)})"
        }
        // Built when first read: a default that reads another parameter is materialized only by the scoped rendering
        // ([callWithDefaults]), never by a list a branch below does not use.
        val args by lazy { buildArgList(e, context) }

        // An IMPLICIT `operator fun invoke`, classified by CORE: `d(3)` where `d` is an OBJECT, not a
        // function. The operator emits as a member `operator()` (CppFunctionTranspiler), but a
        // reference-model class IS a std::shared_ptr, and a shared_ptr has no call operator of its own —
        // `d(3)` did not compile. The call goes through the reference; a value-model class calls its own
        // `operator()` directly. lua rides the emitted `__call` metamethod and js renders `.invoke(...)`.
        // Before the stdlib branches below: a local's call is the local's, whatever stdlib name it shares.
        if (e.getUserData(KtoxLoweringPass.OPERATOR_INVOKE_CALL) == true) {
            // The class the invoke is a member of decides the reference model where the callee's own spelling
            // (`const auto v = ...`) names no type: `v()` on a reference did not compile.
            val invokedClass = e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.receiverFqn?.substringBefore('<')?.substringAfterLast('.')
            val reference = exprIsPointer(e.calleeExpression) || (invokedClass != null && fileTranspiler.isReferenceType(invokedClass))
            return if (reference) "(*$callee)($args)" else "$callee($args)"
        }

        // Standalone `run { ... }` → `ktox::run([&]() { return ...; })`
        if (e.isScopeFunctionCall("run")) {
            val lambdaArg = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambdaArg != null) {
                val innerWriter = writer.createInnerWriter()
                val innerExpr =
                    CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
                val innerCtx = context.makeInner(innerWriter, innerExpr)
                val stmts = lambdaArg.bodyExpression?.statements ?: emptyList()
                stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
                val arrow = labelledReturnType(lambdaArg.bodyExpression)?.let { " -> $it" } ?: ""
                return "ktox::run([&]()$arrow {\n$innerWriter})"
            }
        }

        // `with(obj) { ... }` → `ktox::with(obj, [&](auto& self) { return ...; })`
        if (e.isScopeFunctionCall("with")) {
            val objArg =
                e.valueArguments
                    .firstOrNull {
                        it.getArgumentExpression() !is KtLambdaExpression
                    }?.getArgumentExpression()
            // A string LITERAL receiver is a std::string, as a qualified receiver's is: `with("xyz") { length }` bound
            // the lambda's `self` to a `const char[4]`, which has no size().
            val objExpr = objArg?.let { asExpression(it, context) }?.let { if (isStringLiteral(objArg)) "std::string($it)" else it } ?: ""
            val lambdaArg = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambdaArg != null) {
                val innerWriter = writer.createInnerWriter()
                val innerExpr =
                    CppExpressionTranspiler(
                        innerWriter,
                        ownerClass,
                        fileTranspiler,
                        "self",
                        receiverAliasIsPointer = exprIsPointer(objArg),
                    )
                val innerCtx = context.makeInner(innerWriter, innerExpr)
                val stmts = lambdaArg.bodyExpression?.statements ?: emptyList()
                stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
                return "ktox::with($objExpr, [&](auto& self) {\n$innerWriter})"
            }
        }

        // `repeat(n) { ... }` → `ktox::repeat(n, [&](int32_t __i) { ... })`; `runCatching { ... }` rides the same gate →
        // `ktox::runCatching([&]() { return ...; })`, the runtime's Result over the block.
        if ((callee == "repeat" || callee == "runCatching" || callee == "generateSequence") && e.isStdlibEligibleCall()) {
            val regularArgs = buildCallArgList(e, context)
            val lambdaArg = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
            // `generateSequence(seed) { next }`: the runtime's lazy generator (ktox::generateSequence).
            if (lambdaArg != null && callee == "generateSequence") {
                // The seed - a value, a function, or none - and the next function, as written: a seed function in the
                // parentheses is an argument like the value one, which the call's argument list leaves out with the
                // lambdas. Without a seed the function alone, which the runtime walks once.
                val arguments = e.valueArguments.mapNotNull { it.getArgumentExpression() }
                return "ktox::generateSequence(${arguments.joinToString(", ") { asExpression(it, context) }})"
            }
            if (lambdaArg != null && callee == "runCatching") {
                val innerWriter = writer.createInnerWriter()
                val innerExpr =
                    CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
                val innerCtx = context.makeInner(innerWriter, innerExpr)
                val stmts = lambdaArg.bodyExpression?.statements ?: emptyList()
                stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
                return "ktox::runCatching([&]() {\n$innerWriter})"
            }
            if (lambdaArg != null) {
                val innerWriter = writer.createInnerWriter()
                val innerExpr =
                    CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
                val innerCtx = context.makeInner(innerWriter, innerExpr)
                lambdaArg.bodyExpression?.let { innerExpr.transpileBlock(it, innerCtx) }
                // The index is the lambda's parameter: its declared name, or `it`. It was `__i`, which the body never
                // spells, so `repeat(3) { sb.append(it) }` read an undeclared name.
                val index = lambdaArg.valueParameters.firstOrNull()?.name ?: "it"
                val lambdaStr = "[&](int32_t $index) {\n$innerWriter}"
                return "ktox::repeat($regularArgs, $lambdaStr)"
            }
        }

        // The precondition family. Core classifies these so an emitter can lower them (KtoxLoweringPass), and js
        // does; this backend had no branch, so `check(x)` emitted a bare call to a C++ function that does not
        // exist — valid Kotlin it could not build, whether the precondition held or not.
        if (callee in KotlinMetadata.PRECONDITION_FUNCTIONS && e.isStdlibEligibleCall()) {
            return preconditionCall(e, callee!!, context)
        }

        // `error(msg)` THROWS in Kotlin, as an IllegalStateException — the same classification and the same missing
        // branch the preconditions had, so it went out as a call to an undeclared `error`.
        //
        // STATEMENT position only. `error` answers `Nothing`, so Kotlin also allows it where a VALUE is wanted
        // (`x ?: error("m")`), and there a C++ lambda whose body only throws deduces `void` and types nowhere. That
        // shape is the jump-elvis lowering's, which this backend already implements for `?: throw` and which core
        // decides by [isJumpExpression] — the place to answer it, not here.
        if (callee == "error" && e.isStdlibEligibleCall()) {
            val message =
                e.valueArguments
                    .firstOrNull()
                    ?.getArgumentExpression()
                    ?.let { asExpression(it, context) } ?: "\"Failed requirement.\""
            return "throw ktox::IllegalStateException($message)"
        }

        // Scalar minOf/maxOf(a, b, ...) -> std::min/std::max (3+ args take the initializer-list
        // form). Auto-imported (no import to key off), so mapped for the top-level no-lambda form;
        // the collection form (`receiver.minOf { ... }`) is a dot-qualified call handled elsewhere.
        // maxOf / minOf over Comparables that are not numbers (core's COMPARABLE_MINMAX): by compareValues.
        e.getUserData(KtoxLoweringPass.COMPARABLE_MINMAX)?.let { return "ktox::$it($args)" }
        if (callee in KotlinMetadata.SCALAR_MINMAX_FUNCTIONS &&
            e.isStdlibEligibleCall() &&
            e.lambdaArguments.isEmpty()
        ) {
            val op = KotlinMetadata.SCALAR_MINMAX_FUNCTIONS.getValue(callee!!)
            return if (e.valueArguments.size > 2) "std::$op({$args})" else "std::$op($args)"
        }

        sizedFactoryCall(e, callee, context)?.let { return it }

        // A Set factory builds a Set: one of each element, in insertion order (ktox::LinkedSet). Every one of them is
        // in LIST_CONSTRUCTORS as well, so it is taken first; built as a std::vector, `setOf(1, 1, 2).size` answered 3.
        // Asked ONCE for the factory families below: whether core classified this call as the stdlib's.
        val stdlibFactory = e.isStdlibEligibleCall()
        // A not-null factory DROPS its null arguments: `listOfNotNull(1, null, 3)` holds two. The runtime takes the
        // arguments as they are (a value, an optional, a null, a pointer) and deduces the element type from them,
        // or takes the type the call names. It rendered as a bare `listOfNotNull(...)` nothing declared.
        if (callee in KotlinMetadata.NOT_NULL_LIST_CONSTRUCTORS && stdlibFactory) {
            val typeArgs = buildTypeArgString(e)
            return if (typeArgs.isNotEmpty()) "ktox::listOfNotNull<$typeArgs>($args)" else "ktox::listOfNotNull($args)"
        }
        if (callee in KotlinMetadata.NOT_NULL_SET_CONSTRUCTORS && stdlibFactory) {
            val typeArgs = buildTypeArgString(e)
            return if (typeArgs.isNotEmpty()) "ktox::setOfNotNull<$typeArgs>($args)" else "ktox::setOfNotNull($args)"
        }
        // A comparator factory is the runtime's: `compareBy({ it.a }, { it.b })` rendered NOTHING inside a
        // sortedWith and an unqualified name everywhere else. Kotlin's explicit type argument (`compareBy<String> { }`)
        // goes with it where the runtime's function takes it first: the comparator is then a Comparator<T>, whose
        // compare takes T's (a text literal handed to the generic functor reached the selector as a char array).
        if (callee in KotlinMetadata.COMPARATOR_FACTORIES && stdlibFactory) {
            val explicit = e.typeArguments.takeIf { it.isNotEmpty() && callee in TYPED_COMPARATOR_FACTORIES }
            val typeArgs = explicit?.joinToString(", ") { ta -> ta.typeReference?.text?.let { fileTranspiler.mapType(it) } ?: "auto" }
            return if (typeArgs != null) "ktox::$callee<$typeArgs>($args)" else "ktox::$callee($args)"
        }
        if (callee in KotlinMetadata.SET_CONSTRUCTORS && stdlibFactory) {
            if (callee in KotlinMetadata.SORTED_SET_CONSTRUCTORS) return sortedFactory(map = false, e, context)
            val setTypeArgs = buildTypeArgString(e)
            if (setTypeArgs.isNotEmpty()) return "ktox::LinkedSet<$setTypeArgs>{$args}"
            val elements =
                e.valueArguments
                    .filter { it.getArgumentExpression() !is KtLambdaExpression }
                    .mapNotNull { it.getArgumentExpression() }
            return when {
                // No element and no type argument: the declared type this initializes names the element type.
                elements.isEmpty() -> "{}"
                else -> "${literalCppType(e) ?: literalCppTypeByShape("ktox::LinkedSet", elements)}{$args}"
            }
        }
        // Kotlin's sequenceOf: the runtime's sequence over the values.
        if (callee == "sequenceOf" && stdlibFactory && e.valueArguments.isNotEmpty()) return "ktox::sequenceOf(${buildArgList(e, context)})"
        if (KotlinMetadata.LIST_CONSTRUCTORS.contains(callee) && stdlibFactory) {
            val typeArgs = buildTypeArgString(e)
            // `listOf(0, *arr, 10)`: a spread's elements cannot be braced; the runtime builds the list, typed by the
            // call's type argument or by what analysis names for the literal.
            val spreadable = e.valueArguments.filter { it !is org.jetbrains.kotlin.psi.KtLambdaArgument }.mapNotNull { it.getArgumentExpression() }
            if (spreadable.any { isSpreadArgument(it) }) {
                val element =
                    typeArgs.takeIf { it.isNotEmpty() }
                        ?: literalCppType(e)?.takeIf { it.startsWith("ktox::List<") }?.removePrefix("ktox::List<")?.removeSuffix(">")
                return spreadArgsCall(spreadable, element, context)
            }
            // The ELEMENTS: everything but a TRAILING lambda, which is a factory's builder block rather than an
            // element. A lambda written inside the parentheses is an element like any other value — filtering by
            // "is a lambda expression" instead made `listOf({ … }, { … })` an EMPTY list, silently.
            val nonLambdaArgExprs =
                e.valueArguments
                    .filter { it !is org.jetbrains.kotlin.psi.KtLambdaArgument }
                    .mapNotNull { it.getArgumentExpression() }
            if (typeArgs.isNotEmpty()) return "ktox::List<$typeArgs>{${boxedIfAny("ktox::List<$typeArgs>", nonLambdaArgExprs, args, context)}}"
            // No element and no type argument: the declared type this initializes names the element type, and an
            // empty `ktox::List{}` deduces none. The Set and Map factories answer `{}` the same way. A primitive array
            // factory is the exception, since it names its own type: `val xs = intArrayOf()` has no declared type to
            // lean on, and `const auto xs = {}` does not build.
            if (nonLambdaArgExprs.isEmpty()) {
                return KtoxAnalysis
                    .expressionTypeText(e)
                    ?.takeIf { it in KotlinMetadata.PRIMITIVE_ARRAY_ELEMENT_TYPES }
                    ?.let { "${fileTranspiler.mapType(it)}{}" } ?: "{}"
            }
            val listType = literalCppType(e) ?: literalCppTypeByShape("ktox::List", nonLambdaArgExprs)
            return "$listType{${boxedIfAny(listType, nonLambdaArgExprs, args, context)}}"
        }
        if (KotlinMetadata.MAP_CONSTRUCTORS.contains(callee) && stdlibFactory) {
            if (callee in KotlinMetadata.SORTED_MAP_CONSTRUCTORS) return sortedFactory(map = true, e, context)
            val typeArgs = buildTypeArgString(e)
            // `mapOf("z" to 0, *pairs)`: a spread's entries cannot be braced either; the runtime builds the entries in
            // order and the map of them, typed by the call's type arguments or by what analysis names for the literal.
            val entries = e.valueArguments.filter { it !is org.jetbrains.kotlin.psi.KtLambdaArgument }.mapNotNull { it.getArgumentExpression() }
            if (entries.any { isSpreadArgument(it) }) {
                val keyAndValue =
                    typeArgs.takeIf { it.isNotEmpty() }
                        ?: literalCppType(e)?.takeIf { it.startsWith("ktox::LinkedMap<") }?.removePrefix("ktox::LinkedMap<")?.removeSuffix(">")
                return "ktox::toMap(${spreadArgsCall(entries, keyAndValue?.let { "std::pair<$it>" }, context)})"
            }
            if (typeArgs.isNotEmpty()) return "ktox::LinkedMap<$typeArgs>{$args}"
            // No entry and no type argument: the declared type this initializes names the key and the value type,
            // and an empty `ktox::LinkedMap{}` deduces neither.
            if (args.isEmpty()) return "{}"
            return "${literalCppType(e) ?: "ktox::LinkedMap"}{$args}"
        }

        val typeArgsStr = buildTypeArgString(e)
        val typeArgsPart = if (typeArgsStr.isNotEmpty()) "<$typeArgsStr>" else ""
        // The FINAL callee name (its @NativeName when one applies, overload-aware), already resolved by
        // CORE and passed in — never resolved here. Null strictly means the callee is not a simple name
        // (then its raw text is the callee).
        // A standard-library top-level function no rendering above claimed is reached in its scope: kotlin.math's in
        // <cmath>'s std, every other package's in the runtime's namespace. A file with no package has no
        // `using namespace ktox`, and its bare `println(item)` named nothing.
        val runtimeScope =
            when (e.standardLibraryTopLevelPackage()) {
                null -> ""
                "kotlin.math" -> "std::"
                else -> "ktox::"
            }
        // A nullable FUNCTION VALUE the frontend narrowed to non-null (core's SMART_CAST_DROPS_NULL on the callee) is the
        // function inside its optional: `if (f != null) f(x)` called the optional, which has no call operator.
        val target =
            if ((e.calleeExpression as? KtNameReferenceExpression)?.getUserData(KtoxLoweringPass.SMART_CAST_DROPS_NULL) == true) {
                "ktox::unwrap($callee)"
            } else {
                callee
            }
        return callWithDefaults(e, context, { args }) { "$runtimeScope$target$typeArgsPart($it)" }
    }

    /**
     * Renders a call through [render] (the callee around its argument list), with its omitted defaulted slots
     * MATERIALIZED. [args] is the list [buildArgList] built; it serves as it is unless an omitted slot's default
     * reads another parameter (`y: Int = x + 1`), which can stand neither in the C++ signature nor at a call site,
     * where the parameter is out of scope. Such a call becomes a lambda whose parameters ARE the provided
     * arguments, computing each omitted default in order where the names are in scope, and calling.
     * `top(5, label = "L")` against `top(x, y = x + 1, label = "t")` used to be refused outright.
     */
    private fun callWithDefaults(
        e: KtCallExpression,
        context: TranspilerContext,
        args: () -> String,
        materializeAllDefaults: Boolean = false,
        render: (String) -> String,
    ): String {
        val psiParams = KtSymbolResolver.resolvePsiParameters(e, fileTranspiler) ?: return render(args())
        if (e.lambdaArguments.isNotEmpty() || psiParams.any { it.isVarArg }) return render(args())
        val reordered = KtArgumentReorderer.reorderArgumentsWithPlaceholders(e, fileTranspiler).toMutableList()
        if (reordered.size > psiParams.size) return render(args())
        while (reordered.size < psiParams.size) reordered.add(null)
        val lastProvided = reordered.indexOfLast { it != null }
        val firstSignatureDefault = fileTranspiler.firstSignatureDefault(psiParams)
        val omitted =
            psiParams.indices.filter { i ->
                reordered[i] == null && (i < lastProvided || materializeAllDefaults || i < firstSignatureDefault)
            }
        val names = psiParams.mapNotNull { it.name }.toSet()
        // One the callee evaluates ([KtoxLoweringPass.DEFAULT_IN_CALLEE]) is passed as not given, and needs no names here.
        val scoped =
            omitted.any { i ->
                psiParams[i].getUserData(KtoxLoweringPass.DEFAULT_IN_CALLEE) != true &&
                    psiParams[i].defaultValue?.let { referencesBareName(it, names) } == true
            }
        if (!scoped) return render(args())
        val provided = psiParams.indices.filter { reordered[it] != null }
        val lambdaParams = provided.joinToString(", ") { "auto&& ${psiParams[it].name}" }
        val materialized =
            omitted.joinToString("") { i ->
                "auto ${psiParams[i].name} = ${psiParams[i].defaultValue?.let { asExpression(it, context) } ?: "{}"}; "
            }
        val slots = psiParams.indices.filter { reordered[it] != null || it in omitted }.joinToString(", ") { psiParams[it].name ?: "_" }
        val arguments = provided.joinToString(", ") { asExpression(reordered[it]!!, context) }
        return "([&]($lambdaParams) { ${materialized}return ${render(slots)}; })($arguments)"
    }

    /**
     * `require` / `check` / `requireNotNull` / `checkNotNull` → the throw Kotlin means, with Kotlin's exception TYPE
     * and its LAZY message.
     *
     * The message is rendered INSIDE the failure branch, which is what makes it lazy: Kotlin only evaluates it when
     * the precondition fails, and C++ would evaluate an argument eagerly. `requireNotNull`/`checkNotNull` both test
     * and ANSWER the value, so the lambda takes it once and returns it. The value argument is read from the resolved
     * list — `requireNotNull(value = x)` appears in the wild, and taking argument 0 would mis-slot it.
     */
    private fun preconditionCall(
        e: KtCallExpression,
        calleeName: String,
        context: TranspilerContext,
    ): String {
        val lazyMessage =
            e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: e.valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression
        val valueArg =
            e.valueArguments
                .firstOrNull { it.getArgumentName()?.asName?.identifier == "value" }
                ?: e.valueArguments.firstOrNull {
                    it.getArgumentName() == null && it.getArgumentExpression() !is KtLambdaExpression
                }
        val value = valueArg?.getArgumentExpression()?.let { asExpression(it, context) } ?: "false"
        val message =
            lazyMessage?.bodyExpression?.let { body ->
                val stmts = body.statements
                if (stmts.size == 1) {
                    asExpression(stmts[0], context)
                } else {
                    val innerWriter = writer.createInnerWriter()
                    val innerExpr =
                        CppExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias, receiverAliasIsPointer)
                    val innerCtx = context.makeInner(innerWriter, innerExpr)
                    stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                    stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
                    "[&]() {\n$innerWriter}()"
                }
            }
        val errorType =
            if (calleeName.startsWith("require")) "IllegalArgumentException" else "IllegalStateException"
        val fallback =
            when (calleeName) {
                "require" -> "\"Failed requirement.\""
                "check" -> "\"Check failed.\""
                else -> "\"Required value was null.\""
            }
        val throwIt = "throw ktox::$errorType(${message ?: fallback});"
        return if (calleeName == "requireNotNull" || calleeName == "checkNotNull") {
            // Kotlin ANSWERS the value, and answers it UNWRAPPED: a nullable `T?` is a std::optional here, and the
            // call's result is the T inside it, not the optional. `has_value()` rather than a truth test, on
            // purpose: it compiles only for that optional, so `requireNotNull(0)` is a loud compile error instead
            // of a throw because zero is falsy.
            "[&](auto&& __v) { if (!__v.has_value()) { $throwIt } return *__v; }($value)"
        } else {
            "[&](bool __c) { if (!__c) { $throwIt } }($value)"
        }
    }

    /** A tuple's members by position: first, second, third. */
    private val TUPLE_COMPONENT_MEMBERS: List<String> = listOf("first", "second", "third")

    /** The Char members the C++ runtime answers as free functions of the same name. */
    private val CHAR_RUNTIME_MEMBERS: Set<String> =
        setOf(
            "isDigit", "isLetter", "isLetterOrDigit", "isWhitespace", "isUpperCase", "isLowerCase",
            "digitToInt", "digitToIntOrNull", "uppercaseChar", "lowercaseChar", "uppercase", "lowercase",
        )

    private fun buildArgList(
        e: KtCallExpression,
        context: TranspilerContext,
        materializeAllDefaults: Boolean = false,
    ): String {
        // Placeholder-aware reordering keeps omitted parameter slots as nulls, so a named argument
        // that skips defaulted parameters stays in its declared slot. C++ applies no default at the
        // CALL site, so every slot up to the last provided argument must be MATERIALIZED from its
        // declared default. A function's TRAILING omitted defaults may be dropped (the emitted C++
        // function signature carries `= default`), but a constructor's emitted C++ ctor has no
        // defaults, so [materializeAllDefaults] fills its trailing slots too.
        val reordered =
            KtArgumentReorderer
                .reorderArgumentsWithPlaceholders(e, fileTranspiler)
                .toMutableList()
        // The trailing lambda is always the LAST parameter; its placeholder is the final null and it
        // is re-appended at the end, so its own slot is skipped in the loop below. Everything BEFORE
        // it is interior and must be filled.
        val trailingLambda = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
        val psiParams = KtSymbolResolver.resolvePsiParameters(e, fileTranspiler)
        // A trailing VARARG parameter is a ktox::List: the arguments it takes — the reorderer lists them from its
        // slot on — go in one braced list, and taking none is an empty one. Every slot before it is filled.
        val params = e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.valueParameters.orEmpty()
        val varargIndex = params.indexOfFirst { it.isVararg }
        if (varargIndex >= 0 && varargIndex == params.lastIndex && trailingLambda == null) {
            val head =
                (0 until varargIndex).map { i ->
                    reordered.getOrNull(i)?.let { asExpression(it, context) } ?: materializeDefault(psiParams, i, context)
                }
            val varargArgs = reordered.drop(varargIndex).filterNotNull()
            // A `*spread` cannot be braced: the runtime builds the parameter's List from the plain arguments and the
            // spreads' elements, in order. This used to be refused outright. The list is SPELLED with its element type
            // where the parameter names one: a bare braced list deduces nothing through std::make_shared (a
            // constructor's vararg).
            val elements = packedVararg(varargArgs, psiParams?.getOrNull(varargIndex)?.takeIf { it.isVarArg }, context)
            return (head + elements).joinToString(", ")
        }
        // A call that passes NOTHING gets no placeholders from the reorderer, so a constructor whose every parameter
        // is defaulted - `C()` for `class C(val base: Int = 10)` - was `std::make_shared<C>()`, and the emitted ctor
        // takes its one argument: a compile error. The declared count pads the slots to materialize.
        // A function's call that passes nothing has the same need where a default cannot ride in the signature: `fill()`
        // against `fun fill(count: Int = capacity, label: (Int) -> String = { "#$it" })` went out as `fill()`. Only where
        // the parameters found are the ones of the callee the frontend bound: a function VALUE's `block()` has none, and
        // the parameters a class named `block` declares were padded into its call.
        if (trailingLambda == null) {
            val declared = if (materializeAllDefaults) psiParams?.size ?: params.size else params.size.takeIf { it == psiParams?.size } ?: 0
            while (reordered.size < declared) reordered.add(null)
        }
        // The reorderer leaves the trailing lambda's slot as a final null only where it found the callee's parameters. A
        // call through a function VALUE has none to find (`find(3) { "x" }`), and its last value argument was skipped as
        // the lambda's slot: `find(3) { "x" }` went out as `find([&]() { ... })`.
        if (trailingLambda != null && reordered.lastOrNull() != null) reordered.add(null)
        val lambdaSlotIndex = if (trailingLambda != null) reordered.lastIndex else -1
        val lastProvided = maxOf(reordered.indexOfLast { it != null }, lambdaSlotIndex)
        val rendered = mutableListOf<String>()
        for (i in reordered.indices) {
            if (i == lambdaSlotIndex) continue
            val expr = reordered[i]
            when {
                expr != null -> rendered.add(asExpression(expr, context))
                // Interior omitted default (something provided later), any omitted ctor default, or a trailing one
                // the emitted signature carries no default for (it reads another parameter): filled here, since C++
                // cannot skip it.
                i < lastProvided || materializeAllDefaults || (psiParams != null && i < fileTranspiler.firstSignatureDefault(psiParams)) ->
                    rendered.add(materializeDefault(psiParams, i, context))
                // Trailing omitted default of a FUNCTION: the emitted C++ signature supplies it.
                else -> {}
            }
        }
        if (trailingLambda != null) rendered.add(asExpression(trailingLambda, context))
        return rendered.joinToString(", ")
    }

    /**
     * The declared default for parameter [index] rendered as a C++ expression, or `{}` (value
     * initialization) when the true default is unknowable — a classpath callee (its default is not
     * in source; [KtSymbolResolver.resolvePsiParameters] returns null for it) or a param with no PSI
     * default. A default that references ANOTHER parameter cannot be reproduced at the call site (the
     * identifier is out of scope there), so materializing it is rejected loudly rather than emitting
     * an undefined identifier.
     *
     * Limitation: `{}` value-initializes correctly for scalars (0), `std::string` (""),
     * `std::optional` (nullopt), aggregates, and classes with a default constructor — the common
     * defaulted-data-class shape. For the rare case of a classpath param typed as a class that has
     * ONLY a user-declared non-default constructor, `{}` is ill-formed and surfaces as a C++ COMPILE
     * error (never silently wrong output); pass that argument explicitly.
     */
    private fun materializeDefault(
        psiParams: List<org.jetbrains.kotlin.psi.KtParameter>?,
        index: Int,
        context: TranspilerContext,
    ): String {
        val default = psiParams?.getOrNull(index)?.defaultValue ?: return "{}"
        // A default the callee evaluates ([KtoxLoweringPass.DEFAULT_IN_CALLEE]): not given, which `{}` says.
        if (psiParams[index].getUserData(KtoxLoweringPass.DEFAULT_IN_CALLEE) == true) return "{}"
        val paramNames = psiParams.mapNotNull { it.name }.toSet()
        if (referencesBareName(default, paramNames)) {
            throw KtoxUnsupportedException(
                "ktox (C++): a parameter default that references another parameter cannot be " +
                    "materialized at a call site that skips it (the parameter is out of scope there): " +
                    "`${default.text}`. Pass the argument explicitly, or make the default self-contained.",
            )
        }
        return asExpression(default, context)
    }

    /**
     * True when [element] contains a BARE reference (not the selector of a `a.b` access) to any name
     * in [names] — i.e. the expression reads one of the callee's other parameters.
     */
    private fun referencesBareName(
        element: PsiElement,
        names: Set<String>,
    ): Boolean {
        if (element is KtNameReferenceExpression &&
            element.getReferencedName() in names &&
            (element.parent as? KtDotQualifiedExpression)?.selectorExpression !== element
        ) {
            return true
        }
        return element.children.any { referencesBareName(it, names) }
    }

    /**
     * Kotlin's SIZED factories — core's registry, and `arrayOfNulls` — which look like constructors and are not. With
     * no rendering here, `IntArray(3)` named a C++ function nothing declares, and `IntArray(3) { it }` went out without
     * its size. The result type is the frontend's (an `arrayOfNulls<String>` is an `Array<String?>`), and the exception
     * a negative size raises is core's to name. Null when [callee] is no sized factory.
     *
     * No stdlib-eligibility gate on the capitalized names, as in lua and js: they are Kotlin built-ins, and the
     * classification a member call gets does not reach a constructor-shaped call.
     */
    private fun sizedFactoryCall(
        e: KtCallExpression,
        callee: String?,
        context: TranspilerContext,
    ): String? {
        val name = callee ?: return null
        val negative = KotlinMetadata.NEGATIVE_SIZE_EXCEPTIONS[name] ?: return null
        // A program's own class named `List` or `Array`: its construction, whatever the name.
        if (KtoxAnalysis.typeFqnOf(e)?.startsWith("kotlin.") == false) return null
        if (name == KotlinMetadata.ARRAY_OF_NULLS && !e.isStdlibEligibleCall()) return null
        val resultType =
            KtoxAnalysis.expressionTypeText(e)?.removeSuffix("?")?.let { fileTranspiler.mapType(it) }
                ?: throw KtoxUnsupportedException(
                    "ktox-cpp: `$name(…)` has no result type to build (${e.containingKtFile.name} line ${e.kotlinLine()}).",
                )
        val exception = CppFileTranspiler.KOTLIN_EXCEPTION_TO_CPP.getValue(negative)
        val size =
            e.valueArguments
                .firstOrNull { it !is KtLambdaArgument && it.getArgumentExpression() !is KtLambdaExpression }
                ?.getArgumentExpression()
                ?.let { asExpression(it, context) } ?: "0"
        val init =
            e.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: e.valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression
        return if (init != null) {
            "ktox::sizedList<$resultType, $exception>($size, ${asExpression(init, context)})"
        } else {
            "ktox::sizedList<$resultType, $exception>($size)"
        }
    }

    /**
     * The frontend's type for what [call] ANSWERS, read off the whole `recv.f(…)` when the call is its selector. A
     * safe call's own nullability is dropped: it belongs to the `?.`, not to the value the call builds.
     */
    private fun callResultType(call: KtCallExpression): String? {
        val parent = call.parent
        val node = if (parent is KtQualifiedExpression && parent.selectorExpression == call) parent else call
        return KtoxAnalysis.expressionTypeText(node)?.removeSuffix("?")
    }

    /**
     * The C++ type a collection literal that spells no type argument of its own is built as, from the type the
     * FRONTEND gave it — the same mapping a variable declared with that Kotlin type gets.
     *
     * Deduction from the braces alone cannot answer it: for a single element that is a specialization of the same
     * class template, C++ prefers the COPY deduction candidate, so `listOf(listOf(1, 2))` built the INNER list and
     * answered size 2 where Kotlin answers 1. Null when analysis cannot name the type (or names one with no type
     * argument at all), and the caller keeps its guess from the elements' spelling.
     *
     * A PRIMITIVE array's type carries no type argument and is still complete: `IntArray` names its element as
     * surely as `List<Int>` does. Left to the guess, `longArrayOf(2L, 3L)` deduced a list of `int` from literals
     * that had lost their suffix, and `longArrayOf(3000000000L, 1L)` deduced nothing at all.
     */
    private fun isSpreadArgument(argument: KtExpression): Boolean =
        (argument.parent as? org.jetbrains.kotlin.psi.KtValueArgument)?.getSpreadElement() != null

    /**
     * The argument list of a call element that is no call expression - a class's super-type call (`: Bag(1, *extra,
     * 9)`) - by position, a trailing vararg packed as [buildArgList] packs one: the constructor core bound the entry
     * to (RESOLVED_CALLEE) names the parameters. The entry's text used to go out as written, `*extra` included.
     */
    fun buildCallElementArgList(
        call: org.jetbrains.kotlin.psi.KtCallElement,
        context: TranspilerContext,
    ): String {
        val params = call.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.valueParameters.orEmpty()
        // The base's primary constructor: its parameters' defaults, and a vararg's element type.
        val base = (call as? org.jetbrains.kotlin.psi.KtSuperTypeCallEntry)?.calleeExpression?.typeReference?.text?.substringBefore('<')?.trim()
        val psiParams =
            base?.let { name -> fileTranspiler.resolveSymbols(name).filterIsInstance<org.jetbrains.kotlin.psi.KtClass>().firstOrNull() }
                ?.primaryConstructorParameters
                ?.takeIf { it.size == params.size }
        if (params.isEmpty()) return call.valueArguments.mapNotNull { it.getArgumentExpression() }.joinToString(", ") { asExpression(it, context) }
        // By the base's parameters, as the constructor-call path orders a call: a named argument goes to the slot it
        // names, and an omitted one is filled from the parameter's default, since the emitted constructor carries none.
        // `object Tailwind : Effect("tailwind", turns = 4)` went out as written, and `Effect("reflect")` named no
        // constructor of two parameters.
        val reordered = KtArgumentReorderer.reorderValueArguments(call.valueArguments, params.map { it.name }).toMutableList()
        while (reordered.size < params.size) reordered.add(null)
        val varargIndex = params.indexOfFirst { it.isVararg }
        val slots = if (varargIndex >= 0 && varargIndex == params.lastIndex) varargIndex else params.size
        val head =
            (0 until slots).map { i ->
                reordered.getOrNull(i)?.let { asExpression(it, context) } ?: materializeDefault(psiParams, i, context)
            }
        if (slots < params.size) {
            val declared = psiParams?.getOrNull(varargIndex)?.takeIf { it.isVarArg }
            return (head + packedVararg(reordered.drop(varargIndex).filterNotNull(), declared, context)).joinToString(", ")
        }
        return head.joinToString(", ")
    }

    /**
     * A trailing vararg's arguments as the ktox::List the parameter is: built by the runtime where a `*spread` is among
     * them, else a braced list - spelled `ktox::List<T>{...}` where [parameter] names the element type, since a bare
     * braced list deduces nothing through std::make_shared (a constructor's vararg), and converts where it can.
     */
    private fun packedVararg(
        arguments: List<KtExpression>,
        parameter: org.jetbrains.kotlin.psi.KtParameter?,
        context: TranspilerContext,
    ): String {
        if (arguments.any { isSpreadArgument(it) }) return spreadArgsCall(arguments, null, context)
        // A type the callee's own type parameters spell (`vararg items: T`) names nothing at the call: the braces stay
        // bare, and the call's written type arguments deduce the list.
        val typeText = parameter?.typeReference?.text?.trim()
        val typeParameters = mutableListOf<String>()
        val owners =
            listOfNotNull<org.jetbrains.kotlin.psi.KtTypeParameterListOwner>(
                parameter?.ownerFunction as? org.jetbrains.kotlin.psi.KtTypeParameterListOwner,
                parameter?.getStrictParentOfType<org.jetbrains.kotlin.psi.KtClassOrObject>(),
            )
        for (owner in owners) {
            for (typeParameter in owner.typeParameters) {
                val name: String? = typeParameter.name
                if (name != null) typeParameters.add(name)
            }
        }
        val spellable =
            typeText != null && typeParameters.none { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(typeText) }
        val listType = if (spellable) "ktox::List<${fileTranspiler.mapType(typeText!!)}>" else ""
        return "$listType{${arguments.joinToString(", ") { asExpression(it, context) }}}"
    }

    /**
     * The elements of a literal whose type is a List of `Any` or `Any?` ([listType]), each boxed (ktox::toAny /
     * ktox::toAnyOrNull): a braced list converts its elements implicitly, and a value no conversion boxes - the `Int?`
     * an ordering of a `List<Int?>` answers, held as an optional of an optional - left the literal with no constructor
     * to call. Any other element type keeps [args] as built.
     */
    private fun boxedIfAny(
        listType: String,
        elements: List<KtExpression>,
        args: String,
        context: TranspilerContext,
    ): String =
        when (listType) {
            "ktox::List<std::optional<ktox::Any>>" -> elements.joinToString(", ") { "ktox::toAnyOrNull(${asExpression(it, context)})" }
            "ktox::List<ktox::Any>" -> elements.joinToString(", ") { "ktox::toAny(${asExpression(it, context)})" }
            else -> args
        }

    /**
     * `ktox::spreadArgs(a, ktox::Spread{arr}, b)`: a ktox::List of the plain arguments and the spreads' elements, in
     * order, typed by [elementType] when the caller knows it and by the arguments otherwise.
     */
    private fun spreadArgsCall(
        arguments: List<KtExpression>,
        elementType: String?,
        context: TranspilerContext,
    ): String {
        val typeArg = elementType?.let { "<$it>" } ?: ""
        val parts =
            arguments.joinToString(", ") { arg ->
                val rendered = asExpression(arg, context)
                if (isSpreadArgument(arg)) "ktox::Spread{$rendered}" else rendered
            }
        return "ktox::spreadArgs$typeArg($parts)"
    }

    /**
     * A sorted set's or map's factory (`sortedSetOf`, `sortedMapOf`): the runtime's sorted LinkedSet / LinkedMap of the
     * call's element or key and value types (its type arguments, else the type analysis names, else the elements'
     * shape), ordered by the argument core stamped COMPARATOR_ARGUMENT where there is one, holding the other arguments.
     * lua and JS render the same stamp.
     */
    private fun sortedFactory(
        map: Boolean,
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val arguments = e.valueArguments.mapNotNull { it.getArgumentExpression() }
        val comparator = arguments.firstOrNull { it.getUserData(KtoxLoweringPass.COMPARATOR_ARGUMENT) == true }
        val elements = arguments.filter { it !== comparator }
        val kind = if (map) "Map" else "Set"
        val typeArgs =
            buildTypeArgString(e).takeIf { it.isNotEmpty() }
                ?: literalCppType(e)?.let { collectionTypeArguments(it) }
                ?: if (!map && elements.all { it is KtStringTemplateExpression }) "std::string" else null
        val items = elements.joinToString(", ") { asExpression(it, context) }
        val cmp = comparator?.let { asExpression(it, context) }
        val typed = typeArgs?.let { "<$it>" } ?: ""
        return when {
            cmp == null && items.isEmpty() -> "ktox::sorted$kind$typed()"
            cmp == null -> "ktox::sorted${kind}Of$typed({$items})"
            items.isEmpty() -> "ktox::sorted$kind$typed($cmp)"
            else -> "ktox::sorted${kind}Of$typed($cmp, {$items})"
        }
    }

    /** The arguments inside a mapped collection type's angle brackets (`ktox::LinkedMap<K, V>` -> `K, V`), or null. */
    private fun collectionTypeArguments(cppType: String): String? {
        val open = cppType.indexOf('<')
        if (open < 0 || !cppType.endsWith('>')) return null
        return cppType.substring(open + 1, cppType.length - 1).takeIf { it.isNotBlank() }
    }

    internal fun literalCppType(e: KtExpression): String? =
        KtoxAnalysis.expressionTypeText(e)
            ?.takeIf { it.contains('<') || it in KotlinMetadata.PRIMITIVE_ARRAY_ELEMENT_TYPES }
            ?.let { fileTranspiler.mapType(it) }

    /**
     * The historic guess from the elements' spelling, for a literal whose type analysis cannot name: string literals
     * alone would deduce `const char*`, so they are built as std::string.
     */
    private fun literalCppTypeByShape(
        base: String,
        elements: List<KtExpression>,
    ): String = if (elements.all { it is KtStringTemplateExpression }) "$base<std::string>" else base

    /**
     * A call's type arguments, as C++ types.
     *
     * Kotlin usually INFERS them and the source writes none — and C++'s own deduction is not Kotlin's: it cannot
     * deduce `T` in `fun <T> attempt(block: () -> T)` from a lambda at all, because a lambda is not a std::function
     * until something converts it, and the conversion is what needs T. Core hands over what Kotlin inferred
     * ([KtoxLoweringPass.RESOLVED_TYPE_ARGUMENTS]) and the call is written with it.
     */
    /** The comparator factories whose runtime function takes Kotlin's type argument first (`compareBy<T>`). */
    private val TYPED_COMPARATOR_FACTORIES: Set<String> = setOf("compareBy", "compareByDescending", "naturalOrder", "reverseOrder")

    private fun buildTypeArgString(e: KtCallExpression): String {
        if (e.typeArguments.isEmpty()) {
            return e.getUserData(KtoxLoweringPass.RESOLVED_TYPE_ARGUMENTS)
                ?.joinToString(", ") { fileTranspiler.mapTypeArgument(it) }
                .orEmpty()
        }
        return e.typeArguments.joinToString(", ") { ta ->
            ta.typeReference?.text?.let { fileTranspiler.mapTypeArgument(it) } ?: "auto"
        }
    }

    /**
     * A class literal `Focus::class`: the runtime's KClass of the class, `ktox::classOf<Focus>("Focus", "demo.Focus")` -
     * a type is not a value in C++. A value's runtime class (`x::class`) names no class here, and is refused.
     */
    override fun transpileClassLiteral(
        e: org.jetbrains.kotlin.psi.KtClassLiteralExpression,
        context: TranspilerContext,
    ): String {
        val receiver = e.receiverExpression ?: return ""
        val name = receiver.text.substringBefore('<').trim().substringAfterLast('.')
        val declaration = fileTranspiler.resolveSymbols(name).filterIsInstance<org.jetbrains.kotlin.psi.KtClassOrObject>().firstOrNull()
        // A class the program declares, else a standard type the runtime spells (`String::class` is std::string's).
        val qualified =
            declaration?.fqName?.asString()
                ?: name.takeIf { it in CppFileTranspiler.KOTLIN_TYPE_TO_CPP }?.let { "kotlin.$it" }
                ?: throw com.isycat.ktox.core.KtoxUnsupportedException.forTarget(
                    e,
                    "ktox: the class literal '${e.text}' names no class C++ declares - a value's runtime class (`x::class`) " +
                        "has no C++ face; test it with `is` instead",
                )
        return "ktox::classOf<${fileTranspiler.mapType(name, wrapPointer = false)}>(\"$name\", \"$qualified\")"
    }

    override fun isKnownNonConstructorCall(callee: String?): Boolean = false

    override fun transpileConstructorCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val callee = e.calleeExpression?.text ?: return ""
        val analyzedType by lazy { KtoxAnalysis.expressionTypeText(e) }
        // Kotlin's Regex(pattern[, option]) (core's REGEX_VALUE): the runtime's ktox::Regex over std::regex.
        e.getUserData(KtoxLoweringPass.REGEX_VALUE)?.let { flags ->
            val pattern = e.valueArguments.firstOrNull()?.getArgumentExpression()?.let { asExpression(it, context) } ?: "\"\""
            return "ktox::Regex($pattern${if (flags.isEmpty()) "" else ", \"$flags\""})"
        }
        // kotlin.random's Random(seed) (core's SEEDED_RANDOM): the runtime's XorWow Random, the JVM's sequence for the seed.
        if (e.getUserData(KtoxLoweringPass.SEEDED_RANDOM) == true) {
            val seed = e.valueArguments.singleOrNull()?.getArgumentExpression()?.let { asExpression(it, context) } ?: "0"
            return "ktox::Random($seed)"
        }
        sizedFactoryCall(e, callee, context)?.let { return it }
        // A generated C++ constructor carries no default parameter values (unlike a function), so
        // every omitted defaulted slot — trailing included — must be materialized at the call site.
        val args by lazy { buildArgList(e, context, materializeAllDefaults = true) }

        // `Pair(a, b)` is the pair of the types Kotlin gave it: deduced from the arguments, a String literal was a
        // `const char*` (its `.length` named nothing) and a null a `nullopt_t` (two such pairs could not be compared).
        // `Triple(a, b, c)` likewise: a struct with first, second and third.
        if (callee == "Pair") return literalCppType(e)?.takeIf { it.startsWith("std::pair<") }?.let { "$it($args)" } ?: "std::make_pair($args)"
        if (callee == "Triple") return literalCppType(e)?.takeIf { it.startsWith("ktox::Triple<") }?.let { "$it{$args}" } ?: "ktox::makeTriple($args)"
        // The runtime's StringBuilder (core classified the call as the stdlib class's), with its initial text when
        // one is given - a capacity is not text.
        if (callee == KotlinMetadata.STRING_BUILDER_CLASS && e.getUserData(KtoxLoweringPass.STDLIB_ELIGIBLE) == true) {
            val initial =
                e.valueArguments.singleOrNull()?.getArgumentExpression()
                    ?.takeUnless { it is org.jetbrains.kotlin.psi.KtConstantExpression }
                    ?.let { asExpression(it, context) } ?: ""
            return "ktox::StringBuilder($initial)"
        }
        // A TreeMap / TreeSet construction (core's SORTED_CONSTRUCTION): the runtime's sorted map or set of the type
        // analysis names, ordered by the comparator it was given, or a copy of the collection it was given - keeping a
        // sorted source's comparer (SORTED_COPY), in natural order otherwise.
        e.getUserData(KtoxLoweringPass.SORTED_CONSTRUCTION)?.let { built ->
            val map = built.kind == com.isycat.ktox.core.SortedConstruction.Kind.MAP
            val kind = if (map) "Map" else "Set"
            val typeArgs =
                analyzedType?.let { fileTranspiler.mapType(it, wrapPointer = false) }?.let { collectionTypeArguments(it) }
                    ?: throw KtoxUnsupportedException(
                        "ktox-cpp: `$callee(…)` has no key or element type to build (${e.containingKtFile.name} line ${e.kotlinLine()}).",
                    )
            val argument = e.valueArguments.singleOrNull()?.getArgumentExpression()?.let { asExpression(it, context) }
            return when (built.argument) {
                com.isycat.ktox.core.SortedConstruction.Argument.NONE -> "ktox::sorted$kind<$typeArgs>()"
                com.isycat.ktox.core.SortedConstruction.Argument.COMPARATOR -> "ktox::sorted$kind<$typeArgs>($argument)"
                com.isycat.ktox.core.SortedConstruction.Argument.COPY -> "ktox::toSorted$kind($argument)"
                com.isycat.ktox.core.SortedConstruction.Argument.SORTED_COPY -> "ktox::sortedCopyOf$kind($argument)"
            }
        }
        // A standard library collection CLASS (`ArrayList<Int>()`, `ArrayDeque<Int>()`, `HashSet(xs)`) is the runtime
        // container its factory builds, which no header declares under the Kotlin name: a capacity is dropped, another
        // collection copied.
        KotlinMetadata.COLLECTION_CLASS_CONSTRUCTORS[callee]
            ?.takeIf { it != KotlinMetadata.STRING_BUILDER_KIND && e.getUserData(KtoxLoweringPass.STDLIB_ELIGIBLE) == true }
            ?.let { kind ->
                val type =
                    analyzedType?.let { fileTranspiler.mapType(it, wrapPointer = false) }
                        ?: throw KtoxUnsupportedException(
                            "ktox-cpp: `$callee(…)` has no element type to build (${e.containingKtFile.name} line ${e.kotlinLine()}).",
                        )
                val argument = e.valueArguments.singleOrNull()?.getArgumentExpression()
                return when {
                    argument == null || producesInteger(argument) -> "$type()"
                    kind == "mutableListOf" -> "ktox::toList(${asExpression(argument, context)})"
                    kind == "mutableSetOf" -> "ktox::toSet(${asExpression(argument, context)})"
                    else -> "([&](const auto& __c) { return $type(__c.begin(), __c.end()); })(${asExpression(argument, context)})"
                }
            }

        // Map Kotlin exception constructors to the runtime's exception classes. Keyed on the EXCEPTION map rather
        // than on the target's spelling: the general table also maps `Any` to a ktox type, and a prefix test would
        // newly route `Any()` through here.
        CppFileTranspiler.KOTLIN_EXCEPTION_TO_CPP[callee]?.let { cppType ->
            return "$cppType($args)"
        }

        val typeArgsStr = buildTypeArgString(e)
        // A GENERIC class whose type argument the source does not spell — `Box(99)` for `class Box<T>` — names a
        // class template with no argument at all, which does not compile. Kotlin infers the argument from the
        // constructor call, so the frontend's type for the call is spelled instead, as the pointee (make_shared
        // supplies the shared_ptr itself). Analysis naming nothing keeps the source's own type arguments.
        val constructedType =
            if (typeArgsStr.isNotEmpty()) {
                "$callee<$typeArgsStr>"
            } else {
                analyzedType
                    ?.takeIf { it.contains('<') && it.substringBefore('<').trim() == callee }
                    ?.let { fileTranspiler.mapType(it, wrapPointer = false) }
                    ?: callee
            }
        val typeArgsPart = constructedType.removePrefix(callee)
        // A reference-model class constructs on the heap: the value IS the reference.
        if (fileTranspiler.isReferenceType(callee)) {
            return callWithDefaults(e, context, { args }, materializeAllDefaults = true) { "std::make_shared<$constructedType>($it)" }
        }
        // The FINAL class name (its @NativeName when one applies), already resolved by CORE and passed in.
        return "$callee$typeArgsPart($args)"
    }

    override fun transpilePrefix(
        e: KtPrefixExpression,
        context: TranspilerContext,
    ): String {
        val op = e.operationReference.text
        val base = e.baseExpression?.let { asExpression(it, context) } ?: return ""
        // A step bound to the class's own inc / dec (core's USER_STEP) is that call on the reference.
        e.getUserData(KtoxLoweringPass.USER_STEP)?.let { step -> return "$base = $base->$step()" }
        // An Int's negation and steps wrap at 32 bits (core's INT_ARITHMETIC), in 64-bit arithmetic rather than
        // through int32_t overflow, which is undefined behaviour; the steps bind the lvalue by reference.
        when (e.getUserData(KtoxLoweringPass.INT_ARITHMETIC)) {
            "neg" -> return "ktox::neg32($base)"
            "inc" -> return "ktox::preInc32($base)"
            "dec" -> return "ktox::preDec32($base)"
        }
        // The operand grouped unless it is one primary expression (core's RenderedText): `!m.containsKey(k)` was
        // `!m.count(k) > 0`, and `- -d` was `--d`, a decrement.
        return when (op) {
            "!", "-", "+" -> op + com.isycat.ktox.core.RenderedText.prefixOperand(op, base)
            "++" -> "++$base"
            "--" -> "--$base"
            else -> "$op$base"
        }
    }

    override fun transpilePostfix(
        e: KtPostfixExpression,
        context: TranspilerContext,
    ): String {
        val op = e.operationReference.text
        val base = e.baseExpression?.let { asExpression(it, context) } ?: return ""
        // A step bound to the class's own inc / dec (core's USER_STEP) is that call on the reference.
        e.getUserData(KtoxLoweringPass.USER_STEP)?.let { step -> return "$base = $base->$step()" }
        when (e.getUserData(KtoxLoweringPass.INT_ARITHMETIC)) {
            "inc" -> return "ktox::postInc32($base)"
            "dec" -> return "ktox::postDec32($base)"
        }
        return when (op) {
            "++" -> "$base++"

            "--" -> "$base--"

            // Kotlin's NullPointerException on null (ktox-lib.hpp), not std::optional's bad_optional_access.
            "!!" -> "ktox::notNull($base)"

            // non-null assertion: unwrap optional
            else -> "$base$op"
        }
    }

    // ─── NativeName setter dispatch (core hooks) ──────────────────────────────

    /**
     * Renders a resolved member FIELD read (core has already resolved the target-language [name]),
     * with C++ separator selection (`::` for super, `->` for this, `.` otherwise).
     */
    override fun transpileQualifiedFieldRead(
        qualified: KtQualifiedExpression,
        name: String,
        context: TranspilerContext,
    ): String {
        val receiverExpr = qualified.receiverExpression
        val receiver = asExpression(receiverExpr, context)
        val sep =
            when {
                receiverExpr is KtSuperExpression -> "::"
                else -> memberSep(receiverExpr, receiver)
            }
        return if (qualified is KtSafeQualifiedExpression) {
            val innerSep = if (exprIsPointerish(receiverExpr)) "->" else "."
            "ktox::safe_get($receiver, [&](auto&& __it) { return __it$innerSep$name; })"
        } else {
            "$receiver$sep$name"
        }
    }

    /**
     * C++ cannot carry the backing field under the property's own name — the name is taken by
     * `getQuantity()` — so the storage is a slot of its own, declared beside the accessors by
     * [CppClassTranspiler]. WHICH property the access belongs to is core's stamp; the slot NAME is
     * this language's own bookkeeping and the two must agree, so both compose it the same way.
     */
    override fun transpileBackingFieldAccess(
        receiver: String,
        storage: String,
    ): String = if (storage in fileTranspiler.plainStoredProperties) storage else "__${storage}_field"

    override fun resolveQualifiedPropertyAccess(
        qualified: KtQualifiedExpression,
        isSetter: Boolean,
        context: TranspilerContext,
    ): PropertyAccessInfo? {
        // CORE resolves the member (receiver-scoped). The only C++ addition is an EMISSION rule: an
        // assignment to one of this file's declared settable properties routes through its generated
        // setXxx() — bookkeeping about C++'s own emitted setters, not a competing resolution.
        val access = super.resolveQualifiedPropertyAccess(qualified, isSetter, context)
        if (access != null && access.isFunctionCall) return access
        // A BACKING-FIELD access reads as a plain field here, which is exactly what the rule below
        // would route through setXxx() — and inside setXxx() that is the setter calling itself.
        if (qualified.getUserData(KtoxLoweringPass.BACKING_FIELD_REF) != null) return access
        // A member the receiver's OWN class declares plainly (core's PLAIN_MEMBER_ACCESS) is a field, whatever other
        // class in this file gave the name a setter body: the rule below is by name alone.
        if (qualified.getUserData(KtoxLoweringPass.PLAIN_MEMBER_ACCESS) == true) return access
        val selector = qualified.selectorExpression as? KtNameReferenceExpression ?: return access
        val propName = selector.getReferencedName()
        if (isSetter && propName in fileTranspiler.settablePropertyNames) {
            return PropertyAccessInfo(
                "set${propName.replaceFirstChar { it.uppercaseChar() }}",
                isFunctionCall = true,
            )
        }
        return access
    }

    /**
     * Emits a C++ setter call for `qualified.property = rhs`.
     * Example: `hero.health = 200`  →  `hero.SetHealth(200)`
     */
    override fun transpileQualifiedPropertyAssignment(
        qualified: KtQualifiedExpression,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val sep = memberSep(qualified.receiverExpression, receiver)
        val rhsStr = asExpression(rhs, context)
        return "$receiver$sep${setter.name}($rhsStr)"
    }

    /**
     * C++ null-guarded write for a safe-qualified assignment (`a?.b = c`): an `if (… != nullptr)`
     * statement. A safe-qualified receiver is nullable (pointer-like), so member access is `->`. See
     * [emitGuardedQualifiedAssignment].
     */
    override fun emitGuardedQualifiedAssignment(
        receiver: String,
        writeAccess: PropertyAccessInfo,
        newValue: String,
        context: TranspilerContext,
    ): String {
        val write =
            if (writeAccess.isFunctionCall) {
                "$receiver->${writeAccess.name}($newValue)"
            } else {
                "$receiver->${writeAccess.name} = $newValue"
            }
        return "if ($receiver != nullptr) $write"
    }

    /**
     * Emits a C++ read–modify–write setter call for `qualified.property OP= rhs`.
     * Example: `hero.health += 25`  →  `hero.SetHealth(hero.GetHealth() + 25)`
     */
    override fun transpileCompoundAssignWithSetter(
        qualified: KtQualifiedExpression,
        getter: PropertyAccessInfo,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        token: IElementType,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val sep = memberSep(qualified.receiverExpression, receiver)
        val getterExpr = if (getter.isFunctionCall) "$receiver$sep${getter.name}()" else "$receiver$sep${getter.name}"
        val newVal = computeCompoundAssignNewValue(getterExpr, rhs, token, context)
        return "$receiver$sep${setter.name}($newVal)"
    }

    /**
     * Emits a C++ getter call for a bare property read with `@get:NativeName`.
     * Example: `acceptsfocus` (in class body)  →  `this->BAcceptsFocus()`
     */
    override fun transpileBarePropertyFunctionRead(
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = "this->${access.name}()"

    /**
     * A companion's accessor is a static of its class, or of a generic class's own companion struct (`Box_Companion`);
     * an object's is its own member, reached from inside it (core's static-owner routing).
     */
    override fun transpileStaticPropertyFunctionRead(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = "${cppStaticOwner(owner) ?: "this->"}${access.name}()"

    override fun transpileStaticPropertyFunctionAssignment(
        owner: org.jetbrains.kotlin.psi.KtObjectDeclaration,
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "${cppStaticOwner(owner) ?: "this->"}${setter.name}($rhsStr)"

    /**
     * `Owner::` for a companion's member, and the object's own name for an object's: its members are statics, and
     * `this->` named nothing inside another static's initializer (`val label = ... + stage.name`).
     */
    private fun cppStaticOwner(owner: org.jetbrains.kotlin.psi.KtObjectDeclaration): String? {
        if (!owner.isCompanion()) return owner.name?.let { "$it::" }
        val cls = (owner.parent?.parent as? org.jetbrains.kotlin.psi.KtClass)?.name ?: return null
        return if (cls in fileTranspiler.genericCompanionClasses) "${cls}_Companion::" else "$cls::"
    }

    /**
     * Emits a C++ setter call for a bare property assignment with `@set:NativeName`.
     * Example: `acceptsfocus = true` (in class body)  →  `this->SetAcceptsFocus(true)`
     * For compound assignments the [rhsStr] is the pre-computed new-value expression.
     */
    override fun transpileBareMemberPropertyFunctionAssignment(
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "this->${setter.name}($rhsStr)"

    override fun makeInner(writer: BaseTranspilerWriter): CppExpressionTranspiler =
        CppExpressionTranspiler(
            writer as? CppWriter ?: CppWriter(),
            ownerClass,
            fileTranspiler,
            receiverAlias,
            receiverAliasIsPointer,
        )
}

/** The kotlin.math functions whose C++ spelling is not their Kotlin name (CppExpressionTranspiler, MATH_FUNCTION). */
private val CPP_MATH_FUNCTIONS: Map<String, String> =
    mapOf(
        "truncate" to "std::trunc",
        "sign" to "ktox::sign",
        "abs" to "std::abs",
        "ln" to "std::log",
        "ln1p" to "std::log1p",
        "log" to "ktox::log",
    )

/** joinToString's parameters before the transform, in Kotlin's order. */
private val JOIN_TO_STRING_PARAMETERS: List<String> = listOf("separator", "prefix", "postfix", "limit", "truncated")
