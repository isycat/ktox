package conformance.languageshapes8.whenwithnosubjectrangesandinasubjectbindingseveralconstantsp

fun classify(n: Int): String =
    when {
        n < 0 -> "neg"
        n == 0 -> "zero"
        n in 1..9 -> "digit"
        n !in 10..99 -> "big"
        else -> "two"
    }

fun parity(x: Any): String =
    when (x) {
        is Int -> if (x % 2 == 0) "even" else "odd"
        is String -> "text" + x.length
        else -> "other"
    }

fun probe(): String {
    val a = listOf(-5, 0, 7, 42, 1000).joinToString(",") { classify(it) }
    val b =
        when (val size = "hello".length) {
            in 0..3 -> "short" + size
            5 -> "five"
            else -> "long" + size
        }
    val c = listOf<Any>(3, 4, "ab", 2.5).joinToString(",") { parity(it) }
    val grade = { s: Int ->
        when (s) {
            90, 91, 92 -> "A"
            in 80 until 90 -> "B"
            else -> "C"
        }
    }
    return a + "|" + b + "|" + c + "|" + grade(91) + grade(85) + grade(10)
}
