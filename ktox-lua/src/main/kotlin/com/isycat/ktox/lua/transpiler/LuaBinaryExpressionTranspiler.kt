package com.isycat.ktox.lua.transpiler

import com.isycat.ktox.core.KtoxLoweringPass
import com.isycat.ktox.core.KotlinInfix
import com.isycat.ktox.core.KotlinMetadata
import com.isycat.ktox.core.KtBinaryExpressionTranspiler
import com.isycat.ktox.core.KtExpressionTranspiler
import com.isycat.ktox.core.TranspilerContext
import com.isycat.ktox.core.asMemberPropertyAssignment
import com.isycat.ktox.core.isListConstructor
import com.isycat.ktox.core.isMapConstructor
import com.isycat.ktox.core.resolvesToCollectionType
import com.isycat.ktox.core.resolvesToListType
import com.isycat.ktox.core.resolvesToSequenceType
import com.isycat.ktox.core.resolvesToMapType
import com.isycat.ktox.core.resolvesToMutableListType
import com.isycat.ktox.core.resolvesToMutableMapType
import com.isycat.ktox.core.resolvesToMutableSetType
import com.isycat.ktox.core.resolvesToSetType
import com.isycat.ktox.core.declaredNativeName
import com.isycat.ktox.core.resolveArrayReceiverType
import com.isycat.ktox.core.resolveLocalVariableType
import com.isycat.ktox.core.operatorNativeName
import com.isycat.ktox.core.sourceCalleeName
import com.isycat.ktox.core.collectionEqualityHelper
import com.isycat.ktox.core.comparesCollections
import com.isycat.ktox.core.structuralEqualityClassName
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtBinaryExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtThisExpression

/**
 * Lua-specific implementation for transpiling Kotlin binary expressions.
 * Handles arithmetic, comparison, logical, assignment, and custom operators.
 */
class LuaBinaryExpressionTranspiler : KtBinaryExpressionTranspiler {
    /**
     * Entry point for transpiling a binary expression as a statement.
     * Example: `a = b` -> `a = b`
     */
    override fun transpile(
        element: KtBinaryExpression,
        context: TranspilerContext,
    ) {
        context.writer.line(asExpression(element, context))
    }

