package com.isycat.ktox.core
import org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType
import java.lang.reflect.Method
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtBreakExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCallableDeclaration
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtContinueExpression
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtForExpression
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtIfExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtLoopExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtPostfixExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.KtPsiFactory
import org.jetbrains.kotlin.psi.KtQualifiedExpression
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry
import org.jetbrains.kotlin.psi.KtThisExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentList
import org.jetbrains.kotlin.psi.KtWhenExpression

/**
 * Returns the 1-based Kotlin source line number of this PSI element by
 * counting newlines before its [KtElement.getTextOffset] in the containing
 * file's raw text.
 *
 * This avoids depending on the IntelliJ Document API, which may not be
 * available when files are parsed via [KtPsiFactory.createFile].
 */

/**
 * True for Kotlin expressions that NEVER COMPLETE — the control-flow jumps `return`, `throw`, `break` and
 * `continue`, and any expression the frontend typed `Nothing`.
 *
 * These are legal as expressions in Kotlin, but in every target language they are statements, never values, so they
 * cannot be embedded inside another expression (e.g. as the argument of a runtime helper, or as the right side of an
 * elvis the emitters render with a value-taking helper).
 *
 * The four jump SHAPES are not the whole set: `x ?: error("m")` never completes either, and calling a
 * `Nothing`-returning function is how a Kotlin program most often says so. Reading only the PSI shapes left such a
 * call to the expression form — `value_or(throw …)` in C++, where a throw-expression is `void` and ill-formed as an
 * argument, and which would evaluate the failure branch unconditionally besides.
 *
 * The type query fails CLOSED: without analysis it answers false, so this recognises at least the four shapes it
 * always did and never fewer.
 */
fun KtExpression.isJumpExpression(): Boolean =
    this is KtReturnExpression ||
        this is KtThrowExpression ||
        this is KtBreakExpression ||
        this is KtContinueExpression ||
        KtoxAnalysis.isNothing(this)

/**
 * The EXTENSION RECEIVER TYPE FQN this bound `recv::member` reference resolved to, or null when the
 * frontend bound it to a MEMBER (the ordinary member expansion applies then).
 *
 * Language modules render the extension's own FREE face from this — CORE decides WHICH callable the
 * reference names, each module knows what it emitted for it (#213).
 */
fun KtCallableReferenceExpression.referenceExtensionReceiverFqn(): String? =
    getUserData(KtoxLoweringPass.REFERENCE_EXTENSION_RECEIVER)

/**
 * Whether this reference's left side is a TYPE (`Npc::poke` — UNBOUND) rather than an EXPRESSION
 * (`npc::poke`), as the frontend bound it. Null when analysis was unavailable.
 */
fun KtCallableReferenceExpression.referenceLhsIsType(): Boolean? =
    getUserData(KtoxLoweringPass.REFERENCE_LHS_IS_TYPE)

/**
 * The class name this reference must be qualified with because it names a COMPANION member — a
 * static, in every target — or null when it names anything else.
 *
 * Present for every SPELLING of the same member, which is the whole point: `Card.Companion::isSet`,
 * `Card::isSet` and `Companion::isSet` name one static and have to emit one thing. The receiver's
 * shape cannot answer that, and both wrong answers came from asking it. A dotted `Card.Companion` is
 * not a name reference, so the object routing skipped it and the receiver's own TEXT was rendered —
 * `Card.Companion.isSet`, reaching through an object that does not exist at runtime. `Card::isSet` is
 * worse: its left side genuinely IS a type, so the unbound-member rewrite claimed it and turned
 * `Card.isSet(card)` into `card.isSet()`.
 */
fun KtCallableReferenceExpression.referenceStaticOwner(): String? =
    getUserData(KtoxLoweringPass.REFERENCE_STATIC_OWNER)

/**
 * Whether this loop's body contains a `continue` that targets THIS loop. A `continue` sitting inside
 * a nested loop belongs to that inner loop instead.
 *
 * A target language with no `continue` of its own has to emulate it (lua: `goto continue` plus a
 * trailing `::continue::` label), and that emulation changes the shape of the emitted loop body —
 * so the question is answered once, here, rather than re-walked per language.
 */
fun KtLoopExpression.bodyContinuesThisLoop(): Boolean {
    // A non-local `continue` for this loop is performed by the catch around its body.
    if (getUserData(KtoxLoweringPass.NON_LOCAL_EXIT_TARGET)?.kinds?.contains(JumpKind.CONTINUE) == true) return true
    val body = body ?: return false
    return PsiTreeUtil
        .findChildrenOfType(body, KtContinueExpression::class.java)
        .any { PsiTreeUtil.getParentOfType(it, KtLoopExpression::class.java) === this }
}

/**
 * Whether this `return` or `break` is a DIRECT statement of the body of a loop that also `continue`s — the
 * one position where a language emulating `continue` with a trailing marker emits that marker BEHIND the
 * jump (KTOX-ISSUES #211, fatal where the jump must END its block).
 *
 * A jump nested any deeper — an `if`/`when` branch, a `try` body, a lambda — closes its own block
 * before the marker and is unaffected.
 */
fun org.jetbrains.kotlin.psi.KtExpressionWithLabel.isDirectStatementOfContinuingLoop(): Boolean {
    val block = parent as? KtBlockExpression ?: return false
    // A loop body hangs off a container node, so the loop is not the block's direct parent — the
    // identity check against `body` is what proves this block IS the body.
    val loop = PsiTreeUtil.getParentOfType(block, KtLoopExpression::class.java) ?: return false
    return loop.body === block &&
        (loop.bodyContinuesThisLoop() || loop.getUserData(KtoxLoweringPass.LOOP_JUMP_TARGET)?.continues == true)
}

/**
 * Whether this lambda, which declares no parameter, takes Kotlin's implicit `it` and reads it.
 *
 * The frontend knows what each `it` in the body names, and the body's text does not:
 * `run { val it = xs.iterator(); it.next() }` names a local in a lambda that takes nothing, and a target that declared
 * the parameter as well declared the name twice (a SyntaxError in JS, which took the whole script with it). An `it`
 * the frontend could not bind (a call it could not resolve, a lambda a lowering wrote) counts as the lambda's own.
 */
fun KtLambdaExpression.takesImplicitIt(): Boolean {
    if (valueParameters.isNotEmpty()) return false
    val body = bodyExpression ?: return false
    return PsiTreeUtil
        .findChildrenOfType(body, KtNameReferenceExpression::class.java)
        .any { it.getReferencedName() == "it" && KtoxAnalysis.isImplicitParameterOf(it, this) != false }
}

/**
 * Whether a `return` leaves this lambda, from its own body or from a lambda nested in it. A recorded
 * target ([KtoxLoweringPass.RETURN_TARGET]) decides: the frontend's answer for a labelled return, the
 * lowering's for a return it wrote to deliver the lambda's result. An unresolved labelled return counts
 * when its label is one this lambda answers to (its own label, or the name of the call it is passed to),
 * so a doubt keeps the lambda a function of its own.
 */
fun KtLambdaExpression.isReturnTarget(): Boolean {
    val literal = functionLiteral
    val lambda = this
    val names =
        buildSet {
            (lambda.parent as? org.jetbrains.kotlin.psi.KtLabeledExpression)?.getLabelName()?.let { add(it) }
            val call = PsiTreeUtil.getParentOfType(lambda, org.jetbrains.kotlin.psi.KtCallExpression::class.java)
            if (call != null && call.lambdaArguments.any { it.getLambdaExpression() === lambda }) {
                call.calleeExpression?.text?.let { add(it) }
            }
        }
    return PsiTreeUtil.findChildrenOfType(bodyExpression, KtReturnExpression::class.java).any { ret ->
        ret.getUserData(KtoxLoweringPass.RETURN_TARGET)?.let { return@any it === literal }
        val label = ret.getLabelName() ?: return@any false
        label in names
    }
}

/**
 * Whether this statement stands as a VALUE when it ends a block whose value is used — not a
 * declaration, a loop, an assignment, or a jump (`return`/`throw`/`break`/`continue` leave instead).
 */
fun KtExpression.isValueTail(): Boolean =
    when (this) {
        is org.jetbrains.kotlin.psi.KtProperty, is org.jetbrains.kotlin.psi.KtDestructuringDeclaration,
        is KtLoopExpression, is KtReturnExpression, is org.jetbrains.kotlin.psi.KtThrowExpression,
        is org.jetbrains.kotlin.psi.KtBreakExpression, is KtContinueExpression,
        -> false
        is KtBinaryExpression ->
            operationToken !in
                setOf(KtTokens.EQ, KtTokens.PLUSEQ, KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ)
        else -> true
    }

/**
 * If this expression is an elvis whose right-hand side is a control-flow jump — `lhs ?: return`,
 * `lhs ?: throw …`, `lhs ?: break`, `lhs ?: continue` — returns `(lhs, jump)`; otherwise `null`.
 *
 * Such an elvis cannot be lowered to the usual `ktox_elvis(lhs, rhs)` expression form because the RHS
 * is a statement, not a value. Callers in statement position lower it to a null-guard instead.
 */
fun KtExpression.asElvisWithJump(): Pair<KtExpression, KtExpression>? {
    if (this !is KtBinaryExpression || operationToken != KtTokens.ELVIS) return null
    val rhs = right ?: return null
    val lhs = left ?: return null
    return if (rhs.isJumpExpression()) lhs to rhs else null
}

/**
 * Per-file line-start offsets for [kotlinLine]. It runs for every emitted statement (source maps,
 * error locations), and recomputing by COPYING the file prefix and counting newlines was O(file size)
 * time and garbage per call — one of the transpiler's hottest paths on large projects. Weak keys: an
 * entry dies with its PSI file.
 */
private val lineStartsCache =
    java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<org.jetbrains.kotlin.com.intellij.psi.PsiFile, LineStarts>(),
    )

/** A file's line starts and its text's length: what [kotlinLine] needs, read off the file's text ONCE. */
private class LineStarts(
    val starts: IntArray,
    val textLength: Int,
)

fun KtElement.kotlinLine(): Int {
    val file = containingFile ?: return 1
    // The file's text is read once: a factory-made file's `text` is a fresh copy of the whole file on every call,
    // and the source map asked for a line per statement - 15k copies of a 500 KB table (pocket2's UnitKVData).
    val lines =
        lineStartsCache.getOrPut(file) {
            val text = file.text ?: ""
            val list = ArrayList<Int>()
            list.add(0)
            for (i in text.indices) if (text[i] == '\n') list.add(i + 1)
            LineStarts(list.toIntArray(), text.length)
        }
    val starts = lines.starts
    val offset = textOffset.coerceIn(0, lines.textLength)
    val idx = java.util.Arrays.binarySearch(starts, offset)
    // Exact hit: the element starts a line (1-based index). Miss: the insertion point counts the
    // line starts at or before the offset — which IS the 1-based line number.
    return if (idx >= 0) idx + 1 else -idx - 1
}

/**
 * Returns the 1-based column number of this PSI element within its source line.
 *
 * Computed by finding the start of the line (the position after the last newline
 * before [KtElement.getTextOffset]) and measuring the distance to the element.
 */
fun KtElement.kotlinColumn(): Int {
    val text = containingFile.text ?: return 1
    val offset = textOffset.coerceIn(0, text.length)
    val lineStart = text.lastIndexOf('\n', offset - 1) + 1
    return offset - lineStart + 1
}

/**
 * Returns `true` when [KtCallExpression] has a lambda argument whose first parameter is a
 * destructuring declaration – e.g. `{ (k, v) -> … }`.
 */
val KtCallExpression.hasDestructuringLambdaArg: Boolean
    get() = destructuringLambdaArg != null

/**
 * The call's (trailing or first-argument) lambda when its first parameter is a DESTRUCTURING
 * declaration — `{ (k, v) -> … }` — else null. Language backends use the expression identity
 * to stamp routing decisions the lambda emitter must honor (e.g. positional record unpacking
 * for `List<Pair>` receivers vs the map (k, v)-callback form).
 */
val KtCallExpression.destructuringLambdaArg: KtLambdaExpression?
    get() {
        val lambda =
            lambdaArguments.firstOrNull()?.getLambdaExpression()
                ?: valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
        return lambda?.takeIf { it.valueParameters.firstOrNull()?.destructuringDeclaration != null }
    }

/**
 * Represents a flattened Kotlin null-safe access chain.
 *
 * Given `aaa?.bbb?.replace("a", "b")`:
 *  - [root] = `aaa`
 *  - [steps] = `[bbb, replace("a","b")]`
 *  - [elvisDefault] = `null`
 *
 * Given `aaa?.bbb ?: "x"`:
 *  - [root] = `aaa`
 *  - [steps] = `[bbb]`
 *  - [elvisDefault] = `"x"`
 */
data class NullSafeChain(
    val root: KtExpression,
    val steps: List<KtExpression>,
    val elvisDefault: KtExpression?,
)

/**
 * If [this] is a null-safe chain (optionally wrapped in `?:`), return the
 * flattened [NullSafeChain].  Returns `null` for any other expression shape.
 */
fun KtExpression?.extractNullSafeChain(): NullSafeChain? {
    val (chainExpression, default) =
        when {
            this is KtBinaryExpression && operationToken == KtTokens.ELVIS -> {
                Pair(left ?: return null, right)
            }

            this is KtSafeQualifiedExpression -> {
                Pair(this, null)
            }

            else -> {
                return null
            }
        }
    if (chainExpression !is KtSafeQualifiedExpression) return null
    val steps = mutableListOf<KtExpression>()
    var node: KtExpression = chainExpression
    while (node is KtSafeQualifiedExpression) {
        steps.add(0, node.selectorExpression ?: break)
        node = node.receiverExpression
    }
    return NullSafeChain(node, steps, default)
}

/**
 * Returns `true` when [this] is a call to a class constructor.
 */
fun KtCallExpression.isConstructorCall(): Boolean {
    if (isKnownConstructorCall()) return true

    // 1. Try to resolve the symbol to be certain.
    if (calleeExpression !is KtNameReferenceExpression) return false
    // The SOURCE callee name (lowering stamp): a renamed native like `Nessage` must not trip the
    // uppercase heuristic — constructor-ness is a property of the SOURCE symbol.
    val name = sourceCalleeName() ?: return false

    // We need the file transpiler context to resolve symbols properly.
    // If it's not available (e.g. from tests or simple PSI usage), we fall back to naming.
    val file = this.containingKtFile
    // This is a bit of a hack to get the transpiler if we're in the middle of transpilation
    // but the transpiler isn't passed everywhere.
    // In a real project, we'd have a BindingContext or similar.
    // For ktox, we can try to look at the project's allFiles if they were somehow attached.
    // But since this is a utility, we might have to rely on the heuristic if resolution fails.

    // 2. Naming-based heuristic (fallback): a call is considered a constructor call
    // if its callee name starts with an uppercase letter, UNLESS it's a known non-constructor.
    return name.isNotEmpty() && name[0].isUpperCase()
}

/** Cache for [isKnownConstructorCall], keyed by the resolved FQN (classpath shape is stable). */
private val knownConstructorCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

/**
 * Definitive (non-heuristic) check that the callee resolves on the classpath to a concrete,
 * instantiable class — i.e. the call really is a constructor regardless of its casing. This refines
 * the uppercase-name convention used by [isConstructorCall] (e.g. it catches an unconventionally
 * lowercase-named class), while deliberately excluding things that are NOT `ClassName(args)`
 * constructions:
 *  - interfaces / annotations / enums,
 *  - singleton `object`s (carry a static `INSTANCE` field, never called as `Foo(...)`),
 *  - `@JvmInline value class`es (static `constructor-impl`; ktox unwraps these to identity).
 *
 * Returns `false` for source-only types and unresolved names; [isConstructorCall]'s naming heuristic
 * still covers those. (No BindingContext is available in this PSI utility, so the classpath is the
 * authoritative source we can consult.)
 */
fun KtCallExpression.isKnownConstructorCall(): Boolean {
    val name = sourceCalleeName() ?: return false
    val fqn = resolveFqn(name, containingKtFile) ?: return false
    return knownConstructorCache.getOrPut(loaderScopedKey(fqn)) {
        val cls = forName(fqn) ?: return@getOrPut false
        !cls.isInterface &&
            !cls.isAnnotation &&
            !cls.isEnum &&
            cls.declaredFields.none {
                it.name == "INSTANCE" &&
                    java.lang.reflect.Modifier
                        .isStatic(it.modifiers)
            } &&
            cls.methods.none {
                it.name == "constructor-impl" &&
                    java.lang.reflect.Modifier
                        .isStatic(it.modifiers)
            } &&
            cls.declaredConstructors.any {
                java.lang.reflect.Modifier
                    .isPublic(it.modifiers)
            }
    }
}

/**
 * Returns `true` when [this] is a direct call to a list/array/set constructor
 * (e.g. `listOf(...)`, `mutableListOf(...)`, `arrayOf(...)`).
 */
val KtExpression?.isListConstructor: Boolean
    get() {
        if (this !is KtCallExpression) return false
        val name = sourceCalleeName()
        return name in KotlinMetadata.LIST_CONSTRUCTORS
    }

/**
 * Returns `true` when [this] is a direct call to a map constructor
 * (e.g. `mapOf(...)`, `mutableMapOf(...)`).
 */
val KtExpression?.isMapConstructor: Boolean
    get() {
        if (this !is KtCallExpression) return false
        val name = sourceCalleeName()
        return name in KotlinMetadata.MAP_CONSTRUCTORS
    }

/**
 * Returns `true` when [name] is declared as a local variable (property or parameter)
 * visible at this expression's position, without needing to resolve its type.
 *
 * Used to detect `invoke()` operator calls of the form `localVar(args)` where
 * [name] is a local variable rather than a named function.
 */
fun KtExpression.isLocalVariableName(name: String): Boolean {
    // The frontend's binding first: a reference it bound to a local declaration is one, and one it bound to a member or
    // a top-level declaration is not, whatever same-named declaration the scopes hold; the walk answers for a node it
    // did not analyze, and for a primary constructor's parameter, which it counts as the class's binding throughout.
    if (this is org.jetbrains.kotlin.psi.KtNameReferenceExpression && getReferencedName() == name) {
        KtoxAnalysis.bindsToLocalDeclaration(this)?.let { return it }
    }
    // The block's statements BEFORE the one holding this expression, by sibling order - what comparing every
    // statement's text offset with this one's answered, with no offset (a walk to the file's root each) and no list.
    var child: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = null
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = this
    while (current != null) {
        when (current) {
            is KtBlockExpression -> {
                if (child != null) {
                    if (precedingStatementBinds(child, name)) return true
                    // `val x = <init>` does not shadow references WITHIN its own initializer (`val parent = parent.valid`
                    // reads the MEMBER accessor on the RHS); a destructuring one holding this expression always counted.
                    if (child is KtDestructuringDeclaration && child.entries.any { it.name == name }) return true
                }
            }
            is KtFunctionLiteral -> {
                if (current.valueParameters.any { it.name == name }) return true
            }
            is KtNamedFunction -> {
                if (current.valueParameters.any { it.name == name }) return true
            }
            // A for-loop variable is a local binding for the whole loop (pocket2 KTOX-ISSUES #123:
            // `for (id in 0 until 12)` inside a view extending Panel — this guard missed the loop
            // parameter, so rewriteBareAccessorRead qualified the LOCAL into `this.id`, reading
            // the panel's ID STRING every iteration).
            is org.jetbrains.kotlin.psi.KtForExpression -> {
                val loop = current.loopParameter
                if (loop?.name == name) return true
                if (loop?.destructuringDeclaration?.entries?.any { it.name == name } == true) return true
            }
            is org.jetbrains.kotlin.psi.KtCatchClause -> {
                if (current.catchParameter?.name == name) return true
            }
            is KtClass -> {
                if (current.primaryConstructorParameters.any { it.name == name }) return true
            }
            // A setter's parameter (`set(value) { field = value.trim() }`) and a secondary constructor's are bindings
            // of their bodies as a function's are: a setter's `value` was qualified into another class's `this.value`.
            is org.jetbrains.kotlin.psi.KtPropertyAccessor -> {
                if (current.parameter?.name == name) return true
            }
            is org.jetbrains.kotlin.psi.KtSecondaryConstructor -> {
                if (current.valueParameters.any { it.name == name }) return true
            }
        }
        child = current
        current = astParentOf(current)
    }
    return false
}

/**
 * The PSI parent of [element], read off its AST node: the same parent as `element.parent`, without the stub checks a
 * stub-based element's `getParent()` makes on the way (a thread-local read each, millions of them a module, for the
 * scope walks below). A file's parent is its directory, which no scope walk reads.
 */
internal fun astParentOf(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): org.jetbrains.kotlin.com.intellij.psi.PsiElement? {
    if (element is org.jetbrains.kotlin.com.intellij.psi.PsiFile) return null
    return element.node?.treeParent?.psi ?: element.parent
}

/**
 * Whether a statement before [statement] in its block - a local `val`/`var`, or a destructuring declaration - binds
 * [name]: the sibling order a block's statements are in, read backwards from [statement].
 */
private fun precedingStatementBinds(
    statement: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
    name: String,
): Boolean {
    var node = statement.node?.treePrev
    while (node != null) {
        when (val earlier = node.psi) {
            is KtProperty -> if (earlier.name == name) return true
            is KtDestructuringDeclaration -> if (earlier.entries.any { it.name == name }) return true
        }
        node = node.treePrev
    }
    return false
}

/**
 * Per-file memo for [resolveLocalVariableType]: the walk re-runs its initializer-inference
 * chain (classpath return types, alias hops) at ~7ms a call, and every routing/
 * classification check re-asks for the SAME node — 22s of a 14s benchmark was this one
 * helper. Keyed by QUERY-NODE IDENTITY + name: a lowering rewrite replaces nodes, so a
 * stale entry can never be hit (new node = new key); the map dies with the file's PSI.
 */
private val LOCAL_VAR_TYPE_MEMO:
    org.jetbrains.kotlin.com.intellij.openapi.util.Key<
        java.util.concurrent.ConcurrentHashMap<Pair<KtExpression, String>, java.util.Optional<String>>,
    > =
    org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.localVarTypeMemo")

/**
 * Whether [varName] is bound by a LOCAL DECLARATION visible at this expression — a lambda
 * parameter (implicit `it` included), a function/accessor/catch parameter, a local `val`/`var`,
 * a destructuring entry, a `when` subject variable, or a loop variable.
 *
 * The point is to separate "I could not TYPE this name" from "this name might be a class or
 * object". A local binding is never a type name, so the receiver-name guess in
 * `KtoxResolution.getReceiverFqn` must not fire for one: guessing turns an UNKNOWN receiver into a
 * confidently WRONG fully-qualified name, which then disarms the unrenamed-emission guard and
 * leaves the emitted output depending on unrelated imports (#180).
 *
 * Deliberately name-only — the type is irrelevant here — and the walk stops at the enclosing class
 * (members and top-level declarations are not local bindings). That stop is also what bounds
 * [isBackingFieldKeyword]'s shadow question: Kotlin's `field` is the innermost binding inside an
 * accessor, and a class-level name can never take it.
 */
fun KtExpression.bindsToLocalDeclaration(varName: String): Boolean {
    fun binds(declaration: KtNamedDeclaration?): Boolean = declaration?.name == varName

    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = this
    while (current != null) {
        when (current) {
            is KtBlockExpression ->
                for (stmt in current.statements) {
                    if (stmt.textOffset >= textOffset) break
                    when (stmt) {
                        // Not in scope inside its OWN initializer — that reference reads the outer
                        // binding, exactly as [resolveLocalVariableTypeInner] treats it.
                        is KtProperty -> if (binds(stmt) && !stmt.textRange.contains(textOffset)) return true
                        is KtDestructuringDeclaration -> if (stmt.entries.any(::binds)) return true
                        else -> Unit
                    }
                }
            // An implicit `it` exists only when the literal declares no parameters of its own.
            is KtFunctionLiteral ->
                if (current.valueParameters.any(::binds) ||
                    (varName == "it" && current.valueParameters.isEmpty())
                ) {
                    return true
                }
            is KtNamedFunction -> if (current.valueParameters.any(::binds)) return true
            is KtPropertyAccessor -> if (current.valueParameters.any(::binds)) return true
            is KtCatchClause -> if (binds(current.catchParameter)) return true
            is KtForExpression ->
                if (binds(current.loopParameter) ||
                    current.destructuringDeclaration?.entries?.any(::binds) == true
                ) {
                    return true
                }
            is org.jetbrains.kotlin.psi.KtWhenExpression -> if (binds(current.subjectVariable)) return true
            is KtClassOrObject -> return false
            else -> Unit
        }
        current = current.parent
    }
    return false
}

/**
 * Whether this reference IS Kotlin's `field` keyword — the backing field of the property accessor it
 * sits in — rather than one of the three other things that spell the same soft keyword: a member of
 * something else (`x.field`), a CALL of something merely NAMED `field`, or a use of a binding
 * declared inside the accessor that shadows the keyword.
 *
 * The ONE definition of the question, and the reason it has to be a question about the TREE: the
 * three backends each answered it with a `Regex("\\bfield\\b")` and each rewrote all four shapes
 * alike, which is pocket2 KTOX-ISSUES #244 and #251. The lowering rewrites what this accepts; C++
 * asks it of a whole accessor through [usesBackingField].
 */
fun KtNameReferenceExpression.isBackingFieldKeyword(): Boolean {
    if (getReferencedName() != BACKING_FIELD_KEYWORD) return false
    val parent = parent
    if (parent is KtQualifiedExpression && parent.selectorExpression === this) return false
    if (parent is KtCallExpression && parent.calleeExpression === this) return false
    if (parent is org.jetbrains.kotlin.psi.KtValueArgumentName) return false
    if (enclosingPropertyAccessor() == null) return false
    return !bindsToLocalDeclaration(BACKING_FIELD_KEYWORD)
}

/**
 * Whether this accessor reads or writes its property's backing field — Kotlin's `field`, which the
 * lowering both rewrites and stamps ([KtoxLoweringPass.ACCESSOR_USES_BACKING_FIELD]).
 *
 * The stamp is the answer on a LOWERED tree, where the references themselves no longer exist. An
 * unlowered tree is asked directly, through the same predicate the lowering gates on.
 */
fun KtPropertyAccessor?.usesBackingField(): Boolean {
    if (this == null) return false
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) {
        return getUserData(KtoxLoweringPass.ACCESSOR_USES_BACKING_FIELD) == true
    }
    return PsiTreeUtil
        .findChildrenOfType(this, KtNameReferenceExpression::class.java)
        .any { it.isBackingFieldKeyword() }
}

/** The [KtPropertyAccessor] this element sits inside, or null when it sits in none. */
fun org.jetbrains.kotlin.com.intellij.psi.PsiElement.enclosingPropertyAccessor(): KtPropertyAccessor? =
    PsiTreeUtil.getParentOfType(this, KtPropertyAccessor::class.java, true)

/** Kotlin's soft keyword for a property's backing field, inside an accessor body. */
private const val BACKING_FIELD_KEYWORD = "field"

/**
 * Attempt to resolve the declared type of variable [varName] visible
 * at [context] by scanning enclosing blocks, function parameters, and class properties.
 */
fun KtExpression.resolveLocalVariableType(varName: String): String? =
    KtoxTiming.count("resolveLocalVariableType") {
        val file = containingKtFile
        val memo =
            file.getUserData(LOCAL_VAR_TYPE_MEMO)
                ?: java.util.concurrent.ConcurrentHashMap<Pair<KtExpression, String>, java.util.Optional<String>>()
                    .also { file.putUserData(LOCAL_VAR_TYPE_MEMO, it) }
        // Plain get/put (NOT computeIfAbsent): the alias-hop path recurses into this
        // function, and CHM forbids recursive updates. The compute is idempotent, so a
        // racing double-compute is harmless.
        val key = this to varName
        memo[key]?.let { return@count it.orElse(null) }
        val computed = java.util.Optional.ofNullable(resolveLocalVariableTypeInner(varName))
        memo[key] = computed
        computed.orElse(null)
    }

/**
 * The function-local `val`/`var` DECLARATION that [varName] reads at this position, or null when the
 * name binds to something else (a parameter, a loop variable, a member, an unresolvable outer symbol).
 *
 * [resolveLocalVariableType] answers "what TYPE is it", which is null for an untyped local whose
 * initializer no inference rule covers; a caller that wants to inspect the initializer ITSELF (e.g.
 * integer-ness of `val n = if (c) a else b`) needs the declaration node instead. Scope rules match
 * [resolveLocalVariableTypeInner]'s block scan: only statements ABOVE the reader, and never the
 * property whose own initializer we are inside (there the name reads the OUTER binding).
 */
