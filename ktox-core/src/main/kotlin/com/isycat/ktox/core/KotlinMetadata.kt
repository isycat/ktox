package com.isycat.ktox.core

/**
 * Kotlin infix and standard extension function names.
 */
object KotlinInfix {
    const val RANGE_UNTIL: String = "rangeUntil"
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
}

/**
 * Kotlin-specific constants and metadata that are independent of the target language.
 */
object KotlinMetadata {

    /** Kotlin scope functions. */
    val SCOPE_FUNCTIONS: Set<String> = setOf("also", "let", "takeIf")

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
     * Maps Kotlin unary operator tokens to their method names.
     */
    val UNARY_OPERATOR_MAP: Map<String, String> =
        mapOf(
            "++" to "inc",
            "--" to "dec",
            "+" to "unaryPlus",
            "-" to "unaryMinus",
            "!" to "not",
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
            ".." to "rangeTo",
            "..<" to KotlinInfix.RANGE_UNTIL,
            "in" to "contains",
            "()" to "invoke",
            "[]" to "get",
            "<" to "compareTo",
            ">" to "compareTo",
            "<=" to "compareTo",
            ">=" to "compareTo",
            "==" to "equals",
            "!=" to "equals",
            "!in" to "contains",
        )

    /**
     * Maps Kotlin compound-assignment operator tokens to their method names.
     */
    val COMPOUND_ASSIGN_MAP: Map<String, String> =
        mapOf(
            "+=" to "plusAssign",
            "-=" to "minusAssign",
            "*=" to "timesAssign",
            "/=" to "divAssign",
            "%=" to "remAssign",
        )

    /**
     * All Kotlin operator method names (unary, binary, and compound-assignment).
     */
    val OPERATOR_METHOD_NAMES: Set<String> =
        UNARY_OPERATOR_MAP.values.toSet() +
            BINARY_OPERATOR_MAP.values.toSet() +
            COMPOUND_ASSIGN_MAP.values.toSet() +
            setOf("set", "iterator", "hasNext", "next", "plusAssign", "minusAssign", "timesAssign", "divAssign", "remAssign")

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
            "filter",
            "filterIndexed",
            "flatMap",
            "flatten",
            "fold",
            "reduce",
            "sum",
            "sumOf",
            "any",
            "all",
            "none",
            "count",
            "find",
            "first",
            "firstOrNull",
            "last",
            "lastOrNull",
            "minOrNull",
            "maxOrNull",
            "minByOrNull",
            "maxByOrNull",
            "distinct",
            "reversed",
            "sortedBy",
            "sortedByDescending",
            "groupBy",
            "associateBy",
            KotlinInfix.ZIP,
            "contains",
            "toList",
            "plus",
            "minus",
            "take",
            "drop",
            "joinToString",
            "isNullOrEmpty",
            KotlinInfix.MATCHES,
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
            "arrayOf",
            "arrayListOf",
            "emptyList",
            "emptySet",
            "emptyArray",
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
     * Kotlin map extension functions.
     *
     * These are routed through `ktox_FUNCTION(receiver, args)` helpers.
     */
    val MAP_FUNCTIONS: Set<String> =
        setOf(
            "containsKey",
            "containsValue",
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
