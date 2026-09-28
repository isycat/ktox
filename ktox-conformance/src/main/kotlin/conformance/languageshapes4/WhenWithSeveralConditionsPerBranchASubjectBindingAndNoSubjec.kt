package conformance.languageshapes4.whenwithseveralconditionsperbranchasubjectbindingandnosubjec

fun classify(n: Int, tags: List<Int>): String =
    when (n) {
        1, 2 -> "tiny"
        in 3..5 -> "small"
        in tags -> "tagged"
        !in 0..100 -> "huge"
        else -> "other"
    }

fun probe(): String {
    val tags = listOf(42, 77)
    val kinds = listOf(1, 4, 42, 500, 50).joinToString(",") { classify(it, tags) }
    val v = 7
    val parity = when { v % 2 == 0 -> "even"; v > 5 -> "big odd"; else -> "odd" }
    val grade =
        when (val score = v * 10) {
            in 90..100 -> "A" + score
            in 70..89 -> "B" + score
            else -> "C" + score
        }
    return kinds + "|" + parity + "|" + grade
}