    /**
     * Transpiles a binary expression and returns its Lua representation.
     * Example: `a + b` -> `a + b`
     */
    override fun asExpression(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String = roundedStore(e, renderBinary(e, context), context)

    /**
     * A compound assignment storing a Kotlin **Float** rounds the value it stores, since a lua number is a double and
     * Kotlin's Float rounds after every operation ([com.isycat.ktox.core.KtoxLoweringPass.FLOAT_PRECISION]).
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
        if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.FLOAT_PRECISION) == null) return rendered
        if (e.operationToken !in KtTokens.ALL_ASSIGNMENTS) return rendered
        val store = "${context.expressionTranspiler.asExpression(e.left, context)} = "
        if (!rendered.startsWith(store)) return rendered
        return store + "ktox_fround(" + rendered.removePrefix(store) + ")"
    }

    private fun renderBinary(
        e: KtBinaryExpression,
        context: TranspilerContext,
    ): String {
        val expressionTranspiler = context.expressionTranspiler
        // The comparer a map's keys, and a collection's elements, are compared by, as a helper's trailing argument:
        // empty where they compare as they are.
        val keyEqOf = { of: org.jetbrains.kotlin.psi.KtExpression? ->
            keyComparerExpression(of, expressionTranspiler.resolution())?.let { ", $it" } ?: ""
        }
        val elementEqOf = { of: org.jetbrains.kotlin.psi.KtExpression? ->
            elementComparerExpression(of, expressionTranspiler.resolution())?.let { ", $it" } ?: ""
        }
        val luaTranspiler = expressionTranspiler as? LuaExpressionTranspiler
        val operatorOverloadClasses = luaTranspiler?.operatorOverloadClasses ?: emptyMap()
        val primitiveExtensionFunctions = luaTranspiler?.primitiveExtensionFunctions ?: emptyMap()
        val luaVersion = luaTranspiler?.fileTranspiler?.luaVersion ?: LuaVersion.LUA_5_1

        // Handle set operator overload if this is an assignment to an array access
        if (e.operationToken == KtTokens.EQ) {
            val leftExpr = e.left
            if (leftExpr is KtArrayAccessExpression) {
                val arrayExpr = leftExpr.arrayExpression
                val ownerClass = expressionTranspiler.getOwnerClass()
                val resolvedVarType = leftExpr.resolveArrayReceiverType(ownerClass)

                // Indexed store on a SINGLETON OBJECT declaring `operator fun set` (#160):
                // route through the operator with the DEF-side separator — a raw bracket
                // write lands on the object's own table while get/set read a backing field.
                expressionTranspiler.objectIndexOperatorTarget(arrayExpr, "set")?.let { obj ->
                    val sep = if (obj.superTypeListEntries.isEmpty()) "." else ":"
                    val indices =
                        leftExpr.indexExpressions.joinToString(", ") {
                            expressionTranspiler.asExpression(it, context)
                        }
                    val right = expressionTranspiler.asExpression(e.right, context)
                    return "${obj.name}${sep}set($indices, $right)"
                }

                if (resolvedVarType != null &&
                    "set" in (
                        operatorOverloadClasses[resolvedVarType]
                            ?: emptySet()
                    )
                ) {
                    val arr = expressionTranspiler.asExpression(arrayExpr, context)
                    val indices =
                        leftExpr.indexExpressions.joinToString(", ") {
                            expressionTranspiler.asExpression(
                                it,
                                context,
                            )
                        }
                    val right = expressionTranspiler.asExpression(e.right, context)
                    return "$arr:set($indices, $right)"
                }

                // An indexed WRITE on a map whose KEY compares structurally must land on the
                // EXISTING key: the raw bracket write is identity, so `m[P(1)] = 2` after
                // `m[P(1)] = 1` grew the map to two entries, both unreadable through `m[P(1)]`.
                if (leftExpr.indexExpressions.size == 1) {
                    keyComparerExpression(arrayExpr, expressionTranspiler.resolution())?.let { eq ->
                        val arr = expressionTranspiler.asExpression(arrayExpr, context)
                        val index = expressionTranspiler.asExpression(leftExpr.indexExpressions[0], context)
                        val right = expressionTranspiler.asExpression(e.right, context)
                        return "ktox_put($arr, $index, $right, $eq)"
                    }
                }
            }
        }

        val left = expressionTranspiler.asExpression(e.left, context)
        val right = expressionTranspiler.asExpression(e.right, context)

        val op =
            when (e.operationToken) {
                KtTokens.PLUS -> {
                    charArithmetic(e, context)?.let { return it }
                    // A collection's `+` is the collection's, whatever it adds: `names + name` adds a String to a
                    // list, and read as a concatenation it joined the list's text to the name.
                    collectionOperatorByOverload(e, left, right, keyEqOf, elementEqOf)?.let { return it }
                    // Kotlin uses `+` for both numeric addition and string concatenation, but
                    // Lua uses `..` for concatenation.  An operand is a string concatenation when
                    // it *produces* a String — not only a literal/template, but also a nested
                    // `+` whose chain contains a String (e.g. `("a" + n) + m`), a `.toString()`
                    // call, or a String-typed variable.  Checking the produced type (rather than
                    // just the literal syntactic form) keeps long concat chains from emitting a
                    // stray `+` that Lua would treat as arithmetic on a string.
                    val lt = luaTranspiler
                    if (lt != null && (lt.producesString(e.left) || lt.producesString(e.right))) {
                        // Lua `..` takes strings and numbers only — any other operand (a Boolean
                        // crashed live) rides through ktox_tostring.
                        return "${lt.concatOperand(e.left, left)} .. ${lt.concatOperand(e.right, right)}"
                    }
                    // Handle collection/map addition via ktox helpers. Both the syntactic
                    // constructor shapes (listOf(...) + x) and TYPE-resolved operands
                    // (playerUnits + opponentUnits on List-typed properties) must route here —
                    // a raw `+` on tables is a Lua arithmetic error (#79).
                    when {
                        // `seqA + seqB` — the `+` token was never routed to the sequence plus, so it
                        // emitted a raw arithmetic `+` on two tables: "attempt to perform arithmetic
                        // __add on table and table" (in JS the same expression STRINGIFIES both
                        // operands and answers a 30-character array of "[object Object]"). Each
                        // operand renders once.
                        e.left != null &&
                            (isInSequenceChain(e.left!!) || e.left?.resolvesToSequenceType() == true) -> {
                            return "ktox_plusSequence($left, $right)"
                        }

                        e.left.isMapConstructor || e.left?.resolvesToMapType() == true -> {
                            // `map + Iterable<Pair>` is a THIRD overload, and only the transpiler
                            // can tell it from `map + Pair`: ktox_mapPlus tests `#m2 > 0` and so
                            // read ANY array-shaped operand as a single Pair, turning a list of two
                            // pairs into one entry keyed by the TABLE `{"y", 8}`. At runtime a Pair
                            // and a list of Pairs are indistinguishable, so the discriminator has to
                            // come from the operand's TYPE here (pocket2 KTOX-ISSUES #202's shape,
                            // map edition).
                            val keyEq = keyEqOf(e.left)
                            if (e.right.isRightOperandPairCollection()) {
                                return "ktox_mapPlusPairs($left, $right$keyEq)"
                            }
                            return "ktox_mapPlus($left, $right$keyEq)"
                        }

                        // `Set + x` keeps SET semantics: both overloads answer a deduped Set in
                        // Kotlin, and the list-face concat below answered `(setOf(1) + 1).size`
                        // as 2. Checked BEFORE the list leg — LIST_CONSTRUCTORS contains the set
                        // factories, so `setOf(...) + x` used to take the concat route.
                        e.left?.resolvesToSetType() == true -> {
                            val eq = elementEqOf(e.left)
                            val rightIsCollection =
                                e.right.isListConstructor || e.right?.resolvesToCollectionType() == true
                            return if (rightIsCollection) {
                                "ktox_union($left, $right$eq)"
                            } else {
                                "ktox_plusUnique($left, $right$eq)"
                            }
                        }

                        e.left.isListConstructor || e.right.isListConstructor ||
                            e.left?.resolvesToListType() == true ||
                            e.right?.resolvesToListType() == true -> {
                            // `List + element` is a DIFFERENT overload from `List + List`, and
                            // only the transpiler can tell them apart: at runtime an element is
                            // usually a table too (an engine handle, an instance), so the lib
                            // read one as a map and merged it — appending nothing at all, with
                            // no error anywhere (pocket2 KTOX-ISSUES #202).
                            val rightIsCollection =
                                e.right.isListConstructor || e.right.isMapConstructor ||
                                    e.right?.resolvesToCollectionType() == true
                            if (!rightIsCollection && e.left?.resolvesToListType() == true) {
                                return "ktox_listAppend($left, $right)"
                            }
                            return "ktox_plus($left, $right)"
                        }
                    }
                    "+"
                }

                KtTokens.MINUS -> {
                    charArithmetic(e, context)?.let { return it }
                    collectionOperatorByOverload(e, left, right, keyEqOf, elementEqOf)?.let { return it }
                    // `map - Iterable<K>` needs the keyed-drop helper: ktox_minus's map branch
                    // compares `k ~= elem` with elem a TABLE, so nothing ever matched and the whole
                    // map came back as a "filtered" copy. The scalar `map - key` form stays.
                    if ((e.left.isMapConstructor || e.left?.resolvesToMapType() == true) &&
                        e.right?.resolvesToCollectionType() == true
                    ) {
                        return "ktox_mapMinus($left, $right${keyEqOf(e.left)})"
                    }
                    // `list - Iterable` is a different overload from `list - element`, told apart
                    // the same way `+` tells its two apart and for the same reason: ktox_minus
                    // compares each element against the TABLE, nothing ever matches, and the
                    // receiver comes back whole as a "filtered" copy.
                    // A SET-typed left takes the same legs: `Set - x` answers a Set minus the
                    // element(s), which the list helpers already produce (the receiver holds no
                    // duplicates to begin with).
                    if ((
                            e.left.isListConstructor || e.left?.resolvesToListType() == true ||
                                e.left?.resolvesToSetType() == true
                        ) &&
                        (
                            e.right.isListConstructor ||
                                e.right?.resolvesToCollectionType() == true
                        )
                    ) {
                        return "ktox_minusAll($left, $right${elementEqOf(e.left)})"
                    }
                    if (e.left.isListConstructor || e.left.isMapConstructor ||
                        e.left?.resolvesToListType() == true || e.left?.resolvesToMapType() == true ||
                        e.left?.resolvesToSetType() == true
                    ) {
                        // The comparer follows the container shape the way ktox_minus's own
                        // branches do: the KEY comparer for a map, the ELEMENT one for a list/set.
                        val resolution = expressionTranspiler.resolution()
                        val eq =
                            keyComparerExpression(e.left, resolution)
                                ?: elementComparerExpression(e.left, resolution)
                        return eq?.let { "ktox_minus($left, $right, $it)" } ?: "ktox_minus($left, $right)"
                    }
                    "-"
                }

                KtTokens.MUL -> {
                    // An Int product wraps at 32 bits, and its exact value can exceed what a double holds, so it is
                    // multiplied in halves rather than wrapped after the fact (core's INT_ARITHMETIC).
                    if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INT_ARITHMETIC) == "mul") {
                        return "ktox_imul($left, $right)"
                    }
                    "*"
                }

                KtTokens.DIV -> {
                    // Kotlin integer division truncates toward zero; Lua's `/` is always floating-point.
                    // When both operands are statically integer-typed, lower to ktox_idiv (truncating).
                    if (expressionTranspiler.producesInteger(e.left) &&
                        expressionTranspiler.producesInteger(e.right)
                    ) {
                        return wrappedInt(e, "ktox_idiv($left, $right)")
                    }
                    "/"
                }

                KtTokens.PERC -> {
                    // Lua's `%` is FLOORED — the result takes the DIVISOR's sign. Kotlin's `%`/`rem` is
                    // TRUNCATED — it takes the DIVIDEND's sign. `-7 % 3` is 2 in lua and -1 in Kotlin;
                    // `7 % -3` is -2 in lua and 1 in Kotlin. Lua's floored `%` is exactly Kotlin's
                    // `mod`, so the two were SWAPPED, and passing `%` through was silently wrong for
                    // every negative operand. This is the sibling of the [KtTokens.DIV] fix above,
                    // which `%` was left out of.
                    //
                    // Kotlin's Double `rem` is truncated too, so this routes UNCONDITIONALLY — there is
                    // no operand kind for which lua's `%` agrees with Kotlin on a negative operand. An
                    // INTEGER remainder has no negative zero: `-4 % 2` is 0, where fmod answers -0, which
                    // LuaJIT prints as "-0".
                    if (expressionTranspiler.producesInteger(e.left) && expressionTranspiler.producesInteger(e.right)) {
                        return "ktox_irem($left, $right)"
                    }
                    return "ktox_rem($left, $right)"
                }

                KtTokens.EQEQ -> {
                    // Kotlin's `==` is `a?.equals(b)`, so for a data class or a class overriding
                    // equals it is STRUCTURAL — and a raw `==` on two tables is table IDENTITY, false
                    // for two distinct values Kotlin calls equal. The `__eq` metamethod is not enough:
                    // pocket2's wire snapshots are plain tables with no metatable, and under 5.1 `__eq`
                    // only fires when BOTH operands carry the same handler.
                    structuralEqualityComparer(e, expressionTranspiler)?.let {
                        return "$it($left, $right)"
                    }
                    // A COLLECTION's equality is its CONTENTS in Kotlin, and a lua `==` on two
                    // tables is identity — so every comparison of two separately-built lists, sets
                    // or maps answered false, silently.
                    if (e.comparesCollections()) return "${e.collectionEqualityHelper()}($left, $right)"
                    // Values whose type does not say what they are (core's EQUALITY_OF_ANY): the runtime asks them.
                    if (e.getUserData(KtoxLoweringPass.EQUALITY_OF_ANY) == true) return "ktox_anyEquals($left, $right)"
                    return comparison(left, "==", right)
                }

                // Kotlin's `===` is REFERENCE identity, and lua has a word for exactly that.
                // Unhandled, the operator fell through and emitted `===(a, b)` — not a wrong
                // answer but an unparseable chunk, so the whole module failed to load.
                KtTokens.EQEQEQ -> {
                    return "rawequal($left, $right)"
                }

                KtTokens.EXCLEQEQEQ -> {
                    return "not rawequal($left, $right)"
                }

                KtTokens.EXCLEQ -> {
                    structuralEqualityComparer(e, expressionTranspiler)?.let {
                        return "not $it($left, $right)"
                    }
                    if (e.comparesCollections()) return "not ${e.collectionEqualityHelper()}($left, $right)"
                    if (e.getUserData(KtoxLoweringPass.EQUALITY_OF_ANY) == true) return "not ktox_anyEquals($left, $right)"
                    return comparison(left, "~=", right)
                }

                KtTokens.LT -> {
                    return comparison(left, "<", right)
                }

                KtTokens.GT -> {
                    return comparison(left, ">", right)
                }

                KtTokens.LTEQ -> {
                    return comparison(left, "<=", right)
                }

                KtTokens.GTEQ -> {
                    return comparison(left, ">=", right)
                }

                KtTokens.ANDAND -> {
                    "and"
                }

                KtTokens.OROR -> {
                    "or"
                }

                KtTokens.EQ -> {
                    // Note: qualified-property assignments with a function setter are intercepted
                    // by the core's KtExpressionTranspiler.transpileBinary BEFORE this method is
                    // called, via the resolveQualifiedPropertyAccess / transpileQualifiedPropertyAssignment
                    // hooks implemented in LuaExpressionTranspiler. Only field-access assignments
                    // and bare member-property assignments (init blocks) reach here.

                    // Core utility: bare member property assignment (e.g. `name = "Potato"` in init
                    // block where `name` is a non-local member property of the owning class).
                    e.asMemberPropertyAssignment(expressionTranspiler.getOwnerClass())?.let { memberProp ->
                        val nativePropName = memberProp.declaredNativeName() ?: memberProp.name ?: left
                        return expressionTranspiler.transpileMemberPropertyAssignment(
                            nativePropName,
                            right,
                            context,
                        )
                    }
                    return "$left = $right"
                }

                KtTokens.PLUSEQ -> {
                    val methodName =
                        KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text]
                            ?: KotlinInfix.PLUS_ASSIGN
                    resolveCompoundAssignOverload(methodName, left, right, e.left, context, e)
                        ?.let { return it }
                    // A read-only collection is assigned what its `+` answers, by the overload the frontend bound.
                    collectionOperatorByOverload(e, left, right, keyEqOf, elementEqOf)?.let { return "$left = $it" }
                    // An Int's `+=` is a number's, wrapped at 32 bits - AFTER the overload and setter resolution,
                    // which a property with an accessor of its own still goes through.
                    wrappedIntStore(e, left, right)?.let { return it }
                    val rhs = e.right
                    val resolution = expressionTranspiler.resolution()
                    // The gated comparers, rendered as the helpers' optional trailing argument —
                    // empty for the common ungated call, so its emission stays byte-identical.
                    val keyEq = keyComparerExpression(e.left, resolution)?.let { ", $it" } ?: ""
                    val elementEq = elementComparerExpression(e.left, resolution)?.let { ", $it" } ?: ""
                    return when {
                        // A MUTABLE map's `+=` is `put` — IN PLACE. The rebinding form below is
                        // correct only for a read-only `var m: Map<K, V>`, where Kotlin really does
                        // resolve `m = m + pair`; on a MutableMap reached through a parameter, a
                        // field or a closure the rebind meant the write vanished entirely.
                        e.left?.resolvesToMutableMapType() == true -> {
                            when {
                                rhs.isMapConstructor || rhs?.resolvesToMapType() == true ->
                                    "ktox_putAll($left, $right$keyEq)"
                                rhs.isRightOperandPairCollection() -> "ktox_putAllPairs($left, $right$keyEq)"
                                else -> "ktox_putPair($left, $right$keyEq)"
                            }
                        }

                        // A MUTABLE collection's `+=` is `add`/`addAll`, likewise in place.
                        // The SET face dedupes on both spellings: the blind list append
                        // double-inserted even scalars (Kotlin's Set.addAll never does).
                        e.left?.resolvesToMutableSetType() == true -> {
                            if (rhs != null && rhs.resolvesToCollectionType()) {
                                "ktox_addAllUnique($left, $right$elementEq)"
                            } else {
                                "ktox_addUnique($left, $right$elementEq)"
                            }
                        }

                        rhs is KtBinaryExpression && rhs.operationReference.text == KotlinInfix.TO -> {
                            "$left = ktox_mapPlus($left, $right$keyEq)"
                        }

                        rhs.isMapConstructor -> {
                            "$left = ktox_mapPlus($left, $right$keyEq)"
                        }

                        // A read-only Set var rebinds, and `s = s + xs` is Kotlin's Set.plus —
                        // deduped. Ordered before the list-constructor RHS leg, which would
                        // concat.
                        e.left?.resolvesToSetType() == true -> {
                            if (rhs.isListConstructor || rhs?.resolvesToCollectionType() == true) {
                                "$left = ktox_union($left, $right$elementEq)"
                            } else {
                                "$left = ktox_plusUnique($left, $right$elementEq)"
                            }
                        }

                        rhs.isListConstructor -> {
                            "$left = ktox_plus($left, $right)"
                        }

                        // A MUTABLE list's `+=` is `add`/`addAll` and its `-=` is `remove`, IN PLACE, as the map
                        // and set faces above are. The rebinding legs below answer a table ktox_listAppend and
                        // ktox_plus COPY, so the write reached the name it was written on and no other: a list held
                        // by a second name, a field or the caller behind a MutableList parameter never saw it.
                        e.left?.resolvesToMutableListType() == true -> {
                            if (rhs != null && rhs.resolvesToCollectionType()) {
                                "ktox_addAll($left, $right)"
                            } else {
                                "ktox_add($left, $right)"
                            }
                        }

                        // Statically-typed LIST receiver: classify element-append vs concat at
                        // COMPILE time. The runtime kind-sniffing helper MAP-MERGED a
                        // class-instance element into an EMPTY list - `battles += battle`
                        // merged the battle's FIELDS and the list stayed size 0 (#168).
                        e.left?.resolvesToListType() == true -> {
                            if (rhs != null && rhs.resolvesToCollectionType()) {
                                "$left = ktox_plus($left, $right)"
                            } else {
                                "$left = ktox_listAppend($left, $right)"
                            }
                        }

                        e.left?.resolvesToMapType() == true -> {
                            "$left = ktox_mapPlus($left, $right$keyEq)"
                        }

                        else -> {
                            "$left = ktox_plusAssign($left, $right)"
                        }
                    }
                }

                KtTokens.MINUSEQ, KtTokens.MULTEQ, KtTokens.DIVEQ, KtTokens.PERCEQ -> {
                    val methodName = KotlinMetadata.COMPOUND_ASSIGN_MAP[e.operationReference.text]
                    if (methodName != null) {
                        resolveCompoundAssignOverload(methodName, left, right, e.left, context, e)
                            ?.let { return it }
                    }
                    if (e.operationToken == KtTokens.MINUSEQ) {
                        collectionOperatorByOverload(e, left, right, keyEqOf, elementEqOf)?.let { return "$left = $it" }
                    }
                    // A MUTABLE map's/set's `-=` is `remove` — IN PLACE, same as `+=` above. The
                    // rebinding form is correct only for a read-only `var`, where Kotlin resolves
                    // `m = m - key`; through a parameter or a field the rebind lost the write.
                    if (e.operationToken == KtTokens.MINUSEQ) {
                        val resolution = expressionTranspiler.resolution()
                        if (e.left?.resolvesToMutableMapType() == true) {
                            val keyEq = keyComparerExpression(e.left, resolution)?.let { ", $it" } ?: ""
                            return if (e.right?.resolvesToCollectionType() == true) {
                                "ktox_removeKeys($left, $right$keyEq)"
                            } else {
                                "ktox_removeKey($left, $right$keyEq)"
                            }
                        }
                        if (e.left?.resolvesToMutableSetType() == true) {
                            val eq = elementComparerExpression(e.left, resolution)?.let { ", $it" } ?: ""
                            return "ktox_remove($left, $right$eq)"
                        }
                        // A MUTABLE list's `-=` removes IN PLACE too, as its `+=` adds: the rebinding form below
                        // answers a table ktox_minus COPIES, so the removal reached the name it was written on and
                        // no other. A collection on the right drops every element it names, as Kotlin's does.
                        if (e.left?.resolvesToMutableListType() == true) {
                            val eq = elementComparerExpression(e.left, resolution)?.let { ", $it" } ?: ""
                            return if (e.right?.resolvesToCollectionType() == true) {
                                "ktox_removeAll($left, $right$eq)"
                            } else {
                                "ktox_remove($left, $right$eq)"
                            }
                        }
                    }
                    wrappedIntStore(e, left, right)?.let { return it }
                    return when (e.operationToken) {
                        KtTokens.MINUSEQ -> "$left = ktox_minusAssign($left, $right)"
                        KtTokens.MULTEQ -> "$left = $left * $right"
                        KtTokens.DIVEQ ->
                            if (expressionTranspiler.producesInteger(e.left) &&
                                expressionTranspiler.producesInteger(e.right)
                            ) {
                                "$left = ktox_idiv($left, $right)"
                            } else {
                                "$left = $left / $right"
                            }
                        // Same truncated-vs-floored divergence as the bare `%` above, and the same integer remainder.
                        KtTokens.PERCEQ ->
                            if (expressionTranspiler.producesInteger(e.left) && expressionTranspiler.producesInteger(e.right)) {
                                "$left = ktox_irem($left, $right)"
                            } else {
                                "$left = ktox_rem($left, $right)"
                            }
                        else -> "$left = $left ${e.operationReference.text.removeSuffix("=")} $right"
                    }
                }

                KtTokens.RANGE, KtTokens.RANGE_UNTIL -> {
                    val methodName =
                        KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: KotlinInfix.RANGE_TO
                    resolveCompoundAssignOverload(methodName, left, right, e.left, context, e)
                        ?.let { return it }
                    // A CharRange (core's CHAR_ARITHMETIC "charRange"): two one-character strings the numeric
                    // helper cannot count between.
                    charArithmetic(e, context)?.let { return it }
                    // Expression-position ranges are Iterables: `(0..5).map {…}` must see ALL six
                    // elements. For-loop headers and `x in a..b` never reach here (dedicated
                    // lowerings), so a pair-literal `{lo, hi}` shape is always wrong in this arm.
                    return if (methodName ==
                        KotlinInfix.RANGE_TO
                    ) {
                        "ktox_range($left, $right)"
                    } else {
                        "ktox_rangeUntil($left, $right)"
                    }
                }

                KtTokens.ELVIS -> {
                    // A JUMP RHS (`x ?: return` / `?: continue` / `?: break`) reaching
                    // EXPRESSION position (an argument, a nested operand) has no lua
                    // rendering — `ktox_elvis(x, return)` is a syntax error the engine
                    // only reports at load. Reject at transpile time with the rewrite
                    // (statement-position jump-elvis has its own dedicated lowering).
                    val rhs = e.right
                    // (`?: throw X` stays supported here — a throw lowers to an `error(...)`
                    // CALL, which is expression-legal lua.)
                    if (rhs is org.jetbrains.kotlin.psi.KtReturnExpression ||
                        rhs is org.jetbrains.kotlin.psi.KtContinueExpression ||
                        rhs is org.jetbrains.kotlin.psi.KtBreakExpression
                    ) {
                        throw com.isycat.ktox.core.KtoxUnsupportedException(
                            "Elvis with a jump RHS (`?: return`/`continue`/`break`) is only supported in " +
                                "STATEMENT position; here it is nested inside an expression (an argument or " +
                                "operand), which has no Lua rendering. Bind it first: " +
                                "`val v = x ?: return` then use `v`. At: ${e.text.take(120)}",
                        )
                    }
                    // Kotlin's `?:` evaluates the RHS ONLY when the LHS is null. A plain
                    // `ktox_elvis(l, r)` call evaluates r EAGERLY (lua argument semantics) —
                    // fatal when r has side effects (`x ?: error("missing")` threw always).
                    // A side-effect-free RHS keeps the cheap eager call.
                    return if (e.right?.let { hasCallOrSideEffect(it) } == true) {
                        "ktox_elvis_lazy($left, function() return $right end)"
                    } else {
                        "ktox_elvis($left, $right)"
                    }
                }

                KtTokens.IN_KEYWORD, KtTokens.NOT_IN -> {
                    // A range of numbers or Chars written in place (core's RANGE_MEMBERSHIP): its two comparisons, the
                    // value a plain name or a constant.
                    e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.RANGE_MEMBERSHIP)?.let { kind ->
                        val range = org.jetbrains.kotlin.psi.KtPsiUtil.safeDeparenthesize(e.right!!) as KtBinaryExpression
                        val first = context.expressionTranspiler.asExpression(range.left, context)
                        val second = context.expressionTranspiler.asExpression(range.right, context)
                        val test =
                            when (kind) {
                                "until" -> "($left >= $first and $left < $second)"
                                "downTo" -> "($left <= $first and $left >= $second)"
                                else -> "($left >= $first and $left <= $second)"
                            }
                        return if (e.operationToken == KtTokens.NOT_IN) "not $test" else test
                    }
                    // A range of Comparables that are not numbers (core's COMPARABLE_RANGE_CHECK): ClosedRange.contains
                    // by compareTo, the value evaluated once.
                    if (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.COMPARABLE_RANGE_CHECK) == true) {
                        val range = e.right as KtBinaryExpression
                        val low = context.expressionTranspiler.asExpression(range.left, context)
                        val high = context.expressionTranspiler.asExpression(range.right, context)
                        val test = "ktox_inRange($low, $left, $high)"
                        return if (e.operationToken == KtTokens.NOT_IN) "not $test" else test
                    }
                    val methodName =
                        KotlinMetadata.BINARY_OPERATOR_MAP[e.operationReference.text] ?: KotlinInfix.CONTAINS
                    val overload = resolveCompoundAssignOverload(methodName, right, left, e.right, context, e)
                    if (overload != null) {
                        return if (e.operationToken == KtTokens.NOT_IN) "not $overload" else overload
                    }
                    return transpileInExpression(
                        left,
                        e.right,
                        negated = e.operationToken == KtTokens.NOT_IN,
                        expressionTranspiler,
                        context,
                    )
                }

                else -> {
                    // A named infix the frontend bound to a USER function is that function, whatever
                    // its name: `a or b` on a DSL row type is the extension (or the member), not the
                    // Lua `or` that silently answered the left operand (#241). Stdlib callees leave no
                    // stamp and take the operator arms below.
                    userInfixCall(e, left, right, luaTranspiler)?.let { return it }
                    // A Long's bitwise operation (core's LONG_BITWISE): on its two 32-bit words, in the runtime.
                    e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.LONG_BITWISE)?.let { return "ktox_long_$it($left, $right)" }
                    return when (val opText = e.operationReference.text) {
                        KotlinInfix.RANGE_UNTIL -> {
                            resolveCompoundAssignOverload(
                                KotlinInfix.RANGE_UNTIL,
                                left,
                                right,
                                e.left,
                                context,
                            )
                                ?: resolveCompoundAssignOverload(
                                    KotlinInfix.RANGE_UNTIL,
                                    left,
                                    right,
                                    e.right,
                                    context,
                                )
                                ?: "ktox_rangeUntil($left, $right)"
                        }

                        KotlinInfix.UNTIL -> {
                            "ktox_rangeUntil($left, $right)"
                        }

                        KotlinInfix.DOWN_TO -> {
                            "ktox_rangeDownTo($left, $right)"
                        }

                        // A stepped range as a VALUE (core's STEPPED_RANGE_VALUE): every step-th value of the
                        // range's array. A `for` over one is the counted loop core decomposes and never reaches
                        // here; this arm used to render `ktox_rangeUntil(0, n), 2`, a multiple-value expression
                        // that dropped the step, and the shape was then refused.
                        KotlinInfix.STEP -> {
                            "ktox_rangeStep($left, $right)"
                        }

                        KotlinInfix.TO -> {
                            // The runtime's own Pair: `==`, membership and the printed form are Kotlin's.
                            "ktox_pairOf($left, $right)"
                        }

                        KotlinInfix.XOR -> {
                            if (producesIntegerOperand(e, expressionTranspiler)) {
                                bitwise(left, right, "~", "bit.bxor", luaVersion)
                            } else {
                                // Boolean xor: `a ~= b` is version-independent.
                                "$left ~= $right"
                            }
                        }

                        KotlinInfix.AND -> {
                            if (producesIntegerOperand(e, expressionTranspiler)) {
                                bitwise(left, right, "&", "bit.band", luaVersion)
                            } else {
                                "$left and $right"
                            }
                        }

                        KotlinInfix.OR -> {
                            if (producesIntegerOperand(e, expressionTranspiler)) {
                                bitwise(left, right, "|", "bit.bor", luaVersion)
                            } else {
                                "$left or $right"
                            }
                        }

                        KotlinInfix.SHL -> {
                            bitwise(left, right, "<<", "bit.lshift", luaVersion)
                        }

                        KotlinInfix.SHR -> {
                            // Kotlin `shr` is an arithmetic (sign-propagating) shift.
                            bitwise(left, right, ">>", "bit.arshift", luaVersion)
                        }

                        KotlinInfix.USHR -> {
                            // Kotlin `ushr` is a logical (zero-fill) shift.
                            bitwise(left, right, ">>", "bit.rshift", luaVersion)
                        }

                        KotlinInfix.ZIP -> {
                            "ktox_zip($left, $right)"
                        }

                        KotlinInfix.MATCHES -> {
                            "ktox_matches($left, $right)"
                        }

                        // `a union b` / `intersect` / `subtract`. The DOT form already routed to the
                        // helper; the INFIX spelling of the same call fell through to raw text —
                        // `union(a, b)`, a nil global. All three answer a deduped SET, so
                        // `ktox_plus` would not do (it answers 4 elements where Kotlin answers 3).
                        in KotlinMetadata.SET_ALGEBRA_FUNCTIONS -> {
                            // The infix spelling carries the same element comparer the dot form
                            // gets through helperArgs.
                            elementComparerExpression(e.left, expressionTranspiler.resolution())
                                ?.let { "ktox_$opText($left, $right, $it)" }
                                ?: "ktox_$opText($left, $right)"
                        }

                        else -> {
                            // Check if this is a user-defined infix MEMBER function:
                            // `a infixFn b` should become `a:infixFn(b)` when `infixFn`
                            // is declared as a member of the receiver's class.
                            val varType =
                                when (e.left) {
                                    is KtNameReferenceExpression -> {
                                        (e.left as KtNameReferenceExpression).let {
                                            it.resolveLocalVariableType(it.getReferencedName())
                                        }
                                    }

                                    is KtThisExpression -> {
                                        "this"
                                    }

                                    else -> {
                                        null
                                    }
                                }
                            // The tree already carries the FINAL name (the lowering renames named
                            // infix callees); language-collected maps key on the SOURCE name (stamped).
                            val sourceOp = e.sourceCalleeName() ?: opText
                            if (varType != null &&
                                sourceOp in (operatorOverloadClasses[varType] ?: emptySet())
                            ) {
                                // Infix member method dispatch: a:method(b)
                                luaMethodCall(left, opText, right)
                            } else {
                                // Top-level infix function (possibly mapped to a Lua name)
                                // or unknown: fallback to free function call.
                                val nativeName = primitiveExtensionFunctions[sourceOp] ?: opText
                                "$nativeName($left, $right)"
                            }
                        }
                    }
                }
            }
        return wrappedInt(e, "$left $op $right")
    }

    /**
     * A collection's `+` or `-` (and the `+=` or `-=` that assigns what one answers) by the OVERLOAD the frontend bound,
     * which core names: the receiver it was declared on ([KtoxLoweringPass.OPERATOR_RECEIVER]) and the parameter its
     * operand went to ([KtoxLoweringPass.OPERATOR_OPERAND]). Each pair has the one helper that takes exactly that
     * receiver and that operand, and none of them asks a table what it is. Null where core said nothing, and for a
     * sequence, whose own rendering follows.
     */
    private fun collectionOperatorByOverload(
        e: KtBinaryExpression,
        left: String,
        right: String,
        keyEqOf: (org.jetbrains.kotlin.psi.KtExpression?) -> String,
        elementEqOf: (org.jetbrains.kotlin.psi.KtExpression?) -> String,
    ): String? {
        val receiver = e.getUserData(KtoxLoweringPass.OPERATOR_RECEIVER) ?: return null
        val operand = e.getUserData(KtoxLoweringPass.OPERATOR_OPERAND) ?: return null
        val adding = e.operationToken == KtTokens.PLUS || e.operationToken == KtTokens.PLUSEQ
        return when (receiver) {
            // The runtime's KtoxSequence has both, lazily; an element, an array or a sequence on the right.
            "Sequence" -> if (adding) "ktox_plusSequence($left, $right)" else "ktox_minusSequence($left, $right)"
            "Map" -> {
                val eq = keyEqOf(e.left)
                when (operand) {
                    "pair" -> "ktox_mapPlusPair($left, $right$eq)"
                    "pairs" -> "ktox_mapPlusPairs($left, $right$eq)"
                    "map" -> "ktox_mapPlusMap($left, $right$eq)"
                    "key" -> "ktox_mapMinusKey($left, $right$eq)"
                    "keys" -> "ktox_mapMinus($left, $right$eq)"
                    else -> null
                }
            }
            "Set" ->
                when {
                    adding && operand == "elements" -> "ktox_union($left, $right${elementEqOf(e.left)})"
                    adding && operand == "element" -> "ktox_plusUnique($left, $right${elementEqOf(e.left)})"
                    operand == "elements" -> "ktox_minusAll($left, $right${elementEqOf(e.left)})"
                    operand == "element" -> "ktox_minusElement($left, $right${elementEqOf(e.left)})"
                    else -> null
                }
            // A list, an array, and a collection read through Iterable or Collection: Kotlin answers a List.
            else ->
                when {
                    adding && operand == "elements" -> "ktox_plus($left, $right)"
                    adding && operand == "element" -> "ktox_listAppend($left, $right)"
                    operand == "elements" -> "ktox_minusAll($left, $right${elementEqOf(e.left)})"
                    operand == "element" -> "ktox_minusElement($left, $right${elementEqOf(e.left)})"
                    else -> null
                }
        }
    }

    /**
     * [rendered], the value of an Int operation, wrapped at 32 bits where core says the operation is an Int's
     * ([com.isycat.ktox.core.KtoxLoweringPass.INT_ARITHMETIC]). A multiplication never reaches here: it is rendered
     * as a product in halves at its own branch, which already answers an int32.
     */
    private fun wrappedInt(
        e: KtBinaryExpression,
        rendered: String,
    ): String =
        when (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INT_ARITHMETIC)) {
            "add", "sub", "div" -> "ktox_wrap32($rendered)"
            else -> rendered
        }

