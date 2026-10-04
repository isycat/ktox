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
     * The scalar type bases a MATH op can take. What decides whether a [COERCE_FUNCTIONS] call is the
     * NUMERIC overload or the `Comparable` one — `s.coerceAtLeast("b")` is legal Kotlin on any
     * Comparable, and routing it to the math max raised "expected number, got string" in lua and
     * answered NaN in JS (#238).
     */
    val NUMERIC_TYPE_BASES: Set<String> =
        setOf("Int", "Long", "Short", "Byte", "Float", "Double", "UInt", "ULong", "UShort", "UByte")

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
            "iterator",
            "listIterator",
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
            // The RIGHT folds, which are not the left ones with a reversed receiver: Kotlin puts the
            // element ahead of the accumulator in them. Unclaimed, lua emitted a nil method call and
            // JS reached Array.prototype.reduceRight, whose lambda takes (acc, element).
            "foldRight",
            "foldRightIndexed",
            "reduceRight",
            "reduceRightOrNull",
            "reduceRightIndexed",
            "reduceRightIndexedOrNull",
            "random",
            "randomOrNull",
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
            "binarySearch",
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
            // Absent from every registry, these were never stamped STDLIB_ELIGIBLE — so both emitters
            // fell through to a verbatim member call on a value that has no such method, AND they
            // escaped the unlowered-member guard, which fires only for a name a registry knows. That
            // is #234's mechanism, this family's edition.
            "containsAll",
            "union",
            "intersect",
            "subtract",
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
            "contentToString",
            "contentDeepToString",
            "joinTo",
            "ifEmpty",
            "orEmpty",
            "requireNoNulls",
            "asSequence",
            "asIterable",
            "constrainOnce",
            "isNullOrEmpty",
            KotlinInfix.MATCHES,
            // ---------------------------------------------------------------------------------
            // The LIST/ARRAY members that were in NO registry at all, so they were never stamped
            // STDLIB_ELIGIBLE — both emitters skipped their stdlib dispatch AND both reject-guards
            // (which fire only for a name a registry knows), and the call landed verbatim on a JS
            // array / lua table that has no such method. `take` and `drop` sitting right beside
            // `takeLast`/`dropLast` and being lowered is what made this invisible: #234's mechanism,
            // one surface later.
            //
            // `slice` was the worst of them, because in JS it does not even fail: it COLLIDES with
            // Array.prototype.slice, whose end bound is EXCLUSIVE where Kotlin's IntRange is
            // inclusive, and whose index-collection overload does not exist at all.
            "slice",
            "takeLast",
            "takeLastWhile",
            "dropLast",
            "dropLastWhile",
            "asReversed",
            "asList",
            "toTypedArray",
            "toIntArray",
            "toLongArray",
            "toShortArray",
            "toByteArray",
            "toFloatArray",
            "toDoubleArray",
            "toBooleanArray",
            "copyOf",
            "copyOfRange",
            "sortedArray",
            "sortedArrayDescending",
            // The LIST overload of a name MAP_FUNCTIONS already claimed. Registering it here is what
            // lets a list receiver reach a list lowering: `listOf(3, 1, 2).getOrElse(0) { -1 }`
            // routed to the MAP helper, which read the table at the raw 0-based key and answered the
            // DEFAULT for a valid index — off by one for the whole list, and `getOrElse(9)`
            // coincidentally agrees, so it looks fine in a smoke test.
            "getOrElse",
        )

    /**
     * `List`/`Array` members that Kotlin ALSO declares on `Map`, so the name alone cannot decide the
     * lowering — the RECEIVER does. Both live in their own registry ([MAP_FUNCTIONS] and
     * [ITERABLE_FUNCTIONS]); this set is what an emitter tests to know it must ask the receiver.
     *
     * `get` is the reason this exists. It was registered ONLY in [MAP_FUNCTIONS], so a LIST receiver
     * reached no stdlib branch and no reject-guard: `xs.get(1)` emitted verbatim (`xs.get is not a
     * function`, and in lua a nil method that ALSO loses the 0→1 index conversion `xs[1]` gets right).
     */
    val LIST_ACCESS_FUNCTIONS: Set<String> = setOf("get", "getOrElse")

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
            // The in-place twins of ops whose COPYING versions were all lowered. `list.sortBy { … }`
            // failed the BUILD with everything it needed already present, and the copying sorts route
            // through ktox_stable_sorted — so each of these delegates to its copying helper and writes
            // the result back, which inherits #145's stability instead of re-deriving it.
            "removeAll",
            "retainAll",
            "removeIf",
            "replaceAll",
            "set",
            "fill",
            "sort",
            "sortBy",
            "sortByDescending",
            "sortWith",
            "sortDescending",
            "reverse",
            "shuffle",
            "swap",
            "addFirst",
            "addLast",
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
    /**
     * The runtime KIND of each standard container, by its simple name: what a check against the type asks of a
     * value - `x is List<*>`, a reified `T` given `Set` - in a target whose containers are not classes. A `Collection`
     * and an `Iterable` are a list or a set.
     */
    val CONTAINER_RUNTIME_KINDS: Map<String, String> =
        mapOf(
            "List" to "list", "MutableList" to "list", "ArrayList" to "list",
            "Collection" to "collection", "MutableCollection" to "collection",
            "Iterable" to "collection", "MutableIterable" to "collection",
            "Map" to "map", "MutableMap" to "map", "HashMap" to "map", "LinkedHashMap" to "map",
            "SortedMap" to "map", "TreeMap" to "map",
            "Set" to "set", "MutableSet" to "set", "HashSet" to "set", "LinkedHashSet" to "set",
            "SortedSet" to "set", "TreeSet" to "set",
            "Pair" to "pair", "Triple" to "triple",
        )

    val STDLIB_DISPATCH_TYPES: Set<String> =
        setOf(
            "String", "CharSequence", "Char",
            "List", "MutableList", "ArrayList", "ArrayDeque",
            "Set", "MutableSet", "HashSet", "LinkedHashSet", "SortedSet", "TreeSet",
            "Collection", "MutableCollection", "Iterable", "Sequence",
            "Array", "IntArray", "LongArray", "FloatArray", "DoubleArray",
            "ByteArray", "ShortArray", "BooleanArray", "CharArray",
            "Map", "MutableMap", "HashMap", "LinkedHashMap", "SortedMap", "TreeMap",
        )

    /**
     * Each Kotlin PRIMITIVE array type and the element type it holds. A fact about Kotlin, so a backend that
     * renders an array as a collection of its element — ktox-cpp's `ktox::List<int32_t>` for an IntArray — reads
     * the pairing here rather than keeping a copy of its own.
     */
    val PRIMITIVE_ARRAY_ELEMENT_TYPES: Map<String, String> =
        mapOf(
            "IntArray" to "Int",
            "LongArray" to "Long",
            "ShortArray" to "Short",
            "ByteArray" to "Byte",
            "FloatArray" to "Float",
            "DoubleArray" to "Double",
            "BooleanArray" to "Boolean",
            "CharArray" to "Char",
        )

    /**
     * Names a LOCAL or a plain parameter cannot carry in at least one target, which core renames to `name_` for EVERY
     * target — the lowered tree is shared between them (see [KtoxLoweringPass]), and a local's name is private, so one
     * spelling for all is free. Kotlin reserves few words, so each of these is a valid Kotlin name:
     *
     * - Lua: `self`, its implicit method receiver, and its reserved words (`end`, `then`, `or`, `repeat` …), which its
     *   grammar lets no local or parameter carry;
     * - JavaScript: its reserved words (`new`, `default`, `delete`, `switch`, `let` …), and `arguments` and `eval`,
     *   which strict mode refuses as a binding;
     * - C++: its keywords and alternative operator spellings (`int`, `template`, `typename`, `xor` …), and the standard
     *   library's object-like macros (`errno`, `NULL`, `EOF`, `stdin` …), which would expand over the name.
     *
     * A target's own RUNTIME NAMES belong here for the same reason, and are the second half of the list. Emitted code
     * reads them as FREE names in the middle of the user's own scope — Lua's `for _, x in ipairs(xs)`, `type(v) ==
     * "table"`, `error(__r, 0)`; JavaScript's `Math.trunc`, `new Map(…)`; C++'s `ktox::` and `std::` — so a local of
     * that name shadows the runtime the emitted line is calling. `val ipairs = 2` next to a `for (x in xs)` loaded and
     * then died on "attempt to call number". Which names those are is per target and grows with the emitters, so
     * TargetRuntimeGlobalsAreReservedTest reads each language module's emitted text and fails when one names a runtime
     * global this set lacks.
     *
     * Members keep their names: a target reaches a member through its owner, and spells a reserved one in whatever form
     * its grammar allows (Lua's `owner["end"]`).
     *
     * A local renames for the UNION of the targets' words, since a local is internal to the emitted code and one
     * spelling everywhere is simplest. A TOP-LEVEL function or property is a module's FACE — a console, a KV file, a
     * panorama attribute or hand-written code of the target calls it by name — so it renames only for the words its
     * own target reserves ([LUA_RESERVED_NAMES], [JS_RESERVED_NAMES], [CPP_RESERVED_NAMES]): a lua `register()` is a
     * fine lua function, and renaming it for C++'s keyword left every engine-side caller with a nil.
     */
    val RESERVED_LOCAL_NAMES: Set<String> by lazy { LUA_RESERVED_NAMES + JS_RESERVED_NAMES + CPP_RESERVED_NAMES }

    /** Lua's keywords, `self`, and the runtime names the emitted lua reads as free names. */
    val LUA_RESERVED_NAMES: Set<String> =
        setOf(
            "self",
            "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto", "if", "in",
            "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while",
            // runtime names the emitted code reads as free names
            "debug", "error", "getmetatable", "ipairs", "math", "pairs", "pcall", "rawequal", "rawget", "require",
            "setmetatable", "table", "type",
        )

    /** JavaScript's reserved words (strict mode) and the runtime names the emitted JS reads as free names. */
    val JS_RESERVED_NAMES: Set<String> =
        setOf(
            "arguments", "await", "case", "catch", "class", "const", "continue", "debugger", "default", "delete",
            "enum", "eval", "export", "extends", "finally", "function", "implements", "import", "instanceof", "interface", "let",
            "new", "null", "package", "private", "protected", "public", "static", "super", "switch", "this", "throw",
            "try", "typeof", "var", "void", "with", "yield",
            // runtime names the emitted code reads as free names
            "Array", "Error", "Map", "Math", "Number", "Object", "Set", "String", "Symbol", "parseFloat", "parseInt",
            "undefined",
        )

    /**
     * C++'s keywords and alternative operator spellings (those Kotlin allows as names, the ones it shares with lua
     * and JS included), the standard library's object-like macros, and the namespaces the emitted C++ qualifies with.
     */
    val CPP_RESERVED_NAMES: Set<String> =
        setOf(
            "and", "case", "catch", "class", "const", "continue", "default", "delete", "enum", "export", "goto",
            "new", "not", "or", "private", "protected", "public", "static", "switch", "this", "throw", "try", "void",
            "alignas", "alignof", "and_eq", "asm", "auto", "bitand", "bitor", "bool", "char", "char8_t", "char16_t",
            "char32_t", "compl", "concept", "const_cast", "constexpr", "constinit", "co_await", "co_return",
            "co_yield", "decltype", "double", "dynamic_cast", "explicit", "extern", "float", "friend", "inline", "int",
            "long", "mutable", "namespace", "noexcept", "not_eq", "nullptr", "operator", "or_eq", "register",
            "reinterpret_cast", "requires", "short", "signed", "sizeof", "static_assert", "static_cast", "struct",
            "template", "thread_local", "typedef", "typeid", "typename", "union", "unsigned", "using", "virtual",
            "volatile", "wchar_t", "xor", "xor_eq",
            "EOF", "NULL", "errno", "stderr", "stdin", "stdout",
            // namespaces the emitted code qualifies with
            "ktox", "std",
        )

    /**
     * The C library functions the runtime header's includes (`<cmath>`, `<cstdlib>`, `<cstdio>`, and `<cstring>`/`<ctime>`
     * through the C++ headers) declare in the GLOBAL namespace, where a program's top-level declarations go: a
     * top-level `val log = 3` is a redefinition of `::log`, a top-level `fun abs(n: Int)` an overload that makes every
     * `abs(-4)` ambiguous - compile errors both. A top-level declaration named with one renames for C++ only (as
     * [CPP_RESERVED_NAMES] does); a local of the name shadows the global and keeps it, and lua and JS have no such
     * global.
     */
    val CPP_LIBRARY_GLOBAL_NAMES: Set<String> =
        setOf(
            // <cmath>
            "abs", "acos", "acosh", "asin", "asinh", "atan", "atan2", "atanh", "cbrt", "ceil", "copysign", "cos", "cosh",
            "erf", "erfc", "exp", "exp2", "expm1", "fabs", "fdim", "floor", "fma", "fmax", "fmin", "fmod", "frexp", "hypot",
            "ilogb", "ldexp", "lgamma", "llrint", "llround", "log", "log10", "log1p", "log2", "logb", "lrint", "lround",
            "modf", "nan", "nearbyint", "nextafter", "pow", "remainder", "remquo", "rint", "round", "scalbn", "sin", "sinh",
            "sqrt", "tan", "tanh", "tgamma", "trunc", "isnan", "isinf", "isfinite", "isnormal", "signbit",
            // <cstdlib>
            "abort", "atexit", "atof", "atoi", "atol", "atoll", "bsearch", "calloc", "div", "exit", "free", "getenv", "labs",
            "llabs", "ldiv", "lldiv", "malloc", "qsort", "quick_exit", "rand", "realloc", "srand", "strtod", "strtof",
            "strtol", "strtold", "strtoll", "strtoul", "strtoull", "system",
            // <cstdio>
            "clearerr", "fclose", "feof", "ferror", "fflush", "fgetc", "fgetpos", "fgets", "fopen", "fprintf", "fputc",
            "fputs", "fread", "freopen", "fscanf", "fseek", "fsetpos", "ftell", "fwrite", "getc", "getchar", "perror",
            "printf", "putc", "putchar", "puts", "remove", "rename", "rewind", "scanf", "setbuf", "setvbuf", "snprintf",
            "sprintf", "sscanf", "tmpfile", "tmpnam", "ungetc", "vfprintf", "vprintf", "vsnprintf", "vsprintf", "vsscanf",
            // <cstring>
            "memchr", "memcmp", "memcpy", "memmove", "memset", "strcat", "strchr", "strcmp", "strcoll", "strcpy", "strcspn",
            "strerror", "strlen", "strncat", "strncmp", "strncpy", "strpbrk", "strrchr", "strspn", "strstr", "strtok",
            "strxfrm",
            // <ctime>
            "asctime", "clock", "ctime", "difftime", "gmtime", "localtime", "mktime", "strftime", "time",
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
            // `resolvesToSetType()` already believed these were Sets (SET_FACTORY_NAMES) while NO
            // emitter branch claimed them, so they emitted as bare calls to a global no target
            // defines — the oracle and the representation contradicting each other. Every Set
            // factory belongs in ONE registry that the emitters AND the oracle read.
            "sortedSetOf",
            "linkedHashSetOf",
        )

    /**
     * Kotlin Set factories whose result is SORTED, not insertion-ordered. Split out because the
     * emitted factory has to sort — a plain dedupe keeps `sortedSetOf(2, 1)` as `[2, 1]`.
     */
    val SORTED_SET_CONSTRUCTORS: Set<String> = setOf("sortedSetOf")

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
            "sortedSetOf",
            "linkedHashSetOf",
            "arrayOf",
            "arrayListOf",
            "emptyList",
            "emptySet",
            "emptyArray",
            // Every array kind is the SAME runtime shape as a list in both dynamic targets, so the
            // typed factories render exactly as `arrayOf` does. Absent from this registry they were
            // emitted as bare calls to globals neither runtime defines: `intArrayOf(1, 2, 3)` was a
            // JS ReferenceError and `attempt to call a nil value` in lua, while `arrayOf` right
            // beside them was registered and correct.
            "intArrayOf",
            "longArrayOf",
            "shortArrayOf",
            "byteArrayOf",
            "floatArrayOf",
            "doubleArrayOf",
            "booleanArrayOf",
            "charArrayOf",
        )

    /**
     * Kotlin's SIZED collection FACTORY functions — `List(n) { init }`, `MutableList(n) { init }`,
     * `Array(n) { init }` and the primitive `IntArray(n)` family (with or without an initializer).
     *
     * They LOOK like constructors and are not: both emitters treated them as class instantiation, so
     * `Array(3) { it }` emitted `new Array(3, fn)` — which in JS builds the TWO-element array
     * `[3, fn]`, no throw, wrong length and wrong contents — and `Array:new(3, fn)` in lua, indexing
     * a nil global. The value is the ZERO the no-initializer form fills with, or null when an
     * initializer is mandatory (`List`/`MutableList`/`Array` have no no-arg form in Kotlin).
     */
    val SIZED_COLLECTION_FACTORIES: Map<String, String?> =
        mapOf(
            "List" to null,
            "MutableList" to null,
            "Array" to null,
            "IntArray" to "0",
            "LongArray" to "0",
            "ShortArray" to "0",
            "ByteArray" to "0",
            "FloatArray" to "0",
            "DoubleArray" to "0",
            "BooleanArray" to "false",
            // Kotlin fills a CharArray with the character whose code is 0, which is not an empty string: a slot that
            // is empty is not a slot holding NUL, and `array[0] == '\u0000'` answered false. Written as the Kotlin
            // literal it is, since only a language knows how to spell a character ([charLiteralCode]).
            "CharArray" to "'\\u0000'",
        )

    /**
     * `arrayOfNulls<T>(n)`. Its own entry because it is LENGTH-driven with a null fill, which the
     * element-driven [LIST_CONSTRUCTORS] rendering cannot express. It emitted as a bare call to a
     * global that exists in neither runtime.
     *
     * NOTE for lua: a table of nils has an UNDEFINED `#`, so the lua emission fills the slots with the null
     * sentinel ([KtoxLoweringPass.NULL_SLOT_WRITE]) — the length is right and every unwritten slot reads null.
     */
    const val ARRAY_OF_NULLS: String = "arrayOfNulls"

    /**
     * The exception Kotlin/JVM throws when a sized factory ([SIZED_COLLECTION_FACTORIES], [ARRAY_OF_NULLS]) is given a
     * NEGATIVE size. It is not one type: an array of negative size is a NegativeArraySizeException, but `List(n) { … }`
     * and `MutableList(n) { … }` build an ArrayList, whose capacity check is an IllegalArgumentException.
     */
    val NEGATIVE_SIZE_EXCEPTIONS: Map<String, String> =
        SIZED_COLLECTION_FACTORIES.keys.associateWith { factory ->
            if (factory == "List" || factory == "MutableList") "IllegalArgumentException" else "NegativeArraySizeException"
        } + (ARRAY_OF_NULLS to "NegativeArraySizeException")

    /**
     * `kotlin.comparisons` comparator FACTORIES, called bare.
     *
     * NOTHING in ktox handled any of these, in any target — `xs.sortedWith(compareBy { it.n })`
     * emitted `compareBy(fn)` verbatim (a JS ReferenceError / `attempt to call a nil value`). The
     * CONSUMERS (`sortedWith`, `minWith`, `maxWith`) were all lowered and correct, so the sort was
     * unreachable by the only idiomatic way to build a Comparator.
     */
    val COMPARATOR_FACTORIES: Set<String> =
        setOf(
            "compareBy",
            "compareByDescending",
            "naturalOrder",
            "reverseOrder",
            "compareValues",
            "compareValuesBy",
        )

    /**
     * `Comparator` MEMBERS. `compareBy { … }.thenBy { … }` is a member call on the produced
     * comparator, so the emitted comparator has to be a value that CARRIES these — a callable object,
     * not a bare two-argument function.
     */
    val COMPARATOR_MEMBERS: Set<String> =
        setOf("thenBy", "thenByDescending", "thenComparator", "reversed", "compare")

    /**
     * Kotlin list factories that DROP nulls. Kept OUT of [LIST_CONSTRUCTORS]: those render as a
     * plain array/table literal, which keeps the nulls — and an embedded nil makes a Lua list's
     * length undefined, exactly what this factory exists to prevent.
     */
    val NOT_NULL_LIST_CONSTRUCTORS: Set<String> = setOf("listOfNotNull")

    /**
     * Kotlin set factories that DROP nulls. Kept out of [SET_CONSTRUCTORS] for the reason
     * [NOT_NULL_LIST_CONSTRUCTORS] is kept out of the list factories: an element list with a nil
     * in it has no defined length in Lua, and dropping the nulls is the factory's whole contract.
     */
    val NOT_NULL_SET_CONSTRUCTORS: Set<String> = setOf("setOfNotNull")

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
            // Kotlin's ArrayDeque IS a MutableList (addFirst / removeLast and the rest are members every target's list
            // answers); a class no target defines, as ArrayList is.
            "ArrayDeque" to "mutableListOf",
            "HashSet" to "mutableSetOf",
            "LinkedHashSet" to "mutableSetOf",
            "HashMap" to "mutableMapOf",
            "LinkedHashMap" to "mutableMapOf",
            // Not a collection, but the same hazard: a stdlib CLASS no target has. Every runtime defines its own
            // StringBuilder under Kotlin's member names, and the constructor call routes to it ([STRING_BUILDER_KIND]).
            STRING_BUILDER_CLASS to STRING_BUILDER_KIND,
        )

    /** Kotlin's `StringBuilder` class, constructed in every target as the runtime's own builder. */
    const val STRING_BUILDER_CLASS: String = "StringBuilder"

    /** The [COLLECTION_CLASS_CONSTRUCTORS] kind that names the runtime StringBuilder. */
    const val STRING_BUILDER_KIND: String = "stringBuilder"

    /**
     * The type of a StringBuilder value as the frontend names it: Kotlin's alias, and the JVM class the alias resolves
     * to on the analysis classpath. A member call or a property read on such a receiver is the runtime class's own
     * member, never a name-based stdlib lowering ([KtoxLoweringPass.RUNTIME_CLASS_MEMBER]).
     */
    val STRING_BUILDER_FQNS: Set<String> = setOf("kotlin.text.StringBuilder", "java.lang.StringBuilder")

    /**
     * The types of an Iterator value as the frontend names them: what `list.iterator()` answers and a program's
     * `operator fun iterator()` declares. Its members (`hasNext`, `next`, a MutableIterator's `remove`) are the
     * runtime's iterator object's own ([KtoxLoweringPass.RUNTIME_CLASS_MEMBER]): `it.remove()` lowered by name
     * removed an element from a list, and the iterator has none. A ListIterator's (`hasPrevious`, `previous`, the
     * indices, `set`, `add`) are its runtime list iterator's own the same way.
     */
    val ITERATOR_FQNS: Set<String> =
        setOf(
            "kotlin.collections.Iterator", "kotlin.collections.MutableIterator",
            "kotlin.collections.ListIterator", "kotlin.collections.MutableListIterator",
        )

    /**
     * The type of a Kotlin Result value: what `runCatching { }` answers. A runtime class in every target: its members
     * (getOrNull, getOrThrow, getOrDefault, getOrElse, exceptionOrNull, isSuccess, isFailure, map, mapCatching,
     * onSuccess, onFailure, fold, recover) are the runtime object's own.
     */
    val RESULT_FQNS: Set<String> = setOf("kotlin.Result")

    /** The bare stdlib functions that answer a Result, which every runtime defines under the ktox_ / ktox:: spelling. */
    val RESULT_FUNCTIONS: Set<String> = setOf("runCatching")

    /** The types whose values every runtime defines as a class of its own, whose members are that class's. */
    /** Kotlin's Regex and its match results: runtime classes of their own in every target. */
    val REGEX_FQNS: Set<String> =
        setOf(
            "kotlin.text.Regex", "kotlin.text.MatchResult", "kotlin.text.MatchGroupCollection",
            "kotlin.text.MatchNamedGroupCollection", "kotlin.text.MatchGroup",
        )

    /**
     * A Random VALUE - `Random(seed)`, or the default held as a Random: a runtime class in every target, whose members are
     * its own. The default object itself, `Random.nextInt()`, is `kotlin.random.Random.Default` and keeps its own route.
     */
    val RANDOM_FQNS: Set<String> = setOf("kotlin.random.Random")

    val RUNTIME_CLASS_FQNS: Set<String> = STRING_BUILDER_FQNS + ITERATOR_FQNS + RESULT_FQNS + REGEX_FQNS + RANDOM_FQNS

    /** The types a Kotlin MAP value has, as the frontend names them (the JVM classes the aliases resolve to too). */
    val MAP_TYPE_FQNS: Set<String> =
        setOf(
            "kotlin.collections.Map", "kotlin.collections.MutableMap", "kotlin.collections.HashMap",
            "kotlin.collections.LinkedHashMap", "java.util.Map", "java.util.HashMap", "java.util.LinkedHashMap",
            "java.util.SortedMap", "java.util.TreeMap",
        )

    /** The types a Kotlin SET value has, as the frontend names them (the JVM classes the aliases resolve to too). */
    val SET_TYPE_FQNS: Set<String> =
        setOf(
            "kotlin.collections.Set", "kotlin.collections.MutableSet", "kotlin.collections.HashSet", "kotlin.collections.LinkedHashSet",
            "java.util.Set", "java.util.HashSet", "java.util.LinkedHashSet", "java.util.TreeSet",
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
     * The `Sequence` operations that answer ANOTHER `Sequence` — the LAZY half of the surface.
     *
     * This split is the fix for one bug in two emitters. Both chain-classifiers walked through ANY
     * name in [ITERABLE_FUNCTIONS] looking for an `asSequence`/`sequenceOf` root, and `toList` /
     * `toSet` / `groupBy` are in that set — so the result of a TERMINAL was still classified as a
     * sequence and the next op was rendered for one. Lua emitted
     * `ktox_asSequence({1,2,3}):toList():map(fn)`, a nil method on the plain table `toList` produced;
     * JS emitted `Array.from(KtoxSequence.of([1,2,3])).chunked(2)` and checked the name against the
     * SEQUENCE method list rather than Array's, so a materialized array was handed a verbatim
     * `chunked`/`take`/`distinct` — the #221 guard inversion, one type over.
     *
     * A receiver whose outermost selector is NOT in this set has left the lazy chain, so it answers
     * false and the ordinary list/array path applies.
     */
    val SEQUENCE_LAZY_FUNCTIONS: Set<String> =
        setOf(
            "asSequence",
            "map",
            "mapIndexed",
            "mapNotNull",
            "mapIndexedNotNull",
            "filter",
            "filterNot",
            "filterIndexed",
            "filterNotNull",
            "filterIsInstance",
            "flatMap",
            "flatMapIndexed",
            "flatten",
            "take",
            "takeWhile",
            "drop",
            "dropWhile",
            "distinct",
            "distinctBy",
            "sorted",
            "sortedBy",
            "sortedByDescending",
            "sortedDescending",
            "sortedWith",
            "reversed",
            "shuffled",
            "chunked",
            "windowed",
            KotlinInfix.ZIP,
            "zipWithNext",
            "withIndex",
            "plus",
            "plusElement",
            "minus",
            "minusElement",
            "onEach",
            "onEachIndexed",
            "runningFold",
            "runningFoldIndexed",
            "runningReduce",
            "runningReduceIndexed",
            "scan",
            "scanIndexed",
            "ifEmpty",
            "constrainOnce",
            "requireNoNulls",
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
            // A HashMap's iteration order is unspecified in Kotlin, so the insertion-ordered map both
            // runtimes build for mutableMapOf is a faithful one, as `HashMap()` already lowers.
            "hashMapOf",
            "emptyMap",
            // The oracle read `sortedMapOf` as a map (MAP_FACTORY_NAMES) while no emitter branch claimed it, the
            // same contradiction `sortedSetOf` had: it went out as a bare call to a global no target defines.
            "sortedMapOf",
        )

    /**
     * The map factory whose result is SORTED by its keys - Kotlin's TreeMap - and stays so on every put, as
     * [SORTED_SET_CONSTRUCTORS] is for sets: the emitted factory builds the sorted map, not the insertion-ordered one.
     */
    val SORTED_MAP_CONSTRUCTORS: Set<String> = setOf("sortedMapOf")

    /**
     * Kotlin's precondition family. All four THROW, and none of them exists as a function in any target — lua has a
     * `require` of its own (the module loader) and a CommonJS context has another, so a bare emission is worse than
     * missing. The emitters lower them; this is the ONE list of the names, because a language module keeping its own
     * copy is how such a list drifts.
     */
    val PRECONDITION_FUNCTIONS: Set<String> =
        setOf("require", "requireNotNull", "check", "checkNotNull")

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
            // What `TODO()` throws. An Error and NOT an Exception, so `catch (e: Exception)` does not take it.
            "NotImplementedError" to listOf("Error", "Throwable"),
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
            // What a lateinit property's read throws before the property's first assignment (the runtimes' lateinit
            // helpers raise it); a clause naming it in JS took it for a user class and read an undeclared name.
            "UninitializedPropertyAccessException" to runtime,
            // Kotlin's own throw for a when-EXPRESSION whose subject matches no branch. The emitters spell that
            // throw THEMSELVES, and it belongs in this table for the same reason the rest do: a clause naming it —
            // or naming RuntimeException, which it is one of — has to take it.
            "NoWhenBranchMatchedException" to runtime,
            // What Kotlin/JVM throws for an array of negative size — `IntArray(-1)`, `xs.copyOf(-1)`. A
            // RuntimeException, and NOT an IllegalArgumentException, so a clause naming the latter does not take it.
            "NegativeArraySizeException" to runtime,
            "NumberFormatException" to listOf("IllegalArgumentException") + runtime,
            "ArrayIndexOutOfBoundsException" to listOf("IndexOutOfBoundsException") + runtime,
            "StringIndexOutOfBoundsException" to listOf("IndexOutOfBoundsException") + runtime,
        )
    }

    /** Simple type names that positively identify a MAP receiver (plus [MAP_CONSTRUCTORS] as
     * factory-inferred "types" — resolveTypeFromProperty reports `val m = mutableMapOf()` as the
     * callee name). */
    val MAP_TYPE_NAMES: Set<String> =
        setOf("Map", "MutableMap", "HashMap", "LinkedHashMap", "SortedMap", "TreeMap")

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
            // Kotlin's put-only-when-absent, answering the PREVIOUS value. It sat only in the
            // MUTABLE_COLLECTION_MEMBERS reject-set, so the whole member failed the lua build
            // while its siblings put/getOrPut routed; ktox_putIfAbsent now lowers it.
            "putIfAbsent",
            "putAll",
            // A shallow copy, and the copy must be INDEPENDENT. Absent from every registry it was
            // never stamped, so it landed as `m:toMutableMap()` / `m.toMutableMap()` — a nil method
            // on a lua table, `is not a function` on a JS Map.
            "toMutableMap",
            // A sorted copy that stays sorted on every put (Kotlin's TreeMap): the runtimes' sorted map.
            "toSortedMap",
        )

    /**
     * The FULL read-only-and-mutable member surface of Kotlin's `Map`/`MutableMap`/`Map.Entry` —
     * everything [MAP_FUNCTIONS] routes PLUS the members no emitter lowers yet.
     *
     * The read-only twin of [MUTABLE_COLLECTION_MEMBERS], and it exists for the same reason: to be
     * REJECTED, not routed. Both emitters' unlowered-member guards tested only `ITERABLE_FUNCTIONS +
     * MUTABLE_COLLECTION_MEMBERS`, so there was no reject-set for the Map surface at all —
     * `m.toMutableMap()`, `m.withDefault { … }`, `e.component1()` and `m.iterator()` each emitted a
     * verbatim member call onto a JS Map / lua table that carries no such method. That is the #234
     * hole exactly, one type over: type-checks clean, throws the first time it runs.
     */
    val MAP_MEMBERS: Set<String> =
        MAP_FUNCTIONS +
            setOf(
                // Map / MutableMap
                "remove", "clear", "withDefault",
                "minus", "plus", "iterator",
                "filterNot", "flatMap", "mapValuesTo", "mapKeysTo",
                "filterTo", "filterNotTo", "filterKeysTo", "filterValuesTo",
                // Map.Entry components. `setValue` is deliberately NOT here: Kotlin's property
                // DELEGATION operator shares the name, and failing the build on `by` would be a
                // cure worse than the disease. It stays a documented gap — an entry record is a
                // COPY, so a write through one can never reach the map.
                "component1", "component2",
            )

    /**
     * Kotlin `Set` algebra extensions. Absent from every registry, these were never stamped
     * STDLIB_ELIGIBLE, so `x union y` survived as RAW TEXT (`return x union y;` — a JS
     * SyntaxError that fails the whole file to parse) and `x.union(y)` as a member call on a
     * value that has no such method. They also escaped the unlowered-member guard, because that
     * guard only fires for a name a registry knows: the #234 mechanism, this family's edition.
     *
     * All three return a SET in Kotlin, so a plain concat is not an acceptable stand-in.
     */
    val SET_ALGEBRA_FUNCTIONS: Set<String> = setOf("union", "intersect", "subtract")

    /**
     * The operations on a Kotlin `Grouping` (`groupingBy`'s answer), which [KtoxGrouping] classifies by the receiver's
     * type. `fold` and `reduce` share their names with Iterable ops; the rest were in no registry, so a call was never
     * classified at all and went out as a member call on a grouping that has no such method.
     */
    val GROUPING_FUNCTIONS: Set<String> =
        setOf("eachCount", "eachCountTo", "fold", "foldTo", "reduce", "reduceTo", "aggregate", "aggregateTo")

    /**
     * Kotlin `Pair`/`Triple` CONSTRUCTOR calls, mapped to the tuple arity their literal carries.
     *
     * The infix `to` lowers to a literal (`[a, b]` / `{a, b}`) but `Pair(a, b)` was treated as an
     * ordinary class instantiation of a class that exists in NO target runtime — `new Pair(1, 2)`
     * is a ReferenceError, `Triple:new(1, 2, 3)` indexes nil. Two spellings of one value must
     * render the same shape, so both emitters read this registry (the hazard
     * [COLLECTION_CLASS_CONSTRUCTORS] already exists for).
     */
    val TUPLE_CLASS_CONSTRUCTORS: Map<String, Int> = mapOf("Pair" to 2, "Triple" to 3)

    /** The tuple component parameter names, in slot order — `Pair(second = 2, first = 1)` is legal. */
    val TUPLE_COMPONENT_NAMES: List<String> = listOf("first", "second", "third")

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
            // The replace-around-a-delimiter family and the region and needle searches. No registry held them, so
            // both emitters wrote them out verbatim and each failed the first time it ran (#234).
            "replaceAfter",
            "replaceAfterLast",
            "replaceBefore",
            "replaceBeforeLast",
            "regionMatches",
            "findAnyOf",
            "findLastAnyOf",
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
            // Absent from this set, every one of these was classified as NOTHING — so both emitters
            // skipped their stdlib dispatch AND both reject-guards, and the call went out as a
            // verbatim member on a native string. That is #234's mechanism, still open for the
            // second half of the String surface (pocket2 KTOX-ISSUES #235).
            "compareTo",
            "equals",
            "hashCode",
            "subSequence",
            "prependIndent",
            "replaceFirstChar",
            "ifBlank",
            "toBooleanStrict",
            "toBooleanStrictOrNull",
            "toByte",
            "toByteOrNull",
            "toShort",
            "toShortOrNull",
            "concatToString",
            // The splice and re-indent family: in no registry at all, so no lowering AND no reject
            // guard — `s.replaceRange(1, 3, "X")` emitted verbatim and was a missing method the first
            // time it ran, #234's mechanism for the last three names on the surface (#235).
            "replaceRange",
            "removeRange",
            "replaceIndent",
            "replaceIndentByMargin",
            // Registered so the surface classifier SEES it and refuses it. `toRegex` was in no set, so
            // `"a.c".toRegex()` was never classified: lua emitted a colon call on a string literal that
            // does not even LOAD, JS a `new Regex(...)` ReferenceError.
            "toRegex",
            "takeLastWhile",
            "dropLastWhile",
            "indexOfAny",
            "lastIndexOfAny",
            "toIntOrNull",
            "toLongOrNull",
            "toFloatOrNull",
            "toDoubleOrNull",
            "isNullOrEmpty",
            "lowercaseChar",
            "uppercaseChar",
        )

    /**
     * Kotlin `Char` MEMBER FUNCTIONS.
     *
     * "Char" was already in [STDLIB_DISPATCH_TYPES] and in `STDLIB_OWNED_RECEIVER_TYPES`, but NO
     * registry named a single Char member — so no Char call was ever stamped STDLIB_ELIGIBLE and
     * every one fell through to a verbatim member call on the one-character string a Kotlin Char
     * lowers to. `c.isDigit()` type-checks, ships, and is a `TypeError` / `attempt to call nil` the
     * first time it runs. This is not a set of individual gaps; it is a MISSING REGISTRY.
     *
     * `uppercase`/`lowercase` are deliberately absent — they share the String lowering and already
     * work on both targets.
     */
    val CHAR_FUNCTIONS: Set<String> =
        setOf(
            "uppercaseChar",
            "lowercaseChar",
            "titlecaseChar",
            "titlecase",
            "digitToInt",
            "digitToIntOrNull",
            "digitToChar",
            "isDigit",
            "isLetter",
            "isLetterOrDigit",
            "isWhitespace",
            "isUpperCase",
            "isLowerCase",
            "isDefined",
            "isSurrogate",
            "isJavaIdentifierPart",
            "isJavaIdentifierStart",
            "toChar",
        )

    /**
     * Kotlin `Char` PROPERTIES. `code` is the whole reason this set exists: `c.code` read `undefined`
     * in JS and nil in lua, and on a Char LITERAL receiver lua emitted `'a'.code`, which does not even
     * LOAD — lua's grammar forbids indexing a string literal without parens, so one such read kills
     * the whole chunk.
     */
    val CHAR_PROPERTIES: Set<String> = setOf("code", "category")

    /**
     * Char members with no faithful, cheap lowering in either dynamic target. Rejected BY NAME at
     * transpile time rather than emitted: reading `undefined` for `c.category` is strictly worse
     * than failing the build, because a Unicode general-category answer cannot be approximated
     * without a category table neither runtime carries.
     */
    val CHAR_UNSUPPORTED_MEMBERS: Set<String> =
        setOf("category", "isDefined", "isSurrogate", "isJavaIdentifierPart", "isJavaIdentifierStart")

    /**
     * Kotlin `Number` MEMBERS — the conversions, the NaN/infinity predicates, and the named forms of
     * the arithmetic/bitwise operators.
     *
     * Before this set existed, `toInt`/`toLong`/`toDouble`/`toFloat` were registered ONLY inside
     * [STRING_FUNCTIONS], which is why a NUMERIC receiver got the string-parser lowering
     * (`parseInt(x, 10)` in JS, `ktox_toInt` — a `tonumber` + `math.floor` — in lua, both of which
     * disagree with Kotlin's truncate-toward-zero for negatives); and `isNaN`/`isFinite`/`toChar`/
     * `toShort`/`toByte`/`compareTo`/`rem`/`mod`/`inv` were in no set at all, so they were never
     * stamped STDLIB_ELIGIBLE and fell straight through to a verbatim call — #234's mechanism again.
     */
    val NUMBER_MEMBERS: Set<String> =
        setOf(
            "toInt", "toLong", "toShort", "toByte", "toFloat", "toDouble", "toChar",
            "isNaN", "isInfinite", "isFinite",
        )

    /**
     * The sentinel values of [NUMERIC_TYPE_CONSTANTS] that no literal writes: a language renders each one itself
     * ([KtExpressionTranspiler.numericTypeConstant]).
     */
    const val NAN_SENTINEL: String = "@NAN"

    /** Positive infinity, as a sentinel — see [NAN_SENTINEL]. */
    const val INF_SENTINEL: String = "@INF"

    /** Negative infinity, as a sentinel — see [NAN_SENTINEL]. */
    const val NEGINF_SENTINEL: String = "@NEGINF"

    /** A Char's lowest and highest values, as sentinels — see [NAN_SENTINEL]. */
    const val CHAR_MIN_SENTINEL: String = "@CHAR_MIN"

    /** See [CHAR_MIN_SENTINEL]. */
    const val CHAR_MAX_SENTINEL: String = "@CHAR_MAX"

    /**
     * The CODE POINT a Kotlin Char literal names, or null when [text] is not one.
     *
     * Kotlin's escapes are Kotlin's, and every target spells a character its own way: lua 5.1 has no `\u` escape at
     * all, so `'\u0000'` emitted verbatim was the six characters of the escape rather than the NUL it names. Core
     * reads the literal here and each language writes the character it is.
     */
    fun charLiteralCode(text: String): Int? {
        if (text.length < 3 || !text.startsWith("'") || !text.endsWith("'")) return null
        val body = text.substring(1, text.length - 1)
        if (body.length == 1) return body[0].code
        if (!body.startsWith("\\")) return null
        val escape = body.substring(1)
        if (escape.startsWith("u")) return escape.drop(1).toIntOrNull(16)
        if (escape.length != 1) return null
        return when (escape[0]) {
            'n' -> 10
            'r' -> 13
            't' -> 9
            'b' -> 8
            '0' -> 0
            '\\' -> 92
            '\'' -> 39
            '"' -> 34
            '$' -> 36
            else -> null
        }
    }

    /**
     * Kotlin's numeric types, by FQN — the receivers whose members are a NUMBER's, not a string's.
     *
     * A name registry cannot answer which member a call is when two types declare the same name: `compareTo` is
     * registered in [STRING_FUNCTIONS] and every numeric type declares one too, so a number's comparison took the
     * string comparer. The receiver's own type is the answer, and the frontend knows it.
     */
    val NUMERIC_TYPE_FQNS: Set<String> =
        setOf("kotlin.Int", "kotlin.Long", "kotlin.Short", "kotlin.Byte", "kotlin.Float", "kotlin.Double")

    /**
     * A NUMBER's conversions to another number, by the type each answers.
     *
     * The same names read a STRING too, and that is a PARSE rather than a conversion — which is why a target that
     * decides by the name alone renders the wrong one for one of the two receivers
     * ([KtoxLoweringPass.NUMERIC_CONVERSION] carries core's answer).
     */
    val NUMERIC_CONVERSIONS: Map<String, String> =
        mapOf(
            "toInt" to "Int",
            "toLong" to "Long",
            "toShort" to "Short",
            "toByte" to "Byte",
            "toFloat" to "Float",
            "toDouble" to "Double",
        )

    /**
     * Kotlin's named forms of the arithmetic/bitwise/comparison OPERATORS on a numeric receiver
     * (`a.rem(b)`, `a.and(b)`, `a.inv()`). Only the INFIX spellings were ever lowered, so the method
     * spellings emitted a verbatim call on a number — and in lua `a:and(b)` / `a:or(b)` are LOAD-TIME
     * SYNTAX ERRORS, because `and`/`or` are lua keywords, which takes the entire emitted module down
     * rather than one call.
     *
     * Value = the Kotlin operator token the call rewrites to during lowering, or null for the two
     * that have no operator (`mod`, `inv`) and need their own per-target lowering.
     */
    val NUMERIC_OPERATOR_METHODS: Map<String, String?> =
        mapOf(
            "plus" to "+",
            "minus" to "-",
            "times" to "*",
            "div" to "/",
            "rem" to "%",
            "and" to "and",
            "or" to "or",
            "xor" to "xor",
            "shl" to "shl",
            "shr" to "shr",
            "ushr" to "ushr",
            "mod" to null,
            "inv" to null,
        )

    /**
     * `Type.CONSTANT` numeric sentinels, keyed by the receiver type's simple name. Not one of these
     * was lowered by either emitter and no registry named them: `Int.MAX_VALUE` emitted VERBATIM, a
     * `ReferenceError: Int is not defined` in JS (which in panorama abandons the rest of the script)
     * and `attempt to index ? (a nil value)` in lua. They are the most ordinary numeric idioms on the
     * surface — sentinels, clamps, min/max seeds.
     *
     * Long.MIN_VALUE/MAX_VALUE are deliberately ABSENT: neither a JS number nor a lua double can hold
     * them, so they are rejected by name ([NUMERIC_UNSUPPORTED_CONSTANTS]) rather than lowered to a
     * rounded literal, which would turn a loud failure into a silent one.
     *
     * Values are EMISSION TOKENS, not finished text. A plain numeric literal reads the same in both
     * targets and passes through; the values that do not — NaN, the two infinities and the two Char
     * sentinels — are the `@`-prefixed [NUMERIC_CONSTANT_TOKENS], which each emitter renders in its
     * own spelling (`Infinity` vs `math.huge`). Core decides WHICH value; the emitter decides how it
     * is written.
     */
    val NUMERIC_TYPE_CONSTANTS: Map<String, Map<String, String>> =
        mapOf(
            "Int" to
                mapOf(
                    "MAX_VALUE" to "2147483647",
                    "MIN_VALUE" to "-2147483648",
                    "SIZE_BITS" to "32",
                    "SIZE_BYTES" to "4",
                ),
            "Short" to
                mapOf("MAX_VALUE" to "32767", "MIN_VALUE" to "-32768", "SIZE_BITS" to "16", "SIZE_BYTES" to "2"),
            "Byte" to mapOf("MAX_VALUE" to "127", "MIN_VALUE" to "-128", "SIZE_BITS" to "8", "SIZE_BYTES" to "1"),
            "Double" to
                mapOf(
                    "MAX_VALUE" to "1.7976931348623157e308",
                    "MIN_VALUE" to "5e-324",
                    "NaN" to "@NAN",
                    "POSITIVE_INFINITY" to "@INF",
                    "NEGATIVE_INFINITY" to "@NEGINF",
                    "SIZE_BITS" to "64",
                    "SIZE_BYTES" to "8",
                ),
            "Float" to
                mapOf(
                    "MAX_VALUE" to "3.4028234663852886e38",
                    "MIN_VALUE" to "1.4e-45",
                    "NaN" to "@NAN",
                    "POSITIVE_INFINITY" to "@INF",
                    "NEGATIVE_INFINITY" to "@NEGINF",
                    "SIZE_BITS" to "32",
                    "SIZE_BYTES" to "4",
                ),
            "Char" to
                mapOf(
                    "MIN_VALUE" to "@CHAR_MIN",
                    "MAX_VALUE" to "@CHAR_MAX",
                    "SIZE_BITS" to "16",
                    "SIZE_BYTES" to "2",
                ),
        )

    /**
     * `Type.CONSTANT` reads that must FAIL THE BUILD. A Long sentinel is not representable in either
     * target's number type, so any emitted literal would be quietly wrong from its first use.
     */
    val NUMERIC_UNSUPPORTED_CONSTANTS: Map<String, Set<String>> =
        mapOf("Long" to setOf("MAX_VALUE", "MIN_VALUE"))

    /** The `kotlin.math` CONSTANTS. [KOTLIN_MATH_FUNCTIONS] covers only CALLS, so `PI` and `E` were emitted as bare identifiers. */
    val KOTLIN_MATH_CONSTANTS: Set<String> = setOf("PI", "E")

    /**
     * Collection/CharSequence ops that answer a **String** when the receiver is a String, and a List
     * when it is not. This is why [STDLIB_FIXED_RETURN_TYPES] cannot answer for them unconditionally:
     * it maps every one of these to "List", which on a String receiver is the WRONG downstream type
     * and poisons member dispatch and lua's 0→1 index conversion.
     */
    val CHAR_SEQUENCE_STRING_RESULT_FUNCTIONS: Set<String> =
        setOf(
            "filter", "filterNot", "filterIndexed",
            "take", "takeLast", "takeWhile", "takeLastWhile",
            "drop", "dropLast", "dropWhile", "dropLastWhile",
            "reversed", "sorted", "onEach", "ifEmpty", "ifBlank", "slice",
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
            "replaceIndent" to "String",
            "replaceIndentByMargin" to "String",
            "prependIndent" to "String",
            "replace" to "String",
            "replaceFirst" to "String",
            "substring" to "String",
            "substringBefore" to "String",
            "substringBeforeLast" to "String",
            "substringAfter" to "String",
            "substringAfterLast" to "String",
            "replaceAfter" to "String",
            "replaceAfterLast" to "String",
            "replaceBefore" to "String",
            "replaceBeforeLast" to "String",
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
            // Every array kind is the same runtime shape as a list in both dynamic targets, so all of
            // these keep lua's 0→1 index conversion for the same reason `toCharArray` does.
            "slice" to "List",
            "takeLast" to "List",
            "takeLastWhile" to "List",
            "dropLast" to "List",
            "dropLastWhile" to "List",
            "asReversed" to "List",
            "asList" to "List",
            "toTypedArray" to "List",
            "toIntArray" to "List",
            "toLongArray" to "List",
            "toShortArray" to "List",
            "toByteArray" to "List",
            "toFloatArray" to "List",
            "toDoubleArray" to "List",
            "toBooleanArray" to "List",
            "copyOf" to "List",
            "copyOfRange" to "List",
            "sortedArray" to "List",
            "sortedArrayDescending" to "List",
            "containsAll" to "Boolean",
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
     * Maps Kotlin [Pair]/[Triple] component property names to their 1-based indices.
     *
     * Example: `pair.first` -> `pair[1]`, `pair.second` -> `pair[2]`, `triple.third` -> `triple[3]`.
     *
     * `third` was ABSENT, so `t.third` on a `{1, 2, 3}` table emitted a verbatim field read — nil,
     * no error, while `first`/`second` resolved correctly. Two of three components working is the
     * shape of defect that survives review; a registry both emitters read is what stops the next
     * component silently no-opping.
     */
    val PAIR_INDEX_PROPERTIES: Map<String, Int> = mapOf("first" to 1, "second" to 2, "third" to 3)

    /**
     * Maps Kotlin `componentN()` CALL names to the same 1-based tuple indices as
     * [PAIR_INDEX_PROPERTIES]. Positional destructuring (`val (a, b) = p`) was already lowered in
     * both targets; the EXPLICIT call form — what an author writes mid-chain, where destructuring
     * is not available — emitted verbatim onto an array/table and threw.
     *
     * A DATA CLASS receiver's `componentN()` is a different thing entirely (the Nth declared
     * property, by name), so an emitter must only apply this mapping to a tuple receiver.
     */
    val TUPLE_COMPONENT_FUNCTIONS: Map<String, Int> =
        mapOf("component1" to 1, "component2" to 2, "component3" to 3)

    /**
     * The stdlib members whose whole content is a REIFIED type argument — the only classifier the
     * emitted call carries. The lowering classifies that argument for them ([KtoxLoweringPass.INSTANCE_FILTER_KIND]
     * / [KtoxLoweringPass.INSTANCE_FILTER_TABLE]); dropping it made the filter answer everything, and
     * threading its raw source text made it answer nothing (pocket2 KTOX-ISSUES #237).
     */
    val INSTANCE_FILTERS: Set<String> = setOf("filterIsInstance", "filterIsInstanceTo")

    /**
     * Type-name bases (the part before any `<…>`) whose `componentN()` is a positional INDEX read
     * rather than a call on the value — every emitter models these as an array/table:
     * `Pair`/`Triple` are the `to` literal, `Entry`/`MutableEntry` are the `entries` records, and
     * `IndexedValue` is the `withIndex` record.
     *
     * Read by the destructuring gate ([KtoxLoweringPass.rewriteComponentNDestructuredLambda]) and by
     * the explicit-call lowering ([tupleComponentIndex]) — the same question in two positions, so
     * they must never answer it differently.
     */
    val POSITIONAL_COMPONENT_TYPE_BASES: Set<String> =
        setOf("Pair", "Triple", "Entry", "MutableEntry", "IndexedValue")

    /**
     * Type-name bases whose values a target's OWN equality operator already compares the way Kotlin
     * does — the scalars, NON-NULLABLE only.
     *
     * The carve-out for the structural comparer ([KtBinaryExpression.structuralEqualityClassName]):
     * a field of one of these types compares with a plain `==`/`===`, everything else goes through
     * the comparer. A NULLABLE scalar deliberately does NOT qualify: a wire record's absent field
     * arrives as `undefined` where a constructed instance's is `null`, and `===` calls those two
     * different — the same trap #51 closed for `== null`.
     */
    val PRIMITIVE_EQUALITY_TYPE_BASES: Set<String> =
        setOf("Int", "Long", "Short", "Byte", "Double", "Float", "Boolean", "Char", "String")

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
                "nextUp",
                "nextDown",
                "nextTowards",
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
            "ArrayDeque",
            "Map",
            "MutableMap",
            "HashMap",
            "LinkedHashMap",
            "SortedMap",
            "TreeMap",
            "HashSet",
            "LinkedHashSet",
            "SortedSet",
            "TreeSet",
            "Pair",
            "Triple",
        )
}
