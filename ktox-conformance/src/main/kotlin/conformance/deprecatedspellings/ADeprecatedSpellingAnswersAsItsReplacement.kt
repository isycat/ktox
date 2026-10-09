package conformance.deprecatedspellings.adeprecatedspellinganswersasitsreplacement

// A spelling the standard library deprecated with a warning still compiles, and answers what its replacement answers:
// sumBy and sumByDouble are sumOf. (toUpperCase and toLowerCase are errors since Kotlin 2.1: no program has them.)
@Suppress("DEPRECATION")
fun probe(): String {
    val xs = listOf(1, 2, 3)
    val words = listOf("Ab", "cD")
    val ints = listOf(xs.sumBy { it * 2 }, words.sumBy { it.length }, emptyList<Int>().sumBy { it })
    val doubles = listOf(xs.sumByDouble { it * 0.5 }, xs.sumByDouble { it * 0.25 }, emptyList<Int>().sumByDouble { it.toDouble() })
    val total: Double = xs.sumByDouble { it.toDouble() }
    return ints.joinToString("|") + "|" + doubles.joinToString("|") + "|" + total + "|" + (total > 5.5)
}