fun KtExpression.resolveLocalPropertyDeclaration(varName: String): KtProperty? {
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = this
    while (current != null) {
        when (current) {
            is KtBlockExpression ->
                for (stmt in current.statements) {
                    if (stmt.textOffset >= textOffset) break
                    val prop = stmt as? KtProperty ?: continue
                    if (prop.name != varName || prop.textRange.contains(textOffset)) continue
                    return prop
                }
            // A parameter of the same name SHADOWS any outer local — the name is not a property
            // here, so stop rather than walking past it into a declaration that is not what runs.
            is KtFunctionLiteral ->
                if (current.valueParameters.any { it.name == varName } ||
                    (varName == "it" && current.valueParameters.isEmpty())
                ) {
                    return null
                }
            is KtNamedFunction -> if (current.valueParameters.any { it.name == varName }) return null
            is KtForExpression -> if (current.loopParameter?.name == varName) return null
        }
        current = current.parent
    }
    return null
}

/**
 * What REBINDS the implicit `this` at an element: a receiver-binding scope-function call
 * (`x.apply { }` / `x.run { }` / `with(x) { }`), or a lambda literal that binds a receiver of
 * its own (`T.() -> R`, the user-DSL block shape). Kotlin's innermost-receiver rule: the
 * nearest one wins.
 */
sealed class ThisRebinding {
    data class ScopeCall(
        val name: String,
        val call: org.jetbrains.kotlin.psi.KtCallExpression,
    ) : ThisRebinding()

    data class ReceiverLambda(
        val lambda: org.jetbrains.kotlin.psi.KtLambdaExpression,
        val receiverFqn: String,
    ) : ThisRebinding()
}

/**
 * The innermost [ThisRebinding] enclosing this element — or null when `this` is the
 * member/extension receiver (named-function boundary) or only it-binding lambdas enclose it
 * (those pass `this` through). Purely structural + the lowering's SCOPE_FUNCTION and
 * RECEIVER_LAMBDA stamps — never resolves names, so emitters may use it.
 */
fun org.jetbrains.kotlin.psi.KtElement.innermostThisRebinding(): ThisRebinding? {
    var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = parent
    while (cur != null) {
        if (cur is org.jetbrains.kotlin.psi.KtNamedFunction) return null
        if (cur is org.jetbrains.kotlin.psi.KtFunctionLiteral) {
            (cur.parent as? org.jetbrains.kotlin.psi.KtLambdaExpression)?.thisRebinding()?.let { return it }
            // It-binding scope call or plain lambda: `this` passes through — keep walking.
        }
        cur = cur.parent
    }
    return null
}

/**
 * What this lambda literal rebinds `this` to for its body: a stdlib scope function's receiver
 * (the SCOPE_FUNCTION-classified `apply`/`run`/`with` — their emitted shapes own the binding),
 * else a receiver of its own (RECEIVER_LAMBDA, the frontend's `T.() -> R` typing), else null.
 */
fun org.jetbrains.kotlin.psi.KtLambdaExpression.thisRebinding(): ThisRebinding? {
    val call =
        when (val lambdaParent = parent) {
            is org.jetbrains.kotlin.psi.KtLambdaArgument ->
                lambdaParent.parent as? org.jetbrains.kotlin.psi.KtCallExpression
            is org.jetbrains.kotlin.psi.KtValueArgument ->
                lambdaParent.parent?.parent as? org.jetbrains.kotlin.psi.KtCallExpression
            else -> null
        }
    when (val scopeName = call?.getUserData(KtoxLoweringPass.SCOPE_FUNCTION)) {
        "apply", "run" -> {
            // Only the QUALIFIED forms bind a receiver (bare `run { }` is a block).
            val qualified = call.parent as? org.jetbrains.kotlin.psi.KtQualifiedExpression
            if (qualified != null && qualified.selectorExpression === call) {
                return ThisRebinding.ScopeCall(scopeName, call)
            }
        }
        "with" -> {
            val receiverArg = call.valueArguments.firstOrNull()?.getArgumentExpression()
            if (receiverArg != null && receiverArg !is org.jetbrains.kotlin.psi.KtLambdaExpression) {
                return ThisRebinding.ScopeCall(scopeName, call)
            }
        }
    }
    return getUserData(KtoxLoweringPass.RECEIVER_LAMBDA)?.let { ThisRebinding.ReceiverLambda(this, it) }
}

/**
 * How many rebinding lambdas enclose this element, up to the named-function boundary — the
 * innermost included, 0 outside any. An emitter that binds each receiver under its own name
 * keys the name on this, so nested blocks never shadow each other.
 */
fun org.jetbrains.kotlin.psi.KtElement.thisRebindingDepth(): Int {
    var depth = 0
    var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = parent
    while (cur != null) {
        if (cur is org.jetbrains.kotlin.psi.KtNamedFunction) return depth
        if (cur is org.jetbrains.kotlin.psi.KtFunctionLiteral) {
            if ((cur.parent as? org.jetbrains.kotlin.psi.KtLambdaExpression)?.thisRebinding() != null) depth++
        }
        cur = cur.parent
    }
    return depth
}

/** Whether something rebinds `this` at this element (see [innermostThisRebinding]) — emitters render `this` as the bound `self` then. */
fun org.jetbrains.kotlin.psi.KtElement.rebindsThis(): Boolean = innermostThisRebinding() != null

/**
 * The RECEIVER-BINDING scope-function call whose lambda rebinds `this` at this element, as
 * (scope name, call) — null when a receiver lambda of the user's own is nearer, or nothing
 * rebinds. Callers deciding the RECEIVER TYPE go through
 * [KtoxResolution.scopeFunctionReceiverFqnAt], which answers both shapes.
 */
fun org.jetbrains.kotlin.psi.KtElement.rebindingScopeCall(): Pair<String, org.jetbrains.kotlin.psi.KtCallExpression>? =
    (innermostThisRebinding() as? ThisRebinding.ScopeCall)?.let { it.name to it.call }

/** Memo for [propertyInferredType], keyed by PROPERTY node identity (position-stable). */
private val PROPERTY_TYPE_MEMO:
    org.jetbrains.kotlin.com.intellij.openapi.util.Key<
        java.util.concurrent.ConcurrentHashMap<KtProperty, java.util.Optional<String>>,
    > =
    org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.propertyTypeMemo")

/**
 * The declared or initializer-inferred type of local [prop] — the full inference chain
 * that used to run inline per QUERY, memoized per PROPERTY: the answer depends only on
 * the property and what precedes IT, so every reader below it shares one compute
 * (queries are mostly unique nodes, so query-keyed memoization missed).
 */
private fun KtExpression.propertyInferredType(
    prop: KtProperty,
    varName: String,
): String? {
    val file = prop.containingKtFile
    val memo =
        file.getUserData(PROPERTY_TYPE_MEMO)
            ?: java.util.concurrent.ConcurrentHashMap<KtProperty, java.util.Optional<String>>()
                .also { file.putUserData(PROPERTY_TYPE_MEMO, it) }
    memo[prop]?.let { return it.orElse(null) }
    val computed = java.util.Optional.ofNullable(computePropertyInferredType(prop, varName))
    memo[prop] = computed
    return computed.orElse(null)
}

private fun KtExpression.computePropertyInferredType(
    prop: KtProperty,
    varName: String,
): String? {
    // An explicit type annotation always wins.
    prop.typeReference
        ?.text
        ?.cleanType()
        ?.let { return it }
    // A cast initializer `val x = expr as T` / `as? T` — the cast names the type authoritatively
    // (e.g. `val u = entIndexToHScript(i) as? BaseNPC` → BaseNPC), so members/overloads on `x`
    // resolve against T instead of degrading to a bare access.
    (prop.initializer as? KtBinaryExpressionWithTypeRHS)?.let { cast ->
        if (cast.operationReference.text in setOf("as", "as?")) {
            cast.right
                ?.text
                ?.cleanType()
                ?.let { return it }
        }
    }
    // A `.toInt()` / `.toLong()` / `.toShort()` / `.toByte()` initializer names its own integer
    // type authoritatively, regardless of the receiver's type (which the classpath step below may
    // fail to resolve, e.g. an engine-typealias `Number`). Lets `val n = x.toInt(); n and MASK` lower to a
    // bitwise op without an explicit `: Int` hint.
    integerConversionInitializerType(prop.initializer)?.let { return it }
    // A `.toSet()` / `.toMutableSet()` initializer names its collection kind authoritatively —
    // independent of whether the stdlib extension's return type resolves from the classpath.
    setConversionInitializerType(prop.initializer)?.let { return it }
    // The initializer's actual (classpath-resolved) return type must beat the constructor-name
    // guess further down — otherwise `val x = foo()` is mistyped as a phantom type literally
    // named `foo` (the callee), and every @NativeName member access on `x` silently degrades.
    // Order: dot-qualified call/property, bare (receiver-less) call, elvis array, bare alias.
    inferTypeFromDotQualifiedInitializer(prop, this)?.let { return it }
    // Bare function-call initializer, e.g. `val x = spawnFoo()` → spawnFoo's return type.
    inferTypeFromCallInitializer(prop, this)?.let { return it }
    // Array-access initializer wrapped in Elvis, e.g. `val x = arr["key"] ?: throw`.
    inferTypeFromElvisArrayAccess(prop, this)?.let { return it }
    // Plain list-index initializer, e.g. `val spec = roster[i]` where `roster: List<Spec>` →
    // element type `Spec`. Without this the local is untyped and a member access on it (e.g.
    // `spec.unitName`) can't be resolved against the element type, so an unrelated same-named
    // @NativeName accessor could hijack it.
    inferTypeFromArrayAccessInitializer(prop)?.let { return it }
    // Bare-name alias, e.g. `val x = y` where `y` is another local / parameter / member.
    // (Enables value-class `.value` identity lowering and @NativeName resolution on an aliased
    // local copied from a nullable field, e.g. `val current = item` for `item: EntityIndex?`.)
    // The hop resolves from the PROPERTY's own position (not the query site) so the memoized
    // answer is the same for every reader below it.
    val aliasedInit = prop.initializer
    val aliased = (aliasedInit as? KtNameReferenceExpression)?.getReferencedName()
    if (aliased != null && aliased != varName) {
        aliasedInit.resolveLocalVariableType(aliased)?.let { return it }
    }
    // Last resort: a constructor / collection-factory call names its type after the callee
    // (`val x = Foo()` → Foo, `val xs = mutableListOf()` → MutableList). Only reached when the
    // initializer's return type could not be resolved from the classpath above.
    return resolveTypeFromProperty(prop)
}

private fun KtExpression.resolveLocalVariableTypeInner(varName: String): String? {
    // 1. Scan enclosing blocks for local properties: the statements BEFORE the one holding this expression, by sibling
    // order. The local is not in scope within its OWN initializer - the reference there reads the outer binding (member
    // accessor / outer local) - and a block declares a name once, so the nearest is the one.
    var child: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = null
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = this
    while (current != null) {
        if (current is KtBlockExpression) {
            var node = child?.node?.treePrev
            while (node != null) {
                val prop = node.psi as? KtProperty
                if (prop != null && prop.name == varName) propertyInferredType(prop, varName)?.let { return it }
                node = node.treePrev
            }
        } else if (current is KtFunctionLiteral) {
            // Explicitly typed lambda parameters: { hero: PlayerController -> hero.prop }
            for (param in current.valueParameters) {
                if (param.name == varName) {
                    val typeRef = param.typeReference
                    if (typeRef != null) return typeRef.text.cleanType()
                }
            }
            // Implicit 'it': infer element type by walking the dot-call chain backwards.
            // Handles chains of arbitrary length.  Runs when the lambda has no explicit
            // parameters (Kotlin's implicit `it`) OR when the single explicit parameter is
            // named `it` but has no type annotation (e.g. `{ it -> it.prop }`).
            val isImplicitIt = varName == "it" && current.valueParameters.isEmpty()
            // ANY sole untyped named param binds the same value the implicit `it` would
            // (`unit.takeIf { u -> !u.isNull }` types `u` as the receiver) - the inference is
            // positional, not keyed on the name `it`.
            val isSoleUntypedParam =
                current.valueParameters.size == 1 &&
                    current.valueParameters[0].name == varName &&
                    current.valueParameters[0].typeReference == null
            if (isImplicitIt || isSoleUntypedParam) {
                val inferred = inferImplicitItType(current)
                if (inferred != null) return inferred
            }
            // Not a collection chain: the type the frontend gave the parameter, inferred from the
            // called function's signature whatever generics it unified — `listenToGameEvent(
            // ENTITY_KILLED, { event -> … })` binds `event` to the EventKey's payload type. The
            // declared-signature walk (source or JAR) is the answer for a literal analysis never saw.
            val untypedIndex =
                if (isImplicitIt) 0 else current.valueParameters.indexOfFirst { it.name == varName && it.typeReference == null }
            if (untypedIndex >= 0) {
                KtoxAnalysis.lambdaParameterTypeFqn(current, untypedIndex)?.let { return it }
                inferLambdaParamTypeFromCallee(current, untypedIndex)?.let { return it }
            }
        } else if (current is KtNamedFunction) {
            for (param in current.valueParameters) {
                if (param.name == varName) {
                    val typeRef = param.typeReference
                    if (typeRef != null) return typeRef.text.cleanType()
                }
            }
        } else if (current is KtForExpression) {
            // `for (u in benchUnits)` — the loop variable's type is the range's ELEMENT type.
            // Untyped loop variables were invisible to inference, so value-class member reads
            // on them survived as dangling accesses (pocket2 KTOX-ISSUES #44).
            val loopParam = current.loopParameter
            if (loopParam?.name == varName) {
                loopParam.typeReference?.text?.cleanType()?.let { return it }
                current.loopRange?.let { range ->
                    inferReceiverElementType(range, this)?.let { return it }
                }
            }
        } else if (current is KtClassOrObject) {
            // Check primary constructor parameters if it's a class
            if (current is KtClass) {
                for (param in current.primaryConstructorParameters) {
                    if (param.name == varName) {
                        val typeRef = param.typeReference
                        if (typeRef != null) return typeRef.text.cleanType()
                    }
                }
            }
            // Check declarations
            for (decl in current.declarations) {
                val prop = decl as? KtProperty ?: continue
                if (prop.name == varName) {
                    val type = resolveTypeFromProperty(prop)
                    if (type != null) return type
                }
            }
        }
        child = current
        current = astParentOf(current)
    }
    // Fallback: search anywhere in the project files for declarations (symbol resolution)
    val file = this.containingKtFile
    // Check all files in the project context
    for (f in listOf(file)) {
        for (decl in f.declarations) {
            if (decl is KtProperty && decl.name == varName) {
                val type = resolveTypeFromProperty(decl)
                if (type != null) return type
            }
            if (decl is KtClassOrObject && decl.name == varName) {
                return decl.name
            }
        }
    }
    return null
}

/**
 * If [prop] has a dot-qualified initializer — either a method call
 * (`val x = receiver.method(args)`) or a property read (`val x = receiver.property`) —
 * infers [x]'s type by:
 * 1. Resolving the receiver's type via [context]'s [resolveLocalVariableType].
 * 2. Resolving the receiver type's FQN from the containing file's imports.
 * 3. Querying classpath reflection for the method's (or property getter's) return type.
 *
 * A trailing `!!` on the initializer (e.g. `val x = receiver.method(args)!!`) is stripped
 * before inspection so that not-null assertions do not prevent type inference.
 * A trailing `?: throw/default` (Elvis) is also stripped, e.g.
 * `val x = receiver.method(args) ?: throw Exception()`.
 *
 * Returns the canonical class name of the inferred type, or `null` when it cannot be resolved.
 */
private fun inferTypeFromDotQualifiedInitializer(
    prop: KtProperty,
    context: KtExpression,
): String? {
    // Strip !! and also unwrap the LHS of any Elvis (`?: rhs`) so that:
    //   val x = obj.method(args) ?: throw   →  treated as val x = obj.method(args)
    val rawInit = stripNotNullAssertions(prop.initializer)
    val init =
        if (rawInit is KtBinaryExpression && rawInit.operationToken == KtTokens.ELVIS) {
            stripNotNullAssertions(rawInit.left)
        } else {
            rawInit
        }
    val dotExpr = init as? KtDotQualifiedExpression ?: return null
    return inferDotQualifiedExpressionType(dotExpr, context)
}

/**
 * The type of a `receiver.method(args)` / `receiver.property` expression, resolved via classpath
 * reflection on the receiver's type. The receiver may itself be a chain (`a.b().c`) — its type is
 * resolved recursively via [inferExpressionType]. Returns the canonical return/getter type, or null.
 */
private fun inferDotQualifiedExpressionType(
    dotExpr: KtDotQualifiedExpression,
    context: KtExpression,
): String? {
    // A lowered accessor call carries its RESOLVED type (stamped at lowering).
    dotExpr.getUserData(KtoxLoweringPass.RETURN_TYPE_FQN)?.let { return it }
    // A terminal op that returns a single ELEMENT (`firstOrNull`, `find`, `getOrNull`, …) yields the
    // chain's element type — `val a = (0 until n).mapNotNull { … }.firstOrNull { … }` types `a` as the
    // mapped element, so its @NativeName members resolve at later use sites.
    (dotExpr.selectorExpression as? KtCallExpression)?.let { sel ->
        val op = sel.sourceCalleeName()
        if (op in ELEMENT_RETURNING_OPS) {
            inferReceiverElementType(dotExpr.receiverExpression, context)?.let { return it }
        }
        // Fixed-return stdlib ops name their own result type (`split` → List, `trim` → String).
        // Only for calls the lowering classified as STDLIB (a user member sharing the name is not);
        // checked BEFORE classpath member resolution so Java's `String.split` member (String[])
        // can't shadow the Kotlin extension's List.
        if (op != null && sel.isStdlibEligibleCall()) {
            KotlinMetadata.STDLIB_FIXED_RETURN_TYPES[op]?.let { return it }
        }
    }
    val receiverFqn = resolveReceiverFqnForType(dotExpr.receiverExpression, context) ?: return null
    // The member is either a method call (`receiver.method(args)`) or a property read
    // (`receiver.property`).  Resolve the return type of the method, or of the property's
    // getter — trying the JVM getter name (`getXxx`), then the bare name, then the Boolean
    // `isXxx` form, mirroring getReceiverFqn's property resolution.
    return when (val selector = dotExpr.selectorExpression) {
        is KtCallExpression -> {
            val funcName =
                selector.sourceCalleeName()
                    ?: return null
            resolveMethodReturnTypeFromClasspath(receiverFqn, funcName)
                // SOURCE owner (`UnitUtil.clone(...)` where UnitUtil is a source object) —
                // classpath reflection cannot see it (pocket2 KTOX-ISSUES #44).
                ?: sourceMemberFunctionReturnType(receiverFqn, funcName)
        }

        is KtNameReferenceExpression -> {
            val propName = selector.getReferencedName()
            // Deep walk: source declarations, kotlin metadata (value-class faithful), JVM
            // getter/is-getter/field reflection, source supertypes.
            resolveMemberPropertyTypeDeepFrom(receiverFqn, propName)
        }

        else -> null
    }
}

/** The FQN of a receiver expression's type, for a classpath member lookup on it. */
private fun resolveReceiverFqnForType(
    receiver: KtExpression,
    context: KtExpression,
): String? {
    val receiverType =
        when (receiver) {
            // When the receiver is a local variable, resolve its declared type; when it is an imported
            // object or class (not a local) fall back to the receiver name as the type hint (resolved
            // via imports below).
            is KtNameReferenceExpression ->
                context.resolveLocalVariableType(receiver.getReferencedName())
                    ?: receiver.getReferencedName()
            // `this.member` — the enclosing class, so `val caster = this.caster` (an inherited
            // classpath member) types like any other receiver (pocket2 KTOX-ISSUES #44).
            is KtThisExpression ->
                PsiTreeUtil.getParentOfType(receiver, KtClassOrObject::class.java)?.name ?: return null
            else -> inferExpressionType(receiver, context) ?: return null
        }
    if (receiverType.contains('.')) return receiverType
    val file = context.containingKtFile
    for (import in file.writtenImportDirectives()) {
        val importFqn = import.importedFqName?.asString() ?: continue
        if (importFqn.endsWith(".$receiverType") || importFqn == receiverType) return importFqn
    }
    val pkg = file.packageFqName.asString()
    return if (pkg.isNotEmpty()) "$pkg.$receiverType" else receiverType
}

/**
 * The type of an arbitrary expression — a local/param/member reference, a bare or dotted call, or a
 * list index. Used to type a `.map { … }` lambda body (so a `.mapNotNull { foo(it) }.firstOrNull { … }`
 * chain can carry an element type into the trailing lambda's implicit `it`). Returns null when unknown.
 */
private fun inferExpressionType(
    expr: KtExpression?,
    context: KtExpression,
): String? {
    return when (val e = stripNotNullAssertions(expr)) {
        is KtNameReferenceExpression ->
            context.resolveLocalVariableType(e.getReferencedName())
                // A bare MEMBER property read. The local walk answers for locals and params, and
                // a member's DECLARED type is just as source-visible — but nothing asked for it,
                // so `private val mine: List<X> get() = …` was an unknown type and `mine + theirs`
                // lowered to lua ARITHMETIC on two tables (#202's family: getter-backed members
                // have no initializer for the initializer-walk to read).
                ?: findDeclaringProperty(context, e.getReferencedName())?.typeReference?.text?.cleanType()
        is KtDotQualifiedExpression -> inferDotQualifiedExpressionType(e, context)
        is KtCallExpression -> {
            val fn = e.sourceCalleeName() ?: return null
            sourceFunctionDeclaredReturnType(e, fn)
                ?: resolveTopLevelFunctionReturnType(context.containingKtFile, fn)
                // A GETTER call standing in for a property read. A getter-backed member
                // (`val mine: List<X> get() = …`) is emitted as `getMine()`, and by the time a
                // consumer asks what it is, the name of the property is gone — so the type was
                // unknown and `mine + theirs` lowered to lua ARITHMETIC on two tables. The
                // property's DECLARED type is right there in source; this is what asks for it.
                ?: getterBackedPropertyType(e, fn, context)
                // A constructor call `Foo(...)` (uppercase convention) names its own type.
                ?: fn.takeIf { it.firstOrNull()?.isUpperCase() == true }?.cleanType()
        }

        is KtArrayAccessExpression -> {
            val arrRef = e.arrayExpression as? KtNameReferenceExpression ?: return null
            findDeclaringProperty(arrRef, arrRef.getReferencedName())
                ?.let { collectionPropertyElementType(it) }
        }

        else -> null
    }
}

/**
 * The DECLARED type of the property a GETTER call reads — `getMine()` → the type of `val mine`.
 *
 * A getter-backed member has no initializer for the property walks to read, and by the time it
 * reaches a consumer it is a call whose name no source function answers, so its type was simply
 * unknown. That is how `mine + theirs` on two `List<X>` members lowered to lua arithmetic
 * (pocket2 KTOX-ISSUES #200/#202). Both spellings resolve: the emitted `getMine()` and the source
 * name itself, since which one a consumer sees depends on where in the pipeline it asks.
 */
private fun getterBackedPropertyType(
    call: KtCallExpression,
    fn: String,
    context: KtExpression,
): String? {
    if (call.valueArguments.isNotEmpty()) return null
    val propertyName =
        when {
            fn.startsWith("get") && fn.length > 3 -> fn.removePrefix("get").replaceFirstChar { it.lowercaseChar() }
            else -> fn
        }
    return findDeclaringProperty(context, propertyName)?.typeReference?.text?.cleanType()
}

/**
 * The DECLARED return type of a SOURCE function a bare call [call] to [fn] resolves to: the
 * enclosing classes/objects walked inside-out (a member call), then the file's top level. Only an
 * EXPLICIT return type counts - expression-bodied inference is out of scope here.
 */
private fun sourceFunctionDeclaredReturnType(
    call: KtCallExpression,
    fn: String,
): String? {
    var scope: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = call.parent
    while (scope != null) {
        if (scope is KtClassOrObject) {
            scope.declarations
                .filterIsInstance<KtNamedFunction>()
                .firstOrNull { it.name == fn && it.typeReference != null }
                ?.let { return it.typeReference!!.text.cleanType() }
        }
        scope = scope.parent
    }
    return call.containingKtFile.declarations
        .filterIsInstance<KtNamedFunction>()
        .firstOrNull { it.name == fn && it.typeReference != null }
        ?.typeReference
        ?.text
        ?.cleanType()
}

/** Terminal collection operators that return a single ELEMENT (its type = the chain's element type). */
private val ELEMENT_RETURNING_OPS =
    setOf(
        "firstOrNull", "first", "last", "lastOrNull", "find", "findLast", "single", "singleOrNull",
        "getOrNull", "random", "randomOrNull", "maxByOrNull", "minByOrNull", "elementAtOrNull",
    )

/** Collection operators that TRANSFORM the element type: the new element = the lambda body's type. */
private val ELEMENT_MAPPING_OPS =
    setOf("map", "mapNotNull", "mapIndexed", "mapIndexedNotNull", "flatMap")

/** Collection operators that PRESERVE the element type: the element = the receiver's element type. */
private val ELEMENT_PRESERVING_OPS =
    setOf(
        "filter", "filterNot", "filterNotNull", "sortedBy", "sortedByDescending", "sorted",
        "take", "takeLast", "takeWhile", "drop", "dropLast", "reversed", "distinct", "distinctBy",
        "toList", "toMutableList", "onEach", "shuffled", "asSequence", "asIterable", "toSet",
    )

/**
 * The element type produced by a collection-chain [receiver] feeding a trailing lambda — e.g. for
 * `(0 until n).mapNotNull { unit.getAbilityByIndex(it) }.firstOrNull { … }`, the `firstOrNull` receiver is
 * the `.mapNotNull { … }` chain, whose element type is the lambda body's type (the ability). Mapping ops
 * take the lambda body's type; element-preserving ops recurse into their receiver; otherwise falls back to
 * a cast in the chain, the receiver call's return element type, or a collection variable's element type.
 */
