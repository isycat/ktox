package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.resolveElementComparerClass
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.comparesNullableOperands
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.isMapViewRead
import com.isycat.ktox.core.resolvesToCollectionType
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToMutableMapType
import com.isycat.ktox.core.resolvesToMutableSetType
import com.isycat.ktox.core.resolvesToSetType
import com.isycat.ktox.core.collectionEqualityHelper
import com.isycat.ktox.core.comparesCollections
import com.isycat.ktox.core.structuralEqualityClassName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtPsiUtil
import org.jetbrains.kotlin.psi.KtThrowExpression

/**
 * Transpiles Kotlin binary expressions into JavaScript.
 *
 * This class owns **only rendering decisions** — how to represent each operator in JavaScript.
 * It does not decide *whether* to transpile an element.
 */
class JsBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {
    override fun transpile(
        element: KtBinaryExpression,
        context: TranspilerContext,
    ) {
        val result = asExpression(element, context)
        if (result.isNotEmpty()) context.writer.line("$result;")
    }

    override fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val expr = context.expressionTranspiler as? JsExpressionTranspiler ?: return e.text
        val op = e.operationReference.text
        val right = e.right?.let { expr.asExpression(it, context) } ?: ""

        // Kotlin's `==` is structural equality → JS `===`
        // Kotlin's `!=` → `!==`
        // Kotlin's `===` (referential) → JS `===`
        // EXCEPT null comparisons: Kotlin has no `undefined`, and panorama engine APIs return
        // it constantly — a STRICT `=== null` silently passed `undefined` through every null
        // guard (KTOX-ISSUES #51). Loose `== null` matches null AND undefined, which is
        // exactly what a Kotlin null-check must mean here.
        val nullComparison =
            e.left?.text == "null" || e.right?.text == "null"
        val jsOp =
            when {
                nullComparison && op == "==" -> "=="
                nullComparison && op == "!=" -> "!="
                op == "==" -> "==="
                op == "!=" -> "!=="
                op == "===" -> "==="
                op == "!==" -> "!=="
                else -> op
            }

        val left = e.left?.let { expr.asExpression(it, context) } ?: ""

        // CHAR arithmetic, from core's classification of the operand types. A Kotlin Char is a
        // one-character string here, so `'z' - 'a'` answered NaN and `'a' + 1` answered the string
        // "a1" — that one silently, and it looks like a character right up until it is compared.
        e.getUserData(KtoxLoweringPass.CHAR_ARITHMETIC)?.let { kind ->
            return when (kind) {
                "charDiff" -> "($left.charCodeAt(0) - $right.charCodeAt(0))"
                "charPlus" -> "String.fromCharCode($left.charCodeAt(0) + $right)"
                else -> "String.fromCharCode($left.charCodeAt(0) - $right)"
            }
        }

        // A USER-DEFINED operator. JS has none, so the operator itself is the wrong rendering in
        // every case: `a + b` on a class coerced both with toString and CONCATENATED them, and
        // `a > b` compared "(2,0)" against "(10,0)" as strings — answering, and answering wrongly.
        // ktox-lua keeps the operator working by hanging a metamethod off the class; JS has to
        // become the call at the site.
        userOperatorCall(e, op, left, right, expr)?.let { return it }

        // Kotlin's `==` is `a?.equals(b)`, so for a data class or a class overriding `equals` it is
        // STRUCTURAL — and `===` is reference identity, which is false for two distinct values Kotlin
        // calls equal. BOTH halves were ignored here: a data class's synthesized equality (which this
        // backend did not even emit) and a hand-written `override fun equals`, which was dead code the
        // moment it was written. CORE decides; this only names the emitted comparer.
        //
        // A FREE function on the class, not `a.equals(b)`: pocket2's wire snapshots arrive as plain
        // objects with no methods, and comparing one against the previous snapshot is the actual use
        // case — `a.equals` is not a function on exactly the values that matter.
        e.structuralEqualityClassName(expr.resolution())?.let { comparer ->
            val test = "$comparer.__ktox_eq($left, $right)"
            return if (op == "!=") "!$test" else test
        }

