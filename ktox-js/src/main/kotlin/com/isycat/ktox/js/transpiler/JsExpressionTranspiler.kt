package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.BaseTranspilerWriter
import com.isycat.ktox.core.rebindingScopeCall
import com.isycat.ktox.core.Inline
import com.isycat.ktox.core.asElvisWithJump
import com.isycat.ktox.core.KtArgumentReorderer
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.KtWhenTranspiler
import com.isycat.ktox.core.KtoxUnsupportedException
import com.isycat.ktox.core.PropertyAccessInfo
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.kotlinLine
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtoxResolution
import com.isycat.ktox.core.isFirstArgRegex
import com.isycat.ktox.core.isScopeFunctionCall
import com.isycat.ktox.core.isLocalInvokeCall
import com.isycat.ktox.core.isStdlibEligibleCall
import com.isycat.ktox.core.isStdlibEligibleMember
import com.isycat.ktox.core.referenceExtensionReceiverFqn
import com.isycat.ktox.core.sourceCalleeName
import com.isycat.ktox.core.resolveArrayReceiverType
import com.isycat.ktox.core.isLocalVariableName
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToSetType
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtAnnotatedExpression
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassLiteralExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDoWhileExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLabeledExpression
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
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
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtWhenExpression
import org.jetbrains.kotlin.psi.KtWhileExpression

/**
 * Every method a collection call can land on WITHOUT a lowering: `Array.prototype`'s own, plus
 * `KtoxSequence`'s, which names its operations after Array's on purpose so one emitted method call
 * serves a list and a lazy sequence alike.
 *
 * Read from the shipped runtime rather than re-listed here, so adding an operation to
 * `ktox_sequence.js` is all it takes for calls to it to be accepted — and so a name that is in
 * NEITHER can be rejected at transpile time instead of throwing in a VM (#198).
 */
/**
 * What `Array.prototype` actually carries. A `List`/`MutableList` lowers to a bare JS array, so
 * this — and NOT the union with [sequenceMethods] — is what a list receiver may be handed
 * verbatim.
 */
private val arrayMethods: Set<String> =
    setOf(
        "at", "concat", "copyWithin", "entries", "every", "fill", "filter", "find", "findIndex",
        "findLast", "findLastIndex", "flat", "flatMap", "forEach", "includes", "indexOf", "join",
        "keys", "lastIndexOf", "map", "pop", "push", "reduce", "reduceRight", "reverse", "shift",
        "slice", "some", "sort", "splice", "toString", "unshift", "values",
    )

/**
 * What `KtoxSequence.prototype` carries — only a receiver that IS one may be handed these.
 *
 * Unioning the two sets was the bug: `drop` is on KtoxSequence and not on Array, so a
 * `MutableList.drop(1)` passed the check and emitted `queue.drop(1)`, clean JS and a TypeError the
 * first time it ran (KTOX-ISSUES #221). "Some runtime type has this method" is not the question;
 * "THIS receiver has it" is.
 */
private val sequenceMethods: Set<String> by lazy {
    JsExpressionTranspiler::class.java
        .getResourceAsStream("/ktox_sequence.js")
        ?.bufferedReader()
        ?.use { reader ->
            Regex("""^\s+([A-Za-z]\w*)\s*\(""", RegexOption.MULTILINE)
                .findAll(reader.readText())
                .map { it.groupValues[1] }
                .toSet()
        }?.minus(setOf("if", "for", "while", "return", "constructor"))
        ?: error("ktox_sequence.js is missing from the transpiler's resources")
}

/**
 * Whether this receiver expression is a KtoxSequence at runtime rather than a bare JS array — the
 * type oracle's answer, or a syntactic `asSequence()`/`sequenceOf()` chain when it has none (the
 * intermediate steps of a chain are synthesized nodes the oracle cannot type).
 *
 * The two carry DIFFERENT prototypes, which decides both what may be emitted verbatim and which
 * Array-shaped lowerings apply (#221).
 */