private fun inferReceiverElementType(
    receiver: KtExpression,
    context: KtExpression,
): String? {
    if (receiver is KtDotQualifiedExpression) {
        val call = receiver.selectorExpression as? KtCallExpression
        val opName = call?.sourceCalleeName()
        if (call != null && opName in ELEMENT_MAPPING_OPS) {
            val lambda =
                call.lambdaArguments.firstOrNull()?.getLambdaExpression()
                    ?: (call.valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression)
            val body = lambda?.functionLiteral?.bodyExpression
            // The body statement resolves in ITS OWN scope (not the downstream literal's): the
            // `it` of `.map { it }` is invisible from the trailing lambda, so anchoring there
            // broke the identity-map chain (`BOARDS.values.map { it }.filter { b -> … }`).
            body?.statements?.lastOrNull()?.let { tail -> inferExpressionType(tail, tail) }?.let { return it }
        }
        if (opName in ELEMENT_PRESERVING_OPS) {
            inferReceiverElementType(receiver.receiverExpression, context)?.let { return it }
        }
        // `.values` / `.keys` on a Map-typed receiver: the element is the map's value/key TYPE
        // ARGUMENT — `BOARDS.values.map { it }` types `it` as the map's value type. An untyped
        // chain here left value-class member reads dangling (pocket2 KTOX-ISSUES #44).
        val propSel = (receiver.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
        if (propSel == "values" || propSel == "keys") {
            declaredTypeTextOf(receiver.receiverExpression, context)?.let { mapType ->
                mapSideTypeArgument(mapType, valueSide = propSel == "values")?.let { return it }
            }
        }
    }
    // Fallbacks: a `.map { it as T }` cast in the chain, the receiver function's List<T> return type, or
    // a collection variable `roster.firstOrNull { … }` where `roster: List<T>` / `= listOf(T(...))`.
    findElementTypeInChain(receiver)?.let { return it }
    inferElementTypeFromCallReceiver(receiver, context)?.let { return it }
    if (receiver is KtNameReferenceExpression) {
        findDeclaringProperty(receiver, receiver.getReferencedName())?.let { prop ->
            collectionPropertyElementType(prop)?.let { return it }
            // A local bound to a collection CHAIN (`val kit = (0 until n).mapNotNull { … }.filter
            // { … }`): the element type flows through the initializer chain exactly as it would for
            // a directly-chained receiver — `kit.firstOrNull { it.… }` types `it` the same either way.
            (stripNotNullAssertions(prop.initializer) as? KtDotQualifiedExpression)
                ?.let { inferReceiverElementType(it, context) }
                ?.let { return it }
        }
        // A typed PARAMETER as the collection receiver (`units: List<PocketUnit>` →
        // `units.map { u -> … }`): the declared param type carries the element — the property
        // scans above cannot see parameters, and the general type resolver strips generics.
        rawDeclaredParamTypeTextOf(receiver, receiver.getReferencedName())
            ?.let(::extractCollectionElementType)
            ?.let { return qualifyAgainstDeclaringFile(it, receiver.containingKtFile) }
        // INHERITED member collection (`benchUnits` declared on a supertype interface) — the
        // enclosing-class scan above can't see supertype members (pocket2 KTOX-ISSUES #44).
        PsiTreeUtil.getParentOfType(receiver, KtClassOrObject::class.java)?.let { enclosing ->
            val enclosingName = enclosing.name ?: return@let
            val ownerFqn = qualifyAgainstDeclaringFile(enclosingName, enclosing.containingKtFile)
            resolveMemberPropertyTypeDeepFrom(ownerFqn, receiver.getReferencedName())
                ?.let(::extractCollectionElementType)
                ?.let { return it }
            // Jar-declared collection properties: metadata carries the generic element type
            // the classifier-only path loses.
            classpathMemberCollectionElementType(ownerFqn, receiver.getReferencedName())?.let { return it }
        }
    }
    return null
}

/**
 * If [prop] has a bare (receiver-less) function-call initializer — `val x = foo(args)` — infers [x]'s
 * type as the top-level function's return type via classpath reflection (see
 * [resolveTopLevelFunctionReturnType]). The not-null-assertion `!!` and a trailing `?: …` (Elvis) are
 * stripped first, mirroring [inferTypeFromDotQualifiedInitializer], so e.g. `val x = foo() ?: throw …`
 * still resolves. Returns the canonical class name, or `null` when it cannot be resolved.
 */
private fun inferTypeFromCallInitializer(
    prop: KtProperty,
    context: KtExpression,
): String? {
    val rawInit = stripNotNullAssertions(prop.initializer)
    val init =
        if (rawInit is KtBinaryExpression && rawInit.operationToken == KtTokens.ELVIS) {
            stripNotNullAssertions(rawInit.left)
        } else {
            rawInit
        }
    val call = init as? KtCallExpression ?: return null
    val funcName =
        call.sourceCalleeName() ?: return null
    return resolveTopLevelFunctionReturnType(context.containingKtFile, funcName)
}

/**
 * Resolves the type of the receiver of an array access expression.
 * Handles local variables, 'this', properties on 'this', and imported top-level properties.
 */
fun KtArrayAccessExpression.resolveArrayReceiverType(ownerClass: KtClassOrObject?): String? {
    val arrayExpr = arrayExpression ?: return null
    val varType =
        (arrayExpr as? KtNameReferenceExpression)?.let { ref ->
            ref.resolveLocalVariableType(ref.getReferencedName())
        } ?: (arrayExpr as? KtThisExpression)?.let { "this" }

    if (varType != null) return varType

    // If we can't resolve the variable type directly, check if it's a property on 'this'
    if (arrayExpr is KtNameReferenceExpression && ownerClass != null) {
        val propertyName = arrayExpr.getReferencedName()
        ownerClass.declarations
            .filterIsInstance<KtProperty>()
            .find { it.name == propertyName }
            ?.let { prop ->
                return resolveTypeFromProperty(prop)
            }
    }

    // Fallback: check if it's an imported top-level property (a global engine object
    // imported by name).  Resolving its getter's return type
    // gives us the receiver type needed for @NativeName extension lookups.
    if (arrayExpr is KtNameReferenceExpression) {
        val propName = arrayExpr.getReferencedName()
        val file = arrayExpr.containingFile as? KtFile ?: return null
        for (importDir in file.writtenImportDirectives()) {
            val shortName = importDir.importedFqName?.shortName()?.asString() ?: continue
            if (shortName != propName) continue
            val fqn = importDir.importedFqName?.asString() ?: continue
            val propClass = resolveTopLevelPropertyClass(fqn) ?: continue
            return propClass.simpleName
        }
    }

    return null
}

/**
 * When [literal] is a lambda with no explicit parameters (using Kotlin's implicit `it`),
 * infers the element type by walking the dot-call chain that feeds into the enclosing call
 * expression backwards, looking for a `.map { ... as T }` (or `.mapNotNull { ... as T }`)
 * that establishes the element type via a type cast.
 *
 * The traversal recurses through the receiver chain and therefore handles chains of
 * arbitrary length.
 */
/** Reentrancy guard: receiver inference can route back into the SAME literal (a cycle, not progress). */
private val implicitItInProgress = ThreadLocal.withInitial { HashSet<KtFunctionLiteral>() }

private fun inferImplicitItType(literal: KtFunctionLiteral): String? {
    if (!implicitItInProgress.get().add(literal)) return null
    try {
        return inferImplicitItTypeInner(literal)
    } finally {
        implicitItInProgress.get().remove(literal)
    }
}

private fun inferImplicitItTypeInner(literal: KtFunctionLiteral): String? {
    val lambdaExpr = literal.parent as? KtLambdaExpression ?: return null
    val callExpr: KtCallExpression =
        when (val p = lambdaExpr.parent) {
            is KtLambdaArgument -> p.parent as? KtCallExpression
            is KtValueArgumentList -> p.parent as? KtCallExpression
            else -> (lambdaExpr.parent?.parent as? KtValueArgumentList)?.parent as? KtCallExpression
        } ?: return null
    // Works for `.` AND `?.` chains alike (`minByOrNull { … }?.let { it.… }`).
    val qualExpr = callExpr.parent as? KtQualifiedExpression ?: return null
    val opName = (callExpr.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
    // A SCOPE FUNCTION binds `it` to the RECEIVER VALUE itself (`x?.let { it }`), not an element
    // of it - a chain like `list.minByOrNull { … }?.let { it }` types `it` as the picked ELEMENT
    // because the receiver IS the terminal-op result.
    if (opName == "let" || opName == "also" || opName == "takeIf" || opName == "takeUnless") {
        return inferExpressionType(qualExpr.receiverExpression, literal)
    }
    // The unified chain resolver: mapping ops (.map/.mapNotNull → lambda-body type), element-preserving
    // ops (.filter/.sorted… → recurse), a `.map { it as T }` cast, a receiver function's List<T> return,
    // or a collection variable's element type. Handles `(0 until n).mapNotNull { x.get(it) }.firstOrNull {}`.
    return inferReceiverElementType(qualExpr.receiverExpression, literal)
}

/**
 * Recursively walks a dot-call chain backwards (receiver → receiver → …) and returns
 * the element type as soon as a `.something { it as T }` cast is found.
 * Returns `null` if the chain is exhausted without finding a type cast.
 *
 * Supports arbitrarily long chains.
 */
private fun findElementTypeInChain(expr: KtExpression): String? {
    if (expr !is KtDotQualifiedExpression) return null
    val selector =
        expr.selectorExpression as? KtCallExpression
            ?: return findElementTypeInChain(expr.receiverExpression)
    val lambda =
        selector.lambdaArguments.firstOrNull()?.getLambdaExpression()
            ?: (selector.valueArguments.lastOrNull()?.getArgumentExpression() as? KtLambdaExpression)
    if (lambda != null) {
        val body = lambda.functionLiteral.bodyExpression
        if (body != null && body.statements.size == 1) {
            val stmt = body.statements.first()
            if (stmt is KtBinaryExpressionWithTypeRHS) {
                val op = stmt.operationReference.text
                if (op == "as" || op == "as?") {
                    return stmt.right?.text?.cleanType()
                }
            }
        }
    }
    return findElementTypeInChain(expr.receiverExpression)
}

/**
 * Infers the element type of the collection produced by [receiver] by looking up
 * the return type of the called function in the source files and extracting the
 * generic type argument.
 *
 * Handles simple cases like `getActivePlayers()` where the source function has an
 * explicit return type of `List<PlayerController>` — returns `PlayerController`.
 */
private fun inferElementTypeFromCallReceiver(
    receiver: KtExpression,
    context: KtExpression,
): String? {
    // Handle direct function call: getActivePlayers()
    val funcName =
        when (receiver) {
            is KtCallExpression -> {
                receiver.sourceCalleeName()
            }

            is KtDotQualifiedExpression -> {
                // Handle dotted call as last step: foo.getActivePlayers()
                (receiver.selectorExpression as? KtCallExpression)
                    ?.calleeExpression
                    ?.let { (it as? KtNameReferenceExpression)?.getReferencedName() }
            }

            else -> {
                null
            }
        } ?: return null

    val file = context.containingKtFile
    for (f in listOf(file)) {
        val func =
            f.declarations.filterIsInstance<KtNamedFunction>().find { it.name == funcName }
                ?: continue
        val returnTypeText = func.typeReference?.text ?: continue
        val elementType = extractCollectionElementType(returnTypeText) ?: continue
        return qualifyAgainstDeclaringFile(elementType, f)
    }

    // Cross-file and MEMBER functions: the run's symbol index sees every declaration
    // (`b.getUnitIndices()` where the interface lives in another file). Prefer functions
    // declared on the receiver's resolved type; otherwise accept only an UNAMBIGUOUS element
    // type — never guess between conflicting same-named members (pocket2 KTOX-ISSUES #44).
    val indexed =
        KtoxSymbolIndex
            .current()
            ?.declarationsNamed(funcName)
            ?.filterIsInstance<KtNamedFunction>()
            ?.mapNotNull { fn ->
                fn.typeReference
                    ?.text
                    ?.let(::extractCollectionElementType)
                    // Element types resolve against the DECLARING file — the CALLING file
                    // usually has no import for a type it only receives.
                    ?.let { qualifyAgainstDeclaringFile(it, fn.containingKtFile) }
                    ?.let { fn to it }
            }.orEmpty()
    if (indexed.isNotEmpty()) {
        val receiverTypeName =
            ((receiver as? KtDotQualifiedExpression)?.receiverExpression as? KtNameReferenceExpression)
                ?.let { context.resolveLocalVariableType(it.getReferencedName()) }
                ?.substringBefore('<')
                ?.substringBefore('?')
                ?.trim()
                ?.substringAfterLast('.')
        val scoped =
            if (receiverTypeName != null) {
                indexed.filter { (fn, _) -> (fn.parent?.parent as? KtClassOrObject)?.name == receiverTypeName }
            } else {
                emptyList()
            }
        scoped.ifEmpty { indexed }.map { it.second }.distinct().singleOrNull()?.let { return it }
    }

    // JAR member function (`b.getUnitIndices()` where the interface ships compiled): kotlin
    // metadata carries the FULL generic return (`List<EntityIndex>`) — the classifier-only
    // paths lose the element. Maven-distributed typings must resolve like source.
    ((receiver as? KtDotQualifiedExpression)?.receiverExpression as? KtNameReferenceExpression)
        ?.let { inner -> context.resolveLocalVariableType(inner.getReferencedName()) }
        ?.let { innerType ->
            val base =
                innerType
                    .substringBefore('<')
                    .trimEnd('?')
                    .trim()
            // Declared source text is a SIMPLE name; the classpath lookup needs the FQN.
            classpathMemberCollectionElementType(
                qualifyAgainstDeclaringFile(base, context.containingKtFile),
                funcName,
            )
        }?.let { return it }
    return null
}

/**
 * The type FQN of member property [propName] on [ownerFqn], resolved in order: SOURCE
 * declarations (body properties + primary-ctor `val`/`var` params, via the run's symbol index),
 * kotlin-reflect metadata (BEFORE the JVM getter lookup — a value-class-typed property's getter
 * is name-mangled and returns the ERASED primitive; pocket2 KTOX-ISSUES #44), JVM
 * getter/is-getter/const-field reflection, then the SOURCE owner's SUPERTYPES — a source
 * interface extending a jar type inherits members none of the direct lookups see. Declared
 * source types qualify against their DECLARING file.
 */
fun resolveMemberPropertyTypeDeepFrom(
    ownerFqn: String,
    propName: String,
    depth: Int = 0,
): String? {
    if (depth > 8) return null
    val normalized = ownerFqn.trimEnd('?').substringBefore('<')
    val owner =
        (
            KtoxSymbolIndex.current()?.firstByFqn(normalized)
                ?: KtoxSymbolIndex
                    .current()
                    ?.declarationsNamed(normalized.substringAfterLast('.'))
                    ?.filterIsInstance<KtClassOrObject>()
                    ?.firstOrNull()
        ) as? KtClassOrObject
    if (owner != null) {
        owner.declarations
            .filterIsInstance<KtProperty>()
            .firstOrNull { it.name == propName }
            ?.let { prop ->
                resolveTypeFromProperty(prop)?.let { return qualifyAgainstDeclaringFile(it, prop.containingKtFile) }
            }
        (owner as? KtClass)
            ?.primaryConstructor
            ?.valueParameters
            ?.firstOrNull { it.hasValOrVar() && it.name == propName }
            ?.typeReference
            ?.text
            ?.let { return qualifyAgainstDeclaringFile(it, owner.containingKtFile) }
    }
    resolvePropertyTypeFromClasspath(normalized, propName)?.let { return it }
    val cap = propName.replaceFirstChar { it.uppercaseChar() }
    resolveMethodReturnTypeFromClasspath(normalized, "get$cap")?.let { return it }
    resolveMethodReturnTypeFromClasspath(normalized, propName)?.let { return it }
    resolveMethodReturnTypeFromClasspath(normalized, "is$cap")?.let { return it }
    resolveFieldTypeFromClasspath(normalized, propName)?.let { return it }
    if (owner != null) {
        for (entry in owner.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.trim()
                    ?.trimEnd('?') ?: continue
            val superFqn = qualifyAgainstDeclaringFile(superName, owner.containingKtFile)
            if (superFqn == ownerFqn || superFqn == normalized) continue
            resolveMemberPropertyTypeDeepFrom(superFqn, propName, depth + 1)?.let { return it }
        }
    }
    return null
}

/**
 * The declared return type of member function [funcName] on SOURCE class [ownerFqn] (with the
 * same supertype walk as the property variant), qualified against the declaring file. Classpath
 * owners are handled by [resolveMethodReturnTypeFromClasspath] before callers reach this.
 */
fun sourceMemberFunctionReturnType(
    ownerFqn: String,
    funcName: String,
    depth: Int = 0,
): String? {
    if (depth > 8) return null
    val normalized = ownerFqn.trimEnd('?').substringBefore('<')
    val owner = KtoxSymbolIndex.current()?.firstByFqn(normalized) as? KtClassOrObject ?: return null
    owner.declarations
        .filterIsInstance<KtNamedFunction>()
        .firstOrNull { it.name == funcName && it.typeReference != null }
        ?.let { fn ->
            return qualifyAgainstDeclaringFile(fn.typeReference!!.text.cleanType(), fn.containingKtFile)
        }
    for (entry in owner.superTypeListEntries) {
        val superName =
            entry.typeReference
                ?.text
                ?.substringBefore('<')
                ?.trim()
                ?.trimEnd('?') ?: continue
        val superFqn = qualifyAgainstDeclaringFile(superName, owner.containingKtFile)
        if (superFqn == normalized) continue
        sourceMemberFunctionReturnType(superFqn, funcName, depth + 1)?.let { return it }
    }
    return null
}

/**
 * Types an UNTYPED lambda parameter from the CALLED function's declared signature — the shape
 * `listenToGameEvent(ENTITY_KILLED, { event -> … }, null)`, which no collection-chain inference
 * covers. Source callees resolve via the symbol index (declared function-type parameter text,
 * generic type parameters unified against sibling arguments' declared types); JAR callees via
 * compiled GENERIC signatures — java reflection preserves `EventKey<T>` and
 * `Function1<? super T, Unit>` — so Maven-distributed typings resolve identically
 * (KTOX-ISSUES #44, jar parity).
 */
private fun inferLambdaParamTypeFromCallee(
    literal: KtFunctionLiteral,
    paramIndex: Int,
): String? {
    val lambdaExpr = literal.parent as? KtLambdaExpression ?: return null
    val call =
        when (val p = lambdaExpr.parent) {
            is KtLambdaArgument -> p.parent as? KtCallExpression
            is KtValueArgument -> (p.parent as? KtValueArgumentList)?.parent as? KtCallExpression
            else -> null
        } ?: return null
    // Named arguments break positional alignment with the declared signature — bail.
    if (call.valueArguments.any { it.getArgumentName() != null }) return null
    val argIndex = call.valueArguments.indexOfFirst { it.getArgumentExpression() === lambdaExpr }
    if (argIndex < 0) return null
    val calleeName = call.sourceCalleeName() ?: return null
    sourceLambdaParamType(call, calleeName, argIndex, paramIndex)?.let { return it }
    return classpathLambdaParamType(call, calleeName, argIndex, paramIndex)
}

/** Source-declared callee: reads the function-type parameter's text, unifying generics. */
private fun sourceLambdaParamType(
    call: KtCallExpression,
    calleeName: String,
    argIndex: Int,
    paramIndex: Int,
): String? {
    val candidates =
        KtoxSymbolIndex
            .current()
            ?.declarationsNamed(calleeName)
            ?.filterIsInstance<KtNamedFunction>()
            .orEmpty()
    for (fn in candidates) {
        val fnParam = fn.valueParameters.getOrNull(argIndex) ?: continue
        val typeText = fnParam.typeReference?.text ?: continue
        val arrow = typeText.indexOf("->")
        if (arrow < 0) continue
        val inParens =
            typeText
                .substring(0, arrow)
                .trim()
                .removePrefix("(")
                .removeSuffix(")")
                .trim()
        val entry = splitTopLevelTypeArguments(inParens).getOrNull(paramIndex)?.trim() ?: continue
        // `(event: T)` names the parameter; `(T)` does not.
        val declared = (if (entry.contains(':')) entry.substringAfter(':') else entry).trim().trimEnd('?')
        if (declared.isEmpty()) continue
        val typeParamNames = fn.typeParameters.mapNotNull { it.name }
        if (declared !in typeParamNames) {
            return qualifyAgainstDeclaringFile(declared, fn.containingKtFile)
        }
        // Generic parameter: bind it from a sibling argument whose declared param type carries it
        // as a type argument (`eventName: EventKey<T>` â† the actual `ENTITY_KILLED`'s type).
        for ((j, other) in fn.valueParameters.withIndex()) {
            if (j == argIndex) continue
            val otherText = other.typeReference?.text ?: continue
            val open = otherText.indexOf('<')
            val close = otherText.lastIndexOf('>')
            if (open < 0 || close <= open) continue
            val slot =
                splitTopLevelTypeArguments(otherText.substring(open + 1, close))
                    .indexOfFirst { it.trim().trimEnd('?') == declared }
            if (slot < 0) continue
            val argExpr = call.valueArguments.getOrNull(j)?.getArgumentExpression() ?: continue
            // RAW declared text — the general type resolvers strip generics (cleanType), and
            // the binding lives entirely in the type ARGUMENTS.
            val actualText =
                rawDeclaredTypeTextOf(argExpr)
                    ?: (argExpr as? KtNameReferenceExpression)?.let { ref ->
                        resolveTopLevelPropertyGenericType(call.containingKtFile, ref.getReferencedName())
                            ?.let(::reflectTypeName)
                    } ?: continue
            val aOpen = actualText.indexOf('<')
            val aClose = actualText.lastIndexOf('>')
            if (aOpen < 0 || aClose <= aOpen) continue
            splitTopLevelTypeArguments(actualText.substring(aOpen + 1, aClose))
                .getOrNull(slot)
                ?.trim()
                ?.trimEnd('?')
                ?.let { return qualifySimpleNameGlobally(it) }
        }
    }
    return null
}

/** Jar callee: unifies via the compiled method's GENERIC signature, overload-aware. */
private fun classpathLambdaParamType(
    call: KtCallExpression,
    calleeName: String,
    argIndex: Int,
    paramIndex: Int,
): String? {
    val file = call.containingKtFile
    // OVERLOADS: try every candidate whose shape matches the call — first-match over the raw
    // method list picked the WRONG overload nondeterministically (JVM method order varies), so
    // the emitted output flip-flopped between builds.
    for (method in resolveTopLevelMethodsFromClasspath(file, calleeName)) {
        if (method.parameterCount != call.valueArguments.size) continue
        if (!methodMatchesTypeableArguments(method, call)) continue
        bindLambdaParamFromMethod(method, call, argIndex, paramIndex)?.let { return it }
    }
    return null
}

/**
 * Whether every NON-LAMBDA argument whose type is statically knowable is assignable to
 * [method]'s raw parameter — the overload discriminator (`EventKey<T>` vs `String` forms).
 * Unknown argument types never disqualify.
 */
private fun methodMatchesTypeableArguments(
    method: Method,
    call: KtCallExpression,
): Boolean {
    val file = call.containingKtFile
    for ((j, arg) in call.valueArguments.withIndex()) {
        val expr = arg.getArgumentExpression() ?: continue
        if (expr is KtLambdaExpression) continue
        val rawParam = method.parameterTypes.getOrNull(j) ?: return false
        val actualClass =
            when (expr) {
                is KtStringTemplateExpression -> String::class.java
                is KtNameReferenceExpression ->
                    when (val t = resolveTopLevelPropertyGenericType(file, expr.getReferencedName())) {
                        is Class<*> -> t
                        is java.lang.reflect.ParameterizedType -> t.rawType as? Class<*>
                        else -> null
                    }
                else -> null
            } ?: continue
        if (!rawParam.isAssignableFrom(actualClass)) return false
    }
    return true
}

private fun bindLambdaParamFromMethod(
    method: Method,
    call: KtCallExpression,
    argIndex: Int,
    paramIndex: Int,
): String? {
    val file = call.containingKtFile
    val paramTypes = method.genericParameterTypes
    val fnType = paramTypes.getOrNull(argIndex) as? java.lang.reflect.ParameterizedType ?: return null
    // The parameter is a function type when its raw class implements `kotlin.Function`, the face
    // every `FunctionN` implements — asked of the class's own loader, the one the jar was read through.
    val raw = fnType.rawType as? Class<*> ?: return null
    val functionFace =
        runCatching {
            Class.forName(kotlin.Function::class.java.name, false, raw.classLoader ?: ClassLoader.getSystemClassLoader())
        }.getOrNull() ?: return null
    if (!functionFace.isAssignableFrom(raw)) return null
    val target = unwrapReflectType(fnType.actualTypeArguments.getOrNull(paramIndex) ?: return null)
    reflectTypeName(target)?.let { return it }
    val typeVar = target as? java.lang.reflect.TypeVariable<*> ?: return null
    for ((j, pt) in paramTypes.withIndex()) {
        if (j == argIndex) continue
        val parameterized = pt as? java.lang.reflect.ParameterizedType ?: continue
        val slot =
            parameterized.actualTypeArguments.indexOfFirst {
                (unwrapReflectType(it) as? java.lang.reflect.TypeVariable<*>)?.name == typeVar.name
            }
        if (slot < 0) continue
        val argRef = call.valueArguments.getOrNull(j)?.getArgumentExpression() as? KtNameReferenceExpression ?: continue
        (resolveTopLevelPropertyGenericType(file, argRef.getReferencedName()) as? java.lang.reflect.ParameterizedType)
            ?.actualTypeArguments
            ?.getOrNull(slot)
            ?.let(::unwrapReflectType)
            ?.let(::reflectTypeName)
            ?.let { return it }
    }
    return null
}

/**
 * The RAW declared type text (generics intact) of a name reference or `Owner.member` read —
 * locals/members via the scope walk, parameters via [rawDeclaredParamTypeTextOf], top-level
 * source properties via the index.
 */
private fun rawDeclaredTypeTextOf(expr: KtExpression): String? =
    when (expr) {
        is KtNameReferenceExpression ->
            findDeclaringProperty(expr, expr.getReferencedName())?.typeReference?.text
                ?: rawDeclaredParamTypeTextOf(expr, expr.getReferencedName())
                ?: sourcePropertyDeclaredType(expr.getReferencedName(), ownerName = null)
        is KtDotQualifiedExpression -> {
            val member = (expr.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
            val owner = (expr.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
            member?.let { sourcePropertyDeclaredType(it, owner) }
        }
        else -> null
    }

/**
 * The RAW declared type text of parameter [name] in scope at [context] — function/lambda value
 * parameters, primary-constructor parameters, and for-loop variables. The general resolver
 * ([resolveLocalVariableType]) strips generics via cleanType, which loses the element type a
 * collection receiver needs.
 */
private fun rawDeclaredParamTypeTextOf(
    context: KtExpression,
    name: String,
): String? {
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = context
    while (current != null) {
        when (current) {
            is KtNamedFunction ->
                current.valueParameters.firstOrNull { it.name == name }?.typeReference?.text?.let { return it }
            is KtFunctionLiteral ->
                current.valueParameters.firstOrNull { it.name == name }?.typeReference?.text?.let { return it }
            is KtClass ->
                current.primaryConstructorParameters
                    .firstOrNull { it.name == name }
                    ?.typeReference
                    ?.text
                    ?.let { return it }
            is KtForExpression ->
                current.loopParameter
                    ?.takeIf { it.name == name }
                    ?.typeReference
                    ?.text
                    ?.let { return it }
        }
        current = current.parent
    }
    return null
}

/** Strips wildcard variance (`? super T` from `Function1<? super T, Unit>`). */
private fun unwrapReflectType(type: java.lang.reflect.Type): java.lang.reflect.Type =
    (type as? java.lang.reflect.WildcardType)
        ?.let { it.lowerBounds.firstOrNull() ?: it.upperBounds.firstOrNull() }
        ?: type

/** The canonical FQN of a reflected type, or null for type variables. */
private fun reflectTypeName(type: java.lang.reflect.Type): String? =
    when (type) {
        is Class<*> -> type.canonicalName
        is java.lang.reflect.ParameterizedType -> {
            val raw = (type.rawType as? Class<*>)?.canonicalName
            val args = type.actualTypeArguments.mapNotNull { reflectTypeName(unwrapReflectType(it)) }
            if (raw != null && args.size == type.actualTypeArguments.size && args.isNotEmpty()) {
                "$raw<${args.joinToString(", ")}>"
            } else {
                raw
            }
        }
        else -> null
    }

/** Qualifies a bare simple type name via the source index when it names exactly ONE class. */
private fun qualifySimpleNameGlobally(name: String): String {
    if (name.contains('.')) return name
    val matches =
        KtoxSymbolIndex
            .current()
            ?.declarationsNamed(name)
            ?.filterIsInstance<KtClassOrObject>()
            .orEmpty()
    val single = matches.singleOrNull() ?: return name
    val pkg = single.containingKtFile.packageFqName.asString()
    return if (pkg.isEmpty()) name else "$pkg.$name"
}

/**
 * Qualifies a declared simple type name against its DECLARING file's imports/package (the free-
 * function twin of KtoxResolution's qualifier — this inference stack receives bare PSI). Types
 * that resolve nowhere (stdlib names) pass through unchanged.
 */
internal fun qualifyAgainstDeclaringFile(
    typeText: String,
    declFile: KtFile,
): String {
    val base =
        typeText
            .substringBefore('<')
            .trim()
            .trimEnd('?')
    if (base.contains('.')) return typeText
    declFile.writtenImportDirectives()
        .firstOrNull { !it.isAllUnder && it.importedFqName?.shortName()?.asString() == base }
        ?.importedFqName
        ?.asString()
        ?.let { return it }
    val pkg = declFile.packageFqName.asString()
    val samePackage = if (pkg.isEmpty()) base else "$pkg.$base"
    if (KtoxSymbolIndex.current()?.firstByFqn(samePackage) != null) return samePackage
    for (imp in declFile.writtenImportDirectives().filter { it.isAllUnder }) {
        val candidate = imp.importedFqName?.asString()?.plus(".$base") ?: continue
        if (KtoxSymbolIndex.current()?.firstByFqn(candidate) != null || forName(candidate) != null) return candidate
    }
    return typeText
}

/**
 * The DECLARED type text (generics preserved) of a local/param name or an `Owner.member` source
 * property read — the shapes a collection chain starts from. Explicit declarations only; never a
 * guess.
 */
private fun declaredTypeTextOf(
    expr: KtExpression,
    context: KtExpression,
): String? =
    when (expr) {
        is KtNameReferenceExpression ->
            context.resolveLocalVariableType(expr.getReferencedName())
                ?: sourcePropertyDeclaredType(expr.getReferencedName(), ownerName = null)
        is KtDotQualifiedExpression -> {
            val member = (expr.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
            val owner = (expr.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()
            member?.let { sourcePropertyDeclaredType(it, owner) }
        }
        else -> null
    }

/**
 * The declared type text of SOURCE property [name] via the run's symbol index, preferring a
 * declaration inside a class/object named [ownerName]. Ambiguous (conflicting) declarations
 * return null rather than a guess.
 */
private fun sourcePropertyDeclaredType(
    name: String,
    ownerName: String?,
): String? {
    val candidates =
        KtoxSymbolIndex
            .current()
            ?.declarationsNamed(name)
            ?.filterIsInstance<KtProperty>()
            ?.mapNotNull { prop -> prop.typeReference?.text?.let { prop to it } }
            .orEmpty()
    if (candidates.isEmpty()) return null
    val scoped =
        if (ownerName != null) {
            candidates.filter { (prop, _) -> (prop.parent?.parent as? KtClassOrObject)?.name == ownerName }
        } else {
            emptyList()
        }
    return scoped.ifEmpty { candidates }.map { it.second }.distinct().singleOrNull()
}

/** The key/value type argument of a Map-shaped [typeText] (`MutableMap<Int, Board>` → `Board`). */
private fun mapSideTypeArgument(
    typeText: String,
    valueSide: Boolean,
): String? {
    val base = typeText.substringBefore('<').trim().removeSuffix("?")
    if (base.substringAfterLast('.') !in KotlinMetadata.MAP_TYPE_NAMES) return null
    val open = typeText.indexOf('<')
    val close = typeText.lastIndexOf('>')
    if (open < 0 || close <= open) return null
    val args = splitTopLevelTypeArguments(typeText.substring(open + 1, close))
    if (args.size != 2) return null
    return args[if (valueSide) 1 else 0].trim().cleanType()
}

/** Splits `K, Map<A, B>` on TOP-LEVEL commas only (nested generics stay intact). */
private fun splitTopLevelTypeArguments(argsText: String): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var depth = 0
    for (ch in argsText) {
        when {
            ch == '<' -> {
                depth++
                current.append(ch)
            }
            ch == '>' -> {
                depth--
                current.append(ch)
            }
            ch == ',' && depth == 0 -> {
                result.add(current.toString())
                current.clear()
            }
            else -> current.append(ch)
        }
    }
    if (current.isNotBlank()) result.add(current.toString())
    return result
}

/**
 * Extracts the element type `T` from a collection type like `List<T>`, `Set<T>`, etc.
 * Returns null for non-collection types or types without a type argument.
 */
private fun extractCollectionElementType(typeText: String): String? {
    val openAngle = typeText.indexOf('<')
    val closeAngle = typeText.lastIndexOf('>')
    if (openAngle < 0 || closeAngle <= openAngle) return null
    val baseName = typeText.substring(0, openAngle).trim()
    val collectionBases =
        setOf(
            "List",
            "MutableList",
            "Collection",
            "MutableCollection",
            "Iterable",
            "Sequence",
            "Set",
            "MutableSet",
        )
    val args = typeText.substring(openAngle + 1, closeAngle).trim()
    // A map's indexed-access "element" is its VALUE type — the argument after the TOP-LEVEL
    // comma (`Map<String, MutableList<String>>` → `MutableList<String>`, whose own comma is
    // nested inside angle brackets and must not split).
    if (baseName in MAP_TYPE_BASES) {
        var depth = 0
        for (i in args.indices) {
            when (args[i]) {
                '<' -> depth++
                '>' -> depth--
                ',' -> if (depth == 0) return args.substring(i + 1).trim().cleanType()
            }
        }
        return null
    }
    if (baseName !in collectionBases) return null
    return args.cleanType()
}

/** Kotlin factory functions that produce a Set (as opposed to a List / Array / Map). */
/**
 * Unwraps a `this.x` qualified read to its selector so the property-shape resolvers see the
 * plain name reference (`this.listeners` resolves exactly like `listeners` — the PSI walk
 * from the selector reaches the same enclosing-class declarations). Deeper chains and
 * non-this receivers pass through untouched.
 */
private fun unwrapThisQualifier(e: KtExpression?): KtExpression? =
    if (e is KtDotQualifiedExpression && e.receiverExpression is KtThisExpression) {
        e.selectorExpression ?: e
    } else {
        e
    }

/** Every Set factory, read from the registries the emitters build Sets from. */
private val SET_FACTORY_NAMES = KotlinMetadata.SET_CONSTRUCTORS + KotlinMetadata.NOT_NULL_SET_CONSTRUCTORS

/** `.toX()` conversions that produce a Set. */
private val SET_CONVERSION_NAMES = setOf("toSet", "toMutableSet", "toHashSet", "toSortedSet")

/** Type-name bases (the part before any `<...>`) that denote a Set. */
private val SET_TYPE_BASES =
    setOf("Set", "MutableSet", "HashSet", "LinkedHashSet", "SortedSet", "TreeSet")

/**
 * The Set kind produced by a `.toSet()` / `.toMutableSet()` / `.toHashSet()` / `.toSortedSet()` conversion
 * initializer (e.g. `val s = xs.toSet()` → `"Set"`), or null for any other initializer. The conversion's
 * result kind is fixed by the call itself, so no receiver-type resolution is needed.
 */
private fun setConversionInitializerType(initializer: KtExpression?): String? {
    val call =
        (stripNotNullAssertions(initializer) as? KtDotQualifiedExpression)
            ?.selectorExpression as? KtCallExpression ?: return null
    return when (call.sourceCalleeName()) {
        "toSet", "toHashSet", "toSortedSet" -> "Set"
        "toMutableSet" -> "MutableSet"
        else -> null
    }
}

/**
 * Whether [this] expression is statically known to be a Kotlin **Set** (rather than a List / Array /
 * Collection). Language backends use this to lower membership (`in` / `!in` / `.contains`) to a set lookup
 * instead of a linear scan — e.g. JS emits `set.has(x)` in place of the nonexistent `set.includes(x)`.
 *
 * Detects three shapes: a direct set factory (`setOf(...)`, `hashSetOf(...)`, …), a `.toSet()`-style
 * conversion (`xs.toSet()`), or a name reference whose resolved type is a Set (a `Set<T>`-typed local /
 * parameter / property, or a local initialised from any of the above). Conservative: returns false when
 * the type is unknown, so a non-Set — or unresolvable — receiver keeps the default list behaviour.
 */
fun KtExpression.resolvesToSetType(): Boolean {
    val e = unwrapThisQualifier(stripNotNullAssertions(this)) ?: return false
    when (e) {
        is KtCallExpression ->
            if (e.calleeExpression?.text in SET_FACTORY_NAMES) return true
        is KtDotQualifiedExpression ->
            if ((e.selectorExpression as? KtCallExpression)?.sourceCalleeName() in SET_CONVERSION_NAMES) return true
        // A `+`/`-` CHAIN over sets is still a set (Kotlin's Set `plus`/`minus` answer the
        // RECEIVER's kind), and only the LEFT spine may classify — see the map case's rationale.
        // Without it `setOf(a) + b + c` fell past the set leg into list concat, which does not
        // dedupe (KTOX-ISSUES #276's set face).
        is KtBinaryExpression ->
            if ((e.operationToken == KtTokens.PLUS || e.operationToken == KtTokens.MINUS) &&
                e.left?.resolvesToSetType() == true
            ) {
                return true
            }
        else -> {}
    }
    val base = collectionTypeBase(e, this) ?: return false
    return base in SET_TYPE_BASES || base in SET_FACTORY_NAMES
}

/** Set type bases and factories that produce a MUTABLE set. */
private val MUTABLE_SET_TYPE_BASES =
    setOf("MutableSet", "HashSet", "LinkedHashSet", "SortedSet", "TreeSet")

private val MUTABLE_SET_FACTORY_NAMES =
    setOf("mutableSetOf", "hashSetOf", "linkedSetOf", "linkedHashSetOf", "sortedSetOf")

/**
 * Whether [this] expression is statically known to be a **MUTABLE** Set — the [resolvesToMapType]
 * twin of the "which operator did Kotlin bind" question for `s += x` / `s -= x`.
 *
 * `MutableCollection.plusAssign` is an in-place `add`; a read-only `var s: Set<T>` really does
 * rebind through `plus`. Conservative: false when the type is unknown.
 */
fun KtExpression.resolvesToMutableSetType(): Boolean {
    val e = unwrapThisQualifier(stripNotNullAssertions(this)) ?: return false
    if (e is KtCallExpression && e.calleeExpression?.text in MUTABLE_SET_FACTORY_NAMES) return true
    val base = collectionTypeBase(e, this) ?: return false
    return base in MUTABLE_SET_TYPE_BASES || base in MUTABLE_SET_FACTORY_NAMES
}

/**
 * The simple type-name base of [e]'s inferred type — locals/params/members via
 * [resolveLocalVariableType], property reads and call return types via [inferExpressionType]
 * (`event.disables`, `items()`, `map[key]` all resolve), factory-initialized properties as the
 * factory callee name (`val s = mutableSetOf()` → "mutableSetOf"), and — for every shape those
 * heuristics cannot name — the FRONTEND.
 *
 * The oracle is the general answer to a whole family (#200/#202/#205 and kin): each was a
 * receiver the PSI walk could not reach — a getter-backed member property, a chained call, an
 * expression-bodied fun — and the symptom was never "no collection handling", it was `+`
 * lowering to lua ARITHMETIC on two tables, `remove` scanning a map for a value, an append
 * nesting a list inside itself. The heuristics keep the first word: they are cheaper, and they
 * cover source shapes the frontend cannot type (a factory-initialized local reads as its factory
 * name). Where they have nothing, this asks.
 */
private fun collectionTypeBase(
    e: KtExpression,
    context: KtExpression,
): String? =
    (KtoxAnalysis.typeFqnOf(e) ?: inferExpressionType(e, context)?.takeUnless { it.namesATypeParameterAt(context) })
        ?.substringBefore('<')
        ?.substringAfterLast('.')
        ?.trimEnd('?')
        ?.trim()

/**
 * Whether this type, as it is WRITTEN, is a type parameter of a declaration around [element] (`C` in
 * `fun <T, C : MutableCollection<in T>> Iterable<T>.toCollection(destination: C)`). The name says nothing of what the
 * value is; the frontend answers with the container the parameter is bounded by.
 */
internal fun String.namesATypeParameterAt(element: org.jetbrains.kotlin.com.intellij.psi.PsiElement): Boolean {
    val name = trim().removeSuffix("?")
    if (name.isEmpty() || !name.all { it.isLetterOrDigit() || it == '_' }) return false
    return generateSequence(element) { it.parent }
        .filterIsInstance<org.jetbrains.kotlin.psi.KtTypeParameterListOwner>()
        .any { owner -> owner.typeParameters.any { it.name == name } }
}

private val MAP_FACTORY_NAMES =
    setOf("mapOf", "mutableMapOf", "hashMapOf", "linkedMapOf", "sortedMapOf", "emptyMap")

/** `.toX()` conversions that produce a Map. */
private val MAP_CONVERSION_NAMES = setOf("toMap", "toMutableMap", "toSortedMap", "associate", "associateBy", "associateWith", "groupBy")

/** Type-name bases (the part before any `<...>`) that denote a Map. */
internal val MAP_TYPE_BASES =
    setOf("Map", "MutableMap", "HashMap", "LinkedHashMap", "SortedMap", "TreeMap")

/**
 * Whether [this] expression is statically known to be a Kotlin **Map**. Language backends use this
 * to lower keyed mutators to map semantics — `m.remove(key)` must delete BY KEY, not scan the
 * list representation for an equal VALUE (the array-backed `remove` silently no-ops on a map).
 * Same three shapes as [resolvesToSetType]; conservative: false when the type is unknown, so an
 * unresolvable receiver keeps the default list behaviour.
 */
fun KtExpression.resolvesToMapType(): Boolean {
    val e = unwrapThisQualifier(stripNotNullAssertions(this)) ?: return false
    when (e) {
        is KtCallExpression ->
            if (e.calleeExpression?.text in MAP_FACTORY_NAMES) return true
        is KtDotQualifiedExpression -> {
            val selector = e.selectorExpression as? KtCallExpression
            val name = selector?.sourceCalleeName()
            if (name in MAP_CONVERSION_NAMES) return true
            // Chain ops that PRESERVE mapness: on a Map receiver Kotlin's `filter`/`mapValues`/… all
            // answer a MAP, and STDLIB_FIXED_RETURN_TYPES types `filter` as "List" — right for a list
            // receiver, wrong here, and it drove the DOWNSTREAM lowering off the wrong shape:
            // `m.filter { … }.size` emitted `#(…)`, which is 0 for a string-keyed table.
            if (name in MAP_PRESERVING_OPS && e.receiverExpression.resolvesToMapType()) return true
        }
        // A `+`/`-` CHAIN over maps is still a map — the sibling of [resolvesToListType]'s #202
        // case that maps never got: `m1 + m2 + m3` nests, so the outer `+`'s left operand is the
        // inner `+`, an expression the factory/type sniffs cannot name, and the outer operator
        // lowered to arithmetic on two tables (KTOX-ISSUES #276). Only the LEFT spine classifies:
        // Kotlin's Map `plus`/`minus` answer the RECEIVER's kind whatever the right operand is
        // (a Pair, a Map, a list of pairs or keys).
        is KtBinaryExpression ->
            if ((e.operationToken == KtTokens.PLUS || e.operationToken == KtTokens.MINUS) &&
                e.left?.resolvesToMapType() == true
            ) {
                return true
            }
        else -> {}
    }
    val base = collectionTypeBase(e, this) ?: return false
    return base in MAP_TYPE_BASES || base in MAP_FACTORY_NAMES
}

/**
 * Chain ops that PRESERVE mapness: `map.<op> { … }` is a Map whenever the receiver is.
 *
 * `plus`/`minus` are not here on purpose — the operator forms are handled by the binary path, and
 * naming them would also claim a LIST receiver's `plus`.
 */
private val MAP_PRESERVING_OPS =
    setOf("filter", "filterNot", "filterKeys", "filterValues", "mapValues", "mapKeys", "toMutableMap", "withDefault")

/**
 * Whether [this] expression is a `Map.keys` / `Map.values` / `Map.entries` VIEW read.
 *
 * One classification that both the shape and the membership questions read, because they were
 * answered by three independent receiver sniffs that disagreed with each other. Kotlin types
 * `m.keys` as a **Set** and `m.values` as a **Collection**, while both lower to a materialized
 * ARRAY — so `m.keys.size` picked `.size` (undefined on an Array), `m.keys.isNotEmpty()` became
 * `undefined > 0` (FALSE for a non-empty map, and the OPPOSITE answer from `isEmpty()`), and
 * `m.keys.contains(k)` picked `.has` (`Array.from(...).has is not a function`) — while `m.values`,
 * typed Collection rather than Set, happened to be right. None of the wrong answers threw.
 *
 * A backend must decide shape from what it RENDERS, not from the Kotlin type, and this is the fact
 * it needs. Kotlin also documents these as WRITE-THROUGH views, which no target's materialized
 * snapshot can honour — a backend that cannot write through must reject the mutation rather than
 * silently mutate a copy.
 */
fun KtExpression?.isMapViewRead(): Boolean {
    val dot = this as? KtDotQualifiedExpression ?: return false
    val name = (dot.selectorExpression as? KtNameReferenceExpression)?.getReferencedName() ?: return false
    if (name !in KotlinMetadata.KOTLIN_COLLECTION_PROPERTIES) return false
    return dot.receiverExpression.resolvesToMapType()
}

/**
 * Whether this call's VALUE is DISCARDED — it stands alone as a statement.
 *
 * The distinction a mutator lowering needs. Kotlin's `MutableSet.add`, `MutableMap.put` and
 * `MutableMap.remove` all ANSWER something (a Boolean, the previous value), so a used result has to
 * be produced faithfully — which costs a single-evaluation IIFE. In statement position that IIFE buys
 * nothing, and the cheap native call (`s.add(x)`, `m.set(k, v)`, `m.delete(k)`) has identical effect
 * and far better output. Emitting only the statement form was the bug (`return s.add(k)` emitted
 * `return ;` and `if (s.add(k))` emitted `if ()`, a SyntaxError); emitting only the IIFE would be
 * correct but noisy everywhere.
 *
 * Conservative in the direction that matters: it answers false unless the value provably goes nowhere.
 * The LAST statement of a lambda body is an implicit RETURN, so it is not statement position — and a
 * named function's block body has no implicit return, so its last statement is.
 */
fun KtExpression.isDiscardedStatement(): Boolean {
    // Climb out of any qualified expression this call is the selector of: `m.put(k, v)`'s parent is
    // the dot-qualified expression, and THAT is what sits in the block.
    var outer: KtExpression = this
    while (true) {
        val parent = outer.parent
        if (parent is KtQualifiedExpression && parent.selectorExpression === outer) {
            outer = parent
        } else {
            break
        }
    }
    val block = outer.parent as? KtBlockExpression ?: return false
    // A lambda's last statement is its implicit return — the value IS used there.
    if (block.parent is KtFunctionLiteral && block.statements.lastOrNull() === outer) return false
    return true
}

/** The MUTATORS that Kotlin's write-through Map views accept and no target can honour. */
private val MAP_VIEW_MUTATORS =
    setOf("add", "addAll", "remove", "removeAt", "removeAll", "retainAll", "removeIf", "clear", "set")

/**
 * Rejects a mutation made THROUGH a `Map.keys`/`values`/`entries` view.
 *
 * Kotlin documents these as write-through VIEWS: `m.keys.remove(k)` deletes the entry from the map.
 * Every target materializes the view as a fresh array/table snapshot, so the mutation landed on the
 * COPY and was discarded — `m.keys.remove("a"); m["a"]` still answered 1 where Kotlin answers null.
 * No error, no trace: a write that silently vanishes.
 *
 * Rejection is the right outcome rather than a best-effort lowering. The idiom is rare and always
 * rewritable as `m.remove(k)`, and routing it would require every backend to grow its own
 * view-detection; a build failure for a rare idiom beats a discarded write. Reads through the view
 * are untouched — those are what the views are actually used for.
 */
fun rejectMapViewMutation(
    call: KtCallExpression,
    funcName: String,
    receiverExpr: KtExpression?,
) {
    if (funcName !in MAP_VIEW_MUTATORS) return
    if (!receiverExpr.isMapViewRead()) return
    throw KtoxUnsupportedException(
        "ktox: '$funcName' through a Map view is not supported — `${call.text.take(120)}` at " +
            "${call.containingKtFile.name} line ${call.kotlinLine()}. Kotlin's keys/values/entries are " +
            "WRITE-THROUGH views, but every ktox target materializes them as a snapshot, so the write " +
            "would land on a copy and vanish with no error. Mutate the map directly instead " +
            "(`map.remove(key)`, `map.clear()`).",
    )
}

/**
 * The 1-based tuple index a `componentN()` call reads, or null when this is not one.
 *
 * A Kotlin DATA CLASS also has `componentN()`, and there it means the Nth DECLARED property — a
 * different rendering from the same name — so the receiver's type has to settle which it is. Kotlin
 * SYNTHESIZES a data class's componentN rather than declaring it in source, so resolution cannot be
 * relied on to claim the name; this asks positively for a tuple/entry receiver instead.
 *
 * Emitters render the index into their own 0- or 1-based form. Without this the explicit call form —
 * what an author writes mid-chain, where destructuring is unavailable — emitted verbatim onto an
 * array/table: `[1,2].component1 is not a function`, `attempt to call nil`.
 */
fun tupleComponentIndex(
    funcName: String,
    call: KtCallExpression,
    receiverExpr: KtExpression?,
): Int? {
    val index = KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS[funcName] ?: return null
    if (!call.isStdlibEligibleCall() || call.valueArguments.isNotEmpty()) return null
    val base =
        KtoxAnalysis
            .typeFqnOf(receiverExpr ?: return null)
            ?.removeSuffix("?")
            ?.substringBefore('<')
            ?.substringAfterLast('.')
            ?.trim() ?: return null
    return index.takeIf { base in KotlinMetadata.POSITIONAL_COMPONENT_TYPE_BASES }
}

/**
 * The EMITTED class name whose structural comparer must decide this `==`/`!=`, or null when the
 * target's own equality operator is the whole answer.
 *
 * Kotlin's `==` is `a?.equals(b) ?: (b === null)`, so for a data class or a class overriding
 * `equals` it is STRUCTURAL — and every dynamic-object backend rendered it as raw identity, which is
 * false for two distinct values that Kotlin calls equal. The decision is CORE's because it is a
 * question about the operand's declared TYPE, and because both halves of it (a synthesized data
 * equality and a hand-written override) have to answer the same way in every backend.
 *
 * Keyed on the STATIC type, never on the runtime value: the value the comparer is handed may never
 * have gone through a constructor at all. pocket2's wire snapshots arrive as plain objects/tables
 * with no prototype and no metatable, and comparing one against the previous snapshot is the actual
 * use case — so a lowering to `a.equals(b)` would be a nil/undefined method on exactly the values
 * that matter. The comparer is a FREE function named by the type instead.
 *
 * A `null` operand short-circuits to the target's own null comparison: the comparer handles null
 * itself, but `x == null` is a null CHECK and must keep the loose form #51 established.
 */
fun KtBinaryExpression.structuralEqualityClassName(resolution: KtoxResolution?): String? {
    // The PRE-PASS answer wins: it was taken while the operands were still the Kotlin the binding
    // context can be asked about, and the lowerings rewrite some of them into synthesized locals it
    // knows nothing about (a destructured lambda parameter, #250).
    getUserData(KtoxLoweringPass.STRUCTURAL_EQUALITY_CLASS)?.let { return it }
    return resolveStructuralEqualityClassName(resolution)
}

/**
 * [structuralEqualityClassName] without the stamp — the resolution ITSELF, run by the pre-pass that
 * takes the stamp and by the emitters for anything the pre-pass never saw.
 */
fun KtBinaryExpression.resolveStructuralEqualityClassName(resolution: KtoxResolution?): String? {
    if (operationToken != KtTokens.EQEQ && operationToken != KtTokens.EXCLEQ) return null
    if (resolution == null) return null
    if (left?.text == "null" || right?.text == "null") return null
    // Either operand's type answers: Kotlin dispatches on the LEFT, but a left operand the oracle
    // cannot type (a chain intermediate, a synthesized node) is common and the operands of a
    // type-checked `==` are related types, so the right one is a sound stand-in.
    val fqn =
        left?.let { KtoxAnalysis.typeFqnOf(it) }
            ?: right?.let { KtoxAnalysis.typeFqnOf(it) }
    return resolution.structuralEqualityClassName(fqn)
}

/**
 * Whether this `==`/`!=` compares two COLLECTIONS, whose equality Kotlin defines by CONTENTS.
 *
 * `listOf(1, 2) == listOf(1, 2)` is true in Kotlin and false in both targets left to themselves: a
 * lua `==` on two tables and a JS `===` on two arrays are both identity, so every comparison of two
 * separately-built collections answered false — silently, with no error anywhere. The graph in
 * pocket2 repainted on every shop event because its "did the odds change" guard could never say yes.
 *
 * Asked of BOTH operands, and true only when both look like collections: a collection compared with
 * something else is a type error in Kotlin, and one compared with null is the null question, which
 * the caller has already answered.
 *
 * Two RANGES too: Kotlin's `1..3 == 1..3` is true (the same bounds and step; two empty ranges are equal whatever
 * their bounds), and a range is the array of its values in the dynamic targets, where the identity `==` said
 * false. The values decide there: two progressions with the same bounds and step hold the same values, and two
 * empty ones hold none.
 */
fun KtBinaryExpression.comparesCollections(): Boolean {
    if (operationToken != KtTokens.EQEQ && operationToken != KtTokens.EXCLEQ) return false
    val l = left ?: return false
    val r = right ?: return false
    if (l.text == "null" || r.text == "null") return false
    return (l.isCollectionValued() && r.isCollectionValued()) || (l.isRangeValued() && r.isRangeValued())
}

/** Whether the frontend types [this] as an ITERABLE range or progression - the ones the dynamic targets hold as arrays. */
private fun KtExpression.isRangeValued(): Boolean = KtoxAnalysis.typeFqnOf(this)?.removeSuffix("?") in ITERABLE_RANGE_FQNS

private val ITERABLE_RANGE_FQNS: Set<String> =
    setOf(
        "kotlin.ranges.IntRange", "kotlin.ranges.LongRange", "kotlin.ranges.CharRange",
        "kotlin.ranges.IntProgression", "kotlin.ranges.LongProgression", "kotlin.ranges.CharProgression",
    )

/**
 * The runtime helper a collection `==` renders to: the UNORDERED one for two sets.
 *
 * A set's members have no order in Kotlin, and both backends store one as an array, so comparing it
 * position by position calls `setOf(1, 2)` different from `setOf(2, 1)`.
 */
fun KtBinaryExpression.collectionEqualityHelper(): String =
    if (left?.resolvesToSetType() == true && right?.resolvesToSetType() == true) {
        "ktox_deepEqualsUnordered"
    } else {
        "ktox_deepEquals"
    }

/**
 * The comparer a `when` SUBJECT match renders to, or null when identity is the whole answer.
 *
 * `when (x) { y -> … }` is `x == y` in Kotlin, structural like any other `==`, and both backends
 * emitted a raw `==`/`===` — so a data class subject matched only itself and a collection subject
 * never matched at all. The same two answers a plain `==` gets, asked of the SUBJECT's type.
 *
 * Answers a callable: either a class's own generated comparer or the runtime's deep one.
 */
fun whenSubjectComparer(
    subject: KtExpression?,
    resolution: KtoxResolution?,
): String? {
    val e = subject ?: return null
    resolution?.structuralEqualityClassName(KtoxAnalysis.typeFqnOf(e))?.let { return "$it.__ktox_eq" }
    if (e.isCollectionValued()) return if (e.resolvesToSetType()) "ktox_deepEqualsUnordered" else "ktox_deepEquals"
    // A subject whose type does not say what it is equal to: the value's own equals decides each branch.
    return if (KtoxAnalysis.equalityIsTheValuesOwn(e)) "ktox_anyEquals" else null
}

/**
 * Whether this `==`/`!=` compares values whose TYPE does not say what they are - `Any`, a type parameter, a
 * collection read through `Collection` or `Iterable`, an interface or a class open to subclasses
 * ([KtoxAnalysis.equalityIsTheValuesOwn]) - the [KtoxLoweringPass.EQUALITY_OF_ANY] stamp's rule. Kotlin's `==` is the
 * value's own `equals`: a list's or a set's contents, a map's entries, a data class's properties, an object's
 * override. Where the type names a class or a collection, [structuralEqualityClassName] and [comparesCollections] have
 * answered already; where it names nothing, every target compared identities, and two lists held as `Any` were never
 * equal, nor two data classes held as the sealed interface they implement.
 */
fun KtBinaryExpression.resolveComparesValuesOfNoSayingType(resolution: KtoxResolution?): Boolean {
    if (operationToken != KtTokens.EQEQ && operationToken != KtTokens.EXCLEQ) return false
    val l = left ?: return false
    val r = right ?: return false
    if (l.text == "null" || r.text == "null") return false
    if (resolveStructuralEqualityClassName(resolution) != null || comparesCollections()) return false
    return KtoxAnalysis.equalityIsTheValuesOwn(l) || KtoxAnalysis.equalityIsTheValuesOwn(r)
}

/** Whether [this] is statically known to be a List, Set or Map. */
internal fun KtExpression.isCollectionValued(): Boolean =
    resolvesToListType() || resolvesToSetType() || resolvesToMapType()

/**
 * Whether this `==`/`!=` compares operands that may be NULL — the fact a language whose "absent"
 * and "null" are two different values needs in order to render Kotlin's equality faithfully.
 *
 * Kotlin's `==` is `a?.equals(b) ?: (b === null)`: both-null is TRUE, one-null is FALSE, otherwise
 * structural. JS has no such operator. A strict `===` gets the one-null and the present cases right
 * and the BOTH-null case wrong, because under the world-view #51 settled `undefined` IS Kotlin null
 * — so an explicitly-null field and a field the wire never sent compared UNEQUAL, and a constructed
 * record was unequal to the wire form of itself. A loose `==` is not the answer either: it coerces
 * across types (`0 == ""` is true in JS, false in Kotlin).
 *
 * The decision is CORE's for the same reason [structuralEqualityClassName] is — it is a question
 * about the operands' declared TYPES, and it must be taken in the pre-pass, before the lowerings
 * rewrite an operand into a synthesized local the binding context cannot type.
 *
 * EITHER operand nullable is enough: when one side cannot be null the both-null case can never
 * fire, so the extra leg is dead weight rather than a wrong answer, and the mixed `String?`/`String`
 * shape is covered without a second rule. A LITERAL `null` operand is excluded — that is a null
 * CHECK, and #51 already established the loose form for it.
 *
 * Conservative: false when a type is unknown, which keeps the historic strict rendering rather than
 * inventing one.
 */
fun KtBinaryExpression.comparesNullableOperands(): Boolean {
    // The PRE-PASS answer wins, for the reason spelled out in [structuralEqualityClassName].
    getUserData(KtoxLoweringPass.NULLABLE_EQUALITY)?.let { return it }
    return resolveComparesNullableOperands()
}

/**
 * [comparesNullableOperands] without the stamp — the resolution ITSELF, run by the pre-pass that
 * takes the stamp and by the emitters for anything the pre-pass never saw.
 */
fun KtBinaryExpression.resolveComparesNullableOperands(): Boolean {
    if (operationToken != KtTokens.EQEQ && operationToken != KtTokens.EXCLEQ) return false
    if (left?.text == "null" || right?.text == "null") return false
    // A `?` only counts as the OUTER type's — `List<String?>` is a non-null list.
    fun nullable(expr: KtExpression?): Boolean =
        expr?.let { KtoxAnalysis.typeFqnOf(it) }?.endsWith("?") == true
    return nullable(left) || nullable(right)
}

/**
 * Whether a synthesized `equals` must compare this constructor-parameter field through the
 * structural comparer rather than the target's primitive `==`.
 *
 * Kotlin's generated `equals` compares each field with `==` — i.e. with that field's OWN equality —
 * so a field holding another record, a list or a map is structural there too. Only the
 * NON-NULLABLE scalars ([KotlinMetadata.PRIMITIVE_EQUALITY_TYPE_BASES]) are safe to hand to the
 * target's operator directly, which is why a `List<Int>` field that arrives from the wire as
 * `{1: 0}` still compares by content and a `val x: Int` still compares as `x == other.x`.
 */
/**
 * This file's import directives as the PROGRAM wrote them: the runtime library's
 * ([KtoxKotlinRuntime.importLibraryInto], and the names it imports one by one), which the parser adds for the
 * frontend alone, left out. Every by-name
 * resolution reads these; a wildcard of the runtime's own package read by name claimed any call of a name the runtime
 * declares - `result.fold(...)` became the runtime's `Sequence.fold`.
 */
fun org.jetbrains.kotlin.psi.KtFile.writtenImportDirectives(): List<org.jetbrains.kotlin.psi.KtImportDirective> = importFacts().written

/** Whether this file takes the runtime library: its wildcard import, which the parser adds for the frontend. */
fun org.jetbrains.kotlin.psi.KtFile.takesRuntimeLibrary(): Boolean = importFacts().takesLibrary

/**
 * The facts of a file's imports every by-name resolution asks, as the file stands at its modification stamp: they were
 * filtered out of the import list again on every call, per name read (a list built and grown each time, most of what
 * `getReceiverFqn` and `resolveFqn` cost on pocket2). Any change to the tree advances the stamp.
 */
private class ImportFacts(
    val stamp: Long,
    val written: List<org.jetbrains.kotlin.psi.KtImportDirective>,
    val takesLibrary: Boolean,
)

private val IMPORT_FACTS: org.jetbrains.kotlin.com.intellij.openapi.util.Key<ImportFacts> =
    org.jetbrains.kotlin.com.intellij.openapi.util.Key.create("ktox.importFacts")

private fun org.jetbrains.kotlin.psi.KtFile.importFacts(): ImportFacts {
    val stamp = modificationStamp
    getUserData(IMPORT_FACTS)?.takeIf { it.stamp == stamp }?.let { return it }
    val all = importDirectives
    val written =
        all.filterNot {
            val fqn = it.importedFqName?.asString()
            fqn == KtoxKotlinRuntime.LIBRARY_PACKAGE || fqn?.substringBeforeLast('.') == KtoxKotlinRuntime.LIBRARY_PACKAGE
        }
    val takesLibrary = all.any { it.isAllUnder && it.importedFqName?.asString() == KtoxKotlinRuntime.LIBRARY_PACKAGE }
    return ImportFacts(stamp, written, takesLibrary).also { putUserData(IMPORT_FACTS, it) }
}

fun KtParameter.fieldComparesStructurally(): Boolean {
    val ref = typeReference ?: return true
    val text = KtoxAnalysis.typeFqnOfTypeReference(ref) ?: ref.text
    val normalized = text.substringBefore('<').trim()
    if (normalized.endsWith("?")) return true
    return normalized.substringAfterLast('.') !in KotlinMetadata.PRIMITIVE_EQUALITY_TYPE_BASES
}

/** Whether this `vararg` parameter's elements may be null ([KtoxLoweringPass.VARARG_HOLDS_NULLS]). */
fun KtParameter.varargHoldsNulls(): Boolean = getUserData(KtoxLoweringPass.VARARG_HOLDS_NULLS) == true

/** Map type bases and factories that produce a MUTABLE map. */
private val MUTABLE_MAP_TYPE_BASES =
    setOf("MutableMap", "HashMap", "LinkedHashMap", "SortedMap", "TreeMap")

private val MUTABLE_MAP_FACTORY_NAMES =
    setOf("mutableMapOf", "hashMapOf", "linkedMapOf", "sortedMapOf")

/**
 * Whether [this] expression is statically known to be a **MUTABLE** Map — the decision that says
 * WHICH operator Kotlin bound for `m += pair` / `m -= key`.
 *
 * On a `MutableMap` receiver Kotlin resolves those to `MutableMap.plusAssign`/`minusAssign`, which
 * are `put`/`remove` — IN PLACE. On a read-only `var m: Map<K, V>` it resolves to `plus`/`minus`
 * followed by an assignment, which really does rebind. Both emitters used the rebinding form
 * unconditionally, so a map reached through a parameter or a field never saw the write at all — and
 * in JS a `val` local made it a hard `TypeError: Assignment to constant variable`. Neither emitter
 * can derive the distinction from the operator token, so it is decided here.
 *
 * Conservative: false when the type is unknown, which keeps the historic rebinding behaviour.
 */
fun KtExpression.resolvesToMutableMapType(): Boolean {
    val e = unwrapThisQualifier(stripNotNullAssertions(this)) ?: return false
    if (e is KtCallExpression && e.calleeExpression?.text in MUTABLE_MAP_FACTORY_NAMES) return true
    val base = collectionTypeBase(e, this) ?: return false
    return base in MUTABLE_MAP_TYPE_BASES || base in MUTABLE_MAP_FACTORY_NAMES
}

/** List type bases and factories that produce a MUTABLE list. */
private val MUTABLE_LIST_TYPE_BASES =
    setOf("MutableList", "ArrayList", "ArrayDeque")

private val MUTABLE_LIST_FACTORY_NAMES =
    setOf("mutableListOf", "arrayListOf")

/**
 * Whether [this] expression is statically known to be a **MUTABLE** List — the [resolvesToMutableMapType] and
 * [resolvesToMutableSetType] twin, answering the same question for `xs += x` / `xs -= x`.
 *
 * On a `MutableList` receiver Kotlin resolves those to `MutableCollection.plusAssign`/`minusAssign`, which add and
 * remove IN PLACE, so every name holding the list sees the change. On a read-only `var xs: List<T>` it resolves to
 * `plus`/`minus` and an assignment, which really does rebind that one name. The operator token cannot tell them
 * apart, so it is decided here.
 *
 * Conservative: false when the type is unknown, which keeps the rebinding behaviour.
 */
fun KtExpression.resolvesToMutableListType(): Boolean {
    val e = unwrapThisQualifier(stripNotNullAssertions(this)) ?: return false
    if (e is KtCallExpression && e.calleeExpression?.text in MUTABLE_LIST_FACTORY_NAMES) return true
    val base = collectionTypeBase(e, this) ?: return false
    return base in MUTABLE_LIST_TYPE_BASES || base in MUTABLE_LIST_FACTORY_NAMES
}

private val LIST_FACTORY_NAMES =
    setOf("listOf", "mutableListOf", "arrayListOf", "emptyList", "listOfNotNull", "arrayOf", "emptyArray")

/** `.toX()` conversions that produce a List/Array. */
private val LIST_CONVERSION_NAMES = setOf("toList", "toMutableList", "toTypedArray", "sorted", "sortedBy", "sortedByDescending", "sortedWith", "reversed", "distinct")

/**
 * Chain ops that PRESERVE listness: `list.<op>{...}` is a List whenever the receiver is.
 * (On a Map receiver `filter` returns a Map — the recursion below only adds truth when the
 * receiver POSITIVELY resolves to a list, so map chains are unaffected.)
 */
private val LIST_PRESERVING_OPS =
    setOf(
        "filter", "filterNot", "filterNotNull", "map", "mapNotNull", "mapIndexed",
        "take", "takeWhile", "drop", "dropWhile", "flatten", "shuffled", "onEach",
    )

/** Type-name bases (the part before any `<...>`) that denote a List/Array. */
private val LIST_TYPE_BASES =
    setOf("List", "MutableList", "ArrayList", "ArrayDeque", "Array", "Collection", "MutableCollection", "Iterable")

/**
 * Whether [this] expression's TYPE is `kotlin.sequences.Sequence` — a POSITIVE answer, unlike
 * "did not resolve to a list", which a Sequence also satisfies and which is what routed a
 * destructured sequence lambda into the map (k, v) helpers (`:mapTransform(…)` — a nil method).
 *
 * Deliberately type-only: the SYNTACTIC chain walk belongs to each emitter's chain classifier, which
 * knows the shapes its own intermediates take.
 */
fun KtExpression.resolvesToSequenceType(): Boolean {
    val fqn = KtoxAnalysis.typeFqnOf(this)?.substringBefore('<')?.removeSuffix("?") ?: return false
    return fqn == "kotlin.sequences.Sequence"
}

/**
 * Whether [this] expression is statically known to be a Kotlin **List/Array**. Same three shapes as
 * [resolvesToSetType], plus list-preserving chain ops over a positively-list receiver
 * (`pairs.filter { … }.map { … }` stays a List through every step, #91); conservative: false when
 * the type is unknown.
 */
fun KtExpression.resolvesToListType(): Boolean {
    val e = unwrapThisQualifier(stripNotNullAssertions(this)) ?: return false
    when (e) {
        is KtCallExpression ->
            if (e.calleeExpression?.text in LIST_FACTORY_NAMES) return true
        is KtDotQualifiedExpression -> {
            val callee = (e.selectorExpression as? KtCallExpression)?.sourceCalleeName()
            if (callee in LIST_CONVERSION_NAMES) return true
            if (callee in LIST_PRESERVING_OPS && e.receiverExpression.resolvesToListType()) return true
        }
        // A BRANCHING expression is a list when its branches are: an if/when has no resolvable
        // type of its own, so `xs + (if (p) listOf(y) else emptyList())` read as a list plus an
        // ELEMENT and nested the branch's list inside the result (pocket2 KTOX-ISSUES #205).
        // One branch is enough — the other is the empty case by construction.
        is KtIfExpression ->
            if (e.then?.resolvesToListType() == true || e.`else`?.resolvesToListType() == true) {
                return true
            }

        is KtWhenExpression ->
            if (e.entries.any { entry -> entry.expression?.resolvesToListType() == true }) {
                return true
            }

        // A `+` CHAIN over lists is still a list, and chaining is how it is written: `a + b + c`
        // nests, so the OUTER `+`'s left operand is the inner `+` — an expression with no
        // resolvable type of its own, which left the outer one lowering to arithmetic on two
        // tables (pocket2 KTOX-ISSUES #202).
        is KtBinaryExpression -> {
            if (e.operationToken == KtTokens.PLUS &&
                (e.left?.resolvesToListType() == true || e.right?.resolvesToListType() == true)
            ) {
                return true
            }
            // A `-` chain classifies by its LEFT spine only: `-` answers the RECEIVER's kind,
            // and `mapOf(…) - listOf(keys)` is a MAP with a list-typed right operand.
            if (e.operationToken == KtTokens.MINUS && e.left?.resolvesToListType() == true) {
                return true
            }
        }
        else -> {}
    }
    val base = collectionTypeBase(e, this) ?: return false
    return base in LIST_TYPE_BASES || base in LIST_FACTORY_NAMES
}

/**
 * Whether [this] expression POSITIVELY resolves to a Kotlin collection (List/Array, Set, or Map) —
 * the shape check core uses to keep stdlib collection calls stdlib even when a user class
 * somewhere declares a member with the same name (see classifyStdlibSelectorCall).
 */
fun KtExpression.resolvesToCollectionType(): Boolean =
    resolvesToListType() || resolvesToSetType() || resolvesToMapType()

/** Maps a Kotlin collection-factory function name to the collection type it produces (else null). */
private fun collectionConstructorType(name: String): String? =
    when (name) {
        "listOf", "arrayListOf", "emptyList" -> "List"
        "mutableListOf" -> "MutableList"
        "setOf", "emptySet" -> "Set"
        "mutableSetOf", "hashSetOf", "linkedSetOf", "sortedSetOf", "linkedHashSetOf" -> "MutableSet"
        "mapOf", "emptyMap" -> "Map"
        "mutableMapOf" -> "MutableMap"
        "arrayOf", "emptyArray" -> "Array"
        // The PRIMITIVE array factories. Absent, an untyped `val xs = intArrayOf(7, 8)` resolved to
        // no type at all, so its reads skipped the 0-based conversion every DECLARED IntArray gets:
        // `xs[0]` read nothing and `xs[1]` read the first element.
        "intArrayOf" -> "IntArray"
        "longArrayOf" -> "LongArray"
        "floatArrayOf" -> "FloatArray"
        "doubleArrayOf" -> "DoubleArray"
        "byteArrayOf" -> "ByteArray"
        "shortArrayOf" -> "ShortArray"
        "booleanArrayOf" -> "BooleanArray"
        "charArrayOf" -> "CharArray"
        else -> null
    }

/**
 * The element type of a `val x = collection[i]` initializer — e.g. `val spec = roster[i]` where
 * `roster: List<Spec>` (or `val roster = listOf(Spec(...), ...)`) → `"Spec"`. Resolves the indexed
 * collection's declaration (enclosing block local, class member, or top-level `val`) and reads its element
 * type from an explicit `List<T>`/`Set<T>`/... annotation, a `listOf<T>()` type argument, or the type of
 * the first `listOf(...)` element. Returns null when the initializer is not a plain list index or the
 * element type can't be determined.
 */
private fun inferTypeFromArrayAccessInitializer(prop: KtProperty): String? {
    val access = stripNotNullAssertions(prop.initializer) as? KtArrayAccessExpression ?: return null
    val arrayRef = access.arrayExpression as? KtNameReferenceExpression ?: return null
    findDeclaringProperty(arrayRef, arrayRef.getReferencedName())
        ?.let(::collectionPropertyElementType)
        ?.let { return it }
    // A CROSS-FILE top-level collection (`import ...config.UnitConfig`; declared in another
    // file): the same-file walk above misses it, leaving the local untyped - and a
    // same-named name-routed extension could then hijack its member reads (#167:
    // `val cfg = UnitConfig[k]!!; cfg.types` rode `val PocketUnit.types`' free face).
    // The compiled facade's generic signature names the element/value type.
    (
        resolveTopLevelPropertyGenericType(prop.containingKtFile, arrayRef.getReferencedName())
            as? java.lang.reflect.ParameterizedType
    )?.actualTypeArguments
        ?.lastOrNull()
        ?.let { arg ->
            val name = (arg as? Class<*>)?.simpleName
                ?: arg.typeName.substringAfterLast('.').substringBefore('<')
            if (name.isNotEmpty() && name.first().isUpperCase()) return name
        }
    // The indexed collection may itself be a typed PARAMETER or a chain-initialized local
    // (`val unit = sortedUnits[i]` where `sortedUnits = units.sortedByDescending { … }`) —
    // the full element resolver covers both (pocket2 KTOX-ISSUES #44).
    return inferReceiverElementType(arrayRef, arrayRef)
}

/** The nearest `val`/`var` named [name] visible from [context] — enclosing block, class member, or top-level. */
fun findDeclaringProperty(
    context: KtExpression,
    name: String,
): KtProperty? {
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = context
    while (current != null) {
        if (current is KtBlockExpression) {
            current.statements
                .filterIsInstance<KtProperty>()
                .find { it.name == name }
                ?.let { return it }
        }
        if (current is KtClassOrObject) {
            current.declarations
                .filterIsInstance<KtProperty>()
                .find { it.name == name }
                ?.let { return it }
        }
        current = current.parent
    }
    return context.containingKtFile.declarations
        .filterIsInstance<KtProperty>()
        .find { it.name == name }
}

/** The element type of a collection-typed [prop] — from an explicit `List<T>`, a `listOf<T>()`, or its args. */
private fun collectionPropertyElementType(prop: KtProperty): String? {
    prop.typeReference?.text?.let { extractCollectionElementType(it)?.let { et -> return et } }
    val init = stripNotNullAssertions(prop.initializer) as? KtCallExpression ?: return null
    val callee = init.sourceCalleeName() ?: return null
    val kind = collectionConstructorType(callee) ?: return null
    // Explicit factory type argument wins: `listOf<Spec>()`. A MAP factory's indexed-access
    // element is its VALUE type — the LAST type argument (`mutableMapOf<String, Spec>()` → Spec).
    val typeArg = if (kind.endsWith("Map")) init.typeArguments.lastOrNull() else init.typeArguments.firstOrNull()
    typeArg?.text?.cleanType()?.let { return it }
    // Otherwise infer from the first element's constructor/factory name: `listOf(Spec("a"))` → "Spec".
    val firstArg = init.valueArguments.firstOrNull()?.getArgumentExpression() as? KtCallExpression ?: return null
    return firstArg.sourceCalleeName()?.cleanType()
}

internal fun resolveTypeFromProperty(prop: KtProperty): String? {
    val typeRef = prop.typeReference
    if (typeRef != null) return typeRef.text.cleanType()
    // Strip !! (not-null assertion) before inspecting the initializer kind.
    val init = stripNotNullAssertions(prop.initializer)
    if (init is KtCallExpression) {
        val callee = init.calleeExpression
        if (callee is KtNameReferenceExpression) {
            val name = callee.getReferencedName()
            // A collection-factory call yields a collection, not a type named after the function:
            // `val xs = mutableListOf<T>()` is a MutableList, not a "mutableListOf". Mapping this lets
            // downstream code (Lua 0→1 index conversion, the collection-vs-method `.add` dispatch)
            // recognise the receiver as a collection.
            collectionConstructorType(name)?.let { return it }
            // What the frontend typed the call as, before a guess from the callee's NAME: `val m = other()` is
            // what `other` answers (a MutableMap, which JS then reads as a Map), never a type named `other`. By
            // its simple name, the shape every answer here has.
            KtoxAnalysis.typeFqnOf(init)?.let { return it.substringAfterLast('.') }
            return name.cleanType()
        }
    }
    // Elvis: `val x = expr ?: throw/default` — unwrap and try the LHS (constructor call only;
    // dot-method and array-access cases require a `context` expression and are handled in
    // [resolveLocalVariableType] via [inferReturnTypeFromMethodCall] and
    // [inferTypeFromElvisArrayAccess].
    if (init is KtBinaryExpression && init.operationToken == KtTokens.ELVIS) {
        val elvisLhs = stripNotNullAssertions(init.left)
        if (elvisLhs is KtCallExpression) {
            val callee = elvisLhs.calleeExpression as? KtNameReferenceExpression
            if (callee != null) {
                val name = callee.getReferencedName()
                collectionConstructorType(name)?.let { return it }
                KtoxAnalysis.typeFqnOf(elvisLhs)?.let { return it.substringAfterLast('.').trimEnd('?') }
                return name.cleanType()
            }
        }
        // `val fx = xs ?: listOf()` — a collection-factory FALLBACK types the elvis result
        // just as well as the left side would; without it the local stayed untyped and e.g.
        // `fx[0]` skipped the 0→1 index conversion (pocket2 KTOX-ISSUES #32).
        val elvisRhs = stripNotNullAssertions(init.right)
        if (elvisRhs is KtCallExpression) {
            val callee = elvisRhs.calleeExpression as? KtNameReferenceExpression
            if (callee != null) collectionConstructorType(callee.getReferencedName())?.let { return it }
        }
        // Or a plain left-side NAME whose declared type is resolvable (`xs: List<String>?`).
        if (elvisLhs is KtNameReferenceExpression) {
            elvisLhs.resolveLocalVariableType(elvisLhs.getReferencedName())?.let { return it.trimEnd('?') }
        }
    }
    return null
}

/**
 * The integer type produced by a `.toInt()` / `.toLong()` / `.toShort()` / `.toByte()` conversion
 * initializer (e.g. `val n = something.toInt()` → `"Int"`), or null for any other initializer. The
 * conversion's result type is fixed by the call itself, so no receiver-type resolution is needed.
 */
private fun integerConversionInitializerType(initializer: KtExpression?): String? {
    val call =
        (stripNotNullAssertions(initializer) as? KtDotQualifiedExpression)
            ?.selectorExpression as? KtCallExpression ?: return null
    return when (call.sourceCalleeName()) {
        "toInt" -> "Int"
        "toLong" -> "Long"
        "toShort" -> "Short"
        "toByte" -> "Byte"
        else -> null
    }
}

/**
 * Strips any chain of `!!` (not-null assertion) postfix operators from [expr],
 * returning the innermost non-`!!` expression.  Returns [expr] unchanged when
 * the expression is not a `!!` postfix.
 */
fun stripNotNullAssertions(expr: KtExpression?): KtExpression? {
    var e = expr
    // PARENTHESES carry no meaning past the parser, and a shape check that stops at them sees an
    // expression with no resolvable type. `xs + (if (p) listOf(y) else emptyList())` then lowered
    // to an ELEMENT append and nested the whole list inside the result (pocket2 KTOX-ISSUES #205).
    while (true) {
        when {
            e is KtPostfixExpression && e.operationReference.text == "!!" -> e = e.baseExpression
            e is KtParenthesizedExpression -> e = e.expression
            else -> return e
        }
    }
}

/**
 * Infers the element type of `val x = arr["key"] ?: throw/default` by:
 * 1. Resolving the receiver type of the array access expression (e.g. `DollarStatic`).
 * 2. First trying a direct member `get(key)` method on that class via classpath reflection.
 * 3. If not found (common for Kotlin extension operators), scanning all classes in packages
 *    that are explicitly imported under the name `get` (e.g. `import com.example.pkg.get`)
 *    for a static method whose first parameter is the receiver type.
 *
 * Returns the simple class name of the element type (e.g. `"Panel"`), or `null` when the
 * type cannot be determined.
 */
private fun inferTypeFromElvisArrayAccess(
    prop: KtProperty,
    context: KtExpression,
): String? {
    val rawInit = stripNotNullAssertions(prop.initializer)
    val elvisExpr =
        (rawInit as? KtBinaryExpression)?.takeIf { it.operationToken == KtTokens.ELVIS }
            ?: return null
    val lhs = stripNotNullAssertions(elvisExpr.left) as? KtArrayAccessExpression ?: return null

    val arrRef = lhs.arrayExpression as? KtNameReferenceExpression ?: return null
    val arrName = arrRef.getReferencedName()
    val file = context.containingKtFile

    // Resolve the receiver's declared type (e.g. "DollarStatic").
    // When the receiver is a top-level property (imported by name, not a local variable),
    // use the canonical class name returned by classpath reflection so that the FQN is
    // immediately available without a second import-lookup step.
    val arrType =
        context.resolveLocalVariableType(arrName) ?: run {
            file.writtenImportDirectives()
                .firstOrNull {
                    !it.isAllUnder && it.importedFqName?.shortName()?.asString() == arrName
                }?.importedFqName
                ?.asString()
                ?.let { fqn -> resolveTopLevelPropertyClass(fqn)?.canonicalName }
        } ?: return null

    // Build the FQN of the receiver type from imports.
    val arrFqn =
        if (arrType.contains('.')) {
            arrType
        } else {
            var resolved: String? = null
            for (import in file.writtenImportDirectives()) {
                val fqn = import.importedFqName?.asString() ?: continue
                if (fqn.endsWith(".$arrType") || fqn == arrType) {
                    resolved = fqn
                    break
                }
            }
            resolved ?: run {
                val pkg = file.packageFqName.asString()
                if (pkg.isNotEmpty()) "$pkg.$arrType" else arrType
            }
        }

    // 1. Try member `get` on the receiver class itself.
    val memberResult = resolveMethodReturnTypeFromClasspath(arrFqn, "get")
    if (memberResult != null) return memberResult.substringAfterLast('.').trimEnd('?')

    // 2. Try extension `get` — scan each package that is imported under the name "get".
    //    Kotlin extension functions are compiled as static methods in a file-level class
    //    (a file-facade class) with the receiver as the first parameter.
    for (import in file.writtenImportDirectives()) {
        if (import.isAllUnder) continue
        val shortName = import.importedFqName?.shortName()?.asString() ?: continue
        if (shortName != "get") continue
        val pkg = import.importedFqName!!.asString().substringBeforeLast('.')
        val extResult = resolveExtensionMethodReturnTypeFromPackage(pkg, "get", arrFqn)
        if (extResult != null) return extResult.substringAfterLast('.').trimEnd('?')
    }

    return null
}

/**
 * Collect a map of class name -> set of operator method names
 * for every class in the file that defines any operator overloads.
 *
 * This includes both member functions and top-level extension functions.
 * **Infix member functions** are also included so that `a infixFn b` can be
 * dispatched as `a:infixFn(b)` at call sites.
 */
fun KtFile.collectOperatorOverloadClasses(): Map<String, Set<String>> {
    val result = mutableMapOf<String, Set<String>>()

    // Classes in this file
    declarations
        .filterIsInstance<KtClassOrObject>()
        .forEach { cls ->
            val ops =
                cls.body
                    ?.declarations
                    ?.filterIsInstance<KtNamedFunction>()
                    ?.filter { func ->
                        (
                            func.name in KotlinMetadata.OPERATOR_METHOD_NAMES &&
                                (
                                    func.hasModifier(KtTokens.OPERATOR_KEYWORD) ||
                                        // An override of an operator is one without the keyword (`override fun plus` of an
                                        // interface's `operator fun plus`): the frontend's descriptor says so.
                                        func.hasModifier(KtTokens.OVERRIDE_KEYWORD) && KtoxAnalysis.isOperatorFunction(func) == true
                                )
                        ) ||
                            func.hasModifier(KtTokens.INFIX_KEYWORD) ||
                            // Comparable's compareTo is an operator by inheritance: `override fun compareTo` carries
                            // no `operator` keyword of its own, and `a < b` on the class is that call.
                            (func.name == "compareTo" && func.valueParameters.size == 1)
                    }?.mapNotNull { it.name }
                    ?.toSet()
            if (!ops.isNullOrEmpty()) {
                cls.name?.let {
                    result[it] = ops
                }
            }
        }

    // Also look at top-level functions in this file that are operators
    // (extensions)
    declarations
        .filterIsInstance<KtNamedFunction>()
        .filter { it.hasModifier(KtTokens.OPERATOR_KEYWORD) }
        .forEach { func ->
            val receiverType =
                func.receiverTypeReference
                    ?.text
                    ?.substringBefore("<")
                    ?.substringBefore("?")
                    ?.trim()
            val opName = func.name
            if (receiverType != null && opName != null && opName in KotlinMetadata.OPERATOR_METHOD_NAMES) {
                val existing = result[receiverType] ?: emptySet()
                result[receiverType] = existing + opName
            }
        }

    return result
}

private fun String.cleanType(): String =
    this
        .substringBefore("<")
        .substringBefore("?")
        .trim()

/**
 * Returns `true` if the first argument of the call is a `Regex` constructor call.
 */
val KtCallExpression.isFirstArgRegex: Boolean
    get() {
        val firstArg = valueArguments.firstOrNull()?.getArgumentExpression()
        if (firstArg is KtCallExpression) {
            val name = firstArg.sourceCalleeName()
            return name == "Regex"
        }
        return false
    }

/**
 * If this binary expression is a simple assignment `propName = rhs` where [propName]
 * is a non-local member property of [ownerClass], AND the expression is inside a class
 * init block (not a named function body or property accessor body), returns the [KtProperty].
 * Returns `null` otherwise.
 *
 * This is pure Kotlin/PSI detection — language-agnostic.  Language modules call this
 * from their binary-expression transpiler in the `=` case and then delegate rendering to
 * [KtExpressionTranspiler.transpileMemberPropertyAssignment].
 *
 * The restriction to init blocks reflects Kotlin semantics: inside an `init {}` block,
 * bare member-property names always refer to backing fields on `this`.  Inside a named
 * function or property accessor, bare names may still refer to class members but the
 * existing routing logic (via `this.name = rhs`) already handles that path.
 */
fun KtBinaryExpression.asMemberPropertyAssignment(ownerClass: KtClassOrObject?): KtProperty? {
    if (operationToken != KtTokens.EQ) return null
    if (ownerClass == null) return null
    val leftExpr = left as? KtNameReferenceExpression ?: return null
    val propName = leftExpr.getReferencedName()
    val prop =
        ownerClass.declarations
            .filterIsInstance<KtProperty>()
            .find { it.name == propName && !it.isLocal } ?: return null
    // Only apply inside init blocks: stop at any named-function or accessor boundary,
    // and also stop if no KtAnonymousInitializer ancestor is found before the class body.
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = this.parent
    var inInitBlock = false
    while (current != null && current !is KtClassOrObject) {
        when {
            // Named function or accessor body → this is NOT an init block context
            current is KtPropertyAccessor || current is KtNamedFunction -> return null

            current is KtAnonymousInitializer -> inInitBlock = true
        }
        current = current.parent
    }
    return if (inInitBlock) prop else null
}

/**
 * Returns `true` when [name] is shadowed at this expression's position by a local variable
 * or function parameter introduced between the expression and the nearest enclosing class
 * boundary.
 *
 * Unlike [isLocalVariableName], this function does **not** treat class constructor parameters
 * as local bindings — it stops walking at a [KtClassOrObject] boundary.  This makes it
 * suitable for checking whether a bare name still refers to a class-member property (direct
 * or inherited) rather than a local binding, so that `@get:NativeName` / `@set:NativeName`
 * function-call accessors can be applied unconditionally for any property that carries those
 * annotations.
 */
/** The simple name of the class/object enclosing this declaration (a member or constructor `val`), or null if top-level. */
fun KtNamedDeclaration.enclosingClassSimpleName(): String? {
    var p: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = parent
    while (p != null) {
        if (p is KtClassOrObject) return p.name
        p = p.parent
    }
    return null
}

/**
 * Whether [declaration] ends the scopes a bare name is looked up through: a NAMED class does, an object expression or a
 * local class does not - Kotlin captures the enclosing function's locals in them.
 */
private fun isScopeBoundary(declaration: KtClassOrObject): Boolean =
    !((declaration is org.jetbrains.kotlin.psi.KtObjectDeclaration && declaration.isObjectLiteral()) || declaration.isLocal)

fun KtExpression.isShadowedByLocalBinding(name: String): Boolean {
    // The frontend's binding first: the reference IS a local's or it is not, whatever the scopes around it look like.
    if (this is org.jetbrains.kotlin.psi.KtNameReferenceExpression && getReferencedName() == name) {
        KtoxAnalysis.bindsToLocalDeclaration(this)?.let { return it }
    }
    var child: org.jetbrains.kotlin.com.intellij.psi.PsiElement = this
    var current: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = astParentOf(this)
    while (current != null) {
        when (current) {
            // A NAMED class is a boundary: its members shadow nothing outside it, and nothing outside it is in scope.
            // An object EXPRESSION or a local class is not: Kotlin captures the enclosing function's locals there, and
            // `object : Props { override val style = style }` inside `fun child(style: String)` reads the PARAMETER -
            // stopping here read the object's own property, nil (pocket2 PopupLayer.createChild on lua).
            is KtClassOrObject -> if (isScopeBoundary(current)) return false
            // The statements before the one holding this expression: `val x = <init>` does not shadow references
            // WITHIN its own initializer (`val parent = parent.valid()` reads the member accessor on the RHS).
            is KtBlockExpression -> if (precedingStatementBinds(child, name)) return true
            is KtNamedFunction -> if (current.valueParameters.any { it.name == name }) return true
            is KtFunctionLiteral -> if (current.valueParameters.any { it.name == name }) return true
            is org.jetbrains.kotlin.psi.KtPropertyAccessor -> if (current.parameter?.name == name) return true
            is org.jetbrains.kotlin.psi.KtSecondaryConstructor -> if (current.valueParameters.any { it.name == name }) return true
            is KtForExpression -> {
                val loop = current.loopParameter
                if (loop?.name == name) return true
                if (loop?.destructuringDeclaration?.entries?.any { it.name == name } == true) return true
            }
            is KtCatchClause -> if (current.catchParameter?.name == name) return true
        }
        child = current
        current = astParentOf(current)
    }
    return false
}

/**
 * The callee's SOURCE name for resolution/type-inference. After [KtoxLoweringPass] renames the tree to
 * final target names, classpath/JVM lookups must still key on the SOURCE name — the lowering stamps it
 * as userData. CORE-internal; language modules never see source names.
 */
fun KtCallExpression.sourceCalleeName(): String? =
    getUserData(KtoxLoweringPass.SOURCE_CALLEE_NAME)
        ?: (calleeExpression as? KtNameReferenceExpression)?.getReferencedName()

/**
 * True when this call IS the stdlib scope function [name] — classified by the lowering pass (a
 * user-defined same-named function is NOT). For unlowered trees falls back to the historic name check.
 * Language modules use THIS, never raw callee-name equality.
 */
fun KtCallExpression.isScopeFunctionCall(name: String): Boolean {
    getUserData(KtoxLoweringPass.SCOPE_FUNCTION)?.let { return it == name }
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) return false
    return (calleeExpression as? KtNameReferenceExpression)?.getReferencedName() == name
}

/**
 * True when the languages may apply their NAME-BASED stdlib lowerings to this member access (`size` →
 * length/`#`, Pair indices, …): the lowering classified it as claimed by NO user or native member. On an
 * unlowered tree falls back to eligible (the historic behavior). Language modules use THIS to gate their
 * stdlib property branches — never a bare name match.
 */
fun KtQualifiedExpression.isStdlibEligibleMember(): Boolean {
    if (getUserData(KtoxLoweringPass.STDLIB_ELIGIBLE) == true) return true
    return containingKtFile.getUserData(KtoxLoweringPass.LOWERED) != true
}

/**
 * True when the languages may apply their NAME-BASED stdlib CALL lowerings to this call
 * (`list.add(x)` → helper, `s.split(…)` → helper, inlined scope functions, …): the lowering
 * classified the callee name as claimed by NO user symbol for the receiver. On an unlowered tree
 * falls back to eligible (the historic behavior). Language modules use THIS to gate their stdlib
 * call branches — never a bare name match.
 */
fun KtCallExpression.isStdlibEligibleCall(): Boolean {
    if (getUserData(KtoxLoweringPass.STDLIB_ELIGIBLE) == true) return true
    return containingKtFile.getUserData(KtoxLoweringPass.LOWERED) != true
}

/**
 * The exception a negative size raises in this call of one of Kotlin's SIZED factories (`IntArray(3)`, `List(n) { }`,
 * `arrayOfNulls(n)`), named [name] in the output; null where it is none of them. A program's own class named `List` or
 * `Array` is its construction, whatever the name. The capitalized names ask no [isStdlibEligibleCall]: the
 * classification a member call gets does not reach a constructor-shaped call.
 */
fun KtCallExpression.negativeSizeExceptionOf(name: String): String? {
    val negative = KotlinMetadata.NEGATIVE_SIZE_EXCEPTIONS[name] ?: return null
    if (KtoxAnalysis.typeFqnOf(this)?.startsWith("kotlin.") == false) return null
    if (name == KotlinMetadata.ARRAY_OF_NULLS && !isStdlibEligibleCall()) return null
    return negative
}

/**
 * True when the frontend bound this call to the standard library's own function ([boundToStandardLibrary]) and core
 * classified it for no stdlib lowering ([KtoxLoweringPass.STDLIB_ELIGIBLE]). An emitter about to write such a call out
 * verbatim, as a method on the receiver or as a global, reaches nothing in either runtime (#234): `"a.b".replaceAfter(…)`
 * built clean and failed the first time it ran. The emitter asks this first and refuses loudly instead.
 */
fun KtCallExpression.isUnloweredStandardLibraryCall(): Boolean =
    boundToStandardLibrary() &&
        getUserData(KtoxLoweringPass.STDLIB_ELIGIBLE) != true &&
        // A runtime class's member (a StringBuilder's `append`) is the plain member every target defines, and its
        // companion static (`Result.success(x)`) the runtime class's own.
        getUserData(KtoxLoweringPass.RUNTIME_CLASS_MEMBER) != true &&
        getUserData(KtoxLoweringPass.RUNTIME_CLASS_STATIC) == null &&
        // A call through a function value binds to the function type's own `invoke`: a plain call, in every target.
        getUserData(KtoxLoweringPass.INVOKES_FUNCTION_VALUE) != true

/**
 * True when the frontend bound this call — or named-infix operation — to the STANDARD LIBRARY's
 * own function ([KtoxLoweringPass.STANDARD_LIBRARY_CALLEE]). A lowering that IS a stdlib function
 * (`a.to(b)` as the Pair, `x.pow(y)` as `Math.pow`) applies to such a call and to nothing that
 * merely shares the name: a program member called `to` or `pow` is the member. A positive fact
 * only — an unanalyzed tree has no such binding, and no lowering stands in for the program's own
 * declaration on a guess.
 */
fun KtElement.boundToStandardLibrary(): Boolean = getUserData(KtoxLoweringPass.STANDARD_LIBRARY_CALLEE) == true

/**
 * True when [this] body calls a member FUNCTION through its declaration's implicit `this` (`field(3)` in a getter of the
 * class declaring `fun field(n: Int)`), as the frontend bound it. A target that marks a member read-only has to leave
 * such a body writable: the member it calls may write the object.
 */
fun KtExpression.callsImplicitReceiverMemberFunction(): Boolean =
    org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
        .findChildrenOfType(this, KtCallExpression::class.java)
        .plus(listOfNotNull(this as? KtCallExpression))
        .any { it.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)?.implicitReceiverClass != null }

/**
 * The package of the standard library's TOP-LEVEL function this bare call is to (`kotlin.io` for `println`, `kotlin.math`
 * for `sqrt`), or null when it is not one: the frontend bound it to the stdlib, to no receiver and no program
 * declaration. A target whose runtime provides such a function in a scope of its own reaches it by that scope; the call
 * is written in the program's.
 */
fun KtCallExpression.standardLibraryTopLevelPackage(): String? =
    getUserData(KtoxLoweringPass.STANDARD_LIBRARY_TOP_LEVEL)?.takeIf { boundToStandardLibrary() }

/**
 * The free-face facts of a CLASSPATH extension the frontend bound this call — dotted, named
 * infix, or bare through a local — to ([ExtensionEmission]), or null when it is not one: a call
 * the frontend did not bind, one bound to a member, to a SOURCE extension (its free face is
 * already on the tree, [KtoxLoweringPass.FREE_FUNCTION_CALL]) or to a `@NativeName` extension
 * (the engine's member, its own route). Each emitter composes the name its declaration emitter
 * composes from these — no marker on the library's source file admits or denies the route.
 */
fun KtElement.boundClasspathExtension(): ExtensionEmission? {
    val callee = getUserData(KtoxLoweringPass.RESOLVED_CALLEE) ?: return null
    if (!callee.isExtension || callee.declaration != null || callee.nativeName != null) return null
    return callee.extensionEmission
}

/**
 * The SOURCE name of a NAMED-INFIX call's operation (`a heals b`), stamped by the lowering when it
 * renames the operation reference to the final native name. Null when unlowered or un-renamed —
 * the tree name IS the source name then.
 */
fun KtBinaryExpression.sourceCalleeName(): String? = getUserData(KtoxLoweringPass.SOURCE_CALLEE_NAME)

/**
 * The prefix an extension declaration's emitted FREE face is named with, resolved once by the
 * lowering (`fun Unit.heal()` → `CEngineUnit`, `val ShopItem.asOffer` → `ShopItem`). Null when
 * the receiver names nothing a free face can be built from — a primitive-ish type the LANGUAGE
 * names itself, or an unbounded type parameter — or when the tree is unlowered.
 */
fun KtCallableDeclaration.declaredExtensionReceiverPrefix(): String? = getUserData(KtoxLoweringPass.DECLARED_RECEIVER_PREFIX)

/**
 * CORE classifier: the receiver's free-call prefix for extension [this], recomputed from the
 * declaration — works on UNLOWERED (index) trees where [declaredExtensionReceiverPrefix]'s stamp
 * is absent. Faces:
 *  - a classpath `@NativeName` receiver → the native class name (host tables may never exist as
 *    globals in the running VM, #86);
 *  - a SOURCE `@NativeName` receiver → the same, for the same reason (#151);
 *  - a TYPE-PARAMETER receiver resolves through its extends-bound;
 *  - a VALUE-CLASS receiver → its own simple name (the instance is IDENTITY — a raw
 *    number/string — so colon dispatch can never resolve, #92);
 *  - a PLAIN SOURCE class/interface receiver → its own simple name (#247).
 *
 * That last face is the one that took a silent miscompile to find. A member face — lua's
 * `function ShopItem:asOffer()`, JS's bare `.asOffer` read — resolves only for a value that
 * carries the class's dispatch, and an extension exists precisely because its receivers may not:
 * every type in pocket2's shared module is a NETWORKED snapshot, a plain table in lua and a plain
 * object in JS, built by the engine's event layer and never through a constructor. The colon call
 * found no method and the field read found no field, so `shopItem.asOffer` answered nil/undefined
 * for every offer and the shop rendered zero cards with no error anywhere.
 *
 * Null only when the receiver names nothing this can build a prefix from: a primitive-ish type
 * (the LANGUAGE owns those names — lua's `string_<name>` — so answering here would rename the
 * call site off its declaration) or an unbounded type parameter.
 */
fun KtCallableDeclaration.extensionFreeReceiverPrefix(
    resolveSourceClass: ((String) -> org.jetbrains.kotlin.psi.KtClassOrObject?)? = null,
): String? {
    val receiverText = receiverTypeReference?.text ?: return null
    val originalBase = receiverText.substringBefore('<').substringBefore('?').trim()
    val base =
        typeParameters
            .firstOrNull { it.name == originalBase }
            ?.extendsBound
            ?.text
            ?.substringBefore('<')
            ?.substringBefore('?')
            ?.trim()
            ?: originalBase
    // Keyed on the classpath @NativeName EXISTING, not on it differing from the source name:
    // an identically-named native (`@NativeName("CBaseEntity") interface CBaseEntity`) is just
    // as table-less at runtime — the old `!= originalBase` test classified it as a plain Kotlin
    // receiver and emitted a colon install that indexed a nil global at load (#95).
    val classpathNative = resolveFqn(base, containingKtFile)?.let { resolveNativeNameFromClasspath(it) }
    if (classpathNative != null) return classpathNative
    // A COMPANION object's receiver (`fun Registry.Companion.reset()`): the free face, named for the class and its
    // companion - lua installed `function Registry.Companion:reset()` onto a nil table, and the module did not load.
    if ('.' in base) {
        val owner = resolveSourceClass?.invoke(base.substringBeforeLast('.').substringAfterLast('.'))
        val companion = base.substringAfterLast('.')
        if (owner != null && owner.companionObjects.any { (it.name ?: "Companion") == companion }) {
            return "${owner.name}_$companion"
        }
    }
    resolveSourceClass?.invoke(base)?.let { cls ->
        // A SOURCE-declared extern (class-level @NativeName in THIS project — pocket2's
        // PocketUnit) is just as table-less at runtime as a classpath one: the extension must
        // emit the FREE face, or the colon install indexes a nil global at load (#151).
        cls.annotationEntries
            .firstOrNull { it.shortName?.asString() == "NativeName" }
            ?.let { return cls.nativeName() ?: base }
        // A PLAIN source class/interface: the FREE face too (#247). The class table exists here,
        // so the colon install LOADS — which is exactly why this shipped silently. What the
        // install cannot do is reach a receiver that never went through the constructor, and an
        // extension's receivers routinely have not.
        return base
    }
    // A RUNTIME class's receiver (a StringBuilder, a Regex): every target defines the class in its runtime, and no
    // program table exists to install a member on - lua emitted `function StringBuilder:tag(s)` onto a nil global.
    if (KotlinMetadata.RUNTIME_CLASS_FQNS.any { it.substringAfterLast('.') == base }) return base
    // TYPE-PARAMETER receiver whose bound carried no classpath @NativeName: keep the bound's
    // simple name as the free-call prefix (the historic #82 behavior).
    if (base != originalBase) return base
    if (isValueClassOrTypealias(base, containingKtFile) || isSameFileValueClass(base, containingKtFile)) {
        return base
    }
    // An UNBOUNDED type-parameter receiver (`fun <T> T?.orDefault(d: T)`): every value is one, so no class table can
    // carry the extension - lua installed `function T:orDefault` onto a nil global, and the module did not load. (`Any`
    // itself keeps each language's own naming.)
    if (typeParameters.any { it.name == originalBase }) return "Any"
    // Any other type of the STANDARD LIBRARY (a Sequence, a CharSequence, an IntArray, a Map.Entry, a function): no
    // target has a table of that name to install a member on - lua emitted `function Sequence:second()` onto a nil
    // global, and `function (() -> Int):twice()`, which does not parse.
    return standardReceiverPrefix()
}

/**
 * The free-call prefix of an extension whose receiver is a type of the standard library that no target names itself
 * ([KotlinMetadata.KOTLIN_BUILTIN_TYPES] are each language's own): the type's simple name, `Map_Entry` for a nested
 * one, and `Function` for a function type. Null for any other receiver.
 */
private fun KtCallableDeclaration.standardReceiverPrefix(): String? {
    val reference = receiverTypeReference ?: return null
    var element = reference.typeElement
    while (element is org.jetbrains.kotlin.psi.KtNullableType) element = element.innerType
    if (element is org.jetbrains.kotlin.psi.KtFunctionType) return "Function"
    val written = (element as? org.jetbrains.kotlin.psi.KtUserType)?.text?.substringBefore('<')?.trim() ?: return null
    if (written.substringAfterLast('.') in KotlinMetadata.KOTLIN_BUILTIN_TYPES) return null
    if (KtoxAnalysis.isRuntimeOwnedType(reference) != true) return null
    val fqn = KtoxAnalysis.typeFqnOfTypeReference(reference)?.substringBefore('<')?.removeSuffix("?") ?: return null
    // The classifier's own name, its outer classes before it: `kotlin.collections.Map.Entry` is `Map_Entry`.
    return fqn.split('.').dropWhile { it.firstOrNull()?.isLowerCase() == true }.joinToString("_").takeIf { it.isNotEmpty() }
}

/**
 * The FREE-call prefix for a CLASSPATH extension's receiver: the class-level `@NativeName` when
 * the receiver is engine-native, otherwise its simple name. The classpath analog of
 * [extensionFreeReceiverPrefix] — CORE resolves, language modules render (they route imported jar
 * extensions through this), and the two MUST agree: a jar bundles the transpiled output that
 * DEFINES the emitted name, so a consumer that composes it differently calls a function nobody
 * declared. Returning null for a plain compiled receiver was that disagreement (#247): the source
 * face now emits the free form for a plain class, so the classpath face must route to it.
 */
fun classpathExtensionReceiverPrefix(
    receiverFqn: String,
    file: KtFile,
): String? =
    resolveNativeNameFromClasspath(receiverFqn)
        ?: receiverFqn.substringAfterLast('.').takeIf {
            isValueClassOrTypealias(receiverFqn, file) || forNameOrPropertyType(receiverFqn) != null
        }

/** Whether [name] is a `value class` declared in [file] (the classpath face is
 * [isValueClassOrTypealias]; cross-file SOURCE value classes resolve via the symbol index
 * at the call-site face instead). */
private fun isSameFileValueClass(
    name: String,
    file: KtFile,
): Boolean =
    PsiTreeUtil
        .findChildrenOfType(file, KtClass::class.java)
        .any { it.name == name && it.hasModifier(KtTokens.VALUE_KEYWORD) }

/**
 * The FINAL native name of a token-operator's synthesized method (`+=` → a `@NativeName`d
 * `plusAssign`), stamped by the lowering. Null when un-renamed — the source operator method name is
 * correct then. Language modules use THIS; the token form has no tree identifier to read.
 */
fun KtBinaryExpression.operatorNativeName(): String? = getUserData(KtoxLoweringPass.OPERATOR_NATIVE)

/**
 * True when this bare call's callee is a LOCAL VARIABLE holding a value (invoke emission), classified
 * by the lowering. On an unlowered tree falls back to the pure-PSI local check (the historic behavior
 * minus the source-symbol conjunct — unlowered trees never emit real output).
 */
fun KtCallExpression.isLocalInvokeCall(): Boolean {
    if (getUserData(KtoxLoweringPass.LOCAL_INVOKE) == true) return true
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) return false
    return (calleeExpression as? KtNameReferenceExpression)?.let { ref ->
        ref.isLocalVariableName(ref.getReferencedName())
    } == true
}

/**
 * True when this SELECTOR of a safe call (`x?.flag`, `x?.isAlive()`, `f?.invoke()`) can answer `false`
 * (classified at lowering, [KtoxLoweringPass.BOOLEAN_RESULT]) — the emitter must use a false-preserving
 * nil-guard shape (lua's `and … or nil` idiom degrades false to nil).
 */
fun KtExpression.resultCanBeFalse(): Boolean = getUserData(KtoxLoweringPass.BOOLEAN_RESULT) == true

/**
 * A declaration's own effective native name (the trimmed `@NativeName` value for [useSiteTarget]),
 * stamped once by the lowering. Language declaration emitters use THIS - they never read the
 * annotation API. Unlowered trees fall back to the annotation read (core-owned).
 */
fun KtNamedDeclaration.declaredNativeName(useSiteTarget: String? = null): String? {
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) {
        val stamped =
            when (useSiteTarget) {
                null -> getUserData(KtoxLoweringPass.DECLARED_NATIVE)
                "get" -> getUserData(KtoxLoweringPass.DECLARED_GET_NATIVE)
                "set" -> getUserData(KtoxLoweringPass.DECLARED_SET_NATIVE)
                else -> nativeName(useSiteTarget)
            }
        return stamped ?: filePrivateEmittedName(useSiteTarget)
    }
    return nativeName(useSiteTarget) ?: filePrivateEmittedName(useSiteTarget)
}

/**
 * The file-scoped emitted name of a FILE-PRIVATE top-level declaration, or null for anything else.
 *
 * `private` at the top level is FILE-scoped in Kotlin, and both dynamic targets erase that: every
 * top-level declaration lands in one shared namespace — every panorama script in one JS global scope,
 * every transpiled module in one lua global table. Two files that each declare their own
 * `private const val PORTRAIT_TALLNESS` therefore emit the same name twice, and the second file to
 * load either dies whole (`SyntaxError: Identifier 'PORTRAIT_TALLNESS' has already been declared`, so
 * a panorama view silently does not exist) or, in lua, quietly overwrites the first and hands one file
 * the other's value. Nothing in either Kotlin file says the other exists; `private` says the opposite.
 * pocket2 KTOX-ISSUES #222.
 *
 * A private declaration cannot be referenced from outside its file, so renaming it is invisible — this
 * is LOWERED rather than rejected the way colliding class names (#12) and colliding overloads (#9)
 * are. Those name something other files legitimately reach for; this one nobody can, and rejecting it
 * would refuse ordinary Kotlin and push global-unique names back into the user's source, which is the
 * transpiler's problem to solve rather than theirs.
 *
 * DERIVED, not stamped, and that is deliberate: a lowering stamp lands on the lowered COPY of the tree
 * while a call site resolves its callee against the INDEXED copy, so a stamped rename reached the
 * declaration and not one single reference — the emitted lua declared `helper__Test` and still called
 * `helper()`. Computing it from the declaration means every copy answers the same, which is the only
 * property that matters here.
 *
 * ONLY WHEN THE NAME IS ACTUALLY TAKEN, which is the difference between fixing this and breaking
 * builds. Scoping every file-private top-level name unconditionally was tried first: it renamed 117
 * declarations in one consumer and broke four of its simulations, because hand-written lua and JS
 * legitimately call into the emitted globals by name. So the rename is reserved for the case that is
 * already broken — another file emitting the same top-level name — where the alternative is not a
 * working build but a silent overwrite. A name nobody else claims keeps it.
 */
private fun KtNamedDeclaration.filePrivateEmittedName(useSiteTarget: String? = null): String? {
    if (useSiteTarget != null) return null
    if (parent !is KtFile) return null
    if (!hasModifier(org.jetbrains.kotlin.lexer.KtTokens.PRIVATE_KEYWORD)) return null
    // The two shapes that occupy a name in the target's shared namespace. A private top-level CLASS is
    // #12's business, and a typealias emits nothing.
    if (this !is KtProperty && this !is KtNamedFunction) return null
    // EXTENSIONS are out. Their emitted symbol is already namespaced by the receiver
    // (`String_shout`, `<Native>_name`), so the bare-name collision this exists to stop barely
    // applies — and the dispatch machinery BUILDS that name at each call site from receiver plus
    // name, so renaming the declaration only desynchronizes the two halves. It did exactly that:
    // a `private fun String.shout()` in another file started claiming a class member's `s.shout()`.
    if ((this as? org.jetbrains.kotlin.psi.KtCallableDeclaration)?.receiverTypeReference != null) return null
    // Declarations that emit nothing have no name to protect: an external binding IS the host's own
    // global, a literal-replaced reference never reads a symbol, a suppressed definition is unwritten.
    if (this is KtProperty && isExternalBinding()) return null
    if (replaceReferencesWithLiteral() != null) return null
    if (isDefinitionSuppressed()) return null
    val own = name ?: return null
    return if (topLevelNameIsTakenByAnotherFile(own)) "${own}__${containingKtFile.filePrivateScopeToken()}" else null
}

/**
 * Whether another FILE declares a top-level [own] that emits into the same shared namespace.
 *
 * The comparison is by file identity rather than PSI identity because the declaration being emitted is
 * a LOWERED COPY of the indexed tree — `other !== this` is true of a declaration's own indexed twin.
 * Package plus file name is one file, and it is what both copies agree on.
 *
 * With no symbol index pinned there is no source set to ask, so the answer is "not taken": that is the
 * behaviour this repo has always had, and inventing a rename on a guess would be worse than the bug.
 */
private fun KtNamedDeclaration.topLevelNameIsTakenByAnotherFile(own: String): Boolean {
    val index = KtoxSymbolIndex.current() ?: return false
    val selfFile = containingKtFile
    val selfId = "${selfFile.packageFqName.asString()}|${selfFile.name}"
    return index.declarationsNamed(own).any { other ->
        other.parent is KtFile &&
            "${other.containingKtFile.packageFqName.asString()}|${other.containingKtFile.name}" != selfId &&
            (other as? KtCallableDeclaration)?.receiverTypeReference == null &&
            (other is KtProperty || other is KtNamedFunction) &&
            !(other is KtProperty && other.isExternalBinding()) &&
            other.replaceReferencesWithLiteral() == null &&
            !other.isDefinitionSuppressed() &&
            // A name someone chose with @NativeName is not the name this declaration would collide
            // with — that other declaration emits under its own.
            other.nativeName() == null
    }
}

/**
 * The token that makes this file's PRIVATE top-level names its own, in a target whose top level is
 * one shared namespace — see `KtoxLoweringPass.stampFilePrivateName` (#222).
 *
 * The base name is there so a reader of the emitted output can see where a symbol came from; the
 * digest is there because base names are not unique across packages, and two `Util.kt` files each
 * with a `private fun helper()` would otherwise land on the same emitted name — which is the bug,
 * not a fix for it. Same package + same base name is one file, so the pair is enough.
 */
fun KtFile.filePrivateScopeToken(): String {
    val base = name.substringAfterLast('/').substringAfterLast('\\').removeSuffix(".kt")
    val sanitized = base.map { if (it.isLetterOrDigit() || it == '_') it else '_' }.joinToString("")
    val pkg = packageFqName.asString()
    if (pkg.isEmpty()) return sanitized
    // 16 bits, rendered fixed-width: enough to separate the handful of same-named files a source set
    // has, short enough to keep the emitted name readable.
    val digest = (pkg.hashCode() and 0xFFFF).toString(16).padStart(4, '0')
    return "${sanitized}_$digest"
}

/**
 * Which CHAR arithmetic this `+`/`-` is, or null when neither operand is a Char — see
 * [KtoxLoweringPass.CHAR_ARITHMETIC].
 *
 * Kotlin gives Char exactly three arithmetic forms and each answers a different TYPE: `Char + Int`
 * and `Char - Int` are Chars, `Char - Char` is the Int distance between them. Asked of the frontend
 * because a one-character string is indistinguishable from any other at emission.
 */
fun KtBinaryExpression.resolveCharArithmetic(): String? {
    val operation = operationToken
    if (operation != KtTokens.PLUS && operation != KtTokens.MINUS && operation != KtTokens.RANGE) return null
    val leftType = left?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?') ?: return null
    if (leftType != "kotlin.Char") return null
    val rightType = right?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?') ?: return null
    // Kotlin's Char arithmetic is `Char + Int`, `Char - Int` and `Char - Char`; `Char..Char` is a CharRange, which
    // a numeric range helper cannot build from two strings. `Char + String` is String plus.
    return when {
        rightType == "kotlin.Char" && operation == KtTokens.RANGE -> "charRange"
        operation == KtTokens.RANGE -> null
        rightType == "kotlin.Char" && operation == KtTokens.MINUS -> "charDiff"
        rightType == "kotlin.Int" && operation == KtTokens.PLUS -> "charPlus"
        rightType == "kotlin.Int" -> "charMinus"
        else -> null
    }
}

/**
 * A Char's `++`/`--`, as [KtoxLoweringPass.CHAR_ARITHMETIC] names it ("inc"/"dec"), or null when this is not one.
 * `c++` on a Char is `c + 1` stored back — the same byte arithmetic, which neither one-character-string target can
 * run as its own `++`.
 */
fun org.jetbrains.kotlin.psi.KtUnaryExpression.resolveCharStep(): String? {
    val operation = operationToken
    if (operation != KtTokens.PLUSPLUS && operation != KtTokens.MINUSMINUS) return null
    val type = baseExpression?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?') ?: return null
    if (type != "kotlin.Char") return null
    return if (operation == KtTokens.PLUSPLUS) "inc" else "dec"
}

/**
 * The emitted class whose structural comparer decides ELEMENT equality for this LIST- or SET-typed
 * expression, or null when identity already agrees with Kotlin.
 *
 * `listOf(P(1)).contains(P(1))` is true in Kotlin and false in JS: `includes`, `indexOf` and a `Set`
 * all compare with SameValueZero, which is identity for anything that is not a primitive. The
 * class's comparer was emitted beside it all along and no collection lowering ever named it.
 *
 * Deliberately narrow, because the wrong answer here would be the same silent one in the other
 * direction. Only a receiver whose static type is a known List/Set container and only an element
 * type that resolves to a SOURCE class DECLARING structural equality — a data class or an explicit
 * `equals`. A classpath type gets identity, which is what Kotlin gives it absent an `equals` this
 * program can see, and what a plain-object wire payload needs.
 *
 * Asked of a CONSTRUCTION call (`setOf(...)`, `xs.toSet()`), the call's own result type answers —
 * the one place a builder names the type it dedupes.
 */
fun KtExpression.resolveElementComparerClass(resolution: KtoxResolution?): String? {
    val receiverType = KtoxAnalysis.typeFqnOf(this)?.trimEnd('?') ?: return null
    if (receiverType !in LIST_SHAPED_RECEIVERS && receiverType !in SET_SHAPED_RECEIVERS) return null
    return resolution.structuralElementClass(KtoxAnalysis.typeArgumentFqns(this).firstOrNull()) ?: valuesOwnEquality(this)
}

/**
 * The emitted class whose structural comparer decides KEY equality for this MAP-typed expression,
 * or null when identity already agrees with Kotlin — [resolveElementComparerClass] one container
 * over, reading type argument 0 as the KEY type.
 *
 * A JS Map keys on SameValueZero, so `mapOf(P(1) to "x")[P(1)]` read `undefined` — the quietest
 * failure in the cluster, because an absent entry is exactly what every Kotlin-shaped consumer
 * expects `undefined` to mean.
 */
fun KtExpression.resolveKeyComparerClass(resolution: KtoxResolution?): String? {
    val receiverType = KtoxAnalysis.typeFqnOf(this)?.trimEnd('?') ?: return null
    if (receiverType !in MAP_SHAPED_RECEIVERS) return null
    return resolution.structuralElementClass(KtoxAnalysis.typeArgumentFqns(this).firstOrNull()) ?: valuesOwnEquality(this)
}

/**
 * The emitted class whose structural comparer decides the SELECTOR KEY of this call (`distinctBy`),
 * or null when identity agrees. The key type is nameable only from the selector's own RESULT — the
 * call types as `List<T>` and the receiver as the element type, so neither can answer it.
 */
fun KtCallExpression.resolveSelectorComparerClass(resolution: KtoxResolution?): String? {
    val body = lambdaArguments.firstOrNull()?.getLambdaExpression()?.bodyExpression ?: return null
    val last = body.statements.lastOrNull() ?: return null
    return resolution.structuralElementClass(KtoxAnalysis.typeFqnOf(last)) ?: OWN_EQUALITY_COMPARER.takeIf { KtoxAnalysis.equalityIsTheValuesOwn(last) }
}

/**
 * The RUNTIME deep-equality helper ("deepEquals" / "deepEqualsUnordered") that decides ELEMENT
 * equality for this LIST- or SET-typed expression when the element type is ITSELF a collection,
 * or null otherwise.
 *
 * `listOf(listOf(1)).contains(listOf(1))` is true in Kotlin — a collection's equality is its
 * CONTENTS — and no class comparer can be named for it: [resolveElementComparerClass] deliberately
 * answers only source classes. The emitters hand the runtime's own deep comparer instead. A SET
 * element compares unordered, because both dynamic targets represent it insertion-ordered.
 */
fun KtExpression.resolveElementDeepEqualityHelper(): String? {
    val receiverType = KtoxAnalysis.typeFqnOf(this)?.trimEnd('?') ?: return null
    if (receiverType !in LIST_SHAPED_RECEIVERS && receiverType !in SET_SHAPED_RECEIVERS) return null
    val elementFqn = KtoxAnalysis.typeArgumentFqns(this).firstOrNull()?.trimEnd('?') ?: return null
    return when (elementFqn) {
        in SET_SHAPED_RECEIVERS -> "deepEqualsUnordered"
        in LIST_SHAPED_RECEIVERS, in MAP_SHAPED_RECEIVERS -> "deepEquals"
        else -> null
    }
}

/**
 * The comparer of elements (or keys) of a type that does not say what its values are equal to - an interface, a class
 * open to subclasses, `Any`, a type parameter ([KtoxAnalysis.elementEqualityIsTheValuesOwn]): each value's own equals,
 * which every target's runtime defines under this name. A data class held in a `List<Event>` is found by its properties.
 */
const val OWN_EQUALITY_COMPARER: String = "ktox_OwnEquality"

private fun valuesOwnEquality(collection: KtExpression): String? =
    OWN_EQUALITY_COMPARER.takeIf { KtoxAnalysis.elementEqualityIsTheValuesOwn(collection) }

/** The shared predicate of the three comparer gates: a SOURCE class declaring structural equality. */
private fun KtoxResolution?.structuralElementClass(elementFqn: String?): String? {
    val fqn = elementFqn?.trimEnd('?') ?: return null
    // A Pair or a Triple element is the runtime's own type, which declares its structural equality.
    this?.tupleRuntimeClassName(fqn)?.let { return it }
    val element = this?.resolveSymbol(fqn.substringAfterLast('.')) as? KtClass ?: return null
    if (!declaresStructuralEquality(element)) return null
    return element.nativeName() ?: element.name
}

/** The receivers whose JS form is an ARRAY, i.e. the ones whose members scan element by element. */
private val LIST_SHAPED_RECEIVERS =
    setOf(
        "kotlin.collections.List",
        "kotlin.collections.MutableList",
        "kotlin.collections.Collection",
        "kotlin.collections.MutableCollection",
        "kotlin.collections.Iterable",
        "kotlin.collections.ArrayList",
        "kotlin.collections.ArrayDeque",
    )

/** The receivers whose JS form is a `Set` — `HashSet` under its `java.util` typealias expansion. */
private val SET_SHAPED_RECEIVERS =
    setOf(
        "kotlin.collections.Set",
        "kotlin.collections.MutableSet",
        "kotlin.collections.HashSet",
        "kotlin.collections.LinkedHashSet",
        "java.util.HashSet",
        "java.util.LinkedHashSet",
    )

/** The receivers whose JS form is a `Map`, keyed on type argument 0. */
private val MAP_SHAPED_RECEIVERS =
    setOf(
        "kotlin.collections.Map",
        "kotlin.collections.MutableMap",
        "kotlin.collections.HashMap",
        "kotlin.collections.LinkedHashMap",
        "java.util.HashMap",
        "java.util.LinkedHashMap",
    )

/**
 * Whether this property is ABSTRACT — declared in an interface, or `abstract` in a class, with no
 * backing of its own.
 *
 * Asked wherever a property's READ has to become a call, because such a property has no ONE reading:
 * each implementor decides whether to store a field or compute a getter, and a call site typed as
 * the supertype cannot see which. An accessor call reads both, so the read is a call and every
 * implementor carries an accessor — the field-backed ones included.
 *
 * Read as a field, as it was, every getter-backed implementor answered nil at every supertype-typed
 * use site. Silently: an absent field is indistinguishable from a null value.
 */
fun KtProperty.isAbstractMember(): Boolean {
    val owner = getStrictParentOfType<KtClassOrObject>() as? KtClass ?: return false
    if (initializer != null ||
        delegate != null ||
        getter?.bodyExpression != null ||
        setter?.bodyExpression != null
    ) {
        return false
    }
    if (!owner.isInterface() && !hasModifier(KtTokens.ABSTRACT_KEYWORD)) return false
    // Only when something in the program actually EXTENDS the owner. An interface nobody implements
    // is a typed SHAPE over foreign data (`GameUI.CustomUIConfig() as PocketUIConfigShape`) — the
    // values are engine objects with plain fields, and no accessor for them exists to be called.
    // Unknown (no index pinned) reads as a plain field, which is what it was before this rule.
    return KtoxSymbolIndex.current()?.hasSourceImplementor(owner.name) == true
}

/**
 * Every ABSTRACT property in this class's supertype closure that the class itself backs with a plain
 * FIELD, paired with the field it is stored under.
 *
 * The list of accessors a language module has to emit alongside those fields — the writing half of
 * [isAbstractMember], whose KDoc has the why. Computed here, once, because "which supertype declares
 * what, and how does this class provide it" is a resolution question; how a `get<Name>` is spelled is
 * the module's.
 *
 * [resolveClass] resolves a supertype's SIMPLE name to its source declaration (a module's own symbol
 * lookup); an unresolvable supertype is external and contributes nothing.
 */
fun KtClassOrObject.fieldBackedAbstractProperties(
    resolveClass: (String) -> KtClassOrObject?,
): List<AbstractPropertyBacking> {
    val abstract = mutableMapOf<String, Boolean>()
    val seen = mutableSetOf<String>()
    fun walk(node: KtClassOrObject) {
        node.body
            ?.declarations
            ?.filterIsInstance<KtProperty>()
            // A property whose READ is a call: ABSTRACT, or given a getter BODY by the supertype
            // (an interface/base-class default). Both lower a supertype-typed read to `get<Name>`,
            // so an implementor that answers with a plain FIELD owes the accessor either way. Only
            // the abstract half was here, so `class C : I { override val label = "c" }` against
            // `interface I { val label: String get() = "d" }` carried no getLabel at all and an
            // I-typed read was a nil call in lua and a TypeError in JS. A getter-bodied property
            // declared by the class ITSELF cannot reach this: ownFields below excludes every
            // property that has a getter body.
            ?.filter { it.isAbstractMember() || it.getter?.bodyExpression != null }
            ?.forEach { abstract[it.name ?: return@forEach] = it.isVar }
        for (entry in node.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim() ?: continue
            if (!seen.add(superName)) continue
            resolveClass(superName)?.let { walk(it) }
        }
    }
    walk(this)
    if (abstract.isEmpty()) return emptyList()
    val ownFields =
        buildList<KtNamedDeclaration> {
            primaryConstructor?.valueParameters?.filter { it.hasValOrVar() }?.let { addAll(it) }
            body
                ?.declarations
                ?.filterIsInstance<KtProperty>()
                ?.filter { it.getter?.bodyExpression == null && !it.isLazyDelegate() && !it.isAbstractMember() }
                ?.let { addAll(it) }
        }
    return ownFields.mapNotNull { declaration ->
        val sourceName = declaration.name ?: return@mapNotNull null
        val isMutable = abstract[sourceName] ?: return@mapNotNull null
        // A setter the class WROTE is the setter: the accessor written for the field took its name after it, and a
        // write through the supertype stored the value the class's own setter would have changed.
        val ownSetter = (declaration as? KtProperty)?.setter?.bodyExpression != null
        AbstractPropertyBacking(
            sourceName = sourceName,
            fieldName = resolveNativeName(declaration, sourceName) ?: sourceName,
            isMutable = isMutable && !ownSetter,
        )
    }
}

/** An abstract property, and the field the implementing class stores it in. */
data class AbstractPropertyBacking(
    val sourceName: String,
    val fieldName: String,
    val isMutable: Boolean,
)

/**
 * A default-bodied interface member an implementor must MATERIALIZE, and the interface whose scope
 * its body belongs to.
 *
 * [function] is null for a property's default GETTER — there are no parameters to render, only the
 * accessor name. [body] is the block or expression to transpile, never absent (a member without one
 * is not a default).
 */
data class InterfaceDefaultMember(
    val declaringInterface: KtClass,
    val emittedName: String,
    val function: KtNamedFunction?,
    val body: KtExpression,
    /** The declaration this came from — the extern free face keys its unique name off it. */
    val declaration: KtNamedDeclaration? = null,
    /**
     * Distinguishes OVERLOADS in the extern free face, empty when the name is unique on the
     * interface. Lua has no overloading, so two overloads sharing one free-function name would
     * silently leave whichever loaded last answering BOTH call sites.
     */
    val overloadSuffix: String = "",
    /**
     * The further names the implementor's member answers to ([MemberEmission.aliases]) — a
     * default whose roots emit under different names is materialized under every one of them.
     */
    val aliases: List<String> = emptyList(),
) {
    /** The free function this member emits as on [iface] — see [externInterfaceDefaultFreeName]. */
    fun freeNameOn(iface: KtClass): String =
        externInterfaceDefaultFreeName(iface, emittedName + overloadSuffix)
}

/**
 * Whether this member function is one of `Any`'s — `equals`, `hashCode`, `toString` in `Any`'s own
 * signatures, declared or overridden — as the frontend's overridden chain says
 * ([KtoxAnalysis.overridesAnyMember]): the lowering's pre-pass stamp, else the analysis asked
 * directly for a declaration in a file this run resolves against but never lowers. An interface
 * cannot legally implement one, and no `by` clause forwards one, so none is ever materialized. A
 * same-named OVERLOAD (`toString(prefix: String)`) is an ordinary member, and keying the skip on
 * the name dropped its default from every implementor. False without analysis.
 */
fun KtNamedFunction.overridesAnyMember(): Boolean {
    getUserData(KtoxLoweringPass.OVERRIDES_ANY_MEMBER)?.let { return it }
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) return false
    return KtoxAnalysis.overridesAnyMember(this).also { putUserData(KtoxLoweringPass.OVERRIDES_ANY_MEMBER, it) }
}