        // A COLLECTION's equality is its CONTENTS in Kotlin, and `===` on two arrays (or two Maps,
        // or two Sets) is identity — so every comparison of two separately-built collections
        // answered false, silently.
        if (e.comparesCollections()) {
            val test = "${e.collectionEqualityHelper()}($left, $right)"
            return if (op == "!=") "!$test" else test
        }

        // A NULLABLE `==` (the tail of #252). The comparer above keeps precedence — it is already
        // null-tolerant — so what reaches here is every operand pair that names no comparer at all: a
        // scalar, an enum, `Any?`, a classpath type.
        // Kotlin calls two nulls equal, and under #51 `undefined` IS null here, so `===` said
        // UNEQUAL for an explicit null against a field the wire never sent. The declared `equals` of
        // pocket2's offer is where that bit: the comparer calls straight into it, so the strict compare
        // inside it made a constructed offer unequal to the wire form of itself.
        //
        // NOT a bare loose `==`, which would be the short rendering: JS coerces across types
        // (`0 == ""` is true) and Kotlin never does. An arrow IIFE because each operand may be a call
        // and must evaluate ONCE, and because this backend has no runtime lib to hang a helper off
        // (see JsClassTranspiler.emitStructuralComparer). CORE decides; this only renders it.
        if (e.comparesNullableOperands()) {
            val test = "((__a, __b) => __a === __b || (__a == null && __b == null))($left, $right)"
            return if (op == "!=") "!$test" else test
        }

        // Named bitwise / non-short-circuit infix operators (Kotlin `and`/`or`/`xor`/`shl`/`shr`/`ushr`).
        // JS has no such keywords, so map to the symbolic operators — parenthesised, since JS bitwise
        // precedence is lower than comparison (unlike Kotlin's infix). `and`/`or` are bitwise on integer
        // operands and logical on anything else (Boolean), mirroring the lua transpiler.
        when (op) {
            "and" -> return if (integerOperand(e, expr)) "($left & $right)" else "($left && $right)"
            "or" -> return if (integerOperand(e, expr)) "($left | $right)" else "($left || $right)"
            "xor" -> return "($left ^ $right)"
            "shl" -> return "($left << $right)"
            "shr" -> return "($left >> $right)"
            "ushr" -> return "($left >>> $right)"
        }

        // Elvis operator: `a ?: b`.
        // On ES2020 targets emit nullish coalescing (`a ?? b`); `a ?: throw X` wraps the throw
        // (a statement, not an expression) in an IIFE. On older V8 targets
        // (useOptionalChaining = false) `??` is unsupported, so emit an ES2017-safe
        // IIFE that evaluates the left side once and falls back via a `== null` check.
        if (e.operationToken == KtTokens.ELVIS) {
            if (expr.useOptionalChaining) {
                return if (e.right is KtThrowExpression) {
                    "$left ?? (() => { $right; })()"
                } else {
                    "$left ?? $right"
                }
            }
            return if (e.right is KtThrowExpression) {
                "((__elvis) => { if (__elvis == null) { $right; } return __elvis; })($left)"
            } else {
                "((__elvis) => __elvis != null ? __elvis : $right)($left)"
            }
        }

        // `in` / `!in`: membership. A Set uses `.has()` (JS Sets have no `.includes` — it would return
        // undefined, making `!in` always true); a List/Array uses `.includes()`. `e.right` is the collection.
        if (op == "in" || op == "!in") {
            // A MAP case first: Kotlin's `Map.contains` IS `containsKey` (the operator function is
            // defined on the key), so `"b" in m` must be `.has` — exactly what the explicit
            // `m.containsKey("b")` already emitted. Without it the two spellings of ONE Kotlin call
            // disagreed and `in` lost: `TypeError: m.includes is not a function`.
            //
            // A `.keys`/`.values`/`.entries` view types as a Set/Collection but RENDERS an Array, so
            // `has` there is a TypeError too — hence the isMapViewRead filter on the Set case.
            val method =
                when {
                    e.right?.resolvesToMapType() == true && !e.right.isMapViewRead() -> "has"
                    e.right?.resolvesToSetType() == true && !e.right.isMapViewRead() -> "has"
                    else -> "includes"
                }
            // `includes` is SameValueZero, i.e. identity for anything not a primitive. The most
            // idiomatic membership spelling in Kotlin must not be the one that keeps identity while
            // `contains` compares by value — two spellings of one call disagreeing is the shape
            // this file already carries two scars from.
            val elementEq =
                if (method == "includes") {
                    e.right?.resolveElementComparerClass(expr.resolution())
                } else {
                    null
                }
            val test =
                if (elementEq != null) {
                    "((__xs, __v) => __xs.some((__e) => $elementEq.__ktox_eq(__e, __v)))($right, $left)"
                } else {
                    "$right.$method($left)"
                }
            return if (op == "!in") "!$test" else test
        }