    /** The compound assignment of an Int, written out as the wrapped store it is - or null where it is not one. */
    private fun wrappedIntStore(
        e: KtBinaryExpression,
        left: String,
        right: String,
    ): String? =
        when (e.getUserData(com.isycat.ktox.core.KtoxLoweringPass.INT_ARITHMETIC)) {
            "add" -> "$left = ktox_wrap32($left + $right)"
            "sub" -> "$left = ktox_wrap32($left - $right)"
            "mul" -> "$left = ktox_imul($left, $right)"
            "div" -> "$left = ktox_wrap32(ktox_idiv($left, $right))"
            else -> null
        }

    /**
     * A named infix the frontend bound to a user function ([KtoxLoweringPass.RESOLVED_CALLEE]),
     * rendered as that call: a MEMBER as the method call (reserved-word names included), an
     * EXTENSION as the face its declaration emitted — the free name core already put on the
     * operation reference, the primitive-receiver free face plus the overload suffix core
     * stamped, or the candidate on the resolved receiver type. Null when nothing is stamped
     * (a stdlib operator) or the extension routes nowhere this emitter knows.
     */
    private fun userInfixCall(
        e: KtBinaryExpression,
        left: String,
        right: String,
        luaTranspiler: LuaExpressionTranspiler?,
    ): String? {
        val callee = e.getUserData(KtoxLoweringPass.RESOLVED_CALLEE) ?: return null
        val opText = e.operationReference.text
        if (!callee.isExtension) return luaMethodCall(left, opText, right)
        if (e.getUserData(KtoxLoweringPass.FREE_FUNCTION_CALL) == true) return "$opText($left, $right)"
        // A CLASSPATH extension's face is its descriptor's, whatever the maps below hold for the
        // name: left to them, a marker-free library's infix is the bare source name
        // (`says(wisp, "hello")`), a nil global.
        luaTranspiler?.classpathExtensionFace(e)?.let { return "$it($left, $right)" }
        val sourceOp = e.sourceCalleeName() ?: opText
        val suffix = e.getUserData(KtoxLoweringPass.CALL_EXTENSION_OVERLOAD_SUFFIX).orEmpty()
        luaTranspiler?.primitiveExtensionFunctions?.get(sourceOp)?.let { return "$it$suffix($left, $right)" }
        val base = e.getUserData(KtoxLoweringPass.CALL_EXTENSION_RECEIVER_BASE) ?: callee.receiverFqn?.substringAfterLast('.')
        val candidate =
            luaTranspiler
                ?.fileTranspiler
                ?.ambiguousExtensionFunctions
                ?.get(sourceOp)
                ?.filter { base != null && it.receiverBaseType == base }
                ?.distinct()
                ?.singleOrNull() ?: return null
        return if (candidate.isFreeFace) {
            "${candidate.emittedName}$suffix($left, $right)"
        } else {
            luaMethodCall(left, candidate.emittedName, right)
        }
    }

