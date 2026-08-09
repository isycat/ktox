package com.isycat.ktox.core

import com.isycat.ktox.core.KotlinMetadata.KOTLIN_MATH_INT_EXTENSION_FUNCTIONS

/**
 * Kotlin infix and standard extension function names.
 */
object KotlinInfix {
    const val RANGE_UNTIL: String = "rangeUntil"
    const val RANGE_TO: String = "rangeTo"
    const val UNTIL: String = "until"
    const val DOWN_TO: String = "downTo"
    const val STEP: String = "step"
    const val TO: String = "to"
    const val XOR: String = "xor"
    const val AND: String = "and"
    const val OR: String = "or"
    const val SHL: String = "shl"
    const val SHR: String = "shr"
    const val USHR: String = "ushr"
    const val ZIP: String = "zip"
    const val MATCHES: String = "matches"

    const val CONTAINS: String = "contains"
    const val INVOKE: String = "invoke"
    const val EQUALS: String = "equals"
    const val PLUS_ASSIGN: String = "plusAssign"
    const val MINUS_ASSIGN: String = "minusAssign"
    const val TIMES_ASSIGN: String = "timesAssign"
    const val DIV_ASSIGN: String = "divAssign"
    const val REM_ASSIGN: String = "remAssign"
    const val ITERATOR: String = "iterator"
    const val NEXT: String = "next"
    const val HAS_NEXT: String = "hasNext"
    const val TO_STRING: String = "toString"
    const val HASH_CODE: String = "hashCode"
    const val COPY: String = "copy"
    const val UNARY_PLUS: String = "unaryPlus"
    const val UNARY_MINUS: String = "unaryMinus"
    const val INC: String = "inc"
    const val DEC: String = "dec"
    const val NOT: String = "not"
}

/**
 * Kotlin-specific constants and metadata that are independent of the target language.
 */
object KotlinMetadata {
    /** Kotlin scope functions. */
    val SCOPE_FUNCTIONS: Set<String> = setOf("also", "let", "takeIf", "takeUnless")

    /** Types that use bitwise operators for infix `and`, `or` */
    val BITWISE_AND_OR_TYPES = setOf("Int", "Long", "Short", "Byte")

    /**
     * All function names exported by [kotlin.math].
     *
     * These are mapped to `ktox_math.FUNCTION` when imported.  Note that some of
     * these (like `countOneBits`) are also in [KOTLIN_MATH_INT_EXTENSION_FUNCTIONS]
     * because they can be called as `receiver.fn()`.
     */
    val KOTLIN_MATH_FUNCTIONS: Set<String> =
        setOf(
            "abs",
            "ceil",
            "floor",
            "round",
            "roundToInt",
            "roundToLong",
            "truncate",
            "sqrt",
            "pow",
            "hypot",
            "sign",
            "max",
            "min",
            "exp",
            "expm1",
            "ln",
            "log",
            "log2",
            "log10",
            "ln1p",
            "sin",
            "cos",
            "tan",
            "asin",
            "acos",
            "atan",
            "atan2",
            "sinh",
            "cosh",
            "tanh",
            "asinh",
            "acosh",
            "atanh",
            "nextDown",
            "nextUp",
            "nextTowards",
            "ulp",
            "withSign",
            "IEEErem",
            "countOneBits",
            "countLeadingZeroBits",
            "countTrailingZeroBits",
            "takeHighestOneBit",
            "takeLowestOneBit",
            "rotateLeft",
            "rotateRight",
        )

    /**
     * Scalar `kotlin.comparisons.minOf`/`maxOf` (`minOf(a, b)`, `minOf(a, b, c)`, …) mapped to their
     * math min/max equivalent. These are auto-imported (no `import` directive to key off, unlike
     * [KOTLIN_MATH_FUNCTIONS]), so the top-level no-lambda form is mapped unconditionally to the
     * target language's variadic min/max (JS `Math.min`/`Math.max`, Lua `ktox_math.min`/`max`).
     * The collection forms (`iterable.minOf { selector }`) are receiver calls handled elsewhere.
     */
    val SCALAR_MINMAX_FUNCTIONS: Map<String, String> =
        mapOf("minOf" to "min", "maxOf" to "max")