private fun KtExpression.resolvesToSequenceReceiver(): Boolean {
    val fqn =
        com.isycat.ktox.core.KtoxAnalysis
            .typeFqnOf(this)
            ?.substringBefore('<')
            ?.removeSuffix("?")
    if (fqn == "kotlin.sequences.Sequence") return true
    if (fqn != null) return false
    var current: KtExpression? = this
    while (current is KtQualifiedExpression) {
        val selector = current.selectorExpression
        val name =
            ((selector as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression)
                ?.getReferencedName()
        if (name == "asSequence") return true
        current = current.receiverExpression
    }
    return ((current as? KtCallExpression)?.calleeExpression as? KtNameReferenceExpression)
        ?.getReferencedName() in setOf("sequenceOf", "emptySequence", "generateSequence")
}

/**
 * Kotlin stdlib exception/throwable type names that map to the JS built-in `Error`.
 */
private val KOTLIN_EXCEPTION_TYPES =
    setOf(
        "Throwable",
        "Exception",
        "RuntimeException",
        "Error",
        "IllegalStateException",
        "IllegalArgumentException",
        "IndexOutOfBoundsException",
        "NullPointerException",
        "UnsupportedOperationException",
        "NoSuchElementException",
        "ArithmeticException",
        "ClassCastException",
        "ConcurrentModificationException",
    )

/**
 * Transpiles Kotlin expressions into JavaScript.
 *
 * This class owns **only rendering decisions** — how to represent each Kotlin construct
 * in valid JavaScript.  It never decides *whether* to transpile an element (that is
 * handled entirely by [com.isycat.ktox.core.KtFileTranspiler]).
 */
class JsExpressionTranspiler(
    internal val writer: JsWriter,
    private val ownerClass: KtClassOrObject?,
    private val fileTranspiler: JsFileTranspiler,
    /** When non-null, `this` expressions are rendered as this alias (e.g. `"self"` for extension functions). */
    private val receiverAlias: String? = null,
) : KtExpressionTranspiler {
    /**
     * Whether the target supports ES2020 syntax (`?.`, `??`). `false` for older V8 engines
     * (older embedded V8s), where ternary/IIFE fallbacks must be emitted instead.
     */
    val useOptionalChaining: Boolean get() = fileTranspiler.useOptionalChaining

    override fun getOwnerClass(): KtClassOrObject? = ownerClass

    override fun getTranspilerWriter(): BaseTranspilerWriter = writer

    /**
     * Scoped JS name for extension call [name] on [receiverExpr] when the name is visible on
     * SEVERAL receiver types (pocket2 KTOX-ISSUES #16) — picked by the receiver's inferred base
     * type. Returns null (→ normal method dispatch) when the inferred type matches no candidate,
     * or when the type can't be inferred but the name also exists as a source class MEMBER.
     * Throws loudly when the name is extension-only and the receiver can't be typed — silently
     * picking a candidate (or degrading to method dispatch) would be wrong output.
     */
    private fun resolveAmbiguousExtensionName(
        name: String,
        candidates: List<Pair<String, String>>,
        receiverExpr: KtExpression,
        site: KtElement,
    ): String? {
        val base = inferredReceiverBaseType(receiverExpr)
        if (base != null) {
            return candidates.filter { it.first == base }.map { it.second }.distinct().singleOrNull()
        }
        val isAlsoSourceMember =
            fileTranspiler.resolveSymbols(name).any { decl ->
                decl is org.jetbrains.kotlin.psi.KtCallableDeclaration &&
                    decl.receiverTypeReference == null &&
                    decl.parent?.parent is KtClassOrObject
            }
        if (isAlsoSourceMember) return null
        throw KtoxUnsupportedException.forAmbiguousExtension(site, name, candidates.map { "${it.first}.$name" })
    }

    /**
     * The receiver's base type name (generics/nullability/package stripped) when statically
     * knowable: a typed local/param/member, a string/number/boolean literal, or `this`.
     */
    private fun inferredReceiverBaseType(receiverExpr: KtExpression): String? {
        val raw =
            when (receiverExpr) {
                is KtNameReferenceExpression ->
                    receiverExpr.resolveLocalVariableType(receiverExpr.getReferencedName())
                is KtStringTemplateExpression -> "String"
                is KtThisExpression -> ownerClass?.name
                is KtConstantExpression -> {
                    val text = receiverExpr.text
                    when {
                        text == "true" || text == "false" -> "Boolean"
                        text.endsWith("f") || text.endsWith("F") -> "Float"
                        text.contains('.') -> "Double"
                        text.endsWith("L") -> "Long"
                        text.toLongOrNull() != null -> "Int"
                        else -> null
                    }
                }
                else -> null
            } ?: return null
        return raw.substringBefore('<').substringBefore('?').trim().substringAfterLast('.')
    }

    override fun getReplaceReferencesMap(): Map<String, String> = fileTranspiler.replaceReferencesMap

    override fun getSourceFile(): KtFile = fileTranspiler.file

    override fun resolution(): KtoxResolution = fileTranspiler.resolution

    /**
     * JS-specific name rendering after core has resolved `@NativeName`.
     *
     * When [resolvedName] refers to a `val`/`var` member property of the enclosing class **or**
     * (non-companion) object and is not shadowed by a closer local declaration, prepends `this.`.
     * For an object method invoked via its global name (`Foo.method()`) and for a view-class
     * class method grafted onto a panel, the receiver is `this`, so a bare member reference must be
     * `this.member` rather than a bare global lookup (which would be a `ReferenceError`).
     */
    override fun transpileResolvedName(
        expression: KtNameReferenceExpression,
        resolvedName: String,
        context: TranspilerContext,
    ): String {
        if (isBareOwnerMemberReference(expression, expression.getReferencedName())) {
            return "this.$resolvedName"
        }
        // A bare reference to a COMPANION member is emitted as a `static` class field, so it must be
        // qualified `ClassName.member` — a bare identifier would be a ReferenceError at runtime.
        if (isBareCompanionMemberReference(expression, expression.getReferencedName())) {
            return "${getOwnerClass()?.name}.$resolvedName"
        }
        return resolvedName
    }

    /**
     * A bare `name = rhs` member-property assignment (init blocks and other class-body contexts)
     * must write the instance field: `this.name = rhs`. The core default is unqualified, which in
     * JS silently writes a GLOBAL and leaves the field untouched.
     */
    override fun transpileMemberPropertyAssignment(
        nativePropName: String,
        rhs: String,
        context: TranspilerContext,
    ): String = "this.$nativePropName = $rhs"

    /**
     * `@ReplaceReferencesWithLiteral` substitutes a reference with a literal **string** value
     * (e.g. an event-key constant). In JS that must be emitted as a quoted string
     * literal, not a bare identifier — `Subscribe("wd_state", …)`, not `Subscribe(wd_state, …)`.
     */
    override fun renderReplacementLiteral(literal: String): String =
        "\"" + literal.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /**
     * Returns `true` when [name] refers to a `val`/`var` member property of the enclosing class or
     * (non-companion) object and is NOT shadowed by a closer local declaration between [expression]
     * and the owner boundary.
     */
    /**
     * True if [typeName] denotes a Kotlin function type — a lambda type such as `() -> Unit` or
     * `(Int) -> String` (possibly `suspend`), or a `kotlin.FunctionN` type. Such a value is invoked
     * directly (`f()`), unlike a non-function receiver carrying a user-defined `operator fun invoke`.
     */
    private fun isFunctionTypeName(typeName: String): Boolean =
        typeName.contains("->") ||
            Regex("""^(kotlin\.)?Function\d*\b""").containsMatchIn(typeName.trim())

    private fun isBareOwnerMemberReference(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = getOwnerClass() ?: return false
        if (owner is KtObjectDeclaration && owner.isCompanion()) return false
        // In CONSTRUCTOR scope (super-call args, ctor-param defaults, property initializers,
        // init blocks) a primary-constructor PARAMETER binding shadows any same-named member —
        // including an inherited one — and must render bare (`super(name)`, not
        // `super(this.name)`, which is invalid before super() even runs).
        if (ctorParamShadows(expression, owner, name)) return false
        // Confirm `name` is a val/var property of the owner OR of a SOURCE base class in its
        // superclass chain: either declared in a body, or a `val`/`var` primary-constructor
        // parameter (equally a member property). An INHERITED property still lives on `this` —
        // a bare identifier is a ReferenceError at runtime (KTOX-ISSUES #70, the js mirror of
        // the lua subclass-read bug).
        var cls: KtClassOrObject? = owner
        val seen = mutableSetOf<KtClassOrObject>()
        var found = false
        while (cls != null && seen.add(cls)) {
            val isBodyProperty =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<KtProperty>()
                    ?.any { !it.isLocal && it.name == name } == true
            val isConstructorProperty =
                (cls as? KtClass)
                    ?.primaryConstructor
                    ?.valueParameters
                    ?.any { it.hasValOrVar() && it.name == name } == true
            if (isBodyProperty || isConstructorProperty) {
                found = true
                break
            }
            cls =
                (cls as? KtClass)
                    ?.superTypeListEntries
                    ?.filterIsInstance<org.jetbrains.kotlin.psi.KtSuperTypeCallEntry>()
                    ?.firstOrNull()
                    ?.typeReference
                    ?.text
                    ?.substringBefore("(")
                    ?.let { resolveSourceSymbol(it) as? KtClassOrObject }
        }
        if (!found) return false
        return !isShadowedByCloserLocal(expression, name)
    }

    /**
     * Whether [expression] sits in [owner]'s constructor scope — inside the super-type list,
     * an init block, the primary constructor itself (parameter defaults), or a body property's
     * INITIALIZER — where a primary-constructor parameter named [name] is the binding in scope.
     * Method and accessor bodies see members, not ctor params, so the walk stops there.
     */
    private fun ctorParamShadows(
        expression: KtNameReferenceExpression,
        owner: KtClassOrObject,
        name: String,
    ): Boolean {
        val hasParam =
            (owner as? KtClass)?.primaryConstructor?.valueParameters?.any { it.name == name } == true
        if (!hasParam) return false
        var current: PsiElement? = expression.parent
        while (current != null && current !== owner) {
            when (current) {
                is org.jetbrains.kotlin.psi.KtSuperTypeList -> return true
                is org.jetbrains.kotlin.psi.KtAnonymousInitializer -> return true
                is org.jetbrains.kotlin.psi.KtPrimaryConstructor -> return true
                is org.jetbrains.kotlin.psi.KtPropertyAccessor -> return false
                is KtProperty -> if (!current.isLocal && current.parent === owner.body) return true
                is org.jetbrains.kotlin.psi.KtNamedFunction -> return false
            }
            current = current.parent
        }
        return false
    }

    /**
     * A bare reference to a property of the enclosing class's COMPANION object (e.g. a `const val`).
     * The companion member is emitted as a `static` class field, so it must be qualified
     * `ClassName.member` — a bare identifier is a ReferenceError at runtime. Not shadowed by a closer
     * local binding.
     */
    private fun isBareCompanionMemberReference(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = getOwnerClass() as? KtClass ?: return false
        val inCompanion =
            owner.companionObjects.any { companion ->
                companion.body
                    ?.declarations
                    ?.filterIsInstance<KtProperty>()
                    ?.any { !it.isLocal && it.name == name } == true
            }
        if (!inCompanion) return false
        return !isShadowedByCloserLocal(expression, name)
    }

    /**
     * Whether a binding of [name] (local `val`/`var`, destructuring entry, function/lambda parameter,
     * local function, loop variable, or catch parameter) appears between [expression] and the
     * enclosing owner class — meaning the reference resolves to that closer local, not to a member.
     */
    private fun isShadowedByCloserLocal(
        expression: KtNameReferenceExpression,
        name: String,
    ): Boolean {
        val owner = getOwnerClass()
        var current: PsiElement? = expression.parent
        while (current != null && current !== owner) {
            when (current) {
                is KtBlockExpression -> {
                    for (stmt in current.statements) {
                        if (stmt.textOffset >= expression.textOffset) break
                        // A `val x = <init>` does not shadow references WITHIN its own initializer (`val x = x`
                        // reads the outer x), only references after it. Skip when the expression is inside stmt.
                        if (stmt is KtProperty && stmt.name == name &&
                            !stmt.textRange.contains(expression.textOffset)
                        ) {
                            return true
                        }
                        if (stmt is KtNamedFunction && stmt.name == name) return true
                        if (stmt is KtDestructuringDeclaration && stmt.entries.any { it.name == name }) return true
                    }
                }
                is KtNamedFunction -> if (current.valueParameters.any { it.name == name }) return true
                is KtFunctionLiteral -> if (current.valueParameters.any { it.name == name }) return true
                is KtForExpression -> {
                    val loop = current.loopParameter
                    if (loop?.name == name) return true
                    if (loop?.destructuringDeclaration?.entries?.any { it.name == name } == true) return true
                }
                is KtCatchClause -> if (current.catchParameter?.name == name) return true
            }
            current = current.parent
        }
        return false
    }



    override fun transpile(
        element: KtExpression,
        context: TranspilerContext,
    ) {
        writer.sourceLineHint = element.kotlinLine()

        if (element is KtBlockExpression) {
            transpileBlock(element, context)
            return
        }

        // A bare `run { … }` STATEMENT is just a scoped block: `{ … }` (let/const stay scoped).
        // The old emission called a nonexistent `run` global — a ReferenceError at runtime
        // (KTOX-ISSUES #50).
        if (element is KtCallExpression && element.isScopeFunctionCall("run") &&
            element.valueArguments.size == element.lambdaArguments.size
        ) {
            val lambda = element.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambda != null) {
                writer.beginBlock("")
                lambda.bodyExpression?.let { transpileBlock(it, context) }
                writer.endBlock()
                return
            }
        }

        when (element) {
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
        }

        val result = jsDispatch(element, context, Inline.AS_STATEMENT)
        if (result != null && result.isNotEmpty()) {
            val trimmed = result.trimEnd()
            if (trimmed.endsWith(";") || trimmed.endsWith("}")) {
                writer.line(trimmed)
            } else {
                writer.line("$trimmed;")
            }
        }
    }

    override fun asExpression(
        e: KtExpression?,
        context: TranspilerContext,
    ): String {
        if (e == null) return transpileNull()
        return jsDispatch(e, context, Inline.AS_EXPRESSION) ?: ""
    }

    private fun jsDispatch(
        e: KtExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String? =
        when (e) {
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
            is KtNamedFunction -> transpileAnonymousFunction(e, context)
            is KtCallableReferenceExpression -> transpileCallableReference(e, context)
            // Core's shared lowering: `Foo::class` IS the class reference (no runtime KClass).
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
            else -> transpileOther(e, context)
        }

    // ─── Implicit return ──────────────────────────────────────────────────────

    override fun transpileImplicitReturnValueExpression(
        expression: KtExpression,
        context: TranspilerContext,
    ) {
        val result = asExpression(expression, context)
        writer.line("return $result;")
    }

    // ─── Statement-only constructs ────────────────────────────────────────────

    override fun transpileLocalProperty(
        property: KtProperty,
        context: TranspilerContext,
    ) {
        val name = property.name ?: return
        val keyword = if (property.isVar) "let" else "const"
        val init = property.initializer
        // `val y = x ?: return` (elvis with a return/throw/break/continue RHS): the RHS is a statement,
        // not a value, so bind the value then guard — the IIFE fallback only works for `throw`.
        val elvisJump = init?.asElvisWithJump()
        if (elvisJump != null) {
            val (lhs, jump) = elvisJump
            writer.line("$keyword $name = ${asExpression(lhs, context)};")
            writer.beginBlock("if ($name == null)")
            transpile(jump, context)
            writer.endBlock()
            return
        }
        if (init != null) {
            writer.line("$keyword $name = ${asExpression(init, context)};")
        } else {
            // A deferred `val x: T` (assigned later in each branch) has no JS `const` form —
            // `const x;` is a SyntaxError (const requires an initializer). KTOX-ISSUES #24.
            writer.line("let $name;")
        }
    }

    /**
     * Lowers `lhs ?: <jump>` (elvis with a return/break/continue/throw RHS) in statement position to a
     * JS null-guard, since the jump is a statement and cannot be the branch of the elvis expression
     * (a `return` inside the elvis IIFE would return from the arrow, not the enclosing function).
     */
    override fun tryTranspileJumpElvisStatement(
        element: KtExpression,
        context: TranspilerContext,
    ): Boolean {
        val parts = element.asElvisWithJump() ?: return false
        val (lhs, jump) = parts
        writer.beginBlock("if (${asExpression(lhs, context)} == null)")
        transpile(jump, context)
        writer.endBlock()
        return true
    }

    override fun transpileDestructuringDeclaration(
        declaration: KtDestructuringDeclaration,
        context: TranspilerContext,
    ) {
        val keyword = if (declaration.isVar) "let" else "const"
        var underscoreIdx = 0
        val names =
            declaration.entries.joinToString(", ") { entry ->
                val name = entry.name
                if (name == null || name == "_") "__ktox_u${++underscoreIdx}" else name
            }
        val rhs = declaration.initializer?.let { asExpression(it, context) } ?: ""
        writer.line("$keyword [$names] = $rhs;")
    }

    override fun transpileWhile(
        expression: KtWhileExpression,
        context: TranspilerContext,
    ) {
        val cond = asExpression(expression.condition ?: return, context)
        writer.beginBlock("while ($cond)")
        val body = expression.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        writer.endBlock()
    }

    override fun transpileDoWhile(
        expression: KtDoWhileExpression,
        context: TranspilerContext,
    ) {
        writer.beginBlock("do")
        val body = expression.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        val cond = asExpression(expression.condition ?: return, context)
        writer.endBlock("while ($cond);")
    }

    override fun transpileFor(
        expression: KtForExpression,
        context: TranspilerContext,
    ) {
        val loopParam = expression.loopParameter
        val destructuring = expression.destructuringDeclaration
        val range = expression.loopRange ?: return

        val loopVar =
            when {
                destructuring != null -> {
                    val names =
                        destructuring.entries
                            .mapIndexed { i, entry -> jsParamName(entry.name, i) }
                            .joinToString(", ")
                    "[$names]"
                }

                else -> {
                    loopParam?.name ?: loopParam?.text ?: "_"
                }
            }

        if (range is KtBinaryExpression) {
            val opRef = range.operationReference.text
            when {
                range.operationToken == KtTokens.RANGE || opRef == "rangeTo" -> {
                    val start = asExpression(range.left, context)
                    val end = asExpression(range.right, context)
                    writer.beginBlock("for (let $loopVar = $start; $loopVar <= $end; $loopVar++)")
                }

                opRef == "until" -> {
                    val start = asExpression(range.left, context)
                    val end = asExpression(range.right, context)
                    writer.beginBlock("for (let $loopVar = $start; $loopVar < $end; $loopVar++)")
                }

                opRef == "downTo" -> {
                    val start = asExpression(range.left, context)
                    val end = asExpression(range.right, context)
                    writer.beginBlock("for (let $loopVar = $start; $loopVar >= $end; $loopVar--)")
                }

                else -> {
                    val rangeExpr = asExpression(range, context)
                    writer.beginBlock("for (const $loopVar of $rangeExpr)")
                }
            }
        } else {
            val rangeExpr = asExpression(range, context)
            writer.beginBlock("for (const $loopVar of $rangeExpr)")
        }

        val body = expression.body
        if (body is KtBlockExpression) {
            transpileBlock(body, context)
        } else if (body != null) {
            transpile(body, context)
        }
        writer.endBlock()
    }

    override fun transpileBreak(
        expression: KtBreakExpression,
        context: TranspilerContext,
    ) {
        writer.line("break;")
    }

    override fun transpileContinue(
        expression: KtContinueExpression,
        context: TranspilerContext,
    ) {
        writer.line("continue;")
    }

    override fun transpileTry(
        expression: KtTryExpression,
        context: TranspilerContext,
    ) {
        val finallyBlock = expression.finallyBlock
        val hasCatches = expression.catchClauses.isNotEmpty()

        if (hasCatches) {
            writer.beginBlock("try")
            transpileBlock(expression.tryBlock, context)
            writer.endBlock()
            // JS only supports a single catch clause; combine multiple Kotlin catches into one.
            val firstParam =
                expression.catchClauses
                    .firstOrNull()
                    ?.catchParameter
                    ?.name ?: "e"
            if (expression.catchClauses.size == 1) {
                writer.beginBlock("catch ($firstParam)")
                expression.catchClauses
                    .first()
                    .catchBody
                    ?.let { transpile(it, context) }
                writer.endBlock()
            } else {
                // Multiple catch clauses: emit as instanceof checks inside a single catch block.
                writer.beginBlock("catch (__e)")
                var first = true
                for (clause in expression.catchClauses) {
                    val paramName = clause.catchParameter?.name ?: "e"
                    // Kotlin stdlib exception types have no JS runtime class — they match the
                    // platform Error (custom classes extend it, JsClassTranspiler).
                    val rawType =
                        clause.catchParameter
                            ?.typeReference
                            ?.text
                            ?.substringBefore('<')
                            ?.trimEnd('?')
                            ?.trim() ?: "Error"
                    val typeName = if (rawType in KOTLIN_EXCEPTION_TYPES) "Error" else rawType
                    val keyword = if (first) "if" else "else if"
                    writer.beginBlock("$keyword (__e instanceof $typeName)")
                    writer.line("const $paramName = __e;")
                    clause.catchBody?.let { transpile(it, context) }
                    writer.endBlock()
                    first = false
                }
                writer.beginBlock("else")
                writer.line("throw __e;")
                writer.endBlock()
                writer.endBlock()
            }
        } else {
            transpileBlock(expression.tryBlock, context)
        }

        if (finallyBlock != null) {
            writer.beginBlock("finally")
            transpile(finallyBlock.finalExpression, context)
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

    // ─── Expression methods ───────────────────────────────────────────────────

    override fun transpileNull(): String = "null"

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
        return "(..._args) => $thisRef.$name(..._args)"
    }

    /**
     * Detached `Owner.method` loses `this` when the callback fires (Subscribe invokes it
     * bare, so `this.member` inside the method reads undefined) — call through the owner.
     */
    override fun transpileObjectMemberCallableReference(
        e: KtCallableReferenceExpression,
        ownerName: String,
        name: String,
        context: TranspilerContext,
    ): String = "(..._args) => $ownerName.$name(..._args)"

    override fun transpileExplicitReceiverCallableReference(
        e: KtCallableReferenceExpression,
        receiver: String,
        name: String,
        context: TranspilerContext,
    ): String =
        extensionReferenceFreeName(e, name)
            ?.let { "(..._args) => $it($receiver, ..._args)" }
            ?: "(..._args) => $receiver.$name(..._args)"

    /**
     * `Type::extension` — the free face ALREADY takes the receiver first, so the unbound reference
     * is exactly it. Everything else keeps core's loud rejection: JS has no unbound member form.
     */
    override fun transpileUnboundMemberCallableReference(
        e: KtCallableReferenceExpression,
        name: String,
        context: TranspilerContext,
    ): String =
        extensionReferenceFreeName(e, name)
            ?.let { "(recv, ..._args) => $it(recv, ..._args)" }
            ?: super.transpileUnboundMemberCallableReference(e, name, context)

    /**
     * The scoped free-function name a `::` reference routes to, or null when the reference names a
     * MEMBER and the plain method expansion is right.
     *
     * The reference twin of [renderExtensionSelectorCall]. A reference carries no arguments, so the
     * name-keyed routing there has nothing to classify with and the expansion took the member every
     * time — calling a method the object does not have (#213). CORE stamps which callable the
     * frontend bound; this only has to name what was emitted for it.
     */
    private fun extensionReferenceFreeName(
        e: KtCallableReferenceExpression,
        name: String,
    ): String? {
        val receiverFqn = e.referenceExtensionReceiverFqn() ?: return null
        fileTranspiler.extensionFunctions[name]?.let { return it }
        val candidates = fileTranspiler.ambiguousExtensionFunctions[name] ?: return null
        val receiverSimple = receiverFqn.substringAfterLast('.')
        return candidates
            .filter { it.first == receiverSimple }
            .distinct()
            .singleOrNull()
            ?.second
    }

    override fun transpileConstant(
        constantExpression: KtConstantExpression,
        context: TranspilerContext,
    ): String {
        if (constantExpression.text == "null") return "null"
        // Digit separators are stripped rather than passed through: ES2021 accepts them, but
        // panorama's engine is not ES2021, and a separator carries no value to lose.
        return when (constantExpression.elementType) {
            KtNodeTypes.INTEGER_CONSTANT ->
                constantExpression.text.replace("_", "").replace(Regex("[uUlL]+$"), "")
            KtNodeTypes.FLOAT_CONSTANT -> constantExpression.text.replace("_", "").trimEnd('f', 'F')
            KtTokens.NULL_KEYWORD -> "null"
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

        // Detect whether we need template literals (for interpolations)
        val hasInterpolations =
            stringTemplate.entries.any { entry ->
                entry is KtSimpleNameStringTemplateEntry || entry is KtBlockStringTemplateEntry
            }

        if (!hasInterpolations) {
            // Plain string — use regular double-quoted string
            val parts =
                stringTemplate.entries.joinToString("") { entry ->
                    when (entry) {
                        is KtLiteralStringTemplateEntry -> {
                            entry.text
                                .replace("\\", "\\\\")
                                .replace("\"", "\\\"")
                        }

                        is KtEscapeStringTemplateEntry -> {
                            entry.text
                        }

                        else -> {
                            entry.text
                        }
                    }
                }
            return "\"$parts\""
        }

        // Template literal
        val parts =
            stringTemplate.entries.joinToString("") { entry ->
                when (entry) {
                    is KtLiteralStringTemplateEntry -> {
                        entry.text
                            .replace("\\", "\\\\")
                            .replace("`", "\\`")
                            .replace("\$", "\\\$")
                    }

                    is KtEscapeStringTemplateEntry -> {
                        entry.text
                    }

                    is KtSimpleNameStringTemplateEntry -> {
                        "\${${entry.expression?.let { asExpression(it, context) } ?: ""}}"
                    }

                    is KtBlockStringTemplateEntry -> {
                        "\${${entry.expression?.let { asExpression(it, context) } ?: ""}}"
                    }

                    else -> {
                        entry.text
                    }
                }
            }
        return "`$parts`"
    }

    override fun transpileThis(
        e: KtThisExpression,
        context: TranspilerContext,
    ): String =
        // `x.apply { }` rebinds `this` to the IIFE's `self` binding (#104). The js
        // receiver-`run`/`with` emissions do not bind a receiver at all (pre-existing
        // gap) — `this` keeps its enclosing meaning there.
        if (e.rebindingScopeCall()?.first == "apply") "self" else (receiverAlias ?: "this")

    override fun transpileParenthesized(
        e: KtParenthesizedExpression,
        context: TranspilerContext,
    ): String {
        val inner = e.expression ?: return "()"
        return "(${asExpression(inner, context)})"
    }

    override fun transpileObjectLiteral(
        e: KtObjectLiteralExpression,
        context: TranspilerContext,
    ): String {
        // Construct an anonymous object that implements an interface as a JS object literal. Each
        // initialised property becomes a `key: value` entry; the key (honoring @NativeName from the
        // overridden interface member, e.g. `override var orderType` → `OrderType`) is resolved by
        // core's objectLiteralPropertyKey, so JS and Lua agree on keys. Function members become
        // method-shorthand entries (`name(params) { … }`), matching the Lua target.
        val body = e.objectDeclaration.body
        val members = mutableListOf<String>()
        body?.properties.orEmpty().forEach { prop ->
            val initializer = prop.initializer ?: return@forEach
            members.add("${objectLiteralPropertyKey(prop, e)}: ${asExpression(initializer, context)}")
        }
        body?.functions.orEmpty().forEach { fn ->
            // Abstract overrides (no body) have no runtime representation — skip them.
            if (fn.bodyExpression == null) return@forEach
            members.add(transpileObjectLiteralMethod(fn, context))
        }

        return if (members.isEmpty()) "{}" else "{ ${members.joinToString(", ")} }"
    }

    /** Renders an object-literal function member as a JS method shorthand `name(params) { body }`. */
    private fun transpileObjectLiteralMethod(
        fn: org.jetbrains.kotlin.psi.KtNamedFunction,
        context: TranspilerContext,
    ): String {
        val name = fn.name ?: "_"
        val params = fn.valueParameters.mapIndexed { i, p -> jsParamName(p.name, i) }.joinToString(", ")
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val blockBody = fn.bodyBlockExpression
        if (blockBody != null) {
            blockBody.statements.forEach { innerExpr.transpile(it, innerCtx) }
        } else {
            fn.bodyExpression?.let { innerWriter.line("return ${innerExpr.asExpression(it, innerCtx)};") }
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "$name($params) {\n$innerWriter$closingIndent}"
    }

    override fun transpileReturn(
        e: KtReturnExpression,
        context: TranspilerContext,
    ): String {
        val returned = e.returnedExpression
        return if (returned != null) "return ${asExpression(returned, context)}" else "return"
    }

    override fun transpileThrow(
        e: KtThrowExpression,
        context: TranspilerContext,
    ): String {
        val thrown = e.thrownExpression
        return if (thrown != null) "throw ${asExpression(thrown, context)}" else "throw new Error()"
    }

    override fun transpileBinaryWithTypeRHS(
        e: KtBinaryExpressionWithTypeRHS,
        context: TranspilerContext,
    ): String {
        val left = asExpression(e.left, context)
        // CORE classified the cast: `as?` has RUNTIME semantics (null on mismatch,
        // KTOX-ISSUES #10) — a primitive kind renders a typeof guard, a source class an
        // instanceof guard. Erased targets (and every plain `as`) keep the type-only cast.
        // SAFE_CAST_INTERFACE is deliberately NOT consumed (#176): a js class records no
        // interface membership, so `instanceof` an interface would be false for every value.
        e.getUserData(KtoxLoweringPass.SAFE_CAST_PRIMITIVE)?.let { kind ->
            return "((__v) => typeof __v === \"$kind\" ? __v : null)($left)"
        }
        e.getUserData(KtoxLoweringPass.SAFE_CAST_CLASS)?.let { cls ->
            return "((__v) => __v instanceof $cls ? __v : null)($left)"
        }
        return left
    }

    override fun transpileAnnotated(
        e: KtAnnotatedExpression,
        context: TranspilerContext,
    ): String = e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileLabeled(
        e: KtLabeledExpression,
        context: TranspilerContext,
    ): String = e.baseExpression?.let { asExpression(it, context) } ?: ""

    override fun transpileIs(
        e: KtIsExpression,
        context: TranspilerContext,
    ): String {
        val expr = asExpression(e.leftHandSide, context)
        val neg = if (e.isNegated) "!" else ""
        return "$neg${jsIsCheck(expr, e.typeReference?.text ?: "Object")}"
    }

    /**
     * The JS runtime check proving `operand is <rawType>` — ONE implementation for both `is`
     * expressions and `when` is-branches. Primitives and VALUE CLASSES (which erase to their
     * underlying value) discriminate by typeof — `instanceof Int` / `instanceof Item`
     * reference classes with no runtime representation (#132 sealed unions).
     */
    fun jsIsCheck(operand: String, rawType: String): String {
        val type = rawType.substringBefore('<').trimEnd('?').trim()
        val typeofName = KOTLIN_TYPE_TO_JS_TYPEOF[type] ?: valueClassUnderlyingJsTypeof(type)
        if (typeofName != null) return "(typeof $operand === \"$typeofName\")"
        if (type == "List" || type == "MutableList" || type == "Array") {
            return "Array.isArray($operand)"
        }
        return "($operand instanceof $type)"
    }

    /**
     * The JS typeof of a SOURCE value class's single underlying property, or null when
     * [typeName] is not a resolvable source value class (#132 sealed unions).
     */
    private fun valueClassUnderlyingJsTypeof(typeName: String): String? {
        val cls =
            fileTranspiler
                .resolveSymbols(typeName)
                .filterIsInstance<org.jetbrains.kotlin.psi.KtClass>()
                .firstOrNull() ?: return null
        if (!cls.hasModifier(org.jetbrains.kotlin.lexer.KtTokens.VALUE_KEYWORD)) return null
        val underlying =
            cls.primaryConstructor
                ?.valueParameters
                ?.singleOrNull()
                ?.typeReference
                ?.text
                ?.substringBefore('<')
                ?.trimEnd('?')
                ?.trim() ?: return null
        return KOTLIN_TYPE_TO_JS_TYPEOF[underlying]
    }

    override fun transpileCollectionLiteral(
        e: KtCollectionLiteralExpression,
        context: TranspilerContext,
    ): String {
        val items = e.getInnerExpressions().joinToString(", ") { asExpression(it, context) }
        return "[$items]"
    }

    override fun transpileBlockExpression(
        e: KtBlockExpression,
        context: TranspilerContext,
    ): String {
        // Body is one level deeper; closing brace aligns with the opening expression.
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val stmts = e.statements
        stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
        stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "(() => {\n$innerWriter$closingIndent})()"
    }

    override fun transpileIf(
        e: KtIfExpression,
        context: TranspilerContext,
        inline: Inline,
    ): String {
        val cond = asExpression(e.condition ?: return "/* if */", context)

        if (!inline.value) {
            // Expression context: ternary
            val thenExpr = e.then?.let { asExpression(it, context) } ?: "undefined"
            val elseExpr = e.`else`?.let { asExpression(it, context) } ?: "undefined"
            return "($cond ? $thenExpr : $elseExpr)"
        }

        writeIfChain(e, context, "if")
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
            writeIfChain(elseExpr, context, "else if")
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

    override fun transpileLambda(
        e: KtLambdaExpression,
        context: TranspilerContext,
    ): String {
        val explicitParams = e.valueParameters
        val params =
            if (explicitParams.isNotEmpty()) {
                explicitParams.mapIndexed { i, p -> jsParamName(p.name, i) }.joinToString(", ")
            } else if (e.bodyExpression?.text?.contains(Regex("\\bit\\b")) == true) {
                "it"
            } else {
                ""
            }

        // Body is one level deeper; closing brace aligns with the opening expression so that
        // embedded lambdas format correctly when placed inside a writer.line(...) call
        // (which only indents the first line of a multi-line string).
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val body = e.bodyExpression
        if (body != null) {
            val stmts = body.statements
            stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
            stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "($params) => {\n$innerWriter$closingIndent}"
    }

    /**
     * Transpiles an anonymous function expression — `fun(a, b) { … }` or `fun(a) = expr` — to a JS arrow
     * function (arrow so it captures the enclosing `this`, like a lambda). Unlike a lambda, an anonymous
     * function does NOT implicitly return its last statement: a block body relies on explicit `return`s,
     * while an expression body (`= expr`) returns its value.
     */
    override fun transpileAnonymousFunction(
        e: KtNamedFunction,
        context: TranspilerContext,
    ): String {
        val params = e.valueParameters.mapIndexed { i, p -> jsParamName(p.name, i) }.joinToString(", ")
        val innerWriter = writer.createInnerWriter().also { it.indent() }
        val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
        val innerCtx = context.makeInner(innerWriter, innerExpr)
        val blockBody = e.bodyBlockExpression
        if (blockBody != null) {
            blockBody.statements.forEach { innerExpr.transpile(it, innerCtx) }
        } else {
            e.bodyExpression?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
        }
        val closingIndent = writer.indentOf(writer.currentIndent)
        return "($params) => {\n$innerWriter$closingIndent}"
    }

    override fun transpileArrayAccess(
        e: KtArrayAccessExpression,
        context: TranspilerContext,
    ): String {
        val array = asExpression(e.arrayExpression, context)
        // Check whether the `get` operator has a @NativeName annotation, e.g. Panel.get →
        // @NativeName("FindChild").  If so, emit a direct method call on the receiver instead
        // of the plain bracket syntax, so that `panel["id"]` becomes `panel.FindChild("id")`
        // in the inline-script JS output.
        //
        // Guard: only apply when the receiver type can be concretely determined so that
        // plain array / list accesses (e.g. `parts[1]`) are not accidentally matched against
        // a same-file extension `get` whose receiver type is different.
        val receiverType = e.resolveArrayReceiverType(getOwnerClass())
        if (receiverType != null) {
            // Resolve the `get` operator's @NativeName against the *already-resolved* receiver
            // type. resolveArrayReceiverType handles imported top-level vals (e.g.
            // a global engine object), so overloaded `get` extensions are disambiguated by
            // receiver — DollarStatic?.get → FindChildInContext vs Panel?.get → FindChild —
            // rather than picked arbitrarily by re-deriving the receiver from the expression.
            val lookupReceiver =
                if (receiverType == "this") getOwnerClass()?.name ?: receiverType else receiverType.trimEnd('?')
            val nativeName = resolveNativeName("get", lookupReceiver)
            if (nativeName != null && nativeName != "get") {
                val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
                // For nullable receiver types, use null-safe or ternary access based on the flag.
                return if (receiverType.endsWith("?")) {
                    if (fileTranspiler.useOptionalChaining) {
                        "$array?.$nativeName($args)"
                    } else {
                        "($array != null ? $array.$nativeName($args) : null)"
                    }
                } else {
                    "$array.$nativeName($args)"
                }
            }

            // No @NativeName, but the receiver may define a user `operator get` extension
            // (e.g. `operator fun DollarStatic?.get(id)`).  A custom Kotlin `get` is a function
            // call, NOT a JS `[]` index, so route to the scoped free function the library emits
            // (`DollarStatic_N_ext_get(receiver, id)`) — mirroring how `operator invoke` is
            // lowered.  Guarded by classpath evidence that the extension actually exists, so
            // plain array / list / map / string indexing still falls through to bracket access.
            if (hasExtensionFunction(lookupReceiver, "get")) {
                val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
                val jsName = JsFileTranspiler.scopedExtensionFunctionName(lookupReceiver, "get")
                return "$jsName($array, $args)"
            }
        }
        // Kotlin Map read `m[k]`: the runtime container is a real JS `Map` — bracket access is
        // a PROPERTY read (silently undefined), so the Map API must be emitted instead. Stores
        // (`m[k] = v`) are rewritten by transpileIndexedAssignment.
        if (receiverIsMapOrSet(e.arrayExpression)) {
            val args = e.indexExpressions.joinToString(", ") { asExpression(it, context) }
            return "$array.get($args)"
        }
        val indices = e.indexExpressions.joinToString("][") { asExpression(it, context) }
        return "$array[$indices]"
    }

    override fun transpileIndexedAssignment(
        lhs: KtArrayAccessExpression,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String? {
        // A bracket write on a real JS `Map` is a property write — the entry is silently lost.
        if (!receiverIsMapOrSet(lhs.arrayExpression)) return null
        val receiver = asExpression(lhs.arrayExpression, context)
        val key = lhs.indexExpressions.joinToString(", ") { asExpression(it, context) }
        return "$receiver.set($key, ${asExpression(rhs, context)})"
    }

    override fun transpileDotFallback(
        e: KtDotQualifiedExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(e.receiverExpression, context)
        val selector = e.selectorExpression
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // kotlin.random.Random -> Math.random forms (import-gated) - parity with
                // ktox-lua's ktox_random. Arrow-IIFE where a parameter is used twice so
                // side-effecting arguments evaluate exactly once (#110's lesson).
                if (fileTranspiler.usesKotlinRandom &&
                    (e.receiverExpression as? KtNameReferenceExpression)?.getReferencedName() == "Random"
                ) {
                    transpileKotlinRandomCall(funcName, selector, context)?.let { return it }
                }
                renderExtensionSelectorCall(receiver, funcName, selector, context, e.receiverExpression)
                    ?: transpileDotCall(receiver, funcName, selector, context, e.receiverExpression)
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                transpileDotProperty(receiver, propName, e.receiverExpression, e.isStdlibEligibleMember())
            }

            else -> {
                "$receiver.${selector?.text ?: ""}"
            }
        }
    }

    /**
     * Renders a selector CALL whose callee is an EXTENSION as the free call the extension emits
     * (`Receiver_N_ext_name(receiver, args)`), or null when the callee is not extension-routed and
     * the caller's own [transpileDotCall] rendering applies.
     *
     * SHARED by the plain-dot fallback and the safe-call fallback. The safe path used to delegate
     * straight to [transpileDotCall] — one level BELOW this routing — so `panel?.someExtension()`
     * emitted `panel.someExtension()`, a TypeError, while the direct call emitted the free face
     * (#184; the lua emitter had the identical hole in its temp-chain renderer).
     */
    private fun renderExtensionSelectorCall(
        receiver: String,
        funcName: String,
        selector: KtCallExpression,
        context: TranspilerContext,
        receiverExpr: KtExpression,
    ): String? {
        // The maps below are keyed by NAME, so ANY extension of that name in the module claims the
        // call — including one the compiler never resolved to. A class member sitting beside a
        // same-named extension was routed into the extension's free face, receiver and all (#210).
        // The frontend already picked; when it says MEMBER, this rendering does not apply.
        if (selector.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.isExtension == false) return null
        fun freeCall(jsName: String): String {
            val args = buildCallArgList(selector, context)
            return if (args.isEmpty()) "$jsName($receiver)" else "$jsName($receiver, $args)"
        }
        fileTranspiler.extensionFunctions[funcName]?.let { return freeCall(it) }
        // Same name visible on several receiver types → pick by the receiver's inferred
        // type (KTOX-ISSUES #16).
        val candidates = fileTranspiler.ambiguousExtensionFunctions[funcName] ?: return null
        return resolveAmbiguousExtensionName(funcName, candidates, receiverExpr, selector)?.let { freeCall(it) }
    }

    /**
     * `Random.<fn>(...)` (kotlin.random.Random.Default) as a plain Math.random expression,
     * or null when the member has no JS mapping (falls through to the normal dot call and
     * fails loudly downstream). Seeded `Random(seed)` instances are not supported in JS.
     */
    private fun transpileKotlinRandomCall(
        funcName: String,
        call: KtCallExpression,
        context: TranspilerContext,
    ): String? {
        val args = call.valueArguments.mapNotNull { it.getArgumentExpression()?.let { a -> asExpression(a, context) } }
        return when (funcName) {
            "nextInt" ->
                when (args.size) {
                    0 -> "(Math.floor(Math.random() * 4294967296) - 2147483648)"
                    1 -> "Math.floor(Math.random() * (${args[0]}))"
                    else -> "((from, until) => from + Math.floor(Math.random() * (until - from)))(${args[0]}, ${args[1]})"
                }
            "nextDouble", "nextFloat" ->
                when (args.size) {
                    0 -> "Math.random()"
                    1 -> "(Math.random() * (${args[0]}))"
                    else -> "((from, until) => from + Math.random() * (until - from))(${args[0]}, ${args[1]})"
                }
            "nextBoolean" -> "(Math.random() < 0.5)"
            else -> null
        }
    }

    override fun transpileSafeDotFallback(
        e: KtSafeQualifiedExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(e.receiverExpression, context)
        val selector = e.selectorExpression
        return when (selector) {
            is KtCallExpression -> {
                val funcName = selector.calleeExpression?.text ?: return receiver
                // ONE selector-rendering path (#140): the selector of a safe call renders exactly
                // as the plain-dot fallback renders it — [renderExtensionSelectorCall] for an
                // extension callee, else [transpileDotCall] (stdlib lowerings, scope-function
                // inlining, plain core-renamed member calls) — wrapped in the null guard. Keeping a
                // SECOND raw path here meant safe-called stdlib kept its Kotlin name
                // (`units?.forEachIndexed` was a TypeError, with the Kotlin (index, element) param
                // order). #140 delegated to transpileDotCall, one level BELOW the extension routing,
                // so a safe-called extension still emitted method dispatch on the receiver (#184).
                renderExtensionSelectorCall(receiver, funcName, selector, context, e.receiverExpression)
                    ?.let { return "($receiver != null ? $it : null)" }
                val innerWriter = writer.createInnerWriter().also { it.indent() }
                val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
                val innerCtx = context.makeInner(innerWriter, innerExpr)
                val rendered =
                    innerExpr.transpileDotCall(receiver, funcName, selector, innerCtx, e.receiverExpression)
                val statements = "$innerWriter"
                when {
                    statements.isNotBlank() -> {
                        // A statement-form lowering (add/remove/clear/…): the guard must cover
                        // the statements too — render as a guarded IIFE.
                        val indent = writer.indentOf(writer.currentIndent)
                        val tail = if (rendered.isEmpty()) "" else "$indent    return $rendered;\n"
                        "($receiver != null ? (() => {\n$statements$tail$indent})() : null)"
                    }
                    fileTranspiler.useOptionalChaining && rendered.startsWith("$receiver.") ->
                        "$receiver?.${rendered.removePrefix("$receiver.")}"
                    else -> "($receiver != null ? $rendered : null)"
                }
            }

            is KtNameReferenceExpression -> {
                val propName = selector.getReferencedName()
                val resolved = transpileDotProperty(receiver, propName, e.receiverExpression)
                val prefix = "$receiver."
                if (!resolved.startsWith(prefix)) {
                    // The lowering produced a NON-member form (an enum sidecar lookup, a Math.*
                    // wrap, an Array.from) — guard it whole. The old "defensive" fallback here
                    // re-emitted the raw member instead, silently UNDOING the lowering on every
                    // safe call: `Prestige.of(t)?.name` kept `.name` while the plain-dot form got
                    // the sidecar, and the two forms of one expression disagreed at runtime.
                    "($receiver != null ? $resolved : null)"
                } else {
                    val memberPart = resolved.removePrefix(prefix)
                    if (fileTranspiler.useOptionalChaining) {
                        "$receiver?.$memberPart"
                    } else {
                        "($receiver != null ? $receiver.$memberPart : null)"
                    }
                }
            }

            else -> {
                val sel = selector?.text ?: ""
                if (fileTranspiler.useOptionalChaining) {
                    "$receiver?.$sel"
                } else {
                    "($receiver != null ? $receiver.$sel : null)"
                }
            }
        }
    }

    /**
     * Renders a qualified property getter call for JavaScript.
     * Called by core when @NativeName resolves to a function-call getter.
     */
    override fun transpileQualifiedPropertyRead(
        qualified: KtQualifiedExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val member = "${access.name}()"
        return if (qualified is KtSafeQualifiedExpression) {
            if (fileTranspiler.useOptionalChaining) {
                "$receiver?.$member"
            } else {
                "($receiver != null ? $receiver.$member : null)"
            }
        } else {
            "$receiver.$member"
        }
    }

    /**
     * Handles method calls on a receiver — maps Kotlin stdlib methods to their JS equivalents.
     */
    private fun transpileDotCall(
        receiver: String,
        funcName: String,
        call: KtCallExpression,
        context: TranspilerContext,
        receiverExpr: KtExpression? = null,
    ): String {
        // kotlin.math receiver EXTENSIONS (import-gated, parity with ktox-lua's
        // extFnMappings): x.pow(y) -> Math.pow(x, y), x.roundToInt() -> Math.round(x).
        if (fileTranspiler.usesKotlinMath) {
            when (funcName) {
                "pow" ->
                    call.valueArguments.firstOrNull()?.getArgumentExpression()?.let { exp ->
                        return "Math.pow($receiver, ${asExpression(exp, context)})"
                    }
                "roundToInt", "roundToLong" -> if (call.valueArguments.isEmpty()) return "Math.round($receiver)"
            }
        }
        // Individual-argument transpile for lowerings that place args in distinct slots. NEVER
        // split the joined `args` string on commas - an argument containing a call with its own
        // commas (e.g. `parseInt(x, 10)` from a nested .toInt()) shatters into fragments.
        fun argAt(
            index: Int,
            fallback: String,
        ): String =
            call.valueArguments
                .getOrNull(index)
                ?.getArgumentExpression()
                ?.let { asExpression(it, context) }
                ?: fallback

        /**
         * The argument occupying stdlib parameter [paramName], or null when the call site omitted it
         * (leaving Kotlin's default to the lowering). Read BY NAME first, then as the [index]-th
         * argument the call site did not name — `s.substringBefore(missingDelimiterValue = "?",
         * delimiter = "_")` is legal Kotlin, and a purely positional read would swap the two.
         */
        fun paramArg(
            paramName: String,
            index: Int,
        ): String? {
            call.valueArguments
                .firstOrNull { it.getArgumentName()?.asName?.identifier == paramName }
                ?.getArgumentExpression()
                ?.let { return asExpression(it, context) }
            return call.valueArguments
                .filter { it.getArgumentName() == null }
                .getOrNull(index)
                ?.getArgumentExpression()
                ?.let { asExpression(it, context) }
        }
        val trailingLambda =
            call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: call.valueArguments
                    .lastOrNull()
                    ?.takeIf { it.getArgumentExpression() is KtLambdaExpression }
                    ?.let { it.getArgumentExpression() as KtLambdaExpression }
        val regularArgs =
            call.valueArguments.filter {
                it.getArgumentExpression() !is KtLambdaExpression
            }
        val args =
            regularArgs.joinToString(", ") {
                it.getArgumentExpression()?.let { arg -> asExpression(arg, context) } ?: ""
            }
        // True when the call site passes a callable reference or a plain function value as
        // a positional (non-lambda) argument — e.g. `all(::isCute)` or `filter(Cat::isCute)`.
        val hasFuncArg: Boolean = trailingLambda == null && regularArgs.isNotEmpty()

        fun lambdaStr(
            paramOverride: String? = null,
            implicitReturn: Boolean = false,
            jsParamsOverride: String? = null,
        ): String {
            if (trailingLambda == null) return ""
            val params = trailingLambda.valueParameters
            val jsParams =
                jsParamsOverride ?: when {
                    params.isNotEmpty() -> params.mapIndexed { i, p -> jsParamName(p.name, i) }.joinToString(", ")
                    paramOverride != null -> paramOverride
                    trailingLambda.bodyExpression?.text?.contains(Regex("\\bit\\b")) == true -> "it"
                    else -> ""
                }
            val innerWriter = writer.createInnerWriter().also { it.indent() }
            val innerExpr = JsExpressionTranspiler(innerWriter, ownerClass, fileTranspiler, receiverAlias)
            val innerCtx = context.makeInner(innerWriter, innerExpr)
            if (implicitReturn) {
                val stmts = trailingLambda.bodyExpression?.statements ?: emptyList()
                stmts.dropLast(1).forEach { innerExpr.transpile(it, innerCtx) }
                stmts.lastOrNull()?.let { innerExpr.transpileStatementAsImplicitReturn(it, innerCtx) }
            } else {
                trailingLambda.bodyExpression?.let { innerExpr.transpileBlock(it, innerCtx) }
            }
            return "($jsParams) => {\n$innerWriter${writer.indentOf(writer.currentIndent)}}"
        }

        /**
         * Returns the predicate/mapper expression for higher-order functions.
         *
         * When the call has a trailing lambda (most common Kotlin style), renders it as
         * an arrow-function via [lambdaStr].  When the argument is a callable reference
         * or a plain function value ([hasFuncArg] is true, e.g. `all(::isCute)`), returns
         * the already-transpiled [args] string directly — e.g. `Cat.isCute`.
         * This ensures that constructs like `sequenceOf(Cat()).all(::isCute)` correctly
         * emit `KtoxSequence.of([new Cat()]).every(Cat.isCute)` rather than `.every()`.
         *
         * Note: [implicitReturn] only applies to trailing-lambda path; it has no effect
         * when [hasFuncArg] is true (callable ref is passed through as-is).
         */
        fun funcExpr(
            paramOverride: String? = "it",
            implicitReturn: Boolean = true,
        ): String = if (trailingLambda != null) lambdaStr(paramOverride, implicitReturn) else args

        // JS param list for the *Indexed family. Kotlin's lambda is `(index, element)`, but a JS
        // Array callback (forEach/map) passes `(element, index)` — so the emitted arrow lists the
        // element name FIRST and the index name SECOND, binding each Kotlin param to the JS slot
        // that actually carries its value.
        fun indexedJsParams(): String {
            val params = trailingLambda?.valueParameters ?: emptyList()
            val indexName = params.getOrNull(0)?.let { jsParamName(it.name, 0) } ?: "__i"
            val elementName = params.getOrNull(1)?.let { jsParamName(it.name, 1) } ?: "__e"
            return "$elementName, $indexName"
        }

        // The plain method call — the `else` of the stdlib `when`, and the ONLY path when core
        // classified this call as NOT stdlib-eligible (a user symbol claims the name).
        fun plainDotCall(): String {
            // The FINAL callee name, already resolved by CORE and passed in (null only when this
            // emitter is reached without core resolution — then funcName IS the final name).
            val nativeName = funcName
            // Render EVERY parenthesized argument IN PLACE — a lambda literal in the middle of
            // the list must survive (KTOX-ISSUES #41: `regularArgs` filtered ALL lambdas out and
            // only the trailing one was re-appended, so mid-list callbacks silently vanished and
            // every later argument misbound). A trailing-syntax lambda block still comes last.
            // CRUCIAL: PSI `valueArguments` CONCATENATES the parenthesized list with the
            // trailing-syntax lambda arguments (KtLambdaArgument IS-A KtValueArgument), so the
            // trailing block must be excluded here or it renders TWICE — in place AND re-appended
            // below (pocket2 KTOX-ISSUES #52: `p.SetPanelEvent("x") { … }` emitted
            // `SetPanelEvent("x", fn, fn)` and the engine rejected the arity).
            // DECLARATION order, not source order. A named argument on a method call was emitted
            // exactly where it was written, so `apply(name = "x")` against
            // `apply(caster = null, ability = null, name, table = null)` became `apply("x")` — the
            // name in the caster's slot (#210). The reorderer drops the trailing-syntax lambda
            // itself (re-appended below) and keeps every other argument, lambda literals included.
            val reordered =
                KtArgumentReorderer
                    .reorderArgumentsWithPlaceholders(call, fileTranspiler)
                    .toMutableList()
            if (call.lambdaArguments.isEmpty()) {
                // An omitted TRAILING slot needs no argument at all — JS applies the default.
                while (reordered.isNotEmpty() && reordered.last() == null) reordered.removeLast()
            } else if (reordered.isNotEmpty() && reordered.last() == null) {
                // The lambda owns the LAST parameter, so drop exactly its placeholder. No further:
                // an interior omitted default must survive as `undefined` or the appended block
                // collapses into that slot instead (KTOX-ISSUES #52).
                //
                // The isNotEmpty() guard is load-bearing: `lastOrNull()` answers null for an EMPTY
                // list too, and a stdlib callee the reorderer knows no parameters for (`list.removeAll
                // { … }`) reordered to exactly that — `removeLast()` on an empty list threw
                // NoSuchElementException with a NULL message, surfacing as `Failed to transpile
                // View.kt: null`, no line, no expression (KTOX-ISSUES #220).
                reordered.removeLast()
            }
            val positional =
                reordered.joinToString(", ") { argExpr ->
                    when (argExpr) {
                        null -> "undefined"
                        is KtLambdaExpression -> transpileLambda(argExpr, context)
                        else -> asExpression(argExpr, context)
                    }
                }
            val callArgs =
                if (call.lambdaArguments.isNotEmpty()) {
                    val lambda = lambdaStr(implicitReturn = true)
                    if (positional.isEmpty()) lambda else "$positional, $lambda"
                } else {
                    positional
                }
            return if (callArgs.isEmpty()) "$receiver.$nativeName()" else "$receiver.$nativeName($callArgs)"
        }
        if (!call.isStdlibEligibleCall()) return plainDotCall()

        // A JS Set is a real Set, not an Array: the list-shaped lowerings below would call
        // missing Array methods (`set.filter` is undefined — a TypeError) or read missing
        // properties (`set.length` is undefined, so a length comparison is ALWAYS-false).
        // Kotlin's chain ops on a Set return a List anyway, so those lowerings iterate an
        // Array snapshot. Set-native lowerings (forEach/add/remove/clear/contains and the
        // spread- or Array.from-based ones) keep the raw receiver.
        val listReceiver =
            if (receiverExpr?.resolvesToSetType() == true) "Array.from($receiver)" else receiver

        // A Sequence is a KtoxSequence object with its own prototype; everything else list-shaped
        // is a bare JS array. The two carry DIFFERENT methods, so which one this is decides both
        // whether a name may be emitted verbatim and whether an Array-shaped lowering applies at
        // all (#221 — `take` is real on KtoxSequence and absent on Array, and vice versa for
        // `slice`).
        // The rendered receiver settles it outright when it IS a KtoxSequence expression — by this
        // point the chain's earlier steps have already emitted, and a lowered/synthesized node the
        // oracle cannot type is exactly the case the type check misses.
        val receiverIsSequence =
            receiver.startsWith("KtoxSequence.") ||
                receiver.contains("KtoxSequence.of(") ||
                (receiverExpr != null && receiverExpr.resolvesToSequenceReceiver())

        return when (funcName) {
            // Scope functions
            "let" -> {
                val lambda = lambdaStr("it", implicitReturn = true)
                "($lambda)($receiver)"
            }

            "also" -> {
                val params = trailingLambda?.valueParameters ?: emptyList()
                val paramName = params.firstOrNull()?.name ?: "it"
                val lambda = lambdaStr(paramName)
                "(() => { const $paramName = $receiver; ($lambda)($paramName); return $paramName; })()"
            }

            "apply" -> {
                val lambda = lambdaStr("self")
                "(() => { const self = $receiver; ($lambda)(self); return self; })()"
            }

            "run" -> {
                val lambda = lambdaStr(implicitReturn = true)
                "($lambda)()"
            }

            "takeIf" -> {
                val lambda = lambdaStr("it", implicitReturn = true)
                "($lambda)($receiver) ? $receiver : null"
            }

            "takeUnless" -> {
                val lambda = lambdaStr("it", implicitReturn = true)
                "!($lambda)($receiver) ? $receiver : null"
            }

            // Collection operations
            "forEach" -> {
                "$receiver.forEach(${funcExpr("it", implicitReturn = false)})"
            }

            "forEachIndexed" -> {
                // Set.forEach passes (value, value, set) — the index slot carries the VALUE —
                // so the *Indexed family always iterates the Array snapshot.
                "$listReceiver.forEach(${lambdaStr(implicitReturn = false, jsParamsOverride = indexedJsParams())})"
            }

            "onEachIndexed" -> {
                // forEach + return the receiver, so the chain continues (Kotlin onEachIndexed).
                "((__arr) => { __arr.forEach(${lambdaStr(
                    implicitReturn = false,
                    jsParamsOverride = indexedJsParams(),
                )}); return __arr; })($listReceiver)"
            }

            "map" -> {
                "$listReceiver.map(${funcExpr("it")})"
            }

            "mapIndexed" -> {
                "$listReceiver.map(${lambdaStr(implicitReturn = true, jsParamsOverride = indexedJsParams())})"
            }

            "withIndex" -> {
                // IndexedValue entries as `[index, value]` arrays so `(i, x)` destructuring keeps
                // working, with `.index`/`.value` attached so property reads resolve — mirroring the
                // `entries` lowering for Map.Entry.
                "Array.from($receiver, function (v, i) { const e = [i, v]; e.index = i; e.value = v; return e; })"
            }

            "filter" -> {
                "$listReceiver.filter(${funcExpr("it")})"
            }

            "filterIndexed" -> {
                "$listReceiver.filter(${lambdaStr(implicitReturn = true, jsParamsOverride = indexedJsParams())})"
            }

            "subList" -> {
                "$receiver.slice($args)"
            }

            "filterNotNull" -> {
                "$listReceiver.filter((it) => it != null)"
            }

            "mapNotNull" -> {
                "$listReceiver.map(${funcExpr("it")}).filter((it) => it != null)"
            }

            "any" -> {
                when {
                    trailingLambda != null -> "$listReceiver.some(${lambdaStr("it", implicitReturn = true)})"
                    hasFuncArg -> "$listReceiver.some($args)"
                    else -> if (receiverIsMapOrSet(receiverExpr)) "$receiver.size > 0" else "$receiver.length > 0"
                }
            }

            "all" -> {
                "$listReceiver.every(${funcExpr("it")})"
            }

            "none" -> {
                when {
                    trailingLambda != null -> "!$listReceiver.some(${lambdaStr("it", implicitReturn = true)})"
                    hasFuncArg -> "!$listReceiver.some($args)"
                    else -> if (receiverIsMapOrSet(receiverExpr)) "$receiver.size === 0" else "$receiver.length === 0"
                }
            }

            "count" -> {
                if (trailingLambda != null || hasFuncArg) {
                    "$listReceiver.filter(${funcExpr("it")}).length"
                } else {
                    if (receiverIsMapOrSet(receiverExpr)) "$receiver.size" else "$receiver.length"
                }
            }

            // Emptiness on a Map/Set must read `.size` — `.length` is undefined there, so the
            // comparison would be ALWAYS-false (a silent wrong, not even a TypeError).
            "isEmpty" -> {
                if (receiverIsMapOrSet(receiverExpr)) "$receiver.size === 0" else "$receiver.length === 0"
            }

            "isNotEmpty" -> {
                if (receiverIsMapOrSet(receiverExpr)) "$receiver.size > 0" else "$receiver.length > 0"
            }

            "first" -> {
                if (trailingLambda != null || hasFuncArg) {
                    "$listReceiver.find(${funcExpr("it")})"
                } else {
                    "$listReceiver[0]"
                }
            }

            "last" -> {
                if (trailingLambda != null || hasFuncArg) {
                    "$listReceiver.findLast(${funcExpr("it")})"
                } else {
                    "((__a) => __a[__a.length - 1])($listReceiver)"
                }
            }

            "find" -> {
                "$listReceiver.find(${funcExpr("it")})"
            }

            "findLast" -> {
                "$listReceiver.findLast(${funcExpr("it")})"
            }

            "indexOfFirst" -> {
                "$listReceiver.findIndex(${funcExpr("it")})"
            }

            "indexOfLast" -> {
                "$listReceiver.findLastIndex(${funcExpr("it")})"
            }

            // The OrNull family returns null (not undefined) on miss; the no-arg forms use an
            // arrow-IIFE so the receiver expression is evaluated exactly once.
            "firstOrNull" -> {
                if (trailingLambda != null || hasFuncArg) {
                    "((__r) => __r === undefined ? null : __r)($listReceiver.find(${funcExpr("it")}))"
                } else {
                    "((__a) => __a.length > 0 ? __a[0] : null)($listReceiver)"
                }
            }

            "lastOrNull" -> {
                if (trailingLambda != null || hasFuncArg) {
                    "((__r) => __r === undefined ? null : __r)($listReceiver.findLast(${funcExpr("it")}))"
                } else {
                    "((__a) => __a.length > 0 ? __a[__a.length - 1] : null)($listReceiver)"
                }
            }

            "getOrNull" -> {
                "((__a, __i) => __i >= 0 && __i < __a.length ? __a[__i] : null)($listReceiver, $args)"
            }

            "sorted" -> {
                // JS Array.sort() with NO comparator is lexicographic, so listOf(3,10,2).sorted() would be
                // [10,2,3]. Kotlin's sorted() is natural order — a `< / >` comparator gives that for numbers
                // AND strings. Spread first: Kotlin's sortedX returns a copy; JS .sort() mutates in place.
                "[...$receiver].sort((a, b) => a < b ? -1 : a > b ? 1 : 0)"
            }

            "sortedDescending" -> {
                "[...$receiver].sort((a, b) => a < b ? 1 : a > b ? -1 : 0)"
            }

            "sortedWith" -> {
                val comparator = if (trailingLambda != null) lambdaStr("a, b", implicitReturn = true) else args
                "[...$receiver].sort($comparator)"
            }

            "sortedBy" -> {
                // Bind the selector ONCE per comparison and return 0 on equal keys, so the sort is stable —
                // the old `($key)(a) < ($key)(b) ? -1 : 1` called the selector twice and never returned 0.
                val key = funcExpr("it")
                "[...$receiver].sort((a, b) => { const __k = $key; const __ka = __k(a), __kb = __k(b); " +
                    "return __ka < __kb ? -1 : __ka > __kb ? 1 : 0; })"
            }

            "minByOrNull" -> {
                // Repeated selector evaluation is fine for the UI-scale lists this serves.
                "((__arr, __sel) => __arr.length === 0 ? null : " +
                    "__arr.reduce((__a, __b) => (__sel(__b) < __sel(__a) ? __b : __a)))" +
                    "($listReceiver, ${funcExpr("it")})"
            }

            "maxByOrNull" -> {
                "((__arr, __sel) => __arr.length === 0 ? null : " +
                    "__arr.reduce((__a, __b) => (__sel(__b) > __sel(__a) ? __b : __a)))" +
                    "($listReceiver, ${funcExpr("it")})"
            }

            // The ...Of... family answers with the SELECTED VALUE where ...By... answers with the
            // element. Both existed in core's function list and only the ...By... pair was lowered,
            // so `minOfOrNull` reached the VM as a nonexistent Array method (#198).
            "minOfOrNull" -> {
                "((__arr, __sel) => __arr.length === 0 ? null : Math.min(...__arr.map(__sel)))" +
                    "($listReceiver, ${funcExpr("it")})"
            }

            "maxOfOrNull" -> {
                "((__arr, __sel) => __arr.length === 0 ? null : Math.max(...__arr.map(__sel)))" +
                    "($listReceiver, ${funcExpr("it")})"
            }

            // Kotlin THROWS on empty for the non-null forms. Matching that is what stops an empty
            // collection quietly becoming Infinity and travelling somewhere else to fail.
            "minOf" -> {
                "((__arr, __sel) => { if (__arr.length === 0) throw new Error(\"minOf on an empty collection\"); " +
                    "return Math.min(...__arr.map(__sel)); })($listReceiver, ${funcExpr("it")})"
            }

            "maxOf" -> {
                "((__arr, __sel) => { if (__arr.length === 0) throw new Error(\"maxOf on an empty collection\"); " +
                    "return Math.max(...__arr.map(__sel)); })($listReceiver, ${funcExpr("it")})"
            }

            "sortedByDescending" -> {
                val key = funcExpr("it")
                "[...$receiver].sort((a, b) => { const __k = $key; const __ka = __k(a), __kb = __k(b); " +
                    "return __ka < __kb ? 1 : __ka > __kb ? -1 : 0; })"
            }

            "reversed" -> {
                "[...$receiver].reverse()"
            }

            "joinToString" -> {
                val sep = if (args.isNotEmpty()) args else "\", \""
                "$listReceiver.join($sep)"
            }

            // Sequence operations — asSequence() wraps the receiver in a lazy KtoxSequence.
            // Subsequent collection operations (filter, map, …) are handled by the
            // KtoxSequence prototype methods which have the same signatures as
            // native Array methods, so the existing filter/map/… handlers work on both.
            "asSequence" -> {
                "KtoxSequence.of($receiver)"
            }

            // toList / asIterable — materialise to a plain Array.
            // Array.from() accepts any iterable (KtoxSequence implements Symbol.iterator)
            // and also works on plain Arrays, making it the correct universal implementation.
            "asIterable", "toList", "toMutableList" -> {
                "Array.from($receiver)"
            }

            "toSet", "toMutableSet" -> {
                "new Set($receiver)"
            }

            "constrainOnce" -> {
                "$receiver"
            }

            "contains" -> {
                // A Set uses `.has()`; a List/Array uses `.includes()` (JS Sets have no `.includes`).
                val method = if (receiverExpr?.resolvesToSetType() == true) "has" else "includes"
                "$receiver.$method($args)"
            }

            "indexOf" -> {
                "$receiver.indexOf($args)"
            }

            // In-place mutators are container-shape-sensitive: a JS Set/Map is a real Set/Map
            // (not an Array), so the Array lowerings are TypeErrors or silent no-ops on them
            // (`set.push` undefined, `map.remove-by-splice` never fires, `map.length = 0`
            // leaves every entry — pocket2 KTOX-ISSUES #54). Resolution is conservative:
            // an unresolvable receiver keeps the Array lowering.
            "add" -> {
                if (receiverExpr?.resolvesToSetType() == true) {
                    writer.line("$receiver.add($args);")
                } else {
                    writer.line("$receiver.push($args);")
                }
                ""
            }

            "addAll" -> {
                writer.line("$receiver.push(...$args);")
                ""
            }

            "removeFirst" -> "ktox_removeFirst($receiver)"
            "removeFirstOrNull" -> "ktox_removeFirstOrNull($receiver)"
            "removeLast" -> "ktox_removeLast($receiver)"
            "removeLastOrNull" -> "ktox_removeLastOrNull($receiver)"

            // `splice(i, 1)` returns the REMOVED slice; Kotlin's removeAt answers the element, so
            // index it. Was emitted verbatim as `arr.removeAt(i)` — a TypeError that skipped the
            // rest of the panorama script, taking the caller with it (#221).
            "removeAt" -> "$receiver.splice($args, 1)[0]"

            // In-place, and answering Kotlin's Boolean "did anything go". A filter-and-reassign
            // cannot stand in: the caller holds the same array. The compacting write-index loop
            // avoids `splice(0, len, ...kept)`, whose spread blows the stack on a large list.
            "removeAll", "retainAll" -> {
                val keep = if (funcName == "removeAll") "!__p(__a[__r])" else "__p(__a[__r])"
                val predicate = if (trailingLambda != null) lambdaStr("it", implicitReturn = true) else args
                "((__a, __p) => { let __w = 0; for (let __r = 0; __r < __a.length; __r++) " +
                    "if ($keep) __a[__w++] = __a[__r]; const __changed = __a.length !== __w; " +
                    "__a.length = __w; return __changed; })($receiver, $predicate)"
            }

            // Real methods, wrong prototype: KtoxSequence has drop/take and no slice, an Array has
            // slice and neither of the others, and emitting either onto the wrong one is a
            // TypeError at first use (#221). A sequence keeps its own method call.
            "drop" -> if (receiverIsSequence) plainDotCall() else "$receiver.slice($args)"
            "take" -> if (receiverIsSequence) plainDotCall() else "$receiver.slice(0, $args)"

            // Explicit `.invoke()` on a FUNCTION VALUE — the receiver IS the callable (#153);
            // an operator-invoke class (untagged) keeps its method dispatch.
            "invoke" -> {
                if (call.getUserData(KtoxLoweringPass.FUNCTION_VALUE_INVOKE) == true) {
                    "$receiver($args)"
                } else {
                    plainDotCall()
                }
            }

            "remove" -> {
                if (receiverExpr?.resolvesToMapType() == true || receiverExpr?.resolvesToSetType() == true) {
                    "$receiver.delete($args)"
                } else {
                    writer.line("const __idx = $receiver.indexOf($args);")
                    writer.line("if (__idx !== -1) $receiver.splice(__idx, 1);")
                    ""
                }
            }

            "clear" -> {
                if (receiverExpr?.resolvesToMapType() == true || receiverExpr?.resolvesToSetType() == true) {
                    writer.line("$receiver.clear();")
                } else {
                    writer.line("$receiver.length = 0;")
                }
                ""
            }

            "size" -> {
                if (receiverExpr?.resolvesToMapType() == true || receiverExpr?.resolvesToSetType() == true) {
                    "$receiver.size"
                } else {
                    "$receiver.length"
                }
            }

            // Map operations
            "containsKey" -> {
                "$receiver.has($args)"
            }

            "containsValue" -> {
                "Array.from($receiver.values()).includes($args)"
            }

            "getOrDefault" -> {
                "$receiver.get(${argAt(0, "")}) ?? ${argAt(1, "null")}"
            }

            // Kotlin Map.getValue THROWS on a missing key — the lib helper carries the throw
            // (an inline `.get()` would silently read undefined, #144).
            "getValue" -> {
                "ktox_getValue($receiver, $args)"
            }

            "put" -> {
                "$receiver.set($args)"
            }

            "keys" -> {
                "Array.from($receiver.keys())"
            }

            "values" -> {
                "Array.from($receiver.values())"
            }

            "entries" -> {
                // Pair arrays WITH key/value attached: destructuring consumers keep `[k, v]`,
                // and Kotlin `Map.Entry.key`/`.value` property reads (emitted verbatim) resolve
                // instead of being undefined.
                "Array.from($receiver.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; })"
            }

            // String operations
            "length" -> {
                "$receiver.length"
            }

            "uppercase", "toUpperCase" -> {
                "$receiver.toUpperCase()"
            }

            "lowercase", "toLowerCase" -> {
                "$receiver.toLowerCase()"
            }

            "trim" -> {
                "$receiver.trim()"
            }

            "trimStart" -> {
                "$receiver.trimStart()"
            }

            "trimEnd" -> {
                "$receiver.trimEnd()"
            }

            // Kotlin's trimIndent is NOT trimStart: it strips the indent COMMON to every non-blank
            // line and drops a blank first/last line, which is what makes a raw string literal read
            // as its own content. `trimStart()` stood in for it and silently kept the inner lines'
            // indentation while flattening only the first (#234's audit).
            "trimIndent" -> {
                "((__s) => { const __l = __s.split(/\\r\\n|\\n|\\r/); let __n = -1; " +
                    "for (const __x of __l) { if (__x.trim().length === 0) continue; " +
                    "const __w = __x.search(/\\S/); if (__n < 0 || __w < __n) __n = __w; } " +
                    "if (__n < 0) __n = 0; const __o = []; " +
                    "for (let __i = 0; __i < __l.length; __i++) { " +
                    "if ((__i === 0 || __i === __l.length - 1) && __l[__i].trim().length === 0) continue; " +
                    "__o.push(__l[__i].substring(__n)); } return __o.join(\"\\n\"); })($receiver)"
            }

            // trimMargin cuts each line at its margin prefix (default "|") and — per Kotlin — leaves
            // a line WITHOUT the prefix untouched rather than dropping it.
            "trimMargin" -> {
                val prefix = paramArg("marginPrefix", 0) ?: "\"|\""
                "((__s, __p) => { const __l = __s.split(/\\r\\n|\\n|\\r/); const __o = []; " +
                    "for (let __i = 0; __i < __l.length; __i++) { const __x = __l[__i]; " +
                    "if ((__i === 0 || __i === __l.length - 1) && __x.trim().length === 0) continue; " +
                    "const __f = __x.search(/\\S/); " +
                    "__o.push(__f >= 0 && __x.startsWith(__p, __f) ? __x.substring(__f + __p.length) : __x); } " +
                    "return __o.join(\"\\n\"); })($receiver, $prefix)"
            }

            "startsWith" -> {
                "$receiver.startsWith($args)"
            }

            "endsWith" -> {
                "$receiver.endsWith($args)"
            }

            "replace" -> {
                // Kotlin String.replace(old, new) replaces ALL occurrences; JS String.replace(str, str)
                // replaces only the FIRST. split/join is the all-occurrences lowering — and unlike a
                // RegExp-based global replace it needs no escaping of the search string.
                "$receiver.split(${argAt(0, "\"\"")}).join(${argAt(1, "\"\"")})"
            }

            "split" -> {
                "$receiver.split($args)"
            }

            "substring" -> {
                "$receiver.substring($args)"
            }

            // ── substringBefore / substringAfter (+Last) ───────────────────────────────────────
            // The whole point of these is the MISSING-delimiter case: with no occurrence the answer
            // is `missingDelimiterValue`, which DEFAULTS TO THE WHOLE RECEIVER — not "". JS String
            // carries none of the four, so before #234 the name sailed out verbatim and was
            // `TypeError: unitId.substringBefore is not a function` the first time it ran, which in
            // panorama abandons the rest of the script.
            //
            // The IIFE names the receiver ONCE. Each lowering both probes the delimiter's index and
            // slices around it, and the receiver may be a call with side effects
            // (`next().substringBefore("_")`), so single evaluation has to be structural — the same
            // shape `removeAll` uses.
            //
            // `__d.length` serves BOTH delimiter overloads: a Kotlin Char lowers to a one-char JS
            // string, so `__i + __d.length` IS the Char rule (index + 1) without a separate branch.
            "substringBefore", "substringBeforeLast", "substringAfter", "substringAfterLast" -> {
                val probe = if (funcName.endsWith("Last")) "lastIndexOf" else "indexOf"
                val slice =
                    if (funcName.startsWith("substringBefore")) {
                        "__s.substring(0, __i)"
                    } else {
                        "__s.substring(__i + __d.length)"
                    }
                val delimiter = paramArg("delimiter", 0) ?: "\"\""
                val missing = paramArg("missingDelimiterValue", 1)
                if (missing == null) {
                    "((__s, __d) => { const __i = __s.$probe(__d); " +
                        "return __i === -1 ? __s : $slice; })($receiver, $delimiter)"
                } else {
                    "((__s, __d, __m) => { const __i = __s.$probe(__d); " +
                        "return __i === -1 ? __m : $slice; })($receiver, $delimiter, $missing)"
                }
            }

            // removePrefix/removeSuffix answer the receiver UNCHANGED when the affix is absent, so
            // both the test and the slice need the receiver and the affix — named once each.
            "removePrefix" -> {
                "((__s, __p) => __s.startsWith(__p) ? __s.substring(__p.length) : __s)($receiver, $args)"
            }

            "removeSuffix" -> {
                "((__s, __x) => __s.endsWith(__x) ? __s.substring(0, __s.length - __x.length) : __s)" +
                    "($receiver, $args)"
            }

            // removeSurrounding requires BOTH ends AND a receiver long enough to hold them —
            // `"'".removeSurrounding("'")` is `"'"`, not "", because one quote cannot be both ends of
            // itself. The one-argument form binds the delimiter to a SINGLE parameter used for both
            // ends: passing the argument expression twice would evaluate it twice, which Kotlin's
            // `removeSurrounding(delimiter) = removeSurrounding(delimiter, delimiter)` does not.
            "removeSurrounding" -> {
                val prefix = paramArg("prefix", 0) ?: paramArg("delimiter", 0) ?: "\"\""
                val suffix = paramArg("suffix", 1)
                if (suffix == null) {
                    "((__s, __d) => (__s.length >= 2 * __d.length && __s.startsWith(__d) && __s.endsWith(__d)) " +
                        "? __s.substring(__d.length, __s.length - __d.length) : __s)($receiver, $prefix)"
                } else {
                    "((__s, __p, __x) => (__s.length >= __p.length + __x.length && __s.startsWith(__p) && " +
                        "__s.endsWith(__x)) ? __s.substring(__p.length, __s.length - __x.length) : __s)" +
                        "($receiver, $prefix, $suffix)"
                }
            }

            // Kotlin replaceFirst(old, new) replaces the FIRST plain-text occurrence and answers the
            // receiver when there is none. JS `replace(str, str)` is first-only too, but it treats
            // `$&`/`$1` in the REPLACEMENT as capture references — a literal "$" in the new value
            // would silently mangle the result, so this splices by index instead. The Regex overload
            // is not this lowering's business and keeps the default path.
            "replaceFirst" -> {
                if (call.isFirstArgRegex) {
                    plainDotCall()
                } else {
                    "((__s, __o, __n) => { const __i = __s.indexOf(__o); return __i === -1 ? __s : " +
                        "__s.substring(0, __i) + __n + __s.substring(__i + __o.length); })" +
                        "($receiver, ${argAt(0, "\"\"")}, ${argAt(1, "\"\"")})"
                }
            }

            // Kotlin `lines()` splits on \r\n, \n AND \r. `split("\n")` would keep a stray \r on the
            // end of every line of CRLF text.
            "lines" -> {
                "$receiver.split(/\\r\\n|\\n|\\r/)"
            }

            "isBlank" -> {
                "($receiver.trim().length === 0)"
            }

            "isNotBlank" -> {
                "($receiver.trim().length > 0)"
            }

            // Kotlin's *OrNull parsers answer null unless the WHOLE string is a number. parseInt's
            // prefix leniency ("12abc" → 12) is not that contract, and `Number("")` is 0.
            "toIntOrNull", "toLongOrNull" -> {
                "((__v) => /^[+-]?\\d+$/.test(__v) ? parseInt(__v, 10) : null)($receiver)"
            }

            "toDoubleOrNull", "toFloatOrNull" -> {
                "((__v) => { const __n = Number(__v); " +
                    "return __v.length === 0 || Number.isNaN(__n) ? null : __n; })($receiver)"
            }

            // Kotlin String.toBoolean() is `equals("true", ignoreCase = true)` — NOT JS truthiness,
            // under which every non-empty string including "false" is true.
            "toBoolean" -> {
                "($receiver.toLowerCase() === \"true\")"
            }

            "toCharArray" -> {
                "Array.from($receiver)"
            }

            "commonPrefixWith" -> {
                "((__a, __b) => { const __m = Math.min(__a.length, __b.length); let __i = 0; " +
                    "while (__i < __m && __a[__i] === __b[__i]) __i++; return __a.substring(0, __i); })" +
                    "($receiver, $args)"
            }

            "commonSuffixWith" -> {
                "((__a, __b) => { const __m = Math.min(__a.length, __b.length); let __i = 0; " +
                    "while (__i < __m && __a[__a.length - __i - 1] === __b[__b.length - __i - 1]) __i++; " +
                    "return __a.substring(__a.length - __i); })($receiver, $args)"
            }

            "toInt" -> {
                "parseInt($receiver, 10)"
            }

            "toDouble", "toFloat" -> {
                "parseFloat($receiver)"
            }

            "toString" -> {
                "String($receiver)"
            }

            "toLong" -> {
                "parseInt($receiver, 10)"
            }

            "isNullOrEmpty" -> {
                "($receiver == null || $receiver.length === 0)"
            }

            "isNullOrBlank" -> {
                "($receiver == null || $receiver.trim().length === 0)"
            }

            // Math / number
            "absoluteValue" -> {
                "Math.abs($receiver)"
            }

            "sign" -> {
                "Math.sign($receiver)"
            }

            "coerceIn" -> {
                "Math.min(Math.max($receiver, ${argAt(0, "0")}), ${argAt(1, "0")})"
            }

            "coerceAtMost" -> {
                "Math.min($receiver, $args)"
            }

            "coerceAtLeast" -> {
                "Math.max($receiver, $args)"
            }

            // println / print
            "println" -> {
                "${fileTranspiler.printlnFunctionName}($args)"
            }

            "print" -> {
                "${fileTranspiler.printFunctionName}($args)"
            }

            else -> {
                // Reaching here means NO branch above lowered this name, so it is about to be
                // emitted verbatim as a method call on the receiver's runtime representation. That
                // is only correct when that representation actually carries the method.
                //
                // A `List`/`MutableList` is a bare JS array; a `Sequence` is a KtoxSequence. The
                // check used to accept the UNION of both prototypes, so every sequence-only name
                // (`drop`, `take`, `chunked`, `distinct`, `withIndex`, …) sailed through on a list
                // receiver and emitted clean JS that throws at first use — and panorama abandons
                // the whole script on an uncaught throw, so one such call takes the panel and its
                // caller with it (#221). Mutators were not checked at all (#220/#221).
                val available = if (receiverIsSequence) sequenceMethods else arrayMethods
                val kotlinCollectionMember =
                    funcName in KotlinMetadata.ITERABLE_FUNCTIONS ||
                        funcName in KotlinMetadata.MUTABLE_COLLECTION_MEMBERS
                if (kotlinCollectionMember && funcName !in available) {
                    throw KtoxUnsupportedException(
                        "ktox: '$funcName' has no JS lowering and ${if (receiverIsSequence) "KtoxSequence" else "a JS array"} " +
                            "has no such method — `${call.text.take(120)}` at ${call.containingKtFile.name} line " +
                            "${call.kotlinLine()}. Emitting it would parse fine and be a TypeError the first time it " +
                            "runs, which in panorama skips the rest of the script. Add a lowering to " +
                            "JsExpressionTranspiler, or rewrite the call (a list is read by index and a NEW list assigned).",
                    )
                }
                plainDotCall()
            }
        }
    }

    /**
     * Emits a resolved enum-entry constant. Embedded JS engines expose native enums as
     * engine-provided objects keyed by the enum type's `@NativeName`, so the constant is
     * class-qualified — `UIElement.TOP(.value)` → `UIElement_t.UI_TOP`
     * (unlike Lua, where the same constant is a bare global). Core has already resolved both names.
     */
    override fun transpileEnumEntryReference(
        enumClassNativeName: String?,
        entryNativeName: String,
    ): String =
        if (enumClassNativeName != null) "$enumClassNativeName.$entryNativeName" else entryNativeName

    private fun transpileDotProperty(
        receiver: String,
        propName: String,
        receiverExpr: KtExpression? = null,
        stdlibEligible: Boolean = true,
    ): String {
        // Enum-typed receiver: the entry's runtime value is its wire STRING, so `.ordinal`, `.name`
        // and every ctor-property read route through the enum's value-keyed sidecars — a raw member
        // access on a primitive is silently undefined (#225; ported from the lua emitter's #131).
        // Before the stdlib gate on purpose: `it.wire` inside a fromWire lambda is not a stdlib
        // read, and it was exactly the site that died.
        resolvedEnumClassOf(receiverExpr)?.let { enumName ->
            when {
                propName == "ordinal" -> return "$enumName.__ktox_ordinal[$receiver]"
                propName == "name" -> return "$enumName.__ktox_name[$receiver]"
                enumDeclaresCtorProperty(enumName, propName) ->
                    return "$enumName.__ktox_prop_$propName[$receiver]"
            }
        }
        // NOTE: enum constants, value-class identity, @NativeName accessors/renames and custom getter
        // bodies never reach this fallback — CORE resolves them (transpileResolvedMemberRead) and pushes
        // the result through the emit hooks. Only JS-specific stdlib lowerings + the plain default remain,
        // gated on core's STDLIB_ELIGIBLE classification.
        if (!stdlibEligible) return "$receiver.$propName"
        return when (propName) {
            // JS Maps/Sets expose `.size`; arrays and strings expose `.length`.
            "size" -> if (receiverIsMapOrSet(receiverExpr)) "$receiver.size" else "$receiver.length"
            "length" -> "$receiver.length"
            "indices" -> "Array.from({length: $receiver.length}, (_, i) => i)"
            "lastIndex" -> "$receiver.length - 1"
            "first" -> "$receiver[0]"
            "second" -> "$receiver[1]"
            "third" -> "$receiver[2]"
            // kotlin.math numeric extension properties.
            "sign" -> "Math.sign($receiver)"
            "absoluteValue" -> "Math.abs($receiver)"
            // Map view properties: a RAW `.keys`/`.values`/`.entries` read on a JS Map is the
            // built-in METHOD reference (pocket2 KTOX-ISSUES #44c/#47) — call it and materialize.
            "keys" -> "Array.from($receiver.keys())"
            "values" -> "Array.from($receiver.values())"
            "entries" ->
                "Array.from($receiver.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; })"
            else -> "$receiver.$propName"
        }
    }

    /**
     * The SOURCE enum class name of [receiverExpr]'s inferred type, or null when the receiver is
     * not enum-typed. Mirrors the lua emitter's resolver — the K1 oracle answers for call results
     * (`Prestige.of(tier)`), lambda parameters (`it` in a fromWire find) and locals alike.
     */
    private fun resolvedEnumClassOf(receiverExpr: KtExpression?): String? {
        if (receiverExpr == null) return null
        val base =
            com.isycat.ktox.core.KtoxAnalysis
                .typeFqnOf(receiverExpr)
                ?.removeSuffix("?")
                ?.substringAfterLast('.') ?: return null
        val cls = resolveSourceSymbol(base) as? org.jetbrains.kotlin.psi.KtClass ?: return null
        return if (cls.isEnum()) cls.name else null
    }

    /** True when source enum [enumName] declares `val [propName]` in its primary constructor. */
    private fun enumDeclaresCtorProperty(
        enumName: String,
        propName: String,
    ): Boolean {
        val cls = resolveSourceSymbol(enumName) as? org.jetbrains.kotlin.psi.KtClass ?: return false
        return cls.isEnum() &&
            cls.primaryConstructor?.valueParameters?.any { it.hasValOrVar() && it.name == propName } == true
    }

    /** Whether [receiverExpr]'s type positively resolves to a Kotlin Map or Set (JS `.size` containers). */
    private fun receiverIsMapOrSet(receiverExpr: KtExpression?): Boolean {
        if (receiverExpr?.resolvesToSetType() == true) return true
        val typeName =
            when (receiverExpr) {
                null -> return false
                is KtNameReferenceExpression ->
                    // Locals first (cheap), then the K1 oracle: an IMPORTED top-level val or a
                    // MEMBER property receiver resolved to nothing here, so `ModelScales[id]`
                    // emitted RAW brackets on a JS Map — silently undefined at every read
                    // (#137: card portraits shrank on SetScale("NaN"), unstyled classes).
                    receiverExpr.resolveLocalVariableType(receiverExpr.getReferencedName())
                        ?: com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(receiverExpr)
                else ->
                    getReceiverFqn(receiverExpr)
                        ?: com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(receiverExpr)
            } ?: return false
        val simple =
            typeName
                .substringAfterLast('.')
                .substringBefore('<')
                .trimEnd('?')
                .trim()
        return simple in KotlinMetadata.MAP_TYPE_NAMES || simple in KotlinMetadata.MAP_CONSTRUCTORS
    }

    override fun transpileFunctionCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        val calleeRef = e.calleeExpression as? KtNameReferenceExpression
        val calleeName = calleeRef?.getReferencedName()
        val callee = calleeName ?: asExpression(e.calleeExpression ?: return "", context)
        val args = buildCallArgList(e, context)

        // A dotted @NativeName target (`A.b`) cannot live in the tree as a name reference — core
        // stamps it and the emitter renders the qualified call directly (KTOX-ISSUES #35).
        e.getUserData(KtoxLoweringPass.DOTTED_NATIVE_CALLEE)?.let { dotted ->
            return if (args.isEmpty()) "$dotted()" else "$dotted($args)"
        }

        // Bare `run { … }` as an EXPRESSION → arrow IIFE yielding the body's value. The old
        // emission called a nonexistent `run` global (KTOX-ISSUES #50); the statement form is
        // handled as a plain block in transpile().
        if (e.isScopeFunctionCall("run") && e.valueArguments.size == e.lambdaArguments.size) {
            val lambda = e.lambdaArguments.firstOrNull()?.getLambdaExpression()
            if (lambda != null) {
                return "(${transpileLambda(lambda, context)})()"
            }
        }

        // Map Kotlin collection/sequence constructors to native JS equivalents using
        // the canonical KotlinMetadata sets to avoid scattered magic strings. Gated on core's
        // STDLIB_ELIGIBLE classification — a user function merely sharing the name is not this.
        if (calleeName != null && e.isStdlibEligibleCall()) {
            when {
                // setOf/mutableSetOf → JS Set (checked before LIST_CONSTRUCTORS which also contains them)
                calleeName == "setOf" || calleeName == "mutableSetOf" ->
                    return if (args.isEmpty()) "new Set([])" else "new Set([$args])"

                // listOf/arrayOf/emptyList/emptySet/emptyArray → native JS array literal
                calleeName in KotlinMetadata.LIST_CONSTRUCTORS -> {
                    val isEmpty = calleeName.startsWith("empty")
                    return if (isEmpty) "[]" else "[$args]"
                }

                // mapOf/mutableMapOf/emptyMap → JS Map
                calleeName in KotlinMetadata.MAP_CONSTRUCTORS -> {
                    // Each `k to v` pair argument renders as a [k, v] entry array — the infix
                    // `to` otherwise survives VERBATIM into the JS (a SyntaxError; pocket2
                    // KTOX-ISSUES #25).
                    val entries =
                        e.valueArguments.joinToString(", ") { arg ->
                            val argExpr = arg.getArgumentExpression()
                            if (argExpr is KtBinaryExpression && argExpr.operationReference.text == "to") {
                                "[${asExpression(argExpr.left, context)}, ${asExpression(argExpr.right, context)}]"
                            } else {
                                argExpr?.let { asExpression(it, context) } ?: "undefined"
                            }
                        }
                    return if (entries.isEmpty()) "new Map()" else "new Map([$entries])"
                }

                // sequenceOf → KtoxSequence.of([])
                calleeName == "sequenceOf" -> return "KtoxSequence.of([$args])"
                calleeName == "emptySequence" -> return "KtoxSequence.of([])"
                calleeName == "generateSequence" -> return "ktox_generateSequence($args)"

                // listOfNotNull → compact filter expression
                calleeName in KotlinMetadata.NOT_NULL_LIST_CONSTRUCTORS ->
                    return if (args.isEmpty()) "[]" else "[$args].filter((it) => it != null)"

                // println / print — map to the target-specific output function
                calleeName == "println" -> return emitPrintCall(fileTranspiler.printlnFunctionName, args)
                calleeName == "print" -> return emitPrintCall(fileTranspiler.printFunctionName, args)
            }
        }

        // The FINAL callee name for simple (unqualified) calls, already resolved by CORE
        // (overload-aware) and passed in — never resolved here. Null strictly means the callee is not a
        // simple name (callee is then the transpiled expression).
        val resolvedCallee = callee

        // Detect `localVar(args)` — the `invoke()` operator called on a local variable
        // that is not a named function.  Resolve the variable's declared Kotlin type via
        // PSI-based type inference (same approach as ktox-lua) to find the scoped
        // extension-function name, e.g.:
        //   mainPanel(".AddonNameLabel")  →  Panel_N_ext_invoke(mainPanel, ".AddonNameLabel")
        //
        // resolveLocalVariableType handles:
        //   - explicit type annotations: `val p: Panel = ...`
        //   - constructor calls: `val p = Panel()`
        //   - typed parameters: `fun f(p: Panel) { p("selector") }`
        //   - Elvis + constructor: `val p = Panel() ?: throw ...`
        //   - dot-method return types (via classpath reflection)
        //   - array-access return types via imported extension `get` (via classpath scan)
        if (calleeName != null && e.isLocalInvokeCall()) {
            val receiverTypeName = calleeRef.resolveLocalVariableType(calleeName)
            // A Kotlin function type (`() -> Unit`, `(T) -> R`, `FunctionN<…>`) is invoked directly —
            // `onClick()` → `onClick()` — NOT through an `operator fun invoke` extension. Only a
            // non-function receiver with a POSITIVELY RESOLVED type uses the scoped-extension form
            // (e.g. `Panel_N_ext_invoke(panel, selector)`). An UNRESOLVED type (a lambda-literal
            // local like `val f = { p: Panel -> … }` has no class name) also invokes directly:
            // the old bare-`invoke(f, …)` fallback was a guaranteed ReferenceError (#81).
            if (receiverTypeName == null || isFunctionTypeName(receiverTypeName)) {
                return if (args.isEmpty()) "$callee()" else "$callee($args)"
            }
            val invokeJsName = JsFileTranspiler.scopedExtensionFunctionName(receiverTypeName, "invoke")
            return if (args.isEmpty()) "$invokeJsName($callee)" else "$invokeJsName($callee, $args)"
        }

        // Bare call to a function member of the enclosing class/object → qualify with the implicit
        // receiver so it resolves at runtime. Inside `object GameHud`, `onState()` must lower to
        // `GameHud.onState()` (singleton global), and inside a class to `this.onState()` — never a
        // bare free call, which would be undefined. A name shadowed by a closer local is left alone.
        if (calleeName != null &&
            ownerDeclaresMemberFunction(e.sourceCalleeName() ?: calleeName) &&
            !calleeRef.isLocalVariableName(calleeName)
        ) {
            // An object VIEW emits class-style and grafts onto a panel: the implicit
            // receiver is the INSTANCE, never the object const (which is a lazy proxy
            // without the panel's inherited methods — #136).
            val receiver =
                ownerObjectName().takeUnless { context.objectMembersEmitClassStyle } ?: "this"
            return if (args.isEmpty()) "$receiver.$resolvedCallee()" else "$receiver.$resolvedCallee($args)"
        }

        // Kotlin `repeat(n) { … }` — no such JS global exists, so the generic bare-call emission
        // was a runtime ReferenceError; an inline IIFE loop keeps it self-contained (the arg list
        // already renders `n, (it) => { … }` correctly - only the callee was wrong).
        if (calleeName == "repeat" && e.isStdlibEligibleCall() && e.lambdaArguments.isNotEmpty()) {
            return "((__n, __fn) => { for (let __i = 0; __i < __n; __i++) __fn(__i); })($args)"
        }
        // Scalar minOf/maxOf(a, b, …) → Math.min/Math.max (both variadic). Auto-imported (no import to
        // key off), so mapped unconditionally for the top-level no-lambda form; the collection form
        // (`receiver.minOf { … }`) is a dot-qualified call handled elsewhere.
        if (calleeName != null &&
            calleeName in KotlinMetadata.SCALAR_MINMAX_FUNCTIONS &&
            e.isStdlibEligibleCall() &&
            e.lambdaArguments.isEmpty()
        ) {
            return "Math.${KotlinMetadata.SCALAR_MINMAX_FUNCTIONS[calleeName]}($args)"
        }

        // Top-level kotlin.math.* calls (e.g. `ceil(x)`, `sqrt(x)`, `max(a, b)`) map to the JS `Math`
        // object — parity with ktox-lua's `ktox_math.*`. Most names match 1:1; a few are renamed.
        if (calleeName != null &&
            calleeName in KotlinMetadata.KOTLIN_MATH_FUNCTIONS &&
            e.isStdlibEligibleCall()
        ) {
            val jsName =
                when (calleeName) {
                    "ln" -> "log"
                    "ln1p" -> "log1p"
                    "truncate" -> "trunc"
                    else -> calleeName
                }
            return "Math.$jsName($args)"
        }

        // Kotlin `error(msg)` / `TODO()` THROW. Lua's native `error` gives that for free; JS has no
        // global of the name, so the verbatim emission was a ReferenceError — which does stop the
        // program, but with a message blaming the wrong thing and a habit of being caught by
        // wrappers that expected an Error (#225). Arrow-IIFE: expression position, no runtime lib.
        if (calleeName == "error" && e.isStdlibEligibleCall()) {
            return "((__m) => { throw new Error(__m); })($args)"
        }
        if (calleeName == "TODO" && e.isStdlibEligibleCall()) {
            return if (args.isEmpty()) {
                "(() => { throw new Error(\"TODO: not implemented\"); })()"
            } else {
                "((__m) => { throw new Error(\"TODO: \" + __m); })($args)"
            }
        }

        return if (args.isEmpty()) "$resolvedCallee()" else "$resolvedCallee($args)"
    }

    // An inherited member property (e.g. a view class's `visible`) is qualified with the implicit
    // receiver — `ObjectName.x` for a singleton, else `this.x`. Mirrors the method-qualification path.
    override fun transpileImplicitReceiverMemberProperty(
        nativeName: String,
        context: TranspilerContext,
    ): String {
        // Same instance-receiver rule as the call path (#136).
        val receiver =
            ownerObjectName().takeUnless { context.objectMembersEmitClassStyle } ?: "this"
        return "$receiver.$nativeName"
    }

    override fun transpileConstructorCall(
        e: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // A classpath data class with NO transpiled JS artifact (types-jar value shape) never
        // exists in the emitted program (`new X` would throw a ReferenceError) — core classified
        // the construction with per-argument keys, so it renders as an object literal. A class the
        // symbol index KNOWS (e.g. a sibling module's jar bundling its transpiled output)
        // constructs normally below.
        e.getUserData(KtoxLoweringPass.EXTERNAL_DATA_LITERAL)?.let { info ->
            if (!fileTranspiler.hasTranspiledSymbol(info.fqn)) {
                val values =
                    e.valueArguments.mapNotNull { arg ->
                        arg.getArgumentExpression()?.let { asExpression(it, context) }
                    }
                return info.keys
                    .zip(values)
                    .joinToString(", ", "{ ", " }") { (key, value) -> "$key: $value" }
            }
        }
        val rawCallee =
            (e.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
                ?: asExpression(e.calleeExpression ?: return "", context)

        // Kotlin stdlib collection CLASS constructors: no such JS globals — `new HashSet()` is a
        // ReferenceError. Zero args (or a single Int-literal capacity hint) → empty native
        // container; a single collection/map argument → the native copy constructor.
        val collectionKind = KotlinMetadata.COLLECTION_CLASS_CONSTRUCTORS[rawCallee]
        if (collectionKind != null && e.isStdlibEligibleCall()) {
            val singleArg = e.valueArguments.singleOrNull()?.getArgumentExpression()
            val copyArg =
                singleArg
                    ?.takeIf { it !is org.jetbrains.kotlin.psi.KtConstantExpression }
                    ?.let { asExpression(it, context) }
            return when (collectionKind) {
                "mutableSetOf" -> if (copyArg != null) "new Set($copyArg)" else "new Set()"
                "mutableMapOf" -> if (copyArg != null) "new Map($copyArg)" else "new Map()"
                else -> if (copyArg != null) "Array.from($copyArg)" else "[]"
            }
        }

        // Kotlin stdlib exception/throwable types map to the JS built-in Error (JS has no
        // `Exception`/`IllegalStateException`/… globals, so `new Exception(...)` would throw
        // a ReferenceError before it could even be thrown).
        val callee = if (rawCallee in KOTLIN_EXCEPTION_TYPES) "Error" else rawCallee
        val args = buildCallArgList(e, context)
        return if (args.isEmpty()) "new $callee()" else "new $callee($args)"
    }

    override fun transpilePrefix(
        e: KtPrefixExpression,
        context: TranspilerContext,
    ): String {
        val op = e.operationReference.text
        val base = asExpression(e.baseExpression ?: return "", context)
        return "$op$base"
    }

    override fun transpilePostfix(
        e: KtPostfixExpression,
        context: TranspilerContext,
    ): String {
        val op = e.operationReference.text
        val base = asExpression(e.baseExpression ?: return "", context)
        return when (op) {
            // Kotlin's `!!` CONTRACT is throw-on-null, and dropping it turned a guaranteed NPE
            // into silent undefined propagation: `ModelScales[unitId]!!.pow(1.4f)` reached
            // Math.pow as undefined, and the engine was fed the string "NaN" — five times, on a
            // scheduled retry loop, with no error anywhere (#226). Inline arrow so no runtime
            // library is required on any JS target; single evaluation of the operand.
            "!!" -> "((__v) => { if (__v == null) throw new Error(\"non-null assertion failed\"); return __v; })($base)"

            else -> "$base$op"
        }
    }

    override fun makeInner(writer: BaseTranspilerWriter): KtExpressionTranspiler =
        JsExpressionTranspiler(writer as? JsWriter ?: JsWriter(), ownerClass, fileTranspiler, receiverAlias)

    // ─── NativeName setter dispatch (core hooks) ──────────────────────────────

    /**
     * Renders a resolved member FIELD read (core has already resolved the target-language [name]).
     * For safe-qualified expressions (`?.`) emits the JS null-guard form.
     */
    override fun transpileQualifiedFieldRead(
        qualified: KtQualifiedExpression,
        name: String,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        return if (qualified is KtSafeQualifiedExpression) {
            if (fileTranspiler.useOptionalChaining) {
                "$receiver?.$name"
            } else {
                "($receiver != null ? $receiver.$name : null)"
            }
        } else {
            "$receiver.$name"
        }
    }

    /**
     * Emits a JS setter call for `qualified.property = rhs`.
     * Example: `hero.health = 200`  →  `hero.SetHealth(200)`
     */
    override fun transpileQualifiedPropertyAssignment(
        qualified: KtQualifiedExpression,
        setter: PropertyAccessInfo,
        rhs: KtExpression,
        context: TranspilerContext,
    ): String {
        val receiver = asExpression(qualified.receiverExpression, context)
        val rhsStr = asExpression(rhs, context)
        return "$receiver.${setter.name}($rhsStr)"
    }

    /**
     * Emits a JS read–modify–write setter call for `qualified.property OP= rhs`.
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
        val getterExpr =
            if (getter.isFunctionCall) "$receiver.${getter.name}()" else "$receiver.${getter.name}"
        val newVal = computeCompoundAssignNewValue(getterExpr, rhs, token, context)
        return "$receiver.${setter.name}($newVal)"
    }

    /**
     * Emits a JS getter call for a bare property read with `@get:NativeName`.
     * Example: `acceptsfocus` (in class body)  →  `this.BAcceptsFocus()`
     */
    override fun transpileBarePropertyFunctionRead(
        expression: KtNameReferenceExpression,
        access: PropertyAccessInfo,
        context: TranspilerContext,
    ): String = "this.${access.name}()"

    /**
     * Emits a JS setter call for a bare property assignment with `@set:NativeName`.
     * Example: `acceptsfocus = true` (in class body)  →  `this.SetAcceptsFocus(true)`
     * For compound assignments the [rhsStr] is the pre-computed new-value expression.
     */
    override fun transpileBareMemberPropertyFunctionAssignment(
        leftExpr: KtNameReferenceExpression,
        setter: PropertyAccessInfo,
        rhsStr: String,
        context: TranspilerContext,
    ): String = "this.${setter.name}($rhsStr)"

    private fun buildCallArgList(
        call: KtCallExpression,
        context: TranspilerContext,
    ): String {
        // Placeholder-aware reordering keeps omitted parameter slots as nulls, so a named
        // argument that skips defaulted parameters (`Foo(a, name = x)`) stays in its declared
        // slot — INTERIOR nulls become `undefined`, which triggers the JS default value.
        val reordered =
            KtArgumentReorderer
                .reorderArgumentsWithPlaceholders(call, fileTranspiler)
                .toMutableList()
        val trailingLambda = call.lambdaArguments.firstOrNull()?.getLambdaExpression()
        if (trailingLambda != null) {
            // The trailing lambda is always the LAST parameter, so its placeholder slot is the final
            // null; drop exactly that one and re-append the lambda below. Crucially, do NOT keep
            // trimming: an interior omitted-default slot before the lambda must survive as
            // `undefined`, or the lambda would collapse into that slot (`foo(0) {}` with a defaulted
            // middle param -> `foo(0, undefined, block)`, never `foo(0, block)`).
            if (reordered.lastOrNull() == null) reordered.removeLastOrNull()
        } else {
            // No lambda: omitted TRAILING defaults need no argument at all (JS applies the default).
            while (reordered.lastOrNull() == null && reordered.isNotEmpty()) reordered.removeLastOrNull()
        }
        val allArgExprs =
            buildList {
                for (expr in reordered) {
                    add(expr?.let { asExpression(it, context) } ?: "undefined")
                }
                if (trailingLambda != null) {
                    add(transpileLambda(trailingLambda, context))
                }
            }
        return allArgExprs.joinToString(", ")
    }

    /** Emits a `functionName(args)` call. */
    private fun emitPrintCall(functionName: String, args: String): String = "$functionName($args)"
}

/** Kotlin primitive names → the JS `typeof` string that proves them at runtime (#132). */
internal val KOTLIN_TYPE_TO_JS_TYPEOF: Map<String, String> =
    mapOf(
        "String" to "string",
        "CharSequence" to "string",
        "Int" to "number",
        "Long" to "number",
        "Short" to "number",
        "Byte" to "number",
        "Float" to "number",
        "Double" to "number",
        "Number" to "number",
        "Boolean" to "boolean",
    )