    /**
     * Renders a comparison, parenthesizing any operand that itself renders as a top-level
     * `and`/`or` chain (safe-call chains, inline-if forms: `guard and value or nil`). Lua's
     * comparison operators bind TIGHTER than `and`/`or`, so the unparenthesized
     * `chain or nil == nil` parses as `chain or (nil == nil)` — an always-true guard (#90).
     */
    private fun comparison(
        left: String,
        op: String,
        right: String,
    ): String = "${parenthesizeAndOrChain(left)} $op ${parenthesizeAndOrChain(right)}"

    /**
     * The name of the free comparer this `==`/`!=` must go through (`Row.__ktox_eq`), or null when
     * lua's own `==` is the whole answer. CORE decides — see
     * [com.isycat.ktox.core.structuralEqualityClassName]; this only names the emitted function.
     */
    private fun structuralEqualityComparer(
        e: KtBinaryExpression,
        expressionTranspiler: KtExpressionTranspiler,
    ): String? = e.structuralEqualityClassName(expressionTranspiler.resolution())?.let { "$it.__ktox_eq" }

    /**
     * Emit an integer bitwise operation honoring the target [LuaVersion]: a native operator
     * (e.g. `a & b`) for [LuaVersion.LUA_5_3], or the LuaJIT/LuaBitOp `bit` library function
     * (e.g. `bit.band(a, b)`) for [LuaVersion.LUA_5_1] — the latter being the only form that
     * loads under an embedded 5.1 runtime.
     */
    /**
     * Whether [expr] is or contains any CALL (function, constructor, qualified) — the
     * conservative "may have side effects" test that forces the lazy elvis form.
     */
    private fun hasCallOrSideEffect(expr: org.jetbrains.kotlin.psi.KtExpression): Boolean =
        expr is KtCallExpression ||
            org.jetbrains.kotlin.com.intellij.psi.util.PsiTreeUtil
                .findChildOfType(expr, KtCallExpression::class.java) != null