/**
 * Every default-bodied method AND default-getter property of this declaration's SOURCE interface
 * closure that neither it nor its source superclass chain provides — in the order an emitter should
 * write them.
 *
 * A target that has no runtime interface (lua's single-base class tables, JS's not-emitted-at-all
 * interfaces) gives an implementor nothing to inherit, so every taker of a default has to carry the
 * member itself or the call is nil / `not a function` (pocket2 #87, #155; the property face is #178,
 * where an interface-typed read lowers to `x.getFoo()` because the property has a getter body).
 *
 * The bookkeeping is the semantics:
 *  - functions and properties are SEPARATE namespaces — a property `foo` and a function `foo()` do
 *    not shadow each other;
 *  - a CONSTRUCTOR `override val` counts as provided: it emits a field, and materializing the
 *    interface default over it would answer the default forever;
 *  - a source SUPERCLASS provides for its subclasses, an interface provides for nobody;
 *  - the first interface in the walk wins a duplicated default name;
 *  - an Any member ([overridesAnyMember]) never materializes: Kotlin forbids an interface implementing
 *    one, and a `by`-delegating wrapper deliberately keeps `Any`'s (delegatedMembersOf forwards
 *    none) — materializing an invalid interface `toString` would also diverge from lua's own
 *    fqn-fallback emission.
 *
 * [resolveClass] resolves a supertype's SIMPLE name to its source declaration (a module's own symbol
 * lookup); an unresolvable supertype is external and contributes nothing.
 */