    /**
     * `kotlin.ranges` numeric coercion *receiver* extensions (`x.coerceAtMost(hi)`, etc.), auto-imported
     * like [SCALAR_MINMAX_FUNCTIONS]. Mapped to the target's math min/max/clamp (JS `Math.*`, Lua
     * `ktox_math.*`). Value = the math op the receiver+args route to.
     */
    val COERCE_FUNCTIONS: Map<String, String> =
        mapOf("coerceAtMost" to "min", "coerceAtLeast" to "max", "coerceIn" to "clamp")

    /**
     * Maps Kotlin unary operator tokens to their method names.
     */
    val UNARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
            "++" to KotlinInfix.INC,
            "--" to KotlinInfix.DEC,
            "+" to KotlinInfix.UNARY_PLUS,
            "-" to KotlinInfix.UNARY_MINUS,
            "!" to KotlinInfix.NOT,
        )

    /**
     * Maps Kotlin binary operator tokens/names to their method names.
     */
    val BINARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
            "+" to "plus",
            "-" to "minus",
            "*" to "times",
            "/" to "div",
            "%" to "rem",
            ".." to KotlinInfix.RANGE_TO,
            "..<" to KotlinInfix.RANGE_UNTIL,
            "in" to KotlinInfix.CONTAINS,
            "()" to KotlinInfix.INVOKE,
            "[]" to "get",
            "<" to "compareTo",
            ">" to "compareTo",
            "<=" to "compareTo",
            ">=" to "compareTo",
            "==" to KotlinInfix.EQUALS,
            "!=" to KotlinInfix.EQUALS,
            "!in" to KotlinInfix.CONTAINS,
        )

    /**
     * Maps Kotlin compound-assignment operator tokens to their method names.
     */
    val COMPOUND_ASSIGN_MAP: Map<String, String> =
        mapOf(
            "+=" to KotlinInfix.PLUS_ASSIGN,
            "-=" to KotlinInfix.MINUS_ASSIGN,
            "*=" to KotlinInfix.TIMES_ASSIGN,
            "/=" to KotlinInfix.DIV_ASSIGN,
            "%=" to KotlinInfix.REM_ASSIGN,
        )

    /**
     * All Kotlin operator method names (unary, binary, and compound-assignment).
     */
    val OPERATOR_METHOD_NAMES: Set<String> =
        UNARY_OPERATOR_MAP.values.toSet() +
            BINARY_OPERATOR_MAP.values.toSet() +
            COMPOUND_ASSIGN_MAP.values.toSet() +
            setOf(
                "set",
                KotlinInfix.ITERATOR,
                KotlinInfix.HAS_NEXT,
                KotlinInfix.NEXT,
                KotlinInfix.PLUS_ASSIGN,
                KotlinInfix.MINUS_ASSIGN,
                KotlinInfix.TIMES_ASSIGN,
                KotlinInfix.DIV_ASSIGN,
                KotlinInfix.REM_ASSIGN,
            )

    /**
     * Kotlin collection / iterable extension functions.
     *
     * These are routed through `ktox_FUNCTION(receiver, args)` helpers.
     */
    val ITERABLE_FUNCTIONS: Set<String> =
        setOf(
            "forEach",
            "forEachIndexed",
            "map",
            "mapIndexed",
            "mapNotNull",
            "mapIndexedNotNull",
            "mapTo",
            "mapIndexedTo",
            "mapNotNullTo",
            "mapIndexedNotNullTo",
            "filter",
            "filterIndexed",
            "filterNot",
            "filterNotNull",
            "filterIsInstance",
            "filterTo",
            "filterNotTo",
            "filterNotNullTo",
            "filterIndexedTo",
            "filterIsInstanceTo",
            "flatMap",
            "flatMapIndexed",
            "flatMapTo",
            "flatMapIndexedTo",
            "flatten",
            "fold",
            "foldIndexed",
            "reduce",
            "reduceOrNull",
            "reduceIndexed",
            "reduceIndexedOrNull",
            "runningFold",
            "runningFoldIndexed",
            "runningReduce",
            "runningReduceIndexed",
            "scan",
            "scanIndexed",
            "sum",
            "sumOf",
            "sumBy",
            "sumByDouble",
            "average",
            "any",
            "all",
            "none",
            "count",
            "find",
            "findLast",
            "first",
            "firstOrNull",
            "firstNotNullOf",
            "firstNotNullOfOrNull",
            "last",
            "lastOrNull",
            "single",
            "singleOrNull",
            "elementAt",
            "elementAtOrElse",
            "elementAtOrNull",
            "getOrNull",
            "indexOfFirst",
            "indexOfLast",
            "subList",
            "minOrNull",
            "maxOrNull",
            "min",
            "max",
            "minByOrNull",
            "maxByOrNull",
            "minBy",
            "maxBy",
            "minOf",
            "minOfOrNull",
            "maxOf",
            "maxOfOrNull",
            "minWith",
            "minWithOrNull",
            "maxWith",
            "maxWithOrNull",
            "minOfWith",
            "minOfWithOrNull",
            "maxOfWith",
            "maxOfWithOrNull",
            "distinct",
            "distinctBy",
            "reversed",
            "sorted",
            "sortedBy",
            "sortedByDescending",
            "sortedDescending",
            "sortedWith",
            "shuffled",
            "groupBy",
            "groupByTo",
            "groupingBy",
            "associate",
            "associateBy",
            "associateByTo",
            "associateTo",
            "associateWith",
            "associateWithTo",
            KotlinInfix.ZIP,
            "zipWithNext",
            "unzip",
            "withIndex",
            KotlinInfix.CONTAINS,
            "toList",
            "toMutableList",
            "toSet",
            "toMutableSet",
            "toHashSet",
            "toSortedSet",
            "toCollection",
            "plus",
            "plusElement",
            "minus",
            "minusElement",
            "take",
            "takeWhile",
            "drop",
            "dropWhile",
            "chunked",
            "windowed",
            "partition",
            "onEach",
            "onEachIndexed",
            "joinToString",
            "joinTo",
            "ifEmpty",
            "orEmpty",
            "requireNoNulls",
            "asSequence",
            "asIterable",
            "constrainOnce",
            "isNullOrEmpty",
            KotlinInfix.MATCHES,
        )

    /**
     * Kotlin `MutableList`/`MutableCollection` in-place mutators. Like [ITERABLE_FUNCTIONS] these
     * are routed by name to `ktox_<name>(receiver, args)` helpers, because a Lua list is a plain
     * table with no methods — `list.add(x)` must lower to `ktox_add(list, x)`, not `list:add(x)`.
     *
     * Note `removeAt` takes a 0-based index (Kotlin) which the helper converts to Lua's 1-based.
     */
    val MUTABLE_COLLECTION_FUNCTIONS: Set<String> =
        setOf(
            "add",
            "addAll",
            "remove",
            "removeAt",
            "removeFirst",
            "removeFirstOrNull",
            "removeLast",
            "removeLastOrNull",
            "clear",
        )

    /**
     * The FULL in-place member surface of Kotlin's `Mutable{List,Set,Map,Collection}` — everything
     * [MUTABLE_COLLECTION_FUNCTIONS] routes PLUS the members no emitter lowers yet.
     *
     * This set exists to be REJECTED, not routed. A mutator with no lowering used to reach the
     * emitters' plain-dot fallback and be emitted verbatim onto the target's native array/table,
     * which parses clean and is a missing method the first time it runs: `queue.removeAt is not a
     * function` took out a panorama panel AND its caller, because an uncaught throw skips the rest
     * of the script (KTOX-ISSUES #220/#221). A name here that an emitter cannot lower must fail the
     * BUILD; a member that reaches runtime undefined is the worst outcome available.
     */
    val MUTABLE_COLLECTION_MEMBERS: Set<String> =
        MUTABLE_COLLECTION_FUNCTIONS +
            setOf(
                // MutableCollection / MutableList
                "addFirst", "addLast", "removeAll", "retainAll", "removeIf", "replaceAll",
                "set", "fill", "shuffle", "sort", "sortBy", "sortByDescending", "sortWith",
                "sortDescending", "reverse", "swap",
                // MutableMap
                "put", "putAll", "putIfAbsent", "getOrPut", "merge",
                "compute", "computeIfAbsent", "computeIfPresent",
            )

    /**
     * Simple names of the built-in types that the `ktox_<fn>` stdlib helpers operate on (collections,
     * maps, sequences, strings, arrays). Used to disambiguate a stdlib call from a same-named member of
     * a user class: `someList.add(x)` is the collection helper, but `tracker.add(x)` where `tracker` is
     * a user class with its own `add` is a normal method call. A receiver of one of these types always
     * routes through the helper; anything else that resolves to a class declaring the method does not.
     */
    val STDLIB_DISPATCH_TYPES: Set<String> =
        setOf(
            "String", "CharSequence", "Char",
            "List", "MutableList", "ArrayList",
            "Set", "MutableSet", "HashSet", "LinkedHashSet",
            "Collection", "MutableCollection", "Iterable", "Sequence",
            "Array", "IntArray", "LongArray", "FloatArray", "DoubleArray",
            "ByteArray", "ShortArray", "BooleanArray", "CharArray",
            "Map", "MutableMap", "HashMap", "LinkedHashMap",
        )

    /**
     * Kotlin SET factory functions. A subset of [LIST_CONSTRUCTORS] for gating purposes, but
     * languages must check this set FIRST and build through a set-semantics factory: a plain
     * array literal silently loses Set dedupe (`setOf("a", "b", "a")` must have 2 elements).
     */
    val SET_CONSTRUCTORS: Set<String> =
        setOf(
            "setOf",
            "mutableSetOf",
            "hashSetOf",
            "linkedSetOf",
            "emptySet",
        )

    /**
     * Kotlin collection / array constructor functions.
     *
     * Examples: `listOf(...)`, `mutableListOf(...)`, `arrayOf(...)`.
     */
    val LIST_CONSTRUCTORS: Set<String> =
        setOf(
            "listOf",
            "mutableListOf",
            "setOf",
            "mutableSetOf",
            "hashSetOf",
            "linkedSetOf",
            "arrayOf",
            "arrayListOf",
            "emptyList",
            "emptySet",
            "emptyArray",
        )

    /**
     * Kotlin list factories that DROP nulls. Kept OUT of [LIST_CONSTRUCTORS]: those render as a
     * plain array/table literal, which keeps the nulls — and an embedded nil makes a Lua list's
     * length undefined, exactly what this factory exists to prevent.
     */
    val NOT_NULL_LIST_CONSTRUCTORS: Set<String> = setOf("listOfNotNull")

    /**
     * Kotlin stdlib collection CLASS constructors (`HashSet()`, `ArrayList(other)`, …), mapped to
     * the factory-function family whose emission they must share. Without this, `HashSet<T>()`
     * emits a constructor call on a class that exists in no target (`HashSet:new()` — nil crash).
     * An Int-literal single argument is a capacity hint (ignored — targets have no capacity);
     * any other single argument is the copy constructor.
     */
    val COLLECTION_CLASS_CONSTRUCTORS: Map<String, String> =
        mapOf(
            "ArrayList" to "mutableListOf",
            "HashSet" to "mutableSetOf",
            "LinkedHashSet" to "mutableSetOf",
            "HashMap" to "mutableMapOf",
            "LinkedHashMap" to "mutableMapOf",
        )

    /**
     * Kotlin sequence constructor / generator functions.
     *
     * These are top-level functions that create [Sequence] values and must be
     * transpiled as `ktox_XXX(args)` helpers that return a [KtoxSequence].
     * The transpiler also uses this set to decide whether a chain root is
     * already a sequence (so subsequent ops emit method-call style).
     *
     * Examples: `sequenceOf(1, 2, 3)`, `emptySequence()`, `generateSequence(0) { it + 1 }`.
     */
    val SEQUENCE_CONSTRUCTORS: Set<String> =
        setOf(
            "sequenceOf",
            "emptySequence",
            "generateSequence",
        )

    /**
     * Kotlin map constructor functions.
     *
     * Examples: `mapOf(...)`, `mutableMapOf(...)`, `emptyMap()`.
     */
    val MAP_CONSTRUCTORS: Set<String> =
        setOf(
            "mapOf",
            "mutableMapOf",
            "linkedMapOf",
            "emptyMap",
        )

    /**
     * The Kotlin stdlib exception hierarchy (each type → its supertype chain). Dynamic targets
     * have no runtime classes for these, so a `throw IllegalStateException(msg)` lowers to a
     * typed error VALUE carrying this chain, and catch clauses type-match against it.
     */
    val EXCEPTION_SUPERTYPES: Map<String, List<String>> = run {
        val runtime = listOf("RuntimeException", "Exception", "Throwable")
        mapOf(
            "Throwable" to emptyList(),
            "Exception" to listOf("Throwable"),
            "Error" to listOf("Throwable"),
            "RuntimeException" to listOf("Exception", "Throwable"),
            "IllegalStateException" to runtime,
            "IllegalArgumentException" to runtime,
            "IndexOutOfBoundsException" to runtime,
            "NullPointerException" to runtime,
            "UnsupportedOperationException" to runtime,
            "ArithmeticException" to runtime,
            "ClassCastException" to runtime,
            "ConcurrentModificationException" to runtime,
            "NoSuchElementException" to runtime,
            "NumberFormatException" to listOf("IllegalArgumentException") + runtime,
            "ArrayIndexOutOfBoundsException" to listOf("IndexOutOfBoundsException") + runtime,
            "StringIndexOutOfBoundsException" to listOf("IndexOutOfBoundsException") + runtime,
        )
    }

    /** Simple type names that positively identify a MAP receiver (plus [MAP_CONSTRUCTORS] as
     * factory-inferred "types" — resolveTypeFromProperty reports `val m = mutableMapOf()` as the
     * callee name). */
    val MAP_TYPE_NAMES: Set<String> =
        setOf("Map", "MutableMap", "HashMap", "LinkedHashMap")

    /**
     * Kotlin map extension functions.
     *
     * These are routed through `ktox_FUNCTION(receiver, args)` helpers.
     */
    val MAP_FUNCTIONS: Set<String> =
        setOf(
            "containsKey",
            "containsValue",
            "get",
            "getValue",
            "getOrDefault",
            "getOrElse",
            "mapValues",
            "mapKeys",
            "filterKeys",
            "filterValues",
            "toMap",
            "isEmpty",
            "isNotEmpty",
            "isNullOrEmpty",
            "getOrPut",
            "put",
            "putAll",
        )

    /**
     * Kotlin String extension functions.
     *
     * These are routed through `ktox_FUNCTION(receiver, args)` helpers.
     */
    val STRING_FUNCTIONS: Set<String> =
        setOf(
            "uppercase",
            "toUpperCase",
            "lowercase",
            "toLowerCase",
            "trim",
            "trimStart",
            "trimEnd",
            "trimIndent",
            "trimMargin",
            "substring",
            // The substring/remove family. Absent from this set, they were classified as NOTHING,
            // so both emitters skipped their stdlib dispatch entirely and emitted a verbatim member
            // call on the receiver's native string — `unitId.substringBefore("_mega")`, which no JS
            // String and no lua string metatable defines. kotlinc type-checks it, the build is
            // green, and it is a TypeError / `attempt to call a nil value` the first time it runs
            // (pocket2 KTOX-ISSUES #234, found in a shipped panorama build). The missing-delimiter
            // contract — no occurrence answers the WHOLE receiver, not "" — is what they are for,
            // so each language renders it explicitly.
            "substringBefore",
            "substringBeforeLast",
            "substringAfter",
            "substringAfterLast",
            "indexOf",
            "lastIndexOf",
            "startsWith",
            "endsWith",
            "replace",
            "replaceFirst",
            "split",
            "lines",
            "repeat",
            "padStart",
            "padEnd",
            "removePrefix",
            "removeSuffix",
            "removeSurrounding",
            "commonPrefixWith",
            "commonSuffixWith",
            "toBoolean",
            "toCharArray",
            "toInt",
            "toIntOrNull",
            "toDouble",
            "toDoubleOrNull",
            "toFloat",
            "toFloatOrNull",
            "toLong",
            "toLongOrNull",
            "isBlank",
            "isNotBlank",
            "isNullOrBlank",
            "format",
        )

    /**
     * Stdlib ops whose RETURN TYPE is fixed by the op itself, independent of the receiver's exact
     * type (`s.split(…)` → List, `xs.filter { … }` → List, `s.trim()` → String). Used by type
     * inference so locals initialized from these calls get correct downstream treatment (Lua's 0→1
     * list-index conversion, member dispatch). Checked BEFORE classpath member resolution — Java's
     * `String.split` member returns `String[]` and must not shadow the Kotlin extension's List.
     */
    val STDLIB_FIXED_RETURN_TYPES: Map<String, String> =
        mapOf(
            "split" to "List",
            "lines" to "List",
            "chunked" to "List",
            "windowed" to "List",
            "toList" to "List",
            "toMutableList" to "MutableList",
            "map" to "List",
            "mapNotNull" to "List",
            "mapIndexed" to "List",
            "filter" to "List",
            "filterNot" to "List",
            "filterNotNull" to "List",
            "filterIndexed" to "List",
            "subList" to "List",
            "sorted" to "List",
            "sortedBy" to "List",
            "sortedByDescending" to "List",
            "sortedDescending" to "List",
            "sortedWith" to "List",
            "reversed" to "List",
            "distinct" to "List",
            "distinctBy" to "List",
            "shuffled" to "List",
            "take" to "List",
            "takeWhile" to "List",
            "drop" to "List",
            "dropWhile" to "List",
            "uppercase" to "String",
            "toUpperCase" to "String",
            "lowercase" to "String",
            "toLowerCase" to "String",
            "trim" to "String",
            "trimStart" to "String",
            "trimEnd" to "String",
            "trimIndent" to "String",
            "trimMargin" to "String",
            "replace" to "String",
            "replaceFirst" to "String",
            "substring" to "String",
            "substringBefore" to "String",
            "substringBeforeLast" to "String",
            "substringAfter" to "String",
            "substringAfterLast" to "String",
            "removePrefix" to "String",
            "removeSuffix" to "String",
            "removeSurrounding" to "String",
            "commonPrefixWith" to "String",
            "commonSuffixWith" to "String",
            "padStart" to "String",
            "padEnd" to "String",
            "joinToString" to "String",
            // A CharArray indexes from 0 like a list, so lua's 0→1 index conversion has to apply.
            "toCharArray" to "List",
            "toBoolean" to "Boolean",
            "any" to "Boolean",
            "all" to "Boolean",
            "none" to "Boolean",
            "contains" to "Boolean",
            "containsKey" to "Boolean",
            "containsValue" to "Boolean",
            "isEmpty" to "Boolean",
            "isNotEmpty" to "Boolean",
            "isBlank" to "Boolean",
            "isNotBlank" to "Boolean",
            "isNullOrEmpty" to "Boolean",
            "isNullOrBlank" to "Boolean",
            "startsWith" to "Boolean",
            "endsWith" to "Boolean",
            "matches" to "Boolean",
        )

    /**
     * Property names that represent length or size of a collection/string.
     */
    val LENGTH_PROPERTIES: Set<String> = setOf("length", "size")

    /**
     * Property names commonly found on Kotlin collections.
     */
    val KOTLIN_COLLECTION_PROPERTIES: Set<String> = setOf("keys", "values", "entries")

    /**
     * Maps Kotlin [Pair] property names to their 1-based indices.
     *
     * Example: `pair.first` -> `pair[1]`, `pair.second` -> `pair[2]`.
     */
    val PAIR_INDEX_PROPERTIES: Map<String, Int> = mapOf("first" to 1, "second" to 2)

    /**
     * Integer bit-operation extension function names from [kotlin.math].
     *
     * These functions are often called with receiver syntax (`n.countOneBits()`)
     * and are routed to `ktox_math.FUNCTION(n)`.
     */
    val KOTLIN_MATH_INT_EXTENSION_FUNCTIONS: Set<String> =
        setOf(
            "countOneBits",
            "countLeadingZeroBits",
            "countTrailingZeroBits",
            "takeHighestOneBit",
            "takeLowestOneBit",
            "rotateLeft",
            "rotateRight",
        )

    /**
     * ALL kotlin.math extension functions called RECEIVER-style (`x.roundToInt()`, `a.pow(b)`,
     * `n.countOneBits()`) — routed to `ktox_math.FUNCTION(receiver, args…)`. These are declared
     * as EXTENSIONS in Kotlin, so receiver-style is their normal usage; the bare-call mapping
     * alone left `x.roundToInt()` as colon dispatch on a NUMBER — a runtime crash.
     */
    val KOTLIN_MATH_RECEIVER_EXTENSION_FUNCTIONS: Set<String> =
        KOTLIN_MATH_INT_EXTENSION_FUNCTIONS +
            setOf(
                "roundToInt",
                "roundToLong",
                "pow",
                "withSign",
                "IEEErem",
            )

    /**
     * Set of common Kotlin types that receive special treatment in transpilers.
     *
     * This includes:
     * - Primitive-ish types (String, Int, Boolean, etc.)
     * - Common collections (List, Map, Set, Array, etc.)
     * - Utility types (Pair, Triple, Unit, Any)
     *
     * Transpilers use this set to determine when to use global extension routing
     * (e.g. `string_wordCount(s)`) vs. class-method dispatch (`obj:wordCount()`).
     */
    val KOTLIN_BUILTIN_TYPES: Set<String> =
        setOf(
            "String",
            "Int",
            "Long",
            "Short",
            "Byte",
            "Float",
            "Double",
            "Number",
            "Char",
            "Boolean",
            "Any",
            "Unit",
            "List",
            "MutableList",
            "Set",
            "MutableSet",
            "Array",
            "ArrayList",
            "Map",
            "MutableMap",
            "HashMap",
            "LinkedHashMap",
            "HashSet",
            "LinkedHashSet",
            "Pair",
            "Triple",
        )
}