    private fun bitwise(
        left: String,
        right: String,
        op53: String,
        bitFn: String,
        version: LuaVersion,
    ): String =
        if (version == LuaVersion.LUA_5_3) {
            "$left $op53 $right"
        } else {
            "$bitFn($left, $right)"
        }

    /**
     * True when `and`/`or`/`xor` is the integer-bitwise overload rather than the Boolean logical one.
     * Kotlin defines these infix operators only on matching integer types (and on Boolean), so a single
     * integer-typed operand is enough to disambiguate — and [KtExpressionTranspiler.producesInteger]
     * classifies any expression (call result, qualified/const access, typed or inferred local), not just
     * bare name references, so `ability.behaviorFlags() and MASK` lowers correctly without a type hint.
     */
    private fun producesIntegerOperand(
        e: KtBinaryExpression,
        expressionTranspiler: KtExpressionTranspiler,
    ): Boolean = expressionTranspiler.producesInteger(e.left) || expressionTranspiler.producesInteger(e.right)

    /**
     * Checks whether [lhs] resolves to a class in operatorOverloadClasses that
     * defines `operator fun [methodName]`.
     */
    fun resolveCompoundAssignOverload(
        methodName: String,
        left: String,
        right: String,
        lhs: KtExpression?,
        context: TranspilerContext,
        bin: KtBinaryExpression? = null,
    ): String? {
        val operatorOverloadClasses =
            (
                context.getTranspiler(
                    KtExpressionTranspiler::class,
                ) as? LuaExpressionTranspiler
            )?.operatorOverloadClasses
                ?: emptyMap()
        if (operatorOverloadClasses.isEmpty()) return null
        val varType =
            if (lhs is KtNameReferenceExpression) {
                lhs.resolveLocalVariableType(lhs.getReferencedName())
            } else if (lhs is KtThisExpression) {
                "this"
            } else {
                null
            }
        if (varType == null) return null
        val ops = operatorOverloadClasses[varType] ?: emptySet()
        if (methodName !in ops) return null
        // The FINAL method name travels as a lowering stamp (token operators have no tree
        // identifier); un-renamed operators use the source method name.
        val nativeName = bin?.operatorNativeName() ?: methodName
        return "$left:$nativeName($right)"
    }