fun KtClassOrObject.unprovidedInterfaceDefaults(
    resolveClass: (String) -> KtClassOrObject?,
): List<InterfaceDefaultMember> {
    // Functions are keyed by their EMITTED names: an implementor that overrides `f(Int)` still owes
    // the interface's `f(String)` default, and the two are `f_Int` and `f_String` on its table. An
    // override provides every alias it answers to — the default whose root is one of them is its.
    val providedFunctions = mutableSetOf<String>()
    val providedProperties = mutableSetOf<String>()
    val interfaces = mutableListOf<KtClass>()
    val seen = mutableSetOf<String>()
    val inherited = inheritedMemberEmissions()

    fun collect(
        node: KtClassOrObject,
        provides: Boolean,
    ) {
        if (provides) {
            node.body
                ?.declarations
                ?.filterIsInstance<KtNamedFunction>()
                ?.forEach { fn ->
                    val emission = fn.memberEmission()
                    if (emission == null) {
                        fn.name?.let(providedFunctions::add)
                    } else {
                        providedFunctions += emission.name
                        providedFunctions += emission.aliases
                    }
                }
            node.body?.declarations?.filterIsInstance<KtProperty>()?.mapNotNullTo(providedProperties) { it.name }
            node.primaryConstructor
                ?.valueParameters
                ?.filter { it.hasValOrVar() }
                ?.mapNotNullTo(providedProperties) { it.name }
        }
        for (entry in node.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim() ?: continue
            if (!seen.add(superName)) continue
            val superCls = resolveClass(superName) as? KtClass ?: continue
            if (superCls.isInterface()) {
                interfaces.add(superCls)
                collect(superCls, provides = false)
            } else {
                collect(superCls, provides = true)
            }
        }
    }
    if (this is KtClass && isInterface()) {
        // An INTERFACE itself is asked for the object a `fun interface` conversion makes (SamConversion): the object
        // implements the interface and provides only the abstract method, so the interface's own defaults are owed too.
        seen.add(name ?: "")
        interfaces.add(this)
        collect(this, provides = false)
    } else {
        collect(this, provides = true)
    }

    val members = mutableListOf<InterfaceDefaultMember>()
    val owedFunctions = mutableSetOf<String>()
    for (iface in interfaces) {
        val declarations = iface.body?.declarations ?: continue
        for (fn in declarations.filterIsInstance<KtNamedFunction>()) {
            val body = fn.bodyExpression ?: continue
            val sourceName = fn.name ?: continue
            if (fn.overridesAnyMember()) continue
            // An `externalSource()`/`external` member is the RUNTIME's, not a default: the handle
            // already carries it. Materializing one emitted a stub whose body CALLS the
            // `externalSource` marker — a nil global — installed over the engine's own member on
            // every implementor (the KTOX-ISSUES #42 stub-clobber shape, on the materializer).
            if (fn.isExternalBinding()) continue
            // The name and aliases the IMPLEMENTOR's own member carries for this default — its
            // roots in every supertype, not just the declaring interface's view of itself. A
            // default the implementor (or a source superclass) DECLARES is no inherited member of
            // its scope; it is keyed by the interface declaration's own emission, the name the
            // override took, so a provided `f_Int` is not materialized again under `f`.
            val emission = inherited[fn] ?: fn.memberEmission()
            val emitted = emission?.name ?: sourceName
            if (emitted in providedFunctions) continue
            // Owed once per name AND parameters: a target that names overloads alike (C++) owes each of them.
            if (!owedFunctions.add(emitted + "(" + fn.valueParameters.joinToString(",") { it.typeReference?.text.orEmpty() } + ")")) continue
            members +=
                InterfaceDefaultMember(
                    declaringInterface = iface,
                    emittedName = emission?.name ?: resolveNativeName(fn, sourceName) ?: sourceName,
                    function = fn,
                    body = body,
                    aliases = emission?.aliases.orEmpty(),
                )
        }
        for (prop in declarations.filterIsInstance<KtProperty>()) {
            val body = prop.getter?.bodyExpression ?: continue
            val sourceName = prop.name ?: continue
            // Same rule as the method face above: an engine binding is never materialized.
            if (prop.isExternalBinding()) continue
            if (!providedProperties.add(sourceName)) continue
            members +=
                InterfaceDefaultMember(
                    declaringInterface = iface,
                    emittedName =
                        prop.declaredNativeName("get") ?: prop.declaredNativeName()
                            ?: "get${sourceName.replaceFirstChar { it.uppercaseChar() }}",
                    function = null,
                    body = body,
                    declaration = prop,
                )
        }
    }
    return members
}

