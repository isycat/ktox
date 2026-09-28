package conformance.numericliteral.digitseparatorsarekotlinsyntaxnotc

fun probe(): String {
    val n = 1_000_000
    val big = 3_000_000_000L
    val d = 1_000.5
    return "" + (n + 1) + "," + (big + 1) + "," + (d == 1000.5)
}