    /**
     * Emit a Lua range-membership check for Kotlin's `x in range` / `x !in range`.
     */
    private fun transpileInExpression(
        left: String,
        rangeExpression: KtExpression?,
        negated: Boolean,
        expressionTranspiler: KtExpressionTranspiler,
        context: TranspilerContext,
    ): String {
        if (rangeExpression == null) return "true"
        val check =
            transpileBoundedRangeCheck(left, rangeExpression, expressionTranspiler, context)
                ?: run {
                    // `x in xs` IS `xs.contains(x)`, gated the same way: a keyed comparer for a
                    // map range, an element comparer for a collection one, ktox_contains untouched
                    // otherwise (its third slot is the string face's ignoreCase).
                    val range = expressionTranspiler.asExpression(rangeExpression, context)
                    val resolution = expressionTranspiler.resolution()
                    keyComparerExpression(rangeExpression, resolution)
                        ?.let { "ktox_containsKey($range, $left, $it)" }
                        ?: elementComparerExpression(rangeExpression, resolution)
                            ?.let { "ktox_hasBy($range, $left, $it)" }
                        ?: "ktox_contains($range, $left)"
                }
        return if (negated) "not $check" else check
    }

    /**
     * If [rangeExpression] is a bounded range expression (`..`/`rangeTo`, `until`, `downTo`),
     * returns the Lua membership check string for [target].
     */
    private fun transpileBoundedRangeCheck(
        target: String,
        rangeExpression: KtExpression?,
        expressionTranspiler: KtExpressionTranspiler,
        context: TranspilerContext,
    ): String? {
        if (rangeExpression !is KtBinaryExpression) return null
        val opRef = rangeExpression.operationReference.text
        return when {
            rangeExpression.operationToken == KtTokens.RANGE ||
                rangeExpression.operationToken == KtTokens.RANGE_UNTIL ||
                opRef == KotlinInfix.RANGE_TO ||
                opRef == KotlinInfix.RANGE_UNTIL -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                if (rangeExpression.operationToken == KtTokens.RANGE_UNTIL ||
                    opRef == KotlinInfix.RANGE_UNTIL
                ) {
                    "($target >= $lo and $target < $hi)"
                } else {
                    "($target >= $lo and $target <= $hi)"
                }
            }

            opRef == KotlinInfix.UNTIL -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.left, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.right, context)
                "($target >= $lo and $target < $hi)"
            }

            opRef == KotlinInfix.DOWN_TO -> {
                val lo = expressionTranspiler.asExpression(rangeExpression.right, context)
                val hi = expressionTranspiler.asExpression(rangeExpression.left, context)
                "($target >= $lo and $target <= $hi)"
            }

            else -> {
                null
            }
        }
    }
}

