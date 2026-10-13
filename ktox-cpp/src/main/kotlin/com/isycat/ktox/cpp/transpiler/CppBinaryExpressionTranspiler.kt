package com.isycat.ktox.cpp.transpiler

import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtoxAnalysis
import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.isJumpExpression
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToMutableListType
import com.isycat.ktox.core.resolvesToMutableMapType
import com.isycat.ktox.core.resolvesToMutableSetType
import com.isycat.ktox.core.resolvesToSetType
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtStringTemplateExpression
import org.jetbrains.kotlin.psi.KtThisExpression

class CppBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {
    override fun transpile(
        element: KtBinaryExpression,
        context: TranspilerContext,
    ) {
        context.writer.line("${asExpression(element, context)};")
    }

    override fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val expr = context.expressionTranspiler as? CppExpressionTranspiler ?: return e.text
        val op = e.operationReference.text
        val right = e.right?.let { expr.asExpression(it, context) } ?: ""

        if (op == "=") {
            // Core utility: bare member property assignment in class body (e.g. `name = v` in an
            // init block where `name` is a non-local member property of the owning class).
            // Qualified property assignments with a function-call setter are intercepted by the
            // core's KtExpressionTranspiler.transpileBinary via resolveQualifiedPropertyAccess /
            // transpileQualifiedPropertyAssignment — they never reach here.
            e.asMemberPropertyAssignment(expr.getOwnerClass())?.let { memberProp ->
                val nativePropName =
                    memberProp.declaredNativeName() ?: memberProp.name
                        ?: e.left?.let { expr.asExpression(it, context) } ?: ""
                return expr.transpileMemberPropertyAssignment(nativePropName, right, context)
            }
            // Indexed write through a reference: a shared_ptr has no operator[], and Kotlin
            // `a[k] = v` IS `a.set(k, v)` — call it through the reference.
            (e.left as? KtArrayAccessExpression)?.let { access ->
                if (expr.exprIsPointer(access.arrayExpression)) {
                    val target = expr.asExpression(access.arrayExpression, context)
                    val args = access.indexExpressions.joinToString(", ") { expr.asExpression(it, context) }
                    return "$target->set($args, $right)"
                }
                // A WRITE keeps `operator[]`, which is what puts the key; the READ face of `m[k]` answers an
                // optional (ktox::get), and assigning to that would write to a temporary.
                return "${expr.arrayAccessTarget(access, context)} = $right"
            }
        }