/**
 * An EXTERN interface — `@NativeName` with the definition suppressed, so no table of its own is
 * ever emitted. It is a compile-time VIEW over a handle the engine owns, and the handle's class is
 * whatever the engine made it: nothing guarantees it implements this interface at all.
 */
fun KtClassOrObject.isExternInterface(): Boolean =
    this is KtClass && isInterface() && isDefinitionSuppressed()

/**
 * Whether this member is a DEFAULT the interface itself has to answer — a real body of its own,
 * not a binding to something the target runtime already provides.
 *
 * `externalSource()`/`external` bodies and any `@NativeName` are bindings: they name a member the
 * handle carries, and the ordinary member lowering is right for them. Everything else is Kotlin
 * code that exists nowhere in the target unless an emitter puts it there.
 */
fun KtDeclaration.isOwnInterfaceDefault(): Boolean =
    annotationEntries.none { it.shortName?.asString() == "NativeName" } &&
        when (this) {
            is KtNamedFunction -> !isExternalBinding() && bodyExpression != null
            is KtProperty ->
                !isExternalBinding() && receiverTypeReference == null &&
                    !hasDelegate() && getter?.bodyExpression != null
            else -> false
        }

/**
 * Every default-bodied member REACHABLE through this extern interface — its own, then those it
 * inherits from source super-interfaces, most-derived declaration winning a repeated name.
 *
 * [unprovidedInterfaceDefaults] answers the IMPLEMENTOR's question ("what do I have to carry?") and
 * so deliberately skips the declaring type's own members. An extern interface's question is the
 * other one: a receiver typed as the interface may be ANY engine handle, so every default it
 * exposes needs a home that does not depend on the handle's class — see
 * [externInterfaceDefaultFreeName].
 *
 * [resolveClass] resolves a supertype's SIMPLE name to its source declaration; an unresolvable
 * supertype is external and contributes nothing.
 */

