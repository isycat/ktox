package conformance.languageshapes5.whenoveranywithnulltypeandlistbranchesasubjectbindingandmemb

fun classify(x: Any?): String =
    when (x) {
        null -> "null"
        is String -> if (x.isEmpty()) "empty" else "s:" + x.length
        is Int -> if (x < 0) "neg" else "int"
        is List<*> -> "list" + x.size
        is Boolean -> if (x) "yes" else "no"
        else -> "other"
    }

fun grade(score: Int): String =
    when {
        score >= 90 -> "A"
        score >= 80 -> "B"
        score in 50..79 -> "C"
        else -> "F"
    }

fun probe(): String {
    val vowels = setOf('a', 'e', 'i')
    val v = "banana".count { it in vowels }
    val items = listOf(null, "", "abc", -4, 7, listOf(1, 2), true, 2.5)
    val w =
        when (val n = items.size) {
            8 -> "eight" + n
            else -> "n"
        }
    return items.joinToString(",") { classify(it) } + "|" + grade(95) + grade(85) + grade(60) + grade(10) + "|" + v + "|" + w + "|" + ("x" in listOf("x", "y")) + (3 in mapOf(3 to "a").keys)
}