        // `union`/`intersect`/`subtract` as INFIX. Absent from every registry these were never
        // stamped, so the keyword survived as RAW TEXT — `return x union y;`, a JS SyntaxError that
        // fails the whole emitted file to parse, taking every other function in it down. All three
        // answer a SET in Kotlin, so a concat is not an acceptable stand-in. The argument is wrapped
        // in `new Set(...)` so a List operand works and membership is O(1).
        when (op) {
            "union" -> return "new Set([...$left, ...$right])"
            "intersect" ->
                return "((__a, __b) => new Set([...__a].filter((__v) => __b.has(__v))))" +
                    "($left, new Set($right))"
            "subtract" ->
                return "((__a, __b) => new Set([...__a].filter((__v) => !__b.has(__v))))" +
                    "($left, new Set($right))"
        }

        // Member property assignment: bare `name = rhs` inside a class body
        e.asMemberPropertyAssignment(expr.getOwnerClass())?.let { memberProp ->
            val nativePropName = memberProp.declaredNativeName() ?: memberProp.name ?: left
            return expr.transpileMemberPropertyAssignment(nativePropName, right, context)
        }

        // Range constructors: produce iterable arrays via helper functions.
        when (op) {
            "..", "rangeTo" -> return "ktox_rangeTo($left, $right)"
            "..<", "rangeUntil" -> return "ktox_rangeUntil($left, $right)"
            "until" -> return "ktox_rangeUntil($left, $right)"
            "downTo" -> return "ktox_rangeDownTo($left, $right)"
        }

        // Infix `to`: a Pair is a two-element array in this backend (`.first`/`.second` read
        // `[0]`/`[1]`), so `a to b` is `[a, b]`. Without this the keyword survived VERBATIM
        // wherever a pair was built outside a map constructor — `m + ("a" to 1)`,
        // `listOf(a to b)` — which is a JS SyntaxError, not a silent mis-evaluation.
        if (op == "to") return "[$left, $right]"

        // Collection `+` / `-` / `+=`. Kotlin overloads these on List and Map, but JS applies its
        // NUMERIC/STRING operators to arrays and Maps — `a + b` on two arrays silently produces a
        // comma-joined STRING, and on two Maps `"[object Map][object Map]"`. Neither throws, so the
        // wrongness surfaces far downstream (the Lua backend hit the same class of bug in #79).
        // Both the syntactic constructor shapes (`listOf(...) + x`) and TYPE-resolved operands
        // (`cards + card` on a List-typed property) must route here.
        collectionOperator(e, left, right)?.let { return it }

        // Integer division: Kotlin truncates toward zero, but JS `/` is always floating-point. When both
        // operands are statically integer-typed, truncate (Math.trunc matches Kotlin's toward-zero result).
        if (expr.producesInteger(e.left) && expr.producesInteger(e.right)) {
            if (e.operationToken == KtTokens.DIV) return "Math.trunc($left / $right)"
            if (e.operationToken == KtTokens.DIVEQ) return "$left = Math.trunc($left / $right)"
        }

