package com.isycat.ktox.js.transpiler

import com.isycat.ktox.core.resolveElementComparerClass
import com.isycat.ktox.core.resolveKeyComparerClass
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.comparesNullableOperands
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolvesToCollectionType
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToMutableListType
import com.isycat.ktox.core.resolvesToMutableMapType
import com.isycat.ktox.core.resolvesToMutableSetType
import com.isycat.ktox.core.resolvesToSetType
import com.isycat.ktox.core.takesElements
import com.isycat.ktox.core.takesKeys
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
    ): String = wrappedStore(e, roundedStore(e, renderBinary(e, context), context), context)

    /**
     * A compound assignment storing a Kotlin **Int** wraps the value it stores at 32 bits, since a JS number is a
     * double and Kotlin's Int wraps ([KtoxLoweringPass.INT_ARITHMETIC]) - the sibling of [roundedStore], with the
     * same reach: a value this already computed itself is wrapped as stored, and JS's own `x += v` is written out as
     * `x = (x + v) | 0` only where reading the lvalue a second time does nothing.
     */
    private fun wrappedStore(
        e: KtBinaryExpression,
        rendered: String,
        context: TranspilerContext,
    ): String {
        val kind = e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) ?: return rendered
        if (e.operationToken !in KtTokens.ALL_ASSIGNMENTS) return rendered
        val left = context.expressionTranspiler.asExpression(e.left, context)
        val stored = "$left = "
        if (rendered.startsWith(stored)) return stored + wrappedInt(kind, rendered.removePrefix(stored))
        val operator = e.operationReference.text
        val compound = "$left $operator "
        if (!rendered.startsWith(compound)) return rendered
        val value = rendered.removePrefix(compound)
        // JS's own `x += v` reads the lvalue once. Written out as `x = (x + v) | 0` it is read twice, which is only
        // the same program where reading does nothing: a name, a path of names, an index by a name or a literal.
        // Anything else - `f().x`, `xs[next()]` - binds its object and its key ONCE, in an arrow, and stores through
        // them, so the effect runs once as Kotlin runs it.
        if (PLAIN_LVALUE.matches(left)) return "$left = " + wrappedIntOperation(kind, left, value)
        val keyStart = if (left.endsWith("]")) matchingOpenBracket(left) else -1
        if (keyStart > 0) {
            val holder = left.substring(0, keyStart)
            val key = left.substring(keyStart + 1, left.length - 1)
            return "((__o, __k) => __o[__k] = " + wrappedIntOperation(kind, "__o[__k]", value) + ")($holder, $key)"
        }
        val dot = left.lastIndexOf('.')
        if (dot > 0) {
            val holder = left.substring(0, dot)
            val member = left.substring(dot + 1)
            return "((__o) => __o.$member = " + wrappedIntOperation(kind, "__o.$member", value) + ")($holder)"
        }
        return "$left = " + wrappedIntOperation(kind, left, value)
    }

    /** The index of the `[` that closes at [left]'s final `]`, or -1 when the brackets do not pair. */
    private fun matchingOpenBracket(left: String): Int {
        var depth = 0
        for (i in left.indices.reversed()) {
            when (left[i]) {
                ']' -> depth++
                '[' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    /** An lvalue whose every read is free of effects: a name, a path of names, indexes by a name or a number. */
    private val PLAIN_LVALUE = Regex("""[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*|\[(?:[A-Za-z_$][\w$]*|\d+)\])*""")

    /** [rendered], an Int result that is already computed, wrapped at 32 bits. */
    private fun wrappedInt(
        kind: String,
        rendered: String,
    ): String = if (kind == "mul") rendered else "(($rendered) | 0)"

    /** The Int operation [kind] over [left] and [right], answering an int32: a product through Math.imul, the rest wrapped. */
    private fun wrappedIntOperation(
        kind: String,
        left: String,
        right: String,
    ): String =
        // Parenthesized as a whole: `|` binds BELOW `+` and every comparison, so a bare `(a + b) | 0 > c` is
        // `(a + b) | (0 > c)` - a number where a boolean was meant, and the wrong number where a sum was.
        when (kind) {
            "add" -> "(($left + $right) | 0)"
            "sub" -> "(($left - $right) | 0)"
            "mul" -> "Math.imul($left, $right)"
            // The quotient and the remainder through the runtime: a zero divisor throws ArithmeticException as
            // Kotlin's does, where `(Math.trunc(a / 0) | 0)` was 0 and `a % 0` NaN.
            "rem" -> "ktox_irem($left, $right)"
            else -> "ktox_idiv($left, $right)"
        }

    /**
     * A compound assignment storing a Kotlin **Float** rounds the value it stores, since a JS number is a double and
     * Kotlin's Float rounds after every operation ([KtoxLoweringPass.FLOAT_PRECISION]).
     *
     * A compound assignment is a STATEMENT, so the value never passes through core's expression stamps — it is inside
     * the `lvalue = value` this writes. The lvalue is rendered the same way here as there, so the value is exactly
     * what follows it.
     */
    private fun roundedStore(
        e: KtBinaryExpression,
        rendered: String,
        context: TranspilerContext,
    ): String {
        if (e.getUserData(KtoxLoweringPass.FLOAT_PRECISION) == null) return rendered
        if (e.operationToken !in KtTokens.ALL_ASSIGNMENTS) return rendered
        val left = context.expressionTranspiler.asExpression(e.left, context)
        // A value this already computed itself (an operator overload, a setter call): round what it stores.
        val stored = "$left = "
        if (rendered.startsWith(stored)) return stored + "ktox_fround(" + rendered.removePrefix(stored) + ")"
        // JS's own `x += v`, where the sum is the operator's and there is nothing to wrap. Writing it out as
        // `x = fround(x + v)` reads the lvalue a second time, so it is only right where reading does nothing —
        // a name or a path of names. Anything else keeps its `+=` and its double.
        val operator = e.operationReference.text
        val compound = "$left $operator "
        if (rendered.startsWith(compound) && SIDE_EFFECT_FREE_LVALUE.matches(left)) {
            val value = rendered.removePrefix(compound)
            return "$left = ktox_fround($left ${operator.dropLast(1)} $value)"
        }
        return rendered
    }

    private fun renderBinary(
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
                "charRange" -> "ktox_charRange($left, $right)"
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

        // Values whose type does not say what they are (core's EQUALITY_OF_ANY): the runtime asks them.
        if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.EQUALITY_OF_ANY) == true) {
            return if (op == "!=") "!ktox_anyEquals($left, $right)" else "ktox_anyEquals($left, $right)"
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
        // A named infix the frontend bound to a USER function is that function, whatever its
        // name — a member or an extension: `a says b` was never lowered at all (shipped verbatim,
        // a SyntaxError), and `a or b` on a DSL row type rendered `||`, which silently answered
        // the left operand (#241). Stdlib callees leave no stamp and take the operator arms.
        if (e.operationReference.operationSignTokenType == null) {
            expr.userInfixCall(e, left, right)?.let { return it }
        }
        // A Long's bitwise operation (core's LONG_BITWISE): on its two 32-bit words, in the runtime.
        e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LONG_BITWISE)?.let { return "ktox_long_$it($left, $right)" }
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
            // A range of numbers or Chars written in place (core's RANGE_MEMBERSHIP): its two comparisons, the value a
            // plain name or a constant. The range was built as an array and asked `includes`: a Double range held only
            // its integers, and a Long one asked for ten billion elements.
            e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.RANGE_MEMBERSHIP)?.let { kind ->
                val range = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(e.right!!) as org.jetbrains.kotlin.psi.KtBinaryExpression
                val first = context.expressionTranspiler.asExpression(range.left, context)
                val second = context.expressionTranspiler.asExpression(range.right, context)
                val test =
                    when (kind) {
                        "until" -> "($left >= $first && $left < $second)"
                        "downTo" -> "($left <= $first && $left >= $second)"
                        else -> "($left >= $first && $left <= $second)"
                    }
                return if (op == "!in") "!$test" else test
            }
            // A range of Comparables that are not numbers (core's COMPARABLE_RANGE_CHECK): ClosedRange.contains by the
            // three-way compare, the value evaluated once (ktox_inRange, ktox_lib.js).
            if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.COMPARABLE_RANGE_CHECK) == true) {
                val range = e.right as org.jetbrains.kotlin.psi.KtBinaryExpression
                val low = context.expressionTranspiler.asExpression(range.left, context)
                val high = context.expressionTranspiler.asExpression(range.right, context)
                val test = "ktox_inRange($low, $left, $high)"
                return if (op == "!in") "!$test" else test
            }
            // A `contains` the PROGRAM declares (core's USER_CONTAINS) is that method: `p in grid` was `includes`.
            if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.USER_CONTAINS) == true) {
                val test = "$right.contains($left)"
                return if (op == "!in") "!$test" else test
            }
            // A MAP case first: Kotlin's `Map.contains` IS `containsKey` (the operator function is
            // defined on the key), so `"b" in m` must be `.has` — exactly what the explicit
            // `m.containsKey("b")` already emitted. Without it the two spellings of ONE Kotlin call
            // disagreed and `in` lost: `TypeError: m.includes is not a function`.
            //
            // A `.keys`/`.values`/`.entries` view types as a Set/Collection but RENDERS an Array, so
            // `has` there is a TypeError too — hence the isMapViewRead filter on the Set case.
            //
            // `includes`, `has` and a Map key are all SameValueZero — identity for anything not a
            // primitive. The most idiomatic membership spelling in Kotlin must not be the one that
            // keeps identity while `contains` compares by value, so a structural element routes
            // through the same comparer-driven helpers the dot spelling uses.
            val rightIsMapContainer = e.right?.resolvesToMapType() == true && !e.right.isMapViewArrayRead()
            val comparerTest =
                if (rightIsMapContainer) {
                    e.right?.resolveKeyComparerClass(expr.resolution())?.let { eq ->
                        "(ktox_entryBy($right, $left, $eq.__ktox_eq) !== undefined)"
                    }
                } else {
                    e.right?.resolveElementComparerClass(expr.resolution())?.let { eq ->
                        "ktox_hasBy($right, $left, $eq.__ktox_eq)"
                    } ?: e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.ELEMENT_DEEP_EQUALITY)?.let { helper ->
                        // An element that is itself a collection compares by its contents (core's ELEMENT_DEEP_EQUALITY).
                        "ktox_hasBy($right, $left, ktox_$helper)"
                    }
                }
            val test =
                comparerTest ?: run {
                    val method =
                        when {
                            rightIsMapContainer -> "has"
                            e.right?.resolvesToSetType() == true && !e.right.isMapViewArrayRead() -> "has"
                            else -> "includes"
                        }
                    "$right.$method($left)"
                }
            return if (op == "!in") "!$test" else test
        }

        // `union`/`intersect`/`subtract` as INFIX. Absent from every registry these were never
        // stamped, so the keyword survived as RAW TEXT — `return x union y;`, a JS SyntaxError that
        // fails the whole emitted file to parse, taking every other function in it down. All three
        // answer a SET in Kotlin, so a concat is not an acceptable stand-in. The argument is wrapped
        // in `new Set(...)` so a List operand works and membership is O(1) — unless the element is
        // structural, where that wrap IS the identity lookup this cluster exists to stop: the
        // operand then iterates as-is and both the filter and the result dedupe by comparer.
        if (op == "union" || op == "intersect" || op == "subtract") {
            val eq = e.resolveElementComparerClass(expr.resolution())
            return when {
                op == "union" && eq != null ->
                    "new Set(ktox_dedupeBy([...$left, ...$right], $eq.__ktox_eq))"
                op == "union" -> "new Set([...$left, ...$right])"
                eq != null -> {
                    val filter = if (op == "intersect") "" else "!"
                    "((__a, __b) => new Set(ktox_dedupeBy(" +
                        "[...__a].filter((__v) => ${filter}ktox_hasBy(__b, __v, $eq.__ktox_eq)), " +
                        "$eq.__ktox_eq)))($left, $right)"
                }
                else -> {
                    val filter = if (op == "intersect") "" else "!"
                    "((__a, __b) => new Set([...__a].filter((__v) => ${filter}__b.has(__v))))" +
                        "($left, new Set($right))"
                }
            }
        }

        // Member property assignment: bare `name = rhs` inside a class body
        e.asMemberPropertyAssignment(expr.getOwnerClass())?.let { memberProp ->
            val nativePropName = memberProp.declaredNativeName() ?: memberProp.name ?: left
            return expr.transpileMemberPropertyAssignment(nativePropName, right, context)
        }

        // A compound assignment bound to the class's own operator (core's USER_ASSIGN_OPERATOR): `bag += x` is
        // `bag.plusAssign(x)`, or `v = v.plus(w)` when the class declares `plus`. JS's `+=` on an object concatenated
        // strings, silently.
        e.getUserData(KtoxLoweringPass.USER_ASSIGN_OPERATOR)?.let { member ->
            return if (member.endsWith("Assign")) "$left.$member($right)" else "$left = $left.$member($right)"
        }

        // Range constructors: produce iterable arrays via helper functions.
        when (op) {
            "..", "rangeTo" -> return "ktox_rangeTo($left, $right)"
            "..<", "rangeUntil" -> return "ktox_rangeUntil($left, $right)"
            "until" -> return "ktox_rangeUntil($left, $right)"
            "downTo" -> return "ktox_rangeDownTo($left, $right)"
            // A stepped range as a VALUE (core's STEPPED_RANGE_VALUE): every step-th value of the range's array. A
            // `for` over one is the counted loop core decomposes; the keyword used to survive verbatim, a SyntaxError.
            "step" -> return "ktox_rangeStep($left, $right)"
        }

        // Infix `to`: a Pair is a two-element array in this backend (`.first`/`.second` read
        // `[0]`/`[1]`), so `a to b` is `[a, b]`. Without this the keyword survived VERBATIM
        // wherever a pair was built outside a map constructor — `m + ("a" to 1)`,
        // `listOf(a to b)` — which is a JS SyntaxError, not a silent mis-evaluation.
        // `a to b` is a Pair: the runtime's own type, so `==`, membership and the printed form are Kotlin's.
        if (op == "to") return "new ktox_Pair($left, $right)"

        // Collection `+` / `-` / `+=`. Kotlin overloads these on List and Map, but JS applies its
        // NUMERIC/STRING operators to arrays and Maps — `a + b` on two arrays silently produces a
        // comma-joined STRING, and on two Maps `"[object Map][object Map]"`. Neither throws, so the
        // wrongness surfaces far downstream (the Lua backend hit the same class of bug in #79).
        // Both the syntactic constructor shapes (`listOf(...) + x`) and TYPE-resolved operands
        // (`cards + card` on a List-typed property) must route here.
        // A `+` with a String on either side is a string concatenation, whatever the other operand is — a list on the
        // right (`"" + xs`) went down the collection path below as `"".concat(xs)`. The other operand prints as
        // Kotlin prints it ([JsExpressionTranspiler.stringPart]).
        // Not where the frontend bound the `+` to a collection's (core's OPERATOR_RECEIVER): `names + name` adds a String
        // to a list, and read as a concatenation it joined the list's text to the name.
        val declaredOn = e.getUserData(KtoxLoweringPass.OPERATOR_RECEIVER)
        if (declaredOn == null && e.operationToken == KtTokens.PLUS && (isString(e.left) || isString(e.right))) {
            val l = e.left?.let { expr.stringPart(it, left) } ?: left
            val r = e.right?.let { expr.stringPart(it, right) } ?: right
            return "$l + $r"
        }
        // A String's `+=` joins what it is given as Kotlin prints it: a list as `[a, b]`, where JS's own `+=` writes
        // `a,b`.
        if (declaredOn == null && e.operationToken == KtTokens.PLUSEQ && isString(e.left)) {
            val joined = e.right?.let { expr.stringPart(it, right) } ?: right
            if (joined != right) return "$left += $joined"
        }
        collectionOperator(e, left, right, expr)?.let { return it }

        // Integer division: Kotlin truncates toward zero, but JS `/` is always floating-point. When both
        // operands are statically integer-typed, truncate (Math.trunc matches Kotlin's toward-zero result).
        // An Int operation answers an int32 (core's INT_ARITHMETIC): the sum wrapped, the product through Math.imul,
        // since a double already rounded a product past 2^53 and wrapping it afterwards is wrapping the wrong number.
        // The compound forms are statements and are written out by [wrappedStore].
        when (e.getUserData(KtoxLoweringPass.INT_ARITHMETIC)) {
            "add", "sub", "mul", "div", "rem" ->
                if (e.operationToken !in KtTokens.ALL_ASSIGNMENTS) {
                    return wrappedIntOperation(e.getUserData(KtoxLoweringPass.INT_ARITHMETIC)!!, left, right)
                }
        }
        // A Long's division (core's LONG_DIVISION): the same zero-divisor check, no wrapping.
        e.getUserData(KtoxLoweringPass.LONG_DIVISION)?.let { kind ->
            val helper = if (kind == "div") "ktox_ldiv" else "ktox_irem"
            return if (e.operationToken in KtTokens.ALL_ASSIGNMENTS) "$left = $helper($left, $right)" else "$helper($left, $right)"
        }
        // An Int's `/=` is stamped (INT_ARITHMETIC "div") and written out by [wrappedStore] through ktox_idiv; the
        // truncating form here is for the integers core did not stamp.
        if (expr.producesInteger(e.left) && expr.producesInteger(e.right) && e.getUserData(KtoxLoweringPass.INT_ARITHMETIC) == null) {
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
    /** Whether the frontend typed [e] a String, nullable or not. */
    private fun isString(e: org.jetbrains.kotlin.psi.KtExpression?): Boolean =
        e != null && com.isycat.ktox.core.KtoxAnalysis.typeFqnOf(e)?.removeSuffix("?") == "kotlin.String"

    private fun collectionOperator(
        e: KtBinaryExpression,
        left: String,
        right: String,
        expr: JsExpressionTranspiler,
    ): String? {
        // What the left operand is, is what the overload the frontend bound is declared on, where core says
        // (OPERATOR_RECEIVER); where it does not, what the operand looks like.
        val declaredOn = e.getUserData(KtoxLoweringPass.OPERATOR_RECEIVER)
        val leftIsMap = if (declaredOn != null) declaredOn == "Map" else e.left.isMapConstructor || e.left?.resolvesToMapType() == true
        val leftIsList =
            if (declaredOn != null) {
                declaredOn != "Map" && declaredOn != "Set" && declaredOn != "Sequence"
            } else {
                e.left.isListConstructor || e.left?.resolvesToListType() == true
            }
        // The overload is the one the frontend bound, where core says (OPERATOR_OPERAND, read by takesElements and
        // takesKeys): `xs + setOf(3)` adds three, `listOfSets + setOf(3)` adds the set. The operand's look decides
        // where core said nothing.
        val boundToAnElement = e.takesElements() == false
        // `concat` takes an array apart, which ONE element that may be a collection is not to be.
        val oneElement = boundToAnElement && e.getUserData(KtoxLoweringPass.OPERAND_MAY_BE_COLLECTION) == true
        val rightIsList = e.takesElements() ?: e.takesKeys() ?: (e.right.isListConstructor || e.right?.resolvesToListType() == true)
        val leftIsSet = if (declaredOn != null) declaredOn == "Set" else e.left?.resolvesToSetType() == true
        if (!leftIsMap && !leftIsList && !rightIsList && !leftIsSet && !boundToAnElement) return null

        // A `k to v` right operand is a single Pair — already rendered as one `[k, v]` entry, so
        // it drops in as-is. Any other Map-side operand is itself a sequence of entries and must
        // be spread. Parentheses are common here (`m + ("a" to 1)`), hence the deparenthesize.
        val deparenthesizedRight = KtPsiUtil.deparenthesize(e.right)
        val rightIsPair =
            e.getUserData(KtoxLoweringPass.OPERATOR_OPERAND) == "pair" ||
                (deparenthesizedRight is KtBinaryExpression && deparenthesizedRight.operationReference.text == "to")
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
                // A structural KEY must land on (or delete) the EXISTING entry — `set`/`delete`
                // key on SameValueZero, so `m += P(1) to 2` grew the map Kotlin overwrites.
                e.left?.resolveKeyComparerClass(expr.resolution())?.let { eq ->
                    val put =
                        "const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); " +
                            "__m.set(__e === undefined ? __k : __e[0], __v);"
                    val drop = "const __e = ktox_entryBy(__m, __k, $eq.__ktox_eq); if (__e !== undefined) __m.delete(__e[0]);"
                    return when {
                        adding && rightIsPair ->
                            "((__m, __p) => { const __k = __p[0]; const __v = __p[1]; $put })($left, $right)"
                        adding -> "((__m, __o) => { for (const [__k, __v] of __o) { $put } })($left, $right)"
                        rightIsList -> "((__m, __ks) => { for (const __k of __ks) { $drop } })($left, $right)"
                        else -> "((__m, __k) => { $drop })($left, $right)"
                    }
                }
                return when {
                    adding && rightIsPair -> "((__m, __p) => { __m.set(__p[0], __p[1]); })($left, $right)"
                    adding -> "((__m, __o) => { for (const [__k, __v] of __o) __m.set(__k, __v); })($left, $right)"
                    rightIsList -> "((__m, __ks) => { for (const __k of __ks) __m.delete(__k); })($left, $right)"
                    else -> "((__m, __k) => { __m.delete(__k); })($left, $right)"
                }
            }
            // A MUTABLE list adds and removes IN PLACE, as the map and set faces below and above do. `xs.concat(v)`
            // answers a NEW array, so the write reached the name it was written on and no other — a list held by a
            // second name, a field or the caller behind a MutableList parameter never saw it — and on a `val` local,
            // emitted `const`, the assignment threw `TypeError: Assignment to constant variable`.
            if (e.left?.resolvesToMutableListType() == true) {
                val operandIsCollection = e.right?.resolvesToCollectionType() == true
                val eq = e.left?.resolveElementComparerClass(expr.resolution())
                val dropOne =
                    eq?.let { "const __i = ktox_indexOfBy(__a, __v, $it.__ktox_eq); if (__i >= 0) __a.splice(__i, 1);" }
                        ?: "const __i = __a.indexOf(__v); if (__i >= 0) __a.splice(__i, 1);"
                return when {
                    adding && operandIsCollection -> "((__a, __xs) => { __a.push(...__xs); })($left, $right)"
                    adding -> "((__a, __v) => { __a.push(__v); })($left, $right)"
                    operandIsCollection ->
                        "((__a, __xs) => { for (const __v of __xs) { $dropOne } })($left, $right)"
                    else -> "((__a, __v) => { $dropOne })($left, $right)"
                }
            }
            if (e.left?.resolvesToMutableSetType() == true) {
                val operandIsCollection = e.right?.resolvesToCollectionType() == true
                // Same gate, element-keyed: `add` must not double-insert a structural equal, and
                // `delete` must find the EQUAL member it could never look up by identity.
                e.left?.resolveElementComparerClass(expr.resolution())?.let { eq ->
                    val add = "if (!ktox_hasBy(__s, __v, $eq.__ktox_eq)) __s.add(__v);"
                    val drop = "for (const __e of [...__s]) if ($eq.__ktox_eq(__e, __v)) __s.delete(__e);"
                    return when {
                        adding && operandIsCollection ->
                            "((__s, __xs) => { for (const __v of __xs) { $add } })($left, $right)"
                        adding -> "((__s, __v) => { $add })($left, $right)"
                        operandIsCollection ->
                            "((__s, __xs) => { for (const __v of __xs) { $drop } })($left, $right)"
                        else -> "((__s, __v) => { $drop })($left, $right)"
                    }
                }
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
            val operandIsCollection = e.takesElements() ?: (e.right?.resolvesToCollectionType() == true)
            val eq = e.left?.resolveElementComparerClass(expr.resolution())
            // A read-only set's `+=` and `-=` assign what the operator answers.
            val assigned = if (e.operationToken == KtTokens.PLUSEQ || e.operationToken == KtTokens.MINUSEQ) "$left = " else ""
            when (e.operationToken) {
                KtTokens.PLUS, KtTokens.PLUSEQ ->
                    return assigned + when {
                        eq != null && operandIsCollection ->
                            "new Set(ktox_dedupeBy([...$left, ...$right], $eq.__ktox_eq))"
                        eq != null -> "new Set(ktox_dedupeBy([...$left, $right], $eq.__ktox_eq))"
                        operandIsCollection -> "new Set([...$left, ...$right])"
                        else -> "new Set([...$left, $right])"
                    }
                KtTokens.MINUS, KtTokens.MINUSEQ ->
                    return assigned + when {
                        eq != null && operandIsCollection ->
                            "((__s, __b) => new Set([...__s].filter((__v) => " +
                                "!ktox_hasBy(__b, __v, $eq.__ktox_eq))))($left, $right)"
                        eq != null ->
                            "((__s, __v) => new Set([...__s].filter((__e) => " +
                                "!$eq.__ktox_eq(__e, __v))))($left, $right)"
                        operandIsCollection ->
                            "((__s, __b) => { const __k = new Set(__b); " +
                                "return new Set([...__s].filter((__v) => !__k.has(__v))); })($left, $right)"
                        else ->
                            "((__s, __v) => { const __r = new Set(__s); __r.delete(__v); return __r; })($left, $right)"
                    }
                else -> {}
            }
        }

        // Kotlin's `Sequence.plus`/`minus` answer a SEQUENCE, lazily, and the runtime's KtoxSequence has both (an
        // element, an array or a sequence on the right). `concat` is no member of one: `sq + sequenceOf(5)` fell
        // through to the array concatenation, which V8 answered as the two objects' STRING forms joined.
        if (declaredOn == "Sequence") {
            return when (e.operationToken) {
                KtTokens.PLUS -> "$left.plus($right)"
                KtTokens.PLUSEQ -> "$left = $left.plus($right)"
                KtTokens.MINUS -> "$left.minus($right)"
                KtTokens.MINUSEQ -> "$left = $left.minus($right)"
                else -> null
            }
        }

        return when (e.operationToken) {
            KtTokens.PLUS ->
                when {
                    leftIsMap -> "new Map([...$left, $mapRight])"
                    oneElement -> "[...$left, $right]"
                    else -> "$left.concat($right)"
                }

            KtTokens.PLUSEQ ->
                when {
                    leftIsMap -> "$left = new Map([...$left, $mapRight])"
                    oneElement -> "$left = [...$left, $right]"
                    else -> "$left = $left.concat($right)"
                }

            KtTokens.MINUS -> minusExpr(left, right, leftIsMap, rightIsList, minusComparer(e, expr, leftIsMap))

            KtTokens.MINUSEQ ->
                "$left = ${minusExpr(left, right, leftIsMap, rightIsList, minusComparer(e, expr, leftIsMap))}"

            else -> null
        }
    }

    /**
     * The comparer `minus` filters with, or null when identity agrees: the left operand's KEY
     * comparer for a Map (its keys are what the operand names), its ELEMENT comparer for a list.
     */
    private fun minusComparer(
        e: KtBinaryExpression,
        expr: JsExpressionTranspiler,
        leftIsMap: Boolean,
    ): String? =
        if (leftIsMap) {
            e.left?.resolveKeyComparerClass(expr.resolution())
        } else {
            e.left?.resolveElementComparerClass(expr.resolution())
        }

    /**
     * Kotlin's `minus` removes ALL occurrences when the right operand is a collection, but only
     * the FIRST when it is a single element — hence the two shapes. The Map form drops the given
     * key(s) and rebuilds, since a JS Map is mutable and `minus` must not touch the original.
     * `includes`/`indexOf` are SameValueZero, so with a structural element every leg scans by [eq].
     */
    private fun minusExpr(
        left: String,
        right: String,
        leftIsMap: Boolean,
        rightIsList: Boolean,
        eq: String?,
    ): String =
        when {
            leftIsMap && rightIsList ->
                eq?.let {
                    "((__m, __k) => new Map([...__m].filter(([__e]) => " +
                        "!ktox_hasBy(__k, __e, $it.__ktox_eq))))($left, $right)"
                } ?: "((__m, __k) => new Map([...__m].filter(([__e]) => !__k.includes(__e))))($left, $right)"

            leftIsMap ->
                eq?.let {
                    "((__m, __k) => new Map([...__m].filter(([__e]) => !$it.__ktox_eq(__e, __k))))($left, $right)"
                } ?: "((__m, __k) => new Map([...__m].filter(([__e]) => __e !== __k)))($left, $right)"

            rightIsList ->
                eq?.let {
                    "((__a, __b) => __a.filter((__e) => !ktox_hasBy(__b, __e, $it.__ktox_eq)))($left, $right)"
                } ?: "((__a, __b) => __a.filter((__e) => !__b.includes(__e)))($left, $right)"

            else ->
                eq?.let {
                    "((__a, __b) => { const __i = __a.findIndex((__e) => $it.__ktox_eq(__e, __b)); " +
                        "return __i < 0 ? __a.slice() : __a.slice(0, __i).concat(__a.slice(__i + 1)); })" +
                        "($left, $right)"
                } ?: (
                    "((__a, __b) => { const __i = __a.indexOf(__b); " +
                        "return __i < 0 ? __a.slice() : __a.slice(0, __i).concat(__a.slice(__i + 1)); })($left, $right)"
                )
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

/** An lvalue that reading twice does nothing: a name, or a path of names (`this.x`, `a.b.c`). */
private val SIDE_EFFECT_FREE_LVALUE = Regex("""[A-Za-z_${'$'}][\w${'$'}]*(\.[A-Za-z_${'$'}][\w${'$'}]*)*""")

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