        val left = e.left?.let { expr.asExpression(it, context) } ?: ""
        // A NAMED infix the frontend bound to a program MEMBER (core's RESOLVED_CALLEE): that member's call on the left
        // operand, under the name the member emits (`and_` for C++'s word) - `g and h` on a class is not C++'s `&`.
        e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)
            ?.takeIf { e.operationReference.operationSignTokenType == null && !it.isExtension && it.declaration != null }
            ?.memberEmission
            ?.let { emission ->
                val sep = if (expr.exprIsPointer(e.left)) "->" else "."
                return "$left$sep${emission.name}($right)"
            }
        // A named infix the frontend bound to a program EXTENSION (`infix fun Any.or(other: Any)`): the free function
        // its declaration emitted, under the name core respelled on the operation reference (`or_` for C++'s word).
        // `true or false` went to the runtime's Boolean `or`, whatever the frontend had bound.
        e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE)
            ?.takeIf { e.operationReference.operationSignTokenType == null && it.isExtension && it.declaration != null }
            ?.let {
                val name = e.operationReference.text
                val cppName = expr.fileTranspilerRef.extensionFunctions[name] ?: name
                return "$cppName($left, $right)"
            }
        // CHAR arithmetic, from core's classification of the operand types. A Kotlin Char is a `char` here, and C++
        // promotes `char + int` to an int, so `'c' + 1` printed 100 where Kotlin prints d.
        e.getUserData(KtoxLoweringPass.CHAR_ARITHMETIC)?.let { kind ->
            return when (kind) {
                "charDiff" -> "(static_cast<int>($left) - static_cast<int>($right))"
                "charPlus" -> "static_cast<char>($left + $right)"
                // A char is a number here, so the numeric range is the CharRange.
                "charRange" -> "ktox::range($left, $right)"
                else -> "static_cast<char>($left - $right)"
            }
        }
        // An Int operation is computed in 64 bits and wrapped (core's INT_ARITHMETIC): an int32_t overflow is
        // undefined behaviour in C++, and Kotlin's Int wraps. The compound forms bind the lvalue by reference.
        e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INT_ARITHMETIC)?.let { kind ->
            val helper =
                when (kind) {
                    "add" -> "add"
                    "sub" -> "sub"
                    "mul" -> "mul"
                    "rem" -> "rem"
                    else -> "div"
                }
            return if (op.endsWith("=")) "ktox::${helper}Assign32($left, $right)" else "ktox::${helper}32($left, $right)"
        }
        // A Long's division (core's LONG_DIVISION): a zero divisor throws ArithmeticException, as Kotlin's does,
        // where C++'s traps; the overflowing quotient wraps.
        e.getUserData(KtoxLoweringPass.LONG_DIVISION)?.let { kind ->
            return if (op.endsWith("=")) "ktox::${kind}Assign64($left, $right)" else "ktox::${kind}64($left, $right)"
        }
        // A compound assignment bound to the class's own operator (core's USER_ASSIGN_OPERATOR): `bag += x` is
        // `bag->plusAssign(x)`, or `v = v->plus(w)` when the class declares `plus`. C++'s `+=` on the reference did
        // not compile.
        e.getUserData(KtoxLoweringPass.USER_ASSIGN_OPERATOR)?.let { member ->
            return if (member.endsWith("Assign")) "$left->$member($right)" else "$left = $left->$member($right)"
        }
        return when (op) {
            "==", "!=" -> {
                // A null check of a value that is never null (core's NULL_CHECK_OF_NEVER_NULL) answers what Kotlin knows,
                // the value still evaluated: a String or a LinkedMap has no null to compare with.
                if (e.getUserData(KtoxLoweringPass.NULL_CHECK_OF_NEVER_NULL) == true) {
                    val checked = if (e.right?.text == "null") left else right
                    return "(static_cast<void>($checked), ${op == "!="})"
                }
                // A null check of a value typed by a type parameter (core's NULL_CHECK_OF_TYPE_PARAMETER): the runtime asks
                // the value, whatever the instantiation holds it in - `x == std::nullopt` on a List did not compile.
                if (e.getUserData(KtoxLoweringPass.NULL_CHECK_OF_TYPE_PARAMETER) == true) {
                    val checked = if (e.right?.text == "null") left else right
                    return if (op == "==") "ktox::isNull($checked)" else "!ktox::isNull($checked)"
                }
                // A reference operand routes through ktox::eq/neq — null-safe, structural when
                // the class declares an equality, identity otherwise (Kotlin's == exactly).
                // Comparisons AGAINST the null literal keep the optional shape's native ==.
                // So does a comparison core gave a structural comparer (STRUCTURAL_EQUALITY_CLASS: a Pair's, a Triple's,
                // a data class's): a std::pair's own == compared the references it holds.
                if (referenceComparison(e, expr) || e.getUserData(KtoxLoweringPass.STRUCTURAL_EQUALITY_CLASS) != null) {
                    "ktox::${if (op == "==") "eq" else "neq"}($left, $right)"
                } else {
                    "$left $op $right"
                }
            }

            "===", "!==" -> {
                "$left ${if (op == "===") "==" else "!="} $right"
            }

            "&&", "||" -> {
                "$left $op $right"
            }

            "+", "-" -> {
                // Kotlin overloads `+`/`-` on List and Map, but `ktox::List`/`ktox::LinkedMap`
                // define no such operators — a raw `a + b` is a COMPILE error, so these must route
                // to the ktox helpers (mirroring the Lua backend's ktox_plus/ktox_minus, #79).
                // A String on the left makes it a string plus, whatever the right is: `"" + xs` went to the collection
                // helper as a list plus.
                if (op == "+" && leftIsString(e)) {
                    stringPlus(e, op, left, right) ?: "$left $op $right"
                } else {
                    collectionOperator(e, op, left, right, expr) ?: stringPlus(e, op, left, right) ?: "$left $op $right"
                }
            }

            "*", "/", "%" -> {
                // A floating `%` (core's FLOATING_REMAINDER) is std::fmod: C++'s `%` takes integers only.
                if (op == "%" && e.getUserData(KtoxLoweringPass.FLOATING_REMAINDER) == true) {
                    "std::fmod($left, $right)"
                } else {
                    "$left $op $right"
                }
            }

            "<", ">", "<=", ">=" -> {
                // Two Strings order as Kotlin's compareTo does: a raw `<` on two LITERALS compared the arrays'
                // addresses (and did not compile).
                if (leftIsString(e)) {
                    "(ktox::compareTo($left, $right) $op 0)"
                } else if (expr.exprIsPointer(e.left) || expr.exprIsPointer(e.right)) {
                    val helper =
                        when (op) {
                            "<" -> "lt"
                            "<=" -> "le"
                            ">" -> "gt"
                            else -> "ge"
                        }
                    "ktox::$helper($left, $right)"
                } else {
                    "$left $op $right"
                }
            }

            "+=", "-=" -> {
                // On a MUTABLE collection Kotlin binds plusAssign/minusAssign, which add to and remove from THAT
                // collection: every name holding it sees the change. Rebinding the name instead does not compile for
                // a val, and for a var it moves that one name to a fresh collection and leaves the others behind.
                val mutableReceiver =
                    e.left?.let {
                        it.resolvesToMutableListType() || it.resolvesToMutableSetType() || it.resolvesToMutableMapType()
                    } == true
                if (mutableReceiver) {
                    val helper = if (op == "+=") "plusAssign" else "minusAssign"
                    "ktox::$helper($left, $right)"
                } else {
                    if (op == "+=" && leftIsString(e)) {
                        stringPlus(e, "+", left, right)?.let { "$left = $it" } ?: "$left $op $right"
                    } else {
                        collectionOperator(e, op.dropLast(1), left, right, expr)?.let { "$left = $it" }
                            ?: stringPlus(e, op.dropLast(1), left, right)?.let { "$left = $it" }
                            ?: "$left $op $right"
                    }
                }
            }

            "=", "*=", "/=", "%=" -> {
                "$left $op $right"
            }

            ".." -> {
                "ktox::range($left, $right)"
            }

            "..<" -> {
                "ktox::range_until($left, $right)"
            }

            "until" -> {
                "ktox::range_until($left, $right)"
            }

            "downTo" -> {
                "ktox::range_down_to($left, $right)"
            }

            "rangeTo" -> {
                "ktox::range($left, $right)"
            }

            "rangeUntil" -> {
                "ktox::range_until($left, $right)"
            }

            // A stepped range as a VALUE (core's STEPPED_RANGE_VALUE): the range carrying its step. A `for` over one
            // is the counted loop core decomposes.
            "step" -> {
                "ktox::range_step($left, $right)"
            }

            // The pair of the types Kotlin gave it, as `Pair(a, b)` is (CppExpressionTranspiler).
            "to" -> {
                expr.literalCppType(e)?.takeIf { it.startsWith("std::pair<") }?.let { "$it($left, $right)" } ?: "std::make_pair($left, $right)"
            }

            // A `contains` the PROGRAM declares (core's USER_CONTAINS) is that method on the object.
            "in" -> {
                if (e.getUserData(KtoxLoweringPass.COMPARABLE_RANGE_CHECK) == true) {
                    // A range of Comparables that are not numbers: ClosedRange.contains by compareValues (ktox::inRange).
                    val range = e.right as KtBinaryExpression
                    "ktox::inRange(${context.expressionTranspiler.asExpression(range.left, context)}, $left, ${context.expressionTranspiler.asExpression(range.right, context)})"
                } else if (e.getUserData(KtoxLoweringPass.USER_CONTAINS) == true) {
                    "$right${if (expr.exprIsPointer(e.right)) "->" else "."}contains($left)"
                } else {
                    "ktox::contains($right, $left)"
                }
            }

            "!in" -> {
                if (e.getUserData(KtoxLoweringPass.COMPARABLE_RANGE_CHECK) == true) {
                    val range = e.right as KtBinaryExpression
                    "!ktox::inRange(${context.expressionTranspiler.asExpression(range.left, context)}, $left, ${context.expressionTranspiler.asExpression(range.right, context)})"
                } else if (e.getUserData(KtoxLoweringPass.USER_CONTAINS) == true) {
                    "!$right${if (expr.exprIsPointer(e.right)) "->" else "."}contains($left)"
                } else {
                    "!ktox::contains($right, $left)"
                }
            }

            // A call, so it binds as Kotlin's named infix does (tighter than `==`; C++'s `&` binds looser - `x and 1 == 1`
            // is `(x & 1) == 1` in Kotlin), and two Booleans answer a Boolean where C++'s operator answers an int.
            "and" -> {
                "ktox::infixAnd($left, $right)"
            }

            "or" -> {
                "ktox::infixOr($left, $right)"
            }

            "xor" -> {
                "ktox::infixXor($left, $right)"
            }

            // Kotlin's Int shifts use the count's low five bits and shift 32 bits: `1 shl 31` is Int.MIN_VALUE,
            // `-1 ushr 28` is 15. C++'s `<<` on a signed int overflows into undefined behaviour, a count of 32 or
            // more is undefined, and a 64-bit unsigned shift of -1 answered a number no Int holds. A LONG's (core's
            // LONG_BITWISE) shifts its 64 bits by the count's low six.
            "shl" -> {
                if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LONG_BITWISE) != null) "ktox::shl64($left, $right)" else "ktox::shl32($left, $right)"
            }

            "shr" -> {
                if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LONG_BITWISE) != null) "ktox::shr64($left, $right)" else "ktox::shr32($left, $right)"
            }

            "ushr" -> {
                if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LONG_BITWISE) != null) "ktox::ushr64($left, $right)" else "ktox::ushr32($left, $right)"
            }

            "?:" -> {
                // A left that is never null (core's ELVIS_LEFT_NEVER_NULL) is the whole: it holds no optional to ask, and
                // the right never runs. `other() ?: mutableMapOf()` asked a LinkedMap for has_value().
                if (e.getUserData(KtoxLoweringPass.ELVIS_LEFT_NEVER_NULL) == true) return left
                // A JUMP on the right (`?: return`/`continue`/`break`) is a statement, and has no place inside
                // `value_or(…)`. Core lifts one into a statement wherever that keeps its meaning; one still here sits
                // where it runs only sometimes (a safe call's argument, the right of `&&`), and `value_or(return …)`
                // does not compile. Refused at transpile time, as lua refuses it.
                val rhs = e.right
                if (rhs is org.jetbrains.kotlin.psi.KtReturnExpression ||
                    rhs is org.jetbrains.kotlin.psi.KtContinueExpression ||
                    rhs is org.jetbrains.kotlin.psi.KtBreakExpression
                ) {
                    throw com.isycat.ktox.core.KtoxUnsupportedException(
                        "ktox-cpp: an elvis whose right side is a `return`/`continue`/`break` is supported only where it " +
                            "can be a statement; here it runs only sometimes (a safe call's argument, or the right of " +
                            "`&&`/`||`/`?:`). Bind it first: `val v = x ?: return`, then use `v` " +
                            "(${e.containingKtFile.name}: ${e.text.take(120)}).",
                    )
                }
                // A `throw`, or a call that returns `Nothing`, is no value to hand `value_or`: the elvis failed to
                // compile wherever it sat in a value position (a function body, an argument, a template part, the
                // right of `&&`). It is evaluated where it stands instead, in a lambda that answers the value or runs
                // the right side, which never completes.
                if (rhs != null && rhs.isJumpExpression()) {
                    return "[&]() { auto&& __ktox_v = $left; if (!__ktox_v.has_value()) { $right; } return *__ktox_v; }()"
                }
                // A NULLABLE right side (core's ELVIS_NULLABLE_FALLBACK): the whole is nullable, and value_or cannot
                // take an optional - `a?.b ?: c?.d ?: 0` did not compile.
                if (e.getUserData(KtoxLoweringPass.ELVIS_NULLABLE_FALLBACK) == true) {
                    return "ktox::elvis($left, $right)"
                }
                // Kotlin types the whole as an Any (core's ELVIS_TO_ANY): both sides into the runtime's box, the right one
                // evaluated only when the left is null.
                if (e.getUserData(KtoxLoweringPass.ELVIS_TO_ANY) == true) {
                    return "[&]() -> ktox::Any { auto&& __ktox_e = $left; if (__ktox_e.has_value()) return ktox::Any(*__ktox_e); " +
                        "return ktox::Any($right); }()"
                }
                // A right side that calls anything (core's ELVIS_LAZY_FALLBACK) runs only when the left is null, as Kotlin
                // runs it: value_or evaluated it every time.
                if (e.getUserData(KtoxLoweringPass.ELVIS_LAZY_FALLBACK) == true) {
                    return "[&]() { auto&& __ktox_e = $left; return __ktox_e.has_value() ? *__ktox_e : $right; }()"
                }
                // A right side that is an enum's entry entering the elvis's type, an interface the enum implements
                // (core's ENUM_INTO_SUPERTYPE): the entry's face, a reference WIDER than the left's (`card ?: Suit.HEARTS`
                // is a Labelled), which value_or cannot narrow to the left's. The conditional takes both to the wider.
                if (e.right?.getUserData(KtoxLoweringPass.ENUM_INTO_SUPERTYPE) != null) {
                    return "[&]() { auto&& __ktox_e = $left; return __ktox_e.has_value() ? *__ktox_e : $right; }()"
                }
                // Elvis operator: a ?: b → value_or() for std::optional (the C++ representation
                // of Kotlin nullable types). Non-optional pointer handling is not implemented.
                "$left.value_or($right)"
            }

            // `a union b` / `intersect` / `subtract`. The DOT form routes in CppExpressionTranspiler; the INFIX
            // spelling of the same call fell through to the top-level-infix fallback below as `union(a, b)` — and
            // `union` is a C++ KEYWORD, so that emission did not even parse. All three answer a deduped SET.
            in KotlinMetadata.SET_ALGEBRA_FUNCTIONS -> {
                val helper = "set" + op.replaceFirstChar { it.uppercaseChar() }
                "ktox::$helper($left, $right)"
            }

            else -> {
                // For alphabetic operators: check if this is a user-defined infix function.
                // Non-alphabetic operators not in the explicit cases above fall through to
                // standard infix notation to avoid invalid C++ function-call syntax.
                if (op.any { it.isLetter() || it == '_' }) {
                    val fileTranspiler = expr.fileTranspilerRef
                    val operatorOverloadClasses = fileTranspiler.operatorOverloadClasses
                    val varType =
                        when (val lhs = e.left) {
                            is KtNameReferenceExpression -> {
                                lhs.resolveLocalVariableType(
                                    lhs.getReferencedName(),
                                )
                            }

                            is KtThisExpression -> {
                                "this"
                            }

                            else -> {
                                null
                            }
                        }
                    if (varType != null && op in (operatorOverloadClasses[varType] ?: emptySet())) {
                        // User-defined infix member function: a infixFn b → a.infixFn(b)
                        // (through the reference when the lhs classifies as one).
                        val sep = if (expr.fileTranspilerRef.typeModel.isPointer(varType)) "->" else "."
                        "$left$sep$op($right)"
                    } else {
                        // Top-level infix function: a infixFn b → infixFn(a, b)
                        "$op($left, $right)"
                    }
                } else {
                    // Unknown symbol operator → standard infix notation
                    "$left $op $right"
                }
            }
        }
    }

    /**
     * True when a `==`/`!=` should route through ktox::eq/neq: an operand POSITIVELY classifies
     * as a reference and neither side is the null LITERAL (null comparisons keep the optional
     * shape's native `== std::nullopt`, which is already null-identity).
     */
    private fun referenceComparison(
        e: KtBinaryExpression,
        expr: CppExpressionTranspiler,
    ): Boolean {
        if (e.left?.text == "null" || e.right?.text == "null") return false
        return expr.exprIsPointerish(e.left) || expr.exprIsPointerish(e.right)
    }

    /**
     * Renders `+`/`-` when an operand is a List or a Map, or null when neither is — leaving
     * numeric and string operands (where C++ `+` already means the right thing) alone.
     *
     * The List helpers are overloaded in ktox-lib.hpp on container-vs-element, so the emitted
     * call is the same either way and C++ partial ordering picks the right one. Maps need a
     * distinct helper name because a map's `+` replaces the value of a key the map already
     * holds, and its `-` takes a key.
     */
    private fun collectionOperator(
        e: KtBinaryExpression,
        op: String,
        left: String,
        right: String,
        expr: CppExpressionTranspiler,
    ): String? {
        val leftIsMap = e.left.isMapConstructor || e.left?.resolvesToMapType() == true
        // The overload the frontend bound, where core says (OPERATOR_OPERAND): `xs + setOf(3)` adds three ELEMENTS,
        // `listOfSets + setOf(3)` adds ONE, the set - whatever the C++ types of the two look like. The helpers below
        // chose by those types, and took a set handed to a list's `+` for one element of the list's own type.
        // Where Kotlin WIDENED the element type (core's OPERATOR_RESULT_TYPE: `listOf(setOf(1)) + setOf(3)` is a
        // List<Any>), the answer is built as that type.
        if (!leftIsMap) {
            val widened = e.getUserData(KtoxLoweringPass.OPERATOR_RESULT_TYPE)?.let { "As<${expr.fileTranspilerRef.mapType(it)}>" } ?: ""
            when (e.getUserData(KtoxLoweringPass.OPERATOR_OPERAND)) {
                "elements" -> return "ktox::${if (op == "+") "plusAll" else "minusAll"}$widened($left, $right)"
                "element" -> return "ktox::${if (op == "+") "plusElement" else "minusElement"}$widened($left, $right)"
            }
        }
        val leftIsList = e.left.isListConstructor || e.left?.resolvesToListType() == true
        // A Set held in a value: without this `s + x` stayed a raw `+` on a ktox::LinkedSet. The list helpers append
        // through push_back, which a LinkedSet dedupes, so the answer stays a set.
        val leftIsSet = e.left?.resolvesToSetType() == true
        val rightIsList = e.right.isListConstructor || e.right?.resolvesToListType() == true
        if (!leftIsMap && !leftIsList && !leftIsSet && !rightIsList) return null

        val helper =
            when {
                leftIsMap && op == "+" -> "mapPlus"
                leftIsMap -> "mapMinus"
                op == "+" -> "plus"
                else -> "minus"
            }
        return "ktox::$helper($left, $right)"
    }

    /** Whether the frontend typed [e]'s left operand a String, nullable or not. */
    private fun leftIsString(e: KtBinaryExpression): Boolean =
        e.left?.let { KtoxAnalysis.typeFqnOf(it) }?.trimEnd('?') == "kotlin.String"

    /**
     * Kotlin's `String.plus(Any?)`: the right operand joins as its string, whatever its type. A raw `+` added an Int
     * or a Char to the literal's POINTER (`"v=" + 3` answered ""), `+=` appended the character with that code, and
     * two literals did not compile. Two String values, not both literals, keep the native `+`.
     */
    private fun stringPlus(
        e: KtBinaryExpression,
        op: String,
        left: String,
        right: String,
    ): String? {
        if (op != "+") return null
        val leftType = e.left?.let { KtoxAnalysis.typeFqnOf(it) } ?: return null
        if (leftType.trimEnd('?') != "kotlin.String") return null
        val rightType = e.right?.let { KtoxAnalysis.typeFqnOf(it) }
        val bothLiterals = e.left is KtStringTemplateExpression && e.right is KtStringTemplateExpression
        if (leftType == "kotlin.String" && rightType == "kotlin.String" && !bothLiterals) return null
        return "ktox::toString($left) + ktox::toString($right)"
    }
}