/**
 * The SIMPLE names of this declaration's supertypes, generics and constructor calls stripped —
 * how every supertype walk in ktox spells a supertype, since a source tree carries no resolved
 * types.
 */
fun KtClassOrObject.supertypeSimpleNames(): List<String> =
    superTypeListEntries.mapNotNull { entry ->
        entry.typeReference
            ?.text
            ?.substringBefore('<')
            ?.substringBefore('(')
            ?.trim()
            ?.substringAfterLast('.')
            ?.takeIf { it.isNotEmpty() }
    }

/**
 * Whether this member is BOUND to something the target runtime provides — `external`, or an
 * `externalSource()` body — for the two declaration kinds that can carry one.
 */
fun KtNamedDeclaration.isExternalMemberBinding(): Boolean =
    when (this) {
        is KtNamedFunction -> isExternalBinding()
        is KtProperty -> isExternalBinding()
        else -> false
    }
fun KtClass.externInterfaceDefaultMembers(
    resolveClass: (String) -> KtClassOrObject?,
): List<InterfaceDefaultMember> {
    val members = mutableListOf<InterfaceDefaultMember>()
    val takenFunctions = mutableSetOf<String>()
    val takenProperties = mutableSetOf<String>()
    val seen = mutableSetOf<String>()

    fun collect(iface: KtClass) {
        val declarations = iface.body?.declarations.orEmpty()
        for (fn in declarations.filterIsInstance<KtNamedFunction>()) {
            val name = fn.name ?: continue
            if (fn.overridesAnyMember()) continue
            if (!fn.isOwnInterfaceDefault()) continue
            // Keyed on the SIGNATURE, not the name: overloads are separate members, and an override
            // further down still shadows the declaration it overrides because it repeats its
            // signature exactly.
            if (!takenFunctions.add(name + fn.parameterTypeSuffix())) continue
            members += InterfaceDefaultMember(iface, name, fn, fn.bodyExpression ?: continue, fn)
        }
        for (prop in declarations.filterIsInstance<KtProperty>()) {
            val name = prop.name ?: continue
            if (!prop.isOwnInterfaceDefault()) continue
            if (!takenProperties.add(name)) continue
            val body = prop.getter?.bodyExpression ?: continue
            members +=
                InterfaceDefaultMember(
                    iface,
                    externInterfaceDefaultAccessorName(name),
                    null,
                    body,
                    prop,
                )
        }
        for (entry in iface.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim() ?: continue
            if (!seen.add(superName)) continue
            (resolveClass(superName) as? KtClass)?.takeIf { it.isInterface() }?.let(::collect)
        }
    }
    collect(this)
    // Lua has no overloading, so two members that would emit ONE free-function name need the
    // signature written into it — otherwise whichever loaded last answers both call sites, and the
    // caller cannot tell. Only ambiguous names are suffixed; a unique name keeps its plain form.
    val byEmittedName = members.groupBy { it.emittedName }
    return members.map { member ->
        if (byEmittedName.getValue(member.emittedName).size < 2) {
            member
        } else {
            member.copy(overloadSuffix = member.function?.parameterTypeSuffix().orEmpty())
        }
    }
}

/**
 * A member's parameter types as a name-safe suffix (`(index: Int)` → `_Int`), for the free-function
 * face where overloads must not collapse onto one name. Empty for a member with no parameters.
 *
 * [withFunctionResults] also writes what each function-typed parameter answers (`_Fn1Iterable`): two overloads
 * that differ only there (`flatMapTo(destination, (T) -> Iterable<R>)` and `(T) -> Sequence<R>`) shape alike
 * otherwise, and are asked for it only then, so every other name stays as it was.
 */
fun KtNamedFunction.parameterTypeSuffix(withFunctionResults: Boolean = false): String =
    valueParameters.joinToString("") { param ->
        var element = param.typeReference?.typeElement
        if (element is org.jetbrains.kotlin.psi.KtNullableType) element = element.innerType
        // A vararg of T is not a T: `chooses(vararg Choice)` and `chooses(Choice)` are two
        // overloads, and both read `Choice` from the type.
        val kind = if (param.isVarArg) "Vararg" else ""
        val simple =
            kind +
            when (element) {
                // A function type is not the name of its return type: `says(String)` and
                // `says(() -> String)` are different overloads, and both read `String` from the
                // text — one emitted name for two bodies, refused as colliding.
                is org.jetbrains.kotlin.psi.KtFunctionType ->
                    "Fn" + element.parameters.size + (if (element.receiverTypeReference != null) "R" else "") +
                        if (withFunctionResults) {
                            element.returnTypeReference
                                ?.text
                                ?.substringBefore('<')
                                ?.substringAfterLast('.')
                                ?.filter { it.isLetterOrDigit() || it == '_' }
                                .orEmpty()
                        } else {
                            ""
                        }
                else ->
                    param.typeReference
                        ?.text
                        ?.substringBefore('<')
                        ?.substringAfterLast('.')
                        ?.trim()
                        ?.trimEnd('?')
                        ?.filter { it.isLetterOrDigit() || it == '_' }
                        .orEmpty()
            }
        if (simple.isEmpty()) "_" else "_$simple"
    }

/**
 * The receiver's type ARGUMENTS as a name-safe suffix - `Sequence<Int>` -> `_OfInt`, `Sequence<Iterable<T>>` ->
 * `_OfIterable` - for extension overloads apart only in what their receiver holds (`Sequence<Int>.sum()` beside
 * `Sequence<Double>.sum()`), which read alike by their parameters and the results of their function parameters. Empty
 * for a receiver with no type arguments.
 */
