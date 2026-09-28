package conformance.languageshapes7.longarithmeticandconversionsliteralspastintdivisionandremain

fun probe(): String {
    val big = 3_000_000_000L
    val doubled = big * 2
    val div = big / 7
    val rem = big % 7
    val mixed = big + 1
    val asInt = (big / 1000).toInt()
    val fromInt = 41.toLong() + 1L
    val cmp = big > Int.MAX_VALUE.toLong()
    val hex = 255L.toString(16)
    val parsed = "9007199254740991".toLong() - 1
    val sum = listOf(1L, 2L, 3L).sum()
    val max = listOf(5L, 9L, 2L).max()
    val neg = -big
    val range = (1L..3L).map { it * 2 }
    return "" + doubled + "|" + div + rem + "|" + mixed + asInt + fromInt + "|" + cmp + hex + "|" + parsed + "|" + sum + max + neg + "|" + range + (big == 3000000000L) + big.toDouble() / 2
}
