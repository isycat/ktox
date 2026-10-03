package conformance.functiontypes.afunctiontypenamesitsparametersandmayanswernull

// A function type may name its parameters, and may answer null: `(word: String) -> Int?` takes a String and answers an
// Int or nothing - the `?` is the result's, not the function's.
fun firstLong(words: List<String>, measure: (word: String) -> Int?): String {
    for (w in words) {
        val m = measure(w)
        if (m != null && m > 2) return "$w:$m"
    }
    return "none"
}

fun combineAll(values: List<Int>, combine: (index: Int, value: Int) -> Int): List<Int> = values.mapIndexed { i, v -> combine(i, v) }

val maybeRun: ((Int) -> Int)? = null

fun probe(): String {
    val parse: (text: String) -> Int? = { it.toIntOrNull() }
    return listOf(
        firstLong(listOf("a", "abc", "abcd")) { if (it.startsWith("a")) it.length else null },
        firstLong(listOf("x")) { null },
        combineAll(listOf(5, 6)) { index, value -> index * 10 + value }.toString(),
        parse("12").toString(),
        parse("x").toString(),
        (maybeRun?.invoke(3) ?: -1).toString(),
    ).joinToString("\n")
}