        return "$left $jsOp $right"
    }

    /**
     * Renders `+`, `-` and `+=` when an operand is a List or a Map, or null when neither is —
     * leaving plain numeric/string operands to the default path.
     *
     * `Array.prototype.concat` matches Kotlin's `plus` exactly for both overloads: an array
     * argument is spliced in element-wise (`List + List`), anything else is appended as one
     * element (`List + element`). Map merge goes through the entry spread, where a duplicate key
     * from the right operand wins — again matching Kotlin. `minus` has no JS counterpart, so it
     * renders as an arrow-IIFE that binds each operand ONCE (the operands may be calls, and
     * naive inlining would evaluate them per element).
     */
    private fun collectionOperator(
        e: KtBinaryExpression,
        left: String,
        right: String,
    ): String? {
        val leftIsMap = e.left.isMapConstructor || e.left?.resolvesToMapType() == true
        val leftIsList = e.left.isListConstructor || e.left?.resolvesToListType() == true
        val rightIsList = e.right.isListConstructor || e.right?.resolvesToListType() == true
        val leftIsSet = e.left?.resolvesToSetType() == true
        if (!leftIsMap && !leftIsList && !rightIsList && !leftIsSet) return null

        // A `k to v` right operand is a single Pair — already rendered as one `[k, v]` entry, so
        // it drops in as-is. Any other Map-side operand is itself a sequence of entries and must
        // be spread. Parentheses are common here (`m + ("a" to 1)`), hence the deparenthesize.
        val deparenthesizedRight = KtPsiUtil.deparenthesize(e.right)
        val rightIsPair =
            deparenthesizedRight is KtBinaryExpression && deparenthesizedRight.operationReference.text == "to"
        val mapRight = if (rightIsPair) right else "...$right"

        // On a MUTABLE receiver Kotlin resolves `+=`/`-=` to plusAssign/minusAssign — put/add and
        // remove/delete, IN PLACE. This rebound the variable instead, so the write vanished for any
        // container not reached through a local; and for a `val` local it was a hard `TypeError:
        // Assignment to constant variable` on the most ordinary shape there is (`val m =
        // mutableMapOf(); m += ("z" to 9)`), which in panorama abandons the rest of the script.
        //
        // A read-only `var m: Map<K, V>` keeps the rebinding form below, because there Kotlin really
        // does resolve `m = m + pair`. That distinction is invisible in the operator token, so core
        // decides it (resolvesToMutableMapType / resolvesToMutableSetType). Each operand appears
        // exactly once as an IIFE parameter, which is what keeps a call-valued receiver single-eval.
        if (e.operationToken == KtTokens.PLUSEQ || e.operationToken == KtTokens.MINUSEQ) {
            val adding = e.operationToken == KtTokens.PLUSEQ
            if (e.left?.resolvesToMutableMapType() == true) {
                return when {
                    adding && rightIsPair -> "((__m, __p) => { __m.set(__p[0], __p[1]); })($left, $right)"
                    adding -> "((__m, __o) => { for (const [__k, __v] of __o) __m.set(__k, __v); })($left, $right)"
                    rightIsList -> "((__m, __ks) => { for (const __k of __ks) __m.delete(__k); })($left, $right)"
                    else -> "((__m, __k) => { __m.delete(__k); })($left, $right)"
                }
            }
            if (e.left?.resolvesToMutableSetType() == true) {
                val operandIsCollection = e.right?.resolvesToCollectionType() == true
                return when {
                    adding && operandIsCollection ->
                        "((__s, __xs) => { for (const __v of __xs) __s.add(__v); })($left, $right)"
                    adding -> "((__s, __v) => { __s.add(__v); })($left, $right)"
                    operandIsCollection ->
                        "((__s, __xs) => { for (const __v of __xs) __s.delete(__v); })($left, $right)"
                    else -> "((__s, __v) => { __s.delete(__v); })($left, $right)"
                }
            }
        }

        // Kotlin's `Set.plus`/`minus` answer a SET. A raw `+` on two Sets was string concatenation —
        // `"[object Set][object Set]"`, `.size` undefined, and no error anywhere — and `-` was NaN.
        // `+` must dedupe and `-` must drop EVERY equal element (the list `minus` drops only the
        // first, which is right for a List and merely coincidental for a set-shaped array).
        if (leftIsSet && !leftIsMap) {
            val operandIsCollection = e.right?.resolvesToCollectionType() == true
            when (e.operationToken) {
                KtTokens.PLUS ->
                    return if (operandIsCollection) {
                        "new Set([...$left, ...$right])"
                    } else {
                        "new Set([...$left, $right])"
                    }
                KtTokens.MINUS ->
                    return if (operandIsCollection) {
                        "((__s, __b) => { const __k = new Set(__b); " +
                            "return new Set([...__s].filter((__v) => !__k.has(__v))); })($left, $right)"
                    } else {
                        "((__s, __v) => { const __r = new Set(__s); __r.delete(__v); return __r; })($left, $right)"
                    }
                else -> {}
            }
        }

        return when (e.operationToken) {
            KtTokens.PLUS ->
                if (leftIsMap) "new Map([...$left, $mapRight])" else "$left.concat($right)"

            KtTokens.PLUSEQ ->
                if (leftIsMap) "$left = new Map([...$left, $mapRight])" else "$left = $left.concat($right)"

            KtTokens.MINUS -> minusExpr(left, right, leftIsMap, rightIsList)

            KtTokens.MINUSEQ -> "$left = ${minusExpr(left, right, leftIsMap, rightIsList)}"

            else -> null
        }
    }

    /**
     * Kotlin's `minus` removes ALL occurrences when the right operand is a collection, but only
     * the FIRST when it is a single element — hence the two shapes. The Map form drops the given
     * key(s) and rebuilds, since a JS Map is mutable and `minus` must not touch the original.
     */
    private fun minusExpr(
        left: String,
        right: String,
        leftIsMap: Boolean,
        rightIsList: Boolean,
    ): String =
        when {
            leftIsMap && rightIsList ->
                "((__m, __k) => new Map([...__m].filter(([__e]) => !__k.includes(__e))))($left, $right)"

            leftIsMap ->
                "((__m, __k) => new Map([...__m].filter(([__e]) => __e !== __k)))($left, $right)"

            rightIsList ->
                "((__a, __b) => __a.filter((__e) => !__b.includes(__e)))($left, $right)"

            else ->
                "((__a, __b) => { const __i = __a.indexOf(__b); " +
                    "return __i < 0 ? __a.slice() : __a.slice(0, __i).concat(__a.slice(__i + 1)); })($left, $right)"
        }

    /**
     * Whether `and`/`or` is the integer-bitwise overload (→ `&`/`|`) rather than the Boolean logical one
     * (→ `&&`/`||`). Kotlin defines these only on matching integer types (and on Boolean), so a single
     * integer-typed operand disambiguates — and [JsExpressionTranspiler.producesInteger] classifies any
     * expression (call result, qualified/const access, typed or inferred local), not just bare names.
     */
    private fun integerOperand(
        e: KtBinaryExpression,
        expr: JsExpressionTranspiler,
    ): Boolean = expr.producesInteger(e.left) || expr.producesInteger(e.right)
}

/** Kotlin's arithmetic operators, and the member each one calls. */
private val ARITHMETIC_OPERATOR_METHODS =
    mapOf("+" to "plus", "-" to "minus", "*" to "times", "/" to "div", "%" to "rem")

/**
 * A binary operator whose LEFT operand is a class that DECLARES it, rendered as the call Kotlin
 * defines it to be — or null when this is an ordinary operator on ordinary values.
 *
 * The comparisons go through `compareTo`, which is what Kotlin compiles them to: one member answers
 * all four, and the sign of its result is the whole ordering.
 */
private fun userOperatorCall(
    e: KtBinaryExpression,
    op: String,
    left: String,
    right: String,
    expr: JsExpressionTranspiler,
): String? {
    val declared = expr.declaredOperators(e.left) ?: return null
    ARITHMETIC_OPERATOR_METHODS[op]?.let { method ->
        return if (method in declared) "$left.$method($right)" else null
    }
    if (op in setOf(">", "<", ">=", "<=") && "compareTo" in declared) {
        return "($left.compareTo($right) $op 0)"
    }
    return null
}