/**
 * Whether the right operand of a map `+`/`+=` is a COLLECTION OF PAIRS rather than a single Pair.
 *
 * `map + Pair`, `map + Map` and `map + Iterable<Pair>` are three distinct Kotlin overloads that are
 * indistinguishable at runtime — a Pair and a list of Pairs are both `#t > 0` tables — so the
 * discriminator has to come from the operand's TYPE here. Without it `ktox_mapPlus`'s `#m2 > 0`
 * test read a list of two pairs as one entry keyed by the TABLE `{"y", 8}`, and the intended keys
 * were simply absent.
 */
private fun KtExpression?.isRightOperandPairCollection(): Boolean {
    if (this == null) return false
    // `k to v` IS the single-Pair form, whatever its type resolution says.
    if (this is KtBinaryExpression && operationReference.text == KotlinInfix.TO) return false
    if (isMapConstructor || resolvesToMapType()) return false
    return isListConstructor || resolvesToListType() || resolvesToSetType()
}

/**
 * A Char `+`/`-` rendered as the byte arithmetic it is, from core's own classification — see
 * [KtoxLoweringPass.CHAR_ARITHMETIC]. Null when this is not one.
 */
private fun charArithmetic(
    e: KtBinaryExpression,
    context: TranspilerContext,
): String? {
    val kind = e.getUserData(KtoxLoweringPass.CHAR_ARITHMETIC) ?: return null
    val transpiler = context.expressionTranspiler
    val left = e.left?.let { transpiler.asExpression(it, context) } ?: return null
    val right = e.right?.let { transpiler.asExpression(it, context) } ?: return null
    return "ktox_$kind($left, $right)"
}