fun KtNamedFunction.receiverArgumentsSuffix(): String {
    var element = receiverTypeReference?.typeElement
    if (element is org.jetbrains.kotlin.psi.KtNullableType) element = element.innerType
    val user = element as? org.jetbrains.kotlin.psi.KtUserType ?: return ""
    return user.typeArguments.joinToString("") { argument ->
        val name =
            argument.typeReference
                ?.text
                ?.substringBefore('<')
                ?.substringAfterLast('.')
                ?.trimEnd('?')
                ?.filter { it.isLetterOrDigit() || it == '_' }
                .orEmpty()
        "_Of$name"
    }
}

/**
 * The frontend's emission of this MEMBER function — the [KtoxLoweringPass.DECLARED_MEMBER_EMISSION]
 * stamp the lowering wrote before touching the tree, else the analysis asked directly (a
 * declaration in a file this run resolves against but never lowers). Null for a non-member, a
 * declaration the lowering synthesized, or no analysis — the readers then fall back to the
 * annotation chain and emit the plain name, and two plain names in one scope are refused loudly.
 */
fun KtNamedFunction.memberEmission(): MemberEmission? {
    getUserData(KtoxLoweringPass.DECLARED_MEMBER_EMISSION)?.let { return it }
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) return null
    return KtoxAnalysis.memberEmission(this)?.also { putUserData(KtoxLoweringPass.DECLARED_MEMBER_EMISSION, it) }
}

/**
 * The suffix a MEMBER function's emitted name carries to keep its OVERLOADS apart — `_Int`,
 * `_VarargChoice` — or empty when nothing else in its slot space emits its base name. The
 * frontend's answer ([KtoxAnalysis.memberEmissionOf]), read off the declaration's stamp.
 */
fun KtNamedFunction.memberOverloadSuffix(): String = memberEmission()?.suffix.orEmpty()

/**
 * The other names this member ANSWERS to beside its emitted one — an override whose roots emit
 * under different names carries one alias per further root. Empty for everything else.
 */
fun KtNamedFunction.memberAliases(): List<String> = memberEmission()?.aliases.orEmpty()

/**
 * The name a function is emitted and called under. A MEMBER's is the frontend's
 * ([memberEmission]: the root's `@NativeName` or Kotlin name, plus its overload suffix); anything
 * else is its `@NativeName`, else the native name an override inherits from a classpath supertype,
 * else its Kotlin name. ONE rule for the declaration emitter and every call site the frontend binds
 * to a member, so the two cannot name different functions. An extension's receiver prefix is the
 * emitter's to add.
 */
fun KtNamedFunction.emittedFunctionName(resolveSource: (String) -> KtClassOrObject?): String =
    memberEmission()?.name
        ?: getUserData(KtoxLoweringPass.DECLARED_TOP_LEVEL_EMISSION)
        ?: declaredNativeName()
        ?: resolveInheritedNativeName(resolveSource)
        ?: name
        ?: "unknown"

/** The accessor name a default-getter property materializes under: `moveId` → `getMoveId`. */
fun externInterfaceDefaultAccessorName(propertyName: String): String =
    "get${propertyName.replaceFirstChar { it.uppercaseChar() }}"

/**
 * The FREE function a default-bodied member of an extern interface is emitted and called under.
 *
 * A member on a runtime table is reached through the receiver (`handle:getMoveId()`), and that is
 * exactly what an extern interface cannot promise: the interface emits nothing, so the member only
 * exists on handles whose class ktox itself emitted. Reading it off an engine handle answered
 * NIL — no error, no clue, a move that quietly stopped existing (pocket2's Transform). The free
 * face takes the receiver as an argument instead, so the default is reachable through the interface
 * NAME, which always exists — the same answer #86 gave extension properties on native receivers.
 *
 * Keyed on the interface a call site NAMES rather than the one that declared the member, so an
 * extern interface is self-contained: everything it exposes is emitted beside it.
 */
fun externInterfaceDefaultFreeName(
    iface: KtClass,
    emittedMemberName: String,
): String = "${iface.name}_$emittedMemberName"

/**
 * Whether this function is the override of `Any.equals(other: Any?)`, the equality Kotlin's `==` calls - not an
 * overload such as `fun equals(other: Word)`, which only an explicit call reaches. `override` with one parameter can
 * only be that signature: any other overrides nothing.
 */
fun KtNamedFunction.isEqualsOverride(): Boolean =
    name == KotlinInfix.EQUALS && hasModifier(KtTokens.OVERRIDE_KEYWORD) && valueParameters.size == 1

/**
 * Whether this declaration inherits ANYTHING an emitter has to construct or materialize: a
 * super-constructor call, a source interface (whose name an `is` check consults), an unprovided
 * interface default, or a field-backed abstract property's accessor.
 *
 * The object-expression gate: an inheriting `object : X { … }` must emit a CONSTRUCTED instance,
 * while one with nothing to inherit stays a plain table/literal — the engine options-bag idiom
 * (`ExecuteOrderFromTable(object : ExecuteOrderOptions { … })`) hands such literals to native
 * calls, which must see the declared keys and nothing else. A composite predicate, IN CORE, so the
 * backends cannot gate on different halves of it and drift.
 */
fun KtClassOrObject.inheritsAnything(
    resolveClass: (String) -> KtClassOrObject?,
    resolveAllSymbols: (String) -> List<KtNamedDeclaration>,
): Boolean =
    superTypeListEntries.filterIsInstance<KtSuperTypeCallEntry>().isNotEmpty() ||
        implementedSourceInterfaceNames(resolveAllSymbols).isNotEmpty() ||
        unprovidedInterfaceDefaults(resolveClass).isNotEmpty() ||
        fieldBackedAbstractProperties(resolveClass).isNotEmpty()

/**
 * The name an object-expression FUNCTION member is emitted under — its own `@NativeName`, else the
 * overridden supertype declaration's (an engine hook override must keep the engine's name), else
 * the Kotlin name. The same resolution [KtFunctionTranspiler.transpile] applies to every declared
 * function; the object-literal path bypasses that dispatch, so it asks here instead.
 */
fun KtNamedFunction.objectExpressionMemberName(resolveClass: (String) -> KtClassOrObject?): String? =
    memberEmission()?.name ?: declaredNativeName() ?: resolveInheritedNativeName(resolveClass) ?: name

/**
 * The frontend's emission of every member this declaration INHERITS without declaring, keyed by
 * the source declaration each resolves to — the [KtoxLoweringPass.INHERITED_MEMBER_EMISSIONS]
 * stamp, else the analysis asked directly (a declaration this run never lowers). Empty for a
 * synthesized declaration or no analysis; the interface-default materialization then keys on the
 * Kotlin names.
 */
fun KtClassOrObject.inheritedMemberEmissions(): Map<KtNamedFunction, MemberEmission> {
    getUserData(KtoxLoweringPass.INHERITED_MEMBER_EMISSIONS)?.let { return it }
    if (containingKtFile.getUserData(KtoxLoweringPass.LOWERED) == true) return emptyMap()
    return KtoxAnalysis.inheritedMemberEmissions(this).also { putUserData(KtoxLoweringPass.INHERITED_MEMBER_EMISSIONS, it) }
}

/**
 * Rejects, LOUDLY, every object-expression member shape neither dynamic target can lower — the
 * shapes that previously emitted code that ran and answered nil/undefined:
 *
 *  - a property with an accessor body or a delegate (a literal's key holds one VALUE; the emitted
 *    key would answer nil on every read while the provided-set suppresses the interface default);
 *  - an `external fun` member (nothing exists to bind it to on a freshly built table — the
 *    KTOX-ISSUES #42 stub-clobber shape);
 *  - two members emitting ONE name (last wins silently at load — the object face of #9);
 *  - a member body (or, on a constructed object, a property initializer) reading a MEMBER of an
 *    enclosing declaration: the anonymous object owns its bodies, so the read would emit a bare
 *    global — and a write a REAL global write in a shared VM;
 *  - a property initializer reading a SIBLING member the frontend did not say it reads: a literal's entries
 *    cannot see each other during construction. One the frontend bound is built in order
 *    ([KtoxLoweringPass.OBJECT_LITERAL_BUILT_IN_ORDER]), its initializers owned by the object.
 *
 * [constructed] is the caller's [inheritsAnything]-or-has-init-blocks answer and decides which
 * scope property initializers run in: a plain table's initializers evaluate in the ENCLOSING scope
 * (where an enclosing member read is legal and correct), a constructed object's are owned by the
 * object.
 */
fun KtObjectLiteralExpression.validateObjectExpressionMembers(
    resolveClass: (String) -> KtClassOrObject?,
    constructed: Boolean,
) {
    val declaration = objectDeclaration
    val members = declaration.body?.declarations.orEmpty()

    for (prop in members.filterIsInstance<KtProperty>()) {
        // A GETTER-ONLY property is its accessor, which every target emits on the object (and every read goes through):
        // only a setter body, a getter reading `field`, or a delegate has no place on a literal.
        val getterOnly = prop.getter?.bodyExpression != null && prop.setter?.bodyExpression == null && prop.delegate == null &&
            !prop.getter.usesBackingField()
        if (!getterOnly && (prop.getter?.bodyExpression != null || prop.setter?.bodyExpression != null || prop.delegate != null)) {
            throw KtoxUnsupportedException.forObjectExpressionMember(
                prop,
                "property '${prop.name}' has an accessor body or delegate",
                "a literal's key holds one value, so the read would answer nil/undefined silently. " +
                    "Compute the value into a plain initializer, or lift the object to a named class",
            )
        }
    }

    val emitted = mutableMapOf<String, KtNamedDeclaration>()
    for (member in members) {
        val name =
            when (member) {
                is KtNamedFunction -> {
                    if (member.isExternalBinding() && !member.hasExplicitNormalBehavior()) {
                        throw KtoxUnsupportedException.forObjectExpressionMember(
                            member,
                            "'external fun ${member.name}' inside an object expression",
                            "a freshly built table has no native slot to bind, so the member would " +
                                "emit a stub or nothing. Remove it or lift the object to a named " +
                                "declaration",
                        )
                    }
                    if (member.replaceReferencesWithLiteral() != null || member.isDefinitionSuppressed()) null
                    else if (member.bodyExpression == null) null
                    else member.objectExpressionMemberName(resolveClass)
                }

                is KtProperty -> member.nativeName() ?: member.name
                else -> null
            } ?: continue
        emitted.put(name, member as KtNamedDeclaration)?.let { other ->
            throw KtoxUnsupportedException.forCollidingOverloads(member, name, other)
        }
    }

    val objectNames = declaration.sourceClosureMemberNames(resolveClass)
    val enclosingNames =
        generateSequence(parent) { it.parent }
            .filterIsInstance<KtClassOrObject>()
            .flatMap { it.sourceClosureMemberNames(resolveClass) + it.companionMemberNames() }
            .toSet()
    val localNames = declaration.declaredLocalNames()
    val captures = (enclosingNames - objectNames) - localNames

    fun rejectCapture(scope: KtElement) {
        findBareReference(scope, captures)?.let { offending ->
            throw KtoxUnsupportedException.forObjectExpressionCapture(offending, offending.getReferencedName())
        }
    }

    for (member in members) {
        when (member) {
            is KtNamedFunction -> member.bodyExpression?.let(::rejectCapture)

            is KtAnonymousInitializer -> member.body?.let(::rejectCapture)

            is KtProperty -> {
                val initializer = member.initializer ?: continue
                val builtInOrder = getUserData(KtoxLoweringPass.OBJECT_LITERAL_BUILT_IN_ORDER) == true
                if (constructed || builtInOrder) rejectCapture(initializer)
                if (builtInOrder) continue
                val siblings = (objectNames - localNames) - setOfNotNull(member.name)
                findBareReference(initializer, siblings)?.let { offending ->
                    throw KtoxUnsupportedException.forObjectExpressionMember(
                        offending,
                        "property initializer reads sibling member '${offending.getReferencedName()}'",
                        "a literal's entries cannot see each other during construction. Compute the " +
                            "value into a local before the object expression",
                    )
                }
            }
        }
    }
}

/**
 * Every member name reachable through this declaration's SOURCE closure — its own body members and
 * constructor parameters, and those of every resolvable supertype. The names a bare reference
 * inside one of its member bodies legitimately resolves to the declaration itself.
 */
private fun KtClassOrObject.sourceClosureMemberNames(resolveClass: (String) -> KtClassOrObject?): Set<String> {
    val names = mutableSetOf<String>()
    val seen = mutableSetOf<String>()

    fun walk(node: KtClassOrObject) {
        node.body?.declarations?.filterIsInstance<KtNamedDeclaration>()?.mapNotNullTo(names) { it.name }
        node.primaryConstructor?.valueParameters?.mapNotNullTo(names) { it.name }
        for (entry in node.superTypeListEntries) {
            val superName =
                entry.typeReference
                    ?.text
                    ?.substringBefore('<')
                    ?.substringBefore('(')
                    ?.trim() ?: continue
            if (!seen.add(superName)) continue
            resolveClass(superName)?.let { walk(it) }
        }
    }
    walk(this)
    return names
}

/** The names of this declaration's companion-object members — statics a bare reference can mean. */
private fun KtClassOrObject.companionMemberNames(): Set<String> =
    body
        ?.declarations
        ?.filterIsInstance<org.jetbrains.kotlin.psi.KtObjectDeclaration>()
        ?.filter { it.isCompanion() }
        ?.flatMap { companion -> companion.declarations.mapNotNull { (it as? KtNamedDeclaration)?.name } }
        ?.toSet()
        .orEmpty()

/**
 * Every LOCAL name declared anywhere inside this declaration — parameters, local variables,
 * destructuring entries. Coarse (scope-insensitive) on purpose: a name matching any local is
 * assumed shadowed and never reported, so the capture check errs toward missing a capture rather
 * than rejecting valid code.
 */
private fun KtClassOrObject.declaredLocalNames(): Set<String> {
    val names = mutableSetOf<String>()
    accept(
        object : KtTreeVisitorVoid() {
            override fun visitParameter(parameter: KtParameter) {
                parameter.name?.let(names::add)
                super.visitParameter(parameter)
            }

            override fun visitProperty(property: KtProperty) {
                if (property.isLocal) property.name?.let(names::add)
                super.visitProperty(property)
            }

            override fun visitDestructuringDeclaration(destructuringDeclaration: KtDestructuringDeclaration) {
                destructuringDeclaration.entries.forEach { entry -> entry.name?.let(names::add) }
                super.visitDestructuringDeclaration(destructuringDeclaration)
            }
        },
    )
    return names
}

/** Whether this declares a local value: a local `val` or `var`, a destructured one, or a parameter that is no property. */
internal fun KtNamedDeclaration.isLocalValue(): Boolean =
    (this is KtProperty && isLocal) ||
        (this is KtParameter && !hasValOrVar()) ||
        this is org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry

/**
 * The first BARE reference in [scope] whose name is in [flagged] — one with no explicit receiver
 * and outside type position — or null. Bare, because a qualified read (`Config.max`) names its own
 * receiver and resolves fine; only the implicit-receiver form depends on who owns the body.
 */
private fun findBareReference(
    scope: KtElement,
    flagged: Set<String>,
): KtNameReferenceExpression? {
    if (flagged.isEmpty()) return null
    var found: KtNameReferenceExpression? = null
    scope.accept(
        object : KtTreeVisitorVoid() {
            override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
                super.visitSimpleNameExpression(expression)
                if (found != null || expression !is KtNameReferenceExpression) return
                if (expression.getReferencedName() !in flagged) return
                if (PsiTreeUtil.getParentOfType(expression, KtTypeReference::class.java) != null) return
                val parent = expression.parent
                val hasReceiver =
                    (parent is KtQualifiedExpression && parent.selectorExpression == expression) ||
                        (
                            parent is org.jetbrains.kotlin.psi.KtCallableReferenceExpression &&
                                parent.receiverExpression != null &&
                                parent.callableReference == expression
                        ) ||
                        (
                            parent is KtCallExpression &&
                                parent.calleeExpression == expression &&
                                (parent.parent as? KtQualifiedExpression)?.selectorExpression == parent
                        )
                // A local or a parameter of that name is no member, whatever its name: the frontend's binding.
                val local = (KtoxAnalysis.declarationOfReference(expression) as? KtNamedDeclaration)?.isLocalValue() == true
                if (!hasReceiver && !local) found = expression
            }
        },
    )
    return found
}

/**
 * Whether this property is `by lazy { … }` — the one delegate every backend renders, as a cached
 * accessor named `get<Name>`.
 *
 * Asked wherever a property's READ has to become a call: a lazy property has no getter node, so the
 * accessor-body test misses it and the read answers the untouched backing field instead.
 */
fun KtProperty.isDeferredLoadTimeVal(): Boolean {
    if (isVar || isLocal || hasDelegate() || getter != null || setter != null || receiverTypeReference != null) return false
    if (annotationEntries.isNotEmpty()) return false
    for (modifier in listOf(KtTokens.CONST_KEYWORD, KtTokens.LATEINIT_KEYWORD, KtTokens.OVERRIDE_KEYWORD, KtTokens.ABSTRACT_KEYWORD, KtTokens.EXPECT_KEYWORD)) {
        if (hasModifier(modifier)) return false
    }
    // A companion's or a named object's only. A TOP-LEVEL val is its module's face, read AND written by name (pocket2's
    // sim harness rawsets the global `activeRuleset` and expects the program to read it), so it keeps its load-time value.
    val owner = (parent as? org.jetbrains.kotlin.psi.KtClassBody)?.parent as? org.jetbrains.kotlin.psi.KtObjectDeclaration
    if (owner == null || owner.isObjectLiteral()) return false
    // An ENUM's companion emits beside the enum's values, on its own path.
    if (owner.isCompanion() && (owner.parent?.parent as? KtClass)?.isEnum() == true) return false
    val value = initializer ?: return false
    return value.isEffectFreeLoadTimeValue() && value.readsAnotherDeclaration()
}

/**
 * Whether evaluating [this] at load has no effect but its value (see [isDeferredLoadTimeVal]): a literal, a class literal,
 * a constant-style name (`MAX`, `Type.FIGHTING`, `Other.SIZES`), the standard library's collection builders and `to` /
 * Pair / Triple over such values, and arithmetic on them. Anything else - a call of the program's, a constructor, a
 * lambda, a branch - may do something, and is left to run where it is written.
 */
private fun KtExpression.isEffectFreeLoadTimeValue(): Boolean =
    when (this) {
        is org.jetbrains.kotlin.psi.KtConstantExpression -> true
        is org.jetbrains.kotlin.psi.KtStringTemplateExpression ->
            entries.all { entry ->
                entry is org.jetbrains.kotlin.psi.KtLiteralStringTemplateEntry ||
                    entry is org.jetbrains.kotlin.psi.KtEscapeStringTemplateEntry ||
                    entry.expression?.isEffectFreeLoadTimeValue() == true
            }
        is org.jetbrains.kotlin.psi.KtClassLiteralExpression -> true
        // A constant (`MAX`), an enum entry imported by name, or an object (`Registry`): a read, nothing more.
        is KtNameReferenceExpression -> getReferencedName().first().isUpperCase()
        is KtDotQualifiedExpression -> {
            val selector = selectorExpression as? KtNameReferenceExpression
            selector != null && selector.getReferencedName().let { it.isConstantStyleName() || it.first().isUpperCase() } &&
                receiverExpression.let { it is KtNameReferenceExpression && it.getReferencedName().first().isUpperCase() || it.isEffectFreeLoadTimeValue() }
        }
        is org.jetbrains.kotlin.psi.KtParenthesizedExpression -> expression?.isEffectFreeLoadTimeValue() == true
        is org.jetbrains.kotlin.psi.KtPrefixExpression -> baseExpression?.isEffectFreeLoadTimeValue() == true
        is KtBinaryExpression ->
            (operationReference.getReferencedName() == "to" || operationToken in LOAD_TIME_ARITHMETIC) &&
                left?.isEffectFreeLoadTimeValue() == true && right?.isEffectFreeLoadTimeValue() == true
        is KtCallExpression -> {
            val callee = (calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
            callee in LOAD_TIME_BUILDERS && lambdaArguments.isEmpty() &&
                valueArguments.all { it.getArgumentExpression()?.isEffectFreeLoadTimeValue() == true && !it.isSpread }
        }
        else -> false
    }

/**
 * Whether [this] reads another declaration - a class literal, a read through another type (`Type.FIGHTING`), an object
 * (`Registry`) - whose module may not have loaded when this one does.
 */
private fun KtExpression.readsAnotherDeclaration(): Boolean {
    // Values only: a name in a TYPE (`mutableListOf<String>()`) and a call's callee (`Pair(1, 2)`) read nothing.
    val all =
        (listOf(this) + PsiTreeUtil.findChildrenOfType(this, KtExpression::class.java)).filter { e ->
            PsiTreeUtil.getParentOfType(e, org.jetbrains.kotlin.psi.KtTypeReference::class.java, false) == null &&
                (e.parent as? KtCallExpression)?.calleeExpression !== e
        }
    return all.any { e ->
        e is org.jetbrains.kotlin.psi.KtClassLiteralExpression ||
            ((e as? KtDotQualifiedExpression)?.receiverExpression as? KtNameReferenceExpression)?.getReferencedName()?.first()?.isUpperCase() == true ||
            (e is KtNameReferenceExpression && e.parent !is KtDotQualifiedExpression && e.getReferencedName().let { it.first().isUpperCase() && !it.isConstantStyleName() })
    }
}

/** `MAX`, `DRAGON_STAGES`: the spelling constants and enum entries take, which a `var` does not. */
private fun String.isConstantStyleName(): Boolean = isNotEmpty() && first().isUpperCase() && none { it.isLowerCase() }

private val LOAD_TIME_ARITHMETIC =
    setOf(KtTokens.PLUS, KtTokens.MINUS, KtTokens.MUL, KtTokens.DIV, KtTokens.PERC)

private val LOAD_TIME_BUILDERS =
    setOf(
        "listOf", "setOf", "mapOf", "mutableListOf", "mutableSetOf", "mutableMapOf", "arrayOf", "arrayListOf",
        "hashSetOf", "hashMapOf", "linkedSetOf", "linkedMapOf", "listOfNotNull", "setOfNotNull", "emptyList", "emptySet",
        "emptyMap", "intArrayOf", "longArrayOf", "doubleArrayOf", "floatArrayOf", "booleanArrayOf", "charArrayOf",
        "Pair", "Triple",
    )

/**
 * Whether this is a `val` KtoxLoweringPass initializes LAZILY - a companion's or a named object's `val` whose
 * initializer reads ANOTHER declaration and has no effect but its value (a top-level one is its module's face, which
 * hand-written code reads and writes by name, and keeps its load-time value). Evaluated at load, such an initializer read
 * whatever that declaration's module had defined so far: under a tolerated require cycle, a class not loaded yet was nil
 * (pocket2: `listOf(Focus::class, Cheer::class)` in a companion came out with a nil in it). Kotlin initializes an object
 * or a companion when it is first used, and a class reference is never null there; waiting for the first read of a value
 * with no effects is invisible. The test is the SOURCE's, so a read in another file (resolved against the un-lowered
 * declaration) and the declaration agree.
 */
fun KtProperty.isLazyDelegate(): Boolean =
    (delegate?.expression as? KtCallExpression)?.calleeExpression?.text == "lazy"

/** The `by lazy { … }` body, or null when this property is not lazy (or was written without one). */
fun KtProperty.lazyDelegateBody(): KtExpression? {
    val call = delegate?.expression as? KtCallExpression ?: return null
    if (call.calleeExpression?.text != "lazy") return null
    val lambda =
        call.lambdaArguments.firstOrNull()?.getLambdaExpression()
            ?: call.valueArguments.firstOrNull()?.getArgumentExpression() as? KtLambdaExpression
    return lambda?.bodyExpression
}

/**
 * The complete FREE-face name a top-level extension function emits under — the
 * [KtoxLoweringPass.DECLARED_EXTENSION_FREE_NAME] stamp, or null on an un-lowered tree.
 *
 * Includes the parameter types when the program declares overloads of the name, which is how a
 * dynamic target carries Kotlin's overloading for extensions: the free face already writes the
 * receiver into the name, so the parameter types go in beside it.
 */
fun org.jetbrains.kotlin.psi.KtNamedFunction.declaredExtensionFreeName(): String? =
    getUserData(KtoxLoweringPass.DECLARED_EXTENSION_FREE_NAME)

/**
 * The SIMPLE name of an extension's receiver type, generics and nullability stripped, with a TYPE
 * PARAMETER resolved through its extends-bound (`val <T : PocketUnit> T.valid` → `PocketUnit`).
 * Null when this declaration is not an extension.
 *
 * The key an extension's OVERLOAD SET is grouped by. Deliberately the receiver's own spelling
 * rather than the emitted prefix: the prefix is a language's business, and the question — does the
 * author's own name have several meanings on this receiver — is not.
 */
/**
 * The BOUND-resolved receiver type name of the EXTENSION declaration enclosing [element], or null
 * when it is not inside one. A nested named function or a class boundary changes `this`, so the
 * walk stops there.
 *
 * Shared so every consumer answers `this` the same way: a type-parameter receiver resolves to its
 * bound (`<T : PocketUnit> T.valid` is a PocketUnit), and typing it as the letter made every
 * receiver-selected decision inside the body unanswerable.
 */
fun enclosingExtensionReceiverDeclaration(
    element: org.jetbrains.kotlin.com.intellij.psi.PsiElement,
): KtCallableDeclaration? {
    var cur: org.jetbrains.kotlin.com.intellij.psi.PsiElement? = element
    while (cur != null && cur !is org.jetbrains.kotlin.psi.KtFile) {
        if (cur is org.jetbrains.kotlin.psi.KtNamedFunction) {
            if (cur.receiverTypeReference != null) return cur
            if (cur.name != null) return null
        }
        if (cur is org.jetbrains.kotlin.psi.KtPropertyAccessor) {
            val prop = cur.property
            if (prop.receiverTypeReference != null) return prop
        }
        if (cur is org.jetbrains.kotlin.psi.KtClassOrObject) return null
        cur = cur.parent
    }
    return null
}

/**
 * The FREE-face SETTER name of an extension property whose getter emits as `<prefix>_<name>`.
 *
 * An extension property has no storage of its own, so a `var` one is a getter/setter PAIR of free
 * functions and an assignment has to reach the second: without it `move.level = 1` emitted a plain
 * FIELD WRITE onto the receiver — the engine's SetLevel never ran, the value landed in a table
 * nothing reads, and every ability sat at level 0 (uncastable) with no error anywhere.
 */
fun extensionFreeSetterName(
    prefix: String,
    emittedName: String,
): String = "${prefix}_set_$emittedName"

fun KtCallableDeclaration.extensionReceiverBaseName(): String? {
    val receiverText = receiverTypeReference?.text ?: return null
    val original = receiverText.substringBefore('<').substringBefore('?').trim().substringAfterLast('.')
    return typeParameters
        .firstOrNull { it.name == original }
        ?.extendsBound
        ?.text
        ?.substringBefore('<')
        ?.substringBefore('?')
        ?.trim()
        ?.substringAfterLast('.')
        ?: original
}

/**
 * The parameter-type suffix this extension function's emitted name needs to stay distinct from its
 * OVERLOADS (`_Int`), or empty when it has none — the
 * [KtoxLoweringPass.DECLARED_EXTENSION_OVERLOAD_SUFFIX] stamp.
 *
 * Separate from [declaredExtensionFreeName] because a PRIMITIVE receiver's free-face prefix is each
 * language's own (`string_`): only the suffix can be decided in core, so the language appends it to
 * the prefix it built.
 */
fun org.jetbrains.kotlin.psi.KtNamedFunction.declaredExtensionOverloadSuffix(): String =
    getUserData(KtoxLoweringPass.DECLARED_EXTENSION_OVERLOAD_SUFFIX).orEmpty()

/**
 * Whether this `+`, `-`, `+=` or `-=` of a list, a set or an array takes its right operand as the ELEMENTS it adds or
 * removes (true) or as ONE of them (false), by the parameter the frontend bound it to
 * ([KtoxLoweringPass.OPERATOR_OPERAND]); null where core said nothing, which leaves a target to what the operand
 * looks like, and for a map's operator.
 */
fun KtBinaryExpression.takesElements(): Boolean? =
    when (getUserData(KtoxLoweringPass.OPERATOR_OPERAND)) {
        "elements" -> true
        "element" -> false
        else -> null
    }

/** [takesElements] for a map's `-` and `-=`: the KEYS it removes (true), or ONE key (false). */
fun KtBinaryExpression.takesKeys(): Boolean? =
    when (getUserData(KtoxLoweringPass.OPERATOR_OPERAND)) {
        "keys" -> true
        "key" -> false
        else -> null
    }
