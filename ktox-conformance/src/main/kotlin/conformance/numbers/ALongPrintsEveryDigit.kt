package conformance.numbers.alongprintseverydigit

// Kotlin prints every digit of a Long. LuaJIT's own printer keeps 14 significant digits.
fun probe(): String {
    val big = 9007199254740990L
    val negative = -123456789012345L
    val list = listOf(big, negative)
    val sum = big + negative
    return "" + big + "|" + negative.toString() + "|${big}|" + list + "|" + (big / 10) + "|" + mapOf(1 to big) + "|" + sum
}
